package com.lexia.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lexia.player.data.EpgEntry
import com.lexia.player.data.Planned
import com.lexia.player.data.Planner
import com.lexia.player.i18n.S
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
private fun Choice(text: String, selected: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FocusCard(onClick = onClick, selected = selected, focusScale = 1f, modifier = modifier.fillMaxWidth()) {
        Text((if (selected) "✓  " else "") + text, color = TextMain, fontSize = 18.sp, maxLines = 1, modifier = Modifier.padding(horizontal = 18.dp, vertical = 11.dp))
    }
}

/** Que faire d'une émission à venir. [onWatch] null : pas proposé (page « Mes programmes »). */
@Composable
fun PlanDialog(
    channel: String,
    title: String,
    start: Long,
    end: Long,
    planned: Planned?,
    onPlan: (Boolean) -> Unit,
    onWatch: (() -> Unit)?,
    onClose: () -> Unit,
) {
    val first = remember { FocusRequester() }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.width(540.dp).background(Panel, RoundedCornerShape(16.dp)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, color = TextMain, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${planDay(start)}${timeRange(EpgEntry(title, null, start, end))}  ·  $channel", color = Accent, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Choice("⏰  " + S.planRemind, planned?.tune == false, Modifier.focusRequester(first)) { onPlan(false); onClose() }
            Choice("▶  " + S.planTune, planned?.tune == true) { onPlan(true); onClose() }
            if (planned != null) Choice("✕  " + S.planCancel) { Planner.remove(planned); onClose() }
            if (onWatch != null) Choice("📺  " + S.planWatchNow) { onWatch(); onClose() }
            Text(S.planOpenOnly, color = TextDim, fontSize = 13.sp, lineHeight = 17.sp)
        }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    }
}

/** Jour devant l'heure, sauf aujourd'hui. */
private fun planDay(start: Long): String {
    val day = SimpleDateFormat("EEE d MMM", Locale.getDefault())
    val text = day.format(Date(start))
    return if (text == day.format(Date())) "" else "$text  "
}

/** « Mes programmes » : OK sur une ligne pour changer ou annuler. */
@Composable
fun PlansDialog(onClose: () -> Unit) {
    var edited by remember { mutableStateOf<Planned?>(null) }
    val list = Planner.mine()
    val first = remember { FocusRequester() }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.width(680.dp).background(Panel, RoundedCornerShape(16.dp)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("⏰  " + S.planMine, color = TextMain, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            if (list.isEmpty()) {
                Text(S.planNone, color = TextDim, fontSize = 16.sp, lineHeight = 21.sp)
                Choice("OK", modifier = Modifier.focusRequester(first), onClick = onClose)
            } else {
                LazyColumn(Modifier.heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(list, key = { _, p -> p.id }) { i, p ->
                        FocusCard(onClick = { edited = p }, focusScale = 1f, modifier = (if (i == 0) Modifier.focusRequester(first) else Modifier).fillMaxWidth()) {
                            Column(Modifier.padding(horizontal = 18.dp, vertical = 9.dp)) {
                                Text((if (p.tune) "▶  " else "⏰  ") + p.title, color = TextMain, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${planDay(p.start)}${timeRange(EpgEntry(p.title, null, p.start, p.end))}  ·  ${p.channel}", color = Accent, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                Text(S.planOpenOnly, color = TextDim, fontSize = 13.sp, lineHeight = 17.sp)
            }
        }
        LaunchedEffect(list.size) { runCatching { first.requestFocus() } }
    }
    edited?.let { p ->
        PlanDialog(p.channel, p.title, p.start, p.end, p, onPlan = { Planner.put(p.copy(tune = it)) }, onWatch = null, onClose = { edited = null })
    }
}
