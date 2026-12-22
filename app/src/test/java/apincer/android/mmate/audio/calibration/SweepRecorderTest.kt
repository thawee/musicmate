package apincer.android.mmate.audio.calibration

import android.media.AudioTrack
import android.util.Log
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SweepRecorderTest {
    private val settle = SweepRecorder.RATE * SweepRecorder.SETTLE_SECONDS

    @After fun tearDown() = unmockkAll()

    @Test
    fun progressTracksCapturedSamplesThroughTheQuietTail() {
        val half = (SweepRecorder.RATE * SweepRecorder.TOTAL_SECONDS).toInt()
        val total = settle + 2 * half + 480
        fun at(read: Int) = SweepRecorder.Progress(read, total, stereo = true)
        assertEquals(SweepRecorder.Progress.Phase.PREPARE, at(settle - 1).phase)
        assertEquals(SweepRecorder.Progress.Phase.LEFT, at(settle).phase)
        assertEquals(SweepRecorder.Progress.Phase.LEFT, at(settle + half - 1).phase)
        assertEquals(SweepRecorder.Progress.Phase.RIGHT, at(settle + half).phase)
        assertEquals(SweepRecorder.Progress.Phase.RIGHT, at(total - 1).phase)
        assertEquals(1, at(total - 1).secondsLeft)
        assertEquals(0, at(total).secondsLeft)
        assertEquals(SweepRecorder.Progress.Phase.ANALYSE, at(total).phase)
        assertEquals(1f, at(total).fraction, 0f)
        assertEquals(SweepRecorder.Progress.Phase.MONO, SweepRecorder.Progress(settle, settle + half, false).phase)
    }

    @Test
    fun tapBeforeTheQuietLeadDoesNotClipTheMeasurement() {
        val sweep = LogSweep()
        val pcm = StereoSweep(sweep).pcm()
        val lead = (SweepRecorder.LEAD_SECONDS * sweep.sampleRate).toInt()
        val tail = (SweepRecorder.TAIL_SECONDS * sweep.sampleRate).toInt()
        val raw = FloatArray(settle + lead + pcm.size / 2 + tail)
        raw[0] = 1f
        raw[settle - 1] = -1f
        for (i in 0 until pcm.size / 2) raw[settle + lead + i] = (pcm[2 * i] + pcm[2 * i + 1]) / 32767f
        val analyzer = TakeAnalyzer(Deconvolver(sweep))
        val capture = SweepRecorder.Capture(raw)
        assertNull(capture.problem)
        val take = StereoSweep(sweep).analyze(analyzer, capture.recording) as Take.Accepted
        val sides = requireNotNull(take.sides)
        assertEquals(SweepRecorder.LEAD_SECONDS, sides.left.delaySeconds, 1.0 / sweep.sampleRate)
        assertEquals(SweepRecorder.LEAD_SECONDS, sides.right.delaySeconds, 1.0 / sweep.sampleRate)

        raw[settle] = 1f
        val clipped = StereoSweep(sweep).analyze(analyzer, SweepRecorder.Capture(raw).recording)
        assertEquals(Take.Reason.CLIPPED, (clipped as Take.Rejected).reason)
    }

    @Test
    fun digitalSilenceAfterTheTapPointsToTheMicrophone() {
        val raw = FloatArray(settle + SweepRecorder.RATE)
        raw[0] = 0.5f
        assertTrue(SweepRecorder.Capture(raw).problem!!.contains("microphone access"))
        raw[settle] = 1e-6f
        assertNull(SweepRecorder.Capture(raw).problem)
        assertEquals("Cancelled", SweepRecorder.Capture(DoubleArray(0), "Cancelled").problem)
    }

    @Test
    fun onlyACompleteWriteCanBecomeAMeasurement() {
        val track = mockk<AudioTrack>(relaxed = true)
        val pcm = ShortArray(100)
        every { track.write(pcm, 0, pcm.size, AudioTrack.WRITE_BLOCKING) } returnsMany
            listOf(pcm.size, pcm.size / 2, 0, AudioTrack.ERROR_DEAD_OBJECT)
        fun play() = SweepPlayback(track, pcm).apply { start(); join(2000); assertTrue(!isAlive) }.problem
        assertNull(play())
        repeat(3) { assertTrue(play()!!.contains("interrupted")) }
        mockkStatic(Log::class)
        every { Log.w(any(), any<String>(), any()) } returns 0
        every { track.play() } throws IllegalStateException("Disconnected")
        assertTrue(play()!!.contains("interrupted"))
    }
}
