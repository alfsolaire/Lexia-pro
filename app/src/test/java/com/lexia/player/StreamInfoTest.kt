package com.lexia.player

import com.lexia.player.player.RateMeter
import com.lexia.player.player.StreamInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class StreamInfoTest {
    @Test fun `definition de l'image`() {
        assertEquals("1920 × 1080  (Full HD)", StreamInfo.picture(1920, 1080))
        assertEquals("1280 × 720  (HD)", StreamInfo.picture(1280, 720))
        assertEquals("720 × 576  (SD)", StreamInfo.picture(720, 576))
        assertEquals("3840 × 2160  (4K)", StreamInfo.picture(3840, 2160))
        assertNull(StreamInfo.picture(-1, -1))
    }

    @Test fun `noms des formats`() {
        assertEquals("H.264", StreamInfo.codec("video/avc", "avc1.4d401f"))
        assertEquals("H.265 (HEVC)", StreamInfo.codec("video/hevc", null))
        assertEquals("HE-AAC", StreamInfo.codec("audio/mp4a-latm", "mp4a.40.5"))
        assertEquals("AAC", StreamInfo.codec("audio/mp4a-latm", "mp4a.40.2"))
        assertNull(StreamInfo.codec(null, null))
    }

    @Test fun `jamais l'identifiant ni le mot de passe`() {
        for (url in listOf(
            "http://tv.example.org:8080/live/MonNom/MonSecret/42.ts",
            "http://MonNom:MonSecret@tv.example.org/live/42.m3u8?token=MonSecret",
            "http://tv.example.org/MonNom/MonSecret/42",
            "http://tv.example.org/live/MonNom/Mon Secret/42.ts?a=MonSecret",
        )) {
            val shown = StreamInfo.source(url)
            assertFalse("$url -> $shown", shown.contains("MonNom", true) || shown.contains("Secret", true))
        }
        assertEquals("MPEG-TS  ·  tv.example.org", StreamInfo.source("http://tv.example.org:8080/live/a/b/42.ts"))
        assertEquals("HLS  ·  x.fr", StreamInfo.source("https://x.fr/a.m3u8?c=1"))
    }

    @Test fun `debit moyen`() {
        val m = RateMeter(10_000)
        assertNull(m.add(0, 0))
        assertEquals(1000.0, m.add(1000, 1000)!!, 0.1)
        assertEquals(1000.0, m.add(2000, 2000)!!, 0.1)
        assertNull(m.add(3000, 10)) // compteur remis à zéro
        assertEquals("4.2 Mb/s", StreamInfo.megabits(4_200_000.0))
        assertEquals("800 kb/s", StreamInfo.megabits(800_000.0))
    }
}
