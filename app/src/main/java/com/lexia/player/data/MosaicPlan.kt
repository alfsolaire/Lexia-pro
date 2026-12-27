package com.lexia.player.data

/**
 * Mosaïque (1.19.0, gratuite) : [count] images à l'écran (2 ou 4) et la chaîne de chaque case ([favoriteKey], null : vide).
 * Quatre cases sont toujours gardées : passer à 2 images n'oublie pas les deux autres.
 * Rien d'Android ici : testé sur la JVM (src/test).
 */
data class MosaicPlan(val count: Int, val keys: List<String?>) {
    /** Met [key] dans la case [index] ; déjà à l'écran ailleurs, les deux cases s'échangent (jamais deux connexions pour une chaîne). */
    fun put(index: Int, key: String?): MosaicPlan {
        val list = keys.toMutableList()
        val other = if (key == null) -1 else list.indexOf(key)
        if (other >= 0) list[other] = list[index]
        list[index] = key
        return copy(keys = list)
    }

    fun encode(): String = (listOf(count.toString()) + keys.map { it.orEmpty() }).joinToString("\n")

    companion object {
        const val CELLS = 4
        val COUNTS = listOf(2, 4)

        fun decode(text: String?): MosaicPlan? {
            val lines = text?.split('\n') ?: return null
            val count = lines[0].toIntOrNull()?.takeIf { it in COUNTS } ?: return null
            return MosaicPlan(count, List(CELLS) { lines.getOrNull(it + 1)?.ifEmpty { null } })
        }

        /** Première ouverture : les chaînes de [suggestions] (favorites, puis récentes) qui existent encore. */
        fun first(suggestions: List<String>, exists: (String) -> Boolean): MosaicPlan {
            val found = suggestions.distinct().filter(exists)
            return MosaicPlan(2, List(CELLS) { found.getOrNull(it) })
        }
    }
}
