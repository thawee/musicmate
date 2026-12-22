package apincer.android.mmate.audio.calibration

import kotlin.math.log10

enum class MicReadiness(val listening: Boolean = false) {
    IDLE, LISTENING(true), READY(true), NOISY(true), UNAVAILABLE, DENIED
}

/** A rough digital input level, not an SPL or sweep SNR measurement. No audio is retained. */
internal class AmbientLevel {
    private var noisy = false

    /** One half-second window. A 3 dB gap keeps a steady fan near the threshold from flipping the label. */
    fun classify(samples: FloatArray): MicReadiness {
        var power = 0.0
        var varied = false
        for (sample in samples) {
            if (sample != samples[0]) varied = true
            power += sample.toDouble() * sample
        }
        if (!varied || !power.isFinite()) return MicReadiness.UNAVAILABLE
        val dbfs = 10 * log10(power / samples.size)
        noisy = dbfs >= if (noisy) -48.0 else -45.0
        return if (noisy) MicReadiness.NOISY else MicReadiness.READY
    }
}
