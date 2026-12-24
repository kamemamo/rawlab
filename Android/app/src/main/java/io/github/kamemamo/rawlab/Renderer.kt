package io.github.kamemamo.rawlab

import android.graphics.Bitmap
import android.graphics.ColorSpace
import io.github.kamemamo.rawlab.decoder.LinearImage
import io.github.kamemamo.rawlab.decoder.Orientation
import io.github.kamemamo.rawlab.decoder.SensorImage
import io.github.kamemamo.rawlab.decoder.parallel
import io.github.kamemamo.rawlab.develop.CropRect
import io.github.kamemamo.rawlab.develop.Developer
import io.github.kamemamo.rawlab.develop.Histogram
import java.nio.IntBuffer

/** 画面に出す写真と、そのヒストグラム */
class Picture(val bitmap: Bitmap, val histogram: Histogram)

/** 調整と切り抜きをかけて、Display P3 の Bitmap にする */
object Renderer {
    private val P3 = ColorSpace.get(ColorSpace.Named.DISPLAY_P3)

    /** 縮めてある画像から、画面用に描く */
    fun preview(image: LinearImage, edit: Edit): Picture {
        val developer = Developer(edit.adjustments)
        val area = (edit.crop ?: CropRect.FULL).pixels(image.width, image.height)
        val pixels = IntArray(area.width * area.height)
        parallel(area.height) { y ->
            developer.develop(image.rgb, ((area.top + y) * image.width + area.left) * 3, pixels, y * area.width, area.width)
        }
        // setPixels は色を sRGB とみなして変換してしまうので、中身をそのまま写す
        val bitmap = Bitmap.createBitmap(area.width, area.height, Bitmap.Config.ARGB_8888, false, P3).apply {
            copyPixelsFromBuffer(IntBuffer.wrap(pixels))
            // 縮めて表示するときに、細かい模様がちらつかないようにする
            setHasMipMap(true)
        }
        return Picture(bitmap, Histogram.of(pixels, area.width, area.height))
    }

    /**
     * 全画素で描く。メモリを節約するため、センサーの行を少しずつ現像して、
     * 向きを直した位置へじかに書き込む(切り抜きの外は計算しない)
     */
    fun full(image: SensorImage, edit: Edit): Bitmap {
        val developer = Developer(edit.adjustments)
        val rows = image.rows(half = false)
        val place = Orientation(image.orientation, rows.width, rows.height)
        val area = (edit.crop ?: CropRect.FULL).pixels(place.width, place.height)
        // 切り抜く範囲が、センサーの並びではどこか
        val back = Orientation(Orientation.inverse(image.orientation), place.width, place.height)
        val a = back.index(area.left, area.top)
        val b = back.index(area.right - 1, area.bottom - 1)
        val x0 = minOf(a % rows.width, b % rows.width)
        val x1 = maxOf(a % rows.width, b % rows.width) + 1
        val y0 = minOf(a / rows.width, b / rows.width)
        val y1 = maxOf(a / rows.width, b / rows.width) + 1

        // sRGB の Bitmap に、変換させずに書いてから、本当の色空間(P3)を付ける
        val bitmap = Bitmap.createBitmap(area.width, area.height, Bitmap.Config.ARGB_8888, false)
        val count = x1 - x0
        val readers = ThreadLocal.withInitial { rows.reader() to FloatArray(rows.width * 3) }
        parallel((y1 - y0 + BLOCK - 1) / BLOCK) { k ->
            val (reader, line) = readers.get()!!
            val from = y0 + k * BLOCK
            val to = minOf(from + BLOCK, y1)
            // この何行かが、向きを直した画像で占める範囲
            val p = place.index(x0, from)
            val q = place.index(x1 - 1, to - 1)
            val left = minOf(p % place.width, q % place.width)
            val top = minOf(p / place.width, q / place.width)
            val w = maxOf(p % place.width, q % place.width) - left + 1
            val h = maxOf(p / place.width, q / place.width) - top + 1
            val block = IntArray(w * h)
            val colors = IntArray(count)
            fun target(x: Int, y: Int) = place.index(x, y).let { (it / place.width - top) * w + it % place.width - left }
            for (y in from until to) {
                reader.read(y, line)
                developer.develop(line, x0 * 3, colors, 0, count)
                val start = target(x0, y)
                val step = if (count > 1) target(x0 + 1, y) - start else 0
                for (x in 0 until count) {
                    val c = colors[x]
                    // R, G, B の並びを、setPixels の並び(ARGB)に入れ替える
                    block[start + x * step] = (c and -0xff0100) or ((c and 0xFF) shl 16) or ((c shr 16) and 0xFF)
                }
            }
            bitmap.setPixels(block, 0, w, left - area.left, top - area.top, w, h)
        }
        bitmap.setColorSpace(P3)
        return bitmap
    }

    private const val BLOCK = 16
}
