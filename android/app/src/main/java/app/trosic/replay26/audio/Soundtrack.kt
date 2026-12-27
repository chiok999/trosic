package app.trosic.replay26.audio

import app.trosic.replay26.ReplayCues
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

/**
 * The film's original backing beat, on the same timeline as the pictures: scene changes get a
 * whoosh, reveals get an impact and counters get ticks.
 */
internal object Soundtrack {
    private const val RATE = 44100
    private const val LENGTH = 72.0
    private val BEAT = BeatGrid.BEAT_SECONDS
    private val OFFSET = BeatGrid.OFFSET_SECONDS

    private fun samples(seconds: Double, fn: (Double) -> Double) =
        DoubleArray((seconds * RATE).toInt()) { fn(it.toDouble() / RATE) }

    private fun DoubleArray.add(at: Double, sound: DoubleArray, gain: Double) {
        val i = maxOf(0, (at * RATE).toInt())
        for (k in 0 until minOf(sound.size, size - i)) this[i + k] += sound[k] * gain
    }

    private fun kick() = samples(.35) { sin(2 * PI * (48 * it + 90 * (1 - exp(-it * 30)) / 30)) * exp(-it * 11) }

    private fun noise(rng: Random, seconds: Double, decay: Double): DoubleArray {
        var previous = 0.0
        return samples(seconds) {
            val n = rng.nextGaussian()
            val high = n - previous
            previous = n
            high * exp(-it * decay)
        }
    }

    private fun tone(freq: Double, seconds: Double, decay: Double, attack: Double = .005) = samples(seconds) {
        (sin(2 * PI * freq * it) + .3 * sin(4 * PI * freq * it) + .12 * sin(6 * PI * freq * it)) *
            minOf(1.0, it / attack) * exp(-it * decay)
    }

    private fun whoosh(rng: Random, seconds: Double = .55): DoubleArray {
        val n = DoubleArray((seconds * RATE).toInt()) { rng.nextGaussian() }
        return DoubleArray(n.size) { i ->
            var sum = 0.0
            for (k in -6..5) if (i + k in n.indices) sum += n[i + k]
            sum / 12 * sin(PI * i / (n.size - 1)).pow(3)
        }
    }

    private fun build(): DoubleArray {
        val rng = Random(26)
        val mix = DoubleArray((LENGTH * RATE).toInt())
        fun hz(m: Int) = 440 * 2.0.pow((m - 69) / 12.0)
        val chords = arrayOf(intArrayOf(57, 60, 64), intArrayOf(53, 57, 60), intArrayOf(48, 55, 64), intArrayOf(55, 59, 62))
        val bar = BEAT * 4
        var k = 0
        var t = OFFSET
        while (t < LENGTH) {
            val chord = chords[((t - OFFSET) / bar).toInt() % 4]
            val quiet = t >= 41.75 && t < 44.0   // hold back before the #1 song
            if (!quiet && t >= 1.0) {
                mix.add(t, kick(), .75)
                mix.add(t + BEAT / 2, noise(rng, .08, 60.0), .10)
                mix.add(t + BEAT / 2, tone(hz(chord[0] - 12), .26, 9.0), .20)
                if (k % 2 == 1) mix.add(t, noise(rng, .2, 24.0), .16)
            }
            intArrayOf(chord[0], chord[2], chord[1], chord[2]).forEachIndexed { step, note ->
                mix.add(t + step * BEAT / 4, tone(hz(note + 12), .3, 12.0), if (quiet) .07 else .045)
            }
            if (k % 4 == 0) for (note in chord) mix.add(t, tone(hz(note), bar, .7, .25), .045)
            t += BEAT
            k++
        }
        for (cut in doubleArrayOf(6.0, 12.35, 18.8, 25.75, 31.95, 41.75, 48.65, 53.75, 60.25, 64.0)) {
            mix.add(cut - .3, whoosh(rng), .5)
        }
        for (hit in doubleArrayOf(.05, 14.3, 23.55, 38.0, ReplayCues.SONG_REVEAL, 65.0)) {
            mix.add(hit, kick(), .9)
            mix.add(hit, noise(rng, 1.3, 3.2), .14)
        }
        for (end in doubleArrayOf(38.0, 44.0)) {
            val riser = noise(rng, 1.6, 0.0)
            for (i in riser.indices) riser[i] *= (i.toDouble() / riser.size).pow(3)
            mix.add(end - 1.6, riser, .16)
        }
        for ((start, duration) in listOf(8.3 to 1.7, 16.2 to 1.0, 60.45 to .95, 61.25 to .95, 62.05 to .95, 64.83 to 1.2)) {
            var x = 0.0
            while (x < duration) {
                mix.add(start + x, tone(1900.0, .03, 120.0), .05)
                x += .07
            }
        }
        for (i in mix.indices) mix[i] = tanh(mix[i] * 1.1)
        val fade = (.6 * RATE).toInt()
        for (i in 0 until fade) mix[mix.size - fade + i] *= 1 - i.toDouble() / (fade - 1)
        var peak = 1e-6
        for (s in mix) peak = maxOf(peak, abs(s))
        for (i in mix.indices) mix[i] *= .89 / peak
        return mix
    }

    /** Synthesises the beat once and caches it as a mono 16-bit WAV. */
    fun file(cacheDir: File): File {
        val target = File(cacheDir, "replay26/soundtrack-v2.wav")
        if (target.exists()) return target
        target.parentFile?.mkdirs()
        val mix = build()
        val data = ByteBuffer.allocate(44 + mix.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + mix.size * 2).put("WAVEfmt ".toByteArray())
        data.putInt(16).putShort(1).putShort(1).putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16)
        data.put("data".toByteArray()).putInt(mix.size * 2)
        for (s in mix) data.putShort((s * 32767).toInt().toShort())
        val partial = File(target.path + ".tmp")
        partial.writeBytes(data.array())
        partial.renameTo(target)
        return target
    }
}
