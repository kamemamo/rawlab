package io.github.kamemamo.rawlab.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun Icon(@DrawableRes id: Int, size: Dp, tint: Color = Color.White, modifier: Modifier = Modifier) =
    Image(painterResource(id), null, modifier.size(size), colorFilter = ColorFilter.tint(tint))

/** 丸い地のボタン */
@Composable
fun PillButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, highlighted: Boolean = false,
    /** 狭い所に置く小さいもの */
    compact: Boolean = false,
) {
    Text(
        text,
        color = if (highlighted) Color.Black else Color.White,
        fontSize = if (compact) 12.sp else 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
        lineHeight = if (compact) 16.sp else TextUnit.Unspecified, textAlign = TextAlign.Center,
        modifier = modifier
            .alpha(if (enabled) 1f else 0.4f)
            .clip(RoundedCornerShape(50))
            .background(if (highlighted) Color.Yellow else Color.White.copy(alpha = 0.15f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = if (compact) 6.dp else 12.dp, vertical = if (compact) 5.dp else 6.dp),
    )
}

/** 輪の内側の角に置くボタン */
@Composable
fun CornerButton(
    title: String, @DrawableRes icon: Int, size: Dp, shape: Shape, modifier: Modifier = Modifier,
    enabled: Boolean = true, onClick: () -> Unit,
) {
    Box(
        modifier.size(size).alpha(if (enabled) 1f else 0.4f).clip(shape).background(Color.White.copy(alpha = 0.12f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = title },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, 20.dp) }
}

@Composable
fun MessageDialog(title: String, message: String, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClose) { Text("OK") } },
        title = { Text(title) }, text = { Text(message) },
    )
}
