# RawLab Android 版(開発中)

iPhone 版と同じものを Android で動かすためのプロジェクト。デコーダーは RawLab の自前のものだけを使う
(`Sources/DecoderKit/Native` などの Swift を Kotlin に移植したもの。LibRaw・rawler は使わない)。開けるのは DNG だけ。

- `app/src/main/java/.../decoder/` … デコーダー。Android の機能に頼らないので、Mac の Java でも動く
- `app/src/main/java/.../develop/` … 露出・色温度などの調整。これも Android の機能に頼らない
- `app/src/main/java/.../ui/` … 画面。並べ方・寸法・ダイヤルは「不便なカメラ」の Android 版に合わせる
- `check/compare.sh` … Mac 版のデコーダーと、画素の値を比べる
- `check/compare-develop.sh` … iPhone 版の調整(`cases.txt` の組み合わせ)と、8bit の色で比べる
- `check/make-tables.sh` … 式が公開されていない Core Image のフィルターを測って、`adjust.bin` を作り直す

```sh
./gradlew assembleDebug
check/compare.sh 作業フォルダ DNG...
check/compare-develop.sh 作業フォルダ DNG...
```

速さを見るときは `./gradlew assembleRelease` で作る(開発用のビルドは最適化が切れていて、何倍も遅い)。

## Mac・iPhone 版との違い

- NEF・ORF は開けない。機種ごとの色の値が要り、持っていない機種の写真は開けないため、色の値がファイルに入っている DNG だけにした
- JPEG XL で圧縮された DNG(iPhone の ProRAW など)は開けない。Mac・iPhone 版は展開を OS に任せているが、Android にはその機能がない
- 画像全体を float で持つとメモリが足りなくなるので、必要な行だけをその都度計算する(値は同じ)
- 調整の色は、ほとんどの項目で 256 段階中 1 以内の差。「自然な彩度」を強く上げたときだけ、鮮やかな色で数段階ずれることがある
- 色温度は、+4500 K を超えたら +4500 K の効き方で止める(Core Image は +4500 K を超えると補正が消えて、元の色に戻ってしまう)
- 保存は JPEG(Display P3)だけ。Android には HEIF を書く簡単な方法がない。レンズ名は、標準の ExifInterface が書けないので残らない
