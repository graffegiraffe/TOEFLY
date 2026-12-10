import Foundation

/// Canonical `ExamKind` (docs/00-README.md): the short diagnostic of the onboarding and the full mock exam.
public enum ExamKind: String, Sendable, Equatable, CaseIterable {
    case diagnostic = "DIAGNOSTIC", mockExam = "MOCK_EXAM"

    public var label: String {
        self == .diagnostic ? "Diagnostic" : "Mock exam"
    }
}

public enum ExamSessionStatus: String, Sendable, Equatable {
    case inProgress = "IN_PROGRESS", awaitingEvaluation = "AWAITING_EVALUATION", completed = "COMPLETED"
    case abandoned = "ABANDONED"
}

/// The four sections in the fixed order of the exam (AC-03.01.3, AC-12.02.3).
public enum ExamSection: String, Sendable, Equatable, CaseIterable {
    case reading = "READING", listening = "LISTENING", writing = "WRITING", speaking = "SPEAKING"

    public var label: String {
        rawValue.prefix(1) + rawValue.dropFirst().lowercased()
    }

    /// The week section of the same name, for its symbol and tag colour.
    public var weekSection: WeekSection {
        switch self {
        case .reading: .reading
        case .listening: .listening
        case .writing: .writing
        case .speaking: .speaking
        }
    }
}

/// The stage the learner sees; `ADAPTIVE` hides whether the second module is `LOWER` or `UPPER` (AC-12.02.2).
public enum ExamModuleStage: String, Sendable, Equatable {
    case router = "ROUTER", adaptive = "ADAPTIVE", linear = "LINEAR"
}

public enum ExamModuleStatus: String, Sendable, Equatable {
    case pending = "PENDING", inProgress = "IN_PROGRESS", submitted = "SUBMITTED"
}

public enum ExamModuleLevel: String, Sendable, Equatable {
    case router = "ROUTER", lower = "LOWER", upper = "UPPER"
}

public struct ExamModuleSummary: Sendable, Equatable {
    public var id: UUID
    public var section: ExamSection
    public var stage: ExamModuleStage
    public var status: ExamModuleStatus
    public var timeLimitSeconds: Int

    public init(
        id: UUID,
        section: ExamSection,
        stage: ExamModuleStage,
        status: ExamModuleStatus,
        timeLimitSeconds: Int,
    ) {
        self.id = id
        self.section = section
        self.stage = stage
        self.status = status
        self.timeLimitSeconds = timeLimitSeconds
    }
}

/// `ExamSession` of mockexam-service (docs/05-api-contracts.md §6.9).
public struct ExamSession: Sendable, Equatable {
    public var id: UUID
    public var kind: ExamKind
    public var status: ExamSessionStatus
    public var weekTaskId: UUID?
    public var startedAt: Date
    public var completedAt: Date?
    public var currentModuleId: UUID?
    public var currentSection: ExamSection?
    public var modules: [ExamModuleSummary]

    public init(
        id: UUID,
        kind: ExamKind,
        status: ExamSessionStatus,
        weekTaskId: UUID? = nil,
        startedAt: Date,
        completedAt: Date? = nil,
        currentModuleId: UUID? = nil,
        currentSection: ExamSection? = nil,
        modules: [ExamModuleSummary] = [],
    ) {
        self.id = id
        self.kind = kind
        self.status = status
        self.weekTaskId = weekTaskId
        self.startedAt = startedAt
        self.completedAt = completedAt
        self.currentModuleId = currentModuleId
        self.currentSection = currentSection
        self.modules = modules
    }
}

/// A closed task of a module: an `EXAM` attempt of practice-service, drawn by the players of 12b.
public struct ExamAttempt: Sendable, Equatable {
    public var attempt: PracticeAttempt

    public init(attempt: PracticeAttempt) {
        self.attempt = attempt
    }
}

/// A Writing or Speaking task of a module: the client hands it in to assessment-service with the session id.
public struct ExamProduction: Sendable, Equatable {
    public var itemSetId: UUID
    public var taskType: TaskType
    /// The items the diagnostic plays (docs/03 §9.1); empty keeps the whole set.
    public var itemOrdinals: [Int]
    public var submissionId: UUID?

    public init(itemSetId: UUID, taskType: TaskType, itemOrdinals: [Int] = [], submissionId: UUID? = nil) {
        self.itemSetId = itemSetId
        self.taskType = taskType
        self.itemOrdinals = itemOrdinals
        self.submissionId = submissionId
    }
}

/// The current module with its tasks and the server deadline (INV-EXM-02).
public struct ExamModule: Sendable, Equatable {
    public var id: UUID
    public var sessionId: UUID
    public var section: ExamSection
    public var stage: ExamModuleStage
    public var timeLimitSeconds: Int
    public var deadlineAt: Date
    /// The clock of the server when it answered, to correct the clock of the device.
    public var serverTime: Date
    public var attempts: [ExamAttempt]
    public var productions: [ExamProduction]

    public init(
        id: UUID,
        sessionId: UUID,
        section: ExamSection,
        stage: ExamModuleStage,
        timeLimitSeconds: Int,
        deadlineAt: Date,
        serverTime: Date,
        attempts: [ExamAttempt] = [],
        productions: [ExamProduction] = [],
    ) {
        self.id = id
        self.sessionId = sessionId
        self.section = section
        self.stage = stage
        self.timeLimitSeconds = timeLimitSeconds
        self.deadlineAt = deadlineAt
        self.serverTime = serverTime
        self.attempts = attempts
        self.productions = productions
    }
}

/// The answer to a module hand-in: the session and the next module, nil after the last one.
public struct ExamTransition: Sendable, Equatable {
    public var session: ExamSession
    public var nextModule: ExamModule?

    public init(session: ExamSession, nextModule: ExamModule?) {
        self.session = session
        self.nextModule = nextModule
    }
}

public enum SectionResultStatus: String, Sendable, Equatable {
    case scored = "SCORED", pending = "PENDING", skipped = "SKIPPED"
}

public struct SectionResult: Sendable, Equatable {
    public var section: ExamSection
    public var status: SectionResultStatus
    public var band: Double?
    public var cefr: String?
    public var rawScore: Double?
    public var maxScore: Double?
    public var level: ExamModuleLevel?

    public init(
        section: ExamSection,
        status: SectionResultStatus,
        band: Double? = nil,
        cefr: String? = nil,
        rawScore: Double? = nil,
        maxScore: Double? = nil,
        level: ExamModuleLevel? = nil,
    ) {
        self.section = section
        self.status = status
        self.band = band
        self.cefr = cefr
        self.rawScore = rawScore
        self.maxScore = maxScore
        self.level = level
    }
}

/// `ExamResult` (AC-12.03.1–3): bands by section, the overall, CEFR and the comparable 0–120 score.
public struct ExamResult: Sendable, Equatable {
    public var sessionId: UUID
    public var kind: ExamKind
    public var status: ExamSessionStatus
    /// True while a section is still `PENDING`.
    public var provisional: Bool
    public var sections: [SectionResult]
    public var overall: Double?
    public var cefr: String?
    public var comparable: Int?
    public var startedAt: Date?
    public var completedAt: Date?

    public init(
        sessionId: UUID,
        kind: ExamKind,
        status: ExamSessionStatus,
        provisional: Bool,
        sections: [SectionResult],
        overall: Double? = nil,
        cefr: String? = nil,
        comparable: Int? = nil,
        startedAt: Date? = nil,
        completedAt: Date? = nil,
    ) {
        self.sessionId = sessionId
        self.kind = kind
        self.status = status
        self.provisional = provisional
        self.sections = sections
        self.overall = overall
        self.cefr = cefr
        self.comparable = comparable
        self.startedAt = startedAt
        self.completedAt = completedAt
    }
}

/// How a start ended: a new session, or the one already running (`409 exam-session-active`, INV-EXM-05).
public enum ExamStart: Sendable, Equatable {
    case started(ExamSession)
    case resumed(sessionId: UUID)

    public var sessionId: UUID {
        switch self {
        case let .started(session): session.id
        case let .resumed(sessionId): sessionId
        }
    }
}

/// Problems of mockexam-service the screens tell apart (docs/05-api-contracts.md §6.9).
public enum ExamProblem: String, Sendable, Equatable {
    case sessionActive = "exam-session-active"
    case moduleLocked = "exam-module-locked"
    case timeExpired = "attempt-time-expired"
    case sessionClosed = "exam-session-closed"
    case resultNotReady = "exam-result-not-ready"
    case entitlementRequired = "entitlement-required"
    case poolExhausted = "exam-pool-exhausted"

    /// The module on screen is no longer the current one: its time ran out, it was handed in or the session ended.
    public var moduleGone: Bool {
        self == .moduleLocked || self == .timeExpired || self == .sessionClosed
    }
}
