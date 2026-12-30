package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.CandidateAdmission8136 as Admission
import com.lifecyclebot.engine.truth.CandidateAdmission8136.Terminal8136
import com.lifecyclebot.engine.truth.ChartTurn9727
import com.lifecyclebot.engine.truth.CoinLife9603 as life
import com.lifecyclebot.engine.truth.FastLaneClaims9321
import com.lifecyclebot.engine.truth.FdgGate8365
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import org.junit.Assert.*
import org.junit.Test

class AateLifeReviewOwnershipTest {
    private val t = 1_798_295_109_000L
    private val mint = "life-review"
    private val keys = mutableListOf<String>()

    private fun withHistory(test: () -> Unit) {
        val oldTape = life.seedSource9909
        val oldBackground = life.background9603
        val oldRerun = ChartTurn9727.rerun
        life.resetForTest9603(); com.lifecyclebot.engine.truth.CoinRecord9909.resetForTest9909()
        try {
            life.background9603 = false
            life.seedSource9909 = { _ -> null }
            ChartTurn9727.rerun = { _, key -> keys += key }
            life.observe9603(mint, t)
            repeat(4) { assertTrue(life.pending9603(mint, 300.0, t)) }
            test()
        } finally {
            life.seedSource9909 = oldTape
            life.background9603 = oldBackground
            ChartTurn9727.rerun = oldRerun
            life.resetForTest9603(); com.lifecyclebot.engine.truth.CoinRecord9909.resetForTest9909()
        }
    }

    @Test fun oneAnswerServesAllLanesAndANewRequestGetsItsOwnReview() = withHistory {
        life.notePending9603(mint)
        life.drain9603(t + 1)
        repeat(3) { life.notePending9603(mint) }
        assertEquals(1, keys.size)
        val old = keys.single()
        val later = t + 610_000
        // V5.0.9909: a seeded coin is asked again only when its record gave its slot up (its live trades keep it current otherwise)
        com.lifecyclebot.engine.truth.CoinRecord9909.resetForTest9909()
        life.observe9603(mint, later)
        assertTrue(life.pending9603(mint, 310.0, later))
        assertFalse(life.currentHistory9746(mint, old))
        life.drain9603(later + 1)
        life.notePending9603(mint)
        assertEquals(2, keys.distinct().size)
        life.retryHistory9746(mint, old)
        assertTrue(life.currentHistory9746(mint, keys.last()))
    }

    @Test fun cancellationNoSlotAndFailureReturnOnlyTheirOwnClaim() = withHistory {
        val owner = FastLaneClaims9321()
        val parent = Job()
        val running = CoroutineScope(parent)
        val cancelled = CoroutineScope(Job().also { it.cancel() })
        val ran = mutableListOf<Int>()
        try {
            ChartTurn9727.rerun = { m, key ->
                keys += key
                val attempt = keys.size
                if (attempt == 1) error("rejected by dispatcher")
                val scope = if (attempt == 2) cancelled else running
                check(owner.launch(scope, Dispatchers.Unconfined, key, true,
                    onNotStarted9645 = { life.retryHistory9746(m, key) }) {
                    ran += attempt
                    if (attempt == 3) return@launch
                    started9645()
                    try {
                        if (attempt == 4) return@launch
                        // A coalesced copy is retained without a completed-pass acknowledgement.
                        life.takenHistory9746(m, key)
                    } finally {
                        life.retryHistory9746(m, key)
                    }
                })
            }
            life.drain9603(t + 1)
            repeat(5) { life.notePending9603(mint) }
            assertEquals(listOf(3, 4, 5), ran)
            assertEquals(5, keys.distinct().size)
            keys.forEach { life.retryHistory9746(mint, it) }
            life.notePending9603(mint)
            assertEquals(5, keys.size)
            assertTrue(life.currentHistory9746(mint, keys.last()))
            assertEquals(0, owner.size9321())
        } finally { parent.cancel() }
    }

    @Test fun heldRehearsalsCannotOverwriteLiveNotesOrScheduleAHistoryPass() = withHistory {
        val ts = TokenState(mint = mint)
        val lane = "QUALITY"
        life.noteAdmit9603(mint, lane, "ORIGINAL", "BASE_START", t)
        fun record(paper: Boolean, shadow: Boolean) {
            FdgGate8365.inContext8365(ts, lane, null, paper, shadow) {
                val mode = if (FdgGate8365.paperContext8393() == true) "PAPER" else "LIVE"
                fun note(end: Terminal8136, reason: String) {
                    Admission.noteLiveLife9746(mode, mint, lane,
                        Admission.Decision8136(end, reason, false, null, 0.0, emptyList()), t)
                }
                note(Terminal8136.REFUSE, life.PENDING_9603)
                note(Terminal8136.REFUSE, life.REASON_9603)
                note(Terminal8136.ADMIT, "REPLACED")
            }
        }
        record(paper = false, shadow = true)
        record(paper = true, shadow = false)
        life.drain9603(t + 1)
        assertTrue(keys.isEmpty())
        assertTrue(life.admitNote9603(mint, lane).contains("ORIGINAL"))
        assertTrue(life.section(t + 2).contains("refusals=0 "))
        record(paper = false, shadow = false)
        assertEquals(1, keys.size)
        assertTrue(life.admitNote9603(mint, lane).contains("REPLACED"))
        assertTrue(life.section(t + 3).contains("refusals=1 "))
    }
}
