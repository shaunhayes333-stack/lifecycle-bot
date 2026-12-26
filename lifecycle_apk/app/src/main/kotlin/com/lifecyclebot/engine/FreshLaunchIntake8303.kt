package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AdmissionBirth8144
import com.lifecyclebot.network.PumpCurveKeys7269
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8303 §A_WITNESSED_LAUNCH_REACHES_THE_LANES_THAT_TRADE_LAUNCHES.
 *
 * Live 5.0.8302: 874 PumpPortal create frames (PUMP_CREATE_MARK_EMITTED_7279=868 passed the create throttle), yet no
 * PUMP_PORTAL_WS row in intake-by-source and PROJECT_SNIPER candidateN=0 (NATIVE_BIRTH_METADATA_HYDRATING=1099). The
 * birth was never lost: AdmissionBirth8144 / PumpCurveKeys7269 / CanonicalTokenBirthTime7440 all hold the create frame's
 * time. The MINT was lost. BotService.admitProtectedMemeIntake parks a live PumpPortal create in probation as "cold pump
 * base" when its liquidity estimate is under $1,500 — a cut calibrated by 7384 on the old estimate (cap x 0.85, ~$4.8k for
 * a 28 SOL create: "only dust launches wait"). 8048 replaced that estimate with the curve's REAL SOL from the cap, which
 * is ~0.02 SOL (~$3) at create, so since 8048 EVERY live create is parked: no token row, no INTAKE phase event (so no
 * PUMP_PORTAL_WS intake row), no lane evaluation and no sniper candidate; the probation exits that could bring it back
 * (timeout, 5 min; withheld by 8292 while the PROBATION pathway loses) all fire after the sniper's 180 s window. The only
 * create-framed mints any lane saw were PumpBandEntry8118 crossings ($10k+, usually past the window); the sniper's 1,099
 * "hydrating" reads were other feeds' launches (Codex / livestream / chain) whose births were still being walked.
 *
 * Rule: a PumpPortal create whose birth is WITNESSED (the create frame, read here from the same maps the sniper reads)
 * and still inside the sniper window is not parked by the depth estimate or the learned source multiplier. The supervisor
 * pressure diversion, the hot-watchlist cap / pump share and every intake, safety, liquidity, FDG and buy-door gate still
 * apply; only the routing changes. A per-minute budget ([HOT_PER_MIN_8303], about the observed create rate) clips bursts;
 * a create over budget is parked exactly as before.
 *
 * Also: the band entry treated ANY token row as "already admitted", but a row the hot watchlist evicted (LRU, it is not
 * removed from status.tokens) is never evaluated again, so a launch evicted before it crossed $10k could not be
 * re-admitted when it did ([rowBlocksBandEntry8303]); and its birth read only the curve-key create time (frames with
 * reserves), not the create frame itself ([createBirthMs8303]).
 */
object FreshLaunchIntake8303 {
    const val SOURCE_8303 = "PUMP_PORTAL_WS"
    /** The launch tape's promotion tag (BotService.promoteHotLaunchNow7921): a pathway, not a discovery feed. */
    private const val HEAT_TAG_8303 = "LAUNCH_HEAT_7921"
    /** ProjectSniperAI.MAX_TOKEN_AGE_SECONDS (180 s): the window a create must reach the sniper inside. */
    const val HOT_WINDOW_MS_8303 = 180_000L
    /** At most this many fresh creates go hot per rolling minute (5.0.8302: 868 creates in 37 min, ~23/min). */
    private const val HOT_PER_MIN_8303 = 24
    private const val MINUTE_MS_8303 = 60_000L
    private const val CLOCK_SKEW_MS_8303 = 60_000L

    // ── pure ──

    /** Pure: a PumpPortal create whose witnessed birth ([createBirthMs]) is inside the sniper window at [nowMs]. */
    fun freshCreate8303(source: String, createBirthMs: Long?, nowMs: Long): Boolean =
        source.trim().equals(SOURCE_8303, ignoreCase = true) && createBirthMs != null && createBirthMs > 0L &&
            nowMs - createBirthMs in -CLOCK_SKEW_MS_8303..HOT_WINDOW_MS_8303

    /**
     * Pure (V5.0.9455 §THE_COIN_NOT_THE_PATH): a coin the pump.fun program made whose create was witnessed inside the sniper
     * window is a fresh launch whichever path promoted it. Owner, 12 Dec 22:28: "decisions are meant to be inside 5-10
     * seconds". 22:18 report (5.0.9454): heard -> decision p50 92 s, launch-tape coins p50 125 s; intakePark9405 parked 400
     * promotions in 7.4 min (COLD_OR_SOURCE_BRAIN@HEARD_NUDGE_9079 144, @LAUNCH_PRINTS 60, @PUMP_LIVESTREAM 31,
     * @CHAIN_CURVE_READ 25) while freshLaunch8303 sent 28 hot with its budget never full (parkedBudget=0): the exemption read
     * the promotion's SOURCE (PUMP_PORTAL_WS only), so the same launch heard on its own prints, nudged after 5 s unheard or
     * read off its curve was parked on the source's pooled record until a later print milestone. The coin's own witnessed
     * birth decides; the per-minute budget, the supervisor pressure park and every gate after intake are unchanged.
     */
    fun youngWitnessed9455(pumpMint: Boolean, createBirthMs: Long?, nowMs: Long): Boolean =
        pumpMint && createBirthMs != null && createBirthMs > 0L && nowMs - createBirthMs in -CLOCK_SKEW_MS_8303..HOT_WINDOW_MS_8303

    /**
     * Pure (V5.0.9729 §A_COIN_CALLED_FOR_A_DECISION_IS_NOT_COLD): 25 Dec report, 84 min live — 985 coins handed to the fast lane
     * by the heard clock (and 88 by their print milestones or their own curve read) were parked here as "nobody trades it", and
     * 1,213 of the 1,690 coins first heard on an executed trade never got a lane's answer. The print that made the coin heard
     * was filed to the launch database, never to the volume this park reads; the birth of a coin heard mid-life has no create
     * witness, so the fresh-launch exemption could not see it either; and paper mode never parks, so paper judged coins live
     * did not. A coin one of these paths called for a decision is judged when its own curve holds money ([liquidityUsd] at
     * least a dollar: somebody bought it). An empty curve still waits for its first buyer. Every later gate is unchanged.
     */
    fun calledForDecision9729(source: String, liquidityUsd: Double): Boolean =
        liquidityUsd.isFinite() && liquidityUsd >= 1.0 && source.trim().uppercase() in CALLED_9729

    private val CALLED_9729 = setOf("HEARD_NUDGE_9079", "LAUNCH_PRINTS_8942", "CHAIN_CURVE_READ_8951", "SURVIVOR_RELOOK_9582",
        com.lifecyclebot.engine.truth.ChartTurn9727.ORIGIN)   // V5.0.9751 — a launch coming back on its own money trigger

    /** Pure: fewer than [perMin] fresh creates went hot in the minute before [nowMs]. */
    fun budgetOpen8303(recentHotMs: Collection<Long>, nowMs: Long, perMin: Int = HOT_PER_MIN_8303): Boolean =
        recentHotMs.count { nowMs - it in 0L until MINUTE_MS_8303 } < perMin

    /**
     * Pure: does intake park the row in probation? [pressurePark] (supervisor pressure) always parks; the cold-pump /
     * source-brain park ([wouldPark]) does not apply to an [exempt] fresh witnessed create.
     */
    fun parkDecision8303(wouldPark: Boolean, pressurePark: Boolean, exempt: Boolean): Boolean =
        pressurePark || (wouldPark && !exempt)

    /**
     * Pure (V5.0.8631, D5): a create that went hot through [park8303] at [hotAtMs] is exempt from the hot list's 35 % pump
     * share while it is inside the sniper window. The share cap was meant to stop dust, which the cold-pump park and this
     * object's per-minute budget already handle; every intake, safety and buy-door gate still applies.
     */
    fun pumpShareExempt8631(hotAtMs: Long?, nowMs: Long): Boolean =
        hotAtMs != null && hotAtMs > 0L && nowMs - hotAtMs in -CLOCK_SKEW_MS_8303..HOT_WINDOW_MS_8303

    /** Pure: an existing row blocks a band entry only while it is still evaluated (watched) or held. */
    fun rowBlocksBandEntry8303(rowExists: Boolean, watched: Boolean, held: Boolean): Boolean =
        rowExists && (watched || held)

    /** Pure: the earliest plausible direct create witness among [witnesses] (null / non-positive ignored). */
    fun earliestBirth8303(witnesses: List<Long?>): Long? = witnesses.filterNotNull().filter { it > 0L }.minOrNull()

    /**
     * Pure: provenance of a launch-tape promotion. A mint whose PumpPortal create frame was witnessed is a PumpPortal
     * launch and is filed under that feed first (its forward-label cell is PUMP_PORTAL_WS|...); the tape is a pathway.
     */
    fun heatSources8303(createFrameWitnessed: Boolean): Set<String> =
        if (createFrameWitnessed) linkedSetOf(SOURCE_8303, HEAT_TAG_8303) else linkedSetOf(HEAT_TAG_8303, SOURCE_8303)

    // ── runtime ──

    private val recentHot = ConcurrentLinkedDeque<Long>()
    private val hot = AtomicLong(0)
    private val parkedBudget = AtomicLong(0)
    private val hotByCoin9455 = AtomicLong(0)
    private val parkedStale = AtomicLong(0)
    private val bandReadmits = AtomicLong(0)
    /** V5.0.8631 — mint -> when it went hot through [park8303] (bounded; read by the pump-share exemption). */
    private val hotAt8631 = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private const val HOT_AT_CAP_8631 = 512

    private fun count8303(label: String) {
        try { PipelineHealthCollector.labelInc(label) } catch (_: Throwable) {}
    }

    /** The mint's witnessed pump create time: the curve-key create (frame with reserves) or any create frame / coin record. */
    fun createBirthMs8303(mint: String): Long? = earliestBirth8303(listOf(
        try { PumpCurveKeys7269.createdAtMs7280(mint) } catch (_: Throwable) { null },
        try { AdmissionBirth8144.pumpCreateMs8144(mint) } catch (_: Throwable) { null },
    ))

    /**
     * BotService.admitProtectedMemeIntake (one line): the probation park decision. Only a park the cold-pump base or the
     * source brain would make is re-read; a fresh witnessed create inside the window and the budget goes hot.
     */
    fun park8303(wouldPark: Boolean, pressurePark: Boolean, source: String, mint: String, nowMs: Long = System.currentTimeMillis(), volumeH1: Double = 0.0): Boolean =
        parkInner8303(wouldPark, pressurePark, source, mint, nowMs).also { parked ->
            // V5.0.9405 — every park counted by kind and origin using the supplied volume
            if (parked) try { com.lifecyclebot.engine.truth.IntakePark9405.note9405(
                com.lifecyclebot.engine.truth.IntakePark9405.kind9405(false, wouldPark && !pressurePark, pressurePark), source, volumeH1, mint) } catch (_: Throwable) {}
        }

    private fun parkInner8303(wouldPark: Boolean, pressurePark: Boolean, source: String, mint: String, nowMs: Long): Boolean {
        if (pressurePark || !wouldPark) return parkDecision8303(wouldPark, pressurePark, exempt = false)
        // Direct creation witnesses only. An older chain timestamp can veto a late create frame.
        val birth9455 = earliestBirth8303(listOf(createBirthMs8303(mint),
            AdmissionBirth8144.chainMintInitMs8179(mint), AdmissionBirth8144.oldestSignatureMs8169(mint)))
        val byCoin9455 = !freshCreate8303(source, birth9455, nowMs) &&
            youngWitnessed9455(try { com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint) } catch (_: Throwable) { false }, birth9455, nowMs)
        if (!freshCreate8303(source, birth9455, nowMs) && !byCoin9455) {
            if (source.trim().equals(SOURCE_8303, ignoreCase = true)) { parkedStale.incrementAndGet(); count8303("FRESH_CREATE_PARKED_NO_WITNESS_8303") }
            return true
        }
        if (byCoin9455) { hotByCoin9455.incrementAndGet(); count8303("FRESH_CREATE_HOT_BY_COIN_9455") }
        val open = synchronized(recentHot) {
            while (true) {
                val head = recentHot.peekFirst() ?: break
                if (nowMs - head >= MINUTE_MS_8303 || head > nowMs + CLOCK_SKEW_MS_8303) recentHot.pollFirst() else break
            }
            val prior = hotAt8631[mint.trim()]
            if (prior != null && nowMs - prior in 0L until MINUTE_MS_8303) return@synchronized true
            val ok = budgetOpen8303(recentHot, nowMs)
            if (ok) {
                recentHot.addLast(nowMs)
                noteHot8631(mint, nowMs)
            }
            ok
        }
        if (!open) { parkedBudget.incrementAndGet(); count8303("FRESH_CREATE_PARKED_BUDGET_8303"); return true }
        hot.incrementAndGet()
        count8303("FRESH_CREATE_HOT_8303")
        return parkDecision8303(wouldPark, pressurePark, exempt = true)
    }

    private fun noteHot8631(mint: String, nowMs: Long) {
        if (hotAt8631.size >= HOT_AT_CAP_8631) hotAt8631.entries.removeIf { !pumpShareExempt8631(it.value, nowMs) }
        if (hotAt8631.size >= HOT_AT_CAP_8631) hotAt8631.clear()
        hotAt8631[mint.trim()] = nowMs
    }

    /** GlobalTradeRegistry pump-share cap / BotService source rebalance (V5.0.8631): [mint] went hot here and is still fresh. */
    fun hotCreate8631(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean =
        pumpShareExempt8631(hotAt8631[mint.trim()], nowMs)

    /** BotService.bandEntry8118: true when an existing row is still evaluated or held (the band entry then stands down). */
    fun rowWatched8303(rowExists: Boolean, mint: String): Boolean {
        if (!rowExists) return false
        val watched = try { GlobalTradeRegistry.isWatching(mint) } catch (_: Throwable) { true }
        val held = try { HeldPositionSupervisor7246.isHeld(mint) } catch (_: Throwable) { true }
        val blocks = rowBlocksBandEntry8303(rowExists, watched, held)
        if (!blocks) { bandReadmits.incrementAndGet(); count8303("PUMP_BAND_ENTRY_STALE_ROW_READMIT_8303") }
        return blocks
    }

    /** BotService.promoteHotLaunchNow7921: the provenance of a tape promotion admitted without a row. */
    fun heatSourcesFor8303(mint: String): Set<String> =
        heatSources8303(try { AdmissionBirth8144.createFrameMs8169(mint) != null } catch (_: Throwable) { false })

    fun statusLine8303(): String =
        "freshLaunch8303[hot=${hot.get()} hotByCoin9455=${hotByCoin9455.get()} parkedBudget=${parkedBudget.get()} parkedNoWitness=${parkedStale.get()} " +
            "bandStaleRowReadmits=${bandReadmits.get()} budget=$HOT_PER_MIN_8303/min window=${HOT_WINDOW_MS_8303 / 1000}s]"
}
