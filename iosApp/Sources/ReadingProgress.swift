import Foundation
import UIKit

/// Per-comic reading progress (resume point + total), persisted in UserDefaults keyed by the
/// comic's filename — the iOS counterpart to Android's Room-backed resume (page *and* panel).
struct Progress: Codable, Equatable, Sendable {
    var page: Int
    var step: Int      // -1 = whole page, else panel index
    var total: Int     // page count, for the library progress readout
    // Reading direction for THIS comic. Optional so older saved data (which lacked the field)
    // still decodes; nil means "never chosen for this comic" → fall back to the global default.
    var rtl: Bool?
    // Saved with the resume point so offline edits can be recovered into the Jellyfin outbox.
    // Legacy entries remain unversioned until the user actually changes progress.
    var localRevision: UUID? = nil
    // Server read/unread intent is independent of the current page (including the last page).
    var completionOverride: Bool? = nil

    var isCompleted: Bool {
        guard total > 0 else { return false }
        if let completionOverride { return completionOverride }
        return total == 1 ? page >= 1 : page >= total - 1
    }

    var fraction: Double {
        if isCompleted { return 1.0 }
        guard total > 1 else { return 0 }
        return min(max(Double(page) / Double(total - 1), 0), 1)
    }

    var percent: Int { Int((fraction * 100).rounded()) }

    /// Opened but never moved past page 1 or marked read: a local resume point, not a sync edit.
    var isUntouchedFirstRead: Bool { localRevision == nil && page == 0 && !isCompleted }
}

/// App-wide reading preferences. The default reading direction is applied to any comic the user
/// hasn't explicitly toggled yet — the global half of "remembered per comic + a global default",
/// matching Android's behaviour.
enum ReadingPrefs {
    private static let directionKey = "leaf.readingDirection.default.rtl"
    private static let fillKey = "leaf.zoomFill"
    private static let legacyDirectionKey = "chika.readingDirection.default.rtl"
    private static let legacyFillKey = "chika.zoomFill"
    private static let defaults = UserDefaults.standard

    static var defaultRightToLeft: Bool {
        get {
            if defaults.object(forKey: directionKey) != nil {
                return defaults.bool(forKey: directionKey)
            }
            return defaults.bool(forKey: legacyDirectionKey)
        }
        set { defaults.set(newValue, forKey: directionKey) }
    }

    /// How tightly a framed panel fills the screen (1.0 = edge-to-edge, lower = more padding).
    /// 0.98 is the cross-platform default; the reader lets the user cycle this for taste.
    static let fillLevels: [Float] = [0.86, 0.92, 0.98, 1.0]
    static var zoomFill: Float {
        get {
            let v = defaults.float(forKey: fillKey)
            if v != 0 { return v }
            let legacyV = defaults.float(forKey: legacyFillKey)
            return legacyV == 0 ? 0.98 : legacyV
        }
        set { defaults.set(newValue, forKey: fillKey) }
    }
}

enum ReadingProgress {
    private static let key = "leaf.progress.v1"
    private static let openedKey = "leaf.lastOpened.v1"
    private static let legacyKey = "chika.progress.v1"
    private static let legacyOpenedKey = "chika.lastOpened.v1"
    private static let defaults = UserDefaults.standard

    private static let lock = NSLock()
    // Defaults observers can synchronously enter SwiftUI. Keeping publication on main
    // prevents a UI callback's synchronous flush from waiting on that same UI lock.
    private static let persistenceQueue = DispatchQueue.main
    private static var inMemoryProgress: [String: Progress]?
    private static var inMemoryOpened: [String: Double]?
    private static var saveWorkItem: DispatchWorkItem?

    static func initializeLifecycleObservers() {
        _ = lifecycleObserverToken
    }

    private static let lifecycleObserverToken: Void = {
        NotificationCenter.default.addObserver(
            forName: UIApplication.willResignActiveNotification,
            object: nil,
            queue: nil
        ) { _ in
            flushSync()
        }
        NotificationCenter.default.addObserver(
            forName: UIApplication.didEnterBackgroundNotification,
            object: nil,
            queue: nil
        ) { _ in
            flushSync()
        }
    }()

    private static func load() -> [String: Progress] {
        lock.lock(); defer { lock.unlock() }
        if let mem = inMemoryProgress { return mem }
        if let data = defaults.data(forKey: key),
           let map = try? JSONDecoder().decode([String: Progress].self, from: data) {
            inMemoryProgress = map
            return map
        }
        if let legacyData = defaults.data(forKey: legacyKey),
           let map = try? JSONDecoder().decode([String: Progress].self, from: legacyData) {
            inMemoryProgress = map
            return map
        }
        inMemoryProgress = [:]
        return [:]
    }

    /// Schedule an asynchronous serialized save, conflating rapid successive page turns.
    private static func scheduleSave() {
        lock.lock()
        saveWorkItem?.cancel()
        let item = DispatchWorkItem { persistCurrentSnapshot() }
        saveWorkItem = item
        lock.unlock()
        persistenceQueue.asyncAfter(deadline: .now() + 0.08, execute: item)
    }

    /// Force synchronous flush of any pending writes to disk on app exit or backgrounding.
    static func flushSync() {
        lock.lock()
        saveWorkItem?.cancel()
        saveWorkItem = nil
        lock.unlock()

        let write = {
            persistCurrentSnapshot()
            defaults.synchronize()
        }
        if Thread.isMainThread { write() }
        else { persistenceQueue.sync(execute: write) }
    }

    /// Called only on main. Read the latest maps when a write executes, so an older
    /// queued save cannot overwrite a newer flush. Defaults callbacks may read progress.
    private static func persistCurrentSnapshot() {
        lock.lock()
        let pMap = inMemoryProgress
        let oMap = inMemoryOpened
        lock.unlock()
        if let pMap, let data = try? JSONEncoder().encode(pMap) {
            defaults.set(data, forKey: key)
        }
        if let oMap, let data = try? JSONEncoder().encode(oMap) {
            defaults.set(data, forKey: openedKey)
        }
    }

    /// Read only persisted edits when materializing pending remote operations.
    static func savedSnapshot() throws -> [String: Progress] {
        guard let data = defaults.data(forKey: key) ?? defaults.data(forKey: legacyKey) else { return [:] }
        return try JSONDecoder().decode([String: Progress].self, from: data)
    }

    static func get(_ url: URL) -> Progress? {
        load()[url.lastPathComponent]
    }

    static func isCompleted(_ url: URL) -> Bool {
        get(url)?.isCompleted ?? false
    }

    /// Effective reading direction for a comic: its saved choice if any, else the global default.
    static func readingDirection(_ url: URL) -> Bool {
        get(url)?.rtl ?? ReadingPrefs.defaultRightToLeft
    }

    /// Sets and prompts durable persistence for this comic's progress.
    /// `isEdit: false` keeps an untouched first read unversioned so Jellyfin sync can adopt the server position.
    static func set(_ url: URL, page: Int, step: Int, total: Int, rtl: Bool, completed: Bool? = nil, isEdit: Bool = true) {
        initializeLifecycleObservers()
        lock.lock()
        if inMemoryProgress == nil {
            _ = inMemoryProgressLocked()
        }
        let previous = inMemoryProgress?[url.lastPathComponent]
        var updated = Progress(page: page, step: step, total: total, rtl: rtl)
        let samePage = previous?.page == page && previous?.total == total
        updated.completionOverride = completed ?? (samePage ? previous?.completionOverride : nil)
        // Direction/panel changes do not create a new remote page intent.
        if !isEdit && previous?.localRevision == nil {
            updated.localRevision = nil
        } else {
            updated.localRevision = samePage && previous?.isCompleted == updated.isCompleted
                ? previous?.localRevision : UUID()
        }
        inMemoryProgress?[url.lastPathComponent] = updated
        lock.unlock()
        scheduleSave()
    }

    /// Apply a fetched state only if the reader has not changed since the request began.
    /// The supplied revision is already recorded in the sync store, so it must not be enqueued.
    static func applyRemote(_ url: URL, expected: Progress?, position: JellyfinProgressStore.Position,
                            revision: UUID) -> Bool {
        lock.lock()
        let current = inMemoryProgressLocked()[url.lastPathComponent]
        guard current == expected else { lock.unlock(); return false }
        var progress = Progress(page: position.pageCount == 1 && position.completed ? 1 : position.pageIndex,
            step: -1, total: position.pageCount, rtl: current?.rtl, localRevision: revision)
        progress.completionOverride = position.completed
        inMemoryProgress?[url.lastPathComponent] = progress
        lock.unlock()
        flushSync()
        return true
    }

    /// Resynchronizes total page count and clamps progress if an archive changed.
    static func resyncTotalIfNeeded(_ url: URL, actualTotal: Int) {
        guard actualTotal > 0 else { return }
        lock.lock()
        if inMemoryProgress == nil { _ = inMemoryProgressLocked() }
        let filename = url.lastPathComponent
        if var current = inMemoryProgress?[filename] {
            if current.total != actualTotal || current.page >= actualTotal || current.step != -1 {
                let previous = current
                let wasCompleted = current.isCompleted
                current.total = actualTotal
                current.step = -1
                if wasCompleted {
                    current.page = actualTotal == 1 ? 1 : actualTotal - 1
                } else {
                    current.page = min(max(current.page, 0), actualTotal - 1)
                }
                // Keep a previously edited resume point recoverable after page-count correction.
                // Untouched legacy progress still does not imply a new remote edit.
                if current.localRevision != nil,
                   current.page != previous.page || current.total != previous.total {
                    current.localRevision = UUID()
                }
                inMemoryProgress?[filename] = current
                lock.unlock()
                scheduleSave()
                return
            }
        }
        lock.unlock()
    }

    static func snapshot(_ urls: [URL]) -> [URL: Progress] {
        let all = load()
        return urls.reduce(into: [:]) { $0[$1] = all[$1.lastPathComponent] }
    }

    /// Puts back a snapshot exactly, sync revision included, so undoing a bulk change never looks
    /// like a new edit to Jellyfin. A comic missing from the snapshot returns to never opened.
    static func restore(_ saved: [URL: Progress], for urls: [URL]) {
        lock.lock()
        if inMemoryProgress == nil { _ = inMemoryProgressLocked() }
        for url in urls { inMemoryProgress?[url.lastPathComponent] = saved[url] }
        lock.unlock()
        flushSync()
    }

    static func clear(_ url: URL) {
        lock.lock()
        if inMemoryProgress == nil { _ = inMemoryProgressLocked() }
        if inMemoryOpened == nil { _ = inMemoryOpenedLocked() }
        inMemoryProgress?.removeValue(forKey: url.lastPathComponent)
        inMemoryOpened?.removeValue(forKey: url.lastPathComponent)
        lock.unlock()
        flushSync()
    }

    // MARK: - Recency (most-recently-opened ordering, matching Android's `ORDER BY lastOpened DESC`)

    /// Records that a comic was just opened/imported, so the library can order by recency.
    static func markOpened(_ url: URL) {
        initializeLifecycleObservers()
        lock.lock()
        if inMemoryOpened == nil { _ = inMemoryOpenedLocked() }
        inMemoryOpened?[url.lastPathComponent] = Date().timeIntervalSince1970
        lock.unlock()
        persistenceQueue.async { persistCurrentSnapshot() }
    }

    /// Sets explicit last-opened timestamp (e.g. when restoring from backup).
    static func setOpenedAt(_ url: URL, timestamp: Double) {
        initializeLifecycleObservers()
        lock.lock()
        if inMemoryOpened == nil { _ = inMemoryOpenedLocked() }
        inMemoryOpened?[url.lastPathComponent] = timestamp
        lock.unlock()
        persistenceQueue.async { persistCurrentSnapshot() }
    }

    /// Last-opened timestamp for a comic (0 if never opened) — the library sort key.
    static func openedAt(_ url: URL) -> Double {
        lock.lock(); defer { lock.unlock() }
        if let mem = inMemoryOpened { return mem[url.lastPathComponent] ?? 0 }
        return inMemoryOpenedLocked()[url.lastPathComponent] ?? 0
    }

    private static func inMemoryProgressLocked() -> [String: Progress] {
        if let mem = inMemoryProgress { return mem }
        if let data = defaults.data(forKey: key),
           let map = try? JSONDecoder().decode([String: Progress].self, from: data) {
            inMemoryProgress = map
            return map
        }
        if let legacyData = defaults.data(forKey: legacyKey),
           let map = try? JSONDecoder().decode([String: Progress].self, from: legacyData) {
            inMemoryProgress = map
            return map
        }
        inMemoryProgress = [:]
        return [:]
    }

    private static func inMemoryOpenedLocked() -> [String: Double] {
        if let mem = inMemoryOpened { return mem }
        if let data = defaults.data(forKey: openedKey),
           let map = try? JSONDecoder().decode([String: Double].self, from: data) {
            inMemoryOpened = map
            return map
        }
        if let legacyData = defaults.data(forKey: legacyOpenedKey),
           let map = try? JSONDecoder().decode([String: Double].self, from: legacyData) {
            inMemoryOpened = map
            return map
        }
        inMemoryOpened = [:]
        return [:]
    }
}
