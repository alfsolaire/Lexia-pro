package com.lexia.player.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.lexia.player.data.Http

/** Construction commune des lecteurs (plein écran et aperçu). */
@OptIn(UnstableApi::class)
fun buildExoPlayer(context: Context, pauseBuffer: Boolean = false): ExoPlayer {
    val http = DefaultHttpDataSource.Factory()
        .setUserAgent(Http.USER_AGENT)
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(15_000)
        .setReadTimeoutMs(30_000)
    val builder = ExoPlayer.Builder(context)
        .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http)))
        .setSeekBackIncrementMs(SEEK_STEP_MS)
        .setSeekForwardIncrementMs(SEEK_STEP_MS)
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

    /** Pourquoi l'aperçu ne s'affiche pas (null : tout va bien). */
    var problem by mutableStateOf<ChannelProblem?>(null)
        private set

    private val listener = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            problem = ChannelProblem.of(error).first
        }

        override fun onTracksChanged(tracks: Tracks) {
            if (ChannelProblem.noReadableVideo(tracks)) problem = ChannelProblem.FORMAT
        }

        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_READY && problem == ChannelProblem.SLOW) problem = null
        }
    }

    /** Appelé après [ChannelProblem.SLOW_MS] : l'aperçu charge toujours. */
    fun checkSlow() {
        if (problem == null && player?.playbackState == Player.STATE_BUFFERING) problem = ChannelProblem.SLOW
    }

    fun get(context: Context): ExoPlayer =
        player ?: buildExoPlayer(context.applicationContext).also {
            it.volume = 1f
            it.addListener(listener)
            player = it
        }

    fun play(context: Context, url: String) {
        val p = get(context)
        if (url == currentUrl && p.playbackState != androidx.media3.common.Player.STATE_IDLE) {
            p.play()
            return
        }
        currentUrl = url
        problem = null
        p.setMediaItem(mediaItemFor(url))
        p.prepare()
        p.playWhenReady = true
    }

    fun stop() {
        problem = null
        currentUrl = null
        player?.stop()
        player?.clearMediaItems()
    }

    fun release() {
        currentUrl = null
        player?.release()
        player = null
    }
}
