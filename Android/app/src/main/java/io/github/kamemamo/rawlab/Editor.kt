package io.github.kamemamo.rawlab

import android.content.Context
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.kamemamo.rawlab.decoder.LinearImage
import io.github.kamemamo.rawlab.decoder.NativeDecoder
import io.github.kamemamo.rawlab.decoder.RawException
import io.github.kamemamo.rawlab.decoder.RawMetadata
import io.github.kamemamo.rawlab.develop.Adjustments
import io.github.kamemamo.rawlab.develop.CropRect
import io.github.kamemamo.rawlab.develop.CurvePoint
import io.github.kamemamo.rawlab.develop.GraySample
import io.github.kamemamo.rawlab.develop.Histogram
import io.github.kamemamo.rawlab.develop.Spot
import io.github.kamemamo.rawlab.develop.ToneCurve
import java.io.IOException
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 1 枚の現像。調整を動かしている間は小さい画像で描き、手を止めたら細かく描き直す。
 * 保存するときだけ全画素で現像する(メモリを使いすぎないため)
 *
 * @param scope 画面と同じ間だけ続くもの
 */
class Editor(
    private val context: Context,
    private val library: PhotoLibrary,
    val item: RawItem,
    private val scope: CoroutineScope,
) {
    var preview by mutableStateOf<Picture?>(null)
        private set
    /** 調整する前(切り抜きだけをかけたもの) */
    var original by mutableStateOf<Picture?>(null)
        private set
    var metadata by mutableStateOf<RawMetadata?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var saving by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
    /** 少しのあいだ写真の上に出す知らせ */
    var toast by mutableStateOf<String?>(null)
        private set

    var edit by mutableStateOf(item.loadEdit() ?: Edit())
        private set

    /** トリミングの画面では切り抜く前の全体を見せる */
    var cropping by mutableStateOf(false)
        private set
    /** トリミングを始める前の範囲(キャンセルで戻す) */
    private var cropBefore: CropRect? = null

    private var large by mutableStateOf<LinearImage?>(null)
    private var small: LinearImage? = null
    private val redraw = Channel<Unit>(Channel.CONFLATED)
    private var storeJob: Job? = null
    private var changed = false
    private var closed = false

    // --- 編集 ---

    fun setAdjustments(value: Adjustments) = change(edit.copy(adjustments = value))

    fun setCrop(value: CropRect?) = change(edit.copy(crop = value?.takeUnless { it.isFull }))

    private fun change(value: Edit) {
        if (value == edit) return
        edit = value
        changed = true
        storeSoon()
        redraw.trySend(Unit)
    }

    fun beginCrop() {
        cropBefore = edit.crop
        cropping = true
        redraw.trySend(Unit)
    }

    fun endCrop(cancel: Boolean) {
        if (cancel) setCrop(cropBefore)
        cropping = false
        storeSoon()
        redraw.trySend(Unit)
    }

    // --- トーンカーブ ---

    /** カーブをかける前のヒストグラム。「カーブ」の組を選んでいる間だけ作る */
    var curveHistogram by mutableStateOf<Histogram?>(null)
        private set
    /** curveHistogram を作ったときの内容。カーブだけを動かしている間は作り直さない */
    private var curveHistogramEdit: Edit? = null
    var curving = false
        set(value) {
            if (value && !field) redraw.trySend(Unit)
            field = value
        }

    /** 左の円弧で選ぶ、カーブの上の場所(元の明るさ、0〜1) */
    private var curveCursor by mutableStateOf(0.5)

    /** 両端を補った点 */
    val curvePoints by derivedStateOf { ToneCurve.normalized(edit.adjustments.curve) }

    /** 選んでいる点の番号。点のない所を選んでいれば null */
    val curveIndex by derivedStateOf {
        curvePoints.indices.minBy { abs(curvePoints[it].x - curveCursor) }.takeIf { abs(curvePoints[it].x - curveCursor) < CURVE_GAP }
    }

    /** 選んでいる所の、元の明るさと仕上がり */
    val curveSpot by derivedStateOf {
        curveIndex?.let { curvePoints[it] }
            ?: CurvePoint(curveCursor, ToneCurve.evaluate(curvePoints, curveCursor).coerceIn(0.0, 1.0))
    }

    /** 選んでいる点を戻せるか。両端は、動かしてあるときだけ */
    val canResetCurve by derivedStateOf {
        curveIndex?.let { it in 1..<curvePoints.size - 1 || abs(curvePoints[it].y - curvePoints[it].x) > 0.001 } ?: false
    }

    fun selectCurve(x: Double) {
        curveCursor = x.coerceIn(0.0, 1.0)
        // 点のない所や両端へ移ったら「選ぶ」に戻す。円弧で通りかかった点を、続けて動かしてしまわないように
        if (!canSlideCurve) wantsCurveSlide = false
    }

    /** 左の円弧で、選んでいる点を横に動かしたいか */
    private var wantsCurveSlide by mutableStateOf(false)

    /** 横に動かせる点(両端でない点)を選んでいるか */
    val canSlideCurve by derivedStateOf { curveIndex?.let { it in 1..<curvePoints.size - 1 } ?: false }

    /** 左の円弧の働き。true なら選んでいる点を横に動かし、false なら明るさを選ぶ */
    val slidesCurve by derivedStateOf { wantsCurveSlide && canSlideCurve }

    fun toggleCurveSlide() {
        wantsCurveSlide = !slidesCurve && canSlideCurve
    }

    /** 左の円弧を回したとき */
    fun turnCurve(x: Double) = if (slidesCurve) moveCurve(curveSpot.y, x) else selectCurve(x)

    /** 選んでいる所の、左(暗い側)か右(明るい側)のとなりの点。両端の点も含む */
    fun neighborPoint(forward: Boolean): CurvePoint? {
        val x = curveSpot.x
        val others = curvePoints.filterIndexed { i, _ -> i != curveIndex }
        return if (forward) others.firstOrNull { it.x > x } else others.lastOrNull { it.x < x }
    }

    /** 選んでいる所を動かす。点がなければ、そこに足す。両端は上下だけ、途中の点はとなりの点を越えない */
    fun moveCurve(y: Double, x: Double? = null) {
        val p = curvePoints.toMutableList()
        val i = curveIndex
        if (i == null) {
            p.add(CurvePoint(curveCursor, y.coerceIn(0.0, 1.0)))
        } else {
            val to = if (x == null || i == 0 || i == p.size - 1) p[i].x
            else x.coerceIn(p[i - 1].x + CURVE_GAP, p[i + 1].x - CURVE_GAP)
            p[i] = CurvePoint(to, y.coerceIn(0.0, 1.0))
            curveCursor = to
        }
        setCurve(p)
    }

    /** 選んでいる点を消す。両端は元の高さに戻す */
    fun resetCurve() {
        val i = curveIndex ?: return
        val p = curvePoints.toMutableList()
        if (i in 1..<p.size - 1) p.removeAt(i) else p[i] = p[i].copy(y = if (i == 0) 0.0 else 1.0)
        setCurve(p)
    }

    fun setCurve(points: List<CurvePoint>) {
        setAdjustments(edit.adjustments.copy(curve = ToneCurve.simplified(points)))
        if (!canSlideCurve) wantsCurveSlide = false
    }

    // --- グレーと比べる ---

    /** タップした所(切り抜く前の画像全体での割合) */
    private var tapped by mutableStateOf<Spot?>(null)

    /** 測る所。タップしていないか、切り抜きの外に出てしまったら、見えている範囲の真ん中 */
    private val grayPoint by derivedStateOf {
        val crop = edit.crop ?: CropRect.FULL
        tapped?.takeIf { p -> crop.fromImage(p).let { it.x in 0.0..1.0 && it.y in 0.0..1.0 } } ?: crop.toImage(Spot(0.5, 0.5))
    }

    /** 見えている写真の中での、測る所の割合 */
    val grayMarker by derivedStateOf { (edit.crop ?: CropRect.FULL).fromImage(grayPoint) }

    val graySample by derivedStateOf { large?.let { GraySample.measure(it, grayPoint, edit.adjustments) } }

    var matching by mutableStateOf(false)
        private set

    fun setGrayPoint(shown: Spot) {
        tapped = (edit.crop ?: CropRect.FULL).toImage(shown)
    }

    /** 丸の所が無彩色になる色温度・色かぶりにする */
    fun matchGray() {
        val image = large ?: return
        if (matching) return
        matching = true
        val point = grayPoint
        scope.launch {
            val found = withContext(Dispatchers.Default) {
                GraySample.solve(image, point, Param.TEMPERATURE.range, Param.TINT.range)
            }
            matching = false
            // 計算の間に別の所をタップしたら使わない
            if (point != grayPoint) return@launch
            if (found == null) {
                show("明るすぎるか暗すぎて、合わせられません")
                return@launch
            }
            setAdjustments(edit.adjustments.copy(
                temperature = Param.TEMPERATURE.rounded(found.first), tint = Param.TINT.rounded(found.second),
            ))
            val result = GraySample.measure(image, point, edit.adjustments)
            show(
                if (maxOf(abs(result.warmth), abs(result.magenta)) >= GraySample.TOLERANCE) "偏りが大きく、近い所までしか合いません"
                else "グレーに合わせました"
            )
        }
    }

    // --- プレビュー ---

    /** 開いて、画面が閉じるまで描き続ける */
    suspend fun run() {
        loading = true
        try {
            // 小さい画像は、調整を動かしている間の描画と、一覧用の画像に使う
            val (a, b) = library.decoding.withLock { withContext(Dispatchers.Default) { load() } }
            large = a
            small = b
        } catch (e: RawException) {
            error = e.message
        } catch (e: IOException) {
            error = "ファイルを読めませんでした"
        } catch (e: OutOfMemoryError) {
            error = "メモリが足りません"
        } finally {
            loading = false
        }
        if (large == null) return
        if (!item.thumbnailFile.exists()) {
            changed = true
            storeSoon()
        }
        render()
    }

    private fun load(): Pair<LinearImage, LinearImage> {
        val decoder = NativeDecoder.open(item.raw.readBytes())
        val image = decoder.decode()
        metadata = decoder.metadata
        val large = LinearImage.reduce(image.rows(half = true), image.orientation, LARGE)
        return large to LinearImage.reduce(large, 1, SMALL)
    }

    /** いま画面に出す内容。トリミング中は全体を見せる */
    private fun shown() = if (cropping) edit.copy(crop = null) else edit

    private suspend fun render() {
        val large = large ?: return
        val small = small ?: return
        var originalCrop: CropRect? = null
        while (true) {
            val now = shown()
            preview = withContext(Dispatchers.Default) { Renderer.preview(small, now) }
            val uncurved = now.copy(adjustments = now.adjustments.copy(curve = emptyList()))
            if (curving && uncurved != curveHistogramEdit) {
                curveHistogram = withContext(Dispatchers.Default) { Renderer.preview(small, uncurved).histogram }
                curveHistogramEdit = uncurved
            }
            if (withTimeoutOrNull(SETTLE_MILLIS) { redraw.receive() } != null) continue
            preview = withContext(Dispatchers.Default) { Renderer.preview(large, now) }
            if (original == null || originalCrop != now.crop) {
                original = withContext(Dispatchers.Default) { Renderer.preview(large, Edit(crop = now.crop)) }
                originalCrop = now.crop
            }
            redraw.receive()
        }
    }

    private fun show(text: String) {
        if (closed) {
            Toast.makeText(context, text, Toast.LENGTH_LONG).show()
            return
        }
        toast = text
        scope.launch {
            delay(2500)
            if (toast == text) toast = null
        }
    }

    // --- 残す ---

    /** 手を止めて少したったら残す(途中でアプリが終わっても調整を失わないように) */
    private fun storeSoon() {
        storeJob?.cancel()
        storeJob = scope.launch {
            delay(1000)
            // トリミングの途中はキャンセルできるので、終わってから残す
            if (!cropping) store()
        }
    }

    /** 編集内容と、一覧用の小さな画像を残す */
    fun store() {
        if (!changed) return
        changed = false
        val edit = if (cropping) edit.copy(crop = cropBefore) else edit
        val image = small
        library.scope.launch {
            try {
                withContext(library.writing) {
                    // 一覧で消したあとなら、何もしない
                    if (!item.folder.exists()) return@withContext
                    item.save(edit)
                    if (image != null) {
                        val full = Renderer.preview(image, edit).bitmap
                        val k = minOf(PhotoLibrary.THUMBNAIL_SIZE / maxOf(full.width, full.height).toFloat(), 1f)
                        item.saveThumbnail(Bitmap.createScaledBitmap(
                            full, maxOf((full.width * k).toInt(), 1), maxOf((full.height * k).toInt(), 1), true))
                    }
                }
                library.thumbnailChanged(item)
            } catch (e: IOException) {
                changed = true
                show("編集内容を保存できませんでした")
            }
        }
    }

    fun close() {
        store()
        closed = true
    }

    /** 全画素で現像して、「写真」に足す。画面を離れても続ける */
    fun export() {
        if (saving) return
        saving = true
        store()
        val edit = edit
        library.scope.launch {
            val problem = try {
                library.decoding.withLock { withContext(Dispatchers.Default) { Exporter.export(context, item, edit) } }
                null
            } catch (e: RawException) {
                e.message
            } catch (e: IOException) {
                "写真を書き込めませんでした。空き容量を確かめてください"
            } catch (e: OutOfMemoryError) {
                "メモリが足りません"
            } catch (e: RuntimeException) {
                // 「写真」の側が断ったとき
                "写真を保存できませんでした(${e.javaClass.simpleName})"
            }
            saving = false
            when {
                problem == null -> show("「写真」に保存しました")
                closed -> show("保存できませんでした: $problem")
                else -> error = problem
            }
        }
    }

    private companion object {
        /** 画像の長辺。iPhone 版のプレビューと同じ大きさと、動かしている間の大きさ */
        const val LARGE = 2400
        const val SMALL = 1080
        const val SETTLE_MILLIS = 200L
        /** カーブの、となりの点との最小の間隔。これより近ければ、その点を選んでいるとみなす */
        const val CURVE_GAP = 0.02
    }
}
