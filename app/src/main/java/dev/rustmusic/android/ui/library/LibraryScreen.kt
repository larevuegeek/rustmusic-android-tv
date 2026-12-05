package dev.rustmusic.android.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.annotation.StringRes
import dev.rustmusic.android.R
import dev.rustmusic.android.app
import dev.rustmusic.android.data.Album
import dev.rustmusic.android.data.Artist
import dev.rustmusic.android.data.GenreMix
import dev.rustmusic.android.data.catching
import dev.rustmusic.android.data.genreCovers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import dev.rustmusic.android.data.Playlist
import dev.rustmusic.android.ui.AlbumRoute
import dev.rustmusic.android.ui.ArtistRoute
import dev.rustmusic.android.ui.GenreRoute
import dev.rustmusic.android.ui.LikedRoute
import dev.rustmusic.android.ui.LocalNav
import dev.rustmusic.android.ui.PlaylistRoute
import dev.rustmusic.android.ui.components.Load
import dev.rustmusic.android.ui.components.formatCount
import dev.rustmusic.android.ui.components.quality
import dev.rustmusic.android.ui.components.rememberLoad
import dev.rustmusic.android.ui.components.rememberSessionKey
import dev.rustmusic.android.text
import dev.rustmusic.android.ui.theme.NightInk
import dev.rustmusic.android.ui.theme.Rm
import dev.rustmusic.android.ui.theme.SoftWhite
import dev.rustmusic.android.ui.tv.ContentEnd
import dev.rustmusic.android.ui.tv.ContentStart
import dev.rustmusic.android.ui.tv.ContentTop
import dev.rustmusic.android.ui.tv.CoverCard
import dev.rustmusic.android.ui.tv.Dim
import dev.rustmusic.android.ui.tv.FocusFill
import dev.rustmusic.android.ui.tv.OnFocus
import dev.rustmusic.android.ui.tv.PivotSpec
import dev.rustmusic.android.ui.tv.StatusScreen
import dev.rustmusic.android.ui.tv.TvFocusable
import dev.rustmusic.android.ui.tv.rememberFocusMemory
import dev.rustmusic.android.ui.tv.remembered
import dev.rustmusic.android.ui.tv.sora
import dev.rustmusic.android.ui.tv.titleStyle

private val Tabs = listOf(R.string.library_tab_albums, R.string.library_tab_artists, R.string.library_tab_playlists, R.string.library_tab_genres)

/** Côté d'une pochette de la grille : six colonnes entre le menu et la marge de droite. */
private val Cell = 112.dp

private enum class AlbumSort(@StringRes val label: Int) {
    Title(R.string.library_sort_title), Artist(R.string.library_sort_artist), Year(R.string.library_sort_year), Added(R.string.library_sort_added),
}

/** La bibliothèque : des onglets en texte (on change d'onglet en s'y arrêtant), puis une grille. */
@Composable
fun LibraryScreen(initialTab: Int) {
    var tab by rememberSaveable { mutableIntStateOf(initialTab) }
    var sort by rememberSaveable { mutableIntStateOf(0) }
    val memory = rememberFocusMemory()
    val sessionKey = rememberSessionKey()
    // Changer d'onglet remplace la grille, en-tête compris : l'onglet choisi reprend le focus
    LaunchedEffect(tab) { memory.restore("tab:$tab") }

    Box(Modifier.fillMaxSize().background(NightInk)) {
        Box(Modifier.offset((-160).dp, (-200).dp).size(520.dp).background(Brush.radialGradient(listOf(Rm.colors.accent.copy(alpha = 0.12f), Color.Transparent))))
        val grid = remember(tab, sessionKey) { androidx.compose.foundation.lazy.grid.LazyGridState() }
        CompositionLocalProvider(LocalBringIntoViewSpec provides remember { PivotSpec(0.38f) }) {
            when (tab) {
                0 -> AlbumsGrid(grid, AlbumSort.entries[sort], header = { Header(tab, { tab = it }, memory, "${0}") { SortButton(AlbumSort.entries[sort]) { sort = (sort + 1) % AlbumSort.entries.size } } }, memory = memory)
                1 -> ArtistsGrid(grid, header = { Header(tab, { tab = it }, memory, "") }, memory = memory)
                2 -> PlaylistsGrid(grid, header = { Header(tab, { tab = it }, memory, "") }, memory = memory)
                else -> GenresGrid(grid, header = { Header(tab, { tab = it }, memory, "") }, memory = memory)
            }
        }
    }
}

/** Titre et onglets, en tête de la grille (ils défilent avec elle). */
@Composable
private fun Header(tab: Int, onTab: (Int) -> Unit, memory: dev.rustmusic.android.ui.tv.FocusMemory, @Suppress("UNUSED_PARAMETER") key: String, trailing: (@Composable () -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(top = ContentTop, bottom = 10.dp)) {
        Text(stringResource(R.string.library_title), color = SoftWhite, style = titleStyle(30.sp))
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Tabs.forEachIndexed { i, label ->
                TabLabel(stringResource(label), i == tab, Modifier.remembered(memory, "tab:$i").onFocusChanged { if (it.isFocused && tab != i) onTab(i) }) { onTab(i) }
            }
            Spacer(Modifier.weight(1f))
            trailing?.invoke()
        }
    }
}

@Composable
private fun TabLabel(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    TvFocusable(onClick, modifier.padding(end = 6.dp), RoundedCornerShape(18.dp), focusedScale = 1.05f) { focused ->
        Column(
            Modifier.background(if (focused) FocusFill else Color.Transparent).padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                label,
                color = when { focused -> OnFocus; selected -> SoftWhite; else -> SoftWhite.copy(alpha = 0.6f) },
                style = sora(15.sp, if (selected || focused) FontWeight.Bold else FontWeight.Medium),
            )
            Box(Modifier.padding(top = 5.dp).size(width = 22.dp, height = 3.dp).background(if (selected && !focused) Rm.colors.accent else Color.Transparent, RoundedCornerShape(2.dp)))
        }
    }
}

@Composable
private fun SortButton(sort: AlbumSort, onClick: () -> Unit) {
    TvFocusable(onClick, Modifier, RoundedCornerShape(18.dp), focusedScale = 1.05f) { focused ->
        Row(Modifier.background(if (focused) FocusFill else Color.White.copy(alpha = 0.08f)).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.SwapVert, null, Modifier.size(16.dp), tint = if (focused) OnFocus else Dim)
            Text(stringResource(R.string.library_sort_prefix), Modifier.padding(start = 6.dp), color = if (focused) OnFocus else Dim, style = sora(13.sp))
            Text(stringResource(sort.label), color = if (focused) OnFocus else Rm.colors.accentText, style = sora(13.sp, FontWeight.SemiBold))
        }
    }
}

/** La grille commune : en-tête sur toute la largeur, puis les cellules ; chargement et erreurs. */
@Composable
private fun <T> Grid(
    state: androidx.compose.foundation.lazy.grid.LazyGridState,
    load: dev.rustmusic.android.ui.components.Loaded<T>,
    header: @Composable () -> Unit,
    columns: Int = 6,
    /** Rien à montrer : un message plutôt qu'une page vide sous l'en-tête. */
    empty: ((T) -> String?)? = null,
    content: LazyGridScope.(T) -> Unit,
) {
    LazyVerticalGrid(
        GridCells.Fixed(columns), Modifier.fillMaxSize(), state,
        contentPadding = PaddingValues(start = ContentStart, end = ContentEnd, bottom = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item(key = "header", span = { GridItemSpan(maxLineSpan) }) { header() }
        when (val s = load.state) {
            is Load.Loading -> item(key = "loading", span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.height(300.dp)) { StatusScreen(loading = true) } }
            is Load.Failed -> item(key = "error", span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.height(300.dp)) { StatusScreen(message = s.message, onRetry = load.reload) } }
            is Load.Ok -> when (val message = empty?.invoke(s.value)) {
                null -> content(s.value)
                else -> item(key = "empty", span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.height(300.dp)) { StatusScreen(message = message, title = stringResource(R.string.library_empty_title)) } }
            }
        }
    }
}

@Composable
private fun AlbumsGrid(state: androidx.compose.foundation.lazy.grid.LazyGridState, sort: AlbumSort, header: @Composable () -> Unit, memory: dev.rustmusic.android.ui.tv.FocusMemory) {
    val app = LocalContext.current.app
    val nav = LocalNav.current
    val load = rememberLoad("lib-albums") { app.repository.albums().filter { !it.participation } }
    val sorted = remember(load.state, sort) {
        (load.state as? Load.Ok)?.value?.let { all ->
            // Les clés en minuscules calculées une fois par album, pas à chaque comparaison
            when (sort) {
                AlbumSort.Title -> all.map { it.title.lowercase() to it }.sortedBy { it.first }.map { it.second }
                AlbumSort.Artist -> all.map { it.artist.lowercase() to it }.sortedWith(compareBy({ it.first }, { it.second.year ?: 0 })).map { it.second }
                AlbumSort.Year -> all.sortedByDescending { it.year ?: 0 }
                AlbumSort.Added -> all.sortedByDescending { it.createdAt ?: "" }
            }
        }
    }
    Grid(state, load, empty = { if (it.isEmpty()) text(R.string.library_empty_albums) else null }, header = {
        Column {
            header()
            sorted?.let { Text(pluralStringResource(R.plurals.common_albums, it.size, formatCount(it.size.toLong())), Modifier.padding(bottom = 6.dp), color = Dim, style = sora(12.5.sp)) }
        }
    }) { _ ->
        items(sorted.orEmpty(), key = { it.id }) { a ->
            CoverCard(
                a.cover, a.title, a.title, listOfNotNull(a.artist.ifBlank { null }, a.year?.toString()).joinToString(" · "),
                onClick = { nav.open(AlbumRoute(a.libraryId, a.id)) },
                modifier = Modifier.remembered(memory, "album:${a.id}"),
                size = Cell, quality = a.quality(),
            )
        }
    }
}

@Composable
private fun ArtistsGrid(state: androidx.compose.foundation.lazy.grid.LazyGridState, header: @Composable () -> Unit, memory: dev.rustmusic.android.ui.tv.FocusMemory) {
    val app = LocalContext.current.app
    val nav = LocalNav.current
    val load = rememberLoad("lib-artists") { app.repository.libraryId() to app.repository.artists().sortedBy { it.name.lowercase() } }
    Grid(state, load, header, empty = { if (it.second.isEmpty()) text(R.string.library_empty_artists) else null }) { (lib, artists): Pair<Long, List<Artist>> ->
        items(artists, key = { it.id }) { a ->
            CoverCard(
                a.thumbnailPath, a.name, a.name, pluralStringResource(R.plurals.common_albums, a.totalAlbums.toInt(), formatCount(a.totalAlbums)),
                onClick = { nav.open(ArtistRoute(lib, a.id)) },
                modifier = Modifier.remembered(memory, "artist:${a.id}"),
                size = Cell, round = true,
            )
        }
    }
}

@Composable
private fun PlaylistsGrid(state: androidx.compose.foundation.lazy.grid.LazyGridState, header: @Composable () -> Unit, memory: dev.rustmusic.android.ui.tv.FocusMemory) {
    val app = LocalContext.current.app
    val nav = LocalNav.current
    val version by app.repository.playlistsVersion.collectAsStateWithLifecycle()
    val liked by app.repository.liked.collectAsStateWithLifecycle()
    val load = rememberLoad("lib-playlists", version, library = false) { app.repository.playlists() to app.repository.collectionCovers() }
    Grid(state, load, header) { (playlists, covers): Pair<List<Playlist>, Map<String, List<String>>> ->
        item(key = "liked") {
            LikedCard(liked.size, Modifier.remembered(memory, "liked")) { nav.open(LikedRoute) }
        }
        items(playlists, key = { it.id }) { p ->
            CoverCard(
                p.cover, p.name, p.name, pluralStringResource(R.plurals.common_tracks, p.trackCount.toInt(), formatCount(p.trackCount)),
                onClick = { nav.open(PlaylistRoute(p.id)) },
                modifier = Modifier.remembered(memory, "playlist:${p.id}"),
                size = Cell, covers = covers["playlist:${p.id}"],
            )
        }
    }
}

/** La carte « Titres aimés », en tête des playlists. */
@Composable
private fun LikedCard(count: Int, modifier: Modifier, onClick: () -> Unit) {
    TvFocusable(onClick, modifier, RoundedCornerShape(12.dp), focusedScale = 1.08f, ring = true) {
        Column {
            Box(
                Modifier.size(Cell).background(Brush.linearGradient(listOf(Color(0xFF22C55E), Color(0xFF0E5E2E))), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Favorite, null, Modifier.size(42.dp), tint = Color.White) }
            Text(stringResource(R.string.library_liked_title), Modifier.padding(top = 8.dp), color = SoftWhite, style = sora(12.5.sp, FontWeight.SemiBold), maxLines = 1)
            Text(
                if (count > 0) pluralStringResource(R.plurals.common_tracks, count, formatCount(count.toLong())) else stringResource(R.string.library_your_favorites),
                color = SoftWhite.copy(alpha = 0.6f), style = sora(11.sp), maxLines = 1,
            )
        }
    }
}

@Composable
private fun GenresGrid(state: androidx.compose.foundation.lazy.grid.LazyGridState, header: @Composable () -> Unit, memory: dev.rustmusic.android.ui.tv.FocusMemory) {
    val app = LocalContext.current.app
    val nav = LocalNav.current
    // Les genres des mix : la même liste, servie tout de suite (la liste complète des genres peut
    // prendre plus de dix secondes au serveur) ; les pochettes viennent des albums, déjà en cache
    val load = rememberLoad("lib-genres") {
        val genres = app.repository.mixGenres()
        val albums = catching { app.repository.albums() }.getOrDefault(emptyList())
        withContext(Dispatchers.Default) {
            genres.filter { it.tracks > 0 }.sortedByDescending { it.tracks }.map { it to genreCovers(albums, it.name, 4) }
        }
    }
    Grid(state, load, header, empty = { if (it.isEmpty()) text(R.string.library_empty_genres) else null }) { genres: List<Pair<GenreMix, List<String>>> ->
        items(genres, key = { it.first.name }) { (g, covers) ->
            CoverCard(
                covers.firstOrNull(), g.name, g.name, pluralStringResource(R.plurals.common_tracks, g.tracks.toInt(), formatCount(g.tracks)),
                onClick = { nav.open(GenreRoute(g.name)) },
                modifier = Modifier.remembered(memory, "genre:${g.name}"),
                size = Cell, covers = covers.takeIf { it.size >= 4 },
            )
        }
    }
}
