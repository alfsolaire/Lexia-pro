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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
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
import kotlin.math.max
import kotlin.math.min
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
    /** Les chiens qui nous regardent derrière la vitre, et leur place (0 à 1). */
    internal var watching by mutableStateOf<List<String>?>(null)
    internal var place = 0.5f

    internal var message by mutableStateOf<String?>(null)

    /** Qui court sur cette télé : "charlie", "loulou" (le cocker) ou "duo". Décidé par l'appli Maison ; Charlie partout ailleurs. */
    var dog by mutableStateOf("charlie")
        private set

    internal var hurry = false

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
        if (!enabled) {
            race = null
            watching = null
        }
        sp.edit().putBoolean("walks", enabled).apply()
    }

    /** true si la touche a servi au jeu. */
    fun onKey(event: KeyEvent): Boolean {
        // Quelqu'un prend la télécommande : le chien qui regardait se baisse.
        if (event.action == KeyEvent.ACTION_DOWN && watching != null && time in 2.5f..Regard.DEPART) hurry = true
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
            Charlie.watching = null
            return@LaunchedEffect
        }
        // Animations coupées dans les réglages de l'appareil : Charlie reste couché.
        if (Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                var wait = if (BuildConfig.DEBUG) 8_000L else 40_000L
                while (true) {
                    delay(wait)
                    // Deux fois sur cinq, le chien nous regarde au lieu de courir (jamais avec Charlie seul).
                    if (!Charlie.blocked) if (Charlie.dog != "charlie" && Random.nextFloat() < (if (BuildConfig.DEBUG) 0.9f else 0.4f)) watch() else run()
                    wait = if (BuildConfig.DEBUG) 8_000L else Random.nextLong(5 * 60_000L, 9 * 60_000L)
                }
            } finally {
                // Une vidéo s'ouvre ou l'appli est quittée : il disparaît tout de suite.
                Charlie.race = null
                Charlie.watching = null
            }
        }
    }
    LaunchedEffect(Charlie.message) {
        if (Charlie.message != null) {
            delay(3_500)
            Charlie.message = null
        }
    }
    Charlie.watching?.let { ChiensQuiRegardent(it, Charlie.place, Charlie.time) }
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

/** Deux coups de langue sur la vitre : la trace mouillée d'abord, la langue par-dessus. */
private fun DrawScope.lechouille(t: Float, bouche: Offset) {
    val l = size.width
    fun bout(k: Int, s: Float) = Offset(bouche.x + l * (if (k == 0) -0.10f else 0.12f) * s, bouche.y + l * (0.05f - 0.33f * s))
    for (k in 0..1) {
        val s = Regard.trace(t, k)
        if (s <= 0f) continue
        val m = Regard.mouille(t); val de = bout(k, 0.15f); val a = bout(k, 0.15f + 0.85f * s)
        drawLine(Color.White.copy(alpha = 0.17f * m), de, a, l * 0.18f, StrokeCap.Round)
        for (c in listOf(-0.075f, 0.075f)) drawLine(Color.White.copy(alpha = 0.32f * m), de + Offset(l * c, 0f), a + Offset(l * c * 0.8f, 0f), l * 0.008f, StrokeCap.Round)
        // une goutte coule
        val g = ((t - Regard.COUPS[k] - 0.8f) / 3f).coerceIn(0f, 1f); val d = bout(k, 0.55f) + Offset(l * (if (k == 0) -0.05f else 0.05f), l * 0.42f * g * g)
        if (g > 0f) { drawLine(Color.White.copy(alpha = 0.22f * m), bout(k, 0.55f) + Offset(l * (if (k == 0) -0.05f else 0.05f), 0f), d, l * 0.01f, StrokeCap.Round); drawCircle(Color.White.copy(alpha = 0.5f * m), l * 0.013f, d) }
    }
    for (k in 0..1) {
        val s = Regard.langue(t, k) ?: continue
        val b = bout(k, s); if (b.y > bouche.y - l * 0.05f) continue; val e = l * (0.06f + 0.035f * s); val r = l * 0.062f
        val forme = Path().apply {
            moveTo(bouche.x - r, bouche.y); cubicTo(bouche.x - r, (bouche.y + b.y) / 2, b.x - e, (bouche.y + b.y) / 2, b.x - e, b.y)
            cubicTo(b.x - e, b.y - e * 1.35f, b.x + e, b.y - e * 1.35f, b.x + e, b.y)
            cubicTo(b.x + e, (bouche.y + b.y) / 2, bouche.x + r, (bouche.y + b.y) / 2, bouche.x + r, bouche.y)
            cubicTo(bouche.x + r * 0.7f, bouche.y + r * 0.5f, bouche.x - r * 0.7f, bouche.y + r * 0.5f, bouche.x - r, bouche.y); close()
        }
        drawPath(forme, Brush.verticalGradient(listOf(Color(0xFFFF9DB0), Color(0xFFE8708A)), min(b.y, bouche.y) - e, max(b.y, bouche.y)))
        drawPath(forme, Color(0xFF8E3348), style = Stroke(l * 0.005f))
        drawLine(Color(0x99B84A64), bouche, Offset(b.x, b.y + e * 0.1f), l * 0.009f, StrokeCap.Round)
    }
}

/** Les chiens derrière la vitre. Seulement sur les télés où Loulou est choisi. */
@Composable
private fun ChiensQuiRegardent(chiens: List<String>, place: Float, t: Float) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val l = maxWidth
        chiens.forEachIndexed { i, nom ->
            val u = t - 0.35f * i
            val loulou = nom == "loulou"
            val large = if (loulou) 290.dp else 335.dp
            val x = if (chiens.size > 1) (if (i == 0) 0.3f else 0.68f) else place
            Box(Modifier.align(Alignment.BottomStart).offset(x = l * x - large / 2).width(large).aspectRatio(if (loulou) 600f / 572f else 700f / 652f)) {
                val images = listOf(if (loulou) R.drawable.loulou_regard else R.drawable.charlie_regard, if (loulou) R.drawable.loulou_clin else R.drawable.charlie_clin)
                images.forEachIndexed { k, r ->
                    Image(painterResource(r), null, Modifier.fillMaxSize().graphicsLayer {
                        transformOrigin = TransformOrigin(0.5f, 1f)
                        val z = Regard.taille(u)
                        scaleX = z; scaleY = z
                        rotationZ = Regard.penche(u) * (if (i == 0) 1f else -1f)
                        translationY = size.height * (0.06f + 1.05f * Regard.cache(u))
                        alpha = if (u > 0f && u < 9.5f && Regard.yeuxFermes(u) == (k == 1)) 1f else 0f
                    })
                }
                Canvas(Modifier.fillMaxSize()) {
                    val a = Regard.buee(u)
                    if (a > 0f) {
                        val c = Offset(size.width * 0.52f, size.height * (if (loulou) 0.5f else 0.36f)); val r = size.width * 0.27f
                        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = a), Color.White.copy(alpha = a * 0.6f), Color.Transparent), c, r), r, c)
                    }
                    lechouille(u, Offset(size.width * (if (loulou) 0.52f else 0.49f), size.height * (1f - (1f - (if (loulou) 0.645f else 0.45f)) * 1.12f + 0.06f)))
                }
            }
        }
    }
}

private suspend fun watch() {
    Charlie.time = 0f
    Charlie.hurry = false
    Charlie.message = null
    Charlie.place = 0.2f + 0.6f * Random.nextFloat()
    Charlie.watching = DogName.draw(Charlie.dog, Random.nextDouble())
    var last = withFrameNanos { it }
    while (Charlie.watching != null && Charlie.time < Regard.FIN + 0.4f) {
        withFrameNanos {
            Charlie.time += (it - last) / 1_000_000_000f
            last = it
        }
        if (Charlie.hurry) {
            Charlie.hurry = false
            Charlie.time = Regard.DEPART
        }
        if (Charlie.blocked) Charlie.watching = null
    }
    Charlie.watching = null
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
