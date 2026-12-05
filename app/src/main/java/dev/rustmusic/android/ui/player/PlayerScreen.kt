package dev.rustmusic.android.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.rustmusic.android.ui.tv.fadeVertical
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.rustmusic.android.R
import dev.rustmusic.android.app
import dev.rustmusic.android.data.LyricLine
import dev.rustmusic.android.data.Track
import dev.rustmusic.android.data.catching
import dev.rustmusic.android.data.parseLrc
import dev.rustmusic.android.data.readable
import dev.rustmusic.android.playback.RepeatMode
import dev.rustmusic.android.ui.LocalNav
import dev.rustmusic.android.ui.components.Artwork
import dev.rustmusic.android.ui.components.BlurredArtwork
import dev.rustmusic.android.ui.components.formatBytes
import dev.rustmusic.android.ui.components.formatTime
import dev.rustmusic.android.ui.components.kbps
import dev.rustmusic.android.ui.components.quality
import dev.rustmusic.android.ui.detail.MenuLine
import dev.rustmusic.android.ui.theme.NightInk
import dev.rustmusic.android.ui.theme.Rm
import dev.rustmusic.android.ui.theme.SoftWhite
import dev.rustmusic.android.ui.tv.ButtonKind
import dev.rustmusic.android.ui.tv.Dim
import dev.rustmusic.android.ui.tv.Eyebrow
import dev.rustmusic.android.ui.tv.Faint
import dev.rustmusic.android.ui.tv.FocusFill
import dev.rustmusic.android.ui.tv.Glass
import dev.rustmusic.android.ui.tv.OnFocus
import dev.rustmusic.android.ui.tv.QualityChip
import dev.rustmusic.android.ui.tv.SleeveWithVinyl
import dev.rustmusic.android.ui.tv.Tag
import dev.rustmusic.android.ui.tv.TvButton
import dev.rustmusic.android.ui.tv.TvFocusable
import dev.rustmusic.android.ui.tv.mono
import dev.rustmusic.android.ui.tv.sora
import dev.rustmusic.android.ui.tv.titleStyle
import kotlinx.coroutines.launch

/** Un pas d'avance ou de recul sur la barre de progression (← →). */
private const val SeekStepMs = 10_000L

private enum class Panel { None, Lyrics, Queue, Info }

/** Le lecteur plein écran : pochette sur son vinyle, titre lisible de loin, commandes au centre. */
@Composable
fun PlayerScreen() {
    val app = LocalContext.current.app
    val nav = LocalNav.current
    val state by app.player.state.collectAsStateWithLifecycle()
    val track = state.current
    // Plus rien à lire : on referme. Une lecture qui se prépare encore (longue file) n'a pas
    // encore de morceau : on lui laisse le temps d'arriver
    var seen by remember { mutableStateOf(track != null) }
    LaunchedEffect(track == null) {
        if (track != null) { seen = true; return@LaunchedEffect }
        if (!seen) kotlinx.coroutines.delay(10_000)
        nav.back()
    }
    if (track == null) { dev.rustmusic.android.ui.tv.StatusScreen(Modifier.background(NightInk), loading = true); return }
    val covered = dev.rustmusic.android.ui.LocalCovered.current

    var panel by remember { mutableStateOf(Panel.None) }
    val playFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { androidx.compose.runtime.withFrameNanos { }; runCatching { playFocus.requestFocus() } }

    // Le vinyle tourne pendant la lecture
    val spin = remember { Animatable(0f) }
    LaunchedEffect(state.isPlaying && !covered) {
        if (state.isPlaying && !covered) while (true) spin.animateTo(spin.value + 360f, tween(3600, easing = LinearEasing))
    }

    Box(Modifier.fillMaxSize().background(NightInk)) {
        BlurredArtwork(track.thumbnailPath, track.album ?: track.title, 70.dp, Modifier.fillMaxSize().graphicsLayer { alpha = 0.9f; scaleX = 1.4f; scaleY = 1.4f })
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.42f)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.55f))))

        val next = when {
            state.repeat == RepeatMode.ONE -> track
            state.upNext.isEmpty() && state.repeat == RepeatMode.ALL -> state.played.firstOrNull()?.value
            else -> state.upNext.firstOrNull()?.value
        }
        UpNext(next, Modifier.align(Alignment.TopEnd).padding(top = 34.dp, end = 48.dp))

        SleeveWithVinyl(track.thumbnailPath, track.album ?: track.title, 290.dp, Modifier.offset(x = 64.dp, y = 62.dp), spin = { spin.value })

        Box(Modifier.offset(x = 500.dp, y = 96.dp).width(412.dp).height(270.dp)) {
            AnimatedContent(panel == Panel.Lyrics, transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(160)) }, label = "lyrics") { lyrics ->
                if (lyrics) LyricsView(track) else TrackTitle(track)
            }
        }

        Column(Modifier.align(Alignment.BottomCenter).padding(start = 64.dp, end = 64.dp, bottom = 40.dp)) {
            SeekBar(state.durationMs, track.path)
            Spacer(Modifier.height(18.dp))
            Box(Modifier.fillMaxWidth()) {
                Row(Modifier.align(Alignment.CenterStart), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Pill(stringResource(R.string.player_lyrics), Icons.Rounded.Lyrics, panel == Panel.Lyrics) { panel = if (panel == Panel.Lyrics) Panel.None else Panel.Lyrics }
                    Pill(stringResource(R.string.player_queue), Icons.Rounded.QueueMusic, false) { panel = Panel.Queue }
                }
                // Au centre, seulement l'essentiel : précédent, lecture, suivant
                Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Transport(Icons.Rounded.SkipPrevious, stringResource(R.string.player_previous), 52) { app.player.previous() }
                    PlayButton(state.isPlaying, Modifier.focusRequester(playFocus)) { app.player.togglePlay() }
                    Transport(Icons.Rounded.SkipNext, stringResource(R.string.player_next), 52) { app.player.next() }
                }
                Row(Modifier.align(Alignment.CenterEnd), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Transport(Icons.Rounded.Shuffle, stringResource(R.string.player_shuffle), 44, state.shuffle) { app.player.toggleShuffle() }
                    Transport(if (state.repeat == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, stringResource(R.string.player_repeat), 44, state.repeat != RepeatMode.OFF) { app.player.cycleRepeat() }
                    LikeButton(track)
                    Pill(stringResource(R.string.player_info), Icons.Rounded.Info, false) { panel = Panel.Info }
                }
            }
        }
    }

    when (panel) {
        Panel.Queue -> QueuePanel(onDismiss = { panel = Panel.None })
        Panel.Info -> InfoPanel(track, onDismiss = { panel = Panel.None })
        else -> Unit
    }
}

@Composable
private fun TrackTitle(track: Track) {
    Column(Modifier.padding(top = 24.dp)) {
        Eyebrow(stringResource(R.string.player_on_this_tv), color = SoftWhite.copy(alpha = 0.7f))
        Spacer(Modifier.height(10.dp))
        Text(track.title, color = SoftWhite, style = titleStyle(if (track.title.length <= 22) 42.sp else 32.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(10.dp))
        Text(track.artist ?: stringResource(R.string.player_unknown_artist), color = SoftWhite, style = sora(18.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(listOfNotNull(track.album, track.year).joinToString(" · "), Modifier.padding(top = 4.dp), color = Dim, style = sora(14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val q = track.quality()
            QualityChip(q)
            (track.audioFormat ?: track.extension)?.uppercase()?.takeIf { q?.label?.contains(it) != true }?.let { Tag(it, SoftWhite.copy(alpha = 0.75f), Glass) }
        }
    }
}

/** Le morceau suivant, en carte de verre en haut à droite. */
@Composable
private fun UpNext(next: Track?, modifier: Modifier) {
    next ?: return
    Row(
        modifier.background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp)).padding(start = 8.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(next.thumbnailPath, next.album ?: next.title, Modifier.size(34.dp), RoundedCornerShape(6.dp))
        Column(Modifier.padding(start = 10.dp)) {
            Text(stringResource(R.string.player_up_next), color = SoftWhite.copy(alpha = 0.6f), style = sora(10.sp, FontWeight.SemiBold, 0.14.em))
            Text(
                listOfNotNull(next.title, next.artist).joinToString(" · "), Modifier.width(220.dp),
                color = SoftWhite, style = sora(12.5.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * La barre de progression : sélectionnée, elle s'épaissit et ← → avancent ou reculent de dix
 * secondes. La position suit le lecteur ; pendant les pas, la cible s'affiche aussitôt.
 */
@Composable
private fun SeekBar(durationMs: Long, path: String) {
    val app = LocalContext.current.app
    val position by app.player.position.collectAsStateWithLifecycle()
    // Un pas en attente ne passe jamais au morceau suivant
    var target by remember(path) { mutableStateOf<Long?>(null) }
    LaunchedEffect(target) { if (target != null) { kotlinx.coroutines.delay(700); target?.let { app.player.seekTo(it) }; target = null } }
    val shown = target ?: position
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val thickness by animateDpAsState(if (focused) 8.dp else 5.dp, tween(140), label = "bar")
    val fraction = if (durationMs > 0) (shown.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(formatTime(shown / 1000.0), color = SoftWhite, style = mono(13.sp))
        Box(
            Modifier
                .weight(1f)
                .padding(horizontal = 14.dp)
                .height(24.dp)
                .onKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown || durationMs <= 0) return@onKeyEvent false
                    when (e.key) {
                        Key.DirectionLeft -> { target = (shown - SeekStepMs).coerceAtLeast(0); true }
                        // Jamais tout au bout (le morceau finirait), et jamais en arrière
                        Key.DirectionRight -> { target = maxOf(shown, minOf(shown + SeekStepMs, (durationMs - 1000).coerceAtLeast(0))); true }
                        else -> false
                    }
                }
                .focusable(interactionSource = interaction),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(Modifier.fillMaxWidth().height(thickness).clip(CircleShape).background(Color.White.copy(alpha = 0.2f)))
            Box(Modifier.fillMaxWidth(fraction).height(thickness).clip(CircleShape).background(if (focused) Rm.colors.accent else SoftWhite))
            if (focused) Box(
                Modifier.fillMaxWidth(fraction).height(24.dp),
                contentAlignment = Alignment.CenterEnd,
            ) { Box(Modifier.offset(x = 9.dp).size(18.dp).shadow(6.dp, CircleShape).background(FocusFill, CircleShape)) }
        }
        Text(formatTime(durationMs / 1000.0), color = SoftWhite.copy(alpha = 0.7f), style = mono(13.sp))
    }
}

@Composable
private fun PlayButton(playing: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val accent = Rm.colors.accent
    TvFocusable(onClick, modifier.size(68.dp), CircleShape, focusedScale = 1.08f) { focused ->
        // Sélectionné : un anneau d'accent, séparé du disque blanc par un mince filet sombre
        Box(
            Modifier.fillMaxSize()
                .then(if (focused) Modifier.border(2.5.dp, accent, CircleShape).padding(5.dp) else Modifier)
                .background(FocusFill, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, stringResource(if (playing) R.string.player_pause else R.string.player_play), Modifier.size(32.dp), tint = OnFocus)
        }
    }
}

@Composable
private fun Transport(icon: ImageVector, label: String, size: Int, active: Boolean = false, onClick: () -> Unit) {
    TvFocusable(onClick, Modifier.size(size.dp), CircleShape, focusedScale = 1.12f) { focused ->
        Box(Modifier.fillMaxSize().background(if (focused) FocusFill else Color.Transparent), contentAlignment = Alignment.Center) {
            Icon(
                icon, label, Modifier.size((size * 0.5f).dp),
                tint = when {
                    focused -> OnFocus
                    active -> Rm.colors.accent
                    size < 50 -> SoftWhite.copy(alpha = 0.75f)
                    else -> SoftWhite
                },
            )
            if (active && !focused) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp).size(4.dp).background(Rm.colors.accent, CircleShape))
        }
    }
}

@Composable
private fun Pill(label: String, icon: ImageVector, active: Boolean, onClick: () -> Unit) {
    TvFocusable(onClick, Modifier.height(40.dp), RoundedCornerShape(20.dp), focusedScale = 1.06f) { focused ->
        Row(
            Modifier.fillMaxHeight().background(if (focused) FocusFill else if (active) Rm.colors.accent.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.1f)).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, Modifier.size(17.dp), tint = if (focused) OnFocus else if (active) Rm.colors.accentText else SoftWhite)
            Text(label, Modifier.padding(start = 8.dp), color = if (focused) OnFocus else SoftWhite, style = sora(13.sp, FontWeight.SemiBold))
        }
    }
}

@Composable
private fun LikeButton(track: Track) {
    val app = LocalContext.current.app
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val liked by app.repository.liked.collectAsStateWithLifecycle()
    val on = track.path in liked
    TvButton(
        null, { scope.launch { catching { app.repository.setLiked(track, !on) }.onFailure { nav.toast(it.readable()) } } },
        icon = if (on) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, kind = ButtonKind.Glass, height = 40.dp,
        iconTint = if (on) Rm.colors.accent else null,
    )
}

// ─── Paroles ───

@Composable
private fun LyricsView(track: Track) {
    val app = LocalContext.current.app
    var lines by remember(track.path) { mutableStateOf<List<LyricLine>?>(null) }
    var plain by remember(track.path) { mutableStateOf<String?>(null) }
    var done by remember(track.path) { mutableStateOf(false) }
    var failed by remember(track.path) { mutableStateOf(false) }
    LaunchedEffect(track.path) {
        // Serveur injoignable : quelques nouveaux essais avant de le dire
        for (wait in listOf(0L, 3_000L, 10_000L)) {
            kotlinx.coroutines.delay(wait)
            val result = app.repository.lyricsResult(track.path)
            if (result.isFailure) { failed = true; continue }
            val l = result.getOrNull()
            lines = l?.synced?.let(::parseLrc)?.takeIf { it.isNotEmpty() }
            plain = l?.plain
            failed = false
            break
        }
        done = true
    }
    // La position est lue au travers d'états dérivés : l'écran ne change qu'avec la ligne en cours
    val position = app.player.position.collectAsStateWithLifecycle()
    val synced = lines
    when {
        !done -> Unit
        synced != null -> {
            // Avant le premier repère (l'introduction), aucune ligne n'est encore chantée
            val current by remember(synced) { derivedStateOf { synced.indexOfLast { it.timeMs <= position.value } } }
            val list = rememberLazyListState()
            LaunchedEffect(current) { list.animateScrollToItem((current - 2).coerceAtLeast(0)) }
            LazyColumn(Modifier.fillMaxSize().fadeVertical(), state = list, userScrollEnabled = false) {
                itemsIndexed(synced) { i, line ->
                    Text(
                        line.text.ifBlank { "♪" }, Modifier.padding(vertical = 6.dp),
                        color = when {
                            i == current -> SoftWhite
                            i < current -> SoftWhite.copy(alpha = 0.35f)
                            else -> SoftWhite.copy(alpha = 0.55f)
                        },
                        style = sora(if (i == current) 24.sp else 20.sp, if (i == current) FontWeight.ExtraBold else FontWeight.SemiBold, (-0.02).em, 30.sp),
                    )
                }
            }
        }
        plain != null -> {
            // Sans minutage, le texte avance au rythme du morceau : rien à faire défiler à la main
            val scroll = rememberScrollState()
            val duration = app.player.state.collectAsStateWithLifecycle().value.durationMs
            val target by remember(duration) {
                derivedStateOf {
                    val max = scroll.maxValue
                    // Par pas de 24 px : un défilement doux, pas un à chaque tic
                    if (duration > 0 && max < Int.MAX_VALUE) (max * (position.value.toFloat() / duration).coerceIn(0f, 1f)).toInt() / 24 * 24 else 0
                }
            }
            LaunchedEffect(target) { scroll.animateScrollTo(target, tween(900)) }
            Column(Modifier.fillMaxSize().fadeVertical().verticalScroll(scroll, enabled = false)) {
                Text(plain!!, Modifier.padding(vertical = 24.dp), color = SoftWhite.copy(alpha = 0.85f), style = sora(17.sp, FontWeight.Medium, line = 28.sp))
            }
        }
        failed -> Column(Modifier.padding(top = 60.dp)) {
            Text(stringResource(R.string.player_lyrics_unavailable), color = SoftWhite, style = titleStyle(26.sp))
            Text(stringResource(R.string.player_lyrics_no_response), Modifier.padding(top = 8.dp), color = Dim, style = sora(14.sp))
        }
        else -> Column(Modifier.padding(top = 60.dp)) {
            Text(stringResource(R.string.player_no_lyrics), color = SoftWhite, style = titleStyle(26.sp))
            Text(stringResource(R.string.player_no_lyrics_desc), Modifier.padding(top = 8.dp), color = Dim, style = sora(14.sp))
        }
    }
}

// ─── File d'attente ───

@Composable
private fun QueuePanel(onDismiss: () -> Unit) {
    val app = LocalContext.current.app
    val state by app.player.state.collectAsStateWithLifecycle()
    val first = remember { FocusRequester() }
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0.3f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.85f)))) {
            Column(
                Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 27.dp).padding(end = 48.dp).width(400.dp)
                    .background(Color(0xF2131715), RoundedCornerShape(24.dp)).padding(vertical = 20.dp),
            ) {
                Text(stringResource(R.string.player_queue), Modifier.padding(horizontal = 22.dp), color = SoftWhite, style = titleStyle(24.sp))
                Text(
                    when {
                        state.repeat == RepeatMode.ONE -> stringResource(R.string.player_queue_repeat_one)
                        state.upNext.isEmpty() -> stringResource(if (state.repeat == RepeatMode.ALL) R.string.player_queue_restarts else R.string.player_queue_nothing_after)
                        // La liste montrée s'arrête à 200 : le compte, lui, porte sur toute la file
                        state.upNext.size < 200 -> stringResource(R.string.player_queue_up_next, state.upNext.size)
                        !state.shuffle -> stringResource(R.string.player_queue_up_next, state.queue.size - state.index - 1)
                        else -> stringResource(R.string.player_queue_more_than, 200)
                    },
                    Modifier.padding(start = 22.dp, top = 4.dp, bottom = 12.dp), color = Dim, style = sora(13.sp),
                )
                LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp)) {
                    state.current?.let { c ->
                        item(key = "current") { QueueLine(c, true, Modifier.focusRequester(first)) { onDismiss() } }
                    }
                    itemsIndexed(state.upNext, key = { _, v -> "n${v.index}" }) { _, v ->
                        QueueLine(v.value, false) { app.player.skipTo(v.index) }
                    }
                }
            }
        }
        LaunchedEffect(Unit) { androidx.compose.runtime.withFrameNanos { }; runCatching { first.requestFocus() } }
    }
}

@Composable
private fun QueueLine(track: Track, current: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    TvFocusable(onClick, modifier.fillMaxWidth().height(56.dp), RoundedCornerShape(12.dp), focusedScale = 1.03f) { focused ->
        Row(Modifier.fillMaxSize().background(if (focused) FocusFill else Color.Transparent).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Artwork(track.thumbnailPath, track.album ?: track.title, Modifier.size(40.dp), RoundedCornerShape(8.dp))
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(
                    track.title, color = if (focused) OnFocus else if (current) Rm.colors.accentText else SoftWhite,
                    style = sora(14.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(track.artist ?: "", color = if (focused) OnFocus.copy(alpha = 0.6f) else Faint, style = sora(12.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(formatTime(track.duration), color = if (focused) OnFocus.copy(alpha = 0.6f) else Faint, style = mono(12.sp))
        }
    }
}

// ─── Infos ───

@Composable
private fun InfoPanel(track: Track, onDismiss: () -> Unit) {
    val first = remember { FocusRequester() }
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
            Column(Modifier.width(520.dp).background(Color(0xF2131715), RoundedCornerShape(24.dp)).padding(26.dp)) {
                Text(stringResource(R.string.player_info_title), color = SoftWhite, style = titleStyle(24.sp))
                Spacer(Modifier.height(16.dp))
                val resolution = track.bitsPerSample?.let { b ->
                    stringResource(R.string.player_info_resolution_value, b, track.sampleRate?.let { "%.1f kHz".format(it / 1000.0) } ?: "?")
                }
                val rows = listOfNotNull(
                    stringResource(R.string.player_info_label_title) to track.title,
                    track.artist?.let { stringResource(R.string.player_info_label_artist) to it },
                    track.album?.let { stringResource(R.string.player_info_label_album) to it },
                    track.year?.let { stringResource(R.string.player_info_label_year) to it },
                    track.genre?.let { stringResource(R.string.player_info_label_genre) to it },
                    (track.audioFormat ?: track.extension)?.let { stringResource(R.string.player_info_label_format) to it.uppercase() },
                    resolution?.let { stringResource(R.string.player_info_label_resolution) to it },
                    kbps(track.bitrate)?.let { stringResource(R.string.player_info_label_bitrate) to "$it kbit/s" },
                    track.fileSize?.let { stringResource(R.string.player_info_label_size) to formatBytes(it) },
                    track.playCount.takeIf { it > 0 }?.let { stringResource(R.string.player_info_label_plays) to it.toString() },
                )
                rows.forEach { (k, v) ->
                    Row(Modifier.padding(vertical = 5.dp)) {
                        Text(k, Modifier.width(120.dp), color = Faint, style = sora(13.sp))
                        Text(v, color = SoftWhite, style = sora(13.sp, FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.height(16.dp))
                MenuLine(stringResource(R.string.player_close), Icons.Rounded.Info, Modifier.focusRequester(first), onDismiss)
            }
        }
        LaunchedEffect(Unit) { androidx.compose.runtime.withFrameNanos { }; runCatching { first.requestFocus() } }
    }
}
