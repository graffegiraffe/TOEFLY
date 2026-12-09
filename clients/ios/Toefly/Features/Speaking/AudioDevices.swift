import AVFoundation
import Foundation
import Observation
import ToeflyCore
import ToeflyFeatures

/// The microphone of the app: `AVAudioRecorder` with Linear PCM 16 kHz mono and the `.playAndRecord` session
/// (docs/07-ux-ui.md §3.8, ADR-0035). The file is re-read and written again with the canonical 44-byte header, so
/// speech-service gets the same WAV as from the web.
@MainActor
final class SystemAudioRecorder: AudioRecording {
    enum RecorderError: Error {
        case notStarted
        case disconnected
    }

    private var recorder: AVAudioRecorder?
    private var cancelled = false

    func record(seconds: Double, level: @escaping @MainActor (Double) -> Void) async throws -> RecordedAudio {
        let session = AVAudioSession.sharedInstance()
        try session.setCategory(.playAndRecord, mode: .spokenAudio, options: [.defaultToSpeaker])
        try session.setActive(true)
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("answer-\(UUID().uuidString).wav")
        defer { try? FileManager.default.removeItem(at: url) }
        let settings: [String: Any] = [
            AVFormatIDKey: Int(kAudioFormatLinearPCM),
            AVSampleRateKey: Double(WAV.sampleRate),
            AVNumberOfChannelsKey: 1,
            AVLinearPCMBitDepthKey: 16,
            AVLinearPCMIsFloatKey: false,
            AVLinearPCMIsBigEndianKey: false,
        ]
        let recorder = try AVAudioRecorder(url: url, settings: settings)
        recorder.isMeteringEnabled = true
        guard recorder.record(forDuration: seconds) else { throw RecorderError.notStarted }
        self.recorder = recorder
        cancelled = false
        let started = Date()
        while Date().timeIntervalSince(started) < seconds {
            try await Task.sleep(for: .milliseconds(100))
            if cancelled || Task.isCancelled {
                recorder.stop()
                throw CancellationError()
            }
            recorder.updateMeters()
            let power = Double(recorder.averagePower(forChannel: 0))
            level(min(1, max(0, (power + 50) / 50)))
            // The recorder stops early only when the input went away (AC-10.03.4).
            if !recorder.isRecording, Date().timeIntervalSince(started) < seconds - 0.3 {
                throw RecorderError.disconnected
            }
        }
        recorder.stop()
        self.recorder = nil
        let wav = try Self.canonicalWAV(url)
        return RecordedAudio(wav: wav, durationMs: WAV.durationMs(of: wav))
    }

    func cancel() {
        cancelled = true
        recorder?.stop()
    }

    private static func canonicalWAV(_ url: URL) throws -> Data {
        let file = try AVAudioFile(forReading: url)
        let format = file.processingFormat
        guard let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: AVAudioFrameCount(file.length))
        else { return WAV.encode(samples: []) }
        try file.read(into: buffer)
        guard let channel = buffer.floatChannelData?[0] else { return WAV.encode(samples: []) }
        let floats = Array(UnsafeBufferPointer(start: channel, count: Int(buffer.frameLength)))
        return WAV.encode(samples: WAV.samples(from: floats, sourceRate: format.sampleRate))
    }
}

/// Plays a prompt once and returns at its end; a broken clip is skipped after it fails or after two minutes.
@MainActor
final class SystemPromptPlayer: PromptPlaying {
    private var player: AVPlayer?
    private var beeper: AVAudioPlayer?
    private var stopped = false

    func play(_ url: URL?) async {
        guard let url else { return }
        stopped = false
        try? AVAudioSession.sharedInstance().setCategory(
            .playAndRecord,
            mode: .spokenAudio,
            options: [.defaultToSpeaker],
        )
        try? AVAudioSession.sharedInstance().setActive(true)
        let item = AVPlayerItem(url: url)
        let player = AVPlayer(playerItem: item)
        self.player = player
        player.play()
        let started = Date()
        var playing = false
        while !stopped, !Task.isCancelled, Date().timeIntervalSince(started) < 120 {
            try? await Task.sleep(for: .milliseconds(100))
            if item.status == .failed {
                break
            }
            if player.timeControlStatus == .playing {
                playing = true
            } else if playing, player.timeControlStatus == .paused {
                break
            }
        }
        player.pause()
        self.player = nil
    }

    func beep() async {
        beeper = try? AVAudioPlayer(data: WAV.beep())
        beeper?.play()
        try? await Task.sleep(for: .milliseconds(350))
        beeper = nil
    }

    func stop() {
        stopped = true
        player?.pause()
        beeper?.stop()
    }
}

/// `AVAudioApplication` record permission (iOS 17+).
@MainActor
final class SystemMicrophone: MicrophoneAccess {
    var permission: MicrophonePermission {
        switch AVAudioApplication.shared.recordPermission {
        case .granted: .granted
        case .denied: .denied
        default: .undetermined
        }
    }

    func request() async -> Bool {
        await AVAudioApplication.requestRecordPermission()
    }
}

/// Plays a recorded answer or a model clip in the reviews.
@MainActor
@Observable
final class ClipPlayer {
    private(set) var playing: URL?
    @ObservationIgnored private var player: AVPlayer?

    func toggle(_ url: URL) {
        if playing == url {
            stop()
            return
        }
        try? AVAudioSession.sharedInstance().setCategory(.playback)
        try? AVAudioSession.sharedInstance().setActive(true)
        let player = AVPlayer(url: url)
        self.player = player
        playing = url
        player.play()
    }

    func stop() {
        player?.pause()
        player = nil
        playing = nil
    }
}
