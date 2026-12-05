package dev.rustmusic.android.playback

import dev.rustmusic.android.R
import dev.rustmusic.android.data.ApiClient
import dev.rustmusic.android.data.Envelope
import dev.rustmusic.android.data.NetworkDevice
import dev.rustmusic.android.data.NetworkDeviceRequest
import dev.rustmusic.android.data.NetworkEnqueueRequest
import dev.rustmusic.android.data.NetworkPlayRequest
import dev.rustmusic.android.data.NetworkPlayerStatus
import dev.rustmusic.android.data.NetworkSeekRequest
import dev.rustmusic.android.data.NetworkSettings
import dev.rustmusic.android.data.NetworkStatus
import dev.rustmusic.android.data.NetworkVolumeRequest
import dev.rustmusic.android.data.Repository
import dev.rustmusic.android.data.RustMusicApi
import dev.rustmusic.android.data.Track
import dev.rustmusic.android.data.catching
import dev.rustmusic.android.data.readable
import dev.rustmusic.android.data.unwrap
import dev.rustmusic.android.text
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Ce qui suit le morceau [index] de [queue] et ce qui le précède, dans l'ordre de la file (200 au plus de chaque côté). */
internal class Around(val queue: List<Track>, val index: Int) {
    val upNext = (index + 1 until minOf(queue.size, index + 201)).map { IndexedValue(it, queue[it]) }
    val played = (maxOf(0, index - 200) until index).map { IndexedValue(it, queue[it]) }
}

/** Où en était l'appareil du réseau quand l'écoute revient sur le téléphone. */
internal class RemotePoint(val tracks: List<Track>, val index: Int, val positionMs: Long, val playing: Boolean)

/**
 * Écouter sur un appareil du réseau (AirPlay, UPnP/DLNA, Sonos). Le serveur joue la file sur
 * l'appareil ; l'application n'est plus qu'une télécommande. Son état (sondé chaque seconde) est
 * publié dans [feed] comme celui du lecteur du téléphone. [onLeft] : quelqu'un d'autre a repris la
 * main, l'écoute revient au téléphone.
 */
internal class RemoteOutput(
    private val client: ApiClient,
    private val repository: Repository,
    private val scope: CoroutineScope,
    private val feed: PlayerFeed,
    private val onLeft: () -> Unit,
) : PlaybackOutput {

    private val api get() = client.api

    private val _device = MutableStateFlow<NetworkDevice?>(null)
    /** L'appareil du réseau qui joue, ou `null` : ce téléphone. */
    val device: StateFlow<NetworkDevice?> = _device.asStateFlow()

    private val _volume = MutableStateFlow<Int?>(null)
    /** Volume de l'appareil du réseau (0 à 100), s'il le donne. */
    val volume: StateFlow<Int?> = _volume.asStateFlow()

    /** Un appareil du réseau joue. */
    val active get() = _device.value != null

    /** La file envoyée à l'appareil, dans l'ordre du serveur. */
    private var tracks: List<Track> = emptyList()
    private var queuePaths: List<String> = emptyList()
    /** La file de l'appareil qu'on est en train de retrouver (changée ailleurs). */
    private var refetching: List<String>? = null
    private var poll: Job? = null
    private var volumeJob: Job? = null
    private var lastAround: Around? = null

    // ─── Réglages et appareils ───

    /** Les familles d'appareils activées sur le serveur (erreur 403 : pas administrateur). */
    suspend fun settings(): NetworkSettings = api.networkSettings().unwrap()

    /** Active AirPlay et UPnP sur le serveur, sans toucher à la télécommande de l'ampli. */
    suspend fun enablePlayers(current: NetworkSettings): NetworkSettings =
        api.saveNetworkSettings(current.copy(upnp = true, airplay = true)).unwrap()

    /** Cherche les appareils (environ 3 s). */
    suspend fun discover(): List<NetworkDevice> = api.networkDevices().unwrap()

    // ─── Prendre et rendre la main ───

    /** Le serveur joue désormais sur [device] (lève l'erreur du serveur s'il refuse). */
    suspend fun select(device: NetworkDevice) {
        api.selectNetworkDevice(NetworkDeviceRequest(device.id)).unwrap()
    }

    /** Le serveur ne garde pas d'appareil choisi. */
    suspend fun deselect() {
        catching { api.selectNetworkDevice(NetworkDeviceRequest(null)) }
    }

    /** L'écoute passe sur [device] : la file du téléphone y part, à sa position. */
    suspend fun takeOver(device: NetworkDevice, queue: List<Track>, index: Int, positionMs: Long, play: Boolean) {
        _device.value = device
        tracks = queue
        if (queue.isNotEmpty()) {
            start(queue, index, positionMs, play)
        } else {
            apply(api.networkStatus().unwrap().player)
        }
        startPoll()
    }

    /**
     * Au lancement : un appareil du réseau joue déjà (depuis un autre appareil, ou avant) ? Il
     * reprend la main ; [pausePhone] arrête le téléphone juste avant.
     */
    suspend fun attach(pausePhone: () -> Unit) {
        val st = catching { api.networkStatus().unwrap().player }.getOrNull() ?: return
        val device = st.device ?: return
        if (!st.playing || st.queue.isEmpty() || st.radio != null) return
        val found = catching { repository.tracksInOrder(st.queue, bySuffix = true) }.getOrDefault(emptyList())
        if (found.size != st.queue.size) return
        tracks = found
        queuePaths = st.queue
        pausePhone()
        _device.value = device
        apply(st)
        startPoll()
    }

    /** Oublie l'appareil : l'interface revient au téléphone (l'appareil, lui, n'est pas arrêté). */
    fun leave() {
        poll?.cancel()
        poll = null
        _device.value = null
        _volume.value = null
        queuePaths = emptyList()
        refetching = null
        lastAround = null
    }

    /** Oublie l'appareil, l'arrête, et le serveur ne le garde pas. */
    suspend fun disconnect() {
        leave()
        catching { api.networkStop(); api.selectNetworkDevice(NetworkDeviceRequest(null)) }
    }

    /** Rend la main au téléphone : où en était l'appareil, qui s'arrête. */
    suspend fun handBack(): RemotePoint {
        val st = catching { api.networkStatus().unwrap().player }.getOrNull()
        val state = feed.state.value
        val point = RemotePoint(
            tracks = tracks,
            index = st?.index ?: state.index,
            positionMs = ((st?.position ?: (feed.position.value / 1000.0)) * 1000).toLong(),
            playing = st?.let { it.playing && !it.paused } ?: state.isPlaying,
        )
        disconnect()
        return point
    }

    // ─── Commandes ───

    override suspend fun play(tracks: List<Track>, startIndex: Int, shuffle: Boolean, startPositionMs: Long) {
        if (tracks.isEmpty()) return
        val order = if (shuffle) tracks.shuffled() else tracks
        catching { start(order, if (shuffle) 0 else startIndex.coerceIn(tracks.indices), if (shuffle) 0 else startPositionMs, play = true) }
            .onFailure { feed.errors.tryEmit(it.readable()) }
    }

    /**
     * « Lire ensuite » sur l'appareil du réseau. Le serveur ajoute toujours en fin de file : on lui
     * renvoie la file entière, les titres juste après le morceau en cours, qui reprend à sa position.
     * Après le dernier morceau, un simple ajout suffit (et ne coupe rien).
     */
    override suspend fun playNext(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val st = feed.state.value
        val at = (st.index + 1).coerceIn(0, this.tracks.size)
        if (at >= this.tracks.size) return addToQueue(tracks)
        val order = this.tracks.take(at) + tracks + this.tracks.drop(at)
        catching { start(order, at - 1, feed.position.value, play = st.isPlaying) }
            .onFailure { feed.errors.tryEmit(it.readable()) }
    }

    override suspend fun playNow(track: Track) {
        // Le serveur ajoute toujours en fin de file : on la renvoie entière, le titre juste après le morceau en cours
        val at = (feed.state.value.index + 1).coerceIn(0, tracks.size)
        val order = tracks.take(at) + track + tracks.drop(at)
        catching { start(order, at, 0, play = true) }.onFailure { feed.errors.tryEmit(it.readable()) }
    }

    /** Ajoute en fin de file de l'appareil (le serveur n'ajoute jamais ailleurs). */
    override suspend fun addToQueue(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        catching { api.networkEnqueue(NetworkEnqueueRequest(tracks.map { it.id }, false)).unwrap().player }
            .onSuccess { st ->
                this.tracks = this.tracks + tracks
                apply(st)
            }
            .onFailure { feed.errors.tryEmit(it.readable()) }
    }

    override suspend fun togglePlay() = command { networkToggle() }

    override suspend fun next() {
        // Après le dernier, le serveur arrêterait sa file sans arrêter l'appareil : rien à faire
        if (feed.state.value.index >= tracks.size - 1) return
        command { networkNext() }
    }

    override suspend fun previous() {
        // Comme sur le téléphone ; avant le premier, le serveur arrêterait sa file sans arrêter l'appareil
        val back = feed.state.value.index <= 0 || feed.position.value > 3000
        if (back) {
            feed.position.value = 0
            command { networkSeek(NetworkSeekRequest(0.0)) }
        } else {
            command { networkPrevious() }
        }
    }

    override suspend fun seekTo(ms: Long) = command { networkSeek(NetworkSeekRequest(ms / 1000.0)) }

    override suspend fun skipTo(index: Int) = command { networkJump(index) }

    override suspend fun remove(index: Int) = unavailable()

    override suspend fun move(from: Int, to: Int) = unavailable()

    override suspend fun toggleShuffle() = unavailable()

    override suspend fun cycleRepeat() = unavailable()

    /** « Lecture » veut dire lire : si l'appareil joue déjà, rien à faire (basculer le mettrait en pause). */
    suspend fun playIfPaused() {
        if (!feed.state.value.isPlaying) command { networkToggle() }
    }

    suspend fun pauseIfPlaying() {
        if (feed.state.value.isPlaying) command { networkToggle() }
    }

    /** Le volume de l'appareil du réseau ; envoyé après un court instant (glisser le curseur). */
    fun setVolume(volume: Int) {
        val v = volume.coerceIn(0, 100)
        _volume.value = v
        volumeJob?.cancel()
        volumeJob = scope.launch {
            delay(120)
            command { networkVolume(NetworkVolumeRequest(v)) }
        }
    }

    /** Une commande pour l'appareil du réseau ; l'état renvoyé met l'interface à jour. */
    private suspend fun command(call: suspend RustMusicApi.() -> Envelope<NetworkStatus>) {
        // `catching` : une commande annulée (curseur du volume qui bouge encore) n'est pas une erreur
        catching { api.call().unwrap().player }
            .onSuccess(::apply)
            .onFailure { feed.errors.tryEmit(it.readable()) }
    }

    private fun unavailable() {
        feed.errors.tryEmit(text(R.string.playback_remote_unavailable, _device.value?.name ?: text(R.string.playback_remote_device_fallback)))
    }

    /** Lance [tracks] sur l'appareil à partir de [start] ; lève l'erreur du serveur s'il refuse. */
    private suspend fun start(tracks: List<Track>, start: Int, positionMs: Long, play: Boolean) {
        var st = api.networkPlay(NetworkPlayRequest(tracks.map { it.id }, start)).unwrap().player
        // La file locale ne change qu'une fois acceptée : elle reste celle du serveur
        this.tracks = tracks
        queuePaths = st.queue
        // Reprendre à la seconde près ; l'appareil vient de démarrer, il peut refuser un instant
        if (positionMs > 3_000) catching { st = api.networkSeek(NetworkSeekRequest(positionMs / 1000.0)).unwrap().player }
        if (!play) catching { st = api.networkToggle().unwrap().player }
        apply(st)
    }

    // ─── État ───

    /** L'état de l'appareil, vu par l'interface (comme celui du lecteur du téléphone). */
    private fun apply(st: NetworkPlayerStatus) {
        if (st.device == null) {
            // Quelqu'un d'autre a repris la main : retour au téléphone, en pause
            leave()
            onLeft()
            return
        }
        if (st.queue != queuePaths) {
            val same = st.queue.size == tracks.size && st.queue.zip(tracks).all { (p, t) -> p == t.path || p.endsWith(t.path) }
            if (same) {
                queuePaths = st.queue
            } else if (refetching != st.queue) {
                // La file a changé ailleurs (bureau, autre appareil) : retrouver ses morceaux. Les
                // chemins ne sont notés qu'une fois les morceaux trouvés : un échec se retente au
                // prochain état reçu.
                val paths = st.queue
                refetching = paths
                scope.launch {
                    val found = catching { repository.tracksInOrder(paths, bySuffix = true) }.getOrNull()
                    if (refetching == paths) refetching = null
                    // L'écoute a pu revenir sur le téléphone entre-temps : ne rien écraser
                    if (found == null || !active) return@launch
                    // Un morceau sorti de la bibliothèque manque : on garde ce qu'on a, sans redemander sans fin
                    tracks = found
                    queuePaths = paths
                    apply(st)
                }
            }
        }
        val queue = tracks
        val index = st.index.coerceIn(0, (queue.size - 1).coerceAtLeast(0))
        val current = queue.getOrNull(index)
        val durationSec = st.duration.takeIf { it > 0 } ?: current?.duration ?: 0.0
        // Sondé chaque seconde : la suite et le passé ne se recalculent que si la file ou le morceau changent
        val around = lastAround?.takeIf { it.queue === queue && it.index == index } ?: Around(queue, index).also { lastAround = it }
        feed.state.value = PlayerState(
            current = current,
            isPlaying = st.playing && !st.paused,
            isBuffering = false,
            durationMs = (durationSec * 1000).toLong(),
            queue = queue,
            index = index,
            hasNext = index < queue.size - 1,
            upNext = around.upNext,
            played = around.played,
        )
        feed.position.value = (st.position * 1000).toLong()
        st.volume?.let { if (volumeJob?.isActive != true) _volume.value = it }
    }

    /** Une fois par seconde, l'état de l'appareil ; entre deux, la position avance d'elle-même. */
    private fun startPoll() {
        poll?.cancel()
        poll = scope.launch {
            var tick = 0
            while (isActive && active) {
                if (tick % 4 == 0) {
                    catching { api.networkStatus().unwrap().player }.onSuccess { if (active) apply(it) }
                } else if (feed.state.value.isPlaying) {
                    val state = feed.state.value
                    feed.position.value = (feed.position.value + 250).coerceAtMost(state.durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE)
                }
                tick++
                delay(250)
            }
        }
    }
}
