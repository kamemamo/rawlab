import DecoderKit
import SwiftUI

/// 編集画面。「不便なカメラ」の撮影画面と同じ並べ方にする:
/// 縦画面では写真の下に、左右の円弧のダイヤルと保存のボタン。横画面では写真の左右に置く
struct EditorView: View {
    @State private var model: EditorModel
    /// 回転やトリミングで操作パネルを作り直しても、選んだ組を保つ
    @State private var group = ParamGroup.light
    @State private var showsOriginal = false
    @State private var safeArea = EdgeInsets()
    @AppStorage("showHistogram") private var showsHistogram = true
    @AppStorage("exportFormat") private var format = ExportFormat.heic
    @Environment(\.scenePhase) private var phase
    @Environment(\.dismiss) private var dismiss
    @Environment(\.verticalSizeClass) private var verticalSizeClass

    private var isLandscape: Bool { verticalSizeClass == .compact }
    private let topBarHeight: CGFloat = 44
    /// 横画面で写真の左右に空ける幅(安全領域の内側)
    private let sideWidth: CGFloat = 134
    /// 横画面の余白。左右に安全領域のない iPhone SE でも、画面の端に付かないようにする
    private var landscapeInsets: EdgeInsets {
        var insets = safeArea
        insets.leading = max(insets.leading, 14)
        insets.trailing = max(insets.trailing, 14)
        return insets
    }

    init(item: RawItem) { _model = State(initialValue: EditorModel(item: item)) }

    var body: some View {
        GeometryReader { geometry in
            let size = geometry.size
            if isLandscape { landscape(size) } else { portrait(size) }
        }
        // 円弧は画面の端まであるので、安全領域の外まで広げ、余白は部品ごとに付ける
        .ignoresSafeArea()
        .background {
            Color.clear.onGeometryChange(for: EdgeInsets.self) { $0.safeAreaInsets } action: { safeArea = $0 }
        }
        .background(.black)
        .toolbar(.hidden, for: .navigationBar)
        .statusBarHidden()
        // 下の端の近くで円弧を回すので、ホームへ戻る操作を 2 回目のなぞりまで待たせる
        .defersSystemGestures(on: .bottom)
        .task { if model.preview == nil { model.load() } }
        .onChange(of: group, initial: true) {
            model.comparing = group == .color
            model.curving = group == .curve
        }
        .onDisappear { model.store() }
        .onChange(of: phase) { _, phase in if phase != .active { model.store() } }
        .alert("エラー", isPresented: .init(get: { model.errorText != nil }, set: { if !$0 { model.errorText = nil } })) {
            Button("OK") {}
        } message: { Text(model.errorText ?? "") }
    }

    // MARK: - 並べ方

    private func portrait(_ size: CGSize) -> some View {
        let top = safeArea.top + topBarHeight
        let minPanel = 232 + safeArea.bottom * 0.5
        let photoHeight = max(min(size.width * 4 / 3, size.height - top - minPanel), 0)
        return VStack(spacing: 0) {
            HStack {
                formatMenu
                Spacer()
                decoderMenu
            }
            .padding(.horizontal, 16)
            .frame(height: topBarHeight)
            .padding(.top, safeArea.top)
            .opacity(model.cropping ? 0 : 1)
            .disabled(model.cropping)
            photo.frame(height: photoHeight)
            Group {
                if model.cropping { cropControls } else { controls }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }

    private func landscape(_ size: CGSize) -> some View {
        ZStack {
            photo
                .padding(.vertical, 8)
                .padding(.horizontal, model.cropping ? 0 : sideWidth)
                .padding(.trailing, model.cropping ? 300 : 0)
                .padding(landscapeInsets)
            if model.cropping {
                cropControls.frame(width: 300)
                    .padding(landscapeInsets)
                    .frame(maxWidth: .infinity, alignment: .trailing)
            } else {
                controls
            }
        }
    }

    private var controls: some View {
        ArcControls(model: model, group: $group, isLandscape: isLandscape, safeArea: landscapeInsets, sideWidth: sideWidth) {
            saveButton
        } library: {
            roundButton("一覧に戻る", "square.grid.2x2") { dismiss() }
        } crop: {
            roundButton("トリミング", "crop") { model.cropping = true }
                .disabled(model.preview == nil)
        } menus: {
            HStack(spacing: 0) {
                formatMenu
                Spacer(minLength: 0)
                decoderMenu
            }
        }
    }

    private var cropControls: some View { CropControls(model: model) }

    // MARK: - 写真

    private var photo: some View {
        ZStack {
            Color.black
            if let image = showsOriginal ? model.original : model.preview {
                if model.cropping {
                    CropView(image: image, crop: Binding(
                        get: { model.edit.settings.crop ?? .full },
                        set: { model.edit.settings.crop = $0.isFull ? nil : $0 }))
                } else {
                    ZoomableImage(image: image, marker: group == .color ? model.grayMarker : nil,
                                  onTap: group == .color ? { model.setGrayPoint($0) } : nil)
                }
            }
            if model.loading { ProgressView().tint(.white) }
        }
        .clipped()
        .overlay(alignment: .bottom) {
            if !model.cropping, model.preview != nil { compareButton.padding(.bottom, 10) }
        }
        .overlay {
            if group == .color, !model.cropping, model.preview != nil { GrayComparisonPanel(model: model) }
            if group == .curve, !model.cropping, model.preview != nil { CurvePanel(model: model) }
        }
        .overlay(alignment: .topLeading) {
            // カーブのグラフにはヒストグラムも入っているので、重ねて出さない
            if showsHistogram, group != .curve, !model.cropping, let histogram = showsOriginal ? model.originalHistogram : model.histogram {
                HistogramOverlay(histogram: histogram).padding(10)
            }
        }
        .overlay(alignment: .topTrailing) {
            if group != .curve, !model.cropping, model.preview != nil { histogramButton }
        }
        .overlay(alignment: .top) {
            if let toast = model.toast {
                Text(toast).font(.footnote)
                    .padding(.horizontal, 14).padding(.vertical, 8)
                    .background(.black.opacity(0.7), in: .capsule)
                    .padding(.top, 12)
                    .transition(.opacity)
            }
        }
        .animation(.easeOut(duration: 0.2), value: model.toast)
    }

    private var histogramButton: some View {
        Button { showsHistogram.toggle() } label: {
            Image(systemName: "chart.bar.fill")
                .font(.system(size: 13, weight: .semibold))
                .foregroundStyle(showsHistogram ? .yellow : .white)
                .frame(width: 32, height: 32)
                .background(.black.opacity(0.5), in: .circle)
                // 押せる範囲は見た目より広くする
                .padding(6)
                .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .padding(4)
        .accessibilityLabel("ヒストグラム")
        .accessibilityValue(showsHistogram ? "オン" : "オフ")
    }

    /// 押している間だけ、調整する前を見せる
    private var compareButton: some View {
        Text(showsOriginal ? "調整前" : "押して比較")
            .font(.system(size: 12, weight: .bold))
            .foregroundStyle(showsOriginal ? .yellow : .white)
            .padding(.horizontal, 14).frame(height: 32)
            .background(.black.opacity(0.5), in: .capsule)
            .contentShape(.capsule)
            .gesture(DragGesture(minimumDistance: 0)
                .onChanged { _ in showsOriginal = true }
                .onEnded { _ in showsOriginal = false })
            .accessibilityLabel("押している間、調整前を表示")
    }

    // MARK: - ボタン

    private var formatMenu: some View {
        Menu {
            Picker("保存形式", selection: $format) {
                Text("HEIF").tag(ExportFormat.heic)
                Text("JPEG").tag(ExportFormat.jpeg)
            }
        } label: { capsule(format == .heic ? "HEIF" : "JPEG", highlighted: false) }
            // 自前の枠があるので、「ボタンの形」の設定がオンでも枠を重ねない
            .buttonStyle(.plain)
            .accessibilityLabel("保存形式 \(format == .heic ? "HEIF" : "JPEG")")
    }

    private var decoderMenu: some View {
        let isNative = model.edit.decoderID == NativeDecoder().id
        return Menu {
            Picker("デコーダー", selection: $model.edit.decoderID) {
                Text("RawLab(自前)").tag(NativeDecoder().id)
                    .selectionDisabled(model.nativeReason != nil)
                Text("Apple").tag(CoreImageDecoder().id)
            }
            if let reason = model.nativeReason { Text("RawLab(自前)は使えません: \(reason)") }
            Divider()
            Button("調整をすべて戻す", systemImage: "arrow.counterclockwise", role: .destructive) { model.reset() }
                .disabled(model.edit.settings == DevelopSettings())
        } label: { capsule(isNative ? "自前" : "Apple", highlighted: isNative) }
            // 自前の枠があるので、「ボタンの形」の設定がオンでも枠を重ねない
            .buttonStyle(.plain)
            .accessibilityLabel("デコーダー \(isNative ? "自前" : "Apple")")
    }

    private func capsule(_ text: String, highlighted: Bool) -> some View {
        Text(text)
            .font(.system(size: 13, weight: .bold))
            .foregroundStyle(highlighted ? .black : .white)
            .lineLimit(1).fixedSize()
            .padding(.horizontal, 10).padding(.vertical, 5)
            .background(highlighted ? Color.yellow : .white.opacity(0.15), in: .capsule)
    }

    /// カメラのシャッターと同じ形の、保存のボタン
    private var saveButton: some View {
        Button { model.saveToPhotos(format) } label: {
            ZStack {
                Circle().stroke(.white, lineWidth: 4).frame(width: 76, height: 76)
                Circle().fill(.white).frame(width: 62, height: 62)
                if model.saving {
                    ProgressView().tint(.black)
                } else {
                    Image(systemName: "square.and.arrow.down")
                        .font(.system(size: 24, weight: .semibold)).foregroundStyle(.black)
                }
            }
        }
        .buttonStyle(PressedScale())
        .disabled(model.preview == nil || model.saving || model.loading)
        .accessibilityLabel(model.saving ? "保存中" : "写真アプリに保存")
    }

    private func roundButton(_ title: String, _ icon: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: icon)
                .font(.system(size: 15, weight: .medium)).foregroundStyle(.white)
                .frame(width: 40, height: 40)
                .background(.white.opacity(0.12), in: .circle)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(title)
    }
}

private struct PressedScale: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? 0.92 : 1)
            .animation(.easeOut(duration: 0.1), value: configuration.isPressed)
    }
}
