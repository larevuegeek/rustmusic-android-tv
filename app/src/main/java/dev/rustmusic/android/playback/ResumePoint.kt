package dev.rustmusic.android.playback

import androidx.media3.common.Player
import dev.rustmusic.android.data.PlaybackPoint
import dev.rustmusic.android.data.Repository
import dev.rustmusic.android.data.Track
import dev.rustmusic.android.data.queueWindow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Garde sur le téléphone la file en cours, le morceau joué et sa position, à chaque changement
 * de morceau et à chaque pause. La reprise app fermée (widget, casque, Bluetooth) repart
 * exactement de là, et la file sert aussi hors ligne.
 */
internal class ResumePoint(
    private val player: Player,
    private val repository: Repository,
    private val scope: CoroutineScope,
) : Player.Listener {

    private var savedQueue: List<String> = emptyList()
    /** La file du lecteur et ses identifiants, relues seulement quand elle change (pas à chaque pause). */
    private var cachedQueue: List<Track>? = null
    private var queueIds: List<String> = emptyList()
    /** La part de la file gardée sur le téléphone (les longues files sont coupées autour du morceau en cours). */
    private var savedWindow: IntRange = IntRange.EMPTY
    private var pendingQueue: List<Track>? = null
    private var job: Job? = null

    init {
        player.addListener(this)
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (events.contains(Player.EVENT_TIMELINE_CHANGED)) cachedQueue = null
        if (events.containsAny(
                Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION,
                Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_POSITION_DISCONTINUITY,
            )
        ) save()
    }

    /**
     * Le point de reprise, ou rien si la file est vide ou incomplète. La file est remise à garder
     * ([pendingQueue]) quand elle change, ou quand le morceau en cours sort de la part déjà gardée ;
     * l'index du point est celui de cette part.
     */
    private fun snapshot(): PlaybackPoint? {
        val queue = cachedQueue ?: player.queueTracks().also { cachedQueue = it; queueIds = it.map { t -> t.id }.orSame(savedQueue) }
        if (queue.isEmpty() || queue.size != player.mediaItemCount) return null
        val current = player.currentMediaItem?.track() ?: return null
        val index = player.currentMediaItemIndex
        // La même liste que la dernière fois : comparée par identité, sans parcours
        val ids = queueIds
        if (ids != savedQueue || index !in savedWindow) {
            savedQueue = ids
            savedWindow = queueWindow(queue.size, index)
            pendingQueue = queue.subList(savedWindow.first, savedWindow.last + 1)
        }
        return PlaybackPoint(current.path, index - savedWindow.first, player.currentPosition)
    }

    private fun save() {
        val point = snapshot() ?: return
        job?.cancel()
        job = scope.launch {
            delay(500)
            val toSave = pendingQueue
            pendingQueue = null
            withContext(Dispatchers.IO) {
                toSave?.let { repository.saveQueue(it) }
                repository.savePlaybackPoint(point)
            }
        }
    }

    /** Le service s'arrête : dernière position gardée tout de suite (petit fichier). */
    fun release() {
        player.removeListener(this)
        job?.cancel()
        val point = snapshot() ?: return
        pendingQueue?.let { repository.saveQueue(it) }
        repository.savePlaybackPoint(point)
    }
}
