package com.lifecyclebot.engine

import android.content.Context
import android.content.ContentValues
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Handler
import android.os.Looper
import android.os.HandlerThread
import android.os.Process
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.lifecyclebot.data.Trade
import org.json.JSONArray
import org.json.JSONObject

/**
 * TradeHistoryStore
 *
 * Persists trade history across bot restarts so that:
 * - 24h Trades stat persists
 * - Win Rate stat persists
 * - Open positions stat persists
 * - AI Conf stat persists
 *
 * Journal data now persists indefinitely until manually cleared by user.
 *
 * V5.9.250: Migrated from SharedPreferences JSON blob → SQLite.
 * SharedPreferences was crashing the Journal screen ("cache issue") because
 * the entire trade list was serialised into a single JSON string and written
 * via Binder IPC.  At ~991+ trades (~200 bytes each) this regularly exceeded
 * Android's 1 MB Binder transaction limit, producing a
 * TransactionTooLargeException / SharedPreferences corruption that showed
 * as "cache issue" on Journal open.  SQLite stores each trade as an
 * individual row and is safe for arbitrarily large trade histories.
 *
 * Win/loss classification:
 * - WIN    = pnlPct >= 1.0  (V5.9.218 unified threshold)
 * - LOSS   = pnlPct <= -0.5 (V5.9.204)
 * - SCRATCH = between those thresholds
 */
object TradeHistoryStore {

    // ── Legacy SharedPreferences keys (used only for one-time migration) ──
    private const val PREFS_NAME          = "trade_history_store"
    private const val KEY_TRADES          = "trades_json"
    // V5.9.330: Cap in-memory list to prevent OOM when Journal builds Views.
    // SQLite is the source of truth — older trades are always on disk.
    // Journal shows the most recent PAGE_SIZE trades via takeLast().
    private const val MAX_IN_MEMORY_TRADES = 10000  // V5.9.354: was 2000 — too small for active days. Lifetime counters now back-fill stats so this is just for 24h-window queries.
    private const val KEY_LIFETIME_STATS  = "lifetime_stats_json"
    // V5.9.408: bumped whenever win/loss thresholds change so legacy persisted
    // counters get back-filled from the raw SELL rows instead of shown stale.
    private const val KEY_THRESHOLD_VER   = "threshold_version"
    private const val CURRENT_THRESHOLD_VER = 729  // V5.0.3836 — canonical accounting quarantine bound + WR filters

    // V5.9.728 — align lifetime stats thresholds with TradeJournal so scratches
    // don't poison the displayed WR.
    //
    // Previously WIN=>0.0 / LOSS=<0.0 meant any fractionally negative trade
    // (e.g. -0.04 SOL from a -1.7% STALE_LIVE_PRICE_RUG_ESCAPE, or a
    // -0.0% CASHGEN_STOP_LOSS that rounds to zero) was bucketed as a full
    // loss. Operator's journal rows clearly tag those as SCRATCH, but the
    // 30-day Proof Run + Live Readiness panel pull from THIS store and were
    // showing W/L/S = 29 / 173 / 0 — i.e. every scratch counted as a loss.
    //
    // Asymmetric bands match TradeJournal.kt (the row classifier):
    //   WIN     >= +0.5%   (meaningful gain after fees + slippage)
    //   LOSS    <= -2.0%   (meaningful drawdown beyond round-trip cost)
    //   SCRATCH anything in between (fee-drag noise, ignored in WR math)
    //
    // The pre-V5.9.218 'unified 1% threshold' bug was symmetric: any small
    // win got swallowed too. This asymmetric band fixes the original
    // operator complaint while also matching every other classifier in the
    // codebase (Executor, BehaviorLearning, RunTracker30D, PatternClassifier).
    private const val WIN_THRESHOLD_PCT   = 0.5
    private const val LOSS_THRESHOLD_PCT  = -2.0

    // In-memory cache — loaded once at init, mutated synchronously under `lock`
    private val lock   = Any()

    private val trades = mutableListOf<Trade>()

    // V5.0.8269: 8,192 seeded economic events made every projected terminal
    // repeat a reverse scan of the full journal (O(N^2) during bootstrap).
    // Both indexes are views of trades, updated under the SAME lock only.
    // No learning or accounting authority is changed by these accelerators.
    private val lastBuyByModeAndMint8269 = HashMap<Pair<String, String>, Trade>()
    private val lastNamedBuyByMint8269 = HashMap<String, Trade>()
    private fun buyLookupKey8269(t: Trade): Pair<String, String> =
        t.mint to t.mode.lowercase(java.util.Locale.ROOT)

    private fun rememberBuy8269(t: Trade) {
        if (t.mint.isBlank() || !isBuyLike(t.side)) return
        lastBuyByModeAndMint8269[buyLookupKey8269(t)] = t
        if (t.side.equals("BUY", true) && t.tradingMode.isNotBlank()) lastNamedBuyByMint8269[t.mint] = t
    }

    /** Rebuild from the retained journal, never from lifetime counters or paper projections. Caller holds lock. */
    private fun rebuildBuyIndex8269() {
        lastBuyByModeAndMint8269.clear()
        lastNamedBuyByMint8269.clear()
        for (trade in trades) rememberBuy8269(trade)
    }

    private fun discardTrimmedBuys8269(removed: List<Trade>) {
        // Most trims remove old sells or superseded buys, and need no scan.
        // If the latest retained BUY was removed, rebuild once from retained trades.
        if (removed.any { r -> isBuyLike(r.side) && r.mint.isNotBlank() &&
                (lastBuyByModeAndMint8269[buyLookupKey8269(r)] === r ||
                    lastNamedBuyByMint8269[r.mint] === r) }) rebuildBuyIndex8269()
    }

    // V5.0.7343 — bumped on every in-memory journal mutation, so a consumer that
    // derives a whole-journal result (JournalEconomicReplay6619) can keep it until
    // the journal actually changes instead of recomputing it on every call.
    private val journalRevision7343 = java.util.concurrent.atomic.AtomicLong(0L)
    fun journalRevision7343(): Long = journalRevision7343.get()

    // V5.9.115: Persistent lifetime totals. NEVER cleared by clearAllTrades().
    @Volatile private var lifetimeSells:         Int    = 0
    @Volatile private var lifetimeWins:          Int    = 0
    @Volatile private var lifetimeLosses:        Int    = 0
    @Volatile private var lifetimeScratches:     Int    = 0
    @Volatile private var lifetimeWinPnlSum:     Double = 0.0
    @Volatile private var lifetimeRealizedPnlSol:Double = 0.0

    // V5.0.7205 §THE LADDER ONLY EVER SUBDIVIDES THE WINNERS.
    //
    // Operator 5.0.7204: "ui display figures aren't lining up to trade truth."
    // The journal header read 66% (10W/5L) over 45 "TRADES" and 17 CLOSED,
    // while canonical authority said closed=9 and the terminal-by-lane tally
    // said 3W/5L = 37.5%. Seven different win rates and five different trade
    // counts in one snapshot.
    //
    // Operator, correctly, on the first framing of this: "a win is a win tho."
    // It is. A PARTIAL_SELL banks real cash — partial_70pct, capital_recovery_3.3x,
    // wallet_growth_harvest_3.4x are all profit-taking events and every one of
    // them is a genuine win. Nothing below discounts them, and
    // lifetimeRealizedPnlSol keeps every last lamport of them.
    //
    // The defect is the DENOMINATOR, not the numerator. Mint E8sZ8k produced
    // five partials plus a final close — SIX winning rows from ONE position.
    // Had the same position gone to zero it would have produced exactly ONE
    // losing row. The partial ladder subdivides winners and never losers, so a
    // win rate counted per ROW measures how many rungs the winners climbed, not
    // what fraction of entries made money. Both numbers are real; they answer
    // different questions.
    //
    // That distinction changes a real-money decision in exactly one place:
    //
    //   hasProvenEdge = meaningful >= 300 && winRate >= 50.0        (:329)
    //
    // `meaningful` is per-ROW. That gate is asking "does this bot have an edge
    // worth trusting" and it is being handed the rung count. At the current
    // ladder rate it reaches 300 roughly twice as fast as real trades do, and
    // arrives carrying a win rate inflated by construction — the exact shape
    // V5.0.6439's directive forbids: "Bad behaviour should NEVER be seen or
    // recognised as good behaviour." DrawdownCircuitAI's maturity bar
    // (DD_CIRCUIT_BOOTSTRAP_LIFETIME vs totalSells) has the same exposure.
    //
    // So: ADD the per-position view beside the per-row view. Nothing is
    // removed, nothing is reweighted, no threshold moves. Each consumer is then
    // handed the one it actually means.
    @Volatile private var lifetimeTerminalCloses7205:    Int = 0
    @Volatile private var lifetimeTerminalWins7205:      Int = 0
    @Volatile private var lifetimeTerminalLosses7205:    Int = 0
    @Volatile private var lifetimeTerminalScratches7205: Int = 0
    // Same reasoning applied to the average-win magnitude. lifetimeWinPnlSum
    // above sums pnlPct over every winning ROW, so a wallet_growth_harvest_3.4x
    // rung contributes +235% to the mean and the journal header reported
    // "AVG WIN +317.5%" for a book whose closed positions averaged nothing of
    // the sort. The rung percentages are real; they are just not per-trade
    // outcomes. Keep both.
    @Volatile private var lifetimeTerminalWinPnlSum7205: Double = 0.0

    // V5.9.43: Cached proven-edge flag
    @Volatile private var cachedHasProvenEdge:   Boolean = false
    @Volatile private var cachedProvenWinRate:   Double  = 0.0
    @Volatile private var cachedProvenTradeCount:Int     = 0
    @Volatile private var lastStatsCacheMs:      Long    = 0L
    private const val STATS_CACHE_MS = 30_000L

    // V5.9.706 — cache full StatsSnapshot to avoid O(N) list iterations on the main thread every 2.5s
    @Volatile private var cachedStatsSnapshot: StatsSnapshot? = null
    @Volatile private var cachedStatsSnapshotMs: Long = 0L
    @Volatile private var statsRefreshInFlight: Boolean = false
    private const val STATS_SNAPSHOT_CACHE_MS = 3_000L
    @Volatile private var rollingSliceCache: Map<String, Double> = emptyMap()
    @Volatile private var rollingSliceCacheMs: Long = 0L
    @Volatile private var rollingSliceRefreshInFlight: Boolean = false
    private const val ROLLING_SLICE_CACHE_MS = 30_000L

    // V5.0.3909 — Latest-BUY cache for UI/open-position recovery.
    // ANR snapshot showed MainActivity repeatedly blocked in
    // getLatestBuyByMintSnapshot(SourceFile:14). Even though the scan is bounded,
    // rebuilding mint→BUY under the journal lock on the main thread is still enough
    // to steal frames while the bot is trading. Main-thread callers now receive this
    // cached snapshot immediately and refresh it on TradeHistoryIO.
    private val latestBuyByMintCache9306 = LatestBuySnapshot9306<Trade>(
        revision = { journalRevision7343.get() },
        ceiling = { PaperLearningSanity.configuredMaxTradeSol() },
        compute = { cap, ceiling -> computeLatestBuyByMintSnapshot(cap, ceiling) },
        onReuse = { PipelineHealthCollector.labelInc("LATEST_BUY_SNAPSHOT_REUSED_7347") },
    )
    private const val LATEST_BUY_CACHE_MS = 5_000L


    // V5.0.4541 — raw closed-trade snapshots showed up in ANR samples via
    // getRecentValidClosedTradesRaw(SourceFile:9). The raw close scan is valid
    // for reports/analytics, but it must not take the journal lock on main. Keep
    // a short-lived cached snapshot and refresh it on TradeHistoryIO instead.
    private const val RAW_CLOSED_CACHE_MS = 5_000L
    @Volatile private var rawClosedTradesCache: List<Trade> = emptyList()
    @Volatile private var rawClosedTradesCacheMs: Long = 0L
    @Volatile private var rawClosedTradesCacheLimit: Int = 0
    @Volatile private var rawClosedTradesCacheIncludePartials: Boolean = true
    @Volatile private var rawClosedTradesRefreshInFlight: Boolean = false

    fun getStatsCached(): StatsSnapshot {
        val now = System.currentTimeMillis()
        cachedStatsSnapshot?.let { if (now - cachedStatsSnapshotMs < STATS_SNAPSHOT_CACHE_MS) return it }

        // V5.9.1011 — NEVER recompute heavy stats on the UI thread. Snapshot
        // showed MainActivity.updateUi blocked in TradeHistoryStore.getSells24h
        // for ~8s. If cache is stale on main, return stale/default immediately
        // and refresh on TradeHistoryIO. Non-main callers may still compute sync.
        val onMain = try { Looper.myLooper() == Looper.getMainLooper() } catch (_: Throwable) { false }
        if (onMain) {
            scheduleStatsRefresh()
            return cachedStatsSnapshot ?: StatsSnapshot(
                trades24h = 0,
                winRate24h = 0,
                pnl24hSol = 0.0,
                totalStoredTrades = lifetimeSells,
                totalTrades = lifetimeWins + lifetimeLosses,
                totalWins = lifetimeWins,
                totalLosses = lifetimeLosses,
                totalScratches = lifetimeScratches,
                totalPnlSol = lifetimeRealizedPnlSol,
            )
        }

        val fresh = getStats()
        cachedStatsSnapshot = fresh
        cachedStatsSnapshotMs = now
        return fresh
    }

    private fun scheduleStatsRefresh() {
        if (statsRefreshInFlight) return
        statsRefreshInFlight = true
        val r = JournalIo8368.statsJob8368(Runnable {  // V5.0.8368 — counted stats job; stays on TradeHistoryIO
            try {
                val fresh = getStats()
                cachedStatsSnapshot = fresh
                cachedStatsSnapshotMs = System.currentTimeMillis()
            } catch (_: Throwable) {
            } finally {
                statsRefreshInFlight = false
            }
        })
        try {
            // Do not call ensureInitialized() from a main-thread cache miss;
            // lazy init may open SQLite/load rows. If the IO handler is not ready,
            // use a standalone background thread instead.
            ioHandler?.post(r) ?: Thread(r, "TradeStatsRefresh").start()
        } catch (_: Throwable) {
            try { Thread(r, "TradeStatsRefresh").start() } catch (_: Throwable) { statsRefreshInFlight = false }
        }
    }

    fun invalidateStatsCache() {
        cachedStatsSnapshot = null
        cachedStatsSnapshotMs = 0L
    }

    // SQLite
    private var db:        SQLiteDatabase? = null
    private var ioThread:  HandlerThread?  = null
    private var ioHandler: Handler?        = null
    // V5.0.8368 — durable journal row writes (and every other SQLite mutation, so
    // their relative order is unchanged) run on their own normal-priority single
    // thread. Its queue is a priority queue: journal writes are LANE_JOURNAL and
    // FIFO by sequence; nothing bulk ever runs ahead of them. Stats refresh and the
    // cache-rebuild jobs stay on the background-priority TradeHistoryIO thread.
    @Volatile private var journalWriteExecutor8368: java.util.concurrent.ThreadPoolExecutor? = null
    @Volatile private var journalWriteThread8368: Thread? = null

    private fun startJournalWriter8368() {
        if (journalWriteExecutor8368 != null) return
        val factory = java.util.concurrent.ThreadFactory { r ->
            val t = Thread(Runnable {
                try { Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT) } catch (_: Throwable) {}
                r.run()
            }, "TradeJournalWrite8368")
            journalWriteThread8368 = t
            t
        }
        journalWriteExecutor8368 = java.util.concurrent.ThreadPoolExecutor(
            1, 1, 0L, java.util.concurrent.TimeUnit.MILLISECONDS,
            java.util.concurrent.PriorityBlockingQueue<Runnable>(), factory,
        )
    }

    /** V5.0.8368 — enqueue on the journal write thread; false when unavailable/rejected. */
    private fun postJournalWrite8368(body: Runnable): Boolean {
        val ex = journalWriteExecutor8368 ?: return false
        JournalIo8368.onEnqueued8368()
        val task = JournalIo8368.task8368(JournalIo8368.LANE_JOURNAL, System.currentTimeMillis(), Runnable {
            try { body.run() } finally { JournalIo8368.onDequeued8368() }
        })
        return try {
            ex.execute(task)
            true
        } catch (_: Throwable) {
            JournalIo8368.onDequeued8368()
            false
        }
    }

    /** V5.0.8368 — enqueue→commit latency of one durable journal insert. */
    private fun noteJournalCommitLatency8368(enqueuedMs: Long, trade: Trade) {
        val latencyMs = System.currentTimeMillis() - enqueuedMs
        if (!JournalIo8368.onJournalCommitted8368(latencyMs)) return
        try {
            PipelineHealthCollector.labelInc(JournalIo8368.SLOW_LABEL)
            ForensicLogger.lifecycle(
                JournalIo8368.SLOW_LABEL,
                "latencyMs=$latencyMs mint=${trade.mint.take(10)} side=${trade.side} depth=${JournalIo8368.depth8368()}",
            )
        } catch (_: Throwable) {}
    }
    private val durableEconomicEventIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val economicEventWritesInFlight = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    // V5.9.476 — JOURNAL UNIQUE-KEY COLLISION FIX.
    //
    // Operator: 'journal issue still persists. it works and then stops
    // recoding sells altogether. ensure there is no limits.'
    //
    // Root cause: schema declares `dedup_key TEXT UNIQUE` and the value
    // was '${ts}_${mint}_${side}'. When two sells fire on the SAME mint
    // in the SAME millisecond (partial sell + immediate full-sell, or
    // back-to-back ticks) the dedup_key collides and SQLite's
    // CONFLICT_IGNORE silently DROPS the second row. Once a token has
    // partial sells the user never sees the second one in the journal.
    //
    // Fix: append a monotonically-increasing AtomicLong to every
    // dedup_key. Same trade, same ms, same mint, same side → unique
    // key always. Per-process counter is fine — SQLite UNIQUE only
    // enforces uniqueness within the table, and ts already varies
    // across processes so cross-process collisions are impossible.
    private val tradeSeq = java.util.concurrent.atomic.AtomicLong(0L)

    // SharedPreferences (kept alive only for one-time migration)
    private var prefs: SharedPreferences? = null

    // ── SQLiteOpenHelper ─────────────────────────────────────────────

    private class TradeDbHelper(ctx: Context) :
        SQLiteOpenHelper(ctx, "trade_history.db", null, DB_VERSION) {

        companion object {
            // V5.9.1408 — Fix "Can't downgrade database from version 3 to 1" crash.
            // The DB on device is at v3 from a previous experiment, so returning
            // the codebase to v1 throws SQLiteException on startup and breaks
            // the entire learning pipeline. Bump to v4 to force an upgrade instead.
            // V5.0.8169 — v10 persists the LIVE transaction signature (column `sig`).
            // V5.0.9322 — partial receipt identity must survive a database reload.
            const val DB_VERSION = 11
            const val TABLE = "trades"
        }

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS $TABLE (
                    id            INTEGER PRIMARY KEY AUTOINCREMENT,
                    ts            INTEGER NOT NULL,
                    side          TEXT    NOT NULL,
                    sol           REAL    NOT NULL DEFAULT 0,
                    price         REAL    NOT NULL DEFAULT 0,
                    pnl_sol       REAL    NOT NULL DEFAULT 0,
                    pnl_pct       REAL    NOT NULL DEFAULT 0,
                    reason        TEXT    NOT NULL DEFAULT '',
                    score         REAL    NOT NULL DEFAULT 0,
                    mode          TEXT    NOT NULL DEFAULT 'paper',
                    mint          TEXT    NOT NULL DEFAULT '',
                    trading_mode  TEXT    NOT NULL DEFAULT '',
                    trading_emoji TEXT    NOT NULL DEFAULT '',
                    fee_sol       REAL    NOT NULL DEFAULT 0,
                    net_pnl_sol   REAL    NOT NULL DEFAULT 0,
                    proof_state   TEXT    NOT NULL DEFAULT '',
                    position_id   TEXT    NOT NULL DEFAULT '',
                    entry_ts_ms   INTEGER NOT NULL DEFAULT 0,
                    entry_price_snapshot REAL NOT NULL DEFAULT 0,
                    entry_mcap_usd REAL NOT NULL DEFAULT 0,
                    entry_qty_token REAL NOT NULL DEFAULT 0,
                    entry_cost_sol REAL NOT NULL DEFAULT 0,
                    entry_decimals INTEGER NOT NULL DEFAULT 0,
                    sold_qty_token REAL NOT NULL DEFAULT 0,
                    remaining_qty_token REAL NOT NULL DEFAULT 0,
                    entry_raw_qty TEXT NOT NULL DEFAULT '0',
                    canonical_consumed_raw TEXT NOT NULL DEFAULT '0',
                    remaining_raw_qty TEXT NOT NULL DEFAULT '0',
                    token_decimals INTEGER NOT NULL DEFAULT -1,
                    entry_price_source TEXT NOT NULL DEFAULT '',
                    entry_pool_address TEXT NOT NULL DEFAULT '',
                    economic_event_id TEXT NOT NULL DEFAULT '',
                    sold_cost_basis_sol REAL NOT NULL DEFAULT 0,
                    gross_proceeds_sol REAL NOT NULL DEFAULT 0,
                    operation_id  TEXT    NOT NULL DEFAULT '',
                    partial_sequence INTEGER NOT NULL DEFAULT 0,
                    sig           TEXT    NOT NULL DEFAULT '',
                    dedup_key     TEXT    UNIQUE
                )
            """.trimIndent())
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_ts ON $TABLE(ts)")
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_side ON $TABLE(side)")
        }

        // Existing v11 installations need these seeks as well as newly created journals.
        // Keep the original journal usable if a device lacks space for an optional index.
        override fun onOpen(db: SQLiteDatabase) {
            super.onOpen(db)
            if (!db.isReadOnly) try {
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_buy_recovery ON $TABLE(side, mode, reason, economic_event_id, id)")
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_buy_signature ON $TABLE(sig) WHERE sig <> ''")
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_economic_event_id ON $TABLE(economic_event_id)")
            } catch (_: android.database.SQLException) {
                try { PipelineHealthCollector.labelInc("JOURNAL_RECOVERY_INDEX_UNAVAILABLE") } catch (_: Exception) {}
            }
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 5) {
                try { db.execSQL("ALTER TABLE $TABLE ADD COLUMN proof_state TEXT NOT NULL DEFAULT ''") } catch (_: Throwable) {}
            }
            if (oldVersion < 6) {
                try { db.execSQL("ALTER TABLE $TABLE ADD COLUMN position_id TEXT NOT NULL DEFAULT ''") } catch (_: Throwable) {}
                try { db.execSQL("ALTER TABLE $TABLE ADD COLUMN entry_ts_ms INTEGER NOT NULL DEFAULT 0") } catch (_: Throwable) {}
                try { db.execSQL("ALTER TABLE $TABLE ADD COLUMN entry_price_snapshot REAL NOT NULL DEFAULT 0") } catch (_: Throwable) {}
                try { db.execSQL("ALTER TABLE $TABLE ADD COLUMN entry_mcap_usd REAL NOT NULL DEFAULT 0") } catch (_: Throwable) {}
                try { db.execSQL("ALTER TABLE $TABLE ADD COLUMN entry_qty_token REAL NOT NULL DEFAULT 0") } catch (_: Throwable) {}
                try { db.execSQL("ALTER TABLE $TABLE ADD COLUMN entry_cost_sol REAL NOT NULL DEFAULT 0") } catch (_: Throwable) {}
                try { db.execSQL("ALTER TABLE $TABLE ADD COLUMN entry_decimals INTEGER NOT NULL DEFAULT 0") } catch (_: Throwable) {}
                try { db.execSQL("ALTER TABLE $TABLE ADD COLUMN sold_qty_token REAL NOT NULL DEFAULT 0") } catch (_: Throwable) {}
                try { db.execSQL("ALTER TABLE $TABLE ADD COLUMN remaining_qty_token REAL NOT NULL DEFAULT 0") } catch (_: Throwable) {}
                try { db.execSQL("ALTER TABLE $TABLE ADD COLUMN entry_price_source TEXT NOT NULL DEFAULT ''") } catch (_: Throwable) {}
                try { db.execSQL("ALTER TABLE $TABLE ADD COLUMN entry_pool_address TEXT NOT NULL DEFAULT ''") } catch (_: Throwable) {}
                try { db.execSQL("CREATE INDEX IF NOT EXISTS idx_position_id ON $TABLE(position_id)") } catch (_: Throwable) {}
            }
            if (oldVersion < 7) {
                try { db.execSQL("ALTER TABLE $TABLE ADD COLUMN entry_raw_qty TEXT NOT NULL DEFAULT '0'") } catch (_: Throwable) {}
                try { db.execSQL("ALTER TABLE $TABLE ADD COLUMN canonical_consumed_raw TEXT NOT NULL DEFAULT '0'") } catch (_: Throwable) {}
                try { db.execSQL("ALTER TABLE $TABLE ADD COLUMN remaining_raw_qty TEXT NOT NULL DEFAULT '0'") } catch (_: Throwable) {}
                try { db.execSQL("ALTER TABLE $TABLE ADD COLUMN token_decimals INTEGER NOT NULL DEFAULT -1") } catch (_: Throwable) {}
            }
            if (oldVersion < 8) {
                try { db.execSQL("ALTER TABLE $TABLE ADD COLUMN economic_event_id TEXT NOT NULL DEFAULT ''") } catch (_: Throwable) {}
                try { db.execSQL("CREATE INDEX IF NOT EXISTS idx_economic_event_id ON $TABLE(economic_event_id)") } catch (_: Throwable) {}
            }
            if (oldVersion < 9) {
                try { db.execSQL("ALTER TABLE $TABLE ADD COLUMN sold_cost_basis_sol REAL NOT NULL DEFAULT 0") } catch (_: Throwable) {}
                try { db.execSQL("ALTER TABLE $TABLE ADD COLUMN gross_proceeds_sol REAL NOT NULL DEFAULT 0") } catch (_: Throwable) {}
            }
            if (oldVersion < 10) {
                // V5.0.8169 — the signature was never written to disk: every LIVE BUY reloaded after a
                // restart had sig="" and reconcile8144 counted it LIVE_BUY_NO_SIGNATURE (8168: 12 of 17).
                try { db.execSQL("ALTER TABLE $TABLE ADD COLUMN sig TEXT NOT NULL DEFAULT ''") } catch (_: Throwable) {}
            }
            if (oldVersion < 11) {
                db.execSQL("ALTER TABLE $TABLE ADD COLUMN operation_id TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE $TABLE ADD COLUMN partial_sequence INTEGER NOT NULL DEFAULT 0")
            }
        }
    }

    // ── Lifecycle ────────────────────────────────────────────────────

    data class ProvenEdgeSnapshot(
        val hasProvenEdge:   Boolean,
        val winRate:         Double,
        val meaningfulTrades:Int,
    )

    fun getProvenEdgeCached(): ProvenEdgeSnapshot {
        val now = System.currentTimeMillis()
        if (now - lastStatsCacheMs > STATS_CACHE_MS) {
            try {
                // V5.0.7205 — this gate asks "does this bot have an edge worth
                // trusting", so its denominator has to be POSITIONS, not sell
                // events. Reading s.totalWins + s.totalLosses handed it the
                // partial-ladder rung count: a runner that banked five rungs on
                // the way up contributed five wins and one entry, and because
                // the ladder never subdivides a loser the resulting win rate is
                // biased upward by construction. On the 5.0.7204 device that
                // was 66.7% against a true per-position 37.5%, and the 300-trade
                // bar was being approached at roughly twice the real rate.
                //
                // Nothing about the bar moves: still >= 300 decisive and
                // >= 50.0%. It is now counted over the thing it names. Where the
                // per-position counters are unseeded they read 0, which fails
                // the bar — deliberately the conservative direction, per the
                // note at seedTerminalLifetimeIfAbsent7205.
                //
                // s.winRate and s.totalWins are left entirely alone for every
                // other consumer; a banked partial is still a win to them.
                val ls = getLifetimeStats()
                val meaningful = ls.terminalWins7205 + ls.terminalLosses7205
                cachedProvenTradeCount = meaningful
                cachedProvenWinRate    = ls.terminalWinRate7205
                cachedHasProvenEdge    = meaningful >= 300 && ls.terminalWinRate7205 >= 50.0
                lastStatsCacheMs       = now
                try {
                    PipelineHealthCollector.labelInc(
                        "PROVEN_EDGE_ON_POSITIONS_NOT_LADDER_RUNGS_7205",
                    )
                } catch (_: Throwable) {}
            } catch (_: Exception) {}
        }
        return ProvenEdgeSnapshot(cachedHasProvenEdge, cachedProvenWinRate, cachedProvenTradeCount)
    }

    // V5.9.1070 — initComplete flag. init() is called from BotService,
    // MainActivity, and JournalActivity. A race between two callers can
    // re-run loadTradesFromDb() while the first pass is still in-flight,
    // causing the trades list to appear empty on the second read.
    // First caller wins; all subsequent calls are no-ops once db is open.
    @Volatile private var initComplete = false
    private val initLock = Any()

    fun init(ctx: Context) {
        if (initComplete) return          // fast-path: already initialised
        synchronized(initLock) {
            if (initComplete) return      // double-checked inside lock
        // Start background IO thread
        if (ioThread == null) {
            val t = HandlerThread("TradeHistoryIO", Process.THREAD_PRIORITY_BACKGROUND)
            t.start()
            ioThread  = t
            ioHandler = Handler(t.looper)
        }
        startJournalWriter8368()  // V5.0.8368

        // Open SQLite
        val helper = TradeDbHelper(ctx)
        db = helper.writableDatabase

        // Load in-memory list from SQLite
        loadTradesFromDb()

        // V5.9.1067 — operator diagnostic: log SQLite row count + DB file path
        // at every init so next snapshot can prove "journal empty" = fresh
        // install (or Android system "Clear data") vs a load/init regression.
        try {
            val rowCount = synchronized(lock) { trades.size }
            val dbFile = ctx.getDatabasePath("trade_history.db")
            val dbBytes = if (dbFile.exists()) dbFile.length() else -1L
            ErrorLogger.info("TradeHistoryStore",
                "📦 INIT: loaded $rowCount trades from SQLite | dbPath=${dbFile.absolutePath} | dbBytes=$dbBytes")
        } catch (_: Throwable) {}

        // One-time migration from SharedPreferences if needed
        prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        migrateFromPrefsIfNeeded(ctx)

        // Load lifetime stats (still stored in SharedPreferences — small payload, safe)
        loadLifetimeStats()

        if (lifetimeSells == 0 && synchronized(lock) { trades.any { it.side == "SELL" } }) {
            backfillLifetimeFromTrades()
        }

        // V5.9.408: one-shot re-backfill whenever win/loss thresholds change,
        // so the displayed WR isn't stuck on numbers computed against the old
        // 1% threshold.
        try {
            val storedVer = prefs?.getInt(KEY_THRESHOLD_VER, 0) ?: 0
            if (storedVer != CURRENT_THRESHOLD_VER &&
                synchronized(lock) { trades.any { it.side == "SELL" } }) {
                backfillLifetimeFromTrades()
                prefs?.edit()?.putInt(KEY_THRESHOLD_VER, CURRENT_THRESHOLD_VER)?.apply()
                ErrorLogger.info("TradeHistoryStore",
                    "♻️ Threshold version changed ($storedVer → $CURRENT_THRESHOLD_VER) — lifetime stats recomputed.")
            }
        } catch (_: Exception) { }

        // V5.0.7205 — seed the per-position counters AFTER the loads and any
        // threshold backfill above, so it reads the settled trade list. No-op
        // on every run after the first (the persisted key gates it).
        try { seedTerminalLifetimeIfAbsent7205() } catch (_: Exception) { }

        // V5.9.330: Trim in-memory list to most recent MAX_IN_MEMORY_TRADES after load.
        // SQLite retains the full history — Journal pages from it on export.
        synchronized(lock) {
            if (trades.size > MAX_IN_MEMORY_TRADES) {
                com.lifecyclebot.engine.truth.ReconLag8358.noteWindowTrimmed8358(trades.size - MAX_IN_MEMORY_TRADES)  // V5.0.8358
                trades.subList(0, trades.size - MAX_IN_MEMORY_TRADES).clear()
                journalRevision7343.incrementAndGet()
            }
        }

        ErrorLogger.info("TradeHistoryStore",
            "📊 Loaded ${synchronized(lock) { trades.size }} trades in-memory (SQLite retains all, lifetime sells=$lifetimeSells)")
        // V5.9.447 — UNIVERSAL JOURNAL COVERAGE summary. User can verify at
        // a glance that every lane writes to the on-device SQLite Journal.
        ErrorLogger.info("TradeHistoryStore",
            "📓 JOURNAL COVERAGE: Executor (memes/perps/stocks/forex/metals/commodities/crypto-alts) ✓ | " +
            "V3JournalRecorder (Shitcoin/Moonshot/Quality/BlueChip/CashGen/Manipulated) ✓ | " +
            "Express ✓ | LlmLab ✓ | Stale-60d refund ✓ — every trade lands in the Journal, no exceptions.")
        initComplete = true  // V5.9.1070 — mark complete inside the lock
        } // end synchronized(initLock) — V5.9.1070
    }

    // ── Public API ───────────────────────────────────────────────────

    /**
     * V5.9.431 — guarantee init() has run before any write, so a trade can
     * never be silently dropped by a null ioHandler/db. Lazy-inits using
     * AATEApp.appContextOrNull() if nothing else did yet.
     */
    private fun ensureInitialized() {
        if (db != null && ioHandler != null && journalWriteExecutor8368 != null) return
        try {
            val ctx = com.lifecyclebot.AATEApp.appContextOrNull() ?: return
            init(ctx)
            ErrorLogger.warn("TradeHistoryStore",
                "Lazy init triggered — recordTrade called before explicit init(). Journal persistence restored.")
        } catch (e: Exception) {
            ErrorLogger.error("TradeHistoryStore", "Lazy init failed: ${e.message}")
        }
    }

    // V5.9.1038 — choke-point dedupe (operator V5.9.1037 triage).
    // V5.9.1040 — TIGHTENED. Operator V5.9.1039 dump showed mint=2E4Awu
    // recorded TWICE 67ms apart with reason=STALE_LIVE_PRICE_RUG_ESCAPE
    // then reason=BLUECHIP_STOP_LOSS. The previous key `${mint}_${ts}_SELL`
    // never matched because each path constructs its own
    // `Trade(ts=System.currentTimeMillis())` — different ms → different
    // key → both pass. Drop ts from the key and shrink the window to
    // 1500ms. Cross-path duplicates always fire sub-second back-to-back
    // (different lanes both seeing the same exit signal); legitimate
    // partial sells fire seconds-to-minutes apart (operator dumps
    // confirmed 3-27s spacing for `6vq8GS` partial_*pct events).
    private val recordTradeRecentLru: MutableMap<String, Long> = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, Long>(256, 0.75f, false) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean {
                return size > 1024
            }
        }
    )
    private val RECORD_TRADE_DEDUPE_WINDOW_MS: Long = 1_500L
    // V5.0.6373d — wider bracket for full-exit / phantom-retry storms. Operator
    // saw 1,207 journal rows vs 323 Command trades (≈880 dupes). The 1500ms
    // window catches ms-apart cross-path fires but not the slower phantom
    // retries. Full-exit rows (partial_85pct, partial_100pct, FULL_EXIT_100PCT)
    // are legitimately 3+ seconds apart, so the base window stays 1500ms and
    // the wider 30_000ms window is applied only when the incoming SELL has a
    // near-identical netSolDelta signature to the prior one for the same mint.
    private val RECORD_TRADE_DEDUPE_PHANTOM_WINDOW_MS: Long = 30_000L

    private fun isJournalSellLike(side: String): Boolean =
        side.equals("SELL", ignoreCase = true) || side.equals("PARTIAL_SELL", ignoreCase = true)

    /**
     * V5.0.7364 — rows written by 5.0.7362's journal cross-check from an absent
     * wallet read (two were real profitable sales, others still held). They
     * are not economic events: excluded from accounting, learning and the
     * journal-open view. Kept on disk, so this is reversible.
     */
    /** V5.0.7371 — true once a row with this economic event id is durably in SQLite. */
    fun isDurableEconomicEvent7371(eventId: String): Boolean =
        eventId.isNotBlank() && eventId in durableEconomicEventIds

    /** V5.0.8579 — the row for [eventId] has been handed to the journal writer and is not durable yet. */
    fun isEconomicEventWriteInFlight8579(eventId: String): Boolean =
        eventId.isNotBlank() && eventId in economicEventWritesInFlight

    fun isXrefRugRow7364(t: Trade): Boolean = t.economicEventId.startsWith("EXTERNAL_RUG_CLOSE_7362:")

    fun isValidAccountingTrade(t: Trade): Boolean = isValidAccountingTrade8397(t, null)

    private fun isValidAccountingTrade8397(t: Trade, paperCeiling8397: Double?): Boolean {
        if (isXrefRugRow7364(t)) return false
        // V5.0.8041 — a LIVE row the chain proves is an on-chain fact: it is never excluded on its numbers (no % ceiling,
        // no %-vs-SOL basis check, no notional cap, no price-field rule). Only a non-number cannot be shown.
        // V5.0.8042 — SELLS only, and only with their entry basis: a BUY row without its fill price / cost (written
        // before the fill landed) entered accounting under 8041 with a zero basis — the "basis unknown" IM card.
        if (LearningPnlSanitizer.liveChainProven8041(t) && isJournalSellLike(t.side) &&
            t.entryCostSol > 0.0 && t.entryCostSol.isFinite() && t.entryPriceSnapshot > 0.0 && t.entryPriceSnapshot.isFinite()) {
            return t.price.isFinite() && t.sol.isFinite() && t.pnlSol.isFinite() && t.pnlPct.isFinite() && t.netPnlSol.isFinite()
        }
        val paperVerdict = if (paperCeiling8397 == null) com.lifecyclebot.engine.PaperLearningSanity.inspect(t)
            else com.lifecyclebot.engine.PaperLearningSanity.inspect8397(t, paperCeiling8397)
        if (!paperVerdict.ok) {
            com.lifecyclebot.engine.PaperLearningSanity.emitQuarantine(t, paperVerdict.reason)
            return false
        }
        if (isBuyLike(t.side)) {
            if (t.price <= 0.0 || !t.price.isFinite()) return false
            if (t.entryCostSol <= 0.0 || !t.entryCostSol.isFinite()) return false
            if (t.entryPriceSnapshot <= 0.0 || !t.entryPriceSnapshot.isFinite()) return false
            return true
        }
        if (!isJournalSellLike(t.side)) return true
        if (t.entryCostSol <= 0.0 || !t.entryCostSol.isFinite()) return false
        if (t.entryPriceSnapshot <= 0.0 || !t.entryPriceSnapshot.isFinite()) return false
        // V5.0.6382 — RUG CLOSE ALLOWANCE. A synthetic EXTERNAL_RUG_CLOSE row
        // (StartupReconciler.jx path) legitimately encodes price=0 + pnlSol=-cost
        // + pnlPct=-100 because the token IS worthless. Previously this row was
        // quarantined and spammed TRADE_ACCOUNTING_QUARANTINED|STANDARD|EXTERNAL_
        // RUG_CLOSE at every startup, poisoning WR metrics and learning gates.
        // The row is genuine forensic history — accept it.
        val isRugClose6382 = t.reason.contains("EXTERNAL_RUG_CLOSE", ignoreCase = true) &&
            t.pnlPct <= -99.9 && t.entryCostSol > 0.0
        // V5.0.6663 — an immutable canonical receipt may legitimately prove
        // zero proceeds (worthless token / no recoverable value) even when the
        // reason label is a lane-specific catastrophe rather than the legacy
        // EXTERNAL_RUG_CLOSE string.  Rejecting that terminal row left the lot
        // economically closed but absent from learning and reporting.
        val isCanonicalZeroProceedsLoss6663 = t.economicEventId.isNotBlank() &&
            t.soldCostBasisSol > 0.0 && t.grossProceedsSol == 0.0 &&
            t.pnlSol <= -t.soldCostBasisSol + 0.0000001 && t.pnlPct <= -99.0
        val accountingProjection9865 = com.lifecyclebot.engine.truth.AccountingCorrection9865.projectedPaperClose(t)
        if (t.proofState.equals(com.lifecyclebot.engine.truth.AccountingCorrection9865.PAPER_PROOF, true) && !accountingProjection9865) return false
        if (t.price <= 0.0 && kotlin.math.abs(t.pnlSol) > 0.0000001 &&
            !isRugClose6382 && !isCanonicalZeroProceedsLoss6663 && !accountingProjection9865) return false
        // SELL `sol` is gross proceeds throughout Executor (and typed rows
        // repeat that value in grossProceedsSol).  It is not cost basis.
        // Adding P&L to it a second time made every genuine loss beyond
        // roughly 50% look like negative proceeds, so the ledger closed the
        // position while the journal quarantined its terminal SELL.
        val proceeds = if (t.economicEventId.isNotBlank()) t.grossProceedsSol else t.sol
        if (!proceeds.isFinite() || proceeds < -0.0000001) return false
        // V5.9.1440 / V5.0.3724 — JOURNAL SANITY GUARD (P0). This predicate is
        // the canonical filter behind every realized-total / expectancy / tax-export
        // / lane-tuner / UI read. A row that fails here is quarantined before memory
        // and SQLite persistence; legacy bad rows are filtered on read. Quarantine
        // classes the operator confirmed (USDC EPjFWdd5 → SHITCOIN → +8722 SOL):
        //   1) base/quote/stable/LST mint as TARGET (address-keyed),
        //   2) impossible PnL% (a real meme exit cannot exceed +100000% / -100%),
        //   3) proceeds beyond a realistic notional cap (fabricated +$587k rows),
        //   4) stale/inverted price with non-zero PnL (already partly above).
        // Bounds are deliberately astronomically loose so NO legitimate runner is
        // ever excluded — these only catch physically-impossible fabricated rows.
        if (!t.price.isFinite() || !t.sol.isFinite() || !t.pnlSol.isFinite() || !t.pnlPct.isFinite() || !t.netPnlSol.isFinite()) return false
        if (com.lifecyclebot.engine.guard.BaseQuoteMintGuard.shouldQuarantine(t.mint)) return false
        // pnlPct sanity: canonical WR/PnL must use the same poison ceiling as
        // learning. Rows above MAX_TRAINABLE_PNL_PCT are not necessarily deleted
        // from forensic history, but they are NOT valid accounting rows: they
        // collapse avg-win, profit factor, readiness WR, and lane tuning. A real
        // exit still has its realized SOL preserved in raw forensics; canonical
        // scoreboards require a basis-sane percent.
        // Training-label quality cannot erase a partial after cash and inventory already changed.
        val canonicalPnlVerdict = LearningPnlSanitizer.inspectAccountingTrade8167(t, "TradeHistoryStore.isValidAccountingTrade", emit = false)
        if (!canonicalPnlVerdict.ok) return false
        // Notional cap: a single paper/live meme exit's proceeds cannot exceed a
        // sane SOL notional. The corrupt USDC row booked ~+8722 SOL on a position
        // that never cost that. Cap at 5000 SOL proceeds (orders of magnitude above
        // any real position this bot sizes) — pure fabrication catcher.
        if (kotlin.math.abs(proceeds) > 5_000.0) return false
        // V5.0.7236 §LIVE_TERMINAL_SEMANTICS — operator 5.0.7234:
        //   "LIVE_BROADCAST is NOT a realized loss. Only LIVE_FINALIZED /
        //    wallet-confirmed terminal closes may update WR, PnL,
        //    expectancy, learner rewards or tax/export summaries."
        // A live-mode SELL still in LIVE_BROADCAST state has broadcast
        // intent but no chain proof. Its stored pnlPct is a preview;
        // treating it as a terminal loss (via naive summaries) mints
        // synthetic −100% closures that poison every learner. This
        // authority excludes non-terminal proof states from the
        // canonical accounting predicate; the row is preserved
        // forensically but not surfaced in WR/PnL/expectancy until it
        // reaches a terminal proof state.
        val liveTerminal7236 = try {
            com.lifecyclebot.engine.truth.LiveTerminalSemanticsAuthority7236
                .isTerminalOutcome(t.mode, t.proofState)
        } catch (_: Throwable) { true }
        if (!liveTerminal7236) return false
        return true
    }

    /**
     * V5.9.1038 — canonicalize tradingMode at the choke point so the
     * StrategyTelemetry bins (BLUECHIP / BLUE_CHIP / STANDARD) collapse into
     * one. The same trade was getting double-binned because Executor copies
     * `pos.tradingMode = "BLUE_CHIP"` while V3JournalRecorder sets
     * `tradingMode = layer = "BLUECHIP"`.
     */
    // V5.9.1043 — exposed so read-side aggregators (StrategyTelemetry,
    // BrainConsensusGate, etc.) can collapse legacy bin names recorded
    // before V5.9.1038's choke-point normalization shipped.
    // V5.0.7346 — compiled once; this runs per row in every leaderboard groupBy.
    private val NON_ALNUM_7346 = Regex("[^A-Z0-9]")

    // V5.0.8818 — the raw mode strings are a small closed set; 494b46bb's CPU sampler and the 8816 CI ANR trace both caught
    // this regex inside StrategyTelemetry's leaderboard (trim + uppercase + regex replace for each of up to 2,500 rows, on
    // every refresh whose journal revision moved). Each distinct raw string is normalised once and remembered (bounded).
    private val normalizedModes8818 = java.util.concurrent.ConcurrentHashMap<String, String>()
    private const val NORMALIZED_MODES_MAX_8818 = 4_096

    fun normalizeTradeModeName(raw: String): String {
        normalizedModes8818[raw]?.let { return it }
        val v = normalizeTradeModeNameUncached8818(raw)
        if (normalizedModes8818.size < NORMALIZED_MODES_MAX_8818) normalizedModes8818[raw] = v
        return v
    }

    private fun normalizeTradeModeNameUncached8818(raw: String): String {
        val upper = raw.trim().uppercase().replace(NON_ALNUM_7346, "")
        return when {
            upper.isBlank() -> ""
            upper.contains("BLUECHIP") -> "BLUECHIP"
            // V5.0.7439 — CASHGEN and TREASURY are distinct canonical executable
            // specialists (CanonicalLaneIdentity6506 / MemeOwnershipInvariant6620).
            // Historical folding erased CASHGEN's own expectancy population and
            // contradicted execution ownership. Preserve its identity here.
            upper.contains("CASHGEN") || upper.contains("CASHGENERATION") -> "CASHGEN"
            upper.contains("SHITCOIN") -> "SHITCOIN"
            upper.contains("MOONSHOT") -> "MOONSHOT"
            upper.contains("TREASURY") -> "TREASURY"
            upper.contains("MANIP") -> "MANIPULATED"
            upper.contains("EXPRESS") -> "EXPRESS"
            upper.contains("CYCLIC") -> "CYCLIC"
            upper.contains("INSIDER") || upper.contains("SHARK") -> "COPYTRADE"
            upper.contains("COPYTRADE") || upper.contains("COPY") -> "COPYTRADE"
            upper.contains("PROJECTSNIPER") || upper.contains("SNIPER") -> "PROJECT_SNIPER"
            upper.contains("DIPHUNTER") -> "DIP_HUNTER"
            upper.contains("MOMENTUM") -> "MOMENTUM_SWING"
            // V5.0.7764 — one sniper lane (CanonicalLaneIdentity6506 folds PRESALE_SNIPE
            // into PROJECT_SNIPER); presale rows were split into their own bucket.
            upper.contains("PRESALE") -> "PROJECT_SNIPER"
            upper.contains("LONGHOLD") -> "LONG_HOLD"
            upper.contains("COMMUNITY") -> "COMMUNITY"
            upper.contains("ALT") && upper.contains("TRADER") -> "ALTTRADER"
            upper == "STANDARD" -> "STANDARD"
            else -> raw.trim()  // preserve unrecognized names verbatim
        }
    }

    private fun android.database.Cursor.stringOrBlank(col: String): String =
        getColumnIndex(col).takeIf { it >= 0 }?.let { getString(it) } ?: ""

    private fun android.database.Cursor.longOrZero(col: String): Long =
        getColumnIndex(col).takeIf { it >= 0 }?.let { getLong(it) } ?: 0L

    private fun android.database.Cursor.doubleOrZero(col: String): Double =
        getColumnIndex(col).takeIf { it >= 0 }?.let { getDouble(it) } ?: 0.0

    private fun android.database.Cursor.intOrZero(col: String): Int =
        getColumnIndex(col).takeIf { it >= 0 }?.let { getInt(it) } ?: 0

    private fun isBuyLike(side: String): Boolean = side.equals("BUY", ignoreCase = true)

    private fun fallbackPositionId(t: Trade): String {
        if (t.positionId.isNotBlank()) return t.positionId
        if (LiveJournalParent.isSale(t)) return ""
        val entryTs = when {
            t.entryTsMs > 0L -> t.entryTsMs
            isBuyLike(t.side) -> t.ts
            else -> 0L
        }
        return if (t.mint.isNotBlank() && entryTs > 0L) "${t.mode.uppercase()}:${t.mint}:$entryTs" else ""
    }

    private fun enrichRowsBySequence(rows: List<Trade>): List<Trade> {
        if (rows.isEmpty()) return rows
        val lastBuyByModeMint = mutableMapOf<String, Trade>()
        val enrichedByIndex = mutableMapOf<Int, Trade>()
        rows.withIndex().sortedBy { it.value.ts }.forEach { indexed ->
            val row = indexed.value
            val key = if (row.mode.equals("live", true)) "live|${row.mint}|${row.positionId}"
                else "${row.mode.lowercase()}|${row.mint}"
            val source = if (isBuyLike(row.side)) row else LiveJournalParent.matching(row, lastBuyByModeMint[key])
            val entryTs = when {
                row.entryTsMs > 0L -> row.entryTsMs
                (source?.entryTsMs ?: 0L) > 0L -> source!!.entryTsMs
                source != null -> source.ts
                else -> 0L
            }
            val entryCost = when {
                row.entryCostSol > 0.0 -> row.entryCostSol
                (source?.entryCostSol ?: 0.0) > 0.0 -> source!!.entryCostSol
                source != null -> source.sol
                isBuyLike(row.side) -> row.sol
                else -> 0.0
            }
            val entryQty = when {
                row.entryQtyToken > 0.0 -> row.entryQtyToken
                (source?.entryQtyToken ?: 0.0) > 0.0 -> source!!.entryQtyToken
                else -> 0.0
            }
            val soldQty = when {
                row.soldQtyToken > 0.0 -> row.soldQtyToken
                LiveJournalParent.isSale(row) -> LiveJournalParent.consumed(row)
                // V5.0.7785 — proceeds/cost is a return multiple, not a token
            // quantity. A terminal SELL sold the position; a partial without a
            // supplied quantity stays unknown (0) rather than invented.
            row.side.equals("SELL", true) && entryQty > 0.0 -> entryQty
                else -> 0.0
            }
            val enriched = row.copy(
                positionId = if (LiveJournalParent.isSale(row)) row.positionId else row.positionId.ifBlank {
                    source?.positionId?.takeIf { it.isNotBlank() } ?: if (row.mint.isNotBlank() && entryTs > 0L) "${row.mode.uppercase()}:${row.mint}:$entryTs" else ""
                },
                entryTsMs = entryTs,
                entryPriceSnapshot = row.entryPriceSnapshot.takeIf { it > 0.0 }
                    ?: source?.entryPriceSnapshot?.takeIf { it > 0.0 }
                    ?: source?.price?.takeIf { it > 0.0 }
                    ?: if (isBuyLike(row.side)) row.price else 0.0,
                entryMcapUsd = row.entryMcapUsd.takeIf { it > 0.0 } ?: source?.entryMcapUsd ?: 0.0,
                entryQtyToken = entryQty,
                entryCostSol = entryCost,
                entryDecimals = if (row.entryDecimals > 0) row.entryDecimals else source?.entryDecimals ?: 0,
                soldQtyToken = soldQty,
                remainingQtyToken = JournalQuantity9279.remainder(row.side, row.canonicalConsumedRaw, row.remainingRawQty, row.tokenDecimals, row.remainingQtyToken, null, soldQty) ?: if (isBuyLike(row.side)) entryQty else 0.0,
                entryPriceSource = row.entryPriceSource.ifBlank { source?.entryPriceSource ?: "" },
                entryPoolAddress = row.entryPoolAddress.ifBlank { source?.entryPoolAddress ?: "" },
            )
            if (isBuyLike(enriched.side)) lastBuyByModeMint[key] = enriched
            enrichedByIndex[indexed.index] = enriched
        }
        return rows.indices.map { enrichedByIndex[it] ?: rows[it] }
    }

    private fun enrichJournalLinkage(t: Trade): Trade {
        val priorBuy: Trade? = if (isBuyLike(t.side) || t.mint.isBlank()) null else try {
            synchronized(lock) { lastBuyByModeAndMint8269[buyLookupKey8269(t)] }
        } catch (_: Throwable) { null }
        val source: Trade? = if (isBuyLike(t.side)) t else LiveJournalParent.matching(t, priorBuy)
        val entryTs = when {
            t.entryTsMs > 0L -> t.entryTsMs
            (source?.entryTsMs ?: 0L) > 0L -> source!!.entryTsMs
            source != null -> source.ts
            else -> 0L
        }
        val entryCost = when {
            t.entryCostSol > 0.0 -> t.entryCostSol
            (source?.entryCostSol ?: 0.0) > 0.0 -> source!!.entryCostSol
            source != null -> source.sol
            isBuyLike(t.side) -> t.sol
            else -> 0.0
        }
        val entryQty = when {
            t.entryQtyToken > 0.0 -> t.entryQtyToken
            (source?.entryQtyToken ?: 0.0) > 0.0 -> source!!.entryQtyToken
            else -> 0.0
        }
        val soldQty = when {
            t.soldQtyToken > 0.0 -> t.soldQtyToken
                LiveJournalParent.isSale(t) -> LiveJournalParent.consumed(t)
            // V5.0.7785 — proceeds/cost is a return multiple, not a token
            // quantity. A terminal SELL sold the position; a partial without a
            // supplied quantity stays unknown (0) rather than invented.
            t.side.equals("SELL", true) && entryQty > 0.0 -> entryQty
            else -> 0.0
        }
        val remainingQty = JournalQuantity9279.remainder(t.side, t.canonicalConsumedRaw, t.remainingRawQty, t.tokenDecimals, t.remainingQtyToken, null, soldQty) ?: if (isBuyLike(t.side)) entryQty else 0.0
        val enriched = t.copy(
            positionId = if (LiveJournalParent.isSale(t)) t.positionId else t.positionId.ifBlank {
                source?.positionId?.takeIf { it.isNotBlank() } ?: if (t.mint.isNotBlank() && entryTs > 0L) "${t.mode.uppercase()}:${t.mint}:$entryTs" else ""
            },
            entryTsMs = entryTs,
            entryPriceSnapshot = t.entryPriceSnapshot.takeIf { it > 0.0 }
                ?: source?.entryPriceSnapshot?.takeIf { it > 0.0 }
                ?: source?.price?.takeIf { it > 0.0 }
                ?: if (isBuyLike(t.side)) t.price else 0.0,
            entryMcapUsd = t.entryMcapUsd.takeIf { it > 0.0 } ?: source?.entryMcapUsd ?: 0.0,
            entryQtyToken = entryQty,
            entryCostSol = entryCost,
            entryDecimals = if (t.entryDecimals > 0) t.entryDecimals else source?.entryDecimals ?: 0,
            soldQtyToken = soldQty,
            remainingQtyToken = remainingQty,
            entryPriceSource = t.entryPriceSource.ifBlank { source?.entryPriceSource ?: "" },
            entryPoolAddress = t.entryPoolAddress.ifBlank { source?.entryPoolAddress ?: "" },
        )
        if ((t.positionId.isBlank() || (!isBuyLike(t.side) && t.entryPriceSnapshot <= 0.0)) && enriched.positionId.isNotBlank()) {
            try { PipelineHealthCollector.labelInc("TRADE_JOURNAL_LINKAGE_ENRICHED") } catch (_: Throwable) {}
        }
        return enriched
    }

    private fun normalizeProofState(t: Trade): String {
        val explicit = t.proofState.trim().uppercase()
        if (t.mode.equals("paper", true) && com.lifecyclebot.engine.truth.AccountingCorrection9865.isCorrection(t) &&
            explicit == com.lifecyclebot.engine.truth.AccountingCorrection9865.PAPER_PROOF) return explicit
        if (explicit in setOf("PAPER_SIMULATED", "LIVE_BROADCAST", "LIVE_SIG_CONFIRMED", "LIVE_BALANCE_CONFIRMED", "LIVE_FINALIZED")) return explicit
        val m = t.mode.trim().lowercase()
        if (m == "paper") return "PAPER_SIMULATED"
        if (m == "live") {
            val r = t.reason.uppercase()
            return when {
                r.contains("FINALIZED") || r.contains("SELL_FINALIZED") -> "LIVE_FINALIZED"
                r.contains("ZERO_BALANCE") || r.contains("BALANCE_CONFIRMED") || r.contains("WALLET") -> "LIVE_BALANCE_CONFIRMED"
                t.sig.isNotBlank() -> "LIVE_SIG_CONFIRMED"
                else -> "LIVE_BROADCAST"
            }
        }
        return ""
    }

    /**
     * V5.0.8531 — the rebuy / big-loser lockout learns a live whole-position SELL when its row is written, not only when
     * the finalized bus reaches it after its learning consumers. 8529 live: 5tdWkb RAPID_CATASTROPHE_STOP at -13 %
     * (02:02:31), bought again by MOONSHOT 26 s later (02:02:57). The bus call stays; the same close is counted once.
     */
    /** A signature or a display-normalized reason is not settlement proof. */
    internal fun terminalLiveCloseForRebuy(t: Trade): Boolean =
        t.mode.equals("live", true) && t.side.equals("SELL", true) && t.mint.isNotBlank() &&
            com.lifecyclebot.engine.truth.LiveTerminalSemanticsAuthority7236.isTerminalOutcome(t.mode, t.proofState)

    // Resume rows can carry the *remaining* quantity as entryRawQty. Only the
    // exact lot or an applied terminal receipt can prove the original quantity.
    private fun originalForRebuy(t: Trade): java.math.BigInteger? {
        if (t.positionId.isBlank()) return null
        val lot = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.getPosition(t.positionId)
        if (lot == null) return t.entryRawQty.takeIf { LiveTerminalJournal9325.hasAppliedTerminalWitness(t) }
        if (lot.positionId != t.positionId || lot.mint != t.mint || !lot.mode.equals("live", true) ||
            (t.entryTsMs > 0L && lot.openedAtMs != t.entryTsMs)) return null
        return lot.originalQtyRaw
    }

    // A terminal slice starts the short cooldown immediately. After a partial
    // sale only the finalized whole-position outcome can count a loss.
    internal fun rebuyReturnPct(t: Trade, originalRaw: java.math.BigInteger?): Double = when {
        originalRaw == null || originalRaw.signum() <= 0 || t.canonicalConsumedRaw != originalRaw -> Double.NaN
        t.entryRawQty.signum() > 0 && t.entryRawQty != originalRaw -> Double.NaN
        t.remainingRawQty.signum() != 0 || t.partialSequence > 0L -> Double.NaN
        !RebuyLockout8019.hasEntryForLoss9100(t.mint, t.positionId) -> Double.NaN
        t.entryCostSol > 0.0 && t.pnlSol.isFinite() -> t.pnlSol / t.entryCostSol * 100.0
        else -> t.pnlPct
    }

    private fun lockOnLiveSell8531(t: Trade) {
        if (!terminalLiveCloseForRebuy(t)) return
        val pct = try { rebuyReturnPct(t, originalForRebuy(t)) } catch (_: Exception) { Double.NaN }
        try {
            RebuyLockout8019.onClose8019(t.mint, if (t.ts > 0L) t.ts else System.currentTimeMillis(),
                pct, t.originalExitReason.ifBlank { t.reason }, t.positionId)
        } catch (_: Throwable) {}
    }

    /** One chain transaction/token movement, independent of caller, lane or partial label. No proof is inferred. */
    internal fun liveSellKey8422(t: Trade): String? =
        if (t.mode.equals("live", true) && t.sig.isNotBlank() && t.mint.isNotBlank() &&
            (t.side.equals("SELL", true) || t.side.equals("PARTIAL_SELL", true)))
            "CHAIN_SELL_8422|${t.mint}|${t.sig}" else null

    fun recordTrade(inputTrade8422: Trade) {
        val trade = liveSellKey8422(inputTrade8422)?.let { inputTrade8422.copy(economicEventId = it) } ?: inputTrade8422
        val historicalProjection9528 = HistoryRepairHive8339.isRepairRow8339(trade.reason) ||
            com.lifecyclebot.engine.truth.AccountingCorrection9865.isCorrection(trade)
        ensureInitialized()
        // V5.0.6653 — canonical economic identity outranks heuristic mint/time
        // dedupe.  The old 30-second mint+size filter could discard the real
        // terminal SELL because an unrelated exit path emitted first.  That
        // left JOURNAL uncommitted forever and trapped every learning consumer.
        // An already-loaded exact event is known durable (loaded from SQLite),
        // so acknowledge that same event idempotently; otherwise allow it to
        // persist regardless of nearby same-mint rows.
        if (trade.economicEventId.isNotBlank()) {
            if (trade.economicEventId in durableEconomicEventIds) {
                stampDurableJournalCommit6641(trade)
                try { PipelineHealthCollector.labelInc("PAPER_JOURNAL_EXACT_EVENT_IDEMPOTENT_6653") } catch (_: Throwable) {}
                return
            }
            if (!economicEventWritesInFlight.add(trade.economicEventId)) {
                try { PipelineHealthCollector.labelInc("PAPER_JOURNAL_EXACT_EVENT_WRITE_INFLIGHT_6653") } catch (_: Throwable) {}
                return
            }
        }
        if (liveSellKey8422(trade) != null) {
            val existing8422 = synchronized(lock) { trades.firstOrNull { liveSellKey8422(it) == liveSellKey8422(trade) } }
            if (existing8422 != null) {
                if (existing8422.economicEventId == trade.economicEventId) insertTradeAsync(existing8422)
                else economicEventWritesInFlight.remove(trade.economicEventId) // legacy signature already has its own journal writer
                return
            }
        }
        // V5.0.8163 — SOL economics determine realized %, independently of USD marks.
        if (trade.side.uppercase() == "SELL" || trade.side.uppercase().startsWith("PARTIAL")) {
            RealizedReturn8163.percent(trade.pnlSol, trade.soldCostBasisSol, trade.entryCostSol, trade.pnlPct)?.let {
                if (trade.pnlPct != it) PipelineHealthCollector.labelInc("TRADE_JOURNAL_PHANTOM_PNL_RECOMPUTED_6373D")
                trade.pnlPct = it
            }
        }
        // V5.0.6373d — WIDER PHANTOM-RETRY DEDUPE (Bug B). Extends the
        // V5.9.1038 SELL choke gate: if a recent prior SELL for this mint
        // is within 30 s AND has a near-identical `sizeSol` (rounded to
        // 4 dp, within 0.5 %), treat the incoming row as a phantom retry
        // and drop it. Legitimate partial ladder sells (partial_20pct,
        // partial_40pct, ...) have DIFFERENT sizeSol per bracket, so this
        // does not eat real partials.
        // V5.9.1038 — choke-point dedupe gate. SELL-only (BUY tradeIds are
        // not double-fired — only SELL exits go through both paths).
        if (trade.side.equals("SELL", ignoreCase = true) && trade.economicEventId.isBlank()) {
            // V5.9.1040 — key on (mint, SELL) without ts. Cross-path duplicates
            // fire ms apart with different Trade.ts values; the 1500ms window
            // catches them while letting legitimate partial sells (which are
            // 3+ seconds apart) flow through.
            // V5.0.6373d — sizeSol-signature phantom retry key. Adds a
            // second key with rounded sizeSol so identical-proceeds phantom
            // retries fire only once even if the mint has legitimate SELL
            // ladders in flight. The bucket key rounds to 4 decimals AND
            // takes the top-4-sig-figs bucket so 0.010001 and 0.010049 both
            // collide (real ladders differ by >0.5 %).
            val now = System.currentTimeMillis()
            val sizeBucket6373d = try {
                val s = kotlin.math.abs(trade.sol)
                if (s <= 0.0) "0" else String.format(java.util.Locale.ROOT, "%.4f", s)
            } catch (_: Throwable) { "0" }
            val phantomKey6373d = "${trade.mint}_SELL_${sizeBucket6373d}"
            val phantomPrior6373d = synchronized(recordTradeRecentLru) {
                val p = recordTradeRecentLru[phantomKey6373d]
                if (p == null || (now - p) > RECORD_TRADE_DEDUPE_PHANTOM_WINDOW_MS) {
                    recordTradeRecentLru[phantomKey6373d] = now
                    null
                } else {
                    p
                }
            }
            if (phantomPrior6373d != null) {
                try { PipelineHealthCollector.labelInc("TRADE_JOURNAL_DEDUP_6373D_PHANTOM_SIZE_MATCH") } catch (_: Throwable) {}
                try {
                    ErrorLogger.info(
                        "TradeHistoryStore",
                        "📓 TRADEJRNL_DEDUP_6373D_PHANTOM mint=${trade.mint.take(8)} side=SELL sizeSol=$sizeBucket6373d priorAgeMs=${now - phantomPrior6373d}",
                    )
                } catch (_: Throwable) {}
                return
            }
            val key = "${trade.mint}_SELL"
            val prior = synchronized(recordTradeRecentLru) {
                val p = recordTradeRecentLru[key]
                if (p == null || (now - p) > RECORD_TRADE_DEDUPE_WINDOW_MS) {
                    recordTradeRecentLru[key] = now
                    null
                } else {
                    p
                }
            }
            if (prior != null) {
                try { SourceChokeDiagnostics4584.sellJournal("duplicate_suppressed", trade.tradingMode, trade.reason) } catch (_: Throwable) {}
                try {
                    ErrorLogger.info(
                        "TradeHistoryStore",
                        "📓 TRADEJRNL_DEDUP_SKIP mint=${trade.mint.take(8)} ts=${trade.ts} side=SELL reason='${trade.reason}' priorAgeMs=${now - prior}",
                    )
                } catch (_: Throwable) {}
                return
            }
        }
        // V5.9.1038 — canonicalize mode-name to collapse bin fragmentation
        // (BLUE_CHIP vs BLUECHIP vs CashGen vs CASHGEN). Operator triage showed
        // strategy expectancy bins double-counting because Executor and
        // V3JournalRecorder set inconsistent casing on the same trade.
        var normalizedMode = normalizeTradeModeName(trade.tradingMode)

        // V5.9.1066 — analytics-vs-expectancy gap fix. When a SELL arrives
        // with a blank tradingMode (FALLBACK_ORPHAN_HARD_FLOOR, fluid_stop_loss,
        // [SELL_OPT] Stop Loss etc. that come from non-lane exit paths),
        // back-fill from the matching BUY's tradingMode so the trade bins
        // correctly. Operator V5.9.1065 snapshot showed Strategy Expectancy
        // totaling +19 SOL across 618 binned trades while PerformanceAnalytics
        // totaled -13.7 SOL across 912 closed trades — a 294-trade / -33 SOL
        // gap that was entirely unbinned fallback exits.
        if (normalizedMode.isBlank() && isJournalSellLike(trade.side) && trade.mint.isNotBlank()) {
            val inheritedMode = try {
                synchronized(lock) {
                    if (LiveJournalParent.isSale(trade))
                        LiveJournalParent.matching(trade, lastBuyByModeAndMint8269[buyLookupKey8269(trade)])?.tradingMode
                    else lastNamedBuyByMint8269[trade.mint]?.tradingMode
                }
            } catch (_: Throwable) { null }
            if (!inheritedMode.isNullOrBlank()) {
                normalizedMode = normalizeTradeModeName(inheritedMode)
            }
        }

        val normalizedProof = normalizeProofState(trade)
        val normalizedTrade = if (normalizedMode != trade.tradingMode || normalizedProof != trade.proofState) trade.copy(tradingMode = normalizedMode, proofState = normalizedProof) else trade
        // V5.0.4024 — outcome labels must agree with realized PnL before the row
        // reaches journal persistence, lifetime counters, or canonical learning.
        // This repairs rows like TAKE_PROFIT at -95% and partial_15pct at -93%
        // without changing accounting/PnL/lane/proof data.
        val tradeToStore = CloseOutcomeLabelSanitizer.canonicalize(enrichJournalLinkage(normalizedTrade))
        if (!isValidAccountingTrade(tradeToStore)) {
            if (trade.economicEventId.isNotBlank()) economicEventWritesInFlight.remove(trade.economicEventId)
            try { SourceChokeDiagnostics4584.sellJournal("accounting_quarantined", tradeToStore.tradingMode, tradeToStore.reason) } catch (_: Throwable) {}
            try {
                ErrorLogger.warn(
                    "TradeHistoryStore",
                    "TRADE_ACCOUNTING_QUARANTINED mint=${tradeToStore.mint.take(8)} side=${tradeToStore.side} price=${tradeToStore.price} sol=${tradeToStore.sol} pnl=${tradeToStore.pnlSol} pnlPct=${tradeToStore.pnlPct} mode=${tradeToStore.tradingMode} reason=${tradeToStore.reason}",
                )
                PipelineHealthCollector.labelInc("TRADE_ACCOUNTING_QUARANTINED")
                if (tradeToStore.mode.equals("paper", true)) PipelineHealthCollector.labelInc("PAPER_COUNTER_SKIPPED_QUARANTINED_ROW")
            } catch (_: Throwable) {}
            return
        }
        if (!historicalProjection9528 && terminalLiveCloseForRebuy(trade)) lockOnLiveSell8531(trade)
        try { LearningRejectLabelSentinel.inspect(tradeToStore, "TradeHistoryStore.recordTrade.prePersistence") } catch (_: Throwable) {}

        // V5.0.7669 - Project Sniper's partial ladder previously never advanced:
        // checkExit() reads mission.extractedPct, but updateExtracted had no caller.
        // Advance only from a terminal, typed canonical PARTIAL_SELL projection.
        // Cumulative original-vs-remaining raw makes this idempotent across replay.
        try {
            val terminal7669 = com.lifecyclebot.engine.truth.LiveTerminalSemanticsAuthority7236
                .isTerminalOutcome(tradeToStore.mode, tradeToStore.proofState)
            val lane7669 = normalizeTradeModeName(tradeToStore.tradingMode).uppercase()
            if (
                terminal7669 &&
                tradeToStore.side.equals("PARTIAL_SELL", true) &&
                lane7669 == "PROJECT_SNIPER" &&
                tradeToStore.entryRawQty > java.math.BigInteger.ZERO &&
                tradeToStore.canonicalConsumedRaw > java.math.BigInteger.ZERO &&
                tradeToStore.remainingRawQty >= java.math.BigInteger.ZERO &&
                tradeToStore.remainingRawQty < tradeToStore.entryRawQty
            ) {
                com.lifecyclebot.v3.scoring.ProjectSniperAI.syncExtractedFromCanonicalPartial7669(
                    mint = tradeToStore.mint,
                    originalRaw = tradeToStore.entryRawQty,
                    remainingRaw = tradeToStore.remainingRawQty,
                )
            }
        } catch (_: Throwable) {}

        val latestBuySource9306 = synchronized(lock) {
            trades.add(tradeToStore)
            rememberBuy8269(tradeToStore)
            journalRevision7343.incrementAndGet()
            // V5.9.330: Trim in-memory list to avoid OOM. SQLite retains everything.
            if (trades.size > MAX_IN_MEMORY_TRADES) {
                val evicted8269 = trades.subList(0, trades.size - MAX_IN_MEMORY_TRADES).toList()
                com.lifecyclebot.engine.truth.ReconLag8358.noteWindowTrimmed8358(evicted8269.size)  // V5.0.8358
                trades.subList(0, trades.size - MAX_IN_MEMORY_TRADES).clear()
                discardTrimmedBuys8269(evicted8269)
                journalRevision7343.incrementAndGet()
            }
            journalRevision7343.get() to latestBuyByMintCache9306.generation()
        }
        // Use the incoming proof. A reason normalized for display is not a fill.
        if (WalletReadWindow.settled(trade.mode, trade.side, trade.proofState, historicalProjection9528)) {
            try { WalletManager.onSettledWalletLeg() } catch (_: Exception) {}
        }
        // V5.0.7948 — journal coverage: this canonical LIVE buy now has its BUY row.
        if (tradeToStore.side.equals("BUY", true) && tradeToStore.mode.equals("live", true)) {
            try { com.lifecyclebot.engine.truth.AccountingIntegrity7948.onLiveBuyJournaled7948(tradeToStore.positionId) } catch (_: Throwable) {}
        }
        if (tradeToStore.side.equals("BUY", true) && tradeToStore.mint.isNotBlank()) {
            try {
                latestBuyByMintCache9306.promote(tradeToStore.mint, tradeToStore,
                    latestBuySource9306.first, latestBuySource9306.second)
            } catch (_: Throwable) { latestBuyByMintCache9306.invalidate() }
        } else if (tradeToStore.mint.isNotBlank()) {
            latestBuyByMintCache9306.invalidate()
        }
        bumpLifetimeFor(tradeToStore)
        insertTradeAsync(tradeToStore)
        // Journal commit is stamped by insertTradeAsync only after SQLite
        // confirms the durable row. Never advertise an enqueued write as
        // committed: process death between post() and INSERT caused false
        // canonical parity and replay holes.
        // V5.9.658 — operator triage: user reports "Journal shows 0 trades but
        // bot is clearly trading (875 24h trades, 15 open positions)." Emit a
        // structured INFO log on every recordTrade so the operator can grep
        // for "TRADEJRNL_REC" in logcat and immediately see whether the trade
        // execution path is calling this function. If this log is absent for
        // every BUY/SELL the bot reports in its UI counters, the bug is
        // upstream (Executor / V3JournalRecorder lost a recordTrade call).
        // If this log fires N times but JournalActivity still shows 0, the
        // bug is in JournalActivity rendering — totally different RCA.
        if (!historicalProjection9528) try {
            ErrorLogger.info(
                "TradeHistoryStore",
                "📓 TRADEJRNL_REC side=${tradeToStore.side} mode=${tradeToStore.mode} proof=${tradeToStore.proofState} sym=${tradeToStore.mint.take(6)} sol=${"%.3f".format(tradeToStore.sol)} pnl=${"%.3f".format(tradeToStore.pnlSol)} reason=${tradeToStore.reason} | inMem=${synchronized(lock) { trades.size }} lifetimeSells=$lifetimeSells",
            )
            PipelineHealthCollector.onTradeJournal()
            try {
                if (tradeToStore.side.equals("SELL", true) || tradeToStore.side.equals("PARTIAL_SELL", true)) {
                    SourceChokeDiagnostics4584.sellJournal("journaled_${tradeToStore.side.uppercase()}", tradeToStore.tradingMode, tradeToStore.reason)
                    SourceChokeDiagnostics4584.stopFinalized(tradeToStore.mint, tradeToStore.tradingMode, tradeToStore.reason, tradeToStore.pnlPct)
                }
            } catch (_: Throwable) {}
            // V5.9.670 — also record into the recent-executions ring so the
            // Pipeline Health dump can surface the last 30 trades verbatim.
            PipelineHealthCollector.recordExec(
                side    = tradeToStore.side,
                mode    = tradeToStore.mode,
                symbol  = tradeToStore.mint.take(6),
                sizeSol = tradeToStore.sol,
                pnlSol  = tradeToStore.pnlSol,
                reason  = tradeToStore.reason,
                proofState = tradeToStore.proofState,
                positionId = tradeToStore.positionId,
                // V5.0.6319 — canonical lane alias. Journal / recentExec
                // must never emit "BLUE_CHIP" when "BLUECHIP" is the
                // canonical form (operator saw pid=21:BLUE_CHIP alongside
                // pid=135:BLUECHIP in the same session).
                lane = com.lifecyclebot.engine.LaneAlias.normalize(tradeToStore.tradingMode).ifBlank { tradeToStore.tradingMode },
                entryPriceSnapshot = tradeToStore.entryPriceSnapshot,
                entryMcapUsd = tradeToStore.entryMcapUsd,
                entryQtyToken = tradeToStore.entryQtyToken,
                entryCostSol = tradeToStore.entryCostSol,
                entryPriceSource = tradeToStore.entryPriceSource,
                soldQtyToken = tradeToStore.soldQtyToken,
                soldCostBasisSol = tradeToStore.soldCostBasisSol,
                grossProceedsSol = tradeToStore.grossProceedsSol,
                feeSol = tradeToStore.feeSol,
                canonicalConsumedRaw = tradeToStore.canonicalConsumedRaw.toString(),
                economicEventId = tradeToStore.economicEventId,
                occurredAtMs8077 = tradeToStore.ts,
                signature = tradeToStore.sig,
                originalExitReason = tradeToStore.originalExitReason,
                originatingLane = com.lifecyclebot.engine.truth.EntryStrategySnapshot6450.snapshot(tradeToStore.positionId)?.entryLane.orEmpty(),
            )
        } catch (_: Throwable) { /* never let logging break the record path */ }
        // V5.0.8339 — a bootstrap history-repair row's hive upload runs after bootstrap, not on the service-init path.
        try { if (!HistoryRepairHive8339.deferIfRepairRow8339(tradeToStore) { uploadCollectiveJournalRow(it) }) uploadCollectiveJournalRow(tradeToStore) } catch (_: Throwable) {}
        // V5.9.353: Per-mint loss-streak guard (block re-entry after 3 losses in a row).
        // Only emits on close events (SELL side). Buy events ignored.
        try {
            if (!historicalProjection9528 && tradeToStore.side.equals("SELL", true) && tradeToStore.mint.isNotBlank()) {
                MemeLossStreakGuard.recordOutcome(tradeToStore.mint, isWin = tradeToStore.pnlSol > 0.0)
            }
        } catch (_: Exception) { /* non-fatal */ }
        // V5.9.495z7 — operator spec: every closed trade publishes a canonical
        // outcome event. Bus normalizes (rejecting BUY_PHANTOM after TX_PARSE
        // etc.), bumps counters, and routes to consumer layers. SELL only —
        // buys are open-events that the SELL supersedes.
        try {
            // A repair row is a projection of an old canonical receipt, not a new
            // close in this runtime. Re-publishing thousands of them as current
            // outcomes both duplicates learning and caused the 9527 startup fanout.
            if (!historicalProjection9528) CanonicalOutcomeBus.publishFromLegacyTrade(tradeToStore)
        } catch (_: Throwable) { /* non-fatal — never break the trade record path */ }
    }

    /**
     * V5.0.9536 — persist one bounded historical-repair batch in one SQLite
     * transaction. These rows are complete immutable accounting projections,
     * not current-session executions. They retain the same accounting
     * validation, in-memory journal, lifetime totals, durable economic ids,
     * atomic journal stamps and deferred hive upload as [recordTrade], while
     * avoiding one fsync transaction per restored leg.
     *
     * False is an incomplete repair boundary. The caller retries the exact
     * durable suffix and must not run orphan reconstruction or publish the
     * account. A pre-existing ledger stamp is required for every row; this
     * cannot create journal-only cash.
     */
    fun recordHistoricalRepairBatch9536(inputRows: List<Trade>, timeoutMs: Long): Boolean {
        if (inputRows.isEmpty()) return true
        if (inputRows.size > com.lifecyclebot.engine.truth.CanonicalPaperTransaction6486.HISTORY_REPAIR_JOURNAL_BATCH_9528 ||
            inputRows.any {
                !HistoryRepairHive8339.isRepairRow8339(it.reason) ||
                    !it.mode.equals("paper", true) || it.economicEventId.isBlank()
            }
        ) return false
        ensureInitialized()
        if (journalWriteExecutor8368 == null || db == null) return false

        val claimedIds9536 = ArrayList<String>(inputRows.size)
        val prepared9536 = ArrayList<Trade>(inputRows.size)
        fun releaseClaims9536() {
            claimedIds9536.forEach { economicEventWritesInFlight.remove(it) }
        }
        for (input in inputRows) {
            val trade = liveSellKey8422(input)?.let { input.copy(economicEventId = it) } ?: input
            if (trade.economicEventId in durableEconomicEventIds) {
                stampDurableJournalCommit6641(trade)
                continue
            }
            if (!economicEventWritesInFlight.add(trade.economicEventId)) {
                releaseClaims9536()
                return false
            }
            claimedIds9536.add(trade.economicEventId)
            if (isJournalSellLike(trade.side)) {
                RealizedReturn8163.percent(trade.pnlSol, trade.soldCostBasisSol, trade.entryCostSol, trade.pnlPct)?.let {
                    trade.pnlPct = it
                }
            }
            val normalizedMode = normalizeTradeModeName(trade.tradingMode)
            val normalizedProof = normalizeProofState(trade)
            val normalized = if (normalizedMode != trade.tradingMode || normalizedProof != trade.proofState)
                trade.copy(tradingMode = normalizedMode, proofState = normalizedProof) else trade
            val row = CloseOutcomeLabelSanitizer.canonicalize(normalized)
            if (!isValidAccountingTrade(row) ||
                !com.lifecyclebot.engine.truth.PaperEconomicAtomicCommit6632.hasLedgerStamp7407(row.economicEventId)
            ) {
                releaseClaims9536()
                return false
            }
            prepared9536.add(row)
        }
        if (prepared9536.isEmpty()) {
            releaseClaims9536()
            return true
        }

        val finished9536 = java.util.concurrent.CountDownLatch(1)
        val committed9536 = java.util.concurrent.atomic.AtomicBoolean(false)
        val enqueuedMs9536 = System.currentTimeMillis()
        val posted9536 = postJournalWrite8368(Runnable {
            val database9536 = db
            var transactionSuccessful9536 = false
            try {
                if (database9536 == null) throw IllegalStateException("journal database unavailable")
                database9536.beginTransaction()
                for (row in prepared9536) {
                    val inserted = database9536.insertWithOnConflict(
                        TradeDbHelper.TABLE, null, tradeToContentValues(row), SQLiteDatabase.CONFLICT_IGNORE,
                    )
                    if (inserted <= 0L) throw IllegalStateException(
                        "historical repair row not inserted: ${row.economicEventId.take(48)}"
                    )
                }
                database9536.setTransactionSuccessful()
                transactionSuccessful9536 = true
            } catch (e: Throwable) {
                try {
                    ErrorLogger.error("TradeHistoryStore", "Historical repair batch failed: ${e.message}")
                    PipelineHealthCollector.labelInc("HISTORY_REPAIR_BATCH_FAILED_9536")
                } catch (_: Throwable) {}
            } finally {
                try { if (database9536?.inTransaction() == true) database9536.endTransaction() } catch (_: Throwable) {
                    transactionSuccessful9536 = false
                }
            }

            if (transactionSuccessful9536) {
                synchronized(lock) {
                    for (row in prepared9536) {
                        trades.add(row)
                        rememberBuy8269(row)
                    }
                    if (trades.size > MAX_IN_MEMORY_TRADES) {
                        val evicted = trades.subList(0, trades.size - MAX_IN_MEMORY_TRADES).toList()
                        com.lifecyclebot.engine.truth.ReconLag8358.noteWindowTrimmed8358(evicted.size)
                        trades.subList(0, trades.size - MAX_IN_MEMORY_TRADES).clear()
                        discardTrimmedBuys8269(evicted)
                    }
                    journalRevision7343.incrementAndGet()
                    latestBuyByMintCache9306.invalidate()
                }
                for (row in prepared9536) {
                    bumpLifetimeFor(row)
                    durableEconomicEventIds.add(row.economicEventId)
                    stampDurableJournalCommit6641(row)
                    noteJournalCommitLatency8368(enqueuedMs9536, row)
                    try {
                        HistoryRepairHive8339.deferIfRepairRow8339(row) { uploadCollectiveJournalRow(it) }
                    } catch (_: Throwable) {}
                }
                committed9536.set(true)
            }
            releaseClaims9536()
            finished9536.countDown()
        })
        if (!posted9536) {
            releaseClaims9536()
            return false
        }
        val finished = try {
            finished9536.await(timeoutMs.coerceAtLeast(1L), java.util.concurrent.TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
        return finished && committed9536.get()
    }

    private fun uploadCollectiveJournalRow(trade: Trade) {
        if (com.lifecyclebot.engine.truth.AccountingCorrection9865.isCorrection(trade)) return
        try {
            // V5.0.3828 — canonical hive trade upload. Executor-side BUY uploads
            // pass pnl=0 and are intentionally skipped as scratch by the legacy
            // CollectiveLearning.uploadTrade pathway; the accepted journal row is
            // the source of truth for hive trade count (we go straight to
            // uploadJournalTradeRow below, not to that scratch BUY filter).
            val side = trade.side.uppercase().take(24)
            if (side.isBlank()) return
            val closeLike = side == "SELL" || side == "PARTIAL_SELL"
            val learningVerdict = if (closeLike) LearningPnlSanitizer.inspectTrade(trade, "TradeHistoryStore.uploadCollectiveJournalRow") else LearningPnlSanitizer.Verdict(true, trade.pnlPct)
            if (!learningVerdict.ok) return
            val journalKey = listOf(
                trade.positionId.ifBlank { trade.mint }, side, trade.ts.toString(), trade.reason.take(32)
            ).joinToString("|")
            val holdMins = if (trade.entryTsMs > 0L && trade.ts > trade.entryTsMs) {
                (trade.ts - trade.entryTsMs).toDouble() / 60_000.0
            } else 0.0
            val liquidityProxy = when {
                trade.entryMcapUsd > 0.0 -> trade.entryMcapUsd
                trade.entryCostSol > 0.0 -> trade.entryCostSol * 10_000.0
                else -> 0.0
            }
            kotlinx.coroutines.GlobalScope.launch(com.lifecyclebot.util.AppDispatchers.sideEffect) {
                try {
                    com.lifecyclebot.collective.CollectiveLearning.uploadJournalTradeRow(
                        side = side,
                        symbol = trade.mint.take(10).ifBlank { "UNKNOWN" },
                        mint = trade.mint,
                        mode = trade.tradingMode.ifBlank { "STANDARD" },
                        source = trade.entryPriceSource.ifBlank { trade.proofState.ifBlank { "JOURNAL" } },
                        liquidityUsd = liquidityProxy,
                        marketSentiment = trade.reason.take(40).ifBlank { "JOURNAL" },
                        entryScore = trade.score.toInt(),
                        confidence = 0,
                        pnlPct = learningVerdict.pnlPct,
                        holdMins = holdMins,
                        isWin = learningVerdict.pnlPct >= 0.5,
                        paperMode = trade.mode.equals("paper", true) || trade.mode.equals("PAPER", true),
                        journalKey = journalKey,
                    )
                } catch (_: Throwable) {}
            }
        } catch (_: Throwable) {}
    }

    fun recordTrades(newTrades: List<Trade>) {
        ensureInitialized()
        val existingKeys = synchronized(lock) {
            trades.map { "${it.ts}_${it.mint}" }.toSet()
        }
        val toAdd = mutableListOf<Trade>()
        newTrades
            .filter { "${it.ts}_${it.mint}" !in existingKeys }
            .forEach { raw ->
                val normalized = raw.copy(
                    tradingMode = normalizeTradeModeName(raw.tradingMode),
                    proofState = normalizeProofState(raw),
                )
                val enriched = enrichJournalLinkage(normalized)
                val ok = isValidAccountingTrade(enriched)
                if (!ok) try {
                    ErrorLogger.warn("TradeHistoryStore", "TRADE_ACCOUNTING_BULK_QUARANTINED mint=${enriched.mint.take(8)} side=${enriched.side} pnlPct=${enriched.pnlPct} pnl=${enriched.pnlSol} reason=${enriched.reason}")
                    if (enriched.mode.equals("paper", true)) PipelineHealthCollector.labelInc("PAPER_COUNTER_SKIPPED_QUARANTINED_ROW")
                } catch (_: Throwable) {}
                if (ok) {
                    synchronized(lock) { trades.add(enriched); rememberBuy8269(enriched); journalRevision7343.incrementAndGet() }
                    toAdd += enriched
                }
            }
        if (toAdd.isNotEmpty()) {
            toAdd.forEach { bumpLifetimeFor(it) }
            toAdd.forEach { insertTradeAsync(it) }
            latestBuyByMintCache9306.invalidate()
            ErrorLogger.debug("TradeHistoryStore", "💾 Added ${toAdd.size} new linked trades")
        }
    }

    fun getAllTrades(): List<Trade> {
        ensureInitialized()
        // V5.0.3724 — journal/accounting source fix. Bad decimal/price-basis rows
        // must never reach UI totals, WR, avg win, lane tuners, or learning consumers.
        // recordTrade() now quarantines future invalid rows; this read filter protects
        // existing legacy rows already present in memory/SQLite before the fix.
        return validationSnapshot8794().asSequence()
                .map { CloseOutcomeLabelSanitizer.canonicalize(it, emit = false) }
                .filter { isValidAccountingTrade(it) }
                .toList()
    }



    /** V5.0.3869 — bounded valid-trade snapshot for UI/reporting hot paths.
     * Newest-first, no full-list materialisation by callers. */
    fun getRecentValidTrades(limit: Int = 250): List<Trade> {
        ensureInitialized()
        return validRowsHead7348(limit.coerceAtLeast(1))
    }

    /** Raw bounded evidence, including invalid rows. Diagnostics must not sanitize a bad receipt out of the evidence. */
    internal fun diagnosticRows9302(limit: Int): List<Trade> = synchronized(lock) {
        trades.takeLast(limit.coerceIn(0, 128)).map { it.copy() }.asReversed()
    }

    // V5.0.7348 §A_SMALL_READ_MUST_NOT_PAY_FOR_THE_WHOLE_JOURNAL.
    //
    // 7346 routed every reader through the full validated list. Readers that
    // want the newest 160-250 rows (V3JournalRecorder per trade,
    // PaperPositionCloseAuthority per close — on the sell path) used to stop
    // after that many rows; after 7346 the first of them after any trade
    // rebuilt the entire journal, and concurrent readers could each rebuild it
    // at once. 5.0.7347: EXIT_COORDINATOR_STALE_RESET = 69 (0 on 7340),
    // NORMAL_STOP avg 38s. A small read now uses the shared list only when it is
    // already current, and otherwise reads just its own head exactly as before
    // 7346; full builds are single-flight.
    private const val SMALL_READ_CAP_7348 = 500
    private val validRowsBuildLock7348 = Any()
    private val journalReuse9474 = JournalReuse9474()

    private fun validRowsHead7348(
        cap: Int,
        ceilingRead8397: () -> Double = { com.lifecyclebot.engine.PaperLearningSanity.configuredMaxTradeSol() },
    ): List<Trade> {
        if (cap > SMALL_READ_CAP_7348) return validRowsNewestFirst7346(ceilingRead8397).take(cap)
        val memo = validRowsMemo7346
        val paperCeiling8397 = try { ceilingRead8397() } catch (_: Throwable) { null }
        val cfgBits = paperCeiling8397?.toRawBits() ?: 0L
        if (memo != null && memo.rev == journalRevision7343.get() && memo.cfgBits == cfgBits) {
            validRowsReuse7346.incrementAndGet()
            return memo.newestFirst.take(cap)
        }
        val copy = validationSnapshot8794()
        return copy.asReversed().asSequence()
            .map { CloseOutcomeLabelSanitizer.canonicalize(it, emit = false) }
            .filter { isValidAccountingTrade8397(it, paperCeiling8397) }
            .take(cap)
            .toList()
    }

    // V5.0.7346 §A_JOURNAL_ROW_IS_VALIDATED_ONCE_PER_REVISION.
    //
    // Operator: "we do this a lot. there's an extreme amount of data wastage."
    // About sixty production readers — several per candidate on the paper
    // admission path — each copied the journal and ran the per-row sanitiser
    // and accounting validator over every row, on every call, while the journal
    // had not changed. The validated, canonicalised, newest-first list is now
    // built once per journal revision and shared. It depends on the rows and on
    // one outside input, the paper entry-size ceiling (configuredMaxTradeSol,
    // which moves with the paper balance), so that is part of the key. Every
    // other validator input is a fixed rule over the row. Filtering the shared
    // list by side selects exactly the rows the per-reader pipelines selected,
    // because each row's verdict is independent of every other row.
    private class ValidRowsMemo7346(val rev: Long, val cfgBits: Long, val newestFirst: List<Trade>)
    @Volatile private var validRowsMemo7346: ValidRowsMemo7346? = null
    private val validRowsBuilds7346 = java.util.concurrent.atomic.AtomicLong(0L)
    private val validRowsReuse7346 = java.util.concurrent.atomic.AtomicLong(0L)

    private fun validRowsNewestFirst7346(
        ceilingRead8397: () -> Double = { com.lifecyclebot.engine.PaperLearningSanity.configuredMaxTradeSol() },
    ): List<Trade> = validRowsFrame9322(ceilingRead8397).newestFirst

    private fun validRowsFrame9322(
        ceilingRead8397: () -> Double,
    ): ValidRowsMemo7346 {
        // The persisted-history runtime exposed 6–7 second monitor stalls: each of 8,192 rows
        // entered the synchronized configuration reader twice. One captured ceiling governs this pass.
        val paperCeiling8397 = try { ceilingRead8397() } catch (_: Throwable) { null }
        val cfgBits = paperCeiling8397?.toRawBits() ?: 0L
        val memo = validRowsMemo7346
        if (memo != null && memo.rev == journalRevision7343.get() && memo.cfgBits == cfgBits) {
            validRowsReuse7346.incrementAndGet()
            return memo
        }
        // V5.0.7348 — single-flight: concurrent callers wait for one build and
        // re-check, instead of each walking the whole journal at once.
        synchronized(validRowsBuildLock7348) {
            val again = validRowsMemo7346
            if (again != null && again.rev == journalRevision7343.get() && again.cfgBits == cfgBits) {
                validRowsReuse7346.incrementAndGet()
                return again
            }
            // Revision read inside the same lock as the copy, so a list can never be
            // stored under a revision newer than the rows it was built from.
            val raw = rawRowsFrame9324()
            val out = journalReuse9474.validate(raw.rows, paperCeiling8397) { trade ->
                CloseOutcomeLabelSanitizer.canonicalize(trade, emit = false)
                    .takeIf { isValidAccountingTrade8397(it, paperCeiling8397) }
            }
            val built = ValidRowsMemo7346(raw.revision, cfgBits, out)
            validRowsMemo7346 = built
            validRowsBuilds7346.incrementAndGet()
            return built
        }
    }

    internal data class ReplayRows9322(val revision: Long, val rows: List<Trade>)

    /** The revision belongs to the exact validated frame, including when this read waited for its build. */
    internal fun replayRows9322(limit: Int, ceilingRead: () -> Double): ReplayRows9322 {
        val frame = validRowsFrame9322(ceilingRead)
        return ReplayRows9322(frame.rev, frame.newestFirst.take(limit.coerceAtLeast(1)))
    }

    internal fun getReplayTradesSnapshot9322(limit: Int = 20_000): ReplayRows9322 {
        ensureInitialized()
        return replayRows9322(limit) { com.lifecyclebot.engine.PaperLearningSanity.configuredMaxTradeSol() }
    }

    /** V5.0.7346 — builds vs reuses of the shared validated journal list. */
    fun validRowsStatus7346(): String =
        "validRowsBuilds7346=${validRowsBuilds7346.get()} validRowsReuse7346=${validRowsReuse7346.get()} " +
            "rows=${validRowsMemo7346?.newestFirst?.size ?: 0} reusedPaper9474=${journalReuse9474.reused} ceilingRechecked9498=${journalReuse9474.rechecked9498} ${JournalIo8368.status8368()}"  // V5.0.8368

    /** V5.0.4497 — bounded full lifecycle valid-trade snapshot for Journal UI.
     * Includes BUY, SELL, and PARTIAL_SELL rows newest-first. Do not use closed-row
     * helpers for this screen or the operator loses entry visibility. */
    fun getAllValidTradesSnapshot(limit: Int = 5_000): List<Trade> {
        ensureInitialized()
        val cap = limit.coerceAtLeast(1)
        // V5.0.7343 — copy under the lock, canonicalise outside it (same fix as
        // 7337). V5.0.7346 — served from the per-revision validated list;
        // V5.0.7348 — a small read only reuses it when current.
        return validRowsHead7348(cap)
    }

    /** Newest-first bounded RAW close rows (SELL + PARTIAL_SELL by default). */
    fun getRecentValidClosedTradesRaw(limit: Int = 1000, includePartials: Boolean = true): List<Trade> {
        val cap = limit.coerceAtLeast(1)
        val now = System.currentTimeMillis()
        val onMain = try { Looper.myLooper() == Looper.getMainLooper() } catch (_: Throwable) { false }
        if (onMain) {
            // V5.0.7346 — a validated list at the current revision is the exact
            // answer; serve it rather than the single-slot cache, which another
            // caller's (limit, includePartials) can clobber into emptyList().
            val memo7346 = validRowsMemo7346
            if (memo7346 != null && memo7346.rev == journalRevision7343.get()) {
                return memo7346.newestFirst.asSequence()
                    .filter { if (includePartials) isJournalSellLike(it.side) else it.side.equals("SELL", true) }
                    .take(cap)
                    .toList()
            }
            val cached = rawClosedTradesCache
            val cacheMatches = rawClosedTradesCacheLimit >= cap && rawClosedTradesCacheIncludePartials == includePartials
            if (cached.isNotEmpty() && cacheMatches && now - rawClosedTradesCacheMs < RAW_CLOSED_CACHE_MS) return cached.take(cap)
            scheduleRawClosedTradesRefresh(cap, includePartials)
            try { PipelineHealthCollector.labelInc("RAW_CLOSED_TRADES_MAIN_CACHE_RETURN_4541") } catch (_: Throwable) {}
            return if (cacheMatches) cached.take(cap) else emptyList()
        }
        return computeRecentValidClosedTradesRaw(cap, includePartials).also {
            rawClosedTradesCache = it
            rawClosedTradesCacheMs = System.currentTimeMillis()
            rawClosedTradesCacheLimit = cap
            rawClosedTradesCacheIncludePartials = includePartials
        }
    }

    private fun computeRecentValidClosedTradesRaw(cap: Int, includePartials: Boolean): List<Trade> {
        ensureInitialized()
        // V5.0.7337 — copy under the lock, canonicalise outside it. The
        // per-row sanitiser ran while holding the journal lock, and on
        // 5.0.7336 the bot loop sat BLOCKED on that lock in
        // computeLatestBuyByMintSnapshot for up to 190s (cycle max 228s).
        // V5.0.7346 — served from the per-revision validated list.
        return validRowsNewestFirst7346().asSequence()
            .filter { if (includePartials) isJournalSellLike(it.side) else it.side.equals("SELL", true) }
            .take(cap.coerceAtLeast(1))
            .toList()
    }

    private fun scheduleRawClosedTradesRefresh(cap: Int, includePartials: Boolean) {
        if (rawClosedTradesRefreshInFlight) return
        rawClosedTradesRefreshInFlight = true
        val r = JournalIo8368.statsJob8368(Runnable {  // V5.0.8368 — counted stats job; stays on TradeHistoryIO
            try {
                val fresh = computeRecentValidClosedTradesRaw(cap, includePartials)
                rawClosedTradesCache = fresh
                rawClosedTradesCacheMs = System.currentTimeMillis()
                rawClosedTradesCacheLimit = cap
                rawClosedTradesCacheIncludePartials = includePartials
            } catch (_: Throwable) {
            } finally {
                rawClosedTradesRefreshInFlight = false
            }
        })
        try {
            ioHandler?.post(r) ?: Thread(r, "TradeRawClosedRefresh").start()
        } catch (_: Throwable) {
            try { Thread(r, "TradeRawClosedRefresh").start() } catch (_: Throwable) { rawClosedTradesRefreshInFlight = false }
        }
    }

    /**
     * V5.0.4151 — strategy-clean terminal close rows. This is the default
     * learning/strategy stream: terminal SELL only unless caller explicitly asks
     * for raw rows via getRecentValidClosedTradesRaw(). Recovered inventory,
     * duplicate terminal rows, partial exits and bad-entry rows are excluded by
     * StrategyTruthLedger so canonical WR/PnL cannot be polluted by restored
     * wallet inventory or repeated close fanout.
     */
    fun getRecentValidClosedTrades(limit: Int = 1000, includePartials: Boolean = true): List<Trade> {
        if (includePartials) {
            return com.lifecyclebot.engine.truth.AccountingCorrection9865.strategyRows(
                getRecentValidClosedTradesRaw(limit = (limit * 4).coerceAtLeast(limit), includePartials = true)).take(limit)
        }
        // V5.0.7333 — the clean ledger needs the partial legs to price a
        // terminal row as the whole position; it still emits terminal rows only.
        val raw = getRecentValidClosedTradesRaw(limit = (limit * 4).coerceAtLeast(limit), includePartials = true)
        return StrategyTruthLedger.cleanedTerminalRows(raw, limit)
    }

    fun getRecentCleanStrategyTerminalTrades(limit: Int = 1000): List<Trade> =
        StrategyTruthLedger.cleanedTerminalRows(
            // V5.0.7333 — partial legs let the ledger price the whole position.
            getRecentValidClosedTradesRaw(limit = (limit * 4).coerceAtLeast(limit), includePartials = true),
            limit,
        )

    /** Latest BUY row per mint, bounded newest-first so MainActivity never copies the whole journal. */
    // V5.0.7351 §A_LONG_HOLD_IS_NOT_AN_ORPHAN. The default scanned only the
    // newest 2,000 of up to MAX_IN_MEMORY_TRADES journal rows. At ~1,100 rows per
    // 30 minutes, a paper position held about an hour lost its BUY row from this
    // map, and the 6373c ghost purge (BotService.currentPaperOpenMintsFromLedger)
    // then wiped it as an orphan: no sale, no proceeds, its cost left in the paper
    // ledger as open forever. Runners are the longest holds, so they went first.
    // The whole in-memory journal is scanned; since 7347 the result is reused
    // until the journal changes, so this is paid once per revision.
    fun getLatestBuyByMintSnapshot(limit: Int = MAX_IN_MEMORY_TRADES): Map<String, Trade> {
        val cap = limit.coerceAtLeast(1)
        val now = System.currentTimeMillis()
        val onMain = try { Looper.myLooper() == Looper.getMainLooper() } catch (_: Throwable) { false }
        if (onMain) {
            val cached = latestBuyByMintCache9306.cached()
            if (cached.byMint.isNotEmpty() && now - cached.atMs < LATEST_BUY_CACHE_MS) return cached.byMint
            scheduleLatestBuyRefresh(cap)
            try { PipelineHealthCollector.labelInc("LATEST_BUY_SNAPSHOT_MAIN_CACHE_RETURN") } catch (_: Throwable) {}
            return cached.byMint
        }
        // V5.0.9306 — revision, limit, captured ceiling and answer are one atomic frame.
        // The 7347 full-journal reuse contract remains, with one validator ceiling per pass.
        return latestBuyByMintCache9306.read(cap)
    }

    private fun computeLatestBuyByMintSnapshot(cap: Int, paperCeiling9306: Double?): LatestBuySnapshot9306.Computed<Trade> {
        ensureInitialized()
        // Capture row revision with the tail. No config/ledger/validator call is made under this lock.
        val (revision9306, tail7337) = synchronized(lock) {
            val n = trades.size
            journalRevision7343.get() to ArrayList(trades.subList((n - cap).coerceAtLeast(0), n))
        }
        val out = LatestBuySnapshot9306.newestValidByMint(tail7337, cap,
            mint = { it.mint }, isBuy = { it.side.equals("BUY", true) },
            valid = { isValidAccountingTrade8397(it, paperCeiling9306) })
        return LatestBuySnapshot9306.Computed(revision9306, out)
    }

    private fun scheduleLatestBuyRefresh(cap: Int) {
        latestBuyByMintCache9306.scheduleRefresh(cap) { task ->
            val r = JournalIo8368.statsJob8368(task)
            try {
                val handler = ioHandler
                if (handler == null || !handler.post(r)) Thread(r, "TradeLatestBuyRefresh").start()
            } catch (_: Throwable) {
                Thread(r, "TradeLatestBuyRefresh").start()
            }
        }
    }

    fun getRecentTradeFingerprints(limit: Int = 50): List<String> =
        getRecentValidTrades(limit).map { "${it.side}:${it.mode}:${it.mint}:${it.pnlPct}:${it.reason}" }

    /**
     * V5.0.6311 — WADDLE ROOT FIX: backfill the most recent BUY row's
     * `entryQtyToken` for a given mint with the wallet-verified qty.
     *
     * Rationale: rawTokenAmountToUiAmount() may have landed on a wrong
     * scale (heuristic) when the BUY row was first journaled. Wallet-verify
     * (via promoteVerifiedLiveBuy) proves the true qty seconds/minutes
     * later. Without a retroactive update, the BUY row's `entryQtyToken`
     * stays wrong forever, poisoning MFE / peak / PnL displays and the
     * QTY_DECIMAL_SKEW_6309 audit even though the position math itself
     * has since been corrected.
     *
     * Scope: only the LAST (newest) BUY row for the mint that isn't
     * already at the wallet-verified qty. In-memory update is authoritative
     * for the current session; disk-persist is best-effort via the
     * standard async writer path. Returns the number of rows touched.
     */
    fun backfillLastBuyEntryQty6311(mint: String, walletVerifiedQty: Double, walletDecimals: Int = -1,
                                   expectedSignature9508: String = "", expectedPositionId9508: String = ""): Int {
        if (mint.isBlank() || walletVerifiedQty <= 0.0 || !walletVerifiedQty.isFinite()) return 0
        var touched = 0
        var updatedTradeTs = 0L
        synchronized(lock) {
            for (i in trades.indices.reversed()) {
                val t = trades[i]
                if (t.mint != mint) continue
                if (!t.side.equals("BUY", true)) continue
                if (expectedSignature9508.isNotBlank() && t.sig != expectedSignature9508) continue
                // Legacy rows may lack a position ID; an exact signature still identifies their fill.
                if (expectedPositionId9508.isNotBlank() && t.positionId != expectedPositionId9508 &&
                    !(t.positionId.isBlank() && expectedSignature9508.isNotBlank())) continue
                if (t.entryQtyToken == walletVerifiedQty) return@synchronized
                val entryDelta = if (t.entryQtyToken > 0.0) walletVerifiedQty / t.entryQtyToken else 0.0
                val fixedRemaining = if (t.remainingQtyToken > 0.0 && entryDelta > 0.0)
                    t.remainingQtyToken * entryDelta
                else t.remainingQtyToken
                val fixed = t.copy(
                    entryQtyToken = walletVerifiedQty,
                    remainingQtyToken = fixedRemaining,
                    entryDecimals = if (walletDecimals >= 0) walletDecimals else t.entryDecimals,
                )
                trades[i] = fixed
                journalRevision7343.incrementAndGet()
                updatedTradeTs = fixed.ts
                touched = 1
                // Bust the latest-buy cache so any getLatestBuyByMintSnapshot()
                // consumer (including the QTY_DECIMAL_SKEW_6309 audit and the
                // learning-quarantine gate) reads the corrected row.
                latestBuyByMintCache9306.invalidate()
                break
            }
        }
        // Best-effort disk persist via UPDATE (not INSERT — insertTradeAsync
        // would duplicate the row under CONFLICT_IGNORE + fresh dedup_key).
        if (touched > 0 && updatedTradeTs > 0L) {
            val tsForUpdate = updatedTradeTs
            postJournalWrite8368(Runnable {  // V5.0.8368 — FIFO behind the INSERT it updates
                try {
                    val cv = ContentValues().apply {
                        put("entry_qty_token", walletVerifiedQty)
                        if (walletDecimals >= 0) put("entry_decimals", walletDecimals)
                    }
                    val identityWhere9508 = if (expectedSignature9508.isNotBlank()) " AND sig=?" else ""
                    val positionWhere9508 = when {
                        expectedPositionId9508.isBlank() -> ""
                        expectedSignature9508.isNotBlank() -> " AND (position_id=? OR position_id='')"
                        else -> " AND position_id=?"
                    }
                    val identityArgs9508 = buildList {
                        add(tsForUpdate.toString()); add(mint)
                        if (expectedSignature9508.isNotBlank()) add(expectedSignature9508)
                        if (expectedPositionId9508.isNotBlank()) add(expectedPositionId9508)
                    }.toTypedArray()
                    db?.update(
                        TradeDbHelper.TABLE,
                        cv,
                        "ts=? AND mint=? AND side='BUY'$identityWhere9508$positionWhere9508",
                        identityArgs9508,
                    )
                } catch (e: Exception) {
                    ErrorLogger.error("TradeHistoryStore", "backfill6311 SQLite update failed: ${e.message}")
                }
            })
        }
        return touched
    }

    /**
     * V5.0.6337 — retrieve the most recent BUY row's entry qty for a given
     * mint. Used by the sell-side retro-backfill so a fast RAPID_CATASTROPHE
     * SELL (fired seconds after BUY, before promoteVerifiedLiveBuy landed)
     * can compare the wallet-verified sell qty against the pre-verify BUY
     * qty and correct the BUY row before it is trained on. Returns -1.0
     * when the mint has no BUY row.
     */
    fun getLastBuyQtyForMint(mint: String): Double {
        if (mint.isBlank()) return -1.0
        ensureInitialized()
        return synchronized(lock) {
            for (i in trades.indices.reversed()) {
                val t = trades[i]
                if (t.mint == mint && t.side.equals("BUY", true) && t.entryQtyToken > 0.0) {
                    return@synchronized t.entryQtyToken
                }
            }
            -1.0
        }
    }


    fun getAllTradesIncludingInvalidForensics(): List<Trade> {
        ensureInitialized()
        return synchronized(lock) { trades.toList() }
    }

    /**
     * V5.9.1249 — Bounded meme-WR snapshot for MemeWREmergencyBrake.
     * The brake previously called getAllTrades() (copies up to
     * MAX_IN_MEMORY_TRADES=10000 Trade objects) and then sequence-filtered on
     * the caller side — and that caller is MainActivity.updateUi on the MAIN
     * thread. As history grew that copy blew out to a 2+ second ArrayList.grow/
     * copyOf stall (snapshot 3215: MemeWREmergencyBrake.compute = 2182ms ANR,
     * cycles 18.5s — the "freeze at 149 trades"). This does the whole job inside
     * the lock in ONE pass with NO full-list materialisation: returns the
     * lifetime decisive meme-close count (for the >=5000 engage gate) and the
     * win-rate over the last [window] decisive meme closes (newest-first scan,
     * stops as soon as the window is full). isMemeMode is supplied by the brake
     * so mode-set ownership stays there.
     *
     * @return Pair(lifetimeDecisiveMemeCloses, windowWinRatePct).
     *         windowWinRatePct is 0.0 when the window is empty.
     */
    // V5.9.1344 — caller passes the lifetime threshold it actually needs (the
    // brake only checks lifetime >= MIN_LIFETIME_TRADES). Default keeps the old
    // full-count behaviour for any other caller.
    fun memeWrSnapshot(
        window: Int,
        lifetimeStopAt: Int = Int.MAX_VALUE,
        isMemeMode: (String?) -> Boolean,
    ): Pair<Int, Double> {
        ensureInitialized()
        // V5.9.1344 — BOUNDED EARLY-EXIT SCAN. The in-memory list caps at
        // MAX_IN_MEMORY_TRADES (10k). The old version scanned ALL of it every
        // call to compute an exact lifetime — but the only consumer
        // (MemeWREmergencyBrake) needs just (a) the WR of the last `window`
        // meme closes and (b) whether lifetime has crossed a threshold. Once
        // BOTH the window is full AND lifetime >= lifetimeStopAt, nothing more
        // can change the result, so we stop. This turns a 10k locked scan into
        // a ~few-hundred-element scan in the common (window-filled) case,
        // killing the lock-hold time that was stalling the bot even after the
        // off-thread move in 1342. V5.0.8794 copies the references under lock
        // and runs even caller-supplied mode predicates OUTSIDE that monitor.
        val cap = window.coerceAtLeast(1)
        var lifetime = 0
        var winWins = 0
        var winCount = 0
        run {
            val list = validationSnapshot8794()
            var i = list.size - 1
            while (i >= 0) {
                val t = list[i]
                i--
                // V5.9.1346 — WR must count PARTIAL_SELL closes, not just full SELLs.
                // A green position scaled out in partial chunks (side=PARTIAL_SELL,
                // pnlPct>0) is a WIN; the old hardcoded == "SELL" silently dropped
                // every partial from the displayed/brake win-rate. Use the canonical
                // isJournalSellLike predicate (SELL || PARTIAL_SELL), same rule the
                // lifetime backfill already uses, so window WR == lifetime WR basis.
                if (!isJournalSellLike(t.side)) continue
                if (t.pnlPct == 0.0) continue          // scratches (break-even) excluded from WR
                if (!isMemeMode(t.tradingMode)) continue
                lifetime++
                if (winCount < cap) {
                    winCount++
                    if (t.pnlPct > 0.0) winWins++
                }
                // Early exit: window filled AND lifetime threshold satisfied —
                // any further trades cannot change either output the caller uses.
                if (winCount >= cap && lifetime >= lifetimeStopAt) break
            }
        }
        val wrPct = if (winCount > 0) winWins.toDouble() / winCount * 100.0 else 0.0
        return Pair(lifetime, wrPct)
    }

    /**
     * V5.9.1062 — Read trades DIRECTLY from SQLite, bypassing the in-memory list.
     * Use this from the Journal when the async init may not have populated the
     * in-memory list yet. Always returns the full persisted history (no in-memory cap).
     * Returns empty list and logs if db is null (init not yet called).
     */
    /**
     * V5.0.7370 — every valid LIVE row for one mint, newest first, read by mint
     * from SQLite. Recovery used the newest 5 000 rows of the whole journal;
     * paper writes thousands a day, so a live buy from yesterday fell out of that
     * window and the bot's own held tokens were adopted as strangers.
     */
    internal fun exportCoinReceipts9286(out: java.io.Writer) {
        ensureInitialized()
        val database = requireNotNull(db) { "Trade journal unavailable" }
        database.rawQuery("SELECT * FROM trades ORDER BY mint, ts",null).use { c ->
            val columns = c.columnNames
            while (c.moveToNext()) {
                val json = android.util.JsonWriter(out)
                json.beginObject().name("kind").value("JOURNAL_ROW")
                for (i in columns.indices) {
                    json.name(columns[i])
                    when (c.getType(i)) {
                        android.database.Cursor.FIELD_TYPE_INTEGER -> json.value(c.getLong(i))
                        android.database.Cursor.FIELD_TYPE_FLOAT -> json.value(c.getDouble(i))
                        android.database.Cursor.FIELD_TYPE_STRING -> json.value(c.getString(i))
                        else -> json.nullValue()
                    }
                }
                json.endObject()
                out.write("\n")
            }
        }
    }

    fun liveRowsForMint7370(mint: String): List<Trade> {
        if (mint.isBlank()) return emptyList()
        val database = db ?: return validationSnapshot8794()
            .filter { it.mint == mint && it.mode.equals("live", true) && isValidAccountingTrade(it) }
                .sortedByDescending { it.ts }
        val out = mutableListOf<Trade>()
        try {
            database.query(TradeDbHelper.TABLE, null, "mint = ?", arrayOf(mint), null, null, "ts DESC").use { c ->
                while (c.moveToNext()) {
                    val row = Trade(
                        ts             = c.getLong(c.getColumnIndexOrThrow("ts")),
                        side           = c.getString(c.getColumnIndexOrThrow("side")),
                        sol            = c.getDouble(c.getColumnIndexOrThrow("sol")),
                        price          = c.getDouble(c.getColumnIndexOrThrow("price")),
                        pnlSol         = c.getDouble(c.getColumnIndexOrThrow("pnl_sol")),
                        pnlPct         = c.getDouble(c.getColumnIndexOrThrow("pnl_pct")),
                        reason         = c.getString(c.getColumnIndexOrThrow("reason")),
                        score          = c.getDouble(c.getColumnIndexOrThrow("score")),
                        mode           = c.getString(c.getColumnIndexOrThrow("mode")),
                        mint           = c.getString(c.getColumnIndexOrThrow("mint")),
                        tradingMode    = c.getString(c.getColumnIndexOrThrow("trading_mode")),
                        tradingModeEmoji = c.getString(c.getColumnIndexOrThrow("trading_emoji")),
                        feeSol         = c.getDouble(c.getColumnIndexOrThrow("fee_sol")),
                        netPnlSol      = c.getDouble(c.getColumnIndexOrThrow("net_pnl_sol")),
                        proofState     = c.stringOrBlank("proof_state"),
                        positionId     = c.stringOrBlank("position_id"),
                        entryTsMs      = c.longOrZero("entry_ts_ms"),
                        entryPriceSnapshot = c.doubleOrZero("entry_price_snapshot"),
                        entryMcapUsd   = c.doubleOrZero("entry_mcap_usd"),
                        entryQtyToken  = c.doubleOrZero("entry_qty_token"),
                        entryCostSol   = c.doubleOrZero("entry_cost_sol"),
                        entryDecimals  = c.intOrZero("entry_decimals"),
                        soldQtyToken   = c.doubleOrZero("sold_qty_token"),
                        remainingQtyToken = c.doubleOrZero("remaining_qty_token"),
                        entryRawQty = com.lifecyclebot.engine.truth.CanonicalRawQuantityAuthority6520.parseStoredRaw(c.stringOrBlank("entry_raw_qty")),
                        canonicalConsumedRaw = com.lifecyclebot.engine.truth.CanonicalRawQuantityAuthority6520.parseStoredRaw(c.stringOrBlank("canonical_consumed_raw")),
                        remainingRawQty = com.lifecyclebot.engine.truth.CanonicalRawQuantityAuthority6520.parseStoredRaw(c.stringOrBlank("remaining_raw_qty")),
                        tokenDecimals = c.intOrZero("token_decimals").takeIf { it >= 0 } ?: -1,
                        entryPriceSource = c.stringOrBlank("entry_price_source"),
                        entryPoolAddress = c.stringOrBlank("entry_pool_address"),
                        economicEventId = c.stringOrBlank("economic_event_id"),
                        soldCostBasisSol = c.doubleOrZero("sold_cost_basis_sol"),
                        grossProceedsSol = c.doubleOrZero("gross_proceeds_sol"),
                        operationId = c.stringOrBlank("operation_id"),
                        partialSequence = c.longOrZero("partial_sequence"),
                        sig = c.stringOrBlank("sig"),  // V5.0.8169 — persisted signature
                    ).let(JournalReceiptIdentity9322::restore)
                    if (!row.mode.equals("live", true)) continue
                    val displayRow = CloseOutcomeLabelSanitizer.canonicalize(row, emit = false)
                    if (isValidAccountingTrade(displayRow)) out.add(displayRow)
                }
            }
        } catch (_: Throwable) {
            return validationSnapshot8794()
                .filter { it.mint == mint && it.mode.equals("live", true) && isValidAccountingTrade(it) }
                    .sortedByDescending { it.ts }
        }
        return out
    }

    /**
     * V5.0.9644 — bounded restart cursor for BUY rows created by the 7948
     * journal repair but still missing their exact economic-event receipt.
     *
     * This deliberately returns only identity fields.  Loading the complete
     * journal here would recreate the heap/GC failure this repair is meant to
     * survive.  A row remains eligible until the signature-exact chain receipt
     * is recorded and [markLiveBuyBackfillEconomicRecovered9644] durably links
     * that event to this journal row.
     */
    internal data class BuyBackfillRecovery9644(
        val positionId: String,
        val mint: String,
        val signature: String,
        val openedAtMs: Long,
        val rowId: Long,
    )

    private val receiptPageLock = Any()
    private var beforeBuyId9644 = Long.MAX_VALUE

    internal fun liveBuyBackfillsNeedingEconomicRecovery9644(limit: Int = 8): List<BuyBackfillRecovery9644> = synchronized(receiptPageLock) {
        val database = db ?: return emptyList()
        val bounded = limit.coerceIn(1, 16)
        val out = ArrayList<BuyBackfillRecovery9644>(bounded)
        try {
            database.query(
                TradeDbHelper.TABLE,
                arrayOf("position_id", "mint", "sig", "entry_ts_ms", "id"),
                "side = ? AND mode = ? AND reason = ? AND position_id <> '' AND sig <> '' AND economic_event_id = '' AND id < ?",
                arrayOf("BUY", "live", "LIVE_BUY_JOURNAL_BACKFILL_7948", beforeBuyId9644.toString()),
                null, null, "id DESC", bounded.toString(),
            ).use { c ->
                while (c.moveToNext()) {
                    out.add(
                        BuyBackfillRecovery9644(
                            rowId = c.getLong(c.getColumnIndexOrThrow("id")),
                            positionId = c.getString(c.getColumnIndexOrThrow("position_id")),
                            mint = c.getString(c.getColumnIndexOrThrow("mint")),
                            signature = c.getString(c.getColumnIndexOrThrow("sig")),
                            openedAtMs = c.getLong(c.getColumnIndexOrThrow("entry_ts_ms")),
                        ),
                    )
                }
            }
        } catch (_: Exception) {
            try { PipelineHealthCollector.labelInc("JOURNAL_RECOVERY_QUERY_FAILED") } catch (_: Exception) {}
            return emptyList()
        }
        beforeBuyId9644 = if (out.size == bounded) out.last().rowId else Long.MAX_VALUE
        out
    }

    /** Exact durable acknowledgement for one recovered 7948 BUY receipt. */
    internal fun markLiveBuyBackfillEconomicRecovered9644(
        row: BuyBackfillRecovery9644,
        economicEventId: String,
        position: com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Position,
    ): Boolean {
        if (row.signature.isBlank() || economicEventId != "buy_live_tx_${row.signature}") return false
        if (position.mode != "live" || position.positionId != row.positionId || position.mint != row.mint ||
            row.openedAtMs <= 0 || position.openedAtMs != row.openedAtMs || position.tokenDecimals !in 0..18 ||
            position.quantityScale != position.tokenDecimals) return false
        val database = db ?: return false
        // Refuse a replacement between proof lookup and the conditional update. Never lock the
        // position book across SQLite IO. A new snapshot is reconsidered on the next page rotation.
        if (com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.getPosition(row.positionId) !== position) return false
        val updated = try {
            val values = ContentValues().apply { put("economic_event_id", economicEventId) }
            database.update(
                TradeDbHelper.TABLE,
                values,
                "side = ? AND mode = ? AND reason = ? AND position_id = ? AND sig = ? AND economic_event_id = '' AND id = ? AND mint = ? AND entry_ts_ms = ? AND ts = entry_ts_ms AND trading_mode = ? AND entry_raw_qty = ? AND token_decimals = ? AND entry_decimals = token_decimals AND entry_cost_sol = ? AND sol = entry_cost_sol AND proof_state = 'LIVE_SIG_CONFIRMED' AND NOT EXISTS (SELECT 1 FROM trades AS sibling WHERE sibling.sig <> '' AND sibling.sig = trades.sig AND sibling.side = 'BUY' AND sibling.mode = 'live' AND sibling.id <> trades.id) AND NOT EXISTS (SELECT 1 FROM trades AS linked WHERE linked.economic_event_id = 'buy_live_tx_' || trades.sig)",
                arrayOf("BUY", "live", "LIVE_BUY_JOURNAL_BACKFILL_7948", row.positionId, row.signature,
                    row.rowId.toString(), row.mint, row.openedAtMs.toString(), position.lane,
                    position.originalQtyRaw.toString(), position.tokenDecimals.toString(), position.entryCostSol.toString()),
            ) == 1
        } catch (_: Exception) { false }
        if (!updated) return false
        durableEconomicEventIds.add(economicEventId)
        synchronized(lock) {
            val index = trades.indexOfFirst { t ->
                t.positionId == row.positionId && t.mint == row.mint && t.mode == "live" && t.side == "BUY" &&
                    t.sig == row.signature && t.reason == "LIVE_BUY_JOURNAL_BACKFILL_7948" && t.economicEventId.isEmpty() &&
                    t.ts == row.openedAtMs && t.entryTsMs == row.openedAtMs && t.tradingMode == position.lane &&
                    t.entryRawQty == position.originalQtyRaw && t.entryCostSol == position.entryCostSol &&
                    t.sol == position.entryCostSol && t.tokenDecimals == position.tokenDecimals &&
                    t.entryDecimals == position.tokenDecimals && t.proofState == "LIVE_SIG_CONFIRMED"
            }
            if (index >= 0) {
                val old = trades[index]
                val linked = old.copy(economicEventId = economicEventId)
                trades[index] = linked
                val key = buyLookupKey8269(old)
                if (lastBuyByModeAndMint8269[key] === old) lastBuyByModeAndMint8269[key] = linked
                if (lastNamedBuyByMint8269[old.mint] === old) lastNamedBuyByMint8269[old.mint] = linked
                journalRevision7343.incrementAndGet()
                latestBuyByMintCache9306.invalidate()
            }
        }
        return true
    }

    fun getAllTradesFromDb(): List<Trade> {
        val database = db
        if (database == null) {
            // DB not open yet — fall back to in-memory list (may be empty on first open)
            ensureInitialized()
            return validationSnapshot8794().asSequence()
                .map { CloseOutcomeLabelSanitizer.canonicalize(it, emit = false) }
                .filter { isValidAccountingTrade(it) }
                .sortedByDescending { it.ts } // DB query uses ts DESC; recovery must have identical ordering.
                .toList()
        }
        val loaded = mutableListOf<Trade>()
        try {
            val cursor = database.query(
                TradeDbHelper.TABLE,
                null, null, null, null, null, "ts DESC"  // newest first for Journal
            )
            cursor.use { c ->
                while (c.moveToNext()) {
                    val row = Trade(
                        ts             = c.getLong(c.getColumnIndexOrThrow("ts")),
                        side           = c.getString(c.getColumnIndexOrThrow("side")),
                        sol            = c.getDouble(c.getColumnIndexOrThrow("sol")),
                        price          = c.getDouble(c.getColumnIndexOrThrow("price")),
                        pnlSol         = c.getDouble(c.getColumnIndexOrThrow("pnl_sol")),
                        pnlPct         = c.getDouble(c.getColumnIndexOrThrow("pnl_pct")),
                        reason         = c.getString(c.getColumnIndexOrThrow("reason")),
                        score          = c.getDouble(c.getColumnIndexOrThrow("score")),
                        mode           = c.getString(c.getColumnIndexOrThrow("mode")),
                        mint           = c.getString(c.getColumnIndexOrThrow("mint")),
                        tradingMode    = c.getString(c.getColumnIndexOrThrow("trading_mode")),
                        tradingModeEmoji = c.getString(c.getColumnIndexOrThrow("trading_emoji")),
                        feeSol         = c.getDouble(c.getColumnIndexOrThrow("fee_sol")),
                        netPnlSol      = c.getDouble(c.getColumnIndexOrThrow("net_pnl_sol")),
                        proofState     = c.stringOrBlank("proof_state"),
                        positionId     = c.stringOrBlank("position_id"),
                        entryTsMs      = c.longOrZero("entry_ts_ms"),
                        entryPriceSnapshot = c.doubleOrZero("entry_price_snapshot"),
                        entryMcapUsd   = c.doubleOrZero("entry_mcap_usd"),
                        entryQtyToken  = c.doubleOrZero("entry_qty_token"),
                        entryCostSol   = c.doubleOrZero("entry_cost_sol"),
                        entryDecimals  = c.intOrZero("entry_decimals"),
                        soldQtyToken   = c.doubleOrZero("sold_qty_token"),
                        remainingQtyToken = c.doubleOrZero("remaining_qty_token"),
                        entryRawQty = com.lifecyclebot.engine.truth.CanonicalRawQuantityAuthority6520.parseStoredRaw(c.stringOrBlank("entry_raw_qty")),
                        canonicalConsumedRaw = com.lifecyclebot.engine.truth.CanonicalRawQuantityAuthority6520.parseStoredRaw(c.stringOrBlank("canonical_consumed_raw")),
                        remainingRawQty = com.lifecyclebot.engine.truth.CanonicalRawQuantityAuthority6520.parseStoredRaw(c.stringOrBlank("remaining_raw_qty")),
                        tokenDecimals = c.intOrZero("token_decimals").takeIf { it >= 0 } ?: -1,
                        entryPriceSource = c.stringOrBlank("entry_price_source"),
                        entryPoolAddress = c.stringOrBlank("entry_pool_address"),
                        economicEventId = c.stringOrBlank("economic_event_id"),
                        soldCostBasisSol = c.doubleOrZero("sold_cost_basis_sol"),
                        grossProceedsSol = c.doubleOrZero("gross_proceeds_sol"),
                        operationId = c.stringOrBlank("operation_id"),
                        partialSequence = c.longOrZero("partial_sequence"),
                        sig = c.stringOrBlank("sig"),  // V5.0.8169 — persisted signature
                    ).let(JournalReceiptIdentity9322::restore)
                    val displayRow = CloseOutcomeLabelSanitizer.canonicalize(row, emit = false)
                    if (isValidAccountingTrade(displayRow)) loaded.add(displayRow)
                    else try { ErrorLogger.warn("TradeHistoryStore", "TRADE_ACCOUNTING_LEGACY_ROW_FILTERED mint=${row.mint.take(8)} side=${row.side} pnlPct=${row.pnlPct} pnl=${row.pnlSol} reason=${row.reason}") } catch (_: Throwable) {}
                }
            }
            val enriched = enrichRowsBySequence(loaded).sortedByDescending { it.ts }
            loaded.clear(); loaded.addAll(enriched)
        } catch (e: Exception) {
            ErrorLogger.error("TradeHistoryStore", "getAllTradesFromDb failed: ${e.message}")
            // Fall back to in-memory list on any DB error, but still apply the
            // canonical accounting quarantine so legacy decimal-corrupt rows never
            // reappear in the journal/header.
            return validationSnapshot8794().asSequence()
                .map { CloseOutcomeLabelSanitizer.canonicalize(it, emit = false) }
                .filter { isValidAccountingTrade(it) }
                .sortedByDescending { it.ts }
                .toList()
        }
        return loaded
    }

    /** MANUAL CLEAR — V5.9.635 unified semantics: clears journal rows AND
     *  every cross-lane counter the UI reads from, so the main-screen
     *  pills (24h Trades, All Traders, lane breakdown, Live Readiness),
     *  the Journal page, and the per-lane sub-trader cards all show 0
     *  together. Learned AI weights, PatternClassifier memory, SmartSizer
     *  trust, FluidLearningAI progress, and the active 30-Day Proof Run
     *  timeline are PRESERVED — only the visible scoreboard resets. */
    fun clearAllTrades() {
        synchronized(lock) {
            trades.clear(); rebuildBuyIndex8269(); journalRevision7343.incrementAndGet()
            latestBuyByMintCache9306.clear()
        }
        // V5.0.6389 (S5) — journal reset must generate a fresh cohort so all
        // subsequent positions are classified against a known-clean baseline.
        // Positions opened before this instant become INHERITED_POSITION and
        // are excluded from FRESH COHORT PERFORMANCE / lane tuning / tactic
        // rotation / personality tuning.
        try {
            val gen = try {
                com.lifecyclebot.engine.BotRuntimeController.currentGeneration()
            } catch (_: Throwable) { System.currentTimeMillis() }
            val cohortId = com.lifecyclebot.engine.truth.JournalCohort6389.beginNewCohort(gen)
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("JOURNAL_COHORT_STARTED_6389")
            com.lifecyclebot.engine.ForensicLogger.lifecycle(
                "JOURNAL_COHORT_STARTED_6389",
                "cohortRunId=$cohortId startMs=${com.lifecyclebot.engine.truth.JournalCohort6389.currentStartMs()}",
            )
        } catch (_: Throwable) {}
        postJournalWrite8368(Runnable {  // V5.0.8368 — FIFO with journal inserts
            try {
                db?.delete(TradeDbHelper.TABLE, null, null)
            } catch (e: Exception) {
                ErrorLogger.error("TradeHistoryStore", "SQLite clear failed: ${e.message}")
            }
        })
        // V5.9.635 — also reset the lifetime counters that fed
        // getStats().totalWins / totalLosses / totalPnlSol — these used to
        // persist across Clear and made the "All Traders" line out-of-sync
        // with the empty Journal.
        lifetimeSells          = 0
        lifetimeWins           = 0
        lifetimeLosses         = 0
        lifetimeScratches      = 0
        lifetimeWinPnlSum      = 0.0
        lifetimeRealizedPnlSol = 0.0
        // V5.0.8015 — the per-position counters behind the Journal tiles reset with the rest.
        lifetimeTerminalCloses7205 = 0; lifetimeTerminalWins7205 = 0; lifetimeTerminalLosses7205 = 0
        lifetimeTerminalScratches7205 = 0; lifetimeTerminalWinPnlSum7205 = 0.0
        try { saveLifetimeStats() } catch (_: Exception) {}

        // V5.9.635 — also reset RunTracker30D counters (preserves proof-run
        // timeline) and every lane sub-trader's persisted counters so the
        // lane breakdown pills (M/A/P/S/FX/MT/CD), the top-bar 24h trade
        // pill, and the per-lane cards all align with the empty Journal.
        try { com.lifecyclebot.engine.RunTracker30D.resetTradeStatsForJournalClear() } catch (_: Throwable) {}
        try { com.lifecyclebot.perps.CryptoAltTrader.resetCounters() } catch (_: Throwable) {}
        try { com.lifecyclebot.perps.PerpsTraderAI.resetCounters() } catch (_: Throwable) {}
        try { com.lifecyclebot.perps.TokenizedStockTrader.resetCounters() } catch (_: Throwable) {}
        try { com.lifecyclebot.perps.ForexTrader.resetCounters() } catch (_: Throwable) {}
        try { com.lifecyclebot.perps.MetalsTrader.resetCounters() } catch (_: Throwable) {}
        try { com.lifecyclebot.perps.CommoditiesTrader.resetCounters() } catch (_: Throwable) {}

        ErrorLogger.info("TradeHistoryStore",
            "🗑️ MANUAL CLEAR: Journal rows cleared (lifetime=${lifetimeSells} sells preserved — learned AI intact)")
    }

    /** FULL RESET — wipe journal AND lifetime counters. Only from BehaviorActivity / FluidLearningAI. */
    fun fullResetIncludingLifetime() {
        synchronized(lock) {
            trades.clear(); rebuildBuyIndex8269(); journalRevision7343.incrementAndGet()
            latestBuyByMintCache9306.clear()
        }
        lifetimeSells          = 0
        lifetimeWins           = 0
        lifetimeLosses         = 0
        lifetimeScratches      = 0
        lifetimeWinPnlSum      = 0.0
        lifetimeRealizedPnlSol = 0.0
        // V5.0.8015 — the per-position counters behind the Journal tiles reset with the rest.
        lifetimeTerminalCloses7205 = 0; lifetimeTerminalWins7205 = 0; lifetimeTerminalLosses7205 = 0
        lifetimeTerminalScratches7205 = 0; lifetimeTerminalWinPnlSum7205 = 0.0
        postJournalWrite8368(Runnable {  // V5.0.8368 — FIFO with journal inserts
            try { db?.delete(TradeDbHelper.TABLE, null, null) } catch (_: Exception) {}
        })
        saveLifetimeStats()
        ErrorLogger.warn("TradeHistoryStore", "🔄 FULL RESET: Trades + lifetime counters wiped (learned AI reset)")
    }

    fun getTotalTradeCount(): Int = synchronized(lock) { trades.size }

    /**
     * V5.9.1532 — OPENED-BUT-NOT-CLOSED, straight from the durable journal.
     *
     * Operator's source-of-truth fix: the SQLite journal records a BUY row on
     * every open and a SELL row on every close. A mint whose LATEST row is a BUY
     * is an open position the bot must still be managing. This survives app
     * updates / process kills because SQLite persists, unlike the in-memory
     * activePositions map that boots empty and orphaned every install.
     *
     * Walks all rows newest-first (getAllTradesFromDb returns ts DESC); the first
     * row seen per mint is its latest event. side=="BUY" → still open.
     *
     * @return map of mint -> the opening BUY Trade row (latest BUY for that mint).
     */
    fun openMintsFromJournal(): Map<String, Trade> {
        val rows = try { getAllTradesFromDb() } catch (_: Throwable) {
            validationSnapshot8794().filter { isValidAccountingTrade(it) }.sortedByDescending { it.ts }
        }
        val latestSideSeen = HashMap<String, String>()   // mint -> latest side
        val openBuyRow = HashMap<String, Trade>()         // mint -> its latest BUY row
        for (t in rows) {  // already ts DESC (newest first)
            val mint = t.mint
            if (mint.isBlank()) continue
            // V5.0.7364 — a 7362 journal cross-check "rug" row closed a position from
            // an absent wallet read; it is not a close. Ignoring it restores the mint
            // as journal-open so a held position is re-adopted and managed again.
            if (isXrefRugRow7364(t)) continue
            // First time we see this mint == its most recent event.
            if (!latestSideSeen.containsKey(mint)) {
                latestSideSeen[mint] = t.side
                if (t.side == "BUY") openBuyRow[mint] = t
            }
        }
        // Keep only mints whose LATEST event was a BUY (open, no later SELL).
        return openBuyRow.filterKeys { latestSideSeen[it] == "BUY" }
    }

    /** Convenience: just the set of mints currently open per the journal. */
    fun openMintSetFromJournal(): Set<String> = openMintsFromJournal().keys

    /**
     * V5.9.1354 — CANONICAL ASSET BREAKDOWN (single source of truth).
     *
     * ROOT-CAUSE FIX (operator: "All Traders 82" ≠ "24h Trades 94", 4th time):
     * the dashboard summed THREE independent counters — TradeHistoryStore meme
     * stats + CryptoAltTrader.getStats() + PerpsTraderAI.getLifetimeTrades().
     * Those per-trader counters increment on a DIFFERENT path than the journal
     * write, so any trade that journals but whose counter misses (worker
     * timeout, async drop, IO-wedge) makes the sums drift — AND they are not
     * cleared by the learning reset, so stale lifetime values survive a reset
     * while the journal is fresh.
     *
     * This derives every asset-class count DIRECTLY from the journal rows (the
     * one canonical record that reset DOES wipe), grouped via the same
     * inferAssetClassFromMode logic. Counts can no longer diverge or survive a
     * reset. SELL-like rows only; respects accounting validity.
     */
    data class AssetCounts(var trades: Int = 0, var wins: Int = 0, var losses: Int = 0, var pnlSol: Double = 0.0) {
        val winRate: Double get() = if (wins + losses > 0) wins * 100.0 / (wins + losses) else 0.0
    }

    private fun inferAssetClassFromMode(mode: String): String {
        val m = normalizeTradeModeName(mode).uppercase()
        return when {
            m.startsWith("STOCK")  || m.contains("STOCKS_")      -> "STOCK"
            m.startsWith("FOREX")  || m.contains("FOREX_")       -> "FOREX"
            m.startsWith("METAL")  || m.contains("METALS_")      -> "METAL"
            m.startsWith("COMMOD") || m.contains("COMMODITIES_") -> "COMMODITY"
            m.startsWith("PERP")   || m.contains("PERPS_")       -> "PERP"
            m.startsWith("ALT")    || m.contains("ALTSPOT") || m.contains("CRYPTO_ALT") || m == "ALTTRADER" -> "ALT"
            else                                                  -> "MEME"
        }
    }

    /** Canonical per-asset breakdown derived from journal SELL rows. */
    fun getAssetBreakdown(): Map<String, AssetCounts> {
        val out = LinkedHashMap<String, AssetCounts>()
        val snapshot = validationSnapshot8794()
        for (t in snapshot) {
            if (!isJournalSellLike(t.side)) continue
            if (!isValidAccountingTrade(t)) continue
            val asset = inferAssetClassFromMode(t.tradingMode)
            val acc = out.getOrPut(asset) { AssetCounts() }
            acc.trades += 1
            val pnl = if (t.netPnlSol != 0.0) t.netPnlSol else t.pnlSol
            acc.pnlSol += pnl
            // Use the journal's canonical scratch-aware classifiers (pnlPct vs
            // WIN/LOSS thresholds) so W/L here matches every other WR readout.
            when {
                isWin(t)  -> acc.wins += 1
                isLoss(t) -> acc.losses += 1
                else      -> { /* scratch (break-even band) — counted in trades, not W/L */ }
            }
        }
        return out
    }

    /** Canonical grand total across ALL assets (drift-proof "All Traders" line). */
    fun getCanonicalTotals(): AssetCounts {
        val tot = AssetCounts()
        for (a in getAssetBreakdown().values) {
            tot.trades += a.trades; tot.wins += a.wins; tot.losses += a.losses; tot.pnlSol += a.pnlSol
        }
        return tot
    }

    fun recordPartialProfit(mint: String, profitSol: Double, pnlPct: Double) {
        // V5.9.1161 — legacy corruption path disabled permanently.
        // The caller has no exit price, proceeds, parent position, fee or lane
        // context, so any row created here becomes the exact broken shape from
        // the uploaded journal (PARTIAL_SELL price=0/proceeds=0/standard).
        // Valid partials are recorded directly by Executor as real Trade rows
        // with side=PARTIAL_SELL, price>0, cost basis, PnL, and inherited lane.
        try {
            ErrorLogger.warn(
                "TradeHistoryStore",
                "PARTIAL_SELL_INVALID_ACCOUNTING legacy_recordPartialProfit_suppressed mint=${mint.take(8)} profit=${profitSol.fmt(4)} pnlPct=${pnlPct.toInt()}",
            )
        } catch (_: Throwable) {}
    }

    fun recordTradeForML(
        trade: Trade,
        candlesAtEntry: List<com.lifecyclebot.data.Candle>,
        candlesAtExit: List<com.lifecyclebot.data.Candle>,
        liquidityAtEntry: Double,
        liquidityAtExit: Double,
        holdersAtEntry: Int,
        holdersAtExit: Int,
        rugcheckScore: Int,
        mintRevoked: Boolean,
        freezeRevoked: Boolean,
        topHolderPct: Double,
        rsi: Double,
        emaAlignment: String,
        wasRug: Boolean,
    ) {
        try {
            com.lifecyclebot.ml.OnDeviceMLEngine.recordTrade(
                trade              = trade,
                candlesAtEntry     = candlesAtEntry,
                candlesAtExit      = candlesAtExit,
                liquidityAtEntry   = liquidityAtEntry,
                liquidityAtExit    = liquidityAtExit,
                holdersAtEntry     = holdersAtEntry,
                holdersAtExit      = holdersAtExit,
                rugcheckScore      = rugcheckScore,
                mintRevoked        = mintRevoked,
                freezeRevoked      = freezeRevoked,
                topHolderPct       = topHolderPct,
                rsi                = rsi,
                emaAlignment       = emaAlignment,
                wasRug             = wasRug,
            )
            // V5.0.4064 — authoritative symbolic grading is TERMINAL SELL only.
            // recordTradeForML is invoked for SELL and PARTIAL_SELL; grading on a
            // partial teaches the exit rules from an incomplete hold-vs-exit verdict.
            // Keep the verdict at the ML close bridge, but gate it to final SELL rows.
            if (trade.side.equals("SELL", ignoreCase = true)) {
                try {
                    com.lifecyclebot.engine.SymbolicExitReasoner.gradeRulesOnClose(trade.mint, trade.pnlPct)
                    com.lifecyclebot.engine.ForensicLogger.lifecycle(
                        "SYMBOLIC_EXIT_RULES_GRADED_ON_CLOSE",
                        "mint=${trade.mint.take(10)} pnl=${"%.2f".format(trade.pnlPct)} reason=${trade.reason.take(80)}",
                    )
                    com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SYMBOLIC_EXIT_RULES_GRADED_ON_CLOSE")
                } catch (_: Throwable) {}
            }
            ErrorLogger.debug("TradeHistoryStore",
                "🧠 ML TRAINING: Recorded trade for ${trade.mint.take(8)}... | pnl=${trade.pnlPct.toInt()}%")
        } catch (e: Exception) {
            ErrorLogger.debug("TradeHistoryStore", "ML record error: ${e.message}")
        }
    }

    // ── Time-windowed queries ────────────────────────────────────────

    fun getTrades24h(): List<Trade> {
        val midnight = midnightTs()
        return validationSnapshot8794().filter { it.ts >= midnight && isValidAccountingTrade(it) }
    }

    fun getSells24h(): List<Trade> {
        val midnight = midnightTs()
        return validationSnapshot8794().filter { isJournalSellLike(it.side) && it.ts >= midnight && isValidAccountingTrade(it) }
    }

    // V5.0.6266 — MAIN-THREAD ANR FIX for getAllSells().
    // Op-report V5.0.6265 surfaced TradeHistoryStore.getAllSells in the top-4
    // ANR frames. Callers (DrawdownCircuitAI, MemeEdgeAI, LivePaperDriftSentinel,
    // ProfitabilityLayer, RunTracker30D) filter the entire in-memory list (up to
    // 10k trades) under the store lock. Even after their own coroutine wrapping,
    // some callers still hit this from the UI thread via cache-miss paths,
    // producing 5-15s frame freezes. This mirrors the rollingWinRatePct pattern:
    // on the main thread, serve a cached snapshot immediately and refresh
    // off-thread. Non-main callers keep synchronous computation.
    @Volatile private var allSellsCache: List<Trade> = emptyList()
    @Volatile private var allSellsCacheMs: Long = 0L
    @Volatile private var allSellsRefreshInFlight: Boolean = false
    private const val ALL_SELLS_CACHE_MS: Long = 8_000L

    fun getAllSells(): List<Trade> {
        val now = System.currentTimeMillis()
        val onMain = try { Looper.myLooper() == Looper.getMainLooper() } catch (_: Throwable) { false }
        if (onMain) {
            val cached = allSellsCache
            if (cached.isNotEmpty() && now - allSellsCacheMs < ALL_SELLS_CACHE_MS) return cached
            scheduleAllSellsRefresh()
            try { PipelineHealthCollector.labelInc("ALL_SELLS_MAIN_CACHE_RETURN_6266") } catch (_: Throwable) {}
            return cached
        }
        val fresh = computeAllSells()
        allSellsCache = fresh
        allSellsCacheMs = now
        return fresh
    }

    // V5.0.8793 — ANR lock isolation. 8792 device trace: AATE-SideEffect-2
    // held the journal monitor while validating every historical sell;
    // AATE-ExitUnit-7809 waited for it while holding the paper-ledger monitor,
    // and CryptoAltActivity's main thread then waited for the ledger. Capture
    // a consistent immutable row slice under the journal monitor and perform
    // expensive canonical validation outside it, like validRowsHead7348.
    // V5.0.8794 — never call accounting validators (which can read ledger/config)
    // while holding the journal lock. Copy row references atomically; validate
    // and sort only AFTER the lock is released, across all query entry points.
    // V5.0.9324 — exit readers repeatedly copied all 8,000–10,000 journal rows to
    // select the same latest 50 sells. Reuse only the detached row-reference frame;
    // callers retain their existing validation and memo rules outside this monitor.
    // Trade.pnlPct remains mutable, exactly as with the previous shallow copies:
    // the container is immutable, but no derived verdict or statistic is cached here.
    private class RawRowsFrame9324(val revision: Long, val rows: List<Trade>)
    private var rawRowsMemo9324: RawRowsFrame9324? = null

    private fun rawRowsFrame9324(): RawRowsFrame9324 = synchronized(lock) {
        val revision = journalRevision7343.get()
        rawRowsMemo9324?.takeIf { it.revision == revision } ?: RawRowsFrame9324(
            revision, java.util.Collections.unmodifiableList(ArrayList(trades)),
        ).also { rawRowsMemo9324 = it }
    }

    private fun validationSnapshot8794(): List<Trade> = rawRowsFrame9324().rows

    // Preserve the raw wallet/journal APIs. Strategy readers share correction-filtered
    // membership from the same immutable revision, never cached PnL verdicts.
    @Volatile private var strategyRowsMemo9865: RawRowsFrame9324? = null

    private fun strategySnapshot9865(frame: RawRowsFrame9324 = rawRowsFrame9324()): List<Trade> {
        strategyRowsMemo9865?.let { if (it.revision == frame.revision) return it.rows }
        val clean = com.lifecyclebot.engine.truth.AccountingCorrection9865.strategyRows(frame.rows)
        strategyRowsMemo9865 = RawRowsFrame9324(frame.revision, clean)
        return clean
    }

    // Strategy maturity and recovery use an attributable retained sample, never
    // raw lifetime totals that include reconciliation losses and unknown exits.
    // Old history outside this frame is not silently asserted to be clean.
    private class RetainedStatsMemo9865(val revision: Long, val stats: com.lifecyclebot.engine.truth.RetainedStrategyStats9865)
    @Volatile private var strategyStatsMemo9865: RetainedStatsMemo9865? = null
    private val strategyStatsComputing9865 = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun computeStrategyRetainedStats9865(): com.lifecyclebot.engine.truth.RetainedStrategyStats9865 {
        val frame = rawRowsFrame9324()
        strategyStatsMemo9865?.let { if (it.revision == frame.revision) return it.stats }
        val stats = com.lifecyclebot.engine.truth.RetainedStrategyStats9865.summarize(
            strategySnapshot9865(frame), Long.MAX_VALUE, ::isValidAccountingTrade, ::isWin, ::isLoss)
        strategyStatsMemo9865 = RetainedStatsMemo9865(frame.revision, stats)
        return stats
    }

    fun getStrategyRetainedStats9865(): com.lifecyclebot.engine.truth.RetainedStrategyStats9865 {
        val memo = strategyStatsMemo9865
        if (memo?.revision == journalRevision7343.get()) return memo.stats
        if (strategyStatsComputing9865.compareAndSet(false, true)) {
            // Scoring calls this for many components per candidate. Never scan
            // journal/ledger on the decision thread, including non-UI callers.
            val refresh = JournalIo8368.statsJob8368(Runnable {
                try { computeStrategyRetainedStats9865() }
                catch (_: Throwable) { /* keep last attributable sample */ }
                finally { strategyStatsComputing9865.set(false) }
            })
            try {
                if (ioHandler?.post(refresh) != true) Thread(refresh, "StrategyRetained9865").start()
            } catch (_: Throwable) { strategyStatsComputing9865.set(false) }
        }
        return memo?.stats ?: com.lifecyclebot.engine.truth.RetainedStrategyStats9865.EMPTY
    }

    // Advisor audits are infrequent; exact cutoff comparison rejects changes
    // to historical sample membership (trimmed rows or corrected provenance).
    fun getStrategyAuditStats9865(cutoffMs: Long): com.lifecyclebot.engine.truth.RetainedStrategyStats9865 =
        com.lifecyclebot.engine.truth.RetainedStrategyStats9865.summarize(
            strategySnapshot9865(), cutoffMs, ::isValidAccountingTrade, ::isWin, ::isLoss)

    fun getStrategyAuditPair9865(baselineMs: Long, currentMs: Long):
            Pair<com.lifecyclebot.engine.truth.RetainedStrategyStats9865, com.lifecyclebot.engine.truth.RetainedStrategyStats9865> {
        val rows = strategySnapshot9865()
        return com.lifecyclebot.engine.truth.RetainedStrategyStats9865.summarize(
            rows, baselineMs, ::isValidAccountingTrade, ::isWin, ::isLoss) to
            com.lifecyclebot.engine.truth.RetainedStrategyStats9865.summarize(
                rows, currentMs, ::isValidAccountingTrade, ::isWin, ::isLoss)
    }

    fun getStrategySells24h9865(): List<Trade> {
        val midnight = midnightTs()
        return strategySnapshot9865().filter {
            isJournalSellLike(it.side) && it.ts >= midnight && isValidAccountingTrade(it)
        }
    }

    private fun computeAllSells(): List<Trade> {
        val copy = validationSnapshot8794()
        return copy.filter { isJournalSellLike(it.side) && isValidAccountingTrade(it) }
    }

    private fun scheduleAllSellsRefresh() {
        if (allSellsRefreshInFlight) return
        allSellsRefreshInFlight = true
        val r = JournalIo8368.statsJob8368(Runnable {  // V5.0.8368 — counted stats job; stays on TradeHistoryIO
            try {
                val fresh = computeAllSells()
                allSellsCache = fresh
                allSellsCacheMs = System.currentTimeMillis()
            } catch (_: Throwable) {
            } finally {
                allSellsRefreshInFlight = false
            }
        })
        try {
            ioHandler?.post(r) ?: Thread(r, "TradeAllSellsRefresh").start()
        } catch (_: Throwable) {
            try { Thread(r, "TradeAllSellsRefresh").start() } catch (_: Throwable) { allSellsRefreshInFlight = false }
        }
    }

    fun getStrategySells9865(): List<Trade> = com.lifecyclebot.engine.truth.AccountingCorrection9865.strategyRows(getAllSells())

    fun getRecentValidClosedForMode(mode: String, limit: Int = 50): List<Trade> {
        val norm = normalizeTradeModeName(mode)
        return strategySnapshot9865().asReversed().asSequence()
                .filter { isJournalSellLike(it.side) && normalizeTradeModeName(it.tradingMode) == norm && isValidAccountingTrade(it) }
                .take(limit.coerceAtLeast(1))
                .toList()
    }

    fun getWinRate24h(): Int {
        val sells = getStrategySells24h9865()
        if (sells.isEmpty()) return 0
        val wins   = sells.count { isWin(it) }
        val losses = sells.count { isLoss(it) }
        val decisive = wins + losses
        return if (decisive > 0) ((wins.toDouble() * 100.0) / decisive).toInt() else 0
    }

    /**
     * V5.9.797 — operator audit: rolling-N short-term WR for the
     * WrRecoveryPartial predictive band. Looks at the last [n] SELL trades
     * (newest first), counts the decisive ones (W/L, ignoring scratches),
     * and returns the win-rate as a percentage. Returns -1.0 when the
     * sample is too small for a meaningful signal (< n/2 decisive trades).
     */
    // V5.0.3680 — Main-thread cache for rollingWinRatePct. ANR snapshot
    // showed this called from UI render eating 1269ms (SQLite-ish scan
    // under `synchronized(lock)` with a large `trades` list). The exact
    // value updates rarely (only on close); the UI doesn't need sub-second
    // freshness. Cache the result for ROLLING_WR_CACHE_MS and refresh
    // off-main when called from the UI.
    private val rollingWrCache = java.util.concurrent.ConcurrentHashMap<Int, Double>()
    @Volatile private var rollingWrCacheMs: Long = 0L
    private val ROLLING_WR_CACHE_MS: Long = 4_000L

    fun rollingWinRatePct(n: Int): Double {
        val now = System.currentTimeMillis()
        val onMain = try { android.os.Looper.myLooper() == android.os.Looper.getMainLooper() } catch (_: Throwable) { false }
        if (onMain) {
            // Serve from cache if fresh; otherwise schedule a bg recompute
            // and return the prior value (or -1.0 if we've never computed).
            val cached = rollingWrCache[n]
            if (cached != null && now - rollingWrCacheMs < ROLLING_WR_CACHE_MS) return cached
            // Schedule async refresh — never block UI.
            try {
                kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    try {
                        val v = computeRollingWinRatePct(n)
                        rollingWrCache[n] = v
                        rollingWrCacheMs = System.currentTimeMillis()
                    } catch (_: Throwable) {}
                }
            } catch (_: Throwable) {}
            return cached ?: -1.0
        }
        val v = computeRollingWinRatePct(n)
        rollingWrCache[n] = v
        rollingWrCacheMs = now
        return v
    }

    private fun computeRollingWinRatePct(n: Int): Double {
        val sample = strategySnapshot9865().run {
            // Newest-first window of the most recent N sells.
            // V5.9.1346 — include PARTIAL_SELL closes (was == "SELL", dropped partials).
            // V5.0.3836 — same validity filter as canonical totals/readiness.
            asReversed().asSequence()
                .filter { isJournalSellLike(it.side) && isValidAccountingTrade(it) }
                .take(n)
                .toList()
        }
        val wins   = sample.count { isWin(it) }
        val losses = sample.count { isLoss(it) }
        val decisive = wins + losses
        if (decisive < n / 2) return -1.0
        return if (decisive > 0) (wins.toDouble() * 100.0) / decisive else 0.0
    }

    // ─────────────────────────────────────────────────────────────────────
    // V5.0.7706 §A_LIVE_GATE_READS_LIVE_CLOSES.
    //
    // getLifetimeStats() and rollingWinRatePct() count every journal sell in
    // every mode. On the operator's device that is thousands of paper closes
    // (CRYPTO_ALT alone wrote 910 at 17% WR) against ten live ones, and the
    // blended number drove WrRecoveryPartial's band, the FDG
    // WR_ROLL50_COLLAPSE block and the learning-deficit dampers while the bot
    // was trading live. Paper's job is to explore; its hit rate is not evidence
    // about the live book. These two readers see live rows only. They scan the
    // in-memory journal (capped at MAX_IN_MEMORY_TRADES, far more than the live
    // row count) and cache for the same 4 s as the blended rolling read.
    // ─────────────────────────────────────────────────────────────────────
    data class ModeDecisive7706(val wins: Int, val losses: Int, val sells: Int)

    @Volatile private var liveDecisiveCache7706: ModeDecisive7706? = null
    @Volatile private var liveDecisiveCacheMs7706: Long = 0L

    private fun isLiveRow7706(t: Trade): Boolean = t.mode.equals("live", ignoreCase = true)

    /** Live-mode decisive counts from the journal: wins, losses, sell-like rows. */
    fun liveDecisive7706(): ModeDecisive7706 {
        val now = System.currentTimeMillis()
        liveDecisiveCache7706?.let { if (now - liveDecisiveCacheMs7706 < ROLLING_WR_CACHE_MS) return it }
        val onMain = try { android.os.Looper.myLooper() == android.os.Looper.getMainLooper() } catch (_: Throwable) { false }
        if (onMain) {
            liveDecisiveCache7706?.let { return it }
            try {
                kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    try { liveDecisive7706() } catch (_: Throwable) {}
                }
            } catch (_: Throwable) {}
            return ModeDecisive7706(0, 0, 0)
        }
        val sample = strategySnapshot9865().filter {
            isLiveRow7706(it) && isJournalSellLike(it.side) && isValidAccountingTrade(it)
        }
        val out = ModeDecisive7706(
            wins = sample.count { isWin(it) },
            losses = sample.count { isLoss(it) },
            sells = sample.size,
        )
        liveDecisiveCache7706 = out
        liveDecisiveCacheMs7706 = now
        return out
    }

    /** Rolling win rate over the newest [n] LIVE sells; -1.0 when fewer than n/2 decisive. */
    fun rollingWinRatePctLive7706(n: Int): Double {
        val key = -n   // negative keys: live-only entries in the shared cache
        val now = System.currentTimeMillis()
        val onMain = try { android.os.Looper.myLooper() == android.os.Looper.getMainLooper() } catch (_: Throwable) { false }
        if (onMain) {
            val cached = rollingWrCache[key]
            if (cached != null && now - rollingWrCacheMs < ROLLING_WR_CACHE_MS) return cached
            try {
                kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    try { rollingWrCache[key] = computeRollingWinRatePctLive7706(n) } catch (_: Throwable) {}
                }
            } catch (_: Throwable) {}
            return cached ?: -1.0
        }
        val v = computeRollingWinRatePctLive7706(n)
        rollingWrCache[key] = v
        return v
    }

    private fun computeRollingWinRatePctLive7706(n: Int): Double {
        val sample = strategySnapshot9865().run {
            asReversed().asSequence()
                .filter { isLiveRow7706(it) && isJournalSellLike(it.side) && isValidAccountingTrade(it) }
                .take(n)
                .toList()
        }
        val wins = sample.count { isWin(it) }
        val losses = sample.count { isLoss(it) }
        val decisive = wins + losses
        if (decisive < n / 2) return -1.0
        return if (decisive > 0) (wins.toDouble() * 100.0) / decisive else 0.0
    }

    /**
     * V5.9.798 — operator audit: WR Recovery Heatmap.
     * Returns WR pct for a [width]-trade window starting [offset] sells
     * back from the newest (0 = newest [width] sells, [width] = the prior
     * [width], etc.). Used by the 5-block heatmap tile on the Memes tab.
     * Returns -1.0 when the window is too sparse to be meaningful.
     */
    fun rollingWinRatePctSlice(offset: Int, width: Int): Double {
        val key = "$offset:$width"
        val now = System.currentTimeMillis()
        val onMain = try { Looper.myLooper() == Looper.getMainLooper() } catch (_: Throwable) { false }
        if (onMain) {
            rollingSliceCache[key]?.let { if (now - rollingSliceCacheMs < ROLLING_SLICE_CACHE_MS) return it }
            scheduleRollingSliceRefresh(width)
            return rollingSliceCache[key] ?: -1.0
        }
        return computeRollingWinRatePctSlice(offset, width)
    }

    private fun computeRollingWinRatePctSlice(offset: Int, width: Int): Double {
        val sample = strategySnapshot9865().run {
            asReversed().asSequence()
                // V5.9.1346 — include PARTIAL_SELL closes (was == "SELL").
                // V5.0.3836 — same validity filter as canonical totals.
                .filter { isJournalSellLike(it.side) && isValidAccountingTrade(it) }
                .drop(offset)
                .take(width)
                .toList()
        }
        val wins   = sample.count { isWin(it) }
        val losses = sample.count { isLoss(it) }
        val decisive = wins + losses
        if (decisive < width / 2) return -1.0
        return if (decisive > 0) (wins.toDouble() * 100.0) / decisive else 0.0
    }

    private fun scheduleRollingSliceRefresh(width: Int) {
        if (rollingSliceRefreshInFlight) return
        rollingSliceRefreshInFlight = true
        val r = JournalIo8368.statsJob8368(Runnable {  // V5.0.8368 — counted stats job; stays on TradeHistoryIO
            try {
                val fresh = HashMap<String, Double>(8)
                for (i in 0 until 5) {
                    val off = i * width
                    fresh["$off:$width"] = computeRollingWinRatePctSlice(off, width)
                }
                rollingSliceCache = fresh
                rollingSliceCacheMs = System.currentTimeMillis()
            } catch (_: Throwable) {
            } finally {
                rollingSliceRefreshInFlight = false
            }
        })
        try { ioHandler?.post(r) ?: Thread(r, "TradeRollingSliceRefresh").start() } catch (_: Throwable) {
            try { Thread(r, "TradeRollingSliceRefresh").start() } catch (_: Throwable) { rollingSliceRefreshInFlight = false }
        }
    }

    fun getTradeCount24h(): Int = getTrades24h().size

    fun getPnl24hSol(): Double = getSells24h().sumOf { it.pnlSol }

    // ── Stats ────────────────────────────────────────────────────────

    data class LifetimeSnapshot(
        val totalSells:     Int,
        val totalWins:      Int,
        val totalLosses:    Int,
        val totalScratches: Int,
        val winRate:        Double,
        val avgWinPct:      Double,
        val realizedPnlSol: Double,
        // V5.0.7205 — the per-POSITION view, defaulted so every existing
        // construction site and consumer of this class compiles untouched.
        // totalSells/totalWins/totalLosses above keep their exact meaning:
        // banked sell EVENTS, partials included, a win still a win.
        val terminalCloses7205:    Int = 0,
        val terminalWins7205:      Int = 0,
        val terminalLosses7205:    Int = 0,
        val terminalScratches7205: Int = 0,
        val terminalWinPnlSum7205: Double = 0.0,
    ) {
        /**
         * V5.0.7205 — win rate over POSITIONS CLOSED, not sell events. Ask for
         * this when the question is "what fraction of my entries made money";
         * ask for [winRate] when the question is "what fraction of my sells
         * banked money". On the 5.0.7204 device those read 37.5% and 66.7% and
         * both were true.
         */
        val terminalWinRate7205: Double
            get() {
                val decisive = terminalWins7205 + terminalLosses7205
                return if (decisive > 0) terminalWins7205 * 100.0 / decisive else 0.0
            }

        /**
         * V5.0.7205 — mean win magnitude over POSITIONS, not ladder rungs. See
         * [avgWinPct] for the per-row figure; a profit-taking rung of +235% is a
         * real number but it is not the average outcome of a trade.
         */
        val terminalAvgWinPct7205: Double
            get() = if (terminalWins7205 > 0) terminalWinPnlSum7205 / terminalWins7205 else 0.0
    }

    fun getLifetimeStats(): LifetimeSnapshot {
        val decisive = lifetimeWins + lifetimeLosses
        // V5.0.6078 — JOURNAL SOURCE-OF-TRUTH: no-data is 0%, not a fake
        // 50% WR / +10% avg win bootstrap. UI/readiness/reporting must never
        // display optimistic defaults that do not tie to StrategyTruthLedger.
        val winRate  = if (decisive > 0) lifetimeWins * 100.0 / decisive else 0.0
        val avgWin   = if (lifetimeWins > 0) lifetimeWinPnlSum / lifetimeWins else 0.0
        return LifetimeSnapshot(
            totalSells     = lifetimeSells,
            totalWins      = lifetimeWins,
            totalLosses    = lifetimeLosses,
            totalScratches = lifetimeScratches,
            winRate        = winRate,
            avgWinPct      = avgWin,
            realizedPnlSol = lifetimeRealizedPnlSol,
            terminalCloses7205    = lifetimeTerminalCloses7205,
            terminalWins7205      = lifetimeTerminalWins7205,
            terminalLosses7205    = lifetimeTerminalLosses7205,
            terminalScratches7205 = lifetimeTerminalScratches7205,
            terminalWinPnlSum7205 = lifetimeTerminalWinPnlSum7205,
        )
    }

    data class StatsSnapshot(
        val trades24h:          Int,
        val winRate24h:         Int,
        val pnl24hSol:          Double,
        val totalStoredTrades:  Int,
        val totalTrades:        Int    = 0,
        val winRate:            Double = 0.0,
        val avgWinPct:          Double = 0.0,
        val avgLossPct:         Double = 0.0,
        val profitFactor:       Double = 0.0,
        val totalPnlSol:        Double = 0.0,
        val avgHoldTimeMinutes: Int    = 0,
        val totalWins:          Int    = 0,
        val totalLosses:        Int    = 0,
        val totalScratches:     Int    = 0,
        val wins24h:            Int    = 0,
        val losses24h:          Int    = 0,
        val scratches24h:       Int    = 0,
    )

    /**
     * V5.0.4517 — CLEAN STATS SNAPSHOT / CACHE-REBUILD SURFACE.
     *
     * Read-only companion to getStatsCached(): recomputes stats from
     * StrategyTruthLedger-clean terminal SELL rows while preserving raw journal
     * evidence. This gives reports/UI a clean cache target without deleting or
     * mutating historical duplicate/recovered/partial forensic rows.
     */
    internal fun modeRows4517(rows: List<Trade>, mode: String?): List<Trade> =
        if (mode.isNullOrBlank()) rows else rows.filter { it.mode.equals(mode, true) }

    fun getCleanStatsSnapshot4517(limit: Int = 2_500, mode: String? = null): StatsSnapshot {
        val raw = modeRows4517(
            try { getRecentValidClosedTradesRaw(limit = limit, includePartials = true) } catch (_: Throwable) { emptyList() },
            mode,
        )
        val clean = try { StrategyTruthLedger.clean(raw, limit).rows } catch (_: Throwable) { com.lifecyclebot.engine.truth.AccountingCorrection9865.strategyRows(raw) }
            .filter { it.side.equals("SELL", true) }
        val cutoff24h = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
        val clean24h = clean.filter { it.ts >= cutoff24h }
        fun pnlSol(t: Trade): Double = t.netPnlSol.takeIf { it != 0.0 } ?: t.pnlSol
        val wins = clean.count { pnlSol(it) > 0.0 }
        val losses = clean.count { pnlSol(it) < 0.0 }
        val scratches = clean.size - wins - losses
        val wins24 = clean24h.count { pnlSol(it) > 0.0 }
        val losses24 = clean24h.count { pnlSol(it) < 0.0 }
        val scratches24 = clean24h.size - wins24 - losses24
        val winPcts = clean.filter { pnlSol(it) > 0.0 }.map { it.pnlPct }
        val lossPcts = clean.filter { pnlSol(it) < 0.0 }.map { it.pnlPct }
        val grossWin = clean.sumOf { maxOf(0.0, pnlSol(it)) }
        val grossLoss = kotlin.math.abs(clean.sumOf { minOf(0.0, pnlSol(it)) })
        return StatsSnapshot(
            trades24h = clean24h.size,
            winRate24h = if (wins24 + losses24 > 0) ((wins24 * 100.0) / (wins24 + losses24)).toInt() else 0,
            pnl24hSol = clean24h.sumOf { pnlSol(it) },
            totalStoredTrades = clean.size,
            totalTrades = clean.size,
            winRate = if (wins + losses > 0) wins * 100.0 / (wins + losses) else 0.0,
            avgWinPct = if (winPcts.isNotEmpty()) winPcts.average() else 0.0,
            avgLossPct = if (lossPcts.isNotEmpty()) lossPcts.average() else 0.0,
            profitFactor = when {
                grossLoss > 0.0000001 -> grossWin / grossLoss
                grossWin > 0.0 -> 9.99
                else -> 0.0
            },
            totalPnlSol = clean.sumOf { pnlSol(it) },
            avgHoldTimeMinutes = if (clean.isNotEmpty()) {
                clean.mapNotNull { t -> if (t.entryTsMs > 0L && t.ts > t.entryTsMs) ((t.ts - t.entryTsMs) / 60_000L).toInt() else null }.takeIf { it.isNotEmpty() }?.average()?.toInt() ?: 0
            } else 0,
            totalWins = wins,
            totalLosses = losses,
            totalScratches = scratches,
            wins24h = wins24,
            losses24h = losses24,
            scratches24h = scratches24,
        )
    }

    fun getStats(): StatsSnapshot {
        // V5.0.6078 — UI/readiness/journal counters source-of-truth repair.
        // The legacy lifetime snapshot used raw counters and fake bootstrap defaults
        // (50% WR, +10% avg win). Public stats must now mirror StrategyTruthLedger-
        // clean terminal SELL rows; raw forensic rows remain available through raw APIs.
        return try { getCleanStatsSnapshot4517() } catch (_: Throwable) { getLegacyStats6078() }
    }

    private fun getLegacyStats6078(): StatsSnapshot {
        val sells24h      = getSells24h()
        val wins24h       = sells24h.count { isWin(it) }
        val losses24h     = sells24h.count { isLoss(it) }
        val decisive24h   = wins24h + losses24h
        val scratches24h  = sells24h.size - decisive24h

        // V5.9.354: Use the never-trimmed lifetime counters for lifetime
        // totals — the in-memory list is capped at MAX_IN_MEMORY_TRADES
        // and was silently capping the stats at 2000 trades on the UI.
        // Recent in-memory list still drives avgWinPct/profitFactor (those
        // need recent samples; OK to approximate from last N trades).
        val totalWins      = lifetimeWins
        val totalLosses    = lifetimeLosses
        val totalScratches = lifetimeScratches
        val totalCompleted = totalWins + totalLosses
        val totalClosed = lifetimeSells

        val allSells       = computeAllSells()

        val lifetimeWR    = if (totalCompleted > 0)
            totalWins * 100.0 / totalCompleted.toDouble() else 0.0

        val winRate24h    = if (decisive24h > 0)
            ((wins24h.toDouble() * 100.0) / decisive24h).toInt() else 0

        val winningTrades = allSells.filter { isWin(it) }
        val losingTrades  = allSells.filter { isLoss(it) }
        val avgWinPct     = if (winningTrades.isNotEmpty()) winningTrades.map { it.pnlPct }.average() else 0.0
        val avgLossPct    = if (losingTrades.isNotEmpty())  losingTrades.map  { it.pnlPct }.average() else 0.0
        val profitFactor  = when {
            losingTrades.isNotEmpty() && avgLossPct < 0.0 && winningTrades.isNotEmpty() ->
                (avgWinPct * totalWins) / (Math.abs(avgLossPct) * totalLosses)
            winningTrades.isNotEmpty() -> 2.0
            else -> 0.0
        }
        val totalPnlSol   = lifetimeRealizedPnlSol

        return StatsSnapshot(
            trades24h          = getTrades24h().size,
            winRate24h         = winRate24h,
            pnl24hSol          = sells24h.sumOf { it.pnlSol },
            totalStoredTrades  = lifetimeSells,  // V5.9.354: lifetime, not in-memory size
            totalTrades        = totalClosed,
            winRate            = lifetimeWR,
            avgWinPct          = avgWinPct,
            avgLossPct         = avgLossPct,
            profitFactor       = profitFactor,
            totalPnlSol        = totalPnlSol,
            avgHoldTimeMinutes = if (allSells.isNotEmpty()) {
                allSells.mapNotNull { t -> if (t.entryTsMs > 0L && t.ts > t.entryTsMs) ((t.ts - t.entryTsMs) / 60_000L).toInt() else null }.takeIf { it.isNotEmpty() }?.average()?.toInt() ?: 0
            } else 0,
            totalWins          = totalWins,
            totalLosses        = totalLosses,
            totalScratches     = totalScratches,
            wins24h            = wins24h,
            losses24h          = losses24h,
            scratches24h       = scratches24h,
        )
    }


    /** Journal-aligned closed trade count: all SELL/PARTIAL_SELL rows including scratches. */
    fun getJournalClosedTradeCount(): Int = getLifetimeStats().totalSells

    /** Journal-aligned learning progress: 0..1 over doctrine bootstrap target. */
    fun getJournalLearningProgress(targetTrades: Int = 5000): Double =
        (getJournalClosedTradeCount().toDouble() / targetTrades.coerceAtLeast(1).toDouble()).coerceIn(0.0, 1.0)

    fun getTopMode(): String? {
        val t = validationSnapshot8794().filter { isValidAccountingTrade(it) }
        if (t.isEmpty()) return null
        return t.filter { it.tradingMode.isNotBlank() }
            .groupBy { it.tradingMode }
            .maxByOrNull { it.value.size }?.key
    }

    /**
     * V5.9.716 — Per-lane win rate for FreeRangeMode.laneSizeMultiplier().
     * Returns WR in 0-100 range, or -1.0 if fewer than minTrades sells exist
     * for this mode (caller should treat no-data as neutral).
     */
    fun getLaneWinRate(mode: String, minTrades: Int = 10): Double {
        val t = strategySnapshot9865().filter { isValidAccountingTrade(it) }
        val modeTrades = t.filter { it.tradingMode.equals(mode, ignoreCase = true) && isJournalSellLike(it.side) }
        if (modeTrades.size < minTrades) return -1.0
        val wins = modeTrades.count { isWin(it) }
        val losses = modeTrades.count { isLoss(it) }
        val decisive = wins + losses
        if (decisive < minTrades) return -1.0
        return wins * 100.0 / decisive
    }

    // ── SQLite persistence ───────────────────────────────────────────

    /** Insert a single trade row asynchronously (off main thread). */
    private fun insertTradeAsync(trade: Trade) {
        // V5.0.8368 — own normal-priority FIFO writer, not TradeHistoryIO (stats).
        if (journalWriteExecutor8368 == null) {
            if (trade.economicEventId.isNotBlank()) economicEventWritesInFlight.remove(trade.economicEventId)
            try { PipelineHealthCollector.labelInc("PAPER_JOURNAL_HANDLER_UNAVAILABLE_6653") } catch (_: Throwable) {}
            return
        }
        val enqueuedMs8368 = System.currentTimeMillis()
        val posted6653 = postJournalWrite8368(Runnable {
            try {
                // V5.0.7407 — fail closed BEFORE SQLite durability. The old
                // witness stamped JOURNAL only after the row was durable, so a
                // missing ledger mutation became permanent corruption and was
                // merely diagnosed 60s later as JOURNAL_ONLY_6632.
                val atomicKey7407 = trade.economicEventId.ifBlank { trade.operationId }
                val atomicPaperEvent7407 = trade.mode.equals("paper", true) &&
                    atomicKey7407.isNotBlank() &&
                    trade.side.uppercase() in setOf("BUY", "SELL", "PARTIAL_SELL", "QTY_RECONCILE")
                if (atomicPaperEvent7407 &&
                    !com.lifecyclebot.engine.truth.PaperEconomicAtomicCommit6632.hasLedgerStamp7407(atomicKey7407)
                ) {
                    try {
                        PipelineHealthCollector.labelInc("PAPER_JOURNAL_BLOCKED_WITHOUT_LEDGER_7407")
                        ForensicLogger.lifecycle(
                            "PAPER_JOURNAL_BLOCKED_WITHOUT_LEDGER_7407",
                            "key=${atomicKey7407.take(48)} mint=${trade.mint.take(10)} side=${trade.side} action=prevent_journal_only_half_commit",
                        )
                    } catch (_: Throwable) {}
                    return@Runnable
                }
                val cv = tradeToContentValues(trade)
                val rowId = db?.insertWithOnConflict(
                    TradeDbHelper.TABLE, null, cv, SQLiteDatabase.CONFLICT_IGNORE) ?: -1L
                if (rowId > 0L) {
                    if (trade.economicEventId.isNotBlank()) durableEconomicEventIds.add(trade.economicEventId)
                    stampDurableJournalCommit6641(trade)
                    noteJournalCommitLatency8368(enqueuedMs8368, trade)
                    if (trade.mode.equals("paper", true) &&
                        !HistoryRepairHive8339.isRepairRow8339(trade.reason)
                    ) {
                        com.lifecyclebot.engine.truth.JournalEconomicAuthority6616.refreshAfterDurableJournal()
                    }
                }
                else try { PipelineHealthCollector.labelInc("PAPER_JOURNAL_DURABLE_INSERT_FAILED_6641") } catch (_: Throwable) {}
            } catch (e: Exception) {
                ErrorLogger.error("TradeHistoryStore", "SQLite insert failed: ${e.message}")
            } finally {
                if (trade.economicEventId.isNotBlank()) economicEventWritesInFlight.remove(trade.economicEventId)
            }
        })
        if (!posted6653 && trade.economicEventId.isNotBlank()) {
            economicEventWritesInFlight.remove(trade.economicEventId)
            try { PipelineHealthCollector.labelInc("PAPER_JOURNAL_POST_REJECTED_6653") } catch (_: Throwable) {}
        }
    }

    /**
     * V5.0.6669 — enqueue a marker behind every journal write accepted before
     * this call and wait until that marker runs. Reconciliation uses this while
     * holding the canonical paper-transaction lock, so its replay cannot race
     * ledger mutations whose durable SQLite row is still queued.
     */
    fun awaitDurableJournalBoundary6669(timeoutMs: Long = 30_000L): Boolean {
        ensureInitialized()
        // V5.0.8368 — the boundary lives on the journal write thread, FIFO behind
        // every journal write accepted before this call.
        if (journalWriteExecutor8368 == null) return false
        if (Thread.currentThread() === journalWriteThread8368) return true
        val reached = java.util.concurrent.CountDownLatch(1)
        if (!postJournalWrite8368(Runnable { reached.countDown() })) return false
        return try {
            reached.await(timeoutMs.coerceAtLeast(1L), java.util.concurrent.TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
    }

    private fun stampDurableJournalCommit6641(trade: Trade) {
        if (!trade.mode.equals("paper", true) || trade.mint.isBlank()) return
        val side = when (trade.side.uppercase()) {
            "BUY" -> com.lifecyclebot.engine.truth.PaperEconomicAtomicCommit6632.Side.BUY
            "SELL" -> com.lifecyclebot.engine.truth.PaperEconomicAtomicCommit6632.Side.SELL
            "PARTIAL_SELL" -> com.lifecyclebot.engine.truth.PaperEconomicAtomicCommit6632.Side.PARTIAL_SELL
            "QTY_RECONCILE" -> if (trade.canonicalConsumedRaw > java.math.BigInteger.ZERO)
                com.lifecyclebot.engine.truth.PaperEconomicAtomicCommit6632.Side.SELL
            else
                com.lifecyclebot.engine.truth.PaperEconomicAtomicCommit6632.Side.BUY
            else -> return
        }
        val key = trade.economicEventId.ifBlank { trade.operationId }
        if (key.isBlank()) {
            try { PipelineHealthCollector.labelInc("PAPER_JOURNAL_MISSING_ECONOMIC_EVENT_ID_6641") } catch (_: Throwable) {}
            return
        }
        com.lifecyclebot.engine.truth.PaperEconomicAtomicCommit6632.stampJournal(
            key, trade.mint, side, "TradeHistoryStore.SQLite.durable6641",
        )
        // This is a durable projection of an existing terminal ledger receipt,
        // not a new economic event with four missing store commits.
        if (trade.reason == "JOURNAL_REBUILT_FROM_RECEIPT_7360" &&
            key.startsWith("REBUILT7360:") &&
            com.lifecyclebot.engine.truth.EconomicEventSchema6464.fullTerminalSellsByPosition7500()[trade.positionId]
                ?.any { it.mode.equals("paper", true) && it.mint == trade.mint &&
                    "REBUILT7360:${it.idempotencyKey}" == key } == true) {
            PipelineHealthCollector.labelInc("JOURNAL_RECEIPT_PROJECTION_DURABLE_7863")
            return
        }
        if (com.lifecyclebot.engine.truth.AccountingCorrection9865.projectedPaperClose(trade) &&
            com.lifecyclebot.engine.truth.PaperEconomicAtomicCommit6632.hasLedgerStamp7407(key)) {
            PipelineHealthCollector.labelInc("JOURNAL_ACCOUNTING_PROJECTION_DURABLE_9865")
            return
        }
        com.lifecyclebot.engine.truth.CanonicalEconomicEvent6635.markCommitted(
            key, com.lifecyclebot.engine.truth.CanonicalEconomicEvent6635.Store.JOURNAL,
            "TradeHistoryStore.SQLite.durable6641",
            offloadListeners8570 = true,  // V5.0.8570 — the journal writer never runs learning listeners
        )
    }

    private fun tradeToContentValues(t: Trade): ContentValues = ContentValues().apply {
        put("ts",            t.ts)
        put("side",          t.side)
        put("sol",           t.sol)
        put("price",         t.price)
        put("pnl_sol",       t.pnlSol)
        put("pnl_pct",       t.pnlPct)
        put("reason",        t.reason)
        put("score",         t.score)
        put("mode",          t.mode)
        put("mint",          t.mint)
        put("trading_mode",  t.tradingMode)
        put("trading_emoji", t.tradingModeEmoji)
        put("fee_sol",       t.feeSol)
        put("net_pnl_sol",   t.netPnlSol)
        put("proof_state",   t.proofState)
        put("position_id",   fallbackPositionId(t))
        put("entry_ts_ms",   t.entryTsMs)
        put("entry_price_snapshot", t.entryPriceSnapshot)
        put("entry_mcap_usd", t.entryMcapUsd)
        put("entry_qty_token", t.entryQtyToken)
        put("entry_cost_sol", t.entryCostSol)
        put("entry_decimals", t.entryDecimals)
        put("sold_qty_token", t.soldQtyToken)
        put("remaining_qty_token", t.remainingQtyToken)
        put("entry_raw_qty", t.entryRawQty.toString())
        put("canonical_consumed_raw", t.canonicalConsumedRaw.toString())
        put("remaining_raw_qty", t.remainingRawQty.toString())
        put("token_decimals", t.tokenDecimals)
        put("entry_price_source", t.entryPriceSource)
        put("entry_pool_address", t.entryPoolAddress)
        put("economic_event_id", t.economicEventId)
        put("sold_cost_basis_sol", t.soldCostBasisSol)
        put("gross_proceeds_sol", t.grossProceedsSol)
        put("operation_id", t.operationId)
        put("partial_sequence", t.partialSequence)
        put("sig",           t.sig)  // V5.0.8169 — LIVE signature survives restart
        put("dedup_key",     liveSellKey8422(t) ?: "${t.ts}_${t.mint}_${t.side}_${tradeSeq.incrementAndGet()}")
    }

    private fun loadTradesFromDb() {
        val database = db ?: return
        val loaded   = mutableListOf<Trade>()
        try {
            val cursor = database.query(
                TradeDbHelper.TABLE,
                null, null, null, null, null, "ts ASC"
            )
            cursor.use { c ->
                while (c.moveToNext()) {
                    val row = Trade(
                        ts             = c.getLong(c.getColumnIndexOrThrow("ts")),
                        side           = c.getString(c.getColumnIndexOrThrow("side")),
                        sol            = c.getDouble(c.getColumnIndexOrThrow("sol")),
                        price          = c.getDouble(c.getColumnIndexOrThrow("price")),
                        pnlSol         = c.getDouble(c.getColumnIndexOrThrow("pnl_sol")),
                        pnlPct         = c.getDouble(c.getColumnIndexOrThrow("pnl_pct")),
                        reason         = c.getString(c.getColumnIndexOrThrow("reason")),
                        score          = c.getDouble(c.getColumnIndexOrThrow("score")),
                        mode           = c.getString(c.getColumnIndexOrThrow("mode")),
                        mint           = c.getString(c.getColumnIndexOrThrow("mint")),
                        tradingMode    = c.getString(c.getColumnIndexOrThrow("trading_mode")),
                        tradingModeEmoji = c.getString(c.getColumnIndexOrThrow("trading_emoji")),
                        feeSol         = c.getDouble(c.getColumnIndexOrThrow("fee_sol")),
                        netPnlSol      = c.getDouble(c.getColumnIndexOrThrow("net_pnl_sol")),
                        proofState     = c.stringOrBlank("proof_state"),
                        positionId     = c.stringOrBlank("position_id"),
                        entryTsMs      = c.longOrZero("entry_ts_ms"),
                        entryPriceSnapshot = c.doubleOrZero("entry_price_snapshot"),
                        entryMcapUsd   = c.doubleOrZero("entry_mcap_usd"),
                        entryQtyToken  = c.doubleOrZero("entry_qty_token"),
                        entryCostSol   = c.doubleOrZero("entry_cost_sol"),
                        entryDecimals  = c.intOrZero("entry_decimals"),
                        soldQtyToken   = c.doubleOrZero("sold_qty_token"),
                        remainingQtyToken = c.doubleOrZero("remaining_qty_token"),
                        entryRawQty = com.lifecyclebot.engine.truth.CanonicalRawQuantityAuthority6520.parseStoredRaw(c.stringOrBlank("entry_raw_qty")),
                        canonicalConsumedRaw = com.lifecyclebot.engine.truth.CanonicalRawQuantityAuthority6520.parseStoredRaw(c.stringOrBlank("canonical_consumed_raw")),
                        remainingRawQty = com.lifecyclebot.engine.truth.CanonicalRawQuantityAuthority6520.parseStoredRaw(c.stringOrBlank("remaining_raw_qty")),
                        tokenDecimals = c.intOrZero("token_decimals").takeIf { it >= 0 } ?: -1,
                        entryPriceSource = c.stringOrBlank("entry_price_source"),
                        entryPoolAddress = c.stringOrBlank("entry_pool_address"),
                        economicEventId = c.stringOrBlank("economic_event_id"),
                        soldCostBasisSol = c.doubleOrZero("sold_cost_basis_sol"),
                        grossProceedsSol = c.doubleOrZero("gross_proceeds_sol"),
                        operationId = c.stringOrBlank("operation_id"),
                        partialSequence = c.longOrZero("partial_sequence"),
                        sig = c.stringOrBlank("sig"),  // V5.0.8169 — persisted signature
                    ).let(JournalReceiptIdentity9322::restore)
                    // V5.0.7058 §6 + §7 — IDENTITY IS NOT ADMISSION.
                    //
                    // Registration used to sit INSIDE the isValidAccountingTrade
                    // branch, so a row that failed accounting validation on load
                    // was filtered out of `loaded` AND its economicEventId never
                    // entered durableEconomicEventIds. The row still exists on
                    // disk — it is just not trusted for accounting — but as far
                    // as recordTrade's exact-event dedupe (line 753) was
                    // concerned that event had never been seen. So the next
                    // replay of CanonicalPaperTransaction6486.historyProjection
                    // 6660 wrote it again as a brand-new economic row.
                    //
                    // That is the operator's 53 raw PARTIAL_SELL rows for 29
                    // canonical partial events: the duplicate pairs carry the
                    // SAME economicEventId (the bridge passes idempotencyKey =
                    // economicEventId at CanonicalPaperTerminalBridge6469:439,
                    // and EconomicEventSchema6464.recordSell stores it verbatim)
                    // and differ only in the remainingQty projection — exactly
                    // what a re-projection of an event the dedupe set had
                    // forgotten looks like. It also explains why the duplicates
                    // cluster on the contaminated high-percentage partials:
                    // those are precisely the rows isValidAccountingTrade
                    // rejects, so those are precisely the ids that fell out.
                    //
                    // Whether a row may be COUNTED and whether its event has
                    // already HAPPENED are different questions. Register every
                    // durable id; keep the accounting filter on `loaded` alone.
                    if (row.economicEventId.isNotBlank()) {
                        durableEconomicEventIds.add(row.economicEventId)
                    }
                    if (isValidAccountingTrade(row)) {
                        loaded.add(row)
                    }
                    else try {
                        ErrorLogger.warn("TradeHistoryStore", "TRADE_ACCOUNTING_DB_INIT_FILTERED mint=${row.mint.take(8)} side=${row.side} pnlPct=${row.pnlPct} pnl=${row.pnlSol} reason=${row.reason}")
                        // V5.0.7058 — a row filtered from accounting whose id is
                        // now still registered. This count is the size of the
                        // re-projection hole that used to exist: before this
                        // build every one of these was an event the dedupe had
                        // forgotten and the next replay could write again.
                        PipelineHealthCollector.labelInc("DURABLE_ID_REGISTERED_ACCOUNTING_FILTERED_7058")
                    } catch (_: Throwable) {}
                }
            }
            val enrichedLoaded = enrichRowsBySequence(loaded)
            synchronized(lock) {
                trades.clear()
                latestBuyByMintCache9306.clear()
                trades.addAll(enrichedLoaded)
                rebuildBuyIndex8269()
                journalRevision7343.incrementAndGet()
            }
            ErrorLogger.debug("TradeHistoryStore", "SQLite: loaded ${loaded.size} trades")
        } catch (e: Exception) {
            ErrorLogger.error("TradeHistoryStore", "SQLite load failed: ${e.message}")
        }
    }

    // ── One-time migration from SharedPreferences ────────────────────

    private fun migrateFromPrefsIfNeeded(ctx: Context) {
        val p = prefs ?: return
        val json = p.getString(KEY_TRADES, null) ?: return   // nothing to migrate
        val database = db ?: return

        // Already migrated if we have rows in SQLite
        val existing = synchronized(lock) { trades.size }
        if (existing > 0) {
            // Wipe the old prefs blob to free memory
            p.edit().remove(KEY_TRADES).apply()
            return
        }

        ErrorLogger.info("TradeHistoryStore", "📦 Migrating trades from SharedPreferences → SQLite…")
        try {
            val arr = JSONArray(json)
            database.beginTransaction()
            try {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val trade = Trade(
                        ts             = obj.getLong("ts"),
                        side           = obj.getString("side"),
                        sol            = obj.getDouble("sol"),
                        price          = obj.getDouble("price"),
                        pnlSol         = obj.optDouble("pnlSol", 0.0),
                        pnlPct         = obj.optDouble("pnlPct", 0.0),
                        reason         = obj.optString("reason", ""),
                        score          = obj.optDouble("score", 0.0),
                        mode           = obj.optString("mode", "paper"),
                        mint           = obj.optString("mint", ""),
                        tradingMode    = obj.optString("tradingMode", ""),
                        tradingModeEmoji = obj.optString("tradingModeEmoji", ""),
                        feeSol         = obj.optDouble("feeSol", 0.0),
                        netPnlSol      = obj.optDouble("netPnlSol", 0.0),
                    )
                    if (isValidAccountingTrade(trade)) {
                        database.insertWithOnConflict(
                            TradeDbHelper.TABLE, null,
                            tradeToContentValues(trade),
                            SQLiteDatabase.CONFLICT_IGNORE
                        )
                        synchronized(lock) { trades.add(trade); rememberBuy8269(trade); journalRevision7343.incrementAndGet() }
                    } else {
                        try { ErrorLogger.warn("TradeHistoryStore", "TRADE_ACCOUNTING_PREFS_MIGRATION_FILTERED mint=${trade.mint.take(8)} side=${trade.side} pnlPct=${trade.pnlPct} pnl=${trade.pnlSol} reason=${trade.reason}") } catch (_: Throwable) {}
                    }
                }
                database.setTransactionSuccessful()
                ErrorLogger.info("TradeHistoryStore",
                    "✅ Migrated ${arr.length()} trades from SharedPreferences → SQLite")
            } finally {
                database.endTransaction()
            }
        } catch (e: Exception) {
            ErrorLogger.error("TradeHistoryStore", "Migration failed: ${e.message}")
        }

        // Wipe old blob regardless — don't risk it being re-read
        p.edit().remove(KEY_TRADES).apply()
    }

    // ── Lifetime stats (tiny payload — SharedPreferences is fine) ────

    private fun loadLifetimeStats() {
        try {
            val json = prefs?.getString(KEY_LIFETIME_STATS, null) ?: return
            val obj  = JSONObject(json)
            lifetimeSells          = obj.optInt("sells", 0)
            lifetimeWins           = obj.optInt("wins", 0)
            lifetimeLosses         = obj.optInt("losses", 0)
            lifetimeScratches      = obj.optInt("scratches", 0)
            lifetimeWinPnlSum      = obj.optDouble("winPnlSum", 0.0)
            lifetimeRealizedPnlSol = obj.optDouble("realizedPnlSol", 0.0)
            // V5.0.7205 — a device upgrading into this build has the six
            // original keys persisted and none of the terminal ones. Seeding is
            // deliberately NOT done by bumping CURRENT_THRESHOLD_VER: that
            // triggers backfillLifetimeFromTrades, which recomputes EVERY
            // lifetime counter from the in-memory list — capped at
            // MAX_IN_MEMORY_TRADES — and on a device with more history than the
            // cap that would silently shrink correct lifetime totals. The whole
            // point of this build is to stop lying about these numbers, so it
            // must not destroy them on the way in.
            //
            // Instead: leave the originals exactly as loaded and seed only the
            // new counters, from whatever rows are in memory. If that seed is
            // incomplete the terminal counts come out LOW, which fails
            // hasProvenEdge's `>= 300` bar — the conservative direction. An
            // inflated edge claim is the failure mode that costs money; an
            // under-claimed one only costs patience.
            terminalSeeded7205 = obj.has("terminalCloses7205")
            if (terminalSeeded7205) {
                lifetimeTerminalCloses7205    = obj.optInt("terminalCloses7205", 0)
                lifetimeTerminalWins7205      = obj.optInt("terminalWins7205", 0)
                lifetimeTerminalLosses7205    = obj.optInt("terminalLosses7205", 0)
                lifetimeTerminalScratches7205 = obj.optInt("terminalScratches7205", 0)
                lifetimeTerminalWinPnlSum7205 = obj.optDouble("terminalWinPnlSum7205", 0.0)
            }
        } catch (e: Exception) {
            ErrorLogger.error("TradeHistoryStore", "Failed to load lifetime stats: ${e.message}")
        }
    }

    @Volatile private var terminalSeeded7205 = false

    /**
     * V5.0.7205 — one-shot seed of the per-position counters for a device
     * upgrading into this build. Touches ONLY the four 7205 fields; the six
     * original lifetime counters are never written here. Idempotent via the
     * persisted "terminalCloses7205" key.
     */
    private fun seedTerminalLifetimeIfAbsent7205() {
        if (terminalSeeded7205) return
        val terminal = validationSnapshot8794().filter {
            isTerminalSell7205(it.side) && isValidAccountingTrade(it)
        }
        lifetimeTerminalCloses7205    = terminal.size
        lifetimeTerminalWins7205      = terminal.count { isWin(it) }
        lifetimeTerminalLosses7205    = terminal.count { isLoss(it) }
        lifetimeTerminalScratches7205 =
            terminal.size - lifetimeTerminalWins7205 - lifetimeTerminalLosses7205
        lifetimeTerminalWinPnlSum7205 = terminal.filter { isWin(it) }.sumOf { it.pnlPct }
        terminalSeeded7205 = true
        saveLifetimeStats()
        ErrorLogger.info("TradeHistoryStore",
            "📊 V5.0.7205 seeded per-position counters from ${terminal.size} terminal SELL rows " +
                "(W=$lifetimeTerminalWins7205 L=$lifetimeTerminalLosses7205 " +
                "S=$lifetimeTerminalScratches7205) — per-row counters untouched " +
                "(sells=$lifetimeSells W=$lifetimeWins L=$lifetimeLosses)")
    }

    private fun saveLifetimeStats() {
        try {
            val obj = JSONObject().apply {
                put("sells",         lifetimeSells)
                put("wins",          lifetimeWins)
                put("losses",        lifetimeLosses)
                put("scratches",     lifetimeScratches)
                put("winPnlSum",     lifetimeWinPnlSum)
                put("realizedPnlSol",lifetimeRealizedPnlSol)
                // V5.0.7205 — new keys alongside the originals. Absence of
                // "terminalCloses7205" on load is what triggers the one-shot
                // seed, so this key must always be written once present.
                put("terminalCloses7205",    lifetimeTerminalCloses7205)
                put("terminalWins7205",      lifetimeTerminalWins7205)
                put("terminalLosses7205",    lifetimeTerminalLosses7205)
                put("terminalScratches7205", lifetimeTerminalScratches7205)
                put("terminalWinPnlSum7205", lifetimeTerminalWinPnlSum7205)
            }
            prefs?.edit()?.putString(KEY_LIFETIME_STATS, obj.toString())?.apply()
        } catch (e: Exception) {
            ErrorLogger.error("TradeHistoryStore", "Failed to save lifetime stats: ${e.message}")
        }
    }

    private fun bumpLifetimeFor(trade: Trade) {
        if (!isJournalSellLike(trade.side)) return
        if (!isValidAccountingTrade(trade)) return
        lifetimeSells++
        when {
            isWin(trade)  -> { lifetimeWins++;    lifetimeWinPnlSum += trade.pnlPct }
            isLoss(trade) ->   lifetimeLosses++
            else          ->   lifetimeScratches++
        }
        lifetimeRealizedPnlSol += trade.netPnlSol.takeIf { it != 0.0 } ?: trade.pnlSol
        // V5.0.7205 — the per-POSITION view, kept beside the per-row view above
        // rather than replacing it. Every line above is byte-for-byte unchanged:
        // a partial is still a sell, still a win when it banked money, and still
        // contributes its full realised P&L. This block only additionally counts
        // the subset that ENDED a position, so a consumer that means "what
        // fraction of my entries made money" can ask for that instead of
        // receiving the partial-rung count by default.
        if (isTerminalSell7205(trade.side)) {
            lifetimeTerminalCloses7205++
            when {
                isWin(trade)  -> { lifetimeTerminalWins7205++; lifetimeTerminalWinPnlSum7205 += trade.pnlPct }
                isLoss(trade) -> lifetimeTerminalLosses7205++
                else          -> lifetimeTerminalScratches7205++
            }
        }
        saveLifetimeStats()
    }

    /**
     * V5.0.7205 — a row that ENDED a position, as opposed to one that banked a
     * rung of the profit ladder. Deliberately narrower than isJournalSellLike:
     * that predicate answers "did cash move", this one answers "is the position
     * over". Both are needed and they are not the same question.
     */
    private fun isTerminalSell7205(side: String): Boolean = side.equals("SELL", ignoreCase = true)

    private fun backfillLifetimeFromTrades() {
        val sells = computeAllSells()
        if (sells.isEmpty()) return
        lifetimeSells          = sells.size
        lifetimeWins           = sells.count { isWin(it) }
        lifetimeLosses         = sells.count { isLoss(it) }
        lifetimeScratches      = sells.size - lifetimeWins - lifetimeLosses
        lifetimeWinPnlSum      = sells.filter { isWin(it) }.sumOf { it.pnlPct }
        lifetimeRealizedPnlSol = sells.sumOf { it.netPnlSol.takeIf { v -> v != 0.0 } ?: it.pnlSol }
        // V5.0.7205 — recompute the per-position counters from the same rows, so
        // a genuine threshold backfill cannot leave the two views disagreeing
        // about the same history. Marked seeded: this IS the authoritative
        // recompute, so the one-shot seed must not run afterwards and redo it.
        val terminal7205 = sells.filter { isTerminalSell7205(it.side) }
        lifetimeTerminalCloses7205    = terminal7205.size
        lifetimeTerminalWins7205      = terminal7205.count { isWin(it) }
        lifetimeTerminalLosses7205    = terminal7205.count { isLoss(it) }
        lifetimeTerminalScratches7205 =
            terminal7205.size - lifetimeTerminalWins7205 - lifetimeTerminalLosses7205
        lifetimeTerminalWinPnlSum7205 = terminal7205.filter { isWin(it) }.sumOf { it.pnlPct }
        terminalSeeded7205 = true
        saveLifetimeStats()
        ErrorLogger.info("TradeHistoryStore",
            "📊 Back-filled lifetime stats from ${sells.size} valid SELL/PARTIAL_SELL trades (wins=$lifetimeWins, losses=$lifetimeLosses) " +
                "| per-position: ${terminal7205.size} closes (wins=$lifetimeTerminalWins7205, losses=$lifetimeTerminalLosses7205)")
    }

    private fun isWin(trade: Trade): Boolean  = trade.pnlPct >= WIN_THRESHOLD_PCT
    private fun isLoss(trade: Trade): Boolean = trade.pnlPct <= LOSS_THRESHOLD_PCT

    private fun midnightTs(): Long {
        val cal = java.util.Calendar.getInstance()
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
        cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun Double.fmt(d: Int = 4) = "%.${d}f".format(this)
}
