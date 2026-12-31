import SwiftUI
import LeafShared

/// ObservableObject supports Leaf's iOS 16 minimum. All operations use async tasks.
@MainActor
final class SmbBrowserModel: ObservableObject {
    @Published private(set) var state = SmbBrowserState.companion.empty()
    @Published private(set) var busy = false
    @Published private(set) var cancelling = false
    @Published private(set) var message: String?
    @Published private(set) var summary: SmbBatchSummary?
    /// The import the wren is carrying. It stays, landed, until it is dismissed.
    @Published private(set) var delivery: Delivery?
    private var failedEntries: [SmbEntry] = []
    private var collision = ComicImportCollision.keepBoth
    private var task: Task<Void, Never>?
    private let transport: SmbTransport
    private var profile: SmbProfile?
    private var retryPath = ""

    init(transport: SmbTransport = SmbTransport(factory: { try NativeSmbSession(connection: $0, password: $1) })) {
        self.transport = transport
    }

    func configure(_ profile: SmbProfile?) {
        guard !busy else { return }
        if self.profile != profile {
            state = SmbBrowserLogic.shared.reset(state: state)
            self.profile = profile
            summary = nil
            delivery = nil
            message = nil
        }
        if profile != nil { navigate("") }
    }

    func navigate(_ path: String) {
        guard !busy, let profile else { return }
        do { state = try SmbBrowserLogic.shared.begin(state: state, path: path) }
        catch { message = String(localized: "This folder path is invalid."); return }
        retryPath = path
        let generation = state.generation
        let pending = state.pendingPath ?? ""
        busy = true
        message = nil
        task = Task {
            defer { finish() }
            do {
                let config = try profile.configuration()
                let remote = try SmbPaths.shared.join(base: config.basePath, relative: pending)
                let wire = try await transport.list(profile.connection(), path: remote)
                try Task.checkCancellation()
                state = SmbBrowserLogic.shared.complete(state: state, generation: generation,
                    entries: SmbSharedAdapter.entries(wire, parent: pending))
            } catch is CancellationError {
                // cancel() has already invalidated the generation.
            } catch {
                let failure = SmbTransportError.map(error)
                state = SmbBrowserLogic.shared.fail(state: state, generation: generation, failure: failure.sharedFailure)
                if state.generation == generation { message = failure.localizedDescription }
            }
        }
    }

    func retry() { navigate(retryPath) }

    func up() {
        guard let parent = try? SmbPaths.shared.parent(path: state.path) else { return }
        navigate(parent)
    }

    func toggle(_ entry: SmbEntry) {
        guard !busy else { return }
        state = SmbBrowserLogic.shared.toggle(state: state, path: entry.path)
    }

    func selectAll() {
        guard !busy else { return }
        state = SmbBrowserLogic.shared.selectAll(state: state)
    }

    func clearSelection() {
        guard !busy else { return }
        state = SmbBrowserLogic.shared.clearSelection(state: state)
    }

    func cancel() {
        state = SmbBrowserLogic.shared.cancel(state: state)
        guard busy else { return }
        cancelling = true
        delivery?.detail = String(localized: "Cancelling and cleaning up…")
        task?.cancel()
        // The task remains owned until actual IO and local publication have finished.
    }

    func waitForIdle() async { await task?.value }

    func importSelected(library: LibraryStore, collision: ComicImportCollision) {
        run(state.entries.filter { state.selectedPaths.contains($0.path) }, library: library, collision: collision)
    }

    /// Imports only the comics that failed, with the same choice for existing comics.
    func retryFailed(library: LibraryStore) {
        guard delivery?.lost == true else { return }
        run(failedEntries, library: library, collision: collision)
    }

    func dismissDelivery() {
        guard delivery?.landed == true else { return }
        delivery = nil
        summary = nil
    }

    private func run(_ entries: [SmbEntry], library: LibraryStore, collision: ComicImportCollision) {
        guard !busy, let profile, !entries.isEmpty else { return }
        busy = true
        self.collision = collision
        failedEntries = []
        delivery = Delivery(total: entries.count)
        summary = nil
        message = nil
        let operationID = UUID()
        batchID = operationID
        task = Task {
            defer { batchID = nil; finish() }
            var result = SmbBatchSummary(total: entries.count)
            do {
                let config = try profile.configuration()
                let connection = try profile.connection()
                let batchTransport = try await transport.snapshot(for: connection)
                for (index, entry) in entries.enumerated() {
                    try Task.checkCancellation()
                    let title = (entry.name as NSString).deletingPathExtension
                    delivery?.start(title, number: index + 1)
                    let fileID = UUID()
                    transferID = fileID
                    transferStarted = Date()
                    do {
                        let remote = try SmbPaths.shared.join(base: config.basePath, relative: entry.path)
                        _ = try await SmbComicImport.run(transport: batchTransport, connection: connection,
                            remotePath: remote, originalName: entry.name,
                            expectedBytes: entry.sizeBytes > 0 ? entry.sizeBytes : nil,
                            library: library, collision: collision) { progress in
                                Task { @MainActor in
                                    guard self.batchID == operationID, self.transferID == fileID, !self.cancelling else { return }
                                    self.updateProgress(progress)
                                }
                            }
                        result.imported += 1
                        delivery?.delivered = result.imported
                    } catch is CancellationError { throw CancellationError() }
                    catch {
                        // Native exception text may include addresses or account information.
                        let detail = (error as? ComicImportError)?.localizedDescription
                            ?? String(localized: "Could not download or prepare this comic.")
                        result.failures.append(SmbBatchSummary.Failure(name: entry.name, message: detail))
                        failedEntries.append(entry)
                        delivery?.fail(title, reason: detail)
                    }
                }
            } catch is CancellationError { }
            catch { message = String(localized: "Check the saved SMB connection and try again.") }
            summary = result
            // A stopped batch keeps the plain summary, which counts what was left.
            if result.unprocessed == 0 { delivery?.land() } else { delivery = nil }
            state = SmbBrowserLogic.shared.clearSelection(state: state)
        }
    }

    private var batchID: UUID?
    private var transferID: UUID?
    private var transferStarted = Date()

    private func updateProgress(_ progress: SmbImportProgress) {
        let phase: SmbImportPhase
        let transfer: SmbTransferProgress
        switch progress {
        case .downloading(let bytes, let total):
            let elapsed = max(0.001, Date().timeIntervalSince(transferStarted))
            let rate = Int64(Double(bytes) / elapsed)
            let downloaded = ByteCountFormatter.string(fromByteCount: bytes, countStyle: .file)
            let speed = ByteCountFormatter.string(fromByteCount: rate, countStyle: .file)
            delivery?.detail = String(localized: "Downloading \(downloaded) · \(speed)/s")
            phase = .downloading
            transfer = SmbTransferProgress(bytesTransferred: bytes, totalBytes: total ?? 0, bytesPerSec: rate)
        case .preparing:
            delivery?.detail = String(localized: "Preparing comic…")
            phase = .preparing
            transfer = SmbTransferProgress(bytesTransferred: 1, totalBytes: 1, bytesPerSec: 0)
        case .publishing:
            delivery?.detail = String(localized: "Adding to library…")
            phase = .importing
            transfer = SmbTransferProgress(bytesTransferred: 1, totalBytes: 1, bytesPerSec: 0)
        }
        // The wren crosses once per comic, so this is the current comic's share alone.
        delivery?.fraction = LeafShared.SmbImportProgress.shared.fraction(completed: 0, count: 1,
                                                                        transfer: transfer, phase: phase)?.doubleValue
    }

    private func finish() {
        busy = false
        cancelling = false
        task = nil
        transferID = nil
    }
}

struct SmbBatchSummary {
    struct Failure: Identifiable {
        let id = UUID()
        let name: String
        let message: String
    }
    let total: Int
    var imported = 0
    var failures: [Failure] = []
    var unprocessed: Int { total - imported - failures.count }
}
