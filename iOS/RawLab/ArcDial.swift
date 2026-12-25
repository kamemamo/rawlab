// 「不便なカメラ」(fuben-camera-ios)の ArcDial.swift と同じもの。操作感をそろえるため、変えるときは両方を直す
import SwiftUI

/// 画面の下の角を中心にした、円弧のダイヤル。親指で弧に沿ってなぞって値を変える。
/// 目盛りは時計回りに大きくなり、斜め 45° の黄色い線の所がいまの値になる
struct ArcDial: View {
    enum Corner { case left, right }

    /// 目盛りの帯の幅
    static let bandWidth: CGFloat = 50
    /// 帯の外側で、指を受ける幅
    static let touchMargin: CGFloat = 14
    /// 帯の外側から数字の中心までの距離
    private static let labelInset: CGFloat = 30

    let corner: Corner
    /// 帯の外側の半径
    let radius: CGFloat
    let title: String
    let valueText: String
    @Binding var value: Double
    let range: ClosedRange<Double>
    /// 目盛り 1 本あたりの値
    let tickInterval: Double
    /// 目盛り 1 本あたりの角度（度）。円弧が小さいときは、これより広がる
    let degreesPerTick: Double
    /// 値を丸める単位（nil なら連続）
    var snap: Double? = nil
    /// 目盛りに付ける数字（nil なら短い目盛りだけ）。引数は端から数えた目盛りの番号と値
    let label: (Int, Double) -> String?
    /// 目盛りの色（値ごと）
    var tickColor: (Double) -> Color = { _ in .white }

    /// なぞっているあいだの、丸める前の値（輪が指に遅れずついてくるように、こちらで描く）
    @State private var dragValue: Double?
    @State private var lastLocation: CGPoint?
    /// なぞっているか。電話などで操作が途中で切られたときも必ず false に戻る
    @GestureState private var isDragging = false

    private var side: CGFloat { radius + Self.touchMargin }
    /// 円弧が小さいときは、数字どうしが重ならないように目盛りの間を広げる（数字を置く半径で比べる）
    private var degreesPerUnit: Double {
        degreesPerTick * max(Double((126 - Self.labelInset) / (radius - Self.labelInset)), 1) / tickInterval
    }
    /// いまの値を指す角度（真上が 0°、時計回り）
    private var pointerAngle: Double { corner == .left ? 45 : -45 }

    private func center(in size: CGSize) -> CGPoint {
        CGPoint(x: corner == .left ? 0 : size.width, y: size.height)
    }

    var body: some View {
        Canvas { context, size in
            draw(in: &context, size: size)
        }
        .frame(width: side, height: side)
        .contentShape(CornerBand(corner: corner, inner: radius - Self.bandWidth - Self.touchMargin, outer: side))
        .gesture(
            DragGesture(minimumDistance: 0)
                .updating($isDragging) { _, state, _ in state = true }
                .onChanged { gesture in drag(to: gesture.location, from: gesture.startLocation) }
        )
        .onChange(of: isDragging) { _, dragging in
            guard !dragging else { return }
            dragValue = nil
            lastLocation = nil
        }
        .accessibilityRepresentation {
            Slider(value: $value, in: range) { Text(title) }
                .accessibilityValue(valueText)
        }
    }

    // MARK: - 操作

    private func drag(to location: CGPoint, from start: CGPoint) {
        let previous = lastLocation ?? start
        lastLocation = location
        let origin = center(in: CGSize(width: side, height: side))
        let a = CGVector(dx: previous.x - origin.x, dy: previous.y - origin.y)
        let b = CGVector(dx: location.x - origin.x, dy: location.y - origin.y)
        let turned = Double(atan2(a.dx * b.dy - a.dy * b.dx, a.dx * b.dx + a.dy * b.dy)) * 180 / .pi
        // 角の近くでは少しの動きで角度が大きく変わるので、内側ほど効きを弱める
        let damping = min(Double(hypot(b.dx, b.dy) / (radius * 0.6)), 1)

        let next = (dragValue ?? value) - turned * damping / degreesPerUnit
        let clamped = min(max(next, range.lowerBound), range.upperBound)
        dragValue = clamped

        var rounded = clamped
        if let snap {
            rounded = min(max((clamped / snap).rounded() * snap, range.lowerBound), range.upperBound)
        }
        if rounded != value { value = rounded }
    }

    // MARK: - 描画

    private func draw(in context: inout GraphicsContext, size: CGSize) {
        let origin = center(in: size)
        let shown = dragValue ?? value
        func point(_ r: CGFloat, _ degrees: Double) -> CGPoint {
            let t = degrees * .pi / 180
            return CGPoint(x: origin.x + r * CGFloat(sin(t)), y: origin.y - r * CGFloat(cos(t)))
        }

        // 帯
        let middle = radius - Self.bandWidth / 2
        let ring = Path(ellipseIn: CGRect(x: origin.x - middle, y: origin.y - middle,
                                          width: middle * 2, height: middle * 2))
        context.stroke(ring, with: .color(.white.opacity(dragValue == nil ? 0.10 : 0.16)), lineWidth: Self.bandWidth)

        // 目盛りと数字（見える 90° ぶんだけ）
        let visible = 45.0
        let halfSpan = visible / degreesPerUnit
        let first = max(Int(((shown - halfSpan - range.lowerBound) / tickInterval).rounded(.up)), 0)
        let last = Int(((min(shown + halfSpan, range.upperBound) - range.lowerBound) / tickInterval + 1e-6).rounded(.down))
        if first <= last {
            for i in first...last {
                let v = range.lowerBound + Double(i) * tickInterval
                let offset = (v - shown) * degreesPerUnit
                let angle = pointerAngle + offset
                // 画面の端に近い目盛りは薄くする
                let fade = min(max((visible - abs(offset)) / 10, 0), 1)
                let text = label(i, v)
                let color = tickColor(v)
                var tick = Path()
                tick.move(to: point(radius - 4, angle))
                tick.addLine(to: point(radius - (text == nil ? 11 : 17), angle))
                context.stroke(tick, with: .color(color.opacity((text == nil ? 0.5 : 0.95) * fade)),
                               lineWidth: text == nil ? 1 : 1.5)
                if let text {
                    var rotated = context
                    let position = point(radius - Self.labelInset, angle)
                    rotated.translateBy(x: position.x, y: position.y)
                    rotated.rotate(by: .degrees(angle))
                    rotated.draw(
                        Text(text)
                            .font(.system(size: 12, weight: .semibold))
                            .monospacedDigit()
                            .foregroundStyle(.white.opacity(0.9 * fade)),
                        at: .zero
                    )
                }
            }
        }

        // いまの値を指す線（数字に重ならないよう、目盛りの所だけに引く）
        var pointer = Path()
        pointer.move(to: point(radius + 5, pointerAngle))
        pointer.addLine(to: point(radius - 19, pointerAngle))
        context.stroke(pointer, with: .color(.yellow), style: StrokeStyle(lineWidth: 3, lineCap: .round))
    }
}

/// 画面の角を中心にした、4 分の 1 の帯（指を受ける形）
private struct CornerBand: Shape {
    let corner: ArcDial.Corner
    let inner: CGFloat
    let outer: CGFloat

    func path(in rect: CGRect) -> Path {
        let center = CGPoint(x: corner == .left ? rect.minX : rect.maxX, y: rect.maxY)
        // 真上（-90°）から、画面の内側へ 90°
        let start = Angle.degrees(-90)
        let end = Angle.degrees(corner == .left ? 0 : -180)
        var path = Path()
        path.addArc(center: center, radius: outer, startAngle: start, endAngle: end, clockwise: corner == .right)
        path.addArc(center: center, radius: max(inner, 0), startAngle: end, endAngle: start, clockwise: corner == .left)
        path.closeSubpath()
        return path
    }
}
