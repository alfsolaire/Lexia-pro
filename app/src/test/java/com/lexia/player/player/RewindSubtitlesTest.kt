package com.lexia.player.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RewindSubtitlesTest {
    private fun audio(language: String?, selected: Boolean = true) = TrackInfo(0, 0, language, selected = selected)
    private fun choose(audio: List<TrackInfo>, vararg text: TrackInfo) = RewindSubtitles.choose(audio, text.toList(), "fr")

    @Test fun `seulement un petit retour en arrière`() {
        for (s in listOf(10, 20, 30)) assertTrue("$s s", RewindSubtitles.isSmallRewind(100_000, 100_000L - s * 1000))
        assertFalse("plus loin : on cherche une scène", RewindSubtitles.isSmallRewind(100_000, 60_000))
        assertFalse("avance", RewindSubtitles.isSmallRewind(100_000, 110_000))
        assertFalse("petit ajustement", RewindSubtitles.isSmallRewind(100_000, 98_000))
    }

    @Test fun `trois minutes puis fin`() {
        val until = 100_000 + RewindSubtitles.DURATION_MS
        assertTrue(RewindSubtitles.keeps(90_000, 90_000, until))
        assertTrue(RewindSubtitles.keeps(280_000, 90_000, until))
        assertFalse(RewindSubtitles.keeps(280_001, 90_000, until))
        assertFalse("reparti au début", RewindSubtitles.keeps(20_000, 90_000, until))
    }

    @Test fun `langue écoutée`() {
        val fr = TrackInfo(2, 0, "fr")
        val en = TrackInfo(3, 0, "en-US")
        assertEquals(en, choose(listOf(audio("fr", selected = false), audio("en")), fr, en))
        assertEquals(fr, choose(listOf(audio("fr")), en, fr))
        assertNull("pas dans une autre langue", choose(listOf(audio("de")), fr, en))
        assertEquals("langue inconnue : celle de l'appareil", fr, choose(listOf(audio("und")), en, fr))
        assertNull("piste sans langue : on ne devine pas", choose(listOf(audio("fr")), TrackInfo(2, 0, null)))
        assertNull(choose(listOf(audio("fr"))))
    }

    @Test fun `sous-titres complets et lisibles d'abord`() {
        val forced = TrackInfo(2, 0, "fr", forced = true)
        val named = TrackInfo(3, 0, "fr", "Français (forcés)")
        val sdh = TrackInfo(4, 0, "fr", "Français SDH")
        val full = TrackInfo(5, 0, "fr", "Français")
        val hearing = listOf(audio("fr"))
        assertEquals(full, choose(hearing, forced, named, sdh, full))
        assertEquals(sdh, choose(hearing, forced, named, sdh))
        assertNull(choose(hearing, forced, named))
        assertNull(choose(hearing, full.copy(supported = false)))
    }

    @Test fun `déjà des sous-titres, rien ne change`() {
        val fr = TrackInfo(2, 0, "fr")
        assertNull(choose(listOf(audio("fr")), fr, TrackInfo(3, 0, "en", selected = true)))
        assertEquals("les forcés ne sont pas un choix", fr, choose(listOf(audio("fr")), fr, TrackInfo(3, 0, "fr", selected = true, forced = true)))
    }
}
