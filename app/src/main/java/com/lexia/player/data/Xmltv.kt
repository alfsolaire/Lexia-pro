package com.lexia.player.data

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.BufferedInputStream
import java.io.InputStream
import java.io.StringReader
import java.util.TimeZone
import java.util.GregorianCalendar
import java.util.zip.GZIPInputStream
import javax.xml.parsers.SAXParserFactory

/**
 * Guide des programmes au format XMLTV, indiqué par les playlists M3U (#EXTM3U url-tvg="…").
 * Lu au fil de l'eau : ces fichiers dépassent souvent 100 Mo, on ne garde que les chaînes de la playlist
 * et les prochaines heures. Rien d'Android ici : testé sur la JVM (src/test).
 */
object Xmltv {
    const val AHEAD_MS = 6 * 60 * 60 * 1000L
    const val MAX_DESCRIPTION = 240

    /** Adresses du guide annoncées dans la première ligne de la playlist. */
    fun guideUrls(header: String): List<String> =
        Regex("""(?:url-tvg|x-tvg-url|tvg-url)="([^"]*)"""", RegexOption.IGNORE_CASE).findAll(header)
            .flatMap { it.groupValues[1].split(',') }.map { it.trim() }
            .filter { it.startsWith("http://", true) || it.startsWith("https://", true) }.distinct().toList()

    /** Nom ou identifiant comparable : sans casse ni espaces. */
    fun normalize(s: String): String = s.lowercase().filter { !it.isWhitespace() }

    /** [wanted] : identifiants et noms normalisés de la playlist. Résultat : émissions par clé de [wanted]. */
    fun parse(input: InputStream, wanted: Set<String>, now: Long, maxDescription: Int = MAX_DESCRIPTION): Map<String, List<EpgEntry>> {
        val stream = unzip(input)
        val handler = Handler(wanted, GuideGrid.base(now), now + AHEAD_MS, maxDescription)
        SAXParserFactory.newInstance().newSAXParser().parse(InputSource(stream), handler)
        return handler.result.mapValues { (_, list) -> list.sortedBy { it.start }.distinctBy { it.start } }
    }

    /** Guide public : toutes ses chaînes, retrouvées par leur nom simplifié ([PublicGuides.key]). */
    fun parseAll(input: InputStream, now: Long): Map<String, List<EpgEntry>> {
        val handler = Handler(null, GuideGrid.base(now), now + AHEAD_MS, MAX_DESCRIPTION)
        SAXParserFactory.newInstance().newSAXParser().parse(InputSource(unzip(input)), handler)
        return handler.result.mapValues { (_, list) -> list.sortedBy { it.start }.distinctBy { it.start } }
    }

    private fun unzip(input: InputStream): InputStream {
        val b = BufferedInputStream(input, 64 * 1024)
        b.mark(2)
        val gz = b.read() == 0x1f && b.read() == 0x8b
        b.reset()
        return if (gz) GZIPInputStream(b, 64 * 1024) else b
    }

    /** « 20261224203000 +0100 » (secondes et décalage facultatifs, UTC par défaut). */
    fun parseTime(value: String?): Long? {
        val v = value?.trim() ?: return null
        val digits = v.takeWhile { it.isDigit() }
        if (digits.length < 12) return null
        fun n(from: Int, to: Int) = digits.substring(from, to).toInt()
        val calendar = GregorianCalendar(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(n(0, 4), n(4, 6) - 1, n(6, 8), n(8, 10), n(10, 12), if (digits.length >= 14) n(12, 14) else 0)
        }
        val zone = v.substring(digits.length).trim()
        val offset = Regex("""([+-])(\d{2}):?(\d{2})""").matchEntire(zone)?.destructured?.let { (sign, h, m) ->
            (h.toInt() * 60 + m.toInt()) * 60_000L * (if (sign == "-") -1 else 1)
        } ?: 0L
        return calendar.timeInMillis - offset
    }

    private class Handler(val wanted: Set<String>?, val from: Long, val to: Long, val maxDescription: Int) : DefaultHandler() {
        val result = HashMap<String, MutableList<EpgEntry>>()

        /** Identifiant du guide → clés de la playlist (par identifiant, sinon par nom affiché). */
        private val keys = HashMap<String, MutableSet<String>>()
        private var channel: String? = null
        private var programme: Set<String>? = null
        private var source = ""

        /** Guide public : la première chaîne qui a un programme garde le nom (« TVP » et « TVP HD »). */
        private val owner = HashMap<String, String>()
        private var start = 0L
        private var end = 0L
        private var title: String? = null
        private var description: String? = null
        private val text = StringBuilder()
        private var capture = false

        // Jamais de fichier externe (DTD) chargé.
        override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(StringReader(""))

        override fun startElement(uri: String?, local: String?, qName: String, a: Attributes) {
            when (qName) {
                "channel" -> channel = a.getValue("id")?.also { id -> link(id, id) }
                "display-name" -> capture = channel != null
                "programme" -> {
                    programme = null
                    val id = a.getValue("channel") ?: return
                    link(id, id)
                    val target = keys[id]?.takeIf { it.isNotEmpty() } ?: return
                    start = parseTime(a.getValue("start")) ?: return
                    end = parseTime(a.getValue("stop")) ?: (start + 60 * 60 * 1000L)
                    if (end <= from || start >= to) return
                    title = null
                    description = null
                    programme = target
                    source = id
                }
                "title" -> capture = programme != null && title == null
                "desc" -> capture = maxDescription > 0 && programme != null && description == null
            }
            if (capture) text.setLength(0)
        }

        override fun characters(ch: CharArray, s: Int, length: Int) {
            if (capture && text.length < 2000) text.append(ch, s, length)
        }

        override fun endElement(uri: String?, local: String?, qName: String) {
            when (qName) {
                "display-name" -> if (capture) channel?.let { link(it, text.toString()) }
                "channel" -> channel = null
                "title" -> if (capture) title = text.toString().trim().ifEmpty { null }
                "desc" -> if (capture) description = text.toString().trim().take(maxDescription).ifEmpty { null }
                "programme" -> {
                    val target = programme
                    val name = title
                    if (target != null && name != null) {
                        val entry = EpgEntry(name, description, start, end)
                        target.forEach { if (wanted != null || owner.getOrPut(it) { source } == source) result.getOrPut(it) { ArrayList(8) }.add(entry) }
                    }
                    programme = null
                }
                else -> return
            }
            capture = false
        }

        private fun link(id: String, name: String) {
            val key = if (wanted == null) PublicGuides.key(name) else normalize(name)
            if (key.isNotEmpty() && (wanted == null || key in wanted)) keys.getOrPut(id) { HashSet(2) }.add(key)
        }
    }
}
