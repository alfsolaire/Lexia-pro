package com.lexia.player.data

import com.lexia.player.i18n.S
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/** Lit une playlist M3U / M3U8 étendue (#EXTINF avec tvg-logo, group-title…). */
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
    private val guide = GuideStore()

    override suspend fun newerGuide() = guide.newer()

    override val hasGuide: Boolean get() = guideUrls.isNotEmpty()

    override suspend fun fullGuide(): Map<String, List<EpgEntry>> {
        val channels = all().filter { it.type == ContentType.LIVE }
        return if (hasGuide) guide.load(guideUrls, channels) else emptyMap()
    }

    override suspend fun shortEpg(channel: Content): List<EpgEntry> {
        if (channel.type != ContentType.LIVE) return emptyList()
        return GuideStore.entries(fullGuide(), channel).filter { it.end > System.currentTimeMillis() }
    }

    override suspend fun accountInfo(): AccountInfo {
        val list = all()
        return AccountInfo(S.m3uPlaylist, S.m3uEntries(list.size), null, null, null)
    }

    override suspend fun categories(type: ContentType): List<Category> =
        all().asSequence().filter { it.type == type }.map { it.categoryId }.distinct()
            .map { Category(it, it) }.toList()

    private val byType = java.util.concurrent.ConcurrentHashMap<ContentType, List<Content>>()

    override suspend fun items(type: ContentType): List<Content> {
        val all = all()
        return byType.getOrPut(type) { all.filter { it.type == type } }
    }

    override suspend fun seriesDetails(series: Content) = SeriesDetails(null, null, emptyMap())

    companion object {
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
            var country: String? = null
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
                        country = attrs["tvg-country"]?.takeIf { it.isNotBlank() }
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
                        out += Content(line, name ?: line.substringAfterLast('/'), logo, group ?: S.noCategory, type, line, tvgId = tvgId, country = country)
                        name = null; logo = null; group = null; tvgId = null; country = null
                    }
                }
            }
            return out
        }
    }
}
