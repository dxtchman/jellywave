package com.andy.sonica

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import java.util.UUID
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** A setting that is saved to disk and also observable by Compose. */
class Pref<T>(private val key: String, private val def: T) : ReadWriteProperty<Any?, T> {
    private var state: MutableState<T>? = null

    private fun st(): MutableState<T> = state ?: mutableStateOf(read()).also { state = it }

    @Suppress("UNCHECKED_CAST")
    private fun read(): T {
        val p = Settings.prefs
        return when (def) {
            is String -> p.getString(key, def)
            is Boolean -> p.getBoolean(key, def)
            is Int -> p.getInt(key, def)
            is Float -> p.getFloat(key, def)
            is Long -> p.getLong(key, def)
            else -> def
        } as T
    }

    override fun getValue(thisRef: Any?, property: KProperty<*>): T = st().value

    override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
        st().value = value
        val e = Settings.prefs.edit()
        when (value) {
            is String -> e.putString(key, value)
            is Boolean -> e.putBoolean(key, value)
            is Int -> e.putInt(key, value)
            is Float -> e.putFloat(key, value)
            is Long -> e.putLong(key, value)
        }
        e.apply()
    }
}

object Settings {
    lateinit var prefs: SharedPreferences
        private set

    fun init(ctx: Context) {
        if (::prefs.isInitialized) return
        prefs = ctx.getSharedPreferences("sonica", Context.MODE_PRIVATE)
        if (deviceId.isEmpty()) deviceId = UUID.randomUUID().toString()
        Servers.migrate()
    }

    // Media server (the active one; see Servers for all saved ones)
    var server by Pref("server", "")
    var userName by Pref("user_name", "")
    var userId by Pref("user_id", "")
    var token by Pref("token", "")
    var deviceId by Pref("device_id", "")
    var serverName by Pref("server_name", "")
    /** The active server's kind (a [ServerKind] name), account id in [Servers], id namespace, and Plex machine id. */
    var serverKind by Pref("server_kind", "JELLYFIN")
    var serverAccount by Pref("server_account", "")
    var serverNs by Pref("server_ns", "")
    var plexMachine by Pref("plex_machine", "")
    /** The first-run setup (server type and sign-in) has been shown or skipped. */
    var setupDone by Pref("setup_done", false)
    /** 0 = original quality, otherwise the transcode bitrate in kbps. */
    var quality by Pref("quality", 0)
    /** Separate quality for mobile data. 0 = same as Wi-Fi. */
    var mobileQuality by Pref("mobile_quality", 192)
    var offline by Pref("offline", false)
    /** How many upcoming songs to save ahead of time. 0 = off. */
    var preloadCount by Pref("preload_count", 3)
    var preloadOnMobile by Pref("preload_mobile", true)
    /** Space for streamed songs kept on the phone (recent and upcoming), in MB. */
    var streamCacheMb by Pref("stream_cache_mb", 1024)
    /** Songs you play stay on this device (in [streamCacheMb]) and play without internet, like downloads. */
    var keepPlayed by Pref("keep_played", true)
    /** For you's sections in order, "-" before the hidden ones (see ui.ForYouLayout); empty for the usual. */
    var forYouLayout by Pref("for_you_layout2", "")
    /** Mix cards in the order they were dragged into on For you (mix ids), the rest after them. */
    var mixOrder by Pref("mix_order", "")

    // Library
    /** 0 all, 1 phone, 2 Jellyfin, 3 downloaded */
    var sourceFilter by Pref("source_filter", 0)
    var songSort by Pref("song_sort", 0)
    var albumSort by Pref("album_sort", 0)
    var minDurationSec by Pref("min_duration", 30)
    var homeTab by Pref("home_tab", 0)

    // Playback
    var replayGain by Pref("replay_gain", true)
    var rgPreamp by Pref("rg_preamp", 0f)
    /** Off unless you turn it on: it cuts quiet intros, fades and the gaps the DJ talks in. (A new key, so it's off again for everyone once.) */
    var skipSilence by Pref("skip_silence_v2", false)
    var speed by Pref("speed", 1f)
    var pitch by Pref("pitch", 1f)
    var resumeOnStart by Pref("resume_on_start", true)
    /** Crossfade length in seconds. 0 = off. */
    var crossfadeSec by Pref("crossfade_sec", 0)
    var crossfadeSameAlbum by Pref("crossfade_same_album", false)
    // Automix (Settings.beatmatch turns it on)
    /** How long a beat-matched blend lasts, in beats: 8 short, 16 medium, 32 long. */
    var automixBeats by Pref("automix_beats", 16)
    /** blend, bassswap, filter, echo, or mix (the best one for each change, picked from the two songs). */
    var automixStyle by Pref("automix_style", "mix")
    /** Shuffle, the DJ and radio put songs in an order that mixes (close tempos next to each other). */
    var automixPick by Pref("automix_pick", true)
    /** How far a song's tempo may be nudged to match the next, in percent. */
    var automixStretch by Pref("automix_stretch", 8)

    // Lyrics
    var onlineLyrics by Pref("online_lyrics", true)
    var lyricsOpen by Pref("lyrics_open", false)

    // DJ
    var djVoice by Pref("dj_voice", true)
    /** The PC's local AI rewrites the DJ's lines from the same facts (djwriter.py); off = the DJ's own lines. */
    var djAi by Pref("dj_ai", true)
    /** What the DJ calls you, for the account signed in now (never shared with other accounts on this phone). */
    var djName: String
        get() = prefs.getString(djNameKey(), "") ?: ""
        set(v) { prefs.edit().putString(djNameKey(), v).apply() }
    private fun djNameKey() = if (serverAccount.isEmpty()) "dj_name_local" else Servers.pk("dj_name")
    /** Which Chatterbox voice on the PC the DJ uses. */
    var djPcVoice by Pref("dj_pc_voice", "bella")

    // Downloads
    /** 0 = original file, otherwise an Opus file at this many kbps. */
    var downloadQuality by Pref("download_quality", 0)
    var autoDlFavorites by Pref("auto_dl_favs", false)
    var autoDlWifiOnly by Pref("auto_dl_wifi", true)
    var autoDlPlaylists by Pref("auto_dl_playlists", "")
    /** How many songs download at the same time. */
    var downloadParallel by Pref("download_parallel", 3)
    /** "phone" or "sd". */
    var downloadLocation by Pref("download_location", "phone")
    /** Holds every download (not just automatic ones) until the phone is on Wi-Fi. */
    var downloadWifiOnly by Pref("download_wifi_only", false)

    // Sound
    /** 0 = level each song, 1 = level by album. */
    var rgMode by Pref("rg_mode", 0)
    var mono by Pref("mono", false)
    var balance by Pref("balance", 0f)
    var eqPerDevice by Pref("eq_per_device", false)
    var visualizer by Pref("visualizer", true)
    /** The cover's border and the play button move with the music. Off unless turned on (Settings → Look, or long-press either). */
    var vizPulse by Pref("viz_pulse_v2", false)
    /** The song shown as a spinning record (true) or its square cover: tap the big one in the player to switch. */
    var discArt by Pref("np_disc", true)
    /** The AI visualizer in the player in place of the record or cover (tapping the picture goes round all three). */
    var artViz by Pref("np_ai_viz", false)
    /** Light mode (dark is the default). The full-screen player stays dark either way. */
    var lightMode by Pref("light_mode", false)
    /** Keeps the screen from going dark while music plays and Sonica is open in front. */
    var keepScreenOn by Pref("keep_screen_on", true)
    var waveform by Pref("waveform", true)
    var analyze by Pref("analyze", true)

    // Connections
    var privateUntil by Pref("private_until", 0L)
    var lbToken by Pref("lb_token", "")
    var lfmKey by Pref("lfm_key", "")
    var lfmSecret by Pref("lfm_secret", "")
    var lfmSession by Pref("lfm_session", "")
    var lfmUser by Pref("lfm_user", "")
    var discordWebhook by Pref("discord_webhook", "")
    var discordAuto by Pref("discord_auto", false)

    // Polish
    var lockLyrics by Pref("lock_lyrics", true)
    var artLookup by Pref("art_lookup_on", true)

    // Pro audio and DJ
    var bitPerfect by Pref("bit_perfect", false)
    var beatmatch by Pref("beatmatch", true)
    var analyzeStreams by Pref("analyze_streams", true)

    // Spotify-style
    /** What plays when the queue runs out: "off", or a Radio mode. Off to start with. */
    var radioMode by Pref("radio_mode", "off")
    /** The repeat mode to go back to when radio is turned off. */
    var repeatBeforeRadio by Pref("repeat_before_radio", 0)
    var smartShuffle by Pref("smart_shuffle", false)
    var dataSaver by Pref("data_saver", false)
    /** -5 quiet, 0 normal, 3 loud: target loudness for volume leveling. */
    var rgLevel by Pref("rg_level", 0)

    // Gestures: next, queue, favorite, playlist, download, none
    var swipeRight by Pref("swipe_right", "next")
    var swipeLeft by Pref("swipe_left", "queue")

    // Equalizer
    var eqEnabled by Pref("eq_enabled", false)
    var eqBands by Pref("eq_bands", "0,0,0,0,0,0,0,0,0,0")
    var eqBass by Pref("eq_bass", 0f)
    var eqTreble by Pref("eq_treble", 0f)
    var eqPreamp by Pref("eq_preamp", 0f)
    /** Each band's frequency and width (parametric EQ); empty = the standard 31 Hz … 16 kHz at Q 1.1. */
    var eqFreqs by Pref("eq_freqs", "")
    var eqQs by Pref("eq_qs", "")
    /** Turn everything down by just enough that boosts never clip. */
    var eqHeadroom by Pref("eq_headroom", true)
    /** Stereo width: 0 = mono, 1 = as recorded, 2 = extra wide. */
    var eqWidth by Pref("eq_width", 1f)
    var eqCrossfeed by Pref("eq_crossfeed", false)
    var eqPreset by Pref("eq_preset", "Flat")
    var eqCustom by Pref("eq_custom", "")

    // Look
    /**
     * Accent color, an index into JW.accents. Tangerine moved to the front (as the default) in late 2026; the old
     * saved index ("accent") is carried over once: purple 0 -> 1, blue 1 -> 2, orange 2 -> 0, the rest unchanged.
     */
    var accent: Int
        get() {
            if (!prefs.contains("accent_v2") && prefs.contains("accent")) {
                val old = prefs.getInt("accent", 0)
                prefs.edit().putInt("accent_v2", when (old) { 0 -> 1; 1 -> 2; 2 -> 0; else -> old }).apply()
            }
            return accentV2
        }
        set(v) { accentV2 = v }
    private var accentV2 by Pref("accent_v2", 0)
    var dynamicColors by Pref("dynamic_colors", true)
    /** Now playing theme (see ui/Themes.kt): default, glass, wheel, turntable, vhs, cassette, neon. */
    var npTheme by Pref("np_theme", "default")
    var showSourceBadges by Pref("source_badges", true)

    // Updates
    /** Look for a new release now and then, and download it ready to install. */
    var autoUpdate by Pref("auto_update", true)
    var lastUpdateCheck by Pref("update_checked", 0L)
    /** The newest build already offered (so the prompt shows once per build). */
    var updateOffered by Pref("update_offered", 0)
}
