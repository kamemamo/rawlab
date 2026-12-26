package io.github.kamemamo.rawlab

import io.github.kamemamo.rawlab.develop.Adjustments
import io.github.kamemamo.rawlab.develop.CurvePoint
import io.github.kamemamo.rawlab.develop.Developer
import java.io.File
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.stream.IntStream
import kotlin.math.abs

/**
 * iPhone 版の調整の結果(check/develop/main.swift)と、8bit の色で比べる。使い方は check/compare-develop.sh
 * 引数: 入力 cases.txt iPhone 版の結果
 */
object DevelopCheck {
    @JvmStatic
    fun main(args: Array<String>) {
        fun map(path: String) = FileChannel.open(File(path).toPath()).use {
            it.map(FileChannel.MapMode.READ_ONLY, 0, it.size()).order(ByteOrder.LITTLE_ENDIAN)
        }
        val input = map(args[0])
        val expected = map(args[2])
        val w = input.getInt(0)
        val h = input.getInt(4)
        val rgb = FloatArray(w * h * 3) { input.getFloat(8 + it * 4) }
        val out = IntArray(w * h)
        println("  平均の差  99.9% の差  最大の差  時間   調整(8bit の段階。0〜255)")
        File(args[1]).readLines().filter { it.isNotBlank() && !it.startsWith("#") }.forEachIndexed { n, line ->
            val fields = line.split(" ")
            val v = fields.take(8).map { it.toDouble() }
            val curve = fields.drop(8).map { p -> p.split(",").let { CurvePoint(it[0].toDouble(), it[1].toDouble()) } }
            val start = System.nanoTime()
            val developer = Developer(Adjustments(v[0], v[1], v[2], v[3], v[4], v[5], v[6], v[7], curve))
            IntStream.range(0, h).parallel().forEach { developer.develop(rgb, it * w * 3, out, it * w, w) }
            val millis = (System.nanoTime() - start) / 1_000_000
            val histogram = LongArray(256)
            var worst = 0
            var worstAt = 0
            for (i in out.indices) {
                for (c in 0..2) {
                    val mine = (out[i] shr (c * 8)) and 0xFF
                    val d = abs(mine - (expected.get((n * w * h + i) * 4 + c).toInt() and 0xFF))
                    histogram[d]++
                    if (d > worst) {
                        worst = d
                        worstAt = i
                    }
                }
            }
            val total = histogram.sum()
            val mean = histogram.withIndex().sumOf { it.index * it.value.toDouble() } / total
            var seen = 0L
            val p999 = histogram.indices.first { seen += histogram[it]; seen >= total * 0.999 }
            val e = (n * w * h + worstAt) * 4
            println("  %7.3f %8d %10d %6dms   %s   最大の所: 入力 %s → iPhone %s / Android %s".format(
                mean, p999, worst, millis, line,
                (0..2).joinToString(",") { "%.3f".format(rgb[worstAt * 3 + it]) },
                (0..2).joinToString(",") { (expected.get(e + it).toInt() and 0xFF).toString() },
                (0..2).joinToString(",") { ((out[worstAt] shr (it * 8)) and 0xFF).toString() }))
        }
    }
}
