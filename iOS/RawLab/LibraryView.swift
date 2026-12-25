import CoreTransferable
import DecoderKit
import PhotosUI
import SwiftUI
import UniformTypeIdentifiers

private extension UTType {
    static let dng = UTType(importedAs: "com.adobe.raw-image")
}

/// 写真アプリから受け取る DNG。渡されたファイルはすぐ消えるので、一時フォルダに写しておく
private struct PickedRaw: Transferable {
    let url: URL

    static var transferRepresentation: some TransferRepresentation {
        FileRepresentation(importedContentType: .dng) { received in
            let folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            let url = folder.appendingPathComponent(received.file.lastPathComponent)
            try FileManager.default.copyItem(at: received.file, to: url)
            return PickedRaw(url: url)
        }
    }
}

/// 取り込んだ RAW の一覧
struct LibraryView: View {
    @Environment(PhotoLibrary.self) private var library
    @State private var path: [RawItem] = []
    @State private var picked: [PhotosPickerItem] = []
    @State private var showsPicker = false
    @State private var showsFiles = false
    @State private var importing = false
    @State private var errorText: String?
    @State private var deleting: RawItem?

    private let columns = [GridItem(.adaptive(minimum: 110), spacing: 3)]

    var body: some View {
        NavigationStack(path: $path) {
            Group {
                if library.items.isEmpty { emptyView } else { grid }
            }
            .navigationTitle("RawLab")
            .toolbar {
                ToolbarItem(placement: .topBarLeading) { aboutMenu }
                ToolbarItem(placement: .primaryAction) {
                    Menu { importButtons } label: { Label("写真を開く", systemImage: "plus") }
                        .disabled(importing)
                }
            }
            .overlay { if importing { ProgressView("読み込み中").padding(20).background(.regularMaterial, in: .rect(cornerRadius: 12)) } }
            .navigationDestination(for: RawItem.self) { EditorView(item: $0) }
        }
        .photosPicker(isPresented: $showsPicker, selection: $picked, matching: .images,
                      preferredItemEncoding: .current)
        .onChange(of: picked) { _, items in
            guard !items.isEmpty else { return }
            picked = []
            importPhotos(items)
        }
        .fileImporter(isPresented: $showsFiles, allowedContentTypes: [.dng], allowsMultipleSelection: true) { result in
            switch result {
            case .success(let urls): importFiles(urls)
            case .failure(let error): errorText = error.localizedDescription
            }
        }
        // ほかのアプリの「共有」から渡された DNG
        .onOpenURL { importFiles([$0], removeSource: true) }
        .alert("開けませんでした", isPresented: .init(get: { errorText != nil }, set: { if !$0 { errorText = nil } })) {
            Button("OK") {}
        } message: { Text(errorText ?? "") }
        .confirmationDialog("RawLab から削除しますか?", isPresented: .init(get: { deleting != nil }, set: { if !$0 { deleting = nil } }),
                            titleVisibility: .visible, presenting: deleting) { item in
            Button("削除", role: .destructive) { library.delete(item) }
        } message: { _ in
            Text("RawLab に取り込んだ写しと編集内容が消えます。写真アプリや「ファイル」にある元の写真は残ります。")
        }
    }

    private var aboutMenu: some View {
        Menu {
            Section("RawLab \(Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "")") {
                Link(destination: URL(string: "https://github.com/kamemamo/rawlab/blob/main/PRIVACY.md")!) {
                    Label("プライバシーポリシー", systemImage: "hand.raised")
                }
                Link(destination: URL(string: "https://github.com/kamemamo/rawlab/issues")!) {
                    Label("問い合わせ", systemImage: "questionmark.bubble")
                }
            }
        } label: { Label("RawLab について", systemImage: "info.circle") }
    }

    @ViewBuilder private var importButtons: some View {
        Button("写真アプリから選ぶ", systemImage: "photo.on.rectangle") { showsPicker = true }
        Button("「ファイル」から選ぶ", systemImage: "folder") { showsFiles = true }
    }

    private var emptyView: some View {
        ContentUnavailableView {
            Label("DNG の写真がありません", systemImage: "camera.aperture")
        } description: {
            Text("DNG(RAW)の写真を開いて現像できます。\n元の DNG は変更しません。")
        } actions: {
            importButtons.buttonStyle(.bordered)
        }
    }

    private var grid: some View {
        ScrollView {
            LazyVGrid(columns: columns, spacing: 3) {
                ForEach(library.items) { item in
                    NavigationLink(value: item) { Thumbnail(item: item) }
                        .buttonStyle(.plain)
                        .contextMenu {
                            Button("削除", systemImage: "trash", role: .destructive) { deleting = item }
                        }
                }
            }
        }
    }

    private func importPhotos(_ items: [PhotosPickerItem]) {
        run(items) { item in
            // DNG でない写真は、変換したものを渡されないよう先に断る
            guard item.supportedContentTypes.contains(where: { $0.conforms(to: .dng) }),
                  let raw = try await item.loadTransferable(type: PickedRaw.self)
            else { throw ImportError.notDNG }
            defer { try? FileManager.default.removeItem(at: raw.url.deletingLastPathComponent()) }
            return try await library.add(raw.url)
        }
    }

    private func importFiles(_ urls: [URL], removeSource: Bool = false) {
        run(urls) { url in
            let added = try await library.add(url)
            // 共有で渡されたものは、アプリの受け取り用フォルダにある写しなので消してよい
            if removeSource, url.path.contains("/Documents/Inbox/") { try? FileManager.default.removeItem(at: url) }
            return added
        }
    }

    /// 1 枚ずつ取り込む。開けないものがあっても残りは続け、最後にまとめて知らせる
    private func run<T>(_ sources: [T], _ load: @escaping @MainActor (T) async throws -> RawItem) {
        importing = true
        Task {
            var failures: [String] = []
            var last: RawItem?
            for source in sources {
                do { last = try await load(source) } catch { failures.append(error.localizedDescription) }
            }
            importing = false
            if sources.count == 1, let last { path = [last] }
            if let first = failures.first {
                errorText = sources.count == 1 ? first : "\(sources.count) 枚のうち \(failures.count) 枚を開けませんでした。\n\(first)"
            }
        }
    }
}

private struct Thumbnail: View {
    let item: RawItem
    @State private var image: UIImage?

    var body: some View {
        Color(white: 0.12)
            .aspectRatio(1, contentMode: .fit)
            .overlay {
                if let image { Image(uiImage: image).resizable().scaledToFill() }
            }
            .clipped()
            .contentShape(.rect)
            .accessibilityLabel(item.name)
            // 編集から戻ったときにも読み直す
            .onAppear { image = UIImage(contentsOfFile: item.thumbnailFile.path) }
    }
}
