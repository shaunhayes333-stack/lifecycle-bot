package com.lifecyclebot.engine
import com.lifecyclebot.engine.truth.EconomicEventSchema6464
import com.lifecyclebot.engine.truth.ExecTrace9087
import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Test

class PartialReceiptTest {
    private val mint = "mint" + "2".repeat(40)
    private val owned = "LIVE:$mint:42:1"
    private val other = "LIVE:$mint:42:2"
    private val sale = EconomicEventSchema6464.Sell(
        atMs = 250, mode = "live", positionId = owned, mint = mint, symbol = "M",
        idempotencyKey = "sell:one", partial = true, soldQty = BigInteger.ONE,
        allocatedCostBasisSol = 0.1, grossProceedsSol = 0.14, exitFeesSol = 0.01,
        netProceedsSol = 0.13, realizedPnlSol = 0.03, realizedReturnPct = 30.0,
        remainingQty = BigInteger.ONE, remainingCostBasisSol = 0.1,
        confirmedSignature8422 = "one")
    private fun read(id: String? = owned, opened: Long = 100, events: List<EconomicEventSchema6464.Event> = listOf(sale)) =
        ExecTrace9087.sellMoney9607(ExecTrace9087.Leg9087("SELL", mint, "M", "BANK", 200, 1.0, 0, 180, 0).apply {
            confirmMs = 240
            confirmedSignature9278 = "one"
            partialPosition = id
            partialOpened = opened
        }, events)
    @Test fun otherLotWithSameMint() = assertNull(read(other))
    @Test fun blankIdCannotEraseOwnership() = assertNull(read(""))
    @Test fun missingEpoch() = assertNull(read(opened = 0))
    @Test fun tornIdentity() = assertNull(read(null))
    @Test fun futureLot() = assertNull(read(opened = 201))
    @Test fun priorEvent() = assertNull(read(events = listOf(sale.copy(atMs = 99))))
    @Test fun duplicateClaim() = assertNull(read(events = listOf(sale, sale.copy(positionId = other))))
    @Test fun sameLotAndLegacy() {
        assertEquals(owned, read()!!.positionId)
        assertFalse(read()!!.closed)
        assertEquals(owned, read(null, 0)!!.positionId)
        assertNull(read(events = listOf(sale.copy(mode = "paper"))))
    }
}
