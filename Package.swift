// swift-tools-version: 6.0
import Foundation
import PackageDescription

/// rawler-ffi の静的ライブラリ(先に `cargo build --release` が必要)
let rawlerLib = URL(fileURLWithPath: #filePath).deletingLastPathComponent()
    .appendingPathComponent("rawler-ffi/target/release").path

let package = Package(
    name: "RawLab",
    platforms: [
        .macOS("27.0"),  // Homebrew の LibRaw がこの macOS 向けにビルドされているので合わせる
        .iOS("18.0"),    // iPhone 版(iOS/RawLab.xcodeproj)は DecoderKit だけを使う
    ],
    products: [
        .library(name: "DecoderKit", targets: ["DecoderKit"]),
        .library(name: "LibraryKit", targets: ["LibraryKit"]),
        .executable(name: "rawlab", targets: ["rawlab"]),
        .executable(name: "RawLabApp", targets: ["RawLabApp"]),
    ],
    targets: [
        // Homebrew の LibRaw (brew install libraw) をそのまま使う。自分用なので動的リンクで OK。
        .systemLibrary(name: "CLibRaw", path: "Sources/CLibRaw"),
        // Rust の rawler を C ABI 経由で使う
        .systemLibrary(name: "CRawler", path: "Sources/CRawler"),
        .target(
            name: "DecoderKit",
            // LibRaw と rawler は Mac だけ。iPhone 版は自前のデコーダーと Core Image で読む
            dependencies: [
                .target(name: "CLibRaw", condition: .when(platforms: [.macOS])),
                .target(name: "CRawler", condition: .when(platforms: [.macOS])),
            ],
            linkerSettings: [
                .unsafeFlags(["-L/opt/homebrew/opt/libraw/lib", "-L\(rawlerLib)"], .when(platforms: [.macOS])),
            ]
        ),
        // RAW の場所・現像バージョン・書き出し履歴を SQLite で管理する
        .target(
            name: "LibraryKit",
            dependencies: ["DecoderKit"],
            linkerSettings: [.linkedLibrary("sqlite3")]
        ),
        .executableTarget(name: "rawlab", dependencies: ["DecoderKit", "LibraryKit"], path: "Sources/rawlab-cli"),
        .executableTarget(name: "RawLabApp", dependencies: ["DecoderKit", "LibraryKit"]),
    ],
    swiftLanguageModes: [.v5]
)
