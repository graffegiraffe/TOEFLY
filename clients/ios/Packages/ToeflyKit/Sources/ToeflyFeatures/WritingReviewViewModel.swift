import Foundation
import Observation
import ToeflyCore

/// Waits for the AI check of a submission (AC-11.03.1): one SSE stream lasts until the check ends there, a failed
/// stream falls back to polling every 3 s; after 60 s the screen says it takes longer than usual (AC-11.03.6), even
/// while the stream is still open.
@MainActor
struct EvaluationFollower {
    let repository: any AssessmentRepository
    let sleep: @Sendable (Duration) async throws -> Void
    let now: @Sendable () -> Date
    /// Returns when the check counts as slow.
    let slowAfter: @Sendable () async -> Void

    /// Reloads the submission until its current version is no longer being checked.
    func follow(
        _ submission: Submission,
        update: (Submission) -> Void,
        slow: @escaping () -> Void,
    ) async {
        let watch = Task { @MainActor in
            await slowAfter()
            if !Task.isCancelled {
                slow()
            }
        }
        defer { watch.cancel() }
        var current = submission
        while current.currentVersion?.status.isChecking == true, !Task.isCancelled {
            let round = now()
            do {
                try await repository.nextEvaluationEvent(submissionId: current.id)
            } catch {
                try? await sleep(.seconds(3))
            }
            guard !Task.isCancelled else { return }
            if let fresh = try? await repository.submission(id: current.id) {
                current = fresh
                update(fresh)
            }
            // A stream that ends at once (a proxy closing it) waits like the poll.
            if current.currentVersion?.status.isChecking == true, now().timeIntervalSince(round) < 3 {
                try? await sleep(.seconds(3))
            }
        }
    }
}

/// The Writing review (docs/07-ux-ui.md §5.10, US-11.03, US-11.05): the rubric score of the chosen version, its
/// inline comments numbered in the text and listed below, the change against the previous version and the next
/// attempt.
@MainActor
@Observable
public final class WritingReviewViewModel {
    public enum Filter: String, CaseIterable, Sendable {
        case all = "All", grammar = "Grammar", vocabulary = "Vocabulary", spelling = "Spelling"
        case coherence = "Coherence"

        func matches(_ category: MistakeCategory) -> Bool {
            switch self {
            case .all: true
            case .grammar: category == .grammar
            case .vocabulary: category == .vocabulary
            case .spelling: category == .spelling
            case .coherence: category == .coherence || category == .taskResponse
            }
        }
    }

    public private(set) var submission: Submission
    public let itemSet: OpenItemSet?
    public var selectedVersionNo: Int
    public var filter: Filter = .all
    public var showsComparison = false
    /// AC-11.03.6.
    public private(set) var isSlow = false
    public private(set) var isStartingRevision = false
    public private(set) var error: APIError?
    /// Attempt 2 or 3 is open: the editor takes the place of the review (AC-11.05.1).
    public var onRevise: ((Submission) -> Void)?

    private let repository: any AssessmentRepository
    private let follower: EvaluationFollower
    private let makeKey: @Sendable () -> String

    public init(
        submission: Submission,
        itemSet: OpenItemSet?,
        repository: any AssessmentRepository,
        sleep: @escaping @Sendable (Duration) async throws -> Void = { try await Task.sleep(for: $0) },
        now: @escaping @Sendable () -> Date = Date.init,
        slowAfter: @escaping @Sendable () async -> Void = { try? await Task.sleep(for: .seconds(60)) },
        makeKey: @escaping @Sendable () -> String = { UUID().uuidString.lowercased() },
    ) {
        self.submission = submission
        self.itemSet = itemSet
        self.repository = repository
        self.makeKey = makeKey
        follower = EvaluationFollower(repository: repository, sleep: sleep, now: now, slowAfter: slowAfter)
        selectedVersionNo = submission.currentVersionNo
    }

    public var title: String {
        "\(submission.taskType.label): \(itemSet?.topic ?? "")"
    }

    public var versions: [SubmissionVersion] {
        submission.versions
    }

    public var selected: SubmissionVersion? {
        submission.version(selectedVersionNo) ?? submission.currentVersion
    }

    public var isChecking: Bool {
        selected?.status.isChecking == true
    }

    public var isDeferred: Bool {
        selected?.status == .evaluationDeferred
    }

    public var evaluation: Evaluation? {
        selected?.shownEvaluation
    }

    /// "3.5", the effective score (the tutor's when there is one).
    public var scoreText: String? {
        selected?.score.map(WritingText.score)
    }

    /// "+0.5 since Draft" (AC-11.05.2).
    public var deltaText: String? {
        guard let selected, selected.versionNo > 1, let delta = selected.scoreDelta else { return nil }
        let previous = submission.version(selected.versionNo - 1)?.label ?? "the last version"
        return "\(WritingText.delta(delta)) since \(previous)"
    }

    public var criteria: [(title: String, level: Int)] {
        (evaluation?.criteria ?? []).map {
            (WritingText.criterionTitle($0.criterion, taskType: submission.taskType), $0.level)
        }
    }

    /// The comments of the chosen version in text order, numbered like their markers.
    public var comments: [InlineAnnotation] {
        let text = selected?.text ?? ""
        return (evaluation?.annotations ?? []).sorted {
            (WritingText.range(of: $0, in: text)?.lowerBound ?? .max) <
                (WritingText.range(of: $1, in: text)?.lowerBound ?? .max)
        }
    }

    public var filteredComments: [InlineAnnotation] {
        comments.filter { filter.matches($0.category) }
    }

    /// The number of a comment's marker (1-based, in text order).
    public func number(of annotation: InlineAnnotation) -> Int {
        (comments.firstIndex { $0.id == annotation.id } ?? 0) + 1
    }

    /// The essay split by the anchored comments of the filter.
    public var segments: [WritingText.Segment] {
        let anchored = filteredComments.filter { $0.status != .fixed }
        return WritingText.segments(selected?.text ?? "", annotations: anchored)
    }

    /// "Spelling: 3 mistakes (spellcheck was off)".
    public var spellingText: String? {
        let count = comments.count { $0.category == .spelling }
        guard count > 0 else { return nil }
        return "Spelling: \(count) mistake\(count == 1 ? "" : "s") (spellcheck was off)"
    }

    public var comparison: [WritingText.DiffPiece]? {
        guard let selected, selected.versionNo > 1, let previous = submission.version(selected.versionNo - 1)
        else { return nil }
        return WritingText.diff(previous.text, selected.text)
    }

    /// "Start Attempt 2" for an evaluated Practice draft; nil after Attempt 3 or in an exam (AC-11.05.1, .3, .4).
    public var reviseTitle: String? {
        guard !submission.isExam, let current = submission.currentVersion, current.status.isEvaluated,
              selectedVersionNo == current.versionNo, current.versionNo < 3 else { return nil }
        return "Start Attempt \(current.versionNo + 1)"
    }

    /// After Attempt 3 (AC-11.05.3).
    public var isFinished: Bool {
        (submission.currentVersion?.versionNo ?? 0) >= 3 && submission.currentVersion?.status.isEvaluated == true
    }

    /// Follows the check until the score is there.
    public func follow() async {
        await follower.follow(submission) { fresh in
            submission = fresh
            selectedVersionNo = fresh.currentVersionNo
        } slow: { [weak self] in
            self?.isSlow = true
        }
    }

    public func startRevision() async {
        guard reviseTitle != nil, !isStartingRevision else { return }
        isStartingRevision = true
        error = nil
        do {
            try await repository.createVersion(submissionId: submission.id, idempotencyKey: makeKey())
            let fresh = try await repository.submission(id: submission.id)
            submission = fresh
            isStartingRevision = false
            onRevise?(fresh)
        } catch {
            self.error = error
            isStartingRevision = false
        }
    }
}
