package dev.rustmusic.android.playback

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import dev.rustmusic.android.data.ApiClient
import dev.rustmusic.android.data.AppJson
import dev.rustmusic.android.data.SessionStore
import dev.rustmusic.android.data.StreamQuality
import dev.rustmusic.android.data.Track
import java.util.WeakHashMap

private const val EXTRA_TRACK = "rustmusic.track"

/**
 * Les morceaux déjà décodés des éléments de la file, par leur texte JSON : relire la file (à
 * chaque changement, pour l'interface et le point de reprise) ne redécode rien. Les clés sont
 * faibles : une entrée part quand plus aucun élément ne garde ce texte.
 */
internal object DecodedTracks {
    private val tracks = WeakHashMap<String, Track>()

    fun put(json: String, track: Track) {
        synchronized(tracks) { tracks[json] = track }
    }

    fun decode(json: String): Track? =
        synchronized(tracks) { tracks[json] }
            ?: runCatching { AppJson.decodeFromString(Track.serializer(), json) }.getOrNull()?.also { put(json, it) }
}

fun Track.toMediaItem(streamUrl: String, artworkUrl: String?): MediaItem {
    val stored = copy(tags = gainTagsOnly())
    val json = AppJson.encodeToString(Track.serializer(), stored)
    // Le morceau tel qu'il sera relu : la première lecture de la file ne décode rien
    DecodedTracks.put(json, stored)
    val extras = Bundle().apply {
        putString(EXTRA_TRACK, json)
        putGains(gains())
    }
    val metadata = MediaMetadata.Builder()
        .setTitle(title)
        .setArtist(artist)
        .setAlbumTitle(album)
        .setAlbumArtist(albumArtist)
        .setGenre(genre)
        .setTrackNumber(trackNumber)
        .setDiscNumber(discNumber)
        .setDurationMs(duration?.let { (it * 1000).toLong() })
        .setArtworkUri(artworkUrl?.toUri())
        .setIsPlayable(true)
        .setIsBrowsable(false)
        .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
        .setExtras(extras)
        .build()
    return MediaItem.Builder()
        .setMediaId(id)
        .setUri(streamUrl)
        .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(streamUrl.toUri()).build())
        .setMediaMetadata(metadata)
        .build()
}

/** Le morceau d'origine, rangé dans les extras de l'élément. */
fun MediaItem.track(): Track? = mediaMetadata.extras?.getString(EXTRA_TRACK)?.let(DecodedTracks::decode)

fun MediaItem.withPlayableUri(): MediaItem {
    if (localConfiguration != null) return this
    val uri = requestMetadata.mediaUri ?: return this
    return buildUpon().setUri(uri).build()
}

/**
 * Les éléments prêts à lire (flux, pochette, métadonnées), pour l'app comme pour le service
 * (choix de la voiture, reprise de la dernière écoute). Coûteux pour une longue file (JSON,
 * cache d'écoute) : à préparer hors du thread principal ; sûr depuis n'importe quel fil.
 */
class MediaItemFactory(
    private val context: Context,
    private val client: ApiClient,
    private val store: SessionStore,
    private val audioCache: () -> AudioCache,
) {
    fun item(track: Track): MediaItem = item(track, quality(), client.reach.isOffline)

    /** Le réseau n'est interrogé qu'une fois pour toute la liste. */
    fun items(tracks: List<Track>): List<MediaItem> {
        val wanted = quality()
        val offline = client.reach.isOffline
        return tracks.map { item(it, wanted, offline) }
    }

    private fun item(track: Track, wanted: StreamQuality, offline: Boolean): MediaItem =
        track.toMediaItem(streamFor(track, wanted, offline), client.coverUrl(track.thumbnailPath, full = true))

    /** L'élément est-il entièrement dans le cache d'écoute (lisible sans serveur) ? */
    fun isCached(item: MediaItem): Boolean {
        val uri = item.requestMetadata.mediaUri ?: item.localConfiguration?.uri
        return uri != null && audioCache().isComplete(uri)
    }

    /** La qualité voulue sur le réseau du moment (mobile ou limité, sinon Wi-Fi). */
    private fun quality(): StreamQuality {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        val metered = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true ||
            caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == false
        return if (metered) store.current.cellularQuality else store.current.wifiQuality
    }

    /**
     * L'adresse du flux : une version déjà gardée en entier dans le cache d'écoute, si elle vaut
     * au moins la qualité voulue (le sans perte gardé en Wi-Fi sert aussi en réseau mobile, sans
     * rien télécharger) ; sans réseau, n'importe quelle version gardée. Sinon, la qualité voulue.
     */
    private fun streamFor(track: Track, wanted: StreamQuality, offline: Boolean): String {
        val cache = audioCache()
        // Du meilleur au plus économe : LOSSLESS, HIGH, EFFICIENT
        val kept = StreamQuality.entries
            .filter { offline || it.ordinal <= wanted.ordinal }
            .map { client.streamUrl(track.id, it) }
            .firstOrNull { cache.isComplete(it.toUri()) }
        return kept ?: client.streamUrl(track.id, wanted)
    }
}
