package dev.rustmusic.android.playback

import dev.rustmusic.android.data.Repository
import dev.rustmusic.android.data.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * L'historique et le suivi d'écoute (ListenBrainz, Last.fm) des morceaux joués sur ce téléphone :
 * le début d'une écoute (« en cours »), puis l'écoute comptée.
 */
internal class ListenReporter(private val scope: CoroutineScope, private val repository: Repository) {

    private var startedFor: String? = null
    private var reportedFor: String? = null
    /** Début de l'écoute en cours (secondes Unix), pour le suivi d'écoute. */
    private var startedAtSec: Long = System.currentTimeMillis() / 1000
    /** Morceau chargé mais pas encore joué (reprise en pause au lancement) : écoute pas encore signalée. */
    private var startPending = false

    /** L'état du lecteur a changé : un autre morceau, ou le début réel de son écoute. */
    fun onState(current: Track?, isPlaying: Boolean) {
        if (current != null && current.id != startedFor) {
            startedFor = current.id
            reportedFor = null
            // Historique et suivi d'écoute seulement quand le morceau joue vraiment (pas la reprise
            // en pause au lancement, qui compterait une écoute de plus)
            startPending = true
        }
        if (isPlaying && startPending && current != null) {
            startPending = false
            startedAtSec = System.currentTimeMillis() / 1000
            scope.launch { repository.reportStarted(current) }
            scope.launch { repository.scrobbleNowPlaying(current) }
        }
    }

    /** Une écoute compte à la moitié du morceau ou après 4 minutes (comme un scrobble). */
    fun onProgress(track: Track?, positionMs: Long, durationMs: Long) {
        if (track == null || reportedFor == track.id || durationMs <= 0) return
        if (positionMs >= durationMs / 2 || positionMs >= 240_000) {
            reportedFor = track.id
            val started = startedAtSec
            scope.launch { repository.reportPlayed(track) }
            scope.launch { repository.scrobbleListen(track, started) }
        }
    }
}
