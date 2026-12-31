package com.lexia.player.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lexia.player.BuildConfig
import com.lexia.player.R
import com.lexia.player.data.LoginConfig
import com.lexia.player.data.Prefs
import com.lexia.player.data.Session
import com.lexia.player.i18n.S

/** « ⚙ Réglages » : ce qui sert rarement, hors de l'accueil. */
@Composable
fun SettingsScreen(prefs: Prefs, onClose: () -> Unit) {
    val xtream = remember { (if (prefs.combined) prefs.accounts().map { it.config } else listOfNotNull(prefs.load())).any { it.mode == LoginConfig.MODE_XTREAM } }
    var liveFormat by remember { mutableStateOf(prefs.liveFormat) }
    var rewindSubtitles by remember { mutableStateOf(prefs.rewindSubtitles) }
    var liveRewind by remember { mutableStateOf(prefs.liveRewind) }
    var sharing by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    Column(
        Modifier.fillMaxSize().background(Bg).padding(horizontal = 56.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("⚙ " + S.settingsTitle, color = TextMain, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        TvButton(S.settingsClose, onClose, Modifier.focusRequester(focus))
        if (xtream) {
            TvButton(S.liveFormat(if (liveFormat == "m3u8") "HLS (m3u8)" else "MPEG-TS"), {
                liveFormat = if (liveFormat == "ts") "m3u8" else "ts"
                prefs.liveFormat = liveFormat
                Session.provider = Session.build(prefs)
            })
        }
        TvButton(S.rewindLiveSetting(liveRewind), {
            liveRewind = !liveRewind
            prefs.liveRewind = liveRewind
        })
        TvButton(S.rewindSubtitles(rewindSubtitles), {
            rewindSubtitles = !rewindSubtitles
            prefs.rewindSubtitles = rewindSubtitles
        })
        TvButton(DogName.of(S.charlieWalks(Charlie.enabled), Charlie.pair.take(1)), { Charlie.toggle() })
        Text(DogName.of(S.charlieRule, Charlie.pair.take(1)), color = TextDim, fontSize = 15.sp)
        // Pas de page de boutique pour la version installée directement.
        if (BuildConfig.STORE_URL.isNotEmpty()) TvButton(S.shareApp, { sharing = true })
        Spacer(Modifier.weight(1f))
        Text(S.versionLabel(BuildConfig.VERSION_NAME), color = TextDim, fontSize = 13.sp)
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    if (sharing) ShareDialog { sharing = false }
}

/** La règle du jeu de Charlie, ouverte par la patte de l'accueil. */
@Composable
fun CharlieHelpScreen(onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    BackHandler(onBack = onClose)
    Row(
        Modifier.fillMaxSize().background(Bg).padding(horizontal = 56.dp, vertical = 40.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(48.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            for (d in Charlie.pair) Image(painterResource(Charlie.steps(d)[0]), contentDescription = null, modifier = Modifier.width(232.dp).height(200.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(DogName.of(S.charlieTitle, Charlie.pair), color = TextMain, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Text(DogName.of(S.charlieRule, Charlie.pair.take(1)), color = TextMain, fontSize = 18.sp)
            Text(DogName.of(S.charliePoints, Charlie.pair.take(1)), color = TextMain, fontSize = 18.sp, lineHeight = 28.sp)
            Text(S.charlieScore(Charlie.paws), color = Color(0xFFFFC83D), fontSize = 20.sp, fontWeight = FontWeight.Bold)
            TvButton(S.settingsClose, onClose, Modifier.focusRequester(focus))
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}
