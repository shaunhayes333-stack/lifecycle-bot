package com.lifecyclebot.engine

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9175 §THE_SLIDING_LOCK_RUNS_WHERE_THE_FORECAST_SAYS_IT_PAYS — owner, 2 Dec 04:14: "not all lanes or trades are runner
 * lanes. some should be trying to hit the hundreds of 25-200% weekly winners ... the sliding profits locks fluid stops etc
 * aren't running live"; 05:00: "where the profit locks etc help".
 *
 * They were not running on any runner lane: FluidLearningAI.fluidProfitFloor (give back a few points from the peak) is held
 * down to the runner trail there (RunnerTrail8419.tickLockLevel8419: at a +40 % peak the lock falls from +32 % to +16 %), the
 * give-back lock is deferred under the runner arm, and the doctrine owns profit taking — on every MOONSHOT / SHITCOIN /
 * EXPRESS / CORE / MANIPULATED position, whatever its prospects.
 *
 * The bank (every export to 2 Dec: 505,454 decisions, 169,970 joined to their 1-hour outcome), one decision per coin per
 * lane that the native specialist made READY, both halves of 9 Nov - 2 Dec, after the 6.4 % round trip. The sliding lock is
 * replayed at its LOWER bound (it always gives back to its level once armed) against the runner doctrine (35 % stop, half
 * the gain under 2x, 55 % of the peak above, rungs from 10x); difference per trade (sliding - doctrine), mean +- SE:
 *   forecast < +16 %:  CORE n2,488 +7.5 +- 0.6 · EXPRESS n5,516 +7.3 +- 0.5 · MOONSHOT n4,468 +6.1 +- 0.5 ·
 *                      SHITCOIN n2,837 +5.6 +- 0.8 · PROJECT_SNIPER n216 +7.3 +- 5.4 (both halves the same sign)
 *   forecast >= +16 %: CORE n370 -5.9 +- 2.0 · EXPRESS n846 -5.1 +- 1.1 · MOONSHOT n853 -5.1 +- 1.2 · SHITCOIN n824 -4.6
 *                      +- 1.1 (the lock's upper bound beats the doctrine there by ~6: the doctrine keeps the tail)
 * So a position whose entry forecast (the edge model's, at its admission) was under [SPLIT_PRED_PCT_9175] slides; one at or
 * over it rides the doctrine; an unknown forecast keeps today's runner contract. Non-runner lanes are untouched.
 *
 * The forecast is filed at each admission ([noteAdmit9175]; V5.0.9214: PAPER too, was LIVE only) and frozen for the position
 * when its buy lands ([lockAtBuy9175], from EntryReceipt8500.onLiveBuy8500 and Executor.paperBuy). V5.0.9214: the sell door
 * asks it too (RunnerDoctrine8584.holdStands9214) — until then the doctrine held every exit this style requested. Every runner-only exit read that has the position's mint asks
 * [slides9175]: RunnerTrail8419.runnerPosition8521, the doctrine's profit ownership (RunnerDoctrine8584.profitTakingOwnedTs9175),
 * the fluid floor's runner hold-down ([floor9175]) and the give-back deferral. Hard stops, rugs and catastrophe exits are
 * unchanged. A lane whose own replay proves the sliding lock (LaneExitGrade8888.provenSliding9169) runs it unclamped too.
 */
object ExitStyle9175 {
    private const val SPLIT_PRED_PCT_9175 = 16.0
    private const val KEEP_MS_9175 = 24L * 3_600_000L

    private class Entry(val lane: String, val pred: Double, val atMs: Long)
    private val admitted = ConcurrentHashMap<String, Entry>()
    private val held = ConcurrentHashMap<String, Entry>()
    // The legacy mint view also serves paper evaluations. Only the exact
    // signed buy's admission is eligible for the live, quantity-bound lock.
    private data class LiveStyle(val mint: String, val lane: String, val slide: Boolean)
    private val landed9499 = LinkedHashMap<String, LiveStyle>()

    internal fun bindLive9499(pid: String, mint: String, lane: String, version: Long,
                             proof: com.lifecyclebot.engine.truth.AdmissionEdge8180.Proof8198?) {
        if (pid.isBlank() || mint.isBlank() || lane.isBlank() || proof == null ||
            proof.mode != "LIVE" || proof.mint != mint || proof.lane != lane || version <= 0L ||
            proof.candidateVersion != version) return
        val entry = LiveStyle(mint, lane, styleOf9175(lane, proof.exitForecast9499) == "SLIDE")
        synchronized(landed9499) {
            if (pid in landed9499) return
            if (landed9499.size >= 512) landed9499.remove(landed9499.keys.first())
            landed9499[pid] = entry
        }
    }

    internal fun forecastSlideBound9565(pid: String, mint: String, lane: String, entryTime: Long,
                                      saved: com.lifecyclebot.data.PositionSlidingLock9565?): Boolean {
        val entry = synchronized(landed9499) { landed9499[pid] }
        if (entry != null) return entry.slide && mint == entry.mint && lane == entry.lane
        return saved?.forecastSlide == true && saved.matches(mint, pid, entryTime, lane)
    }

    internal fun slidesLive9499(pid: String, mint: String, lane: String, entryTime: Long = 0L,
                                saved: com.lifecyclebot.data.PositionSlidingLock9565? = null): Boolean {
        if (!forecastSlideBound9565(pid, mint, lane, entryTime, saved)) return false
        if (forecastStandsAside9352()) { stoodAside9352.incrementAndGet(); return false }
        reads.incrementAndGet()
        return true
    }

    private val styled = ConcurrentHashMap<String, AtomicLong>()
    private val reads = AtomicLong(0L)

    /** Pure: the exit style of an entry on [lane] with forecast [predPct]: SLIDE, RUNNER, or LANE (not a runner lane). */
    internal fun styleOf9175(lane: String, predPct: Double): String = when {
        !RunnerExitProfile7277.isRunnerLane(lane) -> "LANE"
        !predPct.isFinite() -> "RUNNER"
        predPct < SPLIT_PRED_PCT_9175 -> "SLIDE"
        else -> "RUNNER"
    }

    /** CandidateAdmission8136 (admitted): the forecast this coin was admitted on, latest first. */
    fun noteAdmit9175(mint: String, lane: String, predPct: Double, atMs: Long) {
        if (mint.isBlank()) return
        admitted[mint] = Entry(lane, predPct, atMs)
        if (admitted.size > 4_000) admitted.entries.removeIf { atMs - it.value.atMs > KEEP_MS_9175 }
    }

    /** A landed buy (live: EntryReceipt8500.onLiveBuy8500; paper: Executor.paperBuy): the position's style is its last admission's. */
    fun lockAtBuy9175(mint: String, atMs: Long) {
        val e = admitted[mint] ?: return
        held[mint] = e
        styled.computeIfAbsent(styleOf9175(e.lane, e.pred)) { AtomicLong(0L) }.incrementAndGet()
        if (held.size > 2_000) held.entries.removeIf { atMs - it.value.atMs > 7L * KEEP_MS_9175 }
    }

    /** Does the position on [mint] exit by the sliding lock (its entry forecast was under the split on a runner lane)? */
    fun slides9175(mint: String?): Boolean {
        if (mint.isNullOrBlank()) return false
        val e = held[mint] ?: admitted[mint] ?: return false
        val slide = styleOf9175(e.lane, e.pred) == "SLIDE"
        // V5.0.9352 — the split is the edge model's forecast: it routes no position while that forecast stands aside (R03)
        val s = slide && !forecastStandsAside9352()
        if (slide && !s) stoodAside9352.incrementAndGet()
        if (s) reads.incrementAndGet()
        return s
    }

    /**
     * V5.0.9352 §A_FORECAST_THAT_DOES_NOT_SEPARATE_ROUTES_NO_EXIT — owner, 10 Dec 02:09: "win sizes are way too small";
     * 02:16: "anything less is unacceptable" (the 25-200 % wins and the 2x-50x winners).
     *
     * The split above routes a position by the edge model's entry forecast. EdgeTruth9248 grades that same forecast on the
     * coins' real paths, and locked rule R03 has the model stand aside until it separates. 10 Dec 01:59 report (5.0.9349):
     * edgeTruth9248 grade=DOES_NOT_SEPARATE modelCalls=STAND_ASIDE (forecast loss n1015 -10.2 %, forecast gain n40 -13.0 %),
     * so admissions already ignored the forecast — and this split still read it, sending nearly every runner-lane buy
     * (a forecast under +16 %) to the sliding lock. 64 live closes 8-10 Dec: the largest win the bot's own exits booked was
     * +13.1 %; PEAK_CAPTURE_TRAIL_6394 (reachable only when the doctrine does not own the position's profit) closed 9, six
     * at a loss from peaks of +0 % to +9 % (2V1VcRwb peak 0 -> -10.9 %, ForeFork peak 3 -> -12.6 % and +28.9 % in the next
     * hour); nHNRQxyP was sold at +9.2 % from a +26 % peak and reached +155 % in the next hour. LaneExitGrade8888 on the
     * stored launches' own prints reads the sliding lock the SAME as the doctrine in every lane (MOONSHOT +1.0 +- 1.7,
     * EXPRESS +1.0 +- 1.3, SHITCOIN +0.3 +- 1.6): no measured mean is given up, and the doctrine keeps the tail the header
     * above says the lock gives away (docs/DATA_MAP.md, section 5.0.9352).
     *
     * While the forecast stands aside ([EdgeTruth9248.standsAside9248]) no position slides on it: every runner-lane
     * position rides the locked runner exit (R10: its stop, the +25 % arm, the doctrine line and ladder). When the model's
     * forecasts separate again the split binds again, unchanged. A lane whose own replay proves the sliding lock
     * (LaneExitGrade8888.provenSliding9169) still runs it; stops, rugs and safety exits are untouched.
     */
    private val stoodAside9352 = AtomicLong(0L)
    /** Tests of the split itself pin the grade ([resetForTests9175] = the forecast binds); null = the model's own grade. */
    @Volatile internal var standsAsideForTest9352: Boolean? = null
    internal fun forecastStandsAside9352(): Boolean = standsAsideForTest9352
        ?: try { com.lifecyclebot.engine.truth.EdgeTruth9248.standsAside9248() } catch (_: Throwable) { false }

    /**
     * A runner lane's fluid floor read [clamped] (held to the runner trail) for the position on [mint]: the sliding lock's own
     * level when the position slides, else [clamped] unchanged.
     */
    fun floor9175(mint: String?, clamped: Double, peakPct: Double, holdSec: Double, lane: String): Double =
        if (!slides9175(mint)) clamped
        else try { com.lifecyclebot.v3.scoring.FluidLearningAI.fluidProfitFloor(peakPct, 50.0, holdSec, lane, unclamped9175 = true) } catch (_: Throwable) { clamped }

    fun statusLine9175(): String =
        "exitStyle9175[split=+${SPLIT_PRED_PCT_9175.toInt()}% held=${held.size} styled{" +
            styled.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } +
            "} slideReads=${reads.get()} forecastStoodAside9352=${stoodAside9352.get()} " +
            "splitStatus9498=${if (forecastStandsAside9352()) "FORECAST_SIDELINED" else "FORECAST_ELIGIBLE"} " +
            "styled=entryClassOnly slideReads=activeForecastSelections forecastStoodAside9352=suppressedChecks " +
            "rule=below +16% on a runner lane can select SLIDE only while the forecast binds. No arm, breach or fill implied]"

    internal fun resetForTests9175() { synchronized(landed9499) { landed9499.clear() }; admitted.clear(); held.clear(); styled.clear(); reads.set(0L); stoodAside9352.set(0L); standsAsideForTest9352 = false }
}
