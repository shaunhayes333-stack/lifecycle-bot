package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9361 — decision-identical allocation cuts on the per-coin pass (5.0.9352: allocMeter9261 NATIVE_CORE 5,711 KB/pass,
 * which is the election sheet and lane election, not the CORE executor). Every verdict and cache key is unchanged.
 */
class Aate9361DecisionPathAllocationTest {
    private fun bucket(p: Double): Long = if (!p.isFinite() || p <= 0.0) 0L else try { (kotlin.math.ln(p) * 10_000.0).toLong() } catch (_: Throwable) { p.toBits() }

    /** The 7476 fingerprint as it was written: a list of the same thirteen values, hashed. */
    private fun old(ts: TokenState): Int = listOf(
        ts.mint, ts.history.size, bucket(ts.lastPrice), ts.lastV3Score, ts.lastV3Confidence, ts.lastBuyPressurePct.toInt(),
        ts.lastSellPressurePct.toInt(), ts.lastLiquidityUsd.toInt(), ts.lastMcap.toInt(), ts.source,
        SpecialistMarketInputs8522.riskFingerprint8522(ts), RuntimeModeAuthority.isPaper(),
        com.lifecyclebot.engine.truth.FeatureRevision8283.revision8283(ts.mint),
    ).hashCode()

    @Test fun theFingerprintIsTheSameNumber() {
        val ts = TokenState(mint = "Fp9361aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaapump", symbol = "FP")
        assertEquals(old(ts), ToolkitSignalSheet.marketFingerprint(ts))
        ts.lastPrice = 0.0000123; ts.lastLiquidityUsd = 4_321.9; ts.lastMcap = 18_000.4; ts.lastBuyPressurePct = 61.7
        assertEquals(old(ts), ToolkitSignalSheet.marketFingerprint(ts))
    }

    @Test fun theRegexKeyIsUnchanged() {
        assertEquals("TOP_HOLDER_CONCENTRATION", OwnershipChain8364.reasonKey8364("top-holder concentration: 12%"))
        assertEquals("UNNAMED", OwnershipChain8364.reasonKey8364(null))
    }

    @Test fun theSourceCarriesTheCuts() {
        val b = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(b.contains("up in ROLE_LANES_9361 && (up !in TREASURY_ROLE_LANES_9361 || treasuryRoleOk7389) && up in executableLanes7863 &&"))
        // superseded by V5.0.9365 — one stage mark (Aate8418 pins the election line)
        assertTrue(b.contains("cycleMark9238(\"LANE_ELECTION_9361\")"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/LoadTelemetry8169.kt").readText().contains("inline fun timedLaneGate8169("))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9361. The per-coin pass stops allocating what it throws away"))
    }
}
