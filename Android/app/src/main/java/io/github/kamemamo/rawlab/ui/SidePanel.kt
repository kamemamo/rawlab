package io.github.kamemamo.rawlab.ui

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.kamemamo.rawlab.R
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private val MARGIN = 6.dp

/**
 * 写真の左右どちらかに置く枠。指で左右に動かすと、離した所に近い側へ付く
 *
 * @param key 左右のどちらに置いたかを残す名前
 * @param alignment 写真の上(TopStart)と下(BottomStart)の、どちらに寄せるか
 * @param content 枠の中身。引数はつまみで、枠のいちばん上に置く
 */
@Composable
fun SidePanel(
    key: String, leadingAtFirst: Boolean, width: Dp, alignment: Alignment, color: Color,
    content: @Composable (handle: @Composable () -> Unit) -> Unit,
) {
    val prefs = LocalContext.current.let { remember { it.getSharedPreferences("settings", Context.MODE_PRIVATE) } }
    var leading by remember { mutableStateOf(prefs.getBoolean(key, leadingAtFirst)) }
    val scope = rememberCoroutineScope()
    BoxWithConstraints(Modifier.fillMaxSize().padding(MARGIN)) {
        val density = LocalDensity.current
        val travel = with(density) { (maxWidth - width).toPx() }.coerceAtLeast(0f)
        val x = remember(travel) { Animatable(if (leading) 0f else travel) }
        fun settle(left: Boolean) {
            leading = left
            prefs.edit().putBoolean(key, left).apply()
            scope.launch { x.animateTo(if (left) 0f else travel) }
        }
        Box(
            Modifier.align(alignment).offset { IntOffset(x.value.roundToInt(), 0) }.width(width)
                .background(color, RoundedCornerShape(10.dp))
                // 枠の上を押しても、下の写真には触れないようにする
                .pointerInput(Unit) { detectTapGestures {} }
                .draggable(
                    rememberDraggableState { d -> scope.launch { x.snapTo((x.value + d).coerceIn(0f, travel)) } },
                    Orientation.Horizontal,
                    // 軽くはじいたときも、その向きへ移す
                    onDragStopped = { velocity -> settle(x.value + velocity * 0.15f < travel / 2) },
                ),
        ) { content { Handle(leading) { settle(!leading) } } }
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
