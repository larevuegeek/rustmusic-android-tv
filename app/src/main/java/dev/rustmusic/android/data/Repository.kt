package dev.rustmusic.android.data

import dev.rustmusic.android.R
import dev.rustmusic.android.text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Accès à la bibliothèque du profil actif, avec un petit cache mémoire pour les listes
 * lourdes (albums, artistes) et l'état « aimé » des morceaux.
 */
class Repository(private val client: ApiClient, private val store: SessionStore, offlineDir: File) {

    private val api get() = client.api
    private val offline = OfflineSnapshots(offlineDir, store)

    private var albumsCache: Pair<Long, List<Album>>? = null
    private var artistsCache: Pair<Long, List<Artist>>? = null
    private var librariesCache: List<Library>? = null

    private val _liked = MutableStateFlow<Set<String>>(emptySet())
    /** Chemins des morceaux aimés. */
    val liked: StateFlow<Set<String>> = _liked.asStateFlow()

    private val _playlistsVersion = MutableStateFlow(0)
    val playlistsVersion: StateFlow<Int> = _playlistsVersion.asStateFlow()

    private val _pinsVersion = MutableStateFlow(0)
    /** Change quand un épinglé change : l'accueil et la bibliothèque relisent les leurs. */
    val pinsVersion: StateFlow<Int> = _pinsVersion.asStateFlow()

    fun clearCaches() {
        albumsCache = null; artistsCache = null; librariesCache = null
        synchronized(mixCache) { mixCache.clear() }
        _liked.value = emptySet()
    }

    private suspend fun <T> io(block: suspend () -> T): T = withContext(Dispatchers.IO) { block() }

    /** Les morceaux de la bibliothèque [lib], leurs « j'aime » retenus. */
    private fun List<Track>.inLibrary(lib: Long): List<Track> = map { it.copy(libraryId = lib) }.also(::rememberLikes)

    // ─── Reprise et hors ligne ───

    /** La file de lecture, gardée à chaque changement pour la reprendre sans réseau. */
    fun saveQueue(tracks: List<Track>) = offline.saveQueue(tracks)

    /** Le morceau en cours de cette file et sa position. */
    fun savePlaybackPoint(point: PlaybackPoint) = offline.savePlaybackPoint(point)

    /**
     * La dernière écoute sur ce téléphone : la file, le morceau et sa position (ce que montre le
     * widget). Null si rien n'est gardé, ou si le morceau n'est plus dans la file.
     */
    fun localResume(): LocalResume? = offline.localResume()?.pastEnd()

    /**
     * La reprise depuis l'historique du serveur : les dernières écoutes, en commençant par la plus
     * récente, à sa position. Si ce morceau n'est plus dans la bibliothèque, le suivant depuis le
     * début (la position notée était la sienne). Null si rien à reprendre ou serveur injoignable.
     */
    suspend fun resumeQueue(): LocalResume? = catching {
        val recent = recent().distinctBy { it.path }.take(20)
        val last = recent.firstOrNull() ?: return@catching null
        val tracks = tracksInOrder(recent.map { it.path })
        if (tracks.isEmpty()) return@catching null
        if (tracks[0].path == last.path) LocalResume(tracks, 0, (last.lastPosition * 1000).toLong()).pastEnd()
        else LocalResume(tracks, 0, 0)
    }.getOrNull()

    /**
     * Une écoute arrêtée à la fin du morceau (il est allé au bout) ne se reprend pas là : la touche
     * lecture n'aurait plus rien à jouer. On repart du suivant, ou du début s'il n'y en a pas.
     */
    private fun LocalResume.pastEnd(): LocalResume {
        val seconds = tracks.getOrNull(index)?.duration ?: return this
        if (positionMs < (seconds * 1000).toLong() - 3_000) return this
        return if (index + 1 < tracks.size) LocalResume(tracks, index + 1, 0) else LocalResume(tracks, index, 0)
    }

    // ─── Compte, bibliothèques ───

    suspend fun me(): MeResponse = io { api.me().unwrap() }

    suspend fun libraries(force: Boolean = false): List<Library> = io {
        if (!force) librariesCache?.let { return@io it }
        api.libraries().unwrap().also { librariesCache = it }
    }

    /** La bibliothèque active (choisie, sinon celle par défaut, sinon la première). */
    suspend fun activeLibrary(): Library? {
        val all = libraries()
        val chosen = store.current.libraryId
        return all.firstOrNull { it.id == chosen } ?: all.firstOrNull { it.isDefault } ?: all.firstOrNull()
    }

    suspend fun libraryId(): Long = activeLibrary()?.id ?: throw ApiException(text(R.string.data_err_no_library))

    // ─── Albums, artistes, morceaux ───

    suspend fun albums(force: Boolean = false): List<Album> = io {
        val lib = libraryId()
        albumsCache?.takeIf { !force && it.first == lib }?.let { return@io it.second }
        api.albums(lib).unwrap().also { albumsCache = lib to it }
    }

    suspend fun recentlyAdded(limit: Int = 24): List<Album> =
        albums().filter { !it.participation }.sortedByDescending { it.createdAt ?: "" }.take(limit)

    suspend fun album(libraryId: Long, albumId: String): Pair<Album, List<Track>> = io {
        coroutineScope {
            val album = async { api.album(libraryId, albumId).unwrap() }
            val tracks = async { api.albumTracks(libraryId, albumId).unwrap() }
            album.await() to tracks.await().inLibrary(libraryId)
        }
    }

    suspend fun artists(force: Boolean = false): List<Artist> = io {
        val lib = libraryId()
        artistsCache?.takeIf { !force && it.first == lib }?.let { return@io it.second }
        api.artists(lib).unwrap().also { artistsCache = lib to it }
    }

    /** L'artiste seul (nom, portrait), sans ses morceaux ni ses albums. */
    suspend fun artist(libraryId: Long, artistId: String): Artist = io { api.artist(libraryId, artistId).unwrap() }

    data class ArtistPage(
        val artist: Artist,
        val topTracks: List<Track>,
        val albums: List<Album>,
        val appearsOn: List<Album>,
        val similar: List<Artist>,
        val allTracks: List<Track>,
    )

    /** La page d'un artiste : ses morceaux, ses albums et ses artistes proches (qui peuvent manquer). */
    suspend fun artistPage(libraryId: Long, artistId: String): ArtistPage = io {
        coroutineScope {
            val artist = async { api.artist(libraryId, artistId).unwrap() }
            val tracks = async { api.artistTracks(libraryId, artistId).unwrap().tracks }
            val albums = async { api.artistAlbums(libraryId, artistId).unwrap() }
            val similar = async { catching { api.similarArtists(libraryId, artistId).unwrap() }.getOrDefault(emptyList()) }
            val all = tracks.await().inLibrary(libraryId)
            val allAlbums = albums.await().sortedByDescending { it.year ?: 0 }
            ArtistPage(
                artist = artist.await(),
                topTracks = all.sortedWith(compareByDescending<Track> { it.playCount }.thenByDescending { it.rating ?: 0.0 }).take(10),
                albums = allAlbums.filter { !it.participation },
                appearsOn = allAlbums.filter { it.participation },
                similar = similar.await(),
                allTracks = all,
            )
        }
    }

    /** Cherche en ligne le portrait d'un artiste qui n'en a pas ; rend le nouveau chemin s'il a changé. */
    suspend fun fetchArtistPortrait(libraryId: Long, artist: Artist): String? = io {
        catching { api.fetchArtistPortrait(artist.id, ArtistFetchRequest(artist.name, libraryId)) }
        catching { artist(libraryId, artist.id).thumbnailPath }.getOrNull()?.takeIf { it != artist.thumbnailPath }
    }

    suspend fun setArtistPinned(libraryId: Long, artistId: String, pinned: Boolean) = io {
        if (pinned) api.pinArtist(libraryId, artistId).requireValid() else api.unpinArtist(libraryId, artistId).requireValid()
        _pinsVersion.update { it + 1 }
    }

    /** Les épinglés de la bibliothèque active ; une liste vide si on ne peut pas les lire. */
    suspend fun pins(): List<LibraryPin> = catching { pins(libraryId()) }.getOrDefault(emptyList())

    /** Les épinglés de [libraryId] ; une liste vide si on ne peut pas les lire. */
    suspend fun pins(libraryId: Long): List<LibraryPin> = io { catching { api.pins(libraryId).unwrap() }.getOrDefault(emptyList()) }

    suspend fun tracksPage(offset: Int, limit: Int = 100, sortBy: String = "title", sortDir: String = "asc"): PaginatedTracks = io {
        val lib = libraryId()
        api.tracks(lib, offset, limit, sortBy = sortBy, sortDir = sortDir).unwrap().let { page ->
            page.copy(tracks = page.tracks.inLibrary(lib))
        }
    }

    suspend fun track(libraryId: Long, trackId: String): Track = io {
        api.track(libraryId, trackId).unwrap().copy(libraryId = libraryId)
    }

    suspend fun tracksByPaths(paths: List<String>): List<Track> = io {
        if (paths.isEmpty()) emptyList()
        else try {
            libraryId().let { lib -> api.tracksByPaths(PathsRequest(paths)).unwrap().map { it.copy(libraryId = it.libraryId ?: lib) } }
        } catch (e: IOException) {
            // Hors ligne : les morceaux de la dernière file de lecture gardée sur le téléphone
            val known = offline.queue().associateBy { it.path }
            paths.mapNotNull { known[it] }.ifEmpty { throw e }
        }
    }

    /**
     * Les morceaux de [paths], dans leur ordre : un même chemin peut y revenir plusieurs fois, alors
     * que le serveur ne le rend qu'une fois. Un chemin introuvable est sauté. [bySuffix] : un chemin
     * peut aussi finir par celui du morceau (la file d'un lecteur du réseau).
     */
    suspend fun tracksInOrder(paths: List<String>, bySuffix: Boolean = false): List<Track> {
        val found = tracksByPaths(paths.distinct())
        val byPath = found.associateBy { it.path }
        return paths.mapNotNull { p -> byPath[p] ?: if (bySuffix) found.firstOrNull { p.endsWith(it.path) } else null }
    }

    suspend fun genres(): List<Genre> = io { api.genres(libraryId()).unwrap() }

    suspend fun genreTracks(genre: String): List<Track> = io {
        val lib = libraryId()
        api.genreTracks(lib, genre).unwrap().inLibrary(lib)
    }

    suspend fun search(q: String): List<SearchResult> = io { api.search(q).unwrap() }

    // ─── Mix ───

    suspend fun mixGenres(): List<GenreMix> = io { catching { api.mixGenres(libraryId()).unwrap() }.getOrDefault(emptyList()) }

    /** Les tirages déjà faits : la carte d'un mix montre les pochettes de ce qu'on lira. */
    private val mixCache = HashMap<String, List<Track>>()

    /** Oublie les tirages : les prochains seront refaits (« Nouveaux tirages »). */
    fun forgetMixes() = synchronized(mixCache) { mixCache.clear() }

    /**
     * Le tirage d'un mix, gardé jusqu'au prochain « Nouveau tirage ». « perso » : un de vos mix
     * ([playlist]), que le serveur retire à chaque demande.
     */
    suspend fun mix(kind: String, genre: String? = null, decade: Int? = null, fresh: Boolean = false, playlist: Long? = null): List<Track> = io {
        val lib = libraryId()
        val key = "$lib:$kind:$genre:$decade:$playlist"
        if (!fresh) synchronized(mixCache) { mixCache[key] }?.let { return@io it }
        val tracks = if (kind == "perso" && playlist != null) api.playlistTracks(playlist).unwrap().also(::rememberLikes)
        else api.mix(lib, kind, genre, decade).unwrap().inLibrary(lib)
        tracks.also { synchronized(mixCache) { mixCache[key] = it } }
    }

    /** Vos mix : les playlists auto marquées « mix ». */
    suspend fun customMixes(): List<Playlist> = io { api.playlists().unwrap().filter { it.isMix } }

    suspend fun smartVocabulary(): SmartVocabulary = io { api.smartVocabulary().unwrap() }

    suspend fun mixRules(id: Long): SmartRules = io { api.smartRules(id).unwrap() }

    /** Combien de titres suivent ces règles (tous, sans tirage). */
    suspend fun countRules(rules: SmartRules): Long = io { api.smartCount(SmartRulesBody(rules.copy(limit = null))).unwrap() }

    /** Les premiers titres d'un tirage d'essai, complets (pochette, lecture). */
    suspend fun previewRules(rules: SmartRules, count: Int = 5): List<Track> = io {
        tracksInOrder(api.smartPreview(SmartRulesBody(rules)).unwrap().map { it.path }.take(count))
    }

    /** Crée (sans [id]) ou modifie un mix ; rend son identifiant. */
    suspend fun saveMix(id: Long?, name: String, color: String, rules: SmartRules): Long? = io {
        val body = SmartPlaylistRequest(name, color, "music", rules)
        val res = if (id == null) api.createSmart(body) else api.updateSmart(id, body)
        res.requireValid(text(R.string.data_err_mix_refused))
        _playlistsVersion.update { it + 1 }
        if (id != null) synchronized(mixCache) { mixCache.keys.removeAll { it.endsWith(":$id") } }
        id ?: res.data.idOrNull()
    }

    // ─── Playlists et favoris ───

    /** Les playlists (vos mix sont à part, dans l'onglet Mix). */
    suspend fun playlists(): List<Playlist> = io { api.playlists().unwrap().filter { !it.isMix } }

    suspend fun collectionCovers(): Map<String, List<String>> = io {
        catching { api.collectionCovers().unwrap().associate { it.key to it.covers } }.getOrDefault(emptyMap())
    }

    suspend fun playlist(id: Long): Pair<Playlist, List<Track>> = io {
        coroutineScope {
            val p = async { api.playlist(id).unwrap() }
            val t = async { api.playlistTracks(id).unwrap() }
            p.await() to t.await().also(::rememberLikes)
        }
    }

    suspend fun likedTracks(): List<Track> = io {
        api.likedTracks().unwrap().also { tracks -> _liked.value = tracks.map { it.path }.toSet() }
    }

    suspend fun refreshLikes() { catching { likedTracks() } }

    suspend fun setLiked(track: Track, liked: Boolean) = io {
        _liked.update { if (liked) it + track.path else it - track.path }
        try {
            if (liked) api.like(PathRequest(track.path)).requireValid() else api.unlike(PathRequest(track.path)).requireValid()
        } catch (e: Exception) {
            _liked.update { if (liked) it - track.path else it + track.path }
            throw e
        }
    }

    private fun rememberLikes(tracks: List<Track>) {
        val fav = tracks.filter { it.favorite }.map { it.path }
        if (fav.isNotEmpty()) _liked.update { it + fav }
    }

    suspend fun createPlaylist(name: String): Long? = io {
        val res = api.createPlaylist(PlaylistRequest(name = name, color = "#10b981", icon = "music")).unwrap()
        _playlistsVersion.update { it + 1 }
        res.idOrNull()
    }

    suspend fun addToPlaylist(playlistId: Long, track: Track) = addToPlaylist(playlistId, listOf(track))

    /**
     * Ajoute [tracks] à la playlist, dans l'ordre. Le serveur n'ajoute qu'un titre par requête ; les
     * listes ne se relisent qu'une fois, à la fin (même si un ajout échoue en route).
     */
    suspend fun addToPlaylist(playlistId: Long, tracks: List<Track>) = io {
        var added = 0
        try {
            for (track in tracks) {
                api.addToPlaylist(playlistId, PlaylistTrackRequest(trackId = track.id)).requireValid()
                added++
            }
        } finally {
            if (added > 0) _playlistsVersion.update { it + 1 }
        }
    }

    /** Retire de la playlist le titre à la position [index] (ou, à défaut, sa première occurrence). */
    suspend fun removeFromPlaylist(playlistId: Long, track: Track, index: Int) = io {
        val items = api.playlistItems(playlistId).unwrap().sortedBy { it.sortIndex }
        fun same(i: PlaylistItem) = i.path == track.path || i.trackId == track.id
        val item = items.getOrNull(index)?.takeIf(::same) ?: items.firstOrNull(::same) ?: throw ApiException(text(R.string.data_err_track_not_in_playlist))
        api.deletePlaylistItem(item.itemId).requireValid()
        _playlistsVersion.update { it + 1 }
    }

    suspend fun updatePlaylist(id: Long, name: String, description: String?, color: String, icon: String) = io {
        api.updatePlaylist(id, PlaylistUpdate(name, description?.takeIf { it.isNotBlank() }, color, icon.ifBlank { "lucide:list-music" })).requireValid()
        _playlistsVersion.update { it + 1 }
    }

    suspend fun setPlaylistPinned(id: Long, pinned: Boolean) = io {
        api.setPlaylistPinned(id, PinnedRequest(pinned)).requireValid()
        _playlistsVersion.update { it + 1 }
    }

    suspend fun deletePlaylist(id: Long) = io {
        api.deletePlaylist(id).requireValid(text(R.string.data_err_delete_refused))
        _playlistsVersion.update { it + 1 }
    }

    // ─── Écoute ───

    /** Les écoutes récentes ; sans réseau, les dernières gardées sur le téléphone. */
    suspend fun recent(): List<RecentFile> = io {
        catching { api.recent().unwrap() }
            .onSuccess { offline.saveRecent(it) }
            .getOrElse { offline.recent() }
    }

    suspend fun reportStarted(track: Track) = io { catching { api.addRecent(PathRequest(track.path)) } }

    suspend fun reportPlayed(track: Track) = io { catching { api.markPlayed(PathRequest(track.path)) } }

    /** Suivi d'écoute (ListenBrainz, Last.fm) : le serveur ne fait rien si aucun service n'est relié. */
    suspend fun scrobbleNowPlaying(track: Track) = io { catching { api.scrobbleNowPlaying(PathRequest(track.path)) } }
    suspend fun scrobbleListen(track: Track, startedAtSec: Long) = io { catching { api.scrobbleListen(ListenRequest(track.path, startedAtSec)) } }

    suspend fun lyrics(path: String): Lyrics? = io { catching { api.lyrics(path).data }.getOrNull() }

    /** Les paroles, en distinguant leur absence (`null`, réponse 404) d'un serveur injoignable (échec). */
    suspend fun lyricsResult(path: String): Result<Lyrics?> = io {
        catching { api.lyrics(path).data }.recoverCatching { e ->
            if (e is retrofit2.HttpException && e.code() == 404) null else throw e
        }
    }

    /** Tags du fichier et infos disque, lus en parallèle ; chacun peut manquer sans gêner l'autre. */
    suspend fun trackDetails(path: String): TrackDetails = io {
        coroutineScope {
            val tags = async { catching { api.fileTags(path).data }.getOrNull() }
            val file = async { catching { api.fileInfo(path).data }.getOrNull() }
            TrackDetails(tags.await(), file.await())
        }
    }

    // ─── Dossiers ───

    /**
     * Le contenu d'un dossier ; sans chemin, la racine : le dossier importé s'il n'y en a qu'un,
     * sinon la liste des dossiers importés. Les fichiers deviennent des morceaux de la bibliothèque.
     */
    suspend fun folder(path: String?): FolderView = io {
        val lib = libraryId()
        val dirs = api.libraryDirs(lib).unwrap()
        val root = dirs.singleOrNull()?.path
        val target = path ?: root
        if (target == null) {
            return@io FolderView(lib, dirs.map { it.path }, null, dirs.map { DirEntry(it.name, it.path, isDir = true, preview = FolderPreview(trackCount = it.totalFiles)) }, emptyList())
        }
        val entries = api.folder(lib, target).unwrap()
        val files = entries.filter { !it.isDir }.map { it.path }
        FolderView(lib, dirs.map { it.path }, target, entries.filter { it.isDir }, tracksInOrder(files))
    }

    /** Tous les morceaux sous un dossier, sous-dossiers compris. */
    suspend fun folderTracks(path: String): List<Track> = io {
        val lib = libraryId()
        api.folderTracks(lib, path).unwrap().map { it.copy(libraryId = lib) }
    }

    // ─── Réglages ───

    suspend fun sessions(): List<DeviceSession> = io { api.sessions().unwrap() }
    suspend fun revokeSession(id: String) = io { api.revokeSession(id).requireValid() }
    suspend fun twoFactor(): TwoFactorStatus = io { api.twoFactor().unwrap() }
    suspend fun changePassword(current: String, password: String) = io { api.changePassword(ChangePasswordRequest(current, password)).requireValid() }

    suspend fun scrobbleState(): ScrobbleState = io { api.scrobbleState().unwrap() }
    suspend fun listenbrainzConnect(token: String) = io { api.listenbrainzConnect(TokenRequest(token.trim())).requireValid() }
    suspend fun listenbrainzDisconnect() = io { api.listenbrainzDisconnect().requireValid() }
    suspend fun listenbrainzNowPlaying(on: Boolean) = io { api.listenbrainzNowPlaying(ToggleRequest(on)).requireValid() }
    suspend fun lastfmBegin(): String = io { api.lastfmBegin(LastfmBeginRequest()).unwrap() }
    /** Le nom du compte Last.fm une fois l'autorisation donnée, null tant qu'elle ne l'est pas. */
    suspend fun lastfmFinish(): String? = io { api.lastfmFinish().data }
    suspend fun lastfmCancel() = io { catching { api.lastfmCancel() } }
    suspend fun lastfmDisconnect() = io { api.lastfmDisconnect().requireValid() }
    suspend fun lastfmNowPlaying(on: Boolean) = io { api.lastfmNowPlaying(ToggleRequest(on)).requireValid() }

    suspend fun libraryStats(): Pair<LibraryStats, String?> = io {
        val lib = libraryId()
        coroutineScope {
            val stats = async { api.libraryStats(lib).unwrap() }
            val scan = async { catching { api.lastScan(lib).data }.getOrNull() }
            stats.await() to scan.await()
        }
    }
}
