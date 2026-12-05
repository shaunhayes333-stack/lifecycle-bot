package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ResearchLineReader9291
import com.lifecyclebot.network.HeliusSocketShare8191
import org.junit.Assert.*
import org.junit.Test

class Aate9291TapeArchiveTest {
    @Test fun readerPreservesUncertainRowsAndUtf8AcrossBufferBoundaries() {
        val old = "{\"t\":1,\"mint\":\"" + "x".repeat(65536) + "\"}"
        val retained = "{\"t\":2,\"mint\":\"α\"}"
        val unknown = "{\"other\":\"\\\"t\\\":1\"}"
        val rows = ResearchLineReader9291.rows("$old\r\n$retained\r$unknown".byteInputStream(), 2).toList()
        assertEquals(listOf(retained, unknown), rows)
    }

    @Test fun subscriptionIdsAreReadWithoutLookingThroughTheLogPayload() {
        val head = """{"jsonrpc":"2.0","method":"logsNotification","params":{"result":{"value":{"logs":["""
        val body = "Z".repeat(1000)
        assertEquals(12345678L, HeliusSocketShare8191.subscriptionId8191(head + body + """]}},"subscription" : 12345678}}"""))
        assertNull(HeliusSocketShare8191.subscriptionId8191("""{"jsonrpc":"2.0","id":17,"result":12345678}"""))
        assertEquals(17L, HeliusSocketShare8191.replyId8191("""{"id" : 17,"result":12345678}"""))
    }

    @Test fun nativeDiscoveryUsesTheLaneCeilingAndKeepsExplicitNominations() {
        val scope = SpecialistBrainBridge7542.nativeScope8168(500001.0, emptySet())
        assertTrue("QUALITY" in scope)
        assertFalse("PROJECT_SNIPER" in scope || "MOONSHOT" in scope || "SHITCOIN" in scope)
        assertFalse("QUALITY" in SpecialistBrainBridge7542.nativeScope8168(1000001.0, emptySet()))
        assertTrue("MOONSHOT" in SpecialistBrainBridge7542.nativeScope8168(500001.0, setOf("MOONSHOT")))
    }
}
