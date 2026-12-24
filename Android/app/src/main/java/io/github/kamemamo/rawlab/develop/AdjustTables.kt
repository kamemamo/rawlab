package io.github.kamemamo.rawlab.develop

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * iPhone 版が使う Core Image のフィルターの入出力を測った表(check/make-tables.sh で作る)。
 * 並びは check/tables/main.swift と同じ
 */
internal object AdjustTables {
    private const val TEMPERATURES = 96
    private const val TINTS = 25
    private const val AMOUNTS = 21
    const val PEAKS = 129
    const val RATIOS = 65
    /** 自然な彩度の格子の 1 辺 */
    const val SIDE = 33
    private val VIBRANCES = doubleArrayOf(0.1, 0.25, 0.5, 0.75, 1.0)

    private val whiteBalance = FloatArray(TEMPERATURES * TINTS * 9)
    private val highlights = ShortArray(AMOUNTS * PEAKS * RATIOS)
    private val vibrance: Array<ShortArray>

    init {
        // 最適化でクラスの場所が変わっても見つかるよう、絶対の場所で指定する
        val bytes = AdjustTables::class.java.getResourceAsStream("/io/github/kamemamo/rawlab/develop/adjust.bin")!!.use { it.readBytes() }
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        for (i in whiteBalance.indices) whiteBalance[i] = b.getFloat()
        for (i in highlights.indices) highlights[i] = b.getShort()
        vibrance = Array(VIBRANCES.size + 1) { ShortArray(SIDE * SIDE * SIDE) { b.getShort() } }
    }

    /**
     * 色温度・色かぶりの 3×3 行列(行ごと)。
     * iPhone 版の Core Image は +4500 を超えると補正が急に消えるので、ここでは +4500 で止める
     */
    fun whiteBalance(temperature: Double, tint: Double): FloatArray {
        val x = ((temperature + 5000) / 100).coerceIn(0.0, TEMPERATURES - 1.0)
        val y = ((tint + 60) / 5).coerceIn(0.0, TINTS - 1.0)
        val i = minOf(x.toInt(), TEMPERATURES - 2)
        val j = minOf(y.toInt(), TINTS - 2)
        val fx = (x - i).toFloat()
        val fy = (y - j).toFloat()
        return FloatArray(9) { n ->
            // 表は R, G, B を 1 ずつ入れたときの出力の順なので、行と列を入れ替える
            val k = n % 3 * 3 + n / 3
            fun at(a: Int, c: Int) = whiteBalance[(a * TINTS + c) * 9 + k]
            lerp(lerp(at(i, j), at(i, j + 1), fy), lerp(at(i + 1, j), at(i + 1, j + 1), fy), fx)
        }
    }

    /** 強さ amount(0〜1)のハイライトの表。[画素の最大値][その色の割合] → 出力の平方根 */
    fun highlights(amount: Double): FloatArray {
        val x = (amount * (AMOUNTS - 1)).coerceIn(0.0, AMOUNTS - 1.0)
        val i = minOf(x.toInt(), AMOUNTS - 2)
        val f = (x - i).toFloat()
        val size = PEAKS * RATIOS
        fun value(n: Int) = (highlights[n].toInt() and 0xFFFF) * (1.5f / 65535)
        return FloatArray(size) { lerp(value(i * size + it), value((i + 1) * size + it), f) }
    }

    /**
     * 自然な彩度の、色ごとの彩度の倍率。sRGB ガンマの格子で、R が最も速く動く
     */
    fun vibrance(amount: Double): FloatArray {
        fun value(table: Int, i: Int) = (vibrance[table][i].toInt() and 0xFFFF) / 4096f
        val size = SIDE * SIDE * SIDE
        if (amount < 0) return FloatArray(size) { 1 + (-amount).toFloat() * (value(0, it) - 1) }
        val k = VIBRANCES.indexOfFirst { amount <= it }.let { if (it < 0) VIBRANCES.size - 1 else it }
        val low = if (k == 0) 0.0 else VIBRANCES[k - 1]
        val f = ((amount - low) / (VIBRANCES[k] - low)).coerceIn(0.0, 1.0).toFloat()
        return FloatArray(size) { lerp(if (k == 0) 1f else value(k, it), value(k + 1, it), f) }
    }
}

internal fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
