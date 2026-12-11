import XCTest

/// Settings of 12e on the fixture backend: the profile, My tutor, the export, deletion and sign-out everywhere
/// (US-01.08, US-22.03, US-26.01, US-31.03, US-31.04, AC-01.05.4).
@MainActor
final class AccountUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    /// Home → avatar → Settings.
    private func settings(_ scenario: Launcher.Scenario = .withPlan) -> XCUIApplication {
        let app = Launcher.launch(scenario, signedIn: true)
        app.buttons["profile-button"].waitToAppear(timeout: 15).tap(until: app.buttons["profile-settings"])
        app.buttons["profile-settings"].tap(until: app.buttons["settings-profile"])
        return app
    }

    func test_AC_01_08_1_aNewNameIsSaved() {
        let app = settings()
        app.buttons["settings-profile"].tap(until: app.textFields["settings-name"])
        let name = app.textFields["settings-name"]
        XCTAssertEqual(name.value as? String, "Maria Petrova")
        XCTAssertTrue(app.element(containing: "maria.petrova@example.com").exists)
        name.tap()
        name.typeText(" K.")
        app.buttons["settings-save"].tap()
        XCTAssertEqual(app.staticTexts["settings-message"].waitToAppear(timeout: 10).label, "Saved")
    }

    func test_AC_22_03_1_AC_26_02_1_aLearnerJoinsAndLeavesATutor() {
        let app = settings()
        app.buttons["settings-myTutor"].tap(until: app.textFields["my-tutor-code"])
        let code = app.textFields["my-tutor-code"]
        code.tap()
        code.typeText("k7f2-9qxa")
        app.buttons["my-tutor-continue"].tap(until: app.buttons["my-tutor-join"])
        XCTAssertTrue(app.staticTexts["my-tutor-invited"].label.contains("Anna Kowalska"))
        XCTAssertTrue(app.element(containing: "Your chat with Toefly Tutor").exists)
        attachScreenshot(app, named: "my-tutor-consent")
        app.buttons["my-tutor-join"].tap(until: app.staticTexts["my-tutor-name"])
        let leave = app.buttons["my-tutor-leave"]
        leave.scrollIntoView(in: app)
        leave.tap()
        app.alerts.firstMatch.buttons["Leave tutor"].firstMatch.waitToAppear().tap()
        app.element(containing: "You left Anna Kowalska. Your progress is saved.").waitToAppear(timeout: 10)
        XCTAssertTrue(app.textFields["my-tutor-code"].exists)
    }

    func test_AC_22_03_4_anExpiredCodeIsExplained() {
        let app = settings()
        app.buttons["settings-myTutor"].tap(until: app.textFields["my-tutor-code"])
        let code = app.textFields["my-tutor-code"]
        code.tap()
        code.typeText("EXPRD234")
        app.buttons["my-tutor-continue"].tap()
        app.element(containing: "This invitation is no longer valid").waitToAppear(timeout: 10)
    }

    func test_AC_31_03_1_theExportIsRequested() {
        let app = settings()
        app.buttons["settings-privacy"].tap(until: app.buttons["settings-export"])
        let export = app.buttons["settings-export"]
        export.scrollIntoView(in: app)
        export.tap()
        app.element(containing: "Preparing your export").waitToAppear(timeout: 10)
    }

    func test_AC_31_04_1_deletionAsksForAFreshSignInThenSignsOut() {
        let app = settings()
        app.buttons["settings-privacy"].tap(until: app.buttons["settings-export"])
        let field = app.textFields["settings-delete-confirmation"]
        field.scrollIntoView(in: app)
        XCTAssertFalse(app.buttons["settings-delete"].isEnabled)
        field.tap()
        field.typeText("DELETE")
        let delete = app.buttons["settings-delete"]
        delete.scrollIntoView(in: app)
        delete.tap()
        let again = app.buttons["settings-sign-in-again"].waitToAppear(timeout: 10)
        again.scrollIntoView(in: app)
        again.tap()
        app.buttons["get-started"].waitToAppear(timeout: 15)
        XCTAssertTrue(app.element(containing: "Your account is being deleted.").exists)
    }

    func test_AC_01_05_4_signOutOfAllDevices() {
        let app = settings()
        app.buttons["settings-account"].tap(until: app.buttons["settings-sign-out-everywhere"])
        app.buttons["settings-sign-out-everywhere"].tap()
        app.alerts.firstMatch.buttons["Sign out everywhere"].firstMatch.waitToAppear().tap()
        app.buttons["get-started"].waitToAppear(timeout: 15)
        XCTAssertTrue(app.element(containing: "You signed out of all devices.").exists)
    }

    func test_AC_02_05_1_theGoalPageWarnsThatChangesApplyNextWeek() {
        let app = settings()
        app.buttons["settings-goal"].tap(until: app.buttons["settings-save"])
        XCTAssertFalse(app.descendants(matching: .any)["settings-next-week"].exists)
        app.buttons["settings-minutes"].firstMatch.tap()
        app.buttons["60 min"].firstMatch.waitToAppear().tap()
        app.descendants(matching: .any)["settings-next-week"].waitToAppear(timeout: 5)
        app.buttons["settings-save"].scrollIntoView(in: app)
        app.buttons["settings-save"].tap()
        XCTAssertEqual(app.staticTexts["settings-message"].waitToAppear(timeout: 10).label, "Saved")
    }
}
