import Foundation
import Observation
import ToeflyCore

/// Push on the device: the permission and the APNs token (`UIApplication` in the app, stubs in tests).
public protocol PushRegistering: Sendable {
    func isAuthorized() async -> Bool
    /// The APNs token, or nil when iOS refuses it: a build without `aps-environment` (no Apple Developer account).
    func deviceToken() async -> Data?
}

/// Local notifications of the device (`UNUserNotificationCenter` in the app).
public protocol LocalNotificationScheduling: Sendable {
    /// Replaces the pending daily reminders with these dates.
    func scheduleReminders(at dates: [Date], title: String, body: String, link: String) async
    func removeReminders() async
}

/// notification-service and the device (phase 12e).
public struct NotificationServices: Sendable {
    public var repository: any NotificationRepository
    public var push: any PushRegistering
    public var local: any LocalNotificationScheduling

    public init(
        repository: any NotificationRepository,
        push: any PushRegistering,
        local: any LocalNotificationScheduling,
    ) {
        self.repository = repository
        self.push = push
        self.local = local
    }
}

/// The push token of the signed-in user on this device (05 §6.13 note 3): the APNs token when iOS gives one, else the
/// demo token of the simulator, registered with `POST /devices` and removed at sign-out (docs/10 §4.3). In the demo
/// mode the daily reminder is also a local notification.
@MainActor
public final class PushTokenSync {
    public private(set) var token: String?
    public private(set) var isDemo = false

    private let services: NotificationServices
    private let values: any ValueStore

    public init(services: NotificationServices, values: any ValueStore) {
        self.services = services
        self.values = values
    }

    public func register() async {
        let registered = token ?? values.string(PushToken.key)
        guard await services.push.isAuthorized() else {
            // Notifications are off in iOS: nothing would show, so the device leaves the server too.
            if registered != nil {
                await unregister()
            }
            return
        }
        let apns = await services.push.deviceToken().map(PushToken.hex)
        let token = apns ?? PushToken.demo(values)
        isDemo = apns == nil
        guard await (try? services.repository.registerDevice(token: token)) != nil else { return }
        // A new token (APNs rotated it, or the demo token gave way to APNs) replaces the old one.
        if let registered, registered != token {
            try? await services.repository.removeDevice(token: registered)
        }
        self.token = token
        values.set(token, for: PushToken.key)
    }

    public func unregister() async {
        guard let token = token ?? values.string(PushToken.key) else { return }
        try? await services.repository.removeDevice(token: token)
        values.set(nil, for: PushToken.key)
        self.token = nil
        await services.local.removeReminders()
    }

    /// The local daily reminders of the demo mode; with an APNs token the server sends them as push.
    public func refreshReminders(todayDone: Bool, now: Date, calendar: Calendar) async {
        guard isDemo, let settings = try? await services.repository.settings().value else {
            await services.local.removeReminders()
            return
        }
        let dates = LocalReminderPlan.dates(settings: settings, todayDone: todayDone, now: now, calendar: calendar)
        await services.local.scheduleReminders(
            at: dates,
            title: "Your plan for today",
            body: "Open TOEFLY to see today's tasks.",
            link: "/today",
        )
    }
}

/// Notifications center (docs/07-ux-ui.md §5.18, US-19.08): the in-app feed by day, unread marks, "Mark all as read";
/// a notification opens its screen.
@MainActor
@Observable
public final class NotificationsViewModel {
    public struct Day: Identifiable, Equatable {
        public var id: String {
            title
        }

        public var title: String
        public var items: [AppNotification]
    }

    public private(set) var loadState: TutorLoadState = .loading
    public private(set) var days: [Day] = []
    public private(set) var unreadCount = 0
    public var onOpen: ((DeepLink?) -> Void)?
    public var onUnreadChange: ((Int) -> Void)?

    private let repository: any NotificationRepository
    private let calendar: Calendar
    public let now: @Sendable () -> Date

    public init(
        repository: any NotificationRepository,
        calendar: Calendar = .current,
        now: @escaping @Sendable () -> Date = Date.init,
    ) {
        self.repository = repository
        self.calendar = calendar
        self.now = now
    }

    public var isEmpty: Bool {
        loadState == .loaded && days.isEmpty
    }

    public func load() async {
        do {
            let feed = try await repository.feed()
            unreadCount = feed.unreadCount
            days = group(feed.items)
            loadState = .loaded
            onUnreadChange?(unreadCount)
        } catch {
            loadState = .failed(error)
        }
    }

    /// Marks it read and opens its link (AC-19.05.3).
    public func open(_ item: AppNotification) async {
        if !item.read, await (try? repository.markRead(id: item.id)) != nil {
            mark(item.id)
        }
        onOpen?(item.link.flatMap(DeepLink.parse))
    }

    public func markAllRead() async {
        guard await (try? repository.markAllRead()) != nil else { return }
        days = days.map { day in
            Day(title: day.title, items: day.items.map { item in
                var item = item
                item.read = true
                return item
            })
        }
        unreadCount = 0
        onUnreadChange?(0)
    }

    private func mark(_ id: UUID) {
        for index in days.indices {
            if let item = days[index].items.firstIndex(where: { $0.id == id }) {
                days[index].items[item].read = true
            }
        }
        unreadCount = max(0, unreadCount - 1)
        onUnreadChange?(unreadCount)
    }

    /// "Today", "Yesterday", then "Nov 17" (docs/07-ux-ui.md §5.18).
    private func group(_ items: [AppNotification]) -> [Day] {
        let today = calendar.startOfDay(for: now())
        let sorted = items.sorted { $0.createdAt > $1.createdAt }
        var days: [Day] = []
        for item in sorted {
            let day = calendar.startOfDay(for: item.createdAt)
            let gap = calendar.dateComponents([.day], from: day, to: today).day ?? 0
            let title = switch gap {
            case 0: "Today"
            case 1: "Yesterday"
            default: item.createdAt.formatted(.dateTime.month(.abbreviated).day().locale(.enUS))
            }
            if days.last?.title == title {
                days[days.count - 1].items.append(item)
            } else {
                days.append(Day(title: title, items: [item]))
            }
        }
        return days
    }
}

/// Settings → Notifications (docs/07-ux-ui.md §5.19, US-19.07): the channels of every type, the reminder time and
/// quiet hours; every switch saves at once with `If-Match`. The push switch is there only on a device that gets push.
@MainActor
@Observable
public final class NotificationSettingsViewModel {
    public enum Channel: String, CaseIterable, Sendable {
        case push, email, inApp

        public var title: String {
            switch self {
            case .push: "Push"
            case .email: "Email"
            case .inApp: "In app"
            }
        }
    }

    public private(set) var loadState: TutorLoadState = .loading
    public private(set) var settings: NotificationSettings?
    public private(set) var authorized = true
    public private(set) var message: String?
    public var reminder: Date
    public var quietStart: Date
    public var quietEnd: Date

    private var etag: String?
    private let services: NotificationServices
    private let permission: any NotificationPermissionRequesting
    private let calendar: Calendar
    public var onChange: (() -> Void)?

    public init(
        services: NotificationServices,
        permission: any NotificationPermissionRequesting,
        calendar: Calendar = .current,
        now: Date = Date(),
    ) {
        self.services = services
        self.permission = permission
        self.calendar = calendar
        reminder = now
        quietStart = now
        quietEnd = now
    }

    /// "Times are in your time zone, Europe/Minsk."
    public var zoneNote: String? {
        settings.map {
            "In quiet hours emails and pushes wait until the end; in-app notifications still appear. "
                + "Times are in your time zone, \($0.timezone)."
        }
    }

    public func isOn(_ type: NotificationType, _ channel: Channel) -> Bool {
        guard let row = settings?.channels(of: type) else { return false }
        return switch channel {
        case .push: row.push
        case .email: row.email
        case .inApp: row.inApp
        }
    }

    public func load() async {
        authorized = await services.push.isAuthorized()
        do {
            let loaded = try await services.repository.settings()
            apply(loaded)
            loadState = .loaded
        } catch {
            loadState = .failed(error)
        }
    }

    /// "Allow notifications": the system alert, then the token is registered by the app.
    public func allow() async {
        await permission.requestAuthorization()
        authorized = await services.push.isAuthorized()
        onChange?()
    }

    public func set(_ type: NotificationType, _ channel: Channel, enabled: Bool) async {
        guard var next = settings, let index = next.types.firstIndex(where: { $0.type == type }) else { return }
        switch channel {
        case .push: next.types[index].push = enabled
        case .email: next.types[index].email = enabled
        case .inApp: next.types[index].inApp = enabled
        }
        await save(next)
    }

    /// The reminder time or quiet hours changed.
    public func saveTimes() async {
        guard var next = settings else { return }
        next.reminderTime = text(reminder)
        next.quietStart = text(quietStart)
        next.quietEnd = text(quietEnd)
        guard next != settings else { return }
        await save(next)
    }

    private func save(_ next: NotificationSettings) async {
        message = nil
        do {
            try await apply(services.repository.save(next, etag: etag))
            message = "Saved"
            onChange?()
        } catch .server(status: 412, _, _) {
            await load()
            message = "These settings changed on another device. Check them and save again."
        } catch {
            message = error.message
        }
    }

    private func apply(_ loaded: Versioned<NotificationSettings>) {
        settings = loaded.value
        etag = loaded.etag
        reminder = date(loaded.value.reminderTime) ?? reminder
        quietStart = date(loaded.value.quietStart) ?? quietStart
        quietEnd = date(loaded.value.quietEnd) ?? quietEnd
    }

    private func date(_ text: String) -> Date? {
        let parts = text.split(separator: ":").compactMap { Int($0) }
        guard parts.count == 2 else { return nil }
        return calendar.date(bySettingHour: parts[0], minute: parts[1], second: 0, of: reminder)
    }

    private func text(_ date: Date) -> String {
        let parts = calendar.dateComponents([.hour, .minute], from: date)
        return String(format: "%02d:%02d", parts.hour ?? 0, parts.minute ?? 0)
    }
}
