package com.lifecyclebot.engine.truth

import android.content.Context
import com.lifecyclebot.data.BotConfig
import com.lifecyclebot.data.ConfigStore
import com.lifecyclebot.engine.AdvisorKeyAuthority8353
import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.engine.SelfHealingAdvisor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * V5.0.9977 §THE_ADVISOR_READS_EACH_COIN (R513) — the automatic pipeline advisor, rewritten.
 *
 * Before (6462, 6505, 7172, 8319): every ~90 s on the bot loop a rules engine read pipeline label counters (lane and gate
 * totals), "brain" lane multipliers and an LLM re-rank, and applied up to two changes to global settings (stop %, exit score,
 * cooldowns) by itself in PAPER and LIVE whenever 55 % of the brains agreed. Every input was a total over many coins, which
 * the owner has banned (23 Dec), and the settings it moved are set per coin by locked rules. Owner, 1 Jan 03:30: "fix it".
 *
 * Now its tick does two things: it keeps the two one-time repairs of earlier advisor changes (6569's replay-driven entry
 * cooldown, 8353's owner-only keys), and it asks SelfHealingAdvisor for the per-coin findings. It moves no setting; a
 * setting moves only through LlmParameterTuner's own rule (R513).
 */
object AutoPipelineAdvisor6462 {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob() + com.lifecyclebot.engine.AllocOwner9462.of("AutoPipelineAdvisor6462"))
    private const val TICK_MIN_INTERVAL_MS = 90_000L      // 90s min between runs

    private val lastRunMs = AtomicLong(0L)
    private val ticks = AtomicLong(0L)
    private val runsOk = AtomicLong(0L)
    private val runsFailed = AtomicLong(0L)
    private val running = AtomicReference(false)

    // ─── Public API ─────────────────────────────────────────────────────────

    fun maybeTick(ctx: Context) {
        if (running.get()) return
        val now = System.currentTimeMillis()
        if (now - lastRunMs.get() < TICK_MIN_INTERVAL_MS) return
        if (!running.compareAndSet(false, true)) return
        ticks.incrementAndGet()
        scope.launch {
            try {
                runTick(ctx)
                runsOk.incrementAndGet()
                lastRunMs.set(System.currentTimeMillis())
            } catch (t: Throwable) {
                runsFailed.incrementAndGet()
                try {
                    ForensicLogger.lifecycle(
                        "AUTO_PIPELINE_ADVISOR_TICK_FAILED_6462",
                        "err=${t.message?.take(120) ?: t.javaClass.simpleName}",
                    )
                    PipelineHealthCollector.labelInc("AUTO_PIPELINE_ADVISOR_TICK_FAILED_6462")
                } catch (_: Throwable) {}
            } finally {
                running.set(false)
            }
        }
    }

    /** autoApplied stays 0: this advisor applies nothing (R513). */
    fun statusLine(): String {
        return "ticks=${ticks.get()} runsOk=${runsOk.get()} failed=${runsFailed.get()} " +
            "autoApplied=0 lastRunMs=${lastRunMs.get()} " + SelfHealingAdvisor.statusLine9977() + " " +
            AdvisorKeyAuthority8353.statusSuffix8353()  // V5.0.8353
    }

    // ─── Internal: one tick ────────────────────────────────────────────────

    private fun runTick(ctx: Context) {
        repairReplayDrivenStrategyMutation6569(ctx)
        try { AdvisorKeyAuthority8353.restoreOnce8353(ctx) } catch (_: Throwable) {}  // V5.0.8353 — one-shot owner-key restore (IO thread, after ErrorLogger.init)
        SelfHealingAdvisor.maybeAutoAdvise(ctx, "tick6462")
    }

    private fun repairReplayDrivenStrategyMutation6569(ctx: Context) {
        try {
            val prefs = ctx.getSharedPreferences("aate_6569_migrations", Context.MODE_PRIVATE)
            if (prefs.getBoolean("replay_cooldown_repaired", false)) return
            val cfg = ConfigStore.load(ctx)
            val baseline = BotConfig().entryCooldownSec
            val replayEvidence = readLabel("PAPER_REPLAY_DIVERGENCE_6461") > 0L || readLabel("ADVISOR_R2_REPLAY_COOLDOWN_EXTEND_6507") > 0L
            if (replayEvidence && cfg.entryCooldownSec > baseline) {
                ConfigStore.save(ctx, cfg.copy(entryCooldownSec = baseline))
                AdvisorDecisionHistory6463.record(AdvisorDecisionHistory6463.Decision(System.currentTimeMillis(), "entryCooldownSec", (baseline-cfg.entryCooldownSec).toDouble(), "high", "integrity_repair", AdvisorDecisionHistory6463.Action.REVERTED, 1.0, emptyList(), "6569 rollback of replay-driven mutation", cfg.entryCooldownSec.toDouble(), baseline.toDouble()))
                PipelineHealthCollector.labelInc("REPLAY_DRIVEN_ENTRY_COOLDOWN_ROLLED_BACK_6569")
                ForensicLogger.lifecycle("REPLAY_DRIVEN_ENTRY_COOLDOWN_ROLLED_BACK_6569", "old=${cfg.entryCooldownSec} restoredStrategyBaseline=$baseline adaptiveAuthority=resumed")
            }
            prefs.edit().putBoolean("replay_cooldown_repaired", true).apply()
        } catch (_: Throwable) {}
    }

    private fun readLabel(key: String): Long =
        try { PipelineHealthCollector.labelCountSnapshot(key) } catch (_: Throwable) { 0L }

    internal fun resetForTest() {
        lastRunMs.set(0L); ticks.set(0L); runsOk.set(0L); runsFailed.set(0L); running.set(false)
    }
}
