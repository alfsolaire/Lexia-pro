package com.lexia.player.player

import android.content.Context
import android.graphics.Color
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.lexia.player.i18n.S
import java.util.Locale

/** Pistes de sous-titres proposées, et leur nom. Rien d'Android ici : testé sur la JVM (src/test). */
object SubtitleTracks {
    /** Lisibles par l'appareil, et vraiment annoncées par le flux (voir [TrackInfo.declared]). */
    fun choices(text: List<TrackInfo>): List<TrackInfo> = text.filter { it.supported && it.declared }

    /** « Français  ·  Complets », « Anglais  (forcés) », ou « Sous-titres 2 » si le flux ne dit rien. */
    fun name(track: TrackInfo, position: Int, device: Locale, generic: String, forced: String, described: String): String {
        val code = track.language?.takeIf { it.isNotBlank() && it != "und" }
        val language = code?.let { Locale.forLanguageTag(it).getDisplayLanguage(device) }?.takeIf { it.isNotBlank() }
            ?.replaceFirstChar { it.titlecase(device) }
        val label = track.label?.trim()?.takeIf { it.isNotEmpty() && !it.equals(language, ignoreCase = true) && !it.equals(code, ignoreCase = true) }
        val name = listOfNotNull(language, label).joinToString("  ·  ").ifEmpty { "$generic $position" }
        val notes = listOfNotNull(
            forced.takeIf { track.forced && !RewindSubtitles.FORCED.containsMatchIn(label.orEmpty()) },
            described.takeIf { track.described && !RewindSubtitles.DESCRIBED.containsMatchIn(label.orEmpty()) },
        )
        return if (notes.isEmpty()) name else "$name  (${notes.joinToString(", ")})"
    }
}

/** Liste des sous-titres par-dessus la vidéo : « sans », puis une ligne par piste. ▲ ▼ pour choisir, OK pour valider, Retour pour fermer. */
class SubtitleMenu(private val context: Context, private val onPick: (TrackInfo?, String) -> Unit) {
    private val density = context.resources.displayMetrics.density
    private val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    val view: View = ScrollView(context).apply {
        setBackgroundColor(0xF0101722.toInt())
        setPadding(dp(12), dp(12), dp(12), dp(12))
        isFocusable = false
        visibility = View.GONE
        addView(rows, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    private var choices: List<Pair<TrackInfo?, String>> = emptyList()
    private var at = 0

    val open: Boolean get() = view.visibility == View.VISIBLE

    fun show(tracks: List<TrackInfo>) {
        choices = listOf<Pair<TrackInfo?, String>>(null to S.subtitlesOff) + tracks.mapIndexed { i, t ->
            t to SubtitleTracks.name(t, i + 1, Locale.getDefault(), S.subtitles, S.subtitlesForced, S.subtitlesSdh)
        }
        val current = choices.indexOfFirst { it.first?.selected == true }.coerceAtLeast(0)
        rows.removeAllViews()
        rows.addView(row("💬  " + S.subtitles).apply { setTextColor(0xFF9AA4B5.toInt()) })
        choices.forEachIndexed { i, (track, name) ->
            rows.addView(row((if (i == current) "✓  " else "     ") + name).apply {
                isClickable = true
                isFocusable = false
                setOnClickListener { hide(); onPick(track, name) }
            })
        }
        view.visibility = View.VISIBLE
        select(current)
    }

    fun hide() {
        view.visibility = View.GONE
    }

    /** true : touche prise par la liste. */
    fun onKey(event: KeyEvent): Boolean {
        if (!open) return false
        val down = event.action == KeyEvent.ACTION_DOWN
        when (event.keyCode) {
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_CAPTIONS -> if (!down) hide()
            KeyEvent.KEYCODE_DPAD_UP -> if (down) select(at - 1)
            KeyEvent.KEYCODE_DPAD_DOWN -> if (down) select(at + 1)
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> Unit
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (down && event.repeatCount == 0) rows.getChildAt(at + 1)?.performClick()
            else -> return false
        }
        return true
    }

    private fun select(index: Int) {
        at = index.coerceIn(0, choices.lastIndex)
        for (i in choices.indices) rows.getChildAt(i + 1).setBackgroundColor(if (i == at) 0xFF2E9BFF.toInt() else Color.TRANSPARENT)
        val row = rows.getChildAt(at + 1)
        row.post { row.requestRectangleOnScreen(android.graphics.Rect(0, 0, row.width, row.height)) }
    }

    private fun row(text: String) = TextView(context).apply {
        this.text = text
        textSize = 18f
        maxLines = 1
        setTextColor(Color.WHITE)
        setPadding(dp(16), dp(9), dp(16), dp(9))
    }

    private fun dp(value: Int) = (value * density).toInt()
}
