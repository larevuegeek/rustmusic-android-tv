package dev.rustmusic.android.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class Reach { Online, NoNetwork, ServerDown }

/**
 * Le téléphone a-t-il du réseau, et le serveur répond-il ? Les requêtes vers le serveur
 * signalent leurs réussites et leurs échecs ; tant que le serveur ne répond pas, on le sonde
 * (de plus en plus espacé, jusqu'à 30 s) et [reconnected] prévient quand il revient, pour que
 * les écrans en erreur se rechargent seuls.
 */
class Reachability(context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val cm = context.getSystemService(ConnectivityManager::class.java)

    private val _state = MutableStateFlow(Reach.Online)
    val state: StateFlow<Reach> = _state.asStateFlow()

    private val _reconnected = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val reconnected: SharedFlow<Unit> = _reconnected

    /** Sonde du serveur (posée par le client HTTP). */
    var ping: (suspend () -> Boolean)? = null

    @Volatile private var network = cm?.activeNetwork != null
    @Volatile private var serverDown = false
    private var probe: Job? = null

    init {
        update()
        cm?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(n: Network) {
                val wasOffline = !network
                network = true
                update()
                if (wasOffline || serverDown) startProbe(immediate = true)
            }

            override fun onLost(n: Network) {
                network = cm.activeNetwork != null
                update()
            }
        })
    }

    val isOffline: Boolean get() = !network

    /** Du réseau, mais le serveur ne répond plus (en attendant que la sonde le retrouve). */
    val isServerDown: Boolean get() = network && serverDown

    fun reportSuccess() {
        if (!serverDown) return
        serverDown = false
        update()
        _reconnected.tryEmit(Unit)
    }

    fun reportFailure() {
        if (!network || serverDown) return
        serverDown = true
        update()
        startProbe(immediate = false)
    }

    /** Vérifier tout de suite (bouton « Réessayer »). */
    fun retry() = startProbe(immediate = true)

    private fun update() {
        _state.value = when {
            !network -> Reach.NoNetwork
            serverDown -> Reach.ServerDown
            else -> Reach.Online
        }
    }

    @Synchronized
    private fun startProbe(immediate: Boolean) {
        if (probe?.isActive == true && !immediate) return
        probe?.cancel()
        probe = scope.launch {
            var wait = if (immediate) 0L else 3_000L
            while (network) {
                if (wait > 0) delay(wait)
                val ok = catching { ping?.invoke() == true }.getOrDefault(false)
                if (ok) {
                    val was = serverDown
                    serverDown = false
                    update()
                    if (was || immediate) _reconnected.tryEmit(Unit)
                    return@launch
                }
                serverDown = true
                update()
                wait = (wait.coerceAtLeast(1_500L) * 2).coerceAtMost(30_000L)
            }
        }
    }
}
