package dev.rustmusic.android.playback

import androidx.media3.common.C
import androidx.media3.exoplayer.source.ShuffleOrder
import java.util.Random

/**
 * L'ordre aléatoire du lecteur. Celui de Media3 (`DefaultShuffleOrder`) ignore le morceau de
 * départ : il tombe n'importe où dans l'ordre tiré, et sans répétition seuls ceux qui le suivent
 * jouent. Ici :
 * - une nouvelle file commence par le morceau choisi, le reste est tiré au hasard ;
 * - des titres insérés au milieu de la file (« lire ensuite ») passent juste après celui qui les
 *   précède dans la file, dans l'ordre : après le morceau en cours ;
 * - des titres ajoutés en fin de file passent en fin d'ordre, tirés entre eux.
 */
internal class StartFirstShuffleOrder private constructor(
    private val shuffled: IntArray,
    private val random: Random,
) : ShuffleOrder {

    private val positionOf = IntArray(shuffled.size).also { pos -> shuffled.forEachIndexed { p, i -> pos[i] = p } }

    /** [length] titres tirés au hasard, [start] en premier (s'il est dans la file). */
    constructor(length: Int, start: Int = C.INDEX_UNSET, random: Random = Random()) :
        this(draw(length, start, random), random)

    override fun getLength() = shuffled.size

    override fun getNextIndex(index: Int): Int =
        positionOf[index].let { if (it + 1 < shuffled.size) shuffled[it + 1] else C.INDEX_UNSET }

    override fun getPreviousIndex(index: Int): Int =
        positionOf[index].let { if (it - 1 >= 0) shuffled[it - 1] else C.INDEX_UNSET }

    override fun getLastIndex() = if (shuffled.isEmpty()) C.INDEX_UNSET else shuffled.last()

    override fun getFirstIndex() = if (shuffled.isEmpty()) C.INDEX_UNSET else shuffled[0]

    override fun cloneAndSet(insertionCount: Int, startIndex: Int): ShuffleOrder =
        StartFirstShuffleOrder(insertionCount, startIndex, Random(random.nextLong()))

    override fun cloneAndInsert(insertionIndex: Int, insertionCount: Int): ShuffleOrder {
        if (shuffled.isEmpty()) return StartFirstShuffleOrder(insertionCount, C.INDEX_UNSET, Random(random.nextLong()))
        val inserted = (insertionIndex until insertionIndex + insertionCount).toMutableList()
        // Les index de la file à partir du point d'insertion se décalent
        val order = shuffled.map { if (it >= insertionIndex) it + insertionCount else it }.toMutableList()
        val at = when {
            insertionIndex >= shuffled.size -> { inserted.shuffle(random); order.size }
            insertionIndex == 0 -> 0
            else -> positionOf[insertionIndex - 1] + 1
        }
        order.addAll(at, inserted)
        return StartFirstShuffleOrder(order.toIntArray(), Random(random.nextLong()))
    }

    override fun cloneAndRemove(indexFrom: Int, indexToExclusive: Int): ShuffleOrder {
        val count = indexToExclusive - indexFrom
        val order = shuffled
            .filter { it < indexFrom || it >= indexToExclusive }
            .map { if (it >= indexToExclusive) it - count else it }
        return StartFirstShuffleOrder(order.toIntArray(), Random(random.nextLong()))
    }

    override fun cloneAndClear(): ShuffleOrder = StartFirstShuffleOrder(IntArray(0), Random(random.nextLong()))

    private companion object {
        fun draw(length: Int, start: Int, random: Random): IntArray {
            val order = (0 until length).toMutableList()
            order.shuffle(random)
            if (start in 0 until length) {
                order.remove(start)
                order.add(0, start)
            }
            return order.toIntArray()
        }
    }
}
