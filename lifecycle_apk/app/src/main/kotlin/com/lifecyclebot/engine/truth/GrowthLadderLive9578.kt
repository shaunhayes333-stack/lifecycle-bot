package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.LearningPersistence
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * V5.0.9578 §GROWTH_LADDER_LIVE (R162). The running side of GrowthLadder9578: it holds the ladder's state, moves it on
 * every live close, and seals the live size for one coin inside FinalDecisionGate's sizing.
 *
 * The seal does no disk or network work: the state is in memory, the coin's curve depth is CurveReserves7951's last read.
 * The state is written after each live close and when the report is built, and read back once at start.
 */
object GrowthLadderLive9578 {
    // superseded by V5.0.9721 — "GROWTH_LADDER_9578": its totals hold recounted closes (countsClose9721); the row stays in the store, unread.
    private const val KEY_9578 = "GROWTH_LADDER_9721"
    @Volatile private var observedAtMs9721 = 0L
    private val lock = Any()
    @Volatile private var state9578 = GrowthLadder9578.State9578()
    private val loaded9578 = AtomicBoolean(false)
    private val subscribed9578 = AtomicBoolean(false)
    private val image9578 = AtomicReference<String?>(null)
    @Volatile private var lastBaseSol9578 = Double.NaN

    /** Read the saved state once the store is open; seals taken before then are kept. */
    private fun load9578() {
        if (loaded9578.get() || !LearningPersistence.ready()) return
        synchronized(lock) {
            if (loaded9578.get()) return
            val saved = GrowthLadder9578.decode9578(try { LearningPersistence.load(KEY_9578) } catch (_: Throwable) { null })
            state9578 = saved.copy(pending = saved.pending + state9578.pending)
            loaded9578.set(true)
        }
    }

    private fun subscribe9578() {
        if (!subscribed9578.compareAndSet(false, true)) return
        try {
            CanonicalTradeFinalizedBus6450.subscribe { e -> if (e.mode.equals("live", ignoreCase = true)) closed9578(e) }
        } catch (_: Throwable) { subscribed9578.set(false) }
    }

    private fun fixedNow9578(): Double {
        val measured = try { com.lifecyclebot.engine.CostMeter8151.roundTripFixedSol8151() } catch (_: Throwable) { Double.NaN }
        return if (measured.isFinite() && measured > 0.0) measured
        else try { CapitalThroughput7951.fixedRoundTripSol7951() } catch (_: Throwable) { Double.NaN }
    }

    private fun closed9578(e: CanonicalTradeFinalizedBus6450.Event) {
        try {
            load9578()
            val fixed = fixedNow9578()
            val changed9728 = synchronized(lock) {
                val before = state9578
                state9578 = GrowthLadder9578.closed9578(before, e.positionId, e.mint, e.netRealizedPnlSol, e.settledAtMs, fixed,
                    System.currentTimeMillis(), observedAtMs9721)
                state9578 !== before
            }
            if (changed9728) save9578()   // V5.0.9728 — a replayed close it already holds changes nothing: no second write
        } catch (_: Throwable) {}
    }

    private fun save9578() {
        if (!loaded9578.get()) return
        try {
            image9578.set(GrowthLadder9578.encode9578(state9578))
            LearningPersistence.saveLatest9497(KEY_9578, image9578)
        } catch (_: Throwable) {}
    }

    /**
     * FinalDecisionGate's live seal for one coin: [riskSol] is the risk authority's size, [baseSol] the sealed executable
     * minimum. Returns the ladder's stake, between the two. Any failure returns [riskSol] unchanged.
     */
    fun seal9578(mint: String, lane: String, riskSol: Double, baseSol: Double, cashSol: Double, solUsd: Double): Double = try {
        subscribe9578()
        val equity = try { LiveRiskPolicy7807.liveEquitySol(cashSol) } catch (_: Throwable) { Double.NaN }
        val real = try { CurveReserves7951.realSolIfActive8046(mint) } catch (_: Throwable) { null }
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val observed = GrowthLadder9578.observe9578(state9578, equity, solUsd, now)
            if (equity.isFinite() && equity > 0.0) observedAtMs9721 = now
            val (next, seal) = GrowthLadder9578.seal9578(observed, mint, LiveRiskPolicy7807.canonicalLane(lane), riskSol, baseSol, real, now)
            state9578 = next
            if (baseSol.isFinite() && baseSol > 0.0) lastBaseSol9578 = baseSol
            seal.stakeSol
        }
    } catch (_: Throwable) { riskSol }

    /** The executable minimum the replay walks with: the last one sealed, else the route preflight's at this balance. */
    private fun baseNow9578(walletSol: Double, solUsd: Double): Double {
        val last = lastBaseSol9578
        if (last.isFinite() && last > 0.0) return last
        return try {
            com.lifecyclebot.v3.sizing.SmartSizerV3.routableCapacityPreflight7224(
                (walletSol - LiveSpendReserveAuthority7255.RESERVE_SOL).coerceAtLeast(0.0), solUsd).routableMinSol
        } catch (_: Throwable) { Double.NaN }
    }

    /** The status line for the report; it also reads the balance, so the rung is current with no buy in flight. */
    fun line9578(): String {
        subscribe9578(); load9578()
        val wallet = try { com.lifecyclebot.engine.WalletManager.cachedSolBalance() } catch (_: Throwable) { Double.NaN }
        val solUsd = try { com.lifecyclebot.engine.WalletManager.lastKnownSolPrice } catch (_: Throwable) { Double.NaN }
        if (wallet.isFinite() && wallet > 0.0) {
            val equity = try { LiveRiskPolicy7807.liveEquitySol(wallet) } catch (_: Throwable) { Double.NaN }
            synchronized(lock) { state9578 = GrowthLadder9578.observe9578(state9578, equity, solUsd, System.currentTimeMillis())
                if (equity.isFinite() && equity > 0.0) observedAtMs9721 = System.currentTimeMillis() }
        }
        save9578()
        return GrowthLadder9578.line9578(state9578)
    }

    /** The ladder's own closed trades, one coin per row, then the walk from $25 over [closes] at the current minimum. */
    fun rows9578(closes: List<GrowthLadder9578.Close9578>): List<String> {
        val wallet = try { com.lifecyclebot.engine.WalletManager.cachedSolBalance() } catch (_: Throwable) { Double.NaN }
        val solUsd = try { com.lifecyclebot.engine.WalletManager.lastKnownSolPrice } catch (_: Throwable) { Double.NaN }
        val replay = GrowthLadder9578.replay9578(closes, EconomicUnitInvariant7061.usdToSol(GrowthLadder9578.START_USD_9578, solUsd),
            baseNow9578(wallet, solUsd), fixedNow9578(), solUsd)
        return GrowthLadder9578.ledgerRows9578(state9578) + GrowthLadder9578.replayRows9578(replay, 60)
    }
}
