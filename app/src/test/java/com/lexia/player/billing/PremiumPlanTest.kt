package com.lexia.player.billing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PremiumPlanTest {
    @Test fun lit_le_partage_du_serveur() {
        val p = PremiumPlan.parse(200, """{"ok":true,"essai_jours":30,"premium":["podcasts","inconnue"],"favoris_max":25}""")!!
        assertEquals(setOf(Feature.PODCASTS), p.paid)
        assertEquals(25, p.maxFavorites)
        assertFalse(p.allows(Feature.PODCASTS, premium = false))
        assertTrue(p.allows(Feature.PODCASTS, premium = true))
        assertTrue(p.allows(Feature.LIVE_PAUSE, premium = false))
    }

    @Test fun liste_vide_tout_est_gratuit() {
        val p = PremiumPlan.parse(200, """{"ok":true,"premium":[]}""")!!
        assertTrue(Feature.entries.all { p.allows(it, premium = false) })
        assertTrue(p.canAddFavorite(500, premium = false))
    }

    @Test fun la_mosaique_reste_gratuite_quoi_que_dise_la_console() {
        assertTrue(PremiumPlan.parse(200, """{"ok":true,"premium":["multi_ecran"]}""")!!.paid.isEmpty())
        assertFalse(PremiumPlan.DEFAULT.paid.any { it.id == "multi_ecran" })
    }

    @Test fun reponse_inexploitable_ou_serveur_plus_ancien() {
        assertNull(PremiumPlan.parse(200, """{"ok":true,"essai_jours":30}"""))
        assertNull(PremiumPlan.parse(500, """{"ok":true,"premium":[]}"""))
        assertNull(PremiumPlan.parse(200, """{"ok":false,"premium":[]}"""))
        assertNull(PremiumPlan.parse(200, "<html>"))
    }

    @Test fun nombre_de_favoris_hors_limites_ignore() {
        for (v in listOf("0", "201", "\"5\"", "2.5")) {
            assertEquals(3, PremiumPlan.parse(200, """{"ok":true,"premium":["favoris"],"favoris_max":$v}""")!!.maxFavorites)
        }
    }

    @Test fun favoris_limites_en_gratuit_seulement() {
        val p = PremiumPlan.DEFAULT
        assertTrue(p.canAddFavorite(2, premium = false))
        assertFalse(p.canAddFavorite(3, premium = false))
        assertTrue(p.canAddFavorite(10, premium = true))
    }

    @Test fun relecture_sur_l_appareil() {
        val p = PremiumPlan(setOf(Feature.RESUME, Feature.FAVORITES), 40)
        assertEquals(p, PremiumPlan.parse(200, p.toJson()))
    }
}
