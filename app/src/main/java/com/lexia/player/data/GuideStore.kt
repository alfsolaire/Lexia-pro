package com.lexia.player.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Guide XMLTV d'une source, lu une fois pour toutes les chaînes. D'abord celui gardé sur l'appareil ([GuideCache]), en un instant ;
 * s'il date, le nouveau est téléchargé derrière et [newer] le donne.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GuideStore {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private var job: Deferred<Map<String, List<EpgEntry>>>? = null
    private var startedAt = 0L

    /** Téléchargement en cours derrière un guide relu sur l'appareil. */
    @Volatile private var update: Deferred<Map<String, List<EpgEntry>>>? = null

    /** Le téléchargement continue si l'écran change : il sert à toutes les chaînes. */
    suspend fun load(urls: List<String>, channels: List<Content>): Map<String, List<EpgEntry>> =
        once(urls.joinToString("\n")) { now, archive -> fetch(urls, channels, now, archive) }

    /** Guide public : toutes les chaînes du fichier. */
    suspend fun loadAll(url: String): Map<String, List<EpgEntry>> =
        once(url) { now, archive -> Http.stream(url) { Xmltv.parseAll(it, now, archive) } }

    /** Le guide plus récent que celui déjà donné, quand il est arrivé. Null : il n'y en a pas, ou il n'a pas pu être téléchargé. */
    suspend fun newer(): Map<String, List<EpgEntry>>? = try {
        update?.await()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private suspend fun once(source: String, fetch: suspend (Long, GuideArchive?) -> Map<String, List<EpgEntry>>): Map<String, List<EpgEntry>> {
        val now = System.currentTimeMillis()
        val current = mutex.withLock {
            val age = now - startedAt
            val old = job
            val failed = old?.isCompleted == true && old.getCompletionExceptionOrNull() != null
            // Relire l'appareil ne coûte presque rien : les heures affichées avancent ainsi plus souvent.
            val keep = if (GuideCache.has(source)) REREAD_MS else REFRESH_MS
            if (old == null || age !in 0..keep || (failed && age > RETRY_MS)) {
                startedAt = now
                scope.async {
                    val saved = GuideCache.read(source, now)
                    if (update?.isActive != true) update = null
                    if (saved == null) {
                        download(source, now, fetch)
                    } else {
                        if (now - saved.at > REFRESH_MS && update == null) {
                            update = scope.async { download(source, now, fetch).also { fresh -> replace(fresh) } }
                        }
                        saved.guide
                    }
                }.also { job = it }
            } else {
                old
            }
        }
        return current.await()
    }

    private suspend fun replace(guide: Map<String, List<EpgEntry>>) = mutex.withLock { job = CompletableDeferred(guide) }

    private suspend fun download(source: String, now: Long, fetch: suspend (Long, GuideArchive?) -> Map<String, List<EpgEntry>>): Map<String, List<EpgEntry>> {
        val writer = GuideCache.writer(source, now)
        var done = false
        try {
            return fetch(now, writer).also { done = it.isNotEmpty() }
        } finally {
            if (done) writer?.keep() else writer?.drop()
        }
    }

    private suspend fun fetch(urls: List<String>, channels: List<Content>, now: Long, archive: GuideArchive?): Map<String, List<EpgEntry>> {
        val wanted = HashSet<String>()
        channels.forEach { c ->
            c.tvgId?.let { wanted.add(Xmltv.normalize(it)) }
            wanted.add(Xmltv.normalize(c.name))
        }
        // Très grosses listes : sans les résumés, pour ne pas saturer la mémoire de la télé.
        val description = if (wanted.size > 6_000) 0 else Xmltv.MAX_DESCRIPTION
        val merged = HashMap<String, List<EpgEntry>>()
        var error: Exception? = null
        for (url in urls.take(MAX_GUIDES)) {
            try {
                // Le premier guide qui connaît une chaîne la garde.
                merged += Http.stream(url) { Xmltv.parse(it, wanted - merged.keys, now, description, archive) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e
            }
        }
        if (merged.isEmpty()) error?.let { throw it }
        return merged
    }

    companion object {
        /** Au-delà, le guide gardé est encore montré, et le nouveau téléchargé derrière. */
        private const val REFRESH_MS = 3 * 60 * 60 * 1000L
        private const val REREAD_MS = 60 * 60 * 1000L
        private const val RETRY_MS = 2 * 60 * 1000L
        private const val MAX_GUIDES = 3

        fun entries(guide: Map<String, List<EpgEntry>>, channel: Content): List<EpgEntry> =
            channel.tvgId?.let { guide[Xmltv.normalize(it)] }
                ?: channel.variants.firstNotNullOfOrNull { v -> v.tvgId?.let { guide[Xmltv.normalize(it)] } }
                ?: guide[Xmltv.normalize(channel.name)] ?: emptyList()
    }
}
