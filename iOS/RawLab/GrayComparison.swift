import CoreImage
import DecoderKit
import SwiftUI

/// タップした所の色(光の量のまま)。色温度と色かぶりをかけた後の値
struct GraySample: Equatable, Sendable {
    enum Problem { case tooBright, tooDark }

    var linear: SIMD3<Float>
    /// 比べられない所なら、その理由
    var problem: Problem?

    /// これより偏りが小さければ、合っているとみなす(段)
    static let tolerance: Float = 0.07

    /// 青〜黄の偏り(段)。プラスなら黄、マイナスなら青に寄っている
    var warmth: Float { log2(safe.x / safe.z) }
    /// 緑〜マゼンタの偏り(段)。プラスならマゼンタ、マイナスなら緑に寄っている
    var magenta: Float { log2((safe.x * safe.z).squareRoot() / safe.y) }

    private var safe: SIMD3<Float> { SIMD3(max(linear.x, 1e-5), max(linear.y, 1e-5), max(linear.z, 1e-5)) }
    private static func luminance(_ c: SIMD3<Float>) -> Float { 0.2126 * c.x + 0.7152 * c.y + 0.0722 * c.z }

    /// 並べて見せる 2 色。色の違いだけを見比べられるように、明るすぎる・暗すぎるときは
    /// 両方の明るさを同じだけ変えて、見やすい範囲に収める
    var chips: (color: SIMD3<Float>, gray: Float) {
        var k: Float = 1
        let y = Self.luminance(safe)
        if y < 0.08 { k = 0.08 / y }
        if safe.max() * k > 0.9 { k = 0.9 / safe.max() }
        return (safe * k, y * k)
    }

    /// 現像前の画像の 1 点を測り、露出とホワイトバランスをかけた色にする
    static func measure(_ base: CIImage, at point: CGPoint, settings: DevelopSettings) -> GraySample? {
        guard let sample = DevelopPipeline.samplePoint(base, at: point) else { return nil }
        let (r, g, b) = DevelopPipeline.rgb(sample)
        // 現像前の値で判定する(solveWhiteBalance が決められない条件と同じ)
        let problem: Problem? = max(r, g, b) >= 0.98 ? .tooBright : min(r, g, b) <= 0.002 ? .tooDark : nil
        let (r1, g1, b1) = DevelopPipeline.rgb(
            DevelopPipeline.whiteBalance(sample, temperature: settings.temperature, tint: settings.tint))
        return GraySample(linear: SIMD3(r1, g1, b1) * Float(pow(2, settings.exposure)), problem: problem)
    }
}

/// タップした所の色と、同じ明るさのグレーを並べて比べる(「不便なカメラ」の GrayComparisonView と同じ見せ方)。
/// 2 つの境目が見えなくなるまでダイヤルを回すか、「合わせる」で自動で決める
struct GrayComparisonView: View {
    let sample: GraySample?
    let matching: Bool
    /// いま写真の左に置いてあるか
    let isLeading: Bool
    let onMatch: () -> Void
    let onMove: () -> Void

    static let width: CGFloat = 120

    var body: some View {
        VStack(spacing: 7) {
            moveButton
            chips
            if let message {
                Text(message)
                    .font(.system(size: 11, weight: .semibold))
                    .multilineTextAlignment(.center)
                    .frame(maxWidth: .infinity, minHeight: 51)
            } else {
                CastBar(value: sample?.warmth, low: ("青", .blue), high: ("黄", .yellow))
                CastBar(value: sample?.magenta, low: ("緑", .green), high: ("マゼンタ", Color(red: 1, green: 0.35, blue: 1)))
            }
            Button(action: onMatch) {
                Text("合わせる")
                    .font(.system(size: 12, weight: .semibold))
                    .frame(maxWidth: .infinity, minHeight: 32)
                    .background(.white.opacity(0.18), in: .rect(cornerRadius: 6))
                    .contentShape(.rect)
            }
            .buttonStyle(.plain)
            .disabled(!isUsable || matching)
            .opacity(isUsable && !matching ? 1 : 0.4)
            .accessibilityHint("丸の所がグレーになるように、色温度と色かぶりを決めます")
        }
        .foregroundStyle(.white)
        .padding(.horizontal, 8).padding(.bottom, 8)
        .frame(width: Self.width)
        .background(.black.opacity(0.65), in: .rect(cornerRadius: 10))
        .contentShape(.rect)
        // 枠の上を押しても、比べる点が動かないようにする
        .onTapGesture {}
    }

    /// つまみ。枠ごと指で動かせることの目印で、押しても反対側へ移る
    private var moveButton: some View {
        Button(action: onMove) {
            HStack(spacing: 6) {
                Image(systemName: "chevron.left").opacity(isLeading ? 0.25 : 1)
                Capsule().frame(width: 26, height: 4)
                Image(systemName: "chevron.right").opacity(isLeading ? 1 : 0.25)
            }
            .font(.system(size: 10, weight: .bold))
            .foregroundStyle(.white.opacity(0.7))
            .frame(maxWidth: .infinity, minHeight: 26)
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(isLeading ? "枠を右へ動かす" : "枠を左へ動かす")
    }

    /// 境目で見比べられるように、すき間を空けずに並べる
    private var chips: some View {
        VStack(spacing: 3) {
            HStack(spacing: 0) {
                if let c = sample?.chips {
                    Color(.sRGBLinear, red: Double(c.color.x), green: Double(c.color.y), blue: Double(c.color.z))
                    Color(.sRGBLinear, white: Double(c.gray))
                } else {
                    Color.white.opacity(0.15)
                }
            }
            .frame(height: 44)
            .clipShape(.rect(cornerRadius: 6))
            HStack(spacing: 0) {
                Text("写った色").frame(maxWidth: .infinity)
                Text("グレー").frame(maxWidth: .infinity)
            }
            .font(.system(size: 10, weight: .semibold))
            .foregroundStyle(.white.opacity(0.8))
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(accessibilityText)
    }

    private var isUsable: Bool { sample != nil && sample?.problem == nil }

    /// 比べられないときの理由
    private var message: String? {
        switch sample?.problem {
        case .tooBright: "明るすぎて\n比べられません"
        case .tooDark: "暗すぎて\n比べられません"
        case nil: nil
        }
    }

    private var accessibilityText: String {
        guard let sample, isUsable else { return "写った色とグレーの比較" }
        var parts: [String] = []
        if abs(sample.warmth) >= GraySample.tolerance { parts.append(sample.warmth > 0 ? "黄に寄り" : "青に寄り") }
        if abs(sample.magenta) >= GraySample.tolerance { parts.append(sample.magenta > 0 ? "マゼンタに寄り" : "緑に寄り") }
        return "写った色はグレーと比べて \(parts.isEmpty ? "偏りなし" : parts.joined(separator: "、"))"
    }
}

/// 色の偏りを左右の位置で出すバー。真ん中なら偏りなし(緑の印になる)
private struct CastBar: View {
    /// 偏り(段)。まだ測っていなければ nil
    let value: Float?
    let low: (name: String, color: Color)
    let high: (name: String, color: Color)

    var body: some View {
        VStack(spacing: 2) {
            GeometryReader { geometry in
                ZStack {
                    Capsule()
                        .fill(LinearGradient(colors: [low.color, .gray, high.color], startPoint: .leading, endPoint: .trailing))
                        .frame(height: 4).opacity(0.8)
                    Rectangle().fill(.white.opacity(0.7)).frame(width: 1, height: 9)
                    if let value {
                        // バーの端は 1 段の偏り
                        Circle()
                            .fill(abs(value) < GraySample.tolerance ? .green : .white)
                            .overlay(Circle().stroke(.black.opacity(0.5), lineWidth: 1))
                            .frame(width: 9, height: 9)
                            .offset(x: CGFloat(min(max(value, -1), 1)) * (geometry.size.width - 9) / 2)
                    }
                }
                .frame(width: geometry.size.width, height: geometry.size.height)
            }
            .frame(height: 9)
            HStack {
                Text(low.name)
                Spacer()
                Text(high.name)
            }
            .font(.system(size: 9, weight: .semibold))
            .foregroundStyle(.white.opacity(0.8))
        }
        .frame(height: 22)
        .accessibilityHidden(true)
    }
}

/// 比較の枠を写真の左右どちらかの下に置く。指で左右に動かすと、離した所に近い側へ付く
struct GrayComparisonPanel: View {
    let model: EditorModel
    @AppStorage("grayPanelLeading") private var isLeading = false
    @State private var drag: CGFloat = 0

    var body: some View {
        GeometryReader { geometry in
            let margin: CGFloat = 10
            let travel = max(geometry.size.width - GrayComparisonView.width - margin * 2, 0)
            let x = min(max((isLeading ? 0 : travel) + drag, 0), travel)
            GrayComparisonView(sample: model.graySample, matching: model.matching, isLeading: isLeading,
                               onMatch: model.matchGray,
                               onMove: { withAnimation(.snappy) { isLeading.toggle() } })
                .offset(x: margin + x)
                .gesture(DragGesture(minimumDistance: 8, coordinateSpace: .global)
                    .onChanged { drag = $0.translation.width }
                    .onEnded { g in
                        // 軽くはじいたときも、その向きへ移す
                        let end = (isLeading ? 0 : travel) + g.predictedEndTranslation.width
                        withAnimation(.snappy) {
                            isLeading = end < travel / 2
                            drag = 0
                        }
                    })
                .frame(maxHeight: .infinity, alignment: .bottom)
                .padding(.bottom, margin)
        }
    }
}
