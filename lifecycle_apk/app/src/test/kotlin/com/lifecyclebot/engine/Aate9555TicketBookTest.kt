package com.lifecyclebot.engine

import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class Aate9555TicketBookTest {
    private val t = TicketExec8304
    private val mint = "So11111111111111111111111111111111111111112"
    private fun id(ticket: Int, mode: String = "LIVE") = "4:$mode:$mint:BUY:MOONSHOT:706:$ticket"
    @Before fun start() { t.resetForTests8304(); RuntimeModeAuthority.publishConfig(false, false) }
    @After fun end() { t.resetForTests8304(); RuntimeModeAuthority.publishConfig(true, false) }

    @Test fun lateLiveExecutionFinishesOnlyTheSealedLiveAttemptAfterModeSwitch() {
        t.onStage8304("MOONSHOT", "TICKET", id(1), 100L)
        RuntimeModeAuthority.publishConfig(true, false)
        t.onStage8304("MOONSHOT", "EXEC", id(2), 110L)
        t.onStage8304("QUALITY", "EXEC", id(1), 111L)
        t.onStage8304("MOONSHOT", "TICKET", id(1, "PAPER"), 112L)
        t.onStage8304("MOONSHOT", "EXEC", id(1), 113L)
        t.onStage8304("MOONSHOT", "EXEC", id(1), 114L)
        assertTrue(t.lineForBook9555("MOONSHOT","LIVE")!!.contains("tickets=1 exec=1 droppedAfterTicket=0 inFlight=0"))
        assertTrue(t.lineForBook9555("MOONSHOT","PAPER")!!.contains("tickets=1 exec=0 droppedAfterTicket=0 inFlight=1"))
        assertNull(t.lineForBook9555("QUALITY","LIVE"))
    }

    @Test fun namedDropUsesTheSealedBookWhenAmbientBookChanged() {
        t.onStage8304("MOONSHOT", "TICKET", id(1), 100L)
        RuntimeModeAuthority.publishConfig(true, false)
        t.onDrop8304("MOONSHOT", id(1), "NO_ROUTE")
        assertTrue(t.lineForBook9555("MOONSHOT","LIVE")!!.contains("tickets=1 exec=0 droppedAfterTicket=1 inFlight=0"))
        assertNull(t.lineForBook9555("MOONSHOT","PAPER"))
    }

    @Test fun lostCoverageIsNotReportedAsAnOrderStillInFlight() {
        repeat(4_010) { t.onStage8304("MOONSHOT", "TICKET", id(it + 1), 100L) }
        t.onStage8304("MOONSHOT", "EXEC", id(1), 101L)
        t.onStage8304("MOONSHOT", "EXEC", id(4_010), 102L)
        val line = t.lineForBook9555("MOONSHOT","LIVE")!!
        assertTrue(line, line.contains("tickets=4010 exec=1 droppedAfterTicket=0 inFlight=3999"))
        assertTrue(line, line.contains("coverageEvicted=10"))
    }
}
