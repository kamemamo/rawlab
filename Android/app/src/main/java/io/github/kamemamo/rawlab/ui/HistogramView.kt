package io.github.kamemamo.rawlab.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp
import io.github.kamemamo.rawlab.develop.Histogram

/** 「不便なカメラ」の HistogramView と同じ見せ方 */
@Composable
fun HistogramView(histogram: Histogram, modifier: Modifier = Modifier) {
    Canvas(
        modifier.size(width = 140.dp, height = 70.dp)
            .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
            .padding(4.dp),
    ) {
        fun channel(values: FloatArray, color: Color) {
            val path = Path()
            val step = size.width / (values.size - 1)
            path.moveTo(0f, size.height)
            values.forEachIndexed { i, v -> path.lineTo(i * step, size.height * (1 - v)) }
            path.lineTo(size.width, size.height)
            path.close()
            // 色を足し合わせて重ねる(3 色が重なると白になる)
            drawPath(path, color.copy(alpha = 0.7f), blendMode = BlendMode.Plus)
        }
        channel(histogram.red, Color(0xFFFF3B30))
        channel(histogram.green, Color(0xFF34C759))
        channel(histogram.blue, Color(0xFF0A84FF))
    }
}
