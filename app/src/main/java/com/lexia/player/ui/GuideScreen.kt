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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.lexia.player.data.Category
import com.lexia.player.data.Content
import com.lexia.player.data.ContentType
import com.lexia.player.data.Countries
import com.lexia.player.data.EpgEntry
import com.lexia.player.data.GuideGrid
import com.lexia.player.data.GuideStore
import com.lexia.player.data.Parental
import com.lexia.player.data.Planned
import com.lexia.player.data.Planner
import com.lexia.player.data.Prefs
import com.lexia.player.data.PublicGuides
import com.lexia.player.data.Session
import com.lexia.player.data.categoryIds
import com.lexia.player.data.favoriteKey
import com.lexia.player.data.isIn
import com.lexia.player.i18n.S
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val ALL = ""
private const val OTHER = "?"

private class GuideData(
    val channels: List<Content>,
    val categories: List<Category>,
    /** Même ordre que [channels]. */
    val countryOf: List<String>,
    val favorite: List<Boolean>,
    /** Nom simplifié, pour le guide public de son pays. */
    val keys: List<String>,
) {
    /** Pays des chaînes favorites, du plus fréquent au moins fréquent. */
    val favoriteCountries: List<String> =
        countryOf.filterIndexed { i, c -> favorite[i] && c != OTHER }.groupingBy { it }.eachCount().toList().sortedByDescending { it.second }.map { it.first }

    /** Pays présents, du plus fourni au moins fourni. */
    val countries: List<Pair<String, Int>> =
        countryOf.groupingBy { it }.eachCount().toList()
            .sortedWith(compareBy({ it.first == OTHER }, { it.first !in favoriteCountries }, { -it.second }))
}

private class GuideLine(val channel: Content, val entries: List<EpgEntry>)

/** Guide de toutes les chaînes : filtre par pays puis par catégorie, trois heures à l'écran. */
@Composable
fun GuideScreen(onPlay: (List<Content>, Int) -> Unit, openPlans: Boolean = false, onEditSource: () -> Unit) {
    val provider = Session.provider ?: return
    var data by remember { mutableStateOf<GuideData?>(null) }
    var guide by remember { mutableStateOf<Map<String, List<EpgEntry>>?>(null) }
    var guideFailed by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<ErrorInfo?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var country by rememberSaveable { mutableStateOf(ALL) }
    var category by rememberSaveable { mutableStateOf(ALL) }
    var shift by rememberSaveable { mutableIntStateOf(0) }
    var focused by remember { mutableStateOf<Pair<Content, EpgEntry?>?>(null) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    // Guides publics par pays, quand le fournisseur ne donne rien.
    var extra by remember { mutableStateOf<Map<String, Map<String, List<EpgEntry>>>>(emptyMap()) }
    var extraLoading by remember { mutableStateOf(false) }
    var started by rememberSaveable { mutableStateOf(false) }
    var onlyListed by rememberSaveable { mutableStateOf(true) }
    // OK une fois : petite image ; OK encore sur la même chaîne : grand écran.
    var preview by remember { mutableStateOf<Content?>(null) }
    var planning by remember { mutableStateOf<Pair<Int, EpgEntry>?>(null) }
    var showPlans by rememberSaveable { mutableStateOf(openPlans) }
    val context = LocalContext.current
    val firstFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            now = System.currentTimeMillis()
        }
    }
    LaunchedEffect(provider, reload, Parental.hiding) {
        error = null
        guideFailed = false
        try {
            val channels = provider.items(ContentType.LIVE)
            // Lu pendant que les chaînes se rangent par pays.
            launch {
                guide = try {
                    provider.fullGuide()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    guideFailed = true
                    emptyMap()
                }
                // Guide gardé sur l'appareil déjà à l'écran : le nouveau le remplace quand il arrive.
                provider.newerGuide()?.let { guide = it }
            }
            val categories = provider.categories(ContentType.LIVE)
            data = withContext(Dispatchers.Default) {
                val byCategory = categories.associate { it.id to Countries.inText(it.name) }
                val favorites = Prefs(context).favorites()
                val countries = channels.map { Countries.of(it, byCategory[it.categoryId]) ?: OTHER }
                GuideData(
                    channels, categories, countries, channels.map { favoriteKey(it) in favorites },
                    channels.mapIndexed { i, c -> if (PublicGuides.covers(countries[i])) PublicGuides.key(c.name) else "" },
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = errorInfo(e)
        }
    }

    error?.let {
        ErrorMessage("${it.problem}\n${it.action}", { reload++ }, onEditSource, S.sourceProblem, it.code)
        return
    }
    val d = data
    if (d == null) {
        Loading(S.loadingTitle(S.tvGuide))
        return
    }

    // On ouvre sur le pays des favoris plutôt que sur des milliers de chaînes.
    LaunchedEffect(d) {
        if (!started) d.favoriteCountries.firstOrNull()?.let { country = it }
        started = true
    }
    LaunchedEffect(d, country) {
        val wanted = (if (country == ALL) d.countries.map { it.first } else listOf(country)).filter { PublicGuides.covers(it) && it !in extra }
        extraLoading = wanted.isNotEmpty()
        for (code in wanted) {
            try {
                extra = extra + (code to PublicGuides.load(code))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Le guide du fournisseur reste affiché.
            }
        }
        extraLoading = false
    }

    val inCountry = remember(d, country) {
        if (country == ALL) d.channels else d.channels.filterIndexed { i, _ -> d.countryOf[i] == country }
    }
    val categories = remember(d, inCountry) {
        val present = inCountry.flatMapTo(HashSet()) { it.categoryIds }
        d.categories.filter { it.id in present }.distinctBy { it.id }
    }
    val lines by produceState<List<GuideLine>?>(null, d, country, category, guide, extra, onlyListed) {
        value = withContext(Dispatchers.Default) {
            val listed = ArrayList<GuideLine>()
            val favorites = ArrayList<GuideLine>()
            val others = ArrayList<GuideLine>()
            d.channels.forEachIndexed { i, channel ->
                if (country != ALL && d.countryOf[i] != country) return@forEachIndexed
                if (category != ALL && !channel.isIn(category)) return@forEachIndexed
                val entries = guide?.let { GuideStore.entries(it, channel) }.orEmpty()
                    .ifEmpty { extra[d.countryOf[i]]?.get(d.keys[i]).orEmpty() }
                (if (d.favorite[i]) favorites else if (entries.isNotEmpty()) listed else others) += GuideLine(channel, entries)
            }
            // Favoris, puis chaînes avec programme ; les autres seulement si on le demande, ou s'il n'y a rien d'autre.
            favorites + listed + if (onlyListed && (listed.isNotEmpty() || favorites.any { it.entries.isNotEmpty() })) emptyList() else others
        }
    }
    val shown = lines.orEmpty()
    val visible = remember(lines) { shown.map { it.channel } }
    val loading = guide == null || extraLoading
    val from = GuideGrid.base(now) + shift * GuideGrid.HALF_HOUR
    val to = from + GuideGrid.WINDOW
    val clock = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    Column(Modifier.fillMaxSize().background(Bg).padding(horizontal = 32.dp, vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(S.tvGuide, color = TextMain, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(20.dp))
            // Heure de départ de la grille : maintenant, puis 1 h 30 et 3 h plus tard.
            listOf(0, 3, 6).forEach { s ->
                Chip(clock.format(Date(GuideGrid.base(now) + s * GuideGrid.HALF_HOUR)), shift == s) { shift = s }
                Spacer(Modifier.width(8.dp))
            }
            Spacer(Modifier.width(12.dp))
            Chip("⏰ ${S.planMine}  ${Planner.mine().size}", false) { showPlans = true }
            Spacer(Modifier.width(8.dp))
            Chip((if (onlyListed) "✓ " else "") + S.guideListed, onlyListed) { onlyListed = !onlyListed }
            Spacer(Modifier.weight(1f))
            val status = when {
                loading -> S.loadingGuide
                shown.any { it.entries.isNotEmpty() } -> null
                guideFailed -> S.epgUnavailable
                guide?.isEmpty() == true -> S.guideXtreamOnly
                else -> null
            }
            status?.let { Text(it, color = TextDim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        Spacer(Modifier.height(2.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(4.dp)) {
            item {
                Chip("${S.all}  ${d.channels.size}", country == ALL, if (country == ALL) Modifier.focusRequester(firstFocus) else Modifier) {
                    country = ALL
                    category = ALL
                }
            }
            items(d.countries, key = { it.first }) { (code, count) ->
                Chip("${if (code == OTHER) S.otherCountries else Countries.label(code)}  $count", country == code, if (country == code) Modifier.focusRequester(firstFocus) else Modifier) {
                    country = code
                    category = ALL
                }
            }
        }
        if (categories.size > 1) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(4.dp)) {
                item(key = "all-$country") { Chip(S.all, category == ALL) { category = ALL } }
                items(categories, key = { it.id }) { c -> Chip(c.name, category == c.id) { category = c.id } }
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            Spacer(Modifier.width(CHANNEL_WIDTH + 6.dp))
            repeat(6) { Text(clock.format(Date(from + it * GuideGrid.HALF_HOUR)), color = Accent, fontSize = 13.sp, modifier = Modifier.weight(1f)) }
        }
        val listState = remember(country, category) { LazyListState() }
        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = PaddingValues(4.dp),
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            itemsIndexed(shown) { index, line ->
                GuideRow(line.channel, line.entries, from, to, now, if (loading) "…" else S.guideNone, { focused = line.channel to it }) { entry ->
                    // Émission à venir : on la programme ; émission en cours : on regarde.
                    if (entry != null && entry.start > System.currentTimeMillis()) planning = index to entry
                    else if (preview?.id == line.channel.id) onPlay(visible, index) else preview = line.channel
                }
            }
        }
        Detail(focused, preview, now)
    }
    planning?.let { (index, entry) ->
        val line = shown.getOrNull(index)
        if (line == null) planning = null
        else PlanDialog(
            line.channel.name, entry.title, entry.start, entry.end, Planner.find(favoriteKey(line.channel), entry.start),
            onPlan = { tune ->
                Planner.put(Planned(Planner.account, favoriteKey(line.channel), line.channel.name, entry.title, entry.start, entry.end, tune))
            },
            onWatch = { preview = line.channel },
            onClose = { planning = null },
        )
    }
    if (showPlans) PlansDialog { showPlans = false }
    LaunchedEffect(started) { if (started) runCatching { firstFocus.requestFocus() } }
}

private val CHANNEL_WIDTH = 190.dp

@Composable
private fun Chip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FocusCard(onClick = onClick, selected = selected, modifier = modifier) {
        Text(
            text, color = if (selected) Accent else TextMain, fontSize = 14.sp, maxLines = 1,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun GuideRow(
    channel: Content,
    entries: List<EpgEntry>,
    from: Long,
    to: Long,
    now: Long,
    empty: String,
    onFocus: (EpgEntry?) -> Unit,
    onOpen: (EpgEntry?) -> Unit,
) {
    val cells = remember(entries, from, to) { GuideGrid.cells(entries, from, to) }
    Row(Modifier.fillMaxWidth().height(40.dp)) {
        Row(
            Modifier.width(CHANNEL_WIDTH).fillMaxHeight().background(Panel, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(channel.logo, null, contentScale = ContentScale.Fit, modifier = Modifier.size(width = 38.dp, height = 28.dp))
            Spacer(Modifier.width(8.dp))
            Text(channel.name, color = TextMain, fontSize = 12.sp, lineHeight = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(6.dp))
        cells.forEach { cell ->
            val planned = cell.entry != null && Planner.find(favoriteKey(channel), cell.entry.start) != null
            val live = cell.entry != null && cell.entry.start <= now && cell.entry.end > now
            FocusCard(
                onClick = { onOpen(cell.entry) },
                onFocus = { onFocus(cell.entry) },
                selected = live,
                focusScale = 1f,
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.weight(cell.minutes.coerceAtLeast(1f)).fillMaxHeight().padding(end = 2.dp),
            ) {
                Box(Modifier.fillMaxSize().padding(horizontal = 6.dp), contentAlignment = Alignment.CenterStart) {
                    Text(
                        (if (planned) "⏰ " else "") + (cell.entry?.title ?: if (entries.isEmpty()) empty else "–"), color = if (cell.entry == null) TextDim else TextMain,
                        fontSize = 12.sp, lineHeight = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** Émission sélectionnée et petite image de la chaîne, hauteur fixe. */
@Composable
private fun Detail(focused: Pair<Content, EpgEntry?>?, preview: Content?, now: Long) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp).height(DETAIL_HEIGHT).background(Panel, RoundedCornerShape(10.dp))) {
        Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 16.dp, vertical = 6.dp)) {
            val (channel, entry) = focused ?: return@Column
            Text(
                entry?.title ?: channel.name, color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (entry != null) "${timeRange(entry)}  ·  ${channel.name}" else S.guideNone,
                color = Accent, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                entry?.description.orEmpty(), color = TextDim, fontSize = 13.sp, lineHeight = 16.sp, maxLines = 2,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            val hint = when {
                entry != null && entry.start > now -> S.planHint
                preview?.id == channel.id -> S.guideOkFull
                else -> S.guideOkPreview
            }
            Text(hint, color = Accent, fontSize = 13.sp, maxLines = 1)
        }
        if (preview != null) {
            LivePreview(
                preview, Modifier.fillMaxHeight().aspectRatio(16f / 9f, matchHeightConstraintsFirst = true).clip(RoundedCornerShape(10.dp)),
                waitMs = 0, small = true,
            )
        }
    }
}

private val DETAIL_HEIGHT = 112.dp
