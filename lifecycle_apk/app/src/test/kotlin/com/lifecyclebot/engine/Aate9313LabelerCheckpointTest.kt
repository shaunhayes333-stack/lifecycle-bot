package com.lifecyclebot.engine

import android.content.ContextWrapper
import android.content.SharedPreferences
import com.lifecyclebot.engine.cortex.ForwardCheckpoint8401
import com.lifecyclebot.engine.truth.ForwardReturnLabeler7731
import com.lifecyclebot.engine.truth.LabelBasis8386
import com.lifecyclebot.engine.truth.LabelMark8386
import com.lifecyclebot.engine.truth.ShadowColdStore8397
import org.junit.Assert.*
import org.junit.Test
import org.mockito.ArgumentMatchers.anyMap
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.util.Base64
import java.util.concurrent.atomic.AtomicLong

/** The real observation owner, including restart publication and checkpoint-before-ACK ordering. */
class Aate9313LabelerCheckpointTest {
    private val owner = ForwardReturnLabeler7731
    private val pendingKey = "pending_8527"
    private val lanes = listOf("BLUECHIP", "CASHGEN", "QUALITY", "CYCLIC", "SHITCOIN", "MOONSHOT",
        "TREASURY", "CORE", "EXPRESS", "DIP_HUNTER", "PROJECT_SNIPER", "MANIPULATED")
    private fun field(target: Any, name: String) = target.javaClass.getDeclaredField(name).apply { isAccessible = true }
    private fun get(target: Any, name: String): Any? = field(target, name).get(target)
    private fun set(target: Any, name: String, value: Any?) = field(target, name).set(target, value)
    private fun call(name: String, vararg args: Any?): Any? = try {
        owner.javaClass.declaredMethods.single { it.name == name && it.parameterCount == args.size }
            .apply { isAccessible = true }.invoke(owner, *args)
    } catch (e: InvocationTargetException) { throw e.targetException }

    @Suppress("UNCHECKED_CAST")
    private fun map(name: String) = get(owner, name) as MutableMap<String, Any>
    @Suppress("UNCHECKED_CAST")
    private fun acknowledged() = get(owner, "deliveredTerminals8395") as MutableSet<String>

    private fun observation(index: Int, now: Long, symbol: String = "TEST"): Any {
        val mint = "checkpoint-9313-$index"
        val lane = lanes[index % lanes.size]
        val at = now - 100_000L - index
        val obs = Class.forName("${owner.javaClass.name}\$Obs").declaredConstructors
            .single { it.parameterCount == 13 }.apply { isAccessible = true }
            .newInstance(mint, symbol, "TEST_CHECKPOINT_9313", "TEST", lane, index % 2 == 0,
                50, "TEST", "TEST", "TEST", 1.0, 3.0, at)
        val basis = LabelBasis8386(LabelMark8386(mint, "TEST", 1.0, at, at,
            "CURVE_ACCOUNT", decimals = 6, independentBasis = true), 100_000.0)
        set(obs, "basis8386", basis)
        set(obs, "decisionBasis8386", basis)
        return obs
    }

    private fun identity(obs: Any) = "${get(obs, "mint")}|${get(obs, "lane")}"
    private fun terminal(obs: Any) = "terminal8395|${identity(obs)}|${get(obs, "atMs")}"
    private fun encode(rows: List<Any>, now: Long) = call("encodePending7735", now, rows) as String
    private fun restore(encoded: String, now: Long): Int {
        val rows = ForwardCheckpoint8401.validatedPendingRows9313(encoded, '\u001E')
        return call("restorePendingRows9313", rows, now) as Int
    }

    private fun decodedRows(encoded: String): List<List<String>> = ArrayList<List<String>>().also { result ->
        ForwardCheckpoint8401.validatedPendingRows9313(encoded, '\u001E').invoke { result.add(it.split('\u001F')) }
    }

    /** Actual pre-9318 field 36, including the exact-boot miner stamp and nonfinite placeholders. */
    private fun withLegacyStamps(encoded: String, indices: Set<Int>): String = ForwardCheckpoint8401.packRows8521(
        decodedRows(encoded).asSequence().mapIndexed { index, fields ->
            assertEquals(36, fields.size)
            fields.toMutableList().apply {
                this[35] = if (index in indices) "1.00000:0.75000~0.50000~7.0:0.25:NaN" else "~"
            }.joinToString("\u001F")
        }, '\u001E')

    private fun assertJsonEvidenceEquals(before: Any?, after: Any?) {
        when (before) {
            is org.json.JSONObject -> {
                assertTrue(after is org.json.JSONObject)
                val actual = after as org.json.JSONObject
                val keys = before.keys().asSequence().toSet()
                assertEquals(keys, actual.keys().asSequence().toSet())
                keys.forEach { assertJsonEvidenceEquals(before.get(it), actual.get(it)) }
            }
            is org.json.JSONArray -> {
                assertTrue(after is org.json.JSONArray)
                val actual = after as org.json.JSONArray
                assertEquals(before.length(), actual.length())
                for (i in 0 until before.length()) assertJsonEvidenceEquals(before.get(i), actual.get(i))
            }
            else -> assertEquals(before, after)
        }
    }

    private fun corruptFinalCrc(encoded: String): String {
        assertTrue(encoded.startsWith("gzip8401:"))
        val bytes = Base64.getDecoder().decode(encoded.substringAfter(':'))
        bytes[bytes.size - 8] = (bytes[bytes.size - 8].toInt() xor 1).toByte()
        return "gzip8401:" + Base64.getEncoder().encodeToString(bytes)
    }

    private fun expectFailure(action: () -> Unit) {
        try { action(); fail("the invalid checkpoint must be rejected") }
        catch (e: AssertionError) { throw e }
        catch (_: Exception) { /* Expected transport, storage or budget rejection. */ }
    }

    /** Singleton state is restored even when an assertion fails, as in the existing lifecycle tests. */
    private fun isolated(action: () -> Unit) {
        val maps = listOf("pending", "lastSeenAt", "lateFirst8153", "pendingMints8475", "terminalOutbox8395")
            .associateWith { HashMap(map(it)) }
        val ack = HashSet(acknowledged())
        val scalarNames = listOf("prefs", "rowStore8409", "pairedRestore8401", "lastPersistMs", "checkpointCellsRestored9313",
            "pendingCheckpointDirty9313", "lastTerminalCleanupFailureAtMs9313",
            "coveredByBook9789", "bookCommittedAtMs9789", "coveredPrefs9789") +
            owner.javaClass.declaredFields.filter { (it.name.startsWith("pendingRestore") || it.name.startsWith("pendingWrite")) &&
                !java.lang.reflect.Modifier.isFinal(it.modifiers) }.map { it.name }
        val scalars = scalarNames.associateWith { get(owner, it) }
        val counters = listOf("restoredPending7735", "terminalStorageFailures8401", "rowStoreFailures8409", "bookingsSincePersist",
            "pendingRestoreFailures9313", "pendingObservationUnavailable9313", "pendingWriteRefusals9313", "pairedSkipped8418",
            "persistDeferredCount8144", "cleanupsWithoutRewrite9789", "cleanupRewrites9789")
            .associateWith { (get(owner, it) as AtomicLong).get() }
        try {
            maps.keys.forEach { map(it).clear() }; acknowledged().clear()
            set(owner, "prefs", null); set(owner, "rowStore8409", null)
            set(owner, "pairedRestore8401", null); set(owner, "lastPersistMs", 0L)
            set(owner, "coveredByBook9789", HashSet<String>())
            set(owner, "bookCommittedAtMs9789", 0L)
            set(owner, "coveredPrefs9789", null)
            set(owner, "pendingCheckpointDirty9313", false)
            set(owner, "lastTerminalCleanupFailureAtMs9313", 0L)
            // These tests recover the pending owner after the independent learner books are already loaded.
            set(owner, "checkpointCellsRestored9313", true)
            for (name in scalarNames.filter { it.startsWith("pendingRestore") || it.startsWith("pendingWrite") }) {
                when (field(owner, name).type) {
                    java.lang.Boolean.TYPE -> set(owner, name, false)
                    java.lang.Long.TYPE -> set(owner, name, 0L)
                    String::class.java -> set(owner, name, if (scalars[name] == null) null else "")
                }
            }
            action()
        } finally {
            maps.forEach { (name, saved) -> map(name).apply { clear(); putAll(saved) } }
            acknowledged().apply { clear(); addAll(ack) }
            scalars.forEach { (name, value) -> set(owner, name, value) }
            counters.forEach { (name, value) -> (get(owner, name) as AtomicLong).set(value) }
        }
    }

    @Test fun sixThousandPendingObservationsRestoreBeyondTheWholeGraphLimitWithoutDroppingIdentities() = isolated {
        val now = System.currentTimeMillis()
        val rows = (0 until 6_000).map { observation(it, now, if (it == 0) "A\u001FB\u001EC🙂" else "TEST") }
        val samples = listOf(0, 2_755, 5_999)
        for (index in samples) {
            val obs = rows[index]
            set(obs, "lateEntry8521", true)
            set(obs, "honest8366", true)
            set(obs, "targetHorizon8521", 900_000L)
            set(obs, "setup7955", "SET\u001FUP\u001E9313")
            set(obs, "reason7967", "GATE\u001FREASON")
            obs.javaClass.getDeclaredMethod("setFeats7972", List::class.java).apply { isAccessible = true }.invoke(obs, listOf("FLOW\u001EOK", "DEPTH\u001FOK"))   // 9435: an accessor over the pooled array
            set(obs, "bookedNet7997", 17.5)
            set(obs, "bookedGross7997", 20.5)
            set(obs, "bookedWitness8324", true)
            set(obs, "ck7997", 1)
            set(obs, "staged8418", doubleArrayOf(17.5, 20.5, 0.0, 1.0, 12.0, 13.0, 14.0, 15.0))
            set(obs, "pathNet8855", 23.0)
            set(obs, "qualifiedLong8851", true)
            set(obs, "windowReleasedAtMs8418", now - 10_000L)
            set(obs, "windowReleaseGross8418", 19.0)
        }
        val encoded = withLegacyStamps(encode(rows, now), samples.toSet())
        // The graph reader keeps its phone-heap guard; the pending-row reader owns this larger book.
        expectFailure { ForwardCheckpoint8401.unpack(encoded) }
        assertEquals(6_000, restore(encoded, now))
        assertEquals(rows.map(::identity).toSet(), map("pending").keys)
        assertEquals(6_000, map("lastSeenAt").size)
        assertEquals(6_000, map("pendingMints8475").size)
        assertEquals(3, map("lateFirst8153").size)
        for (index in samples) {
            val before = rows[index]
            val after = requireNotNull(map("pending")[identity(before)])
            assertEquals(get(before, "basis8386"), get(after, "basis8386"))
            assertEquals(get(before, "decisionBasis8386"), get(after, "decisionBasis8386"))
            assertEquals(900_000L, get(after, "targetHorizon8521"))
            assertEquals(true, get(after, "honest8366"))
            assertEquals(true, get(after, "lateEntry8521"))
            assertEquals("SET UP 9313", get(after, "setup7955"))
            assertEquals("GATE REASON", get(after, "reason7967"))
            assertEquals(listOf("FLOW OK", "DEPTH OK"), after!!.javaClass.getDeclaredMethod("getFeats7972").apply { isAccessible = true }.invoke(after))
            // Since 8521 the entry target is immutable. Legacy revision stamps have no consumer;
            // their former round-trip expectation retained dead arrays without protecting any learner.
            assertFalse(after.javaClass.declaredFields.any {
                it.name in setOf("tallyScales8410", "allocScales8410", "minerScales8418")
            })
            assertEquals(17.5, get(after, "bookedNet7997") as Double, 0.0)
            assertEquals(20.5, get(after, "bookedGross7997") as Double, 0.0)
            assertArrayEquals(get(before, "staged8418") as DoubleArray, get(after, "staged8418") as DoubleArray, 0.0)
            assertEquals(get(before, "atMs"), map("lastSeenAt")[identity(before)])
            assertTrue(ForwardReturnLabeler7731.isPendingMint8475(get(before, "mint") as String, now))
        }
        assertEquals("A B C🙂", get(requireNotNull(map("pending")[identity(rows[0])]), "symbol"))
        // Every original usable field survives the real Obs reader and writer; only obsolete field 36 is retired.
        val originalFields = decodedRows(encoded)
        val rewritten = decodedRows(encode(rows.map { requireNotNull(map("pending")[identity(it)]) }, now))
        assertEquals(originalFields.size, rewritten.size)
        for (i in originalFields.indices) {
            assertEquals(originalFields[i].take(34), rewritten[i].take(34))
            assertJsonEvidenceEquals(org.json.JSONObject(originalFields[i][34]), org.json.JSONObject(rewritten[i][34]))
            assertEquals("~", rewritten[i][35])
        }
    }

    @Test fun finalCrcFailurePublishesNeitherEarlierRowsNorTheirLateEntryState() = isolated {
        val now = System.currentTimeMillis()
        val existing = observation(9_999, now)
        map("pending")[identity(existing)] = existing
        map("lastSeenAt")[identity(existing)] = get(existing, "atMs")!!
        map("lateFirst8153")["existing|MOONSHOT|1"] = now - 1L
        map("pendingMints8475")[get(existing, "mint") as String] = now + 60_000L
        val rows = (0 until 80).map { observation(it, now).also { obs -> set(obs, "lateEntry8521", true) } }
        val before = listOf("pending", "lastSeenAt", "lateFirst8153", "pendingMints8475").associateWith { HashMap(map(it)) }
        expectFailure { restore(corruptFinalCrc(encode(rows, now)), now) }
        before.forEach { (name, expected) -> assertEquals("$name must wait for the gzip footer", expected, map(name)) }
    }

    @Test fun cleanupPreservesCheckpointAndTombstoneAcrossEitherFailedCommitAndRestart() {
        for (failedCommit in listOf(1, 2)) isolated {
            val now = System.currentTimeMillis()
            val rows = (0 until 6_000).map { observation(it, now) }
            val encoded = encode(rows, now)
            val id = terminal(rows[0])
            val disk = Preferences().apply {
                seed(pendingKey, encoded); seed(id, "{\"disposition\":\"ACKNOWLEDGED\"}")
                failedCommits += failedCommit
            }
            set(owner, "prefs", disk.prefs)
            map("terminalOutbox8395")[id] = disk.memory.getValue(id)
            acknowledged() += id
            call("cleanupTerminals8401")
            assertTrue(id in map("terminalOutbox8395")); assertTrue(id in acknowledged())
            assertTrue("a failed ACK commit retains its durable receipt", id in disk.disk)
            if (failedCommit == 1) assertEquals(encoded, disk.disk[pendingKey])
            else assertNotEquals(encoded, disk.disk[pendingKey])

            // Restart discards an unsuccessful SharedPreferences memory update. The owner must remain retryable.
            val restarted = disk.restart()
            set(owner, "prefs", restarted.prefs)
            call("cleanupTerminals8401")
            assertFalse(id in map("terminalOutbox8395")); assertFalse(id in acknowledged())
            assertFalse(id in restarted.disk)
            assertEquals(5_999, restore(restarted.disk[pendingKey] as String, now))
            assertFalse(identity(rows[0]) in map("pending"))
            assertEquals(rows.drop(1).map(::identity).toSet(), map("pending").keys)
        }
    }

    @Test fun failedAttachedRestorePreservesOriginalBytesAndRecoversThroughTheNormalCleanupRetry() = isolated {
        val now = System.currentTimeMillis()
        val row = observation(1, now).also { set(it, "lateEntry8521", true) }
        val good = encode(listOf(row), now)
        val bad = corruptFinalCrc(good)
        val paired = ForwardCheckpoint8401.pack("{\"fixture\":\"paired-original\"}")
        val storage = Preferences().apply {
            seed(pendingKey, bad); seed("paired_cortex_8527", paired)
            seed("cells_8527", "an already loaded learner snapshot is not reloaded")
        }
        set(owner, "prefs", storage.prefs)
        set(owner, "pendingRestoreBlocked9313", true)
        val beforeRestored = (get(owner, "restoredPending7735") as AtomicLong).get()
        owner.attach(ContextWrapper(null))
        assertEquals(true, get(owner, "pendingRestoreBlocked9313"))
        assertTrue((get(owner, "pendingRestoreFailure9313") as String).isNotEmpty())
        assertTrue(map("pending").isEmpty()); assertTrue(map("lateFirst8153").isEmpty())
        call("persist", true)
        call("cleanupTerminals8401")
        assertEquals(bad, storage.memory[pendingKey]); assertEquals(bad, storage.disk[pendingKey])
        assertEquals("failed decoding must not reach any preference commit", 0, storage.commits)
        assertEquals("the bounded retry must not rescan on every attempted save", 1, storage.reads.count { it == pendingKey })

        // A storage repair becomes visible on the normal bounded retry; no process restart or learner reset is needed.
        storage.seed(pendingKey, good)
        set(owner, "pendingRestoreAttemptAtMs9313", now - 61_000L)
        call("cleanupTerminals8401")
        assertEquals(false, get(owner, "pendingRestoreBlocked9313"))
        assertEquals("", get(owner, "pendingRestoreFailure9313"))
        assertEquals(paired, get(owner, "pairedRestore8401"))
        assertEquals(setOf(identity(row)), map("pending").keys)
        assertEquals(1, map("lateFirst8153").size)
        assertEquals(beforeRestored + 1L, (get(owner, "restoredPending7735") as AtomicLong).get())
        val readsAfterRecovery = storage.reads.toList()
        owner.attach(ContextWrapper(null))
        assertEquals("a completed attach does not replay the recovered book", readsAfterRecovery, storage.reads)
        assertEquals(beforeRestored + 1L, (get(owner, "restoredPending7735") as AtomicLong).get())
        assertFalse(storage.reads.any { it in setOf("setup_timing_8528", "trajectory_8851", "runner_study_8852") })
        assertEquals(good, storage.disk[pendingKey])
    }

    @Test fun sameProcessRetryFlushesTheCheckpointBeforeDeletingAnExternalTombstone() {
        for (failureDuringSave in listOf(false, true)) isolated {
            val now = System.currentTimeMillis()
            val row = observation(1, now)
            val encoded = encode(listOf(row), now)
            val id = terminal(row)
            val storage = Preferences().apply { seed(pendingKey, encoded); failedCommits += 1 }
            val externalRows = mock(ShadowColdStore8397::class.java)
            `when`(externalRows.write(anyMap())).thenReturn(true)
            set(owner, "prefs", storage.prefs); set(owner, "rowStore8409", externalRows)
            map("terminalOutbox8395")[id] = "{}"; acknowledged() += id
            if (failureDuringSave) call("persist", true) else call("cleanupTerminals8401")
            assertEquals(encoded, storage.disk[pendingKey])
            assertNotEquals("the fallback's cached write is not yet durable", encoded, storage.memory[pendingKey])
            assertTrue(id in acknowledged()); assertTrue(id in map("terminalOutbox8395"))

            // No preference restart here: the second cleanup sees the cached absence from commit(false).
            call("cleanupTerminals8401")
            assertFalse(id in acknowledged()); assertFalse(id in map("terminalOutbox8395"))
            val restarted = storage.restart()
            assertNotEquals("a separate row-store ACK must wait for the checkpoint's successful commit", encoded, restarted.disk[pendingKey])
            assertEquals(0, restore(restarted.disk[pendingKey] as String, now))
            assertTrue("the retired observation cannot reappear after restart", map("pending").isEmpty())
        }
    }

    @Test fun anotherStoreWithTheSameIdCannotUseTheFirstStoresCheckpoint() = isolated {
        val now = System.currentTimeMillis()
        val row = observation(1, now)
        val id = terminal(row)
        val encoded = encode(listOf(row), now)
        val first = Preferences()
        val second = Preferences().apply { seed(pendingKey, encoded); failedCommits += 1 }
        val external = mock(ShadowColdStore8397::class.java)
        `when`(external.write(anyMap())).thenReturn(true)
        set(owner, "prefs", second.prefs)
        set(owner, "rowStore8409", external)
        set(owner, "coveredPrefs9789", first.prefs)
        set(owner, "coveredByBook9789", hashSetOf(id))
        set(owner, "bookCommittedAtMs9789", now)
        map("terminalOutbox8395")[id] = "{}"
        acknowledged() += id
        call("cleanupTerminals8401")
        assertEquals(encoded, second.disk[pendingKey])
        assertTrue(id in acknowledged() && id in map("terminalOutbox8395"))
        call("cleanupTerminals8401")
        verify(external).write(mapOf(id to null))
        assertFalse(id in acknowledged() || id in map("terminalOutbox8395"))
        assertEquals(0, restore(second.restart().disk[pendingKey] as String, now))
    }

    @Test fun dirtyBookAndThrowingStoreCannotLoseACoveredReceipt() = isolated {
        val id = "terminal8395|retained"
        val external = mock(ShadowColdStore8397::class.java)
        `when`(external.write(anyMap())).thenThrow(IllegalStateException("store unavailable")).thenReturn(true)
        set(owner, "prefs", Preferences().prefs)
        set(owner, "rowStore8409", external)
        set(owner, "coveredByBook9789", hashSetOf(id))
        set(owner, "coveredPrefs9789", get(owner, "prefs"))
        set(owner, "bookCommittedAtMs9789", System.currentTimeMillis())
        val queued = map("terminalOutbox8395")
        queued[id] = "{}"
        acknowledged() += id
        set(owner, "pendingCheckpointDirty9313", true)
        call("cleanupTerminals8401")
        assertEquals(0L, get(owner, "lastTerminalCleanupFailureAtMs9313"))
        assertTrue(id in queued && id in acknowledged())
        set(owner, "pendingCheckpointDirty9313", false)
        call("cleanupTerminals8401")
        assertTrue((get(owner, "lastTerminalCleanupFailureAtMs9313") as Long) > 0L)
        assertTrue(id in queued && id in acknowledged())
        call("cleanupTerminals8401")
        assertFalse(id in queued || id in acknowledged())
        assertEquals(0L, get(owner, "lastTerminalCleanupFailureAtMs9313"))
    }

    @Test fun coveredReceiptBehindFullUncoveredBatchSurvivesFailureAndRetries() = isolated {
        val ids = (0 until 512).map { "terminal8395|a$it" }
        val covered = "terminal8395|z"
        val waiting = "terminal8395|waiting"
        val external = mock(ShadowColdStore8397::class.java)
        `when`(external.write(anyMap())).thenReturn(false, true)
        set(owner, "prefs", Preferences().prefs)
        set(owner, "rowStore8409", external)
        set(owner, "coveredByBook9789", hashSetOf(covered, waiting))
        set(owner, "coveredPrefs9789", get(owner, "prefs"))
        set(owner, "bookCommittedAtMs9789", System.currentTimeMillis())
        val queued = map("terminalOutbox8395")
        (ids + covered + waiting).forEach { queued[it] = "{}" }
        acknowledged().addAll(ids + covered)
        call("cleanupTerminals8401")
        assertTrue(covered in queued && covered in acknowledged())
        assertTrue((get(owner, "lastTerminalCleanupFailureAtMs9313") as Long) > 0L)
        call("cleanupTerminals8401")
        assertFalse(covered in queued || covered in acknowledged())
        assertEquals((ids + waiting).toSet(), queued.keys)
        assertEquals(ids.toSet(), acknowledged())
        assertEquals(0L, get(owner, "lastTerminalCleanupFailureAtMs9313"))
    }

    @Test fun ordinaryCheckpointSaveRetiresExternalTerminalOnlyAfterItsDeleteCommits() {
        for (deleteSucceeds in listOf(false, true)) isolated {
            val now = System.currentTimeMillis()
            val row = observation(1, now)
            val encoded = encode(listOf(row), now)
            val id = terminal(row)
            val storage = Preferences().apply { seed(pendingKey, encoded) }
            val externalRows = mock(ShadowColdStore8397::class.java)
            `when`(externalRows.write(anyMap())).thenReturn(deleteSucceeds)
            set(owner, "prefs", storage.prefs); set(owner, "rowStore8409", externalRows)
            map("terminalOutbox8395")[id] = "{}"; acknowledged() += id
            call("persist", true)
            assertNotEquals("the checkpoint drops only the terminal's old observation", encoded, storage.disk[pendingKey])
            verify(externalRows).write(mapOf(id to null))
            if (!deleteSucceeds) {
                assertTrue("a failed external delete remains queued", id in map("terminalOutbox8395"))
                assertTrue(id in acknowledged())
                `when`(externalRows.write(anyMap())).thenReturn(true)
                call("cleanupTerminals8401")
            }
            assertFalse(id in acknowledged()); assertFalse(id in map("terminalOutbox8395"))
            assertEquals(0, restore(storage.restart().disk[pendingKey] as String, now))
        }
    }

    @Test fun unreadablePendingValueIsUnknownInsteadOfAnEmptyBookAndAttachCanRetryIt() = isolated {
        val now = System.currentTimeMillis()
        val row = observation(2, now)
        val good = encode(listOf(row), now)
        val storage = Preferences().apply { seed(pendingKey, good); unreadableKeys += pendingKey }
        set(owner, "prefs", storage.prefs); set(owner, "pendingRestoreBlocked9313", true)
        assertEquals(false, call("retryPendingRestore9313", true))
        assertEquals(true, get(owner, "pendingRestoreBlocked9313"))
        assertTrue(map("pending").isEmpty())
        call("persist", true)
        assertEquals(good, storage.disk[pendingKey]); assertEquals(0, storage.commits)
        storage.unreadableKeys.clear()
        owner.attach(ContextWrapper(null))
        assertEquals(false, get(owner, "pendingRestoreBlocked9313"))
        assertEquals(setOf(identity(row)), map("pending").keys)
        assertEquals(good, storage.disk[pendingKey])
    }

    @Test fun rejectedOversizedObservationCannotReplaceTheLastDurableBook() = isolated {
        val now = System.currentTimeMillis()
        val old = encode(listOf(observation(1, now)), now)
        val oversized = observation(2, now, "X".repeat(65_537))
        val storage = Preferences().apply { seed(pendingKey, old) }
        set(owner, "prefs", storage.prefs)
        map("pending")[identity(oversized)] = oversized
        val failuresBefore = (get(owner, "terminalStorageFailures8401") as AtomicLong).get()
        call("persist", true)
        assertEquals(old, storage.memory[pendingKey]); assertEquals(old, storage.disk[pendingKey])
        assertEquals(0, storage.commits)
        assertSame("a transport rejection cannot silently discard the resident obligation", oversized, map("pending")[identity(oversized)])
        assertEquals(failuresBefore + 1L, (get(owner, "terminalStorageFailures8401") as AtomicLong).get())
        assertEquals("FORWARD_PENDING_ROW_TOO_LARGE_9313", get(owner, "pendingWriteFailure9313"))
        assertTrue((get(owner, "lastPersistMs") as Long) > 0L)
        call("persist", false)
        assertEquals("the same oversized book must not rebuild on every booking", failuresBefore + 1L,
            (get(owner, "terminalStorageFailures8401") as AtomicLong).get())
    }

    /** Android's failed commit can change memory; a successful later commit persists the complete memory state. */
    private class Preferences {
        val memory = linkedMapOf<String, Any>()
        val disk = linkedMapOf<String, Any>()
        val failedCommits = hashSetOf<Int>()
        val unreadableKeys = hashSetOf<String>()
        val reads = arrayListOf<String>()
        var commits = 0
        val prefs = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences::class.java)) { _, method, args ->
            val key = args?.firstOrNull() as? String
            when (method.name) {
                "getString" -> { reads += key!!; check(key !in unreadableKeys) { "read unavailable" }; memory[key] as String? ?: args[1] }
                "getAll" -> HashMap(memory)
                "contains" -> memory.containsKey(key)
                "getLong" -> memory[key] as Long? ?: args!![1]
                "getInt" -> memory[key] as Int? ?: args!![1]
                "getBoolean" -> memory[key] as Boolean? ?: args!![1]
                "edit" -> editor()
                else -> null
            }
        } as SharedPreferences
        fun seed(key: String, value: Any) { memory[key] = value; disk[key] = value }
        fun restart() = Preferences().also { it.memory.putAll(disk); it.disk.putAll(disk) }
        private fun editor(): SharedPreferences.Editor {
            val changes = linkedMapOf<String, Any?>()
            return Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences.Editor::class.java)) { proxy, method, args ->
                when (method.name) {
                    "putString", "putLong", "putInt", "putBoolean", "putFloat", "putStringSet" -> {
                        changes[args!![0] as String] = args[1]; proxy
                    }
                    "remove" -> { changes[args!![0] as String] = null; proxy }
                    "commit", "apply" -> {
                        changes.forEach { (key, value) -> if (value == null) memory.remove(key) else memory[key] = value }
                        val failed = method.name == "commit" && ++commits in failedCommits
                        if (!failed) { disk.clear(); disk.putAll(memory) }
                        if (method.name == "commit") !failed else null
                    }
                    else -> proxy
                }
            } as SharedPreferences.Editor
        }
    }
}
