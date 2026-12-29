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
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lexia.player.data.AdultRules
import com.lexia.player.data.Category
import com.lexia.player.data.ContentType
import com.lexia.player.data.Parental
import com.lexia.player.data.ParentalProvider
import com.lexia.player.data.Prefs
import com.lexia.player.data.Session
import com.lexia.player.i18n.S
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** « 🔒 18+ » : création et saisie du code, puis choix des catégories masquées. */
@Composable
fun ParentalScreen(prefs: Prefs, onClose: () -> Unit) {
    var changing by remember { mutableStateOf(false) }
    if (Parental.unlocked && !changing) {
        ParentalSettings(prefs, onChange = { changing = true }, onClose = onClose)
        return
    }
    val creating = changing || !Parental.hasPin
    var first by remember { mutableStateOf<String?>(null) }
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var wait by remember { mutableLongStateOf(Parental.remainingWait()) }
    LaunchedEffect(wait > 0) {
        while (wait > 0) {
            delay(1000)
            wait = Parental.remainingWait()
        }
    }

    fun digit(d: String) {
        if (wait > 0 || pin.length >= Parental.PIN_LENGTH) return
        error = null
        pin += d
        if (pin.length < Parental.PIN_LENGTH) return
        val entered = pin
        pin = ""
        when {
            creating && first == null -> first = entered
            creating && first == entered -> {
                Parental.setPin(entered)
                changing = false
            }
            creating -> {
                first = null
                error = S.parentalMismatch
            }
            !Parental.tryPin(entered) -> {
                error = S.parentalWrong
                wait = Parental.remainingWait()
            }
        }
    }

    val center = remember { FocusRequester() }
    Row(
        Modifier.fillMaxSize().background(Bg).padding(horizontal = 56.dp, vertical = 30.dp).onPreviewKeyEvent { e ->
            // Touches 0 à 9 des télécommandes qui en ont.
            val n = e.key.nativeKeyCode - android.view.KeyEvent.KEYCODE_0
            if (n in 0..9) {
                if (e.type == KeyEventType.KeyDown) digit("$n")
                true
            } else {
                false
            }
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("🔒  ${S.parentalTitle}", color = TextMain, fontSize = 32.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))
            Text(S.parentalIntro, color = TextDim, fontSize = 17.sp, lineHeight = 24.sp)
            Spacer(Modifier.height(22.dp))
            Text(
                when {
                    !creating -> S.parentalEnter
                    first == null -> S.parentalNew
                    else -> S.parentalRepeat
                },
                color = TextMain, fontSize = 21.sp, fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                (0 until Parental.PIN_LENGTH).joinToString("  ") { if (it < pin.length) "●" else "○" },
                color = Accent, fontSize = 34.sp,
            )
            Spacer(Modifier.height(10.dp))
            // Hauteur réservée : rien ne bouge quand le message apparaît.
            Box(Modifier.height(52.dp)) {
                val text = if (wait > 0) S.parentalWait("%d:%02d".format((wait + 999) / 60_000, (wait + 999) / 1000 % 60)) else error
                text?.let { Text(it, color = Danger, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) }
            }
            if (!creating) Text(S.parentalForgot, color = TextDim, fontSize = 13.sp, lineHeight = 18.sp)
        }
        Spacer(Modifier.width(50.dp))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (line in listOf("123", "456", "789", "←0✕")) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (c in line) {
                        FocusCard(
                            onClick = {
                                when (c) {
                                    '←' -> pin = pin.dropLast(1)
                                    '✕' -> if (changing) changing = false else onClose()
                                    else -> digit("$c")
                                }
                            },
                            modifier = Modifier.size(width = 92.dp, height = 78.dp)
                                .then(if (c == '5') Modifier.focusRequester(center) else Modifier),
                        ) {
                            Text("$c", color = TextMain, fontSize = 28.sp, modifier = Modifier.align(Alignment.Center))
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { center.requestFocus() } }
}

@Composable
private fun ParentalSettings(prefs: Prefs, onChange: () -> Unit, onClose: () -> Unit) {
    val account = prefs.accountId
    var list by remember { mutableStateOf<List<Pair<ContentType, Category>>?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        val provider = Session.provider as? ParentalProvider
        val all = ArrayList<Pair<ContentType, Category>>()
        for (type in ContentType.entries) {
            try {
                provider?.allCategories(type)?.forEach { all += type to it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Liste indisponible : les autres types restent réglables.
            }
        }
        val choices = all.groupBy({ it.first }, { it.second }).mapValues { (type, list) -> Parental.choices(account, type, list) }
        // Catégories masquées en premier.
        list = all.sortedBy { !AdultRules.categoryHidden(it.first, it.second, choices.getValue(it.first).locked, choices.getValue(it.first).allowed) }
    }
    Row(Modifier.fillMaxSize().background(Bg).padding(horizontal = 56.dp, vertical = 30.dp)) {
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
            Text("🔓  ${S.parentalTitle}", color = TextMain, fontSize = 32.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))
            Text(S.parentalShown, color = TextDim, fontSize = 17.sp, lineHeight = 24.sp)
            Spacer(Modifier.height(24.dp))
            TvButton(S.parentalContinue, onClose, Modifier.focusRequester(firstFocus))
            Spacer(Modifier.height(14.dp))
            TvButton(S.parentalHideNow, {
                Parental.lock()
                onClose()
            })
            Spacer(Modifier.height(14.dp))
            TvButton(S.parentalChange, onChange)
            Spacer(Modifier.height(14.dp))
            TvButton(S.parentalRemove, {
                Parental.removePin()
                onClose()
            })
        }
        Spacer(Modifier.width(40.dp))
        Column(Modifier.weight(1.1f).fillMaxHeight()) {
            Text(S.parentalCategories, color = TextMain, fontSize = 17.sp, lineHeight = 22.sp)
            Spacer(Modifier.height(10.dp))
            val categories = list
            if (categories == null) {
                Loading(S.loadingTitle(S.parentalTitle))
            } else {
                val choices = remember(categories, tick) {
                    categories.groupBy({ it.first }, { it.second }).mapValues { (type, list) -> Parental.choices(account, type, list) }
                }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(6.dp)) {
                    items(categories) { (type, category) ->
                        val hidden = AdultRules.categoryHidden(type, category, choices.getValue(type).locked, choices.getValue(type).allowed)
                        FocusCard(
                            onClick = {
                                Parental.toggle(account, type, category)
                                tick++
                            },
                            focusScale = 1.02f, selected = hidden, modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(Modifier.padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(if (hidden) "🔒" else "　", fontSize = 16.sp, modifier = Modifier.width(34.dp))
                                Text(
                                    category.name, color = TextMain, fontSize = 16.sp, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                                )
                                Text(
                                    when (type) {
                                        ContentType.LIVE -> S.liveTv
                                        ContentType.MOVIE -> S.movies
                                        ContentType.SERIES -> S.series
                                    },
                                    color = TextDim, fontSize = 13.sp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }
}
