package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState

/**
 * TradeLifecycle - Formal state machine for trade progression
 * ═══════════════════════════════════════════════════════════════════════════════
 * 
 * Every token progresses through these states:
 * 
 *   DISCOVERED ──► ELIGIBLE ──► CANDIDATE ──► PROPOSED
 *        │              │            │            │
 *        ▼              ▼            ▼            ▼
 *   [rejected]    [filtered]   [no signal]   FDG_BLOCKED
 *                                                 │
 *                                            FDG_APPROVED
 *                                                 │
 *                                              SIZED
 *                                                 │
 *                                             EXECUTED
 *                                                 │
 *                                            MONITORING
 *                                                 │
 *                                              CLOSED
 *                                                 │
 *                                            CLASSIFIED
 * 
 * Each state transition is logged for debugging and learning.
 */
object TradeLifecycle {
    
    /**
     * Lifecycle states a token can be in
     * 
     * DISCOVERY FUNNEL (3-tier filter to reduce noise):
     *   DISCOVERED = seen by scanner (raw count)
     *   ELIGIBLE = passes minimum liquidity + safety prerequisites
     *   WATCHLISTED = actually admitted for strategy evaluation
     */
    enum class State {
        // ── Discovery Phase (3-tier funnel) ──
        DISCOVERED,      // Scanner found the token (raw, unfiltered)
        ELIGIBLE,        // Passed minimum prereqs (liq >= $3k, not banned, basic safety)
        WATCHLISTED,     // Admitted to watchlist for active strategy evaluation
        
        // ── Evaluation Phase ──
        CANDIDATE,       // Strategy generated a BUY signal
        PROPOSED,        // Ready for FDG evaluation
        
        // ── Decision Phase ──
        FDG_BLOCKED,     // FDG rejected the trade
        FDG_APPROVED,    // FDG approved the trade
        
        // ── Execution Phase ──
        SIZED,           // Position size calculated
        EXECUTED,        // Trade executed (bought)
        
        // ── Monitoring Phase ──
        MONITORING,      // Position open, watching for exit
        
        // ── Completion Phase ──
        CLOSED,          // Position closed (sold)
        CLASSIFIED,      // Learning classification complete
        
        // ── Terminal States ──
        REJECTED,        // Rejected during discovery (banned, etc.)
        FILTERED,        // Filtered out (didn't meet criteria)
        INELIGIBLE,      // Failed eligibility prereqs (liq too low, unsafe)
        NO_SIGNAL,       // Strategy didn't generate BUY signal
        EXPIRED,         // Watchlist timeout
    }
    
    /**
     * State transition record for audit trail
     */
    data class Transition(
        val timestamp: Long = System.currentTimeMillis(),
        val fromState: State?,
        val toState: State,
        val reason: String,
        val metadata: Map<String, Any> = emptyMap(),
    )
    
    /**
     * Token lifecycle tracker
     */
    data class Lifecycle(
        val mint: String,
        val symbol: String,
        var currentState: State = State.DISCOVERED,
        val transitions: MutableList<Transition> = mutableListOf(),
        val startTime: Long = System.currentTimeMillis(),
        var endTime: Long? = null,
        
        // Key metrics at each stage
        var discoveryScore: Double = 0.0,
        var eligibilityScore: Double = 0.0,
        var candidateScore: Double = 0.0,
        var fdgDecision: String? = null,
        var sizeSol: Double = 0.0,
        var entryPrice: Double = 0.0,
        var exitPrice: Double = 0.0,
        var pnlPct: Double = 0.0,
        var classification: String? = null,
    ) {
        fun transition(newState: State, reason: String, metadata: Map<String, Any> = emptyMap()) {
            transitions.add(Transition(
                fromState = currentState,
                toState = newState,
                reason = reason,
                metadata = metadata,
            ))
            currentState = newState
            
            if (newState in listOf(State.CLASSIFIED, State.REJECTED, State.FILTERED, State.NO_SIGNAL, State.EXPIRED)) {
                endTime = System.currentTimeMillis()
            }
        }
        
        fun durationMs(): Long = (endTime ?: System.currentTimeMillis()) - startTime
        
        fun summary(): String = buildString {
            append("[$symbol] $currentState")
            append(" | ${transitions.size} transitions")
            append(" | ${durationMs() / 1000}s")
            if (pnlPct != 0.0) append(" | PnL: ${pnlPct.toInt()}%")
            if (classification != null) append(" | $classification")
        }
        
        fun fullHistory(): String = buildString {
            appendLine("═══ LIFECYCLE: $symbol ($mint) ═══")
            appendLine("Duration: ${durationMs() / 1000}s")
            appendLine("Final State: $currentState")
            appendLine("")
            appendLine("TRANSITIONS:")
            transitions.forEachIndexed { i, t ->
                val time = (t.timestamp - startTime) / 1000
                appendLine("  ${i+1}. [+${time}s] ${t.fromState ?: "START"} → ${t.toState}")
                appendLine("      Reason: ${t.reason}")
                if (t.metadata.isNotEmpty()) {
                    appendLine("      Data: ${t.metadata}")
                }
            }
        }
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // LIFECYCLE TRACKING
    // ═══════════════════════════════════════════════════════════════════════════
    
    // V5.0.8440 — concurrent: tokens are added from scanner / intake threads while others read and prune. The plain map threw
    // ConcurrentModificationException inside pruneOldLifecycles' iteration and BotService dropped the token being added
    // ("Error adding token <sym>: null", 36 times in the 8439 run — DefectSweep8433's #1 exception).
    private val lifecycles = java.util.concurrent.ConcurrentHashMap<String, Lifecycle>()
    private const val MAX_TRACKED = 500  // Limit memory usage
    
    // ═══════════════════════════════════════════════════════════════════════════
    // PROPOSAL DEDUPE — Prevent duplicate proposal/approval spam
    // ═══════════════════════════════════════════════════════════════════════════
    
    // mint -> (lastProposalTime, lastApprovalTime, proposalCount)
    private data class ProposalTracker(
        val lastProposalMs: Long = 0,
        val lastApprovalMs: Long = 0,
        val proposalCount: Int = 0,
        val approvalCount: Int = 0,
    )
    
    // V5.0.8779 — code audit (discovery F13): a plain HashMap written by 16 supervisor threads and never pruned (8440 converted
    // the sibling map and missed this one). Concurrent now, and pruned of mints idle for an hour once it passes 4,000.
    private val proposalTrackers = java.util.concurrent.ConcurrentHashMap<String, ProposalTracker>()
    private fun pruneTrackers8779(nowMs: Long) {
        if (proposalTrackers.size <= 4_000) return
        for ((mint, seen) in proposalTrackers) {
            if (nowMs - maxOf(seen.lastProposalMs, seen.lastApprovalMs) > 3_600_000L)
                proposalTrackers.remove(mint, seen)
        }
    }
    // V5.9.159 — bootstrap volume boost: tighter cooldowns and 3× higher per-mint
    // quota while the bot is still learning. Old numbers were tuned for a mature
    // bot with real memory; at bootstrap they starve the scorer of training data.
    // After 40% learning progress the tighter mature numbers kick back in via
    // effectiveMinProposalIntervalMs() / effectiveMaxProposalsPerWindow().
    private const val MIN_PROPOSAL_INTERVAL_MS = 15_000L       // mature: 15s between proposals per mint
    private const val MIN_PROPOSAL_INTERVAL_MS_BOOTSTRAP = 2_000L   // V5.9.166: cut from 5s — hot memes need sub-3s cycles
    private const val MIN_APPROVAL_INTERVAL_MS = 15_000L  // 15 seconds between approvals
    private const val MAX_PROPOSALS_PER_WINDOW = 10            // mature: 10 proposals per 2 min
    private const val MAX_PROPOSALS_PER_WINDOW_BOOTSTRAP = 60  // V5.9.166: doubled to 60/2min (30/min) per hot mint
    private const val PROPOSAL_WINDOW_MS = 2 * 60_000L    // 2 min window
    private const val BLOCKED_STATE_EXPIRE_MS = 30_000L              // mature: states expire after 30s
    private const val BLOCKED_STATE_EXPIRE_MS_BOOTSTRAP = 3_000L     // V5.9.165: was 10s — hot tokens shouldn't lock out

    private fun isBootstrap(): Boolean = try {
        com.lifecyclebot.engine.RuntimeModeAuthority.isPaper() &&
            com.lifecyclebot.v3.scoring.FluidLearningAI.getLearningProgress() < 0.40
    } catch (_: Exception) { false }

    private fun effectiveMinProposalIntervalMs(): Long =
        if (isBootstrap()) MIN_PROPOSAL_INTERVAL_MS_BOOTSTRAP else MIN_PROPOSAL_INTERVAL_MS

    private fun effectiveMaxProposalsPerWindow(): Int =
        if (isBootstrap()) MAX_PROPOSALS_PER_WINDOW_BOOTSTRAP else MAX_PROPOSALS_PER_WINDOW

    private fun effectiveBlockedStateExpireMs(): Long =
        if (isBootstrap()) BLOCKED_STATE_EXPIRE_MS_BOOTSTRAP else BLOCKED_STATE_EXPIRE_MS
    
    /**
     * Check if a proposal should be allowed (dedupe check)
     * Returns: Pair(allowed: Boolean, reason: String?)
     */
    fun canPropose(mint: String): Pair<Boolean, String?> {
        val now = System.currentTimeMillis()
        pruneTrackers8779(System.currentTimeMillis())
        val tracker = proposalTrackers.getOrPut(mint) { ProposalTracker() }
        val minIntervalMs = effectiveMinProposalIntervalMs()
        val maxPerWindow = effectiveMaxProposalsPerWindow()
        val blockedExpireMs = effectiveBlockedStateExpireMs()

        // Readers do not reset a proposal that arrived concurrently. The next
        // writer rolls the window atomically with its count.
        val inWindow = now - tracker.lastProposalMs <= PROPOSAL_WINDOW_MS

        // Check 1: Too soon since last proposal?
        if (now - tracker.lastProposalMs < minIntervalMs) {
            val waitSec = (minIntervalMs - (now - tracker.lastProposalMs)) / 1000
            return false to "DEDUPE: Proposal too soon, wait ${waitSec}s"
        }

        // Check 2: Too many proposals in window?
        if (inWindow && tracker.proposalCount >= maxPerWindow) {
            return false to "DEDUPE: Max $maxPerWindow proposals in ${PROPOSAL_WINDOW_MS/60000}min"
        }
        
        // Check 3: Already in active/blocked state? 
        // Include FDG_BLOCKED and CANDIDATE to prevent spam re-evaluation
        val lc = lifecycles[mint]
        if (lc != null) {
            // V5.9.165 — CANDIDATE and PROPOSED are transient pipeline
            // states, not "already has a position". They should NOT block
            // re-proposal. Only block on real in-flight states and actual
            // open positions (EXECUTED / MONITORING). This stops rejected
            // or evaluated candidates from locking out 10-30s of re-eval.
            val blockingStates = listOf(
                State.FDG_BLOCKED, State.FDG_APPROVED, State.SIZED,
                State.EXECUTED, State.MONITORING,
            )

            if (lc.currentState in blockingStates) {
                // Check if blocked state has expired (allow retry after blockedExpireMs)
                val lastTransition = lc.transitions.lastOrNull()
                val stateAge = now - (lastTransition?.timestamp ?: lc.startTime)

                // These states can expire and allow retry:
                // - FDG_BLOCKED: FDG blocked but maybe conditions changed
                // - FDG_APPROVED: Approved but execution might have failed
                // - SIZED: Size calculated but trade didn't execute
                val canExpire = lc.currentState in listOf(
                    State.FDG_BLOCKED, State.FDG_APPROVED, State.SIZED,
                )

                if (canExpire && stateAge >= blockedExpireMs) {
                    // State has expired, allow re-proposal
                    lc.transition(State.EXPIRED, "Blocked state expired after ${stateAge/60000}min")
                    ErrorLogger.debug("Lifecycle", "⏰ State expired: ${lc.symbol} | was ${lc.currentState} for ${stateAge/1000}s")
                } else {
                    val remainingSec = if (canExpire) (blockedExpireMs - stateAge) / 1000 else -1
                    val reasonSuffix = if (remainingSec > 0) " (expires in ${remainingSec}s)" else ""
                    return false to "DEDUPE: Already in state ${lc.currentState}$reasonSuffix"
                }
            }
        }
        
        return true to null
    }
    
    /**
     * Check if an approval should be allowed (dedupe check)
     */
    fun canApprove(mint: String): Pair<Boolean, String?> {
        val now = System.currentTimeMillis()
        pruneTrackers8779(System.currentTimeMillis())
        val tracker = proposalTrackers.getOrPut(mint) { ProposalTracker() }
        
        // Check: Too soon since last approval?
        if (now - tracker.lastApprovalMs < MIN_APPROVAL_INTERVAL_MS) {
            val waitSec = (MIN_APPROVAL_INTERVAL_MS - (now - tracker.lastApprovalMs)) / 1000
            return false to "DEDUPE: Approval too soon, wait ${waitSec}s"
        }
        
        return true to null
    }
    
    /**
     * Record that a proposal was made
     */
    fun recordProposal(mint: String) {
        val now = System.currentTimeMillis()
        pruneTrackers8779(System.currentTimeMillis())
        proposalTrackers.compute(mint) { _, prior ->
            val tracker = prior ?: ProposalTracker()
            tracker.copy(lastProposalMs = maxOf(now, tracker.lastProposalMs),
                proposalCount = if (now - tracker.lastProposalMs > PROPOSAL_WINDOW_MS) 1 else tracker.proposalCount + 1)
        }
    }
    
    /**
     * Record that an approval was made
     */
    fun recordApproval(mint: String) {
        val now = System.currentTimeMillis()
        pruneTrackers8779(System.currentTimeMillis())
        proposalTrackers.compute(mint) { _, prior ->
            val tracker = prior ?: ProposalTracker()
            tracker.copy(lastApprovalMs = maxOf(now, tracker.lastApprovalMs), approvalCount = tracker.approvalCount + 1)
        }
    }
    
    /**
     * Clear proposal tracking for a token (after trade closes or times out)
     */
    fun clearProposalTracking(mint: String) {
        proposalTrackers.remove(mint)
    }
    
    /**
     * Reset lifecycle state to allow re-proposal (for tokens that were blocked/candidate)
     * Called when token should be eligible for retry (e.g., market conditions changed)
     */
    fun resetForRetry(mint: String, reason: String = "conditions changed") {
        lifecycles[mint]?.let { lc ->
            // Only reset if in a blocked/candidate state
            if (lc.currentState in listOf(State.CANDIDATE, State.FDG_BLOCKED, State.NO_SIGNAL)) {
                lc.transition(State.WATCHLISTED, "Reset: $reason")
                ErrorLogger.debug("Lifecycle", "🔄 RESET: ${lc.symbol} | was ${lc.currentState} | $reason")
            }
        }
    }
    
    /**
     * Check if a token's blocked state can be force-expired (for testing/debugging)
     */
    fun forceExpireBlocked(mint: String): Boolean {
        lifecycles[mint]?.let { lc ->
            if (lc.currentState in listOf(State.CANDIDATE, State.FDG_BLOCKED)) {
                lc.transition(State.EXPIRED, "Force expired for retry")
                ErrorLogger.debug("Lifecycle", "⏰ FORCE EXPIRED: ${lc.symbol}")
                return true
            }
        }
        return false
    }
    
    /**
     * Start tracking a new token lifecycle
     */
    fun discovered(mint: String, symbol: String, score: Double, source: String): Lifecycle {
        pruneOldLifecycles()
        
        val lifecycle = Lifecycle(mint = mint, symbol = symbol, discoveryScore = score)
        lifecycle.transition(State.DISCOVERED, "Found by scanner", mapOf(
            "source" to source,
            "score" to score,
        ))
        lifecycles[mint] = lifecycle
        
        ErrorLogger.debug("Lifecycle", "🔍 DISCOVERED: $symbol | score=$score | src=$source")
        return lifecycle
    }
    
    /**
     * Token passed initial filters
     */
    /**
     * Token passed minimum eligibility prerequisites:
     * - Liquidity >= minimum threshold
     * - Not banned/blacklisted
     * - Basic safety checks passed
     */
    fun eligible(mint: String, score: Double, reason: String) {
        lifecycles[mint]?.let { lc ->
            lc.eligibilityScore = score
            lc.transition(State.ELIGIBLE, reason, mapOf("score" to score))
            ErrorLogger.debug("Lifecycle", "✓ ELIGIBLE: ${lc.symbol} | $reason")
        }
    }
    
    /**
     * Token failed eligibility prerequisites (liq too low, unsafe, etc.)
     */
    fun ineligible(mint: String, reason: String) {
        lifecycles[mint]?.let { lc ->
            lc.transition(State.INELIGIBLE, reason)
            ErrorLogger.debug("Lifecycle", "✗ INELIGIBLE: ${lc.symbol} | $reason")
        }
    }
    
    /**
     * Token admitted to watchlist for active strategy evaluation.
     * This is the final gate before strategy runs on the token.
     * V4.0: watchlistSize should come from GlobalTradeRegistry.size()
     */
    fun watchlisted(mint: String, watchlistSize: Int, reason: String = "admitted for evaluation") {
        lifecycles[mint]?.let { lc ->
            lc.transition(State.WATCHLISTED, reason, mapOf("watchlistSize" to watchlistSize))
            ErrorLogger.info("Lifecycle", "📋 WATCHLISTED: ${lc.symbol} | watchlist now=$watchlistSize (GlobalTradeRegistry)")
        }
    }
    
    /**
     * Token filtered out (watchlist full, already tracked, etc.)
     */
    fun filtered(mint: String, reason: String) {
        lifecycles[mint]?.let { lc ->
            lc.transition(State.FILTERED, reason)
            ErrorLogger.debug("Lifecycle", "✗ FILTERED: ${lc.symbol} | $reason")
        }
    }
    
    /**
     * Token rejected (banned, rugged, etc.)
     */
    fun rejected(mint: String, reason: String) {
        lifecycles[mint]?.let { lc ->
            lc.transition(State.REJECTED, reason)
            ErrorLogger.debug("Lifecycle", "🚫 REJECTED: ${lc.symbol} | $reason")
        }
    }
    
    /**
     * Strategy generated BUY signal
     */
    fun candidate(mint: String, score: Double, phase: String, quality: String) {
        lifecycles[mint]?.let { lc ->
            lc.candidateScore = score
            lc.transition(State.CANDIDATE, "BUY signal generated", mapOf(
                "score" to score,
                "phase" to phase,
                "quality" to quality,
            ))
            ErrorLogger.debug("Lifecycle", "📈 CANDIDATE: ${lc.symbol} | quality=$quality | phase=$phase")
        }
    }
    
    /**
     * No BUY signal from strategy - allow quick re-evaluation on next scan
     */
    fun noSignal(mint: String, reason: String) {
        lifecycles[mint]?.let { lc ->
            lc.transition(State.NO_SIGNAL, reason)
            ErrorLogger.debug("Lifecycle", "⏸ NO_SIGNAL: ${lc.symbol} | $reason")
        }
        // Clear proposal tracking to allow immediate re-proposal when signal changes
        // NO_SIGNAL means conditions weren't met, not that there's a hard block
        proposalTrackers.remove(mint)
    }
    
    /**
     * Ready for FDG evaluation
     */
    fun proposed(mint: String) {
        lifecycles[mint]?.let { lc ->
            lc.transition(State.PROPOSED, "Submitted to FDG")
            ErrorLogger.debug("Lifecycle", "📋 PROPOSED: ${lc.symbol}")
        }
    }
    
    /**
     * FDG blocked the trade
     */
    fun fdgBlocked(mint: String, reason: String, level: String) {
        lifecycles[mint]?.let { lc ->
            lc.fdgDecision = "BLOCKED: $reason"
            lc.transition(State.FDG_BLOCKED, reason, mapOf("level" to level))
            ErrorLogger.info("Lifecycle", "🚫 FDG_BLOCKED: ${lc.symbol} | $reason | level=$level")
        }
    }
    
    /**
     * FDG approved the trade
     */
    fun fdgApproved(mint: String, quality: String, confidence: Double, approvalClass: String = "UNKNOWN") {
        lifecycles[mint]?.let { lc ->
            lc.fdgDecision = "APPROVED"
            lc.transition(State.FDG_APPROVED, "Trade approved ($approvalClass)", mapOf(
                "quality" to quality,
                "confidence" to confidence,
                "approvalClass" to approvalClass,
            ))
            val classIcon = when (approvalClass) {
                "LIVE" -> "🔴"
                "PAPER_BENCHMARK" -> "🟢"
                "PAPER_EXPLORATION" -> "🟡"
                else -> "✅"
            }
            ErrorLogger.info("Lifecycle", "$classIcon FDG_APPROVED_$approvalClass: ${lc.symbol} | quality=$quality | conf=${confidence.toInt()}%")
        }
    }
    
    /**
     * Position sized
     */
    fun sized(mint: String, sizeSol: Double, tier: String) {
        lifecycles[mint]?.let { lc ->
            lc.sizeSol = sizeSol
            lc.transition(State.SIZED, "Size calculated", mapOf(
                "sizeSol" to sizeSol,
                "tier" to tier,
            ))
            ErrorLogger.debug("Lifecycle", "📏 SIZED: ${lc.symbol} | ${sizeSol} SOL | tier=$tier")
        }
    }
    
    /**
     * Trade executed (bought)
     */
    fun executed(mint: String, price: Double, sizeSol: Double) {
        lifecycles[mint]?.let { lc ->
            lc.entryPrice = price
            lc.sizeSol = sizeSol
            lc.transition(State.EXECUTED, "Buy executed", mapOf(
                "price" to price,
                "sizeSol" to sizeSol,
            ))
            ErrorLogger.info("Lifecycle", "🛒 EXECUTED: ${lc.symbol} | ${sizeSol} SOL @ $price")
        }
    }
    
    /**
     * Position being monitored
     */
    fun monitoring(mint: String, currentPnl: Double) {
        lifecycles[mint]?.let { lc ->
            if (lc.currentState != State.MONITORING) {
                lc.transition(State.MONITORING, "Position open", mapOf("pnl" to currentPnl))
                ErrorLogger.debug("Lifecycle", "👁 MONITORING: ${lc.symbol} | pnl=${currentPnl.toInt()}%")
            }
        }
    }
    
    /**
     * Position closed (sold)
     */
    fun closed(mint: String, exitPrice: Double, pnlPct: Double, reason: String) {
        lifecycles[mint]?.let { lc ->
            lc.exitPrice = exitPrice
            lc.pnlPct = pnlPct
            lc.transition(State.CLOSED, reason, mapOf(
                "exitPrice" to exitPrice,
                "pnlPct" to pnlPct,
            ))
            ErrorLogger.info("Lifecycle", "💰 CLOSED: ${lc.symbol} | pnl=${pnlPct.toInt()}% | $reason")
        }
    }
    
    /**
     * Learning classification complete
     */
    fun classified(mint: String, classification: String, isWin: Boolean?) {
        lifecycles[mint]?.let { lc ->
            lc.classification = classification
            lc.transition(State.CLASSIFIED, "Learning complete", mapOf(
                "classification" to classification,
                "isWin" to (isWin?.toString() ?: "scratch"),
            ))
            ErrorLogger.info("Lifecycle", "🎓 CLASSIFIED: ${lc.symbol} | $classification | " +
                "win=${isWin?.toString() ?: "scratch"} | pnl=${lc.pnlPct.toInt()}%")
        }
    }
    
    /**
     * Token expired from watchlist
     */
    fun expired(mint: String, reason: String) {
        lifecycles[mint]?.let { lc ->
            lc.transition(State.EXPIRED, reason)
            ErrorLogger.debug("Lifecycle", "⏰ EXPIRED: ${lc.symbol} | $reason")
        }
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // QUERIES
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun get(mint: String): Lifecycle? = lifecycles[mint]
    
    fun getState(mint: String): State? = lifecycles[mint]?.currentState
    
    fun getByState(state: State): List<Lifecycle> = 
        lifecycles.values.filter { it.currentState == state }
    
    fun getActive(): List<Lifecycle> = 
        lifecycles.values.filter { it.endTime == null }
    
    fun getCompleted(): List<Lifecycle> = 
        lifecycles.values.filter { it.endTime != null }
    
    fun getStats(): LifecycleStats {
        val all = lifecycles.values.toList()
        return LifecycleStats(
            total = all.size,
            discovered = all.count { it.currentState == State.DISCOVERED },
            eligible = all.count { it.currentState == State.ELIGIBLE },
            candidates = all.count { it.currentState == State.CANDIDATE },
            fdgBlocked = all.count { it.currentState == State.FDG_BLOCKED },
            fdgApproved = all.count { it.currentState == State.FDG_APPROVED },
            executed = all.count { it.currentState in listOf(State.EXECUTED, State.MONITORING) },
            closed = all.count { it.currentState == State.CLOSED },
            classified = all.count { it.currentState == State.CLASSIFIED },
            filtered = all.count { it.currentState == State.FILTERED },
            rejected = all.count { it.currentState == State.REJECTED },
        )
    }
    
    data class LifecycleStats(
        val total: Int,
        val discovered: Int,
        val eligible: Int,
        val candidates: Int,
        val fdgBlocked: Int,
        val fdgApproved: Int,
        val executed: Int,
        val closed: Int,
        val classified: Int,
        val filtered: Int,
        val rejected: Int,
    ) {
        fun summary(): String = 
            "Lifecycle: $total tracked | " +
            "funnel: discovered→$eligible eligible→$candidates candidates→$fdgApproved approved→$executed executed | " +
            "blocked=$fdgBlocked filtered=$filtered rejected=$rejected"
    }
    
    private fun pruneOldLifecycles() {
        if (lifecycles.size > MAX_TRACKED) {
            // Remove oldest completed lifecycles
            val completed = lifecycles.entries
                .filter { it.value.endTime != null }
                .sortedBy { it.value.startTime }
                .take(lifecycles.size - MAX_TRACKED + 100)
            
            completed.forEach { lifecycles.remove(it.key) }
        }
    }
    
    /**
     * Clear all tracking (for testing)
     */
    fun clear() {
        lifecycles.clear()
    }
}
