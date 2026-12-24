package io.github.kamemamo.rawlab.develop

import io.github.kamemamo.rawlab.decoder.LinearImage
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sqrt

/** タップした所の色(光の量のまま)。露出と色温度・色かぶりをかけた後の値 */
data class GraySample(val r: Float, val g: Float, val b: Float, val problem: Problem?) {
    /** 比べられない理由 */
    enum class Problem { TOO_BRIGHT, TOO_DARK }

    private val sr = maxOf(r, 1e-5f)
    private val sg = maxOf(g, 1e-5f)
    private val sb = maxOf(b, 1e-5f)

    /** 青〜黄の偏り(段)。プラスなら黄、マイナスなら青に寄っている */
    val warmth get() = log2(sr / sb)
    /** 緑〜マゼンタの偏り(段)。プラスならマゼンタ、マイナスなら緑に寄っている */
    val magenta get() = log2(sqrt(sr * sb) / sg)

    /**
     * 並べて見せる 2 色(写った色の R, G, B と、グレー)。色の違いだけを見比べられるように、
     * 明るすぎる・暗すぎるときは両方の明るさを同じだけ変えて、見やすい範囲に収める
     */
    val chips: FloatArray
        get() {
            val y = 0.2126f * sr + 0.7152f * sg + 0.0722f * sb
            val peak = maxOf(sr, sg, sb)
            var k = if (y < 0.08f) 0.08f / y else 1f
            if (peak * k > 0.9f) k = 0.9f / peak
            return floatArrayOf(sr * k, sg * k, sb * k, y * k)
        }

    companion object {
        /** これより偏りが小さければ、合っているとみなす(段) */
        const val TOLERANCE = 0.07f

        /** 現像前の画像の 1 点を測り、露出とホワイトバランスをかけた色にする */
        fun measure(image: LinearImage, at: Spot, a: Adjustments): GraySample {
            val raw = average(image, at)
            // 現像前の値で判定する(solve が決められない条件と同じ)
            val problem = when {
                raw.max() >= 0.98f -> Problem.TOO_BRIGHT
                raw.min() <= 0.002f -> Problem.TOO_DARK
                else -> null
            }
            val c = balanced(raw, a.temperature, a.tint)
            val gain = 2.0.pow(a.exposure).toFloat()
            return GraySample(c[0] * gain, c[1] * gain, c[2] * gain, problem)
        }

        /** その点が無彩色になる色温度と色かぶり。真っ黒・白飛びの点では決められない */
        fun solve(
            image: LinearImage, at: Spot,
            temperatures: ClosedFloatingPointRange<Double>, tints: ClosedFloatingPointRange<Double>,
        ): Pair<Double, Double>? {
            val raw = average(image, at)
            if (raw.min() <= 0.002f || raw.max() >= 0.98f) return null
            fun cost(temperature: Double, tint: Double): Double {
                val (r, g, b) = balanced(raw, temperature, tint)
                if (r <= 0 || g <= 0 || b <= 0) return Double.POSITIVE_INFINITY
                return ln(r / g.toDouble()).pow(2) + ln(b / g.toDouble()).pow(2)
            }
            var temperature = 0.0
            var tint = 0.0
            repeat(4) {
                temperature = golden(temperatures) { cost(it, tint) }
                tint = golden(tints) { cost(temperature, it) }
            }
            return temperature to tint
        }

        /** まわり 7×7 画素の平均 */
        private fun average(image: LinearImage, at: Spot): FloatArray {
            val cx = (at.x * image.width).toInt().coerceIn(0, image.width - 1)
            val cy = (at.y * image.height).toInt().coerceIn(0, image.height - 1)
            val sum = FloatArray(3)
            var count = 0
            for (y in maxOf(cy - 3, 0)..minOf(cy + 3, image.height - 1)) {
                for (x in maxOf(cx - 3, 0)..minOf(cx + 3, image.width - 1)) {
                    val i = (y * image.width + x) * 3
                    for (c in 0..2) sum[c] += image.rgb[i + c]
                    count++
                }
            }
            return FloatArray(3) { sum[it] / count }
        }

        private fun balanced(v: FloatArray, temperature: Double, tint: Double): FloatArray {
            if (temperature == 0.0 && tint == 0.0) return v
            val m = AdjustTables.whiteBalance(temperature, tint)
            return FloatArray(3) { m[it * 3] * v[0] + m[it * 3 + 1] * v[1] + m[it * 3 + 2] * v[2] }
        }

        /** 黄金分割で、いちばん小さくなる所を探す */
        private inline fun golden(range: ClosedFloatingPointRange<Double>, f: (Double) -> Double): Double {
            val k = (sqrt(5.0) - 1) / 2
            var lo = range.start
            var hi = range.endInclusive
            var a = hi - k * (hi - lo)
            var b = lo + k * (hi - lo)
            var fa = f(a)
            var fb = f(b)
            repeat(24) {
                if (fa < fb) {
                    hi = b
                    b = a
                    fb = fa
                    a = hi - k * (hi - lo)
                    fa = f(a)
                } else {
                    lo = a
                    a = b
                    fa = fb
                    b = lo + k * (hi - lo)
                    fb = f(b)
                }
            }
            return (lo + hi) / 2
        }
    }
}
