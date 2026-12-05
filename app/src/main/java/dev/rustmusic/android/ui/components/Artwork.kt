package dev.rustmusic.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.constrain
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.rustmusic.android.app
import dev.rustmusic.android.ui.theme.Rm

/** Teinte stable tirée d'un texte (pochettes absentes, mix). */
fun hueOf(text: String): Float = Math.floorMod(text.lowercase().hashCode(), 360).toFloat()

/**
 * Pochette de repli : dégradé à la teinte du texte, icône (ou initiales d'artiste) au centre.
 * Sans BoxWithConstraints (une sous-composition par vignette, coûteuse dans les longues listes
 * d'artistes sans portrait) : les tailles qui suivent la largeur sont prises au placement et au
 * dessin, pour le même rendu.
 */
@Composable
fun PlaceholderArt(seed: String, modifier: Modifier = Modifier, icon: ImageVector = Icons.Rounded.MusicNote) {
    val hue = remember(seed) { hueOf(seed) }
    val brush = remember(hue) { Brush.linearGradient(listOf(Color.hsv(hue, 0.35f, 0.42f), Color.hsv((hue + 40) % 360, 0.45f, 0.22f))) }
    val letters = remember(seed, icon) { if (icon == Icons.Rounded.Person) initialsOf(seed) else "" }
    Box(modifier.background(brush), contentAlignment = Alignment.Center) {
        if (letters.isNotEmpty()) {
            // Artiste sans portrait : monogramme, à 38 % de la largeur, centré
            val measurer = rememberTextMeasurer(cacheSize = 0)
            val style = LocalTextStyle.current
            Box(
                Modifier
                    .fillMaxSize()
                    .semantics { text = AnnotatedString(letters) }
                    .drawWithCache {
                        val fontSize = (size.width.toDp() * 0.38f).toSp()
                        val measured = measurer.measure(
                            letters,
                            style.merge(TextStyle(color = Color.White.copy(alpha = 0.92f), fontSize = fontSize, fontWeight = FontWeight.SemiBold)),
                            maxLines = 1,
                            constraints = Constraints(maxWidth = size.width.toInt(), maxHeight = size.height.toInt()),
                        )
                        val at = Alignment.Center.align(measured.size, IntSize(size.width.toInt(), size.height.toInt()), layoutDirection)
                        onDrawBehind { drawText(measured, topLeft = Offset(at.x.toFloat(), at.y.toFloat())) }
                    },
            )
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = Color.White.copy(alpha = 0.55f), modifier = Modifier.squareOfWidth(0.36f))
            }
        }
    }
}

/** Un carré de [fraction] de la largeur offerte : `Modifier.size(maxWidth * fraction)` sans BoxWithConstraints. */
private fun Modifier.squareOfWidth(fraction: Float): Modifier = layout { measurable, constraints ->
    val side = (constraints.maxWidth.toDp() * fraction).roundToPx()
    val placeable = measurable.measure(constraints.constrain(Constraints.fixed(side, side)))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/** Initiales d'un nom d'artiste : « Neon Tides » → « NT », « Björk » → « B ». */
fun initialsOf(name: String): String = name
    .split(' ', '-', '_', '&', '/')
    .filter { w -> w.firstOrNull()?.isLetterOrDigit() == true && w.lowercase() !in setOf("the", "les", "le", "la") }
    .take(2)
    .joinToString("") { it.first().uppercase() }
    .ifEmpty { name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "" }

/** Pochette (ou portrait) servie par le serveur, avec un repli coloré. */
@Composable
fun Artwork(
    path: String?,
    seed: String,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(10.dp),
    full: Boolean = false,
    icon: ImageVector = Icons.Rounded.MusicNote,
) {
    val context = LocalContext.current
    val url = remember(path, full) { context.app.client.coverUrl(path, full) }
    val clipped = modifier.clip(shape)
    // Image introuvable : le repli coloré. AsyncImage plutôt que SubcomposeAsyncImage, bien plus
    // léger dans les listes ; pendant le chargement, le fond neutre
    var failed by remember(url) { mutableStateOf(false) }
    if (url == null || failed) {
        PlaceholderArt(seed, clipped, icon)
    } else {
        AsyncImage(
            model = url,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = clipped.background(Rm.colors.surface),
            onError = { failed = true },
        )
    }
}

/** Ombre portée des pochettes (comme la 0.5). */
fun Modifier.coverShadow(shape: Shape = RoundedCornerShape(10.dp), elevation: Dp = 10.dp): Modifier =
    this.shadow(elevation, shape, ambientColor = Color.Black, spotColor = Color.Black)

/** Mosaïque de 4 pochettes (playlists, genres). */
@Composable
fun Mosaic(covers: List<String>, seed: String, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(10.dp), icon: ImageVector = Icons.Rounded.MusicNote) {
    val distinct = remember(covers) { covers.distinct() }
    if (distinct.size < 4) {
        // Une vignette de carte : l'image réduite du serveur suffit (pas l'original de 1000 px ou plus)
        Artwork(distinct.firstOrNull(), seed, modifier, shape, icon = icon)
        return
    }
    Column(modifier.clip(shape)) {
        for (row in 0 until 2) {
            Row(Modifier.weight(1f)) {
                for (col in 0 until 2) {
                    Artwork(distinct[row * 2 + col], seed, Modifier.weight(1f).fillMaxSize(), RoundedCornerShape(0.dp))
                }
            }
        }
    }
}
