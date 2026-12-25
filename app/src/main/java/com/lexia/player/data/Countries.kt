package com.lexia.player.data

import java.text.Normalizer
import java.util.Locale

/**
 * Pays d'une chaîne, déduit de ce que donne le fournisseur : « FR| Sport », « [UK] News », « France HD »,
 * attribut tvg-country, ou fin de l'identifiant du guide (« TF1.fr »).
 * Rien d'Android ici : testé sur la JVM (src/test).
 */
object Countries {
    /** Regroupement des chaînes en arabe, très courant (« AR| ») : ce n'est pas l'Argentine. */
    const val ARABIC = "ARABE"

    private val iso = Locale.getISOCountries().toSet()
    private val aliases = mapOf(
        "UK" to "GB", "EN" to "GB", "ENG" to "GB", "USA" to "US", "FRA" to "FR", "GER" to "DE", "DEU" to "DE", "ESP" to "ES",
        "SPA" to "ES", "ITA" to "IT", "POR" to "PT", "POL" to "PL", "BEL" to "BE", "SUI" to "CH", "NED" to "NL", "NLD" to "NL",
        "TUR" to "TR", "ALG" to "DZ", "MAR" to "MA", "TUN" to "TN", "AR" to ARABIC, "ARA" to ARABIC, "ARB" to ARABIC,
    )

    /** Sigles qui sont aussi des codes pays (Tuvalu, Soudan…) mais jamais dans ce contexte. */
    private val notCountries = setOf("TV", "SD", "HD", "FM", "PM", "TO", "SO", "AI", "MS")

    private val names: Map<String, String> by lazy {
        val map = HashMap<String, String>()
        for (language in listOf("fr", "en", "es", "it", "de", "pt", "pl")) {
            val locale = Locale(language)
            for (code in Locale.getISOCountries()) {
                val name = words(Locale("", code).getDisplayCountry(locale)).joinToString(" ")
                if (name.length >= 4) map.putIfAbsent(name, code)
            }
        }
        map += mapOf(
            "ARABIC" to ARABIC, "ARABE" to ARABIC, "ARAB" to ARABIC, "ENGLAND" to "GB", "GREAT BRITAIN" to "GB",
            "FRENCH" to "FR", "FRANCAIS" to "FR", "GERMAN" to "DE", "SPANISH" to "ES", "ITALIAN" to "IT",
            "POLISH" to "PL", "POLSKIE" to "PL", "PORTUGUESE" to "PT", "TURKISH" to "TR", "TURKEY" to "TR",
        )
        map
    }
    private val longest by lazy { names.keys.maxOf { it.count { c -> c == ' ' } } + 1 }

    private val prefix = Regex("""^[^\p{L}\p{N}]*([A-Za-z]{2,3})\s*[|:\-–—\]\)┃│•▎»/]""")
    private val bracket = Regex("""[\[(|]\s*([A-Za-z]{2,3})\s*[\])|]""")

    fun code(raw: String?): String? {
        val c = raw?.trim()?.uppercase() ?: return null
        aliases[c]?.let { return it }
        return c.takeIf { it in iso && it !in notCountries }
    }

    private fun plain(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").uppercase()

    private fun words(s: String): List<String> = plain(s).split(Regex("[^A-Z]+")).filter { it.isNotEmpty() }

    fun inText(text: String): String? {
        prefix.find(text)?.let { m -> code(m.groupValues[1])?.let { return it } }
        bracket.find(text)?.let { m -> code(m.groupValues[1])?.let { return it } }
        val words = words(text)
        for (size in longest downTo 1) {
            for (i in 0..words.size - size) names[words.subList(i, i + size).joinToString(" ")]?.let { return it }
        }
        return null
    }

    fun of(channel: Content, categoryCountry: String?): String? =
        code(channel.country?.substringBefore(';')?.substringBefore(','))
            ?: categoryCountry
            ?: prefix.find(channel.name)?.let { code(it.groupValues[1]) }
            ?: channel.tvgId?.substringBefore('@')?.substringAfterLast('.', "")?.takeIf { it.length == 2 }?.let { code(it) }

    /** Pays demandés dans une recherche : « pl », « pol » ou le début du nom, quelle que soit la langue (« polo », « polska »). */
    fun search(query: String): Set<String> {
        val q = words(query).joinToString(" ")
        if (q.length < 2) return emptySet()
        if (q.length <= 3) return setOfNotNull(code(q))
        return names.filterKeys { it.startsWith(q) }.values.toSet()
    }

    /** Nom affiché dans la langue de l'appareil. */
    fun label(code: String, locale: Locale = Locale.getDefault()): String =
        if (code == ARABIC) Locale("ar").getDisplayLanguage(locale).replaceFirstChar { it.uppercase() }
        else Locale("", code).getDisplayCountry(locale)
}
