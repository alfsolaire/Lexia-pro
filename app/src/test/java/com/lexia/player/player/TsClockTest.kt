package com.lexia.player.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TsClockTest {
    /** Un paquet de 188 octets ; [pcr] en 90 kHz, ou null sans repère. */
    private fun packet(pcr: Long?, pid: Int = 256): ByteArray = ByteArray(188) { 0x55 }.also { p ->
        p[0] = 0x47
        p[1] = (pid shr 8).toByte()
        p[2] = pid.toByte()
        p[3] = if (pcr == null) 0x10 else 0x30
        if (pcr != null) {
            p[4] = 7
            p[5] = 0x10
            p[6] = (pcr shr 25).toByte()
            p[7] = (pcr shr 17).toByte()
            p[8] = (pcr shr 9).toByte()
            p[9] = (pcr shr 1).toByte()
            p[10] = ((pcr and 1) shl 7).toByte()
        }
    }

    private fun join(vararg p: ByteArray) = p.reduce { a, b -> a + b }

    private fun run(clock: TsClock, data: ByteArray, cut: Int, wall: (Int) -> Long = { 0 }): List<Pair<Long, Long>> {
        val seen = mutableListOf<Pair<Long, Long>>()
        var at = 0
        while (at < data.size) {
            val piece = data.copyOfRange(at, minOf(at + cut, data.size))
            clock.feed(piece, piece.size, at.toLong(), wall(at)) { t, p -> seen += t to p }
            at += cut
        }
        return seen
    }

    @Test
    fun `chaque repere donne son temps et le debut de son paquet, meme coupe en morceaux`() {
        val data = join(packet(900_000), packet(null), packet(945_000), packet(null), packet(990_000), packet(null))
        val expected = listOf(0L to 0L, 500L to 376L, 1000L to 752L)
        for (cut in listOf(data.size, 600, 577)) assertEquals("coupe $cut", expected, run(TsClock(), data, cut))
    }

    @Test
    fun `le compteur qui repasse par zero ne fait pas reculer le temps`() {
        val top = 1L shl 33
        val seen = run(TsClock(), join(packet(top - 45_000), packet(45_000), packet(null), packet(null)), 5_000)
        assertEquals(listOf(0L, 1000L), seen.map { it.first })
    }

    @Test
    fun `un saut du compteur suit le temps reel`() {
        val data = join(packet(90_000), packet(null), packet(null), packet(90_000_000), packet(null), packet(null))
        val seen = run(TsClock(), data, 564) { if (it == 0) 0 else 700 }
        assertEquals(listOf(0L, 700L), seen.map { it.first })
    }

    @Test
    fun `les arrondis ne s'accumulent pas`() {
        val clock = TsClock()
        // 3 003 unités (une image à 29,97 par seconde) ne tombent jamais juste en millisecondes.
        val data = join(*Array(1_000) { packet(it * 3_003L) })
        assertEquals(999 * 3_003L / 90, run(clock, data, 32 * 1024).last().first)
    }

    @Test
    fun `une radio ou un autre format n'a pas d'horloge`() {
        val clock = TsClock()
        assertTrue(run(clock, ByteArray(20_000) { (it * 7).toByte() }, 4_096).isEmpty())
        assertFalse(clock.started)
    }

    @Test
    fun `place gardee libre et taille maximale`() {
        val mo = 1024L * 1024
        assertEquals(0L, LiveBuffer.sizeFor(750 * mo))
        assertEquals(300 * mo, LiveBuffer.sizeFor(1000 * mo))
        assertEquals(1536 * mo, LiveBuffer.sizeFor(20_000 * mo))
    }
}
