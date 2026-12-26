package io.github.kamemamo.rawlab

import androidx.compose.ui.graphics.Color
import io.github.kamemamo.rawlab.develop.Adjustments
import kotlin.math.abs
import kotlin.math.roundToInt

/** 調整できる項目。範囲・刻み・目盛りは iPhone 版(Param.swift)と同じ */
enum class Param(
    val title: String,
    val range: ClosedFloatingPointRange<Double>,
    /** 値を丸める単位 */
    val step: Double,
    /** 円弧の目盛り 1 本あたりの値 */
    val tickInterval: Double,
    /** 数字を付ける間隔(本数) */
    val labelEvery: Int,
    private val format: String,
    private val tickFormat: String,
    val get: (Adjustments) -> Double,
    val set: Adjustments.(Double) -> Adjustments,
) {
    EXPOSURE("露出", -2.5..2.5, 0.05, 0.1, 5, "%+.2f EV", "%+.1f", { it.exposure }, { copy(exposure = it) }),
    CONTRAST("コントラスト", -1.0..1.0, 0.01, 0.05, 4, "%+.2f", "%+.1f", { it.contrast }, { copy(contrast = it) }),
    /** iPhone 版は +5000 まで回せるが、+4500 を超えると補正が消えるので、効く所で止める */
    TEMPERATURE("色温度", -5000.0..4500.0, 50.0, 100.0, 5, "%+.0f K", "%+.0f", { it.temperature }, { copy(temperature = it) }),
    TINT("色かぶり", -60.0..60.0, 1.0, 2.0, 5, "%+.0f", "%+.0f", { it.tint }, { copy(tint = it) }),
    HIGHLIGHTS("ハイライト", 0.0..1.0, 0.01, 0.05, 4, "%.2f", "%.1f", { it.highlights }, { copy(highlights = it) }),
    SHADOWS("シャドウ", -1.0..1.0, 0.01, 0.05, 4, "%+.2f", "%+.1f", { it.shadows }, { copy(shadows = it) }),
    SATURATION("彩度", -1.0..1.0, 0.01, 0.05, 4, "%+.2f", "%+.1f", { it.saturation }, { copy(saturation = it) }),
    VIBRANCE("自然な彩度", -1.0..1.0, 0.01, 0.05, 4, "%+.2f", "%+.1f", { it.vibrance }, { copy(vibrance = it) });

    /** step の単位に丸め、範囲に収める */
    fun rounded(v: Double): Double {
        val r = ((v / step).roundToInt() * step).coerceIn(range)
        return if (abs(r) < step / 2) 0.0 else r
    }

    fun text(v: Double): String = format.format(v)

    /** 円弧の目盛りの数字 */
    fun tickText(v: Double): String = if (abs(v) < 1e-6) "0" else tickFormat.format(v)

    /** 色が変わる項目は、どちらへ回すかがわかるように目盛りに色を付ける */
    fun tickColor(v: Double): Color = when (this) {
        TINT -> if (v < -0.5) Color.Green else if (v > 0.5) MAGENTA else Color.White
        TEMPERATURE -> if (v < -1) Color(0xFF73B3FF) else if (v > 1) Color(0xFFFF9500) else Color.White
        else -> Color.White
    }

    companion object {
        val MAGENTA = Color(0xFFFF59FF)
    }
}

/**
 * 操作の組。左右の円弧に、1 組の項目を割り当てる。よく使うほうを、右の親指で回せる右に置く。
 * カーブだけは、円弧でグラフの上の点を動かす(left と right がない)
 */
enum class ParamGroup(val title: String, val left: Param?, val right: Param?) {
    LIGHT("明るさ", Param.CONTRAST, Param.EXPOSURE),
    COLOR("色", Param.TINT, Param.TEMPERATURE),
    TONE("階調", Param.SHADOWS, Param.HIGHLIGHTS),
    SATURATION("彩度", Param.VIBRANCE, Param.SATURATION),
    CURVE("カーブ", null, null);

    /** 調整してあるか */
    fun isChanged(a: Adjustments): Boolean =
        if (left == null || right == null) a.curve.isNotEmpty() else left.get(a) != 0.0 || right.get(a) != 0.0
}
