import XCTest

/// LEAF-35: the floating "Add comics" button must not cover CLEAR SEARCH while a focused search has no results.
/// Runs only on task-owned simulators seeded with synthetic local files (non-empty library).
final class LibrarySearchNoResultsUITests: XCTestCase {
    private let query = "zzqq9"
    private let placeholder = "Search titles…"

    private func launch() -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-leaf.firstLaunch.v1", "complete", "-leaf.jellyfin.onboardingChosen", "YES",
            "-AppleLanguages", "(en)", "-AppleLocale", "en_US", "-leaf.appTheme", "dark",
            "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        app.launch()
        return app
    }

    private func capture(_ name: String) {
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    /// Opens search and types the no-result query; returns the search field with the keyboard up.
    private func openNoResultSearch(_ app: XCUIApplication) -> XCUIElement {
        XCTAssertTrue(app.buttons["Add comics"].waitForExistence(timeout: 15), "seeded non-empty library shows Add comics")
        let open = app.buttons["SEARCH COMICS, SERIES OR LISTS…"]
        XCTAssertTrue(open.waitForExistence(timeout: 5)); open.tap()
        let field = app.textFields.firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 5)); field.tap(); field.typeText(query)
        return field
    }

    private func noResultsText(_ app: XCUIApplication) -> XCUIElement {
        app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'No items matching'")).firstMatch
    }

    /// The wide inline CLEAR SEARCH text button, not the 44x44 field-clear icon that shares its label.
    private func inlineClearSearch(_ app: XCUIApplication) -> XCUIElement? {
        let matches = app.buttons.matching(identifier: "CLEAR SEARCH")
        return (0..<matches.count).map { matches.element(boundBy: $0) }.first { $0.frame.width > 60 }
    }

    private func assertQueryHeld(_ field: XCUIElement) {
        XCTAssertEqual((field.value as? String)?.lowercased(), query, "query is preserved")
    }

    func testAddComicsHidesWhileFocusedNoResultsAndReturnsAfterClear() {
        let app = launch(); let field = openNoResultSearch(app)
        XCTAssertTrue(noResultsText(app).waitForExistence(timeout: 5))
        XCTAssertTrue(app.keyboards.firstMatch.exists, "keyboard is up")
        XCTAssertFalse(app.buttons["Add comics"].exists, "Add comics must not cover CLEAR SEARCH")
        guard let clear = inlineClearSearch(app) else { return XCTFail("inline CLEAR SEARCH button not found") }
        XCTAssertTrue(clear.isHittable, "CLEAR SEARCH is visible and reachable with the keyboard up")
        capture("leaf35-keyboard-up-clear-search")
        clear.tap()
        XCTAssertTrue(app.buttons["Add comics"].waitForExistence(timeout: 5), "Add comics returns after clearing")
        XCTAssertEqual(field.value as? String, placeholder, "field is empty, showing its placeholder")
        XCTAssertFalse(noResultsText(app).exists, "no-results state is gone and seeded results are back")
        XCTAssertNil(inlineClearSearch(app))
        capture("leaf35-after-clear")
        app.buttons["Add comics"].tap()
        XCTAssertTrue(app.buttons["Copy from Files"].waitForExistence(timeout: 5), "import dialog opens")
    }

    func testAddComicsReturnsWhenKeyboardDismissedAndAfterClose() {
        let app = launch(); let field = openNoResultSearch(app)
        XCTAssertTrue(app.keyboards.firstMatch.exists, "keyboard is up")
        XCTAssertFalse(app.buttons["Add comics"].exists)
        // Dismiss focus with the keyboard's Return key; the search stays open with its query.
        let returnKey = app.keyboards.buttons.matching(NSPredicate(format: "label ==[c] 'return'")).firstMatch
        XCTAssertTrue(returnKey.waitForExistence(timeout: 3), "keyboard Return key is available")
        returnKey.tap()
        let gone = XCTNSPredicateExpectation(predicate: NSPredicate(format: "count == 0"), object: app.keyboards)
        XCTAssertEqual(XCTWaiter().wait(for: [gone], timeout: 5), .completed, "keyboard dismissed")
        XCTAssertTrue(field.exists, "search field stays open")
        assertQueryHeld(field)
        XCTAssertTrue(noResultsText(app).exists, "no-results state persists")
        XCTAssertTrue(app.buttons["Add comics"].waitForExistence(timeout: 5), "Add comics returns once focus exits")
        capture("leaf35-keyboard-dismissed")
        // Closing search from a no-result query also leaves Add comics available.
        app.buttons["Close"].tap()
        XCTAssertFalse(field.waitForExistence(timeout: 2), "search closed")
        XCTAssertTrue(app.buttons["Add comics"].exists, "Add comics present after Close")
    }

    func testAddComicsReturnsWhenSearchClosedWhileFocused() {
        let app = launch(); _ = openNoResultSearch(app)
        XCTAssertFalse(app.buttons["Add comics"].exists)
        app.buttons["Close"].tap()
        XCTAssertTrue(app.buttons["Add comics"].waitForExistence(timeout: 5), "Add comics returns when search closes")
        XCTAssertFalse(noResultsText(app).exists)
    }
}
