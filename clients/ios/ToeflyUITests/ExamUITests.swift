import XCTest

/// EP-03, US-06.02 and EP-12 in 12d: the diagnostic and the mock exam on the fixture backend, whose module deadlines
/// follow the clock of the simulator.
@MainActor
final class ExamUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    /// Home of a student without a plan → the diagnostic intro → the runner over the tabs.
    private func startDiagnostic() -> XCUIApplication {
        let app = Launcher.launch(.onboarded, signedIn: true)
        let start = app.buttons["home-start-diagnostic"].waitToAppear(timeout: 10)
        start.tap(until: app.buttons["exam-start"])
        app.buttons["exam-start"].tap(until: app.staticTexts["exam-title"])
        return app
    }

    func test_AC_03_01_1_theDiagnosticStartsFromHomeAndCoversTheTabs() {
        let app = Launcher.launch(.onboarded, signedIn: true)
        app.buttons["home-start-diagnostic"].waitToAppear(timeout: 10).tap(until: app.buttons["exam-start"])
        XCTAssertTrue(app.staticTexts["Let's find your starting level"].exists)
        XCTAssertTrue(app.element(containing: "7 min").exists, "Reading takes 7 minutes")
        XCTAssertFalse(app.descendants(matching: .any)["exam-ready"].exists, "the diagnostic asks no checkbox")
        attachScreenshot(app, named: "diagnostic-intro")
        app.buttons["exam-start"].tap(until: app.staticTexts["exam-title"])
        app.staticTexts["exam-title"].waitForLabel("Diagnostic · Reading")
        XCTAssertEqual(app.staticTexts["exam-question"].label, "1–10 of 12")
        XCTAssertTrue(app.descendants(matching: .any)["exam-timer"].exists)
        XCTAssertFalse(app.tabBars.firstMatch.isHittable, "the runner covers the tab bar")
        XCTAssertFalse(app.buttons["tutor-fab"].exists, "no Toefly Tutor during an exam (AC-03.01.7)")
        let exit = app.buttons["exam-exit"]
        XCTAssertEqual(exit.label, "Exit")
        XCTAssertLessThan(exit.frame.height, 60, "the exit stays one line next to the title")
        XCTAssertGreaterThan(exit.frame.width, exit.frame.height, "the word Exit is not squeezed under the icon")
        attachScreenshot(app, named: "exam-runner")
    }

    func test_AC_06_02_3_nextOnlyThenTheSectionTransition() {
        let app = startDiagnostic()
        XCTAssertFalse(app.buttons["player-back"].exists, "no way back in Exam")
        let next = app.buttons["exam-next"].waitToAppear()
        next.tap()
        app.staticTexts["exam-question"].waitForLabel("11 of 12")
        next.tap()
        app.staticTexts["exam-question"].waitForLabel("12 of 12")
        app.buttons["exam-finish"].tap()
        // The alert lists its buttons twice in the iOS 26 tree; the first match is the one on screen.
        app.alerts.firstMatch.buttons["Finish"].firstMatch.waitToAppear().tap()
        let transition = app.descendants(matching: .any)["section-transition"].waitToAppear(timeout: 10)
        XCTAssertTrue(app.staticTexts["Reading complete"].exists)
        XCTAssertTrue(app.element(containing: "Next: Listening").exists)
        XCTAssertTrue(app.staticTexts["Put on your headphones"].exists)
        attachScreenshot(app, named: "section-transition")
        app.buttons["transition-continue"].tap(until: app.staticTexts["exam-title"])
        XCTAssertFalse(transition.exists)
        app.staticTexts["exam-title"].waitForLabel("Diagnostic · Listening")
        XCTAssertEqual(app.staticTexts["exam-question"].label, "1 of 3")
    }

    func test_AC_12_02_1_AC_12_02_5_theMockExamStartsFromLibraryAndExitAbandonsIt() {
        let app = Launcher.launch(.withPlan, signedIn: true)
        app.openTab("Library")
        app.buttons["library-mock-exams"].waitToAppear(timeout: 10).tap(until: app.buttons["exam-list-start"])
        app.buttons["exam-list-start"].tap(until: app.buttons["exam-start"])
        let start = app.buttons["exam-start"]
        XCTAssertFalse(start.isEnabled, "\"I'm in a quiet place\" comes first")
        XCTAssertTrue(app.descendants(matching: .any)["exam-rules"].exists)
        app.descendants(matching: .any)["exam-ready"].firstMatch.tap()
        XCTAssertTrue(start.isEnabled)
        start.tap(until: app.staticTexts["exam-title"])
        app.staticTexts["exam-title"].waitForLabel("Mock exam · Reading")
        XCTAssertEqual(app.staticTexts["exam-question"].label, "Questions 1–10", "no total in adaptive sections")
        app.buttons["exam-exit"].tap()
        app.alerts.firstMatch.buttons["Exit"].firstMatch.waitToAppear().tap()
        XCTAssertTrue(app.staticTexts["exam-title"].waitForNonExistence(timeout: 10))
        app.buttons["exam-list-start"].waitToAppear(timeout: 10)
    }

    func test_AC_12_02_4_anExamInProgressOpensAgainAtLaunch() {
        let app = Launcher.launch(.examInProgress, signedIn: true)
        app.staticTexts["exam-title"].waitToAppear(timeout: 15).waitForLabel("Mock exam · Listening")
        XCTAssertEqual(app.staticTexts["exam-question"].label, "Question 2", "the first item was answered before")
        let left = app.staticTexts["exam-timer"].waitToAppear().value as? String ?? ""
        XCTAssertTrue(
            left.hasPrefix("5:") || left.hasPrefix("6:"),
            "about six minutes left: three of nine went while the app was closed (\(left))",
        )
        attachScreenshot(app, named: "exam-resumed")
    }

    func test_AC_12_03_2_theResultOfTheDiagnosticInTheHistory() {
        let app = Launcher.launch(.withPlan, signedIn: true)
        app.openTab("Library")
        app.buttons["library-mock-exams"].waitToAppear(timeout: 10).tap(until: app.buttons["exam-result-row"])
        app.buttons["exam-result-row"].firstMatch.tap(until: app.staticTexts["result-title"])
        XCTAssertEqual(app.staticTexts["result-title"].label, "Your starting level")
        XCTAssertTrue(app.element(containing: "Overall 3.5").exists)
        XCTAssertTrue(app.element(containing: "CEFR B1 · ≈ 58 of 120").exists)
        XCTAssertTrue(app.element(containing: "AI estimate · based on a short diagnostic").exists)
        XCTAssertTrue(app.descendants(matching: .any)["result-row-reading"].exists)
        attachScreenshot(app, named: "exam-result")
    }
}
