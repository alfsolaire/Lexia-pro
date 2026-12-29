package com.lexia.player.ui

import com.lexia.player.i18n.S
import com.lexia.player.BuildConfig
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import com.lexia.player.R
import androidx.compose.foundation.background
import kotlinx.coroutines.launch
import com.lexia.player.data.Updater
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lexia.player.billing.Licensing
import com.lexia.player.data.AccountInfo
import com.lexia.player.data.ContentType
import com.lexia.player.data.GuideCache
import com.lexia.player.data.Parental
import com.lexia.player.data.Prefs
import com.lexia.player.data.Session
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(
    prefs: Prefs,
    onOpen: (ContentType) -> Unit,
    onAccounts: () -> Unit,
    onEditSource: () -> Unit,
    onGuide: () -> Unit,
    onMosaic: () -> Unit,
    onPodcasts: () -> Unit,
    onParental: () -> Unit,
    onSettings: () -> Unit,
) {
    val accountName = remember { if (prefs.combined) S.allAccounts else prefs.currentAccount?.name }
    var provider by remember { mutableStateOf(Session.provider) }
    var account by remember { mutableStateOf<AccountInfo?>(null) }
    val firstFocus = remember { FocusRequester() }
    var showGift by remember { mutableStateOf(false) }
    var showCharlie by remember { mutableStateOf(false) }
    LaunchedEffect(showGift, showCharlie) { Charlie.blocked = showGift || showCharlie }
    if (showCharlie) {
        CharlieHelpScreen { showCharlie = false }
        return
    }
    if (showGift) {
        GiftCodeScreen(onClose = { showGift = false })
        return
    }

    var sourceError by remember { mutableStateOf<ErrorInfo?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Télés de la famille : l'appli Maison y est installée. Ailleurs, rien n'apparaît.
    val maison = remember {
        val pm = context.packageManager
        pm.getLeanbackLaunchIntentForPackage(MAISON) ?: pm.getLaunchIntentForPackage(MAISON)
    }
    var update by remember { mutableStateOf<Updater.Release?>(null) }
    var updateStatus by remember { mutableStateOf<String?>(null) }
    var updating by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { update = Updater.check() }

    fun startUpdate() {
        if (updating) return
        if (!Updater.canInstall(context)) {
            updateStatus = S.updateAllowInstall
            Updater.openInstallPermission(context)
            return
        }
        updating = true
        scope.launch {
            try {
                val apk = Updater.download(context) { updateStatus = S.updateDownloading(it) }
                updateStatus = null
                Updater.install(context, apk)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updateStatus = S.updateFailed
            } finally {
                updating = false
            }
        }
    }
    val retryFocus = remember { FocusRequester() }

    LaunchedEffect(provider) {
        account = null
        sourceError = null
        try {
            account = provider?.accountInfo()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            sourceError = errorInfo(e)
        }
    }

    fun rebuild() {
        Session.provider = Session.build(prefs) ?: return
        provider = Session.provider
    }

    Column(Modifier.fillMaxSize().background(Bg).padding(horizontal = 56.dp, vertical = 40.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(APP_TITLE, color = TextMain, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(12.dp))
                    // La patte : OK dessus explique le jeu de Charlie.
                    FocusCard(onClick = { showCharlie = true }) {
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Image(painterResource(R.drawable.patte), contentDescription = DogName.of(S.charlieTitle, Charlie.pair), modifier = Modifier.size(28.dp))
                            if (Charlie.paws > 0) {
                                Spacer(Modifier.width(8.dp))
                                Text("${Charlie.paws}", color = Color(0xFFFFC83D), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                accountName?.let { Text(S.accountLabel(it), color = Accent, fontSize = 16.sp) }
            }
            Spacer(Modifier.weight(1f))
            account?.let { Text(accountLine(it), color = TextDim, fontSize = 16.sp) }
        }
        val giftStatus = if (Licensing.requiresPurchase) Licensing.giftStatusText() else null
        if (giftStatus != null && !Licensing.lifetime && !Licensing.yearly) {
            // Code cadeau en cours : son état, et le champ pour en saisir un autre.
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(giftStatus, color = TextMain, fontSize = 18.sp)
                // Code à vie : plus rien à saisir. Le bouton revient si le code est arrêté.
                if (giftStatus != S.giftStatusLifetime) {
                    Spacer(Modifier.width(20.dp))
                    TvButton(S.giftHaveCode, { showGift = true })
                }
            }
            Spacer(Modifier.height(24.dp))
        } else if (Licensing.requiresPurchase && !Licensing.unlocked) {
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val days = Licensing.daysLeft()
                // Le texte se replie sur deux lignes si besoin : les quatre boutons restent visibles.
                Text(
                    if (days > 0) S.trialDaysLeft(days) else S.freeVersion,
                    color = TextMain, fontSize = 17.sp,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(20.dp))
                TvButton(S.goPremium, { Licensing.showOffer() })
                Spacer(Modifier.width(12.dp))
                TvButton(S.giftHaveCode, { showGift = true })
            }
            Licensing.message?.let { Text(it, color = TextDim, fontSize = 14.sp) }
            Spacer(Modifier.height(24.dp))
        } else {
            Spacer(Modifier.height(48.dp))
        }
        update?.let { release ->
            Row(
                Modifier.fillMaxWidth()
                    .background(Accent.copy(alpha = 0.15f), RoundedCornerShape(12.dp))
                    .border(2.dp, Accent, RoundedCornerShape(12.dp))
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(S.updateAvailable(release.versionName), color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    updateStatus?.let { Text(it, color = TextDim, fontSize = 14.sp) }
                }
                Spacer(Modifier.width(16.dp))
                TvButton(S.updateNow, { startUpdate() })
            }
            Spacer(Modifier.height(16.dp))
        }
        sourceError?.let { info ->
            // Abonnement terminé, lien hors service… : on l'explique et on propose de corriger.
            Column(
                Modifier.fillMaxWidth()
                    .background(Danger.copy(alpha = 0.15f), RoundedCornerShape(12.dp))
                    .border(2.dp, Danger, RoundedCornerShape(12.dp))
                    .padding(20.dp),
            ) {
                Text(S.sourceProblem, color = TextMain, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text(info.problem, color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(info.action, color = TextMain, fontSize = 16.sp)
                Text(S.technicalCode(info.code), color = TextDim, fontSize = 12.sp)
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    TvButton(S.retry, { rebuild() }, Modifier.focusRequester(retryFocus))
                    TvButton(S.editSource, onEditSource)
                }
            }
            LaunchedEffect(info) { runCatching { retryFocus.requestFocus() } }
            Spacer(Modifier.height(20.dp))
        }
        val tileHeight = if (sourceError != null) 120.dp else 176.dp
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp), modifier = Modifier.fillMaxWidth()) {
            HomeTile(S.liveTv, "📺", Modifier.weight(1f).height(tileHeight).focusRequester(firstFocus)) { onOpen(ContentType.LIVE) }
            HomeTile(S.tvGuide, "📅", Modifier.weight(1f).height(tileHeight)) { onGuide() }
            HomeTile(S.movies, "🎬", Modifier.weight(1f).height(tileHeight)) { onOpen(ContentType.MOVIE) }
            HomeTile(S.series, "🎞", Modifier.weight(1f).height(tileHeight)) { onOpen(ContentType.SERIES) }
            HomeTile(S.podcasts, "🎙", Modifier.weight(1f).height(tileHeight)) { onPodcasts() }
            if (maison != null) HomeTile("Maison", "🏠", Modifier.weight(1f).height(tileHeight)) { runCatching { context.startActivity(maison) } }
        }
        if (sourceError == null) {
            Spacer(Modifier.height(12.dp))
            TvButton("🔲  " + S.mosaic, onMosaic)
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxWidth()) {
            TvButton(S.refreshLists, {
                GuideCache.clear()
                rebuild()
            })
            TvButton(S.accounts, onAccounts)
            TvButton(if (!Parental.hiding) "🔓 18+" else "🔒 18+", onParental)
            TvButton("⚙ " + S.settingsTitle, onSettings)
            Spacer(Modifier.weight(1f))
            Text(
                S.versionLabel(BuildConfig.VERSION_NAME),
                color = TextDim.copy(alpha = 0.7f),
                fontSize = 12.sp,
                modifier = Modifier.align(Alignment.CenterVertically),
            )
        }
    }

    LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }
}

private const val MAISON = "fr.magusto.maisontv"

@Composable
private fun HomeTile(title: String, emoji: String, modifier: Modifier, onClick: () -> Unit) {
    FocusCard(onClick = onClick, modifier = modifier) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(emoji, fontSize = 64.sp)
            Spacer(Modifier.height(12.dp))
            Text(title, color = TextMain, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

private fun accountLine(a: AccountInfo): String = buildList {
    if (a.username.isNotEmpty()) add(a.username)
    a.status?.let { add(it) }
    a.expiry?.let { add(S.expiresOn(DateFormat.getDateInstance(DateFormat.SHORT, Locale.getDefault()).format(Date(it * 1000)))) }
    if (a.maxConnections != null) add(S.connections(a.activeConnections ?: "0", a.maxConnections))
    if (a.missing.isNotEmpty()) add("⚠  " + S.accountSilent(a.missing.joinToString()))
}.joinToString("  ·  ")
