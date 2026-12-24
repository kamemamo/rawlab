package io.github.kamemamo.rawlab.develop

import kotlin.math.ceil
import kotlin.math.floor

/** トリミングの範囲(向きを直した画像に対する割合、左上原点) */
data class CropRect(val x: Double, val y: Double, val width: Double, val height: Double) {
    /** ほぼ全体なら切り抜かないのと同じ */
    val isFull get() = x < 0.0005 && y < 0.0005 && width > 0.999 && height > 0.999

    /** 割合の点(この範囲の中)→ 元の画像全体での割合 */
    fun toImage(p: Spot) = Spot(x + p.x * width, y + p.y * height)

    /** 元の画像全体での割合 → この範囲の中での割合 */
    fun fromImage(p: Spot) = Spot((p.x - x) / maxOf(width, 1e-6), (p.y - y) / maxOf(height, 1e-6))

    /** w × h の画像での画素の範囲。端の画素は含める(iPhone 版の integral と同じ) */
    fun pixels(w: Int, h: Int): PixelRect {
        // 割り算の誤差で 1 画素ふくらまないよう、わずかに内側で丸める
        val left = floor(x * w + 1e-6).toInt().coerceIn(0, w - 1)
        val top = floor(y * h + 1e-6).toInt().coerceIn(0, h - 1)
        val right = ceil((x + width) * w - 1e-6).toInt().coerceIn(left + 1, w)
        val bottom = ceil((y + height) * h - 1e-6).toInt().coerceIn(top + 1, h)
        return PixelRect(left, top, right, bottom)
    }

    /** 大きさは変えずに dx, dy だけ動かす。画像の外には出ない */
    fun moved(dx: Double, dy: Double) =
        copy(x = (x + dx).coerceIn(0.0, maxOf(1 - width, 0.0)), y = (y + dy).coerceIn(0.0, maxOf(1 - height, 0.0)))

    /** 角を dx, dy だけ動かす */
    fun resized(dx: Double, dy: Double, left: Boolean, top: Boolean): CropRect {
        var x0 = x
        var y0 = y
        var x1 = x + width
        var y1 = y + height
        if (left) x0 = minOf(maxOf(x0 + dx, 0.0), x1 - MINIMUM) else x1 = maxOf(minOf(x1 + dx, 1.0), x0 + MINIMUM)
        if (top) y0 = minOf(maxOf(y0 + dy, 0.0), y1 - MINIMUM) else y1 = maxOf(minOf(y1 + dy, 1.0), y0 + MINIMUM)
        return CropRect(x0, y0, x1 - x0, y1 - y0)
    }

    companion object {
        val FULL = CropRect(0.0, 0.0, 1.0, 1.0)
        private const val MINIMUM = 0.08

        /** 縦横比(幅 ÷ 高さ)に合う、いちばん大きな範囲を中央に置く */
        fun centered(ratio: Double, imageWidth: Int, imageHeight: Int): CropRect {
            val r = ratio * imageHeight / imageWidth // 割合どうしの比に直す
            val w = minOf(1.0, r)
            val h = minOf(1.0, 1 / r)
            return CropRect((1 - w) / 2, (1 - h) / 2, w, h)
        }
    }
}

/** 画像の中の 1 点(割合、左上原点) */
data class Spot(val x: Double, val y: Double)

/** right, bottom は含まない */
data class PixelRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
}
