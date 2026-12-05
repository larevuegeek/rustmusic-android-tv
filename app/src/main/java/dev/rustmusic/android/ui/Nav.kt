package dev.rustmusic.android.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.navigation.NavHostController
import dev.rustmusic.android.AppContainer
import dev.rustmusic.android.R
import dev.rustmusic.android.data.Mix
import dev.rustmusic.android.data.Profil
import dev.rustmusic.android.data.Track
import dev.rustmusic.android.data.catching
import dev.rustmusic.android.data.readable
import dev.rustmusic.android.text
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

// ─── Destinations ───

/** Les entrées du menu latéral. */
enum class Section { Home, Mixes, Library, Search, Settings }

@Serializable data object HomeRoute
@Serializable data object MixesRoute
@Serializable data class LibraryRoute(val tab: Int = 0)
@Serializable data object SearchRoute
@Serializable data object SettingsRoute
@Serializable data object PlayerRoute
@Serializable data class AlbumRoute(val libraryId: Long, val id: String)
@Serializable data class ArtistRoute(val libraryId: Long, val id: String)
@Serializable data class PlaylistRoute(val id: Long)
@Serializable data object LikedRoute
@Serializable data class GenreRoute(val name: String)
@Serializable data class MixRoute(
    val kind: String,
    val title: String,
    val subtitle: String,
    val tag: String,
    val hue: Float,
    val genre: String? = null,
    val decade: Int? = null,
    val playlist: Long? = null,
)

fun Mix.route() = MixRoute(kind, title, subtitle, tag, hue, genre, decade, playlist)

// ─── Navigation et messages ───

/** Un message bref en bas de l'écran ; [id] distingue deux messages identiques. */
data class Toast(val text: String, val id: Long)

@Stable
class TvNavigator(
    private val controller: NavHostController,
    private val app: AppContainer,
    private val scope: CoroutineScope,
) {
    var toast: Toast? by mutableStateOf(null)
        private set
    /** Le texte du dernier message : il reste affiché pendant que la bulle s'efface. */
    var lastToastText: String by mutableStateOf("")
        private set
    private var toastJob: Job? = null
    /** Le chargement d'une lecture en cours : un second OK le remplace, il ne s'y ajoute pas. */
    private var loadJob: Job? = null

    fun open(route: Any) = controller.navigate(route) { launchSingleTop = true }

    /** Une entrée du menu : on repart de l'accueil, sans empiler les sections. */
    fun section(route: Any) = controller.navigate(route) {
        popUpTo(HomeRoute) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }

    fun back(): Boolean = controller.popBackStack()

    fun toast(text: String) {
        toastJob?.cancel()
        toast = Toast(text, System.nanoTime())
        lastToastText = text
        toastJob = scope.launch { delay(3200); toast = null }
    }

    /** Lance [tracks] et ouvre le lecteur. */
    fun play(tracks: List<Track>, index: Int = 0, shuffle: Boolean = false, positionMs: Long = 0, openPlayer: Boolean = true) {
        if (tracks.isEmpty()) { toast(text(R.string.nav_nothing_to_play)); return }
        app.player.play(tracks, index, shuffle, positionMs)
        if (openPlayer) open(PlayerRoute)
    }

    /** Charge puis lance ; les erreurs deviennent un message. */
    fun playLoading(shuffle: Boolean = false, openPlayer: Boolean = true, load: suspend () -> List<Track>): Job {
        loadJob?.cancel()
        return scope.launch {
            catching { load() }
                .onSuccess { play(it, shuffle = shuffle, openPlayer = openPlayer) }
                .onFailure { toast(it.readable()) }
        }.also { loadJob = it }
    }

    fun playMix(mix: Mix) = playLoading { app.repository.mix(mix.kind, mix.genre, mix.decade, playlist = mix.playlist) }
}

val LocalNav = staticCompositionLocalOf<TvNavigator> { error("Pas de navigateur") }
val LocalProfil = staticCompositionLocalOf<Profil?> { null }

/** Vrai quand la veille musicale couvre les pages : leurs animations (vinyle) s'arrêtent. */
val LocalCovered = androidx.compose.runtime.compositionLocalOf { false }
