package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CapitalDrawdown7948
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** V5.0.9730 — a withdrawal confirmed before a restart is still a withdrawal after it, not a trading loss. */
class Aate9730FlowsSurviveRestartTest {

    @Test fun noFutureMovementCanReconcileAnEarlierSnapshot() {
        val at = 3_900_000_000_000L
        val c = CapitalDrawdown7948
        c.restoreFlows9730(c.encodeFlows9730(listOf(at to -0.0663, at+1 to -0.032)),
            c.encodeFlows9730(listOf(at+1 to 0.0587)))
        assertEquals(-0.0663, c.flowsSince8136(at, at), 1e-12)
        assertEquals(0.0, c.inflowsSeenSince9730(at, at), 0.0)
        assertEquals(0.0587, c.inflowsSeenSince9730(at, at+1), 1e-12)
    }

    @Test fun `a saved withdrawal is counted once in the day it was made`() {
        val dayStart = 4_100_000_000_000L
        val saved = CapitalDrawdown7948.encodeFlows9730(listOf(dayStart + 5_000L to -0.0663, dayStart - 5_000L to -0.01))
        val before = CapitalDrawdown7948.flowsSince8136(dayStart)
        CapitalDrawdown7948.restoreFlows9730(saved, null)
        CapitalDrawdown7948.restoreFlows9730(saved, null)
        assertEquals(before - 0.0663, CapitalDrawdown7948.flowsSince8136(dayStart), 1e-12)
    }

    @Test fun `money that arrived is shown apart and never counted as a flow`() {
        val at = 4_200_000_000_000L
        CapitalDrawdown7948.restoreFlows9730(null, CapitalDrawdown7948.encodeFlows9730(listOf(at to 0.12)))
        assertEquals(0.12, CapitalDrawdown7948.inflowsSeenSince9730(at), 1e-12)
        assertEquals(0.0, CapitalDrawdown7948.flowsSince8136(at), 1e-12)
    }

    @Test fun `a damaged save is skipped, not read as zero`() {
        assertEquals(listOf(7L to -0.5), CapitalDrawdown7948.decodeFlows9730("x,1;7,-0.5;8,NaN;9;-1,2;"))
        assertTrue(CapitalDrawdown7948.decodeFlows9730(null).isEmpty())
    }

    @Test fun `a largest wallet of nothing beside ten that hold a share is printed as unread`() {
        val r = com.lifecyclebot.engine.truth.GateRead9577.safety9577("TOP_HOLDER_CONCENTRATION", 57.2, "RPC_TOP10", 25_000L, 0.0)
        assertTrue(r, r.endsWith("oneWallet=unread"))
        assertTrue(com.lifecyclebot.engine.truth.GateRead9577.safety9577("TOP_HOLDER_CONCENTRATION", 57.2, "RPC_TOP10", 25_000L, 9.4).endsWith("oneWallet=9.4%"))
    }
}
