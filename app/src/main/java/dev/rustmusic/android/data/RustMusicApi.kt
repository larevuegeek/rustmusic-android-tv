package dev.rustmusic.android.data

import kotlinx.serialization.json.JsonElement
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

/** Les routes de RustMusic Server utilisées par l'application (préfixe `/api`). */
interface RustMusicApi {

    // ─── Session ───

    @POST("api/auth/login")
    suspend fun login(@Body body: LoginRequest): Envelope<LoginData>

    @POST("api/auth/2fa/verify")
    suspend fun verifyTwoFactor(@Body body: TwoFactorRequest): Envelope<LoginData>

    @POST("api/auth/pairing/claim")
    suspend fun claimPairing(@Body body: PairingClaimRequest): Envelope<LoginData>

    @POST("api/auth/logout")
    suspend fun logout(@Body body: RefreshRequest): Envelope<JsonElement>

    @GET("api/account/me")
    suspend fun me(): Envelope<MeResponse>

    // ─── Bibliothèque ───

    @GET("api/libraries")
    suspend fun libraries(): Envelope<List<Library>>

    @GET("api/libraries/search")
    suspend fun search(@Query("q") q: String, @Query("limit") limit: Int = 40): Envelope<List<SearchResult>>

    @GET("api/libraries/{id}/tracks")
    suspend fun tracks(
        @Path("id") libraryId: Long,
        @Query("offset") offset: Int,
        @Query("limit") limit: Int,
        @Query("sort_by") sortBy: String? = null,
        @Query("sort_dir") sortDir: String? = null,
        @Query("favorites") favorites: Boolean? = null,
        @Query("genre") genre: String? = null,
    ): Envelope<PaginatedTracks>

    @GET("api/libraries/{id}/tracks/{trackId}")
    suspend fun track(@Path("id") libraryId: Long, @Path("trackId") trackId: String): Envelope<Track>

    @GET("api/libraries/{id}/albums")
    suspend fun albums(@Path("id") libraryId: Long): Envelope<List<Album>>

    @GET("api/libraries/{id}/albums/{albumId}")
    suspend fun album(@Path("id") libraryId: Long, @Path("albumId") albumId: String): Envelope<Album>

    @GET("api/libraries/{id}/albums/{albumId}/tracks")
    suspend fun albumTracks(@Path("id") libraryId: Long, @Path("albumId") albumId: String): Envelope<List<Track>>

    @GET("api/libraries/{id}/artists")
    suspend fun artists(@Path("id") libraryId: Long): Envelope<List<Artist>>

    @GET("api/libraries/{id}/artists/{artistId}")
    suspend fun artist(@Path("id") libraryId: Long, @Path("artistId") artistId: String): Envelope<Artist>

    @GET("api/libraries/{id}/artist-tracks/{artistId}")
    suspend fun artistTracks(
        @Path("id") libraryId: Long,
        @Path("artistId") artistId: String,
        @Query("limit") limit: Int = 500,
        @Query("offset") offset: Int = 0,
    ): Envelope<PaginatedTracks>

    @GET("api/libraries/{id}/artist-albums/{artistId}")
    suspend fun artistAlbums(@Path("id") libraryId: Long, @Path("artistId") artistId: String): Envelope<List<Album>>

    @POST("api/covers/artists/{artistId}/fetch")
    suspend fun fetchArtistPortrait(@Path("artistId") artistId: String, @Body body: ArtistFetchRequest): Envelope<JsonElement>

    @POST("api/libraries/{id}/pins/artists/{artistId}")
    suspend fun pinArtist(@Path("id") libraryId: Long, @Path("artistId") artistId: String): Envelope<JsonElement>

    @DELETE("api/libraries/{id}/pins/artists/{artistId}")
    suspend fun unpinArtist(@Path("id") libraryId: Long, @Path("artistId") artistId: String): Envelope<JsonElement>

    @GET("api/libraries/{id}/artist-similar/{artistId}")
    suspend fun similarArtists(
        @Path("id") libraryId: Long,
        @Path("artistId") artistId: String,
        @Query("limit") limit: Int = 12,
    ): Envelope<List<Artist>>

    @GET("api/libraries/{id}/genres")
    suspend fun genres(@Path("id") libraryId: Long): Envelope<List<Genre>>

    @GET("api/libraries/{id}/genre-tracks")
    suspend fun genreTracks(@Path("id") libraryId: Long, @Query("genre") genre: String): Envelope<List<Track>>

    @GET("api/libraries/{id}/mix-genres")
    suspend fun mixGenres(@Path("id") libraryId: Long): Envelope<List<GenreMix>>

    @GET("api/libraries/{id}/mix")
    suspend fun mix(
        @Path("id") libraryId: Long,
        @Query("kind") kind: String,
        @Query("genre") genre: String? = null,
        @Query("decade") decade: Int? = null,
        @Query("limit") limit: Int = 60,
    ): Envelope<List<Track>>

    @GET("api/libraries/{id}/pins")
    suspend fun pins(@Path("id") libraryId: Long): Envelope<List<LibraryPin>>

    @GET("api/libraries/sidebar/covers")
    suspend fun collectionCovers(): Envelope<List<CollectionCovers>>

    @POST("api/libraries/played")
    suspend fun markPlayed(@Body body: PathRequest): Envelope<JsonElement>

    // ─── Playlists, favoris ───

    @GET("api/playlists")
    suspend fun playlists(): Envelope<List<Playlist>>

    @GET("api/playlists/{id}")
    suspend fun playlist(@Path("id") id: Long): Envelope<Playlist>

    @GET("api/playlists/{id}/tracks")
    suspend fun playlistTracks(@Path("id") id: Long): Envelope<List<Track>>

    @POST("api/playlists")
    suspend fun createPlaylist(@Body body: PlaylistRequest): Envelope<JsonElement>

    @POST("api/playlists/{id}/tracks")
    suspend fun addToPlaylist(@Path("id") id: Long, @Body body: PlaylistTrackRequest): Envelope<JsonElement>

    @GET("api/playlists/{id}/items")
    suspend fun playlistItems(@Path("id") id: Long): Envelope<List<PlaylistItem>>

    @DELETE("api/playlists/items/{itemId}")
    suspend fun deletePlaylistItem(@Path("itemId") itemId: Long): Envelope<JsonElement>

    @PUT("api/playlists/{id}")
    suspend fun updatePlaylist(@Path("id") id: Long, @Body body: PlaylistUpdate): Envelope<JsonElement>

    @PUT("api/playlists/{id}/pinned")
    suspend fun setPlaylistPinned(@Path("id") id: Long, @Body body: PinnedRequest): Envelope<JsonElement>

    @DELETE("api/playlists/{id}")
    suspend fun deletePlaylist(@Path("id") id: Long): Envelope<JsonElement>

    @GET("api/playlists/smart/vocabulary")
    suspend fun smartVocabulary(): Envelope<SmartVocabulary>

    @GET("api/playlists/smart/{id}/rules")
    suspend fun smartRules(@Path("id") id: Long): Envelope<SmartRules>

    @POST("api/playlists/smart/count")
    suspend fun smartCount(@Body body: SmartRulesBody): Envelope<Long>

    @POST("api/playlists/smart/preview")
    suspend fun smartPreview(@Body body: SmartRulesBody): Envelope<List<SmartPreviewRow>>

    @POST("api/playlists/smart")
    suspend fun createSmart(@Body body: SmartPlaylistRequest): Envelope<JsonElement>

    @PUT("api/playlists/smart/{id}")
    suspend fun updateSmart(@Path("id") id: Long, @Body body: SmartPlaylistRequest): Envelope<JsonElement>

    @GET("api/playlists/liked/tracks")
    suspend fun likedTracks(): Envelope<List<Track>>

    @POST("api/playlists/liked")
    suspend fun like(@Body body: PathRequest): Envelope<JsonElement>

    @POST("api/playlists/liked/remove")
    suspend fun unlike(@Body body: PathRequest): Envelope<JsonElement>

    // ─── Lecture ───

    @GET("api/playback/recent")
    suspend fun recent(): Envelope<List<RecentFile>>

    @POST("api/playback/recent")
    suspend fun addRecent(@Body body: PathRequest): Envelope<JsonElement>

    @POST("api/playback/tracks")
    suspend fun tracksByPaths(@Body body: PathsRequest): Envelope<List<Track>>

    @GET("api/tags")
    suspend fun fileTags(@Query("path") path: String): Envelope<FileTagFields>

    @GET("api/libraries/file-tags")
    suspend fun fileInfo(@Query("path") path: String): Envelope<FileInfo>

    @GET("api/tags/lyrics")
    suspend fun lyrics(@Query("path") path: String): Envelope<Lyrics>

    @GET("api/libraries/{id}/dirs")
    suspend fun libraryDirs(@Path("id") libraryId: Long): Envelope<List<LibraryDir>>

    @GET("api/libraries/{id}/folders")
    suspend fun folder(@Path("id") libraryId: Long, @Query("path") path: String): Envelope<List<DirEntry>>

    @GET("api/libraries/{id}/folder-tracks")
    suspend fun folderTracks(@Path("id") libraryId: Long, @Query("path") path: String): Envelope<List<Track>>

    // ─── Réglages : sécurité ───

    @GET("api/auth/sessions")
    suspend fun sessions(): Envelope<List<DeviceSession>>

    @DELETE("api/auth/sessions/{id}")
    suspend fun revokeSession(@Path("id") id: String): Envelope<JsonElement>

    @GET("api/auth/2fa")
    suspend fun twoFactor(): Envelope<TwoFactorStatus>

    @PUT("api/auth/password")
    suspend fun changePassword(@Body body: ChangePasswordRequest): Envelope<JsonElement>

    // ─── Réglages : suivi d'écoute ───

    @GET("api/scrobble")
    suspend fun scrobbleState(): Envelope<ScrobbleState>

    @PUT("api/scrobble/listenbrainz")
    suspend fun listenbrainzConnect(@Body body: TokenRequest): Envelope<JsonElement>

    @DELETE("api/scrobble/listenbrainz")
    suspend fun listenbrainzDisconnect(): Envelope<JsonElement>

    @PUT("api/scrobble/listenbrainz/now-playing")
    suspend fun listenbrainzNowPlaying(@Body body: ToggleRequest): Envelope<JsonElement>

    @POST("api/scrobble/lastfm/begin")
    suspend fun lastfmBegin(@Body body: LastfmBeginRequest): Envelope<String>

    @POST("api/scrobble/lastfm/finish")
    suspend fun lastfmFinish(): Envelope<String?>

    @POST("api/scrobble/lastfm/cancel")
    suspend fun lastfmCancel(): Envelope<JsonElement>

    @DELETE("api/scrobble/lastfm")
    suspend fun lastfmDisconnect(): Envelope<JsonElement>

    @PUT("api/scrobble/lastfm/now-playing")
    suspend fun lastfmNowPlaying(@Body body: ToggleRequest): Envelope<JsonElement>

    @POST("api/scrobble/now-playing")
    suspend fun scrobbleNowPlaying(@Body body: PathRequest): Envelope<JsonElement>

    @POST("api/scrobble/listen")
    suspend fun scrobbleListen(@Body body: ListenRequest): Envelope<JsonElement>

    // ─── Réglages : statistiques ───

    @GET("api/libraries/{id}/stats")
    suspend fun libraryStats(@Path("id") libraryId: Long): Envelope<LibraryStats>

    @GET("api/libraries/{id}/last-scan")
    suspend fun lastScan(@Path("id") libraryId: Long): Envelope<String?>

    // ─── Lecteurs du réseau (administrateurs) ───

    @GET("api/network/settings")
    suspend fun networkSettings(): Envelope<NetworkSettings>

    @PUT("api/network/settings")
    suspend fun saveNetworkSettings(@Body body: NetworkSettings): Envelope<NetworkSettings>

    /** Recherche des appareils (environ 3 s). */
    @GET("api/network/devices")
    suspend fun networkDevices(): Envelope<List<NetworkDevice>>

    @PUT("api/network/device")
    suspend fun selectNetworkDevice(@Body body: NetworkDeviceRequest): Envelope<NetworkStatus>

    @GET("api/network")
    suspend fun networkStatus(): Envelope<NetworkStatus>

    @POST("api/network/play")
    suspend fun networkPlay(@Body body: NetworkPlayRequest): Envelope<NetworkStatus>

    @POST("api/network/enqueue")
    suspend fun networkEnqueue(@Body body: NetworkEnqueueRequest): Envelope<NetworkStatus>

    @POST("api/network/toggle")
    suspend fun networkToggle(): Envelope<NetworkStatus>

    @POST("api/network/next")
    suspend fun networkNext(): Envelope<NetworkStatus>

    @POST("api/network/previous")
    suspend fun networkPrevious(): Envelope<NetworkStatus>

    @POST("api/network/stop")
    suspend fun networkStop(): Envelope<NetworkStatus>

    @PUT("api/network/seek")
    suspend fun networkSeek(@Body body: NetworkSeekRequest): Envelope<NetworkStatus>

    @PUT("api/network/volume")
    suspend fun networkVolume(@Body body: NetworkVolumeRequest): Envelope<NetworkStatus>

    @POST("api/network/queue/{index}")
    suspend fun networkJump(@Path("index") index: Int): Envelope<NetworkStatus>
}
