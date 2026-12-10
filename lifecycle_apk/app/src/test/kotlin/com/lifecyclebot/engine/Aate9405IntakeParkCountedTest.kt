package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.IntakePark9405 as P
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9405 — every intake park is counted by kind and origin, with the launch record's own trades beside it. */
class Aate9405IntakeParkCountedTest {
    @Test fun theKinds() {
        assertEquals("COLD_PUMP", P.kind9405(true, true, true))
        assertEquals("COLD_OR_SOURCE_BRAIN", P.kind9405(false, true, true))
        assertEquals("PRESSURE", P.kind9405(false, false, true))
        assertEquals("OTHER", P.kind9405(false, false, false))
        P.note9405("PRESSURE", "HEARD_NUDGE_9079", 0.0, "NotAMint")
        assertTrue(P.line9405().contains("PRESSURE@HEARD_NUDGE"))
    }

    @Test fun theWiring() {
        val b = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(b.contains("IntakePark9405.note9405(\"LIQ_UNREAD_OR_DUST\", source, 0.0, mint)"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/FreshLaunchIntake8303.kt").readText().contains("parkInner8303(wouldPark, pressurePark, source, mint, nowMs).also { parked ->"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/truth/OnChainHolderConcentration7379.kt").readText()
            .contains("?: return miss9403(\"noWalletHolders\")"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9405."))
    }
}
