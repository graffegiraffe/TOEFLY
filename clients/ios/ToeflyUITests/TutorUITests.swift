import XCTest

/// The tutor workspace of 12e on the fixture backend: the dashboard, a student, the approval of a draft week, the
/// comments on a Writing submission, invitations and removing a student (EP-22, EP-23, EP-25).
@MainActor
final class TutorUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    private func dashboard() -> XCUIApplication {
        let app = Launcher.launch(.tutor, signedIn: true)
        app.staticTexts["tutor-seats"].waitToAppear(timeout: 15)
        return app
    }

    private func openMaria(_ app: XCUIApplication) {
        app.buttons["tutor-student-Maria Petrova"].tap(until: app.segmentedControls["tutor-student-tab"])
    }

    func test_AC_22_05_1_AC_22_05_2_theDashboardShowsSeatsWeeksAndTheDraft() {
        let app = dashboard()
        XCTAssertEqual(app.staticTexts["tutor-seats"].label, "Students (2 of 10 seats)")
        XCTAssertTrue(app.element(containing: "Needs attention: 1 week to approve").exists)
        XCTAssertTrue(app.element(containing: "Week 4 draft awaits approval").exists)
        XCTAssertTrue(app.buttons["tutor-student-Ivan Sokolov"].exists)
        XCTAssertFalse(app.tabBars.firstMatch.exists, "a tutor has no student tabs")
        XCTAssertFalse(app.buttons["tutor-fab"].exists, "the AI tutor chat is for learners")
        attachScreenshot(app, named: "tutor-dashboard")
        app.segmentedControls["tutor-filter"].buttons["Awaiting approval"].tap()
        XCTAssertTrue(app.buttons["tutor-student-Ivan Sokolov"].waitForNonExistence(timeout: 5))
        XCTAssertTrue(app.buttons["tutor-student-Maria Petrova"].exists)
    }

    func test_AC_23_02_2_theTutorApprovesTheDraftWithANote() {
        let app = dashboard()
        openMaria(app)
        let week = app.buttons["tutor-week-4"].waitToAppear()
        XCTAssertTrue(week.label.contains("Draft"))
        week.tap(until: app.staticTexts["tutor-week-title"])
        let countdown = app.descendants(matching: .any)["tutor-week-countdown"].firstMatch
        XCTAssertTrue(countdown.waitForExistence(timeout: 10))
        XCTAssertTrue(countdown.label.hasPrefix("Auto-publishes in 31:"), countdown.label)
        XCTAssertTrue(app.element(containing: "WHY THIS WEEK (AI)").exists, "the overline is in capitals")
        attachScreenshot(app, named: "tutor-week-draft")
        let note = app.descendants(matching: .any)["tutor-week-note"].firstMatch
        note.tap()
        note.typeText("More interviews this week.")
        let approve = app.buttons["tutor-week-approve"]
        approve.scrollIntoView(in: app)
        approve.tap()
        app.descendants(matching: .any)["tutor-week-approved"].waitToAppear(timeout: 10)
        XCTAssertFalse(app.buttons["tutor-week-approve"].exists)
    }

    func test_AC_25_01_1_AC_25_01_4_theTutorRepliesAndResolvesAThread() {
        let app = dashboard()
        openMaria(app)
        app.segmentedControls["tutor-student-tab"].buttons["Submissions"].tap()
        app.buttons["tutor-submission"].firstMatch.waitToAppear().tap(until: app.otherElements["comment-threads"])
        let thread = app.otherElements["comment-thread"].firstMatch
        thread.scrollIntoView(in: app)
        XCTAssertTrue(app.element(containing: "Dear Professor Miller").exists)
        attachScreenshot(app, named: "tutor-submission")
        let reply = app.descendants(matching: .any)["comment-reply"].firstMatch
        reply.scrollIntoView(in: app)
        reply.tap()
        reply.typeText("Yes, and keep it short.")
        app.buttons["comment-send"].firstMatch.tap()
        app.element(containing: "Yes, and keep it short.").waitToAppear(timeout: 10)
        let resolve = app.buttons["comment-resolve"].firstMatch
        resolve.scrollIntoView(in: app)
        resolve.tap()
        app.buttons["comment-reopen"].firstMatch.waitToAppear(timeout: 10)
    }

    func test_AC_22_02_1_AC_22_02_2_theTutorInvitesAndRevokes() {
        let app = dashboard()
        app.buttons["tutor-invite"].tap(until: app.buttons["invitations-create"])
        XCTAssertEqual(app.staticTexts["invitations-seats"].label, "2 of 10 seats used")
        app.buttons["invitations-create"].tap()
        let code = app.staticTexts["invitations-code"].waitToAppear(timeout: 10)
        XCTAssertEqual(code.label, "M3NP-8QRS")
        XCTAssertTrue(app.buttons["invitations-share"].exists)
        attachScreenshot(app, named: "tutor-invitations")
        let revoke = app.buttons["invitations-revoke"].firstMatch
        revoke.scrollIntoView(in: app)
        revoke.tap()
        app.alerts.firstMatch.buttons["Revoke"].firstMatch.waitToAppear().tap()
        XCTAssertTrue(app.element(containing: "Revoked · 0 of 8 used").waitForExistence(timeout: 10))
    }

    func test_AC_22_07_1_removingAStudentFreesTheSeat() {
        let app = dashboard()
        app.buttons["tutor-student-Ivan Sokolov"].tap(until: app.segmentedControls["tutor-student-tab"])
        let remove = app.buttons["tutor-remove"]
        remove.scrollIntoView(in: app)
        remove.tap()
        app.alerts.firstMatch.buttons["Remove student"].firstMatch.waitToAppear().tap()
        app.staticTexts["tutor-seats"].waitForLabel("Students (1 of 10 seats)")
        XCTAssertFalse(app.buttons["tutor-student-Ivan Sokolov"].exists)
    }
}
