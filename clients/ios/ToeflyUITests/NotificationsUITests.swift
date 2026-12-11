import XCTest

/// Notifications of 12e on the fixture backend: the bell and the center, the settings of the channels, and a push sent
/// with `xcrun simctl push` that opens its screen (US-19.05, US-19.07, US-19.08).
@MainActor
final class NotificationsUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    func test_AC_19_08_1_AC_19_05_3_theCenterOpensTheWeekOfANotification() {
        let app = Launcher.launch(.withPlan, signedIn: true)
        app.openTab("Today")
        let bell = app.buttons["notifications-bell"].waitToAppear(timeout: 15)
        bell.waitForLabel("Notifications, 2 unread")
        bell.tap(until: app.buttons["notification-WEEK_PUBLISHED"])
        let day = app.staticTexts["notifications-day"].firstMatch.waitToAppear()
        // The fixture feed is hours old: after midnight of the runner its first day is Yesterday.
        XCTAssertTrue(["TODAY", "YESTERDAY"].contains(day.label.uppercased()), "the feed by day: \(day.label)")
        attachScreenshot(app, named: "notifications")
        app.buttons["notification-WEEK_PUBLISHED"].tap()
        app.staticTexts["week-title"].waitToAppear(timeout: 15)
        XCTAssertTrue(app.staticTexts["week-title"].label.contains("Week 3"))
        app.openTab("Today")
        app.buttons["notifications-bell"].waitForLabel("Notifications, 1 unread")
        app.buttons["notifications-bell"].tap(until: app.buttons["notifications-read-all"])
        app.buttons["notifications-read-all"].tap()
        XCTAssertTrue(app.buttons["notifications-read-all"].waitForNonExistence(timeout: 10))
    }

    func test_AC_19_05_3_aToeflyLinkOpensTheWeek() throws {
        let app = Launcher.launch(.withPlan, signedIn: true)
        app.staticTexts["home-greeting"].waitToAppear(timeout: 15)
        let link = try XCTUnwrap(URL(string: "toefly://weeks/3"))
        app.open(link)
        app.staticTexts["week-title"].waitToAppear(timeout: 15)
        XCTAssertTrue(app.staticTexts["week-title"].label.contains("Week 3"))
    }

    func test_AC_19_07_1_aChannelOfATypeIsSwitchedOff() {
        let app = Launcher.launch(.withPlan, signedIn: true)
        app.buttons["profile-button"].waitToAppear(timeout: 15).tap(until: app.buttons["profile-settings"])
        app.buttons["profile-settings"].tap(until: app.buttons["settings-notifications"])
        app.buttons["settings-notifications"].tap(until: app.switches["settings-channel-DAILY_REMINDER-push"])
        let push = app.switches["settings-channel-DAILY_REMINDER-push"]
        XCTAssertEqual(push.value as? String, "1")
        let control = push.switches.firstMatch
        (control.exists ? control : push).tap()
        XCTAssertEqual(app.staticTexts["settings-message"].waitToAppear(timeout: 10).label, "Saved")
        XCTAssertEqual(push.value as? String, "0")
    }

    func test_AC_19_05_3_theTutorOpensTheDraftOfANotification() {
        let app = Launcher.launch(.tutor, signedIn: true)
        app.buttons["notifications-bell"].waitToAppear(timeout: 15)
            .tap(until: app.buttons["notification-WEEK_AWAITING_APPROVAL"])
        app.buttons["notification-WEEK_AWAITING_APPROVAL"].tap()
        app.staticTexts["tutor-week-title"].waitToAppear(timeout: 15)
        XCTAssertTrue(app.staticTexts["tutor-week-title"].label.contains("Week 4"))
    }

    /// The payload of the demo push adapter of notification-service, pushed with `xcrun simctl push` by
    /// `scripts/push-relay.py` (started by ci-ios; on a Mac start it by hand). Without the relay the test is skipped.
    func test_AC_19_05_3_aSimctlPushOpensItsScreen() throws {
        let app = Launcher.launch(.withPlan, signedIn: true, arguments: ["-systemNotifications"])
        app.buttons["profile-button"].waitToAppear(timeout: 15).tap(until: app.buttons["profile-settings"])
        app.buttons["profile-settings"].tap(until: app.buttons["settings-notifications"])
        app.buttons["settings-notifications"].tap(until: app.switches["settings-channel-DAILY_REMINDER-push"])
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        let allow = app.buttons["settings-allow-notifications"]
        if allow.waitForExistence(timeout: 5) {
            allow.tap()
            let system = springboard.alerts.buttons["Allow"].firstMatch
            if system.waitForExistence(timeout: 10) {
                system.tap()
            }
        }
        XCUIDevice.shared.press(.home)
        let file: URL
        do {
            file = try writePush(title: "Week 3 is ready", link: "/weeks/3")
        } catch {
            throw XCTSkip("simctl push relay: the UI test cannot write /tmp/toefly-push here (\(error))")
        }
        let sent = file.deletingPathExtension().appendingPathExtension("sent")
        let relayed = NSPredicate { _, _ in FileManager.default.fileExists(atPath: sent.path) }
        // `xcrun simctl push` can take long on a busy CI simulator; the relay renames the file once it is done.
        guard XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: relayed, object: nil)], timeout: 60)
            == .completed else {
            throw XCTSkip("simctl push relay is not running: start clients/ios/scripts/push-relay.py on the Mac")
        }
        let banner = springboard.descendants(matching: .any)
            .matching(NSPredicate(format: "label CONTAINS %@", "Week 3 is ready")).firstMatch
        XCTAssertTrue(banner.waitForExistence(timeout: 20), "the banner of the push")
        attachScreenshot(springboard, named: "push-banner")
        banner.tap()
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 15))
        app.staticTexts["week-title"].waitToAppear(timeout: 15)
        XCTAssertTrue(app.staticTexts["week-title"].label.contains("Week 3"))
    }

    /// An `.apns` file like `ApnsFileAdapter` writes, named after the simulator for the relay.
    private func writePush(title: String, link: String) throws -> URL {
        let folder = URL(fileURLWithPath: "/tmp/toefly-push")
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let udid = ProcessInfo.processInfo.environment["SIMULATOR_UDID"] ?? "booted"
        let payload: [String: Any] = [
            "Simulator Target Bundle": "app.toefly.ios",
            "aps": [
                "alert": ["title": title, "body": "Your plan for this week is waiting."],
                "sound": "default",
                "category": "WEEK_PUBLISHED",
                "thread-id": "WEEK_PUBLISHED",
            ],
            "deepLink": link,
            "notificationId": "0193a5b0-7c1e-7a10-9d2e-6f4b8c1a6a11",
            "type": "WEEK_PUBLISHED",
            "deviceTokens": ["simulator-ui-test"],
        ]
        let file = folder.appendingPathComponent("\(udid).\(UUID().uuidString).apns")
        try JSONSerialization.data(withJSONObject: payload).write(to: file)
        return file
    }
}
