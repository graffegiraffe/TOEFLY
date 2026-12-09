import Foundation
import Observation
import ToeflyCore

/// The Writing player (docs/07-ux-ui.md §5.9 items 9–10, §3.12, §6.3): the task, the essay with a word count, a
/// 7:00 or 10:00 countdown for the draft and the comments of the previous version for Attempt 2 and 3. The draft is
/// saved two seconds after typing stops, every 10 s while something is unsaved and when the screen goes away.
@MainActor
@Observable
public final class WritingEditorViewModel {
    public enum SaveState: Equatable {
        case idle, saving, saved, failed
    }

    public private(set) var submission: Submission
    public let itemSet: OpenItemSet?
    public var text: String {
        didSet {
            if text != oldValue {
                secondsSinceEdit = 0
            }
        }
    }

    public private(set) var elapsed: Int
    public private(set) var saveState: SaveState = .idle
    /// AC-09.02.3: "Your response is very short. Submit anyway?".
    public var isConfirmingShort = false
    public private(set) var isSubmitting = false
    public private(set) var error: APIError?
    /// The review takes the place of the editor (AC-09.02.4).
    public var onSubmitted: ((Submission) -> Void)?

    private let repository: any AssessmentRepository
    private let makeKey: @Sendable () -> String
    private var savedText: String
    private var etag: Int
    private var secondsSinceEdit = 0
    private let submitKey: String

    public init(
        submission: Submission,
        itemSet: OpenItemSet?,
        repository: any AssessmentRepository,
        makeKey: @escaping @Sendable () -> String = { UUID().uuidString.lowercased() },
    ) {
        self.submission = submission
        self.itemSet = itemSet
        self.repository = repository
        self.makeKey = makeKey
        let draft = submission.currentVersion
        text = draft?.text ?? ""
        savedText = draft?.text ?? ""
        elapsed = draft?.activeSeconds ?? 0
        etag = submission.version
        submitKey = makeKey()
    }

    public var draft: SubmissionVersion? {
        submission.currentVersion
    }

    public var isRevision: Bool {
        (draft?.versionNo ?? 1) > 1
    }

    public var isEmail: Bool {
        submission.taskType == .writeEmail
    }

    public var stimulus: WritingStimulus {
        itemSet?.writing ?? WritingStimulus()
    }

    /// "Write an Email" or "Academic Discussion · Attempt 2".
    public var title: String {
        submission.taskType.label + (isRevision ? " · \(draft?.label ?? "")" : "")
    }

    public var wordCount: Int {
        WritingText.countWords(text)
    }

    /// The discussion hint, nil for an email (AC-09.03.3).
    public var minWords: Int? {
        isEmail ? nil : stimulus.minWords ?? WritingText.discussionMinWords
    }

    /// "Word count: 87"; a discussion under its minimum reads "Word count: 87/100".
    public var wordCountText: String {
        if let minWords, wordCount < minWords {
            return "Word count: \(wordCount)/\(minWords)"
        }
        return "Word count: \(wordCount)"
    }

    public var meetsMinimum: Bool {
        minWords.map { wordCount >= $0 } ?? false
    }

    public var timeLimit: Int {
        submission.timeLimitSeconds ?? stimulus.timeLimitSeconds ?? submission.taskType.writingTimeLimit
    }

    /// The countdown of the draft; Attempt 2 and 3 have none (AC-11.05.1).
    public var timer: (text: String, overtime: Bool)? {
        isRevision ? nil : WritingText.timer(limit: timeLimit, elapsed: elapsed)
    }

    public var saveText: String? {
        switch saveState {
        case .idle: nil
        case .saving: "Saving…"
        case .saved: "Saved"
        case .failed: "Not saved yet. We'll try again."
        }
    }

    /// The comments of the version being revised, shown read-only next to the editor (AC-11.05.1).
    public var previousComments: [InlineAnnotation] {
        guard isRevision, let number = draft?.versionNo else { return [] }
        return submission.version(number - 1)?.shownEvaluation?.annotations ?? []
    }

    public var canSubmit: Bool {
        wordCount > 0 && !isSubmitting
    }

    /// One second of active time: saves after two quiet seconds or every 10 s; an exam draft goes in at 0:00.
    public func tick() async {
        elapsed += 1
        secondsSinceEdit += 1
        if text != savedText, secondsSinceEdit >= 2 || elapsed % 10 == 0 {
            await save()
        }
        if submission.isExam, !isRevision, elapsed >= timeLimit, !isSubmitting {
            await submit()
        }
    }

    /// Saves the draft when it changed; a stale ETag reloads the submission and repeats once.
    public func save() async {
        let current = text
        guard current != savedText, saveState != .saving else { return }
        saveState = .saving
        do {
            etag = try await put(current, version: etag)
        } catch .server(status: 412, _, _) {
            do {
                let fresh = try await repository.submission(id: submission.id)
                guard fresh.currentVersion?.status == .draft else {
                    saveState = .failed
                    onSubmitted?(fresh)
                    return
                }
                etag = try await put(current, version: fresh.version)
            } catch {
                saveState = .failed
                return
            }
        } catch {
            saveState = .failed
            return
        }
        savedText = current
        saveState = text == current ? .saved : .idle
    }

    private func put(_ value: String, version: Int) async throws(APIError) -> Int {
        try await repository.saveDraft(
            submissionId: submission.id,
            text: value,
            elapsedSeconds: elapsed,
            version: version,
        )
    }

    /// "Submit": a short email asks first in Practice (AC-09.02.3).
    public func requestSubmit() async {
        if isEmail, !submission.isExam, wordCount < WritingText.shortEmailWords {
            isConfirmingShort = true
        } else {
            await submit()
        }
    }

    /// Saves, hands the version in and shows the review (AC-09.02.4).
    public func submit() async {
        isConfirmingShort = false
        guard !isSubmitting else { return }
        isSubmitting = true
        error = nil
        await save()
        do {
            let submitted = try await repository.submit(submissionId: submission.id, idempotencyKey: submitKey)
            submission = submitted
            isSubmitting = false
            onSubmitted?(submitted)
        } catch {
            self.error = error
            isSubmitting = false
        }
    }
}
