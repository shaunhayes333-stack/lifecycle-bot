package com.lifecyclebot.engine

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9438 — the labeler's buyer-flow text is held deflated like the precursor (same text on read). */
class Aate9438LabelerFlowDeflatedTest {
    @Test fun theWiring() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/ForwardReturnLabeler7731.kt").readText()
        assertTrue(s.contains("get() = inflate9434(flowZ9438)"))
        assertTrue(s.contains("set(v) { flowZ9438 = deflate9434(v) }"))
        val t = "{\"buyers\":12,\"sol\":3.5,\"top\":[1,2,3]}"
        assertTrue(t == com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.inflate9434(com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.deflate9434(t)))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9438."))
    }
}
