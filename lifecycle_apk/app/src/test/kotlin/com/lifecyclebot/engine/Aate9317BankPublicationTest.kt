package com.lifecyclebot.engine

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import org.junit.Assert.*
import org.junit.Test
import org.mockito.ArgumentMatchers.*
import org.mockito.Mockito.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.util.IdentityHashMap
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** Actual archive/part owners and real ZIP streams; only Android storage calls are replaced. */
class Aate9317BankPublicationTest {
    private class Destination(val events: MutableList<String> = arrayListOf()) : OutputStream() {
        val data = ByteArrayOutputStream()
        var closed = false
        var writeFailure: Throwable? = null
        var flushFailure: Throwable? = null
        var closeFailure: Throwable? = null
        override fun write(b: Int) { writeFailure?.let { throw it }; data.write(b) }
        override fun write(b: ByteArray, off: Int, len: Int) { writeFailure?.let { throw it }; data.write(b, off, len) }
        override fun flush() { events.add("flush"); flushFailure?.let { throw it } }
        override fun close() { events.add("close"); closed = true; closeFailure?.let { throw it } }
    }

    private class MediaFixture : AutoCloseable {
        val fields = IdentityHashMap<ContentValues, MutableMap<String, Any?>>()
        private val values = mockConstruction(ContentValues::class.java) { value, _ ->
            val entry = linkedMapOf<String, Any?>().also { fields[value] = it }
            doAnswer { entry[it.getArgument<String>(0)] = it.getArgument<String?>(1); null }
                .`when`(value).put(anyString(), anyString())
            doAnswer { entry[it.getArgument<String>(0)] = it.getArgument<Int>(1); null }
                .`when`(value).put(anyString(), anyInt())
        }
        val resolver = mock(ContentResolver::class.java)
        val uri = mock(Uri::class.java)
        val events = arrayListOf<String>()
        val destination = Destination(events)
        var inserted: Map<String, Any?>? = null
        var visible = false
        var deleted = false
        var nullInsert = false
        var nullStream = false
        var insertFailure: Throwable? = null
        var openFailure: Throwable? = null
        var publishFailure: Throwable? = null
        var publishCount = 1

        init {
            try {
                doAnswer {
                    events.add("insert")
                    insertFailure?.let { failure -> throw failure }
                    if (nullInsert) null else {
                        inserted = fields.getValue(it.getArgument(1)).toMap()
                        visible = inserted?.get(MediaStore.MediaColumns.IS_PENDING) != 1
                        uri
                    }
                }.`when`(resolver).insert(nullable(Uri::class.java), any(ContentValues::class.java))
                doAnswer {
                    events.add("open")
                    openFailure?.let { failure -> throw failure }
                    if (nullStream) null else destination
                }.`when`(resolver).openOutputStream(uri)
                doAnswer {
                    events.add("publish")
                    assertTrue("the destination must already be closed", destination.closed)
                    assertEquals(0, fields.getValue(it.getArgument(1))[MediaStore.MediaColumns.IS_PENDING])
                    publishFailure?.let { failure -> throw failure }
                    if (publishCount == 1) visible = true
                    publishCount
                }.`when`(resolver).update(eq(uri), any(ContentValues::class.java), isNull(), isNull())
                doAnswer { events.add("delete"); deleted = true; visible = false; 1 }
                    .`when`(resolver).delete(eq(uri), isNull(), isNull())
            } catch (failure: Throwable) {
                values.close()
                throw failure
            }
        }

        fun open(): BankExport9174.Part = BankExport9174.openMediaStorePart9174(resolver, "aate_bank_9174_1_part1.zip")
        override fun close() = values.close()
    }

    private fun put(part: BankExport9174.Part, name: String = "files/example.txt", bytes: ByteArray = "original bytes".toByteArray()) {
        part.zip.putNextEntry(ZipEntry(name))
        part.zip.write(bytes)
        part.zip.closeEntry()
    }

    private fun thrown(block: () -> Unit): Throwable {
        var result: Throwable? = null
        try { block() } catch (failure: Throwable) { result = failure }
        return result ?: throw AssertionError("expected the operation to fail")
    }

    private fun entries(file: File): Map<String, ByteArray> = ZipFile(file).use { zip ->
        zip.entries().asSequence().associate { entry ->
            val bytes = zip.getInputStream(entry).use { it.readBytes() }
            assertEquals(entry.size, bytes.size.toLong())
            assertEquals(entry.crc, CRC32().apply { update(bytes) }.value)
            entry.name to bytes
        }
    }

    private fun entries(bytes: ByteArray): Map<String, ByteArray> {
        val file = Files.createTempFile("bank9317-verified", ".zip").toFile()
        try { file.writeBytes(bytes); return entries(file) } finally { file.delete() }
    }

    @Test fun pendingMediaDownloadBecomesVisibleOnlyAfterCompleteClosedZip() {
        MediaFixture().use { f ->
            val part = f.open()
            assertEquals(1, f.inserted?.get(MediaStore.MediaColumns.IS_PENDING))
            assertEquals("application/zip", f.inserted?.get(MediaStore.MediaColumns.MIME_TYPE))
            assertEquals("${Environment.DIRECTORY_DOWNLOADS}/AATE", f.inserted?.get(MediaStore.MediaColumns.RELATIVE_PATH))
            assertFalse(f.visible)
            put(part)
            part.zip.flush()
            assertFalse("even flushed local entries are not a completed download", f.visible)
            assertFalse(f.destination.closed)
            part.finish("the complete bank manifest\n")
            assertTrue(f.visible)
            assertFalse(f.deleted)
            assertTrue(f.events.indexOf("close") < f.events.indexOf("publish"))
            val rows = entries(f.destination.data.toByteArray())
            assertEquals(setOf("files/example.txt", "manifest_9174.txt"), rows.keys)
            assertArrayEquals("original bytes".toByteArray(), rows.getValue("files/example.txt"))
            assertEquals("the complete bank manifest\n", rows.getValue("manifest_9174.txt").toString(Charsets.UTF_8))
        }
    }

    @Test fun missingOrThrowingOutputStreamDeletesItsPendingRow() {
        for (missing in listOf(true, false)) MediaFixture().use { f ->
            f.nullStream = missing
            if (!missing) f.openFailure = IOException("injected open failure")
            thrown { f.open() }
            assertEquals(listOf("insert", "open", "delete"), f.events)
            assertTrue(f.deleted)
            assertFalse(f.visible)
        }
    }

    @Test fun rejectedInsertDoesNotAttemptAStreamOrPublish() {
        for (missing in listOf(true, false)) MediaFixture().use { f ->
            f.nullInsert = missing
            if (!missing) f.insertFailure = IOException("injected insert failure")
            thrown { f.open() }
            assertEquals(listOf("insert"), f.events)
            assertNull(f.inserted)
            assertFalse(f.visible)
        }
    }

    @Test fun failedZipWriteNeverPublishesAndDeletesPendingRow() {
        MediaFixture().use { f ->
            val part = f.open()
            put(part)
            val failure = IOException("injected write failure")
            f.destination.writeFailure = failure
            assertSame(failure, thrown { part.finish("manifest") })
            assertTrue(f.deleted)
            assertFalse(f.visible)
            assertFalse(f.events.contains("publish"))
            part.abort()
            assertEquals(1, f.events.count { it == "delete" })
        }
    }

    @Test fun failedDestinationFlushOrCloseCannotReportSuccess() {
        for (stage in listOf("flush", "close")) MediaFixture().use { f ->
            val part = f.open()
            put(part)
            val failure = IOException("injected $stage failure")
            if (stage == "flush") f.destination.flushFailure = failure else f.destination.closeFailure = failure
            assertSame(failure, thrown { part.finish(null) })
            assertTrue(f.deleted)
            assertFalse(f.visible)
            assertFalse(f.events.contains("publish"))
        }
    }

    @Test fun failedPublicationDeletesTheAlreadyClosedPendingRow() {
        for (stage in listOf("zero", "throw")) MediaFixture().use { f ->
            val part = f.open()
            put(part)
            if (stage == "zero") f.publishCount = 0 else f.publishFailure = IOException("injected publish failure")
            thrown { part.finish("manifest") }
            assertTrue(f.destination.closed)
            assertTrue(f.deleted)
            assertFalse(f.visible)
            assertTrue(f.events.indexOf("close") < f.events.indexOf("publish"))
            assertTrue(f.events.indexOf("publish") < f.events.indexOf("delete"))
        }
    }

    @Test fun abortKeepsTheOriginalFailureAndCleansOnlyOnce() {
        val failure = IOException("original input failure")
        val cleanup = IOException("injected cleanup failure")
        val sink = Destination().apply { closeFailure = failure }
        var removed = 0
        var published = 0
        val part = BankExport9174.Part("part.zip", { sink }, { published++ }, { removed++; throw cleanup })
        part.abort(failure)
        part.abort()
        assertEquals(1, removed)
        assertEquals(0, published)
        assertArrayEquals(arrayOf(cleanup), failure.suppressed)
    }

    @Test fun successfulPartCannotBeAbortedOrPublishedTwice() {
        val sink = Destination()
        var published = 0
        var removed = 0
        val part = BankExport9174.Part("part.zip", { sink }, { published++ }, { removed++ })
        put(part)
        part.finish(null)
        part.abort()
        thrown { part.finish(null) }
        assertEquals(1, published)
        assertEquals(0, removed)
        assertEquals(setOf("files/example.txt"), entries(sink.data.toByteArray()).keys)
    }

    @Test fun legacyFinalNameAppearsOnlyAfterClosedZip() {
        val directory = Files.createTempDirectory("bank9317-legacy").toFile()
        try {
            val target = File(directory, "aate_bank_9174_1_part1.zip")
            val part = BankExport9174.openLegacyPart9174(directory, target.name)
            put(part)
            part.zip.flush()
            assertFalse(target.exists())
            assertTrue(directory.listFiles()!!.single().name.endsWith(".pending"))
            part.finish("complete")
            assertEquals(listOf(target.name), directory.listFiles()!!.map { it.name })
            assertEquals(setOf("files/example.txt", "manifest_9174.txt"), entries(target).keys)
        } finally { directory.deleteRecursively() }
    }

    @Test fun legacyAbortRemovesStagingAndDoesNotExposeFinalName() {
        val directory = Files.createTempDirectory("bank9317-abort").toFile()
        try {
            val part = BankExport9174.openLegacyPart9174(directory, "aate_bank_9174_1_part1.zip")
            put(part)
            part.abort(IOException("input disappeared"))
            assertTrue(directory.listFiles()!!.isEmpty())
            part.abort()
        } finally { directory.deleteRecursively() }
    }

    @Test fun legacyPublishRefusesToReplaceAnExistingCompletedFile() {
        val directory = Files.createTempDirectory("bank9317-collision").toFile()
        try {
            val target = File(directory, "aate_bank_9174_1_part1.zip")
            val part = BankExport9174.openLegacyPart9174(directory, target.name)
            put(part)
            target.writeText("earlier completed output")
            thrown { part.finish(null) }
            assertEquals("earlier completed output", target.readText())
            assertEquals(listOf(target.name), directory.listFiles()!!.map { it.name })
        } finally { directory.deleteRecursively() }
    }

    private class BankFixture : AutoCloseable {
        val root = Files.createTempDirectory("bank9317-owner").toFile()
        val files = File(root, "files").apply { mkdirs() }
        val databases = File(root, "databases").apply { mkdirs() }
        val backup = File(root, "no_backup").apply { mkdirs() }
        val cache = File(root, "cache").apply { mkdirs() }
        val external = File(root, "external").apply { mkdirs() }
        val output = File(external, "AATE")
        val app = mock(Context::class.java).also {
            `when`(it.filesDir).thenReturn(files)
            `when`(it.getDatabasePath("x")).thenReturn(File(databases, "x"))
            `when`(it.noBackupFilesDir).thenReturn(backup)
            `when`(it.cacheDir).thenReturn(cache)
            `when`(it.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)).thenReturn(external)
        }
        override fun close() { root.deleteRecursively() }
    }

    @Test fun eachRolloverIsAnIndependentZipAndOnlyLastContainsFullManifest() {
        // Android's ordinary JVM test boundary uses SDK_INT=0; the API29 provider path is exercised above.
        assertTrue(Build.VERSION.SDK_INT < Build.VERSION_CODES.Q)
        BankFixture().use { f ->
            val secret = "9317_secret_that_must_be_excluded".toByteArray()
            val source = linkedMapOf("a.txt" to "alpha", "b.json" to "{\"b\":2}", "c.bin" to "gamma")
            source.forEach { (name, text) -> File(f.files, name).writeText(text) }
            File(f.files, "wallet.json").writeText("never export")
            File(f.files, "payload.txt").writeBytes("prefix ".toByteArray() + secret + " suffix".toByteArray())
            File(f.files, "image.png").writeText("not a data store")

            val result = BankExport9174.writeBank9174(f.app, 123L, listOf(secret), partBytes = 1L)
            val names = (1..3).map { "aate_bank_9174_123_part$it.zip" }
            assertEquals(names.toSet(), f.output.listFiles()!!.map { it.name }.toSet())
            val parts = names.map { entries(File(f.output, it)) }
            // A completed part is independently reviewable even when a later part never arrives.
            for (i in 0..1) {
                val prefix = parts[i].getValue("manifest_9174.txt").toString(Charsets.UTF_8)
                assertTrue(prefix.contains("export_complete=false part=${names[i]}\n"))
                assertFalse(prefix.contains("export_complete=true"))
                assertEquals(i + 1, prefix.lineSequence().count { it.startsWith("FILE ") })
            }
            val combined = parts.flatMap { it.entries }.associate { it.key to it.value }
            source.forEach { (name, text) ->
                assertArrayEquals(text.toByteArray(), combined.getValue("files/$name"))
                assertEquals(text, File(f.files, name).readText())
            }
            assertEquals(source.keys.map { "files/$it" }.toSet() + "manifest_9174.txt", combined.keys)
            val manifest = parts.last().getValue("manifest_9174.txt").toString(Charsets.UTF_8)
            val rawBytes = source.values.sumOf { it.toByteArray().size }
            assertTrue(manifest.startsWith("AATE bank export 9174 at 123; secrets checked=1\n"))
            assertTrue(manifest.contains("SKIP files/wallet.json NAME_SENSITIVE\n"))
            assertTrue(manifest.contains("SKIP files/payload.txt HOLDS_A_SECRET_OR_UNREADABLE\n"))
            assertTrue(manifest.contains("SKIP files/image.png NOT_A_DATA_STORE\n"))
            assertTrue(manifest.contains("export_complete=true part=${names.last()}\n"))
            assertTrue(manifest.endsWith("parts=${names.joinToString(",")} files=3 bytes=$rawBytes skipped=3\n"))
            assertTrue(result.startsWith("saved 3 files"))
            assertTrue(result.contains("in 3 part(s)"))
            assertTrue("temporary inventory must not survive success", f.cache.listFiles()!!.isEmpty())
        }
    }

    @Test fun failedLaterPartKeepsEarlierCompletedPartsAndDoesNotCreateAFinalManifest() {
        assertTrue(Build.VERSION.SDK_INT < Build.VERSION_CODES.Q)
        BankFixture().use { f ->
            File(f.files, "a.txt").writeText("first")
            File(f.files, "b.txt").writeText("second")
            f.output.mkdirs()
            val earlier = File(f.output, "aate_bank_9174_456_part2.zip").apply { writeText("unrelated existing output") }
            thrown { BankExport9174.writeBank9174(f.app, 456L, emptyList(), partBytes = 1L) }
            val first = File(f.output, "aate_bank_9174_456_part1.zip")
            val rows = entries(first)
            assertEquals(2, rows.size)
            val partial = rows.getValue("manifest_9174.txt").toString(Charsets.UTF_8)
            assertTrue(partial.contains("export_complete=false part=${first.name}\n"))
            assertFalse(partial.contains("export_complete=true"))
            assertEquals("unrelated existing output", earlier.readText())
            assertEquals(setOf(first.name, earlier.name), f.output.listFiles()!!.map { it.name }.toSet())
            assertTrue("temporary inventory must not survive failure", f.cache.listFiles()!!.isEmpty())
        }
    }

    @Test fun streamedManifestFailureKeepsTheOriginalFailureAndNeverPublishes() {
        MediaFixture().use { f ->
            val part = f.open()
            put(part)
            val failure = IOException("inventory input failed after a prefix")
            val caught = thrown { part.finishManifest9174 { out ->
                out.write("partial inventory".toByteArray())
                throw failure
            } }
            assertSame(failure, caught)
            assertTrue(f.deleted)
            assertFalse(f.visible)
            assertFalse(f.events.contains("publish"))
            part.abort()
            assertEquals(1, f.events.count { it == "delete" })
        }
    }

    @Test fun streamedManifestIsCompleteBeforePublicationWithoutAnAllBytesInput() {
        val sink = Destination()
        var published = false
        val part = BankExport9174.Part("part.zip", { sink }, { published = true }, {})
        put(part)
        val block = ByteArray(65_536) { (it % 251).toByte() }
        part.finishManifest9174 { out ->
            repeat(33) {
                assertFalse(published)
                out.write(block)
            }
        }
        assertTrue(published)
        assertTrue(sink.closed)
        val bytes = entries(sink.data.toByteArray()).getValue("manifest_9174.txt")
        assertEquals(33 * block.size, bytes.size)
        for (i in bytes.indices) assertEquals(block[i % block.size], bytes[i])
    }
}
