import Foundation
import ToeflyCore
import ToeflyFeatures
import UIKit
import UserNotifications

/// The app delegate of push (phase 12e): the APNs token and the notifications shown or tapped. A tap that launched the
/// app waits here until the model is attached, then in `AppModel` until the screens are ready.
@MainActor
final class AppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    private weak static var app: AppModel?
    /// A push tapped before the model was attached: the one that launched the app.
    private static var pending: PushLink?

    /// Attaches the model and hands it the push that launched the app, if any.
    static func attach(_ model: AppModel) {
        app = model
        if let pending {
            self.pending = nil
            Task { await model.openPush(pending.userInfo) }
        }
    }

    func application(
        _: UIApplication,
        didFinishLaunchingWithOptions _: [UIApplication.LaunchOptionsKey: Any]? = nil,
    ) -> Bool {
        UNUserNotificationCenter.current().delegate = self
        return true
    }

    func application(_: UIApplication, didRegisterForRemoteNotificationsWithDeviceToken deviceToken: Data) {
        SystemPush.tokens.resolve(deviceToken)
    }

    func application(_: UIApplication, didFailToRegisterForRemoteNotificationsWithError _: any Error) {
        // A build without `aps-environment` (no Apple Developer account): the demo token of the simulator follows.
        SystemPush.tokens.resolve(nil)
    }

    /// In the foreground a push shows as a banner too (AC-19.05.3).
    nonisolated func userNotificationCenter(
        _: UNUserNotificationCenter,
        willPresent _: UNNotification,
    ) async -> UNNotificationPresentationOptions {
        [.banner, .list, .sound]
    }

    nonisolated func userNotificationCenter(
        _: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse,
    ) async {
        await Self.open(PushLink(userInfo: response.notification.request.content.userInfo))
    }

    private static func open(_ link: PushLink) async {
        guard let app else {
            pending = link
            return
        }
        await app.openPush(link.userInfo)
    }
}

/// The `[AnyHashable: Any]` of a push cannot cross actors; its JSON-like values are copied into a sendable box.
struct PushLink: @unchecked Sendable {
    let userInfo: [AnyHashable: Any]
}

/// Push on the device: the permission and the APNs token (`registerForRemoteNotifications`).
struct SystemPush: PushRegistering {
    static let tokens = TokenWaiter()

    func isAuthorized() async -> Bool {
        let status = await UNUserNotificationCenter.current().notificationSettings().authorizationStatus
        return status == .authorized || status == .provisional || status == .ephemeral
    }

    func deviceToken() async -> Data? {
        await MainActor.run { UIApplication.shared.registerForRemoteNotifications() }
        return await Self.tokens.next(timeout: .seconds(10))
    }
}

/// The answer of `registerForRemoteNotifications`, waited for with a time limit; an answer that comes before anyone
/// waits is kept for the next one.
actor TokenWaiter {
    private var waiting: [CheckedContinuation<Data?, Never>] = []
    private var early: Data??

    func next(timeout: Duration) async -> Data? {
        if let early {
            self.early = nil
            return early
        }
        return await withCheckedContinuation { continuation in
            waiting.append(continuation)
            Task {
                try? await Task.sleep(for: timeout)
                self.answer(nil, timedOut: true)
            }
        }
    }

    nonisolated func resolve(_ token: Data?) {
        Task { await answer(token, timedOut: false) }
    }

    private func answer(_ token: Data?, timedOut: Bool) {
        guard !waiting.isEmpty else {
            if !timedOut {
                early = .some(token)
            }
            return
        }
        let continuations = waiting
        waiting = []
        for continuation in continuations {
            continuation.resume(returning: token)
        }
    }
}

/// The daily reminder of the demo mode as local notifications (05 §6.13 note 3).
struct SystemLocalNotifications: LocalNotificationScheduling {
    private static let prefix = "toefly.reminder."

    func scheduleReminders(at dates: [Date], title: String, body: String, link: String) async {
        await removeReminders()
        let center = UNUserNotificationCenter.current()
        for (index, date) in dates.enumerated() {
            let content = UNMutableNotificationContent()
            content.title = title
            content.body = body
            content.sound = .default
            content.userInfo = ["deepLink": link, "type": NotificationType.dailyReminder.rawValue]
            let parts = Calendar.current.dateComponents([.year, .month, .day, .hour, .minute], from: date)
            let trigger = UNCalendarNotificationTrigger(dateMatching: parts, repeats: false)
            let request = UNNotificationRequest(
                identifier: "\(Self.prefix)\(index)",
                content: content,
                trigger: trigger,
            )
            try? await center.add(request)
        }
    }

    func removeReminders() async {
        let center = UNUserNotificationCenter.current()
        let pending = await center.pendingNotificationRequests().map(\.identifier).filter { $0.hasPrefix(Self.prefix) }
        center.removePendingNotificationRequests(withIdentifiers: pending)
    }
}
