import Foundation

/// Canonical `PlanTierCode` (docs/00-README.md, EP-27).
public enum PlanTierCode: String, Sendable, Equatable, CaseIterable {
    case studentFree = "STUDENT_FREE", studentPro = "STUDENT_PRO", tutor = "TUTOR", tutorPlus = "TUTOR_PLUS"

    public var name: String {
        switch self {
        case .studentFree: "Student Free"
        case .studentPro: "Pro"
        case .tutor: "Tutor"
        case .tutorPlus: "Tutor Plus"
        }
    }

    public var isTutor: Bool {
        self == .tutor || self == .tutorPlus
    }
}

/// Canonical `PaymentProviderCode`.
public enum PaymentProvider: String, Sendable, Equatable {
    case stripe = "STRIPE", bepaid = "BEPAID", appStore = "APP_STORE", manual = "MANUAL"

    public var label: String {
        switch self {
        case .stripe: "Card (Stripe)"
        case .bepaid: "Card (bePaid)"
        case .appStore: "App Store"
        case .manual: "Manual grant"
        }
    }
}

/// Canonical `Entitlement` (02 §1.3); the names the screens show and the paywall titles of the web.
public enum Entitlement: String, Sendable, Equatable, CaseIterable {
    case unlimitedWeeks = "UNLIMITED_WEEKS", aiWritingCheck = "AI_WRITING_CHECK", aiSpeakingCheck = "AI_SPEAKING_CHECK"
    case speaking = "SPEAKING", mockExam = "MOCK_EXAM", aiTutorChat = "AI_TUTOR_CHAT", weeklyReview = "WEEKLY_REVIEW"
    case tutorWorkspace = "TUTOR_WORKSPACE", tutorMaterials = "TUTOR_MATERIALS"

    public var label: String {
        switch self {
        case .unlimitedWeeks: "All weeks of your plan"
        case .aiWritingCheck: "AI checks of Writing"
        case .aiSpeakingCheck: "AI checks of Speaking"
        case .speaking: "Speaking practice"
        case .mockExam: "Full mock exams"
        case .aiTutorChat: "Chat with Toefly Tutor"
        case .weeklyReview: "Weekly review"
        case .tutorWorkspace: "Tutor workspace"
        case .tutorMaterials: "Your materials library"
        }
    }

    /// The title of the paywall the missing right opens (docs/07-ux-ui.md §3.21, AC-27.01.2).
    public var paywallTitle: String {
        switch self {
        case .unlimitedWeeks: "Unlock unlimited weeks"
        case .aiWritingCheck: "Get AI writing checks"
        case .aiSpeakingCheck: "Get AI speaking checks"
        case .speaking: "Speaking is part of Pro"
        case .mockExam: "Mock exams are part of Pro"
        case .aiTutorChat: "Chat with Toefly Tutor on Pro"
        case .weeklyReview: "Weekly reviews are part of Pro"
        case .tutorWorkspace: "Your tutor workspace needs a Tutor plan"
        case .tutorMaterials: "Materials need a Tutor plan"
        }
    }
}

/// A plan of `/plan-tiers` (AC-27.01.1): prices and rights come from the API, never from the app.
public struct PlanTier: Sendable, Equatable, Identifiable {
    public var id: PlanTierCode {
        code
    }

    public var code: PlanTierCode
    public var priceMinor: Int
    public var currency: String
    public var seatLimit: Int?
    public var trialDays: Int
    public var freeAiCheckLimit: Int?
    public var entitlements: [Entitlement]
    /// The StoreKit product the App Store sells this plan as; nil when it is not sold in the app (AC-27.04.1).
    public var appStoreProductId: String?

    public init(
        code: PlanTierCode,
        priceMinor: Int,
        currency: String,
        seatLimit: Int? = nil,
        trialDays: Int = 0,
        freeAiCheckLimit: Int? = nil,
        entitlements: [Entitlement],
        appStoreProductId: String? = nil,
    ) {
        self.code = code
        self.priceMinor = priceMinor
        self.currency = currency
        self.seatLimit = seatLimit
        self.trialDays = trialDays
        self.freeAiCheckLimit = freeAiCheckLimit
        self.entitlements = entitlements
        self.appStoreProductId = appStoreProductId
    }

    /// "€12" from the API price; the App Store price replaces it where StoreKit has the product.
    public var apiPrice: String {
        Money.text(minor: priceMinor, currency: currency)
    }

    /// The lines under the plan name: its rights, the seats and the free checks.
    public var features: [String] {
        var lines = entitlements.map(\.label)
        if let seatLimit {
            lines.append("Up to \(seatLimit) students")
        }
        if let freeAiCheckLimit {
            lines.append("\(freeAiCheckLimit) free AI checks")
        }
        return lines
    }
}

public enum Money {
    /// "€12", "€12.50", "BYN 30".
    public static func text(minor: Int, currency: String) -> String {
        let symbol = currency == "EUR" ? "€" : (currency == "USD" ? "$" : "\(currency) ")
        let whole = minor / 100
        let cents = abs(minor % 100)
        return cents == 0 ? "\(symbol)\(whole)" : "\(symbol)\(whole).\(String(format: "%02d", cents))"
    }
}

public enum SubscriptionStatus: String, Sendable, Equatable {
    case trialing = "TRIALING", active = "ACTIVE", pastDue = "PAST_DUE", canceled = "CANCELED", expired = "EXPIRED"
}

/// Where the effective plan comes from (billing `Subscription.source`).
public enum PlanSource: String, Sendable, Equatable {
    case none = "NONE", subscription = "SUBSCRIPTION", trial = "TRIAL", seat = "SEAT", manual = "MANUAL"
}

/// `GET /subscriptions/current` (AC-27.05.1).
public struct CurrentPlan: Sendable, Equatable {
    public var tier: PlanTierCode
    public var source: PlanSource
    public var status: SubscriptionStatus?
    public var provider: PaymentProvider?
    public var currentPeriodEnd: Date?
    public var trialEndsAt: Date?
    public var cancelAtPeriodEnd: Bool
    public var graceUntil: Date?
    public var testMode: Bool

    public init(
        tier: PlanTierCode,
        source: PlanSource,
        status: SubscriptionStatus? = nil,
        provider: PaymentProvider? = nil,
        currentPeriodEnd: Date? = nil,
        trialEndsAt: Date? = nil,
        cancelAtPeriodEnd: Bool = false,
        graceUntil: Date? = nil,
        testMode: Bool = false,
    ) {
        self.tier = tier
        self.source = source
        self.status = status
        self.provider = provider
        self.currentPeriodEnd = currentPeriodEnd
        self.trialEndsAt = trialEndsAt
        self.cancelAtPeriodEnd = cancelAtPeriodEnd
        self.graceUntil = graceUntil
        self.testMode = testMode
    }

    public static let free = CurrentPlan(tier: .studentFree, source: .none)
}

public struct FreeAiChecks: Sendable, Equatable {
    public var limit: Int
    public var used: Int
    public var remaining: Int

    public init(limit: Int, used: Int, remaining: Int) {
        self.limit = limit
        self.used = used
        self.remaining = remaining
    }
}

/// `GET /entitlements`: the rights of the user and the free AI checks left.
public struct Rights: Sendable, Equatable {
    public var tier: PlanTierCode
    public var entitlements: Set<Entitlement>
    public var freeAiChecks: FreeAiChecks

    public init(tier: PlanTierCode, entitlements: Set<Entitlement>, freeAiChecks: FreeAiChecks) {
        self.tier = tier
        self.entitlements = entitlements
        self.freeAiChecks = freeAiChecks
    }
}

public enum PaymentStatus: String, Sendable, Equatable {
    case pending = "PENDING", succeeded = "SUCCEEDED", failed = "FAILED", refunded = "REFUNDED"

    public var label: String {
        switch self {
        case .pending: "Pending"
        case .succeeded: "Paid"
        case .failed: "Failed"
        case .refunded: "Refunded"
        }
    }
}

/// A payment of the history (AC-27.05.1); an App Store payment has no amount (Apple sends the receipt, AC-27.07.2).
public struct Payment: Sendable, Equatable, Identifiable {
    public var id: UUID
    public var provider: PaymentProvider
    public var tier: PlanTierCode
    public var amountMinor: Int?
    public var currency: String?
    public var status: PaymentStatus
    public var receiptURL: URL?
    public var testMode: Bool
    public var createdAt: Date

    public init(
        id: UUID,
        provider: PaymentProvider,
        tier: PlanTierCode,
        amountMinor: Int?,
        currency: String?,
        status: PaymentStatus,
        receiptURL: URL?,
        testMode: Bool,
        createdAt: Date,
    ) {
        self.id = id
        self.provider = provider
        self.tier = tier
        self.amountMinor = amountMinor
        self.currency = currency
        self.status = status
        self.receiptURL = receiptURL
        self.testMode = testMode
        self.createdAt = createdAt
    }

    public var amountText: String {
        guard let amountMinor, let currency else { return "—" }
        return Money.text(minor: amountMinor, currency: currency)
    }
}

// MARK: The App Store (StoreKit 2 behind a port, so the models are tested without StoreKit)

/// A StoreKit product with the price of the App Store storefront (AC-27.04.1).
public struct StoreProduct: Sendable, Equatable, Identifiable {
    public var id: String
    public var displayName: String
    /// "12,00 €" in the format of the storefront.
    public var displayPrice: String

    public init(id: String, displayName: String, displayPrice: String) {
        self.id = id
        self.displayName = displayName
        self.displayPrice = displayPrice
    }
}

/// A verified StoreKit 2 transaction and its JWS for billing-service (AC-27.04.2).
public struct StoreTransaction: Sendable, Equatable {
    public var id: String
    public var productId: String
    public var jws: String

    public init(id: String, productId: String, jws: String) {
        self.id = id
        self.productId = productId
        self.jws = jws
    }
}

public enum PurchaseResult: Sendable, Equatable {
    case purchased(StoreTransaction)
    /// Ask to Buy or a payment the store still checks.
    case pending
    case cancelled
}

public enum StoreError: Error, Sendable, Equatable {
    /// The product is not in the storefront (or not in the `.storekit` configuration).
    case productUnavailable
    /// StoreKit could not verify the signature of the transaction.
    case unverified
    case failed(String)
}

/// StoreKit 2 in the app (`AppStoreService`), a stub in UI tests without StoreKit and in unit tests.
public protocol AppStorePurchasing: Sendable {
    func products(ids: [String]) async throws(StoreError) -> [StoreProduct]
    /// The system purchase sheet; `appAccountToken` ties the transaction to the TOEFLY user (AC-27.04.2).
    func purchase(productId: String, appAccountToken: UUID) async throws(StoreError) -> PurchaseResult
    /// Called only after billing-service took the transaction (AC-27.04.3).
    func finish(transactionId: String) async
    /// "Restore purchases": `AppStore.sync()` and the current entitlements (AC-27.04.4).
    func restore() async throws(StoreError) -> [StoreTransaction]
    /// Transactions not finished yet: bought while the app was closed, or not confirmed by the server last time.
    func unfinished() async -> [StoreTransaction]
    /// `Transaction.updates`: renewals and purchases made outside the app while it runs.
    func updates() -> AsyncStream<StoreTransaction>
}
