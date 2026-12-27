import SwiftUI

/// 写真の左右どちらかに置く枠。指で左右に動かすと、離した所に近い側へ付く
struct SidePanel<Content: View>: View {
    @Binding var isLeading: Bool
    let width: CGFloat
    /// 写真の上と下の、どちらに寄せるか
    let edge: VerticalEdge
    /// 引数は、反対側へ移す操作(PanelHandle に渡す)
    @ViewBuilder let content: (@escaping () -> Void) -> Content
    @State private var drag: CGFloat = 0

    var body: some View {
        GeometryReader { geometry in
            let margin: CGFloat = 10
            let travel = max(geometry.size.width - width - margin * 2, 0)
            let x = min(max((isLeading ? 0 : travel) + drag, 0), travel)
            content { withAnimation(.snappy) { isLeading.toggle() } }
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
                .frame(maxHeight: .infinity, alignment: edge == .top ? .top : .bottom)
                .padding(edge == .top ? .top : .bottom, margin)
        }
    }
}

/// つまみ。枠ごと指で動かせることの目印で、押しても反対側へ移る
struct PanelHandle: View {
    let isLeading: Bool
    let onMove: () -> Void

    var body: some View {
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
}
