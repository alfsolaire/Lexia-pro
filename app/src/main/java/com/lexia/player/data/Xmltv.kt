package com.lexia.player.data

import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.Charset
import java.util.zip.GZIPInputStream

/**
 * Guide des programmes au format XMLTV, indiqué par les playlists M3U (#EXTM3U url-tvg="…").
 * Lu au fil de l'eau : ces fichiers dépassent souvent 100 Mo, on ne garde que les chaînes de la playlist
 * et les prochaines heures. Rien d'Android ici : testé sur la JVM (src/test).
 *
 * Depuis la 1.19.0, le fichier est lu octet par octet au lieu de passer par l'analyseur XML d'Android, qui fabriquait
 * un texte pour chaque balise d'émissions aussitôt jetées (autres jours, chaînes absentes de la liste).
 */
object Xmltv {
    const val AHEAD_MS = 6 * 60 * 60 * 1000L
    const val MAX_DESCRIPTION = 240
    private const val MAX_TITLE = 300
    private const val MAX_TAG = 64 * 1024
    private const val MAX_BODY = 1024 * 1024

    /** Adresses du guide annoncées dans la première ligne de la playlist. */
    fun guideUrls(header: String): List<String> =
        Regex("""(?:url-tvg|x-tvg-url|tvg-url)="([^"]*)"""", RegexOption.IGNORE_CASE).findAll(header)
            .flatMap { it.groupValues[1].split(',') }.map { it.trim() }
            .filter { it.startsWith("http://", true) || it.startsWith("https://", true) }.distinct().toList()

    /** Nom ou identifiant comparable : sans casse ni espaces. */
    fun normalize(s: String): String = s.lowercase().filter { !it.isWhitespace() }

    /**
     * [wanted] : identifiants et noms normalisés de la playlist. Résultat : émissions des prochaines heures par clé de [wanted].
     * [archive] reçoit en plus celles des [GuideCache.AHEAD_MS] suivantes, pour les relire sans retélécharger.
     */
    fun parse(input: InputStream, wanted: Set<String>, now: Long, maxDescription: Int = MAX_DESCRIPTION, archive: GuideArchive? = null): Map<String, List<EpgEntry>> =
        Reader(unzip(input), wanted, now, maxDescription, archive).read()

    /** Guide public : toutes ses chaînes, retrouvées par leur nom simplifié ([PublicGuides.key]). */
    fun parseAll(input: InputStream, now: Long, archive: GuideArchive? = null): Map<String, List<EpgEntry>> =
        Reader(unzip(input), null, now, MAX_DESCRIPTION, archive).read()

    /** Dans l'ordre, une seule émission par heure de début. */
    fun sorted(guide: Map<String, List<EpgEntry>>): Map<String, List<EpgEntry>> =
        guide.mapValues { (_, list) -> list.sortedBy { it.start }.distinctBy { it.start } }

    private fun unzip(input: InputStream): InputStream {
        val b = BufferedInputStream(input, 64 * 1024)
        b.mark(2)
        val gz = b.read() == 0x1f && b.read() == 0x8b
        b.reset()
        return if (gz) GZIPInputStream(b, 64 * 1024) else b
    }

    /** « 20261224203000 +0100 » (secondes et décalage facultatifs, UTC par défaut). */
    fun parseTime(value: String?): Long? = value?.toByteArray(Charsets.UTF_8)?.let { parseTime(it, 0, it.size) }

    /** Sans objet créé : appelée deux fois par émission, soit des centaines de milliers de fois. */
    internal fun parseTime(b: ByteArray, from: Int, to: Int): Long? {
        var i = from
        while (i < to && b[i] <= SPACE) i++
        val first = i
        while (i < to && b[i] in ZERO..NINE) i++
        val digits = i - first
        if (digits < 12) return null
        fun n(at: Int, length: Int): Int {
            var v = 0
            for (k in first + at until first + at + length) v = v * 10 + (b[k] - ZERO)
            return v
        }
        val seconds = n(8, 2) * 3600L + n(10, 2) * 60L + (if (digits >= 14) n(12, 2) else 0)
        val utc = (days(n(0, 4), n(4, 2), n(6, 2)) * 86_400L + seconds) * 1000L
        while (i < to && b[i] <= SPACE) i++
        val sign = if (i < to && b[i] == '+'.code.toByte()) 1 else if (i < to && b[i] == '-'.code.toByte()) -1 else return utc
        i++
        var offset = 0
        var count = 0
        while (i < to && count < 4) {
            if (b[i] in ZERO..NINE) { offset = offset * 10 + (b[i] - ZERO); count++ } else if (b[i] != ':'.code.toByte()) break
            i++
        }
        if (count < 4) return utc
        return utc - sign * (offset / 100 * 60 + offset % 100) * 60_000L
    }

    /** Jours depuis le 1er janvier 1970 (calendrier grégorien). */
    private fun days(year: Int, month: Int, day: Int): Long {
        val y = if (month <= 2) year - 1 else year
        val era = y / 400
        val yearOfEra = y - era * 400
        val dayOfYear = (153 * (month + (if (month > 2) -3 else 9)) + 2) / 5 + day - 1
        return era * 146_097L + (yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear) - 719_468L
    }

    private const val SPACE = 32.toByte()
    private const val ZERO = 48.toByte()
    private const val NINE = 57.toByte()

    /** Octets gardés d'une balise ou d'une émission. */
    private class Bytes {
        var data = ByteArray(4096)
        var size = 0
        fun add(b: Int) {
            if (size == data.size) data = data.copyOf(size * 2)
            data[size++] = b.toByte()
        }
        fun find(what: ByteArray, from: Int, to: Int = size): Int {
            var i = from
            while (i <= to - what.size) {
                var k = 0
                while (k < what.size && data[i + k] == what[k]) k++
                if (k == what.size) return i
                i++
            }
            return -1
        }
        fun same(from: Int, to: Int, other: ByteArray): Boolean {
            if (to - from != other.size) return false
            for (k in other.indices) if (data[from + k] != other[k]) return false
            return true
        }
    }

    private class Reader(val input: InputStream, val wanted: Set<String>?, now: Long, val maxDescription: Int, val archive: GuideArchive?) {
        private val from = GuideGrid.base(now)
        private val shownUntil = now + AHEAD_MS
        private val keptUntil = if (archive == null) shownUntil else now + GuideCache.AHEAD_MS
        private val result = HashMap<String, MutableList<EpgEntry>>()

        /** Identifiant du guide → clés de la playlist (par identifiant, sinon par nom affiché). */
        private val keys = HashMap<String, MutableSet<String>>()

        /** Guide public : la première chaîne qui a un programme garde le nom (« TVP » et « TVP HD »). */
        private val owner = HashMap<String, String>()
        private var charset: Charset = Charsets.UTF_8
        private val buffer = ByteArray(64 * 1024)
        private var at = 0
        private var end = 0
        private val tag = Bytes()
        private val body = Bytes()

        // Les émissions d'une chaîne se suivent : on ne recherche ses clés qu'au changement de chaîne.
        private var lastId = ByteArray(0)
        private var lastSource = ""
        private var lastKeys: Set<String> = emptySet()

        private fun next(): Int {
            if (at == end) {
                end = input.read(buffer, 0, buffer.size)
                at = 0
                if (end <= 0) { end = 0; return -1 }
            }
            return buffer[at++].toInt() and 0xff
        }

        /** Avance juste après le prochain « < ». false : fin du fichier. */
        private fun toTag(): Boolean {
            while (true) {
                val b = buffer
                val e = end
                var i = at
                while (i < e && b[i] != LT) i++
                if (i < e) { at = i + 1; return true }
                at = e
                if (next() < 0) return false
                at--
            }
        }

        fun read(): Map<String, List<EpgEntry>> {
            var guide = false
            while (toTag()) {
                readName()
                when {
                    tag.same(0, tag.size, PROGRAMME) -> { guide = true; programme() }
                    tag.same(0, tag.size, CHANNEL) -> { guide = true; channel() }
                    tag.same(0, tag.size, TV) -> guide = true
                    tag.size > 0 && tag.data[0] == '?'.code.toByte() -> declaration()
                    tag.size > 0 && tag.data[0] == '!'.code.toByte() -> skipSpecial()
                }
            }
            if (!guide) throw IOException("not XMLTV")
            return sorted(result)
        }

        /** Nom de la balise dans [tag] ; le caractère qui suit n'est pas consommé. */
        private fun readName() {
            tag.size = 0
            while (tag.size < 16) {
                val c = next()
                if (c < 0) return
                if (c <= 32 || c == '>'.code || c == '/'.code && tag.size > 0) { at--; return }
                tag.add(c)
                if (tag.size == 3 && tag.data[0] == '!'.code.toByte()) return
            }
        }

        /** Attributs de la balise dans [tag], jusqu'à son « > ». true : balise déjà fermée (« /> »). */
        private fun readAttributes(): Boolean {
            tag.size = 0
            var quote = 0
            var last = 0
            while (true) {
                val c = next()
                if (c < 0) return true
                if (quote != 0) { if (c == quote) quote = 0 } else if (c == '"'.code || c == '\''.code) quote = c else if (c == '>'.code) return last == '/'.code
                tag.add(c)
                last = c
                if (tag.size > MAX_TAG) return true // guillemet jamais fermé
            }
        }

        private var valueStart = 0
        private var valueEnd = 0

        /** Cherche l'attribut [name] dans [tag] : sa valeur va de [valueStart] à [valueEnd]. */
        private fun attribute(name: ByteArray): Boolean {
            val d = tag.data
            var i = 0
            while (i < tag.size) {
                while (i < tag.size && d[i] <= SPACE) i++
                val start = i
                while (i < tag.size && d[i] != EQUALS && d[i] > SPACE) i++
                val stop = i
                while (i < tag.size && d[i] != DOUBLE && d[i] != SIMPLE) i++
                if (i >= tag.size) return false
                val quote = d[i++]
                valueStart = i
                while (i < tag.size && d[i] != quote) i++
                valueEnd = i++
                if (tag.same(start, stop, name)) return true
            }
            return false
        }

        /** <?xml version="1.0" encoding="…"?> */
        private fun declaration() {
            readAttributes()
            if (attribute(ENCODING)) charset = runCatching { Charset.forName(String(tag.data, valueStart, valueEnd - valueStart, Charsets.US_ASCII)) }.getOrDefault(Charsets.UTF_8)
        }

        /** Après « <!- » ou « <![ » : commentaire ou texte brut, dont les « < » ne comptent pas. */
        private fun skipSpecial() {
            if (tag.size < 3) return
            val close = when (tag.data[1].toInt()) { '-'.code -> '-'.code; '['.code -> ']'.code; else -> return }
            var run = 0
            while (true) {
                val c = next()
                if (c < 0) return
                if (c == '>'.code && run >= 2) return
                run = if (c == close) run + 1 else 0
            }
        }

        private fun channel() {
            val closed = readAttributes()
            if (!attribute(ID)) return
            val id = decode(tag, valueStart, valueEnd)
            link(id, id)
            if (closed) return
            readBody(END_CHANNEL)
            var i = 0
            while (true) {
                val (start, stop) = element(DISPLAY_NAME, i) ?: return
                link(id, decode(body, start, stop))
                i = stop
            }
        }

        private fun programme() {
            val closed = readAttributes()
            if (!attribute(START)) return
            val start = parseTime(tag.data, valueStart, valueEnd) ?: return
            if (start >= keptUntil) return
            val stop = if (attribute(STOP)) parseTime(tag.data, valueStart, valueEnd) else null
            val finish = stop ?: (start + 60 * 60 * 1000L)
            if (finish <= from || !attribute(CHANNEL)) return
            if (!tag.same(valueStart, valueEnd, lastId)) {
                lastId = tag.data.copyOfRange(valueStart, valueEnd)
                lastSource = decode(tag, valueStart, valueEnd)
                if (lastSource !in keys) link(lastSource, lastSource)
                lastKeys = keys[lastSource].orEmpty()
            }
            if (lastKeys.isEmpty() || closed) return
            readBody(END_PROGRAMME)
            val title = text(TITLE, MAX_TITLE) ?: return
            val target = if (wanted != null) lastKeys else lastKeys.filterTo(HashSet(2)) { owner.getOrPut(it) { lastSource } == lastSource }
            if (target.isEmpty()) return
            val entry = EpgEntry(title, if (maxDescription > 0) text(DESC, maxDescription) else null, start, finish)
            if (start < shownUntil) target.forEach { result.getOrPut(it) { ArrayList(8) }.add(entry) }
            archive?.add(target, entry)
        }

        /** Contenu de l'élément dans [body], jusqu'à sa balise de fin [close]. */
        private fun readBody(close: ByteArray) {
            body.size = 0
            while (true) {
                val c = next()
                // Fin de fichier, ou émission jamais refermée.
                if (c < 0 || body.size > MAX_BODY) return
                body.add(c)
                if (c == '['.code && body.size >= 3 && body.data[body.size - 2] == '!'.code.toByte() && body.data[body.size - 3] == LT) {
                    // <![CDATA[ … ]]> : gardé tel quel, [decode] l'ouvre.
                    var run = 0
                    while (true) {
                        val t = next()
                        if (t < 0 || body.size > MAX_BODY) return
                        body.add(t)
                        if (t == '>'.code && run >= 2) break
                        run = if (t == ']'.code) run + 1 else 0
                    }
                } else if (c == '>'.code && body.size >= close.size && body.same(body.size - close.size, body.size, close)) {
                    body.size -= close.size
                    return
                }
            }
        }

        /** Texte du premier élément [name] de [body] à partir de [from] : début et fin. Null : absent. */
        private fun element(name: ByteArray, from: Int): Pair<Int, Int>? {
            var i = from
            while (true) {
                i = body.find(name, i)
                if (i < 0) return null
                val after = i + name.size
                val opened = i > 0 && body.data[i - 1] == LT && after < body.size && (body.data[after] <= SPACE || body.data[after] == GT || body.data[after] == SLASH)
                i = after
                if (!opened) continue
                while (i < body.size && body.data[i] != GT) i++
                if (i >= body.size || body.data[i - 1] == SLASH) continue
                val start = i + 1
                var stop = start
                while (true) {
                    stop = body.find(name, stop)
                    if (stop < 0) return null
                    if (stop >= start + 2 && body.data[stop - 1] == SLASH && body.data[stop - 2] == LT) return start to stop - 2
                    stop += name.size
                }
            }
        }

        private fun text(name: ByteArray, max: Int): String? {
            val (start, stop) = element(name, 0) ?: return null
            // Un caractère fait 4 octets au plus, une entité une dizaine : inutile de décoder un résumé de 3 000 signes.
            return decode(body, start, minOf(stop, start + max * 10)).trim().take(max).ifEmpty { null }
        }

        private fun decode(b: Bytes, from: Int, to: Int): String {
            val raw = String(b.data, from, to - from, charset)
            return if (raw.indexOf('&') < 0 && raw.indexOf('<') < 0) raw else unescape(raw)
        }

        private fun link(id: String, name: String) {
            val key = if (wanted == null) PublicGuides.key(name) else normalize(name)
            if (key.isNotEmpty() && (wanted == null || key in wanted)) keys.getOrPut(id) { HashSet(2) }.add(key)
        }
    }

    private val entities = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'")

    /** Entités (&amp;, &#233;, &#xE9;) et sections CDATA. */
    internal fun unescape(raw: String): String {
        val out = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '<') {
                if (raw.startsWith("<![CDATA[", i)) {
                    val stop = raw.indexOf("]]>", i).let { if (it < 0) raw.length else it }
                    out.append(raw, i + 9, stop)
                    i = stop + 3
                } else {
                    i = raw.indexOf('>', i).let { if (it < 0) raw.length else it + 1 }
                }
                continue
            }
            if (c == '&') {
                val stop = raw.indexOf(';', i)
                val value = if (stop < 0 || stop - i > 10) null else {
                    val name = raw.substring(i + 1, stop)
                    if (!name.startsWith("#")) entities[name]
                    else (if (name.startsWith("#x", true)) name.drop(2).toIntOrNull(16) else name.drop(1).toIntOrNull())
                        ?.takeIf { Character.isValidCodePoint(it) }?.let { String(Character.toChars(it)) }
                }
                if (value != null) {
                    out.append(value)
                    i = stop + 1
                    continue
                }
            }
            out.append(c)
            i++
        }
        return out.toString()
    }

    private const val LT = '<'.code.toByte()
    private const val GT = '>'.code.toByte()
    private const val SLASH = '/'.code.toByte()
    private const val EQUALS = '='.code.toByte()
    private const val DOUBLE = '"'.code.toByte()
    private const val SIMPLE = '\''.code.toByte()
    private fun ascii(s: String) = s.toByteArray(Charsets.US_ASCII)
    private val TV = ascii("tv")
    private val PROGRAMME = ascii("programme")
    private val CHANNEL = ascii("channel")
    private val DISPLAY_NAME = ascii("display-name")
    private val TITLE = ascii("title")
    private val DESC = ascii("desc")
    private val ID = ascii("id")
    private val START = ascii("start")
    private val STOP = ascii("stop")
    private val ENCODING = ascii("encoding")
    private val END_CHANNEL = ascii("</channel>")
    private val END_PROGRAMME = ascii("</programme>")
}
