import Foundation
import NotificationAPI
import OpenAPIRuntime

/// The in-app feed, the notification settings and the push devices (notification-service,
/// docs/05-api-contracts.md §6.13).
public protocol NotificationRepository: Sendable {
    func feed() async throws(APIError) -> NotificationFeed
    func markRead(id: UUID) async throws(APIError)
    func markAllRead() async throws(APIError)
    func settings() async throws(APIError) -> Versioned<NotificationSettings>
    /// `PUT` with `If-Match`; the server rearranges the reminders (AC-19.07.1).
    func save(_ settings: NotificationSettings, etag: String?) async throws(APIError) -> Versioned<NotificationSettings>
    func registerDevice(token: String) async throws(APIError)
    func removeDevice(token: String) async throws(APIError)
}

public struct LiveNotificationRepository: NotificationRepository {
    private typealias Schemas = NotificationAPI.Components.Schemas

    private let client: NotificationAPI.Client

    public init(client: NotificationAPI.Client) {
        self.client = client
    }

    public func feed() async throws(APIError) -> NotificationFeed {
        try await call {
            guard case let .ok(ok) = try await client.listNotifications(query: .init(limit: 50))
            else { throw APIError.unexpected }
            let page = try ok.body.json
            return NotificationFeed(
                items: page.items.compactMap { item in
                    UUID(uuidString: item.notificationId).map { id in
                        AppNotification(
                            id: id,
                            type: NotificationType(rawValue: item._type.rawValue),
                            title: item.title,
                            body: item.body,
                            link: item.link,
                            createdAt: item.createdAt,
                            read: item.read,
                        )
                    }
                },
                unreadCount: page.unreadCount,
            )
        }
    }

    public func markRead(id: UUID) async throws(APIError) {
        try await call {
            let output = try await client.markNotificationRead(path: .init(notificationId: id.uuidString.lowercased()))
            guard case .noContent = output else { throw APIError.unexpected }
        }
    }

    public func markAllRead() async throws(APIError) {
        try await call {
            guard case .noContent = try await client.markAllNotificationsRead() else { throw APIError.unexpected }
        }
    }

    public func settings() async throws(APIError) -> Versioned<NotificationSettings> {
        try await call {
            guard case let .ok(ok) = try await client.getNotificationPreferences() else { throw APIError.unexpected }
            return try Versioned(Self.settings(ok.body.json), etag: ok.headers.eTag)
        }
    }

    public func save(
        _ settings: NotificationSettings,
        etag: String?,
    ) async throws(APIError) -> Versioned<NotificationSettings> {
        try await call {
            let types: [Schemas.TypePreference] = settings.types.compactMap { row in
                Schemas.NotificationType(rawValue: row.type.rawValue).map {
                    Schemas.TypePreference(
                        _type: $0,
                        channels: .init(email: row.email, push: row.push, inApp: row.inApp),
                    )
                }
            }
            let output = try await client.putNotificationPreferences(
                headers: .init(ifMatch: etag),
                body: .json(.init(
                    types: types,
                    reminderTime: settings.reminderTime,
                    quietHours: .init(start: settings.quietStart, end: settings.quietEnd),
                )),
            )
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            return try Versioned(Self.settings(ok.body.json), etag: ok.headers.eTag)
        }
    }

    public func registerDevice(token: String) async throws(APIError) {
        try await call {
            // Builds without an App Store signature get sandbox tokens (05 §6.13 note 3).
            let output = try await client.registerDevice(body: .json(.init(
                token: token,
                platform: .ios,
                environment: .sandbox,
            )))
            guard case .created = output else { throw APIError.unexpected }
        }
    }

    public func removeDevice(token: String) async throws(APIError) {
        try await call {
            guard case .noContent = try await client.deleteDevice(path: .init(deviceToken: token))
            else { throw APIError.unexpected }
        }
    }

    private static func settings(_ dto: Schemas.NotificationPreferences) -> NotificationSettings {
        NotificationSettings(
            types: dto.types.compactMap { row in
                NotificationType(rawValue: row._type.rawValue).map {
                    TypeChannels(
                        type: $0,
                        push: row.channels.push,
                        email: row.channels.email,
                        inApp: row.channels.inApp,
                    )
                }
            },
            reminderTime: dto.reminderTime,
            quietStart: dto.quietHours.start,
            quietEnd: dto.quietHours.end,
            timezone: dto.timezone,
            hasPushDevice: dto.hasPushDevice,
        )
    }
}
