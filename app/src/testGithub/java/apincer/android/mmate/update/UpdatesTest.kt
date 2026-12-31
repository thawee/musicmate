package apincer.android.mmate.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatesTest {
    private val sha = "eca19c61deb106af40f62ae5b98254bb3495b8ffd85c4b078a3aa640e907ebe6"
    private val valid = "versionCode=180\ntag=v3.41.0\nsize=48429548\nsha256=$sha\n"

    @Test
    fun readsWhatTheReleaseWorkflowWrites() {
        val release = parseRelease(valid)
        assertEquals(Release(180, "v3.41.0", 48429548, sha), release)
        assertEquals("3.41.0", release?.name)
    }

    @Test
    fun refusesAnythingMissingOrMalformed() {
        for (name in listOf("versionCode", "tag", "size", "sha256")) {
            assertNull(name, parseRelease(valid.lines().filterNot { it.startsWith("$name=") }.joinToString("\n")))
        }
        assertNull(parseRelease(valid.replace("180", "-1")))
        assertNull(parseRelease(valid.replace("48429548", "99999999999")))
        assertNull(parseRelease(valid.replace(sha, sha.drop(1))))
        assertNull(parseRelease("<html>Not Found</html>"))
    }

    @Test
    fun refusesATagThatWouldChangeTheDownloadAddress() {
        for (tag in listOf("v1/../../evil", "v1?x=1", "v1#x", "../v1", "v1%2F..")) {
            assertNull(tag, parseRelease(valid.replace("v3.41.0", tag)))
        }
    }

    @Test
    fun checksOnceADayAndRecoversFromAWrongClock() {
        val day = 24 * 3_600_000L
        assertFalse(updateCheckDue(day * 10, day * 10 + day - 1))
        assertTrue(updateCheckDue(day * 10, day * 11))
        assertTrue(updateCheckDue(day * 400, day * 10))
    }
}
