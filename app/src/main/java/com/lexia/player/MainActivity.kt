package com.lexia.player

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import com.lexia.player.ui.FitSmallScreen
import androidx.lifecycle.lifecycleScope
import com.lexia.player.billing.Feature
import com.lexia.player.billing.Licensing
import com.lexia.player.data.Content
import com.lexia.player.data.GuideCache
import com.lexia.player.data.MaisonLink
import com.lexia.player.data.MaisonRequest
import com.lexia.player.data.Planner
import com.lexia.player.data.Podcast
import com.lexia.player.data.ContentType
import com.lexia.player.data.Parental
import com.lexia.player.data.Prefs
import com.lexia.player.data.Session
import com.lexia.player.player.PlanBanner
import com.lexia.player.player.PlayQueue
import com.lexia.player.player.PreviewPlayer
import com.lexia.player.player.PlayerActivity
import com.lexia.player.ui.AccountsScreen
import com.lexia.player.ui.Bg
import com.lexia.player.ui.BrowseScreen
import com.lexia.player.ui.GuideScreen
import com.lexia.player.ui.HomeScreen
import com.lexia.player.ui.LexiaTheme
import com.lexia.player.ui.Loading
import com.lexia.player.ui.LoginScreen
import com.lexia.player.i18n.S
import kotlinx.coroutines.CancellationException
import com.lexia.player.ui.Charlie
import com.lexia.player.ui.CharlieLayer
import com.lexia.player.ui.MosaicScreen
import com.lexia.player.ui.ParentalScreen
import com.lexia.player.ui.PodcastDetailScreen
import com.lexia.player.ui.PodcastsScreen
import com.lexia.player.ui.PaywallScreen
import com.lexia.player.ui.SeriesScreen
import com.lexia.player.ui.SettingsScreen

private sealed interface Screen {
    val key: String

    data class Login(val blank: Boolean) : Screen { override val key get() = "login-$blank" }
    data object Accounts : Screen { override val key = "accounts" }
    data object Home : Screen { override val key = "home" }
    /** Chaîne choisie dans l'appli Maison : cherchée puis lancée. */
    data class Opening(val channel: String) : Screen { override val key get() = "opening-$channel" }
    data class Browse(val type: ContentType, val first: String = "") : Screen { override val key get() = "browse-$type" }
    data class Series(val series: Content) : Screen { override val key get() = "series-${series.id}" }
    data class Guide(val plans: Boolean = false) : Screen { override val key = "guide" }
    data object Mosaic : Screen { override val key = "mosaic" }
    data object ParentalCode : Screen { override val key = "parental" }
    data object Settings : Screen { override val key = "settings" }
    data object Podcasts : Screen { override val key = "podcasts" }
    data class PodcastDetail(val podcast: Podcast) : Screen { override val key get() = "podcast-${podcast.feedUrl}" }
}

class MainActivity : ComponentActivity() {
    private val planBanner by lazy {
        PlanBanner(this, lifecycleScope, currentKey = { null }) {
            PreviewPlayer.stop()
            PlayQueue.sensitive = Parental.unlocked
            startActivity(Intent(this, PlayerActivity::class.java))
        }
    }

    /** Chaîne lancée depuis Maison : à la fin de la lecture, on y retourne au lieu de montrer nos menus. */
    private var backToMaison = false

    override fun onStart() {
        super.onStart()
        planBanner.start()
    }

    override fun onRestart() {
        super.onRestart()
        if (backToMaison) finish()
    }

    override fun onStop() {
        super.onStop()
        planBanner.stop()
        MaisonLink.refresh(this, force = true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = Prefs(this)
        Licensing.init(this)
        // Option « comptes » perdue ou retrouvée depuis la dernière fois : la source est à refaire.
        Licensing.has(Feature.ACCOUNTS).let { ok ->
            if (ok != prefs.mergeAllowed) {
                prefs.mergeAllowed = ok
                Session.provider = null
            }
        }
        Parental.init(this)
        Charlie.init(this)
        Planner.init(this)
        GuideCache.init(this)
        // Écran recréé par le système : la demande de Maison a déjà été suivie.
        val request = if (savedInstanceState == null) MaisonRequest.of(intent) else null
        setContent {
            LexiaTheme { FitSmallScreen {
                App(prefs, request, onChannel = { backToMaison = true }) { items, index ->
                    PreviewPlayer.stop()
                    PlayQueue.set(items, index)
                    PlayQueue.sensitive = Parental.unlocked
                    startActivity(Intent(this, PlayerActivity::class.java))
                }
            } }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean = planBanner.onKey(event) || Charlie.onKey(event) || super.dispatchKeyEvent(event)
}

@Composable
private fun App(prefs: Prefs, request: MaisonRequest?, onChannel: () -> Unit, onPlay: (List<Content>, Int) -> Unit) {
    val stack = remember {
        val start = when {
            Session.restore(prefs) -> when (request?.what) {
                "channel" -> Screen.Opening(request.value)
                "live" -> Screen.Browse(ContentType.LIVE)
                "country" -> Screen.Browse(ContentType.LIVE, "country:" + request.value)
                "guide", "plans" -> if (Licensing.ask(Feature.GUIDE)) Screen.Guide(request.what == "plans") else Screen.Home
                else -> Screen.Home
            }
            prefs.accounts().isNotEmpty() -> Screen.Accounts
            else -> Screen.Login(blank = false)
        }
        mutableStateListOf(start)
    }
    val stateHolder = rememberSaveableStateHolder()
    val current = stack.last()

    BackHandler(enabled = stack.size > 1) { stack.removeAt(stack.lastIndex) }

    /** « Tous mes comptes » : on choisit d'abord lequel corriger. */
    fun editSource() { stack.add(if (prefs.combined) Screen.Accounts else Screen.Login(blank = false)) }

    fun reset(screen: Screen) {
        stack.clear()
        stack.add(screen)
    }

    // Contenus de nouveau masqués : aucun écran déjà ouvert ne doit les montrer.
    // Au démarrage rien n'a été montré : un écran demandé par Maison reste ouvert.
    val wasShown = remember { booleanArrayOf(false) }
    LaunchedEffect(Parental.hiding) {
        val relocked = wasShown[0] && Parental.hiding
        wasShown[0] = !Parental.hiding
        if (relocked && stack.any { it is Screen.Browse || it is Screen.Series || it is Screen.Guide || it is Screen.Mosaic }) reset(Screen.Home)
    }
    LaunchedEffect(Licensing.premium) { Licensing.announceTrialEnd() }
    // L'écran de l'offre se ferme toujours : l'appli reste utilisable gratuitement.
    Licensing.offer?.takeIf { !Licensing.unlocked }?.let {
        BackHandler { Licensing.closeOffer() }
        PaywallScreen(it)
        return
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        stateHolder.SaveableStateProvider(current.key) {
            when (current) {
                is Screen.Login -> LoginScreen(prefs, current.blank, onLoggedIn = { reset(Screen.Home) })
                Screen.Accounts -> AccountsScreen(
                    prefs,
                    onSwitched = { reset(Screen.Home) },
                    onAdd = {
                        if (prefs.accounts().isEmpty() || Licensing.ask(Feature.ACCOUNTS)) stack.add(Screen.Login(blank = true))
                    },
                    onCurrentRemoved = {
                        reset(if (prefs.accounts().isEmpty()) Screen.Login(blank = true) else Screen.Accounts)
                    },
                )
                Screen.Home -> HomeScreen(
                    prefs,
                    onOpen = { stack.add(Screen.Browse(it)) },
                    onAccounts = { stack.add(Screen.Accounts) },
                    onEditSource = { editSource() },
                    onGuide = { if (Licensing.ask(Feature.GUIDE)) stack.add(Screen.Guide()) },
                    onMosaic = { stack.add(Screen.Mosaic) },
                    onSettings = { stack.add(Screen.Settings) },
                    onParental = { stack.add(Screen.ParentalCode) },
                    onPodcasts = { if (Licensing.ask(Feature.PODCASTS)) stack.add(Screen.Podcasts) },
                )
                is Screen.Opening -> {
                    Loading(S.loadingTitle(S.liveTv))
                    LaunchedEffect(current) {
                        val found = try { MaisonLink.find(prefs, current.channel) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                        // Source en panne ou chaîne disparue : la liste s'ouvre et dit pourquoi.
                        if (found == null) reset(Screen.Browse(ContentType.LIVE)) else { onChannel(); onPlay(found.first, found.second) }
                    }
                }
                is Screen.Browse -> BrowseScreen(
                    current.type, prefs, onPlay, first = current.first,
                    onOpenSeries = { stack.add(Screen.Series(it)) },
                    onEditSource = { editSource() },
                )
                is Screen.Series -> SeriesScreen(current.series, prefs, onPlay) { editSource() }
                is Screen.Guide -> GuideScreen(onPlay, current.plans) { editSource() }
                Screen.Mosaic -> MosaicScreen(prefs, onPlay) { editSource() }
                Screen.ParentalCode -> ParentalScreen(prefs) { stack.removeAt(stack.lastIndex) }
                Screen.Settings -> SettingsScreen(prefs) { stack.removeAt(stack.lastIndex) }
                Screen.Podcasts -> PodcastsScreen(prefs) { stack.add(Screen.PodcastDetail(it)) }
                is Screen.PodcastDetail -> PodcastDetailScreen(current.podcast, prefs, onPlay)
            }
        }
        // Charlie : dans les menus seulement, jamais là où une vidéo (même l'aperçu d'une chaîne) peut jouer.
        CharlieLayer(
            allowed = current == Screen.Home || current is Screen.Guide || current == Screen.Accounts || current is Screen.Series ||
                (current is Screen.Browse && current.type != ContentType.LIVE),
        )
    }
}
