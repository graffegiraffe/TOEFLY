import XCTest

/// The checks of the phase 12 DoD shared by the accessibility tests of 12e: every control has a VoiceOver label, and
/// Xcode's audit finds no missing description, small hit region or clipped text on TOEFLY views.
@MainActor
extension XCTestCase {
    func assertInteractiveLabels(_ app: XCUIApplication, screen: String) {
        // On iOS 26 a SwiftUI Toggle is a labelled switch with the bare UISwitch inside it, labelled on the outside.
        let labelledSwitches = app.switches.allElementsBoundByIndex
            .filter { $0.exists && !$0.label.trimmingCharacters(in: .whitespaces).isEmpty }
            .map(\.frame)
        for query in [app.buttons, app.switches, app.tabBars.buttons] {
            for element in query.allElementsBoundByIndex where element.exists && element.isHittable {
                if element.elementType == .switch,
                   // By the centre: the bare switch sticks out of the toggle's frame by a couple of points.
                   labelledSwitches.contains(where: {
                       $0 != element.frame && $0.contains(CGPoint(x: element.frame.midX, y: element.frame.midY))
                   }) {
                    continue
                }
                XCTAssertFalse(
                    element.label.trimmingCharacters(in: .whitespaces).isEmpty,
                    "\(screen): \(element.debugDescription)",
                )
            }
        }
    }

    /// The `.dynamicType` audit is left out on purpose, as in `AccessibilityUITests`: the app caps text at AX3.
    func auditAccessibility(_ app: XCUIApplication, screen: String) {
        let interactive: Set<XCUIElement.ElementType> = [.button, .switch, .toggle, .link, .textField, .slider]
        let keyboard = app.keyboards.firstMatch
        let keyboardFrame = keyboard.exists ? keyboard.frame : .null
        do {
            try app.performAccessibilityAudit(for: [.sufficientElementDescription, .hitRegion, .textClipped]) { issue in
                let element = issue.element
                let systemOwned = element == nil || element?.elementType == .datePicker
                    || element?.elementType == .tabBar || element?.identifier.hasPrefix("_") == true
                    || keyboardFrame.intersects(element?.frame ?? .null)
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
}
