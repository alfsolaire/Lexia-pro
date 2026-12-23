package com.lexia.player.billing

import org.json.JSONObject

/**
 * Options de l'appli. Les chaînes, films, séries, la recherche et le programme sont toujours gratuits.
 * La console de Loyer Malin choisit lesquelles de ces options demandent Premium.
 */
enum class Feature(val id: String, /** false : pas encore dans l'appli, jamais annoncée. */ val ready: Boolean = true) {
    MULTI_SCREEN("multi_ecran", ready = false),
    LIVE_PAUSE("pause_direct"),
    ACCOUNTS("comptes"),
    FAVORITES("favoris"),
    PINS("epingles"),
    PODCASTS("podcasts"),
    RESUME("reprise"),
    RECENTS("recents"),
    GUIDE("guide_tv"),
}

/** Pourquoi l'écran de l'offre s'ouvre. */
sealed interface Offer {
    data object Choose : Offer
    data object TrialEnded : Offer
    data class Locked(val feature: Feature) : Offer
}

/**
 * Partage gratuit / Premium, lu avec la durée offerte (voir [TrialDays.URL]) :
 * {"ok":true,"essai_jours":30,"premium":["pause_direct",…],"favoris_max":3}
 *
 * Rien d'Android ici : testé sur la JVM (src/test).
 */
data class PremiumPlan(val paid: Set<Feature>, val maxFavorites: Int) {
    /** true si l'option est utilisable. */
    fun allows(feature: Feature, premium: Boolean): Boolean = premium || feature !in paid

    /** Peut-on ajouter un favori de plus ? Ceux qui existent restent toujours visibles. */
    fun canAddFavorite(count: Int, premium: Boolean): Boolean =
        allows(Feature.FAVORITES, premium) || count < maxFavorites

    /** Forme gardée sur l'appareil : relue par [parse]. */
    fun toJson(): String = JSONObject().put("ok", true)
        .put("premium", org.json.JSONArray(paid.map { it.id })).put("favoris_max", maxFavorites).toString()

    companion object {
        const val DEFAULT_MAX_FAVORITES = 3
        val DEFAULT = PremiumPlan(Feature.entries.toSet(), DEFAULT_MAX_FAVORITES)

        /** null : réponse inexploitable, ou serveur qui ne connaît pas encore ce réglage. */
        fun parse(status: Int, body: String): PremiumPlan? {
            if (status != 200) return null
            val json = runCatching { JSONObject(body) }.getOrNull() ?: return null
            if (!json.optBoolean("ok", false)) return null
            val array = json.optJSONArray("premium") ?: return null
            val ids = (0 until array.length()).map { array.optString(it) }.toSet()
            val max = (json.opt("favoris_max") as? Int)?.takeIf { it in 1..200 } ?: DEFAULT_MAX_FAVORITES
            return PremiumPlan(Feature.entries.filter { it.id in ids }.toSet(), max)
        }
    }
}
