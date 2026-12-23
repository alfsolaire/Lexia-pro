package com.lexia.player.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class GuideTest {
    private fun c(name: String, tvgId: String? = null, country: String? = null) =
        Content("1", name, null, "x", ContentType.LIVE, "http://x", tvgId = tvgId, country = country)

    @Test fun pays_dans_une_categorie() {
        for ((text, code) in listOf(
            "FR| SPORT" to "FR", "|FR| Cinéma" to "FR", "[UK] News" to "GB", "FRANCE HD" to "FR", "Belgique" to "BE",
            "DE: Kino" to "DE", "TV | Polska" to "PL", "AR| Kids" to Countries.ARABIC, "ESPAÑA TDT" to "ES",
            "UNITED STATES 4K" to "US", "Royaume-Uni" to "GB", "Italia" to "IT", "4K | PT | Desporto" to "PT",
        )) assertEquals(text, code, Countries.inText(text))
        for (text in listOf("Sport", "HD | Films", "TV - Info", "Cinéma", "24/7", "", "VIP")) assertNull(text, Countries.inText(text))
    }

    @Test fun pays_d_une_chaine() {
        assertEquals("FR", Countries.of(c("Une", tvgId = "Une.fr"), null))
        assertEquals("FR", Countries.of(c("Une", tvgId = "Une.fr@HD"), null))
        assertEquals("BE", Countries.of(c("Une", tvgId = "Une.fr"), "BE"))
        assertEquals("CH", Countries.of(c("Une", country = "CH;FR"), "BE"))
        assertEquals("GB", Countries.of(c("UK: News"), null))
        assertNull(Countries.of(c("Une"), null))
    }

    @Test fun nom_du_pays() {
        assertEquals("France", Countries.label("FR", Locale.FRENCH))
        assertEquals("Arabe", Countries.label(Countries.ARABIC, Locale.FRENCH))
    }

    @Test fun cases_contigues() {
        val m = 60_000L
        val e = listOf(
            EpgEntry("a", null, -30 * m, 20 * m), EpgEntry("b", null, 15 * m, 60 * m), // chevauche a
            EpgEntry("c", null, 90 * m, 400 * m),
        )
        val cells = GuideGrid.cells(e, 0, 180 * m)
        assertEquals(listOf("a", "b", null, "c"), cells.map { it.entry?.title })
        assertEquals(listOf(20f, 40f, 30f, 90f), cells.map { it.minutes })
        assertEquals(180f, GuideGrid.cells(emptyList(), 0, 180 * m).single().minutes)
    }
}
