import Foundation

/// notification-service of the in-memory backend (phase 12e): the in-app feed of the learner or the tutor, the channels
/// by type with an `ETag`, and the push devices.
struct FixtureNotifications {
    private var items: [[String: Any]]
    private var types: [[String: Any]]
    private var reminderTime = "19:00"
    private var quiet = ["start": "23:00", "end": "08:00"]
    private var version = 1
    private(set) var devices: [String] = []

    init(tutor: Bool, now: Date) {
        if tutor {
            items = Self.tutorFeed(now: now)
            types = [
                "WEEK_AWAITING_APPROVAL",
                "WEEK_AUTO_PUBLISHED",
                "STUDENT_ENROLLED",
                "STUDENT_LEFT",
                "COMMENT_ADDED",
            ]
            .map(Self.channels)
        } else {
            items = Self.learnerFeed(now: now)
            types = [
                "DAILY_REMINDER", "STREAK_SAVER", "REENGAGEMENT", "WEEK_PUBLISHED", "WEEKLY_REVIEW_READY",
                "EVALUATION_READY", "MOCK_EXAM_RESULT", "COMMENT_ADDED", "WEEK_REBALANCED", "STUDENT_LEFT",
                "TRIAL_ENDING",
            ].map(Self.channels)
        }
    }

    private struct Item {
        var id: String
        var type: String
        var title: String
        var body: String
        var link: String
        var hours: Double
        var read: Bool

        func json(now: Date) -> [String: Any] {
            [
                "notificationId": "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a\(id)", "type": type, "title": title, "body": body,
                "link": link, "createdAt": Timestamp.string(from: now.addingTimeInterval(-hours * 3600)), "read": read,
            ]
        }
    }

    private static func tutorFeed(now: Date) -> [[String: Any]] {
        [
            Item(
                id: "6a01",
                type: "WEEK_AWAITING_APPROVAL",
                title: "Maria Petrova's Week 4 draft is waiting",
                body: "It publishes by itself in 31 hours if you do nothing.",
                link: "/tutor/students/\(FixtureClassroom.mariaId)/weeks/4",
                hours: 1,
                read: false,
            ),
            Item(
                id: "6a02",
                type: "STUDENT_ENROLLED",
                title: "Ivan Sokolov joined",
                body: "Ivan took a seat with your invitation.",
                link: "/tutor/students/\(FixtureClassroom.ivanId)",
                hours: 30,
                read: true,
            ),
        ].map { $0.json(now: now) }
    }

    private static func learnerFeed(now: Date) -> [[String: Any]] {
        let review = "/review/submissions/\(FixtureOpenTasks.seededWritingId)"
        return [
            Item(
                id: "6a11",
                type: "WEEK_PUBLISHED",
                title: "Week 3 is ready",
                body: "Your plan for this week is waiting: 14 tasks.",
                link: "/weeks/3",
                hours: 2,
                read: false,
            ),
            Item(
                id: "6a12",
                type: "EVALUATION_READY",
                title: "Your essay was checked: 3.5/5",
                body: "See the comments and start Attempt 2.",
                link: review,
                hours: 20,
                read: false,
            ),
            Item(
                id: "6a13",
                type: "COMMENT_ADDED",
                title: "Anna commented on your Email",
                body: "Good start. Say why you write in the first line.",
                link: review,
                hours: 50,
                read: true,
            ),
        ].map { $0.json(now: now) }
    }

    private static func channels(_ type: String) -> [String: Any] {
        ["type": type, "channels": ["email": true, "push": true, "inApp": true]]
    }

    var etag: String {
        "\"\(version)\""
    }

    func feed() -> (Int, Any?) {
        let unread = items.filter { $0["read"] as? Bool == false }.count
        return (200, ["items": items, "unreadCount": unread, "page": ["hasMore": false]])
    }

    mutating func markRead(_ id: String) -> (Int, Any?) {
        guard let index = items.firstIndex(where: { $0["notificationId"] as? String == id }) else { return (404, nil) }
        items[index]["read"] = true
        return (204, nil)
    }

    mutating func markAllRead() -> (Int, Any?) {
        for index in items.indices {
            items[index]["read"] = true
        }
        return (204, nil)
    }

    var preferences: [String: Any] {
        [
            "types": types, "reminderTime": reminderTime, "quietHours": quiet, "timezone": "Europe/Minsk",
            "hasPushDevice": !devices.isEmpty,
        ]
    }

    mutating func save(_ body: [String: Any], ifMatch: String?) -> FixtureReply {
        guard ifMatch == etag else { return FixtureReply(status: 412, json: nil, etag: etag) }
        types = body["types"] as? [[String: Any]] ?? types
        reminderTime = body["reminderTime"] as? String ?? reminderTime
        quiet = body["quietHours"] as? [String: String] ?? quiet
        version += 1
        return FixtureReply(status: 200, json: preferences, etag: etag)
    }

    mutating func register(_ body: [String: Any]) -> (Int, Any?) {
        guard let token = body["token"] as? String, token.count >= 16 else { return (400, nil) }
        if !devices.contains(token) {
            devices.append(token)
        }
        return (201, [
            "token": token,
            "platform": "IOS",
            "environment": body["environment"] ?? "SANDBOX",
            "registeredAt": "2026-11-19T07:00:00Z",
        ])
    }

    mutating func remove(_ token: String) -> (Int, Any?) {
        devices.removeAll { $0 == token }
        return (204, nil)
    }
}
