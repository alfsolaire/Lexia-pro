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
import androidx.lifecycle.lifecycleScope
import com.lexia.player.billing.Feature
import com.lexia.player.billing.Licensing
import com.lexia.player.data.Content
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
import com.lexia.player.ui.LoginScreen
import com.lexia.player.ui.Charlie
import com.lexia.player.ui.CharlieLayer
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
    data class Browse(val type: ContentType) : Screen { override val key get() = "browse-$type" }
    data class Series(val series: Content) : Screen { override val key get() = "series-${series.id}" }
    data object Guide : Screen { override val key = "guide" }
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

    override fun onStart() {
        super.onStart()
        planBanner.start()
    }

    override fun onStop() {
        super.onStop()
        planBanner.stop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = Prefs(this)
        Licensing.init(this)
        Parental.init(this)
        Charlie.init(this)
        Planner.init(this)
        setContent {
            LexiaTheme {
                App(prefs) { items, index ->
                    PreviewPlayer.stop()
                    PlayQueue.set(items, index)
                    PlayQueue.sensitive = Parental.unlocked
                    startActivity(Intent(this, PlayerActivity::class.java))
                }
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean = planBanner.onKey(event) || Charlie.onKey(event) || super.dispatchKeyEvent(event)
}

@Composable
private fun App(prefs: Prefs, onPlay: (List<Content>, Int) -> Unit) {
    val stack = remember {
        val start = when {
            Session.restore(prefs) -> Screen.Home
            prefs.accounts().isNotEmpty() -> Screen.Accounts
            else -> Screen.Login(blank = false)
        }
        mutableStateListOf(start)
    }
    val stateHolder = rememberSaveableStateHolder()
    val current = stack.last()

    BackHandler(enabled = stack.size > 1) { stack.removeAt(stack.lastIndex) }

    fun reset(screen: Screen) {
        stack.clear()
        stack.add(screen)
    }

    // Contenus de nouveau masqués : aucun écran déjà ouvert ne doit les montrer.
    LaunchedEffect(Parental.unlocked) {
        if (!Parental.unlocked && stack.any { it is Screen.Browse || it is Screen.Series || it is Screen.Guide }) reset(Screen.Home)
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
                    onEditSource = { stack.add(Screen.Login(blank = false)) },
                    onGuide = { if (Licensing.ask(Feature.GUIDE)) stack.add(Screen.Guide) },
                    onSettings = { stack.add(Screen.Settings) },
                    onParental = { stack.add(Screen.ParentalCode) },
                    onPodcasts = { if (Licensing.ask(Feature.PODCASTS)) stack.add(Screen.Podcasts) },
                )
                is Screen.Browse -> BrowseScreen(
                    current.type, prefs, onPlay,
                    onOpenSeries = { stack.add(Screen.Series(it)) },
                    onEditSource = { stack.add(Screen.Login(blank = false)) },
                )
                is Screen.Series -> SeriesScreen(current.series, prefs, onPlay) { stack.add(Screen.Login(blank = false)) }
                Screen.Guide -> GuideScreen(onPlay) { stack.add(Screen.Login(blank = false)) }
                Screen.ParentalCode -> ParentalScreen(prefs) { stack.removeAt(stack.lastIndex) }
                Screen.Settings -> SettingsScreen(prefs) { stack.removeAt(stack.lastIndex) }
                Screen.Podcasts -> PodcastsScreen(prefs) { stack.add(Screen.PodcastDetail(it)) }
                is Screen.PodcastDetail -> PodcastDetailScreen(current.podcast, prefs, onPlay)
            }
        }
        // Charlie : dans les menus seulement, jamais là où une vidéo (même l'aperçu d'une chaîne) peut jouer.
        CharlieLayer(
            allowed = current == Screen.Home || current == Screen.Guide || current == Screen.Accounts || current is Screen.Series ||
                (current is Screen.Browse && current.type != ContentType.LIVE),
        )
    }
}
