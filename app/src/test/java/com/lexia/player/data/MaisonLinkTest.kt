package com.lexia.player.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MaisonLinkTest {
    private fun live(id: String, name: String = id) = Content(id, name, null, "c", ContentType.LIVE, "http://h/live/moi/secret/$id")
    private fun key(id: String) = favoriteKey(live(id))

    @Test fun `la cle ne contient ni adresse ni mot de passe`() {
        val k = MaisonLink.opaque("1", "LIVE:http://h/live/moi/secret/12.ts")
        assertEquals(32, k.length)
        assertFalse(k.contains("secret") || k.contains("http"))
        assertNotEquals(k, MaisonLink.opaque("2", "LIVE:http://h/live/moi/secret/12.ts"))
    }

    @Test fun `logos sans identifiant seulement`() {
        val s = listOf("moi1", "secret")
        assertEquals("https://x/l.png", MaisonLink.safeLogo("https://x/l.png", s))
        assertNull(MaisonLink.safeLogo("http://x/l.png", s))
        assertNull(MaisonLink.safeLogo("https://x/l.png?token=1", s))
        assertNull(MaisonLink.safeLogo("https://x/secret/l.png", s))
        assertNull(MaisonLink.safeLogo(null, s))
    }

    @Test fun `etat de la liste`() {
        assertEquals("none", MaisonLink.state(false, true, true))
        assertEquals("error", MaisonLink.state(true, true, true))
        assertEquals("ok", MaisonLink.state(true, true, false))
        assertEquals("wait", MaisonLink.state(true, false, false))
    }

    @Test fun `favoris puis recentes sans doublon`() {
        val items = listOf("a", "b", "c", "d").map { live(it) }
        val l = MaisonLink.choose(items, setOf(key("c"), key("a")), listOf(key("d"), key("c"), key("disparue")))
        assertEquals(listOf("a", "c", "d"), l.map { it.first.id })
        assertEquals(listOf(true, true, false), l.map { it.second })
    }

    @Test fun `beaucoup de favoris laissent une place aux recentes`() {
        val items = (1..60).map { live("n$it") }
        val l = MaisonLink.choose(items, (1..50).map { key("n$it") }.toSet(), listOf(key("n60"), key("n59")))
        assertEquals(MaisonLink.MAX, l.size)
        assertEquals(listOf("n60", "n59"), l.takeLast(2).map { it.first.id })
    }
}
