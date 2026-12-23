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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Version gratuite sans limite de temps, Premium offert au départ, puis abonnement annuel ou achat à vie (versions boutique), ou code cadeau. */
object Licensing {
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

    /** Code court en cours (jeton signé par le serveur), null : aucun. */
    var shortGift by mutableStateOf<ShortCodes.Token?>(null)
        private set

    private val longGiftActive: Boolean get() = gift?.let { GiftCodes.isActive(it, System.currentTimeMillis()) } == true
    private val shortGiftActive: Boolean get() = shortGift?.isActive(System.currentTimeMillis()) == true

    val giftActive: Boolean get() = longGiftActive || shortGiftActive

    val unlocked: Boolean get() = lifetime || yearly || giftActive

    /** Durée d'essai accordée à cet appareil (réglée dans la console, voir [TrialDays]). */
    var trialDays by mutableStateOf(TrialDays.DEFAULT)
        private set
    private var trialFetchedAt = 0L

    /** Options payantes, réglées dans la console (voir [PremiumPlan]). */
    var plan by mutableStateOf(PremiumPlan.DEFAULT)
        private set

    /** Écran de l'offre demandé (null : aucun). Toujours fermable. */
    var offer by mutableStateOf<Offer?>(null)
        private set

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
        trialDays = TrialDays.effective(sp.getInt("trial_days", 0))
        sp.getString("premium_plan", null)?.let { PremiumPlan.parse(200, it) }?.let { plan = it }
        gift = loadGift()
        shortGift = sp.getString("short_token", null)?.let { ShortCodes.verifyToken(it, deviceId()) }
        if (requiresPurchase) {
            checkStopListDaily()
            recheckShortDaily()
            refreshTrialDays()
        }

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

    fun daysLeft(): Int = TrialDays.left(trialStart, System.currentTimeMillis(), trialDays)

    /** Au démarrage et à l'écran de l'offre : durée offerte et options payantes. En silence, sans rien envoyer. */
    fun refreshTrialDays() {
        if (!requiresPurchase || lifetime || yearly) return
        val now = System.currentTimeMillis()
        if (now - trialFetchedAt in 0 until 60_000L) return
        trialFetchedAt = now
        scope.launch {
            val received = withContext(Dispatchers.IO) {
                runCatching {
                    val client = Http.client.newBuilder().callTimeout(8, TimeUnit.SECONDS).build()
                    val request = Request.Builder().url(TrialDays.URL).header("User-Agent", Http.USER_AGENT).build()
                    client.newCall(request).execute().use { r ->
                        val body = r.body?.string().orEmpty()
                        TrialDays.parse(r.code, body) to PremiumPlan.parse(r.code, body)
                    }
                }.getOrNull()
            } ?: return@launch
            received.first?.let {
                val days = TrialDays.merge(sp.getInt("trial_days", 0), it)
                sp.edit().putInt("trial_days", days).apply()
                trialDays = days
            }
            received.second?.let {
                sp.edit().putString("premium_plan", it.toJson()).apply()
                plan = it
            }
        }
    }

    /** true : toutes les options (achat, code cadeau, ou jours offerts en cours). */
    val premium: Boolean get() = !requiresPurchase || unlocked || daysLeft() > 0

    /** L'option est-elle utilisable ? */
    fun has(feature: Feature): Boolean = plan.allows(feature, premium)

    /** true si l'option est utilisable ; sinon ouvre l'écran de l'offre. */
    fun ask(feature: Feature): Boolean = has(feature).also { if (!it) offer = Offer.Locked(feature) }

    /** Un favori de plus ? Sinon ouvre l'écran de l'offre. */
    fun askFavorite(count: Int): Boolean =
        plan.canAddFavorite(count, premium).also { if (!it) offer = Offer.Locked(Feature.FAVORITES) }

    fun showOffer() {
        message = null
        offer = Offer.Choose
    }

    fun closeOffer() {
        if (offer == Offer.TrialEnded) sp.edit().putBoolean("trial_end_seen", true).apply()
        message = null
        offer = null
    }

    /** Annonce, une seule fois, la fin des jours offerts ; la retire si la console vient de les rallonger. */
    fun announceTrialEnd() {
        if (premium) {
            if (offer == Offer.TrialEnded) offer = null
        } else if (offer == null && !sp.getBoolean("trial_end_seen", false)) {
            offer = Offer.TrialEnded
        }
    }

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
        /** Code valide : [offer] « Offert jusqu'au … », [activate] l'enregistre (bouton Continuer). */
        data class Valid(val offer: String, val renews: Boolean, val activate: () -> Unit) : GiftCheck
        data class Invalid(val reason: String) : GiftCheck
    }

    /** Vérifie un code saisi : court (en ligne) ou long (hors ligne). */
    suspend fun checkGift(input: String): GiftCheck =
        if (ShortCodes.looksShort(input)) checkShort(input) else checkLong(input)

    /** Code court : le serveur répond par un jeton signé, vérifié ici (signature et appareil). */
    private suspend fun checkShort(input: String): GiftCheck {
        val normalized = when (val c = ShortCodes.check(input)) {
            is ShortCodes.Check.Ok -> c.normalized
            is ShortCodes.Check.WrongLength -> return GiftCheck.Invalid(S.giftWrongLength(c.chars, ShortCodes.LENGTH))
            is ShortCodes.Check.BadChar -> return GiftCheck.Invalid(S.giftBadCharShort(c.char))
        }
        val device = deviceId()
        return when (val a = ShortCodes.interpret(postShort(normalized, device), device)) {
            is ShortCodes.Answer.Granted -> {
                val token = a.token
                if (!token.isActive(System.currentTimeMillis())) return GiftCheck.Invalid(S.giftExpiredShort)
                GiftCheck.Valid(
                    offer = if (token.endMs == null) S.giftOfferedLifetime else S.giftOfferedUntil(formatDate(token.endMs)),
                    renews = token.renewable && token.endMs != null,
                    activate = { activateShort(token) },
                )
            }
            is ShortCodes.Answer.Revoked, is ShortCodes.Answer.Refused -> GiftCheck.Invalid(
                when ((a as? ShortCodes.Answer.Revoked)?.reason ?: (a as ShortCodes.Answer.Refused).reason) {
                    "inconnu" -> S.giftUnknown
                    "arrete" -> S.giftStopped
                    "expire" -> S.giftExpiredShort
                    "trop_appareils" -> S.giftTooManyDevices
                    else -> S.giftTooManyTries
                },
            )
            ShortCodes.Answer.Offline -> GiftCheck.Invalid(S.giftNoInternet)
            ShortCodes.Answer.ServerError -> GiftCheck.Invalid(S.giftServerDown)
            ShortCodes.Answer.BadToken -> GiftCheck.Invalid(S.giftBadResponse)
        }
    }

    private fun activateShort(token: ShortCodes.Token) {
        shortGift = token
        sp.edit().putString("short_token", token.raw).putLong("short_checked", System.currentTimeMillis()).apply()
        message = null
    }

    /** Code long : signature vérifiée hors ligne ; la liste des codes arrêtés est consultée si le réseau répond. */
    private suspend fun checkLong(input: String): GiftCheck {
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
        val offer = giftOfferText(state)
        return GiftCheck.Valid(offer, GiftCodes.renewsAutomatically(state)) { activateGift(state) }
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

    /** « Code cadeau : actif jusqu'au … » pour l'accueil (le code qui va le plus loin), ou null. */
    fun giftStatusText(): String? {
        val now = System.currentTimeMillis()
        val longEnd = gift?.takeIf { GiftCodes.isActive(it, now) }?.let { GiftCodes.expiry(it, now) }
        val shortEnd = shortGift?.takeIf { it.isActive(now) }?.expiry
        val end = listOfNotNull(longEnd, shortEnd).maxOrNull() ?: return null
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

    /** Identifiant aléatoire de l'appareil, créé une fois et gardé (envoyé avec les codes courts). */
    private fun deviceId(): String {
        sp.getString("appareil", null)?.let { return it }
        val random = java.security.SecureRandom()
        val chars = "abcdefghijkmnpqrstuvwxyz23456789"
        val id = buildString { repeat(24) { append(chars[random.nextInt(chars.length)]) } }
        sp.edit().putString("appareil", id).apply()
        return id
    }

    /** Une fois par jour, en silence : nouvelle fin (renouvelable) ou arrêt ; sans réseau, rien ne change. */
    private fun recheckShortDaily() {
        val token = shortGift ?: return
        val now = System.currentTimeMillis()
        if (now - sp.getLong("short_checked", 0L) < DAY_MS) return
        scope.launch {
            val response = postShort(token.code, token.device)
            if (response is ShortCodes.Response.NetworkError) return@launch
            sp.edit().putLong("short_checked", System.currentTimeMillis()).apply()
            val current = shortGift ?: return@launch
            val updated = ShortCodes.recheck(current, response)
            if (updated == null) {
                shortGift = null
                sp.edit().remove("short_token").apply()
            } else if (updated != current) {
                shortGift = updated
                sp.edit().putString("short_token", updated.raw).apply()
            }
        }
    }

    private suspend fun postShort(normalized: String, device: String): ShortCodes.Response = withContext(Dispatchers.IO) {
        try {
            val client = Http.client.newBuilder().callTimeout(15, TimeUnit.SECONDS).build()
            val body = ShortCodes.requestBody(normalized, device).toRequestBody("application/json".toMediaType())
            val request = Request.Builder().url(ShortCodes.URL).header("User-Agent", Http.USER_AGENT).post(body).build()
            client.newCall(request).execute().use { r ->
                ShortCodes.Response.Http(r.code, r.body?.string().orEmpty())
            }
        } catch (e: IOException) {
            ShortCodes.Response.NetworkError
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
