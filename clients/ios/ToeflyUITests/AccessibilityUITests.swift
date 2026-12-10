import XCTest

/// Phase 12 DoD: VoiceOver labels on every interactive element, Dynamic Type up to AX3 without clipping, and
/// screenshots of every screen in the light and dark themes for the PR.
@MainActor
final class AccessibilityUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = true
    }

    override func tearDown() async throws {
        // The other tests expect the light theme.
        await MainActor.run { Launcher.appearance = .light }
    }

    /// Every button, switch and tab has a non-empty accessibility label.
    private func assertLabels(_ app: XCUIApplication, screen: String) {
        let queries = [app.buttons, app.switches, app.tabBars.buttons]
        for query in queries {
            for element in query.allElementsBoundByIndex where element.exists && element.isHittable {
                XCTAssertFalse(
                    element.label.trimmingCharacters(in: .whitespaces).isEmpty,
                    "\(screen): \(element.debugDescription)",
                )
            }
        }
    }

    /// Xcode's accessibility audit: descriptions, hit regions and clipped text. The `.dynamicType` audit is left
    /// out on purpose: the app caps text at AX3 (the DoD limit), which the audit reports as "partially unsupported";
    /// AX3 itself is checked for clipping by `test_dynamicTypeAX3WithoutClipping`.
    private func audit(_ app: XCUIApplication, screen: String) {
        let interactive: Set<XCUIElement.ElementType> = [.button, .switch, .toggle, .link, .textField, .slider]
        let keyboard = app.keyboards.firstMatch
        let keyboardFrame = keyboard.exists ? keyboard.frame : .null
        do {
            try app.performAccessibilityAudit(for: [.sufficientElementDescription, .hitRegion, .textClipped]) { issue in
                // System-drawn controls (the date picker grid, the tab bar, the keyboard and its suggestions) are
                // Apple's; only TOEFLY views are judged.
                let element = issue.element
                let systemOwned = element == nil || element?.elementType == .datePicker
                    || element?.elementType == .tabBar || element?.identifier.hasPrefix("_") == true
                    || keyboardFrame.intersects(element?.frame ?? .null)
                // Hit regions matter only for controls; progress bars and labels are not tapped.
                let notTappable = issue.auditType == .hitRegion && !interactive.contains(element?.elementType ?? .other)
                if systemOwned || notTappable {
                    return true
                }
                XCTFail("\(screen): \(issue.compactDescription) — \(element?.debugDescription ?? "no element")")
                return true
            }
        } catch {
            XCTFail("\(screen): audit failed \(error)")
        }
    }

    /// Sets the theme of the next launches and returns the suffix of the screenshot names.
    private func theme(_ appearance: XCUIDevice.Appearance, contentSize: String?) -> String {
        Launcher.appearance = appearance
        return (appearance == .dark ? "dark" : "light") + (contentSize == nil ? "" : "-ax3")
    }

    /// Welcome, onboarding, Home with the tutor sheet, the review and the cloze player of phase 12b, and Home before
    /// the diagnostic.
    private func screens(appearance: XCUIDevice.Appearance, contentSize: String? = nil, check: Bool) {
        let suffix = theme(appearance, contentSize: contentSize)

        let welcome = Launcher.launch(.newStudent, contentSize: contentSize)
        welcome.buttons["get-started"].waitToAppear()
        attachScreenshot(welcome, named: "welcome-\(suffix)")
        if check {
            assertLabels(welcome, screen: "Welcome")
            audit(welcome, screen: "Welcome")
        }

        let onboarding = Launcher.launch(.newStudent, signedIn: true, contentSize: contentSize)
        onboarding.staticTexts["onboarding-step"].waitToAppear()
        attachScreenshot(onboarding, named: "onboarding-\(suffix)")
        if check {
            assertLabels(onboarding, screen: "Onboarding")
            audit(onboarding, screen: "Onboarding")
        }

        let home = Launcher.launch(.withPlan, signedIn: true, contentSize: contentSize)
        home.staticTexts["home-greeting"].waitToAppear()
        _ = home.otherElements["home-today"].waitForExistence(timeout: 5)
        attachScreenshot(home, named: "home-\(suffix)")
        if check {
            assertLabels(home, screen: "Home")
            audit(home, screen: "Home")
        }
        home.buttons["tutor-fab"].tap()
        _ = home.staticTexts["Toefly Tutor"].waitForExistence(timeout: 3)
        attachScreenshot(home, named: "tutor-\(suffix)")

        reviewScreens(contentSize: contentSize, suffix: suffix, check: check)

        let diagnostic = Launcher.launch(.onboarded, signedIn: true, contentSize: contentSize)
        diagnostic.otherElements["home-diagnostic"].waitToAppear()
        attachScreenshot(diagnostic, named: "home-diagnostic-\(suffix)")
    }

    /// Phase 12b: Today, Weeks, the week page, a section and the Listening player.
    private func weekScreens(appearance: XCUIDevice.Appearance, contentSize: String? = nil, check: Bool) {
        let suffix = theme(appearance, contentSize: contentSize)
        // After the audits the simulator is slow and a tap during an animation can be lost: every step taps and
        // checks the next screen (`tap(until:)`).
        let study = Launcher.launch(.withPlan, signedIn: true, contentSize: contentSize)
        study.openTab("Today")
        study.otherElements["today-tasks"].waitToAppear()
        capture(study, "today", suffix: suffix, run: check)
        study.openTab("Weeks")
        let weekCard = study.buttons["week-card-3"].waitToAppear(timeout: 10)
        capture(study, "weeks", suffix: suffix, run: check)
        weekCard.tap(until: study.staticTexts["week-title"])
        capture(study, "week", suffix: suffix, run: check)
        let card = study.buttons["section-card-listening"]
        card.scrollIntoView(in: study)
        attachScreenshot(study, named: "week-sections-\(suffix)")
        card.tap(until: study.navigationBars["Listening · Week 3"])
        capture(study, "section", suffix: suffix, run: check)
        let talk = study.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Academic talk: Biology"))
            .firstMatch.waitToAppear(timeout: 10)
        talk.scrollIntoView(in: study)
        let exit = study.buttons["player-exit"]
        talk.tap(until: exit)
        _ = study.staticTexts["Question 2 of 3"].waitForExistence(timeout: 10)
        capture(study, "player-listening", suffix: suffix, run: check)
        exit.tap()
    }

    /// Phase 12b: the review of a closed task and the cloze player.
    private func reviewScreens(contentSize: String?, suffix: String, check: Bool) {
        let review = Launcher.launch(.withPlan, signedIn: true, contentSize: contentSize)
        review.openTab("Weeks")
        let done = review.buttons["week-task-Daily life: Campus Gym Email"]
        review.buttons["week-card-3"].waitToAppear(timeout: 10).tap(until: done)
        done.scrollIntoView(in: review)
        done.tap(until: review.staticTexts["review-score"], timeout: 15)
        capture(review, "review", suffix: suffix, run: check)

        let player = Launcher.launch(.withPlan, signedIn: true, contentSize: contentSize)
        player.openTab("Today")
        player.buttons["today-start"].waitToAppear(timeout: 10).tap(until: player.textFields["gap-1"])
        capture(player, "player-cloze", suffix: suffix, run: check)
    }

    /// Phase 12c: the Writing editor and review, Speaking, the tutor chat and the weekly review.
    private func learningScreens(contentSize: String?, suffix: String, check: Bool) {
        let writing = Launcher.launch(.withPlan, signedIn: true, arguments: Launcher.speech(), contentSize: contentSize)
        writing.openTab("Today")
        let email = writing.buttons["today-task-Email: Missing a Meeting"]
        email.scrollIntoView(in: writing)
        email.tap()
        let editor = writing.textViews["writing-editor"].waitToAppear(timeout: 10)
        capture(writing, "writing-editor", suffix: suffix, run: check)
        editor.tap()
        editor.typeText("Hi Daniel, I miss the meeting.")
        let submit = writing.buttons["writing-submit"]
        submit.tap()
        // The alert lists its buttons twice in the iOS 26 tree; the first match is the one on screen.
        writing.alerts.firstMatch.buttons["Submit anyway"].firstMatch.waitToAppear().tap()
        writing.staticTexts["rubric-score"].waitToAppear(timeout: 15)
        capture(writing, "writing-review", suffix: suffix, run: check)

        let speaking = Launcher.launch(
            .withPlan,
            signedIn: true,
            arguments: Launcher.speech(),
            contentSize: contentSize,
        )
        speaking.openTab("Today")
        let interview = speaking.buttons["today-task-Take an interview: Remote work"]
        interview.scrollIntoView(in: speaking)
        interview.tap()
        speaking.buttons["speaking-start"].waitToAppear(timeout: 10)
        capture(speaking, "speaking-prepare", suffix: suffix, run: check)

        let review = Launcher.launch(.withPlan, signedIn: true, arguments: Launcher.speech(), contentSize: contentSize)
        review.openTab("Weeks")
        review.buttons["week-card-3"].waitToAppear(timeout: 10).tap()
        let done = review.buttons["week-task-Listen and repeat: Campus gym"].waitToAppear()
        done.scrollIntoView(in: review)
        done.tap()
        review.staticTexts["rubric-score"].waitToAppear(timeout: 10)
        capture(review, "speaking-review", suffix: suffix, run: check)

        let home = Launcher.launch(.withPlan, signedIn: true, contentSize: contentSize)
        home.buttons["home-review-card"].waitToAppear(timeout: 10).tap()
        home.descendants(matching: .any)["weekly-review"].waitToAppear()
        capture(home, "weekly-review", suffix: suffix, run: check)
        home.buttons["tutor-fab"].waitToAppear().tap()
        let input = home.descendants(matching: .any)["chat-input"].waitToAppear()
        input.tap()
        input.typeText("When do I use the past simple?")
        home.buttons["chat-send"].tap()
        home.staticTexts["chat-answer"].waitToAppear(timeout: 10)
        _ = home.keyboards.firstMatch.waitForNonExistence(timeout: 5)
        capture(home, "tutor-chat", suffix: suffix, run: check)
    }

    /// Phase 12d: the diagnostic and the mock exam, the dictionary, a Collins unit, a word card and the review.
    private func studyScreens(contentSize: String?, suffix: String) {
        let diagnostic = Launcher.launch(.onboarded, signedIn: true, contentSize: contentSize)
        diagnostic.buttons["home-start-diagnostic"].waitToAppear(timeout: 10)
            .tap(until: diagnostic.buttons["exam-start"])
        capture(diagnostic, "diagnostic-intro", suffix: suffix, run: true)
        diagnostic.buttons["exam-start"].tap(until: diagnostic.staticTexts["exam-title"])
        capture(diagnostic, "exam-runner", suffix: suffix, run: true)

        let resumed = Launcher.launch(.examInProgress, signedIn: true, contentSize: contentSize)
        resumed.staticTexts["exam-title"].waitToAppear(timeout: 15)
        capture(resumed, "exam-listening", suffix: suffix, run: true)

        let library = Launcher.launch(.withPlan, signedIn: true, contentSize: contentSize)
        library.openTab("Library")
        library.buttons["library-mock-exams"].waitToAppear(timeout: 10)
        capture(library, "library", suffix: suffix, run: true)
        library.buttons["library-mock-exams"].tap(until: library.buttons["exam-result-row"])
        capture(library, "exam-list", suffix: suffix, run: true)
        library.buttons["exam-result-row"].firstMatch.tap(until: library.staticTexts["result-title"])
        capture(library, "exam-result", suffix: suffix, run: true)

        let words = Launcher.launch(.withPlan, signedIn: true, contentSize: contentSize)
        words.openTab("Library")
        words.buttons["library-vocabulary"].waitToAppear(timeout: 10).tap(until: words.buttons["word-sustain"])
        capture(words, "vocabulary", suffix: suffix, run: true)
        words.buttons["word-sustain"].tap(until: words.staticTexts["word-lemma"])
        capture(words, "word-detail", suffix: suffix, run: true)

        let review = Launcher.launch(.withPlan, signedIn: true, contentSize: contentSize)
        review.openTab("Today")
        let start = review.buttons["today-vocabulary-review"].waitToAppear(timeout: 10)
        start.scrollIntoView(in: review)
        capture(review, "today-vocabulary", suffix: suffix, run: false)
        start.tap(until: review.buttons["review-show"])
        capture(review, "review-front", suffix: suffix, run: true)
        review.buttons["review-show"].tap(until: review.buttons["review-grade-good"])
        capture(review, "review-back", suffix: suffix, run: true)
    }

    private func capture(_ app: XCUIApplication, _ name: String, suffix: String, run: Bool) {
        attachScreenshot(app, named: "\(name)-\(suffix)")
        if run {
            assertLabels(app, screen: name)
            audit(app, screen: name)
        }
    }

    // Each test stays within the five minutes CI allows (`-default-test-execution-time-allowance 300`): with the
    // week screens in the same test the dark audit took about 330 s, and XCTest stopped it as hung.

    func test_lightThemeLabelsAndAudit() {
        screens(appearance: .light, check: true)
    }

    func test_lightThemeWeekLabelsAndAudit() {
        weekScreens(appearance: .light, check: true)
    }

    func test_darkThemeLabelsAndAudit() {
        screens(appearance: .dark, check: true)
    }

    func test_darkThemeWeekLabelsAndAudit() {
        weekScreens(appearance: .dark, check: true)
    }

    func test_dynamicTypeAX3WithoutClipping() {
        screens(appearance: .light, contentSize: Launcher.ax3, check: true)
    }

    func test_dynamicTypeAX3WeekWithoutClipping() {
        weekScreens(appearance: .light, contentSize: Launcher.ax3, check: true)
    }

    // Phase 12c in tests of their own: each takes about three minutes.

    private func learning(appearance: XCUIDevice.Appearance, contentSize: String? = nil) {
        let suffix = theme(appearance, contentSize: contentSize)
        learningScreens(contentSize: contentSize, suffix: suffix, check: true)
    }

    func test_learningLightThemeLabelsAndAudit() {
        learning(appearance: .light)
    }

    func test_learningDarkThemeLabelsAndAudit() {
        learning(appearance: .dark)
    }

    func test_learningDynamicTypeAX3WithoutClipping() {
        learning(appearance: .light, contentSize: Launcher.ax3)
    }

    /// At AX5 the first suggestion wraps to three lines. A capsule as tall as that rounds off the ends of the first
    /// line and cut them; the button background must reach the line next to its padding (docs/07-ux-ui.md §3.1).
    func test_dynamicTypeAX5TutorSuggestionsWithoutClipping() {
        Launcher.appearance = .light
        let app = Launcher.launch(.withPlan, signedIn: true, contentSize: Launcher.ax5)
        app.buttons["tutor-fab"].waitToAppear(timeout: 10).tap()
        let chip = app.buttons["What should I focus on this week?"].waitToAppear()
        chip.scrollIntoView(in: app)
        capture(app, "tutor-welcome", suffix: "light-ax5", run: true)
        let width = chip.frame.width
        // The top edge in the middle, then the corner of the first line above its letters, 20 pt from the right.
        let colors = chip.colors(at: [CGPoint(x: width / 2, y: 3), CGPoint(x: width - 20, y: 12)])
        XCTAssertEqual(colors.count, 2)
        let difference = zip(colors[0], colors[1]).map { abs($0 - $1) }.max() ?? .max
        XCTAssertLessThanOrEqual(difference, 4, "the background stops short of the first line: \(colors)")
    }

    // Phase 12d in tests of their own, like 12c.

    private func study(appearance: XCUIDevice.Appearance, contentSize: String? = nil) {
        Launcher.appearance = appearance
        let suffix = (appearance == .dark ? "dark" : "light") + (contentSize == nil ? "" : "-ax3")
        studyScreens(contentSize: contentSize, suffix: suffix)
    }

    func test_examsAndVocabularyLightThemeLabelsAndAudit() {
        study(appearance: .light)
    }

    func test_examsAndVocabularyDarkThemeLabelsAndAudit() {
        study(appearance: .dark)
    }

    func test_examsAndVocabularyDynamicTypeAX3WithoutClipping() {
        study(appearance: .light, contentSize: Launcher.ax3)
    }
}
