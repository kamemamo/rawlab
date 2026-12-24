package io.github.kamemamo.rawlab.decoder

import java.nio.ByteBuffer

/**
 * DNG の FixVignetteRadial(OpcodeList の命令 3)。レンズの周辺減光を、中心からの距離に応じた倍率で補正する。
 * 倍率 = 1 + k0·r² + k1·r⁴ + k2·r⁶ + k3·r⁸ + k4·r¹⁰(r は中心から最も遠い角までの距離を 1 とする)
 */
internal class Vignette(private val k: FloatArray, private val cx: Double, private val cy: Double) {
    companion object {
        /** 命令の並びは、ファイルのバイト順に関係なくビッグエンディアン */
        fun parse(data: ByteArray): Vignette? {
            if (data.size < 4) return null
            val b = ByteBuffer.wrap(data)
            var p = 4
            repeat(b.getInt(0).coerceIn(0, 64)) {
                if (p + 16 > data.size) return null
                val id = b.getInt(p)
                val size = b.getInt(p + 12)
                p += 16
                if (size < 0 || size > data.size - p) return null
                if (id == 3 && size >= 56) {
                    val v = DoubleArray(7) { b.getDouble(p + it * 8) }
                    if (v.any { !it.isFinite() }) return null
                    return Vignette(FloatArray(5) { v[it].toFloat() }, v[5], v[6])
                }
                p += size
            }
            return null
        }
    }

    /** 大きさ w × h の画像の y 行目(向きを直す前、RGB の並び)にかける */
    fun apply(rgb: FloatArray, offset: Int, y: Int, w: Int, h: Int) {
        val x0 = cx * (w - 1)
        val y0 = cy * (h - 1)
        val mx = maxOf(x0, (w - 1) - x0)
        val my = maxOf(y0, (h - 1) - y0)
        val norm = 1 / maxOf(mx * mx + my * my, 1.0)
        val dy = y - y0
        var o = offset
        for (x in 0 until w) {
            val dx = x - x0
            val r2 = ((dx * dx + dy * dy) * norm).toFloat()
            val gain = 1 + r2 * (k[0] + r2 * (k[1] + r2 * (k[2] + r2 * (k[3] + r2 * k[4]))))
            rgb[o] *= gain
            rgb[o + 1] *= gain
            rgb[o + 2] *= gain
            o += 3
        }
    }
}
