package com.lexia.player.player

import android.app.Activity
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import com.lexia.player.data.ContentType
import com.lexia.player.data.Planned
import com.lexia.player.data.PlanRules.Step
import com.lexia.player.data.Planner
import com.lexia.player.data.Session
import com.lexia.player.data.favoriteKey
import com.lexia.player.i18n.S
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/**
 * Bandeau des émissions programmées, par-dessus les menus comme par-dessus la lecture.
 * [currentKey] : chaîne à l'écran ; [watch] : la file de lecture est prête, il reste à l'ouvrir.
 */
class PlanBanner(
    private val activity: Activity,
    private val scope: CoroutineScope,
    private val currentKey: () -> String?,
    private val watch: () -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var view: TextView? = null
    private var shown: Planned? = null
    private var shownAt = 0L
    private var last = false
    private var pendingUp = 0
    private val hide = Runnable { close(drop = last) }
    private val tick = object : Runnable {
        override fun run() {
            check()
            handler.postDelayed(this, 2000)
        }
    }

    fun start() {
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    fun stop() {
        handler.removeCallbacks(tick)
        close(drop = false)
    }

    private fun check() {
        val now = System.currentTimeMillis()
        for (p in Planner.mine()) {
            val already = currentKey() == p.channelKey
            when (Planner.step(p, now)) {
                Step.WAIT -> Unit
                Step.OVER -> Planner.remove(p)
                Step.SOON -> if (already) Planner.markSoon(p) else if (shown == null) {
                    Planner.markSoon(p)
                    show(p, final = false)
                }
                Step.SWITCH -> if (already) Planner.remove(p) else open(p)
                Step.NOW -> if (already) Planner.remove(p) else if (shown == null) show(p, final = true)
            }
        }
    }

    private fun show(p: Planned, final: Boolean) {
        val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(p.start))
        val head = if (final) S.planNow else if (p.tune) S.planTuneAt(time) else S.planSoon(time)
        val v = view ?: TextView(activity).apply {
            setTextColor(Color.WHITE)
            textSize = 19f
            setLineSpacing(0f, 1.2f)
            setPadding(40, 26, 40, 26)
            setBackgroundColor(0xF0134A73.toInt())
            isFocusable = false
            maxWidth = (560 * resources.displayMetrics.density).toInt()
            setOnClickListener { shown?.let { open(it) } }
            activity.addContentView(
                this,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END)
                    .apply { topMargin = 40; rightMargin = 56 },
            )
            view = this
        }
        v.text = "⏰  $head\n${p.title}  ·  ${p.channel}\n${S.planKeys}"
        v.visibility = View.VISIBLE
        shown = p
        last = final
        shownAt = SystemClock.elapsedRealtime()
        handler.removeCallbacks(hide)
        handler.postDelayed(hide, SHOW_MS)
    }

    private fun close(drop: Boolean) {
        handler.removeCallbacks(hide)
        view?.visibility = View.GONE
        val p = shown
        shown = null
        if (drop && p != null) Planner.remove(p)
    }

    private fun open(p: Planned) {
        close(drop = false)
        Planner.remove(p)
        scope.launch {
            val channels = try {
                Session.provider?.items(ContentType.LIVE).orEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            val index = channels.indexOfFirst { favoriteKey(it) == p.channelKey }
            if (index >= 0) {
                PlayQueue.set(channels, index)
                watch()
            }
        }
    }

    /** OK : regarder ; Retour : ignorer. Les autres touches gardent leur rôle. */
    fun onKey(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_UP && event.keyCode == pendingUp) {
            pendingUp = 0
            return true
        }
        val p = shown ?: return false
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount > 0) return false
        val ok = event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER
        if (!ok && event.keyCode != KeyEvent.KEYCODE_BACK) return false
        // Un appui déjà lancé quand le bandeau arrive n'était pas pour lui.
        if (SystemClock.elapsedRealtime() - shownAt < GRACE_MS) return false
        pendingUp = event.keyCode
        if (ok) open(p) else close(drop = true)
        return true
    }

    private companion object {
        const val SHOW_MS = 20_000L
        const val GRACE_MS = 900L
    }
}
