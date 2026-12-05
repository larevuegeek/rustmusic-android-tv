package dev.rustmusic.android.data

/** Une ligne de paroles synchronisées : son instant (ms depuis le début du morceau) et son texte. */
data class LyricLine(val timeMs: Long, val text: String)

private val TIME_TAG = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
private val WORD_TAG = Regex("""<\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?>""")

/**
 * Paroles LRC : `[mm:ss.xx]texte`, plusieurs horodatages possibles par ligne. Les balises de
 * mot (`<mm:ss.xx>`) sont retirées ; les lignes sans horodatage (`[ar:…]`, `[offset:…]`) ignorées.
 */
fun parseLrc(lrc: String): List<LyricLine> {
    val lines = mutableListOf<LyricLine>()
    lrc.lineSequence().forEach { raw ->
        val tags = TIME_TAG.findAll(raw).toList()
        if (tags.isEmpty()) return@forEach
        val text = raw.substring(tags.last().range.last + 1).replace(WORD_TAG, "").trim()
        tags.forEach { m ->
            val min = m.groupValues[1].toLong()
            val sec = m.groupValues[2].toLong()
            val frac = m.groupValues[3].let { if (it.isEmpty()) 0L else it.padEnd(3, '0').take(3).toLong() }
            lines += LyricLine(min * 60_000 + sec * 1000 + frac, text)
        }
    }
    return lines.sortedBy { it.timeMs }
}
