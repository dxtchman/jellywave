package com.andy.jellywave

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Internet radio: reading the station directory, and stations as playable items. */
class RadioTest {
    private val json = """[
      {"stationuuid":"a1","name":" Deep House Radio ","url":"http://x/live","url_resolved":"https://x/live.mp3","favicon":"https://x/logo.png",
       "tags":"house,deep house,electronic,dance","country":"Germany","countrycode":"DE","codec":"MP3","bitrate":128,"lastcheckok":1},
      {"stationuuid":"b2","name":"Broken FM","url_resolved":"https://y/live","lastcheckok":0},
      {"stationuuid":"c3","name":"","url_resolved":"https://z/live","lastcheckok":1},
      {"stationuuid":"a1-copy","name":"Deep House Radio","url":"","url_resolved":"https://x/live.mp3","lastcheckok":1}
    ]"""

    @Test fun onlyWorkingNamedStationsOnce() {
        val list = RadioBrowser.parse(json)
        assertEquals(1, list.size)
        val s = list[0]
        assertEquals("Deep House Radio", s.name)
        assertEquals("https://x/live.mp3", s.url)
        assertEquals("house, deep house, electronic • Germany • MP3 128 kbps", s.about)
        assertTrue(RadioBrowser.parse("not json").isEmpty())
    }

    @Test fun stationsPlayLikeEpisodes() {
        val s = RadioBrowser.parse(json)[0]
        val t = RadioBrowser.track(s)
        assertEquals("radio:a1", t.key)
        assertEquals(Source.PODCAST, t.source)
        assertEquals("https://x/live.mp3", t.uri)
        assertEquals("https://x/logo.png", t.art)
        assertTrue(RadioBrowser.isRadio(t))
        assertEquals(s, RadioBrowser.Station.fromJson(s.toJson()))
    }
}
