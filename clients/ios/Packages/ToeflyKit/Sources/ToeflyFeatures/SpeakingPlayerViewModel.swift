import Foundation
import Observation
import ToeflyCore

/// The devices of the Speaking player; the app passes AVFoundation, UI tests the stubs with a shorter clock.
@MainActor
public struct SpeakingDevices {
    public var recorder: any AudioRecording
    public var prompts: any PromptPlaying
    public var microphone: any MicrophoneAccess
    /// Multiplies every recording window (1 in the app; UI tests run the strict timing faster).
    public var timeScale: Double

    public init(
        recorder: any AudioRecording,
        prompts: any PromptPlaying,
        microphone: any MicrophoneAccess,
        timeScale: Double = 1,
    ) {
        self.recorder = recorder
        self.prompts = prompts
        self.microphone = microphone
        self.timeScale = timeScale
    }
}

/// Listen and Repeat and Take an Interview (docs/07-ux-ui.md §5.9 items 11–12, §3.8; EP-10): consent and a
/// microphone check first, then for every item the prompt once, the beep, a recording that starts and stops by
/// itself, the upload and the next item; at the end the set is handed in. There is no Stop and no re-recording.
@MainActor
@Observable
public final class SpeakingPlayerViewModel {
    public enum Stage: Equatable {
        case preparing, microphoneDenied, intro, prompt, recording, uploading, uploadFailed, interrupted
        case submitting, failed
    }

    public enum MicCheck: Equatable {
        case idle, checking, heard, silent, failed
    }

    /// One recording window: a sentence or a question.
    public struct Step: Equatable, Sendable {
        public var itemId: UUID
        public var audioURL: URL?
        public var seconds: Int
    }

    public let submission: Submission
    public let itemSet: OpenItemSet?
    public let interview: InterviewSession?
    public private(set) var stage: Stage = .preparing
    public private(set) var index = 0
    /// The last 32 levels for the waveform (docs/07-ux-ui.md §3.8).
    public private(set) var levels: [Double] = []
    public private(set) var recordingEndsAt: Date?
    public private(set) var recordingSeconds: Double = 0
    public private(set) var needsConsent = false
    public var consentGiven = false
    public private(set) var micCheck: MicCheck = .idle
    /// The three seconds of the check to listen to; never uploaded (AC-10.03.2).
    public private(set) var micSample: RecordedAudio?
    public private(set) var error: APIError?
    public var onSubmitted: ((Submission) -> Void)?

    private let assessment: any AssessmentRepository
    private let speech: any SpeechRepository
    private let profiles: any ProfileRepository
    private let devices: SpeakingDevices
    private let store: any SpeakingResponseStore
    private let sleep: @Sendable (Duration) async throws -> Void
    private let now: @Sendable () -> Date
    private let submitKey: String
    private var etag: Int
    private var pending: RecordedAudio?
    /// The recording of `pending` once uploaded, so a failed attach does not upload it again.
    private var pendingRecordingId: UUID?
    /// Set when the screen goes away: the set stops at the next step instead of recording on in the background.
    private var isLeft = false

    public init(
        submission: Submission,
        itemSet: OpenItemSet?,
        interview: InterviewSession?,
        assessment: any AssessmentRepository,
        speech: any SpeechRepository,
        profiles: any ProfileRepository,
        devices: SpeakingDevices,
        store: any SpeakingResponseStore,
        sleep: @escaping @Sendable (Duration) async throws -> Void = { try await Task.sleep(for: $0) },
        now: @escaping @Sendable () -> Date = Date.init,
        makeKey: @escaping @Sendable () -> String = { UUID().uuidString.lowercased() },
    ) {
        self.submission = submission
        self.itemSet = itemSet
        self.interview = interview
        self.assessment = assessment
        self.speech = speech
        self.profiles = profiles
        self.devices = devices
        self.store = store
        self.sleep = sleep
        self.now = now
        submitKey = makeKey()
        etag = submission.version
        let done = store.responses(submissionId: submission.id)
        index = steps.firstIndex { done[$0.itemId] == nil } ?? steps.count
    }

    public var isInterview: Bool {
        submission.taskType == .takeAnInterview
    }

    /// The sentences or questions in order; an interview question takes its audio from the interviewer session.
    public var steps: [Step] {
        let items = itemSet?.speakingItems ?? []
        if isInterview, let interview {
            return interview.questions.compactMap { question in
                guard let item = items.first(where: { $0.ordinal == question.ordinal }) else { return nil }
                return Step(itemId: item.id, audioURL: question.audioURL, seconds: question.responseSeconds)
            }
        }
        return items.map { Step(itemId: $0.id, audioURL: $0.audioURL, seconds: $0.responseSeconds) }
    }

    public var scenario: String {
        interview?.scenario ?? itemSet?.speaking.scenario ?? ""
    }

    public var interviewerName: String? {
        interview?.interviewerName ?? itemSet?.speaking.interviewerName
    }

    /// "Sentence 3 of 7", "Question 2 of 4".
    public var progressText: String {
        let noun = isInterview ? "Question" : "Sentence"
        return "\(noun) \(min(index + 1, max(steps.count, 1))) of \(steps.count)"
    }

    public var stageText: String {
        switch stage {
        case .preparing: "Before you start"
        case .microphoneDenied: "Microphone access is off"
        case .intro: "Listen to the situation"
        case .prompt: "Listen"
        case .recording: "Recording"
        case .uploading: "Saving your answer…"
        case .uploadFailed: "Recording failed to upload."
        case .interrupted: "Recording stopped — your microphone disconnected"
        case .submitting: "Handing in your answers…"
        case .failed: error?.message ?? "Something went wrong on our side."
        }
    }

    // MARK: Preparation (US-10.03)

    /// Reads the voice consent and the microphone permission (AC-10.03.1, AC-10.03.3).
    public func prepare() async {
        let consents = await (try? profiles.consents()) ?? [:]
        needsConsent = consents[.voiceRecordings] != true
        if devices.microphone.permission == .denied {
            stage = .microphoneDenied
        }
    }

    /// Back from Settings: microphone access that is now on returns to the preparation (AC-10.03.3).
    public func refreshPermission() {
        if stage == .microphoneDenied, devices.microphone.permission == .granted {
            stage = .preparing
        }
    }

    /// "Check microphone": three seconds that are not saved; the level shows the microphone hears (AC-10.03.2).
    public func checkMicrophone() async {
        guard await devices.microphone.request() else {
            stage = .microphoneDenied
            return
        }
        micCheck = .checking
        levels = []
        var loudest = 0.0
        do {
            micSample = try await devices.recorder.record(seconds: 3) { [weak self] level in
                loudest = max(loudest, level)
                self?.push(level)
            }
            micCheck = loudest > 0.05 ? .heard : .silent
        } catch {
            micCheck = .failed
        }
    }

    public var canStart: Bool {
        stage == .preparing && (!needsConsent || consentGiven) && !steps.isEmpty
    }

    /// Records the consent, asks for the microphone and runs the set.
    public func start() async {
        guard canStart else { return }
        isLeft = false
        if needsConsent {
            do {
                try await profiles.recordConsent(.voiceRecordings, granted: true)
                needsConsent = false
            } catch {
                self.error = error
                return
            }
        }
        guard await devices.microphone.request() else {
            stage = .microphoneDenied
            return
        }
        stage = .intro
        await devices.prompts.play(interview?.scenarioAudioURL ?? itemSet?.speaking.scenarioAudioURL)
        await run()
    }

    private var isStopped: Bool {
        isLeft || Task.isCancelled
    }

    /// Plays, records and uploads every step from the current one, then hands the set in.
    private func run() async {
        while index < steps.count, !isStopped {
            let step = steps[index]
            if pending == nil {
                stage = .prompt
                await devices.prompts.play(step.audioURL)
                guard !isStopped else { return }
                await devices.prompts.beep()
                guard !isStopped, let audio = await record(step) else { return }
                pending = audio
            }
            guard await upload(step) else { return }
            index += 1
        }
        guard !isStopped else { return }
        await submit()
    }

    private func record(_ step: Step) async -> RecordedAudio? {
        stage = .recording
        levels = []
        let seconds = max(0.3, Double(step.seconds) * devices.timeScale)
        recordingSeconds = seconds
        recordingEndsAt = now().addingTimeInterval(seconds)
        defer { recordingEndsAt = nil }
        do {
            return try await devices.recorder.record(seconds: seconds) { [weak self] level in
                self?.push(level)
            }
        } catch {
            // AC-10.03.4: the answers already uploaded stay; a new attempt starts over.
            if !isStopped {
                stage = .interrupted
            }
            return nil
        }
    }

    private func push(_ level: Double) {
        levels.append(min(1, max(0, level)))
        if levels.count > 32 {
            levels.removeFirst(levels.count - 32)
        }
    }

    /// Three tries with a growing pause, then "Retry upload"; the recording stays until it is saved (AC-10.04.2).
    private func upload(_ step: Step) async -> Bool {
        guard let audio = pending else { return true }
        stage = .uploading
        for attempt in 0 ..< 3 {
            do {
                let recordingId: UUID
                if let pendingRecordingId {
                    recordingId = pendingRecordingId
                } else {
                    recordingId = try await speech.upload(audio)
                    pendingRecordingId = recordingId
                }
                try await attach(recordingId, itemId: step.itemId)
                store.save(itemId: step.itemId, recordingId: recordingId, submissionId: submission.id)
                pending = nil
                pendingRecordingId = nil
                return true
            } catch {
                self.error = error
                if attempt < 2 {
                    try? await sleep(.milliseconds(400 << attempt))
                }
            }
        }
        stage = .uploadFailed
        return false
    }

    /// Binds the recording with `If-Match`; a stale ETag reloads the submission once.
    private func attach(_ recordingId: UUID, itemId: UUID) async throws(APIError) {
        do {
            etag = try await assessment.attachRecording(
                submissionId: submission.id, itemId: itemId, recordingId: recordingId, version: etag,
            )
        } catch .server(status: 412, _, _) {
            let fresh = try await assessment.submission(id: submission.id)
            etag = try await assessment.attachRecording(
                submissionId: submission.id, itemId: itemId, recordingId: recordingId, version: fresh.version,
            )
        }
    }

    /// "Retry upload" after three failed tries.
    public func retryUpload() async {
        guard stage == .uploadFailed else { return }
        isLeft = false
        await run()
    }

    private func submit() async {
        stage = .submitting
        do {
            let submitted = try await assessment.submit(submissionId: submission.id, idempotencyKey: submitKey)
            onSubmitted?(submitted)
        } catch {
            self.error = error
            stage = .failed
        }
    }

    /// "Try again" after a failed hand-in.
    public func retrySubmit() async {
        guard stage == .failed else { return }
        isLeft = false
        await submit()
    }

    /// Leaving the screen stops the prompt, the microphone and the rest of the set.
    public func cancel() {
        isLeft = true
        devices.recorder.cancel()
        devices.prompts.stop()
    }
}
