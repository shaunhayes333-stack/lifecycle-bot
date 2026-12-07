package com.lifecyclebot.engine

import android.content.Context
import com.lifecyclebot.AATEApp
import com.lifecyclebot.engine.truth.LabelMark8386
import com.lifecyclebot.engine.truth.RunnerRouteQuotes8853
import com.lifecyclebot.engine.truth.RunnerStudy8852
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.*
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** The real export owner and files; only the Android application directory is adapted. */
class Aate9318RunnerExportProgressTest {
    private val study = RunnerStudy8852
    private val at = 1_800_000_000_000L
    private val workers = Executors.newCachedThreadPool()
    private val releases = mutableListOf<CountDownLatch>()
    private lateinit var root: File
    private lateinit var data: File
    private lateinit var exports: File
    private lateinit var context: Context
    private var previousContext: Context? = null

    private fun contextField() = AATEApp::class.java.getDeclaredField("_appCtx").apply { isAccessible = true }
    private fun mark(mint: String, price: Double, stamp: Long) =
        LabelMark8386(mint, "pump.curve", price, stamp, stamp, "CURVE_FRAME", decimals = 6, independentBasis = true)
    private fun seed(mint: String = "runner_before") {
        assertTrue(study.nominate(mint, "MOONSHOT", "MEME_NATIVE_READY", 81.0, at))
        study.observe(mint, mark(mint, 1.0, at + 1_000), at + 1_000, 4.0, true)
    }
    private fun rows(file: File) = file.readLines().map { JSONObject(it) }

    @Before fun setup() {
        previousContext = contextField().get(null) as? Context
        contextField().set(null, null)
        study.resetForTest()
        RunnerRouteQuotes8853.resetForTest()
        root = Files.createTempDirectory("aate-runner-export-9318-").toFile()
        data = File(root, "data").apply { mkdir() }
        exports = File(root, "exports").apply { mkdir() }
        context = mock(Context::class.java)
        `when`(context.filesDir).thenReturn(data)
        contextField().set(null, context)
    }

    @After fun cleanup() {
        releases.forEach { it.countDown() }
        workers.shutdownNow()
        assertTrue("export and mutation workers finish", workers.awaitTermination(5, TimeUnit.SECONDS))
        contextField().set(null, null)
        study.resetForTest()
        RunnerRouteQuotes8853.resetForTest()
        contextField().set(null, previousContext)
        root.deleteRecursively()
    }

    @Test fun blockedJournalAccessDoesNotBlockReadyOrMarksAndSnapshotRemainsDetached() {
        seed()
        val journal = File(data, "runner_study_8852.jsonl")
        journal.writeText("{\"kind\":\"historical\",\"receipt\":1}\n")
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1).also { releases += it }
        `when`(context.filesDir).thenAnswer {
            entered.countDown()
            check(release.await(10, TimeUnit.SECONDS))
            data
        }
        val exporting = workers.submit<File?> { study.export(exports, at + 1_500) }
        assertTrue("export reaches its actual journal directory boundary", entered.await(5, TimeUnit.SECONDS))
        try {
            workers.submit {
                assertTrue(study.nominate("runner_during", "EXPRESS", "MEME_NATIVE_READY", 77.0, at + 2_000))
                study.observe("runner_before", mark("runner_before", 3.0, at + 2_000), at + 2_000)
            }.get(1, TimeUnit.SECONDS)
            val state = workers.submit<String> { study.encode() }.get(1, TimeUnit.SECONDS)
            assertEquals(2, JSONObject(state).getJSONArray("active").length())
        } finally {
            release.countDown()
        }
        val output = rows(exporting.get(5, TimeUnit.SECONDS)!!)
        assertEquals(1, output.first().getInt("nominated"))
        assertEquals(1, output.first().getInt("active"))
        val pending = output.single { it.getString("kind") == "RUNNER_STUDY_PENDING_8852" }.getJSONObject("episode")
        assertEquals("runner_before", pending.getString("m"))
        assertEquals(1.0, pending.getJSONObject("last").getDouble("usd"), 0.0)
        assertEquals(at + 1_500, output.last().getLong("snapshotMs"))
    }

    @Test fun durableHistoryOrderAndResearchAuthoritySurviveStreamingExport() {
        seed()
        val historical = (1..4_000).map { n ->
            JSONObject().put("kind", "RUNNER_STUDY_8852").put("receipt", n)
                .put("mint", "record-$n").put("note", "λ\u0000🚀" + "x".repeat(64))
                .put("realizedWalletPnl", JSONObject.NULL).toString()
        }
        val journal = File(data, "runner_study_8852.jsonl")
        journal.writeText(historical.joinToString("\n", postfix = "\n"))
        val original = journal.readBytes()
        val file = study.export(exports, at + 2_000)!!
        val all = file.readLines()
        assertEquals(historical, all.subList(1, historical.size + 1))
        assertArrayEquals(original, journal.readBytes())
        val meta = JSONObject(all.first())
        assertFalse(meta.getBoolean("liveAuthority"))
        assertFalse(meta.getBoolean("quoteBackedUsd10"))
        assertEquals("INDICATIVE_ONLY_8853", meta.getString("routeQuoteEvidence"))
        assertEquals(historical.size + 2, all.size)
        assertEquals("RUNNER_STUDY_PENDING_8852", JSONObject(all.last()).getString("kind"))
    }

    @Test fun failedJournalAccessRemovesOnlyItsTemporaryExportAndLeavesBookUsable() {
        seed()
        val old = File(exports, "already_complete.jsonl").apply { writeText("prior\n") }
        `when`(context.filesDir).thenThrow(SecurityException("injected inaccessible journal directory"))
        try {
            study.export(exports, at + 2_000)
            fail("directory failure must remain observable")
        } catch (expected: SecurityException) {
            assertEquals("injected inaccessible journal directory", expected.message)
        }
        assertEquals(listOf(old.name), exports.listFiles()!!.map { it.name })
        assertEquals("prior\n", old.readText())
        assertTrue(study.nominate("runner_after_failure", "EXPRESS", "MEME_NATIVE_READY", 72.0, at + 3_000))
        assertEquals(2, study.activeMints().size)
    }

    @Test fun missingApplicationContextProducesNoExportAndDoesNotTouchTheBook() {
        seed()
        val before = study.encode()
        contextField().set(null, null)
        assertNull(study.export(exports, at + 2_000))
        assertTrue(exports.listFiles()!!.isEmpty())
        assertEquals(before, study.encode())
    }
}
