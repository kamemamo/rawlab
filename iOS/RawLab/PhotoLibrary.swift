import DecoderKit
import Foundation
import Observation
import UIKit

/// 1 枚ぶんの編集内容。RAW とは別のファイル(edit.json)に保存する
struct Edit: Codable, Equatable, Sendable {
    var decoderID: String
    var settings = DevelopSettings()
}

/// 取り込んだ RAW 1 枚。フォルダの中に、RAW の写し・編集内容・一覧用の小さな画像を置く
struct RawItem: Identifiable, Hashable, Sendable {
    let folder: URL
    let raw: URL
    let added: Date

    var id: String { folder.lastPathComponent }
    var name: String { raw.deletingPathExtension().lastPathComponent }
    var editFile: URL { folder.appendingPathComponent("edit.json") }
    var thumbnailFile: URL { folder.appendingPathComponent("thumbnail.jpg") }

    func loadEdit() -> Edit? {
        (try? Data(contentsOf: editFile)).flatMap { try? JSONDecoder().decode(Edit.self, from: $0) }
    }

    func save(_ edit: Edit) throws {
        try JSONEncoder().encode(edit).write(to: editFile, options: .atomic)
    }
}

enum ImportError: LocalizedError {
    case notRaw

    var errorDescription: String? {
        "RAW の写真ではありません。DNG か、ニコンの NEF などを選んでください。"
    }
}

/// アプリの中に取り込んだ RAW の一覧。元のファイルは写すだけで、変更しない
@MainActor @Observable
final class PhotoLibrary {
    private(set) var items: [RawItem] = []

    nonisolated static let root = URL.applicationSupportDirectory.appendingPathComponent("Photos", isDirectory: true)

    init() { reload() }

    func reload() {
        let fm = FileManager.default
        let folders = (try? fm.contentsOfDirectory(at: Self.root, includingPropertiesForKeys: [.creationDateKey])) ?? []
        items = folders.compactMap { folder in
            guard let raw = RawFiles.list(in: folder).first else { return nil }
            let date = (try? folder.resourceValues(forKeys: [.creationDateKey]))?.creationDate ?? .distantPast
            return RawItem(folder: folder, raw: raw, added: date)
        }
        .sorted { $0.added > $1.added }
    }

    /// RAW を写して一覧に足す
    func add(_ source: URL) async throws -> RawItem {
        let item = try await Task.detached { try Self.copy(source) }.value
        items.insert(item, at: 0)
        return item
    }

    private nonisolated static func copy(_ source: URL) throws -> RawItem {
        guard RawFiles.extensions.contains(source.pathExtension.lowercased()) else { throw ImportError.notRaw }
        let scoped = source.startAccessingSecurityScopedResource()
        defer { if scoped { source.stopAccessingSecurityScopedResource() } }

        let fm = FileManager.default
        let folder = root.appendingPathComponent(UUID().uuidString, isDirectory: true)
        try fm.createDirectory(at: folder, withIntermediateDirectories: true)
        let raw = folder.appendingPathComponent(source.lastPathComponent)
        do {
            try fm.copyItem(at: source, to: raw)
        } catch {
            try? fm.removeItem(at: folder)
            throw error
        }
        let item = RawItem(folder: folder, raw: raw, added: Date())
        if let cg = RawThumbnail.make(raw, maxPixel: 600) {
            try? UIImage(cgImage: cg).jpegData(compressionQuality: 0.8)?.write(to: item.thumbnailFile)
        }
        return item
    }

    func delete(_ item: RawItem) {
        try? FileManager.default.removeItem(at: item.folder)
        items.removeAll { $0.id == item.id }
    }
}
