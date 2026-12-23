package com.lexia.player.billing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrialDaysTest {
    private val day = TrialDays.DAY_MS

    @Test fun lit_la_duree_du_serveur() {
        assertEquals(20, TrialDays.parse(200, """{"ok":true,"essai_jours":20}"""))
    }

    @Test fun ignore_une_reponse_inexploitable() {
        val ok = """{"ok":true,"essai_jours":20}"""
        assertNull(TrialDays.parse(503, ok))
        assertNull(TrialDays.parse(200, "<html>"))
        assertNull(TrialDays.parse(200, """{"ok":false,"essai_jours":20}"""))
        for (v in listOf("0", "91", "-5", "7.5", "\"20\"", "null")) {
            assertNull(v, TrialDays.parse(200, """{"ok":true,"essai_jours":$v}"""))
        }
        assertNull(TrialDays.parse(200, """{"ok":true}"""))
    }

    @Test fun rallonger_rouvre_un_essai_termine() {
        val now = 10 * day
        assertEquals(0, TrialDays.left(0, now, 7))
        assertEquals(20, TrialDays.left(0, now, TrialDays.merge(7, 30)))
    }

    @Test fun raccourcir_ne_coupe_pas_un_essai_commence() {
        assertEquals(30, TrialDays.merge(30, 7))
    }

    @Test fun un_nouvel_appareil_prend_la_duree_du_serveur() {
        assertEquals(7, TrialDays.effective(TrialDays.merge(0, 7)))
    }

    @Test fun sans_reponse_la_duree_de_depart() {
        assertEquals(TrialDays.DEFAULT, TrialDays.effective(0))
    }

    @Test fun jours_restants_bornes() {
        assertEquals(30, TrialDays.left(0, 0, 30))
        assertEquals(1, TrialDays.left(0, 30 * day - 1, 30))
        assertEquals(0, TrialDays.left(0, 30 * day, 30))
        assertEquals(30, TrialDays.left(5 * day, 0, 30)) // horloge reculée
    }
}
