import Foundation
import Observation
import ToeflyCore

/// billing-service and the App Store (phase 12e).
public struct BillingServices: Sendable {
    public var billing: any BillingRepository
    public var store: any AppStorePurchasing

    public init(billing: any BillingRepository, store: any AppStorePurchasing) {
        self.billing = billing
        self.store = store
    }
}

/// Why the paywall opened: the right the user does not have (docs/07-ux-ui.md §3.21).
public struct PaywallRequest: Identifiable, Hashable, Sendable {
    public var id: String {
        reason.rawValue
    }

    public var reason: Entitlement

    public init(reason: Entitlement) {
        self.reason = reason
    }
}

/// A purchase in the App Store handed to billing-service (US-27.04): the transaction goes to the server first and is
/// finished only once the server took it (AC-27.04.3).
@MainActor
@Observable
public final class PurchaseFlow {
    public enum State: Equatable {
        case idle
        case purchasing
        /// Ask to Buy, or the server did not answer: the plan switches on when the transaction is confirmed.
        case pending
        case succeeded(CurrentPlan)
        case failed(String)
    }

    public private(set) var state: State = .idle
    public var onPurchased: ((CurrentPlan) -> Void)?

    private let services: BillingServices
    private let userId: UUID?

    public init(services: BillingServices, userId: UUID?) {
        self.services = services
        self.userId = userId
    }

    public var isBusy: Bool {
        state == .purchasing
    }

    public func purchase(productId: String) async {
        guard !isBusy, let userId else { return }
        state = .purchasing
        do {
            switch try await services.store.purchase(productId: productId, appAccountToken: userId) {
            case let .purchased(transaction):
                await hand(transaction)
            case .pending:
                state = .pending
            case .cancelled:
                state = .idle
            }
        } catch .unverified {
            // StoreKit took the payment but could not verify it: the person may have paid.
            state = .failed(
                "We couldn't verify this purchase with the App Store. If you were charged, tap Restore purchases.",
            )
        } catch {
            state = .failed("Payment didn't go through. No money was taken. Try again.")
        }
    }

    /// Sends a transaction and finishes it after the answer; without an answer it stays unfinished and is sent again
    /// at the next launch.
    func hand(_ transaction: StoreTransaction) async {
        do {
            let plan = try await services.billing.submitAppStoreTransaction(transaction)
            await services.store.finish(transactionId: transaction.id)
            state = .succeeded(plan)
            onPurchased?(plan)
        } catch .offline {
            state = .pending
        } catch {
            state = .failed("We couldn't confirm your purchase. It will be confirmed the next time you open TOEFLY.")
        }
    }

    public func reset() {
        state = .idle
    }
}

/// The transactions that arrive outside a purchase (AC-27.04.3): those left unfinished at launch and the updates
/// while the app runs (renewals, Ask to Buy approved later). Each goes to billing-service and is finished after it.
@MainActor
public final class TransactionObserver {
    private let services: BillingServices
    private var task: Task<Void, Never>?
    public var onChange: (() -> Void)?

    public init(services: BillingServices) {
        self.services = services
    }

    public func start() {
        guard task == nil else { return }
        let services = services
        task = Task { [weak self] in
            for transaction in await services.store.unfinished() {
                await self?.hand(transaction)
            }
            for await transaction in services.store.updates() {
                await self?.hand(transaction)
            }
        }
    }

    public func stop() {
        task?.cancel()
        task = nil
    }

    func hand(_ transaction: StoreTransaction) async {
        guard await (try? services.billing.submitAppStoreTransaction(transaction)) != nil else { return }
        await services.store.finish(transactionId: transaction.id)
        onChange?()
    }
}

/// Plans & billing (docs/07-ux-ui.md §5.20, AC-27.05.1, US-27.04): the current plan, the AI checks used, the plans of
/// the user's audience with the App Store price, "Upgrade to Pro", "Restore purchases", "Manage in the App Store",
/// "Cancel subscription" / "Resume" of a web subscription and the payments.
@MainActor
@Observable
public final class BillingViewModel {
    public enum LoadState: Equatable {
        case loading, loaded
        case failed(APIError)
    }

    public private(set) var loadState: LoadState = .loading
    public private(set) var plan: CurrentPlan?
    public private(set) var rights: Rights?
    public private(set) var tiers: [PlanTier] = []
    public private(set) var products: [String: StoreProduct] = [:]
    public private(set) var payments: [Payment] = []
    public private(set) var message: String?
    public private(set) var working = false
    public var isConfirmingCancel = false
    public let purchase: PurchaseFlow
    public let isTutor: Bool

    private let services: BillingServices

    public init(services: BillingServices, userId: UUID?, isTutor: Bool) {
        self.services = services
        self.isTutor = isTutor
        purchase = PurchaseFlow(services: services, userId: userId)
        purchase.onPurchased = { [weak self] plan in
            self?.plan = plan
            Task { await self?.load() }
        }
    }

    // MARK: The current plan

    /// "Student Free", "Pro · renews Dec 1", "Pro trial · ends Dec 1", "Pro via your tutor" (docs/07-ux-ui.md §5.20).
    public var planTitle: String {
        guard let plan else { return "" }
        let name = plan.tier.name
        switch plan.source {
        case .none: return PlanTierCode.studentFree.name
        case .seat: return "\(name) via your tutor"
        case .trial: return "\(name) trial · ends \(Self.day(plan.trialEndsAt))"
        case .manual: return name
        case .subscription:
            switch plan.status {
            case .pastDue: return "\(name) · payment failed"
            case .expired: return "\(name) · expired"
            default:
                return plan.cancelAtPeriodEnd || plan.status == .canceled
                    ? "\(name) · ends \(Self.day(plan.currentPeriodEnd))"
                    : "\(name) · renews \(Self.day(plan.currentPeriodEnd))"
            }
        }
    }

    public var planDetail: String? {
        guard let plan else { return nil }
        switch plan.source {
        case .seat: return "Your tutor pays for your seat, so there is nothing to pay here."
        case .manual: return "Granted by TOEFLY support"
        case .subscription:
            if plan.status == .pastDue {
                return "Update your payment method by \(Self.day(plan.graceUntil)) to keep \(plan.tier.name)."
            }
            if plan.provider == .appStore {
                return "This subscription was bought in the App Store. Change or cancel it in the App Store settings."
            }
            return plan.provider.map { "Paid with \($0.label)" }
        case .none, .trial: return nil
        }
    }

    /// AC-27.01.3: "Test mode — no real charges".
    public var isTestMode: Bool {
        plan?.testMode == true
    }

    /// "AI checks: 3 of 10" on Student Free (docs/07-ux-ui.md §5.20).
    public var usage: String? {
        guard plan?.tier == .studentFree, let checks = rights?.freeAiChecks else { return nil }
        return "AI checks: \(checks.used) of \(checks.limit)"
    }

    public var managesInAppStore: Bool {
        plan?.provider == .appStore && plan?.source == .subscription
    }

    public var canCancel: Bool {
        guard let plan, plan.source == .subscription, plan.provider == .stripe || plan.provider == .bepaid else {
            return false
        }
        return plan.status == .active && !plan.cancelAtPeriodEnd
    }

    public var canResume: Bool {
        guard let plan, plan.provider == .stripe || plan.provider == .bepaid else { return false }
        return plan.cancelAtPeriodEnd
    }

    /// "You'll keep Pro until Dec 1. After that you move to Student Free and your progress stays."
    public var cancelQuestion: String {
        guard let plan else { return "" }
        return "You'll keep \(plan.tier.name) until \(Self.day(plan.currentPeriodEnd)). After that you move to "
            + "Student Free and your progress stays."
    }

    // MARK: Plans

    /// The plans of the learner or the tutor (AC-27.01.1).
    public var visibleTiers: [PlanTier] {
        tiers.filter { $0.code.isTutor == isTutor }
    }

    /// Tutor plans are not sold in the App Store and the app shows no web payment links (AC-27.04.1).
    public var tutorNote: String? {
        isTutor ? "Tutor plans are bought on the web." : nil
    }

    /// "12,00 € / month" from the App Store, else the price of the API; "Free" for Student Free.
    public func price(_ tier: PlanTier) -> String {
        if tier.priceMinor == 0 {
            return "Free"
        }
        let price = tier.appStoreProductId.flatMap { products[$0]?.displayPrice } ?? tier.apiPrice
        return "\(price) / month"
    }

    public func isCurrent(_ tier: PlanTier) -> Bool {
        plan?.tier == tier.code
    }

    /// A plan the user can buy here: sold in the App Store, its product loaded, and the user still on Free.
    public func canBuy(_ tier: PlanTier) -> Bool {
        guard let id = tier.appStoreProductId, products[id] != nil, let plan else { return false }
        return plan.tier == .studentFree && !isCurrent(tier)
    }

    // MARK: Actions

    public func load() async {
        if loadState != .loaded {
            loadState = .loading
        }
        do {
            plan = try await services.billing.currentPlan()
            rights = try await services.billing.rights()
            tiers = try await services.billing.planTiers()
            payments = try await services.billing.payments()
            loadState = .loaded
        } catch {
            loadState = .failed(error)
            return
        }
        let ids = visibleTiers.compactMap(\.appStoreProductId)
        if !ids.isEmpty, let loaded = try? await services.store.products(ids: ids) {
            products = Dictionary(loaded.map { ($0.id, $0) }) { first, _ in first }
        }
    }

    public func buy(_ tier: PlanTier) async {
        guard canBuy(tier), let id = tier.appStoreProductId else { return }
        message = nil
        await purchase.purchase(productId: id)
    }

    /// "Restore purchases" (AC-27.04.4): every current App Store entitlement goes to billing-service again.
    public func restore() async {
        guard !working else { return }
        working = true
        message = nil
        defer { working = false }
        let transactions: [StoreTransaction]
        do {
            transactions = try await services.store.restore()
        } catch {
            message = "Your purchases could not be restored. Try again."
            return
        }
        // Each transaction on its own: one the server refuses (another account) does not stop the others.
        var restored = 0
        for transaction in transactions {
            guard await (try? services.billing.submitAppStoreTransaction(transaction)) != nil else { continue }
            await services.store.finish(transactionId: transaction.id)
            restored += 1
        }
        message = if transactions.isEmpty {
            "There are no App Store purchases to restore."
        } else if restored == 0 {
            "Your purchases could not be restored. Try again."
        } else {
            "Your purchases are restored."
        }
        await load()
    }

    public func cancel() async {
        await change { () async throws(APIError) -> CurrentPlan in try await self.services.billing.cancel() }
        if let plan, plan.cancelAtPeriodEnd {
            message = "Your subscription ends on \(Self.day(plan.currentPeriodEnd))."
        }
    }

    public func resume() async {
        await change { () async throws(APIError) -> CurrentPlan in try await self.services.billing.resume() }
    }

    private func change(_ action: @MainActor () async throws(APIError) -> CurrentPlan) async {
        guard !working else { return }
        working = true
        message = nil
        defer { working = false }
        do {
            plan = try await action()
        } catch {
            message = error.message
        }
    }

    static func day(_ date: Date?) -> String {
        date?.formatted(.dateTime.month(.abbreviated).day().locale(.enUS)) ?? "—"
    }
}

/// `PaywallSheet` (docs/07-ux-ui.md §3.21, AC-27.01.2): the locked feature in the title, four benefits, the App Store
/// price, "Upgrade to Pro" and "Not now".
@MainActor
@Observable
public final class PaywallViewModel {
    public let reason: Entitlement
    public let purchase: PurchaseFlow
    public private(set) var product: StoreProduct?
    public private(set) var loading = true
    public private(set) var unavailable = false

    private let services: BillingServices

    public init(reason: Entitlement, services: BillingServices, userId: UUID?) {
        self.reason = reason
        self.services = services
        purchase = PurchaseFlow(services: services, userId: userId)
    }

    public var title: String {
        reason.paywallTitle
    }

    public let benefits = [
        "Every week of your plan, not only Week 1",
        "AI feedback on Writing and Speaking",
        "Full mock exams with a score report",
        "Chat with Toefly Tutor any time",
    ]

    /// "12,00 € / month" in the currency of the App Store (AC-27.04.1).
    public var price: String? {
        product.map { "\($0.displayPrice) / month" }
    }

    public let footer = "Cancel anytime in the App Store settings."

    public var canUpgrade: Bool {
        product != nil && !purchase.isBusy
    }

    public func load() async {
        loading = true
        defer { loading = false }
        guard let tiers = try? await services.billing.planTiers(),
              let id = tiers.first(where: { $0.code == .studentPro })?.appStoreProductId,
              let found = try? await services.store.products(ids: [id]).first else {
            unavailable = true
            return
        }
        product = found
    }

    public func upgrade() async {
        guard let product else { return }
        await purchase.purchase(productId: product.id)
    }
}
