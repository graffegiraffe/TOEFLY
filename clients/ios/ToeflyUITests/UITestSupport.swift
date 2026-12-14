import XCTest

/// Launches the app on the in-memory fixtures (no Keycloak, no api-gateway), see `AppEnvironment`.
@MainActor
enum Launcher {
    enum Scenario: String {
        case newStudent = "new-student"
        case midOnboarding = "mid-onboarding"
        case onboarded
        case withPlan = "with-plan"
        case behind
        /// A mock exam left in Listening three minutes ago (phase 12d).
        case examInProgress = "exam-in-progress"
    }

    /// The silent microphone and prompts of the simulator with shorter recording windows (phase 12c).
    static func speech(scale: Double = 0.02) -> [String] {
        ["-stubSpeech", "-speechTimeScale", String(scale)]
    }

    /// The theme of the next launches. The app takes it from `-appearance`: `XCUIDevice.appearance` does not reach
    /// the simulator of CI, and switching it under a running app made the next launch fail to terminate it.
    static var appearance: XCUIDevice.Appearance = .light

    /// Content size categories: AX3 is the largest size the layouts are checked at (phase 12 DoD).
    static let ax3 = "UICTContentSizeCategoryAccessibilityXL"
    /// AX5, the largest size, for the views that wrap their labels (docs/07-ux-ui.md §3.1).
    static let ax5 = "UICTContentSizeCategoryAccessibilityXXXL"

    @discardableResult
    static func launch(
        _ scenario: Scenario,
        signedIn: Bool = false,
        arguments: [String] = [],
        contentSize: String? = nil,
    ) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-fixtures", scenario.rawValue] + (signedIn ? ["-signedIn"] : []) + arguments
        app.launchArguments += ["-appearance", appearance == .dark ? "dark" : "light"]
        if let contentSize {
            app.launchArguments += ["-UIPreferredContentSizeCategoryName", contentSize]
        }
        app.launch()
        return app
    }
}

extension XCUIElement {
    /// The RGBA colours of one screenshot of the element at points measured from its top-left corner.
    func colors(at points: [CGPoint]) -> [[Int]] {
        let image = screenshot().image
        guard let cgImage = image.cgImage else { return [] }
        return points.map { point in
            var pixel = [UInt8](repeating: 0, count: 4)
            let x = Int(point.x * image.scale)
            let y = Int(point.y * image.scale)
            pixel.withUnsafeMutableBytes { bytes in
                let context = CGContext(
                    data: bytes.baseAddress, width: 1, height: 1, bitsPerComponent: 8, bytesPerRow: 4,
                    space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue,
                )
                // Core Graphics counts rows from the bottom: shift the image so that the pixel lands on (0, 0).
                let size = CGSize(width: cgImage.width, height: cgImage.height)
                context?.draw(cgImage, in: CGRect(origin: CGPoint(x: -x, y: y + 1 - cgImage.height), size: size))
            }
            return pixel.map(Int.init)
        }
    }

    /// Waits for the element and fails the test with its description when it does not appear.
    @discardableResult
    func waitToAppear(timeout: TimeInterval = 5, file: StaticString = #filePath, line: UInt = #line) -> XCUIElement {
        XCTAssertTrue(waitForExistence(timeout: timeout), "\(self) did not appear", file: file, line: line)
        return self
    }

    /// The first element whose label contains the text (combined accessibility elements have longer labels).
    func element(containing text: String) -> XCUIElement {
        descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", text)).firstMatch
    }

    /// Waits until the label of the element equals the text.
    @discardableResult
    func waitForLabel(_ text: String, timeout: TimeInterval = 10, file: StaticString = #filePath, line: UInt = #line)
        -> XCUIElement {
        let matched = NSPredicate(format: "label == %@", text)
        let expectation = XCTNSPredicateExpectation(predicate: matched, object: self)
        XCTAssertEqual(
            XCTWaiter.wait(for: [expectation], timeout: timeout),
            .completed,
            "\(self) never read \(text)",
            file: file,
            line: line,
        )
        return self
    }

    /// Taps and waits for `next`; a tap lost while the app is still animating is repeated once.
    func tap(until next: XCUIElement, timeout: TimeInterval = 10, file: StaticString = #filePath, line: UInt = #line) {
        tap()
        if !next.waitForExistence(timeout: timeout), exists {
            tap()
        }
        next.waitToAppear(timeout: timeout, file: file, line: line)
    }

    /// Scrolls the nearest scroll view until the element is hittable.
    func scrollIntoView(in app: XCUIApplication, maxSwipes: Int = 8) {
        var swipes = 0
        while !isHittable, swipes < maxSwipes {
            app.swipeUp()
            swipes += 1
        }
    }
}

extension XCUIApplication {
    /// Opens a tab and checks that it is selected: a tap during the launch animation can be lost.
    func openTab(_ title: String, file: StaticString = #filePath, line: UInt = #line) {
        let tab = tabBars.firstMatch.buttons[title].waitToAppear(file: file, line: line)
        let selected = NSPredicate(format: "isSelected == true")
        for _ in 0 ..< 3 where !tab.isSelected {
            tab.tap()
            _ = XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: selected, object: tab)], timeout: 2)
        }
    }
}

@MainActor
extension XCTestCase {
    /// Saves a screenshot in the result bundle for the PR (light and dark, docs/12 phase 12 DoD).
    func attachScreenshot(_ app: XCUIApplication, named name: String) {
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
