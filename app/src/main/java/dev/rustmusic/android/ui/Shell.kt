package dev.rustmusic.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import dev.rustmusic.android.app
import dev.rustmusic.android.ui.detail.AlbumScreen
import dev.rustmusic.android.ui.detail.ArtistScreen
import dev.rustmusic.android.ui.detail.GenreScreen
import dev.rustmusic.android.ui.detail.LikedScreen
import dev.rustmusic.android.ui.detail.MixScreen
import dev.rustmusic.android.ui.detail.PlaylistScreen
import dev.rustmusic.android.ui.home.HomeScreen
import dev.rustmusic.android.ui.library.LibraryScreen
import dev.rustmusic.android.ui.mixes.MixesScreen
import dev.rustmusic.android.ui.player.AmbientScreen
import dev.rustmusic.android.ui.player.PlayerScreen
import dev.rustmusic.android.ui.search.SearchScreen
import dev.rustmusic.android.ui.settings.SettingsScreen
import dev.rustmusic.android.ui.theme.NightInk
import dev.rustmusic.android.ui.theme.SoftWhite
import dev.rustmusic.android.ui.tv.sora
import kotlinx.coroutines.delay

/** Touches qui agissent même pendant la veille musicale. */
private val PassThroughKeys = setOf(
    Key.VolumeUp, Key.VolumeDown, Key.VolumeMute,
    Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause, Key.MediaNext, Key.MediaPrevious, Key.MediaFastForward, Key.MediaRewind,
)

/** Sans toucher la télécommande pendant la lecture : la veille musicale prend l'écran. */
private const val IdleBeforeAmbientMs = 90_000L

/** La coquille : menu latéral, pages, messages et veille musicale. */
@Composable
fun TvShell(openPlayerRequest: Boolean, onOpenPlayerConsumed: () -> Unit) {
    val app = LocalContext.current.app
    val controller = rememberNavController()
    val scope = rememberCoroutineScope()
    val nav = remember { TvNavigator(controller, app, scope) }
    val entry by controller.currentBackStackEntryAsState()
    val dest = entry?.destination
    val onPlayer = dest?.hasRoute<PlayerRoute>() == true

    // La section du menu : celle de la page ouverte, ou la dernière visitée (page d'album…)
    var section by remember { mutableStateOf(Section.Home) }
    LaunchedEffect(dest) {
        when {
            dest == null -> Unit
            dest.hasRoute<HomeRoute>() -> section = Section.Home
            dest.hasRoute<MixesRoute>() -> section = Section.Mixes
            dest.hasRoute<LibraryRoute>() -> section = Section.Library
            dest.hasRoute<SearchRoute>() -> section = Section.Search
            dest.hasRoute<SettingsRoute>() -> section = Section.Settings
        }
    }

    val content = remember { FocusRequester() }
    val railFocus = remember { FocusRequester() }
    var railOpen by remember { mutableStateOf(false) }
    // Le menu quitte l'écran avec le focus sur le lecteur : il ne le signale pas, on le referme ici
    LaunchedEffect(onPlayer) { if (onPlayer) railOpen = false }
    val scrim by animateFloatAsState(if (railOpen) 1f else 0f, tween(220), label = "scrim")

    // Ouvert depuis la session média (« ouvrir l'app » d'une autre télécommande)
    LaunchedEffect(openPlayerRequest) {
        if (openPlayerRequest) {
            if (app.player.state.value.current != null) nav.open(PlayerRoute)
            onOpenPlayerConsumed()
        }
    }
    LaunchedEffect(Unit) { app.player.errors.collect { nav.toast(it) } }
    // Au démarrage, la dernière écoute attend, en pause : le bouton lecture de la télécommande la reprend
    LaunchedEffect(Unit) {
        if (app.player.state.value.current != null) return@LaunchedEffect
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.repository.localResume() }?.let {
            app.player.restore(it.tracks, it.index, it.positionMs)
            return@LaunchedEffect
        }
        app.repository.resumeQueue()?.let { app.player.restore(it.tracks, it.index, it.positionMs) }
    }

    // L'écran reste allumé pendant la lecture : c'est notre veille musicale qui prend le relais
    val playing by app.player.isPlaying.collectAsStateWithLifecycle()
    val view = LocalView.current
    DisposableEffect(playing) {
        view.keepScreenOn = playing
        onDispose { view.keepScreenOn = false }
    }
    // L'heure de la dernière touche : une simple valeur, lue par la minuterie (pas une recomposition par touche)
    val lastInput = remember { longArrayOf(0L) }
    var ambient by remember { mutableStateOf(false) }
    LaunchedEffect(playing) {
        if (!playing) {
            // Une pause, pas le court silence de mise en mémoire entre deux morceaux
            delay(2_000)
            ambient = false
            return@LaunchedEffect
        }
        lastInput[0] = maxOf(lastInput[0], System.currentTimeMillis())
        while (true) {
            val wait = lastInput[0] + IdleBeforeAmbientMs - System.currentTimeMillis()
            if (wait > 0) delay(wait) else { ambient = true; delay(IdleBeforeAmbientMs) }
        }
    }
    // La veille a fini d'apparaître : les pages dessous ne sont plus dessinées
    var covered by remember { mutableStateOf(false) }
    LaunchedEffect(ambient) { if (ambient) { delay(1_000); covered = true } else covered = false }

    // Retour sur une page racine : d'abord le menu, puis (menu ouvert) on quitte l'application
    BackHandler(enabled = !railOpen && !onPlayer && controller.previousBackStackEntry == null) {
        runCatching { railFocus.requestFocus() }
    }

    CompositionLocalProvider(LocalNav provides nav) {
        Box(
            Modifier
                .fillMaxSize()
                .background(NightInk)
                .onPreviewKeyEvent { e ->
                    lastInput[0] = System.currentTimeMillis()
                    // Une touche pendant la veille : on revient, sans que la touche agisse (sauf le
                    // volume et les touches média, qui agissent sans réveiller l'écran)
                    if (ambient && e.key !in PassThroughKeys) {
                        if (e.type == KeyEventType.KeyUp) ambient = false
                        true
                    } else false
                },
        ) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (covered) 0f else 1f }.focusRequester(content).focusRestorer().focusGroup()) {
              CompositionLocalProvider(LocalCovered provides covered) {
                NavHost(
                    controller, HomeRoute,
                    enterTransition = { fadeIn(tween(240)) },
                    exitTransition = { fadeOut(tween(160)) },
                    popEnterTransition = { fadeIn(tween(240)) },
                    popExitTransition = { fadeOut(tween(160)) },
                ) {
                    composable<HomeRoute> { HomeScreen() }
                    composable<MixesRoute> { MixesScreen() }
                    composable<LibraryRoute> { LibraryScreen(it.toRoute<LibraryRoute>().tab) }
                    composable<SearchRoute> { SearchScreen() }
                    composable<SettingsRoute> { SettingsScreen() }
                    composable<PlayerRoute> { PlayerScreen() }
                    composable<AlbumRoute> { val r = it.toRoute<AlbumRoute>(); AlbumScreen(r.libraryId, r.id) }
                    composable<ArtistRoute> { val r = it.toRoute<ArtistRoute>(); ArtistScreen(r.libraryId, r.id) }
                    composable<PlaylistRoute> { PlaylistScreen(it.toRoute<PlaylistRoute>().id) }
                    composable<LikedRoute> { LikedScreen() }
                    composable<GenreRoute> { GenreScreen(it.toRoute<GenreRoute>().name) }
                    composable<MixRoute> { MixScreen(it.toRoute<MixRoute>()) }
                }
              }
            }
            if (!onPlayer) {
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = scrim }.background(Color.Black.copy(alpha = 0.38f)))
                val current by app.player.current.collectAsStateWithLifecycle()
                Rail(
                    section, content,
                    onOpen = { s ->
                        when (s) {
                            Section.Home -> nav.section(HomeRoute)
                            Section.Mixes -> nav.section(MixesRoute)
                            Section.Library -> nav.section(LibraryRoute())
                            Section.Search -> nav.section(SearchRoute)
                            Section.Settings -> nav.section(SettingsRoute)
                        }
                        runCatching { content.requestFocus() }
                    },
                    onExpanded = { railOpen = it },
                    nowPlaying = current,
                    onNowPlaying = { nav.open(PlayerRoute) },
                    modifier = Modifier.focusRequester(railFocus),
                )
            }

            // Messages, en bas à droite
            AnimatedVisibility(
                nav.toast != null,
                Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = 32.dp),
                enter = fadeIn() + slideInVertically { it / 2 },
                exit = fadeOut() + slideOutVertically { it / 2 },
            ) {
                // Le dernier message reste écrit pendant qu'il s'efface
                val text = nav.lastToastText
                Row(
                    Modifier.background(Color(0xF01B211E), RoundedCornerShape(14.dp)).padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Info, null, Modifier.size(18.dp).padding(end = 0.dp), tint = SoftWhite.copy(alpha = 0.7f))
                    Text(text, Modifier.padding(start = 10.dp), color = SoftWhite, style = sora(14.sp, FontWeight.SemiBold))
                }
            }

            AnimatedVisibility(ambient, enter = fadeIn(tween(900)), exit = fadeOut(tween(400))) {
                AmbientScreen()
            }
        }
    }
}
