package apincer.android.mmate.audio.calibration

import android.Manifest
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AudioEffect
import android.util.Log
import androidx.annotation.RequiresPermission
import apincer.android.mmate.utils.AudioOutputHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlin.math.max

/** What the calibration wizard needs from a recorder. */
interface SweepCapture {
    /** True when the phone offers a mic path without noise suppression or gain control. */
    val unprocessed: Boolean
    val micSource: String

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun monitor(): Flow<MicReadiness>

    /**
     * Plays [pcm], interleaved over [channels], and records from [SweepRecorder.LEAD_SECONDS] before it to
     * [SweepRecorder.TAIL_SECONDS] after it. Blocks meanwhile; call off the main thread. [cancelled] stops it early.
     */
    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun capture(pcm: ShortArray, channels: Int = 1, cancelled: () -> Boolean = { false }): SweepRecorder.Capture
}

/**
 * Plays a sweep on its own media AudioTrack and records it with the selected microphone. The
 * track uses the player's attributes, so Android routes it like music (to Android Auto in the
 * car); nothing enters the queue, and ReplayGain, speed and Car DSP do not touch it. Taking
 * exclusive focus pauses MusicMate's player for the duration.
 */
class SweepRecorder(context: Context) : SweepCapture {
    private val appContext = context.applicationContext
    private val audioManager = context.getSystemService(AudioManager::class.java)
    /** [builtIn] for the phone's own mic, which records when none is chosen. */
    data class Microphone(val id: Int, val name: String, val builtIn: Boolean = false)
    private var requestedMicId: Int? = null
    private var capturedRoute: Pair<Int, Int>? = null
    val microphones: List<Microphone> get() = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
        .filter { it.type in setOf(AudioDeviceInfo.TYPE_BUILTIN_MIC, AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADSET) }
        .map { Microphone(it.id, "${it.productName} (${AudioOutputHelper.typeToString(it.type)})", it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC) }

    fun selectMicrophone(id: Int) { requestedMicId = id }
    fun beginSession() { capturedRoute = null }

    /** The microphone clock includes preparation and the quiet tail after playback. */
    class Progress(read: Int, total: Int, stereo: Boolean) {
        enum class Phase { PREPARE, LEFT, RIGHT, MONO, ANALYSE }
        val fraction = read.toFloat() / total
        val secondsLeft = (total - read + RATE - 1) / RATE
        val phase = when {
            read >= total -> Phase.ANALYSE
            read < SETTLE_SAMPLES -> Phase.PREPARE
            !stereo -> Phase.MONO
            read - SETTLE_SAMPLES < TOTAL_SECONDS * RATE -> Phase.LEFT
            else -> Phase.RIGHT
        }
    }

    internal val progress = MutableStateFlow<Progress?>(null)

    /** [problem] is set when the take must be thrown away whatever it sounds like; it is advice shown as is. */
    class Capture(val recording: DoubleArray, problem: String?) {
        internal constructor(samples: FloatArray) : this(
            DoubleArray(samples.size - SETTLE_SAMPLES) { samples[SETTLE_SAMPLES + it].toDouble() }, null
        )

        val problem = when {
            problem != null -> problem
            recording.all { it == 0.0 } -> "The microphone returned only silence. Check microphone access, close calls or voice assistants and try again."
            else -> null
        }
    }

    override val unprocessed: Boolean =
        audioManager.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"

    override val micSource: String get() = (if (unprocessed) "UNPROCESSED" else "VOICE_RECOGNITION") +
        (microphones.firstOrNull { it.id == requestedMicId }?.let { "; ${it.name.take(160)}" } ?: "")

    /** The preview and the sweeps must use the same source, format and microphone selection. */
    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    private fun openInput(id: Int?): Pair<AudioRecord, Int>? {
        val requested = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
            .firstOrNull { if (id == null) it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC else it.id == id }
            ?: return null
        val record = AudioRecord.Builder()
            .setAudioSource(if (unprocessed) MediaRecorder.AudioSource.UNPROCESSED else MediaRecorder.AudioSource.VOICE_RECOGNITION)
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
            .setBufferSizeInBytes(max(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT) * 4, RATE * 4))
            .build()
        try {
            if (record.setPreferredDevice(requested)) return record to requested.id
        } catch (failure: Exception) {
            record.release()
            throw failure
        }
        record.release()
        return null
    }

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    override fun monitor(): Flow<MicReadiness> {
        val selected = requestedMicId
        apincer.android.mmate.service.MusicMateServiceImpl.pauseIfPlaying()
        return flow {
            val (record, id) = checkNotNull(openInput(selected)) { "Microphone unavailable" }
            var effects = emptyList<AudioEffect>()
            try {
                effects = disableMicEffects(record.audioSessionId)
                record.startRecording()
                val level = AmbientLevel()
                val samples = FloatArray(RATE / 2)
                var settling = true
                while (true) {
                    var read = 0
                    while (read < samples.size) {
                        currentCoroutineContext().ensureActive()
                        val count = record.read(samples, read, minOf(CHUNK, samples.size - read), AudioRecord.READ_BLOCKING)
                        check(count > 0) { "Microphone read failed ($count)" }
                        read += count
                    }
                    if (settling) {
                        settling = false // Ignore the tap and input startup.
                        continue
                    }
                    check(record.routedDevice?.id == id) { "Microphone route changed" }
                    val status = level.classify(samples)
                    emit(status)
                    if (!status.listening) break
                }
            } finally {
                runCatching { record.stop() }
                effects.forEach { runCatching { it.release() } }
                record.release()
            }
        }.flowOn(Dispatchers.IO)
    }

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    override fun capture(pcm: ShortArray, channels: Int, cancelled: () -> Boolean): Capture {
        SimulatedRoom.capture(appContext, pcm, channels)?.let { return it }
        // Tapping Measure and moving the phone can overload the mic or spoil the ambient sample.
        val lead = SETTLE_SAMPLES + (RATE * LEAD_SECONDS).toInt()
        val total = lead + pcm.size / channels + (RATE * TAIL_SECONDS).toInt()
        val layout = if (channels == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
        val recording = FloatArray(total)
        val (record, micId) = openInput(requestedMicId)
            ?: return Capture(DoubleArray(0), "The selected microphone is unavailable. Reconnect it and restart calibration.")
        requestedMicId = micId
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(MEDIA)
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(RATE).setChannelMask(layout).build())
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(AudioTrack.getMinBufferSize(RATE, layout, AudioFormat.ENCODING_PCM_16BIT) * 4)
                .build()
        } catch (failure: Exception) {
            record.release()
            throw failure
        }
        // Streamed from its own thread: a 1 MB static buffer is more than some phones accept
        val player = SweepPlayback(track, pcm)
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(MEDIA).build()
        var effects = emptyList<AudioEffect>()
        try {
            effects = disableMicEffects(record.audioSessionId)
            apincer.android.mmate.service.MusicMateServiceImpl.pauseIfPlaying()
            if (audioManager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                return Capture(DoubleArray(0), "Another app is holding the audio, such as a call. End it and measure again.")
            }
            record.startRecording()
            var read = 0
            while (read < total) {
                if (cancelled()) return Capture(DoubleArray(0), "Cancelled")
                if (read >= lead && player.state == Thread.State.NEW) player.start()
                player.problem?.let { return Capture(DoubleArray(0), it) }
                if (read >= lead + RATE) {
                    routeProblem(record, track)?.let { return Capture(DoubleArray(0), it) }
                }
                val end = if (read < lead) lead else total
                val count = record.read(recording, read, minOf(CHUNK, end - read), AudioRecord.READ_BLOCKING)
                if (count <= 0) return Capture(DoubleArray(0), "The microphone stopped delivering sound ($count). Measure again.")
                read += count
                progress.value = Progress(read, total, channels == 2)
            }
            if (player.isAlive) return Capture(DoubleArray(0), PLAYBACK_FAILED)
            player.problem?.let { return Capture(DoubleArray(0), it) }
        } finally {
            runCatching { track.stop() }
            if (player.isAlive) player.join(1_000)
            track.release()
            runCatching { record.stop() }
            effects.forEach { runCatching { it.release() } }
            record.release()
            audioManager.abandonAudioFocusRequest(focus)
        }
        return Capture(recording)
    }

    /** Reject route changes so every take describes the same microphone and playback output. */
    private fun routeProblem(record: AudioRecord, track: AudioTrack): String? {
        val mic = record.routedDevice
        val output = track.routedDevice
        val music = audioManager.getAudioDevicesForAttributes(MEDIA).firstOrNull()
        return when {
            mic == null || output == null || music == null -> "Could not confirm the microphone and playback route. Measure again."
            mic.id != requestedMicId -> "Recording did not use the selected microphone. Restart calibration after checking the connection."
            output.id != music.id -> "The sweep did not play through the music output. Restart calibration after checking the connection."
            capturedRoute != null && capturedRoute != (mic.id to output.id) -> "The microphone or output changed. Restart calibration so all measurements use the same rig."
            else -> { capturedRoute = mic.id to output.id; null }
        }
    }

    companion object {
        const val RATE = 48_000
        const val SETTLE_SECONDS = 2
        private const val SETTLE_SAMPLES = RATE * SETTLE_SECONDS
        const val LEAD_SECONDS = 0.5
        const val TAIL_SECONDS = 3.0
        /** A recording of one 10 s sweep. */
        const val TOTAL_SECONDS = LEAD_SECONDS + 10 + TAIL_SECONDS
        private const val CHUNK = 4_800
        private val MEDIA: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
    }
}

private const val PLAYBACK_FAILED = "The test sound was interrupted. Check that music plays through the selected output and measure again."

/** A partial stereo write could otherwise pass as a successful measurement of just one side. */
internal class SweepPlayback(private val track: AudioTrack, private val pcm: ShortArray) : Thread("CarCalibrationSweep") {
    @Volatile var problem: String? = null
        private set

    override fun run() {
        try {
            track.play()
            if (track.write(pcm, 0, pcm.size, AudioTrack.WRITE_BLOCKING) != pcm.size) problem = PLAYBACK_FAILED
        } catch (failure: Exception) {
            problem = PLAYBACK_FAILED
            Log.w("CarCalibration", "Sweep playback failed", failure)
        }
    }
}
