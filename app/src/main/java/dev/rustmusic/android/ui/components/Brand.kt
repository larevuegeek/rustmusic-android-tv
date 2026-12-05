package dev.rustmusic.android.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.rustmusic.android.R
import dev.rustmusic.android.ui.theme.BrandFamily
import dev.rustmusic.android.ui.theme.Emerald
import dev.rustmusic.android.ui.theme.Rm

/** Reflets de l'arête, en tour d'horloge depuis 3 h : reflet en haut, un peu vers la gauche (252°), rappel en face (72°). */
private val GlassRim = arrayOf(
    0f to Color.White.copy(alpha = 0.04f),
    0.10f to Color.White.copy(alpha = 0.04f),
    0.20f to Color.White.copy(alpha = 0.12f),
    0.30f to Color.White.copy(alpha = 0.04f),
    0.58f to Color.White.copy(alpha = 0.04f),
    0.70f to Color.White.copy(alpha = 0.26f),
    0.82f to Color.White.copy(alpha = 0.04f),
    1f to Color.White.copy(alpha = 0.04f),
)

/**
 * L'icône de RustMusic : le carré arrondi et le casque de la 0.5, sur un noir uni,
 * arête en verre liquide qui s'allume dans les coins, casque au dégradé vert officiel. [glow] : halo d'accent autour de l'icône.
 */
@Composable
fun RustMusicIcon(size: Dp, modifier: Modifier = Modifier, glow: Boolean = false, rim: Boolean = true) {
    val shape = RoundedCornerShape(size * (112f / 512f))
    val green = Emerald
    val headphones = painterResource(R.drawable.rm_headphones)
    Box(
        modifier
            .size(size)
            .then(if (glow) Modifier.shadow(size * 0.36f, shape, ambientColor = green, spotColor = green) else Modifier)
            .clip(shape)
            .background(Color.Black)
            // Bordure « verre liquide » ([rim]) : un fil très fin, presque invisible, qui s'allume en haut
            // un peu vers la gauche (reflet principal) et en bas en face (rappel), comme une arête de verre.
            .then(if (rim) Modifier.border(if (size < 48.dp) 0.75.dp else 1.dp, Brush.sweepGradient(*GlassRim), shape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Image(headphones, null, Modifier.fillMaxSize().padding(size * 0.15f))
    }
}

/**
 * Le logotype « Rust**Music** » de la barre de titre de la 0.5 : extra-gras, serré, « Music » en accent-500.
 * [color] remplace la couleur de « Rust », lue au dessin (le splash la fait varier image par image).
 */
@Composable
fun RustMusicWordmark(modifier: Modifier = Modifier, fontSize: TextUnit = 17.sp, color: ColorProducer? = null) {
    val accent = Rm.colors.accent
    val label = Rm.colors.label
    BasicText(
        buildAnnotatedString {
            append("Rust")
            withStyle(SpanStyle(color = accent)) { append("Music") }
        },
        modifier = modifier,
        style = LocalTextStyle.current.merge(
            TextStyle(fontFamily = BrandFamily, fontWeight = FontWeight.ExtraBold, fontSize = fontSize, letterSpacing = (-0.055).em),
        ),
        maxLines = 1,
        color = color ?: ColorProducer { label },
    )
}

/**
 * Où l'accueil pose son logo et son nom, en coordonnées de la racine : le splash vient s'y poser.
 * Tant que le splash couvre l'écran ([covered]), la barre de marque attend, invisible, que le logo arrive.
 */
@Stable
class BrandSpot(covered: Boolean) {
    var icon by mutableStateOf<Rect?>(null)
    var word by mutableStateOf<Rect?>(null)
    var covered by mutableStateOf(covered)
}

val LocalBrandSpot = staticCompositionLocalOf { BrandSpot(covered = false) }
