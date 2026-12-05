package dev.rustmusic.android.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.annotation.StringRes
import dev.rustmusic.android.R
import dev.rustmusic.android.app
import dev.rustmusic.android.data.Album
import dev.rustmusic.android.data.Artist
import dev.rustmusic.android.data.Track
import dev.rustmusic.android.data.catching
import dev.rustmusic.android.ui.AlbumRoute
import dev.rustmusic.android.ui.ArtistRoute
import dev.rustmusic.android.ui.LocalNav
import dev.rustmusic.android.ui.MixRoute
import dev.rustmusic.android.ui.components.Artwork
import dev.rustmusic.android.ui.components.Load
import dev.rustmusic.android.ui.components.Mosaic
import dev.rustmusic.android.ui.components.coverShadow
import dev.rustmusic.android.ui.components.formatCount
import dev.rustmusic.android.ui.components.quality
import dev.rustmusic.android.ui.components.rememberLoad
import dev.rustmusic.android.ui.theme.SoftWhite
import dev.rustmusic.android.ui.theme.parseColor
import dev.rustmusic.android.ui.tv.ButtonKind
import dev.rustmusic.android.ui.tv.ContentStart
import dev.rustmusic.android.ui.tv.CoverCard
import dev.rustmusic.android.ui.tv.Dim
import dev.rustmusic.android.ui.tv.FocusMemory
import dev.rustmusic.android.ui.tv.QualityChip
import dev.rustmusic.android.ui.tv.SectionTitle
import dev.rustmusic.android.ui.tv.SleeveWithVinyl
import dev.rustmusic.android.ui.tv.StatusScreen
import dev.rustmusic.android.ui.tv.TvButton
import dev.rustmusic.android.ui.tv.TvRow
import dev.rustmusic.android.ui.tv.mixBrush
import dev.rustmusic.android.ui.tv.rememberFocusMemory
import dev.rustmusic.android.ui.tv.remembered
import dev.rustmusic.android.ui.tv.sora
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** Chargement d'une page : progression, erreur avec « Réessayer », ou [content]. */
@Composable
private fun <T> Loading(state: Load<T>, reload: () -> Unit, content: @Composable (T) -> Unit) = when (state) {
    is Load.Loading -> StatusScreen(loading = true)
    is Load.Failed -> StatusScreen(message = state.message, onRetry = reload)
    is Load.Ok -> content(state.value)
}

@Composable
private fun Meta(text: String) = Text(text, color = Dim, style = sora(13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)

/** Les deux boutons de lecture, communs à toutes les collections. */
@Composable
private fun PlayButtons(tracks: List<Track>, memory: FocusMemory) {
    val nav = LocalNav.current
    TvButton(stringResource(R.string.detail_play), { nav.play(tracks) }, Modifier.remembered(memory, "play"), Icons.Rounded.PlayArrow, ButtonKind.Accent)
    TvButton(stringResource(R.string.detail_shuffle), { nav.play(tracks, shuffle = true) }, Modifier.remembered(memory, "shuffle"), Icons.Rounded.Shuffle)
}

private val AlbumKinds = mapOf(
    "album" to R.string.detail_kind_album, "ep" to R.string.detail_kind_ep, "single" to R.string.detail_kind_single,
    "compilation" to R.string.detail_kind_compilation, "live" to R.string.detail_kind_live,
)

/** « 12 titres » : le nombre groupé selon la langue, puis le mot accordé. */
@Composable
private fun trackCount(n: Int): String = pluralStringResource(R.plurals.common_tracks, n, formatCount(n.toLong()))

// ─── Album ───

private data class AlbumData(val album: Album, val tracks: List<Track>, val artist: Artist?)

@Composable
fun AlbumScreen(libraryId: Long, id: String) {
    val app = LocalContext.current.app
    val nav = LocalNav.current
    val memory = rememberFocusMemory()
    val loaded = rememberLoad("album:$libraryId:$id", library = false) {
        coroutineScope {
            val page = async { app.repository.album(libraryId, id) }
            val (album, tracks) = page.await()
            val artist = album.artistId?.let { a -> catching { app.repository.artist(libraryId, a) }.getOrNull() }
            AlbumData(album, tracks, artist)
        }
    }
    Loading(loaded.state, loaded.reload) { d ->
        FocusOnLoad(memory, true, "play")
        val a = d.album
        CollectionPage(
            d.tracks, memory,
            backdrop = { PosterBackdrop(a.cover, a.title) },
            header = {
                PosterHeader(
                    eyebrow = listOfNotNull(stringResource(AlbumKinds[a.albumType.lowercase()] ?: R.string.detail_kind_album), a.year?.toString()).joinToString(" · "),
                    title = a.title,
                    byline = {
                        val unknown = stringResource(R.string.detail_unknown_artist)
                        Byline(a.artist.ifBlank { unknown }, d.artist?.thumbnailPath, a.artistId?.let { artistId -> { nav.open(ArtistRoute(libraryId, artistId)) } })
                    },
                    meta = {
                        Meta(listOfNotNull(a.genre, trackCount(d.tracks.size), totalDuration(d.tracks)).joinToString(" · "))
                        QualityChip(a.quality() ?: d.tracks.firstOrNull()?.quality())
                    },
                    buttons = { PlayButtons(d.tracks, memory) },
                    art = { SleeveWithVinyl(a.cover, a.title, 232.dp) },
                )
            },
        )
    }
}

// ─── Playlist, titres aimés, genre, mix ───

@Composable
fun PlaylistScreen(id: Long) {
    val app = LocalContext.current.app
    val memory = rememberFocusMemory()
    val loaded = rememberLoad("playlist:$id", library = false) { app.repository.playlist(id) }
    Loading(loaded.state, loaded.reload) { (p, tracks) ->
        FocusOnLoad(memory, true, "play")
        val covers = tracks.mapNotNull { it.thumbnailPath }.distinct().take(4)
        CollectionPage(
            tracks, memory, showArtist = true,
            backdrop = { PosterBackdrop(covers.firstOrNull() ?: p.cover, p.name) },
            header = {
                PosterHeader(
                    eyebrow = stringResource(if (p.isSmart) R.string.detail_smart_playlist else R.string.detail_playlist),
                    title = p.name,
                    byline = p.description?.takeIf { it.isNotBlank() }?.let { { Text(it, color = Dim, style = sora(14.sp), maxLines = 2) } },
                    meta = { Meta("${trackCount(tracks.size)} · ${totalDuration(tracks)}") },
                    buttons = { PlayButtons(tracks, memory) },
                    art = { CollectionArt(covers, p.cover, p.name, parseColor(p.color)) },
                )
            },
        )
    }
}

@Composable
fun LikedScreen() {
    val app = LocalContext.current.app
    val memory = rememberFocusMemory()
    // Un titre retiré (ou ajouté) depuis un menu : la liste suit
    val liked by app.repository.liked.collectAsStateWithLifecycle()
    val loaded = rememberLoad("liked", liked, library = false) { app.repository.likedTracks() }
    Loading(loaded.state, loaded.reload) { tracks ->
        FocusOnLoad(memory, true, "play")
        CollectionPage(
            tracks, memory, showArtist = true,
            backdrop = { PosterBackdrop(null, "liked", Brush.radialGradient(listOf(Color(0xFF22C55E).copy(alpha = 0.6f), Color.Transparent))) },
            header = {
                PosterHeader(
                    eyebrow = stringResource(R.string.detail_your_favorites),
                    title = stringResource(R.string.detail_liked_title),
                    meta = { Meta("${trackCount(tracks.size)} · ${totalDuration(tracks)}") },
                    buttons = { PlayButtons(tracks, memory) },
                    art = {
                        Box(
                            Modifier.size(232.dp).coverShadow(RoundedCornerShape(14.dp), 22.dp)
                                .background(Brush.linearGradient(listOf(Color(0xFF22C55E), Color(0xFF0E5E2E))), RoundedCornerShape(14.dp)),
                            contentAlignment = Alignment.Center,
                        ) { androidx.compose.material3.Icon(Icons.Rounded.Favorite, null, Modifier.size(84.dp), tint = Color.White) }
                    },
                )
            },
        )
    }
}

@Composable
fun GenreScreen(name: String) {
    val app = LocalContext.current.app
    val memory = rememberFocusMemory()
    val loaded = rememberLoad("genre:$name") { app.repository.genreTracks(name) }
    Loading(loaded.state, loaded.reload) { tracks ->
        FocusOnLoad(memory, true, "play")
        val covers = remember(tracks) { tracks.mapNotNull { it.thumbnailPath }.distinct().shuffled(kotlin.random.Random(name.hashCode())).take(4) }
        val artists = remember(tracks) { tracks.mapNotNull { it.artist }.distinct().size.toLong() }
        CollectionPage(
            tracks, memory, showArtist = true,
            backdrop = { PosterBackdrop(covers.firstOrNull(), name) },
            header = {
                PosterHeader(
                    eyebrow = stringResource(R.string.detail_genre),
                    title = name,
                    meta = { Meta("${trackCount(tracks.size)} · ${pluralStringResource(R.plurals.common_artists, artists.toInt(), formatCount(artists))}") },
                    buttons = { PlayButtons(tracks, memory) },
                    art = { CollectionArt(covers, null, name, null) },
                )
            },
        )
    }
}

@Composable
fun MixScreen(route: MixRoute) {
    val app = LocalContext.current.app
    val memory = rememberFocusMemory()
    val fresh = androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val loaded = rememberLoad("mix:${route.kind}:${route.genre}:${route.decade}:${route.playlist}", version = fresh.intValue) {
        app.repository.mix(route.kind, route.genre, route.decade, fresh = fresh.intValue > 0, playlist = route.playlist)
    }
    Loading(loaded.state, loaded.reload) { tracks ->
        FocusOnLoad(memory, true, "play")
        val covers = tracks.mapNotNull { it.thumbnailPath }.distinct().take(4)
        CollectionPage(
            tracks, memory, showArtist = true,
            backdrop = { PosterBackdrop(null, route.title, Brush.radialGradient(listOf(Color.hsv(route.hue, 0.6f, 0.6f), Color.Transparent))) },
            header = {
                PosterHeader(
                    eyebrow = route.tag,
                    title = route.title,
                    byline = { Text(route.subtitle, color = Dim, style = sora(14.sp), maxLines = 2) },
                    meta = { Meta("${trackCount(tracks.size)} · ${totalDuration(tracks)}") },
                    buttons = {
                        PlayButtons(tracks, memory)
                        TvButton(stringResource(R.string.detail_new_draw), { fresh.intValue++ }, Modifier.remembered(memory, "fresh"), Icons.Rounded.Refresh)
                    },
                    art = {
                        Box(Modifier.size(232.dp).coverShadow(RoundedCornerShape(14.dp), 22.dp).background(mixBrush(route.hue), RoundedCornerShape(14.dp))) {
                            if (covers.size >= 4) Mosaic(covers, route.title, Modifier.fillMaxSize().padding(26.dp), RoundedCornerShape(10.dp))
                            Text(
                                route.tag, Modifier.align(Alignment.TopStart).padding(14.dp), color = SoftWhite.copy(alpha = 0.85f),
                                style = sora(10.sp, FontWeight.Bold, 0.14.em),
                            )
                        }
                    },
                )
            },
        )
    }
}

/** Le visuel d'une playlist ou d'un genre : mosaïque de quatre pochettes, ou une seule. */
@Composable
private fun CollectionArt(covers: List<String>, cover: String?, seed: String, color: Color?) {
    val shape = RoundedCornerShape(14.dp)
    val m = Modifier.size(232.dp).coverShadow(shape, 22.dp)
    when {
        covers.size >= 4 -> Mosaic(covers, seed, m, shape)
        cover != null || covers.isNotEmpty() -> Artwork(cover ?: covers.first(), seed, m, shape, full = true)
        else -> Box(m.background(Brush.linearGradient(listOf(color ?: Color(0xFF22C55E), Color(0xFF0B0D0C))), shape))
    }
}

// ─── Artiste ───

@Composable
fun ArtistScreen(libraryId: Long, id: String) {
    val app = LocalContext.current.app
    val nav = LocalNav.current
    val memory = rememberFocusMemory()
    val loaded = rememberLoad("artist:$libraryId:$id", library = false) { app.repository.artistPage(libraryId, id) }
    Loading(loaded.state, loaded.reload) { p ->
        FocusOnLoad(memory, true, "play")
        val top = p.topTracks
        CollectionPage(
            top, memory,
            numbered = false,
            tracksTitle = if (top.isNotEmpty()) stringResource(R.string.detail_popular_tracks) else null,
            backdrop = { PosterBackdrop(p.artist.thumbnailPath ?: p.albums.firstOrNull()?.cover, p.artist.name) },
            header = {
                PosterHeader(
                    eyebrow = stringResource(R.string.detail_artist),
                    title = p.artist.name,
                    meta = {
                        Meta(listOf(pluralStringResource(R.plurals.common_albums, p.albums.size, formatCount(p.albums.size.toLong())), trackCount(p.allTracks.size)).joinToString(" · "))
                    },
                    buttons = {
                        TvButton(stringResource(R.string.detail_play), { nav.play(top.ifEmpty { p.allTracks }) }, Modifier.remembered(memory, "play"), Icons.Rounded.PlayArrow, ButtonKind.Accent)
                        TvButton(stringResource(R.string.detail_shuffle), { nav.play(p.allTracks, shuffle = true) }, Modifier.remembered(memory, "shuffle"), Icons.Rounded.Shuffle)
                    },
                    art = {
                        Artwork(
                            p.artist.thumbnailPath, p.artist.name,
                            Modifier.padding(end = 40.dp).size(220.dp).coverShadow(CircleShape, 22.dp), CircleShape, full = true, icon = Icons.Rounded.Person,
                        )
                    },
                )
            },
            after = {
                fun albums(key: String, @StringRes title: Int, list: List<Album>) {
                    if (list.isEmpty()) return
                    item(key = "$key-h") { SectionTitle(stringResource(title), Modifier.padding(top = 26.dp)) }
                    item(key = key) {
                        TvRow {
                            items(list, key = { it.id }) { a ->
                                CoverCard(
                                    a.cover, a.title, a.title, a.year?.toString(),
                                    onClick = { nav.open(AlbumRoute(a.libraryId, a.id)) },
                                    modifier = Modifier.remembered(memory, "$key:${a.id}"),
                                    size = 140.dp, quality = a.quality(),
                                )
                            }
                        }
                    }
                }
                albums("albums", R.string.detail_albums, p.albums)
                albums("appears", R.string.detail_appears_on, p.appearsOn)
                if (p.similar.isNotEmpty()) {
                    item(key = "similar-h") { SectionTitle(stringResource(R.string.detail_similar_artists), Modifier.padding(top = 26.dp)) }
                    item(key = "similar") {
                        TvRow {
                            items(p.similar, key = { it.id }) { s ->
                                CoverCard(
                                    s.thumbnailPath, s.name, s.name, null,
                                    onClick = { nav.open(ArtistRoute(libraryId, s.id)) },
                                    modifier = Modifier.remembered(memory, "similar:${s.id}"),
                                    size = 120.dp, round = true,
                                )
                            }
                        }
                    }
                }
            },
        )
    }
}
