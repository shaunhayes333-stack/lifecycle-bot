package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CatchHead9069
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9071 — the catch head learns, is graded and serves on coins that are not pump.fun launches. */
class Aate9071CatchHeadNotForLaunchesTest {
    @Test fun launchesAreTheLaunchModelsNotTheCatchHeads() {
        assertTrue(CatchHead9069.launchMint9071("F5DxJtHaFNnxdjBXounqM3xXMSqSSLgJ5u8yt5m5pump"))
        assertFalse(CatchHead9069.launchMint9071("8i2ssMZBaS3HShu5hoDEV4tVLf5RGXeNJnK3LNTHTH9e"))
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/CatchHead9069.kt").readText()
        assertTrue(src.contains("if (key in taken || launchMint9071(key.substringBeforeLast('|'))) continue"))
        assertTrue(src.contains("!costPct.isFinite() || launchMint9071(ts.mint)) return null"))
    }
}
