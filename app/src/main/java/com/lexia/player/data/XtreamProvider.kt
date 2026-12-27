package com.lexia.player.data

import com.lexia.player.i18n.S
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.net.URLEncoder

/** Client de l'API « player_api.php » des panneaux Xtream Codes. */
class XtreamProvider(
    server: String,
    private val username: String,
    private val password: String,
    private val liveFormat: String,
) : IptvProvider {

    private val base = normalizeServer(server)
    private val user = Uri.encode(username)
    private val pass = Uri.encode(password)
    private val mutex = Mutex()
    private val cache = mutableMapOf<ContentType, List<Content>>()
    private val epgCache = mutableMapOf<String, Pair<Long, List<EpgEntry>>>()

    private fun api(action: String? = null, extra: String = ""): String {
        val u = URLEncoder.encode(username, "UTF-8")
        val p = URLEncoder.encode(password, "UTF-8")
        val actionPart = if (action != null) "&action=$action" else ""
        return "$base/player_api.php?username=$u&password=$p$actionPart$extra"
    }

    override suspend fun accountInfo(): AccountInfo {
        val text = Http.get(api())
        if (text.isBlank()) throw IptvError(IptvError.Kind.NOT_PLAYLIST, "player_api: empty")
        val json = runCatching { JSONTokener(text).nextValue() }.getOrNull() as? JSONObject
            ?: throw IptvError(IptvError.Kind.NOT_PLAYLIST, "player_api: not JSON")
        val info = json.optJSONObject("user_info")
            ?: throw IptvError(IptvError.Kind.NOT_PLAYLIST, "player_api: no user_info")
        if (info.optInt("auth", 1) == 0) throw IptvError(IptvError.Kind.ACCESS_DENIED, "user_info.auth=0")
        val expiry = info.str("exp_date")?.toLongOrNull()
        val status = info.str("status")?.lowercase()
        val expiredByDate = expiry != null && expiry > 0 && expiry * 1000 < System.currentTimeMillis()
        when {
            status == "expired" || expiredByDate ->
                throw IptvError(IptvError.Kind.EXPIRED, "user_info.status=${info.str("status") ?: "?"}, exp_date=${expiry ?: "?"}", expiry)
            status != null && status != "active" && status != "trial" ->
                throw IptvError(IptvError.Kind.DISABLED, "user_info.status=${info.str("status")}")
        }
        return AccountInfo(
            username = info.optString("username", username),
            status = info.str("status"),
            expiry = info.str("exp_date")?.toLongOrNull(),
            activeConnections = info.str("active_cons"),
            maxConnections = info.str("max_connections"),
        )
    }

    override suspend fun categories(type: ContentType): List<Category> {
        val action = when (type) {
            ContentType.LIVE -> "get_live_categories"
            ContentType.MOVIE -> "get_vod_categories"
            ContentType.SERIES -> "get_series_categories"
        }
        return parseArray(Http.get(api(action))).objects().map {
            Category(it.optString("category_id"), it.optString("category_name", S.noName))
        }.distinctBy { it.id }
    }

    override suspend fun items(type: ContentType): List<Content> = mutex.withLock {
        cache[type] ?: withContext(Dispatchers.Default) { load(type) }.also { cache[type] = it }
    }

    private suspend fun load(type: ContentType): List<Content> = when (type) {
        ContentType.LIVE -> parseArray(Http.get(api("get_live_streams"))).objects().map {
            val id = it.optString("stream_id")
            Content(id, it.optString("name"), it.str("stream_icon"), it.optString("category_id"), type,
                "$base/live/$user/$pass/$id.$liveFormat", tvgId = it.str("epg_channel_id"), adult = it.optString("is_adult") == "1")
        }
        ContentType.MOVIE -> parseArray(Http.get(api("get_vod_streams"))).objects().map {
            val id = it.optString("stream_id")
            val ext = it.str("container_extension") ?: "mp4"
            Content(id, it.optString("name"), it.str("stream_icon"), it.optString("category_id"), type,
                "$base/movie/$user/$pass/$id.$ext", adult = it.optString("is_adult") == "1")
        }
        ContentType.SERIES -> parseArray(Http.get(api("get_series"))).objects().map {
            Content(it.optString("series_id"), it.optString("name"), it.str("cover"), it.optString("category_id"), type, null)
        }
    }

    override suspend fun seriesDetails(series: Content): SeriesDetails {
        val json = JSONTokener(Http.get(api("get_series_info", "&series_id=${series.id}"))).nextValue() as? JSONObject
            ?: return SeriesDetails(null, null, emptyMap())
        val info = json.optJSONObject("info")
        val seasons = sortedMapOf<Int, List<Episode>>()
        val episodes = json.optJSONObject("episodes")
        if (episodes != null) {
            for (key in episodes.keys()) {
                val list = episodes.optJSONArray(key) ?: continue
                val season = key.toIntOrNull() ?: continue
                seasons[season] = list.objects().map { ep ->
                    val id = ep.optString("id")
                    val ext = ep.str("container_extension") ?: "mp4"
                    val epInfo = ep.optJSONObject("info")
                    Episode(
                        id = id,
                        title = ep.str("title") ?: S.episodeDefault,
                        season = season,
                        number = ep.optInt("episode_num", 0),
                        url = "$base/series/$user/$pass/$id.$ext",
                        cover = epInfo?.str("movie_image"),
                        plot = epInfo?.str("plot"),
                    )
                }.sortedBy { it.number }
            }
        }
        return SeriesDetails(info?.str("plot"), info?.str("cover"), seasons)
    }

    override val hasGuide: Boolean get() = true

    override val hasMovieInfo: Boolean get() = true

    private val guide = GuideStore()

    override suspend fun newerGuide() = guide.newer()

    override suspend fun fullGuide(): Map<String, List<EpgEntry>> {
        val u = URLEncoder.encode(username, "UTF-8")
        val p = URLEncoder.encode(password, "UTF-8")
        return guide.load(listOf("$base/xmltv.php?username=$u&password=$p"), items(ContentType.LIVE))
    }

    private val movieCache = java.util.concurrent.ConcurrentHashMap<String, MovieInfo>()

    override suspend fun movieInfo(movie: Content): MovieInfo? {
        movieCache[movie.id]?.let { return it }
        val json = JSONTokener(Http.get(api("get_vod_info", "&vod_id=${movie.id}"))).nextValue() as? JSONObject
        val info = json?.optJSONObject("info") ?: return null
        val date = info.str("releasedate") ?: info.str("release_date")
        return MovieInfo(
            plot = info.str("plot") ?: info.str("description"),
            genre = info.str("genre"),
            year = date?.let { Regex("""\d{4}""").find(it)?.value },
            duration = info.str("duration")?.takeIf { it.any { c -> c in '1'..'9' } },
            rating = info.str("rating")?.toDoubleOrNull()?.takeIf { it > 0 }?.let { "★ %.1f".format(it) },
            cast = info.str("cast") ?: info.str("actors"),
        ).also { movieCache[movie.id] = it }
    }

    override suspend fun shortEpg(channel: Content): List<EpgEntry> {
        if (channel.type != ContentType.LIVE) return emptyList()
        val now = System.currentTimeMillis()
        val cached = epgCache[channel.id]
        val entries = if (cached != null && now - cached.first < EPG_CACHE_MS) {
            cached.second
        } else {
            // get_short_epg est le plus léger ; certains panneaux ne le remplissent pas,
            // on tente alors le guide complet de la journée (get_simple_data_table).
            var listings = fetchEpg("get_short_epg", "&stream_id=${channel.id}&limit=10")
            if (listings.none { it.end > now }) {
                listings = fetchEpg("get_simple_data_table", "&stream_id=${channel.id}")
            }
            epgCache[channel.id] = now to listings
            listings
        }
        return entries.filter { it.end > now }
    }

    private suspend fun fetchEpg(action: String, extra: String): List<EpgEntry> {
        val json = runCatching { JSONTokener(Http.get(api(action, extra))).nextValue() as? JSONObject }
            .getOrElse { if (it is IOException) throw it else null }
            ?: return emptyList()
        return json.optJSONArray("epg_listings")?.objects().orEmpty().mapNotNull { e ->
            val start = e.str("start_timestamp")?.toLongOrNull()?.times(1000) ?: parseEpgDate(e.str("start"))
                ?: return@mapNotNull null
            val end = e.str("stop_timestamp")?.toLongOrNull()?.times(1000)
                ?: parseEpgDate(e.str("stop") ?: e.str("end"))
                ?: return@mapNotNull null
            // Horaires sans titre : inutiles, le guide public prend le relais.
            EpgEntry(decodeBase64(e.str("title")) ?: return@mapNotNull null, decodeBase64(e.str("description")), start, end)
        }.distinctBy { it.start }.sortedBy { it.start }
    }

    companion object {
        private const val EPG_CACHE_MS = 5 * 60 * 1000L

        /** Dates du guide au format « 2026-10-27 20:00:00 » (heure locale du serveur, supposée identique). */
        private fun parseEpgDate(value: String?): Long? {
            if (value == null) return null
            return runCatching {
                java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).parse(value)?.time
            }.getOrNull()
        }

        /** Les panneaux Xtream encodent titres et descriptions du guide en Base64. */
        private fun decodeBase64(value: String?): String? {
            if (value == null) return null
            return try {
                String(Base64.decode(value, Base64.DEFAULT), Charsets.UTF_8).trim().ifEmpty { null }
            } catch (e: IllegalArgumentException) {
                value
            }
        }

        fun normalizeServer(raw: String): String {
            var s = raw.trim().trimEnd('/')
            if (!s.startsWith("http://", true) && !s.startsWith("https://", true)) s = "http://$s"
            return s
        }
    }
}

private fun parseArray(text: String): JSONArray =
    JSONTokener(text).nextValue() as? JSONArray ?: JSONArray()

private fun JSONArray.objects(): List<JSONObject> =
    (0 until length()).mapNotNull { optJSONObject(it) }

/** Valeur texte non vide, ou null (l'API renvoie souvent null, "" ou "null"). */
private fun JSONObject.str(name: String): String? {
    if (isNull(name)) return null
    val v = optString(name, "").trim()
    return if (v.isEmpty() || v == "null") null else v
}
