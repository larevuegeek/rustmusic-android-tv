package dev.rustmusic.android.ui.player

import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import dev.rustmusic.android.app
import dev.rustmusic.android.ui.components.hueOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Deux couleurs tirées d'une pochette. */
private data class ArtPair(val top: Color, val bottom: Color)

/**
 * Les deux couleurs de la pochette, en fondu d'un morceau à l'autre. Chaque lecture suit
 * l'animation : à lire au dessin (drawBehind, graphicsLayer), pas pendant la composition.
 */
@Stable
class ArtColors internal constructor(private val topState: State<Color>, private val bottomState: State<Color>) {
    val top: Color get() = topState.value
    val bottom: Color get() = bottomState.value
}

/** Les couleurs déjà tirées, par pochette (les plus récentes). */
private val cache = LruCache<String, ArtPair>(200)

private fun fallback(seed: String): ArtPair {
    val hue = hueOf(seed)
    return ArtPair(Color.hsv(hue, 0.45f, 0.42f), Color.hsv((hue + 30) % 360, 0.5f, 0.14f))
}

/** Deux couleurs tirées de la pochette, pour le fond du lecteur (assez sombres pour du texte blanc). */
@Composable
fun rememberArtColors(path: String?, seed: String): ArtColors {
    val context = LocalContext.current
    var colors by remember { mutableStateOf(path?.let { cache.get(it) } ?: fallback(seed)) }

    LaunchedEffect(path, seed) {
        if (path == null) { colors = fallback(seed); return@LaunchedEffect }
        cache.get(path)?.let { colors = it; return@LaunchedEffect }
        val url = context.app.client.coverUrl(path) ?: run { colors = fallback(seed); return@LaunchedEffect }
        val request = ImageRequest.Builder(context).data(url).allowHardware(false).size(160).build()
        val result = SingletonImageLoader.get(context).execute(request)
        // Pochette illisible : les couleurs de repli, pas celles du morceau précédent
        val bitmap = (result as? SuccessResult)?.image?.toBitmap() ?: run { colors = fallback(seed); return@LaunchedEffect }
        val extracted = withContext(Dispatchers.Default) {
            val p = Palette.from(bitmap).maximumColorCount(16).generate()
            val main = p.getVibrantColor(p.getDominantColor(0xFF333333.toInt()))
            val dark = p.getDarkMutedColor(p.getDarkVibrantColor(p.getDominantColor(0xFF111111.toInt())))
            ArtPair(
                top = lerp(Color(main), Color.Black, 0.35f),
                bottom = lerp(Color(dark), Color.Black, 0.55f),
            )
        }
        cache.put(path, extracted)
        colors = extracted
    }

    val top = animateColorAsState(colors.top, tween(700), label = "top")
    val bottom = animateColorAsState(colors.bottom, tween(700), label = "bottom")
    return remember(top, bottom) { ArtColors(top, bottom) }
}
