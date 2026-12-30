package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.network.PumpCurveKeys7269
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.7951 §THE_CURVE_IS_THE_POOL.
 *
 * 5.0.7949 at 146 s: V3 REJECTED_FATAL_V3 ZERO_LIQUIDITY=166, its largest reject,
 * and each one also quarantined the symbol (ForensicLogger). A pump.fun bonding
 * curve has no DEX pair, so its liquidity has to come from the curve itself.
 * TokenMapAuthority.observedLiquidityUsd read tokenMap.realSolReserves, whose only
 * writer is the PumpPortal trade callback, and only for a mint already in
 * status.tokens: the create frame's reserves, every frame that arrived before the
 * token row existed, and every chain read of the curve account
 * (ParallelMarkFanout7088) were dropped, so a fresh curve read $0.
 *
 * This keeps the last observed curve reserves per mint, keyed by mint (not by
 * TokenState), from every source that sees them: PumpPortal create and trade
 * frames (virtual SOL / virtual tokens) and the RPC curve read (virtual and real
 * reserves). Liquidity is the curve's REAL SOL (what a seller can be paid), never
 * the 30 SOL of virtual reserves. A graduated curve's last real SOL is what
 * migrated into its PumpSwap pool, used only until the pool itself is hydrated
 * and only for a bounded time. Nothing is inferred beyond pump.fun's own curve
 * arithmetic.
 */
object CurveReserves7951 {
    /** pump.fun curves start with 30 SOL and 1.073e9 tokens of virtual reserves. */
    private const val INITIAL_VIRTUAL_SOL_7951 = 30.0
    private const val INITIAL_VIRTUAL_TOKENS_7951 = 1_073_000_000.0
    private const val MAX_MINTS = 6_000
    private const val CURVE_TTL_MS = 60L * 60_000L
    private const val GRADUATED_TTL_MS = 30L * 60_000L

    private class Row(
        @Volatile var virtualSol: Double,
        @Volatile var virtualTokens: Double,
        @Volatile var realSol: Double,
        @Volatile var atMs: Long,
        @Volatile var accountObserved: Boolean,
        @Volatile var version8385: Long = 0L,
        var accountSnapshot8522: ExitReserveObservation? = null,
        var byTrade9729: Boolean = false,
    )

    private val rows = ConcurrentHashMap<String, Row>()
    private val notes = AtomicLong(0)
    private val liquidityServed = AtomicLong(0)

    /** Pure: the SOL a curve has actually raised (sellable) from its virtual SOL. */
    fun realSolFromVirtual7951(virtualSol: Double): Double =
        if (!virtualSol.isFinite() || virtualSol <= 0.0) 0.0 else (virtualSol - INITIAL_VIRTUAL_SOL_7951).coerceAtLeast(0.0)

    /** Pure: spot price in SOL per token from virtual reserves (k/vSol when the token side is unknown). */
    fun priceSol7951(virtualSol: Double, virtualTokens: Double): Double {
        if (!virtualSol.isFinite() || virtualSol <= 0.0) return 0.0
        val vTok = if (virtualTokens.isFinite() && virtualTokens > 0.0) virtualTokens
            else INITIAL_VIRTUAL_SOL_7951 * INITIAL_VIRTUAL_TOKENS_7951 / virtualSol
        return virtualSol / vTok
    }

    /** A PumpPortal create/trade frame: virtual SOL and virtual tokens (whole units). */
    fun noteFrame7951(mint: String, virtualSol: Double, virtualTokens: Double, atMs: Long = System.currentTimeMillis(), byTrade9729: Boolean = false) {
        if (!PumpCurveKeys7269.isPumpMint8658(mint)) return
        if (!virtualSol.isFinite() || virtualSol <= 0.0) return
        val real8346 = realSolFromVirtual7951(virtualSol)
        if (put(mint, virtualSol, virtualTokens, real8346, atMs, false, byTrade9729 = byTrade9729) == null) return
        try { LiquidityTruth8037.onCurveObserved8346(mint, real8346, fromAccount = false, atMs = atMs) } catch (_: Throwable) {}   // V5.0.8346 — the frame writes the tick
        try { ChainConfirm8950.curveObserved9326(mint.trim()) } catch (_: Throwable) {}   // V5.0.9326 — a coin parked on this answer is promoted now
    }

    /** The RPC curve read: virtual and real reserves, in SOL and whole tokens. */
    fun noteAccount7951(mint: String, virtualSol: Double, virtualTokens: Double, realSol: Double, atMs: Long = System.currentTimeMillis(),
                        /** V5.0.9106 — a paired curve's reserves already valued in SOL at its quote asset's chain rate. */
                        converted9106: Boolean = false, byTrade9729: Boolean = false) {
        if (!PumpCurveKeys7269.isPumpMint8658(mint)) return
        if (!virtualSol.isFinite() || virtualSol <= 0.0) return
        if (!realSol.isFinite() || realSol < 0.0) return
        // V5.0.9918 (R607) — an account read is the chain's statement at the read: the coin's record keeps it
        if (!byTrade9729) noteChainReserves9918(mint, virtualSol, virtualTokens, realSol, atMs, converted9106)
        if (put(mint, virtualSol, virtualTokens, realSol, atMs, true, converted9106, byTrade9729) == null) return
        if (converted9106) pairedWrites9106.incrementAndGet()
        try { LiquidityTruth8037.onCurveObserved8346(mint, realSol, fromAccount = true, atMs = atMs) } catch (_: Throwable) {}   // V5.0.8346 — the curve read writes the tick
        try { ChainConfirm8950.curveObserved9326(mint.trim()) } catch (_: Throwable) {}   // V5.0.9326
    }

    /**
     * V5.0.9918 (R607) — a decoded pump.fun trade event's own reserves at its own chain time, into the coin's record before this
     * store's newest-row rule runs: a stream frame stamped with the phone's clock can make this store refuse a newer chain
     * trade (tradeAt9729 answers 0), and the record keeps the chain's own order. A paired (non-SOL) event only when converted.
     */
    fun noteChainReserves9918(mint: String, vSol: Double, vTok: Double, realSol: Double, chainAtMs: Long, converted9106: Boolean) {
        if (!PumpCurveKeys7269.isPumpMint8658(mint) || !vSol.isFinite() || vSol <= 0.0) return
        if (!converted9106 && !com.lifecyclebot.network.QuoteTruth8952.solCurveKnown9865(mint)) return
        val real = if (realSol.isFinite() && realSol >= 0.0) realSol else realSolFromVirtual7951(vSol)
        try { CoinRecord9909.reserves9918(mint, real, vSol, vTok, chainAtMs) } catch (_: Throwable) {}
    }

    /** V5.0.9918 — true when this coin's held reading is a stream frame stamped with the phone's clock (not a chain event or account read). */
    fun phoneStampedFrame9918(mint: String): Boolean {
        val r = rows[mint.trim()] ?: return false
        return synchronized(r) { !r.accountObserved && !r.byTrade9729 }
    }

    data class AcceptedObservation8385(val atMs: Long, val source: String, val version: Long)
    // superseded by V5.0.8418 — PUMP_TOTAL_SUPPLY_8399 ("pump.fun mints a fixed 1,000,000,000 supply") is removed: the
    // curve prices the token; the SUPPLY is the mint account's (MintSupply8418), and without it the cap is UNKNOWN.
    private const val MCAP_FROM_CURVE_MAX_AGE_MS_8399 = 15L * 60_000L

    /**
     * Pure: market cap in USD from the curve's virtual reserves x the mint account's verified whole-token supply
     * [verifiedSupply], or NaN when the reserves cannot price it or the supply is not verified (V5.0.8418).
     */
    fun mcapUsdFromCurve8399(virtualSol: Double, virtualTokens: Double, solUsd: Double, verifiedSupply: Double): Double {
        if (!solUsd.isFinite() || solUsd <= 0.0) return Double.NaN
        val px = priceSol7951(virtualSol, virtualTokens)
        if (!px.isFinite() || px <= 0.0) return Double.NaN
        return MintSupply8418.capOf8418(verifiedSupply, px * solUsd)
    }

    /**
     * Pure (V5.0.8418): an active curve's real SOL from its spot price (SOL per token), by pump.fun's own invariant
     * vSol x vTok = 30 x 1.073e9 (vSol = sqrt(price x k), real = vSol - 30). This is curve arithmetic over the curve's
     * VIRTUAL token reserve — it does not depend on, or assume, the mint's supply. 0.0 for no price.
     */
    fun realSolFromPrice8418(priceSol: Double): Double {
        if (!priceSol.isFinite() || priceSol <= 0.0) return 0.0
        val vSol = kotlin.math.sqrt(priceSol * INITIAL_VIRTUAL_SOL_7951 * INITIAL_VIRTUAL_TOKENS_7951)
        return (vSol - INITIAL_VIRTUAL_SOL_7951).coerceAtLeast(0.0)
    }

    /** V5.0.8418 — the curve completes near 85 real SOL (vSol ~115); a price beyond it is not an active curve's. */
    private const val MAX_ACTIVE_REAL_SOL_8418 = 85.02

    /** Pure (V5.0.8418): an active curve's depth in USD from its spot price; null for no price or a completed curve. */
    fun curveDepthUsdFromPrice8418(priceSol: Double, solUsd: Double): Double? {
        if (!(solUsd.isFinite() && solUsd > 0.0)) return null
        val real = realSolFromPrice8418(priceSol)
        if (!(real > 0.0) || real > MAX_ACTIVE_REAL_SOL_8418) return null
        return real * solUsd
    }

    /**
     * V5.0.8399 §MCAP_FROM_THE_CURVE — 867 MOONSHOT readies in ten minutes sat in NATIVE_MCAP_UNHYDRATED_DEFER while this
     * store already held their curve reserves (prints that landed before the token row existed never reach
     * applyPumpTradeMark7278, whose `status.tokens[mint] ?: return` drops them). The curve prices its own token: when the
     * row has no market cap and a fresh reserve observation exists, the row is hydrated from it. Returns the value written, or NaN.
     */
    fun hydrateMcap8399(ts: com.lifecyclebot.data.TokenState, solUsd: Double, nowMs: Long = System.currentTimeMillis()): Double {
        if (!PumpCurveKeys7269.isPumpMint8658(ts.mint)) return Double.NaN
        if (ts.lastMcap.isFinite() && ts.lastMcap > 0.0) return Double.NaN
        val r = rows[ts.mint] ?: return Double.NaN
        val (vSol, vTok, atMs) = synchronized(r) { Triple(r.virtualSol, r.virtualTokens, r.atMs) }
        if (atMs <= 0L || nowMs - atMs > MCAP_FROM_CURVE_MAX_AGE_MS_8399) return Double.NaN
        // V5.0.8418 — the mint account's supply, not 1e9; unread -> a read is requested and the cap stays UNKNOWN.
        val supply8418 = try { MintSupply8418.wholeOrRequest8418(ts.mint) } catch (_: Throwable) { 0.0 }
        val mcap = mcapUsdFromCurve8399(vSol, vTok, solUsd, supply8418)
        if (!mcap.isFinite() || mcap <= 0.0) return Double.NaN
        if (!(ts.lastMcap.isFinite() && ts.lastMcap > 0.0)) TokenFacts.writeSnapshot(ts, TokenFacts.Field.MCAP_USD, mcap, "CURVE_RESERVES_7951", TokenFacts.Rank.CHAIN, atMs)   // V5.0.8553
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("MCAP_HYDRATED_FROM_CURVE_8399") } catch (_: Throwable) {}
        return mcap
    }

    fun acceptedObservation8385(mint: String): AcceptedObservation8385? {
        if (!PumpCurveKeys7269.isPumpMint8658(mint)) return null
        val r = rows[mint] ?: return null
        return synchronized(r) { AcceptedObservation8385(r.atMs, if (r.accountObserved) "ACCOUNT" else "FRAME", r.version8385) }
    }
    /**
     * Pure (V5.0.8418, review d1cd74f2c): does an observation at [newAtMs] replace the stored one at [storedAtMs]? A newer one
     * does; an equal timestamp does only when an ACCOUNT read meets a stored FRAME (a websocket frame and the account read
     * stamped in the same ms left accountObserved=false, so an accountRequired reserve wait could not resume).
     */
    fun accepts8418(newAtMs: Long, storedAtMs: Long, newAccount: Boolean, storedAccount: Boolean): Boolean =
        newAtMs > storedAtMs || (newAtMs == storedAtMs && newAccount && !storedAccount)

    // ── V5.0.9729 §A_TRADE_IS_AS_OLD_AS_THE_CHAIN_SAYS — the program tape wrote every trade's reserves, and the coin's price,
    //    stamped with the moment the phone read it. On the 25 Dec report 37 % of the free tape's trades reached the phone 5 to 30 s
    //    after the chain, so an old trade replaced a newer read of the curve account and passed every freshness limit as a price
    //    of now: 4PFY still read x1.78 for its partial after the pool had fallen under the entry. A trade now carries its
    //    own chain second, and one older than what is already known about the curve changes nothing. ──
    private val lateTrades9729 = AtomicLong(0)

    /**
     * Pure: the time to file a trade of chain time [eventMs] under, or 0 when the curve is already known later than that. The
     * program states whole seconds: a second trade of the same second follows the first one filed; an account read of that same
     * second (stamped at receipt, after the trades it contains) stands.
     */
    fun tradeTime9729(eventMs: Long, storedAtMs: Long, storedByTrade: Boolean, nowMs: Long): Long {
        val at = if (eventMs <= 0L) nowMs else minOf(eventMs, nowMs)
        return when {
            at > storedAtMs -> at
            storedByTrade && storedAtMs / 1_000L == at / 1_000L -> storedAtMs + 1L
            else -> 0L
        }
    }

    /** The time to file this coin's trade under ([tradeTime9729]), 0 = the curve is already known later. */
    fun tradeAt9729(mint: String, eventMs: Long, nowMs: Long): Long {
        val r = rows[mint.trim()]
        val at = if (r == null) tradeTime9729(eventMs, 0L, false, nowMs)
            else synchronized(r) { tradeTime9729(eventMs, r.atMs, r.byTrade9729, nowMs) }
        if (at == 0L) lateTrades9729.incrementAndGet()
        return at
    }

    private val pairedWrites9106 = AtomicLong(0)

    /**
     * V5.0.9106 — the real SOL value in [mint]'s active curve for a price of [priceSol]: a SOL curve's own invariant
     * ([realSolFromPrice8418]); a paired curve's observed real quote reserves in SOL (its invariant is not the 30-SOL one).
     */
    fun realSolFor9106(mint: String, priceSol: Double, nowMs: Long = System.currentTimeMillis()): Double =
        if (!com.lifecyclebot.network.QuoteTruth8952.quoteIdentityReady9320(mint)) 0.0
        else if (com.lifecyclebot.network.QuoteTruth8952.nonSol8952(mint.trim())) realSolIfActive8046(mint, nowMs) ?: 0.0
        else realSolFromPrice8418(priceSol)

    private fun put(mint: String, vSol: Double, vTok: Double, real: Double, atMs: Long, accountObserved: Boolean, converted9106: Boolean = false,
                    byTrade9729: Boolean = false): AcceptedObservation8385? {
        val m = mint.trim()
        if (!PumpCurveKeys7269.isPumpMint8658(m) || atMs <= 0L) return null
        // V5.0.8952 — a curve quoted in USDC or another pump.fun coin is not a 30-SOL curve: its reserves are not lamports
        // V5.0.9106 — unless the caller converted them (an event's own quote amounts, or an account read through
        //    QuoteTruth8952.lamportFactor9106)
        if (!converted9106 && !com.lifecyclebot.network.QuoteTruth8952.quoteIdentityReady9320(m)) { com.lifecyclebot.network.QuoteTruth8952.noteCurveRefused8952(); return null }
        if (!converted9106 && com.lifecyclebot.network.QuoteTruth8952.nonSol8952(m)) { com.lifecyclebot.network.QuoteTruth8952.noteCurveRefused8952(); return null }
        if (rows.size >= MAX_MINTS && !rows.containsKey(m)) trim(atMs)
        val r = rows.computeIfAbsent(m) { Row(vSol, vTok, real, 0L, accountObserved) }
        val accepted = synchronized(r) {
            // A newer trade frame must not delete a still-fresh account proof. Retain its
            // own source time, including a delayed account response older than the latest
            // frame. It never overwrites the latest price/reserve row or gains that row's clock.
            if (accountObserved && vSol.isFinite() && vSol > 0.0 && vTok.isFinite() && vTok > 0.0 &&
                real.isFinite() && real >= 0.0 && atMs > (r.accountSnapshot8522?.observedAtMs ?: 0L)) {
                r.accountSnapshot8522 = ExitReserveObservation(vSol, vTok, real, atMs)
            }
            if (!accepts8418(atMs, r.atMs, accountObserved, r.accountObserved)) return null   // V5.0.8418 — an ACCOUNT read wins a same-ms tie
            r.virtualSol = vSol
            r.virtualTokens = if (vTok.isFinite() && vTok > 0.0) vTok else Double.NaN
            r.realSol = real
            r.atMs = atMs
            r.accountObserved = accountObserved
            r.byTrade9729 = byTrade9729
            r.version8385 = notes.incrementAndGet()
            AcceptedObservation8385(atMs, if (accountObserved) "ACCOUNT" else "FRAME", r.version8385)
        }
        try { com.lifecyclebot.engine.HydrationReeval8343.onCurveRead8343(m, real, atMs) } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.TicketRetry8327.onReserveObserved8385(m, accepted.atMs, accepted.source, accepted.version) } catch (_: Throwable) {}
        if (accountObserved) try { capFromCurve8952(m, vSol, vTok, atMs) } catch (_: Throwable) {}   // V5.0.8952
        if (accountObserved) try { priceFromCurve8963(m, vSol, vTok, atMs) } catch (_: Throwable) {}   // V5.0.8963
        // Publish this account's cap and price before launching a review that reads them.
        try {
            val now = System.currentTimeMillis()
            if (InputLanded9411.curveAnswers9411(m, InputLanded9411.MCAP_9411, atMs, real, now))
                InputLanded9411.landed9411(m, InputLanded9411.MCAP_9411, capReadable9422 = MintSupply8418.wholeOrZero8418(m) > 0.0)
            if (InputLanded9411.curveAnswers9411(m, InputLanded9411.LIQ_9411, atMs, real, now))
                InputLanded9411.landed9411(m, InputLanded9411.LIQ_9411)
        } catch (_: Throwable) {}
        if (accountObserved && vSol.isFinite() && vSol > 0 && vTok.isFinite() && vTok > 0 && real.isFinite() && real >= 0) ChainConfirm8950.marketObserved8959(m, atMs)
        return accepted
    }

    /**
     * V5.0.8952 §THE_CURVE_PRICES_ITS_OWN_CAP — owner, 23 Nov 00:14: "do all above now" (the cap the lanes read). Measured on
     * the owner's 22 Nov dataset: 17,137 pump.fun reads with a live curve reading, the cap the lanes read against the cap the
     * curve gives (pump.fun's invariant, real SOL from the curve progress, SOL $70): within 15 % on 62.2 %, 2x+ HIGH on 17.6 %,
     * 1.15-2x high on 12.9 %, low on 7.3 %; on the first tenth of the curve only 57.0 % agreed. A coin on an active curve
     * has its cap from the curve: an ACCOUNT read of the curve (the chain itself, not a relayed stream frame) writes the cap
     * at CHAIN rank — the curve's spot price x the mint account's verified supply (MintSupply8418; unread supply: no write)
     * — so for the chain hold (TokenFacts.PRICE_CHAIN_HOLD_MS) no provider's cap replaces it; at most once per
     * [CAP_GAP_MS_8952] per coin, never for a graduated curve.
     */
    private const val CAP_GAP_MS_8952 = 2_000L
    private val capAt8952 = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val capWritten8952 = java.util.concurrent.atomic.AtomicLong(0L)
    private fun capFromCurve8952(mint: String, vSol: Double, vTok: Double, atMs: Long) {
        if (atMs - (capAt8952[mint] ?: 0L) < CAP_GAP_MS_8952) return
        if (try { com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(mint) } catch (_: Throwable) { false }) return
        val ts = try { com.lifecyclebot.engine.HandoffRoute8180.tokenFor8180(mint) } catch (_: Throwable) { null } ?: return
        val solUsd = try { com.lifecyclebot.engine.WalletManager.lastKnownSolPrice } catch (_: Throwable) { 0.0 }
        val supply = try { MintSupply8418.wholeOrRequest8418(mint) } catch (_: Throwable) { 0.0 }
        val mcap = mcapUsdFromCurve8399(vSol, vTok, solUsd, supply)
        if (!mcap.isFinite() || mcap <= 0.0) return
        if (capAt8952.size > 6_000) capAt8952.entries.removeIf { atMs - it.value > 10L * 60_000L }
        capAt8952[mint] = atMs
        if (TokenFacts.writeSnapshot(ts, TokenFacts.Field.MCAP_USD, mcap, "CURVE_CAP_8952", TokenFacts.Rank.CHAIN, atMs)) capWritten8952.incrementAndGet()
    }
    fun capWritten8952(): Long = capWritten8952.get()

    /** V5.0.8963 — an active curve's account read is its price (virtual SOL / virtual tokens x SOL/USD): ChainPrice8963. */
    private fun priceFromCurve8963(mint: String, vSol: Double, vTok: Double, atMs: Long) {
        if (!(vSol > 0.0 && vTok > 0.0)) return
        if (try { com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(mint) } catch (_: Throwable) { false }) return
        val solUsd = try { com.lifecyclebot.engine.WalletManager.freshSolPrice8163(System.currentTimeMillis()) } catch (_: Throwable) { 0.0 }
        if (!(solUsd > 0.0)) return
        ChainPrice8963.publish8963(mint, priceSol7951(vSol, vTok) * solUsd, ChainPrice8963.CURVE_SOURCE_8963, atMs)
    }

    private fun trim(nowMs: Long) {
        rows.entries.removeIf { nowMs - it.value.atMs > CURVE_TTL_MS }
        if (rows.size >= MAX_MINTS) rows.entries.sortedBy { it.value.atMs }.take(MAX_MINTS / 10).forEach { rows.remove(it.key) }
    }

    /**
     * Pure: the curve's sellable SOL. [graduated] uses the last real SOL (what
     * migrated) for [GRADUATED_TTL_MS] only; an active curve's reading stays good
     * for [CURVE_TTL_MS] (reserves only move on trades, and trades refresh it).
     */
    fun liquiditySolFor7951(realSol: Double, ageMs: Long, graduated: Boolean): Double {
        if (!realSol.isFinite() || realSol <= 0.0 || ageMs < 0L) return 0.0
        val ttl = if (graduated) GRADUATED_TTL_MS else CURVE_TTL_MS
        return if (ageMs <= ttl) realSol else 0.0
    }

    /** Observed curve liquidity in SOL for [mint], or 0.0 when none is known. */
    fun liquiditySol7951(mint: String, nowMs: Long = System.currentTimeMillis()): Double {
        if (!PumpCurveKeys7269.isPumpMint8658(mint)) return 0.0
        val r = rows[mint.trim()] ?: return 0.0
        val graduated = try { com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(mint) } catch (_: Throwable) { false }
        val sol = liquiditySolFor7951(r.realSol, nowMs - r.atMs, graduated)
        if (sol > 0.0) {
            liquidityServed.incrementAndGet()
            try { PipelineHealthCollector.labelInc(if (graduated) "CURVE_LIQ_GRADUATED_POOL_7951" else "CURVE_LIQ_FROM_RESERVES_7951") } catch (_: Throwable) {}
        }
        return sol
    }

    /** Spot price in SOL per token from reserves of an active curve observed within [maxAgeMs], or 0.0. */
    /** V5.0.8198 — an ACTIVE (not graduated) curve's virtual reserves (SOL, tokens) read within [maxAgeMs], else null. */
    data class ExitReserveObservation(val virtualSol: Double, val virtualTokens: Double,
                                      val realSol: Double, val observedAtMs: Long)

    /** V5.0.9729 — a curve whose account is streamed and has not moved since [r] was read is known as of the stream's last message. */
    private fun knownAt9729(mint: String, r: Row): Long =
        maxOf(r.atMs, try { com.lifecyclebot.network.CurveTicks7968.unchangedSince9729(mint, r.atMs) } catch (_: Throwable) { 0L })

    fun activeExitObservation(mint: String, nowMs: Long, maxAgeMs: Long, extendIfUnchanged: Boolean = true): ExitReserveObservation? {
        if (!PumpCurveKeys7269.isPumpMint8658(mint)) return null
        val r = rows[mint.trim()] ?: return null
        if (try { com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(mint) } catch (_: Throwable) { true }) return null
        return synchronized(r) {
            // V5.0.8512 — a row the stream wrote after the caller read its clock is the freshest read, not an unknown one
            // (the same future-stamp defect as WalletManager.freshSolPrice8163): accepted up to 60 s newer than nowMs.
            val at = if (extendIfUnchanged) knownAt9729(mint.trim(), r) else r.atMs
            if ((nowMs - r.atMs !in -60_000L..maxAgeMs && nowMs - at !in -60_000L..maxAgeMs) || !r.virtualSol.isFinite() || r.virtualSol <= 0.0 ||
                !r.virtualTokens.isFinite() || r.virtualTokens <= 0.0 || !r.realSol.isFinite() || r.realSol < 0.0) null
            else ExitReserveObservation(r.virtualSol, r.virtualTokens, r.realSol, at)
        }
    }

    fun priceSolFor7951(mint: String, nowMs: Long, maxAgeMs: Long): Double {
        if (!PumpCurveKeys7269.isPumpMint8658(mint)) return 0.0
        val r = rows[mint.trim()] ?: return 0.0
        if (nowMs - knownAt9729(mint.trim(), r) !in 0L..maxAgeMs) return 0.0
        if (try { com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(mint) } catch (_: Throwable) { false }) return 0.0
        return priceSol7951(r.virtualSol, r.virtualTokens)
    }

    /**
     * V5.0.8046 — the SOL buyers have actually put into an ACTIVE (not graduated) curve, from a reading inside the
     * curve TTL; null when the curve is unknown, stale or graduated. 0.2 means "nobody bought": distinct from unknown.
     */
    fun realSolIfActive8046(mint: String, nowMs: Long = System.currentTimeMillis()): Double? {
        if (!PumpCurveKeys7269.isPumpMint8658(mint)) return null
        val r = rows[mint.trim()] ?: return null
        if (nowMs - r.atMs !in 0L..CURVE_TTL_MS) return null
        if (try { com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(mint) } catch (_: Throwable) { false }) return null
        return r.realSol.takeIf { it.isFinite() && it >= 0.0 }
    }

    /**
     * V5.0.9007 — the real SOL in [mint]'s ACTIVE pump.fun curve from a reading (a pump.fun program trade / create frame or
     * an account read) at most [maxAgeMs] old; null when there is none, it is older, or the coin graduated.
     */
    fun freshRealSol9007(mint: String, nowMs: Long, maxAgeMs: Long = 30_000L): Double? {
        if (!PumpCurveKeys7269.isPumpMint8658(mint)) return null
        val r = rows[mint.trim()] ?: return null
        if (nowMs - knownAt9729(mint.trim(), r) !in -5_000L..maxAgeMs) return null
        if (try { com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(mint) } catch (_: Throwable) { true }) return null
        return r.realSol.takeIf { it.isFinite() && it >= 0.0 }
    }

    /** A fresh account read, distinct from virtual-reserve arithmetic on a stream frame. */
    fun accountRealSol8253(mint: String, nowMs: Long): Double? {
        if (!PumpCurveKeys7269.isPumpMint8658(mint)) return null
        val r = rows[mint.trim()] ?: return null
        if (try { com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(mint) } catch (_: Throwable) { true }) return null
        return synchronized(r) {
            if (!r.accountObserved || !LaunchCohort8173.reserveFresh8174(r.atMs, nowMs)) null
            else r.realSol.takeIf { it.isFinite() && it >= 0.0 }
        }
    }

    /** One atomic, dated account observation for safety; stream arithmetic and stale rows are not ownership proof. */
    fun accountObservation8522(mint: String, nowMs: Long, maxAgeMs: Long = 30_000L): ExitReserveObservation? {
        if (!PumpCurveKeys7269.isPumpMint8658(mint)) return null
        val r = rows[mint.trim()] ?: return null
        if (try { com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(mint) } catch (_: Throwable) { true }) return null
        return synchronized(r) {
            val account = r.accountSnapshot8522
            if (account == null || account.observedAtMs <= 0L || nowMs - account.observedAtMs !in -5_000L..maxAgeMs) null
            // A newer observed empty/unsafe curve cannot use an older healthy account read.
            else if (r.atMs > account.observedAtMs && r.realSol.isFinite() &&
                r.realSol < com.lifecyclebot.engine.LaneAgeLiquidityTruth8140.CURVE_EXIT_MIN_REAL_SOL_8319) null
            else account
        }
    }

    /** V5.0.8173 — when [mint]'s curve reading was observed (epoch ms), or null when none is held (LaunchCohort8173). */
    fun readingAtMs8173(mint: String): Long? = if (PumpCurveKeys7269.isPumpMint8658(mint)) rows[mint.trim()]?.atMs else null

    /** True when this mint's curve reserves have been observed. */
    fun known7951(mint: String): Boolean = PumpCurveKeys7269.isPumpMint8658(mint) && rows.containsKey(mint.trim())

    fun statusLine7951(): String = "curveReserves7951 mints=${rows.size} notes=${notes.get()} liqServed=${liquidityServed.get()} pairedWrites9106=${pairedWrites9106.get()} olderTrades9729=${lateTrades9729.get()}"

    internal fun resetForTest7951() { rows.clear(); notes.set(0); liquidityServed.set(0); pairedWrites9106.set(0) }
}
