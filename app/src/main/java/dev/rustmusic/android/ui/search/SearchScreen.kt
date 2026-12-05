package dev.rustmusic.android.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SpaceBar
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.rustmusic.android.ui.tv.EdgeSpec
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.annotation.StringRes
import dev.rustmusic.android.R
import dev.rustmusic.android.app
import dev.rustmusic.android.data.SearchResult
import dev.rustmusic.android.data.Track
import dev.rustmusic.android.data.catching
import dev.rustmusic.android.data.readable
import dev.rustmusic.android.ui.AlbumRoute
import dev.rustmusic.android.ui.ArtistRoute
import dev.rustmusic.android.ui.GenreRoute
import dev.rustmusic.android.ui.LocalNav
import dev.rustmusic.android.ui.components.Load
import dev.rustmusic.android.ui.components.formatCount
import dev.rustmusic.android.ui.components.rememberLoad
import dev.rustmusic.android.ui.detail.TrackLine
import dev.rustmusic.android.ui.detail.TrackMenu
import dev.rustmusic.android.ui.theme.NightInk
import dev.rustmusic.android.ui.theme.Rm
import dev.rustmusic.android.ui.theme.SoftWhite
import dev.rustmusic.android.ui.tv.ContentStart
import dev.rustmusic.android.ui.tv.ContentTop
import dev.rustmusic.android.ui.tv.CoverCard
import dev.rustmusic.android.ui.tv.Dim
import dev.rustmusic.android.ui.tv.FocusFill
import dev.rustmusic.android.ui.tv.OnFocus
import dev.rustmusic.android.ui.tv.TvFocusable
import dev.rustmusic.android.ui.tv.mono
import dev.rustmusic.android.ui.tv.rememberFocusMemory
import dev.rustmusic.android.ui.tv.remembered
import dev.rustmusic.android.ui.tv.sora
import dev.rustmusic.android.ui.tv.titleStyle
import kotlinx.coroutines.delay

private const val Letters = "ABCDEFGHIJKLMNOPQRSTUVWXYZ1234567890"

/** Largeur d'une touche du clavier (six par rangée). */
private val KeyW = 42.dp

/**
 * La recherche : un clavier à l'écran, à gauche (à la télécommande, plus rapide qu'un clavier
 * système plein écran), et les résultats à droite, au fil de la saisie.
 */
@Composable
fun SearchScreen() {
    val app = LocalContext.current.app
    val nav = LocalNav.current
    val memory = rememberFocusMemory()
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<SearchResult>?>(null) }
    var tracks by remember { mutableStateOf<Map<String, Track>>(emptyMap()) }
    var searching by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var menuFor by remember { mutableStateOf<Track?>(null) }
    // Les genres des mix : la même liste, mais le serveur la sert tout de suite (l'autre peut prendre des secondes)
    val genres = rememberLoad("search-genres") { app.repository.mixGenres().filter { it.tracks > 0 }.sortedByDescending { it.tracks }.take(18) }

    LaunchedEffect(Unit) { memory.restore("key:A") }
    LaunchedEffect(query) {
        val q = query.trim()
        if (q.length < 2) { results = null; error = null; searching = false; return@LaunchedEffect }
        // Dès la frappe : « Aucun résultat » de la requête d'avant ne s'affiche pas pendant l'attente
        searching = true
        delay(320)
        try {
            catching { app.repository.search(q) }
                .onSuccess { r ->
                    // Un même élément peut revenir deux fois (plusieurs bibliothèques) : une clé en double ferait planter la liste
                    val kept = r.filter { it.type in setOf("track", "album", "artist") }.distinctBy { if (it.type == "track") "t:${it.path}" else "${it.type}:${it.id}" }
                    val paths = kept.filter { it.type == "track" }.mapNotNull { it.path }.distinct()
                    val resolved = catching { app.repository.tracksByPaths(paths).associateBy { it.path } }
                    if (query.trim() != q) return@LaunchedEffect
                    // Seulement des morceaux, et impossible de les lire : c'est une erreur, pas « aucun résultat »
                    if (resolved.isFailure && kept.all { it.type == "track" } && paths.isNotEmpty()) {
                        error = resolved.exceptionOrNull()?.readable(); return@LaunchedEffect
                    }
                    tracks = resolved.getOrDefault(emptyMap()); results = withArtistArt(kept); error = null
                }
                .onFailure { if (query.trim() == q) error = it.readable() }
        } finally {
            if (query.trim() == q) searching = false
        }
    }

    fun type(c: String) { if (query.length < 60) query += c }

    Box(Modifier.fillMaxSize().background(NightInk)) {
        Box(Modifier.offset((-160).dp, (-200).dp).size(520.dp).background(Brush.radialGradient(listOf(Rm.colors.accent.copy(alpha = 0.12f), Color.Transparent))))
        Row(Modifier.fillMaxSize().padding(start = ContentStart, top = ContentTop)) {
            // ─── Saisie ───
            Column(Modifier.width(KeyW * 6 + 30.dp)) {
                Text(stringResource(R.string.search_title), color = SoftWhite, style = titleStyle(30.sp))
                Spacer(Modifier.height(14.dp))
                Row(
                    Modifier.fillMaxWidth().height(48.dp).background(Color.White.copy(alpha = 0.07f), RoundedCornerShape(14.dp)).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Search, null, Modifier.size(20.dp), tint = Dim)
                    val placeholder = stringResource(R.string.search_placeholder)
                    Text(
                        query.ifEmpty { placeholder }, Modifier.weight(1f).padding(start = 10.dp),
                        color = if (query.isEmpty()) SoftWhite.copy(alpha = 0.4f) else SoftWhite,
                        style = sora(16.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Box(Modifier.width(2.dp).height(22.dp).background(Rm.colors.accent))
                }
                Spacer(Modifier.height(16.dp))
                Letters.chunked(6).forEach { row ->
                    Row(Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { c -> Key(c.toString(), Modifier.remembered(memory, "key:$c")) { type(c.lowercase()) } }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Key(null, Modifier.remembered(memory, "key:space"), width = KeyW * 2 + 6.dp, icon = Icons.Rounded.SpaceBar, label = stringResource(R.string.search_key_space)) { type(" ") }
                    Key(null, Modifier.remembered(memory, "key:back"), width = KeyW * 2 + 6.dp, icon = Icons.AutoMirrored.Rounded.Backspace, label = stringResource(R.string.search_key_backspace)) { query = query.dropLast(1) }
                    Key(stringResource(R.string.search_key_clear), Modifier.remembered(memory, "key:clear"), width = KeyW * 2 + 6.dp) { query = "" }
                }
            }

            Spacer(Modifier.width(36.dp))

            // ─── Résultats ───
            val r = results
            Box(Modifier.weight(1f).fillMaxHeight()) {
                when {
                    error != null -> Hint(stringResource(R.string.kit_oops), error!!)
                    r == null -> {
                        // Rien de tapé : quelques genres pour se laisser porter
                        Column {
                            Text(stringResource(R.string.search_explore_by_genre), Modifier.padding(start = 4.dp, bottom = 12.dp), color = SoftWhite, style = sora(17.sp, FontWeight.Bold))
                            val g = (genres.state as? Load.Ok)?.value.orEmpty()
                            g.chunked(3).forEach { line ->
                                Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    line.forEach { genre ->
                                        GenreChip(genre.name, pluralStringResource(R.plurals.common_tracks, genre.tracks.toInt(), formatCount(genre.tracks)), Modifier.remembered(memory, "genre:${genre.name}")) { nav.open(GenreRoute(genre.name)) }
                                    }
                                }
                            }
                        }
                    }
                    r.none { it.type != "track" || it.path in tracks } && !searching ->
                        Hint(stringResource(R.string.search_no_result), stringResource(R.string.search_no_match, query.trim()))
                    else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 48.dp)) {
                        val artists = r.filter { it.type == "artist" }
                        val albums = r.filter { it.type == "album" }
                        val found = r.filter { it.type == "track" }.mapNotNull { s -> s.path?.let { tracks[it] } }.distinctBy { it.path }
                        // [key] : la clé des éléments de la liste (fixe) ; [title] : le titre affiché
                        fun covers(key: String, @StringRes title: Int, list: List<SearchResult>, round: Boolean) {
                            if (list.isEmpty()) return
                            item(key = "$key-h") { Text(stringResource(title), Modifier.padding(start = 4.dp, bottom = 4.dp), color = SoftWhite, style = sora(17.sp, FontWeight.Bold)) }
                            item(key = key) {
                              // Comme les autres rangées : la carte choisie ne colle jamais au bord
                              val density = androidx.compose.ui.platform.LocalDensity.current
                              val spec = remember(density) { with(density) { EdgeSpec(16.dp.toPx(), 56.dp.toPx()) } }
                              androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides spec) {
                                LazyRow(
                                    contentPadding = PaddingValues(start = 4.dp, end = 48.dp, top = 10.dp, bottom = 14.dp),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                ) {
                                    items(list, key = { it.id }) { s ->
                                        CoverCard(
                                            s.thumbnailPath, s.title, s.title, s.subtitle,
                                            onClick = {
                                                val lib = s.libraryId ?: return@CoverCard
                                                nav.open(if (s.type == "artist") ArtistRoute(lib, s.id) else AlbumRoute(lib, s.id))
                                            },
                                            modifier = Modifier.remembered(memory, "${s.type}:${s.id}"),
                                            size = if (round) 100.dp else 110.dp, round = round,
                                        )
                                    }
                                }
                              }
                            }
                        }
                        covers("Artistes", R.string.search_artists, artists.take(12), round = true)
                        covers("Albums", R.string.search_albums, albums.take(12), round = false)
                        if (found.isNotEmpty()) {
                            item(key = "tracks-h") { Text(stringResource(R.string.search_tracks), Modifier.padding(start = 4.dp, bottom = 6.dp), color = SoftWhite, style = sora(17.sp, FontWeight.Bold)) }
                            items(found.size, key = { "t:${found[it].path}" }) { i ->
                                val t = found[i]
                                TrackLine(
                                    t, (i + 1).toString(), showArtist = true, playing = false,
                                    modifier = Modifier.padding(end = 48.dp).remembered(memory, "track:${t.path}"),
                                    onClick = { nav.play(found, i) },
                                    onMenu = { menuFor = t },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    menuFor?.let { t -> TrackMenu(t) { menuFor = null } }
}

@Composable
private fun Key(
    text: String?,
    modifier: Modifier,
    width: Dp = KeyW,
    icon: ImageVector? = null,
    label: String? = null,
    onClick: () -> Unit,
) {
    TvFocusable(onClick, modifier.size(width, 38.dp), RoundedCornerShape(10.dp), focusedScale = 1.12f) { focused ->
        Box(Modifier.fillMaxSize().background(if (focused) FocusFill else Color.White.copy(alpha = 0.07f)), contentAlignment = Alignment.Center) {
            if (icon != null) Icon(icon, label, Modifier.size(18.dp), tint = if (focused) OnFocus else SoftWhite)
            else if (text != null) Text(text, color = if (focused) OnFocus else SoftWhite, style = if (text.length == 1) mono(15.sp, FontWeight.Bold) else sora(13.sp, FontWeight.SemiBold))
        }
    }
}

@Composable
private fun GenreChip(name: String, detail: String, modifier: Modifier, onClick: () -> Unit) {
    TvFocusable(onClick, modifier.width(150.dp).height(60.dp), RoundedCornerShape(14.dp), focusedScale = 1.06f) { focused ->
        Column(
            Modifier.fillMaxSize().background(if (focused) FocusFill else Color.White.copy(alpha = 0.06f)).padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(name, color = if (focused) OnFocus else SoftWhite, style = sora(14.sp, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, color = if (focused) OnFocus.copy(alpha = 0.6f) else Dim, style = sora(11.sp), maxLines = 1)
        }
    }
}

@Composable
private fun Hint(title: String, text: String) {
    Column(Modifier.padding(top = 80.dp)) {
        Text(title, color = SoftWhite, style = titleStyle(26.sp))
        Text(text, Modifier.padding(top = 8.dp), color = Dim, style = sora(14.sp))
    }
}

/**
 * Le serveur ne renvoie pas d'image pour un artiste sans portrait : on lui prête la pochette
 * d'un de ses albums ou morceaux présents dans les résultats.
 */
private fun withArtistArt(results: List<SearchResult>): List<SearchResult> = results.map { r ->
    if (r.type != "artist" || r.thumbnailPath != null) r
    else r.copy(
        thumbnailPath = results.firstOrNull { o ->
            o.type != "artist" && o.thumbnailPath != null && o.subtitle?.contains(r.title, ignoreCase = true) == true
        }?.thumbnailPath
    )
}
