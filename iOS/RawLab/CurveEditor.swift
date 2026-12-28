import DecoderKit
import SwiftUI

/// トーンカーブのグラフを、写真の左右どちらかの上に置く
struct CurvePanel: View {
    let model: EditorModel
    @AppStorage("curvePanelLeading") private var isLeading = true

    private let width: CGFloat = 160

    var body: some View {
        SidePanel(isLeading: $isLeading, width: width, edge: .top) { move in
            VStack(spacing: 0) {
                PanelHandle(isLeading: isLeading, onMove: move)
                CurveGraph(model: model).frame(height: 144)
            }
            .padding(.horizontal, 4).padding(.bottom, 4)
            .frame(width: width)
            .background(.black.opacity(0.55), in: .rect(cornerRadius: 10))
        }
    }
}

/// 円弧の間に置く、点の操作のボタン
struct CurveButtons: View {
    let model: EditorModel

    var body: some View {
        VStack(spacing: 6) {
            Menu {
                ForEach(CurveShape.allCases) { shape in
                    Button(shape.rawValue) { model.setCurve(shape.points) }
                }
                Divider()
                Button("直線に戻す", systemImage: "arrow.counterclockwise") { model.setCurve([]) }
                    .disabled(model.edit.settings.curve.isEmpty)
            } label: { label("よく使う形") }
                .buttonStyle(.plain)
                .disabled(model.preview == nil)
            HStack(spacing: 3) {
                stepButton("左の点を選ぶ", "chevron.left", forward: false)
                Button(action: model.resetCurve) { label("点を消す") }
                    .buttonStyle(.plain)
                    .disabled(!model.canResetCurve)
                    .opacity(model.canResetCurve ? 1 : 0.4)
                stepButton("右の点を選ぶ", "chevron.right", forward: true)
            }
        }
    }

    /// となりの点へ移るボタン。円弧で点に合わせる手間を省く
    private func stepButton(_ title: String, _ icon: String, forward: Bool) -> some View {
        let point = model.preview == nil ? nil : model.neighborPoint(forward: forward)
        return Button { if let point { model.selectCurve(at: point.x) } } label: {
            Image(systemName: icon).font(.system(size: 13, weight: .bold)).foregroundStyle(.white)
                .frame(width: 30, height: 26)
                .background(.white.opacity(0.15), in: .capsule)
                // 小さいので、少し外を押しても効くようにする
                .contentShape(Rectangle().inset(by: -4))
        }
        .buttonStyle(.plain)
        .disabled(point == nil)
        .opacity(point == nil ? 0.4 : 1)
        .accessibilityLabel(title)
    }

    private func label(_ text: String) -> some View {
        Text(text).font(.system(size: 12, weight: .bold)).foregroundStyle(.white)
            .lineLimit(1).fixedSize()
            .frame(maxWidth: .infinity, minHeight: 26)
            .background(.white.opacity(0.15), in: .capsule)
            .contentShape(.capsule)
    }
}

enum CurveColor {
    /// 左の円弧で点を横に動かしている間の色。ふだんの黄色と見分ける
    static let slide = Color.cyan
}

/// よく使う形。Mac 版と同じ
enum CurveShape: String, CaseIterable, Identifiable {
    case softS = "弱い S 字", strongS = "強い S 字", brighter = "明るく", darker = "暗く", deepBlack = "黒を締める"

    var id: String { rawValue }

    var points: [CurvePoint] {
        switch self {
        case .softS: [CurvePoint(x: 0.25, y: 0.21), CurvePoint(x: 0.75, y: 0.79)]
        case .strongS: [CurvePoint(x: 0.25, y: 0.16), CurvePoint(x: 0.75, y: 0.84)]
        case .brighter: [CurvePoint(x: 0.5, y: 0.6)]
        case .darker: [CurvePoint(x: 0.5, y: 0.4)]
        case .deepBlack: [CurvePoint(x: 0.08, y: 0.02)]
        }
    }
}

/// 横が元の明るさ、縦が仕上がりの明るさ。円弧のほかに、指でも触れる:
/// 触れるとその明るさを選び、なぞると点を動かす(点のない所なら足す)
private struct CurveGraph: View {
    let model: EditorModel

    /// なぞり始めたときの、選んだ所の値。指で点が隠れないよう、点は指の動いた分だけ動かす
    @State private var grabbed: (start: CGPoint, spot: CurvePoint)?
    @State private var moving = false

    /// 指でつかめる広さ
    private let reach: CGFloat = 24
    /// 端の点が枠で切れないように、内側に空ける幅
    private let inset: CGFloat = 8

    var body: some View {
        GeometryReader { geometry in
            let size = geometry.size
            Canvas { context, size in draw(context, size) }
                .contentShape(.rect)
                .gesture(DragGesture(minimumDistance: 0)
                    .onChanged { drag($0, size) }
                    .onEnded { _ in grabbed = nil })
        }
        // 同じ操作が円弧でできる
        .accessibilityHidden(true)
    }

    private func plot(_ size: CGSize) -> CGRect { CGRect(origin: .zero, size: size).insetBy(dx: inset, dy: inset) }

    private func position(_ p: CurvePoint, _ size: CGSize) -> CGPoint {
        let area = plot(size)
        return CGPoint(x: area.minX + area.width * p.x, y: area.maxY - area.height * p.y)
    }

    private func drag(_ value: DragGesture.Value, _ size: CGSize) {
        let area = plot(size), start = value.startLocation
        if grabbed?.start != start {
            func distance(_ p: CurvePoint) -> CGFloat {
                let c = position(p, size)
                return hypot(c.x - start.x, c.y - start.y)
            }
            let near = model.curvePoints.min { distance($0) < distance($1) }
            model.selectCurve(at: near.flatMap { distance($0) < reach ? $0.x : nil } ?? (start.x - area.minX) / area.width)
            grabbed = (start, model.curveSpot)
            moving = false
        }
        // 触れただけでは点を足さない
        if hypot(value.translation.width, value.translation.height) > 4 { moving = true }
        guard moving, let from = grabbed?.spot else { return }
        if model.curveIndex == nil { model.moveCurve(to: from.y) }
        model.moveCurve(to: from.y - value.translation.height / area.height, x: from.x + value.translation.width / area.width)
    }

    private func draw(_ context: GraphicsContext, _ size: CGSize) {
        func at(_ x: Double, _ y: Double) -> CGPoint { position(CurvePoint(x: x, y: y), size) }
        let points = model.curvePoints, spot = model.curveSpot, selected = model.curveIndex
        let accent = model.slidesCurve ? CurveColor.slide : .yellow
        // カーブをかける前のヒストグラム
        for values in model.curveHistogram?.channels ?? [] {
            var area = Path()
            area.move(to: at(0, 0))
            for (i, v) in values.enumerated() {
                area.addLine(to: at(Double(i) / Double(values.count - 1), Double(v)))
            }
            area.addLine(to: at(1, 0))
            area.closeSubpath()
            context.fill(area, with: .color(.white.opacity(0.1)))
        }
        var grid = Path()
        for i in 1..<4 {
            let k = Double(i) / 4
            grid.move(to: at(k, 0))
            grid.addLine(to: at(k, 1))
            grid.move(to: at(0, k))
            grid.addLine(to: at(1, k))
        }
        context.stroke(grid, with: .color(.white.opacity(0.1)), lineWidth: 1)
        var diagonal = Path()
        diagonal.move(to: at(0, 0))
        diagonal.addLine(to: at(1, 1))
        context.stroke(diagonal, with: .color(.white.opacity(0.25)), lineWidth: 1)

        // 選んでいる明るさ
        var cursor = Path()
        cursor.move(to: at(spot.x, 0))
        cursor.addLine(to: at(spot.x, 1))
        context.stroke(cursor, with: .color(accent.opacity(0.5)), lineWidth: 1)

        var line = Path()
        for i in 0...200 {
            let x = Double(i) / 200
            let c = at(x, min(max(ToneCurve.evaluate(points, at: x), 0), 1))
            if i == 0 { line.move(to: c) } else { line.addLine(to: c) }
        }
        context.stroke(line, with: .color(.white), lineWidth: 2)
        func dot(_ p: CurvePoint, _ r: CGFloat) -> Path {
            let c = position(p, size)
            return Path(ellipseIn: CGRect(x: c.x - r, y: c.y - r, width: r * 2, height: r * 2))
        }
        for (i, p) in points.enumerated() where i != selected { context.fill(dot(p, 4.5), with: .color(.white)) }
        if selected != nil {
            context.fill(dot(spot, 6.5), with: .color(accent))
        } else {
            // まだ点のない所を選んでいるときは、輪で示す
            context.fill(dot(spot, 6), with: .color(.black.opacity(0.6)))
            context.stroke(dot(spot, 6), with: .color(.yellow), lineWidth: 2)
        }
    }
}
