package dev.rustmusic.android.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.rustmusic.android.R
import dev.rustmusic.android.app
import dev.rustmusic.android.data.Album
import dev.rustmusic.android.data.GenreMix
import dev.rustmusic.android.data.Mix
import dev.rustmusic.android.data.Playlist
import dev.rustmusic.android.data.RecentFile
import dev.rustmusic.android.data.Repository
import dev.rustmusic.android.data.Track
import dev.rustmusic.android.data.catching
import dev.rustmusic.android.data.dailyGenreMixes
import dev.rustmusic.android.data.featuredMixes
import dev.rustmusic.android.data.genreCovers
import dev.rustmusic.android.data.genreMixes
import dev.rustmusic.android.data.readable
import dev.rustmusic.android.text
import dev.rustmusic.android.ui.AlbumRoute
import dev.rustmusic.android.ui.GenreRoute
import dev.rustmusic.android.ui.LocalNav
import dev.rustmusic.android.ui.LocalProfil
import dev.rustmusic.android.ui.PlayerRoute
import dev.rustmusic.android.ui.PlaylistRoute
import dev.rustmusic.android.ui.components.BlurredArtwork
import dev.rustmusic.android.ui.components.Load
import dev.rustmusic.android.ui.components.formatTime
import dev.rustmusic.android.ui.components.formatCount
import dev.rustmusic.android.ui.components.quality
import dev.rustmusic.android.ui.components.rememberLoad
import dev.rustmusic.android.ui.route
import dev.rustmusic.android.ui.theme.NightInk
import dev.rustmusic.android.ui.theme.Rm
import dev.rustmusic.android.ui.theme.SoftWhite
import dev.rustmusic.android.ui.tv.ButtonKind
import dev.rustmusic.android.ui.tv.ButtonRow
import dev.rustmusic.android.ui.tv.ContentStart
import dev.rustmusic.android.ui.tv.CoverCard
import dev.rustmusic.android.ui.tv.Dim
import dev.rustmusic.android.ui.tv.Eyebrow
import dev.rustmusic.android.ui.tv.MixCard
import dev.rustmusic.android.ui.tv.PivotSpec
import dev.rustmusic.android.ui.tv.QualityChip
import dev.rustmusic.android.ui.tv.SectionTitle
import dev.rustmusic.android.ui.tv.SleeveWithVinyl
import dev.rustmusic.android.ui.tv.StatusScreen
import dev.rustmusic.android.ui.tv.softEdges
import dev.rustmusic.android.ui.tv.TvButton
import dev.rustmusic.android.ui.tv.TvRow
import dev.rustmusic.android.ui.tv.bottomSpace
import dev.rustmusic.android.ui.tv.mono
import dev.rustmusic.android.ui.tv.rememberFocusMemory
import dev.rustmusic.android.ui.tv.remembered
import dev.rustmusic.android.ui.tv.sora
import dev.rustmusic.android.ui.tv.titleStyle
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.draw.drawBehind
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import java.util.Calendar

private data class HomeData(
    val recent: List<RecentFile>,
    /** La dernière écoute, complète (qualité, année) : la carte « Reprendre ». */
    val resume: Track?,
    val recentCovers: Map<String, String?>,
    val mixes: List<Mix>,
    val recentlyAdded: List<Album>,
    val playlists: List<Playlist>,
    val covers: Map<String, List<String>>,
    val genres: List<GenreMix>,
    val genreCovers: Map<String, List<String>>,
    val libraryId: Long,
)

private suspend fun loadHome(repo: Repository): HomeData = coroutineScope {
    val libraryId = repo.libraryId()
    val recent = async { repo.recent().distinctBy { it.path }.take(20) }
    val genres = async { repo.mixGenres() }
    val albums = async { catching { repo.albums() }.getOrDefault(emptyList()) }
    val playlists = async { catching { repo.playlists() }.getOrDefault(emptyList()).sortedByDescending { it.pinned } }
    val covers = async { repo.collectionCovers() }
    val featured = async { repo.featuredMixes() }
    val resume = async { recent.await().firstOrNull()?.let { r -> catching { repo.tracksByPaths(listOf(r.path)).firstOrNull() }.getOrNull() } }
    val all = albums.await()
    val g = genres.await()
    val recentFiles = recent.await()
    val resumeTrack = resume.await()
    val featuredMixes = featured.await()
    val playlistList = playlists.await()
    val collectionCovers = covers.await()
    // Les tris et recherches sur des milliers d'albums, hors du fil de l'interface
    withContext(Dispatchers.Default) {
        val topGenres = g.filter { it.tracks > 0 }.sortedByDescending { it.tracks }.take(12)
        // Les albums par titre, une fois : chaque écoute récente y retrouve sa pochette sans tout parcourir
        val byTitle = all.filter { it.cover != null }.groupBy { it.title.lowercase() }
        HomeData(
            recent = recentFiles,
            resume = resumeTrack,
            recentCovers = recentFiles.associate { r ->
                r.path to (r.thumbnailPath ?: r.album?.let { byTitle[it.lowercase()] }?.firstOrNull { a ->
                    r.artist == null || a.artist.equals(r.artist, ignoreCase = true)
                }?.cover)
            },
            // Seuls les huit premiers genres assez fournis servent aux mix du jour
            mixes = featuredMixes + dailyGenreMixes(genreMixes(g.filter { it.tracks >= 10 }.take(8), all)),
            recentlyAdded = all.filter { !it.participation }.sortedByDescending { it.createdAt ?: "" }.take(24),
            playlists = playlistList,
            covers = collectionCovers,
            genres = topGenres,
            genreCovers = topGenres.associate { it.name to genreCovers(all, it.name, 4) },
            libraryId = libraryId,
        )
    }
}

/** « Bonjour », ou « Bonjour, [name] » quand le profil a un nom. */
private fun greeting(name: String?): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
    in 5..11 -> if (name == null) text(R.string.home_greeting_morning) else text(R.string.home_greeting_morning_named, name)
    in 12..17 -> if (name == null) text(R.string.home_greeting_afternoon) else text(R.string.home_greeting_afternoon_named, name)
    else -> if (name == null) text(R.string.home_greeting_evening) else text(R.string.home_greeting_evening_named, name)
}

@Composable
fun HomeScreen() {
    val app = LocalContext.current.app
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val playlistsVersion by app.repository.playlistsVersion.collectAsStateWithLifecycle()
    // Un autre morceau, ou plus rien en lecture : « Reprendre » et « Écoutés récemment » se mettent à jour
    val playingPath by app.player.currentPath.collectAsStateWithLifecycle()
    val loaded = rememberLoad("home", playlistsVersion to playingPath) { loadHome(app.repository) }
    val memory = rememberFocusMemory()
    val list = rememberLazyListState()

    fun playRecent(data: HomeData, index: Int, resume: Boolean) = scope.launch {
        // Dans l'ordre des écoutes : la suite de la file suit « Écoutés récemment »
        catching { app.repository.tracksInOrder(data.recent.map { it.path }) }
            .onSuccess { tracks ->
                val found = tracks.indexOfFirst { it.path == data.recent[index].path }
                // Le fichier a disparu (supprimé, renommé, hors ligne) : on le dit, plutôt que lire un autre titre
                if (found < 0) { nav.toast(text(R.string.home_track_unavailable)); return@onSuccess }
                val position = if (resume) (data.recent[index].lastPosition * 1000).toLong() else 0L
                nav.play(tracks, found, positionMs = position)
            }
            .onFailure { nav.toast(it.readable()) }
    }

    val data = (loaded.state as? Load.Ok)?.value
    LaunchedEffect(data != null) { if (data != null) memory.restore("hero-main") }

    Box(Modifier.fillMaxSize().background(NightInk)) {
        when (val s = loaded.state) {
            is Load.Loading -> StatusScreen(loading = true)
            is Load.Failed -> StatusScreen(message = s.message, onRetry = loaded.reload)
            is Load.Ok -> {
                val d = s.value
                Backdrop(app.player.current.collectAsStateWithLifecycle().value?.thumbnailPath ?: d.resume?.thumbnailPath ?: d.recentCovers[d.recent.firstOrNull()?.path], d.resume?.album ?: "home")
                CompositionLocalProvider(LocalBringIntoViewSpec provides remember { PivotSpec(0.34f) }) {
                    LazyColumn(Modifier.fillMaxSize(), state = list) {
                        item(key = "hero") {
                            Hero(d, memory, onResume = { playRecent(d, 0, resume = true) })
                        }
                        // Un morceau par album : six fois la même pochette ne dit rien
                        val recentRow = d.recent.drop(1).distinctBy { (it.album ?: it.path).lowercase() }
                        if (recentRow.isNotEmpty()) {
                            item(key = "recent-h") { SectionTitle(stringResource(R.string.home_recently_played)) }
                            item(key = "recent") {
                                TvRow {
                                    items(recentRow, key = { r -> r.path }) { r ->
                                        CoverCard(
                                            d.recentCovers[r.path], r.album ?: r.path, r.title ?: r.path.substringAfterLast('/'), r.artist ?: r.album,
                                            onClick = { playRecent(d, d.recent.indexOf(r), resume = false) },
                                            modifier = Modifier.remembered(memory, "recent:${r.path}"),
                                        )
                                    }
                                }
                            }
                        }
                        if (d.mixes.isNotEmpty()) {
                            item(key = "mixes-h") { SectionTitle(stringResource(R.string.home_mixes_for_you), Modifier.padding(top = 18.dp)) }
                            item(key = "mixes") {
                                TvRow {
                                    items(d.mixes, key = { "${it.kind}:${it.genre}:${it.decade}" }) { m ->
                                        MixCard(
                                            m, onClick = { nav.open(m.route()) },
                                            modifier = Modifier.remembered(memory, "mix:${m.kind}:${m.genre}"),
                                            onLongClick = { nav.playMix(m) },
                                        )
                                    }
                                }
                            }
                        }
                        if (d.recentlyAdded.isNotEmpty()) {
                            item(key = "added-h") { SectionTitle(stringResource(R.string.home_recently_added), Modifier.padding(top = 18.dp)) }
                            item(key = "added") {
                                TvRow {
                                    items(d.recentlyAdded, key = { it.id }) { a ->
                                        CoverCard(
                                            a.cover, a.title, a.title, listOfNotNull(a.artist.ifBlank { null }, a.year?.toString()).joinToString(" · "),
                                            onClick = { nav.open(AlbumRoute(a.libraryId, a.id)) },
                                            modifier = Modifier.remembered(memory, "album:${a.id}"),
                                            size = 140.dp,
                                            quality = a.quality(),
                                        )
                                    }
                                }
                            }
                        }
                        if (d.playlists.isNotEmpty()) {
                            item(key = "pl-h") { SectionTitle(stringResource(R.string.home_your_playlists), Modifier.padding(top = 18.dp)) }
                            item(key = "pl") {
                                TvRow {
                                    items(d.playlists, key = { it.id }) { p ->
                                        CoverCard(
                                            p.cover, p.name, p.name, pluralStringResource(R.plurals.common_tracks, p.trackCount.toInt(), formatCount(p.trackCount)),
                                            onClick = { nav.open(PlaylistRoute(p.id)) },
                                            modifier = Modifier.remembered(memory, "playlist:${p.id}"),
                                            covers = d.covers["playlist:${p.id}"],
                                        )
                                    }
                                }
                            }
                        }
                        if (d.genres.isNotEmpty()) {
                            item(key = "genres-h") { SectionTitle(stringResource(R.string.home_explore_by_genre), Modifier.padding(top = 18.dp)) }
                            item(key = "genres") {
                                TvRow {
                                    items(d.genres, key = { it.name }) { g ->
                                        CoverCard(
                                            d.genreCovers[g.name]?.firstOrNull(), g.name, g.name, pluralStringResource(R.plurals.common_tracks, g.tracks.toInt(), formatCount(g.tracks)),
                                            onClick = { nav.open(GenreRoute(g.name)) },
                                            modifier = Modifier.remembered(memory, "genre:${g.name}"),
                                            covers = d.genreCovers[g.name],
                                        )
                                    }
                                }
                            }
                        }
                        bottomSpace()
                    }
                }
            }
        }
    }
}

/** La pochette floutée en fond, à droite, fondue dans le noir vers la gauche et le bas. */
@Composable
private fun Backdrop(path: String?, seed: String) {
    Box(Modifier.fillMaxSize()) {
        BlurredArtwork(
            path, seed, 46.dp,
            Modifier.align(Alignment.TopEnd).offset(x = 120.dp, y = (-180).dp).size(760.dp).softEdges(0.55f),
        )
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0.08f to NightInk, 0.38f to NightInk.copy(alpha = 0.82f), 0.75f to NightInk.copy(alpha = 0.25f), 1f to NightInk.copy(alpha = 0.4f))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.3f to Color.Transparent, 0.56f to NightInk.copy(alpha = 0.9f), 0.66f to NightInk)))
    }
}

/**
 * En haut de l'accueil : le morceau en cours (s'il y en a un), sinon la dernière écoute à
 * reprendre, en grand, avec sa pochette posée sur le vinyle.
 */
@Composable
private fun Hero(d: HomeData, memory: dev.rustmusic.android.ui.tv.FocusMemory, onResume: () -> Unit) {
    val app = LocalContext.current.app
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val state by app.player.state.collectAsStateWithLifecycle()
    val liked by app.repository.liked.collectAsStateWithLifecycle()
    val profil = LocalProfil.current

    val current = state.current
    val last = d.recent.firstOrNull()
    val track: Track? = current ?: d.resume
    val title = current?.title ?: last?.title ?: d.resume?.title
    val artist = current?.artist ?: last?.artist
    val album = current?.album ?: last?.album
    val year = (current ?: d.resume)?.year
    val durationS = current?.let { state.durationMs / 1000.0 } ?: last?.duration ?: d.resume?.duration
    val cover = current?.thumbnailPath ?: d.resume?.thumbnailPath ?: last?.let { d.recentCovers[it.path] }

    Row(Modifier.fillMaxWidth().height(300.dp).padding(start = ContentStart, top = 50.dp, end = 48.dp)) {
        Column(Modifier.weight(1f)) {
            if (title == null) {
                // Rien écouté encore : un simple bonjour
                Eyebrow("RustMusic")
                Spacer(Modifier.height(10.dp))
                Text(greeting(profil?.name), color = SoftWhite, style = titleStyle(44.sp), maxLines = 2)
                Spacer(Modifier.height(24.dp))
                ButtonRow {
                    TvButton(stringResource(R.string.home_random_mix), { nav.playMix(dev.rustmusic.android.data.FixedMixes.last()) }, Modifier.remembered(memory, "hero-main"), Icons.Rounded.Shuffle, ButtonKind.Accent, 46.dp)
                }
                return@Column
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (current != null && state.isPlaying) androidx.compose.material3.Icon(Icons.Rounded.GraphicEq, null, Modifier.size(14.dp).padding(end = 2.dp), tint = Rm.colors.accentText)
                Eyebrow(
                    if (current != null) (if (state.isPlaying) " " + stringResource(R.string.home_playing) else stringResource(R.string.home_paused))
                    else stringResource(R.string.home_resume_listening),
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(title, color = SoftWhite, style = titleStyle(44.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(8.dp))
            Text(
                listOfNotNull(artist, album, year).joinToString(" · "),
                color = SoftWhite.copy(alpha = 0.72f), style = sora(15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                track?.quality()?.let { QualityChip(it, Modifier.padding(end = 12.dp)) }
                val total = durationS ?: 0.0
                if (total > 0) HeroProgress(total, if (current != null) null else last?.lastPosition ?: 0.0)
            }
            Spacer(Modifier.height(24.dp))
            ButtonRow {
                if (current != null) {
                    TvButton(stringResource(R.string.home_player), { nav.open(PlayerRoute) }, Modifier.remembered(memory, "hero-main"), Icons.Rounded.Headphones, ButtonKind.Accent, 46.dp)
                    TvButton(
                        stringResource(if (state.isPlaying) R.string.home_pause else R.string.home_play), { app.player.togglePlay() }, Modifier.remembered(memory, "hero-toggle"),
                        if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, ButtonKind.Glass, 46.dp,
                    )
                } else {
                    TvButton(stringResource(R.string.home_resume), onResume, Modifier.remembered(memory, "hero-main"), Icons.Rounded.PlayArrow, ButtonKind.Accent, 46.dp)
                    TvButton(stringResource(R.string.home_shuffle), { nav.playMix(dev.rustmusic.android.data.FixedMixes.last()) }, Modifier.remembered(memory, "hero-shuffle"), Icons.Rounded.Shuffle, ButtonKind.Glass, 46.dp)
                }
                if (track != null) {
                    TvButton(
                        null, { scope.launch { catching { app.repository.setLiked(track, !(track.path in liked)) }.onFailure { nav.toast(it.readable()) } } },
                        Modifier.remembered(memory, "hero-like"),
                        if (track.path in liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, ButtonKind.Glass, 46.dp,
                        iconTint = if (track.path in liked) Rm.colors.accent else null,
                    )
                }
            }
        }
        if (cover != null || title != null) {
            val spin = remember { androidx.compose.animation.core.Animatable(0f) }
            val covered = dev.rustmusic.android.ui.LocalCovered.current
            LaunchedEffect(state.isPlaying && current != null && !covered) {
                if (state.isPlaying && current != null && !covered) while (true) {
                    spin.animateTo(spin.value + 360f, androidx.compose.animation.core.tween(3600, easing = androidx.compose.animation.core.LinearEasing))
                }
            }
            SleeveWithVinyl(cover, album ?: title ?: "", 212.dp, Modifier.padding(top = 2.dp), spin = { spin.value })
        }
    }
}

/**
 * La progression du Hero, à part : elle seule suit la position (quatre fois par seconde), pas le
 * reste du Hero. [fixedS] : la position d'une écoute à reprendre (rien ne joue).
 */
@Composable
private fun HeroProgress(totalS: Double, fixedS: Double?) {
    val app = LocalContext.current.app
    val accent = Rm.colors.accent
    val position = app.player.position.collectAsStateWithLifecycle()
    val seconds by app.player.seconds.collectAsStateWithLifecycle()
    Box(
        Modifier.width(200.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.16f)).drawBehind {
            val s = fixedS ?: (position.value / 1000.0)
            drawRect(accent, size = size.copy(width = size.width * (s / totalS).toFloat().coerceIn(0f, 1f)))
        },
    )
    Text("${formatTime(fixedS ?: seconds.toDouble())} / ${formatTime(totalS)}", Modifier.padding(start = 12.dp), color = Dim, style = mono(12.sp))
}
