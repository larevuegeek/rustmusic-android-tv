package dev.rustmusic.android.playback

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import dev.rustmusic.android.data.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Les commandes de lecture, telles que l'interface les donne : sur ce téléphone ([LocalOutput]) ou
 * sur un appareil du réseau ([RemoteOutput]).
 */
internal interface PlaybackOutput {
    suspend fun play(tracks: List<Track>, startIndex: Int = 0, shuffle: Boolean = false, startPositionMs: Long = 0)
    /** Insère [tracks] juste après le morceau en cours. */
    suspend fun playNext(tracks: List<Track>)
    /** Lit [track] tout de suite en l'insérant juste après le morceau en cours : la file est gardée. */
    suspend fun playNow(track: Track)
    suspend fun addToQueue(tracks: List<Track>)
    suspend fun togglePlay()
    suspend fun next()
    /** Comme partout : au-delà de 3 s, revenir au début du morceau. */
    suspend fun previous()
    suspend fun seekTo(ms: Long)
    suspend fun skipTo(index: Int)
    suspend fun remove(index: Int)
    suspend fun move(from: Int, to: Int)
    suspend fun toggleShuffle()
    suspend fun cycleRepeat()
}

/**
 * Le lecteur de ce téléphone, piloté par un MediaController relié au [PlaybackService].
 * [listener] suit le lecteur ; [onConnected] publie son état à chaque (re)connexion.
 *
 * Les éléments à lire se préparent hors du thread principal ; les commandes, elles, passent une à
 * une ([inOrder]) : une commande donnée pendant qu'une file se prépare s'applique après elle.
 */
internal class LocalOutput(
    private val context: Context,
    private val items: MediaItemFactory,
    private val listener: Player.Listener,
    private val onConnected: (Player) -> Unit,
) : PlaybackOutput {

    private val mutex = Mutex()
    /** Les commandes, dans l'ordre où elles sont données (le verrou sert les premiers arrivés). */
    private val order = Mutex()

    /** Le contrôleur déjà relié, s'il y en a un (sans se connecter). */
    var current: MediaController? = null
        private set

    suspend fun controller(): MediaController = mutex.withLock {
        current?.takeIf { it.isConnected }?.let { return it }
        // Déconnecté (service arrêté) : le libérer, avec son écouteur, avant d'en créer un autre
        current?.let { old -> old.removeListener(listener); old.release() }
        current = null
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val built = MediaController.Builder(context, token).buildAsync().await()
        built.addListener(listener)
        current = built
        onConnected(built)
        built
    }

    /** Une commande à la fois, dans l'ordre où elles arrivent (aussi pour passer la main à un appareil du réseau). */
    suspend fun <T> inOrder(block: suspend () -> T): T = order.withLock { block() }

    /** Les éléments de [tracks] (JSON, adresses, cache d'écoute), préparés hors du thread principal. */
    private suspend fun build(tracks: List<Track>): List<MediaItem> = withContext(Dispatchers.Default) { items.items(tracks) }

    override suspend fun play(tracks: List<Track>, startIndex: Int, shuffle: Boolean, startPositionMs: Long) = inOrder {
        start(tracks, startIndex, shuffle, startPositionMs)
    }

    private suspend fun start(tracks: List<Track>, startIndex: Int = 0, shuffle: Boolean = false, startPositionMs: Long = 0) {
        if (tracks.isEmpty()) return
        val built = build(tracks)
        val c = controller()
        val first = if (shuffle) tracks.indices.random() else startIndex.coerceIn(tracks.indices)
        c.shuffleModeEnabled = shuffle
        c.setMediaItems(built, first, if (shuffle) 0 else startPositionMs)
        c.prepare()
        c.play()
    }

    /**
     * Remet une file dans le lecteur, en pause, pour que le mini-lecteur la propose au démarrage.
     * Sans effet si quelque chose est déjà chargé (lecture en arrière-plan).
     */
    suspend fun restore(tracks: List<Track>, startIndex: Int, startPositionMs: Long) = inOrder {
        if (controller().mediaItemCount > 0) return@inOrder
        val built = build(tracks)
        // Le service a pu charger autre chose pendant la préparation (casque, voiture, widget)
        val c = controller()
        if (c.mediaItemCount > 0) return@inOrder
        c.setMediaItems(built, startIndex.coerceIn(tracks.indices), startPositionMs)
    }

    /** Reprend [tracks] à [index] et [positionMs] (l'écoute revient d'un appareil du réseau). */
    suspend fun resume(tracks: List<Track>, index: Int, positionMs: Long, play: Boolean): MediaController = inOrder {
        if (tracks.isNotEmpty()) {
            val built = build(tracks)
            val c = controller()
            c.setMediaItems(built, index.coerceIn(tracks.indices), positionMs)
            c.prepare()
            if (play) c.play()
        }
        controller()
    }

    /** Lecteur vide : [tracks] se lisent simplement ; sinon [block] les place dans la file en cours. */
    private suspend fun withQueue(tracks: List<Track>, block: (MediaController, List<MediaItem>) -> Unit) = inOrder {
        if (controller().mediaItemCount == 0) return@inOrder start(tracks)
        val built = build(tracks)
        val c = controller()
        // Vidé pendant la préparation : la file se lit simplement, comme avant
        if (c.mediaItemCount == 0) start(tracks) else block(c, built)
    }

    override suspend fun playNext(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        withQueue(tracks) { c, built -> c.addMediaItems(c.currentMediaItemIndex + 1, built) }
    }

    override suspend fun playNow(track: Track) = withQueue(listOf(track)) { c, built ->
        val at = c.currentMediaItemIndex + 1
        c.addMediaItem(at, built.single())
        c.seekTo(at, 0)
        c.play()
    }

    override suspend fun addToQueue(tracks: List<Track>) = withQueue(tracks) { c, built -> c.addMediaItems(built) }

    override suspend fun togglePlay() = inOrder {
        val c = controller()
        if (c.isPlaying) c.pause() else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            if (c.playbackState == Player.STATE_ENDED) c.seekTo(c.currentMediaItemIndex, 0)
            c.play()
        }
    }

    override suspend fun next() = inOrder { controller().seekToNext() }

    override suspend fun previous() = inOrder {
        val c = controller()
        if (c.currentPosition > 3000 || !c.hasPreviousMediaItem()) c.seekTo(0) else c.seekToPreviousMediaItem()
    }

    override suspend fun seekTo(ms: Long) = inOrder { controller().seekTo(ms) }

    override suspend fun skipTo(index: Int) = inOrder {
        val c = controller()
        c.seekTo(index, 0)
        c.play()
    }

    override suspend fun remove(index: Int) = inOrder { controller().removeMediaItem(index) }

    override suspend fun move(from: Int, to: Int) = inOrder { controller().moveMediaItem(from, to) }

    override suspend fun toggleShuffle() = inOrder {
        val c = controller()
        c.shuffleModeEnabled = !c.shuffleModeEnabled
    }

    override suspend fun cycleRepeat() = inOrder {
        val c = controller()
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    /** Arrête et vide le lecteur, sans s'y connecter s'il ne l'est pas (après les commandes déjà données). */
    suspend fun stop() = inOrder {
        current?.run { stop(); clearMediaItems() }
    }
}
