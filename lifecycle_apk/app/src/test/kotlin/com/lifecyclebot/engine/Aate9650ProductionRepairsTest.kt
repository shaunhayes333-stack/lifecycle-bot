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
import org.junit.Assert.fail
import org.junit.Test

/**
 * V5.0.9650 — targeted regression tests for the 21 Dec 2026 cumulative P0 production repairs:
 * zero-allocation CortexLedger7885 decode, BuyerFlow8666 clock-skew tolerance, EntryZone9627 early
 * assessment ($2k) with preserved $10k buy guard, unified MemoryGuard7977 pressure snapshot,
 * LossRecovery9593 cross-token floor isolation, and tightened unlanded sell-route retry backoff.
 */
class Aate9650ProductionRepairsTest {
    private fun src(rel: String): String {
        val candidates = listOf(
            java.io.File("src/main/kotlin/com/lifecyclebot/$rel"),   // V5.0.9698 — Gradle runs unit tests in the app module
            java.io.File("app/src/main/kotlin/com/lifecyclebot/$rel"),
            java.io.File("lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/$rel"),
        )
        return candidates.first { it.isFile }.readText()
    }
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
        assertEquals("ENTRY_ZONE_PUMP_LAUNCH_BELOW_FLOOR_9673", EntryZone9627.refusal9627(pump, "MOONSHOT", 1_999.0, 1_500.0, 500_000.0))
        assertNull(EntryZone9627.refusal9627(pump, "MOONSHOT", 2_000.0, 1_500.0, 500_000.0))
        assertNull(EntryZone9627.refusal9627(pump, "MOONSHOT", 5_000.0, 1_500.0, 500_000.0))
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
        assertFalse("9672: unchanged 30s hash bucket never skips a decision pass", PassInputs9414.shouldSkipUnchanged9651(mint, fp, "SUPERVISOR", isOpen = false))
        assertFalse("open positions never skip", PassInputs9414.shouldSkipUnchanged9651(mint, fp, "SUPERVISOR", isOpen = true))
        assertFalse("armed fires never skip", PassInputs9414.shouldSkipUnchanged9651(mint, fp, "LAUNCH_RULE_8949", isOpen = false))
        assertFalse("changed evidence never skips", PassInputs9414.shouldSkipUnchanged9651(mint, fp + 1L, "SUPERVISOR", isOpen = false))
    }

    @Test
    fun tapeBuf9652MatchesArrayDequeAcrossOutOfOrderMultiVenueAndWrapAround() {
        val t = com.lifecyclebot.engine.truth.TradeTape8100
        val interner = com.lifecyclebot.engine.truth.MintInterner9650
        val srcId = interner.intern("pumpportal_test_9652")
        val poolA = interner.intern("poolA_9652")
        val poolB = interner.intern("poolB_9652")
        val buf = com.lifecyclebot.engine.truth.TradeTape8100.TapeBuf9652(initialCap = 4, maxCap = 6)
        val dq = kotlin.collections.ArrayDeque<com.lifecyclebot.engine.truth.TradeTape8100.Trade>()

        // Insert out-of-order and mixed venue/priceOnly prints triggering grow() + wrap-around eviction.
        val events = listOf(
            Triple(2_000L, 1.2, poolA),
            Triple(1_000L, 1.0, poolA), // out-of-order earlier
            Triple(3_000L, 1.5, poolB), // different venue
            Triple(4_000L, 1.8, poolA),
            Triple(5_000L, 2.0, poolA),
            Triple(6_000L, 2.2, poolA),
            Triple(7_000L, 2.5, poolA), // evicts 1_000L (maxCap=6)
        )
        for ((idx, ev) in events.withIndex()) {
            val (at, px, pid) = ev
            val po = idx == 4
            val sol = if (po) 0.0 else 0.5 + idx * 0.1
            val qty = if (po) 0.0 else 100.0
            val buy = idx % 2 == 0
            buf.insertOrdered(at, px, sol, buy, po, srcId, pid, at + 10L, qty, false, true)
            val tr = com.lifecyclebot.engine.truth.TradeTape8100.Trade(
                at, px, sol, buy, po, interner.resolve(srcId), interner.resolve(pid), "", at + 10L, qty, false, true,
            )
            if (dq.isEmpty() || dq.last().atMs <= at) dq.addLast(tr) else {
                val sorted = (dq.toList() + tr).sortedBy { it.atMs }
                dq.clear(); dq.addAll(sorted)
            }
            while (dq.size > 6) dq.removeFirst()
        }

        val now = 7_500L
        assertEquals(dq.size, buf.size)
        assertEquals(interner.resolve(t.venueIdLocked9652(buf, true)), t.venueLocked9211(dq, true))
        assertEquals(interner.resolve(t.venueIdLocked9652(buf, false)), t.venueLocked9211(dq, false))
        assertEquals(t.printsOf9211(dq, now, 10_000L), t.printsOf9211(buf, now, 10_000L))
        assertEquals(t.observedOf9211(dq, now, 10_000L), t.observedOf9211(buf, now, 10_000L))
        assertEquals(t.executedCountOf9211(dq, now, 10_000L), t.executedCountOf9211(buf, now, 10_000L))
        assertEquals(t.executedSolOf9352(dq, now, 10_000L), t.executedSolOf9352(buf, now, 10_000L), 1e-12)
        val cmOld = t.chartMarksOf9609(dq, now, 2_000L, 10_000L, 5_000L, 20_000L, 500L)!!
        val cmNew = t.chartMarksOf9609(buf, now, 2_000L, 10_000L, 5_000L, 20_000L, 500L)!!
        assertEquals(cmOld.n, cmNew.n)
        assertEquals(cmOld.newestPx, cmNew.newestPx, 1e-12)
        assertEquals(cmOld.shortPx, cmNew.shortPx, 1e-12)
        assertEquals(cmOld.longPx, cmNew.longPx, 1e-12)
        assertEquals(49L, t.TRADE_BYTES_8289)
    }

    @Test
    fun sigKey9652AndP0AllocRepairsAreWired() {
        val k1 = com.lifecyclebot.engine.truth.TradeTape8100.SigKey9652(7, "sigABC", true)
        val k2 = com.lifecyclebot.engine.truth.TradeTape8100.SigKey9652(7, "sigABC", true)
        val k3 = com.lifecyclebot.engine.truth.TradeTape8100.SigKey9652(7, "sigABC", false)
        assertEquals(k1, k2)
        assertEquals(k1.hashCode(), k2.hashCode())
        assertFalse(k1 == k3)

        val metaSrc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TokenMetaCache.kt").readText()
        assertTrue("birthProof8418 must bind as Long", metaSrc.contains("stmt.bindLong(22, e.birthProof8418.toLong())"))
        val catchSrc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/CatchHead9069.kt").readText()
        assertTrue("CatchHead9069 must cool down on BatchDeferred", catchSrc.contains("DEFER_RETRY_MS_9652"))
        assertTrue("CatchHead9069 must pre-filter before JSONObject", catchSrc.contains("line.contains(\"SAMPLED_ENDPOINT\")"))
        val authSrc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/AuthorityTable8887.kt").readText()
        assertTrue("AuthorityTable8887 must stream JSON via BufferedWriter", authSrc.contains("tmp.bufferedWriter("))
        val memeSrc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/MemeStrategies8546.kt").readText()
        assertTrue("MemeStrategies8546 must distinguish no tape coverage", memeSrc.contains("SIGNED_60S_NO_TAPE_9652"))
        assertTrue("MemeStrategies8546 must distinguish stale signed flow", memeSrc.contains("SIGNED_60S_STALE_9652"))
    }

    @Test
    fun zeroAllocFeatureMathBuyerFlowAndCortexRestoreAreWired9653() {
        val sheetSrc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ToolkitSignalSheet.kt").readText()
        assertTrue("buildLocal8522 must use primitive DoubleArray prices", sheetSrc.contains("val prices = if (nHist == 0) EMPTY_DOUBLES_9671 else DoubleArray(nHist) { hist[it].priceUsd }"))
        assertTrue("buildLocal8522 must use pctMoveTail9653", sheetSrc.contains("private fun pctMoveTail9653("))
        val bfSrc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/market/BuyerFlow8666.kt").readText()
        assertTrue("BuyerFlow8666 must use SigKey9653 instead of string concat", bfSrc.contains("private class SigKey9653("))
        assertTrue("BuyerFlow8666 must guard buyer expiry with oldestBuyerMs", bfSrc.contains("q.oldestBuyerMs != Long.MAX_VALUE"))
        val cortexSrc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/cortex/Cortex7885.kt").readText()
        assertTrue("restorePending must decode directly into primitive DoubleArray", cortexSrc.contains("val tmpRaws = DoubleArray(maxLen)"))

        // Behavioral check: BuyerFlow8666 dedups repeated signed swaps and preserves buyer counts via SigKey9653.
        val mint = "Dedup9653AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
        val t0 = 1_800_000_010_000L
        BuyerFlow8666.note(mint, "WalletA9653", 0.4, true, t0, "sig9653_1", t0)
        BuyerFlow8666.note(mint, "WalletA9653", 0.4, true, t0, "sig9653_1", t0) // duplicate same side
        BuyerFlow8666.note(mint, "WalletB9653", 0.6, true, t0 + 500L, "sig9653_2", t0 + 500L)
        val view = BuyerFlow8666.read(mint, t0 + 1_000L)
        assertNotNull(view)
        assertEquals(2, view!!.distinctBuyers60s)
        assertEquals(1.0, view.netSol60s, 1e-9)
    }

    @Test
    fun zeroDomLogsParserHandlesStandardFramesAndFallsBackOnEscapes9654() {
        val frame = "{\"jsonrpc\":\"2.0\",\"method\":\"logsNotification\",\"params\":{\"result\":{\"value\":{" +
            "\"signature\":\"5sig9654ABC\",\"err\":null,\"logs\":[\"Program log: hi\",\"Program data: G3KpTd7r\"]}}}}"
        val parsed = com.lifecyclebot.network.HeliusCurveTape8354.parseLogsFrame9654(frame)
        assertNotNull(parsed)
        assertEquals("5sig9654ABC", parsed!!.sig)
        assertEquals(listOf("Program log: hi", "Program data: G3KpTd7r"), parsed.logs)
        // Non-null err or escaped char must return null so DOM parser fallback handles it.
        val errFrame = frame.replace("\"err\":null", "\"err\":{\"InstructionError\":[0,\"Custom\"]}")
        assertNull(com.lifecyclebot.network.HeliusCurveTape8354.parseLogsFrame9654(errFrame))
        val escFrame = frame.replace("Program log: hi", "Program log: \\\"hi\\\"")
        assertNull(com.lifecyclebot.network.HeliusCurveTape8354.parseLogsFrame9654(escFrame))
        // superseded by V5.0.9728 — a line that is no event was skipped after the frame was copied out; now it is never copied out
        assertTrue(com.lifecyclebot.network.PumpTx9728.read(frame)!!.trades.isEmpty())
    }

    @Test
    fun zeroAllocSpecialistBridgeFingerprintsAndScopes9655() {
        val bridge = SpecialistBrainBridge7542
        val a = setOf("SHITCOIN", "MOONSHOT")
        val b = emptySet<String>()
        val c = emptySet<String>()
        assertTrue("empty extra scopes must return original Set instance", bridge.mergeScopes9655(a, b, c) === a)
        assertEquals(setOf("SHITCOIN", "MOONSHOT", "EXPRESS", "CORE"), bridge.mergeScopes9655(a, setOf("EXPRESS"), setOf("CORE")))

        // NativeLaneAge8521.fingerprint8521 parity with listOf(...).hashCode()
        val read = com.lifecyclebot.engine.truth.AdmissionBirth8144.Read8144(
            kind = com.lifecyclebot.engine.truth.AdmissionBirth8144.Kind8144.PROVEN_OLDER_THAN,
            birthMs = 1_700_000_000_000L,
            minAgeMs = 12_000L,
            source = "CHAIN_TEST",
        )
        val expectedBirthFp = listOf(read.kind, read.birthMs, read.source, 1_700_000_050_000L - read.minAgeMs).hashCode()
        assertEquals(expectedBirthFp, NativeLaneAge8521.fingerprint8521(read, 1_700_000_050_000L))
        assertEquals(listOf(null, null, null, null).hashCode(), NativeLaneAge8521.fingerprint8521(null, 1_700_000_050_000L))

        val bridgeSrc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/SpecialistBrainBridge7542.kt").readText()
        assertTrue(bridgeSrc.contains("NO_GRADE_TOKENS_9655"))
        assertTrue(bridgeSrc.contains("SpecialistInputParity8527.moonshotInputsHash9655(ts)"))
        assertTrue(bridgeSrc.contains("mergeScopes9655(residentLanes9655, handoff9655, waveReaders9655)"))
        val inputsSrc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/SpecialistMarketInputs8522.kt").readText()
        assertTrue(inputsSrc.contains("h = 31 * h + ts.tokenMap.topHolderConcentrationPct.hashCode()"))
    }

    @Test
    fun incrementalPlaybookCheckpointAndPrimitiveDecodeGraded9656() {
        val statA = com.lifecyclebot.engine.cortex.CortexLedger7885.Stat().also { it.add(25.0, false) }
        val statB = com.lifecyclebot.engine.cortex.CortexLedger7885.Stat().also { it.add(120.0, true) }
        val eps = com.lifecyclebot.engine.cortex.LaneSetupEpisodes8372().frozenSnapshot9310(10_000_000L)
        val full = com.lifecyclebot.engine.cortex.PlaybookCheckpointImage9310(
            linkedMapOf("MOONSHOT" to linkedMapOf("S1" to statA), "EXPRESS" to linkedMapOf("S2" to statB)),
            emptyList(),
            linkedMapOf("MOONSHOT" to linkedMapOf("S1|EARLY" to statA)),
            emptyList(), eps, emptyList(),
        )
        val fullJson = org.json.JSONObject(full.booksText("_timing8094"))
        // Simulate caching MOONSHOT as clean while EXPRESS is dirty
        val cleanImage = com.lifecyclebot.engine.cortex.PlaybookCheckpointImage9310(
            linkedMapOf("EXPRESS" to linkedMapOf("S2" to statB)),
            emptyList(), emptyMap(), emptyList(), eps, emptyList(),
            cachedBookLanes9656 = linkedMapOf("MOONSHOT" to "{\"S1\":\"${statA.encode()}\"}"),
            cachedTimingLanes9656 = linkedMapOf("MOONSHOT" to "{\"S1|EARLY\":\"${statA.encode()}\"}"),
        )
        val encB = cleanImage.encodedDirtyBookLanes9656()
        val encT = cleanImage.encodedDirtyTimingLanes9656()
        val incJson = org.json.JSONObject(cleanImage.booksText("_timing8094", newlyEncodedBooks = encB, newlyEncodedTiming = encT))
        assertEquals(fullJson.getJSONObject("MOONSHOT").toString(), incJson.getJSONObject("MOONSHOT").toString())
        assertEquals(fullJson.getJSONObject("EXPRESS").toString(), incJson.getJSONObject("EXPRESS").toString())
        assertEquals(fullJson.getJSONObject("_timing8094").toString(), incJson.getJSONObject("_timing8094").toString())

        val cortexSrc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/cortex/Cortex7885.kt").readText()
        assertTrue(cortexSrc.contains("val tmpCounts = if (sc != null) IntArray(maxLen) else null"))
        assertTrue(cortexSrc.contains("val tmpScales = if (rs != null) DoubleArray(maxLen * 4 + 3) { Double.NaN } else null"))
        val pbSrc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/cortex/LanePlaybook7907.kt").readText()
        assertTrue(pbSrc.contains("bookLaneRev9656[lane] = (bookLaneRev9656[lane] ?: 0L) + 1L"))
        assertTrue(pbSrc.contains("encodedDirtyBookLanes9656()"))
    }

    @Test
    fun forwardReturnLabelerHotLoopAllocRepairs9657() {
        val src = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/ForwardReturnLabeler7731.kt").readText()
        assertTrue("must use single-lookup markForTick", src.contains("if (hit != null || marksByMint.containsKey(mint)) return hit"))
        assertTrue("must cache LabelEvidence8386.status once", src.contains("val st9657 = LabelEvidence8386.status(o.basis8386.mark, mark8386)"))
        assertTrue("must avoid boxed priorPx Pair", src.contains("val priorPx9657 = o.lastPx"))
        assertFalse("old boxed priorPx Pair must be gone", src.contains("val priorPx7944 = o.lastPx to o.lastPxAtMs"))
        assertTrue("must sort dueUnpriced7737 in place", src.contains("dueUnpriced7737.sortWith { a, b -> java.lang.Long.compare(a.second, b.second) }"))
        assertTrue("Aate8521 contract preserved", src.contains("queueIndependentRefresh8521(o, observed8386, nowMs, dueUnpriced7737)"))
    }

    @Test
    fun cortexLedgerStatAndSeatCompaction9658() {
        val label = com.lifecyclebot.engine.cortex.CortexLedger7885.labelStat8187()
        assertEquals(com.lifecyclebot.engine.cortex.CortexLedger7885.LABEL_CAP_8187, label.cap8187, 0.0)
        assertEquals(com.lifecyclebot.engine.cortex.CortexLedger7885.RUNNER_GROSS_PCT, label.runnerFloor8187, 0.0)
        val def = com.lifecyclebot.engine.cortex.CortexLedger7885.Stat()
        assertEquals(com.lifecyclebot.engine.cortex.CortexLedger7885.LABEL_CAP_8187, def.cap8187, 0.0)
        assertEquals(Double.POSITIVE_INFINITY, def.runnerFloor8187, 0.0)
        val real = com.lifecyclebot.engine.cortex.CortexLedger7885.realisedStat8187()
        assertEquals(Double.POSITIVE_INFINITY, real.cap8187, 0.0)
        assertEquals(Double.POSITIVE_INFINITY, real.runnerFloor8187, 0.0)
        val custom = com.lifecyclebot.engine.cortex.CortexLedger7885.Stat(420.0, 77.0)
        assertEquals(420.0, custom.cap8187, 0.0)
        assertEquals(77.0, custom.runnerFloor8187, 0.0)
        val seat = com.lifecyclebot.engine.cortex.CortexLedger7885.Seat(4)
        // Touching above/below without writing leaves detached copy empty (no empty Stat allocation)
        val emptySide = seat.above
        assertTrue(emptySide.holdsNothing9029())
        val cloned = seat.detached8386()
        assertEquals(0, cloned.sidesMade8924())
        assertEquals(0, cloned.binsMade9029())
    }

    @Test
    fun pendingStreamJson9659AndOccupancyCheck() {
        val raw = """{"epoch":8521,"dict":["v0","v\"1"],"p":[{"k":"m1|L","at":100,"note":"a]b}c"},{"k":"m2|L","at":200}],"g8013":[{"k":"g1"}],"seal8395":[],"bound8076":[{"pid":"p1"}]}"""
        val sec = com.lifecyclebot.engine.cortex.PendingStreamJson9659.scanTopLevel(raw, "epoch")
        assertNotNull(sec)
        assertEquals(8521, sec!!.epoch)
        val dict = org.json.JSONArray(raw.substring(sec.dictStart, sec.dictEnd))
        assertEquals(listOf("v0", "v\"1"), listOf(dict.getString(0), dict.getString(1)))
        val items = ArrayList<String>()
        assertTrue(com.lifecyclebot.engine.cortex.PendingStreamJson9659.forEachArrayElement(raw, sec.pStart, sec.pEnd) { s, e ->
            items.add(org.json.JSONObject(raw.substring(s, e)).getString("k"))
        })
        assertEquals(listOf("m1|L", "m2|L"), items)
        val grades = ArrayList<String>()
        assertTrue(com.lifecyclebot.engine.cortex.PendingStreamJson9659.forEachArrayElement(raw, sec.g8013Start, sec.g8013End) { s, e ->
            grades.add(org.json.JSONObject(raw.substring(s, e)).getString("k"))
        })
        assertEquals(listOf("g1"), grades)
        assertNull(com.lifecyclebot.engine.cortex.PendingStreamJson9659.scanTopLevel("{bad", "epoch"))
        val cortexSrc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/cortex/Cortex7885.kt").readText()
        assertTrue(cortexSrc.contains("PendingStreamJson9659.scanTopLevel(raw, CortexForwardEpoch8521.FIELD)"))
        val botSrc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertFalse(botSrc.contains("if (occupancy6494 in setOf("))
    }

    @Test
    fun internerScaleAndCortexSliceParity9660() {
        val interner = com.lifecyclebot.engine.truth.MintInterner9650
        // Cross the old 16,384 ceiling safely with zero 0-IDs and zero collisions.
        val firstId = interner.intern("Scale9660_0")
        assertTrue(firstId > 0)
        for (i in 1..20_000) {
            val s = "Scale9660_$i"
            val id = interner.intern(s)
            assertTrue("id must stay positive past 16,384 at i=$i", id > 0)
            if (i == 16_384 || i == 20_000) assertEquals(s, interner.resolve(id))
        }
        assertEquals("Scale9660_0", interner.resolve(firstId))
        assertEquals(0, interner.overflowCount9660())

        // SigKey9652 overflowMint9660 keeps distinct mints separate even at mintId=0.
        val ovA = com.lifecyclebot.engine.truth.TradeTape8100.SigKey9652(0, "sigSame", true, "MintA_Overflow")
        val ovB = com.lifecyclebot.engine.truth.TradeTape8100.SigKey9652(0, "sigSame", true, "MintB_Overflow")
        assertFalse("overflow keys for distinct mints must never collide", ovA == ovB)

        // CortexLedger7885 slice parsers: exact IEEE-754 bit equality across edge cases.
        val dblCases = listOf(
            "", "0", "-0", "-0.0", "+0.0", "1", "-123.45678901234", "1e-300", "1E+300",
            "NaN", "Infinity", "-Infinity", "abc", "12.3.4", "999999999999999", "0.1", "0.3",
        )
        for (c in dblCases) {
            val exp = c.toDoubleOrNull() ?: Double.NaN
            val act = com.lifecyclebot.engine.cortex.CortexLedger7885.parseDoubleSlice9650(c, 0, c.length, Double.NaN)
            assertEquals("bit mismatch on '$c'", java.lang.Double.doubleToRawLongBits(exp), java.lang.Double.doubleToRawLongBits(act))
            val expI = c.toIntOrNull() ?: -777
            assertEquals("int mismatch on '$c'", expI, com.lifecyclebot.engine.cortex.CortexLedger7885.parseIntSlice9650(c, 0, c.length, -777))
        }
        for (ic in listOf("2147483647", "2147483648", "-2147483648", "-2147483649")) {
            assertEquals(ic.toIntOrNull() ?: -777, com.lifecyclebot.engine.cortex.CortexLedger7885.parseIntSlice9650(ic, 0, ic.length, -777))
        }
        // Full Stat.decode round-trip (epoch, legacy 4-field, >9-field ignored, empty/zero slices).
        val s1 = com.lifecyclebot.engine.cortex.CortexLedger7885.labelStat8187()
        s1.decode("10.0,250.5,8000.25,2.0,6.0,-0.5,1.5,INDEPENDENT_CURVE_8365,3.0")
        assertEquals(10.0, s1.n, 0.0)
        assertEquals(1.5, s1.witnessed8324, 0.0)
        assertEquals(3.0, s1.shadowWeight8404, 0.0)
        val sLegacy = com.lifecyclebot.engine.cortex.CortexLedger7885.labelStat8187()
        sLegacy.decode("5.0,10.0,30.0,1.0")
        assertEquals(5.0, sLegacy.n, 0.0)
        assertEquals(0.0, sLegacy.wins, 0.0)
        assertEquals(0.0, sLegacy.witnessed8324, 0.0)
        val zeroSample = "0,0.0,0,0,0,0,0,INDEPENDENT_CURVE_8365,0"
        assertTrue(com.lifecyclebot.engine.cortex.CortexLedger7885.zeroEncSlice9650(zeroSample, 0, zeroSample.length))
        assertTrue(com.lifecyclebot.engine.cortex.CortexLedger7885.emptyEncSlice9650("", 0, 0))
    }

    @Test
    fun pendingStreamObjectAndExecutorPools9663() {
        val raw = """{"epoch":5,"_timing8094":{"SHITCOIN":{"A|B":"1,2,3"}},"SHITCOIN":{"X|Y":"4,5,6"},"esc":"x\"y\n\u0041","unpaired8401":["a","b","c"]}"""
        val seenKeys = ArrayList<String>()
        val ok = com.lifecyclebot.engine.cortex.PendingStreamJson9659.forEachObjectEntry(raw, 0, raw.length) { ks, ke, vs, ve ->
            val k = com.lifecyclebot.engine.cortex.PendingStreamJson9659.unescapeJsonString(raw, ks, ke)
            seenKeys.add(k)
            if (k == "esc") {
                assertEquals("x\"y\nA", com.lifecyclebot.engine.cortex.PendingStreamJson9659.decodeStringSlice(raw, vs, ve))
            }
        }
        assertTrue(ok)
        assertEquals(listOf("epoch", "_timing8094", "SHITCOIN", "esc", "unpaired8401"), seenKeys)

        val sec = com.lifecyclebot.engine.cortex.PendingStreamJson9659.scanTopLevel(raw, "epoch")!!
        assertEquals(5, sec.epoch)
        var unpairedCount = 0
        assertTrue(com.lifecyclebot.engine.cortex.PendingStreamJson9659.forEachArrayElement(raw, sec.unpairedStart, sec.unpairedEnd) { _, _ -> unpairedCount++ })
        assertEquals(3, unpairedCount)

        assertFalse(com.lifecyclebot.engine.cortex.PendingStreamJson9659.forEachObjectEntry("{bad", 0, 4) { _, _, _, _ -> })
        assertFalse(com.lifecyclebot.engine.cortex.PendingStreamJson9659.forEachObjectEntry("{\"a\":\"unterminated", 0, 18) { _, _, _, _ -> })

        assertNotNull(com.lifecyclebot.util.AppDispatchers.lowPriorityPersistence)
        assertNotNull(com.lifecyclebot.util.AppDispatchers.lowPriorityResearch)
    }

    @Test
    fun liveDataFixes9664() {
        // SellRouteRace8083.urgent must cover PROFIT_LOCK / GREEN_FLOOR / FLUID_STOP (7yV9JzdV / 8rqMjfUc).
        assertTrue(com.lifecyclebot.engine.sell.SellRouteRace8083.urgent(
            "COINEXIT_9452_PROFIT_LOCK_GREEN_FLOOR_8363_9499_1797837083668_4", drain = false, fastLand = false))
        assertTrue(com.lifecyclebot.engine.sell.SellRouteRace8083.urgent(
            "RAPID_FLUID_STOP", drain = false, fastLand = false))
        assertFalse(com.lifecyclebot.engine.sell.SellRouteRace8083.urgent(
            "TAKE_PROFIT_T1", drain = false, fastLand = false))

        // KeylessRpc8359 caps publicnode at 10 accounts while keeping paid/mainnet-beta at MAX_KEYS_8359.
        assertEquals(10, com.lifecyclebot.network.KeylessRpc8359.maxAccountsForHost9664("https://solana-rpc.publicnode.com"))
        assertEquals(com.lifecyclebot.network.KeylessRpc8359.MAX_KEYS_8359,
            com.lifecyclebot.network.KeylessRpc8359.maxAccountsForHost9664("https://mainnet.helius-rpc.com/?api-key=x"))
        assertEquals(com.lifecyclebot.network.KeylessRpc8359.MAX_KEYS_8359,
            com.lifecyclebot.network.KeylessRpc8359.maxAccountsForHost9664("https://api.mainnet-beta.solana.com"))
    }

    @Test
    fun repairs9675SourceContracts() {
        // 9675: PumpLanding8288 and SellRouteVenueProbe8144 must not fall back to CallerRunsPolicy on saturation.
        val pumpLanding = src("engine/PumpLanding8288.kt")
        assertFalse(pumpLanding.contains("CallerRunsPolicy"))
        assertTrue(pumpLanding.contains("AbortPolicy"))
        val venueProbe = src("engine/sell/SellRouteVenueProbe8144.kt")
        assertFalse(venueProbe.contains("CallerRunsPolicy"))
        assertTrue(venueProbe.contains("AbortPolicy"))

        // 9675: HeldHotMarkAuthority7419 whole-book deadline gives 9669's 950ms provider deadline headroom.
        val held = src("engine/truth/HeldHotMarkAuthority7419.kt")
        assertTrue(held.contains("BATCH_FANOUT_DEADLINE_MS_7510 = 2_000L"))

        // 9675: Contradicted catastrophe marks clear unbroadcast telemetry without disarming safety latches.
        val bot = src("engine/BotService.kt")
        assertTrue(bot.contains("invalidateUnbroadcastSignal8521(mint, positionId)"))

        // 9675: EntryZone9627 fluid floor remains configurable [$2k, $50k] with narrower internal visibility.
        assertEquals(2_000.0, com.lifecyclebot.engine.truth.EntryZone9627.activePumpFloorUsd9673(), 0.0)
    }

    @Test
    fun nullSectionsAndManagedNetClamp9668() {
        val raw = """{"forwardEpoch8521":1,"dict":null,"p":[],"outcomes8372":null,"cold8372":null,"g8013":null,"seal8395":null,"bound8076":null}"""
        val sec = com.lifecyclebot.engine.cortex.PendingStreamJson9659.scanTopLevel(raw, "forwardEpoch8521")
        assertNotNull(sec)
        assertEquals(1, sec!!.epoch)
        assertEquals(-1, sec.dictStart)
        assertTrue(sec.pStart >= 0)
        assertEquals(-1, sec.outcomesStart)
        assertEquals(-1, sec.coldStart)
        assertEquals(-1, sec.g8013Start)
        assertEquals(-1, sec.sealStart)
        assertEquals(-1, sec.boundStart)

        // Spot loss after subtracting round-trip cost must never go below -100.0% (2A8Bnr -102.06% regression).
        val t0 = 1_797_800_000_000L
        // V5.0.9698 — the fill is the first print ENTRY_DELAY_MS_9248 after the decision, so the crash has to follow it.
        val fill = t0 + com.lifecyclebot.engine.truth.EdgeTruth9248.ENTRY_DELAY_MS_9248
        val crash = listOf(t0 to 1.0, fill to 1.0, fill + 1_000L to 0.001, fill + 5_000L to 0.001)
        val net = com.lifecyclebot.engine.truth.EdgeTruth9248.managedNet9248(crash, t0)
        assertNotNull(net)
        assertEquals("a total loss plus its cost stops at -100 %", -100.0, net!!, 0.0)
    }

    @Test
    fun arenaHandoffAnd9669Regressions() {
        // ARENA forensic fixture (mcap=$9,046, liq=$14,304, top10=15.7%, cost=3.7%):
        // both MOONSHOT and EXPRESS qualified, EXPRESS handoff expired without reaching FDG.
        val t0 = 1_797_800_000_000L
        val emitted = com.lifecyclebot.engine.truth.AdmissionHandoff8144.Handoff8144(
            mint = "ARENA_REGRESSION_MINT_9669",
            from = "MOONSHOT",
            named = "EXPRESS",
            reason = "PHASE_HANDOFF_8136_EXPANDING_TO_EXPRESS",
            emittedAtMs = t0,
        )
        val reads = listOf(
            com.lifecyclebot.engine.truth.AdmissionHandoff8144.LaneRead8144("MOONSHOT", eligible = true, score = 78, reason = "QUALIFIED"),
            com.lifecyclebot.engine.truth.AdmissionHandoff8144.LaneRead8144("EXPRESS", eligible = true, score = 81, reason = "QUALIFIED"),
        )
        val qualified = com.lifecyclebot.engine.truth.AdmissionHandoff8144.onNative8144(emitted, reads, t0 + 1_000L)
        assertEquals("EXPRESS", qualified.receiver)
        assertEquals(com.lifecyclebot.engine.truth.AdmissionHandoff8144.State8144.RECEIVER_QUALIFIED, qualified.state)
        assertEquals("NAMED_QUALIFIED", qualified.verdict)

        // If EXPRESS never reaches FDG before TTL, expiry must be honest (never silently reported as success).
        val expired = com.lifecyclebot.engine.truth.AdmissionHandoff8144.expire8144(
            qualified, t0 + com.lifecyclebot.engine.truth.AdmissionHandoff8144.HANDOFF_TTL_MS_8144 + 1_000L)
        assertEquals(com.lifecyclebot.engine.truth.AdmissionHandoff8144.State8144.EXPIRED_NOT_EVALUATED, expired.state)
        assertEquals("QUALIFIED_EXPRESS_NEVER_REACHED_FDG", expired.verdict)

        // 9669: PROFIT_LOCK_GREEN_FLOOR / COINEXIT_9452_PROFIT_LOCK_* bypass soft backoff in CloseLease too.
        assertTrue(com.lifecyclebot.engine.sell.CloseLease.urgentProfitCapture7965("PROFIT_LOCK_GREEN_FLOOR"))
        assertTrue(com.lifecyclebot.engine.sell.CloseLease.urgentProfitCapture7965("COINEXIT_9452_PROFIT_LOCK_GREEN_FLOOR_8363_9499_1"))
        assertFalse(com.lifecyclebot.engine.sell.CloseLease.urgentProfitCapture7965("RAPID_FLUID_STOP"))

        // 9669: benchmark KEEP_8584 stays pinned at 0.55 while live cold-start default uses proven 0.70.
        assertEquals(0.55, com.lifecyclebot.engine.RunnerDoctrine8584.KEEP_8584, 0.0)
        assertEquals(0.70, com.lifecyclebot.engine.RunnerDoctrine8584.DEFAULT_LIVE_KEEP_9669, 0.0)
        assertEquals(0.70, com.lifecyclebot.engine.RunnerDoctrine8584.liveKeep9135("SHITCOIN"), 0.0)
    }

    @Test
    fun executorIsolationAndAbortPolicy9674() {
        // 9674: live market/cost auxiliary feeds, slow heavy IO, durable ledger writes, and offline research
        // must sit on four distinct pools so slow LLM/replay or report generation cannot starve live/ledger work.
        val live = com.lifecyclebot.util.AppDispatchers.liveMarketAux
        val heavy = com.lifecyclebot.util.AppDispatchers.lowPriorityHeavyIo
        val persist = com.lifecyclebot.util.AppDispatchers.lowPriorityPersistence
        val research = com.lifecyclebot.util.AppDispatchers.lowPriorityResearch
        assertTrue(live !== research && live !== persist && live !== heavy)
        assertTrue(heavy !== persist && heavy !== research && persist !== research)

        // 9674: QuoteHedge9116 must never run rejected tasks on the calling thread via CallerRunsPolicy.
        com.lifecyclebot.network.QuoteHedge9116.resetForTest9116()
        val callerRan = java.util.concurrent.atomic.AtomicBoolean(false)
        val fullExec = java.util.concurrent.ThreadPoolExecutor(
            1, 1, 0L, java.util.concurrent.TimeUnit.SECONDS,
            java.util.concurrent.SynchronousQueue<Runnable>(),
            java.util.concurrent.ThreadPoolExecutor.AbortPolicy(),
        )
        val gate = java.util.concurrent.CountDownLatch(1)
        try {
            fullExec.submit { gate.await() }
            try {
                com.lifecyclebot.network.QuoteHedge9116.race9116(
                    primary = { callerRan.set(true); "primary" },
                    secondary = { callerRan.set(true); "secondary" },
                    hedgeAfterMs = 10L,
                    deadlineMs = 200L,
                    exec = fullExec,
                )
                fail("expected RejectedExecutionException when executor is saturated")
            } catch (_: java.util.concurrent.RejectedExecutionException) {
                assertFalse(callerRan.get())
                assertTrue(com.lifecyclebot.network.QuoteHedge9116.statusLine9116().contains("rejected=2"))
            }
        } finally {
            gate.countDown()
            fullExec.shutdownNow()
        }
    }

    @Test
    fun abortPolicySafetyAnd8502NoRetry9676() {
        // 9676: PreBuyRead9163 must return Double.NaN (unknown), never 0.0, when rejected on saturation.
        val preBuySrc = src("engine/PreBuyRead9163.kt")
        assertTrue(preBuySrc.contains("completedFuture(Double.NaN)"))
        assertFalse(preBuySrc.contains("completedFuture(0.0)"))

        // 9676: JupiterApi nested v2/v6 hedge uses a dedicated nestedPool9676 so 4 concurrent buys cannot self-starve.
        val jupSrc = src("network/JupiterApi.kt")
        assertTrue(jupSrc.contains("exec = QuoteHedge9116.nestedPool9676"))
        assertTrue(src("network/QuoteHedge9116.kt").contains("internal val nestedPool9676"))

        // 9676: ProcessorAmountPlanner uses resolveForExitNoRetry9676 (no duplicate whole-wallet RPC) and surfaces Resolution cause.
        val planner = src("engine/ProcessorAmountPlanner.kt")
        assertTrue(planner.contains("resolveForExitNoRetry9676(ts.mint, wallet, reason)"))
        assertTrue(planner.contains("BALANCE_UNKNOWN_8502:\$cause"))
        assertEquals(
            com.lifecyclebot.engine.sell.SellAmountAuthority.Resolution.Unknown,
            com.lifecyclebot.engine.sell.SellAmountAuthority.resolveForExitNoRetry9676(
                "NoRetryUnknown9677AAAAAAAAAAAAAAAAAAAAAAAAAA",
                null,
                "PROFIT_LOCK",
            ),
        )
    }
}
