package apincer.android.mmate.audio.dsp

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.media.AudioDeviceInfo
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceManager
import apincer.music.core.Constants
import java.util.concurrent.Executors
import java.util.function.Consumer
import kotlin.math.exp
import kotlin.math.roundToInt

/** Raises loudness and bass in steps as the car goes faster, against road noise. [CarDsp] reads [step]. */
object DriveLoudness {
    const val MAX_STEP = 4
    const val LIFT_DB_PER_STEP = 1.0
    const val BASS_DB_PER_STEP = 1.0

    /** 0 unless [DriveSpeed] is reading the speed of a car that plays this app's music. */
    @JvmStatic
    @Volatile
    var step = 0
        internal set
}

/**
 * Turns GPS speeds into a [DriveLoudness] step. The speed is smoothed over a few seconds, each step
 * has a lower speed to leave it than to reach it, and the step moves one at a time with a pause
 * between moves, so stop-and-go traffic does not pump the level.
 */
class DriveCurve {
    var step = 0
        private set
    var smoothedKmh = 0.0
        private set
    private var lastFixMillis = Long.MIN_VALUE
    private var changedMillis = Long.MIN_VALUE

    /** Takes one fix; returns the step after it. */
    fun onSpeed(metresPerSecond: Double, atMillis: Long): Int {
        val kmh = (metresPerSecond * 3.6).coerceAtLeast(0.0)
        val gap = atMillis - lastFixMillis
        smoothedKmh = if (lastFixMillis == Long.MIN_VALUE || gap > STALE_MILLIS) kmh
        else smoothedKmh + (kmh - smoothedKmh) * (1 - exp(-gap / SMOOTHING_MILLIS))
        lastFixMillis = atMillis
        if (changedMillis != Long.MIN_VALUE && atMillis - changedMillis < HOLD_MILLIS) return step
        val next = when {
            step < DriveLoudness.MAX_STEP && smoothedKmh >= UP_KMH[step] -> step + 1
            step > 0 && smoothedKmh < UP_KMH[step - 1] - HYSTERESIS_KMH -> step - 1
            else -> step
        }
        if (next != step) {
            step = next
            changedMillis = atMillis
        }
        return step
    }

    companion object {
        /** The speed that reaches step n + 1. */
        val UP_KMH = doubleArrayOf(30.0, 55.0, 80.0, 105.0)
        const val HYSTERESIS_KMH = 8.0
        const val SMOOTHING_MILLIS = 4_000.0
        const val HOLD_MILLIS = 4_000L
        /** After a longer gap, such as a tunnel, the next fix starts the average again. */
        const val STALE_MILLIS = 10_000L
    }
}

/**
 * Reads GPS speed once a second while the setting is on, music plays and the media route reaches
 * the car; anything else stops the GPS and drops [DriveLoudness.step] to 0, so no lift reaches the
 * phone speaker or headphones. Needs "Allow all the time" location, because the screen is usually
 * off; the playback foreground service already lifts Android's background location throttle.
 */
class DriveSpeed(context: Context, private val events: Consumer<String>) {
    private val app = context.applicationContext
    private val prefs = PreferenceManager.getDefaultSharedPreferences(app)
    private val locations = app.getSystemService(LocationManager::class.java)
    private val worker = Executors.newSingleThreadExecutor()
    private var playing = false
    private var carRoute = false
    private var lastRoutedDevices: List<AudioDeviceInfo> = emptyList()
    private var testCarRoute = false
    private var listening = false
    private var curve = DriveCurve()
    private val listener = LocationListener { onFix(it) }
    private val handshakeListener: () -> Unit = {
        synchronized(this) {
            if (lastRoutedDevices.isNotEmpty()) {
                carRoute = CarRoute.reachesCar(CarRoute.ofDevices(lastRoutedDevices), CarHandshake.last(app)?.address)
                update()
            }
        }
    }
    private var lastNote: String? = null

    init {
        CarHandshake.addOnRecorded(handshakeListener)
    }

    @Synchronized
    fun onPlaying(playing: Boolean) {
        this.playing = playing
        update()
    }

    @Synchronized
    fun onRoute(routed: List<AudioDeviceInfo>) {
        lastRoutedDevices = routed.toList()
        carRoute = CarRoute.reachesCar(CarRoute.ofDevices(routed), CarHandshake.last(app)?.address)
        update()
    }

    /** Debug builds only: lets the emulator, which has no car, stand in for one. */
    @Synchronized
    fun setTestCarRoute(car: Boolean) {
        testCarRoute = car
        update()
    }

    @Synchronized
    fun update() {
        val wanted = playing && (carRoute || testCarRoute) && prefs.getBoolean(Constants.PREF_LOUDER_AT_SPEED, false)
        if (wanted == listening) return
        if (wanted) start() else stop("stopped")
    }

    @Synchronized
    fun release() {
        CarHandshake.removeOnRecorded(handshakeListener)
        stop("released")
        worker.shutdown()
    }

    private fun start() {
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            note("louder at speed: location not allowed, speed unknown")
            return
        }
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_BACKGROUND_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            note("louder at speed: location is not allowed all the time, speed stops with the screen")
        }
        try {
            val request = LocationRequest.Builder(FIX_MILLIS).setQuality(LocationRequest.QUALITY_HIGH_ACCURACY).build()
            locations.requestLocationUpdates(LocationManager.GPS_PROVIDER, request, worker, listener)
        } catch (failure: RuntimeException) {
            Log.w(TAG, "GPS updates refused", failure)
            note("louder at speed: GPS refused (${failure.javaClass.simpleName})")
            return
        }
        listening = true
        curve = DriveCurve()
        log("louder at speed: reading GPS speed")
    }

    private fun stop(reason: String) {
        if (listening) {
            locations.removeUpdates(listener)
            listening = false
            log("louder at speed: $reason")
        }
        setStep(0, null)
    }

    @Synchronized
    private fun onFix(fix: Location) {
        if (!listening || !fix.hasSpeed()) return
        // A new request first hands over the last known fix, which may be from before a stop on the motorway
        if (SystemClock.elapsedRealtimeNanos() - fix.elapsedRealtimeNanos > MAX_FIX_AGE_NANOS) return
        val before = curve.step
        val after = curve.onSpeed(fix.speed.toDouble(), fix.elapsedRealtimeNanos / 1_000_000)
        if (after != before) setStep(after, curve.smoothedKmh)
    }

    private fun setStep(next: Int, kmh: Double?) {
        if (DriveLoudness.step == next) return
        DriveLoudness.step = next
        val message = "louder at speed: step $next (+${(next * DriveLoudness.LIFT_DB_PER_STEP).roundToInt()} dB, " +
            "bass +${(next * DriveLoudness.BASS_DB_PER_STEP).roundToInt()} dB)" + (kmh?.let { " at ${it.roundToInt()} km/h" } ?: "")
        log(message)
    }

    private fun log(message: String) {
        lastNote = null
        Log.i(TAG, message)
        events.accept(message)
    }

    /** Route checks repeat often; the same blocked start is noted once. */
    private fun note(message: String) {
        if (message == lastNote) return
        lastNote = message
        Log.i(TAG, message)
        events.accept(message)
    }

    private companion object {
        const val TAG = "DriveLoudness"
        const val FIX_MILLIS = 1_000L
        const val MAX_FIX_AGE_NANOS = 3_000_000_000L
    }
}
