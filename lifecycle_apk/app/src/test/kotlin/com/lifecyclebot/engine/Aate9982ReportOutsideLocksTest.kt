package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9982 (R631) — two report sections copy their rows under the lanes' lock and write the text after releasing it. */
class Aate9982ReportOutsideLocksTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun theSurvivorAndPreReadySectionsWriteOutsideTheirLocks() {
        for (f in listOf("engine/truth/SurvivorFollow9582.kt", "engine/truth/RunnerPreReady9555.kt")) {
            val s = src(f)
            assertFalse(f, s.contains("@Synchronized fun section(): String = buildString {"))
            val body = s.substringAfter("    fun section(): String {").substringBefore("\n    }\n")
            assertTrue(f, body.indexOf("synchronized(this) {") in 0 until body.indexOf("return buildString {"))
            assertFalse("no text is built inside the lock: $f", body.substringAfter("synchronized(this) {").substringBefore("return buildString {").contains("appendLine("))
        }
    }
}
