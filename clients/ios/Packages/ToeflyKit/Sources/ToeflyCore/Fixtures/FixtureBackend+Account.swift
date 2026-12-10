import Foundation

/// The account of the in-memory backend (phase 12e): billing-service and the Settings of profile-service.
extension FixtureBackend {
    func respondBilling(_ operationID: String, _ request: OpenTaskRequest) -> FixtureReply? {
        switch operationID {
        case "listPlanTiers": FixtureReply(billing.planTiers())
        case "getCurrentSubscription": FixtureReply(billing.current())
        case "getMyEntitlements": FixtureReply(billing.rights())
        case "listMyPayments": FixtureReply(billing.listPayments())
        case "cancelSubscription": FixtureReply(billing.cancel())
        case "resumeSubscription": FixtureReply(billing.resume())
        case "submitAppStoreTransaction": FixtureReply(billing.submitTransaction(request.json))
        default: nil
        }
    }

    /// The push tokens registered with `POST /devices` (phase 12e).
    public var pushDevices: [String] {
        notifications.devices
    }

    /// The feed, the channels and the push devices (notification-service, phase 12e).
    func respondNotifications(_ operationID: String, _ request: OpenTaskRequest) -> FixtureReply? {
        switch operationID {
        case "listNotifications": FixtureReply(notifications.feed())
        case "markNotificationRead": FixtureReply(notifications.markRead(request.after("notifications")))
        case "markAllNotificationsRead": FixtureReply(notifications.markAllRead())
        case "getNotificationPreferences":
            FixtureReply(status: 200, json: notifications.preferences, etag: notifications.etag)
        case "putNotificationPreferences": notifications.save(request.json, ifMatch: request.ifMatch)
        case "registerDevice": FixtureReply(notifications.register(request.json))
        // After "Sign out of all devices" the access token is revoked: the device can no longer be removed.
        case "deleteDevice" where account.signedOutEverywhere: FixtureReply(status: 401, json: nil)
        case "deleteDevice": FixtureReply(notifications.remove(request.after("devices")))
        default: nil
        }
    }

    /// Settings with `ETag` and `If-Match`, the export and the deletion (profile-service, phase 12e).
    func respondAccount(_ operationID: String, _ request: OpenTaskRequest) -> FixtureReply? {
        switch operationID {
        case "getMe":
            return FixtureReply(status: 200, json: profile, etag: account.tag(\.profile))
        case "updateMe":
            guard request.ifMatch == account.tag(\.profile) else { return preconditionFailed(\.profile) }
            if let name = request.json["displayName"] as? String {
                profile["displayName"] = name
            }
            account.profile += 1
            return FixtureReply(status: 200, json: profile, etag: account.tag(\.profile))
        case "getPreferences":
            return FixtureReply(status: 200, json: preferences, etag: account.tag(\.preferences))
        case "updatePreferences":
            guard request.ifMatch == account.tag(\.preferences) else { return preconditionFailed(\.preferences) }
            for key in ["timezone", "explanationLanguage", "minutesPerDay", "preferredStudyTime"] {
                onboarding[key] = request.json[key] ?? onboarding[key]
            }
            account.preferences += 1
            return FixtureReply(status: 200, json: preferences, etag: account.tag(\.preferences))
        case "getStudyGoal":
            guard onboarding["status"] as? String == "COMPLETED" else { return FixtureReply(status: 404, json: nil) }
            return FixtureReply(status: 200, json: goal, etag: account.tag(\.goal))
        case "changeStudyGoal":
            guard request.ifMatch == account.tag(\.goal) else { return preconditionFailed(\.goal) }
            for key in ["overallTarget", "examBooked", "minutesPerDay"] {
                onboarding[key] = request.json[key] ?? onboarding[key]
            }
            onboarding["examDate"] = request.json["examDate"]
            account.goal += 1
            return FixtureReply(status: 200, json: goal, etag: account.tag(\.goal))
        case "requestDataExport":
            return FixtureReply(account.requestExport(now: now()))
        case "getDataExport":
            return FixtureReply(account.export(request.after("data-exports")))
        case "requestAccountDeletion":
            return FixtureReply(account.requestDeletion(now: now()))
        case "signOutEverywhere":
            account.signedOutEverywhere = true
            return FixtureReply(status: 204, json: nil)
        default:
            return nil
        }
    }

    private var preferences: [String: Any] {
        [
            "timezone": onboarding["timezone"] ?? "Europe/Minsk",
            "explanationLanguage": onboarding["explanationLanguage"] ?? "en",
            "minutesPerDay": onboarding["minutesPerDay"] ?? 45,
            "preferredStudyTime": onboarding["preferredStudyTime"] ?? "19:00",
        ]
    }

    private var goal: [String: Any] {
        var goal: [String: Any] = [
            "overallTarget": onboarding["overallTarget"] ?? 4.5,
            "examBooked": onboarding["examBooked"] ?? false,
            "minutesPerDay": onboarding["minutesPerDay"] ?? 60,
            "revision": account.goal,
        ]
        goal["examDate"] = onboarding["examDate"] as? String
        return goal
    }

    private func preconditionFailed(_ version: KeyPath<FixtureAccount, Int>) -> FixtureReply {
        FixtureReply(status: 412, json: nil, etag: account.tag(version))
    }
}

/// Versions of the Settings resources, the export and the deletion of the in-memory backend (phase 12e).
struct FixtureAccount {
    var profile = 1
    var preferences = 1
    var goal = 1
    var signedOutEverywhere = false
    private var exportId: String?
    private var deletionAttempts = 0

    func tag(_ version: KeyPath<FixtureAccount, Int>) -> String {
        "\"\(self[keyPath: version])\""
    }

    /// One export a day (AC-31.03.3): the second request is refused.
    mutating func requestExport(now: Date) -> (Int, Any?) {
        guard exportId == nil else { return (409, nil) }
        let id = "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a6801"
        exportId = id
        return (202, ["id": id, "status": "REQUESTED", "requestedAt": Timestamp.string(from: now)])
    }

    func export(_ id: String) -> (Int, Any?) {
        guard id == exportId else { return (404, nil) }
        return (200, ["id": id, "status": "REQUESTED", "requestedAt": "2026-11-19T07:00:00Z"])
    }

    /// The sign-in of the fixtures is never fresh at first: the first request asks for a new sign-in (AC-31.04.1).
    mutating func requestDeletion(now: Date) -> (Int, Any?) {
        deletionAttempts += 1
        switch deletionAttempts {
        case 1: return (403, nil)
        case 2:
            return (202, [
                "id": "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a6901", "status": "REQUESTED",
                "requestedAt": Timestamp.string(from: now),
                "legalDeadlineAt": Timestamp.string(from: now.addingTimeInterval(30 * 86400)),
            ])
        default: return (409, nil)
        }
    }
}
