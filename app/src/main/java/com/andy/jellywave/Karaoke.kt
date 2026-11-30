package com.andy.jellywave

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Sing mode (karaoke): lyrics light up word by word, and the singer's voice is turned down so you can sing over
 * the song. The voice is found by where it sits in the mix: lead vocals are almost always in the middle, between
 * the left and right speakers, so the middle of the mix is turned down in the voice's range (roughly 120 Hz to
 * 9 kHz) while bass, kick drums, cymbals and anything off to the sides are left alone. Works best on studio
 * recordings; songs in mono, or with the voice panned to one side, can't be separated this way.
 */
object Karaoke {
    /** Sing mode on or off. Not saved: each listen starts with it off, like Apple Music Sing. */
    var on by mutableStateOf(false)
        private set

    /** How loud the vocals are in sing mode, 0 (gone) to 1 (as recorded). */
    var vocals by mutableStateOf(
        // The voice fully out by default (it used to leave 15% in as a guide, which sounded like the voice leaking).
        Settings.prefs.getFloat("karaoke_vocals", 0f).let { if (it == 0.15f && !Settings.prefs.getBoolean("karaoke_vocals_moved", false)) 0f else it },
    )
        private set

    /** What the audio thread uses: 1 = untouched. */
    @Volatile var level = 1f
        private set

    fun toggle() = set(!on)

    fun set(enabled: Boolean) {
        on = enabled
        apply()
    }

    fun changeVocals(v: Float) {
        vocals = v.coerceIn(0f, 1f)
        Settings.prefs.edit().putFloat("karaoke_vocals", vocals).putBoolean("karaoke_vocals_moved", true).apply()
        apply()
    }

    private fun apply() {
        level = if (on) vocals else 1f
        Eq.version++
    }
}
