package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8343 §A_DEFERRAL_ENDS_WHEN_THE_DATA_ARRIVES — a candidate refused LANE_LIQ_UNHYDRATED_DEFER / MCAP_UNHYDRATED_DEFER
 * is re-evaluated as soon as the curve / pool liquidity is read, inside the launch window, not left to the next scanner
 * cycle.
 *
 * 5.0.8341: James (8HPCC…) MOONSHOT peak +2,305 %, birth age 2.7 s, liqUsd = 0.0, every native lane
 * LANE_LIQ_UNHYDRATED_DEFER, handoff = EMITTED:MOONSHOT — then nothing: the curve hydrated seconds later and no one asked
 * the lanes again (DARK +14,114 % the same way). 8330 fixed the twin for a missing TokenState (the arrival resumes the
 * same task); this is the same hook for liquidity.
 *
 * HOW. The native desk remembers each UNHYDRATED_DEFER refusal per mint with its lanes and the candidate version
 * ([noteDeferred8343]). Every hydration write — LiquidityTruth8037.hydrate8037 filling a 0 tick, CurveReserves7951 reading
 * the curve, OnChainDepth8038 answering a vault read — calls [onHydrated8343] / [onCurveRead8343] / [onDepthRead8343]:
 * a remembered deferral inside [DEFER_MEMORY_MS_8343] and inside the launch window is QUEUED ([queue8343], pure) with
 * the ORIGINAL version carried, and the hand-off task waiting on it resumes (HandoffReceiverTasks8153.onHydrated8343).
 * A queued mint rides the next cycle's priority window ([targets8343] joins HandoffPriority8190's targets, like a pending
 * receiver task) for its lanes and the grab lane; the desk's next evaluation of it counts EVALUATED and, when any lane
 * turned eligible, ADMITTED ([onEvaluated8343]). Bounded, no fabricated liquidity: a write of 0 queues nothing.
 */
object HydrationReeval8343 {
    const val DEFER_MEMORY_MS_8343 = 5L * 60_000L
    const val QUEUE_TTL_MS_8343 = 120_000L
    private const val MAX_8343 = 2_048

    data class Deferred8343(val mint: String, val lanes: Set<String>, val reason: String, val version: Long, val atMs: Long)
    data class Queued8343(val mint: String, val lanes: Set<String>, val version: Long, val queuedAtMs: Long, val deadlineMs: Long, val liquidityUsd: Double, val source: String, val anyEligible: Boolean = false)

    private val deferred = ConcurrentHashMap<String, Deferred8343>()
    private val queued = ConcurrentHashMap<String, Queued8343>()
    private val queuedN = AtomicLong(0)
    private val evaluatedN = AtomicLong(0)
    private val admittedN = AtomicLong(0)
    private val outsideWindow = AtomicLong(0)
    private val expired = AtomicLong(0)

    // ── pure ──

    /** Pure: is [reason] a liquidity / mcap not-yet-read deferral (never a judgement)? */
    fun unhydratedDefer8343(reason: String?): Boolean {
        val r = reason?.uppercase()?.replace(' ', '_').orEmpty()
        return r.contains("UNHYDRATED_DEFER") || r.contains("LIQ_UNHYDRATED") || r.contains("MCAP_UNHYDRATED")
    }

    /**
     * Pure: the queued row a hydration write makes from the remembered deferral [d], or null — no deferral, liquidity still
     * unread, the deferral older than [DEFER_MEMORY_MS_8343], or the coin proven past the launch window ([windowMinutes]).
     * The row carries the deferral's own candidate version.
     */
    fun queue8343(d: Deferred8343?, liquidityUsd: Double, ageMinutes: Double?, windowMinutes: Double, nowMs: Long, source: String = "HYDRATE"): Queued8343? {
        if (d == null || !liquidityUsd.isFinite() || !(liquidityUsd > 0.0)) return null
        if (nowMs - d.atMs !in 0L..DEFER_MEMORY_MS_8343) return null
        if (ageMinutes != null && ageMinutes.isFinite() && windowMinutes.isFinite() && ageMinutes > windowMinutes) return null
        return Queued8343(d.mint, d.lanes, d.version, nowMs, nowMs + QUEUE_TTL_MS_8343, liquidityUsd, source)
    }

    /** Pure: a remembered deferral merged with a new lane's refusal (the first version and time stand). */
    fun remember8343(prior: Deferred8343?, mint: String, lane: String, reason: String, version: Long, nowMs: Long): Deferred8343 {
        val l = lane.trim().uppercase()
        if (prior == null || nowMs - prior.atMs > DEFER_MEMORY_MS_8343) return Deferred8343(mint, setOf(l), reason, version, nowMs)
        return prior.copy(lanes = prior.lanes + l, version = if (prior.version > 0L) prior.version else version)
    }

    // ── runtime ──

    /** RunnerGrabLane8343.reviewNative8343: [lane] refused [mint] on an unhydrated input at candidate [version]. */
    fun noteDeferred8343(mint: String, lane: String, reason: String, version: Long, nowMs: Long = System.currentTimeMillis()) {
        if (mint.isBlank()) return
        if (deferred.size > MAX_8343) deferred.entries.removeIf { nowMs - it.value.atMs > DEFER_MEMORY_MS_8343 }
        deferred.compute(mint) { _, prior -> remember8343(prior, mint, lane, reason, version, nowMs) }
    }

    private fun ageMinutes(ts: TokenState?, nowMs: Long): Double? =
        if (ts == null) null else try { com.lifecyclebot.engine.truth.CanonicalTokenBirthTime7440.resolvedAgeMinutes(ts, nowMs) } catch (_: Throwable) { null }

    private fun window(): Double = try { com.lifecyclebot.v3.V3EngineManager.launchAgeWindowMinutes8140() } catch (_: Throwable) { 360.0 }

    /** A launch-age deadline belongs to a launch-only receiver. Established
     * token lanes still need a retry when their requested market data arrives;
     * each native lane evaluates its own age and setup rules on that retry.
     */
    internal fun retryWindow8521(lanes: Set<String>, launchWindowMinutes: Double): Double =
        if (lanes.isNotEmpty() && lanes.all {
            com.lifecyclebot.engine.truth.CanonicalLaneIdentity6506.desk8392(it) == "PROJECT_SNIPER"
        }) launchWindowMinutes else Double.POSITIVE_INFINITY

    // ── V5.0.8345 §EVERY_LIQUIDITY_WRITE_IS_A_HYDRATION — 5.0.8344 audit: 57 tasks deferred for missing data, 51 without
    // TokenState, 0 resumed. Traced from the write sites: only LiquidityTruth8037.write8343, CurveReserves7951.put and
    // OnChainDepth8038.fetch called here, and the hand-off task was resumed ONLY when a native UNHYDRATED deferral had been
    // remembered and queued. The tick writes that actually fill a coin's liquidity in practice were unhooked: the watchlist
    // intake (admitProtectedMemeIntake, both the fresh and the existing TokenState), the DexScreener pair poll
    // (processTokenCycle), the DexScreener WS frame (DataOrchestrator), the Birdeye overview fallback, the Raydium TVL fill
    // (LaneAgeLiquidityTruth8140) and the verified chain depth (OnChainDepth8038.verifyBeforeBuy). They now write through
    // [writeTick8345], and every arrival asks the task directly ([arrival8345]) whether or not the native desk remembered a
    // deferral. Nothing is invented: a 0 / NaN write hydrates nothing.
    private val whyNotQueued8345 = ConcurrentHashMap<String, AtomicLong>()
    private val tickWrites8345 = ConcurrentHashMap<String, AtomicLong>()   // source -> first-fill writes

    private fun whyNot(why: String) {
        if (whyNotQueued8345.size >= 32 && !whyNotQueued8345.containsKey(why)) return
        whyNotQueued8345.computeIfAbsent(why) { AtomicLong(0) }.incrementAndGet()
    }

    /** Pure: is [usd] a liquidity READING (finite, above 0) that fills an unread tick ([before] <= 0)? */
    fun firstFill8345(before: Double, usd: Double): Boolean = !(before > 0.0) && usd.isFinite() && usd > 0.0

    /**
     * The provider tick write: [usd] observed by [source] ([rank], at [observedAtMs]) is OFFERED to the one store
     * (TokenFacts.writeLiquidity, V5.0.8551), which keeps it only when it is the newest / strongest reading and fires the
     * hydration arrival on a first fill. Superseded (V5.0.8345): this function wrote the field itself, whatever the chain
     * held a second earlier. Returns true when the stored value changed.
     */
    fun writeTick8345(ts: TokenState, usd: Double, source: String, rank: Int,
                      observedAtMs: Long = System.currentTimeMillis(), nowMs: Long = System.currentTimeMillis()): Boolean {
        val before = ts.lastLiquidityUsd
        val changed = com.lifecyclebot.engine.truth.TokenFacts.writeLiquidity(ts, usd, source, rank, observedAtMs, nowMs)
        if (changed && firstFill8345(before, usd)) tickWrites8345.computeIfAbsent(source) { AtomicLong(0) }.incrementAndGet()
        return changed
    }

    /**
     * BotService.admitProtectedMemeIntake: a real intake observation writes the tick; returns whether it did.
     * V5.0.8418 — superseded V5.9.769 max-take (the largest historical figure survived a drained pool): a newer real
     * observation replaces the tick up or down; a cap-derived intake figure never writes (its depth is read from the
     * chain instead), and a tick the chain currently holds is not overwritten by an API figure.
     */
    fun intakeLiquidity8345(ts: TokenState, liquidityUsd: Double): Boolean {
        val lt = com.lifecyclebot.engine.truth.LiquidityTruth8037
        val capDerived = lt.isCapDerived8418(ts.mint, liquidityUsd)
        if (capDerived) {
            lt.noteIntake8418(capDerived = true, lowered = false)
            try { com.lifecyclebot.engine.truth.OnChainDepth8038.needDepth8047(ts) } catch (_: Throwable) {}
            return false
        }
        if (!lt.intakeWrites8418(ts.lastLiquidityUsd, liquidityUsd, false, lt.chainHeld8418(ts))) return false
        if (ts.lastLiquidityUsd > 0.0 && liquidityUsd < ts.lastLiquidityUsd) lt.noteIntake8418(capDerived = false, lowered = true)
        return writeTick8345(ts, liquidityUsd, "INTAKE", com.lifecyclebot.engine.truth.TokenFacts.Rank.AGGREGATE)
    }

    /** BotService.processTokenCycle: the DexScreener pair poll's figure, unless the 7323 curve-keep rule holds the last positive one. */
    fun pollLiquidity8345(ts: TokenState, pairLiquidityUsd: Double, curveKeep7323: Boolean, keptLabel7323: String = "CURVE_LIQUIDITY_KEPT_ON_ZERO_POLL_7323") {
        if (curveKeep7323) { try { PipelineHealthCollector.labelInc(keptLabel7323) } catch (_: Throwable) {}; return }
        writeTick8345(ts, pairLiquidityUsd, "DEX_PAIR_POLL", com.lifecyclebot.engine.truth.TokenFacts.Rank.PROVIDER)
    }

    /** LiquidityTruth8037: the tick liquidity of [ts] was just written from 0 to [liquidityUsd]. */
    fun onHydrated8343(ts: TokenState, liquidityUsd: Double, nowMs: Long = System.currentTimeMillis(), source: String = "HYDRATE_8037") {
        arrival8345(ts.mint, ts, liquidityUsd, nowMs, source)
    }

    /** CurveReserves7951: the curve of [mint] was read ([realSol] real SOL). Two map reads when nothing waits on it. */
    fun onCurveRead8343(mint: String, realSol: Double, nowMs: Long = System.currentTimeMillis()) {
        val solUsd = try { WalletManager.lastKnownSolPrice } catch (_: Throwable) { 0.0 }
        val usd = if (realSol.isFinite() && realSol > 0.0 && solUsd > 0.0) realSol * solUsd else 0.0
        arrival8345(mint, null, usd, nowMs, "CURVE_READ_7951")
    }

    /** OnChainDepth8038: the pool vaults of [mint] answered with [depthUsd]. */
    fun onDepthRead8343(mint: String, depthUsd: Double, nowMs: Long = System.currentTimeMillis()) {
        // V5.0.8551 — the vault answer is a CHAIN fact of the store the moment it arrives (it used to wait for a decision
        // to run LiquidityTruth8037.hydrate8037). A first fill fires the arrival inside the store's write.
        val ts = try { BotService.status.tokens[mint.trim()] } catch (_: Throwable) { null }
        val fills = ts != null && !(ts.lastLiquidityUsd > 0.0)
        val wrote = ts != null && com.lifecyclebot.engine.truth.TokenFacts.writeLiquidity(ts, depthUsd, "CHAIN_VAULT_8038",
            com.lifecyclebot.engine.truth.TokenFacts.Rank.CHAIN, nowMs)
        if (!(fills && wrote)) arrival8345(mint, null, depthUsd, nowMs, "DEPTH_READ_8038")
    }

    /**
     * V5.0.8345 — one arrival path: the remembered native deferral (if any) is queued for re-evaluation, and the hand-off
     * task awaiting hydration on this mint is resumed whether or not a native deferral was remembered (the task can be
     * deferred for liquidity by the rescue claim / a pre-FDG gate, which the native desk never saw).
     */
    private fun arrival8345(mint: String, ts0: TokenState?, liquidityUsd: Double, nowMs: Long, source: String) {
        if (mint.isBlank()) return
        val d = deferred[mint]
        val queuedNow = if (d != null) enqueue(d, ts0 ?: (try { BotService.status.tokens[mint] } catch (_: Throwable) { null }), liquidityUsd, nowMs, source) else false
        if (!queuedNow && liquidityUsd.isFinite() && liquidityUsd > 0.0) {
            try { HandoffReceiverTasks8153.onHydrated8343(mint, nowMs) } catch (_: Throwable) {}
        }
    }

    private fun enqueue(d: Deferred8343, ts: TokenState?, liquidityUsd: Double, nowMs: Long, source: String): Boolean {
        if (queued[d.mint]?.let { nowMs <= it.deadlineMs } == true) { whyNot("ALREADY_QUEUED"); return false }
        val age = ageMinutes(ts, nowMs)
        val retryWindow = retryWindow8521(d.lanes, window())
        val row = queue8343(d, liquidityUsd, age, retryWindow, nowMs, source)
        if (row == null) {
            if (age != null && age.isFinite() && age > retryWindow) { outsideWindow.incrementAndGet(); deferred.remove(d.mint); whyNot("OUTSIDE_LAUNCH_WINDOW") }
            else if (!(liquidityUsd.isFinite() && liquidityUsd > 0.0)) whyNot("LIQUIDITY_STILL_UNREAD")
            else whyNot("DEFERRAL_OLDER_THAN_MEMORY")
            return false
        }
        deferred.remove(d.mint)
        if (queued.size > MAX_8343) queued.entries.removeIf { nowMs > it.value.deadlineMs }
        queued[d.mint] = row
        queuedN.incrementAndGet()
        try { HandoffReceiverTasks8153.onHydrated8343(d.mint, nowMs) } catch (_: Throwable) {}
        try {
            PipelineHealthCollector.labelInc("HYDRATION_REEVAL_QUEUED_8343")
            ForensicLogger.lifecycle("HYDRATION_REEVAL_QUEUED_8343", "mint=${d.mint.take(10)} lanes=${d.lanes.joinToString(",")} version=${d.version} " +
                "liqUsd=${liquidityUsd.toInt()} ageMin=${age?.let { "%.1f".format(it) } ?: "?"} source=$source deferredFor=${d.reason.take(48)} action=reevaluate_next_cycle_priority_window")
        } catch (_: Throwable) {}
        return true
    }

    /** V5.0.8345 — the first-fill tick writes by source and the queue refusals by reason (tests and the status line). */
    fun hydrationCounts8345(): Pair<Map<String, Long>, Map<String, Long>> =
        tickWrites8345.mapValues { it.value.get() } to whyNotQueued8345.mapValues { it.value.get() }

    /** HandoffPriority8190: the queued mints (mint -> deadline) that ride the next cycle's priority window. */
    fun targets8343(nowMs: Long = System.currentTimeMillis()): List<Pair<String, Long>> {
        scanQuiet9941(nowMs)
        val live = ArrayList<Pair<String, Long>>()
        for ((m, q) in queued) {
            if (nowMs <= q.deadlineMs) live.add(m to q.deadlineMs)
            else { queued.remove(m, q); expired.incrementAndGet() }
        }
        return live.sortedBy { it.second }.take(HandoffPriority8190.MAX_TARGETS_8190)
    }

    /** The version a queued re-evaluation of [mint] carries, or null when none is queued. */
    fun carriedVersion8343(mint: String, nowMs: Long = System.currentTimeMillis()): Long? =
        queued[mint]?.takeIf { nowMs <= it.deadlineMs }?.version

    /** Only an authoritative read of a waiting desk can consume that desk's retry. */
    fun onEvaluated8343(mint: String, opinions: Map<String, SpecialistBrainBridge7542.Opinion>, nowMs: Long) {
        queued.computeIfPresent(mint) { _, q ->
            if (nowMs < q.queuedAtMs) return@computeIfPresent q
            if (nowMs > q.deadlineMs) {
                expired.incrementAndGet()
                return@computeIfPresent null
            }
            val answered = q.lanes.filter { opinions[it]?.authoritative == true }
            if (answered.isEmpty()) return@computeIfPresent q
            val eligible = q.anyEligible || answered.any { opinions[it]?.eligible == true }
            val remaining = q.lanes - answered.toSet()
            if (remaining.isNotEmpty()) return@computeIfPresent q.copy(lanes = remaining, anyEligible = eligible)
            evaluatedN.incrementAndGet()
            if (eligible) admittedN.incrementAndGet()
            try {
                PipelineHealthCollector.labelInc(if (eligible) "HYDRATION_REEVAL_ADMITTED_8343" else "HYDRATION_REEVAL_EVALUATED_8343")
                ForensicLogger.lifecycle("HYDRATION_REEVAL_EVALUATED_8343", "mint=${mint.take(10)} version=${q.version} waitedMs=${nowMs - q.queuedAtMs} eligible=$eligible source=${q.source}")
            } catch (_: Throwable) {}
            null
        }
    }

    // ── V5.0.9941 §A_COIN_REFUSED_BEFORE_ITS_BUYERS_IS_ASKED_AGAIN_WHEN_THEY_COME (R937) — owner 17 Dec: "we have to relook
    //    at coins"; 31 Dec: the runner lanes' 15 MOONSHOT "score_21_below_30" refusals (5.0.9902 report) were each read at a first
    //    look before the coin's buyers came: a sub-$10k curve scores 18 for its cap and 3 for its depth, 0 for volume and buying
    //    it has not had yet. MIL (+1,495 %) was decided at 6 s on 1 buy and 4 sells and its own buying ran from 60 s to 5 min;
    //    DRIPNODE (+1,660 %) at 9 s on one wallet's 37.55 SOL, its run from 65 s. A data deferral was asked again when its data
    //    came (above); a refusal on what was read was not, so a coin whose buyers arrived later was never looked at again.
    //    Now a lane's refusal on its read of a coin that was not running at the time ([scoreRefusal9941]: below its own score
    //    or ensemble bar, no continuation) is remembered, and when the coin's own wave starts (ChartDirection9607.runNow9840:
    //    its own buyers arriving, wallet-capped and boost-free, no fresh selling, not stalled at its top) inside its launch
    //    window and [QUIET_MEMORY_MS_9941], the lanes are asked again on the next cycle, the same way a hydrated deferral is.
    //    Nothing is bought by this: each lane, the chart wait and the admission decide again on the coin's new read.
    const val QUIET_MEMORY_MS_9941 = 10L * 60_000L
    private const val QUIET_SCAN_9941 = 64
    private val quiet9941 = ConcurrentHashMap<String, Deferred8343>()
    private val quietNoted9941 = AtomicLong(0)
    private val waveQueued9941 = AtomicLong(0)
    /** V5.0.9942: the full pass for a coin whose wave started after it left the watchlist (BotService wires dispatchArmed9054). */
    @Volatile var onWave9942: ((String, String) -> Unit)? = null
    const val ORIGIN_9942 = "OWN_WAVE_9942"
    private val readmitted9942 = AtomicLong(0)
    private val quietTurn9941 = java.util.concurrent.atomic.AtomicInteger(0)

    /** Pure: a lane's refusal on what it read (below its own bar, no continuation), never a safety, data or structure stop. */
    fun scoreRefusal9941(reason: String?): Boolean {
        val r = reason?.uppercase().orEmpty()
        return r.contains("THRESHOLD_FAIL") || SCORE_BELOW_9941.containsMatchIn(r) || r.contains("OWN_ENSEMBLE_BELOW") ||
            r.contains("NO_CONTINUATION")
    }
    private val SCORE_BELOW_9941 = Regex("SCORE_\\d+_BELOW_\\d+")

    /** RunnerGrabLane8343.reviewNative8343: [lane] refused [mint] on its read while the coin was [running] or not. */
    fun noteQuiet9941(mint: String, lane: String, reason: String, version: Long, running: Boolean, nowMs: Long = System.currentTimeMillis()) {
        if (mint.isBlank() || running) return
        if (quiet9941.size > MAX_8343) quiet9941.entries.removeIf { nowMs - it.value.atMs > QUIET_MEMORY_MS_9941 }
        quiet9941.compute(mint) { _, prior -> remember8343(prior, mint, lane, reason, version, nowMs) }
        quietNoted9941.incrementAndGet()
    }

    /** Pure: the queued row the coin's own new wave makes from its remembered refusal [d], or null. */
    fun waveQueue9941(d: Deferred8343?, running: Boolean, ageMinutes: Double?, windowMinutes: Double, nowMs: Long): Queued8343? {
        if (d == null || !running) return null
        if (nowMs - d.atMs !in 0L..QUIET_MEMORY_MS_9941) return null
        if (ageMinutes != null && ageMinutes.isFinite() && windowMinutes.isFinite() && ageMinutes > windowMinutes) return null
        return Queued8343(d.mint, d.lanes, d.version, nowMs, nowMs + QUEUE_TTL_MS_8343, Double.NaN, "OWN_WAVE_9941")
    }

    /** A bounded turn over the remembered refusals: each coin whose own wave has started is queued once for its lanes. */
    private fun scanQuiet9941(nowMs: Long) {
        if (quiet9941.isEmpty()) return
        val keys = quiet9941.keys.toList()
        val start = Math.floorMod(quietTurn9941.getAndAdd(QUIET_SCAN_9941), keys.size)
        val win = window()
        for (k in 0 until minOf(QUIET_SCAN_9941, keys.size)) {
            val m = keys[(start + k) % keys.size]
            val d = quiet9941[m] ?: continue
            if (nowMs - d.atMs > QUIET_MEMORY_MS_9941) { quiet9941.remove(m, d); continue }
            if (queued[m]?.let { nowMs <= it.deadlineMs } == true) continue
            val ts = try { BotService.status.tokens[m] } catch (_: Throwable) { null }
            if (ts == null) {
                // V5.0.9942 — off the watchlist (it keeps a coin 60 s to 5 min; MIL's and DRIPNODE's waves came at 60-76 s): the
                // coin's own tape, which feeds its record (TradeTape8100 -> CoinRecord9909) for every coin the feeds hear,
                // reads the wave; the coin is put back and passed through every lane at once ([onWave9942]).
                val running = try { com.lifecyclebot.engine.truth.ChartDirection9607.runNowOf9942(m, nowMs, false) } catch (_: Throwable) { false }
                val age = try { com.lifecyclebot.engine.truth.CoinRecord9909.life9909(m, nowMs)?.birthAgeMin } catch (_: Throwable) { null }
                if (waveQueue9941(d, running, age, win, nowMs) == null) continue
                val back = onWave9942 ?: continue
                quiet9941.remove(m, d)
                try { back(m, "$ORIGIN_9942:${d.atMs}") ; readmitted9942.incrementAndGet() } catch (_: Throwable) {}
                continue
            }
            val running = try { com.lifecyclebot.engine.truth.ChartDirection9607.runNow9840(ts, nowMs) } catch (_: Throwable) { false }
            val row = waveQueue9941(d, running, ageMinutes(ts, nowMs), win, nowMs) ?: continue
            queued[m] = row; quiet9941.remove(m, d)
            queuedN.incrementAndGet(); waveQueued9941.incrementAndGet()
        }
    }

    fun statusLine8343(nowMs: Long = System.currentTimeMillis()): String {
        val (writes, notQueued) = hydrationCounts8345()  // V5.0.8345
        return "hydrationReeval8343[queued=${queuedN.get()} evaluated=${evaluatedN.get()} admitted=${admittedN.get()} pending=${queued.count { nowMs <= it.value.deadlineMs }} " +
            "deferredRemembered=${deferred.size} quiet9941=${quiet9941.size}/${quietNoted9941.get()} waveQueued9941=${waveQueued9941.get()} readmitted9942=${readmitted9942.get()} outsideWindow=${outsideWindow.get()} expired=${expired.get()} " +
            "tickWrites8345{${com.lifecyclebot.engine.truth.EvidenceShadow8344.countLine8345(writes)}} whyNotQueued8345{${com.lifecyclebot.engine.truth.EvidenceShadow8344.countLine8345(notQueued)}}]"
    }

    internal fun resetForTests8343() {
        deferred.clear(); queued.clear(); quiet9941.clear(); quietNoted9941.set(0); waveQueued9941.set(0); readmitted9942.set(0); queuedN.set(0); evaluatedN.set(0); admittedN.set(0); outsideWindow.set(0); expired.set(0)
        whyNotQueued8345.clear(); tickWrites8345.clear()
    }
}
