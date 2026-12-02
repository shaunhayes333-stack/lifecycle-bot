package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9183 — the owner's map of 2 Dec 12:06 (5.0.9181, 446 MB) traced no owner: its class, name and object passes ran ~70 s
 * each, so the 180 s budget counted from the start of the read was spent before the first holder level. The holder levels
 * are now timed from their own start and get eight levels at the object pass's pace (at most 12 min); the lab is waited
 * on for 18 min; the map says where it was read.
 */
class Aate9183HeapMapLevelsTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun theHolderLevelsGetTheirOwnTime() {
        val b = HeapMapCore8866.HOLDER_BUDGET_MS_8955
        assertEquals("9181's ~70 s object pass: eight levels", 560_000L, HeapMapCore8866.holderBudget9183(b, 70_000L))
        assertEquals("a fast read keeps the 8955 budget", b, HeapMapCore8866.holderBudget9183(b, 10_000L))
        assertEquals("never past 12 min", 720_000L, HeapMapCore8866.holderBudget9183(b, 200_000L))
        assertEquals(b, HeapMapCore8866.holderBudget9183(b, -5L))
        val core = src("engine/HeapMapCore8866.kt")
        assertTrue(core.indexOf("val objectPassAt9183 = System.currentTimeMillis()") < core.indexOf("pass(2, sampleEvery); passes++"))
        assertTrue(core.indexOf("pass(2, sampleEvery); passes++") < core.indexOf("val holderAt9183 = System.currentTimeMillis()"))
        assertTrue(core.contains("if (levelsByPace9183) holderBudget9183(holderBudgetMs8955, holderAt9183 - objectPassAt9183) else holderBudgetMs8955"))
    }

    @Test fun theLabIsWaitedOnAndTheMapSaysWhereItWasRead() {
        assertTrue(src("engine/LabProcess8906.kt").contains("internal const val HEAP_WAIT_MS_8982 = 18L * 60_000L"))
        assertEquals("AATE heap map v readIn9183=lab\nformat=x", HeapMap8866.readInLine9183("AATE heap map v\nformat=x", true))
        assertEquals("one line readIn9183=trading", HeapMap8866.readInLine9183("one line", false))
        val map = src("engine/HeapMap8866.kt")
        assertTrue(map.contains("val text9183 = readInLine9183(result.text, inLab9183)"))
        assertTrue("the trading process keeps the 8955 budget", map.contains("analyse8866(file, header, levelsByPace9183 = false, progress = { stage ->"))
    }
}
