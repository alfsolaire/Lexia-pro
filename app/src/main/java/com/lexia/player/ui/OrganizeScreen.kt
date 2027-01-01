package com.lexia.player.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lexia.player.data.Category
import com.lexia.player.data.ListOrder
import com.lexia.player.data.SearchText
import com.lexia.player.i18n.S

/**
 * « Organiser mes listes » (1.14.0) : à droite on coche plusieurs listes ou pays, à gauche on change leur ordre.
 * OK sur une liste de gauche la « prend », ▲ ▼ la déplacent, OK ou Retour la pose.
 */
@Composable
fun OrganizeScreen(all: List<Category>, order: List<String>, onOrder: (List<String>) -> Unit, onClose: () -> Unit) {
    val focusManager = LocalFocusManager.current
    val first = remember { FocusRequester() }
    val toMine = remember { FocusRequester() }
    val done = remember { FocusRequester() }
    // Chaque colonne reprend là où on l'a quittée.
    var lastMine by remember { mutableStateOf<String?>(null) }
    var lastAll by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var held by remember { mutableStateOf<String?>(null) }
    val touch = rememberTouch()
    val byId = remember(all) { all.associateBy { it.id } }
    val mine = order.mapNotNull { byId[it] }
    val folded = remember(all) { all.map { SearchText.fold(it.name) } }
    val shown = remember(all, query) {
        val words = SearchText.words(query)
        if (words.isEmpty()) all
        else all.indices.map { it to SearchText.rank(folded[it], words) }.filter { it.second >= 0 }.sortedBy { it.second }.map { all[it.first] }
    }
    val mineState = rememberLazyListState()
    val allState = rememberLazyListState()
    val mineTarget = lastMine?.takeIf { id -> mine.any { it.id == id } } ?: mine.firstOrNull()?.id
    val allTarget = lastAll?.takeIf { id -> shown.any { it.id == id } } ?: shown.firstOrNull()?.id

    /** Passage explicite d'une colonne à l'autre : la recherche automatique de Compose reste dans la colonne. */
    fun Modifier.goTo(side: Key, target: () -> Boolean) = onPreviewKeyEvent { event ->
        if (event.key != side || held != null) false
        else {
            if (event.type == KeyEventType.KeyDown) target()
            true
        }
    }
    fun focus(requester: FocusRequester) = runCatching { requester.requestFocus() }.isSuccess

    BackHandler { if (held != null) held = null else onClose() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    // La liste déplacée reste visible.
    LaunchedEffect(order, held) {
        val index = mine.indexOfFirst { it.id == held }
        if (index >= 0) {
            val visible = mineState.layoutInfo.visibleItemsInfo
            if (visible.isNotEmpty() && (index <= visible.first().index || index >= visible.last().index)) {
                mineState.scrollToItem((index - 2).coerceAtLeast(0))
            }
        }
    }

    Row(Modifier.fillMaxSize().background(Bg).padding(24.dp)) {
        Column(Modifier.weight(1f).fillMaxHeight().goTo(Key.DirectionRight) { focus(first) }) {
            Text("★ " + S.myLists, color = TextMain, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text(
                when {
                    mine.isEmpty() -> S.myListsEmpty
                    held != null -> S.organizeMoving
                    else -> S.organizeOrderHint
                },
                color = if (held != null) Accent else TextDim, fontSize = 14.sp, modifier = Modifier.padding(vertical = 6.dp),
            )
            LazyColumn(
                state = mineState,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(6.dp),
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) {
                itemsIndexed(mine, key = { _, c -> c.id }) { index, category ->
                    val taken = held == category.id
                    FocusCard(
                        onClick = { held = if (taken) null else category.id },
                        onMenu = { held = null; onOrder(order - category.id) },
                        onFocus = { lastMine = category.id },
                        selected = taken,
                        focusScale = 1.02f,
                        modifier = Modifier.fillMaxWidth()
                            .then(if (category.id == mineTarget) Modifier.focusRequester(toMine) else Modifier)
                            .onPreviewKeyEvent { event ->
                            if (held != category.id) return@onPreviewKeyEvent false
                            val by = when (event.key) {
                                Key.DirectionUp -> -1
                                Key.DirectionDown -> 1
                                Key.DirectionLeft, Key.DirectionRight -> 0
                                else -> return@onPreviewKeyEvent false
                            }
                            if (event.type == KeyEventType.KeyDown && by != 0) onOrder(ListOrder.move(order, mine.map { it.id }, category.id, by))
                            true
                        },
                    ) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(if (taken) "↕" else "${index + 1}", color = if (taken) Accent else TextDim, fontSize = 16.sp, modifier = Modifier.width(34.dp))
                            Text(category.name, color = TextMain, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (taken && touch) {
                                for ((symbol, by) in listOf("▲" to -1, "▼" to 1)) {
                                    // Sans focus : la télécommande n'en a pas besoin.
                                    Text(
                                        symbol, color = Accent, fontSize = 24.sp,
                                        modifier = Modifier.pointerInput(order, by) {
                                            detectTapGestures { onOrder(ListOrder.move(order, mine.map { it.id }, category.id, by)) }
                                        }.padding(horizontal = 14.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            TvButton(S.organizeDone, onClose, Modifier.focusRequester(done))
        }
        Spacer(Modifier.width(28.dp))
        Column(
            Modifier.weight(1f).fillMaxHeight().goTo(Key.DirectionLeft) { if (mine.isEmpty()) focus(done) else focus(toMine) || focus(done) },
        ) {
            Text(S.allLists, color = TextMain, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text(S.organizePickHint, color = TextDim, fontSize = 14.sp, modifier = Modifier.padding(vertical = 6.dp))
            TvSearchField(query, { query = it }, S.search) { focusManager.moveFocus(FocusDirection.Down) }
            Spacer(Modifier.height(6.dp))
            LazyColumn(
                state = allState,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(6.dp),
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) {
                itemsIndexed(shown, key = { _, c -> c.id }) { _, category ->
                    val ticked = category.id in order
                    FocusCard(
                        onClick = { onOrder(if (ticked) order - category.id else order + category.id) },
                        onFocus = { lastAll = category.id },
                        focusScale = 1.02f,
                        modifier = Modifier.fillMaxWidth().then(if (category.id == allTarget) Modifier.focusRequester(first) else Modifier),
                    ) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(if (ticked) "★" else "☆", color = if (ticked) Accent else TextDim, fontSize = 18.sp, modifier = Modifier.width(34.dp))
                            Text(category.name, color = TextMain, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}
