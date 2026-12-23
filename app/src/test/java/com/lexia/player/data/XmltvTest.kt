package com.lexia.player.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

class XmltvTest {
    private val now = Xmltv.parseTime("20261224200000 +0000")!!
    private val xml = """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE tv SYSTEM "xmltv.dtd">
<tv>
 <channel id="Une.fr"><display-name>Chaîne Une HD</display-name></channel>
 <channel id="autre"><display-name>Autre</display-name></channel>
 <programme start="20261224193000 +0000" stop="20261224210000 +0000" channel="Une.fr"><title lang="fr">Le Film &amp; la Nuit</title><desc>Un résumé.</desc></programme>
 <programme start="20261224220000 +0100" stop="20261224230000 +0100" channel="Une.fr"><title>Journal</title></programme>
 <programme start="20261224100000 +0000" stop="20261224110000 +0000" channel="Une.fr"><title>Fini</title></programme>
 <programme start="20261226100000 +0000" stop="20261226110000 +0000" channel="Une.fr"><title>Trop loin</title></programme>
 <programme start="20261224193000 +0000" stop="20261224210000 +0000" channel="autre"><title>Pas voulue</title></programme>
</tv>""".toByteArray()

    @Test fun garde_les_chaines_voulues_et_les_prochaines_heures() {
        val g = Xmltv.parse(xml.inputStream(), setOf("une.fr"), now)
        assertEquals(setOf("une.fr"), g.keys)
        assertEquals(listOf("Le Film & la Nuit", "Journal"), g["une.fr"]!!.map { it.title })
        assertEquals("Un résumé.", g["une.fr"]!![0].description)
        assertNull(g["une.fr"]!![1].description)
        assertEquals(now + 60 * 60 * 1000L, g["une.fr"]!![1].start)
    }

    @Test fun retrouve_une_chaine_par_son_nom() {
        val g = Xmltv.parse(xml.inputStream(), setOf(Xmltv.normalize("chaîne une hd")), now)
        assertEquals(2, g.values.single().size)
    }

    @Test fun lit_un_guide_compresse() {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(xml) }
        assertEquals(1, Xmltv.parse(out.toByteArray().inputStream(), setOf("une.fr"), now).size)
    }

    @Test fun heures() {
        assertEquals(now, Xmltv.parseTime("20261224210000 +0100"))
        assertEquals(now, Xmltv.parseTime("202612242000"))
        assertEquals(now, Xmltv.parseTime("20261224150000 -05:00"))
        assertNull(Xmltv.parseTime("demain"))
        assertNull(Xmltv.parseTime(null))
    }

    @Test fun adresses_du_guide() {
        assertEquals(
            listOf("https://a.fr/g.xml.gz", "http://b.fr/g.xml"),
            Xmltv.guideUrls("""#EXTM3U url-tvg="https://a.fr/g.xml.gz,http://b.fr/g.xml" x-tvg-url="https://a.fr/g.xml.gz""""),
        )
        assertTrue(Xmltv.guideUrls("#EXTM3U").isEmpty())
        assertTrue(Xmltv.guideUrls("""#EXTM3U url-tvg="file:///etc/passwd"""").isEmpty())
    }

    @Test fun la_playlist_garde_l_identifiant_du_guide() {
        val item = M3uProvider.parse("#EXTM3U\n#EXTINF:-1 tvg-id=\"Une.fr\" group-title=\"A\",Une\nhttp://x/1.ts").single()
        assertEquals("Une.fr", item.tvgId)
    }
}
