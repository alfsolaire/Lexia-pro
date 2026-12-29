package com.lexia.player.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.lexia.player.data.Variant
import com.lexia.player.i18n.S

/** Règles de la mosaïque. Rien d'Android ici : testé sur la JVM (src/test). */
object MosaicRules {
    /** Pourquoi une case reste noire. */
    enum class Reason {
        /** Le fournisseur refuse une connexion de plus. */
        CONNECTIONS,
        /** Plus de décodeur ou de mémoire pour une image de plus. */
        DEVICE,
        /** La chaîne elle-même : voir [ChannelProblem]. */
        CHANNEL,
    }

    /**
     * [others] : autres images à l'écran. On ne se fie pas au nombre d'écrans annoncé par le fournisseur (1.19.2) : seul un vrai refus compte.
     * Un refus ou une panne de décodeur ne met en cause le nombre d'images que si d'autres jouent déjà.
     */
    fun reason(problem: ChannelProblem, errorCode: Int, others: Int): Reason = when {
        others == 0 -> Reason.CHANNEL
        problem == ChannelProblem.TOO_MANY || problem == ChannelProblem.BLOCKED -> Reason.CONNECTIONS
        errorCode in DECODER_ERRORS -> Reason.DEVICE
        else -> Reason.CHANNEL
    }

    /** Un seul nouvel essai : certains fournisseurs coupent l'image précédente, et deux cases se chasseraient sans fin. */
    fun retries(problem: ChannelProblem, wasReady: Boolean, done: Int): Boolean = done == 0 && (wasReady || problem.mayRecover)

    /** Image la plus grande utile dans une case : sur les flux qui proposent plusieurs qualités, on prend la petite. */
    fun maxSize(count: Int): Pair<Int, Int> = if (count > 2) 960 to 540 else 1280 to 720

    /** Mémoire de réserve d'une image : un sixième de celle de l'appli pour toutes, entre 3 et 12 Mo chacune. */
    fun bufferBytes(count: Int, maxMemory: Long): Int = (maxMemory / 6 / count).coerceIn(3L * MB, 12L * MB).toInt()

    /** Les images démarrent l'une après l'autre : la télé n'ouvre pas quatre décodeurs d'un coup. */
    fun startDelay(rank: Int): Long = rank * 800L

    private const val MB = 1024 * 1024

    /** Décodeur impossible à ouvrir, en panne, ou repris par le système. */
    private val DECODER_ERRORS = setOf(4001, 4002, 4003, 4006)
}

/** Texte d'une case en panne. */
data class CellProblem(val problem: String, val action: String)

/** Une case de la mosaïque : son lecteur n'existe que pendant qu'elle joue. À utiliser sur le fil principal. */
@OptIn(UnstableApi::class)
class MosaicCell(private val context: Context) {
    var player by mutableStateOf<ExoPlayer?>(null)
        private set
    var problem by mutableStateOf<CellProblem?>(null)
        private set

    private val handler = Handler(Looper.getMainLooper())
    private var choices: List<Variant> = emptyList()
    private var at = 0

    /** Compte qui donne l'image, quand plusieurs sont réunis. */
    val account: String? get() = choices.getOrNull(at)?.account
    private var count = 2
    private var others: () -> Int = { 0 }
    private var heard = false
    private var wasReady = false
    private var retried = 0
    private val slow = Runnable { if (player?.playbackState == Player.STATE_BUFFERING && !next()) show(ChannelProblem.SLOW, 0) }
    private val stable = Runnable { retried = 0 }

    val playing: Boolean get() = player != null && problem == null

    /** [choices] : la chaîne chez chaque compte, dans l'ordre où les essayer. [others] : nombre d'autres cases qui jouent, au moment d'une panne. */
    fun start(choices: List<Variant>, count: Int, delayMs: Long, others: () -> Int) {
        stop()
        this.choices = choices
        at = 0
        this.count = count
        this.others = others
        retried = 0
        handler.postDelayed({ open() }, delayMs)
    }

    fun retry() {
        if (choices.isNotEmpty()) start(choices, count, 0, others)
    }

    /** Le compte essayé refuse la chaîne : au suivant. */
    private fun next(): Boolean {
        if (wasReady || at + 1 >= choices.size) return false
        at++
        handler.removeCallbacksAndMessages(null)
        release()
        handler.post { open() }
        return true
    }

    /** Le son suit la case sélectionnée : les autres ne décodent pas le leur. */
    fun hear(on: Boolean) {
        heard = on
        player?.let { it.trackSelectionParameters = it.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, !on).build() }
    }

    fun stop() {
        handler.removeCallbacksAndMessages(null)
        release()
        choices = emptyList()
        problem = null
    }

    private fun release() {
        val p = player
        player = null
        p?.release()
    }

    private fun open() {
        val url = choices.getOrNull(at)?.url ?: return
        release()
        wasReady = false
        try {
            val p = buildMosaicPlayer(context, count)
            player = p
            p.addListener(Listener(p))
            hear(heard)
            p.setMediaItem(mediaItemFor(url))
            p.prepare()
            p.playWhenReady = true
            handler.postDelayed(slow, ChannelProblem.SLOW_MS)
        } catch (e: RuntimeException) {
            fail(ChannelProblem.UNKNOWN, 0)
        } catch (e: OutOfMemoryError) {
            release()
            problem = CellProblem(S.mosaicDevice, S.mosaicDeviceAction)
        }
    }

    private fun fail(what: ChannelProblem, errorCode: Int) {
        if (next()) return
        handler.removeCallbacksAndMessages(null)
        val again = MosaicRules.retries(what, wasReady, retried)
        // Le lecteur en panne est libéré tout de suite : ses décodeurs et sa connexion servent aux autres.
        release()
        if (again) {
            retried++
            handler.postDelayed({ open() }, RETRY_MS)
        } else {
            show(what, errorCode)
        }
    }

    private fun show(what: ChannelProblem, errorCode: Int) {
        problem = when (MosaicRules.reason(what, errorCode, others())) {
            MosaicRules.Reason.CONNECTIONS -> CellProblem(S.mosaicLimit, S.mosaicLimitAction)
            MosaicRules.Reason.DEVICE -> CellProblem(S.mosaicDevice, S.mosaicDeviceAction)
            MosaicRules.Reason.CHANNEL -> what.info("").let { CellProblem(it.problem, it.action) }
        }
    }

    private inner class Listener(private val own: ExoPlayer) : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            if (own === player) fail(ChannelProblem.of(error).first, error.errorCode)
        }

        override fun onTracksChanged(tracks: Tracks) {
            if (own === player && ChannelProblem.noReadableVideo(tracks)) {
                if (next()) return
                release()
                show(ChannelProblem.FORMAT, 0)
            }
        }

        override fun onPlaybackStateChanged(state: Int) {
            if (own !== player) return
            when (state) {
                Player.STATE_READY -> {
                    wasReady = true
                    problem = null
                    handler.removeCallbacks(slow)
                    handler.removeCallbacks(stable)
                    handler.postDelayed(stable, STABLE_MS)
                }
                Player.STATE_BUFFERING -> {
                    handler.removeCallbacks(slow)
                    handler.postDelayed(slow, ChannelProblem.SLOW_MS)
                }
                // Le serveur a fermé un direct : coupure, ou connexion donnée à une autre image.
                Player.STATE_ENDED -> fail(ChannelProblem.UNKNOWN, 0)
                else -> Unit
            }
        }
    }

    private companion object {
        /** Le temps que le fournisseur libère la connexion précédente. */
        const val RETRY_MS = 3_000L
        const val STABLE_MS = 60_000L
    }
}
