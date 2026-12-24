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
