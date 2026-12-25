package com.lexia.player.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Guide XMLTV d'une source : téléchargé une fois pour toutes les chaînes, gardé en mémoire 3 h. */
@OptIn(ExperimentalCoroutinesApi::class)
class GuideStore {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private var job: Deferred<Map<String, List<EpgEntry>>>? = null
    private var startedAt = 0L

    /** Le téléchargement continue si l'écran change : il sert à toutes les chaînes. */
    suspend fun load(urls: List<String>, channels: List<Content>): Map<String, List<EpgEntry>> = once { fetch(urls, channels, it) }

    /** Guide public : toutes les chaînes du fichier. */
    suspend fun loadAll(url: String): Map<String, List<EpgEntry>> = once { now -> Http.stream(url) { Xmltv.parseAll(it, now) } }

    private suspend fun once(fetch: suspend (Long) -> Map<String, List<EpgEntry>>): Map<String, List<EpgEntry>> {
        val now = System.currentTimeMillis()
        val current = mutex.withLock {
            val age = now - startedAt
            val old = job
            val failed = old?.isCompleted == true && old.getCompletionExceptionOrNull() != null
            if (old == null || age > REFRESH_MS || (failed && age > RETRY_MS)) {
                startedAt = now
                scope.async { fetch(now) }.also { job = it }
            } else {
                old
            }
        }
        return current.await()
    }

    private suspend fun fetch(urls: List<String>, channels: List<Content>, now: Long): Map<String, List<EpgEntry>> {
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
                Http.stream(url) { Xmltv.parse(it, wanted, now, description) }.forEach { (k, v) -> if (k !in merged) merged[k] = v }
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
        private const val REFRESH_MS = 3 * 60 * 60 * 1000L
        private const val RETRY_MS = 2 * 60 * 1000L
        private const val MAX_GUIDES = 3

        fun entries(guide: Map<String, List<EpgEntry>>, channel: Content): List<EpgEntry> =
            channel.tvgId?.let { guide[Xmltv.normalize(it)] } ?: guide[Xmltv.normalize(channel.name)] ?: emptyList()
    }
}
