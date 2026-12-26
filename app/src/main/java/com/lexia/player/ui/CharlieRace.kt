package com.lexia.player.ui

/**
 * Règles du petit jeu de Charlie, sans rien d'Android : testées sur la JVM (src/test).
 * Un os est lancé et Charlie court après : l'attraper avant lui rapporte 3, 2 ou 1 pattes selon où il en est.
 * Parfois, une balle traverse l'écran sans s'arrêter : 3 pattes, mais il faut être très rapide.
 * Les positions vont de 0 (bord gauche) à 1 (bord droit).
 */
data class CharlieRace(val ball: Boolean, val seconds: Float) {
    /** Moment où Charlie a l'os, ou bien où la balle est sortie. */
    val end: Float get() = seconds

    fun charlie(t: Float): Float = when {
        ball -> ballAt(t) - 0.16f
        t <= end -> BONE * (t / end)
        else -> BONE + 0.45f * (t - end)
    }

    fun target(t: Float): Float = when {
        ball -> ballAt(t)
        t < FLIGHT -> BONE * (t / FLIGHT)
        t <= end -> BONE
        else -> charlie(t)
    }

    private fun ballAt(t: Float) = 1.1f * (t / end)

    fun points(t: Float): Int = when {
        t < 0 || t >= end -> 0
        ball -> 3
        t / end < 1f / 3 -> 3
        t / end < 0.75f -> 2
        else -> 1
    }

    companion object {
        const val BONE = 0.8f
        const val FLIGHT = 0.8f
        /** Le temps de voir Charlie repartir. */
        const val EXIT = 1.2f

        /** [draw] entre 0 et 1 : une balle une fois sur cinq, sinon un os et un Charlie plus ou moins pressé. */
        fun draw(draw: Double): CharlieRace = when {
            draw < 0.2 -> CharlieRace(ball = true, seconds = 2.4f)
            draw < 0.6 -> CharlieRace(ball = false, seconds = 6f)
            else -> CharlieRace(ball = false, seconds = 4f)
        }
    }
}

/** Quel chien court, et son nom dans les textes. */
object DogName {
    private val names = Regex("Charli(ego|em|e)")

    /** « duo » : une fois sur trois Charlie, une fois Loulou, une fois les deux, l'un ou l'autre devant. */
    fun draw(dog: String, draw: Double): List<String> = when {
        dog == "loulou" -> listOf("loulou")
        dog != "duo" -> listOf("charlie")
        draw < 1.0 / 3 -> listOf("charlie")
        draw < 2.0 / 3 -> listOf("loulou")
        draw < 5.0 / 6 -> listOf("charlie", "loulou")
        else -> listOf("loulou", "charlie")
    }

    fun of(text: String, dogs: List<String>): String = when {
        dogs.size > 1 -> names.replace(text) { it.value + " & Loulou" }
        dogs.first() == "loulou" -> names.replace(text, "Loulou")
        else -> text
    }
}

/** Un chien monte du bas de l'écran et nous regarde à travers la télé. Que des calculs : [t] en secondes. */
object Regard {
    const val FIN = 11.8f
    const val DEPART = 8.9f

    private fun doux(t: Float, de: Float, a: Float): Float { val x = ((t - de) / (a - de)).coerceIn(0f, 1f); return x * x * (3 - 2 * x) }

    /** Part du buste encore cachée sous le bord : d'abord le front et les yeux, puis toute la tête. */
    fun cache(t: Float) = if (t < DEPART) 1f - 0.45f * doux(t, 0f, 0.7f) - 0.55f * doux(t, 1.7f, 2.3f) else doux(t, DEPART, 9.4f)

    /** Il penche la tête d'un côté, puis de l'autre. */
    fun penche(t: Float) = 9f * doux(t, 3.1f, 3.5f) - 17f * doux(t, 4.6f, 5.1f) + 8f * doux(t, 6.1f, 6.5f)

    /** Il s'approche de la vitre. */
    fun taille(t: Float) = 1f + 0.12f * doux(t, 6.1f, 6.7f)

    /** La buée de son souffle reste un instant après son départ. */
    fun buee(t: Float) = 0.38f * doux(t, 6.5f, 7f) * (1f - doux(t, 9f, 10.5f))

    /** Début des deux coups de langue sur la vitre. */
    val COUPS = floatArrayOf(6.9f, 7.8f)

    /** Langue du coup [k] : 0 dans la bouche, 1 tout en haut ; nul quand elle est rentrée. */
    fun langue(t: Float, k: Int): Float? {
        val x = t - COUPS[k]
        return if (x < 0f || x > 0.75f || t >= DEPART) null else if (x < 0.5f) doux(x, 0f, 0.5f) else 1f - doux(x, 0.5f, 0.75f)
    }

    /** Longueur de la trace mouillée laissée par le coup [k]. */
    fun trace(t: Float, k: Int) = doux(t - COUPS[k], 0f, 0.5f)

    /** Elle sèche après son départ. */
    fun mouille(t: Float) = 1f - doux(t, 10f, 11.7f)

    fun yeuxFermes(t: Float) = listOf(1.2f, 2.8f, 4.2f, 4.45f, 5.8f).any { t >= it && t < it + 0.14f } || COUPS.any { t >= it + 0.15f && t < it + 0.6f }
}
