import XCTest

/// LEAF-35: the floating "Add comics" button must not cover CLEAR SEARCH while a focused search has no results.
/// Runs only on task-owned simulators seeded with synthetic local files (non-empty library).
final class LibrarySearchNoResultsUITests: XCTestCase {
    private func launch() -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-leaf.firstLaunch.v1", "complete", "-leaf.jellyfin.onboardingChosen", "YES",
            "-AppleLanguages", "(en)", "-AppleLocale", "en_US", "-leaf.appTheme", "dark",
            "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        app.launch()
        return app
    }

    private func openNoResultSearch(_ app: XCUIApplication) -> XCUIElement {
        let add = app.buttons["Add comics"]
        XCTAssertTrue(add.waitForExistence(timeout: 15), "seeded non-empty library shows Add comics")
        let open = app.buttons["SEARCH COMICS, SERIES OR LISTS…"]
        XCTAssertTrue(open.waitForExistence(timeout: 5)); open.tap()
        let field = app.textFields.firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 5)); field.tap(); field.typeText("zzqq9")
        return field
    }

    private var clearLabelPredicate: NSPredicate { NSPredicate(format: "label == 'CLEAR SEARCH' AND frame.size.width > 60") }

    func testAddComicsHidesWhileFocusedNoResultsAndReturnsAfterClear() {
        let app = launch(); let field = openNoResultSearch(app)
        let clear = app.buttons.matching(clearLabelPredicate).firstMatch
        XCTAssertTrue(clear.waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["Add comics"].exists, "Add comics must not cover CLEAR SEARCH")
        XCTAssertTrue(clear.isHittable)
        clear.tap()
        XCTAssertTrue(app.buttons["Add comics"].waitForExistence(timeout: 5), "Add comics returns after clearing")
        XCTAssertEqual(field.value as? String, "SEARCH COMICS, SERIES OR LISTS…")
        app.buttons["Add comics"].tap()
        XCTAssertTrue(app.buttons["Copy from Files"].waitForExistence(timeout: 5), "import dialog opens")
    }

    func testAddComicsReturnsWhenFocusLeavesNoResults() {
        let app = launch(); _ = openNoResultSearch(app)
        XCTAssertFalse(app.buttons["Add comics"].exists)
        let keyboardDone = app.keyboards.buttons["Return"]
        if keyboardDone.exists { keyboardDone.tap() } else { app.swipeDown() }
        XCTAssertTrue(app.buttons["Add comics"].waitForExistence(timeout: 5), "Add comics returns once focus exits")
    }
}
