import XCTest

/// Requires the task-owned synthetic Header fixture; never runs against a personal library.
final class LibraryAppearanceUITests: XCTestCase {
    override func setUpWithError() throws { continueAfterFailure = false }

    private func launch(darkLarge: Bool = false) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-leaf.jellyfin.onboardingChosen", "YES", "-leaf.appTheme", darkLarge ? "dark" : "light",
                               "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        if darkLarge { app.launchArguments += ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"] }
        app.launch()
        XCTAssertTrue(app.buttons["MENU"].waitForExistence(timeout: 20))
        return app
    }
    private func appearance(_ app: XCUIApplication) {
        app.buttons["MENU"].tap(); app.buttons["Library appearance"].tap()
        XCTAssertTrue(app.switches["library.appearance.titles"].waitForExistence(timeout: 5))
    }
    private func set(_ app: XCUIApplication, _ key: String, _ on: Bool) {
        let control = app.switches["library.appearance." + key]
        if (control.value as? String == "1") != on { control.tap() }
        let value = NSPredicate(format: "value == %@", on ? "1" : "0")
        XCTAssertTrue(XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: value, object: control)], timeout: 3) == .completed)
    }
    private func capture(_ app: XCUIApplication, _ name: String) {
        let image = XCTAttachment(screenshot: app.screenshot()); image.name = name; image.lifetime = .keepAlways; add(image)
    }
    private func choose(_ app: XCUIApplication, _ view: String) {
        app.libraryViews.buttons[view].tap()
    }
    func testEightCombinationsAndRelaunch() {
        let app = launch()
        for bits in 0..<8 {
            appearance(app)
            set(app, "titles", bits & 1 != 0); set(app, "details", bits & 2 != 0); set(app, "reading", bits & 4 != 0)
            capture(app, "appearance-controls-\(bits)")
            app.buttons["Done"].tap()
            XCTAssertTrue(app.buttons["QA Series"].waitForExistence(timeout: 5))
            capture(app, "appearance-library-\(bits)")
        }
        app.terminate(); app.launch()
        appearance(app)
        for key in ["titles", "details", "reading"] { XCTAssertEqual(app.switches["library.appearance." + key].value as? String, "1") }
        app.buttons["Done"].tap()
        app.terminate()
    }
    func testQuickDragsScrollHeldDragPeelsAndTapOpens() {
        let app = launch()
        appearance(app)
        for key in ["titles", "details", "reading"] { set(app, key, false) }
        app.buttons["Done"].tap()
        for (view, title) in [("Series", "QA Series"), ("Lists", "QA Reading Order")] {
            choose(app, view)
            let card = app.buttons[title]
            XCTAssertTrue(card.waitForExistence(timeout: 5) && card.isHittable)
            let initial = card.value as? String
            let frame = card.frame
            let origin = app.coordinate(withNormalizedOffset: .zero)
            let mid = origin.withOffset(CGVector(dx: frame.midX, dy: frame.minY + frame.height * 0.65))
            let upper = origin.withOffset(CGVector(dx: frame.midX, dy: frame.minY + frame.height * 0.2))
            mid.press(forDuration: 0.05, thenDragTo: upper)
            XCTAssertEqual(card.value as? String, initial, "Quick upward cover swipes must not peel")
            capture(app, view + "-quick-up")
            // Return to the beginning without targeting another session's scroll view.
            app.scrollViews.firstMatch.swipeDown()
            let f = card.frame
            let start = origin.withOffset(CGVector(dx: f.midX, dy: f.minY + f.height * 0.15))
            let end = origin.withOffset(CGVector(dx: f.midX, dy: f.minY + f.height * 0.85))
            start.press(forDuration: 0.05, thenDragTo: end)
            XCTAssertEqual(card.value as? String, initial, "Quick downward cover swipes must not peel")
            start.press(forDuration: 0.65, thenDragTo: end)
            let changed = NSPredicate(format: "value != %@", initial ?? "")
            expectation(for: changed, evaluatedWith: card)
            waitForExpectations(timeout: 5)
            capture(app, view + "-held-peel")
            card.tap()
            XCTAssertTrue(app.buttons["Back"].waitForExistence(timeout: 5))
            app.buttons["Back"].tap()
        }
        app.terminate()
    }
    func testLargeDarkControlsReachDoneAndSettingsEntry() {
        let app = launch(darkLarge: true)
        appearance(app)
        for key in ["titles", "details", "reading"] {
            let control = app.switches["library.appearance." + key]
            for _ in 0..<3 where !control.isHittable { app.swipeUp() }
            XCTAssertTrue(control.isHittable)
            set(app, key, false)
        }
        XCTAssertTrue(app.buttons["Done"].isHittable)
        capture(app, "appearance-dark-large")
        app.buttons["Done"].tap()
        app.buttons["MENU"].tap(); app.buttons["Settings and more"].tap()
        app.expandLibraryDisplay()
        let titles = app.switches["library.appearance.titles"]
        for _ in 0..<8 where !titles.isHittable { app.swipeUp() }
        XCTAssertTrue(titles.exists && titles.isHittable)
        XCTAssertEqual(titles.value as? String, "0")
        capture(app, "appearance-settings-dark-large")
        app.terminate()
    }
    func testHiddenCaptionSelectionKeepsIdentityAndSelection() {
        let app = launch()
        appearance(app)
        for key in ["titles", "details", "reading"] { set(app, key, false) }
        app.buttons["Done"].tap()
        choose(app, "All")
        let item = app.buttons["QA Completed"]
        XCTAssertTrue(item.waitForExistence(timeout: 5) && item.isHittable)
        app.buttons["MENU"].tap(); app.buttons["Select comics"].tap()
        item.tap()
        XCTAssertTrue(item.isSelected, "Hidden captions must retain the selected trait on the named comic")
        item.tap()
        XCTAssertFalse(item.isSelected)
        app.terminate()
    }

    func testIncompleteHeldPeelReturnsWithoutAdvancing() {
        let app = launch()
        for (view, title) in [("Series", "QA Series"), ("Lists", "QA Reading Order")] {
            choose(app, view)
            let card = app.buttons[title]
            XCTAssertTrue(card.waitForExistence(timeout: 5) && card.isHittable)
            let initial = card.value as? String
            let frame = card.frame
            let origin = app.coordinate(withNormalizedOffset: .zero)
            let start = origin.withOffset(CGVector(dx: frame.midX, dy: frame.minY + frame.height * 0.2))
            let end = origin.withOffset(CGVector(dx: frame.midX, dy: frame.minY + frame.height * 0.28))
            start.press(forDuration: 0.65, thenDragTo: end, withVelocity: .slow, thenHoldForDuration: 0.3)
            XCTAssertEqual(card.value as? String, initial)
            capture(app, view + "-incomplete-peel")
            card.tap()
            XCTAssertTrue(app.buttons["Back"].waitForExistence(timeout: 5))
            app.buttons["Back"].tap()
        }
        app.terminate()
    }

    func testQuickDownwardCoverSwipeScrollsSameShelf() {
        let app = launch()
        choose(app, "All")
        let card = app.buttons["QA Series"]
        XCTAssertTrue(card.waitForExistence(timeout: 5) && card.isHittable)
        let initial = card.value as? String
        let origin = app.coordinate(withNormalizedOffset: .zero)
        let frame = card.frame
        origin.withOffset(CGVector(dx: frame.midX, dy: frame.minY + frame.height * 0.7))
            .press(forDuration: 0.05,
                   thenDragTo: origin.withOffset(CGVector(dx: frame.midX, dy: frame.minY + frame.height * 0.45)),
                   withVelocity: .slow, thenHoldForDuration: 0.4)
        let moved = card.frame.intersection(app.scrollViews.firstMatch.frame)
        XCTAssertGreaterThan(moved.height, 100)
        let before = card.frame.minY
        origin.withOffset(CGVector(dx: moved.midX, dy: moved.minY + moved.height * 0.2))
            .press(forDuration: 0.05, thenDragTo: origin.withOffset(CGVector(dx: moved.midX, dy: moved.minY + moved.height * 0.65)))
        XCTAssertEqual(card.value as? String, initial)
        XCTAssertGreaterThan(card.frame.minY, before + 20, "A quick downward drag must move the shelf, not the cover index")
        capture(app, "quick-downward-cover-scroll")
        app.terminate()
    }

}

/// Uses only the isolated, externally seeded offline fixture simulator.
final class JellyfinShelfPortUITests: XCTestCase {
    func testSavedShelfBrowseDetailAndSearch() throws {
        guard ProcessInfo.processInfo.environment["SIMULATOR_DEVICE_NAME"]?.contains("Leaf Shelf Port QA") == true else {
            throw XCTSkip("Requires the owned Leaf Shelf Port QA simulator and sanitized fixture")
        }
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = ["-leaf.firstLaunch.v1", "complete", "-leaf.appTheme", "light", "-AppleLanguages", "(en)"]
        app.launch()
        let browse = app.buttons["shelf.browse"]
        XCTAssertTrue(browse.waitForExistence(timeout: 20))
        let stack = app.buttons["shelf.series.QA Shelf Series (2024)"]
        XCTAssertTrue(stack.waitForExistence(timeout: 10))
        XCTAssertTrue((stack.value as? String)?.contains("3 saved issues") == true)
        XCTAssertTrue(app.buttons["library.continue"].waitForExistence(timeout: 10))
        capture(app, "shelf-main-light")
        stack.tap()
        let savedIssue = app.buttons["series.issue.one"]
        XCTAssertTrue(savedIssue.waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["Shelf actions for QA Shelf Series (2024) #1"].exists)
        savedIssue.press(forDuration: 1)
        XCTAssertTrue(app.buttons["Remove from Bracken"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["Comic details"].exists)
        capture(app, "shelf-hold-menu")
        app.dismissMenu() // Dismiss without changing membership.
        XCTAssertTrue(app.buttons["Remove from Bracken"].waitForNonExistence(timeout: 5))
        app.goBack()
        XCTAssertTrue(browse.waitForExistence(timeout: 10))
        browse.tap()
        let search = app.searchFields.firstMatch
        XCTAssertTrue(search.waitForExistence(timeout: 10))
        search.tap(); search.typeText("QA Shelf")
        let issue = app.buttons["shelf.browse.issue.one"]
        XCTAssertTrue(issue.waitForExistence(timeout: 10))
        capture(app, "shelf-browse-search")
        issue.tap()
        let manage = app.buttons["detail.manage"]
        XCTAssertTrue(manage.waitForExistence(timeout: 10) && manage.isHittable)
        // Removing lives in the menu; adding back is a button on the page.
        let toggle = app.buttons["shelf.toggle.one"]
        XCTAssertFalse(toggle.exists)
        manage.tap()
        XCTAssertTrue(toggle.waitForExistence(timeout: 5))
        XCTAssertTrue(toggle.label.contains("Remove from Bracken"))
        toggle.tap()
        XCTAssertTrue(toggle.waitForExistence(timeout: 5))
        XCTAssertTrue(toggle.label.contains("Add to Bracken"))
        capture(app, "shelf-detail-removed")
        toggle.tap()
        XCTAssertTrue(toggle.waitForNonExistence(timeout: 5))
        capture(app, "shelf-detail-readded")
        let lists = app.buttons["Add to Reading List"]
        XCTAssertFalse(lists.exists)
        manage.tap()
        XCTAssertTrue(lists.waitForExistence(timeout: 5) && lists.isHittable)
        XCTAssertTrue(app.buttons["Download"].exists)
        lists.tap()
        XCTAssertTrue(app.buttons["Create Reading List"].waitForExistence(timeout: 5))
        capture(app, "detail-reading-list-menu")
        app.buttons["Create Reading List"].tap()
        XCTAssertTrue(lists.waitForNonExistence(timeout: 5))
        let covers = app.buttons.matching(NSPredicate(format: "label == %@", "Cover artists (23)")).firstMatch
        for _ in 0..<4 where !covers.isHittable { app.swipeUp() }
        XCTAssertTrue(covers.waitForExistence(timeout: 5) && covers.isHittable)
        for name in ["Alexandra Example", "Jordan Example", "Casey Example", "Taylor Example"] {
            XCTAssertTrue(app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Find comics by " + name)).firstMatch.exists)
        }
        let coverLink = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Find comics by QA Cover Artist 01")).firstMatch
        XCTAssertFalse(coverLink.exists)
        capture(app, "credits-covers-collapsed")
        covers.tap()
        if !coverLink.isHittable { app.swipeUp() }
        XCTAssertTrue(coverLink.waitForExistence(timeout: 5))
        capture(app, "credits-covers-expanded")
        coverLink.tap()
        XCTAssertTrue(app.navigationBars["Comics by QA Cover Artist 01"].waitForExistence(timeout: 5))
        app.navigationBars.buttons.element(boundBy: 0).tap()
        for _ in 0..<4 where !covers.isHittable { app.swipeDown() }
        covers.tap()
        XCTAssertFalse(coverLink.exists)
        app.navigationBars.buttons.element(boundBy: 0).tap()
        app.navigationBars.buttons["Done"].tap()
        XCTAssertTrue(browse.waitForExistence(timeout: 10))
        let openSearch = app.buttons["SEARCH COMICS, SERIES OR LISTS…"]
        openSearch.tap()
        XCTAssertTrue(app.buttons["Close"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.textFields["Search your Bracken library"].exists)
        XCTAssertTrue(app.buttons["shelf.issue.one"].waitForExistence(timeout: 5))
        XCTAssertFalse(browse.exists)
        capture(app, "shelf-library-search")
        app.buttons["Close"].tap()
        XCTAssertTrue(browse.waitForExistence(timeout: 5))
        app.terminate()
        app.launchArguments = ["-leaf.firstLaunch.v1", "complete", "-leaf.appTheme", "dark", "-AppleLanguages", "(en)",
                               "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        app.launch()
        XCTAssertTrue(browse.waitForExistence(timeout: 15))
        browse.tap()
        let darkSearch = app.searchFields.firstMatch
        XCTAssertTrue(darkSearch.waitForExistence(timeout: 10))
        darkSearch.tap(); darkSearch.typeText("QA Shelf")
        let darkIssue = app.buttons["shelf.browse.issue.one"]
        // Accessibility text can put lazily created catalogue rows below the viewport.
        for _ in 0..<4 where !darkIssue.exists { app.swipeUp() }
        XCTAssertTrue(darkIssue.waitForExistence(timeout: 10))
        darkIssue.tap()
        XCTAssertTrue(toggle.waitForExistence(timeout: 10))
        capture(app, "detail-dark-accessibility")
        app.swipeUp()
        capture(app, "detail-dark-accessibility-content")
    }

    private func capture(_ app: XCUIApplication, _ name: String) {
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name; attachment.lifetime = .keepAlways; add(attachment)
    }
}

/// Runs only in a disposable settings fixture, never an owner's library.
final class SettingsDisclosureUITests: XCTestCase {
    private func launch(large: Bool = false) throws -> XCUIApplication {
        guard ProcessInfo.processInfo.environment["SIMULATOR_DEVICE_NAME"]?.contains("Leaf Settings QA") == true else {
            throw XCTSkip("Requires the owned Leaf Settings QA simulator")
        }
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = ["-leaf.firstLaunch.v1", "complete", "-leaf.appTheme", large ? "dark" : "light", "-AppleLanguages", "(en)"]
        if large { app.launchArguments += ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"] }
        app.launch()
        XCTAssertTrue(app.buttons["MENU"].waitForExistence(timeout: 20))
        app.buttons["MENU"].tap()
        app.buttons["Settings and more"].tap()
        XCTAssertTrue(app.staticTexts["Reading"].waitForExistence(timeout: 5))
        return app
    }

    private func header(_ app: XCUIApplication, _ key: String, _ title: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "identifier == %@ OR label BEGINSWITH %@", "settings." + key, title)).firstMatch
    }

    private func reveal(_ app: XCUIApplication, _ control: XCUIElement, up: Bool = true) {
        for _ in 0..<8 where !control.isHittable { if up { app.swipeUp() } else { app.swipeDown() } }
        XCTAssertTrue(control.exists && control.isHittable)
    }

    private func capture(_ app: XCUIApplication, _ name: String) {
        let item = XCTAttachment(screenshot: app.screenshot()); item.name = name; item.lifetime = .keepAlways; add(item)
    }

    func testVisibleTipAndLibraryColumnMenuPersist() throws {
        let app = try launch()
        XCTAssertTrue(app.buttons["Leave a tip"].isHittable)
        capture(app, "tip-visible-in-settings")
        app.buttons["Back"].tap()
        // Wide screens only: Grid Columns is a submenu of the library menu.
        func openColumns() {
            XCTAssertTrue(app.buttons["MENU"].waitForExistence(timeout: 10))
            app.buttons["MENU"].tap()
            let columns = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Grid Columns")).firstMatch
            XCTAssertTrue(columns.waitForExistence(timeout: 5))
            columns.tap()
            XCTAssertTrue(app.buttons["6 columns"].waitForExistence(timeout: 5))
        }
        openColumns()
        app.buttons["6 columns"].tap()
        capture(app, "library-six-columns")
        app.terminate()
        app.launch()
        openColumns()
        XCTAssertTrue(app.buttons["6 columns"].isSelected)
        app.buttons["3 columns"].tap()
        openColumns()
        XCTAssertTrue(app.buttons["3 columns"].isSelected)
    }

    func testSettingsDisclosuresRetainPreferencesAndDestinations() throws {
        let app = try launch()
        XCTAssertFalse(app.segmentedControls["settings.theme"].exists)
        XCTAssertFalse(app.staticTexts["Portrait layout"].exists)
        XCTAssertTrue(app.switches["Default right-to-left reading"].exists)
        capture(app, "settings-ipad-primary")
        let layouts = header(app, "layouts", "Page layouts")
        layouts.tap()
        XCTAssertTrue(app.staticTexts["Portrait layout"].exists)
        XCTAssertTrue(app.staticTexts["Landscape layout"].exists)
        layouts.tap()
        let appearance = header(app, "appearance", "Appearance")
        reveal(app, appearance); appearance.tap()
        let theme = app.segmentedControls["settings.theme"]
        XCTAssertTrue(theme.waitForExistence(timeout: 5))
        theme.buttons["Dark"].tap()
        XCTAssertTrue(theme.buttons["Dark"].isSelected)
        capture(app, "settings-ipad-appearance-dark")
        appearance.tap(); appearance.tap()
        XCTAssertTrue(theme.buttons["Dark"].isSelected)
        appearance.tap()
        let library = header(app, "library", "Library display")
        reveal(app, library); library.tap()
        let titles = app.switches["library.appearance.titles"]
        if !titles.isHittable { app.swipeUp() }
        XCTAssertTrue(titles.waitForExistence(timeout: 5))
        if titles.value as? String == "1" { titles.tap() }
        library.tap(); library.tap()
        XCTAssertEqual(titles.value as? String, "0", "Collapsing must preserve the preference binding")
        titles.tap(); library.tap()
        let backup = header(app, "backup", "Backup & restore")
        reveal(app, backup); backup.tap()
        XCTAssertTrue(app.buttons["EXPORT BACKUP"].exists)
        XCTAssertTrue(app.buttons["RESTORE BACKUP"].exists)
        backup.tap()
        let support = header(app, "support", "Support")
        reveal(app, support); support.tap()
        XCTAssertTrue(app.buttons["Leave a tip"].exists)
        support.tap()
        let about = header(app, "about", "About")
        reveal(app, about); about.tap()
        XCTAssertTrue(app.staticTexts["A comic reader for iOS"].exists)
        capture(app, "settings-ipad-about")
        about.tap()
        let smb = app.buttons["SMB Drive Settings"]
        reveal(app, smb, up: false); smb.tap()
        XCTAssertTrue(app.buttons["Test Connection"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["Save Connection"].exists)
        XCTAssertTrue(app.buttons["Forget Connection"].exists)
        app.buttons["Done"].tap()
        let jellyfin = app.buttons["Jellyfin settings"]
        reveal(app, jellyfin, up: false); jellyfin.tap()
        XCTAssertTrue(app.navigationBars["Jellyfin"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["Done"].exists)
        app.buttons["Done"].tap()
        app.buttons["Back"].tap()
        XCTAssertTrue(app.buttons["MENU"].waitForExistence(timeout: 5))
        app.terminate()
    }

    func testAccessibilitySettingsLayout() throws {
        let app = try launch(large: true)
        capture(app, "settings-ipad-accessibility-primary")
        app.swipeUp()
        capture(app, "settings-ipad-accessibility-disclosures")
        app.terminate()
    }
}

/// Synthetic reader archives on a task-owned simulator only.
final class ReaderControlsUITests: XCTestCase {
    private func launch(_ name: String = "Reader Controls", large: Bool = false) throws -> XCUIApplication {
        guard ProcessInfo.processInfo.environment["SIMULATOR_DEVICE_NAME"]?.contains("Leaf Reader Controls QA") == true else {
            throw XCTSkip("Requires the owned reader-controls simulator")
        }
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = ["-leaf.firstLaunch.v1", "complete", "-leaf.appTheme", "light", "-AppleLanguages", "(en)"]
        if large { app.launchArguments += ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"] }
        app.launchEnvironment["LEAF_DEBUG_OPEN"] = name
        app.launch()
        return app
    }
    private func capture(_ app: XCUIApplication, _ name: String) {
        let item = XCTAttachment(screenshot: app.screenshot()); item.name = name; item.lifetime = .keepAlways; add(item)
    }
    func testNavigationOptionsAndSpreadProgress() throws {
        let app = try launch()
        let reveal = app.buttons["ShowReaderControls"]
        XCTAssertTrue(reveal.waitForExistence(timeout: 25)); reveal.tap()
        XCTAssertTrue(app.buttons["BackButton"].isHittable)
        XCTAssertTrue(app.buttons["NextPage"].isHittable)
        capture(app, "reader-ipad-controls")
        app.buttons["NextPage"].tap()
        let status = app.staticTexts["PageStatus"]
        XCTAssertTrue(status.waitForExistence(timeout: 5))
        app.buttons["ReaderOptions"].tap()
        let single = app.buttons["Page layout: Single page"]
        if single.exists { single.tap() } else { app.tap() }
        let spreadShown = XCTNSPredicateExpectation(predicate: NSPredicate(format: "label BEGINSWITH 'Pages'"), object: status)
        XCTAssertEqual(XCTWaiter.wait(for: [spreadShown], timeout: 5), .completed)
        XCTAssertEqual(app.staticTexts["PageCoin"].label, status.label)
        app.buttons["ReaderOptions"].tap()
        let fit = app.buttons["Page fit: Fit to page"]
        if fit.exists { fit.tap() } else { app.buttons["Page fit: Fit to width"].tap() }
        app.buttons["ReaderOptions"].tap()
        XCTAssertTrue(app.buttons["Page fit: Fit to width"].exists || app.buttons["Page fit: Fit to page"].exists)
        capture(app, "reader-ipad-options")
        app.tap()
        app.buttons["BackButton"].tap()
        XCTAssertTrue(app.buttons["MENU"].waitForExistence(timeout: 5))
    }
    func testLargeTextControlsAndLocalFailureExit() throws {
        let app = try launch(large: true)
        XCTAssertTrue(app.buttons["ShowReaderControls"].waitForExistence(timeout: 25))
        app.buttons["ShowReaderControls"].tap()
        XCTAssertTrue(app.buttons["BackButton"].isHittable)
        XCTAssertTrue(app.buttons["ReaderOptions"].isHittable)
        capture(app, "reader-ipad-accessibility-size")
        app.terminate()
        let broken = try launch("Broken Reader")
        XCTAssertTrue(broken.buttons["Back"].waitForExistence(timeout: 20))
        XCTAssertTrue(broken.buttons["Retry"].exists)
        capture(broken, "reader-ipad-local-error")
        broken.buttons["Back"].tap()
        XCTAssertTrue(broken.buttons["MENU"].waitForExistence(timeout: 5))
    }
}

final class SavedSeriesAuditUITests: XCTestCase {
    private func openSeries(large: Bool = false) throws -> XCUIApplication {
        guard ProcessInfo.processInfo.environment["SIMULATOR_DEVICE_NAME"]?.contains("Leaf Saved Series QA") == true else {
            throw XCTSkip("Requires the task-owned saved-series fixture")
        }
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = ["-leaf.firstLaunch.v1", "complete", "-leaf.appTheme", "dark", "-AppleLanguages", "(en)"]
        if large { app.launchArguments += ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"] }
        app.launch()
        let stack = app.buttons["shelf.series.QA Shelf Series (2024)"]
        XCTAssertTrue(stack.waitForExistence(timeout: 25)); stack.tap()
        XCTAssertTrue(app.staticTexts["collection.summary"].waitForExistence(timeout: 10))
        return app
    }
    private func capture(_ app: XCUIApplication, _ name: String) {
        let a = XCTAttachment(screenshot: app.screenshot()); a.name = name; a.lifetime = .keepAlways; add(a)
    }
    func testAPillBarFiltersAndRecovers() throws {
        let app = try openSeries()
        for id in ["collection.unread", "collection.offline", "collection.primary", "collection.add", "collection.remove"] {
            XCTAssertTrue(app.buttons[id].isHittable, id)
        }
        XCTAssertTrue(app.staticTexts["QA Shelf Series (2024)"].exists)
        XCTAssertTrue(app.buttons["series.issue.one"].exists)
        XCTAssertFalse(app.buttons["Shelf actions for QA Shelf Series (2024) #1"].exists)
        capture(app, "saved-series-ipad-main")
        let showAll = app.buttons["collection.showAll"]
        for id in ["collection.unread", "collection.offline"] {
            XCTAssertFalse(showAll.exists)
            app.buttons[id].tap()
            XCTAssertTrue(app.buttons[id].isSelected)
            XCTAssertTrue(showAll.waitForExistence(timeout: 5))
            capture(app, "saved-series-ipad-filter-" + id)
            showAll.tap()
            XCTAssertTrue(app.buttons["series.issue.one"].waitForExistence(timeout: 5))
        }
        app.buttons["series.issue.one"].tap()
        XCTAssertTrue(app.buttons["detail.manage"].waitForExistence(timeout: 5))
        capture(app, "saved-series-ipad-details")
        app.goBack()
        XCTAssertTrue(app.buttons["collection.primary"].waitForExistence(timeout: 5))
        app.terminate()
    }
    func testBRemovingEveryComicCanBeUndone() throws {
        let app = try openSeries(large: true)
        XCTAssertTrue(app.buttons["collection.remove"].isHittable)
        capture(app, "saved-series-ipad-large")
        app.buttons["collection.remove"].tap()
        XCTAssertTrue(app.buttons["Select all"].waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["Remove (0)"].isEnabled)
        app.buttons["Select all"].tap()
        XCTAssertTrue(app.buttons["Clear all"].waitForExistence(timeout: 5))
        capture(app, "saved-series-ipad-remove")
        app.buttons["Remove (3)"].tap()
        XCTAssertTrue(app.staticTexts["No saved comics in this series"].waitForExistence(timeout: 8))
        XCTAssertTrue(app.buttons["collection.add"].exists)
        XCTAssertFalse(app.buttons["collection.primary"].exists)
        capture(app, "saved-series-ipad-removed-empty")
        app.buttons["collection.undo"].tap()
        XCTAssertTrue(app.buttons["collection.primary"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["collection.summary"].label.contains("of 3 read"))
        XCTAssertFalse(app.staticTexts["No saved comics in this series"].exists)
        capture(app, "saved-series-ipad-restored")
        app.goBack()
        XCTAssertTrue(app.buttons["shelf.browse"].waitForExistence(timeout: 5))
    }
}
