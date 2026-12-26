package io.github.kamemamo.rawlab

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.kamemamo.rawlab.decoder.LinearImage
import io.github.kamemamo.rawlab.decoder.NativeDecoder
import io.github.kamemamo.rawlab.decoder.RawException
import io.github.kamemamo.rawlab.develop.Adjustments
import io.github.kamemamo.rawlab.develop.CropRect
import io.github.kamemamo.rawlab.develop.CurvePoint
import io.github.kamemamo.rawlab.develop.ToneCurve
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** 1 枚ぶんの編集内容。RAW とは別のファイル(edit.json)に保存する */
data class Edit(val adjustments: Adjustments = Adjustments(), val crop: CropRect? = null) {
    fun toJson(): String = JSONObject().apply {
        Param.entries.forEach { put(it.name.lowercase(), it.get(adjustments)) }
        if (adjustments.curve.isNotEmpty()) {
            put("curve", JSONArray(adjustments.curve.map { JSONArray(listOf(it.x, it.y)) }))
        }
        crop?.let {
            put("crop", JSONObject().put("x", it.x).put("y", it.y).put("width", it.width).put("height", it.height))
        }
    }.toString()

    companion object {
        fun fromJson(text: String): Edit {
            val json = JSONObject(text)
            var a = Adjustments()
            Param.entries.forEach { p ->
                val v = json.optDouble(p.name.lowercase(), 0.0)
                if (v.isFinite()) a = p.set(a, v.coerceIn(p.range))
            }
            json.optJSONArray("curve")?.let { list ->
                val points = (0 until list.length()).map { i ->
                    list.getJSONArray(i).run { CurvePoint(getDouble(0).coerceIn(0.0, 1.0), getDouble(1).coerceIn(0.0, 1.0)) }
                }
                a = a.copy(curve = ToneCurve.simplified(points))
            }
            val crop = json.optJSONObject("crop")?.run {
                CropRect(getDouble("x"), getDouble("y"), getDouble("width"), getDouble("height"))
            }
            return Edit(a, crop)
        }
    }
}

/** 取り込んだ RAW 1 枚。フォルダの中に、RAW の写し・編集内容・一覧用の小さな画像を置く */
data class RawItem(val folder: File, val raw: File) {
    val id: String get() = folder.name
    val name: String get() = raw.nameWithoutExtension
    private val editFile get() = File(folder, EDIT)
    val thumbnailFile get() = File(folder, THUMBNAIL)

    fun loadEdit(): Edit? = try {
        if (editFile.exists()) Edit.fromJson(editFile.readText()) else null
    } catch (_: IOException) {
        null
    } catch (_: JSONException) {
        null
    }

    fun save(edit: Edit) = replace(editFile) { it.write(edit.toJson().toByteArray()) }

    fun saveThumbnail(bitmap: Bitmap) = replace(thumbnailFile) { bitmap.compress(Bitmap.CompressFormat.JPEG, 80, it) }

    /** 書いている途中で終わっても、前の内容が残るように置き換える */
    private fun replace(file: File, write: (java.io.OutputStream) -> Unit) {
        val temporary = File(folder, "${file.name}.tmp")
        temporary.outputStream().use(write)
        if (!temporary.renameTo(file)) throw IOException()
    }

    companion object {
        const val EDIT = "edit.json"
        const val THUMBNAIL = "thumbnail.jpg"

        fun of(folder: File): RawItem? = folder.listFiles()
            ?.firstOrNull { it.isFile && it.name != EDIT && it.name != THUMBNAIL && !it.name.endsWith(".tmp") }
            ?.let { RawItem(folder, it) }
    }
}

/** アプリの中に取り込んだ RAW の一覧。元のファイルは写すだけで、変更しない */
@OptIn(ExperimentalCoroutinesApi::class)
class PhotoLibrary(private val context: Context) {
    var items by mutableStateOf<List<RawItem>>(emptyList())
        private set
    /** 小さな画像を作り直した回数。一覧の表示を読み直すきっかけに使う */
    val thumbnailVersions = mutableStateMapOf<String, Int>()

    /** 画面を離れても、残す・保存する処理は続ける */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    /** 編集内容は、順番どおりに 1 つずつ書く */
    val writing = Dispatchers.IO.limitedParallelism(1)
    /** 現像は大きなメモリを使うので、同時に 1 枚だけにする */
    val decoding = Mutex()

    private val root = File(context.filesDir, "photos")

    suspend fun reload() {
        items = withContext(Dispatchers.IO) {
            // 取り込みの途中で終わったもの
            root.listFiles().orEmpty().filter { it.name.endsWith(PARTIAL) }.forEach { it.deleteRecursively() }
            // フォルダの名前は取り込んだ時刻で始まる。新しい順に並べる
            root.listFiles().orEmpty().sortedByDescending { it.name }.mapNotNull(RawItem::of)
        }
    }

    /** RAW を写して一覧に足す。開けないものは、理由を付けて断る */
    suspend fun add(uri: Uri): RawItem {
        val item = withContext(Dispatchers.IO) {
            val data = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw IOException()
            NativeDecoder.open(data).unsupportedReason?.let { throw RawException(it) }
            val id = "%013d-%s".format(System.currentTimeMillis(), UUID.randomUUID().toString().take(8))
            val partial = File(root, id + PARTIAL)
            try {
                if (!partial.mkdirs()) throw IOException()
                File(partial, fileName(uri)).writeBytes(data)
                val folder = File(root, id)
                if (!partial.renameTo(folder)) throw IOException()
                RawItem.of(folder) ?: throw IOException()
            } catch (e: IOException) {
                partial.deleteRecursively()
                throw e
            }
        }
        items = listOf(item) + items
        return item
    }

    private fun fileName(uri: Uri): String {
        val name = try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        } catch (_: RuntimeException) {
            // 名前を教えてくれないアプリもある
            null
        }
        // ほかのアプリから来た名前なので、フォルダの区切りや、こちらで使う名前は避ける
        val safe = (name ?: uri.lastPathSegment ?: "").substringAfterLast('/').filter { it >= ' ' && it !in "\\:*?\"<>|" }
            .trimStart('.').takeLast(100)
        return if (safe.isBlank() || safe == RawItem.EDIT || safe == RawItem.THUMBNAIL || safe.endsWith(".tmp")) "photo.raw" else safe
    }

    fun delete(item: RawItem) {
        items = items.filter { it.id != item.id }
        thumbnailVersions.remove(item.id)
        launchWrite { item.folder.deleteRecursively() }
    }

    fun launchWrite(block: () -> Unit) {
        scope.launch(writing) { block() }
    }

    fun thumbnailChanged(item: RawItem) {
        thumbnailVersions[item.id] = (thumbnailVersions[item.id] ?: 0) + 1
    }

    /** 一覧用の小さな画像がまだなければ、現像して作る */
    suspend fun ensureThumbnail(item: RawItem) {
        if (item.thumbnailFile.exists()) return
        decoding.withLock {
            withContext(Dispatchers.Default) {
                if (item.thumbnailFile.exists()) return@withContext
                val image = NativeDecoder.open(item.raw.readBytes()).decode()
                val small = LinearImage.reduce(image.rows(half = true), image.orientation, THUMBNAIL_SIZE)
                item.saveThumbnail(Renderer.preview(small, item.loadEdit() ?: Edit()).bitmap)
            }
        }
    }

    companion object {
        const val THUMBNAIL_SIZE = 600
        private const val PARTIAL = ".partial"
    }
}
