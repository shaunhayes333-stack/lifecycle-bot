package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class DecisionEvidenceScopeTest {
    private val c = OwnershipChain8364
    private val lane = "QUALITY"
    private val t = 1_800_000_000_000L
    private val mint = "EvidenceScopeMint"
    private val ticket = "1:PAPER:$mint:BUY:$lane:7:1"

    @Before fun before() = c.resetForTests8364()
    @After fun after() = c.resetForTests8364()

    @Test fun ticketMirrorDoesNotImplyDirectDecision() {
        repeat(2) {
            c.onDeskStage8364(lane, "OWNER_SELECTED", ticket, t)
            c.onDeskStage8364(lane, "FDG_ALLOW", ticket, t)
        }
        val report = c.reportLine8364(lane,t)!!
        assertTrue(report.contains("fdgSeen=0 fdg=1/0"))
        assertTrue(report.contains("directVersion=0 carriedOrUnknown=0 deskAllow=1 deskBlock=0 both=0"))
        assertTrue(report.contains("epoch=process horizon=record_lifetime"))
    }

    @Test fun carriedDissentAndDuplicateStampsDoNotCountAsSeparateCandidates() {
        c.onDeskStage8364(lane,"QUALIFIED","$mint:7",t)
        c.onFdgVerdict8364(lane,mint,7L,false,"SAFETY_REFUSED",t)
        repeat(2) {
            c.onFdgVerdict8364(lane,mint,8L,true,"OK",t + 10L)
            c.onDeskStage8364(lane,"FDG_BLOCK",ticket,t + 20L)
        }
        val report = c.reportLine8364(lane,t + 30L)!!
        assertTrue(report.contains("fdgSeen=1 fdg=1/1"))
        assertTrue(report.contains("directVersion=1 carriedOrUnknown=1 deskAllow=0 deskBlock=1 both=1"))
        assertNull(c.steps8438(lane)["TICKET"])
        assertNull(c.steps8438(lane)["EXEC"])
    }

    @Test fun preSignCounterHasNoReceiptAuthority() {
        val line = ChartDirection9607.section(t).lineSequence().first { "signed{" in it }
        assertTrue(line.contains("pre-sign checks, including retries and refusals"))
        assertTrue(line.contains("no proof of a signature or fill"))
    }
}
