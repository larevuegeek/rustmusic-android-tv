package dev.rustmusic.android.ui.detail

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.heightIn
import dev.rustmusic.android.ui.tv.softEdges
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.rustmusic.android.R
import dev.rustmusic.android.app
import dev.rustmusic.android.data.Track
import dev.rustmusic.android.data.catching
import dev.rustmusic.android.data.readable
import dev.rustmusic.android.text
import dev.rustmusic.android.ui.AlbumRoute
import dev.rustmusic.android.ui.ArtistRoute
import dev.rustmusic.android.ui.LocalNav
import dev.rustmusic.android.ui.components.Artwork
import dev.rustmusic.android.ui.components.BlurredArtwork
import dev.rustmusic.android.ui.components.formatTime
import dev.rustmusic.android.ui.theme.NightInk
import dev.rustmusic.android.ui.theme.Rm
import dev.rustmusic.android.ui.theme.SoftWhite
import dev.rustmusic.android.ui.tv.ContentEnd
import dev.rustmusic.android.ui.tv.ContentStart
import dev.rustmusic.android.ui.tv.Dim
import dev.rustmusic.android.ui.tv.Eyebrow
import dev.rustmusic.android.ui.tv.Faint
import dev.rustmusic.android.ui.tv.FocusFill
import dev.rustmusic.android.ui.tv.FocusMemory
import dev.rustmusic.android.ui.tv.OnFocus
import dev.rustmusic.android.ui.tv.PivotSpec
import dev.rustmusic.android.ui.tv.TvButton
import dev.rustmusic.android.ui.tv.bottomSpace
import dev.rustmusic.android.ui.tv.mono
import dev.rustmusic.android.ui.tv.remembered
import dev.rustmusic.android.ui.tv.sora
import dev.rustmusic.android.ui.tv.titleStyle
import kotlinx.coroutines.launch

/** Au-delà, la liste des titres tient sur une seule colonne (longues playlists, mix). */
private const val BookletMax = 30

/**
 * Le décor des pages de collection : la pochette floutée à droite, fondue dans le noir vers la
 * gauche puis vers le bas (comme l'en-tête des albums sur tablette).
 */
@Composable
fun PosterBackdrop(path: String?, seed: String, tint: Brush? = null) {
    Box(Modifier.fillMaxSize().background(NightInk)) {
        if (tint != null) Box(Modifier.align(Alignment.TopEnd).offset(x = 120.dp, y = (-260).dp).size(900.dp).softEdges(0.55f).background(tint))
        else BlurredArtwork(path, seed, 60.dp, Modifier.align(Alignment.TopEnd).offset(x = 120.dp, y = (-260).dp).size(900.dp).softEdges(0.5f))
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0.06f to NightInk, 0.45f to NightInk.copy(alpha = 0.7f), 1f to NightInk.copy(alpha = 0.35f))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 0.58f to NightInk.copy(alpha = 0.92f), 0.7f to NightInk)))
    }
}

/**
 * En-tête de page : petite ligne d'accent, grand titre, ligne d'auteur, méta et boutons, avec
 * la pochette (ou tout autre visuel, [art]) à droite.
 */
@Composable
fun PosterHeader(
    eyebrow: String,
    title: String,
    modifier: Modifier = Modifier,
    byline: (@Composable () -> Unit)? = null,
    meta: (@Composable RowScope.() -> Unit)? = null,
    buttons: @Composable RowScope.() -> Unit,
    art: @Composable BoxScope.() -> Unit,
) {
    Row(modifier.fillMaxWidth().heightIn(min = 286.dp).padding(start = ContentStart, end = ContentEnd, top = 44.dp)) {
        Column(Modifier.weight(1f).padding(end = 24.dp)) {
            Eyebrow(eyebrow)
            Spacer(Modifier.height(8.dp))
            Text(title, color = SoftWhite, style = titleStyle(if (title.length <= 12) 56.sp else if (title.length <= 22) 44.sp else 34.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (byline != null) { Spacer(Modifier.height(12.dp)); byline() }
            if (meta != null) Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), content = meta)
            Spacer(Modifier.height(22.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp), content = buttons)
        }
        Box(Modifier.padding(top = 0.dp), content = art)
    }
}

/** L'auteur sous le titre, avec sa pastille : sélectionnable quand il mène à sa page. */
@Composable
fun Byline(name: String, portrait: String?, onClick: (() -> Unit)?, modifier: Modifier = Modifier) {
    val content: @Composable (Boolean) -> Unit = { focused ->
        Row(
            Modifier.background(if (focused) FocusFill else Color.Transparent, RoundedCornerShape(18.dp)).padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(portrait, name, Modifier.size(26.dp), androidx.compose.foundation.shape.CircleShape, icon = Icons.Rounded.Person)
            Text(name, Modifier.padding(start = 10.dp), color = if (focused) OnFocus else SoftWhite, style = sora(16.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    if (onClick == null) Box(modifier.offset(x = (-4).dp)) { content(false) }
    else dev.rustmusic.android.ui.tv.TvFocusable(onClick, modifier.offset(x = (-4).dp), RoundedCornerShape(18.dp), focusedScale = 1.04f) { content(it) }
}

/** Une page de collection : en-tête, puis les titres en livret à deux colonnes (ou une seule). */
@Composable
fun CollectionPage(
    tracks: List<Track>,
    memory: FocusMemory,
    backdrop: @Composable () -> Unit,
    header: @Composable () -> Unit,
    numbered: Boolean = true,
    showArtist: Boolean = false,
    tracksTitle: String? = null,
    after: LazyListScope.() -> Unit = {},
) {
    val nav = LocalNav.current
    val app = LocalContext.current.app
    val currentPath by app.player.currentPath.collectAsStateWithLifecycle()
    var menuFor by remember { mutableStateOf<Track?>(null) }
    val list = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        backdrop()
        CompositionLocalProvider(LocalBringIntoViewSpec provides remember { PivotSpec(0.42f) }) {
            LazyColumn(Modifier.fillMaxSize(), state = list) {
                item(key = "header") { header() }
                if (tracksTitle != null) item(key = "tracks-h") { dev.rustmusic.android.ui.tv.SectionTitle(tracksTitle) }
                val booklet = tracks.size <= BookletMax && !showArtist
                if (booklet) {
                    val half = (tracks.size + 1) / 2
                    items(half, key = { "pair-$it" }) { i ->
                        Row(Modifier.padding(start = ContentStart - 12.dp, end = ContentEnd), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                            listOf(i, i + half).forEach { k ->
                                Box(Modifier.weight(1f)) {
                                    tracks.getOrNull(k)?.let { t ->
                                        TrackLine(
                                            t, if (numbered) (t.trackNumber ?: (k + 1)).toString() else (k + 1).toString(), false, t.path == currentPath,
                                            Modifier.remembered(memory, "track:$k"),
                                            onClick = { nav.play(tracks, k) },
                                            onMenu = { menuFor = t },
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    items(tracks.size, key = { "t-$it" }) { k ->
                        val t = tracks[k]
                        TrackLine(
                            t, (k + 1).toString(), showArtist, t.path == currentPath,
                            Modifier.padding(start = ContentStart - 12.dp, end = ContentEnd).remembered(memory, "track:$k"),
                            onClick = { nav.play(tracks, k) },
                            onMenu = { menuFor = t },
                        )
                    }
                }
                after()
                bottomSpace()
            }
        }
    }
    menuFor?.let { t -> TrackMenu(t, onDismiss = { menuFor = null }) }
}

/** Une ligne de titre : numéro, titre (et artiste), durée ; blanche quand elle est sélectionnée. */
@Composable
fun TrackLine(
    track: Track,
    number: String,
    showArtist: Boolean,
    playing: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onMenu: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.03f else 1f, tween(140), label = "line")
    val accent = Rm.colors.accentText
    Row(
        modifier
            .fillMaxWidth()
            .height(if (showArtist) 48.dp else 38.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .background(if (focused) FocusFill else Color.Transparent, RoundedCornerShape(10.dp))
            .combinedClickable(interactionSource = interaction, indication = null, onLongClick = onMenu, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(30.dp)) {
            if (playing) Icon(Icons.Rounded.GraphicEq, null, Modifier.size(16.dp), tint = if (focused) OnFocus else accent)
            else Text(number, color = if (focused) OnFocus.copy(alpha = 0.6f) else Faint, style = mono(12.sp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                track.title, color = if (focused) OnFocus else if (playing) accent else SoftWhite,
                style = sora(14.sp, if (focused) FontWeight.Bold else FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (showArtist) Text(
                listOfNotNull(track.artist, track.album).joinToString(" · "), color = if (focused) OnFocus.copy(alpha = 0.6f) else Faint,
                style = sora(11.5.sp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Text(formatTime(track.duration), Modifier.padding(start = 12.dp), color = if (focused) OnFocus.copy(alpha = 0.6f) else Faint, style = mono(12.sp))
    }
}

/** Les actions d'un titre (appui long sur OK). */
@Composable
fun TrackMenu(track: Track, onDismiss: () -> Unit) {
    val app = LocalContext.current.app
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val liked by app.repository.liked.collectAsStateWithLifecycle()
    val isLiked = track.path in liked
    val first = remember { FocusRequester() }
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0.4f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.85f)))) {
            Column(
                Modifier.align(Alignment.CenterEnd).padding(end = 48.dp).width(340.dp)
                    .background(Color(0xF2131715), RoundedCornerShape(24.dp)).padding(22.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Artwork(track.thumbnailPath, track.album ?: track.title, Modifier.size(56.dp), RoundedCornerShape(10.dp))
                    Column(Modifier.padding(start = 14.dp)) {
                        Text(track.title, color = SoftWhite, style = sora(16.sp, FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(track.artist, track.album).joinToString(" · "), color = Dim, style = sora(12.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.height(18.dp))
                val playNow = stringResource(R.string.detail_menu_play_now)
                val playNext = stringResource(R.string.detail_menu_play_next)
                val addToQueue = stringResource(R.string.detail_menu_add_to_queue)
                val like = stringResource(if (isLiked) R.string.detail_menu_unlike else R.string.detail_menu_like)
                val viewAlbum = stringResource(R.string.detail_menu_view_album)
                val viewArtist = stringResource(R.string.detail_menu_view_artist)
                val actions = buildList<Triple<String, androidx.compose.ui.graphics.vector.ImageVector, () -> Unit>> {
                    add(Triple(playNow, Icons.Rounded.PlayArrow) { app.player.playNow(track) })
                    add(Triple(playNext, Icons.Rounded.QueueMusic) { app.player.playNext(track); nav.toast(text(R.string.detail_toast_play_next)) })
                    add(Triple(addToQueue, Icons.Rounded.PlaylistAdd) { app.player.addToQueue(listOf(track)); nav.toast(text(R.string.detail_toast_queued)) })
                    add(Triple(like, if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder) {
                        scope.launch { catching { app.repository.setLiked(track, !isLiked) }.onFailure { nav.toast(it.readable()) } }
                    })
                    val lib = track.libraryId
                    if (lib != null && track.albumId != null) add(Triple(viewAlbum, Icons.Rounded.Album) { nav.open(AlbumRoute(lib, track.albumId)) })
                    if (lib != null && track.artistId != null) add(Triple(viewArtist, Icons.Rounded.Person) { nav.open(ArtistRoute(lib, track.artistId)) })
                }
                actions.forEachIndexed { i, (label, icon, action) ->
                    MenuLine(label, icon, if (i == 0) Modifier.focusRequester(first) else Modifier) { onDismiss(); action() }
                }
            }
        }
        LaunchedEffect(Unit) { androidx.compose.runtime.withFrameNanos { }; runCatching { first.requestFocus() } }
    }
}

@Composable
fun MenuLine(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    dev.rustmusic.android.ui.tv.TvFocusable(onClick, modifier.fillMaxWidth().height(46.dp), RoundedCornerShape(12.dp), focusedScale = 1.03f) { focused ->
        Row(Modifier.fillMaxSize().background(if (focused) FocusFill else Color.Transparent).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(20.dp), tint = if (focused) OnFocus else SoftWhite.copy(alpha = 0.8f))
            Text(label, Modifier.padding(start = 14.dp), color = if (focused) OnFocus else SoftWhite, style = sora(15.sp, if (focused) FontWeight.Bold else FontWeight.Medium))
        }
    }
}

/** La durée totale d'une liste, lisible (« 48 min », « 2 h 05 »). */
fun totalDuration(tracks: List<Track>): String = dev.rustmusic.android.ui.components.formatLongDuration(tracks.sumOf { it.duration ?: 0.0 }, compact = true)

/** Vide l'écart de la page quand rien n'est encore sélectionné. */
@Composable
fun FocusOnLoad(memory: FocusMemory, ready: Boolean, fallback: String) {
    LaunchedEffect(ready) { if (ready) memory.restore(fallback) }
}
