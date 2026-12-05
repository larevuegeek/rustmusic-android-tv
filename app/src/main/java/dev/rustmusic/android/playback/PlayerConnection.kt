package dev.rustmusic.android.playback

import android.content.Context
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import dev.rustmusic.android.R
import dev.rustmusic.android.data.ApiClient
import dev.rustmusic.android.data.NetworkDevice
import dev.rustmusic.android.data.NetworkSettings
import dev.rustmusic.android.data.Repository
import dev.rustmusic.android.data.Track
import dev.rustmusic.android.data.catching
import dev.rustmusic.android.data.readable
import dev.rustmusic.android.text
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class RepeatMode { OFF, ALL, ONE }

/** Au-delà, une suite d'erreurs de lecture arrête la lecture au lieu de passer au morceau suivant. */
private const val MAX_CONSECUTIVE_ERRORS = 5

data class PlayerState(
    val current: Track? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val durationMs: Long = 0,
    val queue: List<Track> = emptyList(),
    val index: Int = 0,
    val shuffle: Boolean = false,
    val repeat: RepeatMode = RepeatMode.OFF,
    val hasNext: Boolean = false,
    /** La suite, dans l'ordre réel de lecture (aléatoire compris), avec l'index de chaque élément. */
    val upNext: List<IndexedValue<Track>> = emptyList(),
    /** Ce qui est déjà passé dans cette file, du plus ancien au plus récent, avec l'index de chaque élément. */
    val played: List<IndexedValue<Track>> = emptyList(),
)

/** Ce que voit l'interface (état, position, erreurs), publié par la sortie qui joue. */
internal class PlayerFeed {
    val state = MutableStateFlow(PlayerState())
    val position = MutableStateFlow(0L)
    val errors = MutableSharedFlow<String>(extraBufferCapacity = 4)
}

/**
 * Le pont entre l'interface et la lecture : l'état du lecteur exposé en flux pour Compose, et les
 * commandes, envoyées à la sortie qui joue ([LocalOutput] : ce téléphone, via un MediaController ;
 * [RemoteOutput] : un appareil du réseau).
 */
class PlayerConnection(
    context: Context,
    repository: Repository,
    client: ApiClient,
    private val items: MediaItemFactory,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val feed = PlayerFeed()

    val state: StateFlow<PlayerState> = feed.state.asStateFlow()
    val position: StateFlow<Long> = feed.position.asStateFlow()

    // Des vues étroites de l'état : un écran qui n'a besoin que d'une valeur n'est recomposé que
    // quand elle change (pas à chaque événement du lecteur, ni à chaque tic de la position).

    /** Le morceau en cours. */
    val current: StateFlow<Track?> = derive { it.current }
    /** Le chemin du morceau en cours : de quoi surligner sa ligne dans une liste. */
    val currentPath: StateFlow<String?> = derive { it.current?.path }
    /** La lecture avance. */
    val isPlaying: StateFlow<Boolean> = derive { it.isPlaying }
    /** La position en secondes entières, pour les textes (« 1:23 ») : une mise à jour par seconde. */
    val seconds: StateFlow<Long> = feed.position.map { it / 1000 }.stateIn(scope, SharingStarted.Eagerly, feed.position.value / 1000)
    val errors: SharedFlow<String> = feed.errors

    private val listens = ListenReporter(scope, repository)
    private var ticker: Job? = null
    /** Erreurs de lecture d'affilée, pour ne pas sauter de morceau en morceau sans fin. */
    private var consecutiveErrors = 0
    /** Le dernier état publié depuis le lecteur du téléphone : ses listes resservent tant que la file ne change pas. */
    private var published: PlayerState? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = sync(player, events)

        // « Fin du morceau » : le service a mis en pause au bout du morceau, la minuterie est finie
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM && timer.isEndOfTrack) {
                timer.cancel()
            }
        }

        override fun onPlayerError(error: PlaybackException) = onError(error)
    }

    private val phone: LocalOutput = LocalOutput(context, items, listener, ::sync)
    private val remote: RemoteOutput = RemoteOutput(client, repository, scope, feed) { phone.current?.let(::sync) }
    private val timer: SleepTimerController = SleepTimerController(scope, feed, phone, remote)

    /** La sortie qui reçoit les commandes : l'appareil du réseau s'il y en a un, sinon ce téléphone. */
    private val target: PlaybackOutput get() = if (remote.active) remote else phone

    /** Se reconnecter au service au lancement (lecture en cours, notification). */
    fun connect() {
        scope.launch { catching { phone.controller() } }
        scope.launch { remote.attach { phone.current?.takeIf { it.isPlaying }?.pause() } }
    }

    private fun <T> derive(select: (PlayerState) -> T): StateFlow<T> =
        feed.state.map(select).stateIn(scope, SharingStarted.Eagerly, select(feed.state.value))

    // ─── État du lecteur du téléphone ───

    /**
     * Publie l'état du lecteur du téléphone. La file (jusqu'à des milliers de morceaux) n'est relue
     * que quand [events] la changent, l'ordre autour du morceau en cours que quand il bouge ; sans
     * [events] (connexion, retour d'un appareil du réseau), tout est relu.
     */
    private fun sync(player: Player, events: Player.Events? = null) {
        // Un appareil du réseau joue : l'état vient de lui, le lecteur du téléphone reste en pause
        if (remote.active) { published = null; return }
        // Le dernier état publié par le téléphone, s'il est toujours celui affiché
        val before = published?.takeIf { it === feed.state.value }
        val rebuild = rebuildFor(before == null || events == null) { events?.contains(it) == true }
        val queue = if (before == null || rebuild == Rebuild.Queue) player.queueTracks().orSame(before?.queue) else before.queue
        val upNext = if (before == null || rebuild != Rebuild.None) around(player, queue, forward = true).orSame(before?.upNext) else before.upNext
        val played = if (before == null || rebuild != Rebuild.None) around(player, queue, forward = false).asReversed().orSame(before?.played) else before.played
        val current = player.currentMediaItem?.track()
        val state = PlayerState(
            current = current,
            isPlaying = player.isPlaying,
            isBuffering = player.playbackState == Player.STATE_BUFFERING,
            durationMs = player.duration.takeIf { it > 0 } ?: current?.duration?.let { (it * 1000).toLong() } ?: 0,
            queue = queue,
            index = player.currentMediaItemIndex,
            shuffle = player.shuffleModeEnabled,
            repeat = when (player.repeatMode) {
                Player.REPEAT_MODE_ALL -> RepeatMode.ALL
                Player.REPEAT_MODE_ONE -> RepeatMode.ONE
                else -> RepeatMode.OFF
            },
            hasNext = player.hasNextMediaItem(),
            upNext = upNext,
            played = played,
        )
        feed.state.value = state
        // Un état égal au précédent n'est pas remplacé : c'est celui-là qui reste affiché
        published = feed.state.value
        feed.position.value = player.currentPosition
        listens.onState(current, player.isPlaying)
        if (player.isPlaying) consecutiveErrors = 0
        if (player.isPlaying) startTicker() else ticker?.cancel()
    }

    /** Ce qui suit le morceau en cours ([forward]) ou le précède, du plus proche au plus loin (200 au plus). */
    private fun around(player: Player, queue: List<Track>, forward: Boolean): List<IndexedValue<Track>> {
        if (queue.size != player.currentTimeline.windowCount) return emptyList()
        return player.playOrder(forward).take(200).map { IndexedValue(it, queue[it]) }.toList()
    }

    private fun startTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (isActive) {
                val c = phone.current ?: break
                val pos = c.currentPosition
                feed.position.value = pos
                listens.onProgress(feed.state.value.current, pos, c.duration)
                delay(250)
            }
        }
    }

    private fun onError(error: PlaybackException) {
        val network = error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
        val c = phone.current ?: return
        // Toute la file échoue (répétition comprise) : s'arrêter là plutôt que boucler
        consecutiveErrors++
        if (consecutiveErrors >= c.mediaItemCount.coerceIn(1, MAX_CONSECUTIVE_ERRORS)) {
            consecutiveErrors = 0
            feed.errors.tryEmit(text(if (network) R.string.playback_offline_stopped else R.string.playback_failed_stopped))
            return
        }
        if (network) {
            // Sans serveur, seuls les morceaux gardés en entier dans le cache d'écoute se lisent :
            // aller au prochain, plutôt que d'enchaîner les erreurs sur toute la file
            val next = nextCached(c)
            if (next != null) {
                feed.errors.tryEmit(text(R.string.playback_offline_skip_cached))
                c.seekTo(next, 0); c.prepare(); c.play()
            } else {
                feed.errors.tryEmit(text(R.string.playback_offline_none_cached))
            }
            return
        }
        val message = when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> R.string.playback_err_server_refused
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED -> R.string.playback_err_format
            else -> R.string.playback_err_failed
        }
        feed.errors.tryEmit(text(message))
        // Passer au suivant plutôt que rester bloqué
        if (c.hasNextMediaItem()) { c.seekToNextMediaItem(); c.prepare(); c.play() }
    }

    /** Le prochain élément de la file (dans l'ordre de lecture) entièrement dans le cache d'écoute. */
    private fun nextCached(player: Player): Int? =
        player.playOrder(forward = true).take(player.mediaItemCount).firstOrNull { items.isCached(player.getMediaItemAt(it)) }

    // ─── Commandes ───

    /** Envoie une commande à la sortie qui joue. */
    private fun command(block: suspend (PlaybackOutput) -> Unit) = scope.launch { block(target) }

    fun play(tracks: List<Track>, startIndex: Int = 0, shuffle: Boolean = false, startPositionMs: Long = 0) {
        if (tracks.isEmpty()) return
        command { it.play(tracks, startIndex, shuffle, startPositionMs) }
    }

    /**
     * Remet la dernière écoute dans le lecteur, en pause, pour que le mini-lecteur la propose au
     * démarrage. Sans effet si quelque chose est déjà chargé (lecture en arrière-plan).
     */
    fun restore(tracks: List<Track>, startIndex: Int, startPositionMs: Long) {
        if (tracks.isEmpty() || remote.active) return
        scope.launch { phone.restore(tracks, startIndex, startPositionMs) }
    }

    fun playNext(track: Track) = playNext(listOf(track))

    /** Insère [tracks] juste après le morceau en cours (un album « lu ensuite »). */
    fun playNext(tracks: List<Track>) = command { it.playNext(tracks) }

    /** Lit [track] tout de suite en l'insérant juste après le morceau en cours : la file est gardée. */
    fun playNow(track: Track) = command { it.playNow(track) }

    fun addToQueue(tracks: List<Track>) = command { it.addToQueue(tracks) }

    fun togglePlay() = command { it.togglePlay() }

    fun next() = command { it.next() }

    /** Comme partout : au-delà de 3 s, revenir au début du morceau. */
    fun previous() = command { it.previous() }

    fun seekTo(ms: Long) = command {
        feed.position.value = ms
        it.seekTo(ms)
    }

    fun skipTo(index: Int) = command { it.skipTo(index) }

    fun remove(index: Int) = command { it.remove(index) }

    fun move(from: Int, to: Int) = command { it.move(from, to) }

    fun toggleShuffle() = command { it.toggleShuffle() }

    fun cycleRepeat() = command { it.cycleRepeat() }

    fun stop() = scope.launch {
        timer.cancel()
        // Déconnexion, changement de profil : l'appareil du réseau s'arrête aussi
        if (remote.active) remote.disconnect()
        phone.stop()
    }

    // ─── Écouter sur un appareil du réseau (AirPlay, UPnP/DLNA, Sonos) ───

    /** L'appareil du réseau qui joue, ou `null` : ce téléphone. */
    val output: StateFlow<NetworkDevice?> = remote.device

    /** Volume de l'appareil du réseau (0 à 100), s'il le donne. */
    val remoteVolume: StateFlow<Int?> = remote.volume

    /** Les familles d'appareils activées sur le serveur (erreur 403 : pas administrateur). */
    suspend fun networkSettings(): NetworkSettings = remote.settings()

    /** Active AirPlay et UPnP sur le serveur, sans toucher à la télécommande de l'ampli. */
    suspend fun enableNetworkPlayers(current: NetworkSettings): NetworkSettings = remote.enablePlayers(current)

    /** Cherche les appareils (environ 3 s). */
    suspend fun discoverDevices(): List<NetworkDevice> = remote.discover()

    /**
     * Change de sortie : [device], ou ce téléphone si null. Le changement se fait dans la portée du
     * lecteur : fermer le panneau en cours de route ne le coupe pas à mi-chemin. Renvoie l'erreur.
     */
    fun switchOutput(device: NetworkDevice?): Deferred<String?> = scope.async {
        if (device == null) { listenHere(); null } else listenOn(device)
    }

    /**
     * Passe l'écoute sur [device] : la file et la position du téléphone y partent, le téléphone
     * se met en pause. Renvoie un message d'erreur lisible, ou `null`.
     */
    private suspend fun listenOn(device: NetworkDevice): String? {
        val wasRemote = remote.active
        var wasPlaying = false
        return catching {
            remote.select(device)
            // Après les commandes déjà données au téléphone (une file en préparation) : c'est la
            // file qu'elles ont posée qui part, et rien ne relance le téléphone derrière
            val (local, position) = phone.inOrder {
                val c = phone.controller()
                val snapshot = feed.state.value to c.currentPosition
                wasPlaying = c.isPlaying
                c.pause()
                snapshot
            }
            val endOfTrack = timer.isEndOfTrack
            ticker?.cancel()
            remote.takeOver(device, local.queue, local.index, position, play = wasPlaying)
            // « Fin du morceau » suit l'écoute sur l'appareil
            if (endOfTrack) timer.atEndOfTrack()
            null
        }.getOrElse { e ->
            val switched = remote.device.value?.id == device.id
            if (switched) remote.leave()
            // Le téléphone n'a pas pu passer la main : il reprend là où il en était, et le serveur
            // ne garde pas l'appareil choisi (sauf s'il en pilotait déjà un, resté tel quel)
            if (switched || !wasRemote) {
                remote.deselect()
                phone.current?.let { c ->
                    if (wasPlaying) c.play()
                    sync(c)
                }
            }
            e.readable()
        }
    }

    /** Revient sur ce téléphone, là où en était l'appareil du réseau. */
    private suspend fun listenHere() {
        if (!remote.active) return
        val endOfTrack = timer.isEndOfTrack
        val point = remote.handBack()
        sync(phone.resume(point.tracks, point.index, point.positionMs, play = point.playing))
        // « Fin du morceau » suit l'écoute sur le téléphone
        if (endOfTrack) timer.atEndOfTrack()
    }

    /** Le volume de l'appareil du réseau ; envoyé après un court instant (glisser le curseur). */
    fun setRemoteVolume(volume: Int) = remote.setVolume(volume)

    /**
     * Lecture demandée par la session (notification, écran de verrouillage, casque, widget) pendant
     * l'écoute sur un appareil du réseau : c'est lui qui la reçoit (lecture/pause). Vrai si c'est le
     * cas ; le lecteur du téléphone, lui, reste en pause.
     */
    fun playOnRemote(): Boolean {
        if (!remote.active) return false
        scope.launch { remote.playIfPaused() }
        return true
    }

    // ─── Minuterie de sommeil ───

    val sleep: StateFlow<SleepTimer?> = timer.timer

    /** Arrêter dans [minutes] : le volume baisse doucement les 30 dernières secondes, puis pause. */
    fun sleepIn(minutes: Int) = timer.sleepIn(minutes)

    /** Repousser l'arrêt (ou le programmer dans [minutes] s'il n'y en a pas). */
    fun extendSleep(minutes: Int) = timer.extend(minutes)

    /** Mettre en pause à la fin du morceau en cours. */
    fun sleepAtEndOfTrack() = timer.atEndOfTrack()

    fun cancelSleep() = timer.cancel()
}
