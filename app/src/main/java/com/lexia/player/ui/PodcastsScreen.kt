package com.lexia.player.ui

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.lexia.player.data.Podcast
import com.lexia.player.data.PodcastDirectory
import com.lexia.player.data.PodcastFeeds
import com.lexia.player.data.Prefs
import com.lexia.player.i18n.S
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val SUBS = "subs"
private const val TRENDING = "trending"
private const val SEARCH = "search"
private const val ADD = "add"

/** Sélecteur de podcasts : abonnements, tendances, catégories, recherche, ajout d'un flux RSS. */
@Composable
fun PodcastsScreen(prefs: Prefs, onOpen: (Podcast) -> Unit) {
    var section by rememberSaveable { mutableStateOf(TRENDING) }
    var query by rememberSaveable { mutableStateOf("") }
    var submittedQuery by rememberSaveable { mutableStateOf("") }
    var rssUrl by rememberSaveable { mutableStateOf("") }
    var podcasts by remember { mutableStateOf<List<Podcast>?>(null) }
    var error by remember { mutableStateOf<ErrorInfo?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var adding by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val resumeTick = rememberResumeTick()
    val firstFocus = remember { FocusRequester() }
    val gridFocus = remember { FocusRequester() }
    // Après « Réessayer », le bouton disparaît pendant le rechargement : on remet ensuite
    // le focus sur la liste des podcasts au lieu de le laisser retomber sur « Mes abonnements ».
    var focusListAfterLoad by remember { mutableStateOf(false) }

    val sections = remember {
        listOf(SUBS to S.myPodcasts, TRENDING to S.podcastTrending, SEARCH to "🔍 " + S.podcastSearch, ADD to S.addRssFeed) +
            PodcastDirectory.categoryIds.mapIndexed { i, id -> "cat:$id" to S.podcastCategories[i] }
    }

    LaunchedEffect(section, submittedQuery, reloadKey, resumeTick) {
        error = null
        if (section == ADD) {
            podcasts = emptyList()
            return@LaunchedEffect
        }
        podcasts = null
        try {
            podcasts = when {
                section == SUBS -> prefs.podcastSubscriptions()
                section == TRENDING -> PodcastDirectory.trending()
                section == SEARCH -> if (submittedQuery.isBlank()) emptyList() else PodcastDirectory.search(submittedQuery)
                section.startsWith("cat:") -> {
                    val id = section.removePrefix("cat:").toInt()
                    PodcastDirectory.category(id, S.podcastCategories[PodcastDirectory.categoryIds.indexOf(id)])
                }
                else -> emptyList()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = errorInfo(e)
        }
    }

    Row(Modifier.fillMaxSize().background(Bg)) {
        Column(Modifier.width(270.dp).fillMaxHeight().background(Panel).padding(16.dp)) {
            Text(S.podcasts, color = TextMain, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(4.dp)) {
                itemsIndexed(sections) { index, (id, label) ->
                    FocusCard(
                        onClick = { section = id },
                        selected = id == section,
                        focusScale = 1.02f,
                        modifier = Modifier.fillMaxWidth()
                            .then(if (index == 1) Modifier.focusRequester(firstFocus) else Modifier),
                    ) {
                        Text(
                            label, color = TextMain, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 24.dp, vertical = 20.dp)) {
            if (section == SEARCH) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(S.podcastSearch) },
                    singleLine = true,
                    colors = tvFieldColors(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submittedQuery = query }),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                TvButton(S.podcastSearch, { submittedQuery = query })
                Spacer(Modifier.height(12.dp))
            }
            if (section == ADD) {
                OutlinedTextField(
                    value = rssUrl,
                    onValueChange = { rssUrl = it },
                    label = { Text(S.rssUrl) },
                    singleLine = true,
                    colors = tvFieldColors(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                TvButton(if (adding) S.loading else S.addButton, {
                    val url = rssUrl.trim()
                    if (url.isNotEmpty() && !adding) {
                        adding = true
                        error = null
                        scope.launch {
                            try {
                                // On vérifie que c'est bien un flux de podcast avant de l'ouvrir.
                                val feed = PodcastFeeds.load(if (url.contains("://")) url else "https://$url")
                                onOpen(feed.podcast)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                error = errorInfo(e)
                            } finally {
                                adding = false
                            }
                        }
                    }
                })
                error?.let {
                    Spacer(Modifier.height(10.dp))
                    Text("${it.problem}\n${it.action}", color = Danger, fontSize = 15.sp)
                    Text(S.technicalCode(it.code), color = TextDim, fontSize = 12.sp)
                }
                return@Column
            }
            val list = podcasts
            val err = error
            when {
                err != null -> ErrorMessage("${err.problem}\n${err.action}", {
                    focusListAfterLoad = true
                    reloadKey++
                }, null, S.errorTitle, err.code)
                list == null -> Loading(S.loadingPodcasts)
                list.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        when (section) {
                            SUBS -> S.noSubscriptions
                            SEARCH -> if (submittedQuery.isBlank()) "" else S.noPodcastResults
                            else -> S.noPodcastResults
                        },
                        color = TextDim, fontSize = 18.sp,
                    )
                }
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(150.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    contentPadding = PaddingValues(10.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    itemsIndexed(list) { index, podcast ->
                        FocusCard(
                            onClick = { onOpen(podcast) },
                            modifier = if (index == 0) Modifier.focusRequester(gridFocus) else Modifier,
                        ) {
                            Column {
                                AsyncImage(
                                    model = podcast.artwork,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxWidth().aspectRatio(1f).background(Panel),
                                )
                                Text(
                                    podcast.title, color = TextMain, fontSize = 14.sp, maxLines = 2, minLines = 2,
                                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp),
                                )
                                Text(
                                    podcast.author.orEmpty(), color = TextDim, fontSize = 12.sp, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }
    LaunchedEffect(podcasts, error) {
        if (!focusListAfterLoad || podcasts == null) return@LaunchedEffect
        focusListAfterLoad = false
        if (error == null && podcasts?.isNotEmpty() == true) {
            delay(50) // laisse la grille se composer
            runCatching { gridFocus.requestFocus() }
        } else {
            runCatching { firstFocus.requestFocus() }
        }
    }
}
