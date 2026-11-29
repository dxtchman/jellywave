package com.andy.jellywave.core

import com.andy.jellywave.mix.Dates
import com.andy.jellywave.mix.ImportMatcher
import com.andy.jellywave.mix.Importers
import com.andy.jellywave.mix.Listen
import com.andy.jellywave.mix.ListenStats
import com.andy.jellywave.mix.MixSong
import com.andy.jellywave.mix.Xlsx
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The shared importers and stats on every platform (the iPhone's regex engine included). */
class ImportCommonTest {
    private val lib = listOf(
        MixSong("jf:1", "One More Time", "Daft Punk", "Daft Punk", "Discovery", listOf("House"), 2001, 320_000),
        MixSong("jf:3", "Halo", "Beyoncé", "Beyoncé", "I Am... Sasha Fierce", listOf("R&B"), 2008, 260_000),
    )

    @Test fun formats() {
        val sp = Importers.read("Streaming_History_Audio_2023.json", """[{"ts":"2023-03-01T08:15:00Z","ms_played":200000,"master_metadata_track_name":"One More Time - Radio Edit","master_metadata_album_artist_name":"Daft Punk","master_metadata_album_album_name":"x"}]""")
        val yt = Importers.read("watch-history.json", """[{"header":"YouTube Music","title":"Watched Halo (feat. X)","subtitles":[{"name":"Beyoncé - Topic"}],"time":"2023-03-02T10:00:00.123Z"}]""")
        val apple = Importers.read("a.csv", "Date Played,Hours,Play Duration Milliseconds,Play Count,Track Description\n20230305,\"13, 14\",480000,2,Daft Punk - One More Time\n")
        val strings = Xlsx.sharedStrings("<sst><si><t>Song Title</t></si><si><t>Artist</t></si><si><t>Date</t></si></sst>")
        val deezer = Importers.readTable("deezer.xlsx", Xlsx.rows("<row r=\"1\"><c r=\"A1\" t=\"s\"><v>0</v></c><c r=\"B1\" t=\"s\"><v>1</v></c><c r=\"C1\" t=\"s\"><v>2</v></c></row><row r=\"2\"><c r=\"A2\" t=\"inlineStr\"><is><t>Halo</t></is></c><c r=\"B2\" t=\"inlineStr\"><is><t>Beyoncé</t></is></c><c r=\"C2\" t=\"inlineStr\"><is><t>2023-04-01 21:10:00</t></is></c></row>", strings))
        val all = sp + yt + apple + deezer
        assertEquals(5, all.listens.size)
        val r = ImportMatcher(lib).match(all)
        assertEquals(5, r.matchedListens)
        assertEquals(Dates.days(2023, 3, 1) * 86400 + 8 * 3600 + 15 * 60, sp.listens.single().at)
    }

    @Test fun stats() {
        val base = Dates.days(2023, 6, 1) * 86400
        val ls = (0 until 5).map { Listen(base + it * 86400L + 3600, 240_000, "Daft Punk", "One More Time", key = "jf:1") }
        val s = ListenStats.compute(ls, base, base + 10 * 86400, 0)
        assertEquals(5, s.plays)
        assertEquals(5, s.longestStreak)
        assertEquals(1, s.peakHour)
        assertTrue(s.personality.name.isNotEmpty())
    }
}
