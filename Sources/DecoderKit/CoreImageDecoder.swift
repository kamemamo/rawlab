import CoreImage
import Foundation
import ImageIO

/// macOS 標準の RAW デコーダー (CIRAWFilter)。
/// トーンカーブ・シャープ・ローカルトーンマップを切って、リニアに近い出力にする。
public struct CoreImageDecoder: RawDecoder {
    /// Apple の RAW 現像の版
    public enum Engine: Sendable {
        /// macOS の既定。版は機種で変わる(macOS 27 では D5 が RAW 8、D800 が RAW 7)
        case standard
        /// RAW 9(機械学習のデモザイク・ノイズ除去)。既定では使われないので、版を指定して使う
        case raw9
    }

    public let engine: Engine
    public var id: String { engine == .raw9 ? "coreimage9" : "coreimage" }
    public var displayName: String { engine == .raw9 ? "Core Image RAW 9" : "Core Image" }

    public init(engine: Engine = .standard) {
        self.engine = engine
    }

    /// RAW 9 の版の名前。DNG は "9.dng"、それ以外は "9"。この写真で選べないときは nil
    private static func raw9Version(_ filter: CIRAWFilter) -> CIRAWDecoderVersion? {
        filter.supportedDecoderVersions.last { ["9", "9.dng"].contains($0.rawValue) }
    }

    public func unsupportedReason(_ url: URL) -> String? {
        guard engine == .raw9 else { return nil }
        guard let filter = CIRAWFilter(imageURL: url), Self.raw9Version(filter) != nil else {
            return "RAW 9 に非対応"
        }
        return nil
    }

    /// RAW 9 のモデルが Mac になければ、macOS に取り寄せてもらう。あればすぐ終わる
    private static func prepareResources(_ filter: CIRAWFilter) throws {
        #if os(macOS)
        final class Outcome: @unchecked Sendable { var error: (any Error)? }
        let outcome = Outcome()
        let done = DispatchSemaphore(value: 0)
        _ = filter.downloadResources(timeout: 60) { error in
            outcome.error = error
            done.signal()
        }
        done.wait()
        if let error = outcome.error {
            throw DecoderError.failed("RAW 9 の準備ができませんでした: \(error.localizedDescription)")
        }
        #endif
    }

    public func decode(_ url: URL, options: DecodeOptions) throws -> DecodedImage {
        let start = Date()
        guard let filter = CIRAWFilter(imageURL: url) else {
            throw DecoderError.unsupported(url)
        }
        if engine == .raw9 {
            guard let version = Self.raw9Version(filter) else {
                throw DecoderError.failed("\(displayName): RAW 9 に非対応")
            }
            filter.decoderVersion = version
            try Self.prepareResources(filter)
        }
        filter.boostAmount = 0          // Apple のトーンカーブを適用しない
        filter.boostShadowAmount = 0
        filter.localToneMapAmount = 0
        filter.sharpnessAmount = 0
        filter.contrastAmount = 0
        filter.detailAmount = 0
        // RAW 9 は 0 を渡すと「なし」ではなく最大に近い強さでかかるので、ごく小さい値を「なし」として渡す
        let noNR: Float = engine == .raw9 ? 0.001 : 0
        filter.luminanceNoiseReductionAmount = max(Float(options.noiseReduction), noNR)
        filter.colorNoiseReductionAmount = Float(options.noiseReduction)
        if options.halfSize {
            filter.scaleFactor = 0.5
        }
        if !options.applyAsShotWB {
            filter.neutralTemperature = 5500
            filter.neutralTint = 0
        }
        guard let image = filter.outputImage else {
            throw DecoderError.failed("Core Image でデコードできませんでした")
        }
        return DecodedImage(
            image: image,
            metadata: try metadata(url),
            decoderID: id,
            options: options,
            decodeTime: Date().timeIntervalSince(start)
        )
    }

    public func metadata(_ url: URL) throws -> RawMetadata {
        guard let source = CGImageSourceCreateWithURL(url as CFURL, nil),
              let props = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any]
        else { throw DecoderError.unsupported(url) }

        let tiff = props[kCGImagePropertyTIFFDictionary] as? [CFString: Any] ?? [:]
        let exif = props[kCGImagePropertyExifDictionary] as? [CFString: Any] ?? [:]
        let aux = props[kCGImagePropertyExifAuxDictionary] as? [CFString: Any] ?? [:]

        var meta = RawMetadata()
        meta.make = tiff[kCGImagePropertyTIFFMake] as? String ?? ""
        meta.model = tiff[kCGImagePropertyTIFFModel] as? String ?? ""
        meta.lens = exif[kCGImagePropertyExifLensModel] as? String
            ?? aux[kCGImagePropertyExifAuxLensModel] as? String ?? ""
        meta.iso = (exif[kCGImagePropertyExifISOSpeedRatings] as? [Double])?.first ?? 0
        meta.shutter = exif[kCGImagePropertyExifExposureTime] as? Double ?? 0
        meta.aperture = exif[kCGImagePropertyExifFNumber] as? Double ?? 0
        meta.focalLength = exif[kCGImagePropertyExifFocalLength] as? Double ?? 0
        meta.width = props[kCGImagePropertyPixelWidth] as? Int ?? 0
        meta.height = props[kCGImagePropertyPixelHeight] as? Int ?? 0
        if let date = exif[kCGImagePropertyExifDateTimeOriginal] as? String {
            let f = DateFormatter()
            f.dateFormat = "yyyy:MM:dd HH:mm:ss"
            meta.captureDate = f.date(from: date)
        }
        return meta
    }
}
