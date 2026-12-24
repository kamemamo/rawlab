package io.github.kamemamo.rawlab.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.kamemamo.rawlab.Editor
import io.github.kamemamo.rawlab.develop.CropRect
import kotlin.math.roundToInt

/** 切り抜く範囲を指で決める。四隅で大きさ、中で位置を動かす */
@Composable
fun CropView(bitmap: Bitmap, crop: CropRect, onChange: (CropRect) -> Unit) {
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val current by rememberUpdatedState(crop)
    val change by rememberUpdatedState(onChange)
    val aspect by rememberUpdatedState(bitmap.width / bitmap.height.toFloat())

    /** 写真を置く所。角をつまめるように、まわりを空ける */
    fun photo(size: Size, inset: Float): Rect {
        val room = Size(size.width - inset * 2, size.height - inset * 2)
        val w = minOf(room.width, room.height * aspect).coerceAtLeast(1f)
        return Rect(Offset((size.width - w) / 2, (size.height - w / aspect) / 2), Size(w, w / aspect))
    }
    fun frame(p: Rect, c: CropRect) = Rect(
        Offset(p.left + c.x.toFloat() * p.width, p.top + c.y.toFloat() * p.height),
        Size(c.width.toFloat() * p.width, c.height.toFloat() * p.height),
    )

    Canvas(
        Modifier.fillMaxSize().systemGestureExclusion()
            .semantics { contentDescription = "切り抜く範囲。四隅で大きさ、中で位置を動かします" }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val p = photo(Size(size.width.toFloat(), size.height.toFloat()), 20.dp.toPx())
                    val start = current
                    val f = frame(p, start)
                    // いちばん近い角が指の届く範囲なら大きさを、そうでなく枠の中なら位置を動かす
                    val left = down.position.x < f.center.x
                    val top = down.position.y < f.center.y
                    val corner = Offset(if (left) f.left else f.right, if (top) f.top else f.bottom)
                    val resizing = (down.position - corner).getDistance() < 28.dp.toPx()
                    if (!resizing && !f.contains(down.position)) return@awaitEachGesture
                    down.consume()
                    drag(down.id) {
                        val dx = ((it.position.x - down.position.x) / p.width).toDouble()
                        val dy = ((it.position.y - down.position.y) / p.height).toDouble()
                        it.consume()
                        change(if (resizing) start.resized(dx, dy, left, top) else start.moved(dx, dy))
                    }
                }
            },
    ) {
        val p = photo(size, 20.dp.toPx())
        val f = frame(p, crop)
        drawImage(
            image, dstOffset = IntOffset(p.left.roundToInt(), p.top.roundToInt()),
            dstSize = IntSize(p.width.roundToInt(), p.height.roundToInt()), filterQuality = FilterQuality.Medium,
        )
        // 枠の外を暗くする
        val shade = Color.Black.copy(alpha = 0.6f)
        drawRect(shade, p.topLeft, Size(p.width, f.top - p.top))
        drawRect(shade, Offset(p.left, f.bottom), Size(p.width, p.bottom - f.bottom))
        drawRect(shade, Offset(p.left, f.top), Size(f.left - p.left, f.height))
        drawRect(shade, Offset(f.right, f.top), Size(p.right - f.right, f.height))
        for (i in 1..2) {
            val x = f.left + f.width * i / 3
            val y = f.top + f.height * i / 3
            drawLine(Color.White.copy(alpha = 0.4f), Offset(x, f.top), Offset(x, f.bottom), 0.5.dp.toPx())
            drawLine(Color.White.copy(alpha = 0.4f), Offset(f.left, y), Offset(f.right, y), 0.5.dp.toPx())
        }
        drawRect(Color.White, f.topLeft, f.size, style = Stroke(1.5.dp.toPx()))
        for (corner in listOf(f.topLeft, f.topRight, f.bottomLeft, f.bottomRight)) drawCircle(Color.White, 8.dp.toPx(), corner)
    }
}

private val RATIOS = listOf("1:1" to 1.0, "4:3" to 4.0 / 3, "3:2" to 3.0 / 2, "16:9" to 16.0 / 9)

/** トリミングの下の段: 縦横比のボタンと、キャンセル・完了 */
@Composable
fun CropControls(editor: Editor, modifier: Modifier = Modifier) {
    Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("全体", { editor.setCrop(null) })
            for ((name, ratio) in RATIOS) {
                PillButton(name, {
                    // 縦の写真では縦長にする
                    editor.preview?.bitmap?.let {
                        editor.setCrop(CropRect.centered(if (it.width >= it.height) ratio else 1 / ratio, it.width, it.height))
                    }
                })
            }
        }
        Row(Modifier.fillMaxWidth()) {
            TextButton({ editor.endCrop(cancel = true) }) { Text("キャンセル") }
            Spacer(Modifier.weight(1f))
            TextButton({ editor.endCrop(cancel = false) }) { Text("完了", fontWeight = FontWeight.Bold) }
        }
    }
}
