import CoreGraphics
import SwiftUI

/// 見えている写真の RGB のヒストグラム。値は 0〜1
struct Histogram: Sendable {
    private(set) var channels: [[Float]]

    private static let bins = 128
    /// 数えるときの画像の長辺。全部の画素を数えなくても形は変わらない
    private static let maxPixel: CGFloat = 600

    /// 画像の色空間(Display P3)のままの値で数える
    init?(_ image: CGImage) {
        let k = min(Self.maxPixel / CGFloat(max(image.width, image.height)), 1)
        let width = max(Int(CGFloat(image.width) * k), 1), height = max(Int(CGFloat(image.height) * k), 1)
        guard let space = image.colorSpace,
              let context = CGContext(data: nil, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4,
                                      space: space, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)
        else { return nil }
        // 混ぜると白飛びが目立たなくなるので、間引くだけにする
        context.interpolationQuality = .none
        context.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
        guard let data = context.data else { return nil }
        let pixels = data.assumingMemoryBound(to: UInt8.self)
        var counts = [[Float]](repeating: [Float](repeating: 0, count: Self.bins), count: 3)
        for c in 0..<3 {
            for i in 0..<(width * height) { counts[c][Int(pixels[i * 4 + c]) * Self.bins / 256] += 1 }
        }
        // 両端(白飛び・黒つぶれ)の山で全体が潰れないよう、内側の最大値で揃える
        let peak = max(counts.map { $0[1..<(Self.bins - 1)].max() ?? 0 }.max() ?? 0, 1)
        channels = counts.map { $0.map { min($0 / peak, 1) } }
    }
}

/// 「不便なカメラ」の HistogramOverlay と同じ見せ方
struct HistogramOverlay: View {
    let histogram: Histogram

    var body: some View {
        Canvas { context, size in
            // 色を足し合わせて重ねる(3 色が重なると白になる)
            context.blendMode = .plusLighter
            for (values, color) in zip(histogram.channels, [Color.red, .green, .blue]) {
                context.fill(area(values, in: size), with: .color(color.opacity(0.75)))
            }
        }
        .frame(width: 128, height: 64)
        .padding(4)
        .background(.black.opacity(0.45), in: .rect(cornerRadius: 6))
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }

    private func area(_ values: [Float], in size: CGSize) -> Path {
        var path = Path()
        let step = size.width / CGFloat(values.count - 1)
        path.move(to: CGPoint(x: 0, y: size.height))
        for (i, v) in values.enumerated() {
            path.addLine(to: CGPoint(x: CGFloat(i) * step, y: size.height * (1 - CGFloat(v))))
        }
        path.addLine(to: CGPoint(x: size.width, y: size.height))
        path.closeSubpath()
        return path
    }
}
