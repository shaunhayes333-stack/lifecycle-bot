package com.lifecyclebot.engine

import com.lifecyclebot.engine.market.BuyerFlow8666
import com.lifecyclebot.engine.truth.NativeCore9765
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9814 — the coin's last-minute buyer flow in Rust is the Kotlin reference's, field for field. */
class Aate9814BuyerFlowNativeTest {
    @Test fun rustReadsTheSameFlow() {
        assertTrue(NativeCore9765.loadFileForTest(File("src/main/jniLibs/x86_64/libaate_core.so").absolutePath))
        val rnd = java.util.Random(9814)
        val wallets = listOf("", " ", "W1", "W2", "W3", "W4", "W5", "W6", "W7", "W8", "W9", "Wa", "Wb")
        for (t in 0 until 3000) {
            val now = 10_000_000L
            val n = rnd.nextInt(60)
            val rows = (0 until n).map {
                val at = now - rnd.nextInt(80_000) + 6_000
                val sol = when (rnd.nextInt(12)) { 0 -> 0.0; 1 -> -0.1; 2 -> Double.NaN; else -> rnd.nextDouble() * 3 }
                BuyerFlow8666.Print(at, wallets[rnd.nextInt(wallets.size)], sol, rnd.nextBoolean(), rnd.nextBoolean())
            }.sortedBy { it.atMs }
            for (skew in listOf(true, false))
                assertEquals("case $t skew=$skew", BuyerFlow8666.calculate(rows, now, skew), BuyerFlow8666.calculateNative9814(rows, now, skew)!!.getOrNull())
        }
    }
}
