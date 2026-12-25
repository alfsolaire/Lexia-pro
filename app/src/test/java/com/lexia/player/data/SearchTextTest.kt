package com.lexia.player.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchTextTest {
    private fun found(name: String, query: String) = SearchText.matches(SearchText.fold(name), SearchText.words(query))

    @Test fun `sans majuscules ni accents`() {
        assertTrue(found("PL | OGÓLNE/INFORMACYJNE", "ogolne"))
        assertTrue(found("PL: Łódź TV", "lodz"))
        assertTrue(found("Cinéma", "CINEMA"))
        assertTrue(found("PL: OGOLNE", "ogólne"))
    }

    @Test fun `mots dans n'importe quel ordre`() {
        assertTrue(found("PL: TVP 3 WARSZAWA", "warszawa tvp"))
        assertTrue(found("PL | TVN", " pl  tvn "))
        assertFalse(found("PL: TVP 1", "tvp polsat"))
    }

    @Test fun `le mot entier passe avant`() {
        fun rank(name: String, query: String) = SearchText.rank(SearchText.fold(name), SearchText.words(query))
        assertEquals(0, rank("PL: TVN HD", "pl"))
        assertEquals(0, rank("PL | OGÓLNE", "pl"))
        assertEquals(0, rank("PLAY PL", "pl"))
        assertEquals(1, rank("FR: CANAL PLAY 3", "pl"))
        assertEquals(2, rank("DISCOVERY EXPLORER", "pl"))
        assertEquals(-1, rank("FR: TF1", "pl"))
        assertEquals(1, rank("PL: POLSAT", "pl pol"))
    }

    @Test fun `pays demande`() {
        for (q in listOf("pl", "PL ", "pol", "pologne", "polo", "polska", "poland")) assertEquals(q, setOf("PL"), Countries.search(q).minus("PF"))
        assertEquals(setOf("FR"), Countries.search("fr"))
        assertEquals(emptySet<String>(), Countries.search("tvn"))
        assertEquals(emptySet<String>(), Countries.search("p"))
    }

    @Test fun `autres alphabets`() {
        assertTrue(found("قناة الجزيرة", "الجزيرة"))
    }
}
