package com.lifecyclebot.v3.sizing

import com.lifecyclebot.v3.core.V3BotMode
import com.lifecyclebot.v3.core.DecisionBand
import com.lifecyclebot.v3.core.TradingConfigV3
import com.lifecyclebot.v3.scanner.CandidateSnapshot

/**
 * V3 Wallet Snapshot
 */
data class WalletSnapshot(
    val totalSol: Double,
    val tradeableSol: Double
)

/**
 * V3 Portfolio Risk State
 */
data class PortfolioRiskState(
    val recentDrawdownPct: Double = 0.0
)

/**
 * V3 Size Result
 */
data class SizeResult(
    val sizeSol: Double
)

/**
 * V3 Smart Sizer
 * Confidence-adjusted position sizing
 * 
 * V3 SELECTIVITY TUNING:
 * - Probe sizes reduced 0.4-0.6x for low-confidence EXECUTE_SMALL
 * - C-grade multiplier added for below-threshold setups
 * - AI degradation reduces size
 */
class SmartSizerV3(
    private val config: TradingConfigV3
) {
    companion object {
        /**
         * V5.0.7127 — the live floor band. See the derivation at the use site.
         *
         * These are PRIVATE on purpose. The floor is a computed function of
         * balance and SOL price, not a number other files should copy; a second
         * reader holding its own idea of "the minimum live trade" is exactly the
         * drift this session has spent a dozen builds removing.
         *
         * V5.0.7224 — the companion itself is no longer private, because 7222's
         * live preflight tried to read these from outside and did not compile
         * (three red builds: 7222, 7223). The constants stay private; what is
         * exposed is ONE read-only function, routableCapacityPreflight7224(),
         * that runs the sizer's own arithmetic on the sizer's own numbers. A
         * reader gets the answer, never the inputs to copy.
         */

        /** Smallest fill a DEX will actually route, expressed in dollars. From
         *  V5.0.6269's own finding: "pump.fun tokens simply have no executable
         *  route below ~$5". Converted at the live SOL price each call, so the
         *  floor tracks the market instead of freezing at one exchange rate. */
        // V5.0.7728 — the slot limit no longer derives from routable capacity.
        // This minimum remains an independent sizing/venue constraint.
        // V5.0.7951 — $5 -> $3. Audited against the code's real fixed costs
        // (CapitalThroughput7951): buy 0.0002 Sender tip + ~0.00002 CU/base,
        // urgent sell 0.0004 + 0.00002 = 0.00064 SOL round trip, which is 2.35%
        // of $3 at SOL $110 (0.0272 SOL); ATA rent is returned on close. Below the
        // SOL cost floor (round trip / 2.5% = 0.0256 SOL) the floor wins instead,
        // see routableMinSol7951. At $5 a 0.22 SOL wallet carried four orders.
        const val LIVE_ROUTABLE_MIN_USD_7127 = 3.0

        /** Hard lower bound on the converted routable minimum. Guards against a
         *  bad or spiking SOL price producing a floor small enough to reinstate
         *  the ROUTE_FAILED dust that V5.0.6269 was built to stop. */
        const val LIVE_FLOOR_ABSOLUTE_MIN_SOL_7127 = 0.010

        /** The historical fixed floor, retained as the band's CEILING so a
         *  funded wallet sizes exactly as it did before this change. */
        const val LIVE_FLOOR_CEILING_SOL_7127 = 0.05

        /** Used only when the SOL price is unknown. Falls back to the old
         *  constant rather than guessing a cheaper floor we cannot justify. */
        private const val LIVE_FLOOR_FALLBACK_SOL_7127 = 0.05

        /** The floor tracks this share of tradeable balance between the routable
         *  minimum and the ceiling. 10% keeps a floor-promoted trade in the same
         *  proportion the lane allocations already target. */
        private const val LIVE_FLOOR_WALLET_PCT_7127 = 0.10

        /** A single floor-promoted trade may never exceed this share of tradeable
         *  balance. Without it, a small wallet would be forced to concentrate
         *  most of itself into one memecoin just to clear a routing minimum. */
        private const val LIVE_FLOOR_MAX_WALLET_SHARE_7127 = 0.25

        /** V5.0.7224 — the routable-capacity verdict as a value, for the live
         *  preflight. Pure; reads nothing but its arguments and the private
         *  constants above. */
        data class RoutablePreflight7224(
            val tradeableSol: Double,
            val routableMinSol: Double,
            val capacity: Int,
            val shareGuard: Double,
            val safeShareCapSol: Double,
            val minViableTradeableSol: Double,
            val wouldRefuse: Boolean,
        )

        /**
         * V5.0.7224 — READ-ONLY. Reproduces, line for line, the refusal test in
         * compute() at the "routableMinSol7127 > safeShareCap7142" branch so the
         * preflight can state BEFORE the first candidate whether this wallet can
         * take a single routable live position. It mutates nothing, emits no
         * counters, and is not on any sizing path; compute() does not call it.
         * If the arithmetic in compute() changes, change it here in the same
         * commit — that is the whole point of keeping both in one file.
         */
        fun routableCapacityPreflight7224(tradeableSol: Double, solUsd: Double): RoutablePreflight7224 {
            val tradeable = if (tradeableSol.isFinite()) tradeableSol.coerceAtLeast(0.0) else 0.0
            val rawSol = try {
                com.lifecyclebot.engine.truth.EconomicUnitInvariant7061
                    .usdToSol(LIVE_ROUTABLE_MIN_USD_7127, solUsd)
            } catch (_: Throwable) { Double.NaN }
            val routableMin = routableMinSol7951(rawSol)
            val capacity = if (routableMin > 0.0 && tradeable > 0.0) {
                kotlin.math.floor(tradeable / routableMin).toInt()
            } else 0
            val shareGuard = if (capacity >= MIN_ROUTABLE_CAPACITY_7218) {
                kotlin.math.min(
                    MAX_CONCENTRATION_SHARE_7218,
                    kotlin.math.max(LIVE_FLOOR_MAX_WALLET_SHARE_7127, 1.0 / capacity),
                )
            } else if (capacity == 1) {
                // V5.0.7399 — reserve is already removed before this function.
                // Applying another 60% cap to the remaining tradeable balance
                // created an impossible band (e.g. routableMin 0.042 > cap 0.026).
                // One-slot wallets may use the tradeable balance up to the DEX
                // routable minimum; the untouchable SOL reserve remains outside it.
                SINGLE_ROUTABLE_POSITION_SHARE_7399
            } else SINGLE_ROUTABLE_POSITION_SHARE_7399 // V5.0.7948 capacity 0: tradeable < one order; no 25% band
            // V5.0.7697 — the concentration doctrine's share is the floor of the
            // guard whenever the wallet can carry two or more routable positions
            // (mirrors compute(); keep both in one commit).
            val shareGuard7697 = if (capacity >= MIN_ROUTABLE_CAPACITY_7218) try {
                kotlin.math.max(shareGuard, com.lifecyclebot.engine.truth.LiveConcentrationDoctrine7697.share(tradeable))
            } catch (_: Throwable) { shareGuard } else shareGuard
            val safeShareCap = tradeable * shareGuard7697
            return RoutablePreflight7224(
                tradeableSol = tradeable,
                routableMinSol = routableMin,
                capacity = capacity,
                shareGuard = shareGuard7697,
                safeShareCapSol = safeShareCap,
                minViableTradeableSol = routableMin / SINGLE_ROUTABLE_POSITION_SHARE_7399,
                wouldRefuse = routableMin > safeShareCap,
            )
        }

        /**
         * V5.0.7218 §THE_GUARD_CHECKED_AND_HAD_NO_REMEDY.
         *
         * Operator, after a live session that took four trades in six minutes
         * and stopped out of every one: "fewer larger positions. its meant to
         * have a system that check and does this itself."
         *
         * It does check. On the 5.0.7216 live wallet the arithmetic is exact:
         *
         *   routableMinSol  = $5.00 / $116.71  = 0.04284 SOL
         *   safeShareCap    = 0.1607 x 0.25    = 0.04018 SOL
         *   0.04284 > 0.04018                  -> hard refuse
         *
         * LIVE_FLOOR_BLOCK_ROUTABLE_MIN_EXCEEDS_SHARE_7127 fired 1050 times
         * because the wallet was 0.0027 SOL — about thirty cents — under the
         * line. The guard was right about the economics and had exactly one
         * response available to it: no. That is a detector with no remedy, the
         * same shape as every other defect this session, and on a small wallet
         * it means the bot never trades at all.
         *
         * What "fewer larger" actually requires is dividing the wallet by the
         * number of positions it can ROUTABLY carry, instead of by a fixed
         * share chosen without reference to the routing floor:
         *
         *   capacity   = floor(tradeable / routableMinSol)
         *   shareGuard = min(0.50, max(0.25, 1 / capacity))
         *
         * The 25% floor means nothing changes on any wallet that can carry four
         * or more routable positions — 1/4 = 0.25, so a funded account sizes
         * exactly as it does today. Below that the guard widens to exactly the
         * share the wallet can support, which is the definition of taking fewer
         * and larger positions rather than refusing.
         *
         * This ceiling is what stops it becoming all-in. At 50% the wallet must
         * be able to carry at least TWO routable positions before one is
         * allowed, so a single memecoin can never hold more than half the
         * balance — which is what LIVE_FLOOR_MAX_WALLET_SHARE_7127's own
         * docstring exists to prevent. A wallet that cannot carry two is still
         * refused, and now the refusal states the minimum that would work.
         *
         *   0.1607 SOL -> capacity 3 -> guard 33.3% -> cap 0.0536 -> TRADES
         *   0.1000 SOL -> capacity 2 -> guard 50.0% -> cap 0.0500 -> TRADES
         *   0.0500 SOL -> capacity 1 -> guard 50.0% -> cap 0.0250 -> refused
         *   1.0000 SOL -> capacity 23 -> guard 25.0% -> unchanged
         */
        private const val MAX_CONCENTRATION_SHARE_7218 = 0.50

        /** Minimum routable positions a wallet must carry before the share
         *  guard widens. Two, so concentration can never exceed a half. */
        private const val MIN_ROUTABLE_CAPACITY_7218 = 2

        /** V5.0.7255 — a small wallet may carry one routable position when the
         * order is no more than 60% of spendable SOL. The separate 0.012 SOL
         * reserve remains untouchable. This prevents the former two-position
         * prerequisite from turning a healthy small wallet into a permanent
         * no-trade account while still rejecting an all-in order. */
        private const val SINGLE_ROUTABLE_POSITION_SHARE_7255 = 0.60

        /**
         * V5.0.7951 — the ONE routable-minimum arithmetic, shared by compute()
         * and routableCapacityPreflight7224 so they cannot drift: the $-route
         * floor converted at [rawSol], never below the fixed-cost floor (an order
         * whose round trip costs <= 2.5% of it) nor the absolute sanity minimum,
         * never above the ceiling. An unknown price falls to the cost floor,
         * which is price-independent.
         */
        private fun routableMinSol7951(rawSol: Double): Double {
            // V5.0.9517 R142 (owner: "Small stake") — the minimum is the fixed-cost wall (round trip = 5 % of the order,
            // 0.0151 SOL at the measured 0.000756), not $3 / the 2.5 % cost floor / 0.05 SOL. The 0.010 sanity floor holds.
            val wall9517 = com.lifecyclebot.engine.truth.SmallStake9517.wallNow9517()
            if (wall9517.isFinite() && wall9517 > 0.0) return wall9517.coerceIn(LIVE_FLOOR_ABSOLUTE_MIN_SOL_7127, LIVE_FLOOR_CEILING_SOL_7127)
            // superseded by V5.0.9517 — used only when no fixed cost can be read.
            val costFloor = try {
                com.lifecyclebot.engine.truth.CapitalThroughput7951.costFloorOrderSol7951()
            } catch (_: Throwable) { LIVE_FLOOR_ABSOLUTE_MIN_SOL_7127 }
            val base = if (rawSol.isFinite() && rawSol > 0.0) rawSol else LIVE_FLOOR_ABSOLUTE_MIN_SOL_7127
            return maxOf(base, costFloor).coerceIn(LIVE_FLOOR_ABSOLUTE_MIN_SOL_7127, LIVE_FLOOR_CEILING_SOL_7127)
        }

        /** V5.0.7399 — when only one routable slot exists, tradeableSol has
         * already had the execution reserve removed. Do not reserve it twice. */
        private const val SINGLE_ROUTABLE_POSITION_SHARE_7399 = 1.00
    }

    /**
     * Compute position size based on:
     * - Decision band
     * - Confidence level
     * - Liquidity
     * - Drawdown state
     * - Bot mode (paper/learning reduces size)
     * - C-grade penalty (low score = smaller size)
     */
    fun compute(
        band: DecisionBand,
        wallet: WalletSnapshot,
        confidence: Int,
        candidate: CandidateSnapshot,
        risk: PortfolioRiskState,
        mode: V3BotMode
    ): SizeResult {
        val tradeable = wallet.tradeableSol
        
        // V5.0.3921 — LIVE-MODE SIZE PROMOTION. Operator dump V5.0.3922
        // showed live trades landing at ~0.0095 SOL (~$1.50 — too small to
        // self-sustain after Solana fees + 0.5% fee skim). Root cause:
        // EXECUTE_SMALL basePct was capped at 3.0% of tradeable, compounded
        // with confMult≤0.55 + probeMult=0.50 + liqMult≤0.40 to deliver
        // <1% of wallet. Promote LIVE-mode EXECUTE_SMALL to 5% basePct and
        // drop the 0.50 probe shrink (probe rationale was for LEARNING /
        // PAPER, not real-money). PAPER / LEARNING modes are unchanged so
        // backtests remain conservative.
        val isLive = mode == V3BotMode.LIVE
        // Base percentage by band
        val basePct = when (band) {
            DecisionBand.EXECUTE_SMALL -> if (isLive) maxOf(config.maxSmallSizePct.coerceAtMost(0.05), 0.05)
                                          else config.maxSmallSizePct.coerceAtMost(0.03)
            DecisionBand.EXECUTE_STANDARD -> if (isLive) 0.08 else 0.06
            DecisionBand.EXECUTE_AGGRESSIVE -> if (isLive) 0.12 else 0.09
            else -> 0.0
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // V3 SELECTIVITY: Confidence multiplier (tightened for low confidence)
        // 
        // Low confidence = much smaller size
        // - < 30: 0.40x (was 0.60)
        // - < 40: 0.55x (new tier)
        // - < 50: 0.75x (was 0.85)
        // ═══════════════════════════════════════════════════════════════════
        val confMult = when {
            confidence < 30 -> 0.40  // Very low confidence = tiny probe
            confidence < 40 -> 0.55  // Low confidence = reduced probe
            confidence < 50 -> 0.75  // Below average = smaller size
            confidence < 65 -> 1.00  // Normal
            else -> 1.10             // High confidence = slight boost
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // V3 SELECTIVITY: EXECUTE_SMALL probe multiplier
        // 
        // EXECUTE_SMALL is already a "probe" tier, so reduce further:
        // - Apply 0.5x multiplier for probe trades
        // - This makes probes truly tiny (learning, not risking)
        // ═══════════════════════════════════════════════════════════════════
        val probeMult = if (band == DecisionBand.EXECUTE_SMALL && !isLive) {
            0.50  // Probe trades are half the normal EXECUTE_SMALL size
        } else {
            1.00
        }
        
        // Liquidity multiplier (tightened for low liquidity)
        val liqMult = when {
            candidate.liquidityUsd < 3_000 -> 0.40   // Very low liquidity = tiny
            candidate.liquidityUsd < 7_000 -> 0.60   // Low liquidity = reduced
            candidate.liquidityUsd < 15_000 -> 0.80  // Below average
            candidate.liquidityUsd < 40_000 -> 1.00  // Normal
            else -> 1.05                              // High liquidity = slight boost
        }
        
        // Drawdown multiplier
        val ddMult = when {
            risk.recentDrawdownPct >= 20.0 -> 0.50
            risk.recentDrawdownPct >= 10.0 -> 0.70
            else -> 1.00
        }
        
        // Learning mode multiplier
        val learningMult = if (mode == V3BotMode.PAPER || mode == V3BotMode.LEARNING) {
            config.paperLearningSizeMult
        } else {
            1.00
        }
        
        // V3 Confidence Config size multiplier (user-adjustable)
        val v3ConfigMult = try {
            com.lifecyclebot.engine.V3ConfidenceConfig.getSizeMultiplier()
        } catch (e: Exception) {
            1.00
        }
        
        // Final size calculation (includes probe multiplier)
        // V5.0.8365 — ONE uncertainty shrink: the deepest of confidence / probe / liquidity / drawdown / learning / config
        // (boosts kept), not their product (0.40 x 0.50 x 0.40 x 0.50 = 0.04 of base). The caps below still bind.
        val rawSize = tradeable * basePct * com.lifecyclebot.engine.truth.Kelly8365.shrinkThenBoost8365(confMult, probeMult, liqMult, ddMult, learningMult, v3ConfigMult)
        val cappedSize = rawSize.coerceAtLeast(0.0).coerceAtMost(tradeable * config.maxAggressiveSizePct)

        // V5.0.6269 — HARD NO-DUST FLOOR (operator directive:
        // "no stupid dust size trades ffs!"). Op-report V5.0.6268 showed
        // CHILLINU sized at 0.0062 SOL sent to Jupiter which returned
        // ROUTE_FAILED_NO_OPEN_COMMITTED — pump.fun tokens simply have no
        // executable route below ~$5 (~0.03 SOL). Every one of these attempts
        // burns compute, watchlist attention, and Jupiter quota for zero
        // return. Refuse the trade entirely when the stacked size would be
        // dust. This lets the bot wait for higher-conviction / better-liquidity
        // candidates that CAN actually round-trip instead of hemorrhaging
        // routing attempts on tiny probes. PAPER path still allowed to sub-cent
        // sizes because the mock engine can always fill (learning surface).
        // V5.0.6269 → V5.0.6271 evolution.
        //
        // V5.0.6269 rationale: block sub-0.05 SOL live trades outright because
        // Jupiter returned ROUTE_FAILED_NO_OPEN_COMMITTED on the CHILLINU
        // 0.0062 SOL attempt.
        //
        // V5.0.6271 correction after op-report showed only 2 trades in 30 min:
        // the block was TOO aggressive — with a 0.6 SOL wallet, the stacked-
        // multiplier math produces sub-0.05 SOL for every EXECUTE_SMALL
        // conviction band (score<60 / conf<70%), i.e. ~80% of the funnel got
        // hard-blocked and the bot sat idle. The real issue was DUST sent to
        // Jupiter — not the fact that low-conviction candidates were sized
        // conservatively. So promote instead of block: if V3 already said
        // EXECUTE (this candidate passed lane + safety + FDG + confidence
        // gates upstream), snap the size UP to the 0.05 SOL floor so Jupiter
        // gets a routable trade. Sub-dust (essentially zero) still blocks —
        // that only happens on a zero-liq or zero-tradeable input. Confidence
        // and score selectivity remain the operator's responsibility upstream.
        // V5.0.7127 — THE FLOOR IS NOW FLUID AND BALANCE-AWARE.
        //
        // Operator: "the live floor trade size is meant to be fluid and balance
        // aware!"
        //
        // The floor was the constant 0.05 SOL, and on a shrinking wallet it
        // failed in BOTH directions at once:
        //
        //   BLOCKED EVERYTHING. The operator's wallet reached 0.2922 SOL with
        //   per-lane targets of 0.0203-0.0275 SOL. Every candidate therefore
        //   sized below 0.05, needed promotion to 0.05, and the headroom test
        //   below refused it — SMART_SIZER_V3_DUST_BLOCK_NO_HEADROOM_6271 fired
        //   104 times in a 244-second session with EXEC=0. No round trips at all.
        //
        //   AND OVER-SIZED WHEN IT DID FIRE. Promoting to a fixed 0.05 on a
        //   0.29 SOL wallet is 17% of everything in one memecoin position. The
        //   constant was calibrated for a wallet several times larger, so as the
        //   balance fell it silently became a concentration risk right up until
        //   the moment it became a total block.
        //
        // A floor exists for ONE reason: routability. V5.0.6269 recorded it —
        // CHILLINU at 0.0062 SOL got ROUTE_FAILED_NO_OPEN_COMMITTED, and
        // "pump.fun tokens simply have no executable route below ~$5". That is a
        // statement about DOLLARS ON A DEX, not about a SOL constant, so it is
        // now expressed as dollars and converted at the live SOL price. The old
        // 0.05 is kept as the CEILING of the band, so a funded wallet behaves
        // exactly as it does today and nothing about this change loosens sizing
        // for an operator who has capital.
        //
        // Three bounds, each doing one job:
        //   routable minimum — below this a DEX will not fill; sending it burns
        //                      gas for a guaranteed failure
        //   wallet share     — one floor-promoted trade may not exceed a quarter
        //                      of tradeable balance, so a small wallet is never
        //                      concentrated into a single position to satisfy a
        //                      routing minimum
        //   old 0.05 ceiling — unchanged behaviour once the wallet is funded
        //
        // The hard block REMAINS, but now it only fires when the routable
        // minimum genuinely cannot be afforded at a safe concentration. That is
        // a real economic refusal rather than an artefact of a stale constant.
        val solUsd7127 = try {
            com.lifecyclebot.engine.WalletManager.lastKnownSolPrice
        } catch (_: Throwable) { 0.0 }
        // The USD->SOL division goes through the single authority for it.
        // economic_units_scan rejected the first version of this line for doing
        // the divide inline, which was the right call: 7029 omitted this divisor
        // and 7057 inverted it, and a sizing floor is not the place to become the
        // sixth copy. usdToSol returns NaN when the price is unusable, which is
        // the signal to fall back rather than size on a bad number.
        val routableRawSol7127 = try {
            com.lifecyclebot.engine.truth.EconomicUnitInvariant7061
                .usdToSol(LIVE_ROUTABLE_MIN_USD_7127, solUsd7127)
        } catch (_: Throwable) { Double.NaN }
        val routableMinSol7127 = if (routableRawSol7127.isFinite() && routableRawSol7127 > 0.0) {
            routableMinSol7951(routableRawSol7127) // V5.0.7951 — shared with routableCapacityPreflight7224
        } else {
            // V5.0.7142 — A MISSING PRICE MUST NOT INFLATE THE FLOOR.
            //
            // 7127 fell back to LIVE_FLOOR_FALLBACK_SOL_7127 (0.05) here, "the
            // historical constant rather than guessing a cheaper floor we
            // cannot justify". That reasoning is backwards: 0.05 is the LARGEST
            // floor this function can produce, so an unknown SOL price
            // maximised the chance of the hard refusal below. On the operator's
            // 5.0.7140 device that refusal outran the promotion it exists to
            // enable — SMART_SIZER_V3_DUST_BLOCK_NO_HEADROOM_6271=281 against
            // SMART_SIZER_V3_DUST_PROMOTED_6271=139 — on a ~0.3 SOL wallet
            // where 0.05 exceeds a quarter of tradeable the moment open
            // positions take their share.
            //
            // The SOL price is not always loaded when sizing runs:
            // sol_price_refresh is a maintenance task measured at up to 5559ms
            // in the same snapshot, and SOL_PRICE_RESTORED_7042 fires once at
            // boot. So this branch is not an exotic edge; it is every sizing
            // call in the warm-up window.
            //
            // Not knowing the price is an ABSENCE. It justifies declining to
            // shrink the floor, which is what the absolute minimum already is —
            // it does not justify raising it to the ceiling. The absolute
            // minimum is the one value here chosen as the smallest trade that
            // can still route, so it is the honest answer to "how small may
            // this be" when the conversion is unavailable.
            routableMinSol7951(Double.NaN) // V5.0.7951 — price-independent cost floor
        }
        // V5.0.8495 — OPERATOR (1 Nov 2026): "I want the larger floor." PR #71 (8492) set the live floor to the bare
        // routable minimum; the operator rejected that. The live floor is again the larger of the no-dust wallet-percent
        // floor and the LiveConcentrationDoctrine7697 position size (fewer, larger, higher-conviction live fills). Do not
        // revert to routable-minimum-only live sizing; Golden Tape V5_0_8495_live_floor_is_the_larger_floor pins this.
        val liveNoDustFloor6269 = (tradeable * LIVE_FLOOR_WALLET_PCT_7127)
            .coerceIn(routableMinSol7127, LIVE_FLOOR_CEILING_SOL_7127)
        // V5.0.7697 §FEWER_LARGER_HIGHER_CONVICTION — see LiveConcentrationDoctrine7697.
        // The doctrine's position size (tradeable / slots) is the live floor when it is larger. The routable minimum,
        // the share guard (lifted to the same share below) and MAX_POSITION_SOL still bound it.
        val concentrationFloor7697 = if (isLive) try {
            // V5.0.7706 — the doctrine applies the routable minimum itself.
            com.lifecyclebot.engine.truth.LiveConcentrationDoctrine7697.positionSol(tradeable, routableMinSol7127)
        } catch (_: Throwable) { 0.0 } else 0.0
        val liveFloorEff7697 = if (isLive && concentrationFloor7697 > liveNoDustFloor6269) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("LIVE_CONCENTRATION_FLOOR_APPLIED_7697") } catch (_: Throwable) {}
            concentrationFloor7697
        } else liveNoDustFloor6269
        // V5.0.7142 — refuse on the ROUTABLE minimum, clamp on the percentage.
        //
        // 7127's own comment states the intent exactly: "The hard block REMAINS,
        // but now it only fires when the routable minimum genuinely cannot be
        // afforded at a safe concentration." The code did not do that. It tested
        // liveNoDustFloor6269, which is max(tradeable x 10%, routableMin) capped
        // at the ceiling — so a floor inflated by the PERCENTAGE arm, or by the
        // missing-price fallback above, produced the same hard zero as a genuine
        // economic refusal.
        //
        // The two cases are not alike. If the smallest trade that can actually
        // route exceeds a quarter of the wallet, refusing is right: the
        // alternatives are a route that cannot fill or one position holding most
        // of the balance. But if only the percentage arm is too large, the safe
        // answer is the safe share itself — still routable, still concentrated
        // no further than the guard allows, and a trade rather than a silence.
        // V5.0.7218 — divide the wallet by what it can ROUTABLY carry, not by a
        // fixed share chosen without reference to the routing floor. See
        // MAX_CONCENTRATION_SHARE_7218 for the arithmetic and why 25% still
        // governs every funded wallet.
        val routableCapacity7218 = if (routableMinSol7127 > 0.0 && tradeable > 0.0) {
            kotlin.math.floor(tradeable / routableMinSol7127).toInt()
        } else 0
        val shareGuard7218 = if (routableCapacity7218 >= MIN_ROUTABLE_CAPACITY_7218) {
            kotlin.math.min(
                MAX_CONCENTRATION_SHARE_7218,
                kotlin.math.max(LIVE_FLOOR_MAX_WALLET_SHARE_7127, 1.0 / routableCapacity7218),
            )
        } else if (routableCapacity7218 == 1) {
            SINGLE_ROUTABLE_POSITION_SHARE_7399
        } else {
            // V5.0.7948 — capacity 0 is "tradeable below one routable order", not a
            // 25% band (mirrors routableCapacityPreflight7224; 5.0.7947 printed an
            // impossible "25% share cap 0.01045" against a 0.04535 minimum).
            SINGLE_ROUTABLE_POSITION_SHARE_7399
        }
        // V5.0.7697 — the doctrine's share is the guard's floor on a live wallet
        // that can carry two or more routable positions (mirrored in
        // routableCapacityPreflight7224). share() never exceeds 0.50.
        val shareGuardEff7697 = if (isLive && routableCapacity7218 >= MIN_ROUTABLE_CAPACITY_7218) try {
            kotlin.math.max(shareGuard7218, com.lifecyclebot.engine.truth.LiveConcentrationDoctrine7697.share(tradeable))
        } catch (_: Throwable) { shareGuard7218 } else shareGuard7218
        val safeShareCap7142 = tradeable * shareGuardEff7697
        if (isLive && routableCapacity7218 >= 1 && shareGuard7218 > LIVE_FLOOR_MAX_WALLET_SHARE_7127) {
            try {
                com.lifecyclebot.engine.PipelineHealthCollector
                    .labelInc("LIVE_FLOOR_CONCENTRATED_TO_ROUTABLE_CAPACITY_7218")
            } catch (_: Throwable) {}
        }
        // V5.0.7831 — ROUTABILITY IS A CONSTRAINT, NOT PERMISSION TO INCREASE RISK.
        // A live setup must independently justify at least the executable notional.
        // If the risk-sized proposal is below that floor, do not inflate it.
        // V5.0.8180 — a candidate CandidateAdmission8136 admitted on a specific proven edge has justified the routable
        // notional: it is promoted to the floor when the floor fits the concentration cap (LiveRiskPolicy7807 re-proves).
        // V5.0.8188 — and only when the promotion holds AT the floor (MinPromotion8188: loss budget, edge after cost, drawdown).
        // V5.0.8316 — or the lane's free exploration slot (MinPromotion8188.explorationSlotFree8316): the same exception as
        // OrderSizeResolver6441 / MinPromotion8188, so a cold lane's one unproven order can reach the floor; runtimeRefusal8188
        // still re-proves the loss budget AT the floor and LiveRiskPolicy7807 re-proves the open.
        val admitted8180 = isLive && (com.lifecyclebot.engine.truth.AdmissionEdge8180.admittedNow8198(false, candidate.mint, candidate.extraString("lane")) ||
            com.lifecyclebot.engine.truth.MinPromotion8188.explorationSlotFree8316(candidate.extraString("lane"))) &&  // V5.0.8326
            (cappedSize >= liveFloorEff7697 || com.lifecyclebot.engine.truth.MinPromotion8188.runtimeRefusal8188(
                candidate.mint, candidate.extraString("lane"), cappedSize, liveFloorEff7697, candidate.liquidityUsd) == null)
        val promoted8180 = com.lifecyclebot.engine.truth.AdmissionEdge8180.promote8180(admitted8180, cappedSize, liveFloorEff7697, minOf(safeShareCap7142, tradeable))
        val effectiveSize = if (promoted8180 > cappedSize) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SMART_SIZER_V3_ADMITTED_EDGE_PROMOTED_8180") } catch (_: Throwable) {}
            promoted8180
        } else if (isLive && cappedSize > 0.0 && cappedSize < liveFloorEff7697) {
            try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SMART_SIZER_V3_SUB_ROUTABLE_REFUSED_7831")
                com.lifecyclebot.engine.ForensicLogger.lifecycle(
                    "SMART_SIZER_V3_SUB_ROUTABLE_REFUSED_7831",
                    "band=$band conf=$confidence liq=${candidate.liquidityUsd.toInt()} " +
                        "riskSized=${"%.5f".format(cappedSize)} required=${"%.5f".format(liveFloorEff7697)} " +
                        "routableMin=${"%.5f".format(routableMinSol7127)} tradeable=${"%.5f".format(tradeable)} " +
                        "action=no_trade_never_inflate_risk_to_route"
                )
            } catch (_: Throwable) {}
            0.0
        } else cappedSize

        return SizeResult(sizeSol = effectiveSize)
    }
}
