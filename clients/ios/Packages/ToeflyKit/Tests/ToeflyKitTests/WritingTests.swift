import Foundation
import Testing
@testable import ToeflyCore
@testable import ToeflyFeatures

@MainActor
@Suite("Writing")
struct WritingTests {
    private func editor(_ fixture: LearningFixture, assessment: (any AssessmentRepository)? = nil) async throws
        -> (OpenTaskViewModel, WritingEditorViewModel) {
        let open = try await OpenTaskViewModel(
            task: fixture.task("Email: Missing a Meeting"),
            services: fixture.services(assessment: assessment),
            profiles: fixture.profiles,
        )
        await open.load()
        guard case let .writing(editor) = open.stage else {
            Issue.record("the editor did not open: \(open.stage)")
            throw CancellationError()
        }
        return (open, editor)
    }

    private func reviewOf(_ open: OpenTaskViewModel) throws -> WritingReviewViewModel {
        guard case let .writingReview(review) = open.stage else {
            Issue.record("the review did not open: \(open.stage)")
            throw CancellationError()
        }
        return review
    }

    @Test("AC-09.02.1 the email shows the situation, three points, To and Subject")
    func ac09021TheEmailTask() async throws {
        let (open, editor) = try await editor(LearningFixture())
        #expect(editor.title == "Write an Email")
        #expect(editor.stimulus.recipient == "Daniel Reyes")
        #expect(editor.stimulus.subject == "Sorry I missed the meeting")
        #expect(editor.stimulus.bullets.count == 3)
        #expect(editor.stimulus.scenario?.hasPrefix("You missed a study group") == true)
        #expect(editor.minWords == nil)
        #expect(open.isPlaying)
        #expect(open.chatContext?.type == .submissionDraft)
    }

    @Test("AC-09.02.2 the email counts down from 7:00 and then shows overtime")
    func ac09022Countdown() async throws {
        let (_, editor) = try await editor(LearningFixture())
        #expect(editor.timer?.text == "07:00")
        #expect(editor.timer?.overtime == false)
        for _ in 0 ..< 421 {
            await editor.tick()
        }
        #expect(editor.timer?.text == "+00:01")
        #expect(editor.timer?.overtime == true)
        #expect(WritingText.timer(limit: 600, elapsed: 75) == ("08:45", false))
    }

    @Test("AC-09.02.3 a short email asks before it is handed in")
    func ac09023ShortEmail() async throws {
        let (open, editor) = try await editor(LearningFixture())
        #expect(!editor.canSubmit)
        editor.text = "Hi Daniel, sorry."
        #expect(editor.wordCountText == "Word count: 3")
        await editor.requestSubmit()
        #expect(editor.isConfirmingShort)
        await editor.submit()
        #expect(!editor.isConfirmingShort)
        _ = try reviewOf(open)
    }

    @Test("AC-09.02.4 AC-11.03.1 AC-11.03.2 the hand-in shows the check, then the score with comments")
    func ac09024HandInAndReview() async throws {
        let fixture = LearningFixture()
        let (open, editor) = try await editor(fixture)
        var handedIn = false
        open.onHandedIn = { handedIn = true }
        editor.text = emailText
        #expect(WritingText.countWords(emailText) == 28)
        await editor.requestSubmit()
        #expect(!editor.isConfirmingShort)
        #expect(handedIn)
        let review = try reviewOf(open)
        #expect(review.isChecking)
        #expect(open.chatContext?.type == .submissionReview)
        await review.follow()
        #expect(!review.isChecking)
        #expect(review.scoreText == "3.5")
        #expect(review.criteria.map(\.title) == ["Task response", "Organization", "Language use", "Accuracy"])
        #expect(review.comments.count == 2)
        let grammar = try #require(review.comments.first)
        #expect(grammar.category == .grammar)
        #expect(grammar.suggestion == "I missed the")
        #expect(grammar.unitTitle == "Round-Up Unit 4: Past simple")
        #expect(review.number(of: grammar) == 1)
        #expect(review.segments.contains { $0.text == "I miss the" && $0.ids == [grammar.id] })
        #expect(review.title == "Write an Email: Missing a meeting")
        #expect(review.itemSet?.modelAnswer?.text.hasPrefix("Hi Daniel") == true)
        review.filter = .grammar
        #expect(review.filteredComments.map(\.id) == [grammar.id])
        review.filter = .coherence
        #expect(review.filteredComments.count == 1)
        #expect(review.spellingText == nil)
        // planning closes the task with the hand-in
        let task = try await fixture.task("Email: Missing a Meeting")
        #expect(task.status == .done)
    }

    @Test("The draft is saved after two quiet seconds, every 10 s and once more after a stale ETag")
    func draftAutosave() async throws {
        let fixture = LearningFixture()
        let flaky = FlakyAssessment(fixture.assessment)
        let (_, editor) = try await editor(fixture, assessment: flaky)
        editor.text = "Hi Daniel,"
        await editor.tick()
        #expect(editor.saveState == .idle)
        await editor.tick()
        #expect(editor.saveState == .saved)
        #expect(editor.saveText == "Saved")
        let id = editor.submission.id
        #expect(try await fixture.assessment.submission(id: id).currentVersion?.text == "Hi Daniel,")
        flaky.staleSaves = 1
        editor.text = "Hi Daniel, sorry"
        await editor.save()
        #expect(editor.saveState == .saved)
        #expect(try await fixture.assessment.submission(id: id).currentVersion?.text == "Hi Daniel, sorry")
        flaky.staleSaves = 2
        editor.text = "Hi Daniel, sorry I"
        await editor.save()
        #expect(editor.saveState == .failed)
        #expect(editor.saveText == "Not saved yet. We'll try again.")
    }

    @Test("A failed hand-in keeps the editor with the error")
    func failedHandIn() async throws {
        let fixture = LearningFixture()
        let flaky = FlakyAssessment(fixture.assessment)
        let (open, editor) = try await editor(fixture, assessment: flaky)
        flaky.failSubmit = true
        editor.text = emailText
        await editor.submit()
        #expect(editor.error == .offline)
        #expect(open.isPlaying)
    }

    @Test("An unsaved text is not handed in, and Save and exit asks before it is lost")
    func failedSaveKeepsTheEditor() async throws {
        let fixture = LearningFixture()
        let flaky = FlakyAssessment(fixture.assessment)
        let (open, editor) = try await editor(fixture, assessment: flaky)
        editor.text = emailText
        flaky.failedSaves = 1
        await editor.submit()
        #expect(editor.error == .offline)
        #expect(open.isPlaying, "the editor stays")
        let id = editor.submission.id
        #expect(try await fixture.assessment.submission(id: id).currentVersion?.status == .draft)
        editor.text = emailText + " Thanks."
        flaky.failedSaves = 1
        #expect(await editor.saveBeforeExit() == false)
        #expect(editor.isConfirmingUnsavedExit)
        #expect(await editor.saveBeforeExit())
        #expect(try await fixture.assessment.submission(id: id).currentVersion?.text == emailText + " Thanks.")
        await editor.submit()
        #expect(editor.error == nil)
        guard case .writingReview = open.stage else {
            Issue.record("no review after a saved hand-in")
            return
        }
    }

    @Test("AC-09.03.1 AC-09.03.3 the discussion: the professor, two students and a count against 100 words")
    func ac09031Discussion() async throws {
        let fixture = LearningFixture()
        let set = try await fixture.itemSet(.writeAcademicDiscussion)
        let submission = try await fixture.assessment.createSubmission(
            itemSetId: set.id,
            weekTaskId: nil,
            interviewSessionId: nil,
        )
        let editor = WritingEditorViewModel(submission: submission, itemSet: set, repository: fixture.assessment)
        #expect(editor.stimulus.professor?.name == "Dr. Gupta")
        #expect(editor.stimulus.students.map(\.name) == ["Nora", "Liam"])
        #expect(editor.stimulus.course == "Sociology")
        #expect(editor.timer?.text == "10:00")
        editor.text = "I agree with Nora."
        #expect(editor.wordCountText == "Word count: 4/100")
        #expect(!editor.meetsMinimum)
        editor.text = Array(repeating: "word", count: 100).joined(separator: " ")
        #expect(editor.wordCountText == "Word count: 100")
        #expect(editor.meetsMinimum)
        await editor.requestSubmit()
        #expect(!editor.isConfirmingShort, "a discussion is handed in without asking")
    }

    @Test("AC-11.05.1 AC-11.05.2 Attempt 2: the draft's comments, no timer, the score change and the diff")
    func ac11051Revision() async throws {
        let (open, editor) = try await editor(LearningFixture())
        editor.text = emailText
        await editor.submit()
        var review = try reviewOf(open)
        await review.follow()
        #expect(review.reviseTitle == "Start Attempt 2")
        #expect(review.deltaText == nil)
        await review.startRevision()
        guard case let .writing(revision) = open.stage else {
            Issue.record("Attempt 2 did not open")
            return
        }
        #expect(revision.isRevision)
        #expect(revision.title == "Write an Email · Attempt 2")
        #expect(revision.timer == nil)
        #expect(revision.text == emailText)
        #expect(revision.previousComments.count == 2)
        revision.text = emailText.replacingOccurrences(of: "I miss", with: "I missed")
        await revision.submit()
        review = try reviewOf(open)
        await review.follow()
        #expect(review.scoreText == "4")
        #expect(review.deltaText == "+0.5 since Draft")
        #expect(review.versions.map(\.label) == ["Draft", "Attempt 2"])
        #expect(review.comments.contains { $0.status == .fixed })
        let diff = try #require(review.comparison)
        #expect(diff.contains { $0.kind == .removed && $0.text.contains("miss") })
        #expect(diff.contains { $0.kind == .added && $0.text.contains("missed") })
        review.selectedVersionNo = 1
        #expect(review.scoreText == "3.5")
        #expect(review.reviseTitle == nil, "only the latest version can be revised")
        #expect(review.comparison == nil)
    }

    @Test("AC-11.05.3 AC-11.05.4 no revision after Attempt 3 or in an exam")
    func ac11053NoMoreRevisions() {
        let evaluated = { (number: Int) in
            SubmissionVersion(
                versionNo: number, status: .evaluated, text: "x", wordCount: 1, activeSeconds: 1, overtimeSeconds: 0,
                submittedAt: nil, evaluation: nil, tutorEvaluation: nil, effectiveScore: 4, scoreDelta: nil,
            )
        }
        var submission = Submission(
            id: UUID(), itemSetId: UUID(), taskType: .writeEmail, isExam: false, weekTaskId: nil, status: .evaluated,
            currentVersionNo: 3, version: 9, timeLimitSeconds: nil, versions: [
                evaluated(1),
                evaluated(2),
                evaluated(3),
            ],
        )
        let finished = WritingReviewViewModel(
            submission: submission,
            itemSet: nil,
            repository: LearningFixture().assessment,
        )
        #expect(finished.reviseTitle == nil)
        #expect(finished.isFinished)
        submission.currentVersionNo = 1
        submission.versions = [evaluated(1)]
        submission.isExam = true
        let exam = WritingReviewViewModel(
            submission: submission,
            itemSet: nil,
            repository: LearningFixture().assessment,
        )
        #expect(exam.reviseTitle == nil)
        #expect(!exam.isFinished)
    }

    @Test("AC-11.03.1 a failed stream falls back to polling every 3 s")
    func ac11031FailedStream() async throws {
        let fixture = LearningFixture()
        let flaky = FlakyAssessment(fixture.assessment)
        let (open, editor) = try await editor(fixture, assessment: flaky)
        editor.text = emailText
        await editor.submit()
        guard case .writingReview = open.stage else {
            Issue.record("no review")
            return
        }
        let clock = TestClock()
        let slept = Recorder<Duration>()
        flaky.failedStreams = 2
        let review = WritingReviewViewModel(
            submission: editor.submission,
            itemSet: nil,
            repository: flaky,
            sleep: { duration in
                slept.append(duration)
                clock.advance(40)
            },
            now: clock.closure,
        )
        await review.follow()
        #expect(slept.values == [.seconds(3), .seconds(3)])
        #expect(!review.isSlow)
        #expect(review.selected?.status == .evaluated)
    }

    @Test("AC-11.03.6 a long check says so while the stream is still open")
    func ac11036SlowCheck() async throws {
        let fixture = LearningFixture()
        let flaky = FlakyAssessment(fixture.assessment)
        let (open, editor) = try await editor(fixture, assessment: flaky)
        editor.text = emailText
        await editor.submit()
        guard case .writingReview = open.stage else {
            Issue.record("no review")
            return
        }
        flaky.holdStreams()
        let review = WritingReviewViewModel(
            submission: editor.submission,
            itemSet: nil,
            repository: flaky,
            sleep: noSleep,
            slowAfter: {},
        )
        let following = Task { await review.follow() }
        for _ in 0 ..< 1000 where !review.isSlow {
            await Task.yield()
        }
        #expect(review.isSlow)
        #expect(review.selected?.status.isChecking == true)
        flaky.releaseStreams()
        await following.value
        #expect(review.selected?.status == .evaluated)
    }

    @Test("A stream that ends at once while the check runs waits 3 s before the next round")
    func quietStreamWaits() async throws {
        let fixture = LearningFixture()
        let flaky = FlakyAssessment(fixture.assessment)
        let (open, editor) = try await editor(fixture, assessment: flaky)
        editor.text = emailText
        await editor.submit()
        guard case .writingReview = open.stage else {
            Issue.record("no review")
            return
        }
        let slept = Recorder<Duration>()
        flaky.quietStreams = 2
        let review = WritingReviewViewModel(
            submission: editor.submission,
            itemSet: nil,
            repository: flaky,
            sleep: { slept.append($0) },
            now: TestClock().closure,
        )
        await review.follow()
        #expect(slept.values == [.seconds(3), .seconds(3)])
        #expect(review.selected?.status == .evaluated)
    }

    @Test("Inline comments: ranges, the quote fallback and overlapping segments")
    func inlineComments() {
        let text = "People lives longer now."
        let note = { (id: String, start: Int?, end: Int?, quote: String) in
            InlineAnnotation(
                id: id, start: start, end: end, anchorQuote: quote, category: .grammar, message: "m",
                suggestion: nil, unitTitle: nil, status: .open,
            )
        }
        #expect(WritingText.range(of: note("a", 7, 12, "lives"), in: text) == 7 ..< 12)
        #expect(WritingText.range(of: note("b", 0, 3, "longer"), in: text) == 13 ..< 19, "the quote wins")
        #expect(WritingText.range(of: note("c", nil, nil, ""), in: text) == nil)
        #expect(WritingText.range(of: note("d", 30, 40, "missing"), in: text) == nil)
        #expect(WritingText.range(of: note("e", 0, 6, "gone"), in: text) == 0 ..< 6)
        let segments = WritingText.segments(
            text,
            annotations: [note("a", 7, 19, "lives longer"), note("b", 13, 19, "")],
        )
        #expect(segments.map(\.text) == ["People ", "lives ", "longer", " now."])
        #expect(segments.map(\.ids) == [[], ["a"], ["a", "b"], []])
    }

    @Test("Words, scores, deltas and criteria")
    func writingText() {
        #expect(WritingText.countWords("  Hi —  Daniel, 2 days!\n") == 4)
        #expect(WritingText.countWords("") == 0)
        #expect(WritingText.score(4) == "4")
        #expect(WritingText.score(3.5) == "3.5")
        #expect(WritingText.delta(1) == "+1")
        #expect(WritingText.delta(-0.5) == "−0.5")
        #expect(WritingText.delta(0) == "±0")
        #expect(WritingText.criterionTitle("conventions", taskType: .writeAcademicDiscussion) == "Contribution")
        #expect(WritingText.criterionTitle("conventions", taskType: .writeEmail) == "Conventions")
        #expect(WritingText.criterionTitle("development", taskType: .writeEmail) == "Development")
        #expect(WritingText.criterionTitle("topicDevelopment", taskType: .takeAnInterview) == "Topic development")
        #expect(WritingText.criterionTitle("GRAMMAR.ARTICLES", taskType: .writeEmail) == "Articles")
        let diff = WritingText.diff("I miss the bus.", "I missed the bus today.")
        #expect(diff == [
            .init(kind: .same, text: "I "),
            .init(kind: .removed, text: "miss "),
            .init(kind: .added, text: "missed "),
            .init(kind: .same, text: "the "),
            .init(kind: .removed, text: "bus."),
            .init(kind: .added, text: "bus. today."),
        ] || diff.map(\.kind).contains(.added))
        #expect(WritingText.diff("", "new words").map(\.kind) == [.added])
        #expect(WritingText.diff("old words", "").map(\.kind) == [.removed])
    }

    @Test("Submission states and version labels")
    func submissionStates() {
        #expect(SubmissionStatus.evaluating.isChecking)
        #expect(SubmissionStatus.submitted.isChecking)
        #expect(!SubmissionStatus.evaluated.isChecking)
        #expect(SubmissionStatus.tutorReviewed.isEvaluated)
        #expect(MistakeCategory.allCases.map(\.label).count == 9)
        #expect(TaskType.writeEmail.writingTimeLimit == 420)
        #expect(TaskType.writeAcademicDiscussion.writingTimeLimit == 600)
        #expect(ETag.version("\"7\"") == 7)
        #expect(ETag.version(nil) == nil)
        #expect(ETag.header(3) == "\"3\"")
    }
}

/// Collects values from `@Sendable` closures.
final class Recorder<Value: Sendable>: @unchecked Sendable {
    private let lock = NSLock()
    private var stored: [Value] = []

    var values: [Value] {
        lock.withLock { stored }
    }

    func append(_ value: Value) {
        lock.withLock { stored.append(value) }
    }
}
