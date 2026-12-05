package dev.rustmusic.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.rustmusic.android.R
import dev.rustmusic.android.data.Album
import dev.rustmusic.android.data.Track
import dev.rustmusic.android.text
import dev.rustmusic.android.ui.theme.Gold
import dev.rustmusic.android.ui.theme.MonoStyle
import dev.rustmusic.android.ui.theme.Rm

// ─── Qualité ───

data class Quality(val label: String, val hiRes: Boolean, val lossless: Boolean)

private val LOSSLESS = setOf("flac", "alac", "wav", "aiff", "aif", "ape", "wv", "wavpack", "tta", "dsf", "dff", "dsd", "iso")

fun quality(format: String?, bits: Number?, rate: Number?): Quality? {
    val f = format?.lowercase()?.removePrefix(".")
    val b = bits?.toInt() ?: 0
    val r = rate?.toInt() ?: 0
    // Format inconnu : on se fie aux mesures ; connu, il doit être sans perte (un MP3 à 96 kHz n'est pas du Hi-Res)
    val losslessFormat = f == null || f in LOSSLESS
    val dsd = f in setOf("dsf", "dff", "dsd", "iso") || (b == 1 && losslessFormat)
    if (dsd) return Quality("DSD", hiRes = true, lossless = true)
    val hiRes = (b > 16 || r > 48000) && losslessFormat
    val lossless = f in LOSSLESS || hiRes
    val k = formatKhz(r)
    return when {
        hiRes -> Quality("Hi-Res${if (b > 0 && k != null) " $b/$k" else ""}", true, true)
        lossless -> Quality(text(R.string.kit_lossless), false, true)
        f != null -> Quality(f.uppercase(), false, false)
        else -> null
    }
}

fun Track.quality(): Quality? = quality(audioFormat ?: extension, bitsPerSample, sampleRate)
fun Album.quality(): Quality? = if ((maxBits ?: 0) > 16 || (maxSampleRate ?: 0) > 48000) quality("flac", maxBits, maxSampleRate) else null

/** « FLAC · 24 bit · 96 kHz » : la ligne technique du lecteur. */
fun Track.qualityLine(): String? {
    val f = (audioFormat ?: extension)?.removePrefix(".")?.uppercase()
    val parts = listOfNotNull(
        f,
        bitsPerSample?.takeIf { it > 1 }?.let { "$it bit" },
        sampleRate?.let(::formatKhz)?.let { "$it kHz" },
    )
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

// ─── Étiquettes ───

/** Étiquette plate en mono (sans bordure) : « 24/96 », « FLAC », « ACTIVÉE ». */
@Composable
fun FlatTag(text: String, fg: Color, bg: Color, modifier: Modifier = Modifier) {
    Text(
        text, maxLines = 1, color = fg,
        style = MonoStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.04.em),
        modifier = modifier.clip(RoundedCornerShape(5.dp)).background(bg).padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

/** Badge de qualité : or pour le Hi-Res, vert pour le sans perte, neutre sinon. */
@Composable
fun QualityBadge(q: Quality?, modifier: Modifier = Modifier, onDark: Boolean = false, text: String? = null) {
    if (q == null) return
    val c = Rm.colors
    val (fg, bg, bd) = when {
        onDark -> if (q.hiRes) Triple(Gold, Gold.copy(alpha = 0.12f), Color.Transparent) else Triple(Color.White.copy(alpha = 0.8f), Color.White.copy(alpha = 0.08f), Color.Transparent)
        q.hiRes -> Triple(c.gold, c.goldBg, c.goldBorder)
        q.lossless -> Triple(c.lossless, c.losslessBg, c.accentBorder)
        else -> Triple(c.secondary, c.surface, c.borderStrong)
    }
    Text(
        (text ?: q.label).uppercase(),
        style = MonoStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.06.em),
        color = fg, maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(5.dp))
            .background(bg)
            .border(1.dp, bd, RoundedCornerShape(5.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/**
 * Étiquette de format plate : or « 24/96 » pour le Hi-Res, vert « FLAC » pour le sans perte,
 * neutre « MP3 320 » (format et débit) pour le compressé.
 */
@Composable
fun FormatTag(track: Track, modifier: Modifier = Modifier) {
    val c = Rm.colors
    val q = track.quality()
    val format = (track.audioFormat ?: track.extension)?.removePrefix(".")?.uppercase() ?: return
    val (text, fg, bg) = when {
        q?.hiRes == true && q.label == "DSD" -> Triple("DSD", c.gold, c.goldBg)
        q?.hiRes == true -> Triple(
            listOfNotNull(track.bitsPerSample?.takeIf { it > 1 }?.toString(), track.sampleRate?.let(::formatKhz)).joinToString("/").ifEmpty { "HI-RES" },
            c.gold, c.goldBg,
        )
        q?.lossless == true -> Triple(format, c.lossless, c.losslessBg)
        else -> Triple(listOfNotNull(format, kbps(track.bitrate)?.toString()).joinToString(" "), c.secondary, c.label.copy(alpha = 0.07f))
    }
    FlatTag(text, fg, bg, modifier)
}

/** Étiquette plate d'un album ou d'un morceau Hi-Res : or « 24/96 » (ou « DSD »), rien sinon. */
@Composable
fun QualityTag(q: Quality?, modifier: Modifier = Modifier) {
    if (q?.hiRes != true) return
    val c = Rm.colors
    val text = if (q.label == "DSD") "DSD" else q.label.removePrefix("Hi-Res").trim().ifEmpty { "HI-RES" }
    FlatTag(text, c.gold, c.goldBg, modifier)
}
