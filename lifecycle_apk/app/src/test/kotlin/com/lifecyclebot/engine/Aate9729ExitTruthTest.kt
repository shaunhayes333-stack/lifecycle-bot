package com.lifecyclebot.engine

import com.lifecyclebot.network.PumpLocalProof9117
import com.lifecyclebot.network.SignedTxLedger8085
import java.io.File
import org.junit.Assert.*
import org.junit.Test

/** V5.0.9729 — the sells of 25 Dec that waited on a mistake of our own. */
class Aate9729ExitTruthTest {
    @org.junit.After fun back() = SignedTxLedger8085.resetForTest()
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun theChainsDecimalPriceMissIsThePriceNotTheBuild() {
        val chain = "Transaction failed on-chain: {\"InstructionError\":[3,{\"Custom\":6003}]} (sig=x)"
        assertTrue(PumpLocalProof9117.marketMiss9206(chain, amm = false))
        assertTrue(PumpLocalProof9117.marketMiss9206(chain.replace("6003", "6042"), amm = false))
        assertTrue(PumpLocalProof9117.marketMiss9206(chain.replace("6003", "6004"), amm = true))
        assertFalse("on the curve 6004 is a wrong build", PumpLocalProof9117.marketMiss9206(chain.replace("6003", "6004"), amm = false))
        assertFalse(PumpLocalProof9117.marketMiss9206(chain.replace("6003", "1"), amm = true))
        assertTrue("the simulator's form still counts", PumpLocalProof9117.marketMiss9206("custom program error: 0x1773", amm = false))
    }

    @Test fun anEmptyBalanceIsNotABrokenBuild() {
        assertTrue(PumpLocalProof9117.balanceMiss9729("Transaction failed on-chain: {\"InstructionError\":[3,{\"Custom\":1}]}"))
        assertTrue(PumpLocalProof9117.balanceMiss9729("custom program error: 0x1"))
        for (e in listOf(null, "", "custom program error: 0x1772", "{\"Custom\":6001}", "{\"Custom\":17}", "AccountNotInitialized")) assertFalse("$e", PumpLocalProof9117.balanceMiss9729(e))
    }

    @Test fun aMovedPriceOffersTheDirectRouteAgainAtOnceAndAWrongBuildWaits() {
        val now = 1_798_000_000_000L
        val a = "A".repeat(39) + "pump"; val b = "B".repeat(39) + "pump"; val c = "C".repeat(39) + "pump"
        PumpLocalProof9117.noteSellError9729(a, "{\"Custom\":6003}", amm = false, nowMs = now)
        PumpLocalProof9117.noteSellError9729(b, "{\"Custom\":3012}", amm = false, nowMs = now)
        PumpLocalProof9117.noteSellError9729(c, "{\"Custom\":1}", amm = false, nowMs = now)
        val after = now + PumpLocalProof9117.SELL_UNANSWERED_MS_9729
        if (PumpLocalProof9117.enabled9117()) {
            assertTrue(PumpLocalProof9117.sellEligible9206(a, after)); assertFalse(PumpLocalProof9117.sellEligible9206(a, after - 1))
            assertTrue(PumpLocalProof9117.sellEligible9206(c, after))
        }
        assertFalse(PumpLocalProof9117.sellEligible9206(b, after))
        assertFalse(PumpLocalProof9117.sellEligible9206(b, now + PumpLocalProof9117.SELL_RETRY_MS_9206 - 1))
    }

    @Test fun aProvenDeadSellIsNotStillLanding() {
        val m = "deadsell9729mint"; val n = System.nanoTime()
        fun row(sig: String, st: SignedTxLedger8085.State) {
            SignedTxLedger8085.record(sig, "x", "bh", SignedTxLedger8085.Intent(m, "SELL", 10L, route = "T"))
            SignedTxLedger8085.transition(sig, st)
        }
        assertFalse("nothing known proves nothing", SignedTxLedger8085.sellDead9729(m, "never-$n"))
        assertFalse(SignedTxLedger8085.sellDead9729(m, null)); assertFalse(SignedTxLedger8085.sellDead9729(m, ""))
        row("a-$n", SignedTxLedger8085.State.EXPIRED_PROVEN); assertTrue(SignedTxLedger8085.sellDead9729(m, "a-$n"))
        row("b-$n", SignedTxLedger8085.State.CONFIRMED); assertFalse("a landed sell is not dead", SignedTxLedger8085.sellDead9729(m, "b-$n"))
        row("c-$n", SignedTxLedger8085.State.ACCEPTED)
        assertFalse(SignedTxLedger8085.sellDead9729(m, "c-$n")); assertFalse("another sell of the coin is open", SignedTxLedger8085.sellDead9729(m, "a-$n"))
        SignedTxLedger8085.transition("c-$n", SignedTxLedger8085.State.FAILED_ON_CHAIN, "{\"Custom\":6003}")
        assertTrue(SignedTxLedger8085.sellDead9729(m, "c-$n")); assertTrue(SignedTxLedger8085.sellDead9729(m, "a-$n"))
    }

    @Test fun theAttemptsEndAndTheNextReservationBothAskTheLedger() {
        assertTrue(src("engine/Executor.kt").contains("!com.lifecyclebot.network.SignedTxLedger8085.sellDead9729(ts.mint, job.signature) && job.status"))
        val p = src("engine/truth/PositionStateLedger6454.kt")
        assertTrue(p.contains("com.lifecyclebot.network.SignedTxLedger8085.sellDead9729(mint, job.signature)"))
        assertTrue(p.contains("val dead = deadTx9729 || job != null && ("))
        val t = src("network/PumpSwapTape8307.kt")
        assertTrue(t.contains("if (provenMints8801.add(mint)) HeldTape9726.poolProven9729(mint)"))
        assertTrue(t.contains("if (canonical9105.putIfAbsent(base, pool to quote) == null) HeldTape9726.poolProven9729(base)"))
    }
}
