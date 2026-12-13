import Foundation
import Observation
import ToeflyCore

/// The Speaking review (docs/07-ux-ui.md §5.10, US-11.04): the rubric score and, for every sentence or question,
/// the reference text or question, PronunciationText, the answer to play and the model answer.
@MainActor
@Observable
public final class SpeakingReviewViewModel {
    public struct Row: Identifiable, Equatable {
        public var item: SpeakingItem
        public var recordingId: UUID?
        public var audioURL: URL?
        public var audioDeleted = false
        public var pronunciation: Pronunciation?
        public var transcript: Transcript?

        public var id: UUID {
            item.id
        }
    }

    public private(set) var submission: Submission
    public let itemSet: OpenItemSet?
    public private(set) var rows: [Row] = []
    public private(set) var isSlow = false
    public private(set) var isLoading = false

    private let speech: any SpeechRepository
    private let store: any SpeakingResponseStore
    private let follower: EvaluationFollower

    public init(
        submission: Submission,
        itemSet: OpenItemSet?,
        assessment: any AssessmentRepository,
        speech: any SpeechRepository,
        store: any SpeakingResponseStore,
        sleep: @escaping @Sendable (Duration) async throws -> Void = { try await Task.sleep(for: $0) },
        now: @escaping @Sendable () -> Date = Date.init,
        slowAfter: @escaping @Sendable () async -> Void = { try? await Task.sleep(for: .seconds(60)) },
    ) {
        self.submission = submission
        self.itemSet = itemSet
        self.speech = speech
        self.store = store
        follower = EvaluationFollower(repository: assessment, sleep: sleep, now: now, slowAfter: slowAfter)
        rows = (itemSet?.speakingItems ?? []).map { Row(item: $0) }
    }

    public var title: String {
        "\(submission.taskType.label): \(itemSet?.topic ?? "")"
    }

    public var isInterview: Bool {
        submission.taskType == .takeAnInterview
    }

    public var version: SubmissionVersion? {
        submission.currentVersion
    }

    public var isChecking: Bool {
        version?.status.isChecking == true
    }

    public var isDeferred: Bool {
        version?.status == .evaluationDeferred
    }

    public var evaluation: Evaluation? {
        version?.shownEvaluation
    }

    public var scoreText: String? {
        version?.score.map(WritingText.score)
    }

    public var criteria: [(title: String, level: Int)] {
        (evaluation?.criteria ?? []).map {
            (WritingText.criterionTitle($0.criterion, taskType: submission.taskType), $0.level)
        }
    }

    /// "Sounds to practice: /θ/, /r/" across the answers (docs/07-ux-ui.md §5.10).
    public var soundsText: String? {
        var sounds: [String] = []
        for sound in rows.compactMap(\.pronunciation).flatMap(\.soundsToPractice) where !sounds.contains(sound) {
            sounds.append(sound)
        }
        return sounds.isEmpty ? nil : "Sounds to practice: " + sounds.map { "/\($0)/" }.joined(separator: ", ")
    }

    /// "Sentence 3" or "Question 2".
    public func label(_ row: Row) -> String {
        "\(isInterview ? "Question" : "Sentence") \(row.item.ordinal)"
    }

    /// "112 words per minute" of an interview answer (AC-11.04.3); a short answer adds the 40-second advice.
    public func fluencyText(_ row: Row) -> String? {
        guard isInterview, let transcript = row.transcript else { return nil }
        var parts: [String] = []
        if let pace = transcript.wordsPerMinute {
            parts.append("\(pace) words per minute")
        }
        if transcript.durationMs < 30000 {
            parts.append("Try to speak for at least 40 seconds")
        }
        return parts.isEmpty ? nil : parts.joined(separator: " · ")
    }

    /// Follows the check, then loads the recordings and their results.
    public func load() async {
        if isChecking {
            await follower.follow(submission) { fresh in
                submission = fresh
            } slow: { [weak self] in
                self?.isSlow = true
            }
        }
        await loadRows()
    }

    private func loadRows() async {
        isLoading = true
        let responses = store.responses(submissionId: submission.id)
        var loaded: [Row] = []
        for var row in rows {
            row.recordingId = responses[row.item.id]
            if let recordingId = row.recordingId {
                if let recording = try? await speech.recording(id: recordingId) {
                    row.audioURL = recording.audioURL
                    row.audioDeleted = recording.audioDeleted
                }
                if version?.status.isEvaluated == true {
                    row.pronunciation = try? await speech.pronunciation(recordingId: recordingId)
                    row.transcript = try? await speech.transcript(recordingId: recordingId)
                }
            }
            loaded.append(row)
        }
        rows = loaded
        isLoading = false
    }
}
