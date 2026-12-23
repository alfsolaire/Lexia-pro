package com.lexia.player.data

import com.lexia.player.i18n.S
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/** Lit une playlist M3U / M3U8 étendue (#EXTINF avec tvg-logo, group-title…). */
@OptIn(ExperimentalCoroutinesApi::class)
class M3uProvider(private val url: String) : IptvProvider {

    private val mutex = Mutex()
    private var entries: List<Content>? = null

    private suspend fun all(): List<Content> = mutex.withLock {
        entries ?: Http.readLines(url) { lines ->
            parseChecked(lines.onEach { if (it.contains("#EXTM3U", ignoreCase = true)) guideUrls = Xmltv.guideUrls(it) })
        }.also { entries = it }
    }

    // ---------- Guide des programmes (XMLTV) ----------

    @Volatile private var guideUrls: List<String> = emptyList()
    private val guideScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val guideMutex = Mutex()
    private var guide: Deferred<Map<String, List<EpgEntry>>>? = null
    private var guideAt = 0L

    override val hasGuide: Boolean get() = guideUrls.isNotEmpty()

    override suspend fun shortEpg(channel: Content): List<EpgEntry> {
        if (channel.type != ContentType.LIVE || !hasGuide) return emptyList()
        val channels = all().filter { it.type == ContentType.LIVE }
        val now = System.currentTimeMillis()
        // Le téléchargement continue si l'on change de chaîne : il sert à toutes.
        val job = guideMutex.withLock {
            val age = now - guideAt
            val old = guide
            val failed = old?.isCompleted == true && old.getCompletionExceptionOrNull() != null
            if (old == null || age > GUIDE_REFRESH_MS || (failed && age > GUIDE_RETRY_MS)) {
                guideAt = now
                guideScope.async { loadGuide(channels, now) }.also { guide = it }
            } else {
                old
            }
        }
        val all = job.await()
        val entries = channel.tvgId?.let { all[Xmltv.normalize(it)] } ?: all[Xmltv.normalize(channel.name)]
        return entries.orEmpty().filter { it.end > System.currentTimeMillis() }
    }

    private suspend fun loadGuide(channels: List<Content>, now: Long): Map<String, List<EpgEntry>> {
        val wanted = HashSet<String>()
        channels.forEach { c ->
            c.tvgId?.let { wanted.add(Xmltv.normalize(it)) }
            wanted.add(Xmltv.normalize(c.name))
        }
        val merged = HashMap<String, List<EpgEntry>>()
        var error: Exception? = null
        for (address in guideUrls.take(MAX_GUIDES)) {
            try {
                Http.stream(address) { Xmltv.parse(it, wanted, now) }.forEach { (k, v) -> if (k !in merged) merged[k] = v }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e
            }
        }
        if (merged.isEmpty()) error?.let { throw it }
        return merged
    }

    override suspend fun accountInfo(): AccountInfo {
        val list = all()
        return AccountInfo(S.m3uPlaylist, S.m3uEntries(list.size), null, null, null)
    }

    override suspend fun categories(type: ContentType): List<Category> =
        all().asSequence().filter { it.type == type }.map { it.categoryId }.distinct()
            .map { Category(it, it) }.toList()

    override suspend fun items(type: ContentType): List<Content> = all().filter { it.type == type }

    override suspend fun seriesDetails(series: Content) = SeriesDetails(null, null, emptyMap())

    companion object {
        private const val GUIDE_REFRESH_MS = 3 * 60 * 60 * 1000L
        private const val GUIDE_RETRY_MS = 2 * 60 * 1000L
        private const val MAX_GUIDES = 3
        private val ATTR = Regex("""([\w-]+)="([^"]*)"""")

        fun parse(text: String): List<Content> = parse(text.lineSequence())

        /** Comme [parse], mais signale une réponse qui n'est pas une playlist M3U, ou une playlist vide. */
        fun parseChecked(lines: Sequence<String>): List<Content> {
            var header = false
            val checked = lines.onEach { line ->
                val t = line.trim()
                if (t.startsWith("#EXTM3U", ignoreCase = true) || t.startsWith("#EXTINF", ignoreCase = true)) header = true
            }
            val items = parse(checked)
            if (!header) throw IptvError(IptvError.Kind.NOT_PLAYLIST, "no #EXTM3U")
            if (items.isEmpty()) throw IptvError(IptvError.Kind.EMPTY, "0 entries")
            return items
        }

        fun parse(lines: Sequence<String>): List<Content> {
            val out = ArrayList<Content>()
            var name: String? = null
            var logo: String? = null
            var group: String? = null
            var tvgId: String? = null
            for (raw in lines) {
                val line = raw.trim()
                when {
                    line.startsWith("#EXTINF", ignoreCase = true) -> {
                        val attrs = ATTR.findAll(line).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
                        val lastQuote = line.lastIndexOf('"')
                        val comma = line.indexOf(',', if (lastQuote >= 0) lastQuote else 0)
                        name = (if (comma >= 0) line.substring(comma + 1).trim() else "")
                            .ifEmpty { attrs["tvg-name"] ?: S.noName }
                        logo = attrs["tvg-logo"]?.takeIf { it.isNotBlank() }
                        tvgId = attrs["tvg-id"]?.takeIf { it.isNotBlank() }
                        group = attrs["group-title"]?.takeIf { it.isNotBlank() }
                    }
                    line.startsWith("#EXTGRP:", ignoreCase = true) ->
                        if (group == null) group = line.substringAfter(':').trim().ifEmpty { null }
                    line.isEmpty() || line.startsWith("#") -> Unit
                    else -> {
                        val type = when {
                            line.contains("/movie/") -> ContentType.MOVIE
                            line.contains("/series/") -> ContentType.SERIES
                            else -> ContentType.LIVE
                        }
                        out += Content(line, name ?: line.substringAfterLast('/'), logo, group ?: S.noCategory, type, line, tvgId = tvgId)
                        name = null; logo = null; group = null; tvgId = null
                    }
                }
            }
            return out
        }
    }
}
