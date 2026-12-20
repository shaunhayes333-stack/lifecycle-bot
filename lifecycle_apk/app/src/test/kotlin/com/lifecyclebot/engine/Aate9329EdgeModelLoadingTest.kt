package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.EdgeModel8537
import com.lifecyclebot.engine.truth.ForwardLabelRecipe9043
import com.lifecyclebot.engine.truth.FrozenEdgeTarget9043
import com.lifecyclebot.engine.truth.LabelSight9204
import com.lifecyclebot.engine.truth.Mind8746
import com.lifecyclebot.engine.truth.PocketLedger8610
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.DataInputStream
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** Real decoder, model, label delivery and writer; the ports only hold or reject the load's IO boundary. */
class Aate9329EdgeModelLoadingTest {
    private lateinit var directory: File
    private val releases = CopyOnWriteArrayList<CountDownLatch>()
    private val workers = CopyOnWriteArrayList<Thread>()
    private val queued = CopyOnWriteArrayList<Runnable>()
    private val errors = CopyOnWriteArrayList<Throwable>()
    private val at = 1_800_000_000_000L
    private fun modelFile() = File(directory, "edge_model_8722.bin")
    private fun datasetFile() = File(directory, "edge_dataset_8537.jsonl")
    private fun token() = TokenState(mint = "load9329pump", symbol = "LOAD", source = "PUMP_PORTAL",
        lastLiquidityUsd = 20_000.0, lastMcap = 80_000.0)
    private fun raw(lane: String = "SHITCOIN") = EdgeModel8537.Raw(lane, "PUMP_PORTAL", 20_000.0, 80_000.0,
        12.0, 30.0, 0.8, 10.0, 60.0, 3.0, 20.0, 60.0, 15.0, "IGNITION", 40.0, 5.0,
        ext = doubleArrayOf(4.0, Double.NaN, 7.0))
    private fun recipe(t: Long): String {
        val play = ForwardLabelRecipe9043.Play(15.0, listOf(20.0 to 0.5, 40.0 to 0.5))
        return ForwardLabelRecipe9043(t, play, play, play, true, true, 1_000L, 500L, 1.0, 15.0, 0.65).json9043().toString()
    }
    private fun snap(mint: String = "label9329pump", lane: String = "SHITCOIN", t: Long = at): EdgeModel8537.Snap {
        val r = raw(lane)
        return EdgeModel8537.Snap(r, EdgeModel8537.vectorOf(r), 3.25, "GLOBAL", t, mint, true,
            PocketLedger8610.targetHorizon(lane), targetStopPct9043 = 15.0,
            targetRecipe9043 = FrozenEdgeTarget9043.RECIPE, targetStopBasis9043 = "LANE_POLICY", labelRecipe9043 = recipe(t))
    }
    private fun worker(body: () -> Unit): Thread = Thread {
        try { body() } catch (error: Throwable) { errors += error }
    }.also { workers += it; it.start() }
    private fun latch() = CountDownLatch(1).also { releases += it }
    private fun drain() { repeat(2) { EdgeModel8537.ioForTest9329 {}.get(5, TimeUnit.SECONDS) } }
    private fun count(): Long = DataInputStream(modelFile().inputStream()).use {
        assertEquals(EdgeModel8537.DIM, it.readInt()); assertEquals(EdgeModel8537.MODEL_EPOCH_8642, it.readInt())
        it.readDouble(); it.readLong()
    }
    private fun fixture(rows: Int = 12) {
        EdgeModel8537.coldLoadForTest9329(directory)
        EdgeModel8537.saveNow(); drain()
        repeat(rows) { EdgeModel8537.learnRawForTest8537(raw(), -8.0) }
        EdgeModel8537.saveNow(); drain()
        assertEquals(rows.toLong(), count())
    }
    @Before fun setUp() {
        directory = Files.createTempDirectory("aate-edge-load-9329-").toFile()
        drain()
        EdgeModel8537.clearLoadPortsForTest9329()
    }
    @After fun tearDown() {
        releases.forEach { it.countDown() }
        queued.forEach { it.run() }
        workers.forEach { it.join(5_000L); assertFalse("worker must finish", it.isAlive) }
        drain()
        EdgeModel8537.clearLoadPortsForTest9329()
        directory.deleteRecursively()
        if (errors.isNotEmpty()) throw AssertionError("worker failure", errors.first())
    }

    @Test fun coldReadersReturnWhileOneRestoreOwnsTheModelMonitor() {
        fixture()
        val entered = CountDownLatch(1); val release = latch(); val reads = AtomicInteger()
        EdgeModel8537.coldLoadForTest9329(directory, beforeRead = {
            reads.incrementAndGet(); entered.countDown(); check(release.await(5, TimeUnit.SECONDS))
        })
        val done = CountDownLatch(1); val elapsed = AtomicReference<Long>()
        worker {
            val start = System.nanoTime()
            try { assertTrue(EdgeModel8537.quietVerdicts8869(token(), listOf("SHITCOIN", "CORE"), at).isEmpty()) }
            finally {
                elapsed.set(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start))
                println("9329 cold reader elapsed ${elapsed.get()} ms; load release count=${release.count}")
                done.countDown()
            }
        }
        assertTrue("real decoder must own the monitor", entered.await(2, TimeUnit.SECONDS))
        assertTrue("a decision cannot await the held restore", done.await(1, TimeUnit.SECONDS))
        val others = CountDownLatch(1)
        worker {
            repeat(20) {
                assertNull(EdgeModel8537.verdict(token(), "CORE", 5.0, at))
                assertTrue(EdgeModel8537.quietVerdicts8869(token(), listOf("CORE"), at).isEmpty())
                assertTrue(EdgeModel8537.statusLine().contains("authority=UNAVAILABLE"))
                assertTrue(EdgeModel8537.seenLine9204().contains("records=UNKNOWN"))
            }
            others.countDown()
        }
        assertTrue("all cold readers must avoid the loading monitor", others.await(1, TimeUnit.SECONDS))
        assertEquals(1, reads.get()); assertEquals("LOADING", EdgeModel8537.loadState9329())
        println("9329 cold decision returned in ${elapsed.get()} ms while restore remained held")
        release.countDown(); drain()
        assertEquals("RESTORED", EdgeModel8537.loadState9329())
    }

    @Test fun rejectedSubmissionReleasesOwnershipAndRetriesWithoutLosingTheFile() {
        fixture(); val bytes = modelFile().readBytes(); val submitted = AtomicInteger()
        EdgeModel8537.coldLoadForTest9329(directory, submit = {
            if (submitted.incrementAndGet() == 1) throw java.util.concurrent.RejectedExecutionException("fixture")
            queued += it
        })
        assertTrue(EdgeModel8537.quietVerdicts8869(token(), listOf("CORE"), at).isEmpty())
        assertEquals("NOT_STARTED", EdgeModel8537.loadState9329())
        assertTrue(EdgeModel8537.quietVerdicts8869(token(), listOf("CORE"), at).isEmpty())
        assertEquals(2, submitted.get()); assertEquals(1, queued.size)
        queued.single().run(); drain()
        assertEquals("RESTORED", EdgeModel8537.loadState9329())
        assertArrayEquals(bytes, modelFile().readBytes())
    }

    @Test fun queuedThenThrowCancelsOnlyTheUnstartedAttempt() {
        fixture(); val submitted = AtomicInteger(); val reads = AtomicInteger()
        EdgeModel8537.coldLoadForTest9329(directory, submit = {
            queued += it
            if (submitted.incrementAndGet() == 1) throw java.util.concurrent.RejectedExecutionException("queued then threw")
        }, beforeRead = { reads.incrementAndGet() })
        EdgeModel8537.quietVerdicts8869(token(), listOf("CORE"), at)
        EdgeModel8537.quietVerdicts8869(token(), listOf("CORE"), at)
        assertEquals(2, queued.size)
        queued[0].run(); assertEquals(0, reads.get()); assertEquals("LOADING", EdgeModel8537.loadState9329())
        queued[1].run(); drain()
        assertEquals(1, reads.get()); assertEquals("RESTORED", EdgeModel8537.loadState9329())
    }

    @Test fun startedThenThrowKeepsTheRunningRestoreClaim() {
        fixture(); val entered = CountDownLatch(1); val release = latch(); val submitted = AtomicInteger()
        EdgeModel8537.coldLoadForTest9329(directory, submit = { task ->
            submitted.incrementAndGet(); worker { task.run() }
            check(entered.await(2, TimeUnit.SECONDS))
            throw java.util.concurrent.RejectedExecutionException("already started")
        }, beforeRead = { entered.countDown(); check(release.await(5, TimeUnit.SECONDS)) })
        assertTrue(EdgeModel8537.quietVerdicts8869(token(), listOf("CORE"), at).isEmpty())
        repeat(10) { assertNull(EdgeModel8537.verdict(token(), "CORE", 5.0, at)) }
        assertEquals(1, submitted.get()); assertEquals("LOADING", EdgeModel8537.loadState9329())
        release.countDown(); workers.forEach { it.join(5_000L) }; drain()
        assertEquals("RESTORED", EdgeModel8537.loadState9329())
    }

    @Test fun ioLearningAndSaveInitializeInlineAheadOfAQueuedLoadAndRetainLabelOrder() {
        fixture(); val reads = AtomicInteger()
        EdgeModel8537.coldLoadForTest9329(directory, submit = { queued += it }, beforeRead = { reads.incrementAndGet() })
        EdgeModel8537.quietVerdicts8869(token(), listOf("CORE"), at)
        val first = snap(lane = "SHITCOIN"); val second = snap(lane = "CORE")
        EdgeModel8537.ioForTest9329 {
            LabelSight9204.with9204(true) { EdgeModel8537.learn(first, 31.23456789, true) }
            LabelSight9204.with9204(false) { EdgeModel8537.learn(second, -24.125, false) }
            EdgeModel8537.saveNow()
        }.get(5, TimeUnit.SECONDS)
        assertEquals("one decision teaches the global book once across lanes", 13L, count())
        queued.single().run(); drain(); assertEquals(1, reads.get())
        val rows = datasetFile().readLines().map(::JSONObject)
        assertEquals(listOf("SHITCOIN", "CORE"), rows.map { it.getString("lane") })
        assertEquals(listOf(true, false), rows.map { it.getBoolean("sawLow9204") })
        assertEquals(listOf(true, false), rows.map { it.getBoolean("witness") })
        assertEquals(listOf(first.atMs, second.atMs), rows.map { it.getLong("t") })
        assertEquals(first.horizonMs, rows[0].getLong("horizonMs"))
        assertEquals(second.horizonMs, rows[1].getLong("horizonMs"))
        assertEquals(31.23456789, rows[0].getDouble("targetInputNet9043"), 0.0)
        assertEquals(-24.125, rows[1].getDouble("targetInputNet9043"), 0.0)
        assertEquals(first.atMs, rows[0].getJSONObject("labelRecipe9043").getLong("decidedAtMs"))
        assertEquals(FrozenEdgeTarget9043.DECISION_FROZEN, rows[0].getString("targetOrigin9043"))
        assertFalse("receipt remains scoped to the label's caller", LabelSight9204.seen9204())
    }

    @Test fun aLabelRacingAnActiveRestoreIsAppliedAfterTheStoredBook() {
        fixture(); val entered = CountDownLatch(1); val release = latch(); val learned = CountDownLatch(1)
        EdgeModel8537.coldLoadForTest9329(directory, beforeRead = {
            entered.countDown(); check(release.await(5, TimeUnit.SECONDS))
        })
        EdgeModel8537.quietVerdicts8869(token(), listOf("CORE"), at)
        assertTrue(entered.await(2, TimeUnit.SECONDS))
        worker { LabelSight9204.with9204(true) { EdgeModel8537.learn(snap(), 25.0, true) }; learned.countDown() }
        assertFalse("learning must not race ahead of stored statistics", learned.await(150, TimeUnit.MILLISECONDS))
        release.countDown(); assertTrue(learned.await(5, TimeUnit.SECONDS)); drain()
        EdgeModel8537.saveNow(); assertEquals(13L, count())
        assertEquals(1, datasetFile().readLines().size)
        assertTrue(JSONObject(datasetFile().readLines().single()).getBoolean("sawLow9204"))
    }

    @Test fun aDuplicateOrConflictDoesNotTeachTwiceEvenAfterRestore() {
        fixture()
        val first = snap()
        LabelSight9204.with9204(true) {
            EdgeModel8537.learn(first, 25.0, true)
            EdgeModel8537.learn(first, 25.0, true)
            EdgeModel8537.learn(first, -7.0, true)
        }
        drain(); EdgeModel8537.saveNow(); drain()
        assertEquals(13L, count())
        val originalOos = EdgeModel8537.oosForTest8537("SHITCOIN")!!.allN
        val rows = datasetFile().readLines()
        assertEquals(1, rows.size)
        assertEquals(25.0, JSONObject(rows.single()).getDouble("targetInputNet9043"), 0.0)
        EdgeModel8537.coldLoadForTest9329(directory)
        LabelSight9204.with9204(true) { EdgeModel8537.learn(first, 25.0, true) }
        drain(); EdgeModel8537.saveNow(); drain()
        assertEquals("RESTORED", EdgeModel8537.loadState9329())
        assertEquals(13L, count())
        assertEquals(originalOos, EdgeModel8537.oosForTest8537("SHITCOIN")!!.allN)
        assertEquals(rows, datasetFile().readLines())
    }

    @Test fun currentBinaryRoundTripKeepsPredictionsAndTheNegativeRecordExactly() {
        fixture(750)
        // The existing writer stores statistics, not cached weights. Compare two restores
        // of those same statistics, independent of the unchanged incremental solve cadence.
        EdgeModel8537.coldLoadForTest9329(directory); EdgeModel8537.saveNow(); drain()
        val prediction = EdgeModel8537.predictRawForTest8537(raw())
        val before = EdgeModel8537.oosForTest8537("SHITCOIN")!!
        val record = listOf(before.refN.toDouble(), before.refMean, before.refSe, before.keepN.toDouble(), before.keepMean)
        assertTrue(prediction.first < 0.0)
        assertTrue(EdgeModel8537.refusalAuthority8715(before.refN, before.refMean, before.refSe, before.keepN, before.keepMean, before.keepSe))
        val bytes = modelFile().readBytes()
        EdgeModel8537.coldLoadForTest9329(directory)
        EdgeModel8537.saveNow(); drain()
        assertEquals("RESTORED", EdgeModel8537.loadState9329()); assertEquals(750L, count())
        assertArrayEquals("the schema and sufficient statistics are unchanged", bytes, modelFile().readBytes())
        val afterPrediction = EdgeModel8537.predictRawForTest8537(raw())
        assertEquals(prediction.second, afterPrediction.second); assertEquals(prediction.first, afterPrediction.first, 1e-9)
        val after = EdgeModel8537.oosForTest8537("SHITCOIN")!!
        assertEquals(record, listOf(after.refN.toDouble(), after.refMean, after.refSe, after.keepN.toDouble(), after.keepMean))
        assertTrue(EdgeModel8537.refusalAuthority8715(after.refN, after.refMean, after.refSe, after.keepN, after.keepMean, after.keepSe))
    }

    @Test fun partialBinaryFailurePublishesOnlyTheExistingExplicitColdFallback() {
        fixture(); val truncated = modelFile().readBytes().copyOf(40); modelFile().writeBytes(truncated)
        EdgeModel8537.coldLoadForTest9329(directory, submit = { queued += it })
        assertNull(EdgeModel8537.verdict(token(), "CORE", 5.0, at))
        queued.single().run(); drain()
        assertEquals("FAILED_COLD", EdgeModel8537.loadState9329())
        val predicted = EdgeModel8537.predictRawForTest8537(raw())
        assertTrue(predicted.first.isNaN()); assertEquals("COLD", predicted.second)
        assertNull(EdgeModel8537.oosForTest8537("SHITCOIN"))
        assertArrayEquals("the loader itself did not replace the failed file", truncated, modelFile().readBytes())
        // The pre-existing fallback permits later learning/save to replace it. This repair does not claim otherwise.
    }

    @Test fun coldSnapshotRetainsOriginalRawRecipeHorizonAndFrozenVotersWithoutWaiting() = withMind(false) {
        fixture(); val entered = CountDownLatch(1); val release = latch()
        EdgeModel8537.coldLoadForTest9329(directory, beforeRead = {
            entered.countDown(); check(release.await(5, TimeUnit.SECONDS))
        })
        EdgeModel8537.quietVerdicts8869(token(), listOf("CORE"), at)
        assertTrue(entered.await(2, TimeUnit.SECONDS))
        val value = AtomicReference<EdgeModel8537.Snap>(); val done = CountDownLatch(1)
        worker { value.set(EdgeModel8537.snapshot(token(), " shitcoin ", 5.25, true, at, recipe(at))); done.countDown() }
        assertTrue("snapshot must not take the ridge restore monitor", done.await(1, TimeUnit.SECONDS))
        val original = value.get()!!
        assertEquals(at, original.atMs); assertEquals(token().mint, original.mint)
        assertEquals("SHITCOIN", original.raw.lane); assertEquals("PUMP_PORTAL", original.raw.source)
        assertEquals(5.25, original.raw.costPct, 0.0); assertTrue(original.admitted)
        assertEquals(PocketLedger8610.targetHorizon("SHITCOIN"), original.horizonMs)
        assertEquals(recipe(at), original.labelRecipe9043); assertEquals(FrozenEdgeTarget9043.RECIPE, original.targetRecipe9043)
        val voters = Mind8746.frozenFor8767(original.mint, original.raw.lane, at)!!.copyOf()
        assertEquals("the loading ridge is absent from the frozen voter vector", 0.0, voters[3], 0.0)
        if (voters[2] == 0.0 && voters[5] == 0.0 && voters[7] == 0.0) {
            assertTrue(original.pred.isNaN()); assertEquals("COLD", original.modelKey)
        }
        val encoded = EdgeModel8537.encodeSnap8571(original)
        assertEquals(voters.size, encoded.getJSONArray("mind8767").length())
        val decoded = EdgeModel8537.decodeSnap8571(encoded)!!
        assertArrayEquals(original.x, decoded.x, 0.0); assertArrayEquals(original.raw.ext, decoded.raw.ext, 0.0)
        assertEquals(original.labelRecipe9043, decoded.labelRecipe9043); assertEquals(original.targetStopPct9043, decoded.targetStopPct9043, 0.0)
        assertEquals(original.horizonMs, decoded.horizonMs); assertEquals(original.atMs, decoded.atMs)
        release.countDown(); drain()
        assertEquals(encoded.getString("pred"), EdgeModel8537.encodeSnap8571(original).getString("pred"))
        assertEquals(original.modelKey, decoded.modelKey)
        assertArrayEquals(voters, Mind8746.frozenFor8767(original.mint, original.raw.lane, at), 0.0)
    }

    @Test fun anIndependentReadyMindStillFreezesItsOriginalForecastAndLearnsItOnce() = withMind(true) {
        fixture(); EdgeModel8537.coldLoadForTest9329(directory, submit = { queued += it })
        val original = EdgeModel8537.snapshot(token(), "SHITCOIN", 5.0, true, at, recipe(at))!!
        assertEquals("LOADING", EdgeModel8537.loadState9329())
        assertEquals(Mind8746.KEY_8746, original.modelKey); assertEquals(7.0, original.pred, 0.0)
        val frozen = Mind8746.frozenFor8767(original.mint, original.raw.lane, at)!!.copyOf()
        val otherLane = "CORE"
        Mind8746.freeze8746(original.mint, otherLane, at, Mind8746.features8746(-4.0, Double.NaN, Double.NaN, Double.NaN))
        assertEquals(0.0, frozen[3], 0.0)
        assertNull("cold OOS cannot authorize a ready independent prediction", EdgeModel8537.verdict(token(), "SHITCOIN", 5.0, at))
        val encoded = EdgeModel8537.encodeSnap8571(original)
        queued.single().run(); drain()
        LabelSight9204.with9204(true) { EdgeModel8537.learn(EdgeModel8537.decodeSnap8571(encoded)!!, 31.0, true) }; drain()
        assertNull("learning consumes the exact frozen lane/instant", Mind8746.frozenFor8767(original.mint, original.raw.lane, at))
        assertNotNull("another lane's voters remain independent", Mind8746.frozenFor8767(original.mint, otherLane, at))
        assertEquals(301L, mindField("n").getLong(Mind8746))
        assertEquals(7.0, original.pred, 0.0)
        val row = JSONObject(datasetFile().readLines().single())
        assertEquals(7.0, row.getDouble("pred"), 0.0); assertEquals(Mind8746.KEY_8746, row.getString("model"))
        assertTrue(row.getBoolean("sawLow9204"))
    }

    @Test fun asynchronousReplayRetainsEligibleRowsDeduplicationAndColdAuthority() {
        EdgeModel8537.coldLoadForTest9329(directory, submit = { queued += it })
        val one = snap(lane = "SHITCOIN"); val sameDecisionOtherLane = snap(lane = "CORE")
        val later = snap(t = at + 1L)
        datasetFile().writeText(listOf(
            EdgeModel8537.datasetLine(one, 31.0),
            EdgeModel8537.datasetLine(sameDecisionOtherLane, -24.0),
            EdgeModel8537.datasetLine(later, 17.0),
            EdgeModel8537.datasetLine(snap(t = at + 2L), 40.0, filled = false),
            "{broken-json"
        ).joinToString("\n", postfix = "\n"))
        val dataset = datasetFile().readBytes()
        assertTrue(EdgeModel8537.quietVerdicts8869(token(), listOf("CORE"), at).isEmpty())
        queued.single().run(); drain(); EdgeModel8537.saveNow()
        assertEquals("REPLAYED", EdgeModel8537.loadState9329()); assertEquals(2L, count())
        assertArrayEquals("the replay never rewrites the source observations", dataset, datasetFile().readBytes())
        assertNull("historical forecasts cannot earn OOS authority", EdgeModel8537.oosForTest8537("SHITCOIN"))
        assertTrue(EdgeModel8537.statusLine().contains("replay8642=rebuilt:3/5"))
    }

    private fun mindField(name: String) = Mind8746::class.java.getDeclaredField(name).apply { isAccessible = true }
    /** Isolate the real independent predictor's existing state, without a fake predictor or production reset hook. */
    private fun withMind(ready: Boolean, body: () -> Unit) {
        val n = mindField("n").getLong(Mind8746); val weights = mindField("w").get(Mind8746)
        val restored = mindField("restored8749").get(Mind8746) as AtomicBoolean; val wasRestored = restored.get()
        @Suppress("UNCHECKED_CAST") val xtx = mindField("xtx").get(Mind8746) as Array<DoubleArray>
        val oldXtx = xtx.map { it.copyOf() }
        val arrays = listOf("xty", "agree", "disagree", "llm").associateWith { mindField(it).get(Mind8746) as DoubleArray }
        val oldArrays = arrays.mapValues { it.value.copyOf() }; val median = mindField("spreadMedian").getDouble(Mind8746)
        @Suppress("UNCHECKED_CAST") val frozen = mindField("frozen").get(Mind8746) as MutableMap<String, Any>
        @Suppress("UNCHECKED_CAST") val last = mindField("last").get(Mind8746) as MutableMap<String, Any>
        val frozenKeys = listOf("${token().mint}|SHITCOIN|$at", "${token().mint}|CORE|$at")
        val lastKeys = listOf("${token().mint}|SHITCOIN", "${token().mint}|CORE")
        val oldFrozen = frozenKeys.associateWith { frozen[it] }; val oldLast = lastKeys.associateWith { last[it] }
        restored.set(true); mindField("n").setLong(Mind8746, if (ready) 300L else 0L)
        mindField("w").set(Mind8746, if (ready) DoubleArray(10) { if (it == 0) 7.0 else 0.0 } else null)
        try { body() } finally {
            mindField("n").setLong(Mind8746, n); mindField("w").set(Mind8746, weights); restored.set(wasRestored)
            oldXtx.forEachIndexed { i, row -> row.copyInto(xtx[i]) }; arrays.forEach { (name, array) -> oldArrays.getValue(name).copyInto(array) }
            mindField("spreadMedian").setDouble(Mind8746, median)
            oldFrozen.forEach { (key, value) -> if (value == null) frozen.remove(key) else frozen[key] = value }
            oldLast.forEach { (key, value) -> if (value == null) last.remove(key) else last[key] = value }
        }
    }
}
