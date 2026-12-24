package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.6430 §N — PAPER ACCOUNT LEDGER (capital conservation).
 *
 * OPERATOR (V5.0.6424 spec §N):
 *   'Create ONE authoritative PaperAccountLedger. Invariant:
 *      equitySol = cashSol + marketValueOfOpenPositions
 *    and independently:
 *      equitySol ≈ startingCashSol + realizedPnlSol + unrealizedPnlSol - feesSol
 *    No paper BUY may create capital from nowhere.'
 *
 * DESIGN
 * ──────
 * Additive to the existing paperWalletSol counter. This ledger tracks
 * every mutation with pico-precision atomics and exposes a periodic
 * invariant check the reconciler can call. When invariant fails the
 * ledger emits a forensic event; it does NOT halt trading (per operator:
 * "do not disable trading. do not block execution because historical
 * accounting is dirty"). Instead the reconciler flag freezes the
 * Runner tier lifts via RunnerAutoCompound6422.setLedgerHealthy(false).
 *
 * Every mutation is journaled in-memory as (opId, side, qty, priceUsd,
 * solDelta) so the invariant check can prove or disprove capital
 * conservation without hitting SQLite.
 */
object PaperAccountLedger6430 {

    // V5.0.9545 — a Boolean erased the only fact needed to diagnose a
    // post-position ledger refusal. Keep the exact attempt-keyed refusal until
    // the canonical bridge consumes it; no economics or acceptance behavior is
    // changed by this evidence channel.
    private val sellAtomicRefusal9545 = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun rejectSellAtomic9545(attemptKey: String, reason: String): Boolean {
        if (attemptKey.isNotBlank()) sellAtomicRefusal9545[attemptKey] = reason
        try { PipelineHealthCollector.labelInc("PAPER_SELL_LEDGER_EXACT_REFUSAL_9545_${reason.take(64)}") } catch (_: Throwable) {}
        return false
    }

    fun consumeSellAtomicRefusal9545(attemptKey: String): String =
        if (attemptKey.isBlank()) "UNKEYED" else sellAtomicRefusal9545.remove(attemptKey) ?: "UNRECORDED"

    data class LedgerSnapshot6643(
        val startingCashSol: Double,
        val cashSol: Double,
        val reservedCashSol: Double,
        val openCostBasisSol: Double,
        val realizedPnlSol: Double,
        val feesSol: Double,
        val operationCount: Long,
        val capturedAtMs: Long,
        // V5.0.7294 — paper treasury sub-account (owned, not tradeable).
        val treasurySol: Double = 0.0,
    )

    private const val PICO_UNIT: Long = 1_000_000_000L  // 9 dp

    private fun toPico(sol: Double): Long =
        if (!sol.isFinite()) 0L else (sol * PICO_UNIT).toLong()

    private fun fromPico(p: Long): Double = p.toDouble() / PICO_UNIT

    private val startingCashPico = AtomicLong(0L)
    private val cashPico = AtomicLong(0L)
    private val reservedCashPico = AtomicLong(0L)
    private val openCostBasisPico = AtomicLong(0L)
    private val realizedPnlPico = AtomicLong(0L)
    private val feesPico = AtomicLong(0L)
    // V5.0.7294 §THE PAPER TREASURY IS MONEY, NOT A COUNTER.
    //
    // TreasuryManager moved 25% of meme profit and 100% of treasury-lane
    // profit into `treasurySol` without taking it out of paper cash, so the
    // same SOL was counted in trading cash AND in the treasury; its back-fund
    // decremented the treasury and credited nothing (the 6475 callback is
    // projection-only). This bucket makes both movements real:
    //   startingCash + realized − fees == cash + reserved + openCost + treasury
    // Treasury SOL is owned (it is in equity) and is not tradeable (it is not
    // in cash), which is exactly what "build the treasury" means.
    private val treasuryPico = AtomicLong(0L)
    private val opCount = AtomicLong(0L)
    // Process-local and never reset/restored: an old replay cannot survive a
    // wallet reset or a concurrent economic mutation (including an ABA).
    private val mutationRevision8674 = AtomicLong(0L)
    private fun recordMutation8674() {
        opCount.incrementAndGet()
        mutationRevision8674.incrementAndGet()
    }

    data class JournalReconcileToken8674(
        val ledgerRevision: Long,
        val journalRevision: Long,
        val positionRevision: Long,
    )

    @Synchronized
    fun captureJournalReconcileToken8674(): JournalReconcileToken8674 = JournalReconcileToken8674(
        mutationRevision8674.get(),
        com.lifecyclebot.engine.TradeHistoryStore.journalRevision7343(),
        CanonicalPositionAuthority6441.mutationCount7387(),
    )
    // A rollback-capable meme BUY has no final receipt yet. Keep its debit
    // visible to reconciliation until it is compensated or handed to that receipt.
    private data class PendingBuy9065(val cost: Double, val fee: Double)
    private val pendingBuys9065 = mutableMapOf<String, PendingBuy9065>()

    @Synchronized
    fun hasPendingBuy9065(): Boolean = pendingBuys9065.isNotEmpty()

    @Synchronized
    fun onBuyPending9065(costSol: Double, feeSol: Double, attemptKey: String): Boolean {
        if (attemptKey.isBlank() || pendingBuys9065.containsKey(attemptKey) ||
            PaperEconomicAtomicCommit6632.hasLedgerStamp7407(attemptKey)) return false
        if (!costSol.isFinite() || costSol <= 0.0 || !feeSol.isFinite() || feeSol < 0.0) return false
        if (!onBuy(costSol, feeSol)) return false
        pendingBuys9065[attemptKey] = PendingBuy9065(costSol, feeSol)
        return true
    }

    @Synchronized
    fun finishPendingBuy9065(attemptKey: String): Boolean {
        if (!PaperEconomicAtomicCommit6632.hasLedgerStamp7407(attemptKey)) return false
        if (pendingBuys9065.remove(attemptKey) == null) return false
        // A replay captured during the provisional phase must not become valid
        // merely because the final receipt has since reached both stores.
        mutationRevision8674.incrementAndGet()
        SettlementWake9472.paper.settled()
        return true
    }

    @Synchronized
    fun rollbackPendingBuy9065(attemptKey: String, reason: String): Boolean {
        val pending = pendingBuys9065[attemptKey] ?: return false
        if (!rollbackBuy(pending.cost, pending.fee, reason)) return false
        pendingBuys9065.remove(attemptKey)
        SettlementWake9472.paper.settled()
        return true
    }

    @Volatile private var prefs6487: SharedPreferences? = null
    private const val PREFS_6487 = "paper_account_ledger_6487"
    private const val STATE_6487 = "canonical_state"

    @Synchronized
    fun initPersistent6487(context: Context, startingCashSol: Double): Boolean {
        prefs6487 = context.applicationContext.getSharedPreferences(PREFS_6487, Context.MODE_PRIVATE)
        val raw = prefs6487?.getString(STATE_6487, null) ?: run {
            initialize(startingCashSol)
            return false
        }
        return try {
            val o = JSONObject(raw)
            val start = o.getString("start").toLong()
            val cash = o.getString("cash").toLong()
            val reserved = o.getString("reserved").toLong()
            val open = o.getString("open").toLong()
            val realized = o.getString("realized").toLong()
            val fees = o.getString("fees").toLong()
            val treasury = o.optString("treasury", "0").toLongOrNull() ?: 0L
            val delta = (start + realized - fees) - (cash + reserved + open + treasury)
            require(cash >= 0L && reserved >= 0L && open >= 0L && fees >= 0L && treasury >= 0L && kotlin.math.abs(delta) <= 1_000_000L)
            startingCashPico.set(start); cashPico.set(cash); reservedCashPico.set(reserved)
            openCostBasisPico.set(open); realizedPnlPico.set(realized); feesPico.set(fees)
            treasuryPico.set(treasury)
            opCount.set(o.optLong("ops", 0L))
            mutationRevision8674.incrementAndGet()
            try { PipelineHealthCollector.labelInc("PAPER_LEDGER_AUTHORITY_RESTORED_6487") } catch (_: Throwable) {}
            // V5.0.6616 §STARTUP_ORDER — journal replay complete;
            //   publish the authoritative snapshot at rev 0 so UI
            //   attaches to a real balance the first frame instead of
            //   showing 0.0 SOL until the first mutation.
            try { JournalEconomicAuthority6616.forcePublish("TRADE_JOURNAL_REPLAY_RESTORE_6487") } catch (_: Throwable) {}
            true
        } catch (t: Throwable) {
            initialize(startingCashSol)
            try { ForensicLogger.lifecycle("PAPER_LEDGER_AUTHORITY_RESTORE_REJECTED_6487", "reason=${t.message?.take(100)}") } catch (_: Throwable) {}
            false
        }
    }

    @Synchronized
    fun persistCurrent6487() {
        val prefs = prefs6487 ?: return
        val o = JSONObject()
            .put("start", startingCashPico.get().toString())
            .put("cash", cashPico.get().toString())
            .put("reserved", reservedCashPico.get().toString())
            .put("open", openCostBasisPico.get().toString())
            .put("realized", realizedPnlPico.get().toString())
            .put("fees", feesPico.get().toString())
            .put("treasury", treasuryPico.get().toString())
            .put("ops", opCount.get())
        prefs.edit().putString(STATE_6487, o.toString()).apply()
    }

    fun hasPersistentState6487(): Boolean = prefs6487?.contains(STATE_6487) == true
    fun isAuthorityInitialized6489(): Boolean = startingCashPico.get() > 0L

    /** One lock, one instant: readers cannot combine fields across a mutation. */
    @Synchronized
    fun snapshotAtomic6643(): LedgerSnapshot6643 = LedgerSnapshot6643(
        startingCashSol = fromPico(startingCashPico.get()),
        cashSol = fromPico(cashPico.get()),
        reservedCashSol = fromPico(reservedCashPico.get()),
        openCostBasisSol = fromPico(openCostBasisPico.get()),
        realizedPnlSol = fromPico(realizedPnlPico.get()),
        feesSol = fromPico(feesPico.get()),
        operationCount = opCount.get(),
        capturedAtMs = System.currentTimeMillis(),
        treasurySol = fromPico(treasuryPico.get()),
    )

    /**
     * V5.0.7354 — cash + open cost WITHOUT the ledger monitor, for callers that
     * may run under the journal lock (the per-row accounting validator). Every
     * @Synchronized mutation historically replayed the journal while holding
     * this monitor; 8793/8794 moved all economic publication to the coalesced
     * worker to keep the journal and ledger locks independent. Two atomic reads
     * can straddle one mutation;
     * sizing ceilings tolerate that, the capital invariant still uses
     * [snapshotAtomic6643].
     */
    fun equitySolNoLock7354(): Double =
        fromPico(cashPico.get()) + fromPico(openCostBasisPico.get())

    @Synchronized
    fun initialize(startingCashSol: Double) {
        val p = toPico(startingCashSol.coerceAtLeast(0.0))
        startingCashPico.set(p)
        cashPico.set(p)
        reservedCashPico.set(0L)
        openCostBasisPico.set(0L)
        realizedPnlPico.set(0L)
        feesPico.set(0L)
        treasuryPico.set(0L)
        opCount.set(0L)
        pendingBuys9065.clear()
        mutationRevision8674.incrementAndGet()
        // 8794 — never full-journal replay while the initialized ledger lock is
        // held. The revision increments immediately; the snapshot publishes
        // on the same coalesced worker as BUY, SELL and treasury mutations.
        try { JournalEconomicAuthority6616.notifyEconomicMutationAsync8077("INITIALIZE") } catch (_: Throwable) {}
    }

    /**
     * V5.0.6618 §RESET_PAPER_WALLET_CANONICAL (operator directive Feb 2026:
     *   "It's drained all the funds and won't reset the wallet balance").
     *
     * The pre-6618 BehaviorActivity Reset button wrote to the legacy
     * `BotService.status.paperWalletSol` mirror + FluidLearning + a
     * SharedPreferences key — none of which is the canonical authority
     * since V5.0.6577. Result: user hit Reset, saw a toast, but the
     * journal-authoritative PaperAccountLedger6430 kept the drained
     * state and re-published it on the next hero render.
     *
     * This is the single canonical reset entry. It:
     *   1. Purges the durable JSON at STATE_6487 so a subsequent restart
     *      does not resurrect the drained figures.
     *   2. Resets startingCash/cash/reserved/openCost/realizedPnl/fees
     *      to a fresh startingCashSol atomically under the ledger lock.
     *   3. Notifies JournalEconomicAuthority6616 so all three heroes
     *      (Meme / Markets / Crypto Universe) render the reset value
     *      on their next tick.
     *   4. Emits PAPER_WALLET_RESET_6618 forensic + counter so the
     *      operator sees the causal reset event in log dumps.
     *
     * The caller (BehaviorActivity) is responsible for also purging
     * canonical positions / fill lots if it wants an absolute clean
     * slate; this method is deliberately scoped to cash/economics.
     */
    @Synchronized
    fun resetToFreshBalance6618(startingCashSol: Double, reason: String) {
        val p = toPico(startingCashSol.coerceAtLeast(0.0))
        // Purge durable state so restart cannot resurrect the drained
        // figures.
        try {
            prefs6487?.edit()?.remove(STATE_6487)?.apply()
        } catch (_: Throwable) {}
        startingCashPico.set(p)
        cashPico.set(p)
        reservedCashPico.set(0L)
        openCostBasisPico.set(0L)
        realizedPnlPico.set(0L)
        feesPico.set(0L)
        treasuryPico.set(0L)
        opCount.set(0L)
        pendingBuys9065.clear()
        mutationRevision8674.incrementAndGet()
        // Persist the fresh state immediately so any process restart in
        // the next second still sees the reset value.
        persistCurrent6487()
        try {
            ForensicLogger.lifecycle(
                "PAPER_WALLET_RESET_6618",
                "startingSol=${"%.4f".format(startingCashSol)} reason=${reason.take(80)}",
            )
            PipelineHealthCollector.labelInc("PAPER_WALLET_RESET_6618")
        } catch (_: Throwable) {}
        // The reset is already durable. Schedule its journal projection without
        // blocking the reset handler/hero readers on the ledger monitor.
        try { JournalEconomicAuthority6616.notifyEconomicMutationAsync8077("RESET_6618") } catch (_: Throwable) {}
    }

    fun canAffordBuy(costSol: Double, feeSol: Double = 0.0): Boolean {
        if (!costSol.isFinite() || costSol <= 0.0) return false
        return cashSol() >= (costSol + feeSol.coerceAtLeast(0.0))
    }

    /** Paper BUY: debit cash, add to open cost basis. Default=no leverage. */
    @Synchronized
    fun onBuy(costSol: Double, feeSol: Double = 0.0): Boolean {
        return onBuyAtomic6632(costSol, feeSol, mint = "", attemptKey = "")
    }

    /**
     * V5.0.6737 §PROVENANCE_MUTATION_BOUNDARY — the single authoritative
     * paper-ledger mutation entry point that accepts a provenance origin.
     * REPLAY_SHADOW is HARD-refused (Pillar 1). REPLAY_RESTORE is allowed
     * so real event replay after restart rebuilds actual positions with
     * their original owner lane and mode. Legacy callers keep calling the
     * blank-origin `onBuy` above and continue to be treated as GENUINE_PAPER.
     */
    @Synchronized
    fun onBuyProvenanced6737(
        costSol: Double,
        feeSol: Double,
        origin: ProvenanceAuthority6737.Origin,
        callSite: String,
    ): Boolean {
        val v = ProvenanceAuthority6737.guardMutation(origin, callSite)
        if (!v.allow) return false
        return onBuyAtomic6632(costSol, feeSol, mint = "", attemptKey = "")
    }

    /**
     * V5.0.6632 §P0-A — attempt-keyed BUY. Wired to
     * PaperEconomicAtomicCommit6632 so every ledger mutation is
     * witnessed against the paired journal write. Legacy callers
     * pass "" and degrade to signature-derived keying.
     */
    @Synchronized
    fun onBuyAtomic6632(costSol: Double, feeSol: Double, mint: String, attemptKey: String): Boolean {
        if (!costSol.isFinite() || costSol <= 0.0) return false
        val total = costSol + feeSol.coerceAtLeast(0.0)
        if (!canAffordBuy(costSol, feeSol)) {
            try {
                ForensicLogger.lifecycle("PAPER_LEDGER_BUY_REJECTED_NO_CASH_6448", "cash=${"%.6f".format(cashSol())} needed=${"%.6f".format(total)}")
                PipelineHealthCollector.labelInc("PAPER_LEDGER_BUY_REJECTED_NO_CASH_6448")
            } catch (_: Throwable) {}
            return false
        }
        val k6632 = attemptKey.ifBlank {
            PaperEconomicAtomicCommit6632.keyFromMintSide(
                mint = mint,
                side = PaperEconomicAtomicCommit6632.Side.BUY,
                sigBucket = "%.6f_%.6f".format(costSol, feeSol.coerceAtLeast(0.0)),
            )
        }
        if (k6632.isNotBlank()) {
            val v = PaperEconomicAtomicCommit6632.stampLedger(
                key = k6632, mint = mint,
                side = PaperEconomicAtomicCommit6632.Side.BUY,
                callSite = "PaperAccountLedger6430.onBuy",
            )
            if (v == PaperEconomicAtomicCommit6632.Verdict.DUPLICATE_IGNORED) {
                try { PipelineHealthCollector.labelInc("PAPER_LEDGER_BUY_ATOMIC_DUP_SKIPPED_6632") } catch (_: Throwable) {}
                return false
            }
        }
        cashPico.addAndGet(-toPico(total))
        openCostBasisPico.addAndGet(toPico(costSol))
        feesPico.addAndGet(toPico(feeSol.coerceAtLeast(0.0)))
        recordMutation8674()
        persistCurrent6487()
        // V5.0.6616 §JOURNAL_BALANCE_HERO_SINGLE_AUTHORITY_REPAIR —
        //   Every ledger mutation increments the monotonic
        //   journalEconomicRevision so the hero surfaces observe one
        //   causal chain. See JournalEconomicAuthority6616 for doctrine.
        // Canonical keyed transactions publish from
        // PaperEconomicAtomicCommit6632 only after the durable journal side is
        // stamped. Publishing here exposes a half-commit to hero/forensic
        // readers. Preserve immediate notification only for unkeyed legacy
        // callers which have no paired atomic-commit callback.
        if (attemptKey.isBlank()) try { JournalEconomicAuthority6616.notifyEconomicMutationAsync8077("BUY") } catch (_: Throwable) {}   // V5.0.8559 — never a full journal replay inside the ledger lock (main-thread readers wait on it: Runtime Smoke ANR 8552-8558)
        return true
    }

    /** V5.0.6485 — compensating rollback for an uncommitted paper BUY. */
    @Synchronized
    fun rollbackBuy(costSol: Double, feeSol: Double = 0.0, reason: String): Boolean {
        if (!costSol.isFinite() || costSol <= 0.0) return false
        val fee = feeSol.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0
        if (openCostBasisSol() + 1e-9 < costSol || feesSol() + 1e-9 < fee) return false
        cashPico.addAndGet(toPico(costSol + fee))
        openCostBasisPico.addAndGet(-toPico(costSol))
        feesPico.addAndGet(-toPico(fee))
        recordMutation8674()
        persistCurrent6487()
        try { ForensicLogger.lifecycle("PAPER_BUY_ROLLED_BACK_6485", "cost=$costSol fee=$fee reason=${reason.take(100)}") } catch (_: Throwable) {}
        // 8794 — rollback remains journal-visible but its replay is off-lock.
        try { JournalEconomicAuthority6616.notifyEconomicMutationAsync8077("ROLLBACK_BUY") } catch (_: Throwable) {}
        return true
    }

    @Synchronized
    fun repairCashFromDisplayed6448(displayedCashSol: Double, source: String): Boolean {
        if (!displayedCashSol.isFinite() || displayedCashSol < 0.0) return false
        val before = cashSol()
        if (before >= 0.0) return false
        cashPico.set(toPico(displayedCashSol))
        recordMutation8674()
        persistCurrent6487()
        try {
            ForensicLogger.lifecycle("PAPER_LEDGER_CASH_REPAIRED_FROM_DISPLAYED_6448", "source=$source before=${"%.6f".format(before)} after=${"%.6f".format(displayedCashSol)} openCost=${"%.6f".format(openCostBasisSol())}")
            PipelineHealthCollector.labelInc("PAPER_LEDGER_CASH_REPAIRED_FROM_DISPLAYED_6448")
        } catch (_: Throwable) {}
        return true
    }

    /**
     * Paper SELL: credit cash by NET proceeds (gross − sellFee), subtract
     * costBasisSold from openCostBasis, accumulate realized PnL as
     * GROSS pnl (gross − costBasis) — NOT net of fee. Fees are tracked
     * separately in feesPico for the invariant.
     *
     * V5.0.6452 §P0-#1 FEE DOUBLE-COUNT REPAIR.
     * ─────────────────────────────────────────
     * Prior bug (pre-6452):
     *   cashPico  += G                    // ← missed −f_s
     *   realizedPnlPico += (G − C − f_s)  // ← net (already subtracts fee)
     *   feesPico  += f_s
     * Invariant `S + realized − fees == cash + openCost` then broke by
     * −2·f_s per sell. Operator dump showed conservation delta = −0.319 SOL
     * exactly matching cumulative sell fees.
     *
     * Correct model (real DEX + double-entry consistent):
     *   cashPico  += (G − f_s)   // cash credit is net of the sell fee
     *   realizedPnlPico += (G − C) // GROSS pnl; fees are separate line
     *   feesPico  += f_s
     * Now algebra holds: S + (G−C) − (f_b+f_s) = (S − C − f_b + G − f_s).
     * Consumers wanting NET pnl compute realizedPnlSol() − feesSol().
     */
    /** V5.0.6475 — explicit orphan purge accounting. Never use this as a
     * balance reset; it only releases cost belonging to a position that a
     * canonical quarantine/close path has already proven dead. */
    @Synchronized
    fun onPositionPurged(costBasisSol: Double, source: String = "unknown"): Boolean {
        if (!costBasisSol.isFinite() || costBasisSol <= 0.0) return false
        val before = openCostBasisSol()
        val release = costBasisSol.coerceAtMost(before)
        if (release <= 0.0) return false
        openCostBasisPico.addAndGet(-toPico(release))
        recordMutation8674()
        persistCurrent6487()
        try {
            ForensicLogger.lifecycle("PAPER_ORPHAN_COST_RELEASED_6475", "source=$source released=$release before=$before after=${openCostBasisSol()}")
            PipelineHealthCollector.labelInc("PAPER_ORPHAN_COST_RELEASED_6475")
        } catch (_: Throwable) {}
        // 8794 — orphan-cost release refreshes equity/openMV off-lock.
        try { JournalEconomicAuthority6616.notifyEconomicMutationAsync8077("PURGE") } catch (_: Throwable) {}
        return true
    }

    // ── V5.0.8924 §STRANDED_BASIS — owner, 22 Nov 00:39: "do all 5 now" (bug 12, the paper ledger mismatch). A terminal sale
    //    the quarantine refuses moves nothing (no phantom credit, 6502), so its basis stays in openCost; the canonical position
    //    then goes terminal (QUARANTINED / CLOSED) and the journal books the residual as the loss it is, while the ledger keeps
    //    it open forever (21 Nov 23:11: openCost=0.0064 against a replay of 0, paperReplay openCostΔ=-0.0064). Each refused
    //    terminal sale is now remembered with its position and basis; once that position is terminal in the canonical store and
    //    the refused basis is EXACTLY what the ledger holds open (|openCost − Σ refused| ≤ 1e-6, no receipt unpaired), the basis
    //    is written off as a realised loss: openCost and realised move together, so starting + realised − fees == cash +
    //    openCost still holds and no proceeds are credited. Any other shape is reported, never written off (no guessed lot). ──
    private class Refused8924(val mint: String, val basisSol: Double, val why: String, val atMs: Long)
    private val refused8924 = java.util.concurrent.ConcurrentHashMap<String, Refused8924>()
    private val writtenOffPico8924 = AtomicLong(0L)
    private val writeOffs8924 = AtomicLong(0L)
    @Volatile private var lastSweep8924 = "-"
    private const val MAX_REFUSED_8924 = 64

    /** V5.0.8924 — the canonical bridge: a terminal sale of [positionId] refused for [why] with [basisSol] left open. */
    fun noteRefusedTerminal8924(positionId: String, mint: String, basisSol: Double, why: String) {
        if (positionId.isBlank() || !basisSol.isFinite() || basisSol <= 0.0) return
        if (refused8924.size >= MAX_REFUSED_8924 && !refused8924.containsKey(positionId)) return
        refused8924[positionId] = Refused8924(mint, basisSol, why, System.currentTimeMillis())
    }

    /** Pure (V5.0.8924): may [refusedTerminalBasis] (refused terminal sales of terminal positions) be written off an [openCost]? */
    internal fun strandedWriteOff8924(openCost: Double, refusedTerminalBasis: List<Double>, unpaired: Boolean): Double? {
        if (unpaired || !openCost.isFinite() || refusedTerminalBasis.isEmpty() || refusedTerminalBasis.any { !it.isFinite() || it <= 0.0 }) return null
        val sum = refusedTerminalBasis.sum()
        return if (kotlin.math.abs(openCost - sum) <= 1e-6) sum else null
    }

    private val sweepExec8926: java.util.concurrent.ThreadPoolExecutor by lazy {
        java.util.concurrent.ThreadPoolExecutor(1, 1, 30L, java.util.concurrent.TimeUnit.SECONDS, java.util.concurrent.ArrayBlockingQueue<Runnable>(1),
            { r -> Thread(r, "stranded-8924").apply { isDaemon = true } }, java.util.concurrent.ThreadPoolExecutor.DiscardPolicy()).also { com.lifecyclebot.util.IdleThreads9728.release(it) }
    }

    /**
     * V5.0.8926 — the sweep runs on its own thread, never on its caller's: the economic publish (JournalEconomicAuthority6616)
     * and the canonical bridge called it inline, which took the ledger monitor from inside their own work (a lock-order
     * hazard). With nothing refused it returns at once without touching the monitor.
     */
    fun requestSweep8926() {
        if (refused8924.isEmpty()) return
        try { sweepExec8926.execute { try { sweepStranded8924() } catch (_: Throwable) {} } } catch (_: Throwable) {}
    }

    /** V5.0.8924 — write the stranded basis off when it is exactly attributed (see §STRANDED_BASIS); else only report. */
    @Synchronized
    internal fun sweepStranded8924(): Boolean {
        if (refused8924.isEmpty()) return false
        val terminal = refused8924.entries.filter { (id, _) ->
            val p = try { CanonicalPositionAuthority6441.getPosition(id) } catch (_: Throwable) { null }
            p == null || p.lifecycle == CanonicalPositionAuthority6441.Lifecycle.QUARANTINED || p.lifecycle == CanonicalPositionAuthority6441.Lifecycle.CLOSED
        }
        val open = openCostBasisSol()
        val unpaired = try { PaperEconomicAtomicCommit6632.hasUnpaired8674() } catch (_: Throwable) { true }
        val off = strandedWriteOff8924(open, terminal.map { it.value.basisSol }, unpaired)
        lastSweep8924 = "refused=${refused8924.size} terminal=${terminal.size} basis=${"%.6f".format(terminal.sumOf { it.value.basisSol })} openCost=${"%.6f".format(open)} " +
            (if (off != null) "WROTE_OFF" else if (unpaired) "WAIT_UNPAIRED" else "UNATTRIBUTED_KEPT")
        if (off == null) return false
        openCostBasisPico.addAndGet(-toPico(off))
        realizedPnlPico.addAndGet(-toPico(off))
        writtenOffPico8924.addAndGet(toPico(off))
        writeOffs8924.incrementAndGet()
        for (e in terminal) refused8924.remove(e.key)
        recordMutation8674()
        persistCurrent6487()
        try {
            ForensicLogger.lifecycle("PAPER_LEDGER_STRANDED_BASIS_WRITTEN_OFF_8924",
                "positions=${terminal.joinToString(",") { "${it.key.takeLast(24)}:${it.value.why}" }.take(300)} basis=${"%.6f".format(off)} action=openCost_and_realized_together_no_proceeds")
            PipelineHealthCollector.labelInc("PAPER_LEDGER_STRANDED_BASIS_WRITTEN_OFF_8924")
        } catch (_: Throwable) {}
        try { JournalEconomicAuthority6616.notifyEconomicMutationAsync8077("STRANDED_8924") } catch (_: Throwable) {}
        return true
    }

    fun strandedLine8924(): String =
        "stranded8924[writeOffs=${writeOffs8924.get()} writtenOff=${"%.6f".format(fromPico(writtenOffPico8924.get()))} last{$lastSweep8924} " +
            "rule=a refused terminal sale's basis is written off as a loss once its position is terminal and it is exactly the open cost]"

    @Synchronized
    /**
     * V5.0.8576 — the ledger's own economic refusal of a sale (not the mint quarantine), readable BEFORE any store moves.
     * The canonical bridge cut the position, stamped POSITION, and only then let the ledger refuse: the event stayed
     * pos=true led=false forever (8572 smoke, QUANTITY_DELTA). Same rules as [onSellAtomic6632]; null = the ledger will apply.
     */
    fun economicRefusal8576(grossProceedsSol: Double, costBasisSoldSol: Double, feeSol: Double): String? {
        if (!grossProceedsSol.isFinite() || !costBasisSoldSol.isFinite()) return "NON_FINITE"
        val basis = costBasisSoldSol.coerceAtLeast(0.0)
        val gross = grossProceedsSol.coerceAtLeast(0.0)
        if (!PartialSellUnitTypes6461.solPlausible8576(basis)) return "BASIS_IMPLAUSIBLE"
        if (!PartialSellUnitTypes6461.solPlausible8576(gross, PartialSellUnitTypes6461.proceedsCeiling8576(basis))) return "PROCEEDS_IMPLAUSIBLE"
        if (!canApplySell6486(basis)) return "BASIS_EXCEEDS_OPEN"
        val fee = if (feeSol.isFinite()) feeSol.coerceAtLeast(0.0) else 0.0
        if (gross + 1e-9 < fee) return "FEE_EXCEEDS_GROSS"
        return null
    }

    /**
     * V5.0.8585 — the ledger's quarantine refusal, the ONE rule [onSellAtomic6632] applies and the canonical bridge reads
     * before it cuts a position. 8576 left it out of the pre-check, so a sale on a quarantined mint cut the position, stamped
     * POSITION, and only then had its cash refused: the receipt stayed pos=true led=false (8581 smoke, paper_full SELL).
     * A canonical sale names its [positionId]: the learning quarantine binds THAT position, never a later position on the
     * same mint (a learning exclusion of an earlier trade is not a reason to refuse this trade's proceeds). A legacy caller
     * without a position id keeps the mint-wide rule. The quantity-invariant quarantine stays mint-wide.
     */
    fun quarantineRefusal8585(mint: String, positionId: String, enforce: Boolean): String? {
        if (mint.isBlank() || !enforce) return null
        if (try { QuantityInvariantAuthority6500.isQuarantined(mint) } catch (_: Throwable) { false }) return "QUARANTINED_INVARIANT"
        val historical = try {
            if (positionId.isNotBlank()) LearningQuarantineGate6470.isQuarantined(positionId = positionId, mint = null)
            else LearningQuarantineGate6470.isQuarantined(positionId = null, mint = mint)
        } catch (_: Throwable) { false }
        return if (historical) "QUARANTINED_HISTORICAL" else null
    }

    /** V5.0.8585 — every refusal [onSellAtomic6632] can make for this sale, before any store moves; null = it will apply. */
    fun sellRefusal8585(grossProceedsSol: Double, costBasisSoldSol: Double, feeSol: Double, mint: String,
                        positionId: String, enforceSolanaMintQuarantine: Boolean): String? =
        economicRefusal8576(grossProceedsSol, costBasisSoldSol, feeSol)
            ?: quarantineRefusal8585(mint, positionId, enforceSolanaMintQuarantine)

    fun canApplySell6486(costBasisSoldSol: Double): Boolean =
        costBasisSoldSol.isFinite() && costBasisSoldSol >= 0.0 &&
            openCostBasisSol() + 1e-9 >= costBasisSoldSol

    @Synchronized
    fun onSell(grossProceedsSol: Double, costBasisSoldSol: Double, feeSol: Double = 0.0, mint: String = ""): Boolean {
        return onSellAtomic6632(grossProceedsSol, costBasisSoldSol, feeSol, mint, attemptKey = "")
    }

    /**
     * V5.0.6737 §PROVENANCE_MUTATION_BOUNDARY — provenance-aware SELL.
     * REPLAY_SHADOW is HARD-refused; the ledger cannot record a shadow
     * exit. REPLAY_RESTORE is allowed so genuine event replay preserves
     * verified fills.
     */
    @Synchronized
    fun onSellProvenanced6737(
        grossProceedsSol: Double,
        costBasisSoldSol: Double,
        feeSol: Double,
        mint: String,
        origin: ProvenanceAuthority6737.Origin,
        callSite: String,
    ): Boolean {
        val v = ProvenanceAuthority6737.guardMutation(origin, callSite)
        if (!v.allow) return false
        return onSellAtomic6632(grossProceedsSol, costBasisSoldSol, feeSol, mint, attemptKey = "")
    }

    /**
     * V5.0.6632 §P0-A — attempt-keyed SELL. Wired to
     * PaperEconomicAtomicCommit6632 so every terminal or partial
     * sell that mutates the ledger is witnessed against the paired
     * journal write. Legacy callers pass attemptKey="" and degrade
     * to signature-derived keying (mint|SIDE|sigBucket).
     */
    @Synchronized
    fun onSellAtomic6632(
        grossProceedsSol: Double,
        costBasisSoldSol: Double,
        feeSol: Double,
        mint: String,
        attemptKey: String,
        side: PaperEconomicAtomicCommit6632.Side = PaperEconomicAtomicCommit6632.Side.SELL,
        enforceSolanaMintQuarantine: Boolean = true,
        positionId8585: String = "",
    ): Boolean {
        if (!grossProceedsSol.isFinite() || !costBasisSoldSol.isFinite())
            return rejectSellAtomic9545(attemptKey, "NONFINITE_GROSS_OR_BASIS")
        // V5.0.6502 §1 — LEDGER QUARANTINE REJECT. Positions whose qty
        // invariant was violated (compassSOL-class phantom) or whose
        // mint is in the historical economic quarantine MUST NOT
        // credit realized PnL or mutate cash. The startup sweep +
        // catastrophic-close paths still release occupancy via
        // Executor.requestSell but the LEDGER now refuses the phantom
        // credit. Kills the +38.12 SOL phantom the operator saw on the
        // 6501 dump when 752 quarantined rows were being credited.
        // V5.0.8585 — one quarantine rule, shared with the canonical bridge's pre-check ([quarantineRefusal8585]).
        quarantineRefusal8585(mint, positionId8585, enforceSolanaMintQuarantine)?.let { why ->
            val invariantBroken = why == "QUARANTINED_INVARIANT"
            val historicalQuarantined = why == "QUARANTINED_HISTORICAL"
            run {
                try {
                    com.lifecyclebot.engine.ForensicLogger.lifecycle(
                        "LEDGER_REJECTED_QUARANTINED_CLOSE_6502",
                        "mint=${mint.take(10)} invariantBroken=$invariantBroken historicalQuarantined=$historicalQuarantined gross=${"%.6f".format(grossProceedsSol)} basis=${"%.6f".format(costBasisSoldSol)} action=refuse_cash_and_realized_mutation",
                    )
                    PipelineHealthCollector.labelInc("LEDGER_REJECTED_QUARANTINED_CLOSE_6502")
                } catch (_: Throwable) {}
                return rejectSellAtomic9545(attemptKey, why)
            }
        }
        // V5.0.8585 — the economic refusal is the same function the canonical bridge pre-checks with (no second copy).
        economicRefusal8576(grossProceedsSol, costBasisSoldSol, feeSol)?.let { why ->
            try { PipelineHealthCollector.labelInc("PAPER_SELL_LEDGER_REFUSED_8585_$why") } catch (_: Throwable) {}
            return rejectSellAtomic9545(attemptKey, "ECONOMIC_$why")
        }
        val fee = if (feeSol.isFinite()) feeSol.coerceAtLeast(0.0) else 0.0
        // V5.0.6461 §P0-#1 FI4FAM FIREWALL — catch percent-into-SOL leaks
        // (30 SOL = 60x max entry; anything larger is a unit-mix bug).
        val gross = com.lifecyclebot.engine.truth.PartialSellUnitTypes6461
            .assertSolPlausible(grossProceedsSol.coerceAtLeast(0.0), "PaperAccountLedger6430.onSell.gross",
                PartialSellUnitTypes6461.proceedsCeiling8576(costBasisSoldSol))   // V5.0.8576 — scaled to the slice, not 30 SOL
        val basis = com.lifecyclebot.engine.truth.PartialSellUnitTypes6461
            .assertSolPlausible(costBasisSoldSol.coerceAtLeast(0.0), "PaperAccountLedger6430.onSell.basis")
        if (!canApplySell6486(basis) || gross + 1e-9 < fee) {
            try { PipelineHealthCollector.labelInc("PAPER_SELL_LEDGER_REJECTED_6486") } catch (_: Throwable) {}
            return rejectSellAtomic9545(attemptKey, "BASIS_OR_FEE_REFUSED")
        }
        // V5.0.6632 §P0-A — atomic-commit witness. Stamp the LEDGER
        // side under an attempt-keyed idempotency slot. A duplicate
        // stamp means this exact terminalFillIndex (or gross/basis
        // signature for legacy callers) has already committed on the
        // ledger — MUST NOT mutate again. Journal writer (paper
        // recordTrade) stamps the same key so both sides converge.
        val k6632 = attemptKey.ifBlank {
            PaperEconomicAtomicCommit6632.keyFromMintSide(
                mint = mint,
                side = side,
                sigBucket = "%.6f_%.6f_%.6f".format(gross, basis, fee),
            )
        }
        if (k6632.isNotBlank()) {
            val v = PaperEconomicAtomicCommit6632.stampLedger(
                key = k6632, mint = mint,
                side = side,
                callSite = "PaperAccountLedger6430.onSell",
            )
            if (v == PaperEconomicAtomicCommit6632.Verdict.DUPLICATE_IGNORED) {
                try { PipelineHealthCollector.labelInc("PAPER_LEDGER_SELL_ATOMIC_DUP_SKIPPED_6632") } catch (_: Throwable) {}
                return rejectSellAtomic9545(attemptKey, "ATOMIC_LEDGER_DUPLICATE")
            }
        }
        cashPico.addAndGet(toPico(gross - fee))
        openCostBasisPico.addAndGet(-toPico(basis))
        realizedPnlPico.addAndGet(toPico(gross - basis)) // GROSS pnl
        feesPico.addAndGet(toPico(fee))
        recordMutation8674()
        persistCurrent6487()
        if (attemptKey.isNotBlank()) sellAtomicRefusal9545.remove(attemptKey)
        // V5.0.6616 §JOURNAL_BALANCE_HERO_SINGLE_AUTHORITY_REPAIR —
        //   Sell is the primary mutation that must fan out one causal
        //   chain to every hero surface. Increment revision + republish
        //   snapshot so all three screens observe the same rev at read.
        if (attemptKey.isBlank()) try { JournalEconomicAuthority6616.notifyEconomicMutationAsync8077("SELL") } catch (_: Throwable) {}   // V5.0.8559 — never a full journal replay inside the ledger lock (main-thread readers wait on it: Runtime Smoke ANR 8552-8558)
        return true
    }

    /**
     * V5.0.6475 — atomic canonical replay replacement. This is the only
     * reconciliation repair allowed to replace capital totals: the values
     * must come from a clean typed EconomicEventSchema replay, never UI,
     * journal summaries, or a synthetic wallet reset.
     */
    @Synchronized
    fun migrateLegacyReplayOnce6487(
        startingCashSol: Double,
        cashSol: Double,
        openCostBasisSol: Double,
        realizedPnlSol: Double,
        feesSol: Double,
        source: String,
    ): Boolean {
        if (hasPersistentState6487()) return false
        val values = listOf(startingCashSol, cashSol, openCostBasisSol, realizedPnlSol, feesSol)
        if (values.any { !it.isFinite() } || cashSol < -1e-9 || openCostBasisSol < -1e-9 || feesSol < -1e-9) return false
        val expected = startingCashSol + realizedPnlSol - feesSol
        val actual = cashSol + openCostBasisSol
        if (kotlin.math.abs(expected - actual) > 0.001) {
            try { ForensicLogger.lifecycle("PAPER_REPLAY_REPAIR_REJECTED_6475", "source=$source expected=$expected actual=$actual") } catch (_: Throwable) {}
            return false
        }
        synchronized(this) {
            startingCashPico.set(toPico(startingCashSol))
            cashPico.set(toPico(cashSol))
            reservedCashPico.set(0L)
            openCostBasisPico.set(toPico(openCostBasisSol))
            realizedPnlPico.set(toPico(realizedPnlSol))
            feesPico.set(toPico(feesSol))
            treasuryPico.set(0L)
            recordMutation8674()
        }
        persistCurrent6487()
        try {
            ForensicLogger.lifecycle("PAPER_LEDGER_LEGACY_MIGRATED_6487", "source=$source cash=$cashSol openCost=$openCostBasisSol realized=$realizedPnlSol fees=$feesSol")
            PipelineHealthCollector.labelInc("PAPER_LEDGER_LEGACY_MIGRATED_6487")
        } catch (_: Throwable) {}
        return true
    }

    fun cashSol(): Double = fromPico(cashPico.get())
    fun openCostBasisSol(): Double = fromPico(openCostBasisPico.get())
    fun realizedPnlSol(): Double = fromPico(realizedPnlPico.get())
    fun feesSol(): Double = fromPico(feesPico.get())
    fun startingCashSol(): Double = fromPico(startingCashPico.get())
    fun treasurySol7294(): Double = fromPico(treasuryPico.get())

    /**
     * V5.0.7294 — move SOL from trading cash into the paper treasury. Clamped
     * to available cash; returns the SOL actually moved. Equity is unchanged.
     */
    @Synchronized
    fun moveCashToTreasury7294(sol: Double, reason: String): Double {
        if (!sol.isFinite() || sol <= 0.0) return 0.0
        val p = minOf(toPico(sol), cashPico.get()).coerceAtLeast(0L)
        if (p <= 0L) return 0.0
        cashPico.addAndGet(-p)
        treasuryPico.addAndGet(p)
        recordMutation8674()
        persistCurrent6487()
        try {
            PipelineHealthCollector.labelInc("PAPER_TREASURY_DEPOSIT_7294")
            ForensicLogger.lifecycle(
                "PAPER_TREASURY_DEPOSIT_7294",
                "sol=${"%.6f".format(fromPico(p))} cash=${"%.6f".format(cashSol())} " +
                    "treasury=${"%.6f".format(treasurySol7294())} reason=${reason.take(60)}",
            )
        } catch (_: Throwable) {}
        // V5.0.8793 — do not synchronously replay the entire trade journal
        // while holding this @Synchronized ledger monitor. The mutation and
        // durable paper-state write are already complete; the coalesced,
        // revisioned publisher performs the display replay off-thread.
        try { JournalEconomicAuthority6616.notifyEconomicMutationAsync8077("TREASURY_DEPOSIT_7294") } catch (_: Throwable) {}
        return fromPico(p)
    }

    /**
     * V5.0.7294 — move SOL from the paper treasury back into trading cash
     * (CashGen back-fund, paper withdrawal). Clamped to the treasury.
     */
    @Synchronized
    fun moveTreasuryToCash7294(sol: Double, reason: String): Double {
        if (!sol.isFinite() || sol <= 0.0) return 0.0
        val p = minOf(toPico(sol), treasuryPico.get()).coerceAtLeast(0L)
        if (p <= 0L) return 0.0
        treasuryPico.addAndGet(-p)
        cashPico.addAndGet(p)
        recordMutation8674()
        persistCurrent6487()
        try {
            PipelineHealthCollector.labelInc("PAPER_TREASURY_BACKFUND_7294")
            ForensicLogger.lifecycle(
                "PAPER_TREASURY_BACKFUND_7294",
                "sol=${"%.6f".format(fromPico(p))} cash=${"%.6f".format(cashSol())} " +
                    "treasury=${"%.6f".format(treasurySol7294())} reason=${reason.take(60)}",
            )
        } catch (_: Throwable) {}
        try { JournalEconomicAuthority6616.notifyEconomicMutationAsync8077("TREASURY_BACKFUND_7294") } catch (_: Throwable) {}
        return fromPico(p)
    }

    /**
     * V5.0.6502 §3 — CANONICAL WALLET REBUILD.
     *
     * Called from BotService.startBot AFTER the QuantityInvariantAuthority6500
     * startup sweep has force-closed and quarantined every phantom-qty
     * position. Rebuilds `realizedPnlPico` from scratch by summing the
     * canonical EconomicEventSchema6464 terminal events, dropping any
     * event whose mint is in the quantity-invariant or historical
     * quarantines.
     *
     * This wipes pre-6502 persisted phantoms (the +38.12 SOL the
     * operator saw on the 6501 dump) because the 749 quarantined rows
     * that produced the phantom are filtered out at replay.
     *
     * cash/openCost are NOT rebuilt — those are already atomically
     * maintained by onBuy/onSell and the invariant sweep. Only the
     * historical realized aggregate is regenerated.
     */
    /**
     * V5.0.6508f §OPEN-COST RECONCILIATION.
     *
     * Operator screenshot: starting 10.75 SOL, spent 1.23 SOL on 4 open
     * positions, cash should be 9.52 SOL but headline showed 7.87 SOL
     * equity → ~2.9 SOL missing. Root cause: `openCostBasisPico` is a
     * scalar that accumulates recordBuy (+= cost) / recordSell (-= cost)
     * and can drift from the per-lot truth in
     * `CanonicalPositionAuthority6441.activeMintProjections6490` (e.g.
     * when a sell path failed to decrement the scalar). The 6505 cash
     * rebuild then computes `cash = startingCash + realized − fees −
     * openCost` using the DRIFTED openCost → cash is under-counted by
     * the drift amount.
     *
     * This method is the reconciler: caller passes the projection-derived
     * open cost sum; we overwrite when |Δ| > 0.001 SOL, emit a loud
     * lifecycle line and persist. Non-clamping: economic events remain
     * the source of truth (matches the operator §6 mandate).
     */
    @Synchronized
    fun overrideOpenCostFromProjections6508(projectionOpenCostSol: Double) {
        val prior = fromPico(openCostBasisPico.get())
        // V5.0.8169 — 8168: 18 paper projections (18.25 SOL) replaced the scalar although the account
        // had funded ~12.96 SOL; the identity rebuild then wrote cash=-5.29. Never raise open cost past
        // the capital the account ever had; lowering it (the 6508 drift repair) is unchanged.
        val fundable8169 = AccountingIntegrity8169.fundableOpenCost8169(
            fromPico(startingCashPico.get()), fromPico(realizedPnlPico.get()), fromPico(feesPico.get()), fromPico(treasuryPico.get()),
        )
        val refusal8169 = AccountingIntegrity8169.openCostOverrideRefusal8169(projectionOpenCostSol, prior, fundable8169)
        if (refusal8169 != null) {
            AccountingIntegrity8169.noteCashRefusal8169(refusal8169,
                "projection=${"%.4f".format(projectionOpenCostSol)} prior=${"%.4f".format(prior)} fundable=${"%.4f".format(fundable8169)}")
            try {
                PipelineHealthCollector.labelInc("PAPER_LEDGER_OPEN_COST_OVERRIDE_REFUSED_8169")
                ForensicLogger.lifecycle("PAPER_LEDGER_OPEN_COST_OVERRIDE_REFUSED_8169",
                    "reason=$refusal8169 projection=${"%.6f".format(projectionOpenCostSol)} prior=${"%.6f".format(prior)} " +
                        "fundable=${"%.6f".format(fundable8169)} action=keep_ledger_open_cost")
            } catch (_: Throwable) {}
            return
        }
        val delta = projectionOpenCostSol - prior
        // V5.0.8765 §A_LOT_THAT_LEFT_THE_BOOKS_IS_A_LOSS — code audit (accounting 1): lowering open cost to the projections
        // and then rebuilding cash from the identity (6505) refunded every quarantined or removed position AT COST — a rug
        // that was quarantined became spendable cash. Open cost the projections no longer hold left the books without a
        // sale: it is now written off as realised loss (open cost and realised fall together; cash does not move). Raising
        // open cost (a projection the ledger never funded) is reported, never written.
        if (delta < -0.001) {
            openCostBasisPico.set(toPico(projectionOpenCostSol))
            realizedPnlPico.addAndGet(toPico(delta))
            recordMutation8674()
            persistCurrent6487()
            try { PipelineHealthCollector.labelInc("PAPER_LEDGER_OPEN_COST_WRITTEN_OFF_8765") } catch (_: Throwable) {}
            try {
                ForensicLogger.lifecycle(
                    "PAPER_LEDGER_OPEN_COST_RECONCILED_FROM_PROJECTIONS_6508",
                    "priorOpenCostSol=${"%.6f".format(prior)} " +
                        "projectionOpenCostSol=${"%.6f".format(projectionOpenCostSol)} " +
                        "delta=${"%.6f".format(delta)}",
                )
                PipelineHealthCollector.labelInc("PAPER_LEDGER_OPEN_COST_RECONCILED_FROM_PROJECTIONS_6508")
            } catch (_: Throwable) {}
        } else if (delta > 0.001) {
            try { PipelineHealthCollector.labelInc("PAPER_LEDGER_OPEN_COST_BELOW_PROJECTIONS_REPORTED_8765") } catch (_: Throwable) {}
        } else {
            try { PipelineHealthCollector.labelInc("PAPER_LEDGER_OPEN_COST_MATCHES_PROJECTIONS_6508") } catch (_: Throwable) {}
        }
    }

    /**
     * V5.0.6505 §5 — PAPER CASH RECONSTRUCTION FROM ECONOMIC IDENTITY.
     *
     * Operator mandate: rebuild paper cash from
     *   cash = startingCash + realizedPnL − fees − openCost − reserved
     * and rerun the conservation invariant. Called from
     * BotService.startBot after the realized-PnL rebuild so cash is
     * derived from the freshly-corrected realized figure.
     *
     * Reserved is treated as 0 (no reserved event exists yet — matches
     * CanonicalCapitalAuthority6450.snapshot). Non-clamping: if the
     * recomputed cash disagrees with the persisted cash by |Δ|>0.001
     * SOL we overwrite and emit a loud lifecycle line so the operator
     * sees the correction.
     *
     * This CANNOT modify startingCash or equity to "force delta=0" —
     * only cash is rebuilt from the equation. Economic events remain
     * the source of truth.
     */
    @Synchronized
    fun rebuildPaperCashFromIdentity6505(): Double {
        val starting = fromPico(startingCashPico.get())
        val realized = fromPico(realizedPnlPico.get())
        val fees = fromPico(feesPico.get())
        val openCost = fromPico(openCostBasisPico.get())
        // V5.0.7294 — treasury SOL is owned but not cash.
        val recomputed = starting + realized - fees - openCost - fromPico(treasuryPico.get())
        val prior = fromPico(cashPico.get())
        val delta = recomputed - prior
        // V5.0.8169 — an identity that only balances with negative cash proves the inputs disagree
        // (unfunded open cost); it is reported, never written as spendable capital.
        val refusal8169 = AccountingIntegrity8169.identityCashRefusal8169(recomputed)
        if (refusal8169 != null) {
            AccountingIntegrity8169.noteCashRefusal8169(refusal8169,
                "rebuilt=${"%.4f".format(recomputed)} prior=${"%.4f".format(prior)} openCost=${"%.4f".format(openCost)}")
            try {
                PipelineHealthCollector.labelInc("PAPER_LEDGER_CASH_REBUILD_REFUSED_8169")
                ForensicLogger.lifecycle("PAPER_LEDGER_CASH_REBUILD_REFUSED_8169",
                    "reason=$refusal8169 rebuilt=${"%.6f".format(recomputed)} prior=${"%.6f".format(prior)} " +
                        "starting=${"%.6f".format(starting)} realized=${"%.6f".format(realized)} fees=${"%.6f".format(fees)} " +
                        "openCost=${"%.6f".format(openCost)} action=keep_prior_cash")
            } catch (_: Throwable) {}
            return prior
        }
        // superseded by V5.0.8785 — 8765 made this report-only; the 8768 smoke then held a 0.001 SOL cash drift the identity
        // used to correct (acceptance CASH_DELTA). What made the identity refund quarantined basis was 6508 lowering open cost
        // with no realised loss; 6508 now writes that basis off as a loss (8765), so the identity is safe to write again.
        if (kotlin.math.abs(delta) > 0.001) {
            cashPico.set(toPico(recomputed))
            recordMutation8674()
            persistCurrent6487()
            try {
                ForensicLogger.lifecycle(
                    "PAPER_LEDGER_CASH_REBUILT_FROM_IDENTITY_6505",
                    "starting=${"%.6f".format(starting)} realized=${"%.6f".format(realized)} " +
                        "fees=${"%.6f".format(fees)} openCost=${"%.6f".format(openCost)} " +
                        "priorCash=${"%.6f".format(prior)} rebuiltCash=${"%.6f".format(recomputed)} " +
                        "delta=${"%.6f".format(delta)}",
                )
                PipelineHealthCollector.labelInc("PAPER_LEDGER_CASH_REBUILT_FROM_IDENTITY_6505")
            } catch (_: Throwable) {}
        } else {
            try { PipelineHealthCollector.labelInc("PAPER_LEDGER_CASH_IDENTITY_HEALTHY_6505") } catch (_: Throwable) {}
        }
        // V5.0.8169 — the canonical paper-cash projection follows the ledger (the one authority).
        try { CanonicalPositionAuthority6441.setPaperCash(recomputed, "ledger_identity_rebuild_6505_8169") } catch (_: Throwable) {}
        return recomputed
    }

    /** Replace paper economic scalars from one reconciled journal replay.
     * Starting capital remains immutable and the identity must balance. */
    @Synchronized
    fun reconcileFromJournal6663(
        cashSol: Double, openCostSol: Double, realizedSol: Double, feesSol: Double,
        expected: JournalReconcileToken8674,
    ): Boolean {
        // The typed transaction lock does not cover meme terminal bridges.
        // Validate under the SAME monitor as onBuy/onSell, and never replace a
        // ledger whose receipt is still waiting for its durable journal leg.
        // No journal/store monitor is acquired here (avoids lock inversion).
        if (pendingBuys9065.isNotEmpty() || PaperEconomicAtomicCommit6632.hasUnpaired8674() ||
            expected.ledgerRevision != mutationRevision8674.get() ||
            expected.journalRevision != com.lifecyclebot.engine.TradeHistoryStore.journalRevision7343() ||
            expected.positionRevision != CanonicalPositionAuthority6441.mutationCount7387()
        ) {
            try { PipelineHealthCollector.labelInc("PAPER_JOURNAL_REPLAY_SUPERSEDED_8674") } catch (_: Throwable) {}
            return false
        }
        val values = listOf(cashSol, openCostSol, realizedSol, feesSol)
        if (values.any { !it.isFinite() } || openCostSol < -1e-9 || feesSol < -1e-9) return false
        val starting = fromPico(startingCashPico.get())
        val identityDelta = (starting + realizedSol - feesSol) - (cashSol + openCostSol)
        if (kotlin.math.abs(identityDelta) > 1e-6) return false
        // V5.0.8169 — a balanced replay with negative cash is unfunded open cost, not spendable capital.
        AccountingIntegrity8169.identityCashRefusal8169(cashSol)?.let { r ->
            AccountingIntegrity8169.noteCashRefusal8169(r, "journalReplayCash=${"%.4f".format(cashSol)} openCost=${"%.4f".format(openCostSol)}")
            try { PipelineHealthCollector.labelInc("PAPER_LEDGER_JOURNAL_RECONCILE_REFUSED_8169") } catch (_: Throwable) {}
            return false
        }
        // V5.0.7294 — the journal knows nothing of treasury transfers, so its
        // cash is trading cash + treasury. Keep the treasury; cash is the rest.
        val treasuryKeep7294 = minOf(treasuryPico.get(), toPico(cashSol).coerceAtLeast(0L))
        treasuryPico.set(treasuryKeep7294)
        cashPico.set(toPico(cashSol) - treasuryKeep7294)
        openCostBasisPico.set(toPico(openCostSol.coerceAtLeast(0.0)))
        realizedPnlPico.set(toPico(realizedSol))
        feesPico.set(toPico(feesSol.coerceAtLeast(0.0)))
        reservedCashPico.set(0L)
        recordMutation8674()
        persistCurrent6487()
        try {
            PipelineHealthCollector.labelInc("PAPER_LEDGER_RECONCILED_FROM_JOURNAL_6663")
            ForensicLogger.lifecycle(
                "PAPER_LEDGER_RECONCILED_FROM_JOURNAL_6663",
                "cash=${"%.6f".format(cashSol)} openCost=${"%.6f".format(openCostSol)} " +
                    "realized=${"%.6f".format(realizedSol)} fees=${"%.6f".format(feesSol)} delta=${"%.9f".format(identityDelta)}",
            )
        } catch (_: Throwable) {}
        try { CanonicalPositionAuthority6441.setPaperCash(fromPico(cashPico.get()), "ledger_journal_reconcile_6663_8169") } catch (_: Throwable) {}
        return true
    }

    @Synchronized
    fun rebuildRealizedFromCanonicalEvents6502(): Double {
        val events = try {
            // V5.0.7807 — paper-only, every leg, GROSS (ledger semantics);
            // see EconomicEventSchema6464.paperLedgerRealizedEvents7807. Field Manual L415.
            com.lifecyclebot.engine.truth.EconomicEventSchema6464.paperLedgerRealizedEvents7807()
        } catch (_: Throwable) { emptyList() }
        var cleanSum = 0.0
        var droppedInvariant = 0
        var droppedHistorical = 0
        var accepted = 0
        for (ev in events) {
            val mint = ev.mint
            if (mint.isNotBlank()) {
                val invariantBroken = try {
                    QuantityInvariantAuthority6500.isQuarantined(mint)
                } catch (_: Throwable) { false }
                if (invariantBroken) { droppedInvariant++; continue }
                val historical = try {
                    LearningQuarantineGate6470.isQuarantined(positionId = null, mint = mint)
                } catch (_: Throwable) { false }
                if (historical) { droppedHistorical++; continue }
            }
            cleanSum += ev.realizedPnlSol
            accepted++
        }
        val priorRealized = fromPico(realizedPnlPico.get())
        // V5.0.8765 — code audit (accounting 2): report-only. The rebuild dropped every event of a quarantined mint (their
        // losses with their gains) and replaced realised on every boot; the journal replay (reconcileFromJournal6663) is the
        // one writer of a reconciled paper account.
        try {
            ForensicLogger.lifecycle(
                "PAPER_LEDGER_REBUILD_FROM_CANONICAL_6502_REPORT_8765",
                "priorRealized=${"%.4f".format(priorRealized)} rebuiltRealized=${"%.4f".format(cleanSum)} " +
                    "accepted=$accepted droppedInvariant=$droppedInvariant droppedHistorical=$droppedHistorical " +
                    "delta=${"%.4f".format(cleanSum - priorRealized)}",
            )
            PipelineHealthCollector.labelInc("PAPER_LEDGER_REBUILD_FROM_CANONICAL_6502")
        } catch (_: Throwable) {}
        return cleanSum
    }

    /**
     * Capital conservation invariant:
     *   startingCash + realizedPnl - fees == cash + openCostBasis + reservedCash
     * within tolerance. Returns null on pass, error message on fail.
     */
    fun assertInvariant(toleranceSol: Double = 0.001): String? {
        val lhs = fromPico(startingCashPico.get() + realizedPnlPico.get() - feesPico.get())
        val rhs = fromPico(cashPico.get() + openCostBasisPico.get() + reservedCashPico.get() + treasuryPico.get())
        val delta = lhs - rhs
        if (kotlin.math.abs(delta) <= toleranceSol) return null
        val msg = "startingCash+realized-fees=${"%.6f".format(lhs)} cash+openCost+reserved=${"%.6f".format(rhs)} delta=${"%.6f".format(delta)}"
        try {
            ForensicLogger.lifecycle("PAPER_LEDGER_INVARIANT_FAIL_6430", msg)
            PipelineHealthCollector.labelInc("PAPER_LEDGER_INVARIANT_FAIL_6430")
        } catch (_: Throwable) {}
        return msg
    }

    fun statusLine(): String =
        "cash=${"%.4f".format(cashSol())} openCost=${"%.4f".format(openCostBasisSol())} realized=${"%+.4f".format(realizedPnlSol())} fees=${"%.4f".format(feesSol())} treasury=${"%.4f".format(treasurySol7294())} ops=${opCount.get()} " +
            AccountingIntegrity8169.cashGuardLine8169()

    @Synchronized
    internal fun resetForTest() {
        pendingBuys9065.clear()
        mutationRevision8674.incrementAndGet()
        startingCashPico.set(0); cashPico.set(0); reservedCashPico.set(0)
        openCostBasisPico.set(0); realizedPnlPico.set(0); feesPico.set(0); opCount.set(0)
        treasuryPico.set(0)
        refused8924.clear(); writtenOffPico8924.set(0L); writeOffs8924.set(0L); lastSweep8924 = "-"
    }

    internal fun setForTest8924(starting: Double, cash: Double, openCost: Double) {
        startingCashPico.set(toPico(starting)); cashPico.set(toPico(cash)); openCostBasisPico.set(toPico(openCost))
    }
}
