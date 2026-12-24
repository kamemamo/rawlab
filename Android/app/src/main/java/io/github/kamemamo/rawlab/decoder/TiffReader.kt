package io.github.kamemamo.rawlab.decoder

/** RAW を読めない理由。message をそのまま画面に出す */
class RawException(message: String) : Exception(message)

/** 読めなければ null にする(タグが欠けていても、ほかの値は使えるように) */
internal inline fun <T> attempt(body: () -> T): T? = try { body() } catch (_: RawException) { null }

/**
 * TIFF(DNG の土台)の IFD を読む最小限の自前実装。
 * Mac・iPhone 版の Native/TIFFReader.swift を移植したもの。
 */
internal class TiffReader(
    val data: ByteArray,
    val littleEndian: Boolean,
) {
    companion object {
        fun open(data: ByteArray): TiffReader {
            if (data.size < 8) throw RawException("DNG の写真ではありません")
            val little = when {
                data[0].toInt() == 0x49 && data[1].toInt() == 0x49 -> true
                data[0].toInt() == 0x4D && data[1].toInt() == 0x4D -> false
                else -> throw RawException("DNG の写真ではありません")
            }
            val tiff = TiffReader(data, little)
            if (tiff.u16(2) != 42) throw RawException("DNG の写真ではありません")
            return tiff
        }
    }

    /** 最初の IFD の位置 */
    val firstIfdOffset: Int get() = attempt { u32(4).clampToInt() } ?: 0

    // 数値の読み出し(位置はファイルの先頭からの絶対位置)

    fun u8(i: Int): Int {
        if (i < 0 || i >= data.size) throw RawException("ファイルの外を指しています")
        return data[i].toInt() and 0xFF
    }

    fun u16(i: Int): Int {
        val a = u8(i)
        val b = u8(i + 1)
        return if (littleEndian) a or (b shl 8) else (a shl 8) or b
    }

    fun u32(i: Int): Long {
        val a = u16(i).toLong()
        val b = u16(i + 2).toLong()
        return if (littleEndian) a or (b shl 16) else (a shl 16) or b
    }

    class Entry(
        val type: Int,
        val count: Int,
        /** 値が置かれている位置(ファイルの先頭からの絶対位置) */
        val valueOffset: Int,
    ) {
        /** 型ごとの 1 個あたりのバイト数 */
        val unitSize: Int
            get() = when (type) {
                1, 2, 6, 7 -> 1
                3, 8 -> 2
                4, 9, 11, 13 -> 4
                5, 10, 12 -> 8
                else -> 0
            }
    }

    /** next は次の IFD の位置(0 なら終わり) */
    class Ifd(private val entries: Map<Int, Entry>, val next: Int) {
        operator fun get(tag: Int): Entry? = entries[tag]
    }

    /** offset にある IFD を読む */
    fun ifd(offset: Int): Ifd {
        val n = u16(offset)
        if (n !in 1..4095) throw RawException("IFD が読めません")
        val entries = HashMap<Int, Entry>()
        for (k in 0 until n) {
            val e = offset + 2 + k * 12
            val type = u16(e + 2)
            val count = u32(e + 4).clampToInt()
            var entry = Entry(type, count, e + 8)
            // 4 バイトに収まらない値は別の場所にある
            if (entry.unitSize.toLong() * count > 4) {
                entry = Entry(type, count, u32(e + 8).clampToInt())
            }
            entries[u16(e)] = entry
        }
        return Ifd(entries, u32(offset + 2 + n * 12).clampToInt())
    }

    /** IFD0 から「次の IFD」をたどった一覧 */
    fun chain(): List<Ifd> {
        val list = ArrayList<Ifd>()
        val seen = HashSet<Int>()
        var offset = firstIfdOffset
        while (offset > 0 && seen.add(offset) && list.size < 16) {
            val d = attempt { ifd(offset) } ?: break
            list += d
            offset = d.next
        }
        return list
    }

    /** chain と、その SubIFD(タグ 330)を合わせた一覧 */
    fun withSubIfds(chain: List<Ifd>): List<Ifd> =
        chain + chain.flatMap { d -> d[330]?.let(::ints).orEmpty().mapNotNull { attempt { ifd(it) } } }

    /** 整数の値の i 番目 */
    fun int(e: Entry, i: Int = 0): Int {
        val p = position(e, i)
        return when (e.type) {
            1, 7 -> u8(p)
            6 -> u8(p).toByte().toInt()
            3 -> u16(p)
            8 -> u16(p).toShort().toInt()
            4, 13 -> u32(p).clampToInt()
            9 -> u32(p).toInt()
            else -> real(e, i).toInt()
        }
    }

    /** 実数の値(RATIONAL なども含む)の i 番目 */
    fun real(e: Entry, i: Int = 0): Double {
        val p = position(e, i)
        return when (e.type) {
            5 -> ratio(u32(p).toDouble(), u32(p + 4).toDouble())
            10 -> ratio(u32(p).toInt().toDouble(), u32(p + 4).toInt().toDouble())
            11 -> Float.fromBits(u32(p).toInt()).toDouble()
            12 -> {
                val hi = u32(p + if (littleEndian) 4 else 0)
                val lo = u32(p + if (littleEndian) 0 else 4)
                Double.fromBits((hi shl 32) or lo)
            }
            1, 3, 4, 6, 7, 8, 9, 13 -> if (e.type == 4 || e.type == 13) u32(p).toDouble() else int(e, i).toDouble()
            else -> throw RawException("数値ではありません")
        }
    }

    private fun ratio(num: Double, den: Double) = if (den == 0.0) 0.0 else num / den

    private fun position(e: Entry, i: Int): Int {
        if (i >= e.count) throw RawException("値が足りません")
        return (e.valueOffset + i.toLong() * e.unitSize).clampToInt()
    }

    fun ints(e: Entry): List<Int> = (0 until minOf(e.count, 4096)).mapNotNull { attempt { int(e, it) } }

    fun reals(e: Entry): List<Double> = (0 until minOf(e.count, 4096)).mapNotNull { attempt { real(e, it) } }

    /** ASCII の値(末尾の NUL と空白を落とす) */
    fun string(e: Entry): String {
        val b = bytes(e) ?: return ""
        val n = b.indexOf(0).let { if (it < 0) b.size else it }
        return String(b, 0, n, Charsets.UTF_8).trim()
    }

    /** 値のバイト列そのまま */
    fun bytes(e: Entry): ByteArray? {
        val n = e.count.toLong() * e.unitSize
        if (e.valueOffset < 0 || e.valueOffset + n > data.size) return null
        return data.copyOfRange(e.valueOffset, e.valueOffset + n.toInt())
    }
}

internal fun Long.clampToInt(): Int = coerceIn(0, Int.MAX_VALUE.toLong()).toInt()

/** EXIF の撮影情報 */
data class RawExif(
    val exposureTime: Double = 0.0,
    val fNumber: Double = 0.0,
    val iso: Double = 0.0,
    val focalLength: Double = 0.0,
    val dateTimeOriginal: String? = null,
    val lensModel: String? = null,
) {
    internal companion object {
        /** EXIF IFD の基本の値を読む */
        fun read(tiff: TiffReader, ifd: TiffReader.Ifd): RawExif {
            fun real(tag: Int) = ifd[tag]?.let { attempt { tiff.real(it) } } ?: 0.0
            return RawExif(
                exposureTime = real(33434),
                fNumber = real(33437),
                iso = real(34855),
                focalLength = real(37386),
                dateTimeOriginal = ifd[36867]?.let(tiff::string),
                lensModel = ifd[42036]?.let(tiff::string),
            )
        }
    }
}
