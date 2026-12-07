package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ResearchFollow8884 as Follow
import com.lifecyclebot.engine.truth.ResearchRows8877 as Rows
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.ArrayDeque

class Aate9320ResearchOutputAckTest {
    private lateinit var dir: File
    private lateinit var research: File
    private val at = 1_796_581_725_599L
    private val mint = "FE3Ks2qEkpqELyJzGaGPKQePM1wwawTJR6csS1pApump"
    private val prepare: (String, Long, (String, Long) -> Unit) -> Unit = { line, _, ready -> ready(line, at) }
    private fun row(net: Double = 12.0) = JSONObject().put("mint", mint).put("lane", "MOONSHOT").put("t", at - 3_600_000L)
        .put("horizonMs", 3_600_000L).put("net", net).toString()
    private fun input(line: String = row()) = Rows.FollowRow9320(Follow.outputReceipt9320(line), line)
    private fun out(lines: List<String> = listOf(row()), clock: Long = at, seq: Long = 1L): File {
        assertTrue(Follow.writeAtomic8978(dir, Follow.OUT_PREFIX_8978, lines, clock, seq))
        return dir.listFiles()!!.single { it.name.startsWith(Follow.OUT_PREFIX_8978) && it.name.contains(seq.toString().padStart(9, '0')) }
    }
    private fun append(rows: List<Rows.FollowRow9320>, index: Rows.FollowIndex9320 = Rows.FollowIndex9320(), now: Long = at) =
        Rows.appendFollowBatch9320(research, rows, now, index = index, prepare = { it })
    private fun field(name: String) = Follow::class.java.getDeclaredField(name).apply { isAccessible = true }
    @Suppress("UNCHECKED_CAST") private fun pending() = field("pending").get(Follow) as ArrayDeque<Follow.Wait8884>
    private fun wait() = Follow.Wait8884(at, mint, "MOONSHOT", true, "EARLY", "FIRST_DIP", 12.0, 40.0, 20_000.0, 2_000.0, 3.0, 0.001, "ALLOW", 0)

    @Before fun before() {
        dir = Files.createTempDirectory("research-out-9320").toFile(); research = File(dir, "research.jsonl")
        Follow.resetForTest8884(); Follow.resetForTest8993(); (field("outFiles9320").get(Follow) as MutableSet<*>).clear()
    }
    @After fun after() { (field("outFiles9320").get(Follow) as MutableSet<*>).clear(); Follow.resetForTest8884(); Follow.resetForTest8993(); dir.deleteRecursively() }

    @Test fun enqueueWithoutDurableAckDoesNotDeleteOutput() {
        val f = out(); var callback: ((Boolean) -> Unit)? = null
        assertEquals(1, Follow.consumeOutputFiles9320(dir, at, prepare, append = { _, done -> callback = done }))
        assertTrue(f.isFile)
        assertEquals(0, Follow.consumeOutputFiles9320(dir, at, prepare, append = { _, _ -> fail("already in flight") }))
        callback!!(true); assertFalse(f.exists())
    }

    @Test fun failedAppendLeavesFileForRetryAndOnlySuccessfulAckDeletesIt() {
        val f = out()
        Follow.consumeOutputFiles9320(dir, at, prepare, append = { _, done -> done(false) })
        assertTrue(f.isFile)
        Follow.consumeOutputFiles9320(dir, at, prepare, append = { values, done -> done(append(values) != null) })
        assertFalse(f.exists()); assertEquals(1, research.readLines().size)
    }

    @Test fun restartAfterAppendBeforeAckUsesTheOriginalDurableRowAndClock() {
        val f = out(); var oldCallback: ((Boolean) -> Unit)? = null
        Follow.consumeOutputFiles9320(dir, at, prepare, append = { values, done -> assertNotNull(append(values)); oldCallback = done })
        assertTrue(f.isFile)
        (field("outFiles9320").get(Follow) as MutableSet<*>).clear() // process restart loses only volatile claims
        var stored: List<Rows.FiledFollow9320>? = null
        Follow.consumeOutputFiles9320(dir, at + 60_000L, prepare, append = { values, done ->
            stored = append(values, Rows.FollowIndex9320(), at + 60_000L); done(stored != null)
        })
        assertFalse(f.exists()); assertEquals(1, research.readLines().size)
        assertEquals(at, stored!!.single().observedAtMs); assertFalse(stored!!.single().appended)
        oldCallback!!(true) // duplicated late callback cannot create another row
        assertEquals(1, research.readLines().size)
    }

    @Test fun failedDeleteRetriesWithoutAppendingADuplicate() {
        val f = out()
        val writer: (List<Rows.FollowRow9320>, (Boolean) -> Unit) -> Unit = { values, done -> done(append(values) != null) }
        Follow.consumeOutputFiles9320(dir, at, prepare, writer, acknowledge = { false })
        assertTrue(f.isFile); assertEquals(1, research.readLines().size)
        Follow.consumeOutputFiles9320(dir, at + 1L, prepare, writer)
        assertFalse(f.exists()); assertEquals(1, research.readLines().size)
    }

    @Test fun partialWriteFailureRestoresEarlierBytesAndCanRetry() {
        research.writeText("{\"legacy\":true}\n")
        val before = research.readBytes(); val values = listOf(input(), input(row(-7.0)))
        assertNull(Rows.appendFollowBatch9320(research, values, at, Rows.FollowIndex9320(), prepare = { it }, append = { file, lines ->
            file.appendText(lines.first() + "\n{partial"); throw java.io.IOException("injected disk failure")
        }))
        assertArrayEquals(before, research.readBytes())
        assertEquals(2, append(values)!!.size); assertEquals(3, research.readLines().size)
    }

    @Test fun failedPreparationPublishesNothingAndLeavesPriorResearchBytes() {
        research.writeText("{\"legacy\":true}\n"); val before = research.readText()
        assertNull(Rows.appendFollowBatch9320(research, listOf(input()), at, Rows.FollowIndex9320(), prepare = { error("bad source row") }))
        assertEquals(before, research.readText())
    }

    @Test fun duplicateInputRowsProduceOneDurableReceipt() {
        val r = input(); val result = append(listOf(r, r))!!
        assertEquals(1, result.size); assertEquals(1, research.readLines().size)
        assertEquals(r.receipt, Rows.receiptOf9320(result.single().line))
    }

    @Test fun retryCannotRecomputeDifferentEconomicsUnderAnAlreadyFiledReceipt() {
        val original = input(); append(listOf(original))
        val retried = append(listOf(original.copy(line = row(99.0))), now = at + 60_000L)!!.single()
        assertFalse(retried.appended); assertEquals(12.0, JSONObject(retried.line).getDouble("net"), 0.0)
        assertEquals(at, retried.observedAtMs); assertEquals(1, research.readLines().size)
    }

    @Test fun indexPositiveIsOnlyAHintAndCannotDiscardAnUnseenRow() {
        val index = Rows.FollowIndex9320(); append(listOf(input()), index)
        val later = input(row(17.0)); index.add(later.receipt) // deliberate false-positive lookup
        assertTrue(append(listOf(later), index)!!.single().appended)
        assertEquals(2, research.readLines().size)
    }

    @Test fun indexRebuildsAfterTheExistingFileChanges() {
        val index = Rows.FollowIndex9320(); val one = input(); append(listOf(one), index)
        val two = input(row(19.0)); append(listOf(two), Rows.FollowIndex9320())
        assertFalse(append(listOf(two), index)!!.single().appended)
        assertEquals(2, research.readLines().size)
    }

    @Test fun externalAppendThenOrdinaryAppendCannotHideTheExternalReceipt() {
        val index = Rows.FollowIndex9320(); append(listOf(input()), index)
        val external = input(row(19.0)); append(listOf(external), Rows.FollowIndex9320())
        val ordinary = "{\"ordinary\":true}"
        val bytes = (ordinary + "\n").toByteArray(Charsets.UTF_8)
        val beforeLength = research.length(); val beforeModified = research.lastModified()
        research.appendBytes(bytes)
        index.ordinaryAppend(research, ordinary, beforeLength, beforeModified, bytes.size)
        assertFalse(append(listOf(external), index)!!.single().appended)
        assertEquals(3, research.readLines().size)
    }

    @Test fun interveningAppendAfterTheOrdinarySnapshotAlsoInvalidatesTheIndex() {
        val index = Rows.FollowIndex9320(); append(listOf(input()), index)
        val beforeLength = research.length(); val beforeModified = research.lastModified()
        val external = input(row(19.0)); append(listOf(external), Rows.FollowIndex9320())
        val ordinary = "{\"ordinary\":true}"; val bytes = (ordinary + "\n").toByteArray(Charsets.UTF_8)
        research.appendBytes(bytes)
        index.ordinaryAppend(research, ordinary, beforeLength, beforeModified, bytes.size)
        assertFalse(append(listOf(external), index)!!.single().appended)
        assertEquals(3, research.readLines().size)
    }

    @Test fun actualRetentionReplacementKeepsAcknowledgedRowsAndTheirRetryReceipt() {
        research.bufferedWriter().use { out -> repeat(210_001) { out.write("{\"legacy\":$it}\n") } }
        val retained = input()
        assertNotNull(Rows.appendFollowBatch9320(research, listOf(retained), at, prepare = { it }))
        val trim = Rows::class.java.getDeclaredMethod("trim8877", File::class.java).apply { isAccessible = true }
        trim.invoke(Rows, research)
        assertEquals(180_000, research.useLines { it.count() })
        val retry = Rows.appendFollowBatch9320(research, listOf(retained), at + 1L, prepare = { it })!!.single()
        assertFalse(retry.appended); assertEquals(at, retry.observedAtMs)
        assertEquals(180_000, research.useLines { it.count() })
    }

    @Test fun failedRetentionReplacementLeavesTheOriginalAcknowledgedFile() {
        research.bufferedWriter().use { out -> repeat(210_001) { out.write("{\"legacy\":$it}\n") } }
        val retained = input(); assertNotNull(append(listOf(retained)))
        val original = research.readBytes()
        assertTrue(File(dir, Rows.FILE_8877 + ".trim").mkdir()) // a real replacement-file open failure
        val trim = Rows::class.java.getDeclaredMethod("trim8877", File::class.java).apply { isAccessible = true }
        try { trim.invoke(Rows, research); fail("replacement should fail") }
        catch (failure: java.lang.reflect.InvocationTargetException) { assertTrue(failure.cause is java.io.IOException) }
        assertArrayEquals(original, research.readBytes())
        assertFalse(append(listOf(retained))!!.single().appended)
    }

    @Test fun interruptedLegacyTailCannotAbsorbTheNextValidRow() {
        research.writeText("{\"legacy\":true}\n{interrupted")
        append(listOf(input()))
        val lines = research.readLines()
        assertEquals("{interrupted", lines[1]); assertEquals(12.0, JSONObject(lines[2]).getDouble("net"), 0.0)
    }

    @Test fun malformedOrFutureOutputIsRetainedWithoutAnyWriterCall() {
        val bad = out(listOf("{bad"), seq = 1L); val future = out(clock = at + 1_000L, seq = 2L)
        assertEquals(0, Follow.consumeOutputFiles9320(dir, at, prepare, append = { _, _ -> fail("unavailable source") }))
        assertTrue(bad.isFile); assertTrue(future.isFile)
    }

    @Test fun outputAckLeavesInputAndUnfinishedTemporaryFilesUntouched() {
        out()
        assertTrue(Follow.writeAtomic8978(dir, Follow.IN_PREFIX_8978, listOf("pending-input"), at, 8L))
        val tmp = File(dir, Follow.OUT_PREFIX_8978 + at + "_x.rows.tmp").apply { writeText("half") }
        Follow.consumeOutputFiles9320(dir, at, prepare, append = { values, done -> done(append(values) != null) })
        assertTrue(tmp.exists()); assertTrue(dir.listFiles()!!.any { it.name.startsWith(Follow.IN_PREFIX_8978) })
    }

    @Test fun atMostFourWholeFilesRemainInFlightUntilCompletion() {
        repeat(6) { out(clock = at + it, seq = it + 1L) }
        val callbacks = ArrayList<(Boolean) -> Unit>()
        assertEquals(4, Follow.consumeOutputFiles9320(dir, at + 10L, prepare, append = { _, done -> callbacks += done }))
        assertEquals(0, Follow.consumeOutputFiles9320(dir, at + 10L, prepare, append = { _, _ -> fail("capacity") }))
        callbacks[0](true)
        assertEquals(1, Follow.consumeOutputFiles9320(dir, at + 10L, prepare, append = { _, done -> callbacks += done }))
        callbacks.drop(1).forEach { it(false) }
    }

    @Test fun concurrentConsumersCannotExceedFourClaimedFiles() {
        val dirs = (1..16).map { n -> File(dir, "writer-$n").apply {
            mkdirs(); assertTrue(Follow.writeAtomic8978(this, Follow.OUT_PREFIX_8978, listOf(row()), at, n.toLong()))
        } }
        val pool = java.util.concurrent.Executors.newFixedThreadPool(dirs.size)
        val ready = java.util.concurrent.CountDownLatch(dirs.size); val start = java.util.concurrent.CountDownLatch(1)
        val callbacks = java.util.concurrent.ConcurrentLinkedQueue<(Boolean) -> Unit>()
        try {
            val tasks = dirs.map { folder -> pool.submit<Int> {
                ready.countDown(); check(start.await(5, java.util.concurrent.TimeUnit.SECONDS))
                Follow.consumeOutputFiles9320(folder, at, prepare, append = { _, done -> callbacks.add(done) })
            } }
            assertTrue(ready.await(5, java.util.concurrent.TimeUnit.SECONDS)); start.countDown()
            assertEquals(4, tasks.sumOf { it.get(5, java.util.concurrent.TimeUnit.SECONDS) })
            assertEquals(4, callbacks.size)
            assertEquals(4, (field("outFiles9320").get(Follow) as Set<*>).size)
        } finally {
            start.countDown(); callbacks.forEach { it(false) }; pool.shutdownNow()
        }
        assertEquals(16, dirs.sumOf { it.listFiles()!!.count { f -> f.extension == "rows" } })
    }

    @Test fun chainPreparationKeepsItsOriginalClockAndFileUntilAllRowsAreReady() {
        val f = out(listOf(row(12.0), row(-7.0))); val ready = ArrayList<(String, Long) -> Unit>(); val times = ArrayList<Long>()
        var submitted = 0
        Follow.consumeOutputFiles9320(dir, at + 50_000L, prepare = { _, sourceAt, done -> times += sourceAt; ready += done },
            append = { values, done -> submitted++; done(append(values) != null) })
        assertEquals(listOf(at, at), times); assertTrue(f.isFile); assertEquals(0, submitted)
        ready[0](row(12.0), at); assertTrue(f.isFile); assertEquals(0, submitted)
        ready[1](row(-7.0), at); assertFalse(f.exists()); assertEquals(1, submitted)
    }

    @Test fun delayedChainAnswerCannotAcquireTheEarlierIntakeClock() {
        val f = out(); var ready: ((String, Long) -> Unit)? = null
        Follow.consumeOutputFiles9320(dir, at, prepare = { _, _, done -> ready = done }, append = { values, done ->
            val observed = values.single().observedAtMs
            assertEquals(at + 61_000L, observed)
            done(append(values, now = observed) != null)
        })
        ready!!(row(44.0), at + 61_000L)
        assertFalse(f.exists())
        assertEquals(at + 61_000L, JSONObject(research.readLines().single()).getLong("followFiledAt9320"))
    }

    @Test fun writerDelayDoesNotBackdateFactsStampedAfterPreparation() {
        val prepared = input().copy(observedAtMs = at + 61_000L)
        val stored = append(listOf(prepared), now = at + 75_000L)!!.single()
        val row = JSONObject(stored.line)
        assertEquals(at + 61_000L, row.getLong("followPreparedAt9320"))
        assertEquals(at + 75_000L, row.getLong("followFiledAt9320"))
        assertEquals(at + 75_000L, stored.observedAtMs)
    }

    private fun unpriced() = JSONObject(row()).put("net", JSONObject.NULL).put("reason", "NO_PRICE_JUP_8884:ALLOW")
        .put("e8993", 0.00002).toString()

    @Test fun restartDoesNotRenewAnExpiredChainWait() {
        val line = unpriced(); val filed = ArrayList<Pair<String, Long>>()
        Follow.file8993(line, at + Follow.WAIT_MS_8993, parkAt9320 = at, sink9320 = { value, clock -> filed += value to clock },
            ask = { _, _ -> fail("original wait already expired") })
        assertEquals(listOf(line to (at + Follow.WAIT_MS_8993)), filed)
        assertTrue(Follow.chainLine8993().contains("holding=0"))
    }

    @Test fun parkedUnknownRowUsesItsOriginalDeadlineAndActualCompletionClock() {
        val line = unpriced(); val filed = ArrayList<Pair<String, Long>>(); var asked = 0
        Follow.file8993(line, at + 50_000L, parkAt9320 = at, sink9320 = { value, clock -> filed += value to clock }, ask = { _, _ -> asked++ })
        assertEquals(1, asked); assertTrue(filed.isEmpty())
        Follow.settle8993(at + Follow.WAIT_MS_8993 - 1L) { _, _ -> Double.NaN }
        assertTrue(filed.isEmpty())
        Follow.settle8993(at + Follow.WAIT_MS_8993) { _, _ -> Double.NaN }
        assertEquals(listOf(line to (at + Follow.WAIT_MS_8993)), filed)
        assertEquals(1, asked); assertTrue(Follow.chainLine8993().contains("holding=0"))
    }

    @Test fun failedBatchHandoffCannotRetirePendingObligations() {
        val w = wait(); pending().add(w)
        assertFalse(Follow.completeBatch9320(setOf(w), listOf(w.copy(next = 1)), listOf(row()), at) { _, _ -> false })
        assertEquals(listOf(w), Follow.pendingForTest8884())
    }

    @Test fun successfulHandoffExistsBeforeThePendingHorizonAdvances() {
        val w = wait(); val next = w.copy(next = 1); pending().add(w)
        assertTrue(Follow.completeBatch9320(setOf(w), listOf(next), listOf(row()), at) { values, time ->
            assertEquals(listOf(w), Follow.pendingForTest8884())
            Follow.stageOutput9320(values, time, dir)
        })
        assertEquals(listOf(next), Follow.pendingForTest8884())
        assertEquals(1, dir.listFiles()!!.count { it.name.startsWith(Follow.OUT_PREFIX_8978) })
    }

    @Test fun concurrentProcessSequencesCannotOverwriteAnEarlierWholeHandoff() {
        assertTrue(Follow.writeAtomic8978(dir, Follow.OUT_PREFIX_8978, listOf(row(12.0)), at, 1L))
        assertTrue(Follow.writeAtomic8978(dir, Follow.OUT_PREFIX_8978, listOf(row(-7.0)), at, 1L))
        assertEquals(2, dir.listFiles()!!.count { it.name.startsWith(Follow.OUT_PREFIX_8978) })
    }
}
