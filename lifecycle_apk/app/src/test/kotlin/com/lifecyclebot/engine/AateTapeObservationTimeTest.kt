package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.TokenFacts
import com.lifecyclebot.engine.truth.TradeTape8100
import org.junit.Assert.*
import org.junit.Test

class AateTapeObservationTimeTest {
    private val at = 8_000_000L
    private val tape = TradeTape8100
    private fun token() = TokenState(mint = "observation_${System.nanoTime()}")
    private fun print(ts: TokenState, whenMs: Long, size: Double = 1.0, buy: Boolean = true, price: Double = 1.0) =
        tape.note8100(ts.mint, price, size, buy, whenMs)

    @Test fun lateReadIsNotAnotherFiveMinutesOfBuying() {
        val ts = token()
        repeat(6) { print(ts, at) }
        assertEquals(100.0, LaneInputTruth8236.buyPressure8491(ts, at + 299_999)!!, 0.0)
        assertEquals(at, ts.buyPressureObservedAtMs8084)
        assertEquals(at, TokenFacts.fact(ts, TokenFacts.Field.SELL_PRESSURE_PCT)!!.observedAtMs)
        assertNotNull(LaneInputTruth8236.buyPressure8491(ts, at + 300_000))
        assertNull(LaneInputTruth8236.buyPressure8491(ts, at + 300_001))
        assertNull(tape.read8100(ts.mint, at + 300_001))
    }

    @Test fun bothTurnsReplaceThePriorFallbackAndRepeatedReadsAreIdempotent() {
        val ts = token()
        repeat(6) { print(ts, at) }
        assertEquals(100.0, LaneInputTruth8236.buyPressure8491(ts, at)!!, 0.0)
        print(ts, at + 1, 18.0, false)
        assertEquals(25.0, LaneInputTruth8236.buyPressure8491(ts, at + 1)!!, 0.0)
        assertEquals(75.0, ts.lastSellPressurePct, 0.0)
        print(ts, at + 2, 48.0)
        assertEquals(75.0, LaneInputTruth8236.buyPressure8491(ts, at + 2)!!, 0.0)
        val kept = TokenFacts.fact(ts, TokenFacts.Field.BUY_PRESSURE_PCT)
        assertEquals(75.0, LaneInputTruth8236.buyPressure8491(ts, at + 3)!!, 0.0)
        assertSame(kept, TokenFacts.fact(ts, TokenFacts.Field.BUY_PRESSURE_PCT))
    }

    @Test fun aPriceOnlyCloseCannotExtendTheSixthExecutedTrade() {
        val ts = token()
        print(ts, at - 3_650_000)
        print(ts, at)
        repeat(5) { print(ts, at + 10_000) }
        tape.notePrice8169(ts.mint, 1.25, "pumpportal", at + 15_000)
        assertEquals(100.0, LaneInputTruth8236.buyPressure8491(ts, at + 300_000)!!, 0.0)
        assertEquals(25.0, LaneInputTruth8236.change5m8491(ts, at + 300_000)!!, 1e-9)
        assertEquals(at + 10_000, ts.buyPressureObservedAtMs8084)
        assertEquals(at + 15_000, ts.priceChangeObservedAtMs8084)
        assertNull(LaneInputTruth8236.buyPressure8491(ts, at + 300_001))
        assertNull(tape.read8100(ts.mint, at + 300_001)?.bp)
        assertNull(LaneInputTruth8236.change5m8491(ts, at + 315_001))
    }

    @Test fun anOldReadingCannotHideANewerProviderAndStampedNeutralIsReal() {
        val ts = token()
        repeat(6) { print(ts, at) }
        assertNotNull(LaneInputTruth8236.buyPressure8491(ts, at + 299_000))
        assertTrue(TokenFacts.writeSnapshot(ts, TokenFacts.Field.BUY_PRESSURE_PCT, 50.0, "DEX_PAIR_M5",
            TokenFacts.Rank.PROVIDER, at + 299_001, at + 299_001))
        print(ts, at + 299_002, 18.0, false)
        assertEquals(50.0, LaneInputTruth8236.buyPressure8491(ts, at + 299_002)!!, 0.0)
    }

    @Test fun noSizeAndFuturePrintsDoNotManufactureAReading() {
        val ts = token()
        repeat(5) { print(ts, at) }
        for (s in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) print(ts, at + 1, s)
        print(ts, at + 100, 5.0, false)
        assertNull(LaneInputTruth8236.buyPressure8491(ts, at + 99))
        assertNotNull(tape.read8100(ts.mint, at + 99)?.bpTx8285) // diagnostics still count unknown sizes
        assertEquals(50.0, LaneInputTruth8236.buyPressure8491(ts, at + 100)!!, 0.0)
        assertEquals(at + 100, ts.buyPressureObservedAtMs8084)
    }

    @Test fun sixSubsequentExecutionsReplaceProviderInEitherDirection() {
        for (buy in listOf(true, false)) {
            val ts = token()
            assertTrue(TokenFacts.writeSnapshot(ts, TokenFacts.Field.BUY_PRESSURE_PCT, 50.0, "DEX_PAIR_M5",
                TokenFacts.Rank.PROVIDER, at, at))
            repeat(5) { print(ts, at + 1 + it, 1.0, buy) }
            assertEquals(50.0, LaneInputTruth8236.buyPressure8491(ts, at + 6)!!, 0.0)
            print(ts, at + 7, 1.0, buy)
            assertEquals(if (buy) 100.0 else 0.0, LaneInputTruth8236.buyPressure8491(ts, at + 7)!!, 0.0)
            assertEquals(at + 7, ts.buyPressureObservedAtMs8084)
        }
    }

    @Test fun playbookAndNativeUseTheSameNewerExecutedBuyAndSellEvidence() {
        for (buy in listOf(true, false)) {
            val ts = token()
            assertTrue(TokenFacts.writeSnapshot(ts, TokenFacts.Field.BUY_PRESSURE_PCT, 50.0, "DEX_PAIR_M5",
                TokenFacts.Rank.PROVIDER, at, at))
            fun frame(now: Long) = com.lifecyclebot.engine.cortex.LanePlaybook7907.features(ts, now).bp
            repeat(5) { print(ts, at + 1 + it, 1.0, buy) }
            // Playbook first: a native read cannot pre-overwrite the provider value.
            assertEquals(50.0, frame(at + 6), 0.0)
            assertEquals(50.0, LaneInputTruth8236.buyPressure8491(ts, at + 6)!!, 0.0)
            print(ts, at + 7, 1.0, buy)
            val expected = if (buy) 100.0 else 0.0
            assertEquals(expected, frame(at + 7), 0.0)
            assertEquals(expected, LaneInputTruth8236.buyPressure8491(ts, at + 7)!!, 0.0)
            assertEquals(expected, frame(at + 8), 0.0)
        }
    }

    @Test fun historicalReadWaitsForReceiptEvenWhenTheEventTimeIsOlder() {
        val ts = token()
        repeat(5) { print(ts, at + it) }
        assertTrue(tape.note8285(ts.mint, 1.0, 5.0, 5.0, false, "pumpportal",
            signature = "delayed", eventMs = at + 5, recvMs = at + 20,
            witness8750 = com.lifecyclebot.engine.truth.PrintWitness8750.Verdict.WITNESSED))
        assertNull(tape.read8100(ts.mint, at + 19)?.executedBp)
        assertEquals(50.0, tape.read8100(ts.mint, at + 20)!!.executedBp!!, 0.0)
    }
}
