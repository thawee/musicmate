package apincer.android.mmate.ui.compose

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import apincer.android.mmate.audio.calibration.CalibrationWizard
import apincer.android.mmate.audio.calibration.CalibrationTakeGuidance
import apincer.android.mmate.audio.calibration.Take
import apincer.android.mmate.audio.calibration.CarProfile
import apincer.android.mmate.audio.calibration.CarTarget
import apincer.android.mmate.audio.calibration.MicReadiness
import apincer.android.mmate.audio.calibration.PeqFitter
import apincer.android.mmate.audio.calibration.SpeakerTarget
import apincer.android.mmate.audio.calibration.SweepRecorder
import apincer.android.mmate.audio.calibration.CalibrationOutput
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertCountEquals
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CalibrationNoiseUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun liveMicCheckIsOptionalAndCanBeStoppedAtLargeText() {
        val status = MutableStateFlow(MicReadiness.IDLE)
        var starts = 0
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.6f)) {
                MusicMateTheme {
                    Box(Modifier.width(300.dp)) {
                        CarCalibrationScreen(CalibrationWizard.Step.Checklist, true, { starts++ }, {}, {}, {},
                            micReadiness = status, onCheckMic = { status.value = MicReadiness.LISTENING },
                            onStopMic = { status.value = MicReadiness.IDLE })
                    }
                }
            }
        }
        composeRule.onNodeWithText("Start").assertIsDisplayed()
        composeRule.onNodeWithText("Check microphone").performScrollTo().performClick()
        composeRule.onNodeWithText("Listening…").performScrollTo().assertIsDisplayed()
        status.value = MicReadiness.NOISY
        composeRule.onNodeWithText("Background noise detected").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Start").assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals(1, starts) }
        status.value = MicReadiness.READY
        composeRule.onNodeWithText("Ready to measure").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Stop listening").performScrollTo().performClick()
        composeRule.onNodeWithText("Check microphone").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun micAccessAndInputFailuresShowDifferentAdviceAndCanBeRetried() {
        val status = MutableStateFlow(MicReadiness.DENIED)
        composeRule.setContent {
            MusicMateTheme {
                CarCalibrationScreen(CalibrationWizard.Step.Checklist, true, {}, {}, {}, {},
                    micReadiness = status, onCheckMic = { status.value = MicReadiness.UNAVAILABLE })
            }
        }
        composeRule.onNodeWithText("Android settings", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Try again").performClick()
        composeRule.onNodeWithText("Microphone unavailable").assertIsDisplayed()
        composeRule.onNodeWithText("end any calls", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Try again").assertIsDisplayed()
        composeRule.onNodeWithText("Stop listening").assertDoesNotExist()
    }

    @Test
    fun repeatedLevelGuidanceKeepsRetryReachableAtLargeText() {
        val guidance = CalibrationTakeGuidance()
        guidance.advice(Take.Rejected(Take.Reason.CLIPPED, "Recording reached full scale"))
        val problem = guidance.advice(Take.Rejected(Take.Reason.TOO_QUIET,
            "The sweep fell short of the 20 dB margin over background noise in 5 bands. The smallest margin was 12.0 dB at 1000 Hz"))
        var retries = 0
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.5f)) {
                MusicMateTheme {
                    CarCalibrationScreen(
                        step = CalibrationWizard.Step.Position(2, problem = problem),
                        unprocessedMic = true, onStart = {}, onMeasure = { retries++ }, onSave = {}, onClose = {}
                    )
                }
            }
        }
        composeRule.onNodeWithText(problem).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Repeat only this spot.", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Measure again").assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals(1, retries) }
    }

    @Test
    fun aSpeakerResultOffersTargetsAndAHeadphoneResultDoesNot() {
        val fit = PeqFitter.fit(CarTarget.CURVE)
        var step by mutableStateOf<CalibrationWizard.Step>(CalibrationWizard.Step.Result(fit, "MU-X", target = SpeakerTarget.CAR))
        var output by mutableStateOf(CalibrationOutput.SPEAKER)
        var chosen: SpeakerTarget? = null
        composeRule.setContent {
            MusicMateTheme {
                CarCalibrationScreen(step = step, unprocessedMic = true, onStart = {}, onMeasure = {}, onSave = {}, onClose = {},
                    output = output, onTarget = { chosen = it })
            }
        }
        composeRule.onNodeWithText("Car").assertIsSelected()
        composeRule.onNodeWithText("Room").assertIsNotSelected().performClick()
        composeRule.runOnIdle { assertEquals(SpeakerTarget.ROOM, chosen) }
        step = CalibrationWizard.Step.Result(fit, "MU-X", target = SpeakerTarget.ROOM)
        composeRule.onNodeWithText("Room").assertIsSelected()
        composeRule.onNodeWithText("for listening at home.", substring = true).assertIsDisplayed()
        step = CalibrationWizard.Step.Result(fit, null)
        output = CalibrationOutput.HEADPHONE
        composeRule.onAllNodesWithText("Sound target").assertCountEquals(0)
    }

    @Test
    fun changingTargetKeepsTheEditedNameAndHidesTheStaleGraphAndSaveAction() {
        val car = CalibrationWizard.Step.Result(PeqFitter.fit(CarTarget.CURVE), "MU-X", target = SpeakerTarget.CAR)
        var step by mutableStateOf(car)
        var saved: String? = null
        composeRule.setContent {
            MusicMateTheme {
                CarCalibrationScreen(step = step, unprocessedMic = true, onStart = {}, onMeasure = {},
                    onSave = { saved = it }, onClose = {}, onTarget = { step = car.copy(pendingTarget = it) })
            }
        }
        composeRule.onNodeWithText("MU-X").performTextReplacement("Driver seat")
        composeRule.onNodeWithText("Show frequency response").performScrollTo().performClick()
        composeRule.onNodeWithText("Predicted").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Room").performScrollTo().performClick()
        composeRule.onNodeWithText("Room").assertIsSelected()
        composeRule.onNodeWithText("Updating Room tuning…").assertIsDisplayed()
        composeRule.onNodeWithText("Predicted").assertDoesNotExist()
        composeRule.onNodeWithText("Save and check").assertDoesNotExist()
        step = car.copy(fit = PeqFitter.fit(SpeakerTarget.ROOM.curve), target = SpeakerTarget.ROOM)
        composeRule.onNodeWithText("Predicted").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Save and check").performClick()
        composeRule.runOnIdle { assertEquals("Driver seat", saved) }
    }

    @Test
    fun narrowReviewKeepsTargetsAndWarningsAccessibleWithTheGraphClosed() {
        val fit = PeqFitter.fit(CarTarget.CURVE, excludedBandsHz = listOf(1_000.0))
        var chosen: SpeakerTarget? = null
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.6f)) {
                MusicMateTheme {
                    Box(Modifier.width(300.dp)) {
                        CarCalibrationScreen(step = CalibrationWizard.Step.Result(fit, "Car stereo", target = SpeakerTarget.CAR),
                            unprocessedMic = false, onStart = {}, onMeasure = {}, onSave = {}, onClose = {}, onTarget = { chosen = it })
                    }
                }
            }
        }
        composeRule.onNodeWithText("Flat").performScrollTo().assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals(SpeakerTarget.FLAT, chosen) }
        composeRule.onNodeWithText("Predicted").assertDoesNotExist()
        composeRule.onNodeWithText("Only one side was heard", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("1000 Hz", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Approximate", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Show frequency response").performScrollTo().performClick()
        composeRule.onNodeWithText("Predicted").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Hide frequency response").performScrollTo().performClick()
        composeRule.onNodeWithText("Predicted").assertDoesNotExist()
        composeRule.onNodeWithText("Save and check").assertIsDisplayed()
    }

    @Test
    fun partialResultExplainsNoiseAndCanBeSaved() {
        val fit = PeqFitter.fit(CarTarget.CURVE, excludedBandsHz = listOf(157.49))
        var saved: String? = null
        composeRule.setContent {
            MusicMateTheme {
                CarCalibrationScreen(
                    step = CalibrationWizard.Step.Result(fit, "Engine on"), unprocessedMic = true,
                    onStart = {}, onMeasure = {}, onSave = { saved = it }, onClose = {}
                )
            }
        }
        composeRule.onNodeWithText("Partial calibration:", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Save and check").assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals("Engine on", saved) }
    }

    @Test
    fun aFailedSaveIsExplainedAndCanBeRetried() {
        val fit = PeqFitter.fit(CarTarget.CURVE)
        var saves = 0
        composeRule.setContent {
            MusicMateTheme {
                CarCalibrationScreen(
                    step = CalibrationWizard.Step.Result(fit, "Car", problem = "The correction could not be saved."),
                    unprocessedMic = true, onStart = {}, onMeasure = {}, onSave = { saves++ }, onClose = {}
                )
            }
        }
        composeRule.onNodeWithText("The correction could not be saved.").assertIsDisplayed()
        composeRule.onNodeWithText("Save and check").assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals(1, saves) }
    }

    @Test
    fun partialVerificationDoesNotClaimAllFrequenciesPassed() {
        val profile = CarProfile(
            id = "test", name = "Car", createdAtMillis = 1, bands = emptyList(), fromHz = 30.0,
            measuredDb = emptyList(), targetDb = emptyList(), predictedDb = emptyList(),
            micSource = "UNPROCESSED", approximate = false, verified = true,
            worstDeviationDb = 1.0, excludedBandsHz = listOf(157.49)
        )
        composeRule.setContent {
            MusicMateTheme {
                CarCalibrationScreen(
                    step = CalibrationWizard.Step.Done(profile), unprocessedMic = true,
                    onStart = {}, onMeasure = {}, onSave = {}, onClose = {}
                )
            }
        }
        composeRule.onNodeWithText("Reliable frequencies passed, within ±3 dB").assertIsDisplayed()
        composeRule.onNodeWithText("Partial calibration:", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Done").assertIsDisplayed()
    }

    @Test
    fun aCheckThatSkippedNoisyFrequenciesDoesNotClaimAllPassed() {
        val profile = CarProfile(
            id = "test", name = "Car", createdAtMillis = 1, bands = emptyList(), fromHz = 30.0,
            measuredDb = emptyList(), targetDb = emptyList(), predictedDb = emptyList(),
            micSource = "UNPROCESSED", approximate = false, verified = true, worstDeviationDb = 1.0
        )
        composeRule.setContent {
            MusicMateTheme {
                CarCalibrationScreen(
                    step = CalibrationWizard.Step.Done(profile, partialCheck = true), unprocessedMic = true,
                    onStart = {}, onMeasure = {}, onSave = {}, onClose = {}
                )
            }
        }
        composeRule.onNodeWithText("Reliable frequencies passed, within ±3 dB").assertIsDisplayed()
    }

    @Test
    fun microphoneProgressShowsBothSidesAndTheQuietTail() {
        val rate = SweepRecorder.RATE
        val total = 29 * rate
        fun at(read: Int) = SweepRecorder.Progress(read, total, stereo = true)
        val progress = MutableStateFlow(at(0))
        composeRule.setContent {
            MusicMateTheme {
                CarCalibrationScreen(
                    step = CalibrationWizard.Step.Position(0, measuring = true), unprocessedMic = true,
                    onStart = {}, onMeasure = {}, onSave = {}, onClose = {},
                    progress = progress
                )
            }
        }
        composeRule.onNodeWithText("Get ready.", substring = true).assertIsDisplayed()
        composeRule.runOnIdle { progress.value = at(3 * rate) }
        composeRule.onNodeWithText("Left sweep · 1 of 2 · 26 s left").assertIsDisplayed()
        composeRule.runOnIdle { progress.value = at(total - 1) }
        composeRule.onNodeWithText("Right sweep · 2 of 2 · 1 s left").assertIsDisplayed()
        composeRule.runOnIdle { progress.value = at(total) }
        composeRule.onNodeWithText("Analysing").assertIsDisplayed()
    }

    @Test
    fun aFailedCheckOffersRetryAndExit() {
        val profile = CarProfile(
            id = "test", name = "Car", createdAtMillis = 1, bands = emptyList(), fromHz = 30.0,
            measuredDb = emptyList(), targetDb = emptyList(), predictedDb = emptyList(),
            micSource = "UNPROCESSED", approximate = false
        )
        val retry = CalibrationWizard.Step.Verifying(profile, PeqFitter.fit(CarTarget.CURVE))
        var checks = 0
        composeRule.setContent {
            MusicMateTheme {
                CarCalibrationScreen(
                    step = CalibrationWizard.Step.Done(profile, retry = retry, checkProblem = "Reconnect the microphone"),
                    unprocessedMic = true, onStart = {}, onMeasure = {}, onSave = {}, onClose = {}, onCheck = { checks++ }
                )
            }
        }
        composeRule.onNodeWithText("Reconnect the microphone").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Only the check will repeat.", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Done").assertIsDisplayed()
        composeRule.onNodeWithText("Check again").assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals(1, checks) }
    }

    @Test
    fun theCheckSweepWaitsForStartAndCanBeSkipped() {
        val fit = PeqFitter.fit(CarTarget.CURVE)
        val profile = CarProfile(
            id = "test", name = "Car", createdAtMillis = 1, bands = emptyList(), fromHz = 30.0,
            measuredDb = emptyList(), targetDb = emptyList(), predictedDb = emptyList(),
            micSource = "UNPROCESSED", approximate = false
        )
        var step by mutableStateOf<CalibrationWizard.Step>(CalibrationWizard.Step.Verifying(profile, fit))
        var checks = 0
        composeRule.setContent {
            MusicMateTheme {
                CarCalibrationScreen(
                    step = step, unprocessedMic = true,
                    onStart = {}, onMeasure = {}, onSave = {}, onClose = {},
                    onCheck = { checks++ }, onSkipCheck = { step = CalibrationWizard.Step.Done(profile, checkSkipped = true) }
                )
            }
        }
        composeRule.onNodeWithText("Check the correction").assertIsDisplayed()
        composeRule.onNodeWithText("Start check").assertIsDisplayed().performClick()
        assertEquals(1, checks)
        composeRule.onNodeWithText("Skip check").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Not checked").assertIsDisplayed()
        composeRule.onAllNodesWithText("Check again").assertCountEquals(0)
        composeRule.onNodeWithText("The check sweep was skipped.", substring = true).assertIsDisplayed()
    }
}
