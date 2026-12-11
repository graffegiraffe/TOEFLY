import Foundation
import Testing
@testable import ToeflyCore
@testable import ToeflyFeatures

/// profile-service and billing-service over one fixture backend.
struct AccountFixture {
    let backend: FixtureBackend
    let account: LiveProfileRepository
    let billing: LiveBillingRepository

    init(_ scenario: FixtureScenario = .withPlan) {
        backend = FixtureBackend(scenario: scenario, now: { testNow })
        let clients = APIClients(
            configuration: .local,
            transport: FixtureTransport(backend: backend),
            tokens: StaticTokens(),
        )
        account = LiveProfileRepository(client: clients.profile, timeZone: { minsk })
        billing = LiveBillingRepository(client: clients.billing)
    }
}

@MainActor
@Suite("Settings: pages, profile, goal and schedule, appearance")
struct SettingsTests {
    private let learner = UserProfile(
        id: UUID(),
        email: "a@b.c",
        displayName: "Maria",
        roles: [.student],
        onboardingStatus: .completed,
    )

    @Test("docs/07 §5.19 learners see the goal and My tutor, tutors do not")
    func pages() {
        #expect(SettingsPage.pages(for: learner, notifications: false)
            == [.profile, .goal, .myTutor, .appearance, .privacy, .account])
        var tutor = learner
        tutor.roles = [.student, .tutor]
        #expect(SettingsPage.pages(for: tutor, notifications: true)
            == [.profile, .notifications, .appearance, .privacy, .account])
        #expect(SettingsPage.allCases.allSatisfy { !$0.title.isEmpty && !$0.symbol.isEmpty })
    }

    @Test("AC-01.08.1 the name changes with If-Match; the email is only read")
    func ac01081Rename() async {
        let fixture = AccountFixture()
        let model = ProfileSettingsViewModel(account: fixture.account)
        await model.load()
        #expect(model.name == "Maria Petrova")
        #expect(model.email == "maria.petrova@example.com")
        #expect(!model.canSave)
        model.name = "Maria P."
        var renamed: UserProfile?
        model.onRenamed = { renamed = $0 }
        await model.save()
        #expect(model.message == "Saved")
        #expect(renamed?.displayName == "Maria P.")
        #expect(!model.canSave)
        model.name = String(repeating: "a", count: 101)
        #expect(!model.canSave)
    }

    @Test("docs/05 §2.7 a change from another device first gives 412: the page reloads and says so")
    func preconditionFailed() async throws {
        let fixture = AccountFixture()
        let model = ProfileSettingsViewModel(account: fixture.account)
        await model.load()
        let other = try await fixture.account.editableProfile()
        _ = try await fixture.account.rename("Masha", etag: other.etag)
        model.name = "Maria P."
        await model.save()
        #expect(model.message == "These settings changed on another device. Check them and save again.")
        #expect(model.name == "Masha")
    }

    @Test("AC-02.05.1 the goal and the schedule are saved; a new daily time applies from next week")
    func ac02051Goal() async throws {
        let fixture = AccountFixture()
        let model = GoalSettingsViewModel(account: fixture.account, calendar: testCalendar, now: testNow)
        await model.load()
        #expect(model.target == 5.0)
        #expect(model.minutesPerDay == 45)
        #expect(model.studyTimeText == "19:00")
        #expect(model.timezone == "Europe/Minsk")
        #expect(!model.appliesNextWeek)
        model.minutesPerDay = 60
        model.language = .ru
        model.studyTime = try #require(testCalendar.date(bySettingHour: 7, minute: 30, second: 0, of: testNow))
        #expect(model.appliesNextWeek)
        model.examBooked = true
        await model.save()
        #expect(model.message == "Saved")
        let again = GoalSettingsViewModel(account: fixture.account, calendar: testCalendar, now: testNow)
        await again.load()
        #expect(again.minutesPerDay == 60)
        #expect(again.language == .ru)
        #expect(again.studyTimeText == "07:30")
        #expect(again.examBooked)
        #expect(testCalendar.isDate(again.examDate, inSameDayAs: model.examDate))
        #expect(GoalSettingsViewModel.targets.first == 1.0 && GoalSettingsViewModel.targets.last == 6.0)
    }

    @Test("AC-02.05.1 a goal saved elsewhere first is reloaded, not overwritten")
    func goalConflict() async throws {
        let fixture = AccountFixture()
        let model = GoalSettingsViewModel(account: fixture.account, calendar: testCalendar, now: testNow)
        await model.load()
        let other = try #require(try await fixture.account.editableGoal())
        _ = try await fixture.account.saveGoal(
            StudyGoalUpdate(overallTarget: 5.5, examBooked: false, examDate: nil, minutesPerDay: 90),
            etag: other.etag,
        )
        model.minutesPerDay = 30
        await model.save()
        #expect(model.message == "These settings changed on another device. Check them and save again.")
        #expect(model.minutesPerDay == 90)
        #expect(model.target == 5.5)
    }

    @Test("docs/07 §5.19 Appearance: System, Light or Dark, kept on the device")
    func appearance() {
        let values = InMemoryValueStore()
        let model = AppearanceSettingsViewModel(values: values)
        #expect(model.choice == .system)
        var applied: AppearanceChoice?
        model.onChange = { applied = $0 }
        model.choice = .dark
        #expect(values.string(AppearanceSettingsViewModel.key) == "dark")
        #expect(applied == .dark)
        #expect(AppearanceSettingsViewModel(values: values).choice == .dark)
        model.choice = .system
        #expect(values.string(AppearanceSettingsViewModel.key) == nil)
        #expect(AppearanceChoice.allCases.map(\.title) == ["System", "Light", "Dark"])
    }
}

@MainActor
@Suite("Privacy: consents, export and deletion")
struct PrivacyTests {
    private func model(
        _ fixture: AccountFixture,
        session: FakeSession = FakeSession(),
        values: InMemoryValueStore = InMemoryValueStore(),
    ) -> PrivacySettingsViewModel {
        PrivacySettingsViewModel(account: fixture.account, session: session, billing: fixture.billing, values: values)
    }

    @Test("AC-31.01.2 AC-31.01.3 a consent switch saves at once and shows its date")
    func ac31012Consents() async {
        let fixture = AccountFixture()
        let model = model(fixture)
        await model.load()
        #expect(PrivacySettingsViewModel.toggles.allSatisfy { !model.isGranted($0) })
        await model.set(.aiProcessing, granted: true)
        #expect(model.isGranted(.aiProcessing))
        #expect(model.detail(.aiProcessing) == "Given on Nov 1")
        #expect(model.message == "Saved")
        await model.set(.aiProcessing, granted: false)
        #expect(model.detail(.aiProcessing) == nil)
        #expect(model.title(.marketingEmails) == "Product emails and tips")
        #expect(model.aiDisclosure.contains("GroqCloud") && model.aiDisclosure.contains("Azure AI Speech"))
    }

    @Test("AC-31.03.1 AC-31.03.3 an export is requested once a day and its status comes back")
    func ac31031Export() async {
        let fixture = AccountFixture()
        let values = InMemoryValueStore()
        let model = model(fixture, values: values)
        await model.load()
        #expect(model.exportText == nil)
        await model.requestExport()
        guard case .requested = model.exportState else {
            Issue.record("not requested")
            return
        }
        #expect(model.exportText?.hasPrefix("Preparing your export") == true)
        await model.requestExport()
        #expect(model.exportState == .tooSoon)
        let later = self.model(fixture, values: values)
        await later.load()
        guard case .requested = later.exportState else {
            Issue.record("the export was forgotten")
            return
        }
    }

    @Test("AC-31.04.1 deletion needs the word DELETE and a fresh sign-in, then signs out")
    func ac31041Delete() async {
        let fixture = AccountFixture()
        let session = FakeSession()
        let model = model(fixture, session: session)
        await model.load()
        #expect(!model.hasAppStoreSubscription)
        #expect(!model.canDelete)
        model.confirmation = "delete"
        #expect(!model.canDelete)
        model.confirmation = "DELETE"
        var deleted = false
        model.onDeleted = { deleted = true }
        await model.delete()
        #expect(model.deletion == .needsSignIn)
        #expect(!deleted)
        await model.signInAgain()
        #expect(await session.reauthentications == 1)
        #expect(deleted)
        #expect(model.deletion == .idle)
        deleted = false
        await model.delete()
        #expect(deleted, "a deletion already requested signs out too")
        #expect(model.deletionNote.contains("30 days"))
    }

    @Test("AC-31.04.1 a cancelled or failed sign-in keeps the account")
    func ac31041SignInFails() async {
        let fixture = AccountFixture()
        let cancelled = model(fixture, session: FakeSession(signInResult: .cancelled))
        cancelled.confirmation = "DELETE"
        await cancelled.delete()
        await cancelled.signInAgain()
        #expect(cancelled.deletion == .needsSignIn)
        let failing = model(AccountFixture(), session: FakeSession(signInResult: .network))
        failing.confirmation = "DELETE"
        await failing.delete()
        await failing.signInAgain()
        #expect(failing.deletion == .failed("We couldn't sign you in. Try again."))
    }

    @Test("AC-31.04.4 with an App Store subscription the deletion warns to cancel it there")
    func ac31044AppStore() async throws {
        let fixture = AccountFixture()
        _ = try await fixture.billing.submitAppStoreTransaction(StubAppStore.transaction(
            id: "1",
            productId: FixtureBilling.proProductId,
            appAccountToken: mariaUser,
        ))
        let model = model(fixture)
        await model.load()
        #expect(model.hasAppStoreSubscription)
    }
}

@MainActor
@Suite("Account: sessions and re-authentication")
struct AccountTests {
    private func app(_ fixture: AccountFixture, session: FakeSession) -> AppModel {
        let repositories = fixtureRepositories(.withPlan)
        return AppModel(
            configuration: .local,
            session: session,
            profiles: fixture.account,
            planning: repositories.planning,
            practice: repositories.practice,
            account: fixture.account,
            now: { testNow },
        )
    }

    @Test("AC-01.05.4 Sign out of all devices ends this session too, with a line on the welcome screen")
    func ac01054SignOutEverywhere() async throws {
        let fixture = AccountFixture()
        let session = FakeSession(restoreResult: true)
        let app = app(fixture, session: session)
        await app.start()
        let model = try #require(app.accountSettingsModel())
        #expect(model.consoleURL.absoluteString == "http://localhost:8180/realms/toefly/account")
        await model.signOutEverywhere()
        try await Task.sleep(for: .milliseconds(50))
        #expect(app.phase == .signedOut)
        #expect(app.notice == "You signed out of all devices.")
        #expect(await session.signOutCount == 1)
        #expect(await fixture.backend.account.signedOutEverywhere)
    }

    @Test("AC-31.04.1 after the deletion the app is signed out and says what happens next")
    func ac31041AppSignsOut() async throws {
        let fixture = AccountFixture()
        let app = app(fixture, session: FakeSession(restoreResult: true))
        await app.start()
        #expect(app.settingsPages.contains(.goal))
        let privacy = try #require(app.privacySettingsModel())
        privacy.confirmation = "DELETE"
        await privacy.delete()
        await privacy.signInAgain()
        try await Task.sleep(for: .milliseconds(50))
        #expect(app.phase == .signedOut)
        #expect(app.notice?.hasPrefix("Your account is being deleted.") == true)
    }

    @Test("AC-01.08.1 a new name reaches the greeting; the theme follows Appearance")
    func renameAndTheme() async throws {
        let fixture = AccountFixture()
        let app = app(fixture, session: FakeSession(restoreResult: true))
        await app.start()
        let profile = try #require(app.profileSettingsModel())
        await profile.load()
        profile.name = "Maria P."
        await profile.save()
        #expect(app.profile?.displayName == "Maria P.")
        app.appearanceSettingsModel().choice = .light
        #expect(app.appearance == .light)
        #expect(app.goalSettingsModel() != nil)
        let bare = AppModel(
            configuration: .local,
            session: FakeSession(),
            profiles: fixture.account,
            planning: fixtureRepositories(.withPlan).planning,
            practice: fixtureRepositories(.withPlan).practice,
        )
        #expect(bare.profileSettingsModel() == nil && bare.privacySettingsModel() == nil)
        #expect(bare.accountSettingsModel() == nil && bare.goalSettingsModel() == nil && bare.myTutorModel() == nil)
    }

    @Test("AC-31.04.1 re-authentication asks Keycloak for a new sign-in and keeps the new tokens")
    func ac31041Reauthenticate() async throws {
        let oidc = AppConfiguration.local.oidc
        let request = AuthorizationRequest(configuration: oidc, method: .email, reauthenticate: true)
        let items = URLComponents(url: request.url, resolvingAgainstBaseURL: false)?.queryItems ?? []
        #expect(items.first { $0.name == "prompt" }?.value == "login")
        #expect(items.first { $0.name == "max_age" }?.value == "0")
        let store = InMemoryRefreshTokenStore()
        let session = SessionManager(
            configuration: oidc,
            web: FixtureWebAuthenticator(outcome: .success),
            tokens: FixtureTokenService(),
            store: store,
            clock: { testNow },
        )
        try await session.signIn(with: .email)
        let first = store.load()
        try await session.reauthenticate()
        #expect(store.load() != nil && store.load() != first, "the tokens of the new sign-in replace the old ones")
        let cancelled = SessionManager(
            configuration: oidc,
            web: FixtureWebAuthenticator(outcome: .cancel),
            tokens: CountingTokens(),
            store: InMemoryRefreshTokenStore(),
            clock: { testNow },
        )
        await #expect(throws: AuthError.cancelled) { try await cancelled.reauthenticate() }
    }
}
