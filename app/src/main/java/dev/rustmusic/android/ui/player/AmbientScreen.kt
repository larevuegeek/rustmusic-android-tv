package dev.rustmusic.android.ui.player

import android.text.format.DateFormat
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.State
import androidx.compose.foundation.Canvas
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.rustmusic.android.R
import dev.rustmusic.android.app
import dev.rustmusic.android.ui.components.BlurredArtwork
import dev.rustmusic.android.ui.theme.Rm
import dev.rustmusic.android.ui.theme.SoftWhite
import dev.rustmusic.android.ui.tv.SleeveWithVinyl
import dev.rustmusic.android.ui.tv.mono
import dev.rustmusic.android.ui.tv.sora
import dev.rustmusic.android.ui.tv.titleStyle
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * La veille musicale : quand la télécommande reste posée pendant la lecture, la pochette
 * floutée dérive lentement en grand, le vinyle tourne, l'heure s'affiche. Une touche ramène
 * l'écran d'avant.
 */
@Composable
fun AmbientScreen() {
    val context = LocalContext.current
    val app = context.app
    val state by app.player.state.collectAsStateWithLifecycle()
    val track = state.current ?: return

    val drift = rememberInfiniteTransition(label = "drift")
    val phase by drift.animateFloat(0f, 1f, infiniteRepeatable(tween(40_000, easing = LinearEasing), RepeatMode.Reverse), label = "phase")
    val spin by drift.animateFloat(0f, 360f, infiniteRepeatable(tween(3600, easing = LinearEasing)), label = "spin")
    // Bouge l'ensemble de quelques points chaque minute, contre le marquage des écrans OLED.
    // L'heure s'affiche à la minute : on attend la minute suivante, pas chaque seconde
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000 - now % 60_000 + 50); now = System.currentTimeMillis() } }
    val shift = ((now / 60_000) % 5).toInt()

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        BlurredArtwork(
            track.thumbnailPath, track.album ?: track.title, 80.dp,
            Modifier.fillMaxSize().graphicsLayer {
                val s = 1.25f + 0.1f * phase
                scaleX = s; scaleY = s
                translationX = -60f * phase * density
                translationY = 30f * phase * density
                alpha = 0.75f
            },
        )
        Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.15f), Color.Black.copy(alpha = 0.65f)))))

        Column(Modifier.align(Alignment.TopEnd).padding(top = 40.dp + shift.dp, end = 56.dp - shift.dp), horizontalAlignment = Alignment.End) {
            // Au format du téléviseur : sa langue, et son réglage 12 h / 24 h pour l'heure
            Text(DateFormat.getTimeFormat(context).format(Date(now)), color = SoftWhite, style = mono(34.sp))
            val locale = Locale.getDefault()
            Text(SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale).format(Date(now)), color = SoftWhite.copy(alpha = 0.6f), style = sora(12.sp))
        }

        Row(Modifier.align(Alignment.BottomStart).padding(start = 56.dp + shift.dp, bottom = 56.dp + shift.dp), verticalAlignment = Alignment.Bottom) {
            SleeveWithVinyl(track.thumbnailPath, track.album ?: track.title, 180.dp, spin = { spin })
            Column(Modifier.padding(start = 30.dp, bottom = 6.dp)) {
                Bars(state.isPlaying)
                Spacer(Modifier.height(10.dp))
                Text(track.title, Modifier.width(420.dp), color = SoftWhite, style = titleStyle(36.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(track.artist, track.album).joinToString(" · "), Modifier.padding(top = 6.dp).width(420.dp),
                    color = SoftWhite.copy(alpha = 0.85f), style = sora(16.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                AmbientProgress(state.durationMs)
            }
        }

        Text(
            stringResource(R.string.ambient_press_to_return), Modifier.align(Alignment.BottomEnd).padding(end = 56.dp, bottom = 56.dp),
            color = SoftWhite.copy(alpha = 0.45f), style = sora(11.5.sp),
        )
    }
}

/** La progression du morceau : elle seule suit la position, lue au moment du dessin. */
@Composable
private fun AmbientProgress(durationMs: Long) {
    val app = LocalContext.current.app
    val position = app.player.position.collectAsStateWithLifecycle()
    val bar = SoftWhite.copy(alpha = 0.9f)
    Box(
        Modifier.padding(top = 14.dp).width(280.dp).height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.18f)).drawBehind {
            val fraction = if (durationMs > 0) (position.value.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
            drawRect(bar, size = size.copy(width = size.width * fraction))
        },
    )
}

private val BarRest = floatArrayOf(9f, 14f, 6f, 11f)
private val BarPeriod = intArrayOf(900, 700, 1100, 800)

/** L'égaliseur animé, à l'arrêt quand la lecture l'est. Les hauteurs sont lues au dessin : aucune recomposition par image. */
@Composable
fun Bars(playing: Boolean, modifier: Modifier = Modifier, color: Color = Rm.colors.accent) {
    val sizes: List<State<Float>> = if (playing) {
        val t = rememberInfiniteTransition(label = "bars")
        BarPeriod.map { period -> t.animateFloat(0.35f, 1f, infiniteRepeatable(tween(period), RepeatMode.Reverse), label = "bar") }
    } else remember { BarRest.map { mutableFloatStateOf(it / 14f) } }
    Canvas(modifier.size(width = 21.dp, height = 14.dp)) {
        val w = 3.dp.toPx()
        val gap = 3.dp.toPx()
        val radius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx())
        sizes.forEachIndexed { i, v ->
            val h = (v.value * 14f).dp.toPx()
            drawRoundRect(color, topLeft = androidx.compose.ui.geometry.Offset(i * (w + gap), size.height - h), size = androidx.compose.ui.geometry.Size(w, h), cornerRadius = radius)
        }
    }
}
