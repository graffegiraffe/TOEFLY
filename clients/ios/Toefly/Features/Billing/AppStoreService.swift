import Foundation
import StoreKit
import ToeflyCore
import UIKit

/// StoreKit 2 behind `AppStorePurchasing` (US-27.04). In the simulator the products come from the local
/// `StoreKit/Products.storekit` (scheme Run action, `SKTestSession` in UI tests); every transaction is verified by
/// StoreKit and its JWS goes to billing-service, which checks it again (AC-27.04.2).
final class AppStoreService: AppStorePurchasing {
    func products(ids: [String]) async throws(StoreError) -> [StoreProduct] {
        do {
            return try await Product.products(for: ids).map {
                StoreProduct(id: $0.id, displayName: $0.displayName, displayPrice: $0.displayPrice)
            }
        } catch {
            throw .failed(error.localizedDescription)
        }
    }

    func purchase(productId: String, appAccountToken: UUID) async throws(StoreError) -> PurchaseResult {
        let found: [Product]
        do {
            found = try await Product.products(for: [productId])
        } catch {
            throw .failed(error.localizedDescription)
        }
        guard let product = found.first else { throw .productUnavailable }
        let result: Product.PurchaseResult
        do {
            result = try await Self.buy(product, token: appAccountToken)
        } catch {
            throw .failed(error.localizedDescription)
        }
        switch result {
        case let .success(verification):
            return try .purchased(Self.transaction(verification))
        case .pending:
            return .pending
        case .userCancelled:
            return .cancelled
        @unknown default:
            return .cancelled
        }
    }

    func finish(transactionId: String) async {
        for await result in Transaction.unfinished {
            if case let .verified(transaction) = result, String(transaction.id) == transactionId {
                await transaction.finish()
            }
        }
    }

    func restore() async throws(StoreError) -> [StoreTransaction] {
        do {
            try await AppStore.sync()
        } catch {
            throw .failed(error.localizedDescription)
        }
        var found: [StoreTransaction] = []
        for await result in Transaction.currentEntitlements {
            if let transaction = try? Self.transaction(result) {
                found.append(transaction)
            }
        }
        return found
    }

    func unfinished() async -> [StoreTransaction] {
        var found: [StoreTransaction] = []
        for await result in Transaction.unfinished {
            if let transaction = try? Self.transaction(result) {
                found.append(transaction)
            }
        }
        return found
    }

    func updates() -> AsyncStream<StoreTransaction> {
        AsyncStream { continuation in
            let task = Task {
                for await result in Transaction.updates {
                    if let transaction = try? Self.transaction(result) {
                        continuation.yield(transaction)
                    }
                }
                continuation.finish()
            }
            continuation.onTermination = { _ in task.cancel() }
        }
    }

    /// The purchase sheet in the active scene of the app.
    @MainActor
    private static func buy(_ product: Product, token: UUID) async throws -> Product.PurchaseResult {
        let options: Set<Product.PurchaseOption> = [.appAccountToken(token)]
        let scene = UIApplication.shared.connectedScenes.first { $0.activationState == .foregroundActive }
        if let scene {
            return try await product.purchase(confirmIn: scene, options: options)
        }
        return try await product.purchase(options: options)
    }

    private static func transaction(_ result: VerificationResult<Transaction>) throws(StoreError) -> StoreTransaction {
        guard case let .verified(transaction) = result else { throw .unverified }
        return StoreTransaction(
            id: String(transaction.id),
            productId: transaction.productID,
            jws: result.jwsRepresentation,
        )
    }
}
