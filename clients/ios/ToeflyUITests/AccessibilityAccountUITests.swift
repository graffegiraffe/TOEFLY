import XCTest

/// Phase 12 DoD for the screens of 12e: VoiceOver labels and the accessibility audit in the light theme, AX3 without
/// clipping, and screenshots in the light and dark themes and at AX3. The dark theme changes no label or layout, so its
/// tests only take screenshots. Each test covers one group of screens and stays well within the five minutes of CI.
@MainActor
final class AccessibilityAccountUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = true
    }

    override func tearDown() async throws {
        await MainActor.run { Launcher.appearance = .light }
    }

    @MainActor
    private enum Run {
        case light, dark, ax3

        var appearance: XCUIDevice.Appearance {
            self == .dark ? .dark : .light
        }

        var contentSize: String? {
            self == .ax3 ? Launcher.ax3 : nil
        }

        var suffix: String {
            switch self {
            case .light: "light"
            case .dark: "dark"
            case .ax3: "light-ax3"
            }
        }

        var audits: Bool {
            self != .dark
        }
    }

    private func capture(_ app: XCUIApplication, _ name: String, _ run: Run) {
        attachScreenshot(app, named: "\(name)-\(run.suffix)")
        if run.audits {
            assertInteractiveLabels(app, screen: name)
            auditAccessibility(app, screen: name)
        }
    }

    // MARK: The tutor workspace

    private func tutorScreens(_ run: Run) {
        Launcher.appearance = run.appearance
        let app = Launcher.launch(.tutor, signedIn: true, contentSize: run.contentSize)
        app.staticTexts["tutor-seats"].waitToAppear(timeout: 15)
        capture(app, "tutor-dashboard", run)
        app.buttons["tutor-student-Maria Petrova"].tap(until: app.segmentedControls["tutor-student-tab"])
        capture(app, "tutor-student", run)
        let week = app.buttons["tutor-week-4"]
        week.scrollIntoView(in: app)
        week.tap(until: app.staticTexts["tutor-week-title"])
        capture(app, "tutor-week", run)
        app.navigationBars.buttons.firstMatch.tap(until: app.segmentedControls["tutor-student-tab"])
        app.segmentedControls["tutor-student-tab"].buttons["Submissions"].tap()
        app.buttons["tutor-submission"].firstMatch.waitToAppear().tap(until: app.otherElements["comment-threads"])
        app.otherElements["comment-thread"].firstMatch.scrollIntoView(in: app)
        capture(app, "tutor-comments", run)

        let invites = Launcher.launch(.tutor, signedIn: true, contentSize: run.contentSize)
        invites.buttons["tutor-invite"].waitToAppear(timeout: 15).tap(until: invites.buttons["invitations-create"])
        invites.buttons["invitations-create"].tap()
        invites.staticTexts["invitations-code"].waitToAppear(timeout: 10)
        capture(invites, "tutor-invitations", run)
    }

    func test_tutorLightThemeLabelsAndAudit() {
        tutorScreens(.light)
    }

    func test_tutorDarkThemeScreenshots() {
        tutorScreens(.dark)
    }

    func test_tutorDynamicTypeAX3WithoutClipping() {
        tutorScreens(.ax3)
    }

    // MARK: Profile and Settings

    /// Two groups of pages, so that each test stays well within the five minutes of CI (one took over five).
    private static let settingsPages = [
        [
            ("settings-profile", "settings-save", "settings-profile"),
            ("settings-goal", "settings-save", "settings-goal"),
            ("settings-privacy", "settings-export", "settings-privacy"),
        ],
        [
            ("settings-account", "settings-sign-out-everywhere", "settings-account"),
            ("settings-appearance", "settings-theme", "settings-appearance"),
            ("settings-notifications", "settings-reminder-time", "settings-notifications"),
        ],
    ]

    private func settingsScreens(_ run: Run, group: Int) {
        Launcher.appearance = run.appearance
        let app = Launcher.launch(.withPlan, signedIn: true, contentSize: run.contentSize)
        app.buttons["profile-button"].waitToAppear(timeout: 15).tap(until: app.buttons["profile-settings"])
        if group == 0 {
            capture(app, "profile", run)
        }
        app.buttons["profile-settings"].tap(until: app.buttons["settings-profile"])
        if group == 0 {
            capture(app, "settings", run)
        }
        for (row, ready, name) in Self.settingsPages[group] {
            let button = app.buttons[row]
            button.scrollIntoView(in: app)
            button.tap(until: app.descendants(matching: .any)[ready].firstMatch)
            capture(app, name, run)
            app.navigationBars.buttons.firstMatch.tap(until: app.buttons["settings-profile"])
        }
    }

    func test_settingsLightThemeLabelsAndAudit() {
        settingsScreens(.light, group: 0)
    }

    func test_settingsMoreLightThemeLabelsAndAudit() {
        settingsScreens(.light, group: 1)
    }

    func test_settingsDarkThemeScreenshots() {
        settingsScreens(.dark, group: 0)
        settingsScreens(.dark, group: 1)
    }

    func test_settingsDynamicTypeAX3WithoutClipping() {
        settingsScreens(.ax3, group: 0)
    }

    func test_settingsMoreDynamicTypeAX3WithoutClipping() {
        settingsScreens(.ax3, group: 1)
    }

    // MARK: My tutor, Plans & billing, the paywall

    private func billingScreens(_ run: Run) {
        Launcher.appearance = run.appearance
        let app = Launcher.launch(
            .withPlan,
            signedIn: true,
            arguments: Launcher.stubStore,
            contentSize: run.contentSize,
        )
        app.buttons["profile-button"].waitToAppear(timeout: 15).tap(until: app.buttons["profile-billing"])
        app.buttons["profile-billing"].tap(until: app.staticTexts["billing-plan"])
        _ = app.staticTexts["billing-price-STUDENT_PRO"].waitForExistence(timeout: 10)
        capture(app, "billing", run)
        app.navigationBars.buttons.firstMatch.tap(until: app.buttons["profile-settings"])
        app.buttons["profile-settings"].tap(until: app.buttons["settings-myTutor"])
        app.buttons["settings-myTutor"].tap(until: app.textFields["my-tutor-code"])
        capture(app, "my-tutor", run)
        let code = app.textFields["my-tutor-code"]
        code.tap()
        code.typeText("K7F29QXA")
        app.buttons["my-tutor-continue"].tap(until: app.buttons["my-tutor-join"])
        capture(app, "my-tutor-consent", run)

        let center = Launcher.launch(.withPlan, signedIn: true, contentSize: run.contentSize)
        center.openTab("Today")
        center.buttons["notifications-bell"].waitToAppear(timeout: 15)
            .tap(until: center.buttons["notification-WEEK_PUBLISHED"])
        capture(center, "notifications", run)

        let weeks = Launcher.launch(
            .withPlan,
            signedIn: true,
            arguments: Launcher.stubStore,
            contentSize: run.contentSize,
        )
        weeks.openTab("Weeks")
        let week = weeks.buttons["week-card-8"]
        week.waitToAppear(timeout: 10).scrollIntoView(in: weeks)
        week.tap(until: weeks.staticTexts["paywall-title"])
        _ = weeks.staticTexts["paywall-price"].waitForExistence(timeout: 10)
        capture(weeks, "paywall", run)
    }

    func test_billingLightThemeLabelsAndAudit() {
        billingScreens(.light)
    }

    func test_billingDarkThemeScreenshots() {
        billingScreens(.dark)
    }

    func test_billingDynamicTypeAX3WithoutClipping() {
        billingScreens(.ax3)
    }
}
