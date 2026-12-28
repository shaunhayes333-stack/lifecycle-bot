package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.GreenExitReturn9738
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File

class Aate9738GreenExitReturnTest {
    @Before fun reset() = GreenExitReturn9738.resetForTest9738()

    @Test fun onlyAProfitThatIsNotASafetyExitGoesBack() {
        assertTrue(GreenExitReturn9738.green9738(0.004, 41.0, "PROFIT_LOCK_9499"))
        assertTrue(GreenExitReturn9738.green9738(0.001, 12.4, "TRAILING_STOP"))
        assertFalse("a loss keeps its cooldown", GreenExitReturn9738.green9738(-0.002, -9.0, "STOP_LOSS"))
        assertFalse("a scratch is not a profit", GreenExitReturn9738.green9738(0.0, 0.0, "TIME_EXIT"))
        assertFalse("price up but SOL down after costs", GreenExitReturn9738.green9738(-0.0001, 1.5, "TAKE_PROFIT"))
        assertFalse(GreenExitReturn9738.green9738(Double.NaN, 20.0, "TAKE_PROFIT"))
        for (r in listOf("RUG_SAFETY", "LIQUIDITY_COLLAPSE", "HONEYPOT_EXIT", "RAPID_CATASTROPHE_STOP", "HARD_FLOOR", "GHOST_REAP_ZERO_BALANCE", "NO_ROUTE_QUARANTINE"))
            assertFalse(r, GreenExitReturn9738.green9738(0.01, 30.0, r))
    }

    @Test fun aGreenCloseIsClaimedOnceAndLiveAndPaperStayApart() {
        GreenExitReturn9738.noteClose9738("mintA", "live", 0.01, 30.0, "PROFIT_LOCK")
        assertTrue(GreenExitReturn9738.lastCloseGreen9738("mintA", "LIVE"))
        assertFalse("paper never inherits a live close", GreenExitReturn9738.lastCloseGreen9738("mintA", "paper"))
        assertFalse(GreenExitReturn9738.claimReturn9738("mintA", "paper"))
        assertTrue(GreenExitReturn9738.claimReturn9738("mintA", "live"))
        assertFalse("once per close", GreenExitReturn9738.claimReturn9738("mintA", "live"))
        assertTrue("the post-close skip stays off for it", GreenExitReturn9738.lastCloseGreen9738("mintA", "live"))
    }

    @Test fun aLaterLossOnTheSameCoinRestoresTheCooldown() {
        GreenExitReturn9738.noteClose9738("mintB", "live", 0.01, 30.0, "PROFIT_LOCK")
        GreenExitReturn9738.noteClose9738("mintB", "live", -0.01, -12.0, "STOP_LOSS")
        assertFalse(GreenExitReturn9738.lastCloseGreen9738("mintB", "live"))
        assertFalse(GreenExitReturn9738.claimReturn9738("mintB", "live"))
        GreenExitReturn9738.noteClose9738("mintB", "live", 0.02, 55.0, "TAKE_PROFIT")
        assertTrue("a new green close is a new return", GreenExitReturn9738.claimReturn9738("mintB", "live"))
    }

    @Test fun theRowMovesThroughTheExistingProbationLaneAndSafetyStillRefuses() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "src/main/kotlin").isDirectory || File(it, "app/src/main/kotlin").isDirectory }
        val base = if (File(root, "src/main/kotlin").isDirectory) root else File(root, "app")
        val bot = File(base, "src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val body = bot.substringAfter("private fun returnGreenToProbation9738(").substringBefore("private fun dropBanned9726(")
        assertTrue(body.contains("""GlobalTradeRegistry.demoteWatchlistToProbation(mint, "SOLD_GREEN_9738""""))
        for (guard in listOf("BannedTokens.isBanned(mint)", "QuarantineStore.isQuarantined(mint)", "TokenBlacklist.isBlocked(mint)",
            "ts.safety.isBlocked", "ts.position.isOpen", "GlobalTradeRegistry.isMintHeldAnywhere(mint)")) assertTrue(guard, body.contains(guard))
        assertTrue("a fresh price only, never an old one", body.contains("now - ts.lastPriceUpdate in 0L..15_000L"))
        val bus = File(base, "src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalFinalizedTradeBus6464.kt").readText()
        assertTrue(bus.contains("if (prev == null) try { GreenExitReturn9738.noteClose9738(env.mint, env.mode, env.realizedPnlSol, env.realizedReturnPct, env.exitReason, accounting9865) }"))
    }
}
