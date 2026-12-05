package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchAge9073
import com.lifecyclebot.engine.truth.MicroCapHolders9138
import com.lifecyclebot.engine.truth.MicroCapHolders9138.Verdict9138
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9219 — 3 Dec 12:50 on 5.0.9216: 25 launch-age fires, 9 judged, 8 of the 9 refused
 * SAFETY_REFUSED_8136>TOP_HOLDER_CONCENTRATION, the head ARMED on test picks n182 +74.2 % and admitted 0. At a fire's
 * cap a pump.fun curve has sold about 44 % of supply to its first buyers, so the top-10 arm refuses a launch by
 * arithmetic. Pump coins first decided at 2 minutes old or less (owner's exports, 30 Nov-3 Dec, RUN / STOP):
 * top-10 under 35 % 92/205, 35-50 % 25/79, 50 %+ 64/101; largest wallet under 5 % 104/212, 5-10 % 25/45, 10-20 % 7/25.
 */
class Aate9219LaunchFireHoldersTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private val g = PreTradeHardGate

    @Test fun aLaunchFiresHolderAnswerIsItsLargestUnnamedWallet() {
        assertEquals("the upper end of the owner's 5% - 10%", 10.0, g.LAUNCH_SINGLE_HOLDER_FATAL_PCT_9219, 0.0)
        assertNull(g.launchHolderBlock9219(0.0))
        assertNull(g.launchHolderBlock9219(7.5))
        assertNull(g.launchHolderBlock9219(9.99))
        assertEquals("TOP_HOLDER_CONCENTRATION", g.launchHolderBlock9219(10.0))
        assertEquals("TOP_HOLDER_CONCENTRATION", g.launchHolderBlock9219(26.7))
        assertNull("an unread share is not a launch read (launchSingleRead9219 answers null for it)", g.launchHolderBlock9219(Double.NaN))
    }

    @Test fun everyOtherCoinIsJudgedAsBefore() {
        assertEquals("the owner's limit outside a launch fire", 5.0, g.SINGLE_HOLDER_FATAL_PCT_9019, 0.0)
        assertEquals("TOP_HOLDER_CONCENTRATION", g.holderBlock9019(20.0, 7.5))
        assertEquals("TOP_HOLDER_CONCENTRATION", g.holderBlock9019(35.0, Double.NaN))
        assertEquals("TOP_HOLDER_CONCENTRATION", g.holderBlock9019(50.0, 4.9))
        val mint = "Aate9219NoFire11111111111111111111111111111"
        assertFalse("no armed fire on this coin", LaunchAge9073.firing9219(mint, System.currentTimeMillis()))
        assertNull("so it has no launch read", g.launchSingleRead9219(mint, System.currentTimeMillis()))
    }

    @Test fun aFollowedLaunchFireAnswersTheMicroCapTop10Share() {
        assertTrue(MicroCapHolders9138.launchFireAnswers9219(Verdict9138.CONCENTRATED, 4.0))
        assertTrue(MicroCapHolders9138.launchFireAnswers9219(Verdict9138.UNREAD, 9.9))
        assertFalse("thin liquidity still refuses", MicroCapHolders9138.launchFireAnswers9219(Verdict9138.THIN, 4.0))
        assertFalse(MicroCapHolders9138.launchFireAnswers9219(Verdict9138.PASS, 4.0))
        assertFalse(MicroCapHolders9138.launchFireAnswers9219(Verdict9138.NOT_MICRO, 4.0))
        assertFalse("not a followed launch fire", MicroCapHolders9138.launchFireAnswers9219(Verdict9138.CONCENTRATED, null))
        assertFalse("one wallet over the launch limit is not answered", MicroCapHolders9138.launchFireAnswers9219(Verdict9138.CONCENTRATED, 12.0))
    }

    @Test fun theAdmissionTheDoorAndTheRugcheckSubstituteReadTheSameLaunchAnswer() {
        val c = src("engine/PreTradeHardGate.kt")
        assertTrue(c.contains("if (launch9219 != null) return launchHolderBlock9219(launch9219).also { noteLaunchRead9219(it) }"))
        assertTrue(c.contains("return holderBlockFor9020(holderProof8960(ts, ts.safety, nowMs).adversePct, ts.mint)"))
        assertTrue(c.contains("val launch9219 = launchSingleRead9219(ts.mint, now)"))
        assertTrue(c.contains("if (launch9219 != null) pendingProofs.removeAll { it == \"HOLDER_DATA_PENDING\" || it == \"HOLDER_DATA_UNKNOWN\" || it == \"HOLDER_DISTRIBUTION_PENDING\" }"))
        val launchArm = c.indexOf("launchHolderBlock9219(launch9219)?.let { return block(ts, it,")
        // superseded by V5.0.9270 — the arm now also asks the refusing band's per-coin record (holderBinds9270)
        val oldArm = c.indexOf("if (holderBlock9019(top10J9020, single9019) != null && !top10Answered9177 &&")
        assertTrue("a launch fire is answered by its own arm; every other coin reaches the unchanged one", launchArm in 1 until oldArm)
        assertTrue(c.substring(launchArm, oldArm).contains("} else"))
        assertTrue(c.contains("if (holder8522.freshPct == null && launch9219 == null &&"))
        assertTrue(c.contains("launch9219 ?: (holder8522.freshPct ?: -1.0), executableExit8522,"))
        assertTrue("only an ARMED fire inside its served window, read without serving it",
            src("engine/truth/LaunchAge9073.kt").contains("armed && policy != null && (fires[mint]?.let { nowMs - it.atMs in 0L..FIRE_TTL_MS_9073 } == true)"))
        assertTrue(src("engine/truth/MicroCapHolders9138.kt").contains("answeredByLaunchFire9219"))
        assertTrue(src("engine/DiagnosisBrief8438.kt").contains("PreTradeHardGate.launchHoldersLine9219()"))
        assertTrue(g.launchHoldersLine9219().startsWith("launchHolders9219[passed="))
    }

    @Test fun theDataMapCarriesTheChange() {
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 325. A launch fire's holders are read from its own trades (9219)"))
    }
}
