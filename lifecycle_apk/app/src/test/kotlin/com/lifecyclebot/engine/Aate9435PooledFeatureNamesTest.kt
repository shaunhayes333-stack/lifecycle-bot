package com.lifecyclebot.engine

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9435 — the labeler's per-row feature names are pooled and held in one array (same list on read). */
class Aate9435PooledFeatureNamesTest {
    @Test fun theWiring() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/ForwardReturnLabeler7731.kt").readText()
        assertTrue(s.contains("set(v) { featsArr9435 = if (v.isEmpty()) EMPTY_FEATS_9435 else Array(v.size) { IdPool9029.canon9029(v[it]) } }"))
        assertTrue(s.contains("get() = featsArr9435.asList()"))
        val a = com.lifecyclebot.engine.truth.IdPool9029.canon9029(String(charArrayOf('b', 'p', '>', '6', '0')))
        assertTrue(a === com.lifecyclebot.engine.truth.IdPool9029.canon9029(String(charArrayOf('b', 'p', '>', '6', '0'))))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9435."))
    }
}
