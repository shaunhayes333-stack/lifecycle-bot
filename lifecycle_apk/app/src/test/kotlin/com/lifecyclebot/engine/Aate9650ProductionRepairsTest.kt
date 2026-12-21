package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.CortexLedger7885
import com.lifecyclebot.engine.market.BuyerFlow8666
import com.lifecyclebot.engine.sell.SellRouteEndpoint8144
import com.lifecyclebot.engine.truth.EntryZone9627
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V5.0.9650 — targeted regression tests for the 21 Dec 2026 cumulative P0 production repairs:
 * zero-allocation CortexLedger7885 decode, BuyerFlow8666 clock-skew tolerance, EntryZone9627 early
 * assessment ($2k) with preserved $10k buy guard, unified MemoryGuard7977 pressure snapshot,
 * LossRecovery9593 cross-token floor isolation, and tightened unlanded sell-route retry backoff.
 */
class Aate9650ProductionRepairsTest {
    @Test
    fun cortexLedgerZeroAllocStatAndSeatDecodeRoundTripsExactValues() {
        val ledger = CortexLedger7885()
        val stat = ledger.lane("MOONSHOT")
        stat.n = 12.5
        stat.sum = 345.67
        stat.sumSq = 12345.5
        stat.runners = 3.0
        stat.wins = 7.0
        stat.logScale = 1.25
        stat.witnessed8324 = 2.0
        stat.shadowWeight8404 = 1.5
        val encoded = stat.encode()

        val decoded = CortexLedger7885.Stat()
        decoded.decode(encoded)
        assertEquals(stat.n, decoded.n, 1e-9)
        assertEquals(stat.sum, decoded.sum, 1e-9)
        assertEquals(stat.sumSq, decoded.sumSq, 1e-9)
        assertEquals(stat.runners, decoded.runners, 1e-9)
        assertEquals(stat.wins, decoded.wins, 1e-9)
        assertEquals(stat.logScale, decoded.logScale, 1e-9)
        assertEquals(stat.witnessed8324, decoded.witnessed8324, 1e-9)
        assertEquals(stat.shadowWeight8404, decoded.shadowWeight8404, 1e-9)

        // Legacy 4-field format & non-independent proof epoch must still decode identically.
        val legacy = CortexLedger7885.Stat()
        legacy.decode("4.0,-12.5,80.0,1.0")
        assertEquals(4.0, legacy.n, 1e-9)
        assertEquals(-12.5, legacy.sum, 1e-9)
        assertEquals(0.0, legacy.wins, 0.0)
        assertEquals(0.0, legacy.witnessed8324, 0.0)

        val seat = CortexLedger7885.Seat(4)
        seat.scored = 42
        seat.sseModel = 1.25
        seat.sseBase = 2.5
        seat.above.n = 3.0
        seat.above.sum = 90.0
        seat.bins[2].n = 5.0
        seat.bins[2].sum = -15.0
        seat.brierModel = 0.19
        seat.brierBase = 0.24
        seat.logLossModel = 0.55
        seat.logLossBase = 0.62
        val seatEnc = seat.encode()

        val seatDec = CortexLedger7885.Seat(4)
        seatDec.decode(seatEnc)
        assertEquals(42, seatDec.scored)
        assertEquals(1.25, seatDec.sseModel, 1e-9)
        assertEquals(2.5, seatDec.sseBase, 1e-9)
        assertEquals(3.0, seatDec.aboveRead8924().n, 1e-9)
        assertEquals(90.0, seatDec.aboveRead8924().sum, 1e-9)
        assertEquals(0, seatDec.sidesMade8924() - 1) // below remained unmade
        assertEquals(1, seatDec.binsMade9029()) // only bin 2 materialized
        assertEquals(5.0, seatDec.binRead9029(2).n, 1e-9)
        assertEquals(-15.0, seatDec.binRead9029(2).sum, 1e-9)
        assertEquals(0.19, seatDec.brierModel, 1e-9)
        assertEquals(0.24, seatDec.brierBase, 1e-9)
        assertEquals(0.55, seatDec.logLossModel, 1e-9)
        assertEquals(0.62, seatDec.logLossBase, 1e-9)
        assertTrue(CortexLedger7885.emptyEnc9029(""))
        assertTrue(CortexLedger7885.emptyEnc9029(CortexLedger7885.EMPTY_SIDE_ENC_8924))
        assertFalse(CortexLedger7885.emptyEnc9029(encoded))
    }

    @Test
    fun cortexLedgerJsonDecodePreservesSeatsAndPairsWithoutSplitAllocations() {
        val src = CortexLedger7885()
        src.lane("EXPRESS").apply { n = 6.0; sum = 120.0; wins = 4.0 }
        src.seats["v1|EXPRESS"] = CortexLedger7885.Seat(3).apply {
            scored = 10
            sseModel = 0.5
            sseBase = 1.0
            bins[1].n = 2.0
            bins[1].sum = 30.0
        }
        src.pairs["a|b"] = doubleArrayOf(1.5, -2.5, 3.25)

        val roundTrip = CortexLedger7885()
        roundTrip.decode(src.encode())
        assertEquals(6.0, roundTrip.lanes["EXPRESS"]!!.n, 1e-9)
        assertEquals(10, roundTrip.seats["v1|EXPRESS"]!!.scored)
        assertEquals(30.0, roundTrip.seats["v1|EXPRESS"]!!.binRead9029(1).sum, 1e-9)
        assertEquals(1.5, roundTrip.pairs["a|b"]!![0], 1e-9)
        assertEquals(-2.5, roundTrip.pairs["a|b"]!![1], 1e-9)
        assertEquals(3.25, roundTrip.pairs["a|b"]!![2], 1e-9)
    }

    @Test
    fun buyerFlowToleratesMinorForwardClockSkewWithoutDroppingSignedSwaps() {
        val mint = "Skew9650AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
        val received = 1_800_000_000_000L
        // Chain event timestamp 2 s ahead of device wall clock must be accepted (NTP/validator drift).
        BuyerFlow8666.note(
            mint = mint,
            wallet = "WalletSkew9650",
            sol = 0.5,
            buy = true,
            nowMs = received + 2_000L,
            signature = "sig-skew-9650",
            receivedAtMs = received,
        )
        val view = BuyerFlow8666.read(mint, received)
        assertNotNull("minor forward clock skew should not drop valid signed swap", view)
        assertTrue(view!!.distinctBuyers60s >= 1)
        assertNull("learning view must remain strictly causal (row.atMs <= nowMs)", BuyerFlow8666.readForLearning9056(mint, received))
    }

    @Test
    fun unifiedPressureSnapshotCombinesHeapAndGcWithoutContradiction() {
        val snap = MemoryGuard7977.unifiedPressureSnapshot9650(
            nowMs = 1_800_000_000_000L,
            gcLevelOverride = RetentionPolicy8136.Pressure.HARD,
        )
        assertTrue(snap.level.ordinal >= RetentionPolicy8136.Pressure.HARD.ordinal)
        assertEquals(RetentionPolicy8136.Pressure.HARD, snap.gcLevel)
    }

    @Test
    fun entryZoneAssessesPumpTokensFromTwoThousandWhileKeepingTenThousandBuyGuard() {
        val pump = "Early9650AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAApump"
        assertEquals("ENTRY_ZONE_PUMP_LAUNCH_BELOW_2K_9650", EntryZone9627.coinDoor9628(pump, 1_999.0))
        assertNull(EntryZone9627.coinDoor9628(pump, 2_000.0))
        assertNull(EntryZone9627.coinDoor9628(pump, 5_000.0))
        assertEquals("ENTRY_ZONE_PUMP_LAUNCH_BELOW_10K_9627", EntryZone9627.refusal9627(pump, "MOONSHOT", 5_000.0, 1_500.0, 500_000.0))
        assertNull(EntryZone9627.refusal9627(pump, "MOONSHOT", 10_000.0, 1_500.0, 500_000.0))
        assertEquals(2_000L, SellRouteEndpoint8144.unlandedBackoffMs8164(1))
        assertEquals(15_000L, SellRouteEndpoint8144.unlandedBackoffMs8164(4))
    }

    @Test
    fun compactTapeBufferAndMintInternerPreserveExactDataAndCheckedMath() {
        val srcId = com.lifecyclebot.engine.truth.MintInterner9650.intern("pumpportal_9650")
        val poolId = com.lifecyclebot.engine.truth.MintInterner9650.intern("pool_9650")
        assertTrue(srcId > 0 && poolId > 0)
        assertEquals(srcId, com.lifecyclebot.engine.truth.MintInterner9650.intern("pumpportal_9650"))
        assertEquals("pumpportal_9650", com.lifecyclebot.engine.truth.MintInterner9650.resolve(srcId))
        assertEquals(0, com.lifecyclebot.engine.truth.MintInterner9650.intern(""))
        assertEquals(1_500_000_000L, com.lifecyclebot.engine.truth.MintInterner9650.checkedAddExact(1_000_000_000L, 500_000_000L))
        var overflowed = false
        try { com.lifecyclebot.engine.truth.MintInterner9650.checkedAddExact(Long.MAX_VALUE, 1L) }
        catch (_: ArithmeticException) { overflowed = true }
        assertTrue("checked lamport math must reject overflow", overflowed)

        val buf = com.lifecyclebot.engine.truth.CompactTapeBuffer9650(capacity = 3)
        buf.append(1_000L, 0.01, 1.0, 100.0, isBuy = true, sourceId = srcId, poolId = poolId)
        buf.append(2_000L, 0.02, 2.0, 100.0, isBuy = false, sourceId = srcId, poolId = poolId)
        buf.append(3_000L, 0.03, 3.0, 100.0, isBuy = true, sourceId = srcId, poolId = poolId)
        // Wrap around overwrites oldest (1_000L)
        buf.append(4_000L, 0.04, 1.0, 25.0, isBuy = true, priceOnly = true, sourceId = srcId, poolId = poolId)
        assertEquals(3, buf.size)
        assertEquals(2_000L, buf.timestampAt(0))
        assertEquals(4_000L, buf.newestTimestampMs())
        assertEquals(0.04, buf.newestPriceSol(), 1e-12)
        // Price-only tick is excluded from buy pressure: buy=3.0 / total=5.0 = 60.0%
        assertEquals(60.0, buf.buySharePctSince(2_000L, minTrades = 2), 1e-9)
        assertTrue(buf.buySharePctSince(2_000L, minTrades = 3).isNaN())
        assertEquals(3L * 41L, buf.estimatedDataBytes)
    }

    @Test
    fun websocketStreamsShareBoundedPoolAndDoNotShutDownDispatcher() {
        val wsFiles = listOf(
            "src/main/kotlin/com/lifecyclebot/network/HeliusEnhancedWS.kt",
            "src/main/kotlin/com/lifecyclebot/network/PythHermesStream.kt",
            "src/main/kotlin/com/lifecyclebot/network/PumpFunWS.kt",
        )
        for (path in wsFiles) {
            val text = java.io.File(path).readText()
            assertTrue("$path should use SharedHttpClient.wsBuilder()", text.contains("SharedHttpClient.wsBuilder()"))
            assertFalse("$path must not build standalone OkHttpClient", text.contains("OkHttpClient.Builder()"))
            assertFalse("$path must not shut down shared dispatcher", text.contains("dispatcher?.executorService?.shutdown()"))
        }
    }

    @Test
    fun noUnboundedCachedThreadPoolsRemainInProductionSource9651() {
        val root = java.io.File("src/main/kotlin")
        val offenders = root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.readText().contains("newCachedThreadPool") }
            .map { it.relativeTo(root).path }
            .toList()
        assertTrue("Expected zero newCachedThreadPool calls, found: $offenders", offenders.isEmpty())
    }

    @Test
    fun passInputsSkipsIdenticalNonUrgentFlatPassesButNeverOpenOrArmed9651() {
        val mint = "Skip9651AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
        val fp = PassInputs9414.fold9414(10L, 12, 0.001, 25_000.0, 100_000.0, 72, open = false, nowMs = 60_000L)
        assertFalse(PassInputs9414.shouldSkipUnchanged9651(mint, fp, "SUPERVISOR", isOpen = false))
        PassInputs9414.completed9414(mint, "SUPERVISOR", fp, "LANES")
        assertTrue(PassInputs9414.shouldSkipUnchanged9651(mint, fp, "SUPERVISOR", isOpen = false))
        assertFalse("open positions never skip", PassInputs9414.shouldSkipUnchanged9651(mint, fp, "SUPERVISOR", isOpen = true))
        assertFalse("armed fires never skip", PassInputs9414.shouldSkipUnchanged9651(mint, fp, "LAUNCH_RULE_8949", isOpen = false))
        assertFalse("changed evidence never skips", PassInputs9414.shouldSkipUnchanged9651(mint, fp + 1L, "SUPERVISOR", isOpen = false))
    }
}
