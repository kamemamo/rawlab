package io.github.kamemamo.rawlab.decoder

import java.util.stream.IntStream

/** 0 until count を、CPU のコアに分けて同時に処理する */
internal inline fun parallel(count: Int, crossinline body: (Int) -> Unit) {
    IntStream.range(0, count).parallel().forEach { body(it) }
}
