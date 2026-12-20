package com.lifecyclebot.engine

import android.content.Context
import android.content.SharedPreferences
import com.lifecyclebot.engine.truth.EconomicCheckpointCodec9324
import com.lifecyclebot.engine.truth.EconomicEventSchema6464
import java.math.BigInteger
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.stubbing.Answer

/** Complete production store with real files; only Android Context/preferences are adapted. */
class Aate9324EconomicCheckpointTest {
    private val owner = EconomicEventSchema6464
    private val raw = BigInteger.valueOf(1_000_000_000L)
    private val targetMint = "carry-target-9324"

    private fun buy(id: String, mint: String = id, at: Long = 1L, quantity: BigInteger = raw,
                    cost: Double = .001, price: Double = .1) = EconomicEventSchema6464.Buy(
        at, "paper", id, mint, "TEST", "buy-$id-$at", cost, .000001, quantity, price,
        9, 9, "CRYPTO_ALT", "CRYPTO_ALT")

    private fun sell(id: String, mint: String = id, at: Long = 2L, quantity: BigInteger = raw,
                     remaining: BigInteger = BigInteger.ZERO, basis: Double = .001) = EconomicEventSchema6464.Sell(
        at, "paper", id, mint, "TEST", "sell-$id-$at", remaining.signum() > 0, quantity,
        basis, basis * 1.1, .000001, basis * 1.1 - .000001, basis * .1, 10.0,
        remaining, remaining.toDouble() / raw.toDouble() * .001, .11, 100.0)

    private fun io(): ExecutorService = owner.javaClass.getDeclaredField("ioExecutor6558")
        .apply { isAccessible = true }.get(owner) as ExecutorService

    private fun drain() { io().submit {}.get(20, TimeUnit.SECONDS) }

    private fun append(event: EconomicEventSchema6464.Event) {
        val method = owner.javaClass.getDeclaredMethod("appendBounded", EconomicEventSchema6464.Event::class.java,
            Boolean::class.javaPrimitiveType, java.lang.Long::class.java).apply { isAccessible = true }
        assertEquals(true, method.invoke(owner, event, true, null))
    }

    private inner class Fixture : AutoCloseable {
        val dir = Files.createTempDirectory("economic-checkpoint9324").toFile()
        val log = dir.resolve("economic_events_6486.ndjson")
        private val stores = mutableMapOf<String, SharedPreferences>()
        val context: Context = mock(Context::class.java, Answer { call -> when (call.method.name) {
            "getApplicationContext" -> call.mock
            "getFilesDir" -> dir
            "getSharedPreferences" -> stores.getOrPut(call.arguments[0] as String) { preferences(call.arguments[0] as String) }
            else -> org.mockito.Answers.RETURNS_DEFAULTS.answer(call)
        } })

        private fun preferences(name: String): SharedPreferences {
            val file = dir.resolve("$name.prefs.json")
            val data = linkedMapOf<String, String>()
            if (file.exists()) JSONObject(file.readText()).let { j -> for (key in j.keys()) data[key] = j.getString(key) }
            return mock(SharedPreferences::class.java, Answer { call -> when (call.method.name) {
                "getAll" -> data.toMap()
                "getString" -> data[call.arguments[0]] ?: call.arguments[1]
                "edit" -> {
                    val pending = linkedMapOf<String, String?>()
                    mock(SharedPreferences.Editor::class.java, Answer { edit -> when (edit.method.name) {
                        "putString" -> { pending[edit.arguments[0] as String] = edit.arguments[1] as String?; edit.mock }
                        "remove" -> { pending[edit.arguments[0] as String] = null; edit.mock }
                        "commit", "apply" -> {
                            for ((key, value) in pending) if (value == null) data.remove(key) else data[key] = value
                            file.writeText(JSONObject(data as Map<*, *>).toString())
                            if (edit.method.name == "commit") true else null
                        }
                        else -> org.mockito.Answers.RETURNS_DEFAULTS.answer(edit)
                    } })
                }
                else -> org.mockito.Answers.RETURNS_DEFAULTS.answer(call)
            } })
        }

        fun seed(rows: List<EconomicEventSchema6464.Event>) {
            log.bufferedWriter().use { out -> rows.forEach { out.appendLine(EconomicEventSchema6464.encode6486(it)) } }
        }

        fun boot() { drain(); owner.resetForTest(); stores.clear(); owner.init6486(context) }

        fun legacyCarry(carry: EconomicEventSchema6464.ReplayCarry6489): String {
            val text = EconomicCheckpointCodec9324.encodeCarry(carry).toString()
            context.getSharedPreferences("canonical_economic_events_6486", Context.MODE_PRIVATE).edit()
                .putString("replay_carry_6489", text).commit()
            return text
        }

        override fun close() { drain(); owner.resetForTest(); dir.deleteRecursively() }
    }

    private fun closedSeed(): List<EconomicEventSchema6464.Event> = buildList {
        for (i in 0 until 4096) {
            val id = "closed-$i"
            val mint = if (i == 58) targetMint else id
            add(buy(id, mint, 100L + i * 2)); add(sell(id, mint, 101L + i * 2))
        }
    }

    private fun later(count: Int, start: Int = 0) {
        for (i in start until start + count) append(buy("later-$i", at = 100_000L + i))
    }

    @Test fun restartBeforeCompactionDoesNotFoldTheSamePrefixTwice() = Fixture().use { f ->
        f.seed(closedSeed()); f.boot(); later(117); drain()
        val first = owner.replayFrame9324()
        assertEquals(raw, first.carry.perMintQty[targetMint])
        assertEquals(listOf("closed-58"), first.exactLots.keys.toList())
        assertEquals(.001, first.exactLots.getValue("closed-58").remainingCostBasisSol, 0.0)
        assertTrue(first.provenanceComplete)
        @Suppress("UNCHECKED_CAST")
        assertThrows(UnsupportedOperationException::class.java) { (first.events as MutableList<EconomicEventSchema6464.Event>).clear() }
        repeat(2) {
            f.boot()
            val restored = owner.replayFrame9324()
            assertEquals(first.carry, restored.carry)
            assertEquals(first.exactLots, restored.exactLots)
            assertEquals(first.events, restored.events)
            assertTrue(restored.provenanceComplete)
        }
    }

    @Test fun compactionAndSubsequentAppendRestoreOneCoherentPrefixAndTail() = Fixture().use { f ->
        f.seed(closedSeed()); f.boot(); later(512); drain()
        assertEquals(8193, f.log.readLines().size)
        assertEquals(512L, JSONObject(f.log.useLines { it.first() }).getLong("through"))
        later(1, 512); drain()
        val before = owner.replayFrame9324()
        f.boot()
        assertEquals(before.carry, owner.replayFrame9324().carry)
        assertEquals(before.exactLots, owner.replayFrame9324().exactLots)
        assertEquals(before.events, owner.replayFrame9324().events)
        assertEquals(8192, owner.snapshot().size)
    }

    @Test fun tiedAndLateSourceClocksDoNotMoveTheStorageFrontier() = Fixture().use { f ->
        f.seed(closedSeed()); f.boot()
        append(buy("late-A", at = 5L)); append(buy("late-B", at = 5L)); append(buy("late-C", at = 2L))
        drain()
        val before = owner.replayFrame9324()
        f.boot()
        val after = owner.replayFrame9324()
        assertEquals(before.events, after.events)
        assertEquals(before.carry, after.carry)
        assertEquals(listOf("late-C", "late-B", "late-A"), after.events.take(3).map { it.positionId })
        assertEquals(listOf(2L, 5L, 5L), after.events.take(3).map { it.atMs })
    }

    @Test fun additionalBuyFillsAndPartialsRetainOriginalReceiptsAndExactLotIdentity() = Fixture().use { f ->
        val first = buy("A", targetMint, 1L)
        val second = buy("A", targetMint, 2L, raw / BigInteger.TWO, .0005, .2)
        val partial = sell("A", targetMint, 3L, raw / BigInteger.TWO, raw, .0005)
        val prefix = listOf(first, second, partial)
        f.seed(prefix + List(8192) { buy("tail-$it", at = 100L + it) }); f.boot()
        val lot = owner.replayFrame9324().exactLots.getValue("A")
        assertEquals(prefix, lot.prefixEvents)
        assertEquals(raw * BigInteger.valueOf(3) / BigInteger.TWO, lot.originalQtyRaw)
        assertEquals(raw, lot.remainingQtyRaw)
        assertEquals(.001, lot.remainingCostBasisSol, 1e-15)
        assertEquals("CRYPTO_ALT", lot.assetClassTag)
        assertEquals(1L, lot.openedAtMs)
        assertEquals(.2, (lot.prefixEvents[1] as EconomicEventSchema6464.Buy).fillPrice, 0.0)
        f.boot()
        assertEquals(lot, owner.replayFrame9324().exactLots.getValue("A"))
    }

    @Test fun aClosedPrefixLotDoesNotMergeIntoTheSameMintReentry() = Fixture().use { f ->
        val prefix = listOf(buy("A", targetMint, 1), sell("A", targetMint, 2), buy("B", targetMint, 3, raw * BigInteger.TWO, .002))
        f.seed(prefix + List(8192) { buy("tail-$it", at = 100L + it) }); f.boot()
        val frame = owner.replayFrame9324()
        assertFalse(frame.exactLots.containsKey("A"))
        assertEquals(setOf("B"), frame.exactLots.keys)
        assertEquals(raw * BigInteger.TWO, frame.exactLots.getValue("B").remainingQtyRaw)
        assertEquals(listOf(prefix.last()), frame.exactLots.getValue("B").prefixEvents)
    }

    @Test fun nonzeroLegacyCarryKeepsOriginalBytesAmountsAndUnavailableIdentity() = Fixture().use { f ->
        f.seed(closedSeed())
        val original = f.log.readBytes()
        val legacy = EconomicEventSchema6464.ReplayCarry6489(true, .12, .002, -.03, .004,
            mapOf(targetMint to raw * BigInteger.TWO), mapOf(targetMint to .002), mapOf(targetMint to 9), mapOf(targetMint to 9))
        val rawCarry = f.legacyCarry(legacy)
        f.boot()
        val frame = owner.replayFrame9324()
        assertFalse(frame.provenanceComplete)
        assertEquals("LEGACY_CARRY_FRONTIER_UNAVAILABLE", frame.provenanceReason)
        assertEquals(legacy, frame.carry)
        assertEquals(legacy, frame.legacyUnattributed)
        assertTrue(frame.exactLots.isEmpty())
        assertArrayEquals(original, f.dir.resolve(f.log.name + ".legacy-before-9324").readBytes())
        assertEquals(rawCarry, JSONObject(f.dir.resolve(f.log.name + ".legacy-carry-before-9324.json").readText()).getString("rawCarry"))
        f.boot()
        assertEquals(frame.carry, owner.replayFrame9324().carry)
        assertEquals(frame.legacyUnattributed, owner.replayFrame9324().legacyUnattributed)
        assertFalse(owner.replayFrame9324().provenanceComplete)
    }

    @Test fun malformedAndTruncatedCheckpointsStayUnavailableWithoutRewritingTheirBytes() = Fixture().use { f ->
        f.seed(closedSeed()); f.boot(); drain()
        val valid = f.log.readLines()
        for (bad in listOf(valid.first().take(valid.first().length / 2), (valid.dropLast(1)).joinToString("\n") + "\n")) {
            owner.resetForTest(); f.log.writeText(bad)
            val bytes = f.log.readBytes()
            assertThrows(IllegalStateException::class.java) { owner.init6486(f.context) }
            assertFalse(owner.isReady8521())
            assertFalse(owner.replayFrame9324().provenanceComplete)
            assertThrows(IllegalStateException::class.java) { owner.init6486(f.context) }
            drain()
            assertArrayEquals(bytes, f.log.readBytes())
        }
    }

    @Test fun failedAtomicReplacementRetainsThePreviousCompleteFileForRestart() = Fixture().use { f ->
        f.seed(closedSeed()); f.boot(); later(1); drain()
        val beforeBytes = f.log.readBytes()
        val expected = owner.replayFrame9324()
        val blocked = f.dir.resolve(f.log.name + ".tmp").apply { mkdir() }
        blocked.resolve("occupied").writeText("prevent output replacement")
        val method = owner.javaClass.getDeclaredMethod("queueCheckpoint9324").apply { isAccessible = true }
        method.invoke(owner); drain()
        assertArrayEquals(beforeBytes, f.log.readBytes())
        blocked.deleteRecursively()
        f.boot()
        assertEquals(expected.carry, owner.replayFrame9324().carry)
        assertEquals(expected.events, owner.replayFrame9324().events)
    }

    @Test fun currentRunScalarOffsetsStayExactAndCheckpointWithTheirUnchangedTail() = Fixture().use { f ->
        f.boot()
        assertTrue(owner.establishReplayCarry6489(.25, 0.0, .02, .001, emptyMap(), emptyMap()))
        append(buy("current", at = 100)); drain()
        assertTrue(owner.replayFrame9324().provenanceComplete)
        val first = owner.replayFrame9324()
        // Once the coherent file is authoritative, obsolete preference carry cannot override it.
        f.context.getSharedPreferences("canonical_economic_events_6486", Context.MODE_PRIVATE).edit()
            .putString("replay_carry_6489", "truncated obsolete preference").commit()
        f.boot()
        assertEquals(first.carry, owner.replayFrame9324().carry)
        assertTrue(owner.replayFrame9324().provenanceComplete)
        assertTrue(owner.reconcileReplayCarry6498(owner.version(), .01, 0.0, .003, .0001, emptyMap(), emptyMap()))
        drain()
        val adjusted = owner.replayFrame9324()
        f.boot()
        assertEquals(adjusted.carry, owner.replayFrame9324().carry)
        assertEquals(adjusted.events, owner.replayFrame9324().events)
        assertTrue(owner.replayFrame9324().provenanceComplete)
    }

    @Test fun queuedOldGenerationWritesCannotAppendIntoAReinitializedStore() = Fixture().use { f ->
        f.boot()
        val entered = CountDownLatch(1); val release = CountDownLatch(1)
        io().submit { entered.countDown(); check(release.await(10, TimeUnit.SECONDS)) }
        assertTrue(entered.await(2, TimeUnit.SECONDS))
        try {
            append(buy("old", at = 100))
            owner.resetForTest()
            owner.init6486(f.context)
            append(buy("new", at = 200))
        } finally { release.countDown() }
        drain(); f.boot()
        assertEquals(listOf("new"), owner.snapshot().map { it.positionId })
        assertTrue(owner.replayFrame9324().provenanceComplete)
    }

    @Test fun onlyARestoredLiveBuyMayAcknowledgeTheExactJournalRow() = Fixture().use { f ->
        val receipt = buy("lot", targetMint).copy(mode = "live", lane = "EXPRESS", assetClassTag = "SOLANA_TOKEN",
            idempotencyKey = "buy_live_tx_signature")
        f.boot()
        append(receipt)
        drain()
        assertNull(owner.restoredBuy9644("lot", "signature"))
        f.boot()
        assertEquals(receipt, owner.restoredBuy9644("lot", "signature"))
        assertNull(owner.restoredBuy9644("reentry", "signature"))
        assertNull(owner.restoredBuy9644("lot", "another"))
        owner.resetForTest()
        assertNull(owner.restoredBuy9644("lot", "signature"))
        f.seed(listOf(receipt.copy(mode = "paper")))
        f.boot()
        assertNull(owner.restoredBuy9644("lot", "signature"))
    }
}
