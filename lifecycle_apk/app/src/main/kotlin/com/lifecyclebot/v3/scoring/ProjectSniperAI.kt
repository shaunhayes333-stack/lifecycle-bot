package com.lifecyclebot.v3.scoring

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.ErrorLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * ═══════════════════════════════════════════════════════════════════════════════
 * 🎯 PROJECT SNIPER AI - V5.6.29d
 * ═══════════════════════════════════════════════════════════════════════════════
 * 
 * MISSION: Detect and snipe fresh project launches before the initial pump fades.
 * 
 * STRATEGY:
 * - TARGET ACQUISITION: Find tokens < 3 minutes old (fresh launches)
 * - THREAT ASSESSMENT: Check if price is stable/rising (not dump)
 * - ENGAGE: Quick entry with tight parameters
 * - EXTRACT: Ride initial hype, exit on momentum fade
 * 
 * RULES OF ENGAGEMENT:
 * - Only engage tokens that survived first 60 seconds without dumping
 * - Must have positive price action (green candles)
 * - Must have buy pressure > sells (accumulation phase)
 * - Exit immediately if dump detected (abort mission)
 * 
 * RANKING SYSTEM:
 * 🎖️ GENERAL    - 100%+ gain (legendary snipe)
 * 🎖️ COLONEL    - 50-100% gain (elite performance)
 * 🎖️ MAJOR      - 25-50% gain (solid execution)
 * 🎖️ CAPTAIN    - 10-25% gain (mission success)
 * 🎖️ LIEUTENANT - 0-10% gain (minimal victory)
 * 💀 KIA        - Loss (mission failed)
 * 
 * ═══════════════════════════════════════════════════════════════════════════════
 */
object ProjectSniperAI {
    
    private const val TAG = "🎯Sniper"
    
    // ═══════════════════════════════════════════════════════════════════════════
    // MISSION PARAMETERS
    // ═══════════════════════════════════════════════════════════════════════════
    
    // Target acquisition window
    private const val MAX_TOKEN_AGE_SECONDS = 180      // V5.0.7449 — true sniper window; EXPANDING hands off to Moonshot/Express
    internal const val MIN_TOKEN_AGE_SECONDS = 0        // V5.0.8605: 15→0 s — the first 15 s were the sniper's best cohort (+11.1 %)
    // V5.0.8606 — $2k -> the $500 live exit-safe floor: the sniper's own labelled decisions in $500-$2k netted +4.4 % with 7.2 %
    // going +100 % (n111) vs +3.1 % / 5.5 % above $2k (n73); under $500 -3.0 % / 2.2 % (n715) stays refused.
    internal const val MIN_LIQUIDITY_USD = 500.0
    internal const val MAX_LIQUIDITY_USD = 250_000.0    // V5.9.442: 100k→250k — most sniper targets pass this now
    internal const val MIN_MCAP_USD = 2_000.0           // Early launch discovery; execution still prices depth and costs
    internal const val MAX_MCAP_USD = 500_000.0         // V5.9.442: 200k→500k — catch later-stage snipes too
    private const val MIN_BUY_PRESSURE_PCT = 48.0      // V5.9.442: 52→48 — allow balanced books
    private const val MIN_PRICE_CHANGE_PCT = -5.0      // Can't be dumping hard
    private const val MAX_PRICE_CHANGE_PCT = 35.0      // V5.0.7449 — do not reward/enter an already-consumed first impulse
    
    // Position sizing
    private const val BASE_POSITION_SOL = 0.08         // Base snipe size
    private const val MAX_POSITION_SOL = 0.25          // Max per snipe
    private const val MAX_CONCURRENT_MISSIONS = 8       // V5.9.692: hard cap — 80 caused 73 ghost missions with no price feed
    
    // Exit parameters - TIGHT for launch plays
    private const val STOP_LOSS_PCT = -12.0            // Abort if down 12%
    private const val TAKE_PROFIT_1_PCT = 25.0         // 8485: first extract (was 15)
    private const val TAKE_PROFIT_2_PCT = 50.0         // 8485: was 35
    private const val TAKE_PROFIT_3_PCT = 100.0        // 8485: was 75
    // V5.0.9336 — this desk's own trade-1 contract, read by FieldManual7715.mandateFor (was one shared mandate per lane family)
    internal const val DESK_TARGET_PCT_9336 = TAKE_PROFIT_2_PCT
    internal const val DESK_STOP_PCT_9336 = -STOP_LOSS_PCT
    private const val MOONSHOT_PCT = 150.0             // Let it run if mooning
    
    // Daily limits
    private const val DAILY_MAX_MISSIONS = 500         // V5.9.613: daily throughput parity
    private const val DAILY_MAX_LOSS_SOL = 1.5         // Daily loss cap
    
    // ═══════════════════════════════════════════════════════════════════════════
    // STATE
    // ═══════════════════════════════════════════════════════════════════════════
    
    @Volatile var isPaperMode: Boolean = true
    
    // Daily stats
    private val dailyMissions = AtomicInteger(0)
    private val dailyKills = AtomicInteger(0)          // Wins
    private val dailyKIA = AtomicInteger(0)            // Losses
    private val dailyPnlLamports8527 = AtomicLong(0)
    
    // Lifetime stats
    private val lifetimeGenerals = AtomicInteger(0)    // 100%+ wins
    private val lifetimeColonels = AtomicInteger(0)    // 50-100% wins
    private val lifetimeMajors = AtomicInteger(0)      // 25-50% wins
    
    // Active missions
    private val activeMissions = ConcurrentHashMap<String, SniperMission>()
    
    // Cooldown tracking - don't re-snipe same token
    private val recentTargets = ConcurrentHashMap<String, Long>()

    // V5.0.8418 — one target stamp per mint ever engaged (read only inside its 30 min cooldown), removed by nothing.
    private const val MAX_TARGETS_8418 = 4_000
    private const val TARGET_KEEP_MS_8418 = 30L * 60_000L
    fun count8418(): Int = recentTargets.size
    internal fun stampForTest8418(mint: String, atMs: Long) { recentTargets[mint] = atMs }
    fun bound8418(nowMs: Long = System.currentTimeMillis()): Int =
        com.lifecyclebot.engine.truth.MemoryBounds8289.capByAge8289(recentTargets, MAX_TARGETS_8418, TARGET_KEEP_MS_8418, nowMs) { it }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // PERSISTENCE - V5.6.29d
    // ═══════════════════════════════════════════════════════════════════════════
    
    private var prefs: android.content.SharedPreferences? = null
    private var lastSaveTime = 0L
    private const val SAVE_THROTTLE_MS = 10_000L
    
    fun init(context: android.content.Context) {
        prefs = context.getSharedPreferences("project_sniper_ai", android.content.Context.MODE_PRIVATE)
        restore()
        ErrorLogger.info(TAG, "🎯 ProjectSniperAI ONLINE - Ready for target acquisition")
    }
    
    private fun restore() {
        val p = prefs ?: return
        
        lifetimeGenerals.set(p.getInt("lifetimeGenerals", 0))
        lifetimeColonels.set(p.getInt("lifetimeColonels", 0))
        lifetimeMajors.set(p.getInt("lifetimeMajors", 0))
        
        val savedDay = p.getLong("savedDay", 0)
        val currentDay = System.currentTimeMillis() / (24 * 60 * 60 * 1000)
        if (savedDay == currentDay) {
            dailyMissions.set(p.getInt("dailyMissions", 0))
            dailyKills.set(p.getInt("dailyKills", 0))
            dailyKIA.set(p.getInt("dailyKIA", 0))
            dailyPnlLamports8527.set(p.getLong("dailyPnlLamports8527",
                legacySolBpsToLamports8527(p.getLong("dailyPnlSolBps", 0))))
        }
        
        ErrorLogger.info(TAG, "🎯 RESTORED: Generals=${lifetimeGenerals.get()} Colonels=${lifetimeColonels.get()} " +
            "Majors=${lifetimeMajors.get()} | Today: ${dailyKills.get()}W/${dailyKIA.get()}L")
    }
    
    fun save(force: Boolean = false) {
        val p = prefs ?: return
        val now = System.currentTimeMillis()
        if (!force && now - lastSaveTime < SAVE_THROTTLE_MS) return
        lastSaveTime = now
        
        p.edit().apply {
            putInt("lifetimeGenerals", lifetimeGenerals.get())
            putInt("lifetimeColonels", lifetimeColonels.get())
            putInt("lifetimeMajors", lifetimeMajors.get())
            putLong("savedDay", now / (24 * 60 * 60 * 1000))
            putInt("dailyMissions", dailyMissions.get())
            putInt("dailyKills", dailyKills.get())
            putInt("dailyKIA", dailyKIA.get())
            putLong("dailyPnlLamports8527", dailyPnlLamports8527.get())
            // Downgrade compatibility only; current readers always prefer the exact lamport key.
            putLong("dailyPnlSolBps", Math.round(dailyPnlLamports8527.get() / 10_000_000.0))
            apply()
        }
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // DATA CLASSES
    // ═══════════════════════════════════════════════════════════════════════════
    
    data class SniperMission(
        val mint: String,
        val symbol: String,
        val entryPrice: Double,
        val entrySol: Double,
        val entryTime: Long,
        val tokenAgeSecs: Int,
        val entryLiquidity: Double,
        val entryMcap: Double,
        val entryBuyPressure: Double,
        var highestPrice: Double,
        var extractedPct: Int = 0,     // How much profit already taken (0, 33, 66, 100)
        var rank: SniperRank = SniperRank.PENDING,
        val entryContext9320: com.lifecyclebot.engine.truth.NativeEntryContext9320.Context? = null,
    )
    
    enum class SniperRank(val emoji: String, val title: String) {
        PENDING("🎯", "ENGAGED"),
        LIEUTENANT("🎖️", "LIEUTENANT"),
        CAPTAIN("🎖️", "CAPTAIN"),
        MAJOR("🎖️", "MAJOR"),
        COLONEL("🎖️", "COLONEL"),
        GENERAL("⭐", "GENERAL"),
        KIA("💀", "KIA"),
    }
    
    data class TargetAssessment(
        val shouldEngage: Boolean,
        val reason: String,
        val threatLevel: ThreatLevel,
        val positionSizeSol: Double,
        val confidence: Int,
        val tokenAgeSecs: Int,
    )
    
    enum class ThreatLevel(val emoji: String) {
        GREEN("🟢"),      // Safe to engage
        YELLOW("🟡"),     // Proceed with caution
        RED("🔴"),        // Do not engage
    }
    
    data class ExitSignal(
        val shouldExit: Boolean,
        val exitPct: Int,             // 0, 33, 50, 100
        val reason: String,
        val rank: SniperRank,
    )
    
    // ═══════════════════════════════════════════════════════════════════════════
    // TARGET ACQUISITION
    // ═══════════════════════════════════════════════════════════════════════════
    
    /**
     * V5.0.8118 §THE_SNIPER_HAD_NO_WINDOW. LaunchPhaseAuthority7401 tests IGNITION before PRE_IGNITION, and any coin that
     * passes the sniper's own flow test (3+ buyers, 60%+ buy share, rising acceleration) satisfies IGNITION, so the only
     * window left was ~90-120 s with flow data rarely present: 1,870 BIRTH_METADATA_HYDRATING + 384 PHASE_HANDOFF refusals,
     * 0 qualified. 7794 closed IGNITION after 0/8 at -23% EV; since then the lane's LAUNCH_LADDER_PROVEN setup proved out
     * (n102+ graded, auth 1.00). IGNITION is accepted again ONLY when this coin fires a setup proven in PROJECT_SNIPER.
     */
    fun ignitionAdmissible8118(phase: com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.Phase, provenSetup: Boolean): Boolean =
        phase == com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.Phase.IGNITION && provenSetup

    fun provenIgnition8118(ts: TokenState, phase: com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.Phase): Boolean {
        if (phase != com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.Phase.IGNITION) return false
        val proven = try { com.lifecyclebot.engine.cortex.LanePlaybook7907.provenSetup8056(ts, "PROJECT_SNIPER") != null } catch (_: Throwable) { false }
        val ok = ignitionAdmissible8118(phase, proven)
        if (ok) try { PipelineHealthCollector.labelInc("SNIPER_PROVEN_IGNITION_8118") } catch (_: Throwable) {}
        return ok
    }

    /**
     * V5.0.8136 — the sniper's phase window from the ORDERED launch lifecycle (LaunchLifecycle8136), shared by
     * assessTarget and LaneEntryContract6342.isSniperLaunch7393 so election and the trader read one route.
     * PRE_IGNITION (real early buying before the price moves) is assessed; IGNITION only when it is swap-proven and
     * its setup is proven in the lane (8118); every other stage is a named handoff (MOONSHOT / SHITCOIN / EXPRESS)
     * or a terminal refusal. Null when the snapshot carries no lifecycle state (the legacy phase test then applies).
     */
    fun phaseRoute8136(
        ts: TokenState,
        launch: com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.Snapshot,
        record: Boolean = false,
    ): com.lifecyclebot.engine.truth.LaunchLifecycle8136.SniperRoute8136? {
        val state = launch.lifecycle8136 ?: return null
        val proven = state.stage == com.lifecyclebot.engine.truth.LaunchLifecycle8136.Stage8136.IGNITION &&
            provenIgnition8118(ts, com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.Phase.IGNITION)
        val floor = try { MoonshotTraderAI.minMarketCapUsdFluid7719() } catch (_: Throwable) { MoonshotTraderAI.MIN_MARKET_CAP_USD }
        val route = com.lifecyclebot.engine.truth.LaunchLifecycle8136.sniperRoute8136(state, ts.lastMcap, proven, floor)
        if (record) {
            try { com.lifecyclebot.engine.truth.LaunchLifecycle8136.noteRoute8136(ts.mint, route) } catch (_: Throwable) {}
            try { PipelineHealthCollector.labelInc("SNIPER_ROUTE_8136_${route.code}") } catch (_: Throwable) {}
        }
        return route
    }

    /**
     * V5.0.9895 §R901 — the sniper's one pre-ignition flow test (3+ distinct buyers in 60 s, rising acceleration, 60 %+ buy
     * share), read by [assessTarget]. Election had its own copy (LaneEntryContract6342.isSniperLaunch7393) and re-ran it on a
     * newer snapshot after this trader's READY verdict, so a verdict this trader had just given could lose its owner the next
     * cycle (29 Dec: nativeFired 6, ownerOffered 6, reached the gate 3). Election now proposes on this same test and a READY
     * verdict is held on the launch's facts alone (LaneEntryContract6342.sniperLaunchStage9895). Null = the flow is proven.
     */
    fun preIgnitionFlowRefusal9895(launch: com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.Snapshot): String? =
        if (launch.distinctBuyers60s < 3 || !launch.accelerationRising || launch.buySharePct < 60.0)
            "PREIGNITION_FLOW_NOT_PROVEN buyers=${launch.distinctBuyers60s} buyShare=${launch.buySharePct.toInt()} accel=${launch.accelerationRising}"
        else null

    /**
     * V5.0.9465 — election reads the native trader's existing market authority.
     * Keep this order and these reasons identical to the former assessTarget
     * block: the active-curve exit witness, fluid cap floor and native ceilings
     * are shared facts, not a second election-only numeric policy.
     */
    internal fun marketRefusal9465(mint: String, marketCapUsd: Double, liquidityUsd: Double): String? {
        com.lifecyclebot.engine.LaneAgeLiquidityTruth8140.laneLiquidityRefusal8140("PROJECT_SNIPER", liquidityUsd, MIN_LIQUIDITY_USD, mint)?.let { return it }
        if (liquidityUsd > MAX_LIQUIDITY_USD) {
            return "HIGH_LIQ: \$${liquidityUsd.toInt()} > \$${MAX_LIQUIDITY_USD.toInt()}"
        }
        if (marketCapUsd < com.lifecyclebot.engine.market.LaneHunter7297.floorFor("PROJECT_SNIPER", MIN_MCAP_USD)) {
            return "LOW_MCAP: \$${marketCapUsd.toInt()}"
        }
        if (marketCapUsd > MAX_MCAP_USD) {
            return "HIGH_MCAP: \$${(marketCapUsd/1000).toInt()}K > \$${(MAX_MCAP_USD/1000).toInt()}K"
        }
        return null
    }

    fun assessTarget(
        ts: TokenState,
        currentPrice: Double,
    ): TargetAssessment {
        
        // V5.0.7440 — no observation-time fallback.
        // V5.0.7769 — the one launch-age rule (CanonicalTokenBirthTime7440.launchAgeMs7767).
        // V5.0.8144 — an unresolved canonical birth is not yet "hydrating" when another witness knows it (create frame,
        // pump.fun coin record, oldest signature) or proves the token already older than the window (history floor, the
        // bot's own first sighting): AdmissionBirth8144. Only a truly unknown birth defers.
        val resolvedAgeMs7440 = com.lifecyclebot.engine.truth.CanonicalTokenBirthTime7440.launchAgeMs7767(ts)
            ?: com.lifecyclebot.engine.truth.AdmissionBirth8144.provenAgeMs8144(ts, MAX_TOKEN_AGE_SECONDS * 1000L)
            ?: return noEngage("BIRTH_METADATA_HYDRATING_7440", 0, ThreatLevel.RED)
        val tokenAgeSecs = (resolvedAgeMs7440 / 1000L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        // V5.0.8144 — an age (resolved, or a proven lower bound) already past the window is OLD: handed on by name and
        // recorded until a receiving lane has judged it, instead of reading BIRTH_METADATA_HYDRATING / a late phase.
        if (tokenAgeSecs > MAX_TOKEN_AGE_SECONDS) return handOff8144(ts, "TOO_OLD_8144: ${tokenAgeSecs}s > ${MAX_TOKEN_AGE_SECONDS}s", tokenAgeSecs)
        // V5.0.8535 §P0-09 — the in-window age just proven (canonical birth or an 8144 witness) IS the phase read's birth:
        // the phase authority no longer re-defers a witnessed launch as hydrating, nor reads its age as MAX_VALUE.
        val launch7449 = try {
            com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.snapshot(ts, provenAgeMs8535 = resolvedAgeMs7440)
        } catch (_: Throwable) { null }
        if (launch7449 == null || !launch7449.birthResolved) {
            return noEngage("BIRTH_METADATA_HYDRATING_7449", tokenAgeSecs, ThreatLevel.RED)
        }
        // V5.0.7794 — PROJECT_SNIPER is a PRE-IGNITION specialist, not the
        // generic owner of every fresh Pump candidate. Runtime 5.0.7792 closed
        // PROJECT_SNIPER 0/8 (EV -23%) while the forward book showed MOONSHOT
        // positive on the same sub-$10k launch pond. Once ignition is visible,
        // continuation ownership belongs to MOONSHOT/EXPRESS.
        // V5.0.8136 — the ordered lifecycle owns the phase window (phaseRoute8136): a launch with real early buying is
        // PRE_IGNITION there, not IGNITION, and a refused stage leaves with a named handoff/terminal reason.
        val route8136 = phaseRoute8136(ts, launch7449, record = true)
        if (route8136 != null && !route8136.eligible) return noEngage(route8136.reason, tokenAgeSecs, ThreatLevel.YELLOW)
        if (route8136 == null && launch7449.phase != com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.Phase.PRE_IGNITION && !provenIgnition8118(ts, launch7449.phase)) {
            try { PipelineHealthCollector.labelInc("SNIPER_PHASE_HANDOFF_7794_${launch7449.phase.name}") } catch (_: Throwable) {}
            return noEngage("PHASE_HANDOFF_${launch7449.phase.name}", tokenAgeSecs, ThreatLevel.YELLOW)
        }
        // A pre-ignition snipe must have actual expanding demand, not just age +
        // market-cap eligibility. This is deliberately causal flow evidence.
        preIgnitionFlowRefusal9895(launch7449)?.let { why ->
            try { PipelineHealthCollector.labelInc("SNIPER_PREIGNITION_FLOW_NOT_PROVEN_7794") } catch (_: Throwable) {}
            return noEngage(why, tokenAgeSecs, ThreatLevel.YELLOW)
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // PRE-FLIGHT CHECKS
        // ═══════════════════════════════════════════════════════════════════
        
        // Daily limits
        if (dailyMissions.get() >= DAILY_MAX_MISSIONS) {
            return noEngage("DAILY_LIMIT: ${dailyMissions.get()}/$DAILY_MAX_MISSIONS missions", tokenAgeSecs)
        }
        
        // V5.0.4222 — lane-local daily loss is a recovery-probe shaper, not a
        // hard sniper amputation. Global SecurityGuard/KillSwitch remains the
        // catastrophic drawdown authority; this lane keeps tiny probes flowing.
        val dailyPnl = dailyPnlLamports8527.get() / 1_000_000_000.0
        val dailyLossSizeMult8527 = dailyLossSizeMultiplier8527(dailyPnl)
        val dailyLossRecoveryProbe = dailyLossSizeMult8527 < 1.0
        if (dailyLossRecoveryProbe) {
            ErrorLogger.warn(TAG, "🎯 SNIPER_DAILY_LOSS_RECOVERY_PROBE_4222: pnl=${dailyPnl.fmt(2)}◎ cap=${DAILY_MAX_LOSS_SOL.fmt(2)}◎ — size×0.35")
        }
        
        // V5.0.7552 — mission maps are lifecycle projections, not entry
        // authority. Canonical held/slot authorities decide duplicate/open capacity.
        if (activeMissions.size >= MAX_CONCURRENT_MISSIONS) try {
            PipelineHealthCollector.labelInc("SNIPER_LOCAL_CAP_OBSERVED_7552")
        } catch (_: Throwable) {}
        if (activeMissions.containsKey(ts.mint)) try {
            PipelineHealthCollector.labelInc("SNIPER_LOCAL_OCCUPANCY_OBSERVED_7552")
        } catch (_: Throwable) {}
        

        // Recently targeted?
        val lastTarget = recentTargets[ts.mint]
        if (lastTarget != null && System.currentTimeMillis() - lastTarget < 30 * 60 * 1000) {
            return noEngage("RECENT_TARGET: cooldown", tokenAgeSecs)
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // AGE CHECK - Must be fresh launch
        // ═══════════════════════════════════════════════════════════════════
        
        if (tokenAgeSecs > MAX_TOKEN_AGE_SECONDS) {
            return noEngage("TOO_OLD: ${tokenAgeSecs}s > ${MAX_TOKEN_AGE_SECONDS}s", tokenAgeSecs)
        }
        
        // V5.0.8605 — the TOO_FRESH wait (under MIN_TOKEN_AGE_SECONDS) is removed: on the sniper's own labelled decisions the
        // under-15 s coins it skipped were the best cohort in the dataset (+11.1 %/decision managed, 5.8 % went +100 %, n240)
        // against -0.6 % / 3.1 % for the coins it allowed. Rug proof (mint / freeze authority, holders) still gates the buy.

        // ═══════════════════════════════════════════════════════════════════
        // MARKET ASSESSMENT
        // ═══════════════════════════════════════════════════════════════════
        
        // V5.0.9465 — the identical 8140 liquidity / native maximum / fluid cap
        // checks now live in marketRefusal9465, also read by election. This call
        // stays at the original point after age/phase/flow and before graduation.
        marketRefusal9465(ts.mint, ts.lastMcap, ts.lastLiquidityUsd)?.let { return noEngage(it, tokenAgeSecs) }
        // V5.0.7385 — a graduated token is no longer a launch to snipe.
        if (ts.tokenMap.migratedOrGraduated) {
            return noEngage("GRADUATED: not a launch", tokenAgeSecs)
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // THREAT ASSESSMENT - Is it dumping?
        // ═══════════════════════════════════════════════════════════════════
        
        // Calculate price change from first candle
        // V5.0.8535 §P1-08 — the basis is the EARLIEST dated real print (the feeds merge out of insertion order; a synthetic
        // row is not a print); an unknown basis is named, never a 0 % surrogate that passes the dumping / pumped checks.
        val priceChange = SniperPriceBasis8535.changeFromFirstPct8535(synchronized(ts.history) { ts.history.toList() }, currentPrice)
            ?: return noEngage("${SniperPriceBasis8535.UNKNOWN_8535}: no dated first print", tokenAgeSecs, ThreatLevel.YELLOW)
        
        if (priceChange < MIN_PRICE_CHANGE_PCT) {
            return noEngage("DUMPING: ${priceChange.fmt(1)}% < ${MIN_PRICE_CHANGE_PCT}%", tokenAgeSecs, ThreatLevel.RED)
        }
        
        if (priceChange > MAX_PRICE_CHANGE_PCT) {
            return noEngage("ALREADY_PUMPED: ${priceChange.fmt(1)}% > ${MAX_PRICE_CHANGE_PCT}%", tokenAgeSecs)
        }
        
        // Buy pressure check
        if (ts.lastBuyPressurePct < MIN_BUY_PRESSURE_PCT) {
            return noEngage("WEAK_BUYS: ${ts.lastBuyPressurePct.toInt()}% < ${MIN_BUY_PRESSURE_PCT.toInt()}%", tokenAgeSecs, ThreatLevel.YELLOW)
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // CONFIDENCE SCORING
        // ═══════════════════════════════════════════════════════════════════
        
        var confidence = 42  // V5.0.7449 — earn conviction from lead signals, not printed PnL.
        
        // Phase + age: the lane is strongest before the crowd sees expansion.
        confidence += when (launch7449.phase) {
            com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.Phase.IGNITION -> 20
            com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.Phase.PRE_IGNITION -> 12
            else -> 0
        }
        confidence += when {
            tokenAgeSecs < 45 -> 10
            tokenAgeSecs < 90 -> 7
            tokenAgeSecs < 150 -> 3
            else -> 0
        }

        // Causal launch-flow evidence.
        confidence += when {
            launch7449.distinctBuyers60s >= 5 -> 10
            launch7449.distinctBuyers60s >= 3 -> 7
            launch7449.distinctBuyers60s >= 2 -> 4
            else -> 0
        }
        if (launch7449.accelerationRising) confidence += 10
        confidence += when {
            launch7449.buySharePct >= 70.0 -> 10
            launch7449.buySharePct >= 60.0 -> 7
            launch7449.buySharePct >= 55.0 -> 3
            else -> 0
        }

        // Price is now only a chase guard / weak confirmation. A large printed
        // move never increases sniper confidence.
        confidence += when {
            priceChange in 0.0..5.0 -> 4
            priceChange in 5.0..10.0 -> 2
            priceChange > 15.0 -> -8
            else -> 0
        }
        launch7449.createMultiple?.let { mult ->
            confidence += when {
                mult in 1.02..1.35 -> 6
                mult >= 1.60 -> -10
                else -> 0
            }
        }
        
        confidence += when {
            ts.lastLiquidityUsd in 5_000.0..30_000.0 -> 7
            ts.lastLiquidityUsd in 2_000.0..50_000.0 -> 3
            else -> 0
        }
        confidence = confidence.coerceIn(0, 100)

        // ═══════════════════════════════════════════════════════════════════
        // V5.9.933 — HARVARD BRAIN PATTERN MEMORY (Pass 3: Sniper lane).
        //
        // ProjectSniper engages tokens <3min old — pump-or-rug zone. Harvard
        // cross-trade memory is most valuable here: similar fresh-launch
        // signatures historically winning vs rugging is the highest-leverage
        // prior we have. Bounded [-4,+10] clamp; fail-open per FDG doctrine.
        // ═══════════════════════════════════════════════════════════════════
        try {
            val harvardSig = mapOf(
                "PROJECT_SNIPER"  to confidence.coerceIn(0, 100),
                "TOKEN_AGE_BUCKET" to when {
                    tokenAgeSecs < 60 -> 20
                    tokenAgeSecs < 90 -> 15
                    tokenAgeSecs < 120 -> 10
                    else -> 5
                },
                "LAUNCH_ACCELERATION" to if (launch7449.accelerationRising) 10 else 0,
                "BUYER_BREADTH" to when {
                    launch7449.distinctBuyers60s >= 5 -> 10
                    launch7449.distinctBuyers60s >= 3 -> 7
                    launch7449.distinctBuyers60s >= 2 -> 4
                    else -> 0
                },
                "PRICE_NOT_EXTENDED" to when {
                    priceChange in 0.0..5.0 -> 5
                    priceChange in 5.0..10.0 -> 2
                    else -> 0
                },
                "BUY_PRESSURE" to when {
                    ts.lastBuyPressurePct >= 70 -> 15
                    ts.lastBuyPressurePct >= 60 -> 10
                    ts.lastBuyPressurePct >= 55 -> 5
                    else -> 0
                },
                "LIQUIDITY_SWEET" to when {
                    ts.lastLiquidityUsd in 10_000.0..30_000.0 -> 10
                    ts.lastLiquidityUsd in 5_000.0..50_000.0 -> 5
                    else -> 0
                },
            ).filterValues { it > 0 }
            val (harvardNudge, harvardReason) = EducationSubLayerAI.approvalBoostFor(harvardSig)
            if (harvardNudge != 0) {
                confidence = (confidence + harvardNudge).coerceAtLeast(0)
                ErrorLogger.debug(TAG, "🎓 SNIPER HARVARD: nudge=${if (harvardNudge >= 0) "+" else ""}$harvardNudge | $harvardReason → conf=$confidence")
            }
            val harvardComponents = harvardSig.map { (k, v) ->
                ScoreComponent(name = k, value = v, reason = "sniper_harvard")
            }
            EducationSubLayerAI.recordEntryScores(ts.mint, harvardComponents)
        } catch (_: Throwable) { /* fail-open per FDG doctrine */ }

        // ═══════════════════════════════════════════════════════════════════
        // POSITION SIZING
        // ═══════════════════════════════════════════════════════════════════
        
        val sizeMultiplier = when {
            confidence >= 80 -> 1.5
            confidence >= 70 -> 1.2
            confidence >= 60 -> 1.0
            else -> 0.8
        }

        // ── V5.9.882 — BehaviorAI sizing wire-up for SNIPER lane ──
        // Sibling to V5.9.817/878/879/880/881. ProjectSniperAI engages tokens
        // < 3 minutes old — pure pump-or-rug environment, exactly where
        // BehaviorAI tilt protection is most needed.
        //
        // Per doctrine #86: bounded soft-shape, fail-open, no veto.
        var behaviorSizeMult = 1.0
        var behaviorGradeMult = 1.0
        try {
            val rawSize = com.lifecyclebot.v3.scoring.BehaviorAI.getSizingMultiplier()
            behaviorSizeMult = rawSize.coerceIn(0.5, 1.5)

            val inferredGrade = when {
                confidence >= 80 -> "A"
                confidence >= 70 -> "B"
                confidence >= 60 -> "C"
                else -> "D"
            }
            val minGrade = com.lifecyclebot.v3.scoring.BehaviorAI.getMinQualityGrade()
            val gradeOrder = mapOf("A" to 5, "B" to 4, "C" to 3, "D" to 2, "F" to 1)
            val candidateRank = gradeOrder[inferredGrade] ?: 3
            val minRank = gradeOrder[minGrade.uppercase()] ?: 3
            if (candidateRank < minRank) {
                behaviorGradeMult = 0.7
            }
        } catch (_: Throwable) { /* fail-open per FDG doctrine */ }

        // V5.9.882 — BUGFIX: the previous coerceIn(BASE_POSITION_SOL, MAX_POSITION_SOL)
        // floored at BASE which meant the 0.8× low-confidence reduction was
        // SILENTLY CLAMPED BACK UP to 1.0×. That's been live since the original
        // ProjectSniperAI commit — every sub-60-confidence snipe was sizing at
        // full BASE instead of 0.8×BASE. Fix: floor at half BASE (matches
        // Quality lane minimum), keep MAX cap. With BehaviorAI band 0 (0.5×)
        // composing on a sub-60 confidence (0.8×), composed product is 0.4×,
        // which the new floor preserves instead of clamping back to 1.0×.
        // ── V5.9.1302 — SNIPER self-awareness: damp size in its OWN proven
        // danger buckets. ProjectSniperAI previously sized blind to its per-score
        // record (the BotService danger check was telemetry-only and never reduced
        // size). Now it consults the SAME "PROJECT_SNIPER" bucket it is tracked under
        // and self-throttles size — soft, fail-open, no veto. A matured net-losing
        // bucket halves size; an expectancy-reject flag applies a deeper 0.4x probe.
        // Empty/young buckets (which return false) leave size untouched, so bootstrap
        // throughput is preserved. This is the fluid self-adjustment the doctrine wants.
        var sniperSelfDamp = 1.0
        try {
            val danger = com.lifecyclebot.engine.LosingPatternMemory.stats("PROJECT_SNIPER", confidence)
            if (danger.isDangerous && danger.meanPnl < 0.0) sniperSelfDamp = 0.5
            if (com.lifecyclebot.engine.ScoreExpectancyTracker.shouldReject("PROJECT_SNIPER", confidence)) {
                sniperSelfDamp = minOf(sniperSelfDamp, 0.4)
            }
        } catch (_: Throwable) { /* fail-open per FDG doctrine */ }

        val dailyLossProbeMult = dailyLossSizeMult8527
        val composed = BASE_POSITION_SOL * sizeMultiplier * behaviorSizeMult * behaviorGradeMult * sniperSelfDamp * dailyLossProbeMult
        var positionSol = composed.coerceIn(BASE_POSITION_SOL * 0.25, MAX_POSITION_SOL)

        // V5.9.926 — GLOBAL COMPOUND MULTIPLIER (Pass A fix).
        try {
            val globalMultiplier = com.lifecyclebot.engine.AutoCompoundEngine.getSizeMultiplier()
            if (globalMultiplier.isFinite() && globalMultiplier > 1.0) {
                positionSol *= globalMultiplier
                positionSol = positionSol.coerceAtMost(MAX_POSITION_SOL * 1.5)
            }
        } catch (_: Throwable) { /* fail-open per FDG doctrine */ }

        // V5.0.4330 — cache-only UltimateEdgeEngine readback for ProjectSniper.
        try {
            val edgeCard4330 = com.lifecyclebot.engine.UltimateEdgeEngine.cached(ts.mint, "PROJECT_SNIPER")
            if (edgeCard4330 != null) {
                val edgeSize4330 = edgeCard4330.sizeMult.coerceIn(0.90, 1.08)
                positionSol *= edgeSize4330
                if (edgeSize4330 != 1.0) {
                    ErrorLogger.debug(TAG, "🎯🧠 ULTIMATE_EDGE_SNIPER_CACHE_SHAPE_4330: ${ts.symbol} size×${edgeSize4330.fmt(3)} ${edgeCard4330.semanticReason.take(90)}")
                }
            }
        } catch (_: Throwable) { /* fail-open cache read */ }

        // V5.9.1305 — calibration-aware shrink (composes with the 1302 self-damp).
        // 1302 damps on loss-COUNT danger buckets + reject flag; this trims on the
        // band's mean RETURN. Keyed on the SAME PROJECT_SNIPER bucket. Soft, fail-open.
        try {
            val calMult = com.lifecyclebot.engine.ScoreExpectancyTracker.calibrationSizeMult("PROJECT_SNIPER", confidence)
            if (calMult < 1.0) {
                positionSol *= calMult
                ErrorLogger.info(TAG, "🎯✨ SNIPER CALIBRATION_SHRINK ${ts.symbol} | band=S$confidence size×$calMult (net-negative band)")
            }
        } catch (_: Throwable) { /* fail-open */ }
        
        val threatLevel = when {
            confidence >= 70 -> ThreatLevel.GREEN
            confidence >= 55 -> ThreatLevel.YELLOW
            else -> ThreatLevel.RED
        }
        
        // Final gate
        if (confidence < 50) {
            return noEngage("LOW_CONFIDENCE: $confidence < 50", tokenAgeSecs, threatLevel)
        }
        
        ErrorLogger.info(TAG, "🎯 TARGET ACQUIRED: ${ts.symbol} | age=${tokenAgeSecs}s | " +
            "price=${priceChange.fmt(1)}% | buy%=${ts.lastBuyPressurePct.toInt()} | conf=$confidence")
        
        return TargetAssessment(
            shouldEngage = true,
            reason = "TARGET_LOCKED",
            threatLevel = threatLevel,
            positionSizeSol = positionSol,
            confidence = confidence,
            tokenAgeSecs = tokenAgeSecs,
        )
    }
    
    /** V5.0.8144 — a fit refusal (laneFitRefusal8132 reads TOO_OLD) handed to the runner lane by name, and ledgered. */
    private fun handOff8144(ts: TokenState, reason: String, tokenAgeSecs: Int): TargetAssessment {
        val floor = try { MoonshotTraderAI.minMarketCapUsdFluid7719() } catch (_: Throwable) { MoonshotTraderAI.MIN_MARKET_CAP_USD }
        val lane = com.lifecyclebot.engine.truth.LaunchLifecycle8136.handoffLaneFor8144(ts.lastMcap, floor)
        try { com.lifecyclebot.engine.truth.AdmissionHandoff8144.emitHandoff8144(ts.mint, "PROJECT_SNIPER", lane, reason) } catch (_: Throwable) {}
        try { PipelineHealthCollector.labelInc("SNIPER_TOO_OLD_HANDOFF_8144") } catch (_: Throwable) {}
        return noEngage(reason, tokenAgeSecs, ThreatLevel.YELLOW)
    }

    /** V5.0.8169 — the sniper's launch window, read by the native-scope age pre-filter (LaunchBirth8169): one constant. */
    const val SNIPER_WINDOW_SECS_8169: Int = MAX_TOKEN_AGE_SECONDS

    /**
     * V5.0.8169 — LaunchBirth8169.sniperScoped8169 proved [ts] past the window before the native assessment: it is handed
     * on by name exactly as [assessTarget]'s TOO_OLD_8144 branch does (same reason, same receiver lane, same ledger).
     */
    fun tooOldHandOff8169(ts: TokenState, tokenAgeSecs: Int) {
        handOff8144(ts, "TOO_OLD_8144: ${tokenAgeSecs}s > ${MAX_TOKEN_AGE_SECONDS}s", tokenAgeSecs)
    }

    private fun noEngage(reason: String, tokenAgeSecs: Int, threat: ThreatLevel = ThreatLevel.RED): TargetAssessment {
        return TargetAssessment(
            shouldEngage = false,
            reason = reason,
            threatLevel = threat,
            positionSizeSol = 0.0,
            confidence = 0,
            tokenAgeSecs = tokenAgeSecs,
        )
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // MISSION EXECUTION
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun engageMission(
        mint: String,
        symbol: String,
        entryPrice: Double,
        entrySol: Double,
        assessment: TargetAssessment,
        liquidity: Double,
        mcap: Double,
        buyPressure: Double,
        entryContext9320: com.lifecyclebot.engine.truth.NativeEntryContext9320.Context? = null,
    ) {
        // V5.9.789 — operator audit Critical Fix 3: FATAL auth breach guard.
        // If this path executes while PROJECT_SNIPER is NOT in the published
        // EnabledTraderAuthority set, that's a regression — caller bypassed
        // the gate at BotService.kt:12155 ("sniperAllowed && isEnabled()").
        // Log a FATAL marker and reject the engagement so the operator's
        // forensic dump immediately reveals the breach.
        val sniperInAuthSet = try {
            com.lifecyclebot.engine.EnabledTraderAuthority.isEnabled(
                com.lifecyclebot.engine.EnabledTraderAuthority.Trader.PROJECT_SNIPER
            )
        } catch (_: Throwable) { false }
        if (!sniperInAuthSet) {
            ErrorLogger.warn(TAG,
                "🚨 FATAL_AUTH_BREACH_SNIPER_EXECUTED_WHILE_DISABLED " +
                "symbol=$symbol mint=${mint.take(8)} entrySol=${entrySol.fmt(3)} " +
                "authSet=${com.lifecyclebot.engine.EnabledTraderAuthority.snapshotStr()} " +
                "isEnabledLocalFlag=${isEnabled()}")
            return
        }
        val mission = SniperMission(
            mint = mint,
            symbol = symbol,
            entryPrice = entryPrice,
            entrySol = entrySol,
            entryTime = entryContext9320?.entryTimeMs ?: System.currentTimeMillis(),
            tokenAgeSecs = assessment.tokenAgeSecs.takeIf { it >= 0 } ?: -1,
            entryLiquidity = liquidity,
            entryMcap = mcap,
            entryBuyPressure = buyPressure,
            highestPrice = entryPrice,
            entryContext9320 = entryContext9320,
        )
        
        activeMissions[mint] = mission
        dailyMissions.incrementAndGet()
        recentTargets[mint] = System.currentTimeMillis()
        if (recentTargets.size > MAX_TARGETS_8418) bound8418()
        try { com.lifecyclebot.engine.UltimateEdgeEngine.enqueueRefresh(mint, symbol, "PROJECT_SNIPER", "SNIPER_OPEN", assessment.confidence.coerceIn(0, 100), "open_age_${assessment.tokenAgeSecs}_size_${entrySol.fmt(4)}") } catch (_: Throwable) {}
        
        ErrorLogger.info(TAG, "🎯 MISSION ENGAGED: $symbol | " +
            "${assessment.threatLevel.emoji} ${assessment.threatLevel.name} | " +
            "size=${entrySol.fmt(3)}◎ | conf=${assessment.confidence}%")
    }

    fun projectEntry9320(context: com.lifecyclebot.engine.truth.NativeEntryContext9320.Context) {
        if (context.lane != "PROJECT_SNIPER") return
        activeMissions.computeIfPresent(context.mint) { _, previous ->
            if (!com.lifecyclebot.engine.truth.NativeEntryContext9320.canProject(previous.entryContext9320, context) ||
                previous.entryContext9320 == context) previous
            else previous.copy(entryPrice = requireNotNull(context.entryPriceUsd),
                entrySol = requireNotNull(context.remainingCostSol), entryTime = context.entryTimeMs,
                tokenAgeSecs = previous.tokenAgeSecs.takeIf { it >= 0 }
                    ?: com.lifecyclebot.engine.truth.NativeEntryContext9320.tokenAgeSeconds(context) ?: -1,
                entryLiquidity = context.decisionLiquidityUsd ?: Double.NaN,
                entryMcap = context.decisionMarketCapUsd ?: Double.NaN,
                entryBuyPressure = context.observation("buyRatio") ?: Double.NaN,
                highestPrice = com.lifecyclebot.engine.truth.NativeEntryContext9320.highWater(
                    previous.entryContext9320?.confirmed == true, previous.highestPrice, context.entryPriceUsd),
                entryContext9320 = context)
        }
    }

    fun restoreMission(mission: SniperMission) {
        activeMissions[mission.mint] = mission
        ErrorLogger.warn(TAG, "🎯 MISSION RESTORED: ${mission.symbol} | entry=${mission.entryPrice.fmt(8)} | age=${mission.tokenAgeSecs}s")
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // EXIT MANAGEMENT
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun checkExit(mint: String, currentPrice: Double, currentBuyPressure: Double): ExitSignal {
        val mission = activeMissions[mint] ?: return ExitSignal(false, 0, "NO_MISSION", SniperRank.PENDING)
        
        val pnlPct = com.lifecyclebot.engine.OpenPnlSanity.inspect(mission.entryPrice, currentPrice, context = "ProjectSniperAI_6038/${mint.take(8)}", emit = true).takeIf { it.ok }?.pnlPct
            ?: return ExitSignal(false, 0, "PRICE_UNVERIFIED_8527", SniperRank.PENDING)

        // Update highest price
        if (currentPrice > mission.highestPrice && com.lifecyclebot.engine.truth.PositionDisplayTruth8078.highStepOk8133(mint, mission.entryPrice, mission.highestPrice, currentPrice, "PROJECT_SNIPER")) {  // V5.0.8133
            mission.highestPrice = currentPrice
        }
        
        val drawdownFromHigh = ((mission.highestPrice - currentPrice) / mission.highestPrice * 100)
        
        // ═══════════════════════════════════════════════════════════════════
        // STOP LOSS - Abort mission
        // ═══════════════════════════════════════════════════════════════════
        
        if (pnlPct <= STOP_LOSS_PCT) {
            return ExitSignal(true, 100, "STOP_LOSS: ${pnlPct.fmt(1)}%", SniperRank.KIA)
        }
        
        // Native launch trail until earned promotion; thereafter the one runner-price floor.
        if (trailingStopHit8527(mission, currentPrice, pnlPct)) {
            return ExitSignal(true, 100, "TRAILING_STOP: -${drawdownFromHigh.fmt(1)}% from high", getRank(pnlPct))
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // TAKE PROFIT TIERS
        // ═══════════════════════════════════════════════════════════════════
        
        // Moonshot - let it run but take some
        if (pnlPct >= MOONSHOT_PCT && mission.extractedPct < 66) {
            return ExitSignal(true, 33, "MOONSHOT: +${pnlPct.fmt(0)}%! Extracting 33%", SniperRank.GENERAL)
        }
        
        // V5.9.1380 — closed-loop tuner scales the whole sniper TP ladder by the
        // learnt SNIPER multiplier (banks sooner / lets run based on realized edge).
        val _snipTpMult = com.lifecyclebot.engine.learning.LaneExitTuner.getTpMult("PROJECT_SNIPER")
        val tp3 = TAKE_PROFIT_3_PCT * _snipTpMult
        val tp2 = TAKE_PROFIT_2_PCT * _snipTpMult
        val tp1 = TAKE_PROFIT_1_PCT * _snipTpMult
        // TP3 - ~75%
        if (pnlPct >= tp3 && mission.extractedPct < 66) {
            return ExitSignal(true, 33, "TP3: +${pnlPct.fmt(0)}%", SniperRank.COLONEL)
        }
        
        // TP2 - ~35%
        if (pnlPct >= tp2 && mission.extractedPct < 33) {
            return ExitSignal(true, 33, "TP2: +${pnlPct.fmt(0)}%", SniperRank.MAJOR)
        }
        
        // TP1 - ~15%
        if (pnlPct >= tp1 && mission.extractedPct == 0) {
            return ExitSignal(true, 33, "TP1: +${pnlPct.fmt(0)}%", SniperRank.CAPTAIN)
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // MOMENTUM FADE DETECTION
        // ═══════════════════════════════════════════════════════════════════
        
        // If buy pressure drops significantly, exit
        // V5.0.8555 — PAPER (until proven): a fade exit at +0.1 % gross banks a net loss; paper waits for cost + 1 %
        if (currentBuyPressure < 45 && com.lifecyclebot.engine.truth.LaneSweep8555.profitExitAllowed(pnlPct)) {
            return ExitSignal(true, 100, "MOMENTUM_FADE: buy%=${currentBuyPressure.toInt()}", getRank(pnlPct))
        }
        
        // Hold time check - don't hold launch plays too long
        val holdTimeSecs = (System.currentTimeMillis() - mission.entryTime) / 1000
        if (holdTimeSecs > 600 && pnlPct < 10) {  // 10 mins with < 10% gain
            return ExitSignal(true, 100, "TIME_LIMIT: ${holdTimeSecs/60}min, only +${pnlPct.fmt(1)}%", 
                if (pnlPct > 0) SniperRank.LIEUTENANT else SniperRank.KIA)
        }
        
        return ExitSignal(false, 0, "HOLD: +${pnlPct.fmt(1)}%", SniperRank.PENDING)
    }
    
    /** Pure native trail decision: no target, hard-stop, partial, momentum or clock is changed. */
    internal fun trailingStopHit8527(mission: SniperMission, currentPrice: Double, pnlPct: Double): Boolean {
        if (!currentPrice.isFinite() || currentPrice <= 0.0 || !pnlPct.isFinite() ||
            !mission.entryPrice.isFinite() || mission.entryPrice <= 0.0 ||
            !mission.highestPrice.isFinite() || mission.highestPrice <= 0.0) return false
        val peakPct = (mission.highestPrice / mission.entryPrice - 1.0) * 100.0
        val nativeTrailPct = when {
            pnlPct > 50.0 -> 15.0
            pnlPct > 25.0 -> 12.0
            pnlPct > 10.0 -> 10.0
            else -> 20.0
        }
        val nativePrice = mission.highestPrice * (1.0 - nativeTrailPct / 100.0)
        val trailPrice = com.lifecyclebot.engine.RunnerTrail8419.nativeTrailPrice8527(
            "PROJECT_SNIPER", mission.entryPrice, peakPct, nativePrice)
        return if (com.lifecyclebot.engine.RunnerExitProfile7277.runnerExits8468("PROJECT_SNIPER", peakPct))
            currentPrice <= trailPrice
        else currentPrice < trailPrice && pnlPct > 5.0
    }

    private fun getRank(pnlPct: Double): SniperRank {
        return when {
            pnlPct >= 100 -> SniperRank.GENERAL
            pnlPct >= 50 -> SniperRank.COLONEL
            pnlPct >= 25 -> SniperRank.MAJOR
            pnlPct >= 10 -> SniperRank.CAPTAIN
            pnlPct >= 0 -> SniperRank.LIEUTENANT
            else -> SniperRank.KIA
        }
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // MISSION COMPLETE
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun completeMission(
        mint: String,
        exitPrice: Double,
        exitSignal: ExitSignal,
        canonicalSlice8527: com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527?,
        expectedMission8527: SniperMission? = null,
    ) {
        // An exit signal (or a failed/pending send) has no settled economics.
        val receipt8527 = canonicalSlice8527 ?: return
        val candidate8527 = expectedMission8527 ?: activeMissions[mint] ?: return
        val authority8527 = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441
        val row8527 = authority8527.getPosition(receipt8527.positionId) ?: return
        if (!com.lifecyclebot.engine.truth.CanonicalLaneIdentity6506.canonical(row8527.lane).equals("PROJECT_SNIPER", true)) return
        if (!receipt8527.terminal || receipt8527.mint != mint ||
            candidate8527.mint != mint || !receipt8527.belongsToHistory8527(row8527)) return
        // Legacy missions have no mode or position ID. Require an unambiguous lifetime.
        if (authority8527.openPositions().any { it.mint == mint } ||
            authority8527.protectiveInventory7807("live").any { it.mint == mint }) return
        val matching8527 = authority8527.closedPositions().filter {
            it.mint == mint && candidate8527.entryTime in it.openedAtMs..it.lastMutationMs
        }.singleOrNull() ?: return
        if (matching8527.positionId != receipt8527.positionId || matching8527.mode != receipt8527.mode) return
        val outcome8527 = runCatching {
            com.lifecyclebot.engine.truth.WholePositionEconomics7835.from(row8527)
        }.getOrNull() ?: return
        val settledSlicePnlLamports8527 = sniperTerminalSliceLamports9552(receipt8527) ?: return
        if (!outcome8527.netSol.isFinite() || !outcome8527.returnPct.isFinite()) return
        // No provider or canonical mutation runs inside this per-key native-map operation.
        var claimed8527: SniperMission? = null
        activeMissions.computeIfPresent(mint) { _, current8527 ->
            if (current8527 === candidate8527) { claimed8527 = current8527; null } else current8527
        }
        val mission = claimed8527 ?: return
        
        val pnlPct = outcome8527.returnPct
        val pnlSol = outcome8527.netSol
        val outcomePnlPct8527 = pnlPct
        try { com.lifecyclebot.engine.UltimateEdgeEngine.enqueueRefresh(mission.mint, mission.symbol, "PROJECT_SNIPER", "SNIPER_CLOSE", outcomePnlPct8527.toInt().coerceIn(-100, 100), "exit_${exitSignal.reason.take(40)}_pnl_${pnlPct.fmt(2)}") } catch (_: Throwable) {}
        

        // Native mission state is a projection. Executor already booked the one profit split
        // after confirmed accounting; this receipt callback must not book it again.
        try {
            com.lifecyclebot.engine.SentienceHooks.recordEngineOutcome("MEME", pnlSol, pnlSol > 0.0)
        } catch (_: Exception) {}

        // Update stats
        // The legacy daily recovery-sizing counter books this terminal slice only.
        // Prior partials may precede today's UTC boundary; whole-lot net is for outcome/learning.
        dailyPnlLamports8527.addAndGet(settledSlicePnlLamports8527)
        
        if (outcomePnlPct8527 >= 0) {
            dailyKills.incrementAndGet()
            when (exitSignal.rank) {
                SniperRank.GENERAL -> lifetimeGenerals.incrementAndGet()
                SniperRank.COLONEL -> lifetimeColonels.incrementAndGet()
                SniperRank.MAJOR -> lifetimeMajors.incrementAndGet()
                else -> {}
            }
        } else {
            dailyKIA.incrementAndGet()
        }
        
        // Record to FluidLearning
        try {
            FluidLearningAI.recordTrade(outcomePnlPct8527 >= 0)
        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "FluidLearning record failed: ${e.message}")
        }
        
        save()
        
        val emoji = exitSignal.rank.emoji
        val title = exitSignal.rank.title
        ErrorLogger.info(TAG, "$emoji MISSION COMPLETE: ${mission.symbol} | " +
            "$title | ${if (pnlPct >= 0) "+" else ""}${pnlPct.fmt(1)}% | " +
            "${pnlSol.fmt(4)}◎ | hold=${(System.currentTimeMillis() - mission.entryTime)/1000}s")
    }
    
    private fun sniperTerminalSliceLamports9552(
        receipt8527: com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527,
    ): Long? {
        val sliceNetSol = receipt8527.realizedPnlSol
        if (!receipt8527.terminal || !sliceNetSol.isFinite()) return null
        return Math.round(sliceNetSol * 1_000_000_000.0)
    }

    /**
     * V5.0.7669 - cumulative canonical partial projection.
     *
     * The TP ladder reads extractedPct to prevent the same rung firing again.
     * Set it from original-vs-remaining canonical raw quantity, never from an
     * advisory exit request. Replaying the same receipt is idempotent.
     */
    fun syncExtractedFromCanonicalPartial7669(
        mint: String,
        originalRaw: java.math.BigInteger,
        remainingRaw: java.math.BigInteger,
    ) {
        if (mint.isBlank() || originalRaw <= java.math.BigInteger.ZERO) return
        if (remainingRaw < java.math.BigInteger.ZERO || remainingRaw > originalRaw) return
        val mission = activeMissions[mint] ?: return
        val sold = originalRaw.subtract(remainingRaw)
        val pct = try {
            sold.multiply(java.math.BigInteger.valueOf(100L))
                .divide(originalRaw)
                .toInt()
                .coerceIn(0, 100)
        } catch (_: Throwable) { return }
        if (pct > mission.extractedPct) {
            mission.extractedPct = pct
            try { save(force = true) } catch (_: Throwable) {}
            try {
                com.lifecyclebot.engine.PipelineHealthCollector
                    .labelInc("PROJECT_SNIPER_EXTRACTED_CANONICAL_7669")
            } catch (_: Throwable) {}
        }
    }

    /** Legacy/manual compatibility setter. Production partials use 7669. */
    fun updateExtracted(mint: String, pct: Int) {
        activeMissions[mint]?.let { it.extractedPct = pct.coerceIn(0, 100) }
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // STATUS & QUERIES
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun hasMission(mint: String): Boolean = activeMissions.containsKey(mint)
    
    fun getMission(mint: String): SniperMission? = activeMissions[mint]
    
    fun getActiveMissions(): List<SniperMission> = activeMissions.values.toList()
    
    fun getActiveMissionCount(): Int = activeMissions.size
    
    fun isEnabled(): Boolean = true  // Always enabled
    
    internal fun dailyLossSizeMultiplier8527(
        dailyPnlSol: Double = dailyPnlLamports8527.get() / 1_000_000_000.0,
    ): Double = if (dailyPnlSol <= -DAILY_MAX_LOSS_SOL) 0.35 else 1.0

    private fun legacySolBpsToLamports8527(value: Long): Long =
        value.coerceIn(Long.MIN_VALUE / 10_000_000L, Long.MAX_VALUE / 10_000_000L) * 10_000_000L

    fun getDailyStats(): DailyStats {
        return DailyStats(
            missions = dailyMissions.get(),
            kills = dailyKills.get(),
            kia = dailyKIA.get(),
            pnlSol = dailyPnlLamports8527.get() / 1_000_000_000.0,
            winRate = if (dailyKills.get() + dailyKIA.get() > 0) {
                dailyKills.get() * 100 / (dailyKills.get() + dailyKIA.get())
            } else 0,
        )
    }
    
    fun getLifetimeStats(): LifetimeStats {
        return LifetimeStats(
            generals = lifetimeGenerals.get(),
            colonels = lifetimeColonels.get(),
            majors = lifetimeMajors.get(),
        )
    }
    
    data class DailyStats(
        val missions: Int,
        val kills: Int,
        val kia: Int,
        val pnlSol: Double,
        val winRate: Int,
    )
    
    data class LifetimeStats(
        val generals: Int,
        val colonels: Int,
        val majors: Int,
    )
    
    /**
     * V5.9.692 — Auto-purge missions that have been open past their max hold time
     * with no resolvable price feed. Called from BotService inner loop + startBot.
     */
    fun sweepStaleMissions(maxHoldSecs: Long = 300L) {
        val now = System.currentTimeMillis()
        // V5.0.7353 — a mission is only stale when its position is gone. The
        // 5-minute purge removed the lane's own tracking from positions that were
        // still open, orphaning them with no sniper exit (WSOS +5% PROJECT_SNIPER
        // held on 5.0.7351). A mission whose canonical position is still open stays.
        val openMints7353 = try {
            com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.openPositions().mapTo(HashSet()) { it.mint }
        } catch (_: Throwable) { null }
        val stale = activeMissions.entries.filter { (mint, m) ->
            (now - m.entryTime) / 1000 > maxHoldSecs && (openMints7353 == null || mint !in openMints7353)
        }
        if (stale.isEmpty()) return
        stale.forEach { (mint, mission) ->
            activeMissions.remove(mint)
            dailyKIA.incrementAndGet()
            ErrorLogger.info(TAG, "🎯 [SNIPER] STALE_PURGE: ${mission.symbol} | " +
                "age=${((now - mission.entryTime)/1000).toInt()}s | auto-KIA")
        }
        ErrorLogger.info(TAG, "🎯 sweepStaleMissions: purged ${stale.size} ghost missions | active=${activeMissions.size}")
        save(force = true)
    }

    /** A forced PAPER stop retires tracking only after exact canonical finality. */
    internal fun retireClosedPaperStop8521(positionId: String) {
        val p = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.getPosition(positionId) ?: return
        if (!com.lifecyclebot.engine.PaperStopLifecycle8521.confirmedClosed(positionId)) return
        // This legacy mission map has no mode key. Preserve it whenever either
        // mode still owns the mint; never discard a same-mint LIVE mission.
        if (com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.openPositions().any { it.mint == p.mint }) return
        val mission = activeMissions[p.mint] ?: return
        if (mission.entryTime > p.lastMutationMs) return
        activeMissions.remove(p.mint, mission)
        save(force = true)
    }

    fun clearAllMissions() {
        activeMissions.clear()
        ErrorLogger.info(TAG, "🎯 All missions cleared")
    }
    
    /**
     * V5.7: Get win rate for perps learning bridge
     */
    fun getWinRatePct(): Int {
        val total = dailyKills.get() + dailyKIA.get()
        return if (total > 0) ((dailyKills.get().toDouble() / total) * 100).toInt() else 0
    }
    
    private fun Double.fmt(decimals: Int) = String.format("%.${decimals}f", this)
}
