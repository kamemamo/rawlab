import DecoderKit
import LibraryKit
import SwiftUI

struct ContentView: View {
    @Bindable var model: AppModel
    @State private var showInspector = true
    @State private var folderToRemove: LibraryFolder?
    @State private var photoListWidth: CGFloat = 130
    @State private var scrollerStyle = NSScroller.preferredScrollerStyle

    var body: some View {
        NavigationSplitView {
            sidebar
        } content: {
            photoList
        } detail: {
            VStack(spacing: 0) {
                PreviewArea(model: model)
                AdjustPanel(model: model)
            }
                .inspector(isPresented: $showInspector) {
                    InspectorView(model: model)
                        .inspectorColumnWidth(min: 280, ideal: 320, max: 420)
                }
        }
        .navigationTitle(model.selectedPhoto?.fileName ?? "RawLab")
        .navigationSubtitle(model.selectedPhoto?.metadata?.summary ?? "")
        .toolbar {
            ToolbarItemGroup {
                Button { model.export() } label: { Label("書き出し", systemImage: "square.and.arrow.up") }
                    .disabled(model.selectedPhoto?.isMissing ?? true)
                Button { showInspector.toggle() } label: { Label("調整", systemImage: "slider.horizontal.3") }
            }
        }
        .confirmationDialog(
            "「\(folderToRemove?.name ?? "")」をライブラリから外しますか?",
            isPresented: Binding(get: { folderToRemove != nil }, set: { if !$0 { folderToRemove = nil } }),
            presenting: folderToRemove
        ) { folder in
            Button("ライブラリから外す", role: .destructive) { model.removeFolder(folder) }
        } message: { _ in
            Text("RAW ファイルと書き出したファイルはそのまま残りますが、このフォルダの写真の現像データと書き出し履歴は削除されます。")
        }
    }

    private var sidebar: some View {
        List(selection: $model.sidebarSelection) {
            Label("すべての写真", systemImage: "photo.on.rectangle").tag(SidebarItem.all)
            Section("フォルダ") {
                ForEach(model.folders) { folder in
                    HStack {
                        Label(folder.name, systemImage: folder.isAvailable ? "folder" : "externaldrive.badge.xmark")
                            .help(folder.path)
                        Spacer()
                        Text("\(model.folderCounts[folder.id] ?? 0)").foregroundStyle(.secondary).monospacedDigit()
                    }
                    .tag(SidebarItem.folder(folder.id))
                    .contextMenu {
                        Button("Finder で表示") { model.revealInFinder(folder.url) }
                        Button("ライブラリから外す…") { folderToRemove = folder }
                    }
                }
            }
        }
        .navigationSplitViewColumnWidth(min: 120, ideal: 150, max: 240)
        .safeAreaInset(edge: .bottom) {
            HStack {
                Button { model.addFolder() } label: { Label("フォルダを追加", systemImage: "plus") }
                Spacer()
                Button { model.rescanAll() } label: { Image(systemName: "arrow.clockwise") }
                    .help("すべてのフォルダを再スキャン")
                    .disabled(model.isScanning)
            }
            .buttonStyle(.borderless)
            .padding(10)
        }
    }

    /// 一覧のサムネイルの幅。行の実際の幅ではなく、列の幅から決める。
    /// 行の幅に合わせると、スクロールバーを「常に表示」にしていて写真がちょうど収まるかどうかの境目のとき、
    /// バーが出る → 狭く低くなって収まる → バーが消える → 広く高くなってはみ出す、を繰り返して落ちる。
    private var thumbnailWidth: CGFloat {
        let rowInsets: CGFloat = 32 // List の行の左右の余白(実測)
        // 場所を取るバー(「常に表示」など)のときは、出ていなくてもその分を空けておく
        let scroller = scrollerStyle == .legacy ? NSScroller.scrollerWidth(for: .regular, scrollerStyle: .legacy) : 0
        return max(photoListWidth - rowInsets - scroller, 40)
    }

    private var photoList: some View {
        List(model.photos, selection: $model.selectedPhotoID) { photo in
            PhotoRow(photo: photo, image: model.thumbnails[photo.id], state: model.exportStates[photo.id],
                     width: thumbnailWidth)
                .task(id: photo.id) { await model.loadThumbnail(for: photo) }
        }
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { photoListWidth = $0 }
        .onReceive(NotificationCenter.default.publisher(for: NSScroller.preferredScrollerStyleDidChangeNotification)) { _ in
            scrollerStyle = NSScroller.preferredScrollerStyle
        }
        .navigationSplitViewColumnWidth(min: 100, ideal: 130, max: 260)
        .overlay {
            if model.photos.isEmpty {
                if model.isScanning {
                    ProgressView("スキャン中…")
                } else {
                    ContentUnavailableView {
                        Label("写真がありません", systemImage: "camera.aperture")
                    } description: {
                        Text("RAW の入ったフォルダをライブラリに追加してください")
                    } actions: {
                        Button("フォルダを追加…") { model.addFolder() }
                    }
                }
            }
        }
    }
}

struct PhotoRow: View {
    let photo: Photo
    let image: CGImage?
    let state: ExportState?
    let width: CGFloat

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            ZStack(alignment: .topTrailing) {
                Group {
                    if let image {
                        Image(decorative: image, scale: 1).resizable().scaledToFit()
                    } else {
                        Rectangle().fill(.quaternary).aspectRatio(1.5, contentMode: .fit)
                            .overlay {
                                if photo.isMissing {
                                    Image(systemName: "exclamationmark.triangle").foregroundStyle(.orange)
                                }
                            }
                    }
                }
                .clipShape(RoundedRectangle(cornerRadius: 4))
                .opacity(photo.isMissing ? 0.5 : 1)

                HStack(spacing: 3) {
                    if photo.versionCount > 1 {
                        Badge(text: "\(photo.versionCount)", systemImage: "square.stack")
                    }
                    switch state {
                    case .needsReexport: Badge(systemImage: "arrow.triangle.2.circlepath", tint: .orange)
                    case .upToDate: Badge(systemImage: "checkmark", tint: .green)
                    default: EmptyView()
                    }
                }
                .padding(4)
            }
            .frame(width: width)
            HStack(spacing: 4) {
                if photo.isMissing {
                    Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(.orange)
                }
                Text(photo.fileName).font(.caption).lineLimit(1)
            }
        }
        .padding(.vertical, 4)
        .help(photo.isMissing ? "見つかりません: \(photo.path)" : photo.path)
    }
}

private struct Badge: View {
    var text: String? = nil
    let systemImage: String
    var tint: Color = .black

    var body: some View {
        HStack(spacing: 2) {
            Image(systemName: systemImage)
            if let text { Text(text) }
        }
        .font(.caption2.bold())
        .foregroundStyle(.white)
        .padding(.horizontal, 4)
        .padding(.vertical, 2)
        .background(tint.opacity(0.75), in: Capsule())
    }
}
