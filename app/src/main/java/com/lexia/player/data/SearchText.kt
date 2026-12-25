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

    /** [folded] est un nom déjà passé par [fold] ; tous les [words] doivent s'y trouver. */
    fun matches(folded: String, words: List<String>): Boolean = words.all { folded.contains(it) }
}
