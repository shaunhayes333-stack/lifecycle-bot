package com.lifecyclebot.engine

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class AateSpecialistMintWatchTest {
    private fun source(name: String) =
        File("src/main/kotlin/com/lifecyclebot/engine/$name.kt").readText()

    @Test fun missingOwnSetupIsNotAnAdvisoryBeforeWalletExecution() {
        val router = source("LiveStylePivotRouter")
        for (reason in listOf("DIP_HUNTER_AWAIT_ACTUAL_RECLAIM_7403", "MANIPULATED_AWAIT_CAUSAL_MANIPULATION_PROOF_7403")) {
            val at = router.indexOf("defer(\"$reason\")")
            assertTrue(at > 0 && router.substring(maxOf(0, at - 170), at).contains("mintWatchOnly = true"))
        }
        assertTrue(router.contains("if (!be.pass && !mintWatchOnly)"))
        val executor = source("Executor")
        val watch = executor.indexOf("if (liveEntryDecision.mintWatchOnly)")
        val advisory = executor.indexOf("val stylePivotAdvisory", watch)
        val lease = executor.indexOf("LiveExecutionGate.tryAcquireBuy(", watch)
        assertTrue(watch >= 0 && advisory > watch && lease > advisory)
        assertTrue(executor.substring(watch, advisory).contains("return observeOnlyLiveEntry("))
    }
}
