package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EntryEconomics8329
import com.lifecyclebot.network.PumpLocalProof9117
import com.lifecyclebot.network.PumpLocalTx9117
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9210 — the owner's 3 Dec 03:08 report (5.0.9207, 10.4 min live): localPump9117 built=1 simClean=1 sent=1 chainOk=0
 * chainFailed=0, no PUMP_LOCAL landing row, and AYqrdN (a graduated pump.fun coin an armed launch fire was admitted and
 * allowed on) ending BUY_TERMINAL_PRE_BROADCAST_ECONOMICS on the quoted route. The final check in front of a local buy's
 * broadcast read the bonding curve's stored reserves, which a graduated coin does not have, and "sent" was counted before
 * that check. A buy built here is now priced on its own guaranteed minimum out, "sent" is counted at the broadcast, and a
 * build stopped between its simulation and its broadcast names the reason.
 */
class Aate9210LocalBuyFinalCheckTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun theFloorIsWhatTheBuildGuaranteesAndTheExpectedPriceIsItsShare() {
        assertEquals(6, PumpLocalTx9117.TOKEN_DECIMALS_9210)
        // 0.05 SOL at $80 for at least 1,000 tokens (six decimals): $0.004 a token at the worst fill
        assertEquals(0.004, EntryEconomics8329.quotePxUsd8329(0.05, 1_000_000_000L, PumpLocalTx9117.TOKEN_DECIMALS_9210, 80.0), 1e-12)
        assertEquals(0.95, EntryEconomics8329.localSpotShare9210(5), 1e-12)
        assertEquals("the builds floor the slippage at 1 %", 0.99, EntryEconomics8329.localSpotShare9210(0), 1e-12)
        assertEquals(0.01, EntryEconomics8329.localSpotShare9210(150), 1e-12)
    }

    @Test fun aBuildStoppedBeforeItsBroadcastNamesTheReason() {
        val p = PumpLocalProof9117
        p.resetForTest9117()
        try {
            assertTrue(p.statusLine9206(), p.statusLine9206().contains("buyStoppedBeforeSend9210{-}"))
            p.noteBuyStop9210("ENTRY_EXECUTABLE_NET_NONPOSITIVE_8521"); p.noteBuyStop9210("ENTRY_EXECUTABLE_NET_NONPOSITIVE_8521")
            p.noteBuyStop9210("ENTRY_CHASE_DECISION_STALE_MOONSHOT")
            assertTrue(p.statusLine9206(), p.statusLine9206().contains(
                "buyStoppedBeforeSend9210{ENTRY_EXECUTABLE_NET_NONPOSITIVE_8521=2,ENTRY_CHASE_DECISION_STALE_MOONSHOT=1}"))
        } finally { p.resetForTest9117() }
        assertTrue(p.statusLine9206().contains("buyStoppedBeforeSend9210{-}"))
    }

    @Test fun wired() {
        val ex = src("engine/Executor.kt")
        val start = ex.indexOf("private fun tryPumpPortalBuy(")
        val env = ex.indexOf("val pumpEnv7311", start)
        val local = ex.indexOf("EntryEconomics8329.localFinalRefusal9210(", env)
        val curve = ex.indexOf("EntryEconomics8329.pumpFinalRefusal8521(", env)
        val safety = ex.indexOf("\"PUMP_CURVE_FINAL_SIGN\")", env)
        val sent = ex.indexOf("if (localSent9127) com.lifecyclebot.network.PumpLocalProof9117.inc9117(\"sent\")", env)
        val sign = ex.indexOf("wallet.signSendAndConfirm(", sent)
        assertTrue("a local build takes its own final check; the curve check stays for PumpPortal's build", local in (env + 1) until curve)
        assertTrue("counted after every final door, at the broadcast", safety in (curve + 1) until sent && sign > sent)
        assertEquals("a buy's sent is counted in one place", 1, Regex("inc9117\\(\"sent\"\\)").findAll(ex.substring(start)).count())
        assertTrue("no longer counted when the simulation clears", !ex.contains("inc9117(\"sent\")\n                localSent9127 = true"))
        assertTrue(ex.contains("else if (localSent9127 && (localRoute9118?.minOutRaw ?: 0L) > 0L)"))
        assertTrue(ex.contains("slipPct), curveKey, false, minOut)"))
        assertTrue(ex.contains("last is com.lifecyclebot.network.PumpRoute9118.Hop9118.Pool, minOut)"))
        assertEquals("both final doors name a local build's stop", 2, Regex("if \\(localSent9127\\) com\\.lifecyclebot\\.network\\.PumpLocalProof9117\\.noteBuyStop9210\\(").findAll(ex).count())
        val e = src("engine/truth/EntryEconomics8329.kt").substringAfter("fun localFinalRefusal9210(").substringBefore("internal fun localSpotShare9210(")
        assertTrue("priced on the build's own minimum out", e.contains("quotePxUsd8329(sizeSol, minOutRaw,"))
        assertTrue("the same chase rule, then the same net rule", e.indexOf("preBroadcastRefusal8329(") in 0 until e.indexOf("executableNetRefusal8521("))
        assertTrue("no curve store and no PumpPortal fee", !e.contains("activeExitObservation") && !e.contains("PUMPPORTAL_FEE_PCT_PER_SIDE_8151"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 316. A buy built here is priced on what it read (9210)"))
    }
}
