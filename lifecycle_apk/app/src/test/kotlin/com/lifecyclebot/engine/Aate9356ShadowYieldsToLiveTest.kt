package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ExploreShadow8347
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9356 — 5.0.9352, 1,226 s up: collector blocking 873 s while the shadow trader opened 2,102 tickets. */
class Aate9356ShadowYieldsToLiveTest {
    @Test fun aLiveSessionsShadowOpensNothingWhileTheCollectorBlocks() {
        assertTrue(ExploreShadow8347.yieldsToLive9356(live = true, pressure = "HARD"))
        assertTrue(ExploreShadow8347.yieldsToLive9356(live = true, pressure = "CRITICAL"))
        assertFalse(ExploreShadow8347.yieldsToLive9356(live = true, pressure = "SOFT"))
        assertFalse(ExploreShadow8347.yieldsToLive9356(live = true, pressure = "NORMAL"))
        assertFalse("paper sessions keep their own books", ExploreShadow8347.yieldsToLive9356(live = false, pressure = "HARD"))
    }

    @Test fun theOpenGateCarriesTheRule() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/ExploreShadow8347.kt").readText()
        assertTrue(s.contains("if (yieldsToLive9356(liveSession9356(), livePressure9356())) { skip8360(\"SHADOW_YIELDS_TO_LIVE_9356\"); return null }"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9356. A live session's shadow trader yields to the live trade"))
    }
}
