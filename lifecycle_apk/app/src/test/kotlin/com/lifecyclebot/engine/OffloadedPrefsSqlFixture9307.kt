package com.lifecyclebot.engine

import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.database.sqlite.SQLiteStatement
import org.mockito.ArgumentMatchers.*
import org.mockito.MockedConstruction
import org.mockito.Mockito.*
import java.io.Closeable
import java.nio.file.Files
import java.lang.reflect.InvocationTargetException
import java.sql.Connection
import java.sql.DriverManager
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Only Android API boundaries are adapted. Production Editor/Store/reader/writer remain unchanged. */
internal class OffloadedPrefsSqlFixture9307(private val databaseEncoding9308: String = "UTF-8") : Closeable {
    private val directory = Files.createTempDirectory("offloaded9307").toFile()
    private val connections = ConcurrentHashMap<Long, Connection>()
    private val successful = ThreadLocal.withInitial { false }
    private val values = ConcurrentHashMap<ContentValues, MutableMap<String, Any?>>()
    private val db = mock(SQLiteDatabase::class.java)
    private val construction: MockedConstruction<ContentValues>
    val failNextRead = AtomicBoolean(false)
    val failNextEncodingRead9318 = AtomicBoolean(false)
    @Volatile var reportedEncoding9318: String? = null
    var maxRowBytes9308: Int = Int.MAX_VALUE
    @Volatile var onCursorClose: ((String) -> Unit)? = null
    /** Observes actual production bind values during execution, without adding a payload history. */
    @Volatile var onStatement9318: ((String, List<Any?>) -> Unit)? = null
    @Volatile var onStatementClosed9318: (() -> Unit)? = null

    private fun writer(): ExecutorService = OffloadedPrefs8501::class.java.getDeclaredField("writer")
        .apply { isAccessible = true }.get(OffloadedPrefs8501) as ExecutorService

    private fun connection(): Connection = connections.computeIfAbsent(Thread.currentThread().id) {
        DriverManager.getConnection("jdbc:sqlite:${directory.resolve("prefs.db")}").also { c ->
            c.createStatement().use { it.execute("PRAGMA busy_timeout=5000") }
        }
    }

    private fun interceptValues(): MockedConstruction<ContentValues> = mockConstruction(ContentValues::class.java) { value, _ ->
        val fields = linkedMapOf<String, Any?>()
        values[value] = fields
        doAnswer { a -> fields[a.getArgument<String>(0)] = a.getArgument<String?>(1); null }
            .`when`(value).put(anyString(), anyString())
        doAnswer { a -> fields[a.getArgument<String>(0)] = a.getArgument<Int>(1); null }
            .`when`(value).put(anyString(), anyInt())
    }

    init {
        Class.forName("org.sqlite.JDBC")
        require(databaseEncoding9308 in setOf("UTF-8", "UTF-16le", "UTF-16be"))
        sql("PRAGMA encoding='$databaseEncoding9308'")
        sql("PRAGMA journal_mode=WAL")
        sql("CREATE TABLE kv(ns TEXT NOT NULL,k TEXT NOT NULL,t INTEGER NOT NULL,v TEXT,PRIMARY KEY(ns,k))")
        sql("CREATE TABLE migrated(ns TEXT PRIMARY KEY)")
        connection().createStatement().use { statement ->
            statement.executeQuery("PRAGMA encoding").use { result ->
                check(result.next() && result.getString(1).equals(databaseEncoding9308, ignoreCase = true)) {
                    "SQLite fixture did not create the requested database encoding"
                }
            }
        }
        // Local-test android.jar has no ContentValues implementation. Install its boundary stand-in on
        // the actual production writer thread, where all tested Editor writes construct these values.
        construction = writer().submit(Callable { interceptValues() }).get(5, TimeUnit.SECONDS)

        doAnswer { a ->
            val sql = a.getArgument<String>(0)
            if (failNextRead.compareAndSet(true, false)) throw IllegalStateException("injected read failure")
            if (sql == "PRAGMA encoding" && failNextEncodingRead9318.compareAndSet(true, false))
                throw IllegalStateException("injected encoding metadata failure")
            val rows = connection().prepareStatement(sql).use { p ->
                a.getArgument<Array<String>?>(1)?.forEachIndexed { i, value -> p.setString(i + 1, value) }
                p.executeQuery().use { r -> buildList { while (r.next()) add((1..r.metaData.columnCount).map { r.getObject(it) }) } }
            }.let { rows -> if (sql == "PRAGMA encoding" && reportedEncoding9318 != null) listOf(listOf(reportedEncoding9318)) else rows }
            // A controlled per-row CursorWindow limit; default fixture behavior is unchanged.
            if (maxRowBytes9308 != Int.MAX_VALUE) check(rows.none { row -> 32L + row.sumOf { value -> when (value) {
                is String -> value.toByteArray(Charsets.UTF_8).size.toLong()
                is ByteArray -> value.size.toLong()
                else -> 8L
            } } > maxRowBytes9308 }) { "injected CursorWindow row limit" }
            var index = -1
            var closed = false
            mock(Cursor::class.java).also { c ->
                `when`(c.moveToFirst()).thenAnswer { index = 0; rows.isNotEmpty() }
                `when`(c.moveToNext()).thenAnswer { index++; index < rows.size }
                `when`(c.getString(anyInt())).thenAnswer { rows[index][it.getArgument<Int>(0)]?.toString() }
                `when`(c.getBlob(anyInt())).thenAnswer { rows[index][it.getArgument<Int>(0)] as ByteArray }
                `when`(c.getInt(anyInt())).thenAnswer { (rows[index][it.getArgument<Int>(0)] as Number).toInt() }
                `when`(c.getLong(anyInt())).thenAnswer { (rows[index][it.getArgument<Int>(0)] as Number).toLong() }
                `when`(c.isNull(anyInt())).thenAnswer { rows[index][it.getArgument<Int>(0)] == null }
                doAnswer { if (!closed) { closed = true; onCursorClose?.invoke(sql) }; null }.`when`(c).close()
            }
        }.`when`(db).rawQuery(anyString(), any())
        doAnswer { a ->
            val table = a.getArgument<String>(0)
            val fields = checkNotNull(values[a.getArgument<ContentValues>(2)])
            val conflict = if (a.getArgument<Int>(3) == SQLiteDatabase.CONFLICT_IGNORE) "IGNORE" else "REPLACE"
            val query = "INSERT OR $conflict INTO $table (${fields.keys.joinToString(",")}) VALUES (${fields.keys.joinToString(",") { "?" }})"
            onStatement9318?.invoke(query, fields.values.toList())
            val changed = connection().prepareStatement(query).use { p ->
                fields.values.forEachIndexed { i, value -> p.setObject(i + 1, value) }
                p.executeUpdate()
            }
            // Android executeInsert's native contract returns -1 when SQLite reports no changed rows.
            if (changed == 0) -1L else connection().createStatement().use { p ->
                p.executeQuery("SELECT last_insert_rowid()").use { it.next(); it.getLong(1) }
            }
        }.`when`(db).insertWithOnConflict(anyString(), isNull(), any(ContentValues::class.java), anyInt())
        doAnswer { a ->
            val query = a.getArgument<String>(0)
            val parameters = sortedMapOf<Int, Any?>()
            var closed = false
            mock(SQLiteStatement::class.java).also { statement ->
                doAnswer { b -> parameters[b.getArgument<Int>(0)] = b.getArgument<String>(1); null }
                    .`when`(statement).bindString(anyInt(), anyString())
                doAnswer { b -> parameters[b.getArgument<Int>(0)] = b.getArgument<Long>(1); null }
                    .`when`(statement).bindLong(anyInt(), anyLong())
                doAnswer { b -> parameters[b.getArgument<Int>(0)] = b.getArgument<ByteArray>(1); null }
                    .`when`(statement).bindBlob(anyInt(), any(ByteArray::class.java))
                `when`(statement.executeInsert()).thenAnswer {
                    check(!closed)
                    onStatement9318?.invoke(query, parameters.values.toList())
                    val changed = connection().prepareStatement(query).use { p ->
                        parameters.forEach { (index, value) ->
                            if (value is ByteArray) p.setBytes(index, value) else p.setObject(index, value)
                        }
                        p.executeUpdate()
                    }
                    if (changed == 0) -1L else connection().createStatement().use { p ->
                        p.executeQuery("SELECT last_insert_rowid()").use { it.next(); it.getLong(1) }
                    }
                }
                doAnswer { closed = true; parameters.clear(); onStatementClosed9318?.invoke(); null }.`when`(statement).close()
            }
        }.`when`(db).compileStatement(anyString())
        doAnswer { a ->
            connection().prepareStatement("DELETE FROM ${a.getArgument<String>(0)} WHERE ${a.getArgument<String>(1)}").use { p ->
                a.getArgument<Array<String>>(2).forEachIndexed { i, value -> p.setString(i + 1, value) }
                p.executeUpdate()
            }
        }.`when`(db).delete(anyString(), anyString(), any())
        doAnswer { connection().autoCommit = false; successful.set(false); null }.`when`(db).beginTransaction()
        doAnswer { successful.set(true); null }.`when`(db).setTransactionSuccessful()
        doAnswer {
            val c = connection()
            try { if (successful.get()) c.commit() else c.rollback() } finally { c.autoCommit = true }
            null
        }.`when`(db).endTransaction()
    }

    fun store(namespace: String): SharedPreferences {
        val constructor = Class.forName("com.lifecyclebot.engine.OffloadedPrefs8501\$Store")
            .getDeclaredConstructor(String::class.java, SQLiteDatabase::class.java)
        constructor.isAccessible = true
        return constructor.newInstance(namespace, db) as SharedPreferences
    }
    /** Exercise the real singleton open path with only its Context/SQLiteOpenHelper boundary supplied. */
    fun <T> withOpenContext9318(namespace: String, block: (Context) -> T): T {
        val helperField = OffloadedPrefs8501::class.java.getDeclaredField("helper").apply { isAccessible = true }
        val storesField = OffloadedPrefs8501::class.java.getDeclaredField("stores").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val stores = storesField.get(OffloadedPrefs8501) as MutableMap<String, Any>
        check(!stores.containsKey(namespace))
        val previousHelper = helperField.get(OffloadedPrefs8501)
        val helperClass = Class.forName("com.lifecyclebot.engine.OffloadedPrefs8501\$Helper").asSubclass(SQLiteOpenHelper::class.java)
        val helper = mock(helperClass)
        `when`(helper.writableDatabase).thenReturn(db)
        val app = mock(Context::class.java)
        `when`(app.applicationContext).thenReturn(app)
        `when`(app.applicationInfo).thenReturn(ApplicationInfo().apply { dataDir = directory.path })
        `when`(app.getSharedPreferences(namespace, Context.MODE_PRIVATE)).thenReturn(mock(SharedPreferences::class.java))
        helperField.set(OffloadedPrefs8501, helper)
        try { return block(app) }
        finally { stores.remove(namespace); helperField.set(OffloadedPrefs8501, previousHelper) }
    }
    fun sql(sql: String) { connection().createStatement().use { it.execute(sql) } }
    fun rawValue(namespace: String, key: String): String? = connection()
        .prepareStatement("SELECT v FROM kv WHERE ns=? AND k=?").use { p ->
            p.setString(1, namespace); p.setString(2, key)
            p.executeQuery().use { if (it.next()) it.getString(1) else null }
        }
    fun storageType9318(namespace: String, key: String): String? = connection()
        .prepareStatement("SELECT typeof(v) FROM kv WHERE ns=? AND k=?").use { p ->
            p.setString(1, namespace); p.setString(2, key)
            p.executeQuery().use { if (it.next()) it.getString(1) else null }
        }
    /** A pre-existing TEXT row through the same JDBC String boundary used before the transport change. */
    fun legacyString9318(namespace: String, key: String, value: String) {
        connection().prepareStatement("INSERT OR REPLACE INTO kv(ns,k,t,v) VALUES(?,?,0,?)").use { p ->
            p.setString(1, namespace); p.setString(2, key); p.setString(3, value); p.executeUpdate()
        }
    }
    fun legacyExists(namespace: String): Boolean = directory.resolve("shared_prefs/$namespace.xml").exists()
    fun migrationMarked(namespace: String): Boolean = connection()
        .prepareStatement("SELECT 1 FROM migrated WHERE ns=?").use { p ->
            p.setString(1, namespace); p.executeQuery().use { it.next() }
        }
    fun migrate(namespace: String, legacy: Map<String, String>) {
        val source = directory.resolve("shared_prefs/$namespace.xml")
        source.parentFile.mkdirs()
        if (!source.exists()) source.writeText("<map>" + legacy.entries.joinToString("") { "<string name=\"${it.key}\">${it.value}</string>" } + "</map>")
        val old = mock(SharedPreferences::class.java)
        `when`(old.all).thenReturn(LinkedHashMap(legacy))
        val app = mock(Context::class.java)
        `when`(app.applicationInfo).thenReturn(ApplicationInfo().apply { dataDir = directory.path })
        `when`(app.getSharedPreferences(namespace, Context.MODE_PRIVATE)).thenReturn(old)
        `when`(app.deleteSharedPreferences(namespace)).thenAnswer { source.delete() }
        val method = OffloadedPrefs8501::class.java.getDeclaredMethod("migrate8501", Context::class.java, SQLiteDatabase::class.java, String::class.java)
            .apply { isAccessible = true }
        interceptValues().use {
            try { method.invoke(OffloadedPrefs8501, app, db, namespace) }
            catch (error: InvocationTargetException) { throw error.targetException }
        }
    }
    class Pause {
        private val entered = CountDownLatch(1)
        private val released = CountDownLatch(1)
        fun run() { entered.countDown(); check(released.await(10, TimeUnit.SECONDS)) }
        fun awaitEntered() { check(entered.await(5, TimeUnit.SECONDS)) }
        fun release() { released.countDown() }
    }
    fun enqueuePause(): Pause = Pause().also { pause -> writer().execute { pause.run() } }
    fun pauseWriter(): () -> Unit = enqueuePause().also { it.awaitEntered() }.let { pause -> { pause.release() } }
    fun drain() { writer().submit {}.get(5, TimeUnit.SECONDS) }
    override fun close() {
        onCursorClose = null
        onStatement9318 = null
        onStatementClosed9318 = null
        drain()
        writer().submit { construction.close() }.get(5, TimeUnit.SECONDS)
        connections.values.forEach { it.close() }
        directory.deleteRecursively()
    }
}
