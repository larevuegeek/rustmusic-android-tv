package dev.rustmusic.android.playback

import android.os.Bundle
import androidx.annotation.StringRes
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import dev.rustmusic.android.R
import dev.rustmusic.android.data.AppJson
import dev.rustmusic.android.data.Track
import dev.rustmusic.android.text
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.math.pow

/** Normalisation du volume (ReplayGain) : aucune, au niveau du morceau, ou de l'album. */
enum class Normalization(@StringRes private val labelId: Int, @StringRes private val detailId: Int) {
    Off(R.string.playback_norm_off, R.string.playback_norm_off_detail),
    Track(R.string.playback_norm_track, R.string.playback_norm_track_detail),
    Album(R.string.playback_norm_album, R.string.playback_norm_album_detail);

    val label: String get() = text(labelId)
    val detail: String get() = text(detailId)
}

private const val TRACK_GAIN = "REPLAYGAIN_TRACK_GAIN"
private const val ALBUM_GAIN = "REPLAYGAIN_ALBUM_GAIN"
private const val EXTRA_TRACK_GAIN = "rustmusic.rg_track"
private const val EXTRA_ALBUM_GAIN = "rustmusic.rg_album"

/**
 * Gain appliqué aux fichiers sans ReplayGain : le niveau médian de la bibliothèque (−7,5 dB),
 * pour qu'ils ne sonnent pas plus fort que les autres.
 */
private const val FALLBACK_DB = -7.5f

/** Les gains ReplayGain du fichier (en dB), lus dans ses tags bruts. */
data class Gains(val track: Float?, val album: Float?)

private fun customTags(tags: String?): List<Pair<String, String>> {
    if (tags.isNullOrBlank() || !tags.trimStart().startsWith("{")) return emptyList()
    return runCatching {
        val list = AppJson.parseToJsonElement(tags).jsonObject["custom_tags"] as? JsonArray ?: return emptyList()
        list.mapNotNull { pair ->
            val a = pair.jsonArray
            if (a.size < 2) null else a[0].jsonPrimitive.content.uppercase() to a[1].jsonPrimitive.content
        }
    }.getOrDefault(emptyList())
}

/** « -6.43 dB » → −6,43 ; les valeurs absurdes (99999…) sont ignorées. */
private fun decibels(value: String?): Float? =
    value?.let { Regex("""[-+]?\d+([.,]\d+)?""").find(it)?.value?.replace(',', '.')?.toFloatOrNull() }
        ?.takeIf { it in -30f..20f }

fun Track.gains(): Gains {
    val tags = customTags(tags).toMap()
    return Gains(decibels(tags[TRACK_GAIN]), decibels(tags[ALBUM_GAIN]))
}

/** Des tags bruts réduits au ReplayGain : ce que garde la file d'attente enregistrée. */
fun Track.gainTagsOnly(): String? {
    val keep = customTags(tags).filter { it.first == TRACK_GAIN || it.first == ALBUM_GAIN }
    if (keep.isEmpty()) return null
    return buildJsonObject {
        put("custom_tags", JsonArray(keep.map { (k, v) -> JsonArray(listOf(JsonPrimitive(k), JsonPrimitive(v))) }))
    }.toString()
}

internal fun Bundle.putGains(g: Gains) {
    g.track?.let { putFloat(EXTRA_TRACK_GAIN, it) }
    g.album?.let { putFloat(EXTRA_ALBUM_GAIN, it) }
}

/** Le facteur de volume (0..1) d'un élément de la file, selon le mode. */
internal fun MediaItem?.gainFactor(mode: Normalization): Float {
    if (mode == Normalization.Off || this == null) return 1f
    val extras = mediaMetadata.extras
    val track = extras?.takeIf { it.containsKey(EXTRA_TRACK_GAIN) }?.getFloat(EXTRA_TRACK_GAIN)
    val album = extras?.takeIf { it.containsKey(EXTRA_ALBUM_GAIN) }?.getFloat(EXTRA_ALBUM_GAIN)
    val db = when (mode) {
        Normalization.Album -> album ?: track
        else -> track ?: album
    } ?: FALLBACK_DB
    // Le volume ne peut que baisser : un morceau trop faible garde son niveau d'origine
    return 10f.pow(db / 20f).coerceAtMost(1f)
}

/**
 * Le lecteur vu par la session : son volume est celui de l'utilisateur (la minuterie s'en sert
 * pour son fondu) ; le gain ReplayGain du morceau en cours s'y multiplie. Appliqué au volume de
 * sortie, il change pile au passage d'un morceau à l'autre. (Les écouteurs ne sont pas filtrés :
 * la délégation Kotlin ne relaierait pas les méthodes par défaut de `Player.Listener`.)
 */
internal class GainPlayer(player: Player) : ForwardingPlayer(player) {

    private var userVolume = 1f
    private var gain = 1f

    fun setGain(factor: Float) {
        gain = factor
        wrappedPlayer.volume = userVolume * gain
    }

    override fun setVolume(volume: Float) {
        userVolume = volume.coerceIn(0f, 1f)
        wrappedPlayer.volume = userVolume * gain
    }

    override fun getVolume(): Float = userVolume
}
