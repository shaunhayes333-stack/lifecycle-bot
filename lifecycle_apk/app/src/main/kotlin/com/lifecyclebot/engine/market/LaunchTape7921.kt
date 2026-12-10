package com.lifecyclebot.engine.market

import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.LearningPersistence
import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.engine.cortex.CortexLedger7885
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.7921 — Cortex v16: the launch tape. Catch a runner in its first minutes.
 *
 * 5.0.7914: every pump.fun create was judged at age 0 with no tape (bp=50/sp=50
 * defaults, FLOW_NONE, TOO_FEW_BARS), and nothing re-read it once its first
 * buyers arrived. "bird" was refused at birth and ran. WhaleDetector's launch
 * flow keeps only the last 90 seconds; nothing kept the tape SINCE BIRTH, which
 * is where a launch shows whether a crowd is forming.
 *
 * Per launch (from the unified Helius/PumpPortal tape, keyless via Helius):
 * crowd buyers (not the creator), crowd net SOL, buyers per minute, buy share,
 * largest-buyer and top-3 share, dev sold, price vs first print and vs peak.
 *
 * Heat = crowd buyers per minute x buy share x (1 - largest buyer share), x0.2
 * after a dev sell. A launch is PROMOTED — re-evaluated by the full pipeline
 * immediately, tagged LAUNCH_HEAT_7921, and protected from Helius eviction — the
 * moment its tape clears the bar. The bar is educated, then learned:
 *
 *   prior ("crowd forming"): age 1-20 min, >= 15 crowd buyers, >= 3 SOL crowd
 *   net, buy share >= 60%, largest buyer <= 30%, top-3 <= 55%, no dev sell,
 *   not more than 35% off its peak.
 *   learned: every launch with a tape is checkpointed once at 3 min and graded
 *   on its price 15 min later (runner = +100% peak). By heat bin: a bin proven
 *   positive (n >= 30, mean - SE > +2%) promotes by itself; if the prior's own
 *   graded record is proven negative (n >= 30, mean + SE < -2%) the prior stops
 *   promoting. Promotion only orders and re-evaluates: every gate still decides.
 */
object LaunchTape7921 {
    private const val TTL_MS = 45L * 60_000L
    private const val MAX_RECS = 3_000
    private const val WALLET_CAP = 400
    private const val PROMOTE_MIN_AGE_MS = 60_000L
    private const val PROMOTE_MAX_AGE_MS = 20L * 60_000L
    private const val CHECKPOINT_AGE_MS = 3L * 60_000L
    private const val GRADE_AFTER_MS = 15L * 60_000L
    private const val EVICT_GRACE_MS = 2L * 60_000L
    private const val PROOF_N = 30
    private const val PROOF_PCT = 2.0
    private const val PERSIST_KEY = "LAUNCH_TAPE_7921"
    // V5.0.8165 — the first-buyers tier: inside the sniper's own window (ProjectSniperAI.MAX_TOKEN_AGE_SECONDS = 180).
    private const val EARLY_MIN_AGE_MS_8165 = 20_000L
    private const val EARLY_MAX_AGE_MS_8165 = 180_000L

    /** Heat bins for the learned bar. */
    val HEAT_EDGES = doubleArrayOf(0.5, 1.0, 2.0, 4.0, 8.0)

    class Feat(
        val ageMin: Double, val crowdBuyers: Int, val crowdNetSol: Double, val buyersPerMin: Double,
        val buySharePct: Double, val largestBuyerPct: Double, val top3Pct: Double, val devSold: Boolean,
        val fromFirstPct: Double, val fromPeakPct: Double, val heat: Double,
        // V5.0.8287 — the token's own trades since its witnessed birth (dev included) and their SOL-volume buy share
        // (NaN without a trade with size). A flow reading for a launch, from its own first trades.
        val trades8287: Int = 0, val bpAll8287: Double = Double.NaN,
        // V5.0.8798 — the run from the launch's lowest executed price since birth to now (NaN before two prices)
        val runupFromLowPct8798: Double = Double.NaN,
    )

    private class Rec(val birthMs: Long) {
        var symbol = ""
        var name = ""
        var buys = 0
        var sells = 0
        var buySolAll8287 = 0.0   // V5.0.8287 — every buy's SOL (dev included), for the launch's own buy pressure
        var crowdBuySol = 0.0
        var sellSol = 0.0
        val buyerSol = HashMap<String, Double>()
        var devSold = false
        var firstPx = 0.0
        var lastPx = 0.0
        var peakPx = 0.0
        var lowPx = 0.0           // V5.0.8798 — the lowest executed price since birth
        var promotedAtMs = 0L
        var checkpointed = false
        // V5.0.8165 — first-buyers promotion: when, at what price, the peak since, graded once.
        var earlyAtMs = 0L
        var earlyPx = 0.0
        var earlyPeakPx = 0.0
        var earlyGraded = false
    }

    private class Checkpoint(val mint: String, val bin: Int, val priorPass: Boolean, val px: Double, val atMs: Long) {
        var peakPx = px
    }

    private val recs = ConcurrentHashMap<String, Rec>()
    /** V5.0.8309 — census: launch recs (~260 B) and their per-buyer SOL maps (~150 B a buyer: wallet key, node, boxed SOL). */
    fun memCount8309(): Int = recs.size
    fun estBytes8309(): Long = recs.size * 260L + (try { recs.values.sumOf { it.buyerSol.size.toLong() } } catch (_: Throwable) { 0L }) * 150L
    private val checkpoints = ConcurrentHashMap<String, Checkpoint>()
    private val binBook = HashMap<Int, CortexLedger7885.Stat>()
    private val priorBook = tapeStat8187()
    private val promotedBook = tapeStat8187()
    private val earlyBook = tapeStat8187()   // V5.0.8165 — first-buyers promotions, graded at +15 min

    /**
     * V5.0.8187 §ROBUST_CORTEX_READ — a heat-bin book reads through the label cap. Its runner flag is a peak of 2x+ since the
     * checkpoint and the graded price is never above that peak, so a label above +100% is always a runner: 5.0.8175's
     * h1 n37 / +992.9% with a 2% runner rate is one implausible label, read at its bound (raw shown beside).
     */
    private const val TAPE_RUNNER_FLOOR_PCT_8187 = 100.0
    internal fun tapeStat8187(): CortexLedger7885.Stat = CortexLedger7885.Stat(CortexLedger7885.LABEL_CAP_8187, TAPE_RUNNER_FLOOR_PCT_8187)
    private val counters = ConcurrentHashMap<String, AtomicLong>()
    private val sinceGraded = AtomicLong(0)
    @Volatile private var loaded = false
    @Volatile private var onPromote: ((String, String, String) -> Unit)? = null

    private fun inc(k: String) { counters.computeIfAbsent(k) { AtomicLong(0) }.incrementAndGet() }

    /** BotService.wireExternalStreams: (mint, symbol, name) -> re-evaluate now. */
    fun setOnPromote(cb: (String, String, String) -> Unit) { onPromote = cb }

    /** A pump.fun create (PumpPortal). Birth is the curve's create time when known. */
    fun onCreate(mint: String, symbol: String, name: String, nowMs: Long = System.currentTimeMillis()) {
        if (mint.isBlank()) return
        val born = try { com.lifecyclebot.network.PumpCurveKeys7269.createdAtMs7280(mint) } catch (_: Throwable) { null } ?: nowMs
        val r = recs.computeIfAbsent(mint) { births8798 = 0L to 0; Rec(born) }   // V5.0.8801 — a new birth recounts the rate
        r.symbol = symbol
        r.name = name
        if (recs.size > MAX_RECS) recs.entries.removeIf { nowMs - it.value.birthMs > TTL_MS }
    }

    /** Restore launch observation from a witnessed pump birth when its create websocket frame was missed.
     * Only a direct create timestamp qualifies; pool creation and first sight never manufacture a launch.
     */
    internal fun recoverBirth8167(mint: String, birthMs: Long?, nowMs: Long): Boolean {
        if (mint.isBlank() || birthMs == null || birthMs <= 0L || nowMs - birthMs !in 0L..TTL_MS) return false
        if (recs.size >= MAX_RECS && !recs.containsKey(mint)) {
            recs.entries.removeIf { nowMs - it.value.birthMs > TTL_MS }
            if (recs.size >= MAX_RECS) return false
        }
        if (recs.putIfAbsent(mint, Rec(birthMs)) == null) births8798 = 0L to 0   // V5.0.8801 — a new birth recounts the rate
        return true
    }

    // V5.0.8169 — RECOVERY_BIRTH_UNKNOWN_8168 counts trade EVENTS (5.0.8168: 59), not mints; the distinct birthless mints
    // are counted once each, split by pump suffix (a pump mint here is a launch whose create frame was missed).
    private val unknownMints8169 = ConcurrentHashMap.newKeySet<String>()

    private fun noteUnknownMint8169(mint: String) {
        if (unknownMints8169.size >= MAX_RECS) unknownMints8169.clear()
        if (unknownMints8169.add(mint)) {
            inc(if (com.lifecyclebot.engine.truth.LaunchBirth8169.pumpMint8169(mint)) "RECOVERY_UNKNOWN_PUMP_MINTS_8169" else "RECOVERY_UNKNOWN_OTHER_MINTS_8169")
        }
    }

    /** DataOrchestrator.onTapeTrade7773: one trade from the unified tape. */
    fun onTrade(mint: String, wallet: String, sol: Double, isBuy: Boolean, nowMs: Long = System.currentTimeMillis()) {
        if (!recs.containsKey(mint)) {
            // V5.0.8169 — every direct create witness in memory (create frame, pump.fun record, curve create, the mint's own
            // bonding-curve pair, its oldest signature), earliest wins and is named; a later pool or first sight never is.
            val found8169 = try { com.lifecyclebot.engine.truth.LaunchBirth8169.launchBirth8169(mint, nowMs) } catch (_: Throwable) { null }
            val birth = found8169?.birthMs
            if (!recoverBirth8167(mint, birth, nowMs)) {
                inc(if (birth == null) "RECOVERY_BIRTH_UNKNOWN_8168" else if (nowMs - birth !in 0L..TTL_MS)
                    "RECOVERY_BIRTH_OUTSIDE_WINDOW_8168" else "RECOVERY_CAPACITY_8168")
                if (birth == null) noteUnknownMint8169(mint)
            } else {
                inc("RECOVERY_BIRTH_ACCEPTED_8168")
                found8169?.let { inc("RECOVERY_SOURCE_8169_${it.source}") }
            }
        }
        val r = recs[mint] ?: return // no witnessed pump birth: not a launch
        if (nowMs - r.birthMs > TTL_MS || !sol.isFinite() || sol <= 0.0) return
        val dev = try { com.lifecyclebot.engine.OperatorRegistry.getDevWallet(mint) } catch (_: Throwable) { null }
        synchronized(r) {
            if (isBuy) {
                r.buys++
                r.buySolAll8287 += sol
                if (wallet.isNotBlank() && wallet != dev) {
                    r.crowdBuySol += sol
                    if (r.buyerSol.size < WALLET_CAP || r.buyerSol.containsKey(wallet)) r.buyerSol[wallet] = (r.buyerSol[wallet] ?: 0.0) + sol
                }
            } else {
                r.sells++
                r.sellSol += sol
                if (dev != null && wallet == dev) r.devSold = true
            }
        }
        maybePromote(mint, r, nowMs)
    }

    /**
     * V5.0.9406 — the crowd's SOL [mint]'s launch record saw traded since birth (crowd buys, the creator's own buys excluded,
     * plus every sell), while the record is inside its window [TTL_MS] (under an hour); 0.0 = no record or none.
     */
    fun crowdSol9406(mint: String, nowMs: Long = System.currentTimeMillis()): Double {
        val r = recs[mint.trim()] ?: return 0.0
        if (nowMs - r.birthMs !in 0L..TTL_MS) return 0.0
        return synchronized(r) { r.crowdBuySol + r.sellSol }
    }

    /** V5.0.9405 — the SOL [mint]'s launch record saw executed (buys + sells) since its birth, while the record is live; 0 = none. */
    fun executedSol9405(mint: String): Double = recs[mint.trim()]?.let { r -> synchronized(r) { r.buySolAll8287 + r.sellSol } } ?: 0.0

    /** DataOrchestrator.onTradePrint7819: the executed price (SOL per token). */
    fun onPrice(mint: String, priceSol: Double) {
        if (!priceSol.isFinite() || priceSol <= 0.0) return
        recs[mint]?.let { r -> synchronized(r) {
            if (r.firstPx <= 0.0) r.firstPx = priceSol; r.lastPx = priceSol; if (priceSol > r.peakPx) r.peakPx = priceSol
            if (r.lowPx <= 0.0 || priceSol < r.lowPx) r.lowPx = priceSol
            if (r.earlyAtMs > 0L && priceSol > r.earlyPeakPx) r.earlyPeakPx = priceSol
        } }
        checkpoints[mint]?.let { c -> if (priceSol > c.peakPx) c.peakPx = priceSol }
    }

    /** Pure: heat from the tape (crowd buyers per minute, weighted by flow quality). */
    fun heatOf(crowdBuyers: Int, ageMin: Double, buySharePct: Double, largestBuyerPct: Double, devSold: Boolean): Double {
        if (crowdBuyers <= 0 || !ageMin.isFinite()) return 0.0
        val perMin = crowdBuyers / ageMin.coerceAtLeast(1.0)
        return perMin * (buySharePct / 100.0).coerceIn(0.0, 1.0) * (1.0 - largestBuyerPct / 100.0).coerceIn(0.0, 1.0)
    }

    /** Pure: the educated prior bar ("a crowd is forming"). */
    fun priorPass(f: Feat): Boolean =
        f.ageMin >= 1.0 && f.ageMin <= 20.0 && f.crowdBuyers >= 15 && f.crowdNetSol >= 3.0 && f.buySharePct >= 60.0 &&
            f.largestBuyerPct <= 30.0 && f.top3Pct <= 55.0 && f.fromPeakPct.isFinite() && f.fromPeakPct >= -35.0

    /**
     * Pure (V5.0.8165): the first-buyers bar — the cheat sheet's "buy before the pump": real early buying before the
     * price has moved. 5.0.8162 live: 263 launches, 66 checkpointed, ONE promotion, because the only bar (15 crowd buyers,
     * 3 SOL) is ignition — and the sniper, whose window is the first 180 s and which only engages PRE_IGNITION, saw one
     * candidate all session. Age 20 s - 3 min, >= 3 distinct crowd buyers (not the creator), >= 0.3 SOL crowd net,
     * buy share >= 60%, largest buyer <= 40%, top-3 <= 70%, no dev sell, price at most +60% over its first print and
     * not more than 20% off its peak. Promotion only re-evaluates: every gate (sniper flow, safety, FDG) still decides.
     */
    fun earlyPass8165(f: Feat): Boolean =
        f.ageMin >= EARLY_MIN_AGE_MS_8165 / 60_000.0 && f.ageMin <= EARLY_MAX_AGE_MS_8165 / 60_000.0 &&
            f.crowdBuyers >= 3 && f.crowdNetSol >= 0.3 && f.buySharePct >= 60.0 &&
            f.largestBuyerPct <= 40.0 && f.top3Pct <= 70.0 && !f.devSold &&
            f.fromFirstPct.isFinite() && f.fromFirstPct <= 60.0 && f.fromPeakPct.isFinite() && f.fromPeakPct >= -20.0

    /** Pure: is a graded record proven positive / negative? */
    fun provenPositive(s: CortexLedger7885.Stat): Boolean =
        s.n >= PROOF_N && s.n > 1.0 && s.mean() - kotlin.math.sqrt(s.variance() / s.n) > PROOF_PCT

    fun provenNegative(s: CortexLedger7885.Stat): Boolean =
        s.n >= PROOF_N && s.n > 1.0 && s.mean() + kotlin.math.sqrt(s.variance() / s.n) < -PROOF_PCT

    fun features(mint: String, nowMs: Long = System.currentTimeMillis()): Feat? {
        val r = recs[mint] ?: return null
        return synchronized(r) {
            val ageMin = (nowMs - r.birthMs) / 60_000.0
            val crowd = r.buyerSol.size
            // superseded by V5.0.9311 — top-three needs constant storage, not a sort of
            // every wallet on every print/feature read while holding this launch's lock.
            val ranked = LaunchBuyerTotals9311.read(r.buyerSol.values)
            val total = r.crowdBuySol
            val largest = if (total > 0.0) ranked.largest / total * 100.0 else 0.0
            val top3 = if (total > 0.0) ranked.topThree / total * 100.0 else 0.0
            val share = if (total + r.sellSol > 0.0) total / (total + r.sellSol) * 100.0 else 50.0
            Feat(
                ageMin = ageMin, crowdBuyers = crowd, crowdNetSol = total - r.sellSol,
                buyersPerMin = crowd / ageMin.coerceAtLeast(1.0), buySharePct = share,
                largestBuyerPct = largest, top3Pct = top3, devSold = r.devSold,
                fromFirstPct = if (r.firstPx > 0.0 && r.lastPx > 0.0) (r.lastPx / r.firstPx - 1.0) * 100.0 else Double.NaN,
                fromPeakPct = if (r.peakPx > 0.0 && r.lastPx > 0.0) (r.lastPx / r.peakPx - 1.0) * 100.0 else Double.NaN,
                heat = heatOf(crowd, ageMin, share, largest, r.devSold),
                trades8287 = r.buys + r.sells,
                bpAll8287 = if (r.buySolAll8287 + r.sellSol > 0.0) r.buySolAll8287 / (r.buySolAll8287 + r.sellSol) * 100.0 else Double.NaN,
                runupFromLowPct8798 = if (r.lowPx > 0.0 && r.lastPx > 0.0 && r.peakPx > r.lowPx) (r.lastPx / r.lowPx - 1.0) * 100.0 else Double.NaN,
            )
        }
    }

    private fun binOf(heat: Double): Int = CortexLedger7885.binOf(HEAT_EDGES, heat)

    /**
     * V5.0.8798 — HeliusCurveTape8354: a decoded pump.fun print of a mint no desk watches yet. The program-wide stream sees
     * every curve trade, but only watched mints reached this tape (through PumpFunWS's frame), so a launch's crowd, dev sell,
     * peak and low existed only once someone was already watching it. Every print now builds its launch's tape from birth.
     * Watched mints keep arriving through DataOrchestrator only (never both), so nothing is counted twice.
     */
    fun onProgramPrint8798(mint: String, wallet: String, sol: Double, isBuy: Boolean, priceSol: Double, nowMs: Long = System.currentTimeMillis()) {
        onTrade(mint, wallet, sol, isBuy, nowMs)
        onPrice(mint, priceSol)
        inc("PROGRAM_PRINT_8798")
    }

    @Volatile private var births8798: Pair<Long, Int> = 0L to 0
    @Volatile private var births8798Window = 0L

    /** V5.0.8798 — launches witnessed born in the last [windowMs] (the market's launch rate), recounted at most every 30 s. */
    fun birthsSince8798(windowMs: Long, nowMs: Long = System.currentTimeMillis()): Int {
        val (at, n) = births8798
        if (births8798Window == windowMs && nowMs - at in 0L..30_000L) return n
        val c = recs.values.count { nowMs - it.birthMs in 0L..windowMs }
        births8798 = nowMs to c; births8798Window = windowMs
        return c
    }

    /** V5.0.8287 — the trades the launch tape observed for [mint] since its witnessed birth; null = no launch record (unobserved). */
    fun observedTrades8287(mint: String, nowMs: Long = System.currentTimeMillis()): Int? {
        val r = recs[mint] ?: return null
        if (nowMs - r.birthMs > TTL_MS) return null
        return synchronized(r) { r.buys + r.sells }
    }

    private fun maybePromote(mint: String, r: Rec, nowMs: Long) {
        maybePromoteEarly8165(mint, r, nowMs)
        val age = nowMs - r.birthMs
        if (r.promotedAtMs > 0L || age < PROMOTE_MIN_AGE_MS || age > PROMOTE_MAX_AGE_MS) return
        val f = features(mint, nowMs) ?: return
        ensureLoaded()
        val (prior, learned) = synchronized(this) {
            (priorPass(f) && !provenNegative(priorBook)) to (binBook[binOf(f.heat)]?.let { provenPositive(it) } == true)
        }
        if (!prior && !learned) return
        // V5.0.7925 — claim the promotion once (two feeds can deliver the same trade burst).
        val claimed = synchronized(r) { if (r.promotedAtMs > 0L) false else { r.promotedAtMs = nowMs; true } }
        if (!claimed) return
        val why = if (learned) "LEARNED_HEAT_BIN" else "PRIOR_CROWD_FORMING"
        inc("PROMOTED_$why")
        try {
            PipelineHealthCollector.labelInc("LAUNCH_TAPE_7921_PROMOTED")
            ForensicLogger.lifecycle(
                "LAUNCH_TAPE_7921_PROMOTED",
                "mint=${mint.take(10)} sym=${r.symbol} why=$why age=${"%.1f".format(f.ageMin)}m crowd=${f.crowdBuyers} net=${"%.2f".format(f.crowdNetSol)}SOL " +
                    "buyShare=${f.buySharePct.toInt()}% largest=${f.largestBuyerPct.toInt()}% top3=${f.top3Pct.toInt()}% heat=${"%.2f".format(f.heat)} fromFirst=${"%+.0f".format(f.fromFirstPct)}%",
            )
        } catch (_: Throwable) {}
        try { onPromote?.invoke(mint, r.symbol, r.name) } catch (_: Throwable) {}
    }

    /** V5.0.8165 — the first-buyers tier, independent of the crowd-forming promotion (a coin can get both). */
    private fun maybePromoteEarly8165(mint: String, r: Rec, nowMs: Long) {
        val age = nowMs - r.birthMs
        if (r.earlyAtMs > 0L || age < EARLY_MIN_AGE_MS_8165 || age > EARLY_MAX_AGE_MS_8165) return
        val f = features(mint, nowMs) ?: return
        if (!earlyPass8165(f)) return
        ensureLoaded()
        // Learned: the tier stops promoting once its own graded record is proven negative.
        if (synchronized(this) { provenNegative(earlyBook) }) { inc("EARLY_SUSPENDED_PROVEN_NEGATIVE"); return }
        val claimed = synchronized(r) {
            if (r.earlyAtMs > 0L || r.lastPx <= 0.0) false else { r.earlyAtMs = nowMs; r.earlyPx = r.lastPx; r.earlyPeakPx = r.lastPx; true }
        }
        if (!claimed) return
        inc("PROMOTED_EARLY_FIRST_BUYERS")
        try {
            PipelineHealthCollector.labelInc("LAUNCH_TAPE_8165_EARLY_PROMOTED")
            ForensicLogger.lifecycle(
                "LAUNCH_TAPE_8165_EARLY_PROMOTED",
                "mint=${mint.take(10)} sym=${r.symbol} age=${(age / 1000L)}s crowd=${f.crowdBuyers} net=${"%.2f".format(f.crowdNetSol)}SOL " +
                    "buyShare=${f.buySharePct.toInt()}% largest=${f.largestBuyerPct.toInt()}% top3=${f.top3Pct.toInt()}% fromFirst=${"%+.0f".format(f.fromFirstPct)}%",
            )
        } catch (_: Throwable) {}
        try { onPromote?.invoke(mint, r.symbol, r.name) } catch (_: Throwable) {}
    }

    /** V5.0.8165 — the tape's last executed price (SOL per token), or 0.0. */
    /** V5.0.8945 — the launch's (symbol, name) from its create, blank when unheard. */
    fun symbolName8945(mint: String): Pair<String, String> = recs[mint]?.let { r -> synchronized(r) { r.symbol to r.name } } ?: ("" to "")

    fun lastPriceSol8165(mint: String): Double = recs[mint]?.let { r -> synchronized(r) { r.lastPx } } ?: 0.0

    /** Heat without the full feature build (no sort) — for the eviction scan. */
    private fun quickHeat(r: Rec, nowMs: Long): Double = synchronized(r) {
        val total = r.crowdBuySol
        val largest = if (total > 0.0) (r.buyerSol.values.maxOrNull() ?: 0.0) / total * 100.0 else 0.0
        val share = if (total + r.sellSol > 0.0) total / (total + r.sellSol) * 100.0 else 50.0
        heatOf(r.buyerSol.size, (nowMs - r.birthMs) / 60_000.0, share, largest, r.devSold)
    }

    /**
     * V5.0.7948 — does this launch still need its Helius tape? Promoted, or
     * young enough to be promoted or checkpointed. Off-watchlist mints past this
     * are released by DataOrchestrator's subscription housekeeping.
     */
    fun tapeInUse7948(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val r = recs[mint] ?: return false
        return r.promotedAtMs > 0L || r.earlyAtMs > 0L || nowMs - r.birthMs <= PROMOTE_MAX_AGE_MS
    }

    /** Was this mint promoted (protect it from Helius eviction; voters read it)? */
    fun promoted(mint: String): Boolean = recs[mint]?.let { it.promotedAtMs > 0L || it.earlyAtMs > 0L } ?: false

    /**
     * HeliusWebSocket eviction: the coldest launch past its grace period goes
     * first, so hot launches keep their tape. Null = no opinion (caller falls back).
     */
    fun evictionVictim(candidates: Collection<String>, nowMs: Long = System.currentTimeMillis()): String? =
        candidates.asSequence()
            .map { m -> m to recs[m] }
            .filter { (_, r) -> r == null || (nowMs - r.birthMs > EVICT_GRACE_MS && r.promotedAtMs == 0L) }
            .minByOrNull { (_, r) -> if (r == null) -1.0 else quickHeat(r, nowMs) }
            ?.first

    /** ExitRegret7752.tick clock: checkpoints at 3 min, grades at +15 min, expiry. */
    fun tick(nowMs: Long = System.currentTimeMillis()) {
        ensureLoaded()
        for ((mint, r) in recs.entries) {
            // V5.0.8165 — grade a first-buyers promotion 15 min after it (runner = +100% from the promotion price).
            if (r.earlyAtMs > 0L && !r.earlyGraded && nowMs - r.earlyAtMs >= GRADE_AFTER_MS) {
                val (px0, last, peak) = synchronized(r) { r.earlyGraded = true; Triple(r.earlyPx, r.lastPx, r.earlyPeakPx) }
                if (px0 > 0.0 && last > 0.0) {
                    val ret = ((last / px0 - 1.0) * 100.0).coerceIn(CortexLedger7885.Y_MIN, CortexLedger7885.Y_MAX)  // V5.0.8322 — stored raw (no win cap)
                    synchronized(this) { earlyBook.add(ret, peak / px0 >= 2.0) }
                    inc("EARLY_GRADED")
                    if (sinceGraded.incrementAndGet() >= 20) { sinceGraded.set(0); persist() }
                }
            }
            if (nowMs - r.birthMs > TTL_MS) { recs.remove(mint); continue }
            if (!r.checkpointed && nowMs - r.birthMs >= CHECKPOINT_AGE_MS && r.lastPx > 0.0 && r.buys >= 3) {
                r.checkpointed = true
                val f = features(mint, nowMs) ?: continue
                checkpoints[mint] = Checkpoint(mint, binOf(f.heat), priorPass(f), r.lastPx, nowMs)
                inc("CHECKPOINTED")
            }
        }
        for ((mint, c) in checkpoints.entries) {
            if (nowMs - c.atMs < GRADE_AFTER_MS) continue
            checkpoints.remove(mint)
            val px = recs[mint]?.lastPx ?: continue
            if (px <= 0.0 || c.px <= 0.0) continue
            val ret = ((px / c.px - 1.0) * 100.0).coerceIn(CortexLedger7885.Y_MIN, CortexLedger7885.Y_MAX)  // V5.0.8322 — stored raw (8187 clamped at ingestion)
            val runner = c.peakPx / c.px >= 2.0
            val wasPromoted = promoted(mint)
            synchronized(this) {
                binBook.getOrPut(c.bin) { tapeStat8187() }.add(ret, runner)
                if (c.priorPass) priorBook.add(ret, runner)
                if (wasPromoted) promotedBook.add(ret, runner)
            }
            inc("GRADED")
            if (sinceGraded.incrementAndGet() >= 20) { sinceGraded.set(0); persist() }
        }
        if (checkpoints.size > 2_000) checkpoints.entries.removeIf { nowMs - it.value.atMs > GRADE_AFTER_MS * 2 }
    }

    private fun ensureLoaded() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            loaded = true
            try {
                val o = org.json.JSONObject(LearningPersistence.load(PERSIST_KEY) ?: return)
                o.optJSONObject("bins")?.let { j -> for (k in j.keys()) k.toIntOrNull()?.let { b -> binBook[b] = tapeStat8187().also { it.decode(j.optString(k)) } } }
                o.optString("prior").takeIf { it.isNotBlank() }?.let { priorBook.decode(it) }
                o.optString("promoted").takeIf { it.isNotBlank() }?.let { promotedBook.decode(it) }
                o.optString("early8165").takeIf { it.isNotBlank() }?.let { earlyBook.decode(it) }
            } catch (_: Throwable) {}
        }
    }

    private fun persist() {
        try {
            val json = synchronized(this) {
                org.json.JSONObject()
                    .put("bins", org.json.JSONObject().also { j -> binBook.forEach { (k, v) -> j.put(k.toString(), v.encode()) } })
                    .put("prior", priorBook.encode()).put("promoted", promotedBook.encode())
                    .put("early8165", earlyBook.encode()).toString()
            }
            LearningPersistence.save(PERSIST_KEY, json)
        } catch (_: Throwable) {}
    }

    private fun fmt(s: CortexLedger7885.Stat): String =
        CortexLedger7885.fmt8187(s, "/run${(s.runnerRate() * 100).toInt()}%")  // V5.0.8187 — robust read, raw beside when they differ

    fun statusLine(): String {
        ensureLoaded()
        return synchronized(this) {
            "launches=${recs.size} checkpoints=${checkpoints.size} actions=${counters.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }} " +
                "priorBar=${fmt(priorBook)}${if (provenNegative(priorBook)) " SUSPENDED" else ""} promoted=${fmt(promotedBook)} " +
                "early8165=${fmt(earlyBook)}${if (provenNegative(earlyBook)) " SUSPENDED" else ""} " +
                "byHeat15m=[${(0..HEAT_EDGES.size).joinToString(" ") { b -> "h$b:${binBook[b]?.let { fmt(it) + if (provenPositive(it)) "*" else "" } ?: "-"}" }}]"
        }
    }
}
