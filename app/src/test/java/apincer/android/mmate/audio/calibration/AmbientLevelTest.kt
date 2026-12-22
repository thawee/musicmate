package apincer.android.mmate.audio.calibration

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.pow

class AmbientLevelTest {
    private fun window(dbfs: Int): FloatArray {
        val amplitude = 10.0.pow(dbfs / 20.0).toFloat()
        return FloatArray(SweepRecorder.RATE / 2) { if (it % 2 == 0) amplitude else -amplitude }
    }

    @Test fun noiseClearsOnlyAfterTheInputSettles() {
        val level = AmbientLevel()
        assertEquals(MicReadiness.READY, level.classify(window(-60)))
        assertEquals(MicReadiness.NOISY, level.classify(window(-38)))
        assertEquals(MicReadiness.NOISY, level.classify(window(-46)))
        assertEquals(MicReadiness.READY, level.classify(window(-49)))
        assertEquals(MicReadiness.READY, level.classify(window(-46)))
        assertEquals(MicReadiness.NOISY, level.classify(window(-44)))
    }

    @Test fun mutedStuckAndInvalidInputsAreNeverQuietReadings() {
        val level = AmbientLevel()
        assertEquals(MicReadiness.UNAVAILABLE, level.classify(FloatArray(24_000)))
        assertEquals(MicReadiness.UNAVAILABLE, level.classify(FloatArray(24_000) { 0.01f }))
        assertEquals(MicReadiness.UNAVAILABLE, level.classify(window(-60).also { it[0] = Float.NaN }))
    }
}
