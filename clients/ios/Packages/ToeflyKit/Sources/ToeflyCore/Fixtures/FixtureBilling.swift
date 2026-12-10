import Foundation

/// billing-service of the in-memory backend (phase 12e): the plans, a learner on Student Free with 3 of 10 free AI
/// checks used, the tutor on Tutor paid with Stripe, and App Store transactions that switch the learner to Pro.
struct FixtureBilling {
    static let proProductId = "app.toefly.pro.monthly"

    private var plan: [String: Any]
    private var entitlements: [String]
    private var payments: [[String: Any]]
    /// Transactions already taken: a repeat does not make a second payment.
    private var transactions: Set<String> = []
    private let userId: String
    private let now: @Sendable () -> Date

    init(tutor: Bool, userId: String, now: @escaping @Sendable () -> Date) {
        self.userId = userId
        self.now = now
        if tutor {
            plan = [
                "id": "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a6501", "planTierCode": "TUTOR", "source": "SUBSCRIPTION",
                "status": "ACTIVE", "provider": "STRIPE", "currentPeriodEnd": "2026-12-17T09:00:00Z",
                "cancelAtPeriodEnd": false, "testMode": true,
            ]
            entitlements = ["TUTOR_WORKSPACE", "TUTOR_MATERIALS"]
            payments = [[
                "id": "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a6601", "provider": "STRIPE", "planTierCode": "TUTOR",
                "amountMinor": 2900, "currency": "EUR", "status": "SUCCEEDED", "paidAt": "2026-11-17T09:00:00Z",
                "receiptUrl": "https://pay.stripe.com/receipts/fixture", "testMode": true,
                "createdAt": "2026-11-17T09:00:00Z",
            ]]
        } else {
            plan = ["planTierCode": "STUDENT_FREE", "source": "NONE", "cancelAtPeriodEnd": false, "testMode": true]
            entitlements = ["AI_WRITING_CHECK", "AI_SPEAKING_CHECK", "SPEAKING", "WEEKLY_REVIEW"]
            payments = []
        }
    }

    var isFree: Bool {
        plan["planTierCode"] as? String == "STUDENT_FREE"
    }

    func planTiers() -> (Int, Any?) {
        let student = ["UNLIMITED_WEEKS", "AI_WRITING_CHECK", "AI_SPEAKING_CHECK", "SPEAKING", "MOCK_EXAM"]
            + ["AI_TUTOR_CHAT", "WEEKLY_REVIEW"]
        let tier = { (code: String, price: Int, rights: [String]) -> [String: Any] in
            [
                "code": code, "audience": code.hasPrefix("STUDENT") ? "STUDENT" : "TUTOR", "priceMinor": price,
                "currency": "EUR", "interval": "MONTH",
                "seatLimit": code == "TUTOR" ? 10 : (code == "TUTOR_PLUS" ? 30 : NSNull()) as Any,
                "trialDays": code == "STUDENT_PRO" ? 7 : 0,
                "freeAiCheckLimit": code == "STUDENT_FREE" ? 10 : NSNull() as Any,
                "appStoreProductId": code == "STUDENT_PRO" ? Self.proProductId : NSNull() as Any,
                "entitlements": rights,
            ]
        }
        return (200, [
            "items": [
                tier("STUDENT_FREE", 0, ["AI_WRITING_CHECK", "AI_SPEAKING_CHECK", "SPEAKING", "WEEKLY_REVIEW"]),
                tier("STUDENT_PRO", 1200, student),
                tier("TUTOR", 2900, ["TUTOR_WORKSPACE", "TUTOR_MATERIALS"]),
                tier("TUTOR_PLUS", 5900, ["TUTOR_WORKSPACE", "TUTOR_MATERIALS"]),
            ],
            "providers": [["code": "STRIPE", "mode": "TEST"], ["code": "BEPAID", "mode": "TEST"]],
        ])
    }

    func current() -> (Int, Any?) {
        (200, plan)
    }

    func rights() -> (Int, Any?) {
        let free = plan["planTierCode"] as? String == "STUDENT_FREE"
        return (200, [
            "userId": userId, "entitlementsVersion": 3, "planTierCode": plan["planTierCode"] ?? "STUDENT_FREE",
            "entitlements": entitlements, "grants": [Any](),
            "freeAiChecks": ["limit": 10, "used": free ? 3 : 0, "remaining": free ? 7 : 10],
            "changedAt": "2026-11-17T09:00:00Z",
        ])
    }

    func listPayments() -> (Int, Any?) {
        (200, ["items": payments])
    }

    mutating func cancel() -> (Int, Any?) {
        guard plan["status"] as? String == "ACTIVE",
              plan["provider"] as? String != "APP_STORE" else { return (409, nil) }
        plan["cancelAtPeriodEnd"] = true
        return (200, plan)
    }

    mutating func resume() -> (Int, Any?) {
        guard plan["cancelAtPeriodEnd"] as? Bool == true else { return (409, nil) }
        plan["cancelAtPeriodEnd"] = false
        return (200, plan)
    }

    /// Reads the payload of the JWS without its signature, like the StoreKit Testing certificate would pass it, and
    /// checks the product and `appAccountToken` as billing-service does (AC-27.04.2).
    mutating func submitTransaction(_ body: [String: Any]) -> (Int, Any?) {
        guard let jws = body["signedTransactionInfo"] as? String,
              let payload = Self.payload(of: jws),
              payload["productId"] as? String == Self.proProductId else { return (400, nil) }
        guard (payload["appAccountToken"] as? String)?.lowercased() == userId.lowercased() else { return (409, nil) }
        let renews = now().addingTimeInterval(30 * 86400)
        plan = [
            "id": "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a6502", "planTierCode": "STUDENT_PRO", "source": "SUBSCRIPTION",
            "status": "ACTIVE", "provider": "APP_STORE", "currentPeriodStart": Timestamp.string(from: now()),
            "currentPeriodEnd": Timestamp.string(from: renews), "cancelAtPeriodEnd": false, "testMode": true,
        ]
        entitlements = ["UNLIMITED_WEEKS", "AI_WRITING_CHECK", "AI_SPEAKING_CHECK", "SPEAKING", "MOCK_EXAM"]
            + ["AI_TUTOR_CHAT", "WEEKLY_REVIEW"]
        let transactionId = payload["transactionId"].map { "\($0)" } ?? "0"
        if transactions.insert(transactionId).inserted {
            payments.insert([
                "id": String(format: "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a6%03d", 700 + payments.count),
                "provider": "APP_STORE", "planTierCode": "STUDENT_PRO", "status": "SUCCEEDED",
                "paidAt": Timestamp.string(from: now()), "testMode": true, "createdAt": Timestamp.string(from: now()),
            ], at: 0)
        }
        return (200, plan)
    }

    static func payload(of jws: String) -> [String: Any]? {
        let parts = jws.split(separator: ".")
        guard parts.count == 3 else { return nil }
        var base64 = parts[1].replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
        base64 += String(repeating: "=", count: (4 - base64.count % 4) % 4)
        guard let data = Data(base64Encoded: base64) else { return nil }
        return (try? JSONSerialization.jsonObject(with: data)) as? [String: Any]
    }
}

/// The App Store without StoreKit: UI tests that run without the StoreKit test session (`-stubStore`) and unit tests.
/// A purchase returns a transaction whose JWS carries the product and the account token, unsigned.
public actor StubAppStore: AppStorePurchasing {
    public private(set) var finished: [String] = []
    private var purchased: [StoreTransaction] = []
    private var pendingUnfinished: [StoreTransaction]
    private let result: Outcome
    private let price: String

    public enum Outcome: Sendable {
        case purchase, pending, cancel, fail
        /// Paid, but StoreKit could not verify the signature.
        case unverified
    }

    public init(result: Outcome = .purchase, price: String = "€12.00", unfinished: [StoreTransaction] = []) {
        self.result = result
        self.price = price
        pendingUnfinished = unfinished
    }

    public func products(ids: [String]) async throws(StoreError) -> [StoreProduct] {
        ids.filter { $0 == FixtureBilling.proProductId }
            .map { StoreProduct(id: $0, displayName: "TOEFLY Pro", displayPrice: price) }
    }

    public func purchase(productId: String, appAccountToken: UUID) async throws(StoreError) -> PurchaseResult {
        switch result {
        case .pending: return .pending
        case .cancel: return .cancelled
        case .fail: throw .failed("The purchase could not be completed.")
        case .unverified: throw .unverified
        case .purchase:
            let transaction = Self.transaction(
                id: "\(2_000_000_001 + purchased.count)",
                productId: productId,
                appAccountToken: appAccountToken,
            )
            purchased.append(transaction)
            return .purchased(transaction)
        }
    }

    public func finish(transactionId: String) async {
        finished.append(transactionId)
    }

    public func restore() async throws(StoreError) -> [StoreTransaction] {
        purchased
    }

    public func unfinished() async -> [StoreTransaction] {
        defer { pendingUnfinished = [] }
        return pendingUnfinished
    }

    public nonisolated func updates() -> AsyncStream<StoreTransaction> {
        AsyncStream { $0.finish() }
    }

    /// An unsigned JWS with the fields billing-service reads.
    public static func transaction(id: String, productId: String, appAccountToken: UUID) -> StoreTransaction {
        let encode = { (object: [String: Any]) -> String in
            let data = (try? JSONSerialization.data(withJSONObject: object, options: .sortedKeys)) ?? Data()
            return data.base64EncodedString().replacingOccurrences(of: "+", with: "-")
                .replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "")
        }
        let jws = encode(["alg": "ES256"]) + "." + encode([
            "transactionId": id, "originalTransactionId": id, "productId": productId,
            "appAccountToken": appAccountToken.uuidString.lowercased(), "environment": "Xcode",
        ]) + ".c2lnbmF0dXJl"
        return StoreTransaction(id: id, productId: productId, jws: jws)
    }
}
