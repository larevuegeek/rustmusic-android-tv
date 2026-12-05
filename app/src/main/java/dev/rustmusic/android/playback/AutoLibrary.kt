package dev.rustmusic.android.playback

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaConstants
import dev.rustmusic.android.AppContainer
import dev.rustmusic.android.R
import dev.rustmusic.android.data.Mix
import dev.rustmusic.android.data.Track
import dev.rustmusic.android.data.catching
import dev.rustmusic.android.data.dailyGenreMixes
import dev.rustmusic.android.data.decadeMixes
import dev.rustmusic.android.data.featuredMixes
import dev.rustmusic.android.data.genreMixes
import dev.rustmusic.android.quantity
import dev.rustmusic.android.text
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.ConcurrentHashMap

/**
 * La bibliothèque vue d'Android Auto : quatre onglets (Écouter, Mix, Playlists, Bibliothèque),
 * puis albums, artistes, genres et leurs morceaux, et la recherche (vocale comprise).
 *
 * Identifiants : un conteneur (« album|lib|id », « playlist|id », « liked », « recent »,
 * « mix|kind|genre|décennie », « artist|lib|id », « genre|nom », « path|chemin ») se lit en entier ;
 * un morceau « tp|index|chemin|conteneur » (chemin encodé) lit son conteneur à partir de lui. Le
 * chemin compte, pas l'index : « recent » ou « liked » sont relus, et ont pu changer d'ordre.
 */
class AutoLibrary(private val app: AppContainer) {

    private val repo get() = app.repository
    /** Les éléments déjà montrés, pour répondre à `onGetItem`. */
    private val known = ConcurrentHashMap<String, MediaItem>()

    val root: MediaItem = folder(ROOT, "RustMusic")

    fun item(id: String): MediaItem? = known[id]

    suspend fun children(parentId: String): List<MediaItem> = when {
        parentId == ROOT -> listOf(
            folder(HOME, text(R.string.auto_tab_listen)),
            folder(MIXES, text(R.string.auto_tab_mixes), childStyle = GRID),
            folder(PLAYLISTS, text(R.string.auto_tab_playlists), childStyle = GRID),
            folder(LIBRARY, text(R.string.auto_tab_library)),
        )
        parentId == HOME -> home()
        parentId == MIXES -> mixes()
        parentId == PLAYLISTS -> playlists()
        parentId == LIBRARY -> listOf(
            folder(ALBUMS, text(R.string.auto_recently_added), childStyle = GRID),
            folder(ARTISTS, text(R.string.auto_artists)),
            folder(GENRES, text(R.string.auto_genres)),
        )
        parentId == ALBUMS -> repo.recentlyAdded(60).map { a ->
            folder("album|${a.libraryId}|${a.id}", a.title, listOfNotNull(a.artist.ifBlank { null }, a.year?.toString()).joinToString(" · "), a.cover, playable = true, type = MediaMetadata.MEDIA_TYPE_ALBUM)
        }
        parentId == ARTISTS -> repo.artists().filter { it.totalTracks > 0 }.sortedBy { it.name.lowercase() }.let { list ->
            val lib = repo.libraryId()
            list.map { a -> folder("artist|$lib|${a.id}", a.name, quantity(R.plurals.common_albums, a.totalAlbums), a.thumbnailPath, playable = true, childStyle = GRID, type = MediaMetadata.MEDIA_TYPE_ARTIST) }
        }
        parentId == GENRES -> repo.genres().sortedByDescending { it.totalTracks }.map { g ->
            folder("genre|${g.name}", g.name, quantity(R.plurals.common_albums, g.totalAlbums), g.covers.firstOrNull(), playable = true, childStyle = GRID, type = MediaMetadata.MEDIA_TYPE_GENRE)
        }
        else -> container(parentId)
    }.onEach { known[it.mediaId] = it }

    /** Le contenu d'un conteneur : les albums d'un artiste ou d'un genre, sinon ses morceaux. */
    private suspend fun container(parentId: String): List<MediaItem> {
        val id = AutoId(parentId)
        return when (id.kind) {
            "artist" -> id.fields(2).let { (lib, artistId) ->
                repo.artistPage(lib.toLong(), artistId).albums.map { a ->
                    folder("album|${a.libraryId}|${a.id}", a.title, a.year?.toString(), a.cover, playable = true, type = MediaMetadata.MEDIA_TYPE_ALBUM)
                }
            }
            "genre" -> repo.albums().filter { !it.participation && it.genre.equals(id.value, ignoreCase = true) }.sortedByDescending { it.year ?: 0 }.map { a ->
                folder("album|${a.libraryId}|${a.id}", a.title, a.artist, a.cover, playable = true, type = MediaMetadata.MEDIA_TYPE_ALBUM)
            }
            else -> tracks(parentId).mapIndexed { i, t -> trackItem(trackId(i, t, parentId), t) }
        }
    }

    /** Écouter : la reprise, puis les morceaux écoutés récemment. */
    private suspend fun home(): List<MediaItem> {
        val recent = tracks(RECENT)
        return recent.mapIndexed { i, t ->
            trackItem(trackId(i, t, RECENT), t, group = text(if (i == 0) R.string.auto_group_resume else R.string.auto_group_recent))
        }
    }

    /** Mix, comme l'onglet de l'app : pour vous, par genre, par décennie. */
    private suspend fun mixes(): List<MediaItem> = coroutineScope {
        val genres = async { catching { repo.mixGenres() }.getOrDefault(emptyList()) }
        val albums = async { catching { repo.albums() }.getOrDefault(emptyList()) }
        val featured = async { catching { repo.featuredMixes() }.getOrDefault(emptyList()) }
        val customs = async { catching { repo.customMixes() }.getOrDefault(emptyList()) }
        val byGenre = genreMixes(genres.await(), albums.await())
        val daily = dailyGenreMixes(byGenre)
        fun Mix.item(group: String) = playable(
            "mix|$kind|${genre.orEmpty()}|${decade ?: ""}", title, detail ?: subtitle, covers.firstOrNull(), group,
        )
        val forYou = text(R.string.auto_group_for_you)
        val yourMix = text(R.string.auto_your_mix)
        val yourMixes = text(R.string.auto_group_your_mixes)
        daily.map { it.item(forYou) } +
            featured.await().map { it.item(forYou) } +
            customs.await().map { p -> playable("perso|${p.id}", p.name, yourMix, p.cover, yourMixes) } +
            byGenre.filter { g -> daily.none { it.genre == g.genre } }.map { it.item(text(R.string.auto_group_by_genre)) } +
            decadeMixes(albums.await()).map { it.item(text(R.string.auto_group_decades)) }
    }

    private suspend fun playlists(): List<MediaItem> {
        val liked = folder(LIKED, text(R.string.auto_liked), text(R.string.auto_liked_subtitle), null, playable = true, type = MediaMetadata.MEDIA_TYPE_PLAYLIST)
        val covers = catching { repo.collectionCovers() }.getOrDefault(emptyMap())
        return listOf(liked) + repo.playlists().map { p ->
            folder(
                "playlist|${p.id}", p.name, quantity(R.plurals.common_tracks, p.trackCount),
                p.cover ?: covers["playlist:${p.id}"]?.firstOrNull(), playable = true, type = MediaMetadata.MEDIA_TYPE_PLAYLIST,
            )
        }
    }

    /** Les morceaux qu'un conteneur fait jouer. */
    suspend fun tracks(container: String): List<Track> {
        when (container) {
            RECENT -> return repo.tracksInOrder(repo.recent().map { it.path }.distinct().take(30))
            LIKED -> return repo.likedTracks()
        }
        val id = AutoId(container)
        return when (id.kind) {
            "album" -> id.fields(2).let { (lib, albumId) -> repo.album(lib.toLong(), albumId).second }
            "playlist" -> repo.playlist(id.value.toLong()).second
            "artist" -> id.fields(2).let { (lib, artistId) ->
                repo.artistPage(lib.toLong(), artistId).let { it.allTracks.ifEmpty { it.topTracks } }
            }
            "genre" -> repo.genreTracks(id.value).shuffled()
            "mix" -> id.fields(3).let { (kind, genre, decade) -> repo.mix(kind, genre.ifEmpty { null }, decade.toIntOrNull()) }
            "perso" -> repo.mix("perso", playlist = id.value.toLong())
            "path" -> repo.tracksByPaths(listOf(id.value))
            else -> emptyList()
        }
    }

    /** Ce que lance un choix dans la voiture : un morceau joue sa liste à partir de lui. */
    suspend fun resolve(mediaId: String): Pair<List<Track>, Int> {
        val id = AutoId(mediaId)
        if (id.kind == "tp") {
            val (index, path, container) = id.fields(3)
            val chosen = Uri.decode(path)
            val tracks = tracks(container)
            // Le même morceau à l'index noté, sinon là où il est passé ; sorti de la liste : lui seul
            val at = index.toIntOrNull()?.takeIf { tracks.getOrNull(it)?.path == chosen }
                ?: tracks.indexOfFirst { it.path == chosen }.takeIf { it >= 0 }
                ?: return repo.tracksByPaths(listOf(chosen)) to 0
            return tracks to at
        }
        // Ancien format (« t|index|conteneur »), que la voiture peut encore avoir gardé
        if (id.kind == "t") {
            val (index, container) = id.fields(2)
            return tracks(container) to (index.toIntOrNull() ?: 0)
        }
        return tracks(mediaId) to 0
    }

    suspend fun search(query: String): List<MediaItem> {
        if (query.isBlank()) return emptyList()
        val lib = catching { repo.libraryId() }.getOrNull()
        return repo.search(query).mapNotNull { r ->
            when (r.type) {
                "track" -> r.path?.let { playable("path|$it", r.title, r.subtitle, r.thumbnailPath, type = MediaMetadata.MEDIA_TYPE_MUSIC) }
                "album" -> (r.libraryId ?: lib)?.let { folder("album|$it|${r.id}", r.title, r.subtitle, r.thumbnailPath, playable = true, type = MediaMetadata.MEDIA_TYPE_ALBUM) }
                "artist" -> (r.libraryId ?: lib)?.let { folder("artist|$it|${r.id}", r.title, r.subtitle, r.thumbnailPath, playable = true, childStyle = GRID, type = MediaMetadata.MEDIA_TYPE_ARTIST) }
                else -> null
            }
        }.onEach { known[it.mediaId] = it }
    }

    /** « Ok Google, mets … sur RustMusic » : le meilleur résultat, sinon tout mélangé. */
    suspend fun playFromSearch(query: String): Pair<List<Track>, Int> {
        val results = if (query.isBlank()) emptyList() else repo.search(query)
        val tracks = results.filter { it.type == "track" }.mapNotNull { it.path }
        val best = results.firstOrNull { it.type == "artist" || it.type == "album" }
        val lib = catching { repo.libraryId() }.getOrNull()
        return when {
            best?.type == "artist" && lib != null && results.indexOf(best) == 0 -> tracks("artist|${best.libraryId ?: lib}|${best.id}").shuffled() to 0
            best?.type == "album" && lib != null && results.indexOf(best) == 0 -> tracks("album|${best.libraryId ?: lib}|${best.id}") to 0
            tracks.isNotEmpty() -> repo.tracksByPaths(tracks.take(50)) to 0
            best != null && lib != null -> tracks("${best.type}|${best.libraryId ?: lib}|${best.id}") to 0
            else -> repo.mix("hasard").shuffled() to 0
        }
    }

    // ─── Éléments ───

    private fun folder(
        id: String, title: String, subtitle: String? = null, art: String? = null,
        playable: Boolean = false, childStyle: Int = LIST, type: Int = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
    ) = MediaItem.Builder().setMediaId(id).setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title).setSubtitle(subtitle).setArtist(subtitle)
            .setArtworkUri(ArtworkProvider.uriFor(art))
            .setIsBrowsable(true).setIsPlayable(playable).setMediaType(type)
            .setExtras(Bundle().apply {
                putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE, childStyle)
                putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE, childStyle)
            })
            .build(),
    ).build()

    private fun playable(id: String, title: String, subtitle: String?, art: String?, group: String? = null, type: Int = MediaMetadata.MEDIA_TYPE_PLAYLIST) =
        MediaItem.Builder().setMediaId(id).setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title).setSubtitle(subtitle).setArtist(subtitle)
                .setArtworkUri(ArtworkProvider.uriFor(art))
                .setIsBrowsable(false).setIsPlayable(true).setMediaType(type)
                .apply { if (group != null) setExtras(Bundle().apply { putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, group) }) }
                .build(),
        ).build()

    private fun trackId(index: Int, t: Track, container: String) = "tp|$index|${Uri.encode(t.path)}|$container"

    private fun trackItem(id: String, t: Track, group: String? = null) = MediaItem.Builder().setMediaId(id).setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(t.title).setArtist(t.artist).setSubtitle(t.artist).setAlbumTitle(t.album)
            .setDurationMs(t.duration?.let { (it * 1000).toLong() })
            .setArtworkUri(ArtworkProvider.uriFor(t.thumbnailPath))
            .setIsBrowsable(false).setIsPlayable(true).setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .apply { if (group != null) setExtras(Bundle().apply { putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, group) }) }
            .build(),
    ).build()

    companion object {
        const val ROOT = "root"
        const val HOME = "home"
        const val MIXES = "mixes"
        const val PLAYLISTS = "playlists"
        const val LIBRARY = "library"
        const val ALBUMS = "albums"
        const val ARTISTS = "artists"
        const val GENRES = "genres"
        const val RECENT = "recent"
        const val LIKED = "liked"
        private const val LIST = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
        private const val GRID = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
    }
}

/**
 * Un identifiant « genre|champ|… » de [AutoLibrary] : [kind] avant le premier « | » (vide s'il n'y
 * en a pas : « root », « liked »…), puis [value], le reste tel quel.
 */
private class AutoId(id: String) {
    val kind: String = if ('|' in id) id.substringBefore('|') else ""
    val value: String = id.substringAfter('|', "")

    /** Les [n] champs de [value] ; le dernier garde ses « | » (un chemin, un conteneur). */
    fun fields(n: Int): List<String> = value.split('|', limit = n)
}
