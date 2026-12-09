import Foundation

/// The screen a chat message is about (docs/06 §4.5, AC-17.01.2).
public enum ChatContextType: String, Sendable, Equatable, Hashable {
    case general = "GENERAL", week = "WEEK", attemptInProgress = "ATTEMPT_IN_PROGRESS"
    case attemptReview = "ATTEMPT_REVIEW", submissionDraft = "SUBMISSION_DRAFT"
    case submissionReview = "SUBMISSION_REVIEW", weeklyReview = "WEEKLY_REVIEW", vocabulary = "VOCABULARY"
    case grammarUnit = "GRAMMAR_UNIT"
}

public struct ChatContext: Sendable, Equatable, Hashable {
    public var type: ChatContextType
    public var ref: UUID?
    /// The chip text, for example "Your essay · Attempt 2".
    public var label: String

    public init(type: ChatContextType, ref: UUID?, label: String) {
        self.type = type
        self.ref = ref
        self.label = label
    }
}

public struct TutorThread: Sendable, Equatable, Identifiable {
    public var id: UUID
    public var title: String
    public var language: ExplanationLanguage
    public var lastMessageAt: Date?
}

public enum TutorMessageStatus: String, Sendable, Equatable {
    case complete = "COMPLETE", streaming = "STREAMING", interrupted = "INTERRUPTED", retracted = "RETRACTED"
    case failed = "FAILED"
}

public struct TutorMessage: Sendable, Equatable, Identifiable {
    public var id: UUID
    public var isUser: Bool
    public var text: String
    public var status: TutorMessageStatus
    public var tools: [String]
}

/// One event of the answer stream (docs/06-ai-agent.md §4.9): `meta` names the message, `tool` is a status line,
/// `token` adds text, `action` a card to confirm, `retract` replaces the text with the guard's refusal, `done` ends
/// it, `error` carries a problem.
public enum ChatStreamEvent: Sendable, Equatable {
    case meta(messageId: UUID?)
    case tool(name: String, label: String, finished: Bool)
    case token(String)
    case action(id: String, title: String)
    case retract(String)
    case done(messageId: UUID?)
    case failure(status: Int?, title: String?)

    /// Parses an SSE event; unknown names give nil and are skipped.
    public static func parse(event name: String?, data: String?) -> ChatStreamEvent? {
        let body = (data?.data(using: .utf8)).flatMap { try? JSONSerialization.jsonObject(with: $0) }
            as? [String: Any] ?? [:]
        let string = { (key: String) in body[key] as? String }
        let messageId = string("messageId").flatMap(UUID.init(uuidString:))
        switch name {
        case "meta":
            return .meta(messageId: messageId)
        case "tool":
            let toolName = string("name") ?? "tool"
            return .tool(name: toolName, label: string("label") ?? toolName, finished: string("status") == "finished")
        case "token":
            return .token(string("t") ?? "")
        case "action":
            guard let id = string("actionId") else { return nil }
            return .action(id: id, title: string("title") ?? "")
        case "retract":
            return .retract(string("replacement") ?? "")
        case "done":
            return .done(messageId: messageId)
        case "error":
            return .failure(status: body["status"] as? Int, title: string("title") ?? string("detail"))
        default:
            return nil
        }
    }
}

/// An event with its SSE id, kept for `Last-Event-ID` (AC-17.01.4).
public struct ChatStreamItem: Sendable, Equatable {
    public var id: String?
    public var event: ChatStreamEvent

    public init(id: String?, event: ChatStreamEvent) {
        self.id = id
        self.event = event
    }
}

/// The week report of Toefly Tutor (US-18.01, docs/07-ux-ui.md §5.11).
public struct WeeklyReview: Sendable, Equatable {
    public struct SectionStats: Sendable, Equatable {
        public var section: String
        public var tasksDone: Int
        public var tasksTotal: Int
        public var minutesDone: Int
    }

    public struct Mistake: Sendable, Equatable {
        public var title: String
        public var category: String
        public var count: Int
        public var example: Example?
        public var advice: String
        public var units: [String]
    }

    public struct Example: Sendable, Equatable {
        public var wrong: String
        public var right: String
    }

    public struct Focus: Sendable, Equatable {
        public var title: String
        public var why: String
    }

    public struct BandRow: Sendable, Equatable {
        public var section: String
        public var value: Double
    }

    public var id: UUID
    public var weekId: UUID
    public var weekNo: Int
    public var lowActivity: Bool
    public var headline: String
    public var summary: String
    public var tasksDone: Int
    public var tasksTotal: Int
    public var activeMinutes: Int?
    public var sections: [SectionStats]
    public var bands: [BandRow]
    public var overallBand: Double?
    public var overallDelta: Double?
    public var topMistakes: [Mistake]
    public var strengths: [String]
    public var focus: [Focus]
    public var motivation: String
    public var tutorNote: String?
}

/// `GRAMMAR.SUBJECT_VERB_AGREEMENT` → "Subject verb agreement".
public func subcategoryTitle(_ code: String) -> String {
    let tail = code.split(separator: ".").last.map(String.init) ?? code
    let words = tail.lowercased().replacingOccurrences(of: "_", with: " ").trimmingCharacters(in: .whitespaces)
    guard let first = words.first else { return code }
    return first.uppercased() + words.dropFirst()
}
