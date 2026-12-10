package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PumpFunCoin9032
import com.lifecyclebot.engine.truth.PumpLpStamps9380
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9380 — a stored refusal that names only the LP lock question is lifted for a coin proven pump.fun-made (not Mayhem);
 * any refusal naming another finding stands; a graduated coin's own pool proves its origin.
 */
class Aate9380PumpLpRefusalsLiftTest {
    private val pumpMint = "7GCihgDB8fe6KNjn2MYtkzZcRjQy3t9GHdC8uHYmpump"
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/engine/$p").readText()

    @Test fun onlyLpFindingsAreLiftable() {
        assertTrue(PumpLpStamps9380.lpOnly9380("INTAKE_SAFETY_HARD_REJECT_4199:LP only 0% locked — EXTREME RUG RISK, devs can pull liquidity instantly"))
        assertTrue(PumpLpStamps9380.lpOnly9380("Safety: LP only 41% locked — needs ≥70% locked for live buy"))
        assertTrue(PumpLpStamps9380.lpOnly9380("Safety: LP unlocked with low liquidity/holder/provider risk — live rug overlay block"))
        assertTrue(PumpLpStamps9380.lpOnly9380("INTAKE_SAFETY_HARD_REJECT_4199:LP only 3% locked — EXTREME RUG RISK|LP unlocked with low liquidity/holder/provider risk — live"))
        assertFalse("another finding keeps it", PumpLpStamps9380.lpOnly9380("INTAKE_SAFETY_HARD_REJECT_4199:LP only 3% locked — EXTREME RUG RISK|Top holder owns 41%"))
        assertFalse(PumpLpStamps9380.lpOnly9380("Safety: Mint authority active"))
        assertFalse(PumpLpStamps9380.lpOnly9380("CONFIRMED_RUG_COLLAPSE: price -96%"))
        assertFalse(PumpLpStamps9380.lpOnly9380("LP 0% locked / unlocked liquidity"))
        assertFalse("a cut-off second finding keeps it", PumpLpStamps9380.lpOnly9380("Safety: LP only 3% locked|LP only 1"))
        assertFalse(PumpLpStamps9380.lpOnly9380(""))
        assertFalse(PumpLpStamps9380.liftable9380("Safety: LP only 0% locked", proven = false))
        assertTrue(PumpLpStamps9380.liftable9380("Safety: LP only 0% locked", proven = true))
    }

    @Test fun aProvenPumpCoinIsLiftedAnUnprovenOneIsNot() {
        PumpFunCoin9032.resetForTest9032()
        assertFalse(PumpLpStamps9380.lift9380("So11111111111111111111111111111111111111112", "Safety: LP only 0% locked", "STAMP"))
        PumpFunCoin9032.rememberForTest9032(pumpMint)
        assertTrue(PumpLpStamps9380.lift9380(pumpMint, "Safety: LP only 0% locked — EXTREME RUG RISK", "STAMP"))
        assertFalse(PumpLpStamps9380.lift9380(pumpMint, "Safety: Top holder owns 41%", "STAMP"))
        PumpFunCoin9032.resetForTest9032()
    }

    @Test fun everyRefusalStoreAndTheBuyDoorAreWired() {
        assertTrue(src("ScannerHardRejectStore.kt").contains("PumpLpStamps9380.lift9380(mint, r.reason, \"STAMP\")"))
        assertTrue(src("BannedTokens.kt").contains("PumpLpStamps9380.lift9380(mint, reason, \"BAN\")) { unban(mint); return false }"))
        assertTrue(src("TokenBlacklist.kt").contains("PumpLpStamps9380.lift9380(mint, reason, \"BLOCK\")) { unblock(mint); return false }"))
        val own = src("LiquidityOwnership8522.kt")
        assertTrue(own.indexOf("PumpLpStamps9380.ownPool9380(mint9032, selectedPoolAddress)") in 1 until own.indexOf("PumpFunCoin9032.lpByConstruction9032(mint9032, nowMs)"))
        assertTrue(src("TokenSafetyChecker.kt").contains("PumpLpStamps9380.ownPool9380(mint, selectedPoolAddress8522)"))
        assertTrue(src("DiagnosisBrief8438.kt").contains("PumpLpStamps9380.statusLine9380()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9380."))
    }
}
