package com.lexia.player.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lexia.player.billing.Licensing
import com.lexia.player.data.PhoneLoginServer
import com.lexia.player.i18n.S
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * « 🎁 J'ai un code » : saisie à la télécommande, ou depuis le téléphone (QR code, même Wi-Fi)
 * pour coller le code reçu par message. Ouvert depuis l'écran de l'offre et depuis l'accueil.
 */
@Composable
fun GiftCodeScreen(onClose: () -> Unit) {
    var input by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var valid by remember { mutableStateOf<Licensing.GiftCheck.Valid?>(null) }
    var fromPhone by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val fieldFocus = remember { FocusRequester() }
    val okFocus = remember { FocusRequester() }

    val phoneServer = remember { PhoneLoginServer(onCode = { fromPhone = it }) }
    var qrUrl by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) { onDispose { phoneServer.stop() } }
    LaunchedEffect(Unit) { qrUrl = withContext(Dispatchers.IO) { phoneServer.start() } }

    fun finish() {
        valid?.activate?.invoke()
        onClose()
    }

    fun check() {
        if (checking || input.isBlank()) return
        checking = true
        error = null
        scope.launch {
            when (val r = Licensing.checkGift(input)) {
                is Licensing.GiftCheck.Valid -> valid = r
                is Licensing.GiftCheck.Invalid -> error = r.reason
            }
            checking = false
        }
    }

    LaunchedEffect(fromPhone) {
        val code = fromPhone ?: return@LaunchedEffect
        fromPhone = null
        input = code
        check()
    }

    BackHandler { finish() }

    Row(Modifier.fillMaxSize().background(Bg).padding(horizontal = 56.dp, vertical = 40.dp)) {
        Column(Modifier.weight(1.4f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
            Text(S.giftTitle, color = TextMain, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            val ok = valid
            if (ok != null) {
                Text(
                    "✅ " + ok.offer,
                    color = TextMain, fontSize = 28.sp, fontWeight = FontWeight.Bold,
                )
                if (ok.renews) {
                    Spacer(Modifier.height(6.dp))
                    Text(S.giftRenews, color = TextDim, fontSize = 16.sp)
                }
                Spacer(Modifier.height(24.dp))
                TvButton(S.giftContinue, { finish() }, Modifier.focusRequester(okFocus))
                LaunchedEffect(Unit) { runCatching { okFocus.requestFocus() } }
            } else {
                Text(S.giftPrompt, color = TextDim, fontSize = 17.sp)
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it.take(400); error = null },
                    label = { Text(S.giftField) },
                    // Préfixe déjà affiché : on tape seulement les 8 caractères (ou on colle un code long).
                    prefix = { Text("ALF-", fontFamily = FontFamily.Monospace, fontSize = 18.sp, color = TextDim) },
                    placeholder = { Text("XXXX-XXXX", fontFamily = FontFamily.Monospace, fontSize = 18.sp, color = TextDim) },
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 18.sp),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Ascii,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { check() }),
                    colors = tvFieldColors(),
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth().focusRequester(fieldFocus),
                )
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    TvButton(if (checking) S.giftChecking else S.giftValidate, { check() })
                    TvButton(S.giftCancel, { onClose() })
                    // Indicateur dès la validation (le code court est vérifié en ligne).
                    if (checking) CircularProgressIndicator(color = Accent, strokeWidth = 3.dp, modifier = Modifier.size(28.dp))
                }
                error?.let {
                    Spacer(Modifier.height(14.dp))
                    Text(it, color = Danger, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                }
                LaunchedEffect(Unit) { runCatching { fieldFocus.requestFocus() } }
            }
        }
        val url = qrUrl
        if (url != null && valid == null) {
            Spacer(Modifier.width(40.dp))
            Column(
                Modifier.weight(1f).fillMaxHeight(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val qr = remember(url) { qrBitmap(url) }
                Image(
                    bitmap = qr,
                    contentDescription = S.qrDescription,
                    modifier = Modifier.size(200.dp).background(Color.White, RoundedCornerShape(8.dp)).padding(6.dp),
                )
                Spacer(Modifier.height(12.dp))
                Text(S.giftPhoneHint, color = TextDim, fontSize = 15.sp)
                VpnNotice()
            }
        }
    }
}
