package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Cpa
import org.junit.Assert.*
import org.junit.Test
import java.math.BigInteger
import java.util.concurrent.ConcurrentHashMap

class AateRunnerTicketLotAuthorityTest {
    @Test fun ordinaryLiveFillCannotCreateARunnerHoldButIssuedTicketOwnsOneExactLot() {
        val mint = "runner-ticket-authority-${System.nanoTime()}"
        val pid = "LIVE:$mint:1"
        val subject = RunnerTicket8073
        @Suppress("UNCHECKED_CAST")
        val claims = subject.javaClass.getDeclaredField("tickets").apply { isAccessible = true }
            .get(subject) as ConcurrentHashMap<String, RunnerTicket8073.Claim9553>
        val confirmed = subject.confirmed8092.get()
        Cpa.resetForTest()
        try {
            assertEquals(Cpa.MutateResult.APPLIED, Cpa.openPosition("open:$pid", pid, mint, mint,
                "QUALITY", "9553", .05, BigInteger.valueOf(100L), 0, 0.0, false,
                entryPriceUsd = 1.0, entryPriceSource = "LIVE_FINALIZED"))
            val row = Cpa.getPosition(pid)!!
            val ts = TokenState(mint = mint, position = Position(positionId = pid, qtyToken = 100.0,
                entryPrice = 1.0, costSol = .05, entryTime = row.openedAtMs, tradingMode = "QUALITY",
                isPaperPosition = false))
            subject.confirm8092(pid, mint, row.openedAtMs)
            assertFalse("normal entry must not become a runner ticket", subject.isTicket8073(mint, row.openedAtMs))
            assertEquals(confirmed, subject.confirmed8092.get())
            claims[mint] = RunnerTicket8073.Claim9553(row.openedAtMs + 1)
            subject.confirm8092(pid, mint, row.openedAtMs + 1)
            assertFalse("a previously opened lot cannot take a later issue", subject.confirmedForHeldLot9553(ts))

            claims[mint] = RunnerTicket8073.Claim9553(row.openedAtMs - 1)
            assertTrue(subject.isTicket8073(mint, row.openedAtMs))
            assertFalse("pending ticket must not shield even the correct open lot", subject.confirmedForHeldLot9553(ts))
            repeat(2) { subject.confirm8092(pid, mint, row.openedAtMs) }
            assertEquals(confirmed + 1L, subject.confirmed8092.get())
            assertTrue(subject.confirmedForHeldLot9553(ts))
            assertFalse(subject.confirmedForHeldLot9553(ts.copy(position = ts.position.copy(positionId = "LIVE:$mint:prior"))))
            assertFalse(subject.confirmedForHeldLot9553(ts.copy(position = ts.position.copy(isPaperPosition = true))))

            val onClose = subject.javaClass.getDeclaredMethod("onClose8073", String::class.java, String::class.java,
                String::class.java, Double::class.javaPrimitiveType).apply { isAccessible = true }
            assertEquals(false, onClose.invoke(subject, "LIVE:$mint:prior", mint, "PROFIT_LOCK", .01))
            assertTrue(subject.confirmedForHeldLot9553(ts))
            assertEquals(false, onClose.invoke(subject, pid, mint, "MANUAL", .01))
            assertFalse("manual exit ends exposure, but must not credit ticket automation", subject.confirmedForHeldLot9553(ts))
        } finally {
            claims.remove(mint)
            subject.confirmed8092.set(confirmed)
            Cpa.resetForTest()
        }
    }
}
