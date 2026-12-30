package com.lifecyclebot.engine

import android.content.Context
import android.content.SharedPreferences
import com.lifecyclebot.data.ConfigStore
import com.lifecyclebot.data.TokenState
import java.util.concurrent.atomic.AtomicBoolean

/**
 * CyclicTradeEngine — Compound a configurable ring starting at $5 USD by cycling it through winning trades.
 *
 * Runtime enablement owns new entries; an open cycle retains its original live/paper book.
 * Capital compounds only from canonical, fee-inclusive whole-position close receipts.
 *
 * The engine picks the highest-scored token from the current watchlist,
 * deploys the ring balance, waits for TP/SL, then re-deploys.
 */
object CyclicTradeEngine {

    private const val TAG = "CyclicTrade"
    private const val PREFS_FILE = "cyclic_trade_prefs"
    private const val RING_SIZE_USD = CyclicCompound9061.DEFAULT_SEED_USD
    @Volatile private var seedUsd9061 = RING_SIZE_USD
    @Volatile private var ringStateValid9061 = true
    @Volatile private var ringFunded9061 = false
    val startingUsd9061: Double get() = seedUsd9061
    // V5.9.451 — TP/SL now adapt (see adaptiveTpSl()). Constants are the
    // default mature-phase levels; bootstrap and loss-streak modes override.
    // V5.9.1227 — this is the $500→$1M compounding lane, not a scalp lane.
    // 500→1,000,000 = 2000×. Over 15-20 successful cycles that requires
    // roughly +47% to +66% per winner. TP is therefore the RUNNER activation
    // line, not a full-exit ceiling.
    private const val DEFAULT_TP_PCT = 65.0
    private const val DEFAULT_SL_PCT = 8.0
    // V5.9.1481 — REVIVAL: floor 62 -> 38. Root cause of the dead cyclic lane:
    // cyclic ranks candidates from the live Solana-network watchlist (the Meme
    // Trader opens ANY Solana mint via TokenState). The filter judges a token on
    // its BLENDED V3 score when present (ts.lastV3Score), else the raw entryScore
    // proxy. lastV3Score is only set on a V3 EXECUTE verdict, so most watchlist
    // mints are judged on raw entryScore, which sits in the 0-30 band pre-verdict
    // (snapshot 5.0.3485). A 62 floor matched ~nothing on that proxy path, so
    // cyclic sat in a permanent 'Scanning… need score >=62' state. 38 restores
    // eligibility; the conviction ranker (score x confidence, line ~443) then
    // picks the highest-conviction Solana mint among survivors. Edge-gate +
    // cold-mode + loss-streak bars still protect the ring downstream.
    private const val MIN_SCORE_TO_ENTER = 38.0
    // V5.9.1492 — starvation-probe tunables. After this many consecutive ticks
    // with no token clearing the floor, take a relaxed probe pick so the ring
    // never freezes. PROBE_MIN_SCORE is the minimal above-noise score a probe
    // candidate must carry (never probes pure-zero dead tokens).
    private const val STARVATION_PROBE_TICKS = 4
    private const val PROBE_MIN_SCORE = 2.0
    // V5.9.1234 — Cyclic was deploying the full ring while cold (e.g. 1W/4L,
    // ring $3, -99% growth). Keep sampling, but stop full-ring gambling until
    // its own curve has proven profitable.
    private const val COLD_MIN_SCORE_TO_ENTER = 48.0  // V5.9.1481: 72 -> 48 (was unreachable vs real score dist; cold still demands a clearly above-median mover)
    private const val COLD_RING_SIZE_MULT = 0.40   // V5.9.1309: was 0.20 — too starved to recover; 40% still de-risks while allowing the ring to climb back
    // V5.9.1376 — EDGE-GATE constants. Once >=20 cycles are sampled, ring
    // deployment is gated on REALIZED edge vs the breakeven WR implied by the
    // active TP/SL geometry. Negative edge => probe-only (5% of ring) so the
    // lane keeps sampling/learning but cannot bleed the compounded principal.
    private const val EDGE_GATE_MIN_CYCLES = 20
    private const val EDGE_PROBE_FRACTION  = 0.05   // normal probe size when edge <= 0
    private const val MELTDOWN_PROBE_FRACTION = 0.01 // 24h report 5.0.3884: CYCLIC n=19 WR=15.8% PnL<0; micro-probe while bleeding
    private const val EDGE_FULL_DEPLOY     = 0.10   // edge (in WR points, e.g. +10pp over breakeven) at which full deploy is authorized
    // V5.9.240: During bootstrap (<40% learning) lower the score floor so the
    // ring engine actually trades while FluidLearningAI is still calibrating.
    // Tokens don't have a reliable lastV3Score yet at that stage — entryScore
    // (raw signal) is used as the proxy. 30 is still a real signal, not noise.
    private const val MIN_SCORE_TO_ENTER_BOOTSTRAP = 28.0  // V5.9.1481: 48 -> 28. Bootstrap must actually sample to climb the maturity curve (doctrine #3 throughput-first); 28 is still a real signal above the 0-20 noise floor.
    private const val COOLDOWN_MS = 30_000L    // 30s between cycles
    // V5.0.8418 — the 90-minute MAX_HOLD_MS (x3 with the runner bypass) is gone: CYCLIC is a scalp lane and its hold
    // ends at the label's final read (CyclicContract8418.HOLD_MS_8418, 60 minutes).

    // V5.9.451 — loss-streak back-off window (user: "needs loop learning
    // and AI assistance symbolic reasoning and sentience etc for more
    // success"). After 3 consecutive losses we pause 5 min and tighten
    // SL / widen TP until the next win.
    private const val LOSS_STREAK_BREAK_COUNT    = 3
    private const val LOSS_STREAK_BREAK_PAUSE_MS = 5 * 60 * 1000L
    @Volatile private var consecutiveLosses: Int = 0
    // V5.9.1492 — STARVATION PROBE. When the strict score floor finds no
    // eligible token for several consecutive ticks (the live PumpPortal flow
    // scores ~0-3 while the floor is 28-48), CYCLIC was returning "Scanning…"
    // forever — 5 lifetime cycles. Every OTHER lane fires via FDG PROBE_ONLY;
    // CYCLIC had no equivalent. This counter triggers a relaxed PROBE pick so
    // the ring keeps sampling (doctrine #3 throughput-first, #86 soft-shape).
    @Volatile private var noEligibleStreak: Int = 0
    // V5.9.696 — Dynamic stop: track high-water pnl per position so profits get locked.
    @Volatile private var positionHighWaterPnlPct: Double = 0.0
    @Volatile private var pauseUntilMs: Long = 0L

    // ── State ─────────────────────────────────────────────────────────────────
    @Volatile var ringBalanceSol: Double = 0.0
        private set
    @Volatile var ringBalanceUsd: Double = RING_SIZE_USD
        private set
    @Volatile var cycleCount: Int = 0
        private set
    // Historical doubling watermark. This is not protected cash or a guaranteed equity floor.
    // Current balance always follows settled net receipts, including losses below an achieved milestone.
    @Volatile var lockedFloorUsd: Double = RING_SIZE_USD
        private set
    @Volatile var milestoneTier: Int = 0   // 0 = initial seed, 1 = twice seed, 2 = four times seed, ...
        private set
    @Volatile var totalPnlSol: Double = 0.0
        private set
    @Volatile var winCount: Int = 0
        private set
    @Volatile var lossCount: Int = 0
        private set
    @Volatile var currentMint: String = ""
    // V5.9.1347 — CYCLIC is the OPPORTUNISTIC COMPOUNDER: it has NO single trade
    // style. It deploys the ring into whatever opportunity the full app toolkit
    // (the V3 spine: ShitCoin/Moonshot/Manipulated/Quality/etc. scorers) rates best
    // for each token RIGHT NOW, and then rides it with THAT lane's exit style. We
    // capture the V3-chosen mode of the held token so the in-position exit logic
    // applies the correct style (a moonshot runs; a scalp scalps) instead of one
    // fixed profile for every token.
    @Volatile var currentMode: String = "STANDARD"
        private set
    @Volatile var currentSymbol: String = ""
        private set
    @Volatile var entryPriceSol: Double = 0.0
        private set
    @Volatile var currentPriceSol: Double = 0.0
        private set
    @Volatile var currentPnlPct: Double = 0.0
        private set
    @Volatile var priceState: String = "WAIT"
        private set
    @Volatile private var entrySizeSol: Double = 0.0
    @Volatile var entryTimeMs: Long = 0L
        private set
    @Volatile var lastCycleEndMs: Long = 0L
        private set
    @Volatile var isInPosition: Boolean = false
        private set
    @Volatile var isRunning: Boolean = false
        private set
    @Volatile var isLiveMode: Boolean = false
        private set
    @Volatile var statusMessage: String = "Idle"
        private set

    private val enabled = AtomicBoolean(false)

    // ── Initialise ─────────────────────────────────────────────────────────────
    fun init(context: Context) {
        val liveHeld=bookPrefs9061(context,true).getBoolean("position_open_9061",false)
        val paperHeld=bookPrefs9061(context,false).getBoolean("position_open_9061",false)
        isLiveMode=when {
            liveHeld && !paperHeld -> true
            paperHeld && !liveHeld -> false
            else -> !ConfigStore.load(context).paperMode
        }
        // Old unscoped preferences remain untouched; they cannot prove a LIVE bankroll.
        // New LIVE/PAPER books each start at the declared seed and compound only their own receipts.
        val prefs = prefs(context)
        fun amount(key:String,default:Double):Double {
            if(prefs.contains(key+"_9061"))return prefs.getString(key+"_9061",null)?.toDoubleOrNull()?:Double.NaN
            return prefs.getFloat(key,default.toFloat()).toDouble()
        }
        ringBalanceSol = amount("ring_balance_sol",0.0)
        ringBalanceUsd = amount("ring_balance_usd",RING_SIZE_USD)
        ringFunded9061 = prefs.getBoolean("ring_funded_9061",ringBalanceSol!=0.0)
        lockedFloorUsd = amount("locked_floor_usd",RING_SIZE_USD)
        milestoneTier  = prefs.getInt("milestone_tier", 0)
        seedUsd9061 = if(prefs.contains("seed_usd_9061")) prefs.getString("seed_usd_9061",null)?.toDoubleOrNull()?:Double.NaN
            else CyclicCompound9061.legacySeed(lockedFloorUsd,milestoneTier) ?: Double.NaN
        cycleCount     = prefs.getInt("cycle_count", 0)
        totalPnlSol    = amount("total_pnl_sol",0.0)
        winCount       = prefs.getInt("win_count", 0)
        lossCount      = prefs.getInt("loss_count", 0)
        consecutiveLosses = prefs.getInt("consecutive_losses_9061",0)
        pauseUntilMs = prefs.getLong("pause_until_9061",0L)
        lastCycleEndMs = prefs.getLong("last_cycle_end_9061",0L)
        isInPosition = prefs.getBoolean("position_open_9061",false)
        currentMint = prefs.getString("position_mint_9061","").orEmpty()
        currentSymbol = prefs.getString("position_symbol_9061","").orEmpty()
        currentMode = prefs.getString("position_style_9061","STANDARD").orEmpty()
        entryTimeMs = prefs.getLong("position_entry_ms_9061",0L)
        entrySizeSol = prefs.getString("position_size_sol_9061",null)?.toDoubleOrNull()?:0.0
        entryPriceSol = prefs.getString("position_price_9061",null)?.toDoubleOrNull()?:0.0
        positionHighWaterPnlPct = prefs.getString("position_highwater_9061",null)?.toDoubleOrNull()?:0.0
        isRunning = isInPosition
        sanitizeRingState("init")
        ErrorLogger.info(TAG, "CyclicTradeEngine initialised | ring=\$${ringBalanceUsd.toInt()} | cycles=$cycleCount")
    }


    private fun sanitizeRingState(source: String) {
        ringStateValid9061 = CyclicCompound9061.validBalances(ringBalanceSol,ringBalanceUsd) &&
            totalPnlSol.isFinite() && (!isInPosition || (currentMint.isNotBlank() && entryTimeMs>0L &&
                entrySizeSol.isFinite() && entrySizeSol>0.0 && entryPriceSol.isFinite() && entryPriceSol>0.0)) &&
            CyclicCompound9061.milestones(seedUsd9061,lockedFloorUsd,milestoneTier,ringBalanceUsd)!=null
        if (ringStateValid9061) return
        // Never invent a new bankroll after a loss, bad restore, or growth beyond a million.
        statusMessage = "Cyclic balance needs reconciliation"
        try { ErrorLogger.warn(TAG, "CYCLIC_RING_RECONCILIATION_REQUIRED_9061 source=$source") } catch (_: Throwable) {}
        try { PipelineHealthCollector.labelInc("CYCLIC_RING_RECONCILIATION_REQUIRED_9061") } catch (_: Throwable) {}
    }

    fun setEnabled(on: Boolean) { enabled.set(on) }
    fun isEnabled(): Boolean = enabled.get()

    data class CandidateOpinion7542(val eligible:Boolean,val score:Int,val confidence:Int,val reason:String)
    fun evaluateCandidate7542(ts:TokenState,isLive:Boolean):CandidateOpinion7542{
        if(!EnabledTraderAuthority.isEnabled(EnabledTraderAuthority.Trader.CYCLIC))return CandidateOpinion7542(false,0,0,"CYCLIC_DISABLED")
        if(isInPosition)return CandidateOpinion7542(false,0,0,"CYCLIC_RING_POSITION_ACTIVE")
        if((ts.position.isOpen && ts.position.isPaperPosition != isLive)||com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.hasOpenMint(ts.mint,if(isLive)"live" else "paper"))return CandidateOpinion7542(false,0,0,"POSITION_ALREADY_OPEN")
        val age=CyclicEntryPolicy8527.observedPriceAgeMs9320(ts.lastPriceUpdate,System.currentTimeMillis())
        if(ts.lastPrice<=0.0||age==null||age>90_000L){try{com.lifecyclebot.engine.truth.CandidateMarkFresh8094.ensureFresh8094(ts)}catch(_:Throwable){};return CandidateOpinion7542(false,0,0,"PRICE_NOT_FRESH")}
        if(!cyclicEntrySellabilityGuard6097(ts,"native_brain_7542",isLive))return CandidateOpinion7542(false,0,0,"SELLABILITY_REJECT")
        if(TokenBlacklist.isBlocked(ts.mint)||MemeLossStreakGuard.isBlocked(ts.mint))return CandidateOpinion7542(false,0,0,"KNOWN_BAD_MINT")
        val score=(ts.lastV3Score?:ts.entryScore.toInt()).coerceIn(0,100);val conf=(ts.lastV3Confidence?:50).coerceIn(0,100)
        val bootstrap=try{com.lifecyclebot.v3.scoring.FluidLearningAI.getLearningProgress()<0.40}catch(_:Throwable){false}
        val baseFloor = scoreFloor8527(bootstrap, cold8527())
        val (badExp, danger) = negativeMemory8527(score)
        val floor = CyclicEntryPolicy8527.memoryFloor8527(baseFloor, badExp, danger)
        if(badExp||danger)try{PipelineHealthCollector.labelInc("CYCLIC_NEGATIVE_EXPECTANCY_SOFT_SHAPE_7547")}catch(_:Throwable){}
        // Raw native scoring does not consume its own later Cortex projection.
        val ok = CyclicEntryPolicy8527.scoreAllows8527(score.toDouble(), baseFloor, badExp, danger)
        val memoryTag=if(badExp||danger)"_MEMORY_SHAPED" else ""
        return CandidateOpinion7542(ok,score,conf,if (ok) "CYCLIC_NATIVE_SCORE_${score}_FLOOR_${floor.toInt()}$memoryTag" else "CYCLIC_SCORE_BELOW_FLOOR_${score}_LT_${floor.toInt()}$memoryTag")
    }

    private fun cold8527(): Boolean {
        val winRate = if (cycleCount > 0) winCount * 100.0 / cycleCount else 0.0
        return cycleCount >= 3 && (winRate < 35.0 ||
            ringBalanceUsd < lockedFloorUsd.coerceAtLeast(seedUsd9061) * 0.80)
    }

    private fun scoreFloor8527(bootstrap: Boolean, cold: Boolean): Double {
        val base = when {
            cold -> COLD_MIN_SCORE_TO_ENTER
            bootstrap -> MIN_SCORE_TO_ENTER_BOOTSTRAP
            else -> MIN_SCORE_TO_ENTER
        }
        val behavior = try { com.lifecyclebot.v3.scoring.BehaviorAI.getEntryThresholdMod().toDouble() }
            catch (_: Throwable) { 0.0 }
        return CyclicEntryPolicy8527.baseFloor8527(base, consecutiveLosses, behavior)
    }

    private fun negativeMemory8527(score: Int): Pair<Boolean, Boolean> {
        val bad = try { ScoreExpectancyTracker.shouldReject("CYCLIC", score) } catch (_: Throwable) { false }
        val danger = try { LosingPatternMemory.stats("CYCLIC", score).let { it.isDangerous && it.meanPnl < 0.0 } }
            catch (_: Throwable) { false }
        return bad to danger
    }

    private fun operatorChoice8527(ts: TokenState): NativeOpportunityPolicy8522.Decision? = try {
        SpecialistBrainBridge7542.opportunityDecision8522(ts.mint, "CYCLIC", token = ts)
    } catch (_: Throwable) { null }

    private fun ringScoreEligible8527(ts: TokenState, baseFloor: Double): Boolean {
        val score = ts.lastV3Score ?: ts.entryScore.toInt()
        val (bad, danger) = negativeMemory8527(score)
        return CyclicEntryPolicy8527.scoreAllows8527(score.toDouble(), baseFloor, bad, danger, operatorChoice8527(ts))
    }

    private fun ringRank8527(ts: TokenState): Double =
        CyclicEntryPolicy8527.rank8527((ts.lastV3Score ?: ts.entryScore.toInt()).toDouble(),
            ts.lastV3Confidence, LaneDispatch8418.cyclicReady8418(ts.mint), operatorChoice8527(ts))

    private data class CyclicPriceVerdict(
        val ok: Boolean,
        val price: Double = 0.0,
        val pnlPct: Double = 0.0,
        val fresh: Boolean = false,
        val reason: String = "",
    )

    /**
     * V5.0.3850 — CYCLIC PRICING AUTHORITY.
     * CYCLIC may not use raw lastPrice, ref, history, or entryPrice fallback as a
     * current price. Use Executor's source-aware resolver, require a fresh feed,
     * and run OpenPnlSanity before any PnL/exit/UI state is published.
     */
    /**
     * V5.0.6097 — CYCLIC sellability entry guard.
     * Report 5.0.6096 showed CYCLIC_HARD_FLOOR_-15 booking at -98%. The
     * stale-price path was already fixed; this is a different failure mode:
     * Cyclic's entry filter checked fresh price/score/blacklists but not basic
     * sellability/safety/liquidity/age. A fixed compounding ring is not the
     * first-minute sniper lane. It must avoid candidates whose next valid mark
     * can gap straight through the universal -15% floor before the next tick.
     */
    private enum class CyclicSellabilityEvidence6567 {
        CONFIRMED_FALSE, UNKNOWN, PROVIDER_UNAVAILABLE, CONFIRMED_TRUE
    }

    /** V5.0.6567 — sellability evidence is four-state. Heuristic absence is
     * never equivalent to confirmed non-sellability; canonical safety/FDG
     * remains the hard authority downstream. */
    private fun cyclicEntrySellabilityGuard6097(ts: TokenState, context: String, isLiveMode: Boolean): Boolean {
        return try {
            val safety = ts.safety
            val liq = ts.lastLiquidityUsd.takeIf { it.isFinite() } ?: 0.0
            val ageMin = CyclicEntryPolicy8527.observedAgeMinutes8527(safety.tokenAgeMinutes,
                try { com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.trueAgeMs(ts) }
                catch (_: Throwable) { null }) ?: Double.NaN
            // V5.0.9894 §CYCLIC_READS_FACTS_NOT_WORDS (R904). Before: UNKNOWN (never a live entry) whenever the safety summary,
            //    name flag, bundle text or a soft penalty contained the word "unverified", the LP lock read 0 % (a pump.fun coin's
            //    LP is answered by the program, 9032, and an established coin is not asked, 9894), or the pool was under $15k
            //    (the lane's own floor is LaneCheatSheet8323.CYCLIC_MIN_LIQ_8323, $5k). Now only facts: the structured hard
            //    block (CONFIRMED_FALSE), an unread price or pool (PROVIDER_UNAVAILABLE), and UNKNOWN for an unread or
            //    under-3-minute age, a fresh launch whose LP lock is unanswered or under 70 %, a 65 %+ top holder, or a pool
            //    under the lane's floor.
            val lpOpen9894 = cyclicLpOpen9894(ts.mint, safety.lpLockPct)
            val providerUnavailable = liq <= 0.0 || ts.lastPrice <= 0.0 || ts.lastPriceSource.isBlank()
            val softUnknown = !ageMin.isFinite() || ageMin in 0.0..3.0 || lpOpen9894 ||
                safety.topHolderPct >= 65.0 || (ts.topHolderPct ?: -1.0) >= 65.0 ||
                liq < com.lifecyclebot.engine.cortex.LaneCheatSheet8323.CYCLIC_MIN_LIQ_8323
            val evidence = when {
                safety.isBlocked || safety.tier == SafetyTier.HARD_BLOCK || safety.hardBlockReasons.isNotEmpty() ->
                    CyclicSellabilityEvidence6567.CONFIRMED_FALSE
                providerUnavailable -> CyclicSellabilityEvidence6567.PROVIDER_UNAVAILABLE
                softUnknown -> CyclicSellabilityEvidence6567.UNKNOWN
                else -> CyclicSellabilityEvidence6567.CONFIRMED_TRUE
            }
            val allowed = if (isLiveMode) evidence == CyclicSellabilityEvidence6567.CONFIRMED_TRUE
                else evidence != CyclicSellabilityEvidence6567.CONFIRMED_FALSE
            val label = "CYCLIC_SELLABILITY_${evidence.name}_6567"
            try {
                val action = CyclicGateEvidence.recent.record(ts.mint, isLiveMode, context, BotRuntimeController.currentGeneration(),
                    System.currentTimeMillis(), ts.lastPriceUpdate, evidence.name, allowed)
                PipelineHealthCollector.labelInc(label)
                ForensicLogger.lifecycle(label,
                    "context=$context symbol=${ts.symbol} mint=${ts.mint} live=$isLiveMode liq=$liq ageMin=${"%.1f".format(ageMin)} tier=${safety.tier} lpLock=${safety.lpLockPct} holder=${safety.topHolderPct} action=$action")
                if (evidence == CyclicSellabilityEvidence6567.CONFIRMED_FALSE)
                    PipelineHealthCollector.labelInc("CYCLIC_SELLABILITY_ENTRY_REJECT_6097")
            } catch (_: Throwable) {}
            allowed
        } catch (_: Throwable) {
            try {
                CyclicGateEvidence.recent.record(ts.mint, isLiveMode, context, BotRuntimeController.currentGeneration(),
                    System.currentTimeMillis(), ts.lastPriceUpdate, "PROVIDER_UNAVAILABLE", !isLiveMode)
                PipelineHealthCollector.labelInc("CYCLIC_SELLABILITY_PROVIDER_UNAVAILABLE_6567")
            } catch (_: Throwable) {}
            !isLiveMode
        }
    }

    /** V5.0.9894 (R904): is the LP lock still an open question for [mint] at [lpLockPct]? Pure core: [lpOpen9894]. */
    private fun cyclicLpOpen9894(mint: String, lpLockPct: Double): Boolean {
        val pumpAnswered = try { com.lifecyclebot.engine.truth.PumpFunCoin9032.lpByConstruction9032(mint) } catch (_: Throwable) { false }
        val asked = try { com.lifecyclebot.engine.truth.LpFreshLaunch9894.applies9894(mint) } catch (_: Throwable) { true }
        return lpOpen9894(pumpAnswered, asked, lpLockPct)
    }

    /** Pure: a pump.fun coin's LP is answered by the program; an established coin is not asked; otherwise under 70 % is open. */
    internal fun lpOpen9894(pumpAnswered: Boolean, lockApplies: Boolean, lpLockPct: Double): Boolean =
        !pumpAnswered && lockApplies && !(lpLockPct.isFinite() && lpLockPct >= 70.0)

    private fun resolveCyclicPrice(
        ts: TokenState,
        executor: Executor,
        entryPrice: Double,
        context: String,
        requireFresh: Boolean = true,
    ): CyclicPriceVerdict {
        val now = System.currentTimeMillis()
        val ageMs = CyclicEntryPolicy8527.observedPriceAgeMs9320(ts.lastPriceUpdate, now)
        val fresh = ageMs != null && ageMs <= 90_000L
        // V5.0.7059 §NOTHING_GOES_STALE_UNPRICED_LOST_OR_EXCLUDED.
        //
        // Operator, after watching this function hold MLKRS for 30m22s on
        // "px=pricing wait | PnL: basis wait | PRICE_STALE_OR_TS_UNKN".
        //
        // THE DISTINCTION THIS FUNCTION WAS MISSING is between a position we
        // ALREADY OWN and a candidate we are deciding whether to buy:
        //
        //   HELD (entryPrice > 0) — the risk is already on. Refusing to price
        //     it does not avoid the risk, it only blinds us to it. The held
        //     branch at the call site `return`s on a failed verdict, so a stale
        //     feed meant the stop-loss, the take-profit and the trailing logic
        //     were evaluated ZERO times for half an hour. Every one of those is
        //     a protection, and the refusal switched all of them off. So a held
        //     position is now ALWAYS priced, through the explicit degradation
        //     ladder in CanonicalMarkResolution7059, and the provenance rides
        //     along in the reason so the caller and the log can see exactly how
        //     firm the number is.
        //
        //   CANDIDATE (entryPrice <= 0) — no risk is on, and declining to open
        //     one on a feed we cannot read loses nothing. Freshness stays a
        //     hard requirement here. That is a safety gate, not data being
        //     thrown away, and it is the one case the operator's rule does not
        //     reach.
        //
        // NOTE ON THE NAME: the caller passes `entryPriceSol`, but line 962
        // assigns it from getActualPricePublic, which is USD-per-token. Both
        // sides of every comparison below are therefore USD-per-token and the
        // ratio is dimensionless. The field is misnamed, not miscomputed —
        // do not "fix" it by converting.
        val held7059 = entryPrice > 0.0
        if (requireFresh && !fresh && !held7059) {
            return CyclicPriceVerdict(false, reason = "PRICE_STALE_OR_TS_UNKNOWN age=${ageMs ?: -1}")
        }
        val rawPrice7059 = try { executor.getActualPricePublic(ts) } catch (_: Throwable) { 0.0 }
            .takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        if (!held7059) {
            val price = rawPrice7059.takeIf { it > 0.0 }
                ?: return CyclicPriceVerdict(false, reason = "PRICE_UNAVAILABLE")
            return CyclicPriceVerdict(true, price = price, fresh = fresh, reason = "OK")
        }
        // V5.0.7245 — stale held pricing cannot drive SL/TP/trail/timeout.
        // Preserve the ring position and wait for a fresh measurement.
        if (!fresh) {
            try {
                PipelineHealthCollector.labelInc("CYCLIC_HELD_STALE_MARK_REFRESH_ONLY_7245")
                ForensicLogger.lifecycle(
                    "CYCLIC_HELD_STALE_MARK_REFRESH_ONLY_7245",
                    "mint=${ts.mint.take(10)} symbol=${ts.symbol} ageMs=${ageMs ?: -1} context=$context action=preserve_ring_position",
                )
            } catch (_: Throwable) {}
            return CyclicPriceVerdict(false, reason = "HELD_MARK_STALE_REFRESH_ONLY_7245 age=${ageMs ?: -1}")
        }
        // Held from here down — a fresh observed mark may drive exits.
        val mark7059 = try {
            com.lifecyclebot.engine.truth.CanonicalMarkResolution7059
                .resolve(ts.position, rawPrice7059, ts.lastMcap)
        } catch (_: Throwable) { null }
        try {
            if (mark7059 != null) {
                com.lifecyclebot.engine.truth.CanonicalMarkResolution7059
                    .noteCorrection(ts.mint, ts.symbol, mark7059, "cyclic/$context")
            }
        } catch (_: Throwable) {}
        // CYCLIC keeps its own entry in `entryPrice` and does not always
        // populate ts.position, so 7059's own last two rungs (which read the
        // Position) can come back empty where CYCLIC still has a basis. Finish
        // the ladder with what this engine holds: the last tick at any age,
        // then the entry itself — a truthful 0%, which is still something a
        // time-stop and a max-hold can act on.
        val price = when {
            mark7059 != null && mark7059.usable -> mark7059.price
            ts.lastPrice.isFinite() && ts.lastPrice > 0.0 -> ts.lastPrice
            else -> entryPrice
        }
        val provenance7059 = when {
            mark7059 != null && mark7059.usable -> mark7059.provenance.name
            ts.lastPrice.isFinite() && ts.lastPrice > 0.0 -> "CYCLIC_LAST_TICK_ANY_AGE"
            else -> "CYCLIC_ENTRY_FLAT"
        }
        val staleSuffix7059 = if (fresh) "" else "/STALE${ageMs ?: -1}"
        try {
            com.lifecyclebot.engine.PipelineHealthCollector
                .labelInc("CYCLIC_HELD_PRICED_7059_$provenance7059")
        } catch (_: Throwable) {}
        val v = try {
            OpenPnlSanity.inspect(
                entryPrice = entryPrice,
                currentPrice = price,
                entrySource = ts.position.entryPriceSource,
                currentSource = ts.lastPriceSource,
                entryPool = ts.position.entryPoolAddress,
                currentPool = ts.lastPricePoolAddr,
                priceBasisRescaled = ts.position.priceBasisRescaled,
                context = "CYCLIC:$context/${ts.symbol}/${ts.mint.take(8)}",
                emit = true,
            )
        } catch (_: Throwable) { OpenPnlSanity.Verdict(false, reason = "INSPECT_THROW") }
        // V5.0.7068 §THE_PNL_MUST_AGREE_WITH_THE_MARKET_CAP.
        //
        // Operator's 5.0.7067 device capture, CARDSc on this lane:
        //
        //   entry e=0.00067738  exit x=0.00167541   → a real 2.47x
        //   journal row         → +27379.0%          i.e. 274.8x
        //   274.8 / 2.47        = 111                ≈ the SOL/USD rate
        //   market cap          = $674,010 on EVERY rung, dead flat
        //
        // Twelve partial rungs in 44 seconds booked ~31.8 SOL against a 0.1207
        // SOL position, on a token whose market cap did not move at all.
        //
        // A price-per-token ratio can be wrong in exactly this way, because it
        // depends on the basis both sides were quoted in. A MARKET CAP RATIO
        // cannot: supply cancels, so curMcap/entryMcap is the position's true
        // multiple no matter who quoted what. When both caps are known it is
        // simply the better measurement, and a flat cap means a flat position —
        // which is the answer that stops this ladder dead.
        //
        // This is NOT a runner clamp (V5.9.1358). A genuine 1000x carries a
        // 1000x market cap and this returns all 1000x of it. It only overrides
        // when the two disagree, and then it prefers the one that cannot be
        // fooled by a basis error.
        val entryMcap7068 = try {
            com.lifecyclebot.engine.truth.MarkBasisReconciler7017.entryMcapOf(ts.position)
        } catch (_: Throwable) { 0.0 }
        val curMcap7068 = ts.lastMcap
        val mcapPnlPct7068 =
            if (entryMcap7068.isFinite() && entryMcap7068 > 0.0 &&
                curMcap7068.isFinite() && curMcap7068 > 0.0
            ) ((curMcap7068 / entryMcap7068) - 1.0) * 100.0 else Double.NaN

        fun reconcilePnl7068(pricePnlPct: Double): Double {
            if (!mcapPnlPct7068.isFinite()) return pricePnlPct
            if (!pricePnlPct.isFinite()) return mcapPnlPct7068
            val priceMult = 1.0 + pricePnlPct / 100.0
            val mcapMult = 1.0 + mcapPnlPct7068 / 100.0
            if (mcapMult <= 0.0 || priceMult <= 0.0) return mcapPnlPct7068
            val ratio = priceMult / mcapMult
            if (ratio in 0.5..2.0) return pricePnlPct
            try {
                com.lifecyclebot.engine.PipelineHealthCollector
                    .labelInc("CYCLIC_PNL_REBASED_ON_MARKET_CAP_7068")
                ForensicLogger.lifecycle(
                    "CYCLIC_PNL_REBASED_ON_MARKET_CAP_7068",
                    "mint=${ts.mint.take(10)} sym=${ts.symbol} ctx=$context " +
                        "pricePnl=${"%.2f".format(pricePnlPct)}% " +
                        "mcapPnl=${"%.2f".format(mcapPnlPct7068)}% " +
                        "entryMcap=${entryMcap7068.toLong()} curMcap=${curMcap7068.toLong()} " +
                        "ratio=${"%.4g".format(ratio)} " +
                        "action=market_cap_is_basis_independent_so_it_wins",
                )
            } catch (_: Throwable) {}
            return mcapPnlPct7068
        }

        if (v.ok) {
            return CyclicPriceVerdict(
                true, price = price, pnlPct = reconcilePnl7068(v.pnlPct), fresh = fresh,
                reason = "OK/$provenance7059$staleSuffix7059",
            )
        }
        // V5.0.7068 §I_CLAIMED_A_CORROBORATION_I_NEVER_CHECKED_FOR.
        //
        // What V5.0.7059 said here: "the mark we are holding has already been
        // placed on the entry's own basis through market cap, so OpenPnlSanity
        // is re-litigating a question that has been answered."
        //
        // It had not been answered. `price` above is whatever
        // CanonicalMarkResolution7059 returned, and that is the RAW TICK
        // whenever the tick and the market cap agree within 3x — provenance
        // TICK_MCAP_AGREED, no reconciliation performed. CARDSc diverged by
        // 2.47x against a flat market cap, sailed under the band, and arrived
        // here as an untouched raw tick. I then waved OpenPnlSanity's objection
        // away on the strength of a correction that had not happened.
        //
        // Before 7059 this branch returned ok=false and the CYCLIC held path
        // returned early, so the partial ladder never ran. That guard was the
        // only thing standing between this basis defect and the ledger, and I
        // removed it while describing it as redundant.
        //
        // The override survives ONLY where the claim is true: a mark this
        // engine actually rebased through market cap (MCAP_RECONCILED) is on
        // the entry's basis by construction, and OpenPnlSanity's source
        // comparison genuinely is stale for it. Everything else keeps the
        // refusal.
        //
        // NOTE ON THE STANDING RULE that nothing goes unpriced: a refusal here
        // no longer blinds the position. `price` is still resolved and still
        // returned, so the stop-loss, the take-profit and the trailing logic
        // all still see a mark — that half of 7059 stands and is why the rule
        // is still honoured. What is refused is the AUTHORITY TO TRADE ON A
        // P&L the basis check rejects. Measuring and acting are different
        // permissions, and merging them is what caused this.
        // THE RULE: there is no acceptable bad price. Either the market cap
        // gives us the true multiple — in which case the P&L is CORRECT, not
        // merely permitted, and the lane trades on it normally — or we have
        // nothing, and nothing is refused outright. There is no third state
        // where a figure the basis check rejected is passed along anyway.
        if (mcapPnlPct7068.isFinite()) {
            try {
                com.lifecyclebot.engine.PipelineHealthCollector
                    .labelInc("CYCLIC_BASIS_REPAIRED_FROM_MARKET_CAP_7068")
            } catch (_: Throwable) {}
            // The mark itself is corrected too, not just the percentage, so
            // nothing downstream re-derives the rejected number from a price
            // that was left wrong. V5.0.7046's lesson: fixing the return value
            // and leaving the field is how a repaired number gets un-repaired.
            val repairedPrice7068 = entryPrice * (1.0 + mcapPnlPct7068 / 100.0)
            return CyclicPriceVerdict(
                true,
                price = if (repairedPrice7068.isFinite() && repairedPrice7068 > 0.0)
                    repairedPrice7068 else price,
                pnlPct = mcapPnlPct7068,
                fresh = fresh,
                reason = "OK/MCAP_REPAIRED_7068/$provenance7059$staleSuffix7059",
            )
        }
        try {
            com.lifecyclebot.engine.PipelineHealthCollector
                .labelInc("CYCLIC_BASIS_REFUSED_NO_MARKET_CAP_7068")
            ForensicLogger.lifecycle(
                "CYCLIC_BASIS_REFUSED_NO_MARKET_CAP_7068",
                "mint=${ts.mint.take(10)} sym=${ts.symbol} ctx=$context " +
                    "entry=$entryPrice tick=$price inspect=${v.reason} " +
                    "entryMcap=$entryMcap7068 curMcap=$curMcap7068 " +
                    "action=basis_rejected_and_no_market_cap_to_repair_it",
            )
        } catch (_: Throwable) {}
        return CyclicPriceVerdict(
            false, price = price, fresh = fresh,
            reason = "BASIS_REJECTED:${v.reason}/$provenance7059$staleSuffix7059",
        )
    }

    // ── Main tick — call every N loops from BotService ─────────────────────────
    fun tick(
        context: Context,
        tokens: Map<String, TokenState>,
        executor: Executor,
        wallet: com.lifecyclebot.network.SolanaWallet?,
        walletSol: Double
    ) {
        val cfg = ConfigStore.load(context)
        // V5.0.6566 — central runtime plan owns enablement. A tick may never
        // resurrect a trader that BotService intentionally disabled.
        if (!enabled.get() && !isInPosition) {
            try { PipelineHealthCollector.labelInc("CYCLIC_TICK_SKIPPED_DISABLED_6566") } catch (_: Throwable) {}
            LaneDispatch8418.noteCyclicRing8418(null, "CYCLIC_RING_DISABLED")  // V5.0.8418 — a qualified candidate ends by name
            return
        }

        // Determine live vs paper
        val treasuryUsd = TreasuryManager.treasuryUsd
        // Unknown SOL/USD cannot seed or advance the ring; held exits still run.
        val solPrice = SolUsd8418.liveOrNull() ?: Double.NaN
        // V5.9.772 EMERGENT MEME — treasury must respect the GLOBAL trade
        // mode. Operator forensic 22:54 (V5.9.771) showed treasury firing
        // PAPER buys while the bot was in LIVE mode, polluting live state
        // ("treasury still continues to buy when the bot is in live mode
        // making paper trades also polluting live trading with its
        // balance"). Root cause: the prior `isLiveMode` formula only
        // looked at the cyclic-specific flags + treasury threshold, never
        // at `cfg.paperMode`. Now:
        //   global PAPER   → cyclic MUST be paper (skip live entirely)
        //   global LIVE    → cyclic MUST be live; if not opted-in, skip
        //                    the cycle rather than firing a paper trade
        //                    that bleeds into the live UI/risk.
        val globalLive = !cfg.paperMode
        // V5.9.1405 — CYCLIC is an autonomous participant, not an optional bolt-on.
        // Do not skip the cycle just because cyclic-specific live toggles/treasury
        // thresholds are off. In global LIVE it participates as live; in PAPER it
        // participates as paper. Wallet/balance/FDG/TradeAuthorizer/hard-floor are
        // the safety rails. The lane must trade to learn and pivot.
        // An owned position keeps its original book even if the operator changes the global mode.
        if (!isInPosition && isLiveMode != globalLive) {
            save(context)
            init(context)
        }

        // Compute ring size in SOL
        if (ringStateValid9061 && !ringFunded9061 && ringBalanceSol == 0.0 && ringBalanceUsd > 0.0) {
            if (!solPrice.isFinite()) { SolUsd8418.refuse("CYCLIC_RING_SIZE"); return }
            ringBalanceSol = ringBalanceUsd / solPrice
            ringFunded9061 = true
            save(context)
        }

        // ── 1. In position — check TP/SL/timeout ──────────────────────────────
        if (isInPosition && currentMint.isNotBlank()) {
            LaneDispatch8418.noteCyclicRing8418(currentMint, "CYCLIC_RING_HOLDING")  // V5.0.8418 — the ring holds one coin at a time
            // A generic exit may already have closed the lot. Settle it before requiring any current price.
            if (settleCycle9061(context,"CANONICAL_CLOSE",solPrice)) return
            val ts = tokens[currentMint]
            if (ts == null) {
                // V5.0.7246 — scanner/watchlist eviction is NOT an ownership event.
                // Canonical held inventory remains authoritative; the held-position
                // refresh path will rehydrate a projection without Cyclic clearing
                // its local economic state.
                val stillHeld7246 = try {
                    com.lifecyclebot.engine.HeldPositionSupervisor7246.isHeld(currentMint)
                } catch (_: Throwable) { true }
                if (stillHeld7246) {
                    statusMessage = "⏸️ Cyclic holding $currentSymbol: projection refresh"
                    priceState = "HELD_PROJECTION_REFRESH"
                    try {
                        PipelineHealthCollector.labelInc("CYCLIC_HELD_WATCHLIST_EVICTION_PRESERVED_7246")
                        ForensicLogger.lifecycle(
                            "CYCLIC_HELD_WATCHLIST_EVICTION_PRESERVED_7246",
                            "mint=${currentMint.take(10)} symbol=$currentSymbol action=preserve_ring_wait_for_held_refresh",
                        )
                    } catch (_: Throwable) {}
                    return
                }
                // Only a confirmed absence from canonical held inventory can release
                // stale local Cyclic state.
                statusMessage = "Cyclic waiting for canonical close receipt"
                return
            }
            // V5.9.1359 — STALE-FEED & HARD-FLOOR PROTECTION (root cause of the
            // cyclic -98% bleed). PRE-FIX: `lastPrice.takeIf { it > 0 } ?: return`
            // bailed the WHOLE tick whenever the held token's price feed went
            // quiet — so the SL/TP/-15% checks never ran. Thin meme tokens drop
            // off the active scanner fast; the position then rode BLIND until a
            // late tick finally landed showing the token had already rugged
            // (-98%). A frozen feed on a held meme is itself a danger signal, not
            // a reason to wait. Now: if price is missing OR stale (>90s since last
            // update), FORCE-CLOSE at last-known pnl instead of riding blind.
            val nowTickMs = System.currentTimeMillis()
            val priceAgeMs = ts.lastPriceUpdate.takeIf { it > 0L }?.let { (nowTickMs - it).coerceAtLeast(0L) }
            val STALE_FEED_MS = 90_000L
            val priceVerdict = resolveCyclicPrice(ts, executor, entryPriceSol, "held", requireFresh = true)
            if (!priceVerdict.ok) {
                val ageText = priceAgeMs?.let { "${it}ms" } ?: "unknown"
                currentPriceSol = 0.0
                currentPnlPct = 0.0
                priceState = priceVerdict.reason
                statusMessage = "⏸️ Cyclic holding $currentSymbol: pricing wait (${priceVerdict.reason.take(48)})"
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CYCLIC_PRICE_AUTHORITY_WAIT") } catch (_: Throwable) {}
                // Preserve the legacy timestamp-specific marker for reports/tests, but route it through
                // the new authority wait path instead of the old Long.MAX stale force-close behavior.
                if (priceVerdict.reason.contains("TS_UNKNOWN") || ageText == "unknown") {
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CYCLIC_PRICE_TS_UNKNOWN_WAIT") } catch (_: Throwable) {}
                }
                try { ForensicLogger.lifecycle("CYCLIC_PRICE_AUTHORITY_WAIT", "mint=${ts.mint.take(10)} symbol=${ts.symbol} reason=${priceVerdict.reason} entry=$entryPriceSol raw=${ts.lastPrice} source=${ts.lastPriceSource} age=$ageText") } catch (_: Throwable) {}
                return
            }
            val currentPrice = priceVerdict.price
            val pnlPct = priceVerdict.pnlPct
            currentPriceSol = currentPrice
            currentPnlPct = pnlPct
            priceState = if (priceVerdict.fresh) "FRESH" else "STALE"

            // V5.9.1359 — UNCONDITIONAL HARD FLOOR (standing operator rule:
            // -15% hard SL on ALL open positions, no exceptions). The mode SL
            // (adaptiveTpSl, 8-12%) normally fires first, but loss-streak
            // overlays and runner trails could let an edge case slip; this is the
            // absolute backstop. Fires before any other exit decision.
            // V5.0.8418 — the hard floor every other position gets (ExitDoctrine8169: 15%, wider only once earned).
            if (pnlPct <= -CyclicContract8418.hardFloorMag8418(ts)) {
                try { ErrorLogger.warn(TAG, "🛑 HARD_FLOOR_15 $currentSymbol @ ${"%+.1f".format(pnlPct)}% → force-close") } catch (_: Throwable) {}
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CYCLIC_HARD_FLOOR_15") } catch (_: Throwable) {}
                closeCycle(context, ts, executor, wallet, walletSol, pnlPct, "HARD_FLOOR_-15", solPrice)
                return
            }

            val (tpPct, slPct) = scalpTpSl8418(ts)  // V5.0.8418 — CYCLIC's scalp contract, not the routed mode's
            val holdMs = System.currentTimeMillis() - entryTimeMs

            // V5.9.696 — Dynamic profit lock (ratchet).
            // Once a position reaches a profit threshold, lock in a floor so
            // gains can't fully evaporate. High-water tracking + ratchet tiers.
            if (pnlPct > positionHighWaterPnlPct) { positionHighWaterPnlPct = pnlPct; save(context) }

            // V5.9.898 — RUNNER MODE for the $500→$1M ring.
            // PRE-FIX: hitTP at +15% closed the ENTIRE ring, capping every
            // winner at exactly +15%. A token that ran to +50% / +100% was
            // exited at +15%. That mathematically forbids the compounding
            // path to $1M because EV/cycle is bounded by TP regardless of
            // runner availability.
            //
            // FIX: once we're past TP, ENTER RUNNER MODE — don't close on
            // TP hit, instead RATCHET the profit floor higher. The ring
            // only exits when the runner gives back N% from high-water,
            // letting +50%/+100% moves actually contribute.
            //
            // Trail config (chosen conservatively):
            //   HW ≥ 15%:  floor at +8%      (lock 8 of the 15)
            //   HW ≥ 25%:  floor at +15%     (lock the original TP)
            //   HW ≥ 40%:  floor at +25%
            //   HW ≥ 60%:  floor at +40%
            //   HW ≥ 100%: floor at +70%
            //   HW ≥ 200%: floor at HW*0.70  (continuous 30% trail)
            //
            // If pnlPct ever falls below the active floor → close as
            // RUNNER_TRAIL_<floor>. Otherwise keep riding.
            //
            // Sub-TP profit-lock cascade (V5.9.696 + tightened V5.9.898):
            //   HW ≥ 10%: floor +3% (was: same)
            //   HW ≥  8%: floor +1% (NEW — between 6 and 10 there was a gap)
            //   HW ≥  6%: floor  0% (was: same)
            //   HW ≥  4%: floor -1% (was: same)
            //   HW ≥  2%: floor -3% (NEW — tighten on early gains)
            // V5.0.8555 §LANE_SWEEP — PAPER (until proven): the sub-10 % floors (+1 / 0 / -1 / -3 %) bank net losses at a
            // 1.6-2.8 % round trip (FIELD_MANUAL §8.4); paper locks only at cost + 1 % (LaneSweep8555) once the peak reached +8 %.
            val paper8555 = !isLiveMode
            val lockMin8555 = com.lifecyclebot.engine.truth.LaneSweep8555.PAPER_PROFIT_EXIT_MIN_PCT
            val runnerFloor: Double? = when {
                paper8555 && positionHighWaterPnlPct >= 8.0 && positionHighWaterPnlPct < 15.0 -> lockMin8555
                paper8555 && positionHighWaterPnlPct < 8.0 -> null
                positionHighWaterPnlPct >= 200.0 -> positionHighWaterPnlPct * 0.70
                positionHighWaterPnlPct >= 100.0 -> 70.0
                positionHighWaterPnlPct >= 60.0  -> 40.0
                positionHighWaterPnlPct >= 40.0  -> 25.0
                positionHighWaterPnlPct >= 25.0  -> 15.0
                positionHighWaterPnlPct >= 15.0  -> 8.0
                positionHighWaterPnlPct >= 10.0  -> 3.0
                positionHighWaterPnlPct >= 8.0   -> 1.0
                positionHighWaterPnlPct >= 6.0   -> 0.0
                positionHighWaterPnlPct >= 4.0   -> -1.0
                positionHighWaterPnlPct >= 2.0   -> -3.0
                else                              -> null
            }
            val inRunnerMode = positionHighWaterPnlPct >= tpPct

            // V5.9.898 — timeout BYPASS for runners.
            // Pre-fix: any cycle that hadn't TP'd by 90min closed regardless
            // of trajectory. A +12% position at minute 89 still in uptrend
            // would close at TIMEOUT for less than TP. That penalises the
            // exact runners we need for compounding.
            //
            // Bypass rule: skip timeout while HW ≥ TP*0.6 AND pnl ≥ HW*0.7
            // (still close to high-water → trend intact). Hard ceiling at
            // 3× the max hold to prevent zombies.
            // V5.0.8418 — a scalp lane: the hold ends at the label's final read (CyclicContract8418), no runner extension.
            val timedOut = CyclicContract8418.holdEnded8418(holdMs)

            val floorBreached = runnerFloor != null && pnlPct < runnerFloor
            val hitSL    = pnlPct <= -slPct

            val exitReason: String? = when {
                floorBreached && inRunnerMode ->
                    "RUNNER_TRAIL_${runnerFloor!!.toInt()}_HW${positionHighWaterPnlPct.toInt()}"
                floorBreached ->
                    "PROFIT_LOCK_${positionHighWaterPnlPct.toInt()}PCT_HW"
                pnlPct <= -slPct -> "SL"
                timedOut         -> "TIMEOUT_HW${positionHighWaterPnlPct.toInt()}"
                else              -> null
            }

            val modeTag = if (inRunnerMode) "🚀RUN" else "TP${tpPct.toInt()}/SL${slPct.toInt()}"
            statusMessage = "IN: $currentSymbol | PnL: ${"%+.1f".format(pnlPct)}% | HW:+${positionHighWaterPnlPct.toInt()}% | $modeTag | ${if (isLiveMode) "LIVE" else "PAPER"}"

            if (exitReason != null) {
                closeCycle(context, ts, executor, wallet, walletSol, pnlPct, exitReason, solPrice)
            }
            return
        }

        if (!ringStateValid9061 || ringBalanceSol <= 0.0) {
            statusMessage = "Cyclic balance needs reconciliation or funding"
            return
        }
        // ── 2. Not in position — cooldown + loss-streak-pause check ───────────
        val now = System.currentTimeMillis()
        if (now < pauseUntilMs) {
            val remainingSec = (pauseUntilMs - now) / 1000
            statusMessage = "🧠 WR brake active ${remainingSec}s — continuing at shaped size/score (no lane pause)"
            // V5.9.1405 — no lane pause. The loss-streak state may shape score/size
            // below, but CYCLIC must keep sampling so it can recover and learn.
        }
        val sinceLastCycle = now - lastCycleEndMs
        if (sinceLastCycle < COOLDOWN_MS) return

        // ── 2a. V5.9.451 — SENTIENCE + SYMBOLIC + PERSONALITY veto stack ──────
        // User: "needs the loop learning and AI assistance symbolic reasoning
        // and sentience etc for more success".
        try {
            // Personality filter — if user told the bot to avoid e.g. memes in chat,
            // skip the cycle entirely while personality says no.
            if (SentienceHooks.shouldFilterByPersonality("CYCLIC", "spot")) {
                statusMessage = "🧠 Personality filter: paused by user intent"
                return
            }
        } catch (_: Throwable) {}

        // ── 3. Pick best token ────────────────────────────────────────────────
        // V5.9.240: Use a lower score floor during bootstrap.
        // V5.9.451: ALSO tighten the floor if we're on a loss streak — the
        // loop-learning + sentience feedback into entry quality.
        val isBootstrapPhase = try {
            com.lifecyclebot.v3.scoring.FluidLearningAI.getLearningProgress() < 0.40
        } catch (_: Exception) { false }
        val cyclicCold = cold8527()
        val effectiveMinScore = scoreFloor8527(isBootstrapPhase, cyclicCold)
        val best = tokens.values
            .filter { ts ->
                !(ts.position.isOpen && ts.position.isPaperPosition != isLiveMode)
                    && !com.lifecyclebot.engine.truth.CanonicalMintOccupancyRegistry6464.isOpen(if (isLiveMode) "live" else "paper", ts.mint)
                    && !com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.hasOpenMint(ts.mint, if (isLiveMode) "live" else "paper")
                    && resolveCyclicPrice(ts, executor, 0.0, "candidate", requireFresh = true).ok
                    && cyclicEntrySellabilityGuard6097(ts, "candidate", isLiveMode)
                    && ringScoreEligible8527(ts, effectiveMinScore)
                    && ts.mint != currentMint   // don't immediately re-enter same token
                    // V5.9.451 — TokenBlacklist + MemeLossStreakGuard respect.
                    // The ring cycles $500 through trades, it should respect
                    // every guard the main bot uses so a known-bad setup
                    // can't bleed the ring.
                    && !TokenBlacklist.isBlocked(ts.mint)
                    && !MemeLossStreakGuard.isBlocked(ts.mint)
            }
            // ── V5.9.1347 — RANK BY TOOL-VALIDATED CONVICTION, not raw momentum ──
            // The old ranking was maxByOrNull { lastV3Score + entryScore } — pure
            // momentum, which just picks the most-pumped token. But every token on
            // the watchlist already carries the FULL V3 verdict from the app toolkit:
            // lastV3Score (the blended lane scorer's score) AND lastV3Confidence (how
            // sure the chosen lane is). As the opportunistic compounder, CYCLIC should
            // deploy into the highest-CONVICTION opportunity — score weighted by the
            // chosen lane's confidence — so a 70-score the toolkit is sure about beats
            // an 80-score it's shaky on. Falls back to raw score when confidence is
            // absent (older/bootstrap tokens) so the ring is never starved.
            // V5.0.8418 — among the coins that pass every ring filter, the ones CYCLIC's own native brain qualified (READY) go first.
            .maxByOrNull { ts -> ringRank8527(ts) }
            ?: run {
                // V5.9.1492 — STARVATION PROBE FALLBACK. No token cleared the strict
                // floor this tick. Rather than freeze at "Scanning…" indefinitely
                // (the dead-CYCLIC bug — only 5 lifetime cycles), count the miss and,
                // once we've been starved for STARVATION_PROBE_TICKS in a row, take
                // the single highest-conviction available token at a PROBE-relaxed
                // floor. The edge-gated ring deployment below (V5.9.1376) already
                // collapses size to a true probe fraction on negative realized edge,
                // so a low-score probe risks minimal ring capital while keeping the
                // CYCLIC learning bucket maturing. Mirrors the PROBE_ONLY path every
                // other lane already has. NEVER bypasses blacklist / loss-streak /
                // physical guards; the same negative-memory floor is applied to the probe.
                noEligibleStreak++
                LaneDispatch8418.noteCyclicRing8418(null, "CYCLIC_RING_BELOW_RING_FILTERS")  // V5.0.8418
                if (noEligibleStreak < STARVATION_PROBE_TICKS) {
                    statusMessage = "Scanning… (need score ≥${effectiveMinScore.toInt()}${if (cyclicCold) " [COLD]" else if (isBootstrapPhase) " [BOOT]" else ""}${if (consecutiveLosses > 0) " +${consecutiveLosses}L" else ""}) probe in ${STARVATION_PROBE_TICKS - noEligibleStreak}"
                    return
                }
                // Probe floor: a clearly-above-noise but reachable score. Honour all
                // hard guards; require a real (non-zero) price and a minimal score so
                // we never probe pure-zero dead tokens.
                val probeFloor = PROBE_MIN_SCORE
                val probePick = tokens.values
                    .filter { ts ->
                        !(ts.position.isOpen && ts.position.isPaperPosition != isLiveMode)
                            && !com.lifecyclebot.engine.truth.CanonicalMintOccupancyRegistry6464.isOpen(if (isLiveMode) "live" else "paper", ts.mint)
                            && !com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.hasOpenMint(ts.mint, if (isLiveMode) "live" else "paper")
                            && resolveCyclicPrice(ts, executor, 0.0, "probe", requireFresh = true).ok
                            && cyclicEntrySellabilityGuard6097(ts, "probe", isLiveMode)
                            && ringScoreEligible8527(ts, probeFloor)
                            && ts.mint != currentMint
                            && !TokenBlacklist.isBlocked(ts.mint)
                            && !MemeLossStreakGuard.isBlocked(ts.mint)
                    }
                    .maxByOrNull { ts -> ringRank8527(ts) }
                if (probePick == null) {
                    statusMessage = "Scanning… (no probe candidate ≥${probeFloor.toInt()} either)"
                    return
                }
                try {
                    com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CYCLIC_STARVATION_PROBE")
                    ForensicLogger.lifecycle(
                        "CYCLIC_STARVATION_PROBE",
                        "symbol=${probePick.symbol} score=${probePick.lastV3Score ?: probePick.entryScore.toInt()} starvedTicks=$noEligibleStreak floorWas=${effectiveMinScore.toInt()} probeFloor=${probeFloor.toInt()} — relaxed pick (edge-gated size below)"
                    )
                } catch (_: Throwable) {}
                noEligibleStreak = 0
                probePick
            }

        // ── 3a. V5.9.451 — ChopFilter (phase/source) — skip the known chop pool.
        try {
            val src = best.source.uppercase()
            val phase = best.phase.lowercase()
            if (src in setOf("DEX_BOOSTED", "DEX_TRENDING", "DEX_PROFILES") &&  // V5.0.8633 — profiles under its own name
                phase in setOf("early_unknown", "pre_pump", "unknown", "scanning", "idle")) {
                val gate = 50 + ChopFilter.chopPenalty()
                val tokenScore = (best.lastV3Score ?: best.entryScore.toInt())
                if (tokenScore < gate) {
                    statusMessage = "🔪 ChopFilter: ${best.symbol} score=$tokenScore < $gate (src=$src phase=$phase)"
                    return
                }
            }
        } catch (_: Throwable) {}

        // V5.9.1492 — a token WAS selected (strict or probe) → clear starvation.
        noEligibleStreak = 0
        LaneDispatch8418.noteCyclicRing8418(best.mint, "CYCLIC_RING_TOOK_OTHER")  // V5.0.8418 — the ring takes one coin per tick
        // ── 4. Enter cycle ─────────────────────────────────────────────────────
        var ringDesiredSol = if (cyclicCold) (ringBalanceSol * COLD_RING_SIZE_MULT) else ringBalanceSol

        // ══════════════════════════════════════════════════════════════════
        // V5.9.1376 — EDGE-GATED RING DEPLOYMENT (the real CYCLIC bleed fix).
        //
        // ROOT CAUSE of the -4350 SOL CYCLIC bleed: this is a FULL-BANKROLL
        // (or 40%-of-bankroll while "cold") deploy on EVERY cycle. With the
        // meme spine's realized WR (~6-9%), deploying a large fraction of the
        // ring into a NEGATIVE-expectancy edge is geometric ruin BY DESIGN — no
        // amount of intelligence downstream can rescue a sizing policy that bets
        // the bankroll into a coin-flip-or-worse. E[Δring] = f · ring ·
        // (WR·avgWin − (1−WR)·avgLoss); when that bracket is negative the ring
        // decays every cycle. The old "cyclicCold<35% WR → ×0.40" brake was far
        // too weak: at 8% WR it still bleeds ~4%/cycle.
        //
        // FIX (Kelly-correct, fail-open): once the lane has a meaningful sample
        // (>=20 closed cycles), measure its REALIZED per-cycle edge from the
        // engine's own persisted counters. If the edge is negative, collapse the
        // deployment to a true PROBE fraction (keep sampling to LEARN, but stop
        // bleeding the compounded principal). As the measured edge turns
        // positive, scale the ring back up proportional to the edge — so the
        // compound engine only goes full-size once it has EARNED a real edge.
        // Learning is untouched: we still enter and journal every probe, so the
        // CYCLIC bucket keeps maturing.
        run {
            try {
                val n = cycleCount
                // V5.9.1420 — CLOSE THE 0-20 CYCLE SIZING BLIND SPOT (operator:
                // "cyclic ... shouldn't bleed ... fix it at the source").
                // ROOT CAUSE of the live -15% floor hits on 2-6 SOL CYCLIC entries:
                // the edge-gate below only engaged at n>=20, and the cyclicCold brake
                // only at n>=3 && wr<35%. In the 3-20 cycle window an unproven ring
                // could deploy the FULL balance into a negative-EV meme entry and eat
                // a hard-floor stop — geometric ruin before the lane ever earned the
                // right to size up. FIX: until the lane has EARNED >=20 closed cycles
                // of edge data, it is UNPROVEN and must deploy at probe size only.
                // Full-ring deployment is the REWARD for proven edge, never the
                // default. Learning is untouched — we still enter and journal every
                // probe, so the CYCLIC bucket keeps maturing toward the edge-gate.
                if (n < EDGE_GATE_MIN_CYCLES) {
                    val wrPctNow = if (n > 0) winCount * 100.0 / n.toDouble() else 100.0
                    val meltdown = n >= 10 && (wrPctNow < 20.0 || totalPnlSol < 0.0)
                    val probeFrac = if (meltdown) MELTDOWN_PROBE_FRACTION else EDGE_PROBE_FRACTION
                    ringDesiredSol = (ringBalanceSol * probeFrac)
                    try { ErrorLogger.info(TAG, "CYCLIC UNPROVEN: cycle $n/$EDGE_GATE_MIN_CYCLES wr=${"%.1f".format(wrPctNow)} pnl=${"%.3f".format(totalPnlSol)} → PROBE ${(probeFrac*100).toInt()}% ring (sampling to earn edge; no full deploy until proven)") } catch (_: Throwable) {}
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc(if (meltdown) "CYCLIC_MELTDOWN_MICRO_PROBE" else "CYCLIC_UNPROVEN_PROBE") } catch (_: Throwable) {}
                }
                if (n >= EDGE_GATE_MIN_CYCLES) {
                    // V5.9.1423 — REALIZED-PnL EDGE GATE (operator: "cyclic ...
                    // should be pivoting learning if its losing ... shouldn't bleed").
                    // ROOT CAUSE of the persistent CYCLIC bleed even after the 1420
                    // unproven-probe guard: the old edge formula compared WR against a
                    // breakevenWr implied by adaptiveTpSl()'s ASPIRATIONAL geometry. On
                    // a loss streak adaptiveTpSl returns TP>=80/SL<=6 (fantasy targets
                    // the trades almost never hit), so breakevenWr collapsed to ~7%.
                    // An 8% realized WR then read as a POSITIVE edge and authorized a
                    // near-full ring deploy into a lane that was empirically bleeding
                    // (n=15, 1W/11L, -15% floor hits on 1.2 SOL). The model lied because
                    // its TP was a fantasy. FIX: gate on REALIZED net P&L, the only
                    // honest signal. If the ring's persisted totalPnlSol is negative over
                    // its lifetime cycles, it is bleeding by definition — collapse to a
                    // probe and keep sampling until realized edge actually turns positive.
                    val wr = winCount.toDouble() / n.toDouble()
                    val realizedPnlPerCycle = totalPnlSol / n.toDouble()
                    // Net edge proxy: realized SOL P&L per cycle, normalized by the ring
                    // notional so it reads as a per-cycle return fraction.
                    val ringNotional = ringBalanceSol.coerceAtLeast(0.001)
                    val realizedEdge = realizedPnlPerCycle / ringNotional   // >0 ⇒ the ring is actually growing
                    val (tpA, slA) = adaptiveTpSl(currentMode)
                    val breakevenWr = (slA / (tpA + slA)).coerceIn(0.05, 0.95)
                    val wrEdge = wr - breakevenWr
                    // AND-gate: deploy full only when BOTH realized P&L is positive AND
                    // WR clears its (optimistic) breakeven. Either one negative ⇒ throttle.
                    val edge = if (totalPnlSol <= 0.0) minOf(realizedEdge, wrEdge) else wrEdge
                    when {
                        totalPnlSol <= 0.0 || edge <= 0.0 -> {
                            // Empirically bleeding (negative realized P&L) or negative WR
                            // edge — PROBE ONLY. Sample to learn/pivot, never bleed.
                            val meltdown = (wr * 100.0) < 20.0 || totalPnlSol < 0.0
                            val probeFrac = if (meltdown) MELTDOWN_PROBE_FRACTION else EDGE_PROBE_FRACTION
                            ringDesiredSol = (ringBalanceSol * probeFrac)
                            try { ErrorLogger.warn(TAG, "CYCLIC EDGE-GATE: realizedPnL=${"%.3f".format(totalPnlSol)} SOL over $n cycles (wr=${(wr*100).toInt()}% vs breakeven=${(breakevenWr*100).toInt()}%) → PROBE ${(probeFrac*100).toInt()}% ring (bleeding — sampling to pivot, not betting principal)") } catch (_: Throwable) {}
                            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CYCLIC_EDGE_GATE_PROBE") } catch (_: Throwable) {}
                        }
                        edge < EDGE_FULL_DEPLOY -> {
                            // Thin positive edge — scale deployment proportionally between
                            // probe and full as edge climbs from 0 → EDGE_FULL_DEPLOY.
                            val frac = (EDGE_PROBE_FRACTION + (edge / EDGE_FULL_DEPLOY) * (1.0 - EDGE_PROBE_FRACTION)).coerceIn(EDGE_PROBE_FRACTION, 1.0)
                            ringDesiredSol = (ringDesiredSol * frac).coerceAtLeast(ringBalanceSol * EDGE_PROBE_FRACTION)
                            try { ErrorLogger.info(TAG, "🪙📈 CYCLIC EDGE-GATE: thin edge=${(edge*100).toInt()}pp → ring×${"%.2f".format(frac)} (earning back to full)") } catch (_: Throwable) {}
                        }
                        else -> {
                            // Proven edge — deploy as computed (cold-brake/calibration still apply below).
                            try { ErrorLogger.info(TAG, "🪙✅ CYCLIC EDGE-GATE: proven edge=${(edge*100).toInt()}pp → full deploy authorized") } catch (_: Throwable) {}
                        }
                    }
                }
            } catch (_: Throwable) { /* fail-open: leave ringDesiredSol as-is */ }
        }
        // V5.9.1305 — calibration-aware shrink on the ring deployment for proven
        // net-negative CYCLIC score bands (composes with the 1301 self-reject and
        // the 1304 wallet cap below). Keyed on the SAME "CYCLIC" bucket CYCLIC
        // records under. Soft-shape, fail-open.
        try {
            val cycScore = (best.lastV3Score ?: best.entryScore.toInt())
            val calMult = com.lifecyclebot.engine.ScoreExpectancyTracker.calibrationSizeMult("CYCLIC", cycScore)
            if (calMult < 1.0) {
                ringDesiredSol *= calMult
                ErrorLogger.info(TAG, "🪙✨ CYCLIC CALIBRATION_SHRINK ${best.symbol} | band=S$cycScore ring×$calMult (net-negative band)")
            }
        } catch (_: Throwable) { /* fail-open */ }
        ringDesiredSol = ringDesiredSol.coerceAtMost(ringBalanceSol)

        // V5.9.1309 — WALLET CAP IS LIVE-ONLY (CRITICAL COMPOUNDING FIX).
        // 1304 capped every CYCLIC entry at 20% of the shared wallet to stop the
        // ring hogging LIVE capital from the other 7 lanes. But in PAPER mode the
        // ring is a SELF-CONTAINED VIRTUAL $500→$1M sandbox: paperBuy debits NO
        // shared balance (verified — paper positions are virtual, P&L per-token).
        // So in paper the cap did pure harm: ring wanted to deploy its full $386
        // but got throttled to 20% of the tiny $76 paper wallet (~$15/cycle),
        // making compounding MATHEMATICALLY IMPOSSIBLE — the worst bleeder on the
        // board (-22.8% growth, WR 0%). The ring MUST deploy its full balance each
        // cycle; that IS compounding. Apply the shared-wallet cap ONLY in LIVE mode
        // where capital is genuinely shared. Paper deploys the full ring.
        val sizeSol = if (isLiveMode && walletSol > 0.0) {
            val walletCapSol = walletSol * 0.20
            val capped = minOf(ringDesiredSol, walletCapSol)
            if (capped < ringDesiredSol) {
                try { ErrorLogger.info(TAG, "🪙 CYCLIC live wallet-cap: ring wanted ${ringDesiredSol.fmt(3)} → capped ${capped.fmt(3)} SOL (20% of ${walletSol.fmt(3)} wallet) — protecting other live lanes") } catch (_: Throwable) {}
            }
            capped
        } else {
            // PAPER (or unknown wallet): deploy the full virtual ring — this is the compound engine.
            ringDesiredSol
        }.coerceAtMost(ringBalanceSol)

        if (isLiveMode) {
            if (walletSol < sizeSol) {
                statusMessage = "⚠️ Insufficient wallet for cyclic live trade (need ${sizeSol.fmt(3)} SOL)"
                ErrorLogger.warn(TAG, "Live mode but insufficient wallet: $walletSol < $sizeSol")
                return
            }
        }

        // V5.9.1347 — capture the V3-chosen lane mode NOW, before the buy re-stamps
        // the position's tradingMode to "CYCLIC" (line ~574). This is the mode the
        // toolkit picked for the token, and it's what drives the mode-aware exit style.
        val chosenLaneMode = best.position.tradingMode.ifBlank { "STANDARD" }
        val (tpPctEntry, slPctEntry) = scalpTpSl8418(null)  // V5.0.8418 — the lane's label stop and scalp take

        // V5.9.1210 — CYCLIC must use the same executable-open finality
        // contract as the other lanes. Restoring paper cyclic in 1207 exposed
        // an old shortcut: CyclicTradeEngine called executor.treasuryBuy()
        // directly, so Executor's wrapper preflight saw no recorded BUY
        // candidate and emitted TREASURY_BUY_BLOCKED_FINALITY /
        // NO_FINAL_BUY_CANDIDATE every cycle. That looks like a frozen bot:
        // scanner alive, candidates flowing, but zero executable buys.
        // Record a CYCLIC/TREASURY BUY candidate and authorize it first, then
        // pass finalityPrechecked=true into treasuryBuy. This preserves FDG /
        // rug / safety finality instead of bypassing it.
        // The operator's current REFUSE is binding here too; stale/cross-mode choices abstain in the shared read.
        if (!NativeOpportunityPolicy8522.doorEligible8522(true, "CYCLIC_NATIVE_RING", operatorChoice8527(best))) {
            statusMessage = "Cyclic current operator opportunity refusal"
            try { PipelineHealthCollector.labelInc("CYCLIC_OPERATOR_REFUSE_8527") } catch (_: Throwable) {}
            return
        }
        val cyclicScore = (best.lastV3Score ?: best.entryScore.toInt()).coerceIn(0, 100)
        val cyclicFdg = try {
            FdgOutcomeContinuity8197.evaluate(
                ts = best,
                candidate = CyclicEntryPolicy8527.candidate8527(cyclicScore, best.lastV3Confidence, best.phase),
                config = cfg,
                proposedSizeSol = sizeSol,
                specialistLane = "CYCLIC",
                brain = executor.brain,
                tradingModeTag = try { ModeSpecificGates.fromTradingMode("CYCLIC") } catch (_: Throwable) { null },
            )
        } catch (e: Throwable) {
            ErrorLogger.warn(TAG, "CYCLIC_FDG_ERROR ${best.symbol}: ${e.message} — entry refused")
            null
        }
        // V5.0.7803 — CYCLIC no longer touches lane ownership here.
        // TradeAuthorizer is the single execution-election boundary for every
        // specialist. A pre-authorizer canRequestExecution() call could seal
        // CYCLIC before the resident READY set was arbitrated.
        // V5.9.1359 — ENTRY-PRICE SANITY. A near-zero or stale lastPrice at entry
        // makes every downstream pnl calc garbage (the fake -98% / +1.3M%
        // artifacts). Refuse to open on a bad/stale entry anchor — skip the
        // candidate, don't enter blind. (Genuine micro-priced memes still have a
        // positive, fresh price; this only rejects 0/negative/frozen feeds.)
        val entryPriceVerdict = resolveCyclicPrice(best, executor, 0.0, "entry", requireFresh = true)
        run {
            if (!entryPriceVerdict.ok) {
                statusMessage = "⏸️ Cyclic skip ${best.symbol}: bad/stale entry price (${entryPriceVerdict.reason})"
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CYCLIC_ENTRY_PRICE_REJECTED") } catch (_: Throwable) {}
                try { ErrorLogger.warn(TAG, "CYCLIC_ENTRY_PRICE_REJECTED ${best.symbol} reason=${entryPriceVerdict.reason} raw=${best.lastPrice} source=${best.lastPriceSource}") } catch (_: Throwable) {}
                return
            }
        }

        // A downstream minimum size may not spend capital the ring did not allocate.
        if(!CyclicCompound9061.fitsAllocation(cyclicFdg?.sizeSol ?: sizeSol,sizeSol)) {
            statusMessage="Cyclic execution size exceeds its funded allocation"
            PipelineHealthCollector.labelInc("CYCLIC_ALLOCATION_EXCEEDED_9061")
            return
        }
        val cyclicAuth = TradeAuthorizer.authorize(
            fdgDecision7835 = cyclicFdg, tokenState7835 = best,
            mint = best.mint,
            symbol = best.symbol,
            score = cyclicFdg?.effectiveEntryScore7687 ?: cyclicScore,
            confidence = cyclicFdg?.confidence ?: (best.lastV3Confidence ?: 50).coerceIn(0, 100).toDouble(),
            quality = cyclicFdg?.quality ?: "B",
            isPaperMode = !isLiveMode,
            requestedBook = TradeAuthorizer.ExecutionBook.CYCLIC,
            rugcheckScore = best.safety.rugcheckScore.takeIf { it >= 0 } ?: 100,
            liquidity = best.lastLiquidityUsd,
            isBanned = BannedTokens.isBanned(best.mint),
            preResolvedSizeSol = cyclicFdg?.sizeSol ?: sizeSol,
        )
        if (!cyclicAuth.isExecutable()) {
            statusMessage = "⏸️ Cyclic finality blocked ${best.symbol}: ${cyclicAuth.reason.take(60)}"
            ErrorLogger.info(TAG, "CYCLIC_FINALITY_BLOCKED ${best.symbol} | ${cyclicAuth.reason}")
            return
        }
        val cyclicAttemptId = cyclicAuth.attemptId
        val cyclicAuthorizedSize7835 = requireNotNull(cyclicAuth.executionIntent7835).resolvedSize
        val entered = executor.treasuryBuy(
            ts          = best,
            sizeSol     = cyclicAuthorizedSize7835,
            walletSol   = walletSol,
            takeProfitPct = tpPctEntry,
            stopLossPct   = slPctEntry,
            wallet      = if (isLiveMode) wallet else null,
            isPaper     = !isLiveMode,
            finalityPrechecked = true,
            attemptId = cyclicAttemptId,
            paperLayerTag = "CYCLIC",
            paperLayerEmoji = "🔁",
            debitPaperWallet = isLiveMode,
            maxPaperTradeSolOverride = if (isLiveMode) null else cyclicAuthorizedSize7835,
        )

        if (entered) {
            // V5.9.1227 — treasuryBuy is reused only as the low-level spot buy
            // wrapper. Re-stamp the opened position as CYCLIC so exits, UI,
            // journal attribution, and TradeAuthorizer release don't treat the
            // ring as Treasury.
            try {
                best.position.tradingMode = "CYCLIC"
                best.position.tradingModeEmoji = "🔁"
                best.position.isTreasuryPosition = false
                best.position.treasuryTakeProfit = tpPctEntry
                best.position.treasuryStopLoss = slPctEntry
            } catch (_: Throwable) {}
            isInPosition  = true
            currentMint   = best.mint
            currentMode   = chosenLaneMode   // V5.9.1347 — V3-chosen style captured before CYCLIC re-stamp
            currentSymbol = best.symbol
            entryPriceSol = entryPriceVerdict.price
            currentPriceSol = entryPriceVerdict.price
            currentPnlPct = 0.0
            priceState = "ENTRY_FRESH"
            entrySizeSol  = cyclicAuthorizedSize7835
            entryTimeMs   = best.position.entryTime.takeIf { it > 0L } ?: System.currentTimeMillis()
            isRunning     = true
            statusMessage = "⏳ ${best.symbol} | Size: ${cyclicAuthorizedSize7835.fmt(3)} SOL | TP${tpPctEntry.toInt()}/SL${slPctEntry.toInt()} | ${if (isLiveMode) "🔴 LIVE" else "📄 PAPER"}"
            positionHighWaterPnlPct = 0.0  // V5.9.696: reset high water on new entry
            ErrorLogger.info(TAG, "Cycle #${cycleCount + 1} entered: ${best.symbol} | $cyclicAuthorizedSize7835 SOL | live=$isLiveMode | score=${best.lastV3Score ?: 0} | TP=${tpPctEntry.toInt()}% SL=${slPctEntry.toInt()}%")
            // V5.9.451 — journal BUY via V3JournalRecorder so the cycle
            // shows in the user's Journal alongside main-bot trades and
            // feeds ScoreExpectancyTracker/HoldDurationTracker/ExitReasonTracker.
            try {
                V3JournalRecorder.recordOpen(
                    symbol = best.symbol, mint = best.mint,
                    entryPrice = entryPriceVerdict.price, sizeSol = cyclicAuthorizedSize7835,
                    isPaper = !isLiveMode, layer = "CYCLIC",
                    entryScore = best.lastV3Score ?: best.entryScore.toInt(),
                    entryReason = "RING_ENTRY_TP${tpPctEntry.toInt()}SL${slPctEntry.toInt()}",
                )
            } catch (_: Throwable) {}
            save(context)
        }
    }

    /**
     * V5.9.451 — adaptive TP/SL driven by learning progress + loss streak.
     *
     * Bootstrap (<40% learning): patient TP=12, tight SL=6 — ring only
     *   pulls when there's clear signal, doesn't bleed on noise.
     * Mature: default 15/5.
     * On loss streak (≥2 consecutive losses): widen TP to 20, tighten SL
     *   to 3 — hunt fatter moves, exit mediocre setups faster.
     */
    /**
     * V5.0.8418 — CYCLIC's (take, stop) from its scalp contract (CyclicContract8418): the position's StopAuthority7887
     * stop (no position: the lane's label stop), the first spike rung as the runner activation. The routed-mode table
     * below stays only as the fallback stop when the authority cannot be read.
     */
    private fun scalpTpSl8418(ts: TokenState?): Pair<Double, Double> {
        val c = CyclicContract8418.contractFor8418(ts, adaptiveTpSl(currentMode).second)
        return Pair(c.takePct, c.stopPct)
    }

    private fun adaptiveTpSl(mode: String = currentMode): Pair<Double, Double> {
        val lp = try {
            com.lifecyclebot.v3.scoring.FluidLearningAI.getLearningProgress()
        } catch (_: Throwable) { 1.0 }
        // ── V5.9.1347 — MODE-AWARE EXIT STYLE ──
        // CYCLIC has no single trade style; it inherits the style of whichever lane
        // the V3 spine chose for this token. A token V3 routed as MOONSHOT must be
        // ridden as a runner (fat TP, room to breathe); one routed as a SHITCOIN /
        // TREASURY scalp must be banked fast; a MANIPULATED pump must be exited
        // before the dump. Applying one fixed +50-65% TP to all of them is what made
        // the ring buy moonshot-style targets on tokens that were really quick
        // scalps (and vice-versa). Pick the base profile from the chosen mode, THEN
        // overlay the existing learning (bootstrap) + loss-streak discipline.
        val m = mode.uppercase()
        val (modeTp, modeSl) = when {
            m.contains("MOONSHOT")                          -> Pair(120.0, 12.0)  // runner: big TP, room
            m.contains("MANIPUL")                           -> Pair(14.0, 11.0)   // ride pump, bank before dump
            m.contains("SHITCOIN") || m.contains("EXPRESS") -> Pair(35.0, 9.0)    // fast scalp
            m.contains("TREASURY") || m.contains("CASH")    -> Pair(30.0, 8.0)    // cash-gen scalp
            m.contains("SNIPER")                            -> Pair(45.0, 10.0)   // early entry, medium ride
            m.contains("QUALITY") || m.contains("BLUE")     -> Pair(60.0, 10.0)   // quality hold
            else                                            -> Pair(DEFAULT_TP_PCT, DEFAULT_SL_PCT) // STANDARD
        }
        // Bootstrap still wants slightly fatter continuation while learning.
        val (baseTp, baseSl) = if (lp < 0.40) Pair(maxOf(modeTp, 50.0), maxOf(modeSl, 10.0))
                               else Pair(modeTp, modeSl)
        // Loss-streak discipline overlays on top regardless of mode.
        return when {
            consecutiveLosses >= 2 -> Pair(maxOf(baseTp, 80.0), minOf(baseSl, 6.0))
            consecutiveLosses == 1 -> Pair(maxOf(baseTp, 65.0), minOf(baseSl, 8.0))
            else -> Pair(baseTp, baseSl)
        }
    }

    // ── Close a cycle ─────────────────────────────────────────────────────────
    private fun closeCycle(
        context: Context,
        ts: TokenState,
        executor: Executor,
        wallet: com.lifecyclebot.network.SolanaWallet?,
        walletSol: Double,
        pnlPct: Double,
        reason: String,
        solPrice: Double
    ) {
        // Execute sell. Economic/learning state may move only after the
        // canonical executor reports terminal confirmation.
        val sellResult6566 = if (isLiveMode) {
            executor.requestSell(ts, "CYCLIC_$reason", wallet, walletSol)
        } else {
            executor.paperSell(ts, "CYCLIC_$reason")
        }
        when (sellResult6566) {
            Executor.SellResult.CONFIRMED, Executor.SellResult.PAPER_CONFIRMED,
            Executor.SellResult.ALREADY_CLOSED -> Unit
            else -> {
                // Retryable/no-wallet/no-signature/waiting/fatal outcomes retain
                // the position and lane ownership for reconciliation or retry.
                statusMessage = "⏳ Sell not final: ${sellResult6566.name}"
                try {
                    PipelineHealthCollector.labelInc("CYCLIC_SELL_NOT_FINAL_6566_${sellResult6566.name}")
                    ForensicLogger.lifecycle("CYCLIC_SELL_NOT_FINAL_6566", "mint=${ts.mint.take(10)} result=${sellResult6566.name} reason=$reason action=retain_position_no_learning")
                } catch (_: Throwable) {}
                save(context)
                return
            }
        }

        if (!settleCycle9061(context,reason,solPrice)) {
            statusMessage = "Cyclic awaiting settled position economics"
            try { PipelineHealthCollector.labelInc("CYCLIC_SETTLEMENT_WAIT_9061") } catch (_: Throwable) {}
            save(context)
        }
    }

    private fun settleCycle9061(context: Context, reason: String, solPrice: Double): Boolean {
        if (!isInPosition || currentMint.isBlank() || entryTimeMs<=0L) return false
        val mint=currentMint
        val paper=!isLiveMode
        val settled = SpecialistCloseProjection7858.settledOutcome(mint,paper,entryTimeMs,"CYCLIC") ?: return false
        val newBalance = CyclicCompound9061.afterSettlement(ringBalanceSol,settled.netSol) ?: return false
        if(!settled.returnPct.isFinite())return false
        // Canonical whole-position economics include every partial exit and fee.
        ringFunded9061 = true
        ringBalanceSol = newBalance
        if (solPrice.isFinite() && solPrice > 0.0) ringBalanceUsd = ringBalanceSol * solPrice
        else SolUsd8418.refuse("CYCLIC_RING_USD")
        totalPnlSol += settled.netSol
        cycleCount++
        CyclicCompound9061.milestones(seedUsd9061,lockedFloorUsd,milestoneTier,ringBalanceUsd)?.let { m ->
            if (m.tier > milestoneTier) {
                lockedFloorUsd=m.reachedUsd;milestoneTier=m.tier
                ErrorLogger.info(TAG,"CYCLIC_DOUBLING_9061 tier=$milestoneTier milestoneUsd=$lockedFloorUsd ringUsd=$ringBalanceUsd")
            }
        }
        ringStateValid9061=CyclicCompound9061.validBalances(ringBalanceSol,ringBalanceUsd)
        if(settled.netSol>0.0){winCount++;consecutiveLosses=0}
        else {lossCount++;consecutiveLosses++}
        if(consecutiveLosses>=LOSS_STREAK_BREAK_COUNT) pauseUntilMs=System.currentTimeMillis()+LOSS_STREAK_BREAK_PAUSE_MS
        // Canonical close already owns the journal and learner event. Do not emit a second mark-based close.
        try { TradeAuthorizer.releasePosition(mint,"CYCLIC_$reason",TradeAuthorizer.ExecutionBook.CYCLIC,isPaperMode=paper) } catch (_: Throwable) {}
        try { LaneExecutionCoordinator.releaseIfPrimary(mint,"CYCLIC","CYCLIC_$reason") } catch (_: Throwable) {}
        clearLocalCycleState6566()
        statusMessage="Cycle settled | Net: ${settled.netSol.fmt(6)} SOL | Ring: ${ringBalanceUsd.fmt(2)} USD | Doublings: $milestoneTier"
        save(context)
        return true
    }

    private fun clearLocalCycleState6566() {
        lastCycleEndMs = System.currentTimeMillis()
        isInPosition = false
        currentMint = ""
        currentMode = "STANDARD"
        currentSymbol = ""
        entryPriceSol = 0.0
        currentPriceSol = 0.0
        currentPnlPct = 0.0
        priceState = "WAIT"
        entrySizeSol = 0.0
        entryTimeMs = 0L
    }

    // ── Persistence ───────────────────────────────────────────────────────────
    fun save(context: Context) {
        prefs(context).edit()
            .putBoolean("ring_funded_9061",ringFunded9061)
            .putInt("consecutive_losses_9061",consecutiveLosses)
            .putLong("pause_until_9061",pauseUntilMs)
            .putLong("last_cycle_end_9061",lastCycleEndMs)
            .putBoolean("position_open_9061",isInPosition)
            .putBoolean("position_live_9061",isLiveMode)
            .putString("position_mint_9061",currentMint)
            .putString("position_symbol_9061",currentSymbol)
            .putString("position_style_9061",currentMode)
            .putLong("position_entry_ms_9061",entryTimeMs)
            .putString("position_size_sol_9061",entrySizeSol.toString())
            .putString("position_price_9061",entryPriceSol.toString())
            .putString("position_highwater_9061",positionHighWaterPnlPct.toString())
            .putString("seed_usd_9061",seedUsd9061.toString())
            .putString("ring_balance_sol_9061",ringBalanceSol.toString())
            .putString("ring_balance_usd_9061",ringBalanceUsd.toString())
            .putString("locked_floor_usd_9061",lockedFloorUsd.toString())
            .putString("total_pnl_sol_9061",totalPnlSol.toString())
            .putFloat("ring_balance_sol", ringBalanceSol.toFloat())
            .putFloat("ring_balance_usd", ringBalanceUsd.toFloat())
            .putFloat("locked_floor_usd", lockedFloorUsd.toFloat())
            .putInt("milestone_tier", milestoneTier)
            .putInt("cycle_count", cycleCount)
            .putFloat("total_pnl_sol", totalPnlSol.toFloat())
            .putInt("win_count", winCount)
            .putInt("loss_count", lossCount)
            .apply()
    }

    fun reset(context: Context, initialUsd: Double = RING_SIZE_USD) {
        require(initialUsd.isFinite() && initialUsd >= RING_SIZE_USD)
        // Reset is explicit and may not abandon an owned position.
        if(isInPosition)return
        seedUsd9061=initialUsd
        ringStateValid9061=true
        val solPrice = SolUsd8418.liveOrNull()  // V5.0.8418 — never $150; 0 => tick() sizes once observed
        ringBalanceSol = if (solPrice != null) initialUsd / solPrice else 0.0
        ringFunded9061 = solPrice != null
        consecutiveLosses = 0
        pauseUntilMs = 0L
        ringBalanceUsd = initialUsd
        lockedFloorUsd = initialUsd
        milestoneTier  = 0
        cycleCount    = 0
        totalPnlSol   = 0.0
        winCount      = 0
        lossCount     = 0
        isInPosition  = false
        currentMint   = ""
        currentMode   = "STANDARD"
        currentSymbol = ""
        entryPriceSol = 0.0
        currentPriceSol = 0.0
        currentPnlPct = 0.0
        priceState = "WAIT"
        entrySizeSol  = 0.0
        entryTimeMs   = 0L
        lastCycleEndMs = 0L
        statusMessage = "Reset"
        save(context)
        ErrorLogger.info(TAG, "Ring reset to $initialUsd USD = ${ringBalanceSol.fmt(3)} SOL")
    }

    fun getStats(): Map<String, Any> = mapOf(
        "ring_usd"     to ringBalanceUsd,
        "ring_sol"     to ringBalanceSol,
        "cycles"       to cycleCount,
        "wins"         to winCount,
        "losses"       to lossCount,
        "total_pnl_sol" to totalPnlSol,
        "win_rate"     to if (cycleCount > 0) winCount.toDouble() / cycleCount else 0.0,
        "in_position"  to isInPosition,
        "live_mode"    to isLiveMode,
        "status"       to statusMessage,
        "seed_usd" to seedUsd9061,
        "target_cycles" to "successive realised-profit doublings",
        "target_win_pct" to "setup-dependent",
        "locked_floor_usd" to lockedFloorUsd,        // V5.9.1309 — protected compound principal
        "milestone_tier" to milestoneTier,            // V5.9.1309 — doublings achieved ($500→$1000→…)
        "next_milestone_usd" to lockedFloorUsd * 2.0, // next doubling target
    )

    private fun bookPrefs9061(context: Context, live: Boolean): SharedPreferences =
        context.getSharedPreferences(PREFS_FILE + if(live) "_live_9061" else "_paper_9061", Context.MODE_PRIVATE)

    private fun prefs(context: Context): SharedPreferences = bookPrefs9061(context,isLiveMode)

    private fun Double.fmt(d: Int) = "%.${d}f".format(this)
}
