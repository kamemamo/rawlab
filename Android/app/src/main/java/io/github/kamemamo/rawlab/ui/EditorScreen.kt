package io.github.kamemamo.rawlab.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import io.github.kamemamo.rawlab.Editor
import io.github.kamemamo.rawlab.Param
import io.github.kamemamo.rawlab.ParamGroup
import io.github.kamemamo.rawlab.PhotoLibrary
import io.github.kamemamo.rawlab.R
import io.github.kamemamo.rawlab.RawItem
import io.github.kamemamo.rawlab.develop.Adjustments
import io.github.kamemamo.rawlab.develop.CropRect
import kotlin.math.roundToInt

// 寸法は「不便なカメラ」の Android 版の撮影画面に合わせる
/** 縦向きで、上のバーの高さ */
private val TOP_BAR = 40.dp

/** 縦向きで、円弧より上(組の切り替えと値)に使う高さ */
private val PANEL_HEADER = 78.dp

/** 縦向きで、操作パネルに最低限いる高さ。足りない画面では写真を小さくする */
private val PANEL_MIN = 206.dp

/** 編集画面。縦向きでは写真の下に、左右の円弧のダイヤルと保存のボタン。横向きでは写真の左右に置く */
@Composable
fun EditorScreen(item: RawItem, library: PhotoLibrary, onClose: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val editor = remember(item.id) { Editor(context, library, item, scope) }
    var group by remember { mutableStateOf(ParamGroup.LIGHT) }

    LaunchedEffect(editor) { editor.run() }
    LaunchedEffect(editor, group) { editor.curving = group == ParamGroup.CURVE }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(editor) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) editor.store() }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            editor.close()
        }
    }
    BackHandler { if (editor.cropping) editor.endCrop(cancel = true) else onClose() }

    // 円弧のまわりは寸法が決まっているので、文字は大きくしすぎない
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.15f))) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
            val landscape = maxWidth > maxHeight
            val ready = editor.preview != null
            val infoWidth = (maxWidth - 248.dp).coerceIn(84.dp, 116.dp)
            if (landscape) {
                val radius = (maxHeight * 0.34f).coerceIn(100.dp, 170.dp)
                val side = maxOf(radius + ARC_TOUCH_MARGIN, 122.dp)
                Photo(
                    editor, group,
                    if (editor.cropping) Modifier.fillMaxSize().padding(end = 320.dp)
                    else Modifier.align(Alignment.Center).padding(vertical = 8.dp).size(maxWidth - side * 2, maxHeight - 16.dp),
                )
                if (editor.cropping) {
                    CropControls(editor, Modifier.align(Alignment.CenterEnd).width(320.dp))
                    return@BoxWithConstraints
                }
                val column = Modifier.width(side - 8.dp).height(maxHeight - radius - 6.dp).padding(top = 8.dp)
                Column(column.align(Alignment.TopStart)) {
                    // 細い所なので 2 つずつ並べる
                    for (pair in ParamGroup.entries.chunked(2)) {
                        GroupPicker(pair, group, editor.edit.adjustments, Modifier.fillMaxWidth()) { group = it }
                        Spacer(Modifier.height(4.dp))
                    }
                    Spacer(Modifier.weight(1f))
                    LeftLabel(group, editor, Alignment.Start, Modifier.padding(start = 8.dp))
                }
                Column(column.align(Alignment.TopEnd), horizontalAlignment = Alignment.CenterHorizontally) {
                    ResetButton(editor)
                    Spacer(Modifier.height(6.dp))
                    CenterInfo(group, editor, Modifier.fillMaxWidth().padding(horizontal = 8.dp))
                    Spacer(Modifier.weight(1f))
                    SaveButton(editor)
                    Spacer(Modifier.weight(1f))
                    RightLabel(group, editor, Alignment.End, Modifier.align(Alignment.End).padding(end = 8.dp))
                }
                Corners(editor, group, radius, ready, onClose)
            } else {
                val photoHeight = minOf(maxWidth * 4 / 3, maxHeight - TOP_BAR - PANEL_MIN)
                Photo(editor, group, Modifier.padding(top = TOP_BAR).fillMaxWidth().height(photoHeight))
                if (editor.cropping) {
                    CropControls(editor, Modifier.padding(top = TOP_BAR + photoHeight).align(Alignment.TopCenter).fillMaxWidth())
                    return@BoxWithConstraints
                }
                val radius = minOf(maxWidth * 0.36f, maxHeight - TOP_BAR - photoHeight - PANEL_HEADER).coerceIn(100.dp, 170.dp)
                Row(Modifier.fillMaxWidth().height(TOP_BAR).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(item.name, Modifier.weight(1f), color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    ResetButton(editor)
                }
                GroupPicker(
                    ParamGroup.entries, group, editor.edit.adjustments,
                    Modifier.align(Alignment.TopCenter).padding(top = TOP_BAR + photoHeight + 8.dp).width(minOf(maxWidth - 8.dp, 340.dp)),
                ) { group = it }
                Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = radius + 6.dp)) {
                    LeftLabel(group, editor, Alignment.Start)
                    Spacer(Modifier.weight(1f))
                    RightLabel(group, editor, Alignment.End)
                }
                // 円弧の触れる範囲は四角く、間のボタンに重なる。ボタンが押せるように、円弧を先に置く
                Corners(editor, group, radius, ready, onClose)
                Column(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CenterInfo(group, editor, Modifier.width(infoWidth))
                    SaveButton(editor)
                }
            }
        }
    }
    editor.error?.let {
        MessageDialog("エラー", it) {
            editor.error = null
            // 開けなかったときは、見せるものがない
            if (editor.preview == null && !editor.loading) onClose()
        }
    }
}

/** 左右の下の角: 円弧のダイヤルと、その内側のボタン */
@Composable
private fun BoxScope.Corners(editor: Editor, group: ParamGroup, radius: Dp, ready: Boolean, onClose: () -> Unit) {
    val left = Modifier.align(Alignment.BottomStart)
    val right = Modifier.align(Alignment.BottomEnd)
    if (group.left == null || group.right == null) {
        // 左で直したい明るさを選ぶか点を横に動かし、右でそこを上げ下げする
        val slides = editor.slidesCurve
        CurveDial(Corner.LEFT, radius, if (slides) "点の位置" else "元の明るさ", editor.curveSpot.x, ready, left,
            if (slides) SLIDE_COLOR else Color.White, editor::turnCurve)
        CurveDial(Corner.RIGHT, radius, "仕上がり", editor.curveSpot.y, ready, right) { editor.moveCurve(it) }
    } else {
        Dial(editor, group.left, Corner.LEFT, radius, ready, left)
        Dial(editor, group.right, Corner.RIGHT, radius, ready, right)
    }
    val size = if (radius < 125.dp) 37.dp else 42.dp
    CornerButton("一覧に戻る", R.drawable.ic_grid, size, RoundedCornerShape(8.dp),
        Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 8.dp), onClick = onClose)
    CornerButton("トリミング", R.drawable.ic_crop, size, CircleShape,
        Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 8.dp), enabled = ready, onClick = editor::beginCrop)
}

@Composable
private fun Dial(editor: Editor, param: Param, corner: Corner, radius: Dp, enabled: Boolean, modifier: Modifier) {
    val value = param.get(editor.edit.adjustments)
    // 項目が変わったら、なぞっている途中の値を引き継がない
    key(param) {
        ArcDial(
            corner, radius, param.title, param.text(value), value,
            { editor.setAdjustments(param.set(editor.edit.adjustments, param.rounded(it))) },
            param.range, param.tickInterval, degreesPerTick = 5.0, modifier, enabled, snap = param.step,
            tickLabel = { i, v -> if (i % param.labelEvery == 0) param.tickText(v) else null },
            tickColor = param::tickColor,
        )
    }
}

private val LEVELS = 0.0..255.0

/** 0〜1 の明るさを、0〜255 の数字にする */
private fun level(v: Double) = "${(v * 255).roundToInt()}"

@Composable
private fun CurveDial(
    corner: Corner, radius: Dp, title: String, value: Double, enabled: Boolean, modifier: Modifier,
    color: Color = Color.White, onChange: (Double) -> Unit,
) = ArcDial(
    corner, radius, title, level(value), value * 255, { onChange(it / 255) }, LEVELS, tickInterval = 5.0, degreesPerTick = 5.0,
    modifier, enabled, snap = 1.0, tickLabel = { i, v -> if (i % 5 == 0) "${v.roundToInt()}" else null },
    tickColor = { color },
)

@Composable
private fun LeftLabel(group: ParamGroup, editor: Editor, alignment: Alignment.Horizontal, modifier: Modifier = Modifier) {
    if (group.left != null) ValueLabel(group.left, editor, alignment, modifier)
    else CurveSlideButton(editor, modifier)
}

/** カーブの左の値。押すと、左の円弧の働きを「明るさを選ぶ」と「点を横に動かす」で切り替える */
@Composable
private fun CurveSlideButton(editor: Editor, modifier: Modifier) {
    val slides = editor.slidesCurve
    val enabled = editor.canSlideCurve && editor.preview != null
    val ground = if (slides) SLIDE_COLOR else Color.White.copy(alpha = if (enabled) 0.15f else 0f)
    val ink = if (slides) Color.Black else Color.White.copy(alpha = if (enabled) 0.95f else 0.7f)
    Column(
        modifier.clickable(enabled, onClickLabel = if (slides) "明るさを選ぶ" else "点を横に動かす", role = Role.Button,
            onClick = editor::toggleCurveSlide),
    ) {
        Row(
            // 右の「仕上がり」と高さがそろうように、地は文字の外へはみ出させる
            Modifier.drawBehind {
                val out = 2.dp.toPx()
                drawRoundRect(ground, Offset(0f, -out), Size(size.width, size.height + out * 2), CornerRadius(size.height))
            }.padding(horizontal = if (enabled) 7.dp else 0.dp),
            Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
        ) {
            Text(if (slides) "点の位置" else "元の明るさ", color = ink, fontSize = 12.sp, lineHeight = 15.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
            if (enabled) Icon(R.drawable.ic_slide, 13.dp, ink)
        }
        Text(level(editor.curveSpot.x), color = if (slides) SLIDE_COLOR else Color.White, fontSize = 19.sp, lineHeight = 22.sp,
            fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun RightLabel(group: ParamGroup, editor: Editor, alignment: Alignment.Horizontal, modifier: Modifier = Modifier) {
    if (group.right != null) ValueLabel(group.right, editor, alignment, modifier)
    else ValueLabel("仕上がり", level(editor.curveSpot.y), editor.canResetCurve, alignment, modifier, editor::resetCurve)
}

/** 円弧の間に出すもの。カーブのときは、点の操作のボタン */
@Composable
private fun CenterInfo(group: ParamGroup, editor: Editor, modifier: Modifier) =
    if (group == ParamGroup.CURVE) CurveButtons(editor, modifier) else ShotInfo(editor, modifier)

/** 写真と、その上に重ねる表示 */
@Composable
private fun Photo(editor: Editor, group: ParamGroup, modifier: Modifier) {
    var showsOriginal by remember { mutableStateOf(false) }
    val comparing = group == ParamGroup.COLOR && !editor.cropping
    val prefs = LocalContext.current.let { remember { it.getSharedPreferences("settings", Context.MODE_PRIVATE) } }
    var showsHistogram by remember { mutableStateOf(prefs.getBoolean("showHistogram", true)) }
    Box(modifier.clipToBounds()) {
        val preview = editor.preview
        if (preview != null) {
            if (editor.cropping) {
                CropView(preview.bitmap, editor.edit.crop ?: CropRect.FULL, editor::setCrop)
            } else {
                val picture = (if (showsOriginal) editor.original else null) ?: preview
                ZoomableImage(
                    picture.bitmap, editor.edit.crop,
                    if (comparing) editor.grayMarker else null, if (comparing) editor::setGrayPoint else null,
                )
                CompareButton(showsOriginal, Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp)) { showsOriginal = it }
                if (comparing) GrayComparisonPanel(editor)
                // カーブのグラフにはヒストグラムも入っているので、重ねて出さない
                val curving = group == ParamGroup.CURVE
                if (curving) CurvePanel(editor)
                if (showsHistogram && !curving) HistogramView(picture.histogram, Modifier.align(Alignment.TopStart).padding(10.dp))
                if (!curving) HistogramButton(showsHistogram, Modifier.align(Alignment.TopEnd)) {
                    showsHistogram = it
                    prefs.edit().putBoolean("showHistogram", it).apply()
                }
            }
        }
        if (editor.loading) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
        editor.toast?.let {
            Text(
                it, color = Color.White, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp, start = 20.dp, end = 20.dp)
                    .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(18.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}

/** ヒストグラムを出すかどうかの切り替え */
@Composable
private fun HistogramButton(on: Boolean, modifier: Modifier, onChange: (Boolean) -> Unit) {
    // 押せる範囲は見た目より広くする
    Box(
        modifier.size(52.dp).toggleable(on, role = Role.Switch, onValueChange = onChange)
            .semantics { contentDescription = "ヒストグラム" }
            .padding(10.dp).background(Color.Black.copy(alpha = 0.5f), CircleShape),
        contentAlignment = Alignment.Center,
    ) { Icon(R.drawable.ic_histogram, 17.dp, if (on) Color.Yellow else Color.White) }
}

/** 押している間だけ、調整する前を見せる */
@Composable
private fun CompareButton(pressed: Boolean, modifier: Modifier, onPress: (Boolean) -> Unit) {
    Text(
        if (pressed) "調整前" else "押して比較",
        color = if (pressed) Color.Yellow else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(50))
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown().consume()
                    try {
                        onPress(true)
                        waitForUpOrCancellation()
                    } finally {
                        onPress(false)
                    }
                }
            }
            .semantics { contentDescription = "押している間、調整前を表示" }
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

/** 円弧に割り当てる組の切り替え。調整してある組には点を付ける */
@Composable
private fun GroupPicker(
    items: List<ParamGroup>, group: ParamGroup, adjustments: Adjustments, modifier: Modifier, onSelect: (ParamGroup) -> Unit,
) {
    Row(modifier) {
        for (item in items) {
            val chosen = item == group
            val changed = item.isChanged(adjustments)
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(50))
                    .background(if (chosen) Color.White.copy(alpha = 0.18f) else Color.Transparent)
                    .selectable(selected = chosen, role = Role.Tab) { if (!chosen) onSelect(item) }
                    .semantics { if (changed) contentDescription = "${item.title}、調整あり" }
                    .padding(vertical = 5.dp),
                Arrangement.Center, Alignment.CenterVertically,
            ) {
                Text(
                    item.title, color = if (chosen) Color.Yellow else Color.White.copy(alpha = 0.75f),
                    fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
                )
                if (changed) Box(Modifier.padding(start = 4.dp).size(4.dp).background(Color.Yellow, CircleShape))
            }
        }
    }
}

/** 円弧のそばに出す、項目名といまの値。押すとその項目だけ 0 に戻す */
@Composable
private fun ValueLabel(param: Param, editor: Editor, alignment: Alignment.Horizontal, modifier: Modifier = Modifier) {
    val value = param.get(editor.edit.adjustments)
    ValueLabel(param.title, param.text(value), value != 0.0, alignment, modifier) {
        editor.setAdjustments(param.set(editor.edit.adjustments, 0.0))
    }
}

@Composable
private fun ValueLabel(
    title: String, text: String, changed: Boolean, alignment: Alignment.Horizontal, modifier: Modifier, onReset: () -> Unit,
) {
    Column(
        modifier.clickable(enabled = changed, onClickLabel = "${title}を戻す", onClick = onReset),
        horizontalAlignment = alignment,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, lineHeight = 15.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
            if (changed) Icon(R.drawable.ic_reset, 13.dp, Color.Yellow)
        }
        Text(text, color = Color.White, fontSize = 19.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, softWrap = false)
    }
}

/** 撮ったときの設定 */
@Composable
private fun ShotInfo(editor: Editor, modifier: Modifier) {
    val m = editor.metadata ?: return
    val shutter = when {
        m.shutter <= 0 -> "--"
        m.shutter >= 1 -> "%.1fs".format(m.shutter)
        else -> "1/${(1 / m.shutter).roundToInt()}"
    }
    val aperture = when {
        m.aperture <= 0 -> "--"
        m.aperture >= 10 -> "f/%.0f".format(m.aperture)
        else -> "f/%.1f".format(m.aperture)
    }
    Column(modifier) {
        for ((title, value) in listOf("ISO" to if (m.iso > 0) "${m.iso.toInt()}" else "--", "SS" to shutter, "F値" to aperture)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), color = Color.White.copy(alpha = 0.65f), fontSize = 11.sp, lineHeight = 15.sp,
                    fontWeight = FontWeight.Medium, maxLines = 1)
                Text(value, color = Color.White, fontSize = 13.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ResetButton(editor: Editor) =
    PillButton("すべて戻す", { editor.setAdjustments(Adjustments()) }, enabled = editor.edit.adjustments != Adjustments())

/** カメラのシャッターと同じ形の、保存のボタン */
@Composable
private fun SaveButton(editor: Editor) {
    val enabled = editor.preview != null && !editor.saving && !editor.loading
    Box(
        Modifier.size(64.dp).alpha(if (enabled || editor.saving) 1f else 0.4f).border(4.dp, Color.White, CircleShape).padding(6.dp)
            .clip(CircleShape).background(Color.White)
            .clickable(enabled = enabled, role = Role.Button, onClick = editor::export)
            .semantics { contentDescription = if (editor.saving) "保存中" else "「写真」に保存" },
        contentAlignment = Alignment.Center,
    ) {
        if (editor.saving) CircularProgressIndicator(Modifier.size(26.dp), color = Color.Black, strokeWidth = 3.dp)
        else Icon(R.drawable.ic_save, 25.dp, Color.Black)
    }
}
