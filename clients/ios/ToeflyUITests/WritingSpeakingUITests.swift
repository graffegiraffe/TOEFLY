import XCTest

/// EP-09, EP-10, EP-11 (Writing and Speaking reviews) and EP-17 in 12c, on the fixture backend with the silent
/// microphone of the simulator.
@MainActor
final class WritingSpeakingUITests: XCTestCase {
    /// Twenty-eight words with the mistake the fixture check comments on.
    private let email = "Hi Daniel, I am sorry I miss the meeting yesterday because my bus broke down. "
        + "What did the group decide? I can make the slides for our project."

    override func setUp() {
        continueAfterFailure = false
    }

    private func openToday(_ title: String, scale: Double = 0.02) -> XCUIApplication {
        let app = Launcher.launch(.withPlan, signedIn: true, arguments: Launcher.speech(scale: scale))
        app.openTab("Today")
        app.buttons["today-task-\(title)"].waitToAppear().tap()
        return app
    }

    func test_AC_09_02_1_theEmailShowsTheTaskToSubjectAndTimer() {
        let app = openToday("Email: Missing a Meeting")
        app.textViews["writing-editor"].waitToAppear(timeout: 10)
        XCTAssertEqual(app.staticTexts["email-to"].label, "Daniel Reyes")
        XCTAssertEqual(app.staticTexts["email-subject"].label, "Sorry I missed the meeting")
        XCTAssertTrue(app.element(containing: "Ask what the group decided.").exists)
        XCTAssertTrue(app.descendants(matching: .any)["writing-timer"].exists)
        XCTAssertEqual(app.staticTexts["writing-word-count"].label, "Word count: 0")
        XCTAssertFalse(app.buttons["writing-submit"].isEnabled)
        XCTAssertFalse(app.buttons["tutor-fab"].exists, "the editor covers the tab bar and the tutor button")
        attachScreenshot(app, named: "writing-editor")
    }

    func test_AC_09_02_3_aShortEmailAsksFirst() {
        let app = openToday("Email: Missing a Meeting")
        let editor = app.textViews["writing-editor"].waitToAppear(timeout: 10)
        editor.tap()
        editor.typeText("Hi Daniel, sorry.")
        app.staticTexts["writing-word-count"].waitForLabel("Word count: 3")
        app.buttons["writing-submit"].tap()
        XCTAssertTrue(app.staticTexts["Your response is very short. Submit anyway?"].waitForExistence(timeout: 3))
        app.buttons["Keep writing"].tap()
        XCTAssertTrue(editor.exists)
    }

    /// docs/07-ux-ui.md §3.12: Cut and Paste of the toolbar move text inside the editor; text copied in another app is
    /// neither read (no "Allow Paste" prompt) nor pasted.
    func test_theEditorPastesOnlyTextCutInIt() {
        UIPasteboard.general.string = "Copied in another app"
        let app = openToday("Email: Missing a Meeting")
        let editor = app.textViews["writing-editor"].waitToAppear(timeout: 10)
        editor.tap()
        editor.typeText("Hello Daniel")
        app.buttons["writing-paste"].tap()
        app.buttons["writing-cut"].tap()
        app.buttons["writing-paste"].tap()
        XCTAssertEqual(editor.value as? String, "Hello Daniel", "the text copied outside the editor is not pasted")
        XCTAssertFalse(hasAlert(app), "the app does not read the outside text")

        editor.typeKey("a", modifierFlags: .command)
        app.buttons["writing-cut"].tap()
        XCTAssertEqual(editor.value as? String ?? "", "", "Cut removes the selection")
        app.buttons["writing-paste"].tap()
        app.buttons["writing-paste"].tap()
        XCTAssertEqual(editor.value as? String, "Hello DanielHello Daniel", "Paste puts back what was cut")
        XCTAssertFalse(hasAlert(app))
    }

    /// The "Allow Paste" prompt of iOS.
    private func hasAlert(_ app: XCUIApplication) -> Bool {
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        return app.alerts.firstMatch.exists || springboard.alerts.firstMatch.exists
    }

    func test_AC_09_02_4_AC_11_03_2_AC_11_05_1_handInReviewAndAttempt2() {
        let app = openToday("Email: Missing a Meeting")
        let editor = app.textViews["writing-editor"].waitToAppear(timeout: 10)
        editor.tap()
        // Sentence by sentence: a long typeText on a busy CI simulator can drop characters.
        for sentence in email.split(separator: " ", omittingEmptySubsequences: false).chunked(into: 8) {
            editor.typeText(sentence.joined(separator: " ") + " ")
        }
        let count = app.staticTexts["writing-word-count"]
        let enough = NSPredicate(format: "label MATCHES %@", "Word count: (2[0-9]|3[0-9])")
        XCTAssertEqual(
            XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: enough, object: count)], timeout: 10),
            .completed,
        )
        app.buttons["writing-submit"].tap()
        app.staticTexts["rubric-score"].waitToAppear(timeout: 15)
        XCTAssertEqual(app.staticTexts["rubric-score"].label, "3.5")
        let comments = app.descendants(matching: .any)["writing-comments"]
        comments.scrollIntoView(in: app)
        XCTAssertTrue(app.element(containing: "Answer all three points of the task").exists)
        attachScreenshot(app, named: "writing-review")
        let revise = app.buttons["writing-revise"]
        revise.scrollIntoView(in: app)
        revise.tap()
        app.staticTexts["writing-title"].waitForLabel("Write an Email · Attempt 2")
        XCTAssertTrue(app.descendants(matching: .any)["writing-previous-comments"].exists)
        XCTAssertFalse(app.descendants(matching: .any)["writing-timer"].exists, "AC-11.05.1: no timer")
        attachScreenshot(app, named: "writing-attempt-2")
    }

    func test_AC_10_03_1_AC_10_02_3_interviewFromConsentToTheReview() {
        let app = openToday("Take an interview: Remote work", scale: 0.1)
        let start = app.buttons["speaking-start"].waitToAppear(timeout: 10)
        XCTAssertFalse(start.isEnabled, "AC-10.03.1: the voice consent comes first")
        app.descendants(matching: .any)["speaking-consent"].tap()
        app.buttons["speaking-mic-check"].tap()
        app.staticTexts["speaking-mic-result"].waitForLabel("We can hear you")
        attachScreenshot(app, named: "speaking-prepare")
        start.tap()
        app.staticTexts["speaking-stage"].waitForLabel("Recording", timeout: 15)
        XCTAssertFalse(app.buttons["Stop"].exists, "AC-10.01.4: no Stop button")
        XCTAssertTrue(app.staticTexts["speaking-progress"].label.hasPrefix("Question"))
        attachScreenshot(app, named: "speaking-recording")
        app.staticTexts["rubric-score"].waitToAppear(timeout: 60)
        XCTAssertEqual(app.staticTexts["rubric-score"].label, "3.5")
        attachScreenshot(app, named: "speaking-review-interview")
    }

    func test_AC_11_04_1_theListenAndRepeatReview() {
        let app = Launcher.launch(.withPlan, signedIn: true, arguments: Launcher.speech())
        app.openTab("Weeks")
        app.buttons["week-card-3"].waitToAppear().tap()
        let task = app.buttons["week-task-Listen and repeat: Campus gym"].waitToAppear()
        task.scrollIntoView(in: app)
        task.tap()
        app.staticTexts["rubric-score"].waitToAppear(timeout: 10)
        XCTAssertEqual(app.staticTexts["rubric-score"].label, "4")
        let sounds = app.descendants(matching: .any)["speaking-sounds"].waitToAppear()
        XCTAssertEqual(sounds.label, "Sounds to practice: /θ/")
        XCTAssertTrue(app.descendants(matching: .any)["speaking-row-1"].exists)
        attachScreenshot(app, named: "speaking-review")
    }

    func test_AC_17_01_1_theAnswerStreamsIntoTheChat() {
        let app = Launcher.launch(.withPlan, signedIn: true)
        app.buttons["tutor-fab"].waitToAppear().tap()
        let input = app.descendants(matching: .any)["chat-input"].waitToAppear()
        input.tap()
        input.typeText("When do I use the past simple?")
        app.buttons["chat-send"].tap()
        let answer = app.staticTexts["chat-answer"].waitToAppear(timeout: 10)
        let done = NSPredicate(format: "label CONTAINS %@", "I missed the meeting")
        XCTAssertEqual(
            XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: done, object: answer)], timeout: 10),
            .completed,
        )
        XCTAssertTrue(app.element(containing: "Looked at your recent mistakes").exists)
        attachScreenshot(app, named: "tutor-chat")
        app.buttons["chat-threads"].tap()
        app.buttons["Present perfect or past simple?"].waitToAppear().tap()
        XCTAssertTrue(app.element(containing: "When do I use the present perfect?").waitForExistence(timeout: 5))
    }

    func test_AC_17_01_2_theChatOpensWithTheContextOfTheReview() {
        let app = Launcher.launch(.withPlan, signedIn: true, arguments: Launcher.speech())
        app.openTab("Weeks")
        app.buttons["week-card-3"].waitToAppear().tap()
        let task = app.buttons["week-task-Listen and repeat: Campus gym"].waitToAppear()
        task.scrollIntoView(in: app)
        task.tap()
        let ask = app.buttons["speaking-ask-tutor"].waitToAppear(timeout: 10)
        ask.scrollIntoView(in: app)
        ask.tap()
        let chip = app.descendants(matching: .any)["chat-context"].waitToAppear()
        XCTAssertTrue(chip.element(containing: "Context: Listen and repeat: Campus gym").exists)
        app.buttons["chat-context-remove"].tap()
        XCTAssertFalse(chip.exists)
    }

    func test_AC_17_01_2_theContextOfAReviewStaysOnItsScreen() {
        let app = Launcher.launch(.withPlan, signedIn: true)
        app.buttons["home-review-card"].waitToAppear(timeout: 10).tap()
        app.descendants(matching: .any)["weekly-review"].waitToAppear()
        app.buttons["tutor-fab"].tap()
        let chip = app.descendants(matching: .any)["chat-context"].waitToAppear()
        XCTAssertTrue(chip.element(containing: "Context: Week 2 review").exists)
        app.buttons["tutor-close"].tap()
        app.openTab("Today")
        app.buttons["tutor-fab"].waitToAppear().tap()
        app.descendants(matching: .any)["chat-welcome"].waitToAppear()
        XCTAssertFalse(app.descendants(matching: .any)["chat-context"].exists)
    }

    func test_AC_05_02_2_AC_18_01_2_homeOpensTheWeekTwoReview() {
        let app = Launcher.launch(.withPlan, signedIn: true)
        let card = app.buttons["home-review-card"].waitToAppear(timeout: 10)
        XCTAssertTrue(card.label.contains("Your Week 2 review is ready"))
        card.tap()
        app.descendants(matching: .any)["weekly-review"].waitToAppear()
        XCTAssertEqual(app.staticTexts["weekly-done"].label, "14 of 16 tasks · 4 h 10 min")
        attachScreenshot(app, named: "weekly-review")
        let mistakes = app.descendants(matching: .any)["weekly-mistakes"]
        mistakes.scrollIntoView(in: app)
        XCTAssertTrue(app.element(containing: "Round-Up Unit 4: Past simple").exists)
    }
}

private extension Array {
    func chunked(into size: Int) -> [ArraySlice<Element>] {
        stride(from: 0, to: count, by: size).map { self[$0 ..< Swift.min($0 + size, count)] }
    }
}
