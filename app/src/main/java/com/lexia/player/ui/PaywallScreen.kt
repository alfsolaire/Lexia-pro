package com.lexia.player.ui

import com.lexia.player.i18n.S
import androidx.compose.foundation.background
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lexia.player.billing.Feature
import com.lexia.player.billing.Licensing
import com.lexia.player.billing.Offer

/** L'offre Premium : fin des jours offerts, option payante touchée, ou bouton de l'accueil. Toujours fermable. */
@Composable
fun PaywallScreen(offer: Offer) {
    val buyFocus = remember { FocusRequester() }
    var showGift by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { Licensing.refreshTrialDays() }
    if (showGift) {
        GiftCodeScreen(onClose = { showGift = false })
        return
    }
    Column(
        modifier = Modifier.fillMaxSize().background(Bg).padding(horizontal = 56.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(APP_TITLE, color = TextMain, fontSize = 34.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Text(
            when (offer) {
                Offer.TrialEnded -> S.trialEnded(Licensing.trialDays)
                Offer.Choose -> S.premiumTitle
                is Offer.Locked ->
                    if (offer.feature == Feature.FAVORITES) S.favoritesLimit(Licensing.plan.maxFavorites)
                    else S.premiumOnly(S.featureName(offer.feature.id))
            },
            color = TextMain, fontSize = 20.sp, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            Feature.entries.filter { it.ready && it in Licensing.plan.paid }
                .joinToString("  ·  ") { S.featureName(it.id) } + "\n" + S.chooseOffer,
            color = TextDim, fontSize = 15.sp, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            OfferCard(
                title = S.yearly,
                price = S.perYear(Licensing.priceYearly),
                detail = S.yearlyDetail,
                onClick = { Licensing.buyYearly() },
                modifier = Modifier.focusRequester(buyFocus),
            )
            OfferCard(
                title = S.lifetimeBest,
                price = Licensing.priceLifetime,
                detail = S.lifetimeDetail,
                onClick = { Licensing.buyLifetime() },
            )
        }
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TvButton(S.continueFree, { Licensing.closeOffer() })
            TvButton(S.restorePurchases, { Licensing.restore() })
            TvButton(S.giftHaveCode, { showGift = true })
        }
        Licensing.message?.let {
            Spacer(Modifier.height(18.dp))
            Text(it, color = Accent, fontSize = 16.sp, textAlign = TextAlign.Center)
        }
    }
    LaunchedEffect(Unit) { runCatching { buyFocus.requestFocus() } }
}

@Composable
private fun OfferCard(title: String, price: String, detail: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FocusCard(onClick = onClick, modifier = modifier.width(300.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(title, color = Accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(price, color = TextMain, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(detail, color = TextDim, fontSize = 14.sp, textAlign = TextAlign.Center)
        }
    }
}
