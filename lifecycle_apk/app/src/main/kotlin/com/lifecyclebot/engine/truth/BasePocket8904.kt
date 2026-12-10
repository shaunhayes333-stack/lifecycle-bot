package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.PipelineHealthCollector
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8904 §THE_BASE_IS_WHERE_IT_PAYS — owner, 21 Nov 06:05: "do it already. we were meant to have fixed the issues behind
 * those gates as well!!!", then 14:07: "do the suggested work and audit the data".
 *
 * The owner's hour reads (ResearchRows8877, 20-21 Nov, 26.6 h, one read per coin per hour, executable net after cost), by the
 * stage the coin was in when the bot decided: FRESH_LAUNCH n59 -20.8 %, DUMPING n259 -28.4 %, PEAK_EXHAUSTION n158 -14.0 %,
 * MID_ACCUMULATION n47 -5.0 %, CONTROLLED_MARKUP n65 -9.9 %, the rest n1201 -6.8 %; BASE_START n164 +4.0 %. Inside the base,
 * coins NOT minted on pump.fun with a $20k-$100k pool: 51 coins, +18.3 % mean, median +14.6 %, 68 % winners at the hour
 * (pump.fun mints in the same band: n21 -14.7 %). At four hours the base as a whole gives it back (n41 -38.3 %).
 *
 * One record for that pocket, at the hour, each coin once at its WORST meme-lane hour read (AgreementPocket8874's 8895 coin
 * record): on the same rows n49, +13.3 % +- 8.6 (gain kept to the pocket cap), positive in both halves (+6.6 / +19.9) — NOT yet
 * proven at two standard errors (lower bound -3.9 %). It is filed from every hour research row as it is written and seeded
 * from the device's own research file, so it proves (or fails) on the coins that follow. A coin in the pocket carries it as
 * market-cell evidence only once it is PROVEN (PayingCell8723.paying8723: 30+ coins, mean above zero by two standard errors),
 * with AgreementPocket8874's precedence: it answers the lane-wide priors and the aggregate forecast (a specific record, 8843);
 * hard safety, structure, sellability, the LP-lock rule, executable economics, the coin's own chart shapes and the losing
 * record of the setup it trades as all still outrank it. The record keeps the newest [WINDOW_8904] coins, so a pocket that
 * stops paying stops admitting. The pocket is the market's, not one lane's: the lane's own sizing and exits apply.
 *
 * V5.0.8910 §GRADE_IT_WITH_THE_EXITS_IT_TRADES_WITH — owner, 21 Nov: "meme and crypto trader are choked the fuck out ... we
 * are now ignoring pumpfun completely which is wrong". The record above held every coin to the hour; the lane does not: it
 * sells at its stop and, from a +10 % peak, on the doctrine line (RunnerDoctrine8584.paperStopLevel8584). Each hour row
 * carries the decision's lowest point (minPct), its held peak and its gross at the hour, so the record now files the hour the
 * lane's own exits would have had, in the order that is worst for the pocket: a row whose low reached the lane stop
 * (FieldManual7715.stopPctQuiet8830 at the row's cost) is the stop, whatever it did after; otherwise a held peak of +10 % or
 * more is sold on the doctrine line if the hour ended under it; otherwise the hour's net ([doctrineNet8910]). On the owner's
 * 20-21 Nov rows that record is n41 +17.8 % +- 5.7, lower bound +6.5 % (stop 10 %; +5.9 % at 8 %): proven, where the
 * hold record was not. The hold record is kept and printed beside it.
 * The same base, minted on pump.fun, now has its own record ([ID_PUMP_8910]), filed and graded the same way and admitting
 * on the same proof, so pump.fun coins are given the same door instead of none; on the same rows it is n26 -3.4 % +- 3.9
 * (not proven), and every pump.fun cut of those rows graded this way is under zero (all n1798 -6.1 %), so nothing about the
 * pump.fun record admits today: it admits the hour its own coins prove it.
 */
object BasePocket8904 {
    const val KIND_8904 = "BASE_POCKET"
    private const val ID_8904 = "BASE_OTHER_5K_100K"     // V5.0.8921 — was BASE_OTHER_20K_100K (floor $20k)
    private const val ID_PUMP_8910 = "BASE_PUMP_5K_100K"
    internal const val STAGE_8904 = "BASE_START"
    /**
     * V5.0.8921 §THE_BASE_PAYS_FROM_FIVE_THOUSAND — owner, 22 Nov 00:13 with the live journal: "why are we [not] repeating these
     * big wins?!" The journal's 47 decisive live sells net +0.056 SOL, and one coin made it: DQKmfaSk (SHITCOIN, 20 Nov 11:03,
     * off pump.fun, decided BASE_START, +355 % blended over three spike-capture partials, +0.164 SOL); the other 46 net -0.108.
     * On the owner's 20-21 Nov research rows (each coin once, at its worst meme-lane hour read under the lane's exits, stop
     * first), off-pump.fun BASE_START by pool: $5k-$20k n26 +29.8 % +- 7.7, lower +14.3 %, both halves positive (+25.5 / +34.0);
     * $20k-$100k n60 +26.2 % lower +16.6 %; under $5k n39 +0.9 % (DQK's own $3.9k pool sat there: that pool size is not where
     * it pays, the stage is). The floor is $5k: the $5k-$20k base pays as the $20k-$100k one does.
     */
    internal const val LIQ_LO_USD_8904 = 5_000.0
    internal const val LIQ_HI_USD_8904 = 100_000.0
    internal const val HORIZON_MS_8904 = 3_600_000L
    internal const val WINDOW_8904 = 200
    private const val REVISE_MS_8904 = 15L * 60_000L
    private const val PROOF_SE = 2.0

    private class Coin(val firstMs: Long, var worstNet: Double, var worstHold: Double)
    private val coins = LinkedHashMap<String, Coin>()   // guarded by itself; oldest first
    private val pumpCoins = LinkedHashMap<String, Coin>()   // V5.0.8910 — the same base minted on pump.fun; guarded by itself
    @Volatile private var ready = false
    @Volatile private var loading = false
    private val learned = AtomicLong(0L)
    private val served = AtomicLong(0L)
    private val economicsAnswered9328 = AtomicLong(0L)
    /** V5.0.9328 — the pocket's proven bound answered a weaker hand-built move at the economics test (LIVE decisions counted). */
    fun noteEconomicsAnswered9328(lane: String, quiet: Boolean = false) {
        if (quiet) return
        economicsAnswered9328.incrementAndGet()
        try { PipelineHealthCollector.labelInc("BASE_POCKET_ECONOMICS_9328_${lane.uppercase()}") } catch (_: Throwable) {}
    }
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "basePocket8904").apply { isDaemon = true } }

    /** Pure: is a coin minted at [mint], in [stage], with a pool of [liqUsd], in the pocket? */
    fun inPocket8904(mint: String, stage: String, liqUsd: Double): Boolean =
        com.lifecyclebot.network.HeliusSolanaScope7819.isSolanaMint7819(mint) && MarketCohort8701.origin8701(mint) == "OTHER" &&
            stage.trim().equals(STAGE_8904, ignoreCase = true) && liqUsd.isFinite() && liqUsd >= LIQ_LO_USD_8904 && liqUsd < LIQ_HI_USD_8904

    /** V5.0.8910 — Pure: which record a coin minted at [mint], in [stage], with a pool of [liqUsd] files under (OTHER / PUMP), or null. */
    private fun pocketOf8910(mint: String, stage: String, liqUsd: Double): String? =
        if (!com.lifecyclebot.network.HeliusSolanaScope7819.isSolanaMint7819(mint) || !stage.trim().equals(STAGE_8904, ignoreCase = true) ||
            !liqUsd.isFinite() || liqUsd < LIQ_LO_USD_8904 || liqUsd >= LIQ_HI_USD_8904) null else MarketCohort8701.origin8701(mint)

    /**
     * V5.0.8910 — Pure: the hour of one decision under [lane]'s own exits, the order worst for the pocket: the stop when the
     * low ([minPct], gross %) reached it; else the doctrine line when the held peak reached +10 % and the hour ([grossPct])
     * ended under it; else the hour. Less the round trip [costPct]. With no low or peak read, the hour's own net.
     */
    internal fun doctrineNet8910(lane: String, grossPct: Double, minPct: Double, heldPeakPct: Double, costPct: Double, netPct: Double,
                                 stopFill: (Double) -> Double = { Double.NaN }): Double {
        if (!grossPct.isFinite() || !minPct.isFinite() || !heldPeakPct.isFinite() || !costPct.isFinite()) return netPct
        val stop = (try { FieldManual7715.stopPctQuiet8830(lane, costPct) } catch (_: Throwable) { 10.0 }).coerceIn(3.0, 40.0)
        if (minPct <= -stop) return ForwardLabelRecipe9043.stoppedAt9139(stop, stopFill(stop)) - costPct
        if (heldPeakPct >= 10.0) return maxOf(grossPct, com.lifecyclebot.engine.RunnerDoctrine8584.paperStopLevel8584(stop, heldPeakPct)) - costPct
        return grossPct - costPct
    }

    /** V5.0.8904 — how long a coin that could base into the pocket stays on the hot watchlist (both stale demotions skip it). */
    internal const val BASE_WATCH_MS_8904 = 6L * 3_600_000L

    /** Pure: should the watchlist keep a coin minted at [mint] with a pool of [liqUsd], on it for [onWatchMs], hot? */
    fun watches8904(mint: String, liqUsd: Double, onWatchMs: Long): Boolean =
        onWatchMs in 0L until BASE_WATCH_MS_8904 && com.lifecyclebot.network.HeliusSolanaScope7819.isSolanaMint7819(mint) &&
            MarketCohort8701.origin8701(mint) == "OTHER" && liqUsd.isFinite() && liqUsd >= LIQ_LO_USD_8904 && liqUsd < LIQ_HI_USD_8904

    /** One hour read of a meme lane ([net] under the lane's exits, [hold] held to the hour); a coin's reads within [REVISE_MS_8904] of its first keep the worst. */
    private fun add(mint: String, lane: String, atMs: Long, net: Double, hold: Double = net) {
        if (!AgreementPocket8874.memeLane8895(lane) || !net.isFinite()) return
        val book = if (MarketCohort8701.origin8701(mint) == "PUMP") pumpCoins else coins
        synchronized(book) {
            val c = book[mint]
            if (c == null) {
                book[mint] = Coin(atMs, net, if (hold.isFinite()) hold else net)
                while (book.size > WINDOW_8904) book.remove(book.keys.first())
                learned.incrementAndGet()
            } else if (kotlin.math.abs(atMs - c.firstMs) < REVISE_MS_8904) {
                if (net < c.worstNet) c.worstNet = net
                if (hold.isFinite() && hold < c.worstHold) c.worstHold = hold
            }
            Unit
        }
    }

    /** V5.0.8910 — one research row as the pocket files it: the coin, the lane, when, the exits' net and the hold net. */
    internal class Row8910(val mint: String, val lane: String, val atMs: Long, val net: Double, val hold: Double)

    /** Pure: the pocket's read of one research row (ResearchRows8877.line8877), or null when the row is not one of its coins. */
    internal fun rowOf8904(o: JSONObject): Row8910? {
        if (o.optLong("horizonMs", 0L) != HORIZON_MS_8904) return null
        fun d(k: String) = if (o.isNull(k)) Double.NaN else o.optDouble(k, Double.NaN)
        val net = ResearchRows8877.rowNet8983(o)   // V5.0.8983 row reader; V5.0.8992 — an unpriced read is unknown, not filed
        val mint = ResearchAsset9085.identity(o)
        if (!net.isFinite() || pocketOf8910(mint, o.optString("stage"), d("liq")) == null) return null
        // Recovered endpoints remain in the research/authority file. They are not a
        // sustained-price witness and cannot prove the managed base-exit strategy.
        if (RunnerResearchContract9050.sampledEndpoint(o.optString("reason"), o.optString("pathKind9050"))) return null
        val lane = o.optString("lane")
        return Row8910(mint, lane, o.optLong("t", 0L), doctrineNet8910(lane, d("gross"), d("minPct"), d("heldPeakPct"), d("cost"), net), net)
    }

    /** ResearchRows8877.note8877: every hour row as it is written (cheap text test first; only base rows are parsed). */
    fun learnLine8904(line: String) {
        if (!line.contains("\"horizonMs\":$HORIZON_MS_8904") || !line.contains("\"stage\":\"$STAGE_8904\"")) return
        ensureLoaded()
        try { rowOf8904(JSONObject(line))?.let { r -> add(r.mint, r.lane, r.atMs, r.net, r.hold) } } catch (_: Throwable) {}
    }

    /** (n, sum, sum of squares, runners) of the record: each coin at its worst meme-lane hour read, gain kept to the cap. */
    internal fun record8904(): DoubleArray = recordOf8910(coins, hold = false)

    /** V5.0.8910 — a book's record: each coin at its worst read under the lane's exits ([hold] = false) or held to the hour. */
    private fun recordOf8910(book: LinkedHashMap<String, Coin>, hold: Boolean): DoubleArray = synchronized(book) {
        var n = 0.0; var sum = 0.0; var sq = 0.0; var ran = 0.0
        for (c in book.values) {
            val v = if (hold) c.worstHold else c.worstNet
            val y = PayingCell8723.outcome8723(v)
            n += 1.0; sum += y; sq += y * y; if (v >= 100.0) ran += 1.0
        }
        doubleArrayOf(n, sum, sq, ran)
    }

    /** V5.0.8947 — a book's outcomes under the lane's exits, one per coin, oldest first (as [recordOf8910] grades them). */
    private fun values8947(book: LinkedHashMap<String, Coin>): List<Double> = synchronized(book) { book.values.map { PayingCell8723.outcome8723(it.worstNet) } }

    /** V5.0.8910 — the pump.fun base's record, filed and graded the same way. */
    internal fun recordPump8910(): DoubleArray = recordOf8910(pumpCoins, hold = false)

    private fun se(r: DoubleArray): Double {
        if (r[0] < 2.0) return Double.NaN
        val m = r[1] / r[0]
        return kotlin.math.sqrt(((r[2] / r[0]) - m * m).coerceAtLeast(0.0) / r[0])
    }

    /** Pure: the record [r] as [lane]'s evidence; null unless [lane] is a meme lane and the record is proven. */
    internal fun evidenceOf8904(lane: String, r: DoubleArray, id: String = ID_8904): CandidateAdmission8136.Evidence8136? {
        if (!AgreementPocket8874.memeLane8895(lane) || !PayingCell8723.paying8723(r[0], r[1], r[2])) return null
        return CandidateAdmission8136.Evidence8136(KIND_8904, id, r[0].toInt(), r[1] / r[0], PROOF_SE * se(r), runnerRate = r[3] / r[0])
    }

    /** CandidateAdmission8136: the pocket's proven record when [ts] is in it now (same stage read and pool as the hour rows). */
    fun evidence8904(ts: TokenState, lane: String, nowMs: Long = System.currentTimeMillis()): CandidateAdmission8136.Evidence8136? = try {
        ensureLoaded()
        if (!ready) null else {
            val stage = try { com.lifecyclebot.engine.TokenMetricStageRouter.snapshot(ts).stage.name } catch (_: Throwable) { "" }
            val origin = pocketOf8910(ts.mint, stage, ts.lastLiquidityUsd)
            if (origin == null) null
            // V5.0.9222 — LIVE: an off-pump.fun pool under the buy door's line (PreTradeHardGate.offPumpThinLiq9127) is never
            // bought, so it carries no pocket evidence to be admitted and then refused (DATA_MAP section 328)
            else if (liveDoorRefuses9222(origin, ts.lastLiquidityUsd)) { doorRefused9222.incrementAndGet(); null }
            else if (ProofBar8947.tier8947(values8947(if (origin == "PUMP") pumpCoins else coins)) != ProofBar8947.FULL_8947) null   // V5.0.8947
            else (if (origin == "PUMP") evidenceOf8904(lane, recordPump8910(), ID_PUMP_8910) else evidenceOf8904(lane, record8904()))?.also {
                served.incrementAndGet()
                try { PipelineHealthCollector.labelInc("BASE_POCKET_8904_EVIDENCE_${lane.uppercase()}") } catch (_: Throwable) {}
            }
        }
    } catch (_: Throwable) { null }

    private val doorRefused9222 = java.util.concurrent.atomic.AtomicLong(0L)
    fun doorRefusedCount9222(): Long = doorRefused9222.get()

    /** Pure (V5.0.9222): would the LIVE buy door refuse this pocket coin on its pool ([origin] OTHER = off pump.fun)? */
    internal fun doorRefuses9222(origin: String, liqUsd: Double, live: Boolean): Boolean =
        live && origin == "OTHER" && com.lifecyclebot.engine.PreTradeHardGate.offPumpThinLiq9127(false, liqUsd) != null

    private fun liveDoorRefuses9222(origin: String, liqUsd: Double): Boolean =
        doorRefuses9222(origin, liqUsd, try { !com.lifecyclebot.engine.RuntimeModeAuthority.isPaper() } catch (_: Throwable) { false })

    /** Seed once from the device's research file, oldest first (streamed). */
    private fun ensureLoaded() {
        if (ready || loading) return
        synchronized(this) { if (ready || loading) return; loading = true }
        io.execute {
            try { com.lifecyclebot.engine.JobCost8813.measureBackground8817("basePocketLoad9367") {   // V5.0.9371 — takes the batch turn   // V5.0.9367 — its own thread's bytes and wall (JobCost8813)
                // V5.0.8990 — the shipped rows first, then the device's own (the window keeps the newest coins)
                ResearchRows8877.forEachSeedLine8990 { l ->
                    if (l.contains("\"stage\":\"$STAGE_8904\"") && l.contains("\"horizonMs\":$HORIZON_MS_8904"))
                        try { rowOf8904(JSONObject(l))?.let { r -> add(r.mint, r.lane, r.atMs, r.net, r.hold) } } catch (_: Throwable) {}
                }
                ResearchRows8877.file8877()?.takeIf { it.exists() }?.useLines { lines ->
                    lines.forEach { l ->
                        if (l.contains("\"stage\":\"$STAGE_8904\"") && l.contains("\"horizonMs\":$HORIZON_MS_8904"))
                            try { rowOf8904(JSONObject(l))?.let { r -> add(r.mint, r.lane, r.atMs, r.net, r.hold) } } catch (_: Throwable) {}
                    }
                }
            }; ready = true } catch (_: com.lifecyclebot.engine.JobCost8813.BatchDeferred9043) {   // V5.0.9371 — deferred: asked again on the next read
            } catch (_: Throwable) { ready = true; try { PipelineHealthCollector.labelInc("BASE_POCKET_8904_LOAD_FAILED") } catch (_: Throwable) {} }
            finally { loading = false }
        }
    }

    /** Brief: the record, whether it is proven, and how often it served as evidence. */
    fun statusLine8904(): String {
        fun rec(r: DoubleArray) = if (r[0] < 1.0) "n0" else "n${r[0].toInt()}/${"%+.1f".format(r[1] / r[0])}%±${"%.1f".format(se(r))}" +
            "/lower${"%+.1f".format(r[1] / r[0] - PROOF_SE * se(r))}%/run${(100.0 * r[3] / r[0]).toInt()}%"
        fun tag(r: DoubleArray) = if (PayingCell8723.paying8723(r[0], r[1], r[2])) "PROVEN" else "UNPROVEN"
        val r = record8904()
        val p = recordPump8910()
        return "basePocket8904[${tag(r)} ${rec(r)} hold8910{${rec(recordOf8910(coins, hold = true))}} pump8910{${tag(p)} ${rec(p)} " +
            "hold=${rec(recordOf8910(pumpCoins, hold = true))}} loaded=$ready learned=${learned.get()} served=${served.get()} economicsAnswered9328=${economicsAnswered9328.get()} " +
            "rule=stage BASE_START, pool \$5k-\$100k (8921), off pump.fun and pump.fun graded apart; each coin at its worst meme-lane HOUR read under " +
            "the lane's own exits (stop first, then the doctrine line from +10 %; 8910); admits once 30+ coins and mean-2SE>0] " +
            "proof8947{base=${ProofBar8947.line8947(values8947(coins))} pump=${ProofBar8947.line8947(values8947(pumpCoins))} full size needs FULL}"
    }

    internal fun resetForTest8904() { synchronized(coins) { coins.clear() }; synchronized(pumpCoins) { pumpCoins.clear() }; learned.set(0L); served.set(0L); ready = true }
    internal fun addForTest8904(lane: String, mint: String, net: Double, atMs: Long) = add(mint, lane, atMs, net)
}
