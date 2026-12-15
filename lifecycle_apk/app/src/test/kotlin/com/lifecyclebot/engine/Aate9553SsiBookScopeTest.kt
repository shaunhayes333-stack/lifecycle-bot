package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Lots
import java.math.BigInteger
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class Aate9553SsiBookScopeTest {
    private val pilot = SsiPilotCouncil
    private val response = """{"sizeBias":1.2,"exitPatience":1.3,"laneFocus":["QUALITY"]}"""
    private val tick = System.currentTimeMillis()
    private fun entered(paper: Boolean) {
        RuntimeModeAuthority.publishRuntimeStart(paper, true)
        BotRuntimeController.publishRunning(BotRuntimeController.beginStart(paper, "MEME"), paper)
    }
    @Before fun start() { BotRuntimeController.resetForTests(); pilot.stop(); entered(true) }
    @After fun end() { pilot.stop(); BotRuntimeController.resetForTests(); RuntimeModeAuthority.publishRuntimeStart(true, false) }

    private fun closes(paper: Boolean) = sequenceOf(
        SsiPilotCouncil.Closed9553("paper", "QUALITY", tick, 21.0),
        SsiPilotCouncil.Closed9553("live", "MOONSHOT", tick, -13.0),
        SsiPilotCouncil.Closed9553("paper", "DIP_HUNTER", tick + 1_000L, 20.0),
    )

    @Test fun paperAndLiveConsumeOnlyTheirOwnCanonicalBook() {
        pilot.runOneCycle(::closes, { body ->
            assertTrue(body.contains("MODE=PAPER"))
            assertTrue(body.contains("QUALITY"))
            assertFalse(body.contains("MOONSHOT"))
            assertFalse(body.contains("DIP_HUNTER"))
            response
        }, { tick })
        assertEquals(1.5, pilot.sizeMultiplierForLane("QUALITY", true), 1e-9)
        assertEquals(1.0, pilot.sizeMultiplierForLane("QUALITY", false), 1e-9)
        RuntimeModeAuthority.publishConfig(false, true)
        assertEquals(1.0, pilot.sizeMultiplierForLane("QUALITY", true), 1e-9)
        pilot.runOneCycle(::closes, { body ->
            assertTrue(body.contains("MODE=LIVE"))
            assertTrue(body.contains("MOONSHOT"))
            assertFalse(body.contains("QUALITY"))
            response
        }, { tick })
        assertEquals(1.2, pilot.sizeMultiplierForLane("MOONSHOT", false), 1e-9)
    }

    @Test fun inFlightRoundTripNeverReinstatesAdviceAndEmptyBookNeverAsks() {
        pilot.runOneCycle(::closes, {
            RuntimeModeAuthority.publishConfig(false, true)
            RuntimeModeAuthority.publishConfig(true, true)
            response
        }, { tick })
        assertEquals(1.0, pilot.sizeMultiplierForLane("QUALITY", true), 1e-9)
        pilot.runOneCycle({ emptySequence() }, { error("must not ask on an empty book") }, { tick })
        val scope = SsiPilotCouncil.Scope9553(true, 4, 7)
        assertFalse(pilot.usable9553(scope, scope, true, tick, tick - 1))
        assertFalse(pilot.usable9553(scope, scope, true, tick, tick + 45 * 60_000 + 1))
        assertFalse(pilot.usable9553(scope, scope.copy(generation = 5), true, tick, tick))
    }

    @Test fun stopRacingTheReplyLeavesAdviceNeutral() {
        pilot.runOneCycle(::closes, { pilot.stop(); response }, { tick })
        assertEquals(1.0, pilot.sizeMultiplierForLane("QUALITY", true), 1e-9)
    }

    @Test fun heldPatienceRequiresTheExactLiveOrPaperCanonicalLot() {
        pilot.runOneCycle(::closes, { response }, { tick })
        val lot = Lots.Position("x", "paper", "mint", "TOKEN", "QUALITY", "run", tick, 0.03,
            BigInteger.ONE, BigInteger.ONE, 0.0, 0.0, 0.0, 0.0, 6,
            lifecycle = Lots.Lifecycle.OPEN, lastMutationMs = tick, quarantineReason = "")
        assertEquals(1.3, pilot.exitPatience("mint", "x", true) { lot }, 1e-9)
        assertEquals(1.0, pilot.exitPatience("mint", "x", true) { lot.copy(mode = "live") }, 1e-9)
        assertEquals(1.0, pilot.exitPatience("mint", "y", true) { lot }, 1e-9)
        assertEquals(1.0, pilot.exitPatience("mint", "x", true) { lot.copy(lifecycle = Lots.Lifecycle.CLOSED) }, 1e-9)
    }
}
