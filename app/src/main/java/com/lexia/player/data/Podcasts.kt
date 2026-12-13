package com.lexia.player.data

import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.xmlpull.v1.XmlPullParser
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale

/** Un podcast : identifié par l'adresse de son flux RSS. */
data class Podcast(val feedUrl: String, val title: String, val author: String?, val artwork: String?)

data class PodcastEpisode(
    val title: String,
    val url: String,
    val mimeType: String?,
    val date: Long?,
    val durationSec: Long?,
    val description: String?,
    val artwork: String?,
)

data class PodcastFeed(val podcast: Podcast, val description: String?, val episodes: List<PodcastEpisode>)

/** Annuaire public Apple Podcasts : tendances, catégories, recherche (sans clé d'API). */
object PodcastDirectory {
    /** Catégories Apple Podcasts proposées, dans l'ordre des noms traduits (Strings.podcastCategories). */
    val categoryIds = listOf(1489, 1303, 1324, 1321, 1487, 1488, 1545, 1512, 1304, 1318, 1305, 1301)

    private val country: String
        get() = Locale.getDefault().country.lowercase().takeIf { it.length == 2 } ?: "fr"

    suspend fun trending(): List<Podcast> {
        val json = Http.get("https://rss.applemarketingtools.com/api/v2/$country/podcasts/top/50/podcasts.json")
        val results = (JSONTokener(json).nextValue() as? JSONObject)?.optJSONObject("feed")?.optJSONArray("results")
            ?: throw IptvError(IptvError.Kind.NOT_PLAYLIST, "apple top: no results")
        return lookup(results.objects().mapNotNull { it.optString("id").ifEmpty { null } })
    }

    /** Classement d'une catégorie ; si l'ancien classement Apple ne répond plus, recherche par son nom. */
    suspend fun category(genreId: Int, name: String): List<Podcast> {
        val ids = runCatching {
            val json = Http.get("https://itunes.apple.com/$country/rss/toppodcasts/limit=50/genre=$genreId/json")
            val entries = (JSONTokener(json).nextValue() as? JSONObject)?.optJSONObject("feed")?.optJSONArray("entry")
            entries?.objects()?.mapNotNull {
                it.optJSONObject("id")?.optJSONObject("attributes")?.optString("im:id")?.ifEmpty { null }
            }.orEmpty()
        }.getOrDefault(emptyList())
        return if (ids.isNotEmpty()) lookup(ids) else search(name)
    }

    suspend fun search(term: String): List<Podcast> {
        val q = URLEncoder.encode(term.trim(), "UTF-8")
        val json = Http.get("https://itunes.apple.com/search?media=podcast&entity=podcast&limit=50&country=$country&term=$q")
        return parseResults(json)
    }

    private suspend fun lookup(ids: List<String>): List<Podcast> {
        if (ids.isEmpty()) return emptyList()
        val json = Http.get("https://itunes.apple.com/lookup?entity=podcast&country=$country&id=" + ids.take(50).joinToString(","))
        val byId = parseResults(json, keepId = true)
        // Garde l'ordre du classement.
        return ids.mapNotNull { id -> byId.firstOrNull { it.first == id }?.second }
    }

    private fun parseResults(json: String): List<Podcast> = parseResults(json, keepId = true).map { it.second }

    private fun parseResults(json: String, keepId: Boolean): List<Pair<String, Podcast>> {
        val results = (JSONTokener(json).nextValue() as? JSONObject)?.optJSONArray("results") ?: JSONArray()
        return results.objects().mapNotNull { r ->
            val feed = r.optString("feedUrl").ifEmpty { null } ?: return@mapNotNull null
            val podcast = Podcast(
                feedUrl = feed,
                title = r.optString("collectionName").ifEmpty { r.optString("trackName") },
                author = r.optString("artistName").ifEmpty { null },
                artwork = r.optString("artworkUrl600").ifEmpty { r.optString("artworkUrl100") }.ifEmpty { null },
            )
            r.optString("collectionId") to podcast
        }.distinctBy { it.second.feedUrl }
    }

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
}

/** Lecture des flux RSS de podcasts (avec un petit cache en mémoire). */
object PodcastFeeds {
    private val mutex = Mutex()
    private val cache = mutableMapOf<String, Pair<Long, PodcastFeed>>()
    private const val CACHE_MS = 10 * 60 * 1000L

    suspend fun load(feedUrl: String, force: Boolean = false): PodcastFeed {
        val now = System.currentTimeMillis()
        mutex.withLock {
            val cached = cache[feedUrl]
            if (!force && cached != null && now - cached.first < CACHE_MS) return cached.second
        }
        val text = Http.get(feedUrl)
        val feed = withContext(Dispatchers.Default) { parse(feedUrl, text) }
        mutex.withLock { cache[feedUrl] = now to feed }
        return feed
    }

    fun parse(feedUrl: String, text: String): PodcastFeed {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        try {
            parser.setInput(text.reader())
        } catch (e: Exception) {
            throw IptvError(IptvError.Kind.NOT_PLAYLIST, "not RSS")
        }
        var sawRss = false
        var channelTitle: String? = null
        var channelAuthor: String? = null
        var channelImage: String? = null
        var channelDescription: String? = null
        val episodes = ArrayList<PodcastEpisode>()

        var inItem = false
        var inImage = false
        var title: String? = null
        var url: String? = null
        var mime: String? = null
        var date: Long? = null
        var duration: Long? = null
        var description: String? = null
        var itemImage: String? = null

        try {
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                val name = parser.name
                when (event) {
                    XmlPullParser.START_TAG -> when (name) {
                        "rss", "channel" -> sawRss = true
                        "item" -> {
                            inItem = true
                            title = null; url = null; mime = null; date = null; duration = null; description = null; itemImage = null
                        }
                        "image" -> inImage = true
                        "itunes:image" -> parser.getAttributeValue(null, "href")?.let {
                            if (inItem) itemImage = it else if (channelImage == null) channelImage = it
                        }
                        "enclosure" -> if (inItem) {
                            url = parser.getAttributeValue(null, "url")
                            mime = parser.getAttributeValue(null, "type")
                        }
                        "title" -> {
                            val t = parser.nextText().trim()
                            if (inItem) title = t else if (!inImage && channelTitle == null) channelTitle = t
                        }
                        "url" -> if (inImage && !inItem) {
                            val u = parser.nextText().trim()
                            if (channelImage == null && u.isNotEmpty()) channelImage = u
                        }
                        "itunes:author" -> {
                            val a = parser.nextText().trim()
                            if (!inItem && channelAuthor == null && a.isNotEmpty()) channelAuthor = a
                        }
                        "pubDate" -> if (inItem) date = parseDate(parser.nextText().trim())
                        "itunes:duration" -> if (inItem) duration = parseDuration(parser.nextText().trim())
                        "description", "itunes:summary" -> {
                            val d = cleanText(parser.nextText())
                            if (inItem) { if (description == null) description = d } else if (channelDescription == null) channelDescription = d
                        }
                    }
                    XmlPullParser.END_TAG -> when (name) {
                        "image" -> inImage = false
                        "item" -> {
                            inItem = false
                            val u = url
                            if (!u.isNullOrBlank()) {
                                episodes += PodcastEpisode(title ?: "", u, mime, date, duration, description, itemImage)
                            }
                        }
                    }
                }
                event = parser.next()
            }
        } catch (e: IptvError) {
            throw e
        } catch (e: Exception) {
            if (!sawRss) throw IptvError(IptvError.Kind.NOT_PLAYLIST, "not RSS")
            // Flux partiellement illisible : on garde les épisodes déjà lus.
        }
        if (!sawRss) throw IptvError(IptvError.Kind.NOT_PLAYLIST, "not RSS")
        if (episodes.isEmpty()) throw IptvError(IptvError.Kind.EMPTY, "0 episodes")
        val podcast = Podcast(feedUrl, channelTitle ?: feedUrl, channelAuthor, channelImage)
        return PodcastFeed(podcast, channelDescription, episodes.sortedByDescending { it.date ?: 0L })
    }

    private val DATE_FORMATS = listOf(
        "EEE, dd MMM yyyy HH:mm:ss Z", "EEE, d MMM yyyy HH:mm:ss Z", "dd MMM yyyy HH:mm:ss Z",
        "EEE, dd MMM yyyy HH:mm:ss zzz", "EEE, dd MMM yyyy HH:mm Z",
    )

    private fun parseDate(value: String): Long? {
        for (f in DATE_FORMATS) {
            runCatching { SimpleDateFormat(f, Locale.US).parse(value)?.time }.getOrNull()?.let { return it }
        }
        return null
    }

    /** « 3600 », « 59:30 » ou « 1:02:03 » → secondes. */
    private fun parseDuration(value: String): Long? {
        val parts = value.split(':').map { it.trim().toLongOrNull() ?: return null }
        return when (parts.size) {
            1 -> parts[0]
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> null
        }
    }

    private fun cleanText(html: String): String =
        html.replace(Regex("<[^>]+>"), " ").replace("&nbsp;", " ").replace("&amp;", "&")
            .replace("&quot;", "\"").replace("&#39;", "'").replace(Regex("\\s+"), " ").trim()
}
