package dev.rustmusic.android.playback

import android.os.Bundle
import androidx.media3.session.SessionCommand
import dev.rustmusic.android.data.catching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch

/** Minuterie de sommeil : une heure d'arrêt (avec fondu), ou la fin du morceau en cours. */
sealed interface SleepTimer {
    /** [totalMs] : durée choisie (ajouts compris), pour l'anneau du bouton. */
    data class At(val endsAtMs: Long, val totalMs: Long) : SleepTimer
    data object EndOfTrack : SleepTimer
}

/** Commande du service : mettre en pause à la fin du morceau en cours (ExoPlayer seul sait le faire net). */
internal object PauseAtEnd {
    const val ACTION = "dev.rustmusic.PAUSE_AT_END"
    const val ARG_ON = "on"
    val command = SessionCommand(ACTION, Bundle.EMPTY)
}

/**
 * La minuterie de sommeil, sur ce téléphone ([phone]) comme sur un appareil du réseau ([remote]).
 * La sortie se décide à l'échéance, pas au départ : l'écoute a pu changer d'appareil entre-temps.
 */
internal class SleepTimerController(
    private val scope: CoroutineScope,
    private val feed: PlayerFeed,
    private val phone: LocalOutput,
    private val remote: RemoteOutput,
) {
    private val _timer = MutableStateFlow<SleepTimer?>(null)
    val timer: StateFlow<SleepTimer?> = _timer.asStateFlow()

    /** « Fin du morceau » est programmée. */
    val isEndOfTrack get() = _timer.value == SleepTimer.EndOfTrack

    private var job: Job? = null

    /** Arrêter dans [minutes] : le volume baisse doucement les 30 dernières secondes, puis pause. */
    fun sleepIn(minutes: Int) = sleepUntil(System.currentTimeMillis() + minutes * 60_000L, minutes * 60_000L)

    /** Repousser l'arrêt (ou le programmer dans [minutes] s'il n'y en a pas). */
    fun extend(minutes: Int) {
        val current = _timer.value as? SleepTimer.At
        val add = minutes * 60_000L
        if (current == null) sleepIn(minutes)
        else sleepUntil(current.endsAtMs + add, (current.endsAtMs - System.currentTimeMillis() + add).coerceAtLeast(current.totalMs))
    }

    /** Le fondu ne vaut que pour le téléphone. */
    private fun sleepUntil(endsAt: Long, total: Long) {
        cancel()
        _timer.value = SleepTimer.At(endsAt, total)
        job = scope.launch {
            val fade = 30_000L
            delay((endsAt - fade - System.currentTimeMillis()).coerceAtLeast(0))
            if (!remote.active) {
                val c = phone.controller()
                val steps = 30
                val left = (endsAt - System.currentTimeMillis()).coerceAtLeast(0)
                for (i in 1..steps) {
                    // Passé sur un appareil du réseau pendant le fondu : le téléphone retrouve son volume
                    if (remote.active) { c.volume = 1f; break }
                    c.volume = 1f - i.toFloat() / steps
                    delay(left / steps)
                }
            }
            delay((endsAt - System.currentTimeMillis()).coerceAtLeast(0))
            if (remote.active) {
                remote.pauseIfPlaying()
            } else {
                val c = phone.controller()
                c.pause()
                c.volume = 1f
            }
            _timer.value = null
        }
    }

    /** Mettre en pause à la fin du morceau en cours. */
    fun atEndOfTrack() {
        cancel()
        _timer.value = SleepTimer.EndOfTrack
        if (!remote.active) {
            scope.launch { pauseAtEnd(true) }
            return
        }
        // Sur un appareil du réseau, le lecteur de ce téléphone est à l'arrêt : on surveille la
        // position et on met en pause juste avant la fin (ou dès que le morceau a changé)
        job = scope.launch {
            val index = feed.state.value.index
            while (remote.active && _timer.value == SleepTimer.EndOfTrack) {
                val st = feed.state.value
                val ending = st.durationMs > 0 && feed.position.value >= st.durationMs - 400
                if (st.index != index || ending) {
                    remote.pauseIfPlaying()
                    break
                }
                delay(250)
            }
            _timer.value = null
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        val was = _timer.value
        _timer.value = null
        scope.launch {
            phone.current?.let { c -> if (c.volume < 1f) c.volume = 1f }
            if (was == SleepTimer.EndOfTrack) pauseAtEnd(false)
        }
    }

    private suspend fun pauseAtEnd(on: Boolean) {
        catching { phone.controller().sendCustomCommand(PauseAtEnd.command, Bundle().apply { putBoolean(PauseAtEnd.ARG_ON, on) }).await() }
    }
}
