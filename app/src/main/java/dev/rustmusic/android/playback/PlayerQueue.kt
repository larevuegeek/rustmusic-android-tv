package dev.rustmusic.android.playback

import androidx.media3.common.C
import androidx.media3.common.Player
import dev.rustmusic.android.data.Track

/** Les morceaux de la file du lecteur, dans son ordre (les éléments sans morceau sont sautés). */
internal fun Player.queueTracks(): List<Track> = (0 until mediaItemCount).mapNotNull { getMediaItemAt(it).track() }

/**
 * Les index de la file dans l'ordre réel de lecture (aléatoire compris), sans répétition : ceux
 * qui suivent le morceau en cours ([forward]), ou ceux qui le précèdent, du plus proche au plus loin.
 */
internal fun Player.playOrder(forward: Boolean): Sequence<Int> {
    val timeline = currentTimeline
    if (timeline.isEmpty) return emptySequence()
    val shuffle = shuffleModeEnabled
    fun step(i: Int) =
        if (forward) timeline.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, shuffle)
        else timeline.getPreviousWindowIndex(i, Player.REPEAT_MODE_OFF, shuffle)
    return generateSequence(step(currentMediaItemIndex)) { step(it) }.takeWhile { it != C.INDEX_UNSET }
}

/** Ce qu'un lot d'événements du lecteur oblige à recalculer : rien (lecture, pause, durée…), l'ordre autour du morceau en cours, ou toute la file. */
internal enum class Rebuild { None, Order, Queue }

/** Les événements qui déplacent le morceau en cours dans la file, ou changent l'ordre de lecture. */
private val ORDER_EVENTS = intArrayOf(
    Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
    Player.EVENT_REPEAT_MODE_CHANGED, Player.EVENT_POSITION_DISCONTINUITY,
)

/** [full] : premier état, ou état publié par quelqu'un d'autre entre-temps ; [has] dit si le lot contient un événement. */
internal fun rebuildFor(full: Boolean, has: (Int) -> Boolean): Rebuild = when {
    full || has(Player.EVENT_TIMELINE_CHANGED) -> Rebuild.Queue
    ORDER_EVENTS.any(has) -> Rebuild.Order
    else -> Rebuild.None
}

/** [old] s'il a le même contenu : l'état suivant garde la même liste, et sa comparaison s'arrête à l'identité. */
internal fun <T> List<T>.orSame(old: List<T>?): List<T> = if (old != null && old == this) old else this
