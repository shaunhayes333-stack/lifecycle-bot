package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8037 — one liquidity number for every decision.
 *
 * 5.0.8036 log (VOCAT, ranked #1 of 296): the V3 scorer saw liq=$8,471 (TokenMapAuthority.observedLiquidityUsd —
 * the tick, then the discovery token map, then curve reserves), while the lane scorers, the Field Manual card and
 * the net-edge gate read the raw tick field ts.lastLiquidityUsd, which is 0 for pump.fun curve coins and fresh pools.
 * The same coin was "$8.5K deep" to one brain and "$0, cost 24%, exit cannot be costed" to the rest:
 * SHITCOIN NATIVE_LIQ_TOO_LOW=1,607 · EXPRESS NATIVE_LIQ_TOO_LOW=1,570 · MOONSHOT "Low liquidity $0" · net edge
 * lastCost=23.5% refusing 80 coins · first sight refused 76.
 *
 * [hydrate8037] fills a missing (<= 0) tick liquidity with the observed value before a decision reads it. The tick is
 * the newest reading (polls and real intake observations replace it up or down, V5.0.8418); it never invents depth: an unobserved coin stays 0 and
 * its own gates (ZERO_LIQUIDITY, Field Manual "no priced liquidity") still decide it. V5.0.8038: a fresh read of the
 * pool's vaults on chain (OnChainDepth8038) replaces any API figure, up or down — the chain is the depth.
 */
object LiquidityTruth8037 {
    private val hydrated = AtomicLong(0)
    private val stillUnknown = AtomicLong(0)
    private val chainApplied = AtomicLong(0)
    private val curveRealApplied8046 = AtomicLong(0)
    private val restoredAsked8551 = AtomicLong(0)

    // V5.0.8551 — superseded V5.0.8343 `write8343` (this object's private field write): every reading below is OFFERED to
    // the one store (TokenFacts.writeLiquidity) with its source, rank and observation time; the store keeps the newest /
    // strongest, mirrors ts.lastLiquidityUsd + ts.tokenMap.liquidityUsd and fires the 8343 hydration arrival on a first fill.

    /**
     * V5.0.8346 — CurveReserves7951.noteFrame7951 / noteAccount7951: a curve observation ([realSol] real SOL, an active
     * curve only) lands in the tick liquidity THE MOMENT it arrives, through [write8343] so the 8343 resume hook fires on
     * the frame, not on the next lane read (8344: liquidity still unknown 1,003 while PumpPortal streamed 19,912 prints).
     * Up or down — the curve's own account, as [hydrate8037] writes it. Nothing without a token row, a SOL price or a
     * positive reading (a 0 real SOL curve is "nobody bought": the lanes' floors judge it from the tick they hold).
     */
    fun onCurveObserved8346(mint: String, realSol: Double, fromAccount: Boolean, atMs: Long = System.currentTimeMillis()) {
        if (!(realSol.isFinite() && realSol > 0.0)) return
        if (try { com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(mint) } catch (_: Throwable) { true }) return
        val ts = try { com.lifecyclebot.engine.BotService.status.tokens[mint.trim()] } catch (_: Throwable) { null } ?: return
        val solUsd = try { com.lifecyclebot.engine.WalletManager.lastKnownSolPrice } catch (_: Throwable) { 0.0 }
        if (!(solUsd.isFinite() && solUsd > 0.0)) return
        val usd = realSol * solUsd
        if (!TokenFacts.writeLiquidity(ts, usd, if (fromAccount) "CURVE_ACCOUNT_7951" else "CURVE_FRAME_7951", TokenFacts.Rank.CHAIN, atMs)) return
        try { MarketEvidence8346.noteCurveWrite8346(fromAccount) } catch (_: Throwable) {}
    }

    /**
     * V5.0.8418 — GradTicks8018: a held pool's vault changed; its SOL side in USD is the tick liquidity now (up or down),
     * through [write8343]. Any venue (graduated coins included): the vault is the pool's own account.
     */
    fun onPoolVaultObserved8418(mint: String, usd: Double) {
        if (!(usd.isFinite() && usd > 0.0)) return
        val ts = try { com.lifecyclebot.engine.BotService.status.tokens[mint.trim()] } catch (_: Throwable) { null } ?: return
        if (!TokenFacts.writeLiquidity(ts, usd, "POOL_VAULT_8418", TokenFacts.Rank.CHAIN, System.currentTimeMillis())) return
        try { MarketEvidence8346.noteCurveWrite8346(true) } catch (_: Throwable) {}
    }

    /** Pure: the value to write when the tick has no liquidity but an observation does, else null. */
    fun fill8037(tickUsd: Double, observedUsd: Double): Double? =
        if (!(tickUsd > 0.0) && observedUsd.isFinite() && observedUsd > 0.0) observedUsd else null

    /**
     * The liquidity every decision reads for [ts] — the store's fact (TokenFacts, V5.0.8551). Before answering, the
     * readings only the chain and the curve can give are offered to the store with their own observation times (a curve /
     * vault read already offered on arrival is simply refused as not newer), and an empty slot is filled from the newest
     * observed figure (resolver: chain cache / DexScreener pair / sweep row; then the token map's own figures). The store's
     * rule picks between them, so every reader — this function, TokenMapAuthority.observedLiquidityUsd, the raw field —
     * returns the same number. A coin whose depth is unknown or only restored from an archive gets a chain read queued.
     */
    private val buyFloorApplied9912 = AtomicLong(0L)
    private val buyAt9912 = ThreadLocal.withInitial { LongArray(1) }

    private val chainReserves9918 = AtomicLong(0L)

    /**
     * V5.0.9918 (R607): the curve's depth from the chain's own last statement of its reserves (a decoded trade event at its chain
     * second, or an account read) in the coin's record, when that statement is at least as new as the reading this store holds,
     * or when the held reading is a stream frame stamped with the phone's clock and the chain's statement is under 30 s old.
     * Without one, the floor from the coin's own newest buy (R604) is the fallback. [curveReal] is the reading's real SOL.
     */
    private fun buyFloor9912(ts: TokenState, curveReal: Double?, now: Long) {
        val mint = ts.mint
        if (!com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint) || com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(mint)) return
        if (!com.lifecyclebot.network.QuoteTruth8952.solCurveKnown9865(mint)) return
        val solUsd = try { com.lifecyclebot.engine.WalletManager.lastKnownSolPrice } catch (_: Throwable) { 0.0 }
        if (!solUsd.isFinite() || solUsd <= 0.0) return
        val readAt = CurveReserves7951.readingAtMs8173(mint) ?: 0L
        val at = buyAt9912.get()
        val chain = CoinRecord9909.reservesReal9918(mint, at)
        if (!chain.isNaN() && (at[0] >= readAt || (CurveReserves7951.phoneStampedFrame9918(mint) && now - at[0] in 0L..CHAIN_FRESH_MS_9918))) {
            if (TokenFacts.writeLiquidity(ts, chain * solUsd, "CHAIN_RESERVES_9918", TokenFacts.Rank.CHAIN, at[0], now)) chainReserves9918.incrementAndGet()
            return
        }
        val floor = CoinRecord9909.curveBuyFloorSol9912(mint, readAt, at)
        if (floor.isNaN() || floor <= (curveReal ?: 0.0)) return
        if (TokenFacts.writeLiquidity(ts, floor * solUsd, "OWN_BUY_FLOOR_9912", TokenFacts.Rank.CHAIN, at[0], now)) buyFloorApplied9912.incrementAndGet()
    }

    /** V5.0.9918 — a chain statement of the reserves this young beats a phone-stamped stream frame. */
    const val CHAIN_FRESH_MS_9918 = 30_000L

    fun buyFloorLine9912(): String = "buyFloor9912{applied=${buyFloorApplied9912.get()} chainReserves9918=${chainReserves9918.get()}}"

    fun hydrate8037(ts: TokenState): Double {
        val now = System.currentTimeMillis()
        // V5.0.8046 — an active pump.fun curve's liquidity is the SOL buyers actually put in, not its 30 SOL of virtual
        // reserves: 5.0.8043 MOONSHOT read DOGO-type launches as liq=$2.6-3.1K at a $3-4K cap while the wallet showed
        // $1-2 (nobody had bought). Set up or down — this is the curve's own account.
        // V5.0.8173 — a stale curve reading is checked against a newer executed price and re-read from chain (LaunchCohort8173).
        val curveReal = try { LaunchCohort8173.curveRealSolFor8173(ts, now) } catch (_: Throwable) { null }
        if (curveReal != null) {
            val solUsd = try { com.lifecyclebot.engine.WalletManager.lastKnownSolPrice } catch (_: Throwable) { 0.0 }
            if (solUsd.isFinite() && solUsd > 0.0) {
                // The curve's own reading is a CHAIN fact at its read time; a price-implied stand-in (stale curve) is derived.
                val raw = try { CurveReserves7951.realSolIfActive8046(ts.mint, now) } catch (_: Throwable) { null }
                val readAt = try { CurveReserves7951.readingAtMs8173(ts.mint) } catch (_: Throwable) { null }
                val read = raw != null && readAt != null && raw == curveReal
                if (TokenFacts.writeLiquidity(ts, curveReal * solUsd, if (read) "CURVE_READ_8046" else "CURVE_PRICE_IMPLIED_8173",
                        if (read) TokenFacts.Rank.CHAIN else TokenFacts.Rank.AGGREGATE,
                        if (read) readAt ?: now else ts.lastPriceUpdate.takeIf { it > 0L } ?: now, now)) curveRealApplied8046.incrementAndGet()
            }
        }
        // V5.0.9912 (R604) §A_BUY_THE_CURVE_TOOK_IS_ITS_DEPTH — the 5.0.9902 report: Ck1sZx (Supertrump, +6,380 %) and 8w3PDT
        // (+376 %) reached SHITCOIN / EXPRESS / MOONSHOT at liq=$0 on a curve reading half a second old while the coin's own
        // trades priced it at $3,061 cap (about 9 SOL in the curve): the reading was older on the chain than the buys after it.
        // The coin's own newest trade, when it is a buy filed after that reading, sets a floor on the curve's real SOL from its
        // own price (CoinRecord9909.curveBuyFloorSol9912): the lanes read that, never a $0 the trades have already disproved.
        try { buyFloor9912(ts, curveReal, now) } catch (_: Throwable) {}
        // V5.0.8038 — a fresh on-chain read of the pool's vaults (OnChainDepth8038) is the depth, ahead of any API figure.
        val chain = try { OnChainDepth8038.chainDepthRead8551(ts.mint, now) } catch (_: Throwable) { null }
        if (chain != null && TokenFacts.writeLiquidity(ts, chain.first, "CHAIN_VAULT_8038", TokenFacts.Rank.CHAIN, chain.second, now))
            chainApplied.incrementAndGet()
        if (!(ts.lastLiquidityUsd > 0.0)) {
            val age = try { CanonicalTokenBirthTime7440.resolvedAgeMinutes(ts, now) } catch (_: Throwable) { null } ?: Double.NaN
            // V5.0.8554 — the fill carries its source's own observation time (superseded: stamped "now" — a 15-minute-old
            // pair or sweep figure entered the store as a fresh reading); the token map's own figure is dated by the map's update
            val timed = try { SetupFeatureResolver8169.observedLiquidityTimed8554(ts.mint, age, now) } catch (_: Throwable) { null }
            val obs = timed?.first ?: try { com.lifecyclebot.engine.TokenMapAuthority.mapLiquidityUsd8551(ts) } catch (_: Throwable) { 0.0 }
            val at = timed?.second ?: ts.tokenMap.updatedAtMs.takeIf { it in 1L..now } ?: now
            fill8037(ts.lastLiquidityUsd, obs)?.let {
                if (TokenFacts.writeLiquidity(ts, it, if (timed != null) "OBSERVED_FILL_8037" else "TOKEN_MAP_FILL_8037",
                        TokenFacts.Rank.AGGREGATE, at, now)) hydrated.incrementAndGet()
            }
        }
        // V5.0.8164 — an ACTIVE pump.fun curve with a priced cap but no reserve frame inside the curve TTL: its real SOL
        // follows from the cap by the curve's own invariant ([curveRealSolFromCap8048]), so it is derived, not invented.
        // 5.0.8162 fresh run: SHITCOIN NATIVE_LANE_LIQ_UNHYDRATED_DEFER=1,633 and EXPRESS 1,606 on curve coins whose
        // cap every scorer already used, and forward labels on the same coins costed at the 20% unknown-depth impact.
        // V5.0.8418 §A_CAP_IS_NOT_A_POOL — superseded: the cap-derived curve depth is no longer written. It is the cap
        // read back through an invariant (and a 1e9-supply assumption), not a reading of the curve, and safety / exit-floor
        // decisions read this field. Unknown depth stays unknown (0) and the curve / pool read below is queued; the
        // estimate is only counted, so the diag shows how often it would have stood in.
        if (!(ts.lastLiquidityUsd > 0.0) && curveDepthFromCap8164(ts) != null) curveCapDerived8164.incrementAndGet()
        val v = ts.lastLiquidityUsd
        // V5.0.8551 — an archive figure (restored, observation time unknown) is used, but a chain read is asked at once.
        if (v > 0.0 && TokenFacts.liquidityRestoredOnly(ts)) { restoredAsked8551.incrementAndGet(); try { OnChainDepth8038.needDepth8047(ts) } catch (_: Throwable) {} }
        if (!(v > 0.0)) {
            stillUnknown.incrementAndGet()
            // V5.0.8039 — unknown depth: read the coin's curve from the chain in the next batch.
            // V5.0.8047 — and its pool's vaults when it names one (graduated / other venues have no curve).
            try { OnChainDepth8038.needDepth8047(ts) } catch (_: Throwable) {}
        }
        return if (v.isFinite() && v > 0.0) v else 0.0
    }

    /**
     * Pure (V5.0.8048): the SOL buyers have put into a pump.fun curve, from its market cap in SOL. The curve holds
     * 30 + r virtual SOL against 30 x 1.073B / (30 + r) virtual tokens over a 1B supply, so cap = (30 + r)^2 / 32.19.
     * Replaces the intake guesses (cap x 0.85, virtual reserves x a hard-coded $170) that fed every gate a fake depth.
     */
    /** V5.0.8164 — USD depth of an active (not graduated) pump.fun curve from its trusted cap, or null. */
    private fun curveDepthFromCap8164(ts: TokenState): Double? {
        val mint = ts.mint
        if (mint.isBlank()) return null
        if (!(try { com.lifecyclebot.network.PumpFunDirectApi.isPumpFunMint(mint) } catch (_: Throwable) { false })) return null
        if (try { com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(mint) } catch (_: Throwable) { true }) return null
        val solUsd = try { com.lifecyclebot.engine.WalletManager.lastKnownSolPrice } catch (_: Throwable) { 0.0 }
        val trusted = try { TrustedMcap8019.mcap8019(ts) } catch (_: Throwable) { Double.NaN }
        val capUsd = curveCapUsd8317(mint, trusted, ts.lastPrice)
        if (!(trusted > 0.0) && capUsd.isFinite()) capFromPrice8317.incrementAndGet()
        return curveDepthUsd8164(capUsd, solUsd)
    }

    private val capFromPrice8317 = AtomicLong(0)

    /**
     * Pure (V5.0.8317): the cap an active curve's depth is derived from — the trusted cap when it is priced; else, for a
     * *pump mint with an observed price, price x the curve's fixed 1e9 supply (TrustedMcap8019.PUMP_SUPPLY_8019). 8314:
     * TrustedMcap8019.mcap8019 returned the row cap (0) when the price source was not independent, so a brand-new curve
     * priced only by its own snapshot read $0 of depth — under the $500 live floor — just as it started running. Any other
     * mint, or no price: NaN (nothing is derived). The depth itself still follows the curve invariant ([curveDepthUsd8164]).
     */
    fun curveCapUsd8317(mint: String, trustedCapUsd: Double, lastPriceUsd: Double): Double = when {
        trustedCapUsd.isFinite() && trustedCapUsd > 0.0 -> trustedCapUsd
        com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint) && lastPriceUsd.isFinite() && lastPriceUsd > 0.0 -> lastPriceUsd * TrustedMcap8019.PUMP_SUPPLY_8019
        else -> Double.NaN
    }

    /**
     * Pure (V5.0.8164): the curve's real SOL in USD from a cap in USD. Null when the price or cap is unknown, or the cap
     * is past what an active curve can carry ([MAX_ACTIVE_CURVE_CAP_SOL_8164]: the curve completes near 85 real SOL).
     */
    fun curveDepthUsd8164(capUsd: Double, solUsd: Double): Double? {
        if (!(capUsd.isFinite() && capUsd > 0.0 && solUsd.isFinite() && solUsd > 0.0)) return null
        val capSol = EconomicUnitInvariant7061.usdToSol(capUsd, solUsd)
        if (capSol > MAX_ACTIVE_CURVE_CAP_SOL_8164) return null
        val real = curveRealSolFromCap8048(capSol)
        return if (real > 0.0) real * solUsd else null
    }

    private const val MAX_ACTIVE_CURVE_CAP_SOL_8164 = 411.0   // (30 + 85)^2 / 32.19: the curve completes at ~85 real SOL
    private val curveCapDerived8164 = AtomicLong(0)

    fun curveRealSolFromCap8048(capSol: Double): Double =
        if (capSol.isFinite() && capSol > 0.0) (kotlin.math.sqrt(capSol * 30.0 * 1.073) - 30.0).coerceAtLeast(0.0) else 0.0

    // ── V5.0.8418 §A_CAP_IS_NOT_A_POOL / §NEWER_REPLACES_OLDER ──────────────────────────────────────────────────────────
    //
    // Intake producers that only know a cap (PumpPortal WS, launch heat, band entry, the pump.fun coin scan's fallback)
    // derive a depth from it for their own admission rule. That figure is tagged here and never becomes the tick
    // liquidity safety and exit floors read. A real intake observation replaces the tick up OR down (the old max-take
    // kept the largest historical figure after the pool had drained), except while the chain itself holds the answer.

    private val capDerivedAt8418 = java.util.concurrent.ConcurrentHashMap<String, Double>()
    private val capDerivedRefused8418 = AtomicLong(0)
    private val intakeLowered8418 = AtomicLong(0)

    /** Intake producers: [usd] was derived from a market cap for [mint]. Returns [usd] unchanged (call-site wrapper). */
    fun capDerived8418(mint: String, usd: Double): Double {
        val m = mint.trim()
        if (m.isNotBlank() && usd.isFinite() && usd > 0.0) {
            if (capDerivedAt8418.size > 4_000) capDerivedAt8418.clear()
            capDerivedAt8418[m] = usd
        }
        return usd
    }

    /** True when [usd] is the cap-derived figure recorded for [mint]. */
    fun isCapDerived8418(mint: String, usd: Double): Boolean {
        val d = capDerivedAt8418[mint.trim()] ?: return false
        return usd.isFinite() && kotlin.math.abs(d - usd) <= 1e-6 * maxOf(1.0, d)
    }

    /** Pure: an intake figure writes the tick when it is a positive real observation that differs (up or down). */
    fun intakeWrites8418(tickUsd: Double, intakeUsd: Double, capDerived: Boolean, chainHeld: Boolean): Boolean =
        intakeUsd.isFinite() && intakeUsd > 0.0 && !capDerived && !chainHeld && intakeUsd != tickUsd

    /** The chain holds [ts]'s depth now: a fresh vault read of its pool or an active curve's fresh reserves. */
    fun chainHeld8418(ts: TokenState, nowMs: Long = System.currentTimeMillis()): Boolean {
        val vault = try { OnChainDepth8038.freshRead8198(ts.mint, 90_000L, nowMs) != null } catch (_: Throwable) { false }
        if (vault) return true
        return try { CurveReserves7951.realSolIfActive8046(ts.mint, nowMs) != null } catch (_: Throwable) { false }
    }

    /** HydrationReeval8343.intakeLiquidity8345: counts an intake figure refused as cap-derived / a decline written. */
    fun noteIntake8418(capDerived: Boolean, lowered: Boolean) {
        if (capDerived) capDerivedRefused8418.incrementAndGet()
        if (lowered) intakeLowered8418.incrementAndGet()
    }

    /** Pure: the liquidity a decision reads from a current and an earlier reading — the current one when known. */
    fun latest8418(currentUsd: Double, earlierUsd: Double): Double = when {
        currentUsd.isFinite() && currentUsd > 0.0 -> currentUsd
        earlierUsd.isFinite() && earlierUsd > 0.0 -> earlierUsd
        else -> 0.0
    }

    fun statusLine(): String =
        "curveReal=${curveRealApplied8046.get()} curveCapEstimateNotWritten8418=${curveCapDerived8164.get()} capFromPrice8317=${capFromPrice8317.get()} chainApplied=${chainApplied.get()} hydrated=${hydrated.get()} stillUnknown=${stillUnknown.get()} restoredAsked8551=${restoredAsked8551.get()} ${try { OnChainDepth8038.derivedPoolLine8489() } catch (_: Throwable) { "-" }} " +
            "intakeCapDerivedRefused8418=${capDerivedRefused8418.get()} ${buyFloorLine9912()} intakeLowered8418=${intakeLowered8418.get()} rule=chain vaults / curve account first (§8038), then tick, then observed (token map, curve reserves); a newer real observation replaces an older one up or down; a cap is never a depth (§8418)"
}
