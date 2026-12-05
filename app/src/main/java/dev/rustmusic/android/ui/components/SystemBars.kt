package dev.rustmusic.android.ui.components

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/**
 * Couleur des icônes des barres système. Chaque écran posé sur un fond sombre (lecteur,
 * en-tête d'artiste) dépose une demande ; la plus récente l'emporte, et le thème reprend la
 * main quand il n'en reste aucune. Le lecteur ouvert par-dessus une page d'artiste et refermé
 * rend donc la barre à la page d'artiste, et non au thème.
 */
private class BarRequest(var lightIcons: Boolean)

private val requests = mutableStateListOf<BarRequest>()

/** Demande des icônes claires ([lightIcons]) ou sombres tant que l'appelant est affiché. */
@Composable
fun SystemBarIcons(lightIcons: Boolean) {
    val request = remember { BarRequest(lightIcons) }
    DisposableEffect(request) {
        requests += request
        onDispose { requests -= request }
    }
    SideEffect {
        if (request.lightIcons != lightIcons) {
            request.lightIcons = lightIcons
            // Remplacer l'entrée pour que l'observateur voie le changement
            val i = requests.indexOf(request)
            if (i >= 0) { requests.removeAt(i); requests.add(i, request) }
        }
    }
}

/** Applique les demandes à la fenêtre ; à placer une fois, sous le thème. */
@Composable
fun ApplySystemBars(darkTheme: Boolean) {
    val view = LocalView.current
    if (view.isInEditMode) return
    LaunchedEffect(view, darkTheme) {
        val window = (view.context as? Activity)?.window ?: return@LaunchedEffect
        val bars = WindowCompat.getInsetsController(window, view)
        snapshotFlow { requests.lastOrNull()?.lightIcons ?: darkTheme }.collect { light ->
            bars.isAppearanceLightStatusBars = !light
            bars.isAppearanceLightNavigationBars = !light
        }
    }
}
