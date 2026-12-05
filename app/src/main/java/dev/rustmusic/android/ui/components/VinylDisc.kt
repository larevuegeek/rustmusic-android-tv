package dev.rustmusic.android.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Le trou central d'un vinyle. */
val VinylHole = Color(0xFF0A0B0B)

/** Étiquette unie d'un vinyle : la couleur [color], qui fonce de [darken] vers le bas à droite. */
fun vinylLabel(color: Color, darken: Float = 0.35f): Brush = Brush.linearGradient(listOf(color, lerp(color, Color.Black, darken)))

/**
 * Un vinyle de [size] ([drawVinylDisc]) : l'étiquette [label] au centre, sur [labelFraction] du
 * diamètre (son Modifier la découpe déjà en rond), puis le trou central de [hole] (aucun à 0).
 */
@Composable
fun VinylDisc(
    size: Dp,
    modifier: Modifier = Modifier,
    labelFraction: Float = 0.36f,
    hole: Dp = 0.dp,
    holeColor: Color = VinylHole,
    label: @Composable (Modifier) -> Unit,
) {
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) { drawVinylDisc() }
        label(Modifier.size(size * labelFraction).clip(CircleShape))
        if (hole > 0.dp) Box(Modifier.size(hole).clip(CircleShape).background(holeColor))
    }
}

/** Le même vinyle, étiquette unie à la couleur [color] (playlists, raccourcis sans pochette). */
@Composable
fun VinylDisc(size: Dp, color: Color, modifier: Modifier = Modifier, labelFraction: Float = 0.36f, hole: Dp = 0.dp) =
    VinylDisc(size, modifier, labelFraction, hole) { m -> Box(m.background(vinylLabel(color))) }
