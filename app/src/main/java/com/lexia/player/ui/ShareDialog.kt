package com.lexia.player.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lexia.player.BuildConfig
import com.lexia.player.i18n.S

/** « Envoyer à un proche » : une télé n'envoie pas de message, le téléphone scanne la page de l'appli dans la boutique. */
@Composable
fun ShareDialog(onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    val qr = remember { qrBitmap(BuildConfig.STORE_URL) }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.width(460.dp).background(Panel, RoundedCornerShape(16.dp)).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(S.shareApp, color = TextMain, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Image(qr, S.shareScan, Modifier.size(220.dp).background(Color.White, RoundedCornerShape(8.dp)).padding(6.dp))
            Text(S.shareScan, color = TextMain, fontSize = 16.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
            TvButton("OK", onClose, Modifier.focusRequester(focus))
        }
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    }
}
