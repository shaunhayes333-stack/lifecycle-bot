package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ResearchFollow8884
import org.junit.After
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.ArrayDeque

class Aate9320ResearchCheckpointTest {
    private val owner = ResearchFollow8884
    private lateinit var dir: File
    private lateinit var checkpoint: File
    private val mint = "FE3Ks2qEkpqELyJzGaGPKQePM1wwawTJR6csS1pApump"
    private val at = 1_796_581_725_599L
    private fun wait(id: String = mint) = ResearchFollow8884.Wait8884(at, id, "MOONSHOT", true,
        "EARLY", "FIRST_DIP", 12.0, 40.0, 20_000.0, 2_000.0, 3.0, 0.001, "ALLOW", 0)
    private fun field(name: String) = owner::class.java.getDeclaredField(name).apply { isAccessible = true }
    @Suppress("UNCHECKED_CAST") private fun pending() = field("pending").get(owner) as ArrayDeque<ResearchFollow8884.Wait8884>
    private fun enqueue(w: ResearchFollow8884.Wait8884) { synchronized(pending()) { pending().addLast(w); field("dirty").setBoolean(owner, true) } }
    private fun restart() { owner.resetForTest8884(); field("loaded").setBoolean(owner, false) }
    private fun input(rows: List<ResearchFollow8884.Wait8884>, sequence: Long = 1L): File {
        assertTrue(owner.writeAtomic8978(dir, owner.IN_PREFIX_8978, rows.map(owner::encode8884), at, sequence))
        return dir.listFiles()!!.single { it.name.startsWith(owner.IN_PREFIX_8978) && it.name.contains(sequence.toString().padStart(9, '0')) }
    }

    @Before fun prepare() {
        owner.resetForTest8884()
        dir = Files.createTempDirectory("aate9320-follow").toFile()
        checkpoint = File(dir, "research_follow_8884.jsonl")
    }
    @After fun cleanup() { owner.resetForTest8884(); dir.deleteRecursively() }

    @Test fun malformedCheckpointDoesNotPublishAPartialBookOrPermitOverwrite() {
        val bytes = owner.encode8884(wait()) + "\n{truncated\n"
        checkpoint.writeText(bytes)
        restart(); enqueue(wait("new-arrival"))
        assertFalse(owner.load8884(checkpoint))
        assertEquals(listOf("new-arrival"), owner.pendingForTest8884().map { it.mint })
        assertFalse(owner.save8884(at + 1L, checkpoint))
        assertEquals(bytes, checkpoint.readText())
        assertFalse(field("loaded").getBoolean(owner))
    }

    @Test fun interruptedReadPreservesThePreexistingPendingState() {
        restart(); enqueue(wait("new-arrival"))
        assertFalse(owner.load8884(checkpoint) { throw java.io.IOException("after a prefix read") })
        assertEquals(listOf("new-arrival"), owner.pendingForTest8884().map { it.mint })
        assertFalse(field("loaded").getBoolean(owner))
    }

    @Test fun failedReadCanRetryTheWholeBookWithOriginalIdentityAndClocks() {
        checkpoint.writeText("{bad\n"); restart()
        assertFalse(owner.load8884(checkpoint))
        val original = wait()
        checkpoint.writeText(owner.encode8884(original) + "\n")
        assertTrue(owner.load8884(checkpoint))
        assertEquals(original, owner.pendingForTest8884().single())
        assertEquals(at, owner.pendingForTest8884().single().atMs)
    }

    @Test fun failedRenameKeepsPreviousBytesAndDirtyWorkForRetry() {
        checkpoint.writeText("preceding durable bytes")
        enqueue(wait())
        assertFalse(owner.save8884(at, checkpoint) { _, _ -> false })
        assertEquals("preceding durable bytes", checkpoint.readText())
        assertTrue(field("dirty").getBoolean(owner))
        assertEquals(0L, field("savedAtMs").getLong(owner))
        assertTrue(owner.save8884(at + 1L, checkpoint))
        assertFalse(field("dirty").getBoolean(owner))
        assertEquals(at + 1L, field("savedAtMs").getLong(owner))
        assertEquals(listOf(wait()), owner.readCheckpoint9320(checkpoint))
    }

    @Test fun failedTemporaryWriteKeepsPreviousBytesAndDirtyWork() {
        checkpoint.writeText("preceding durable bytes")
        File(dir, "research_follow_8884.jsonl.tmp").mkdirs()
        enqueue(wait())
        assertFalse(owner.save8884(at, checkpoint))
        assertEquals("preceding durable bytes", checkpoint.readText())
        assertTrue(field("dirty").getBoolean(owner))
        assertEquals(0L, field("savedAtMs").getLong(owner))
    }

    @Test fun failedEncodingCannotDeleteOrReplaceThePreviousBook() {
        checkpoint.writeText("preceding durable bytes")
        enqueue(wait().copy(entryUsd = Double.POSITIVE_INFINITY))
        assertFalse(owner.save8884(at, checkpoint))
        assertEquals("preceding durable bytes", checkpoint.readText())
        assertTrue(field("dirty").getBoolean(owner))
    }

    @Test fun successfulSnapshotCannotClearAConcurrentNewArrival() {
        enqueue(wait())
        val later = wait("later-arrival")
        assertTrue(owner.save8884(at, checkpoint) { temp, dest -> enqueue(later); temp.renameTo(dest) })
        assertTrue(field("dirty").getBoolean(owner))
        assertEquals(listOf(wait()), owner.readCheckpoint9320(checkpoint))
        assertTrue(owner.save8884(at + 1L, checkpoint))
        assertEquals(listOf(wait(), later), owner.readCheckpoint9320(checkpoint))
    }

    @Test fun anAbsentCheckpointIsAValidEmptyRestore() {
        restart()
        assertTrue(owner.load8884(checkpoint))
        assertTrue(owner.pendingForTest8884().isEmpty())
        assertTrue(field("loaded").getBoolean(owner))
    }

    @Test fun durableInputIsDeletedOnlyAfterItsCheckpointCommits() {
        val file = input(listOf(wait()))
        assertTrue(owner.ingestFiles9320(dir, at) {
            assertTrue(file.exists())
            owner.save8884(at, checkpoint)
        })
        assertFalse(file.exists())
        assertEquals(listOf(wait()), owner.readCheckpoint9320(checkpoint))
    }

    @Test fun failedInputCheckpointKeepsItsFileAndRetryDoesNotDuplicateTheDecision() {
        val file = input(listOf(wait()))
        assertFalse(owner.ingestFiles9320(dir, at) { false })
        assertTrue(file.exists())
        assertEquals(1, owner.pendingForTest8884().size)
        assertTrue(owner.ingestFiles9320(dir, at + 1L) { owner.save8884(at + 1L, checkpoint) })
        assertFalse(file.exists())
        assertEquals(listOf(wait()), owner.pendingForTest8884())
    }

    @Test fun restartBetweenCommitAndInputAckDoesNotRepeatTheObligation() {
        val file = input(listOf(wait()))
        assertFalse(owner.ingestFiles9320(dir, at) { assertTrue(owner.save8884(at, checkpoint)); false })
        restart(); assertTrue(owner.load8884(checkpoint))
        assertTrue(owner.ingestFiles9320(dir, at + 1L) { owner.save8884(at + 1L, checkpoint) })
        assertFalse(file.exists())
        assertEquals(listOf(wait()), owner.pendingForTest8884())
    }

    @Test fun malformedInputRemainsAvailableWithoutPublishingItsValidPrefix() {
        val file = input(listOf(wait()))
        file.appendText("{incomplete\n")
        assertTrue(owner.ingestFiles9320(dir, at) { error("invalid file cannot be acknowledged") })
        assertTrue(file.exists())
        assertTrue(owner.pendingForTest8884().isEmpty())
    }

    @Test fun inputCapacityWaitKeepsItsIdentityOnDiskInsteadOfEvictingLongHolds() {
        repeat(30_000) { enqueue(wait("existing-$it")) }
        val file = input(listOf(wait()))
        assertTrue(owner.ingestFiles9320(dir, at) { error("full book cannot acknowledge this input") })
        assertTrue(file.exists())
        assertEquals(30_000, owner.pendingForTest8884().size)
        assertEquals("existing-0", owner.pendingForTest8884().first().mint)
        synchronized(pending()) { pending().removeFirst() }
        assertTrue(owner.ingestFiles9320(dir, at + 1L) { owner.save8884(at + 1L, checkpoint) })
        assertFalse(file.exists())
        assertEquals(30_000, owner.pendingForTest8884().size)
        assertEquals(mint, owner.pendingForTest8884().last().mint)
    }

    @Test fun invalidEntryAndNegativeDecisionClockCannotEnterTheRestoredBook() {
        assertNull(owner.decode8884(owner.encode8884(wait().copy(atMs = -1L))))
        assertNull(owner.decode8884(owner.encode8884(wait()).replace("\"e\":0.001", "\"e\":0")))
    }
}
