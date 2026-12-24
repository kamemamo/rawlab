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
    private(set) var metadata: RawMetadata?
    private(set) var loading = false
    private(set) var saving = false
    /// 自前のデコーダーで開けない理由(開けるなら nil)
    let nativeReason: String?
    var errorText: String?
    var savedMessage: String?

    var edit: Edit {
        didSet {
            guard edit != oldValue else { return }
            changed = true
            if edit.decoderID != oldValue.decoderID { load() } else { render() }
        }
    }

    /// トリミングの画面では切り抜く前の全体を見せる
    var cropping = false {
        didSet { if cropping != oldValue { render() } }
    }

    private var base: CIImage?
    private var changed = false
    private var rendering = false
    private var needsRender = false
    private var loadTask: Task<Void, Never>?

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
                let (after, before) = await Task.detached(priority: .userInitiated) { [settings, plain] in
                    (DevelopPipeline.renderCGImage(DevelopPipeline.apply(settings, to: base)),
                     DevelopPipeline.renderCGImage(DevelopPipeline.apply(plain, to: base)))
                }.value
                if let after { preview = UIImage(cgImage: after) }
                if let before { original = UIImage(cgImage: before) }
            }
            rendering = false
        }
    }

    func reset() { edit.settings = DevelopSettings() }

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
                savedMessage = "写真アプリに保存しました"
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
