package com.lexia.player.ui

import com.lexia.player.i18n.En
import com.lexia.player.i18n.Fr
import com.lexia.player.i18n.Pl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DogNameTest {
    @Test fun `le nom de Charlie disparait partout`() {
        for (s in listOf(Fr, En, Pl)) {
            for (t in listOf(s.charlieHint, s.charlieLost, s.charlieWalks(true), s.charlieTitle, s.charliePoints, s.charlieRule)) {
                val u = DogName.of(t, listOf("loulou"))
                assertFalse(u, u.contains("harli"))
            }
        }
    }

    @Test fun `le reste du texte ne change pas`() {
        assertEquals("Le jeu de Loulou", DogName.of(Fr.charlieTitle, listOf("loulou")))
        assertEquals(Fr.charlieBall, DogName.of(Fr.charlieBall, listOf("loulou")))
    }

    @Test fun `Charlie seul par defaut, les deux chiens en duo`() {
        val draws = (0 until 600).map { it / 600.0 }
        assertEquals(setOf(listOf("charlie")), draws.map { DogName.draw("charlie", it) }.toSet())
        assertEquals(setOf(listOf("charlie")), draws.map { DogName.draw("n'importe quoi", it) }.toSet())
        assertEquals(setOf(listOf("loulou")), draws.map { DogName.draw("loulou", it) }.toSet())
        val n = draws.map { DogName.draw("duo", it) }.groupingBy { it }.eachCount()
        assertEquals(mapOf(listOf("charlie") to 200, listOf("loulou") to 200, listOf("charlie", "loulou") to 100, listOf("loulou", "charlie") to 100), n)
        assertEquals("Le jeu de Charlie & Loulou", DogName.of(Fr.charlieTitle, listOf("charlie", "loulou")))
        assertEquals(Fr.charlieLost, DogName.of(Fr.charlieLost, listOf("charlie")))
    }

    @Test fun `le chien qui regarde part de sous l'ecran et y retourne`() {
        assertEquals(1f, Regard.cache(0f), 0.001f)
        assertEquals(0.55f, Regard.cache(1.2f), 0.001f)
        assertEquals(0f, Regard.cache(4f), 0.001f)
        assertEquals(0f, Regard.cache(Regard.DEPART), 0.001f)
        assertEquals(1f, Regard.cache(9.5f), 0.001f)
        assertEquals(0f, Regard.penche(7f), 0.001f)
        assertEquals(0f, Regard.buee(5f), 0.001f)
        assertEquals(null, Regard.langue(6f, 0))
        assertEquals(1f, Regard.langue(7.4f, 0)!!, 0.001f)
        assertEquals(null, Regard.langue(Regard.DEPART, 1))
        assertEquals(0f, Regard.trace(6.8f, 0), 0.001f)
        assertEquals(1f, Regard.trace(9f, 1), 0.001f)
        assertEquals(0f, Regard.mouille(Regard.FIN), 0.001f)
        assertEquals(0f, Regard.buee(Regard.FIN), 0.001f)
    }
}
