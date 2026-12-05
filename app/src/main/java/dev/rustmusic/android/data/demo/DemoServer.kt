package dev.rustmusic.android.data.demo

import android.content.res.AssetManager
import android.os.Build
import dev.rustmusic.android.R
import dev.rustmusic.android.data.AppJson
import dev.rustmusic.android.data.AppSession
import dev.rustmusic.android.data.CollectionCovers
import dev.rustmusic.android.data.DeviceSession
import dev.rustmusic.android.data.DirEntry
import dev.rustmusic.android.data.Envelope
import dev.rustmusic.android.data.FileInfo
import dev.rustmusic.android.data.FileTagFields
import dev.rustmusic.android.data.FolderPreview
import dev.rustmusic.android.data.Genre
import dev.rustmusic.android.data.GenreMix
import dev.rustmusic.android.data.Library
import dev.rustmusic.android.data.LibraryDir
import dev.rustmusic.android.data.LibraryPin
import dev.rustmusic.android.data.LibraryStats
import dev.rustmusic.android.data.LoginData
import dev.rustmusic.android.data.MeResponse
import dev.rustmusic.android.data.NameCount
import dev.rustmusic.android.data.NetworkSettings
import dev.rustmusic.android.data.NetworkStatus
import dev.rustmusic.android.data.PaginatedTracks
import dev.rustmusic.android.data.PathRequest
import dev.rustmusic.android.data.PathsRequest
import dev.rustmusic.android.data.Playlist
import dev.rustmusic.android.data.PlaylistItem
import dev.rustmusic.android.data.PlaylistRequest
import dev.rustmusic.android.data.PlaylistTrackRequest
import dev.rustmusic.android.data.PlaylistUpdate
import dev.rustmusic.android.data.PinnedRequest
import dev.rustmusic.android.data.Profil
import dev.rustmusic.android.data.RecentFile
import dev.rustmusic.android.data.ScrobbleState
import dev.rustmusic.android.data.SearchResult
import dev.rustmusic.android.data.ServerInfo
import dev.rustmusic.android.data.SmartField
import dev.rustmusic.android.data.SmartOperator
import dev.rustmusic.android.data.SmartPlaylistRequest
import dev.rustmusic.android.data.SmartPreviewRow
import dev.rustmusic.android.data.SmartRule
import dev.rustmusic.android.data.SmartRules
import dev.rustmusic.android.data.SmartRulesBody
import dev.rustmusic.android.data.SmartVocabulary
import dev.rustmusic.android.data.Track
import dev.rustmusic.android.data.TwoFactorStatus
import dev.rustmusic.android.data.UserData
import dev.rustmusic.android.text
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.serializer
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.buffer
import java.text.Normalizer
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * Le serveur de démonstration, dans l'app : il répond aux requêtes adressées à [HOST] comme le
 * ferait RustMusic Server, à partir du [DemoCatalog]. Les pochettes viennent des assets, la musique
 * est composée à la volée ([DemoSong]). Ce qu'on fait pendant la démo (titres aimés, playlists,
 * écoutes) vit en mémoire et repart de zéro au lancement suivant.
 */
class DemoServer(private val assets: AssetManager) : Interceptor {

    private val catalog by lazy { DemoCatalog.load(assets) }
    private val lock = Any()

    // ─── État de la démo ───

    private class DemoPlaylist(
        val id: Long,
        var name: String,
        var description: String? = null,
        var color: String,
        var icon: String,
        val items: MutableList<Pair<Long, String>> = mutableListOf(),
        var pinned: Boolean = true,
        var rules: SmartRules? = null,
        var isMix: Boolean = false,
    )

    private class Recent(val trackId: String, var at: Instant, var position: Double)

    private var ready = false
    private val plays = HashMap<String, Long>()
    private val liked = LinkedHashSet<String>()
    private val recents = ArrayList<Recent>()
    private val playlists = ArrayList<DemoPlaylist>()
    private val pinnedArtists = LinkedHashSet<String>()
    private var nextId = 100L
    private val songs = object : LinkedHashMap<String, DemoSong>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, DemoSong>?) = size > 6
    }

    private fun ensureState() {
        if (ready) return
        ready = true
        val now = Instant.now()
        catalog.tracks.forEach { plays[it.id] = it.playCount }
        catalog.file.liked.mapNotNullTo(liked) { catalog.byRef[it]?.path }
        catalog.file.recent.forEachIndexed { k, ref ->
            val track = catalog.byRef[ref] ?: return@forEachIndexed
            // Le premier : en cours d'écoute (« Reprendre l'écoute ») ; les autres, finis
            val position = if (k == 0) (track.duration ?: 60.0) * 0.35 else 0.0
            recents += Recent(track.id, now.minus(20L + k * 95L, ChronoUnit.MINUTES), position)
        }
        catalog.file.playlists.forEach { p ->
            playlists += DemoPlaylist(p.id, p.name, null, p.color, p.icon, p.tracks.mapNotNull { ref -> catalog.byRef[ref]?.id }.map { (nextId++) to it }.toMutableList())
        }
        pinnedArtists += catalog.file.pinnedArtists
    }

    // ─── Requêtes ───

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.host != HOST) return chain.proceed(request)
        return try {
            synchronized(lock) {
                ensureState()
                route(request)
            }
        } catch (e: Exception) {
            respond(request, 500, error(e.message ?: "demo"))
        }
    }

    private fun route(request: Request): Response {
        val segments = request.url.pathSegments.filter { it.isNotEmpty() }
        if (segments.firstOrNull() != "api") return respond(request, 404, error("not found"))
        val p = segments.drop(1)
        val method = request.method
        val q = { name: String -> request.url.queryParameter(name) }
        val lib = catalog.libraryId

        fun body(): String = request.body?.let { b -> Buffer().also { b.writeTo(it) }.readUtf8() } ?: "{}"
        fun <T> parse(serializer: KSerializer<T>): T = AppJson.decodeFromString(serializer, body())

        return when {
            // Flux et images
            p.firstOrNull() == "stream" && p.size == 2 -> stream(request, p[1])
            p == listOf("covers") -> cover(request, q("path"))

            // Serveur et compte
            p == listOf("server") -> ok(request, ServerInfo("rustmusic-server", text(R.string.demo_server_name), "demo", 1, true, "demo"))
            p.getOrNull(0) == "auth" && p.getOrNull(1) in setOf("login", "pairing", "2fa") && method == "POST" ->
                ok(request, LoginData(session = AppSession(sessionId = "demo", accessToken = "demo", refreshToken = "demo")))
            p == listOf("auth", "logout") -> done(request)
            p == listOf("auth", "sessions") -> ok(request, listOf(DeviceSession("demo", "mobile", Build.MODEL, current = true, createdAt = Instant.now().toString(), lastUsedAt = Instant.now().toString())))
            p == listOf("auth", "2fa") -> ok(request, TwoFactorStatus())
            p == listOf("account", "me") -> ok(request, MeResponse(UserData("demo", "demo", displayName = text(R.string.demo_user)), listOf(Profil(PROFIL_ID, text(R.string.demo_user), color = "#22c55e", isActive = true))))

            // Bibliothèque
            p == listOf("libraries") -> ok(request, listOf(Library(lib, text(R.string.demo_library), totalTracks = catalog.tracks.size.toLong(), totalAlbums = catalog.albums.size.toLong(), totalArtists = catalog.artists.size.toLong(), isDefault = true)))
            p == listOf("libraries", "search") -> ok(request, search(q("q").orEmpty(), q("limit")?.toIntOrNull() ?: 40))
            p == listOf("libraries", "sidebar", "covers") -> ok(request, playlists.map { pl -> CollectionCovers("playlist:${pl.id}", tracksOf(pl).mapNotNull { it.thumbnailPath }.distinct().take(4)) })
            p == listOf("libraries", "played") -> { parse(PathRequest.serializer()).path.let { path -> trackByPath(path)?.let { plays[it.id] = (plays[it.id] ?: 0) + 1 } }; done(request) }
            p == listOf("libraries", "file-tags") -> ok(request, trackByPath(q("path").orEmpty())?.let { FileInfo(it.path.substringAfterLast('/'), it.fileSize) } ?: FileInfo())
            p.getOrNull(0) == "libraries" && p.size >= 3 -> library(request, p.drop(2), q)

            // Écoute
            p == listOf("playback", "recent") && method == "GET" -> ok(request, recents.sortedByDescending { it.at }.mapIndexedNotNull { k, r -> recentFile(k + 1L, r) })
            p == listOf("playback", "recent") -> { touchRecent(parse(PathRequest.serializer()).path); done(request) }
            p == listOf("playback", "tracks") -> ok(request, parse(PathsRequest.serializer()).paths.mapNotNull { trackByPath(it)?.live() })
            p == listOf("tags") -> ok(request, trackByPath(q("path").orEmpty())?.let { FileTagFields(albumArtist = it.albumArtist, year = it.year, totalTracks = catalog.tracks.count { t -> t.albumId == it.albumId }, totalDiscs = 1) } ?: FileTagFields())
            p == listOf("tags", "lyrics") -> done(request)

            // Playlists
            p.getOrNull(0) == "playlists" -> playlistsRoute(request, p.drop(1), ::body)

            // Suivi d'écoute, lecteurs du réseau : rien à relier dans la démo
            p == listOf("scrobble") -> ok(request, ScrobbleState())
            p.getOrNull(0) == "scrobble" && p.getOrNull(1) in setOf("now-playing", "listen") -> done(request)
            p.getOrNull(0) == "scrobble" || p == listOf("auth", "password") -> respond(request, 200, error(text(R.string.demo_unavailable)))
            p == listOf("network", "settings") && method == "GET" -> ok(request, NetworkSettings())
            p == listOf("network", "devices") -> ok(request, emptyList<String>())
            p.getOrNull(0) == "network" -> ok(request, NetworkStatus())

            method == "GET" -> respond(request, 404, error("not found"))
            else -> done(request)
        }
    }

    private fun library(request: Request, p: List<String>, q: (String) -> String?): Response {
        val all = catalog.tracks.map { it.live() }
        return when {
            p == listOf("tracks") -> {
                var list = all
                if (q("favorites") == "true") list = list.filter { it.favorite }
                q("genre")?.let { g -> list = list.filter { it.genre == g } }
                list = when (q("sort_by")) {
                    "artist" -> list.sortedBy { norm(it.artist.orEmpty()) }
                    "album" -> list.sortedBy { norm(it.album.orEmpty()) }
                    "year" -> list.sortedBy { it.year }
                    "duration" -> list.sortedBy { it.duration }
                    "play_count" -> list.sortedBy { it.playCount }
                    else -> list.sortedBy { norm(it.title) }
                }
                if (q("sort_dir") == "desc") list = list.reversed()
                val offset = q("offset")?.toIntOrNull() ?: 0
                val limit = q("limit")?.toIntOrNull() ?: 100
                ok(request, PaginatedTracks(list.drop(offset).take(limit), list.size.toLong()))
            }
            p.size == 2 && p[0] == "tracks" -> all.firstOrNull { it.id == p[1] }?.let { ok(request, it) } ?: missing(request)
            p == listOf("albums") -> ok(request, catalog.albums)
            p.size == 2 && p[0] == "albums" -> catalog.albums.firstOrNull { it.id == p[1] }?.let { ok(request, it) } ?: missing(request)
            p.size == 3 && p[0] == "albums" && p[2] == "tracks" -> ok(request, all.filter { it.albumId == p[1] })
            p == listOf("artists") -> ok(request, catalog.artists)
            p.size == 2 && p[0] == "artists" -> catalog.artists.firstOrNull { it.id == p[1] }?.let { ok(request, it) } ?: missing(request)
            p.size == 2 && p[0] == "artist-tracks" -> all.filter { it.artistId == p[1] }.sortedByDescending { it.playCount }.let { ok(request, PaginatedTracks(it, it.size.toLong())) }
            p.size == 2 && p[0] == "artist-albums" -> ok(request, catalog.albums.filter { it.artistId == p[1] }.sortedByDescending { it.year })
            p.size == 2 && p[0] == "artist-similar" -> {
                val similar = catalog.file.artists.firstOrNull { it.id == p[1] }?.similar.orEmpty()
                ok(request, catalog.artists.filter { it.id in similar })
            }
            p.size == 3 && p[0] == "pins" && p[1] == "artists" -> {
                if (request.method == "DELETE") pinnedArtists.remove(p[2]) else pinnedArtists.add(p[2])
                done(request)
            }
            p == listOf("pins") -> ok(request, pinnedArtists.mapNotNull { id ->
                catalog.artists.firstOrNull { it.id == id }?.let { LibraryPin("artist", it.id, it.name, null, it.thumbnailPath) }
            })
            p == listOf("genres") -> ok(request, catalog.albums.groupBy { it.genre.orEmpty() }.map { (name, albums) ->
                Genre(name, albums.size.toLong(), albums.sumOf { it.totalTracks }, albums.mapNotNull { it.thumbnailPath }, albums.map { it.artist }.distinct())
            })
            p == listOf("genre-tracks") -> ok(request, all.filter { it.genre == q("genre") })
            p == listOf("mix-genres") -> ok(request, all.groupBy { it.genre.orEmpty() }.map { (name, list) ->
                GenreMix(name, list.size.toLong(), list.mapNotNull { it.artistId }.distinct().size.toLong())
            })
            p == listOf("mix") -> {
                val limit = q("limit")?.toIntOrNull() ?: 60
                val list = when (q("kind")) {
                    "oublies" -> all.sortedBy { it.playCount }.take(12).shuffled()
                    "hires" -> all.filter { (it.bitsPerSample ?: 0) > 16 || (it.sampleRate ?: 0) > 48000 }.shuffled()
                    "genre" -> all.filter { it.genre == q("genre") }.shuffled()
                    "decennie" -> q("decade")?.toIntOrNull()?.let { d -> all.filter { (it.year?.toIntOrNull() ?: 0) / 10 * 10 == d } }.orEmpty().shuffled()
                    else -> all.shuffled()
                }
                ok(request, list.take(limit))
            }
            p == listOf("stats") -> ok(request, LibraryStats(
                totalTracks = all.size.toLong(), totalAlbums = catalog.albums.size.toLong(), totalArtists = catalog.artists.size.toLong(),
                totalGenres = all.mapNotNull { it.genre }.distinct().size.toLong(), totalDurationSec = all.sumOf { it.duration ?: 0.0 },
                totalSizeBytes = all.sumOf { it.fileSize ?: 0 }, totalPlayCount = all.sumOf { it.playCount }, formats = listOf(NameCount("WAV", all.size.toLong())),
            ))
            p == listOf("last-scan") -> ok(request, Instant.now().minus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString())
            p == listOf("dirs") -> ok(request, listOf(LibraryDir("1", DemoCatalog.ROOT, text(R.string.demo_library), all.size.toLong())))
            p == listOf("folders") -> ok(request, folder(q("path") ?: DemoCatalog.ROOT, all))
            p == listOf("folder-tracks") -> q("path").orEmpty().trimEnd('/').let { dir -> ok(request, all.filter { it.path.startsWith("$dir/") }) }
            request.method == "GET" -> missing(request)
            else -> done(request)
        }
    }

    private fun playlistsRoute(request: Request, p: List<String>, body: () -> String): Response {
        val method = request.method
        fun <T> parse(serializer: KSerializer<T>): T = AppJson.decodeFromString(serializer, body())
        fun find(id: String) = id.toLongOrNull()?.let { n -> playlists.firstOrNull { it.id == n } }
        return when {
            p.isEmpty() && method == "GET" -> ok(request, playlists.map { it.toApi() })
            p.isEmpty() -> {
                val r = parse(PlaylistRequest.serializer())
                val pl = DemoPlaylist(nextId++, r.name.trim(), r.description, r.color, r.icon)
                playlists += pl
                ok(request, JsonObject(mapOf("id" to JsonPrimitive(pl.id))))
            }
            p == listOf("liked", "tracks") -> ok(request, liked.toList().reversed().mapNotNull { trackByPath(it)?.live() })
            p == listOf("liked") -> { liked += parse(PathRequest.serializer()).path; done(request) }
            p == listOf("liked", "remove") -> { liked -= parse(PathRequest.serializer()).path; done(request) }
            p.size == 2 && p[0] == "items" && method == "DELETE" -> {
                val itemId = p[1].toLongOrNull()
                playlists.forEach { pl -> pl.items.removeAll { it.first == itemId } }
                done(request)
            }
            p == listOf("smart", "vocabulary") -> ok(request, VOCABULARY)
            p == listOf("smart", "count") -> ok(request, evaluate(parse(SmartRulesBody.serializer()).rules.copy(limit = null)).size.toLong())
            p == listOf("smart", "preview") -> ok(request, evaluate(parse(SmartRulesBody.serializer()).rules).map { SmartPreviewRow(it.path) })
            p == listOf("smart") -> {
                val r = parse(SmartPlaylistRequest.serializer())
                val pl = DemoPlaylist(nextId++, r.name.trim(), null, r.color, r.icon, rules = r.rules, isMix = r.isMix)
                playlists += pl
                ok(request, JsonPrimitive(pl.id))
            }
            p.size == 2 && p[0] == "smart" -> {
                val r = parse(SmartPlaylistRequest.serializer())
                find(p[1])?.apply { name = r.name.trim(); color = r.color; icon = r.icon; rules = r.rules }
                done(request)
            }
            p.size == 3 && p[0] == "smart" && p[2] == "rules" -> find(p[1])?.rules?.let { ok(request, it) } ?: missing(request)
            p.size == 1 -> {
                val pl = find(p[0]) ?: return missing(request)
                when (method) {
                    "GET" -> ok(request, pl.toApi())
                    "PUT" -> { parse(PlaylistUpdate.serializer()).let { pl.name = it.name.trim(); pl.description = it.description; pl.color = it.color; pl.icon = it.icon }; done(request) }
                    "DELETE" -> { playlists.remove(pl); done(request) }
                    else -> done(request)
                }
            }
            p.size == 2 -> {
                val pl = find(p[0]) ?: return missing(request)
                when (p[1]) {
                    "tracks" -> if (method == "GET") ok(request, tracksOf(pl)) else {
                        val r = parse(PlaylistTrackRequest.serializer())
                        val track = r.trackId?.let { id -> catalog.tracks.firstOrNull { it.id == id } } ?: r.path?.let(::trackByPath)
                        if (track != null) pl.items += (nextId++) to track.id
                        done(request)
                    }
                    "items" -> ok(request, pl.items.mapIndexed { k, (itemId, trackId) ->
                        PlaylistItem(itemId, k.toLong(), trackId, catalog.tracks.firstOrNull { it.id == trackId }?.path)
                    })
                    "pinned" -> { pl.pinned = parse(PinnedRequest.serializer()).pinned; done(request) }
                    else -> missing(request)
                }
            }
            method == "GET" -> missing(request)
            else -> done(request)
        }
    }

    // ─── Données ───

    private fun Track.live() = copy(favorite = path in liked, playCount = plays[id] ?: playCount)

    private fun trackByPath(path: String) = catalog.tracks.firstOrNull { it.path == path }

    private fun tracksOf(pl: DemoPlaylist): List<Track> =
        pl.rules?.let { evaluate(it) } ?: pl.items.mapNotNull { (_, id) -> catalog.tracks.firstOrNull { it.id == id }?.live() }

    private fun DemoPlaylist.toApi(): Playlist {
        val list = tracksOf(this)
        return Playlist(
            id, name, description, color, icon, cover = list.firstOrNull()?.thumbnailPath, trackCount = list.size.toLong(),
            duration = list.sumOf { it.duration ?: 0.0 }.toLong(), isSmart = rules != null, isMix = isMix, pinned = pinned,
        )
    }

    private fun recentFile(id: Long, r: Recent): RecentFile? {
        val t = catalog.tracks.firstOrNull { it.id == r.trackId } ?: return null
        return RecentFile(id, t.path, r.at.truncatedTo(ChronoUnit.SECONDS).toString(), r.position, t.title, t.artist, t.album, t.duration, t.thumbnailPath)
    }

    private fun touchRecent(path: String) {
        val track = trackByPath(path) ?: return
        recents.removeAll { it.trackId == track.id }
        recents.add(0, Recent(track.id, Instant.now(), 0.0))
        while (recents.size > 30) recents.removeAt(recents.lastIndex)
    }

    private fun search(text: String, limit: Int): List<SearchResult> {
        val needle = norm(text.trim())
        if (needle.isEmpty()) return emptyList()
        val artists = catalog.artists.filter { norm(it.name).contains(needle) }
            .map { SearchResult(it.id, "artist", it.name, null, it.thumbnailPath, libraryId = catalog.libraryId) }
        val albums = catalog.albums.filter { norm(it.title).contains(needle) || norm(it.artist).contains(needle) }
            .map { SearchResult(it.id, "album", it.title, it.artist, it.thumbnailPath, libraryId = catalog.libraryId) }
        val tracks = catalog.tracks.filter { norm(it.title).contains(needle) || norm(it.artist.orEmpty()).contains(needle) || norm(it.album.orEmpty()).contains(needle) }
            .map { SearchResult(it.id, "track", it.title, it.artist, it.thumbnailPath, it.path, catalog.libraryId) }
        return (artists + albums + tracks).take(limit)
    }

    /** La vue Dossiers : artistes, puis albums, puis fichiers. */
    private fun folder(path: String, all: List<Track>): List<DirEntry> {
        val dir = path.trimEnd('/')
        val inside = all.filter { it.path.startsWith("$dir/") }
        val children = inside.groupBy { it.path.removePrefix("$dir/").substringBefore('/', missingDelimiterValue = "") }
        val folders = children.filterKeys { it.isNotEmpty() }.map { (name, list) ->
            DirEntry(
                name, "$dir/$name", isDir = true,
                preview = FolderPreview(
                    covers = list.mapNotNull { it.thumbnailPath }.distinct().take(4), trackCount = list.size.toLong(),
                    albumCount = list.mapNotNull { it.albumId }.distinct().size.toLong(), bestFormat = "WAV",
                    bestBits = list.maxOf { it.bitsPerSample ?: 16 }, bestRate = list.maxOf { it.sampleRate ?: 44100 },
                ),
            )
        }.sortedBy { norm(it.name) }
        val files = inside.filter { it.path.substringBeforeLast('/') == dir }.map {
            DirEntry(it.path.substringAfterLast('/'), it.path, false, it.title, it.artist, it.duration, it.thumbnailPath, it.id)
        }
        return folders + files
    }

    // ─── Mix et playlists intelligentes ───

    private fun evaluate(rules: SmartRules): List<Track> {
        var list = catalog.tracks.map { it.live() }.filter { matches(it, rules.match, rules.rules) }
        val limit = rules.limit
        if (limit != null) {
            list = when (val sort = limit.sort) {
                null, "random" -> list.shuffled()
                else -> list.sortedBy { field(it, sort)?.let { v -> v.toDoubleOrNull()?.let { d -> "%015.3f".format(d) } ?: norm(v) } ?: "" }
                    .let { if (limit.desc) it.reversed() else it }
            }
            limit.count?.let { list = list.take(it) }
        }
        return list
    }

    private fun matches(track: Track, match: String?, rules: List<SmartRule>): Boolean {
        if (rules.isEmpty()) return true
        val results = rules.map { rule ->
            if (rule.isGroup) matches(track, rule.match, rule.rules.orEmpty()) else matches(track, rule)
        }
        return if (match == "any") results.any { it } else results.all { it }
    }

    private fun matches(track: Track, rule: SmartRule): Boolean {
        val key = rule.field ?: return true
        val raw = field(track, key)
        val value = norm(raw.orEmpty())
        val arg = (rule.value as? JsonPrimitive)?.contentOrNull?.let(::norm).orEmpty()
        val num = raw?.toDoubleOrNull()
        val argNum = (rule.value as? JsonPrimitive)?.doubleOrNull
        return when (rule.op) {
            "contains" -> value.contains(arg)
            "not_contains" -> !value.contains(arg)
            "is" -> value == arg
            "is_not" -> value != arg
            "starts_with" -> value.startsWith(arg)
            "ends_with" -> value.endsWith(arg)
            "is_empty" -> raw.isNullOrBlank()
            "is_not_empty" -> !raw.isNullOrBlank()
            "eq" -> num != null && num == argNum
            "neq" -> num == null || num != argNum
            "gt" -> num != null && argNum != null && num > argNum
            "gte" -> num != null && argNum != null && num >= argNum
            "lt" -> num != null && argNum != null && num < argNum
            "lte" -> num != null && argNum != null && num <= argNum
            "between" -> {
                val bounds = (rule.value as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull }
                num != null && bounds != null && bounds.size == 2 && num >= bounds.min() && num <= bounds.max()
            }
            "is_true" -> raw == "true"
            "is_false" -> raw != "true"
            else -> true
        }
    }

    private fun field(t: Track, key: String): String? = when (key) {
        "title" -> t.title
        "artist" -> t.artist
        "album" -> t.album
        "album_artist" -> t.albumArtist
        "genre" -> t.genre
        "year" -> t.year
        "audio_format" -> t.audioFormat
        "extension" -> t.extension
        "filename" -> t.path.substringAfterLast('/')
        "path" -> t.path
        "duration" -> t.duration?.toString()
        "play_count" -> t.playCount.toString()
        "track_number" -> t.trackNumber?.toString()
        "disc_number" -> t.discNumber.toString()
        "bitrate" -> t.bitrate?.toString()
        "sample_rate" -> t.sampleRate?.toString()
        "bits_per_sample" -> t.bitsPerSample?.toString()
        "channels" -> t.channels?.toString()
        "file_size" -> t.fileSize?.toString()
        "favorite" -> t.favorite.toString()
        "is_available" -> "true"
        else -> null
    }

    // ─── Musique et images ───

    private fun stream(request: Request, trackId: String): Response {
        val sound = catalog.sounds[trackId] ?: return missing(request)
        val song = songs.getOrPut(trackId) { DemoSong(sound.seed, sound.style, sound.duration, sound.rate, sound.bits) }
        val total = song.totalBytes
        val range = request.header("Range")?.let { Regex("bytes=(\\d*)-(\\d*)").find(it) }
        val from = range?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val to = range?.groupValues?.get(2)?.toLongOrNull()?.coerceAtMost(total - 1) ?: (total - 1)
        if (from >= total) {
            return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(416).message("Range Not Satisfiable")
                .header("Content-Range", "bytes */$total").body(ByteArray(0).toResponseBody(null)).build()
        }
        val length = to - from + 1
        val body = object : ResponseBody() {
            override fun contentType() = WAV
            override fun contentLength() = length
            override fun source(): BufferedSource = song.source(from, to + 1).buffer()
        }
        return Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
            .code(if (range != null) 206 else 200).message(if (range != null) "Partial Content" else "OK")
            .header("Accept-Ranges", "bytes")
            .header("Content-Length", length.toString())
            .apply { if (range != null) header("Content-Range", "bytes $from-$to/$total") }
            .body(body)
            .build()
    }

    private fun cover(request: Request, path: String?): Response {
        val safe = path?.takeIf { it.matches(Regex("(covers|artists)/[a-z0-9-]+\\.jpg")) } ?: return missing(request)
        val bytes = runCatching { assets.open("demo/$safe").use { it.readBytes() } }.getOrNull() ?: return missing(request)
        return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .header("Cache-Control", "max-age=31536000")
            .body(bytes.toResponseBody(JPEG)).build()
    }

    // ─── Réponses ───

    private inline fun <reified T> ok(request: Request, data: T): Response =
        respond(request, 200, AppJson.encodeToString(serializer<Envelope<T>>(), Envelope(valid = true, data = data)))

    private fun done(request: Request) = respond(request, 200, """{"valid":true,"data":null}""")

    private fun missing(request: Request) = respond(request, 404, error("not found"))

    private fun error(message: String): String =
        AppJson.encodeToString(serializer<Envelope<JsonElement>>(), Envelope(valid = false, data = JsonNull, errors = mapOf("demo" to message)))

    private fun respond(request: Request, code: Int, json: String): Response =
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message(if (code == 200) "OK" else "Error")
            .body(json.toResponseBody(JSON)).build()

    companion object {
        /** L'adresse du serveur de démo : jamais résolue, chaque requête reste dans l'app. */
        const val HOST = "demo.rustmusic.invalid"
        const val URL = "http://$HOST"

        /**
         * Le profil de la démo. Ce que l'app garde sur le téléphone (file de lecture, écoutes
         * récentes) est rangé par numéro de profil : un numéro qu'aucun vrai serveur ne donne,
         * pour que la démo ne reprenne jamais la file d'une vraie session, ni l'inverse.
         */
        const val PROFIL_ID = 990_001L

        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val WAV = "audio/wav".toMediaType()
        private val JPEG = "image/jpeg".toMediaType()

        /** Comparaison sans casse ni accents. */
        private fun norm(s: String): String =
            Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()

        /** Les champs et opérateurs des mix, comme les décrit RustMusic Server (`get_rule_vocabulary`). */
        private val VOCABULARY: SmartVocabulary by lazy {
            fun ops(vararg o: Triple<String, String, Int>) = o.map { SmartOperator(it.first, it.second, it.third) }
            val text = ops(
                Triple("contains", "contient", 1), Triple("not_contains", "ne contient pas", 1), Triple("is", "est", 1),
                Triple("is_not", "n'est pas", 1), Triple("starts_with", "commence par", 1), Triple("ends_with", "finit par", 1),
                Triple("is_empty", "est vide", 0), Triple("is_not_empty", "n'est pas vide", 0), Triple("in_top_played", "parmi les N plus écoutés", 1),
            )
            val number = ops(
                Triple("eq", "égal à", 1), Triple("neq", "différent de", 1), Triple("gt", "supérieur à", 1), Triple("gte", "au moins", 1),
                Triple("lt", "inférieur à", 1), Triple("lte", "au plus", 1), Triple("between", "entre", 2),
                Triple("is_empty", "est vide", 0), Triple("is_not_empty", "n'est pas vide", 0),
            )
            val date = ops(
                Triple("before", "avant le", 1), Triple("after", "après le", 1), Triple("in_last", "dans les N derniers jours", 1),
                Triple("not_in_last", "pas depuis N jours", 1), Triple("is_empty", "est vide", 0), Triple("is_not_empty", "n'est pas vide", 0),
            )
            val bool = ops(Triple("is_true", "est vrai", 0), Triple("is_false", "est faux", 0))
            val fields = listOf(
                "title" to "Titre", "artist" to "Artiste", "album" to "Album", "album_artist" to "Artiste d'album", "genre" to "Genre",
                "year" to "Année", "audio_format" to "Format", "extension" to "Extension", "filename" to "Nom de fichier", "path" to "Chemin",
            ).map { SmartField(it.first, "text", it.second) } + listOf(
                "duration" to "Durée (s)", "rating" to "Notation", "play_count" to "Écoutes", "track_number" to "N° de piste",
                "disc_number" to "N° de disque", "bitrate" to "Débit", "sample_rate" to "Fréquence", "bits_per_sample" to "Bits",
                "channels" to "Canaux", "file_size" to "Taille",
            ).map { SmartField(it.first, "number", it.second) } + listOf(
                SmartField("created_at", "date", "Date d'ajout"), SmartField("last_played_at", "date", "Dernière écoute"),
                SmartField("favorite", "bool", "Favori"), SmartField("is_available", "bool", "Fichier présent"),
            )
            SmartVocabulary(fields, mapOf("text" to text, "number" to number, "date" to date, "bool" to bool))
        }
    }
}
