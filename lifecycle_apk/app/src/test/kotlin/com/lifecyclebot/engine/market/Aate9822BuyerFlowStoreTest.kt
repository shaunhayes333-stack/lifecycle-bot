package com.lifecyclebot.engine.market

import com.lifecyclebot.engine.truth.NativeCore9765
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V5.0.9822 (R275) — BuyerFlow8666's primitive store, read in Rust, answers exactly what the Kotlin store it replaced answered
 * (LegacyBuyerFlow9822, the 5.0.9817 code verbatim), for every read, on random streams of prints that exercise duplicates from two
 * feeds, walletless signed rows repaired by a later decode, late (out-of-order) events, blank wallets, untimed rows, the 256-row cap
 * and the one-minute expiry.
 */
class Aate9822BuyerFlowStoreTest {
    private val b58 = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"

    @Test fun primitiveStoreAnswersAsTheKotlinStoreDid() {
        assertTrue(NativeCore9765.loaded())
        val rnd = java.util.Random(9822)
        val wallets = ArrayList<String>().apply {
            add(""); add(" "); add("  "); add("W1"); add("W2")
            repeat(14) { add(String(CharArray(32 + rnd.nextInt(13)) { b58[rnd.nextInt(b58.length)] })) }
            add(" " + this[6])   // the same wallet with a space: a distinct key, the same buyer at the launch door
        }
        var compared = 0
        for (run in 0 until 60) {
            BuyerFlow8666.clearForTest(); LegacyBuyerFlow9822.clearForTest()
            val mints = listOf("M1pump", "M2pump", "M3")
            val sigs = (0 until 40).map { "S$run-$it" }
            var clock = 1_800_000_000_000L
            for (step in 0 until 700) {
                clock += rnd.nextInt(900).toLong()
                val mint = mints[rnd.nextInt(mints.size)]
                val wallet = wallets[rnd.nextInt(wallets.size)]
                val sig = if (rnd.nextInt(5) == 0) "" else sigs[rnd.nextInt(sigs.size)]
                val sol = when (rnd.nextInt(20)) { 0 -> 0.0; 1 -> Double.NaN; 2 -> -1.0; else -> rnd.nextDouble() * 2 }
                val event = clock - rnd.nextInt(70_000) + (if (rnd.nextInt(8) == 0) rnd.nextInt(7_000) else 0)
                val avail = clock + if (rnd.nextInt(10) == 0) -1 else rnd.nextInt(3)
                val buy = rnd.nextInt(3) != 0
                val timed = rnd.nextInt(6) != 0
                val live = rnd.nextInt(4) != 0
                BuyerFlow8666.note(mint, wallet, sol, buy, event, sig, clock, avail, timed, live)
                LegacyBuyerFlow9822.note(mint, wallet, sol, buy, event, sig, clock, avail, timed, live)
                if (step % 3 != 0) continue
                for (m in mints) for (dt in longArrayOf(0L, 3_000L, 21_000L, -4_000L)) {
                    val at = clock + dt
                    assertEquals("run $run step $step $m read", LegacyBuyerFlow9822.read(m, at).toString(), BuyerFlow8666.read(m, at).toString())
                    assertEquals("run $run step $step $m learn", LegacyBuyerFlow9822.readForLearning9056(m, at).toString(),
                        BuyerFlow8666.readForLearning9056(m, at).toString())
                    assertEquals("run $run step $step $m breadth", LegacyBuyerFlow9822.launchBreadth(m, at), BuyerFlow8666.launchBreadth(m, at))
                    assertEquals("run $run step $step $m sol", LegacyBuyerFlow9822.witnessedSol9499(m, at), BuyerFlow8666.witnessedSol9499(m, at), 0.0)
                    assertEquals("run $run step $step $m fresh", LegacyBuyerFlow9822.freshEvidence9049(m, at), BuyerFlow8666.freshEvidence9049(m, at))
                    compared++
                }
                assertEquals(LegacyBuyerFlow9822.activeMints8845(clock), BuyerFlow8666.activeMints8845(clock))
            }
        }
        assertTrue(compared > 100_000)
    }

    @Test fun pureCalculateIsTheStoresRead() {
        assertTrue(NativeCore9765.loaded())
        val rnd = java.util.Random(98220)
        val wallets = listOf("", " ", "W1", "W2", "W3", "W4", "W5", "W6", "W7", "W8", "W9", "Wa", "Wb")
        for (t in 0 until 3000) {
            val now = 10_000_000L
            val rows = (0 until rnd.nextInt(60)).map {
                val sol = when (rnd.nextInt(12)) { 0 -> 0.0; 1 -> -0.1; 2 -> Double.NaN; else -> rnd.nextDouble() * 3 }
                BuyerFlow8666.Print(now - rnd.nextInt(80_000) + 6_000, wallets[rnd.nextInt(wallets.size)], sol, rnd.nextBoolean(), rnd.nextBoolean())
            }.sortedBy { it.atMs }
            val legacy = rows.map { LegacyBuyerFlow9822.Print(it.atMs, it.wallet, it.sol, it.buy, it.firstSeenBuyer) }
            for (skew in listOf(true, false))
                assertEquals("case $t skew=$skew", LegacyBuyerFlow9822.calculate(legacy, now, skew).toString(), BuyerFlow8666.calculate(rows, now, skew).toString())
        }
    }
}
