package com.lifecyclebot.engine

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import org.junit.Assert.*
import org.junit.Test
import org.mockito.ArgumentMatchers.*
import org.mockito.Mockito.*
import java.io.Closeable
import java.sql.DriverManager
import java.util.concurrent.ThreadPoolExecutor

/** Actual metadata owner; Android database/cursor boundaries backed by real SQLite. */
class Aate9325TokenMetaWarmIndexTest {
    private class Fixture : Closeable {
        val sql = run { Class.forName("org.sqlite.JDBC"); DriverManager.getConnection("jdbc:sqlite::memory:") }
        val db = mock(SQLiteDatabase::class.java)
        val owner: TokenMetaCache
        var warmSql = ""
        var warmArgs = emptyArray<String>()

        init {
            val ctx = mock(Context::class.java)
            `when`(ctx.applicationContext).thenReturn(ctx)
            owner = spy(TokenMetaCache::class.java.getDeclaredConstructor(Context::class.java)
                .apply { isAccessible = true }.newInstance(ctx))
            doReturn(db).`when`(owner).readableDatabase
            doAnswer { a -> sql.createStatement().use { it.execute(a.getArgument<String>(0)) }; null }
                .`when`(db).execSQL(anyString())
            doAnswer { a ->
                val query = a.getArgument<String>(0)
                val args = a.getArgument<Array<String>>(1)
                warmSql = query; warmArgs = args
                val rows = sql.prepareStatement(query).use { p ->
                    args.forEachIndexed { i, value -> p.setString(i + 1, value) }
                    p.executeQuery().use { r -> buildList { while (r.next()) add((1..r.metaData.columnCount).map(r::getObject)) } }
                }
                var index = -1
                mock(Cursor::class.java).also { c ->
                    `when`(c.moveToNext()).thenAnswer { index++; index < rows.size }
                    `when`(c.getString(anyInt())).thenAnswer { rows[index][it.getArgument<Int>(0)]?.toString() }
                    `when`(c.getDouble(anyInt())).thenAnswer { (rows[index][it.getArgument<Int>(0)] as Number).toDouble() }
                    `when`(c.getLong(anyInt())).thenAnswer { (rows[index][it.getArgument<Int>(0)] as Number).toLong() }
                    `when`(c.getInt(anyInt())).thenAnswer { (rows[index][it.getArgument<Int>(0)] as Number).toInt() }
                }
            }.`when`(db).rawQuery(anyString(), any())
        }

        fun exec(query: String) { sql.createStatement().use { it.execute(query) } }
        fun rows(query: String): List<List<Any?>> = sql.createStatement().use { s ->
            s.executeQuery(query).use { r -> buildList { while (r.next()) add((1..r.metaData.columnCount).map(r::getObject)) } }
        }

        override fun close() {
            val worker = TokenMetaCache::class.java.getDeclaredField("diskLoader7979")
                .apply { isAccessible = true }.get(owner) as ThreadPoolExecutor
            worker.shutdownNow()
            sql.close()
        }
    }

    @Test fun actualWarmStartKeepsTheFullSelectedRowsAndUsesTheOrderingIndex() {
        Fixture().use { f ->
            f.owner.onCreate(f.db)
            f.exec("DROP INDEX IF EXISTS idx_meta_warm_start_9325")
            f.sql.prepareStatement("INSERT INTO token_meta(mint,symbol,last_interacted_ms,last_seen_ms,last_price,decimals) VALUES(?,?,?,?,?,?)").use { p ->
                repeat(120) { i ->
                    p.setString(1, "mint-${i.toString().padStart(4, '0')}"); p.setString(2, "S$i")
                    p.setLong(3, if (i % 5 == 0) 1000L - i else if (i % 7 == 0) -1L else 0L)
                    p.setLong(4, (i / 2).toLong()); p.setDouble(5, i + 0.25); p.setInt(6, i % 10); p.addBatch()
                }
                p.executeBatch()
            }
            val query = "SELECT * FROM token_meta ORDER BY (last_interacted_ms > 0) DESC,last_interacted_ms DESC,last_seen_ms DESC LIMIT 80"
            val expected = f.rows(query)
            f.owner.onUpgrade(f.db, 5, 6)
            assertEquals("every column and equal-priority row order survives", expected, f.rows(query))
            assertEquals(80, f.owner.warmStart(80))
            for (row in expected) {
                val entry = requireNotNull(f.owner.lookup(row[0].toString()))
                assertEquals(row[1], entry.symbol)
                assertEquals((row[9] as Number).toDouble(), entry.lastPrice, 0.0)
                assertEquals((row[17] as Number).toInt(), entry.decimals)
            }
            val plan = f.sql.prepareStatement("EXPLAIN QUERY PLAN ${f.warmSql}").use { p ->
                f.warmArgs.forEachIndexed { i, value -> p.setString(i + 1, value) }
                p.executeQuery().use { r -> buildList { while (r.next()) add(r.getString(4)) } }
            }.joinToString(" ")
            assertTrue(plan, plan.contains("idx_meta_warm_start_9325"))
            assertFalse(plan, plan.contains("TEMP B-TREE"))
            assertEquals("idempotence does not start a second scan", 80, f.owner.warmStart(1))
        }
    }

    @Test fun migrationPreservesExistingMetadataAndIsIdempotent() {
        Fixture().use { f ->
            f.owner.onCreate(f.db)
            f.exec("DROP INDEX IF EXISTS idx_meta_warm_start_9325")
            f.exec("INSERT INTO token_meta(mint,symbol,name,last_price,decimals,supply_tokens,birth_proof_8418) VALUES('kept','K','known',0.125,6,1000000,1)")
            val before = f.rows("SELECT * FROM token_meta")
            f.owner.onUpgrade(f.db, 5, 6)
            f.owner.onUpgrade(f.db, 5, 6)
            assertEquals(before, f.rows("SELECT * FROM token_meta"))
            assertEquals(1, f.rows("SELECT name FROM sqlite_master WHERE name='idx_meta_warm_start_9325'").size)
            assertEquals(1, f.owner.warmStart())
            assertEquals(1_000_000.0, requireNotNull(f.owner.lookup("kept")).supplyTokens, 0.0)
            assertEquals(1, requireNotNull(f.owner.lookup("kept")).birthProof8418)
        }
    }

    @Test fun columnsAreAddedBeforeIndexesWhenUpgradingTheOldestArchive() {
        Fixture().use { f ->
            f.exec("CREATE TABLE token_meta(mint TEXT PRIMARY KEY,symbol TEXT NOT NULL DEFAULT '',name TEXT NOT NULL DEFAULT ''," +
                "pair_address TEXT NOT NULL DEFAULT '',pair_url TEXT NOT NULL DEFAULT '',logo_url TEXT NOT NULL DEFAULT ''," +
                "last_price_source TEXT NOT NULL DEFAULT '',last_price_pool_addr TEXT NOT NULL DEFAULT '',last_price_dex TEXT NOT NULL DEFAULT ''," +
                "last_price REAL NOT NULL DEFAULT 0,last_mcap REAL NOT NULL DEFAULT 0,last_liquidity_usd REAL NOT NULL DEFAULT 0," +
                "last_fdv REAL NOT NULL DEFAULT 0,creation_time_ms INTEGER NOT NULL DEFAULT 0,first_seen_ms INTEGER NOT NULL DEFAULT 0," +
                "last_seen_ms INTEGER NOT NULL DEFAULT 0,hit_count INTEGER NOT NULL DEFAULT 0)")
            f.exec("INSERT INTO token_meta(mint,symbol,last_price) VALUES('legacy','OLD',0.5)")
            f.owner.onUpgrade(f.db, 1, 6)
            assertEquals(1, f.owner.warmStart())
            val row = requireNotNull(f.owner.lookup("legacy"))
            assertEquals("OLD", row.symbol)
            assertEquals(0.5, row.lastPrice, 0.0)
            assertEquals(-1, row.decimals)
            assertEquals(0, row.birthProof8418)
        }
    }

    @Test fun defaultWorkingSetRemainsFourThousandAndNoArchivedRowIsRemoved() {
        Fixture().use { f ->
            f.owner.onCreate(f.db)
            f.exec("WITH RECURSIVE seq(x) AS (VALUES(1) UNION ALL SELECT x+1 FROM seq WHERE x<4005) " +
                "INSERT INTO token_meta(mint,last_seen_ms) SELECT 'cap-'||x,x FROM seq")
            assertEquals(4000, f.owner.warmStart())
            assertEquals("4000", f.warmArgs.single())
            assertEquals(4005, (f.rows("SELECT COUNT(*) FROM token_meta").single().single() as Number).toInt())
        }
    }
}
