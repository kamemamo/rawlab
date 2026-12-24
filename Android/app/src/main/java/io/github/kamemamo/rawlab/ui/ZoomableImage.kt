package io.github.kamemamo.rawlab.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import io.github.kamemamo.rawlab.develop.Spot
import kotlin.math.roundToInt

/**
 * 指で広げて拡大できる画像。2 回タップで拡大と全体表示を切り替える
 *
 * @param shape 写真の形が変わったとき(切り抜きなど)に変える値。拡大を全体に戻す
 * @param marker 色を比べる所(写真に対する割合)。null なら丸を出さない
 * @param onTap 1 回タップした所(写真に対する割合)
 */
@Composable
fun ZoomableImage(bitmap: Bitmap, shape: Any?, marker: Spot?, onTap: ((Spot) -> Unit)?) {
    var area by remember { mutableStateOf(Size.Zero) }
    var scale by remember(shape, area) { mutableFloatStateOf(1f) }
    // 真ん中からのずれ
    var shift by remember(shape, area) { mutableStateOf(Offset.Zero) }
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val tap by rememberUpdatedState(onTap)
    val aspect by rememberUpdatedState(bitmap.width / bitmap.height.toFloat())

    fun fitted(zoom: Float): Size {
        val w = minOf(area.width, area.height * aspect)
        return Size(w * zoom, w / aspect * zoom)
    }
    /** 写真の端が、画面の内側まで入ってこないようにする */
    fun limited(at: Offset, zoom: Float): Offset {
        val s = fitted(zoom)
        val x = maxOf((s.width - area.width) / 2, 0f)
        val y = maxOf((s.height - area.height) / 2, 0f)
        return Offset(at.x.coerceIn(-x, x), at.y.coerceIn(-y, y))
    }
    /** 指の下の所が動かないように、拡大率を変える */
    fun zoom(to: Float, around: Offset, pan: Offset) {
        val next = to.coerceIn(1f, 6f)
        val finger = around - Offset(area.width / 2, area.height / 2)
        shift = limited(finger - (finger - shift) * (next / scale) + pan, next)
        scale = next
    }
    fun frame(): Rect {
        val s = fitted(scale)
        return Rect(Offset(area.width / 2 + shift.x - s.width / 2, area.height / 2 + shift.y - s.height / 2), s)
    }

    Canvas(
        Modifier.fillMaxSize().clipToBounds().onSizeChanged { area = it.toSize() }
            .semantics { contentDescription = "写真" }
            .pointerInput(shape, area) {
                detectTransformGestures { centroid, pan, change, _ -> zoom(scale * change, centroid, pan) }
            }
            .pointerInput(shape, area) {
                detectTapGestures(
                    onDoubleTap = { if (scale > 1f) zoom(1f, it, Offset.Zero) else zoom(3f, it, Offset.Zero) },
                    onTap = { p ->
                        val f = frame()
                        if (f.contains(p)) tap?.invoke(Spot(((p.x - f.left) / f.width).toDouble(), ((p.y - f.top) / f.height).toDouble()))
                    },
                )
            },
    ) {
        val f = frame()
        if (f.width < 1f || f.height < 1f) return@Canvas
        drawImage(
            image, dstOffset = IntOffset(f.left.roundToInt(), f.top.roundToInt()),
            dstSize = IntSize(f.width.roundToInt(), f.height.roundToInt()), filterQuality = FilterQuality.Medium,
        )
        // 丸は拡大しても同じ大きさのまま、写真の同じ所に付いていく
        if (marker != null) {
            val c = Offset(f.left + marker.x.toFloat() * f.width, f.top + marker.y.toFloat() * f.height)
            drawCircle(Color.Black.copy(alpha = 0.45f), 12.dp.toPx(), c, style = Stroke(4.dp.toPx()))
            drawCircle(Color.White, 12.dp.toPx(), c, style = Stroke(2.dp.toPx()))
        }
    }
}
