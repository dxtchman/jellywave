package com.andy.jellywave

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Skipping should show the next song at once: its cover (at the sizes the player and the mini player use), its
 * colors, waveform, quality label and, for the very next one, its lyrics. So whenever the song or the queue
 * changes, the songs around it (the next two and the one before) get all of that ready in the background, one at
 * a time, after a moment so the song that just started goes first.
 */
object Upcoming {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var last = ""

    /** Called whenever the player's state syncs; does something only when the song or the queue changed. */
    fun changed(key: String?, index: Int, count: Int) {
        val now = "$key|$index|$count"
        if (now == last || key == null) return
        last = now
        val songs = PlayerUi.around()
        job?.cancel()
        job = scope.launch {
            delay(500)
            for ((i, t) in songs.withIndex()) {
                val art = t.art ?: ArtLookup.urlFor(t)
                if (art != null) {
                    images(art)
                    runCatching { colors(art) }
                }
                runCatching { Quality.of(t) }
                if (Settings.waveform) runCatching { Waveforms.load(t) }
                // Lyrics only for the next song: finding them can ask your PC to time the words.
                if (i == 0) runCatching { Lyrics.load(t) }
            }
        }
    }

    /** Into the image cache (memory and disk), whole, so the player's and the player bar's requests are hits. */
    private fun images(art: String) {
        val ctx = coil3.PlatformContext.INSTANCE
        val loader = coil3.SingletonImageLoader.get(ctx)
        for (size in intArrayOf(1000, 300)) {
            val model = Library.artModel(art, size) ?: continue
            loader.enqueue(coil3.request.ImageRequest.Builder(ctx).data(model).size(coil3.size.Size.ORIGINAL).build())
        }
    }

    private fun colors(art: String) { Library.artModel(art, 300)?.let { ArtColors.colors(it.toString()) } }
}
