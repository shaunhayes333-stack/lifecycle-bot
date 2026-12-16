package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9589 §AN_EARLY_RE_LOOK_READS_THE_COIN_BEFORE_IT_BUYS — owner, 17 Dec: "it cant buy blind"; "I believe your still
 * reading tokens, their metrics then results in aggregate data. ive banned that"; "live buys from the first build, go build
 * it"; the late buys "should be fixed by using either the probation lane, watching the coin or a relook or a combo".
 *
 * 17 Dec journal (5.0.9582): tickets came 20-68 minutes after the lane first decided (DMR 4,105 s at $387k, WEIGHTS 2,129 s,
 * BdHTkB 1,212 s), after the move. The follow list (SurvivorFollow9582) re-looked only at a doubling.
 *
 * Graded coin by coin on the owner's edge dataset (12-16 Dec, 15-minute managed outcome net of cost): 1,002 coins had a
 * later look 1.25x or more above an earlier one: 94 ran +25 % or more, 86 green, 336 flat, 486 trash. The coins whose OWN
 * readings at that look were: step 1.25x to under 3x, within 15 minutes of the first look, top holders 19 % or less
 * (observed), pool liquidity $15,300 or more: 26 coins on 4 days: 17 ran (Lei2zikg +149.0, DuMVzmxo +135.3, 2Kn1bNwW
 * +101.6, A3mjxQaz +91.9, BdBZBAvr +76.7, 6FCqKnKY +76.0, 7V7m8XFj +75.8, ...), 4 green, 2 flat, 3 trash (J78GJRKq -33.9,
 * AU54v1Ku -23.1, 8ZXBsNbc -16.1). The two readings were found on the first 60 % of the days and held on the rest (14
 * coins: 4 ran, 4 green, 5 flat, 1 trash, before the 15-minute and 3x bounds); the 3x bound was set after seeing
 * DqPzXYvm (13.25x, -71.4) and 5HscbYF5 (5.0x, -73.6), so it is fitted, not held out.
 *
 * A coin whose early step fired in the last minute and whose own readings match carries this record to
 * CandidateAdmission8136 as its market evidence, on its own door like the deep pool (R156). Lane qualification, safety,
 * FDG, sizing, the buy door and every exit are unchanged; nothing here sends an order.
 */
object EarlyReLook9589 {
    const val KIND_9589 = "EARLY_RELOOK_9589"
    private const val MAX_TOP_PCT_9589 = 19.0
    private const val MIN_LIQ_USD_9589 = 15_300.0
    // The per-token record: 26 coins, mean +47.6 % net (SE 8.9), 3 of 26 reached +100 %.
    private const val N_9589 = 26
    private const val MEAN_9589 = 47.6
    private const val MARGIN_9589 = 2.0 * 8.9
    private const val RUNNER_RATE_9589 = 0.115
    private val seen = AtomicLong(0L)
    private val served = AtomicLong(0L)
    private val refusedTop = AtomicLong(0L)
    private val refusedLiq = AtomicLong(0L)

    /** Pure: do this coin's own readings match? [stepX] x the last look, [topPct] observed top-holder share, [liqUsd] pool USD. */
    fun reads9589(stepX: Double, topPct: Double, liqUsd: Double): Boolean =
        stepX.isFinite() && stepX >= SurvivorFollow9582.EARLY_X_9589 && stepX < SurvivorFollow9582.EARLY_MAX_X_9589 &&
            topPct.isFinite() && topPct > 0.0 && topPct <= MAX_TOP_PCT_9589 && liqUsd.isFinite() && liqUsd >= MIN_LIQ_USD_9589

    /** Pure: the record such a coin carries. */
    private fun record9589(): CandidateAdmission8136.Evidence8136 =
        CandidateAdmission8136.Evidence8136(KIND_9589, "early re-look 1.25-3x in 15 min, top<=19%, liq>=\$15.3k",
            N_9589, MEAN_9589, MARGIN_9589, runnerRate = RUNNER_RATE_9589, netOfCost = true)

    /** CandidateAdmission8136.candidateFor8136: [ts] in [lane] carries the record when its early step is live and its readings match. */
    fun evidence9589(ts: TokenState, lane: String, nowMs: Long): CandidateAdmission8136.Evidence8136? {
        val step = SurvivorFollow9582.earlyStepFor9589(ts.mint, nowMs)
        if (step.isNaN() || !AgreementPocket8874.memeLane8895(lane)) return null
        if (!(try { com.lifecyclebot.network.HeliusSolanaScope7819.isSolanaMint7819(ts.mint) } catch (_: Throwable) { false })) return null
        val raw = try { EdgeModel8537.rawFor8610(ts, lane, nowMs) } catch (_: Throwable) { return null }
        seen.incrementAndGet()
        if (!reads9589(step, raw.top, raw.liq)) {
            (if (!(raw.liq.isFinite() && raw.liq >= MIN_LIQ_USD_9589)) refusedLiq else refusedTop).incrementAndGet()
            try { com.lifecyclebot.engine.ForensicLogger.lifecycle("EARLY_RELOOK_9589", "mint=${ts.mint} lane=$lane step=$step top=${raw.top} liq=${raw.liq} mcap=${raw.mcap} carried=false") } catch (_: Throwable) {}
            return null
        }
        served.incrementAndGet()
        try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EARLY_RELOOK_9589_${lane.trim().uppercase().take(16)}")
            com.lifecyclebot.engine.ForensicLogger.lifecycle("EARLY_RELOOK_9589", "mint=${ts.mint} lane=$lane step=$step top=${raw.top} liq=${raw.liq} mcap=${raw.mcap} carried=true")
        } catch (_: Throwable) {}
        return record9589()
    }

    /** DiagnosisBrief8438: what the door saw this run. */
    fun line9589(): String = "earlyReLook9589[read=${seen.get()} carried=${served.get()} noTop=${refusedTop.get()} thinPool=${refusedLiq.get()} " +
        "rule=step 1.25-3x inside 15 min, top holders <=19% observed, pool >=\$15.3k; per-token record n$N_9589: 17 ran, 4 green, 2 flat, 3 trash]"
}
