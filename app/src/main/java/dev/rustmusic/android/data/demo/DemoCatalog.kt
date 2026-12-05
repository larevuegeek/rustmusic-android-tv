package dev.rustmusic.android.data.demo

import android.content.res.AssetManager
import dev.rustmusic.android.data.Album
import dev.rustmusic.android.data.AppJson
import dev.rustmusic.android.data.Artist
import dev.rustmusic.android.data.Track
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * La bibliothèque de démonstration, décrite par `assets/demo/catalog.json` (pochettes dans
 * `assets/demo/covers/` et `assets/demo/artists/`, dessinées par `tools/demo/make_covers.py`).
 *
 * Format du fichier, commun aux apps RustMusic (Android, TV, Apple) :
 * - `artists` : id, nom, image, artistes proches ;
 * - `albums` : id, artiste, titre, année, genre, pochette, style musical (ambient, lofi,
 *   synthwave, piano), âge en jours, bits et fréquence, morceaux `[titre, durée en s, écoutes]` ;
 * - `playlists`, `liked`, `recent` : morceaux désignés par `album/numéro` ;
 * - `pinned_artists` : artistes épinglés sur l'accueil.
 */
@Serializable
internal data class CatalogFile(
    val library: CatalogLibrary,
    val artists: List<CatalogArtist>,
    val albums: List<CatalogAlbum>,
    val playlists: List<CatalogPlaylist> = emptyList(),
    val liked: List<String> = emptyList(),
    val recent: List<String> = emptyList(),
    @SerialName("pinned_artists") val pinnedArtists: List<String> = emptyList(),
)

@Serializable
internal data class CatalogLibrary(val id: Long, val name: String)

@Serializable
internal data class CatalogArtist(val id: String, val name: String, val image: String, val similar: List<String> = emptyList())

@Serializable
internal data class CatalogAlbum(
    val id: String,
    val artist: String,
    val title: String,
    val year: Int,
    val genre: String,
    val cover: String,
    val style: String,
    @SerialName("added_days_ago") val addedDaysAgo: Long = 0,
    val bits: Int = 16,
    val rate: Int = 44100,
    val tracks: List<JsonArray>,
)

@Serializable
internal data class CatalogPlaylist(val id: Long, val name: String, val color: String, val icon: String = "", val tracks: List<String>)

/** Le catalogue prêt à servir : morceaux, albums et artistes au format de l'API. */
internal class DemoCatalog(val file: CatalogFile, now: Instant) {
    val libraryId = file.library.id

    /** Le style et la graine de chaque morceau, pour le composer. */
    class Sound(val seed: Long, val style: DemoStyle, val duration: Double, val rate: Int, val bits: Int)

    val tracks: List<Track>
    val sounds: Map<String, Sound>
    /** `album/numéro` → morceau. */
    val byRef: Map<String, Track>
    val albums: List<Album>
    val artists: List<Artist>

    init {
        val artistOf = file.artists.associateBy { it.id }
        val list = ArrayList<Track>()
        val sounds = HashMap<String, Sound>()
        val refs = HashMap<String, Track>()
        file.albums.forEachIndexed { a, album ->
            val artist = artistOf.getValue(album.artist)
            album.tracks.forEachIndexed { k, row ->
                val number = k + 1
                val title = row[0].jsonPrimitive.content
                val duration = row[1].jsonPrimitive.content.toDouble()
                val plays = row.getOrNull(2)?.jsonPrimitive?.content?.toLongOrNull() ?: 0
                val id = "${album.id}-$number"
                val track = Track(
                    id = id,
                    path = "$ROOT/${artist.name}/${album.title}/${number.toString().padStart(2, '0')} - $title.wav",
                    title = title,
                    extension = "wav",
                    artistId = artist.id,
                    albumId = album.id,
                    artist = artist.name,
                    album = album.title,
                    albumArtist = artist.name,
                    year = album.year.toString(),
                    genre = album.genre,
                    trackNumber = number,
                    duration = duration,
                    bitrate = album.rate * album.bits * 2 / 1000,
                    bitsPerSample = album.bits,
                    sampleRate = album.rate,
                    channels = 2,
                    audioFormat = "WAV",
                    thumbnailPath = album.cover,
                    playCount = plays,
                    fileSize = (duration * album.rate * album.bits / 8 * 2).toLong() + DemoSong.HEADER,
                    libraryId = file.library.id,
                )
                list += track
                refs["${album.id}/$number"] = track
                sounds[id] = Sound(seed = 7919L * (a + 1) + 104729L * number, DemoStyle.of(album.style), duration, album.rate, album.bits)
            }
        }
        tracks = list
        this.sounds = sounds
        byRef = refs
        albums = file.albums.map { album ->
            val own = list.filter { it.albumId == album.id }
            Album(
                id = album.id,
                libraryId = file.library.id,
                title = album.title,
                artistId = album.artist,
                artist = artistOf.getValue(album.artist).name,
                year = album.year,
                genre = album.genre,
                thumbnailPath = album.cover,
                totalTracks = own.size.toLong(),
                totalDuration = own.sumOf { it.duration ?: 0.0 },
                maxBits = album.bits.toLong(),
                maxSampleRate = album.rate.toLong(),
                createdAt = now.minus(album.addedDaysAgo, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString(),
            )
        }
        artists = file.artists.map { artist ->
            val own = list.filter { it.artistId == artist.id }
            Artist(
                id = artist.id,
                name = artist.name,
                totalAlbums = file.albums.count { it.artist == artist.id }.toLong(),
                totalTracks = own.size.toLong(),
                totalDuration = own.sumOf { it.duration ?: 0.0 },
                thumbnailPath = artist.image,
            )
        }
    }

    companion object {
        /** Le dossier importé de la bibliothèque de démo. */
        const val ROOT = "/music"

        fun load(assets: AssetManager): DemoCatalog {
            val text = assets.open("demo/catalog.json").use { it.readBytes().decodeToString() }
            return DemoCatalog(AppJson.decodeFromString(CatalogFile.serializer(), text), Instant.now())
        }
    }
}
