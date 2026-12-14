import Foundation
import Observation
import ToeflyCore

/// Labels and the cloze of the vocabulary screens (docs/07-ux-ui.md §5.14); mirrors
/// `clients/web/src/lib/vocabulary.ts`.
public enum VocabularyText {
    private static let minute = 60
    private static let hour = 3600
    private static let day = 86400

    /// "10m", "1d", "3d", "8d" under the grade buttons (AC-15.03.2).
    public static func interval(_ seconds: Int) -> String {
        if seconds <= 0 {
            return "now"
        }
        if seconds < hour {
            return "\(max(1, Int((Double(seconds) / Double(minute)).rounded())))m"
        }
        if seconds < day {
            return "\(Int((Double(seconds) / Double(hour)).rounded()))h"
        }
        let days = Int((Double(seconds) / Double(day)).rounded())
        if days < 30 {
            return "\(days)d"
        }
        return days < 365 ? "\(Int((Double(days) / 30).rounded()))mo" : "\(Int((Double(days) / 365).rounded()))y"
    }

    /// The spoken form of an interval for VoiceOver: "in 3 days".
    public static func spokenInterval(_ seconds: Int) -> String {
        if seconds < hour {
            let minutes = max(1, Int((Double(seconds) / Double(minute)).rounded()))
            return "in \(minutes) minute\(minutes == 1 ? "" : "s")"
        }
        if seconds < day {
            let hours = Int((Double(seconds) / Double(hour)).rounded())
            return "in \(hours) hour\(hours == 1 ? "" : "s")"
        }
        let days = Int((Double(seconds) / Double(day)).rounded())
        return "in \(days) day\(days == 1 ? "" : "s")"
    }

    /// "next in 6 h".
    public static func nextIn(_ seconds: Int) -> String {
        if seconds < hour {
            return "\(max(1, Int((Double(seconds) / Double(minute)).rounded()))) min"
        }
        if seconds < day {
            return "\(Int((Double(seconds) / Double(hour)).rounded())) h"
        }
        let days = Int((Double(seconds) / Double(day)).rounded())
        return days == 1 ? "1 day" : "\(days) days"
    }

    /// 0–4 dots of a row: New 0, Learning 1, Review by stability, Mastered (S ≥ 90) 4.
    public static func stabilityDots(_ status: VocabularyStatus, stability: Double) -> Int {
        switch status {
        case .new: 0
        case .learning: 1
        case .mastered: 4
        case .review: stability >= 90 ? 4 : (stability >= 21 ? 3 : 2)
        }
    }

    /// The sentence with the word (or an inflected form) cut out; nil when the word is not in it.
    public static func cloze(_ sentence: String?, lemma: String) -> (before: String, after: String)? {
        guard let sentence, !lemma.isEmpty else { return nil }
        let stem = lemma.count > 4 ? String(lemma.dropLast()) : lemma
        let pattern = "\\b" + NSRegularExpression.escapedPattern(for: stem) + "[\\p{L}'-]*"
        guard let regex = try? NSRegularExpression(pattern: pattern, options: [.caseInsensitive]),
              let match = regex.firstMatch(in: sentence, range: NSRange(sentence.startIndex..., in: sentence)),
              let range = Range(match.range, in: sentence) else { return nil }
        return (String(sentence[..<range.lowerBound]), String(sentence[range.upperBound...]))
    }
}

/// The cards of one session (AC-15.03.5): a card still in learning comes back after its step; when only waiting cards
/// are left the earliest one shows at once, so the session never stalls.
public struct ReviewQueue: Sendable, Equatable {
    private var ahead: [UUID]
    private var waiting: [(id: UUID, at: Date)] = []
    private var seen: Set<UUID> = []
    public private(set) var shown = 0
    public let total: Int

    public init(_ ids: [UUID]) {
        ahead = ids
        total = Set(ids).count
    }

    public static func == (lhs: ReviewQueue, rhs: ReviewQueue) -> Bool {
        lhs.ahead == rhs.ahead && lhs.waiting.map(\.id) == rhs.waiting.map(\.id) && lhs.shown == rhs.shown
    }

    public func current(now: Date) -> UUID? {
        if let ready = waiting.firstIndex(where: { $0.at <= now }), ahead.isEmpty || ready == 0 {
            return waiting[ready].id
        }
        return ahead.first ?? waiting.first?.id
    }

    /// Records a grade: a card still learning waits until `dueAt`.
    public mutating func answer(_ id: UUID, learning: Bool, dueAt: Date) {
        shown += 1
        seen.insert(id)
        ahead.removeAll { $0 == id }
        waiting.removeAll { $0.id == id }
        if learning {
            waiting.append((id, dueAt))
            waiting.sort { $0.at < $1.at }
        }
    }

    public var finished: Bool {
        ahead.isEmpty && waiting.isEmpty
    }

    public var done: Int {
        seen.count
    }
}

/// The FSRS review session (docs/07-ux-ui.md §5.14, US-15.03): one card at a time, "Show answer", four grades with
/// the interval under each, "7 of 12" and the summary "12 reviewed · next in 6 h". On iOS a swipe to the right is
/// Good and to the left Again, with the buttons as the main way.
@MainActor
@Observable
public final class ReviewSessionViewModel {
    public enum Stage: Equatable {
        case loading
        case failed(APIError)
        case reviewing
        case summary(ReviewSession)
    }

    public let weekTaskId: UUID?
    public private(set) var stage: Stage = .loading
    public private(set) var queue = ReviewQueue([])
    public private(set) var revealed = false
    public private(set) var grading = false
    public private(set) var gradeError: APIError?
    /// The week task or the Today card reloads after the session.
    public var onCompleted: (() -> Void)?

    private let repository: any VocabularyRepository
    private let now: @Sendable () -> Date
    private var session: ReviewSession?
    private var cards: [UUID: ReviewCard] = [:]
    private var shownAt: Date

    public init(
        weekTaskId: UUID? = nil,
        repository: any VocabularyRepository,
        now: @escaping @Sendable () -> Date = Date.init,
    ) {
        self.weekTaskId = weekTaskId
        self.repository = repository
        self.now = now
        shownAt = now()
    }

    public var card: ReviewCard? {
        queue.current(now: now()).flatMap { cards[$0] }
    }

    /// "7 of 12".
    public var progressText: String {
        "\(min(queue.done + 1, queue.total)) of \(queue.total)"
    }

    public var progress: Double {
        queue.total == 0 ? 0 : Double(queue.done) / Double(queue.total)
    }

    /// "12 reviewed · next in 6 h".
    public var summaryText: String? {
        guard case let .summary(result) = stage else { return nil }
        let reviewed = "\(result.reviewed) reviewed"
        return result.nextDueInSeconds.map { "\(reviewed) · next in \(VocabularyText.nextIn($0))" } ?? reviewed
    }

    public var summaryTitle: String? {
        guard case let .summary(result) = stage else { return nil }
        return result.planned == 0 ? "Nothing to review today" : "Well done"
    }

    public func start() async {
        stage = .loading
        do {
            let started = try await repository.startReview(weekTaskId: weekTaskId)
            session = started
            cards = Dictionary(started.cards.map { ($0.id, $0) }) { first, _ in first }
            queue = ReviewQueue(started.cards.map(\.id))
            shownAt = now()
            if started.completed {
                stage = .summary(started)
            } else if started.cards.isEmpty {
                // AC-15.03.4: with nothing due the session is completed at once and the task closes.
                await complete()
            } else {
                stage = .reviewing
            }
        } catch {
            stage = .failed(error)
        }
    }

    /// "Try again": the hand-in of a finished session, or a new start.
    public func retry() async {
        if session != nil, queue.finished, queue.total > 0 || session?.cards.isEmpty == true {
            await complete()
        } else {
            await start()
        }
    }

    public func reveal() {
        revealed = true
    }

    /// iOS: a swipe right is Good, a swipe left Again (docs/07 §5.14); before the answer shows it reveals it.
    public func swipe(right: Bool) async {
        guard revealed else {
            reveal()
            return
        }
        await grade(right ? .good : .again)
    }

    public func grade(_ rating: Rating) async {
        guard let session, let card, revealed, !grading else { return }
        grading = true
        gradeError = nil
        let elapsed = Int(now().timeIntervalSince(shownAt) * 1000)
        do {
            let updated = try await repository.grade(
                cardId: card.id,
                rating: rating,
                sessionId: session.id,
                sequenceNo: queue.shown,
                elapsedMs: elapsed,
            )
            let learning = updated.card.state == .learning || updated.card.state == .relearning
            queue.answer(card.id, learning: learning, dueAt: updated.card.due)
            cards[updated.id] = updated
            revealed = false
            shownAt = now()
            grading = false
            if queue.finished {
                await complete()
            }
        } catch {
            gradeError = error
            grading = false
        }
    }

    private func complete() async {
        guard let session else { return }
        do {
            let completed = try await repository.completeReview(sessionId: session.id)
            stage = .summary(completed)
            onCompleted?()
        } catch {
            stage = .failed(error)
        }
    }
}
