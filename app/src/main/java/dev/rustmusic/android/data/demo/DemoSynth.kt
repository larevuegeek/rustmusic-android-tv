package dev.rustmusic.android.data.demo

import okio.Buffer
import okio.Source
import okio.Timeout
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * La musique du mode démo, composée par l'app : aucun fichier, aucun droit d'auteur. Chaque
 * morceau naît d'une graine (accords, tempo, mélodie) et d'un style, et se calcule à la demande,
 * échantillon par échantillon : tout instant se recalcule sans le reste (avance, retour, reprise).
 * Le rendu sort en WAV (PCM 16 ou 24 bits, stéréo), que Media3 lit tel quel.
 */
internal enum class DemoStyle {
    AMBIENT, LOFI, SYNTHWAVE, PIANO;

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: AMBIENT
    }
}

private enum class Inst(val release: Double) {
    PAD(1.8), KEYS(0.35), PIANO(0.3), PLUCK(0.06), LEAD(0.18), BASS(0.08), KICK(0.0), SNARE(0.0), HAT(0.0)
}

/** Une note : [start] et [length] en trames, [end] avec l'extinction. */
private class Note(val start: Long, val length: Long, val end: Long, val freq: Double, val vel: Double, val inst: Inst, pan: Double) {
    val left = cos((pan + 1) * PI / 4)
    val right = sin((pan + 1) * PI / 4)
}

internal class DemoSong(seed: Long, private val style: DemoStyle, durationSec: Double, val sampleRate: Int, val bits: Int) {

    val frames: Long = (durationSec * sampleRate).toLong()
    private val notes: Array<Note>
    private val maxSpan: Long

    init {
        notes = compose(Random(seed), durationSec).sortedBy { it.start }.toTypedArray()
        maxSpan = notes.maxOfOrNull { it.end - it.start } ?: 0L
    }

    // ─── Composition ───

    private fun compose(rnd: Random, duration: Double): List<Note> {
        val out = ArrayList<Note>(2048)
        val tempo = when (style) {
            DemoStyle.AMBIENT -> rnd.nextInt(58, 70)
            DemoStyle.LOFI -> rnd.nextInt(72, 88)
            DemoStyle.SYNTHWAVE -> rnd.nextInt(98, 118)
            DemoStyle.PIANO -> rnd.nextInt(66, 92)
        }
        val beat = 60.0 / tempo
        val bar = beat * 4
        val minor = if (style == DemoStyle.SYNTHWAVE) rnd.nextFloat() < 0.8f else rnd.nextBoolean()
        val scale = when {
            !minor -> MAJOR
            style == DemoStyle.LOFI && rnd.nextBoolean() -> DORIAN
            else -> MINOR
        }
        val root = when (style) {
            DemoStyle.AMBIENT -> rnd.nextInt(48, 56)
            DemoStyle.LOFI -> rnd.nextInt(50, 57)
            DemoStyle.SYNTHWAVE -> rnd.nextInt(45, 52)
            DemoStyle.PIANO -> rnd.nextInt(53, 60)
        }
        val prog = (if (minor) MINOR_PROGS else MAJOR_PROGS).let { it[rnd.nextInt(it.size)] }
        val chordBars = if (style == DemoStyle.AMBIENT) 2 else 1
        val totalBars = floor((duration - 3.0) / bar).toInt().coerceAtLeast(4)
        val intro = if (style == DemoStyle.AMBIENT) 2 else 2
        val outroFrom = totalBars - 2
        val motifA = motif(rnd)
        val motifB = motif(rnd)
        val offset = 0.15

        fun midi(degree: Int, octave: Int): Double {
            val o = Math.floorDiv(degree, 7)
            val semis = scale[Math.floorMod(degree, 7)] + 12 * (o + octave)
            return 440.0 * 2.0.pow((root + semis - 69) / 12.0)
        }
        fun chordOf(barIndex: Int) = prog[(barIndex / chordBars) % prog.size]
        fun add(atSec: Double, lenSec: Double, freq: Double, vel: Double, inst: Inst, pan: Double = 0.0) {
            val start = ((offset + atSec) * sampleRate).toLong()
            if (start >= frames) return
            val len = (lenSec * sampleRate).toLong().coerceAtLeast(1)
            val tail = when (inst) {
                Inst.KICK -> 0.5; Inst.SNARE -> 0.3; Inst.HAT -> 0.12
                else -> inst.release
            }
            out += Note(start, len, start + len + (tail * sampleRate).toLong(), freq, vel, inst, pan)
        }
        fun section(i: Int) = when {
            i < intro -> 'I'
            i >= outroFrom -> 'O'
            ((i - intro) / 8) % 2 == 0 -> 'A'
            else -> 'B'
        }
        /** La mélodie : le motif (2 mesures) posé sur l'accord de chaque mesure. */
        fun melody(i: Int, inst: Inst, octave: Int, vel: Double, echo: Boolean) {
            val m = if (section(i) == 'B') motifB else motifA
            val half = (i - intro) % 2
            for ((pos, len, step) in m) {
                if ((pos / 4).toInt() != half) continue
                val t = i * bar + (pos % 4) * beat
                val f = midi(chordOf(i) + step, octave)
                val v = vel * (0.85 + rnd.nextDouble() * 0.2)
                add(t, len * beat, f, v, inst, rnd.nextDouble(-0.2, 0.2))
                if (echo) {
                    add(t + beat * 0.75, len * beat, f, v * 0.35, inst, -0.6)
                    add(t + beat * 1.5, len * beat, f, v * 0.15, inst, 0.6)
                }
            }
        }

        for (i in 0 until totalBars) {
            val t0 = i * bar
            val deg = chordOf(i)
            val sec = section(i)
            when (style) {
                DemoStyle.AMBIENT -> {
                    if (i % chordBars == 0) {
                        val len = bar * chordBars
                        listOf(deg to -0.4, deg + 2 to 0.3, deg + 4 to -0.1, deg + 7 to 0.45).forEach { (d, pan) ->
                            add(t0, len, midi(d, 0), 0.8, Inst.PAD, pan)
                        }
                        if (sec != 'I') add(t0, len, midi(deg, -1), 0.45, Inst.BASS)
                    }
                    if (sec == 'A' || sec == 'O') {
                        repeat(rnd.nextInt(1, 4)) {
                            val pos = rnd.nextInt(0, 8) * 0.5
                            val f = midi(deg + listOf(0, 2, 4, 7).random(rnd), 1)
                            add(t0 + pos * beat, beat, f, 0.35, Inst.PIANO, rnd.nextDouble(-0.5, 0.5))
                            add(t0 + pos * beat + beat * 0.75, beat, f, 0.13, Inst.PIANO, -0.7)
                        }
                    }
                    if (sec == 'B') melody(i, Inst.PIANO, 1, 0.42, echo = true)
                }
                DemoStyle.LOFI -> {
                    val chord = listOf(deg, deg + 2, deg + 4, deg + 6)
                    for ((pos, len) in listOf(0.0 to 1.6, 2.6 to 1.3)) {
                        val v = 0.5 + rnd.nextDouble() * 0.15
                        chord.forEachIndexed { k, d -> add(t0 + (pos + k * 0.02) * beat, len * beat, midi(d, 0), v, Inst.KEYS, -0.3 + k * 0.2) }
                    }
                    if (sec != 'I') {
                        add(t0, 1.5 * beat, midi(deg, -1), 0.75, Inst.BASS)
                        add(t0 + 2.6 * beat, 1.0 * beat, midi(deg + if (rnd.nextBoolean()) 4 else 0, -1), 0.6, Inst.BASS)
                    }
                    if (sec == 'A' || sec == 'B') {
                        listOf(0.0, 1.75, 2.5).forEach { add(t0 + it * beat, 0.4, 0.0, 0.9, Inst.KICK) }
                        listOf(1.0, 3.0).forEach { add(t0 + it * beat, 0.3, 0.0, 0.8, Inst.SNARE, 0.05) }
                        for (k in 0 until 8) {
                            val swing = if (k % 2 == 1) 0.16 else 0.0
                            add(t0 + (k * 0.5 + swing) * beat, 0.1, 0.0, if (k % 2 == 0) 0.7 else 0.45, Inst.HAT, 0.3)
                        }
                    }
                    if (sec == 'B') melody(i, Inst.KEYS, 1, 0.55, echo = false)
                }
                DemoStyle.SYNTHWAVE -> {
                    listOf(deg to -0.3, deg + 2 to 0.3, deg + 4 to 0.0).forEach { (d, pan) ->
                        add(t0, bar, midi(d, 0), if (sec == 'I') 0.8 else 0.55, Inst.PAD, pan)
                    }
                    val arp = listOf(deg, deg + 2, deg + 4, deg + 7, deg + 4, deg + 2, deg + 7, deg + 9)
                    for (k in 0 until 16) {
                        val v = (if (sec == 'I' || sec == 'O') 0.25 else 0.42) * (if (k % 4 == 0) 1.1 else 0.9)
                        add(t0 + k * 0.25 * beat, 0.22 * beat, midi(arp[k % arp.size], 1), v, Inst.PLUCK, if (k % 2 == 0) -0.35 else 0.35)
                    }
                    if (sec == 'A' || sec == 'B') {
                        for (k in 0 until 8) add(t0 + k * 0.5 * beat, 0.45 * beat, midi(deg, -1), if (k % 2 == 0) 0.75 else 0.6, Inst.BASS)
                        for (k in 0 until 4) add(t0 + k * beat, 0.4, 0.0, 0.95, Inst.KICK)
                        listOf(1.0, 3.0).forEach { add(t0 + it * beat, 0.3, 0.0, 0.85, Inst.SNARE) }
                        for (k in 0 until 4) add(t0 + (k + 0.5) * beat, 0.1, 0.0, 0.6, Inst.HAT, 0.25)
                    }
                    if (sec == 'B') melody(i, Inst.LEAD, 1, 0.5, echo = true)
                }
                DemoStyle.PIANO -> {
                    val left = listOf(0, 4, 7, 9, 11, 9, 7, 4)
                    left.forEachIndexed { k, d ->
                        val oct = if (d >= 7) 0 else -1
                        add(t0 + k * 0.5 * beat, 1.5 * beat, midi(deg + d - (if (d >= 7) 7 else 0), oct), 0.38 + (if (k % 4 == 0) 0.08 else 0.0), Inst.PIANO, -0.25)
                    }
                    if (sec == 'A' || sec == 'B') melody(i, Inst.PIANO, 1, 0.55, echo = false)
                }
            }
        }
        return out
    }

    /** Un motif de deux mesures : (position en temps, durée en temps, degré par rapport à l'accord). */
    private fun motif(rnd: Random): List<Triple<Double, Double, Int>> {
        val positions = (0 until 16).map { it * 0.5 }.filter { p ->
            val strong = p % 1.0 == 0.0
            rnd.nextDouble() < if (p % 2.0 == 0.0) 0.85 else if (strong) 0.55 else 0.3
        }.ifEmpty { listOf(0.0, 2.0, 4.0, 6.0) }
        var step = listOf(0, 2, 4).random(rnd)
        return positions.mapIndexed { k, p ->
            val next = positions.getOrElse(k + 1) { 8.0 }
            if (k > 0) {
                step += listOf(-2, -1, -1, 1, 1, 2).random(rnd)
                if (p % 1.0 == 0.0) step = listOf(0, 2, 4, 7).minBy { abs(it - step) }
                step = step.coerceIn(-2, 9)
            }
            Triple(p, (next - p).coerceIn(0.5, 2.0), step)
        }
    }

    // ─── Rendu ───

    /** Calcule [count] trames stéréo à partir de [first] dans [out] (gauche, droite, alternés). */
    fun render(first: Long, count: Int, out: DoubleArray) {
        java.util.Arrays.fill(out, 0, count * 2, 0.0)
        val last = first + count
        // Première note qui peut encore sonner : début ≥ first - maxSpan
        var lo = 0
        var hi = notes.size
        val from = first - maxSpan
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (notes[mid].start < from) lo = mid + 1 else hi = mid
        }
        val rate = sampleRate.toDouble()
        for (idx in lo until notes.size) {
            val n = notes[idx]
            if (n.start >= last) break
            if (n.end <= first) continue
            val a = maxOf(first, n.start)
            val b = min(last, n.end)
            val len = n.length / rate
            for (f in a until b) {
                val t = (f - n.start) / rate
                val v = voice(n, t, len, f) * n.vel
                val o = ((f - first) * 2).toInt()
                out[o] += v * n.left
                out[o + 1] += v * n.right
            }
        }
        val fadeIn = 0.08 * rate
        val fadeOut = 3.5 * rate
        for (k in 0 until count) {
            val f = first + k
            var g = MASTER[style.ordinal]
            if (f < fadeIn) g *= f / fadeIn
            val left = frames - f
            if (left < fadeOut) g *= (left / fadeOut).let { it * it }
            var l = out[k * 2]
            var r = out[k * 2 + 1]
            if (style == DemoStyle.LOFI) {
                // Le grain d'un vinyle : un souffle et quelques craquements
                val h = noise(f, 7)
                val crack = if (abs(h) > 0.9996) h * 0.6 else 0.0
                l += noise(f, 3) * 0.004 + crack
                r += noise(f, 5) * 0.004 + crack
            }
            out[k * 2] = soft(l * g)
            out[k * 2 + 1] = soft(r * g)
        }
    }

    private fun voice(n: Note, t: Double, len: Double, frame: Long): Double {
        val f = n.freq
        return when (n.inst) {
            Inst.PAD -> {
                val e = env(t, len, 1.2, n.inst.release)
                (s(f * t) + 0.45 * s(f * 1.0035 * t + 0.3) + 0.22 * s(2 * f * t) + 0.12 * s(3 * f * 0.998 * t)) *
                    0.2 * e * (0.88 + 0.12 * s(0.18 * t))
            }
            Inst.KEYS -> {
                val e = env(t, len, 0.004, n.inst.release)
                (s(f * t) + 0.45 * s(2 * f * t) * exp(-2.5 * t) + 0.18 * s(3 * f * t) * exp(-5 * t) + 0.2 * s(7 * f * t) * exp(-30 * t)) *
                    exp(-1.1 * t) * e * 0.34 * (1 + 0.08 * s(4.5 * t))
            }
            Inst.PIANO -> {
                val e = env(t, len, 0.002, n.inst.release)
                var v = 0.0
                for (k in 1..6) v += PIANO_AMP[k] * exp(-t * (0.5 + 0.55 * k)) * s(k * f * (1 + 0.0003 * k * k) * t)
                v * 0.32 * e
            }
            Inst.PLUCK -> {
                val e = env(t, len, 0.003, n.inst.release)
                var v = 0.0
                for (k in 1..7) v += exp(-t * (5.0 + 4 * k)) / k * s(k * f * t)
                v * 0.3 * e
            }
            Inst.LEAD -> {
                val e = env(t, len, 0.02, n.inst.release)
                val vib = if (t > 0.25) 0.004 * f * (1 - cos(2 * PI * 5.5 * (t - 0.25))) / (2 * PI * 5.5) else 0.0
                val phase = f * t + vib
                (saw(phase) + 0.6 * saw(phase * 1.006)) * 0.1 * e
            }
            Inst.BASS -> {
                val e = env(t, len, 0.008, n.inst.release)
                val decay = if (style == DemoStyle.LOFI) exp(-0.9 * t) else 1.0
                (s(f * t) + 0.35 * s(2 * f * t) + 0.12 * s(3 * f * t)) * e * 0.42 * decay
            }
            Inst.KICK -> s(48 * t + (110.0 / 28) * (1 - exp(-28 * t))) * exp(-7 * t) * 0.85 + noise(frame, 11) * exp(-200 * t) * 0.15
            Inst.SNARE -> noise(frame, 13) * exp(-16 * t) * 0.3 + s(185 * t) * exp(-22 * t) * 0.28
            Inst.HAT -> (noise(frame, 17) - noise(frame - 1, 17)) * 0.14 * exp(-50 * t)
        }
    }

    // ─── Fichier WAV ───

    val blockAlign: Int get() = 2 * bits / 8
    val dataBytes: Long get() = frames * blockAlign
    val totalBytes: Long get() = HEADER + dataBytes

    fun header(): ByteArray {
        val b = java.nio.ByteBuffer.allocate(HEADER).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt((36 + dataBytes).toInt()).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(2).putInt(sampleRate)
            .putInt(sampleRate * blockAlign).putShort(blockAlign.toShort()).putShort(bits.toShort())
        b.put("data".toByteArray()).putInt(dataBytes.toInt())
        return b.array()
    }

    /** Le fichier à partir de l'octet [from], jusqu'à [until] exclu. */
    fun source(from: Long, until: Long = totalBytes): Source = WavSource(this, from, until)

    companion object {
        const val HEADER = 44
        private val MAJOR = intArrayOf(0, 2, 4, 5, 7, 9, 11)
        private val MINOR = intArrayOf(0, 2, 3, 5, 7, 8, 10)
        private val DORIAN = intArrayOf(0, 2, 3, 5, 7, 9, 10)
        private val MAJOR_PROGS = listOf(intArrayOf(0, 4, 5, 3), intArrayOf(0, 5, 3, 4), intArrayOf(3, 4, 2, 5), intArrayOf(0, 3, 5, 4), intArrayOf(5, 3, 0, 4))
        private val MINOR_PROGS = listOf(intArrayOf(0, 5, 2, 6), intArrayOf(0, 3, 6, 2), intArrayOf(5, 6, 0, 0), intArrayOf(0, 6, 5, 6), intArrayOf(0, 3, 4, 0))
        private val MASTER = doubleArrayOf(0.75, 0.7, 0.55, 1.35)
        private val PIANO_AMP = DoubleArray(7) { if (it == 0) 0.0 else 1.0 / it.toDouble().pow(1.4) }

        private const val TABLE = 4096
        private val SIN = DoubleArray(TABLE + 1) { sin(2 * PI * it / TABLE) }

        /** Sinus d'une phase exprimée en tours. */
        private fun s(turns: Double): Double {
            val x = (turns - floor(turns)) * TABLE
            val i = x.toInt()
            val frac = x - i
            return SIN[i] + (SIN[i + 1] - SIN[i]) * frac
        }

        private fun saw(turns: Double): Double {
            var v = 0.0
            for (k in 1..6) v += s(k * turns) / k
            return v
        }

        private fun env(t: Double, len: Double, attack: Double, release: Double): Double {
            val on = if (t < attack) t / attack else 1.0
            if (t <= len) return on
            val held = if (len < attack) len / attack else 1.0
            val k = 1.0 - (t - len) / release
            return if (k <= 0.0) 0.0 else held * k * k
        }

        /** Bruit blanc reproductible : la même trame donne toujours la même valeur. */
        private fun noise(frame: Long, salt: Long): Double {
            var z = frame * -0x61c8864680b583ebL + salt * 0x632be59bd9b4e019L
            z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
            z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
            z = z xor (z ushr 31)
            return (z ushr 11).toDouble() / (1L shl 53).toDouble() * 2 - 1
        }

        /** Saturation douce : jamais d'écrêtage franc. */
        private fun soft(x: Double): Double {
            val c = x.coerceIn(-3.0, 3.0)
            return c * (27 + c * c) / (27 + 9 * c * c)
        }
    }
}

/** Le WAV d'un [DemoSong], calculé au fil de la lecture. */
private class WavSource(private val song: DemoSong, private var pos: Long, private val until: Long) : Source {
    private val header = song.header()
    private val chunk = 2048
    private val samples = DoubleArray(chunk * 2)
    private var closed = false

    override fun read(sink: Buffer, byteCount: Long): Long {
        check(!closed) { "closed" }
        if (pos >= until) return -1
        val want = min(byteCount, until - pos)
        if (pos < DemoSong.HEADER) {
            val n = min(want, DemoSong.HEADER - pos).toInt()
            sink.write(header, pos.toInt(), n)
            pos += n
            return n.toLong()
        }
        val block = song.blockAlign
        val offset = pos - DemoSong.HEADER
        val frame = offset / block
        val skip = (offset % block).toInt()
        val frames = min(chunk.toLong(), min(song.frames - frame, (want + skip + block - 1) / block)).toInt()
        if (frames <= 0) return -1
        song.render(frame, frames, samples)
        val bytes = ByteArray(frames * block)
        var o = 0
        val scale = if (song.bits == 24) 8388607.0 else 32767.0
        for (k in 0 until frames * 2) {
            val v = (samples[k].coerceIn(-1.0, 1.0) * scale).toInt()
            bytes[o++] = v.toByte()
            bytes[o++] = (v shr 8).toByte()
            if (song.bits == 24) bytes[o++] = (v shr 16).toByte()
        }
        val n = min(want, (bytes.size - skip).toLong()).toInt()
        sink.write(bytes, skip, n)
        pos += n
        return n.toLong()
    }

    override fun timeout(): Timeout = Timeout.NONE
    override fun close() { closed = true }
}
