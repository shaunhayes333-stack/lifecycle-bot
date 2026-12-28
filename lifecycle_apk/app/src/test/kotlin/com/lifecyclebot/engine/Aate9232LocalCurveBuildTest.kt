package com.lifecyclebot.engine

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9232 — 00:55 report: localPump9117{built=0 refused=0 buyNoRead=0 on=true}: the local pump.fun curve builder was never
 * asked, so curve buys went through Jupiter (BUY p50 15.5 s, call -> send 12.4 s). The doors in front of it required a curve
 * reading under 30 s old; the builder reads the curve itself. A pump.fun curve coin (not graduated, not paired) now goes to
 * the local build, whose own read is filed as the account reading the final-sign check uses.
 */
class Aate9232LocalCurveBuildTest {
    private val ex by lazy { File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText() }

    @Test fun theCurveCoinGoesToTheLocalBuild() {
        assertTrue(ex.contains("private fun localCurveCandidate9231(ts: TokenState): Boolean"))
        assertTrue("the route choice takes it local-first",
            ex.contains("((try { LiquidityOwnership8522.pumpCurveLive9007(ts.mint) } catch (_: Throwable) { false }) || localCurveCandidate9231(ts))"))
        assertTrue("the pump leg admits it on the build's own read",
            ex.contains("val ownRead9231 = curve8522.isBlank() && !localPool9118 && localCurveCandidate9231(ts)"))
        assertTrue("PumpPortal's remote build never sends on it",
            ex.contains("if (ownRead9231 && (local9117 == null || localRoute9118?.pool == true))"))
        assertTrue(ex.contains("BuyRouteSafety8522.pumpCurve(ts.mint, curveSign9231, pumpBuildStarted8522)"))
    }

    @Test fun theBuildsReadIsTheAccountReading() {
        val i = ex.indexOf("curve = curveData?.let { tx.decodeCurve9117(it) }")   // 9574: the read sits inside the not-yet-pooled branch
        val j = ex.indexOf("why = tx.refusal9117(curve, lamports)")
        assertTrue(i in 1 until j)
        val between = ex.substring(i, j)
        assertTrue(between.contains("CurveReserves7951.noteAccount7951(ts.mint, curve.virtualQuote / 1e9, curve.virtualTokens / 1e6, curve.realQuote / 1e9)"))
        assertTrue("a SOL curve as lamports, never Mayhem", between.contains("curve.quoteMint == tx.WSOL_9117 && !curve.complete && !curve.mayhem"))
        // V5.0.9842 (R302) — a paired curve's own read is stored too, converted at its quote's chain rate
        assertTrue(between.contains("com.lifecyclebot.network.QuoteTruth8952.lamportFactor9106(ts.mint)?.let { f ->"))
        assertTrue(between.contains("curve.realQuote / 1e9 * f, converted9106 = true)"))
    }

    @Test fun theDataMapCarriesTheChange() {
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 337. The local curve build reads its own curve (9232)"))
    }
}
