package dev.rustmusic.android.data

import dev.rustmusic.android.playback.gainTagsOnly
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

/** Le morceau en cours d'une file gardée, son index dans cette file et sa position. */
@Serializable
data class PlaybackPoint(val path: String, val index: Int, val positionMs: Long)

class LocalResume(val tracks: List<Track>, val index: Int, val positionMs: Long)

/**
 * Où reprendre dans la file gardée : à l'index noté s'il désigne toujours le même morceau, sinon
 * au premier morceau du même chemin ; rien si le morceau n'est plus dans la file.
 */
internal fun resumeFrom(queue: List<Track>, point: PlaybackPoint): LocalResume? {
    val index = point.index.takeIf { queue.getOrNull(it)?.path == point.path }
        ?: queue.indexOfFirst { it.path == point.path }.takeIf { it >= 0 }
        ?: return null
    val window = queueWindow(queue.size, index)
    return LocalResume(queue.subList(window.first, window.last + 1), index - window.first, point.positionMs)
}

/** Ce qu'on garde au plus d'une file de lecture. */
internal const val MAX_SAVED_QUEUE = 500

/**
 * La part d'une file de [size] titres à garder : [MAX_SAVED_QUEUE] titres autour de [index], un
 * peu de ce qui est passé et surtout la suite, pour que le morceau en cours y soit toujours.
 */
internal fun queueWindow(size: Int, index: Int, max: Int = MAX_SAVED_QUEUE): IntRange {
    if (size <= max) return 0 until size
    val from = (index - max / 5).coerceIn(0, size - max)
    return from until from + max
}

/**
 * Copies locales pour le hors ligne. Ce que le cache HTTP ne peut pas garder (requêtes POST,
 * adresse effacée à chaque envoi de position) : les derniers « écoutés récemment » et la file de
 * lecture, par profil.
 */
internal class OfflineSnapshots(private val dir: File, private val store: SessionStore) {

    private fun file(name: String) = dir.resolve("${store.current.profilId ?: 0}-$name.json")

    private fun <T> save(name: String, serializer: KSerializer<T>, value: T) {
        catching { dir.mkdirs(); file(name).writeText(AppJson.encodeToString(serializer, value)) }
    }

    private fun <T> load(name: String, serializer: KSerializer<T>): T? =
        catching { AppJson.decodeFromString(serializer, file(name).readText()) }.getOrNull()

    /** La file de lecture, gardée à chaque changement pour la reprendre sans réseau. */
    fun saveQueue(tracks: List<Track>) =
        save(QUEUE, TRACKS, tracks.take(MAX_SAVED_QUEUE).map { it.copy(tags = it.gainTagsOnly()) })

    fun queue(): List<Track> = load(QUEUE, TRACKS).orEmpty()

    /** Le morceau en cours de cette file et sa position. */
    fun savePlaybackPoint(point: PlaybackPoint) = save(POINT, PlaybackPoint.serializer(), point)

    /** La dernière écoute gardée, ou null (rien de gardé, ou morceau sorti de la file). */
    fun localResume(): LocalResume? {
        val point = load(POINT, PlaybackPoint.serializer()) ?: return null
        return resumeFrom(queue(), point)
    }

    fun saveRecent(recent: List<RecentFile>) = save(RECENT, RECENT_FILES, recent)

    fun recent(): List<RecentFile> = load(RECENT, RECENT_FILES).orEmpty()

    private companion object {
        const val QUEUE = "queue"
        const val POINT = "point"
        const val RECENT = "recent"
        val TRACKS = ListSerializer(Track.serializer())
        val RECENT_FILES = ListSerializer(RecentFile.serializer())
    }
}
