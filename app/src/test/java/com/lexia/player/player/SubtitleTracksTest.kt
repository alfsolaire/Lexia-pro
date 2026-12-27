package com.lexia.player.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class SubtitleTracksTest {
    private fun name(t: TrackInfo) = SubtitleTracks.name(t, 2, Locale.FRENCH, "Sous-titres", "forcés", "malentendants")

    @Test fun noms_lisibles() {
        assertEquals("Français", name(TrackInfo(0, 0, "fr")))
        assertEquals("Français", name(TrackInfo(0, 0, "fr", "Français")))
        assertEquals("Français  ·  Complets", name(TrackInfo(0, 0, "fr", "Complets")))
        assertEquals("Anglais  (forcés)", name(TrackInfo(0, 0, "en", forced = true)))
        assertEquals("Français  ·  Forcés", name(TrackInfo(0, 0, "fr", "Forcés", forced = true)))
        assertEquals("Anglais  (malentendants)", name(TrackInfo(0, 0, "en", described = true)))
        assertEquals("Anglais  ·  SDH", name(TrackInfo(0, 0, "en", "SDH", described = true)))
    }

    @Test fun flux_qui_ne_dit_rien() {
        for (l in listOf(null, "", "und")) assertEquals("Sous-titres 2", name(TrackInfo(0, 0, l)))
        assertEquals("VO", name(TrackInfo(0, 0, null, "VO")))
    }

    @Test fun bouton_seulement_s_il_y_a_de_vraies_pistes() {
        val real = TrackInfo(1, 0, "fr")
        assertTrue(SubtitleTracks.choices(listOf(TrackInfo(0, 0, null, declared = false), TrackInfo(2, 0, "en", supported = false))).isEmpty())
        assertEquals(listOf(real), SubtitleTracks.choices(listOf(TrackInfo(0, 0, null, declared = false), real)))
    }
}
