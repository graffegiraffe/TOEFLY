import Foundation

/// A resource and the `ETag` its change sends back as `If-Match` (docs/05-api-contracts.md §2.7).
public struct Versioned<Value: Sendable & Equatable>: Sendable, Equatable {
    public var value: Value
    public var etag: String?

    public init(_ value: Value, etag: String?) {
        self.value = value
        self.etag = etag
    }
}

/// `GET /me/preferences` (Settings → Goal and schedule, Learning).
public struct Preferences: Sendable, Equatable {
    public var timezone: String
    public var explanationLanguage: ExplanationLanguage
    public var minutesPerDay: Int
    /// "19:00"
    public var preferredStudyTime: String

    public init(
        timezone: String,
        explanationLanguage: ExplanationLanguage,
        minutesPerDay: Int,
        preferredStudyTime: String,
    ) {
        self.timezone = timezone
        self.explanationLanguage = explanationLanguage
        self.minutesPerDay = minutesPerDay
        self.preferredStudyTime = preferredStudyTime
    }
}

/// The goal as Settings → Goal and schedule changes it (US-02.05).
public struct StudyGoalUpdate: Sendable, Equatable {
    public var overallTarget: Double
    public var examBooked: Bool
    public var examDate: Date?
    public var minutesPerDay: Int

    public init(overallTarget: Double, examBooked: Bool, examDate: Date?, minutesPerDay: Int) {
        self.overallTarget = overallTarget
        self.examBooked = examBooked
        self.examDate = examDate
        self.minutesPerDay = minutesPerDay
    }
}

/// A consent with the time it was given or withdrawn (AC-31.01.2).
public struct ConsentRecord: Sendable, Equatable {
    public var type: ConsentType
    public var granted: Bool
    public var recordedAt: Date

    public init(type: ConsentType, granted: Bool, recordedAt: Date) {
        self.type = type
        self.granted = granted
        self.recordedAt = recordedAt
    }
}

public enum DataExportStatus: String, Sendable, Equatable {
    case requested = "REQUESTED", ready = "READY", expired = "EXPIRED"
}

/// A GDPR export (US-31.03).
public struct DataExport: Sendable, Equatable, Identifiable {
    public var id: UUID
    public var status: DataExportStatus
    public var requestedAt: Date
    public var readyAt: Date?

    public init(id: UUID, status: DataExportStatus, requestedAt: Date, readyAt: Date? = nil) {
        self.id = id
        self.status = status
        self.requestedAt = requestedAt
        self.readyAt = readyAt
    }
}

public enum ExportRequestOutcome: Sendable, Equatable {
    case started(DataExport)
    /// An export is running or the last one is less than 24 hours old (AC-31.03.3).
    case tooSoon
}

public enum AccountDeletionStatus: String, Sendable, Equatable {
    case requested = "REQUESTED", processing = "PROCESSING", completed = "COMPLETED"
}

public struct AccountDeletion: Sendable, Equatable {
    public var status: AccountDeletionStatus
    public var legalDeadlineAt: Date

    public init(status: AccountDeletionStatus, legalDeadlineAt: Date) {
        self.status = status
        self.legalDeadlineAt = legalDeadlineAt
    }
}

public enum DeletionOutcome: Sendable, Equatable {
    case accepted(AccountDeletion)
    /// The last sign-in is older than five minutes: sign in again first (AC-31.04.1, T-F8-01).
    case needsReauthentication
    case alreadyRequested
}

/// Profile, preferences, the goal, consents, export, deletion and sessions for Settings (profile-service,
/// docs/05-api-contracts.md §6.1).
public protocol AccountRepository: Sendable {
    func editableProfile() async throws(APIError) -> Versioned<UserProfile>
    /// `PATCH /me` (merge-patch) with `If-Match`; `412` when another device changed it first.
    func rename(_ displayName: String, etag: String?) async throws(APIError) -> Versioned<UserProfile>
    func preferences() async throws(APIError) -> Versioned<Preferences>
    func savePreferences(_ preferences: Preferences, etag: String?) async throws(APIError) -> Versioned<Preferences>
    /// nil before the onboarding (404).
    func editableGoal() async throws(APIError) -> Versioned<StudyGoal>?
    func saveGoal(_ goal: StudyGoalUpdate, etag: String?) async throws(APIError) -> Versioned<StudyGoal>
    func consentRecords() async throws(APIError) -> [ConsentRecord]
    func recordConsent(_ type: ConsentType, granted: Bool) async throws(APIError)
    func requestExport() async throws(APIError) -> ExportRequestOutcome
    func export(id: UUID) async throws(APIError) -> DataExport
    /// `POST /me/deletion-request` with the word DELETE (AC-31.04.1).
    func requestDeletion() async throws(APIError) -> DeletionOutcome
    /// "Sign out of all devices" (AC-01.05.4).
    func signOutEverywhere() async throws(APIError)
}
