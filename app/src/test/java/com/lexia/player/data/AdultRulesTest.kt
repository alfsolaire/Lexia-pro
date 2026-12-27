package com.lexia.player.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdultRulesTest {
    @Test fun noms() {
        for (n in listOf("FR| Adultes 18+", "XXX", "+18", "18 +", "ADULT", "For Adults", "Adultos", "Adulti", "Érotique", "Erotik", "Dla dorosłych",
            "Erwachsene", "للكبار", "VOD | xxx", "FAUX Chaîne XXX rangée ailleurs", "Interdit aux moins de 18 ans", "Erotyka", "Porno HD"))
            assertTrue(n, AdultRules.isAdult(n))
        for (n in listOf("Adult Swim", "Canal 18", "Sport 118+", "Les années 2018", "Cinéma", "Jeunes adultes", "Young Adult", "Info 24", "FAUX Chaîne normale", "Top 180", ""))
            assertFalse(n, AdultRules.isAdult(n))
    }

    private fun c(name: String, cat: String, type: ContentType = ContentType.LIVE, adult: Boolean = false) =
        Content(name, name, null, cat, type, "u", adult = adult)

    @Test fun categories_et_choix_a_la_main() {
        val xxx = Category("1", "XXX")
        val kids = Category("2", "Horreur")
        val t = ContentType.MOVIE
        assertTrue(AdultRules.categoryHidden(t, xxx, emptySet(), emptySet()))
        assertFalse(AdultRules.categoryHidden(t, xxx, emptySet(), setOf("MOVIE:1")))
        assertFalse(AdultRules.categoryHidden(t, kids, emptySet(), emptySet()))
        assertTrue(AdultRules.categoryHidden(t, kids, setOf("MOVIE:2"), emptySet()))
        assertFalse(AdultRules.categoryHidden(ContentType.LIVE, kids, setOf("MOVIE:2"), emptySet()))
    }

    @Test fun contenus() {
        assertTrue(AdultRules.itemHidden(c("A", "1"), setOf("1"), emptySet()))
        assertTrue(AdultRules.itemHidden(c("XXX TV", "9"), emptySet(), emptySet()))
        assertFalse(AdultRules.itemHidden(c("XXX TV", "9"), emptySet(), setOf("LIVE:9")))
        assertFalse(AdultRules.itemHidden(c("xXx", "9", ContentType.MOVIE), emptySet(), emptySet()))
        assertTrue(AdultRules.itemHidden(c("Film", "9", ContentType.MOVIE, adult = true), emptySet(), emptySet()))
    }

    @Test fun cache_seulement_avec_un_code() {
        assertFalse(AdultRules.hides(hasPin = false, unlocked = false))
        assertTrue(AdultRules.hides(hasPin = true, unlocked = false))
        assertFalse(AdultRules.hides(hasPin = true, unlocked = true))
    }

    @Test fun attente() {
        assertEquals(listOf(0L, 0L, 60_000L, 120_000L, 240_000L, 480_000L, 900_000L, 900_000L),
            listOf(1, 4, 5, 6, 7, 8, 9, 40).map { AdultRules.waitMs(it) })
    }
}
