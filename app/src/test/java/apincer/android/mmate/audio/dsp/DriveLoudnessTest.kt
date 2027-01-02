package apincer.android.mmate.audio.dsp

import apincer.android.mmate.audio.headphones.HeadphoneDsp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin

class DriveLoudnessTest {
    private val correction = CarDspSettings(listOf(PeqBand(PeqBand.Type.PEAK, 1_000.0, 4.0, 1.0)))
    private val speaker = HeadphoneDsp.Selection(handlesRoute = false, settings = null, speakerEligible = true)

    @After
    fun restore() {
        CarDsp.target = null
    }

    /** Feeds a steady [kmh] once a second from [startSecond] for [seconds]; returns every step seen. */
    private fun DriveCurve.drive(kmh: Double, startSecond: Int, seconds: Int): List<Int> =
        (startSecond until startSecond + seconds).map { onSpeed(kmh / 3.6, it * 1_000L) }

    @Test
    fun cityTrafficBelowThirtyNeverLifts() {
        val curve = DriveCurve()
        val steps = curve.drive(25.0, 0, 120)
        assertTrue(steps.all { it == 0 })
    }

    @Test
    fun motorwaySpeedClimbsOneStepAtATimeToTheTop() {
        val curve = DriveCurve()
        val steps = curve.drive(120.0, 0, 60)
        assertEquals(DriveLoudness.MAX_STEP, steps.last())
        assertTrue("one step per move", steps.zipWithNext().all { (a, b) -> b - a in 0..1 })
        val firstMove = steps.indexOf(1)
        val secondMove = steps.indexOf(2)
        assertTrue("held between moves", secondMove - firstMove >= DriveCurve.HOLD_MILLIS / 1_000)
    }

    @Test
    fun slowingJustBelowAStepKeepsIt() {
        val curve = DriveCurve()
        curve.drive(60.0, 0, 60)
        assertEquals(2, curve.step)
        // 55 km/h reaches step 2; it is left only below 47
        assertEquals(2, curve.drive(50.0, 60, 60).last())
        assertEquals(1, curve.drive(45.0, 120, 60).last())
    }

    @Test
    fun stopAndGoAroundTheFirstStepDoesNotPump() {
        val curve = DriveCurve()
        // Crawling: 38 km/h and 20 km/h in turn, 2 s each, for 2 minutes
        val steps = (0 until 30).flatMap { lap ->
            curve.drive(38.0, lap * 4, 2) + curve.drive(20.0, lap * 4 + 2, 2)
        }
        val moves = steps.zipWithNext().count { (a, b) -> a != b }
        assertTrue("moved $moves times in 2 minutes", moves <= 1)
    }

    @Test
    fun aTunnelRestartsTheAverageAtTheNextFix() {
        val curve = DriveCurve()
        curve.drive(100.0, 0, 30)
        curve.onSpeed(20 / 3.6, 60_000)
        assertEquals(20.0, curve.smoothedKmh, 0.01)
    }

    @Test
    fun theSameTargetAndStepGiveTheSameSettings() {
        CarDsp.target = correction
        val first = CarDsp.effectiveTarget(speaker, 2)
        assertSame("a new object each block would restart the crossfade", first, CarDsp.effectiveTarget(speaker, 2))
        assertNotSame(first, CarDsp.effectiveTarget(speaker, 3))
        assertEquals(3.0, CarDsp.effectiveTarget(speaker, 3)!!.driveLiftDb, 0.0)
    }

    @Test
    fun stepZeroIsTheCorrectionItself() {
        CarDsp.target = correction
        assertSame(correction, CarDsp.effectiveTarget(speaker, 0))
    }

    @Test
    fun driveNeverReachesHeadphonesOrUsb() {
        CarDsp.target = correction
        val headphones = HeadphoneDsp.Selection(handlesRoute = true, settings = null)
        assertNull(CarDsp.effectiveTarget(headphones, 4))
        assertNull(CarDsp.effectiveTarget(HeadphoneDsp.Selection(false, null, speakerEligible = false), 4))
    }

    @Test
    fun driveStillAppliesOnBoundOrCalibratedCarRoute() {
        val carRoute = HeadphoneDsp.Selection(
            handlesRoute = true,
            settings = correction,
            speakerEligible = true,
            driveEligible = true
        )
        assertEquals(3.0, CarDsp.effectiveTarget(carRoute, 3)!!.driveLiftDb, 0.0)
        val disabledBinding = HeadphoneDsp.Selection(
            handlesRoute = true,
            settings = null,
            speakerEligible = true,
            driveEligible = true
        )
        assertEquals(2.0, CarDsp.effectiveTarget(disabledBinding, 2)!!.driveBassDb, 0.0)
    }

    @Test
    fun driveWorksWithoutACarCorrection() {
        CarDsp.target = null
        assertEquals(2.0, CarDsp.effectiveTarget(speaker, 2)!!.driveBassDb, 0.0)
    }

    @Test
    fun liftAndBassAreNotCancelledByTheAutomaticPreamp() {
        val plain = DspChain.of(correction, RATE, 1)
        val driven = DspChain.of(correction.driven(4), RATE, 1)
        assertEquals("the preamp still answers for the correction only", plain.preampDb, driven.preampDb, 1e-9)
        assertEquals(4.0, gainDb(driven, 1_000.0) - gainDb(plain, 1_000.0), 0.2)
        assertEquals(8.0, gainDb(driven, 30.0) - gainDb(plain, 30.0), 0.5)
    }

    private fun gainDb(chain: DspChain, hz: Double): Double {
        val amplitude = 0.01
        var peak = 0.0
        val frame = DoubleArray(1)
        for (n in 0 until RATE * 2) {
            frame[0] = amplitude * sin(2 * PI * hz * n / RATE)
            chain.process(frame)
            if (n > RATE) peak = maxOf(peak, abs(frame[0]))
        }
        return 20 * log10(peak / amplitude)
    }

    private companion object {
        const val RATE = 48_000
    }
}
