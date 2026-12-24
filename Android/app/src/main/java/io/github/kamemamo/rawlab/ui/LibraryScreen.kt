package io.github.kamemamo.rawlab.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kamemamo.rawlab.PhotoLibrary
import io.github.kamemamo.rawlab.R
import io.github.kamemamo.rawlab.RawItem
import io.github.kamemamo.rawlab.decoder.RawException
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 取り込んだ RAW の一覧 */
@Composable
fun LibraryScreen(library: PhotoLibrary, importing: Boolean, onImport: (List<Uri>) -> Unit, onOpen: (RawItem) -> Unit) {
    val photos = rememberLauncherForActivityResult(PickMultipleVisualMedia(50)) { if (it.isNotEmpty()) onImport(it) }
    val files = rememberLauncherForActivityResult(OpenMultipleDocuments()) { if (it.isNotEmpty()) onImport(it) }
    val pickPhotos = { photos.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
    // DNG は画像として扱われない端末もあるので、種類で絞らない
    val pickFiles = { files.launch(arrayOf("*/*")) }
    var deleting by remember { mutableStateOf<RawItem?>(null) }

    Box(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
        Column {
            Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                AboutMenu()
                Text("RawLab", Modifier.weight(1f), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center)
                var open by remember { mutableStateOf(false) }
                Box {
                    IconButton({ open = true }, Modifier.semantics { contentDescription = "写真を開く" }, enabled = !importing) {
                        Icon(R.drawable.ic_add, 24.dp, Color.Yellow)
                    }
                    DropdownMenu(open, { open = false }) {
                        DropdownMenuItem({ Text("「写真」から選ぶ") }, { open = false; pickPhotos() })
                        DropdownMenuItem({ Text("「ファイル」から選ぶ") }, { open = false; pickFiles() })
                    }
                }
            }
            if (library.items.isEmpty()) {
                Empty(!importing, pickPhotos, pickFiles)
            } else {
                LazyVerticalGrid(
                    GridCells.Adaptive(96.dp), Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(3.dp), verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    items(library.items, key = { it.id }) { item ->
                        Thumbnail(library, item, { if (!importing) onOpen(item) }, { deleting = item })
                    }
                }
            }
        }
        if (importing) {
            Column(
                Modifier.align(Alignment.Center).background(Color(0xFF2C2C2E), RoundedCornerShape(12.dp)).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(color = Color.White)
                Text("読み込み中", color = Color.White, fontSize = 14.sp)
            }
        }
    }
    deleting?.let { item ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            confirmButton = { TextButton({ deleting = null; library.delete(item) }) { Text("削除", color = Color(0xFFFF6961)) } },
            dismissButton = { TextButton({ deleting = null }) { Text("キャンセル") } },
            title = { Text("RawLab から削除しますか?") },
            text = { Text("RawLab に取り込んだ写しと編集内容が消えます。「写真」や「ファイル」にある元の RAW は残ります。") },
        )
    }
}

@Composable
private fun Empty(enabled: Boolean, pickPhotos: () -> Unit, pickFiles: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp), Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
    ) {
        Text("DNG の写真がありません", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        Text("DNG を開いて現像できます。\n元のファイルは変更しません。", color = Color.Gray, fontSize = 14.sp,
            lineHeight = 21.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        PillButton("「写真」から選ぶ", pickPhotos, enabled = enabled)
        PillButton("「ファイル」から選ぶ", pickFiles, enabled = enabled)
    }
}

@Composable
private fun AboutMenu() {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
    fun show(url: String) {
        open = false
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            // ブラウザーのない端末では何もできない
        }
    }
    Box {
        IconButton({ open = true }, Modifier.semantics { contentDescription = "RawLab について" }) { Icon(R.drawable.ic_info, 22.dp) }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text("RawLab $version") }, {}, enabled = false)
            DropdownMenuItem({ Text("プライバシーポリシー") }, { show("https://github.com/kamemamo/rawlab/blob/main/PRIVACY.md") })
            DropdownMenuItem({ Text("問い合わせ") }, { show("https://github.com/kamemamo/rawlab/issues") })
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Thumbnail(library: PhotoLibrary, item: RawItem, onOpen: () -> Unit, onDelete: () -> Unit) {
    // 編集で変わったら読み直す
    val version = library.thumbnailVersions[item.id]
    val image by produceState<ImageBitmap?>(null, item.id, version) {
        try {
            library.ensureThumbnail(item)
            value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(item.thumbnailFile.path)?.asImageBitmap() }
        } catch (_: RawException) {
        } catch (_: IOException) {
        } catch (_: OutOfMemoryError) {
            // 小さな画像がなくても、名前で選べる
        }
    }
    Box(
        Modifier.aspectRatio(1f).background(Color(0xFF1F1F1F))
            .combinedClickable(onLongClickLabel = "削除", onLongClick = onDelete, onClick = onOpen)
            .semantics { contentDescription = item.name },
        contentAlignment = Alignment.Center,
    ) {
        val shown = image
        if (shown != null) Image(shown, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(item.name, Modifier.padding(6.dp), color = Color.Gray, fontSize = 11.sp, textAlign = TextAlign.Center)
    }
}
