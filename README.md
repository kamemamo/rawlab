# RawLab

日本語 | [English](README.en.md)

自分用の RAW 現像アプリ(macOS)。デコーダーを切り替えて比較できる。ちょっとした現像を手元で済ませる [iPhone 版](#iphone-版)と [Android 版](#android-版)もある。

![RawLab の画面。下の段階サムネイルから選んで調整する](docs/readme/screenshot.jpg)

## ダウンロード

Mac 版の公証済みアプリは [Releases](https://github.com/kamemamo/rawlab/releases) にある(`RawLab-<版>.zip`)。展開して `RawLab.app` を「アプリケーション」へドラッグする。
Apple シリコンの Mac、macOS 27 以降。

## iPhone 版

![iPhone 版の画面。左右の下にある円弧のダイヤルで仕上げる](docs/readme/iphone.jpg)

RAW の写真を iPhone だけで仕上げるアプリ。iOS 18 以降、無料。App Store の審査中で、公開されたらここにリンクを載せる。

- **開き方**: 写真アプリ、「ファイル」、ほかのアプリの「共有」から。開けるのは RAW だけ(JPEG や HEIF は開けない)
- **調整**: 左右の下にある円弧のダイヤルを親指で回す。明るさ(露出・コントラスト)、色(色温度・色かぶり)、階調(ハイライト・シャドウ)、彩度(彩度・自然な彩度)
- **グレーに合わせる**: 白やグレーの物をタップすると、写った色とグレーが並ぶ。「合わせる」で色温度と色かぶりをまとめて決める
- **デコーダー**: 自前(RawLab ネイティブ)と Apple(Core Image)の 2 つ。自前で読めない写真は Apple で開く。LibRaw と rawler は入っていない
- **トリミングと保存**: 自由な範囲か 1:1・4:3・3:2・16:9 で切り抜き、HEIF か JPEG で写真アプリに保存する
- **元の RAW は変更しない**。編集内容は自動で保存し、あとから続きができる
- 写真を外部に送らず、データも集めない([プライバシーポリシー](PRIVACY.md))

Mac 版のライブラリや現像データとは連携していない。

ソースから作る場合は `iOS/RawLab.xcodeproj` を Xcode で開く。LibRaw と Rust はいらない。実機に入れるときは、署名のチームとバンドル ID を自分のものに変える。

## Android 版

DNG の写真を Android のスマートフォンで仕上げるアプリ。iPhone 版と同じ操作で使える。Android 10 以降。開発中で、まだ配布していない。使うにはソースから作る。

- **開き方**: 「写真」の選択画面、「ファイル」、ほかのアプリの「共有」から。**開けるのは DNG だけ**(NEF などは、DNG に変換すれば開ける)。JPEG XL で圧縮された DNG(iPhone の ProRAW など)は開けない
- **調整**: iPhone 版と同じ円弧のダイヤルで、露出・コントラスト・色温度・色かぶり・ハイライト・シャドウ・彩度・自然な彩度を変える。「グレーに合わせる」もある
- **デコーダー**: 自前(RawLab ネイティブ)だけ。Swift から Kotlin に移植したもので、LibRaw と rawler は入っていない
- **トリミングと保存**: 自由な範囲か 1:1・4:3・3:2・16:9 で切り抜き、JPEG(Display P3)で `Pictures/RawLab` に保存する
- **元の DNG は変更しない**。編集内容は自動で保存し、あとから続きができる
- 写真を外部に送らず、データも集めない。アプリはインターネットに接続する権限を持っていない

作り方(JDK 17 以降と Android SDK がいる。Android Studio で `Android/` を開いてもよい):

```sh
cd Android
./gradlew assembleRelease   # → app/build/outputs/apk/release/app-release.apk
```

iPhone 版との細かい違いと、Mac 版と結果を比べる方法は [Android/README.md](Android/README.md) にある。

## 必要なもの(Mac 版をソースから作る場合)
- Xcode / Swift 6
- `brew install libraw`
- Rust(rawler 用)。初回は `cd rawler-ffi && cargo build --release`

## 対応している RAW(Mac 版)

| メーカー | 拡張子 | 確認済みの機種(raw.pixls.us のサンプル) |
|---|---|---|
| Nikon | NEF / NRW | D5 |
| Canon | CR3 / CR2 / CRW | EOS R5(CRAW)、EOS 5D Mark IV |
| Sony | ARW / SRF / SR2 | α7 III(非圧縮 14bit) |
| OM System / Olympus | ORF | E-M1 Mark II |
| Fujifilm | RAF | X-T3(X-Trans) |
| Panasonic / Leica | RW2 / RAW / RWL | LUMIX S5 |
| Pentax / Ricoh | PEF / PTX | K-1 |
| Samsung | SRW | NX1(Core Image は非対応、LibRaw / rawler で開く) |
| Leica ほか | DNG | M10 |
| Hasselblad / Phase One / Sigma / Minolta / Kodak など | 3FR / FFF / IIQ / MOS / MEF / X3F / MRW / DCR / KDC / ERF | 未確認(デコーダーは対応) |

開けないデコーダーがあっても、自動で次のデコーダーに切り替えて開く。

## ライブラリ

- **RAW**: 登録したフォルダ(サブフォルダ含む)を読むだけ。移動・変更・書き込みは一切しない
- **現像データ**: `~/Pictures/RawLab Library/catalog.sqlite` にまとめて保存。1 枚の RAW に複数の現像バージョンを持てる
- **書き出し**: `~/Pictures/RawLab Export/<年>/<撮影日>/<撮影日時>_<RAW名>[_<バージョン名>].jpg`(書き出し先は変更可)。履歴を残し、書き出し後に編集すると「要再書き出し」になる
- RAW を移動・改名しても、移動先フォルダを登録して再スキャンすれば指紋(サイズ + 先頭 1MB の SHA-256)で照合して現像データを引き継ぐ
- 旧方式のサイドカー(`<RAW>.rawlab.json`)は初回登録時に取り込む(ファイルは消さない)
- 環境変数 `RAWLAB_LIBRARY` でライブラリの場所を変えられる(テスト用)

## 使い方

```sh
# アプリ(.app を作って起動)。--args でフォルダを渡すとライブラリに登録
./scripts/make-app.sh && open build/RawLab.app

# 開発中はこちらでも可
swift run RawLabApp samples

# CLI
swift run rawlab decoders
swift run rawlab info samples/D5_sample.NEF
swift run rawlab develop samples/*.NEF --decoder libraw --ev 0.3 --out out
swift run rawlab compare samples/D5_sample.NEF --crop 800 --nr 0.5

# ライブラリ
swift run rawlab library add /Volumes/Photo/2026
swift run rawlab library photos
swift run rawlab library export /Volumes/Photo/2026/DSC_0001.NEF
```

## 知り合いに配る(Developer ID 署名 + 公証)

```sh
# 最初の 1 回だけ: 公証用のログイン情報をキーチェーンに保存(パスワードは App 用パスワード)
xcrun notarytool store-credentials rawlab-notary --apple-id <Apple ID> --team-id <チーム ID>

# 配布用 zip を作る → build/dist/RawLab-<版>.zip
VERSION=0.1.0 ./scripts/make-dist.sh
```

- Homebrew のライブラリ(LibRaw・libomp・jpeg-turbo・lcms2)をアプリに同梱し、参照先を書き換える
- ライセンス表記を `Contents/Resources/Licenses/` に入れる(一覧は `./scripts/make-notices.sh` で作り直す)
- Hardened Runtime で署名 → 公証 → staple → 説明書(`docs/はじめにお読みください.txt`)と一緒に zip
- 動作条件: Apple シリコン、macOS 27 以降(Homebrew の LibRaw に合わせているため)
- マニュアルの図と PDF はリポジトリに入れていない。`docs/manual/manual.html` から PDF を作れるのは、手元に `docs/manual/img/` がある場合だけ

## 構成
| 場所 | 役割 |
|---|---|
| `Sources/DecoderKit/RawDecoder.swift` | デコーダー共通の契約(リニア・デモザイク済み CIImage を返す) |
| `Sources/DecoderKit/CoreImageDecoder.swift` | macOS 標準 CIRAWFilter |
| `Sources/DecoderKit/LibRawDecoder.swift` | LibRaw C API |
| `Sources/DecoderKit/RawlerDecoder.swift` + `rawler-ffi/` | Rust の rawler(C ABI 経由、PPG デモザイク固定) |
| `Sources/DecoderKit/RawLabEngineDecoder.swift` | 独自エンジン。LibRaw はモザイクのデータと黒・白レベル・WB・色行列を読むだけで、黒レベル補正 → WB → デモザイク(Malvar-He-Cutler / バイリニア / 半分サイズはスーパーピクセル)→ 色変換は自前。ベイヤー配列のみ(X-Trans は未対応) |
| `Sources/DecoderKit/Native/` | RawLab ネイティブ。外部ライブラリに頼らない完全自前のデコーダー。TIFF の IFD・EXIF・ニコンとオリンパスのメーカーノート・DNG のタグの解析、NEF の圧縮(非可逆)・ロスレス圧縮の展開と非圧縮の読み込み、ORF の展開、DNG のロスレス JPEG の展開と非圧縮(詰めた 10〜14bit を含む)の読み込み、黒・白レベル・WB 係数の取得、色行列の計算まで自前で、その先は RawLab エンジンと共通(`BayerMosaic.swift`)。対応はニコン D5・D800 の NEF とオリンパス E-M1 Mark III の ORF(色行列をコードに持つ)、DNG(ベイヤー配列と、デモザイク済みの iPhone ProRAW。色行列はファイルの中のもの)。ProRAW の JPEG XL の展開だけは macOS の ImageIO に任せる(`LinearRGB.swift`)。対応していないファイルは開く前に理由を表示。展開のしくみとファイルの構造は [docs/decoder/nef-decode.html](docs/decoder/nef-decode.html) にまとめた |
| `Sources/DecoderKit/ColorAdjust.swift` | 色ごとの調整(8 系統 × 色相・彩度・明度)。OKLCH で計算し、32³ の 3 次元対応表にして 1 回で適用。色の薄い所は守る |
| `Sources/DecoderKit/HighlightReconstruction.swift` | 白飛びの復元。飽和していない色と、プッシュ・プルで広げた周りの色合いから飽和した色を推定し、白より明るい階調も残す。ハイライト圧縮(`DevelopSettings.highlightRolloff`)と組み合わせて使う |
| `Sources/DecoderKit/LookMatch.swift` + `LookStore.swift` | 見本の写真への色合わせ(Oklab の明るさの分布 + 明るさの帯ごとの色の変換 → 33³ の対応表)。同じ作者の ZR Grade(red-zr)から移植 |
| `Sources/DecoderKit/DecoderRegistry.swift` | デコーダー一覧とフォールバック |
| `Sources/DecoderKit/DevelopPipeline.swift` | 共通の現像処理・書き出し・サムネイル |
| `Sources/DecoderKit/Sidecar.swift` | 旧方式のサイドカー(取り込み専用) |
| `Sources/LibraryKit/` | カタログ(SQLite)、フォルダスキャン、指紋照合、バージョン、書き出し履歴 |
| `Sources/rawlab-cli` | CLI |
| `Sources/RawLabApp` | SwiftUI アプリ(Mac 版) |
| `iOS/` | iPhone 版。`DecoderKit` だけを Mac 版と共有する。`iOS/store/` は App Store に載せる文章と画像 |
| `Android/` | Android 版(Kotlin / Jetpack Compose)。デコーダーと調整を移植した別のプロジェクトで、`DecoderKit` は使わない |

デコーダーを足すときは `RawDecoder` を実装して `DecoderRegistry.all` に追加する。

## ライセンス

RawLab のコードは [MIT ライセンス](LICENSE)です。
同梱・リンクしているライブラリ(LibRaw・rawler は LGPL-2.1 など)のライセンスは [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) を参照。
