import Foundation
import Observation
import ToeflyCore

/// A page of Settings (docs/07-ux-ui.md §5.19; on iOS a list with sub-screens).
public enum SettingsPage: String, CaseIterable, Hashable, Sendable {
    case profile, goal, notifications, myTutor, appearance, privacy, account

    public var title: String {
        switch self {
        case .profile: "Profile"
        case .goal: "Goal and schedule"
        case .notifications: "Notifications"
        case .myTutor: "My tutor"
        case .appearance: "Appearance"
        case .privacy: "Privacy"
        case .account: "Account"
        }
    }

    public var symbol: String {
        switch self {
        case .profile: "person.crop.circle"
        case .goal: "target"
        case .notifications: "bell"
        case .myTutor: "person.2"
        case .appearance: "circle.lefthalf.filled"
        case .privacy: "hand.raised"
        case .account: "key"
        }
    }

    /// The goal and "My tutor" belong to learners; a tutor cannot join a tutor (AC-22.03.7).
    public static func pages(for profile: UserProfile?, notifications: Bool) -> [SettingsPage] {
        let learner = profile.map { $0.isStudent && !$0.roles.contains(.tutor) } ?? false
        return allCases.filter { page in
            switch page {
            case .goal, .myTutor: learner
            case .notifications: notifications
            default: true
            }
        }
    }
}

/// The message of a `412`: another device saved first (docs/05-api-contracts.md §2.7).
let changedElsewhere = "These settings changed on another device. Check them and save again."

/// Settings → Profile: the name for tutors and the greeting; the email only to read (docs/07-ux-ui.md §5.19).
@MainActor
@Observable
public final class ProfileSettingsViewModel {
    public var name = ""
    public private(set) var email = ""
    public private(set) var loadState: TutorLoadState = .loading
    public private(set) var saving = false
    public private(set) var message: String?
    public var onRenamed: ((UserProfile) -> Void)?

    private var saved: Versioned<UserProfile>?
    private let account: any AccountRepository

    public init(account: any AccountRepository) {
        self.account = account
    }

    public var canSave: Bool {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        return !saving && !trimmed.isEmpty && trimmed.count <= 100 && trimmed != saved?.value.displayName
    }

    public func load() async {
        do {
            let profile = try await account.editableProfile()
            saved = profile
            name = profile.value.displayName ?? ""
            email = profile.value.email
            loadState = .loaded
        } catch {
            loadState = .failed(error)
        }
    }

    public func save() async {
        guard canSave else { return }
        saving = true
        message = nil
        defer { saving = false }
        do {
            let profile = try await account.rename(
                name.trimmingCharacters(in: .whitespacesAndNewlines),
                etag: saved?.etag,
            )
            saved = profile
            name = profile.value.displayName ?? ""
            message = "Saved"
            onRenamed?(profile.value)
        } catch .server(status: 412, _, _) {
            await load()
            message = changedElsewhere
        } catch {
            message = error.message
        }
    }
}

/// Settings → Goal and schedule of a learner (US-02.05, docs/07-ux-ui.md §5.19): the target, the exam date or "I don't
/// have a date yet", minutes per day, the study time, the time zone and the language of the explanations.
@MainActor
@Observable
public final class GoalSettingsViewModel {
    public static let targets = Array(stride(from: 1.0, through: 6.0, by: 0.5))
    public static let minutes = [15, 20, 30, 45, 60, 90, 120, 180]

    public var target = 4.5
    public var examBooked = false
    public var examDate: Date
    public var minutesPerDay = 45
    public var studyTime: Date
    public var timezone = TimeZone.current.identifier
    public var language: ExplanationLanguage = .en
    public private(set) var loadState: TutorLoadState = .loading
    public private(set) var saving = false
    public private(set) var message: String?

    private var goal: Versioned<StudyGoal>?
    private var preferences: Versioned<Preferences>?
    private let account: any AccountRepository
    private let calendar: Calendar

    public init(account: any AccountRepository, calendar: Calendar = .current, now: Date = Date()) {
        self.account = account
        self.calendar = calendar
        examDate = calendar.date(byAdding: .month, value: 3, to: now) ?? now
        studyTime = calendar.date(bySettingHour: 19, minute: 0, second: 0, of: now) ?? now
    }

    /// AC-02.05.1: a new date or daily time rebuilds the weeks from next week on.
    public var appliesNextWeek: Bool {
        guard let saved = goal?.value else { return false }
        let date = examBooked ? examDate : nil
        return !sameDay(saved.examDate, date) || saved.minutesPerDay != minutesPerDay
    }

    public var studyTimeText: String {
        let parts = calendar.dateComponents([.hour, .minute], from: studyTime)
        return String(format: "%02d:%02d", parts.hour ?? 19, parts.minute ?? 0)
    }

    public func load() async {
        do {
            goal = try await account.editableGoal()
            preferences = try await account.preferences()
            if let value = goal?.value {
                target = value.overallTarget
                examBooked = value.examBooked
                examDate = value.examDate ?? examDate
                minutesPerDay = value.minutesPerDay
            }
            if let value = preferences?.value {
                timezone = value.timezone
                language = value.explanationLanguage
                studyTime = time(value.preferredStudyTime) ?? studyTime
            }
            loadState = .loaded
        } catch {
            loadState = .failed(error)
        }
    }

    public func save() async {
        guard !saving else { return }
        saving = true
        message = nil
        defer { saving = false }
        do {
            let update = StudyGoalUpdate(
                overallTarget: target,
                examBooked: examBooked,
                examDate: examBooked ? examDate : nil,
                minutesPerDay: minutesPerDay,
            )
            if goal != nil {
                goal = try await account.saveGoal(update, etag: goal?.etag)
            }
            let values = Preferences(
                timezone: timezone,
                explanationLanguage: language,
                minutesPerDay: minutesPerDay,
                preferredStudyTime: studyTimeText,
            )
            if values != preferences?.value {
                preferences = try await account.savePreferences(values, etag: preferences?.etag)
            }
            message = "Saved"
        } catch .server(status: 412, _, _) {
            await load()
            message = changedElsewhere
        } catch {
            message = error.message
        }
    }

    private func time(_ text: String) -> Date? {
        let parts = text.split(separator: ":").compactMap { Int($0) }
        guard parts.count >= 2 else { return nil }
        return calendar.date(bySettingHour: parts[0], minute: parts[1], second: 0, of: studyTime)
    }

    private func sameDay(_ first: Date?, _ second: Date?) -> Bool {
        switch (first, second) {
        case (nil, nil): true
        case let (first?, second?): calendar.isDate(first, inSameDayAs: second)
        default: false
        }
    }
}

/// Settings → Privacy (US-31.01–31.04): consents with their dates, what external AI receives, "Export my data" and
/// "Delete my account".
@MainActor
@Observable
public final class PrivacySettingsViewModel {
    public enum ExportState: Equatable {
        case idle
        case requested(DataExport)
        case ready(DataExport)
        case tooSoon
    }

    public enum DeletionState: Equatable {
        case idle, deleting
        /// The sign-in is older than five minutes: "Sign in again" (AC-31.04.1).
        case needsSignIn
        case failed(String)
    }

    public static let toggles: [ConsentType] = [.aiProcessing, .voiceRecordings, .marketingEmails]
    public static let exportKey = "privacy.export"

    /// AC-31.02.1: who processes what.
    public let aiDisclosure = "Your answers, chat messages and Speaking audio go to GroqCloud (language models and "
        + "speech recognition) and Azure AI Speech (pronunciation and voices) after your personal data is masked. "
        + "Local models check safety. The providers do not train on your data under their terms."
    public let deletionNote = "Your account is switched off at once and your data is deleted within 30 days, voice "
        + "recordings included. This cannot be undone."

    public var confirmation = ""
    public private(set) var consents: [ConsentType: ConsentRecord] = [:]
    public private(set) var loadState: TutorLoadState = .loading
    public private(set) var exportState: ExportState = .idle
    public private(set) var deletion: DeletionState = .idle
    public private(set) var message: String?
    /// AC-31.04.4: an App Store subscription is cancelled by the person, not by TOEFLY.
    public private(set) var hasAppStoreSubscription = false
    public var onDeleted: (() -> Void)?

    private let account: any AccountRepository
    private let session: any SessionControlling
    private let billing: (any BillingRepository)?
    private let values: any ValueStore

    public init(
        account: any AccountRepository,
        session: any SessionControlling,
        billing: (any BillingRepository)?,
        values: any ValueStore,
    ) {
        self.account = account
        self.session = session
        self.billing = billing
        self.values = values
    }

    public func title(_ type: ConsentType) -> String {
        switch type {
        case .aiProcessing: "AI processing"
        case .voiceRecordings: "Voice recordings"
        case .marketingEmails: "Product emails and tips"
        }
    }

    /// "Given on Nov 1" under a consent that is on (AC-31.01.2).
    public func detail(_ type: ConsentType) -> String? {
        guard let record = consents[type], record.granted else { return nil }
        return "Given on \(record.recordedAt.formatted(.dateTime.month(.abbreviated).day().locale(.enUS)))"
    }

    public func isGranted(_ type: ConsentType) -> Bool {
        consents[type]?.granted == true
    }

    public var canDelete: Bool {
        confirmation == "DELETE" && deletion != .deleting
    }

    public var exportText: String? {
        switch exportState {
        case .idle: nil
        case .requested: "Preparing your export… We'll email you a link when it is ready."
        case .ready: "Your export is ready. We've emailed you the link; it works for 7 days."
        case .tooSoon: "An export is already being prepared, or the last one is less than 24 hours old."
        }
    }

    public func load() async {
        do {
            let records = try await account.consentRecords()
            consents = Dictionary(records.map { ($0.type, $0) }) { _, last in last }
            loadState = .loaded
        } catch {
            loadState = .failed(error)
            return
        }
        hasAppStoreSubscription = await (try? billing?.currentPlan())?.provider == .appStore
        if let id = values.string(Self.exportKey).flatMap(UUID.init(uuidString:)),
           let export = try? await account.export(id: id) {
            exportState = export
                .status == .ready ? .ready(export) : (export.status == .expired ? .idle : .requested(export))
        }
    }

    /// The switches save at once (docs/07-ux-ui.md §5.19).
    public func set(_ type: ConsentType, granted: Bool) async {
        message = nil
        do {
            try await account.recordConsent(type, granted: granted)
            consents = try await Dictionary(account.consentRecords().map { ($0.type, $0) }) { _, last in last }
            message = "Saved"
        } catch {
            message = error.message
        }
    }

    public func requestExport() async {
        do {
            switch try await account.requestExport() {
            case let .started(export):
                values.set(export.id.uuidString, for: Self.exportKey)
                exportState = .requested(export)
            case .tooSoon:
                exportState = .tooSoon
            }
        } catch {
            message = error.message
        }
    }

    public func delete() async {
        guard canDelete else { return }
        deletion = .deleting
        do {
            switch try await account.requestDeletion() {
            case .accepted, .alreadyRequested:
                deletion = .idle
                onDeleted?()
            case .needsReauthentication:
                deletion = .needsSignIn
            }
        } catch {
            deletion = .failed(error.message)
        }
    }

    /// "Sign in again", then the deletion is sent once more.
    public func signInAgain() async {
        do {
            try await session.reauthenticate()
        } catch .cancelled {
            return
        } catch {
            deletion = .failed("We couldn't sign you in. Try again.")
            return
        }
        deletion = .idle
        await delete()
    }
}

/// Settings → Account (docs/07-ux-ui.md §5.19): "Sign out of all devices"; the password, two-factor sign-in and linked
/// accounts are in the Keycloak account console.
@MainActor
@Observable
public final class AccountSettingsViewModel {
    public var isConfirming = false
    public private(set) var working = false
    public private(set) var message: String?
    public let consoleURL: URL
    public var onSignedOutEverywhere: (() -> Void)?
    /// Runs while the access token still works: the push token of this device goes first (docs/10 §4.3).
    public var beforeSignOut: (@MainActor () async -> Void)?
    /// The sessions stayed: what `beforeSignOut` removed comes back.
    public var signOutFailed: (@MainActor () async -> Void)?

    private let account: any AccountRepository

    public init(account: any AccountRepository, issuer: URL) {
        self.account = account
        consoleURL = issuer.appending(path: "account")
    }

    /// AC-01.05.4: every session ends, this device too.
    public func signOutEverywhere() async {
        guard !working else { return }
        working = true
        defer { working = false }
        await beforeSignOut?()
        do {
            try await account.signOutEverywhere()
            onSignedOutEverywhere?()
        } catch {
            message = error.message
            await signOutFailed?()
        }
    }
}

/// The theme of Settings → Appearance (docs/07-ux-ui.md §5.19), kept on the device.
public enum AppearanceChoice: String, CaseIterable, Sendable {
    case system, light, dark

    public var title: String {
        rawValue.prefix(1).uppercased() + rawValue.dropFirst()
    }
}

@MainActor
@Observable
public final class AppearanceSettingsViewModel {
    public static let key = "appearance"

    public var choice: AppearanceChoice {
        didSet {
            values.set(choice == .system ? nil : choice.rawValue, for: Self.key)
            onChange?(choice)
        }
    }

    public var onChange: ((AppearanceChoice) -> Void)?
    private let values: any ValueStore

    public init(values: any ValueStore) {
        self.values = values
        choice = Self.stored(values)
    }

    public static func stored(_ values: any ValueStore) -> AppearanceChoice {
        values.string(key).flatMap(AppearanceChoice.init(rawValue:)) ?? .system
    }
}
