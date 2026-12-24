package com.lexia.player.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CharlieRaceTest {
    @Test fun os() {
        val r = CharlieRace(ball = false, seconds = 6f)
        assertEquals(listOf(3, 3, 2, 2, 1, 0, 0), listOf(0f, 1.9f, 2.1f, 4.4f, 5f, 6f, 7f).map { r.points(it) })
        assertEquals(CharlieRace.BONE, r.target(3f), 0.001f)
        assertTrue(r.charlie(3f) < r.target(3f))
        assertEquals(r.target(6f), r.charlie(6f), 0.001f)
        assertTrue(r.charlie(6f + CharlieRace.EXIT) > 1.2f)
    }

    @Test fun balle() {
        val r = CharlieRace(ball = true, seconds = 2.4f)
        assertEquals(listOf(3, 3, 0), listOf(0.1f, 2.3f, 2.4f).map { r.points(it) })
        assertTrue(r.target(2.4f) > 1f)
    }

    @Test fun tirage() {
        assertEquals(listOf(true, false, false), listOf(0.1, 0.3, 0.9).map { CharlieRace.draw(it).ball })
    }
}
