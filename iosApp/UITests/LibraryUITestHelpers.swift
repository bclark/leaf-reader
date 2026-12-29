import XCTest

extension XCUIApplication {
    /// The library's floating tab bar: Series, Lists, All and Offline at every text size.
    var libraryViews: XCUIElement {
        descendants(matching: .any).matching(identifier: "library.views").firstMatch
    }

    /// Unread only lives in the library menu.
    func toggleUnreadOnly(menu: String = "MENU", item: String = "Unread only") {
        buttons[menu].tap()
        let toggle = buttons[item]
        XCTAssertTrue(toggle.waitForExistence(timeout: 5))
        toggle.tap()
    }
}
