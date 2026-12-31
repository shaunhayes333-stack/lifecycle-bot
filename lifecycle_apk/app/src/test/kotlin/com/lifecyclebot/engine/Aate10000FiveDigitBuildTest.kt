package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.engine.truth.FdgGate8365
import org.junit.Assert.*
import org.junit.Test

/** V5.0.10000 (R413) — the build number crosses to five digits: the phone still takes the update, and a five-digit tag is one tag. */
class Aate10000FiveDigitBuildTest {
    private fun read(p: String) = java.io.File(p).readText()

    @Test fun thePhoneStillTakesTheUpdate() {
        val gradle = read("build.gradle.kts")
        assertTrue(gradle.contains("val finalVersionCode = baseVersionCode + ciBuildNumber"))
        assertTrue(gradle.contains("Regex(\"^5\\\\.0\\\\.(\\\\d+)$\")"))
        val build = read("../../AATE_VERSION").trim()
        val n = Regex("^5\\.0\\.(\\d+)$").matchEntire(build)!!.groupValues[1].toInt()
        assertTrue("versionCode ${500 + n} must rise past 5.0.9999's 10499", 500 + n > 10499)
        assertTrue(read("../../.github/workflows/build.yml").contains("^5[.]0[.]([0-9]+)\$"))
    }

    @Test fun aFiveDigitTagIsOneTag() {
        assertEquals("FOO_10002", FdgGate8365.gateKey8392("FOO_10002_MOONSHOT_X"))
        assertEquals("FOO_9999", FdgGate8365.gateKey8392("FOO_9999_MOONSHOT_X"))
        assertEquals("ADMISSION8136_NET_EDGE_10001", FdgGate8365.gateKey8392("CANDIDATE_ADMISSION_8136_NET_EDGE_10001_CORE"))
        assertEquals("S|REFUSE:PLAYBOOK_SETUP_LOSING_10003", CandidateAdmission8136.ledgerKey8136("S", CandidateAdmission8136.Terminal8136.REFUSE, "PLAYBOOK_SETUP_LOSING_10003_MOONSHOT_X"))
        assertEquals("S|REFUSE:PLAYBOOK_SETUP_LOSING_7907", CandidateAdmission8136.ledgerKey8136("S", CandidateAdmission8136.Terminal8136.REFUSE, "PLAYBOOK_SETUP_LOSING_7907_MOONSHOT_X"))
        assertEquals("CHART_WAIT_10003".length, Rx9764.tagEndingFrom("CHART_WAIT_10003", 11))
        assertEquals("CHART_WAIT_9607".length, Rx9764.tagEndingFrom("CHART_WAIT_9607_X", 11))
    }
}
