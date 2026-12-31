package com.lexia.player.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.lexia.player.data.Http

@OptIn(UnstableApi::class)
fun httpFactory(transfer: TransferListener? = null): DefaultHttpDataSource.Factory = DefaultHttpDataSource.Factory()
    .setUserAgent(Http.USER_AGENT)
    .setAllowCrossProtocolRedirects(true)
    .setConnectTimeoutMs(15_000)
    .setReadTimeoutMs(30_000)
    .setTransferListener(transfer)

/** Réseau, formats et sauts communs à tous les lecteurs. */
@OptIn(UnstableApi::class)
private fun playerBuilder(context: Context, transfer: TransferListener? = null): ExoPlayer.Builder {
    val http = httpFactory(transfer)
    return ExoPlayer.Builder(context)
        .setMediaSourceFactory(SafeMediaSourceFactory(DefaultDataSource.Factory(context, http)))
        .setSeekBackIncrementMs(SEEK_STEP_MS)
        .setSeekForwardIncrementMs(SEEK_STEP_MS)
}

/** Lecteur du plein écran et de l'aperçu. */
@OptIn(UnstableApi::class)
fun buildExoPlayer(context: Context, pauseBuffer: Boolean = false, transfer: TransferListener? = null): ExoPlayer {
    val builder = playerBuilder(context, transfer)
    if (pauseBuffer) {
        // Mémoire tampon plus grande : permet de mettre le direct en pause puis de reprendre en différé.
        builder.setLoadControl(
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(30_000, PAUSE_BUFFER_MS.toInt(), 2_500, 5_000)
                .setTargetBufferBytes(PAUSE_BUFFER_BYTES)
                .setPrioritizeTimeOverSizeThresholds(false)
                .build(),
        )
    }
    return builder.build()
}

/** Une des [count] images de la mosaïque : petite réserve, petite définition si le flux a le choix, pas de sous-titres. */
@OptIn(UnstableApi::class)
fun buildMosaicPlayer(context: Context, count: Int): ExoPlayer {
    val (width, height) = MosaicRules.maxSize(count)
    val selector = DefaultTrackSelector(context)
    selector.setParameters(selector.buildUponParameters().setMaxVideoSize(width, height).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true))
    return playerBuilder(context)
        // Plus de décodeur matériel libre : Android essaie celui par logiciel.
        .setRenderersFactory(DefaultRenderersFactory(context).setEnableDecoderFallback(true))
        .setTrackSelector(selector)
        .setLoadControl(
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(5_000, 15_000, 1_000, 2_000)
                .setTargetBufferBytes(MosaicRules.bufferBytes(count, Runtime.getRuntime().maxMemory()))
                .setPrioritizeTimeOverSizeThresholds(false)
                .build(),
        )
        .build()
}

/**
 * Un format que l'appli ne contient pas (SmoothStreaming, RTSP ; DASH jusqu'à la 1.13.1) fait lever une exception par media3,
 * ce qui fermait l'appli (vu le 24/12/2026 dans l'aperçu). On le confie alors au lecteur ordinaire :
 * il échoue normalement, et [ChannelProblem] explique à l'écran que la chaîne n'est pas lisible.
 */
@OptIn(UnstableApi::class)
private class SafeMediaSourceFactory(
    private val data: DataSource.Factory,
    private val normal: DefaultMediaSourceFactory = DefaultMediaSourceFactory(data),
) : MediaSource.Factory by normal {
    override fun createMediaSource(mediaItem: MediaItem): MediaSource = try {
        normal.createMediaSource(mediaItem)
    } catch (e: RuntimeException) {
        ProgressiveMediaSource.Factory(data).createMediaSource(mediaItem)
    }
}

/** Saut des touches ◀ / ▶ (et ⏪ / ⏩) dans les films et séries. */
const val SEEK_STEP_MS = 10_000L

/** Durée maximale conservée pendant une pause du direct (limitée aussi par la mémoire). */
const val PAUSE_BUFFER_MS = 120_000L
private const val PAUSE_BUFFER_BYTES = 64 * 1024 * 1024

fun mediaItemFor(url: String): MediaItem {
    val builder = MediaItem.Builder().setUri(url)
    if (url.contains(".m3u8", ignoreCase = true)) builder.setMimeType(MimeTypes.APPLICATION_M3U8)
    return builder.build()
}

/**
 * Lecteur de l'aperçu (fenêtre en haut à droite de la liste des chaînes).
 * Il est arrêté avant d'ouvrir le plein écran : beaucoup d'abonnements n'autorisent qu'une connexion.
 */
object PreviewPlayer {
    private var player: ExoPlayer? = null
    private var currentUrl: String? = null

    /** Adresses de la même chaîne chez les autres comptes, essayées si la première refuse. */
    private var others: List<String> = emptyList()
    private var wasReady = false

    private fun next(): Boolean {
        val url = others.firstOrNull() ?: return false
        if (wasReady) return false
        others = others.drop(1)
        load(url)
        return true
    }

    private fun load(url: String) {
        val p = player ?: return
        p.setMediaItem(mediaItemFor(url))
        p.prepare()
        p.playWhenReady = true
    }

    /** Pourquoi l'aperçu ne s'affiche pas (null : tout va bien). */
    var problem by mutableStateOf<ChannelProblem?>(null)
        private set

    private val listener = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            if (!next()) problem = ChannelProblem.of(error).first
        }

        override fun onTracksChanged(tracks: Tracks) {
            if (ChannelProblem.noReadableVideo(tracks)) problem = ChannelProblem.FORMAT
        }

        override fun onPlaybackStateChanged(state: Int) {
            if (state != Player.STATE_READY) return
            wasReady = true
            if (problem == ChannelProblem.SLOW) problem = null
        }
    }

    /** Appelé après [ChannelProblem.SLOW_MS] : l'aperçu charge toujours. */
    fun checkSlow() {
        if (problem == null && player?.playbackState == Player.STATE_BUFFERING && !next()) problem = ChannelProblem.SLOW
    }

    fun get(context: Context): ExoPlayer =
        player ?: buildExoPlayer(context.applicationContext).also {
            it.volume = 1f
            it.addListener(listener)
            player = it
        }

    fun play(context: Context, urls: List<String>) {
        val url = urls.firstOrNull() ?: return
        val p = get(context)
        if (url == currentUrl && p.playbackState != androidx.media3.common.Player.STATE_IDLE) {
            p.play()
            return
        }
        currentUrl = url
        others = urls.drop(1)
        wasReady = false
        problem = null
        load(url)
    }

    fun stop() {
        problem = null
        currentUrl = null
        others = emptyList()
        player?.stop()
        player?.clearMediaItems()
    }

    fun release() {
        currentUrl = null
        player?.release()
        player = null
    }
}
