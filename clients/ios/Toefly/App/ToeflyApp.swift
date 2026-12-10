import SwiftUI
import ToeflyFeatures

@main
struct ToeflyApp: App {
    @State private var app = AppEnvironment.makeAppModel()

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

    var body: some Scene {
        WindowGroup {
            RootView(app: app)
                .preferredColorScheme(Self.forcedScheme)
                .tint(Color.toefly.link)
                // Layouts are checked up to AX3 (docs/12-implementation-plan.md, phase 12 DoD).
                .dynamicTypeSize(...DynamicTypeSize.accessibility3)
                .task { await app.start() }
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
            case .main, .tutor:
                MainTabView(app: app)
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
