package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EdgeTruth9248
import com.lifecyclebot.engine.truth.PerCoinTruth9256
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9270 — owner, 5 Dec 12:58: "cant we be smarter about the blockers? surely we have data to support fluid changes".
 * The lanes' liquidity / cap floors and the holder limit (by band) follow their own per-coin record.
 */
class Aate9270FluidBlockersTest {
    private fun side(n: Int, mean: Double, sd: Double) = EdgeTruth9248.Side9248().also { s ->
        repeat(n) { i -> s.add(mean + if (i % 2 == 0) sd else -sd) } }

    @Test fun theHolderBandOfTheReadingThatRefused() {
        fun b(top10: Double, single: Double) = PerCoinTruth9256.holderBand9270(top10, single, 5.0, if (single.isFinite()) 50.0 else 35.0)
        assertEquals("HOLDER_ONE_WALLET_5_10_9270", b(20.0, 7.0))
        assertEquals("HOLDER_ONE_WALLET_10_20_9270", b(20.0, 12.0))
        assertEquals("HOLDER_ONE_WALLET_20P_9270", b(20.0, 25.0))
        assertEquals("HOLDER_TOP10_35_50_9270", b(40.0, Double.NaN))
        assertEquals("HOLDER_TOP10_50P_9270", b(60.0, 3.0))
        assertNull("nothing refuses", b(30.0, 3.0))
        assertNull(b(45.0, 3.0))
    }

    @Test fun aBlockerFollowsItsOwnRecord() {
        val admitted = side(200, -4.2, 20.0)
        assertFalse("20 %+ wallets did -19.9: it refuses", PerCoinTruth9256.fluidAsidePure9270(side(120, -19.9, 20.0), admitted, 100L))
        assertTrue("5-10 % band doing as well: it stands aside", PerCoinTruth9256.fluidAsidePure9270(side(120, -3.0, 20.0), admitted, 100L))
        assertFalse("under its n it keeps its authority", PerCoinTruth9256.fluidAsidePure9270(side(99, +30.0, 20.0), admitted, 100L))
        assertTrue("a floor at n50", PerCoinTruth9256.fluidAsidePure9270(side(50, -1.0, 20.0), admitted, 50L))
        assertFalse(PerCoinTruth9256.fluidAsidePure9270(null, admitted, 50L))
    }

    @Test fun aTestProcessKeepsTheBlockers() {
        assertTrue(PerCoinTruth9256.holderBinds9270(20.0, 7.0, 5.0, 50.0, "7GCihgDB8fe6KNjn2MYtkzZcRjQy3t9GHdC8uHYmW2hr"))
        assertFalse(PerCoinTruth9256.floorAside9270("NATIVE_LANE_LIQ_BELOW_FLOOR", "7GCihgDB8fe6KNjn2MYtkzZcRjQy3t9GHdC8uHYmW2hr", "MOONSHOT"))
    }

    @Test fun wired() {
        val src = { p: String -> File("src/main/kotlin/com/lifecyclebot/$p").readText() }
        val gate = src("engine/PreTradeHardGate.kt")
        assertTrue(gate.contains("holderBinds9270(top10J9020, single9019, ts.mint)) {   // V5.0.9270"))
        // 9302: the early gate uses the same chain-or-tape single-wallet proof as the final gate.
        assertTrue(gate.contains("val single = singleHolderPct9019(mint)"))
        assertTrue(gate.contains("holderBlock9019(top10, single)?.takeIf { holderBinds9270(top10, single, mint) }"))
        assertTrue(src("engine/BotService.kt").contains("val floor9270 = mint.isNotBlank() && com.lifecyclebot.engine.truth.PerCoinTruth9256.floorAside9270(reason, mint, lane)"))
        assertTrue(src("engine/BotService.kt").contains("grabPick9249 || edge8869 || floor9270 ||"))
        assertTrue(src("engine/SpecialistBrainBridge7542.kt").contains("PerCoinTruth9256.floorAside9270(o.reason, ts.mint, lane, now,"))
        assertTrue(src("engine/SpecialistBrainBridge7542.kt").contains("o.firedSetup8535 ?: \"UNKNOWN\", if (paper) \"PAPER\" else \"LIVE\""))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 376. Fluid blockers: lane floors and the holder limit follow their own record (9270)"))
    }
}
