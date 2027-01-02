package apincer.android.mmate.audio.calibration

import android.Manifest
import android.content.Context
import apincer.android.mmate.audio.headphones.HeadphoneEndpoint
import apincer.android.mmate.audio.headphones.HeadphonePreferences
import apincer.android.mmate.audio.headphones.HeadphoneProfile
import android.util.Log
import androidx.annotation.RequiresPermission
import apincer.android.mmate.audio.dsp.CarDspPreferences
import apincer.android.mmate.audio.dsp.CarRoute
import apincer.android.mmate.audio.dsp.DspChain
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * The calibration steps (docs/technical/CAR_AUDIO_DSP.md, section 3): five positions, fit, save,
 * verify. Measuring and analysis run on [Dispatchers.Default]; [step] is what the screen shows.
 */
class CalibrationWizard internal constructor(
    context: Context,
    private val scope: CoroutineScope,
    private val recorder: SweepCapture,
    val output: CalibrationOutput = CalibrationOutput.SPEAKER
) {
    constructor(context: Context, scope: CoroutineScope, output: CalibrationOutput = CalibrationOutput.SPEAKER) : this(context, scope, SweepRecorder(context.applicationContext), output)

    private val app = context.applicationContext
    private val sweep = LogSweep()
    private val analyzer by lazy { TakeAnalyzer(Deconvolver(sweep)) }
    /** Speakers are measured a side at a time; a headphone fixture has one microphone for one side. */
    private val stereoSweep = if (output == CalibrationOutput.SPEAKER) StereoSweep(sweep) else null
    private val measurements = MeasurementSession()
    private val takeGuidance = CalibrationTakeGuidance()
    /** Set from the first tap on Save until Done, so a second tap cannot save twice. */
    private var saving = false
    /** Taken while the sweep plays, so the saved profile names the car or speaker it measured. */
    private var identity: CarRoute.Identity? = null
    private var endpoint: HeadphoneEndpoint? = null
    private var rigTarget: RigTarget? = null
    private var micCalibration: MicCalibration? = null
    private val micDb get() = micCalibration?.curveDb
    private var fixtureName = "Headphone fixture/coupler"
    val microphones: List<SweepRecorder.Microphone> get() = (recorder as? SweepRecorder)?.microphones.orEmpty()
    fun selectMicrophone(id: Int) {
        if (current.value != Step.Checklist) return
        stopMicCheck()
        (recorder as? SweepRecorder)?.selectMicrophone(id)
    }
    fun setTarget(target: RigTarget) { if (current.value == Step.Checklist) rigTarget = target }
    /** Speakers only: a headphone rig target was measured through its own microphone already. */
    fun setMicCalibration(calibration: MicCalibration?) {
        if (current.value == Step.Checklist && output == CalibrationOutput.SPEAKER) micCalibration = calibration
    }
    fun beginHeadphone(fixtureConfirmed: Boolean, fixtureDescription: String = "Headphone fixture/coupler") {
        require(fixtureDescription.isNotBlank() && fixtureDescription.length <= 100 && fixtureDescription.none { it.isISOControl() }) { "Name the fixture or coupler (up to 100 characters)." }
        fixtureName = fixtureDescription.trim()
        require(fixtureConfirmed && rigTarget != null) { "Confirm the fixture and import a target from the same rig first." }
        endpoint = HeadphoneEndpoint.current(app)
        require(endpoint?.supports(CalibrationOutput.HEADPHONE) == true) { "Connect the headphones before starting calibration." }
        begin()
    }

    sealed interface Step {
        data object Checklist : Step
        data class Position(val index: Int, val measuring: Boolean = false, val problem: String? = null, val noisyBandsHz: List<Double> = emptyList()) : Step
        data object Fitting : Step
        /**
         * [carName] is the tuned car's or speaker's Bluetooth name, offered as the profile name; [problem] says why saving failed.
         * [target] is what a speaker fit aimed for, null for headphones, which aim for the fixture's target.
         */
        data class Result(
            val fit: FitResult, val carName: String?, val problem: String? = null, val target: SpeakerTarget? = null,
            /** Null for headphones, and for a speaker where only one side made sound. */
            val stereo: StereoFit? = null,
            /** While this choice is being fitted, [fit] and [target] still describe the last completed correction. */
            val pendingTarget: SpeakerTarget? = null
        ) : Step
        /** The saved correction waits for [check] or [skipCheck]; [measuring] while the check sweep plays. */
        class Verifying(val profile: CarProfile, val fit: FitResult, val measuring: Boolean = false, val stereo: StereoFit? = null) : Step
        /** [partialCheck] when the check sweep compared fewer frequencies than the fit corrected. */
        data class Done(val profile: CarProfile, val checkSkipped: Boolean = false, val partialCheck: Boolean = false,
                        val retry: Verifying? = null, val checkProblem: String? = null) : Step
    }

    private val current = MutableStateFlow<Step>(Step.Checklist)
    val step: StateFlow<Step> = current
    private val recorded = (recorder as? SweepRecorder)?.progress ?: MutableStateFlow<SweepRecorder.Progress?>(null)
    val progress: StateFlow<SweepRecorder.Progress?> = recorded

    private val readiness = MutableStateFlow(MicReadiness.IDLE)
    val micReadiness: StateFlow<MicReadiness> = readiness
    private var micCheck: Job? = null
    // Cancellation may arrive during a blocking read. Wait for release before opening another input.
    private val input = Mutex()

    fun checkMicrophone(granted: Boolean) {
        if (current.value != Step.Checklist || output != CalibrationOutput.SPEAKER) return
        stopMicCheck()
        if (!granted) {
            readiness.value = MicReadiness.DENIED
            return
        }
        readiness.value = MicReadiness.LISTENING
        micCheck = scope.launch {
            input.withLock {
                attempt("Microphone check") {
                    @Suppress("MissingPermission")
                    recorder.monitor().collect { readiness.value = it }
                }
                if (isActive) readiness.value = MicReadiness.UNAVAILABLE
            }
        }
    }

    fun stopMicCheck() {
        micCheck?.cancel()
        micCheck = null
        readiness.value = MicReadiness.IDLE
    }

    /** False when the phone records through its voice path, which makes the result approximate. */
    val unprocessedMic: Boolean get() = recorder.unprocessed

    /** True while leaving would throw away measured spots or a result not yet saved. */
    val hasUnsavedWork: Boolean
        get() = when (val s = current.value) {
            is Step.Position -> s.index > 0 || s.measuring
            is Step.Verifying -> s.measuring
            Step.Fitting, is Step.Result -> true
            else -> false
        }

    fun begin() {
        stopMicCheck()
        if (output == CalibrationOutput.SPEAKER) {
            endpoint = attempt("Output route") { HeadphoneEndpoint.current(app) }
            require(endpoint == null || endpoint?.supports(CalibrationOutput.SPEAKER) == true) { "Connect a speaker before starting calibration." }
        }
        if (output == CalibrationOutput.HEADPHONE && (rigTarget == null || endpoint == null)) return
        measurements.clear()
        takeGuidance.reset()
        (recorder as? SweepRecorder)?.beginSession()
        current.value = Step.Position(0)
    }

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun measure() {
        val position = current.value as? Step.Position ?: return
        if (position.measuring) return
        recorded.value = null
        current.value = position.copy(measuring = true, problem = null)
        scope.launch {
            val take = withContext(Dispatchers.Default) {
                if (endpoint != null && HeadphoneEndpoint.current(app)?.key != endpoint?.key)
                    return@withContext Take.Rejected(Take.Reason.CAPTURE, "Output changed. Restart calibration with the same playback output.")
                val stereo = stereoSweep
                val capture = input.withLock {
                    attempt("Take") {
                        if (stereo == null) recorder.capture(sweep.toPcm16()) { !isActive } else recorder.capture(stereo.pcm(), 2) { !isActive }
                    }
                } ?: return@withContext Take.Rejected(Take.Reason.CAPTURE, MIC_FAILED)
                capture.problem?.let { Take.Rejected(Take.Reason.CAPTURE, it) }
                    ?: stereo?.analyze(analyzer, capture.recording, micDb) ?: analyzer.analyze(capture.recording, micDb)
            }
            when (take) {
                is Take.Rejected -> {
                    Log.i(TAG, "take rejected: ${take.reason}: ${take.detail}")
                    current.value = position.copy(measuring = false, problem = takeGuidance.advice(take))
                }
                is Take.Accepted -> {
                    if (!measurements.add(take)) {
                        current.value = position.copy(measuring = false, problem = "Background noise affected too many frequencies across the measured spots. Quieten the engine or fan and retry this spot.")
                        return@launch
                    }
                    takeGuidance.reset()
                    // Wireless Android Auto latency is unmeasured; the peak search allows 2.5 s
                    val takes = measurements.takes
                    val noisyBands = TakeAnalyzer.unreliableBands(takes)
                    Log.i(TAG, "take ${takes.size}: delay %.3f s".format(take.delaySeconds))
                    if (takes.size < POSITIONS.size) current.value = Step.Position(takes.size, noisyBandsHz = noisyBands) else fit()
                }
            }
        }
    }

    private class Fitted(val fit: FitResult, val stereo: StereoFit?)

    /**
     * Fits the measured spots to [targetDb]; the takes stay, so a new target needs no new sweep.
     * Each side is fitted on its own too when every spot measured both.
     */
    private fun fitTakes(targetDb: DoubleArray): Fitted {
        val takes = measurements.takes
        val unprocessed = recorder.unprocessed
        val weights = spotWeights(takes.size, centreFirst = output != CalibrationOutput.HEADPHONE)
        // Every side keeps the session's noise limits, so both sides correct the same range
        val excluded = TakeAnalyzer.unreliableBands(takes)
        fun fitCurves(curves: List<DoubleArray>) = PeqFitter.fit(TakeAnalyzer.powerAverage(curves, weights),
            maxOf(TakeAnalyzer.reliableFromHz(takes), if (output == CalibrationOutput.HEADPHONE) 100.0 else PeqFitter.MIN_HZ),
            excluded, targetDb,
            toHz = if (unprocessed) PeqFitter.MAX_HZ else PeqFitter.VOICE_MIC_MAX_HZ,
            maxBoostDb = if (unprocessed) PeqFitter.MAX_BOOST_DB else 0.0,
            spreadDb = TakeAnalyzer.spreadDb(curves))
        val sides = takes.map { it.sides }
        val stereo = if (stereoSweep == null || null in sides) null else StereoFit.of(sides.filterNotNull(), weights, excluded, ::fitCurves)
        return Fitted(fitCurves(takes.map { it.responseDb }), stereo)
    }

    private suspend fun fit() {
        current.value = Step.Fitting
        val target = if (output == CalibrationOutput.HEADPHONE) null else SpeakerTarget.CAR
        val fitted = attempt("Fit") {
            withContext(Dispatchers.Default) { fitTakes(target?.curve ?: requireNotNull(rigTarget).curve) }
        }
        if (fitted == null) {
            // The five takes stay; measuring the last spot again fits them once more
            current.value = Step.Position(POSITIONS.lastIndex, problem = FIT_FAILED)
            return
        }
        identity = attempt("Speaker name") { CarRoute.identity(app) }
        current.value = Step.Result(fitted.fit, endpoint?.name ?: identity?.name, target = target, stereo = fitted.stereo)
    }

    private var refit: Job? = null

    /** Refits the same takes for [target], replacing a refit still running. Speakers only. */
    fun chooseTarget(target: SpeakerTarget) {
        val result = current.value as? Step.Result ?: return
        if (saving || result.target == null || (result.pendingTarget ?: result.target) == target) return
        refit?.cancel()
        if (result.target == target) {
            current.value = result.copy(pendingTarget = null)
            return
        }
        val pending = result.copy(problem = null, pendingTarget = target)
        current.value = pending
        refit = scope.launch {
            val fitted = attempt("Refit") { withContext(Dispatchers.Default) { fitTakes(target.curve) } }
            if (current.value === pending) current.value =
                if (fitted == null) pending.copy(problem = REFIT_FAILED, pendingTarget = null)
                else Step.Result(fitted.fit, result.carName, null, target, fitted.stereo)
        }
    }

    /** Saves the profile and makes it the active correction; the check sweep waits for [check]. */
    fun save(name: String) {
        val result = current.value as? Step.Result ?: return
        if (saving || result.pendingTarget != null) return
        saving = true
        refit?.cancel()
        scope.launch {
            val car = identity
            val fit = result.fit
            val profile = CarProfile(
                id = UUID.randomUUID().toString(),
                name = name.ifBlank { endpoint?.name ?: car?.name ?: "My speaker" },
                createdAtMillis = System.currentTimeMillis(),
                bluetoothName = car?.name,
                bluetoothAddress = car?.address,
                kind = car?.kind,
                bands = fit.bands,
                fromHz = fit.fromHz,
                toHz = fit.toHz,
                measuredDb = fit.measuredDb.toList(),
                targetDb = fit.targetDb.toList(),
                predictedDb = fit.predictedDb.toList(),
                micSource = recorder.micSource + (micCalibration?.let { "; calibration: ${it.source}" } ?: ""),
                approximate = !recorder.unprocessed,
                excludedBandsHz = fit.excludedBandsHz,
                targetId = (result.target ?: SpeakerTarget.CAR).id,
                stereo = result.stereo?.correction
            )
            val store by lazy { CarDspPreferences.profiles(app) }
            val saved = attempt("Save") {
                if (output == CalibrationOutput.HEADPHONE) {
                    val captured = requireNotNull(endpoint)
                    require(HeadphoneEndpoint.current(app)?.key == captured.key) { "Output changed; restart calibration." }
                    val headphone = HeadphoneProfile(profile.id, profile.name,
                        "Microphone; fixture: $fixtureName; target: ${requireNotNull(rigTarget).source}; mic: ${recorder.micSource}",
                        0.0, fit.bands, output = CalibrationOutput.HEADPHONE, method = CalibrationMethod.MICROPHONE)
                    withContext(Dispatchers.IO) {
                        HeadphonePreferences.import(app, headphone)
                        HeadphonePreferences.select(app, captured, headphone.id)
                        if (!captured.usb) HeadphonePreferences.setEnabled(app, captured, true)
                    }
                } else {
                    val captured = endpoint
                    if (captured != null) require(HeadphoneEndpoint.current(app)?.key == captured.key) { "Output changed; restart calibration." }
                    withContext(Dispatchers.IO) { store.save(profile) }
                    CarDspPreferences.setActiveProfile(app, profile)
                    if (captured != null) {
                        val converted = CorrectionProfiles.fromSpeaker(profile)
                        val legacy = CarDspPreferences.state.value
                        withContext(Dispatchers.IO) {
                            HeadphonePreferences.import(app, converted)
                            HeadphonePreferences.select(app, captured, converted.id)
                            HeadphonePreferences.adjust(app, captured, legacy.bassDb, legacy.trebleDb)
                            HeadphonePreferences.setSoundMode(app, captured, legacy.mode)
                            HeadphonePreferences.setNightListening(app, captured, legacy.nightListening)
                            HeadphonePreferences.setQuietListening(app, captured, legacy.quietListening)
                            if (!captured.usb) HeadphonePreferences.setEnabled(app, captured, true)
                        }
                    }
                }
            }
            if (saved == null) {
                current.value = Step.Result(fit, result.carName, SAVE_FAILED, result.target, result.stereo)
                saving = false
                return@launch
            }
            current.value = Step.Verifying(profile, fit, stereo = result.stereo)
        }
    }

    /** Measures once more at the reference spot, through the saved correction. */
    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun check() {
        val step = current.value
        val previous = step as? Step.Done
        val waiting = step as? Step.Verifying ?: previous?.retry ?: return
        if (waiting.measuring) return
        recorded.value = null
        current.value = Step.Verifying(waiting.profile, waiting.fit, measuring = true, stereo = waiting.stereo)
        // Keep the original reference and fit for retries, including the two independent sides.
        val original = if (output == CalibrationOutput.HEADPHONE) measurements.takes.last() else measurements.takes.first()
        scope.launch {
            val stereo = waiting.stereo
            val (take, verdict) = attempt("Check sweep") {
                withContext(Dispatchers.Default) {
                    val take = recordCheck(waiting) { !isActive }
                    val verdict = when {
                        take !is Take.Accepted -> null
                        stereo == null -> PeqFitter.verify(waiting.fit, original, take)
                        original.sides == null || take.sides == null -> null
                        else -> {
                            val gapMs = (take.sides.right.arrivalSeconds - take.sides.left.arrivalSeconds) * 1_000
                            Log.i(TAG, "check: right side arrives %.2f ms after the left".format(gapMs))
                            stereo.verify(original.sides, take.sides)
                        }
                    }
                    take to verdict
                }
            } ?: (Take.Rejected(Take.Reason.CAPTURE, MIC_FAILED) to null)
            if (verdict == null) {
                // An interrupted retry must not erase the previous measured result.
                val problem = when {
                    take is Take.Rejected -> takeGuidance.advice(take)
                    stereo != null && (take as? Take.Accepted)?.sides == null -> "Only one side was heard. Check that both speakers play."
                    else -> "Too few frequencies were clear. Reduce background noise and check again."
                }
                finish((previous ?: Step.Done(waiting.profile, retry = waiting)).copy(checkProblem = problem))
                return@launch
            }
            takeGuidance.reset()
            val checked = waiting.profile.copy(verified = verdict.passed, worstDeviationDb = verdict.worstDeviationDb)
            if (output == CalibrationOutput.SPEAKER) attempt("Saving the check") { withContext(Dispatchers.IO) { CarDspPreferences.profiles(app).save(checked) } }
            finish(Step.Done(checked, partialCheck = verdict.partial, retry = waiting.takeIf { !verdict.passed || verdict.partial }))
        }
    }

    /** Replay the saved correction, including stereo delay and balance, without touching music playback. */
    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    private fun recordCheck(waiting: Step.Verifying, cancelled: () -> Boolean): Take {
        if (endpoint != null && HeadphoneEndpoint.current(app)?.key != endpoint?.key) {
            return Take.Rejected(Take.Reason.CAPTURE, "Reconnect the original playback output before checking again.")
        }
        val stereo = waiting.stereo
        val capture = if (stereo != null) {
            val chain = DspChain.of(stereo.correction.settings(waiting.fit.bands), sweep.sampleRate, 2)
            recorder.capture(requireNotNull(stereoSweep).pcm { chain.process(it) }, 2, cancelled)
        } else {
            val chain = DspChain(waiting.fit.bands, sweep.sampleRate, 1)
            val frame = DoubleArray(1)
            val corrected = DoubleArray(sweep.length) {
                frame[0] = sweep.samples[it]
                chain.process(frame)
                frame[0]
            }
            recorder.capture(sweep.toPcm16(corrected), cancelled = cancelled)
        }
        capture.problem?.let { return Take.Rejected(Take.Reason.CAPTURE, it) }
        return if (stereo != null) requireNotNull(stereoSweep).analyze(analyzer, capture.recording, micDb)
        else analyzer.analyze(capture.recording, micDb)
    }

    /** Leaves the saved correction "Not checked". */
    fun skipCheck() {
        val waiting = current.value as? Step.Verifying ?: return
        if (!waiting.measuring) finish(Step.Done(waiting.profile, checkSkipped = true))
    }

    private fun finish(done: Step.Done) {
        current.value = done
        saving = false
    }

    /** Android audio and storage can fail at any time; [block]'s failure is logged and returns null. */
    private inline fun <T> attempt(what: String, block: () -> T): T? = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Log.w(TAG, "$what failed", failure)
        null
    }

    companion object {
        /** Around the listener's head at ear height, about 15 cm apart. */
        val POSITIONS = listOf("Centre", "Left", "Right", "Forward", "Back")

        /** Share of the average the centre spot carries; the rest is split evenly. */
        const val CENTRE_WEIGHT = 0.5

        /**
         * The centre is where the head is, so it counts for [CENTRE_WEIGHT]; the other spots only
         * smooth out reflections. Headphone seatings are all equally likely, so they count equally.
         */
        fun spotWeights(count: Int, centreFirst: Boolean): List<Double> =
            if (!centreFirst || count < 2) List(count) { 1.0 / count }
            else List(count) { if (it == 0) CENTRE_WEIGHT else (1 - CENTRE_WEIGHT) / (count - 1) }
        private const val TAG = "CarCalibration"
        private const val MIC_FAILED = "The microphone could not record. Close apps that may be using it, such as a call or voice assistant, and measure again."
        private const val FIT_FAILED = "The correction could not be worked out from these measurements. Measure this spot again."
        private const val REFIT_FAILED = "That target could not be fitted to these measurements, so the previous correction is kept."
        private const val SAVE_FAILED = "The correction could not be saved. Check that the phone has free storage, then save again."
    }
}
