package com.lifecyclebot.perps

import java.util.ArrayDeque
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Test

class Aate9764CryptoScoreWindowTest {
    private fun compareEveryUpdate(values: IntArray) {
        val legacy = ArrayDeque<Int>()
        val window = CryptoScoreWindow9764()
        assertEquals(0, window.size)
        for ((i, value) in values.withIndex()) {
            legacy.addLast(value)
            if (legacy.size > 400) legacy.pollFirst()
            window.addLast(value)
            assertEquals("size after input $i", legacy.size, window.size)
            val sorted = legacy.toList().sorted()
            val expected = sorted[((sorted.size - 1) * 0.90).toInt()]
            assertEquals("p90 after input $i", expected, window.p90())
        }
    }

    @Test fun allPrefixesAndRepeatedWrapsMatchTheSortedWindow() {
        val random = Random(9764)
        compareEveryUpdate(IntArray(4_000) { random.nextInt(101) })
    }

    @Test fun tiesAtTheRankBoundaryAndEvictionOfTheOldestAreExact() {
        val window = CryptoScoreWindow9764()
        repeat(360) { window.addLast(0) }
        repeat(40) { window.addLast(100) }
        assertEquals(0, window.p90())
        window.addLast(100)
        assertEquals(100, window.p90())
        compareEveryUpdate(IntArray(1_600) { if ((it / 400) % 2 == 0) 100 else 0 })
    }

    @Test fun unusualIntegersKeepTheirValueAndExpireAtTheSameTime() {
        val random = Random(7312)
        compareEveryUpdate(IntArray(2_000) {
            when (it) {
                in 0..399 -> Int.MIN_VALUE
                in 400..799 -> Int.MAX_VALUE
                in 800..1199 -> random.nextInt()
                1200 -> -1
                1201 -> 101
                else -> random.nextInt(101)
            }
        })
    }

    @Test fun streamsNeverShareScoresOrEvictions() {
        val scores = CryptoScoreWindow9764()
        val confidence = CryptoScoreWindow9764()
        repeat(50) { confidence.addLast(42) }
        repeat(801) { scores.addLast(95) }
        assertEquals(400, scores.size)
        assertEquals(95, scores.p90())
        assertEquals(50, confidence.size)
        assertEquals(42, confidence.p90())
    }
}
