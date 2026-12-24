package io.github.kamemamo.rawlab

import io.github.kamemamo.rawlab.decoder.NativeDecoder
import io.github.kamemamo.rawlab.decoder.Orientation
import io.github.kamemamo.rawlab.decoder.RawException
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.stream.IntStream
import kotlin.math.abs

/**
 * Mac 版の自前デコーダーが書き出した値(check/mac/main.swift)と、画素ごとに比べる。Mac の Java で動かす。
 * 引数: RAW 比べる値のファイル half|full。使い方は check/compare.sh
 */
object DecoderCheck {
    @JvmStatic
    fun main(args: Array<String>) {
        val file = File(args[0])
        val start = System.nanoTime()
        val image = try {
            val decoder = NativeDecoder.open(file.readBytes())
            println("${file.name} [${args[2]}] ${decoder.metadata}")
            decoder.decode()
        } catch (e: RawException) {
            println("${file.name}: 開けません: ${e.message}")
            return
        }
        val rows = image.rows(args[2] == "half")
        val place = Orientation(image.orientation, rows.width, rows.height)
        val reference = FileChannel.open(File(args[1]).toPath()).use {
            it.map(FileChannel.MapMode.READ_ONLY, 0, it.size()).order(ByteOrder.LITTLE_ENDIAN)
        }
        val size = reference.getInt(0) to reference.getInt(4)
        check(size == place.width to place.height) { "大きさが違います: Mac $size / Android ${place.width to place.height}" }
        val lock = Any()
        var worst = 0f
        var different = 0L
        var peak = 0f
        val bands = (rows.height + 63) / 64
        IntStream.range(0, bands).parallel().forEach { band ->
            val reader = rows.reader()
            val line = FloatArray(rows.width * 3)
            var max = 0f
            var top = 0f
            var count = 0L
            for (y in band * 64 until minOf(rows.height, band * 64 + 64)) {
                reader.read(y, line)
                for (x in 0 until rows.width) {
                    val at = 8 + place.index(x, y) * 12
                    for (c in 0..2) {
                        val v = line[x * 3 + c]
                        val d = abs(v - reference.getFloat(at + c * 4))
                        if (!(d <= max)) max = d
                        if (d > 1e-5f) count++
                        if (v > top) top = v
                    }
                }
            }
            synchronized(lock) {
                if (!(max <= worst)) worst = max
                peak = maxOf(peak, top)
                different += count
            }
        }
        println("  ${place.width}×${place.height}  差の最大 $worst  1e-5 を超える値 $different 個  最大値 $peak  " +
            "${(System.nanoTime() - start) / 1_000_000} ミリ秒")
        check(worst <= 1e-5f) { "Mac 版と値が違います" }
    }
}
