package com.lexia.player.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MosaicPlanTest {
    private val plan = MosaicPlan(4, listOf("a", "b", null, "d"))

    @Test fun relue_comme_ecrite() {
        assertEquals(plan, MosaicPlan.decode(plan.encode()))
        // Une adresse de playlist M3U sert de clé : les deux-points et les barres ne gênent pas.
        val url = MosaicPlan(2, listOf("LIVE:http://x/1.ts?a=b|c", null, null, null))
        assertEquals(url, MosaicPlan.decode(url.encode()))
    }

    @Test fun reglage_illisible_ignore() {
        for (t in listOf(null, "", "3\na\nb", "x")) assertNull(MosaicPlan.decode(t))
        assertEquals(listOf("a", null, null, null), MosaicPlan.decode("2\na")!!.keys)
    }

    @Test fun jamais_deux_fois_la_meme_chaine() {
        assertEquals(listOf("d", "b", null, "a"), plan.put(0, "d").keys)
        assertEquals(listOf("a", "b", "b2", "d"), plan.put(2, "b2").keys)
        assertEquals(listOf(null, "b", null, "d"), plan.put(0, null).keys)
        assertEquals(plan, plan.put(1, "b"))
    }

    @Test fun premiere_ouverture_avec_les_favorites_qui_existent() {
        val p = MosaicPlan.first(listOf("a", "disparue", "b", "a", "c")) { it != "disparue" }
        assertEquals(MosaicPlan(2, listOf("a", "b", "c", null)), p)
        assertEquals(listOf(null, null, null, null), MosaicPlan.first(emptyList()) { true }.keys)
    }
}
