import SwiftUI
import ToeflyCore
import ToeflyFeatures

@main
struct ToeflyApp: App {
    @State private var app = AppEnvironment.makeAppModel()
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var delegate
    @Environment(\.scenePhase) private var scenePhase

    /// `-appearance dark|light` fixes the theme of a launch (UI test screenshots); without it the system decides.
    private static let forcedScheme: ColorScheme? = {
        let arguments = ProcessInfo.processInfo.arguments
        guard let index = arguments.firstIndex(of: "-appearance"), arguments.indices.contains(index + 1) else {
            return nil
        }
        switch arguments[index + 1] {
        case "dark": return .dark
        case "light": return .light
        default: return nil
        }
    }()

    /// Settings → Appearance (phase 12e); System leaves it to iOS.
    private static func scheme(of choice: AppearanceChoice) -> ColorScheme? {
        switch choice {
        case .system: nil
        case .light: .light
        case .dark: .dark
        }
    }

    var body: some Scene {
        WindowGroup {
            RootView(app: app)
                .preferredColorScheme(Self.forcedScheme ?? Self.scheme(of: app.appearance))
                .tint(Color.toefly.link)
                // Layouts are checked up to AX3 (docs/12-implementation-plan.md, phase 12 DoD).
                .dynamicTypeSize(...DynamicTypeSize.accessibility3)
                .task {
                    AppDelegate.attach(app)
                    await app.start()
                }
                // `toefly://weeks/7` and the other links of docs/07-ux-ui.md §4.3 (phase 12e).
                .onOpenURL { url in
                    Task { await app.open(DeepLink.parse(url.absoluteString) ?? .today) }
                }
                // The bell, the push token and the local reminders follow the app back (phase 12e).
                .onChange(of: scenePhase) { _, phase in
                    if phase == .active {
                        Task { await app.becameActive() }
                    }
                }
        }
    }
}

/// Switches between the welcome screen, the onboarding and the tabs.
struct RootView: View {
    @Bindable var app: AppModel

    var body: some View {
        Group {
            switch app.phase {
            case .launching:
                LaunchView()
            case .signedOut:
                WelcomeView(model: app.signIn, notice: app.notice)
            case .onboarding:
                if let onboarding = app.onboarding {
                    OnboardingView(model: onboarding)
                }
            case .main:
                MainTabView(app: app)
            case .tutor:
                TutorRootView(app: app)
            }
        }
        .animation(Motion.base, value: app.phase)
    }
}

private struct LaunchView: View {
    var body: some View {
        ZStack {
            MeshBackground(variant: .auth)
            VStack(spacing: Space.s4) {
                Logo(font: .largeTitle.weight(.heavy))
                ProgressView().accessibilityLabel("Loading")
            }
        }
    }
}
