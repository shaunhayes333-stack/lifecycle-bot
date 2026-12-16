package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9569 §A_DEEP_POOL_IS_GRADED_PER_TOKEN_AND_ADMITS_ON_ITS_OWN_DOOR — owner, 16 Dec: "all im asking for is a bot that uses
 * that data it sees and finds profitable ways to trade that data"; "we have to stop looking at averages. grade per Token.
 * then eliminate the trash and build a logic set in code the purely looks for trades that will deliver over 25% base profit
 * ... wins are not capped".
 *
 * Measured on the owner's edge dataset (aate_edge_dataset_8537, 12-16 Dec, 85,229 decisions, 13,145 mints), ONE row per coin
 * per day (its first decision), meme lanes, every feature as the bot read it at the decision. Each coin is graded on its own:
 * a HIT reached net >= +25 % after costs under the labelled exit, TRASH lost 25 % or more.
 *   every coin            n14,160  hit  6 %  trash 27 %  median  -3.5 %
 *   the bot's admissions  n 1,879  hit  9 %  trash 35 %  median  -6.5 %
 *   this pool             n   173  hit 58 %  trash  6 %  median +33.5 %  (9 % reached +100 %, best +1,188 %)
 *     by day: 13 Dec 48 % / 5 %, 14 Dec 61 % / 4 %, 15 Dec 68 % / 10 %, 16 Dec 59 % / 8 % (12 Dec n4)
 *     first three days n95 hit 54 %, last two n78 hit 64 %; filled rows only hit 64 %.
 * A depth-4 classifier trained on 12-14 Dec for HIT, over 24 decision-time features, split on the same two facts first
 * (liquidity / market cap > 1.09, liquidity > $7.3k) and its two hit leaves held on 15-16 Dec (58 % and 52 %).
 *
 * The pool: a Solana coin off pump.fun whose pool liquidity is at least [MIN_LIQ_USD_9569] and at least [MIN_LIQ_TO_MCAP_9569]
 * times its market cap, with the market cap under [MAX_MCAP_USD_9569]. Liquidity that deep against the cap means nearly all of
 * the supply sits in the pool (top-10 wallets held a median 4.6 % here): no dev bag, no sniper bag, and a 0.05 SOL trade
 * barely moves it. Pump.fun mints in the same shape did not hold (n17, median +7.6 %), nor did caps above $20k (hit 30 %).
 *
 * It is market-cell evidence of its own kind: it answers the lane priors as a proven pocket does, and its admissions are
 * judged on their own live door (LiveDiscipline8985), so if its live closes lose, that door holds it by itself. Hard safety,
 * holders, sellability, fresh price and every live-money door after admission still decide. Exits are CoinExit9452's: half at
 * +2R, the rest trailed without a cap.
 */
object DeepPool9569 {
    const val KIND_9569 = "DEEP_POOL_9569"
    private const val MIN_LIQ_USD_9569 = 10_000.0
    private const val MIN_LIQ_TO_MCAP_9569 = 1.5
    private const val MAX_MCAP_USD_9569 = 20_000.0

    // The per-token record above (net after cost, clipped at +500 % per coin for the mean): n, mean, two standard errors, runners.
    private const val N_9569 = 173
    private const val MEAN_9569 = 38.6
    private const val MARGIN_9569 = 2.0 * 4.8
    private const val RUNNER_RATE_9569 = 0.092

    private val seen = AtomicLong(0L)
    private val served = AtomicLong(0L)

    /** Pure: is a coin with pool liquidity [liqUsd] and market cap [mcapUsd] (USD; NaN = unread) in the deep pool? */
    fun inPool9569(liqUsd: Double, mcapUsd: Double): Boolean =
        liqUsd.isFinite() && mcapUsd.isFinite() && mcapUsd > 0.0 && mcapUsd < MAX_MCAP_USD_9569 &&
            liqUsd >= MIN_LIQ_USD_9569 && liqUsd >= MIN_LIQ_TO_MCAP_9569 * mcapUsd

    /** Pure: the coin [mint] in [lane] qualifies by venue and lane (a Solana meme lane, off pump.fun). */
    fun eligible9569(mint: String, lane: String, solana: Boolean, pumpMint: Boolean): Boolean =
        mint.isNotBlank() && solana && !pumpMint && AgreementPocket8874.memeLane8895(lane)

    /** Pure: the record a deep-pool coin carries. */
    fun record9569(): CandidateAdmission8136.Evidence8136 =
        CandidateAdmission8136.Evidence8136(KIND_9569, "deep pool liq>=1.5x mcap, liq>=\$10k, mcap<\$20k, off pump.fun",
            N_9569, MEAN_9569, MARGIN_9569, runnerRate = RUNNER_RATE_9569, netOfCost = true)

    /** CandidateAdmission8136.candidateFor8136: [ts] in [lane] carries the deep-pool record when it is in the pool now, else null. */
    fun evidence9569(ts: TokenState, lane: String, nowMs: Long): CandidateAdmission8136.Evidence8136? {
        val solana = try { com.lifecyclebot.network.HeliusSolanaScope7819.isSolanaMint7819(ts.mint) } catch (_: Throwable) { false }
        val pump = try { com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(ts.mint) } catch (_: Throwable) { true }
        if (!eligible9569(ts.mint, lane, solana, pump)) return null
        val raw = try { EdgeModel8537.rawFor8610(ts, lane, nowMs) } catch (_: Throwable) { return null }
        seen.incrementAndGet()
        if (!inPool9569(raw.liq, raw.mcap)) return null
        served.incrementAndGet()
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("DEEP_POOL_9569_${lane.trim().uppercase().take(16)}") } catch (_: Throwable) {}
        return record9569()
    }

    /** DiagnosisBrief8438: what the door saw this run. */
    fun line9569(): String = "deepPool9569[read=${seen.get()} carried=${served.get()} rule=off pump.fun, liq>=\$10k, liq>=1.5x mcap, mcap<\$20k; " +
        "per-token record n$N_9569 hit>=25% 58% trash 6% median +33.5%]"
}
