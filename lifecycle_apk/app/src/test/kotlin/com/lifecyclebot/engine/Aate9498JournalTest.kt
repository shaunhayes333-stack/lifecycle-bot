package com.lifecyclebot.engine

import com.lifecyclebot.data.Trade
import org.junit.Assert.*
import org.junit.Test

class Aate9498JournalTest {
    private fun trade(i: Int, side: String, amount: Double) =
        Trade(side,"paper",amount,1.0,i.toLong(),entryPriceSnapshot=1.0,entryCostSol=amount,mint="mint$i")

    @Test fun fallingRisingAndAlmostEqualLimitsAreRevalidated() {
        val cache = JournalReuse9474()
        val buy = trade(1,"BUY",2.0)
        val sell = trade(2,"SELL",15.0)
        val rows = listOf(buy,sell,trade(3,"PARTIAL_SELL",10.0),buy.copy(mode="live"),buy.copy(mode="shadow"))
        for (limit in listOf(2.0, 1.99999999, 1.999999, 1.99, 2.0, 2.05)) {
            var live = 0
            var shadow = 0
            var quarantine = 0
            val actual = cache.validate(rows, limit) { r ->
                if (r.mode == "live") live++
                if (r.mode == "shadow") shadow++
                val valid = PaperLearningSanity.inspect8397(r,limit).ok
                if (!valid) quarantine++
                r.takeIf { valid }
            }
            val expected = rows.asReversed().filter { PaperLearningSanity.inspect8397(it,limit).ok }
            assertEquals(expected,actual)
            assertEquals(1,live)
            assertEquals(1,shadow)
            assertEquals(rows.size-expected.size,quarantine)
            if (limit == 1.99999999) assertEquals(3,cache.rechecked9498)
            if (limit == 1.999999) assertEquals(2,cache.rechecked9498)
        }
    }

    @Test fun movingEightThousandRowFrameAgreesWithUncachedValidationAfterMutations() {
        var rows = List(8192) { trade(it, if (it%2==0) "BUY" else "SELL", 0.05+(it%19)*0.1) }
        val cache = JournalReuse9474()
        repeat(25) { i ->
            val limit = 0.1+(i%13)*0.091
            rows = rows.drop(1) + trade(i+8192,"BUY",0.11)
            rows[101+i].pnlPct = -500.0
            fun validate(r: Trade) = r.takeIf { it.pnlPct > -100 && PaperLearningSanity.inspect8397(it,limit).ok }
            val expected = rows.asReversed().mapNotNull(::validate)
            val got = cache.validate(rows,limit,::validate)
            assertEquals(expected.size,got.size)
            got.indices.forEach { assertSame(expected[it],got[it]) }
        }
    }
}
