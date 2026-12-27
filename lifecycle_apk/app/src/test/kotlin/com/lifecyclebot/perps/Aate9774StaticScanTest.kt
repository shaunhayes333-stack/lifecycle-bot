package com.lifecyclebot.perps

import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class Aate9774StaticScanTest {
    @Test fun readyCoinsDoNotWaitForAnUnrelatedProvider() = runTest {
        // Deliberately different response times, with one missing quote and one late.
        // Times below belong to this controlled test, not to Android or a live trade.
        val inputs = linkedMapOf("WBTC" to 15000L, "LDO" to 180L, "LINK" to 200L,
            "UNI" to 280L, "NO_PRICE" to 50L)
        val results = linkedMapOf<String, Long>()
        var reading = 0
        var peak = 0
        var sending = false
        CryptoStaticScan9774.readReady(inputs.keys.toList(), { true }, { m ->
            peak = maxOf(peak, ++reading)
            delay(inputs.getValue(m))
            reading--
            m.takeUnless { it == "NO_PRICE" }
        }) { batch ->
            for ((market, quote) in batch) {
                assertEquals(market, quote)
                assertFalse(sending)
                sending = true
                delay(300L)
                assertNull(results.put(market, testScheduler.currentTime))
                sending = false
            }
        }
        assertEquals(4, peak)
        assertEquals(listOf("LDO", "LINK", "UNI", "WBTC"), results.keys.toList())
        assertEquals(480L, results["LDO"])
        assertEquals(780L, results["LINK"])
        assertEquals(1080L, results["UNI"])
        assertEquals(15300L, results["WBTC"])
        assertEquals("LATE", CryptoSignalClock9774.band(results["WBTC"]))
    }

    @Test fun retiredReaderCannotLeakIntoNewBookOrCancelAnOwnedReceipt() = runTest {
        var owner = true
        val committed = mutableListOf<Int>()
        launch { delay(25L); owner = false }
        CryptoStaticScan9774.readReady((1..144).toList(), { owner }, { m ->
            delay(if (m == 1) 5L else 40L)
            m
        }) { batch ->
            delay(200L)
            committed.addAll(batch.map { it.first })
        }
        assertEquals(listOf(1), committed)
        CryptoStaticScan9774.readReady(listOf(1), { false }, { error("read after shutdown") }) { fail() }
    }

    @Test fun everyResponseAppearsOnceAndTheWholePassHasOneLimit() = runTest {
        val all = (1..144).toList()
        val seen = mutableListOf<Int>()
        val budget = CryptoStaticScan9774.Budget()
        var ranked = 0
        CryptoStaticScan9774.readReady(all, { true }, { it }) { ready ->
            seen.addAll(ready.map { it.second })
            ranked += budget.select(ready.size)
            delay(1L)
        }
        assertEquals(all, seen.sorted())
        assertEquals(50, ranked)
        assertEquals(0, budget.select(100))
    }

    @Test fun retryCannotResetSignalOrClaimAnotherBookStrategyOrMint() {
        val clock = CryptoSignalClock9774()
        val key = CryptoSignalClock9774.Key(1, "3NZ9JMVBmGAqocybic2c7LQCJScmgsAZ6vQqTDzcqmJh", "A", "LONG", 123)
        assertEquals(10L, clock.record(key, 10, 15, true, false))
        assertEquals(10L, clock.record(key, 500, 600, true, false))
        for (other in listOf(key.copy(epoch = 2), key.copy(asset = key.asset.lowercase()),
            key.copy(strategy = "B"), key.copy(direction = "SHORT"), key.copy(revision = 124))) {
            assertNull(clock.record(other, 10, 650, false, true))
        }
        assertEquals(10L, clock.record(key, 500, 10010, false, true))
        assertNull(clock.record(key, 500, 10011, false, true))
        assertNull(clock.record(key, 0, 500, true, false))
        assertNull(clock.record(key, 600, 500, true, false))
        assertEquals("UNKNOWN", CryptoSignalClock9774.band(null))
        assertEquals("UNDER_5S", CryptoSignalClock9774.band(4999))
        assertEquals("UNDER_10S", CryptoSignalClock9774.band(5000))
        assertEquals("UNDER_10S", CryptoSignalClock9774.band(9999))
        assertEquals("LATE", CryptoSignalClock9774.band(10000))
    }

    @Test fun actualScannerUsesReadinessAndMeasuresTheProjectedLot() {
        val src = File("src/main/kotlin/com/lifecyclebot/perps/CryptoAltTrader.kt").readText()
        val scan = src.substringAfter("private suspend fun runScanCycle()").substringBefore("private suspend fun analyzeAlt(")
        assertTrue(scan.indexOf("CryptoStaticScan9774.readReady(") in 0 until scan.indexOf("for (market in study)"))
        assertTrue(scan.indexOf("dispatchStatic9774(signals,") in 0 until scan.indexOf("for (market in study)"))
        assertTrue(scan.contains("budget.select(signals.size)"))
        assertTrue(scan.contains("if (!pass.current() || hasPosition(market)) return"))
        assertTrue(scan.contains("data.market != market"))
        assertTrue(scan.contains("?.copy(signalAtMs9774 = at9774)"))
        assertFalse(src.contains("if (!waitTick(10_000L)) return@dynamic"))
        val shared = src.substringAfter("private suspend fun executeClaimedSignal9769(")
        assertTrue(shared.indexOf("projectConfirmedOpenA23(position,") in 0 until
            shared.indexOf("entryStage9774(signal, isSpot, \"CONFIRMED\""))
        assertTrue(shared.contains("entryStage9774(signal, isSpot, \"SEALED\""))
    }
}
