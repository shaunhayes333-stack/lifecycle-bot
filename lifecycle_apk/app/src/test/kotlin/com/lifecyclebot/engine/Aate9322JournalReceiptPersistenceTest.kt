package com.lifecyclebot.engine

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.lifecyclebot.data.Trade
import java.io.File
import java.math.BigInteger
import java.nio.file.Files
import java.sql.DriverManager
import org.junit.Assert.*
import org.junit.Test
import org.mockito.ArgumentMatchers.*
import org.mockito.Mockito.*
import org.mockito.stubbing.Answer

/** Real production schema/writer/DB reader, with only Android SQLite ports adapted to SQLite JDBC. */
class Aate9322JournalReceiptPersistenceTest {
    private val position = "ALT:2:PAPER:ASSET_5ec3df7f:BUY:CRYPTO:59888071:51"
    private fun partial(sequence: Long, gross: Double = 0.251261, basis: Double = 0.25) = Trade(
        side="PARTIAL_SELL", mode="paper", sol=gross, price=1.0, ts=10_000L+sequence,
        pnlSol=gross-basis, pnlPct=(gross/basis-1.0)*100.0, feeSol=0.000315,
        netPnlSol=gross-basis-0.000315, mint="Receipt9322pump", tradingMode="CRYPTO_ALT",
        proofState="PAPER_SIMULATED", positionId=position, entryTsMs=1_000L,
        entryCostSol=1.0, entryPriceSnapshot=1.0, entryRawQty=BigInteger.valueOf(1_000L),
        canonicalConsumedRaw=BigInteger.valueOf(250L), remainingRawQty=BigInteger.valueOf(1_000L-250L*sequence),
        tokenDecimals=0, soldQtyToken=250.0, remainingQtyToken=(1_000L-250L*sequence).toDouble(),
        soldCostBasisSol=basis, grossProceedsSol=gross,
        operationId="$position:$sequence", economicEventId="$position:$sequence", partialSequence=sequence,
    )

    private inner class SqlFixture(private val legacy: Boolean = false) : AutoCloseable {
        private val dir = Files.createTempDirectory("journal-receipt9322").toFile()
        private val file = dir.resolve("journal.db")
        private var sql = DriverManager.getConnection("jdbc:sqlite:$file")
        private val valueMaps = java.util.IdentityHashMap<ContentValues, MutableMap<String, Any?>>()
        private val values = mockConstruction(ContentValues::class.java) { value, _ ->
            val data = linkedMapOf<String, Any?>(); valueMaps[value] = data
            doAnswer { c -> data[c.getArgument<String>(0)] = c.arguments[1]; null }.`when`(value).put(anyString(), anyString())
            doAnswer { c -> data[c.getArgument<String>(0)] = c.arguments[1]; null }.`when`(value).put(anyString(), anyLong())
            doAnswer { c -> data[c.getArgument<String>(0)] = c.arguments[1]; null }.`when`(value).put(anyString(), anyInt())
            doAnswer { c -> data[c.getArgument<String>(0)] = c.arguments[1]; null }.`when`(value).put(anyString(), anyDouble())
        }
        private fun execute(statement: String) { sql.createStatement().use { it.execute(statement) } }
        private fun cursor(statement: String, args: List<Any?> = emptyList()): Cursor {
            val (names, rows) = sql.prepareStatement(statement).use { p ->
                args.forEachIndexed { i, value -> p.setObject(i+1, value) }
                p.executeQuery().use { r ->
                    val names = (1..r.metaData.columnCount).map { r.metaData.getColumnName(it) }
                    names to buildList { while (r.next()) add(names.indices.map { r.getObject(it+1) }) }
                }
            }
            var index = -1
            return mock(Cursor::class.java, Answer { c -> when (c.method.name) {
                "moveToFirst" -> { index=0; rows.isNotEmpty() }
                "moveToNext" -> { index++; index<rows.size }
                "getColumnIndex" -> names.indexOf(c.arguments[0] as String)
                "getColumnIndexOrThrow" -> names.indexOf(c.arguments[0] as String).also { check(it>=0) }
                "getString" -> rows[index][c.arguments[0] as Int]?.toString()
                "getDouble" -> (rows[index][c.arguments[0] as Int] as Number).toDouble()
                "getLong" -> (rows[index][c.arguments[0] as Int] as Number).toLong()
                "getInt" -> (rows[index][c.arguments[0] as Int] as Number).toInt()
                "isNull" -> rows[index][c.arguments[0] as Int] == null
                else -> org.mockito.Answers.RETURNS_DEFAULTS.answer(c)
            } })
        }
        private val database = mock(SQLiteDatabase::class.java, Answer { c -> when (c.method.name) {
            "execSQL" -> {
                var statement = c.arguments[0] as String
                // Reproduce the exact v10 physical layout, which differs by these two new columns only.
                if (legacy && statement.contains("CREATE TABLE IF NOT EXISTS trades")) statement = statement.lineSequence()
                    .filterNot { it.trimStart().startsWith("operation_id ") || it.trimStart().startsWith("partial_sequence ") }.joinToString("\n")
                execute(statement); null
            }
            "query" -> {
                val table = c.arguments[0] as String
                val where = c.arguments[2] as? String
                val args = (c.arguments[3] as? Array<*>)?.toList().orEmpty()
                val order = c.arguments[6] as? String
                cursor("SELECT * FROM $table" + (where?.let { " WHERE $it" } ?: "") + (order?.let { " ORDER BY $it" } ?: ""), args)
            }
            else -> org.mockito.Answers.RETURNS_DEFAULTS.answer(c)
        } })
        private val helper = mock(Class.forName("com.lifecyclebot.engine.TradeHistoryStore\$TradeDbHelper").asSubclass(SQLiteOpenHelper::class.java), Answer { c ->
            if (c.method.name in setOf("onCreate", "onUpgrade")) c.callRealMethod() else org.mockito.Answers.RETURNS_DEFAULTS.answer(c)
        })
        private val dbField = TradeHistoryStore::class.java.getDeclaredField("db").apply { isAccessible=true }
        private val oldDb = dbField.get(null)
        init { helper.onCreate(database); dbField.set(null, database) }
        fun insert(row: Trade) {
            val writer = TradeHistoryStore::class.java.getDeclaredMethod("tradeToContentValues", Trade::class.java).apply { isAccessible=true }
            val fields = requireNotNull(valueMaps[writer.invoke(TradeHistoryStore, row) as ContentValues]).toMutableMap()
            if (legacy) { fields.remove("operation_id"); fields.remove("partial_sequence") }
            sql.prepareStatement("INSERT INTO trades (${fields.keys.joinToString(",")}) VALUES (${fields.keys.joinToString(",") { "?" }})").use { p ->
                fields.values.forEachIndexed { i, value -> p.setObject(i+1,value) }; p.executeUpdate()
            }
        }
        fun upgrade() { helper.onUpgrade(database, 10, 11) }
        fun reopen() { sql.close(); sql=DriverManager.getConnection("jdbc:sqlite:$file") }
        fun rows() = TradeHistoryStore.getAllTradesFromDb().associateBy { it.economicEventId }
        override fun close() { dbField.set(null,oldDb); values.close(); sql.close(); dir.deleteRecursively() }
    }

    @Test fun sqlite_writer_and_reload_keep_distinct_partial_receipt_sequences() {
        SqlFixture().use { f ->
            val first=partial(1,0.55,0.5); val second=partial(2)
            f.insert(first);f.insert(second);f.reopen()
            val rows=f.rows();assertEquals(2,rows.size)
            for (expected in listOf(first,second)) {
                val actual=requireNotNull(rows[expected.economicEventId])
                assertEquals(expected.operationId,actual.operationId);assertEquals(expected.partialSequence,actual.partialSequence)
                assertEquals(expected.canonicalConsumedRaw,actual.canonicalConsumedRaw)
                assertEquals(expected.grossProceedsSol,actual.grossProceedsSol,0.0)
                assertEquals(expected.soldCostBasisSol,actual.soldCostBasisSol,0.0)
                assertEquals(expected.feeSol,actual.feeSol,0.0)
            }
        }
    }

    @Test fun v10_upgrade_retains_money_and_recovers_original_operation_identity_only() {
        SqlFixture(legacy=true).use { f ->
            val first=partial(1,0.55,0.5);val second=partial(2)
            val unknown=partial(3).copy(economicEventId="unrelated_receipt",operationId="",partialSequence=0L)
            listOf(first,second,unknown).forEach(f::insert);f.upgrade();f.reopen()
            val rows=f.rows();assertEquals(3,rows.size)
            for (expected in listOf(first,second)) {
                val actual=requireNotNull(rows[expected.economicEventId])
                assertEquals(expected.partialSequence,actual.partialSequence);assertEquals(expected.operationId,actual.operationId)
                assertEquals(expected.sol,actual.sol,0.0);assertEquals(expected.pnlSol,actual.pnlSol,0.0)
            }
            assertEquals(0L,rows[unknown.economicEventId]!!.partialSequence)
            assertEquals("",rows[unknown.economicEventId]!!.operationId)
        }
    }

    @Test fun legacy_recovery_changes_only_the_missing_identity_fields() {
        for (sequence in listOf(1L,2L,Long.MAX_VALUE)) {
            val expected=partial(2).copy(operationId="$position:$sequence",economicEventId="$position:$sequence",partialSequence=sequence)
            val lost=expected.copy(operationId="",partialSequence=0L)
            assertEquals(expected,JournalReceiptIdentity9322.restore(lost))
        }
    }

    @Test fun unknown_mismatched_or_noncanonical_legacy_identity_stays_unknown() {
        val base=partial(2).copy(operationId="",partialSequence=0L)
        val rows=listOf(base.copy(mode="live"),base.copy(proofState=""),base.copy(side="BUY"),base.copy(positionId="other"),
            base.copy(operationId="conflict"),base.copy(economicEventId="PAPER6486:$position:2")) +
            listOf("0","-1","+2","02","2:other","2 ","9223372036854775808","").map { base.copy(economicEventId="$position:$it") }
        for (row in rows) assertSame(row,JournalReceiptIdentity9322.restore(row))
    }

    @Test fun persisted_nonzero_sequence_is_never_rewritten_from_a_different_suffix() {
        for (sequence in listOf(3L,-1L,Long.MAX_VALUE)) {
            val row=partial(2).copy(partialSequence=sequence)
            assertSame(row,JournalReceiptIdentity9322.restore(row))
        }
    }

    @Test fun all_existing_database_readers_retain_the_receipt_identity() {
        val source=File("src/main/kotlin/com/lifecyclebot/engine/TradeHistoryStore.kt").readText()
        assertEquals(3,Regex("operationId = c\\.stringOrBlank\\(\"operation_id\"\\)").findAll(source).count())
        assertEquals(3,Regex("partialSequence = c\\.longOrZero\\(\"partial_sequence\"\\)").findAll(source).count())
        assertEquals(3,Regex("\\.let\\(JournalReceiptIdentity9322::restore\\)").findAll(source).count())
    }
}
