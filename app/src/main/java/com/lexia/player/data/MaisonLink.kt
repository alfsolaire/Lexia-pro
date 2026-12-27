package com.lexia.player.data

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

/**
 * L'onglet « Télé » de l'appli Maison : chaînes favorites et récentes, avec leur programme.
 * Jamais d'adresse de flux : dans une playlist M3U, même l'identifiant d'une chaîne la contient, avec le mot de passe.
 */
object MaisonLink {
    const val PACKAGE = "fr.magusto.maisontv"
    /** Empreinte de la signature de Maison : aucune autre application n'obtient de réponse. */
    private const val SIGNER = "ab936ed9a40d040035f4cc31791388f770a46e4dd72a42ad99b75b17f338f3c2"
    const val ACTION = "com.lexia.player.OPEN"
    const val MAX = 24
    private const val PROGRAMMES = 6
    private const val STALE_MS = 20 * 60_000L

    data class Row(val key: String, val name: String, val logo: String?, val favorite: Boolean, val entries: List<EpgEntry>)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val busy = AtomicBoolean(false)

    fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    /** Clé transmise à Maison : ne permet pas de retrouver l'adresse. */
    fun opaque(account: String, key: String): String =
        hex(MessageDigest.getInstance("SHA-256").digest("$account|$key".toByteArray())).take(32)

    /** Logo transmis seulement en https, sans paramètre ni identifiant dans l'adresse. */
    fun safeLogo(logo: String?, secrets: List<String>): String? = logo?.takeIf { l ->
        l.startsWith("https://") && '?' !in l && '@' !in l && secrets.none { it.length > 2 && it in l }
    }

    /** Favoris d'abord (ordre de la liste), puis les dernières regardées. */
    fun choose(items: List<Content>, favorites: Set<String>, recents: List<String>): List<Pair<Content, Boolean>> {
        val wanted = favorites + recents
        val byKey = LinkedHashMap<String, Content>()
        items.forEach { val k = favoriteKey(it); if (k in wanted && k !in byKey) byKey[k] = it }
        val fav = byKey.filterKeys { it in favorites }.values.map { it to true }
        val rec = recents.filter { it !in favorites }.mapNotNull { byKey[it] }.map { it to false }
        return (fav.take(MAX - minOf(rec.size, 6)) + rec).take(MAX)
    }

    fun encode(rows: List<Row>): JSONArray = JSONArray().apply {
        rows.forEach { r ->
            put(
                JSONObject().put("k", r.key).put("n", r.name).put("l", r.logo ?: "").put("f", r.favorite)
                    .put("p", JSONArray().apply { r.entries.forEach { put(JSONObject().put("t", it.title).put("s", it.start).put("e", it.end)) } }),
            )
        }
    }

    fun installed(context: Context): Boolean = runCatching { context.packageManager.getPackageInfo(PACKAGE, 0) }.isSuccess

    /** true si l'appli qui demande est bien Maison, avec sa signature. */
    @Suppress("DEPRECATION")
    fun trusted(context: Context, caller: String?): Boolean {
        if (caller != PACKAGE) return false
        return runCatching {
            val pm = context.packageManager
            val signatures = if (Build.VERSION.SDK_INT >= 28) {
                pm.getPackageInfo(PACKAGE, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners
            } else {
                pm.getPackageInfo(PACKAGE, PackageManager.GET_SIGNATURES).signatures
            }
            signatures?.size == 1 && hex(MessageDigest.getInstance("SHA-256").digest(signatures[0].toByteArray())) == SIGNER
        }.getOrDefault(false)
    }

    private fun store(context: Context) = context.getSharedPreferences("lexia_maison", Context.MODE_PRIVATE)
    fun snapshot(context: Context): String? = store(context).getString("rows", null)
    /** Où en est la liste : none (aucun compte), wait (en préparation), error (source injoignable), ok. */
    fun state(account: Boolean, ready: Boolean, failed: Boolean): String = when {
        !account -> "none"
        failed -> "error"
        ready -> "ok"
        else -> "wait"
    }

    fun state(context: Context): String =
        state(Prefs(context).loggedIn, snapshot(context) != null, store(context).getBoolean("failed", false))

    fun uri(context: Context): Uri = Uri.parse("content://${context.packageName}.maison/channels")

    /** Prépare la liste pour Maison, en arrière-plan. Rien n'est noté pendant que les contenus 18+ sont affichés. */
    fun refresh(context: Context, force: Boolean = false) {
        val app = context.applicationContext
        if (!installed(app) || Parental.unlocked) return
        val age = System.currentTimeMillis() - store(app).getLong("at", 0)
        if (!force && age in 0 until STALE_MS) return
        if (!busy.compareAndSet(false, true)) return
        GuideCache.init(app)
        scope.launch {
            try {
                val prefs = Prefs(app)
                val account = prefs.currentAccount
                if (account == null || !Session.restore(prefs)) {
                    store(app).edit().clear().apply()
                    return@launch
                }
                val provider = Session.provider ?: return@launch
                val chosen = choose((provider as? ParentalProvider)?.safeItems(ContentType.LIVE) ?: provider.items(ContentType.LIVE), prefs.favorites(), prefs.recents(ContentType.LIVE))
                val secrets = listOf(account.config.username, account.config.password)
                val now = System.currentTimeMillis()
                val rows = chosen.map { (c, favorite) ->
                    val entries = withTimeoutOrNull(20_000) {
                        try { provider.programmes(c) } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
                    }.orEmpty().filter { it.end > now }.sortedBy { it.start }.take(PROGRAMMES)
                    Row(opaque(account.id, favoriteKey(c)), c.name, safeLogo(c.logo, secrets), favorite, entries)
                }
                if (Parental.unlocked) return@launch
                store(app).edit().putString("rows", encode(rows).toString()).remove("failed").putLong("at", now).apply()
                app.contentResolver.notifyChange(uri(app), null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Source injoignable : l'ancienne liste reste valable, Maison le dit.
                store(app).edit().putBoolean("failed", true).apply()
                app.contentResolver.notifyChange(uri(app), null)
            } finally {
                busy.set(false)
            }
        }
    }

    /** La chaîne demandée, au milieu des favorites et récentes pour pouvoir zapper. Null : elle n'existe plus ou elle est masquée. */
    suspend fun find(prefs: Prefs, key: String): Pair<List<Content>, Int>? {
        val account = prefs.currentAccount ?: return null
        val items = Session.provider?.items(ContentType.LIVE) ?: return null
        val list = choose(items, prefs.favorites(), prefs.recents(ContentType.LIVE)).map { it.first }
        val index = list.indexOfFirst { opaque(account.id, favoriteKey(it)) == key }
        if (index >= 0) return list to index
        return items.find { opaque(account.id, favoriteKey(it)) == key }?.let { listOf(it) to 0 }
    }
}

/** Ce que Maison demande d'ouvrir. */
data class MaisonRequest(val what: String, val value: String) {
    companion object {
        fun of(intent: Intent?): MaisonRequest? =
            intent?.takeIf { it.action == MaisonLink.ACTION }?.let { MaisonRequest(it.getStringExtra("what").orEmpty(), it.getStringExtra("value").orEmpty()) }
    }
}

/** Lecture seule, réservée à Maison. */
class MaisonProvider : ContentProvider() {
    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
        val c = context ?: return null
        if (!MaisonLink.trusted(c, callingPackage)) return null
        Parental.init(c)
        MaisonLink.refresh(c)
        return MatrixCursor(arrayOf("rows", "state")).apply { addRow(arrayOf(MaisonLink.snapshot(c) ?: "[]", MaisonLink.state(c))) }
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
