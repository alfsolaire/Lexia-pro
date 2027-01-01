package com.lexia.player.ui

import com.lexia.player.i18n.S
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import android.view.ViewGroup
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.lexia.player.player.ChannelProblem
import com.lexia.player.player.PreviewPlayer
import com.lexia.player.billing.Feature
import com.lexia.player.billing.Licensing
import com.lexia.player.data.Category
import com.lexia.player.data.Content
import com.lexia.player.data.ContentType
import com.lexia.player.data.EpgEntry
import com.lexia.player.data.MovieInfo
import com.lexia.player.data.Parental
import com.lexia.player.data.Prefs
import com.lexia.player.data.SearchText
import com.lexia.player.data.Session
import com.lexia.player.data.programmes
import com.lexia.player.data.accountNames
import com.lexia.player.data.categoryIds
import com.lexia.player.data.choices
import com.lexia.player.data.favoriteKey
import com.lexia.player.data.isIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import com.lexia.player.data.Countries
import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay
import java.text.Collator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val ALL = "__all"
private const val FAV = "__fav"
private const val RECENT = "__recent"
/** Pays trouvé par la recherche : « country:PL ». */
private const val COUNTRY = "country:"

@Composable
fun BrowseScreen(
    type: ContentType,
    prefs: Prefs,
    onPlay: (List<Content>, Int) -> Unit,
    onOpenSeries: (Content) -> Unit,
    onEditSource: () -> Unit,
    /** Catégorie ouverte au départ (demandée par Maison). */
    first: String = "",
) {
    val provider = Session.provider ?: return
    var categories by remember { mutableStateOf<List<Category>?>(null) }
    var items by remember { mutableStateOf<List<Content>>(emptyList()) }
    var silent by remember { mutableStateOf<List<String>>(emptyList()) }
    var error by remember { mutableStateOf<ErrorInfo?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var selected by rememberSaveable { mutableStateOf(first.ifEmpty { ALL }) }
    var query by rememberSaveable { mutableStateOf("") }
    var favorites by remember { mutableStateOf(prefs.favorites()) }
    var pinned by remember(type) { mutableStateOf(prefs.pinnedCategories(type)) }
    var organizing by remember { mutableStateOf(false) }
    var sortAlpha by remember { mutableStateOf(prefs.sortCategoriesAlpha) }
    val resumeTick = rememberResumeTick()
    val recents = remember(resumeTick, type) { prefs.recents(type) }
    val canResume = Licensing.has(Feature.RESUME)
    val progress = remember(resumeTick, canResume) { if (canResume) prefs.resumeProgress() else emptyMap() }
    val showEpg = type == ContentType.LIVE && categories != null
    var focusedChannel by remember { mutableStateOf<Content?>(null) }
    var epg by remember { mutableStateOf<List<EpgEntry>?>(null) }
    var epgFailed by remember { mutableStateOf(false) }

    LaunchedEffect(focusedChannel) {
        epg = null
        val channel = focusedChannel ?: return@LaunchedEffect
        if (!showEpg) return@LaunchedEffect
        delay(350) // évite de solliciter le serveur pendant un défilement rapide
        epgFailed = false
        epg = try {
            provider.programmes(channel)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Seul le guide échoue : la liste reste utilisable, avec un avertissement discret.
            epgFailed = true
            emptyList()
        }
    }

    var focusedMovie by remember { mutableStateOf<Content?>(null) }
    var movieInfo by remember { mutableStateOf<MovieInfo?>(null) }
    LaunchedEffect(focusedMovie) {
        movieInfo = null
        val movie = focusedMovie?.takeIf { it.type == ContentType.MOVIE } ?: return@LaunchedEffect
        delay(500)
        movieInfo = try {
            provider.movieInfo(movie)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null // Fiche facultative : le film reste lisible.
        }
    }

    LaunchedEffect(provider, type, reloadKey, Parental.hiding) {
        error = null
        categories = null
        try {
            val cats = provider.categories(type)
            items = provider.items(type)
            silent = provider.missing(type)
            // « Tous mes comptes » vient peut-être de reprendre les favoris de chacun.
            favorites = prefs.favorites()
            categories = cats
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = errorInfo(e)
        }
    }

    val title = when (type) {
        ContentType.LIVE -> S.liveTv
        ContentType.MOVIE -> S.movies
        ContentType.SERIES -> S.series
    }

    val cats = categories
    when {
        error != null -> error?.let { ErrorMessage("${it.problem}\n${it.action}", { reloadKey++ }, onEditSource, S.sourceProblem, it.code) }
        cats == null -> Loading(S.loadingTitle(title))
        else -> {
            val counts = remember(items) { HashMap<String, Int>().also { n -> items.forEach { i -> i.categoryIds.forEach { c -> n[c] = (n[c] ?: 0) + 1 } } } }
            val byKey = remember(items) { items.associateBy { favoriteKey(it) } }
            val recentLabel = if (type == ContentType.LIVE) S.recentChannels else S.recentlyWatched
            // Noms préparés une seule fois, à part (listes de plusieurs milliers de chaînes).
            val foldedNames = remember(items) { lazy { items.map { SearchText.fold(it.name) } } }
            LaunchedEffect(foldedNames) { withContext(Dispatchers.Default) { foldedNames.value } }
            // Pays de chaque chaîne (1.13.4), calculé à part : plusieurs milliers de noms à lire.
            val countries by produceState<List<String?>?>(null, items, cats) {
                value = if (type != ContentType.LIVE) null else withContext(Dispatchers.Default) {
                    val byCategory = cats.associate { it.id to Countries.inText(it.name) }
                    items.map { Countries.of(it, byCategory[it.categoryId]) }
                }
            }
            val countryCounts = remember(countries) { countries.orEmpty().filterNotNull().groupingBy { it }.eachCount() }
            fun countryCategory(code: String) = Category(COUNTRY + code, "🌍 " + Countries.label(code))
            val openCountry = selected.takeIf { it.startsWith(COUNTRY) }?.removePrefix(COUNTRY)
            val allCats = remember(cats, pinned, sortAlpha, openCountry, countryCounts) {
                val regular = cats.filter { it.id != ALL && it.id != FAV && it.id != RECENT }.distinctBy { it.id }
                val byId = regular.associateBy { it.id }
                val top = pinned.mapNotNull { id ->
                    val code = id.takeIf { it.startsWith(COUNTRY) }?.removePrefix(COUNTRY)
                    if (code == null) byId[id] else if (code in countryCounts) countryCategory(code) else null
                }
                val rest = regular.filter { it.id !in pinned }.let { list ->
                    if (sortAlpha) {
                        val collator = Collator.getInstance(Locale.getDefault())
                        list.sortedWith { a, b -> collator.compare(a.name, b.name) }
                    } else {
                        list
                    }
                }
                listOf(Category(ALL, S.all), Category(FAV, S.favorites), Category(RECENT, recentLabel)) +
                    listOfNotNull(openCountry?.takeIf { COUNTRY + it !in pinned }?.let { countryCategory(it) }) + top + rest
            }
            val words = remember(query) { SearchText.words(query) }
            val foundCountries = remember(query, countryCounts) {
                if (countryCounts.isEmpty()) emptyList()
                else Countries.search(query).filter { it in countryCounts }.sortedBy { Countries.label(it) }
            }
            // Pendant une recherche : le pays (« pl » = Pologne), puis les catégories dont le nom correspond, « Tout » restant en tête pour l'effacer.
            val shownCats = remember(allCats, words, foundCountries) {
                if (words.isEmpty()) allCats
                else allCats.filter { it.id == ALL } + foundCountries.map { countryCategory(it) } + allCats
                    .filter { !it.id.startsWith(COUNTRY) && it.id != ALL && it.id != FAV && it.id != RECENT }
                    .map { it to SearchText.rank(SearchText.fold(it.name), words) }
                    .filter { it.second >= 0 }.sortedBy { it.second }.map { it.first }
            }
            val visible = remember(items, selected, words, shownCats, foundCountries, countries, favorites, recents) {
                when {
                    // « pl » : d'abord « PL: … » et les listes « PL | … », puis « CANAL PLAY » ; « ogolne » montre les chaînes de « OGÓLNE »
                    words.isNotEmpty() -> {
                        val catRank = shownCats.filter { it.id != ALL && !it.id.startsWith(COUNTRY) }.associate { it.id to SearchText.rank(SearchText.fold(it.name), words) }
                        items.mapIndexedNotNull { i, item ->
                            val name = SearchText.rank(foldedNames.value[i], words)
                            val cat = item.categoryIds.mapNotNull { catRank[it] }.filter { it >= 0 }.minOrNull() ?: -1
                            val country = if (foundCountries.isNotEmpty() && countries?.getOrNull(i) in foundCountries) 0 else -1
                            val place = listOf(name, cat, country).filter { it >= 0 }.minOrNull() ?: -1
                            if (place < 0) null else item to place * 2 + (if (name == place) 0 else 1)
                        }.sortedBy { it.second }.map { it.first }
                    }
                    selected == ALL -> items
                    openCountry != null -> items.filterIndexed { i, _ -> countries?.getOrNull(i) == openCountry }
                    selected == FAV -> items.filter { favoriteKey(it) in favorites }
                    selected == RECENT -> recents.mapNotNull { byKey[it] }
                    else -> items.filter { it.isIn(selected) }
                }
            }
            val toggleFavorite: (Content) -> Unit = {
                val key = favoriteKey(it)
                if (key in favorites || Licensing.askFavorite(favorites.size)) favorites = prefs.toggleFavorite(key)
            }
            val open: (Int) -> Unit = { index ->
                val item = visible[index]
                when {
                    item.url == null -> {
                        prefs.addRecent(type, favoriteKey(item))
                        onOpenSeries(item)
                    }
                    item.type == ContentType.MOVIE -> onPlay(listOf(item), 0)
                    else -> onPlay(visible, index)
                }
            }

            if (organizing) {
                val choices = remember(cats, countryCounts) {
                    countryCounts.keys.sortedBy { Countries.label(it) }.map { countryCategory(it) } +
                        cats.filter { it.id != ALL && it.id != FAV && it.id != RECENT }.distinctBy { it.id }
                }
                OrganizeScreen(choices, pinned, { pinned = it; prefs.setPinned(type, it) }) { organizing = false }
                return
            }

            Row(Modifier.fillMaxSize().background(Bg)) {
                CategoryPanel(
                    title = title,
                    categories = shownCats,
                    selected = selected,
                    query = query,
                    onQuery = { query = it },
                    countOf = { id ->
                        when (id) {
                            ALL -> items.size
                            FAV -> items.count { favoriteKey(it) in favorites }
                            RECENT -> recents.count { it in byKey }
                            else -> if (id.startsWith(COUNTRY)) countryCounts[id.removePrefix(COUNTRY)] ?: 0 else counts[id] ?: 0
                        }
                    },
                    onSelect = {
                        if (it != RECENT || Licensing.ask(Feature.RECENTS)) {
                            selected = it
                            query = ""
                        }
                    },
                    pinned = pinned,
                    onTogglePin = {
                        if (it != ALL && it != FAV && it != RECENT && (it in pinned || Licensing.ask(Feature.PINS))) {
                            pinned = prefs.togglePinned(type, it)
                        }
                    },
                    onOrganize = { if (pinned.isNotEmpty() || Licensing.ask(Feature.PINS)) organizing = true },
                    sortAlpha = sortAlpha,
                    onToggleSort = {
                        sortAlpha = !sortAlpha
                        prefs.sortCategoriesAlpha = sortAlpha
                    },
                )
                Column(Modifier.weight(1f).fillMaxHeight().padding(start = 24.dp, end = 24.dp, top = 20.dp)) {
                    Text(
                        if (rememberTouch()) S.touchHint(type == ContentType.LIVE || (type == ContentType.MOVIE && provider.hasMovieInfo)) else S.itemsHint(visible.size),
                        color = TextDim,
                        fontSize = 14.sp,
                    )
                    if (silent.isNotEmpty()) Text("⚠  " + S.accountSilent(silent.joinToString()), color = Danger, fontSize = 14.sp)
                    Spacer(Modifier.height(10.dp))
                    if (visible.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                when {
                                    words.isNotEmpty() -> S.noContent
                                    selected == FAV -> S.noFavorites
                                    selected == RECENT -> S.nothingRecent
                                    else -> S.noContent
                                },
                                color = TextDim, fontSize = 18.sp,
                            )
                        }
                    } else if (type == ContentType.LIVE) {
                        Row(Modifier.fillMaxSize()) {
                            Box(Modifier.weight(1f).fillMaxHeight()) {
                                ChannelList(visible, favorites, selected + query, open, toggleFavorite, focusedChannel) { focusedChannel = it }
                            }
                            Spacer(Modifier.width(16.dp))
                            EpgPanel(
                                focusedChannel, if (showEpg) epg else emptyList(), showEpg,
                                Modifier.width(300.dp).fillMaxHeight().padding(bottom = 20.dp),
                                epgFailed,
                            )
                        }
                    } else {
                        Box(Modifier.weight(1f)) {
                            PosterGrid(visible, favorites, selected + query, open, toggleFavorite, { focusedMovie = it }, focusedMovie.takeIf { type == ContentType.MOVIE && provider.hasMovieInfo }, type == ContentType.MOVIE && provider.hasMovieInfo) { item ->
                                item.choices.firstNotNullOfOrNull { v -> v.url?.let { progress[it] } }
                            }
                        }
                        val movie = focusedMovie
                        val info = movieInfo
                        // Hauteur fixe : la grille ne bouge pas quand la fiche arrive.
                        if (type == ContentType.MOVIE && provider.hasMovieInfo) {
                            MoviePanel(movie, info)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryPanel(
    title: String,
    categories: List<Category>,
    selected: String,
    query: String,
    onQuery: (String) -> Unit,
    countOf: (String) -> Int,
    onSelect: (String) -> Unit,
    pinned: List<String>,
    onTogglePin: (String) -> Unit,
    onOrganize: () -> Unit,
    sortAlpha: Boolean,
    onToggleSort: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val firstFocus = remember { FocusRequester() }
    // Liste ouverte depuis une recherche : la liste complète revient, la sélection reste sur elle.
    val state = remember { LazyListState() }
    val openedFocus = remember { FocusRequester() }
    var opened by remember { mutableStateOf<String?>(null) }
    var options by remember { mutableStateOf(false) }
    val optionsFocus = remember { FocusRequester() }
    if (options) {
        ListOptionsDialog(
            sortAlpha = sortAlpha,
            onToggleSort = onToggleSort,
            onOrganize = { options = false; onOrganize() },
            onClose = { options = false; runCatching { optionsFocus.requestFocus() } },
        )
    }
    LaunchedEffect(opened, categories) {
        val index = opened?.let { id -> categories.indexOfFirst { it.id == id } } ?: -1
        if (index >= 0 && query.isEmpty()) {
            state.scrollToItem((index - 2).coerceAtLeast(0))
            withFrameNanos { }
            runCatching { openedFocus.requestFocus() }
            opened = null
        }
    }
    Column(Modifier.width(270.dp).fillMaxHeight().background(Panel).padding(16.dp)) {
        // 1.19.4 : tri, organisation et aide dans un petit menu ⋯, pour laisser la place aux listes.
        // Il est à côté du titre et non de la recherche : « Suivant » du clavier doit filer à droite, vers les chaînes.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                title, color = TextMain, fontSize = 24.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            FocusCard(onClick = { options = true }, focusScale = 1.02f, modifier = Modifier.focusRequester(optionsFocus)) {
                Text("⋯", color = TextMain, fontSize = 20.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        TvSearchField(query, onQuery, S.search) {
            focusManager.moveFocus(FocusDirection.Right) || focusManager.moveFocus(FocusDirection.Down)
        }
        Spacer(Modifier.height(4.dp))
        LazyColumn(
            state = state,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(vertical = 6.dp, horizontal = 4.dp),
        ) {
            itemsIndexed(categories) { index, category ->
                FocusCard(
                    onClick = {
                        if (query.isNotEmpty()) opened = category.id
                        onSelect(category.id)
                    },
                    onMenu = { onTogglePin(category.id) },
                    selected = category.id == selected,
                    focusScale = 1.02f,
                    modifier = Modifier.fillMaxWidth()
                        .then(if (index == 0) Modifier.focusRequester(firstFocus) else Modifier)
                        .then(if (category.id == opened) Modifier.focusRequester(openedFocus) else Modifier),
                ) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (category.id in pinned) Text("★ ", color = Accent, fontSize = 16.sp)
                        Text(
                            category.name, color = TextMain, fontSize = 16.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                        )
                        Text("${countOf(category.id)}", color = TextDim, fontSize = 14.sp)
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }
}

/** Menu ⋯ des listes : tri, « Organiser mes listes » et rappel du geste favori. */
@Composable
private fun ListOptionsDialog(sortAlpha: Boolean, onToggleSort: () -> Unit, onOrganize: () -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.width(420.dp).background(Panel, RoundedCornerShape(16.dp)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(S.listOptions, color = TextMain, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            FocusCard(onClick = onToggleSort, focusScale = 1.02f, modifier = Modifier.fillMaxWidth().focusRequester(focus)) {
                Text(
                    if (sortAlpha) S.sortAlpha else S.sortServer,
                    color = TextMain, fontSize = 18.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
            FocusCard(onClick = onOrganize, focusScale = 1.02f, modifier = Modifier.fillMaxWidth()) {
                Text("★ " + S.organize, color = TextMain, fontSize = 18.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
            }
            Text(S.pinHint, color = TextDim, fontSize = 14.sp)
        }
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    }
}

@Composable
private fun ChannelList(
    channels: List<Content>,
    favorites: Set<String>,
    resetKey: String,
    onOpen: (Int) -> Unit,
    onFavorite: (Content) -> Unit,
    focused: Content?,
    onFocused: (Content) -> Unit,
) {
    val touch = rememberTouch()
    val state = remember(resetKey) { LazyListState() }
    LazyColumn(
        state = state,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(vertical = 6.dp, horizontal = 6.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        itemsIndexed(channels) { index, channel ->
            FocusCard(
                onClick = { onOpen(index) },
                onMenu = { onFavorite(channel) },
                onFocus = { onFocused(channel) },
                selected = touch && focused == channel,
                touchSelects = focused != channel,
                focusScale = 1.02f,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${index + 1}", color = TextDim, fontSize = 14.sp, modifier = Modifier.width(36.dp))
                    AsyncImage(
                        model = channel.logo,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(width = 48.dp, height = 32.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(channel.name, color = TextMain, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (channel.variants.isNotEmpty()) {
                            Text(channel.accountNames.joinToString(" · "), color = Accent, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (favoriteKey(channel) in favorites) Text("★", color = Accent, fontSize = 20.sp)
                }
            }
        }
    }
}

@Composable
private fun PosterGrid(
    posters: List<Content>,
    favorites: Set<String>,
    resetKey: String,
    onOpen: (Int) -> Unit,
    onFavorite: (Content) -> Unit,
    onFocused: (Content) -> Unit,
    focused: Content?,
    hasPanel: Boolean,
    progressOf: (Content) -> Float?,
) {
    val touch = rememberTouch()
    val state = remember(resetKey) { LazyGridState() }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        state = state,
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        contentPadding = PaddingValues(10.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        itemsIndexed(posters) { index, item ->
            FocusCard(
                onClick = { onOpen(index) }, onMenu = { onFavorite(item) }, onFocus = { onFocused(item) },
                selected = touch && focused == item, touchSelects = hasPanel && focused != item,
            ) {
                Column {
                    Box {
                        AsyncImage(
                            model = item.logo,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).background(Panel),
                        )
                        if (favoriteKey(item) in favorites) {
                            Text("★", color = Accent, fontSize = 22.sp, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp))
                        }
                        progressOf(item)?.let { WatchProgress(it, Modifier.align(Alignment.BottomStart)) }
                    }
                    Text(
                        item.name, color = TextMain, fontSize = 14.sp, maxLines = 2, minLines = 2,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(8.dp),
                    )
                }
            }
        }
    }
}

/** Fiche du film sélectionné : titre, année, durée, genre, note, résumé, acteurs. */
@Composable
private fun MoviePanel(movie: Content?, info: MovieInfo?) {
    Column(
        Modifier.fillMaxWidth().padding(bottom = 14.dp, top = 8.dp).height(104.dp)
            .background(Panel, RoundedCornerShape(10.dp)).padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        if (movie == null) return@Column
        val facts = listOfNotNull(info?.year, info?.duration, info?.genre, info?.rating).joinToString("  ·  ")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                movie.name, color = TextMain, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(14.dp))
            Text(facts, color = Accent, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            info?.plot.orEmpty(), color = TextDim, fontSize = 13.sp, lineHeight = 17.sp,
            maxLines = if (info?.cast == null) 3 else 2, overflow = TextOverflow.Ellipsis,
        )
        info?.cast?.let { Text(it, color = TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

@Composable
private fun EpgPanel(channel: Content?, epg: List<EpgEntry>?, hasGuide: Boolean, modifier: Modifier, epgFailed: Boolean = false) {
    Column(modifier.background(Panel, RoundedCornerShape(10.dp)).padding(14.dp)) {
        LivePreview(channel, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)))
        Spacer(Modifier.height(10.dp))
        if (channel == null) {
            Text(S.previewHint, color = TextDim, fontSize = 15.sp)
            return@Column
        }
        Text(channel.name, color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(10.dp))
        val now = System.currentTimeMillis()
        val current = epg?.firstOrNull { it.start <= now && it.end > now }
        val next = epg?.firstOrNull { it.start >= (current?.end ?: now) }
        when {
            !hasGuide -> Text(S.guideXtreamOnly, color = TextDim, fontSize = 14.sp)
            epg == null -> Text(S.loadingGuide, color = TextDim, fontSize = 14.sp)
            current == null && next == null ->
                Text(if (epgFailed) S.epgUnavailable else S.noGuide, color = TextDim, fontSize = 14.sp)
            else -> {
                current?.let {
                    Text("${S.now}  ·  ${timeRange(it)}", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text(it.title, color = TextMain, fontSize = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                    val fraction = ((now - it.start).toFloat() / (it.end - it.start).coerceAtLeast(1)).coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { fraction },
                        color = Accent,
                        trackColor = CardBg,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    it.description?.let { d ->
                        Spacer(Modifier.height(6.dp))
                        Text(d, color = TextDim, fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(12.dp))
                }
                next?.let {
                    Text("${S.next}  ·  ${timeRange(it)}", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text(it.title, color = TextMain, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Aperçu vidéo de la chaîne sélectionnée (démarre après une courte pause sur la chaîne). */
@Composable
fun LivePreview(channel: Content?, modifier: Modifier, waitMs: Long = 900, small: Boolean = false) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var active by remember { mutableStateOf(true) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    active = false
                    PreviewPlayer.stop()
                }
                Lifecycle.Event.ON_RESUME -> active = true
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            PreviewPlayer.stop()
        }
    }

    LaunchedEffect(channel?.url, active) {
        PreviewPlayer.stop()
        val urls = channel?.choices?.mapNotNull { it.url }.orEmpty()
        if (urls.isEmpty()) return@LaunchedEffect
        if (!active) return@LaunchedEffect
        delay(waitMs) // laisse défiler la liste sans ouvrir un flux par chaîne
        PreviewPlayer.play(context, urls)
        delay(ChannelProblem.SLOW_MS)
        PreviewPlayer.checkSlow()
    }

    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    isFocusable = false
                    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    player = PreviewPlayer.get(ctx)
                }
            },
            onRelease = { it.player = null },
            modifier = Modifier.fillMaxSize(),
        )
        if (channel == null) {
            Text(S.preview, color = TextDim, fontSize = 14.sp)
        }
        PreviewPlayer.problem?.let {
            val info = it.info("")
            Text(
                if (small) "⚠  ${info.problem}" else "⚠  ${info.problem}\n${info.action}",
                color = Color.White, fontSize = if (small) 11.sp else 13.sp, lineHeight = if (small) 14.sp else 17.sp,
                modifier = Modifier.background(Color.Black.copy(alpha = 0.75f)).padding(if (small) 6.dp else 12.dp),
            )
        }
    }
}

fun timeRange(entry: EpgEntry): String {
    val format = SimpleDateFormat("HH:mm", Locale.getDefault())
    return "${format.format(Date(entry.start))} – ${format.format(Date(entry.end))}"
}
