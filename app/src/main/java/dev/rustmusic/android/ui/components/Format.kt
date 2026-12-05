package dev.rustmusic.android.ui.components

import dev.rustmusic.android.R
import dev.rustmusic.android.Texts
import dev.rustmusic.android.text
import java.text.BreakIterator
import java.text.DecimalFormatSymbols
import java.text.NumberFormat
import java.util.Locale

// Les textes chiffrés de l'app, dans la langue du téléviseur : séparateurs décimal et de milliers
// de la langue (en français, virgule et espace fine insécable), unités abrégées (« min », « Mo »).

/** « 3:51 », « 1:02:03 » : une position ou une durée de morceau ; absente ou négative, « 0:00 ». */
fun formatTime(seconds: Double?): String {
    val total = (seconds ?: 0.0).toLong().coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/**
 * Une longue durée : « 42 min », « 2 h 15 min ».
 * [compact] : « 2 h 05 », sans « min » (listes serrées). [days] : « 3 j 4 h » dès 48 heures.
 */
fun formatLongDuration(seconds: Double, compact: Boolean = false, days: Boolean = false): String {
    val minutes = (seconds / 60).toLong()
    val hours = minutes / 60
    return when {
        days && hours >= 48 -> text(R.string.common_dur_d_h, hours / 24, hours % 24)
        hours == 0L -> text(R.string.common_dur_min, minutes)
        compact -> text(R.string.common_dur_h_compact, hours, minutes % 60)
        else -> text(R.string.common_dur_h_min, hours, minutes % 60)
    }
}

/** « 10 638 » : un nombre groupé par milliers. */
fun formatCount(n: Long): String = NumberFormat.getIntegerInstance(Locale.getDefault()).format(n)

/** Un nombre à une décimale au plus : « 44,1 », « 48 ». */
fun decimal(value: Double): String {
    val tenths = Math.round(value * 10)
    val separator = DecimalFormatSymbols.getInstance(Locale.getDefault()).decimalSeparator
    return if (tenths % 10 == 0L) (tenths / 10).toString() else "${tenths / 10}$separator${Math.abs(tenths % 10)}"
}

/** Une fréquence d'échantillonnage en kHz : « 44,1 », « 96 » ; null si elle est inconnue. */
fun formatKhz(rate: Int): String? = if (rate > 0) decimal(rate / 1000.0) else null

/** Le débit en kbit/s, que le serveur le donne en bit/s ou déjà en kbit/s ; null s'il est inconnu. */
fun kbps(bitrate: Int?): Int? = bitrate?.takeIf { it > 0 }?.let { if (it > 10_000) it / 1000 else it }

/** Les façons de dire une taille, selon ce qu'on mesure. */
enum class SizeStyle {
    /** Un fichier, un album : unités décimales, une décimale sous 100 (« 4,2 Mo », « 312 Mo »). */
    File,
    /** Toujours en Mo (binaires), une décimale (« 33,6 Mo ») : la fiche technique d'un morceau. */
    Megabytes,
    /** Un cache : Mo entiers puis Go à une décimale (« 312 Mo », « 1,5 Go »), « < 1 Mo », « Vide ». */
    Cache,
    /** Une bibliothèque : Mo puis Go entiers, To à une décimale (« 950 Go », « 1,2 To »). */
    Library,
}

/** Une taille en octets, dans le style de ce qu'elle mesure (voir [SizeStyle]). */
fun formatBytes(bytes: Long, style: SizeStyle = SizeStyle.File): String = when (style) {
    SizeStyle.File -> {
        val units = units()
        var v = bytes.toDouble()
        var i = 0
        while (v >= 1000 && i < units.lastIndex) { v /= 1000; i++ }
        if (v >= 100 || i == 0) "${v.toInt()} ${units[i]}" else "${oneDecimal(v)} ${units[i]}"
    }
    SizeStyle.Megabytes -> "${oneDecimal(bytes / MIB)} ${units()[2]}"
    SizeStyle.Cache -> when {
        bytes >= GIB -> "${oneDecimal(bytes / GIB)} ${units()[3]}"
        bytes >= MIB -> "${noDecimal(bytes / MIB)} ${units()[2]}"
        bytes > 0 -> text(R.string.common_size_under_mb)
        else -> text(R.string.common_size_empty)
    }
    SizeStyle.Library -> when {
        bytes >= TIB -> "${oneDecimal(bytes / TIB)} ${units()[4]}"
        bytes >= GIB -> "${noDecimal(bytes / GIB)} ${units()[3]}"
        else -> "${noDecimal(bytes / MIB)} ${units()[2]}"
    }
}

/** Les unités de taille de la langue : o, Ko, Mo… en français ; B, KB, MB… ailleurs. */
private fun units(): List<String> = Texts.context.resources.getStringArray(R.array.common_size_units).toList()

private const val MIB = 1024.0 * 1024
private const val GIB = MIB * 1024
private const val TIB = GIB * 1024

/** Arrondi à une décimale, gardée même nulle : « 4,0 ». */
private fun oneDecimal(v: Double) = "%.1f".format(Locale.getDefault(), v)

private fun noDecimal(v: Double) = "%.0f".format(Locale.getDefault(), v)

/** Premier caractère visible d'un texte (emoji, lettre accentuée), jamais une moitié de paire UTF-16. */
fun firstGrapheme(text: String?): String? {
    val s = text?.trim().orEmpty()
    if (s.isEmpty()) return null
    val breaks = BreakIterator.getCharacterInstance().apply { setText(s) }
    val end = breaks.next().takeIf { it != BreakIterator.DONE } ?: s.length
    return s.substring(0, end)
}
