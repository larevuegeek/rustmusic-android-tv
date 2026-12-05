package dev.rustmusic.android.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.transformations
import coil3.size.Size
import coil3.transform.Transformation
import dev.rustmusic.android.app
import kotlin.math.max
import kotlin.math.roundToInt

/** Côté de la petite image floutée : le flou efface tout détail, inutile d'en charger plus. */
private const val BlurredSide = 128

/**
 * La pochette très floutée d'un fond (lecteur, en-têtes, carte « Reprendre »), au rendu de
 * `Modifier.blur(radius)`. Le flou est calculé une fois, sur une petite image mise en cache, puis
 * simplement agrandi : rien n'est recalculé à chaque image pendant un défilement ou une animation,
 * et ça marche aussi avant Android 12.
 */
@Composable
fun BlurredArtwork(path: String?, seed: String, radius: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val url = remember(path) { context.app.client.coverUrl(path) }
    if (url == null) {
        // Pas de pochette : le dégradé de repli, flouté comme avant (rare)
        Artwork(null, seed, modifier.blur(radius, BlurredEdgeTreatment.Rectangle), RectangleShape)
        return
    }
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        // Le flou de Modifier.blur (sigma ≈ 0,577 × rayon + 0,5), rapporté au côté affiché : la pochette
        // carrée est recadrée sur le plus grand côté de la boîte
        val longest = max(constraints.maxWidth, constraints.maxHeight).coerceAtLeast(1)
        val relative = remember(url) { blurSigma(with(density) { radius.toPx() }) / longest }
        val request = remember(url, relative) {
            ImageRequest.Builder(context)
                .data(url)
                .size(BlurredSide)
                .allowHardware(false)
                .transformations(GaussianBlur(relative))
                .build()
        }
        AsyncImage(request, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

/** La pochette floutée en transformation Coil : [relative] est l'écart-type rapporté au plus grand côté. */
private class GaussianBlur(private val relative: Float) : Transformation() {
    override val cacheKey = "gaussian-${(relative * 10_000).roundToInt()}"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val w = input.width
        val h = input.height
        val pixels = IntArray(w * h)
        input.copy(Bitmap.Config.ARGB_8888, false).getPixels(pixels, 0, w, 0, 0, w, h)
        gaussianBlur(pixels, w, h, relative * max(w, h))
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }
}
