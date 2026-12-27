package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.MintInterner9650
import com.lifecyclebot.engine.truth.TradeTape8100
import com.lifecyclebot.network.DexscreenerApi
import org.junit.Assert.*
import org.junit.Test

class AateLocalCurveChartTest {
    private val now = 1_798_352_000_000L
    private val curve = MintInterner9650.intern(TradeTape8100.VENUE_CURVE_8285)
    private val tape = TradeTape8100.TapeBuf9652()

    private fun print(age: Long, recv: Long = now - age, pool: Int = curve, mark: Boolean = false,
                      inferred: Boolean = false, dated: Boolean = true, qty: Double = 1.0) {
        tape.insertOrdered(now - age, 1.0, 1.0, true, mark, 0, pool, recv, qty, inferred, dated)
    }

    @Test fun localHistoryAfterTwoMinutesRequiresActualTradesOnItsOwnCurve() {
        assertFalse(OwnTape9727.complete(now - 121_000, true, false, 1.0, now, now))
        print(5_000)
        print(4_000)
        print(2_000, mark = true)
        print(2_000, inferred = true)
        print(1_500, dated = false)
        print(1_200, qty = 0.0)
        print(1_100, recv = now + 1)
        assertFalse(LocalCurveChart9756.covers(tape, now))
        print(1_000)
        assertTrue(LocalCurveChart9756.covers(tape, now))
        print(0, pool = MintInterner9650.intern(TradeTape8100.VENUE_AMM_8285))
        assertFalse(LocalCurveChart9756.covers(tape, now))
    }

    @Test fun staleOrCompressedTradesDoNotStandInForChartHistory() {
        print(8_001)
        print(7_000)
        print(5_001)
        assertFalse(LocalCurveChart9756.covers(tape, now))
        print(5_000)
        assertTrue(LocalCurveChart9756.covers(tape, now))
        assertFalse(LocalCurveChart9756.covers(tape, now + 1))
        assertFalse(LocalCurveChart9756.covers(tape, now + 70_000))
    }

    @Test fun threePrintsInOneMillisecondAreNotAChart() {
        repeat(3) { print(1) }
        assertFalse(LocalCurveChart9756.covers(tape, now))
    }

    @Test fun unrelatedVaultAndCrossedProducersCannotProveTheCurve() {
        val account = com.lifecyclebot.engine.truth.ChainPrice8963.CURVE_SOURCE_8963
        val swap = com.lifecyclebot.network.HeliusCurveTape8354.SRC_HELIUS_CURVE_8354
        assertTrue(LocalCurveChart9756.curvePair(account, account))
        assertTrue(LocalCurveChart9756.curvePair(swap, "CHAIN_PRINT_X_SUPPLY"))
        assertFalse(LocalCurveChart9756.curvePair(swap, account))
        assertFalse(LocalCurveChart9756.curvePair("CHAIN_VAULT_READ", "CHAIN_VAULT_READ"))
        assertFalse(LocalCurveChart9756.curvePair("", "CHAIN_PRINT_X_SUPPLY"))
    }

    @Test fun outsideCacheDoesNotReviveAnExpiredOrFutureAnswer() {
        val api = DexscreenerApi()
        assertTrue(api.freshLocalPair9756(now - 44_999, now))
        assertFalse(api.freshLocalPair9756(now - 45_000, now))
        assertFalse(api.freshLocalPair9756(now + 1, now))
        assertFalse(api.freshLocalPair9756(0, now))
    }
}
