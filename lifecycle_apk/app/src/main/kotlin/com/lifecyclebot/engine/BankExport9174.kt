package com.lifecyclebot.engine

import android.content.ContentValues
import android.content.ContentResolver
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * V5.0.9174 §EXPORT_THE_WHOLE_BANK — owner, 2 Dec 04:40: "we have literally 11 months of data in this app ... can we not
 * compile all of that and build a super bank of pockets edge entries trades etc." The exports in the conversation held 22
 * days (9 Nov - 2 Dec: the edge dataset, research rows, launch hour, runner study); the trade journal, every learner's own
 * store and anything older stayed on the phone. This writes them all, on the owner's tap, so the bank can hold everything.
 *
 * What leaves the phone: the app's own data files (files/, databases/, no_backup/) whose names are data stores
 * ([DATA_EXT_9174]) — the trade journal, learner rows, models, ledgers, datasets. What never does:
 *  - shared_prefs/ (never walked: settings and the encrypted key store live there) and the cache (the raw heap dump);
 *  - any file whose name reads like settings, credentials, a wallet or a key ([NAME_DENY_9174]);
 *  - any file holding one of the app's real secrets byte for byte (the wallet and treasury private keys, the vault
 *    mnemonic and key, the Hyperliquid agent key, every API key and token in the config): each candidate is scanned for
 *    each secret before it is written, and a hit is skipped and named in the manifest without its contents.
 * The archive is written as zip parts targeting [PART_BYTES_9174] (a part closes after the file that crosses it) to
 * Downloads/AATE, each standalone, with a manifest of what went in and what was skipped and why. A part becomes
 * available only after the complete ZIP and its output stream have closed successfully.
 */
object BankExport9174 {
    private const val PART_BYTES_9174 = 150L * 1024L * 1024L
    private const val MIN_SECRET_LEN_9174 = 16
    private val DATA_EXT_9174 = Regex("(?i).*\\.(jsonl|jsonl\\.gz|bin|json|txt|db|csv|gz|dat)$")
    private val NAME_DENY_9174 = Regex(
        "(?i).*(pref|offload|cred|secret|secure|private|keystore|mnemonic|signed_tx|wallet|vault|config|settings|auth|cookie|api|" +
            "session|voices|heapmap|tts_|\\.mp3|\\.wav|-journal|-wal|-shm|\\.tmp|\\.lock).*")

    @Volatile private var running = false
    @Volatile private var last9174 = "none taken"

    fun isRunning9174(): Boolean = running

    /** Pure: why a file named [name] is not a data store to export, or null when it is one. */
    internal fun refusal9174(name: String): String? = when {
        NAME_DENY_9174.matches(name) -> "NAME_SENSITIVE"
        !DATA_EXT_9174.matches(name) -> "NOT_A_DATA_STORE"
        else -> null
    }

    /** Pure: does [input] contain any of [secrets] byte for byte? Reads in chunks with an overlap of the longest secret. */
    internal fun holdsSecret9174(input: InputStream, secrets: List<ByteArray>): Boolean {
        val keys = secrets.filter { it.size >= MIN_SECRET_LEN_9174 }
        if (keys.isEmpty()) return false
        val keep = keys.maxOf { it.size } - 1
        // V5.0.9407 — one reused window (the carried tail, then the chunk) instead of two new arrays per 1 MB read: the
        //    03:43 report caught the export at 5.3 % of CPU samples while the app was blocked on GC 45-80 % of the time;
        //    `carry + buf.copyOf(n)` allocated about 2 MB per MB scanned (~2 GB per export). Same bytes searched, same answer.
        val chunk = 1 shl 20
        val window = ByteArray(keep + chunk)
        var carried = 0
        while (true) {
            val n = input.read(window, carried, chunk)
            if (n <= 0) return false
            val len = carried + n
            if (keys.any { indexOfIn9407(window, len, it) >= 0 }) return true
            val next = minOf(keep, len)
            System.arraycopy(window, len - next, window, 0, next)
            carried = next
        }
    }

    /** Pure (V5.0.9407): [indexOf9174] over the first [len] bytes of [hay]. */
    internal fun indexOfIn9407(hay: ByteArray, len: Int, needle: ByteArray): Int {
        if (needle.isEmpty() || len < needle.size) return -1
        val first = needle[0]
        var i = 0
        val last = len - needle.size
        while (i <= last) {
            if (hay[i] == first) {
                var k = 1
                while (k < needle.size && hay[i + k] == needle[k]) k++
                if (k == needle.size) return i
            }
            i++
        }
        return -1
    }

    /** Pure: the first index of [needle] in [hay], or -1. */
    internal fun indexOf9174(hay: ByteArray, needle: ByteArray): Int {
        if (needle.isEmpty() || hay.size < needle.size) return -1
        val first = needle[0]
        var i = 0
        val last = hay.size - needle.size
        while (i <= last) {
            if (hay[i] == first) {
                var k = 1
                while (k < needle.size && hay[i + k] == needle[k]) k++
                if (k == needle.size) return i
            }
            i++
        }
        return -1
    }

    /** The app's real secrets, as UTF-8 bytes: every config string field named like a key / token / secret, the vault, HL. */
    private fun secrets9174(app: Context): List<ByteArray> {
        val out = ArrayList<String>()
        try {
            val cfg = com.lifecyclebot.data.ConfigStore.load(app)
            for (f in cfg.javaClass.declaredFields) {
                if (f.type != String::class.java) continue
                val n = f.name
                if (n == "activeToken" || !com.lifecyclebot.engine.Rx9764.of("(?i).*(key|secret|token|password|mnemonic|seed|b58).*").matches(n)) continue
                try { f.isAccessible = true; (f.get(cfg) as? String)?.let { out.add(it) } } catch (_: Throwable) {}
            }
        } catch (_: Throwable) {}
        try { MultiChainWalletVault6546.load(app)?.let { out.add(it.mnemonic); out.add(it.solanaPrivateKeyB58) } } catch (_: Throwable) {}
        try { com.lifecyclebot.hyperliquid.HlSettings.read(app)?.let { out.add(it.agentKey) } } catch (_: Throwable) {}
        return out.map { it.trim() }.filter { it.length >= MIN_SECRET_LEN_9174 }.distinct().map { it.toByteArray(Charsets.UTF_8) }
    }

    private fun roots9174(app: Context): List<Pair<String, File>> = listOfNotNull(
        "files" to app.filesDir,
        try { app.getDatabasePath("x").parentFile?.let { "databases" to it } } catch (_: Throwable) { null },
        try { "no_backup" to app.noBackupFilesDir } catch (_: Throwable) { null },
    )

    private class Counting(out: OutputStream) : FilterOutputStream(out) {
        var bytes = 0L
        override fun write(b: Int) { out.write(b); bytes++ }
        override fun write(b: ByteArray, off: Int, len: Int) { out.write(b, off, len); bytes += len }
    }

    /** Own the unfinished destination until close succeeds; failed output must never be published as a bank. */
    internal class Part(
        val name: String,
        open: () -> OutputStream,
        private val publish: () -> Unit,
        private val remove: () -> Unit,
    ) {
        private val counting: Counting
        val zip: ZipOutputStream
        val bytes: Long get() = counting.bytes
        private var terminal = false

        init {
            var raw: OutputStream? = null
            try {
                raw = open()
                counting = Counting(raw.buffered(1 shl 16))
                zip = ZipOutputStream(counting)
            } catch (failure: Throwable) {
                try { raw?.close() } catch (cleanup: Throwable) { if (cleanup !== failure) failure.addSuppressed(cleanup) }
                try { remove() } catch (cleanup: Throwable) { if (cleanup !== failure) failure.addSuppressed(cleanup) }
                throw failure
            }
        }

        fun finish(manifest: String?) = finishManifest9174(manifest?.let { text ->
            { out: OutputStream -> out.write(text.toByteArray(Charsets.UTF_8)) }
        })

        internal fun finishManifest9174(writeManifest: ((OutputStream) -> Unit)?) {
            check(!terminal) { "Bank part already finished" }
            try {
                if (writeManifest != null) {
                    zip.putNextEntry(ZipEntry("manifest_9174.txt"))
                    writeManifest(zip)
                    zip.closeEntry()
                }
                zip.finish()
                // close also flushes the buffered destination. A close failure is an export failure.
                zip.close()
                publish()
                terminal = true
            } catch (failure: Throwable) {
                abort(failure)
                throw failure
            }
        }

        fun abort(cause: Throwable? = null) {
            if (terminal) return
            terminal = true
            var failure = cause
            try { zip.close() } catch (cleanup: Throwable) {
                if (failure == null) failure = cleanup else if (cleanup !== failure) failure.addSuppressed(cleanup)
            }
            try { remove() } catch (cleanup: Throwable) {
                if (failure == null) failure = cleanup else if (cleanup !== failure) failure.addSuppressed(cleanup)
            }
            if (cause == null) failure?.let { throw it }
        }
    }

    private fun openPart9174(app: Context, stamp: Long, index: Int): Part {
        val name = "aate_bank_9174_${stamp}_part${index}.zip"
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            openMediaStorePart9174(app.contentResolver, name)
        } else {
            val parent = requireNotNull(app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)) { "No app Downloads directory" }
            openLegacyPart9174(File(parent, "AATE"), name)
        }
    }

    internal fun openMediaStorePart9174(resolver: ContentResolver, name: String): Part {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/zip")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/AATE")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("No Downloads entry")
        return Part(name,
            open = { resolver.openOutputStream(uri) ?: error("No Downloads stream") },
            publish = {
                val published = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                check(resolver.update(uri, published, null, null) == 1) { "Bank part was not published" }
            },
            remove = { resolver.delete(uri, null, null) },
        )
    }

    internal fun openLegacyPart9174(directory: File, name: String): Part {
        check(directory.isDirectory || directory.mkdirs()) { "No app Downloads directory" }
        val target = File(directory, name)
        check(!target.exists()) { "Bank destination already exists" }
        // Same app-owned directory/filesystem: an unsupported atomic move fails without exposing a partial ZIP.
        val pending = File.createTempFile(".aate_bank_9174_", ".pending", directory)
        return Part(name,
            open = { pending.outputStream() },
            publish = {
                check(!target.exists()) { "Bank destination already exists" }
                Files.move(pending.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            },
            remove = { check(!pending.exists() || pending.delete()) { "Could not remove unfinished bank part" } },
        )
    }

    /** Owner's tap: write every data store to Downloads/AATE; [done] gets a one-line result. Runs on its own thread. */
    @Synchronized
    fun start9174(app: Context, done: (String) -> Unit) {
        if (running) { done("already running"); return }
        running = true
        Thread({
            val line = try { export9174(app) } catch (t: Throwable) { "FAILED: ${t.javaClass.simpleName}" } finally { running = false }
            last9174 = line
            try { PipelineHealthCollector.labelInc(if (line.startsWith("FAILED")) "BANK_EXPORT_FAIL_9174" else "BANK_EXPORT_OK_9174") } catch (_: Throwable) {}
            try { done(line) } catch (_: Throwable) {}
        }, "AATE-BankExport-9174").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }

    /** VACUUM INTO reads one SQLite snapshot, including committed WAL pages. The source's corruption handler is read-only. */
    private fun databaseSnapshot(app: Context, source: File): File {
        val file = File.createTempFile("bank_snapshot_", ".db", app.cacheDir)
        val keepSource = android.database.DatabaseErrorHandler { throw android.database.sqlite.SQLiteException("Unreadable source") }
        try {
            SQLiteDatabase.openDatabase(source.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS, keepSource).use {
                it.execSQL("VACUUM INTO ?", arrayOf(file.path))
            }
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS, keepSource).use { copy ->
                copy.rawQuery("PRAGMA quick_check(1)", null).use { check(it.moveToFirst() && it.getString(0) == "ok") }
            }
            return file
        } catch (e: Throwable) {
            SQLiteDatabase.deleteDatabase(file)
            throw e
        }
    }

    private fun export9174(app: Context): String {
        val secrets = secrets9174(app)
        val stamp = System.currentTimeMillis()
        return writeBank9174(app, stamp, secrets)
    }

    /** Cumulative inventory stays on disk; every published part carries its prefix and completion state. */
    private class Manifest9174(private val file: File) : java.io.Closeable {
        private val writer = try { file.bufferedWriter() } catch (failure: Throwable) {
            file.delete()
            throw failure
        }
        fun appendLine(line: String) { writer.appendLine(line) }
        fun finishPart(part: Part, complete: Boolean, parts: List<String>, files: Int, bytes: Long, skipped: Int) {
            writer.flush()
            part.finishManifest9174 { out ->
                file.inputStream().use { it.copyTo(out, 1 shl 16) }
                val footer = "export_complete=$complete part=${part.name}\n" +
                    "parts=${parts.joinToString(",")} files=$files bytes=$bytes skipped=$skipped\n"
                out.write(footer.toByteArray(Charsets.UTF_8))
            }
        }
        override fun close() { try { writer.close() } finally { file.delete() } }
    }

    internal fun writeBank9174(app: Context, stamp: Long, secrets: List<ByteArray>, partBytes: Long = PART_BYTES_9174): String {
        require(partBytes > 0L)
        return Manifest9174(File.createTempFile("bank_manifest_", ".txt", app.cacheDir)).use { manifest ->
            manifest.appendLine("AATE bank export 9174 at $stamp; secrets checked=${secrets.size}")
            val parts = ArrayList<String>()
            var part = openPart9174(app, stamp, 1).also { parts.add(it.name) }
            var files = 0; var bytes = 0L; var skipped = 0
            try {
                for ((label, root) in roots9174(app)) {
                    val all = root.walkTopDown().onEnter { it.name != "shared_prefs" && it.name != "cache" }.filter { it.isFile }.toList()
                    for (f in all) {
                        val rel = "$label/" + f.relativeTo(root).path
                        val denied = refusal9174(f.name)
                        if (denied != null) {
                            skipped++
                            manifest.appendLine("SKIP $rel $denied")
                            continue
                        }
                        val snapshot = if (f.extension.equals("db", true)) {
                            try { databaseSnapshot(app, f) } catch (e: Exception) {
                                skipped++
                                manifest.appendLine("SKIP $rel SQLITE_SNAPSHOT_FAILED ${e.javaClass.simpleName}")
                                continue
                            }
                        } else null
                        try {
                            val data = snapshot ?: f
                            val why = if (try { data.inputStream().use { holdsSecret9174(it, secrets) } } catch (_: Throwable) { true }) "HOLDS_A_SECRET_OR_UNREADABLE" else null
                            if (why != null) {
                                skipped++
                                manifest.appendLine("SKIP $rel $why")
                                continue
                            }
                            if (part.bytes >= partBytes) {
                                manifest.finishPart(part, false, parts, files, bytes, skipped)
                                part = openPart9174(app, stamp, parts.size + 1).also { parts.add(it.name) }
                            }
                            part.zip.putNextEntry(ZipEntry(rel).apply { time = f.lastModified() })
                            val copied = data.inputStream().use { it.copyTo(part.zip, 1 shl 16) }
                            part.zip.closeEntry()
                            files++
                            bytes += copied
                            manifest.appendLine("FILE $rel $copied")
                        } finally {
                            snapshot?.let { SQLiteDatabase.deleteDatabase(it) }
                        }
                    }
                }
                manifest.finishPart(part, true, parts, files, bytes, skipped)
            } catch (failure: Throwable) {
                part.abort(failure)
                throw failure
            } finally { part.abort() }
            "saved $files files (${bytes shr 20} MB raw) in ${parts.size} part(s) to Downloads/AATE: ${parts.joinToString(", ")}; skipped $skipped (manifest in each part)"
        }
    }

    /** Pure (V5.0.9174): what the export offer says. */
    internal fun offer9174(): String =
        "Saves every data store the bot keeps (the trade journal, every learner's rows and models, the datasets and ledgers) " +
            "to Downloads/AATE as complete zip parts targeting ${PART_BYTES_9174 shr 20} MB, for the offline bank. " +
            "A large data store stays whole and can make a part larger. Each part appears after it finishes and contains " +
            "an inventory; the final part marks the export complete.\n\n" +
            "Settings, keys and anything named like a wallet or credential are never included, and every file is checked " +
            "against the app's real keys and API keys before it is written: a file holding one is skipped and listed in the " +
            "manifest. Trading continues while it runs."

    fun statusLine9174(): String = "bankExport9174[${if (running) "running" else last9174}] rule=on the owner's tap only (long-press Copy on the report screen)"
}
