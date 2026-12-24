package io.github.kamemamo.rawlab.ui

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kamemamo.rawlab.Editor
import io.github.kamemamo.rawlab.Param
import io.github.kamemamo.rawlab.R
import io.github.kamemamo.rawlab.develop.GraySample
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private val WIDTH = 120.dp
private val MARGIN = 6.dp
private val Correct = Color(0xFF34C759)

/**
 * 比較の枠を写真の左右どちらかの下に置く。指で左右に動かすと、離した所に近い側へ付く。
 * 枠そのものは「不便なカメラ」の GrayComparison.kt と同じ見せ方
 */
@Composable
fun GrayComparisonPanel(editor: Editor) {
    val prefs = LocalContext.current.let { remember { it.getSharedPreferences("settings", Context.MODE_PRIVATE) } }
    var leading by remember { mutableStateOf(prefs.getBoolean("grayPanelLeading", false)) }
    val scope = rememberCoroutineScope()
    BoxWithConstraints(Modifier.fillMaxSize().padding(MARGIN)) {
        val density = LocalDensity.current
        val travel = with(density) { (maxWidth - WIDTH).toPx() }.coerceAtLeast(0f)
        val x = remember(travel) { Animatable(if (leading) 0f else travel) }
        fun settle(left: Boolean) {
            leading = left
            prefs.edit().putBoolean("grayPanelLeading", left).apply()
            scope.launch { x.animateTo(if (left) 0f else travel) }
        }
        Column(
            Modifier.align(Alignment.BottomStart).offset { IntOffset(x.value.roundToInt(), 0) }.width(WIDTH)
                .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                // 枠の上を押しても、比べる点が動かないようにする
                .pointerInput(Unit) { detectTapGestures {} }
                .draggable(
                    rememberDraggableState { d -> scope.launch { x.snapTo((x.value + d).coerceIn(0f, travel)) } },
                    Orientation.Horizontal,
                    // 軽くはじいたときも、その向きへ移す
                    onDragStopped = { velocity -> settle(x.value + velocity * 0.15f < travel / 2) },
                )
                .padding(horizontal = 8.dp).padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Handle(leading) { settle(!leading) }
            Comparison(editor.graySample, editor.matching, editor::matchGray)
        }
    }
}

/** つまみ。枠ごと指で動かせることの目印で、押しても反対側へ移る */
@Composable
private fun Handle(leading: Boolean, onClick: () -> Unit) {
    val color = Color.White.copy(alpha = 0.7f)
    Row(
        Modifier.fillMaxWidth().height(26.dp).clickable(onClick = onClick)
            .semantics { contentDescription = if (leading) "枠を右へ動かす" else "枠を左へ動かす" },
        Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        Icon(R.drawable.ic_left, 12.dp, color.copy(alpha = if (leading) 0.2f else 0.7f))
        Box(Modifier.size(26.dp, 4.dp).background(color, RoundedCornerShape(50)))
        Icon(R.drawable.ic_right, 12.dp, color.copy(alpha = if (leading) 0.7f else 0.2f))
    }
}

/** 写った色と、同じ明るさのグレーを並べて比べる */
@Composable
private fun Comparison(sample: GraySample?, matching: Boolean, onMatch: () -> Unit) {
    val usable = sample != null && sample.problem == null
    Chips(sample)
    // 比べられないときの理由
    val problem = when (sample?.problem) {
        GraySample.Problem.TOO_BRIGHT -> "明るすぎて\n比べられません"
        GraySample.Problem.TOO_DARK -> "暗すぎて\n比べられません"
        null -> null
    }
    if (problem != null) {
        Box(Modifier.fillMaxWidth().height(55.dp), contentAlignment = Alignment.Center) {
            Text(problem, color = Color.White, fontSize = 11.sp, lineHeight = 15.sp,
                fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        }
    } else {
        CastBar(sample?.warmth, "青", Color(0xFF0A84FF), "黄", Color.Yellow)
        CastBar(sample?.magenta, "緑", Color.Green, "マゼンタ", Param.MAGENTA)
    }
    val enabled = usable && !matching
    Box(
        Modifier.fillMaxWidth().height(32.dp).alpha(if (enabled) 1f else 0.4f).clip(RoundedCornerShape(6.dp))
            .background(Color.White.copy(alpha = 0.18f))
            .clickable(enabled = enabled, onClickLabel = "丸の所がグレーになるように、色温度と色かぶりを決める", onClick = onMatch),
        contentAlignment = Alignment.Center,
    ) {
        Text("合わせる", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** 境目で見比べられるように、すき間を空けずに並べる */
@Composable
private fun Chips(sample: GraySample?) {
    val empty = Color.White.copy(alpha = 0.15f)
    val c = sample?.chips
    fun linear(r: Float, g: Float, b: Float) =
        Color(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f), 1f, ColorSpaces.LinearSrgb)
    Column(
        Modifier.clearAndSetSemantics { contentDescription = description(sample) },
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(6.dp))) {
            Box(Modifier.weight(1f).fillMaxHeight().background(if (c != null) linear(c[0], c[1], c[2]) else empty))
            Box(Modifier.weight(1f).fillMaxHeight().background(if (c != null) linear(c[3], c[3], c[3]) else empty))
        }
        Row(Modifier.fillMaxWidth()) {
            for (name in listOf("写った色", "グレー")) {
                Text(name, Modifier.weight(1f), color = Color.White.copy(alpha = 0.8f), fontSize = 10.sp,
                    lineHeight = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            }
        }
    }
}

private fun description(sample: GraySample?): String {
    if (sample == null || sample.problem != null) return "写った色とグレーの比較"
    val parts = buildList {
        if (abs(sample.warmth) >= GraySample.TOLERANCE) add(if (sample.warmth > 0) "黄に寄り" else "青に寄り")
        if (abs(sample.magenta) >= GraySample.TOLERANCE) add(if (sample.magenta > 0) "マゼンタに寄り" else "緑に寄り")
    }
    return "写った色はグレーと比べて " + if (parts.isEmpty()) "偏りなし" else parts.joinToString("、")
}

/** 色の偏りを左右の位置で出すバー(端が 1 段)。真ん中なら偏りなし(緑の印になる) */
@Composable
private fun CastBar(value: Float?, low: String, lowColor: Color, high: String, highColor: Color) {
    Column(Modifier.clearAndSetSemantics {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Canvas(Modifier.fillMaxWidth().height(9.dp)) {
            val bar = 4.dp.toPx()
            drawRoundRect(
                Brush.horizontalGradient(listOf(lowColor, Color.Gray, highColor)),
                topLeft = Offset(0f, (size.height - bar) / 2), size = Size(size.width, bar),
                cornerRadius = CornerRadius(bar / 2), alpha = 0.8f,
            )
            drawLine(Color.White.copy(alpha = 0.7f), Offset(center.x, 0f), Offset(center.x, size.height), 1.dp.toPx())
            if (value != null) {
                val radius = size.height / 2
                val spot = Offset(center.x + value.coerceIn(-1f, 1f) * (size.width / 2 - radius), center.y)
                drawCircle(if (abs(value) < GraySample.TOLERANCE) Correct else Color.White, radius, spot)
                drawCircle(Color.Black.copy(alpha = 0.5f), radius, spot, style = Stroke(1.dp.toPx()))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Text(low, color = Color.White.copy(alpha = 0.8f), fontSize = 9.sp, lineHeight = 11.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text(high, color = Color.White.copy(alpha = 0.8f), fontSize = 9.sp, lineHeight = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
