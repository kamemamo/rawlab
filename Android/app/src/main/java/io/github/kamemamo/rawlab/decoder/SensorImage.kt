package io.github.kamemamo.rawlab.decoder

/**
 * 現像した画像を 1 行ずつ取り出す口。値はリニア sRGB(白 = 1、1 を超えることも、負になることもある)。
 *
 * 全画素を float で持つと 4,500 万画素で 500MB を超え、Android ではメモリが足りなくなる。
 * そのため画像全体は作らず、使う側が必要な行だけを頼む。
 */
interface LinearRows {
    val width: Int
    val height: Int

    /** 行を計算する道具。作業用の配列を持つので、同時に動かす処理ごとに 1 つ作る */
    fun reader(): RowReader
}

fun interface RowReader {
    /** y 行目を R, G, B の並びで out に書く(大きさは width * 3 以上) */
    fun read(y: Int, out: FloatArray)
}

/** センサーの生の値と、現像に要るカメラごとの値。向きはまだ直していない */
abstract class SensorImage internal constructor(
    val width: Int,
    val height: Int,
    /** TIFF の Orientation(1〜8) */
    val orientation: Int,
    /** ホワイトバランス後のカメラの RGB → リニア sRGB */
    internal val matrix: FloatArray,
    internal val vignette: Vignette?,
) {
    /** half なら縦横半分(速い)。Mac・iPhone 版の既定の設定(白飛びは切り捨て、撮影時の WB)と同じ結果になる */
    abstract fun rows(half: Boolean): LinearRows

    /** 色の変換と周辺減光の補正 */
    internal fun finish(rgb: FloatArray, y: Int, w: Int, h: Int) {
        val m = matrix
        var i = 0
        repeat(w) {
            val r = rgb[i]
            val g = rgb[i + 1]
            val b = rgb[i + 2]
            rgb[i] = m[0] * r + m[1] * g + m[2] * b
            rgb[i + 1] = m[3] * r + m[4] * g + m[5] * b
            rgb[i + 2] = m[6] * r + m[7] * g + m[8] * b
            i += 3
        }
        vignette?.apply(rgb, 0, y, w, h)
    }

    internal companion object {
        /**
         * 白レベルより手前で飽和している機種では、その値を 1 にそろえる倍率。
         * そろえないと、飽和した緑が 1 に届かず、白飛びがマゼンタになる
         */
        fun saturationScale(rows: Int, visit: (row: Int, body: SaturationBody) -> Unit): Float =
            1 / maxOf(saturationLevels(rows, visit).min(), 0.5f)

        /**
         * 色ごとのセンサーの飽和の値(白レベル = 1)。
         * 最大値の近くに画素が不自然に集まっていれば、そこで飽和したとみなす
         */
        private fun saturationLevels(rows: Int, visit: (Int, SaturationBody) -> Unit): FloatArray {
            val maxima = FloatArray(3)
            parallel(rows) { row ->
                val local = FloatArray(3)
                visit(row) { c, v -> if (v > local[c]) local[c] = v }
                synchronized(maxima) { for (c in 0..2) maxima[c] = maxOf(maxima[c], local[c]) }
            }
            val tops = LongArray(3)
            val bands = LongArray(3)
            parallel(rows) { row ->
                val t = IntArray(3)
                val b = IntArray(3)
                visit(row) { c, v ->
                    if (v >= maxima[c] * 0.998f) t[c]++ else if (v >= maxima[c] * 0.97f) b[c]++
                }
                synchronized(maxima) {
                    for (c in 0..2) {
                        tops[c] += t[c].toLong()
                        bands[c] += b[c].toLong()
                    }
                }
            }
            return FloatArray(3) { c ->
                // 最大値の近く(幅 0.2%)の画素の密度が、その下の帯(幅 2.8%)の 3 倍以上
                val piled = tops[c] >= 16 && tops[c].toDouble() * 14 >= 3 * bands[c].toDouble()
                if (piled && maxima[c] > 0.5f) minOf(maxima[c], 1f) else 1f
            }
        }
    }
}

internal fun interface SaturationBody {
    fun add(color: Int, value: Float)
}

/**
 * デモザイク前のベイヤー画像。BayerMosaic.swift と Demosaic.swift を、1 行ずつ計算する形で移植したもの。
 * 黒レベル → ホワイトバランス → デモザイク → 色の変換
 */
internal class BayerImage(
    width: Int,
    height: Int,
    orientation: Int,
    matrix: FloatArray,
    vignette: Vignette?,
    /** 2×2 の色配置。0=R 1=G 2=B */
    private val pattern: IntArray,
    /** 生の値。(x, y) は origin + y * stride + x にある */
    private val raw: ShortArray,
    private val origin: Int,
    private val stride: Int,
    private val blackRows: Int,
    private val blackCols: Int,
    private val blackValues: FloatArray,
    private val white: Float,
    private val wb: FloatArray,
) : SensorImage(width, height, orientation, matrix, vignette) {

    /** y 行目の黒レベル。blackPeriod 画素ごとに繰り返す */
    private val blackPeriod = blackCols

    private fun blackRow(y: Int): FloatArray = FloatArray(blackPeriod) { x ->
        blackValues[(y % blackRows) * blackCols + x]
    }

    private val scale: Float by lazy {
        saturationScale(height) { y, body ->
            val black = blackRow(y)
            val base = origin + y * stride
            var k = 0
            for (x in 0 until width) {
                val b = black[k]
                if (++k == blackPeriod) k = 0
                body.add(pattern[(y and 1) * 2 + (x and 1)], ((raw[base + x].toInt() and 0xFFFF) - b) / maxOf(white - b, 1f))
            }
        }
    }

    /** 黒を引いて 0〜1 にし、WB をかけた 1 行を、out の offset から書く(白飛びは 1 で頭打ち) */
    private fun normalizedRow(y: Int, out: FloatArray, offset: Int) {
        val black = blackRow(y)
        val base = origin + y * stride
        val s = scale
        val wbEven = wb[pattern[(y and 1) * 2]]
        val wbOdd = wb[pattern[(y and 1) * 2 + 1]]
        var k = 0
        for (x in 0 until width) {
            val b = black[k]
            if (++k == blackPeriod) k = 0
            val v = ((raw[base + x].toInt() and 0xFFFF) - b) / maxOf(white - b, 1f) * s
            out[offset + x] = clamp01(v * if (x and 1 == 0) wbEven else wbOdd)
        }
    }

    override fun rows(half: Boolean): LinearRows {
        scale // 先に求めておく(並べて動く処理の中で待たせない)
        return if (half) HalfRows() else FullRows()
    }

    /** 2×2 を 1 画素に(緑は 2 つの平均)。補間しないので速くて正確 */
    private inner class HalfRows : LinearRows {
        override val width = this@BayerImage.width / 2
        override val height = this@BayerImage.height / 2

        override fun reader(): RowReader {
            val top = FloatArray(this@BayerImage.width)
            val bottom = FloatArray(this@BayerImage.width)
            val cell = FloatArray(4)
            return RowReader { y, out ->
                normalizedRow(y * 2, top, 0)
                normalizedRow(y * 2 + 1, bottom, 0)
                for (x in 0 until width) {
                    cell[0] = top[x * 2]
                    cell[1] = top[x * 2 + 1]
                    cell[2] = bottom[x * 2]
                    cell[3] = bottom[x * 2 + 1]
                    val o = x * 3
                    out[o + 1] = 0f
                    for (k in 0..3) {
                        val c = pattern[k]
                        if (c == 1) out[o + 1] += cell[k] * 0.5f else out[o + c] = cell[k]
                    }
                }
                finish(out, y, width, height)
            }
        }
    }

    /** Malvar-He-Cutler (2004): 5×5 の線形補間に、同じ色の勾配で補正をかける */
    private inner class FullRows : LinearRows {
        override val width = this@BayerImage.width
        override val height = this@BayerImage.height

        override fun reader(): RowReader = object : RowReader {
            // 左右を 2 画素ずつ鏡写しで広げた 5 行。y 行目は y % 5 番に置き、続けて読むときは使い回す
            private val lines = Array(5) { FloatArray(width + 4) }
            private val held = IntArray(5) { -1 }

            private fun line(y: Int): FloatArray {
                val row = if (y < 0) -y else if (y >= height) 2 * height - 2 - y else y
                val slot = row % 5
                val d = lines[slot]
                if (held[slot] != row) {
                    normalizedRow(row, d, 2)
                    d[1] = d[3]
                    d[0] = d[4]
                    d[width + 2] = d[width]
                    d[width + 3] = d[width - 1]
                    held[slot] = row
                }
                return d
            }

            override fun read(y: Int, out: FloatArray) {
                val a = line(y - 2)
                val b = line(y - 1)
                val c = line(y)
                val d = line(y + 1)
                val e = line(y + 2)
                for (parity in 0..1) {
                    val color = pattern[(y and 1) * 2 + parity]
                    val rowColor = pattern[(y and 1) * 2 + 1 - parity]
                    var x = parity
                    while (x < width) {
                        val i = x + 2
                        val o = x * 3
                        val p = c[i]
                        val n = b[i]
                        val s = d[i]
                        val w = c[i - 1]
                        val r = c[i + 1]
                        val nn = a[i]
                        val ss = e[i]
                        val ww = c[i - 2]
                        val rr = c[i + 2]
                        val diag = b[i - 1] + b[i + 1] + d[i - 1] + d[i + 1]
                        if (color == 1) {
                            // 緑の位置: 横にある色と縦にある色
                            val row = (5 * p - diag - (ww + rr) + 0.5f * (nn + ss) + 4 * (w + r)) / 8
                            val col = (5 * p - diag - (nn + ss) + 0.5f * (ww + rr) + 4 * (n + s)) / 8
                            out[o + rowColor] = clamp01(row)
                            out[o + 1] = p
                            out[o + 2 - rowColor] = clamp01(col)
                        } else {
                            val g = (4 * p + 2 * (n + s + w + r) - (nn + ss + ww + rr)) / 8
                            val other = (6 * p + 2 * diag - 1.5f * (nn + ss + ww + rr)) / 8
                            out[o + color] = p
                            out[o + 1] = clamp01(g)
                            out[o + 2 - color] = clamp01(other)
                        }
                        x += 2
                    }
                }
                finish(out, y, width, height)
            }
        }
    }
}

/** デモザイク済みのカメラの RGB(DNG の LinearRaw)。LinearRGB.swift を移植したもの */
internal class RgbImage(
    width: Int,
    height: Int,
    orientation: Int,
    /** 明るさの基準の補正も含めた行列 */
    matrix: FloatArray,
    vignette: Vignette?,
    /** 生の値。(x, y) の R は (origin + y * stride + x) * 3 にある */
    private val raw: ShortArray,
    private val origin: Int,
    private val stride: Int,
    private val black: FloatArray,
    private val white: Float,
    private val wb: FloatArray,
) : SensorImage(width, height, orientation, matrix, vignette) {

    private val scale: Float by lazy {
        saturationScale(height) { y, body ->
            var i = (origin + y * stride) * 3
            repeat(width) {
                for (c in 0..2) body.add(c, ((raw[i++].toInt() and 0xFFFF) - black[c]) / maxOf(white - black[c], 1f))
            }
        }
    }

    override fun rows(half: Boolean): LinearRows {
        val step = if (half) 2 else 1
        val s = scale
        return object : LinearRows {
            override val width = this@RgbImage.width / step
            override val height = this@RgbImage.height / step

            override fun reader() = RowReader { y, out ->
                for (x in 0 until width) {
                    for (c in 0..2) {
                        // 半分の大きさのときは 2×2 の平均
                        var sum = 0
                        for (dy in 0 until step) {
                            for (dx in 0 until step) {
                                sum += raw[(origin + (y * step + dy) * stride + x * step + dx) * 3 + c].toInt() and 0xFFFF
                            }
                        }
                        val v = (sum.toFloat() / (step * step) - black[c]) / maxOf(white - black[c], 1f) * s
                        out[x * 3 + c] = minOf(clamp01(v) * wb[c], 1f)
                    }
                }
                finish(out, y, width, height)
            }
        }
    }
}

internal fun clamp01(v: Float): Float = if (v < 0f) 0f else if (v > 1f) 1f else v
