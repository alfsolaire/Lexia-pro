package com.lexia.player.billing

import com.lexia.player.i18n.S
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lexia.player.data.Http
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.util.concurrent.TimeUnit
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Essai gratuit puis abonnement annuel ou achat à vie (versions boutique), ou code cadeau. */
object Licensing {
    const val TRIAL_DAYS = 7
    private const val DAY_MS = 24 * 60 * 60 * 1000L
    /** Liste publique des codes renouvelables arrêtés (release « codes » du dépôt). */
    private const val STOP_LIST_URL = "https://github.com/alfsolaire/Lexia-pro/releases/download/codes/codes-arretes.json"

    var lifetime by mutableStateOf(false)
        private set
    var yearly by mutableStateOf(false)
        private set
    var priceYearly by mutableStateOf("4,99 €")
        private set
    var priceLifetime by mutableStateOf("19,99 €")
        private set
    var message by mutableStateOf<String?>(null)

    /** Code cadeau en cours sur cet appareil (null : aucun). */
    var gift by mutableStateOf<GiftCodes.State?>(null)
        private set

    val giftActive: Boolean get() = gift?.let { GiftCodes.isActive(it, System.currentTimeMillis()) } == true

    val unlocked: Boolean get() = lifetime || yearly || giftActive

    private var trialStart = 0L
    private var initialized = false
    private lateinit var sp: SharedPreferences
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    val requiresPurchase: Boolean get() = BillingBackend.REQUIRES_PURCHASE
    private val store: String get() = BillingBackend.STORE_NAME

    fun init(context: Context) {
        if (initialized) return
        initialized = true
        sp = context.getSharedPreferences("license", Context.MODE_PRIVATE)
        // Ancienne clé « unlocked » (achat unique de la version précédente) = à vie.
        lifetime = sp.getBoolean("lifetime", sp.getBoolean("unlocked", false))
        yearly = sp.getBoolean("yearly", false)
        // La date d'installation résiste à l'effacement des données de l'application.
        val installed = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime
        }.getOrDefault(System.currentTimeMillis())
        val stored = sp.getLong("trial_start", 0L)
        trialStart = if (stored > 0) minOf(stored, installed) else installed
        sp.edit().putLong("trial_start", trialStart).apply()
        gift = loadGift()
        if (requiresPurchase) checkStopListDaily()

        BillingBackend.init(
            context.applicationContext,
            onEntitlement = { hasLifetime, hasYearly ->
                lifetime = hasLifetime
                yearly = hasYearly
                sp.edit().putBoolean("lifetime", hasLifetime).putBoolean("yearly", hasYearly).apply()
                if (message == S.checkingPurchases) {
                    message = if (hasLifetime || hasYearly) S.purchaseRestored
                    else S.noPurchaseFound(store)
                }
            },
            onPrice = { sku, price ->
                when (sku) {
                    BillingBackend.SKU_YEARLY -> priceYearly = price
                    BillingBackend.SKU_LIFETIME -> priceLifetime = price
                }
            },
            onMessage = {
                handler.removeCallbacks(noStoreResponse)
                message = it
            },
        )
    }

    fun daysLeft(): Int {
        val elapsed = System.currentTimeMillis() - trialStart
        val left = TRIAL_DAYS - (elapsed / DAY_MS).toInt()
        return left.coerceIn(0, TRIAL_DAYS)
    }

    /** true quand l'essai est terminé et qu'aucune offre n'est active. */
    val locked: Boolean get() = requiresPurchase && !unlocked && daysLeft() == 0

    fun buyYearly() = buy(BillingBackend.SKU_YEARLY)

    fun buyLifetime() = buy(BillingBackend.SKU_LIFETIME)

    private val handler = Handler(Looper.getMainLooper())

    /** Sans réponse de la boutique (appli installée hors boutique), on l'explique au lieu de ne rien faire. */
    private val noStoreResponse = Runnable {
        if (message == null && !unlocked) message = S.storeUnavailable(store)
    }

    private fun buy(sku: String) {
        message = null
        handler.removeCallbacks(noStoreResponse)
        if (BillingBackend.NEEDS_TIMEOUT) handler.postDelayed(noStoreResponse, 6_000)
        BillingBackend.purchase(sku)
    }

    fun restore() {
        message = S.checkingPurchases
        BillingBackend.restore()
    }

    // ---------- Codes cadeaux ----------

    sealed interface GiftCheck {
        data class Valid(val state: GiftCodes.State) : GiftCheck
        data class Invalid(val reason: String) : GiftCheck
    }

    /** Vérifie un code saisi (hors ligne ; la liste des codes arrêtés est consultée si le réseau répond). */
    suspend fun checkGift(input: String): GiftCheck {
        val code = when (val p = GiftCodes.parse(input)) {
            is GiftCodes.Parse.Ok -> p.code
            is GiftCodes.Parse.WrongLength -> return GiftCheck.Invalid(S.giftWrongLength(p.chars, GiftCodes.CODE_CHARS))
            is GiftCodes.Parse.BadChar -> return GiftCheck.Invalid(S.giftBadChar(p.char))
            GiftCodes.Parse.Typo -> return GiftCheck.Invalid(S.giftTypo)
            GiftCodes.Parse.Forged -> return GiftCheck.Invalid(S.giftForged)
        }
        val now = System.currentTimeMillis()
        // Un code déjà utilisé sur cet appareil garde sa date d'activation (pas de nouveau départ).
        val usedAt = sp.getLong("gift_used_" + code.id, 0L)
        val stoppedAt = sp.getLong("gift_stopped_" + code.id, 0L).takeIf { it > 0 }
        var state = GiftCodes.State(code, if (usedAt > 0) usedAt else now, stoppedAt)
        val stopList = if (code.renewable || code.type == GiftCodes.Type.LIFETIME) fetchStopList() else null
        if (stopList != null && code.id in stopList) {
            if (usedAt == 0L) return GiftCheck.Invalid(S.giftStopped)
            state = GiftCodes.applyStopList(state, stopList, now)
        }
        if (!GiftCodes.isActive(state, now)) {
            return GiftCheck.Invalid(
                if (state.stoppedAt != null) S.giftStopped else S.giftExpired(formatDate(GiftCodes.expiry(state, now))),
            )
        }
        return GiftCheck.Valid(state)
    }

    /** Enregistre le code validé : l'appli est débloquée tout de suite. */
    fun activateGift(state: GiftCodes.State) {
        val now = System.currentTimeMillis()
        val current = gift
        // On garde le code qui va le plus loin.
        if (current != null && GiftCodes.isActive(current, now) && current.code.id != state.code.id &&
            GiftCodes.expiry(current, now) >= GiftCodes.expiry(state, now) && !GiftCodes.renewsAutomatically(state)
        ) {
            return
        }
        gift = state
        saveGift(state)
        sp.edit().putLong("stoplist_checked", now).apply()
        message = null
    }

    /** « Offert jusqu'au … » / « Offert à vie ». */
    fun giftOfferText(state: GiftCodes.State): String {
        val end = GiftCodes.expiry(state, System.currentTimeMillis())
        return if (end == Long.MAX_VALUE) S.giftOfferedLifetime else S.giftOfferedUntil(formatDate(end))
    }

    /** « Code cadeau : actif jusqu'au … » pour l'accueil, ou null si aucun code actif. */
    fun giftStatusText(): String? {
        val g = gift ?: return null
        val now = System.currentTimeMillis()
        if (!GiftCodes.isActive(g, now)) return null
        val end = GiftCodes.expiry(g, now)
        return if (end == Long.MAX_VALUE) S.giftStatusLifetime else S.giftStatus(formatDate(end))
    }

    fun formatDate(ms: Long): String =
        DateFormat.getDateInstance(DateFormat.LONG, Locale.getDefault()).format(Date(ms))

    private fun loadGift(): GiftCodes.State? {
        val raw = sp.getString("gift_code", null) ?: return null
        val code = (GiftCodes.parse(raw) as? GiftCodes.Parse.Ok)?.code ?: return null
        val activated = sp.getLong("gift_used_" + code.id, 0L).takeIf { it > 0 } ?: return null
        val stopped = sp.getLong("gift_stopped_" + code.id, 0L).takeIf { it > 0 }
        return GiftCodes.State(code, activated, stopped)
    }

    private fun saveGift(state: GiftCodes.State) {
        val editor = sp.edit()
            .putString("gift_code", state.code.normalized)
            .putLong("gift_used_" + state.code.id, state.activatedAt)
        state.stoppedAt?.let { editor.putLong("gift_stopped_" + state.code.id, it) }
        editor.apply()
    }

    /** Au plus une fois par jour, pour un code renouvelable ou à vie : la liste des codes arrêtés. */
    private fun checkStopListDaily() {
        val g = gift ?: return
        if (g.stoppedAt != null || !(g.code.renewable || g.code.type == GiftCodes.Type.LIFETIME)) return
        val now = System.currentTimeMillis()
        if (now - sp.getLong("stoplist_checked", 0L) < DAY_MS) return
        scope.launch {
            val list = fetchStopList() ?: return@launch // Sans réseau, le code reste valable.
            sp.edit().putLong("stoplist_checked", System.currentTimeMillis()).apply()
            val current = gift ?: return@launch
            val updated = GiftCodes.applyStopList(current, list, System.currentTimeMillis())
            if (updated != current) {
                gift = updated
                saveGift(updated)
            }
        }
    }

    private suspend fun fetchStopList(): Set<String>? = withContext(Dispatchers.IO) {
        runCatching {
            val client = Http.client.newBuilder().callTimeout(8, TimeUnit.SECONDS).build()
            val request = Request.Builder().url(STOP_LIST_URL).header("User-Agent", Http.USER_AGENT).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) null else GiftCodes.parseStopList(response.body?.string().orEmpty())
            }
        }.getOrNull()
    }
}
