package com.lexia.player.ui

import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.lexia.player.billing.Feature
import com.lexia.player.billing.Licensing
import com.lexia.player.data.Content
import com.lexia.player.data.ContentType
import com.lexia.player.data.MosaicPlan
import com.lexia.player.data.Parental
import com.lexia.player.data.Prefs
import com.lexia.player.data.SearchText
import com.lexia.player.data.Session
import com.lexia.player.data.favoriteKey
import com.lexia.player.i18n.S
import com.lexia.player.player.CellProblem
import com.lexia.player.player.MosaicCell
import com.lexia.player.player.MosaicRules
import com.lexia.player.player.PreviewPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 2 ou 4 chaînes à la fois (1.19.0), gratuit : d'abord le choix et l'avertissement sur les connexions, puis les images. */
@Composable
fun MosaicScreen(prefs: Prefs, onPlay: (List<Content>, Int) -> Unit, onEditSource: () -> Unit) {
    val provider = Session.provider ?: return
    var channels by remember { mutableStateOf<List<Content>?>(null) }
    var error by remember { mutableStateOf<ErrorInfo?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var allowed by remember { mutableStateOf<Int?>(null) }
    var plan by remember { mutableStateOf<MosaicPlan?>(null) }
    var watching by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(provider, reload, Parental.unlocked) {
        error = null
        try {
            val items = provider.items(ContentType.LIVE)
            if (plan == null) {
                plan = withContext(Dispatchers.Default) {
                    val known = items.mapTo(HashSet()) { favoriteKey(it) }
                    prefs.mosaic ?: MosaicPlan.first(suggestions(prefs), known::contains)
                }
            }
            channels = items
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = errorInfo(e)
        }
    }
    LaunchedEffect(provider) {
        allowed = try {
            provider.accountInfo().maxConnections?.toIntOrNull()?.takeIf { it > 0 }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null // Seulement un conseil : la mosaïque s'ouvre quand même.
        }
    }

    error?.let {
        ErrorMessage("${it.problem}\n${it.action}", { reload++ }, onEditSource, S.sourceProblem, it.code)
        return
    }
    val items = channels
    val current = plan
    if (items == null || current == null) {
        Loading(S.loadingTitle(S.liveTv))
        return
    }
    fun save(p: MosaicPlan) {
        plan = p
        prefs.mosaic = p
    }
    if (watching) {
        BackHandler { watching = false }
        MosaicGrid(items, prefs, current, allowed, ::save, onPlay)
    } else {
        MosaicChoice(current.count, allowed) {
            save(current.copy(count = it))
            watching = true
        }
    }
}

/** Favorites, puis récentes si l'option est ouverte. */
private fun suggestions(prefs: Prefs): List<String> {
    val live = "${ContentType.LIVE}:"
    val recents = if (Licensing.has(Feature.RECENTS)) prefs.recents(ContentType.LIVE) else emptyList()
    val favorites = prefs.favorites().filter { it.startsWith(live) }
    // Les favoris n'ont pas d'ordre : ceux regardés récemment d'abord.
    return recents.filter { it in favorites } + favorites + recents
}

@Composable
private fun MosaicChoice(count: Int, allowed: Int?, onChoose: (Int) -> Unit) {
    val focus = remember { FocusRequester() }
    Column(
        Modifier.fillMaxSize().background(Bg).padding(horizontal = 80.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(S.mosaic, color = TextMain, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Text(S.mosaicIntro, color = TextDim, fontSize = 17.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(26.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            MosaicPlan.COUNTS.forEach { n ->
                FocusCard({ onChoose(n) }, (if (n == count) Modifier.focusRequester(focus) else Modifier).width(250.dp), focusBorder = 4.dp) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Column(Modifier.height(92.dp), verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
                            repeat(n / 2) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    repeat(2) { Box(Modifier.size(76.dp, 43.dp).background(Accent, RoundedCornerShape(4.dp))) }
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text((if (allowed != null && allowed < n) "⚠  " else "") + S.mosaicImages(n), color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        Spacer(Modifier.height(26.dp))
        Text("⚠  " + S.mosaicConnections, color = Warning, fontSize = 16.sp, lineHeight = 22.sp, textAlign = TextAlign.Center)
        // Hauteur fixe : rien ne bouge quand la réponse du fournisseur arrive.
        Text(allowed?.let { S.mosaicMax(it) }.orEmpty(), color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp).height(24.dp))
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

private val Warning = Color(0xFFFFC46B)

@Composable
private fun MosaicGrid(
    items: List<Content>,
    prefs: Prefs,
    plan: MosaicPlan,
    allowed: Int?,
    onPlan: (MosaicPlan) -> Unit,
    onPlay: (List<Content>, Int) -> Unit,
) {
    val context = LocalContext.current
    val byKey = remember(items) { items.associateBy { favoriteKey(it) } }
    val cells = remember { List(MosaicPlan.CELLS) { MosaicCell(context.applicationContext) } }
    val focus = remember { List(MosaicPlan.CELLS) { FocusRequester() } }
    var selected by rememberSaveable { mutableIntStateOf(0) }
    var choosing by remember { mutableStateOf<Int?>(null) }
    val active = rememberActive { cells.forEach { it.stop() } }
    val shown = (0 until plan.count).map { i -> plan.keys[i]?.let { byKey[it] } }

    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    // Une case ne redémarre que si sa chaîne change : les autres continuent.
    shown.forEachIndexed { i, channel ->
        LaunchedEffect(channel?.url, active) {
            val cell = cells[i]
            val url = channel?.url
            if (!active || url == null) {
                cell.stop()
                return@LaunchedEffect
            }
            PreviewPlayer.stop()
            // À l'ouverture, la case qui a le son d'abord ; ensuite, une chaîne changée démarre tout de suite.
            val opening = cells.none { it.player != null }
            val rank = if (!opening || i == selected) 0 else if (i < selected) i + 1 else i
            cell.start(url, plan.count, MosaicRules.startDelay(rank), allowed != null && shown.count { it != null } > allowed) {
                cells.count { it !== cell && it.playing }
            }
        }
    }
    LaunchedEffect(selected) { cells.forEachIndexed { i, cell -> cell.hear(i == selected) } }

    Column(Modifier.fillMaxSize().background(Color.Black).padding(horizontal = 24.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
            for (row in 0 until plan.count / 2) {
                Row(
                    // Deux images : la largeur commande. Quatre : la hauteur.
                    if (plan.count == 2) Modifier.fillMaxWidth() else Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (i in row * 2..row * 2 + 1) {
                        val channel = shown[i]
                        val cell = cells[i]
                        MosaicPicture(
                            channel?.name, cell, i == selected,
                            (if (plan.count == 2) Modifier.weight(1f).aspectRatio(16f / 9f) else Modifier.aspectRatio(16f / 9f, matchHeightConstraintsFirst = true))
                                .focusRequester(focus[i]),
                            onFocus = { selected = i },
                            onChange = { choosing = i },
                        ) {
                            when {
                                channel == null -> choosing = i
                                cell.problem != null -> cell.retry()
                                else -> {
                                    // Toutes les connexions sont rendues avant le plein écran.
                                    cells.forEach { it.stop() }
                                    val playable = shown.filterNotNull()
                                    onPlay(playable, playable.indexOf(channel))
                                }
                            }
                        }
                    }
                }
            }
        }
        Text(S.mosaicHint, color = TextDim, fontSize = 13.sp, maxLines = 1, modifier = Modifier.padding(top = 6.dp))
    }
    LaunchedEffect(Unit) { runCatching { focus[selected.coerceAtMost(plan.count - 1)].requestFocus() } }
    choosing?.let { index ->
        ChannelPicker(items, prefs, canClear = shown[index] != null, onClose = { choosing = null }) {
            onPlan(plan.put(index, it?.let(::favoriteKey)))
            choosing = null
        }
    }
}

/** true tant que l'écran est devant ; [onLeave] libère les lecteurs dès qu'il ne l'est plus. */
@Composable
private fun rememberActive(onLeave: () -> Unit): Boolean {
    val owner = LocalLifecycleOwner.current
    var active by remember { mutableStateOf(true) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    active = false
                    onLeave()
                }
                Lifecycle.Event.ON_RESUME -> active = true
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            onLeave()
        }
    }
    return active
}

@Composable
private fun MosaicPicture(
    name: String?,
    cell: MosaicCell,
    heard: Boolean,
    modifier: Modifier,
    onFocus: () -> Unit,
    onChange: () -> Unit,
    onOpen: () -> Unit,
) {
    FocusCard(onOpen, modifier, onMenu = onChange, onFocus = onFocus, focusScale = 1f, shape = RoundedCornerShape(6.dp), focusBorder = 6.dp) {
        Box(Modifier.fillMaxSize().padding(6.dp).background(Color.Black), contentAlignment = Alignment.Center) {
            if (name == null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("+", color = Accent, fontSize = 44.sp)
                    Text(S.mosaicPick, color = TextDim, fontSize = 16.sp)
                }
                return@Box
            }
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        isFocusable = false
                        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                        setShutterBackgroundColor(android.graphics.Color.BLACK)
                        setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                    }
                },
                update = { it.player = cell.player },
                onRelease = { it.player = null },
                modifier = Modifier.fillMaxSize(),
            )
            val problem = cell.problem
            if (problem != null) CellMessage(problem) else if (cell.player == null) Text(S.loading, color = TextDim, fontSize = 14.sp)
            Text(
                (if (heard) "🔊  " else "") + name, color = if (heard) TextMain else TextDim, fontSize = 14.sp,
                fontWeight = if (heard) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).background(Color.Black.copy(alpha = 0.7f)).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun CellMessage(problem: CellProblem) {
    Column(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.8f)).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("⚠  ${problem.problem}", color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(problem.action, color = TextMain, fontSize = 14.sp, lineHeight = 18.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(S.mosaicRetry, color = Accent, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}

/** Choix de la chaîne d'une case : favorites d'abord, avec la même recherche que la liste des chaînes. */
@Composable
private fun ChannelPicker(items: List<Content>, prefs: Prefs, canClear: Boolean, onClose: () -> Unit, onPick: (Content?) -> Unit) {
    var query by remember { mutableStateOf("") }
    val favorites = remember { prefs.favorites() }
    val first = remember { FocusRequester() }
    val state = remember { LazyListState() }
    val folded by produceState<List<String>?>(null, items) { value = withContext(Dispatchers.Default) { items.map { SearchText.fold(it.name) } } }
    val found by produceState<List<Content>?>(null, items, query, folded) {
        value = withContext(Dispatchers.Default) {
            val words = SearchText.words(query)
            val names = folded
            if (words.isEmpty() || names == null) {
                items.sortedBy { if (favoriteKey(it) in favorites) 0 else 1 }
            } else {
                items.mapIndexedNotNull { i, item -> SearchText.rank(names[i], words).takeIf { it >= 0 }?.let { item to it } }.sortedBy { it.second }.map { it.first }
            }
        }
        state.scrollToItem(0)
    }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        val focusManager = LocalFocusManager.current
        Column(
            Modifier.width(620.dp).height(470.dp).background(Panel, RoundedCornerShape(16.dp)).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(S.mosaicChoose, color = TextMain, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            TvSearchField(query, { query = it }, S.search) { focusManager.moveFocus(FocusDirection.Down) }
            if (canClear) {
                FocusCard({ onPick(null) }, Modifier.fillMaxWidth(), focusScale = 1f) {
                    Text("✕  " + S.mosaicClear, color = TextMain, fontSize = 16.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp))
                }
            }
            val list = found.orEmpty()
            if (found != null && list.isEmpty()) Text(S.noContent, color = TextDim, fontSize = 16.sp, modifier = Modifier.padding(14.dp))
            LazyColumn(state = state, verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                itemsIndexed(list) { i, channel ->
                    FocusCard({ onPick(channel) }, (if (i == 0) Modifier.focusRequester(first) else Modifier).fillMaxWidth(), focusScale = 1f) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            AsyncImage(channel.logo, null, contentScale = ContentScale.Fit, modifier = Modifier.size(width = 44.dp, height = 28.dp))
                            Spacer(Modifier.width(12.dp))
                            Text(channel.name, color = TextMain, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (favoriteKey(channel) in favorites) Text("★", color = Accent, fontSize = 18.sp)
                        }
                    }
                }
            }
        }
        LaunchedEffect(found != null) { if (found != null) runCatching { first.requestFocus() } }
    }
}
