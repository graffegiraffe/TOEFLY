import Foundation
import ToeflyCore

/// The microphone: `AVAudioRecorder` in the app, a stub in UI tests and unit tests (the simulator has no real
/// microphone). Each call records one fixed window; there is no Stop (AC-10.01.4).
@MainActor
public protocol AudioRecording: AnyObject {
    /// Records for `seconds`, reports the level 0–1 about ten times a second and returns WAV 16 kHz mono. Throws
    /// when the microphone goes away during the window (AC-10.03.4).
    func record(seconds: Double, level: @escaping @MainActor (Double) -> Void) async throws -> RecordedAudio
    func cancel()
}

/// Plays the prompts of a Speaking set once, without replay (AC-10.01.2).
@MainActor
public protocol PromptPlaying: AnyObject {
    /// Returns when the clip has finished; a missing or broken clip is skipped.
    func play(_ url: URL?) async
    /// The short tone before a recording (docs/07-ux-ui.md §3.8).
    func beep() async
    func stop()
}

public enum MicrophonePermission: Sendable, Equatable {
    case undetermined, granted, denied
}

@MainActor
public protocol MicrophoneAccess: AnyObject {
    var permission: MicrophonePermission { get }
    func request() async -> Bool
}

/// The recordings of a Speaking submission, kept on the device for its review: the submission does not list them
/// (the web keeps them in sessionStorage the same way).
public protocol SpeakingResponseStore: Sendable {
    func responses(submissionId: UUID) -> [UUID: UUID]
    func save(itemId: UUID, recordingId: UUID, submissionId: UUID)
}

public final class InMemorySpeakingResponseStore: SpeakingResponseStore, @unchecked Sendable {
    private let lock = NSLock()
    private var values: [UUID: [UUID: UUID]]

    public init(seed: [UUID: [(itemId: UUID, recordingId: UUID)]] = [:]) {
        values = seed.mapValues { Dictionary($0.map { ($0.itemId, $0.recordingId) }) { first, _ in first } }
    }

    public func responses(submissionId: UUID) -> [UUID: UUID] {
        lock.withLock { values[submissionId] ?? [:] }
    }

    public func save(itemId: UUID, recordingId: UUID, submissionId: UUID) {
        lock.withLock { values[submissionId, default: [:]][itemId] = recordingId }
    }
}

/// `UserDefaults` between launches in the app.
public final class DefaultsSpeakingResponseStore: SpeakingResponseStore, @unchecked Sendable {
    private let defaults: UserDefaults
    private let lock = NSLock()

    public init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
    }

    private func key(_ submissionId: UUID) -> String {
        "toefly.speaking.responses.\(submissionId.uuidString.lowercased())"
    }

    public func responses(submissionId: UUID) -> [UUID: UUID] {
        lock.withLock {
            let stored = defaults.dictionary(forKey: key(submissionId)) as? [String: String] ?? [:]
            var result: [UUID: UUID] = [:]
            for (item, recording) in stored {
                if let itemId = UUID(uuidString: item), let recordingId = UUID(uuidString: recording) {
                    result[itemId] = recordingId
                }
            }
            return result
        }
    }

    public func save(itemId: UUID, recordingId: UUID, submissionId: UUID) {
        lock.withLock {
            var stored = defaults.dictionary(forKey: key(submissionId)) as? [String: String] ?? [:]
            stored[itemId.uuidString] = recordingId.uuidString
            defaults.set(stored, forKey: key(submissionId))
        }
    }
}

/// A recorder that returns silence after the window (UI tests and previews); `failAfter` simulates a microphone
/// that goes away.
@MainActor
public final class StubAudioRecorder: AudioRecording {
    private let sleep: @Sendable (Duration) async throws -> Void
    public var failAfter: Int?
    public private(set) var recordings = 0
    private var cancelled = false

    public init(sleep: @escaping @Sendable (Duration) async throws -> Void = { try await Task.sleep(for: $0) }) {
        self.sleep = sleep
    }

    public func record(seconds: Double, level: @escaping @MainActor (Double) -> Void) async throws -> RecordedAudio {
        cancelled = false
        if let failAfter, recordings >= failAfter {
            throw CancellationError()
        }
        recordings += 1
        let steps = max(1, Int(seconds * 10))
        for step in 0 ..< steps {
            try await sleep(.seconds(seconds / Double(steps)))
            if cancelled {
                throw CancellationError()
            }
            level(0.3 + 0.3 * sin(Double(step)))
        }
        return RecordedAudio(wav: WAV.silence(seconds: min(seconds, 1)), durationMs: Int(seconds * 1000))
    }

    public func cancel() {
        cancelled = true
    }
}

/// Prompts that "play" for a short moment without sound.
@MainActor
public final class StubPromptPlayer: PromptPlaying {
    private let sleep: @Sendable (Duration) async throws -> Void
    public private(set) var played: [URL?] = []

    public init(sleep: @escaping @Sendable (Duration) async throws -> Void = { try await Task.sleep(for: $0) }) {
        self.sleep = sleep
    }

    public func play(_ url: URL?) async {
        played.append(url)
        try? await sleep(.milliseconds(300))
    }

    public func beep() async {
        try? await sleep(.milliseconds(100))
    }

    public func stop() {}
}

@MainActor
public final class StubMicrophone: MicrophoneAccess {
    public var permission: MicrophonePermission

    public init(permission: MicrophonePermission = .granted) {
        self.permission = permission
    }

    public func request() async -> Bool {
        if permission == .undetermined {
            permission = .granted
        }
        return permission == .granted
    }
}
