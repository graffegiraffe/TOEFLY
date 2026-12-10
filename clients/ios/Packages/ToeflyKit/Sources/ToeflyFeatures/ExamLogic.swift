import Foundation
import ToeflyCore

/// The server clock of an exam (AC-06.02.1): the offset of the server against the device, re-read every 15 s and on
/// the return from the background; a reading that differs by more than 2 s replaces the current one.
public struct ExamClock: Sendable, Equatable {
    public static let syncSeconds = 15
    public static let driftSeconds: TimeInterval = 2

    /// Server time minus device time, seconds; nil before the first reading.
    public private(set) var offset: TimeInterval?

    public init(offset: TimeInterval? = nil) {
        self.offset = offset
    }

    /// A reading taken from a response the server sent at `serverTime` and the device received at `receivedAt`.
    public mutating func measure(serverTime: Date, receivedAt: Date) {
        let measured = serverTime.timeIntervalSince(receivedAt)
        guard let offset else {
            offset = measured
            return
        }
        if abs(measured - offset) > Self.driftSeconds {
            self.offset = measured
        }
    }

    /// Whole seconds left until the deadline by the server clock; never negative.
    public func secondsLeft(until deadline: Date, now: Date) -> Int {
        let left = deadline.timeIntervalSince(now.addingTimeInterval(offset ?? 0))
        return max(0, Int(left.rounded(.up)))
    }
}

/// The 5-minute and 1-minute notices before the end of a module (AC-06.02.6).
public enum ExamWarnings {
    public static let thresholds = [300, 60]

    /// The tightest threshold not announced yet that `left` has reached.
    public static func due(left: Int, shown: Set<Int>) -> Int? {
        guard left > 0 else { return nil }
        return thresholds.filter { left <= $0 && !shown.contains($0) }.min()
    }

    /// A module shorter than a threshold never announces it.
    public static func silent(timeLimitSeconds: Int) -> Set<Int> {
        Set(thresholds.filter { timeLimitSeconds <= $0 })
    }

    public static func text(_ threshold: Int) -> String {
        threshold >= 120 ? "\(threshold / 60) minutes left" : "1 minute left"
    }
}

/// One screen of the runner: an item of a step-by-step task, a whole cloze paragraph, or a Writing or Speaking task.
public enum ExamStep: Sendable, Equatable {
    case items(attempt: Int, item: Int?, questions: Int)
    case production(Int)

    public var questions: Int {
        switch self {
        case let .items(_, _, questions): questions
        case .production: 1
        }
    }

    /// The steps of a module in order: the closed tasks, then the productions.
    public static func of(_ module: ExamModule) -> [ExamStep] {
        var steps: [ExamStep] = []
        for (index, entry) in module.attempts.enumerated() {
            let items = entry.attempt.items
            if PlayerLayout.of(entry.attempt.taskType)?.isSinglePage == true {
                steps.append(.items(attempt: index, item: nil, questions: items.count))
            } else {
                for item in items.indices {
                    steps.append(.items(attempt: index, item: item, questions: 1))
                }
            }
        }
        for index in module.productions.indices {
            steps.append(.production(index))
        }
        return steps
    }

    public static func questionCount(_ steps: [ExamStep]) -> Int {
        steps.reduce(0) { $0 + $1.questions }
    }

    /// "Question 12" or "Questions 1–10" in an adaptive section (the count would reveal the routing, docs/07
    /// §5.12), "3 of 8" in a linear one. Numbering runs on from the router module (`offset`).
    public static func label(_ steps: [ExamStep], index: Int, offset: Int, linear: Bool) -> String {
        guard steps.indices.contains(index) else { return "" }
        let from = offset + steps[..<index].reduce(0) { $0 + $1.questions } + 1
        let last = from + max(1, steps[index].questions) - 1
        let total = offset + questionCount(steps)
        if linear {
            return from == last ? "\(from) of \(total)" : "\(from)–\(last) of \(total)"
        }
        return from == last ? "Question \(from)" : "Questions \(from)–\(last)"
    }

    /// The first step with an unanswered item, for a resume without a stored position.
    public static func firstOpen(_ steps: [ExamStep], module: ExamModule) -> Int {
        let index = steps.firstIndex { step in
            guard case let .items(attempt, item, _) = step else { return true }
            let items = module.attempts[attempt].attempt.items
            let shown = item.map { [items[$0]] } ?? items
            return shown.contains { $0.answer?.isAnswered != true }
        }
        return index ?? max(0, steps.count - 1)
    }
}

/// The minutes of each section on the intro screens (AC-03.01.1, docs/02 §12.0).
public enum ExamPlan {
    public static func minutes(_ kind: ExamKind, _ section: ExamSection) -> Int {
        switch (kind, section) {
        case (.diagnostic, .reading): 7
        case (.diagnostic, .listening): 6
        case (.diagnostic, .writing): 9
        case (.diagnostic, .speaking): 3
        case (.mockExam, .reading): 20
        case (.mockExam, .listening): 18
        case (.mockExam, .writing): 23
        case (.mockExam, .speaking): 8
        }
    }

    /// The rules of the mock exam intro (docs/07-ux-ui.md §5.12, AC-12.02.1).
    public static let rules = [
        "Timers are strict and there are no pauses",
        "You can't go back to previous questions",
        "Audio plays once",
        "No spellcheck in Writing",
        "Speaking starts recording automatically",
        "Toefly Tutor is off until you finish",
    ]
}

/// A section of the score report: scored, still being scored (AC-12.03.3), or skipped (AC-03.01.4).
public enum ExamRowState: Sendable, Equatable { case scored, pending, skipped }

/// The score report of a session (AC-12.03.2, AC-12.03.3): sections in exam order, pending ones without a band, the
/// overall only when the service gave one, CEFR and the comparable 0–120 derived from the band when missing.
public struct ExamReport: Sendable, Equatable {
    public struct Row: Sendable, Equatable {
        public var section: ExamSection
        public var state: ExamRowState
        public var band: Double?
        public var cefr: String?
        /// "31/35 correct" for Reading and Listening; Writing and Speaking show rubric points.
        public var raw: String?
        public var level: ExamModuleLevel?

        public var bandText: String {
            band.map(Band.format) ?? "—"
        }
    }

    public var overall: Double?
    public var cefr: String?
    public var comparable: Int?
    public var pending: Bool
    public var rows: [Row]
    /// The change of the overall against the previous result, when both have one.
    public var delta: Double?

    public init(_ result: ExamResult, previous: ExamResult? = nil) {
        rows = ExamSection.allCases.map { section in
            let entry = result.sections.first { $0.section == section }
            let band = entry?.status == .scored ? entry?.band : nil
            let state: ExamRowState = entry?.status == .skipped ? .skipped : (band == nil ? .pending : .scored)
            return Row(
                section: section,
                state: state,
                band: band,
                cefr: band.map { entry?.cefr ?? Band.cefr(of: $0) },
                raw: band == nil ? nil : Self.raw(entry, section: section),
                level: entry?.level == .router ? nil : entry?.level,
            )
        }
        overall = result.overall
        cefr = result.overall.map { result.cefr ?? Band.cefr(of: $0) }
        comparable = result.overall.flatMap { result.comparable ?? Band.comparableScore(of: $0) }
        pending = result.provisional || result.overall == nil
        if let overall = result.overall, let before = previous?.overall, previous?.sessionId != result.sessionId {
            delta = overall - before
        }
    }

    private static func raw(_ entry: SectionResult?, section: ExamSection) -> String? {
        guard let raw = entry?.rawScore else { return nil }
        let value = { (number: Double) in
            number.rounded() == number ? String(Int(number)) : String(format: "%.1f", number)
        }
        let score = entry?.maxScore.map { "\(value(raw))/\(value($0))" } ?? value(raw)
        // Writing and Speaking are rubric points, not answers (decision of phase 7, docs/12 §11.1).
        return section == .reading || section == .listening ? "\(score) correct" : "\(score) points"
    }

    /// "+1.0", "−0.5", "±0.0".
    public static func formatDelta(_ delta: Double) -> String {
        if delta == 0 {
            return "±0.0"
        }
        return (delta > 0 ? "+" : "−") + String(format: "%.1f", abs(delta))
    }

    /// The result to compare with: the newest finished one of the same kind before this one, else (for a mock exam)
    /// the latest diagnostic. `history` is newest first, as the API returns it.
    public static func previous(of current: ExamResult, in history: [ExamResult]) -> ExamResult? {
        let when = { (result: ExamResult) in result.completedAt ?? result.startedAt ?? .distantPast }
        let earlier = history.filter {
            $0.sessionId != current.sessionId && $0.overall != nil
                && (when(current) == .distantPast || when($0) <= when(current))
        }
        if let same = earlier.first(where: { $0.kind == current.kind }) {
            return same
        }
        return current.kind == .mockExam ? earlier.first { $0.kind == .diagnostic } : nil
    }
}
