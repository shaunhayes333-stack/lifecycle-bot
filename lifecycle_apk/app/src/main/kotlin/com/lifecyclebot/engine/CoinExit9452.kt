package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441
import com.lifecyclebot.engine.truth.CandleCoverage8284
import com.lifecyclebot.engine.truth.EntryStrategySnapshot6450
import com.lifecyclebot.engine.truth.MultiTimeframeCharts8521
import com.lifecyclebot.engine.truth.ProtectiveExitScheduler6450
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9452 — ONE PER-COIN EXIT OWNS EVERY LIVE MEME POSITION. Owner, 12 Dec: "it needs wins to be double the size of
 * loses"; "just replace it"; "we interpret data incorrectly and grade coins in aggregate data which is wrong". Owner
 * approval of 11 Dec 02:19 (docs/LOCKED_RULES.md): R10's stop / arm / give become per-coin levels set from each coin's own
 * measured swings.
 *
 * Evidence (DATA_MAP "## 5.0.9452"): the owner's 37 live positions of 11-12 Dec were closed by about 25 different exit
 * layers (DEAD_MONEY_CULL, RAPID_TRAILING_STOP, THESIS_TIME_STOP, STRUCTURE_STOP, CHART_STOP, PEAK_CAPTURE_TRAIL, STRICT_SL,
 * TICK_HARD_FLOOR, ...); R10 closed none of them. Bot-exit wins averaged +7.0 %, losses -12.0 % (payoff 0.58). One exit
 * now owns the position, and every other ordinary exit is held at the sell doors (Executor.requestSellCore7948, doSell,
 * requestPartialSell) exactly as the 8096 lifecycle hold holds them. Integrity and money-safety exits (rug, liquidity
 * pull, dev dump, honeypot, freeze, catastrophe / emergency tier, manual, reconciler, rotation) always pass
 * (LifecycleHold8065.passes8065). A position the lifecycle hold owns (+100 % promotion, lifecycle lanes with runner
 * evidence) stays the hold's: this exit hands it over.
 *
 * The exit, in units of the coin's own risk R (V5.0.9833 §EVERY_LINE_MOVES_WITH_ITS_COIN, R289: no fixed % in it):
 *   R      = the wider of 3 x the coin's median move between 10 s closes and the deepest dip it has climbed back from plus one
 *            move ([risk9832]); never narrower than its own pre-buy minute chart's room ([seed9832]). Other mints cannot
 *            widen it (5.0.9880). A coin that dips 25 % before it pushes gets that room; one that never dips a tight line;
 *   STOP   gross <= -R until the coin has shown +R;
 *   TRAIL  from +R: the higher of its own last swing low ([pivotLow9832]) and its peak less R, held while its own buyers arrive
 *          and it holds its own higher low (RunnerHold9807);
 *   TAKE   half when it gains 2R, also held while its own buyers arrive, so it sells when the push ends.
 * Past +100 % the lifecycle hold (8096's ladder: 2x / 5x / 10x) takes the position over.
 *
 * V5.0.9456 §THE_DOCTRINE_SELLS_THE_GREEN_SIDE — owner, 12 Dec 22:48: "we keep building off the bots results not building towards
 * or targeting the behaviour it should be making"; "break any locked rule that doesn't make sense". R100's profit side (half at
 * +2R, about +16-30 %) is not the behaviour that made AATE's measured winners: rice (6J3m4E2A, MOONSHOT, +190.67 %) sold on
 * 9060's runner doctrine ladder to the exact share (25 % at 2.93x, 18 % of the rest at 5.18x, then the 20 % reserve on the trail),
 * Split (EXPRESS, +75.9 %) sold whole on RUNNER_DOCTRINE_TRAIL_8630; under R100 the same paths bank about +45-55 % and
 * +130-170 %. The research replay (8,573 coins, first decision, 1 h paths) puts the money in a trail on the held peak (10 % stop,
 * 15 % trail +4.9 +-1.5 % at the line) and in the 2-3 % of coins that reach +100 %; fixed early takes lose. So on a runner-
 * doctrine lane (RunnerDoctrine8584.rides8584 of the entry lane: SHITCOIN, MOONSHOT, EXPRESS, PROJECT_SNIPER, MANIPULATED,
 * DIP_HUNTER) this exit is the LOSS side only: the stop at -R from the coin's own swings, no break-even, no 2R half, no trail of
 * its own. The green side is the doctrine's: the TIERS_7967 ladder (SpikeCapture7943 rungs) and the doctrine / hunter / launch
 * trails (RunnerDoctrine8584.ownExit8630) pass this exit and every other ordinary profit exit stays held. Other lanes are
 * unchanged. Owning and running are one test: this exit holds other exits only while its own mark loop has run for the position
 * in the last [RUNNING_MS_9456] (9452's first report: 23 exits and 9 rung slices held at +148-178 % with open=0).
 */
object CoinExit9452 {
    private const val PREFIX_9452 = "COINEXIT_9452_"
    private const val SWING_K_9452 = 3.0
    // V5.0.9833 (R289) — only for a coin with no chart of its own yet and no named neighbour; its first own closes replace it.
    const val R_DEFAULT_PCT_9452 = 12.0
    private const val TAKE_R_9452 = 2.0
    const val TAKE_FRAC_9452 = 0.5
    private const val SEED_CANDLES_9832 = 30
    private const val BAR_MS_9452 = 10_000L
    private const val MIN_CLOSES_9452 = 3
    private const val MAX_CLOSES_9452 = 360
    internal const val SELL_RETRY_MS_9452 = 3_000L
    // Named so the exit arbiter ranks the stops as hard-risk exits (no hold or ticket suppresses them) and the take as a
    // profit slice (RunnerExitContract8136.tierOf8136: HARD_STOP / STOP_FLOOR / TAKE_PROFIT).
    private const val KIND_STOP_9452 = "HARD_STOP"
    private const val KIND_TRAIL_9452 = "STOP_FLOOR_TRAIL"
    // V5.0.9915 (R504) — the take is the early profit lock (was TAKE_PROFIT_2R); the rest's floor after it is a hard stop
    // that is also a profit lock, so the sell door races its routes for it (SellRouteRace8083 / CloseLease urgent words).
    private const val KIND_TAKE_9452 = "TAKE_PROFIT_LOCK_9915"
    private const val KIND_LOCK_FLOOR_9915 = "STOP_FLOOR_PROFIT_LOCK_9915"

    private class State(var r: Double, var peak: Double) {
        var targetR = r
        var seedPct = Double.NaN
        var seedTried9892 = false
        var paidPct = Double.NaN
        val closes = ArrayDeque<Double>()   // gross % at each 10 s close
        var barStart = 0L
        var lastGross = Double.NaN
        var lastStopMult = Double.NaN
        var lastRides = false
        @Volatile var seenAt = 0L
        var lastSellMs = 0L
        var lastWasSlice = false
        // V5.0.9587 — the coin's own mark cadence (gaps between observed marks); the running window follows it
        val gaps9587 = LongArray(com.lifecyclebot.engine.truth.MarkCadence9587.GAPS_9587)
        val gapScratch9587 = LongArray(com.lifecyclebot.engine.truth.MarkCadence9587.GAPS_9587)
        var gapN9587 = 0
        @Volatile var windowMs9587 = com.lifecyclebot.engine.truth.MarkCadence9587.UNKNOWN_MS_9587
    }
    private val states = ConcurrentHashMap<String, State>()
    // Only actual observations advance the position clock.
    private val invalidMark9489 = AtomicLong(0)
    internal fun observed9489(px: Double, lastPrice: Double, at: Long, entry: Long, now: Long): Boolean =
        px.isFinite() && px > 0.0 && px == lastPrice && entry > 0L &&
            at >= entry && now - at in 0L..SpikeCapture7943.FRESH_MARK_MS_7944

    /** Pure (V5.0.9727): a read of the coin's own venue at [at] may stand in for a listed price last set at [listedAt]. */
    internal fun venueServes9727(at: Long, listedAt: Long, entry: Long, now: Long): Boolean =
        entry > 0L && at > listedAt && at >= entry && now - at in 0L..SpikeCapture7943.FRESH_MARK_MS_7944
    private val venueMarks9727 = AtomicLong(0)

    /** A still-fresh listed quote can be behind a new reserve observation. Resolve price and clock together. */
    internal fun exitMark9880(listed: Double?, lastPrice: Double, listedAt: Long, venue: Pair<Double, Long>?,
                              entry: Long, now: Long): Pair<Double, Long>? {
        if (venue != null && venue.first.isFinite() && venue.first > 0.0 && venueServes9727(venue.second, listedAt, entry, now))
            return venue
        return listed?.takeIf { observed9489(it, lastPrice, listedAt, entry, now) }?.let { it to listedAt }
    }

    internal fun cooldown9489(lastMs: Long, lastWasSlice: Boolean, fraction: Double, nowMs: Long): Boolean =
        lastMs > 0L && nowMs - lastMs in 0L until SELL_RETRY_MS_9452 && !(lastWasSlice && fraction == 1.0)

    internal const val RUNNING_MS_9456 = 15_000L
    private val doctrineMarks9456 = AtomicLong(0)
    private val notRunning9456 = AtomicLong(0)
    private val ownCadenceKept9587 = AtomicLong(0)
    private val held = AtomicLong(0)
    private val partialsHeld = AtomicLong(0)
    private val exits = ConcurrentHashMap<String, AtomicLong>()

    // ── pure ──

    /** Pure: the median absolute change between consecutive 10 s closes (gross %), or null under three closes. */
    fun medianSwing9452(closes: List<Double>): Double? {
        if (closes.size < MIN_CLOSES_9452) return null
        val d = (1 until closes.size).map { kotlin.math.abs(closes[it] - closes[it - 1]) }.filter { it.isFinite() }.sorted()
        if (d.isEmpty()) return null
        val m = d.size / 2
        return if (d.size % 2 == 1) d[m] else (d[m - 1] + d[m]) / 2.0
    }

    /** V5.0.9727 (P0-05): after a restart this exit's peak is the lot's own saved raw high, not the price it happened to restart at. */
    internal fun savedPeak9727(pos: com.lifecyclebot.data.Position, mint: String, grossPct: Double): Double {
        val w = pos.profitWitness9465?.takeIf { it.valid9465() && it.hasRawPrice9465() && it.mint == mint &&
            it.positionId == pos.positionId && it.entryTimeMs == pos.entryTime &&
            kotlin.math.abs(it.rawEntryUsd / pos.entryPrice - 1.0) <= 1e-6 } ?: return grossPct
        return maxOf(grossPct, (w.rawHighUsd / pos.entryPrice - 1.0) * 100.0)
    }

    /** Pure (V5.0.9727, P0-05): the stop of a coin that is under its entry never moves further away (a falling coin swings more). */
    fun keepStop9727(held: Double, own: Double, grossPct: Double, first: Boolean): Double =
        if (first || grossPct >= 0.0) own else minOf(held, own)

    /** A smaller swing at a bar boundary can put the new line above every
     * price this lot has seen. On an unchanged or recovering mark that is a
     * change in the estimate, not a price crossing. Keep the existing line
     * armed and check the new one on every tick, including within this bar.
     * An initial seed, an actual decline or an existing breach acts now. */
    internal fun activeRisk(armed: Double, target: Double, previousGross: Double,
                            gross: Double, peak: Double): Double =
        if (target < armed && peak <= -target && previousGross > -armed &&
            gross >= previousGross && gross <= peak) armed else target

    /**
     * V5.0.9903 §R502_A_FRESH_BUYS_ROOM_IS_ITS_OWN_PRE_BUY_PACE — owner, 31 Dec 05:20 (Brisbane): "it buys and then sells things
     * 30 seconds later a longer probation wait is needed". 5.0.9902 live, seven trades: the per-coin stop measured R from the
     * first three 10 s closes after the fill (median of two moves), so a coin that had just been bought, with its price barely
     * moving yet, got an R of 0.1 % to 3 % and its normal wobble sold it: Genie R1.03 at -1 % after 38 s, 20267 R3.13 at -3 % after
     * 100 s (it had touched +0.3 % and printed +11 % on its tape 32 s after the buy), Max R1.48 trail at 0 %, NEO R0.57, PLAY R0.52
     * at 0 %, TRENCHES R0.10. The coin's own executed trades before the buy (TradeTape8100) are now its first closes: the same
     * 10 s bars, each the last traded price, as gross % of the last traded price before the buy, up to the exit's own memory
     * ([MAX_CLOSES_9452]). Its R is then 3 x its own median move and its deepest recovered dip, as R289 says, from the start. A
     * bar with no trade is not a close (no flat bars invented). A coin with no trades on the tape before the buy is unchanged.
     */
    fun preCloses9903(atMs: LongArray, pxSol: DoubleArray, n: Int, entryMs: Long): List<Double> {
        var last = -1
        for (i in 0 until n) if (atMs[i] < entryMs && pxSol[i].isFinite() && pxSol[i] > 0.0 && (last < 0 || atMs[i] >= atMs[last])) last = i
        if (last < 0) return emptyList()
        val ref = pxSol[last]
        val bars = java.util.TreeMap<Long, Pair<Long, Double>>()
        for (i in 0 until n) {
            val at = atMs[i]; val px = pxSol[i]
            if (at >= entryMs || !px.isFinite() || px <= 0.0) continue
            val b = at / BAR_MS_9452
            val cur = bars[b]
            if (cur == null || at >= cur.first) bars[b] = at to px
        }
        return bars.values.map { (it.second / ref - 1.0) * 100.0 }
    }

    private fun preBuyCloses9903(mint: String, entryMs: Long): List<Double> {
        if (entryMs <= 0L) return emptyList()
        return com.lifecyclebot.engine.truth.TradeTape8100.onTape9737(mint) { q ->
            val n = q.size
            val at = LongArray(n); val px = DoubleArray(n)
            var m = 0
            for (i in 0 until n) {
                if (q.isPriceOnlyAt(i)) continue
                at[m] = q.atMsAt(i); px[m] = q.priceSolAt(i); m++
            }
            preCloses9903(at, px, m, entryMs)
        } ?: emptyList()
    }
    private val preSeeded9903 = AtomicLong(0)

    /** Pure (V5.0.9833): the deepest pullback (% of its high) the coin later climbed back over; 0 with none. */
    fun recoveredDip9832(closes: List<Double>): Double {
        var high = Double.NaN; var low = Double.NaN; var deepest = 0.0
        for (g in closes) {
            val m = 1.0 + g / 100.0
            if (!g.isFinite() || !(m > 0.0)) continue
            if (high.isNaN() || m > high) {
                if (!low.isNaN() && low < high) deepest = maxOf(deepest, (1.0 - low / high) * 100.0)
                high = m; low = Double.NaN
            } else if (low.isNaN() || m < low) low = m
        }
        return deepest
    }

    /** Pure (V5.0.9833): the low (gross %) of the coin's last pullback of at least [minDepthPct] that a new high followed; NaN with none. */
    fun pivotLow9832(closes: List<Double>, minDepthPct: Double): Double {
        var high = Double.NaN; var low = Double.NaN; var pivot = Double.NaN
        for (g in closes) {
            val m = 1.0 + g / 100.0
            if (!g.isFinite() || !(m > 0.0)) continue
            if (high.isNaN() || m > high) {
                if (!low.isNaN() && (1.0 - low / high) * 100.0 >= minDepthPct) pivot = (low - 1.0) * 100.0
                high = m; low = Double.NaN
            } else if (low.isNaN() || m < low) low = m
        }
        return pivot
    }

    /** Pure (V5.0.9833, R289): the coin's own R (%): the wider of 3 x its median 10 s move and its deepest recovered dip plus one move, never under [floor]. */
    fun risk9832(closes: List<Double>, floor: Double): Double {
        val f = if (floor.isFinite() && floor > 0.0) floor else 0.0
        val swing = medianSwing9452(closes) ?: return if (f > 0.0) f else R_DEFAULT_PCT_9452
        val r = maxOf(SWING_K_9452 * swing, recoveredDip9832(closes) + swing, f)
        return if (r > 0.0) r else R_DEFAULT_PCT_9452
    }

    /** Pure (V5.0.9833): the room the coin's own pre-buy chart shows (its recovered dip plus one move), from minute closes; NaN under three. */
    fun seed9832(prices: List<Double>, entryPrice: Double): Double {
        if (!(entryPrice > 0.0)) return Double.NaN
        val g = prices.filter { it.isFinite() && it > 0.0 }.map { (it / entryPrice - 1.0) * 100.0 }
        val swing = medianSwing9452(g) ?: return Double.NaN
        // A one-way drift, even across three closes, contains no recovered
        // pullback. It cannot tighten the first stop before held swings exist.
        val dip = recoveredDip9832(g)
        return if (dip > 0.0) dip + swing else Double.NaN
    }

    internal data class EntryWindow(val mint: String, val entryTime: Long, val entryPrice: Double, val pool: String)

    // Seal the contiguous closed minute bars now. A delayed history backfill, a
    // forming bar or a different venue cannot change this lot's stop after entry.
    internal fun entrySeed(ts: TokenState, pos: EntryWindow): Double? {
        if (pos.mint != ts.mint || pos.mint.isBlank() || !pos.entryPrice.isFinite() || pos.entryPrice <= 0.0) return null
        val frame = MultiTimeframeCharts8521.Frame8521.M1
        val lastClosed = pos.entryTime / frame.intervalMs * frame.intervalMs - frame.intervalMs
        val prices = ArrayList<Double>(SEED_CANDLES_9832)
        var venue = pos.pool
        val room = seed9832(synchronized(ts.history) { ts.history.filter { it.ts < pos.entryTime }
            .takeLast(SEED_CANDLES_9832 + 1) }.let { bars ->
                for (bar in bars.asReversed()) {
                    if (bar.ts > lastClosed) continue
                    if (bar.ts != lastClosed - prices.size * frame.intervalMs ||
                        !MultiTimeframeCharts8521.valid8521(bar, frame, pos.entryTime) ||
                        CandleCoverage8284.qualityOf8284(bar).rank < CandleCoverage8284.Quality8284.TRADE_AGGREGATED.rank) break
                    val pool = CandleCoverage8284.tagOf8284(bar)?.pool.orEmpty()
                    if (venue.isNotBlank() && pool.isNotBlank() && pool != venue) break
                    if (venue.isBlank()) venue = pool
                    prices.add(bar.priceUsd)
                    if (prices.size == SEED_CANDLES_9832) break
                }
                prices.asReversed()
            }, pos.entryPrice)
        return room.takeIf { it.isFinite() && it > 0.0 }
    }

    /**
     * V5.0.9892 (R922) — this lot's stop seed, frozen at its entry: the seal's own seed for this lot in its own mode, PAPER as well
     * as LIVE (9885 read only a LIVE seal, so a paper lot started with no pre-buy room, against 5.0.9793, where every lot's R
     * was never narrower than its own pre-buy minute chart). A lot whose seal carried no seed (no chart at the seal) reads the
     * same sealed window from the coin's own closed pre-entry bars ([entrySeed]) once, at its first close.
     */
    internal fun frozenSeed(snap: EntryStrategySnapshot6450.Snapshot?, mint: String, positionId: String, paper: Boolean): Double? =
        snap?.takeIf { positionId.isNotBlank() && it.positionId == positionId && it.mint == mint &&
            it.mode8090.equals(if (paper) "PAPER" else "LIVE", true) }?.entryStopSeedPct?.takeIf { it.isFinite() && it > 0.0 }

    internal fun lotSeed9892(sealed: Double?, fromChart: () -> Double?): Double =
        (sealed ?: try { fromChart() } catch (_: Throwable) { null })?.takeIf { it.isFinite() && it > 0.0 } ?: Double.NaN

    // A move smaller than this exact lot's paid entry charges cannot measure its
    // risk. Keep the existing unmeasured fallback until real closes arrive, then
    // respect both the close-based R and the cost already incurred. No timer.
    internal fun pricedRisk(own: Double, paidPct: Double, closeCount: Int): Double {
        if (!paidPct.isFinite() || paidPct <= 0.0 || own >= paidPct) return own
        return if (closeCount < MIN_CLOSES_9452) R_DEFAULT_PCT_9452 else paidPct
    }

    /** Pure (V5.0.9833): the trail line (gross %): the higher of the coin's own last swing low and its peak less R. */
    private fun trailLine9832(peak: Double, r: Double, pivot: Double): Double =
        maxOf(((1.0 + peak / 100.0) * (1.0 - r / 100.0) - 1.0) * 100.0, if (pivot.isFinite()) pivot else Double.NEGATIVE_INFINITY)

    /** Pure (V5.0.9974, R512): the coin's own trail line (gross %) at peak gross [peak] and its own R [r], once it has shown +R; null before. */
    fun coinTrail9974(peak: Double, r: Double): Double? =
        if (peak.isFinite() && r.isFinite() && r > 0.0 && peak >= r) trailLine9832(peak, r, Double.NaN) else null

    /** V5.0.9974 (R512) — [ts]'s open position's own trail line from this exit's live state (its peak and its own R); LifecycleHold8065 reads it. */
    fun ownTrail9974(ts: TokenState): Double? {
        val st = states[key(ts)] ?: return null
        return synchronized(st) { coinTrail9974(st.peak, st.r) }
    }

    /**
     * V5.0.9981 (R514) — [ts]'s open lot's own stop line (gross %, minus its armed R) from this exit's state; null when this exit holds
     * no state for the lot. SellOptimizationAI's live stop reads it, so a live coin has one stop line, its own.
     */
    fun ownStop9981(ts: TokenState): Double? {
        val st = states[key(ts)] ?: return null
        return synchronized(st) { st.r.takeIf { it.isFinite() && it > 0.0 }?.let { -it } }
    }

    /** V5.0.9983 (R515) — [ts]'s open lot's own take level (gross %): its early lock at its own R and round trip ([lockLevel9915]); null with no state. */
    fun ownTake9983(ts: TokenState, nowMs: Long): Double? {
        val st = states[key(ts)] ?: return null
        val r = synchronized(st) { st.r }
        val cost = try { GreenFloor8363.costPct8363(ts, nowMs) } catch (_: Throwable) { Double.NaN }
        return lockLevel9915(r, cost).takeIf { it.isFinite() }
    }

    // Preserve the line separately from the observed loss, even on fractional swings.
    private fun lossReason9751(r: Double, g: Double): String {
        val line = if (r == r.toInt().toDouble()) r.toInt().toString() else r.toString()
        return "${PREFIX_9452}${KIND_STOP_9452}_R${line}_${g.toInt()}PCT"
    }

    // Keep integral reason tokens unchanged. A 0.8% risk must not be reported
    // as R0 or confused with a zero threshold in the trade journal.
    private fun riskLabel(r: Double): String =
        java.math.BigDecimal.valueOf(r).stripTrailingZeros().toPlainString()

    /**
     * Pure (V5.0.9833, R289): the exit due at gross [g] with peak gross [peak], the coin's own risk [r], its last swing low [pivot]
     * (NaN for none) and whether the half was [taken]: (reason, fraction of the current holding) or null. No fixed level.
     */
    fun decide9832(g: Double, peak: Double, r: Double, pivot: Double, taken: Boolean,
                   level: Double = lockLevel9915(r, 0.0), floor: Double = Double.NaN, part: Double = TAKE_FRAC_9452): Pair<String, Double>? {
        if (!g.isFinite() || !r.isFinite() || r <= 0.0) return null
        val pk = if (peak.isFinite()) maxOf(peak, g) else g
        lockFloorExit9915(g, pk, r, level, floor, taken)?.let { return it }
        if (pk < r) return if (g <= -r) lossReason9751(r, g) to 1.0 else lockPartExit9915(g, r, level, part, taken)
        if (g <= trailLine9832(pk, r, pivot)) return "${PREFIX_9452}${KIND_TRAIL_9452}_R${riskLabel(r)}_${pk.toInt()}PK_${g.toInt()}PCT" to 1.0
        return lockPartExit9915(g, r, level, part, taken)
    }

    /**
     * V5.0.9915 §R504_EARLY_GAINS_ARE_LOCKED_ON_THE_COINS_OWN_NUMBERS (amends R229, R289, R100) — owner, 31 Dec 05:32
     * (Brisbane): "shouldn't the idea be to minimum lock 10-20% gains on early trades while it learns? or trigger the minimum
     * give back?", then "Build the lock"; 05:57: "you don't treat a 2k market cap fresh launch like you treat a coin at 2
     * million". 5.0.9902 live: UXK6kw (SHITCOIN) held +13.8 % for 6 minutes (peak +15.8 %), fell to -0.9 % in about 11 s and
     * sold at -2.1 % on the break-even floor: on a doctrine lane this exit sold only the loss side, the doctrine's trail arms
     * at +25 %, and nothing stood between. Every lane now banks a part once the coin clears its round trip plus a gain set by its own
     * R mirrored inside the owner's 10-20 % band ([lockLevel9915]): a fresh launch whose own 10 s moves give an R of 10 % or more
     * (UXK6kw's stop was -15 %) banks at +10 % net, a quiet coin with an R of 5 % or less at +20 %, whose own trail at peak less
     * R already keeps most of a gain. The part is the share of its gains the coin's own pullbacks have given back
     * ([lockPart9915], 30-70 %). After it, the rest never falls under its round trip plus one of its own moves
     * ([lockFloor9915]); above that it rides its own trail (or the doctrine's) as before. Every number is re-read from the
     * coin's own closes as it trades, so the levels move with it as it grows.
     */
    fun lockLevel9915(r: Double, costPct: Double): Double {
        if (!r.isFinite() || r <= 0.0) return Double.NaN
        val c = if (costPct.isFinite() && costPct > 0.0) costPct else 0.0
        // the 2R take mirrored inside the band: the wider its own moves, the sooner it banks (a coin with R 5 % or less waits
        // for +20 %, its own trail at peak less R already keeps most of a gain; one with R 10 % or more banks at +10 %)
        return c + (LOCK_MIN_NET_9915 + LOCK_MAX_NET_9915 - TAKE_R_9452 * r).coerceIn(LOCK_MIN_NET_9915, LOCK_MAX_NET_9915)
    }

    /** Pure (R504): the share to bank — the coin's own deepest recovered pullback as a share of the net gain it locks. */
    fun lockPart9915(closes: List<Double>, level: Double, costPct: Double): Double {
        val net = level - (if (costPct.isFinite() && costPct > 0.0) costPct else 0.0)
        if (closes.size < MIN_CLOSES_9452 || !net.isFinite() || net <= 0.0) return TAKE_FRAC_9452
        return (recoveredDip9832(closes) / net).coerceIn(LOCK_PART_MIN_9915, LOCK_PART_MAX_9915)
    }

    /** Pure (R504): the rest's floor (gross %) — its round trip plus one of its own 10 s moves, so it keeps a gain. */
    fun lockFloor9915(costPct: Double, swing: Double?): Double =
        (if (costPct.isFinite() && costPct > 0.0) costPct else 0.0) +
            maxOf(if (swing != null && swing.isFinite()) swing else 0.0, LOCK_FLOOR_MIN_NET_9915)

    private fun lockPartExit9915(g: Double, r: Double, level: Double, part: Double, taken: Boolean): Pair<String, Double>? =
        if (!taken && level.isFinite() && g >= level)
            "${PREFIX_9452}${KIND_TAKE_9452}_R${riskLabel(r)}_${g.toInt()}PCT" to part.coerceIn(LOCK_PART_MIN_9915, LOCK_PART_DRAIN_MAX_9938)
        else null

    /** Pure (R504): after the part is banked and the coin has shown its lock level, the rest sells at its floor. */
    private fun lockFloorExit9915(g: Double, peak: Double, r: Double, level: Double, floor: Double, taken: Boolean): Pair<String, Double>? =
        if (taken && level.isFinite() && floor.isFinite() && peak >= level && g <= floor)
            "${PREFIX_9452}${KIND_LOCK_FLOOR_9915}_R${riskLabel(r)}_${peak.toInt()}PK_${g.toInt()}PCT" to 1.0
        else null

    /** Pure (R504): a doctrine lane — its loss side, then the early lock below the doctrine's own trail. */
    fun decideDoctrine9915(g: Double, peak: Double, r: Double, taken: Boolean, level: Double, floor: Double, part: Double): Pair<String, Double>? {
        decideLoss9456(g, r)?.let { return it }
        if (!g.isFinite() || !r.isFinite() || r <= 0.0) return null
        val pk = if (peak.isFinite()) maxOf(peak, g) else g
        return lockFloorExit9915(g, pk, r, level, floor, taken) ?: lockPartExit9915(g, r, level, part, taken)
    }

    private const val LOCK_MIN_NET_9915 = 10.0
    private const val LOCK_MAX_NET_9915 = 20.0
    private const val LOCK_PART_MIN_9915 = 0.3
    private const val LOCK_PART_MAX_9915 = 0.7
    private const val LOCK_FLOOR_MIN_NET_9915 = 0.5
    /** V5.0.9938 (R508) — a coin one wallet could drain banks up to this share at its lock (the rest rides). */
    private const val LOCK_PART_DRAIN_MAX_9938 = 0.9

    /** Pure (V5.0.9938, R508): the lock's part on a coin whose largest wallet could take [drainShare] of its venue's SOL. */
    fun drainPart9938(ownPart: Double, drainShare: Double): Double =
        if (drainShare.isFinite() && drainShare > ownPart) drainShare.coerceAtMost(LOCK_PART_DRAIN_MAX_9938) else ownPart
    private val locksBanked9915 = AtomicLong(0)
    private val locksFloored9915 = AtomicLong(0)

    /** Pure: has the half been sold, read from the position's chain-confirmed sold share (Position.partialSoldPct, 0-100)? */
    /** Pure (V5.0.9456): the loss side alone — the whole holding at gross <= -R, nothing else. */
    fun decideLoss9456(g: Double, r: Double): Pair<String, Double>? =
        if (g.isFinite() && r.isFinite() && r > 0.0 && g <= -r) lossReason9751(r, g) to 1.0 else null

    /** Pure (V5.0.9456): an exit the runner doctrine sells with — its ladder rungs and its trails (doctrine, hunter, launch). */
    fun doctrineExit9456(reason: String): Boolean = reason.startsWith("SPIKE_CAPTURE_7943_T") ||
        (try { RunnerDoctrine8584.ownExit8630(reason) } catch (_: Throwable) { false })

    /** Pure (V5.0.9456): owning is running — a mark here inside [RUNNING_MS_9456]. */
    fun running9456(lastMarkMs: Long?, nowMs: Long, windowMs: Long = RUNNING_MS_9456): Boolean =
        lastMarkMs != null && nowMs - lastMarkMs in 0L..maxOf(windowMs, RUNNING_MS_9456)   // V5.0.9587 — the coin's own cadence, never under 15 s

    /** V5.0.9456 — does the runner doctrine own this position's green side (its entry lane rides the doctrine)? */
    // ── V5.0.9462 §THE_STOP_AND_THE_TAKE_START_AT_THE_DESIGN_AND_FOLLOW_THEIR_OWN_REGRET — owner, 13 Dec 00:33: "built from a
    // first trade mindset and then self improve from there"; 11 Dec: "the -15% stop must be token-aware". The 00:46 report
    // (5.0.9460): this exit's 15 closes are all HARD_STOP, every one named R8 (-9, -9, -12 % realised) seconds to minutes after
    // the buy; today 6 closes, 6 losses. R's floor was 8 %: a fresh curve coin's quiet 10 s closes read a small swing, and an
    // 8 % stop sits inside one sell's impact on a thin curve. Every piece of opportunity evidence the entries rest on was graded
    // with a 15 % stop (the tape's first closes +10-11 % a trade on 12 of 12 days, the launch edge, the hunter's picks; R104).
    // On a runner-doctrine lane the stop now starts at that 15 % (the coin's own swing widens it to 25 %), and on every lane
    // the stop distance and the +2R take follow the regret book (until V5.0.9726; ExitRegret7752: what the coin did after each of this exit's
    // own stops and takes, per lane): stops the hold beat get room, takes the price ran past sell later. Pure. ──
    /** Historical comparison only (R257). Kept for replay of the former neighbour widening. */
    fun room9794(own: Double, roomPct: Double): Double = if (roomPct.isFinite() && roomPct > own) roomPct else own
    private val exitsWithFlow9726 = AtomicLong(0)
    private val exitsBlind9726 = AtomicLong(0)

    /** V5.0.9726 — what the coin's own buyers and sellers were doing when this exit sold it. Recorded, so a hold that follows them can be judged on each coin. */
    internal fun ownFlow9726(v: com.lifecyclebot.engine.market.BuyerFlow8666.View?): String =
        if (v == null) "flow60s=NONE" else "flow60s{netSol=${"%.3f".format(java.util.Locale.US, v.netSol60s)} buyShare=${v.buySharePct.toInt()}% " +
            "buyers=${v.distinctBuyers60s} new15s=${v.newBuyers15s} txPerMin=${v.txPerMin.toInt()}}"

    fun ladderRides9456(ts: TokenState): Boolean =
        try { RunnerDoctrine8584.rides8584(RunnerDoctrine8584.entryLane8630(ts)) } catch (_: Throwable) { false }

    fun halfTaken9452(soldPct: Double): Boolean = soldPct.isFinite() && soldPct >= TAKE_FRAC_9452 * 100.0 / 2.0

    fun ownReason9452(reason: String): Boolean = reason.startsWith(PREFIX_9452)

    /** Pure: an exit this one never holds (its own, the lifecycle hold's, integrity / money safety / manual / rotation). */
    fun passes9452(reason: String): Boolean {
        val r = reason.uppercase()
        if (ownReason9452(r) || r.startsWith("LIFECYCLE_")) return true
        if (r.startsWith(com.lifecyclebot.engine.truth.DistributionExit9835.PREFIX_9835)) return true   // V5.0.9835 (R291) — structural
        if (r.startsWith(com.lifecyclebot.engine.truth.FuelFade9844.PREFIX_9844)) return true   // V5.0.9844 (R305) — structural
        // R10's live trail (RunnerHunter9230.TRAIL_REASON_9230) is an ordinary exit here: this exit replaces it.
        if (try { RunnerDoctrine8584.ownExit8630(reason) } catch (_: Throwable) { false }) return false
        // Money safety: a catastrophe-tier stop is a backstop behind this exit's own stop, never held.
        if (r.contains("CATASTROPH")) return true
        return try { LifecycleHold8065.passes8065(reason) } catch (_: Throwable) { true }
    }

    /**
     * V5.0.9786 §A_PRICE_PAUSE_HANDS_THE_COIN_TO_NO_CLOCK (R249, amends R100's "owns a position only while its own mark loop
     * runs") — owner, 28 Dec: "Build 9785" (approved as 5.0.9786). 2egvfkeD (SHITCOIN, 5.0.9781 journal, 28 Dec 08:49 phone
     * time): peak +17.0 % at 308 s; its prices stopped arriving from 363 s to 402 s, this exit's mark loop stopped running, and
     * at 378 s the DexScreener-down fallback (BotService.runFallbackSafetyExit) sold it on FALLBACK_SHITCOIN_TIME_EXIT at -7.6 %
     * net, deciding on a mark 27 s old. At that age a ShitCoin TIME_EXIT has only two sources: the AI exit suggestion
     * (SentienceHooks.shouldExit) or the hold-bucket gate, which sells on the average of past closes at the same hold time
     * (OutcomeGates.earlyExitByHoldBucket). The coin then ran +245 % in the hour after the sale. Moonshot's TIMEOUT and
     * FLAT_EXIT are the same kind of exit. A pause now keeps the coin here for these exits; stops, floors, rug checks, the
     * crash stop and every other ordinary exit release exactly as before.
     */
    private val TIME_EXITS_9786 = listOf("TIME_EXIT", "TIMEOUT", "FLAT_EXIT")
    private val pausedHeld9786 = AtomicLong(0)

    /** Pure: an exit sold on the clock, an AI suggestion or past trades' average, not on the coin's own price. */
    fun timeExit9786(reason: String): Boolean { val r = reason.uppercase(); return TIME_EXITS_9786.any { r.contains(it) } }

    private fun pausedHolds9786(ts: TokenState, reason: String): Boolean {
        if (!timeExit9786(reason) || !owns9452(ts)) return false
        pausedHeld9786.incrementAndGet()
        try { PipelineHealthCollector.labelInc("COINEXIT_PAUSE_HELD_TIME_EXIT_9786") } catch (_: Throwable) {}
        return true
    }

    /**
     * V5.0.9809 (R270) — the doctrine ladder's rungs and trails sell the green side of a runner lane; while the coin's own buyers
     * are arriving and it holds its own higher low (RunnerHold9807) they wait, like the floor and the trail. Loss side never.
     */
    internal fun wholeTrail9880(reason: String): Boolean =
        reason.equals(RunnerDoctrine8584.TRAIL_REASON_8630, true) ||
            reason.equals(com.lifecyclebot.engine.truth.RunnerHunter9230.TRAIL_REASON_9230, true)

    /**
     * V5.0.9892 (R921) — the position's return the hold reads: this lot's verified net on cost when its fresh held quote gives
     * one (9880: a known entry fee that eats the gain releases it), otherwise the coin's own price on its entry, as 5.0.9809
     * read it. 9880 returned "sell" whenever no verified quote was in hand, so a paper position (no held quote) and a live one
     * between quotes were never held while their own buyers arrived.
     */
    internal fun holdReturn9892(verifiedNet: Double?, entryFeePct: Double, lastPrice: Double, entryPrice: Double): Double {
        if (verifiedNet != null) return if (LiveProfitLock9499.aboveEntry9880(verifiedNet, entryFeePct)) verifiedNet else Double.NaN
        if (!(entryPrice > 0.0) || !lastPrice.isFinite() || lastPrice <= 0.0) return Double.NaN
        return (lastPrice / entryPrice - 1.0) * 100.0
    }

    private fun runnerHolds9809(ts: TokenState): Boolean {
        val pos = ts.position
        val now = System.currentTimeMillis()
        val p = try { com.lifecyclebot.engine.truth.PositionDisplayTruth8078.recheckLock9499(ts, now) }
            catch (_: Throwable) { null }?.takeIf {
                it.comparisonKey.startsWith("${ts.mint}|${pos.positionId}|${pos.entryTime}|") &&
                    it.returnBasis == com.lifecyclebot.engine.truth.ExitReturnBasis9465.NET_SOL_ON_COST &&
                    ProfitFloorBook9499.markFresh9843(it.markAtMs, now)
            }
        val g = holdReturn9892(p?.pnlPct, p?.runnerEntryFeePct ?: Double.NaN, ts.lastPrice, pos.entryPrice)
        if (pos !== ts.position || !g.isFinite()) return false
        return com.lifecyclebot.engine.truth.RunnerHold9807.holds(ts.mint, pos.positionId, g, now) &&
            pos === ts.position
    }

    /**
     * V5.0.9831 §LIVE_SELLS_WITH_PAPERS_PROFIT_EXITS (R288, amends R100) — owner, 29 Dec 2026 02:29: "the sliding profit locks only
     * run in paper. alot of it only runs in paper theres still hundreds of features tools setups tactics cheat sheets that are
     * already built and function but sit dormant". Paper banks its winners with the 500 ms monitor's profit exits (the sliding
     * peak lock RAPID_PEAK_LOCK_BREACH_4301, the peak capture trail and giveback cut, the take-profit and moonbag slices, the spike
     * rungs, the green floor); on a live coin this exit held every one of them. Now, while the coin is green on its own mark, a
     * profit-side exit (RunnerExitContract8136 tiers: continuation floor, capital recovery, profit lock, milestone, moonbag)
     * sells a live coin exactly as it sells a paper one. The loss side stays this exit's: other stops, time exits and ordinary
     * exits are still held.
     */
    private val greenPassed9829 = AtomicLong(0)
    private val GREEN_TIERS_9829 = setOf(RunnerExitContract8136.Tier8136.RUNNER_CONTINUATION, RunnerExitContract8136.Tier8136.CAPITAL_RECOVERY,
        RunnerExitContract8136.Tier8136.PROFIT_LOCK, RunnerExitContract8136.Tier8136.RUNNER_MILESTONE, RunnerExitContract8136.Tier8136.MOONBAG)

    /** Pure (V5.0.9831): a profit-side exit at gross [grossPct] passes this exit as it does on paper. */
    fun greenPass9829(reason: String, grossPct: Double): Boolean {
        if (!grossPct.isFinite() || grossPct <= 0.0) return false
        val tier = try { RunnerExitContract8136.tierOf8136(reason) } catch (_: Throwable) { return false }
        return tier in GREEN_TIERS_9829
    }

    private fun greenPasses9829(ts: TokenState, reason: String): Boolean {
        val e = ts.position.entryPrice
        val px = ts.lastPrice
        if (!(e > 0.0) || !(px > 0.0) || !greenPass9829(reason, (px / e - 1.0) * 100.0)) return false
        greenPassed9829.incrementAndGet()
        try { PipelineHealthCollector.labelInc("COINEXIT_GREEN_PASSED_9829") } catch (_: Throwable) {}
        return true
    }

    // ── ownership ──

    private fun key(ts: TokenState) = ts.position.let { "${ts.mint}|${it.positionId}|${it.entryTime}|${it.entryPrice.toBits()}" }

    /** Does this exit own [ts]'s open live position AND run its exit (V5.0.9456: a mark here in the last 15 s)? */
    private fun ownsRunning9456(ts: TokenState): Boolean {
        if (!owns9452(ts)) return false
        val st9587 = states[key(ts)]
        val now9587 = System.currentTimeMillis()
        if (running9456(st9587?.seenAt, now9587, st9587?.windowMs9587 ?: RUNNING_MS_9456)) {
            if (!running9456(st9587?.seenAt, now9587)) ownCadenceKept9587.incrementAndGet()   // past 15 s, inside its own cadence
            return true
        }
        notRunning9456.incrementAndGet()
        try { PipelineHealthCollector.labelInc("COINEXIT_NOT_RUNNING_RELEASED_9456") } catch (_: Throwable) {}
        return false
    }

    /**
     * Does this exit own [ts]'s open LIVE meme position?
     * V5.0.9831 §PAPER_KEEPS_ITS_OWN_EXITS (R279 amended, reverses 9820) — owner, 29 Dec 2026 02:29: "the sliding profit locks only
     * run in paper. alot of it only runs in paper theres still hundreds of features tools setups tactics cheat sheets that are
     * already built and function but sit dormant". 9820 made this exit own paper too, which held paper's sliding profit lock
     * (RAPID_PEAK_LOCK_BREACH_4301 on FluidLearningAI.fluidProfitFloor), the peak capture trail, the give-back lock, the moonbag
     * take-profit slices and the other exits paper banked its winners with. A paper position is again sold by those exits.
     */
    private fun owns9452(ts: TokenState): Boolean {
        val pos = ts.position
        if (!pos.isOpen || pos.isPaperPosition || pos.entryTime <= 0L || !(pos.entryPrice > 0.0)) return false
        if (try { com.lifecyclebot.engine.guard.BaseQuoteMintGuard.isBlockedMint(ts.mint) } catch (_: Throwable) { false }) return false
        return !(try { LifecycleHold8065.holding8065(ts) } catch (_: Throwable) { false })
    }

    // ── the sell doors ──

    // The foreground executor and the risk clock dispatch the same scheduler latch.
    private fun schedulerStop(reason: String): Boolean =
        reason == "PROTECTIVE_EXIT_STOP_LOSS_6450_RISKCLOCK" || reason == "PROTECTIVE_EXIT_STOP_LOSS_6450"

    /** This is a handoff to an already fired scheduler stop, not a new stop scorer. */
    internal fun matchingStopLatch(reason: String, positionId: String, entryMs: Long, nowMs: Long,
                                   latch: ProtectiveExitScheduler6450.Latch?): Boolean {
        if (!schedulerStop(reason) || positionId.isBlank() || entryMs <= 0L || latch == null) return false
        val threshold = latch.thresholdPrice8521 ?: return false
        return latch.positionId == positionId && latch.kind == ProtectiveExitScheduler6450.TriggerKind.STOP_LOSS &&
            latch.exitEpoch == latch.triggerTimestamp && latch.triggerTimestamp in entryMs..nowMs &&
            latch.quoteAge in 0L..60_000L && latch.triggerPrice.isFinite() && latch.triggerPrice > 0.0 &&
            threshold.isFinite() && threshold > 0.0
    }

    private fun hasOwnedProtectiveStop(ts: TokenState, reason: String): Boolean {
        if (!schedulerStop(reason)) return false
        val pos = ts.position
        if (!pos.isOpen || pos.isPaperPosition || pos.positionId.isBlank()) return false
        val canonical = CanonicalPositionAuthority6441.getPosition(pos.positionId) ?: return false
        if (canonical.positionId != pos.positionId || canonical.mint != ts.mint || !canonical.mode.equals("LIVE", true) ||
            canonical.remainingQtyRaw.signum() <= 0 ||
            canonical.lifecycle !in setOf(CanonicalPositionAuthority6441.Lifecycle.OPEN,
                CanonicalPositionAuthority6441.Lifecycle.PARTIALLY_CLOSED)) return false
        return pos === ts.position && matchingStopLatch(reason, pos.positionId, pos.entryTime, System.currentTimeMillis(),
            ProtectiveExitScheduler6450.latch(pos.positionId))
    }

    /**
     * V5.0.9773 §ONE_STOP_LINE — a stop this exit owns: its own (COINEXIT_9452_*), or the scheduler's latched stop it takes as its
     * own ([hasOwnedProtectiveStop]). The sell doors hold neither behind another exit's hold. FT (3iJ4r3, 28 Dec 04:58): the latched
     * stop this exit handed on at 922003 was then held five times by the launch window (LaunchWindow8379, loss hold to -35 %) until
     * this exit's own -15 % line and the catastrophe tick sold it 15.2 s later, at -21.4 % net.
     */
    fun stopOwned9773(ts: TokenState, reason: String): Boolean = ownReason9452(reason) || hasOwnedProtectiveStop(ts, reason)

    /** Executor.requestSellCore7948 / doSell: non-null when [reason] is held because this exit owns the position. */
    fun defer9452(ts: TokenState, reason: String): String? {
        if (ownLineHolds9887(ts, reason)) return "COINEXIT_OWN_LINE_9887"   // V5.0.9888 (R501) — above the coin's own line, a trail waits
        if (passes9452(reason)) return null
        // V5.0.9786 (R249, amends R100) — a pause in the coin's prices hands it to no clock: a sub-trader's time exit is held
        // while this exit owns the coin, running or not (pausedHolds9786).
        if (!ownsRunning9456(ts) && !pausedHolds9786(ts, reason)) return null
        // Retain lifecycle, executable quote, exact-lot and CloseLease checks in Executor.
        if (hasOwnedProtectiveStop(ts, reason)) return null
        // A whole doctrine trail was classified as an ordinary profit lock before
        // its own continuation check. Never put a bank, spike slice or stop here.
        if (wholeTrail9880(reason) && ladderRides9456(ts))
            return if (runnerHolds9809(ts)) "COINEXIT_RUNNER_HOLD_9809" else null
        if (greenPasses9829(ts, reason)) return null   // V5.0.9831 (R288) — paper's profit exits sell a green live coin too
        if (doctrineExit9456(reason) && ladderRides9456(ts))   // V5.0.9456 — the doctrine sells the green side
            return if (runnerHolds9809(ts)) "COINEXIT_RUNNER_HOLD_9809" else null   // V5.0.9809 (R270) — unless its buyers still arrive
        held.incrementAndGet()
        try { PipelineHealthCollector.labelInc("COINEXIT_HELD_9452") } catch (_: Throwable) {}
        return "COINEXIT_OWNS_9452"
    }

    /** Executor.requestPartialSell: an ordinary slice (spike tier, ladder, lock) is not sold from a position this exit owns. */
    fun partialHeld9452(ts: TokenState, reason: String): Boolean {
        if (passes9452(reason) || !ownsRunning9456(ts)) return false
        if (greenPasses9829(ts, reason)) return false   // V5.0.9831 (R288)
        if (doctrineExit9456(reason) && ladderRides9456(ts)) return runnerHolds9809(ts)   // V5.0.9456 rungs sell; 9809 (R270) not while buyers arrive
        partialsHeld.incrementAndGet()
        return true
    }

    /**
     * V5.0.9888 §R501_PROFIT_TRAILS_SELL_AT_THE_COINS_OWN_LINE — owner, 29 Dec 2026 02:23: "they need to move fluidly with each coin"
     * (the stop, the trail and the ladder); 30 Dec 14:05: "yes" to landing this change. 9833 set this exit's own trail from the
     * coin's moves, but on a green live coin other trails still sold first at their own widths: the live profit floor at a fixed
     * share of the peak gain (GreenFloor8363.floor8370: 65 % kept at +74 % and +97 %) and the rapid trail at its lane's learned
     * width (FluidLearningAI). Gd4z3p, 29 Dec 4:39 AM, the first live trade: peak +108 %, the floor's sale was sent at +72 s and
     * landed as RAPID_TRAILING_STOP at +56 %, and the coin went on to +475 % over the buy. CBXQ4kVP, 4wDAvK and 7zkB5M
     * (protected_winners_9805.json) were sold the same way and ran on. A full sale by one of those trails now waits while the
     * coin is above its own line: its peak less its own R, or its own last swing low, whichever is higher ([trailLine9832]).
     * Below the line they sell as before. A coin with fewer than three of its own 10 s closes, or no fresh mark, is unchanged.
     * The doctrine trails (wholeTrail9880) keep their own continuation check.
     */
    fun ownLineHolds9887(reason: String, g: Double, peak: Double, r: Double, pivot: Double, closes: Int): Boolean {
        if (closes < MIN_CLOSES_9887 || !g.isFinite() || g <= 0.0 || !r.isFinite() || r <= 0.0) return false
        if (!outsideTrail9887(reason)) return false
        val pk = if (peak.isFinite()) maxOf(peak, g) else g
        return g > trailLine9832(pk, r, pivot)
    }

    /** Pure: a full-sale trail or floor of another layer (not this exit's own decisions, not a structural exit). */
    fun outsideTrail9887(reason: String): Boolean {
        val u = reason.uppercase()
        if (u.startsWith(com.lifecyclebot.engine.truth.DistributionExit9835.PREFIX_9835) || u.startsWith(com.lifecyclebot.engine.truth.FuelFade9844.PREFIX_9844)) return false
        if (wholeTrail9880(reason)) return false
        if (u.startsWith(PREFIX_9452)) return u.removePrefix(PREFIX_9452).startsWith("PROFIT_LOCK_GREEN_FLOOR")
        return TRAILS_9887.any { u.contains(it) }
    }

    private const val MIN_CLOSES_9887 = 3
    private val TRAILS_9887 = listOf("TRAILING", "PEAK_LOCK", "PEAK_CAPTURE", "GIVE_BACK", "GIVEBACK", "PROFIT_LOCK_GREEN_FLOOR", "PROFIT_FLOOR")
    private val ownLineHeld9887 = AtomicLong(0)

    private fun ownLineHolds9887(ts: TokenState, reason: String): Boolean {
        // only on the coin's own fresh marks: a paused coin's last price never holds a sale
        if (!outsideTrail9887(reason) || !ownsRunning9456(ts)) return false
        val st = states[key(ts)] ?: return false
        return try {
            val closes = st.closes.toList()
            val swing = medianSwing9452(closes) ?: 0.0
            val hold = ownLineHolds9887(reason, st.lastGross, st.peak, st.r, pivotLow9832(closes, SWING_K_9452 * swing), closes.size)
            if (hold) {
                ownLineHeld9887.incrementAndGet()
                try { PipelineHealthCollector.labelInc("COINEXIT_OWN_LINE_HOLDS_9887") } catch (_: Throwable) {}
            }
            hold
        } catch (_: Throwable) { false }
    }

    // ── its own exits (SpikeCapture7943.rapidMark, every open position, ~500 ms) ──

    /** Returns true when this exit owns [ts] (the caller then offers no scalp exits for it). */
    fun onMark9452(ts: TokenState, listedPx: Double?, nowMs: Long, sell: (TokenState, Double, String) -> Unit): Boolean {
        if (!owns9452(ts)) return false
        return mark9983(ts, listedPx, nowMs, sell, observeOnly = false)
    }

    /**
     * V5.0.9983 (R515) — a coin the lifecycle hold owns is still read here on every mark, so its own R, peak and closes stay
     * current; nothing is sold from here. 5.0.9974 (R512) read the coin's own trail line for a held curve coin, but a held coin
     * never reached this exit's marks (SpikeCapture7943 returns at the hold), so the line it read was the one from before the hold.
     */
    fun observe9983(ts: TokenState, listedPx: Double?, nowMs: Long) {
        val pos = ts.position
        if (!pos.isOpen || pos.isPaperPosition || pos.entryTime <= 0L || !(pos.entryPrice > 0.0)) return
        if (try { com.lifecyclebot.engine.guard.BaseQuoteMintGuard.isBlockedMint(ts.mint) } catch (_: Throwable) { false }) return
        if (!(try { LifecycleHold8065.holding8065(ts) } catch (_: Throwable) { false })) return
        mark9983(ts, listedPx, nowMs, { _, _, _ -> }, observeOnly = true)
    }

    private fun mark9983(ts: TokenState, listedPx: Double?, nowMs: Long, sell: (TokenState, Double, String) -> Unit,
                         observeOnly: Boolean): Boolean {
        if (!observeOnly) try { com.lifecyclebot.engine.truth.StageTrail9806.hold(ts.mint, nowMs) } catch (_: Throwable) {}   // V5.0.9806 (R267)
        val pos = ts.position
        // Poll time cannot renew authority, form bars or ratchet a peak. No fallback
        // history price may borrow a clock from a different observation.
        // V5.0.9727 (P0-05) — with the listed price past its freshness limit this stop read nothing (22 Dec: 5,154 polls blind,
        // 4,047 read) while the coin's own curve or pool had been read seconds before. That read, at its own time, serves then.
        val listedAt = ts.lastPriceUpdate
        val listed = listedPx?.takeIf { observed9489(it, ts.lastPrice, listedAt, pos.entryTime, nowMs) }
        // A quiet socket can sustain the existing fallback, but cannot override a fresh listed observation.
        val venue9727 = if (listedAt >= nowMs) null else try {
            com.lifecyclebot.engine.truth.HeldHotMarkAuthority7419.venueSpot9727(
                ts.mint, nowMs, replaceListedPool = if (listed != null) ts.lastPricePoolAddr else null)
        } catch (_: Throwable) { null }
        val mark = exitMark9880(listed, ts.lastPrice, listedAt, venue9727, pos.entryTime, nowMs)
        if (mark == null || listedAt != ts.lastPriceUpdate || (listed != null && listed != ts.lastPrice)) {
            invalidMark9489.incrementAndGet()
            return true
        }
        val (px, at) = mark
        if (at > listedAt) venueMarks9727.incrementAndGet()
        val g = (px / pos.entryPrice - 1.0) * 100.0
        if (!g.isFinite()) return true
        val k = key(ts)
        if (pos !== ts.position) return true
        val st = states[k] ?: synchronized(states) {
            states[k] ?: run {
                if (states.size >= 2_000) {
                    // Do not drop an active runner's peak when another coin enters.
                    states.entries.removeIf { nowMs - it.value.seenAt > 3_600_000L }
                    if (states.size >= 2_000) states.minByOrNull { it.value.seenAt }?.let { states.remove(it.key, it.value) }
                }
                State(R_DEFAULT_PCT_9452, savedPeak9727(pos, ts.mint, g)).also {
                    // V5.0.9903 (R502) — the coin's own 10 s closes before the buy, so its R starts from its own pace
                    val pre = try { preBuyCloses9903(ts.mint, pos.entryTime) } catch (_: Throwable) { emptyList() }
                    if (pre.isNotEmpty()) { it.closes.addAll(pre.takeLast(MAX_CLOSES_9452)); preSeeded9903.incrementAndGet() }
                    states[k] = it
                }
            }
        }
        val taken = halfTaken9452(pos.partialSoldPct)
        val lane9462 = try { RunnerDoctrine8584.entryLane8630(ts) } catch (_: Throwable) { "" }
        val rides9462 = try { RunnerDoctrine8584.rides8584(lane9462) } catch (_: Throwable) { false }
        // V5.0.9726 — owner: "no average fucking testing". This stop follows this coin's own swing; what a lane's other coins did after
        // their stops (ExitRegret7752, still recorded) moves nothing here.
        val stopMult9462 = 1.0
        var pivot9832 = Double.NaN
        synchronized(st) {
            if (at < st.seenAt || (at == st.seenAt && g != st.lastGross)) return true
            if (st.seenAt > 0L && at > st.seenAt) {   // V5.0.9587 — one more gap of this coin's own marks
                st.gaps9587[st.gapN9587 % st.gaps9587.size] = at - st.seenAt
                st.gapN9587++
                st.windowMs9587 = com.lifecyclebot.engine.truth.MarkCadence9587.windowMs9587(st.gaps9587, st.gapN9587, st.gapScratch9587)
            }
            st.seenAt = at
            if (g > st.peak) st.peak = g
            val previousGross = st.lastGross
            val bar = at / BAR_MS_9452
            if (st.barStart == 0L) st.barStart = bar
            val completedBar = bar != st.barStart && st.lastGross.isFinite()
            if (completedBar) {
                st.closes.addLast(st.lastGross)
                while (st.closes.size > MAX_CLOSES_9452) st.closes.removeFirst()
                st.barStart = bar
            }
            st.lastGross = g
            // R is the coin's own until the half is banked; from then it is fixed.
            // Re-sort the closes only when a risk input changes.
            if (completedBar || st.lastStopMult != stopMult9462 || st.lastRides != rides9462) {
                if (!taken) {
                    if (!st.seedPct.isFinite()) {
                        val snap = EntryStrategySnapshot6450.cachedManagement8384(pos.positionId)
                        val sealed = frozenSeed(snap, ts.mint, pos.positionId, pos.isPaperPosition)
                        val chartOnce = !st.seedTried9892
                        st.seedTried9892 = true
                        st.seedPct = lotSeed9892(sealed) {
                            if (chartOnce) entrySeed(ts, EntryWindow(ts.mint, pos.entryTime, pos.entryPrice, ts.lastPricePoolAddr)) else null
                        }
                    }
                    if (!st.paidPct.isFinite()) {
                        val lot = CanonicalPositionAuthority6441.getPosition(pos.positionId)
                        if (lot != null && lot.mint == ts.mint && lot.mode.equals("live", true) &&
                            lot.soldCostBasisSol == 0.0 && lot.entryCostSol > 0.0 && lot.feesSol > 0.0)
                            st.paidPct = lot.feesSol / lot.entryCostSol * 100.0
                    }
                    val floor9832 = st.seedPct
                    val own = risk9832(st.closes.toList(), floor9832)   // V5.0.9833 (R289): every lane, no fixed floor or cap
                    st.targetR = keepStop9727(st.targetR, pricedRisk(own, st.paidPct, st.closes.size), g, st.lastStopMult.isNaN())
                }
                st.lastStopMult = stopMult9462
                st.lastRides = rides9462
            }
            if (!taken) st.r = activeRisk(st.r, st.targetR, previousGross, g, st.peak)
            if (!rides9462 && st.peak >= st.r) st.closes.toList().let { c -> pivot9832 = pivotLow9832(c, SWING_K_9452 * (medianSwing9452(c) ?: 0.0)) }
        }
        if (observeOnly) return true   // V5.0.9983 (R515) — a held coin's own lines are kept current; the hold decides
        val doctrine9456 = rides9462
        if (doctrine9456) doctrineMarks9456.incrementAndGet()
        // V5.0.9915 (R504) — the early lock, on the coin's own R, pullbacks, moves and round trip
        val cost9915 = try { GreenFloor8363.costPct8363(ts, nowMs) } catch (_: Throwable) { Double.NaN }
        val closes9915 = synchronized(st) { st.closes.toList() }
        val level9915 = lockLevel9915(st.r, cost9915)
        val floor9915 = lockFloor9915(cost9915, medianSwing9452(closes9915))
        // V5.0.9938 (R508) — the part held through the rise is what no one wallet could take: the lock banks the drain share
        try { com.lifecyclebot.engine.truth.DrainGuard9938.watch9938(ts.mint, pos.entryTime, nowMs) } catch (_: Throwable) {}
        val part9915 = drainPart9938(lockPart9915(closes9915, level9915, cost9915),
            try { com.lifecyclebot.engine.truth.DrainGuard9938.share9938(ts.mint, nowMs) } catch (_: Throwable) { 0.0 })
        // V5.0.9938 (R508) / V5.0.9939 (R509) — a wallet that could drain the venue sold, or liquidity left it: the share it signals, at once
        try { com.lifecyclebot.engine.truth.DrainGuard9938.check9939(ts.mint, pos.entryTime, nowMs) } catch (_: Throwable) {}
        val drain9938 = try { com.lifecyclebot.engine.truth.DrainGuard9938.pending9939(ts.mint, pos.entryTime) } catch (_: Throwable) { null }
        // The walk-forward comparison spans unrelated coins. It has no authority over this lot.
        val why = drain9938?.let { "${PREFIX_9452}${KIND_STOP_9452}_LIQ_DRAIN_9938_${it.first}" to it.second }
            ?: (if (doctrine9456) decideDoctrine9915(g, st.peak, st.r, taken, level9915, floor9915, part9915)
            else decide9832(g, st.peak, st.r, pivot9832, taken, level9915, floor9915, part9915)) ?: return true
        val (reason, frac) = why
        // V5.0.9807 (R270) — the trail waits while the coin's own buyers arrive and it holds its own higher low
        // V5.0.9915 (R504) — the lock's part and floor sell at once (was: the 2R half waited too, R289)
        if (reason.removePrefix(PREFIX_9452).startsWith(KIND_TRAIL_9452) &&
            com.lifecyclebot.engine.truth.RunnerHold9807.holds(ts.mint, pos.positionId, g, nowMs)) return true
        synchronized(st) {
            if (st.seenAt != at || pos !== ts.position || k != key(ts)) return true
            if (cooldown9489(st.lastSellMs, st.lastWasSlice, frac, nowMs)) return true
            st.lastSellMs = nowMs
            st.lastWasSlice = frac < 1.0
        }
        try { sell(ts, frac, reason); drain9938?.let { com.lifecyclebot.engine.truth.DrainGuard9938.sent9939(ts.mint, pos.entryTime, it) } } catch (_: Exception) {
            synchronized(st) { if (st.lastSellMs == nowMs && st.lastWasSlice == (frac < 1.0)) st.lastSellMs = 0L }
            try { PipelineHealthCollector.labelInc("COINEXIT_SELL_DISPATCH_FAILED_9452") } catch (_: Throwable) {}
            return true
        }
        val kind = listOf(KIND_TRAIL_9452, KIND_TAKE_9452, KIND_LOCK_FLOOR_9915, KIND_STOP_9452)
            .first { reason.removePrefix(PREFIX_9452).startsWith(it) }
        if (kind == KIND_TAKE_9452) locksBanked9915.incrementAndGet() else if (kind == KIND_LOCK_FLOOR_9915) locksFloored9915.incrementAndGet()
        exits.getOrPut(kind) { AtomicLong(0) }.incrementAndGet()
        val flow9726 = try { com.lifecyclebot.engine.market.BuyerFlow8666.read(ts.mint, nowMs) } catch (_: Throwable) { null }
        (if (flow9726 == null) exitsBlind9726 else exitsWithFlow9726).incrementAndGet()
        try {
            PipelineHealthCollector.labelInc("COINEXIT_${kind}_9452")
            ForensicLogger.lifecycle("COINEXIT_9452", "mint=${ts.mint.take(10)} sym=${ts.symbol} gross=${"%.1f".format(g)}% " +
                "peak=${"%.1f".format(st.peak)}% R=${"%.1f".format(st.r)} taken=$taken frac=$frac why=$reason ${ownFlow9726(flow9726)}")
        } catch (_: Throwable) {}
        return true
    }

    /** The pipeline report's line. */
    fun statusLine9452(): String =
        "coinExit9452{held=${held.get()} partialsHeld=${partialsHeld.get()} exits=${exits.entries.sortedBy { it.key }.joinToString(",") { "${it.key}:${it.value.get()}" }} tracked=${states.size} invalidMark9489=${invalidMark9489.get()} ownVenueMarks9727=${venueMarks9727.get()} " +
            "doctrineLossSideMarks9456=${doctrineMarks9456.get()} notRunningReleased9456=${notRunning9456.get()} greenPassed9829=${greenPassed9829.get()} ownCadenceKept9587=${ownCadenceKept9587.get()} " +
            "stop9832{basis=THIS_COIN_SWING_DIPS_PIVOT} lock9915{banked=${locksBanked9915.get()} floored=${locksFloored9915.get()} net=10-20%:30-2R} preBuySeeded9903=${preSeeded9903.get()} ownLineHeld9887=${ownLineHeld9887.get()} exits9726{withOwnFlow=${exitsWithFlow9726.get()} blind=${exitsBlind9726.get()}}} " +
            LiveProfitLock9499.report() + " " + com.lifecyclebot.engine.truth.RunnerHold9807.line9807() + " " +
            com.lifecyclebot.engine.truth.DistributionExit9835.line9835() + " " + com.lifecyclebot.engine.truth.FuelFade9844.line9844() + " " +
            com.lifecyclebot.engine.truth.DrainGuard9938.line9938()
}
