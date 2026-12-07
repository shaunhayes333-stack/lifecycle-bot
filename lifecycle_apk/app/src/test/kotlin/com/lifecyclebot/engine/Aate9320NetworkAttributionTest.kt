package com.lifecyclebot.engine

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class Aate9320NetworkAttributionTest {
    @Test fun correlated_failures_do_not_prove_a_device_connection_failure() {
        val hosts = listOf("helius", "jupiter", "dexscreener").map {
            NetworkVerdict8894.Host8894(it, 0, 0, 0, 30)
        }
        assertTrue(NetworkVerdict8894.degraded8894(hosts))
        val line = NetworkVerdict8894.line8894(hosts)
        assertTrue(line.startsWith("network8894[DEGRADED"))
        assertTrue(line.contains("cause=UNRESOLVED"))
        assertFalse(line.contains("= the device's network"))
        val brief = File("src/main/kotlin/com/lifecyclebot/engine/DiagnosisBrief8438.kt").readText()
        assertFalse(brief.contains("device network degraded:"))
    }

    @Test fun absent_or_thin_network_evidence_is_unknown() {
        assertTrue(NetworkVerdict8894.line8894(emptyList()).startsWith("network8894[UNKNOWN"))
        assertTrue(NetworkVerdict8894.line8894(listOf(NetworkVerdict8894.Host8894("helius", 1, 0, 0, 0)))
            .startsWith("network8894[UNKNOWN"))
    }

    @Test fun observed_healthy_and_provider_specific_verdicts_remain_distinct() {
        val healthy = listOf(NetworkVerdict8894.Host8894("helius", 30, 0, 0, 0))
        assertTrue(NetworkVerdict8894.line8894(healthy).startsWith("network8894[OK"))
        assertTrue(NetworkVerdict8894.line8894(listOf(NetworkVerdict8894.Host8894("helius", 0, 0, 0, 30)))
            .startsWith("network8894[PROVIDER"))
    }
}
