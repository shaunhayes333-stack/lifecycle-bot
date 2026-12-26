package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.PipelineHealthCollector
import java.math.BigInteger
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8189 — THE BEST EXIT MARK IS A SELL QUOTE FOR WHAT IS HELD.
 *
 * Owner diagnosis of 5.0.8186: 14 held marks rejected / suppressed, 12 of 36 mark repairs succeeded,
 * PROTECTIVE_EXIT_ARMED_STALL_7213=1 (positions open, no price compared to a threshold for 15 s) and no profit rung
 * ever requested. Trace of the held-position mark chain (HeldHotMarkAuthority7419.refreshPass):
 *
 *   locked venue (curve / sealed pool) and the corroborated fan-out share ONE 1.2 s whole-book deadline; the
 *   executable sell-quote fallback (7876) then gets only what is LEFT of that deadline
 *   (HeldQuoteBatch8077.resolve(..., BATCH_FANOUT_DEADLINE_MS_7510)) on a six-thread zero-queue pool the two book
 *   futures already occupy. A Jupiter quote (Ultra, then the v6 fallback) routinely takes longer than that, so the
 *   future is cancelled, the answer is thrown away, the mint is debounced 4 s and the next pass starts over: the
 *   last-resort mark almost never lands. With no fresh EXIT_ECONOMIC mark the risk clock pings with markPx = 0
 *   (no threshold comparison: the armed stall), the spike / lifecycle ladders wait for a fresh mark, and the
 *   mark-repair cascade (MarkIdentityRepairAuthority7236) fails with NO_FEED_ANSWERED.
 *
 * This object keeps the quote off that deadline: a Jupiter SELL quote for the position's actual held quantity
 * (min(canonical remaining, last owner+mint wallet read) at the canonical scale) runs on its own two daemon threads and
 * its answer is cached with the time the request was made (never the completion time). The next refresh pass, the
 * repair cascade and the proof table read it while it is at most [QUOTE_FRESH_MS_8189] old. It is the price a sale of
 * THIS holding would get, so it can only be lower than a feed print, never a phantom peak; the peak ratchet keeps its
 * own two-feed corroboration rules (PositionDisplayTruth8078) and nothing here writes a peak.
 */
object HeldExitQuote8189 {
    const val SOURCE_8189 = "JUPITER_HELD_SELL_QUOTE_8189"
    /**
     * A held sell quote is an exit mark for this long after it was REQUESTED. V5.0.8262 — 4 s was shorter than a
     * Jupiter round trip stamped at request time, so the answer was stale on arrival (8261: Fartcoin quote 16 s old at
     * +370 %, mark=NONE, no rung requested; 125/232 mark repairs failed). A sale re-quotes at send; this only decides
     * whether the ladders may compare a price to their thresholds.
     */
    internal const val QUOTE_FRESH_MS_8189 = 20_000L
    /** Re-quote a mint at most this often. */
    private const val QUOTE_DEBOUNCE_MS_8189 = 2_500L
    /** A wallet read older than this does not cap the quoted quantity. */
    private const val WALLET_READ_MAX_AGE_MS_8189 = 10L * 60_000L

    data class Quote8189(val priceUsd: Double, val observedAtMs: Long, val rawQty: BigInteger,
                         val proceedsSol: Double? = null, val source: String = SOURCE_8189,
                         val positionId8521: String = "", val estimatedSellCostSol8521: Double? = null,
                         // Cache identity only. Never grants the stop proof carried by positionId8521.
                         val lotId9496: String = "", val openedAt9496: Long = 0L, val scale9496: Int = -1,
                         val reservePool9499: String = "",
                         // copy() must not turn damaged stop feedback into an ordinary background quote.
                         val stopFeedback9743: Boolean = positionId8521.isNotEmpty()) {
        fun consistentIdentity9743(): Boolean = if (stopFeedback9743)
            positionId8521.isNotBlank() && positionId8521 == lotId9496
        else positionId8521.isEmpty()
    }

    // ── pure ──

    /**
     * Pure: the raw quantity a held exit quote is sized on — min(canonical remaining, wallet) when the wallet read is
     * positive at the canonical scale, else the canonical remaining. Null when nothing is canonically held or the
     * quantity does not fit a quote request (63 bits).
     */
    fun heldQty8189(canonicalRaw: BigInteger, walletRaw: BigInteger?, walletScaleMatches: Boolean): BigInteger? {
        if (canonicalRaw.signum() <= 0) return null
        val q = if (walletRaw != null && walletScaleMatches && walletRaw.signum() > 0) canonicalRaw.min(walletRaw) else canonicalRaw
        return q.takeIf { it.signum() > 0 && it.bitLength() <= 62 }
    }

    /** Pure: is [q] usable as an exit mark at [nowMs]? */
    fun usable8189(q: Quote8189?, nowMs: Long): Boolean =
        q != null && q.priceUsd.isFinite() && q.priceUsd > 0.0 && nowMs - q.observedAtMs in 0L..QUOTE_FRESH_MS_8189

    /** An average exit price belongs to one exact remaining quantity. */
    internal fun matchesQuantity(q: Quote8189?, raw: BigInteger, nowMs: Long): Boolean =
        usable8189(q, nowMs) && q?.rawQty == raw

    /** Pure: is a new quote due ([lastAttemptMs] 0 = never asked)? */
    fun due8189(lastAttemptMs: Long, nowMs: Long, inFlight: Boolean): Boolean =
        !inFlight && (lastAttemptMs <= 0L || nowMs - lastAttemptMs >= QUOTE_DEBOUNCE_MS_8189)

    /**
     * V5.0.9512 — pure: ask again before the 2.5 s debounce when the venue has a newer reserve read than the cached quote.
     * A reserve-first quote is a local computation on that read, so the exit mark follows each new read (at most every
     * [REASK_MIN_MS_9512]); the Jupiter fallback still waits for [due8189].
     */
    internal fun reAsk9512(lastAttemptMs: Long, nowMs: Long, inFlight: Boolean, cachedAtMs: Long, readAtMs: Long): Boolean =
        !inFlight && readAtMs > cachedAtMs && nowMs - lastAttemptMs >= REASK_MIN_MS_9512 &&
            com.lifecyclebot.engine.ProfitFloorBook9499.fresh(readAtMs, nowMs)
    internal const val REASK_MIN_MS_9512 = 400L

    /** V5.0.9727 — the newest of the two (was the pool read whenever one existed, up to 20 s behind a streaming curve). */
    private fun venueReadAt9512(mint: String, nowMs: Long): Long = try {
        maxOf(OnChainDepth8038.freshRead8198(mint, HeldHotMarkAuthority7419.RESERVE_MARK_MAX_AGE_MS_8198, nowMs)?.atMs ?: 0L,
            CurveReserves7951.activeExitObservation(mint, nowMs, HeldHotMarkAuthority7419.RESERVE_MARK_MAX_AGE_MS_8198)?.observedAtMs ?: 0L)
    } catch (_: Throwable) { 0L }

    /**
     * V5.0.9727 §A_COINS_OWN_POOL_PRICES_ITS_EXIT_AT_ONCE — P0-05 / P0-03 of the 24 Dec repair order. What a held coin would
     * sell for is arithmetic on its own pool's reserves, but it ran on the same two threads that wait for Jupiter, and not at
     * all for a coin whose own Jupiter call was still out. In the 22 Dec report Jupiter failed 930 of 2,678 held asks; every
     * one of the 19 profit-lock sales fired with the position already red, on a price a median 4.3 s old, and 6,211 polls had
     * no usable price. A newer read of the coin's own venue is now priced here, in the caller, with no request and no queue:
     * the lock, the peak and the stop's venue check see each new read as it arrives. The Jupiter ask is unchanged and still
     * serves a coin whose venue has no read. Exact live lot only; the same estimate, proof fields and publication as before.
     */
    private fun priceFromOwnVenue9727(mint: String, canonicalRaw: BigInteger, scale: Int, nowMs: Long, readAtMs: Long) {
        val lot = CanonicalPositionAuthority6441.firstOpenForMint(mint, "live") ?: return
        if (lot.remainingQtyRaw != canonicalRaw || lot.quantityScale != scale) return
        val estimate = try {
            HeldHotMarkAuthority7419.venueReserveSellEstimate(bare8189(mint), canonicalRaw, scale,
                com.lifecyclebot.engine.WalletManager.lastKnownSolPrice, nowMs, countMiss = false, heldLive9527 = true, refreshOnMiss = false)
        } catch (_: Throwable) { null } ?: return
        if (!estimate.priceUsd.isFinite() || estimate.priceUsd <= 0.0 || estimate.observedAtMs < readAtMs) return
        if (accept(mint, canonicalRaw, scale, nowMs, lot, estimate) != null) pricedHere9727.incrementAndGet()
    }
    private val pricedHere9727 = AtomicLong(0)

    // ── cache ──

    private val quotes = ConcurrentHashMap<String, Quote8189>()
    private val attempts = ConcurrentHashMap<String, Long>()
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val asked = AtomicLong(0)
    private val answered = AtomicLong(0)
    private val empty = AtomicLong(0)
    private val served = AtomicLong(0)

    private val lane8189: ThreadPoolExecutor = ThreadPoolExecutor(
        2, 2, 30L, TimeUnit.SECONDS, LinkedBlockingQueue<Runnable>(32),
        java.util.concurrent.ThreadFactory { r -> Thread(r, "held-exit-quote-8189").apply { isDaemon = true } },
        ThreadPoolExecutor.AbortPolicy(),
    )

    private fun bare8189(mint: String): String = mint.removePrefix("solana|").trim()

    /** The last owner+mint wallet read of [mint] (StopLatencyCore8153 proof), if recent: (raw, decimals). */
    fun walletRead8189(mint: String, nowMs: Long): Pair<BigInteger, Int>? {
        val p = com.lifecyclebot.engine.sell.StopLatencyWiring8153.provenHolding8153(bare8189(mint), nowMs, com.lifecyclebot.engine.WalletManager.currentPubkey())
            ?: return null
        return p.raw to p.decimals
    }

    /** The cached quote of [mint] while it is fresh. Never blocks, never asks. */
    fun fresh8189(mint: String, nowMs: Long = System.currentTimeMillis()): Quote8189? =
        quotes[mint]?.takeIf { q ->
            usable8189(q, nowMs) && q.consistentIdentity9743() &&
                (q.lotId9496.isEmpty() ||
                bound9496(q, mint, CanonicalPositionAuthority6441.getPosition(q.lotId9496)))
        }

    internal fun bound9496(q: Quote8189, mint: String, p: CanonicalPositionAuthority6441.Position?): Boolean =
        p != null && q.consistentIdentity9743() && q.lotId9496.isNotBlank() &&
            p.mint == mint && p.mode.equals("live", true) && p.positionId == q.lotId9496 &&
            q.openedAt9496 > 0L && p.openedAtMs == q.openedAt9496 && q.observedAtMs >= p.openedAtMs &&
            p.quantityScale == q.scale9496 && p.remainingQtyRaw == q.rawQty &&
            (p.lifecycle == CanonicalPositionAuthority6441.Lifecycle.OPEN ||
                p.lifecycle == CanonicalPositionAuthority6441.Lifecycle.PARTIALLY_CLOSED)

    /** Any cached quote of [mint] (for the proof table: its age is printed). */
    fun last8189(mint: String): Quote8189? = quotes[mint]

    /** Feed the stop's own authoritative SELL quote back to its origin; never invent a price or a fill. */
    fun rememberStopQuote8521(mint: String, positionId: String, raw: BigInteger, scale: Int,
                             proceedsSol: Double, solUsd: Double, askedAtMs: Long, estimatedSellCostSol: Double) {
        if (positionId.isBlank() || raw.signum() <= 0 || scale !in 0..18 || !proceedsSol.isFinite() || proceedsSol <= 0.0 ||
            !solUsd.isFinite() || solUsd <= 0.0 || askedAtMs <= 0L) return
        val ui = java.math.BigDecimal(raw).movePointLeft(scale).toDouble()
        val px = proceedsSol * solUsd / ui
        if (!px.isFinite() || px <= 0.0) return
        // The stop identity alone does not protect generic price readers on an equal-size re-entry.
        // Bind to the lot as observed here and recheck on each read. Missing lots are diagnostic only.
        val lot = CanonicalPositionAuthority6441.getPosition(positionId)
        val q = Quote8189(px, askedAtMs, raw, proceedsSol, SOURCE_8189, positionId,
            estimatedSellCostSol.takeIf { it.isFinite() && it >= 0.0 },
            lotId9496 = positionId, openedAt9496 = lot?.openedAtMs ?: 0L, scale9496 = scale)
        if (lot != null && !bound9496(q, mint, lot)) return
        if (lot == null && CanonicalPositionAuthority6441.firstOpenForMint(mint, "live") != null) return
        publish8527(mint, q)
        if (quotes.size > 2_000) quotes.entries.removeIf { askedAtMs - it.value.observedAtMs > QUOTE_FRESH_MS_8189 }
    }

    /**
     * HeldHotMarkAuthority7419.refreshPass: the fresh held sell quote of [mint] for [canonicalRaw] at [scale], or null.
     * Asks for a new quote in the background when one is due (the answer serves the next pass). Never blocks.
     */
    fun take8189(mint: String, canonicalRaw: BigInteger, scale: Int, nowMs: Long = System.currentTimeMillis()): Quote8189? {
        if (mint.isBlank() || scale !in 0..18) return null
        val readAt9727 = venueReadAt9512(mint, nowMs)
        val have9727 = fresh8189(mint, nowMs)
        if (readAt9727 > 0L && (have9727 == null || readAt9727 > have9727.observedAtMs || have9727.rawQty != canonicalRaw))
            priceFromOwnVenue9727(mint, canonicalRaw, scale, nowMs, readAt9727)
        val cached = fresh8189(mint, nowMs)?.takeIf { matchesQuantity(it, canonicalRaw, nowMs) }
        val last = attempts[mint] ?: 0L
        if (due8189(last, nowMs, mint in inFlight) ||
            reAsk9512(last, nowMs, mint in inFlight, quotes[mint]?.observedAtMs ?: 0L, readAt9727)) {
            ask8189(mint, canonicalRaw, scale, nowMs)
        }
        if (cached != null) served.incrementAndGet()
        return cached
    }

    private fun ask8189(mint: String, canonicalRaw: BigInteger, scale: Int, nowMs: Long) {
        val w = walletRead8189(mint, nowMs)
        val qty = heldQty8189(canonicalRaw, w?.first, w?.second == scale) ?: return
        if (!inFlight.add(mint)) return
        attempts[mint] = nowMs
        if (attempts.size > 2_000) attempts.clear()
        try {
            // Capture before queueing. An equal-sized re-entry is a different holding.
            val lot = CanonicalPositionAuthority6441.firstOpenForMint(mint, "live")
            lane8189.execute {
                try { quoteInto8189(mint, qty, scale, System.currentTimeMillis(), lot) } finally { inFlight.remove(mint) }
            }
        } catch (_: Throwable) { inFlight.remove(mint) }
    }

    internal fun sameLot9496(before: CanonicalPositionAuthority6441.Position,
                             after: CanonicalPositionAuthority6441.Position?, mint: String, scale: Int): Boolean =
        after != null && before.positionId.isNotBlank() && before.positionId == after.positionId &&
            before.mode.equals("live", true) && after.mode.equals("live", true) &&
            before.mint == mint && after.mint == mint && before.openedAtMs > 0 && before.openedAtMs == after.openedAtMs &&
            before.quantityScale == scale && after.quantityScale == scale && scale in 0..18 &&
            after.entryCostSol.isFinite() && after.soldCostBasisSol >= 0.0 && after.entryCostSol > after.soldCostBasisSol &&
            before.remainingQtyRaw == after.remainingQtyRaw && before.originalQtyRaw == after.originalQtyRaw &&
            before.lifecycle == after.lifecycle && (after.lifecycle == CanonicalPositionAuthority6441.Lifecycle.OPEN ||
                after.lifecycle == CanonicalPositionAuthority6441.Lifecycle.PARTIALLY_CLOSED)

    internal fun eligible9496(q: Quote8189, p: CanonicalPositionAuthority6441.Position, nowMs: Long, previousMs: Long): Boolean =
        q.rawQty.signum() > 0 && matchesQuantity(q, p.remainingQtyRaw, nowMs) && q.observedAtMs >= p.openedAtMs &&
            q.observedAtMs > previousMs && q.proceedsSol != null && q.proceedsSol.isFinite() && q.proceedsSol > 0.0 &&
            (q.source == SOURCE_8189 || q.source == "VENUE_RESERVE_POOL" || q.source == "VENUE_RESERVE_CURVE") &&
            HeldHotMarkAuthority7419.solanaPricedClass7960(p.assetClass, p.mint)

    internal fun refreshExact9496(q: Quote8189, current: CanonicalPositionAuthority6441.Position, nowMs: Long): Boolean {
        val mint = current.mint
        if (!bound9496(q, mint, current)) return false
        val previous = CanonicalPriceMarkRegistry6522.get(mint, CanonicalMarkPurpose6570.EXIT_ECONOMIC)
        if (!eligible9496(q, current, nowMs, previous?.timestampMs ?: 0L)) return false
        val ok = CanonicalPriceMarkRegistry6522.publishRepairedExitEconomic7418(
            mint, q.priceUsd, HeldHotMarkAuthority7419.EXEC_SOURCE_7876, verifiedIdentity7424 = true,
            observedAtMs7884 = q.observedAtMs, exitQuantityRaw = q.rawQty, exitPositionId = current.positionId)
        PipelineHealthCollector.labelInc(if (ok) "HELD_EXACT_REFRESH_9496" else "HELD_EXACT_REFUSED_9496")
        return ok
    }

    /** Blocking: quote [qty] of [mint] now and cache it (stamped at [askedAtMs]). Off the main thread only. */
    private fun quoteInto8189(mint: String, qty: BigInteger, scale: Int, askedAtMs: Long, lot: CanonicalPositionAuthority6441.Position?): Quote8189? {
        asked.incrementAndGet()
        val estimate = try {
            val exact = lot != null && lot.remainingQtyRaw == qty &&
                sameLot9496(lot, CanonicalPositionAuthority6441.getPosition(lot.positionId), mint, scale) &&
                HeldHotMarkAuthority7419.solanaPricedClass7960(lot.assetClass, mint) &&
                com.lifecyclebot.engine.RuntimeModeAuthority.isLive()
            HeldHotMarkAuthority7419.quoteSellEstimate(mint, qty, scale, exact)
        } catch (_: Exception) { null }
        if (estimate == null || !estimate.priceUsd.isFinite() || estimate.priceUsd <= 0.0) {
            empty.incrementAndGet()
            try { PipelineHealthCollector.labelInc("HELD_EXIT_QUOTE_NO_ROUTE_8189") } catch (_: Throwable) {}
            // V5.0.8435 — the miss by cause (a thrown call / Jupiter null / qty mismatch / no fresh reserve / bad price).
            val cause8435 = (try { HeldHotMarkAuthority7419.takeMiss8435(mint) } catch (_: Throwable) { null }) ?: if (estimate == null) "UNKNOWN" else "PRICE_INVALID"
            if (missCauses8435.size < 32 || missCauses8435.containsKey(cause8435)) missCauses8435.computeIfAbsent(cause8435) { AtomicLong() }.incrementAndGet()
            return null
        }
        val q = accept(mint, qty, scale, askedAtMs, lot, estimate) ?: return null
        answered.incrementAndGet()
        try { PipelineHealthCollector.labelInc("HELD_EXIT_QUOTE_OK_8189") } catch (_: Throwable) {}
        return q
    }

    /** V5.0.9727 — one door for every held sell value, asked or computed here: same lot, newer than what is held, published. */
    private fun accept(mint: String, qty: BigInteger, scale: Int, askedAtMs: Long, lot: CanonicalPositionAuthority6441.Position?,
                       estimate: HeldHotMarkAuthority7419.SellEstimate): Quote8189? {
        val q = Quote8189(estimate.priceUsd, minOf(askedAtMs, estimate.observedAtMs), qty, estimate.proceedsSol, estimate.source)
            .copy(lotId9496 = lot?.positionId.orEmpty(), openedAt9496 = lot?.openedAtMs ?: 0L, scale9496 = scale,
                reservePool9499 = estimate.reservePool9499)
        val current = CanonicalPositionAuthority6441.firstOpenForMint(mint, "live")
        if (lot == null || !sameLot9496(lot, current, mint, scale)) return null
        // A slow background answer must not roll back a newer stop/mark observation.
        if (!publish8527(mint, q)) return null
        if (quotes.size > 2_000) quotes.entries.removeIf { askedAtMs - it.value.observedAtMs > QUOTE_FRESH_MS_8189 }
        // A fresh spot observation can keep the fallback branch asleep indefinitely.
        // Publish the exact holding separately without changing quote or stop authority.
        if (current != null) try {
            if (!com.lifecyclebot.engine.RuntimeModeAuthority.isPaper()) refreshExact9496(q, current, System.currentTimeMillis())
        } catch (_: Exception) { try { PipelineHealthCollector.labelInc("HELD_EXACT_ERROR_9496") } catch (_: Exception) {} }
        return q
    }

    /**
     * MarkIdentityRepairAuthority7236 (the repair's last resort, already off the main thread): a fresh held sell quote
     * for the open LIVE canonical position of [mint], asked now when none is cached. Null when the bot holds none.
     */
    fun quoteNow8189(mint: String, nowMs: Long = System.currentTimeMillis()): Quote8189? {
        val pos = try {
            (CanonicalPositionAuthority6441.firstOpenForMint(mint, "live") ?:
                CanonicalPositionAuthority6441.firstOpenForMint(bare8189(mint), "live"))
        } catch (_: Throwable) { null } ?: return null
        fresh8189(mint, nowMs)?.takeIf { it.rawQty == pos.remainingQtyRaw }?.let { return it }
        val w = walletRead8189(pos.mint, nowMs)
        val qty = heldQty8189(pos.remainingQtyRaw, w?.first, w?.second == pos.quantityScale) ?: return null
        if (!inFlight.add(pos.mint)) return null
        attempts[pos.mint] = nowMs
        return try { quoteInto8189(pos.mint, qty, pos.quantityScale, nowMs, pos) } finally { inFlight.remove(pos.mint) }
    }

    private val missCauses8435 = ConcurrentHashMap<String, AtomicLong>()

    /** V5.0.8438 — DiagnosisBrief8438: (asked, answered) held sell quotes this process. */
    fun askedOk8438(): Pair<Long, Long> = asked.get() to answered.get()

    fun statusLine8189(): String =
        HeldHotMarkAuthority7419.dustRouteLine8475() + " " +   // V5.0.8475
        HeldHotMarkAuthority7419.reserveFirstLine8486() + " " + OnChainDepth8038.heldCurveLine9730() + " " +   // V5.0.8486
        HeldHotMarkAuthority7419.priority9499.report() + " " +
        "heldQuote8189[asked=${asked.get()} ok=${answered.get()} noRoute=${empty.get()} served=${served.get()} cached=${quotes.size} inFlight=${inFlight.size} pricedFromOwnVenue9727=${pricedHere9727.get()}" +
            " missBy8435{${missCauses8435.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }}}]"

    internal fun publish8527(mint: String, q: Quote8189): Boolean {
        val kept = quotes.compute(mint) { _, old ->
            when {
                old == null -> q
                old.observedAtMs > q.observedAtMs -> old
                old.observedAtMs == q.observedAtMs && old.positionId8521.isNotBlank() && q.positionId8521.isBlank() -> old
                else -> q
            }
        }
        return kept === q
    }

    internal fun putForTest8189(mint: String, q: Quote8189) { quotes[mint] = q }
    internal fun resetForTest8189() { quotes.clear(); attempts.clear(); inFlight.clear() }
}
