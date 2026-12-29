package com.lexia.player.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap

/*
 * « Tous mes comptes » (1.19.2) : plusieurs abonnements en une seule liste. Mêmes règles que l'appli iPhone
 * (alf-tv-pro-apple, Reunion.swift) : corriger les deux ensemble. Rien d'Android ici : testé sur la JVM (src/test).
 */

/**
 * La même chaîne, le même film ou la même série chez un des comptes réunis.
 * [url] contient souvent les identifiants de l'abonnement : ne jamais l'écrire dans un journal.
 */
data class Variant(
    val account: String,
    val accountName: String,
    /** Identifiant chez ce fournisseur. */
    val id: String,
    /** Catégorie de la liste réunie où ce compte range le contenu. */
    val categoryId: String,
    val url: String?,
    val tvgId: String? = null,
    val adult: Boolean = false,
)

/** Le contenu est-il rangé dans cette catégorie, chez un compte au moins ? */
fun Content.isIn(category: String): Boolean = if (variants.isEmpty()) categoryId == category else variants.any { it.categoryId == category }

/** Toutes les catégories où le contenu apparaît. */
val Content.categoryIds: List<String> get() = if (variants.isEmpty()) listOf(categoryId) else variants.map { it.categoryId }.distinct()

/** Noms des comptes qui proposent ce contenu ; vide hors de « Tous mes comptes ». */
val Content.accountNames: List<String> get() = variants.distinctBy { it.account }.map { it.accountName }

/** Les adresses à essayer, dans l'ordre. */
val Content.choices: List<Variant>
    get() = variants.filter { it.url != null }.ifEmpty { listOfNotNull(url?.let { Variant("", "", id, categoryId, it, tvgId, adult) }) }

/** Le même contenu, en essayant d'abord ce compte. */
fun Content.preferring(account: String): Content {
    val i = variants.indexOfFirst { it.account == account }
    if (i <= 0) return this
    val moved = listOf(variants[i]) + variants.filterIndexed { n, _ -> n != i }
    return copy(url = moved[0].url ?: url, variants = moved)
}

/** Plusieurs images à l'écran : chacune prend d'abord le compte le moins occupé ([busy]), pour ménager les écrans de chaque abonnement. */
fun Content.sparing(busy: List<String>): Content {
    if (variants.size < 2) return this
    val load = busy.groupingBy { it }.eachCount()
    return preferring(variants.minBy { load[it.account] ?: 0 }.account)
}

/** Le contenu tel que ce compte le connaît, pour lui demander le guide ou les épisodes. */
fun Content.at(v: Variant): Content = copy(id = v.id, categoryId = v.categoryId, url = v.url, tvgId = v.tvgId, adult = v.adult, variants = emptyList())

object Reunion {
    /** Numéro du compte réuni : favoris, récents et classement y sont à part. */
    const val ALL = "all"
    private val marks = Regex("\\p{Mn}+")

    /**
     * Deux noms désignent la même chaîne s'ils ne diffèrent que par les accents, les majuscules et la ponctuation :
     * « |FR| TF1 HD » et « FR - TF1 HD ». La qualité (HD, 4K) et le « + » (Canal+, +1) comptent.
     */
    fun normalize(name: String): String {
        val plain = (if (name.all { it.code < 128 }) name else Normalizer.normalize(name, Normalizer.Form.NFD).replace(marks, "")).lowercase()
        val out = StringBuilder(plain.length)
        var space = false
        var i = 0
        while (i < plain.length) {
            val c = plain.codePointAt(i)
            i += Character.charCount(c)
            if (Character.isLetterOrDigit(c) || c == '+'.code) {
                if (space && out.isNotEmpty()) out.append(' ')
                space = false
                out.appendCodePoint(c)
            } else {
                space = true
            }
        }
        return out.toString().ifEmpty { name }
    }

    class Listing(val account: String, val name: String, val categories: List<Category>, val items: List<Content>)
    class Merged(val categories: List<Category>, val items: List<Content>, val missing: List<String> = emptyList())

    private class Building(val first: Content, val id: String, var logo: String?, var adult: Boolean) {
        val variants = ArrayList<Variant>(2)
    }

    /** Dans l'ordre des comptes. Un nom répété chez un compte reste répété : le deuxième « TF1 » de l'un va avec le deuxième de l'autre. */
    fun merge(lists: List<Listing>, missing: List<String> = emptyList()): Merged {
        val categories = LinkedHashMap<String, Pair<String, ArrayList<Category.Origin>>>()
        val items = LinkedHashMap<String, Building>()
        for (list in lists) {
            val local = HashMap<String, String>()
            for (c in list.categories) {
                val id = "c:" + normalize(c.name)
                local[c.id] = id
                categories.getOrPut(id) { c.name to ArrayList() }.second += Category.Origin(list.account, c.id)
            }
            val seen = HashMap<String, Int>()
            for (item in list.items) {
                val name = normalize(item.name)
                val rank = seen[name] ?: 0
                seen[name] = rank + 1
                val id = if (rank == 0) "m:$name" else "m:$name~$rank"
                val b = items.getOrPut(id) { Building(item, id, item.logo, item.adult) }
                b.variants += Variant(list.account, list.name, item.id, local[item.categoryId].orEmpty(), item.url, item.tvgId, item.adult)
                b.adult = b.adult || item.adult
                if (b.logo == null) b.logo = item.logo
            }
        }
        return Merged(
            categories.map { (id, c) -> Category(id, c.first, c.second) },
            items.values.map { b ->
                b.first.copy(
                    id = b.id, logo = b.logo, categoryId = b.variants[0].categoryId, url = b.variants.firstNotNullOfOrNull { it.url },
                    tvgId = b.variants.firstNotNullOfOrNull { it.tvgId }, adult = b.adult, variants = b.variants,
                )
            },
            missing,
        )
    }
}

/** Les listes de plusieurs abonnements en une seule. Un compte en panne n'empêche jamais de voir les autres. */
class CombinedProvider(
    val sources: List<Source>,
    /** Appelé avec chaque liste réunie, avant qu'elle soit montrée. */
    private val onMerged: (List<Content>) -> Unit = {},
) : IptvProvider {
    class Source(val id: String, val name: String, val provider: IptvProvider)

    private class Kept(val merged: Reunion.Merged, val at: Long)
    private val kept = ConcurrentHashMap<ContentType, Kept>()
    private val locks = ContentType.entries.associateWith { Mutex() }

    override val hasGuide: Boolean get() = sources.any { it.provider.hasGuide }
    override val hasMovieInfo: Boolean get() = sources.any { it.provider.hasMovieInfo }

    /** Demande à tous les comptes en même temps ; échoue seulement si aucun ne répond. */
    private suspend fun <T> ask(work: suspend (IptvProvider) -> T): Pair<List<Pair<Source, T>>, List<String>> = coroutineScope {
        val answers = sources.map { s ->
            async {
                try {
                    Result.success(work(s.provider))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }
        }.awaitAll()
        val found = sources.zip(answers).mapNotNull { (s, r) -> if (r.isSuccess) s to r.getOrThrow() else null }
        if (found.isEmpty()) throw answers.firstNotNullOf { it.exceptionOrNull() }
        found to sources.zip(answers).filter { it.second.isFailure }.map { it.first.name }
    }

    override suspend fun accountInfo(): AccountInfo {
        val (found, missing) = ask { it.accountInfo() }
        val max = found.map { it.second.maxConnections?.toIntOrNull() ?: 0 }
        // Un compte qui n'annonce pas de limite (ou 0) : pas de total.
        val known = max.all { it > 0 }
        return AccountInfo(
            "", null, null, if (known) found.sumOf { it.second.activeConnections?.toIntOrNull() ?: 0 }.toString() else null,
            if (known) max.sum().toString() else null, missing,
        )
    }

    private suspend fun merged(type: ContentType): Reunion.Merged = locks.getValue(type).withLock {
        // Un compte manquait : on lui redemande sa liste de temps en temps.
        kept[type]?.let { if (it.merged.missing.isEmpty() || System.currentTimeMillis() - it.at in 0..AGAIN_MS) return it.merged }
        val (found, missing) = ask { it.categories(type) to it.items(type) }
        withContext(Dispatchers.Default) {
            Reunion.merge(found.map { (s, l) -> Reunion.Listing(s.id, s.name, l.first, l.second) }, missing).also { onMerged(it.items) }
        }.also { kept[type] = Kept(it, System.currentTimeMillis()) }
    }

    override suspend fun categories(type: ContentType) = merged(type).categories
    override suspend fun items(type: ContentType) = merged(type).items
    override suspend fun missing(type: ContentType) = merged(type).missing

    private fun homes(item: Content): List<Pair<Variant, IptvProvider>> =
        item.variants.mapNotNull { v -> sources.find { it.id == v.account }?.let { v to it.provider } }

    /** Le premier compte qui donne une réponse utile ; une panne n'est signalée que si aucun n'a répondu. */
    private suspend fun <T> first(item: Content, useful: (T) -> Boolean, work: suspend (IptvProvider, Content, Variant) -> T): T? {
        var failure: Exception? = null
        var empty: T? = null
        for ((v, provider) in homes(item)) {
            try {
                val r = work(provider, item.at(v), v)
                if (useful(r)) return r
                if (empty == null) empty = r
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = e
            }
        }
        if (empty == null) failure?.let { throw it }
        return empty
    }

    override suspend fun seriesDetails(series: Content): SeriesDetails =
        first(series, { d: SeriesDetails -> d.seasons.values.any { it.isNotEmpty() } }) { p, item, v ->
            val d = p.seriesDetails(item)
            // Deux fournisseurs peuvent donner le même numéro à deux épisodes différents.
            d.copy(seasons = d.seasons.mapValues { s -> s.value.map { it.copy(id = "${v.account}-${it.id}") } })
        } ?: SeriesDetails(null, null, emptyMap())

    override suspend fun movieInfo(movie: Content): MovieInfo? = first(movie, { it != null }) { p, item, _ -> p.movieInfo(item) }

    override suspend fun shortEpg(channel: Content): List<EpgEntry> =
        first(channel, { l: List<EpgEntry> -> l.isNotEmpty() }) { p, item, _ -> p.shortEpg(item) }.orEmpty()

    /** L'un après l'autre : deux gros guides lus ensemble rempliraient la mémoire de la télé. Le premier compte qui connaît une chaîne la garde. */
    override suspend fun fullGuide(): Map<String, List<EpgEntry>> {
        var failure: Exception? = null
        var answered = false
        val all = HashMap<String, List<EpgEntry>>()
        for (s in sources) {
            if (!s.provider.hasGuide) {
                // Une playlist ne sait qu'elle a un guide qu'une fois lue.
                try { s.provider.items(ContentType.LIVE) } catch (e: CancellationException) { throw e } catch (e: Exception) { continue }
                if (!s.provider.hasGuide) continue
            }
            try {
                s.provider.fullGuide().forEach { (k, v) -> if (all[k].isNullOrEmpty()) all[k] = v }
                answered = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = e
            }
        }
        if (!answered) failure?.let { throw it }
        return all
    }

    override suspend fun newerGuide(): Map<String, List<EpgEntry>>? {
        val fresh = sources.map { it.provider.newerGuide() }
        return if (fresh.any { it != null }) fullGuide() else null
    }

    private companion object {
        const val AGAIN_MS = 5 * 60_000L
    }
}
