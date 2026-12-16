package com.lifecyclebot.engine

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AateA08FluidProgressScopeTest {
    @Test fun progressCacheAndInputReadsShareOneBookFrame() {
        val src = File("src/main/kotlin/com/lifecyclebot/v3/scoring/FluidLearningAI.kt").readText()
        val read = src.substringAfter("fun getLearningProgress(): Double {").substringBefore("return progress")
        assertTrue(read.contains("cache.book == mode.authority && cache.epoch == mode.bookEpoch9553"))
        assertTrue(read.contains("val isPaper = mode.authority == RuntimeModeAuthority.Mode.PAPER"))
        assertTrue(read.contains("if (isPaper) \"paper\" else \"live\""))
        assertTrue(read.contains("if (!isPaper)"))
        assertFalse(read.contains("RuntimeModeAuthority.isPaper()"))
        assertTrue(read.contains("current.bookEpoch9553 == mode.bookEpoch9553"))
        assertTrue(read.contains("progressReadA08.compareAndSet(cache,"))
    }
}
