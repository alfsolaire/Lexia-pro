package com.lexia.player.data

import org.junit.Assert.assertEquals
import org.junit.Test

class PlannerTest {
    private val start = 10_000_000L
    private val min = 60_000L
    private fun p(tune: Boolean, at: Long = start) = Planned("1", "LIVE:7", "PL: TVN", "Fakty", at, at + 30 * min, tune)

    @Test fun `previent deux minutes avant une seule fois`() {
        assertEquals(PlanRules.Step.WAIT, PlanRules.step(p(false), start - 3 * min, false))
        assertEquals(PlanRules.Step.SOON, PlanRules.step(p(false), start - 2 * min, false))
        assertEquals(PlanRules.Step.WAIT, PlanRules.step(p(false), start - min, true))
        assertEquals(PlanRules.Step.NOW, PlanRules.step(p(false), start, true))
    }

    @Test fun `met la chaine a l'heure mais pas en retard`() {
        assertEquals(PlanRules.Step.SWITCH, PlanRules.step(p(true), start, true))
        assertEquals(PlanRules.Step.SWITCH, PlanRules.step(p(true), start + min, true))
        assertEquals(PlanRules.Step.NOW, PlanRules.step(p(true), start + min + 1, true))
    }

    @Test fun `emission finie`() {
        assertEquals(PlanRules.Step.OVER, PlanRules.step(p(true), start + 30 * min, false))
    }

    @Test fun `remplace le meme programme et trie par heure`() {
        val list = PlanRules.put(PlanRules.put(PlanRules.put(emptyList(), p(false)), p(false, start - 60 * min)), p(true))
        assertEquals(listOf(start - 60 * min, start), list.map { it.start })
        assertEquals(true, list[1].tune)
    }
}
