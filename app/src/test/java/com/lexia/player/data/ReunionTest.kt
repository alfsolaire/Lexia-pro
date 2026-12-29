package com.lexia.player.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Mêmes cas que ReunionTests.swift (iPhone). */
class ReunionTest {
    private class Fake(
        val cats: List<Category>, val list: List<Content>, val max: String? = "1", val titre: String = "", var panne: Boolean = false,
        val saisons: Map<Int, List<Episode>> = emptyMap(), val guide: Map<String, List<EpgEntry>> = emptyMap(),
    ) : IptvProvider {
        private fun garde() { if (panne) throw IptvError(IptvError.Kind.EMPTY, "panne") }
        override val hasGuide get() = true
        override suspend fun accountInfo(): AccountInfo { garde(); return AccountInfo("x", null, null, "1", max) }
        override suspend fun categories(type: ContentType): List<Category> { garde(); return cats }
        override suspend fun items(type: ContentType): List<Content> { garde(); return list }
        override suspend fun seriesDetails(series: Content): SeriesDetails { garde(); return SeriesDetails(series.id, null, saisons) }
        override suspend fun fullGuide(): Map<String, List<EpgEntry>> { garde(); return guide }
        override suspend fun shortEpg(channel: Content): List<EpgEntry> {
            garde()
            return if (titre.isEmpty()) emptyList() else listOf(EpgEntry("$titre ${channel.id}", null, 0, Long.MAX_VALUE))
        }
    }

    private fun chaine(id: String, nom: String, cat: String, hote: String, adult: Boolean = false, tvg: String? = null) =
        Content(id, nom, null, cat, ContentType.LIVE, "http://$hote/$id.ts", adult = adult, tvgId = tvg)

    private val fr = listOf(Category("1", "France"), Category("2", "Sport"))
    private val listeA = listOf(chaine("10", "|FR| TF1 HD", "1", "a"), chaine("11", "Canal+", "1", "a"), chaine("12", "Doublon", "1", "a"), chaine("13", "Doublon", "1", "a"))
    private val catsB = listOf(Category("1", "FRANCE"), Category("9", "Généralistes"))
    private val listeB = listOf(chaine("77", "FR - TF1 hd", "9", "b", tvg = "TF1.fr"), chaine("78", "Canal", "1", "b"), chaine("79", "doublon", "1", "b"), chaine("80", "Polsat", "1", "b"))
    private fun a(max: String? = "1", panne: Boolean = false) = Fake(fr, listeA, max, panne = panne)
    private fun b(panne: Boolean = false, list: List<Content> = listeB) = Fake(catsB, list, "2", "B", panne)
    private fun tous(x: Fake, y: Fake) = CombinedProvider(listOf(CombinedProvider.Source("A", "Un", x), CombinedProvider.Source("B", "Deux", y)))
    private fun live(x: Fake, y: Fake) = runBlocking { tous(x, y).items(ContentType.LIVE) }

    @Test fun noms() {
        assertEquals(Reunion.normalize("|FR| TF1 HD"), Reunion.normalize("FR - TF1 hd"))
        assertEquals("tele", Reunion.normalize("Télé"))
        assertNotEquals(Reunion.normalize("Canal+"), Reunion.normalize("Canal"))
        assertNotEquals(Reunion.normalize("TF1 HD"), Reunion.normalize("TF1 4K"))
        assertEquals("***", Reunion.normalize("***"))
    }

    @Test fun listes_reunies() = runBlocking {
        val p = tous(a(), b())
        val items = p.items(ContentType.LIVE)
        assertEquals(listOf("|FR| TF1 HD", "Canal+", "Doublon", "Doublon", "Canal", "Polsat"), items.map { it.name })
        assertEquals(6, items.map { it.id }.toSet().size)
        assertEquals(listOf("Un", "Deux"), items[0].accountNames)
        assertEquals(listOf("12", "79"), items[2].variants.map { it.id })
        assertEquals(listOf("13"), items[3].variants.map { it.id })
        assertEquals("TF1.fr", items[0].tvgId)
        assertEquals(listOf("France", "Sport", "Généralistes"), p.categories(ContentType.LIVE).map { it.name })
        // Une chaîne commune reste visible dans la catégorie de chaque compte.
        assertEquals(listOf("|FR| TF1 HD"), items.filter { it.isIn("c:generalistes") }.map { it.name })
        assertEquals(6, items.count { it.isIn("c:france") })
        assertTrue(p.missing(ContentType.LIVE).isEmpty())
        // Aucun identifiant d'abonnement dans les clés gardées.
        assertTrue(items.none { "http" in it.id })
    }

    @Test fun un_compte_en_panne() = runBlocking {
        val p = tous(a(panne = true), b())
        assertEquals(4, p.items(ContentType.LIVE).size)
        assertEquals(listOf("Un"), p.missing(ContentType.LIVE))
        assertEquals(listOf("Un"), p.accountInfo().missing)
        try {
            tous(a(panne = true), b(panne = true)).items(ContentType.LIVE)
            fail("aucun compte ne répond")
        } catch (e: IptvError) {
        }
        assertEquals("3", tous(a(), b()).accountInfo().maxConnections)
        assertEquals("2", tous(a(), b()).accountInfo().activeConnections)
        assertNull(tous(a(max = null), b()).accountInfo().maxConnections)
        assertNull(tous(a(max = "0"), b()).accountInfo().maxConnections)
    }

    @Test fun guide_et_episodes() = runBlocking {
        val e = EpgEntry("Journal", null, 0, 1)
        val x = Fake(fr, listeA, guide = mapOf("tf1fr" to emptyList(), "canal+" to listOf(e)))
        val y = Fake(catsB, listeB, "2", "B", saisons = mapOf(1 to listOf(Episode("5", "Un", 1, 1, "http://b/5.mp4", null, null))), guide = mapOf("tf1fr" to listOf(e), "canal+" to emptyList()))
        val p = tous(x, y)
        val tf1 = p.items(ContentType.LIVE)[0]
        // Le premier compte n'a pas de guide pour cette chaîne : celui du second, avec son propre identifiant.
        assertEquals("B 77", p.shortEpg(tf1).first().title)
        val d = p.seriesDetails(tf1)
        assertEquals("B-5", d.seasons[1]?.first()?.id)
        assertEquals("77", d.plot)
        assertEquals(mapOf("tf1fr" to listOf(e), "canal+" to listOf(e)), p.fullGuide())
        y.panne = true
        assertEquals(listOf(e), p.fullGuide()["canal+"])
    }

    @Test fun choix_du_compte_et_partage() {
        val tf1 = live(a(), b())[0]
        assertEquals(listOf("A", "B"), tf1.choices.map { it.account })
        assertEquals(listOf("B", "A"), tf1.preferring("B").choices.map { it.account })
        assertEquals("http://b/77.ts", tf1.preferring("B").url)
        assertEquals(favoriteKey(tf1), favoriteKey(tf1.preferring("B")))
        assertEquals("A", tf1.sparing(emptyList()).choices[0].account)
        assertEquals("B", tf1.sparing(listOf("A")).choices[0].account)
        assertEquals("B", tf1.preferring("B").sparing(listOf("A", "B")).choices[0].account)
        // Un seul compte : l'adresse habituelle, et rien pour une série.
        assertEquals(listOf("http://a/10.ts"), listeA[0].choices.map { it.url })
        assertTrue(listeA[0].copy(url = null).choices.isEmpty())
    }

    @Test fun contenus_18() = runBlocking {
        val p = tous(a(), b(list = listeB + chaine("90", "Canal+", "1", "b", adult = true)))
        val items = p.items(ContentType.LIVE)
        val none = emptySet<String>()
        assertTrue("signalée 18+ par un seul compte : masquée", AdultRules.itemHidden(items.first { it.name == "Canal+" }, none, none))
        // Masquée à la main dans un compte : masquée ici aussi, contenu commun compris.
        val cats = p.categories(ContentType.LIVE)
        val from = { id: String -> AdultRules.Choices(if (id == "B") setOf("LIVE:9") else none, none) }
        val c = AdultRules.inherited(ContentType.LIVE, cats, AdultRules.Choices(none, none), from)
        assertEquals(setOf("LIVE:c:generalistes"), c.locked)
        assertTrue(AdultRules.itemHidden(items[0], setOf("c:generalistes"), none))
        assertFalse(AdultRules.itemHidden(items[1].copy(adult = false), setOf("c:generalistes"), none))
        val ici = AdultRules.inherited(ContentType.LIVE, cats, AdultRules.Choices(none, setOf("LIVE:c:generalistes")), from)
        assertTrue(ici.locked.isEmpty())
    }

    @Test fun grandes_listes() {
        val n = 40_000
        fun liste(h: String) = Reunion.Listing(h, h, listOf(Category("1", "C")), (0 until n).map { chaine("$it", "Chaîne n° $it HD", "1", h) })
        val m = Reunion.merge(listOf(liste("a"), liste("b")))
        assertEquals(n, m.items.size)
        assertTrue(m.items.all { it.variants.size == 2 })
    }
}
