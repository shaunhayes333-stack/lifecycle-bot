package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchAge9073
import com.lifecyclebot.engine.truth.LaunchPages9473
import org.junit.Assert.*
import org.junit.Test

class Aate9473LaunchPagesTest {
    @Test fun everyRawBitAndMintSurvivesAcrossPages() {
        val nonCanonical = Double.fromBits(0x7ff8000000000001L)
        val rows = List(517) { i ->
            LaunchAge9073.Row9073(if (i % 2 == 0) "Aa" else "BB", 100000L+i, i,
                DoubleArray(29) { j -> if (j == 0) nonCanonical else i.toDouble() / j },
                booleanArrayOf(true, false, i % 2 == 1),
                doubleArrayOf(-0.0, Double.POSITIVE_INFINITY, i.toDouble()))
        }
        val packed = LaunchPages9473.pack(rows)!!
        assertEquals(rows.size, packed.size)
        val decoded = packed.restore()
        for (i in rows.indices) {
            val a = rows[i]
            val b = decoded[i]
            assertSame(a.mint, b.mint)
            assertEquals(a.bornMs, b.bornMs)
            assertEquals(a.ageS, b.ageS)
            assertArrayEquals(a.doubled, b.doubled)
            assertEquals(a.x.map { it.toRawBits() }, b.x.map { it.toRawBits() })
            assertEquals(a.net.map { it.toRawBits() }, b.net.map { it.toRawBits() })
        }
    }
    @Test fun noExpansionForTinyIncompressibleRows() {
        assertNull(LaunchPages9473.pack(emptyList()))
        assertNull(LaunchPages9473.pack(listOf(LaunchAge9073.Row9073("m", 1L, 7,
            doubleArrayOf(1.0), booleanArrayOf(false), doubleArrayOf(-0.0)))))
    }
}
