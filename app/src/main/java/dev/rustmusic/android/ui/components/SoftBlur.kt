package dev.rustmusic.android.ui.components

import kotlin.math.roundToInt
import kotlin.math.sqrt

// Flou gaussien sur le processeur, pour de petites images calculées une fois et mises en cache
// (fonds flous, lueurs) : rien à refaire à chaque image, contrairement à Modifier.blur.

/**
 * Floute [pixels] (ARGB, [w] × [h]) sur place, d'écart-type [sigma] : trois flous en boîte
 * successifs, bords prolongés (comme `BlurredEdgeTreatment.Rectangle`).
 */
internal fun gaussianBlur(pixels: IntArray, w: Int, h: Int, sigma: Float) {
    val scratch = IntArray(w * h)
    for (box in boxesFor(sigma)) {
        val r = (box - 1) / 2
        if (r <= 0) continue
        boxBlur(pixels, scratch, w, h, r, horizontal = true)
        boxBlur(scratch, pixels, w, h, r, horizontal = false)
    }
}

/** L'écart-type de `Modifier.blur(radius)`, en pixels, pour un rayon en pixels. */
internal fun blurSigma(radiusPx: Float): Float = 0.57735f * radiusPx + 0.5f

/** Les tailles des trois boîtes dont l'enchaînement approche un flou gaussien d'écart-type [sigma]. */
private fun boxesFor(sigma: Float): List<Int> {
    if (sigma < 0.5f) return emptyList()
    val ideal = sqrt(12 * sigma * sigma / 3 + 1)
    var low = ideal.toInt()
    if (low % 2 == 0) low--
    val up = low + 2
    val m = ((12 * sigma * sigma - 3 * low * low - 12 * low - 9) / (-4 * low - 4)).roundToInt()
    return List(3) { if (it < m) low else up }
}

/** Moyenne glissante de rayon [r] sur chaque ligne (ou colonne), canal par canal, bords prolongés. */
private fun boxBlur(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
    val lines = if (horizontal) h else w
    val length = if (horizontal) w else h
    val step = if (horizontal) 1 else w
    val span = 2 * r + 1
    for (line in 0 until lines) {
        val start = if (horizontal) line * w else line
        fun at(i: Int) = src[start + i.coerceIn(0, length - 1) * step]
        var a = 0; var red = 0; var g = 0; var b = 0
        for (i in -r..r) {
            val p = at(i)
            a += p ushr 24; red += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF
        }
        for (i in 0 until length) {
            dst[start + i * step] = ((a / span) shl 24) or ((red / span) shl 16) or ((g / span) shl 8) or (b / span)
            val out = at(i - r)
            val inc = at(i + r + 1)
            a += (inc ushr 24) - (out ushr 24)
            red += ((inc shr 16) and 0xFF) - ((out shr 16) and 0xFF)
            g += ((inc shr 8) and 0xFF) - ((out shr 8) and 0xFF)
            b += (inc and 0xFF) - (out and 0xFF)
        }
    }
}
