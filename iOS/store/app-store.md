# App Store に載せる内容（iPhone 版 1.3.1、ビルド 5）

App Store Connect の入力欄に、そのまま写せるようにまとめています。（ ）の中は文字数の上限です。

## アプリの情報

| 欄 | 内容 |
|---|---|
| 名前（30） | RawLab |
| 名前が使われていたとき | RawLab - RAW現像 |
| サブタイトル（30） | 円弧ダイヤルで仕上げるRAW現像 |
| バンドル ID | io.github.kamemamo.rawlab.iphone |
| SKU | rawlab-iphone |
| 主なカテゴリ | 写真/ビデオ |
| 値段 | 無料 |
| 主な言語 | 日本語 |
| 著作権 | 2026 mamoru matsuzawa |

## URL

| 欄 | 内容 |
|---|---|
| プライバシーポリシーの URL | https://github.com/kamemamo/rawlab/blob/main/PRIVACY.md |
| サポートの URL | https://github.com/kamemamo/rawlab/issues |
| マーケティングの URL（なくてよい） | https://github.com/kamemamo/rawlab |

プライバシーポリシーは `main` に入ってから開けるようになります。提出の前に、開けることを確かめます。

## プロモーション用テキスト（170）

撮った RAW を、iPhone だけで仕上げる。左右の円弧のダイヤルを親指で回して、明るさと色を整えます。白やグレーの物をタップすれば、ホワイトバランスも合わせられます。

## このバージョンの最新情報（4000）

・カーブの点を、左のダイヤルで横にも動かせるようにしました。点を選んで左上の「元の明るさ」を押すと「点の位置」に変わり、ダイヤルで細かく合わせられます

## 説明（4000）

RawLab は、DNG 形式の RAW の写真を iPhone だけで現像するアプリです。

DNG を開き、画面の左右の下にある円弧のダイヤルを親指で回して仕上げます。元の RAW は変更しません。

■ 調整
・明るさ：露出、コントラスト
・色：色温度、色かぶり
・階調：ハイライト、シャドウ
・彩度：彩度、自然な彩度
・カーブ：直したい明るさを選んで上げ下げするトーンカーブ。グラフを見ながら、ダイヤルでも指でも動かせます
・項目名の所を押すと、その項目だけ元に戻ります
・「押して比較」を押している間、調整する前を表示
・ヒストグラムを見ながら調整できます。表示と非表示を切り替えられます

■ グレーに合わせる
・白やグレーの物をタップすると、写った色と、同じ明るさのグレーが並びます
・2 つの境目が見えなくなるまでダイヤルを回すか、「合わせる」で色温度と色かぶりをまとめて決められます

■ 2 つのデコーダー
・RAW を読み取る部分を、RawLab 自前のものと Apple のものから選べます。同じ写真でも、色や細部の出方の違いを見比べられます
・自前のデコーダーで読めない写真は、Apple のデコーダーで開きます

■ トリミングと保存
・自由な範囲か、1:1、4:3、3:2、16:9 で切り抜き
・HEIF か JPEG で、写真アプリに保存
・編集内容は自動で保存。あとから続きができます

■ 開き方
・写真アプリ、「ファイル」、ほかのアプリの「共有」から

縦向きと横向きのどちらでも使えます。広告もアカウントの登録もありません。写真を外部に送ることもありません。

開けるのは DNG の写真だけです。JPEG や HEIF、NEF や CR3 などほかの形式の RAW は開けません。

## キーワード（100、カンマ区切り）

RAW,現像,DNG,ProRAW,トーンカーブ,ヒストグラム,写真,編集,露出,ホワイトバランス,色温度,トリミング,一眼,レタッチ

## 画面写真と動画

| 種類 | 大きさ | ファイル |
|---|---|---|
| 画面写真 6.9 インチ | 1320×2868、横は 2868×1320 | `screenshot-6.9-*.png` |
| 画面写真 6.3 インチ | 1206×2622、横は 2622×1206 | `screenshot-6.3-*.png` |
| App プレビュー（動画） | 886×1920、15〜30 秒 | `preview-6.9.mp4` |

写っている写真は、raw.pixls.us の Nikon D5 のサンプル（CC0、LV5_4402.NEF）です。1.1 からは NEF を取り込めないので、撮り直すときや見本として渡すときは、同じ写真を DNG に直したものを使います。

## App のプライバシー

「データを収集しない」を選ぶ。

## 年齢制限

すべての質問に「なし」で、4+ になる見込み。

## 輸出コンプライアンス

暗号化を使っていない（`ITSAppUsesNonExemptEncryption = NO` を入れてある）。

## 審査へのメモ（App Review への情報、4000）

「不便なカメラ」の 1.0 は、ガイドライン 2.1（情報の不足）で一度却下された。そのとき求められた 7 項目の答えを、はじめから入れておく。1.0 では録画（`review-recording.mp4`、撮り方は `recording-guide.md`）を添付した。1.1 から 1.3 は新しい録画なしで出して通った。1.3.1 も録画なしで出し、求められたら撮り直す。添付できるのは 1 つだけなので、見本の RAW はリンクで渡す。録画は手元の `iOS/store` にだけ置き、リポジトリには入れない。

```
This is information about RawLab, version 1.3.1 (build 5).

1. SCREEN RECORDING
A screen recording on a physical iPhone was provided with version 1.0. The screens and steps are the same, except for the histogram added in version 1.1 (top left of the photo; the button at the top right turns it on or off) and the tone curve added in version 1.2 (see section 3). We can send a new recording if you need one. The app has no accounts, no user-generated content sharing, and no paid content.

2. PURPOSE AND AUDIENCE
RawLab develops DNG RAW photos on iPhone. It is for people who shoot RAW with an iPhone camera app or a dedicated camera and want to finish a photo without a computer.

3. HOW TO USE
The user interface is in Japanese. No login or setup is needed. The app opens DNG photos only (not JPEG, HEIF or other RAW formats). Sample DNG file (42 MB, converted from a public domain photo):
https://github.com/kamemamo/rawlab/releases/download/sample-dng/RawLab-sample.dng
Please open this link in Safari on the iPhone and download it, so that it is saved in the Files app. A ProRAW photo taken with an iPhone Pro also works.
- Tap + at the top right, then 「ファイル」から選ぶ (choose from Files) or 写真アプリから選ぶ (choose from Photos), and select the RAW photo. The editor opens.
- Choose 明るさ (Light), 色 (Color), 階調 (Tone) or 彩度 (Saturation), then drag the two arc-shaped dials at the bottom left and right corners. Light: contrast / exposure. Color: tint / temperature. Tone: shadows / highlights. Saturation: vibrance / saturation.
- Choose カーブ (Curve). A small graph appears on the photo. The left dial picks the original brightness to edit, and the right dial raises or lowers it. You can also drag on the graph. よく使う形 offers preset shapes, and 点を消す removes the selected point. The < and > buttons on both sides of 点を消す select the previous or next point on the curve. New in version 1.3.1: when a point between the two ends is selected, tap 元の明るさ above the left dial. It changes to 点の位置 (light blue), and the left dial then moves that point left or right. Tap it again to go back.
- Tap a value label to reset that value.
- With 色 (Color) selected, tap a white or gray object in the photo. The panel compares its color with a neutral gray. 合わせる (Match) sets temperature and tint. The panel can be dragged to the left or right side.
- Press and hold 押して比較 to see the photo before adjustments.
- The capsule at the top right switches the RAW decoder: 自前 (our own decoder) or Apple (Core Image). The capsule at the top left switches the output format: HEIF or JPEG.
- The button at the bottom right opens cropping. 完了 = Done, キャンセル = Cancel.
- The large round button saves the result to the Photos library, after the user allows adding photos. The original RAW file is never modified.
- The button at the bottom left returns to the list. Touch and hold a photo in the list to delete it from the app.

4. EXTERNAL SERVICES
None. The app has no network communication, no third-party SDKs, no analytics, no ads, no authentication, no payment processor and no AI service. The privacy policy and support links open in the browser. No data is collected.

5. REGIONAL DIFFERENCES
None. The app works the same way in all regions.

6. REGULATED INDUSTRY / THIRD-PARTY MATERIAL
Not applicable. The sample photo is in the public domain (CC0, from raw.pixls.us).

7. IN-APP PURCHASE
None. The app is free and there is nothing to buy.
```
