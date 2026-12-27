package com.lexia.player.player

import com.lexia.player.player.MosaicRules.Reason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MosaicRulesTest {
    private fun reason(p: ChannelProblem, code: Int = 0, others: Int = 1, over: Boolean = false) = MosaicRules.reason(p, code, others, over)

    @Test fun refus_du_fournisseur_quand_d_autres_images_jouent() {
        assertEquals(Reason.CONNECTIONS, reason(ChannelProblem.TOO_MANY))
        assertEquals(Reason.CONNECTIONS, reason(ChannelProblem.BLOCKED))
        // Seule à l'écran : c'est bien la chaîne.
        assertEquals(Reason.CHANNEL, reason(ChannelProblem.BLOCKED, others = 0))
        assertEquals(Reason.CHANNEL, reason(ChannelProblem.GONE))
    }

    @Test fun abonnement_depasse_une_panne_vague_vient_du_nombre_d_images() {
        assertEquals(Reason.CONNECTIONS, reason(ChannelProblem.UNREACHABLE, over = true))
        assertEquals(Reason.CHANNEL, reason(ChannelProblem.UNREACHABLE, over = false))
        assertEquals(Reason.CHANNEL, reason(ChannelProblem.PROTECTED, over = true))
    }

    @Test fun plus_de_decodeur() {
        assertEquals(Reason.DEVICE, reason(ChannelProblem.FORMAT, 4001))
        assertEquals(Reason.DEVICE, reason(ChannelProblem.FORMAT, 4006, over = true))
        assertEquals(Reason.CHANNEL, reason(ChannelProblem.FORMAT, 4001, others = 0))
        // Format inconnu de l'appareil : le nombre d'images n'y est pour rien.
        assertEquals(Reason.CHANNEL, reason(ChannelProblem.FORMAT, 4005))
    }

    @Test fun un_seul_nouvel_essai() {
        assertTrue(MosaicRules.retries(ChannelProblem.BLOCKED, wasReady = false, done = 0))
        assertFalse(MosaicRules.retries(ChannelProblem.BLOCKED, wasReady = true, done = 1))
        assertFalse(MosaicRules.retries(ChannelProblem.GONE, wasReady = false, done = 0))
        assertTrue(MosaicRules.retries(ChannelProblem.GONE, wasReady = true, done = 0))
    }

    @Test fun memoire_partagee() {
        val mb = 1024 * 1024
        assertEquals(8 * mb, MosaicRules.bufferBytes(4, 192L * mb))
        assertEquals(12 * mb, MosaicRules.bufferBytes(2, 192L * mb))
        assertEquals(4 * mb, MosaicRules.bufferBytes(4, 96L * mb))
        assertEquals(3 * mb, MosaicRules.bufferBytes(4, 32L * mb))
    }
}
