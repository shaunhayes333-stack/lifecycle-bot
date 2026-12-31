package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9965 (R624) — every call keeps its connection: no client opts out of the shared pool, and the pool holds 48. */
class Aate9965SharedPoolTest {
    @Test fun theScannerSharesThePoolAndThePoolHolds48() {
        val scanner = File("src/main/kotlin/com/lifecyclebot/engine/SolanaMarketScanner.kt").readText()
        assertFalse(scanner.contains("ConnectionPool(0,"))
        val shared = File("src/main/kotlin/com/lifecyclebot/network/SharedHttpClient.kt").readText()
        assertTrue(shared.contains(".connectionPool(okhttp3.ConnectionPool(48, 5, TimeUnit.MINUTES))"))
        val noPool = File("src/main/kotlin").walk().filter { it.isFile && it.extension == "kt" }
            .filter { it.readText().contains("ConnectionPool(0,") }.map { it.name }.toList()
        assertTrue("clients that keep no connection: $noPool", noPool.isEmpty())
    }
}
