import SwiftUI
import ToeflyCore
import ToeflyFeatures

extension EnvironmentValues {
    /// Opens the paywall of a missing right (phase 12e); nil without the billing services.
    @Entry var openPaywall: (@MainActor (Entitlement) -> Void)?
}

/// The paywall of a request, its model kept in `@State` like the other screens of a sheet.
struct PaywallHost: View {
    @State private var model: PaywallViewModel?

    init(app: AppModel, request: PaywallRequest) {
        _model = State(initialValue: app.paywallModel(request))
    }

    var body: some View {
        if let model {
            PaywallSheet(model: model)
        }
    }
}

/// `PaywallSheet` (docs/07-ux-ui.md §3.21, AC-27.01.2): the locked feature, four benefits, the App Store price,
/// "Upgrade to Pro" and "Not now"; after the purchase "You're on Pro".
struct PaywallSheet: View {
    let model: PaywallViewModel
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: Space.s4) {
                    if case .succeeded = model.purchase.state {
                        PurchaseSuccess { dismiss() }
                    } else {
                        offer
                    }
                }
                .padding(Space.s5)
                .frame(maxWidth: 560)
                .frame(maxWidth: .infinity)
            }
            .background(Color.toefly.canvas)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Close", systemImage: "xmark") { dismiss() }
                        .accessibilityIdentifier("paywall-close")
                }
            }
        }
        // Large only: at the medium detent the audit finds the text of the sheet clipped.
        .presentationDetents([.large])
        .task { await model.load() }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("paywall")
    }

    @ViewBuilder private var offer: some View {
        Image(systemName: "crown")
            .font(.title2)
            .foregroundStyle(Color.toefly.accent)
            .frame(width: 56, height: 56)
            .background(Color.toefly.accentSoft, in: .circle)
            .accessibilityHidden(true)
        Text(model.title)
            .font(.toeflyTitle2)
            .foregroundStyle(Color.toefly.ink)
            .accessibilityAddTraits(.isHeader)
            .accessibilityIdentifier("paywall-title")
        VStack(alignment: .leading, spacing: Space.s2) {
            ForEach(model.benefits, id: \.self) { benefit in
                Label(benefit, systemImage: "checkmark")
                    .font(.toeflyBody)
                    .foregroundStyle(Color.toefly.ink)
            }
        }
        if let price = model.price {
            Text(price)
                .font(.toeflyTitle2)
                .foregroundStyle(Color.toefly.ink)
                .accessibilityIdentifier("paywall-price")
        } else if model.unavailable {
            Banner(kind: .warning, text: "Pro can't be bought in the app right now. Try again later.")
        } else {
            Skeleton(height: 28, width: 140)
        }
        PurchaseState(flow: model.purchase)
        Button {
            Task { await model.upgrade() }
        } label: {
            ButtonLabel(title: "Upgrade to Pro", systemImage: "crown", isLoading: model.purchase.isBusy)
        }
        .buttonStyle(.toefly(.primary, block: true))
        .disabled(!model.canUpgrade)
        .accessibilityIdentifier("paywall-upgrade")
        Button("Not now") { dismiss() }
            .buttonStyle(.toefly(.ghost, block: true))
            .accessibilityIdentifier("paywall-not-now")
        Text(model.footer).font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
    }
}

/// "Confirming your payment…" or "Payment didn't go through" under the purchase button (docs/07-ux-ui.md §5.20).
struct PurchaseState: View {
    let flow: PurchaseFlow

    var body: some View {
        switch flow.state {
        case .pending:
            Banner(
                kind: .info,
                text: "Confirming your payment… Your plan switches on as soon as the App Store confirms it.",
                systemImage: "hourglass",
            )
            .accessibilityIdentifier("purchase-pending")
        case let .failed(message):
            Banner(kind: .danger, text: message).accessibilityIdentifier("purchase-failed")
        case .idle, .purchasing, .succeeded:
            EmptyView()
        }
    }
}

/// "You're on Pro" with what is open now (docs/07-ux-ui.md §5.20 Checkout result).
struct PurchaseSuccess: View {
    let done: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: Space.s3) {
            Image(systemName: "checkmark.circle.fill")
                .font(.largeTitle)
                .foregroundStyle(Color.toefly.accent)
                .accessibilityHidden(true)
            Text("You're on Pro")
                .font(.toeflyTitle2)
                .foregroundStyle(Color.toefly.ink)
                .accessibilityAddTraits(.isHeader)
                .accessibilityIdentifier("purchase-success")
            Text("Now open to you: every week of your plan, AI checks, mock exams and the tutor chat.")
                .font(.toeflyBody)
                .foregroundStyle(Color.toefly.inkMuted)
            Button("Continue", action: done)
                .buttonStyle(.toefly(.primary, block: true))
                .accessibilityIdentifier("purchase-continue")
        }
    }
}
