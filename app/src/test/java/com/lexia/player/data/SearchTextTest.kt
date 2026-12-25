package com.lexia.player.data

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

    @Test fun `autres alphabets`() {
        assertTrue(found("قناة الجزيرة", "الجزيرة"))
    }
}
