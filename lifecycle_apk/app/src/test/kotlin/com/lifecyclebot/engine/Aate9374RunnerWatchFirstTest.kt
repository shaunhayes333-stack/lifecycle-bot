package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.CurveShapeFeed8236
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9374 — the runner hunter's watched coins get the cheap curve stream first, and the stream is wider. */
class Aate9374RunnerWatchFirstTest {
    @Test fun runnerWatchedCoinsRankFirst() {
        val now = 10_000_000L
        val fresh = TokenState("fresh").apply { addedToWatchlistAt = now - 1_000L }
        val watched = TokenState("watched").apply { addedToWatchlistAt = now - 60_000L }
        val set = CurveShapeFeed8236.subscriptionSet8236(emptySet(), listOf(fresh, watched), now,
            hasCurveKey = { true }, graduated = { false }, maxCandidates = 1, runnerWatch = { it == "watched" })
        assertEquals(setOf("watched"), set)
    }

    @Test fun theWiring() {
        val f = File("src/main/kotlin/com/lifecyclebot/engine/truth/CurveShapeFeed8236.kt").readText()
        assertTrue(f.contains("private const val MAX_CANDIDATE_SUBS_8236 = 120"))
        assertTrue(f.contains("runnerWatch = { m -> try { RunnerHunter9230.watching9374(m, nowMs) } catch (_: Throwable) { false } },"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/network/CurveTicks7968.kt").readText().contains("private const val MAX_SUBS = 200"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("The runner hunter's watch decides the cheap stream (9374)"))
    }
}
