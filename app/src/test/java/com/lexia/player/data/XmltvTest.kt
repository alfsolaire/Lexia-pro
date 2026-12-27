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

    private fun titles(xml: String, charset: java.nio.charset.Charset = Charsets.UTF_8) =
        Xmltv.parse(xml.toByteArray(charset).inputStream(), setOf("a&b"), now)["a&b"].orEmpty().map { it.title to it.description }

    private val slot = "start='20261224193000 +0000' stop=\"20261224210000 +0000\""

    @Test fun ecritures_xml_possibles() {
        // Commentaire, sous-titre avant le titre, texte brut, balise fermée d'avance.
        val first = """<tv><!-- <programme $slot channel="A&amp;B"><title>Commentaire</title></programme> -->
            <programme channel="A&amp;B" $slot><sub-title>Pas lui</sub-title><title lang="fr"><![CDATA[Tom & <Jerry>]]></title><desc/></programme></tv>"""
        assertEquals(listOf("Tom & <Jerry>" to null), titles(first))
        // Apostrophes, entités, retour à la ligne dans la balise, titre en deux langues.
        val second = """<tv><programme $slot channel='A&#38;B'
              ><title>L&apos;&#xE9;t&#233; &inconnu; &amp;lt;</title><title>Autre langue</title><desc>  Un  </desc></programme></tv>"""
        assertEquals(listOf("L'été &inconnu; &lt;" to "Un"), titles(second))
    }

    @Test fun autre_encodage() {
        val xml = """<?xml version="1.0" encoding="ISO-8859-1"?><tv><programme $slot channel="A&amp;B"><title>Été</title></programme></tv>"""
        assertEquals("Été", titles(xml, Charsets.ISO_8859_1).single().first)
    }

    @Test fun fichier_coupe_ou_qui_n_est_pas_un_guide() {
        val ok = """<tv><programme $slot channel="A&amp;B"><title>Bon</title></programme>"""
        assertEquals("Bon", titles("$ok<programme $slot channel=\"A&amp;B\"><title>Coup").single().first)
        org.junit.Assert.assertThrows(java.io.IOException::class.java) { titles("<html><body>Erreur</body></html>") }
        org.junit.Assert.assertThrows(java.io.IOException::class.java) { titles("") }
    }

    /** Les balises tombent à cheval sur deux lectures de 64 Ko. */
    @Test fun gros_fichier() {
        val xml = buildString {
            append("<tv>")
            for (i in 0 until 3_000) append("""<programme $slot channel="autre$i"><title>T$i</title><desc>${"x".repeat(i % 97)}</desc></programme>""")
            append("</tv>")
        }
        val all = Xmltv.parse(xml.byteInputStream(), (0 until 3_000 step 2).mapTo(HashSet()) { "autre$it" }, now)
        assertEquals(1_500, all.size)
        for (i in 0 until 3_000 step 2) assertEquals("T$i" to "x".repeat(i % 97).ifEmpty { null }, all["autre$i"]!!.single().let { it.title to it.description })
    }

    @Test fun annees_bissextiles() {
        for ((text, iso) in listOf("20240229120000 +0000" to "2024-02-29T12:00:00Z", "20270301003000 +0100" to "2027-02-28T23:30:00Z", "20000101000000 Z" to "2000-01-01T00:00:00Z"))
            assertEquals(java.time.Instant.parse(iso).toEpochMilli(), Xmltv.parseTime(text))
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
