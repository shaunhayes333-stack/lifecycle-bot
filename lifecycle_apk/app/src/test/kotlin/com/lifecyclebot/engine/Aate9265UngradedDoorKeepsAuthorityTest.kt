package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EdgeTruth9248
import com.lifecyclebot.engine.truth.PerCoinTruth9256
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9265 — owner, 5 Dec 10:27: "yes do everything that will fix it". A record door keeps its authority until the coins
 * it refused did better than the admitted coins on their own prints (two SE, n200 each); every early return of a live sell
 * before SELL_START names its wait on the sell leg.
 */
class Aate9265UngradedDoorKeepsAuthorityTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private fun side(n: Int, mean: Double, sd: Double) = EdgeTruth9248.Side9248().also { s ->
        repeat(n) { i -> s.add(mean + if (i % 2 == 0) sd else -sd) } }

    @Test fun aDoorStandsAsideOnlyWhenProvenWrong() {
        assertFalse("ungraded: the door keeps binding", PerCoinTruth9256.provenWrongPure9265(side(63, 20.0, 5.0), side(100, -4.2, 5.0)))
        assertFalse("no grade at all", PerCoinTruth9256.provenWrongPure9265(null, side(300, 0.0, 5.0)))
        assertFalse("refused coins did worse: the door was right", PerCoinTruth9256.provenWrongPure9265(side(300, -8.2, 5.0), side(300, -4.2, 5.0)))
        assertFalse("refused a little better, inside two SE", PerCoinTruth9256.provenWrongPure9265(side(300, -3.4, 30.0), side(300, -4.2, 30.0)))
        assertTrue("refused coins did better by more than two SE", PerCoinTruth9256.provenWrongPure9265(side(300, 2.0, 5.0), side(300, -4.2, 5.0)))
    }

    @Test fun wired() {
        val t = src("engine/truth/PerCoinTruth9256.kt")
        // 9310 owner clarification: a same-mint win is not a prerequisite; only complete identified lane/setup paths may bind.
        assertTrue(t.substringAfter("fun binds9256(").substringBefore("fun asideAt9256(").contains("val binds = context != null && recordReady9310() && recordProof9310.protects(context, nowMs, recordWritten9310)"))
        assertTrue(t.contains("if (provenWrongPure9265(refused, admitted)) return true"))
        assertTrue(t.contains("pooledDiagnosticsOnly{authority=false"))
        val ex = src("engine/Executor.kt")
        for (w in listOf("WAIT_RESERVE_\$reserveResultLive6455", "ABORT_WALLET_ZERO", "ABORT_TRACKER_CLOSED\"", "WAIT_TRACKER_CLOSED_RECONCILE",
                "WAIT_EXISTING_SELL_SIG", "WAIT_FAILURE_HISTORY"))
            assertTrue(w, ex.contains("sellWait9265(ts.mint, \"$w"))
        assertTrue(ex.contains("com.lifecyclebot.engine.truth.ExecTrace9087.mark9115(mint, \"SELL\", why)"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 371. An ungraded record door keeps its authority (9265)"))
    }
}
