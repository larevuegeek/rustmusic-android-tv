package dev.rustmusic.android.ui.onboarding

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.rustmusic.android.R
import dev.rustmusic.android.app
import dev.rustmusic.android.data.AppSession
import dev.rustmusic.android.data.LoginData
import dev.rustmusic.android.data.LoginRequest
import dev.rustmusic.android.data.PairingClaimRequest
import dev.rustmusic.android.data.Profil
import dev.rustmusic.android.data.RefreshRequest
import dev.rustmusic.android.data.TwoFactorRequest
import dev.rustmusic.android.data.catching
import dev.rustmusic.android.data.readable
import dev.rustmusic.android.data.unwrap
import dev.rustmusic.android.data.demo.DemoServer
import dev.rustmusic.android.text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Les étapes de l'accueil, du choix du serveur à celui du profil. */
sealed interface Step {
    data object Server : Step
    data class Login(val url: String, val name: String?) : Step
    data class TwoFactor(val url: String, val challenge: String) : Step
    /** L'étape principale sur la TV : saisir le code d'appairage ([url] : serveur choisi, sinon celui trouvé sur le réseau). */
    data class Pair(val url: String?, val name: String?) : Step
    data class Profiles(val profils: List<Profil>) : Step
}

/** [errorId] : numéro de l'erreur, pour qu'un même message répété soit vu comme une nouvelle erreur. */
data class OnboardingState(val step: Step = Step.Pair(null, null), val busy: Boolean = false, val error: String? = null, val errorId: Int = 0)

private enum class Phase { SignedOut, NeedsProfile, Ready }

class OnboardingViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.app
    private val _state = MutableStateFlow(OnboardingState())
    val state = _state.asStateFlow()
    private var job: Job? = null
    /** Change à chaque redémarrage : une tâche d'avant n'écrit plus dans l'état. */
    private var generation = 0

    init {
        // Le ViewModel vit aussi longtemps que l'activité : chaque déconnexion (ou session
        // révoquée) doit repartir d'un accueil neuf, pas de la dernière étape du compte précédent
        viewModelScope.launch {
            var previous: Phase? = null
            app.store.state.map { s ->
                when {
                    !s.isSignedIn -> Phase.SignedOut
                    s.profilId == null -> Phase.NeedsProfile
                    else -> Phase.Ready
                }
            }.distinctUntilChanged().collect { phase ->
                val before = previous
                previous = phase
                when {
                    before == null -> restart()
                    before == Phase.Ready -> restart()
                    // Session révoquée pendant le choix du profil (pas nos propres jetons retirés après un échec)
                    before == Phase.NeedsProfile && phase == Phase.SignedOut && !_state.value.busy -> restart()
                }
            }
        }
    }

    /** Accueil neuf ; jetons présents mais aucun profil choisi : reprendre au choix du profil. */
    private fun restart() {
        generation++
        job?.cancel()
        _state.value = OnboardingState()
        if (app.store.current.isSignedIn && app.store.current.profilId == null) loadProfiles()
    }

    private fun fail(message: String) = _state.update { it.copy(error = message, errorId = it.errorId + 1) }

    /** Lance [block] ; `false` si une autre action est déjà en cours (rien n'est fait). */
    private fun run(block: suspend () -> Unit): Boolean {
        if (_state.value.busy) return false
        val gen = generation
        _state.update { it.copy(busy = true, error = null) }
        job = viewModelScope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (gen == generation) fail(e.readable()) }
            finally { if (gen == generation) _state.update { it.copy(busy = false) } }
        }
        return true
    }

    /** Nouveau serveur : les jetons de l'ancien ne doivent jamais lui être envoyés. */
    private suspend fun useServer(url: String, name: String?) = app.store.update { s ->
        if (s.serverUrl == url) s.copy(serverName = name)
        else s.copy(serverUrl = url, serverName = name, accessToken = null, refreshToken = null, sessionId = null, profilId = null, libraryId = null)
    }

    fun go(step: Step) = _state.update { it.copy(step = step, error = null) }

    fun back() {
        when (val s = _state.value.step) {
            is Step.TwoFactor -> go(Step.Login(s.url, null))
            is Step.Login -> go(Step.Pair(s.url, s.name))
            // Session ouverte mais aucun profil choisi : on la ferme, pas de jetons laissés derrière
            is Step.Profiles -> changeServer()
            else -> go(Step.Pair(app.store.current.serverUrl, app.store.current.serverName))
        }
    }

    /** Choisir un serveur : on vérifie qu'il répond, puis on demande le code d'appairage. */
    fun connect(raw: String) = run {
        val (url, info) = app.client.probe(raw)
        if (!info.installed) error(text(R.string.connect_err_not_installed))
        useServer(url, info.name)
        go(Step.Pair(url, info.name))
    }

    /** [url] : le serveur affiché (trouvé sur le réseau, pas encore enregistré au premier lancement). */
    fun login(url: String?, login: String, password: String) = run {
        if (url != null) {
            val (normalized, info) = app.client.probe(url)
            useServer(normalized, info.name)
        }
        val data = app.client.api.login(LoginRequest(login.trim(), password)).unwrap()
        handle(data)
    }

    fun verify(challenge: String, code: String) = run {
        handle(app.client.api.verifyTwoFactor(TwoFactorRequest(challenge, code.trim())).unwrap())
    }

    /** Code saisi, ou QR code : `rustmusic://pair?url=…&id=…&code=…`. */
    fun pair(url: String?, code: String) = run {
        val server = url ?: app.store.current.serverUrl ?: error(text(R.string.connect_err_choose_server))
        val (normalized, info) = app.client.probe(server)
        useServer(normalized, info.name)
        handle(app.client.api.claimPairing(PairingClaimRequest(code.trim())).unwrap())
    }

    /**
     * Le mode démo : le serveur intégré à l'app ([DemoServer]) répond à la place d'un vrai
     * serveur, avec une session factice. On en sort par « Se déconnecter », comme d'un serveur.
     */
    fun startDemo() = run {
        useServer(DemoServer.URL, text(R.string.demo_server_name))
        handle(LoginData(session = AppSession(sessionId = "demo", accessToken = "demo", refreshToken = "demo")))
    }

    private suspend fun handle(data: LoginData) {
        if (data.twoFactor && data.challenge != null) {
            go(Step.TwoFactor(app.store.current.serverUrl ?: "", data.challenge))
            return
        }
        val session = data.session ?: error(text(R.string.connect_err_no_session))
        app.repository.clearCaches()
        // Les jetons servent à lire le compte ; s'il ne répond pas, on les retire aussitôt :
        // pas de session à moitié ouverte (jetons sans profil) laissée derrière une erreur
        app.store.update {
            it.copy(accessToken = session.accessToken, refreshToken = session.refreshToken, sessionId = session.sessionId, profilId = null, libraryId = null)
        }
        catching { pickProfiles() }.onFailure { e ->
            app.store.signOut()
            // Fermer aussi la session côté serveur, au mieux
            app.scope.launch { catching { app.client.api.logout(RefreshRequest(session.refreshToken)) } }
            throw e
        }
    }

    private fun loadProfiles() = run { pickProfiles() }

    private suspend fun pickProfiles() {
        val me = app.repository.me()
        when {
            me.profils.isEmpty() -> error(text(R.string.connect_err_no_profile))
            me.profils.size == 1 -> choose(me.profils.first())
            else -> go(Step.Profiles(me.profils))
        }
    }

    /** Depuis le choix du profil : oublier la session et revenir au choix du serveur. */
    fun changeServer() {
        val refresh = app.store.current.refreshToken
        viewModelScope.launch {
            app.store.signOut()
            go(Step.Pair(null, null))
            // Fermer aussi la session côté serveur, au mieux
            if (refresh != null) app.scope.launch { catching { app.client.api.logout(RefreshRequest(refresh)) } }
        }
    }

    fun choose(profil: Profil) {
        viewModelScope.launch {
            app.repository.clearCaches()
            app.store.update { it.copy(profilId = profil.id, libraryId = null) }
        }
    }
}
