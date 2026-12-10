import Foundation
import Observation
import ToeflyCore

/// The answers of one closed task of an exam module go to mockexam-service, which forwards them to practice-service
/// (docs/05-api-contracts.md §6.9). The Practice player model keeps drawing and buffering them unchanged: this
/// adapter gives it the attempt the module carries and turns its saves into exam answers. There is no version check,
/// so the version is a counter; an answer to a module that is gone is dropped and reported.
struct ExamAttemptRepository: PracticeRepository {
    let attempt: PracticeAttempt
    let moduleId: UUID
    let sessionId: UUID
    let exams: any MockExamRepository
    let onGone: @Sendable (ExamProblem) -> Void

    func openAttempt(itemSetId _: UUID, weekTaskId _: UUID?) async throws(APIError) -> PracticeAttempt {
        attempt
    }

    func attempt(id _: UUID) async throws(APIError) -> PracticeAttempt {
        attempt
    }

    func recordAnswer(_ answer: Answer, itemId: UUID, attemptId _: UUID, version: Int) async throws(APIError) -> Int {
        if let problem = try await exams
            .recordAnswer(answer, itemId: itemId, moduleId: moduleId, sessionId: sessionId) {
            onGone(problem)
            return version
        }
        return version + 1
    }

    /// The exam API has no "clear": an empty answer of the type of the task takes its place.
    func clearAnswer(itemId: UUID, attemptId: UUID, version: Int) async throws(APIError) -> Int {
        let empty: Answer = switch attempt.taskType {
        case .completeTheWords: .text("")
        case .buildASentence: .sequence([])
        default: .choice([])
        }
        return try await recordAnswer(empty, itemId: itemId, attemptId: attemptId, version: version)
    }

    /// The module timer is the server's; active time is not tracked in Exam.
    func heartbeat(_: Heartbeat, attemptId _: UUID) async throws(APIError) {}

    func submit(attemptId _: UUID, idempotencyKey _: String, finalAnswers _: [UUID: Answer]) async throws(APIError)
        -> AttemptReview {
        throw APIError.unexpected
    }

    func review(attemptId _: UUID) async throws(APIError) -> AttemptReview {
        throw APIError.unexpected
    }
}

extension APIError {
    static let unexpected = APIError.server(status: 0, title: nil, traceId: nil)
}

/// A Writing or Speaking task inside an exam module (docs/05-api-contracts.md §6.9): an `EXAM` submission with the
/// session id in assessment-service, shown in the same editor or Speaking player as in Practice, without a way out.
/// The diagnostic plays only the items of `itemOrdinals` (docs/03 §9.1).
@MainActor
@Observable
public final class ExamProductionViewModel {
    public enum Stage {
        case loading
        case failed(APIError)
        case writing(WritingEditorViewModel)
        case speaking(SpeakingPlayerViewModel)
        /// Handed in: the runner moves on.
        case done
    }

    public let production: ExamProduction
    public private(set) var stage: Stage = .loading
    public private(set) var submissionId: UUID?
    /// The submission exists: the runner hands it in with the module even when the time runs out first.
    var onCreated: ((UUID) -> Void)?
    var onDone: ((UUID) -> Void)?

    private let sessionId: UUID
    private let moduleId: UUID
    private let services: LearningServices
    private let profiles: any ProfileRepository
    private let memory: any ExamRunnerStore
    private let makeKey: @Sendable () -> String

    init(
        production: ExamProduction,
        sessionId: UUID,
        moduleId: UUID,
        services: LearningServices,
        profiles: any ProfileRepository,
        memory: any ExamRunnerStore,
        makeKey: @escaping @Sendable () -> String,
    ) {
        self.production = production
        self.sessionId = sessionId
        self.moduleId = moduleId
        self.services = services
        self.profiles = profiles
        self.memory = memory
        self.makeKey = makeKey
    }

    public var isSpeaking: Bool {
        production.taskType.isSpeaking
    }

    /// Speaking before its first recording: the consent, the microphone check or the denied microphone, where the
    /// diagnostic offers "Skip speaking" (AC-03.01.4).
    public var isPreparingSpeaking: Bool {
        guard case let .speaking(player) = stage else { return false }
        return player.stage == .preparing || player.stage == .microphoneDenied
    }

    public func load() async {
        stage = .loading
        do {
            let id = try await submission()
            submissionId = id
            onCreated?(id)
            let submission = try await services.assessment.submission(id: id)
            guard submission.currentVersion?.status == .draft else {
                stage = .done
                onDone?(id)
                return
            }
            let itemSet = try await services.content.openItemSet(id: production.itemSetId)
            try await show(submission, itemSet: Self.only(production.itemOrdinals, of: itemSet))
        } catch {
            stage = .failed(error)
        }
    }

    private func submission() async throws(APIError) -> UUID {
        let itemSetId = production.itemSetId
        if let known = production.submissionId
            ?? memory.submission(itemSetId: itemSetId, moduleId: moduleId, sessionId: sessionId) {
            return known
        }
        let key = memory.creationKey(itemSetId: itemSetId, moduleId: moduleId, sessionId: sessionId, make: makeKey)
        let created = try await services.assessment.createExamSubmission(
            itemSetId: itemSetId,
            examSessionId: sessionId,
            idempotencyKey: key,
        )
        memory.setSubmission(created.id, itemSetId: itemSetId, moduleId: moduleId, sessionId: sessionId)
        return created.id
    }

    private func show(_ submission: Submission, itemSet: OpenItemSet) async throws(APIError) {
        if submission.taskType.isWriting {
            let editor = WritingEditorViewModel(
                submission: submission,
                itemSet: itemSet,
                repository: services.assessment,
            )
            editor.onSubmitted = { [weak self] submitted in self?.handedIn(submitted.id) }
            stage = .writing(editor)
            return
        }
        var interview: InterviewSession?
        if submission.taskType == .takeAnInterview {
            interview = try await services.tutor.startInterview(itemSetId: submission.itemSetId, weekTaskId: nil)
                .only(production.itemOrdinals)
        }
        let player = SpeakingPlayerViewModel(
            submission: submission,
            itemSet: itemSet,
            interview: interview,
            assessment: services.assessment,
            speech: services.speech,
            profiles: profiles,
            devices: services.speakingDevices(),
            store: services.speakingStore,
            sleep: services.sleep,
        )
        player.onSubmitted = { [weak self] submitted in self?.handedIn(submitted.id) }
        stage = .speaking(player)
        await player.prepare()
    }

    private func handedIn(_ id: UUID) {
        stage = .done
        onDone?(id)
    }

    /// The time of the module is up: the editor saves its text, the Speaking player stops, and a draft goes in as it
    /// was last saved (AC-06.02.2). Returns whether the submission is handed in.
    func handInDraft() async -> Bool {
        guard let submissionId else { return false }
        switch stage {
        case let .writing(editor):
            _ = await editor.save()
        case let .speaking(player):
            player.cancel()
        case .done:
            return true
        default:
            break
        }
        do {
            let submission = try await services.assessment.submission(id: submissionId)
            if submission.currentVersion?.status == .draft {
                _ = try await services.assessment.submit(submissionId: submissionId, idempotencyKey: makeKey())
            }
            stage = .done
            return true
        } catch {
            return false
        }
    }

    /// The set with only the items of `ordinals`; empty keeps all of them.
    static func only(_ ordinals: [Int], of itemSet: OpenItemSet) -> OpenItemSet {
        guard !ordinals.isEmpty else { return itemSet }
        var set = itemSet
        set.speakingItems = itemSet.speakingItems.filter { ordinals.contains($0.ordinal) }
        return set
    }
}

extension InterviewSession {
    /// The questions of `ordinals`; empty keeps all of them.
    func only(_ ordinals: [Int]) -> InterviewSession {
        guard !ordinals.isEmpty else { return self }
        var session = self
        session.questions = questions.filter { ordinals.contains($0.ordinal) }
        return session
    }
}
