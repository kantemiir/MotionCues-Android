package app.motioncues

import org.junit.Assert.assertTrue
import org.junit.Test

class BuildInfoTest {
    @Test
    fun versionLabelShowsVersion() {
        assertTrue(BuildInfo.VERSION_LABEL.startsWith("v1."))
    }
}
