import SwiftUI
import ToeflyCore
import ToeflyFeatures

/// A screen of the profile sheet (docs/07-ux-ui.md §4.3): Settings and its pages, Plans & billing.
enum ProfileRoute: Hashable {
    case settings
    case page(SettingsPage)
    case billing
}

/// Profile opened from Home or the tutor dashboard: who is signed in, Settings, Plans & billing and "Sign out"
/// (AC-05.03.2, AC-01.05.3, phase 12e).
struct ProfileView: View {
    let app: AppModel
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s4) {
                if let profile = app.profile {
                    Card(large: true) {
                        HStack(spacing: Space.s4) {
                            Avatar(initials: profile.initials, size: 56)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(profile.displayName ?? profile.email).font(.toeflyTitle3)
                                    .foregroundStyle(Color.toefly.ink)
                                    .accessibilityIdentifier("profile-name")
                                Text(profile.email).font(.toeflyCaption).foregroundStyle(Color.toefly.inkMuted)
                            }
                        }
                        .accessibilityElement(children: .combine)
                    }
                }
                VStack(spacing: Space.s2) {
                    if app.account != nil {
                        ProfileRow(route: .settings, title: "Settings", symbol: "gearshape", id: "profile-settings")
                    }
                    if app.billing != nil {
                        ProfileRow(
                            route: .billing,
                            title: "Plans & billing",
                            symbol: "creditcard",
                            id: "profile-billing",
                        )
                    }
                }
                Button(role: .destructive) {
                    Task { await app.signOut() }
                } label: {
                    ButtonLabel(title: "Sign out", systemImage: "rectangle.portrait.and.arrow.right")
                }
                .buttonStyle(.toefly(.ghost))
                .accessibilityIdentifier("sign-out")
            }
            .padding(Space.s4)
        }
        .background(Color.toefly.canvas)
        .navigationTitle("Profile")
        .navigationBarTitleDisplayMode(.inline)
        .navigationDestination(for: ProfileRoute.self) { ProfileRouteView(app: app, route: $0) }
        .toolbar {
            ToolbarItem(placement: .cancellationAction) {
                Button("Close", systemImage: "xmark") { dismiss() }
                    .accessibilityIdentifier("profile-close")
            }
        }
    }
}

/// A row of the profile or of Settings that pushes its screen.
struct ProfileRow: View {
    let route: ProfileRoute
    let title: String
    let symbol: String
    let id: String

    var body: some View {
        NavigationLink(value: route) {
            HStack(spacing: Space.s3) {
                IconBox(systemImage: symbol, size: 36)
                Text(title).font(.toeflyBodyStrong).foregroundStyle(Color.toefly.ink)
                Spacer(minLength: Space.s2)
                Image(systemName: "chevron.forward")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(Color.toefly.inkSubtle)
                    .accessibilityHidden(true)
            }
            .padding(Space.s3)
            .background(Color.toefly.surface, in: .rect(cornerRadius: Radius.lg))
            .overlay { RoundedRectangle(cornerRadius: Radius.lg).strokeBorder(Color.toefly.border) }
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(id)
    }
}

/// The screens of the profile sheet; each keeps its model in `@State` (a model made in `body` is replaced on redraw).
struct ProfileRouteView: View {
    let app: AppModel
    let route: ProfileRoute

    var body: some View {
        switch route {
        case .settings:
            SettingsView(app: app)
        case let .page(page):
            SettingsPageView(app: app, page: page)
        case .billing:
            BillingScreen(app: app)
        }
    }
}

private struct BillingScreen: View {
    @State private var model: BillingViewModel?

    init(app: AppModel) {
        _model = State(initialValue: app.billingModel())
    }

    var body: some View {
        if let model {
            BillingView(model: model)
        }
    }
}
