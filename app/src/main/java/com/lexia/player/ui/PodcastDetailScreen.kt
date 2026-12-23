package com.lexia.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.lexia.player.billing.Feature
import com.lexia.player.billing.Licensing
import com.lexia.player.data.Content
import com.lexia.player.data.ContentType
import com.lexia.player.data.Podcast
import com.lexia.player.data.PodcastEpisode
import com.lexia.player.data.PodcastFeed
import com.lexia.player.data.PodcastFeeds
import com.lexia.player.data.Prefs
import com.lexia.player.i18n.S
import kotlinx.coroutines.CancellationException
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Fiche d'un podcast : abonnement et liste des épisodes. */
@Composable
fun PodcastDetailScreen(podcast: Podcast, prefs: Prefs, onPlay: (List<Content>, Int) -> Unit) {
    var feed by remember { mutableStateOf<PodcastFeed?>(null) }
    var error by remember { mutableStateOf<ErrorInfo?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var subscribed by remember { mutableStateOf(prefs.isSubscribed(podcast.feedUrl)) }
    val resumeTick = rememberResumeTick()
    val canResume = Licensing.has(Feature.RESUME)
    val progress = remember(resumeTick, canResume) { if (canResume) prefs.resumeProgress() else emptyMap() }
    val listened = remember(resumeTick) { prefs.listenedEpisodes() }
    val firstFocus = remember { FocusRequester() }

    LaunchedEffect(podcast.feedUrl, reloadKey) {
        error = null
        try {
            feed = PodcastFeeds.load(podcast.feedUrl, force = reloadKey > 0)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = errorInfo(e)
        }
    }

    val f = feed
    val err = error
    when {
        err != null -> ErrorMessage("${err.problem}\n${err.action}", { reloadKey++ }, null, S.errorTitle, err.code)
        f == null -> Loading(S.loadingPodcasts)
        else -> Row(Modifier.fillMaxSize().background(Bg)) {
            // Les infos du flux priment ; l'annuaire peut avoir une meilleure pochette.
            val info = f.podcast.copy(
                title = f.podcast.title.ifBlank { podcast.title },
                artwork = podcast.artwork ?: f.podcast.artwork,
                author = f.podcast.author ?: podcast.author,
            )
            Column(Modifier.width(320.dp).fillMaxHeight().background(Panel).padding(20.dp)) {
                AsyncImage(
                    model = info.artwork,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(200.dp).clip(RoundedCornerShape(10.dp)).background(CardBg),
                )
                Spacer(Modifier.height(12.dp))
                Text(info.title, color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                info.author?.let { Text(it, color = TextDim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Spacer(Modifier.height(8.dp))
                Text(S.podcastEpisodes(f.episodes.size), color = Accent, fontSize = 14.sp)
                f.description?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = TextDim, fontSize = 12.sp, maxLines = 5, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(14.dp))
                TvButton(
                    if (subscribed) S.unsubscribe else S.subscribe,
                    { subscribed = prefs.toggleSubscription(info) },
                    selected = subscribed,
                )
            }
            val episodes = f.episodes
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                contentPadding = PaddingValues(24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                itemsIndexed(episodes) { index, ep ->
                    FocusCard(
                        onClick = { onPlay(episodes.map { it.toContent(info) }, index) },
                        focusScale = 1.02f,
                        modifier = Modifier.fillMaxWidth().then(if (index == 0) Modifier.focusRequester(firstFocus) else Modifier),
                    ) {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    ep.title, color = TextMain, fontSize = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (ep.url in listened) {
                                    Spacer(Modifier.width(12.dp))
                                    Text(S.listenedMark, color = Accent, fontSize = 14.sp)
                                }
                            }
                            val meta = listOfNotNull(
                                ep.date?.let { DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.getDefault()).format(Date(it)) },
                                ep.durationSec?.let { formatDuration(it) },
                            ).joinToString("  ·  ")
                            if (meta.isNotEmpty()) Text(meta, color = TextDim, fontSize = 13.sp)
                            progress[ep.url]?.let {
                                Spacer(Modifier.height(6.dp))
                                Box(Modifier.fillMaxWidth()) { WatchProgress(it) }
                            }
                        }
                    }
                }
            }
            LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }
        }
    }
}

private fun PodcastEpisode.toContent(podcast: Podcast) = Content(
    id = url,
    name = title.ifBlank { podcast.title },
    logo = artwork ?: podcast.artwork,
    categoryId = podcast.feedUrl,
    type = ContentType.MOVIE,
    url = url,
    podcast = true,
)

private fun formatDuration(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    return if (h > 0) "${h} h ${"%02d".format(m)}" else "$m min"
}
