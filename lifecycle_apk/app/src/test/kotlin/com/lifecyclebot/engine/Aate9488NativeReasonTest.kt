package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test

class Aate9488NativeReasonTest {
    private val separators = Regex("[^A-Z0-9_]+")
    private fun old(text: String) = text.uppercase().replace(separators, "_").split('_')
        .takeWhile { w -> w.isNotEmpty() && w.none { it.isDigit() } }.take(4).joinToString("_").ifBlank { "UNKNOWN" }

    @Test fun unchangedGradeKeysAcrossBoundariesAndLanguages() {
        val fragments = listOf("", "a", "a1", "1", "A_", "_", "!", " /-", "__", "_-", "ß", "ñ", "🔴", "İx", "i", "汉")
        for (a in fragments) for (b in fragments) for (c in fragments) {
            val text = "$a$b${c}_top_holder_concentration_high_8136"
            assertEquals(text, old(text), NativeDecisionEnrollment8372.rule(text))
        }
        assertNull(NativeDecisionEnrollment8372.observation("CORE", false, false, 25, "no_price"))
        assertEquals("NATIVE_READY", NativeDecisionEnrollment8372.observation("CORE",true,true,72,"RUG")?.reason)
    }

    @Test fun collisionsCannotTurnRefusalsIntoPermissions() {
        val block = "RUG"
        val neutral = "RTf"
        assertEquals(block.hashCode(), neutral.hashCode())
        repeat(4) {
            assertFalse(NativeLaneConstraints8521.mayAdapt8521(block))
            assertTrue(NativeLaneConstraints8521.mayAdapt8521(neutral))
        }
    }

    @Test fun preserveLongInputsAndProofPrecedence() {
        for (n in listOf(0, 145, 146, 160, 161, 1024)) {
            val prefix = ".".repeat(n)
            val unknown = prefix + "LP_LOCK_PENDING"
            val adverse = unknown + " TOP-HOLDER-CONCENTRATION"
            assertTrue(NativeLaneConstraints8521.missingData8521(unknown))
            assertEquals(NativeLaneConstraints8521.Kind.SAFETY, NativeLaneConstraints8521.kind8521(adverse))
            assertFalse(NativeLaneConstraints8521.mayAdapt8521(adverse))
        }
        assertNull(NativeLaneConstraints8521.kind8521(null))
        assertFalse(NativeLaneConstraints8521.mayAdapt8521(" "))
    }
}
