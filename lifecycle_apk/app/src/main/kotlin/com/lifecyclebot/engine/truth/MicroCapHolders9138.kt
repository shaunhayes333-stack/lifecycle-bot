package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9138 §MICRO_CAPS_BOUGHT_ONLY_WHEN_THEIR_HOLDERS_ARE_SPREAD — owner, 1 Dec: "we need to keep them but be smarter about
 * what we buy into" (the sub-$20k coins). Live CSV 1 Dec: 8 meme buys under $20k market cap, 0 wins, -0.1125 SOL of the
 * day's -0.182 (CZK6hER6 -70.7 %, Gj226gvq -87.7 %, both with their top-10 wallets at 37 %).
 *
 * Measured on the edge dataset (29 Nov 02:45 - 1 Dec 07:30 UTC; first fillable 15-minute decision per coin, meme lanes,
 * market cap under $20k, 3,794 coins), with the decision's own observation (EdgeModel8537.rawFor8610):
 *   top-10 wallet share under 19 % and liquidity at least $1,000: 279 coins, 3.9 % rugs, 16.1 % runners (>= +50 %), mean +33 %;
 *   every other micro-cap: 3,515 coins, 7.8 % rugs, 2.8 % runners, mean +1.3 %; unknown holders: 9.4 % rugs, mean -5.3 %.
 * The split held in each third of the window (runners 14.1 / 17.9 / 16.7 % in, 3.0 / 2.4 / 3.0 % out). Above $20k it does
 * not separate (and above $100k a spread top-10 read slightly worse), so the rule binds only under [MAX_MCAP_USD_9138].
 *
 * The top-10 share is OnChainHolderConcentration7379 / rugcheck top10Pct: curve, pool and burn accounts are not holders.
 * A LIVE admitted meme candidate under the cap is refused on concentrated holders or thin liquidity, and waits (DEFER_DATA)
 * while its holders are unread. Paper and every coin at or above the cap are untouched.
 *
 * V5.0.9177 — the measurement above was 15-minute labels. On the hour (owner's bank, READY first per coin) the rule holds
 * across READY coins (refused -3.3 % vs passed +3.0 %) and is backwards inside the measured READY pocket (ReadyPocket9161:
 * off pump.fun, liq >= $8.7k, forecast >= 0, age <= 10 min): concentrated n59 +67.8 % +- 14.1 vs +34.9 % passed, holders
 * unread n103 +60.1 % vs +34.4 %, both halves each. A candidate carrying that pocket's proven record is recorded, not
 * refused or held ([pocketAnswers9177]); every other micro-cap is judged exactly as before.
 */
object MicroCapHolders9138 {
    const val MAX_MCAP_USD_9138 = 20_000.0
    const val MAX_TOP10_PCT_9138 = 19.0
    const val MIN_LIQ_USD_9138 = 1_000.0
    const val REFUSE_REASON_9138 = "MICRO_CAP_HOLDERS_9138"
    const val WAIT_REASON_9138 = "MICRO_CAP_HOLDERS_UNREAD_9138"

    /** The lanes the measurement covered. */
    private val MEME_LANES_9138 = setOf("SHITCOIN", "EXPRESS", "MOONSHOT", "CORE", "MANIPULATED", "PROJECT_SNIPER")

    enum class Verdict9138 { NOT_MICRO, PASS, CONCENTRATED, THIN, UNREAD }

    private val passed = AtomicLong(0L)
    private val refused = AtomicLong(0L)
    private val waited = AtomicLong(0L)

    /** Pure: a coin at [mcapUsd] with [liqUsd] liquidity and [top10Pct] of its supply in its top-10 wallets (NaN = unread). */
    fun verdict9138(mcapUsd: Double, liqUsd: Double, top10Pct: Double): Verdict9138 = when {
        !(mcapUsd.isFinite() && mcapUsd > 0.0 && mcapUsd < MAX_MCAP_USD_9138) -> Verdict9138.NOT_MICRO
        !(top10Pct.isFinite() && top10Pct >= 0.0) -> Verdict9138.UNREAD
        top10Pct >= MAX_TOP10_PCT_9138 -> Verdict9138.CONCENTRATED
        !(liqUsd.isFinite() && liqUsd >= MIN_LIQ_USD_9138) -> Verdict9138.THIN
        else -> Verdict9138.PASS
    }

    private val answered9177 = AtomicLong(0L)
    private val curveDepth9358 = AtomicLong(0L)

    /** Pure (V5.0.9358): a THIN verdict on a coin still on its pump.fun curve does not refuse (its exit is the curve). */
    fun curveThinMoot9358(v: Verdict9138, onCurve: Boolean): Boolean = onCurve && v == Verdict9138.THIN

    /** Pure (V5.0.9177): does a candidate carrying market evidence of [kind] answer verdict [v]? */
    fun pocketAnswers9177(kind: String?, v: Verdict9138): Boolean =
        ReadyPocket9161.SAFETY_ANSWERED_9185 && kind == ReadyPocket9161.KIND_9161 &&
            (v == Verdict9138.CONCENTRATED || v == Verdict9138.UNREAD)

    private val answeredFire9219 = AtomicLong(0L)

    /** Pure (V5.0.9219): a followed launch fire ([launchSingle] read, under its own one-wallet limit) answers CONCENTRATED / UNREAD. */
    fun launchFireAnswers9219(v: Verdict9138, launchSingle: Double?): Boolean =
        launchSingle != null && (v == Verdict9138.CONCENTRATED || v == Verdict9138.UNREAD) &&
            com.lifecyclebot.engine.PreTradeHardGate.launchHolderBlock9219(launchSingle) == null

    /** Pure (V5.0.10019): a seen largest non-curve wallet under the launch limit (10 %) answers an unread holder list. */
    fun tapeWalletAnswers10019(largestPct: Double): Boolean =
        largestPct.isFinite() && largestPct > 0.0 && largestPct < com.lifecyclebot.engine.PreTradeHardGate.LAUNCH_SINGLE_HOLDER_FATAL_PCT_9219

    /** Pure: does the rule bind [lane]? */
    fun binds9138(lane: String): Boolean = lane.trim().uppercase() in MEME_LANES_9138

    /** CandidateAdmission8136.assess8136, after LiveDiscipline8985: the LIVE admitted meme candidate under $20k answers for its holders. */
    fun gate9138(ts: TokenState, c: CandidateAdmission8136.Candidate8136, d: CandidateAdmission8136.Decision8136,
                 nowMs: Long): CandidateAdmission8136.Decision8136 {
        if (!c.live || !d.admitted || !binds9138(c.lane)) return d
        if (try { FdgGate8365.shadowOnly8393() } catch (_: Throwable) { true }) return d
        val raw = try { EdgeModel8537.rawFor8610(ts, c.lane, nowMs) } catch (_: Throwable) { null }
        val v = verdict9138(raw?.mcap ?: Double.NaN, raw?.liq ?: Double.NaN, raw?.top ?: Double.NaN)
        val line = "microCapHolders9138 verdict=$v mcap=${fmt(raw?.mcap)} liq=${fmt(raw?.liq)} top10=${fmt(raw?.top)}%"
        if (pocketAnswers9177(c.marketCell8723?.kind, v)) {
            answered9177.incrementAndGet()
            ReadyPocket9161.noteAnswered9177("MICRO_CAP_$v")
            return d.copy(trace = d.trace + "$line answeredByReadyPocket9177")
        }
        // V5.0.9219 — an armed launch fire followed on the tape answers the top-10 share and an unread one from its own trades
        // (PreTradeHardGate §A_LAUNCH_FIRE_IS_READ_AS_A_LAUNCH); thin liquidity still refuses
        if (launchFireAnswers9219(v, try { com.lifecyclebot.engine.PreTradeHardGate.microCapSingleRead9358(ts.mint, nowMs) } catch (_: Throwable) { null })) {
            answeredFire9219.incrementAndGet()
            return d.copy(trace = d.trace + "$line answeredByLaunchFire9219")
        }
        // V5.0.9358 — a coin on its curve is exited into the curve's virtual reserves (30 SOL + real), not a pool's
        //    liquidity: a 0.05 SOL sell moves its price under 0.2 %. The USD liquidity floor ($1,000 = 15.9 real SOL at SOL
        //    $62.79, 19 % of the curve) refused every curve coin younger than that by arithmetic; it does not read a curve.
        if (curveThinMoot9358(v, try { com.lifecyclebot.engine.PreTradeHardGate.onCurve9358(ts.mint) } catch (_: Throwable) { false })) {
            curveDepth9358.incrementAndGet()
            return d.copy(trace = d.trace + "$line curveDepthAnswers9358")
        }
        // V5.0.10019 — owner: an unread top-10 on a curve coin is answered by the largest non-curve wallet its own tape saw.
        if (v == Verdict9138.UNREAD && try {
                com.lifecyclebot.engine.PreTradeHardGate.onCurve9358(ts.mint) && tapeWalletAnswers10019(
                    com.lifecyclebot.engine.PreTradeHardGate.largestUnnamedPct9445(ts.mint, LaunchFacts8840.snapshot8840(ts.mint)?.first))
            } catch (_: Throwable) { false }) {
            return d.copy(trace = d.trace + "$line answeredByTapeWallet10019")
        }
        return when (v) {
            Verdict9138.NOT_MICRO -> d
            Verdict9138.PASS -> { passed.incrementAndGet(); d.copy(trace = d.trace + line) }
            Verdict9138.UNREAD -> {
                waited.incrementAndGet()
                try { PipelineHealthCollector.labelInc("${WAIT_REASON_9138}_${c.lane}") } catch (_: Throwable) {}
                d.copy(terminal = CandidateAdmission8136.Terminal8136.DEFER_DATA, reason = WAIT_REASON_9138, specific = false, trace = d.trace + line + "missing=holders:UNREAD")
            }
            else -> {
                refused.incrementAndGet()
                try { PipelineHealthCollector.labelInc("${REFUSE_REASON_9138}_${v}_${c.lane}") } catch (_: Throwable) {}
                d.copy(terminal = CandidateAdmission8136.Terminal8136.REFUSE, reason = REFUSE_REASON_9138, specific = true, trace = d.trace + line)
            }
        }
    }

    private fun fmt(x: Double?): String = if (x != null && x.isFinite()) "%.0f".format(java.util.Locale.US, x) else "-"

    /** DiagnosisBrief8438: what the rule did this run. */
    fun line9138(): String =
        "microCapHolders9138[passed=${passed.get()} refused=${refused.get()} waitedForHolders=${waited.get()} readyPocketAnswered9177=${answered9177.get()} launchFireAnswered9219=${answeredFire9219.get()} curveDepthAnswered9358=${curveDepth9358.get()} " +
            "rule=LIVE meme buy under \$${MAX_MCAP_USD_9138.toInt()} mcap needs top-10 wallets < ${MAX_TOP10_PCT_9138.toInt()}% and liquidity >= \$${MIN_LIQ_USD_9138.toInt()}]"
}
