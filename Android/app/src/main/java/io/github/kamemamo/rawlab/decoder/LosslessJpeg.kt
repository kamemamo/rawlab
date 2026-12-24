package io.github.kamemamo.rawlab.decoder

/**
 * ロスレス JPEG(ITU-T T.81 の SOF3)の展開。DNG の RAW 本体の多くがこの形式。
 * Native/LosslessJPEG.swift を移植したもの。1 つのタイルごとに作って使い捨てる。
 */
internal class LosslessJpeg(private val bytes: ByteArray, start: Int, private val end: Int) {
    private var pos = start

    /** 先頭 16 ビットで引くと (符号の長さ << 8 | 値) が返る */
    private class Huffman(counts: IntArray, symbols: IntArray) {
        val table = IntArray(1 shl 16)

        init {
            var code = 0
            var k = 0
            for (len in 1..16) {
                repeat(counts[len - 1]) {
                    val shift = 16 - len
                    val from = code shl shift
                    val to = from + (1 shl shift)
                    if (to > table.size) fail("ハフマン表が壊れています")
                    table.fill((len shl 8) or symbols[k], from, to)
                    code++
                    k++
                }
                code = code shl 1
            }
        }
    }

    private fun u8(): Int {
        if (pos >= end) fail("データが途中で切れています")
        return bytes[pos++].toInt() and 0xFF
    }

    private fun u16(): Int = (u8() shl 8) or u8()

    // エントロピー符号のビット列。FF 00 は FF、FF xx はマーカー
    private var buffer = 0L
    private var count = 0
    private var hitMarker = false

    private fun fill() {
        while (count <= 56) {
            var byte = 0L
            if (!hitMarker && pos < end) {
                val b = bytes[pos].toInt() and 0xFF
                if (b == 0xFF) {
                    val next = if (pos + 1 < end) bytes[pos + 1].toInt() and 0xFF else 0xD9
                    if (next == 0) {
                        byte = 0xFF
                        pos += 2
                    } else {
                        hitMarker = true // マーカーの手前で止まる(以降は 0 を詰める)
                    }
                } else {
                    byte = b.toLong()
                    pos++
                }
            }
            buffer = buffer or (byte shl (56 - count))
            count += 8
        }
    }

    /** リスタートマーカー(FF D0〜D7)を読み飛ばして、ビットの読み出しをやり直す */
    private fun skipRestart() {
        buffer = 0
        count = 0
        hitMarker = false
        while (pos + 1 < end && !(bytes[pos].toInt() and 0xFF == 0xFF && (bytes[pos + 1].toInt() and 0xFF) in 0xD0..0xD7)) pos++
        if (pos + 1 >= end) fail("リスタートマーカーが見つかりません")
        pos += 2
    }

    /**
     * 展開して、out の (x0, y0) から幅 width・高さ height の範囲に、stride 幅の行として書き込む。
     * サンプルは wrap 個ごとに次の行へ折り返す(タイルの幅)。範囲の外に出るサンプルは捨てる
     */
    fun decode(out: ShortArray, stride: Int, x0: Int, y0: Int, width: Int, height: Int, wrap: Int) {
        if (u16() != 0xFFD8) fail("SOI がありません")
        val tables = arrayOfNulls<Huffman>(4)
        var precision = 0
        var jpegHeight = 0
        var jpegWidth = 0
        var ids = IntArray(0)
        var restart = 0
        val huff = ArrayList<IntArray>()
        var predictor = 1
        var pointTransform = 0
        // SOS までのマーカーを読む
        while (true) {
            var marker = u8()
            if (marker != 0xFF) fail("マーカーがありません")
            while (marker == 0xFF) marker = u8()
            val length = u16()
            val segmentEnd = pos + length - 2
            if (segmentEnd > end) fail("セグメントが途中で切れています")
            when (marker) {
                0xC4 -> while (pos < segmentEnd) { // DHT
                    val info = u8()
                    val id = info and 15
                    if (info shr 4 != 0 || id >= 4) fail("想定外のハフマン表($info)")
                    val counts = IntArray(16) { u8() }
                    tables[id] = Huffman(counts, IntArray(counts.sum()) { u8() })
                }
                0xC3 -> { // SOF3(ロスレス)
                    precision = u8()
                    jpegHeight = u16()
                    jpegWidth = u16()
                    ids = IntArray(u8()) {
                        val id = u8()
                        val sampling = u8()
                        u8()
                        if (sampling != 0x11) fail("間引きのある成分には未対応")
                        id
                    }
                }
                0xC0, 0xC1, 0xC2, 0xC5, 0xC6, 0xC7, 0xC9, 0xCA, 0xCB, 0xCD, 0xCE, 0xCF ->
                    fail("ロスレス(SOF3)以外の JPEG(0xFF${marker.toString(16).uppercase()})")
                0xDD -> restart = u16() // DRI
                0xDA -> { // SOS
                    val n = u8()
                    if (n != ids.size) fail("成分の数が SOF と合いません")
                    repeat(n) {
                        val id = u8()
                        val t = u8() shr 4
                        val table = tables.getOrNull(t)
                        if (id !in ids || table == null) fail("ハフマン表が見つかりません")
                        huff += table.table
                    }
                    predictor = u8()
                    u8()
                    pointTransform = u8() and 15
                }
            }
            pos = segmentEnd
            if (marker == 0xDA) break
        }
        val comps = ids.size
        if (comps == 0 || jpegWidth <= 0 || jpegHeight <= 0 || precision !in 2..16 || predictor !in 1..7 ||
            pointTransform >= precision
        ) fail("SOF / SOS の値が想定外です")
        if (restart > 0 && restart % jpegWidth != 0) fail("行の途中で区切られるリスタートには未対応")

        val rowSamples = jpegWidth * comps
        val initial = 1 shl (precision - pointTransform - 1)
        val mask = (1 shl precision) - 1
        // 1 つ前の行と今の行(成分は交互に並ぶ)
        var previous = IntArray(rowSamples)
        var current = IntArray(rowSamples)
        var tx = 0 // 書き込み先(折り返したあと)
        var ty = 0
        var bad = false
        for (row in 0 until jpegHeight) {
            val restartHere = restart > 0 && row > 0 && (row.toLong() * jpegWidth) % restart == 0L
            if (restartHere) skipRestart()
            // 先頭の行(リスタートの直後を含む)は上の行がないので、左だけで予測する
            val firstLine = row == 0 || restartHere
            var c = 0
            for (i in 0 until rowSamples) {
                fill()
                val entry = huff[c][(buffer ushr 48).toInt()]
                if (++c == comps) c = 0
                val codeLength = entry shr 8
                if (codeLength == 0) bad = true
                buffer = buffer shl codeLength
                count -= codeLength
                val len = entry and 0xFF
                var diff = 0
                if (len == 16) {
                    diff = -32768
                } else if (len > 16) {
                    fail("差分のビット数が想定外です")
                } else if (len > 0) {
                    diff = (buffer ushr (64 - len)).toInt()
                    buffer = buffer shl len
                    count -= len
                    if (diff and (1 shl (len - 1)) == 0) diff -= (1 shl len) - 1
                }
                val pred = if (firstLine) {
                    if (i < comps) initial else current[i - comps]
                } else if (i < comps) {
                    previous[i]
                } else {
                    val a = current[i - comps]
                    val b = previous[i]
                    val d = previous[i - comps]
                    when (predictor) {
                        1 -> a
                        2 -> b
                        3 -> d
                        4 -> a + b - d
                        5 -> a + ((b - d) shr 1)
                        6 -> b + ((a - d) shr 1)
                        else -> (a + b) shr 1
                    }
                }
                val value = (pred + diff) and 0xFFFF
                if (value > mask) bad = true
                current[i] = value
                if (tx < width && ty < height) out[(y0 + ty) * stride + x0 + tx] = (value shl pointTransform).toShort()
                if (++tx == wrap) {
                    tx = 0
                    ty++
                }
            }
            val swap = previous
            previous = current
            current = swap
        }
        if (bad) fail("値が範囲を超えました(データが壊れている可能性)")
    }

    private companion object {
        fun fail(message: String): Nothing = throw RawException("ロスレス JPEG を展開できません: $message")
    }
}
