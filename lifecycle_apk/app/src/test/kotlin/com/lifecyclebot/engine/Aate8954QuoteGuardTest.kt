package com.lifecyclebot.engine

import com.lifecyclebot.network.ChainLaunchFeed8179
import com.lifecyclebot.network.QuoteTruth8952
import org.junit.Assert.*
import org.junit.Test

class Aate8954QuoteGuardTest {
    @Test fun legacySolEventStillDecodesWithoutAQuoteLookup() {
        val b = ByteArray(129)
        byteArrayOf(189.toByte(), 219.toByte(), 127, 211.toByte(), 78, 230.toByte(), 97, 238.toByte()).copyInto(b)
        java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .putLong(40, 1_000_000_000L).putLong(48, 2_000_000L)
        val ev = ChainLaunchFeed8179.decodeTradeEvent8952(b) { error("legacy SOL requested FX") }!!
        assertEquals(QuoteTruth8952.SOL, ev.quote8952)
        assertEquals(1.0, ev.sol, 0.0)
        assertEquals(2.0, ev.tokens, 0.0)
    }
}
