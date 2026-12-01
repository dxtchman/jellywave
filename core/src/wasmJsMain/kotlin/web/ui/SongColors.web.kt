package com.andy.jellywave.core.ui

import coil3.toBitmap
import com.andy.jellywave.SongGradient

internal actual fun coil3.Image.songColors(): IntArray? {
    val n = 48
    val bmp = toBitmap(n, n)
    return SongGradient.of(IntArray(n * n) { bmp.getColor(it % n, it / n) })
}
