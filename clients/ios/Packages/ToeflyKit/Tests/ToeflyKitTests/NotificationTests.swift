import Foundation
import Testing
@testable import ToeflyCore
@testable import ToeflyFeatures

/// notification-service over a fixture backend and the device stubs.
struct NotificationFixture {
    let backend: FixtureBackend
    let repository: LiveNotificationRepository
    let push: StubPush
    let local: RecordingLocalNotifications

    init(_ scenario: FixtureScenario = .withPlan, push: StubPush = StubPush()) {
        backend = FixtureBackend(scenario: scenario, now: { testNow })
        let clients = APIClients(
            configuration: .local,
            transport: FixtureTransport(backend: backend),
            tokens: StaticTokens(),
        )
        repository = LiveNotificationRepository(client: clients.notification)
        self.push = push
        local = RecordingLocalNotifications()
    }

    var services: NotificationServices {
        services(push: push)
    }

    /// The same backend with another device: a new APNs token, or notifications off in iOS.
    func services(push: StubPush) -> NotificationServices {
        NotificationServices(repository: repository, push: push, local: local)
    }
}

struct StubPush: PushRegistering {
    var authorized = true
    var token: Data?
    /// How long iOS takes to answer `registerForRemoteNotifications`.
    var delay: Duration = .zero

    func isAuthorized() async -> Bool {
        authorized
    }

    func deviceToken() async -> Data? {
        if delay > .zero {
            try? await Task.sleep(for: delay)
        }
        return token
    }
}

actor RecordingLocalNotifications: LocalNotificationScheduling {
    private(set) var dates: [Date] = []
    private(set) var removals = 0

    func scheduleReminders(at dates: [Date], title _: String, body _: String, link _: String) async {
        self.dates = dates
    }

    func removeReminders() async {
        removals += 1
        dates = []
    }
}

@MainActor
@Suite("Notifications: the center, settings and push")
struct NotificationTests {
    @Test("AC-19.08.1 the feed by day with the unread count; opening reads and follows the link")
    func ac19081Feed() async throws {
        let fixture = NotificationFixture()
        let model = NotificationsViewModel(repository: fixture.repository, calendar: testCalendar, now: { testNow })
        await model.load()
        #expect(model.unreadCount == 2)
        #expect(model.days.map(\.title) == ["Today", "Yesterday", "Nov 17"])
        var opened: DeepLink?
        model.onOpen = { opened = $0 }
        var badge = -1
        model.onUnreadChange = { badge = $0 }
        let first = try #require(model.days.first?.items.first)
        #expect(first.type == .weekPublished)
        await model.open(first)
        #expect(opened == .week(weekNo: 3))
        #expect(model.unreadCount == 1 && badge == 1)
        #expect(model.days.first?.items.first?.read == true)
        await model.markAllRead()
        #expect(model.unreadCount == 0 && badge == 0)
        #expect(model.days.allSatisfy { $0.items.allSatisfy(\.read) })
        #expect(!model.isEmpty)
    }

    @Test("AC-19.05.3 links of notifications and pushes: web paths, toefly:// and full URLs")
    func ac19053Links() {
        let id = UUID()
        #expect(DeepLink.parse("/weeks/7") == .week(weekNo: 7))
        #expect(DeepLink.parse("/weeks/7/review") == .weeklyReview(weekNo: 7))
        #expect(DeepLink.parse("/today") == .today)
        #expect(DeepLink.parse("/tasks/\(id)") == .task(id))
        #expect(DeepLink.parse("/review/submissions/\(id)") == .submission(id))
        #expect(DeepLink.parse("/billing") == .billing)
        #expect(DeepLink.parse("toefly://chat") == .chat)
        #expect(DeepLink.parse("toefly://weeks/7") == .week(weekNo: 7))
        #expect(DeepLink.parse("https://app.toefly.app/weeks/2/review") == .weeklyReview(weekNo: 2))
        #expect(DeepLink.parse("/tutor/students") == .students)
        #expect(DeepLink.parse("/tutor/students/\(id)") == .student(id))
        #expect(DeepLink.parse("/tutor/students/\(id)/weeks/4") == .studentWeek(studentId: id, weekNo: 4))
        #expect(DeepLink.parse("/tutor/students/\(id)/submissions/\(id)")
            == .studentSubmission(studentId: id, submissionId: id))
        for broken in ["", "/", "/weeks/x", "/tasks/nope", "/unknown/1", "/tutor/students/x/weeks/1", "/a/b/c/d/e/f"] {
            #expect(DeepLink.parse(broken) == nil, "\(broken)")
        }
        #expect(NotificationType.allCases.allSatisfy { !$0.label.isEmpty && !$0.symbol.isEmpty })
    }

    @Test("AC-19.05.3 the .apns payload of the demo push adapter of 11b (xcrun simctl push) is read")
    func ac19053Payload() throws {
        let file = """
        {"Simulator Target Bundle":"app.toefly.ios","aps":{"alert":{"title":"Week 3 is ready",\
        "body":"Your plan is waiting."},"sound":"default","category":"WEEK_PUBLISHED","thread-id":"WEEK_PUBLISHED"},\
        "deepLink":"/weeks/3","notificationId":"0193a5b0-7c1e-7a10-9d2e-6f4b8c1a6a11","type":"WEEK_PUBLISHED",\
        "deviceTokens":["simulator-0123"]}
        """
        let userInfo = try #require(try JSONSerialization.jsonObject(with: Data(file.utf8)) as? [AnyHashable: Any])
        let payload = PushPayload(userInfo: userInfo)
        #expect(payload.title == "Week 3 is ready")
        #expect(payload.body == "Your plan is waiting.")
        #expect(payload.type == .weekPublished)
        #expect(payload.link == .week(weekNo: 3))
        #expect(payload.notificationId == UUID(uuidString: "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a6a11"))
        #expect(PushPayload(userInfo: [:]).link == nil)
    }

    @Test("AC-19.03.1 AC-19.07.2 local reminders: seven days at the reminder time, after quiet hours, not when done")
    func ac19031LocalReminders() throws {
        var settings = NotificationSettings(
            types: [TypeChannels(type: .dailyReminder, push: true, email: true, inApp: true)],
            reminderTime: "19:00",
            quietStart: "23:00",
            quietEnd: "08:00",
            timezone: "Europe/Minsk",
            hasPushDevice: true,
        )
        let week = LocalReminderPlan.dates(settings: settings, todayDone: false, now: testNow, calendar: testCalendar)
        #expect(week.count == 7)
        #expect(week.allSatisfy { testCalendar.component(.hour, from: $0) == 19 })
        #expect(try testCalendar.isDate(#require(week.first), inSameDayAs: testNow))
        let done = LocalReminderPlan.dates(settings: settings, todayDone: true, now: testNow, calendar: testCalendar)
        #expect(done.count == 6, "today's reminder goes when the tasks of the day are done")
        let evening = testNow.addingTimeInterval(10 * 3600)
        #expect(
            LocalReminderPlan.dates(settings: settings, todayDone: false, now: evening, calendar: testCalendar)
                .count == 6,
            "19:00 has passed",
        )
        settings.reminderTime = "23:30"
        let quiet = LocalReminderPlan.dates(settings: settings, todayDone: false, now: testNow, calendar: testCalendar)
        #expect(quiet.allSatisfy { testCalendar.component(.hour, from: $0) == 8 })
        settings.types[0].push = false
        #expect(LocalReminderPlan.dates(settings: settings, todayDone: false, now: testNow, calendar: testCalendar)
            .isEmpty)
        #expect(LocalReminderPlan.minutes("24:00") == nil && LocalReminderPlan.minutes("7") == nil)
        #expect(!LocalReminderPlan.inQuietHours(600, start: 600, end: 600))
        #expect(LocalReminderPlan.inQuietHours(60, start: 1380, end: 480))
        #expect(LocalReminderPlan.inQuietHours(800, start: 780, end: 900))
    }

    @Test("AC-19.07.1 channels by type save at once with If-Match; times too")
    func ac19071Settings() async throws {
        let fixture = NotificationFixture()
        let permission = RecordingNotifications()
        let model = NotificationSettingsViewModel(
            services: fixture.services,
            permission: permission,
            calendar: testCalendar,
            now: testNow,
        )
        await model.load()
        #expect(model.authorized)
        #expect(model.isOn(.dailyReminder, .push))
        #expect(model.zoneNote?.hasSuffix("Europe/Minsk.") == true)
        await model.set(.dailyReminder, .push, enabled: false)
        #expect(model.message == "Saved")
        #expect(!model.isOn(.dailyReminder, .push))
        model.reminder = try #require(testCalendar.date(bySettingHour: 20, minute: 30, second: 0, of: testNow))
        await model.saveTimes()
        #expect(model.settings?.reminderTime == "20:30")
        await model.saveTimes()
        #expect(NotificationSettingsViewModel.Channel.allCases.map(\.title) == ["Push", "Email", "In app"])
        await model.allow()
        #expect(permission.requests == 1)
    }

    @Test("docs/05 §2.7 notification settings changed elsewhere first are reloaded")
    func settingsConflict() async throws {
        let fixture = NotificationFixture()
        let model = NotificationSettingsViewModel(services: fixture.services, permission: NoNotificationPermission())
        await model.load()
        let other = try await fixture.repository.settings()
        _ = try await fixture.repository.save(other.value, etag: other.etag)
        await model.set(.commentAdded, .email, enabled: false)
        #expect(model.message == "These settings changed on another device. Check them and save again.")
        #expect(model.isOn(.commentAdded, .email))
    }

    @Test("05 §6.13 note 3 the APNs token is registered; without one the simulator's demo token, kept for the install")
    func pushTokens() async {
        let apns = NotificationFixture(push: StubPush(token: Data([0xAB, 0x01, 0xFF] + Array(
            repeating: 0x00,
            count: 29,
        ))))
        let values = InMemoryValueStore()
        let sync = PushTokenSync(services: apns.services, values: values)
        await sync.register()
        let hex = "ab01ff" + String(repeating: "00", count: 29)
        #expect(sync.token == hex && !sync.isDemo, "a 32-byte APNs token in hex")
        #expect(await apns.backend.pushDevices == [hex])
        await sync.refreshReminders(todayDone: false, now: testNow, calendar: testCalendar)
        #expect(await apns.local.dates.isEmpty, "with APNs the server sends the reminder")
        await sync.unregister()
        #expect(await apns.backend.pushDevices.isEmpty)
        #expect(values.string(PushToken.key) == nil)

        let simulator = NotificationFixture()
        let demo = PushTokenSync(services: simulator.services, values: values)
        await demo.register()
        let token = demo.token
        #expect(token?.hasPrefix("simulator-") == true && token?.count == 42)
        #expect(demo.isDemo)
        await demo.refreshReminders(todayDone: false, now: testNow, calendar: testCalendar)
        #expect(await simulator.local.dates.count == 7)
        let again = PushTokenSync(services: simulator.services, values: values)
        await again.register()
        #expect(again.token == token, "the demo token stays the same for the install")

        let refused = NotificationFixture(push: StubPush(authorized: false))
        let nothing = PushTokenSync(services: refused.services, values: InMemoryValueStore())
        await nothing.register()
        #expect(nothing.token == nil)
        #expect(await refused.backend.pushDevices.isEmpty)
    }

    @Test("05 §6.13 note 3 a new token replaces the old one; with notifications off in iOS the device goes")
    func tokenChanges() async {
        let fixture = NotificationFixture()
        let values = InMemoryValueStore()
        await PushTokenSync(services: fixture.services, values: values).register()
        #expect(await fixture.backend.pushDevices.first?.hasPrefix("simulator-") == true)
        let apns = Data(repeating: 0xCD, count: 32)
        let device = fixture.services(push: StubPush(token: apns))
        await PushTokenSync(services: device, values: values).register()
        #expect(await fixture.backend.pushDevices == [PushToken.hex(apns)], "the demo token is gone")
        let off = fixture.services(push: StubPush(authorized: false))
        await PushTokenSync(services: off, values: values).register()
        #expect(await fixture.backend.pushDevices.isEmpty)
        #expect(values.string(PushToken.key) == nil)
    }
}

@MainActor
@Suite("Links of notifications and pushes in the app")
struct NotificationAppTests {
    private func app(
        _ scenario: FixtureScenario,
        session: FakeSession = FakeSession(restoreResult: true),
        push: StubPush = StubPush(),
    ) -> (AppModel, NotificationFixture) {
        let fixture = NotificationFixture(scenario, push: push)
        let clients = APIClients(
            configuration: .local,
            transport: FixtureTransport(backend: fixture.backend),
            tokens: StaticTokens(),
        )
        let learning = LearningFixture(scenario, now: { testNow })
        let app = AppModel(
            configuration: .local,
            session: session,
            profiles: LiveProfileRepository(client: clients.profile, timeZone: { minsk }),
            planning: LivePlanningRepository(client: clients.planning, timeZone: { minsk }),
            practice: LivePracticeRepository(client: clients.practice, timeZone: { minsk }),
            learning: learning.services(),
            tutor: TutorServices(
                classroom: LiveClassroomRepository(client: clients.classroom),
                planning: LivePlanningRepository(client: clients.planning, timeZone: { minsk }),
                submissions: LiveAssessmentRepository(client: clients.assessment),
            ),
            notificationServices: fixture.services,
            now: { testNow },
        )
        return (app, fixture)
    }

    @Test("AC-19.05.3 a learner's links open the week, the review, the task, the work, billing and the chat")
    func ac19053Student() async throws {
        let (app, _) = app(.withPlan)
        await app.start()
        await app.open(.week(weekNo: 3))
        #expect(app.selectedTab == .weeks && app.weeksPath == [.week(weekThree)])
        await app.open(.weeklyReview(weekNo: 3))
        #expect(app.weeksPath == [.week(weekThree), .weeklyReview(weekId: weekThree, weekNo: 3)])
        let today = try await app.planning.today()
        let task = try #require(today.today.first)
        await app.open(.task(task.id))
        #expect(app.selectedTab == .today && app.todayPath == [app.route(for: task)])
        let submission = UUID()
        await app.open(.submission(submission))
        #expect(app.selectedTab == .home && app.homePath == [.submission(submission)])
        await app.open(.billing)
        #expect(app.isProfilePresented)
        await app.open(.chat)
        #expect(!app.isProfilePresented && !app.isTutorPresented, "the chat waits until the profile is gone")
        app.sheetDismissed()
        #expect(app.isTutorPresented)
        app.isTutorPresented = false
        app.sheetDismissed()
        await app.open(.week(weekNo: 42))
        #expect(app.selectedTab == .today && app.todayPath.isEmpty, "an unknown week opens Today")
        await app.open(.task(UUID()))
        #expect(app.selectedTab == .today)
        await app.open(.students)
        #expect(app.selectedTab == .today)
        let writing = try #require(UUID(uuidString: FixtureOpenTasks.seededWritingId))
        let review = try #require(app.submissionReviewModel(writing))
        await review.load()
        #expect(!review.comments.canStart, "no tutor: the threads are only read")
        #expect(review.comments.threads.count == 1)
        #expect(app.settingsPages.contains(.notifications))
    }

    @Test("AC-19.05.3 a tutor's links open the student, the week and the work")
    func ac19053Tutor() async {
        let (app, _) = app(.tutor)
        await app.start()
        await app.tutorDashboard?.load()
        await app.open(.studentWeek(studentId: mariaId, weekNo: 4))
        #expect(app.tutorPath == [
            .student(mariaId),
            .week(weekId: draftWeekId, studentId: mariaId, studentName: "Maria Petrova"),
        ])
        await app.open(.studentWeek(studentId: mariaId, weekNo: 40))
        #expect(app.tutorPath == [.student(mariaId)])
        let submission = UUID()
        await app.open(.studentSubmission(studentId: mariaId, submissionId: submission))
        #expect(app.tutorPath == [.student(mariaId), .submission(submissionId: submission, studentId: mariaId)])
        await app.open(.student(ivanId))
        #expect(app.tutorPath == [.student(ivanId)])
        await app.open(.billing)
        #expect(app.isProfilePresented)
        await app.open(.today)
        #expect(app.tutorPath.isEmpty)
    }

    @Test("AC-19.05.3 a push reads its notification and opens its screen; a link before sign-in waits")
    func ac19053Push() async throws {
        let (app, fixture) = app(.withPlan)
        await app.open(.week(weekNo: 3))
        #expect(app.weeksPath.isEmpty)
        await app.start()
        #expect(await eventually { app.weeksPath == [.week(weekThree)] }, "the early link opens after sign-in")
        #expect(await eventually { app.unreadCount == 2 })
        #expect(await fixture.backend.pushDevices.count == 1, "the demo token is registered")
        await app.openPush([
            "aps": ["alert": ["title": "Your essay was checked"]],
            "deepLink": "/review/submissions/\(FixtureOpenTasks.seededWritingId)",
            "notificationId": "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a6a12",
        ])
        #expect(app.selectedTab == .home)
        #expect(app.unreadCount == 1)
        await app.becameActive()
        #expect(app.unreadCount == 1)
        let center = try #require(app.notificationCenterModel())
        await center.load()
        let item = try #require(center.days.first?.items.first)
        app.isNotificationsPresented = true
        await center.open(item)
        #expect(await eventually { !app.isNotificationsPresented && app.weeksPath == [.week(weekThree)] })
        #expect(app.notificationSettingsModel() != nil)
        await app.signOut()
        #expect(await fixture.backend.pushDevices.isEmpty, "the token goes at sign-out (docs/10 §4.3)")
        #expect(app.unreadCount == 0)
    }

    @Test("AC-19.05.3 the link of a launch push opens before the APNs token comes")
    func linkBeforeToken() async {
        let (app, fixture) = app(.withPlan, push: StubPush(delay: .seconds(3)))
        await app.open(.week(weekNo: 3))
        await app.start()
        #expect(await eventually { app.weeksPath == [.week(weekThree)] })
        #expect(await fixture.backend.pushDevices.isEmpty, "the token is still on its way")
    }

    @Test("Without the notification services there is no bell, no center and no page")
    func withoutServices() async {
        let fixture = fixtureRepositories(.withPlan)
        let app = AppModel(
            configuration: .local,
            session: FakeSession(restoreResult: true),
            profiles: fixture.profiles,
            planning: fixture.planning,
            practice: fixture.practice,
        )
        await app.start()
        #expect(app.notificationCenterModel() == nil && app.notificationSettingsModel() == nil)
        #expect(!app.settingsPages.contains(.notifications))
        await app.refreshUnread()
        await app.becameActive()
        #expect(app.unreadCount == 0)
    }
}

@MainActor
@Suite("A link brings its screen to the front")
struct LinkSheetsTests {
    @Test("AC-19.05.3 opening a link closes the profile, the chat and the center")
    func sheetsClose() async {
        let fixture = fixtureRepositories(.withPlan)
        let app = AppModel(
            configuration: .local,
            session: FakeSession(restoreResult: true),
            profiles: fixture.profiles,
            planning: fixture.planning,
            practice: fixture.practice,
        )
        await app.start()
        app.isProfilePresented = true
        app.isTutorPresented = true
        app.isNotificationsPresented = true
        await app.open(.today)
        #expect(!app.isProfilePresented && !app.isTutorPresented && !app.isNotificationsPresented)
        #expect(app.selectedTab == .today)
    }

    @Test("AC-19.05.3 a chat or billing notification in the center opens its sheet once the center is gone")
    func sheetAfterCenter() async {
        let fixture = fixtureRepositories(.withPlan)
        let app = AppModel(
            configuration: .local,
            session: FakeSession(restoreResult: true),
            profiles: fixture.profiles,
            planning: fixture.planning,
            practice: fixture.practice,
        )
        await app.start()
        app.isNotificationsPresented = true
        await app.open(.billing)
        #expect(!app.isNotificationsPresented)
        #expect(!app.isProfilePresented, "no second sheet while the center is dismissing")
        app.sheetDismissed()
        #expect(app.isProfilePresented)
        app.isProfilePresented = false
        app.sheetDismissed()
        #expect(!app.isProfilePresented, "the sheet opens once")
        await app.open(.chat)
        #expect(app.isTutorPresented, "with no sheet on screen the chat opens at once")
    }
}

@MainActor
@Suite("The push token at sign-out")
struct PushSignOutTests {
    @Test("docs/10 §4.3 Sign out of all devices removes the push token while the access token still works")
    func signOutEverywhere() async throws {
        let fixture = NotificationFixture(.withPlan)
        let clients = APIClients(
            configuration: .local,
            transport: FixtureTransport(backend: fixture.backend),
            tokens: StaticTokens(),
        )
        let profiles = LiveProfileRepository(client: clients.profile, timeZone: { minsk })
        let app = AppModel(
            configuration: .local,
            session: FakeSession(restoreResult: true),
            profiles: profiles,
            planning: LivePlanningRepository(client: clients.planning, timeZone: { minsk }),
            practice: LivePracticeRepository(client: clients.practice, timeZone: { minsk }),
            account: profiles,
            notificationServices: fixture.services,
            now: { testNow },
        )
        await app.start()
        #expect(await eventually { app.unreadCount == 2 }, "the token is registered before the bell is read")
        #expect(await fixture.backend.pushDevices.count == 1)
        let model = try #require(app.accountSettingsModel())
        await model.signOutEverywhere()
        #expect(await eventually { app.phase == .signedOut })
        #expect(await fixture.backend.pushDevices.isEmpty, "no pushes of this account reach the signed-out device")
    }
}

@Suite("The APNs token answer")
struct TokenWaiterTests {
    @Test("A wait gets the token, its own time limit, or the answer that came before it")
    func answers() async {
        let waiter = TokenWaiter()
        #expect(await waiter.next(timeout: .milliseconds(50)) == nil, "no answer within the limit")
        waiter.resolve(Data([7]))
        try? await Task.sleep(for: .milliseconds(50))
        #expect(await waiter.next(timeout: .seconds(5)) == Data([7]), "an early answer is kept")
    }

    @Test("The time limit of an earlier wait does not answer a later wait with no token")
    func staleLimit() async {
        let waiter = TokenWaiter()
        async let first = waiter.next(timeout: .milliseconds(300))
        try? await Task.sleep(for: .milliseconds(50))
        waiter.resolve(Data([1]))
        #expect(await first == Data([1]))
        try? await Task.sleep(for: .milliseconds(150))
        async let second = waiter.next(timeout: .seconds(5))
        // The first wait's limit passes here; the second wait must keep waiting for its token.
        try? await Task.sleep(for: .milliseconds(300))
        waiter.resolve(Data([2]))
        #expect(await second == Data([2]), "a real device would register the demo token instead")
    }
}
