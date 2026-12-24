#if os(macOS)
import CLibRaw
import CoreImage
import Foundation
import ImageIO

/// RawLab 独自の現像エンジン。
/// LibRaw はファイルを読んでモザイクのままのセンサーデータとカメラごとの値を取り出すところまで。
/// そこから先(黒レベル → ホワイトバランス → デモザイク → 色の変換 → 向き)を自前で行う。
///
/// - 対応: 2×2 のベイヤー配列(RGGB / BGGR / GRBG / GBRG)
/// - 未対応: Fujifilm X-Trans、4 色センサー、モザイクでない DNG など(他のデコーダーで開く)
/// - デモザイク: `.linear` はバイリニア、それ以外は Malvar-He-Cutler(勾配補正付きの線形補間)
/// - 半分サイズ: 2×2 をそのまま 1 画素にまとめる(スーパーピクセル。補間しないので速い)
public struct RawLabEngineDecoder: RawDecoder {
    public let id = "rawlab"
    public let displayName = "RawLab エンジン"

    public init() {}

    public func metadata(_ url: URL) throws -> RawMetadata {
        try LibRawDecoder().metadata(url)
    }

    /// JPEG XL の DNG は読めない(LibRaw は Adobe DNG SDK なし、rawler 0.8 は未対応)
    public func unsupportedReason(_ url: URL) -> String? {
        DNGCompression.isJPEGXL(url) ? DNGCompression.jpegXLReason : nil
    }

    public func decode(_ url: URL, options: DecodeOptions) throws -> DecodedImage {
        if let reason = unsupportedReason(url) { throw DecoderError.failed("\(displayName): \(reason)") }
        let start = Date()
        guard let lr = libraw_init(0) else { throw DecoderError.failed("libraw_init 失敗") }
        defer { libraw_close(lr) }
        let opened = url.withUnsafeFileSystemRepresentation { libraw_open_file(lr, $0) }
        guard opened == 0 else { throw DecoderError.failed("RawLab エンジン: 開けません") }
        guard libraw_unpack(lr) == 0 else { throw DecoderError.failed("RawLab エンジン: 展開できません") }

        let developed = try BayerMosaic(libRaw: lr).develop(options)
        return DecodedImage(image: developed.image, metadata: (try? metadata(url)) ?? RawMetadata(),
                            decoderID: id, options: options, decodeTime: Date().timeIntervalSince(start),
                            sensorSaturation: developed.saturation, darkInfo: developed.dark)
    }
}

// MARK: - センサーの情報(LibRaw から取り出す)

private extension BayerMosaic {
    init(libRaw lr: UnsafeMutablePointer<libraw_data_t>) throws {
        let filters = lr.pointee.idata.filters
        guard let rawImage = lr.pointee.rawdata.raw_image else {
            throw DecoderError.failed("RawLab エンジン: モザイクの RAW ではないため未対応")
        }
        guard filters != 9 else { throw DecoderError.failed("RawLab エンジン: X-Trans センサーは未対応") }
        guard filters > 1000, lr.pointee.idata.colors == 3 else {
            throw DecoderError.failed("RawLab エンジン: このセンサー配列は未対応")
        }

        // 2×2 の色配置(3 は 2 つ目の緑なので 1 として扱う)。黒レベル用に生の番号も残す
        var rawColor = [Int](repeating: 0, count: 4)
        for r in 0..<2 {
            for c in 0..<2 { rawColor[r * 2 + c] = Int(libraw_COLOR(lr, Int32(r), Int32(c))) }
        }
        pattern = rawColor.map { $0 == 3 ? 1 : $0 }
        guard pattern.filter({ $0 == 0 }).count == 1, pattern.filter({ $0 == 2 }).count == 1 else {
            throw DecoderError.failed("RawLab エンジン: ベイヤー配列ではないため未対応")
        }

        let s = lr.pointee.sizes
        width = Int(s.width)
        height = Int(s.height)
        let top = Int(s.top_margin), left = Int(s.left_margin)
        let pitch = Int(s.raw_pitch) / 2
        // 見える範囲だけをコピー
        let w = Int(s.width), h = Int(s.height)
        var raw = [UInt16](repeating: 0, count: w * h)
        raw.withUnsafeMutableBufferPointer { dst in
            for y in 0..<h {
                let src = rawImage.advanced(by: (y + top) * pitch + left)
                dst.baseAddress!.advanced(by: y * w).update(from: src, count: w)
            }
        }
        self.raw = raw

        // 黒レベル: 全体 + 色ごと + 模様
        let color = lr.pointee.color
        // cblack(4104 要素)は大きすぎて Swift から直接読めないので、
        // すぐ後ろにある black の位置から逆算して読む(C の構造体では cblack の直後が black)
        let blackOffset = MemoryLayout<libraw_data_t>.offset(of: \libraw_data_t.color.black)!
        let cblackCount = 4104  // LIBRAW_CBLACK_SIZE
        let cblack = Array(UnsafeBufferPointer(
            start: (UnsafeRawPointer(lr) + blackOffset - cblackCount * 4).assumingMemoryBound(to: UInt32.self),
            count: cblackCount))
        let base = Float(color.black)
        blackForPosition = rawColor.map { base + Float(cblack[$0]) }
        let pr = Int(cblack[4]), pc = Int(cblack[5])
        if pr > 0, pc > 0, 6 + pr * pc <= cblack.count {
            blackPattern = (pr, pc, (0..<(pr * pc)).map { Float(cblack[6 + $0]) })
        } else {
            blackPattern = (0, 0, [])
        }
        white = Float(color.maximum)

        func mul(_ t: (Float, Float, Float, Float)) -> [Float]? {
            let m = [t.0, t.1, t.2]
            guard m.allSatisfy({ $0 > 0 }) else { return nil }
            return m.map { $0 / m[1] }  // 緑を 1 にそろえる
        }
        daylightMul = mul(color.pre_mul) ?? [1, 1, 1]
        asShotMul = mul(color.cam_mul) ?? daylightMul

        let m = withUnsafeBytes(of: color.rgb_cam) { Array($0.bindMemory(to: Float.self)) }  // 3×4
        matrix = (0..<3).flatMap { i in (0..<3).map { j in m[i * 4 + j] } }

        switch s.flip {
        case 3: orientation = .down
        case 5: orientation = .left
        case 6: orientation = .right
        default: orientation = nil
        }
    }
}
#endif
