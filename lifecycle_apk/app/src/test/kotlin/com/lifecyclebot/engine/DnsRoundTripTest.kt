package com.lifecyclebot.engine

import com.lifecyclebot.network.CachedDns9157 as D
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress
import java.util.Random

class DnsRoundTripTest {
    @Test fun addressBytesSurviveRestoreWithoutResolvingNames() {
        val rng = Random(9157)
        for (width in listOf(4, 16)) repeat(2048) {
            val bytes = ByteArray(width).also { rng.nextBytes(it) }
            val text = InetAddress.getByAddress(bytes).hostAddress!!
            assertArrayEquals(text, bytes, D.literalBytes9798(text))
        }
        val bytes = ByteArray(16)
        bytes[15] = 1
        assertArrayEquals(bytes, D.literalBytes9798("::1"))
        assertArrayEquals(bytes, D.literalBytes9798("::0.0.0.1"))
        bytes[0] = 0x20
        bytes[1] = 0x01
        assertArrayEquals(bytes, D.literalBytes9798("2001::1"))
    }
}
