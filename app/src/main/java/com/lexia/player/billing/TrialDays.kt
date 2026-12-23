package com.lexia.player.billing

import org.json.JSONObject

/**
 * Durée de l'essai gratuit, réglée dans la console de Loyer Malin sans refaire l'appli.
 *
 * GET [URL] → 200 {"ok":true,"essai_jours":30}
 *
 * Rallonger profite à tout le monde, même à un essai terminé ; raccourcir ne concerne que les nouveaux
 * appareils : la durée enregistrée ici ne baisse jamais. Sans réseau, rien ne change.
 *
 * Rien d'Android ici : testé sur la JVM (src/test).
 */
object TrialDays {
    const val URL = "https://gestion.loyermalin.fr/api/alftv/reglages"

    /** Tant que le serveur n'a jamais répondu. */
    const val DEFAULT = 30
    const val MAX = 90
    const val DAY_MS = 24 * 60 * 60 * 1000L

    /** Durée lue dans la réponse, ou null si elle n'est pas exploitable. */
    fun parse(status: Int, body: String): Int? {
        if (status != 200) return null
        val json = runCatching { JSONObject(body) }.getOrNull() ?: return null
        if (!json.optBoolean("ok", false)) return null
        val days = json.opt("essai_jours") as? Int ?: return null
        return days.takeIf { it in 1..MAX }
    }

    /** [stored] : durée déjà accordée à cet appareil, 0 si le serveur n'a jamais répondu. */
    fun merge(stored: Int, received: Int): Int = maxOf(stored, received)

    fun effective(stored: Int): Int = if (stored in 1..MAX) stored else DEFAULT

    fun left(start: Long, now: Long, days: Int): Int =
        (days - ((now - start) / DAY_MS).toInt()).coerceIn(0, days)
}
