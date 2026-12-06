package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.Trade
import com.lifecyclebot.engine.ErrorLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.engine.StrategyTruthLedger
import com.lifecyclebot.engine.TradeHistoryStore
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.6648 — fail-closed desk/book performance projection.
 *
 * Performance is never inferred from the screen that asks for it. Every clean
 * terminal is assigned to exactly one explicit book. Unknown legacy rows stay
 * in UNCLASSIFIED and cannot affect a desk WR, streak, reward, sizing or PnL.
 * PORTFOLIO is the only deliberately mixed projection and remains named as such.
 */
object DeskPerformanceAuthority6648 {
    enum class Book { MEME, CRYPTO, PERPS, STOCKS, FOREX, METALS, COMMODITIES, UNCLASSIFIED, PORTFOLIO }

    data class Snapshot(
        val book: Book,
        val mode: String = "paper",
        val trades: Int = 0,
        val wins: Int = 0,
        val losses: Int = 0,
        val scratches: Int = 0,
        val realizedPnlSol: Double? = null,
        val profitFactor: Double = 0.0,
        val avgWinPct: Double = 0.0,
        val avgLossPct: Double = 0.0,
        val refreshedAtMs: Long = 0L,
        val source: String = "WARMUP",
        val recentSellLegs: List<Trade> = emptyList(),
    ) {
        val decisive: Int get() = wins + losses
        val winRate: Double get() = if (decisive > 0) wins * 100.0 / decisive else 0.0
        val ready: Boolean get() = refreshedAtMs > 0L
    }

    private val cache = ConcurrentHashMap<String, Snapshot>()
    private val refreshRunning = AtomicBoolean(false)
    private val lastRefreshMs = AtomicLong(0L)
    private val io = Executors.newSingleThreadExecutor { r ->
        Thread(r, "DeskPerformance6648").apply { isDaemon = true }
    }

    fun snapshot(book: Book, mode: String = "paper"): Snapshot {
        refreshAsync()
        val normalizedMode = requestedMode(mode)
        return cache[key(book, normalizedMode)] ?: Snapshot(book = book, mode = normalizedMode)
    }

    /**
     * V5.0.7782 — real-money view for the screens. snapshot() is the learner's
     * clean-terminal projection: it drops partial sells and wallet-recovered
     * inventory, which is right for training and wrong for showing money. On a
     * fresh 5.0.7781 install two live stop-outs (both partial, one recovered)
     * read Journal 2 trades / -$2.17 against Home 0 trades / +0.00. This view
     * books every realized sell leg, grouped into one trade per position, the
     * same quantity the Journal header shows. Learners keep reading snapshot().
     */
    fun accountSnapshot(book: Book, mode: String = "paper"): Snapshot {
        refreshAsync()
        val normalizedMode = requestedMode(mode)
        return accountCache[key(book, normalizedMode)] ?: Snapshot(book = book, mode = normalizedMode)
    }

    private val accountCache = ConcurrentHashMap<String, Snapshot>()

    /** One synthetic SELL row per position carrying the summed realized PnL of all its legs. */
    internal fun accountRows7782(raw: List<Trade>): List<Trade> {
        val legs = raw.filter {
            val side = it.side.trim().uppercase()
            side == "SELL" || side == "PARTIAL_SELL"
        }
        return legs.groupBy { leg ->
            leg.positionId.ifBlank { "${leg.mint}|${leg.entryTsMs}|${leg.mode}" }
        }.values.map { group ->
            val newest = group.maxByOrNull { it.ts } ?: group.first()
            val pnl = group.sumOf(::economicPnl)
            val basis = newest.entryCostSol.takeIf { it.isFinite() && it > 0.0 }
                ?: group.sumOf { it.soldCostBasisSol.takeIf { b -> b.isFinite() && b > 0.0 } ?: 0.0 }.takeIf { it > 0.0 }
            newest.copy(
                side = "SELL",
                pnlSol = pnl,
                netPnlSol = pnl,
                pnlPct = if (basis != null) pnl * 100.0 / basis else newest.pnlPct,
            )
        }
    }

    fun refreshAsync() {
        if (System.currentTimeMillis() - lastRefreshMs.get() < 15_000L) return
        if (!refreshRunning.compareAndSet(false, true)) return
        io.execute {
            try {
                refreshNow()
                lastRefreshMs.set(System.currentTimeMillis())
            } finally { refreshRunning.set(false) }
        }
    }

    internal fun classify(row: Trade): Book {
        val byId = AssetClass.fromPositionIdPrefix(row.positionId)
        val byLane = AssetClass.fromLane(row.tradingMode)
        val assetClass = when {
            byId != AssetClass.UNKNOWN -> byId
            byLane != AssetClass.UNKNOWN -> byLane
            else -> explicitLegacyMode(row.tradingMode)
        }
        return when (assetClass) {
            AssetClass.SOLANA_TOKEN -> Book.MEME
            AssetClass.CRYPTO_ALT -> Book.CRYPTO
            AssetClass.PERPS -> Book.PERPS
            AssetClass.STOCK -> Book.STOCKS
            AssetClass.FOREX -> Book.FOREX
            AssetClass.METAL -> Book.METALS
            AssetClass.COMMODITY -> Book.COMMODITIES
            AssetClass.UNKNOWN -> Book.UNCLASSIFIED
        }
    }

    private fun explicitLegacyMode(mode: String): AssetClass {
        val value = mode.trim().uppercase()
        return when {
            value.startsWith("STOCK") || value.startsWith("MARKETS_STOCK") -> AssetClass.STOCK
            value.startsWith("FOREX") || value.startsWith("FX_") -> AssetClass.FOREX
            value.startsWith("METAL") -> AssetClass.METAL
            value.startsWith("COMMOD") -> AssetClass.COMMODITY
            value.startsWith("PERP") || value.startsWith("MARKETS_PERP") -> AssetClass.PERPS
            value.startsWith("ALT") || value.startsWith("CRYPTO_ALT") || value.startsWith("CRYPTO_UNIVERSE") -> AssetClass.CRYPTO_ALT
            else -> AssetClass.UNKNOWN
        }
    }

    internal fun reduce(rows: List<Trade>, mode: String, accountingAvailable: Boolean): Map<Book, Snapshot> {
        val now = System.currentTimeMillis()
        val normalizedMode = requestedMode(mode)
        val modeRows = rows.filter { rowMode(it.mode) == normalizedMode }
        val grouped = modeRows.groupBy(::classify)
        val deskBooks = Book.values().filter { it != Book.PORTFOLIO }
        val reduced = LinkedHashMap<Book, Snapshot>()
        for (book in deskBooks) {
            val bookRows = grouped[book].orEmpty()
            val pnl = if (accountingAvailable) bookRows.sumOf(::economicPnl) else null
            val wins = bookRows.count { outcome(it) == CanonicalOutcomeClassifier6576.Class.WIN }
            val losses = bookRows.count { outcome(it) == CanonicalOutcomeClassifier6576.Class.LOSS }
            val grossWin = bookRows.sumOf { economicPnl(it).coerceAtLeast(0.0) }
            val grossLoss = -bookRows.sumOf { economicPnl(it).coerceAtMost(0.0) }
            val winPcts = bookRows.filter { outcome(it) == CanonicalOutcomeClassifier6576.Class.WIN }.map { canonicalReturnPct(it) }
            val lossPcts = bookRows.filter { outcome(it) == CanonicalOutcomeClassifier6576.Class.LOSS }.map { canonicalReturnPct(it) }
            reduced[book] = Snapshot(
                book = book,
                mode = normalizedMode,
                trades = bookRows.size,
                wins = wins,
                losses = losses,
                scratches = bookRows.size - wins - losses,
                realizedPnlSol = pnl,
                profitFactor = if (grossLoss > 0.0) grossWin / grossLoss else if (grossWin > 0.0) 9.99 else 0.0,
                avgWinPct = winPcts.takeIf { it.isNotEmpty() }?.average() ?: 0.0,
                avgLossPct = lossPcts.takeIf { it.isNotEmpty() }?.average() ?: 0.0,
                refreshedAtMs = now,
                source = "STRATEGY_TRUTH_LEDGER:${if (accountingAvailable) "RECONCILED" else "ACCOUNT_UNAVAILABLE"}",
            )
        }
        val portfolioRows = modeRows.filter { classify(it) != Book.UNCLASSIFIED }
        val portfolioWins = portfolioRows.count { outcome(it) == CanonicalOutcomeClassifier6576.Class.WIN }
        val portfolioLosses = portfolioRows.count { outcome(it) == CanonicalOutcomeClassifier6576.Class.LOSS }
        val portfolioGrossWin = portfolioRows.sumOf { economicPnl(it).coerceAtLeast(0.0) }
        val portfolioGrossLoss = -portfolioRows.sumOf { economicPnl(it).coerceAtMost(0.0) }
        val portfolioWinPcts = portfolioRows.filter { outcome(it) == CanonicalOutcomeClassifier6576.Class.WIN }.map { canonicalReturnPct(it) }
        val portfolioLossPcts = portfolioRows.filter { outcome(it) == CanonicalOutcomeClassifier6576.Class.LOSS }.map { canonicalReturnPct(it) }
        reduced[Book.PORTFOLIO] = Snapshot(
            book = Book.PORTFOLIO,
            mode = normalizedMode,
            trades = portfolioRows.size,
            wins = portfolioWins,
            losses = portfolioLosses,
            scratches = portfolioRows.size - portfolioWins - portfolioLosses,
            realizedPnlSol = if (accountingAvailable) portfolioRows.sumOf(::economicPnl) else null,
            profitFactor = if (portfolioGrossLoss > 0.0) portfolioGrossWin / portfolioGrossLoss else if (portfolioGrossWin > 0.0) 9.99 else 0.0,
            avgWinPct = portfolioWinPcts.takeIf { it.isNotEmpty() }?.average() ?: 0.0,
            avgLossPct = portfolioLossPcts.takeIf { it.isNotEmpty() }?.average() ?: 0.0,
            refreshedAtMs = now,
            source = "EXPLICIT_PORTFOLIO:${if (accountingAvailable) "RECONCILED" else "ACCOUNT_UNAVAILABLE"}",
        )
        return reduced
    }

    private fun refreshNow() {
        val raw = TradeHistoryStore.getRecentValidClosedTradesRaw(limit = 50_000, includePartials = true)
        val clean = StrategyTruthLedger.clean(raw, raw.size).rows
        for (mode in listOf("paper", "live")) {
            val account = UnifiedAccountSnapshot6635.lastSnapshot()
            val available = mode == "live" ||
                (account.mode == mode && account.status == UnifiedAccountSnapshot6635.Status.RECONCILED && account.accountAvailable)
            reduce(clean, mode, available).forEach { (book, snapshot) -> cache[key(book, mode)] = snapshot }
        }
        val account7782 = accountRows7782(raw)
        for (mode in listOf("paper", "live")) {
            val recent = raw.asSequence().filter { rowMode(it.mode) == mode }.take(4).toList()
            reduce(account7782, mode, true).forEach { (book, snapshot) ->
                accountCache[key(book, mode)] = snapshot.copy(
                    source = "ACCOUNT_REALIZED_LEGS_7782",
                    recentSellLegs = if (book == Book.PORTFOLIO) recent else emptyList(),
                )
            }
        }
        val unclassified = listOf("paper", "live").sumOf { cache[key(Book.UNCLASSIFIED, it)]?.trades ?: 0 }
        if (unclassified > 0) {
            PipelineHealthCollector.labelInc("DESK_PERFORMANCE_UNCLASSIFIED_ROWS_6648")
            ErrorLogger.warn("DeskPerformance6648", "UNCLASSIFIED terminal rows=$unclassified excludedFromAllDeskStats=true")
        }
    }

    private fun economicPnl(row: Trade): Double = when {
        row.netPnlSol.isFinite() && row.netPnlSol != 0.0 -> row.netPnlSol
        row.pnlSol.isFinite() -> row.pnlSol
        else -> 0.0
    }

    private fun canonicalReturnPct(row: Trade): Double {
        if (row.pnlPct.isFinite()) return row.pnlPct
        val basis = row.soldCostBasisSol.takeIf { it.isFinite() && it > 0.0 }
            ?: row.entryCostSol.takeIf { it.isFinite() && it > 0.0 }
            ?: return 0.0
        return economicPnl(row) * 100.0 / basis
    }

    private fun outcome(row: Trade): CanonicalOutcomeClassifier6576.Class =
        CanonicalOutcomeClassifier6576.classifyReadonly(canonicalReturnPct(row))

    private fun requestedMode(mode: String): String = if (mode.equals("live", true)) "live" else "paper"
    private fun rowMode(mode: String): String = when {
        mode.equals("paper", true) -> "paper"
        mode.equals("live", true) -> "live"
        else -> "unclassified"
    }
    private fun key(book: Book, mode: String): String = "${requestedMode(mode)}:${book.name}"

    internal fun resetForTest() {
        cache.clear()
        accountCache.clear()
        refreshRunning.set(false)
        lastRefreshMs.set(0L)
    }
}
