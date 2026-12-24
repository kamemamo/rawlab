package io.github.kamemamo.rawlab.decoder

import kotlin.math.abs

/** DNG に入っている色の値(XYZ → カメラの RGB の行列)から、色の変換を求める。Native/CameraColor.swift と同じ計算 */
internal object CameraColor {
    /** リニア sRGB(D65)→ XYZ */
    private val xyzFromSrgb = doubleArrayOf(
        0.412453, 0.357580, 0.180423,
        0.212671, 0.715160, 0.072169,
        0.019334, 0.119193, 0.950227,
    )

    /** matrix = ホワイトバランス後のカメラの RGB → リニア sRGB、daylight = 昼光(D65)の WB 係数(緑 = 1) */
    class Conversion(val matrix: FloatArray, val daylight: FloatArray)

    /**
     * sRGB → カメラの行列の各行を合計 1 にそろえると、白が白に写るようになる。
     * そろえる前の行の合計の逆数が、昼光でカメラの RGB を白にそろえる WB 係数になる
     */
    fun conversion(cameraFromXyz: DoubleArray): Conversion? {
        val cam = multiply(cameraFromXyz, xyzFromSrgb)
        val daylight = DoubleArray(3)
        for (i in 0..2) {
            val sum = cam[i * 3] + cam[i * 3 + 1] + cam[i * 3 + 2]
            if (sum <= 0) return null
            for (j in 0..2) cam[i * 3 + j] /= sum
            daylight[i] = 1 / sum
        }
        val inverse = invert(cam) ?: return null
        return Conversion(FloatArray(9) { inverse[it].toFloat() }, FloatArray(3) { (daylight[it] / daylight[1]).toFloat() })
    }

    private fun multiply(a: DoubleArray, b: DoubleArray) = DoubleArray(9) { n ->
        val i = n / 3
        val j = n % 3
        a[i * 3] * b[j] + a[i * 3 + 1] * b[3 + j] + a[i * 3 + 2] * b[6 + j]
    }

    private fun invert(m: DoubleArray): DoubleArray? {
        val det = m[0] * (m[4] * m[8] - m[5] * m[7]) -
            m[1] * (m[3] * m[8] - m[5] * m[6]) +
            m[2] * (m[3] * m[7] - m[4] * m[6])
        if (abs(det) <= 1e-12) return null
        val c = doubleArrayOf(
            m[4] * m[8] - m[5] * m[7], m[2] * m[7] - m[1] * m[8], m[1] * m[5] - m[2] * m[4],
            m[5] * m[6] - m[3] * m[8], m[0] * m[8] - m[2] * m[6], m[2] * m[3] - m[0] * m[5],
            m[3] * m[7] - m[4] * m[6], m[1] * m[6] - m[0] * m[7], m[0] * m[4] - m[1] * m[3],
        )
        return DoubleArray(9) { c[it] / det }
    }
}
