package com.lexia.player.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ListOrderTest {
    private val all = listOf("a", "b", "c")

    @Test fun `monter et descendre`() {
        assertEquals(listOf("b", "a", "c"), ListOrder.move(all, all, "b", -1))
        assertEquals(listOf("a", "c", "b"), ListOrder.move(all, all, "b", 1))
    }

    @Test fun `aux bords rien ne bouge`() {
        assertEquals(all, ListOrder.move(all, all, "a", -1))
        assertEquals(all, ListOrder.move(all, all, "c", 1))
        assertEquals(all, ListOrder.move(all, all, "z", 1))
    }

    @Test fun `une liste masquee n'est pas perdue`() {
        assertEquals(listOf("c", "a", "b"), ListOrder.move(all, listOf("a", "c"), "c", -1))
    }
}
