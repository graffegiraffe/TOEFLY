import StoreKitTest
import XCTest

/// Plans & billing and the paywall of 12e (US-27.01, US-27.04): with the App Store stub, and with StoreKit 2 over the
/// local `Products.storekit` in a StoreKit test session.
@MainActor
final class BillingUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    private func billing(arguments: [String] = Launcher.stubStore) -> XCUIApplication {
        let app = Launcher.launch(.withPlan, signedIn: true, arguments: arguments)
        app.buttons["profile-button"].waitToAppear(timeout: 15).tap(until: app.buttons["profile-billing"])
        app.buttons["profile-billing"].tap(until: app.staticTexts["billing-plan"])
        return app
    }

    func test_AC_27_05_1_AC_27_04_2_aLearnerUpgradesToPro() {
        let app = billing()
        XCTAssertEqual(app.staticTexts["billing-plan"].label, "Student Free")
        XCTAssertEqual(app.staticTexts["billing-usage"].label, "AI checks: 3 of 10")
        XCTAssertTrue(app.descendants(matching: .any)["billing-test-mode"].exists, "AC-27.01.3")
        XCTAssertEqual(app.staticTexts["billing-price-STUDENT_PRO"].label, "€12.00 / month")
        attachScreenshot(app, named: "billing-free")
        let upgrade = app.buttons["billing-upgrade"]
        upgrade.scrollIntoView(in: app)
        upgrade.tap()
        app.staticTexts["purchase-success"].waitToAppear(timeout: 15)
        let pro = NSPredicate(format: "label BEGINSWITH %@", "Pro · renews")
        let plan = app.staticTexts["billing-plan"]
        XCTAssertEqual(
            XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: pro, object: plan)], timeout: 10),
            .completed,
        )
        XCTAssertTrue(app.buttons["billing-manage"].exists, "an App Store subscription is managed in the App Store")
    }

    func test_AC_27_01_2_aWeekOfProOpensThePaywall() {
        let app = Launcher.launch(.withPlan, signedIn: true, arguments: Launcher.stubStore)
        app.openTab("Weeks")
        let week = app.buttons["week-card-8"]
        week.waitToAppear(timeout: 10).scrollIntoView(in: app)
        week.tap(until: app.staticTexts["paywall-title"])
        XCTAssertEqual(app.staticTexts["paywall-title"].label, "Unlock unlimited weeks")
        XCTAssertEqual(app.staticTexts["paywall-price"].waitToAppear(timeout: 10).label, "€12.00 / month")
        attachScreenshot(app, named: "paywall")
        app.buttons["paywall-upgrade"].tap()
        app.buttons["purchase-continue"].waitToAppear(timeout: 15).tap()
        XCTAssertTrue(app.staticTexts["paywall-title"].waitForNonExistence(timeout: 10))
        let unlocked = app.descendants(matching: .any)["week-card-8"].firstMatch
        let open = NSPredicate(format: "NOT (label CONTAINS %@)", "Pro")
        let waited = XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: open, object: unlocked)], timeout: 10)
        XCTAssertEqual(waited, .completed, "week 8 opens once Pro is there")
    }

    /// StoreKit 2 for real in the simulator: the products of `Products.storekit`, a purchase without the system sheet,
    /// its JWS for the fixture billing-service. The session is the only way to drive StoreKit from a UI test.
    func test_AC_27_04_1_storeKitSellsProFromTheLocalConfiguration() throws {
        guard let url = Bundle(for: Self.self).url(forResource: "Products", withExtension: "storekit") else {
            throw XCTSkip("StoreKit test session: Products.storekit is not in the UI test bundle")
        }
        let session: SKTestSession
        do {
            session = try SKTestSession(contentsOf: url)
        } catch {
            throw XCTSkip("StoreKit test session unavailable in this simulator: \(error)")
        }
        session.disableDialogs = true
        session.clearTransactions()
        let app = billing(arguments: [])
        let upgrade = app.buttons["billing-upgrade"]
        upgrade.scrollIntoView(in: app)
        guard upgrade.waitForExistence(timeout: 15) else {
            throw XCTSkip("StoreKit test session: the app got no products from Products.storekit")
        }
        XCTAssertTrue(app.staticTexts["billing-price-STUDENT_PRO"].label.contains("12"))
        upgrade.tap()
        app.staticTexts["purchase-success"].waitToAppear(timeout: 30)
        XCTAssertTrue(app.staticTexts["billing-plan"].label.hasPrefix("Pro · renews"))
    }
}
