package com.lexia.player.ui

import com.lexia.player.i18n.S
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.json.JSONException
import com.lexia.player.data.IptvError
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import java.net.SocketTimeoutException
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import java.net.UnknownHostException

/**
 * Élément sélectionnable à la télécommande : agrandi et entouré quand il a le focus.
 * OK déclenche [onClick], la touche Menu (☰) déclenche [onMenu].
 */
@Composable
fun FocusCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onMenu: (() -> Unit)? = null,
    onFocus: (() -> Unit)? = null,
    selected: Boolean = false,
    focusScale: Float = 1.05f,
    shape: Shape = RoundedCornerShape(10.dp),
    focusBorder: Dp = 2.dp,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    // Appui long sur OK = touche ☰ (absente de certaines télécommandes, et que personne ne devine).
    var longOk by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) focusScale else 1f, label = "focusScale")
    val background = when {
        focused -> Accent.copy(alpha = 0.32f)
        selected -> Accent.copy(alpha = 0.16f)
        else -> CardBg
    }
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .background(background, shape)
            .border(focusBorder, if (focused) Accent else Color.Transparent, shape)
            .clip(shape)
            .onFocusChanged {
                focused = it.isFocused
                if (!it.isFocused) longOk = false
                if (it.isFocused) onFocus?.invoke()
            }
            .onPreviewKeyEvent { event ->
                if (onMenu != null && event.key == Key.Menu) {
                    if (event.type == KeyEventType.KeyUp) onMenu()
                    true
                } else if (onMenu != null && (event.key == Key.DirectionCenter || event.key == Key.Enter)) {
                    when {
                        event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount > 0 -> { longOk = true; true }
                        event.type == KeyEventType.KeyUp && longOk -> { longOk = false; onMenu(); true }
                        else -> false
                    }
                } else {
                    false
                }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
    ) {
        content(focused)
    }
}

@Composable
fun TvButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, selected: Boolean = false) {
    FocusCard(onClick = onClick, modifier = modifier, selected = selected) {
        Text(
            text = text,
            color = TextMain,
            fontSize = 18.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp),
        )
    }
}

@Composable
fun Loading(message: String = S.loading) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator(color = Accent)
        Spacer(Modifier.height(16.dp))
        Text(message, color = TextDim, fontSize = 18.sp)
    }
}

@Composable
fun ErrorMessage(
    message: String,
    onRetry: (() -> Unit)? = null,
    onEditSource: (() -> Unit)? = null,
    title: String = S.errorTitle,
    code: String? = null,
) {
    val focus = remember { FocusRequester() }
    Column(
        modifier = Modifier.fillMaxSize().padding(48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(title, color = TextMain, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Text(message, color = Danger, fontSize = 18.sp, textAlign = TextAlign.Center)
        code?.let {
            Spacer(Modifier.height(8.dp))
            Text(S.technicalCode(it), color = TextDim, fontSize = 12.sp, textAlign = TextAlign.Center)
        }
        if (onRetry != null || onEditSource != null) {
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (onRetry != null) TvButton(S.retry, onRetry, Modifier.focusRequester(focus))
                if (onEditSource != null) {
                    TvButton(S.editSource, onEditSource, if (onRetry == null) Modifier.focusRequester(focus) else Modifier)
                }
            }
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        }
    }
}

@Composable
fun tvFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Accent,
    unfocusedBorderColor = TextDim,
    focusedTextColor = TextMain,
    unfocusedTextColor = TextMain,
    focusedLabelColor = Accent,
    unfocusedLabelColor = TextDim,
    cursorColor = Accent,
)

/** Erreur expliquée : le problème, puis quoi faire, et un code technique affiché en petit. */
data class ErrorInfo(val problem: String, val action: String, val code: String)

private fun formatExpiry(seconds: Long?): String? =
    seconds?.takeIf { it > 0 }?.let { DateFormat.getDateInstance(DateFormat.SHORT, Locale.getDefault()).format(Date(it * 1000)) }

fun errorInfo(e: Throwable): ErrorInfo = when (e) {
    is IptvError -> when (e.kind) {
        IptvError.Kind.EXPIRED -> ErrorInfo(S.problemExpired(formatExpiry(e.expiry)), S.actionExpired, e.detail)
        IptvError.Kind.ACCESS_DENIED -> ErrorInfo(S.problemDenied, S.actionDenied, e.detail)
        IptvError.Kind.DISABLED -> ErrorInfo(S.problemDisabled, S.actionDisabled, e.detail)
        IptvError.Kind.UNREACHABLE -> ErrorInfo(S.problemUnreachable, S.actionUnreachable, e.detail)
        IptvError.Kind.NOT_FOUND -> ErrorInfo(S.problemNotFound, S.actionNotFound, e.detail)
        IptvError.Kind.TOO_MANY_CONNECTIONS -> ErrorInfo(S.problemTooMany, S.actionTooMany, e.detail)
        IptvError.Kind.NOT_PLAYLIST -> ErrorInfo(S.problemNotPlaylist, S.actionNotPlaylist, e.detail)
        IptvError.Kind.EMPTY -> ErrorInfo(S.problemEmpty, S.actionEmpty, e.detail)
        IptvError.Kind.CERTIFICATE -> ErrorInfo(S.problemCertificate, S.actionCertificate, e.detail)
        IptvError.Kind.SERVER_ERROR -> ErrorInfo(S.problemServerError, S.actionServerError, e.detail)
    }
    is SSLException, is CertificateException ->
        ErrorInfo(S.problemCertificate, S.actionCertificate, e.javaClass.simpleName)
    // Le nom du serveur ne se résout pas : domaine disparu ou changé (ou pas d'Internet).
    is UnknownHostException ->
        ErrorInfo(S.problemHostNotFound, S.actionHostNotFound, "UnknownHostException" + (e.message?.let { ": $it" } ?: ""))
    is ConnectException, is SocketTimeoutException, is NoRouteToHostException ->
        ErrorInfo(S.problemUnreachable, S.actionUnreachable, e.javaClass.simpleName)
    is JSONException -> ErrorInfo(S.problemNotPlaylist, S.actionNotPlaylist, "JSONException")
    is IllegalArgumentException -> ErrorInfo(S.errInvalidAddress, S.actionNotPlaylist, "IllegalArgumentException")
    else -> ErrorInfo(S.problemServerError, S.actionServerError, e.javaClass.simpleName + (e.message?.let { ": $it" } ?: ""))
}

/** Version texte sur deux lignes (problème, puis quoi faire) suivie du code technique. */
fun errorText(e: Throwable): String = errorInfo(e).let { "${it.problem}\n${it.action}\n${S.technicalCode(it.code)}" }

/** Change de valeur à chaque retour sur l'écran (ex. après la lecture d'une vidéo), pour relire l'historique. */
@Composable
fun rememberResumeTick(): Int {
    val owner = LocalLifecycleOwner.current
    var tick by remember { mutableIntStateOf(0) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) tick++
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return tick
}

/** Fine barre d'avancement (lecture déjà commencée). */
@Composable
fun WatchProgress(fraction: Float, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(4.dp).background(Color(0x66000000))) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(Accent))
    }
}
