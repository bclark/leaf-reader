import XCTest
import Testing
import SwiftUI
import UIKit
import ZIPFoundation
@testable import Leaf

/// Unit and on-device UI integration tests for Library Stacking, Metadata Backfill,
/// Series Detail View, Reading Lists, Custom Reordering, and Stack Cards on physical device.
@MainActor
final class LibraryStoreTests: XCTestCase {

    private var tempDir: URL!
    private var listDefaults: UserDefaults!
    private var listBrowser: JellyfinBrowserModel!
    private var listCatalogue: JellyfinCatalogueModel!

    override func setUpWithError() throws {
        try super.setUpWithError()
        tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("LeafLibraryTests_\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: tempDir, withIntermediateDirectories: true)
        listDefaults = try XCTUnwrap(UserDefaults(suiteName: tempDir.lastPathComponent))
        listBrowser = JellyfinBrowserModel(defaults: listDefaults)
        listCatalogue = JellyfinCatalogueModel(defaults: listDefaults)
    }

    override func tearDownWithError() throws {
        if let tempDir {
            listDefaults?.removePersistentDomain(forName: tempDir.lastPathComponent)
            try? FileManager.default.removeItem(at: tempDir)
        }
        try super.tearDownWithError()
    }

    // MARK: - Helpers

    /// Creates a minimal valid CBZ (ZIP) archive with `pageCount` JPEG images and optional `ComicInfo.xml`.
    private func makeTestCbz(
        named filename: String,
        pageCount: Int = 4,
        comicInfoXml: String? = nil
    ) throws -> URL {
        let dest = tempDir.appendingPathComponent(filename)
        var entries: [(name: String, data: Data)] = []

        let renderer = UIGraphicsImageRenderer(size: CGSize(width: 60, height: 84))
        for i in 1...max(1, pageCount) {
            let img = renderer.image { ctx in
                UIColor(hue: CGFloat(i) / 10.0, saturation: 0.7, brightness: 0.8, alpha: 1.0).setFill()
                ctx.fill(CGRect(x: 0, y: 0, width: 60, height: 84))
            }
            let jpg = img.jpegData(compressionQuality: 0.7) ?? Data()
            entries.append((String(format: "page_%03d.jpg", i), jpg))
        }

        if let xml = comicInfoXml, let xmlData = xml.data(using: .utf8) {
            entries.append(("ComicInfo.xml", xmlData))
        }

        let archiveData = Self.buildStoreZip(entries: entries)
        try archiveData.write(to: dest)
        ReadingProgress.clear(dest)
        ComicMetadataStore.clear(dest)
        return dest
    }

    /// Builds an uncompressed (STORE) ZIP archive in memory.
    private static func buildStoreZip(entries: [(name: String, data: Data)]) -> Data {
        var out = Data()
        var centralDirectory = Data()
        var localOffsets: [UInt32] = []

        for entry in entries {
            localOffsets.append(UInt32(out.count))
            let nameBytes = Array(entry.name.utf8)
            let crc = crc32(entry.data)
            let size = UInt32(entry.data.count)

            // Local file header
            out.appendUInt32LE(0x04034b50)
            out.appendUInt16LE(20) // version needed
            out.appendUInt16LE(0)  // flags
            out.appendUInt16LE(0)  // method 0 = STORE
            out.appendUInt16LE(0)  // mod time
            out.appendUInt16LE(0)  // mod date
            out.appendUInt32LE(crc)
            out.appendUInt32LE(size)
            out.appendUInt32LE(size)
            out.appendUInt16LE(UInt16(nameBytes.count))
            out.appendUInt16LE(0)  // extra len
            out.append(contentsOf: nameBytes)
            out.append(entry.data)

            // Central directory header
            centralDirectory.appendUInt32LE(0x02014b50)
            centralDirectory.appendUInt16LE(20)
            centralDirectory.appendUInt16LE(20)
            centralDirectory.appendUInt16LE(0)
            centralDirectory.appendUInt16LE(0)
            centralDirectory.appendUInt16LE(0)
            centralDirectory.appendUInt16LE(0)
            centralDirectory.appendUInt32LE(crc)
            centralDirectory.appendUInt32LE(size)
            centralDirectory.appendUInt32LE(size)
            centralDirectory.appendUInt16LE(UInt16(nameBytes.count))
            centralDirectory.appendUInt16LE(0)
            centralDirectory.appendUInt16LE(0)
            centralDirectory.appendUInt16LE(0)
            centralDirectory.appendUInt16LE(0)
            centralDirectory.appendUInt32LE(0)
            centralDirectory.appendUInt32LE(localOffsets.last!)
            centralDirectory.append(contentsOf: nameBytes)
        }

        let cdOffset = UInt32(out.count)
        out.append(centralDirectory)
        let cdSize = UInt32(centralDirectory.count)

        // End of central directory
        out.appendUInt32LE(0x06054b50)
        out.appendUInt16LE(0)
        out.appendUInt16LE(0)
        out.appendUInt16LE(UInt16(entries.count))
        out.appendUInt16LE(UInt16(entries.count))
        out.appendUInt32LE(cdSize)
        out.appendUInt32LE(cdOffset)
        out.appendUInt16LE(0)
        return out
    }

    private static func crc32(_ data: Data) -> UInt32 {
        var crc: UInt32 = 0xFFFFFFFF
        for byte in data {
            var c = (crc ^ UInt32(byte)) & 0xFF
            for _ in 0..<8 {
                c = (c & 1) != 0 ? (0xEDB88320 ^ (c >> 1)) : (c >> 1)
            }
            crc = (crc >> 8) ^ c
        }
        return crc ^ 0xFFFFFFFF
    }

    // MARK: - 1. Progress & Completion Logic Tests

    func testImportCompletionCallbackRunsAfterPublicationAndBookkeeping() async throws {
        let name = "leaf.import-onboarding." + UUID().uuidString
        let defaults = try XCTUnwrap(UserDefaults(suiteName: name))
        defer { defaults.removePersistentDomain(forName: name) }
        let destination = tempDir.appendingPathComponent("Imported")
        let library = LibraryStore(directory: destination)
        let onboarding = FirstLaunchOnboarding(defaults: defaults, directory: destination)
        let source = try makeTestCbz(named: "Onboarding-\(UUID().uuidString).cbz", pageCount: 2)
        var completed: [URL] = []
        defer {
            ReadingProgress.clear(source); ComicMetadataStore.clear(source); CoverLoader.invalidate(source)
            completed.forEach { CoverLoader.invalidate($0) }
        }
        let task = library.importComic(from: source) { published in
            XCTAssertTrue(FileManager.default.fileExists(atPath: published.path))
            XCTAssertTrue(library.comics.contains(published))
            XCTAssertNotNil(ComicMetadataStore.get(published))
            XCTAssertNil(ReadingProgress.get(published), "Import must preserve the unopened reading state")
            XCTAssertGreaterThan(ReadingProgress.openedAt(published), 0)
            XCTAssertFalse(library.importing)
            completed.append(published)
            onboarding.finish()
        }
        XCTAssertFalse(onboarding.isComplete)
        await task.value
        XCTAssertTrue(onboarding.isComplete)
        XCTAssertEqual(completed.count, 1)
        XCTAssertNil(library.importError)
    }

    func testDeliveryNamesTheFailedComicAndRetriesOnlyThatOne() async throws {
        let library = LibraryStore(directory: tempDir.appendingPathComponent("Imported"))
        let good = try makeTestCbz(named: "Good-\(UUID().uuidString).cbz", pageCount: 2)
        let late = try makeTestCbz(named: "Late-\(UUID().uuidString).cbz", pageCount: 2)
        let archive = try Data(contentsOf: late)
        try Data("invalid archive".utf8).write(to: late)
        defer { [good, late].forEach { ReadingProgress.clear($0); ComicMetadataStore.clear($0); CoverLoader.invalidate($0) } }

        await library.importComics([late, good]).value
        XCTAssertEqual(library.delivery?.failed, [late.deletingPathExtension().lastPathComponent])
        XCTAssertEqual(library.delivery?.delivered, 1)
        XCTAssertEqual(library.delivery?.lost, true)
        XCTAssertNotNil(library.delivery?.detail)
        XCTAssertNil(library.importError, "The card reports the failure, so no alert repeats it")

        try archive.write(to: late)
        await library.retryDelivery()?.value
        XCTAssertEqual(library.delivery?.total, 1)
        XCTAssertEqual(library.delivery?.delivered, 1)
        XCTAssertEqual(library.delivery?.lost, false)
        XCTAssertEqual(library.comics.count, 2)
        XCTAssertNil(library.retryDelivery())
        library.dismissDelivery()
        XCTAssertNil(library.delivery)
    }

    func testCancelledDeliveryClearsTheCard() async throws {
        let library = LibraryStore(directory: tempDir.appendingPathComponent("Imported"))
        let source = try makeTestCbz(named: "Cancelled-\(UUID().uuidString).cbz")
        defer { ReadingProgress.clear(source); ComicMetadataStore.clear(source); CoverLoader.invalidate(source) }
        let task = library.importComics([source])
        library.cancelDelivery()
        await task.value
        XCTAssertNil(library.delivery)
        XCTAssertNil(library.importError)
        XCTAssertTrue(library.comics.isEmpty)
    }

    func testFailedAndCancelledImportsNeverCallOnboardingSuccess() async throws {
        let name = "leaf.import-onboarding." + UUID().uuidString
        let defaults = try XCTUnwrap(UserDefaults(suiteName: name))
        defer { defaults.removePersistentDomain(forName: name) }
        let destination = tempDir.appendingPathComponent("Imported")
        let library = LibraryStore(directory: destination)
        let onboarding = FirstLaunchOnboarding(defaults: defaults, directory: destination)
        let broken = tempDir.appendingPathComponent("broken.cbz")
        try Data("invalid archive".utf8).write(to: broken)
        await library.importComic(from: broken) { _ in onboarding.finish() }.value
        XCTAssertFalse(onboarding.isComplete)
        XCTAssertNotNil(library.importError)
        XCTAssertTrue(library.comics.isEmpty)

        library.importError = nil
        let source = try makeTestCbz(named: "Cancelled-onboarding-\(UUID().uuidString).cbz")
        defer { ReadingProgress.clear(source); ComicMetadataStore.clear(source); CoverLoader.invalidate(source) }
        let task = library.importComic(from: source) { _ in onboarding.finish() }
        task.cancel()
        await task.value
        XCTAssertFalse(onboarding.isComplete)
        XCTAssertNil(library.importError)
        XCTAssertTrue(library.comics.isEmpty)
    }

    func testUnopenedComicIsNotCompleted() throws {
        let url = try makeTestCbz(named: "Unopened #01.cbz", pageCount: 5)
        XCTAssertNil(ReadingProgress.get(url))
        XCTAssertFalse(ReadingProgress.isCompleted(url), "Unopened comic with nil progress must NOT be marked completed")
    }

    func testStartedAndCompletedProgress() throws {
        let url = try makeTestCbz(named: "Saga #01.cbz", pageCount: 10)
        ReadingProgress.set(url, page: 3, step: -1, total: 10, rtl: false)
        XCTAssertFalse(ReadingProgress.isCompleted(url))

        ReadingProgress.set(url, page: 9, step: -1, total: 10, rtl: false)
        XCTAssertTrue(ReadingProgress.isCompleted(url))
        XCTAssertEqual(ReadingProgress.get(url)?.percent, 100)
        ReadingProgress.clear(url)
    }

    // MARK: - 2. Metadata Parsing & Backfill Tests

    func testFilenameAndComicInfoMetadataExtraction() throws {
        let xml = """
        <ComicInfo>
            <Series>Saga</Series>
            <Number>12</Number>
            <Volume>2</Volume>
            <Year>2013</Year>
            <Title>Chapter Twelve</Title>
        </ComicInfo>
        """
        let urlXml = try makeTestCbz(named: "Saga_12.cbz", pageCount: 4, comicInfoXml: xml)
        let metaXml = ComicMetadataStore.parseDefault(for: urlXml)
        XCTAssertEqual(metaXml.series, "Saga")
        XCTAssertEqual(metaXml.issueNumber, 12)
        XCTAssertEqual(metaXml.volume, "Vol. 2")
        XCTAssertEqual(metaXml.year, 2013)
        XCTAssertEqual(metaXml.title, "Chapter Twelve")

        let urlFilename = try makeTestCbz(named: "Batman (2016) #005.cbz", pageCount: 4)
        let metaFilename = ComicMetadataStore.parseDefault(for: urlFilename)
        XCTAssertEqual(metaFilename.series, "Batman")
        XCTAssertEqual(metaFilename.issueNumber, 5)
        XCTAssertEqual(metaFilename.year, 2016)
    }

    func testBackfillPreservesUserModifiedSeriesOverride() throws {
        let url = try makeTestCbz(named: "Deadpool #01.cbz", pageCount: 4)
        ComicMetadataStore.set(url, metadata: ComicMetadataRecord(series: nil, volume: nil, issueNumber: nil))
        ComicMetadataStore.backfillMetadataIfNeeded(for: [url])
        XCTAssertEqual(ComicMetadataStore.get(url)?.series, "Deadpool")
        XCTAssertEqual(ComicMetadataStore.get(url)?.issueNumber, 1)

        // Now user explicitly detaches from series
        ComicMetadataStore.updateSeries(for: [url], series: nil, volume: nil)
        XCTAssertNil(ComicMetadataStore.get(url)?.series)
        XCTAssertEqual(ComicMetadataStore.get(url)?.userModified, true)

        // Backfill must NOT re-attach a comic that the user explicitly detached
        ComicMetadataStore.backfillMetadataIfNeeded(for: [url])
        XCTAssertNil(ComicMetadataStore.get(url)?.series)
        ComicMetadataStore.clear(url)
    }

    // MARK: - 3. Series Stack Grouping & Top Cover Resolution Tests

    func testAllFilterCollapsesMultiIssueSeriesAndLeavesSingleIssueStandalone() throws {
        let dp1 = try makeTestCbz(named: "Deadpool #01.cbz", pageCount: 6)
        let dp2 = try makeTestCbz(named: "Deadpool #02.cbz", pageCount: 6)
        let dp3 = try makeTestCbz(named: "Deadpool #03.cbz", pageCount: 6)
        let solo = try makeTestCbz(named: "Watchmen #01.cbz", pageCount: 6)

        let store = LibraryStore(directory: tempDir)
        let allItems = store.libraryItems(filter: .all, searchQuery: "").filter {
            if case .readingListItem = $0 { return false }; return true
        }

        XCTAssertEqual(allItems.count, 2, "Expected 1 SeriesStack (Deadpool 1-3) + 1 SingleComic (Watchmen #01)")

        let stackItem = allItems.first {
            if case .seriesStack = $0 { return true }
            return false
        }
        guard case .seriesStack(let name, _, let issues, let topCover, let total, let unread, let fraction) = stackItem else {
            XCTFail("Expected Deadpool series stack in .all filter")
            return
        }
        XCTAssertEqual(name, "Deadpool")
        XCTAssertEqual(total, 3)
        XCTAssertEqual(unread, 3)
        XCTAssertEqual(fraction, 0.0, accuracy: 0.001)
        XCTAssertEqual(issues, [dp1, dp2, dp3])
        XCTAssertEqual(topCover, dp1, "When all issues are unread, topCoverComic must be Issue #1")

        // Complete Issue #1 -> topCoverComic must advance to Issue #2
        store.markComicsRead(urls: [dp1], read: true)
        let updatedItems = store.libraryItems(filter: .all, searchQuery: "")
        guard case .seriesStack(_, _, _, let nextTop, _, let nextUnread, let nextFraction) = updatedItems.first(where: {
            if case .seriesStack = $0 { return true }; return false
        }) else {
            XCTFail("Expected updated series stack")
            return
        }
        XCTAssertEqual(nextTop, dp2, "After completing Issue #1, topCoverComic must advance to Issue #2")
        XCTAssertEqual(nextUnread, 2)
        XCTAssertEqual(nextFraction, 1.0 / 3.0, accuracy: 0.01)

        // Complete all issues -> topCoverComic falls back to Issue #1
        store.markSeriesRead(seriesName: "Deadpool", volume: nil, read: true)
        let completedItems = store.libraryItems(filter: .all, searchQuery: "")
        guard case .seriesStack(_, _, _, let finalTop, _, let finalUnread, let finalFraction) = completedItems.first(where: {
            if case .seriesStack = $0 { return true }; return false
        }) else {
            XCTFail("Expected completed series stack")
            return
        }
        XCTAssertEqual(finalTop, dp1, "When all issues are completed, topCoverComic falls back to Issue #1")
        XCTAssertEqual(finalUnread, 0)
        XCTAssertEqual(finalFraction, 1.0, accuracy: 0.001)

        for u in [dp1, dp2, dp3, solo] {
            ReadingProgress.clear(u)
            ComicMetadataStore.clear(u)
        }
    }

    func testSeriesAndUnreadFiltersAndSearchQuery() throws {
        let dp1 = try makeTestCbz(named: "Deadpool #01.cbz", pageCount: 5)
        let dp2 = try makeTestCbz(named: "Deadpool #02.cbz", pageCount: 5)
        let solo = try makeTestCbz(named: "Batman #01.cbz", pageCount: 5)

        let store = LibraryStore(directory: tempDir)

        // SERIES tab includes even 1-issue series if it has a series name
        let seriesItems = store.libraryItems(filter: .series, searchQuery: "")
        XCTAssertEqual(seriesItems.count, 2)

        // Search query filters by series name
        let searchDeadpool = store.libraryItems(filter: .all, searchQuery: "deadpool")
        XCTAssertEqual(searchDeadpool.count, 1)

        // UNREAD filter returns individual unread comics
        store.markComicsRead(urls: [dp1], read: true)
        let unreadItems = store.libraryItems(filter: .unread, searchQuery: "")
        XCTAssertEqual(unreadItems.count, 2, "dp2 and solo should remain unread")

        for u in [dp1, dp2, solo] {
            ReadingProgress.clear(u)
            ComicMetadataStore.clear(u)
        }
    }

    // MARK: - 4. SeriesDetailView Hero Button State Transitions

    func testSeriesDetailHeroButtonTransitions() throws {
        let issue1 = try makeTestCbz(named: "Invincible #01.cbz", pageCount: 8)
        let issue2 = try makeTestCbz(named: "Invincible #02.cbz", pageCount: 8)
        let store = LibraryStore(directory: tempDir)

        let viewFresh = SeriesDetailView(
            seriesName: "Invincible",
            volume: nil,
            library: store,
            onDismiss: {}, unreadOnly: .constant(false)
        )
        XCTAssertTrue(viewFresh.heroButtonText.hasPrefix("Start "), "Expected Start prefix when fresh, got \(viewFresh.heroButtonText)")

        // Partial progress on issue 1
        ReadingProgress.set(issue1, page: 3, step: -1, total: 8, rtl: false)
        store.refresh()
        let viewContinue = SeriesDetailView(
            seriesName: "Invincible",
            volume: nil,
            library: store,
            onDismiss: {}, unreadOnly: .constant(false)
        )
        XCTAssertTrue(viewContinue.heroButtonText.hasPrefix("Continue "), "Expected Continue prefix when in progress, got \(viewContinue.heroButtonText)")

        // Mark all read
        store.markSeriesRead(seriesName: "Invincible", volume: nil, read: true)
        let viewAllRead = SeriesDetailView(
            seriesName: "Invincible",
            volume: nil,
            library: store,
            onDismiss: {}, unreadOnly: .constant(false)
        )
        XCTAssertTrue(viewAllRead.heroButtonText.hasSuffix(" again"), "Expected Read again when all completed, got \(viewAllRead.heroButtonText)")

        for u in [issue1, issue2] {
            ReadingProgress.clear(u)
            ComicMetadataStore.clear(u)
        }
    }

    // MARK: - 5. Reading Lists, Sequential Reordering, Batch Mark Read & Hero CTA Tests

    func testReadingListCreationReorderingAndHeroCTA() throws {
        let c1 = try makeTestCbz(named: "Event Part 1.cbz", pageCount: 6)
        let c2 = try makeTestCbz(named: "Event Part 2.cbz", pageCount: 6)
        let c3 = try makeTestCbz(named: "Event Part 3.cbz", pageCount: 6)

        let store = LibraryStore(directory: tempDir)
        let created = store.createReadingList(name: "Summer Crossover", urls: [c1, c2, c3])
        defer { store.deleteReadingList(id: created.id) }

        // Verify list appears in .readingLists filter
        let listItems = store.libraryItems(filter: .readingLists, searchQuery: "crossover")
        XCTAssertEqual(listItems.count, 1)
        if case .readingListItem(let listRecord, let previews, let count) = listItems[0] {
            XCTAssertEqual(listRecord.name, "Summer Crossover")
            XCTAssertEqual(count, 3)
            XCTAssertEqual(previews, [c1, c2, c3])
        } else {
            XCTFail("Expected .readingListItem")
        }

        // Verify hero button starts as Start Event Part 1
        let detailFresh = ReadingListDetailView(
            listId: created.id,
            library: store,
            onDismiss: {}, jellyfin: listBrowser, catalogue: listCatalogue, unreadOnly: .constant(false)
        )
        XCTAssertEqual(detailFresh.heroButtonText, "Start Event Part 1")

        // Move Event Part 2 UP (-1) so order becomes [c2, c1, c3]
        store.moveComicInReadingList(listId: created.id, url: c2, direction: -1)
        let reordered = store.readingLists.first { $0.id == created.id }
        XCTAssertEqual(reordered?.itemFilenames, [c2.lastPathComponent, c1.lastPathComponent, c3.lastPathComponent])

        // Hero CTA should now target Event Part 2 (#1 in the list)
        let detailAfterReorder = ReadingListDetailView(
            listId: created.id,
            library: store,
            onDismiss: {}, jellyfin: listBrowser, catalogue: listCatalogue, unreadOnly: .constant(false)
        )
        XCTAssertEqual(detailAfterReorder.heroButtonText, "Start Event Part 2")

        // Start reading Event Part 2 (page 2 of 6) -> Continue Event Part 2
        ReadingProgress.set(c2, page: 2, step: -1, total: 6, rtl: false)
        store.refresh()
        XCTAssertEqual(detailAfterReorder.heroButtonText, "Continue Event Part 2")

        // Mark entire reading list read -> Read Event Part 2 again
        store.markReadingListRead(listId: created.id, read: true)
        XCTAssertTrue(ReadingProgress.isCompleted(c1))
        XCTAssertTrue(ReadingProgress.isCompleted(c2))
        XCTAssertTrue(ReadingProgress.isCompleted(c3))
        XCTAssertEqual(detailAfterReorder.heroButtonText, "Read Event Part 2 again")

        // Mark entire reading list unread -> back to Start Event Part 2
        store.markReadingListRead(listId: created.id, read: false)
        XCTAssertFalse(ReadingProgress.isCompleted(c1))
        XCTAssertEqual(detailAfterReorder.heroButtonText, "Start Event Part 2")

        for u in [c1, c2, c3] {
            ReadingProgress.clear(u)
            ComicMetadataStore.clear(u)
        }
    }

    func testMarkAllUndoRestoresExactProgressAndUnopenedComics() throws {
        let urls = ["undo-partial.cbz", "undo-finished.cbz", "undo-unopened.cbz"].map { tempDir.appendingPathComponent($0) }
        defer { urls.forEach(ReadingProgress.clear) }
        ReadingProgress.set(urls[0], page: 3, step: 1, total: 8, rtl: true)
        ReadingProgress.set(urls[1], page: 7, step: -1, total: 8, rtl: false)
        let before = ReadingProgress.snapshot(urls)
        XCTAssertEqual(before.count, 2, "An unopened comic has nothing saved")

        for read in [true, false] {
            let undo = MarkAllUndo(urls: urls, read: read)
            LibraryStore(directory: tempDir).markComicsRead(urls: urls, read: read)
            XCTAssertTrue(urls.allSatisfy { ReadingProgress.isCompleted($0) == read })
            undo.restore()
            XCTAssertEqual(ReadingProgress.get(urls[0])?.page, 3)
            XCTAssertEqual(ReadingProgress.get(urls[0])?.rtl, true)
            XCTAssertFalse(ReadingProgress.isCompleted(urls[0]))
            XCTAssertEqual(ReadingProgress.isCompleted(urls[1]), before[urls[1]]?.isCompleted)
            XCTAssertNil(ReadingProgress.get(urls[2]))
        }
    }

    func testUndoRunsTheGivenRestore() {
        var restored = 0
        let undo = MarkAllUndo(message: "Removed") { restored += 1 }
        XCTAssertEqual(undo.message, "Removed")
        XCTAssertEqual(restored, 0)
        undo.restore()
        XCTAssertEqual(restored, 1)
    }

    func testEditOrderReordersRemovesAndKeepsComicsAddedMeanwhile() {
        let list = ReadingListStore.createList(name: "Edit order", itemFilenames: ["edit-a.cbz", "edit-b.cbz", "edit-c.cbz"])
        defer { ReadingListStore.deleteList(id: list.id) }
        let original = list.itemFilenames
        ReadingListStore.addComics(to: list.id, filenames: ["edit-d.cbz"])

        ReadingListStore.applyEdit(to: list.id, original: original, edited: ["edit-c.cbz", "edit-a.cbz"])

        XCTAssertEqual(ReadingListStore.get(id: list.id)?.itemFilenames, ["edit-c.cbz", "edit-a.cbz", "edit-d.cbz"])
    }

    func testEditOrderDoesNotRestoreAComicDeletedMeanwhile() {
        let list = ReadingListStore.createList(name: "Edit order", itemFilenames: ["edit-a.cbz", "edit-b.cbz"])
        defer { ReadingListStore.deleteList(id: list.id) }
        ReadingListStore.removeComic(from: list.id, filename: "edit-a.cbz")

        ReadingListStore.applyEdit(to: list.id, original: ["edit-a.cbz", "edit-b.cbz"], edited: ["edit-b.cbz", "edit-a.cbz"])

        XCTAssertEqual(ReadingListStore.get(id: list.id)?.itemFilenames, ["edit-b.cbz"])
    }

    // MARK: - 6. Live Device UI Rendering Verification

    func testComicStackCardReadingListCardAndDetailViewsRenderOnDevice() async throws {
        let dp1 = try makeTestCbz(named: "Deadpool #01.cbz", pageCount: 6)
        let dp2 = try makeTestCbz(named: "Deadpool #02.cbz", pageCount: 6)
        let dp3 = try makeTestCbz(named: "Deadpool #03.cbz", pageCount: 6)

        let store = LibraryStore(directory: tempDir)
        let list = store.createReadingList(name: "Marvel Event", urls: [dp1, dp2, dp3])
        defer { store.deleteReadingList(id: list.id) }

        let settings = LeafSettings()

        let stackCard = ComicStackCard(
            seriesName: "Deadpool",
            volume: "1",
            issues: [dp1, dp2, dp3],
            topCoverComic: dp1,
            totalIssues: 3,
            unreadIssues: 2,
            progressFraction: 1.0 / 3.0,
            columns: 2,
            onOpenSeries: {}
        )

        let listCard = ReadingListCard(
            list: list,
            previewUrls: [dp1, dp2, dp3],
            itemCount: 3,
            columns: 2,
            onOpenList: {}
        )

        let seriesDetail = SeriesDetailView(
            seriesName: "Deadpool",
            volume: "1",
            library: store,
            onDismiss: {}, unreadOnly: .constant(false)
        ).environmentObject(settings)

        let listDetail = ReadingListDetailView(
            listId: list.id,
            library: store,
            onDismiss: {}, jellyfin: listBrowser, catalogue: listCatalogue, unreadOnly: .constant(false)
        ).environmentObject(settings)

        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        let host = UIHostingController(rootView: VStack {
            HStack {
                stackCard
                listCard
            }
            seriesDetail
            listDetail
        }.environmentObject(settings))
        window.rootViewController = host
        window.makeKeyAndVisible()

        let exp = expectation(description: "Render stack card, reading list card, and detail views on device")
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) {
            exp.fulfill()
        }
        await fulfillment(of: [exp], timeout: 3.0)

        XCTAssertNotNil(host.view.window)
        window.isHidden = true

        for u in [dp1, dp2, dp3] {
            ReadingProgress.clear(u)
            ComicMetadataStore.clear(u)
        }
    }
}

private extension Data {
    mutating func appendUInt16LE(_ value: UInt16) {
        var le = value.littleEndian
        Swift.withUnsafeBytes(of: &le) { append(contentsOf: $0) }
    }

    mutating func appendUInt32LE(_ value: UInt32) {
        var le = value.littleEndian
        Swift.withUnsafeBytes(of: &le) { append(contentsOf: $0) }
    }
}

@Suite(.serialized)
@MainActor
struct SeriesNameGroupingTests {
    @Test func comicInfoEntitiesPersistAndGroupWithoutDoubleDecoding() throws {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        var urls: [URL] = []
        defer {
            for url in urls { ComicMetadataStore.clear(url) }
            try? FileManager.default.removeItem(at: root)
        }
        for issue in 1...2 {
            let url = root.appendingPathComponent(UUID().uuidString + ".cbz")
            urls.append(url)
            let archive = try Archive(url: url, accessMode: .create)
            let xml = Data("""
                <ComicInfo><Series>Pepper&amp;Carrot</Series><Number>\(issue)</Number>
                <Title>&lt;Tea&gt; &amp;amp; &#x1F955;</Title></ComicInfo>
                """.utf8)
            try archive.addEntry(with: "ComicInfo.xml", type: .file, uncompressedSize: Int64(xml.count)) {
                position, size in xml.subdata(in: Int(position)..<Int(position) + size)
            }
            let metadata = ComicMetadataStore.parseAndStoreIfNeeded(url)
            #expect(metadata.series == "Pepper&Carrot")
            #expect(metadata.title == "<Tea> &amp; 🥕")
            #expect(ComicMetadataStore.get(url) == metadata)
            let saved = try #require(UserDefaults.standard.data(forKey: "leaf.comicMetadata.v1"))
            let persisted = try JSONDecoder().decode([String: ComicMetadataRecord].self, from: saved)
            #expect(persisted[url.lastPathComponent] == metadata)
        }
        let library = LibraryStore(directory: root)
        #expect(library.comics(inSeries: "Pepper&Carrot").count == 2)
        #expect(library.comics(inSeries: "Pepper&amp;Carrot").isEmpty)
        ComicMetadataStore.updateSeries(for: urls, series: "Literal &amp;", volume: nil)
        ComicMetadataStore.backfillMetadataIfNeeded(for: urls)
        #expect(urls.allSatisfy { ComicMetadataStore.get($0)?.series == "Literal &amp;" })
    }

    @Test func groupsAcrossVolumesAndKeepsVolumeMetadata() throws {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        var urls: [URL] = []
        defer {
            for url in urls { ComicMetadataStore.clear(url); ReadingProgress.clear(url) }
            try? FileManager.default.removeItem(at: root)
        }
        for (volume, issue) in [("10", Float(1)), ("2", Float(2)), ("2", Float(1))] {
            let url = root.appendingPathComponent(UUID().uuidString + ".cbz")
            try Data().write(to: url)
            urls.append(url)
            ComicMetadataStore.set(url, metadata: ComicMetadataRecord(
                series: "Example", volume: volume, issueNumber: issue, userModified: true))
        }
        let store = LibraryStore(directory: root)
        for filter in [LibraryFilter.all, .series] {
            let items = store.libraryItems(filter: filter, searchQuery: "").filter {
                if case .readingListItem = $0 { return false }; return true
            }
            #expect(items.count == 1)
            guard case .seriesStack(_, let volume, let issues, _, let total, _, _) = items.first else {
                Issue.record("Expected a single series stack across volumes")
                return
            }
            #expect(volume == nil)
            #expect(total == 3)
            #expect(issues == [urls[2], urls[1], urls[0]])
        }
        #expect(store.comics(inSeries: "EXAMPLE") == [urls[2], urls[1], urls[0]])
        store.addToSeries(urls: [urls[0]], name: "Other")
        #expect(ComicMetadataStore.get(urls[0])?.volume == "10")
        #expect(store.comics(inSeries: "Example").count == 2)
    }
}
