package com.lexia.player.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.provider.Settings
import android.view.KeyEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.lexia.player.BuildConfig
import com.lexia.player.R
import com.lexia.player.i18n.S
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

/**
 * Charlie passe de temps en temps dans les menus, jamais pendant une vidéo.
 * ⏯ attrape l'os (ou la balle) ; les flèches et OK ne sont jamais prises. Se coupe dans ⚙ Réglages.
 */
object Charlie {
    private lateinit var sp: SharedPreferences

    var enabled by mutableStateOf(true)
        private set
    var paws by mutableIntStateOf(0)
        private set

    /** Écran où il ne faut pas passer (saisie d'un code…). */
    var blocked = false

    internal var race by mutableStateOf<CharlieRace?>(null)
    internal var time by mutableFloatStateOf(0f)
    internal var message by mutableStateOf<String?>(null)

    /** Qui court sur cette télé : "charlie", "loulou" (le cocker) ou "duo". Décidé par l'appli Maison ; Charlie partout ailleurs. */
    var dog by mutableStateOf("charlie")
        private set

    /** Les chiens du passage en cours, le premier devant. */
    internal var runners by mutableStateOf(listOf("charlie"))

    /** Les chiens de cette télé, pour la page des règles. */
    val pair get() = if (dog == "duo") listOf("charlie", "loulou") else listOf(dog)

    internal fun steps(name: String) = if (name == "loulou") {
        listOf(R.drawable.loulou_pas1, R.drawable.loulou_pas2, R.drawable.loulou_pas3, R.drawable.loulou_pas4)
    } else {
        listOf(R.drawable.charlie_pas1, R.drawable.charlie_pas2, R.drawable.charlie_pas3, R.drawable.charlie_pas4)
    }

    fun choose(context: Context, name: String?) {
        init(context)
        dog = name?.takeIf { it == "loulou" || it == "duo" } ?: "charlie"
        sp.edit().putString("dog", dog).apply()
    }

    fun init(context: Context) {
        sp = context.applicationContext.getSharedPreferences("lexia_charlie", Context.MODE_PRIVATE)
        dog = sp.getString("dog", "charlie") ?: "charlie"
        enabled = sp.getBoolean("walks", true)
        paws = sp.getInt("paws", 0)
    }

    fun toggle() {
        enabled = !enabled
        if (!enabled) race = null
        sp.edit().putBoolean("walks", enabled).apply()
    }

    /** true si la touche a servi au jeu. */
    fun onKey(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) return false
        val r = race ?: return false
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount > 0) return true
        val won = r.points(time)
        if (won > 0) {
            race = null
            paws += won
            sp.edit().putInt("paws", paws).apply()
            message = S.charlieWon(won)
        }
        return true
    }
}

/** L'appli Maison dit quel chien court sur cette télé. Rien d'autre n'est lu. */
class DogReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == "com.lexia.player.DOG") Charlie.choose(context, intent.getStringExtra("dog"))
    }
}

@Composable
fun CharlieLayer(allowed: Boolean) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val active = allowed && Charlie.enabled
    LaunchedEffect(active, owner) {
        if (!active) {
            Charlie.race = null
            return@LaunchedEffect
        }
        // Animations coupées dans les réglages de l'appareil : Charlie reste couché.
        if (Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                var wait = if (BuildConfig.DEBUG) 8_000L else 40_000L
                while (true) {
                    delay(wait)
                    if (!Charlie.blocked) run()
                    wait = if (BuildConfig.DEBUG) 8_000L else Random.nextLong(5 * 60_000L, 9 * 60_000L)
                }
            } finally {
                // Une vidéo s'ouvre ou l'appli est quittée : il disparaît tout de suite.
                Charlie.race = null
            }
        }
    }
    LaunchedEffect(Charlie.message) {
        if (Charlie.message != null) {
            delay(3_500)
            Charlie.message = null
        }
    }
    val race = Charlie.race
    if (race == null && Charlie.message == null) return
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = with(LocalDensity.current) { maxWidth.toPx() }
        if (race != null) {
            val frame = (Charlie.time * (if (race.seconds > 5f) 9 else 13)).toInt() % 4
            Charlie.runners.forEachIndexed { place, name -> Image(
                painterResource(Charlie.steps(name)[(frame + 2 * place) % 4]),
                contentDescription = null,
                modifier = Modifier.align(Alignment.BottomStart).padding(bottom = 6.dp).width(104.dp).height(90.dp)
                    // Sa truffe est à la position donnée par la course.
                    .graphicsLayer { translationX = race.charlie(Charlie.time) * width - size.width * (1f + 0.95f * place) },
            ) }
            Canvas(
                Modifier.align(Alignment.BottomStart).padding(bottom = 14.dp).size(width = 44.dp, height = 30.dp).graphicsLayer {
                    val t = Charlie.time
                    translationX = race.target(t) * width - (if (!race.ball && t >= race.end) size.width / 2 else 0f)
                    translationY = when {
                        race.ball -> -abs(sin(t * 7)) * 40.dp.toPx()
                        t < CharlieRace.FLIGHT -> -sin(PI.toFloat() * t / CharlieRace.FLIGHT) * 110.dp.toPx()
                        t >= race.end -> -34.dp.toPx()
                        else -> 0f
                    }
                    rotationZ = if (race.ball || t < CharlieRace.FLIGHT) t * 400 else -12f
                },
            ) {
                if (race.ball) {
                    drawCircle(Color(0xFFC6E03A), radius = size.height / 2)
                    drawCircle(Color.White, radius = size.height / 5)
                } else {
                    val r = size.height * 0.27f
                    val bone = Color(0xFFFFF3DC)
                    drawRoundRect(bone, Offset(r, size.height * 0.33f), Size(size.width - 2 * r, size.height * 0.34f), CornerRadius(r / 2))
                    for (x in listOf(r, size.width - r)) for (y in listOf(r, size.height - r)) drawCircle(bone, r, Offset(x, y))
                }
            }
        }
        val text = Charlie.message ?: race?.takeIf { Charlie.time < it.end }?.let { if (it.ball) S.charlieBall else DogName.of(S.charlieHint, Charlie.runners) }
        if (text != null) {
            Text(
                text, color = TextMain, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 112.dp)
                    .background(Color(0xF0202836), RoundedCornerShape(24.dp)).padding(horizontal = 20.dp, vertical = 9.dp),
            )
        }
    }
}

/** Un passage complet ; s'arrête si l'os est attrapé. */
private suspend fun run() {
    val race = CharlieRace.draw(Random.nextDouble())
    Charlie.time = 0f
    Charlie.message = null
    Charlie.runners = DogName.draw(Charlie.dog, Random.nextDouble())
    Charlie.race = race
    val start = withFrameNanos { it }
    while (Charlie.race === race && Charlie.time < race.end + CharlieRace.EXIT) {
        withFrameNanos { Charlie.time = (it - start) / 1_000_000_000f }
        if (Charlie.blocked) Charlie.race = null
    }
    if (Charlie.race === race) {
        Charlie.race = null
        Charlie.message = if (race.ball) S.charlieBallGone else DogName.of(S.charlieLost, Charlie.runners.take(1))
    }
}
