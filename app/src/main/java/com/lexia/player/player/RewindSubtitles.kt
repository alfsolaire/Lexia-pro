package com.lexia.player.player

import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import java.util.Locale

/** Piste audio ou de sous-titres, réduite à ce qui sert au choix. [group] / [index] : sa place dans les pistes du lecteur. */
data class TrackInfo(
    val group: Int,
    val index: Int,
    val language: String?,
    val label: String? = null,
    val selected: Boolean = false,
    val supported: Boolean = true,
    val forced: Boolean = false,
    val described: Boolean = false,
    /** false : piste ajoutée d'office par le lecteur sur les flux HLS, sans savoir s'il y a des sous-titres. */
    val declared: Boolean = true,
)

/** Pistes audio ou de sous-titres de la vidéo en cours. */
fun Player.trackInfos(type: Int): List<TrackInfo> = currentTracks.groups.flatMapIndexed { g, group ->
    if (group.type != type) emptyList()
    else (0 until group.length).map { i ->
        val f = group.getTrackFormat(i)
        TrackInfo(
            g, i, f.language, f.label, group.isTrackSelected(i), group.isTrackSupported(i),
            forced = f.selectionFlags and C.SELECTION_FLAG_FORCED != 0,
            described = f.roleFlags and (C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND or C.ROLE_FLAG_CAPTION) != 0,
            declared = f.sampleMimeType != MimeTypes.APPLICATION_CEA608 || f.language != null || f.label != null,
        )
    }
}

/**
 * Un petit retour en arrière dans un film ou un épisode : on veut réentendre. Les sous-titres du flux s'affichent alors
 * pendant 3 minutes, dans la langue écoutée, puis tout revient comme avant. Le lecteur change seulement de piste :
 * la vidéo n'est pas relancée. Si des sous-titres sont déjà affichés, rien ne change.
 */
class RewindSubtitles(private val player: Player, private val enabled: () -> Boolean) {
    private val handler = Handler(Looper.getMainLooper())
    private var shown: TrackGroup? = null
    private var from = 0L
    private var until = 0L
    private val tick = object : Runnable {
        override fun run() {
            if (keeps(player.currentPosition, from, until)) handler.postDelayed(this, 500) else stop()
        }
    }

    val active: Boolean get() = shown != null

    /** Après un déplacement dans la vidéo. Renvoie true si les sous-titres viennent d'apparaître. */
    fun onSeek(before: Long, after: Long): Boolean {
        if (!isSmallRewind(before, after) || !enabled()) return false
        if (!active) {
            val parameters = player.trackSelectionParameters
            // Un choix de l'utilisateur sur les sous-titres (piste ou « aucun ») est toujours respecté.
            if (C.TRACK_TYPE_TEXT in parameters.disabledTrackTypes || parameters.overrides.keys.any { it.type == C.TRACK_TYPE_TEXT }) return false
            val track = choose(player.trackInfos(C.TRACK_TYPE_AUDIO), player.trackInfos(C.TRACK_TYPE_TEXT), Locale.getDefault().language) ?: return false
            val group = player.currentTracks.groups[track.group].mediaTrackGroup
            player.trackSelectionParameters = parameters.buildUpon().addOverride(TrackSelectionOverride(group, track.index)).build()
            shown = group
            from = after
            until = before + DURATION_MS
            handler.postDelayed(tick, 500)
            return true
        }
        from = minOf(from, after)
        until = maxOf(until, before + DURATION_MS)
        return false
    }

    /** Fin des 3 minutes, autre vidéo ou fermeture : seul notre choix de piste est retiré. */
    fun stop() {
        handler.removeCallbacks(tick)
        val group = shown ?: return
        shown = null
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverride(group).build()
    }

    /** L'utilisateur choisit lui-même ses sous-titres : son choix reste, même après les 3 minutes. */
    fun forget() {
        handler.removeCallbacks(tick)
        shown = null
    }

    companion object {
        const val DURATION_MS = 180_000L
        val FORCED = Regex("forc", RegexOption.IGNORE_CASE)
        val DESCRIBED = Regex("\\bsdh\\b|\\bcc\\b|malentendant|sourd|hearing", RegexOption.IGNORE_CASE)

        /** De 10 à 30 s, avec un peu de marge : le lecteur s'arrête parfois à côté. Plus loin, on cherche une scène. */
        fun isSmallRewind(before: Long, after: Long) = before - after in 8_000L..32_000L

        /** Encore utile : ni 3 minutes plus loin, ni reparti bien plus tôt dans la vidéo. */
        fun keeps(position: Long, from: Long, until: Long) = position in (from - 60_000L)..until

        private fun language(code: String?): String? =
            code?.lowercase(Locale.ROOT)?.substringBefore('-')?.takeIf { it.isNotEmpty() && it != "und" }

        /**
         * Sous-titres complets dans la langue écoutée ([device] si le flux ne dit pas laquelle) ; ceux pour malentendants
         * à défaut d'autres. Null : il n'y en a pas, ou des sous-titres sont déjà affichés.
         */
        fun choose(audio: List<TrackInfo>, text: List<TrackInfo>, device: String): TrackInfo? {
            fun forced(t: TrackInfo) = t.forced || FORCED.containsMatchIn(t.label.orEmpty())
            // Les sous-titres « forcés » (quelques phrases étrangères) sont mis par le lecteur, pas par l'utilisateur.
            if (text.any { it.selected && !forced(it) }) return null
            val heard = language(audio.firstOrNull { it.selected }?.language) ?: language(device)
            val fits = text.filter { it.supported && !forced(it) && language(it.language) == heard }
            return fits.firstOrNull { !it.described && !DESCRIBED.containsMatchIn(it.label.orEmpty()) } ?: fits.firstOrNull()
        }
    }
}
