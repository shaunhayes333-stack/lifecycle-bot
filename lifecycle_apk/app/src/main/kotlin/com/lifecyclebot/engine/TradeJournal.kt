package com.lifecyclebot.engine

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.data.Trade
import java.io.File
import java.math.BigInteger
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * V5.0.6663 — canonical journal economics.
 *
 * New SELL rows carry the immutable terminal receipt.  Legacy rows overloaded
 * Trade.sol with either gross proceeds or net cash, so they are normalized once
 * here instead of allowing every report to invent a different cost/proceeds
 * interpretation.
 */
internal object JournalReceiptAccounting6663 {
    data class SolAmounts(
        val costBasis: Double,
        val grossProceeds: Double,
        val grossGain: Double,
        val fee: Double,
        val netGain: Double,
    )

    fun sell(
        solAmount: Double,
        recordedPnl: Double,
        recordedFee: Double,
        entryCost: Double,
        soldCostBasis: Double,
        grossProceeds: Double,
    ): SolAmounts {
        val fee = recordedFee.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        val hasReceipt = soldCostBasis.isFinite() && soldCostBasis > 0.0
        val cost = if (hasReceipt) soldCostBasis else entryCost.takeIf { it.isFinite() && it > 0.0 }
            ?: solAmount.coerceAtLeast(0.0)
        val gross = if (hasReceipt) {
            grossProceeds.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0
        } else {
            val legacyCash = solAmount.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0
            val legacyLooksNet = kotlin.math.abs(recordedPnl - (legacyCash - cost)) <=
                maxOf(0.0000001, cost * 0.000001)
            if (legacyLooksNet) legacyCash + fee else legacyCash
        }
        val gain = gross - cost
        return SolAmounts(cost, gross, gain, fee, gain - fee)
    }

    /** Realised return on the SOLD cost basis; quoted mark percentages are not economic P&L. */
    fun netReturnPct(costBasis: Double, netGain: Double): Double? {
        if (!costBasis.isFinite() || costBasis <= 0.0 || !netGain.isFinite()) return null
        val pct = 100.0 * (netGain / costBasis)
        return pct.takeIf { it.isFinite() }
    }

    /**
     * V5.0.8419 — the realised return of one sell-like journal row, read from its receipt (the sold cost basis and the
     * net SOL it returned) exactly as the CSV footer and getStatsFiltered read it. A BUY row, or a sell with no economic
     * basis, is null: a row is never classified from its quoted mark percentage.
     */
    fun realisedReturnPct8419(e: TradeJournal.JournalEntry): Double? {
        val sellLike = e.side.equals("SELL", ignoreCase = true) || e.side.equals("PARTIAL_SELL", ignoreCase = true)
        if (!sellLike) return null
        val amt = sell(
            solAmount = e.solAmount,
            recordedPnl = e.pnlSol,
            recordedFee = e.feeSol,
            entryCost = e.entryCostSol,
            soldCostBasis = e.soldCostBasisSol,
            grossProceeds = e.grossProceedsSol,
        )
        return netReturnPct(amt.costBasis, amt.netGain)
    }
}

/**
 * TradeJournal
 *
 * Aggregates all trades across all tokens and exports them in multiple formats:
 * - CSV
 * - PDF
 * - IRS Form 8949 compatible CSV
 *
 * Decisive-trade rules apply to net realised SOL return on sold cost basis,
 * NEVER a separate price-based / phantom-peak percentage:
 * - WIN    = realised >= +0.5%
 * - LOSS   = realised <= -2.0%
 * - SCRATCH = between those thresholds; unknown cost basis stays unclassified.
 */
class TradeJournal(private val ctx: Context) {

    companion object {
        private const val WIN_THRESHOLD_PCT = 0.5
        private const val LOSS_THRESHOLD_PCT = -2.0
    }

    private fun isSellLike(side: String): Boolean =
        side.equals("SELL", ignoreCase = true) || side.equals("PARTIAL_SELL", ignoreCase = true)

    private fun receiptNetPct9465(e: JournalEntry): Double = com.lifecyclebot.engine.truth.ExitReturnBasis9465.receiptNetPct(
        e.soldCostBasisSol, e.netPnlSol, e.proofState, e.signature9278)
    private fun receiptUnitSol9465(e: JournalEntry): Double = com.lifecyclebot.engine.truth.ExitReturnBasis9465.receiptUnitCost(
        e.soldCostBasisSol, e.canonicalConsumedRaw, e.tokenDecimals, e.soldQtyToken)

    private fun durableNet9496(e: JournalEntry, index: com.lifecyclebot.engine.truth.JournalTerminal9496?): String {
        if (!e.side.equals("SELL", true) || !e.mode.equals("live", true) || e.positionId.isBlank() || e.economicEventId.isBlank()) return ""
        val settled = try { com.lifecyclebot.engine.truth.CanonicalFinalityPersistence6486.durableEventForPosition7459(e.positionId) }
            catch (_: Exception) { null } ?: return ""
        if (settled.positionId != e.positionId || settled.mint != e.mint || !settled.mode.equals(e.mode, true) ||
            settled.economicFinality != "LIVE_FINALIZED" ||
            !settled.netRealizedPnlSol.isFinite()) return ""
        if (settled.economicEventId != e.economicEventId &&
            index?.matches(receiptSlice9465(e), e.grossProceedsSol, settled.economicEventId) != true) return ""
        return "%.9f".format(Locale.US, settled.netRealizedPnlSol)
    }

    /** V5.0.9087 — a live row's own execution clock and decision price (ExecTrace9087), blank when the leg was not traced. */
    private fun exec9087(e: JournalEntry, proceedsSol: Double, leg: com.lifecyclebot.engine.truth.ExecTrace9087.Leg9087?): List<String> = try {
        com.lifecyclebot.engine.truth.ExecTrace9087.columns9087(leg, if (isSellLike(e.side) && e.exitPrice > 0.0) e.exitPrice else e.entryPrice,
            if (isSellLike(e.side)) proceedsSol else Double.NaN)   // V5.0.9190 — a sale's SOL received
            .map { it.csvEscape() }
    } catch (_: Throwable) { List(com.lifecyclebot.engine.truth.ExecTrace9087.COLUMNS_9087.size) { "" } }

    private fun exec9465(leg: com.lifecyclebot.engine.truth.ExecTrace9087.Leg9087?): List<String> = try {
        com.lifecyclebot.engine.truth.ExecTrace9087.columns9465(leg).map { it.csvEscape() }
    } catch (_: Throwable) { List(com.lifecyclebot.engine.truth.ExecTrace9087.COLUMNS_9465.size) { "" } }

    /** V5.0.9088 — a live SELL row's coin over the hour after the sell, from that sell's fill (AfterExit9088). */
    private fun afterExit9088(e: JournalEntry): List<String> = try {
        if (e.mode.equals("live", ignoreCase = true) && isSellLike(e.side) && e.exitPrice > 0.0)
            com.lifecyclebot.engine.truth.AfterExit9088.forRow9088(e.mint, e.ts, e.exitPrice)
        else List(com.lifecyclebot.engine.truth.AfterExit9088.COLUMNS_9088.size) { "" }
    } catch (_: Throwable) { List(com.lifecyclebot.engine.truth.AfterExit9088.COLUMNS_9088.size) { "" } }

    /** V5.0.9397 — a live SELL row's own hold: what the position reached before this sell (PositionExcursion8082). */
    private fun hold9397(e: JournalEntry): List<String> = try {
        val x = com.lifecyclebot.engine.truth.PositionExcursion8082
        if (e.mode.equals("live", ignoreCase = true) && isSellLike(e.side) && e.positionId.isNotBlank()) {
            if (e.side.equals("PARTIAL_SELL", true)) {
                // The archive holds lifetime extrema/counts. They can include observations AFTER this receipt.
                List(x.HOLD_COLUMNS_9397.size) { "" } + x.pathBefore9496(e.positionId, e.entryTsMs, e.ts).csvEscape()
            } else {
                val hold = x.hold9397(e.positionId)
                // superseded by V5.0.9465 — raw exit/entry price and a verified SOL return are not interchangeable.
                val basis = hold?.returnBasis9465 ?: com.lifecyclebot.engine.truth.ExitReturnBasis9465.UNKNOWN
                val exitReturn = com.lifecyclebot.engine.truth.ExitReturnBasis9465.comparableVerified(
                    basis, hold?.denominator9465 ?: Double.NaN,
                    if (basis == com.lifecyclebot.engine.truth.ExitReturnBasis9465.NET_SOL_ON_COST) receiptUnitSol9465(e) else e.entryPrice,
                    receiptNetPct9465(e), e.entryPrice, e.exitPrice)
                (x.holdColumns9397(hold, e.entryTsMs, exitReturn) +
                    x.path9428(e.positionId, e.entryTsMs)).map { it.csvEscape() }   // V5.0.9428 — and the hold's path
            }
        }
        else List(x.HOLD_COLUMNS_9397.size + x.PATH_COLUMNS_9428.size) { "" }
    } catch (_: Throwable) { List(com.lifecyclebot.engine.truth.PositionExcursion8082.HOLD_COLUMNS_9397.size + com.lifecyclebot.engine.truth.PositionExcursion8082.PATH_COLUMNS_9428.size) { "" } }

    /** V5.0.9441 — a live SELL row's gain when its exit first became actionable, and the fill against it (StopFill9441). */
    private fun stopFill9441(e: JournalEntry, leg: com.lifecyclebot.engine.truth.ExecTrace9087.Leg9087?): List<String> = try {
        if (e.mode.equals("live", ignoreCase = true) && e.side.equals("SELL", true) && e.positionId.isNotBlank())
            com.lifecyclebot.engine.truth.StopFill9441.columns9441(leg, e.positionId, e.entryPrice, e.exitPrice, receiptNetPct9465(e), receiptUnitSol9465(e)).map { it.csvEscape() }
        else List(com.lifecyclebot.engine.truth.StopFill9441.COLUMNS_9441.size) { "" }
    } catch (_: Throwable) { List(com.lifecyclebot.engine.truth.StopFill9441.COLUMNS_9441.size) { "" } }

    // Existing positions can span builds. These clocks name their source and
    // never replace the entry, trigger or signed time with a nearby event.
    private val clocks9499 = listOf("Journal At (ms)", "Position Entry At (ms)",
        "Recorded Decision At (ms)", "First Call At (ms)", "Confirmed Leg At (ms)",
        "Journal Minus Confirmed (ms)", "Export Build Only")

    private fun clockCells9499(e: JournalEntry, leg: com.lifecyclebot.engine.truth.ExecTrace9087.Leg9087?): List<String> {
        val confirmed = leg?.confirmMs?.takeIf { it > 0L }
        return listOf(e.ts.takeIf { it > 0L }?.toString().orEmpty(), e.entryTsMs.takeIf { it > 0L }?.toString().orEmpty(),
            leg?.reportedDecisionMs9745?.takeIf { it > 0L }?.toString().orEmpty(), leg?.callMs?.takeIf { it > 0L }?.toString().orEmpty(),
            confirmed?.toString().orEmpty(), if (confirmed != null && e.ts > 0L) (e.ts - confirmed).toString() else "",
            com.lifecyclebot.BuildConfig.VERSION_NAME + "@" + com.lifecyclebot.BuildConfig.GIT_SHA)
    }

    private val receiptColumns9465 = listOf("Hold Return Basis", "Exit Comparison Return (%)", "Retained Signed Sale Slices",
        "Retained Slice Net Through Row (SOL)", "Retained Slice Coverage", "Original Entry Raw Qty", "Sold Slice Raw Qty", "Remaining Raw Qty",
        "Whole Position Net Authority", "Held Return Denominator", "Exit Comparison Basis Status", "Exit Receipt Return (%)")

    private fun receiptScope9465(e: JournalEntry) = com.lifecyclebot.engine.truth.JournalReceiptCoverage9465.Scope(
        e.positionId, e.mint, e.mode.uppercase(Locale.US), e.entryTsMs)

    private fun receiptSlice9465(e: JournalEntry) = com.lifecyclebot.engine.truth.JournalReceiptCoverage9465.Slice(
        receiptScope9465(e), e.ts, e.side, e.signature9278, e.economicEventId, e.proofState,
        e.entryRawQty, e.canonicalConsumedRaw, e.remainingRawQty, e.tokenDecimals, e.soldCostBasisSol, e.netPnlSol)

    /** Diagnostic provenance only. The canonical whole-position column above still requires its exact durable terminal. */
    private fun receiptColumns9465(e: JournalEntry, slices: List<com.lifecyclebot.engine.truth.JournalReceiptCoverage9465.Slice>): List<String> {
        if (!e.mode.equals("live", true) || !isSellLike(e.side)) return List(receiptColumns9465.size) { "" }
        val hold = if (e.side.equals("PARTIAL_SELL", true)) null else com.lifecyclebot.engine.truth.PositionExcursion8082.hold9397(e.positionId)
        val basis = hold?.returnBasis9465 ?: com.lifecyclebot.engine.truth.ExitReturnBasis9465.UNKNOWN
        val denominator = hold?.denominator9465 ?: Double.NaN
        val receiptDenominator = if (basis == com.lifecyclebot.engine.truth.ExitReturnBasis9465.NET_SOL_ON_COST) receiptUnitSol9465(e) else e.entryPrice
        val gain = com.lifecyclebot.engine.truth.ExitReturnBasis9465.comparableVerified(basis, denominator, receiptDenominator,
            receiptNetPct9465(e), e.entryPrice, e.exitPrice)
        val coverage = com.lifecyclebot.engine.truth.JournalReceiptCoverage9465.through(slices, receiptScope9465(e), e.ts)
        val hasRaw = e.entryRawQty.signum() > 0 && e.canonicalConsumedRaw.signum() > 0
        return listOf(basis, if (gain.isFinite()) "%.6f".format(Locale.US, gain) else "", coverage.count.toString(),
            coverage.netSol?.let { "%.9f".format(Locale.US, it) }.orEmpty(), coverage.quantityStatus,
            e.entryRawQty.takeIf { it.signum() > 0 }?.toString().orEmpty(),
            e.canonicalConsumedRaw.takeIf { it.signum() > 0 }?.toString().orEmpty(),
            if (hasRaw && e.remainingRawQty.signum() >= 0) e.remainingRawQty.toString() else "",
            if (e.side.equals("PARTIAL_SELL", true)) "PARTIAL_SLICE_ONLY" else "EXACT_DURABLE_TERMINAL_REQUIRED_NO_SLICE_INFERENCE",
            denominator.takeIf { it.isFinite() && it > 0.0 }?.toString().orEmpty(),
            com.lifecyclebot.engine.truth.ExitReturnBasis9465.comparisonStatus(basis, denominator, receiptDenominator),
            receiptNetPct9465(e).takeIf { it.isFinite() }?.let { "%.6f".format(Locale.US, it) }.orEmpty())
    }

    private fun isInvalidAccounting(e: JournalEntry): Boolean {
        if (!isSellLike(e.side)) return false
        // V5.0.3961 — JournalEntry→Trade validation must preserve the same
        // accounting basis fields used by TradeHistoryStore. The old synthetic
        // row omitted entryCostSol/entryPriceSnapshot and used entryPrice as the
        // sell price, so getStatsFiltered()/exports rejected valid rows and the
        // Journal header showed $0 / 0% while rows rendered underneath.
        val sellLike = isSellLike(e.side)
        val t = Trade(
            side = e.side,
            mode = e.mode,
            sol = e.solAmount,
            price = if (sellLike) e.exitPrice else e.entryPrice,
            ts = e.ts,
            reason = e.reason,
            pnlSol = e.pnlSol,
            pnlPct = e.pnlPct,
            score = e.score,
            feeSol = e.feeSol,
            netPnlSol = e.netPnlSol,
            tradingMode = e.tradingMode,
            tradingModeEmoji = e.tradingModeEmoji,
            mint = e.mint,
            proofState = e.proofState,
            positionId = e.positionId,
            entryTsMs = e.entryTsMs,
            entryPriceSnapshot = e.entryPrice,
            entryMcapUsd = e.entryMcapUsd,
            entryQtyToken = e.entryQtyToken,
            entryCostSol = e.entryCostSol,
            entryDecimals = e.entryDecimals,
            soldQtyToken = e.soldQtyToken,
            remainingQtyToken = e.remainingQtyToken,
            entryRawQty = e.entryRawQty,
            canonicalConsumedRaw = e.canonicalConsumedRaw,
            remainingRawQty = e.remainingRawQty,
            tokenDecimals = e.tokenDecimals,
            entryPriceSource = e.entryPriceSource,
            entryPoolAddress = e.entryPoolAddress,
            soldCostBasisSol = e.soldCostBasisSol,
            grossProceedsSol = e.grossProceedsSol,
        )
        return !TradeHistoryStore.isValidAccountingTrade(t)
    }

    data class JournalEntry(
        val ts: Long,
        val symbol: String,
        val mint: String,
        val side: String,
        val entryPrice: Double,
        val exitPrice: Double,
        val solAmount: Double,
        val pnlSol: Double,
        val pnlPct: Double,
        val reason: String,
        val mode: String,
        val score: Double,
        val durationMins: Double,
        val phase: String,
        val tradingMode: String,
        val tradingModeEmoji: String,
        val feeSol: Double,
        val netPnlSol: Double,
        val proofState: String = "",
        val positionId: String = "",
        val entryTsMs: Long = 0L,
        val entryMcapUsd: Double = 0.0,
        val entryQtyToken: Double = 0.0,
        val entryCostSol: Double = 0.0,
        val entryDecimals: Int = 0,
        val soldQtyToken: Double = 0.0,
        val remainingQtyToken: Double = 0.0,
        val entryRawQty: BigInteger = BigInteger.ZERO,
        val canonicalConsumedRaw: BigInteger = BigInteger.ZERO,
        val remainingRawQty: BigInteger = BigInteger.ZERO,
        val tokenDecimals: Int = -1,
        val entryPriceSource: String = "",
        val entryPoolAddress: String = "",
        val soldCostBasisSol: Double = 0.0,
        val grossProceedsSol: Double = 0.0,
        // V5.0.7063 §4 — the durable identity of the economic event this row
        // projects. The journal carried positionId but not this, so the export
        // had no immutable key to deduplicate on and fell back to emitting
        // every projection it was handed: 50 PARTIAL_SELL rows for 25 canonical
        // events. Blank means the row predates event ids.
        val economicEventId: String = "",
        val signature9278: String = "",
    )

    private fun journalEntryFromTrade(trade: Trade, symbol: String, mint: String): JournalEntry {
        val sellLike = isSellLike(trade.side)
        val entryPx = trade.entryPriceSnapshot.takeIf { it > 0.0 } ?: if (!sellLike) trade.price else 0.0
        return JournalEntry(
            ts = trade.ts,
            symbol = symbol,
            mint = mint,
            side = trade.side,
            entryPrice = entryPx,
            exitPrice = if (sellLike) trade.price else 0.0,
            solAmount = trade.sol,
            pnlSol = trade.pnlSol,
            pnlPct = trade.pnlPct,
            reason = trade.reason,
            mode = trade.mode,
            score = trade.score,
            durationMins = 0.0,
            phase = "",
            tradingMode = trade.tradingMode,
            tradingModeEmoji = trade.tradingModeEmoji,
            feeSol = trade.feeSol,
            netPnlSol = trade.netPnlSol,
            proofState = trade.proofState,
            positionId = trade.positionId,
            entryTsMs = trade.entryTsMs,
            entryMcapUsd = trade.entryMcapUsd,
            entryQtyToken = trade.entryQtyToken,
            entryCostSol = trade.entryCostSol,
            entryDecimals = trade.entryDecimals,
            soldQtyToken = trade.soldQtyToken,
            remainingQtyToken = trade.remainingQtyToken,
            entryRawQty = trade.entryRawQty,
            canonicalConsumedRaw = trade.canonicalConsumedRaw,
            remainingRawQty = trade.remainingRawQty,
            tokenDecimals = trade.tokenDecimals,
            entryPriceSource = trade.entryPriceSource,
            entryPoolAddress = trade.entryPoolAddress,
            soldCostBasisSol = trade.soldCostBasisSol,
            grossProceedsSol = trade.grossProceedsSol,
            economicEventId = trade.economicEventId,
            signature9278 = trade.sig,
        )
    }

    /** The supplied window can start after a buy. Infer cumulative balances only from a linked buy. */
    internal fun reconcileQuantities9279(rows: List<JournalEntry>): List<JournalEntry> {
        val balances = mutableMapOf<Triple<String, String, String>, Double>()
        return rows.asReversed().map { e ->
            val key = Triple(e.mode, e.mint, e.positionId)
            if (e.positionId.isBlank()) return@map e
            if (e.side.equals("BUY", true)) {
                if (e.entryQtyToken > 0.0) balances[key] = e.entryQtyToken
                return@map e
            }
            val remaining = JournalQuantity9279.remainder(e.side, e.canonicalConsumedRaw, e.remainingRawQty,
                e.tokenDecimals, e.remainingQtyToken, balances.remove(key), e.soldQtyToken)
            if (remaining != null && e.side.equals("PARTIAL_SELL", true)) balances[key] = remaining
            if (remaining == null || remaining == e.remainingQtyToken) e else e.copy(remainingQtyToken = remaining)
        }.asReversed()
    }

    data class JournalStats(
        val totalTrades: Int,
        val totalWins: Int,
        val totalLosses: Int,
        val winRate: Double,
        val totalPnlSol: Double,
        val bestTrade: JournalEntry?,
        val worstTrade: JournalEntry?,
        val avgWinPct: Double,
        val avgLossPct: Double,
        val totalVolumeSol: Double,
        val scratchCount: Int = 0,
    )

    /**
     * Build PAPER mode journal only
     */
    fun buildPaperJournal(tokens: Map<String, TokenState>): List<JournalEntry> {
        return buildJournal(tokens).filter { it.mode.equals("paper", ignoreCase = true) }
    }

    /**
     * Build LIVE mode journal only
     */
    fun buildLiveJournal(tokens: Map<String, TokenState>): List<JournalEntry> {
        return buildJournal(tokens).filter { it.mode.equals("live", ignoreCase = true) }
    }

    /**
     * Build combined journal from current in-memory state + persisted history
     */
    fun buildJournal(tokens: Map<String, TokenState>): List<JournalEntry> {
        val entries = mutableListOf<JournalEntry>()
        val seenKeys = mutableSetOf<String>()

        // Current session, in-memory
        tokens.values.forEach { tokenState ->
            tokenState.trades.forEach { trade ->
                val key = buildKey(trade)
                if (key !in seenKeys) {
                    seenKeys.add(key)
                    entries.add(journalEntryFromTrade(trade, tokenState.symbol, tokenState.mint))
                }
            }
        }

        // Persisted history
        try {
            val persistedTrades = TradeHistoryStore.getRecentValidTrades(5_000)
            persistedTrades.forEach { trade ->
                val key = buildKey(trade)
                if (key !in seenKeys) {
                    seenKeys.add(key)

                    val symbol = tokens.values.find { it.mint == trade.mint }?.symbol ?: trade.mint.take(8)

                    entries.add(journalEntryFromTrade(trade, symbol, trade.mint))
                }
            }
        } catch (e: Exception) {
            ErrorLogger.error("TradeJournal", "Failed to load persisted trades: ${e.message}")
        }

        return entries.sortedByDescending { it.ts }
    }

    /**
     * Export PAPER trades only as CSV
     */
    fun exportPaperCsv(tokens: Map<String, TokenState>): Intent? {
        return exportCsvFiltered(tokens, "paper", "AATE_Paper_Trades")
    }

    /**
     * Export LIVE trades only as CSV
     */
    fun exportLiveCsv(tokens: Map<String, TokenState>): Intent? {
        return exportCsvFiltered(tokens, "live", "AATE_Live_Trades")
    }

    /**
     * Export ALL trades as CSV.
     *
     * V5.0.3683 — operator deep-audit P0 directive: the default tax/accounting
     * export must EXCLUDE PAPER. The "ALL" export now writes LIVE only by
     * default; the legacy combined export is still available via
     * exportCsvFiltered(tokens, modeFilter = null, "AATE_All_Trades_COMBINED")
     * for diagnostic use, but every emitted row carries its mode column so
     * paper rows can never be silently mixed into tax math downstream.
     */
    fun exportCsv(tokens: Map<String, TokenState>): Intent? {
        return exportCsvFiltered(tokens, "live", "AATE_Live_Trades")
    }

    /**
     * Diagnostic-only: emit BOTH paper and live trades into a single CSV with
     * the rowType/mode columns intact. The footer breaks out LIVE / PAPER /
     * COMBINED so downstream readers can distinguish realised tax math from
     * paper simulation math.
     */
    fun exportCombinedDiagnosticCsv(tokens: Map<String, TokenState>): Intent? {
        return exportCsvFiltered(tokens, null, "AATE_All_Trades_COMBINED")
    }

    /**
     * V5.0.3683 — Canonical per-row accounting derivation. Doctrine:
     *
     *   soldCostBasisSol = immutable receipt cost basis allocated to the leg.
     *   grossProceedsSol = immutable receipt proceeds before exit fee.
     *   feeSol           = total fees paid on that exit leg.
     *
     * Trade.sol is a legacy presentation field and is not authoritative for
     * typed receipt rows. This function is the SINGLE ledger calculator — every
     * exporter (CSV / PDF / 8949 / Summary) must call it so footer totals
     * exactly equal the sum of emitted rows.
     */
    private data class RowAccounting(
        val costBasisSol: Double,
        val proceedsSol:  Double,
        val gainLossSol:  Double,
        val feeSol:       Double,
        val netGainSol:   Double,
        val costBasisUsd: Double,
        val proceedsUsd:  Double,
        val gainLossUsd:  Double,
        val feeUsd:       Double,
        val netGainUsd:   Double,
        val invariantViolations: List<String>,
    )

    private fun deriveRowAccounting(e: JournalEntry, solUsd: Double): RowAccounting {
        val v = mutableListOf<String>()
        val isBuy  = e.side.equals("BUY", ignoreCase = true)
        val isSell = isSellLike(e.side)

        val sellAmounts = if (isSell) JournalReceiptAccounting6663.sell(
            solAmount = e.solAmount,
            recordedPnl = e.pnlSol,
            recordedFee = e.feeSol,
            entryCost = e.entryCostSol,
            soldCostBasis = e.soldCostBasisSol,
            grossProceeds = e.grossProceedsSol,
        ) else null
        val costBasisSol = if (isBuy) e.entryCostSol.takeIf { it > 0.0 } ?: e.solAmount.coerceAtLeast(0.0)
            else sellAmounts?.costBasis ?: 0.0
        val proceedsSol = sellAmounts?.grossProceeds ?: 0.0
        val gainLossSol = sellAmounts?.grossGain ?: 0.0
        // V5.0.9157 — a BUY row shows the fee its buy recorded (the 0.5 % app fee); it was written 0 on every buy. Informational:
        //    net totals are read from sell rows only, so nothing is counted twice.
        val feeSol = sellAmounts?.fee ?: (if (isBuy) e.feeSol.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0 else 0.0)
        val netGainSol = sellAmounts?.netGain ?: 0.0

        val costBasisUsd = costBasisSol * solUsd
        val proceedsUsd  = proceedsSol  * solUsd
        val gainLossUsd  = gainLossSol  * solUsd
        val feeUsd       = feeSol       * solUsd
        val netGainUsd   = netGainSol   * solUsd

        // Hard invariants per operator spec.
        if (isBuy) {
            if (proceedsUsd  != 0.0) v += "BUY_PROCEEDS_NON_ZERO"
            if (gainLossUsd  != 0.0) v += "BUY_GAINLOSS_NON_ZERO"
            if (netGainUsd   != 0.0) v += "BUY_NETGAIN_NON_ZERO"
        }
        if (isSell) {
            if (kotlin.math.abs(gainLossUsd - (proceedsUsd - costBasisUsd)) > 0.01)
                v += "SELL_GAIN_NOT_PROCEEDS_MINUS_COST"
            if (kotlin.math.abs(netGainUsd - (gainLossUsd - feeUsd)) > 0.01)
                v += "SELL_NETGAIN_NOT_GAIN_MINUS_FEE"
            if (proceedsUsd <= 0.0 && gainLossUsd > 0.0)
                v += "ZERO_PROCEEDS_POSITIVE_GAIN_IMPOSSIBLE"
        }
        return RowAccounting(
            costBasisSol, proceedsSol, gainLossSol, feeSol, netGainSol,
            costBasisUsd, proceedsUsd, gainLossUsd, feeUsd, netGainUsd,
            v.toList()
        )
    }

    private fun exportCsvFiltered(
        tokens: Map<String, TokenState>,
        modeFilter: String?,
        filePrefix: String
    ): Intent? {
        val allEntries = buildJournal(tokens)
        val filtered7063 = if (modeFilter != null) {
            allEntries.filter { it.mode.equals(modeFilter, ignoreCase = true) }
        } else {
            allEntries
        }

        // V5.0.7063 §4 — DEDUPLICATE ON THE IMMUTABLE ECONOMIC IDENTITY.
        //
        // Operator: runtime reports PARTIAL ok = 25, the CSV reports
        // PARTIAL_SELL = 50. Exactly 25 duplicate representations of the same
        // 25 events.
        //
        // The journal is a PROJECTION of the economic log, and the same durable
        // event can be projected more than once — V5.0.7058 found one route
        // (an id that failed accounting validation on load never entered the
        // dedupe set, so the next replay wrote it again as new). Fixing each
        // route one at a time leaves the export trusting that no route remains.
        // The export should not have to trust that: it should key on the
        // event's own immutable identity and emit each one once.
        //
        // Key is positionId + economicEventId, per §4. Explicitly NOT
        // timestamp/symbol/reason — those are what a re-projection reproduces
        // identically, which is precisely why they cannot separate a duplicate
        // from a genuine second sale at the same instant. A row with no event
        // id predates the scheme and is keyed on its full economic content so
        // it is never silently merged with a different sale.
        val seen7063 = HashSet<String>()
        var dupes7063 = 0
        val entries = reconcileQuantities9279(filtered7063.filter { e ->
            val key = JournalBuyEvidence.projectionKey(e)
            if (seen7063.add(key)) true else { dupes7063++; false }
        })
        if (dupes7063 > 0) {
            try {
                PipelineHealthCollector.labelInc("CSV_DUPLICATE_PROJECTION_SUPPRESSED_7063")
                ForensicLogger.lifecycle(
                    "CSV_DUPLICATE_PROJECTION_SUPPRESSED_7063",
                    "prefix=$filePrefix mode=${modeFilter ?: "all"} " +
                        "in=${filtered7063.size} out=${filtered7063.size - dupes7063} " +
                        "suppressed=$dupes7063 " +
                        "action=one_row_per_canonical_economic_event",
                )
            } catch (_: Throwable) {}
        }

        if (entries.isEmpty()) return null

        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val sb = StringBuilder()

        val solPrice = runCatching { com.lifecyclebot.engine.WalletManager.freshSolPrice8163() }
            .getOrNull()?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        fun usd(value: Double) = if (solPrice > 0.0) "%.2f".format(Locale.US, value) else ""
        fun usdSummary(value: Double) = if (solPrice > 0.0) "$" + usd(value) else "unavailable"

        // V5.0.3683 — rowType column added so footer/summary rows are never
        // emitted under the trade schema. TRADE rows hold accounting; SUMMARY
        // rows hold footer totals. Downstream readers filter by rowType.
        sb.appendLine(
            listOf(
                "rowType",
                "Date/Time",
                "Token Symbol",
                "Token Address (Mint)",
                "Transaction Type",
                "Trading Mode",
                "Mode Emoji",
                "Cost Basis (SOL)",
                "Price per Token (USD)",
                "Cost Basis (USD)",
                "Proceeds (USD)",
                "Gain/Loss (SOL)",
                "Gain/Loss (USD)",
                "Gain/Loss (%)",
                "Fee (SOL)",
                "Fee (USD)",
                "Net Gain (SOL)",
                "Net Gain (USD)",
                "Paper/Live",
                "Entry Score",
                "Exit Reason",
                "Invariants",
                "Notes",
                "Position ID",
                "Entry Timestamp",
                "Entry Price Snapshot (USD)",
                "Exit Price (USD)",
                "Entry Market Cap (USD)",
                "Entry Token Qty",
                "Sold Token Qty",
                "Remaining Token Qty",
                "Entry Cost Snapshot (SOL)",
                "Token Decimals",
                "Proof State",
                "Entry Price Source",
                "Entry Pool"
            ).plus(com.lifecyclebot.engine.truth.ExecTrace9087.COLUMNS_9087).plus(com.lifecyclebot.engine.truth.AfterExit9088.COLUMNS_9088)
                .plus(listOf("Transaction Signature", "Economic Event ID", "Proceeds (SOL)", "Approved Buy Price (USD)", "Pre-send Buy Quote (USD)", "Finalized Whole Position Net (SOL)")).plus(com.lifecyclebot.engine.truth.PositionExcursion8082.HOLD_COLUMNS_9397).plus(com.lifecyclebot.engine.truth.PositionExcursion8082.PATH_COLUMNS_9428).plus(com.lifecyclebot.engine.truth.StopFill9441.COLUMNS_9441).joinToString(",") + "," + com.lifecyclebot.engine.truth.ExecTrace9087.COLUMNS_9465.joinToString(",") + "," + (receiptColumns9465 + clocks9499 + com.lifecyclebot.engine.truth.ExecTrace9087.SHEET_FENCE_COLUMNS8323 + JournalBuyEvidence.columns).joinToString(",")   // V5.0.9465 — append provenance after all 81 original columns.
        )

        // Canonical row emission. Each row uses deriveRowAccounting; rows that
        // violate hard invariants are flagged but still emitted with an
        // INVARIANT_VIOLATED note so downstream tooling can audit.
        data class EmittedRow(val entry: JournalEntry, val acct: RowAccounting)
        val emitted = mutableListOf<EmittedRow>()
        val slices9465 = entries.filter { it.mode.equals("live", true) && isSellLike(it.side) }
            .map(::receiptSlice9465).groupBy { it.scope }   // export-local, no new trade-path I/O

        val cashEvents = if (entries.any { it.mode.equals("live", true) && (it.side.equals("BUY", true) || it.side == "SELL") })
            try { com.lifecyclebot.engine.truth.EconomicEventSchema6464.snapshot() } catch (_: Exception) { null }
            else null
        val buyEvidence = JournalBuyEvidence(entries, cashEvents, System.currentTimeMillis())
        val index9496 = try {
            val signatures = entries.asSequence().filter { it.side == "SELL" && it.mode.equals("live", true) }
                .map { it.signature9278 }.filter { it.isNotBlank() }.toSet()
            if (signatures.isEmpty() || cashEvents == null) null else com.lifecyclebot.engine.truth.JournalTerminal9496(
                cashEvents, signatures)
        } catch (_: Exception) { null }
        val whole9499 = WholeExitExport9499()
        entries.forEach { e ->
            val legacyInvalid = isInvalidAccounting(e)
            val acct = deriveRowAccounting(e, solPrice)
            val leg = if (e.mode.equals("live", true)) runCatching {
                com.lifecyclebot.engine.truth.ExecTrace9087.journalLeg9278(e.mint, e.side, e.signature9278)
                    ?.takeIf { it.matchesJournal(e.positionId, e.entryTsMs) }
            }.getOrNull() else null
            val invariantStr = if (acct.invariantViolations.isEmpty()) "OK"
                               else acct.invariantViolations.joinToString("|")
            val notes = if (legacyInvalid) "INVALID_LEGACY: zero price/proceeds with non-zero PnL"
                        else if (acct.invariantViolations.isNotEmpty()) "INVARIANT_VIOLATED"
                        else if (com.lifecyclebot.engine.truth.ExitEvidence9483.manual(e.reason)) "Manual trade via bot"
                        else if (e.reason.isBlank() || e.reason.equals("UNKNOWN", true)) "Trade origin unverified"
                        else "Trading bot automated trade"
            fun finalizedPositionNet9295(e: JournalEntry): String {
                val net = durableNet9496(e, index9496)
                if (!legacyInvalid && acct.invariantViolations.isEmpty() && e.mode.equals("live", true) && isSellLike(e.side)) {
                    val by = when {
                        com.lifecyclebot.engine.truth.ExitEvidence9483.manual(e.reason) -> WholeExitExport9499.Owner.MANUAL
                        e.reason.isBlank() || e.reason.equals("UNKNOWN", true) -> WholeExitExport9499.Owner.UNKNOWN
                        else -> WholeExitExport9499.Owner.AUTOMATIC
                    }
                    whole9499.add(e.positionId, e.mint, e.economicEventId, e.side.equals("SELL", true), net, by)
                }
                return net
            }
            // V5.0.7063 §4 — an INVALID_LEGACY row is a diagnostic, not a
            // trade. It was being emitted under rowType TRADE with an
            // explanatory note, which means every downstream reader that
            // filters on rowType — the operator's own reconciliation
            // included — counted it as accounting. A note is not a filter.
            // FORENSIC keeps the row exportable (nothing is deleted or
            // hidden, per the standing rule that nothing may be lost) while
            // taking it out of the trade schema it does not belong to.
            if (legacyInvalid) {
                try { PipelineHealthCollector.labelInc("CSV_INVALID_LEGACY_ROW_DEMOTED_7063") } catch (_: Throwable) {}
            }
            sb.appendLine(
                listOf(
                    if (legacyInvalid) "FORENSIC" else "TRADE",
                    sdf.format(Date(e.ts)),
                    e.symbol.csvEscape(),
                    e.mint,
                    e.side,
                    e.tradingMode.ifEmpty { "STANDARD" },
                    e.tradingModeEmoji.ifEmpty { "📈" },
                    "%.6f".format(acct.costBasisSol),
                    "%.10f".format(if (isSellLike(e.side) && e.exitPrice > 0.0) e.exitPrice else e.entryPrice),
                    usd(acct.costBasisUsd),
                    usd(acct.proceedsUsd),
                    "%.6f".format(acct.gainLossSol),
                    usd(acct.gainLossUsd),
                    (if (isSellLike(e.side)) {
                        JournalReceiptAccounting6663.netReturnPct(acct.costBasisSol, acct.netGainSol)
                    } else null)?.let { "%.2f".format(it) } ?: "",
                    "%.6f".format(acct.feeSol),
                    usd(acct.feeUsd),
                    "%.6f".format(acct.netGainSol),
                    usd(acct.netGainUsd),
                    e.mode.uppercase(),
                    "%.0f".format(e.score),
                    e.reason.csvEscape(),
                    invariantStr,
                    notes.csvEscape(),
                    e.positionId.csvEscape(),
                    if (e.entryTsMs > 0L) sdf.format(Date(e.entryTsMs)).csvEscape() else "",
                    "%.12f".format(e.entryPrice),
                    "%.12f".format(e.exitPrice),
                    "%.2f".format(e.entryMcapUsd),
                    "%.6f".format(e.entryQtyToken),
                    "%.6f".format(e.soldQtyToken),
                    "%.6f".format(e.remainingQtyToken),
                    "%.6f".format(e.entryCostSol),
                    e.entryDecimals.toString(),
                    e.proofState.csvEscape(),
                    e.entryPriceSource.csvEscape(),
                    e.entryPoolAddress.csvEscape()
                ).plus(exec9087(e, acct.proceedsSol, leg)).plus(afterExit9088(e))
                    .plus(listOf(e.signature9278.csvEscape(), e.economicEventId.csvEscape(),
                        if (isSellLike(e.side)) "%.9f".format(Locale.US, acct.proceedsSol) else "",
                        leg?.takeIf { it.side == "BUY" && it.approvedPrice9294 > 0 }?.approvedPrice9294?.toString().orEmpty(),
                        leg?.takeIf { it.side == "BUY" && it.approvedPrice9294 > 0 }?.quote9190?.toString().orEmpty(),
                        finalizedPositionNet9295(e))).plus(hold9397(e)).joinToString(",") + "," + stopFill9441(e, leg).joinToString(",") + "," + exec9465(leg).joinToString(",") + "," +
                        (receiptColumns9465(e, slices9465[receiptScope9465(e)].orEmpty()) + clockCells9499(e, leg) +
                            com.lifecyclebot.engine.truth.ExecTrace9087.sheetFenceColumns8323(leg) + buyEvidence.cells(e, leg)).joinToString(",") { it.csvEscape() }   // V5.0.9397 — the hold; 9441 — trigger vs fill
            )
            if (acct.invariantViolations.isEmpty() && !legacyInvalid) {
                emitted += EmittedRow(e, acct)
            }
        }

        // V5.0.3683 — Footer derived strictly from emitted rows that PASSED
        // invariants. Eliminates the dual-source drift the operator audit
        // flagged (row sum != footer sum).
        val tradeRows = emitted.map { it.entry }
        val tradeAcct = emitted.map { it.acct }

        val sells = emitted.filter { isSellLike(it.entry.side) }
        // V5.0.3809 — partial exits are real realized exits. Count them in WR,
        // trade count, avg win/loss, and realized P&L; fix their source math instead.
        val accountedSells = sells.mapNotNull { row ->
            JournalReceiptAccounting6663.netReturnPct(row.acct.costBasisSol, row.acct.netGainSol)
                ?.let { pct -> row to pct }
        }
        val decisiveSells = accountedSells.filter { isDecisive(it.second) }
        val wins = decisiveSells.count { isWin(it.second) }
        val losses = decisiveSells.count { isLoss(it.second) }
        val scratches = accountedSells.count { isScratch(it.second) }

        val totalGainSol   = sells.sumOf { it.acct.gainLossSol }
        val totalGainUsd   = sells.sumOf { it.acct.gainLossUsd }
        val totalFeeSol    = tradeAcct.sumOf { it.feeSol }
        val totalFeeUsd    = tradeAcct.sumOf { it.feeUsd }
        val totalNetSol    = sells.sumOf { it.acct.netGainSol }
        val totalNetUsd    = sells.sumOf { it.acct.netGainUsd }
        val totalVolumeSol = tradeAcct.sumOf { it.costBasisSol }
        val totalVolumeUsd = tradeAcct.sumOf { it.costBasisUsd }
        val winRate = if (wins + losses > 0) wins * 100.0 / (wins + losses) else 0.0

        val liveOnly = sells.filter { it.entry.mode.equals("live", ignoreCase = true) }
        val paperOnly = sells.filter { it.entry.mode.equals("paper", ignoreCase = true) }
        val liveNetUsd = liveOnly.sumOf { it.acct.netGainUsd }
        val paperNetUsd = paperOnly.sumOf { it.acct.netGainUsd }

        fun summary(kv: String, value: String) {
            sb.appendLine("SUMMARY,${kv.csvEscape()},,,,,,,,,,,,,,,,,,,,,,,,,,,,,,,,," + value.csvEscape())
        }

        sb.appendLine("")
        summary("=== SUMMARY (derived from emitted TRADE rows) ===", "")
        summary("Report Generated", sdf.format(Date()))
        summary("SOL Price at Export", usdSummary(solPrice))
        summary("Total Trades", tradeRows.size.toString())
        summary("Buy Transactions", tradeRows.count { it.side.equals("BUY", true) }.toString())
        summary("Sell Transactions", sells.size.toString())
        summary("Export build only (trade build may differ)", com.lifecyclebot.BuildConfig.VERSION_NAME + "@" + com.lifecyclebot.BuildConfig.GIT_SHA)
        summary("Hold observation window", "Retained chart extremes may include reads after sell confirmation. Require signed timestamps before using them as held returns.")
        summary("BUY clock basis", "Journal At may equal position entry before send. Cash event time can reflect recovery. Neither measures storage latency.")
        summary("Journal fee scope", "Fee and Total Fees cover journal fields only. A live BUY can show only the app fee. Its cash event records entry fees separately. Do not add both or subtract fees again from whole net.")
        summary("Trigger Gain and Fill vs Trigger", "Uses the latest retained hold point up to 5 s before the decision. A blank has no usable comparison.")
        summary("=== WHOLE LIVE POSITIONS ===", "Verified terminal net once per position. Ownership uses all visible sell reasons.")
        whole9499.rows().forEach { (label, value) -> summary(label, value) }
        summary("=== SALE SLICES AND TRANSACTION TOTALS ===", "Includes partial sales. Slice wins and net do not measure whole positions.")
        summary("Decisive Sells", decisiveSells.size.toString())
        summary("Scratch Sells", scratches.toString())
        summary("Unclassified Sells (No Economic Basis)", (sells.size - accountedSells.size).toString())
        summary("Wins", wins.toString())
        summary("Losses", losses.toString())
        summary("Win Rate", "${"%.1f".format(winRate)}%")
        summary("Total Volume (Cost Basis SOL)", "%.4f".format(totalVolumeSol))
        summary("Total Volume (Cost Basis USD)", usdSummary(totalVolumeUsd))
        summary("Realized Gain/Loss (SOL)", "%.6f".format(totalGainSol))
        summary("Realized Gain/Loss (USD)", usdSummary(totalGainUsd))
        summary("Total Fees (SOL)", "%.6f".format(totalFeeSol))
        summary("Total Fees (USD)", usdSummary(totalFeeUsd))
        summary("Sale slice net (SOL)", "%.6f".format(totalNetSol))
        summary("Sale slice net (USD)", usdSummary(totalNetUsd))
        summary("LIVE sale slice net (USD)", usdSummary(liveNetUsd))
        summary("PAPER Simulated Net (USD non-tax)", usdSummary(paperNetUsd))
        summary("DISCLAIMER", "Informational. PAPER lines are simulation only and must not be used for tax. Consult a tax professional.")

        val modeLabel = when (modeFilter?.lowercase()) {
            "paper" -> "PAPER"
            "live" -> "LIVE"
            else -> "ALL"
        }

        val filename = "${filePrefix}_${modeLabel}_${SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())}.csv"
        val file = File(ctx.cacheDir, filename)
        file.writeText(sb.toString())

        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "AATE Trade Journal - $modeLabel Trades - Tax Report")
            putExtra(Intent.EXTRA_TEXT, "${tradeRows.size} ${modeLabel.lowercase()} trades exported for tax reporting")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /**
     * Get stats for ALL trades
     */
    fun getStats(tokens: Map<String, TokenState>): JournalStats {
        return getStatsFiltered(buildJournal(tokens))
    }

    /**
     * Get stats for PAPER trades only
     */
    fun getPaperStats(tokens: Map<String, TokenState>): JournalStats {
        return getStatsFiltered(buildPaperJournal(tokens))
    }

    /**
     * Get stats for LIVE trades only
     */
    fun getLiveStats(tokens: Map<String, TokenState>): JournalStats {
        return getStatsFiltered(buildLiveJournal(tokens))
    }

    fun getStatsFiltered(entries: List<JournalEntry>): JournalStats {
        val sells = entries.filter { isSellLike(it.side) && !isInvalidAccounting(it) }
        // V5.0.3809 — partial exits are real realized outcomes and must drive WR.
        val accounted = sells.mapNotNull { entry ->
            val amt = deriveRowAccounting(entry, 1.0)
            if (amt.invariantViolations.isNotEmpty()) null
            else JournalReceiptAccounting6663.netReturnPct(amt.costBasisSol, amt.netGainSol)
                ?.let { pct -> entry to pct }
        }
        val decisiveTrades = accounted.filter { isDecisive(it.second) }
        val scratchTrades = accounted.filter { isScratch(it.second) }
        val wins = decisiveTrades.filter { isWin(it.second) }
        val losses = decisiveTrades.filter { isLoss(it.second) }

        val cappedWinsPct = wins.map { it.second }
        val cappedLossPct = losses.map { it.second }

        return JournalStats(
            totalTrades = decisiveTrades.size,
            totalWins = wins.size,
            totalLosses = losses.size,
            winRate = if (decisiveTrades.isNotEmpty()) {
                wins.size.toDouble() / decisiveTrades.size.toDouble() * 100.0
            } else {
                0.0
            },
            totalPnlSol = sells.sumOf { deriveRowAccounting(it, 1.0).netGainSol },
            bestTrade = accounted.maxByOrNull { it.second }?.first,
            worstTrade = accounted.minByOrNull { it.second }?.first,
            avgWinPct = if (cappedWinsPct.isNotEmpty()) cappedWinsPct.average() else 0.0,
            avgLossPct = if (cappedLossPct.isNotEmpty()) cappedLossPct.average() else 0.0,
            totalVolumeSol = sells.sumOf { it.solAmount },
            scratchCount = scratchTrades.size,
        )
    }

    /**
     * Export as PDF - professional tax report format
     */
    fun exportPdf(tokens: Map<String, TokenState>): Intent? {
        val entries = buildJournal(tokens)
        val sells = entries.filter { isSellLike(it.side) && !isInvalidAccounting(it) }
        if (sells.isEmpty()) return null

        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        val solPrice = try {
            BotService.instance?.currencyManager?.getSolUsd() ?: 0.0
        } catch (_: Exception) {
            0.0
        }

        val document = PdfDocument()
        var pageNumber = 1
        val pageWidth = 612
        val pageHeight = 792

        val titlePaint = Paint().apply {
            color = Color.BLACK
            textSize = 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val headerPaint = Paint().apply {
            color = Color.parseColor("#63759B")
            textSize = 12f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val textPaint = Paint().apply {
            color = Color.BLACK
            textSize = 10f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }
        val greenPaint = Paint(textPaint).apply { color = Color.parseColor("#16E6A1") }
        val redPaint = Paint(textPaint).apply { color = Color.parseColor("#FF4D6D") }
        val amberPaint = Paint(textPaint).apply { color = Color.parseColor("#FFB020") }

        // V5.0.8419 — the PDF's win rate, totals and row colours read the sold-cost-basis receipt, as the CSV footer and
        // getStatsFiltered have since V5.0.8365; a quoted mark percentage never classifies a realised SOL loss as a win,
        // and a sell with no economic basis is reported unclassified rather than classified from its mark.
        val pdfAcct8419 = sells.map { it to deriveRowAccounting(it, solPrice) }
        val accountedPdf8419 = pdfAcct8419.mapNotNull { row ->
            JournalReceiptAccounting6663.netReturnPct(row.second.costBasisSol, row.second.netGainSol)
                ?.let { pct -> row.first to pct }
        }
        val decisiveSells = accountedPdf8419.filter { isDecisive(it.second) }
        val wins = decisiveSells.count { isWin(it.second) }
        val losses = decisiveSells.count { isLoss(it.second) }
        val scratches = accountedPdf8419.count { isScratch(it.second) }
        val unclassified8419 = sells.size - accountedPdf8419.size

        val totalPnlSol = pdfAcct8419.sumOf { it.second.gainLossSol }
        val totalPnlUsd = totalPnlSol * solPrice
        val totalFeeSol = pdfAcct8419.sumOf { it.second.feeSol }
        val totalFeeUsd = totalFeeSol * solPrice
        val winRate = if (wins + losses > 0) wins * 100.0 / (wins + losses) else 0.0

        var pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create()
        var page = document.startPage(pageInfo)
        var canvas: Canvas = page.canvas
        var y = 50f

        canvas.drawText("AATE - Cryptocurrency Trading Tax Report", 50f, y, titlePaint)
        y += 30f
        canvas.drawText(
            "Generated: ${SimpleDateFormat("MMMM dd, yyyy 'at' HH:mm", Locale.US).format(Date())}",
            50f,
            y,
            textPaint
        )
        y += 40f

        canvas.drawText("═══════════════════════════════════════════════════════════", 50f, y, textPaint)
        y += 20f
        canvas.drawText("SUMMARY", 50f, y, headerPaint)
        y += 25f

        canvas.drawText("Total Sell Transactions:  ${sells.size}", 50f, y, textPaint)
        y += 18f
        canvas.drawText("Decisive Sells:           ${decisiveSells.size}", 50f, y, textPaint)
        y += 18f
        canvas.drawText("Scratch Sells:            $scratches", 50f, y, textPaint)
        y += 18f
        canvas.drawText("Unclassified Sells:       $unclassified8419 (no economic basis)", 50f, y, textPaint)
        y += 18f
        canvas.drawText("Win Rate:                 ${String.format("%.1f", winRate)}% ($wins wins / $losses losses)", 50f, y, textPaint)
        y += 25f

        canvas.drawText("SOL Price at Export:      \$${String.format("%.2f", solPrice)}", 50f, y, textPaint)
        y += 25f

        val pnlPaint = if (totalPnlUsd >= 0.0) greenPaint else redPaint
        canvas.drawText("Total Realized Gain/Loss: ", 50f, y, textPaint)
        canvas.drawText("\$${String.format("%,.2f", totalPnlUsd)} (${String.format("%.4f", totalPnlSol)} SOL)", 220f, y, pnlPaint)
        y += 18f

        canvas.drawText(
            "Total Transaction Fees:   \$${String.format("%.2f", totalFeeUsd)} (${String.format("%.6f", totalFeeSol)} SOL)",
            50f,
            y,
            textPaint
        )
        y += 18f

        val netPnl = totalPnlUsd - totalFeeUsd
        val netPaint = if (netPnl >= 0.0) greenPaint else redPaint
        canvas.drawText("NET Gain/Loss (after fees): ", 50f, y, textPaint)
        canvas.drawText("\$${String.format("%,.2f", netPnl)}", 230f, y, netPaint)
        y += 30f

        canvas.drawText("═══════════════════════════════════════════════════════════", 50f, y, textPaint)
        y += 40f

        canvas.drawText("DETAILED TRADE LOG", 50f, y, headerPaint)
        y += 25f
        canvas.drawText("Date/Time            Token          P&L (USD)     P&L (%)    Mode", 50f, y, textPaint)
        y += 5f
        canvas.drawText("─────────────────────────────────────────────────────────────", 50f, y, textPaint)
        y += 18f

        val itemsPerPage = 35
        var itemCount = 0

        for ((entry, acct) in pdfAcct8419) {
            if (itemCount > 0 && itemCount % itemsPerPage == 0) {
                document.finishPage(page)
                pageNumber++
                pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create()
                page = document.startPage(pageInfo)
                canvas = page.canvas
                y = 50f

                canvas.drawText("AATE Tax Report - Page $pageNumber", 50f, y, headerPaint)
                y += 30f
                canvas.drawText("Date/Time            Token          P&L (USD)     P&L (%)    Mode", 50f, y, textPaint)
                y += 5f
                canvas.drawText("─────────────────────────────────────────────────────────────", 50f, y, textPaint)
                y += 18f
            }

            val dateStr = sdf.format(Date(entry.ts))
            val symbolStr = entry.symbol.take(12).padEnd(12)
            // V5.0.8419 — each row's USD and % are its net realised receipt; a row without a basis prints n/a in amber.
            val pct8419 = JournalReceiptAccounting6663.netReturnPct(acct.costBasisSol, acct.netGainSol)
            val pnlUsd = acct.netGainSol * solPrice
            val pnlStr = String.format("%+,.2f", pnlUsd).padStart(10)
            val pctStr = (if (pct8419 != null) String.format("%+.1f%%", pct8419) else "n/a").padStart(8)
            val modeStr = entry.tradingMode.take(10)

            val linePaint = when {
                pct8419 != null && isWin(pct8419) -> greenPaint
                pct8419 != null && isLoss(pct8419) -> redPaint
                else -> amberPaint
            }

            canvas.drawText("$dateStr  $symbolStr  $pnlStr   $pctStr    $modeStr", 50f, y, linePaint)
            y += 16f
            itemCount++
        }

        y += 20f
        canvas.drawText("─────────────────────────────────────────────────────────────", 50f, y, textPaint)
        y += 20f
        canvas.drawText("DISCLAIMER: This report is for informational purposes only.", 50f, y, textPaint)
        y += 14f
        canvas.drawText("Consult a qualified tax professional for accurate tax advice.", 50f, y, textPaint)

        document.finishPage(page)

        val filename = "AATE_TaxReport_${SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())}.pdf"
        val file = File(ctx.cacheDir, filename)
        document.writeTo(FileOutputStream(file))
        document.close()

        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "AATE Cryptocurrency Tax Report")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /**
     * Export in IRS Form 8949 compatible format
     */
    fun exportIrs8949(tokens: Map<String, TokenState>): Intent? {
        val entries = buildJournal(tokens)
        val sells = entries.filter { isSellLike(it.side) && !isInvalidAccounting(it) }
        if (sells.isEmpty()) return null

        val sdf = SimpleDateFormat("MM/dd/yyyy", Locale.US)
        val solPrice = try {
            BotService.instance?.currencyManager?.getSolUsd() ?: 0.0
        } catch (_: Exception) {
            0.0
        }

        val sb = StringBuilder()

        sb.appendLine("IRS FORM 8949 - SALES AND DISPOSITIONS OF CAPITAL ASSETS")
        sb.appendLine("Part I - Short-Term Capital Gains and Losses (Assets Held One Year or Less)")
        sb.appendLine("Check Box A, B, or C: [X] Box A - Short-term transactions reported on Form 1099-B")
        sb.appendLine("")
        sb.appendLine("(a) Description of property,(b) Date acquired,(c) Date sold,(d) Proceeds (USD),(e) Cost basis (USD),(f) Code,(g) Adjustment,(h) Gain or (loss)")

        val tradesByMint = entries.groupBy { it.mint }

        for (sell in sells) {
            val buyForThisSell = tradesByMint[sell.mint]
                ?.filter { it.side == "BUY" && it.ts < sell.ts }
                ?.maxByOrNull { it.ts }

            val dateAcquired = if (buyForThisSell != null) sdf.format(Date(buyForThisSell.ts)) else "VARIOUS"
            val dateSold = sdf.format(Date(sell.ts))

            val costBasisUsd = sell.solAmount * solPrice
            val proceedsUsd = (sell.solAmount + sell.pnlSol) * solPrice
            val gainLossUsd = sell.pnlSol * solPrice

            val description = "${String.format("%.6f", sell.solAmount)} SOL - ${sell.symbol} (Solana)"

            sb.appendLine(
                listOf(
                    description.csvEscape(),
                    dateAcquired,
                    dateSold,
                    String.format("%.2f", proceedsUsd),
                    String.format("%.2f", costBasisUsd),
                    "",
                    "",
                    String.format("%.2f", gainLossUsd)
                ).joinToString(",")
            )
        }

        val totalProceeds = sells.sumOf { (it.solAmount + it.pnlSol) * solPrice }
        val totalCostBasis = sells.sumOf { it.solAmount * solPrice }
        val totalGainLoss = sells.sumOf { it.pnlSol * solPrice }

        sb.appendLine("")
        sb.appendLine("TOTALS:,,,$${String.format("%.2f", totalProceeds)},\$${String.format("%.2f", totalCostBasis)},,,\$${String.format("%.2f", totalGainLoss)}")
        sb.appendLine("")
        sb.appendLine("═══════════════════════════════════════════════════════════════════")
        sb.appendLine("NOTES FOR TAX PREPARER:")
        sb.appendLine("- All transactions are SHORT-TERM (held less than 1 year)")
        sb.appendLine("- Asset type: Cryptocurrency (Solana network tokens)")
        sb.appendLine("- Trading via: Autonomous Algorithmic Trading Engine (AATE)")
        sb.appendLine("- SOL/USD rate at export: \$${String.format("%.2f", solPrice)}")
        sb.appendLine("- Report generated: ${SimpleDateFormat("MM/dd/yyyy HH:mm", Locale.US).format(Date())}")
        sb.appendLine("")
        sb.appendLine("DISCLAIMER: This is a summary for informational purposes.")
        sb.appendLine("Consult IRS Publication 544 and a qualified tax professional.")

        val filename = "AATE_IRS8949_${SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())}.csv"
        val file = File(ctx.cacheDir, filename)
        file.writeText(sb.toString())

        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "AATE IRS Form 8949 Export")
            putExtra(Intent.EXTRA_TEXT, "IRS Form 8949 compatible cryptocurrency trade report - ${sells.size} transactions")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /**
     * Export all formats
     */
    fun exportAll(tokens: Map<String, TokenState>): List<Pair<String, Intent>> {
        val results = mutableListOf<Pair<String, Intent>>()

        exportCsv(tokens)?.let { results.add("CSV Spreadsheet" to it) }
        exportPdf(tokens)?.let { results.add("PDF Tax Report" to it) }
        exportIrs8949(tokens)?.let { results.add("IRS Form 8949" to it) }

        return results
    }

    private fun buildKey(trade: Trade): String {
        val prefix = "${trade.mode}|${trade.mint}|${trade.positionId}|${trade.side}"
        return when {
            trade.economicEventId.isNotBlank() -> "$prefix|event|${trade.economicEventId}"
            trade.sig.isNotBlank() -> "$prefix|sig|${trade.sig}"
            else -> "$prefix|${trade.ts}|${trade.soldQtyToken}|${trade.sol}|${trade.reason}"
        }
    }

    private fun isWin(pnlPct: Double): Boolean = pnlPct >= WIN_THRESHOLD_PCT

    private fun isLoss(pnlPct: Double): Boolean = pnlPct <= LOSS_THRESHOLD_PCT

    private fun isScratch(pnlPct: Double): Boolean = !isWin(pnlPct) && !isLoss(pnlPct)

    private fun isDecisive(pnlPct: Double): Boolean = isWin(pnlPct) || isLoss(pnlPct)

    private fun String.csvEscape(): String {
        return if (contains(",") || contains("\"") || contains("\n")) {
            "\"${replace("\"", "\"\"")}\""
        } else {
            this
        }
    }
}
