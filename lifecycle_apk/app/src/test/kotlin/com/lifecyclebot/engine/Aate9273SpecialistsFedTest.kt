package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PerCoinTruth9256
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9273 — owner, 5 Dec 13:16: "they need to be fed the coins they were designed to trade!". Established-coin sources run
 * on their own clock off the meme batch; a coin off pump.fun's tape is graded on its on-chain follow.
 */
class Aate9273SpecialistsFedTest {
    @Test fun establishedSourcesRunOnTheirOwnClock() {
        for (n in listOf("scanSolanaBlueChipWatchlist", "scanTopVolumeTokens", "scanCoinGeckoEstablished", "scanGeckoTopPoolsByVolume"))
            assertTrue(n, EstablishedIntake9273.isEstablished9273(n))
        for (n in listOf("scanPumpFunActive", "scanDexTrending", "scanFreshLaunches", "scanRaydiumNewPools"))
            assertFalse("$n stays in the meme batch", EstablishedIntake9273.detached9273(n) {})
    }

    @Test fun noPathNoGrade() {
        assertNull("a test process has neither tape nor follow", PerCoinTruth9256.pathOf9273("7GCihgDB8fe6KNjn2MYtkzZcRjQy3t9GHdC8uHYmW2hr", 0L, 1L))
    }

    @Test fun wired() {
        val src = { p: String -> File("src/main/kotlin/com/lifecyclebot/$p").readText() }
        assertTrue(src("engine/SolanaMarketScanner.kt").contains("if (EstablishedIntake9273.detached9273(name, block)) { completed7152.add(name); return@async }"))
        assertTrue(src("engine/truth/PerCoinTruth9256.kt").contains("gradeDue9256(System.currentTimeMillis()) { m, a, b -> pathOf9273(m, a, b) }"))
        assertTrue(src("engine/truth/TruePathLabel9264.kt").contains("PerCoinTruth9256.pathOf9273(mint, a, b)"))
        assertTrue(src("engine/TradePath9074.kt").contains("EstablishedIntake9273.statusLine9273()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 379. The specialists are fed their own coins (9273)"))
    }
}
