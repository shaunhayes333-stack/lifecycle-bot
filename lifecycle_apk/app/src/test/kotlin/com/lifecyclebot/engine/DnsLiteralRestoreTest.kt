package com.lifecyclebot.engine

import com.lifecyclebot.network.CachedDns9157 as D
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class DnsLiteralRestoreTest {
    @Test fun nonLiteralsNeverReachTheColdResolver() {
        for (bad in listOf("dead.beef", "face", "1234", "127.1", "01.02.03.04", "999.0.0.1",
            "1.2.3.", "1::2::3", "1:2:3:4:5:6:7:", "1:2:3:4:5:6:7:8::", ":", "::::")) {
            assertTrue(bad, D.decode9798("example.test\t1\t$bad").isEmpty())
        }
        val body = File("src/main/kotlin/com/lifecyclebot/network/CachedDns9157.kt").readText()
            .substringAfter("fun warm9798(").substringBefore("private fun saveSoon9798")
        assertFalse(body.contains("getByName("))
    }

    @Test fun mixedAnswersKeepValidAddressesInOrder() {
        val valid = listOf("192.0.2.1", "2001:db8::1", "::", "::1", "fe80:0:0:0:0:0:0:a", "2001:db8::")
        assertEquals(valid, D.decode9798("example.test\t1\tbad," + valid.joinToString(",") + ",ff")["example.test"]?.first)
    }

    @Test fun restoreKeepsTheNewestBoundEvenForLongInput() {
        val rows = (0..D.MAX_HOSTS_9798).joinToString("\n") { "h$it.test\t1\t192.0.2.1" }
        val kept = D.decode9798(rows)
        assertEquals(D.MAX_HOSTS_9798, kept.size)
        assertTrue("h0.test" in kept)
    }
}
