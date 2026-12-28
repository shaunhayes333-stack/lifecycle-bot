package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607
import com.lifecyclebot.engine.truth.CurveReserves7951
import com.lifecyclebot.engine.truth.TokenFacts
import com.lifecyclebot.engine.truth.TradeTape8100

/** V5.0.9727 — whether a coin's own trade tape is its whole history, read from held fields only. */
internal object OwnTape9727 {
    private const val WITHIN_MS = 120_000L
    private const val PRICE_AGE_MS = 15_000L

    /** Pure: created in front of us at most two minutes ago, on its own curve, with a chain price at most 15 s old. */
    fun complete(bornAtMs: Long?, chainFed: Boolean, graduated: Boolean, priceUsd: Double, priceAtMs: Long, nowMs: Long): Boolean =
        bornAtMs != null && bornAtMs > 0L && nowMs - bornAtMs in 0L..WITHIN_MS && chainFed && !graduated &&
            priceUsd.isFinite() && priceUsd > 0.0 && priceAtMs > 0L && nowMs - priceAtMs in 0L..PRICE_AGE_MS

    fun fromBirth(ts: com.lifecyclebot.data.TokenState?, nowMs: Long): Boolean = try {
        ts != null && !ts.position.isOpen && com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(ts.mint) &&
            complete(FreshLaunchIntake8303.createBirthMs8303(ts.mint), ChainFedMarks8418.chainFed8418(ts.mint, nowMs),
                com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(ts.mint), ts.lastPrice, ts.lastPriceUpdate, nowMs)
    } catch (_: Throwable) { false }
}

/** Discovery only. A local chart can cover the current decision after the full-birth
 * shortcut expires. It cannot establish safety, the all-time peak or a trade approval. */
internal object LocalCurveChart9756 {
    private const val FRESH_MS = 5_000L

    internal fun covers(q: TradeTape8100.TapeBuf9652, now: Long): Boolean {
        var newest = 0L
        var prints = 0
        for (i in q.size - 1 downTo 0) {
            val at = q.atMsAt(i)
            if (now - at > ChartDirection9607.TAPE_FRESH_MS_9609) break
            if (at <= 0L || at > now || q.recvMsAt(i) !in 1L..now || q.isPriceOnlyAt(i)) continue
            if (q.poolStrAt(i) != TradeTape8100.VENUE_CURVE_8285) return false
            if (q.isInferredAt(i) || !q.isSourceTimeKnownAt(i) ||
                !q.solAt(i).isFinite() || q.solAt(i) <= 0.0 || !q.tokenQtyAt(i).isFinite() || q.tokenQtyAt(i) <= 0.0 ||
                !q.priceSolAt(i).isFinite() || q.priceSolAt(i) <= 0.0) continue
            if (newest == 0L) {
                if (now - at > FRESH_MS || now - q.recvMsAt(i) > FRESH_MS) return false
                newest = at
            }
            if (++prints >= ChartDirection9607.REAL_MIN_PRINTS_9609 &&
                newest - at >= ChartDirection9607.TAPE_MIN_SPAN_MS_9609) return true
        }
        return false
    }

    // The rank alone also covers unrelated vaults. Require one producer for both facts.
    internal fun curvePair(priceSource: String, capSource: String): Boolean = when (priceSource) {
        com.lifecyclebot.engine.truth.ChainPrice8963.CURVE_SOURCE_8963 -> capSource == priceSource
        com.lifecyclebot.network.HeliusCurveTape8354.SRC_HELIUS_CURVE_8354,
        "PUMP_PORTAL_TRADE_WS_7278" -> capSource == "CHAIN_PRINT_X_SUPPLY"
        else -> false
    }

    fun ready(ts: com.lifecyclebot.data.TokenState?, now: Long): Boolean {
        if (ts == null || ts.position.isOpen || !ChainFedMarks8418.chainFed8418(ts.mint, now)) return false
        return try {
            val birth = FreshLaunchIntake8303.createBirthMs8303(ts.mint) ?: return false
            if (birth <= 0L || now - birth !in 0L..3_600_000L) return false
            val facts = TokenFacts
            val price = facts.fact(ts, TokenFacts.Field.PRICE_USD) ?: return false
            val cap = facts.fact(ts, TokenFacts.Field.MCAP_USD) ?: return false
            if (!curvePair(price.source, cap.source) || price.rank != TokenFacts.Rank.CHAIN ||
                cap.rank != TokenFacts.Rank.CHAIN ||
                !facts.isReading(price.value) || !facts.isReading(cap.value) ||
                price.value != ts.lastPrice || price.observedAtMs != ts.lastPriceUpdate ||
                cap.value != ts.lastMcap || cap.observedAtMs != price.observedAtMs ||
                now - price.observedAtMs !in 0L..FRESH_MS) return false
            val curve = CurveReserves7951.activeExitObservation(ts.mint, now, FRESH_MS) ?: return false
            if (curve.realSol <= 0.0 || now - curve.observedAtMs !in 0L..FRESH_MS) return false
            TradeTape8100.onTape9737(ts.mint) { covers(it, now) } == true
        } catch (_: Exception) { false }
    }

    /**
     * V5.0.9797 §A_CHAIN_PRICED_COIN_DOES_NOT_WAIT_ON_THE_PAIR_HOST (R259) — owner, 28 Dec 2026: "ok go" (network calls out of the
     * decision pass). His 16:20 CPU sample: 18 pair reads on the decision thread (BotService.processTokenCycle -> getBestPair)
     * held the pass 27.6 s. A coin already paired once ([TokenState.pairAddress]) whose price is a chain reading under
     * [FRESH_MS] old (rank CHAIN, the very value and time the coin holds) is priced on device: its pair is the cached one while
     * fresh, else asked for in the batch lane, as a curve coin's already is ([ready]). An open position, a coin never paired and
     * a coin priced only by a provider still read the pair on the pass.
     */
    fun chainPriced9797(ts: com.lifecyclebot.data.TokenState?, now: Long): Boolean {
        if (ts == null || ts.position.isOpen || ts.pairAddress.isBlank()) return false
        val price = try { TokenFacts.fact(ts, TokenFacts.Field.PRICE_USD) } catch (_: Exception) { null } ?: return false
        return chainPriceFresh9797(price.rank == TokenFacts.Rank.CHAIN, price.value == ts.lastPrice && price.observedAtMs == ts.lastPriceUpdate,
            now - price.observedAtMs)
    }

    /** Pure (V5.0.9797). */
    internal fun chainPriceFresh9797(chainRank: Boolean, heldByCoin: Boolean, ageMs: Long): Boolean =
        chainRank && heldByCoin && ageMs in 0L..FRESH_MS
}
