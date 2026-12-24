import DecoderKit
import SwiftUI

/// 調整できる項目。範囲は Mac 版と同じ
enum Param: String, CaseIterable, Identifiable {
    case exposure = "露出", temperature = "色温度", tint = "色かぶり", contrast = "コントラスト"
    case highlights = "ハイライト", shadows = "シャドウ", saturation = "彩度", vibrance = "自然な彩度"

    var id: String { rawValue }

    var icon: String {
        switch self {
        case .exposure: "plusminus.circle"
        case .temperature: "thermometer.medium"
        case .tint: "drop"
        case .contrast: "circle.lefthalf.filled"
        case .highlights: "sun.max"
        case .shadows: "moon"
        case .saturation: "paintpalette"
        case .vibrance: "sparkles"
        }
    }

    var keyPath: WritableKeyPath<DevelopSettings, Double> {
        switch self {
        case .exposure: \.exposure
        case .temperature: \.temperature
        case .tint: \.tint
        case .contrast: \.contrast
        case .highlights: \.highlights
        case .shadows: \.shadows
        case .saturation: \.saturation
        case .vibrance: \.vibrance
        }
    }

    var range: ClosedRange<Double> {
        switch self {
        case .exposure: -2.5...2.5
        case .temperature: -5000...5000
        case .tint: -60...60
        case .highlights: 0...1
        default: -1...1
        }
    }

    var step: Double {
        switch self {
        case .exposure: 0.05
        case .temperature: 50
        case .tint: 1
        default: 0.01
        }
    }

    func text(_ v: Double) -> String {
        switch self {
        case .exposure: String(format: "%+.2f EV", v)
        case .temperature: String(format: "%+.0f K", v)
        case .tint: String(format: "%+.0f", v)
        case .highlights: String(format: "%.2f", v)
        default: String(format: "%+.2f", v)
        }
    }
}

struct EditorView: View {
    @State private var model: EditorModel
    @State private var param = Param.exposure
    @State private var showsOriginal = false
    @Environment(\.scenePhase) private var phase

    init(item: RawItem) { _model = State(initialValue: EditorModel(item: item)) }

    var body: some View {
        VStack(spacing: 0) {
            photo
            if model.cropping {
                CropControls(model: model)
            } else {
                controls
            }
        }
        .background(.black)
        .navigationTitle(model.item.name)
        .navigationBarTitleDisplayMode(.inline)
        .navigationBarBackButtonHidden(model.cropping)
        .toolbar { if !model.cropping { toolbar } }
        .task { if model.preview == nil { model.load() } }
        .onDisappear { model.store() }
        .onChange(of: phase) { _, phase in if phase != .active { model.store() } }
        .alert("エラー", isPresented: .init(get: { model.errorText != nil }, set: { if !$0 { model.errorText = nil } })) {
            Button("OK") {}
        } message: { Text(model.errorText ?? "") }
        .alert(model.savedMessage ?? "", isPresented: .init(get: { model.savedMessage != nil }, set: { if !$0 { model.savedMessage = nil } })) {
            Button("OK") {}
        }
    }

    @ViewBuilder private var photo: some View {
        ZStack {
            Color.black
            if let image = showsOriginal ? model.original : model.preview {
                if model.cropping {
                    CropView(image: image, crop: Binding(
                        get: { model.edit.settings.crop ?? .full },
                        set: { model.edit.settings.crop = $0.isFull ? nil : $0 }))
                } else {
                    ZoomableImage(image: image)
                }
            }
            if model.loading || model.saving {
                ProgressView(model.saving ? "現像して保存中" : "読み込み中")
                    .padding(20).background(.regularMaterial, in: .rect(cornerRadius: 12))
            }
        }
        .overlay(alignment: .bottomLeading) {
            if !model.cropping, let meta = model.metadata {
                Text(verbatim: "ISO \(Int(meta.iso))  \(meta.shutterString)  \(String(format: "f/%.1f", meta.aperture))")
                    .font(.caption.monospacedDigit()).foregroundStyle(.white.opacity(0.8))
                    .padding(6).background(.black.opacity(0.4), in: .rect(cornerRadius: 6)).padding(8)
            }
        }
        .overlay(alignment: .bottomTrailing) {
            if !model.cropping { compareButton }
        }
    }

    /// 押している間だけ、調整する前を見せる
    private var compareButton: some View {
        Text(showsOriginal ? "調整前" : "押して比較").font(.caption)
            .padding(8).background(.black.opacity(0.5), in: .capsule).padding(8)
            .gesture(DragGesture(minimumDistance: 0)
                .onChanged { _ in showsOriginal = true }
                .onEnded { _ in showsOriginal = false })
            .accessibilityLabel("押している間、調整前を表示")
    }

    private var controls: some View {
        VStack(spacing: 10) {
            let value = Binding(get: { model.edit.settings[keyPath: param.keyPath] },
                                set: { model.edit.settings[keyPath: param.keyPath] = $0 })
            HStack {
                Text(param.rawValue).font(.subheadline.bold())
                Spacer()
                Text(param.text(value.wrappedValue)).font(.subheadline.monospacedDigit())
                Button("戻す", systemImage: "arrow.counterclockwise") { value.wrappedValue = 0 }
                    .labelStyle(.iconOnly).disabled(value.wrappedValue == 0)
                    .accessibilityLabel("\(param.rawValue)を戻す")
            }
            Slider(value: value, in: param.range, step: param.step)
                .accessibilityLabel(param.rawValue)
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 4) {
                    ForEach(Param.allCases) { p in
                        Button { param = p } label: { tab(p) }.buttonStyle(.plain)
                            .accessibilityAddTraits(p == param ? .isSelected : [])
                    }
                }
            }
        }
        .padding(.horizontal, 16).padding(.vertical, 10)
        .disabled(model.preview == nil)
    }

    private func tab(_ p: Param) -> some View {
        let changed = model.edit.settings[keyPath: p.keyPath] != 0
        return VStack(spacing: 4) {
            Image(systemName: p.icon).font(.title3).frame(height: 24)
            Text(p.rawValue).font(.caption2)
            Circle().fill(changed ? Color.orange : .clear).frame(width: 5, height: 5)
        }
        .foregroundStyle(p == param ? Color.orange : .secondary)
        .frame(minWidth: 66).padding(.vertical, 6).contentShape(.rect)
    }

    @ToolbarContentBuilder private var toolbar: some ToolbarContent {
        ToolbarItemGroup(placement: .primaryAction) {
            Menu {
                Picker("デコーダー", selection: $model.edit.decoderID) {
                    Text("RawLab(自前)").tag(NativeDecoder().id)
                        .selectionDisabled(model.nativeReason != nil)
                    Text("Apple").tag(CoreImageDecoder().id)
                }
                if let reason = model.nativeReason { Text("RawLab(自前)は使えません: \(reason)") }
                Divider()
                Button("調整をすべて戻す", systemImage: "arrow.counterclockwise", role: .destructive) { model.reset() }
                    .disabled(model.edit.settings == DevelopSettings())
            } label: { Label("デコーダー", systemImage: "slider.horizontal.3") }
            Button("トリミング", systemImage: "crop") { model.cropping = true }.disabled(model.preview == nil)
            Menu {
                Button("HEIF で保存") { model.saveToPhotos(.heic) }
                Button("JPEG で保存") { model.saveToPhotos(.jpeg) }
            } label: { Label("写真アプリに保存", systemImage: "square.and.arrow.down") }
                .disabled(model.preview == nil || model.saving || model.loading)
        }
    }
}

/// 指で広げて拡大できる画像。2 回タップで拡大と全体表示を切り替える
struct ZoomableImage: UIViewRepresentable {
    let image: UIImage

    func makeUIView(context: Context) -> ZoomScrollView { ZoomScrollView() }
    func updateUIView(_ view: ZoomScrollView, context: Context) { view.show(image) }
}

final class ZoomScrollView: UIScrollView, UIScrollViewDelegate {
    private let imageView = UIImageView()
    private var laidOut = CGSize.zero

    init() {
        super.init(frame: .zero)
        delegate = self
        maximumZoomScale = 6
        showsVerticalScrollIndicator = false
        showsHorizontalScrollIndicator = false
        contentInsetAdjustmentBehavior = .never
        imageView.contentMode = .scaleAspectFit
        addSubview(imageView)
        let tap = UITapGestureRecognizer(target: self, action: #selector(doubleTapped))
        tap.numberOfTapsRequired = 2
        addGestureRecognizer(tap)
    }

    required init?(coder: NSCoder) { fatalError() }

    func show(_ image: UIImage) {
        let sameShape = imageView.image?.size == image.size
        imageView.image = image
        // 調整中は拡大した位置を保つ。形が変わったとき(トリミングなど)だけ全体に戻す
        if !sameShape {
            laidOut = .zero
            setNeedsLayout()
        }
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        guard let size = imageView.image?.size, bounds.width > 0, bounds.height > 0 else { return }
        if laidOut != bounds.size {
            laidOut = bounds.size
            zoomScale = 1
            let k = min(bounds.width / size.width, bounds.height / size.height)
            imageView.frame = CGRect(x: 0, y: 0, width: size.width * k, height: size.height * k)
            contentSize = imageView.frame.size
        }
        center()
    }

    private func center() {
        let x = max((bounds.width - contentSize.width) / 2, 0), y = max((bounds.height - contentSize.height) / 2, 0)
        contentInset = UIEdgeInsets(top: y, left: x, bottom: y, right: x)
    }

    func viewForZooming(in scrollView: UIScrollView) -> UIView? { imageView }
    func scrollViewDidZoom(_ scrollView: UIScrollView) { center() }

    @objc private func doubleTapped(_ tap: UITapGestureRecognizer) {
        if zoomScale > 1 {
            setZoomScale(1, animated: true)
        } else {
            let p = tap.location(in: imageView)
            let size = CGSize(width: bounds.width / 3, height: bounds.height / 3)
            zoom(to: CGRect(x: p.x - size.width / 2, y: p.y - size.height / 2, width: size.width, height: size.height), animated: true)
        }
    }
}
