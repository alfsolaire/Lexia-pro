package com.lexia.player.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/** Émission programmée depuis le guide. La chaîne est gardée par sa clé, jamais par son adresse (elle contient le mot de passe). */
data class Planned(
    val account: String,
    val channelKey: String,
    val channel: String,
    val title: String,
    val start: Long,
    val end: Long,
    /** true : la chaîne se met toute seule à l'heure ; false : on prévient seulement. */
    val tune: Boolean,
) {
    val id: String get() = "$account|$channelKey|$start"
}

/** Quand prévenir et quand changer de chaîne, sans rien d'Android : testé sur la JVM. */
object PlanRules {
    const val BEFORE_MS = 2 * 60_000L
    /** Au-delà, on propose au lieu de changer de chaîne d'office. */
    const val TUNE_LATE_MS = 60_000L

    enum class Step { WAIT, SOON, SWITCH, NOW, OVER }

    fun step(p: Planned, now: Long, soonShown: Boolean): Step = when {
        now >= p.end -> Step.OVER
        now >= p.start -> if (p.tune && now - p.start <= TUNE_LATE_MS) Step.SWITCH else Step.NOW
        now >= p.start - BEFORE_MS && !soonShown -> Step.SOON
        else -> Step.WAIT
    }

    /** Ajoute ou remplace, dans l'ordre des heures. */
    fun put(list: List<Planned>, p: Planned): List<Planned> = (list.filter { it.id != p.id } + p).sortedBy { it.start }
}

/** Programmes choisis dans le guide, gardés après la fermeture de l'application. */
object Planner {
    private lateinit var sp: SharedPreferences
    private lateinit var prefs: Prefs
    private val soonShown = HashSet<String>()

    var all by mutableStateOf<List<Planned>>(emptyList())
        private set

    fun init(context: Context) {
        if (::sp.isInitialized) return
        prefs = Prefs(context.applicationContext)
        sp = context.applicationContext.getSharedPreferences("lexia_planner", Context.MODE_PRIVATE)
        val array = runCatching { JSONArray(sp.getString("list", "[]")) }.getOrDefault(JSONArray())
        all = (0 until array.length()).mapNotNull { array.optJSONObject(it) }.map {
            Planned(
                it.optString("account"), it.optString("key"), it.optString("channel"), it.optString("title"),
                it.optLong("start"), it.optLong("end"), it.optBoolean("tune"),
            )
        }.filter { it.end > System.currentTimeMillis() }
    }

    val account: String get() = prefs.currentAccount?.id.orEmpty()

    /** Programmes du compte ouvert. */
    fun mine(): List<Planned> = account.let { id -> all.filter { it.account == id } }

    fun find(channelKey: String, start: Long): Planned? = account.let { id -> all.find { it.account == id && it.channelKey == channelKey && it.start == start } }

    fun put(p: Planned) {
        soonShown.remove(p.id)
        save(PlanRules.put(all, p))
    }

    fun remove(p: Planned) = save(all.filter { it.id != p.id })

    fun step(p: Planned, now: Long) = PlanRules.step(p, now, p.id in soonShown)

    fun markSoon(p: Planned) { soonShown += p.id }

    private fun save(list: List<Planned>) {
        all = list
        val array = JSONArray()
        list.forEach {
            array.put(
                JSONObject().put("account", it.account).put("key", it.channelKey).put("channel", it.channel).put("title", it.title)
                    .put("start", it.start).put("end", it.end).put("tune", it.tune),
            )
        }
        sp.edit().putString("list", array.toString()).apply()
    }
}
