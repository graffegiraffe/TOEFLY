import Foundation

/// The account of the in-memory backend (phase 12e): billing-service.
extension FixtureBackend {
    func respondBilling(_ operationID: String, _ request: OpenTaskRequest) -> FixtureReply? {
        switch operationID {
        case "listPlanTiers": FixtureReply(billing.planTiers())
        case "getCurrentSubscription": FixtureReply(billing.current())
        case "getMyEntitlements": FixtureReply(billing.rights())
        case "listMyPayments": FixtureReply(billing.listPayments())
        case "cancelSubscription": FixtureReply(billing.cancel())
        case "resumeSubscription": FixtureReply(billing.resume())
        case "submitAppStoreTransaction": FixtureReply(billing.submitTransaction(request.json))
        default: nil
        }
    }
}
