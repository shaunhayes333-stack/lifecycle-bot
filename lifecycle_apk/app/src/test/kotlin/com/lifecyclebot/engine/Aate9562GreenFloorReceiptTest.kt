package com.lifecyclebot.engine

import com.lifecyclebot.data.Trade
import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Test

class Aate9562GreenFloorReceiptTest {
    private val t0 = 1_797_352_512_458L
    private val mint = "FnBYAP263e1wpEo4ra2D8UwQepZhRuhUYrSESFGjpump"
    private val id = "LIVE:$mint:34856:10"
    private val lock = "COINEXIT_9452_PROFIT_LOCK_GREEN_FLOOR_8363_9499_${t0}_2"
    private val s = CloseOutcomeLabelSanitizer
    private fun receipt(net: Double, fee: Double = 0.0): Trade {
        val cost = .0517
        val gross = cost + net + fee
        return Trade("SELL", "live", gross, .000025, t0 + 4_660L, reason = lock,
            pnlSol = gross - cost, pnlPct = (gross - cost) / cost * 100, sig = "fixture-sig",
            feeSol = fee, netPnlSol = net, mint = mint, tradingMode = "EXPRESS",
            proofState = "LIVE_FINALIZED", positionId = id, entryTsMs = t0 - 1_000L,
            entryCostSol = cost, entryPriceSnapshot = .000026, entryRawQty = BigInteger.TEN,
            canonicalConsumedRaw = BigInteger.TEN, remainingRawQty = BigInteger.ZERO, tokenDecimals = 6,
            operationId = "SELL:$id:fixture-sig", soldCostBasisSol = cost, grossProceedsSol = gross,
            economicEventId = "CHAIN_SELL_8422|$mint|fixture-sig")
    }
    @Test fun protectiveLossAndScratchAreMeasuredWithoutRenamingOrSuppressingExit() {
        val loss = receipt(-.002131760)
        assertEquals(-4.12332688588, s.verifiedGreenFloorNetPct9562(loss)!!, 1e-9)
        assertFalse(s.inspect(loss).dirty)
        assertEquals(lock, s.canonicalize(loss, emit = false).reason)
        val scratchFromGrossWin = receipt(0.0, fee = .0004)
        assertTrue(scratchFromGrossWin.pnlPct > 0.5)
        assertEquals(0.0, s.verifiedGreenFloorNetPct9562(scratchFromGrossWin)!!, 1e-9)
        assertFalse(s.inspect(scratchFromGrossWin).dirty)
    }
    @Test fun noUnverifiedOrStaleGreenFloorReceiptCanTeachAWinOrALoss() {
        val good = receipt(-.002131760)
        val rejected = listOf(
            good.copy(proofState = "LIVE_SIG_CONFIRMED"), good.copy(mode = "paper"),
            good.copy(operationId = "SELL:wrong:fixture-sig"), good.copy(economicEventId = "wrong"),
            good.copy(entryTsMs = t0 + 1L), good.copy(ts = t0 - 1L), good.copy(sig = ""),
            good.copy(remainingRawQty = BigInteger.ONE), good.copy(netPnlSol = .001),
            good.copy(reason = "$lock|MARK_UNTRUSTED_6882"),
            receipt(.002).copy(proofState = "LIVE_SIG_CONFIRMED"),
        )
        for (row in rejected) {
            assertNull(s.verifiedGreenFloorNetPct9562(row))
            assertTrue(s.inspect(row).dirty)
        }
        assertTrue(s.inspect(good.copy(reason = "MOONSHOT_TAKE_PROFIT")).dirty)
    }
}
