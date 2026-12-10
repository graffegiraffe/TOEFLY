import Foundation
import OpenAPIRuntime
import ProfileAPI

extension LiveProfileRepository: AccountRepository {
    private typealias Schemas = ProfileAPI.Components.Schemas

    public func editableProfile() async throws(APIError) -> Versioned<UserProfile> {
        try await call {
            guard case let .ok(ok) = try await client.getMe() else { throw APIError.unexpected }
            return try Versioned(ProfileMapping.profile(ok.body.json), etag: ok.headers.eTag)
        }
    }

    public func rename(_ displayName: String, etag: String?) async throws(APIError) -> Versioned<UserProfile> {
        try await call {
            let output = try await client.updateMe(
                headers: .init(ifMatch: etag),
                body: .applicationMergePatchJson(.init(displayName: displayName)),
            )
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            return try Versioned(ProfileMapping.profile(ok.body.json), etag: ok.headers.eTag)
        }
    }

    public func preferences() async throws(APIError) -> Versioned<Preferences> {
        try await call {
            guard case let .ok(ok) = try await client.getPreferences() else { throw APIError.unexpected }
            return try Versioned(Self.preferences(ok.body.json), etag: ok.headers.eTag)
        }
    }

    public func savePreferences(
        _ preferences: Preferences,
        etag: String?,
    ) async throws(APIError) -> Versioned<Preferences> {
        try await call {
            let output = try await client.updatePreferences(
                headers: .init(ifMatch: etag),
                body: .json(.init(
                    timezone: preferences.timezone,
                    explanationLanguage: preferences.explanationLanguage == .ru ? .ru : .en,
                    minutesPerDay: preferences.minutesPerDay,
                    preferredStudyTime: preferences.preferredStudyTime,
                )),
            )
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            return try Versioned(Self.preferences(ok.body.json), etag: ok.headers.eTag)
        }
    }

    public func editableGoal() async throws(APIError) -> Versioned<StudyGoal>? {
        do {
            return try await call {
                guard case let .ok(ok) = try await client.getStudyGoal() else { throw APIError.unexpected }
                return try Versioned(goal(ok.body.json), etag: ok.headers.eTag)
            }
        } catch .server(status: 404, _, _) {
            return nil
        }
    }

    public func saveGoal(_ update: StudyGoalUpdate, etag: String?) async throws(APIError) -> Versioned<StudyGoal> {
        try await call {
            let date = update.examBooked ? update.examDate
                .map { LocalDateFormat.string(from: $0, timeZone: timeZone()) }
                : nil
            let output = try await client.changeStudyGoal(
                headers: .init(ifMatch: etag),
                body: .json(.init(
                    overallTarget: update.overallTarget,
                    examBooked: update.examBooked,
                    examDate: date,
                    minutesPerDay: update.minutesPerDay,
                )),
            )
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            return try Versioned(goal(ok.body.json), etag: ok.headers.eTag)
        }
    }

    public func consentRecords() async throws(APIError) -> [ConsentRecord] {
        try await call {
            guard case let .ok(ok) = try await client.listConsents() else { throw APIError.unexpected }
            return try ok.body.json.items.compactMap { consent in
                ConsentType(rawValue: consent.consentType.rawValue).map {
                    ConsentRecord(type: $0, granted: consent.granted, recordedAt: consent.recordedAt)
                }
            }
        }
    }

    public func requestExport() async throws(APIError) -> ExportRequestOutcome {
        do {
            return try await call {
                let output = try await client.requestDataExport(headers: .init(idempotencyKey: UUID().uuidString))
                guard case let .accepted(accepted) = output else { throw APIError.unexpected }
                return try .started(Self.export(accepted.body.json))
            }
        } catch .server(status: 409, _, _) {
            return .tooSoon
        }
    }

    public func export(id: UUID) async throws(APIError) -> DataExport {
        try await call {
            guard case let .ok(ok) = try await client.getDataExport(path: .init(exportId: id.lowercased))
            else { throw APIError.unexpected }
            return try Self.export(ok.body.json)
        }
    }

    public func requestDeletion() async throws(APIError) -> DeletionOutcome {
        do {
            return try await call {
                let output = try await client.requestAccountDeletion(
                    headers: .init(idempotencyKey: UUID().uuidString),
                    body: .json(.init(confirmation: "DELETE")),
                )
                guard case let .accepted(accepted) = output else { throw APIError.unexpected }
                let deletion = try accepted.body.json
                return .accepted(AccountDeletion(
                    status: AccountDeletionStatus(rawValue: deletion.status.rawValue) ?? .requested,
                    legalDeadlineAt: deletion.legalDeadlineAt,
                ))
            }
        } catch .server(status: 403, _, _) {
            return .needsReauthentication
        } catch .server(status: 409, _, _) {
            return .alreadyRequested
        }
    }

    public func signOutEverywhere() async throws(APIError) {
        try await call {
            guard case .noContent = try await client.signOutEverywhere() else { throw APIError.unexpected }
        }
    }

    private func goal(_ dto: Schemas.StudyGoal) -> StudyGoal {
        StudyGoal(
            overallTarget: dto.overallTarget,
            examBooked: dto.examBooked,
            examDate: LocalDateFormat.date(from: dto.examDate, timeZone: timeZone()),
            minutesPerDay: dto.minutesPerDay,
        )
    }

    private static func preferences(_ dto: Schemas.Preferences) -> Preferences {
        Preferences(
            timezone: dto.timezone,
            explanationLanguage: ExplanationLanguage(rawValue: dto.explanationLanguage.rawValue) ?? .en,
            minutesPerDay: dto.minutesPerDay,
            preferredStudyTime: dto.preferredStudyTime,
        )
    }

    private static func export(_ dto: Schemas.DataExport) throws -> DataExport {
        guard let id = UUID(uuidString: dto.id) else { throw APIError.unexpected }
        return DataExport(
            id: id,
            status: DataExportStatus(rawValue: dto.status.rawValue) ?? .requested,
            requestedAt: dto.requestedAt,
            readyAt: dto.readyAt,
        )
    }
}
