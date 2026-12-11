import Foundation

/// Canonical `NotificationType` (03 §6.14, 02 AC-19.05.1) with the names of the web.
public enum NotificationType: String, Sendable, Equatable, CaseIterable {
    case dailyReminder = "DAILY_REMINDER", streakSaver = "STREAK_SAVER", reengagement = "REENGAGEMENT"
    case weekPublished = "WEEK_PUBLISHED", weeklyReviewReady = "WEEKLY_REVIEW_READY"
    case evaluationReady = "EVALUATION_READY", mockExamResult = "MOCK_EXAM_RESULT", commentAdded = "COMMENT_ADDED"
    case weekAwaitingApproval = "WEEK_AWAITING_APPROVAL", weekAutoPublished = "WEEK_AUTO_PUBLISHED"
    case weekRebalanced = "WEEK_REBALANCED", studentEnrolled = "STUDENT_ENROLLED", studentLeft = "STUDENT_LEFT"
    case paymentFailed = "PAYMENT_FAILED", trialEnding = "TRIAL_ENDING", paymentReceipt = "PAYMENT_RECEIPT"
    case dataExportReady = "DATA_EXPORT_READY", tutorWeekUpdated = "TUTOR_WEEK_UPDATED"

    public var label: String {
        switch self {
        case .dailyReminder: "Daily reminder"
        case .streakSaver: "Streak at risk"
        case .reengagement: "Messages from Toefly Tutor"
        case .weekPublished: "A new week is ready"
        case .weeklyReviewReady: "Weekly review is ready"
        case .evaluationReady: "Writing and Speaking checked"
        case .mockExamResult: "Mock exam results"
        case .commentAdded: "Comments"
        case .weekAwaitingApproval: "Week drafts to approve"
        case .weekAutoPublished: "Weeks published automatically"
        case .weekRebalanced: "Week rebuilt after falling behind"
        case .studentEnrolled: "A student joined"
        case .studentLeft: "Tutoring ended"
        case .paymentFailed: "Payment failed"
        case .trialEnding: "Pro trial ending"
        case .paymentReceipt: "Receipts"
        case .dataExportReady: "Data export ready"
        case .tutorWeekUpdated: "Tutor changes to your week"
        }
    }

    /// The icon of the type in the feed (docs/07-ux-ui.md §5.18).
    public var symbol: String {
        switch self {
        case .dailyReminder, .streakSaver: "alarm"
        case .reengagement: "sparkles"
        case .weekPublished, .weekRebalanced, .tutorWeekUpdated, .weekAutoPublished: "calendar"
        case .weeklyReviewReady: "doc.text.magnifyingglass"
        case .evaluationReady: "checkmark.seal"
        case .mockExamResult: "rosette"
        case .commentAdded: "bubble.left.and.bubble.right"
        case .weekAwaitingApproval: "timer"
        case .studentEnrolled, .studentLeft: "person.2"
        case .paymentFailed, .trialEnding, .paymentReceipt: "creditcard"
        case .dataExportReady: "shippingbox"
        }
    }
}

/// An `IN_APP` notification of the feed (docs/05-api-contracts.md §6.13).
public struct AppNotification: Sendable, Equatable, Identifiable {
    public var id: UUID
    public var type: NotificationType?
    public var title: String
    public var body: String
    /// A path of the web app (`/weeks/3`), read by `DeepLink`.
    public var link: String?
    public var createdAt: Date
    public var read: Bool

    public init(
        id: UUID,
        type: NotificationType?,
        title: String,
        body: String,
        link: String?,
        createdAt: Date,
        read: Bool,
    ) {
        self.id = id
        self.type = type
        self.title = title
        self.body = body
        self.link = link
        self.createdAt = createdAt
        self.read = read
    }
}

public struct NotificationFeed: Sendable, Equatable {
    public var items: [AppNotification]
    public var unreadCount: Int

    public init(items: [AppNotification], unreadCount: Int) {
        self.items = items
        self.unreadCount = unreadCount
    }
}

/// The channels of one type (US-19.07).
public struct TypeChannels: Sendable, Equatable, Identifiable {
    public var id: NotificationType {
        type
    }

    public var type: NotificationType
    public var push: Bool
    public var email: Bool
    public var inApp: Bool

    public init(type: NotificationType, push: Bool, email: Bool, inApp: Bool) {
        self.type = type
        self.push = push
        self.email = email
        self.inApp = inApp
    }
}

/// `GET /notification-preferences`: channels by type, the reminder time and quiet hours in the user's zone.
public struct NotificationSettings: Sendable, Equatable {
    public var types: [TypeChannels]
    /// "19:00"
    public var reminderTime: String
    public var quietStart: String
    public var quietEnd: String
    public var timezone: String
    public var hasPushDevice: Bool

    public init(
        types: [TypeChannels],
        reminderTime: String,
        quietStart: String,
        quietEnd: String,
        timezone: String,
        hasPushDevice: Bool,
    ) {
        self.types = types
        self.reminderTime = reminderTime
        self.quietStart = quietStart
        self.quietEnd = quietEnd
        self.timezone = timezone
        self.hasPushDevice = hasPushDevice
    }

    public func channels(of type: NotificationType) -> TypeChannels? {
        types.first { $0.type == type }
    }
}

/// Where a notification or a push leads (docs/07-ux-ui.md §4.3): the path of the web app in `link` and `deepLink`, or a
/// `toefly://` URL.
public enum DeepLink: Sendable, Equatable {
    case today
    case week(weekNo: Int)
    case weeklyReview(weekNo: Int)
    case task(UUID)
    case submission(UUID)
    case billing
    case chat
    case students
    case student(UUID)
    case studentWeek(studentId: UUID, weekNo: Int)
    case studentSubmission(studentId: UUID, submissionId: UUID)

    /// `/weeks/7`, `/weeks/7/review`, `/today`, `/tasks/{id}`, `/review/submissions/{id}`, `/billing`, `/chat`,
    /// `/tutor/students[/{id}[/weeks/{n} | /submissions/{id}]]`, and the same after `toefly://` or a web origin.
    public static func parse(_ link: String) -> DeepLink? {
        var path = link
        if let url = URL(string: link), let scheme = url.scheme {
            path = scheme == "toefly" ? "/" + (url.host() ?? "") + url.path() : url.path()
        }
        let parts = path.split(separator: "/").map(String.init)
        switch parts.count {
        case 1: return single(parts[0])
        case 2, 3: return nested(parts)
        case 4, 5: return tutor(parts)
        default: return nil
        }
    }

    private static func single(_ part: String) -> DeepLink? {
        switch part {
        case "today": .today
        case "billing": .billing
        case "chat": .chat
        default: nil
        }
    }

    private static func nested(_ parts: [String]) -> DeepLink? {
        switch (parts[0], parts.count) {
        case ("weeks", 2): Int(parts[1]).map { .week(weekNo: $0) }
        case ("weeks", 3) where parts[2] == "review": Int(parts[1]).map { .weeklyReview(weekNo: $0) }
        case ("tasks", 2): UUID(uuidString: parts[1]).map(DeepLink.task)
        case ("review", 3) where parts[1] == "submissions": UUID(uuidString: parts[2]).map(DeepLink.submission)
        case ("tutor", 2) where parts[1] == "students": .students
        case ("tutor", 3) where parts[1] == "students": UUID(uuidString: parts[2]).map(DeepLink.student)
        default: nil
        }
    }

    private static func tutor(_ parts: [String]) -> DeepLink? {
        guard parts[0] == "tutor", parts[1] == "students", let studentId = UUID(uuidString: parts[2]) else {
            return nil
        }
        if parts.count == 5, parts[3] == "weeks", let weekNo = Int(parts[4]) {
            return .studentWeek(studentId: studentId, weekNo: weekNo)
        }
        if parts.count == 5, parts[3] == "submissions", let submissionId = UUID(uuidString: parts[4]) {
            return .studentSubmission(studentId: studentId, submissionId: submissionId)
        }
        return parts.count == 4 ? .student(studentId) : nil
    }
}

/// The `.apns` payload of notification-service (demo adapter of phase 11b, the format of `xcrun simctl push`):
/// `aps.alert`, `deepLink`, `type` and `notificationId`.
public struct PushPayload: Sendable, Equatable {
    public var title: String?
    public var body: String?
    public var deepLink: String?
    public var type: NotificationType?
    public var notificationId: UUID?

    public init(userInfo: [AnyHashable: Any]) {
        let alert = (userInfo["aps"] as? [String: Any])?["alert"] as? [String: Any]
        title = alert?["title"] as? String
        body = alert?["body"] as? String
        deepLink = userInfo["deepLink"] as? String
        type = (userInfo["type"] as? String).flatMap(NotificationType.init(rawValue:))
        notificationId = (userInfo["notificationId"] as? String).flatMap(UUID.init(uuidString:))
    }

    public var link: DeepLink? {
        deepLink.flatMap(DeepLink.parse)
    }
}

/// The daily reminder as a local notification in the demo mode of push (no APNs key, 05 §6.13 note 3): the next seven
/// days at the reminder time, moved to the end of quiet hours like notification-service does (AC-19.07.2), today left
/// out once its tasks are done (AC-19.03.1) or the time has passed.
public enum LocalReminderPlan {
    public static func dates(
        settings: NotificationSettings,
        todayDone: Bool,
        now: Date,
        calendar: Calendar,
        days: Int = 7,
    ) -> [Date] {
        guard settings.channels(of: .dailyReminder)?.push != false,
              let time = minutes(settings.reminderTime) else { return [] }
        let start = minutes(settings.quietStart)
        let end = minutes(settings.quietEnd)
        var fire = time
        if let start, let end, inQuietHours(time, start: start, end: end) {
            fire = end
        }
        let today = calendar.startOfDay(for: now)
        return (0 ..< days).compactMap { offset in
            guard let day = calendar.date(byAdding: .day, value: offset, to: today),
                  let date = calendar.date(bySettingHour: fire / 60, minute: fire % 60, second: 0, of: day),
                  date > now else { return nil }
            return offset == 0 && todayDone ? nil : date
        }
    }

    static func minutes(_ text: String) -> Int? {
        let parts = text.split(separator: ":").compactMap { Int($0) }
        guard parts.count == 2, (0 ..< 24).contains(parts[0]), (0 ..< 60).contains(parts[1]) else { return nil }
        return parts[0] * 60 + parts[1]
    }

    /// Quiet hours may pass midnight (23:00–08:00).
    static func inQuietHours(_ time: Int, start: Int, end: Int) -> Bool {
        if start == end {
            return false
        }
        return start < end ? (start ..< end).contains(time) : (time >= start || time < end)
    }
}

/// The push token of this installation: an APNs token, or the demo token of a build without `aps-environment` (05 §6.13
/// note 3).
public enum PushToken {
    public static let key = "push.token"
    public static let demoKey = "push.demo-token"

    /// "simulator-" and 32 hex digits, the same for the installation.
    public static func demo(_ values: any ValueStore) -> String {
        if let token = values.string(demoKey) {
            return token
        }
        let token = "simulator-" + UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased()
        values.set(token, for: demoKey)
        return token
    }

    public static func hex(_ data: Data) -> String {
        data.map { String(format: "%02x", $0) }.joined()
    }
}
