package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchHourReader9994
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9994 (R634) — the per-coin reads of the trade tape share one read connection; the queries are unchanged. */
class Aate9994TapeReaderTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun noFileNoRead() {
        val was = LaunchHourReader9994.file9994
        try {
            LaunchHourReader9994.file9994 = { null }
            var ran = false
            assertNull(LaunchHourReader9994.read { ran = true; 1 })
            assertFalse("no tape, no query", ran)
            LaunchHourReader9994.file9994 = { File("/nonexistent/launch_hour_8628.db") }
            assertNull(LaunchHourReader9994.read { ran = true; 1 })
            assertFalse(ran)
            assertTrue(LaunchHourReader9994.line9994().startsWith("tapeReader9994{opens="))
        } finally { LaunchHourReader9994.file9994 = was }
    }

    @Test fun everyPerCoinReadUsesTheSharedConnection() {
        val life = src("engine/truth/CoinLifeTape9603.kt")
        assertTrue(life.contains("LaunchHourReader9994.read { tape ->"))
        assertTrue("the same slot query", life.contains("GROUP BY t/\${CoinRecord9909.SLOT_MS_9909} ORDER BY MAX(p) DESC LIMIT 2"))
        for (f in listOf("engine/truth/CoinLifeTape9603.kt", "engine/truth/TradeRing9958.kt", "engine/truth/TapeCandles9291.kt", "engine/truth/CoinTrades9914.kt"))
            assertFalse("$f opens no connection of its own", src(f).contains("SQLiteDatabase.openDatabase("))
        val hour = src("engine/truth/LaunchHour8628.kt")
        for (fn in listOf("fun witnessed9573(", "fun tail8861(", "fun prints9248(", "fun history9257(")) {
            val body = hour.substringAfter(fn).substringBefore("\n    internal ")
            assertTrue(fn, body.contains("LaunchHourReader9994.read { db ->"))
            assertFalse(fn, body.contains("SQLiteDatabase.openDatabase("))
        }
        // the long scans keep their own connection
        assertTrue(hour.substringAfter("fun births8749(").substringBefore("\n    }").contains("SQLiteDatabase.openDatabase("))
        assertEquals(1, Regex("""SQLiteDatabase\.openDatabase\(""").findAll(src("engine/truth/LaunchHourReader9994.kt")).count())
    }
}
