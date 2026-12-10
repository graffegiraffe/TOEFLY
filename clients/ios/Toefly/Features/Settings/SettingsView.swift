import SwiftUI
import ToeflyCore
import ToeflyFeatures

/// Settings (docs/07-ux-ui.md §5.19): on iOS a list of pages.
struct SettingsView: View {
    let app: AppModel

    var body: some View {
        ScrollView {
            VStack(spacing: Space.s2) {
                ForEach(app.settingsPages, id: \.self) { page in
                    ProfileRow(
                        route: .page(page),
                        title: page.title,
                        symbol: page.symbol,
                        id: "settings-\(page.rawValue)",
                    )
                }
                if app.billing != nil {
                    ProfileRow(route: .billing, title: "Plans & billing", symbol: "creditcard", id: "settings-billing")
                }
            }
            .padding(Space.s4)
            .frame(maxWidth: 720)
            .frame(maxWidth: .infinity)
        }
        .background(Color.toefly.canvas)
        .navigationTitle("Settings")
        .navigationBarTitleDisplayMode(.inline)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("settings")
    }
}

/// One page of Settings with its model in `@State`.
struct SettingsPageView: View {
    let app: AppModel
    let page: SettingsPage

    var body: some View {
        switch page {
        case .profile: ProfileSettingsScreen(app: app)
        case .goal: GoalSettingsScreen(app: app)
        case .notifications: NotificationSettingsScreen(app: app)
        case .myTutor: MyTutorScreen(app: app)
        case .appearance: AppearanceSettingsScreen(app: app)
        case .privacy: PrivacySettingsScreen(app: app)
        case .account: AccountSettingsScreen(app: app)
        }
    }
}

/// The frame of a settings page: the canvas, a scroll view of cards and the title.
struct SettingsForm<Content: View>: View {
    let title: String
    let id: String
    @ViewBuilder var content: Content

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s4) {
                content
            }
            .padding(Space.s4)
            .frame(maxWidth: 720)
            .frame(maxWidth: .infinity)
        }
        .background(Color.toefly.canvas)
        .navigationTitle(title)
        .navigationBarTitleDisplayMode(.inline)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier(id)
    }
}

/// "Saved" or the reason a save failed, under the form.
struct SaveMessage: View {
    let text: String?

    var body: some View {
        if let text {
            Text(text)
                .font(.toeflyCaption)
                .foregroundStyle(text == "Saved" ? Color.toefly.success : Color.toefly.warning)
                .accessibilityIdentifier("settings-message")
        }
    }
}
