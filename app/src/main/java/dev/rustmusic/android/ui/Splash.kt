package dev.rustmusic.android.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import dev.rustmusic.android.ui.components.LocalBrandSpot
import dev.rustmusic.android.ui.components.RustMusicIcon
import dev.rustmusic.android.ui.components.RustMusicWordmark
import dev.rustmusic.android.ui.components.VinylDisc
import dev.rustmusic.android.ui.components.vinylLabel
import dev.rustmusic.android.ui.theme.NightInk
import dev.rustmusic.android.ui.theme.Rm
import dev.rustmusic.android.ui.theme.SoftWhite
import kotlin.math.max

/** Fond du splash : le même que celui du splash système (@color/background), pour un passage sans saut. */
private val SplashBackground = NightInk

/** Arrivée douce (le geste se pose) et glissé (départ et arrivée adoucis, pour l'envol). */
private val Settle = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
private val Glide = CubicBezierEasing(0.65f, 0f, 0.25f, 1f)

// Chronologie, en millisecondes depuis l'apparition
private const val PulseFrom = 220f
private const val PulseTop = 440f
private const val PulseTo = 770f
private const val PairFrom = 550f // le disque sort de derrière l'icône
private const val PairTo = 1320f
private const val RevealFrom = 1430f // le disque roule et dévoile le nom
private const val RevealTo = 2530f
private const val LockFrom = 1650f // l'icône se range à gauche du nom
private const val LockTo = 2420f
private const val FlightFrom = 2640f // le logo s'envole vers la barre de l'accueil
private const val FlightTo = 3410f
private const val FadeTo = 3300f // le fond s'efface de RevealTo à FadeTo
private const val SpinPeriod = 1600f

private val IconSize = 92.dp
private val VinylSize = 88.dp
private val PairIcon = (-22).dp // décalages qui recentrent le couple icône + disque
private val PairVinyl = 28.dp
private val LockGap = 18.dp
private val VinylLead = 32.dp // le disque roule juste devant le bord du dévoilement
private val WordSize = 40.sp

/** Avancement de [t] entre [from] et [to], de 0 à 1, adouci par [easing]. */
private fun span(t: Float, from: Float, to: Float, easing: Easing = Settle) =
    easing.transform(((t - from) / (to - from)).coerceIn(0f, 1f))

/** Où le logo et le nom se posent dans la barre de l'accueil, rapportés au centre du splash. */
private class Landing(val icon: Rect, val word: Rect)

/**
 * Splash animé au démarrage, posé par-dessus l'application. Il reprend l'icône du splash système
 * à la même place (centre de l'écran) : petite pulsation, un vinyle sort de derrière l'icône en
 * tournant, puis roule vers la droite en dévoilant « RustMusic » pendant que l'icône se range à
 * gauche. Le logo s'envole ensuite se poser à sa place dans la barre de l'accueil
 * ([LocalBrandSpot]) pendant que le fond s'efface ; sans accueil à l'écran (connexion), le splash
 * s'efface en s'agrandissant à peine. Tant que son fond est opaque, l'application dessous n'a pas
 * besoin d'être dessinée : [onUncover] signale le moment où il commence à s'effacer.
 */
@Composable
fun SplashOverlay(onUncover: () -> Unit, onFinished: () -> Unit) {
    val uncover by rememberUpdatedState(onUncover)
    val finished by rememberUpdatedState(onFinished)
    val accent = Rm.colors.accent
    val label = Rm.colors.label
    val spot = LocalBrandSpot.current
    val clock = remember { Animatable(0f) }
    val exit = remember { Animatable(0f) }
    var landing by remember { mutableStateOf<Landing?>(null) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var box by remember { mutableStateOf(IntSize.Zero) }
    var wordWidth by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        clock.animateTo(RevealTo, tween(RevealTo.toInt(), easing = LinearEasing))
        // Le fond va s'effacer : l'application dessous doit de nouveau se dessiner
        uncover()
        val icon = spot.icon
        val word = spot.word
        if (icon != null && word != null) {
            // Cibles rapportées au centre du splash, d'où partent l'icône et le nom
            val center = origin + Offset(box.width / 2f, box.height / 2f)
            landing = Landing(icon.translate(-center), word.translate(-center))
            clock.animateTo(FlightTo, tween((FlightTo - RevealTo).toInt(), easing = LinearEasing))
        } else {
            exit.animateTo(1f, tween(380, easing = FastOutSlowInEasing))
        }
        finished()
    }

    // Géométrie du nom posé à droite de l'icône (centre du splash = 0)
    fun GraphicsLayerScope.lockIconX() = -(IconSize.toPx() + LockGap.toPx() + wordWidth) / 2f + IconSize.toPx() / 2f
    fun GraphicsLayerScope.wordLeft() = lockIconX() + IconSize.toPx() / 2f + LockGap.toPx()
    /** Bord du dévoilement, depuis la gauche du nom : de -½ à 1½ largeur, adouci sur 0,3 largeur. */
    fun revealEdge(t: Float) = (-0.5f + 2f * span(t, RevealFrom, RevealTo, LinearEasing)) * wordWidth

    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { origin = it.positionInRoot() }
            .onSizeChanged { box = it }
            .graphicsLayer {
                alpha = 1f - exit.value
                val grow = 1f + 0.04f * exit.value
                scaleX = grow
                scaleY = grow
            }
            .drawBehind { drawRect(SplashBackground, alpha = 1f - span(clock.value, RevealTo, FadeTo)) }
            // Absorbe les touches tant que le splash est visible
            .clickable(remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center,
    ) {
        // Le nom, dévoilé de gauche à droite par un masque au bord doux
        RustMusicWordmark(
            fontSize = WordSize,
            color = { lerp(SoftWhite, label, span(clock.value, FlightFrom, FlightTo, Glide)) },
            modifier = Modifier
                .onSizeChanged { wordWidth = it.width.toFloat() }
                .graphicsLayer {
                    compositingStrategy = CompositingStrategy.Offscreen
                    transformOrigin = TransformOrigin(0f, 0.5f)
                    // Posé centré : sa gauche est à -largeur/2
                    var left = wordLeft()
                    var y = 0f
                    var scale = 1f
                    landing?.let { l ->
                        val f = span(clock.value, FlightFrom, FlightTo, Glide)
                        left = lerp(left, l.word.left, f)
                        y = lerp(0f, l.word.center.y, f)
                        if (wordWidth > 0f) scale = lerp(1f, l.word.width / wordWidth, f)
                    }
                    translationX = left + size.width / 2f
                    translationY = y
                    scaleX = scale
                    scaleY = scale
                }
                .drawWithContent {
                    drawContent()
                    val edge = revealEdge(clock.value)
                    val soft = 0.15f * size.width
                    drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), edge - soft, edge + soft), blendMode = BlendMode.DstIn)
                },
        )

        // Le vinyle : sort de derrière l'icône, puis roule devant le bord du dévoilement et s'efface
        VinylDisc(
            VinylSize,
            hole = 3.dp,
            modifier = Modifier.graphicsLayer {
                val t = clock.value
                val parked = PairVinyl.toPx() * span(t, PairFrom, PairTo)
                val edge = wordLeft() + revealEdge(t)
                translationX = max(parked, edge + VinylLead.toPx())
                alpha = if (wordWidth > 0f) 1f - ((revealEdge(t) - 0.9f * wordWidth) / (0.25f * wordWidth)).coerceIn(0f, 1f) else 1f
            },
        ) { m ->
            Box(
                m
                    .graphicsLayer { rotationZ = clock.value * 360f / SpinPeriod }
                    .background(vinylLabel(accent))
                    // Un repère clair sur l'étiquette, pour voir le disque tourner
                    .drawBehind {
                        drawRoundRect(
                            Color.White.copy(alpha = 0.6f),
                            topLeft = Offset(size.width / 2f - 1.dp.toPx(), 2.dp.toPx()),
                            size = Size(2.dp.toPx(), 7.dp.toPx()),
                            cornerRadius = CornerRadius(1.dp.toPx()),
                        )
                    },
            )
        }

        // L'icône, au-dessus du disque
        RustMusicIcon(
            IconSize,
            rim = false,
            modifier = Modifier.graphicsLayer {
                val t = clock.value
                val pair = span(t, PairFrom, PairTo)
                val lock = span(t, LockFrom, LockTo)
                var x = PairIcon.toPx() * pair + (lockIconX() - PairIcon.toPx()) * lock
                var y = 0f
                var scale = 1f + 0.05f * (span(t, PulseFrom, PulseTop) - span(t, PulseTop, PulseTo))
                var shadow = 1f
                landing?.let { l ->
                    val f = span(t, FlightFrom, FlightTo, Glide)
                    x = lerp(x, l.icon.center.x, f)
                    y = lerp(0f, l.icon.center.y, f)
                    scale = lerp(scale, l.icon.width / IconSize.toPx(), f)
                    shadow = 1f - f
                }
                translationX = x
                translationY = y
                scaleX = scale
                scaleY = scale
                // Une ombre qui détache l'icône du disque, éteinte à l'atterrissage
                shape = RoundedCornerShape(IconSize * (112f / 512f))
                shadowElevation = 14.dp.toPx() * shadow
            },
        )
    }
}
