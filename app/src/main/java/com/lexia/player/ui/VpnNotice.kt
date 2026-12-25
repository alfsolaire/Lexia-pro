package com.lexia.player.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lexia.player.i18n.S
import kotlinx.coroutines.delay

/** Un VPN sur la TV peut détourner la réponse destinée au téléphone : sa page reste blanche (constaté le 25/12 avec Proton VPN). */
fun vpnActive(context: Context): Boolean = runCatching {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
}.getOrDefault(false)

/** Avertissement à côté du QR code. Suit le VPN toutes les 2 s : il disparaît dès qu'on le coupe. */
@Composable
fun VpnNotice() {
    val context = LocalContext.current
    val active by produceState(false) { while (true) { value = vpnActive(context); delay(2_000) } }
    if (active) Text("⚠️ " + S.qrVpn, color = Color(0xFFFFC857), fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
}
