package com.lifecyclebot.engine

import com.lifecyclebot.network.SharedHttpClient

import android.content.Context
import android.content.SharedPreferences
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Tracks wallet observations and publishes Copy candidates through BotService's normal safety and decision spine.
 * The callback reports intake disposition, not a buy fill. Concurrent feed duplicates share a short reservation;
 * callbacks retain the original observation time and run outside that reservation lock.
 *
 * V5.0.9311: only an eligible canonical terminal event with the exact immutable entry signal credits a wallet.
 * New whole-position receipts and totals are durable and mode-separated. Legacy wallet history is retained;
 * the existing ten-trade / 40% auto-pause threshold is unchanged.
 */
class CopyTradeEngine(
    private val ctx: Context,
    private val onCopySignal: (mint: String, wallet: String, solAmount: Double, observedAtMs: Long) -> SmartMoneyBridgeHealth7422.Disposition,
    private val onLog: (String) -> Unit,
    private val paperModeForResults9311: () -> Boolean = { RuntimeModeAuthority.isPaper() },
    outcomePrefs9311: SharedPreferences? = null,
) {
    private val prefs: SharedPreferences =
        ctx.getSharedPreferences("copy_wallets", Context.MODE_PRIVATE)

    private val http = SharedHttpClient.builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    // Active copy wallets: address → CopyWallet
    private val wallets = java.util.concurrent.ConcurrentHashMap<String, CopyWallet>()
    private val outcomes9311 = CopyOutcomeLedger9311 {
        outcomePrefs9311 ?: OffloadedPrefs8501.ofStrict9311(ctx, "copy_outcomes_9311")
    }
    private val unavailableOutcomes9311 = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    @Volatile private var walletsLoaded9311 = false

    data class CopyWallet(
        val address: String,
        val label: String,         // human-readable name
        val isActive: Boolean,
        val totalCopied: Int,
        val wins: Int,
        val losses: Int,
        val totalPnlSol: Double,
        val addedAt: Long,
        val lastSeenMs: Long,
        // A failed aggregate read preserves this wallet and its legacy record, but cannot supply current performance.
        val outcomesAvailable9311: Boolean = true,
    ) {
        val winRate get() = if (totalCopied > 0) wins.toDouble() / totalCopied * 100 else 0.0
        val shortAddr get() = "${address.take(6)}…${address.takeLast(4)}"
        val isPaused get() = totalCopied >= 10 && winRate < 40.0   // auto-pause poor performers
    }

    data class CopySignal(
        val mint: String,
        val trackedWallet: String,
        val walletLabel: String,
        val estimatedSol: Double,
        val ts: Long,
    )

    // Recent signals to avoid duplicates
    private data class RecentSignal9311(val signal: CopySignal, val reservedAtNs: Long)
    private val recentSignals = ArrayDeque<RecentSignal9311>(20)

    // ── wallet management ─────────────────────────────────────────────

    fun addWallet(address: String, label: String) {
        wallets[address] = CopyWallet(
            address    = address,
            label      = label.ifBlank { address.take(8) },
            isActive   = true,
            totalCopied = 0,
            wins       = 0,
            losses     = 0,
            totalPnlSol = 0.0,
            addedAt    = System.currentTimeMillis(),
            lastSeenMs = 0L,
        )
        saveWallets()
        onLog("Copy wallet added: $label ($address)")
    }

    fun removeWallet(address: String) {
        wallets.remove(address)
        saveWallets()
    }

    fun getWallets(): List<CopyWallet> = wallets.values.map(::performanceWallet9311)

    /** Retain historical totals unchanged; new PAPER and LIVE receipts influence only their own mode. */
    private fun performanceWallet9311(w: CopyWallet): CopyWallet {
        val paper = paperModeForResults9311()
        val t = try { outcomes9311.totals(w.address, paper) } catch (_: Exception) {
            noteUnavailableOutcomes9311(w.address, paper)
            return w.copy(isActive = false, outcomesAvailable9311 = false)
        }
        unavailableOutcomes9311.remove("${if (paper) "PAPER" else "LIVE"}:${w.address}")
        return if (t.trades == 0) w else w.copy(totalCopied = w.totalCopied + t.trades,
            wins = w.wins + t.wins, losses = w.losses + t.losses, totalPnlSol = w.totalPnlSol + t.pnlSol)
    }

    private fun noteUnavailableOutcomes9311(wallet: String, paper: Boolean) {
        if (!unavailableOutcomes9311.add("${if (paper) "PAPER" else "LIVE"}:$wallet")) return
        try { PipelineHealthCollector.labelInc("COPY_OUTCOME_READ_UNAVAILABLE_9311") } catch (_: Throwable) {}
        try { onLog("Copy outcome history unavailable for ${wallet.take(6)}…${wallet.takeLast(4)}; this wallet's Copy evaluation is deferred") } catch (_: Throwable) {}
    }

    internal fun recordCanonicalResult9311(positionId: String, evidence: CopyEntryEvidence9311, pnlSol: Double): CopyOutcomeLedger9311.Result {
        if (!wallets.containsKey(evidence.wallet)) return if (walletsLoaded9311)
            CopyOutcomeLedger9311.Result.UNTRACKED else CopyOutcomeLedger9311.Result.RETRY
        val result = try { outcomes9311.record(positionId, evidence, pnlSol) } catch (_: Exception) {
            noteUnavailableOutcomes9311(evidence.wallet, evidence.mode.equals("PAPER", true))
            return CopyOutcomeLedger9311.Result.RETRY
        }
        if (result == CopyOutcomeLedger9311.Result.APPLIED) {
            val updated = wallets[evidence.wallet]?.let(::performanceWallet9311)
            if (updated?.outcomesAvailable9311 == true && updated.isPaused) onLog("⚠ Copy wallet ${updated.shortAddr} auto-paused: ${updated.winRate.toInt()}% win rate")
        }
        return result
    }

    internal fun onCanonicalFinalized9311(env: com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464.Envelope,
                                         entry: com.lifecyclebot.engine.truth.EntryStrategySnapshot6450.Snapshot): CopyOutcomeLedger9311.Result {
        if (!env.terminal || !env.learningEligible || !env.realizedPnlSol.isFinite() ||
            entry.positionId != env.positionId || entry.mint != env.mint || !entry.mode8090.equals(env.mode, true))
            return CopyOutcomeLedger9311.Result.INVALID
        val evidence = entry.copyEntry9311 ?: return CopyOutcomeLedger9311.Result.UNATTRIBUTED
        if (!evidence.matches(env.mint, env.mode, entry.candidateVersion8090)) return CopyOutcomeLedger9311.Result.INVALID
        return recordCanonicalResult9311(env.positionId, evidence, env.realizedPnlSol)
    }

    // ── called from Helius WebSocket on swap event ────────────────────

    /**
     * Helius/Pump.fun WebSocket feeds swaps here.
     * If the buyer is a tracked wallet, emit a copy signal.
     */
    fun onSwapDetected(
        mint: String,
        buyerWallet: String,
        solAmount: Double,
        isBuy: Boolean,
    ) {
        if (!isBuy) { try { com.lifecyclebot.engine.truth.NamedTraders9020.noteSell9020(mint, buyerWallet) } catch (_: Throwable) {}; return }   // V5.0.9020
        // V5.0.7962 — the pump.fun / Helius tape routes EVERY trade here. A buy by a wallet
        // nobody tracks is tape, not a smart-money detection: 5.0.7958 counted 1,965 of them
        // as INSUFFICIENT_EVIDENCE rejections (detected=2008 rejected=2002), burying the
        // tracked-wallet funnel. Untracked tape is counted apart and never "detected".
        if (!wallets.containsKey(buyerWallet) && insiderAsCopyWallet7719(buyerWallet) == null) {
            ExpertWallets7962.noteUntrackedTape7962()
            return
        }
        SmartMoneyBridgeHealth7422.detected()
        // V5.0.7719 — the Helius push subscription watches the insider list AND
        // the copy list (BotService whaleAddrs), but this engine only knew the
        // copy list, so every buy by a watched insider wallet was dropped as
        // INSUFFICIENT_EVIDENCE (5.0.7716: detected=461, candidatesCreated=0).
        // A watched insider wallet is tracked by definition; promote it into
        // the copy map on first sight so its buys become copy signals.
        val tracked = (wallets[buyerWallet] ?: insiderAsCopyWallet7719(buyerWallet)?.also {
            wallets[buyerWallet] = it
            try { PipelineHealthCollector.labelInc("SMART_MONEY_WALLET_PROMOTED_7277") } catch (_: Throwable) {}
        })?.let(::performanceWallet9311)
        if (tracked == null || !tracked.isActive || tracked.isPaused) {
            SmartMoneyBridgeHealth7422.disposition(SmartMoneyBridgeHealth7422.Disposition.INSUFFICIENT_EVIDENCE)
            return
        }
        val now = System.currentTimeMillis()
        // V5.0.7745 — evidence before the copy-signal filters. The 30 s duplicate
        // window and the 0.01 SOL floor decide whether to COPY; they are not a
        // reason to hide a tracked wallet's buy from the launch evidence sink
        // (LaunchPhaseAuthority reads smartMoneyBuysLast60s). Written once here.
        if (mint.isNotBlank() && mint.length >= 30) {
            try {
                com.lifecyclebot.engine.truth.SmartMoneyFeed6394.onWhaleBuy(mint, buyerWallet, now)
                PipelineHealthCollector.labelInc("SMART_MONEY_FEED_BUY_WRITTEN_7431")
            } catch (_: Throwable) {}
            // V5.0.7962 — an expert's (OWNER / top trader / smart money) buy arms EXPERT_ENTRY on this mint.
            try { ExpertWallets7962.onTrackedBuy7962(mint, buyerWallet, now) } catch (_: Throwable) {}
            try { com.lifecyclebot.engine.truth.NamedTraders9020.noteBuy9020(mint, buyerWallet, now) } catch (_: Throwable) {}   // V5.0.9020
        }
        if (mint.isBlank() || mint.length < 30 || !solAmount.isFinite()) {
            SmartMoneyBridgeHealth7422.disposition(SmartMoneyBridgeHealth7422.Disposition.ROUTE_UNAVAILABLE)
            return
        }
        if (solAmount < 0.01) {
            SmartMoneyBridgeHealth7422.disposition(SmartMoneyBridgeHealth7422.Disposition.INSUFFICIENT_EVIDENCE)
            return
        }
        // Socket feeds can deliver the same buy concurrently. Reserve under a short
        // lock; callbacks, logging and persistence always run outside it.
        val reserved9311 = synchronized(recentSignals) {
            val reserveAtNs = System.nanoTime()
            val isDupe = recentSignals.any { s ->
                s.signal.mint == mint && s.signal.trackedWallet == buyerWallet &&
                    reserveAtNs - s.reservedAtNs in 0L until 30_000_000_000L
            }
            if (isDupe) false else {
                // Observation clocks can arrive at this lock out of order. Dedupe uses monotonic reservation time;
                // the callback still receives its original observation clock, never a refreshed eligibility window.
                recentSignals.addFirst(RecentSignal9311(CopySignal(mint, buyerWallet, tracked.label, solAmount, now), reserveAtNs))
                if (recentSignals.size > 20) recentSignals.removeLast()
                true
            }
        }
        if (!reserved9311) {
            SmartMoneyBridgeHealth7422.disposition(SmartMoneyBridgeHealth7422.Disposition.DUPLICATE)
            return
        }
        // V5.0.7431 — feed the canonical early-launch smart-money evidence
        // sink from the real tracked-wallet BUY event. Previously the sink had
        // test-only writers, so EarlyLaunchBypass6396 could never observe the
        // 2+ wallet cluster it was built to use. Evidence only: execution still
        // goes through the normal candidate -> safety -> V3 -> FDG spine.
        try {
            onLog("📋 Copy signal: ${tracked.label} (${tracked.shortAddr}) bought ${"%.3f".format(solAmount)}◎ of ${mint.take(8)}…")
            val disposition = onCopySignal(mint, buyerWallet, solAmount, now)
            SmartMoneyBridgeHealth7422.disposition(disposition)
            wallets.computeIfPresent(buyerWallet) { _, latest -> latest.copy(lastSeenMs = maxOf(latest.lastSeenMs, now)) }
        } catch (_: Throwable) {
            SmartMoneyBridgeHealth7422.disposition(SmartMoneyBridgeHealth7422.Disposition.ROUTE_UNAVAILABLE)
        }
    }

    /** V5.0.7719 — an active InsiderWalletTracker wallet, as a copy wallet, or null. */
    private fun insiderAsCopyWallet7719(address: String): CopyWallet? = try {
        com.lifecyclebot.perps.InsiderWalletTracker.getActiveWallets()
            .firstOrNull { it.address == address }
            ?.let { w ->
                CopyWallet(
                    address = address, label = "INSIDER:${w.label}".take(40), isActive = true,
                    totalCopied = 0, wins = 0, losses = 0, totalPnlSol = 0.0,
                    addedAt = System.currentTimeMillis(), lastSeenMs = 0L,
                )
            }
    } catch (_: Throwable) { null }

    // ── discover top wallets from on-chain leaderboards ───────────────

    /**
     * Fetch top performing wallets from Pump.fun's public leaderboard.
     * Returns addresses sorted by 7-day PnL.
     * Used to seed the copy wallet list with proven performers.
     */
    fun discoverTopWallets(): List<Pair<String, Double>> {
        // V5.0.8713 — pump.fun's top-50 PnL list (developer API, Bearer key) first, GMGN's 7-day rank after it. Each route
        // is parsed tolerantly (bare array or wrapped; SOL or USD PnL). Fail-soft: empty on any failure.
        val solUsd = try { WalletManager.lastKnownSolPrice } catch (_: Throwable) { 0.0 }
        val hasKey = pumpFunKey8713().isNotBlank()
        LeaderboardRoutes8418.noteKey8713(hasKey)
        // V5.0.8418 — a benched (dead / Cloudflare-closed) route is not asked.
        for (url in LeaderboardRoutes8418.live8418(ExpertWallets7962.leaderboardUrls8713(hasKey))) {
            val body = get(url)
            if (body == null) { LeaderboardRoutes8418.note8418(url, lastGetCode8418, lastGetChallenge8418, -1); continue }
            val rows = ExpertWallets7962.parseLeaderboard7962(body, solUsd)
            LeaderboardRoutes8418.note8418(url, lastGetCode8418, lastGetChallenge8418, rows.size)
            ExpertWallets7962.noteLeaderboard7962(url, rows.size)
            if (rows.isNotEmpty()) return rows.sortedByDescending { it.second }.take(ExpertWallets7962.BOARD_SIZE_8713)
        }
        return emptyList()
    }

    private fun pumpFunKey8713(): String = try { com.lifecyclebot.data.ConfigStore.pumpFunApiKey8713(ctx) } catch (_: Throwable) { "" }

    @Volatile private var lastBoardAskMs8713 = 0L

    /**
     * V5.0.8713 — the leaderboard IS the top-trader list. 7962 added at most five wallets a pass, and only those above a
     * typed SOL floor, from a route that never answered; the list stayed empty. Every wallet the board lists is tracked, and
     * a top trader that has left the board stays only while its own copies are net positive (boardSync8713). An empty
     * answer changes nothing. Returns the number of wallets added or dropped.
     */
    fun autoDiscoverTopWallets(nowMs: Long = System.currentTimeMillis()): Int {
        if (nowMs - lastBoardAskMs8713 < BOARD_REFRESH_MS_8713) return 0
        lastBoardAskMs8713 = nowMs
        val board = discoverTopWallets()
        if (board.isEmpty()) return 0
        val (add, drop) = boardSync8713(getWallets(), board)
        for ((addr, pnl) in add) {
            val label = boardLabel8713(addr, pnl)
            wallets[addr] = CopyWallet(
                address = addr, label = label, isActive = true,
                totalCopied = 0, wins = 0, losses = 0, totalPnlSol = 0.0,
                addedAt = nowMs, lastSeenMs = 0L
            )
        }
        drop.forEach { wallets.remove(it) }
        boardAddrs8713 = wallets.values.filter { isBoardWallet8713(it) }.map { it.address }.toSet()
        if (add.isNotEmpty() || drop.isNotEmpty()) {
            saveWallets()
            onLog("🐋 Top traders: +${add.size} -${drop.size} | board ${board.size} | tracking ${boardAddrs8713.size}")
        }
        return add.size + drop.size
    }

    /**
     * V5.0.9020 — the owner's named traders (NamedTraders9020) join the copy list, once per list: a wallet the owner removes
     * afterwards stays removed. A listed wallet already tracked under another label keeps its record and takes the named
     * label (tier TOP; never dropped by the board sync). Returns the number added.
     */
    internal fun seedNamed9020(nowMs: Long = System.currentTimeMillis()): Int {
        val named = com.lifecyclebot.engine.truth.NamedTraders9020
        val (add, relabel) = named.seedPlan9020(wallets.mapValues { it.value.label }, prefs.getString("named_list_9020", null)) ?: return 0
        for (a in add) wallets[a] = CopyWallet(
            address = a, label = named.label9020(a), isActive = true,
            totalCopied = 0, wins = 0, losses = 0, totalPnlSol = 0.0, addedAt = nowMs, lastSeenMs = 0L,
        )
        for (a in relabel) wallets[a]?.let { wallets[a] = it.copy(label = named.label9020(a), isActive = true) }
        boardAddrs8713 = wallets.values.filter { isBoardWallet8713(it) }.map { it.address }.toSet()
        saveWallets()
        prefs.edit().putString("named_list_9020", named.LIST_ID_9020).apply()
        named.noteSeeded9020(add.size)
        onLog("🎯 Named traders: +${add.size} on the copy list (${relabel.size} relabelled) | list ${named.LIST_ID_9020}")
        return add.size
    }

    companion object {
        /** V5.0.9020 — a wallet on the owner's named-trader list (its stream slots and the miner's cap are its own). */
        fun isNamedWallet9020(w: CopyWallet): Boolean = com.lifecyclebot.engine.truth.NamedTraders9020.isNamed9020(w.address)

        const val BOARD_LABEL_8713 = "TopTrader_"
        const val BOARD_REFRESH_MS_8713 = 10L * 60_000L
        @Volatile private var boardAddrs8713: Set<String> = emptySet()

        /** The top-trader wallets currently tracked (the stream's board slots; the report). */
        fun boardWallets8713(): Set<String> = boardAddrs8713

        fun isBoardWallet8713(w: CopyWallet): Boolean = w.label.startsWith(BOARD_LABEL_8713)

        fun boardLabel8713(addr: String, pnlSol: Double): String =
            BOARD_LABEL_8713 + addr.take(4) + "_+" + (if (pnlSol >= 100) pnlSol.toInt().toString() else String.format(java.util.Locale.US, "%.1f", pnlSol))

        /**
         * Pure: what one board answer changes — (rows to add, addresses to drop). A listed wallet not yet tracked is added
         * (a wallet tracked from another source keeps its own entry). A top trader no longer listed is dropped unless its
         * own copies have paid.
         */
        fun boardSync8713(tracked: List<CopyWallet>, board: List<Pair<String, Double>>): Pair<List<Pair<String, Double>>, List<String>> {
            val have = tracked.map { it.address }.toSet()
            val listed = board.map { it.first }.toSet()
            val add = board.filter { it.first !in have }.distinctBy { it.first }
            val drop = tracked.filter { it.outcomesAvailable9311 && isBoardWallet8713(it) && it.address !in listed && it.totalPnlSol <= 0.0 }.map { it.address }
            return add to drop
        }
    }

    /**
     * Get summary stats for all tracked wallets.
     */
    fun getStats(): CopyStats {
        val current = getWallets()
        val known = current.filter { it.outcomesAvailable9311 }
        val active = known.count { it.isActive && !it.isPaused }
        val totalTrades = known.sumOf { it.totalCopied }
        val totalPnl = known.sumOf { it.totalPnlSol }
        return CopyStats(active, totalTrades, totalPnl, current.size - known.size)
    }
    
    data class CopyStats(val activeWallets: Int, val totalTrades: Int, val totalPnlSol: Double,
                         val unavailableWallets9311: Int = 0)

    // ── persistence ───────────────────────────────────────────────────

    private fun saveWallets() {
        val arr = org.json.JSONArray()
        wallets.values.forEach { w ->
            arr.put(JSONObject().apply {
                put("address",      w.address)
                put("label",        w.label)
                put("isActive",     w.isActive)
                put("totalCopied",  w.totalCopied)
                put("wins",         w.wins)
                put("losses",       w.losses)
                put("totalPnlSol",  w.totalPnlSol)
                put("addedAt",      w.addedAt)
            })
        }
        prefs.edit().putString("wallets", arr.toString()).apply()
    }

    fun loadWallets() {
        val json = prefs.getString("wallets", null)
        if (json != null) try {
            val arr = org.json.JSONArray(json)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val addr = o.optString("address", "")
                if (addr.isBlank()) continue
                wallets[addr] = CopyWallet(
                    address     = addr,
                    label       = o.optString("label", addr.take(8)),
                    isActive    = o.optBoolean("isActive", true),
                    totalCopied = o.optInt("totalCopied", 0),
                    wins        = o.optInt("wins", 0),
                    losses      = o.optInt("losses", 0),
                    totalPnlSol = o.optDouble("totalPnlSol", 0.0),
                    addedAt     = o.optLong("addedAt", 0),
                    lastSeenMs  = 0L,
                )
            }
        } catch (_: Exception) { return }
        boardAddrs8713 = wallets.values.filter { isBoardWallet8713(it) }.map { it.address }.toSet()   // V5.0.8713
        try { seedNamed9020() } catch (_: Throwable) {}   // V5.0.9020
        walletsLoaded9311 = true
    }

    /** V5.0.8418 — the last get()'s HTTP code (0 = transport failure) and whether it was a challenge page. */
    @Volatile private var lastGetCode8418 = 0
    @Volatile private var lastGetChallenge8418 = false

    private fun get(url: String): String? = try {
        // V5.9.861 — health-aware: AutoEndpointMigrator.rewrite + ApiHealthMonitor.record
        val effectiveUrl = try { com.lifecyclebot.engine.AutoEndpointMigrator.rewrite(url) } catch (_: Throwable) { url }
        val host = when {
            effectiveUrl.contains("pump.fun")     -> "pumpfun"
            effectiveUrl.contains("dexscreener")  -> "dexscreener"
            effectiveUrl.contains("jup.ag")       -> "jupiter"
            effectiveUrl.contains("helius")       -> "helius"
            else                                  -> "copytrade_other"
        }
        val req  = Request.Builder().url(effectiveUrl)
            .header("Accept", "application/json")
            // V5.0.7962 — GMGN (leaderboard fallback) is Cloudflare-fronted and wants a browser UA.
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36")
            // V5.0.8713 — the developer key goes to pump.fun's API host and nowhere else.
            .apply {
                if (effectiveUrl.substringAfter("://").substringBefore('/') == ExpertWallets7962.PUMPFUN_API_HOST_8713) {
                    pumpFunKey8713().takeIf { it.isNotBlank() }?.let { header("Authorization", "Bearer $it") }
                }
            }
            .build()
        val start = System.currentTimeMillis()
        lastGetCode8418 = 0
        lastGetChallenge8418 = false
        val resp = http.newCall(req).execute()
        // V5.0.9425 — the app's own refusal (budget, circuit) is not the host's answer
        if (!com.lifecyclebot.network.HostCircuitInterceptor.isSyntheticBlock(resp)) {
            try { com.lifecyclebot.engine.ApiHealthMonitor.record(host, resp.code, System.currentTimeMillis() - start) } catch (_: Throwable) {}
        }
        val body8418 = resp.use { r -> r.body?.string() }
        lastGetCode8418 = resp.code
        lastGetChallenge8418 = try { com.lifecyclebot.engine.chart.ChartParsers7955.isChallenge7955(resp.code, body8418) } catch (_: Throwable) { false }
        if (resp.isSuccessful && !lastGetChallenge8418) body8418 else null
    } catch (e: Exception) {
        try { com.lifecyclebot.engine.ApiHealthMonitor.recordNetworkError("copytrade_other", e.message) } catch (_: Throwable) {}
        null
    }
}
