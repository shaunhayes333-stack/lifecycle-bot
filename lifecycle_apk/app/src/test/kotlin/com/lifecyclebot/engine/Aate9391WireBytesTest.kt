package com.lifecyclebot.engine

import com.lifecyclebot.network.SharedHttpClient
import com.lifecyclebot.network.WireSockets9391 as W
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.net.ServerSocket

/** V5.0.9391 — every socket the app's OkHttp clients open counts its raw bytes by host, as the phone counts them. */
class Aate9391WireBytesTest {
    @Test fun aSocketCountsWhatCrossesIt() {
        ServerSocket(0).use { server ->
            val t = Thread { server.accept().use { s -> val buf = ByteArray(5); var n = 0; while (n < 5) n += s.getInputStream().read(buf, n, 5 - n); s.getOutputStream().write(byteArrayOf(1, 2, 3)); s.getOutputStream().flush() } }
            t.start()
            val (in0, out0) = W.totals9391()
            W.factory.createSocket().use { c ->
                c.connect(InetSocketAddress("localhost", server.localPort), 2_000)
                c.getOutputStream().write(byteArrayOf(9, 9, 9, 9, 9)); c.getOutputStream().flush()
                val got = ByteArray(3); var n = 0; while (n < 3) n += c.getInputStream().read(got, n, 3 - n)
            }
            t.join(2_000)
            val (in1, out1) = W.totals9391()
            assertEquals(3L, in1 - in0); assertEquals(5L, out1 - out0)
        }
    }

    @Test fun hostsAndTheLabFile() {
        assertEquals("example.com", W.hostOf9391(InetSocketAddress.createUnresolved("example.com", 443)))
        assertEquals("", W.hostOf9391(null))
        assertEquals(Triple(1L, 2L, 3L), W.parseLab9391("1 2 3\n"))
        assertNull(W.parseLab9391("x 2 3")); assertNull(W.parseLab9391("1 2"))
        assertSame(W.factory, SharedHttpClient.base.socketFactory)
        assertTrue(W.statusLine9391(10L * 1_048_576, 0L, 60_000L).startsWith("wire9391[thisProcess"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9391."))
    }
}
