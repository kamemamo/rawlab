import DecoderKit
import SwiftUI

/// 操作パネル: 左右の下の角に円弧のダイヤルを置く(「不便なカメラ」の ArcControlsView と同じ並べ方)。
/// 縦画面では写真の下に、横画面では画面全体に重ねて写真の左右の空いた所だけを使う
struct ArcControls<Save: View, Library: View, Crop: View, Menus: View>: View {
    let model: EditorModel
    @Binding var group: ParamGroup
    let isLandscape: Bool
    let safeArea: EdgeInsets
    let sideWidth: CGFloat
    @ViewBuilder let save: Save
    @ViewBuilder let library: Library
    @ViewBuilder let crop: Crop
    @ViewBuilder let menus: Menus

    /// 縦画面で、円弧より上(組の切り替えと値)に使う高さ
    private let headerHeight: CGFloat = 84

    var body: some View {
        GeometryReader { geometry in
            let size = geometry.size
            let radius = isLandscape ? size.height * 0.34 : max(min(size.width * 0.36, size.height - headerHeight), 100)
            // 幅の狭い画面では、保存のボタンと真ん中の数字が重ならないように小さくして下げる
            let isSmall = !isLandscape && radius < 155
            ZStack {
                if isLandscape {
                    columns(size: size, radius: radius)
                } else {
                    picker.padding(.horizontal, 8).padding(.top, 6)
                        .frame(maxHeight: .infinity, alignment: .top)
                    HStack(alignment: .bottom) {
                        leftLabel
                        Spacer()
                        rightLabel
                    }
                    .padding(.horizontal, 14)
                    .position(x: size.width / 2, y: size.height - radius - 23)
                    centerInfo.frame(width: min(120, size.width * 0.32))
                        .position(x: size.width / 2, y: size.height - radius - (isSmall ? 8 : 0))
                    save.scaleEffect(isSmall ? 0.8 : 1)
                        .position(x: size.width / 2, y: size.height - (isSmall ? 44 : 72))
                }
                HStack(alignment: .bottom, spacing: 0) {
                    leftDial(radius)
                    Spacer(minLength: 0)
                    rightDial(radius)
                }
                .frame(maxHeight: .infinity, alignment: .bottom)
                library.position(x: 39, y: size.height - 42)
                crop.position(x: size.width - 39, y: size.height - 42)
            }
        }
    }

    private func columns(size: CGSize, radius: CGFloat) -> some View {
        let width = sideWidth - 10
        let height = max(size.height - radius - 14, 0)
        return HStack(spacing: 0) {
            VStack(alignment: .leading, spacing: 12) {
                picker
                Spacer(minLength: 0)
                leftLabel
            }
            .frame(width: width, height: height)
            Spacer(minLength: 0)
            VStack(alignment: .trailing, spacing: 6) {
                menus
                centerInfo
                Spacer(minLength: 0)
                save.frame(maxWidth: .infinity)
                Spacer(minLength: 0)
                rightLabel
            }
            .frame(width: width, height: height)
        }
        .padding(.leading, safeArea.leading)
        .padding(.trailing, safeArea.trailing)
        .padding(.top, 10)
        .frame(maxHeight: .infinity, alignment: .top)
    }

    // MARK: - 組の切り替えと数字

    /// 縦画面は 1 列、横画面の細い所では 2 列に並べる
    private var picker: some View {
        let layout = isLandscape
            ? AnyLayout(PairGrid())
            : AnyLayout(HStackLayout(spacing: 4))
        return layout {
            ForEach(ParamGroup.allCases) { item in
                let selected = item == group
                let changed = item.isChanged(model.edit.settings)
                Button { group = item } label: {
                    HStack(spacing: 4) {
                        Text(item.rawValue)
                            .font(.system(size: 13, weight: .semibold))
                            .foregroundStyle(selected ? .yellow : .white.opacity(0.75))
                            .lineLimit(1).fixedSize()
                        // 調整してある組がわかるように点を付ける
                        if changed { Circle().fill(.yellow).frame(width: 4, height: 4) }
                    }
                    .frame(maxWidth: isLandscape ? .infinity : 74, minHeight: 30)
                    .background(selected ? Color.white.opacity(0.18) : .clear, in: .capsule)
                    .contentShape(.rect)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(changed ? "\(item.rawValue)、調整あり" : item.rawValue)
                .accessibilityAddTraits(selected ? .isSelected : [])
            }
        }
    }

    /// 円弧の間に出すもの。カーブのときは、点の操作のボタン
    @ViewBuilder private var centerInfo: some View {
        if group == .curve { CurveButtons(model: model) } else { shotInfo }
    }

    /// 撮ったときの設定
    private var shotInfo: some View {
        VStack(spacing: 1) {
            if let meta = model.metadata {
                infoLine("ISO", meta.iso > 0 ? "\(Int(meta.iso))" : "--")
                infoLine("SS", meta.shutterString)
                infoLine("F値", meta.aperture > 0 ? String(format: "f/%.2g", meta.aperture) : "--")
            }
        }
        .accessibilityElement(children: .combine)
    }

    private func infoLine(_ title: String, _ value: String) -> some View {
        HStack {
            Text(title).font(.system(size: 11, weight: .medium)).foregroundStyle(.white.opacity(0.65))
            Spacer(minLength: 0)
            Text(value).font(.system(size: 13, weight: .semibold)).monospacedDigit()
        }
        .lineLimit(1)
    }

    /// 輪のそばに出す、項目名といまの値。押すとその項目だけ 0 に戻す
    private func valueLabel(_ param: Param, _ alignment: HorizontalAlignment) -> some View {
        let v = value(param)
        return valueLabel(param.title, param.text(v), alignment, changed: v != 0) { set(param, 0) }
    }

    private func valueLabel(_ title: String, _ text: String, _ alignment: HorizontalAlignment, changed: Bool, dimmed: Bool = true,
                            reset: @escaping () -> Void) -> some View {
        Button(action: reset) {
            VStack(alignment: alignment, spacing: 0) {
                HStack(spacing: 4) {
                    Text(title)
                    if changed { Image(systemName: "arrow.counterclockwise").foregroundStyle(.yellow) }
                }
                .font(.system(size: 12, weight: .semibold)).foregroundStyle(.white.opacity(0.7))
                Text(text).font(.system(size: 20, weight: .bold)).monospacedDigit()
            }
            .fixedSize()
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .disabled(!changed && dimmed)
        .accessibilityLabel("\(title)を戻す")
    }

    @ViewBuilder private var leftLabel: some View {
        if let params = group.params {
            valueLabel(params.left, .leading)
        } else {
            curveSlideButton
        }
    }

    /// カーブの左の値。押すと、左の円弧の働きを「明るさを選ぶ」と「点を横に動かす」で切り替える
    private var curveSlideButton: some View {
        let slides = model.slidesCurve, enabled = model.canSlideCurve && model.preview != nil
        return Button { model.slidesCurve.toggle() } label: {
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 4) {
                    Text(slides ? "点の位置" : "元の明るさ")
                    if enabled { Image(systemName: "arrow.left.and.right") }
                }
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(slides ? .black : .white.opacity(enabled ? 0.95 : 0.7))
                .padding(.horizontal, enabled ? 7 : 0)
                // 右の「仕上がり」と高さがそろうように、地は文字の外へはみ出させる
                .background {
                    Capsule().fill(slides ? CurveColor.slide : .white.opacity(enabled ? 0.15 : 0)).padding(.vertical, -2)
                }
                Text(Self.level(model.curveSpot.x)).font(.system(size: 20, weight: .bold)).monospacedDigit()
                    .foregroundStyle(slides ? CurveColor.slide : .white)
            }
            .fixedSize()
            .contentShape(Rectangle().inset(by: -6))
        }
        .buttonStyle(.plain)
        // disabled だと数字まで薄くなる
        .allowsHitTesting(enabled)
        .accessibilityHidden(!enabled)
        .accessibilityLabel("左の円弧で点を横に動かす")
        .accessibilityAddTraits(slides ? .isSelected : [])
    }

    @ViewBuilder private var rightLabel: some View {
        if let params = group.params {
            valueLabel(params.right, .trailing)
        } else {
            valueLabel("仕上がり", Self.level(model.curveSpot.y), .trailing, changed: model.canResetCurve,
                       dimmed: false, reset: model.resetCurve)
        }
    }

    /// 0〜1 の明るさを、0〜255 の数字にする
    private static func level(_ v: Double) -> String { "\(Int((v * 255).rounded()))" }

    // MARK: - 円弧のダイヤル

    @ViewBuilder private func leftDial(_ radius: CGFloat) -> some View {
        if let params = group.params {
            dial(params.left, .left, radius)
        } else {
            let slides = model.slidesCurve
            curveDial(slides ? "点の位置" : "元の明るさ", .left, radius, model.curveSpot.x,
                      color: slides ? CurveColor.slide : .white) { model.turnCurve(to: $0) }
        }
    }

    @ViewBuilder private func rightDial(_ radius: CGFloat) -> some View {
        if let params = group.params {
            dial(params.right, .right, radius)
        } else {
            curveDial("仕上がり", .right, radius, model.curveSpot.y) { model.moveCurve(to: $0) }
        }
    }

    /// カーブの円弧。左で直したい明るさを選ぶか点を横に動かし、右でそこを上げ下げする
    private func curveDial(_ title: String, _ corner: ArcDial.Corner, _ radius: CGFloat, _ value: Double,
                           color: Color = .white, set: @escaping (Double) -> Void) -> some View {
        ArcDial(
            corner: corner, radius: radius, title: title, valueText: Self.level(value),
            value: Binding(get: { value * 255 }, set: { set($0 / 255) }),
            range: 0...255, tickInterval: 5, degreesPerTick: 5, snap: 1,
            label: { i, v in i % 5 == 0 ? "\(Int(v))" : nil },
            tickColor: { _ in color }
        )
        .disabled(model.preview == nil)
        .opacity(model.preview == nil ? 0.35 : 1)
    }

    private func value(_ param: Param) -> Double { model.edit.settings[keyPath: param.keyPath] }

    private func set(_ param: Param, _ v: Double) {
        // 0 のすぐ下から丸めた「-0」を、ただの 0 にする
        model.edit.settings[keyPath: param.keyPath] = v == 0 ? 0 : v
    }

    private func dial(_ param: Param, _ corner: ArcDial.Corner, _ radius: CGFloat) -> some View {
        let every = param.tick.labelEvery
        return ArcDial(
            corner: corner, radius: radius, title: param.title, valueText: param.text(value(param)),
            value: Binding(get: { value(param) }, set: { set(param, $0) }),
            range: param.range, tickInterval: param.tick.interval, degreesPerTick: 5, snap: param.step,
            label: { i, v in i % every == 0 ? param.tickText(v) : nil },
            tickColor: param.tickColor
        )
        // 組を切り替えたら、なぞりかけの値を持ち越さない
        .id(param)
        .disabled(model.preview == nil)
        .opacity(model.preview == nil ? 0.35 : 1)
    }
}

/// 2 列に並べる
private struct PairGrid: Layout {
    private let rowHeight: CGFloat = 32

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        CGSize(width: proposal.width ?? 124, height: rowHeight * CGFloat((subviews.count + 1) / 2))
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let cell = CGSize(width: bounds.width / 2, height: rowHeight)
        for (i, view) in subviews.enumerated() {
            view.place(at: CGPoint(x: bounds.minX + cell.width * CGFloat(i % 2), y: bounds.minY + cell.height * CGFloat(i / 2)),
                       proposal: ProposedViewSize(cell))
        }
    }
}
