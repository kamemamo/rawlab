package io.github.kamemamo.rawlab.decoder

/**
 * DNG を自前で読む。Native/DNGFile.swift を移植したもの。
 * 黒・白レベル、撮影時の WB、色の行列がファイルの中に入っているので、機種ごとの表がなくても読める。
 *
 * - 対応: ベイヤー配列(2×2)の CFA と、デモザイク済みの RGB(LinearRaw)
 * - 圧縮: 非圧縮(8・16bit と、詰めた 10〜14bit)とロスレス JPEG
 * - JPEG XL(iPhone の ProRAW など)は、Mac・iPhone 版では OS に展開を任せている。Android にはないので未対応
 */
internal class DngFile(private val data: ByteArray) {
    val make: String
    val model: String
    val orientation: Int
    /** RAW 本体の大きさ(使わない縁も含む) */
    val rawWidth: Int
    val rawHeight: Int
    private val bitsPerSample: Int
    private val compression: Int
    private val photometric: Int
    private val samplesPerPixel: Int
    private val sampleFormat: Int
    /** 2×2 の色配置(ActiveArea の左上が基準)。0=R 1=G 2=B */
    val cfa: IntArray?
    /** 使う範囲 */
    val activeArea: Area
    /** 黒レベルの繰り返し(ActiveArea の左上が基準) */
    val black: Black
    private val hasBlackDeltas: Boolean
    val whiteLevel: Int
    private val linearization: IntArray?
    /** 撮影時の白(カメラの RGB での白の値。緑 = 1 に近い) */
    val asShotNeutral: List<Double>?
    /** 明るさの基準の補正(EV) */
    val baselineExposure: Double
    /** XYZ → カメラ(D65 のもの。なければもう一方) */
    val colorMatrix: DoubleArray?
    val vignette: Vignette?
    val exif: RawExif
    private val littleEndian: Boolean
    private val pieces: List<Piece>

    class Area(val top: Int, val left: Int, val bottom: Int, val right: Int)
    class Black(val rows: Int, val cols: Int, val values: List<Double>)
    /** データの塊(ストリップかタイル) */
    private class Piece(val x: Int, val y: Int, val w: Int, val h: Int, val offset: Int, val length: Int)

    init {
        val tiff = TiffReader.open(data)
        val chain = tiff.chain()
        val ifd0 = chain.firstOrNull() ?: throw RawException("IFD が読めません")
        if (ifd0[50706] == null) throw RawException("DNG ではありません(DNGVersion がない)")
        fun int(d: TiffReader.Ifd, tag: Int) = d[tag]?.let { attempt { tiff.int(it) } }
        fun reals(d: TiffReader.Ifd, tag: Int) = d[tag]?.let(tiff::reals)

        make = ifd0[271]?.let(tiff::string) ?: ""
        model = (ifd0[50708] ?: ifd0[272])?.let(tiff::string) ?: ""
        orientation = int(ifd0, 274) ?: 1
        littleEndian = tiff.littleEndian

        // 本体の IFD: NewSubfileType = 0 のもの
        val mains = tiff.withSubIfds(chain).filter { (int(it, 254) ?: 0) == 0 }
        val raw = mains.firstOrNull { int(it, 262) == 32803 } ?: mains.firstOrNull()
            ?: throw RawException("本体の画像が見つかりません")
        rawWidth = int(raw, 256) ?: 0
        rawHeight = int(raw, 257) ?: 0
        bitsPerSample = int(raw, 258) ?: 0
        compression = int(raw, 259) ?: 1
        photometric = int(raw, 262) ?: 0
        samplesPerPixel = int(raw, 277) ?: 1
        sampleFormat = int(raw, 339) ?: 1

        // CFA の色配置。CFAPattern の値は CFAPlaneColor の番号
        val planes = raw[50710]?.let(tiff::ints) ?: listOf(0, 1, 2)
        val pattern = raw[33422]?.let(tiff::ints).orEmpty()
        cfa = if (raw[33421]?.let(tiff::ints) == listOf(2, 2) && pattern.size == 4 &&
            pattern.all { it in planes.indices } && (int(raw, 50711) ?: 1) == 1
        ) IntArray(4) { planes[pattern[it]] } else null

        val area = raw[50829]?.let(tiff::ints).orEmpty()
        activeArea = if (area.size == 4) Area(area[0], area[1], area[2], area[3]) else Area(0, 0, rawHeight, rawWidth)

        val repeatDim = raw[50713]?.let(tiff::ints) ?: listOf(1, 1)
        val blackValues = reals(raw, 50714) ?: listOf(0.0)
        black = if (repeatDim.size == 2 && repeatDim[0] * repeatDim[1] * samplesPerPixel == blackValues.size) {
            Black(repeatDim[0], repeatDim[1], blackValues)
        } else {
            Black(1, 1, listOf(blackValues.firstOrNull() ?: 0.0))
        }
        hasBlackDeltas = listOf(50715, 50716).any { tag -> reals(raw, tag).orEmpty().any { it != 0.0 } }
        whiteLevel = int(raw, 50717) ?: ((1 shl bitsPerSample.coerceIn(1, 16)) - 1)
        linearization = raw[50712]?.let { e -> all(tiff, e).map { it.coerceIn(0, 0xFFFF) }.toIntArray() }

        vignette = raw[51022]?.let(tiff::bytes)?.let(Vignette::parse)
        baselineExposure = reals(ifd0, 50730)?.firstOrNull() ?: 0.0
        asShotNeutral = reals(ifd0, 50728)?.takeIf { v -> v.size == 3 && v.all { it > 0 } }
        // 色の行列: 光源が D65(21)のものを使う。なければ ColorMatrix2、それもなければ 1
        val m1 = reals(ifd0, 50721)
        val m2 = reals(ifd0, 50722)
        val chosen = when {
            int(ifd0, 50779) == 21 -> m2
            int(ifd0, 50778) == 21 -> m1
            else -> m2 ?: m1
        }
        colorMatrix = chosen?.takeIf { it.size == 9 }?.toDoubleArray()

        var exif = ifd0[34665]?.let { p -> attempt { RawExif.read(tiff, tiff.ifd(tiff.int(p))) } } ?: RawExif()
        // EXIF の値が IFD に直接入っている DNG もある
        if (exif.iso == 0.0) {
            exif = exif.copy(iso = reals(raw, 34855)?.firstOrNull() ?: reals(ifd0, 34855)?.firstOrNull() ?: 0.0)
        }
        this.exif = exif

        // データの塊: タイル(322〜325)かストリップ(273, 278, 279)
        val tw = int(raw, 322) ?: 0
        val th = int(raw, 323) ?: 0
        val tileOffsets = raw[324]?.let { all(tiff, it) }
        val tileLengths = raw[325]?.let { all(tiff, it) }
        val offsets = raw[273]?.let { all(tiff, it) }
        val lengths = raw[279]?.let { all(tiff, it) }
        pieces = if (tw > 0 && th > 0 && tileOffsets != null && tileLengths != null) {
            val across = maxOf((rawWidth + tw - 1) / tw, 1)
            tileOffsets.zip(tileLengths).mapIndexed { k, (o, l) -> Piece(k % across * tw, k / across * th, tw, th, o, l) }
        } else if (offsets != null && lengths != null) {
            val rows = int(raw, 278)?.coerceAtMost(rawHeight) ?: rawHeight
            offsets.zip(lengths).mapIndexed { k, (o, l) -> Piece(0, k * rows, rawWidth, minOf(rows, rawHeight - k * rows), o, l) }
        } else {
            emptyList()
        }
    }

    /** 塊の位置や変換表。4096 個を超えることがあるので、ints の上限をかけない */
    private fun all(tiff: TiffReader, e: TiffReader.Entry): List<Int> =
        if (e.count > 1_000_000) emptyList() else (0 until e.count).mapNotNull { attempt { tiff.int(e, it) } }

    /** デモザイク済みの RGB(LinearRaw)か */
    val isLinearRaw: Boolean get() = photometric == 34892

    /** 自前で読めない理由(読めるなら null) */
    val unsupportedReason: String?
        get() {
            if (isLinearRaw) {
                if (samplesPerPixel != 3) return "RGB 以外のデモザイク済み DNG には未対応"
            } else {
                if (photometric != 32803) return "CFA の画像を持たない DNG には未対応"
                val c = cfa ?: return "2×2 のベイヤー配列でない DNG には未対応"
                if (c.count { it == 0 } != 1 || c.count { it == 2 } != 1 || c.any { it !in 0..2 }) {
                    return "RGB のベイヤー配列でない DNG には未対応"
                }
                if (samplesPerPixel != 1) return "1 画素に複数の値を持つ CFA の DNG には未対応"
            }
            if (sampleFormat != 1) return "浮動小数などの DNG には未対応"
            if (bitsPerSample !in 8..16) return "${bitsPerSample}bit の DNG には未対応"
            when (compression) {
                1, 7 -> Unit
                52546 -> return "JPEG XL 圧縮の DNG(iPhone の ProRAW など)には未対応"
                34892 -> return "非可逆 JPEG 圧縮の DNG には未対応"
                8 -> return "Deflate 圧縮の DNG には未対応"
                else -> return "この圧縮方式($compression)の DNG には未対応"
            }
            if (hasBlackDeltas) return "行・列ごとの黒レベル(BlackLevelDeltaH/V)を持つ DNG には未対応"
            if (colorMatrix == null) return "色の行列(ColorMatrix)がない DNG には未対応"
            if (rawWidth <= 0 || rawHeight <= 0 || pieces.isEmpty() ||
                pieces.any { it.offset < 0 || it.length < 0 || it.offset.toLong() + it.length > data.size }
            ) return "画像データの位置が読めない DNG には未対応"
            val a = activeArea
            if (a.top < 0 || a.left < 0 || a.bottom > rawHeight || a.right > rawWidth ||
                a.bottom - a.top < 2 || a.right - a.left < 2
            ) return "ActiveArea が画像の外を指している DNG には未対応"
            return null
        }

    /**
     * RAW 本体全体(使わない縁も含む)の値。LinearizationTable があれば通したあと。
     * 1 画素に CFA なら 1 個、LinearRaw なら R, G, B の値が並ぶ
     */
    fun decode(): ShortArray {
        unsupportedReason?.let { throw RawException(it) }
        val spp = samplesPerPixel
        val out = ShortArray(Math.multiplyExact(Math.multiplyExact(rawWidth, rawHeight), spp))
        val inside = pieces.filter { it.x < rawWidth && it.y < rawHeight }
        parallel(inside.size) { k ->
            val p = inside[k]
            val width = minOf(p.w, rawWidth - p.x)
            val height = minOf(p.h, rawHeight - p.y)
            if (compression == 7) {
                // 成分は交互に並ぶので、値の数で数えれば CFA と同じに扱える
                LosslessJpeg(data, p.offset, p.offset + p.length)
                    .decode(out, rawWidth * spp, p.x * spp, p.y, width * spp, height, p.w * spp)
            } else {
                unpack(p, out, rawWidth * spp, width * spp, height)
            }
        }
        val table = linearization
        if (table != null && table.isNotEmpty()) {
            val last = table.size - 1
            for (i in out.indices) out[i] = table[minOf(out[i].toInt() and 0xFFFF, last)].toShort()
        }
        return out
    }

    /**
     * 非圧縮: 8・16bit はそのまま(16bit はファイルのバイト順)、それ以外は上位ビットから詰めて並ぶ。
     * 各行はバイトの境目から始まる
     */
    private fun unpack(p: Piece, dst: ShortArray, stride: Int, width: Int, height: Int) {
        val bps = bitsPerSample
        val rowBytes = ((p.w.toLong() * samplesPerPixel * bps + 7) / 8).toInt()
        if (rowBytes.toLong() * height > p.length) throw RawException("非圧縮のデータが足りません")
        for (row in 0 until height) {
            var i = p.offset + row * rowBytes
            var o = (p.y + row) * stride + p.x * samplesPerPixel
            when (bps) {
                8 -> repeat(width) { dst[o++] = (data[i++].toInt() and 0xFF).toShort() }
                16 -> repeat(width) {
                    val a = data[i].toInt() and 0xFF
                    val b = data[i + 1].toInt() and 0xFF
                    dst[o++] = (if (littleEndian) a or (b shl 8) else (a shl 8) or b).toShort()
                    i += 2
                }
                else -> {
                    val mask = (1 shl bps) - 1
                    var buffer = 0
                    var count = 0
                    repeat(width) {
                        while (count < bps) {
                            buffer = (buffer shl 8) or (data[i++].toInt() and 0xFF)
                            count += 8
                        }
                        count -= bps
                        dst[o++] = ((buffer ushr count) and mask).toShort()
                    }
                }
            }
        }
    }
}
