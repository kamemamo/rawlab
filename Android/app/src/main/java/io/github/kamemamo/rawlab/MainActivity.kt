package io.github.kamemamo.rawlab

import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.core.content.IntentCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import io.github.kamemamo.rawlab.decoder.RawException
import io.github.kamemamo.rawlab.ui.EditorScreen
import io.github.kamemamo.rawlab.ui.LibraryScreen
import io.github.kamemamo.rawlab.ui.MessageDialog
import java.io.IOException
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var library: PhotoLibrary
    private var editing by mutableStateOf<RawItem?>(null)
    private var importing by mutableStateOf(false)
    private var importError by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        library = (application as RawLabApplication).library
        window.colorMode = ActivityInfo.COLOR_MODE_WIDE_COLOR_GAMUT
        WindowCompat.setDecorFitsSystemWindows(window, false)
        lifecycleScope.launch {
            library.reload()
            // 画面を作り直したときは、受け取ったファイルをもう一度取り込まない
            if (savedInstanceState == null) receive(intent)
        }
        val colors = darkColorScheme(
            primary = Color.Yellow, onPrimary = Color.Black,
            // メニューや確認の画面に、黄色を混ぜない
            surface = Color(0xFF2C2C2E), surfaceTint = Color(0xFF2C2C2E),
        )
        setContent {
            MaterialTheme(colorScheme = colors) {
                val item = editing
                LaunchedEffect(item != null) { showStatusBar(item == null) }
                if (item != null) EditorScreen(item, library) { editing = null }
                else LibraryScreen(library, importing, ::importAll) { editing = it }
                importError?.let { MessageDialog("開けませんでした", it) { importError = null } }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    /** ほかのアプリの「共有」や「開く」から渡された RAW */
    private fun receive(intent: Intent) {
        val uris = when (intent.action) {
            Intent.ACTION_VIEW -> listOfNotNull(intent.data)
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE ->
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> emptyList()
        }
        // ほかのアプリから、このアプリの中のファイルを指されても開かない
        importAll(uris.filter { it.scheme == "content" && it.authority?.startsWith(packageName) != true })
    }

    /** 1 枚ずつ取り込む。開けないものがあっても残りは続け、最後にまとめて知らせる */
    private fun importAll(uris: List<Uri>) {
        if (uris.isEmpty() || importing) return
        importing = true
        lifecycleScope.launch {
            val failures = mutableListOf<String>()
            var last: RawItem? = null
            for (uri in uris) {
                try {
                    last = library.add(uri)
                } catch (e: RawException) {
                    failures += e.message ?: "DNG の写真ではありません"
                } catch (e: IOException) {
                    failures += "ファイルを読めませんでした"
                } catch (e: SecurityException) {
                    failures += "ファイルを読む許可がありません"
                } catch (e: OutOfMemoryError) {
                    failures += "メモリが足りません"
                }
            }
            importing = false
            if (uris.size == 1 && last != null) editing = last
            failures.firstOrNull()?.let {
                importError = if (uris.size == 1) it else "${uris.size} 枚のうち ${failures.size} 枚を開けませんでした。\n$it"
            }
        }
    }

    private fun showStatusBar(visible: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (visible) controller.show(WindowInsetsCompat.Type.statusBars())
        else controller.hide(WindowInsetsCompat.Type.statusBars())
    }
}
