import CoreImage
import DecoderKit
import ImageIO
import Observation
import Photos
import SwiftUI
import UIKit

/// 1 枚の現像。調整中は縮小した画像で見せ、保存するときだけ全画素で現像する(メモリを使いすぎないため)
@MainActor @Observable
final class EditorModel {
    let item: RawItem
    private(set) var preview: UIImage?
    private(set) var original: UIImage?
    /// preview と original のヒストグラム
    private(set) var histogram: Histogram?
    private(set) var originalHistogram: Histogram?
    private(set) var metadata: RawMetadata?
    private(set) var loading = false
    private(set) var saving = false
    /// 自前のデコーダーで開けない理由(開けるなら nil)
    let nativeReason: String?
    var errorText: String?
    /// 少しのあいだ写真の上に出す知らせ
    private(set) var toast: String?

    var edit: Edit {
        didSet {
            guard edit != oldValue else { return }
            changed = true
            storeSoon()
            if edit.decoderID != oldValue.decoderID { load() } else { render() }
        }
    }

    /// トリミングの画面では切り抜く前の全体を見せる
    var cropping = false {
        didSet {
            guard cropping != oldValue else { return }
            if cropping { cropBefore = edit.settings.crop } else { storeSoon() }
            render()
        }
    }
    /// トリミングを始める前の範囲(キャンセルで戻す)。途中で回転しても失わないよう、ここで持つ
    private var cropBefore: CropRect?

    func cancelCrop() {
        edit.settings.crop = cropBefore
        cropping = false
    }

    // MARK: - トーンカーブ

    /// 「カーブ」の組を選んでいる間だけ、グラフの背景のヒストグラムを作る
    var curving = false { didSet { if curving, !oldValue { render() } } }
    /// カーブをかける前のヒストグラム
    private(set) var curveHistogram: Histogram?
    /// curveHistogram を作ったときの設定。カーブだけを動かしている間は作り直さない
    private var curveHistogramSettings: DevelopSettings?

    /// 左の円弧で選ぶ、カーブの上の場所(元の明るさ、0〜1)
    private var curveCursor = 0.5
    /// となりの点との最小の間隔。これより近ければ、その点を選んでいるとみなす
    nonisolated static let curveGap = 0.02

    /// 両端を補った点
    var curvePoints: [CurvePoint] { ToneCurve.normalized(edit.settings.curve) }

    /// 選んでいる点の番号。点のない所を選んでいれば nil
    var curveIndex: Int? {
        let p = curvePoints
        guard let i = p.indices.min(by: { abs(p[$0].x - curveCursor) < abs(p[$1].x - curveCursor) }),
              abs(p[i].x - curveCursor) < Self.curveGap else { return nil }
        return i
    }

    /// 選んでいる所の、元の明るさと仕上がり
    var curveSpot: CurvePoint {
        let p = curvePoints
        if let i = curveIndex { return p[i] }
        return CurvePoint(x: curveCursor, y: min(max(ToneCurve.evaluate(p, at: curveCursor), 0), 1))
    }

    func selectCurve(at x: Double) {
        curveCursor = min(max(x, 0), 1)
        // 点のない所や両端へ移ったら「選ぶ」に戻す。円弧で通りかかった点を、続けて動かしてしまわないように
        if !canSlideCurve { wantsCurveSlide = false }
    }

    /// 左の円弧で、選んでいる点を横に動かしたいか
    private var wantsCurveSlide = false

    /// 横に動かせる点(両端でない点)を選んでいるか
    var canSlideCurve: Bool {
        guard let i = curveIndex else { return false }
        return i > 0 && i < curvePoints.count - 1
    }

    /// 左の円弧の働き。true なら選んでいる点を横に動かし、false なら明るさを選ぶ
    var slidesCurve: Bool {
        get { wantsCurveSlide && canSlideCurve }
        set { wantsCurveSlide = newValue && canSlideCurve }
    }

    /// 左の円弧を回したとき
    func turnCurve(to x: Double) {
        if slidesCurve { moveCurve(to: curveSpot.y, x: x) } else { selectCurve(at: x) }
    }

    /// 選んでいる所の、左(暗い側)か右(明るい側)のとなりの点。両端の点も含む
    func neighborPoint(forward: Bool) -> CurvePoint? {
        let x = curveSpot.x, others = curvePoints.enumerated().filter { $0.offset != curveIndex }.map(\.element)
        return forward ? others.first { $0.x > x } : others.last { $0.x < x }
    }

    /// 選んでいる所を動かす。点がなければ、そこに足す。両端は上下だけ、途中の点はとなりの点を越えない
    func moveCurve(to y: Double, x: Double? = nil) {
        var p = curvePoints
        let y = min(max(y, 0), 1)
        if let i = curveIndex {
            p[i].y = y
            if let x, i > 0, i < p.count - 1 {
                p[i].x = min(max(x, p[i - 1].x + Self.curveGap), p[i + 1].x - Self.curveGap)
            }
            curveCursor = p[i].x
        } else {
            p.append(CurvePoint(x: curveCursor, y: y))
        }
        setCurve(p)
    }

    /// 選んでいる点を戻せるか。両端は、動かしてあるときだけ
    var canResetCurve: Bool {
        guard let i = curveIndex else { return false }
        let p = curvePoints
        return i > 0 && i < p.count - 1 || abs(p[i].y - p[i].x) > 0.001
    }

    /// 選んでいる点を消す。両端は元の高さに戻す
    func resetCurve() {
        guard let i = curveIndex else { return }
        var p = curvePoints
        if i > 0, i < p.count - 1 { p.remove(at: i) } else { p[i].y = i == 0 ? 0 : 1 }
        setCurve(p)
    }

    /// 点のない直線なら空にする(調整していないのと同じにする)
    func setCurve(_ points: [CurvePoint]) {
        let p = ToneCurve.normalized(points)
        let isStraight = p.count == 2 && abs(p[0].y) < 0.001 && abs(p[1].y - 1) < 0.001
        edit.settings.curve = isStraight ? [] : p
        if !canSlideCurve { wantsCurveSlide = false }
    }

    // MARK: - グレーと比べる

    /// 「色」の組を選んでいる間だけ、タップした所の色を測る
    var comparing = false { didSet { if comparing, !oldValue { render() } } }
    private(set) var graySample: GraySample?
    private(set) var matching = false
    /// タップした所(切り抜く前の画像全体での割合)
    private var tappedPoint: CGPoint?

    /// 測る所。タップしていないか、切り抜きの外に出てしまったら、見えている範囲の真ん中
    private var grayPoint: CGPoint {
        let crop = edit.settings.crop ?? .full
        if let p = tappedPoint {
            let q = crop.fromImage(p)
            if (0...1).contains(q.x), (0...1).contains(q.y) { return p }
        }
        return crop.toImage(CGPoint(x: 0.5, y: 0.5))
    }

    /// 見えている写真の中での、測る所の割合
    var grayMarker: CGPoint { (edit.settings.crop ?? .full).fromImage(grayPoint) }

    func setGrayPoint(_ shown: CGPoint) {
        tappedPoint = (edit.settings.crop ?? .full).toImage(shown)
        render()
    }

    /// 丸の所が無彩色になる色温度・色かぶりにする
    func matchGray() {
        guard let base, !matching else { return }
        matching = true
        let point = grayPoint, decoder = edit.decoderID
        Task {
            let found = await Task.detached(priority: .userInitiated) {
                DevelopPipeline.solveWhiteBalance(base, at: point, temperatureRange: Param.temperature.range,
                                                  tintRange: Param.tint.range)
                    .map { r -> (DevelopSettings, GraySample?) in
                        var s = DevelopSettings()
                        s.temperature = Param.temperature.rounded(r.temperature)
                        s.tint = Param.tint.rounded(r.tint)
                        return (s, GraySample.measure(base, at: point, settings: s))
                    }
            }.value
            matching = false
            // 計算の間に別の所をタップしたり、デコーダーを替えたりしたら使わない
            guard point == grayPoint, decoder == edit.decoderID else { return }
            guard let (s, result) = found else {
                showToast("明るすぎるか暗すぎて、合わせられません")
                return
            }
            var settings = edit.settings
            settings.temperature = s.temperature
            settings.tint = s.tint
            edit.settings = settings
            if let result, max(abs(result.warmth), abs(result.magenta)) >= GraySample.tolerance {
                showToast("偏りが大きく、近い所までしか合いません")
            } else {
                showToast("グレーに合わせました")
            }
        }
    }

    private var base: CIImage?
    private var changed = false
    private var rendering = false
    private var needsRender = false
    private var loadTask: Task<Void, Never>?
    private var storeTask: Task<Void, Never>?

    nonisolated private static let previewSize: CGFloat = 2400

    init(item: RawItem) {
        self.item = item
        nativeReason = NativeDecoder().unsupportedReason(item.raw)
        let fallback = nativeReason == nil ? NativeDecoder().id : CoreImageDecoder().id
        edit = item.loadEdit() ?? Edit(decoderID: fallback)
    }

    nonisolated private static func decode(_ url: URL, _ edit: Edit, half: Bool) throws -> DecodedImage {
        guard let decoder = DecoderRegistry.decoder(id: edit.decoderID) else {
            throw DecoderError.failed("デコーダーが見つかりません: \(edit.decoderID)")
        }
        var options = DecodeOptions(halfSize: half)
        options.vignetteCorrection = true
        return try decoder.decode(url, options: options)
    }

    // MARK: - プレビュー

    func load() {
        loadTask?.cancel()
        loading = true
        let url = item.raw, edit = edit
        loadTask = Task {
            let result = await Task.detached(priority: .userInitiated) { () -> Result<(CIImage, RawMetadata), Error> in
                Result {
                    try autoreleasepool {
                        let decoded = try Self.decode(url, edit, half: true)
                        guard let image = DevelopPipeline.materialize(decoded.image, maxPixel: Self.previewSize) else {
                            throw DecoderError.failed("プレビューを作れませんでした")
                        }
                        return (image, decoded.metadata)
                    }
                }
            }.value
            // デコーダーを続けて切り替えたときは、最後に選んだものだけを使う
            guard !Task.isCancelled else { return }
            loading = false
            switch result {
            case .success(let (image, meta)):
                base = image
                curveHistogramSettings = nil
                metadata = meta
                render()
            case .failure(let error):
                errorText = error.localizedDescription
            }
        }
    }

    /// 描いている間に値が変わったら、終わってから最新の値で描き直す
    private func render() {
        needsRender = true
        guard !rendering, base != nil else { return }
        rendering = true
        Task {
            while needsRender, let base {
                needsRender = false
                var settings = edit.settings
                if cropping { settings.crop = nil }
                var plain = DevelopSettings()
                plain.crop = settings.crop
                let point = comparing ? grayPoint : nil
                var uncurved = settings
                uncurved.curve = []
                let forCurve = curving && uncurved != curveHistogramSettings ? uncurved : nil
                let (after, before, sample, beneath) = await Task.detached(priority: .userInitiated) { [settings, plain] in
                    func draw(_ s: DevelopSettings) -> (CGImage, Histogram?)? {
                        DevelopPipeline.renderCGImage(DevelopPipeline.apply(s, to: base)).map { ($0, Histogram($0)) }
                    }
                    return (draw(settings), draw(plain),
                            point.flatMap { GraySample.measure(base, at: $0, settings: settings) },
                            forCurve.flatMap { draw($0)?.1 })
                }.value
                if let after { (preview, histogram) = (UIImage(cgImage: after.0), after.1) }
                if let before { (original, originalHistogram) = (UIImage(cgImage: before.0), before.1) }
                graySample = sample
                if let beneath { (curveHistogram, curveHistogramSettings) = (beneath, forCurve) }
            }
            rendering = false
        }
    }

    private func showToast(_ text: String) {
        toast = text
        Task {
            try? await Task.sleep(for: .seconds(2.5))
            if toast == text { toast = nil }
        }
    }

    func reset() { edit.settings = DevelopSettings() }

    /// 手を止めて少したったら残す(途中でアプリが終わっても調整を失わないように)
    private func storeSoon() {
        storeTask?.cancel()
        storeTask = Task {
            try? await Task.sleep(for: .seconds(1))
            // トリミングの途中はキャンセルできるので、終わってから残す
            if !Task.isCancelled, !cropping { store() }
        }
    }

    /// 編集内容と、一覧用の小さな画像を残す
    func store() {
        guard changed else { return }
        do {
            try item.save(edit)
            changed = false
            if let small = preview?.preparingThumbnail(of: Self.fit(preview!.size, 600)) {
                try small.jpegData(compressionQuality: 0.8)?.write(to: item.thumbnailFile, options: .atomic)
            }
        } catch {
            errorText = "編集内容を保存できませんでした。\(error.localizedDescription)"
        }
    }

    private static func fit(_ size: CGSize, _ longest: CGFloat) -> CGSize {
        let k = min(longest / max(size.width, size.height, 1), 1)
        return CGSize(width: size.width * k, height: size.height * k)
    }

    // MARK: - 保存

    /// 全画素で現像して、写真アプリに新しい写真として足す
    func saveToPhotos(_ format: ExportFormat) {
        guard !saving else { return }
        saving = true
        store()
        let item = item, edit = edit
        Task {
            defer { saving = false }
            do {
                let status = await PHPhotoLibrary.requestAuthorization(for: .addOnly)
                guard status == .authorized || status == .limited else {
                    throw DecoderError.failed("写真アプリへの追加が許可されていません。「設定」→「アプリ」→「RawLab」で許可してください。")
                }
                let (file, date) = try await Task.detached(priority: .userInitiated) {
                    try autoreleasepool { try Self.export(item, edit, format) }
                }.value
                defer { try? FileManager.default.removeItem(at: file.deletingLastPathComponent()) }
                try await PHPhotoLibrary.shared().performChanges {
                    let request = PHAssetCreationRequest.forAsset()
                    request.creationDate = date
                    request.addResource(with: .photo, fileURL: file, options: nil)
                }
                showToast("写真アプリに保存しました")
            } catch {
                errorText = error.localizedDescription
            }
        }
    }

    nonisolated private static func export(_ item: RawItem, _ edit: Edit, _ format: ExportFormat) throws -> (URL, Date?) {
        let decoded = try decode(item.raw, edit, half: false)
        let image = DevelopPipeline.apply(edit.settings, to: decoded.image)
            .settingProperties(properties(of: item.raw))
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let file = folder.appendingPathComponent("\(item.name)_RawLab.\(format.fileExtension)")
        try Exporter.export(image, to: file, format: format)
        return (file, decoded.metadata.captureDate)
    }

    /// 撮影日時・カメラ・レンズ・位置などを、書き出す写真に引き継ぐ。
    /// 向きと大きさは現像で変わるので外す
    nonisolated private static func properties(of raw: URL) -> [AnyHashable: Any] {
        guard let source = CGImageSourceCreateWithURL(raw as CFURL, nil),
              let props = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any]
        else { return [:] }
        var out: [AnyHashable: Any] = [:]
        if var exif = props[kCGImagePropertyExifDictionary] as? [CFString: Any] {
            exif[kCGImagePropertyExifPixelXDimension] = nil
            exif[kCGImagePropertyExifPixelYDimension] = nil
            exif[kCGImagePropertyExifMakerNote] = nil
            out[kCGImagePropertyExifDictionary] = exif
        }
        if let tiff = props[kCGImagePropertyTIFFDictionary] as? [CFString: Any] {
            var kept: [CFString: Any] = [kCGImagePropertyTIFFSoftware: "RawLab"]
            for key in [kCGImagePropertyTIFFMake, kCGImagePropertyTIFFModel, kCGImagePropertyTIFFDateTime,
                        kCGImagePropertyTIFFArtist, kCGImagePropertyTIFFCopyright] { kept[key] = tiff[key] }
            out[kCGImagePropertyTIFFDictionary] = kept
        }
        if let gps = props[kCGImagePropertyGPSDictionary] { out[kCGImagePropertyGPSDictionary] = gps }
        return out
    }
}
