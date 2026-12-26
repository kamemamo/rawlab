package io.github.kamemamo.rawlab.develop

import io.github.kamemamo.rawlab.decoder.clamp01
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 調整をかけて、画面用の色にする。DevelopPipeline.swift と同じ順:
 * 露出 → 色温度 → ハイライト → ベースのトーンカーブ(コントラスト)→ シャドウ → トーンカーブ → 自然な彩度 → 彩度。
 * どれも画素ごとの計算なので、1 行ずつ、どの順でも処理できる
 */
class Developer(private val a: Adjustments) {
    private val gain = 2.0.pow(a.exposure).toFloat()
    private val matrix: FloatArray = AdjustTables.whiteBalance(a.temperature, a.tint).let { m ->
        val plain = a.temperature == 0.0 && a.tint == 0.0
        FloatArray(9) { gain * if (plain) (if (it % 4 == 0) 1f else 0f) else m[it] }
    }
    private val highlights = if (a.highlights > 0) AdjustTables.highlights(a.highlights) else null
    private val tone = RootTable { toneCurve(it.toDouble(), a.contrast).toFloat() }
    /** 明るさ → 掛ける倍率 */
    private val shadows = if (a.shadows != 0.0) RootTable { shadowGain(it.toDouble(), a.shadows).toFloat() } else null
    private val curve = if (a.curve.isNotEmpty()) {
        val points = ToneCurve.normalized(a.curve)
        RootTable { decode(ToneCurve.evaluate(points, encode(it.toDouble())).coerceIn(0.0, 1.0)).toFloat() }
    } else null
    private val vibrance = if (a.vibrance != 0.0) AdjustTables.vibrance(a.vibrance) else null
    /** 自然な彩度を上げるときの、色が振り切れる倍率までのどこまで上げるか(0〜1) */
    private val relative = if (a.vibrance > 0) relativeGains(vibrance!!) else null
    private val saturation = ((1 + a.saturation) * (1 + minOf(a.vibrance, 0.0))).toFloat()

    /**
     * リニア sRGB の並び(rgb の offset から count 画素)に調整をかけて、Display P3 の色にする。
     * out の 1 個が 1 画素で、メモリの上で R, G, B, A の順(Android の Bitmap の中身と同じ)
     */
    fun develop(rgb: FloatArray, offset: Int, out: IntArray, outOffset: Int, count: Int) {
        val m = matrix
        val p3 = P3_FROM_SRGB
        val hl = highlights
        val sh = shadows
        val cv = curve
        val vib = vibrance
        val rel = relative
        val sat = saturation
        var i = offset
        for (n in outOffset until outOffset + count) {
            val r0 = rgb[i]
            val g0 = rgb[i + 1]
            val b0 = rgb[i + 2]
            i += 3
            var r = m[0] * r0 + m[1] * g0 + m[2] * b0
            var g = m[3] * r0 + m[4] * g0 + m[5] * b0
            var b = m[6] * r0 + m[7] * g0 + m[8] * b0
            if (hl != null) {
                val peak = maxOf(r, g, b)
                if (peak > 0f) {
                    // 最大値は (i / 32)²、割合は (j / 64)² の刻み
                    val y = minOf(sqrt(peak) * 32, AdjustTables.PEAKS - 1.001f)
                    val row = y.toInt()
                    val fy = y - row
                    val scale = 64 / sqrt(peak)
                    r = highlight(hl, r, scale, row, fy)
                    g = highlight(hl, g, scale, row, fy)
                    b = highlight(hl, b, scale, row, fy)
                }
            }
            r = tone[r]
            g = tone[g]
            b = tone[b]
            if (sh != null) {
                val k = sh[0.2126f * r + 0.7152f * g + 0.0722f * b]
                r = minOf(r * k, 1f)
                g = minOf(g * k, 1f)
                b = minOf(b * k, 1f)
            }
            if (cv != null) {
                r = cv[r]
                g = cv[g]
                b = cv[b]
            }
            if (vib != null) {
                val mean = (r + g + b) * 0.33333f
                var k = gainAt(vib, r, g, b)
                if (rel != null) {
                    // 鮮やかな色では「振り切れる倍率までのどこか」で補うほうが合い、灰色の近くでは倍率のままのほうが合う
                    val high = maxOf(r, g, b) - mean
                    val low = mean - minOf(r, g, b)
                    if (high > 1e-5f && low > 1e-5f) {
                        val limit = minOf((1 - mean) / high, mean / low)
                        val near = clamp01((RELATIVE_FAR - limit) / (RELATIVE_FAR - RELATIVE_NEAR))
                        if (near > 0f) k = lerp(k, 1 + gainAt(rel, r, g, b) * (limit - 1), near)
                        k = minOf(k, maxOf(limit, 1f))
                    }
                }
                r = mean + k * (r - mean)
                g = mean + k * (g - mean)
                b = mean + k * (b - mean)
            }
            if (sat != 1f) {
                val y = 0.2125f * r + 0.7154f * g + 0.0721f * b
                r = y + sat * (r - y)
                g = y + sat * (g - y)
                b = y + sat * (b - y)
            }
            out[n] = (0xFF shl 24) or
                (level(p3[6] * r + p3[7] * g + p3[8] * b) shl 16) or
                (level(p3[3] * r + p3[4] * g + p3[5] * b) shl 8) or
                level(p3[0] * r + p3[1] * g + p3[2] * b)
        }
    }

    private fun highlight(t: FloatArray, v: Float, scale: Float, row: Int, fy: Float): Float {
        if (v <= 0f) return v
        val x = sqrt(v) * scale
        val col = minOf(x.toInt(), AdjustTables.RATIOS - 2)
        val fx = x - col
        val o = row * AdjustTables.RATIOS + col
        val p = o + AdjustTables.RATIOS
        val root = lerp(lerp(t[o], t[o + 1], fx), lerp(t[p], t[p + 1], fx), fy)
        return root * root
    }

    /** 格子の間は、まわりの 8 点から補う */
    private fun gainAt(t: FloatArray, r: Float, g: Float, b: Float): Float {
        val n = AdjustTables.SIDE
        val x = minOf(ENCODE[r] * (n - 1), n - 1.001f)
        val y = minOf(ENCODE[g] * (n - 1), n - 1.001f)
        val z = minOf(ENCODE[b] * (n - 1), n - 1.001f)
        val i = x.toInt()
        val j = y.toInt()
        val k = z.toInt()
        val fx = x - i
        val fy = y - j
        val o = (k * n + j) * n + i
        val q = o + n * n
        return lerp(
            lerp(lerp(t[o], t[o + 1], fx), lerp(t[o + n], t[o + n + 1], fx), fy),
            lerp(lerp(t[q], t[q + 1], fx), lerp(t[q + n], t[q + n + 1], fx), fy),
            z - k,
        )
    }

    private companion object {
        fun encode(c: Double) = if (c <= 0.0031308) c * 12.92 else 1.055 * c.pow(1 / 2.4) - 0.055
        fun decode(c: Double) = if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)

        val ENCODE = RootTable { encode(it.toDouble()).toFloat() }
        private val LEVELS = ByteArray(16385) { i ->
            (encode((i / 16384.0).pow(2)) * 255 + 0.5).toInt().toByte()
        }

        /** 0〜1 のリニアの値 → 8bit の sRGB ガンマ */
        fun level(v: Float): Int =
            LEVELS[if (v <= 0f) 0 else if (v >= 1f) 16384 else (sqrt(v) * 16384 + 0.5f).toInt()].toInt() and 0xFF

        /** リニア sRGB → リニア Display P3 */
        val P3_FROM_SRGB = floatArrayOf(
            0.8224621f, 0.1775380f, 0f,
            0.0331941f, 0.9668058f, 0f,
            0.0170827f, 0.0723974f, 0.9105199f,
        )

        /**
         * ベースのトーンカーブ。Core Image の CIToneCurve は、値を sRGB ガンマにしてから 5 点を通る
         * 自然 3 次スプラインに通す。iPhone 版はその前にも sRGB ガンマへ直しているので、ガンマは二重にかかる
         */
        fun toneCurve(v: Double, contrast: Double): Double {
            // 下げる側は S 字を逆向きにして、-1 で中間調に寄った眠い調子まで下げる
            val k = if (contrast < 0) 1 + 3 * contrast else 1 + contrast
            val y = doubleArrayOf(0.0, 0.25 - 0.06 * k, 0.5, 0.75 + 0.05 * k, 1.0)
            val x = encode(encode(v))
            return decode(decode(spline(y, x.coerceIn(0.0, 1.0)).coerceIn(0.0, 1.0)))
        }

        private const val RELATIVE_NEAR = 1.5f
        private const val RELATIVE_FAR = 3f

        private fun relativeGains(gains: FloatArray): FloatArray {
            val n = AdjustTables.SIDE
            // 表を測ったとき(check/tables/main.swift)と同じ、わずかに内側の値
            val v = FloatArray(n) { decode(it / (n - 1.0)).coerceIn(0.0005, 0.998).toFloat() }
            return FloatArray(gains.size) { i ->
                val r = v[i % n]
                val g = v[i / n % n]
                val b = v[i / n / n]
                val mean = (r + g + b) / 3
                val high = maxOf(r, g, b) - mean
                val low = mean - minOf(r, g, b)
                if (high < 1e-5f || low < 1e-5f) 0f
                else clamp01((gains[i] - 1) / (minOf((1 - mean) / high, mean / low) - 1))
            }
        }

        /** 0, 0.25, 0.5, 0.75, 1 に置いた 5 点を通る自然 3 次スプライン */
        private fun spline(y: DoubleArray, x: Double): Double {
            val h = 0.25
            // 各点の 2 階微分 m1〜m3: m[i-1] + 4 m[i] + m[i+1] = d[i]、両端は 0
            val d = DoubleArray(5) { if (it in 1..3) 6 * (y[it + 1] - 2 * y[it] + y[it - 1]) / (h * h) else 0.0 }
            val m2 = (4 * d[2] - d[1] - d[3]) / 14
            val m = doubleArrayOf(0.0, (d[1] - m2) / 4, m2, (d[3] - m2) / 4, 0.0)
            val i = minOf((x / h).toInt(), 3)
            val t = x - i * h
            return y[i] + t * ((y[i + 1] - y[i]) / h - h * (2 * m[i] + m[i + 1]) / 6) +
                t * t * m[i] / 2 + t * t * t * (m[i + 1] - m[i]) / (6 * h)
        }

        /** シャドウ(ShadowTone.swift): 明るさのうち、左から 25% までの暗い所だけを持ち上げる・沈める倍率 */
        fun shadowGain(luminance: Double, amount: Double): Double {
            val range = 0.25
            // 真っ黒の極限の値にするため、ごく小さい値で代える
            val y = maxOf(luminance, 1e-7)
            val l = encode(y)
            if (l >= range) return 1.0
            val x = l / range
            val moved = if (amount < 0) {
                range * x * exp(3 * amount * (1 - x) * (1 - x))
            } else {
                l + amount * 2.4 * range * x * (1 - x) * (1 - x)
            }
            return decode(moved) / y
        }
    }
}

/** 0〜1 の関数の表。暗い所を細かくするため、平方根の刻みで持つ。範囲の外は端の値 */
internal class RootTable(f: (Float) -> Float) {
    private val t = FloatArray(SIZE + 2) { val s = minOf(it, SIZE) / SIZE.toFloat(); f(s * s) }

    operator fun get(v: Float): Float {
        if (!(v > 0f)) return t[0]
        if (v >= 1f) return t[SIZE]
        val x = sqrt(v) * SIZE
        val i = x.toInt()
        return t[i] + (t[i + 1] - t[i]) * (x - i)
    }

    private companion object {
        const val SIZE = 2048
    }
}
