package com.lexia.player.data

import kotlinx.coroutines.CancellationException

/**
 * Guides publics et gratuits, en secours (1.15.0) : beaucoup de fournisseurs n'envoient pas de programme,
 * ou seulement les horaires sans les titres (vu le 25/12/2026 sur les chaînes polonaises).
 * Un fichier par pays, le même pour tous : rien de l'abonnement n'est transmis.
 */
object PublicGuides {
    private val urls = mapOf(
        "PL" to "https://epg.ovh/pl.gz",
        "FR" to "https://xmltvfr.fr/xmltv/xmltv_fr.xml.gz",
    )
    private val stores = urls.mapValues { GuideStore() }

    fun covers(country: String?): Boolean = country in urls

    suspend fun load(country: String): Map<String, List<EpgEntry>> = stores[country]?.loadAll(urls.getValue(country)).orEmpty()

    private val prefix = Regex("""^[^a-z0-9]*[a-z]{2,3}\s*(?:[:|\]]|\s-\s)\s*""")
    private val quality = setOf("hd", "fhd", "uhd", "sd", "hevc", "h265", "h264", "raw", "vip", "hdr", "50fps", "60fps", "pl", "fr")

    /** Même clé pour « PL: TVP 1 HD », « TVP1 » et « PL - TVP 1 ». */
    fun key(name: String): String {
        val text = SearchText.fold(name).replace(prefix, "")
        val words = text.split(Regex("[^a-z0-9+]+")).filter { it.isNotEmpty() }
        return words.filter { it !in quality }.ifEmpty { words }.joinToString("").replace("canalplus", "canal+")
    }
}

/** Programme d'une chaîne : celui du fournisseur, sinon le guide public de son pays. */
suspend fun IptvProvider.programmes(channel: Content): List<EpgEntry> {
    var failure: Exception? = null
    val own = try {
        shortEpg(channel)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        failure = e
        emptyList()
    }
    if (own.isNotEmpty()) return own
    val country = Countries.of(channel, null)
    val extra = if (country == null || !PublicGuides.covers(country)) emptyList() else try {
        val now = System.currentTimeMillis()
        PublicGuides.load(country)[PublicGuides.key(channel.name)].orEmpty().filter { it.end > now }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyList()
    }
    if (extra.isEmpty()) failure?.let { throw it }
    return extra
}
