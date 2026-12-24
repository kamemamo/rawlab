import DecoderKit
import SwiftUI

/// 切り抜く範囲を指で決める。四隅で大きさ、中で位置を動かす
struct CropView: View {
    let image: UIImage
    @Binding var crop: CropRect
    /// 動かし始めたときの範囲
    @State private var start: CropRect?

    private static let minimum = 0.08

    var body: some View {
        GeometryReader { geo in
            let area = geo.size
            let k = min((area.width - 40) / image.size.width, (area.height - 40) / image.size.height)
            let size = CGSize(width: image.size.width * k, height: image.size.height * k)
            let rect = CGRect(x: crop.x * size.width, y: crop.y * size.height,
                              width: crop.width * size.width, height: crop.height * size.height)
            ZStack(alignment: .topLeading) {
                Image(uiImage: image).resizable()
                Path { p in
                    p.addRect(CGRect(origin: .zero, size: size))
                    p.addRect(rect)
                }
                .fill(.black.opacity(0.6), style: FillStyle(eoFill: true))
                Path { p in
                    for i in 1...2 {
                        let t = CGFloat(i) / 3
                        p.move(to: CGPoint(x: rect.minX + rect.width * t, y: rect.minY))
                        p.addLine(to: CGPoint(x: rect.minX + rect.width * t, y: rect.maxY))
                        p.move(to: CGPoint(x: rect.minX, y: rect.minY + rect.height * t))
                        p.addLine(to: CGPoint(x: rect.maxX, y: rect.minY + rect.height * t))
                    }
                }
                .stroke(.white.opacity(0.4), lineWidth: 0.5)
                Rectangle().stroke(.white, lineWidth: 1.5)
                    .contentShape(.rect)
                    .frame(width: rect.width, height: rect.height)
                    .offset(x: rect.minX, y: rect.minY)
                    .gesture(drag(size) { s, dx, dy in
                        CropRect(x: min(max(s.x + dx, 0), 1 - s.width), y: min(max(s.y + dy, 0), 1 - s.height),
                                 width: s.width, height: s.height)
                    })
                ForEach(0..<4, id: \.self) { corner in
                    let left = corner % 2 == 0, top = corner < 2
                    Circle().fill(.white).frame(width: 16, height: 16)
                        .frame(width: 48, height: 48).contentShape(.rect)
                        .offset(x: (left ? rect.minX : rect.maxX) - 24, y: (top ? rect.minY : rect.maxY) - 24)
                        .gesture(drag(size) { s, dx, dy in Self.resize(s, dx, dy, left: left, top: top) })
                }
            }
            .frame(width: size.width, height: size.height)
            .position(x: area.width / 2, y: area.height / 2)
        }
    }

    private func drag(_ size: CGSize, _ move: @escaping (CropRect, Double, Double) -> CropRect) -> some Gesture {
        DragGesture(minimumDistance: 1, coordinateSpace: .global)
            .onChanged { g in
                let s = start ?? crop
                start = s
                crop = move(s, g.translation.width / size.width, g.translation.height / size.height)
            }
            .onEnded { _ in start = nil }
    }

    private static func resize(_ s: CropRect, _ dx: Double, _ dy: Double, left: Bool, top: Bool) -> CropRect {
        var x0 = s.x, y0 = s.y, x1 = s.x + s.width, y1 = s.y + s.height
        if left { x0 = min(max(x0 + dx, 0), x1 - minimum) } else { x1 = max(min(x1 + dx, 1), x0 + minimum) }
        if top { y0 = min(max(y0 + dy, 0), y1 - minimum) } else { y1 = max(min(y1 + dy, 1), y0 + minimum) }
        return CropRect(x: x0, y: y0, width: x1 - x0, height: y1 - y0)
    }

    /// 縦横比(幅 ÷ 高さ)に合う、いちばん大きな範囲を中央に置く
    static func centered(ratio: Double, image: CGSize) -> CropRect {
        let r = ratio * image.height / image.width  // 割合どうしの比に直す
        let w = min(1, r), h = min(1, 1 / r)
        return CropRect(x: (1 - w) / 2, y: (1 - h) / 2, width: w, height: h)
    }
}

/// トリミングの下の段: 縦横比のボタンと、キャンセル・完了
struct CropControls: View {
    @Bindable var model: EditorModel
    @State private var before: CropRect?

    private let ratios: [(String, Double)] = [("1:1", 1), ("4:3", 4 / 3), ("3:2", 3 / 2), ("16:9", 16 / 9)]

    var body: some View {
        VStack(spacing: 14) {
            HStack(spacing: 8) {
                Button("全体") { model.edit.settings.crop = nil }
                ForEach(ratios, id: \.0) { name, ratio in
                    Button(name) {
                        guard let size = model.preview?.size else { return }
                        // 縦の写真では縦長にする
                        model.edit.settings.crop = CropView.centered(ratio: size.width >= size.height ? ratio : 1 / ratio, image: size)
                    }
                }
            }
            .buttonStyle(.bordered).font(.footnote)
            HStack {
                Button("キャンセル") {
                    model.edit.settings.crop = before
                    model.cropping = false
                }
                Spacer()
                Button("完了") { model.cropping = false }.bold()
            }
        }
        .padding(16)
        .onAppear { before = model.edit.settings.crop }
    }
}
