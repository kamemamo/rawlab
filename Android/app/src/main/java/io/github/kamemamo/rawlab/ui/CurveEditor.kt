package io.github.kamemamo.rawlab.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import io.github.kamemamo.rawlab.Editor
import io.github.kamemamo.rawlab.R
import io.github.kamemamo.rawlab.develop.CurvePoint
import io.github.kamemamo.rawlab.develop.Histogram
import io.github.kamemamo.rawlab.develop.ToneCurve

/** よく使う形。Mac 版・iPhone 版と同じ */
private val SHAPES = listOf(
    "弱い S 字" to listOf(CurvePoint(0.25, 0.21), CurvePoint(0.75, 0.79)),
    "強い S 字" to listOf(CurvePoint(0.25, 0.16), CurvePoint(0.75, 0.84)),
    "明るく" to listOf(CurvePoint(0.5, 0.6)),
    "暗く" to listOf(CurvePoint(0.5, 0.4)),
    "黒を締める" to listOf(CurvePoint(0.08, 0.02)),
)

/** 左の円弧で点を横に動かしている間の色。ふだんの黄色と見分ける */
val SLIDE_COLOR = Color(0xFF3CD3FE)

/** 指でつかめる広さと、端の点が枠で切れないように内側に空ける幅 */
private val REACH = 24.dp
private val INSET = 8.dp

/** トーンカーブのグラフを、写真の左右どちらかの上に置く */
@Composable
fun CurvePanel(editor: Editor) {
    SidePanel("curvePanelLeading", leadingAtFirst = true, 150.dp, Alignment.TopStart, Color.Black.copy(alpha = 0.55f)) {
        Column(Modifier.padding(horizontal = 4.dp).padding(bottom = 4.dp)) {
            it()
            CurveGraph(editor)
        }
    }
}

/** 円弧の間に置く、点の操作のボタン */
@Composable
fun CurveButtons(editor: Editor, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    Column(modifier, Arrangement.spacedBy(6.dp)) {
        Box {
            PillButton("よく使う形", { open = true }, Modifier.fillMaxWidth(), enabled = editor.preview != null, compact = true)
            DropdownMenu(open, { open = false }) {
                for ((title, shape) in SHAPES + ("直線に戻す" to emptyList())) {
                    DropdownMenuItem({ Text(title) }, {
                        open = false
                        editor.setCurve(shape)
                    })
                }
            }
        }
        // 画面が狭いか文字が大きいときは、文字が切れないように上のボタンより広げる
        Row(Modifier.wrapContentWidth(unbounded = true).height(IntrinsicSize.Min), Arrangement.spacedBy(3.dp)) {
            StepButton(editor, "左の点を選ぶ", R.drawable.ic_left, forward = false)
            PillButton("点を消す", editor::resetCurve, enabled = editor.canResetCurve, compact = true)
            StepButton(editor, "右の点を選ぶ", R.drawable.ic_right, forward = true)
        }
    }
}

/** となりの点へ移るボタン。円弧で点に合わせる手間を省く */
@Composable
private fun StepButton(editor: Editor, title: String, @DrawableRes icon: Int, forward: Boolean) {
    val point = if (editor.preview == null) null else editor.neighborPoint(forward)
    Box(
        Modifier.width(28.dp).fillMaxHeight().alpha(if (point != null) 1f else 0.4f).clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.15f))
            .clickable(enabled = point != null, role = Role.Button) { point?.let { editor.selectCurve(it.x) } }
            .semantics { contentDescription = title },
        Alignment.Center,
    ) { Icon(icon, 16.dp) }
}

/**
 * 横が元の明るさ、縦が仕上がりの明るさ。円弧のほかに、指でも触れる:
 * 触れるとその明るさを選び、なぞると点を動かす(点のない所なら足す)
 */
@Composable
private fun CurveGraph(editor: Editor) {
    Canvas(
        // 同じ操作が円弧でできるので、読み上げの説明は付けない
        Modifier.fillMaxWidth().height(136.dp).systemGestureExclusion().pointerInput(editor) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                val area = Rect(Offset.Zero, size.toSize()).deflate(INSET.toPx())
                fun distance(p: CurvePoint) = (area.at(p.x, p.y) - down.position).getDistance()
                val near = editor.curvePoints.minBy(::distance)
                editor.selectCurve(
                    if (distance(near) < REACH.toPx()) near.x else ((down.position.x - area.left) / area.width).toDouble())
                // 指で点が隠れないよう、点は指の動いた分だけ動かす
                val from = editor.curveSpot
                var moving = false
                drag(down.id) { finger ->
                    finger.consume()
                    val moved = finger.position - down.position
                    // 触れただけでは点を足さない
                    if (moved.getDistance() > 4.dp.toPx()) moving = true
                    if (moving) {
                        if (editor.curveIndex == null) editor.moveCurve(from.y)
                        editor.moveCurve(from.y - moved.y / area.height, from.x + moved.x / area.width)
                    }
                }
            }
        },
    ) { drawCurve(editor.curvePoints, editor.curveHistogram, editor.curveIndex, editor.curveSpot,
        if (editor.slidesCurve) SLIDE_COLOR else Color.Yellow) }
}

private fun Rect.at(x: Double, y: Double) = Offset(left + width * x.toFloat(), bottom - height * y.toFloat())

private fun DrawScope.drawCurve(points: List<CurvePoint>, histogram: Histogram?, selected: Int?, spot: CurvePoint, accent: Color) {
    val area = Rect(Offset.Zero, size).deflate(INSET.toPx())
    // カーブをかける前のヒストグラム
    if (histogram != null) for (values in listOf(histogram.red, histogram.green, histogram.blue)) {
        val path = Path()
        area.at(0.0, 0.0).let { path.moveTo(it.x, it.y) }
        values.forEachIndexed { i, v -> area.at(i / (values.size - 1.0), v.toDouble()).let { path.lineTo(it.x, it.y) } }
        area.at(1.0, 0.0).let { path.lineTo(it.x, it.y) }
        path.close()
        drawPath(path, Color.White.copy(alpha = 0.13f))
    }
    for (i in 1..3) {
        val k = i / 4.0
        drawLine(Color.White.copy(alpha = 0.1f), area.at(k, 0.0), area.at(k, 1.0), 1.dp.toPx())
        drawLine(Color.White.copy(alpha = 0.1f), area.at(0.0, k), area.at(1.0, k), 1.dp.toPx())
    }
    drawLine(Color.White.copy(alpha = 0.25f), area.at(0.0, 0.0), area.at(1.0, 1.0), 1.dp.toPx())
    // 選んでいる明るさ
    drawLine(accent.copy(alpha = 0.5f), area.at(spot.x, 0.0), area.at(spot.x, 1.0), 1.dp.toPx())
    val line = Path()
    for (i in 0..200) {
        val x = i / 200.0
        val c = area.at(x, ToneCurve.evaluate(points, x).coerceIn(0.0, 1.0))
        if (i == 0) line.moveTo(c.x, c.y) else line.lineTo(c.x, c.y)
    }
    drawPath(line, Color.White, style = Stroke(2.dp.toPx()))
    points.forEachIndexed { i, p -> if (i != selected) drawCircle(Color.White, 4.5.dp.toPx(), area.at(p.x, p.y)) }
    val center = area.at(spot.x, spot.y)
    if (selected != null) {
        drawCircle(accent, 6.5.dp.toPx(), center)
    } else {
        // まだ点のない所を選んでいるときは、輪で示す
        drawCircle(Color.Black.copy(alpha = 0.6f), 6.dp.toPx(), center)
        drawCircle(Color.Yellow, 6.dp.toPx(), center, style = Stroke(2.dp.toPx()))
    }
}
