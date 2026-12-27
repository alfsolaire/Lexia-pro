package com.lexia.player.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class GuideCacheTest {
    @get:Rule val folder = TemporaryFolder()
    private val hour = 60 * 60 * 1000L
    private val now = Xmltv.parseTime("20261224200000 +0000")!!
    private val source = "http://exemple/xmltv.php?username=moi&password=secret"

    @Before fun open() { GuideCache.dir = File(folder.root, "guide") }
    @After fun close() { GuideCache.dir = null }

    private fun entry(title: String, start: Long) = EpgEntry(title, "Résumé $title", start, start + hour)

    private fun save() {
        val w = GuideCache.writer(source, now)!!
        w.add(setOf("une.fr", "une"), entry("Soir", now))
        w.add(setOf("une.fr", "une"), entry("Demain", now + 20 * hour))
        w.add(setOf("deux.fr"), EpgEntry("Sans résumé", null, now + hour, now + 2 * hour))
        w.keep()
    }

    @Test fun relit_les_prochaines_heures() {
        save()
        val saved = GuideCache.read(source, now)!!
        assertEquals(now, saved.at)
        assertEquals(setOf("une.fr", "une", "deux.fr"), saved.guide.keys)
        assertEquals(listOf(entry("Soir", now)), saved.guide["une"])
        assertNull(saved.guide["deux.fr"]!![0].description)
    }

    @Test fun le_lendemain_montre_les_programmes_du_lendemain() {
        save()
        assertEquals(listOf("Demain"), GuideCache.read(source, now + 20 * hour)!!.guide["une"]!!.map { it.title })
        assertNull(GuideCache.read(source, now + 25 * hour))
        assertNull(GuideCache.read(source, now - hour))
    }

    @Test fun ni_adresse_ni_mot_de_passe_sur_l_appareil() {
        save()
        val file = GuideCache.dir!!.listFiles()!!.single()
        assertFalse(file.name.contains("secret"))
        val text = file.readBytes().toString(Charsets.ISO_8859_1)
        assertFalse(text.contains("secret") || text.contains("exemple"))
        assertNull(GuideCache.read("autre adresse", now))
    }

    @Test fun fichier_abime_ou_ecriture_interrompue_ignores() {
        save()
        val file = GuideCache.dir!!.listFiles()!!.single()
        file.writeBytes(file.readBytes().copyOf(60))
        assertNull(GuideCache.read(source, now))
        assertFalse(GuideCache.has(source))
        GuideCache.writer(source, now)!!.drop()
        assertTrue(GuideCache.dir!!.listFiles()!!.isEmpty())
    }

    @Test fun le_guide_lu_et_le_guide_relu_sont_les_memes() {
        val xml = """<tv><channel id="A"><display-name>Une</display-name></channel>
            <programme channel="A" start="20261224193000 +0000" stop="20261224210000 +0000"><title>Un</title><desc>Texte</desc></programme>
            <programme channel="A" start="20261225193000 +0000" stop="20261225210000 +0000"><title>Demain</title></programme></tv>"""
        val w = GuideCache.writer(source, now)!!
        val read = Xmltv.parse(xml.byteInputStream(), setOf("a", "une"), now, archive = w)
        w.keep()
        assertEquals(listOf("Un"), read["une"]!!.map { it.title })
        assertEquals(read, GuideCache.read(source, now)!!.guide)
        assertEquals(listOf("Demain"), GuideCache.read(source, now + 23 * hour)!!.guide["a"]!!.map { it.title })
    }
}
