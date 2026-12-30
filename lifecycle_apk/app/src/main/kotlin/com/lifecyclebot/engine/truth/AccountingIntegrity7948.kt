package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.Trade
import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.network.SignedTxLedger8085
import java.math.BigInteger
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * V5.0.7948 — ACCOUNTING INTEGRITY (diag 5.0.7947 §8).
 *
 * 1. JOURNAL COVERAGE. "5 confirmed LIVE buys vs 1 journaled buy". The success
 *    counter (execLiveBuyOk) counts every canonical LIVE buy commit
 *    (ExecutorCanonicalMirror6442.mirrorBuyFill and the wallet promotion in
 *    LiveCanonicalRecovery6686), but the BUY journal row was written only by the
 *    executor's proof path. A buy promoted from wallet proof (proof never
 *    completed) or one whose proof path threw after the canonical commit was a
 *    real position with no BUY row: its later SELL had no entry leg and
 *    BUY_JOURNALED never moved. Every committed LIVE buy is now tracked here;
 *    one still without a journal row after [GRACE_MS_7948] is journaled from
 *    the canonical fill (raw qty, cost, entry price, decimals, positionId).
 *
 * 2. HOST PROJECTION GAP. "5 canonical LIVE vs 4 host wallet projection". The
 *    dump now names every canonical LIVE mint missing from the host projection
 *    with its tracker status, and [reopenForCanonicalLive7948] lets the wallet
 *    snapshot reopen a tracker row that was closed as stale-unheld while the
 *    canonical book still owns a LIVE position the wallet provably holds.
 */
object AccountingIntegrity7948 {

    /** Executor proof path journals within ~60-90 s; anything later is a gap. */
    internal const val GRACE_MS_7948: Long = 90_000L

    private val committed7948 = ConcurrentHashMap<String, Long>()
    private val journaled7948 = ConcurrentHashMap.newKeySet<String>()
    private val backfilled7948 = AtomicLong(0L)
    private val unbackfillable7948 = AtomicLong(0L)
    private val economicRetry9644 = ReceiptRetryCache()
    private val economicRecovered9644 = AtomicLong(0L)
    private val economicUnproved9644 = AtomicLong(0L)

    /** A canonical LIVE buy was committed (counted as a confirmed buy). */
    fun onLiveBuyCommitted7948(positionId: String, nowMs: Long = System.currentTimeMillis()) {
        if (positionId.isBlank()) return
        if (committed7948.size >= 2_000) committed7948.entries.minByOrNull { it.value }?.let {
            committed7948.remove(it.key, it.value)
        }
        committed7948.putIfAbsent(positionId, nowMs)
        // The ordinary and late proof callbacks can arrive either side of the journal acknowledgement.
        if (positionId in journaled7948) committed7948.remove(positionId)
        onLiveLotOpened9727(positionId, nowMs)
    }

    /** V5.0.9727 — every route that opens a LIVE lot (receipt, reservation, quarantine, late proof, wallet) owes a buy event. */
    fun onLiveLotOpened9727(positionId: String, nowMs: Long = System.currentTimeMillis()) {
        if (positionId.isBlank()) return
        if (receiptDue9727.size >= 2_000) receiptDue9727.entries.minByOrNull { it.value.atMs }?.let {
            receiptDue9727.remove(it.key, it.value)
        }
        val fees = try { CanonicalPositionAuthority6441.getPosition(positionId)?.feesSol } catch (_: Throwable) { null } ?: 0.0
        receiptDue9727.putIfAbsent(positionId, ReceiptDue9727(nowMs, fees))
    }

    /**
     * V5.0.9727 §A_BUY_THE_WALLET_PROVED_IS_A_BUY_IN_THE_BOOKS — P0-06 / P1-12 of the 24 Dec repair order. The signed-receipt
     * path writes the buy's cash event; the two wallet-recovery paths opened the position and wrote none. Its sale was then
     * booked against a buy that is not there: 11 of the 17 unresolved live lots on file read NO_BUY_RECEIPT, and the journal
     * backfill of them could never be settled (economicRecovered9644=0). After the same grace, a committed LIVE buy with no
     * cash event gets one from its own canonical position: its raw quantity, cost, entry-time fees and open time, under the
     * confirmed buy signature. No confirmed signature, quantity or cost, no event: the lot stays unresolved, never guessed.
     * The key is the receipt path's key, so a late receipt for the same signature is a duplicate, not a second buy.
     */
    private class ReceiptDue9727(val atMs: Long, val feesSol: Double, val attempts: Int = 0, val retryAtMs: Long = 0L)
    private val receiptDue9727 = ConcurrentHashMap<String, ReceiptDue9727>()
    private val receiptWritten9727 = AtomicLong(0L)
    private val receiptUnproved9727 = AtomicLong(0L)

    internal fun writeMissingReceipt9727(p: CanonicalPositionAuthority6441.Position, sig: String, entryFeesSol: Double): Boolean {
        if (!p.mode.equals("live", true) || sig.isBlank() || sig != sig.trim() || p.openedAtMs <= 0L || p.lane.isBlank() ||
            p.originalQtyRaw.signum() <= 0 || !p.entryCostSol.isFinite() || p.entryCostSol <= 0.0 ||
            !entryFeesSol.isFinite() || entryFeesSol < 0.0 || p.quantityScale !in 0..18) return false
        if (EconomicEventSchema6464.creditLegs(p.positionId).any { it is EconomicEventSchema6464.Buy }) return false
        return EconomicEventSchema6464.recordBuy(mode = "live", positionId = p.positionId, mint = p.mint, symbol = p.symbol,
            idempotencyKey = "buy_live_tx_$sig", executedCostSol = p.entryCostSol, filledQty = p.originalQtyRaw,
            fillPrice = p.entryPriceUsd, entryFeesSol = entryFeesSol, tokenDecimals = p.tokenDecimals,
            quantityScale = p.quantityScale, lane = p.lane, assetClassTag = p.assetClass.tag, filledAtMs9727 = p.openedAtMs)
    }

    private val owedChecked9728 = ConcurrentHashMap.newKeySet<String>()

    /**
     * V5.0.9728 — what a lot owes was remembered in memory only: a process killed inside the grace forgot it, the lot was never
     * given its buy, and its sale became an orphan. Once per process each open LIVE lot nothing has been sold from is asked again.
     * [oldestEventMs] is the oldest event still held: a lot opened before it may have had a buy that has since left the log.
     */
    internal fun owedAfterRestart9728(open: List<CanonicalPositionAuthority6441.Position>, oldestEventMs: Long, nowMs: Long) {
        for (p in open) {
            if (!p.mode.equals("live", true) || p.openedAtMs <= 0L || p.openedAtMs < oldestEventMs ||
                p.originalQtyRaw.signum() <= 0 || p.remainingQtyRaw != p.originalQtyRaw || !owedChecked9728.add(p.positionId)) continue
            if (EconomicEventSchema6464.creditLegs(p.positionId).none { it is EconomicEventSchema6464.Buy })
                onLiveLotOpened9727(p.positionId, nowMs)
        }
    }

    internal fun sweepMissingReceipts9727(nowMs: Long, signatureOf: (CanonicalPositionAuthority6441.Position) -> String): Int {
        var written = 0
        for ((pid, due) in receiptDue9727.entries.toList()) {
            if (nowMs - due.atMs < GRACE_MS_7948 || nowMs < due.retryAtMs) continue
            if (EconomicEventSchema6464.creditLegs(pid).any { it is EconomicEventSchema6464.Buy }) {
                receiptDue9727.remove(pid, due)
                continue
            }
            // Reserve a single attempt. A late ledger confirmation must still be able to repair
            // the same lot, with its original entry fees even if a partial sale has since landed.
            val next = ReceiptDue9727(due.atMs, due.feesSol, due.attempts + 1,
                nowMs + economicRetryDelay9644(due.attempts + 1))
            if (!receiptDue9727.replace(pid, due, next)) continue
            val pos = try { CanonicalPositionAuthority6441.getPosition(pid) } catch (_: Throwable) { null }
            val recovered = try { pos != null && writeMissingReceipt9727(pos, signatureOf(pos), due.feesSol) }
                catch (_: Exception) { false }
            if (recovered) {
                receiptDue9727.remove(pid, next)
                written++; receiptWritten9727.incrementAndGet()
                try { PipelineHealthCollector.labelInc("LIVE_BUY_RECEIPT_RECOVERED_9727") } catch (_: Throwable) {}
            } else {
                receiptUnproved9727.incrementAndGet()
                try { PipelineHealthCollector.labelInc("LIVE_BUY_RECEIPT_UNPROVED_9727") } catch (_: Throwable) {}
            }
        }
        return written
    }

    /** A mint can have several successive lots. A mint-only wallet row cannot identify the entry. */
    private fun buySignatureOf9727(p: CanonicalPositionAuthority6441.Position): String = try {
        val receipt = EconomicEventSchema6464.creditLegs(p.positionId).filterIsInstance<EconomicEventSchema6464.Buy>().singleOrNull()
        if (receipt != null) {
            val sig = receipt.idempotencyKey.removePrefix("buy_live_tx_")
            sig.takeIf { matchesRestoredBuy9644(p, it, receipt) }.orEmpty()
        } else confirmedForLot9885(p, SignedTxLedger8085.historyFor8090(p.mint))
    } catch (_: Exception) { "" }

    internal fun confirmedForLot9885(p: CanonicalPositionAuthority6441.Position, ledger: List<SignedTxLedger8085.Entry>): String {
        if (p.positionId.isBlank() || p.mint.isBlank() || !p.mode.equals("live", true)) return ""
        val buys = ledger.filter { it.mint == p.mint && it.side == "BUY" && it.state == SignedTxLedger8085.State.CONFIRMED &&
            it.signature.isNotBlank() && it.signature == it.signature.trim() }
        val exact = buys.filter { it.positionId == p.positionId }
        if (exact.isNotEmpty()) return exact.singleOrNull()?.takeUnless { it.intentId.startsWith("TOPUP_8418:") }?.signature.orEmpty()
        // Some old route integrations signed without a position id. Both sides must be unique.
        val legacy = buys.filter { it.positionId.isBlank() && !it.intentId.startsWith("TOPUP_8418:") }.map {
            AccountingIntegrity8169.SignedBuy8169(it.signature, it.mint, it.createdAtMs, true)
        }
        val sig = AccountingIntegrity8169.resolveJournalBuySignatures8169(
            listOf(ReconcileClassifier8144.Row8144(side = "BUY", mint = p.mint, ts = p.openedAtMs)), legacy,
        ).journal.firstOrNull()?.sig.orEmpty()
        val at = legacy.singleOrNull { it.signature == sig }?.createdAtMs ?: return ""
        return if (CanonicalPositionAuthority6441.uniqueLivePositionNear9162(p.mint, at) == p.positionId) sig else ""
    }

    /** A LIVE BUY journal row landed for this canonical position. */
    fun onLiveBuyJournaled7948(positionId: String) {
        if (positionId.isBlank()) return
        if (journaled7948.size > 4_000) journaled7948.clear()
        journaled7948.add(positionId)
        committed7948.remove(positionId)
    }

    internal fun dueForBackfill7948(committedAtMs: Long, nowMs: Long, journaled: Boolean): Boolean =
        !journaled && committedAtMs > 0L && nowMs - committedAtMs >= GRACE_MS_7948

    /**
     * The BUY row a committed canonical LIVE position must have, built only from
     * the canonical fill. null when the canonical row cannot price its own entry
     * (no quantity, cost or entry price) — such a row is never invented.
     */
    internal fun backfillBuyTrade7948(p: CanonicalPositionAuthority6441.Position, sig: String): Trade? {
        if (!p.mode.equals("live", true)) return null
        if (p.originalQtyRaw <= BigInteger.ZERO) return null
        if (!(p.entryCostSol.isFinite() && p.entryCostSol > 0.0)) return null
        if (!(p.entryPriceUsd.isFinite() && p.entryPriceUsd > 0.0)) return null
        val scale = p.quantityScale.coerceIn(0, 18)
        val qtyUi = try { p.originalQtyRaw.toBigDecimal().movePointLeft(scale).toDouble() } catch (_: Throwable) { 0.0 }
        if (!(qtyUi.isFinite() && qtyUi > 0.0)) return null
        val ts = p.openedAtMs.takeIf { it > 0L } ?: p.lastMutationMs
        // V5.0.8684 — the decision's own entry score (the immutable entry snapshot) travels with the backfilled row; 8680's muni
        // was journaled with score 0 and read as a buy with no decision behind it.
        val score8684 = try { EntryStrategySnapshot6450.snapshot(p.positionId)?.entryScore?.toDouble() } catch (_: Throwable) { null } ?: 0.0
        return Trade(
            side = "BUY", mode = "live", sol = p.entryCostSol, price = p.entryPriceUsd, ts = ts,
            reason = "LIVE_BUY_JOURNAL_BACKFILL_7948", sig = sig, score = score8684,
            tradingMode = p.lane.ifBlank { "STANDARD" }, mint = p.mint,
            proofState = if (sig.isNotBlank()) "LIVE_SIG_CONFIRMED" else "LIVE_BALANCE_CONFIRMED",
            positionId = p.positionId, entryTsMs = ts,
            entryPriceSnapshot = p.entryPriceUsd, entryQtyToken = qtyUi, entryCostSol = p.entryCostSol,
            entryDecimals = p.tokenDecimals.coerceAtLeast(0), remainingQtyToken = qtyUi,
            entryRawQty = p.originalQtyRaw, remainingRawQty = p.originalQtyRaw,
            tokenDecimals = p.tokenDecimals, entryPriceSource = p.entryPriceSource,
            entryPoolAddress = p.entryPoolAddress,
        )
    }

    internal fun matchesRestoredBuy9644(
        p: CanonicalPositionAuthority6441.Position, sig: String, e: EconomicEventSchema6464.Buy,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean = p.mode == "live" && e.mode == "live" &&
        sig.isNotBlank() && sig == sig.trim() && e.idempotencyKey == "buy_live_tx_$sig" &&
        p.positionId.isNotBlank() && e.positionId == p.positionId && p.mint.isNotBlank() && e.mint == p.mint &&
        p.lane.isNotBlank() && e.lane == p.lane && p.openedAtMs > 0 && e.atMs in p.openedAtMs..nowMs &&
        p.tokenDecimals in 0..18 && p.quantityScale == p.tokenDecimals &&
        (e.assetClassTag.isBlank() || e.assetClassTag == p.assetClass.tag) &&
        e.filledQty.signum() > 0 && e.filledQty == p.originalQtyRaw &&
        e.quantityScale == p.quantityScale && e.tokenDecimals == p.tokenDecimals &&
        e.executedCostSol > 0 && p.entryCostSol > 0 && abs(e.executedCostSol - p.entryCostSol) <= 1e-9 &&
        e.entryFeesSol.isFinite() && e.entryFeesSol >= 0

    internal fun economicRetryDelay9644(attempts: Int): Long = when (attempts.coerceAtLeast(1)) {
        1 -> 15_000L
        2 -> 60_000L
        3 -> 300_000L
        else -> 1_800_000L
    }

    private fun deferEconomicRetry9644(rowId: Long) {
        economicRetry9644.defer(rowId, System.currentTimeMillis(), ::economicRetryDelay9644)
        economicUnproved9644.incrementAndGet()
        try { PipelineHealthCollector.labelInc("LIVE_BUY_ECONOMIC_BACKFILL_UNPROVED_9644") } catch (_: Throwable) {}
    }

    /**
     * Restart continuation for pre-existing 7948 journal backfills.  The query
     * is capped and signature keyed; missing canonical identity remains open.
     */
    private fun sweepPersistedEconomicBuyRecovery9644(nowMs: Long) {
        val rows = try {
            com.lifecyclebot.engine.TradeHistoryStore.liveBuyBackfillsNeedingEconomicRecovery9644(8)
        } catch (_: Throwable) { emptyList() }
        for (row in rows) {
            val key = row.rowId
            if (!economicRetry9644.ready(key, nowMs)) continue
            val pos = try { CanonicalPositionAuthority6441.getPosition(row.positionId) } catch (_: Exception) { null }
            val event = EconomicEventSchema6464.restoredBuy9644(row.positionId, row.signature)
            if (pos == null || pos.mint != row.mint || pos.openedAtMs != row.openedAtMs ||
                event == null || !matchesRestoredBuy9644(pos, row.signature, event, nowMs) ||
                !com.lifecyclebot.engine.TradeHistoryStore.markLiveBuyBackfillEconomicRecovered9644(row, event.idempotencyKey, pos)
            ) {
                deferEconomicRetry9644(key)
                continue
            }
            economicRetry9644.forget(key)
            economicRecovered9644.incrementAndGet()
        }
    }

    internal fun persistBackfill9885(trade: Trade, write: (Trade) -> Unit): Boolean {
        if (!trade.mode.equals("live", true) || trade.side != "BUY" || trade.positionId.isBlank() ||
            trade.positionId in journaled7948) return false
        return com.lifecyclebot.engine.AccountingIdempotencyRegistry.claimBuyBackfill9885(trade.sig, trade.mint) {
            // TradeHistoryStore can silently quarantine a row, or throw after its insertion.
            // In either case the store's position-specific acknowledgement is authoritative.
            try { write(trade) } catch (_: Exception) {}
            trade.positionId in journaled7948
        }
    }

    /**
     * Journal every committed LIVE buy still missing its BUY row after the grace
     * window. Called from the wallet reconcile cadence. Returns rows written.
     */
    fun sweepLiveBuyJournal7948(nowMs: Long = System.currentTimeMillis()): Int {
        var written = 0
        try {
            if (EconomicEventSchema6464.isReady8521()) owedAfterRestart9728(CanonicalPositionAuthority6441.openPositions(),
                EconomicEventSchema6464.oldestHeldMs9728(), nowMs)
            sweepMissingReceipts9727(nowMs, ::buySignatureOf9727)
        } catch (_: Throwable) {}
        for ((pid, at) in committed7948.entries.toList()) {
            if (!dueForBackfill7948(at, nowMs, pid in journaled7948)) continue
            // onLiveBuyJournaled7948 acknowledges the row. Until then keep retrying on the grace cadence.
            if (!committed7948.replace(pid, at, nowMs)) continue
            val pos = try { CanonicalPositionAuthority6441.getPosition(pid) } catch (_: Throwable) { null }
            if (pos == null) { unbackfillable7948.incrementAndGet(); continue }
            val sig = buySignatureOf9727(pos)
            val existing = try {
                com.lifecyclebot.engine.TradeHistoryStore.liveRowsForMint7370(pos.mint).any {
                    it.side.equals("BUY", true) && (it.positionId == pid || (sig.isNotBlank() && it.sig == sig))
                }
            } catch (_: Throwable) { false }
            if (existing) { onLiveBuyJournaled7948(pid); continue }
            if (sig.isBlank()) { unbackfillable7948.incrementAndGet(); continue }
            val trade = backfillBuyTrade7948(pos, sig)
            if (trade == null) {
                unbackfillable7948.incrementAndGet()
                try { PipelineHealthCollector.labelInc("LIVE_BUY_JOURNAL_BACKFILL_UNPRICED_7948") } catch (_: Throwable) {}
                continue
            }
            // Same idempotency key the executor's recordTrade claims, so a late
            // executor row for the same signature cannot double-journal the buy.
            try {
                if (!persistBackfill9885(trade) { com.lifecyclebot.engine.TradeHistoryStore.recordTrade(it) }) continue
                backfilled7948.incrementAndGet()
                written++
                PipelineHealthCollector.labelInc("BUY_JOURNALED")
                PipelineHealthCollector.labelInc("LIVE_BUY_JOURNAL_BACKFILLED_7948")
                ForensicLogger.lifecycle(
                    "LIVE_BUY_JOURNAL_BACKFILLED_7948",
                    "pid=${pid.take(32)} mint=${pos.mint.take(10)} cost=${pos.entryCostSol} raw=${pos.originalQtyRaw} " +
                        "entryUsd=${pos.entryPriceUsd} sig=${sig.take(16)} reason=confirmed_buy_without_journal_row",
                )
            } catch (_: Throwable) {}
        }
        MaintenanceWorker6448.submit(name = "journal_links_7948", budgetMs = 12_000L) {
            sweepPersistedEconomicBuyRecovery9644(nowMs)
        }
        return written
    }

    /** One-line verdict for the Buy terminal block. */
    fun coverageLine7948(confirmedBuys: Long, journaledBuys: Long): String {
        val missing = (confirmedBuys - journaledBuys).coerceAtLeast(0L)
        val verdict = if (missing == 0L) "OK" else "GAP"
        return "$verdict confirmed=$confirmedBuys journaled=$journaledBuys missing=$missing " +
            "awaitingJournal=${committed7948.size} backfilled=${backfilled7948.get()} unpriced=${unbackfillable7948.get()} " +
            "economicRetryCached9644=${economicRetry9644.size()} economicRecovered9644=${economicRecovered9644.get()} " +
            "economicUnproved9644=${economicUnproved9644.get()} " +
            "receiptsRecovered9727=${receiptWritten9727.get()} receiptsUnproved9727=${receiptUnproved9727.get()} " +
            "graceS=${GRACE_MS_7948 / 1000}"
    }

    /**
     * Canonical LIVE mints the host wallet projection does not count, each with
     * the tracker status that excluded it, plus host-only mints.
     */
    fun projectionGap7948(canonicalLive: Set<String>, hostProjection: Set<String>, trackerStatus: (String) -> String?): String {
        val canonicalOnly = (canonicalLive - hostProjection).sorted()
        val hostOnly = (hostProjection - canonicalLive).sorted()
        if (canonicalOnly.isEmpty() && hostOnly.isEmpty()) return "none (canonical=${canonicalLive.size} host=${hostProjection.size})"
        val c = canonicalOnly.joinToString(",") { "${it.take(6)}:${trackerStatus(it) ?: "NO_TRACKER_ROW"}" }
        val h = hostOnly.joinToString(",") { "${it.take(6)}:${trackerStatus(it) ?: "?"}" }
        return "canonicalOnly=[$c] hostOnly=[$h]"
    }

    /**
     * A tracker row closed as stale-unheld must reopen when the wallet now holds
     * a tradable balance and the canonical book still owns a LIVE position on
     * that mint — "no held proof" was an RPC gap, not a sale.
     */
    fun reopenForCanonicalLive7948(trackerStatus: String, walletHasTradableRaw: Boolean, canonicalLiveOpen: Boolean): Boolean =
        walletHasTradableRaw && canonicalLiveOpen && trackerStatus == "CLOSED_STALE_RECOVERY_UNHELD"

    /** HostWalletTokenTracker.recordSellConfirmed ignores only reasons that say PAPER. */
    fun paperTrackerReason7948(reason: String): String =
        if (reason.contains("PAPER", ignoreCase = true)) reason else "PAPER_EXIT:$reason"

    fun canonicalLiveOpen7948(mint: String): Boolean = try {
        CanonicalPositionAuthority6441.activeMintProjections6490("live").any { it.mint == mint }
    } catch (_: Throwable) { false }

    internal fun resetForTest7948() {
        committed7948.clear(); journaled7948.clear(); backfilled7948.set(0L); unbackfillable7948.set(0L)
        economicRecovered9644.set(0L); economicUnproved9644.set(0L)
        economicRetry9644.clear()
        owedChecked9728.clear(); receiptDue9727.clear(); receiptWritten9727.set(0L); receiptUnproved9727.set(0L)
    }
}
