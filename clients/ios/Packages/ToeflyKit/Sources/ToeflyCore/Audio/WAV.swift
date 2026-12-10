import Foundation

/// WAV PCM 16-bit mono at 16 kHz, the format speech-service accepts (ADR-0035): a canonical 44-byte header followed
/// by little-endian samples, the same file the web recorder writes.
public enum WAV {
    public static let sampleRate = 16000

    /// Wraps samples in the canonical header.
    public static func encode(samples: [Int16], sampleRate: Int = sampleRate) -> Data {
        let dataSize = samples.count * 2
        var data = Data(capacity: 44 + dataSize)
        data.append(contentsOf: Array("RIFF".utf8))
        data.append(littleEndian: UInt32(36 + dataSize))
        data.append(contentsOf: Array("WAVE".utf8))
        data.append(contentsOf: Array("fmt ".utf8))
        data.append(littleEndian: UInt32(16))
        data.append(littleEndian: UInt16(1)) // PCM
        data.append(littleEndian: UInt16(1)) // mono
        data.append(littleEndian: UInt32(sampleRate))
        data.append(littleEndian: UInt32(sampleRate * 2)) // byte rate
        data.append(littleEndian: UInt16(2)) // block align
        data.append(littleEndian: UInt16(16)) // bits per sample
        data.append(contentsOf: Array("data".utf8))
        data.append(littleEndian: UInt32(dataSize))
        for sample in samples {
            data.append(littleEndian: UInt16(bitPattern: sample))
        }
        return data
    }

    /// Floats in −1…1 at any rate, down-mixed already, resampled to 16 kHz by linear interpolation.
    public static func samples(from floats: [Float], sourceRate: Double) -> [Int16] {
        guard !floats.isEmpty, sourceRate > 0 else { return [] }
        let ratio = sourceRate / Double(sampleRate)
        let count = Int(Double(floats.count) / ratio)
        return (0 ..< count).map { index in
            let position = Double(index) * ratio
            let lower = min(Int(position), floats.count - 1)
            let upper = min(lower + 1, floats.count - 1)
            let fraction = Float(position - Double(lower))
            let value = floats[lower] + (floats[upper] - floats[lower]) * fraction
            return Int16(max(-1, min(1, value)) * Float(Int16.max))
        }
    }

    /// The 0.3 s 880 Hz tone before a recording (docs/07-ux-ui.md §3.8, phase 6 decision).
    public static func beep(seconds: Double = 0.3, frequency: Double = 880) -> Data {
        let count = Int(seconds * Double(sampleRate))
        let fade = Double(sampleRate) * 0.01
        let samples = (0 ..< count).map { index -> Int16 in
            let envelope = min(1, Double(index) / fade, Double(count - index) / fade)
            let value = sin(2 * Double.pi * frequency * Double(index) / Double(sampleRate)) * 0.5 * envelope
            return Int16(value * Double(Int16.max))
        }
        return encode(samples: samples)
    }

    /// Silence of the given length, for the stub recorder of UI tests and previews.
    public static func silence(seconds: Double) -> Data {
        encode(samples: Array(repeating: 0, count: Int(seconds * Double(sampleRate))))
    }

    /// The duration of a canonical file in milliseconds.
    public static func durationMs(of data: Data) -> Int {
        max(0, (data.count - 44) / 2) * 1000 / sampleRate
    }
}

private extension Data {
    mutating func append(littleEndian value: UInt16) {
        Swift.withUnsafeBytes(of: value.littleEndian) { append(contentsOf: $0) }
    }

    mutating func append(littleEndian value: UInt32) {
        Swift.withUnsafeBytes(of: value.littleEndian) { append(contentsOf: $0) }
    }
}
