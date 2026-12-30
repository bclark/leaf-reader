import XCTest

/// iOS 26 reports even the text and symbol inside a tab as buttons.
/// Query the four direct controls so labels and selected traits belong to the same element.
struct LibraryTabs {
    let bar: XCUIElement
    var buttons: XCUIElementQuery { bar.children(matching: .button) }
    var frame: CGRect { bar.frame }
    var exists: Bool { bar.exists }
    func waitForExistence(timeout: TimeInterval) -> Bool { bar.waitForExistence(timeout: timeout) }
}

extension XCUIApplication {
    /// The library's floating tab bar: Series, Lists, All and Offline at every text size.
    var libraryViews: LibraryTabs {
        LibraryTabs(bar: descendants(matching: .any).matching(identifier: "library.views").firstMatch)
    }

    /// The first Back button, in a screen's own header or in the system navigation bar.
    func goBack() {
        let back = buttons["Back"].firstMatch
        if back.exists { back.tap() } else { navigationBars.buttons.element(boundBy: 0).tap() }
    }

    /// Dismisses an open menu without choosing anything in it.
    func dismissMenu() {
        coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.95)).tap()
    }

    func expandLibraryDisplay() {
        let disclosure = buttons.matching(NSPredicate(
            format: "identifier == %@ OR label BEGINSWITH %@", "settings.library", "Library display"
        )).firstMatch
        for _ in 0..<8 {
            if disclosure.exists && disclosure.isHittable { break }
            swipeUp()
        }
        XCTAssertTrue(disclosure.exists && disclosure.isHittable)
        disclosure.tap()
    }

    /// Unread only lives in the library menu.
    func toggleUnreadOnly(menu: String = "MENU", item: String = "Unread only") {
        buttons[menu].tap()
        let toggle = buttons[item]
        XCTAssertTrue(toggle.waitForExistence(timeout: 5))
        toggle.tap()
    }
}
