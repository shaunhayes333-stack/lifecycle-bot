package com.lifecyclebot.engine

import com.lifecyclebot.network.CachedDns9157 as D
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9798 (R260) — last run's hosts are held answers at start, refreshed at once; only a never-named host waits. */
class Aate9798DnsWarmTest {
    @Test fun theKeptHostsSurviveTheFile() {
        val m = mapOf("api.dexscreener.com" to (listOf("104.18.1.1", "2606:4700::6812:101") to 1_000L), "frontend-api.pump.fun" to (listOf("172.64.1.2") to 2_000L))
        assertEquals(m, D.decode9798(D.encode9798(m)))
        assertEquals("a malformed or spaced host is skipped", emptyMap<String, Pair<List<String>, Long>>(),
            D.decode9798("bad host\t5\t1.1.1.1\nh\tx\t1.2.3.4\nh2\t5\tnot-an-ip"))
        val many = (0 until D.MAX_HOSTS_9798 + 20).associate { "h$it.example" to (listOf("1.1.1.1") to it.toLong()) }
        val kept = D.decode9798(D.encode9798(many))
        assertEquals(D.MAX_HOSTS_9798, kept.size)
        assertTrue("the newest answers are the ones kept", "h${D.MAX_HOSTS_9798 + 19}.example" in kept && "h0.example" !in kept)
    }

    @Test fun warmedAtStart() {
        assertTrue(File("src/main/kotlin/com/lifecyclebot/AATEApp.kt").readText().contains("com.lifecyclebot.network.CachedDns9157.warm9798(filesDir)"))
        val s = File("src/main/kotlin/com/lifecyclebot/network/CachedDns9157.kt").readText()
        assertTrue(s.contains("cache.putIfAbsent(host, Entry(addrs, v.second))") && s.contains("refreshBehind9182(host)"))
    }
}
