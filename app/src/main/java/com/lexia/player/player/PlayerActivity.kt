package com.lexia.player.player

import com.lexia.player.data.Planner
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.Build
import android.os.PersistableBundle
import android.widget.ImageView
import androidx.compose.ui.graphics.asAndroidBitmap
import com.lexia.player.ui.qrBitmap
import com.lexia.player.i18n.S
import com.lexia.player.ui.isTouchDevice
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.common.util.Util
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import coil.imageLoader
import coil.request.ImageRequest
import com.lexia.player.billing.Feature
import com.lexia.player.billing.Licensing
import com.lexia.player.data.Content
import com.lexia.player.data.ContentType
import com.lexia.player.data.Parental
import com.lexia.player.data.Prefs
import com.lexia.player.data.Session
import com.lexia.player.data.choices
import com.lexia.player.data.favoriteKey
import com.lexia.player.data.programmes
import com.lexia.player.ui.timeRange
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

@OptIn(UnstableApi::class)
class PlayerActivity : ComponentActivity() {

    private lateinit var playerView: PlayerView
    private lateinit var overlay: TextView
    private var player: ExoPlayer? = null
    private lateinit var prefs: Prefs
    private var current: Content? = null
    private var epgJob: Job? = null
    private var pausedAt = 0L
    private var errorShown = false

    /** Un message d'explication est à l'écran. */
    private var problemShown = false
    private var retrying = false

    /** Quel compte est essayé, quand plusieurs proposent cette chaîne (« Tous mes comptes »). */
    private var attempt = 0

    /** La chaîne en cours a déjà donné une image. */
    private var wasReady = false
    private var slowPending = false
    private val slowCheck = Runnable {
        slowPending = false
        val p = player
        if (p != null && p.playWhenReady && p.playbackState != Player.STATE_READY) {
            if (!tryOtherAccount()) showProblem(ChannelProblem.SLOW, "TIMEOUT")
        }
    }
    private var lastLiveRetry = 0L
    private var recorder: LiveRecorder? = null
    private var rewindSubtitles: RewindSubtitles? = null
    private var inTimeshift = false
    private var timeshiftDelayMs = 0L

    /** 1.20.0 : dernières minutes du direct, pour revenir en arrière (null : pas possible sur cette chaîne ou cet appareil). */
    private var liveBuffer: LiveBuffer? = null

    /** Relecture en cours : moment et place du [liveBuffer] où elle commence ; place à -1 : le lecteur est sur la connexion du direct. */
    private var replayMs = 0L
    private var replayAt = -1L
    private val liveBaseMs: Long get() = if (replayAt >= 0) replayMs else liveBuffer?.liveStartMs ?: 0

    /** Avance normale du réseau sur l'image quand on regarde au direct. */
    private var liveLeadMs = 0L
    private var rewindTarget: Long? = null
    private var rewindButton: View? = null
    private var forwardButton: View? = null
    private var liveButton: View? = null
    private var touch = false
    private var downX = 0f
    private var downY = 0f
    private var swipeAllowed = false
    private val reconnect = Runnable {
        lastLiveRetry = System.currentTimeMillis()
        showOverlay(S.reconnecting, 3000)
        retrying = true
        play(PlayQueue.index)
        retrying = false
    }
    private val applyRewind = Runnable { replayFrom(rewindTarget) }
    private val startRecorder = Runnable { recorder?.start() }
    private val handler = Handler(Looper.getMainLooper())
    private val hideOverlay = Runnable { overlay.visibility = View.GONE }
    private lateinit var infoPanel: TextView
    private val streamInfo = StreamInfo()
    private val planBanner by lazy {
        PlanBanner(this, lifecycleScope, currentKey = { current?.let { favoriteKey(it) } }) {
            PlayQueue.sensitive = Parental.unlocked
            play(PlayQueue.index)
        }
    }
    private lateinit var addressPanel: LinearLayout
    private var subtitleButton: View? = null
    private val subtitleMenu by lazy { SubtitleMenu(this, ::pickSubtitles) }
    private val hideAddress = Runnable { showAddress(false) }
    private val infoTick = object : Runnable {
        override fun run() {
            val p = player ?: return
            val item = PlayQueue.items.getOrNull(PlayQueue.index) ?: return
            infoPanel.text = streamInfo.text(p, item.name, current?.url.orEmpty(), SystemClock.elapsedRealtime())
            handler.postDelayed(this, 1000)
        }
    }
    private val periodicSave = object : Runnable {
        override fun run() {
            saveProgress()
            handler.postDelayed(this, SAVE_INTERVAL_MS)
        }
    }

    private val isLive: Boolean
        get() = PlayQueue.items.getOrNull(PlayQueue.index)?.type == ContentType.LIVE

    private val isPodcast: Boolean
        get() = PlayQueue.items.getOrNull(PlayQueue.index)?.podcast == true

    /** Vitesses proposées pour les podcasts (▲ / ▼). */
    private val speeds = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)
    private var speedIndex = 1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (PlayQueue.items.isEmpty()) {
            finish()
            return
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        prefs = Prefs(this)

        playerView = PlayerView(this).apply {
            setBackgroundColor(Color.BLACK)
            setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
            setKeepContentOnPlayerReset(true) // garde l'image figée pendant la pause du direct
            controllerShowTimeoutMs = 4000
            keepScreenOn = true
        }
        overlay = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 22f
            setPadding(36, 20, 36, 20)
            setBackgroundColor(0xB0000000.toInt())
            visibility = View.GONE
        }
        infoPanel = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 17f
            setLineSpacing(0f, 1.25f)
            setPadding(36, 28, 36, 28)
            setBackgroundColor(0xD0101722.toInt())
            visibility = View.GONE
            setOnClickListener { showInfo(false) }
            isFocusable = false
        }
        addressPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(36, 28, 36, 28)
            setBackgroundColor(0xF0101722.toInt())
            visibility = View.GONE
            setOnClickListener { showAddress(false) }
            isFocusable = false
        }
        // Ajoutés à gauche de la barre : ⓘ d'abord, puis ⧉ à sa droite.
        addBarButton("⧉", S.copyAddress, 0) { showAddress(true) }
        addBarButton("ⓘ", S.streamInfo, 0) { showInfo(infoPanel.visibility != View.VISIBLE) }
        // Au doigt : avancer et revenir au direct (à la télécommande : ▶ et ⏩).
        touch = isTouchDevice(this)
        if (touch) {
            liveButton = addBarButton("⏭", S.backToLive, 0) { backToLive() }?.apply { visibility = View.GONE }
            forwardButton = addBarButton("⏩", "+10 s", 0) { if (liveDelay() > LIVE_EDGE_MS) liveStep(SEEK_STEP_MS) else alreadyLive() }?.apply { visibility = View.GONE }
        }
        rewindButton = addBarButton("⏪", S.rewindLive, 0) { liveStep(-SEEK_STEP_MS) }?.apply { visibility = View.GONE }
        // Visible seulement si la vidéo a des sous-titres (voir onTracksChanged).
        subtitleButton = addBarButton("💬", S.subtitles, 0) { showSubtitles() }?.apply { visibility = View.GONE }
        val root = FrameLayout(this)
        root.addView(playerView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(
            overlay,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START)
                .apply { setMargins(56, 48, 56, 0) },
        )
        root.addView(
            infoPanel,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END)
                .apply { setMargins(56, 48, 56, 0) },
        )
        root.addView(
            addressPanel,
            FrameLayout.LayoutParams((420 * resources.displayMetrics.density).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER),
        )
        root.addView(
            subtitleMenu.view,
            FrameLayout.LayoutParams((340 * resources.displayMetrics.density).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL or Gravity.END)
                .apply { setMargins(0, 48, 56, 48) },
        )
        setContentView(root)
    }

    /** Bouton dans la barre de lecture, à côté de ⚙ (au doigt ou à la télécommande). */
    private fun addBarButton(symbol: String, label: String, at: Int, action: () -> Unit): View? {
        val bar = playerView.findViewById<ViewGroup>(androidx.media3.ui.R.id.exo_basic_controls) ?: return null
        val size = (48 * resources.displayMetrics.density).toInt()
        val button = TextView(this).apply {
            text = symbol
            contentDescription = label
            setTextColor(Color.WHITE)
            textSize = 24f
            gravity = Gravity.CENTER
            isFocusable = true
            isClickable = true
            setOnFocusChangeListener { v, focused -> v.setBackgroundColor(if (focused) 0x55FFFFFF else Color.TRANSPARENT) }
            setOnClickListener {
                action()
                playerView.hideController()
            }
        }
        bar.addView(button, at, LinearLayout.LayoutParams(size, size))
        return button
    }

    private fun subtitleChoices(): List<TrackInfo> =
        player?.let { SubtitleTracks.choices(it.trackInfos(C.TRACK_TYPE_TEXT)) }.orEmpty()

    private fun showSubtitles() {
        val tracks = subtitleChoices()
        if (tracks.isNotEmpty()) subtitleMenu.show(tracks)
    }

    /**
     * Choix à la main ([track] null : sans sous-titres). Il l'emporte sur l'affichage automatique après un retour en arrière,
     * jusqu'à la sortie du lecteur ; l'épisode suivant garde la langue choisie.
     */
    private fun pickSubtitles(track: TrackInfo?, name: String) {
        val p = player ?: return
        rewindSubtitles?.forget()
        val choice = p.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, track == null).setPreferredTextLanguage(track?.language)
        if (track != null) {
            val group = p.currentTracks.groups.getOrNull(track.group)?.mediaTrackGroup ?: return
            choice.addOverride(TrackSelectionOverride(group, track.index))
        }
        p.trackSelectionParameters = choice.build()
        showOverlay("💬  $name", 2000)
    }

    /**
     * Copie l'adresse du flux et la montre en QR code, pour la récupérer au téléphone. Elle contient souvent
     * l'identifiant et le mot de passe de l'abonnement : jamais écrite à l'écran, et le QR code disparaît seul.
     */
    private fun showAddress(show: Boolean) {
        handler.removeCallbacks(hideAddress)
        addressPanel.removeAllViews()
        addressPanel.visibility = View.GONE
        val url = current?.url?.takeIf { show && it.isNotBlank() } ?: return
        val clip = ClipData.newPlainText(S.copyAddress, url)
        if (Build.VERSION.SDK_INT >= 33) {
            clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        }
        val copied = runCatching { getSystemService(ClipboardManager::class.java).setPrimaryClip(clip) }.isSuccess
        fun line(text: String, size: Float) = TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        val side = (220 * resources.displayMetrics.density).toInt()
        if (copied) addressPanel.addView(line(S.addressCopied, 20f))
        runCatching { qrBitmap(url).asAndroidBitmap() }.getOrNull()?.let { qr ->
            addressPanel.addView(ImageView(this).apply { setImageBitmap(qr) }, LinearLayout.LayoutParams(side, side).apply { setMargins(0, 24, 0, 24) })
            addressPanel.addView(line(S.addressScan, 16f))
        }
        addressPanel.addView(line("⚠  " + S.addressPrivate, 14f).apply { setTextColor(0xFFFFC46B.toInt()); setPadding(0, 16, 0, 0) })
        addressPanel.visibility = View.VISIBLE
        handler.postDelayed(hideAddress, ADDRESS_MS)
    }

    private fun showInfo(show: Boolean) {
        handler.removeCallbacks(infoTick)
        streamInfo.reset()
        infoPanel.visibility = if (show) View.VISIBLE else View.GONE
        if (show) infoTick.run()
    }

    override fun onStart() {
        super.onStart()
        if (PlayQueue.sensitive && !Parental.unlocked) {
            finish()
            return
        }
        if (::playerView.isInitialized) {
            Planner.init(this)
            initPlayer()
            planBanner.start()
        }
    }

    override fun onStop() {
        super.onStop()
        planBanner.stop()
        releasePlayer()
    }

    private fun initPlayer() {
        if (player != null) return
        PreviewPlayer.stop()
        val exo = buildExoPlayer(this, pauseBuffer = true, transfer = streamInfo)
        exo.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                // En direct (ou en différé), une coupure renvoie au direct, une fois toutes les 20 s au plus.
                val now = System.currentTimeMillis()
                val (problem, code) = ChannelProblem.of(error)
                if (tryOtherAccount()) return
                if (isLive && (wasReady || problem.mayRecover) && now - lastLiveRetry > 20_000) {
                    lastLiveRetry = now
                    showOverlay(S.reconnecting, 3000)
                    retrying = true
                    play(PlayQueue.index)
                    retrying = false
                    return
                }
                // Message clair + OK pour réessayer (Retour pour revenir à la liste).
                showProblem(problem, code)
            }

            override fun onTracksChanged(tracks: Tracks) {
                val subtitles = subtitleChoices().isNotEmpty()
                subtitleButton?.visibility = if (subtitles) View.VISIBLE else View.GONE
                // Les pistes ont changé : une liste ouverte désignerait les anciennes.
                if (!subtitles) subtitleMenu.hide()
                if (ChannelProblem.noReadableVideo(tracks)) {
                    // Après cet événement : changer de vidéo pendant qu'il est distribué troublerait le lecteur.
                    handler.post { if (player != null && !tryOtherAccount()) showProblem(ChannelProblem.FORMAT, "VIDEO_FORMAT") }
                }
            }

            override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
                if (reason != Player.DISCONTINUITY_REASON_SEEK || isLive || isPodcast || old.mediaItemIndex != new.mediaItemIndex) return
                if (rewindSubtitles?.onSeek(old.positionMs, new.positionMs) == true) showOverlay("💬  " + S.rewindSubtitlesShown, 2500)
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (isLive) handleLivePause(playWhenReady)
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) {
                    wasReady = true
                    cancelSlowCheck()
                    if (problemShown && !ChannelProblem.noReadableVideo(exo.currentTracks)) clearProblem()
                } else if (state == Player.STATE_BUFFERING && !problemShown && !slowPending) {
                    slowPending = true
                    handler.postDelayed(slowCheck, ChannelProblem.SLOW_MS)
                }
                if (state == Player.STATE_ENDED && replayAt >= 0) {
                    // Une coupure de la chaîne au milieu de ce qu'on revoit : la suite est dans le fichier.
                    liveBuffer?.afterCut(replayAt)?.let {
                        openReplay(it)
                        return
                    }
                }
                if (state == Player.STATE_ENDED && inTimeshift) {
                    play(PlayQueue.index)
                    showOverlay(S.timeshiftEnded, 3500)
                    return
                }
                if (state == Player.STATE_ENDED && isLive && liveBuffer != null) {
                    // Le serveur a raccroché : l'image resterait figée. Jamais deux appels à moins de 5 s.
                    handler.postDelayed(reconnect, (lastLiveRetry + 5_000 - System.currentTimeMillis()).coerceIn(0, 5_000))
                    return
                }
                if (state != Player.STATE_ENDED || isLive) return
                current?.let { c ->
                    c.choices.forEach { v -> v.url?.let(prefs::clearResume) }
                    if (c.podcast) c.url?.let(prefs::markListened)
                }
                current = null
                // Enchaîne automatiquement l'épisode suivant.
                if (PlayQueue.index + 1 < PlayQueue.items.size) play(PlayQueue.index + 1)
            }
        })
        exo.playWhenReady = true
        LiveBuffer.clean(cacheDir)
        player = exo
        rewindSubtitles = RewindSubtitles(exo) { prefs.rewindSubtitles }
        playerView.player = exo
        playerView.requestFocus()
        play(PlayQueue.index)
        handler.postDelayed(periodicSave, SAVE_INTERVAL_MS)
    }

    private fun releasePlayer() {
        stopTimeshift()
        saveProgress()
        epgJob?.cancel()
        handler.removeCallbacks(periodicSave)
        handler.removeCallbacks(hideOverlay)
        if (::infoPanel.isInitialized) showInfo(false)
        if (::addressPanel.isInitialized) showAddress(false)
        if (::playerView.isInitialized) subtitleMenu.hide()
        cancelSlowCheck()
        rewindSubtitles?.stop()
        rewindSubtitles = null
        player?.release()
        player = null
        if (::playerView.isInitialized) playerView.player = null
    }

    /** Un compte refuse la chaîne au démarrage : le suivant prend le relais. Une fois l'image arrivée, on n'en change plus. */
    private fun tryOtherAccount(): Boolean {
        val next = PlayQueue.items.getOrNull(PlayQueue.index)?.choices?.getOrNull(attempt + 1) ?: return false
        if (wasReady) return false
        attempt++
        cancelSlowCheck()
        retrying = true
        play(PlayQueue.index)
        retrying = false
        showOverlay(S.otherAccount(next.accountName), 4000)
        return true
    }

    private fun play(index: Int) {
        val items = PlayQueue.items
        if (items.isEmpty()) return
        val i = ((index % items.size) + items.size) % items.size
        PlayQueue.index = i
        if (!retrying) attempt = 0
        val choices = items[i].choices
        val chosen = choices.getOrNull(attempt) ?: return
        val url = chosen.url ?: return
        val item = items[i].copy(url = url)
        // Même chaîne rappelée (coupure, retour au direct) : ce qui est déjà gardé reste relisible.
        stopTimeshift(keep = item.type == ContentType.LIVE && current?.url == url)
        for (b in listOf(rewindButton, forwardButton, liveButton)) b?.visibility = if (item.type == ContentType.LIVE) View.VISIBLE else View.GONE
        rewindSubtitles?.stop()
        subtitleMenu.hide()
        // La piste choisie appartient à la vidéo précédente ; la langue choisie, elle, reste.
        player?.let { it.trackSelectionParameters = it.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_TEXT).build() }
        saveProgress()
        current = item
        streamInfo.reset()
        clearProblem()
        // Une reconnexion automatique ne remet pas le délai à zéro.
        if (!retrying) {
            cancelSlowCheck()
            wasReady = false
        }
        pausedAt = 0
        // Les épisodes sont mémorisés via leur série (au moment de l'ouvrir) ; les podcasts ont leurs abonnements.
        if (item.type != ContentType.SERIES && !item.podcast) prefs.addRecent(item.type, favoriteKey(item))
        showArtwork(item)

        val savedAt = if (item.type == ContentType.LIVE) null else choices.firstNotNullOfOrNull { v -> v.url?.let(prefs::resumePosition) }
        val resumeAt = savedAt?.takeIf { Licensing.has(Feature.RESUME) }
        player?.run {
            val buffer = if (item.type == ContentType.LIVE) openLiveBuffer(url) else null
            when {
                buffer != null -> setMediaSource(
                    ProgressiveMediaSource.Factory { buffer.live(httpFactory(streamInfo)) }.createMediaSource(mediaItemFor(url)),
                )
                resumeAt != null -> setMediaItem(mediaItemFor(url), resumeAt)
                else -> setMediaItem(mediaItemFor(url))
            }
            prepare()
            play()
        }

        epgJob?.cancel()
        if (item.type == ContentType.LIVE) {
            val title = "${i + 1}.  ${item.name}"
            showOverlay(title, 4000)
            val provider = Session.provider ?: return
            epgJob = lifecycleScope.launch {
                val epg = try {
                    provider.programmes(item)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emptyList()
                }
                val now = System.currentTimeMillis()
                val nowShowing = epg.firstOrNull { it.start <= now && it.end > now }
                val next = epg.firstOrNull { it.start >= (nowShowing?.end ?: now) }
                if (problemShown || (nowShowing == null && next == null)) return@launch
                val text = buildString {
                    append(title)
                    nowShowing?.let { append("\n" + S.nowOverlay(it.title, timeRange(it))) }
                    next?.let { append("\n" + S.nextOverlay(it.title, timeRange(it))) }
                }
                showOverlay(text, 6000)
            }
        } else if (resumeAt != null) {
            showOverlay("${item.name}\n" + S.resumeAt(formatTime(resumeAt)), 4000)
        } else if (savedAt != null) {
            showOverlay("${item.name}\n" + S.premiumOnly(S.featureName(Feature.RESUME.id)), 4000)
        } else {
            showOverlay(item.name, 3500)
        }
    }

    /** Mémorise la position d'un film ou d'un épisode pour reprendre plus tard. */
    private fun saveProgress() {
        val item = current ?: return
        if (item.type == ContentType.LIVE) return
        val url = item.url ?: return
        val p = player ?: return
        val duration = p.duration
        if (duration == C.TIME_UNSET || duration <= 0) return
        val position = p.currentPosition
        when {
            position >= duration * 0.95 -> {
                item.choices.forEach { v -> v.url?.let(prefs::clearResume) }
                if (item.podcast) prefs.markListened(url)
            }
            position > MIN_RESUME_MS -> {
                // Une seule position par film, quel que soit le compte qui le donne.
                item.choices.forEach { v -> v.url?.takeIf { it != url }?.let(prefs::clearResume) }
                prefs.saveResume(url, position, duration)
            }
        }
    }

    private fun formatTime(ms: Long): String {
        val total = ms / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    private fun showOverlay(text: String, durationMs: Long) {
        overlay.text = text
        overlay.visibility = View.VISIBLE
        handler.removeCallbacks(hideOverlay)
        handler.postDelayed(hideOverlay, durationMs)
    }

    /** Touche déjà traitée à l'appui : son relâchement ne doit pas ouvrir les boutons du lecteur (sinon on ne peut plus zapper). */
    private var swallowUp = 0

    /** Au doigt : glisser change de chaîne (comme sur iPhone), toucher un message d'erreur réessaie. */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                // Boutons affichés ou panneau ouvert : le doigt sert à autre chose (barre de temps…).
                swipeAllowed = ::playerView.isInitialized && !playerView.isControllerFullyVisible &&
                    infoPanel.visibility != View.VISIBLE && addressPanel.visibility != View.VISIBLE && subtitleMenu.view.visibility != View.VISIBLE
            }
            MotionEvent.ACTION_POINTER_DOWN -> swipeAllowed = false
            MotionEvent.ACTION_UP -> if (swipeAllowed) {
                val step = swipeStep(event.x - downX, event.y - downY, 80 * resources.displayMetrics.density)
                if (errorShown || (isLive && step != 0)) {
                    // Le geste est pris : la vue du dessous n'ouvre pas ses boutons.
                    val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                    play(PlayQueue.index + if (isLive) step else 0)
                    return true
                }
            }
        }
        return super.dispatchTouchEvent(event)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (planBanner.onKey(event)) return true
        if (event.action == KeyEvent.ACTION_UP && event.keyCode == swallowUp) {
            swallowUp = 0
            return true
        }
        if (handleKey(event)) {
            if (event.action == KeyEvent.ACTION_DOWN && event.keyCode !in KEYS_ON_RELEASE) swallowUp = event.keyCode
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun handleKey(event: KeyEvent): Boolean {
        // QR code de l'adresse affiché : Retour ou OK le ferment, une autre touche aussi puis agit normalement.
        if (::addressPanel.isInitialized && addressPanel.visibility == View.VISIBLE) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_BACK -> {
                    if (event.action == KeyEvent.ACTION_UP) showAddress(false)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    showAddress(false)
                    return true
                }
                else -> if (event.action == KeyEvent.ACTION_DOWN) showAddress(false)
            }
        }
        if (::playerView.isInitialized) {
            if (subtitleMenu.onKey(event)) return true
            // Touche « sous-titres » de certaines télécommandes.
            if (event.keyCode == KeyEvent.KEYCODE_CAPTIONS && subtitleChoices().isNotEmpty()) {
                if (event.action == KeyEvent.ACTION_UP) showSubtitles()
                return true
            }
        }
        if (::infoPanel.isInitialized) {
            val open = infoPanel.visibility == View.VISIBLE
            // ☰ (ou la touche Info) ouvre et ferme les infos du flux ; Retour les ferme sans quitter la chaîne.
            when (event.keyCode) {
                KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO -> {
                    if (event.action == KeyEvent.ACTION_UP) showInfo(!open)
                    return true
                }
                KeyEvent.KEYCODE_BACK -> if (open && !playerView.isControllerFullyVisible) {
                    if (event.action == KeyEvent.ACTION_UP) showInfo(false)
                    return true
                }
            }
        }
        if (errorShown && event.action == KeyEvent.ACTION_DOWN &&
            (event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER)
        ) {
            play(PlayQueue.index)
            return true
        }
        // En direct, haut/bas (ou CH+/CH-) changent de chaîne quand les commandes sont masquées.
        if (inTimeshift && event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) {
            return backToLive()
        }
        // En direct : ◀ / ⏪ recule de 10 s, ▶ avance de 10 s quand on est en différé.
        if (isLive && !errorShown && event.action == KeyEvent.ACTION_DOWN && ::playerView.isInitialized) {
            val hidden = !playerView.isControllerFullyVisible
            when (event.keyCode) {
                // Sans passer par PlayerView, qui ouvrirait ses boutons : ils gêneraient ◀ et ▶.
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> if (hidden && event.repeatCount == 0) {
                    player?.let { it.playWhenReady = !it.playWhenReady }
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_REWIND -> return liveStep(-SEEK_STEP_MS)
                KeyEvent.KEYCODE_DPAD_LEFT -> if (hidden) return liveStep(-SEEK_STEP_MS)
                // Déjà au direct : un ▶ de trop ouvrait les boutons, et ◀ ne reculait plus.
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (hidden) {
                    if (liveDelay() > LIVE_EDGE_MS) return liveStep(SEEK_STEP_MS)
                    if (liveBuffer?.canRewind == true) return alreadyLive()
                }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                    if (liveBuffer == null && liveDelay() > LIVE_EDGE_MS) return backToLive()
                    if (hidden && liveBuffer?.canRewind == true) return alreadyLive()
                }
            }
        }
        // Podcasts : ◀ / ⏪ recule de 30 s, ▶ / ⏩ avance de 30 s, ▲ / ▼ change la vitesse.
        if (isPodcast && event.action == KeyEvent.ACTION_DOWN && ::playerView.isInitialized && !playerView.isControllerFullyVisible) {
            val p = player
            if (p != null) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> {
                        p.seekTo((p.currentPosition - PODCAST_STEP_MS).coerceAtLeast(0))
                        showOverlay("⏪  −30 s   (${formatTime(p.currentPosition)})", 1500)
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                        p.seekTo(p.currentPosition + PODCAST_STEP_MS)
                        showOverlay("⏩  +30 s   (${formatTime(p.currentPosition)})", 1500)
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                        speedIndex = (speedIndex + if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP) 1 else -1)
                            .coerceIn(0, speeds.lastIndex)
                        p.setPlaybackSpeed(speeds[speedIndex])
                        showOverlay(S.podcastSpeed(speedLabel(speeds[speedIndex])), 1500)
                        return true
                    }
                }
            }
        }
        // Films et séries : ◀ / ⏪ recule de 10 s, ▶ / ⏩ avance de 10 s (commandes masquées).
        if (!isLive && event.action == KeyEvent.ACTION_DOWN && ::playerView.isInitialized && !playerView.isControllerFullyVisible) {
            val p = player
            if (p != null) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> {
                        p.seekBack()
                        val subtitles = if (rewindSubtitles?.active == true) "\n💬  " + S.rewindSubtitlesShown else ""
                        showOverlay("⏪  −10 s   (${formatTime(p.currentPosition)})$subtitles", if (subtitles.isEmpty()) 1500 else 2500)
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                        p.seekForward()
                        showOverlay("⏩  +10 s   (${formatTime(p.currentPosition)})", 1500)
                        return true
                    }
                }
            }
        }
        if (isLive && event.action == KeyEvent.ACTION_DOWN && ::playerView.isInitialized && !playerView.isControllerFullyVisible) {
            // En différé, ▲ / ▼ font ce que dit l'écran : retour au direct, sans perdre ce qui est gardé. CH+ / CH- zappent.
            if (inTimeshift && (event.keyCode == KeyEvent.KEYCODE_DPAD_UP || event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN)) return backToLive()
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> {
                    play(PlayQueue.index + 1)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                    play(PlayQueue.index - 1)
                    return true
                }
            }
        }
        // CH+ / CH- zappent même quand les boutons sont affichés.
        if (isLive && event.action == KeyEvent.ACTION_DOWN &&
            (event.keyCode == KeyEvent.KEYCODE_CHANNEL_UP || event.keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN)
        ) {
            play(PlayQueue.index + if (event.keyCode == KeyEvent.KEYCODE_CHANNEL_UP) 1 else -1)
            return true
        }
        return false
    }

    /** Garde les dernières minutes de la chaîne, si l'appareil a la place et si le format s'y prête. */
    private fun openLiveBuffer(url: String): LiveBuffer? {
        if (!prefs.liveRewind || !Licensing.has(Feature.LIVE_PAUSE)) return null
        val uri = Uri.parse(url)
        if (uri.scheme?.lowercase() !in setOf("http", "https") || url.contains(".m3u8", ignoreCase = true)) return null
        if (Util.inferContentType(uri) != C.CONTENT_TYPE_OTHER) return null
        return liveBuffer ?: LiveBuffer.create(cacheDir).also { liveBuffer = it }
    }

    /** Retard sur le direct, en millisecondes. */
    private fun liveDelay(): Long {
        val p = player ?: return 0
        val buffer = liveBuffer
        return when {
            buffer != null && !buffer.canRewind -> timeshiftDelayMs
            buffer != null -> if (!inTimeshift && pausedAt == 0L) 0 else buffer.latestMs - liveLeadMs - (rewindTarget ?: (liveBaseMs + p.currentPosition))
            inTimeshift -> timeshiftDelayMs
            p.isCurrentMediaItemLive && p.isCurrentMediaItemSeekable ->
                p.currentTimeline.getWindow(p.currentMediaItemIndex, Timeline.Window()).defaultPositionMs - p.currentPosition
            else -> 0
        }
    }

    private fun alreadyLive(): Boolean {
        showOverlay(S.backToLive, 1500)
        return true
    }

    private fun backToLive(): Boolean {
        val p = player ?: return false
        val buffer = liveBuffer
        if (buffer != null && buffer.canRewind && buffer.receiving) {
            // La connexion est restée ouverte : on rattrape dans le fichier, sans rappeler le serveur.
            handler.removeCallbacks(applyRewind)
            replayFrom(buffer.latestMs - maxOf(liveLeadMs, LIVE_RETURN_MS))
            inTimeshift = false
            timeshiftDelayMs = 0
        } else if (buffer == null && !inTimeshift && p.isCurrentMediaItemLive) {
            p.seekToDefaultPosition()
            p.play()
        } else {
            play(PlayQueue.index)
        }
        showOverlay(S.backToLive, 2500)
        return true
    }

    /** ◀ / ▶ en direct. Plusieurs appuis rapprochés s'additionnent avant de déplacer l'image. */
    private fun liveStep(stepMs: Long): Boolean {
        val p = player ?: return false
        if (!Licensing.has(Feature.LIVE_PAUSE)) {
            showOverlay(S.premiumOnly(S.rewindLive), 3000)
            return true
        }
        val buffer = liveBuffer
        if (buffer == null || !buffer.canRewind) {
            // HLS : la chaîne garde elle-même un peu de passé, plus ou moins long.
            if (buffer != null || inTimeshift || !p.isCurrentMediaItemLive || !p.isCurrentMediaItemSeekable) {
                showOverlay(S.rewindUnavailable, 3000)
                return true
            }
            if (stepMs < 0 && p.currentPosition <= HLS_START_MS + 1_000) {
                showOverlay(S.rewindStart, 3000)
                return true
            }
            if (stepMs > 0 && liveDelay() - stepMs < LIVE_EDGE_MS) return backToLive()
            val target = maxOf(HLS_START_MS, p.currentPosition + stepMs)
            val delay = liveDelay() + p.currentPosition - target
            p.seekTo(target)
            p.play()
            showOverlay(S.timeshiftDelay(formatTime(maxOf(0, delay))), 3000)
            return true
        }
        val now = liveBaseMs + p.currentPosition
        if (!inTimeshift && pausedAt == 0L && rewindTarget == null) liveLeadMs = maxOf(0, buffer.latestMs - now)
        val oldest = buffer.oldestMs
        val wanted = (rewindTarget ?: now) + stepMs
        val target = maxOf(oldest, wanted)
        val delay = buffer.latestMs - liveLeadMs - target
        if (stepMs > 0 && delay < LIVE_EDGE_MS) return backToLive()
        rewindTarget = target
        inTimeshift = true
        val text = S.timeshiftDelay(formatTime(maxOf(0, delay)))
        showOverlay(if (wanted < oldest) S.rewindStart + "\n" + text else text, 4000)
        handler.removeCallbacks(applyRewind)
        handler.postDelayed(applyRewind, REWIND_WAIT_MS)
        return true
    }

    private fun replayFrom(target: Long?) {
        rewindTarget = null
        handler.removeCallbacks(reconnect)
        val buffer = liveBuffer ?: return
        val wanted = target ?: return
        val now = liveBaseMs + (player?.currentPosition ?: 0)
        openReplay(buffer.locate(wanted, if (wanted > now) now else Long.MIN_VALUE) ?: return)
    }

    private fun openReplay(start: Pair<Long, Long>) {
        val p = player ?: return
        val buffer = liveBuffer ?: return
        val position = start.second
        replayMs = start.first
        replayAt = position
        pausedAt = 0
        p.setMediaSource(ProgressiveMediaSource.Factory { buffer.replay(position) }.createMediaSource(MediaItem.fromUri(current?.url.orEmpty())))
        p.prepare()
        p.play()
    }

    /**
     * Pause du direct. Pour un flux MPEG-TS, la chaîne est enregistrée sur l'appareil pendant la pause
     * puis relue en différé. Pour un flux HLS, on s'appuie sur la mémoire tampon du lecteur.
     */
    private fun handleLivePause(playWhenReady: Boolean) {
        val p = player ?: return
        val url = current?.url ?: return
        if (!playWhenReady) {
            pausedAt = System.currentTimeMillis()
            if (!Licensing.has(Feature.LIVE_PAUSE)) {
                // Gratuit : l'image se fige, puis on revient au direct.
                showOverlay(S.paused + "\n" + S.premiumOnly(S.featureName(Feature.LIVE_PAUSE.id)), 600_000)
                return
            }
            liveBuffer?.let { buffer ->
                // La chaîne continue d'arriver dans le fichier : rien à couper ni à rouvrir.
                if (!inTimeshift) liveLeadMs = maxOf(0, buffer.latestMs - liveBaseMs - p.currentPosition)
                showOverlay(S.paused, 600_000)
                return
            }
            if (!inTimeshift && recorder == null && !url.contains(".m3u8", ignoreCase = true)) {
                val maxBytes = minOf(MAX_TIMESHIFT_BYTES, cacheDir.usableSpace - 300L * 1024 * 1024)
                if (maxBytes > 50L * 1024 * 1024) {
                    // On libère la connexion du lecteur (beaucoup d'abonnements n'en autorisent qu'une)
                    // puis on enregistre la suite du direct.
                    p.stop()
                    recorder = LiveRecorder(url, File(cacheDir, "timeshift.ts"), maxBytes)
                    handler.postDelayed(startRecorder, 1_500)
                }
            }
            showOverlay(S.paused, 600_000)
            return
        }
        if (pausedAt == 0L) return
        val pausedFor = System.currentTimeMillis() - pausedAt
        pausedAt = 0
        if (!Licensing.has(Feature.LIVE_PAUSE)) {
            play(PlayQueue.index)
            return
        }
        val rec = recorder
        when {
            liveBuffer != null -> {
                timeshiftDelayMs += pausedFor
                inTimeshift = true
                showOverlay(S.timeshiftDelay(formatTime(maxOf(0, liveDelay()))), 5000)
            }
            rec != null && !inTimeshift -> {
                handler.removeCallbacks(startRecorder)
                if (rec.bytesWritten.get() == 0L) {
                    // Rien d'enregistré encore (pause de deux secondes, connexion en cours ou refusée) : le fichier
                    // n'existe pas, le relire donnait une erreur. On revient au direct.
                    play(PlayQueue.index)
                    return
                }
                inTimeshift = true
                timeshiftDelayMs = pausedFor
                val source = ProgressiveMediaSource.Factory { GrowingFileDataSource(rec) }
                    .createMediaSource(MediaItem.fromUri(Uri.fromFile(rec.file)))
                p.setMediaSource(source)
                p.prepare()
                p.play()
                showOverlay(S.timeshiftDelay(formatTime(timeshiftDelayMs)), 5000)
            }
            inTimeshift -> {
                timeshiftDelayMs += pausedFor
                showOverlay(S.timeshiftDelay(formatTime(timeshiftDelayMs)), 5000)
            }
            else -> showOverlay(S.resumed, 2000)
        }
    }

    /** Explique pourquoi ça ne marche pas, et le laisse affiché (le programme TV ne l'efface pas). */
    private fun showProblem(problem: ChannelProblem, code: String) {
        cancelSlowCheck()
        problemShown = true
        errorShown = true
        // Sans les boutons de lecture : message lisible, et ▲ / ▼ changent toujours de chaîne.
        playerView.controllerAutoShow = false
        playerView.hideController()
        val info = problem.info(code)
        val name = PlayQueue.items.getOrNull(PlayQueue.index)?.name.orEmpty()
        showOverlay("$name\n\n⚠  ${info.problem}\n${info.action}\n${S.technicalCode(info.code)}\n\n${if (touch) S.touchRetry else S.playerRetryHint}", 600_000)
    }

    private fun cancelSlowCheck() {
        slowPending = false
        handler.removeCallbacks(slowCheck)
    }

    private fun clearProblem() {
        if (problemShown) overlay.visibility = View.GONE
        problemShown = false
        errorShown = false
        // En direct, les boutons ne s'ouvrent que sur OK : ils gênaient pour zapper.
        playerView.controllerAutoShow = !isLive
        if (isLive) playerView.hideController()
    }

    /** Pochette du podcast affichée en grand pendant la lecture audio (pas de piste vidéo). */
    private fun showArtwork(item: Content) {
        playerView.defaultArtwork = null
        if (!item.podcast) return
        val url = item.logo ?: return
        val request = ImageRequest.Builder(this)
            .data(url)
            .target { drawable -> if (current == item) playerView.defaultArtwork = drawable }
            .build()
        imageLoader.enqueue(request)
    }

    private fun speedLabel(speed: Float): String =
        if (speed % 1f == 0f) speed.toInt().toString() else speed.toString().trimEnd('0')

    private fun stopTimeshift(keep: Boolean = false) {
        handler.removeCallbacks(startRecorder)
        handler.removeCallbacks(applyRewind)
        handler.removeCallbacks(reconnect)
        rewindTarget = null
        if (keep) liveBuffer?.hangUp() else {
            liveBuffer?.release()
            liveBuffer = null
        }
        replayAt = -1
        liveLeadMs = 0
        recorder?.delete()
        recorder = null
        inTimeshift = false
        timeshiftDelayMs = 0
    }

    companion object {
        /** Traitées au relâchement (☰, Info, Retour). */
        private const val ADDRESS_MS = 60_000L
        private val KEYS_ON_RELEASE = setOf(KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_CAPTIONS)
        /** En dessous, on considère qu'on est au direct. */
        private const val LIVE_EDGE_MS = 3_000L

        /** Retour au direct : assez de réserve pour repartir sans attendre le réseau. */
        private const val LIVE_RETURN_MS = 5_000L

        /** Début d'une fenêtre HLS : elle avance sans cesse, s'y coller ferait décrocher. */
        private const val HLS_START_MS = 5_000L
        private const val REWIND_WAIT_MS = 450L
        private const val PODCAST_STEP_MS = 30_000L
        private const val MAX_TIMESHIFT_BYTES = 2L * 1024 * 1024 * 1024
        private const val SAVE_INTERVAL_MS = 15_000L
        private const val MIN_RESUME_MS = 30_000L
    }
}

/** Glissement franc et horizontal : vers la gauche, chaîne suivante ; vers la droite, chaîne précédente ; 0 sinon. */
internal fun swipeStep(dx: Float, dy: Float, minimum: Float): Int = when {
    kotlin.math.abs(dx) < minimum || kotlin.math.abs(dx) < 1.5f * kotlin.math.abs(dy) -> 0
    dx < 0 -> 1
    else -> -1
}
