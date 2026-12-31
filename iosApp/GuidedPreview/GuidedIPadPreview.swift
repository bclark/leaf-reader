import CryptoKit
import LeafShared
import SwiftUI

private final class GuidedPageScanner: @unchecked Sendable {
    static let shared = GuidedPageScanner()
    private let queue = DispatchQueue(label: "leaf.guided.inference", qos: .userInitiated)
    private let size = 576
    private lazy var model: URL? = {
        guard let url = Bundle.main.url(forResource: "guided-model", withExtension: "onnx"),
              let bytes = try? Data(contentsOf: url, options: .mappedIfSafe),
              SHA256.hash(data: bytes).description.hasSuffix(
                "38d42cd9717359914aa40376ec554c7741e4abf37c989ce8a16e6c7c9bc37a29") else { return nil }
        return url
    }()

    struct Result: Sendable {
        let stops: [CGRect]
        let raw: [CGRect]
        let partial: Bool
        let status: String
    }

    func scan(_ image: CGImage, rtl: Bool) async -> Result {
        await withCheckedContinuation { continuation in
            queue.async { continuation.resume(returning: self.scanPage(image, rtl: rtl)) }
        }
    }

    private func raster(_ image: CGImage, width: Int, height: Int) -> [UInt8]? {
        var bytes = [UInt8](repeating: 255, count: width * height * 4)
        let ok = bytes.withUnsafeMutableBytes { pixels -> Bool in
            guard let context = CGContext(
                data: pixels.baseAddress, width: width, height: height, bitsPerComponent: 8,
                bytesPerRow: width * 4, space: CGColorSpaceCreateDeviceRGB(),
                bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
            ) else { return false }
            context.interpolationQuality = .medium
            context.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
            return true
        }
        return ok ? bytes : nil
    }

    private func predictions(_ image: CGImage, model: URL) -> (KotlinFloatArray, KotlinFloatArray)? {
        guard let bytes = raster(image, width: size, height: size) else { return nil }
        let plane = size * size
        let mean: [Float] = [0.485, 0.456, 0.406]
        let deviation: [Float] = [0.229, 0.224, 0.225]
        var pixels = [Float](repeating: 0, count: 3 * plane)
        for c in 0..<3 {
            for index in 0..<plane {
                pixels[c * plane + index] = (Float(bytes[4 * index + c]) / 255 - mean[c]) / deviation[c]
            }
        }
        guard let result = pixels.withUnsafeBufferPointer({ LeafGuidedInfer(model.path, Data(buffer: $0)) }),
              result.count == 2 else { return nil }
        let boxes = result[0].withUnsafeBytes { Array($0.bindMemory(to: Float.self)) }
        let scores = result[1].withUnsafeBytes { Array($0.bindMemory(to: Float.self)) }
        let kBoxes = KotlinFloatArray(size: Int32(boxes.count))
        let kScores = KotlinFloatArray(size: Int32(scores.count))
        for i in boxes.indices { kBoxes.set(index: Int32(i), value: boxes[i]) }
        for i in scores.indices { kScores.set(index: Int32(i), value: scores[i]) }
        return (kBoxes, kScores)
    }

    private func contentBounds(_ page: CGImage) -> Panel {
        let w = page.width, h = page.height
        guard w <= 3000, h <= 3000, let bytes = raster(page, width: w, height: h) else {
            return Panel.companion.FULL_PAGE
        }
        var left = w, top = h, right = -1, bottom = -1
        for y in 0..<h {
            for x in 0..<w {
                let i = (y * w + x) * 4
                if bytes[i] != 255 || bytes[i + 1] != 255 || bytes[i + 2] != 255 || bytes[i + 3] != 255 {
                    left = min(left, x); right = max(right, x)
                    top = min(top, y); bottom = y
                }
            }
            if left == 0 && top == 0 && right == w - 1 && bottom == h - 1 { return Panel.companion.FULL_PAGE }
        }
        guard bottom >= 0 else { return Panel.companion.FULL_PAGE }
        let pad = max(1, Int((Double(max(w, h)) * 0.001).rounded()))
        return Panel(left: Float(min(w / 20, max(0, left - pad))) / Float(w),
                     top: Float(min(h / 20, max(0, top - pad))) / Float(h),
                     right: Float(max(w - w / 20, min(w, right + 1 + pad))) / Float(w),
                     bottom: Float(max(h - h / 20, min(h, bottom + 1 + pad))) / Float(h))
    }

    private func scanPage(_ image: CGImage, rtl: Bool) -> Result {
        guard image.width <= image.height else { return Result(stops: [], raw: [], partial: false, status: "Landscape page") }
        guard let model, let (boxes, scores) = predictions(image, model: model) else {
            return Result(stops: [], raw: [], partial: false, status: "Detector unavailable")
        }
        let decoder = GuidedPreviewDecoder.shared
        let base = decoder.read(boxes: boxes, logits: scores, width: Int32(image.width), height: Int32(image.height),
                                content: contentBounds(image), rightToLeft: rtl)
        var panels = base.panels
        var status = base.reason
        var partial = base.partial
        if (panels.isEmpty || partial) && panels.count <= 3 && base.reason != "top_insets_preview",
           let box = decoder.probeCrop(boxes: boxes, logits: scores) {
            let w = CGFloat(image.width), h = CGFloat(image.height)
            let lhs = floor(CGFloat(box.left) * w), top = floor(CGFloat(box.top) * h)
            let rhs = min(w, (CGFloat(box.right) * w).rounded()), bottom = min(h, (CGFloat(box.bottom) * h).rounded())
            if rhs > lhs, bottom > top, let crop = image.cropping(to: CGRect(x: lhs, y: top, width: rhs - lhs, height: bottom - top)),
               let (cropBoxes, cropScores) = predictions(crop, model: model) {
                let bounds = Panel(left: Float(lhs / w), top: Float(top / h), right: Float(rhs / w), bottom: Float(bottom / h))
                let resolved = decoder.confirmProbe(boxes: boxes, logits: scores, cropBoxes: cropBoxes, cropLogits: cropScores,
                                                    actualCrop: bounds, rightToLeft: rtl)
                if !resolved.isEmpty { panels = resolved; status = "cropped_inset_preview"; partial = true }
            }
        }
        func rectangle(_ panel: Panel) -> CGRect {
            CGRect(x: CGFloat(panel.left), y: CGFloat(panel.top), width: CGFloat(panel.right - panel.left),
                   height: CGFloat(panel.bottom - panel.top))
        }
        return Result(stops: panels.map { rectangle($0.cropBounds ?? $0) }, raw: base.rawCandidates.map(rectangle),
                      partial: partial, status: status.replacingOccurrences(of: "_", with: " "))
    }
}

struct GuidedIPadPreview: View {
    let image: UIImage
    let page: Int
    let pageCount: Int
    let rtl: Bool
    let turn: (Bool) -> Void
    let close: () -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var result: GuidedPageScanner.Result?
    @State private var selected: Int?
    @State private var finished = false
    @State private var pullingBack = false
    @State private var inspect = false

    private var whole: CGRect { CGRect(x: 0, y: 0, width: 1, height: 1) }
    private var target: CGRect {
        guard let selected, let stops = result?.stops, stops.indices.contains(selected) else { return whole }
        return stops[selected]
    }

    var body: some View {
        GeometryReader { proxy in
            let w = image.cgImage?.width ?? Int(image.size.width)
            let h = image.cgImage?.height ?? Int(image.size.height)
            let rect = target
            let camera = Panel(left: Float(rect.minX), top: Float(rect.minY), right: Float(rect.maxX), bottom: Float(rect.maxY))
            let draw = CameraTransformKt.computePageDraw(camera: camera, bitmapW: Int32(w), bitmapH: Int32(h),
                                                         containerW: Float(proxy.size.width), containerH: Float(proxy.size.height),
                                                         fill: 0.98, fitMode: .fitPage)
            ZStack(alignment: .topLeading) {
                Color.black
                Image(uiImage: image).resizable()
                    .frame(width: CGFloat(draw.scaledWidth), height: CGFloat(draw.scaledHeight))
                    .position(x: CGFloat(draw.left + draw.scaledWidth / 2), y: CGFloat(draw.top + draw.scaledHeight / 2))
                if inspect && selected == nil {
                    ForEach(Array((result?.raw ?? []).enumerated()), id: \.offset) { index, box in
                        Rectangle().stroke(.cyan, lineWidth: 2)
                            .overlay(alignment: .topLeading) { Text("\(index + 1)").font(.caption).background(.black).foregroundStyle(.white) }
                            .frame(width: box.width * CGFloat(draw.scaledWidth), height: box.height * CGFloat(draw.scaledHeight))
                            .position(x: CGFloat(draw.left) + box.midX * CGFloat(draw.scaledWidth),
                                      y: CGFloat(draw.top) + box.midY * CGFloat(draw.scaledHeight))
                    }
                }
            }
            .clipped()
            .contentShape(Rectangle())
            .gesture(SpatialTapGesture().onEnded { tap in advance(forward: (tap.location.x >= proxy.size.width / 2) != rtl) })
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("Page \(page) of \(pageCount)")
            .accessibilityAction(named: Text("Forward")) { advance(forward: true) }
            .accessibilityAction(named: Text("Back")) { advance(forward: false) }
        }
        .ignoresSafeArea()
        .background(.black)
        .overlay(alignment: .topTrailing) {
            Menu {
                Text("Page \(page) of \(pageCount)")
                Text(result.map { "\($0.stops.count) areas · \($0.status)" } ?? "Checking this page")
                if result?.partial == true { Text("Partial preview. Some dialogue may be missed.") }
                Button("Whole page") { pullBack(finish: false) }
                Button(inspect ? "Hide candidates" : "Show candidates") { inspect.toggle(); pullBack(finish: false) }
                if result?.stops.isEmpty == false {
                    Button("Start this page") { finished = false; move(to: 0) }
                }
                Button("Previous page") { turn(false) }.disabled(page <= 1)
                Button("Next page") { turn(true) }.disabled(page >= pageCount)
                Button("Back to reader", action: close)
            } label: {
                Image(systemName: "ellipsis").foregroundStyle(.white).frame(width: 48, height: 48)
                    .background(.black.opacity(0.8), in: Circle())
            }
            .accessibilityLabel("Guided View controls")
            .padding(12)
        }
        .task(id: page) {
            result = nil; selected = nil; finished = false; pullingBack = false; inspect = false
            guard let cg = image.cgImage else { return }
            let scanned = await GuidedPageScanner.shared.scan(cg, rtl: rtl)
            if !Task.isCancelled { result = scanned }
        }
        .accessibilityAction(.escape, close)
    }

    private func move(to index: Int?) {
        withAnimation(reduceMotion ? nil : .easeInOut(duration: 0.36)) { selected = index }
    }

    private func pullBack(finish: Bool) {
        guard selected != nil else { return }
        finished = finish
        if reduceMotion { selected = nil; return }
        pullingBack = true
        withAnimation(.easeInOut(duration: 0.48), completionCriteria: .logicallyComplete) {
            selected = nil
        } completion: {
            pullingBack = false
        }
    }

    private func advance(forward: Bool) {
        guard let stops = result?.stops, !pullingBack else { return }
        if let selected {
            if forward && selected + 1 == stops.count { pullBack(finish: true) }
            else if !forward && selected == 0 { pullBack(finish: false) }
            else { move(to: selected + (forward ? 1 : -1)) }
        } else if forward && !finished && !stops.isEmpty {
            move(to: 0)
        } else if !forward && finished && !stops.isEmpty {
            finished = false
            move(to: stops.count - 1)
        } else if (forward && page < pageCount) || (!forward && page > 1) {
            turn(forward)
        }
    }
}
