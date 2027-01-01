package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.Cortex7885
import com.lifecyclebot.engine.cortex.CortexOutcomeBook8372.Terminal8372
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.10004 (R636): a committed checkpoint retires the staged receipts it carried; a shadow checkpoint keeps 9407's distance. */
class Aate10004CheckpointRetiresStagedTest {
    private val src = File("src/main/kotlin/com/lifecyclebot/engine/cortex/Cortex7885.kt").readText()

    @Test fun a_shadow_checkpoint_waits_five_minutes_after_the_last_whole_graph_encode() {
        assertFalse("no encode yet: it goes", Cortex7885.shadowHeldForGap10004(1, -1L))
        assertTrue(Cortex7885.shadowHeldForGap10004(64, 0L))
        assertTrue(Cortex7885.shadowHeldForGap10004(512, Cortex7885.WRITE_GAP_MIN_MS_9407 - 1))
        assertFalse(Cortex7885.shadowHeldForGap10004(1, Cortex7885.WRITE_GAP_MIN_MS_9407))
        assertFalse("a very large staged set still goes", Cortex7885.shadowHeldForGap10004(Cortex7885.SHADOW_GAP_BYPASS_10004, 1_000L))
    }

    @Test fun the_training_receipts_are_the_ones_the_shadow_checkpoint_wrote() {
        val t = Cortex7885.trainedOf10004(listOf(
            "a" to Terminal8372("sa", "la", "ta", true),
            "b" to Terminal8372("sb", "", "tb", false),
            "c" to Terminal8372("sc", "", "", false)))
        assertEquals(mapOf("sa" to "SHADOW_EXIT", "la" to "SHADOW_EXIT", "ta" to "SHADOW_EXIT", "tb" to "FORWARD"), t)
    }

    @Test fun every_encoder_writes_the_staged_receipts_and_every_commit_retires_them() {
        assertTrue(src.contains("val staged = Staged10004(shadowReady8372.entries.map { it.key to it.value }, observationTerminals8395.toMap(), forwardReady8404.toMap())"))
        assertTrue(src.contains("receipts.putAll(staged.observation)"))
        assertEquals("close batch, close commit, periodic", 3, Regex("retireStaged10004\\(staged10004\\)").findAll(src).count())
        assertTrue(src.contains("val durable = durableCloseCommit8198(\"CORTEX_SHADOW_BATCH_8372|\${java.util.UUID.randomUUID()}\")"))
        assertTrue(src.contains("if (shadowHeldForGap10004(shadowReady8372.size + observationTerminals8395.size + forwardReady8404.size,"))
    }
}
