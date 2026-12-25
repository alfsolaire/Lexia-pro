package com.lexia.player.data

import java.text.Normalizer
import java.util.Locale

/** Recherche tolérante : sans majuscules ni accents (« ogolne » trouve « OGÓLNE »), mots dans n'importe quel ordre. */
object SearchText {
    private val marks = Regex("\\p{Mn}+")

    fun fold(text: String): String {
        val lower = text.lowercase(Locale.ROOT)
        if (lower.all { it.code < 128 }) return lower
        return Normalizer.normalize(lower, Normalizer.Form.NFD).replace(marks, "")
            .replace("ł", "l").replace("ø", "o").replace("đ", "d").replace("ß", "ss").replace("œ", "oe").replace("æ", "ae")
    }

    fun words(query: String): List<String> = fold(query).split(' ').filter { it.isNotBlank() }

    /**
     * Place d'un résultat : 0 = mots entiers (« pl » dans « PL: TVN »), 1 = débuts de mots (« CANAL PLAY »),
     * 2 = au milieu d'un mot, -1 = pas trouvé. Le mot le moins bien trouvé décide.
     */
    fun rank(folded: String, words: List<String>): Int {
        var worst = 0
        for (word in words) {
            var best = -1
            var at = folded.indexOf(word)
            while (at >= 0) {
                val start = at == 0 || !folded[at - 1].isLetterOrDigit()
                val end = at + word.length
                val whole = start && (end == folded.length || !folded[end].isLetterOrDigit())
                val r = if (whole) 0 else if (start) 1 else 2
                if (best < 0 || r < best) best = r
                if (best == 0) break
                at = folded.indexOf(word, at + 1)
            }
            if (best < 0) return -1
            if (best > worst) worst = best
        }
        return worst
    }

    /** [folded] est un nom déjà passé par [fold] ; tous les [words] doivent s'y trouver. */
    fun matches(folded: String, words: List<String>): Boolean = words.all { folded.contains(it) }
}
