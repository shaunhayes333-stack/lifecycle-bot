package com.lifecyclebot.engine

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class TradePath9759Test {
    @Test fun fullReportOutageCannotDiagnoseEveryBuy() {
        val path = "src/main/kotlin/com/lifecyclebot/engine/TradePath9074.kt"
        val text = listOf("", "app/", "lifecycle_apk/app/").map { File(it + path) }.first { it.isFile }.readText()
        val cause = text.substringAfter("if (RugcheckScore8399.silent9074(rc))").substringBefore("FilterLedger9078")
        assertTrue(cause.contains("full report"))
        assertTrue(cause.contains("summary9111") && cause.contains("safetyOpinion9112"))
        assertTrue(cause.contains("RUGCHECK_PENDING_OR_UNKNOWN"))
        assertFalse(cause.contains("every live buy waits"))
    }
}
