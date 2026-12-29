package com.lexia.player.data

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer

/** Règles du contrôle parental, sans rien d'Android : testées sur la JVM (src/test). */
object AdultRules {
    private val notAdult = Regex("""adult swim|young adults?|jeunes? adultes?""")
    private val marks = Regex("\\p{Mn}+")
    private val adult = Regex(
        """(?<![a-z])(adultes?|adults?|adultos?|adult[ie]|erwachsenen?|doros[lł]ych|xxx+|porno?|pornos?|pornographi\w*|""" +
            """eroti[ckq]\w*|erotyk\w*|erotyczn\w*|hentai|playboy|brazzers|hustler|dorcel)(?![a-z])""" +
            """|(?<!\d)18\s*(\+|ans)|\+\s*18(?!\d)|للكبار""",
    )

    /** Le nom d'une catégorie ou d'une chaîne annonce un contenu pour adultes. */
    fun isAdult(name: String): Boolean {
        val plain = (if (name.all { it.code < 128 }) name else Normalizer.normalize(name, Normalizer.Form.NFD).replace(marks, "")).lowercase()
        return adult.containsMatchIn(notAdult.replace(plain, " "))
    }

    fun key(type: ContentType, categoryId: String) = "$type:$categoryId"

    /** [locked] et [allowed] : choix faits à la main, catégorie par catégorie. */
    fun categoryHidden(type: ContentType, category: Category, locked: Set<String>, allowed: Set<String>): Boolean {
        val key = key(type, category.id)
        return key in locked || (key !in allowed && isAdult(category.name))
    }

    /** Sans code créé, rien n'est caché (1.19.1). Avec un code : caché tant qu'il n'est pas saisi. */
    fun hides(hasPin: Boolean, unlocked: Boolean): Boolean = hasPin && !unlocked

    /** Pour les films et séries, seul le fournisseur ou la catégorie compte : un titre ne prouve rien (« xXx »). */
    fun itemHidden(item: Content, hiddenCategories: Set<String>, allowed: Set<String>): Boolean =
        (if (item.variants.isEmpty()) item.categoryId in hiddenCategories else item.variants.any { it.categoryId in hiddenCategories }) ||
            (key(item.type, item.categoryId) !in allowed && (item.adult || (item.type == ContentType.LIVE && isAdult(item.name))))

    class Choices(val locked: Set<String>, val allowed: Set<String>)

    /** « Tous mes comptes » : ce qui est masqué à la main dans un compte l'est aussi ici ; un choix fait ici ([own]) l'emporte. */
    fun inherited(type: ContentType, categories: List<Category>, own: Choices, from: (String) -> Choices): Choices {
        val joined = categories.filter { it.origins.isNotEmpty() }
        if (joined.isEmpty()) return own
        val known = HashMap<String, Choices>()
        val locked = own.locked.toMutableSet()
        val allowed = own.allowed.toMutableSet()
        for (c in joined) {
            val key = key(type, c.id)
            if (key in own.locked || key in own.allowed) continue
            val choices = c.origins.map { o -> known.getOrPut(o.account) { from(o.account) } to key(type, o.id) }
            if (choices.any { (a, k) -> k in a.locked }) locked += key else if (choices.all { (a, k) -> k in a.allowed }) allowed += key
        }
        return Choices(locked, allowed)
    }

    /** Attente après [fails] codes faux : rien avant 5, puis 1, 2, 4, 8 et 15 minutes. */
    fun waitMs(fails: Int): Long = if (fails < 5) 0 else minOf(15L, 1L shl minOf(fails - 5, 4)) * 60_000L
}

/**
 * Code 18+ : sans code, tout est affiché. Dès qu'un code est créé, les contenus pour adultes sont masqués partout tant qu'il n'a pas
 * été saisi, et de nouveau dès que l'application est quittée. Gratuit pour tous.
 */
object Parental {
    const val PIN_LENGTH = 4
    private lateinit var sp: SharedPreferences
    private var started = 0

    /** Code saisi : tout est affiché jusqu'à la sortie de l'application. */
    var unlocked by mutableStateOf(false)
        private set

    fun init(context: Context) {
        if (::sp.isInitialized) return
        val app = context.applicationContext as Application
        sp = app.getSharedPreferences("lexia_parental", Context.MODE_PRIVATE)
        hasPin = sp.contains("hash")
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) { started++ }
            override fun onActivityStopped(activity: Activity) {
                if (started > 0) started--
                if (started == 0) lock()
            }
            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    /** Un code a été créé. */
    var hasPin by mutableStateOf(false)
        private set

    /** Les contenus 18+ sont cachés en ce moment. */
    val hiding: Boolean get() = AdultRules.hides(hasPin, unlocked)

    fun lock() { unlocked = false }

    private fun hash(pin: String, salt: String): String =
        MessageDigest.getInstance("SHA-256").digest("$salt:$pin".toByteArray()).joinToString("") { "%02x".format(it) }

    /** Premier code, ou nouveau code une fois l'ancien saisi. */
    fun setPin(pin: String) {
        if (hasPin && !unlocked) return
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        sp.edit().putString("salt", salt).putString("hash", hash(pin, salt)).remove("fails").remove("until").apply()
        unlocked = true // avant hasPin : rien ne se cache un instant
        hasPin = true
    }

    /** Plus de code : tout est affiché. Seulement une fois le code saisi. */
    fun removePin() {
        if (!unlocked) return
        sp.edit().remove("salt").remove("hash").remove("fails").remove("until").apply()
        hasPin = false
        unlocked = false
    }

    /** Temps d'attente restant après trop de codes faux. */
    fun remainingWait(now: Long = System.currentTimeMillis()): Long {
        val until = sp.getLong("until", 0)
        // Horloge reculée : jamais plus que l'attente prévue.
        return (until - now).coerceIn(0, AdultRules.waitMs(sp.getInt("fails", 0)))
    }

    fun tryPin(pin: String): Boolean {
        if (remainingWait() > 0) return false
        if (hash(pin, sp.getString("salt", "").orEmpty()) == sp.getString("hash", null)) {
            sp.edit().remove("fails").remove("until").apply()
            unlocked = true
            return true
        }
        val fails = sp.getInt("fails", 0) + 1
        sp.edit().putInt("fails", fails).putLong("until", System.currentTimeMillis() + AdultRules.waitMs(fails)).apply()
        return false
    }

    // ---------- Choix à la main, par compte ----------

    fun locked(account: String): Set<String> = sp.getStringSet("locked:$account", emptySet())?.toSet().orEmpty()

    fun allowed(account: String): Set<String> = sp.getStringSet("allowed:$account", emptySet())?.toSet().orEmpty()

    /** Choix valables pour ces catégories, ceux de chaque compte compris quand ils sont réunis. */
    fun choices(account: String, type: ContentType, categories: List<Category>): AdultRules.Choices =
        AdultRules.inherited(type, categories, AdultRules.Choices(locked(account), allowed(account))) { AdultRules.Choices(locked(it), allowed(it)) }

    fun toggle(account: String, type: ContentType, category: Category) {
        if (!unlocked) return
        val key = AdultRules.key(type, category.id)
        val locked = locked(account)
        val allowed = allowed(account)
        val now = choices(account, type, listOf(category))
        val hidden = AdultRules.categoryHidden(type, category, now.locked, now.allowed)
        sp.edit()
            .putStringSet("locked:$account", if (hidden) locked - key else locked + key)
            .putStringSet("allowed:$account", if (hidden) allowed + key else allowed - key)
            .apply()
    }
}

/** Enlève les contenus masqués de toutes les listes (chaînes, recherche, favoris, récents, guide). */
class ParentalProvider(private val inner: IptvProvider, private val accountId: () -> String) : IptvProvider by inner {
    private val mutex = Mutex()
    private val categoryCache = HashMap<ContentType, List<Category>>()

    suspend fun allCategories(type: ContentType): List<Category> = mutex.withLock {
        // Les comptes réunis gardent eux-mêmes leur liste : elle change quand un compte en panne revient.
        if (inner is CombinedProvider) inner.categories(type) else categoryCache[type] ?: inner.categories(type).also { categoryCache[type] = it }
    }

    private suspend fun rules(type: ContentType): Pair<Set<String>, Set<String>> {
        val all = allCategories(type)
        val c = Parental.choices(accountId(), type, all)
        return all.filter { AdultRules.categoryHidden(type, it, c.locked, c.allowed) }.mapTo(HashSet()) { it.id } to c.allowed
    }

    // Hors de l'écran (1.15.2) : lire 14 000 noms bloquait la télé plusieurs secondes, et la Fire TV fermait l'appli.
    override suspend fun categories(type: ContentType): List<Category> = withContext(Dispatchers.Default) {
        val all = allCategories(type)
        if (!Parental.hiding) return@withContext all
        val hidden = rules(type).first
        // Une catégorie dont tout le contenu est masqué disparaît aussi.
        val before = inner.items(type).flatMapTo(HashSet()) { it.categoryIds }
        val after = items(type).flatMapTo(HashSet()) { it.categoryIds }
        all.filter { it.id !in hidden && (it.id in after || it.id !in before) }
    }

    /** Dernier tri de chaque liste : refait seulement si la liste ou les choix 18+ changent. */
    private class Sorted(val all: List<Content>, val hidden: Set<String>, val allowed: Set<String>, val shown: List<Content>)
    private val sorted = java.util.concurrent.ConcurrentHashMap<ContentType, Sorted>()

    override suspend fun items(type: ContentType): List<Content> = withContext(Dispatchers.Default) {
        if (Parental.hiding) safeItems(type) else inner.items(type)
    }

    /** Sans aucun contenu 18+, code ou pas : ce qui est montré à une autre appli (Maison). */
    suspend fun safeItems(type: ContentType): List<Content> = withContext(Dispatchers.Default) {
        val all = inner.items(type)
        val (hidden, allowed) = rules(type)
        sorted[type]?.let { if (it.all === all && it.hidden == hidden && it.allowed == allowed) return@withContext it.shown }
        all.filterNot { AdultRules.itemHidden(it, hidden, allowed) }.also { sorted[type] = Sorted(all, hidden, allowed, it) }
    }
}
