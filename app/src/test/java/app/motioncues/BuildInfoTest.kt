package app.motioncues

import org.junit.Assert.assertTrue
import org.junit.Test

class BuildInfoTest {
    @Test
    fun versionLabelMentionsStage() {
        assertTrue(BuildInfo.VERSION_LABEL.contains("stage 0"))
    }
}
