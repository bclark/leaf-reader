import XCTest

extension XCUIApplication {
    /// The library's floating tab bar: Series, Lists, All and Offline at every text size.
    var libraryViews: XCUIElement {
        descendants(matching: .any).matching(identifier: "library.views").firstMatch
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

    /// Unread only lives in the library menu.
    func toggleUnreadOnly(menu: String = "MENU", item: String = "Unread only") {
        buttons[menu].tap()
        let toggle = buttons[item]
        XCTAssertTrue(toggle.waitForExistence(timeout: 5))
        toggle.tap()
    }
}
