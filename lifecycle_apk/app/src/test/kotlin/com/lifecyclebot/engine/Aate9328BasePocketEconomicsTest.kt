package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.BasePocket8904
import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.engine.truth.ReadyPocket9161
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

/** V5.0.9328 — a coin at its base is priced by the FULL-proven base pocket, not by the small move a base has by definition. */
class Aate9328BasePocketEconomicsTest {
    private val base = CandidateAdmission8136.Evidence8136(BasePocket8904.KIND_8904, "BASE", 200, 38.6, 5.6)

    @Test fun theBasePocketsBoundAnswersAWeakerMove() {
        val lower = base.lowerPct
        assertTrue(lower > 0.0)
        assertEquals(lower + 6.4, CandidateAdmission8136.pocketGross9177(base, 4.3, 6.4)!!, 1e-9)
    }

    @Test fun aStrongerMoveAMissingMoveAndAnUnprovenBoundStand() {
        assertNull(CandidateAdmission8136.pocketGross9177(base, 90.0, 6.4))
        assertNull("a missing move is the 8965 fallback's", CandidateAdmission8136.pocketGross9177(base, Double.NaN, 6.4))
        assertNull(CandidateAdmission8136.pocketGross9177(base, 4.3, Double.NaN))
        assertNull("a bound at or below zero answers nothing", CandidateAdmission8136.pocketGross9177(base.copy(meanPct = 1.0), 0.5, 6.4))
    }

    @Test fun onlyTheMeasuredAndTheBasePocketAnswer() {
        assertNull(CandidateAdmission8136.pocketGross9177(base.copy(kind = "LANE_POCKET_8934"), 4.3, 6.4))
        assertTrue(CandidateAdmission8136.pocketGross9177(base.copy(kind = ReadyPocket9161.KIND_9161), 4.3, 6.4) != null)
    }

    @Test fun onlyAFullProofServesBaseEvidenceAndTheShadowReadDoesNotCountAnAnswer() {
        val pocket = File("src/main/kotlin/com/lifecyclebot/engine/truth/BasePocket8904.kt").readText()
        assertTrue(pocket.contains("!= ProofBar8947.FULL_8947) null"))
        val adm = File("src/main/kotlin/com/lifecyclebot/engine/truth/CandidateAdmission8136.kt").readText()
        val shadow = adm.indexOf("shadowGrossFromBasePocket9328")
        assertTrue(shadow > 0 && shadow < adm.indexOf("// 4. execution economics"))
        assertFalse(adm.contains("BasePocket8904.noteEconomicsAnswered9328(c.lane, quiet = !c.live)"))
        assertTrue("read past the live shortfall", adm.contains("val market8723 = LiveAdmissionProof8290.shift8290(c.marketCell8723, c.liveShortfall8290)?.takeIf { supported8136(it, c.costPct) }"))
    }
}
