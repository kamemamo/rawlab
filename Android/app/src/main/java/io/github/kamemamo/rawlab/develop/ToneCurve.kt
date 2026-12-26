package io.github.kamemamo.rawlab.develop

import kotlin.math.abs
import kotlin.math.sqrt

/** トーンカーブの点(sRGB ガンマの明るさ、0〜1)。横が元の明るさ、縦が仕上がり */
data class CurvePoint(val x: Double, val y: Double)

/** 点を滑らかにつなぐ(行き過ぎない単調 3 次補間 / Fritsch–Carlson)。DevelopPipeline.swift の ToneCurve と同じ計算 */
object ToneCurve {
    /** 両端 (0,0)(1,1) を補い、x 順に並べる */
    fun normalized(points: List<CurvePoint>): List<CurvePoint> {
        val p = points.sortedBy { it.x }.toMutableList()
        if (p.isEmpty() || p.first().x > 0.0001) p.add(0, CurvePoint(0.0, 0.0))
        if (p.last().x < 0.9999) p.add(CurvePoint(1.0, 1.0))
        return p
    }

    /** 点のない直線なら空にする(調整していないのと同じにする) */
    fun simplified(points: List<CurvePoint>): List<CurvePoint> {
        val p = normalized(points)
        return if (p.size == 2 && abs(p[0].y) < 0.001 && abs(p[1].y - 1) < 0.001) emptyList() else p
    }

    /** @param p normalized で両端を補ったもの */
    fun evaluate(p: List<CurvePoint>, x: Double): Double {
        val n = p.size
        if (n < 2) return x
        if (x <= p[0].x) return p[0].y
        if (x >= p[n - 1].x) return p[n - 1].y
        // 区間の傾き d と、各点での傾き m
        val d = DoubleArray(n - 1) { (p[it + 1].y - p[it].y) / maxOf(p[it + 1].x - p[it].x, 1e-6) }
        val m = DoubleArray(n) {
            when {
                it == 0 -> d[0]
                it == n - 1 -> d[n - 2]
                d[it - 1] * d[it] <= 0 -> 0.0
                else -> (d[it - 1] + d[it]) / 2
            }
        }
        for (i in d.indices) if (d[i] == 0.0) {
            m[i] = 0.0
            m[i + 1] = 0.0
        }
        for (i in d.indices) if (d[i] != 0.0) {
            val a = m[i] / d[i]
            val b = m[i + 1] / d[i]
            val s = a * a + b * b
            if (s > 9) {
                val t = 3 / sqrt(s)
                m[i] = t * a * d[i]
                m[i + 1] = t * b * d[i]
            }
        }
        var k = 0
        while (k < n - 2 && x > p[k + 1].x) k++
        val h = p[k + 1].x - p[k].x
        val t = (x - p[k].x) / h
        val t2 = t * t
        val t3 = t2 * t
        return (2 * t3 - 3 * t2 + 1) * p[k].y + (t3 - 2 * t2 + t) * h * m[k] +
            (-2 * t3 + 3 * t2) * p[k + 1].y + (t3 - t2) * h * m[k + 1]
    }
}
