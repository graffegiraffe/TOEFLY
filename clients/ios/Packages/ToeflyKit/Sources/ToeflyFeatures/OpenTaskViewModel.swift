import Foundation
import Observation
import ToeflyCore

/// What the Writing and Speaking screens need (phase 12c).
@MainActor
public struct LearningServices {
    public var assessment: any AssessmentRepository
    public var speech: any SpeechRepository
    public var content: any ContentRepository
    public var tutor: any TutorRepository
    public var speakingStore: any SpeakingResponseStore
    public var speakingDevices: @MainActor () -> SpeakingDevices
    public var sleep: @Sendable (Duration) async throws -> Void
    /// The diagnostic and the mock exam (phase 12d); without them those screens open later.
    public var exams: (any MockExamRepository)?
    /// The screen of each exam module and its Writing and Speaking submissions between launches.
    public var examMemory: any ExamRunnerStore
    /// The dictionary and the FSRS reviews (phase 12d).
    public var vocabulary: (any VocabularyRepository)?

    public init(
        assessment: any AssessmentRepository,
        speech: any SpeechRepository,
        content: any ContentRepository,
        tutor: any TutorRepository,
        speakingStore: any SpeakingResponseStore,
        speakingDevices: @escaping @MainActor () -> SpeakingDevices,
        sleep: @escaping @Sendable (Duration) async throws -> Void = { try await Task.sleep(for: $0) },
        exams: (any MockExamRepository)? = nil,
        examMemory: any ExamRunnerStore = ExamRunnerMemory.volatile(),
        vocabulary: (any VocabularyRepository)? = nil,
    ) {
        self.assessment = assessment
        self.speech = speech
        self.content = content
        self.tutor = tutor
        self.speakingStore = speakingStore
        self.speakingDevices = speakingDevices
        self.sleep = sleep
        self.exams = exams
        self.examMemory = examMemory
        self.vocabulary = vocabulary
    }
}

/// A Writing or Speaking task of the week (docs/07-ux-ui.md §4.4 `/tasks/$weekTaskId`): continues the submission
/// of the task or starts one, then shows the editor or the Speaking player for a draft and the review otherwise;
/// after the hand-in the review takes the place of the player (AC-09.02.4).
@MainActor
@Observable
public final class OpenTaskViewModel {
    public enum Stage {
        case loading
        case failed(APIError)
        case unavailable(String)
        case writing(WritingEditorViewModel)
        case writingReview(WritingReviewViewModel)
        case speaking(SpeakingPlayerViewModel)
        case speakingReview(SpeakingReviewViewModel)
    }

    public let task: WeekTask
    public private(set) var stage: Stage = .loading
    public private(set) var itemSet: OpenItemSet?
    /// Planning marks the task done after a hand-in; the week and Today reload.
    public var onHandedIn: (() -> Void)?

    private let services: LearningServices
    private let profiles: any ProfileRepository

    public init(task: WeekTask, services: LearningServices, profiles: any ProfileRepository) {
        self.task = task
        self.services = services
        self.profiles = profiles
    }

    /// The context chip of Toefly Tutor for this screen (AC-17.01.2).
    public var chatContext: ChatContext? {
        switch stage {
        case let .writing(editor):
            ChatContext(type: .submissionDraft, ref: editor.submission.id, label: "Your essay · \(task.title)")
        case let .writingReview(review):
            ChatContext(type: .submissionReview, ref: review.submission.id, label: "Your essay · \(task.title)")
        case let .speaking(player):
            ChatContext(type: .submissionDraft, ref: player.submission.id, label: task.title)
        case let .speakingReview(review):
            ChatContext(type: .submissionReview, ref: review.submission.id, label: task.title)
        default:
            nil
        }
    }

    /// The editor and the Speaking player cover the tab bar like the closed-task player.
    public var isPlaying: Bool {
        switch stage {
        case .writing, .speaking: true
        default: false
        }
    }

    public func load() async {
        guard let itemSetId = task.itemSetId else {
            stage = .unavailable("This task is not available.")
            return
        }
        stage = .loading
        do {
            let submission: Submission
            if let existing = try await services.assessment.submission(weekTaskId: task.id) {
                submission = try await services.assessment.submission(id: existing.id)
            } else if task.status == .done {
                stage = .unavailable("This response is not available on this device.")
                return
            } else {
                submission = try await services.assessment.createSubmission(
                    itemSetId: itemSetId,
                    weekTaskId: task.id,
                    interviewSessionId: nil,
                )
            }
            if itemSet == nil {
                itemSet = try await services.content.openItemSet(id: submission.itemSetId)
            }
            try await show(submission)
        } catch {
            stage = .failed(error)
        }
    }

    private func show(_ submission: Submission) async throws(APIError) {
        let draft = submission.currentVersion?.status == .draft
        switch (submission.taskType.isWriting, draft) {
        case (true, true):
            let editor = WritingEditorViewModel(
                submission: submission,
                itemSet: itemSet,
                repository: services.assessment,
            )
            editor.onSubmitted = { [weak self] submitted in self?.handedIn(submitted) }
            stage = .writing(editor)
        case (true, false):
            showReview(submission)
        case (false, true):
            var interview: InterviewSession?
            if submission.taskType == .takeAnInterview {
                interview = try await services.tutor.startInterview(
                    itemSetId: submission.itemSetId,
                    weekTaskId: task.id,
                )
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
            player.onSubmitted = { [weak self] submitted in self?.handedIn(submitted) }
            stage = .speaking(player)
            await player.prepare()
        case (false, false):
            showReview(submission)
        }
    }

    private func handedIn(_ submission: Submission) {
        onHandedIn?()
        showReview(submission)
    }

    private func showReview(_ submission: Submission) {
        if submission.taskType.isWriting {
            let review = WritingReviewViewModel(
                submission: submission,
                itemSet: itemSet,
                repository: services.assessment,
                sleep: services.sleep,
            )
            review.onRevise = { [weak self] revised in
                guard let self else { return }
                let editor = WritingEditorViewModel(
                    submission: revised,
                    itemSet: itemSet,
                    repository: services.assessment,
                )
                editor.onSubmitted = { [weak self] submitted in self?.handedIn(submitted) }
                stage = .writing(editor)
            }
            stage = .writingReview(review)
        } else {
            stage = .speakingReview(SpeakingReviewViewModel(
                submission: submission,
                itemSet: itemSet,
                assessment: services.assessment,
                speech: services.speech,
                store: services.speakingStore,
                sleep: services.sleep,
            ))
        }
    }
}
