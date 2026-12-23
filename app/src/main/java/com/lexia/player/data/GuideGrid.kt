package com.lexia.player.data

/** Une case de la grille : une émission, ou un trou dans le guide ([entry] null). */
data class GuideCell(val entry: EpgEntry?, val start: Long, val end: Long) {
    val minutes: Float get() = (end - start) / 60_000f
}

/** Découpe le guide d'une chaîne pour la grille. Testé sur la JVM (src/test). */
object GuideGrid {
    const val HALF_HOUR = 30 * 60 * 1000L
    const val WINDOW = 3 * 60 * 60 * 1000L

    /** Demi-heure en cours. */
    fun base(now: Long): Long = now - now % HALF_HOUR

    /** Cases contiguës de [from] à [to], sans chevauchement. */
    fun cells(entries: List<EpgEntry>, from: Long, to: Long): List<GuideCell> {
        val out = ArrayList<GuideCell>()
        var at = from
        for (e in entries) {
            val start = maxOf(e.start, at)
            val end = minOf(e.end, to)
            if (end <= start) continue
            if (start > at) out += GuideCell(null, at, start)
            out += GuideCell(e, start, end)
            at = end
        }
        if (at < to) out += GuideCell(null, at, to)
        return out
    }
}
