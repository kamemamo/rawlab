package io.github.kamemamo.rawlab.develop

/** 見えている写真の RGB のヒストグラム。値は 0〜1 */
class Histogram private constructor(val red: FloatArray, val green: FloatArray, val blue: FloatArray) {
    companion object {
        private const val BINS = 128
        /** 数えるときの画像の長辺の目安。全部の画素を数えなくても形は変わらない */
        private const val MAX_PIXEL = 600

        /** @param pixels Developer が書いた色(下の桁から R, G, B) */
        fun of(pixels: IntArray, width: Int, height: Int): Histogram {
            val step = maxOf(maxOf(width, height) / MAX_PIXEL, 1)
            val counts = Array(3) { FloatArray(BINS) }
            for (y in 0 until height step step) {
                for (x in 0 until width step step) {
                    val c = pixels[y * width + x]
                    for (k in 0..2) counts[k][((c shr (k * 8)) and 0xFF) * BINS / 256]++
                }
            }
            // 両端(白飛び・黒つぶれ)の山で全体が潰れないよう、内側の最大値で揃える
            var peak = 1f
            for (channel in counts) for (i in 1 until BINS - 1) peak = maxOf(peak, channel[i])
            for (channel in counts) for (i in channel.indices) channel[i] = minOf(channel[i] / peak, 1f)
            return Histogram(counts[0], counts[1], counts[2])
        }
    }
}
