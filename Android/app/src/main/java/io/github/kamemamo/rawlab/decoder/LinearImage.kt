package io.github.kamemamo.rawlab.decoder

import kotlin.math.floor

/** 向きを直す(EXIF の Orientation)。センサーの並びの (x, y) が、画面のどこに来るか */
class Orientation(private val value: Int, private val w: Int, private val h: Int) {
    private val swapped = value in 5..8
    /** 向きを直したあとの大きさ */
    val width = if (swapped) h else w
    val height = if (swapped) w else h

    /** 向きを直した画像での画素の番号(y * width + x) */
    fun index(x: Int, y: Int): Int = when (value) {
        2 -> y * width + w - 1 - x
        3 -> (h - 1 - y) * width + w - 1 - x
        4 -> (h - 1 - y) * width + x
        5 -> x * width + y
        6 -> x * width + h - 1 - y
        7 -> (w - 1 - x) * width + h - 1 - y
        8 -> (w - 1 - x) * width + y
        else -> y * width + x
    }

    companion object {
        /** 直した向きを、元に戻す向き */
        fun inverse(value: Int) = when (value) {
            6 -> 8
            8 -> 6
            else -> value
        }
    }
}

/** 縮小して向きを直した、調整をかける前の画像。リニア sRGB の R, G, B の並び */
class LinearImage(override val width: Int, override val height: Int, val rgb: FloatArray) : LinearRows {
    override fun reader() = RowReader { y, out -> rgb.copyInto(out, 0, y * width * 3, (y + 1) * width * 3) }

    companion object {
        /**
         * 長辺が maxPixel 以下になるよう、面積の平均で縮めて、向きを直す。
         * 平均はリニアのまま取る(明るい点が暗くならない)
         */
        fun reduce(rows: LinearRows, orientation: Int, maxPixel: Int): LinearImage {
            val ratio = maxOf(maxOf(rows.width, rows.height) / maxPixel.toDouble(), 1.0)
            val w = maxOf(floor(rows.width / ratio + 1e-6).toInt(), 1)
            val h = maxOf(floor(rows.height / ratio + 1e-6).toInt(), 1)
            val place = Orientation(orientation, w, h)
            val rgb = FloatArray(w * h * 3)
            val sx = rows.width / w.toDouble()
            val sy = rows.height / h.toDouble()
            val area = (1 / (sx * sy)).toFloat()
            val readers = ThreadLocal.withInitial { rows.reader() to FloatArray(rows.width * 3) }
            parallel(h) { y ->
                val (reader, line) = readers.get()!!
                val sum = FloatArray(w * 3)
                val top = y * sy
                val bottom = minOf(top + sy, rows.height.toDouble())
                var row = top.toInt()
                while (row < bottom && row < rows.height) {
                    val weightY = (minOf(bottom, row + 1.0) - maxOf(top, row.toDouble())).toFloat()
                    if (weightY > 1e-4f) {
                        reader.read(row, line)
                        for (x in 0 until w) {
                            val left = x * sx
                            val right = minOf(left + sx, rows.width.toDouble())
                            var col = left.toInt()
                            while (col < right && col < rows.width) {
                                val k = (minOf(right, col + 1.0) - maxOf(left, col.toDouble())).toFloat() * weightY
                                sum[x * 3] += line[col * 3] * k
                                sum[x * 3 + 1] += line[col * 3 + 1] * k
                                sum[x * 3 + 2] += line[col * 3 + 2] * k
                                col++
                            }
                        }
                    }
                    row++
                }
                for (x in 0 until w) {
                    val o = place.index(x, y) * 3
                    rgb[o] = sum[x * 3] * area
                    rgb[o + 1] = sum[x * 3 + 1] * area
                    rgb[o + 2] = sum[x * 3 + 2] * area
                }
            }
            return LinearImage(place.width, place.height, rgb)
        }
    }
}
