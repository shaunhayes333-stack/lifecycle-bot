package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LanePocket8934
import org.junit.Assert.*
import org.junit.Test

class Aate9478ResearchWindowTest {
    @Test fun outstandingRowsIncludeThePartialBatch() {
        val batch = LanePocket8934.BATCH_9385
        val window = LanePocket8934.HANDOFFS_9478
        assertTrue(batch > 0 && window > 0)
        assertTrue((window + 1) * batch <= 384)
    }
}
