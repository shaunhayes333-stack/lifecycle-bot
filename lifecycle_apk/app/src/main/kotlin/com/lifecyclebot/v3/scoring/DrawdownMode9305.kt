package com.lifecyclebot.v3.scoring

import com.lifecyclebot.data.Trade
import java.util.ArrayDeque
import kotlin.math.abs

/** Two fixed books. Providers run only under a book's refresh lock, never its balance lock. */
internal class DrawdownMode9305(
    private val readSells: () -> List<Trade>,
    private val readPaperLifetime: () -> Int,
    private val readLiveTerminalCloses: () -> Int,
    private val journalRevision: () -> Long,
    private val clock: () -> Long = System::currentTimeMillis,
    private val windowMs: Long = 4L * 3600_000L,
    private val cacheMs: Long = 5_000L,
) {
    data class Journal(
        val aggression: Double, val decisive: Int, val wrPct: Double, val profitFactor: Double,
        val currentLossStreak: Int, val longestLossStreak: Int,
        val currentDrawdownPct: Double, val maxDrawdownPct: Double,
    ) {
        fun line(): String = "journal n=$decisive WR=${"%.1f".format(wrPct)}% PF=${"%.2f".format(profitFactor)} lossStreak=$currentLossStreak maxLossStreak=$longestLossStreak DD=${"%.1f".format(currentDrawdownPct)}% maxDD=${"%.1f".format(maxDrawdownPct)}% aggr=${"%.2f".format(aggression)}"
    }

    data class Read(val paper: Boolean, val balanceAggression: Double, val journal: Journal?, val maturityCloses: Int?) {
        fun diagnosticLine(): String = "mode=${if (paper) "PAPER" else "LIVE"} maturitySource=${if (paper) "BLENDED_LIFETIME_SELLS" else "LIVE_TERMINAL_CLOSES"} maturityCloses=${maturityCloses ?: "UNKNOWN"}; " +
            (journal?.line() ?: "journal circuit warming up; balance aggression=${"%.2f".format(balanceAggression)}")
    }

    data class BalanceUpdate(val drawdownPct: Double, val aggression: Double, val bootstrapFloor: Double, val changed: Boolean)
    private data class Sample(val ts: Long, val balance: Double)
    private data class JournalCache(val atMs: Long, val revision: Long, val value: Journal?)
    private data class MaturityCache(val atMs: Long, val revision: Long, val closes: Int)
    private class Book {
        val balanceLock = Any()
        val refreshLock = Any()
        val samples = ArrayDeque<Sample>()
        @Volatile var aggression = 1.0
        @Volatile var journal: JournalCache? = null
        @Volatile var maturity: MaturityCache? = null
    }
    private val paperBook = Book()
    private val liveBook = Book()
    private fun book(paper: Boolean): Book = if (paper) paperBook else liveBook

    fun recordBalance(balanceSol: Double, paper: Boolean): BalanceUpdate? {
        val target = book(paper)
        val now = clock()
        return synchronized(target.balanceLock) {
            val samples = target.samples
            samples.addLast(Sample(now, balanceSol))
            while (samples.isNotEmpty() && now - samples.first().ts > windowMs) samples.removeFirst()
            if (samples.size < 2) return@synchronized null
            val peak = samples.maxOf { it.balance }
            if (peak <= 0.0) return@synchronized null
            val dd = ((peak - samples.last().balance) / peak * 100.0).coerceAtLeast(0.0)
            val raw = when { dd < 3.0 -> 1.0; dd < 6.0 -> 0.75; dd < 10.0 -> 0.50; else -> 0.25 }
            val window = if (paper) 120 else 60
            val floor = if (samples.size < window) { if (paper) 0.60 else 0.50 } else 0.0
            val aggression = raw.coerceAtLeast(floor)
            val changed = abs(target.aggression - aggression) > 0.01
            target.aggression = aggression
            BalanceUpdate(dd, aggression, floor, changed)
        }
    }

    fun read(paper: Boolean): Read {
        val target = book(paper)
        val now = clock()
        val journal = journal(target, paper, now)
        val maturity = if (paper) try { readPaperLifetime() } catch (_: Throwable) { null }
            else liveMaturity(now)
        return Read(paper, target.aggression, journal, maturity)
    }

    private fun journal(target: Book, paper: Boolean, now: Long): Journal? {
        fun reusable(c: JournalCache?): Boolean = c != null && now - c.atMs < cacheMs &&
            (if (paper) c.value != null else c.revision == journalRevision())
        try {
            target.journal.let { if (reusable(it)) return it?.value }
            return synchronized(target.refreshLock) {
                target.journal.let { if (reusable(it)) return@synchronized it?.value }
                val revision = journalRevision()
                val all = readSells()
                // PAPER retains its existing population. LIVE filters BEFORE the bounded tail.
                val sells = if (paper) all.takeLast(300) else all.asReversed().asSequence()
                    .filter { it.mode.equals("live", true) }.take(300).toList().asReversed()
                val value = summarize(sells)
                // A computed LIVE-empty result is cacheable; an exception is not an empty corpus.
                if ((paper && value != null) || (!paper && revision == journalRevision())) {
                    target.journal = JournalCache(now, revision, value)
                }
                value
            }
        } catch (_: Throwable) { return target.journal?.value }
    }

    private fun liveMaturity(now: Long): Int? {
        fun reusable(c: MaturityCache?): Boolean = c != null && now - c.atMs < cacheMs && c.revision == journalRevision()
        return try {
            liveBook.maturity.let { if (reusable(it)) return it?.closes }
            synchronized(liveBook.refreshLock) {
                liveBook.maturity.let { if (reusable(it)) return@synchronized it?.closes }
                val revision = journalRevision()
                val closes = readLiveTerminalCloses()
                if (revision == journalRevision()) liveBook.maturity = MaturityCache(now, revision, closes)
                closes
            }
        } catch (_: Throwable) { null }
    }

    private fun summarize(sells: List<Trade>): Journal? {
        if (sells.size < 20) return null
        val decisive = sells.filter { it.pnlPct >= 0.5 || it.pnlPct <= -2.0 }.takeLast(120)
        if (decisive.size < 20) return null
        val wins = decisive.count { it.pnlPct >= 0.5 }
        val losses = decisive.count { it.pnlPct <= -2.0 }
        val wr = if (wins + losses > 0) wins.toDouble() * 100.0 / (wins + losses).toDouble() else 50.0
        val grossWin = decisive.filter { it.pnlSol > 0.0 }.sumOf { it.pnlSol }
        val grossLoss = abs(decisive.filter { it.pnlSol < 0.0 }.sumOf { it.pnlSol })
        val pf = if (grossLoss > 1e-9) grossWin / grossLoss else if (grossWin > 0.0) 2.0 else 0.0
        var curLoss = 0
        var longestLoss = 0
        var runningLoss = 0
        decisive.forEach { t ->
            if (t.pnlPct <= -2.0) { runningLoss++; longestLoss = maxOf(longestLoss, runningLoss) }
            else if (t.pnlPct >= 0.5) runningLoss = 0
        }
        for (t in decisive.asReversed()) {
            if (t.pnlPct <= -2.0) curLoss++ else if (t.pnlPct >= 0.5) break
        }
        val (currentDd, maxDd) = drawdowns(decisive)
        val aggression = when {
            curLoss >= 30 || longestLoss >= 35 || currentDd >= 50.0 || (wr < 15.0 && pf < 0.50) -> 0.25
            curLoss >= 15 || longestLoss >= 20 || currentDd >= 30.0 || (wr < 20.0 && pf < 0.70) -> 0.35
            curLoss >= 8 || longestLoss >= 12 || currentDd >= 15.0 || wr < 30.0 -> 0.55
            wr < 40.0 || pf < 0.90 -> 0.75
            else -> 1.0
        }
        return Journal(aggression, decisive.size, wr, pf, curLoss, longestLoss, currentDd, maxDd)
    }

    private fun drawdowns(decisive: List<Trade>): Pair<Double, Double> {
        var equity = 0.0
        var peak = 0.0
        var grossDeployed = 0.0
        var maxDd = 0.0
        var currentDd = 0.0
        decisive.forEach { t ->
            val pnl = if (t.pnlSol.isFinite()) t.pnlSol else 0.0
            val notional = abs(t.sol).takeIf { it > 0.0 } ?: abs(pnl).coerceAtLeast(0.0001)
            grossDeployed += notional
            equity += pnl
            if (equity > peak) peak = equity
            val dd = peak - equity
            val denom = if (peak >= 0.05) peak else grossDeployed
            val ddPct = if (dd > 0.0 && denom > 0.0) (dd / denom * 100.0).coerceIn(0.0, 100.0) else 0.0
            if (ddPct > maxDd) maxDd = ddPct
            currentDd = ddPct
        }
        return currentDd to maxDd
    }
}
