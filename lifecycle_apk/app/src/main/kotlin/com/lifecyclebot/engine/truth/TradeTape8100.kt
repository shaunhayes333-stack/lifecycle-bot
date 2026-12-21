package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8100 §THE_TAPE_FROM_THE_TRADES_THEMSELVES.
 *
 * Owner: "gecko terminal dex paprika never work. can we replace them or use an existing provider to cover that data?"
 * 5.0.8095: GeckoTerminal sr=0-55% (rate-limited / 5xx), DexPaprika 403 terminal, keyless OHLCV served 0 bars; the setup
 * classifier read DATA_INCOMPLETE on most fresh pump coins (SHITCOIN missing tape=1355 opp=1097 shape=1012 chg=933
 * bp=898) because buy pressure, price change and chart shape come from DexScreener rows / provider candles that a
 * fresh bonding-curve coin does not have yet.
 *
 * The PumpPortal trade stream (live since the key was funded: 1,071 trades in 4 minutes) carries every buy and sell on
 * the curve with the curve's reserves after it. This keeps, per mint, the EXECUTED trades of that one source — never a
 * mix of providers (the withdrawn 8094 tick-shape fallback mixed sources and misclassified) — and derives:
 *  - buy pressure: SOL-volume buy share over the last 5 minutes (>= [MIN_TRADES_BP] trades);
 *  - price change: 5 m from the trade at/before now-5m; 1 h from the trade at/before now-60m, or from the launch price
 *    when the coin is younger than an hour (it did not exist before its launch);
 *  - shape: run-up / vs-peak / drawdown over the last 24 one-minute closes (>= 3 minutes with trades).
 * LanePlaybook7907 reads it ONLY for an input its usual source left unobserved; it never overrides a provider reading.
 */
object TradeTape8100 {
    @Volatile private var onExecutedTrade: ((String, Trade) -> Unit)? = null
    internal fun setOnExecutedTrade(listener: ((String, Trade) -> Unit)?) { onExecutedTrade = listener }

    internal fun freshExecutedMark(t: Trade, nowMs: Long): Boolean =
        !t.priceOnly && t.sol > 0.0 && t.tokenQty > 0.0 && nowMs - t.atMs in 0L..5_000L

    private const val KEEP_MS = 65L * 60_000L
    private const val MAX_TRADES = 800
    private const val MAX_MINTS = 400
    private const val MIN_TRADES_BP = 6
    // V5.0.8317 — 120 s → 300 s, matching [BP_WINDOW_MS]: a read two minutes after the last print returned null (STALE)
    // while its own buy-pressure window still held five minutes of prints (8314: swaps missing tape8100:STALE 2,491).
    private const val FRESH_MS = 300_000L
    private const val BP_WINDOW_MS = 5L * 60_000L

    // V5.0.8169 — [priceOnly]: a pool-state price (bonding-curve account / PumpSwap vault pair) with no side or size.
    // It states price (change, shape) but never buy pressure and never an executed print for the local bars.
    // V5.0.8285 — per-trade provenance: [atMs] is the EVENT time (the chain / provider timestamp when the feed states one,
    // else the receive time), [recvMs] when this process received it, [source] the feed, [pool] the venue it executed on
    // (a pool address, or [VENUE_CURVE_8285] / [VENUE_AMM_8285]; "" = the feed did not say), [signature] the transaction,
    // [tokenQty] the token side. [inferred]: a trade stated by two bonding-curve snapshots (CurveTicks7968.tradeBetween8252),
    // kept price-only — a snapshot difference is not an executed print and never counts as a buy, a sell or volume.
    internal class Trade(
        val atMs: Long, val priceSol: Double, val sol: Double, val isBuy: Boolean, val priceOnly: Boolean = false,
        val source: String = "", val pool: String = "", val signature: String = "", val recvMs: Long = atMs,
        val tokenQty: Double = 0.0, val inferred: Boolean = false, val sourceTimeKnown8386: Boolean = false,
    )

    // V5.0.8841: a signed swap is one event across Helius, PumpPortal and fallback feeds.
    // The legacy signature guard in note8285 happens AFTER launch side effects, so
    // duplicate prints could re-run chart, paper-exit, buyer and launch-fact logic.
    // Hold a bounded identity claim per stripe; never claim a rejected first decode.
    private const val LAUNCH_SIG_CAP_8841 = 30_000
    private val launchSigLocks8841 = Array(128) { Any() }
    private class Published8841(val priceSol: Double, val verdict: PrintWitness8750.Verdict)
    private val launchPublished8841: MutableMap<String, Published8841> =
        java.util.Collections.synchronizedMap(
            object : java.util.LinkedHashMap<String, Published8841>(1024, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Published8841>?): Boolean =
                    size > LAUNCH_SIG_CAP_8841
            },
        )
    private val launchPublishedCount8841 = AtomicLong()
    private val launchDupCount8841 = AtomicLong()
    private val launchConflictCount8841 = AtomicLong()
    internal fun launchCounts8841(): Pair<Long, Long> = launchPublishedCount8841.get() to launchDupCount8841.get()
    private fun launchKey8841(mint: String, sig: String, isBuy: Boolean): String? =
        sig.trim().takeIf { it.isNotEmpty() }?.let { "$mint|$it|$isBuy" }
    private fun launchStripe8841(key: String): Any =
        launchSigLocks8841[(key.hashCode() and Int.MAX_VALUE) % launchSigLocks8841.size]
    private fun sameSignedPrice8841(priceSol: Double, prior: Published8841): Boolean =
        (priceSol / prior.priceSol).let { it.isFinite() && it in 0.95..1.05 }
    private fun countDuplicate8841(priceSol: Double, prior: Published8841) {
        launchDupCount8841.incrementAndGet()
        if (!sameSignedPrice8841(priceSol, prior)) launchConflictCount8841.incrementAndGet()
    }

    /** Helius must not mutate reserves for a transaction another provider already published. */
    internal fun duplicateSignedLaunch8841(mint: String, sig: String, isBuy: Boolean, priceSol: Double): Boolean {
        val key = launchKey8841(mint, sig, isBuy) ?: return false
        synchronized(launchStripe8841(key)) {
            val prior = launchPublished8841[key] ?: return false
            countDuplicate8841(priceSol, prior)
            return true
        }
    }
    private val tapes = ConcurrentHashMap<String, ArrayDeque<Trade>>()
    private val notes = AtomicLong(0)
    private val reads = AtomicLong(0)
    private val filled = AtomicLong(0)
    // V5.0.8169 — prints received per feed (pumpportal / helius / pumpswap / curve), for the tape8169 report line.
    private val bySource8169 = ConcurrentHashMap<String, AtomicLong>()
    const val SRC_HELIUS_8169 = "helius"
    const val SRC_PUMPSWAP_8169 = "pumpswap"
    const val SRC_CURVE_8169 = "curve"

    /** PumpFunWS: one executed curve trade (price = curve reserves after the trade, SOL per token). */
    fun note8100(mint: String, priceSol: Double, sol: Double, isBuy: Boolean, atMs: Long = System.currentTimeMillis(), source: String = "pumpportal") {
        if (mint.isBlank() || !priceSol.isFinite() || priceSol <= 0.0) return
        // V5.0.8285 — a curve-snapshot trade (DataOrchestrator.onCurveTrade8252) is price-only: never a buy, a sell or volume.
        val curve8285 = source == SRC_CURVE_8169
        val internedSrc = com.lifecyclebot.engine.MemoryBounds8289.intern8289(source)
        add8169(mint, Trade(atMs, priceSol, if (sol.isFinite() && sol > 0.0) sol else 0.0, isBuy, priceOnly = curve8285,
            source = internedSrc, pool = poolKey8285(internedSrc, ""), recvMs = atMs, inferred = curve8285), atMs, internedSrc)
    }

    /**
     * V5.0.8285 — one executed trade with its provenance (PumpFunWS, ProofDataSwapTape8144, the GeckoTerminal pool-trades
     * fallback). [eventMs] is the feed's own timestamp (0 = the feed states none: the receive time stands in and no
     * latency is recorded). The same transaction delivered by two feeds is ONE trade: a signature already taped for
     * [mint] and side is refused here, whichever feed delivered it first; a trade without a signature cannot be matched
     * and is taped as delivered. Returns true when the print was taped.
     */
    /**
     * V5.0.8750 — the ONE route by which a print becomes launch evidence: the witness verdict, then (witnessed only, live-timed
     * only) the launch history and the sniper. TradeTape8100.note8285 and HeliusCurveTape8354 (every program print, before its
     * care filter) both use it; the verdict is returned so a print taken through it once is not judged twice.
     */
    fun launchEvidence8750(mint: String, priceSol: Double, sol: Double, tokenQty: Double, isBuy: Boolean, src: String, sig: String,
                           eventMs: Long, recvMs: Long, basis: PrintWitness8750.Basis, wallet: String = "", venue: String = ""): PrintWitness8750.Verdict {
        // A future event is not a recent trade and must never seed the witness or launch path.
        if (recvMs <= 0L || eventMs < 0L || eventMs > recvMs) return PrintWitness8750.Verdict.OUT_OF_BAND
        var lap9209 = System.nanoTime()   // V5.0.9209 — each step of this route is timed (FanoutClock9209); measured only
        val key8841 = launchKey8841(mint, sig, isBuy)
        var fresh8841 = key8841 == null
        var v = PrintWitness8750.Verdict.UNWITNESSED
        if (key8841 == null) {
            v = PrintWitness8750.check8750(mint, priceSol, sol, tokenQty, if (eventMs > 0L) eventMs else recvMs, recvMs, basis, src, sig, wallet)
        } else {
            synchronized(launchStripe8841(key8841)) {
                val prior = launchPublished8841[key8841]
                if (prior != null) {
                    v = if (sameSignedPrice8841(priceSol, prior)) prior.verdict else PrintWitness8750.Verdict.OUT_OF_BAND
                    countDuplicate8841(priceSol, prior)
                } else {
                    v = PrintWitness8750.check8750(mint, priceSol, sol, tokenQty, if (eventMs > 0L) eventMs else recvMs, recvMs, basis, src, sig, wallet)
                    if ((v == PrintWitness8750.Verdict.RESERVES || v == PrintWitness8750.Verdict.WITNESSED) && eventMs in 1L..recvMs) {
                        launchPublished8841[key8841] = Published8841(priceSol, v)
                        fresh8841 = true
                    }
                }
            }
        }
        lap9209 = FanoutClock9209.lap(FanoutClock9209.WITNESS, lap9209)
        if ((v == PrintWitness8750.Verdict.RESERVES || v == PrintWitness8750.Verdict.WITNESSED) && eventMs in 1L..recvMs) {
          if (fresh8841) {
            launchPublishedCount8841.incrementAndGet()
            // A signed witnessed print supplies the early buyer window BEFORE any launch fire.
            // The later tape path uses the same signature and therefore cannot double its volume.
            val available9058 = maxOf(recvMs, System.currentTimeMillis())
            if (sig.isNotBlank() && tokenQty.isFinite() && tokenQty > 0.0 &&
                sol.isFinite() && sol > 0.0 && available9058-eventMs in 0L..5_000L)
                com.lifecyclebot.engine.market.BuyerFlow8666.noteBeforeWake9058(mint, wallet, sol, isBuy,
                    eventMs, sig, recvMs, available9058)
            LaunchHour8628.trade(mint, eventMs, sig, isBuy, sol, tokenQty, priceSol, recvMs, src, wallet, venue)
            lap9209 = FanoutClock9209.lap(FanoutClock9209.LAUNCH_HOUR, lap9209)
            // V5.0.8861 — the runner model reads the print exactly as the tape stores it (the stored price, a signed print only)
            if (sig.isNotBlank()) LaunchHour8628.observedPrice8642(sol, tokenQty, priceSol)?.let { stored ->
                RunnerModel8861.onPrint8861(mint, eventMs, recvMs, stored, sol, isBuy, wallet)
                lap9209 = FanoutClock9209.lap(FanoutClock9209.RUNNER_MODEL, lap9209)
                LaunchAge9073.onPrint9073(mint, eventMs, recvMs, stored, sol, isBuy, wallet)   // V5.0.9073 — the same print, scored at fixed ages
                RunnerHunter9230.onPrint9230(mint, eventMs, recvMs, stored, sol, isBuy)   // V5.0.9230 — the runner hunter's bars and caps
            }
            lap9209 = FanoutClock9209.lap(FanoutClock9209.LAUNCH_AGE, lap9209)
            ManualRead8806.onPrint8806(mint, eventMs, priceSol, isBuy, recvMs)   // V5.0.8806 — the owner's read, every witnessed print
            lap9209 = FanoutClock9209.lap(FanoutClock9209.MANUAL_READ, lap9209)
            com.lifecyclebot.engine.chart.OwnBars8816.onPrint8816(mint, eventMs, priceSol, sol, recvMs)   // V5.0.8816 — every coin's own chart
            lap9209 = FanoutClock9209.lap(FanoutClock9209.OWN_BARS, lap9209)
            LaunchFacts8840.onPrint8840(mint, eventMs, priceSol, sol, isBuy, wallet, sig, recvMs)   // V5.0.8840 — the launch's chain facts
            lap9209 = FanoutClock9209.lap(FanoutClock9209.LAUNCH_FACTS, lap9209)
            LaunchSniper8748.onPrint8748(mint, eventMs, priceSol, isBuy, recvMs, sig, sol, wallet)   // V5.0.8748 / 8828 — live prints only (it checks the lag)
            lap9209 = FanoutClock9209.lap(FanoutClock9209.SNIPER, lap9209)
            BaseBreakout8995.onPrint8995(mint, eventMs, recvMs, priceSol, isBuy, sol)   // V5.0.8995 — the base breakout past the first hour, every venue
            lap9209 = FanoutClock9209.lap(FanoutClock9209.BASE_BREAKOUT, lap9209)
            LaunchPrints8942.onPrint8942(mint, eventMs)   // V5.0.8942 — feature publication precedes the milestone wake
            try { ProbationPrice9514.onPrint9514(mint, eventMs, priceSol) } catch (_: Throwable) {}   // V5.0.9514 — a parked coin's own price
            // V5.0.9599 — a followed coin's own curve print marks it now (was: the labeler's 5 s sweep, when a mark existed)
            try { if (EarlyDesk9600.tracks9600(mint)) EarlyDesk9600.onPrint9600(mint, eventMs, priceSol, recvMs, venue) } catch (_: Throwable) {}   // V5.0.9600
            try { if (SurvivorFollow9582.follows9599(mint, venue)) SurvivorFollow9582.onPrint9599(mint, eventMs, priceSol, recvMs, venue,
                com.lifecyclebot.engine.WalletManager.labelSolPrice8580(recvMs)) } catch (_: Throwable) {}
            // V5.0.8756 — a witnessed print is also the fast exit's tick (the paper book stops on the print, not the next sweep)
            // and, with its wallet, the graded smart-money signal's input.
            try { MemePaperTrader8544.onPrint8756(mint, priceSol, eventMs) } catch (_: Throwable) {}
            if (wallet.isNotBlank()) try { SmartMoney8756.onPrint8756(mint, wallet, eventMs, isBuy, sol, recvMs) } catch (_: Throwable) {}
            FanoutClock9209.lap(FanoutClock9209.PAPER_AND_SMART, lap9209)
          }
        }
        return v
    }

    /** V5.0.8756 — StopMarkConfirm8418's tape leg: [mint]'s newest two executed (sized, sided) prints as (price SOL, received ms, venue), newest first. */
    fun lastExecuted8756(mint: String): List<Triple<Double, Long, String>> {
        val q = tapes[mint] ?: return emptyList()
        return synchronized(q) { q.asReversed().asSequence().filter { !it.priceOnly && it.sol > 0.0 && it.tokenQty > 0.0 }.take(2)
            .map { Triple(it.priceSol, it.recvMs, it.pool) }.toList() }
    }

    fun note8285(
        mint: String, priceSol: Double, sol: Double, tokenQty: Double, isBuy: Boolean, source: String,
        pool: String = "", signature: String = "", eventMs: Long = 0L, recvMs: Long = System.currentTimeMillis(),
        wallet: String = "",
        priceBasis8750: PrintWitness8750.Basis = PrintWitness8750.Basis.TRADE_RATIO,
        witness8750: PrintWitness8750.Verdict? = null,
        historyOnly8751: Boolean = false,
    ): Boolean {
        if (mint.isBlank() || !priceSol.isFinite() || priceSol <= 0.0) return false
        if (recvMs <= 0L || eventMs < 0L || eventMs > recvMs || (historyOnly8751 && eventMs == 0L)) return false
        val src = source.ifBlank { "other" }
        val sig = signature.trim()
        // V5.0.8750 — every print is judged against an independent price witness (launchEvidence8750, the one route): a
        // disagreeing one never enters the tape; only a witnessed one reaches the launch history and the sniper. [witness8750]
        // is the verdict a caller already took through that route for this very print (HeliusCurveTape8354, before its care filter).
        // Historic decoded prints fill data only. A late replay cannot awaken the launch sniper.
        val verdict8750 = witness8750 ?: if (historyOnly8751)
            PrintWitness8750.check8750(mint, priceSol, sol, tokenQty, if (eventMs > 0L) eventMs else recvMs, recvMs, priceBasis8750, src, sig, wallet)
        else launchEvidence8750(mint, priceSol, sol, tokenQty, isBuy, src, sig, eventMs, recvMs, priceBasis8750, wallet, poolKey8285(src, pool))
        if (historyOnly8751 && verdict8750 in setOf(PrintWitness8750.Verdict.RESERVES, PrintWitness8750.Verdict.WITNESSED)) {
            LaunchHour8628.trade(mint, eventMs, sig, isBuy, sol, tokenQty, priceSol, recvMs, src, wallet,
                poolKey8285(src, pool), historyOnly = true)
        }
        if (verdict8750 == PrintWitness8750.Verdict.OUT_OF_BAND) return false
        // Only a print that passed its independent price witness can populate
        // the buyer/volume features. Earlier this ran BEFORE the witness and
        // taught the predictor from out-of-band trades rejected by the tape.
        // Signed walletless swaps contribute size/side, never fabricated buyers.
        if (sig.isNotBlank()) {
            val prior = synchronized(seenSig8285) {
                seenSig8285.putIfAbsent("$mint|$sig|$isBuy", src)
            }
            if (prior != null) {
                // V5.0.8843 — 8841 moved BuyerFlow behind signature dedup and correctly stopped duplicate
                // *volume*, but also lost the 8790 wallet-recovery contract: a walletless signed print
                // followed by the same signed event with a decoded wallet stayed anonymous forever.
                // BuyerFlow8666 owns signed-identity enrichment: calling it on a richer, independently
                // price-checked duplicate only amends the ORIGINAL row's wallet, never counts another
                // trade or another SOL. OUT_OF_BAND duplicates returned before reaching this guard.
                if (wallet.isNotBlank() && tokenQty.isFinite() && tokenQty > 0.0 && sol.isFinite() && sol > 0.0)
                    com.lifecyclebot.engine.market.BuyerFlow8666.note(mint, wallet, sol, isBuy,
                        if (eventMs > 0L) eventMs else recvMs, sig, recvMs,
                        availableAtMs9058 = maxOf(recvMs,System.currentTimeMillis()), sourceTimeKnown9058 = eventMs > 0L)
                (if (prior == src) sameFeedDup8285 else crossFeedDup8285).incrementAndGet()
                return false
            }
            lastSigned8285["$src|$mint"] = recvMs
            // V5.0.8289 — hard cap: the 10 min TTL alone never held while every key was fresh.
            if (lastSigned8285.size > 8_000) MemoryBounds8289.capByAge8289(lastSigned8285, 8_000, 10L * 60_000L, recvMs) { it }
        } else unsigned8285.incrementAndGet()
        // A duplicate must not also enter the buyer accumulator: the signature
        // check above is authoritative for the complete event, not just the tape.
        if (tokenQty.isFinite() && tokenQty > 0.0) com.lifecyclebot.engine.market.BuyerFlow8666.note(mint, wallet, sol, isBuy,
            if (eventMs > 0L) eventMs else recvMs, sig, recvMs,
            availableAtMs9058 = maxOf(recvMs,System.currentTimeMillis()), sourceTimeKnown9058 = eventMs > 0L)
        val eventKnown = eventMs > 0L && eventMs <= recvMs
        val at = if (eventKnown) eventMs else recvMs
        if (eventKnown) noteLatency8285(src, (recvMs - eventMs).coerceAtLeast(0L))
        else noEventTs8285.computeIfAbsent(src) { AtomicLong(0) }.incrementAndGet()
        // V5.0.8289 — the signature's work is done by [seenSig8285] (nothing reads Trade.signature): the tape keeps no
        // per-trade copy of it, and the venue / feed strings are shared instances instead of one parsed copy per print.
        val t = Trade(at, priceSol, if (sol.isFinite() && sol > 0.0) sol else 0.0, isBuy, source = MemoryBounds8289.intern8289(src),
            pool = MemoryBounds8289.intern8289(poolKey8285(src, pool)), signature = "", recvMs = recvMs,
            tokenQty = if (tokenQty.isFinite() && tokenQty > 0.0) tokenQty else 0.0, sourceTimeKnown8386 = eventKnown)
        add8169(mint, t, at, src)
        val q = tapes[mint]
        val newest = q != null && synchronized(q) { q.lastOrNull()?.atMs == t.atMs }
        if (!historyOnly8751 && newest && freshExecutedMark(t, recvMs)) try { onExecutedTrade?.invoke(mint, t) } catch (_: Throwable) {}
        if (!historyOnly8751 && eventKnown && sig.isNotBlank() &&
            (verdict8750 == PrintWitness8750.Verdict.RESERVES || verdict8750 == PrintWitness8750.Verdict.WITNESSED) &&
            tokenQty.isFinite() && tokenQty > 0.0 && sol.isFinite() && sol > 0.0)
            try { NativeZoneLab9058.witnessedTrade9058(mint,t) } catch (_: Exception) {}
        if (!historyOnly8751 && eventKnown && sol.isFinite() && sol > 0 && tokenQty.isFinite() && tokenQty > 0)
            com.lifecyclebot.network.HeliusCurveTape8354.onValidEvent8386(mint, eventMs, recvMs)
        return true
    }

    /** V5.0.8285 — did [source] deliver a SIGNED print of [mint] inside [windowMs]? (signature dedup is then authoritative) */
    fun signedFrom8285(mint: String, source: String, nowMs: Long, windowMs: Long): Boolean =
        lastSigned8285["$source|$mint"]?.let { nowMs - it in 0L..windowMs } == true

    const val VENUE_CURVE_8285 = "pump.curve"
    const val VENUE_AMM_8285 = "pump.amm"
    const val SRC_PUMPPORTAL_8285 = "pumpportal"
    const val SRC_GECKO_8285 = "gecko"

    /** Pure: the venue key of a print — its pool address when known, else the venue its feed implies ("" = unknown). */
    internal fun poolKey8285(source: String, pool: String): String = when {
        pool.isNotBlank() -> pool.trim()
        source == SRC_CURVE_8169 -> VENUE_CURVE_8285
        source == SRC_PUMPSWAP_8169 -> VENUE_AMM_8285
        else -> ""
    }

    /**
     * Pure: the one venue a mint's tape is read from — the pool of the newest executed print that names one, else of the
     * newest print that names one ("" = no print names a venue). Two pools of one token never blend into one series.
     */
    internal fun venueOf8285(trades: List<Trade>): String =
        trades.lastOrNull { !it.priceOnly && it.pool.isNotBlank() }?.pool
            ?: trades.lastOrNull { it.pool.isNotBlank() }?.pool ?: ""

    /** Pure: the prints compatible with [venue]: the venue's own, plus prints whose feed named no venue. */
    internal fun sameVenue8285(trades: List<Trade>, venue: String): List<Trade> =
        if (venue.isBlank()) trades else trades.filter { it.pool.isBlank() || it.pool == venue }

    /** Pure: transaction-count buy share (0..100) of executed prints' sides, or null below [MIN_TRADES_BP] trades. */
    fun buyPressureTx8285(sides: List<Boolean>): Double? {
        if (sides.size < MIN_TRADES_BP) return null
        return sides.count { it } * 100.0 / sides.size
    }

    private fun noteLatency8285(source: String, ms: Long) {
        val d = latency8285.computeIfAbsent(source) { java.util.ArrayDeque() }
        synchronized(d) { d.addLast(ms); while (d.size > 200) d.pollFirst() }
    }

    private fun latencyLine8285(): String = latency8285.entries.sortedBy { it.key }.joinToString(",") { e ->
        val xs = synchronized(e.value) { e.value.toList() }.sorted()
        if (xs.isEmpty()) "${e.key}=-" else "${e.key}:n=${xs.size},p50=${xs[xs.size / 2]}ms,max=${xs.last()}ms"
    }.ifBlank { "-" }

    /**
     * V5.0.8169 — a pool-state price for [mint] (SOL per token) from the pool the trades execute on: the bonding-curve
     * account (CurveTicks7968) or the PumpSwap vault pair (GradTicks8018). Price only: it feeds the tape's change and
     * shape, never its buy pressure (no side, no size) and never [prints8128].
     */
    fun notePrice8169(mint: String, priceSol: Double, source: String, atMs: Long = System.currentTimeMillis()) {
        if (mint.isBlank() || !priceSol.isFinite() || priceSol <= 0.0) return
        // Superseded by V5.0.9311: the price-only row previously discarded its supplied source/venue. Keep them so an
        // old curve snapshot cannot impersonate the migrated pool; it still contributes no executed side or volume.
        add8169(mint, Trade(atMs, priceSol, 0.0, false, priceOnly = true,
            source = source, pool = poolKey8285(source, "")), atMs, source)
    }

    private fun add8169(mint: String, t: Trade, atMs: Long, source: String) {
        val q = tapes.computeIfAbsent(mint) { ArrayDeque() }
        synchronized(q) {
            // V5.0.8285 — event-time order: a print whose event precedes the newest one (a fallback feed's older trade)
            // is inserted in place, so "newest" and "at/before" read the chain's order, not the arrival order.
            if (q.isEmpty() || q.last().atMs <= t.atMs) q.addLast(t) else {
                var i = q.size
                while (i > 0 && q[i - 1].atMs > t.atMs) i--
                q.add(i, t)
            }
            val newest = maxOf(atMs, q.last().atMs)
            while (q.size > MAX_TRADES || (q.isNotEmpty() && newest - q.first().atMs > KEEP_MS)) q.removeFirst()
        }
        bumpVersion8681(mint)
        if (t.priceOnly) {
            // V5.0.8285 FEATURE_ARRIVED_PRICE(mint)
            try { FeatureRevision8283.bumpThrottled8286(mint, FeatureKind8283.PRICE) } catch (_: Throwable) {}  // V5.0.8286
            (if (t.inferred) inferred8285 else priceOnly8285).incrementAndGet()
        } else {
            // V5.0.8285 FEATURE_ARRIVED_TAPE(mint)
            try { FeatureRevision8283.bumpThrottled8286(mint, FeatureKind8283.TAPE) } catch (_: Throwable) {}  // V5.0.8286
            executed8285.incrementAndGet()
        }
        notes.incrementAndGet()
        bySource8169.computeIfAbsent(source.ifBlank { "other" }) { AtomicLong(0) }.incrementAndGet()
        if (tapes.size > MAX_MINTS) {
            val drop = tapes.entries.sortedBy { e -> synchronized(e.value) { e.value.lastOrNull()?.atMs ?: 0L } }.take(MAX_MINTS / 10)
            for (e in drop) { tapes.remove(e.key); forget8681(e.key) }
        }
    }

    data class Shape(val runupPct: Double, val vsPeak: Double, val ddPct: Double)
    // V5.0.8285 — [bp] stays the SOL-volume buy share; [bpTx8285] the transaction-count buy share, stated separately (a
    // few large buys and many small sells read differently on each); [buys8285]/[sells8285] the executed prints counted;
    // [venue8285] the one venue the readings came from ("" = no print named one).
    data class Read(
        val bp: Double?, val chg: Pair<Double, Double>?, val shape: Shape?,
        val bpTx8285: Double? = null, val buys8285: Int = 0, val sells8285: Int = 0, val venue8285: String = "",
    )

    /** Pure: SOL-volume buy share (0..100) of [trades], or null below [MIN_TRADES_BP] trades / no volume. */
    fun buyPressure8100(buys: List<Pair<Boolean, Double>>): Double? {
        if (buys.size < MIN_TRADES_BP) return null
        val tot = buys.sumOf { it.second }
        if (!(tot > 0.0)) return null
        return buys.filter { it.first }.sumOf { it.second } / tot * 100.0
    }

    /** Pure: run-up from the local low, current vs peak, drawdown from peak over [closes] (>= 3), as the stage router does. */
    fun shape8100(closes: List<Double>): Shape? {
        if (closes.size < 3 || closes.any { !it.isFinite() || it <= 0.0 }) return null
        val local = closes.takeLast(24)
        val cur = local.last(); val peak = local.maxOrNull() ?: return null; val low = local.minOrNull() ?: return null
        return Shape(((cur - low) / low * 100.0).coerceAtLeast(0.0), (cur / peak).coerceIn(0.0, 2.0), ((peak - cur) / peak * 100.0).coerceAtLeast(0.0))
    }

    internal const val YOUNG_BAR_MS_8220 = 15_000L
    internal const val YOUNG_MIN_SPAN_MS_8220 = 30_000L
    private val youngShapes8220 = java.util.concurrent.atomic.AtomicLong(0)

    /** Pure-ish: 15-second-bar shape from [trades] within the last 3 minutes, or null when it cannot be stated. */
    private fun youngShape8220(trades: List<Trade>, nowMs: Long): Shape? {
        val recent = trades.filter { !it.priceOnly && nowMs - it.atMs in 0L..3L * 60_000L && it.priceSol.isFinite() && it.priceSol > 0.0 }
        // V5.0.8236 — no executed prints on the paid stream (AUTH_DENIED) or none yet: the curve account's own price-only
        // reads (CurveTicks7968 / the fan-out's curve RPC, one pricing function of one account) state the same young shape.
        // Never mixed with executed prints: either set alone.
        val src = if (recent.size >= 3) recent else trades.filter { it.priceOnly && nowMs - it.atMs in 0L..3L * 60_000L && it.priceSol.isFinite() && it.priceSol > 0.0 }
        val curve8236 = src !== recent
        return youngShapeOf8236(src, curve8236)
    }

    /** Pure: the 15-second-bar shape of one source's prints spanning >= 30 s, or null. */
    internal fun youngShapeOf8236(src: List<Trade>, curve: Boolean): Shape? {
        if (src.size < 3 || src.last().atMs - src.first().atMs < YOUNG_MIN_SPAN_MS_8220) return null
        val bars = src.groupBy { it.atMs / YOUNG_BAR_MS_8220 }.toSortedMap().values.map { it.last().priceSol }
        if (bars.size < 3) return null
        return shape8100(bars)?.also {
            youngShapes8220.incrementAndGet()
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc(if (curve) "TAPE_YOUNG_SHAPE_CURVE_8236" else "TAPE_YOUNG_SHAPE_15S_8220") } catch (_: Throwable) {}
        }
    }

    /** LanePlaybook7907: the tape's readings for [mint] now, each null when the tape cannot state it. */
    fun read8100(mint: String, nowMs: Long = System.currentTimeMillis()): Read? {
        val q = tapes[mint] ?: return null
        // V5.0.8681 — every lane reads the same coin in the same cycle (8680: reads=257,124 in 98 min, ~86 feature evals/s).
        // Each read copied the whole tape (up to 800 prints), filtered, boxed and grouped it: a large share of the ~3 GB/min
        // allocation churn behind the GC pauses and the heap-driven Helius cap. One computed read per tape version is
        // reused for [READ_TTL_MS_8681]; any new or trimmed print bumps the version and the next read recomputes.
        val version = tapeVersion8681[mint]?.get() ?: 0L
        readCache8681[mint]?.let { c ->
            if (c.version == version && nowMs - c.atMs in 0L..READ_TTL_MS_8681) {
                readCacheHits8681.incrementAndGet()
                c.read?.let { r -> reads.incrementAndGet(); if (r.bp != null || r.chg != null || r.shape != null) filled.incrementAndGet() }
                return c.read
            }
        }
        val computed = compute8100(mint, q, nowMs)
        if (readCache8681.size > MAX_MINTS * 2) readCache8681.clear()
        readCache8681[mint] = CachedRead8681(version, nowMs, computed)
        return computed
    }

    // ── V5.0.8681 — tape versions and the short-lived read cache ──
    private class CachedRead8681(val version: Long, val atMs: Long, val read: Read?)
    internal const val READ_TTL_MS_8681 = 1_000L
    private val readCache8681 = ConcurrentHashMap<String, CachedRead8681>()
    private val tapeVersion8681 = ConcurrentHashMap<String, AtomicLong>()
    private val tapeSequence9302 = AtomicLong()
    private val readCacheHits8681 = AtomicLong(0)
    private fun bumpVersion8681(mint: String) {
        tapeVersion8681.computeIfAbsent(mint) { AtomicLong(0) }
            .accumulateAndGet(tapeSequence9302.incrementAndGet()) { held, next -> maxOf(held, next) }
    }
    /** Changes on every accepted/trimmed tape mutation, including within a throttled shared feature wake. */
    internal fun revision9302(mint: String): Long = tapeVersion8681[mint]?.get() ?: 0L
    private fun forget8681(mint: String) { tapeVersion8681.remove(mint); readCache8681.remove(mint) }

    private fun compute8100(mint: String, q: ArrayDeque<Trade>, nowMs: Long): Read? {
        val all8285 = synchronized(q) { q.toList() }
        // V5.0.8285 — one venue: prints from another pool of the same token never distort this venue's change, shape or flow.
        val venue8285 = venueOf8285(all8285)
        val trades = sameVenue8285(all8285, venue8285)
        if (trades.size < all8285.size) venueSplitReads8285.incrementAndGet()
        if (trades.isEmpty() || nowMs - trades.last().atMs > FRESH_MS) return null
        reads.incrementAndGet()
        val last = trades.last().priceSol
        // V5.0.9333: keep the original detached venue snapshot, but aggregate flow without temporary
        // print/side/Pair lists. Both sums retain source order, including zero or nonfinite amounts.
        var flowBuys9333 = 0; var flowSells9333 = 0
        var flowSol9333 = 0.0; var buySol9333 = 0.0
        for (trade in trades) {
            if (trade.priceOnly || nowMs - trade.atMs !in 0L..BP_WINDOW_MS) continue
            flowSol9333 += trade.sol
            if (trade.isBuy) {
                flowBuys9333++; buySol9333 += trade.sol
            } else flowSells9333++
        }
        val flowCount9333 = flowBuys9333 + flowSells9333
        val bp = if (flowCount9333 >= MIN_TRADES_BP && flowSol9333 > 0.0) buySol9333 / flowSol9333 * 100.0 else null
        val bpTx8285 = if (flowCount9333 >= MIN_TRADES_BP) flowBuys9333 * 100.0 / flowCount9333 else null
        val chg = run {
            val launchAt = try { com.lifecyclebot.network.PumpCurveKeys7269.createdAtMs7280(mint) } catch (_: Throwable) { null }
            val launchPx = try { com.lifecyclebot.network.PumpCurveKeys7269.createPriceSol7280(mint) } catch (_: Throwable) { null }
            // V5.0.8173 — a launch younger than 5 minutes has no trade 5 minutes ago: its launch price is the base (as for 1 h).
            val base5m = LaunchCohort8173.windowBase8173(trades.lastOrNull { it.atMs <= nowMs - 5L * 60_000L }?.priceSol,
                launchPx, launchAt, nowMs, 5L * 60_000L) ?: return@run null
            val base1h = LaunchCohort8173.windowBase8173(trades.lastOrNull { it.atMs <= nowMs - 60L * 60_000L }?.priceSol,
                launchPx, launchAt, nowMs, 60L * 60_000L) ?: return@run null
            (last / base5m - 1.0) * 100.0 to (last / base1h - 1.0) * 100.0
        }
        val closes = trades.filter { nowMs - it.atMs in 0L..24L * 60_000L }
            .groupBy { it.atMs / 60_000L }.toSortedMap().values.map { it.last().priceSol }
        // V5.0.8220 — a young coin has fewer than three one-minute bars for its first minutes, so its shape stayed
        // UNKNOWN, no setup fired and every qualified specialist deferred (8218: "no setup fired; unobserved core inputs:
        // shape:UNKNOWN", MOONSHOT FDG_DATA_INCOMPLETE_DEFER_8136=760). Its own executed trades, ONE source, in 15-second
        // bars state the same run-up / peak / drawdown sooner. Requires >= 3 bars of real priced trades spanning >= 30 s;
        // never mixes sources, never fills a coin that already has minute bars.
        val shape = shape8100(closes) ?: youngShape8220(trades, nowMs)
        if (bp != null || chg != null || shape != null) filled.incrementAndGet()
        return Read(bp, chg, shape, bpTx8285, flowBuys9333, flowSells9333, venue8285)
    }

    /** LanePlaybook7907: an input the usual source left unobserved was filled from the trade tape. */
    fun noteFilled8100(feature: String) {
        try { PipelineHealthCollector.labelInc("TRADE_TAPE_FILLED_8100_$feature") } catch (_: Throwable) {}
    }

    internal fun entryFlow8506(mint: String, nowMs: Long, afterMs: Long): com.lifecyclebot.engine.market.EntryFlow8506? {
        val q = tapes[mint] ?: return null
        synchronized(q) {
            // Select one venue using the same rule as prints8128. Untagged prints are compatible.
            val venue = q.lastOrNull { !it.priceOnly && it.pool.isNotBlank() }?.pool.orEmpty()
            var first: Trade? = null
            var last: Trade? = null
            var buys = 0
            var sells = 0
            var volume = 0.0
            for (trade in q) {
                if (trade.priceOnly || trade.inferred || !trade.sol.isFinite() || trade.sol <= 0.0 ||
                    (venue.isNotBlank() && trade.pool.isNotBlank() && trade.pool != venue) ||
                    nowMs - trade.atMs !in 0L..BP_WINDOW_MS) continue
                if (first == null || trade.atMs < first.atMs) first = trade
                if (last == null || trade.atMs >= last.atMs) last = trade
                if (trade.isBuy) buys++ else sells++
                volume += trade.sol
            }
            if (buys + sells < 3 || first == null || last == null || last.atMs <= maxOf(first.atMs, afterMs)) return null
            return com.lifecyclebot.engine.market.EntryFlow8506(last.atMs, buys, sells, volume,
                (last.priceSol / first.priceSol - 1.0) * 100.0).takeIf { it.usable(nowMs) }
        }
    }

    /** V5.0.8128 — one executed curve print (SOL per token, SOL size), read by the chart backfill's keyless local rung. */
    data class Print8128(val atMs: Long, val priceSol: Double, val sol: Double, val isBuy: Boolean,
                         val source: String = "", val pool: String = "",   // V5.0.8285 — provenance
                         val priceOnly: Boolean = false)   // V5.0.8287 — a price observation, never a trade (no side, no size)

    /** V5.0.8128 — [mint]'s executed prints inside [windowMs] before [nowMs], oldest first (a copy; the tape is not changed). */
    fun prints8128(mint: String, nowMs: Long, windowMs: Long): List<Print8128> {
        val q = tapes[mint] ?: return emptyList()
        // V5.0.8285 — the bars are built from ONE venue's executed prints (a second pool never blends into its OHLCV).
        return synchronized(q) { printsOf9211(q, nowMs, windowMs) }   // V5.0.9211 — one pass, only the window's prints are built
    }

    /*
     * V5.0.9211 §A_TAPE_READ_BUILDS_ONLY_WHAT_IT_RETURNS — owner, 3 Dec: "getting pretty annoyed with you knowing about
     * stuff and not fixing it". The 3 Dec 03:08 report (5.0.9207, 626 s up): GC count=880 blocking=125 blockingMs=94587
     * allocatedMB=85140 — 136 MB allocated a second, the collector the largest CPU user (HeapTaskDaemon 336 s). Every one of
     * the six sessions whose blocking collections covered 75 %+ of the session had a median print lag of 8 s or more
     * (docs/DATA_MAP.md section 317). The 00:46 heap map names `TradeTape8100$Print8128 < Object[] < ArrayList <
     * ArrayList$Itr` among what is built and dropped: [prints8128], [observedPrints8287] and [executedCount8287] each copied
     * the coin's WHOLE tape (up to MAX_TRADES) and then made up to three more lists of it before the window was applied,
     * from 17 call sites, several a decision. They now read the tape once under its lock and build only the prints they
     * return. Same venue rule ([venueOf8285] / [sameVenue8285]), same window, same order, same values.
     */
    /** Pure: [venueOf8285] read on the tape itself, newest first; [execOnly] = over its executed prints alone. */
    internal fun venueLocked9211(q: ArrayDeque<Trade>, execOnly: Boolean): String {
        var anyPool = ""
        var i = q.size - 1
        while (i >= 0) {
            val t = q[i]
            if (t.pool.isNotBlank()) {
                if (!t.priceOnly) return t.pool
                if (!execOnly && anyPool.isEmpty()) anyPool = t.pool
            }
            i--
        }
        return anyPool
    }

    /** Pure: [prints8128]'s answer for the tape [q]. */
    internal fun printsOf9211(q: ArrayDeque<Trade>, nowMs: Long, windowMs: Long): List<Print8128> {
        val venue = venueLocked9211(q, true)
        val out = ArrayList<Print8128>()
        for (i in 0 until q.size) {
            val t = q[i]
            if (t.priceOnly || nowMs - t.atMs !in 0L..windowMs) continue
            if (venue.isNotBlank() && t.pool.isNotBlank() && t.pool != venue) continue
            out.add(Print8128(t.atMs, t.priceSol, t.sol, t.isBuy, t.source, t.pool))
        }
        return out
    }

    /** Pure: [observedPrints8287]'s answer for the tape [q]. */
    internal fun observedOf9211(q: ArrayDeque<Trade>, nowMs: Long, windowMs: Long): List<Print8128> {
        val venue = venueLocked9211(q, false)
        val out = ArrayList<Print8128>()
        for (i in 0 until q.size) {
            val t = q[i]
            if (venue.isNotBlank() && t.pool.isNotBlank() && t.pool != venue) continue
            if (nowMs - t.atMs !in 0L..windowMs || !t.priceSol.isFinite() || t.priceSol <= 0.0) continue
            out.add(Print8128(t.atMs, t.priceSol, if (t.priceOnly) 0.0 else t.sol, t.isBuy && !t.priceOnly, t.source, t.pool, t.priceOnly))
        }
        return out
    }

    /** Pure: [executedCount8287]'s answer for the tape [q]. */
    internal fun executedCountOf9211(q: ArrayDeque<Trade>, nowMs: Long, windowMs: Long): Int {
        val venue = venueLocked9211(q, true)
        var n = 0
        for (i in 0 until q.size) {
            val t = q[i]
            if (t.priceOnly || nowMs - t.atMs !in 0L..windowMs) continue
            if (venue.isNotBlank() && t.pool.isNotBlank() && t.pool != venue) continue
            n++
        }
        return n
    }

    /** Pure (V5.0.9352): the SOL the executed prints of the tape [q] traded inside [windowMs] before [nowMs] (one venue, no price-only print). */
    internal fun executedSolOf9352(q: ArrayDeque<Trade>, nowMs: Long, windowMs: Long): Double {
        val venue = venueLocked9211(q, true)
        var sol = 0.0
        for (i in 0 until q.size) {
            val t = q[i]
            if (t.priceOnly || nowMs - t.atMs !in 0L..windowMs) continue
            if (venue.isNotBlank() && t.pool.isNotBlank() && t.pool != venue) continue
            if (t.sol.isFinite() && t.sol > 0.0) sol += t.sol
        }
        return sol
    }

    /** V5.0.9352 — the SOL [mint]'s witnessed executed prints traded inside [windowMs]; 0.0 when the tape has none (CurveTruth9352). */
    fun executedSol9352(mint: String, nowMs: Long, windowMs: Long): Double {
        val q = tapes[mint] ?: return 0.0
        return synchronized(q) { executedSolOf9352(q, nowMs, windowMs) }
    }

    /**
     * V5.0.8287 — [mint]'s observed PRICES inside [windowMs] before [nowMs], oldest first, from ONE venue: executed prints
     * and price-only prints (curve snapshots, pool-state prices) alike, each flagged. They state price and shape only: a
     * price-only print carries no size and no side (sol = 0), so no reader can count it as volume or buy pressure.
     * Null when the tape has never seen the mint.
     */
    fun observedPrints8287(mint: String, nowMs: Long, windowMs: Long): List<Print8128>? {
        val q = tapes[mint] ?: return null
        return synchronized(q) { observedOf9211(q, nowMs, windowMs) }   // V5.0.9211
    }

    /** V5.0.8287 — executed prints of [mint] inside [windowMs] (one venue), or null when the tape has never seen the mint. */
    fun executedCount8287(mint: String, nowMs: Long, windowMs: Long): Int? {
        val q = tapes[mint] ?: return null
        return synchronized(q) { executedCountOf9211(q, nowMs, windowMs) }   // V5.0.9211
    }

    /*
     * V5.0.9609 §THE_CHART_IS_READ_FROM_THE_COINS_OWN_TRADE_HISTORY — owner, 18 Dec 02:35: "it pulls the full token history
     * when it draws the data per mint. theres no excuse". The chart read of 9607 (ChartDirection9607) took its prices from
     * the bot's own polled candles since first sight (TokenState.history), so a coin the bot had just met had "no chart"
     * while this tape already held its trades: CT1ZRn (18 Dec 02:33 report, 5.0.9607) was refused NO_CHART_YET with 32
     * prints on record that put it x7.08 at 15 s and x12.0 at 30 s. This tape is the per-mint history he means: the live
     * streams write every print here and HeliusCurveTape8354.hydrate9257 replays the coin's whole witnessed history (the
     * 48 h launch-hour record) into it when a lane first looks. The read below gives the chart its reference prices from
     * that history in one pass and builds nothing but its answer (the tape's readers that copy prints are among the
     * largest allocators on the phone, 9211). It does not rely on the deque's order: a replayed history lands after live
     * prints of the same coin.
     */
    /** One venue's chart references. A price is NaN and its clock 0 when the tape holds no print for it. */
    class ChartMarks9609(val n: Int, val firstAtMs: Long, val newestAtMs: Long, val newestPx: Double,
                         val shortAtMs: Long, val shortPx: Double, val longAtMs: Long, val longPx: Double)

    /**
     * Pure: the chart references of the tape [q] at [nowMs] (one venue; executed prints and price observations). The
     * reference of a window is the newest print at or before its start and not older than its max age; a coin with no
     * such print uses its oldest print inside the window that is at least [minSpanMs] old. [n] counts the prints no older
     * than [longMaxAgeMs]. Null when the tape holds no usable print.
     */
    internal fun chartMarksOf9609(q: ArrayDeque<Trade>, nowMs: Long, shortMs: Long, shortMaxAgeMs: Long, longMs: Long,
                                  longMaxAgeMs: Long, minSpanMs: Long): ChartMarks9609? {
        val venue = venueLocked9211(q, false)
        var n = 0
        var firstAt = 0L; var newestAt = 0L; var newestPx = Double.NaN
        var sOldAt = 0L; var sOldPx = Double.NaN; var sInAt = 0L; var sInPx = Double.NaN
        var lOldAt = 0L; var lOldPx = Double.NaN; var lInAt = 0L; var lInPx = Double.NaN
        for (i in 0 until q.size) {
            val t = q[i]
            if (venue.isNotBlank() && t.pool.isNotBlank() && t.pool != venue) continue
            val age = nowMs - t.atMs
            if (t.atMs <= 0L || age < 0L || age > longMaxAgeMs || !t.priceSol.isFinite() || t.priceSol <= 0.0) continue
            n++
            if (firstAt == 0L || t.atMs < firstAt) firstAt = t.atMs
            if (t.atMs >= newestAt) { newestAt = t.atMs; newestPx = t.priceSol }
            if (age >= shortMs) { if (age <= shortMaxAgeMs && t.atMs >= sOldAt) { sOldAt = t.atMs; sOldPx = t.priceSol } }
            else if (age >= minSpanMs && (sInAt == 0L || t.atMs < sInAt)) { sInAt = t.atMs; sInPx = t.priceSol }
            if (age >= longMs) { if (t.atMs >= lOldAt) { lOldAt = t.atMs; lOldPx = t.priceSol } }
            else if (age >= minSpanMs && (lInAt == 0L || t.atMs < lInAt)) { lInAt = t.atMs; lInPx = t.priceSol }
        }
        if (n == 0) return null
        val sAt = if (sOldAt > 0L) sOldAt else sInAt
        val lAt = if (lOldAt > 0L) lOldAt else lInAt
        return ChartMarks9609(n, firstAt, newestAt, newestPx, sAt, if (sOldAt > 0L) sOldPx else sInPx, lAt, if (lOldAt > 0L) lOldPx else lInPx)
    }

    /** V5.0.9609 — [mint]'s chart references from its own trade history, or null when the tape has never seen the mint. */
    fun chartMarks9609(mint: String, nowMs: Long, shortMs: Long, shortMaxAgeMs: Long, longMs: Long, longMaxAgeMs: Long,
                       minSpanMs: Long): ChartMarks9609? {
        val q = tapes[mint] ?: return null
        return synchronized(q) { chartMarksOf9609(q, nowMs, shortMs, shortMaxAgeMs, longMs, longMaxAgeMs, minSpanMs) }
    }

    /**
     * V5.0.8293 — RunTape8293's scan list: mints whose newest EXECUTED print is within [windowMs] of [nowMs] (bounded by
     * the tape's own [MAX_MINTS]). A copy; the tape is not changed.
     */
    fun activeMints8293(nowMs: Long, windowMs: Long): List<String> =
        tapes.entries.filter { (_, q) -> synchronized(q) { q.lastOrNull { !it.priceOnly }?.let { nowMs - it.atMs in 0L..windowMs } == true } }
            .map { it.key }

    fun latestValidEvent8386(mint: String): Long {
        val q = tapes[mint] ?: return 0L
        return synchronized(q) { q.lastOrNull { !it.priceOnly && it.sourceTimeKnown8386 && it.sol > 0 && it.tokenQty > 0 }?.atMs ?: 0L }
    }

    fun statusLine8100(): String = "mints=${tapes.size} trades=${notes.get()} reads=${reads.get()} filledReads=${filled.get()} youngShape15s8220=${youngShapes8220.get()} readCacheHits8681=${readCacheHits8681.get()}"

    /** V5.0.8169 — why the tape could state nothing for [mint] now: NO_PRINTS (never received) or STALE (newest > [FRESH_MS]: 5 min since 8317). */
    fun absentWhy8169(mint: String, nowMs: Long = System.currentTimeMillis()): String {
        val q = tapes[mint] ?: return "NO_PRINTS"
        val last = synchronized(q) { q.lastOrNull()?.atMs } ?: return "NO_PRINTS"
        return if (nowMs - last > FRESH_MS) "STALE" else "TOO_FEW"
    }

    /** V5.0.8169 — mints whose newest print is fresh enough for [read8100] to state anything. */
    private fun freshMints8169(nowMs: Long): Int =
        tapes.values.count { q -> synchronized(q) { q.lastOrNull()?.let { nowMs - it.atMs in 0L..FRESH_MS } == true } }

    /** V5.0.8169 — tape8169[...]: which received prints reached the tape the setup features read. */
    fun statusLine8169(nowMs: Long = System.currentTimeMillis()): String =
        "tape8169[mintsWithTape=${tapes.size} fresh=${freshMints8169(nowMs)} prints=${notes.get()} printsBySource{" +
            bySource8169.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } +
            "} reads=${reads.get()} filledReads=${filled.get()}] " + statusLine8285()

    // ── V5.0.8285 provenance bookkeeping ──
    private const val SEEN_SIG_CAP_8285 = 30_000
    private val seenSig8285: MutableMap<String, String> = java.util.Collections.synchronizedMap(
        object : java.util.LinkedHashMap<String, String>(1024, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > SEEN_SIG_CAP_8285
        })
    private val lastSigned8285 = ConcurrentHashMap<String, Long>()
    private val latency8285 = ConcurrentHashMap<String, java.util.ArrayDeque<Long>>()
    private val noEventTs8285 = ConcurrentHashMap<String, AtomicLong>()
    private val crossFeedDup8285 = AtomicLong(0)
    private val sameFeedDup8285 = AtomicLong(0)
    private val unsigned8285 = AtomicLong(0)
    private val executed8285 = AtomicLong(0)
    private val priceOnly8285 = AtomicLong(0)
    private val inferred8285 = AtomicLong(0)
    private val venueSplitReads8285 = AtomicLong(0)

    /** V5.0.8285 — tape8285[...]: executed vs price-only prints, signature dedup across feeds, venue splits, feed latency. */
    fun statusLine8285(): String =
        "tape8285[executed=${executed8285.get()} priceOnly=${priceOnly8285.get()} curveInferredPriceOnly=${inferred8285.get()} " +
            "dupCrossFeed=${crossFeedDup8285.get()} dupSameFeed=${sameFeedDup8285.get()} unsigned=${unsigned8285.get()} " +
            "launchUnique8841=${launchPublishedCount8841.get()} launchDup8841=${launchDupCount8841.get()} launchConflict8841=${launchConflictCount8841.get()} " +
            "venueSplitReads=${venueSplitReads8285.get()} latency{${latencyLine8285()}} noEventTs{" +
            noEventTs8285.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } + "}]"

    // ── V5.0.8289 — memory census and pressure trim (MemoryGuard7977 registry) ──
    /** ART bytes of one retained [Trade] (header, 5 longs/doubles, 3 flags, 3 shared refs, the deque slot). */
    const val TRADE_BYTES_8289 = 72L
    /** One [seenSig8285] entry: the "mint|signature|side" key (~140 chars) and its LinkedHashMap node. */
    private const val SEEN_SIG_BYTES_8289 = 230L

    fun tapeMints8289(): Int = tapes.size
    fun tradeCount8289(): Int {
        var n = 0
        for (q in tapes.values) n += synchronized(q) { q.size }
        return n
    }
    fun seenSigCount8289(): Int = seenSig8285.size
    internal fun lastSignedCount8289(): Int = lastSigned8285.size

    /** Census estimate: retained trades, the signature dedup window, the per-feed signed stamps and the tape headers. */
    fun estBytes8289(): Long = tradeCount8289() * TRADE_BYTES_8289 + seenSigCount8289() * SEEN_SIG_BYTES_8289 +
        launchPublished8841.size * (SEEN_SIG_BYTES_8289 + 24L) + lastSigned8285.size * 140L + tapes.size * 120L

    /**
     * Pressure trim. Always: a tape whose newest print is older than [KEEP_MS] (nothing reads it). HARD: unprotected
     * tapes quiet for 10 min go, every other unprotected tape keeps its newest 400 prints, the signature window keeps
     * its newest 10,000. CRITICAL: at most 150 unprotected tapes (most recent first) of 200 prints, 5,000 signatures.
     * [protect] (an open position, an active admission, a wallet-tracked mint) keeps its tape whole. Returns prints freed.
     */
    fun trim8289(hard: Boolean, critical: Boolean, nowMs: Long, protect: (String) -> Boolean): Int {
        var freed = 0
        val keepPrints = if (critical) 200 else 400
        val quietMs = 10L * 60_000L
        val rows = tapes.entries.map { e -> Triple(e.key, e.value, synchronized(e.value) { e.value.lastOrNull()?.atMs ?: 0L }) }
        var unprotectedKept = 0
        for ((mint, q, newest) in rows.sortedByDescending { it.third }) {
            val stale = nowMs - newest > KEEP_MS
            val isProtected = !stale && (try { protect(mint) } catch (_: Throwable) { true })
            val drop = stale || (!isProtected && hard && (nowMs - newest > quietMs || (critical && unprotectedKept >= 150)))
            if (drop) { if (tapes.remove(mint, q)) { freed += synchronized(q) { q.size }; forget8681(mint) }; continue }
            if (isProtected || !hard) continue
            unprotectedKept++
            val trimmed8681 = synchronized(q) { var n = 0; while (q.size > keepPrints) { q.removeFirst(); freed++; n++ }; n }
            if (trimmed8681 > 0) bumpVersion8681(mint)
        }
        if (hard) {
            MemoryBounds8289.trimEldest8289(seenSig8285, if (critical) 5_000 else 10_000)
            MemoryBounds8289.trimEldest8289(launchPublished8841, if (critical) 5_000 else 10_000)
        }
        MemoryBounds8289.capByAge8289(lastSigned8285, if (hard) 2_000 else 8_000, 10L * 60_000L, nowMs) { it }
        return freed
    }

    /** V5.0.8360 — the newest observed price on [mint]'s tape (SOL per token, its event time): an executed print or a
     *  pool-state price, never synthesised; null when the tape holds none. ShadowMark8360 ages it. */
    fun lastPrint8360(mint: String): Pair<Double, Long>? {
        return lastObservation9311(mint)?.let { it.priceSol to it.atMs }
    }

    /** Same immutable observation as the legacy pair, retaining source and venue for present-price consumers. */
    internal fun lastObservation9311(mint: String): Trade? {
        val q = tapes[mint] ?: return null
        val t = synchronized(q) { q.lastOrNull() } ?: return null
        return t.takeIf { it.priceSol.isFinite() && it.priceSol > 0.0 && it.atMs > 0L }
    }

    /** A source-timed executed witness, not a receipt-stamped unknown or a synthetic reserve price. */
    internal fun lastWitnessedTrade9058(mint:String): Trade? {
        val q=tapes[mint] ?: return null
        val t=synchronized(q){q.lastOrNull{it.sourceTimeKnown8386 && !it.priceOnly && it.tokenQty>0.0 && it.sol>0.0}} ?: return null
        return t.takeIf{PrintWitness8750.witnessedPrint8750(mint,it.atMs,it.priceSol)}
    }

    internal fun resetForTest8100() {
        onExecutedTrade = null
        tapes.clear(); notes.set(0); reads.set(0); filled.set(0); bySource8169.clear()
        seenSig8285.clear(); lastSigned8285.clear(); latency8285.clear(); noEventTs8285.clear()
        launchPublished8841.clear(); launchPublishedCount8841.set(0); launchDupCount8841.set(0); launchConflictCount8841.set(0)
        crossFeedDup8285.set(0); sameFeedDup8285.set(0); unsigned8285.set(0); executed8285.set(0)
        priceOnly8285.set(0); inferred8285.set(0); venueSplitReads8285.set(0)
        readCache8681.clear(); tapeVersion8681.clear(); readCacheHits8681.set(0)
    }
}
