package app.trosic.replay26.audio

/** Shared musical grid for visual pulses and the pre-rendered soundtrack asset. */
internal object BeatGrid {
    const val BEAT_SECONDS = 6.5 / 12.0
    const val OFFSET_SECONDS = 53.75 % BEAT_SECONDS

    fun phase(seconds: Double): Double = ((seconds - OFFSET_SECONDS) / BEAT_SECONDS).mod(1.0)
}
