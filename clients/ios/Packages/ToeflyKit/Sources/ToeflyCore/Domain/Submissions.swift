import Foundation

/// Writing and Speaking responses of assessment-service (docs/03 §5, docs/05-api-contracts.md §6.5).
public enum SubmissionStatus: String, Sendable, Equatable {
    case draft = "DRAFT", submitted = "SUBMITTED", evaluating = "EVALUATING", evaluated = "EVALUATED"
    case evaluationDeferred = "EVALUATION_DEFERRED", tutorReviewed = "TUTOR_REVIEWED"

    /// The AI check is still running: the review waits (AC-11.03.1).
    public var isChecking: Bool {
        self == .submitted || self == .evaluating
    }

    /// A score is there to show.
    public var isEvaluated: Bool {
        self == .evaluated || self == .tutorReviewed
    }
}

/// `MistakeCategory` of the canon (docs/00-README.md §5).
public enum MistakeCategory: String, Sendable, Equatable, CaseIterable {
    case grammar = "GRAMMAR", vocabulary = "VOCABULARY", spelling = "SPELLING", coherence = "COHERENCE"
    case taskResponse = "TASK_RESPONSE", pronunciation = "PRONUNCIATION", fluency = "FLUENCY"
    case comprehension = "COMPREHENSION", timeManagement = "TIME_MANAGEMENT"

    public var label: String {
        switch self {
        case .grammar: "Grammar"
        case .vocabulary: "Vocabulary"
        case .spelling: "Spelling"
        case .coherence: "Coherence"
        case .taskResponse: "Task response"
        case .pronunciation: "Pronunciation"
        case .fluency: "Fluency"
        case .comprehension: "Comprehension"
        case .timeManagement: "Time management"
        }
    }
}

/// The state of a comment of the previous version after the next one is checked (AC-11.05.2).
public enum AnnotationStatus: String, Sendable, Equatable {
    case open = "OPEN", fixed = "FIXED", stillPresent = "STILL_PRESENT"
}

public struct CriterionScore: Sendable, Equatable, Hashable {
    public var criterion: String
    public var level: Int
    public var note: String
}

/// An inline comment bound to a UTF-16 range of the essay (AC-11.03.3); without a range it is a general comment.
public struct InlineAnnotation: Sendable, Equatable, Hashable, Identifiable {
    public var id: String
    public var start: Int?
    public var end: Int?
    public var anchorQuote: String
    public var category: MistakeCategory
    public var message: String
    public var suggestion: String?
    public var unitTitle: String?
    public var status: AnnotationStatus
}

public struct Evaluation: Sendable, Equatable, Hashable {
    public var id: String
    public var versionNo: Int
    public var byTutor: Bool
    public var finalScore: Double
    public var criteria: [CriterionScore]
    public var strengths: [String]
    public var priorities: [String]
    public var annotations: [InlineAnnotation]
}

/// Draft, Attempt 2 or Attempt 3 (AC-11.05.1).
public struct SubmissionVersion: Sendable, Equatable, Hashable, Identifiable {
    public var versionNo: Int
    public var status: SubmissionStatus
    public var text: String
    public var wordCount: Int
    public var activeSeconds: Int
    public var overtimeSeconds: Int
    public var submittedAt: Date?
    public var evaluation: Evaluation?
    public var tutorEvaluation: Evaluation?
    public var effectiveScore: Double?
    public var scoreDelta: Double?

    public var id: Int {
        versionNo
    }

    /// "Draft", "Attempt 2", "Attempt 3".
    public var label: String {
        versionNo == 1 ? "Draft" : "Attempt \(versionNo)"
    }

    /// The tutor's evaluation wins over the AI one (INV-SUB-10).
    public var shownEvaluation: Evaluation? {
        tutorEvaluation ?? evaluation
    }

    public var score: Double? {
        effectiveScore ?? shownEvaluation?.finalScore
    }
}

public struct Submission: Sendable, Equatable, Hashable, Identifiable {
    public var id: UUID
    public var itemSetId: UUID
    public var taskType: TaskType
    public var isExam: Bool
    public var weekTaskId: UUID?
    public var status: SubmissionStatus
    public var currentVersionNo: Int
    /// The aggregate version for `If-Match`.
    public var version: Int
    public var timeLimitSeconds: Int?
    public var versions: [SubmissionVersion]

    public var currentVersion: SubmissionVersion? {
        versions.first { $0.versionNo == currentVersionNo }
    }

    public func version(_ number: Int) -> SubmissionVersion? {
        versions.first { $0.versionNo == number }
    }
}

/// A row of `GET /submissions` (the submission of a week task).
public struct SubmissionSummary: Sendable, Equatable {
    public var id: UUID
    public var status: SubmissionStatus
    public var taskType: TaskType
}

// MARK: Item set content (content-service `GET /item-sets/{id}`)

/// The parts of a Writing or Speaking item set the screens read; every field is optional, so a screen degrades
/// instead of failing (content/schemas/payload/WRITE_EMAIL and the others).
public struct OpenItemSet: Sendable, Equatable {
    public var id: UUID
    public var taskType: TaskType
    public var topic: String
    public var writing: WritingStimulus
    public var modelAnswer: ModelAnswer?
    public var speaking: SpeakingStimulus
    public var speakingItems: [SpeakingItem]
}

public struct WritingStimulus: Sendable, Equatable {
    public struct Post: Sendable, Equatable {
        public var name: String
        public var text: String
    }

    // WRITE_ACADEMIC_DISCUSSION
    public var course: String?
    public var professor: Post?
    public var students: [Post] = []
    public var minWords: Int?
    // WRITE_EMAIL
    public var scenario: String?
    public var recipient: String?
    public var subject: String?
    public var bullets: [String] = []
    public var timeLimitSeconds: Int?

    public init() {}

    init(
        course: String?, professor: Post?, students: [Post], minWords: Int?, scenario: String?, recipient: String?,
        subject: String?, bullets: [String], timeLimitSeconds: Int?,
    ) {
        self.course = course
        self.professor = professor
        self.students = students
        self.minWords = minWords
        self.scenario = scenario
        self.recipient = recipient
        self.subject = subject
        self.bullets = bullets
        self.timeLimitSeconds = timeLimitSeconds
    }
}

public struct ModelAnswer: Sendable, Equatable {
    public var text: String
    public var source: String?
    public var audioURL: URL?
}

public struct SpeakingStimulus: Sendable, Equatable {
    public var scenario: String?
    public var scenarioAudioURL: URL?
    public var imageURL: URL?
    public var interviewerName: String?
}

/// A sentence of Listen and Repeat or a question of the interview (docs/03 §4.11–4.12).
public struct SpeakingItem: Sendable, Equatable, Identifiable {
    public var id: UUID
    public var ordinal: Int
    public var text: String
    public var audioURL: URL?
    public var responseSeconds: Int
    public var modelAnswer: ModelAnswer?
}

public extension TaskType {
    var isWriting: Bool {
        self == .writeEmail || self == .writeAcademicDiscussion
    }

    var isSpeaking: Bool {
        self == .listenAndRepeat || self == .takeAnInterview
    }

    /// The ETS limit of the draft: 7 minutes for an email, 10 for an academic discussion (AC-09.02.2, AC-09.03.2).
    var writingTimeLimit: Int {
        self == .writeEmail ? 420 : 600
    }
}

/// Reads the item set payload (a JSON object of content-service).
enum ItemSetPayload {
    static func parse(id: UUID, taskType: TaskType, topic: String, payload: Data) -> OpenItemSet {
        let json = (try? JSONSerialization.jsonObject(with: payload)) as? [String: Any] ?? [:]
        let stimulus = json["stimulus"] as? [String: Any] ?? [:]
        let items = json["items"] as? [[String: Any]] ?? []
        let modelAnswers = items.first?["modelAnswers"] as? [[String: Any]]
        return OpenItemSet(
            id: id,
            taskType: taskType,
            topic: topic,
            writing: writing(stimulus),
            modelAnswer: modelAnswers?.first.flatMap(modelAnswer),
            speaking: speaking(stimulus),
            speakingItems: items.compactMap { speakingItem($0, taskType: taskType) }.sorted { $0.ordinal < $1.ordinal },
        )
    }

    private static func writing(_ stimulus: [String: Any]) -> WritingStimulus {
        let post = { (value: Any?) -> WritingStimulus.Post? in
            guard let node = value as? [String: Any] else { return nil }
            return WritingStimulus.Post(name: node["name"] as? String ?? "", text: node["post"] as? String ?? "")
        }
        let recipient = stimulus["recipient"] as? [String: Any]
        return WritingStimulus(
            course: stimulus["course"] as? String,
            professor: post(stimulus["professor"]),
            students: (stimulus["students"] as? [Any] ?? []).compactMap(post),
            minWords: stimulus["minWords"] as? Int,
            scenario: stimulus["scenario"] as? String,
            recipient: recipient?["name"] as? String,
            subject: stimulus["subject"] as? String,
            bullets: (stimulus["bullets"] as? [[String: Any]] ?? []).compactMap { $0["text"] as? String },
            timeLimitSeconds: stimulus["timeLimitSeconds"] as? Int,
        )
    }

    private static func speaking(_ stimulus: [String: Any]) -> SpeakingStimulus {
        let image = stimulus["image"] as? [String: Any]
        return SpeakingStimulus(
            scenario: stimulus["scenario"] as? String,
            scenarioAudioURL: audioURL(stimulus["scenarioAudio"]),
            imageURL: ((image?["url"] ?? image?["src"]) as? String).flatMap(URL.init(string:)),
            interviewerName: (stimulus["interviewer"] as? [String: Any])?["name"] as? String,
        )
    }

    private static func speakingItem(_ node: [String: Any], taskType: TaskType) -> SpeakingItem? {
        guard taskType.isSpeaking, let id = (node["itemId"] as? String).flatMap(UUID.init(uuidString:)),
              let ordinal = node["ordinal"] as? Int else { return nil }
        let text = node["text"] as? String ?? ""
        let words = node["wordCount"] as? Int ?? text.split(whereSeparator: \.isWhitespace).count
        let seconds = node["responseSeconds"] as? Int
            ?? (taskType == .takeAnInterview ? 45 : defaultResponseSeconds(wordCount: words))
        return SpeakingItem(
            id: id,
            ordinal: ordinal,
            text: text,
            audioURL: audioURL(node["audio"]),
            responseSeconds: seconds,
            modelAnswer: (node["modelAnswer"] as? [String: Any]).flatMap(modelAnswer),
        )
    }

    private static func modelAnswer(_ node: [String: Any]) -> ModelAnswer? {
        guard let text = node["text"] as? String, !text.isEmpty else { return nil }
        return ModelAnswer(text: text, source: node["source"] as? String, audioURL: audioURL(node["audio"]))
    }

    private static func audioURL(_ value: Any?) -> URL? {
        ((value as? [String: Any])?["url"] as? String).flatMap(URL.init(string:))
    }

    /// The Listen and Repeat window of docs/03 §4.11 when the payload has none: 8–12 s by the sentence length.
    static func defaultResponseSeconds(wordCount: Int) -> Int {
        min(12, max(8, 6 + Int((0.4 * Double(wordCount)).rounded(.up))))
    }
}
