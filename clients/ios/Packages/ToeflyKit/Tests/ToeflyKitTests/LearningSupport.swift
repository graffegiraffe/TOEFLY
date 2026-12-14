import Foundation
import Testing
@testable import ToeflyCore
@testable import ToeflyFeatures

/// The phase 12c repositories over one fixture backend, through the generated clients and the real middlewares.
struct LearningFixture {
    let backend: FixtureBackend
    let profiles: LiveProfileRepository
    let planning: LivePlanningRepository
    let assessment: LiveAssessmentRepository
    let speech: LiveSpeechRepository
    let content: LiveContentRepository
    let tutor: LiveTutorRepository
    let store: InMemorySpeakingResponseStore
    let exams: LiveMockExamRepository
    let vocabulary: LiveVocabularyRepository

    init(
        _ scenario: FixtureScenario = .withPlan,
        seeded: Bool = true,
        now: @escaping @Sendable () -> Date = Date.init,
    ) {
        backend = FixtureBackend(scenario: scenario, now: now)
        let clients = APIClients(
            configuration: .local,
            transport: FixtureTransport(backend: backend),
            tokens: StaticTokens(),
        )
        let zone: @Sendable () -> TimeZone = { minsk }
        profiles = LiveProfileRepository(client: clients.profile, timeZone: zone)
        planning = LivePlanningRepository(client: clients.planning, timeZone: zone)
        assessment = LiveAssessmentRepository(client: clients.assessment)
        speech = LiveSpeechRepository(client: clients.speech, uploader: FixtureUploader())
        content = LiveContentRepository(client: clients.content)
        tutor = LiveTutorRepository(client: clients.tutor)
        exams = LiveMockExamRepository(client: clients.mockexam)
        vocabulary = LiveVocabularyRepository(client: clients.vocabulary)
        store = InMemorySpeakingResponseStore(seed: seeded ? FixtureBackend.seededSpeakingResponses : [:])
    }

    @MainActor
    func services(
        recorder: StubAudioRecorder = StubAudioRecorder(sleep: noSleep),
        prompts: StubPromptPlayer = StubPromptPlayer(sleep: noSleep),
        microphone: StubMicrophone = StubMicrophone(),
        speech: (any SpeechRepository)? = nil,
        assessment: (any AssessmentRepository)? = nil,
        exams: (any MockExamRepository)? = nil,
        memory: any ExamRunnerStore = ExamRunnerMemory.volatile(),
        sleep: @escaping @Sendable (Duration) async throws -> Void = noSleep,
    ) -> LearningServices {
        LearningServices(
            assessment: assessment ?? self.assessment,
            speech: speech ?? self.speech,
            content: content,
            tutor: tutor,
            speakingStore: store,
            speakingDevices: { SpeakingDevices(
                recorder: recorder,
                prompts: prompts,
                microphone: microphone,
                timeScale: 0.01,
            ) },
            sleep: sleep,
            exams: exams ?? self.exams,
            examMemory: memory,
            vocabulary: vocabulary,
        )
    }

    func task(_ title: String) async throws -> WeekTask {
        let week = try await planning.week(id: weekThree)
        return try #require(week.tasks.first { $0.title == title })
    }

    func itemSet(_ type: TaskType) async throws -> OpenItemSet {
        let id = try #require(ItemSet.all.first { $0.taskType == type.rawValue }.flatMap { UUID(uuidString: $0.id) })
        return try await content.openItemSet(id: id)
    }
}

let noSleep: @Sendable (Duration) async throws -> Void = { _ in }

/// Twenty-four words with the mistake the fixture check comments on.
let emailText = "Hi Daniel, I am sorry I miss the meeting yesterday because my bus broke down. "
    + "What did the group decide? I can make the slides for our project."

/// Assessment calls that fail on demand around the fixture repository.
final class FlakyAssessment: AssessmentRepository, @unchecked Sendable {
    let inner: any AssessmentRepository
    private let lock = NSLock()
    private var _staleSaves = 0
    private var _failedStreams = 0
    private var _failedSaves = 0
    private var _quietStreams = 0
    private var _failedAttaches = 0
    private var _failSubmit = false
    private var _holdsStreams = false
    private var held: [CheckedContinuation<Void, Never>] = []

    init(_ inner: any AssessmentRepository) {
        self.inner = inner
    }

    var staleSaves: Int {
        get { lock.withLock { _staleSaves } }
        set { lock.withLock { _staleSaves = newValue } }
    }

    var failedStreams: Int {
        get { lock.withLock { _failedStreams } }
        set { lock.withLock { _failedStreams = newValue } }
    }

    /// Event streams that end at once without an event.
    var quietStreams: Int {
        get { lock.withLock { _quietStreams } }
        set { lock.withLock { _quietStreams = newValue } }
    }

    /// Draft saves that fail as offline.
    var failedSaves: Int {
        get { lock.withLock { _failedSaves } }
        set { lock.withLock { _failedSaves = newValue } }
    }

    /// Recording attaches that fail as offline.
    var failedAttaches: Int {
        get { lock.withLock { _failedAttaches } }
        set { lock.withLock { _failedAttaches = newValue } }
    }

    var failSubmit: Bool {
        get { lock.withLock { _failSubmit } }
        set { lock.withLock { _failSubmit = newValue } }
    }

    private func take(_ counter: ReferenceWritableKeyPath<FlakyAssessment, Int>) -> Bool {
        lock.withLock {
            guard self[keyPath: counter] > 0 else { return false }
            self[keyPath: counter] -= 1
            return true
        }
    }

    func submission(weekTaskId: UUID) async throws(APIError) -> SubmissionSummary? {
        try await inner.submission(weekTaskId: weekTaskId)
    }

    func createExamSubmission(itemSetId: UUID, examSessionId: UUID, idempotencyKey: String) async throws(APIError)
        -> Submission {
        try await inner.createExamSubmission(
            itemSetId: itemSetId,
            examSessionId: examSessionId,
            idempotencyKey: idempotencyKey,
        )
    }

    func createSubmission(itemSetId: UUID, weekTaskId: UUID?, interviewSessionId: UUID?) async throws(APIError)
        -> Submission {
        try await inner.createSubmission(
            itemSetId: itemSetId,
            weekTaskId: weekTaskId,
            interviewSessionId: interviewSessionId,
        )
    }

    func submission(id: UUID) async throws(APIError) -> Submission {
        try await inner.submission(id: id)
    }

    func saveDraft(submissionId: UUID, text: String, elapsedSeconds: Int, version: Int) async throws(APIError) -> Int {
        if take(\._staleSaves) {
            throw .server(status: 412, title: "Version mismatch", traceId: nil)
        }
        if take(\._failedSaves) {
            throw .offline
        }
        return try await inner.saveDraft(
            submissionId: submissionId,
            text: text,
            elapsedSeconds: elapsedSeconds,
            version: version,
        )
    }

    func attachRecording(
        submissionId: UUID,
        itemId: UUID,
        recordingId: UUID,
        version: Int,
    ) async throws(APIError) -> Int {
        if take(\._failedAttaches) {
            throw .offline
        }
        return try await inner.attachRecording(
            submissionId: submissionId,
            itemId: itemId,
            recordingId: recordingId,
            version: version,
        )
    }

    func submit(submissionId: UUID, idempotencyKey: String) async throws(APIError) -> Submission {
        if failSubmit {
            throw .offline
        }
        return try await inner.submit(submissionId: submissionId, idempotencyKey: idempotencyKey)
    }

    func createVersion(submissionId: UUID, idempotencyKey: String) async throws(APIError) {
        try await inner.createVersion(submissionId: submissionId, idempotencyKey: idempotencyKey)
    }

    /// Event streams stay open until `releaseStreams()`.
    func holdStreams() {
        lock.withLock { _holdsStreams = true }
    }

    func releaseStreams() {
        let waiting = lock.withLock {
            _holdsStreams = false
            defer { held = [] }
            return held
        }
        waiting.forEach { $0.resume() }
    }

    func nextEvaluationEvent(submissionId: UUID) async throws(APIError) {
        await withCheckedContinuation { (continuation: CheckedContinuation<Void, Never>) in
            let holds = lock.withLock {
                if _holdsStreams {
                    held.append(continuation)
                }
                return _holdsStreams
            }
            if !holds {
                continuation.resume()
            }
        }
        if take(\._failedStreams) {
            throw .offline
        }
        if take(\._quietStreams) {
            return
        }
        try await inner.nextEvaluationEvent(submissionId: submissionId)
    }
}

/// Uploads that fail a given number of times.
final class FlakySpeech: SpeechRepository, @unchecked Sendable {
    let inner: any SpeechRepository
    private let lock = NSLock()
    private var _failures: Int
    private var _uploads = 0

    init(_ inner: any SpeechRepository, failures: Int) {
        self.inner = inner
        _failures = failures
    }

    var failures: Int {
        get { lock.withLock { _failures } }
        set { lock.withLock { _failures = newValue } }
    }

    var uploads: Int {
        lock.withLock { _uploads }
    }

    func upload(_ audio: RecordedAudio) async throws(APIError) -> UUID {
        let fail = lock.withLock {
            _uploads += 1
            guard _failures > 0 else { return false }
            _failures -= 1
            return true
        }
        if fail {
            throw .offline
        }
        return try await inner.upload(audio)
    }

    func recording(id: UUID) async throws(APIError) -> RecordingInfo {
        try await inner.recording(id: id)
    }

    func pronunciation(recordingId: UUID) async throws(APIError) -> Pronunciation? {
        try await inner.pronunciation(recordingId: recordingId)
    }

    func transcript(recordingId: UUID) async throws(APIError) -> Transcript? {
        try await inner.transcript(recordingId: recordingId)
    }
}

/// Prompts that leave the screen while the second one (the first sentence after the situation) plays.
@MainActor
final class LeavingPrompts: PromptPlaying {
    var onSecondPlay: (() -> Void)?
    private(set) var plays = 0
    private(set) var beeps = 0

    func play(_: URL?) async {
        plays += 1
        if plays == 2 {
            onSecondPlay?()
        }
    }

    func beep() async {
        beeps += 1
    }

    func stop() {}
}
