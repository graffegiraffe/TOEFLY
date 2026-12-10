import XCTest

/// EP-15 in 12d: the dictionary, Collins units, word cards from a reading text and the FSRS review on the fixture
/// backend.
@MainActor
final class VocabularyUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    private func openVocabulary() -> XCUIApplication {
        let app = Launcher.launch(.withPlan, signedIn: true)
        app.openTab("Library")
        app.buttons["library-vocabulary"].waitToAppear(timeout: 10).tap(until: app.buttons["word-sustain"])
        return app
    }

    func test_AC_15_06_1_theDictionaryWithItsFilters() {
        let app = openVocabulary()
        XCTAssertEqual(app.staticTexts["vocabulary-total"].label, "6 words")
        XCTAssertTrue(app.buttons["vocabulary-review"].exists, "Review 3 words")
        attachScreenshot(app, named: "vocabulary")
        app.buttons["vocabulary-filter-due"].tap()
        app.staticTexts["vocabulary-total"].waitForLabel("3 words")
        XCTAssertTrue(app.buttons["word-habitat"].exists)
        XCTAssertFalse(app.buttons["word-sustain"].exists)
        app.buttons["vocabulary-filter-learned"].tap()
        app.staticTexts["vocabulary-total"].waitForLabel("1 word")
        XCTAssertTrue(app.buttons["word-organism"].exists)
    }

    func test_AC_15_04_1_AC_15_04_2_aCollinsUnitAddsItsMissingWords() {
        let app = openVocabulary()
        app.buttons["vocabulary-filter-units"].tap()
        app.buttons["word-set-3"].waitToAppear().tap(until: app.buttons["word-set-enroll"])
        XCTAssertTrue(app.staticTexts["habitat"].exists)
        XCTAssertEqual(app.buttons["word-set-enroll"].label, "Add 3 words to my dictionary")
        attachScreenshot(app, named: "word-set")
        app.buttons["word-set-enroll"].tap()
        app.descendants(matching: .any)["word-set-message"].waitToAppear()
        XCTAssertTrue(app.element(containing: "Added 3 words to your dictionary").exists)
        XCTAssertFalse(app.buttons["word-set-enroll"].exists)
    }

    func test_AC_15_06_2_aWordCanBeSuspendedAndDeleted() {
        let app = openVocabulary()
        app.buttons["word-sustain"].tap(until: app.staticTexts["word-lemma"])
        XCTAssertTrue(app.element(containing: "поддерживать").exists)
        attachScreenshot(app, named: "word-detail")
        app.buttons["word-suspend"].tap()
        app.element(containing: "Suspended").waitToAppear()
        app.buttons["word-delete"].scrollIntoView(in: app)
        app.buttons["word-delete"].tap()
        app.alerts.firstMatch.buttons["Delete"].firstMatch.waitToAppear().tap()
        XCTAssertTrue(app.staticTexts["word-lemma"].waitForNonExistence(timeout: 10))
    }

    func test_AC_15_03_1_AC_15_03_5_aReviewWithTheButtonsAndASwipe() {
        let app = Launcher.launch(.withPlan, signedIn: true)
        app.openTab("Today")
        let review = app.buttons["today-vocabulary-review"]
        review.waitToAppear(timeout: 10).scrollIntoView(in: app)
        review.tap(until: app.staticTexts["review-progress"])
        app.staticTexts["review-progress"].waitForLabel("1 of 3")
        attachScreenshot(app, named: "review-front")
        app.buttons["review-show"].tap()
        let again = app.buttons["review-grade-again"].waitToAppear()
        XCTAssertTrue(app.element(containing: "1m").exists, "the interval under Again")
        attachScreenshot(app, named: "review-back")
        again.tap()
        app.staticTexts["review-progress"].waitForLabel("2 of 3")
        app.buttons["review-show"].waitToAppear().tap()
        // A swipe to the right is Good (docs/07 §5.14).
        app.descendants(matching: .any)["review-card"].firstMatch.swipeRight()
        app.staticTexts["review-progress"].waitForLabel("3 of 3")
        for _ in 0 ..< 3 where !app.staticTexts["review-summary"].exists {
            app.buttons["review-show"].waitToAppear().tap()
            app.buttons["review-grade-good"].waitToAppear().tap()
            _ = app.staticTexts["review-summary"].waitForExistence(timeout: 3)
        }
        app.staticTexts["review-summary"].waitForLabel("3 reviewed · next in 6 h")
    }

    func test_AC_15_01_1_AC_15_02_2_aWordOfTheReadingTextAndTheKeyWords() {
        let app = Launcher.launch(.withPlan, signedIn: true)
        app.openTab("Weeks")
        let done = app.buttons["week-task-Daily life: Campus Gym Email"]
        app.buttons["week-card-3"].waitToAppear(timeout: 10).tap(until: done)
        done.scrollIntoView(in: app)
        done.tap(until: app.descendants(matching: .any)["reading-text"])
        app.links["gym"].firstMatch.tap(until: app.descendants(matching: .any)["word-card"])
        app.staticTexts["word-card-lemma"].waitForLabel("gym")
        app.buttons["word-card-save"].tap()
        app.descendants(matching: .any)["word-card-saved"].waitToAppear()
        attachScreenshot(app, named: "word-card")
        app.buttons["word-card-close"].tap()
        let addAll = app.buttons["key-words-add-all"]
        addAll.scrollIntoView(in: app)
        addAll.tap()
        app.descendants(matching: .any)["key-words-added"].waitToAppear()
        XCTAssertTrue(app.element(containing: "Added 3 words to your dictionary").exists)
    }
}
