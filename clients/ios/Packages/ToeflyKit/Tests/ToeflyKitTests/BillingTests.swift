import Foundation
import Testing
@testable import ToeflyCore
@testable import ToeflyFeatures

/// billing-service over the fixture backend and the App Store stub.
struct BillingFixture {
    let backend: FixtureBackend
    let billing: LiveBillingRepository
    let store: StubAppStore

    init(_ scenario: FixtureScenario = .withPlan, store: StubAppStore = StubAppStore()) {
        backend = FixtureBackend(scenario: scenario, now: { testNow })
        let clients = APIClients(
            configuration: .local,
            transport: FixtureTransport(backend: backend),
            tokens: StaticTokens(),
        )
        billing = LiveBillingRepository(client: clients.billing)
        self.store = store
    }

    var services: BillingServices {
        BillingServices(billing: billing, store: store)
    }
}

let mariaUser = UUID(uuidString: FixtureBackend.userId) ?? UUID()

@MainActor
@Suite("Plans & billing and App Store purchases")
struct BillingTests {
    @Test("AC-27.05.1 AC-27.01.3 a learner on Free sees the plan, the AI checks used, test mode and the Pro price")
    func ac27051Free() async throws {
        let model = BillingViewModel(services: BillingFixture().services, userId: mariaUser, isTutor: false)
        await model.load()
        #expect(model.loadState == .loaded)
        #expect(model.planTitle == "Student Free")
        #expect(model.planDetail == nil)
        #expect(model.usage == "AI checks: 3 of 10")
        #expect(model.isTestMode)
        #expect(model.visibleTiers.map(\.code) == [.studentFree, .studentPro])
        let pro = try #require(model.visibleTiers.last)
        #expect(model.price(pro) == "€12.00 / month", "the App Store price, not the API price")
        let free = try #require(model.visibleTiers.first)
        #expect(model.price(free) == "Free")
        #expect(model.canBuy(pro))
        #expect(model.isCurrent(free))
        #expect(model.tutorNote == nil)
        #expect(!model.canCancel && !model.canResume && !model.managesInAppStore)
        #expect(pro.features.contains("Full mock exams"))
    }

    @Test("AC-27.04.2 AC-27.04.3 a purchase goes to billing-service and is finished after its answer")
    func ac27042Purchase() async throws {
        let fixture = BillingFixture()
        let model = BillingViewModel(services: fixture.services, userId: mariaUser, isTutor: false)
        await model.load()
        let pro = try #require(model.visibleTiers.last)
        await model.buy(pro)
        guard case let .succeeded(plan) = model.purchase.state else {
            Issue.record("no purchase: \(model.purchase.state)")
            return
        }
        #expect(plan.tier == .studentPro && plan.provider == .appStore)
        #expect(await fixture.store.finished == ["2000000001"])
        await model.load()
        #expect(model.planTitle == "Pro · renews Dec 19")
        #expect(model.managesInAppStore)
        #expect(model.planDetail?.hasPrefix("This subscription was bought in the App Store") == true)
        #expect(!model.canCancel, "an App Store subscription is cancelled in the App Store")
        #expect(model.usage == nil)
        #expect(!model.canBuy(pro))
        #expect(model.payments.first?.provider == .appStore)
        #expect(model.payments.first?.amountText == "—", "Apple sends the receipt (AC-27.07.2)")
    }

    @Test("AC-27.04.3 without an answer of the server the transaction stays unfinished")
    func ac27043Offline() async {
        let store = StubAppStore()
        let flow = PurchaseFlow(
            services: BillingServices(billing: OfflineBilling(), store: store),
            userId: mariaUser,
        )
        await flow.purchase(productId: FixtureBilling.proProductId)
        #expect(flow.state == .pending)
        #expect(await store.finished.isEmpty)
    }

    @Test("AC-27.04.1 Ask to Buy waits, a cancelled sheet changes nothing, a failure is explained")
    func ac27041Outcomes() async {
        for (outcome, expected) in [
            (StubAppStore.Outcome.pending, PurchaseFlow.State.pending),
            (.cancel, .idle),
        ] {
            let flow = PurchaseFlow(
                services: BillingFixture(store: StubAppStore(result: outcome)).services,
                userId: mariaUser,
            )
            await flow.purchase(productId: FixtureBilling.proProductId)
            #expect(flow.state == expected)
        }
        let failing = PurchaseFlow(
            services: BillingFixture(store: StubAppStore(result: .fail)).services,
            userId: mariaUser,
        )
        await failing.purchase(productId: FixtureBilling.proProductId)
        guard case let .failed(message) = failing.state else {
            Issue.record("no failure")
            return
        }
        #expect(message.hasPrefix("Payment didn't go through"))
        failing.reset()
        #expect(failing.state == .idle)
        let unverified = PurchaseFlow(
            services: BillingFixture(store: StubAppStore(result: .unverified)).services,
            userId: mariaUser,
        )
        await unverified.purchase(productId: FixtureBilling.proProductId)
        guard case let .failed(unverifiedMessage) = unverified.state else {
            Issue.record("an unverified purchase passed")
            return
        }
        #expect(unverifiedMessage.hasPrefix("We couldn't verify this purchase"), "the person may have paid")
        #expect(!unverifiedMessage.contains("No money was taken"))
        let anonymous = PurchaseFlow(services: BillingFixture().services, userId: nil)
        await anonymous.purchase(productId: FixtureBilling.proProductId)
        #expect(anonymous.state == .idle, "no purchase without the account token")
    }

    @Test("AC-27.04.2 a transaction of another account is refused by billing-service")
    func ac27042OtherAccount() async {
        let fixture = BillingFixture()
        let flow = PurchaseFlow(services: fixture.services, userId: UUID())
        await flow.purchase(productId: FixtureBilling.proProductId)
        guard case let .failed(message) = flow.state else {
            Issue.record("accepted")
            return
        }
        #expect(message.hasPrefix("We couldn't confirm your purchase"))
        #expect(await fixture.store.finished.isEmpty)
    }

    @Test("AC-27.04.4 Restore purchases sends the App Store entitlements again")
    func ac27044Restore() async throws {
        let fixture = BillingFixture()
        let model = BillingViewModel(services: fixture.services, userId: mariaUser, isTutor: false)
        await model.load()
        await model.restore()
        #expect(model.message == "There are no App Store purchases to restore.")
        let pro = try #require(model.visibleTiers.last)
        await model.buy(pro)
        await model.restore()
        #expect(model.message == "Your purchases are restored.")
        #expect(model.payments.count == 1, "the same transaction makes no second payment")
    }

    @Test("AC-27.04.4 a purchase of another account does not stop the restore of the others")
    func ac27044RestorePartly() async throws {
        let fixture = BillingFixture()
        _ = try await fixture.store.purchase(productId: FixtureBilling.proProductId, appAccountToken: UUID())
        _ = try await fixture.store.purchase(productId: FixtureBilling.proProductId, appAccountToken: mariaUser)
        let model = BillingViewModel(services: fixture.services, userId: mariaUser, isTutor: false)
        await model.load()
        await model.restore()
        #expect(model.message == "Your purchases are restored.")
        #expect(model.plan?.tier == .studentPro)
        #expect(await fixture.store.finished == ["2000000002"], "the refused one stays unfinished")
    }

    @Test("AC-27.01.1 AC-27.05.2 a tutor sees the tutor plans, no App Store purchase, and cancels and resumes")
    func ac27011Tutor() async {
        let model = BillingViewModel(services: BillingFixture(.tutor).services, userId: nil, isTutor: true)
        await model.load()
        #expect(model.visibleTiers.map(\.code) == [.tutor, .tutorPlus])
        #expect(model.tutorNote == "Tutor plans are bought on the web.")
        #expect(model.visibleTiers.allSatisfy { !model.canBuy($0) })
        #expect(model.price(model.visibleTiers[0]) == "€29 / month")
        #expect(model.planTitle == "Tutor · renews Dec 17")
        #expect(model.planDetail == "Paid with Card (Stripe)")
        #expect(model.payments.first?.amountText == "€29")
        #expect(model.canCancel)
        #expect(model.cancelQuestion.hasPrefix("You'll keep Tutor until Dec 17."))
        await model.cancel()
        #expect(model.planTitle == "Tutor · ends Dec 17")
        #expect(model.message == "Your subscription ends on Dec 17.")
        #expect(model.canResume && !model.canCancel)
        await model.resume()
        #expect(model.planTitle == "Tutor · renews Dec 17")
    }

    @Test("docs/07 §5.20 the plan reads as a seat, a trial, a failed payment or an expired subscription")
    func planTitles() async {
        for item in PlanCase.all {
            let model = BillingViewModel(
                services: BillingServices(billing: StaticBilling(plan: item.plan), store: StubAppStore()),
                userId: mariaUser,
                isTutor: false,
            )
            await model.load()
            #expect(model.planTitle == item.title)
            #expect(model.planDetail == item.detail)
        }
        let failing = BillingViewModel(
            services: BillingServices(billing: OfflineBilling(), store: StubAppStore()),
            userId: nil,
            isTutor: false,
        )
        await failing.load()
        #expect(failing.loadState == .failed(.offline))
        #expect(failing.planTitle.isEmpty && failing.planDetail == nil)
    }

    @Test("AC-27.04.3 transactions left unfinished at launch are sent and finished")
    func ac27043Unfinished() async throws {
        let transaction = StubAppStore.transaction(
            id: "2000000042",
            productId: FixtureBilling.proProductId,
            appAccountToken: mariaUser,
        )
        let store = StubAppStore(unfinished: [transaction])
        let fixture = BillingFixture(store: store)
        let observer = TransactionObserver(services: fixture.services)
        var changed = 0
        observer.onChange = { changed += 1 }
        await observer.hand(transaction)
        #expect(changed == 1)
        #expect(await store.finished == ["2000000042"])
        let plan = try await fixture.billing.currentPlan()
        #expect(plan.tier == .studentPro)
        observer.start()
        observer.start()
        observer.stop()
    }

    @Test("AC-27.01.2 the paywall names the locked feature, shows the App Store price and upgrades")
    func ac27012Paywall() async {
        let model = PaywallViewModel(reason: .mockExam, services: BillingFixture().services, userId: mariaUser)
        #expect(model.title == "Mock exams are part of Pro")
        #expect(model.benefits.count == 4)
        await model.load()
        #expect(model.price == "€12.00 / month")
        #expect(model.canUpgrade && !model.unavailable)
        await model.upgrade()
        guard case .succeeded = model.purchase.state else {
            Issue.record("no upgrade")
            return
        }
        let empty = PaywallViewModel(
            reason: .aiTutorChat,
            services: BillingServices(billing: OfflineBilling(), store: StubAppStore()),
            userId: mariaUser,
        )
        await empty.load()
        #expect(empty.unavailable && !empty.canUpgrade)
        await empty.upgrade()
        #expect(Entitlement.allCases.allSatisfy { !$0.paywallTitle.isEmpty && !$0.label.isEmpty })
    }

    @Test("AC-27.04.2 after the purchase the week of Pro opens")
    func lockedWeekOpens() async throws {
        let fixture = BillingFixture()
        let clients = APIClients(
            configuration: .local,
            transport: FixtureTransport(backend: fixture.backend),
            tokens: StaticTokens(),
        )
        let planning = LivePlanningRepository(client: clients.planning, timeZone: { minsk })
        #expect(try await planning.weeks().first { $0.weekNo == 8 }?.locked == true)
        _ = try await fixture.billing.submitAppStoreTransaction(StubAppStore.transaction(
            id: "7",
            productId: FixtureBilling.proProductId,
            appAccountToken: mariaUser,
        ))
        #expect(try await planning.weeks().first { $0.weekNo == 8 }?.locked == false)
    }

    @Test("Prices read like the web")
    func money() {
        #expect(Money.text(minor: 1200, currency: "EUR") == "€12")
        #expect(Money.text(minor: 1250, currency: "EUR") == "€12.50")
        #expect(Money.text(minor: 3000, currency: "BYN") == "BYN 30")
        #expect(Money.text(minor: 999, currency: "USD") == "$9.99")
        #expect(PaymentStatus.succeeded.label == "Paid")
        #expect(PaymentProvider.appStore.label == "App Store")
        #expect(PlanTierCode.tutorPlus.name == "Tutor Plus" && PlanTierCode.tutorPlus.isTutor)
    }
}

@MainActor
@Suite("The paywall and purchases in the app")
struct BillingAppTests {
    @Test("AC-27.01.2 a missing right opens the paywall over the tutor chat; a purchase reloads the weeks")
    func paywallInTheApp() async throws {
        let fixture = fixtureRepositories(.withPlan)
        let app = AppModel(
            configuration: .local,
            session: FakeSession(restoreResult: true),
            profiles: fixture.profiles,
            planning: fixture.planning,
            practice: fixture.practice,
            billing: BillingFixture().services,
            now: { testNow },
        )
        await app.start()
        app.isTutorPresented = true
        app.openPaywall(.aiTutorChat)
        #expect(!app.isTutorPresented)
        #expect(app.paywall == nil, "the chat closes first")
        app.sheetDismissed()
        #expect(app.paywall == PaywallRequest(reason: .aiTutorChat))
        app.sheetDismissed()
        #expect(app.paywall == PaywallRequest(reason: .aiTutorChat))
        app.paywall = nil
        app.openPaywall(.mockExam)
        #expect(app.paywall == PaywallRequest(reason: .mockExam), "without the chat it opens at once")
        let request = try #require(app.paywall)
        let paywall = try #require(app.paywallModel(request))
        #expect(paywall.title == "Mock exams are part of Pro")
        let billing = try #require(app.billingModel())
        #expect(!billing.isTutor)
        await billing.load()
        let weeks = try await fixture.planning.weeks()
        #expect(weeks.first { $0.weekNo == 8 }?.locked == true, "week 8 needs Pro on Student Free")
        let pro = try #require(billing.visibleTiers.last)
        await billing.buy(pro)
        guard case .succeeded = billing.purchase.state else {
            Issue.record("no purchase")
            return
        }
        await app.signOut()
        #expect(app.paywall == nil)
    }

    @Test("Without the billing services no paywall opens")
    func withoutBilling() {
        let fixture = fixtureRepositories(.withPlan)
        let app = AppModel(
            configuration: .local,
            session: FakeSession(restoreResult: true),
            profiles: fixture.profiles,
            planning: fixture.planning,
            practice: fixture.practice,
        )
        app.openPaywall(.mockExam)
        #expect(app.paywall == nil)
        #expect(app.billingModel() == nil)
        #expect(app.paywallModel(PaywallRequest(reason: .mockExam)) == nil)
    }
}

/// billing-service that is never reached.
struct OfflineBilling: BillingRepository {
    func planTiers() async throws(APIError) -> [PlanTier] {
        throw .offline
    }

    func currentPlan() async throws(APIError) -> CurrentPlan {
        throw .offline
    }

    func rights() async throws(APIError) -> Rights {
        throw .offline
    }

    func payments() async throws(APIError) -> [Payment] {
        throw .offline
    }

    func cancel() async throws(APIError) -> CurrentPlan {
        throw .offline
    }

    func resume() async throws(APIError) -> CurrentPlan {
        throw .offline
    }

    func submitAppStoreTransaction(_: StoreTransaction) async throws(APIError) -> CurrentPlan {
        throw .offline
    }
}

/// billing-service with one fixed plan.
struct StaticBilling: BillingRepository {
    let plan: CurrentPlan

    func planTiers() async throws(APIError) -> [PlanTier] {
        []
    }

    func currentPlan() async throws(APIError) -> CurrentPlan {
        plan
    }

    func rights() async throws(APIError) -> Rights {
        Rights(tier: plan.tier, entitlements: [], freeAiChecks: FreeAiChecks(limit: 10, used: 0, remaining: 10))
    }

    func payments() async throws(APIError) -> [Payment] {
        []
    }

    func cancel() async throws(APIError) -> CurrentPlan {
        plan
    }

    func resume() async throws(APIError) -> CurrentPlan {
        plan
    }

    func submitAppStoreTransaction(_: StoreTransaction) async throws(APIError) -> CurrentPlan {
        plan
    }
}

/// A plan and how Plans & billing reads it (docs/07-ux-ui.md §5.20).
private struct PlanCase {
    let plan: CurrentPlan
    let title: String
    let detail: String?

    static let all = [
        PlanCase(
            plan: CurrentPlan(tier: .studentPro, source: .seat),
            title: "Pro via your tutor",
            detail: "Your tutor pays for your seat, so there is nothing to pay here.",
        ),
        PlanCase(
            plan: CurrentPlan(tier: .studentPro, source: .trial, trialEndsAt: testNow.addingTimeInterval(7 * 86400)),
            title: "Pro trial · ends Nov 26",
            detail: nil,
        ),
        PlanCase(
            plan: CurrentPlan(
                tier: .studentPro,
                source: .subscription,
                status: .pastDue,
                provider: .stripe,
                graceUntil: testNow,
            ),
            title: "Pro · payment failed",
            detail: "Update your payment method by Nov 19 to keep Pro.",
        ),
        PlanCase(
            plan: CurrentPlan(tier: .studentPro, source: .subscription, status: .expired, provider: .bepaid),
            title: "Pro · expired",
            detail: "Paid with Card (bePaid)",
        ),
        PlanCase(
            plan: CurrentPlan(tier: .studentPro, source: .manual),
            title: "Pro",
            detail: "Granted by TOEFLY support",
        ),
    ]
}
