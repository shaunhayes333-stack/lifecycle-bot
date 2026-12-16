package com.lifecyclebot.engine

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class AateMoonshotMintWatchTest {
    private fun source(name: String) =
        File("src/main/kotlin/com/lifecyclebot/engine/$name.kt").readText()

    @Test fun mintWatchCannotBecomeABuyInTheBreakEvenFallback() {
        val router = source("LiveStylePivotRouter")
        val sample = router.indexOf("mintWatchOnly = arb.mintWatchOnly")
        val fallback = router.indexOf("if (!be.pass && !mintWatchOnly)")
        val release = router.indexOf("if (adaptiveRelease || bootstrapRelease)")
        assertTrue(sample >= 0 && fallback > sample && release > fallback)
        assertTrue(router.substring(release).contains("decision, mintWatchOnly"))
    }

    @Test fun executorObservesMintWatchBeforeAdvisoryOrBuyLease() {
        val executor = source("Executor")
        val start = executor.indexOf("val liveEntryDecision = LiveStylePivotRouter.route(")
        assertTrue(start >= 0)
        val observe = executor.indexOf("if (liveEntryDecision.mintWatchOnly)", start)
        val advisory = executor.indexOf("val stylePivotAdvisory", start)
        val lease = executor.indexOf("LiveExecutionGate.tryAcquireBuy(", start)
        assertTrue(observe > start && advisory > observe && lease > advisory)
        assertTrue(executor.substring(observe, advisory).contains("return observeOnlyLiveEntry("))
    }
}
