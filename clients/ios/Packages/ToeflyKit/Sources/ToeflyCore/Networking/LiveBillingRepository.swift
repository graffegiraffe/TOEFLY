import BillingAPI
import Foundation
import OpenAPIRuntime

/// Plans, the current subscription, rights, payments and App Store transactions (billing-service,
/// docs/05-api-contracts.md §6.12).
public protocol BillingRepository: Sendable {
    func planTiers() async throws(APIError) -> [PlanTier]
    func currentPlan() async throws(APIError) -> CurrentPlan
    func rights() async throws(APIError) -> Rights
    func payments() async throws(APIError) -> [Payment]
    /// "Cancel subscription" of a web provider: Pro stays until the end of the period (AC-27.05.2).
    func cancel() async throws(APIError) -> CurrentPlan
    /// "Resume subscription" before the period ends.
    func resume() async throws(APIError) -> CurrentPlan
    /// A verified StoreKit 2 transaction (JWS) for the payment saga of `APP_STORE` (AC-27.04.2).
    func submitAppStoreTransaction(_ transaction: StoreTransaction) async throws(APIError) -> CurrentPlan
}

public struct LiveBillingRepository: BillingRepository {
    private typealias Schemas = BillingAPI.Components.Schemas

    private let client: BillingAPI.Client
    private let makeKey: @Sendable () -> String

    public init(
        client: BillingAPI.Client,
        makeKey: @escaping @Sendable () -> String = { UUID().uuidString.lowercased() },
    ) {
        self.client = client
        self.makeKey = makeKey
    }

    public func planTiers() async throws(APIError) -> [PlanTier] {
        try await call {
            guard case let .ok(ok) = try await client.listPlanTiers() else { throw APIError.unexpected }
            return try ok.body.json.items.compactMap { tier in
                guard let code = PlanTierCode(rawValue: tier.code.rawValue) else { return nil }
                return PlanTier(
                    code: code,
                    priceMinor: tier.priceMinor,
                    currency: tier.currency,
                    seatLimit: tier.seatLimit,
                    trialDays: tier.trialDays,
                    freeAiCheckLimit: tier.freeAiCheckLimit,
                    entitlements: tier.entitlements.compactMap { Entitlement(rawValue: $0.rawValue) },
                    appStoreProductId: tier.appStoreProductId,
                )
            }
        }
    }

    public func currentPlan() async throws(APIError) -> CurrentPlan {
        try await call {
            guard case let .ok(ok) = try await client.getCurrentSubscription() else { throw APIError.unexpected }
            return try BillingMapping.plan(ok.body.json)
        }
    }

    public func rights() async throws(APIError) -> Rights {
        try await call {
            guard case let .ok(ok) = try await client.getMyEntitlements() else { throw APIError.unexpected }
            let set = try ok.body.json
            return Rights(
                tier: PlanTierCode(rawValue: set.planTierCode.rawValue) ?? .studentFree,
                entitlements: Set(set.entitlements.compactMap { Entitlement(rawValue: $0.rawValue) }),
                freeAiChecks: FreeAiChecks(
                    limit: set.freeAiChecks.limit,
                    used: set.freeAiChecks.used,
                    remaining: set.freeAiChecks.remaining,
                ),
            )
        }
    }

    public func payments() async throws(APIError) -> [Payment] {
        try await call {
            guard case let .ok(ok) = try await client.listMyPayments() else { throw APIError.unexpected }
            return try ok.body.json.items.compactMap { dto in
                guard let id = UUID(uuidString: dto.id),
                      let provider = PaymentProvider(rawValue: dto.provider.rawValue),
                      let tier = PlanTierCode(rawValue: dto.planTierCode.rawValue),
                      let status = PaymentStatus(rawValue: dto.status.rawValue) else { return nil }
                return Payment(
                    id: id,
                    provider: provider,
                    tier: tier,
                    amountMinor: dto.amountMinor,
                    currency: dto.currency,
                    status: status,
                    receiptURL: dto.receiptUrl.flatMap(URL.init(string:)),
                    testMode: dto.testMode,
                    createdAt: dto.createdAt,
                )
            }
        }
    }

    public func cancel() async throws(APIError) -> CurrentPlan {
        try await call {
            let output = try await client.cancelSubscription(
                headers: .init(idempotencyKey: makeKey()),
                body: .json(.init(reason: nil)),
            )
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            return try BillingMapping.plan(ok.body.json)
        }
    }

    public func resume() async throws(APIError) -> CurrentPlan {
        try await call {
            guard case let .ok(ok) = try await client.resumeSubscription() else { throw APIError.unexpected }
            return try BillingMapping.plan(ok.body.json)
        }
    }

    public func submitAppStoreTransaction(_ transaction: StoreTransaction) async throws(APIError) -> CurrentPlan {
        try await call {
            // The transaction id is the key: a repeat after a lost answer is the same request.
            let output = try await client.submitAppStoreTransaction(
                headers: .init(idempotencyKey: "app-store-\(transaction.id)"),
                body: .json(.init(signedTransactionInfo: transaction.jws)),
            )
            guard case let .ok(ok) = output else { throw APIError.unexpected }
            return try BillingMapping.plan(ok.body.json)
        }
    }
}

enum BillingMapping {
    static func plan(_ dto: BillingAPI.Components.Schemas.Subscription) -> CurrentPlan {
        CurrentPlan(
            tier: PlanTierCode(rawValue: dto.planTierCode.rawValue) ?? .studentFree,
            source: PlanSource(rawValue: dto.source.rawValue) ?? .none,
            status: dto.status.flatMap { SubscriptionStatus(rawValue: $0.rawValue) },
            provider: dto.provider.flatMap { PaymentProvider(rawValue: $0.rawValue) },
            currentPeriodEnd: dto.currentPeriodEnd,
            trialEndsAt: dto.trialEndsAt,
            cancelAtPeriodEnd: dto.cancelAtPeriodEnd,
            graceUntil: dto.graceUntil,
            testMode: dto.testMode,
        )
    }
}
