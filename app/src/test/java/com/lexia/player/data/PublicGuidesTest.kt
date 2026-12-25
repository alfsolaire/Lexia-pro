package com.lexia.player.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class PublicGuidesTest {
    @Test fun `meme chaine, ecritures differentes`() {
        for (n in listOf("PL: TVP 1", "PL - TVP 1", "TVP1", "PL| TVP 1 HD", "TVP 1 FHD PL")) assertEquals(n, "tvp1", PublicGuides.key(n))
        for (n in listOf("FR: CANAL+ FOOT", "Canal+ Foot", "Canal Plus Foot HD")) assertEquals(n, "canal+foot", PublicGuides.key(n))
        assertEquals("tvnfabula", PublicGuides.key("PL - TVN Fabuła"))
    }

    @Test fun `chaines differentes`() {
        assertNotEquals(PublicGuides.key("PL: TVP 1"), PublicGuides.key("PL: TVP 2"))
        assertNotEquals(PublicGuides.key("PL: TVN"), PublicGuides.key("PL: TVN 7"))
        assertEquals("tf1", PublicGuides.key("TF1"))
        assertEquals("m6", PublicGuides.key("FR: M6 HD"))
    }

    @Test fun `deux chaines du guide avec le meme nom ne se melangent pas`() {
        val xml = """<tv><channel id="A"><display-name>TVP</display-name></channel><channel id="B"><display-name>PL: TVP HD</display-name></channel>
            <programme channel="A" start="20261225170000 +0000" stop="20261225180000 +0000"><title>Un</title></programme>
            <programme channel="B" start="20261225173000 +0000" stop="20261225183000 +0000"><title>Deux</title></programme></tv>"""
        val now = Xmltv.parseTime("20261225171000 +0000")!!
        val guide = Xmltv.parseAll(xml.byteInputStream(), now)
        assertEquals(listOf("Un"), guide["tvp"]!!.map { it.title })
    }
}
