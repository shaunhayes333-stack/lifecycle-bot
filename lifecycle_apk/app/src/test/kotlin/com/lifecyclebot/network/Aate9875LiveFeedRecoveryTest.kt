package com.lifecyclebot.network

import com.lifecyclebot.engine.truth.NativeCore9765
import com.lifecyclebot.engine.truth.NativePumpTrade9863
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class Aate9875LiveFeedRecoveryTest {
    @Test fun repeatedPongLossesUseAlternateNarrowSocketNotAnotherPaidProgramFirehose() {
        val policy = CoinSocketRecovery9875()
        val at = 1_800_000_000_000L
        assertFalse(policy.heliusLost(at))
        assertFalse(policy.trial(at + 1))
        assertTrue(policy.heliusLost(at + 60_000))
        assertTrue(policy.trial(at + 60_001))
        assertEquals(CoinSocketRecovery9875.PUBLICNODE, policy.freeEndpoint(at + 60_001, OwnFeed9723.SOCKET_URL))
        assertFalse(policy.freeLost(at + 60_002, OwnFeed9723.SOCKET_URL, OwnFeed9723.SOCKET_URL))
        assertTrue(policy.freeLost(at + 60_002, CoinSocketRecovery9875.PUBLICNODE, OwnFeed9723.SOCKET_URL))
        assertEquals(OwnFeed9723.SOCKET_URL, policy.freeEndpoint(at + 60_003, OwnFeed9723.SOCKET_URL))
        assertFalse(policy.trial(at + 180_000))
    }

    @Test fun sparseOrdinaryLossesDoNotFlipProviderAndProgramSuccessorsRotateHosts() {
        val policy = CoinSocketRecovery9875()
        val at = 1_800_000_000_000L
        assertFalse(policy.heliusLost(at))
        assertFalse(policy.heliusLost(at + CoinSocketRecovery9875.WINDOW_MS + 1))
        assertFalse(policy.trial(at + CoinSocketRecovery9875.WINDOW_MS + 1))
        // superseded by V5.0.9896 (R950): successors stay on the free node while it carries; a loss moves the next link
        val program = CoinSocketRecovery9875()
        assertEquals(OwnFeed9723.SOCKET_URL, program.freeEndpoint(at + 1, OwnFeed9723.SOCKET_URL))
        assertEquals(OwnFeed9723.SOCKET_URL, program.freeEndpoint(at + 2, OwnFeed9723.SOCKET_URL))
        // Key denial can independently put the socket on the free primary.
        assertTrue(policy.freeLost(at + 500_000, OwnFeed9723.SOCKET_URL, OwnFeed9723.SOCKET_URL))
        assertEquals(CoinSocketRecovery9875.PUBLICNODE, policy.freeEndpoint(at + 500_001, OwnFeed9723.SOCKET_URL))
        assertTrue(policy.freeLost(at + 500_002, CoinSocketRecovery9875.PUBLICNODE, OwnFeed9723.SOCKET_URL))
        assertEquals(OwnFeed9723.SOCKET_URL, policy.freeEndpoint(at + 500_003, OwnFeed9723.SOCKET_URL))
    }

    @Test fun nativePrototypeMatchesProductionDecoderButDoesNotChangeQuoteSemantics() {
        val native = NativeCore9765.loaded()
        // The packaged host library is required to run the actual JNI path.
        if (java.io.File("src/main/jniLibs/x86_64/libaate_core.so").isFile &&
            System.getProperty("os.arch") in setOf("amd64", "x86_64")) assertTrue("packaged Rust reader loaded", native)
        val b = ByteArray(129)
        byteArrayOf(189.toByte(), 219.toByte(), 127, 211.toByte(), 78, 230.toByte(), 97, 238.toByte()).copyInto(b)
        b[8] = 1; b[57] = 2; b[56] = 1
        val buf = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        buf.putLong(40, 1_750_000_000); buf.putLong(48, 9_250_000); buf.putLong(89, 1_798_500_000)
        buf.putLong(97, 31_750_000_000); buf.putLong(105, 1_000_000_000_000)
        buf.putLong(113, 1_750_000_000); buf.putLong(121, -1L)
        val row = ChainLaunchFeed8179.decodeTradeEvent8952(b) { Double.NaN }!!
        assertTrue(row.isBuy); assertEquals(1.75, row.sol, 0.0); assertEquals(9.25, row.tokens, 0.0)
        assertEquals(1_798_500_000L, row.timestampSec); assertEquals(31.75, row.virtualSol, 0.0)
        assertEquals(1_000_000.0, row.virtualTokens, 0.0); assertEquals(1.75, row.realSol, 0.0)
        assertEquals((18446744073709551616.0 - 1) / 1e6, row.realTokens, 0.0)
        val short = ChainLaunchFeed8179.decodeTradeEvent8952(b.copyOf(113)) { Double.NaN }!!
        assertTrue(short.realSol.isNaN()); assertTrue(short.realTokens.isNaN()); assertEquals(row.sol, short.sol, 0.0)
        assertNull(ChainLaunchFeed8179.decodeTradeEvent8952(b.copyOf(112)) { Double.NaN })
        assertNull(ChainLaunchFeed8179.decodeTradeEvent8952(b.copyOf().apply { this[0] = 0 }) { Double.NaN })
        val fields = NativePumpTrade9863.read(b)!!
        assertEquals(row.sol, NativePumpTrade9863.unsigned(fields[0]) / 1e9, 0.0)
        assertEquals(row.tokens, NativePumpTrade9863.unsigned(fields[1]) / 1e6, 0.0)
        assertEquals(row.timestampSec, fields[2])
        assertEquals(row.realTokens, NativePumpTrade9863.unsigned(fields[6]) / 1e6, 0.0)
    }

    @Test fun freeProviderIsNotHeldByPaidCreditGatesAndMobileControlsRemain() {
        val path = java.io.File("src/main/kotlin/com/lifecyclebot/network/HeliusWebSocket.kt").readText()
        assertTrue(path.contains("recovery9875.heliusLost(nowLoss9875)"))
        assertTrue(path.contains("socketGeneration9875.get() != generation9875"))
        assertTrue(java.io.File("src/main/kotlin/com/lifecyclebot/network/FreeTape9725.kt").readText()
            .contains("hosts9896.freeEndpoint(System.currentTimeMillis(), OwnFeed9723.SOCKET_URL)"))
        assertTrue(path.contains("recovery9875.freeLost(nowLoss9875, url"))
        assertTrue(path.contains("!onFree9723 && mint !in pinned && com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.exhaustedLatched8094"))
        assertTrue(path.contains("!onFree9723 && mint !in pinnedMints7807() &&"))
        assertTrue(path.contains("!onFree9723 && ((decisionTape8397.tracked"))
        assertTrue(path.contains("if (DataBudget9369.spent9369()) return"))
        assertTrue(path.contains("if (!admitMint7819(mint)) return"))
    }
}
