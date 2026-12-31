import SwiftUI
import Metal
import LeafShared

/// Contiguous reading unit for display: single page or side-by-side spread.
struct DisplaySpread: Equatable {
    let firstPage: Int
    let secondPage: Int?
    let firstImage: UIImage?
    let secondImage: UIImage?
    let isSpread: Bool

    var isReady: Bool {
        if isSpread {
            return firstImage != nil && secondImage != nil
        }
        return firstImage != nil
    }

    static func == (lhs: DisplaySpread, rhs: DisplaySpread) -> Bool {
        lhs.firstPage == rhs.firstPage &&
        lhs.secondPage == rhs.secondPage &&
        lhs.isSpread == rhs.isSpread &&
        lhs.isReady == rhs.isReady
    }
}

/// Whole-page CBZ/CBR reader with Leaf chrome: branded header (back + title + status chips),
/// two-page spread support, pinch-to-zoom (1x-5x), pan when zoomed or fit-to-width,
/// responsive tap zones, smooth interactive page drag flipping, and bottom scrubber.
struct ReaderView: View {
    let comicURL: URL
    var openingCover: UIImage? = nil
    var linkedFile: LinkedComic? = nil
    var onLocateLinkedFile: ((URL) async throws -> LinkedComic)? = nil
    var onLinkedFileOpened: ((LinkedComic) -> Void)? = nil

    #if LEAF_GUIDED_PREVIEW
    @State private var guidedPreviewOpen = false
    #endif
    @State private var replacementLink: LinkedComic?
    @State private var coverRequestedFor: LinkedComic?
    @State private var showingLocate = false
    @State private var resolvingLink = false
    private var activeLink: LinkedComic? { replacementLink ?? linkedFile }
    private var readsExternalFile: Bool { linkedFile != nil }

    private enum LoadState {
        case loading
        case failed(String)
        case ready(PageLoader)
    }

    private static let ioQueue = DispatchQueue(label: "leaf.reader.io", qos: .userInitiated)

    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.displayScale) private var displayScale
    @State private var viewportSize: CGSize = .zero
    @StateObject private var dismissal = ReaderDismissMotion()
    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject private var settings: LeafSettings
    @ObservedObject private var covers = CoverLoader.shared
    @State private var hasReloaded = false
    @State private var loadedRevision: [CoverLoader.Revision]?
    @State private var state: LoadState = .loading
    @State private var page = 0
    @State private var pageCount = 1
    // DIG-20: stays true until this session leaves page 1 of a comic with no tracked progress.
    @State private var untouchedFirstRead = false

    // Display spreads: current page/spread and preloaded adjacent spreads for instant transitions
    @State private var currentSpread: DisplaySpread?
    @State private var nextSpread: DisplaySpread?
    @State private var prevSpread: DisplaySpread?

    // Skeuomorphic 3D page curl state
    @StateObject private var curlAnimator = CurlAnimator()

    @State private var rightToLeft = false
    @State private var showChrome = false
    @State private var loadToken = 0
    @State private var pendingTurnPage: Int?
    @State private var readerTitle = ""
    @State private var widePages: Set<Int> = []
    @State private var sizesKnownThrough = 0

    // Manual zoom/pan (pinch to zoom, drag to pan when zoomed)
    @State private var zoom: CGFloat = 1
    @State private var steadyZoom: CGFloat = 1
    @State private var pan: CGSize = .zero
    @State private var steadyPan: CGSize = .zero

    // Page scrubber state
    @State private var scrub: Double = 0
    @State private var scrubbing = false

    private var title: String {
        activeLink?.title ?? readerTitle
    }
    private var isReady: Bool { if case .ready = state { return true }; return false }

    private var currentLoader: PageLoader? {
        if case .ready(let l) = state { return l }
        return nil
    }

    private var isSpread: Bool {
        currentSpread?.isSpread == true && currentSpread?.secondImage != nil
    }

    private func isSpreadActive(for size: CGSize) -> Bool {
        let isLandscape = size.width > size.height
        return CameraTransformKt.resolveSpreadLayout(
            isLandscape: isLandscape,
            portraitSpread: settings.portraitSpread,
            landscapeSpread: settings.landscapeSpread
        )
    }

    private func resolveSpread(for targetPage: Int, in loader: PageLoader, spreadActive: Bool) -> ReaderSpread? {
        guard targetPage >= 0, targetPage < loader.pageCount else { return nil }
        if !spreadActive || targetPage == 0 {
            return ReaderSpread(first: Int32(targetPage), second: nil)
        }
        while sizesKnownThrough < min(targetPage + 1, loader.pageCount - 1) {
            let index = sizesKnownThrough + 1
            let size = loader.pageSize(index)
            if size.width > size.height && size.height > 0 {
                widePages.insert(index)
            }
            sizesKnownThrough = index
        }
        var kotlinSet = Set<KotlinInt>()
        for p in widePages { kotlinSet.insert(KotlinInt(int: Int32(p))) }
        return CameraTransformKt.resolveReaderSpread(
            page: Int32(targetPage),
            pageCount: Int32(loader.pageCount),
            widePages: kotlinSet
        )
    }

    var body: some View {
        ZStack {
            Leaf.ink.ignoresSafeArea()
            switch state {
            case .loading:
                if let openingCover, !hasReloaded {
                    GeometryReader { screen in
                        renderSinglePage(image: openingCover, panX: 0, panY: 0, zoom: 1, container: screen.size)
                    }
                    .ignoresSafeArea()
                } else {
                    VStack(spacing: 16) {
                        ProgressView().tint(Leaf.ochre)
                    }
                }
            case .failed(let message):
                VStack(spacing: 10) {
                    Image(systemName: "exclamationmark.triangle").foregroundColor(Leaf.ochre)
                    Text(message).leafControlFont(14).foregroundColor(Leaf.cream)
                        .multilineTextAlignment(.center)
                    if linkedFile == nil { Button("Retry") { load() }.frame(minHeight: 44) }
                    if linkedFile != nil {
                        if resolvingLink { ProgressView().tint(Leaf.ochre) }
                        HStack(spacing: 16) {
                            Button("Retry") { load() }.frame(minHeight: 44)
                            Button("Locate File") { showingLocate = true }.frame(minHeight: 44)
                        }
                        .disabled(resolvingLink)
                    }
                }
                .padding()
            case .ready(let loader):
                GeometryReader { screen in
                    readerBody(loader, size: screen.size)
                        .onAppear { updateViewport(screen.size, loader: loader) }
                        .onChange(of: screen.size) { updateViewport($0, loader: loader) }
                }
                .ignoresSafeArea()
            }
        }
        .overlay(alignment: .topLeading) {
            if !isReady {
                Button { dismiss() } label: {
                    Label("Back", systemImage: "chevron.left")
                        .leafControlFont(15, weight: 600).padding(.horizontal, 14)
                        .frame(minHeight: 44).foregroundColor(Leaf.cream)
                        .background(Leaf.leafPrimary).clipShape(Capsule())
                }
                .accessibilityLabel("Back").padding(12)
            }
        }
        .overlay(alignment: .topTrailing) {
            if !showChrome && isReady {
                HStack(spacing: 8) {
                #if LEAF_GUIDED_PREVIEW
                if UIDevice.current.userInterfaceIdiom == .pad, !isSpread,
                   let image = currentSpread?.firstImage, image.size.width <= image.size.height {
                    Button("Guided View") { guidedPreviewOpen = true }
                        .font(.headline).padding(.horizontal, 14).frame(minHeight: 44)
                        .foregroundColor(Leaf.cream).background(Leaf.leafPrimary).clipShape(Capsule())
                }
                #endif
                Button { setChromeVisible(true) } label: {
                    Label("Controls", systemImage: "slider.horizontal.3")
                        .leafControlFont(14, weight: 700)
                        .padding(.horizontal, 14).frame(minHeight: 44)
                        .foregroundColor(Leaf.cream).background(Leaf.leafPrimary)
                        .clipShape(Capsule())
                }
                .buttonStyle(.plain).padding(12)
                .accessibilityIdentifier("ShowReaderControls")
                .accessibilityLabel("Show reader controls")
                .accessibilityAction(named: Text("Next page")) { turnPage(forward: true) }
                .accessibilityAction(named: Text("Previous page")) { turnPage(forward: false) }
                .accessibilityAction(named: Text("Close comic")) { dismiss() }
                }
            }
        }
        #if LEAF_GUIDED_PREVIEW
        .accessibilityHidden(guidedPreviewOpen)
        .overlay {
            if guidedPreviewOpen {
                if let spread = currentSpread, spread.firstPage == page, !spread.isSpread, let image = spread.firstImage {
                    GuidedIPadPreview(image: image, page: page + 1, pageCount: pageCount, rtl: rightToLeft,
                                      turn: { turnPage(forward: $0) }, close: { guidedPreviewOpen = false })
                        .id(page)
                } else {
                    ZStack {
                        Color.black.ignoresSafeArea()
                        Button("Back to reader") { guidedPreviewOpen = false }.foregroundStyle(.white)
                    }
                }
            }
        }
        #endif
        .overlay(alignment: .top) {
            if showChrome && isReady {
                topBar.transition(.move(edge: .top).combined(with: .opacity))
            }
        }
        .overlay(alignment: .bottom) {
            if showChrome && isReady && pageCount > 1 {
                bottomBar.transition(.move(edge: .bottom).combined(with: .opacity))
            }
        }
        .allowsHitTesting(!dismissal.committed)
        .preferredColorScheme(.dark)
        .navigationBarHidden(true)
        .accessibilityAction(.escape) {
            #if LEAF_GUIDED_PREVIEW
            if guidedPreviewOpen {
                guidedPreviewOpen = false
                return
            }
            #endif
            dismiss()
        }
        .onAppear { dismissal.reduceMotion = reduceMotion }
        .onChange(of: reduceMotion) { value in
            dismissal.reduceMotion = value
            dismissal.reset()
            curlAnimator.reset()
        }
        .statusBarHidden(!showChrome)
        .task(id: covers.revisions(for: [comicURL])) { load() }
        .onChange(of: currentSpread?.isReady) { ready in
            guard ready == true, let link = activeLink, coverRequestedFor != link else { return }
            coverRequestedFor = link
            onLinkedFileOpened?(link)
        }
        .fileImporter(isPresented: $showingLocate, allowedContentTypes: LinkedFilesStore.supportedTypes) { result in
            guard let onLocateLinkedFile else { return }
            resolvingLink = true
            let token = loadToken
            Task { @MainActor in
                defer { resolvingLink = false }
                do {
                    let replacement = try await onLocateLinkedFile(result.get())
                    guard token == loadToken else { return }
                    replacementLink = replacement
                    load()
                } catch {
                    if token == loadToken, (error as? CocoaError)?.code != .userCancelled {
                        state = .failed(String(localized: "Could not relink this comic: \(error.localizedDescription)"))
                    }
                }
            }
        }
        .onChange(of: scenePhase) { phase in
            if phase != .active { dismissal.reset() }
        }
        .onDisappear {
            loadToken &+= 1
            dismissal.reset()
            persist()
            ReadingProgress.flushSync()
        }
    }

    private func load() {
        readerTitle = ComicMetadataStore.readerTitle(for: comicURL)
        loadToken &+= 1
        pendingTurnPage = nil
        currentSpread = nil; nextSpread = nil; prevSpread = nil
        widePages = []; sizesKnownThrough = 0
        curlAnimator.reset()
        resetZoom()
        scrubbing = false
        hasReloaded = loadedRevision != nil
        loadedRevision = covers.revisions(for: [comicURL])
        untouchedFirstRead = ReadingProgress.get(comicURL)?.isUntouchedFirstRead ?? true
        if let link = activeLink {
            state = .loading
            let token = loadToken
            Self.ioQueue.async {
                let result = Result {
                    let url = try link.resolveURL()
                    return PageLoader(archive: try CbzArchive(url: url, readInPlace: true, reopeningBookmark: true))
                }
                DispatchQueue.main.async {
                    guard token == loadToken else { return }
                    switch result {
                    case .success(let loader): finishLoading(loader)
                    case .failure: failExternalRead()
                    }
                }
            }
        } else {
            state = .loading
            let token = loadToken
            Self.ioQueue.async {
                let result = Result { PageLoader(archive: try CbzArchive(url: comicURL)) }
                DispatchQueue.main.async {
                    guard token == loadToken else { return }
                    switch result {
                    case .success(let loader): finishLoading(loader)
                    case .failure(let error):
                        state = .failed(String(localized: "Could not open archive: \(error.localizedDescription)"))
                    }
                }
            }
        }
    }

    private func failExternalRead() {
        loadToken &+= 1
        currentSpread = nil; nextSpread = nil; prevSpread = nil
        state = .failed(String(localized: "This linked comic is unavailable. Check Files and retry, or locate the original file."))
    }

    private func finishLoading(_ loader: PageLoader) {
        guard loader.pageCount > 0 else {
            if readsExternalFile { failExternalRead() }
            else { state = .failed(String(localized: "No image pages found in this archive")) }
            return
        }
        pageCount = loader.pageCount
        // Linked files use their stable synthetic progress URL, not the provider path.
        ReadingProgress.resyncTotalIfNeeded(comicURL, actualTotal: pageCount)
        rightToLeft = ReadingProgress.readingDirection(comicURL)
        if let saved = ReadingProgress.get(comicURL) {
            page = min(max(saved.page, 0), pageCount - 1)
        }
        if let r = LeafDebug.env("LEAF_DEBUG_RTL") { rightToLeft = (r == "1") }
        if let p = LeafDebug.env("LEAF_DEBUG_PAGE"), let pi = Int(p) {
            page = min(max(pi, 0), pageCount - 1)
        }
        state = .ready(loader)
        ReadingProgress.markOpened(comicURL)
        loadCurrentAndAdjacent(loader: loader, targetPage: page)
    }

    private func resetZoom() {
        zoom = 1; steadyZoom = 1; pan = .zero; steadyPan = .zero
    }

    private func persist() {
        // A replaced archive's old reader must not overwrite reconciled progress.
        guard isReady, loadedRevision == covers.revisions(for: [comicURL]) else { return }
        // A single-page comic uses page 1 as its completed marker, while displaying page 0.
        let savedPage = pageCount == 1 && ReadingProgress.isCompleted(comicURL) ? 1 : page
        if page != 0 { untouchedFirstRead = false }
        ReadingProgress.set(comicURL, page: savedPage, step: -1, total: pageCount, rtl: rightToLeft,
                            isEdit: !untouchedFirstRead)
    }

    private func loadSpreadImages(
        loader: PageLoader,
        spread: ReaderSpread?,
        completion: @escaping (DisplaySpread?) -> Void
    ) {
        guard let spread = spread else {
            completion(nil)
            return
        }
        let first = Int(spread.first)
        let second = spread.second != nil ? Int(spread.second!.int32Value) : nil
        let isSpread = second != nil

        Self.ioQueue.async {
            let img1 = loader.loadPage(first)
            let img2 = second != nil ? loader.loadPage(second!) : nil
            let ds = DisplaySpread(
                firstPage: first,
                secondPage: second,
                firstImage: img1,
                secondImage: img2,
                isSpread: isSpread
            )
            DispatchQueue.main.async {
                PageCurlRenderer.shared.prewarmTextures(for: [img1, img2])
                completion(ds)
            }
        }
    }

    private func updateViewport(_ size: CGSize, loader: PageLoader) {
        guard size.width > 0, size.height > 0, size != viewportSize else { return }
        viewportSize = size
        // A resize cancels the old turn rather than committing its now-obsolete destination.
        curlAnimator.reset()
        dismissal.reset()
        scrubbing = false
        scrub = Double(page)
        nextSpread = nil
        prevSpread = nil
        loadCurrentAndAdjacent(loader: loader, targetPage: page)
    }

    private func loadCurrentAndAdjacent(loader: PageLoader, targetPage: Int) {
        guard viewportSize.width > 0, viewportSize.height > 0 else { return }
        let spreadActive = isSpreadActive(for: viewportSize)
        guard let currS = resolveSpread(for: targetPage, in: loader, spreadActive: spreadActive) else { return }
        let currFirst = Int(currS.first)
        let currSecond = currS.second.map { Int($0.int32Value) }

        resetZoom()
        persist()

        loadToken &+= 1
        pendingTurnPage = nil
        let token = loadToken

        // Reuse preloaded next or prev if matching
        if let next = nextSpread, next.firstPage == currFirst, next.secondPage == currSecond, next.isReady {
            currentSpread = next
        } else if let prev = prevSpread, prev.firstPage == currFirst, prev.secondPage == currSecond, prev.isReady {
            currentSpread = prev
        } else {
            currentSpread = nil
            loadSpreadImages(loader: loader, spread: currS) { spread in
                guard token == self.loadToken else { return }
                if self.readsExternalFile, spread?.isReady != true { self.failExternalRead() }
                else { self.currentSpread = spread }
            }
        }
        PageCurlRenderer.shared.prewarmTextures(for: [currentSpread?.firstImage, currentSpread?.secondImage])

        let nextTarget = Int(currS.after)
        let nextS = (nextTarget < loader.pageCount) ? resolveSpread(for: nextTarget, in: loader, spreadActive: spreadActive) : nil

        let prevTarget = currFirst - 1
        let prevS = (prevTarget >= 0) ? resolveSpread(for: prevTarget, in: loader, spreadActive: spreadActive) : nil

        loadSpreadImages(loader: loader, spread: nextS) { ds in
            guard token == self.loadToken else { return }
            self.nextSpread = ds
        }
        loadSpreadImages(loader: loader, spread: prevS) { ds in
            guard token == self.loadToken else { return }
            self.prevSpread = ds
        }
    }

    @ViewBuilder
    private func renderSpread(
        firstImage: UIImage,
        secondImage: UIImage,
        panX: CGFloat,
        panY: CGFloat,
        zoom: CGFloat,
        container: CGSize
    ) -> some View {
        let leftImg = !rightToLeft ? firstImage : secondImage
        let rightImg = !rightToLeft ? secondImage : firstImage
        let leftW = Int32(leftImg.cgImage?.width ?? Int(leftImg.size.width))
        let leftH = Int32(leftImg.cgImage?.height ?? Int(leftImg.size.height))
        let rightW = Int32(rightImg.cgImage?.width ?? Int(rightImg.size.width))
        let rightH = Int32(rightImg.cgImage?.height ?? Int(rightImg.size.height))

        let spreadDraw = CameraTransformKt.computeSpreadDraw(
            page1W: leftW, page1H: leftH,
            page2W: rightW, page2H: rightH,
            containerW: Float(container.width),
            containerH: Float(container.height),
            fill: 0.98,
            fitMode: settings.pageFitMode
        )

        // Left page
        Image(uiImage: leftImg)
            .resizable()
            .frame(width: CGFloat(leftW), height: CGFloat(leftH))
            .modifier(SpreadPageFraming(
                pageLeft: CGFloat(spreadDraw.left1),
                pageTop: CGFloat(spreadDraw.top1),
                scaledWidth: CGFloat(spreadDraw.width1),
                scaledHeight: CGFloat(spreadDraw.height1),
                zoom: zoom,
                panX: panX,
                panY: panY,
                container: container
            ))

        // Right page
        Image(uiImage: rightImg)
            .resizable()
            .frame(width: CGFloat(rightW), height: CGFloat(rightH))
            .modifier(SpreadPageFraming(
                pageLeft: CGFloat(spreadDraw.left2),
                pageTop: CGFloat(spreadDraw.top2),
                scaledWidth: CGFloat(spreadDraw.width2),
                scaledHeight: CGFloat(spreadDraw.height2),
                zoom: zoom,
                panX: panX,
                panY: panY,
                container: container
            ))

        // Center book spine shadow
        let cx = container.width / 2
        let spineX = cx + (CGFloat(spreadDraw.left2) - cx) * zoom + panX
        let spineH = CGFloat(spreadDraw.totalHeight) * zoom
        let spineTop = (container.height / 2) + (CGFloat(spreadDraw.boundTop) - (container.height / 2)) * zoom + panY
        Rectangle()
            .fill(
                LinearGradient(
                    colors: [.black.opacity(0.35), .clear],
                    startPoint: .center,
                    endPoint: .leading
                )
            )
            .frame(width: 8, height: spineH)
            .position(x: spineX, y: spineTop + spineH / 2)
            .allowsHitTesting(false)
    }

    @ViewBuilder
    private func renderSinglePage(
        image: UIImage,
        panX: CGFloat,
        panY: CGFloat,
        zoom: CGFloat,
        container: CGSize
    ) -> some View {
        let w = Int32(image.cgImage?.width ?? Int(image.size.width))
        let h = Int32(image.cgImage?.height ?? Int(image.size.height))
        Image(uiImage: image)
            .resizable()
            .frame(width: CGFloat(w), height: CGFloat(h))
            .modifier(CameraFraming(
                camL: 0, camT: 0, camR: 1, camB: 1,
                zoom: zoom,
                panX: panX,
                panY: panY,
                container: container,
                fitMode: settings.pageFitMode
            ))
    }

    @ViewBuilder
    private func renderDisplaySpread(
        _ spread: DisplaySpread,
        panX: CGFloat,
        panY: CGFloat,
        zoom: CGFloat,
        container: CGSize
    ) -> some View {
        if spread.isSpread, let first = spread.firstImage, let second = spread.secondImage {
            renderSpread(
                firstImage: first,
                secondImage: second,
                panX: panX,
                panY: panY,
                zoom: zoom,
                container: container
            )
        } else if let first = spread.firstImage {
            renderSinglePage(
                image: first,
                panX: panX,
                panY: panY,
                zoom: zoom,
                container: container
            )
        }
    }

    private var groundClearColor: MTLClearColor {
        if colorScheme == .light {
            return MTLClearColor(red: 250.0 / 255, green: 250.0 / 255, blue: 247.0 / 255, alpha: 1)
        }
        if settings.amoled {
            return MTLClearColor(red: 0, green: 0, blue: 0, alpha: 1.0)
        }
        return MTLClearColor(red: 20.0 / 255.0, green: 25.0 / 255.0, blue: 28.0 / 255.0, alpha: 1.0)
    }

    @ViewBuilder
    private func readerBody(_ loader: PageLoader, size: CGSize) -> some View {
        let isPeeling = (
            curlAnimator.direction != nil &&
            (curlAnimator.isAnimating || curlAnimator.progress > 0.001) &&
            ReaderTurnLogic.isCurlGestureEnabled(zoom: zoom)
        )
        let activeTurnKind = isPeeling ? (curlAnimator.direction.flatMap { resolveTurnKind(direction: $0, loader: loader, size: size) }) : nil
        let effectiveProgress: CGFloat = {
            guard let turnKind = activeTurnKind, let dir = curlAnimator.direction else { return 0 }
            return computeEffectiveProgress(kind: turnKind, direction: dir, rawProgress: curlAnimator.progress)
        }()

        ZStack(alignment: .topLeading) {
            // Keep resting page / spread mounted underneath so there is zero view-swap flicker
            if let current = currentSpread {
                renderDisplaySpread(
                    current,
                    panX: pan.width,
                    panY: pan.height,
                    zoom: zoom,
                    container: size
                )
            }

            // Persistent Metal curl layer (hidden when idle, opaque when actively curling)
            PageCurlView(
                kind: activeTurnKind,
                progress: effectiveProgress,
                clearColor: groundClearColor
            )
            .frame(width: size.width, height: size.height)
            .allowsHitTesting(false)
        }
        .frame(width: size.width, height: size.height, alignment: .topLeading)
        .clipped()
        .overlay {
            if currentSpread == nil {
                if let openingCover, !hasReloaded, page == 0 {
                    renderSinglePage(image: openingCover, panX: 0, panY: 0, zoom: 1, container: size)
                } else {
                    ProgressView().tint(Leaf.ochre)
                }
            }
        }
        .scaleEffect(reduceMotion ? 1 : 1 - CGFloat(ReaderDismissGesture.shared.progress(deltaY: Float(dismissal.offset.height), viewportHeight: Float(size.height))) * 0.08)
        .rotationEffect(.degrees(reduceMotion ? 0 : Double(min(max(dismissal.offset.width / max(size.width, 1) * 14, -10), 10))))
        .offset(reduceMotion ? .zero : dismissal.offset)
        // Unified gesture layer: pinch-to-zoom, pan when zoomed, tap zones, and drag-to-flip
        .overlay {
            ReaderGestures(
                size: size,
                isZoomed: !ReaderTurnLogic.isCurlGestureEnabled(zoom: zoom),
                onTap: { location, sz in
                    tapZone(x: location.x, width: sz.width, in: loader)
                },
                onDoubleTap: {
                    withAnimation(.easeOut(duration: 0.22)) {
                        resetZoom()
                    }
                },
                onPinchChanged: { scale in
                    dismissal.cancelGesture()
                    if curlAnimator.direction == nil {
                        zoom = min(max(steadyZoom * scale, 1), 5)
                    }
                },
                onPinchEnded: {
                    if zoom <= 1.01 {
                        resetZoom()
                    } else {
                        steadyZoom = zoom
                    }
                },
                onPanChanged: { t in
                    guard !dismissal.committed else { return }
                    dismissal.change(t)
                    if dismissal.intent == .dismiss { return }
                    if dismissal.intent != .horizontal {
                        let raw = CGSize(width: steadyPan.width + t.width, height: steadyPan.height + t.height)
                        pan = clampPan(raw, viewSize: size)
                        return
                    }
                    if ReaderTurnLogic.isCurlGestureEnabled(zoom: zoom) {
                        guard !curlAnimator.isAnimating else { return }
                        let spreadActive = isSpreadActive(for: size)
                        let s = resolveSpread(for: page, in: loader, spreadActive: spreadActive)
                        let canAdvance = Int(s?.after ?? Int32(page + 1)) < loader.pageCount
                        let canGoBack = Int(s?.first ?? Int32(page)) > 0

                        if curlAnimator.direction == nil {
                            if let dir = ReaderTurnLogic.resolveDragDirection(translationX: t.width, rightToLeft: rightToLeft) {
                                let canTurn = (dir == .forward) ? canAdvance : canGoBack
                                if canTurn {
                                    let isForward = (dir == .forward)
                                    let target: Int
                                    if isForward {
                                        target = Int(s?.after ?? Int32(page + 1))
                                    } else {
                                        let prevDoc = Int(s?.first ?? Int32(page)) - 1
                                        let prevS = (prevDoc >= 0) ? resolveSpread(for: prevDoc, in: loader, spreadActive: spreadActive) : nil
                                        target = Int(prevS?.first ?? Int32(prevDoc))
                                    }
                                    let targetSpreadS = (target >= 0 && target < loader.pageCount) ? resolveSpread(for: target, in: loader, spreadActive: spreadActive) : nil
                                    let destination = isForward ? nextSpread : prevSpread
                                    guard !reduceMotion, destination?.firstPage == target, destination?.isReady == true else { return }
                                    curlAnimator.direction = dir
                                }
                            }
                        }

                        if let activeDir = curlAnimator.direction {
                            let dragDist = ReaderTurnLogic.computeDragDistance(translationX: t.width, direction: activeDir, rightToLeft: rightToLeft)
                            let curDragT = ReaderTurnLogic.computeDragProgress(dragDistance: dragDist, screenWidth: size.width)
                            curlAnimator.updateInteractive(direction: activeDir, progress: curDragT)
                        }

                        if settings.pageFitMode == .fitWidth {
                            let raw = CGSize(width: 0, height: steadyPan.height + t.height)
                            pan = clampPan(raw, viewSize: size)
                        }
                    } else {
                        let raw = CGSize(width: steadyPan.width + t.width, height: steadyPan.height + t.height)
                        pan = clampPan(raw, viewSize: size)
                    }
                },
                onPanEnded: { translation, velocity, maxTouches in
                    if dismissal.intent == .dismiss {
                        dismissal.release(velocity: velocity, height: size.height) { dismiss() }
                    } else if dismissal.intent == .horizontal && maxTouches == 1 {
                        handlePanEnd(translation: translation, velocity: velocity, maxTouches: maxTouches, in: loader, size: size)
                    } else {
                        steadyPan = pan
                    }
                },
                onPanBegan: { touches in
                    dismissal.begin(eligible: canDismiss(in: size) && curlAnimator.direction == nil, touches: touches)
                },
                onPanCancelled: {
                    dismissal.cancelGesture()
                    curlAnimator.reset()
                    steadyPan = pan
                },
                onMultipleTouches: {
                    dismissal.cancelGesture()
                    if !curlAnimator.isAnimating { curlAnimator.reset() }
                }
            )
            .frame(width: size.width, height: size.height)
            .contentShape(Rectangle())
            .accessibilityIdentifier("ReaderCanvas")
            .allowsHitTesting(currentSpread?.isReady == true && size == viewportSize)
        }
    }

    private func canDismiss(in size: CGSize) -> Bool {
        guard zoom <= 1.05, let current = currentSpread, let first = current.firstImage else { return false }
        let height: CGFloat
        if current.isSpread, let second = current.secondImage {
            let draw = CameraTransformKt.computeSpreadDraw(
                page1W: Int32(first.cgImage?.width ?? Int(first.size.width)),
                page1H: Int32(first.cgImage?.height ?? Int(first.size.height)),
                page2W: Int32(second.cgImage?.width ?? Int(second.size.width)),
                page2H: Int32(second.cgImage?.height ?? Int(second.size.height)),
                containerW: Float(size.width), containerH: Float(size.height),
                fill: 0.98, fitMode: settings.pageFitMode)
            height = CGFloat(draw.totalHeight)
        } else {
            height = CGFloat(computeSinglePageDraw(for: first, in: size).scaledHeight)
        }
        return height * zoom <= size.height + 1 / max(displayScale, 1)
    }

    private var pageStatus: String {
        guard let loader = currentLoader else { return ReaderTurnLogic.formatPageStatus(page: page, pageCount: pageCount) }
        let spreadActive = isSpreadActive(for: viewportSize)
        let s = resolveSpread(for: page, in: loader, spreadActive: spreadActive)
        let first = Int(s?.first ?? Int32(page))
        let second = s?.second != nil ? Int(s!.second!.int32Value) : nil
        return ReaderTurnLogic.formatPageStatus(
            page: page,
            pageCount: pageCount,
            firstPage: first,
            secondPage: second,
            isSpread: isSpread
        )
    }

    private func setChromeVisible(_ visible: Bool) {
        withAnimation(reduceMotion ? nil : .easeInOut(duration: 0.2)) { showChrome = visible }
    }

    private func turnPage(forward: Bool) {
        guard let loader = currentLoader else { return }
        performTurn(forward: forward, in: loader, width: viewportSize.width)
    }

    private var canGoPrevious: Bool { page > 0 }
    private var canGoNext: Bool {
        guard let loader = currentLoader else { return false }
        let spread = resolveSpread(for: page, in: loader, spreadActive: isSpreadActive(for: viewportSize))
        return Int(spread?.after ?? Int32(page + 1)) < pageCount
    }

    private var topBar: some View {
        HStack(spacing: 12) {
            Button { dismiss() } label: {
                Image(systemName: "chevron.left").font(.system(size: 18, weight: .bold))
                    .frame(width: 44, height: 44).contentShape(Rectangle())
            }
            .accessibilityIdentifier("BackButton").accessibilityLabel("Close comic")
            VStack(alignment: .leading, spacing: 4) {
                Text(title).leafControlFont(17, weight: 700).lineLimit(2)
                    .accessibilityIdentifier("TopBarTitle")
                Text(pageStatus).leafControlFont(13).lineLimit(2)
                    .accessibilityIdentifier("PageStatus")
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            Menu {
                Button {
                    if viewportSize.width > viewportSize.height { settings.landscapeSpread.toggle() }
                    else { settings.portraitSpread.toggle() }
                    if let loader = currentLoader { loadCurrentAndAdjacent(loader: loader, targetPage: page) }
                } label: {
                    Text(isSpreadActive(for: viewportSize) ? "Page layout: Two-page spread" : "Page layout: Single page")
                }
                .accessibilityIdentifier("SpreadChip")
                Button {
                    settings.pageFitMode = settings.pageFitMode == .fitPage ? .fitWidth : .fitPage
                    resetZoom()
                } label: { Text(settings.pageFitMode == .fitWidth ? "Page fit: Fit to width" : "Page fit: Fit to page") }
                .accessibilityIdentifier("FitModeChip")
                Button {
                    rightToLeft.toggle(); persist()
                    if let loader = currentLoader { loadCurrentAndAdjacent(loader: loader, targetPage: page) }
                } label: { Text(rightToLeft ? "Reading direction: Right to left" : "Reading direction: Left to right") }
                .accessibilityIdentifier("DirectionChip")
            } label: {
                Image(systemName: "slider.horizontal.3").font(.system(size: 20, weight: .semibold))
                    .frame(width: 44, height: 44).contentShape(Rectangle())
            }
            .accessibilityLabel("Reading options").accessibilityIdentifier("ReaderOptions")
        }
        .foregroundColor(Leaf.cream)
        .padding(.horizontal, 12).padding(.vertical, 8)
        .frame(maxWidth: .infinity)
        .background(Leaf.leafPrimary.ignoresSafeArea(edges: [.top, .horizontal]))
    }

    private var bottomBar: some View {
        VStack(spacing: 4) {
            if pendingTurnPage != nil { ProgressView("Opening page…").tint(Leaf.ochre).leafControlFont(13) }
            Text(scrubbing ? String(localized: "Page \(Int(scrub.rounded()) + 1)/\(pageCount)") : pageStatus)
                .leafControlFont(14, weight: 600)
                .accessibilityIdentifier("PageCoin")
                .frame(maxWidth: .infinity, alignment: .trailing)
            HStack(spacing: 8) {
                Button { turnPage(forward: false) } label: {
                    Image(systemName: rightToLeft ? "chevron.right" : "chevron.left")
                        .frame(width: 44, height: 44).contentShape(Rectangle())
                }
                .disabled(!canGoPrevious || pendingTurnPage != nil).accessibilityLabel("Previous page").accessibilityIdentifier("PreviousPage")
                ComicScrubberSlider(value: $scrub, range: 0...Double(max(pageCount - 1, 0)), onEditingChanged: { editing in
                    scrubbing = editing
                    if !editing {
                        page = Int(scrub.rounded()); curlAnimator.reset()
                        if let loader = currentLoader { loadCurrentAndAdjacent(loader: loader, targetPage: page) }
                    }
                })
                .accessibilityIdentifier("ComicScrubberSlider")
                Button { turnPage(forward: true) } label: {
                    Image(systemName: rightToLeft ? "chevron.left" : "chevron.right")
                        .frame(width: 44, height: 44).contentShape(Rectangle())
                }
                .disabled(!canGoNext || pendingTurnPage != nil).accessibilityLabel("Next page").accessibilityIdentifier("NextPage")
            }
        }
        .foregroundColor(Leaf.cream)
        .padding(.horizontal, 16).padding(.top, 10).padding(.bottom, 8)
        .frame(maxWidth: .infinity)
        .background(Leaf.ink.ignoresSafeArea(edges: [.bottom, .horizontal]))
        .onAppear { if !scrubbing { scrub = Double(page) } }
        .onChange(of: page) { if !scrubbing { scrub = Double($0) } }
    }

    private func computeEffectiveProgress(kind: TurnKind, direction: CurlDirection, rawProgress: CGFloat) -> CGFloat {
        switch kind {
        case .single:
            return (direction == .backward) ? (1.0 - rawProgress) : rawProgress
        case .spread:
            return rawProgress
        }
    }

    private func computeSinglePageDraw(for image: UIImage, in size: CGSize) -> PageDraw {
        CameraTransformKt.computePageDraw(
            camera: Panel.companion.FULL_PAGE,
            bitmapW: Int32(image.cgImage?.width ?? Int(image.size.width)),
            bitmapH: Int32(image.cgImage?.height ?? Int(image.size.height)),
            containerW: Float(size.width),
            containerH: Float(size.height),
            fill: 0.98,
            fitMode: settings.pageFitMode
        )
    }

    private func resolveTurnKind(direction: CurlDirection, loader: PageLoader, size: CGSize) -> TurnKind? {
        guard let current = currentSpread, let currFirstImg = current.firstImage else { return nil }
        let isForward = (direction == .forward)

        if isSpread, let currSecondImg = current.secondImage {
            let spreadActive = isSpreadActive(for: size)
            let s = resolveSpread(for: page, in: loader, spreadActive: spreadActive)
            let targetPage = isForward ? Int(s?.after ?? Int32(page + 1)) : (Int(s?.first ?? Int32(page)) - 1)
            let destSpread = (targetPage >= 0 && targetPage < loader.pageCount) ? resolveSpread(for: targetPage, in: loader, spreadActive: spreadActive) : nil

            let mapping = CameraTransformKt.computeSpreadTurnMapping(
                pageIndex: Int32(current.firstPage),
                secondPageIndex: current.secondPage != nil ? KotlinInt(int: Int32(current.secondPage!)) : nil,
                pageCount: Int32(loader.pageCount),
                rightToLeft: rightToLeft,
                isForward: isForward,
                destination: destSpread
            )
            guard let mapping = mapping else { return nil }

            func getImg(_ docIndex: Int?) -> UIImage? {
                guard let doc = docIndex, doc >= 0, doc < loader.pageCount else { return nil }
                if doc == current.firstPage { return current.firstImage }
                if doc == current.secondPage { return current.secondImage }
                if let next = nextSpread {
                    if doc == next.firstPage { return next.firstImage }
                    if doc == next.secondPage { return next.secondImage }
                }
                if let prev = prevSpread {
                    if doc == prev.firstPage { return prev.firstImage }
                    if doc == prev.secondPage { return prev.secondImage }
                }
                return loader.loadPage(doc)
            }

            guard let staticImg = getImg(Int(mapping.staticPageDocIndex)),
                  let movingFrontImg = getImg(Int(mapping.movingFrontDocIndex)) else {
                return nil
            }
            let movingBackImg = getImg(Int(mapping.movingBackDocIndex))
            let underneathImg = mapping.underneathDocIndex != nil ? getImg(Int(mapping.underneathDocIndex!.int32Value)) : nil

            let leftImg = !rightToLeft ? currFirstImg : currSecondImg
            let rightImg = !rightToLeft ? currSecondImg : currFirstImg
            let currDraw = CameraTransformKt.computeSpreadDraw(
                page1W: Int32(leftImg.cgImage?.width ?? Int(leftImg.size.width)),
                page1H: Int32(leftImg.cgImage?.height ?? Int(leftImg.size.height)),
                page2W: Int32(rightImg.cgImage?.width ?? Int(rightImg.size.width)),
                page2H: Int32(rightImg.cgImage?.height ?? Int(rightImg.size.height)),
                containerW: Float(size.width),
                containerH: Float(size.height),
                fill: 0.98,
                fitMode: settings.pageFitMode
            )

            let destTargetSpread = isForward ? nextSpread : prevSpread
            let destFirstImg = destTargetSpread?.firstImage ?? (destSpread != nil ? loader.loadPage(Int(destSpread!.first)) : nil)
            let destSecondImg = destTargetSpread?.secondImage ?? (destSpread?.second != nil ? loader.loadPage(Int(destSpread!.second!.int32Value)) : nil)

            let destinationDraw: SpreadDraw
            if let destFirst = destFirstImg, let destSecond = destSecondImg {
                let targetLeft = !rightToLeft ? destFirst : destSecond
                let targetRight = !rightToLeft ? destSecond : destFirst
                destinationDraw = CameraTransformKt.computeSpreadDraw(
                    page1W: Int32(targetLeft.cgImage?.width ?? Int(targetLeft.size.width)),
                    page1H: Int32(targetLeft.cgImage?.height ?? Int(targetLeft.size.height)),
                    page2W: Int32(targetRight.cgImage?.width ?? Int(targetRight.size.width)),
                    page2H: Int32(targetRight.cgImage?.height ?? Int(targetRight.size.height)),
                    containerW: Float(size.width),
                    containerH: Float(size.height),
                    fill: 0.98,
                    fitMode: settings.pageFitMode
                )
            } else if let destFirst = destFirstImg {
                let draw = computeSinglePageDraw(for: destFirst, in: size)
                let landingLeft = mapping.isPeelingFromRight
                let spine = landingLeft ? draw.left + draw.scaledWidth : draw.left
                destinationDraw = SpreadDraw(
                    left1: draw.left, top1: draw.top,
                    width1: landingLeft ? draw.scaledWidth : 0, height1: draw.scaledHeight,
                    left2: spine, top2: draw.top,
                    width2: landingLeft ? 0 : draw.scaledWidth, height2: draw.scaledHeight,
                    totalWidth: draw.scaledWidth, totalHeight: draw.scaledHeight,
                    boundLeft: draw.left, boundTop: draw.top
                )
            } else {
                destinationDraw = currDraw
            }

            return .spread(
                spread: currDraw,
                destinationSpread: destinationDraw,
                staticImage: staticImg,
                movingFrontImage: movingFrontImg,
                movingBackImage: movingBackImg,
                underneathImage: underneathImg,
                mapping: mapping,
                userScale: zoom,
                userPanX: pan.width,
                userPanY: pan.height
            )
        } else {
            let currDraw = computeSinglePageDraw(for: currFirstImg, in: size)

            if isForward {
                let underneathImg = nextSpread?.firstImage ?? ((current.firstPage + 1 < loader.pageCount) ? loader.loadPage(current.firstPage + 1) : nil)
                let bottomDraw = underneathImg.map { computeSinglePageDraw(for: $0, in: size) }
                return .single(
                    topImage: currFirstImg,
                    bottomImage: underneathImg,
                    draw: currDraw,
                    bottomDraw: bottomDraw,
                    isPeelingFromRight: !rightToLeft
                )
            } else {
                let unrollingImg = prevSpread?.firstImage ?? ((current.firstPage - 1 >= 0) ? loader.loadPage(current.firstPage - 1) : nil)
                guard let topImg = unrollingImg else { return nil }
                let topDraw = computeSinglePageDraw(for: topImg, in: size)
                return .single(
                    topImage: topImg,
                    bottomImage: currFirstImg,
                    draw: topDraw,
                    bottomDraw: currDraw,
                    isPeelingFromRight: !rightToLeft
                )
            }
        }
    }

    // Tap zones: left third turns back (or next if RTL), right third turns forward (or back if RTL),
    // center third toggles chrome. If zoomed in, tap toggles chrome anywhere.
    private func tapZone(x: CGFloat, width: CGFloat, in loader: PageLoader) {
        guard !dismissal.committed else { return }
        if !ReaderTurnLogic.isCurlGestureEnabled(zoom: zoom) {
            setChromeVisible(!showChrome)
            return
        }
        if let dir = ReaderTurnLogic.resolveTapZone(x: x, width: width, rightToLeft: rightToLeft) {
            performTurn(forward: dir == .forward, in: loader, width: width)
        } else {
            guard !curlAnimator.isAnimating && curlAnimator.direction == nil else { return }
            setChromeVisible(!showChrome)
        }
    }

    private func performTurn(forward: Bool, in loader: PageLoader, width: CGFloat) {
        if curlAnimator.isAnimating {
            curlAnimator.completeImmediately()
        }
        guard !curlAnimator.isAnimating && curlAnimator.direction == nil else { return }
        let spreadActive = isSpreadActive(for: viewportSize)
        let s = resolveSpread(for: page, in: loader, spreadActive: spreadActive)

        let target: Int
        if forward {
            target = Int(s?.after ?? Int32(page + 1))
            guard target < loader.pageCount else { return }
        } else {
            let prevDoc = Int(s?.first ?? Int32(page)) - 1
            guard prevDoc >= 0 else { return }
            let prevS = resolveSpread(for: prevDoc, in: loader, spreadActive: spreadActive)
            target = Int(prevS?.first ?? Int32(prevDoc))
        }

        let dir: CurlDirection = forward ? .forward : .backward

        let targetSpreadS = resolveSpread(for: target, in: loader, spreadActive: spreadActive)

        // A cache miss never decodes on the gesture/main thread. Resume only if this turn is still current.
        let destination = forward ? nextSpread : prevSpread
        if destination?.firstPage != target || destination?.isReady != true {
            guard pendingTurnPage == nil else { return }
            pendingTurnPage = target
            let token = loadToken
            let origin = page
            let viewport = viewportSize
            loadSpreadImages(loader: loader, spread: targetSpreadS) { loaded in
                guard token == loadToken, origin == page, viewport == viewportSize else { return }
                pendingTurnPage = nil
                guard loaded?.isReady == true else {
                    state = .failed(String(localized: "Could not open this page. Retry or go back."))
                    return
                }
                if forward { nextSpread = loaded } else { prevSpread = loaded }
                performTurn(forward: forward, in: loader, width: width)
            }
            return
        }

        guard !reduceMotion && PageCurlRenderer.shared.isAvailable else {
            let incoming = forward ? self.nextSpread : self.prevSpread
            if let incoming, incoming.isReady {
                self.currentSpread = incoming
            }
            self.page = target
            self.resetZoom()
            self.persist()
            self.preloadAdjacent(for: target, targetSpreadS: targetSpreadS, in: loader)
            return
        }

        curlAnimator.start(from: 0, to: 1.0, duration: 0.26, direction: dir) { completed in
            if completed {
                let incoming = forward ? self.nextSpread : self.prevSpread
                if let incoming, incoming.isReady {
                    self.currentSpread = incoming
                }
                self.page = target
                self.resetZoom()
                self.persist()
                self.curlAnimator.reset()
                self.preloadAdjacent(for: target, targetSpreadS: targetSpreadS, in: loader)
            } else {
                self.curlAnimator.reset()
            }
        }
    }

    private func preloadAdjacent(for target: Int, targetSpreadS: ReaderSpread?, in loader: PageLoader) {
        loadToken &+= 1
        pendingTurnPage = nil
        let token = loadToken
        let spreadActive = isSpreadActive(for: viewportSize)
        let newNextTarget = Int(targetSpreadS?.after ?? Int32(target + 1))
        let newNextS = (newNextTarget < loader.pageCount) ? self.resolveSpread(for: newNextTarget, in: loader, spreadActive: spreadActive) : nil
        let newPrevTarget = target - 1
        let newPrevS = (newPrevTarget >= 0) ? self.resolveSpread(for: newPrevTarget, in: loader, spreadActive: spreadActive) : nil

        self.loadSpreadImages(loader: loader, spread: newNextS) { ds in
            if self.page == target && self.loadToken == token { self.nextSpread = ds }
        }
        self.loadSpreadImages(loader: loader, spread: newPrevS) { ds in
            if self.page == target && self.loadToken == token { self.prevSpread = ds }
        }
    }

    private func handlePanEnd(translation: CGSize, velocity: CGSize, maxTouches: Int, in loader: PageLoader, size: CGSize) {
        if ReaderTurnLogic.isCurlGestureEnabled(zoom: zoom) {
            guard !curlAnimator.isAnimating else { return }
            guard let activeDir = curlAnimator.direction else {
                curlAnimator.reset()
                if maxTouches == 1, abs(translation.width) > abs(translation.height),
                   let direction = ReaderTurnLogic.resolveDragDirection(translationX: translation.width, rightToLeft: rightToLeft),
                   ReaderTurnLogic.shouldSettle(dragDistance: abs(translation.width), screenWidth: size.width, velocity: abs(velocity.width)) {
                    performTurn(forward: direction == .forward, in: loader, width: size.width)
                }
                return
            }
            let dragX = translation.width
            let velX = velocity.width
            let W = size.width

            let spreadActive = isSpreadActive(for: size)
            let s = resolveSpread(for: page, in: loader, spreadActive: spreadActive)
            let isForward = (activeDir == .forward)

            let target: Int
            if isForward {
                target = Int(s?.after ?? Int32(page + 1))
            } else {
                let prevDoc = Int(s?.first ?? Int32(page)) - 1
                let prevS = (prevDoc >= 0) ? resolveSpread(for: prevDoc, in: loader, spreadActive: spreadActive) : nil
                target = Int(prevS?.first ?? Int32(prevDoc))
            }
            let targetSpreadS = (target >= 0 && target < loader.pageCount) ? resolveSpread(for: target, in: loader, spreadActive: spreadActive) : nil

            let dragDist = ReaderTurnLogic.computeDragDistance(translationX: dragX, direction: activeDir, rightToLeft: rightToLeft)
            let vel = !rightToLeft ? (isForward ? -velX : velX) : (isForward ? velX : -velX)
            let settle = ReaderTurnLogic.shouldSettle(dragDistance: dragDist, screenWidth: W, velocity: vel)

            if settle && target >= 0 && target < loader.pageCount {
                let remaining = 1.0 - curlAnimator.progress
                let animDuration = max(0.26 * Double(remaining), 0.10)
                curlAnimator.start(from: curlAnimator.progress, to: 1.0, duration: animDuration, direction: activeDir) { completed in
                    if completed {
                        let incoming = isForward ? self.nextSpread : self.prevSpread
                        if let incoming, incoming.isReady {
                            self.currentSpread = incoming
                        }
                        self.page = target
                        self.resetZoom()
                        self.persist()
                        self.curlAnimator.reset()
                        self.preloadAdjacent(for: target, targetSpreadS: targetSpreadS, in: loader)
                    } else {
                        self.curlAnimator.reset()
                    }
                }
            } else {
                let animDuration = max(0.22 * Double(curlAnimator.progress), 0.08)
                curlAnimator.start(from: curlAnimator.progress, to: 0.0, duration: animDuration, direction: activeDir) { _ in
                    self.curlAnimator.reset()
                }
            }
        } else {
            steadyPan = pan
        }
    }

    private func clampPan(_ raw: CGSize, viewSize: CGSize) -> CGSize {
        let cw = viewSize.width, ch = viewSize.height
        if isSpread, let current = currentSpread, let leftImg = current.firstImage, let rightImg = current.secondImage {
            let leftW = Int32(leftImg.cgImage?.width ?? Int(leftImg.size.width))
            let leftH = Int32(leftImg.cgImage?.height ?? Int(leftImg.size.height))
            let rightW = Int32(rightImg.cgImage?.width ?? Int(rightImg.size.width))
            let rightH = Int32(rightImg.cgImage?.height ?? Int(rightImg.size.height))
            let spread = CameraTransformKt.computeSpreadDraw(
                page1W: leftW, page1H: leftH,
                page2W: rightW, page2H: rightH,
                containerW: Float(cw),
                containerH: Float(ch),
                fill: 0.98,
                fitMode: settings.pageFitMode
            )
            let totalW = CGFloat(spread.totalWidth) * zoom
            let totalH = CGFloat(spread.totalHeight) * zoom
            let baseLeft = cw / 2 + (CGFloat(spread.boundLeft) - cw / 2) * zoom
            let baseTop = ch / 2 + (CGFloat(spread.boundTop) - cw / 2) * zoom
            let x: CGFloat = totalW <= cw ? 0 : min(max(raw.width, cw - totalW - baseLeft), -baseLeft)
            let y: CGFloat = totalH <= ch ? 0 : min(max(raw.height, ch - totalH - baseTop), -baseTop)
            return CGSize(width: x, height: y)
        } else if let current = currentSpread, let img = current.firstImage {
            let w = Int32(img.cgImage?.width ?? Int(img.size.width))
            let h = Int32(img.cgImage?.height ?? Int(img.size.height))
            let draw = CameraTransformKt.computePageDraw(
                camera: Panel.companion.FULL_PAGE,
                bitmapW: w,
                bitmapH: h,
                containerW: Float(cw),
                containerH: Float(ch),
                fill: 0.98,
                fitMode: settings.pageFitMode
            )
            let scaledW = CGFloat(draw.scaledWidth) * zoom
            let scaledH = CGFloat(draw.scaledHeight) * zoom
            let baseLeft = cw / 2 + (CGFloat(draw.left) - cw / 2) * zoom
            let baseTop = ch / 2 + (CGFloat(draw.top) - ch / 2) * zoom
            let x: CGFloat = scaledW <= cw ? 0 : min(max(raw.width, cw - scaledW - baseLeft), -baseLeft)
            let y: CGFloat = scaledH <= ch ? 0 : min(max(raw.height, ch - scaledH - baseTop), -baseTop)
            return CGSize(width: x, height: y)
        }
        return .zero
    }
}

/// Frames a single page inside the container according to camera and fitMode.
private struct CameraFraming: GeometryEffect {
    var camL: CGFloat, camT: CGFloat, camR: CGFloat, camB: CGFloat
    var zoom: CGFloat
    var panX: CGFloat, panY: CGFloat
    var container: CGSize
    var fitMode: PageFitMode

    var animatableData: AnimatablePair<
        AnimatablePair<AnimatablePair<CGFloat, CGFloat>, AnimatablePair<CGFloat, CGFloat>>,
        AnimatablePair<CGFloat, AnimatablePair<CGFloat, CGFloat>>
    > {
        get {
            AnimatablePair(
                AnimatablePair(AnimatablePair(camL, camT), AnimatablePair(camR, camB)),
                AnimatablePair(zoom, AnimatablePair(panX, panY)))
        }
        set {
            camL = newValue.first.first.first
            camT = newValue.first.first.second
            camR = newValue.first.second.first
            camB = newValue.first.second.second
            zoom = newValue.second.first
            panX = newValue.second.second.first
            panY = newValue.second.second.second
        }
    }

    func effectValue(size: CGSize) -> ProjectionTransform {
        let draw = CameraTransformKt.computePageDraw(
            camera: Panel(left: Float(camL), top: Float(camT), right: Float(camR), bottom: Float(camB)),
            bitmapW: Int32(max(size.width, 1)),
            bitmapH: Int32(max(size.height, 1)),
            containerW: Float(container.width),
            containerH: Float(container.height),
            fill: 0.98,
            fitMode: fitMode
        )
        let s = CGFloat(draw.scaledWidth) / max(size.width, 1)
        let cx = container.width / 2, cy = container.height / 2
        let left = cx + (CGFloat(draw.left) - cx) * zoom + panX
        let top = cy + (CGFloat(draw.top) - cy) * zoom + panY
        return ProjectionTransform(
            CGAffineTransform(translationX: left, y: top).scaledBy(x: s * zoom, y: s * zoom))
    }
}

/// Frames one page of a two-page spread side-by-side inside the container.
private struct SpreadPageFraming: GeometryEffect {
    var pageLeft: CGFloat
    var pageTop: CGFloat
    var scaledWidth: CGFloat
    var scaledHeight: CGFloat
    var zoom: CGFloat
    var panX: CGFloat, panY: CGFloat
    var container: CGSize

    func effectValue(size: CGSize) -> ProjectionTransform {
        let s = (scaledWidth / max(size.width, 1)) * zoom
        let sy = (scaledHeight / max(size.height, 1)) * zoom
        let cx = container.width / 2, cy = container.height / 2
        let left = cx + (pageLeft - cx) * zoom + panX
        let top = cy + (pageTop - cy) * zoom + panY
        return ProjectionTransform(
            CGAffineTransform(translationX: left, y: top).scaledBy(x: s, y: sy))
    }
}

/// Custom comic scrubber slider styled with Leaf colors.
struct ComicScrubberSlider: View {
    @Binding var value: Double
    let range: ClosedRange<Double>
    let onEditingChanged: (Bool) -> Void

    var body: some View {
        GeometryReader { geo in
            let w = geo.size.width
            let total = range.upperBound - range.lowerBound
            let fraction = max(0, min(1, (value - range.lowerBound) / max(total, 1)))

            ZStack(alignment: .leading) {
                Capsule()
                    .fill(Leaf.cream.opacity(0.20))
                    .frame(height: 4)

                Capsule()
                    .fill(Leaf.ochre)
                    .frame(width: max(w * CGFloat(fraction), 0), height: 4)

                Circle()
                    .fill(Leaf.ochre)
                    .frame(width: 16, height: 16)
                    .overlay(Circle().stroke(Leaf.ink, lineWidth: 2))
                    .comicShadow(offset: 1.5, color: .black.opacity(0.4), corner: 8)
                    .offset(x: max(0, min(w - 16, w * CGFloat(fraction) - 8)))
            }
            .frame(maxHeight: .infinity)
            .contentShape(Rectangle())
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { gesture in
                        onEditingChanged(true)
                        let newFraction = max(0, min(1, gesture.location.x / max(w, 1)))
                        value = range.lowerBound + Double(newFraction) * total
                    }
                    .onEnded { _ in
                        onEditingChanged(false)
                    }
            )
        }
        .frame(height: 44)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("PAGE")
        .accessibilityValue(Text("Page \(Int(value.rounded()) + 1)/\(Int(range.upperBound) + 1)"))
        .accessibilityAdjustableAction { direction in
            let delta: Double
            switch direction {
            case .increment: delta = 1
            case .decrement: delta = -1
            @unknown default: return
            }
            let next = min(range.upperBound, max(range.lowerBound, value.rounded() + delta))
            guard next != value else { return }
            // Commit through the same page-loading path used when a drag ends.
            onEditingChanged(true)
            value = next
            onEditingChanged(false)
        }
        .accessibilityIdentifier("ComicScrubberSlider")
    }
}
