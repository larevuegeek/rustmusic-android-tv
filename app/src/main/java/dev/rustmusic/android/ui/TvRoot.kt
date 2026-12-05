package dev.rustmusic.android.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.rustmusic.android.app
import dev.rustmusic.android.data.Profil
import dev.rustmusic.android.data.catching
import dev.rustmusic.android.ui.components.BrandSpot
import dev.rustmusic.android.ui.components.LocalBrandSpot
import dev.rustmusic.android.ui.onboarding.ConnectScreen
import dev.rustmusic.android.ui.theme.Emerald
import dev.rustmusic.android.ui.theme.RustMusicTheme
import dev.rustmusic.android.ui.theme.ThemeMode
import dev.rustmusic.android.ui.theme.parseColor

/** La racine : connexion de la TV, ou l'application du profil choisi ; le splash par-dessus. */
@Composable
fun TvRoot(openPlayerRequest: Boolean, onOpenPlayerConsumed: () -> Unit) {
    val app = LocalContext.current.app
    val session by app.store.state.collectAsStateWithLifecycle()
    var profil by remember { mutableStateOf<Profil?>(null) }
    var splashDone by rememberSaveable { mutableStateOf(false) }
    val brandSpot = remember { BrandSpot(covered = !splashDone) }
    var underSplash by remember { mutableStateOf(!splashDone) }
    val ready = session.isSignedIn && session.profilId != null

    // Session révoquée côté serveur : arrêter la lecture, revenir à la connexion
    LaunchedEffect(Unit) {
        app.client.signedOut.collect {
            app.player.stop()
            app.repository.clearCaches()
            app.store.signOut()
        }
    }
    LaunchedEffect(ready, session.profilId) {
        profil = null
        if (ready) {
            catching { app.repository.me() }.onSuccess { me -> profil = me.profils.firstOrNull { it.id == session.profilId } }
            catching { app.repository.refreshLikes() }
        }
    }
    LaunchedEffect(ready) {
        if (ready) app.reach.reconnected.collect {
            if (profil == null) catching { app.repository.me() }.onSuccess { me -> profil = me.profils.firstOrNull { it.id == app.store.current.profilId } }
            catching { app.repository.refreshLikes() }
        }
    }

    // La TV reste en sombre : le clair éblouit dans un salon
    RustMusicTheme(accent = parseColor(session.accent) ?: Emerald, mode = ThemeMode.Dark) {
        CompositionLocalProvider(LocalBrandSpot provides brandSpot, LocalProfil provides profil) {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (underSplash) 0f else 1f }) {
                    if (ready) {
                        key(session.profilId) { TvShell(openPlayerRequest, onOpenPlayerConsumed) }
                    } else {
                        ConnectScreen()
                    }
                }
                if (!splashDone) {
                    SplashOverlay(
                        onUncover = { underSplash = false },
                        onFinished = { splashDone = true; brandSpot.covered = false },
                    )
                }
            }
        }
    }
}
