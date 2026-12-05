package dev.rustmusic.android.ui.components

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/**
 * Galette d'un vinyle (sans étiquette) : noir profond, sillons fins, deux reflets fixes et une
 * tranche claire. Partagée par le choix du profil et les playlists.
 */
fun DrawScope.drawVinylDisc() {
    val r = size.minDimension / 2
    drawCircle(Brush.radialGradient(listOf(Color(0xFF1A1C1B), Color(0xFF0A0B0B)), center = center, radius = r), r)
    var g = 0.44f
    while (g < 0.97f) {
        drawCircle(Color.White.copy(alpha = if (((g * 100).toInt() / 3) % 2 == 0) 0.045f else 0.025f), r * g, style = Stroke(0.6.dp.toPx()))
        g += 0.028f
    }
    drawCircle(
        Brush.sweepGradient(
            0f to Color.Transparent, 0.06f to Color.White.copy(alpha = 0.10f), 0.13f to Color.Transparent,
            0.50f to Color.Transparent, 0.56f to Color.White.copy(alpha = 0.07f), 0.63f to Color.Transparent, 1f to Color.Transparent,
            center = center,
        ),
        r * 0.97f,
    )
    drawCircle(Color.White.copy(alpha = 0.10f), r - 0.5.dp.toPx(), style = Stroke(1.dp.toPx()))
}
