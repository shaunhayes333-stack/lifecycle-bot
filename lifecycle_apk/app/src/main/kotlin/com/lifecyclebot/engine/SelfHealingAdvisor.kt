package com.lifecyclebot.engine

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9977 §THE_ADVISOR_READS_EACH_COIN (R513) — the Self-Healing Advisor, rewritten. Owner, 1 Jan 03:30: "fix it", on its
 * proposal "stopLossPct +0.5, exitScoreThreshold +5.0 (55 to 60)" reasoned from "3 successful buys out of 132 attempts and a
 * -5.36 % return on CORE lane". Those are lane totals, which the owner has banned (23 Dec: never grade, propose or build from
 * aggregate data); 3 buys in 132 tries is a buying and landing fault that no stop width changes; and the stop and exit lines
 * are set on each coin by locked rules. CORE's three trades that day were its three best (JDwf31Ye, Ho6Q8Q, GSdYrkMk).
 *
 * Before (6281, 6571, 8319): an LLM read the pipeline report (lane and label totals) and its changes to global settings were
 * applied on their own every 5 minutes, and on Apply. Now:
 *   - it reads the live journal coin by coin: each closed live position's own buy landing (decision to confirmation, fill
 *     against its decision mark), its peak, its exit trigger and fill, and what it kept; no lane total or average enters;
 *   - it names a fault only on a coin, and tells a buy or landing fault from an entry, exit-timing or give-back fault, with
 *     the part of the bot that owns it;
 *   - it applies nothing. A setting changes only through LlmParameterTuner's own rule (R513): never a key a locked rule
 *     governs, and otherwise only with the coins that show why and a replay of the protected winners and locked losers for
 *     that key; Apply is offered only for such a proposal.
 */
object SelfHealingAdvisor {

    private const val TAG = "SelfHealingAdvisor"
    private const val MIN_INTERVAL_MS = 5L * 60_000L
    private const val RECENT_POSITIONS_9977 = 12
    // The bot's own published targets (exec5s9115: decision to confirmation <= 5 s; decisionWindow9145: a buy within 2 %
    // of its decision price), and the lock standard (R504: a gain of 20 % or more is banked from).
    private const val LAND_MS_9977 = 5_000L
    private const val FILL_PCT_9977 = 2.0
    private const val SELL_SLOW_S_9977 = 5.0
    private const val SELL_SLIP_PTS_9977 = 3.0
    private const val SELL_VERY_SLOW_S_9977 = 15.0
    private const val GIVEBACK_PEAK_9977 = 20.0

    const val FAULT_LANDING_9977 = "BUY_LANDING"
    const val FAULT_ENTRY_9977 = "ENTRY_AFTER_THE_RUN"
    const val FAULT_EXIT_LATE_9977 = "EXIT_LATE"
    const val FAULT_GIVEBACK_9977 = "EXIT_GIVEBACK"

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob() + com.lifecyclebot.engine.AllocOwner9462.of("SelfHealingAdvisor"))
    private val lastRunMs = AtomicLong(0L)
    private val findings9977 = AtomicLong(0L)
    @Volatile private var running: Boolean = false

    /**
     * A finding on named coins ([coins]; [key] is its fault, [delta] 0) or, only from a caller that holds the evidence, a
     * proposal on a tuner key. [reason] carries each coin's own numbers; [expectedImpact] names the part that owns the fault.
     */
    data class Suggestion(
        val id: String,
        val createdAtMs: Long,
        val key: String,
        val delta: Double,
        val reason: String,
        val expectedImpact: String,
        val severity: String,  // "high"|"med"|"low"
        val coins: List<String> = emptyList(),
    )

    data class RunResult(
        val ok: Boolean,
        val error: String?,
        val suggestions: List<Suggestion>,
        val rawReply: String?,
    )

    /** One closed live position, read from its own journal rows, excursion and execution legs (NaN / -1 = not recorded). */
    data class Coin9977(
        val symbol: String, val mint: String, val lane: String, val netPct: Double, val peakPct: Double,
        val buyLandMs: Long, val buyFillVsDecisionPct: Double, val sellTriggerToFillS: Double, val fillVsTriggerPts: Double,
        val exitReason: String,
    )

    /** Pure: the faults [c]'s own numbers show, each with the facts that show it. */
    fun classify9977(c: Coin9977): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>(4)
        val landSlow = c.buyLandMs > LAND_MS_9977
        val fillWorse = c.buyFillVsDecisionPct.isFinite() && c.buyFillVsDecisionPct > FILL_PCT_9977
        if (landSlow || fillWorse) out.add(FAULT_LANDING_9977 to listOfNotNull(
            if (c.buyLandMs >= 0L) "buy decision to confirmation ${"%.1f".format(java.util.Locale.US, c.buyLandMs / 1000.0)} s" else null,
            if (c.buyFillVsDecisionPct.isFinite()) "fill ${"%+.1f".format(java.util.Locale.US, c.buyFillVsDecisionPct)} % against its decision mark" else null,
        ).joinToString(", "))
        if (c.peakPct.isFinite() && c.peakPct < 1.0 && c.netPct.isFinite() && c.netPct < 0.0)
            out.add(FAULT_ENTRY_9977 to "never green after the buy (peak ${"%+.1f".format(java.util.Locale.US, c.peakPct)} %), closed ${"%+.1f".format(java.util.Locale.US, c.netPct)} %")
        // a sale that took more than 5 s from its trigger and lost more than 3 pts on it, or whose loss was not recorded, or took over 15 s
        if (c.sellTriggerToFillS.isFinite() && c.sellTriggerToFillS > SELL_SLOW_S_9977 &&
            (!c.fillVsTriggerPts.isFinite() || c.fillVsTriggerPts < -SELL_SLIP_PTS_9977 || c.sellTriggerToFillS > SELL_VERY_SLOW_S_9977))
            out.add(FAULT_EXIT_LATE_9977 to "sale confirmed ${"%.1f".format(java.util.Locale.US, c.sellTriggerToFillS)} s after its trigger" +
                (if (c.fillVsTriggerPts.isFinite()) ", ${"%+.1f".format(java.util.Locale.US, c.fillVsTriggerPts)} pts against it" else "") + " (${c.exitReason.take(40)})")
        if (c.peakPct.isFinite() && c.peakPct >= GIVEBACK_PEAK_9977 && c.netPct.isFinite() && c.netPct < c.peakPct / 2.0)
            out.add(FAULT_GIVEBACK_9977 to "peaked ${"%+.1f".format(java.util.Locale.US, c.peakPct)} %, kept ${"%+.1f".format(java.util.Locale.US, c.netPct)} % (${c.exitReason.take(40)})")
        return out
    }

    /** Pure: the part of the bot that owns [fault]. */
    private fun owner9977(fault: String): String = when (fault) {
        FAULT_LANDING_9977 -> "Buy path: decision to landing (route, send, fill)"
        FAULT_ENTRY_9977 -> "Entry: when this coin was bought"
        FAULT_EXIT_LATE_9977 -> "Sell path: trigger to fill"
        FAULT_GIVEBACK_9977 -> "Exit line: what this coin's own lock and trail kept"
        else -> "-"
    }

    /** Pure: one finding per coin and fault, the newest coins first; a clean coin gives none. */
    fun findings9977(coins: List<Coin9977>, nowMs: Long): List<Suggestion> = coins.flatMap { c ->
        classify9977(c).map { (fault, facts) ->
            Suggestion(id = "${c.mint.take(8)}-$fault", createdAtMs = nowMs, key = fault, delta = 0.0,
                reason = "${c.symbol} (${c.lane}): $facts", expectedImpact = owner9977(fault),
                severity = if (c.netPct.isFinite() && c.netPct <= -10.0) "high" else "med", coins = listOf(c.mint))
        }
    }

    /** A proposal may be applied only as a tuner key with a non-zero change and the coins that show it (the tuner checks the rest). */
    fun applyable9977(s: Suggestion): Boolean = LlmParameterTuner.isAllowedKey(s.key) && s.delta.isFinite() && s.delta != 0.0 && s.coins.isNotEmpty()

    fun lastRunAtMs(): Long = lastRunMs.get()
    fun isRunning(): Boolean = running

    /** On-demand read (the Pipeline Health button). Callback runs off the main thread (the caller posts). */
    fun runNowAsync(ctx: Context, callback: (RunResult) -> Unit) {
        if (running) {
            callback(RunResult(false, "advisor already running", emptyList(), null))
            return
        }
        scope.launch {
            running = true
            val res = try {
                runBlocking(ctx)
            } catch (t: Throwable) {
                RunResult(false, t.message ?: t.javaClass.simpleName, emptyList(), null)
            } finally {
                running = false
                lastRunMs.set(System.currentTimeMillis())
            }
            try { callback(res) } catch (_: Throwable) {}
        }
    }

    /** The bot loop (and AutoPipelineAdvisor6462's tick): refresh the per-coin findings at most every [MIN_INTERVAL_MS]. Applies nothing. */
    fun maybeAutoAdvise(ctx: Context, reason: String) {
        val now = System.currentTimeMillis()
        if (now - lastRunMs.get() < MIN_INTERVAL_MS) return
        if (running) return
        scope.launch {
            running = true
            try {
                val res = runBlocking(ctx)
                try {
                    ForensicLogger.lifecycle("SELF_HEALING_ADVISOR_PER_COIN_9977", "reason=$reason findings=${res.suggestions.size} ok=${res.ok}")
                    PipelineHealthCollector.labelInc("SELF_HEALING_ADVISOR_PER_COIN_9977")
                } catch (_: Throwable) {}
            } catch (_: Throwable) {
            } finally {
                running = false
                lastRunMs.set(System.currentTimeMillis())
            }
        }
    }

    private suspend fun runBlocking(ctx: Context): RunResult = withContext(Dispatchers.IO) {
        val coins = recentCoins9977(ctx)
        val found = findings9977(coins, System.currentTimeMillis())
        if (found.isNotEmpty()) AdvisorInbox.addAll(found)
        findings9977.addAndGet(found.size.toLong())
        RunResult(true, null, found, "coins=${coins.size} findings=${found.size}")
    }

    /** The newest closed live positions, each from its own rows: one coin's facts, never a lane's. */
    private fun recentCoins9977(ctx: Context): List<Coin9977> {
        val tokens = try { synchronized(BotService.status.tokens) { BotService.status.tokens.toMap() } } catch (_: Throwable) { emptyMap() }
        val journal = (try { BotService.instance?.tradeJournal } catch (_: Throwable) { null }) ?: TradeJournal(ctx)
        val rows = try { journal.buildLiveJournal(tokens) } catch (_: Throwable) { emptyList() }
        val byPosition = rows.filter { it.positionId.isNotBlank() }.groupBy { it.positionId }
        val closed = byPosition.values.mapNotNull { r -> r.firstOrNull { it.side.equals("SELL", true) }?.let { r to it } }
            .sortedByDescending { it.second.ts }.take(RECENT_POSITIONS_9977)
        return closed.mapNotNull { (r, sell) -> try { coin9977(r, sell) } catch (_: Throwable) { null } }
    }

    private fun coin9977(rows: List<TradeJournal.JournalEntry>, sell: TradeJournal.JournalEntry): Coin9977 {
        var cost = 0.0; var net = 0.0
        for (e in rows) {
            if (!(e.side.equals("SELL", true) || e.side.equals("PARTIAL_SELL", true))) continue
            val a = JournalReceiptAccounting6663.sell(solAmount = e.solAmount, recordedPnl = e.pnlSol, recordedFee = e.feeSol,
                entryCost = e.entryCostSol, soldCostBasis = e.soldCostBasisSol, grossProceeds = e.grossProceedsSol)
            if (a.costBasis.isFinite() && a.netGain.isFinite()) { cost += a.costBasis; net += a.netGain }
        }
        val buy = rows.firstOrNull { it.side.equals("BUY", true) }
        val buyLeg = buy?.let { com.lifecyclebot.engine.truth.ExecTrace9087.legFor9087(it.mint, "BUY", it.ts) }
        val land = if (buyLeg != null && buyLeg.decidedMs > 0L && buyLeg.confirmMs >= buyLeg.decidedMs) buyLeg.confirmMs - buyLeg.decidedMs else -1L
        val fill = if (buy != null && buyLeg != null && buyLeg.decisionPx > 0.0 && buy.entryPrice > 0.0) (buy.entryPrice / buyLeg.decisionPx - 1.0) * 100.0 else Double.NaN
        val sellLeg = com.lifecyclebot.engine.truth.ExecTrace9087.legFor9087(sell.mint, "SELL", sell.ts)
        val stop = try { com.lifecyclebot.engine.truth.StopFill9441.columns9441(sellLeg, sell.positionId, sell.entryPrice, sell.exitPrice) } catch (_: Throwable) { emptyList() }
        val peak = com.lifecyclebot.engine.truth.PositionExcursion8082.hold9397(sell.positionId)?.mfePct ?: Double.NaN
        return Coin9977(symbol = sell.symbol, mint = sell.mint, lane = sell.tradingMode, netPct = if (cost > 0.0) net / cost * 100.0 else Double.NaN,
            peakPct = peak, buyLandMs = land, buyFillVsDecisionPct = fill,
            sellTriggerToFillS = stop.getOrNull(2)?.toDoubleOrNull() ?: Double.NaN, fillVsTriggerPts = stop.getOrNull(1)?.toDoubleOrNull() ?: Double.NaN,
            exitReason = sell.reason)
    }

    fun statusLine9977(): String = "selfHealing9977{mode=PER_COIN findings=${findings9977.get()} pending=${AdvisorInbox.pending().size} applies=tuner_R513_only}"

    /**
     * Applies one suggestion by constructing a synthetic <<TUNE>> block
     * and handing it to LlmParameterTuner.extractAndApply. Returns
     * (ok, message).
     */
    internal fun batchPlan8373(keys: List<String>, maxChanges: Int = 3): List<String?> {
        val counts = keys.groupingBy { it }.eachCount()
        var accepted = 0
        return keys.map { key ->
            when {
                counts[key] != 1 -> "conflicting or repeated proposals for $key; review individually"
                accepted >= maxChanges -> "batch limit $maxChanges reached; proposal remains pending"
                else -> { accepted++; null }
            }
        }
    }

    /** Apply a reviewed set as ONE bounded config transaction, never N independent calls of the tuner. */
    fun applyBatch8373(ctx: Context, suggestions: List<Suggestion>): List<Pair<Boolean, String>> {
        if (suggestions.isEmpty()) return emptyList()
        // The tuner counts effective changes, not attempted/no-op proposals.
        val plan = batchPlan8373(suggestions.map { it.key }, Int.MAX_VALUE).mapIndexed { i, reason ->
            reason ?: if (!applyable9977(suggestions[i])) "a per-coin finding: nothing to apply (R513)"
                else if (!AdvisorInbox.isCurrent8391(suggestions[i])) "superseded or already applied proposal" else null
        }
        val selected = suggestions.indices.filter { plan[it] == null }
        if (selected.isEmpty()) return plan.map { false to (it ?: "no selection") }
        val payload = JSONObject().apply {
            put("adjustments", JSONArray().apply {
                for (i in selected) put(JSONObject().apply {
                    put("key", suggestions[i].key)
                    put("delta", suggestions[i].delta)
                    put("reason", "advisor:${suggestions[i].reason.take(160)}")
                    put("coins", JSONArray(suggestions[i].coins))
                    LlmParameterTuner.addContract8386(this, suggestions[i].key, suggestions[i].delta)
                })
            })
        }
        val outcome = try {
            LlmParameterTuner.extractAndApply(ctx, "<<TUNE>>$payload<<ENDTUNE>>")
        } catch (t: Throwable) {
            return plan.map { false to (it ?: "transaction failed: ${t.message ?: t.javaClass.simpleName}") }
        }
        val applied = outcome.changes.associateBy { it.key }
        return suggestions.mapIndexed { index, suggestion ->
            val ignored = plan[index]
            val change = if (ignored == null) applied[suggestion.key] else null
            if (change != null) {
                AdvisorInbox.markApplied(suggestion.id)
                registerManual8391(suggestion, change)
                try {
                    PipelineHealthCollector.labelInc("SELF_HEALING_ADVISOR_BATCH_APPLIED_8373")
                    ForensicLogger.lifecycle("SELF_HEALING_ADVISOR_BATCH_APPLIED_8373",
                        "id=${suggestion.id} key=${change.key} old=${change.oldValue} new=${change.newValue} committed=true")
                } catch (_: Throwable) {}
                true to "${change.oldValue} → ${change.newValue} (single committed batch)"
            } else {
                false to (ignored ?: outcome.rejected.firstOrNull { it.startsWith("${suggestion.key}:") }
                    ?: outcome.rejected.joinToString(", ").ifBlank { "no persisted change" })
            }
        }
    }

    private fun registerManual8391(suggestion: Suggestion, change: LlmParameterTuner.Change) {
        com.lifecyclebot.engine.truth.AdvisorRegressionMonitor6463.registerApply(
            id = suggestion.id, key = change.key, deltaApplied = change.newValue - change.oldValue,
            reason = "advisor8391:${change.reason.take(120)}")
    }

    fun applySuggestion(ctx: Context, suggestion: Suggestion): Pair<Boolean, String> {
        if (!applyable9977(suggestion)) return false to "a per-coin finding: nothing to apply (R513)"
        if (!AdvisorInbox.isCurrent8391(suggestion)) return false to "superseded or already applied proposal"
        val jsonBlock = JSONObject().apply {
            put("adjustments", JSONArray().apply {
                put(JSONObject().apply {
                    put("key", suggestion.key)
                    put("delta", suggestion.delta)
                    put("reason", "advisor:${suggestion.reason}")
                    put("coins", JSONArray(suggestion.coins))
                    LlmParameterTuner.addContract8386(this, suggestion.key, suggestion.delta)
                })
            })
        }
        val synthetic = "<<TUNE>>${jsonBlock}<<ENDTUNE>>"
        val res = try {
            LlmParameterTuner.extractAndApply(ctx, synthetic)
        } catch (t: Throwable) {
            return false to "apply failed: ${t.message}"
        }
        // An attempted apply is not an applied change. Keep rejected/no-op
        // suggestions pending and observable instead of erasing the failure.
        try {
            ForensicLogger.lifecycle(
                "SELF_HEALING_ADVISOR_ACCEPTED_6281",
                "key=${suggestion.key} delta=${suggestion.delta} changes=${res.changes.size} rejected=${res.rejected.size}",
            )
            PipelineHealthCollector.labelInc("SELF_HEALING_ADVISOR_ACCEPTED_6281")
        } catch (_: Throwable) {}
        return if (res.changes.isNotEmpty()) {
            AdvisorInbox.markApplied(suggestion.id)
            val c = res.changes.first()
            registerManual8391(suggestion, c)
            try {
                ForensicLogger.lifecycle(
                    "SELF_HEALING_ADVISOR_APPLIED_OK_6417",
                    "id=${suggestion.id} key=${c.key} oldValue=${c.oldValue} newValue=${c.newValue} totalChanges=${res.changes.size}",
                )
                PipelineHealthCollector.labelInc("SELF_HEALING_ADVISOR_APPLIED_OK_6417")
            } catch (_: Throwable) {}
            true to "${c.key}: ${c.oldValue} → ${c.newValue}"
        } else if (res.rejected.isNotEmpty()) {
            try {
                ForensicLogger.lifecycle(
                    "SELF_HEALING_ADVISOR_APPLY_REJECTED_6417",
                    "id=${suggestion.id} key=${suggestion.key} rejected=${res.rejected.joinToString(",")}",
                )
                PipelineHealthCollector.labelInc("SELF_HEALING_ADVISOR_APPLY_REJECTED_6417")
            } catch (_: Throwable) {}
            false to "rejected: ${res.rejected.joinToString(", ")}"
        } else {
            try {
                ForensicLogger.lifecycle(
                    "SELF_HEALING_ADVISOR_APPLY_NO_EFFECT_6417",
                    "id=${suggestion.id} key=${suggestion.key} delta=${suggestion.delta} note=no_change_no_reject",
                )
                PipelineHealthCollector.labelInc("SELF_HEALING_ADVISOR_APPLY_NO_EFFECT_6417")
            } catch (_: Throwable) {}
            false to "no effective change"
        }
    }
}

/** In-memory + lightweight persisted inbox of pending advisor suggestions. */
object AdvisorInbox {
    private val store = ConcurrentHashMap<String, SelfHealingAdvisor.Suggestion>()
    private val applied = ConcurrentHashMap<String, Long>()
    private const val MAX_PENDING = 30

    @Synchronized
    fun addAll(items: List<SelfHealingAdvisor.Suggestion>) {
        // New evidence supersedes older advice. Same-generation conflicts stay visible;
        // identical proposals collapse without adding deltas or defeating tuner caps.
        for ((key, incoming) in items.groupBy { it.key }) {
            val newest = maxOf(incoming.maxOf { it.createdAtMs },
                store.values.filter { it.key == key }.maxOfOrNull { it.createdAtMs } ?: Long.MIN_VALUE)
            val candidates = (store.values.filter { it.key == key } + incoming)
                .filter { it.createdAtMs == newest }.distinctBy { it.delta }
            store.values.filter { it.key == key && it.createdAtMs < newest }.forEach { store.remove(it.id); applied.remove(it.id) }
            for (candidate in candidates) {
                if (store.values.none { it.key == key && it.createdAtMs == newest && it.delta == candidate.delta }) store[candidate.id] = candidate
            }
        }
        pruneIfNeeded()
    }

    @Synchronized
    fun isCurrent8391(suggestion: SelfHealingAdvisor.Suggestion): Boolean =
        store[suggestion.id] == suggestion && !applied.containsKey(suggestion.id) &&
            !AdvisorHealth9482.slows(suggestion.key, suggestion.delta)

    fun pending(): List<SelfHealingAdvisor.Suggestion> =
        store.values.filter { !applied.containsKey(it.id) && !AdvisorHealth9482.slows(it.key, it.delta) }
            .sortedByDescending { it.createdAtMs }

    @Synchronized
    fun markApplied(id: String) {
        val selected = store[id] ?: return
        val now = System.currentTimeMillis()
        // A successful individual review resolves same-key conflicts, not just its UUID.
        store.values.filter { it.key == selected.key && it.createdAtMs <= selected.createdAtMs }
            .forEach { applied[it.id] = now }
    }

    fun dismiss(id: String) {
        store.remove(id)
    }

    fun clear() {
        store.clear()
        applied.clear()
    }

    private fun pruneIfNeeded() {
        if (store.size <= MAX_PENDING) return
        val excess = store.size - MAX_PENDING
        val toRemove = store.values.sortedBy { it.createdAtMs }.take(excess)
        for (r in toRemove) { store.remove(r.id); applied.remove(r.id) }
    }
}
