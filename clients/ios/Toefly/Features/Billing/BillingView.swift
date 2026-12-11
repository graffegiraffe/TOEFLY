import StoreKit
import SwiftUI
import ToeflyCore
import ToeflyFeatures

/// Plans & billing (docs/07-ux-ui.md §5.20, AC-27.05.1, US-27.04): the plan, the AI checks used, the plans of the
/// user's audience with the App Store price, "Upgrade to Pro", "Restore purchases", "Manage in the App Store",
/// "Cancel subscription" / "Resume" of a web subscription, and the payments.
struct BillingView: View {
    @Bindable var model: BillingViewModel
    @State private var showsManage = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s4) {
                switch model.loadState {
                case .loading:
                    Skeleton(height: 120)
                    Skeleton(height: 200)
                case let .failed(error):
                    ErrorState(error: error) { Task { await model.load() } }
                case .loaded:
                    if model.isTestMode {
                        Banner(kind: .info, text: "Test mode — no real charges", systemImage: "testtube.2")
                            .accessibilityIdentifier("billing-test-mode")
                    }
                    CurrentPlanCard(model: model, showsManage: $showsManage)
                    PurchaseState(flow: model.purchase)
                    if case .succeeded = model.purchase.state {
                        PurchaseSuccess { model.purchase.reset() }
                    }
                    PlanList(model: model)
                    PaymentHistory(payments: model.payments)
                }
            }
            .padding(Space.s4)
            .frame(maxWidth: 720)
            .frame(maxWidth: .infinity)
        }
        .background(Color.toefly.canvas)
        .navigationTitle("Plans & billing")
        .navigationBarTitleDisplayMode(.inline)
        .task { await model.load() }
        .refreshable { await model.load() }
        .manageSubscriptionsSheet(isPresented: $showsManage)
        .alert("Cancel your subscription?", isPresented: $model.isConfirmingCancel) {
            Button("Cancel subscription", role: .destructive) { Task { await model.cancel() } }
            Button("Keep my plan", role: .cancel) {}
        } message: {
            Text(model.cancelQuestion)
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("billing")
    }
}

/// The current plan with its usage and the actions on the subscription.
private struct CurrentPlanCard: View {
    let model: BillingViewModel
    @Binding var showsManage: Bool

    var body: some View {
        Card(large: true) {
            Overline(text: "Current plan")
            Text(model.planTitle)
                .font(.toeflyTitle3)
                .foregroundStyle(Color.toefly.ink)
                .accessibilityIdentifier("billing-plan")
            if let detail = model.planDetail {
                Text(detail).font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
            }
            if let usage = model.usage {
                Text(usage)
                    .font(.toeflyBody)
                    .foregroundStyle(Color.toefly.ink)
                    .accessibilityIdentifier("billing-usage")
            }
            if let message = model.message {
                Text(message)
                    .font(.toeflyCaption)
                    .foregroundStyle(Color.toefly.inkMuted)
                    .accessibilityIdentifier("billing-message")
            }
            actions
        }
    }

    @ViewBuilder private var actions: some View {
        if model.managesInAppStore {
            Button("Manage in the App Store") { showsManage = true }
                .buttonStyle(.toefly(.secondary, block: true))
                .accessibilityIdentifier("billing-manage")
        }
        if model.canCancel {
            Button("Cancel subscription") { model.isConfirmingCancel = true }
                .buttonStyle(.toefly(.ghost, block: true))
                .accessibilityIdentifier("billing-cancel")
        }
        if model.canResume {
            Button("Resume subscription") { Task { await model.resume() } }
                .buttonStyle(.toefly(.secondary, block: true))
                .accessibilityIdentifier("billing-resume")
        }
        if !model.isTutor {
            Button {
                Task { await model.restore() }
            } label: {
                ButtonLabel(title: "Restore purchases", isLoading: model.working)
            }
            .buttonStyle(.toefly(.ghost, block: true))
            .accessibilityIdentifier("billing-restore")
        }
    }
}

/// The plans of the user's audience (AC-27.01.1) with the App Store price (AC-27.04.1).
private struct PlanList: View {
    let model: BillingViewModel

    var body: some View {
        VStack(alignment: .leading, spacing: Space.s3) {
            Text("Plans")
                .font(.toeflyTitle3)
                .foregroundStyle(Color.toefly.ink)
                .accessibilityAddTraits(.isHeader)
            if let note = model.tutorNote {
                Text(note)
                    .font(.toeflyBody)
                    .foregroundStyle(Color.toefly.inkMuted)
                    .accessibilityIdentifier("billing-tutor-note")
            }
            ForEach(model.visibleTiers) { tier in
                PlanCard(model: model, tier: tier)
            }
        }
    }
}

private struct PlanCard: View {
    let model: BillingViewModel
    let tier: PlanTier

    var body: some View {
        Card {
            HStack(alignment: .firstTextBaseline) {
                Text(tier.code.name).font(.toeflyBodyStrong).foregroundStyle(Color.toefly.ink)
                Spacer(minLength: Space.s2)
                if model.isCurrent(tier) {
                    Pill(text: "Current plan", style: .accent)
                }
            }
            Text(model.price(tier))
                .font(.toeflyTitle3)
                .foregroundStyle(Color.toefly.ink)
                .accessibilityIdentifier("billing-price-\(tier.code.rawValue)")
            ForEach(tier.features, id: \.self) { feature in
                Label(feature, systemImage: "checkmark")
                    .font(.toeflyCaption)
                    .foregroundStyle(Color.toefly.inkMuted)
            }
            if model.canBuy(tier) {
                Button {
                    Task { await model.buy(tier) }
                } label: {
                    ButtonLabel(title: "Upgrade to Pro", systemImage: "crown", isLoading: model.purchase.isBusy)
                }
                .buttonStyle(.toefly(.primary, block: true))
                .disabled(model.purchase.isBusy)
                .accessibilityIdentifier("billing-upgrade")
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("billing-tier-\(tier.code.rawValue)")
    }
}

/// Payment history (AC-27.05.1): date, plan, amount, status, "Test payment".
private struct PaymentHistory: View {
    let payments: [Payment]

    var body: some View {
        VStack(alignment: .leading, spacing: Space.s2) {
            Text("Payment history")
                .font(.toeflyTitle3)
                .foregroundStyle(Color.toefly.ink)
                .accessibilityAddTraits(.isHeader)
            if payments.isEmpty {
                Text("No payments yet.").font(.toeflyBody).foregroundStyle(Color.toefly.inkMuted)
            }
            ForEach(payments) { payment in
                PaymentRow(payment: payment)
            }
        }
    }
}

private struct PaymentRow: View {
    let payment: Payment

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: Space.s3) {
            VStack(alignment: .leading, spacing: 2) {
                Text("\(payment.tier.name) · \(payment.provider.label)")
                    .font(.toeflyBodyStrong)
                    .foregroundStyle(Color.toefly.ink)
                Text(payment.createdAt.formatted(.dateTime.month(.abbreviated).day().year()))
                    .font(.toeflyCaption)
                    .foregroundStyle(Color.toefly.inkMuted)
                if payment.testMode {
                    Text("Test payment").font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
                }
            }
            Spacer(minLength: Space.s2)
            VStack(alignment: .trailing, spacing: 2) {
                Text(payment.amountText).font(.toeflyBodyStrong).foregroundStyle(Color.toefly.ink)
                Text(payment.status.label).font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
            }
        }
        .padding(Space.s3)
        .background(Color.toefly.surface, in: .rect(cornerRadius: Radius.base))
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("billing-payment")
    }
}
