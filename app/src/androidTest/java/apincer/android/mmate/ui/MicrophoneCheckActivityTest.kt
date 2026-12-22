package apincer.android.mmate.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.regex.Pattern

class MicrophoneCheckActivityTest {
    /** Only the emulator may accept the system's one-time mic prompt. A muted emulator returns zeros. */
    @Test fun previewRequestsOnlyTheMicAndStopsWhenLeavingTheScreen() {
        assumeTrue(Build.HARDWARE == "ranchu")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
        val context = instrumentation.targetContext
        ActivityScenario.launch(CarCalibrationActivity::class.java).use { screen ->
            val check = By.text("Check microphone")
            val needsPermission = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
            device.wait(Until.findObject(check), 10_000).click()
            if (needsPermission) {
                val once = By.res(Pattern.compile(".*:id/permission_allow_one_time_button"))
                device.wait(Until.findObject(once), 10_000).click()
            }
            val outcome = By.text(Pattern.compile("Ready to measure|Background noise detected|Microphone unavailable"))
            assertTrue(device.wait(Until.hasObject(outcome), 10_000))
            screen.moveToState(Lifecycle.State.CREATED)
            screen.moveToState(Lifecycle.State.RESUMED)
            assertTrue(device.wait(Until.hasObject(check), 5_000))
        }
    }
}
