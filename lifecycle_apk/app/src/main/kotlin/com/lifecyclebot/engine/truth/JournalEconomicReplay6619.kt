package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.engine.TradeHistoryStore
import com.lifecyclebot.data.Trade
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * V5.0.6619 §JOURNAL_DERIVED_HERO_AUTHORITY.
 * Durable paper journal replay is the economic source for paper hero surfaces.
 */
object JournalEconomicReplay6619 {
    /** V5.0.8563 — the last replay's skipped events by reason, with one sample row each ("-" when none). */
    @Volatile var lastSkipped8563: String = "-"
        private set


    data class ReplayResult(
        val cashSol: Double,
        val realizedPnlSol: Double,
        val openCostBasisSol: Double,
        val feesSol: Double,
        val equitySol: Double,
        val startingCashSol: Double,
        val paperRows: Int,
        val paperBuys: Int,
        val paperSells: Int,
        val paperPartialSells: Int,
        val emittedAtMs: Long,
        val reconciled: Boolean = true,
        /**
         * V5.0.6899 §RECONCILED_CONFLATED_TWO_DIFFERENT_FACTS.
         *
         * `reconciled` is `failures.isEmpty()` — it means "no event was
         * anomalous". Thirteen of the fourteen reject sites follow their
         * reject with `continue`, which skips the event's economics entirely,
         * so for those the totals really are incomplete. But V5.0.6868's
         * TERMINAL_SELL_INCOMPLETE_LOT path deliberately applies BOTH legs and
         * writes the residual off before rejecting, precisely so the totals
         * still balance while the anomaly stays visible. After 6868 the two
         * facts are separable and `reconciled` alone can no longer stand in
         * for "the numbers add up".
         *
         * That distinction was load-bearing in ways nothing made obvious.
         * ForensicReconciliation6635.allZero requires replay.reconciled, which
         * gates UnifiedAccountSnapshot6635's RECONCILED status, which gates an
         * early return at BotService:17091. Operator 5.0.6892 shows that early
         * return firing on every single cycle —
         * GROWTH_MILESTONE_BLOCKED_UNRECONCILED_OR_UNPRICED_6647=281 across
         * 281 bot cycles — and taking three systems down with it:
         *   * the growth ring never bumps           (no_ring_yet bumps=0)
         *   * AntiRewardHackingGuard6439 never arms (high24hSol=0.00000,
         *     highAgeMin=29827379 — an uninitialised timestamp reading 56
         *     years), so canExpandRisk returns true unconditionally and the
         *     guard that exists to stop learners expanding risk during a
         *     drawdown cannot veto anything
         *   * the four conservation invariants in the acceptance witness all
         *     fail together, because reconciledDelta() returns NaN whenever
         *     the reconciler is not RECONCILED
         *
         * And the numbers did add up: the same snapshot reports
         * paperReplay cashDelta=0.0000 realizedDelta=0.0000 with
         * journalOnlyCommits=0 ledgerOnlyCommits=0 duplicateJournal=0.
         *
         * `totalsComplete6899` is therefore the honest predicate for "every
         * event's economics were applied": false only when a rejection
         * actually skipped an event. `reconciled` keeps its original meaning
         * and every existing reader of it is untouched.
         */
        val totalsComplete6899: Boolean = true,
        val invariantFailures: List<String> = emptyList(),
        val openRawQtyByPosition: Map<String, java.math.BigInteger> = emptyMap(),
        /**
         * V5.0.6980 — per-position SELL economics, so a reconciler can name the
         * divergent row instead of only its scalar delta.
         *
         * The 6979 CI smoke run produced the shape that motivated this:
         *
         *     cashLedger=2.801693  cashJournal=2.856536  cashDelta=0.054842
         *     realizedLedger=-0.179132 realizedJournal=-0.124290 realizedDelta=0.054842
         *     openCostDelta=0.000000   quantityDeltaRaw=1000000000
         *
         * PaperAccountLedger6430.onSellAtomic6632 and this replay apply the
         * IDENTICAL formulas — cash += (gross - fee), openCost -= basis,
         * realized += (gross - basis), fees += fee — so the delta cannot come
         * from a formula split. With openCostDelta exactly 0 the basis flows
         * agree, and with cashDelta == realizedDelta the fee flows agree too.
         * Subtracting those leaves one possibility: the two sides applied a
         * different GROSS PROCEEDS for the same position, on the same basis.
         *
         * A scalar cannot say which one. These maps can.
         */
        val sellGrossByPosition6980: Map<String, Double> = emptyMap(),
        val sellBasisByPosition6980: Map<String, Double> = emptyMap(),
        val sellFeeByPosition6980: Map<String, Double> = emptyMap(),
        val sellCountByPosition6980: Map<String, Int> = emptyMap(),
        val openBasisByPosition: Map<String, Double> = emptyMap(),
        /** V5.0.8358 — TradeHistoryStore.journalRevision7343() this replay was computed at (-1 = unknown). */
        val journalRevision8358: Long = -1L,
    )

    private val replays = AtomicLong(0L)
    private val replayMemo8372 = RevisionedReplayMemo8372<ReplayResult> { it.journalRevision8358 }
    private val ledgerDivergenceLast = AtomicReference<Double>(0.0)
    private val reportedInvariantFailures6653 = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val reportedEmbeddedEntryRecoveries6664 = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    // V5.0.6699 — replay is intentionally repeatable; telemetry for historical
    // rows must not be. Key by immutable replay identity so one old row cannot
    // create a new counter/log event every 5 seconds forever.
    private val reportedReplaySupersessions6699 = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    // V5.0.7482 — aggregate forensic summaries are state snapshots, not events.
    private val terminalResidualSummarySig7482 = AtomicReference("")
    private val skippedEconomicsSummarySig7482 = AtomicReference("")
    private val quarantineScopeSignature7251 = AtomicReference("")
    private val replayMemoHits7343 = java.util.concurrent.atomic.AtomicLong(0L)

    fun replay(): ReplayResult {
        replays.incrementAndGet()
        val startingSol = try {
            PaperCapitalAuthority6577.startingCashSol().coerceAtLeast(0.0)
        } catch (_: Throwable) { 0.0 }

        // V5.0.8169 — null-safe: with no main looper (null == null) every
        // caller was treated as the main thread and replay never ran.
        val onMainThread = try {
            val main = android.os.Looper.getMainLooper()
            main != null && main.thread === Thread.currentThread()
        } catch (_: Throwable) { false }
        if (onMainThread) {
            try { PipelineHealthCollector.labelInc("JOURNAL_REPLAY_MAIN_THREAD_DEFERRED_6619") } catch (_: Throwable) {}
            val prior = replayMemo8372.latest()
            val fast = if (prior != null) {
                prior.copy(
                    startingCashSol = startingSol, emittedAtMs = System.currentTimeMillis(),
                    invariantFailures = (prior.invariantFailures + "MAIN_THREAD_REPLAY_DEFERRED").distinct(),
                )
            } else {
                ReplayResult(
                    cashSol = startingSol,
                    realizedPnlSol = 0.0,
                    openCostBasisSol = 0.0,
                    feesSol = 0.0,
                    equitySol = startingSol,
                    startingCashSol = startingSol,
                    paperRows = 0, paperBuys = 0, paperSells = 0, paperPartialSells = 0,
                    emittedAtMs = System.currentTimeMillis(),
                    reconciled = false,
                    invariantFailures = listOf("MAIN_THREAD_REPLAY_DEFERRED"),
                )
            }
            // A display fallback is not a new background replay. Never replace a newer completed memo with it.
            return fast
        }

        data class Lot(var basisSol: Double, var rawQty: java.math.BigInteger, var displayQty: Double)
        var cash = startingSol
        var realized = 0.0
        var openCost = 0.0
        var fees = 0.0
        var buys = 0
        var sells = 0
        var partials = 0
        var totalRows = 0
        // V5.0.6980 — per-position SELL economics, so a divergence can be
        // attributed to a row rather than reported as a bare scalar.
        val sellGross6980 = mutableMapOf<String, Double>()
        val sellBasis6980 = mutableMapOf<String, Double>()
        val sellFee6980 = mutableMapOf<String, Double>()
        val sellCount6980 = mutableMapOf<String, Int>()
        // V5.0.6868 — basis that a terminal SELL left behind on its lot. Tracked so
        // the residual is a readable quantity instead of being silently carried as
        // open cost (or, before this fix, silently dropping the whole sell event).
        var residualBasisWrittenOff6868 = 0.0
        var residualLotCount6868 = 0
        // V5.0.7078 — the SOL that a skipped event took with it, per reason.
        //
        // V5.0.6899 added `skippedEvents6899`, a COUNT. A count cannot be
        // compared against a SOL delta, so when ForensicReconciliation6635
        // reported `ledger realized 15.1088 vs journal 7.8393 delta 7.2695`
        // there was no way to tell whether that 7.2695 was a real hole or the
        // arithmetic of events this replay refused to apply. These name it.
        val skippedCashByReason7078 = mutableMapOf<String, Double>()
        val skippedRealizedByReason7078 = mutableMapOf<String, Double>()
        val skippedCountByReason7078 = mutableMapOf<String, Int>()

        val quarantinedPositionIds7251 = try {
            CanonicalPositionAuthority6441.quarantinedPositionIds6635("paper")
        } catch (_: Throwable) { emptySet() }
        // V5.0.7343 §A_FINISHED_TRADE_IS_SCORED_ONCE.
        //
        // Operator: "shouldn't it just score the result once then move on?"
        // Yes. This walked the whole journal on every economic mutation — up to
        // three times per trade through CanonicalPaperTransaction6486 — so total
        // work grew with the square of the row count. The 5.0.7342 emergency
        // report at 30 minutes: 922 paper rows, 16,320 residual write-offs
        // re-emitted (13 lots x ~1,250 replays), cycles 5s -> 31s, and the
        // report builder timing out at 8s. The result depends only on the
        // journal rows, the starting bankroll and the quarantine scope; while
        // none of those has changed, the stored result IS the answer.
        var memoKey7343 = "${TradeHistoryStore.journalRevision7343()}|$startingSol|" +
            "${quarantinedPositionIds7251.size}:${quarantinedPositionIds7251.hashCode()}"
        var memoRevision8372 = memoKey7343.substringBefore('|').toLongOrNull() ?: -1L
        val memo7343 = replayMemo8372.get(memoKey7343, memoRevision8372)
        if (memo7343 != null) {
            replayMemoHits7343.incrementAndGet()
            try { PipelineHealthCollector.labelInc("JOURNAL_REPLAY_REUSED_UNCHANGED_7343") } catch (_: Throwable) {}
            publishLedgerDivergence7343(memo7343.cashSol, memo7343.paperRows, memo7343.paperBuys, memo7343.paperSells, memo7343.paperPartialSells)
            return memo7343
        }
        // A validated-history build can wait while the journal advances. Its rows and
        // revision are one frame; the revision sampled before that wait cannot label it.
        // An unavailable read stays unknown and is never installed as a current memo.
        val replayRows9322 = try {
            TradeHistoryStore.getReplayTradesSnapshot9322(limit = 20_000)
        } catch (_: Throwable) { null }
        memoRevision8372 = replayRows9322?.revision ?: -1L
        memoKey7343 = "$memoRevision8372|$startingSol|" +
            "${quarantinedPositionIds7251.size}:${quarantinedPositionIds7251.hashCode()}"
        val allRows7251 = replayRows9322?.rows.orEmpty()
        val excludedQuarantineRows7251 = allRows7251.count {
            it.mode.equals("paper", true) && it.positionId.isNotBlank() && it.positionId in quarantinedPositionIds7251
        }
        val rows = allRows7251.asSequence()
            .filterNot { it.mode.equals("paper", true) && it.positionId.isNotBlank() && it.positionId in quarantinedPositionIds7251 }
            .sortedBy { it.ts }
            .toMutableList()
        if (excludedQuarantineRows7251 > 0) {
            val signature7251 = "${quarantinedPositionIds7251.size}:$excludedQuarantineRows7251:${quarantinedPositionIds7251.sorted().hashCode()}"
            if (quarantineScopeSignature7251.getAndSet(signature7251) != signature7251) try {
                PipelineHealthCollector.labelInc("JOURNAL_QUARANTINED_ROWS_EXCLUDED_ACTIVE_ACCOUNT_7251")
                ForensicLogger.lifecycle(
                    "JOURNAL_QUARANTINED_ROWS_EXCLUDED_ACTIVE_ACCOUNT_7251",
                    "positions=${quarantinedPositionIds7251.size} rows=$excludedQuarantineRows7251 action=retained_history_excluded_from_active_account",
                )
            } catch (_: Throwable) {}
        }

        // V5.0.6697 — a historical 6659 repair projection is superseded when
        // the same position already has its native durable BUY.
        // Fix inverted paper receipts in this private snapshot before the recovery
        // path can synthesize an entry for a lot whose actual BUY follows its SELL.
        val nativeBuyPositions6697 = PaperReceiptOrder9751.restore(rows)

        val lots = mutableMapOf<String, Lot>()
        val writtenOffResidual8710 = mutableMapOf<String, Lot>()   // positionId -> the residual its terminal SELL wrote off
        val seenEvents = mutableSetOf<String>()
        val seenFills = HashMap<String, com.lifecyclebot.data.Trade>()   // V5.0.8579 — fill key -> the row that owns it
        val failures = mutableListOf<String>()

        fun displayToRaw(value: Double, decimals: Int): java.math.BigInteger {
            if (!value.isFinite() || value <= 0.0 || decimals !in 0..18) return java.math.BigInteger.ZERO
            return try {
                java.math.BigDecimal.valueOf(value)
                    .movePointRight(decimals)
                    .setScale(0, java.math.RoundingMode.HALF_UP)
                    .toBigIntegerExact()
            } catch (_: Throwable) { java.math.BigInteger.ZERO }
        }

        // V5.0.6899 — `skipped` records whether this rejection also abandoned
        // the event's economics. Every site that follows reject() with
        // `continue` leaves the totals short by that event and keeps the
        // default; the 6868 residual path applies both legs first and passes
        // skipped = false.
        var skippedEvents6899 = 0
        val skippedSample8563 = LinkedHashMap<String, String>()
        fun reject(t: com.lifecyclebot.data.Trade, eventId: String, reason: String, skipped: Boolean = true): Boolean {
            val identity = "$eventId:$reason"
            failures += identity
            val firstReport7482 = reportedInvariantFailures6653.add(identity)
            if (skipped) {
                skippedEvents6899 += 1
                // V5.0.7078 — a skipped SELL is a credit this replay declined
                // to apply while the matching BUY's debit was already applied
                // earlier in the same walk. That asymmetry IS the ledger/journal
                // delta, so it is measured in the same units the delta is
                // reported in rather than left as a count to be guessed at.
                try {
                    val sideUp = t.side.uppercase()
                    if (sideUp == "SELL" || sideUp == "PARTIAL_SELL") {
                        val g = t.grossProceedsSol.takeIf { it.isFinite() && it > 0.0 } ?: t.sol
                        val b = t.soldCostBasisSol
                        val f = t.feeSol
                        if (g.isFinite() && g > 0.0) {
                            skippedCashByReason7078[reason] =
                                (skippedCashByReason7078[reason] ?: 0.0) + (g - (if (f.isFinite()) f else 0.0))
                            if (b.isFinite()) {
                                skippedRealizedByReason7078[reason] =
                                    (skippedRealizedByReason7078[reason] ?: 0.0) + (g - b)
                            }
                        }
                    }
                    skippedCountByReason7078[reason] = (skippedCountByReason7078[reason] ?: 0) + 1
                    if (reason !in skippedSample8563) skippedSample8563[reason] =
                        "${t.side}/${t.mint.take(8)}/${t.positionId.take(28).ifBlank { "-" }}/${t.reason.take(28).ifBlank { "-" }}"
                } catch (_: Throwable) {}
            }
            try {
                LearningQuarantineGate6470.quarantinePositionId("EVENT:$eventId", reason)
                if (t.positionId.isNotBlank()) LearningQuarantineGate6470.quarantinePositionId(t.positionId, "EVENT:$eventId:$reason")
                if (firstReport7482) {
                    PipelineHealthCollector.labelInc("JOURNAL_LOT_REPLAY_INVARIANT_FAILURE_6647")
                    ForensicLogger.lifecycle(
                        "JOURNAL_LOT_REPLAY_INVARIANT_FAILURE_6647",
                        "economicEventId=$eventId positionId=${t.positionId} side=${t.side} fillIndex=${t.partialSequence} reason=$reason action=quarantine_exact_event_once",
                    )
                }
            } catch (_: Throwable) {}
            return firstReport7482
        }

        // V5.0.7085 §MY OWN INSTRUMENT HAD A BLIND SPOT WHERE THE MONEY WENT.
        //
        // V5.0.7078 tallied skipped economics from inside reject(), so it can
        // only see rows that reached the accounting body. TWO paths `continue`
        // BEFORE `totalRows++` — the 6659 CryptoAlt display-sell filter and the
        // 6697 cross-asset superseded-BUY filter — and those exclusions were
        // invisible to it. That is exactly where an unexplained remainder would
        // hide, and the operator's numbers say one is hiding:
        //
        //     canonical cash     179.360844   journal 113.282212   d 66.078632
        //     canonical realized 182.181055   journal 116.552986   d 65.628069
        //     canonical openCost                                   d  0.361095
        //     7078 skipped economics: 15 events, 9.212758 SOL
        //
        // Read the three deltas together. cashD ~= realizedD with openCostD
        // ~= 0 is the signature of positions whose BUY *and* SELL were BOTH
        // excluded: dropping the buy removes -(cost+fee), dropping the sell
        // removes +(gross-fee), so journal cash is short by the PnL and
        // openCost is left untouched. If only sells were dropped, openCostD
        // would carry their whole basis — and it is 0.36, not 66.
        //
        // Directive §6: "No event may simply be skipped." So every pre-accounting
        // exclusion now reports its economics in the same units as the delta,
        // signed the way the replay would have applied them. This does not change
        // the projection — it is the measurement that says whether these filters
        // account for the gap or whether something else does.
        fun noteExcluded7085(t: com.lifecyclebot.data.Trade, side: String, reason: String) {
            try {
                skippedCountByReason7078[reason] = (skippedCountByReason7078[reason] ?: 0) + 1
                val fee = if (t.feeSol.isFinite() && t.feeSol >= 0.0) t.feeSol else 0.0
                if (side == "BUY") {
                    val cost = t.sol
                    if (cost.isFinite() && cost > 0.0) {
                        // The buy would have DEBITED cash, so its absence leaves
                        // journal cash HIGH by that amount. Signed accordingly so
                        // the totals can be added rather than interpreted.
                        skippedCashByReason7078[reason] =
                            (skippedCashByReason7078[reason] ?: 0.0) - (cost + fee)
                    }
                } else {
                    val gross = t.grossProceedsSol.takeIf { it.isFinite() && it > 0.0 } ?: t.sol
                    val basis = t.soldCostBasisSol
                    if (gross.isFinite() && gross > 0.0) {
                        skippedCashByReason7078[reason] =
                            (skippedCashByReason7078[reason] ?: 0.0) + (gross - fee)
                        if (basis.isFinite()) {
                            skippedRealizedByReason7078[reason] =
                                (skippedRealizedByReason7078[reason] ?: 0.0) + (gross - basis)
                        }
                    }
                }
            } catch (_: Throwable) {}
        }

        for (t in rows) {
            if (!t.mode.equals("paper", ignoreCase = true)) continue
            val side = t.side.uppercase()
            val eventId = t.economicEventId.ifBlank {
                "LEGACY:${t.positionId}:${t.ts}:$side:${t.partialSequence}"
            }

            // V5.0.6659 — display-only CryptoAlt terminal duplicates are ignored.
            if (t.economicEventId.isBlank() &&
                t.tradingMode.contains("CryptoAlt", ignoreCase = true) &&
                (side == "SELL" || side == "PARTIAL_SELL")
            ) {
                if (reportedReplaySupersessions6699.add("CRYPTO_DISPLAY:$eventId")) {
                    try { PipelineHealthCollector.labelInc("CRYPTO_LEGACY_DISPLAY_ROW_SUPERSEDED_6659") } catch (_: Throwable) {}
                }
                // V5.0.7085 — counted on EVERY replay, not once per event id.
                // The supersession LOG is deduplicated (6699, correctly — a
                // historical row must not emit forever), but the ECONOMICS are a
                // property of this pass and have to be totalled on this pass or
                // they cannot be compared against this pass's delta.
                noteExcluded7085(t, side, "PRE_ACCOUNTING_CRYPTOALT_DISPLAY_SELL_6659")
                continue
            }

            if (side == "BUY" &&
                t.reason.contains("CROSS_ASSET_CANONICAL_OPEN_6659", ignoreCase = true) &&
                t.positionId in nativeBuyPositions6697
            ) {
                // V5.0.6699 — the row remains economically superseded on every
                // replay, but the INCIDENT is historical and immutable. Emit it
                // once per event instead of hundreds of thousands of times.
                if (reportedReplaySupersessions6699.add("CROSS_ASSET:$eventId")) {
                    try {
                        PipelineHealthCollector.labelInc("JOURNAL_CROSS_ASSET_OPEN_SUPERSEDED_6697")
                        ForensicLogger.lifecycle(
                            "JOURNAL_CROSS_ASSET_OPEN_SUPERSEDED_6697",
                            "positionId=${t.positionId.take(24)} mint=${t.mint.take(10)} eventId=${eventId.take(40)} action=ignore_repair_projection_native_buy_exists_once_6699",
                        )
                    } catch (_: Throwable) {}
                }
                // V5.0.7085 — the other pre-accounting exclusion. This one drops
                // a BUY, so its absence leaves journal cash HIGH by cost+fee and
                // leaves openCost LOW by cost. If a position's buy is excluded
                // here and its sell is excluded by the 6659 filter above, the two
                // cancel in openCost and leave journal cash short by exactly the
                // position's PnL — which is the shape of the operator's numbers.
                noteExcluded7085(t, side, "PRE_ACCOUNTING_CROSS_ASSET_SUPERSEDED_BUY_6697")
                continue
            }

            totalRows++
            if (t.positionId.isBlank()) { reject(t, eventId, "MISSING_POSITION_ID"); continue }
            if (!seenEvents.add(eventId)) { reject(t, eventId, "DUPLICATE_EVENT_ID"); continue }
            val fillKey = if (side == "BUY" || side == "QTY_RECONCILE") eventId
                else "${t.positionId}:$side:${t.partialSequence}"
            val owner8579 = seenFills.putIfAbsent(fillKey, t)
            if (owner8579 != null) {
                // V5.0.8579 — a second row of the SAME receipt (the 7360 rebuild raced the real row, or a replayed projection)
                // carries no economics the first did not: rejecting it abandons nothing, so the totals stay complete and the
                // accounting witness is not failed at zero deltas (8562 / 8564 / 8566 / 8577 smokes: replaySkipped
                // DUPLICATE_FILL_INDEX=1 on a JOURNAL_REBUILT_FROM_RECEIPT row, accountingStatus=FAILED, every delta 0).
                if (sameEconomics8579(owner8579, t)) { reject(t, eventId, "DUPLICATE_FILL_INDEX_SAME_RECEIPT_8579", skipped = false); continue }
                reject(t, eventId, "DUPLICATE_FILL_INDEX"); continue
            }

            when {
                side == "QTY_RECONCILE" -> {
                    val lot = lots[t.positionId]
                    if (lot == null) { reject(t, eventId, "QTY_RECONCILE_WITHOUT_LOT"); continue }
                    val subtract = t.canonicalConsumedRaw.coerceAtLeast(java.math.BigInteger.ZERO)
                    val add = t.entryRawQty.coerceAtLeast(java.math.BigInteger.ZERO)
                    if ((subtract == java.math.BigInteger.ZERO) == (add == java.math.BigInteger.ZERO)) {
                        reject(t, eventId, "QTY_RECONCILE_DIRECTION_INVALID"); continue
                    }
                    val nextRaw = lot.rawQty - subtract + add
                    if (nextRaw < java.math.BigInteger.ZERO) {
                        reject(t, eventId, "QTY_RECONCILE_NEGATIVE_LOT"); continue
                    }
                    lot.rawQty = nextRaw
                    try { PipelineHealthCollector.labelInc("JOURNAL_QTY_RECONCILED_TO_CANONICAL_6666") } catch (_: Throwable) {}
                }

                side == "BUY" -> {
                    val cost = t.sol
                    val fee = t.feeSol
                    if (!cost.isFinite() || cost <= 0.0 || !fee.isFinite() || fee < 0.0) {
                        reject(t, eventId, "INVALID_BUY_BASIS_OR_FEE"); continue
                    }
                    val raw = t.entryRawQty.takeIf { it > java.math.BigInteger.ZERO }
                        ?: displayToRaw(t.entryQtyToken, t.tokenDecimals.takeIf { it >= 0 } ?: t.entryDecimals)
                    val display = t.entryQtyToken.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
                    val prior = lots[t.positionId]
                    if (prior == null) lots[t.positionId] = Lot(cost, raw, display)
                    else { prior.basisSol += cost; prior.rawQty += raw; prior.displayQty += display }
                    cash -= (cost + fee)
                    openCost += cost
                    fees += fee
                    buys++
                }

                side == "SELL" || side == "PARTIAL_SELL" -> {
                    val gross = if (t.economicEventId.isNotBlank()) t.grossProceedsSol
                        else t.grossProceedsSol.takeIf { it.isFinite() && it > 0.0 } ?: t.sol
                    val basis = t.soldCostBasisSol
                    val fee = t.feeSol
                    var lot = lots[t.positionId]

                    // V5.0.7078 §THE RECOVERY COVERED TERMINALS AND LEFT THE
                    // PARTIALS TO FALL THROUGH.
                    //
                    // V5.0.6664 built this so a terminal SELL whose BUY predates
                    // the journal window could rebuild its entry lot from its own
                    // receipt instead of being rejected as
                    // SELL_WITHOUT_MATCHING_BUY_LOT — a rejection that drops the
                    // sell's credit after the walk has already applied every
                    // matching buy's debit. It was gated to `side == "SELL"` and
                    // the `paper_full_` event prefix, so a PARTIAL_SELL in the
                    // same position hit `reject(); continue` and took its
                    // proceeds out of the journal totals.
                    //
                    // That is the shape of the operator's residual split: the
                    // 5.0.7072 device reconciles perfectly under the canonical
                    // replay (cashΔ 0.0000, realizedΔ 0.0000, qtyMismatch 0)
                    // while this walk reports ledger 19.2765 vs journal 11.9567.
                    // The two deltas differ by 0.0503 — cash misses gross-fee and
                    // realized misses gross-basis, so their difference is the
                    // skipped basis, which is the signature of dropped SELL
                    // credits and not of a cash hole.
                    //
                    // A partial has no fixed event prefix (6510 mints
                    // `positionId:sequence`), so the prefix test is replaced for
                    // that side by the check that was doing the real work
                    // anyway: the receipt must PROVE the entry — a positive sold
                    // basis, a resolvable raw quantity and an entry price
                    // snapshot. Nothing is reconstructed from a receipt that
                    // cannot evidence it.
                    val recoverableSide7078 = (side == "SELL" && t.economicEventId.startsWith("paper_full_")) ||
                        side == "PARTIAL_SELL"
                    // V5.0.8710 §A_LATE_SELL_CLAIMS_THE_RESIDUAL_IT_EXPLAINS — the Runtime Smoke cash-only split (run 43179074042:
                    // ledger 12.195534 vs journal 12.154210, delta 0.041323, realized and open cost exact, nothing in flight; the
                    // same shape on 8681 / 8683 / 8705). A position's terminal SELL row was walked BEFORE one of its partial
                    // sells: 6868 wrote the partial's 0.041323 of basis off as a residual and closed the lot, then the partial
                    // found no lot and 6664 "recovered" an entry for it — debiting cash by a basis the position's real BUY row
                    // had already paid. Cash came out short by exactly the residual. The residual a terminal sell wrote off is
                    // the lot a later sell of the same position is selling: it is re-opened from that write-off, with no second
                    // cash debit, before any entry is rebuilt from a receipt.
                    if (lot == null) {
                        val claimed = writtenOffResidual8710[t.positionId]
                        if (claimed != null && basis.isFinite() && basis > 0.0 && basis <= claimed.basisSol + 1e-9) {
                            writtenOffResidual8710.remove(t.positionId)
                            lot = claimed
                            lots[t.positionId] = claimed
                            openCost += claimed.basisSol
                            residualBasisWrittenOff6868 -= claimed.basisSol
                            residualLotCount6868 -= 1
                            try { PipelineHealthCollector.labelInc("JOURNAL_RESIDUAL_CLAIMED_BY_LATE_SELL_8710") } catch (_: Throwable) {}
                        }
                    }
                    if (lot == null && recoverableSide7078) {
                        val recoveredRaw = t.canonicalConsumedRaw.takeIf { it > java.math.BigInteger.ZERO }
                            ?: displayToRaw(t.soldQtyToken, t.tokenDecimals.takeIf { it >= 0 } ?: t.entryDecimals)
                        val recoveredDisplay = t.soldQtyToken.takeIf { it.isFinite() && it > 0.0 }
                            ?: t.entryQtyToken.takeIf { it.isFinite() && it > 0.0 }
                            ?: 0.0
                        val receiptProvesEntry = basis.isFinite() && basis > 0.0 &&
                            recoveredRaw > java.math.BigInteger.ZERO &&
                            t.entryPriceSnapshot.isFinite() && t.entryPriceSnapshot > 0.0
                        if (receiptProvesEntry) {
                            lot = Lot(basis, recoveredRaw, recoveredDisplay)
                            lots[t.positionId] = lot
                            cash -= basis
                            openCost += basis
                            try {
                                if (reportedEmbeddedEntryRecoveries6664.add(eventId)) {
                                    PipelineHealthCollector.labelInc("JOURNAL_EMBEDDED_ENTRY_RECOVERED_6664")
                                    // V5.0.7078 — counted separately so the
                                    // effect of widening the recovery to
                                    // partials is measurable on its own, and
                                    // reversible if it is not the cause.
                                    if (side == "PARTIAL_SELL") {
                                        PipelineHealthCollector.labelInc("JOURNAL_EMBEDDED_PARTIAL_ENTRY_RECOVERED_7078")
                                    }
                                    ForensicLogger.lifecycle(
                                        "JOURNAL_EMBEDDED_ENTRY_RECOVERED_6664",
                                        "economicEventId=${eventId.take(40)} positionId=${t.positionId.take(24)} " +
                                            "mint=${t.mint.take(10)} basis=${"%.6f".format(basis)} raw=$recoveredRaw " +
                                            "action=replay_sealed_terminal_entry_then_close",
                                    )
                                }
                            } catch (_: Throwable) {}
                        }
                    }

                    if (lot == null) { reject(t, eventId, "SELL_WITHOUT_MATCHING_BUY_LOT"); continue }
                    if (!basis.isFinite() || basis <= 0.0) { reject(t, eventId, "MISSING_OR_NEGATIVE_BASIS"); continue }
                    if (basis > lot.basisSol + 1e-9) { reject(t, eventId, "BASIS_EXCEEDS_REMAINING_LOT"); continue }
                    if (!gross.isFinite() || gross < 0.0 || !fee.isFinite() || fee < 0.0) { reject(t, eventId, "INVALID_PROCEEDS_OR_FEE"); continue }
                    val soldRaw = t.canonicalConsumedRaw.takeIf { it > java.math.BigInteger.ZERO }
                        ?: displayToRaw(t.soldQtyToken, t.tokenDecimals.takeIf { it >= 0 } ?: t.entryDecimals)
                    if (soldRaw > java.math.BigInteger.ZERO && lot.rawQty > java.math.BigInteger.ZERO && soldRaw > lot.rawQty) {
                        reject(t, eventId, "SELL_QTY_EXCEEDS_REMAINING_LOT"); continue
                    }
                    val soldDisplay = t.soldQtyToken.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
                    val nextBasis = lot.basisSol - basis
                    val nextRaw = if (soldRaw > java.math.BigInteger.ZERO) lot.rawQty - soldRaw else lot.rawQty
                    val nextDisplayRaw7407 = if (soldDisplay > 0.0) lot.displayQty - soldDisplay else lot.displayQty
                    // V5.0.7407 — canonical raw quantity outranks the lossy display
                    // double. A rounded soldQtyToken may exceed displayQty by dust
                    // while canonicalConsumedRaw is exact; rejecting the SELL here
                    // applied the BUY debit but skipped the SELL credit.
                    val hasCanonicalRaw7407 = soldRaw > java.math.BigInteger.ZERO && lot.rawQty > java.math.BigInteger.ZERO
                    val displayNegativeAuthoritative7407 = !hasCanonicalRaw7407 && nextDisplayRaw7407 < -1e-9
                    if (nextBasis < -1e-9 || nextRaw < java.math.BigInteger.ZERO || displayNegativeAuthoritative7407) {
                        reject(t, eventId, "NEGATIVE_REMAINING_LOT"); continue
                    }
                    val nextDisplay = if (hasCanonicalRaw7407) nextDisplayRaw7407.coerceAtLeast(0.0) else nextDisplayRaw7407
                    // V5.0.6868 §A_REPLAY_MUST_NOT_APPLY_A_DEBIT_AND_REFUSE_ITS_CREDIT —
                    // this used to `reject(...); continue` on TERMINAL_SELL_INCOMPLETE_LOT,
                    // i.e. when a terminal SELL left residual basis or raw quantity on the
                    // lot. The `continue` landed AFTER the matching BUY had already done
                    // `cash -= (cost + fee)` earlier in the same replay, so the buy leg of
                    // the transaction was applied and the sell leg was silently discarded.
                    //
                    // That is where the operator's 7.4 SOL ledger/journal split comes from.
                    // The arithmetic in the 5.0.6846 dump matches it exactly:
                    // openCostDelta 1.176 + realizedDelta 6.126 ~= cashDelta 7.417 — the
                    // replay is missing the proceeds it refused to credit, and still
                    // carrying the basis it refused to release. No capital was lost; the
                    // audit tool was reporting a number that describes nothing, and an
                    // operator reading it cannot tell a bookkeeping artefact from a real
                    // 7.4 SOL hole.
                    //
                    // A replay's job is to reproduce what happened, then say where it
                    // disagrees. So: apply the event's real economics, force the lot
                    // closed, and account for the residual explicitly as a written-off
                    // basis rather than leaving it to masquerade as open cost. The
                    // anomaly stays fully visible — reject() still fires, so the event is
                    // still quarantined from learning and still counted in failures — but
                    // the totals now balance against the ledger and the residual is a
                    // quantity the operator can actually read.
                    val terminalResidual6868 = side == "SELL" && (kotlin.math.abs(nextBasis) > 1e-9 ||
                        (lot.rawQty > java.math.BigInteger.ZERO && nextRaw != java.math.BigInteger.ZERO))
                    if (terminalResidual6868) {
                        // V5.0.6899 — both legs ARE applied below and the
                        // residual is written off, so the totals stay whole.
                        val firstResidual7482 = reject(t, eventId, "TERMINAL_SELL_INCOMPLETE_LOT", skipped = false)
                        residualBasisWrittenOff6868 += nextBasis.coerceAtLeast(0.0)
                        residualLotCount6868 += 1
                        if (firstResidual7482) try {
                            ForensicLogger.lifecycle(
                                "JOURNAL_TERMINAL_SELL_RESIDUAL_WRITTEN_OFF_6868",
                                "economicEventId=$eventId positionId=${t.positionId} residualBasisSol=${"%.6f".format(nextBasis)} " +
                                    "residualRaw=$nextRaw gross=${"%.6f".format(gross)} basis=${"%.6f".format(basis)} " +
                                    "action=apply_both_legs_and_close_lot firstSeen=true",
                            )
                            PipelineHealthCollector.labelInc("JOURNAL_TERMINAL_SELL_RESIDUAL_WRITTEN_OFF_6868")
                        } catch (_: Throwable) {}
                    }
                    cash += (gross - fee)
                    openCost -= basis
                    realized += (gross - basis)
                    fees += fee
                    // V5.0.6980 — record what this side actually applied.
                    sellGross6980[t.positionId] = (sellGross6980[t.positionId] ?: 0.0) + gross
                    sellBasis6980[t.positionId] = (sellBasis6980[t.positionId] ?: 0.0) + basis
                    sellFee6980[t.positionId] = (sellFee6980[t.positionId] ?: 0.0) + fee
                    sellCount6980[t.positionId] = (sellCount6980[t.positionId] ?: 0) + 1
                    lot.basisSol = nextBasis
                    lot.rawQty = nextRaw
                    lot.displayQty = nextDisplay
                    if (terminalResidual6868) {
                        // The position is terminally closed on the ledger, so its residual
                        // basis is not open cost any more. Release it here instead of
                        // carrying a phantom open position for the rest of the replay.
                        // V5.0.8710 — kept by position: a sell of this position walked later is selling this residual.
                        if (nextBasis > 1e-9) writtenOffResidual8710[t.positionId] = Lot(nextBasis, nextRaw.max(java.math.BigInteger.ZERO), nextDisplay.coerceAtLeast(0.0))
                        openCost -= nextBasis.coerceAtLeast(0.0)
                        lot.basisSol = 0.0
                        lot.rawQty = java.math.BigInteger.ZERO
                        lot.displayQty = 0.0
                    }
                    if (side == "SELL" || lot.basisSol <= 1e-9) lots.remove(t.positionId)
                    if (side == "SELL") sells++ else partials++
                }
            }
        }

        if (openCost < -1e-9) {
            failures += "GLOBAL:NEGATIVE_OPEN_BASIS"
            try { PipelineHealthCollector.labelInc("JOURNAL_NEGATIVE_BASIS_INVARIANT_6647") } catch (_: Throwable) {}
        }
        // V5.0.6868 — report the residual as one readable line. Previously this
        // quantity was invisible: the sells carrying it were dropped entirely, and
        // what the operator saw instead was an unexplained multi-SOL split between
        // the ledger and the journal.
        if (residualLotCount6868 > 0) {
            val residualSig7482 = "$residualLotCount6868|${"%.9f".format(residualBasisWrittenOff6868)}"
            if (terminalResidualSummarySig7482.getAndSet(residualSig7482) != residualSig7482) try {
                ForensicLogger.lifecycle(
                    "JOURNAL_TERMINAL_RESIDUAL_SUMMARY_6868",
                    "lots=$residualLotCount6868 residualBasisSol=${"%.6f".format(residualBasisWrittenOff6868)} " +
                        "note=terminal_sells_left_basis_on_lot_applied_and_written_off summaryChanged=true",
                )
                PipelineHealthCollector.labelInc("JOURNAL_TERMINAL_RESIDUAL_LOTS_6868")
            } catch (_: Throwable) {}
        }

        // V5.0.7078 — say where the skipped SOL went, by reason, in the same
        // units ForensicReconciliation6635 reports its delta in. The operator's
        // 5.0.7072 device showed this walk at `ledger 19.2765 vs journal 11.9567`
        // while the canonical replay reported cashΔ=0.0000 on the same instant.
        // Two replays over one fact disagreeing by 7.3198 SOL is not an
        // accounting hole until something says which events account for it —
        // and if these lines sum to the delta, the delta is this walk's own
        // refusals and not a missing 7.3 SOL.
        if (skippedCashByReason7078.isNotEmpty()) {
            try {
                val skippedSig7482 = skippedCashByReason7078.entries
                    .sortedBy { it.key }
                    .joinToString("|") { (reason, cashSol) ->
                        reason + ":" + (skippedCountByReason7078[reason] ?: 0) + ":" +
                            "%.9f".format(cashSol) + ":" +
                            "%.9f".format(skippedRealizedByReason7078[reason] ?: 0.0)
                    }
                val skippedSummaryChanged7482 =
                    skippedEconomicsSummarySig7482.getAndSet(skippedSig7482) != skippedSig7482
                val detail7078 = skippedCashByReason7078.entries
                    .sortedByDescending { kotlin.math.abs(it.value) }
                    .take(6)
                    .joinToString(" ") { (reason, cashSol) ->
                        "$reason[n=${skippedCountByReason7078[reason] ?: 0} " +
                            "cash=${"%.6f".format(cashSol)} " +
                            "realized=${"%.6f".format(skippedRealizedByReason7078[reason] ?: 0.0)}]"
                    }
                if (skippedSummaryChanged7482) {
                    PipelineHealthCollector.labelInc("JOURNAL_SKIPPED_ECONOMICS_NAMED_7078")
                }
                // V5.0.7085 — split the two populations, because they answer
                // different questions and summing them hides both.
                //   PRE_ACCOUNTING_*  rows excluded before the walk ever saw
                //                     them. 7078 could not see these at all.
                //   everything else   rows that entered the body and were
                //                     refused by an invariant.
                val preKeys7085 = skippedCashByReason7078.keys.filter { it.startsWith("PRE_ACCOUNTING_") }
                val preCash7085 = preKeys7085.sumOf { skippedCashByReason7078[it] ?: 0.0 }
                val preCount7085 = preKeys7085.sumOf { skippedCountByReason7078[it] ?: 0 }
                val inBodyCash7085 = skippedCashByReason7078.entries
                    .filterNot { it.key.startsWith("PRE_ACCOUNTING_") }
                    .sumOf { it.value }
                if (skippedSummaryChanged7482) ForensicLogger.lifecycle(
                    "JOURNAL_SKIPPED_ECONOMICS_NAMED_7078",
                    "skippedEvents=$skippedEvents6899 " +
                        "skippedCashTotal=${"%.6f".format(skippedCashByReason7078.values.sum())} " +
                        "skippedRealizedTotal=${"%.6f".format(skippedRealizedByReason7078.values.sum())} " +
                        "preAccountingEvents=$preCount7085 " +
                        "preAccountingCash=${"%.6f".format(preCash7085)} " +
                        "inBodyCash=${"%.6f".format(inBodyCash7085)} " +
                        "byReason=$detail7078 " +
                        "read=preAccountingCash_plus_inBodyCash_should_equal_the_6635_ledger_minus_journal_cash_delta",
                )
            } catch (_: Throwable) {}
        }

        // V5.0.8563 — the acceptance FAIL witness names what the replay skipped (8562 smoke: accounting FAILED with every
        // delta 0 and no receipt in flight; the reason lived only in a logcat line the CI log never carries).
        lastSkipped8563 = if (skippedEvents6899 == 0) "-" else skippedCountByReason7078.entries.joinToString(",") { (r, n) ->
            "$r=$n[${skippedSample8563[r] ?: "?"}]" }.take(400)
        val equity = cash + openCost
        val result = ReplayResult(
            cashSol = cash,
            realizedPnlSol = realized,
            openCostBasisSol = openCost,
            feesSol = fees,
            equitySol = equity,
            startingCashSol = startingSol,
            paperRows = totalRows,
            paperBuys = buys,
            paperSells = sells,
            paperPartialSells = partials,
            emittedAtMs = System.currentTimeMillis(),
            reconciled = failures.isEmpty(),
            totalsComplete6899 = skippedEvents6899 == 0,
            invariantFailures = failures.toList(),
            openRawQtyByPosition = lots.mapValues { it.value.rawQty },
            openBasisByPosition = lots.mapValues { it.value.basisSol },
            sellGrossByPosition6980 = sellGross6980.toMap(),
            sellBasisByPosition6980 = sellBasis6980.toMap(),
            sellFeeByPosition6980 = sellFee6980.toMap(),
            sellCountByPosition6980 = sellCount6980.toMap(),
            journalRevision8358 = memoRevision8372,  // Exact validated-history frame, never the pre-wait request revision.
        )
        // A journal mutation during the walk requires another pass; do not install that walk as a reusable memo.
        if (TradeHistoryStore.journalRevision7343() == memoRevision8372) {
            replayMemo8372.publish(memoKey7343, memoRevision8372, result)
        }

        publishLedgerDivergence7343(cash, totalRows, buys, sells, partials)

        return result
    }

    /** V5.0.7343 — the ledger-vs-journal comparison, run on every replay call
     *  including a reused one, because ledger cash can move without a journal row. */
    private fun publishLedgerDivergence7343(cash: Double, totalRows: Int, buys: Int, sells: Int, partials: Int) {
        try {
            // Whole-history replay includes owned treasury cash; compare the same basis from one ledger instant.
            val ledger9324 = PaperAccountLedger6430.snapshotAtomic6643()
            val ledgerCash = ledger9324.cashSol + ledger9324.treasurySol
            val delta = ledgerCash - cash
            ledgerDivergenceLast.set(delta)
            // V5.0.6751 §LEGACY_DIVERGENCE_SUPERSEDED_BY_CANONICAL — operator
            // diagnostic Feb 2026:
            //   > "Canonical correctness balances exactly: replay has
            //   >  cashΔ=0, realizedΔ=0, openCostΔ≈0. Yet the older
            //   >  forensic reconciler reports wallet 20.376 vs
            //   >  expected ≤15.263 ... 2,692 PAPER_LEDGER_VS_JOURNAL
            //   >  _DIVERGENCE events ... six execution attempts were
            //   >  still blocked by PAPER_LEDGER_DIVERGENCE_6731. So
            //   >  stale/noncanonical accounting diagnostics are still
            //   >  leaking into execution authority."
            // The V5.0.6619 journal replay is a whole-history walk; a
            // V5.0.6464 canonical replay is the authoritative same-
            // revision snapshot. When the canonical replay reports
            // clean (cash/realized/open-cost deltas all within tolerance
            // AND no revision race), the older whole-history divergence
            // is superseded — do NOT emit the divergence label or drive
            // the guard from it. Emit a dedicated superseded label so
            // the operator can measure the frequency.
            val canonicalSupersedes6751 = try {
                val p = com.lifecyclebot.engine.truth.CanonicalPaperReplay6464.lastParity()
                p != null && p.provenanceComplete9324 && !p.revisionRaceObserved &&
                    kotlin.math.abs(p.cashDelta) <= 0.001 &&
                    kotlin.math.abs(p.realizedDelta) <= 0.001 &&
                    kotlin.math.abs(p.openCostDelta) <= 0.01
            } catch (_: Throwable) { false }
            if (kotlin.math.abs(delta) > 0.001 && !canonicalSupersedes6751) {
                PipelineHealthCollector.labelInc("PAPER_LEDGER_VS_JOURNAL_DIVERGENCE_6619")
                ForensicLogger.lifecycle(
                    "PAPER_LEDGER_VS_JOURNAL_DIVERGENCE_6619",
                    "ledgerCash=${"%.6f".format(ledgerCash)} journalCash=${"%.6f".format(cash)} " +
                        "delta=${"%.6f".format(delta)} paperRows=$totalRows buys=$buys sells=$sells partials=$partials " +
                        "action=fail_closed_retain_last_reconciled_account",
                )
            } else if (kotlin.math.abs(delta) > 0.001 && canonicalSupersedes6751) {
                PipelineHealthCollector.labelInc("PAPER_LEDGER_VS_JOURNAL_DIVERGENCE_SUPERSEDED_BY_CANONICAL_6751")
            } else {
                PipelineHealthCollector.labelInc("PAPER_LEDGER_JOURNAL_PARITY_HEALTHY_6619")
            }
        } catch (_: Throwable) {}

    }

    /**
     * V5.0.8760 — a terminal (partial = false) receipt closes the position: nothing remains. Receipts written before 8760
     * carried the original buy amount as the pre-sell state, so a final sell after partials read remainingQty > 0 and was
     * rejected here forever (repairConfirmedLiveJournals8422 retried the same 64 rows each pass). Their cost allocation
     * (cost x sold / original) is the proportional basis the partials also used, so they project as the close they were.
     */
    internal fun terminalRemainder8760(e: EconomicEventSchema6464.Sell): java.math.BigInteger =
        if (e.partial) e.remainingQty else java.math.BigInteger.ZERO

    /** Pure projection. Requires a signed, confirmed receipt and the same canonical position, never a ticker/latest buy. */
    internal fun confirmedSellTrade8422(e: EconomicEventSchema6464.Sell, p: CanonicalPositionAuthority6441.Position): Trade? {
        if (e.mode != "live" || p.mode != "live" || e.confirmedSignature8422.isBlank() ||
            e.positionId != p.positionId || e.mint != p.mint || e.soldQty.signum() <= 0 ||
            e.remainingQty.signum() < 0 || e.soldQty + e.remainingQty > p.originalQtyRaw ||
            (e.partial && e.remainingQty.signum() <= 0) || p.quantityScale !in 0..18 ||   // V5.0.8760 — see terminalRemainder8760
            !p.entryPriceUsd.isFinite() || p.entryPriceUsd <= 0.0 ||
            !e.allocatedCostBasisSol.isFinite() || e.allocatedCostBasisSol <= 0.0 ||
            !e.grossProceedsSol.isFinite() || e.grossProceedsSol < 0.0 ||
            !e.exitFeesSol.isFinite() || e.exitFeesSol < 0.0) return null
        val grossPnl = e.grossProceedsSol - e.allocatedCostBasisSol
        val netPnl = grossPnl - e.exitFeesSol
        val qty = e.soldQty.toBigDecimal().movePointLeft(p.quantityScale).toDouble()
        val px = if (e.solUsdAtExit.isFinite() && e.solUsdAtExit > 0.0 && qty > 0.0)
            e.grossProceedsSol * e.solUsdAtExit / qty else 0.0 // unknown, never a fabricated exit mark
        return Trade(side = if (e.partial) "PARTIAL_SELL" else "SELL", mode = "live",
            sol = e.grossProceedsSol, price = px, ts = e.atMs, reason = e.exitReason8422,
            pnlSol = grossPnl, pnlPct = grossPnl / e.allocatedCostBasisSol * 100.0,
            feeSol = e.exitFeesSol, netPnlSol = netPnl, sig = e.confirmedSignature8422,
            tradingMode = p.lane, mint = e.mint, proofState = "LIVE_FINALIZED", positionId = p.positionId,
            entryTsMs = p.openedAtMs, entryPriceSnapshot = p.entryPriceUsd,
            entryCostSol = e.allocatedCostBasisSol, soldCostBasisSol = e.allocatedCostBasisSol,
            entryQtyToken = p.originalQtyRaw.toBigDecimal().movePointLeft(p.quantityScale).toDouble(),
            soldQtyToken = qty, remainingQtyToken = terminalRemainder8760(e).toBigDecimal().movePointLeft(p.quantityScale).toDouble(),
            entryRawQty = p.originalQtyRaw, canonicalConsumedRaw = e.soldQty, remainingRawQty = terminalRemainder8760(e),
            entryDecimals = p.tokenDecimals, tokenDecimals = p.quantityScale,
            entryPriceSource = p.entryPriceSource, entryPoolAddress = p.entryPoolAddress,
            grossProceedsSol = e.grossProceedsSol, economicEventId = e.idempotencyKey)
    }

    fun projectConfirmedSell8422(e: EconomicEventSchema6464.Sell) {
        val p = CanonicalPositionAuthority6441.getPosition(e.positionId) ?: return
        val row = confirmedSellTrade8422(e, p) ?: return
        TradeHistoryStore.recordTrade(row)
    }

    /** Retry missing journal projections from durable signed receipts. Never reconstruct legacy verification. */
    private fun repairConfirmedLiveJournals8422() {
        EconomicEventSchema6464.snapshot().asSequence().filterIsInstance<EconomicEventSchema6464.Sell>()
            .filter { it.mode == "live" && it.confirmedSignature8422.isNotBlank() }
            .filter { !TradeHistoryStore.isDurableEconomicEvent7371("CHAIN_SELL_8422|${it.mint}|${it.confirmedSignature8422}") }
            .take(64).forEach { projectConfirmedSell8422(it) }
    }

    const val ORPHAN_WRITE_OFF_REASON_8765 = "ORPHANED_LOT_WRITTEN_OFF_8765"

    /** Pure (V5.0.8765): a 6662 orphan row — the legacy refund or the 8765 write-off — is bookkeeping, not a sale. */
    internal fun orphanRow8765(economicEventId: String): Boolean =
        economicEventId.startsWith("PAPER6619:ORPHAN_REFUND:") || economicEventId.startsWith("PAPER6619:ORPHAN_WRITE_OFF_8765:")

    /**
     * V5.0.6662 — settle durable journal lots whose canonical position was
     * deliberately removed by an earlier Stop/restart implementation.
     */
    @Synchronized
    fun repairOrphanedOpenLots6662(): Int {
        repairConfirmedLiveJournals8422()
        return CanonicalPaperTransaction6486.onRepairedHistory9725 { settleOrphanedLots9725() } ?: run {
            try { PipelineHealthCollector.labelInc("ORPHAN_REPAIR_WAITS_FOR_HISTORY_9725") } catch (_: Throwable) {}
            0
        }
    }

    private fun settleOrphanedLots9725(): Int {
        val replay = replay()
        if (replay.openBasisByPosition.isEmpty()) return 0
        val allBuys6697 = try {
            TradeHistoryStore.getAllValidTradesSnapshot(limit = 20_000)
                .asSequence()
                .filter { it.mode.equals("paper", true) && it.side.equals("BUY", true) }
                .filter { it.positionId.isNotBlank() }
                .sortedBy { it.ts }
                .toList()
        } catch (_: Throwable) { emptyList() }
        val nativeBuyPositions6697 = allBuys6697.asSequence()
            .filterNot { it.reason.contains("CROSS_ASSET_CANONICAL_OPEN_6659", ignoreCase = true) }
            .map { it.positionId }
            .toSet()
        val buys = allBuys6697
            .filterNot {
                it.reason.contains("CROSS_ASSET_CANONICAL_OPEN_6659", ignoreCase = true) &&
                    it.positionId in nativeBuyPositions6697
            }
            .groupBy { it.positionId }
        var repaired = 0
        // V5.0.7360 — journal rows per position, read once for the receipt rebuild.
        val journalSellsByPosition7360: Map<String, List<Trade>> = try {
            TradeHistoryStore.getAllValidTradesSnapshot(limit = 20_000)
                .asSequence()
                .filter { it.mode.equals("paper", true) && it.positionId.isNotBlank() }
                .filter { it.side.equals("SELL", true) || it.side.equals("PARTIAL_SELL", true) }
                .groupBy { it.positionId }
        } catch (_: Throwable) { emptyMap() }
        val paperSellReceipts7360: Map<String, List<EconomicEventSchema6464.Sell>> = try {
            EconomicEventSchema6464.snapshot()
                .asSequence()
                .filterIsInstance<EconomicEventSchema6464.Sell>()
                .filter { it.mode.equals("paper", true) && it.positionId.isNotBlank() }
                .groupBy { it.positionId }
        } catch (_: Throwable) { emptyMap() }
        replay.openBasisByPosition.forEach { (positionId, basis) ->
            if (!basis.isFinite() || basis <= 1e-9) return@forEach
            val canonical = try { CanonicalPositionAuthority6441.getPosition(positionId) } catch (_: Throwable) { null }
            if (canonical != null) {
                // V5.0.7360 — the ledger CLOSED this position and credited its
                // proceeds, but the journal never received the closing row(s):
                // written-then-dropped at TradeHistoryStore.recordTrade, or never
                // written after the ledger commit. ~139 such lots held the journal
                // 43 SOL short of the ledger on 5.0.7354 and blocked every hero
                // publish. Operator-approved: rebuild from the ledger's receipts.
                if (canonical.lifecycle == CanonicalPositionAuthority6441.Lifecycle.CLOSED) {
                    if (rebuildClosedLotFromReceipts7360(
                            positionId, basis,
                            replay.openRawQtyByPosition[positionId] ?: java.math.BigInteger.ZERO,
                            buys[positionId].orEmpty(),
                            paperSellReceipts7360[positionId].orEmpty(),
                            journalSellsByPosition7360[positionId].orEmpty(),
                            canonical,
                        )
                    ) repaired++
                    return@forEach
                } else if (canonical.lifecycle != CanonicalPositionAuthority6441.Lifecycle.QUARANTINED) {
                    // V5.0.7367 — a journal-open lot whose canonical row is not CLOSED
                    // (OPEN/PARTIALLY_CLOSED with no quantity, PENDING_ENTRY) left no trace.
                    try { PipelineHealthCollector.labelInc("JOURNAL_OPEN_LOT_CANONICAL_NOT_CLOSED_7367_${canonical.lifecycle}") } catch (_: Throwable) {}
                    return@forEach
                }
                // V5.0.8765 — a QUARANTINED paper lot is never sold (nothing tracks it again): it is written off below like a
                // removed one, so the journal closes it and the canonical/journal quantity check stops blocking reconcile.
            }
            val positionBuys = buys[positionId].orEmpty()
            val seed = positionBuys.firstOrNull() ?: return@forEach
            val newestBuyAt = positionBuys.maxOfOrNull { it.ts } ?: 0L
            if (System.currentTimeMillis() - newestBuyAt < 10_000L) return@forEach
            val raw = replay.openRawQtyByPosition[positionId] ?: java.math.BigInteger.ZERO
            if (raw.signum() <= 0 || seed.mint.isBlank() ||
                !(seed.entryPriceSnapshot.isFinite() && seed.entryPriceSnapshot > 0.0) &&
                !(seed.price.isFinite() && seed.price > 0.0)) return@forEach
            // V5.0.7367 — the refund id was fixed per position, so a refund written
            // when the lot looked different (earlier replay rules) was rejected by
            // today's replay (basis/qty exceed the lot, or its SELL fill slot taken)
            // and could never be re-sized: ~29 lots stayed journal-open, and the
            // ledger stamp made every later pass skip them (7050). Keying the id on
            // the lot's CURRENT raw quantity and basis writes one correctly sized row
            // for a changed lot and stays idempotent for an unchanged one.
            // V5.0.8765 §A_LOT_THAT_LEFT_THE_BOOKS_IS_A_LOSS — code audit (accounting 1): this refunded the lot AT COST (proceeds =
            // basis, zero PnL) so the journal agreed with a ledger identity rebuild that had refunded the same basis as cash: a
            // removed or quarantined position, whatever it was worth, became cash. It is now a zero-proceeds loss (the
            // canonical zero-proceeds row TradeHistoryStore accepts), and the ledger writes the same basis off (6508).
            val eventId = "PAPER6619:ORPHAN_WRITE_OFF_8765:$positionId:r$raw:b${(basis * 1e9).toLong()}"
            val priorSells7367 = journalSellsByPosition7360[positionId].orEmpty()
            if (priorSells7367.any { orphanRow8765(it.economicEventId) && it.economicEventId.contains(":$positionId:") && it.economicEventId != eventId }) {
                try { PipelineHealthCollector.labelInc("JOURNAL_ORPHAN_REFUND_SUPERSEDED_7367") } catch (_: Throwable) {}
            }
            // A rejected earlier row still holds its SELL fill index; take the next one.
            val nextSequence7367 = (priorSells7367.maxOfOrNull { it.partialSequence } ?: -1L) + 1L
            val scale = seed.tokenDecimals.takeIf { it in 0..18 }
                ?: seed.entryDecimals.coerceIn(0, 18)
            val displayQty = try {
                raw.toBigDecimal().movePointLeft(scale).toDouble()
            } catch (_: Throwable) { 0.0 }

            // V5.0.7050 — honour the verdict. This orphan refund keys on a
            // deterministic eventId, so every replay re-attempted the identical
            // refund and relied on TradeHistoryStore's dedupe to absorb it.
            // See CanonicalPaperTransaction6486.quantityReconcile6666 for the
            // full note on why the duplicate counters read 1244 against 169.
            if (PaperEconomicAtomicCommit6632.stampLedger(
                    eventId, seed.mint, PaperEconomicAtomicCommit6632.Side.SELL,
                    "JournalEconomicReplay6619.orphanRefund6662",
                ) == PaperEconomicAtomicCommit6632.Verdict.DUPLICATE_IGNORED
            ) {
                // V5.0.7371 — the stamp is taken before the (asynchronous) journal
                // write, so a write that never landed left the refund marked done
                // and the lot journal-open forever (1944 skips on 5.0.7368). Only a
                // durably written refund is skipped; an unlanded one is written again.
                if (TradeHistoryStore.isDurableEconomicEvent7371(eventId)) {
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("ATOMIC_COMMIT_REPAIR_SKIPPED_ALREADY_STAMPED_7050") } catch (_: Throwable) {}
                    return@forEach
                }
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("JOURNAL_ORPHAN_REFUND_REWRITE_UNLANDED_7371") } catch (_: Throwable) {}
            }
            TradeHistoryStore.recordTrade(Trade(
                side = "SELL", mode = "paper", sol = 0.0,
                price = 0.0,
                ts = System.currentTimeMillis(),
                reason = ORPHAN_WRITE_OFF_REASON_8765,
                pnlSol = -basis, pnlPct = -100.0, feeSol = 0.0, netPnlSol = -basis,
                tradingMode = seed.tradingMode, tradingModeEmoji = seed.tradingModeEmoji,
                mint = seed.mint, proofState = AccountingCorrection9865.PAPER_PROOF,
                positionId = positionId, entryTsMs = seed.entryTsMs.takeIf { it > 0L } ?: seed.ts,
                entryPriceSnapshot = seed.entryPriceSnapshot.takeIf { it.isFinite() && it > 0.0 }
                    ?: seed.price,
                entryQtyToken = positionBuys.sumOf { it.entryQtyToken.coerceAtLeast(0.0) },
                entryCostSol = basis, entryDecimals = scale,
                soldQtyToken = displayQty, remainingQtyToken = 0.0,
                entryRawQty = positionBuys.fold(java.math.BigInteger.ZERO) { acc, row -> acc + row.entryRawQty },
                canonicalConsumedRaw = raw, remainingRawQty = java.math.BigInteger.ZERO,
                tokenDecimals = scale, soldCostBasisSol = basis,
                grossProceedsSol = 0.0, economicEventId = eventId,
                partialSequence = nextSequence7367,
            ))
            repaired++
            try {
                PipelineHealthCollector.labelInc("JOURNAL_ORPHAN_LOT_WRITTEN_OFF_8765")
                ForensicLogger.lifecycle(
                    "JOURNAL_ORPHAN_LOT_WRITTEN_OFF_8765",
                    "positionId=${positionId.take(24)} mint=${seed.mint.take(10)} basis=${"%.6f".format(basis)} action=durable_zero_proceeds_loss",
                )
            } catch (_: Throwable) {}
        }
        return repaired
    }

    /**
     * V5.0.7360 — project the ledger's own sale receipts for a CLOSED position
     * into ONE terminal journal row that closes exactly what the journal still
     * holds open. Cash is credited with the receipts' real proceeds net of fees,
     * so journal cash and open cost converge on the ledger; the open lot's own
     * basis is released so the lot closes without a residual.
     *
     * Conservative by construction — returns false and changes nothing when:
     *  - the receipts carry no terminal (non-partial) sale;
     *  - a journal sell row for this position has no matching receipt key (the
     *    receipt/journal identities disagree, so a rebuild could double-count);
     *  - every receipt is already journaled (the journal row exists and the
     *    replay rejected it; adding another would not be a repair);
     *  - the position has no BUY row to prove the entry.
     * Idempotent: the row's event id is derived from the terminal receipt, and
     * TradeHistoryStore acknowledges a durable event id without writing twice.
     */
    const val REBUILD_RECEIPT_GRACE_MS_8579 = 90_000L

    /**
     * Pure (V5.0.8929): do receipts of [soldQty] raw tokens at [allocatedBasis] SOL of cost sell exactly an open lot of [openRaw]
     * raw tokens and [openBasis] SOL? Tokens must match to the raw unit; cost within 1e-9 SOL or 0.01 % of the lot.
     */
    fun receiptsMatchLot8929(soldQty: List<java.math.BigInteger>, allocatedBasis: List<Double>, openRaw: java.math.BigInteger, openBasis: Double): Boolean {
        if (soldQty.isEmpty() || soldQty.size != allocatedBasis.size || soldQty.any { it.signum() <= 0 } ||
            allocatedBasis.any { !it.isFinite() || it <= 0.0 } ||
            openRaw.signum() <= 0 || !openBasis.isFinite() || openBasis <= 0.0) return false
        if (soldQty.fold(java.math.BigInteger.ZERO) { a, b -> a + b } != openRaw) return false
        val basis = allocatedBasis.sum()
        return basis.isFinite() && kotlin.math.abs(basis - openBasis) <= maxOf(1e-9, openBasis * 1e-4)
    }

    /** Pure (V5.0.8579): a terminal receipt old enough that its own journal row is not merely still on its way. */
    fun receiptSettled8579(receiptAtMs: Long, nowMs: Long): Boolean =
        receiptAtMs > 0L && nowMs - receiptAtMs >= REBUILD_RECEIPT_GRACE_MS_8579

    /** Pure (V5.0.8579): two journal rows of one fill — same quantity, proceeds and basis (the second adds no economics). */
    fun sameEconomics8579(a: com.lifecyclebot.data.Trade, b: com.lifecyclebot.data.Trade): Boolean {
        fun close(x: Double, y: Double) = (x.isFinite() && y.isFinite() && kotlin.math.abs(x - y) <= 1e-9) || (!x.isFinite() && !y.isFinite())
        return a.positionId == b.positionId && a.side.equals(b.side, true) && a.canonicalConsumedRaw == b.canonicalConsumedRaw &&
            close(a.grossProceedsSol.takeIf { it > 0.0 } ?: a.sol, b.grossProceedsSol.takeIf { it > 0.0 } ?: b.sol) &&
            close(a.soldCostBasisSol, b.soldCostBasisSol) && close(a.feeSol, b.feeSol)
    }

    private fun rebuildClosedLotFromReceipts7360(
        positionId: String,
        openBasis: Double,
        openRaw: java.math.BigInteger,
        positionBuys: List<Trade>,
        receipts: List<EconomicEventSchema6464.Sell>,
        journalSells: List<Trade>,
        canonical: CanonicalPositionAuthority6441.Position?,
    ): Boolean {
        val allJournalSells7367 = journalSells
        fun skip(reason: String): Boolean {
            try { PipelineHealthCollector.labelInc("JOURNAL_RECEIPT_REBUILD_SKIPPED_7360_$reason") } catch (_: Throwable) {}
            return false
        }
        val seed = positionBuys.firstOrNull() ?: return skip("NO_BUY_ROW")
        // V5.0.8585b — a missing EconomicEventSchema receipt (recordSell swallowed under memory
        // pressure at CanonicalPaperTerminalBridge6469) must not strand a ledger-closed lot
        // journal-open forever. Reconcile from the authoritative canonical CLOSED position instead.
        val terminal = receipts.firstOrNull { !it.partial }
            ?: return rebuildClosedLotFromCanonical8585(positionId, openBasis, openRaw, positionBuys, allJournalSells7367, canonical)
        // V5.0.8579 — the real closing row lands milliseconds after its receipt, on the caller's own thread; this rebuild runs
        // on the reconcile thread every 30 s and read the journal snapshot in that gap, so it wrote a second SELL for the same
        // receipt (DUPLICATE_FILL_INDEX on every later replay). A lot is rebuilt only once its terminal receipt is older than
        // [REBUILD_RECEIPT_GRACE_MS_8579] and its row's journal write is not in flight; 7360's lots were journal-short for hours.
        if (!receiptSettled8579(terminal.atMs, System.currentTimeMillis())) return skip("RECEIPT_YOUNG_8579")
        if (receipts.any { TradeHistoryStore.isEconomicEventWriteInFlight8579(it.idempotencyKey) }) return skip("JOURNAL_WRITE_IN_FLIGHT_8579")
        // V5.0.9725 — the sale's own row is on disk: the replay this pass read is older than it. A second row is no repair.
        if (TradeHistoryStore.isDurableEconomicEvent7371(terminal.idempotencyKey)) return skip("TERMINAL_ALREADY_DURABLE_9725")
        val receiptKeys = receipts.map { it.idempotencyKey }.toSet()
        if (receiptKeys.size != receipts.size || receipts.any { it.idempotencyKey.isBlank() ||
                !it.grossProceedsSol.isFinite() || it.grossProceedsSol < 0.0 || !it.exitFeesSol.isFinite() ||
                it.exitFeesSol < 0.0 || it.exitFeesSol > it.grossProceedsSol + 1e-9 })
            return skip("RECEIPT_ECONOMICS_UNPROVEN_9865")
        val receiptById = receipts.associateBy { it.idempotencyKey }
        // Only a prior exact journal partial can be subtracted from the remaining receipts.
        // A repair projection is not a source receipt and must not be used as one.
        val journalSells = journalSells.filterNot { orphanRow8765(it.economicEventId) }
        if (journalSells.any { row ->
                val receipt = receiptById[row.economicEventId]
                receipt == null || !receipt.partial || !row.side.equals("PARTIAL_SELL", true) ||
                    AccountingCorrection9865.isCorrection(row) ||
                    row.positionId != receipt.positionId || row.mint != receipt.mint ||
                    row.canonicalConsumedRaw != receipt.soldQty ||
                    !row.soldCostBasisSol.isFinite() || kotlin.math.abs(row.soldCostBasisSol - receipt.allocatedCostBasisSol) > 1e-8 ||
                    !row.grossProceedsSol.isFinite() || kotlin.math.abs(row.grossProceedsSol - receipt.grossProceedsSol) > 1e-8 ||
                    !row.feeSol.isFinite() || kotlin.math.abs(row.feeSol - receipt.exitFeesSol) > 1e-8
            } || journalSells.map { it.economicEventId }.toSet().size != journalSells.size) {
            return skip("JOURNAL_ROW_WITHOUT_RECEIPT")
        }
        // A terminal SELL row already in the journal owns this position's SELL fill
        // index; a second one would be rejected as DUPLICATE_FILL_INDEX.
        if (journalSells.any { it.side.equals("SELL", true) }) return skip("TERMINAL_ALREADY_JOURNALED")
        val journaled = journalSells.map { it.economicEventId }.toSet()
        val missing = receipts.filter { it.idempotencyKey !in journaled }
        if (missing.isEmpty()) return skip("ALL_RECEIPTS_JOURNALED")
        val gross = missing.sumOf { it.grossProceedsSol.coerceAtLeast(0.0) }
        val fees = missing.sumOf { it.exitFeesSol.coerceAtLeast(0.0) }
        if (!gross.isFinite() || !fees.isFinite()) return skip("NON_FINITE_RECEIPT")
        // V5.0.8929 — the receipts rebuilt must be the sale of exactly this open lot: their tokens the lot's tokens and their
        // allocated cost the lot's cost. Before 8929 the unjournaled receipts' proceeds were set against the lot's remaining
        // basis whatever they had sold, so a lot of a few tokens could book a much larger sale's proceeds (22 Nov 04:08 rebuilt
        // rows: 7GCihg 0.0171 SOL basis -> 0.218 SOL back, +1,174 %; CTg3Zg 0.0123 -> 0.165; 89dGsH 0.0303 -> 0.390), the
        // "1000 %" paper crypto rows the CRYPTO_SPOT paper record then carried. A lot the receipts do not match exactly stays
        // as it is, counted.
        if (!receiptsMatchLot8929(missing.map { it.soldQty }, missing.map { it.allocatedCostBasisSol }, openRaw, openBasis))
            return skip("RECEIPT_LOT_MISMATCH_8929")
        val pnl = gross - openBasis - fees
        val scale = seed.tokenDecimals.takeIf { it in 0..18 } ?: seed.entryDecimals.coerceIn(0, 18)
        val displayQty = try { openRaw.toBigDecimal().movePointLeft(scale).toDouble() } catch (_: Throwable) { 0.0 }
        val entryPx = seed.entryPriceSnapshot.takeIf { it.isFinite() && it > 0.0 }
            ?: seed.price.takeIf { it.isFinite() && it > 0.0 } ?: return skip("NO_ENTRY_PRICE")
        // The ledger already committed these receipts. Rebuilding their journal
        // projection needs the matching witness for this derived event ID; without
        // it insertTradeAsync rejects every rebuild as JOURNAL_WITHOUT_LEDGER.
        if (receipts.any { !it.mode.equals("paper", true) || it.positionId != positionId || it.mint != seed.mint }) {
            return skip("RECEIPT_IDENTITY_MISMATCH_7858")
        }
        val rebuiltEventId7858 = "REBUILT7360:${terminal.idempotencyKey}"
        if (TradeHistoryStore.isDurableEconomicEvent7371(rebuiltEventId7858)) return skip("REBUILD_ALREADY_DURABLE_7858")
        PaperEconomicAtomicCommit6632.stampLedger(
            rebuiltEventId7858, seed.mint, PaperEconomicAtomicCommit6632.Side.SELL,
            "JournalEconomicReplay6619.receiptProjection7858",
        )
        TradeHistoryStore.recordTrade(Trade(
            side = "SELL", mode = "paper", sol = gross,
            price = 0.0, // Accounting correction, not a reconstructed market fill.
            ts = terminal.atMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
            reason = "JOURNAL_REBUILT_FROM_RECEIPT_7360",
            pnlSol = pnl, pnlPct = if (openBasis > 0.0) (pnl / openBasis) * 100.0 else 0.0,
            feeSol = fees, netPnlSol = pnl,
            tradingMode = seed.tradingMode, tradingModeEmoji = seed.tradingModeEmoji,
            mint = seed.mint, proofState = AccountingCorrection9865.PAPER_PROOF,
            positionId = positionId, entryTsMs = seed.entryTsMs.takeIf { it > 0L } ?: seed.ts,
            entryPriceSnapshot = entryPx,
            entryCostSol = openBasis, entryDecimals = scale,
            soldQtyToken = displayQty, remainingQtyToken = 0.0,
            canonicalConsumedRaw = openRaw, remainingRawQty = java.math.BigInteger.ZERO,
            tokenDecimals = scale, soldCostBasisSol = openBasis,
            grossProceedsSol = gross, economicEventId = rebuiltEventId7858,
            partialSequence = (allJournalSells7367.maxOfOrNull { it.partialSequence } ?: -1L) + 1L,
        ))
        try {
            PipelineHealthCollector.labelInc("JOURNAL_RECEIPT_REBUILD_ENQUEUED_7858")
            ForensicLogger.lifecycle(
                "JOURNAL_RECEIPT_REBUILD_ENQUEUED_7858",
                "positionId=${positionId.take(24)} mint=${seed.mint.take(10)} receipts=${missing.size} " +
                    "gross=${"%.6f".format(gross)} fees=${"%.6f".format(fees)} basis=${"%.6f".format(openBasis)} " +
                    "pnl=${"%+.6f".format(pnl)} action=terminal_row_from_ledger_receipts",
            )
        } catch (_: Throwable) {}
        return true
    }

    /**
     * V5.0.8585b — reconcile a ledger-CLOSED lot to the journal when its EconomicEventSchema sell
     * receipt is MISSING. The receipt-based rebuild [rebuildClosedLotFromReceipts7360] bails
     * NO_TERMINAL_RECEIPT and the lot stays journal-open forever: that is the persistent PAPER
     * ledger-vs-journal witness leak (accountingStatus=FAILED, ~0.1 SOL, builds 8566-8585). A receipt
     * can be lost when CanonicalPaperTerminalBridge6469's EconomicEventSchema6464.recordSell is
     * swallowed under memory pressure — but the canonical CLOSED position is authoritative settlement
     * (the ledger already credited its proceeds), so project the terminal journal row straight from it.
     * Idempotent (deterministic id + durable check), fill-index-safe (never writes if a terminal SELL is
     * already journalled), and grace-guarded on the position's own close time so a real in-flight closing
     * row is never duplicated.
     */
    private fun rebuildClosedLotFromCanonical8585(
        positionId: String,
        openBasis: Double,
        openRaw: java.math.BigInteger,
        positionBuys: List<Trade>,
        allJournalSells7367: List<Trade>,
        canonical: CanonicalPositionAuthority6441.Position?,
    ): Boolean {
        fun skip(reason: String): Boolean {
            try { PipelineHealthCollector.labelInc("JOURNAL_RECEIPT_REBUILD_SKIPPED_7360_$reason") } catch (_: Throwable) {}
            return false
        }
        val pos = canonical ?: return skip("NO_TERMINAL_RECEIPT")
        if (pos.lifecycle != CanonicalPositionAuthority6441.Lifecycle.CLOSED) return skip("CANON_NOT_CLOSED_8585")
        if (!pos.realizedProceedsSol.isFinite() || !pos.feesSol.isFinite()) return skip("CANON_NON_FINITE_8585")
        // Wait out any real closing row still in flight before synthesising from canonical.
        if (!receiptSettled8579(pos.lastMutationMs, System.currentTimeMillis())) return skip("CANON_CLOSE_YOUNG_8585")
        // A terminal SELL already journalled owns this position's fill index; never write a second.
        if (allJournalSells7367.any { it.side.equals("SELL", true) && !orphanRow8765(it.economicEventId) }) {
            return skip("TERMINAL_ALREADY_JOURNALED")
        }
        val seed = positionBuys.firstOrNull() ?: return skip("NO_BUY_ROW")
        val residual = ResidualJournalProjection9865.remainder(pos, openRaw, openBasis, positionBuys,
            allJournalSells7367.filterNot { orphanRow8765(it.economicEventId) })
            ?: return skip("CANON_RESIDUAL_LINEAGE_UNPROVEN_9865")
        val gross = residual.gross
        val fees = residual.fees
        val scale = pos.quantityScale
        val displayQty = try { openRaw.toBigDecimal().movePointLeft(scale).toDouble() } catch (_: Throwable) { 0.0 }
        val entryPx = seed.entryPriceSnapshot.takeIf { it.isFinite() && it > 0.0 }
            ?: seed.price.takeIf { it.isFinite() && it > 0.0 } ?: return skip("NO_ENTRY_PRICE")
        val pnl = gross - openBasis - fees
        val rebuiltEventId8585 = "REBUILT7360CANON8585:$positionId:r$openRaw:b${(openBasis * 1e9).toLong()}"
        if (TradeHistoryStore.isDurableEconomicEvent7371(rebuiltEventId8585)) return skip("CANON_REBUILD_ALREADY_DURABLE_8585")
        PaperEconomicAtomicCommit6632.stampLedger(
            rebuiltEventId8585, seed.mint, PaperEconomicAtomicCommit6632.Side.SELL,
            "JournalEconomicReplay6619.canonicalProjection8585",
        )
        TradeHistoryStore.recordTrade(Trade(
            side = "SELL", mode = "paper", sol = gross,
            price = 0.0, // Canonical wallet economics provide no market execution price.
            ts = pos.lastMutationMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
            reason = "JOURNAL_REBUILT_FROM_CANONICAL_8585",
            pnlSol = pnl, pnlPct = if (openBasis > 0.0) (pnl / openBasis) * 100.0 else 0.0,
            feeSol = fees, netPnlSol = pnl,
            tradingMode = seed.tradingMode, tradingModeEmoji = seed.tradingModeEmoji,
            mint = seed.mint, proofState = AccountingCorrection9865.PAPER_PROOF,
            positionId = positionId, entryTsMs = seed.entryTsMs.takeIf { it > 0L } ?: seed.ts,
            entryPriceSnapshot = entryPx,
            entryCostSol = openBasis, entryDecimals = scale,
            soldQtyToken = displayQty, remainingQtyToken = 0.0,
            canonicalConsumedRaw = openRaw, remainingRawQty = java.math.BigInteger.ZERO,
            tokenDecimals = scale, soldCostBasisSol = openBasis,
            grossProceedsSol = gross, economicEventId = rebuiltEventId8585,
            partialSequence = (allJournalSells7367.maxOfOrNull { it.partialSequence } ?: -1L) + 1L,
        ))
        try {
            PipelineHealthCollector.labelInc("JOURNAL_CANONICAL_REBUILD_ENQUEUED_8585")
            ForensicLogger.lifecycle(
                "JOURNAL_CANONICAL_REBUILD_ENQUEUED_8585",
                "positionId=${positionId.take(24)} mint=${seed.mint.take(10)} " +
                    "gross=${"%.6f".format(gross)} fees=${"%.6f".format(fees)} basis=${"%.6f".format(openBasis)} " +
                    "pnl=${"%+.6f".format(pnl)} action=terminal_row_from_canonical_position",
            )
        } catch (_: Throwable) {}
        return true
    }

    fun latest(): ReplayResult? = replayMemo8372.latest()

    fun latestLedgerDivergenceSol(): Double = ledgerDivergenceLast.get() ?: 0.0

    fun statusLine(): String {
        val r = replayMemo8372.latest()
        val div = ledgerDivergenceLast.get() ?: 0.0
        return "replays=${replays.get()} reused7343=${replayMemoHits7343.get()} " +
            (if (r != null)
                "rows=${r.paperRows} buys=${r.paperBuys} sells=${r.paperSells} partials=${r.paperPartialSells} " +
                    "cash=${"%.4f".format(r.cashSol)} realized=${"%+.4f".format(r.realizedPnlSol)} " +
                    "openCost=${"%.4f".format(r.openCostBasisSol)} equity=${"%.4f".format(r.equitySol)} " +
                    "ledgerDelta=${"%+.4f".format(div)} supersessionIncidents=${reportedReplaySupersessions6699.size}"
             else "result=empty")
    }

    internal fun resetForTest() {
        replays.set(0L); replayMemo8372.clear(); ledgerDivergenceLast.set(0.0)
        replayMemoHits7343.set(0L)
        reportedInvariantFailures6653.clear()
        reportedEmbeddedEntryRecoveries6664.clear()
        reportedReplaySupersessions6699.clear()
        quarantineScopeSignature7251.set("")
    }
}
