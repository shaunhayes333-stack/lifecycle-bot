package com.lifecyclebot.engine.truth

import com.lifecyclebot.network.PumpCurveKeys7269
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9352 §A_CURVE_COIN_IS_READ_AS_A_CURVE_AT_DISCOVERY — owner, 10 Dec 02:17: "we are reading and handling pumpfun coins
 * wrong ... for the most part pumpfun born coins are handled totally wrong"; 02:22: "its not the sell routes its at
 * discovery"; 02:26: "do all 5 please and push to main".
 *
 * 10 Dec 01:59 report (5.0.9349, LIVE, 603 s): promoteFate9346 — 473 promotions of launches ended NO_PRICE (155 of them
 * print milestones, promoted BECAUSE the coin had just traded) and 406 ended INTAKE_REFUSED_PRICED; heard -> decision
 * p50 155.4 s, PRINT within 5 s 0 % (docs/DATA_MAP.md, section 5.0.9352).
 *
 *  1. PRICE. A promotion priced a launch from the launch tape's last price, the pick's bar, or a trade-tape print at most
 *     30 s old (tapePxSol9237), else 0 — and a 0 parks the coin in probation as liquidity-unread. A pump.fun bonding
 *     curve's price is a function of its reserves alone (pump-public-docs, PUMP_PROGRAM_README: constant product on the
 *     virtual reserves): it moves only when a buy or a sell executes. The curve's last observed reserves, or its last
 *     witnessed print, IS its price until the next trade. An ACTIVE (not graduated) SOL curve is now priced from them
 *     ([pxSol9352]) when the three fresher sources have nothing. A graduated coin, a paired (non-SOL) curve, a Mayhem coin and any
 *     price past the curve's completion are never priced here (R26 unchanged).
 *  2. VOLUME. A promotion passed no hour volume, so intake read `volumeH1 <= 0` and its three cold-dust parks (the
 *     PumpPortal cold park under $1,500, the source-brain park under $7,500 and the supervisor-pressure park) read a
 *     coin promoted for trading as a coin nobody trades. The curve's "liquidity" there is its real SOL: under $7,500
 *     until about 60 real SOL are in. The promotion now passes the SOL its own tape witnessed in the last hour
 *     ([witnessedVolumeUsd9352]). No park rule, threshold or budget changes; they read a true input.
 *
 * Neither is a decision price: the coin's pipeline re-reads price and depth from the chain on its decision path
 * (ChainConfirm8950, every 4 s), the buy is quoted, and DecisionWindow9145's 2 % / 30 s rule binds as before.
 */
object CurveTruth9352 {
    /** A curve reading or print older than this prices nothing here (the tape's own retention, TradeTape8100.KEEP_MS). */
    internal const val MAX_AGE_MS_9352 = 60L * 60_000L
    internal const val VOLUME_WINDOW_MS_9352 = 60L * 60_000L
    /** pump.fun's curve completes near 85 real SOL; a price implying more is not an active curve's price. */
    internal const val MAX_ACTIVE_REAL_SOL_9352 = 85.02

    private val counts = ConcurrentHashMap<String, AtomicLong>()
    private fun note(k: String) { counts.computeIfAbsent(k) { AtomicLong(0L) }.incrementAndGet() }

    /**
     * Pure: the SOL-per-token price of an active curve from its last reserves reading [reservePxSol], else its last
     * witnessed print [printPxSol] aged [printAgeMs]; null when the coin is not a pump.fun coin, has graduated, has neither,
     * or the price lies beyond the curve's completion.
     *
     * V5.0.9842 §A_PAIRED_CURVE_IS_PRICED_LIKE_A_CURVE (R302) — owner, 29 Dec 2026: the "paired coins" on pump.fun are "still
     * never touched". A curve quoted in USDC, a tokenized stock or another coin returned null here, always: its reserves row
     * is stored only once converted to SOL at the quote asset's chain rate (CurveReserves7951 converted9106; the tape's prints
     * are taped in SOL the same way, 9726), so its price is exactly as readable as a SOL curve's, but the SOL curve's
     * completion check (85 real SOL from the 30-SOL invariant) does not apply to it. A paired curve is now priced from its
     * converted row or print, and its completion is read on its TOKEN side ([pairedProgress], CurveProgress9108: 1 - real
     * tokens / 793.1M, the same for every quote asset): it prices only while that reading says tokens remain on the curve.
     * With no token-side reading a paired curve still prices nothing (unknown is not filled in).
     */
    internal fun pick9352(pump: Boolean, nonSol: Boolean, graduated: Boolean, reservePxSol: Double,
                          printPxSol: Double, printAgeMs: Long, mayhem: Boolean = false, pairedProgress: Double = Double.NaN): Double? {
        if (!pump || graduated || mayhem) return null
        val px = when {
            reservePxSol.isFinite() && reservePxSol > 0.0 -> reservePxSol
            printPxSol.isFinite() && printPxSol > 0.0 && printAgeMs in 0L..MAX_AGE_MS_9352 -> printPxSol
            else -> return null
        }
        if (nonSol) return if (pairedProgress.isFinite() && pairedProgress < 1.0) px else null
        val real = CurveReserves7951.realSolFromPrice8418(px)
        return if (real.isFinite() && real <= MAX_ACTIVE_REAL_SOL_9352) px else null
    }

    /** The last price of [mint]'s active SOL curve (reserves first, then its last print), or null. Counted by source. */
    fun pxSol9352(mint: String, nowMs: Long = System.currentTimeMillis()): Double? = try {
        val m = mint.trim()
        val pump = PumpCurveKeys7269.isPumpMint8658(m) && !com.lifecyclebot.network.MayhemMark9726.banned(m)
        val nonSol = pump && com.lifecyclebot.network.QuoteTruth8952.nonSol8952(m)
        val graduated = pump && PumpCurveKeys7269.isGraduated7392(m)
        // a Mayhem curve's virtual reserves are rewritten outside trades (pump.json set_mayhem_virtual_params): never priced here
        val mayhem = pump && (try { com.lifecyclebot.engine.MayhemMode7943.mayhemSupply(OnChainSupplyAuthority7075.supplyOf7075(m)) } catch (_: Throwable) { false })
        // V5.0.9842 (R302) — a paired curve's row and prints are already in SOL (converted at its quote's chain rate)
        val reserve = if (pump && !graduated && !mayhem) CurveReserves7951.priceSolFor7951(m, nowMs, MAX_AGE_MS_9352) else 0.0
        val print = if (pump && !graduated && !mayhem && !(reserve > 0.0)) TradeTape8100.lastPrint8360(m) else null
        val progress = if (nonSol) CurveProgress9108.progress9108(m, nowMs) else Double.NaN
        val px = pick9352(pump, nonSol, graduated, reserve, print?.first ?: 0.0, nowMs - (print?.second ?: 0L), mayhem, progress)
        note(when {
            px == null -> "none"
            nonSol -> "pairedPriced9842"
            reserve > 0.0 -> "curveReserves"
            else -> "lastPrint"
        })
        px
    } catch (_: Throwable) { null }

    /** Pure: USD of [sol] SOL traded; 0.0 for an unread side. */
    internal fun volumeUsd9352(sol: Double, solUsd: Double): Double =
        if (sol.isFinite() && sol > 0.0 && solUsd.isFinite() && solUsd > 0.0) sol * solUsd else 0.0

    /** The USD [mint]'s own tape witnessed traded in the last hour (executed prints of a SOL curve only); 0.0 = none witnessed. */
    fun witnessedVolumeUsd9352(mint: String, solUsd: Double, nowMs: Long = System.currentTimeMillis()): Double = try {
        val m = mint.trim()
        // V5.0.9726 — a paired coin's trades are taped in SOL at its quote asset's own rate, so its hour is witnessed the same way
        if (!PumpCurveKeys7269.isPumpMint8658(m)) 0.0
        else {
            val recorded = TradeTape8100.executedSol9352(m, nowMs, VOLUME_WINDOW_MS_9352)
            val early = if (recorded > 0.0 || PumpCurveKeys7269.isGraduated7392(m)) 0.0 else try {
                com.lifecyclebot.engine.market.BuyerFlow8666.witnessedSol9499(m, nowMs)
            } catch (_: Throwable) { 0.0 }
            if (early > 0.0) note("signedBeforeWake9499")
            val tape = hourSol9406(recorded, early)
            val launch = try { com.lifecyclebot.engine.market.LaunchTape7921.crowdSol9406(m, nowMs) } catch (_: Throwable) { 0.0 }
            if (launch > tape && launch > 0.0) note("volumeFromLaunchRecord9406")
            volumeUsd9352(hourSol9406(tape, launch), solUsd).also { if (it > 0.0) note("volumeWitnessed") }
        }
    } catch (_: Throwable) { 0.0 }

    /**
     * V5.0.9406 §A_COIN_HEARD_TRADING_CARRIES_ITS_TRADES — owner, 11 Dec 04:14: "address all of this now properly". The 03:43
     * report: heard -> decision p50 78 s (launch-print coins 333 s, 2 % inside 5 s), 632 intake probation parks in 8.6 min,
     * curveTruth9352 volumeWitnessed=227 of ~1,060 promotions. The program tape writes an UNWATCHED launch's prints to its
     * launch record (LaunchTape7921.onProgramPrint8798) and the pre-care buffer, never to TradeTape8100 (HeliusCurveTape8354
     * cares8354), so a coin promoted BECAUSE it just traded read an hour volume of 0 here and every cold-dust park at intake
     * (all three need volumeH1 <= 0) put it in probation, where nudges stop at 30 s. Coin by coin (bank, 7-11 Dec): six
     * print-heard coins parked before their first decision later peaked +59 % to +274 % (5hS5RK8U, CGfdCejz, DxmGwrbK,
     * 7161afP9, EmGA99AD, CwW6fwFb). The hour volume is now the larger of what TradeTape8100 executed and what the coin's own
     * launch record saw the crowd trade (the creator's buys excluded). A coin nobody traded still reads 0 and is parked as
     * before; off-pump coins are untouched; no gate, threshold or safety rule changes.
     */
    internal fun hourSol9406(tapeSol: Double, launchCrowdSol: Double): Double =
        maxOf(if (tapeSol.isFinite()) tapeSol else 0.0, if (launchCrowdSol.isFinite()) launchCrowdSol else 0.0)

    /** DiagnosisBrief8438: what the curve's own facts answered at promotion this run. */
    fun line9352(): String = "curveTruth9352{" + counts.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } +
        " rule=a promoted launch on an active SOL curve with no fresher price is priced from the curve's last reserves or last print" +
        " (a curve's price moves only on a trade) and carries the hour volume its own tape witnessed; a paired curve from its SOL-converted row or print while its token side says tokens remain (9842); graduated coins are not}"

    internal fun resetForTest9352() { counts.clear() }
}
