package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441
import com.lifecyclebot.engine.truth.HeldExitQuote8189
import java.util.concurrent.ConcurrentHashMap

/**
 * V5.0.8418 §A_STOP_SELLS_ON_A_PRICE_THE_ROUTE_AGREES_WITH — the 8418 live journal (c92cda8e2), trigger mark vs fill:
 *   Ac6PLX   RAPID_CATASTROPHE_STOP (needs <= -25 %)  realised -3.3 % gross, 48 s after entry
 *   WJJkGmNB SWEEP_FLUID_FLOOR_-15  (needs <= -15 %)  realised -4.2 % gross
 *   9Pq7aLAb RAPID_FLUID_STOP                          realised -2.7 % gross
 * The 7385 guard already confirmed an off-basis mark with an executable quote — but only inside the first 45 s and only
 * for a short list of source names, so a lagging poll, a best-pair switch or a stale row sold positions at any later age.
 * Rule now: a LOSS stop (catastrophe, hard floor, fluid, sweep floor) whose trigger mark is not a chain read of the
 * position's own venue, nor an executable quote, asks the executable price first — at any age. A real dump still exits:
 * the quote agrees within seconds, and a mark at or under [BYPASS_PCT_8418] after [BYPASS_AGE_MS_8418] never waits.
 * Paper is never gated.
 *
 * V5.0.8419 (review of 8418) — two holes closed:
 *  1. The wait had no bound. With the 45 s expiry gone, a quote API that is down or routes nothing (MARK_EXECUTABLE_QUOTE_
 *     NO_ROUTE_7301) held a -15 % / -25 % stop until -60 %. An unconfirmed stop now fires on its mark once the executable
 *     price has been asked for [AWAIT_MAX_MS_8419] without an answer; a refutation counts only from a quote observed AFTER
 *     the ask (a 60 s-cached quote that pre-dates the mark cannot answer for it — 8094 H9NC5D: a lagging cached quote held a
 *     catastrophe stop from -23 % to -43 %), and a refuted stop now uses the held SELL refresh cadence.
 *  2. The coin's own chain state was off-basis. CurveTicks7968 (the bonding-curve account) and the decoded pump trades all
 *     carry PUMP_PORTAL_TRADE_WS_7278 (StopFeed8327: "those prints ARE the executable price"; 3,434 of the 8418 session's
 *     held marks), which the 7385 heuristic reads as a trade-stream observation — so every pump-curve stop was quote-gated
 *     at any age. StopFeed8327.chainMark8327 sources are on the position's basis here and in the rapid monitor.
 */
object StopMarkConfirm8418 {
    private const val BYPASS_PCT_8418 = -60.0
    private const val BYPASS_AGE_MS_8418 = 10_000L
    private val CHAIN_8418 = listOf("CURVE_RPC", "CURVE_ACCOUNT", "VAULT", "POOL_STATE", "ONCHAIN", "LOCKED_VENUE", "EXEC_QUOTE", "JUPITER_QUOTE", "EXECUTABLE")
    // V5.0.8419
    private const val AWAIT_MAX_MS_8419 = 5_000L   // V5.0.8487: was 15 s — the venue reserves answer first now
    private const val MAX_AWAITS_8419 = 2_048
    private const val RESERVE_ASK_MS_8486 = 3_000L   // a pending stop asks the venue for a read no older than this
    private val awaitSince8419 = ConcurrentHashMap<String, Long>()   // mint|entryTime -> when the executable price was first asked

    /** Pure: is a mark from [source] (pool [markPool]) on the basis of a position entered on [entryPool]? */
    fun onBasis8418(source: String, markPool: String, entryPool: String): Boolean {
        val s = source.uppercase()
        // V5.0.8681 — identity before name: a mark that names a DIFFERENT pool than the one the position was filled on is
        // not this bag's price, whatever chain feed produced it (a migrated coin's old curve, a second pool, a pair switch).
        if (poolsDisagree8681(markPool, entryPool)) return false
        if (identityUnproven8730(s, markPool, entryPool)) return false
        // V5.0.8419 — the coin's own chain state (curve account, decoded curve trade, pool vault / state) is the basis.
        if (StopFeed8327.chainMark8327(s)) return true
        if (CHAIN_8418.any { s.contains(it) }) return true
        if (s.contains("SYNTH") || s.contains("CAP_SEED") || s.contains("UNCORROBORATED") || s.contains("OBSERVATION") ||
            s.contains("ORACLE_FALLBACK") || s.contains("CANDIDATE_REFRESH") ||
            // V5.0.8769 — code audit (exits F8): the danger-zone refresh writes an aggregator price (DexScreener / Birdeye) with no
            // pool, and lastPricePoolAddr keeps the previous mark's pool, so it read as this bag's own venue.
            s.contains("DANGER_ZONE")) return false
        // a poll / stream print is on basis only when it names the position's own venue
        return entryPool.isNotBlank() && markPool.isNotBlank() && entryPool == markPool
    }

    /**
     * V5.0.8419 — pure: the rapid monitor's verdict. The 7385 heuristic ([legacyOffBasis]: SYNTH / PUMP_FUN_BC / TRADE_WS /
     * another pool) still marks a non-chain source off-basis, but it never overrides a chain mark of the coin itself.
     */
    fun offBasis8419(legacyOffBasis: Boolean, source: String, markPool: String, entryPool: String): Boolean =
        if (poolsDisagree8681(markPool, entryPool)) true
        else if (identityUnproven8730(source.uppercase(), markPool, entryPool)) true
        else if (StopFeed8327.chainMark8327(source)) false else legacyOffBasis || !onBasis8418(source, markPool, entryPool)

    /**
     * Pure (V5.0.8730) — owner's second diagnostic: "a recognised source label can sometimes establish trust even without a
     * definitive match to the actual pool used by the position". [poolsDisagree8681] rejects a mark only when BOTH pools are
     * known; a chain-feed label (curve read, curve trade frame, vault stream) with no pool on it was then this bag's price by
     * its name, for a position filled on a known pool (a migrated coin's stale curve, a second pool's vault). A position
     * whose entry pool is a real address now needs the mark to carry that pool; an executable quote for the held amount is
     * the one exception (it prices this bag wherever it routes). Mint-route (curve) entries and unknown entry pools are
     * unchanged. An unproven mark is off basis: the stop asks the venue and the route ([stopRefutedByVenue8489]).
     */
    private fun identityUnproven8730(sourceUpper: String, markPool: String, entryPool: String): Boolean {
        val e = entryPool.trim()
        if (e.length < 32 || e.startsWith("MINT_ROUTE:")) return false
        if (markPool.isNotBlank()) return false
        return !(sourceUpper.contains("EXEC_QUOTE") || sourceUpper.contains("JUPITER_QUOTE") || sourceUpper.contains("EXECUTABLE"))
    }

    /** Pure (V5.0.8681): both pools are known, real addresses, and differ. Blank or sentinel pools prove nothing. */
    fun poolsDisagree8681(markPool: String, entryPool: String): Boolean {
        val m = markPool.trim(); val e = entryPool.trim()
        if (m.length < 32 || e.length < 32) return false
        if (m.startsWith("MINT_ROUTE:") || e.startsWith("MINT_ROUTE:")) return false
        return m != e
    }

    /** Pure: the verdict given the executable price when one is fresh (null = not yet known). */
    fun executableBreaches8418(execPx: Double?, entryPx: Double, thresholdPct: Double): Boolean? {
        if (execPx == null || !execPx.isFinite() || execPx <= 0.0 || !entryPx.isFinite() || entryPx <= 0.0) return null
        return (execPx / entryPx - 1.0) * 100.0 <= thresholdPct
    }

    /**
     * V5.0.8419 — pure: the verdict of an executable quote [execPx] observed at [execAtMs] for an ask first made at
     * [askedAtMs]. A breach confirms at any age; a refutation needs a quote observed at or after the ask (null = not yet).
     */
    fun quoteVerdict8419(execPx: Double?, execAtMs: Long, askedAtMs: Long, entryPx: Double, thresholdPct: Double): Boolean? {
        val breached = executableBreaches8418(execPx, entryPx, thresholdPct) ?: return null
        if (breached) return true
        return if (execAtMs >= askedAtMs) false else null
    }

    /** The exact holding's newer SELL quote can refute an older bad mark, never a subsequent price tick. */
    fun feedbackVerdict8521(q: com.lifecyclebot.engine.truth.HeldExitQuote8189.Quote8189?, positionId: String,
                           raw: java.math.BigInteger, remainingCostSol: Double, markAtMs: Long,
                           nowMs: Long, thresholdPct: Double): Boolean? {
        if (q == null || q.positionId8521 != positionId || q.rawQty != raw ||
            nowMs - q.observedAtMs !in 0L..2_000L || q.observedAtMs < markAtMs ||
            !remainingCostSol.isFinite() || remainingCostSol <= 0.0) return null
        val proceeds = q.proceedsSol?.takeIf { it.isFinite() && it > 0.0 } ?: return null
        val sellCost = q.estimatedSellCostSol8521?.takeIf { it.isFinite() && it >= 0.0 } ?: return null
        return ((proceeds - sellCost).coerceAtLeast(0.0) / remainingCostSol - 1.0) * 100.0 <= thresholdPct
    }

    fun cachedSellQuoteVerdict8521(ts: TokenState, thresholdPct: Double, nowMs: Long = System.currentTimeMillis()): Boolean? {
        val p = stopLot9751(ts) ?: return null
        val markMs = ts.lastPriceUpdate
        val q = heldStopQuote9751(ts, markMs, nowMs) ?: return null
        if (!HeldExitQuote8189.bound9496(q, ts.mint, p)) return null
        return feedbackVerdict8521(q, p.positionId, p.remainingQtyRaw, p.entryCostSol - p.soldCostBasisSol,
            markMs, nowMs, thresholdPct)
    }

    /** V5.0.8419 — pure: an unconfirmed loss stop fires on its own mark once the ask is [AWAIT_MAX_MS_8419] old. */
    fun awaitExpired8419(askedAtMs: Long, nowMs: Long): Boolean = askedAtMs > 0L && nowMs - askedAtMs >= AWAIT_MAX_MS_8419

    /**
     * May a loss stop at [thresholdPct] (negative %) fire for [ts] whose mark reads [pnlPct]? True when the mark is on the
     * position's basis, the executable price agrees, the ask went unanswered for [AWAIT_MAX_MS_8419], or the bypass holds;
     * false while an executable confirmation is pending.
     */
    fun confirmed8418(ts: TokenState, pnlPct: Double, thresholdPct: Double, paper: Boolean, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (paper) return true
        cachedSellQuoteVerdict8521(ts, thresholdPct, nowMs)?.let { return it }
        val pos = ts.position
        if (pos.entryPrice <= 0.0) return true
        val key = "${ts.mint}|${pos.entryTime}"
        val ageMs = if (pos.entryTime > 0L) nowMs - pos.entryTime else Long.MAX_VALUE
        if (pnlPct <= BYPASS_PCT_8418 && ageMs >= BYPASS_AGE_MS_8418) { awaitSince8419.remove(key); return true }
        if (onBasis8418(ts.lastPriceSource, ts.lastPricePoolAddr, pos.entryPoolAddress)) { awaitSince8419.remove(key); return true }
        return executableConfirms8419(ts, thresholdPct, nowMs)
    }

    /**
     * V5.0.8419 — the executable-price leg shared with the rapid monitor's catastrophe / hard-floor block (BotService
     * stopConfirmed7385): a fresh quote decides; none within [AWAIT_MAX_MS_8419] of the first ask fires the stop on its mark.
     */
    fun executableConfirms8419(ts: TokenState, thresholdPct: Double, nowMs: Long = System.currentTimeMillis()): Boolean {
        val pos = ts.position
        val key = "${ts.mint}|${pos.entryTime}"
        if (awaitSince8419.size > MAX_AWAITS_8419) awaitSince8419.entries.removeIf { nowMs - it.value > 10L * 60_000L }
        awaitSince8419.putIfAbsent(key, nowMs)
        val asked = awaitSince8419[key] ?: nowMs
        // V5.0.8485/8486 — the coin's own pool or curve reserves (chain-read inside the stop window) answer first: they price what
        // selling this bag at its venue returns now, and they do not 429. Jupiter's quote is the second answer. Same rule as the
        // quote: a live answer must have been observed at or after this breach (R163).
        // V5.0.8756 — the coin's own executed trades answer before any read is asked for: two witnessed prints on the
        // position's venue, the newest received in the last [TAPE_FRESH_MS_8756], both at or past the stop, are what selling
        // there returns now (a single wick print is not enough). They only confirm; a refutation still needs the venue or route.
        if (tapeConfirms8756(ts, thresholdPct, nowMs)) {
            try { PipelineHealthCollector.labelInc("STOP_MARK_CONFIRMED_TAPE_8756") } catch (_: Throwable) {}
            awaitSince8419.remove(key)
            return true
        }
        reserveVerdict8485(ts, asked, nowMs, thresholdPct)?.let { breached ->
            try { PipelineHealthCollector.labelInc(if (breached) "STOP_MARK_CONFIRMED_VENUE_RESERVE_8485" else "STOP_MARK_REFUTED_VENUE_RESERVE_8485") } catch (_: Throwable) {}
            if (breached) awaitSince8419.remove(key) else awaitSince8419[key] = nowMs
            return breached
        }
        val exec = heldStopQuote9751(ts, asked, nowMs)
        quoteVerdict8419(exec?.priceUsd, exec?.observedAtMs ?: 0L, asked, pos.entryPrice, thresholdPct)?.let { breached ->
            try { PipelineHealthCollector.labelInc(if (breached) "STOP_MARK_CONFIRMED_EXECUTABLE_8418" else "STOP_MARK_REFUTED_EXECUTABLE_8418") } catch (_: Throwable) {}
            // refuted: the market said "not breached" at the request time; only a NEWER quote may answer the next ask
            if (breached) awaitSince8419.remove(key) else awaitSince8419[key] = nowMs
            return breached
        }
        if (awaitExpired8419(asked, nowMs)) {
            try { PipelineHealthCollector.labelInc("STOP_MARK_UNCONFIRMED_FIRES_ON_MARK_8419") } catch (_: Throwable) {}
            try {
                ForensicLogger.lifecycle("STOP_MARK_UNCONFIRMED_FIRES_ON_MARK_8419",
                    "mint=${ts.mint.take(10)} source=${ts.lastPriceSource} askedMsAgo=${nowMs - asked} action=stop_fires_on_mark_no_executable_answer")
            } catch (_: Throwable) {}
            awaitSince8419.remove(key)
            return true
        }
        try { com.lifecyclebot.engine.truth.OnChainDepth8038.request8038(ts, RESERVE_ASK_MS_8486) } catch (_: Throwable) {}
        refreshStopProbe(ts)
        try { PipelineHealthCollector.labelInc("STOP_MARK_AWAITING_EXECUTABLE_8418") } catch (_: Throwable) {}
        return false
    }

    private const val TAPE_FRESH_MS_8756 = 3_000L

    /**
     * Pure (V5.0.8756): do [prints] (price USD, received ms, venue; newest first) confirm a stop at [thresholdPct] for a position
     * entered at [entryPx] on [entryPool]? Two prints, the newest fresh, both on the position's venue ([onVenue]), both breached.
     */
    fun tapeVerdict8756(prints: List<Triple<Double, Long, String>>, entryPx: Double, thresholdPct: Double, nowMs: Long,
                        onVenue: (String) -> Boolean): Boolean {
        if (prints.size < 2 || !(entryPx > 0.0) || !thresholdPct.isFinite()) return false
        if (nowMs - prints[0].second !in 0L..TAPE_FRESH_MS_8756) return false
        return prints.take(2).all { (px, _, venue) -> px > 0.0 && px.isFinite() && onVenue(venue) && (px / entryPx - 1.0) * 100.0 <= thresholdPct }
    }

    /** Pure (V5.0.8756): is a print on [venue] the position's own venue? Its real pool address, or the curve while it trades there. */
    fun tapeOnVenue8756(venue: String, entryPool: String, onCurve: Boolean, curveKey: String?): Boolean {
        val v = venue.trim(); val e = entryPool.trim()
        if (v.length >= 32 && e.length >= 32 && !e.startsWith("MINT_ROUTE:")) return v == e
        return onCurve && v == com.lifecyclebot.engine.truth.TradeTape8100.VENUE_CURVE_8285 &&
            (e.isBlank() || e.startsWith("MINT_ROUTE:") || (curveKey != null && e == curveKey))
    }

    private fun tapeConfirms8756(ts: TokenState, thresholdPct: Double, nowMs: Long): Boolean = try {
        val pos = ts.position
        val solUsd = WalletManager.freshSolPrice8163(nowMs)
        val mint = ts.mint
        val onCurve = com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint) && com.lifecyclebot.network.PumpCurveKeys7269.graduatedAtMs8546(mint) == null
        val curveKey = com.lifecyclebot.network.PumpCurveKeys7269.keyFor(mint)
        solUsd > 0.0 && tapeVerdict8756(com.lifecyclebot.engine.truth.TradeTape8100.lastExecuted8756(mint).map { Triple(it.first * solUsd, it.second, it.third) },
            pos.entryPrice, thresholdPct, nowMs) { tapeOnVenue8756(it, pos.entryPoolAddress, onCurve, curveKey) }
    } catch (_: Throwable) { false }

    /** Use the same breach clock and quantity as the request and sell-time checks. */
    private fun reserveVerdict8485(ts: TokenState, askedAtMs: Long, nowMs: Long, thresholdPct: Double): Boolean? =
        venuePnlPct8489(ts, nowMs, notBeforeMs = askedAtMs)?.let { it <= thresholdPct }

    // ── V5.0.8489 — every price-based loss stop is checked against the coin's own pool / curve before it sells ──
    // 8488 live: 2gTbp2 STRICT_SL_-4 sold at +2.7 % on chain; 3qjBR3 RUNNER_HARD_STOP_7967_-99PCT fired on a mark of
    // 6.5e-8 USD against a 1.38e-4 entry (the coin was ~-7 %). A stop whose fresh venue-reserve read prices the bag well
    // above its own trigger (better than half the stop's depth, or green when no depth is named) is a bad mark: it holds,
    // asks for a new read, and fires on the next tick once the venue agrees. No fresh read = no refusal (unchanged).
    private const val VENUE_STOP_READ_MAX_AGE_MS_8489 = 8_000L   // held reads are topped up past 8 s (HeldHotMarkAuthority7419)
    private val STOP_PCT_8489 = Regex("-(\\d+(?:\\.\\d+)?)")

    internal const val THIN_POOL_BACKSTOP_8996 = "THIN_LIQ_EARLY_RUG_BACKSTOP"

    /** Pure: is [reason] a price-driven loss stop (not a rug / drain / freeze / liquidity / manual exit)? */
    fun priceLossStop8489(reason: String): Boolean {
        val r = reason.uppercase()
        // V5.0.8996 §THE_THIN_POOL_BACKSTOP_IS_A_PRICE_STOP — owner, 25 Nov 02:32: "cuts trades waaaay to quickly. fires in and
        // out". Live, 25 Nov 01:15: DE6jZSwe (MOONSHOT) sold on THIN_LIQ_EARLY_RUG_BACKSTOP_-10 31 s after the buy and filled
        // at -2.2 %: its trigger is "the WORST of the position's marks reads -10 % (or -15 %) while the pool reads under $5k"
        // (Executor), a price reading and nothing else, yet the word RUG in its name sent it past this check as a rug exit, so
        // one bad mark sold the bag with no read of its own pool. It is a price stop: it asks the venue like every other
        // (a fresh pool / curve read better than half its depth holds it and asks again; an unread one waits the same 6 s
        // and fires on a mark of its own venue, 30 s at most, at once from -60 %). A real drain is confirmed by that same
        // read; the liquidity-pull, drain, rug and dev-dump exits are other reasons and are not touched.
        if (r.startsWith(THIN_POOL_BACKSTOP_8996)) return true
        if (r.contains("RUG") || r.contains("DRAIN") || r.contains("FREEZE") || r.contains("FROZEN") || r.contains("LIQUIDITY") ||
            r.contains("HONEYPOT") || r.contains("DEV_DUMP") || r.contains("DEV_SELL") || r.contains("MANUAL") || r.contains("KILL") ||
            r.contains("SHUTDOWN") || r.contains("CANNOT_SELL") || r.contains("LP_") || r.contains("MINT_AUTH")) return false
        if (r.contains("PROFIT") || r.contains("TRAIL") || r.contains("TAKE") || r.contains("PEAK")) return false
        return (try { com.lifecyclebot.engine.sell.ProtectiveExitClass7807.of(reason) == com.lifecyclebot.engine.sell.ProtectiveExitClass7807.Priority.HARD_SL } catch (_: Throwable) { false }) || r.contains("CATASTROPH") || r.contains("GAP_GUARD") ||
            r.contains("_STOP") || r.contains("STOP_") || r.contains("FLOOR")
    }

    // R names the line. The trailing signed percentage is the loss on this print.
    private val coinRisk9751 = Regex("""^COINEXIT_9452_HARD_STOP_R(\d+(?:\.\d+)?)_-\d+PCT$""")

    fun stopDepthPct8489(reason: String): Double? =
        coinRisk9751.matchEntire(reason)?.groupValues?.get(1)?.toDoubleOrNull()
            ?.takeIf { it > 0.0 && it <= 100.0 }?.let { -it }
        ?: STOP_PCT_8489.findAll(reason).lastOrNull()?.groupValues?.get(1)?.toDoubleOrNull()?.let { -it }?.takeIf { it < 0.0 && it >= -100.0 }

    /**
     * Pure (V5.0.8681): the depth a catastrophe-family stop implies when its reason names none. 8680 live: all four
     * RAPID_CATASTROPHE_STOP exits filled at -3.8 % .. -5.9 % (two within 33 s of the buy). With no named depth the venue
     * leg refuted only a GREEN read, so a fresh pool read at -4 % could not stop a "catastrophe" sale. The rapid
     * catastrophe band is never shallower than the 15 % hard floor (ExitDoctrine8169.rapidCatastrophePct8169), and
     * DEEP_CATASTROPHE_NET fires only at -30 % (BotService), so those are the depths they claim.
     */
    fun impliedStopDepthPct8681(reason: String): Double? {
        val r = reason.uppercase()
        return when {
            r.contains("DEEP_CATASTROPH") -> -30.0
            r.contains("CATASTROPH") -> -15.0
            r.contains("HARD_FLOOR") -> -15.0
            else -> null
        }
    }

    /** Pure: does an executable [venuePnlPct] refute a stop of depth [depthPct] (null = unnamed)? */
    fun venueRefutes8489(venuePnlPct: Double, depthPct: Double?): Boolean {
        if (!venuePnlPct.isFinite()) return false
        return if (depthPct != null) venuePnlPct > depthPct * 0.5 else venuePnlPct >= 0.0
    }

    /**
     * V5.0.9580 — when this breach of the stop began: the first ask, kept while the stop keeps asking (the same
     * [BREACH_GAP_MS_8712] rule as the unread wait) and ended by a mark back above the line ([noteMark8759]). A refuting read
     * no longer restarts it, so the read that answers the next ask must still be newer than the fall it answers.
     */
    private val breachSince9580 = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val lastBreachAsk9580 = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun noteBreach9580(key: String, nowMs: Long, depthPct: Double?): Long {
        if (breachSince9580.size > MAX_AWAITS_8419) { breachSince9580.clear(); lastBreachAsk9580.clear(); onVenueMarks9580.clear() }
        val since = breachStart8712(breachSince9580[key], lastBreachAsk9580.put(key, nowMs), nowMs)
        if (breachSince9580.put(key, since) != since) onVenueMarks9580.remove(key)
        if (depthPct != null) breachDepth8759[key] = depthPct
        return since
    }

    /** Pure: may a read observed at [observedAtMs] answer a breach that began at [breachSinceMs] (0 = no breach on record)? */
    fun readAnswersBreach9580(observedAtMs: Long, breachSinceMs: Long): Boolean = breachSinceMs <= 0L || observedAtMs >= breachSinceMs

    /**
     * The bag's executable PnL % from a venue-reserve read no older than [maxAgeMs] and observed at or after [notBeforeMs]
     * (the start of this breach, [breachSince9580]); null when none.
     * V5.0.9580 §A_READ_FROM_BEFORE_THE_BREACH_CANNOT_REFUTE_IT — 14 Dec 20:45 (9512 live), CHROME (EoyU9N, EXPRESS):
     * HARD_STOP_R15_-16PCT asked at 20:45:09.95 on its own pool's vault mark and was "refuted" by a venue read at -6.48 %,
     * the price of the -7.04 % mark 2.7 s earlier; the bag sold the same second at -22.87 % on the profit floor. A read up
     * to 8 s old that predates the breach is the price before the fall, not an answer to it.
     */
    private fun venuePnlPct8489(ts: TokenState, nowMs: Long = System.currentTimeMillis(), maxAgeMs: Long = VENUE_STOP_READ_MAX_AGE_MS_8489,
                                notBeforeMs: Long = 0L): Double? {
        val pos = ts.position
        if (!pos.qtyToken.isFinite() || pos.qtyToken <= 0.0 || !pos.entryPrice.isFinite() || pos.entryPrice <= 0.0) return null
        return try {
            val lot = stopLot9751(ts)
            val dec = lot?.quantityScale ?: com.lifecyclebot.engine.truth.MintDecimalsAuthority6392.get(ts.mint)
                ?: ts.tokenMap.decimals ?: return null
            val raw = lot?.remainingQtyRaw ?: java.math.BigDecimal.valueOf(pos.qtyToken).movePointRight(dec).toBigInteger()
            val est = com.lifecyclebot.engine.truth.HeldHotMarkAuthority7419.venueReserveSellEstimate(
                ts.mint, raw, dec, WalletManager.lastKnownSolPrice, nowMs, countMiss = false) ?: return null
            if (nowMs - est.observedAtMs !in 0L..maxAgeMs || !readAnswersBreach9580(est.observedAtMs, notBeforeMs) ||
                est.observedAtMs < pos.entryTime || !est.priceUsd.isFinite() || est.priceUsd <= 0.0 || pos !== ts.position) return null
            if (lot != null && (est.observedAtMs < lot.openedAtMs ||
                !HeldExitQuote8189.sameLot9496(lot, stopLot9751(ts), ts.mint, dec))) return null
            (est.priceUsd / pos.entryPrice - 1.0) * 100.0
        } catch (_: Throwable) { null }
    }

    /**
     * V5.0.8681 — the bag's PnL % from an executable quote observed at or after this breach began, else null.
     * V5.0.9580: timed from [breachSince9580] (was the first unanswered ask, which a refuting read cleared).
     */
    private fun executablePnlSinceAsk8681(ts: TokenState, key: String, nowMs: Long): Double? {
        val asked = breachSince9580[key] ?: noReadSince8631[key] ?: return null
        val entry = ts.position.entryPrice
        if (!entry.isFinite() || entry <= 0.0) return null
        val quote = heldStopQuote9751(ts, asked, nowMs) ?: return null
        return (quote.priceUsd / entry - 1.0) * 100.0
    }

    /** Executor: true when this live loss stop holds this tick ([stopVenueHold9580] names why). */
    fun stopRefutedByVenue8489(ts: TokenState, reason: String, nowMs: Long = System.currentTimeMillis()): Boolean =
        stopVenueHold9580(ts, reason, nowMs) != null

    /**
     * V5.0.9580 §A_HELD_STOP_SAYS_WHY — 15 Dec 16:26 (9546 live), 6Hwpem: the decision rows logged
     * HOLD:STOP_REFUTED_BY_VENUE_8489 for a stop no venue read had answered (STOP_HELD_AWAITING_VENUE_READ_8631 x2,
     * STOP_HELD_OFF_VENUE_MARK_UNREAD_8706 x1 in the same seconds); every unread wait was written down as a refutation.
     * Executor.requestSellCore7948 now holds with the label this returns: null sells, else
     * [HOLD_REFUTED_9580] (a read after the breach began prices the bag above half the stop), [HOLD_AWAITING_9580] or
     * [HOLD_OFF_VENUE_9580] (no read yet).
     */
    const val HOLD_REFUTED_9580 = "STOP_REFUTED_BY_VENUE_8489"
    const val HOLD_AWAITING_9580 = "STOP_HELD_AWAITING_VENUE_READ_8631"
    const val HOLD_OFF_VENUE_9580 = "STOP_HELD_OFF_VENUE_MARK_UNREAD_8706"

    // ── V5.0.9647 §THE_STOP_IS_JUDGED_AGAINST_THE_LINE_THAT_FIRED_IT — 21 Dec 03:08 (5.0.9645 live), mew (EfTC9D, MOONSHOT):
    //    the risk clock latched PROTECTIVE_EXIT_CATASTROPHE at -9.24 % (its own lane line), and the sell was called 332 s
    //    later. The venue read the bag at 0.010969 SOL against 0.011776 cost (-6.85 %) every 3 s; a reason that names no
    //    depth was given the rapid monitor's -15 % ([impliedStopDepthPct8681]), so every read above -7.5 % refuted the stop
    //    and ended its breach. It sold when the pool fell to -10.3 %, for 0.010034. The risk clock keeps the line it
    //    compared ([ProtectiveExitScheduler6450.Latch.thresholdPrice8521]); a risk-clock price-loss stop is now judged
    //    against that line when it is shallower than the implied one. A named depth still wins; a stop with no implied depth
    //    (refuted only by a green read) is unchanged; the latch line can only make a stop easier to confirm, never harder.
    /** Pure: the depth (%) of a latched line at [thresholdPx] for a bag entered at [entryPx]; null when it is not a loss line. */
    fun latchedDepthPct9647(thresholdPx: Double?, entryPx: Double): Double? {
        if (thresholdPx == null || !thresholdPx.isFinite() || thresholdPx <= 0.0 || !entryPx.isFinite() || entryPx <= 0.0) return null
        return ((thresholdPx / entryPx - 1.0) * 100.0).takeIf { it < 0.0 && it >= -100.0 }
    }
    /** Pure: the depth a stop is judged against: [implied], or the [latched] line when that is shallower. Never deeper than [implied]. */
    fun shallowerDepth9647(implied: Double?, latched: Double?): Double? =
        if (implied == null || latched == null || latched <= implied) implied else latched
    private fun latchedDepth9647(ts: TokenState, reason: String): Double? {
        if (!reason.contains("_6450")) return null
        return try {
            val latch = com.lifecyclebot.engine.truth.ProtectiveExitScheduler6450.latch(ts.position.positionId) ?: return null
            latchedDepthPct9647(latch.thresholdPrice8521, ts.position.entryPrice)
        } catch (_: Throwable) { null }
    }

    private fun stopDepth9647(ts: TokenState, reason: String): Double? =
        stopDepthPct8489(reason) ?: shallowerDepth9647(impliedStopDepthPct8681(reason), latchedDepth9647(ts, reason))

    // 7301 prices SOL -> token. It cannot confirm or refute selling this position.
    // Reuse the existing nonblocking held-quote lane and its original observation time.
    private fun stopLot9751(ts: TokenState): CanonicalPositionAuthority6441.Position? {
        val pos = ts.position
        if (!pos.isOpen || pos.isPaperPosition || pos.positionId.isBlank() || pos.entryTime <= 0L) return null
        val lot = CanonicalPositionAuthority6441.getPosition(pos.positionId) ?: return null
        // Runtime may be projected at a different instant. Bind the ID and the
        // canonical opening exactly and require the observation to postdate both.
        return lot.takeIf { it.remainingQtyRaw.signum() > 0 && it.positionId == pos.positionId &&
            HeldExitQuote8189.sameLot9496(it, it, ts.mint, it.quantityScale) && pos === ts.position }
    }

    internal fun heldStopQuote9751(ts: TokenState, asked: Long, nowMs: Long): HeldExitQuote8189.Quote8189? {
        if (asked <= 0L || asked > nowMs) return null
        return try {
            val lot = stopLot9751(ts) ?: return null
            val q = HeldExitQuote8189.last8189(ts.mint) ?: return null
            if (q.observedAtMs < maxOf(asked, ts.position.entryTime) || nowMs - q.observedAtMs !in 0L..VENUE_STOP_READ_MAX_AGE_MS_8489 ||
                !HeldExitQuote8189.bound9496(q, ts.mint, lot) ||
                !HeldExitQuote8189.eligible9496(q, lot, nowMs, 0L) ||
                !HeldExitQuote8189.sameLot9496(lot, stopLot9751(ts), ts.mint, lot.quantityScale)) null else q
        } catch (_: Exception) { null }
    }

    private fun refreshStopProbe(ts: TokenState) {
        try {
            val lot = stopLot9751(ts) ?: return
            HeldExitQuote8189.take8189(ts.mint, lot.remainingQtyRaw, lot.quantityScale)
        } catch (_: Exception) {}
    }

    // ── V5.0.9973 §THE_READ_THAT_SHOWED_THE_FALL_ANSWERS_THE_STOP (R510, amends R163) — 31 Dec 23:55 (5.0.9969 live), Forever
    //    (6ycv3s, MOONSHOT): its curve read at 23:55:34.3 priced the bag 14.9 % under cost, past its own stop line (R 8.95 %);
    //    CoinExit9452 asked the stop 1.1 s later on that read and the stop was held STOP_HELD_AWAITING_VENUE_READ_8631 for
    //    11.4 s, because that read came before the stop's first ask ([readAnswersBreach9580]). The next curve read came at
    //    23:56:01 (-19.7 %); the sale was decided at 23:55:46.8 on the 12.5 s old read and closed at -19.84 %. 9580 bars a read
    //    from before the breach from REFUTING it (it is the price before the fall). A read past the line is the fall itself:
    //    the newest venue read, inside the same 8 s freshness, at or past the stop's own line now confirms the stop at once. ──
    /** Pure: does a venue read at [venuePnlPct] confirm a stop of depth [depthPct] by itself (at or past the line)? */
    fun venueConfirms9973(venuePnlPct: Double?, depthPct: Double?): Boolean =
        venuePnlPct != null && venuePnlPct.isFinite() && depthPct != null && depthPct < 0.0 && venuePnlPct <= depthPct

    private fun earlierReadConfirms9973(ts: TokenState, key: String, nowMs: Long, depthPct: Double?): Boolean {
        if (!venueConfirms9973(venuePnlPct8489(ts, nowMs, notBeforeMs = 0L), depthPct)) return false
        noReadSince8631.remove(key)
        try { PipelineHealthCollector.labelInc("STOP_CONFIRMED_BY_FALL_READ_9973") } catch (_: Throwable) {}
        return true
    }

    fun stopVenueHold9580(ts: TokenState, reason: String, nowMs: Long = System.currentTimeMillis()): String? {
        if (ts.position.isPaperPosition || !ts.position.isOpen || !priceLossStop8489(reason)) return null
        val key8631 = ts.position.positionId.ifBlank { ts.mint }
        val depth9647 = stopDepth9647(ts, reason)
        val since = noteBreach9580(key8631, nowMs, depth9647)
        // V5.0.8681 — a pool the reserve reader cannot price (concentrated / depth-only venues) never answered, so the stop
        // fired on its mark after the wait (8680 DACITYCOIN: CATASTROPHIC_HARD_BACKSTOP_-25 filled at -7.5 %). The executable
        // probe can answer too when requested during this breach and within the reserve freshness window.
        val venue = venuePnlPct8489(ts, nowMs, notBeforeMs = since)
        val pnl = venue ?: executablePnlSinceAsk8681(ts, key8631, nowMs)
        if (pnl == null) {
            if (earlierReadConfirms9973(ts, key8631, nowMs, depth9647)) return null   // V5.0.9973 (R510)
            try { com.lifecyclebot.engine.truth.OnChainDepth8038.request8038(ts, RESERVE_ASK_MS_8486) } catch (_: Throwable) {}
            refreshStopProbe(ts)
            return if (!holdForVenueRead8631(ts, key8631, nowMs, depth9647)) null
                else if (nowMs - (noReadSince8631[key8631] ?: nowMs) < NO_READ_HOLD_MS_8631) HOLD_AWAITING_9580 else HOLD_OFF_VENUE_9580
        }
        noReadSince8631.remove(key8631)
        val depth = depth9647
        if (!venueRefutes8489(pnl, depth)) {
            try { PipelineHealthCollector.labelInc("STOP_CONFIRMED_BY_VENUE_8489") } catch (_: Throwable) {}
            return null
        }
        try {
            PipelineHealthCollector.labelInc("STOP_REFUTED_BY_VENUE_8489")
            if (FullExitRefusal9510.current() != null) FullExitRefusal9510.note(ts, "STOP_REFUTED_BY_VENUE_8489",
                "venuePnl=$pnl depth=$depth markSource=${ts.lastPriceSource}", nowMs)
            ForensicLogger.lifecycle("STOP_REFUTED_BY_VENUE_8489",
                "mint=${ts.mint.take(10)} reason=${reason.take(60)} venuePnl=${"%.1f".format(pnl)} depth=${depth ?: "-"} markSource=${ts.lastPriceSource} action=hold_bad_mark_reask")
        } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.truth.OnChainDepth8038.request8038(ts, RESERVE_ASK_MS_8486) } catch (_: Throwable) {}
        if (venue == null) refreshStopProbe(ts)
        return HOLD_REFUTED_9580
    }

    /**
     * V5.0.8706 §ANOTHER_VENUES_MARK_DOES_NOT_SELL_THIS_BAG — the unread stop, rewritten. 8631 waited [NO_READ_HOLD_MS_8631]
     * for the venue read it asked for and then fired on whatever mark had triggered it; Executor's sell-time route quote
     * allowed the sell when no quote came back. 8704 live: 61 stop triggers were refuted by an executable read (quote x38,
     * venue x13, held quote x10), the five that sold filled 22 points ABOVE their trigger marks, and three "-15 % / -25 %"
     * stops realised -0.9 %, -3.3 % and -3.4 % — the fills that got through were the ones no executable read answered for
     * (held quotes asked 217, answered 98). A live price-loss stop with no executable answer now fires only on:
     *   - a mark of the position's own venue ([onBasis8418]: its curve / pool chain state, or a print naming its pool),
     *     after the same short wait for the read; or
     *   - a mark at or below [BYPASS_PCT_8418], at once.
     * A mark from another pool, a seed, an uncorroborated fan-out or a source that names no pool keeps asking the venue and
     * the route every tick and is not a sell. Rug, drain, structural, time and operator exits are not price-loss stops and
     * never pass through here. One rule, [unreadStopFires8706], for the request path and the sell-time check.
     */
    const val NO_READ_HOLD_MS_8631 = 6_000L
    private val noReadSince8631 = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /**
     * Pure: may a stop left unread since [firstAskMs] fire at [nowMs] on a mark at [markPnlPct] that is / is not [markOnVenue]?
     * [onVenueMarks] counts the distinct marks of the position's own venue seen past the line in this breach.
     *
     * V5.0.9580 §TWO_MARKS_OF_ITS_OWN_POOL_ARE_THE_READ — 15 Dec 16:26 (9546 live), 6Hwpem (QUALITY, stop line -8 %):
     * asked at -11 % 16:26:16.1, its own pool's mark still past the line at 16:26:19.6 (markOnVenue=true, unread 3.5 s), held
     * for the 6 s read that never came, sold after 10.9 s and filled at -17.2 % (-18.12 % with costs). The 6 s wait exists for
     * one wick (8712: a single print on the pool, price back the next tick) and for another venue's mark; a second, later
     * mark of the bag's own pool still past the line, with no mark back above it in between ([noteMark8759] ends the
     * breach), is the venue's answer. 14 Dec BEAT (3yEaii) shows the other side: its -11 / -13 % marks were refuted by its
     * venue read at -5.4 / -5.3 % and those marks were not its own pool's, so they still wait.
     */
    fun unreadStopFires8706(firstAskMs: Long, nowMs: Long, markPnlPct: Double, markOnVenue: Boolean, onVenueMarks: Int = 1): Boolean = when {
        markPnlPct.isFinite() && markPnlPct <= BYPASS_PCT_8418 -> true
        markOnVenue && onVenueMarks >= 2 -> true
        nowMs - firstAskMs in 0L until NO_READ_HOLD_MS_8631 -> false
        nowMs - firstAskMs >= MAX_UNREAD_HOLD_MS_8759 -> true   // V5.0.8759 — the unread hold is bounded
        else -> markOnVenue
    }

    /**
     * V5.0.8759 §AN_UNREAD_STOP_IS_HELD_FOR_A_BOUNDED_TIME — code audit (exits F1, F2). Three holes in the unread stop:
     *   - the request path deleted its wait clock when the stop fired, so the sell-time check ([sellsWithoutRouteQuote8706])
     *     started a fresh 6 s wait and held the stop it had just let through; the stops that sell from doSell directly
     *     never started the clock at all. Both now share [holdForVenueRead8631], and a fired breach keeps its clock;
     *   - a mark that is not the position's own venue was "never a sell" above -60 %, which re-opened the hole 8419 closed
     *     (a -15 % stop held to -60 %). A breach left unread for [MAX_UNREAD_HOLD_MS_8759] now fires on its mark;
     *   - the breach restarted whenever two asks were more than 3 s apart, and the risk clock (30 s) and the bot cycle
     *     (~7.8 s) never ask that often, so their stops could never finish the wait. A breach now ends when a mark comes
     *     back above the stop ([noteMark8759], the 500 ms monitor, by the same rule a venue read refutes a stop with); the
     *     ask gap ([BREACH_GAP_MS_8712]) only covers the slowest asker.
     */
    const val MAX_UNREAD_HOLD_MS_8759 = 30_000L
    private val breachDepth8759 = java.util.concurrent.ConcurrentHashMap<String, Double>()

    /** Pure: does a mark at [markPnlPct] end a breach of a stop at [depthPct]? The same test a venue read refutes with. */
    fun breachEnded8759(markPnlPct: Double, depthPct: Double?): Boolean = depthPct != null && venueRefutes8489(markPnlPct, depthPct)

    /** BotService.evaluateRapidMonitorExit, every live mark: a mark back above a waiting stop's line ends that breach. */
    fun noteMark8759(ts: TokenState, pnlPct: Double) {
        val key = ts.position.positionId.ifBlank { ts.mint }
        val depth = breachDepth8759[key] ?: return
        if (!breachEnded8759(pnlPct, depth)) return
        noReadSince8631.remove(key); lastUnreadAsk8712.remove(key); breachDepth8759.remove(key); firstBreachMark9606.remove(key)
        breachSince9580.remove(key); lastBreachAsk9580.remove(key); onVenueMarks9580.remove(key)
        try { PipelineHealthCollector.labelInc("STOP_BREACH_ENDED_BY_MARK_8759") } catch (_: Throwable) {}
    }

    /** V5.0.9580 — first own-venue mark time of this breach, and whether a later one has been seen; key -> (firstMarkMs, count). */
    private val onVenueMarks9580 = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Int>>()

    private fun onVenueMarks9580(key: String, ts: TokenState, onVenue: Boolean): Int {
        if (!onVenue || ts.lastPriceUpdate <= 0L) return onVenueMarks9580[key]?.second ?: 0
        val seen = onVenueMarks9580.compute(key) { _, old ->
            when {
                old == null -> ts.lastPriceUpdate to 1
                ts.lastPriceUpdate > old.first -> old.first to 2
                else -> old
            }
        }
        return seen?.second ?: 1
    }

    private fun markPnlPct8706(ts: TokenState): Double =
        if (ts.position.entryPrice > 0.0 && ts.lastPrice > 0.0) (ts.lastPrice / ts.position.entryPrice - 1.0) * 100.0 else Double.NaN

    private fun markOnVenue8706(ts: TokenState): Boolean =
        try { onBasis8418(ts.lastPriceSource, ts.lastPricePoolAddr, ts.position.entryPoolAddress) } catch (_: Throwable) { false }

    /**
     * V5.0.8712 §THE_WAIT_IS_ONE_UNBROKEN_BREACH — 8711 live: SHITCOIN bought 22:41:12 and sold 22:41:29 on
     * RAPID_CATASTROPHE_STOP at -4.0 % realised; EXPRESS bought 22:41:30, sold 22:42:38 on its -15 % stop at -3.3 %. Both
     * were BASE-stage entries, the one stage that pays, closed inside 70 seconds for the round-trip cost. The unread wait was
     * timed from the FIRST time the stop ever asked and never restarted: one wick on the pool started the clock, the price
     * came back, and the next wick - any time later - was already "past the wait" and sold at once. The wait is now one
     * unbroken breach: if the stop stopped asking for longer than [BREACH_GAP_MS_8712] (the price was back above its line),
     * the next ask starts a new wait.
     */
    const val BREACH_GAP_MS_8712 = 35_000L   // V5.0.8759 — above the slowest asker (the 30 s risk clock); was NO_READ_HOLD_MS_8631 / 2
    private val lastUnreadAsk8712 = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Pure: when the breach now being asked about began, given its recorded [first] ask and the [lastAsk] before this one. */
    fun breachStart8712(first: Long?, lastAsk: Long?, nowMs: Long): Long =
        if (first == null || lastAsk == null || nowMs - lastAsk !in 0L..BREACH_GAP_MS_8712) nowMs else first

    /**
     * V5.0.9606 §A_STOP_STILL_FALLING_IS_NOT_A_WICK — owner, 17 Dec (5.0.9605 live): "everything it buys immediately goes
     * negative"; "build the peak guard and stop landing fix". CIA (HkkuEc, QUALITY): its stop was first asked 6.6 s after
     * the buy, the rapid stop was held for a venue read through four checks while a second, later mark arrived, the -25 %
     * backstop reserved 4.7 s after the first ask and the sale landed 7.7 s after it at -42.8 % realised. The unread hold
     * exists for a wick: one bad mark that the next mark takes back. A LATER mark of the same position that is
     * [FALL_THROUGH_PTS_9606] points or more below the mark the breach was first asked on is the opposite of a wick, so
     * the stop fires on it without waiting out the hold. BEAT (3yEaii, R163) still waits: its marks went -11 to -13 %,
     * two points, and its venue read refuted them. A venue read that refutes the stop is still asked first and still
     * holds it; this only shortens the wait when no read has come back. Not proven on CIA: the report does not print its
     * mark at each ask, so the gain there is at most the 4.7 s it was held.
     */
    const val FALL_THROUGH_PTS_9606 = 5.0

    /** Pure: a later mark, deeper by the fall-through distance than the mark this breach was first asked on. */
    fun fallsThrough9606(firstPnlPct: Double, firstMarkMs: Long, nowPnlPct: Double, nowMarkMs: Long): Boolean =
        firstPnlPct.isFinite() && nowPnlPct.isFinite() && firstMarkMs > 0L && nowMarkMs > firstMarkMs &&
            nowPnlPct <= firstPnlPct - FALL_THROUGH_PTS_9606

    /** key -> (breach start, mark PnL at the first ask, that mark's time). */
    private val firstBreachMark9606 = java.util.concurrent.ConcurrentHashMap<String, Triple<Long, Double, Long>>()
    /** V5.0.9897 — key -> (breach start, the pool the first asked mark came from). */
    private val firstBreachPool9897 = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, String>>()

    /**
     * V5.0.9897 §EVERY_LOSS_IS_HELD_TO_THE_COINS_OWN_STOP (R163/R289, owner 30 Dec "fix it all") — the unread hold is for a
     * wick: one bad mark that the next mark takes back. 29 Dec 04:46 report (5.0.9842), live: HyzRYs (MOONSHOT) asked its own
     * stop near -18 % and was held STOP_HELD_AWAITING_VENUE_READ_8631 while later marks stayed under the line, until
     * RAPID_CATASTROPHE_STOP sold it at -22.4 %; C44Mhq -24.3 % (16 s hold), E9TE8T -24.5 %, 9vtJCg -17.2 % went the same
     * way. On 9793 owned stops sold at their own line (HARD_STOP_R15_-15..-18PCT). A LATER mark from the same pool as the
     * first asked mark, or on the position's own venue, that is still at or under the stop's own line ([depthPct], the coin's
     * R, which still moves with the coin) is not a wick taken back: the breach is confirmed and the stop fires. A venue read
     * that refutes the stop is still asked first and still holds it.
     */
    fun confirmedBreach9897(depthPct: Double?, firstMarkMs: Long, nowPnlPct: Double, nowMarkMs: Long, samePool: Boolean): Boolean =
        depthPct != null && depthPct.isFinite() && depthPct < 0.0 && nowPnlPct.isFinite() && firstMarkMs > 0L &&
            nowMarkMs > firstMarkMs && samePool && nowPnlPct <= depthPct

    private fun confirmed9897(ts: TokenState, key: String, breachStartMs: Long, depthPct: Double?, onVenue: Boolean): Boolean {
        val pool = ts.lastPricePoolAddr
        val rec = firstBreachPool9897[key]
        if (rec == null || rec.first != breachStartMs) { firstBreachPool9897[key] = breachStartMs to pool; return false }
        val first = firstBreachMark9606[key]?.takeIf { it.first == breachStartMs } ?: return false
        val samePool = onVenue || (pool.isNotBlank() && pool == rec.second)
        return confirmedBreach9897(depthPct, first.third, markPnlPct8706(ts), ts.lastPriceUpdate, samePool)
    }

    private fun fallingThrough9606(ts: TokenState, key: String, breachStartMs: Long): Boolean {
        val pnl = markPnlPct8706(ts)
        val markMs = ts.lastPriceUpdate
        val rec = firstBreachMark9606[key]
        if (rec == null || rec.first != breachStartMs) {
            if (pnl.isFinite() && markMs > 0L) firstBreachMark9606[key] = Triple(breachStartMs, pnl, markMs)
            return false
        }
        return fallsThrough9606(rec.second, rec.third, pnl, markMs)
    }

    private fun holdForVenueRead8631(ts: TokenState, key: String, nowMs: Long, depthPct: Double?): Boolean {
        if (noReadSince8631.size > MAX_AWAITS_8419) { noReadSince8631.clear(); lastUnreadAsk8712.clear(); breachDepth8759.clear(); firstBreachMark9606.clear(); firstBreachPool9897.clear() }
        val first = breachStart8712(noReadSince8631[key], lastUnreadAsk8712.put(key, nowMs), nowMs)
        noReadSince8631[key] = first
        if (depthPct != null) breachDepth8759[key] = depthPct
        val onVenue = markOnVenue8706(ts)
        val falling9606 = fallingThrough9606(ts, key, first)   // V5.0.9606 — a later, deeper mark is not a wick
        val confirmed9897 = confirmed9897(ts, key, first, depthPct ?: breachDepth8759[key], onVenue)   // V5.0.9897 — a later mark still under the line is not a wick
        val fires = unreadStopFires8706(first, nowMs, markPnlPct8706(ts), onVenue, onVenueMarks9580(key, ts, onVenue)) || falling9606 || confirmed9897
        if (falling9606) try { PipelineHealthCollector.labelInc("STOP_FIRED_FALLING_THROUGH_9606") } catch (_: Throwable) {}
        if (confirmed9897 && !falling9606) try { PipelineHealthCollector.labelInc("STOP_FIRED_LINE_HELD_UNDER_9897") } catch (_: Throwable) {}
        // V5.0.8759 — a fired breach keeps its clock: the sell-time check reads the same wait (was: removed on fire).
        try {
            if (!fires && FullExitRefusal9510.current() != null) FullExitRefusal9510.note(ts,
                if (nowMs - first < NO_READ_HOLD_MS_8631) "STOP_HELD_AWAITING_VENUE_READ_8631" else "STOP_HELD_OFF_VENUE_MARK_UNREAD_8706",
                "firstAskMs=$first unreadMs=${nowMs - first} markOnVenue=$onVenue depth=$depthPct", nowMs)
            PipelineHealthCollector.labelInc(when {
                fires -> "STOP_FIRED_NO_VENUE_READ_8631"
                nowMs - first < NO_READ_HOLD_MS_8631 -> "STOP_HELD_AWAITING_VENUE_READ_8631"
                else -> "STOP_HELD_OFF_VENUE_MARK_UNREAD_8706"
            })
            if (!fires && nowMs - first >= NO_READ_HOLD_MS_8631) ForensicLogger.lifecycle("STOP_HELD_OFF_VENUE_MARK_UNREAD_8706",
                "mint=${ts.mint.take(10)} markSource=${ts.lastPriceSource} markPool=${ts.lastPricePoolAddr.take(8)} entryPool=${ts.position.entryPoolAddress.take(8)} unreadMs=${nowMs - first} action=hold_and_reask")
        } catch (_: Throwable) {}
        return !fires
    }

    /**
     * Executor.stopCorroboratedByQuote7928: the sell-time route quote did not come back — may this stop still sell? Yes when
     * it is not a price-loss stop, when the venue itself has a fresh read (it was asked on the request path and did not
     * refute), or when its mark may fire unread ([unreadStopFires8706], the wait counted from the request path's first ask).
     */
    fun sellsWithoutRouteQuote8706(ts: TokenState, reason: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (ts.position.isPaperPosition || !priceLossStop8489(reason)) return true
        // V5.0.8728 §AN_EXECUTABLE_READ_IS_READ_NOT_COUNTED — 8727 live, jjaemu (SHITCOIN): LANE_HARD_15PCT_SL fired on a mark
        // 15 % under the price, the executable quote refuted it nine times (SIGNAL_INVALIDATED_QUOTE_8521 x9), the tenth quote
        // took 3.9 s, past the emergency check budget, and the stop sold at -0.46 %. Here a fresh venue read meant "sell"
        // whatever it said. A fresh venue read, else the executable quote asked since this breach began, now decides by its
        // value: one that refutes the stop holds it ([venueRefutes8489], the same rule the request path applies).
        val key9580 = ts.position.positionId.ifBlank { ts.mint }
        val depth9647 = stopDepth9647(ts, reason)
        val since9580 = noteBreach9580(key9580, nowMs, depth9647)
        val venue = venuePnlPct8489(ts, nowMs, notBeforeMs = since9580)
        val read8728 = venue ?: executablePnlSinceAsk8681(ts, key9580, nowMs)
        if (read8728 != null) {
            val refutes = venueRefutes8489(read8728, depth9647)
            if (refutes && venue == null) refreshStopProbe(ts)
            if (refutes) try { PipelineHealthCollector.labelInc("STOP_HELD_NO_QUOTE_READ_REFUTES_8728") } catch (_: Throwable) {}
            return !refutes
        }
        if (earlierReadConfirms9973(ts, key9580, nowMs, depth9647)) return true   // V5.0.9973 (R510)
        // V5.0.8759 — the request path's breach clock, shared; a stop that sells from doSell directly starts it here.
        val fires = !holdForVenueRead8631(ts, key9580, nowMs, depth9647)
        if (!fires) try { PipelineHealthCollector.labelInc("STOP_HELD_NO_ROUTE_QUOTE_OFF_VENUE_MARK_8706") } catch (_: Throwable) {}
        return fires
    }

    internal fun resetForTest8419() {
        awaitSince8419.clear(); noReadSince8631.clear(); lastUnreadAsk8712.clear(); breachDepth8759.clear()
        breachSince9580.clear(); lastBreachAsk9580.clear(); onVenueMarks9580.clear(); firstBreachMark9606.clear(); firstBreachPool9897.clear()
    }
}
