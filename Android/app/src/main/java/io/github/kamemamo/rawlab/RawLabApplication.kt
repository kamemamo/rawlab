package io.github.kamemamo.rawlab

import android.app.Application

class RawLabApplication : Application() {
    /** 画面を作り直しても、一覧と、残している途中の処理を保つ */
    val library by lazy { PhotoLibrary(this) }
}
