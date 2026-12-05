package dev.rustmusic.android.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.rustmusic.android.R
import dev.rustmusic.android.app
import dev.rustmusic.android.data.Session
import dev.rustmusic.android.data.readable
import dev.rustmusic.android.ui.theme.Rm
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ok<T>(val value: T, val refreshing: Boolean = false) : Load<T>
    data class Failed(val message: String) : Load<Nothing>
}

/** Le profil et la bibliothèque de la session : ce dont dépend presque tout ce qu'on affiche. */
private fun Session.scopeKey(library: Boolean): String = if (library) "$profilId:$libraryId" else "$profilId"

/**
 * Change quand on passe à un autre profil ou à une autre bibliothèque (et seulement alors) :
 * à mettre dans les `remember` qui gardent des données de la bibliothèque. Sans [library], seul
 * le profil compte (playlists, favoris, page ouverte avec sa propre bibliothèque).
 */
@Composable
fun rememberSessionKey(library: Boolean = true): String {
    val store = LocalContext.current.app.store
    val flow = remember(store, library) { store.state.map { it.scopeKey(library) }.distinctUntilChanged() }
    val key by flow.collectAsStateWithLifecycle(store.current.scopeKey(library))
    return key
}

/** Un chargement qui survit aux rotations et au retour arrière (ViewModel de l'entrée de navigation). */
class LoaderViewModel<T>(reconnected: Flow<Unit>, var version: Any?, var scope: String, private var block: suspend () -> T) : ViewModel() {
    private val _state = MutableStateFlow<Load<T>>(Load.Loading)
    val state: StateFlow<Load<T>> = _state.asStateFlow()
    private var job: Job? = null
    private val reloadAction: () -> Unit = { reload() }
    private var last: Loaded<T>? = null

    init {
        reload()
        // Retour du réseau ou du serveur : un écran en erreur se recharge seul ; un écran
        // servi depuis le cache hors ligne se remet à jour sans indicateur
        viewModelScope.launch { reconnected.collect { reload(silent = _state.value is Load.Ok) } }
    }

    fun reload(silent: Boolean = false) {
        job?.cancel()
        val previous = _state.value
        _state.value = when {
            previous is Load.Ok -> previous.copy(refreshing = !silent)
            previous is Load.Failed && silent -> previous
            else -> Load.Loading
        }
        job = viewModelScope.launch {
            _state.value = try {
                Load.Ok(block())
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (previous is Load.Ok) previous.copy(refreshing = false) else Load.Failed(e.readable())
            }
        }
    }

    /** Nouvelle version : on relit sans vider l'écran, avec le bloc à jour. */
    fun update(version: Any?, block: suspend () -> T) {
        this.version = version
        this.block = block
        // Le premier chargement n'est pas fini : il n'est pas relancé (au démarrage, la reprise
        // de la dernière écoute changerait la version et doublerait les appels, lents à froid)
        if (_state.value is Load.Loading && job?.isActive == true) return
        reload(silent = true)
    }

    /**
     * Autre profil ou autre bibliothèque : le même ViewModel repart de zéro (pas un de plus par
     * bibliothèque visitée), sans jamais montrer les données de l'ancienne.
     */
    fun reset(scope: String, version: Any?, block: suspend () -> T) {
        this.scope = scope
        this.version = version
        this.block = block
        job?.cancel()
        _state.value = Load.Loading
        reload()
    }

    /**
     * Le même objet tant que l'état ne change pas : les listes qui en dépendent ne se reconstruisent
     * (ni ne se retrient) pas à chaque recomposition de leur écran.
     */
    fun loaded(state: Load<T>): Loaded<T> =
        last?.takeIf { it.state === state } ?: Loaded(state, reloadAction).also { last = it }
}

class Loaded<T>(val state: Load<T>, val reload: () -> Unit)

/**
 * [version] : une donnée modifiée ailleurs (mix créé, playlist renommée…). Quand elle change, on
 * relit sans vider l'écran, pour que la liste garde sa position de défilement.
 *
 * Le profil et la bibliothèque actifs font partie de la clé : en changer recharge tout chargement,
 * sans qu'il faille les mettre dans [key]. [library] faux : seul le profil compte.
 */
@Composable
fun <T> rememberLoad(key: String, version: Any? = null, library: Boolean = true, block: suspend () -> T): Loaded<T> {
    val reconnected = LocalContext.current.app.reach.reconnected
    val scope = rememberSessionKey(library)
    val vm: LoaderViewModel<T> = viewModel(key = key) { LoaderViewModel(reconnected, version, scope, block) }
    LaunchedEffect(vm, scope, version) {
        when {
            vm.scope != scope -> vm.reset(scope, version, block)
            vm.version != version -> vm.update(version, block)
        }
    }
    val state by vm.state.collectAsStateWithLifecycle()
    // Le temps que le changement de bibliothèque soit pris en compte : rien plutôt que l'ancienne
    return vm.loaded(if (vm.scope != scope) Load.Loading else state)
}

// ─── Affichage d'un chargement ───

/** Le contenu d'un chargement dans une LazyColumn : progression, erreur avec « Réessayer », ou [content]. */
fun <T> LazyListScope.loadItems(loaded: Loaded<T>, content: LazyListScope.(T) -> Unit) {
    when (val s = loaded.state) {
        is Load.Loading -> item { CenteredProgress() }
        is Load.Failed -> item { ErrorState(s.message, loaded.reload) }
        is Load.Ok -> content(s.value)
    }
}

@Composable
fun CenteredProgress(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(vertical = 80.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = Rm.colors.accent, strokeWidth = 3.dp, modifier = Modifier.size(32.dp))
    }
}

@Composable
fun ErrorState(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 72.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.kit_oops), style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(6.dp))
        Text(message, color = Rm.colors.secondary, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(16.dp))
        dev.rustmusic.android.ui.tv.TvButton(stringResource(R.string.kit_retry), onRetry, icon = Icons.Rounded.Refresh)
    }
}

@Composable
fun EmptyState(title: String, message: String, icon: ImageVector, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 80.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = Rm.colors.tertiary, modifier = Modifier.size(52.dp))
        Spacer(Modifier.height(14.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(message, color = Rm.colors.secondary, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
    }
}
