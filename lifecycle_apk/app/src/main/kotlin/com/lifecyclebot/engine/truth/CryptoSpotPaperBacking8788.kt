package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8788 §CRYPTO_SPOT_LIVE_FOLLOWS_ITS_OWN_PAPER_RECORD — owner, Tuning console: "crypto spot shows high expectation but
 * 0 live trades". The CRYPTO_SPOT paper book read +4.075 SOL (n169, W19/L13/s137, 59 % win rate) while the 8756 live crypto
 * funnel blocked 99 of 99 candidates at the canonical contract; 11 of them as LIVE_NON_POSITIVE_EXPECTANCY_7828, an expected
 * value taken from the meme-built oracle / forward model / formula fallback — never from this lane's own record. The owner
 * chose (as for the MOONSHOT mirror, 8757): a LIVE CRYPTO_SPOT candidate that expectancy refusal would stop is admitted when
 * the lane's own paper record backs it ([paperBacks8788]: 20+ decisive closes, a positive mean, positive SOL and a positive
 * profit-factor edge).
 *
 * Everything else stays binding and runs before this point in CanonicalAssetEntryContract6551: hard safety, the live route,
 * the crypto toggle, the wallet lock / routable floor, the oracle's hard-safety verdict. Bounds: at most [MAX_PER_HOUR_8788]
 * backed admits an hour, and an automatic stop once live CRYPTO_SPOT closes since the first backed admit realise
 * -[LOSS_STOP_SOL_8788] SOL. The window and the trip are persisted (read at boot by [load8788]).
 *
 * Note (StrategyTelemetry 3974): paper was declared hypothesis-only for live expectancy; this is the owner's explicit,
 * bounded exception for one lane.
 *
 * V5.0.9842 (R300) — what backs is the COIN's own read, never a record pooled over other coins: the lane record (8788 /
 * 8806 / 8883), the trend cell's twin record (8886) and the strategy record (8910) no longer grant or withdraw a live entry.
 * A candidate is backed when its own chart is rising over the horizons read (or reclaiming a down day), its own buyers lead
 * its last five minutes and those minutes trade above its own day's pace (CryptoTrend8886.ownReadRefusal9842). The hourly
 * cap and the -0.1 SOL loss stop stay as they were: they bound the money, they grade nothing.
 */
object CryptoSpotPaperBacking8788 {
    const val LANE_8788 = "CRYPTO_SPOT"
    const val REASON_8788 = "CRYPTO_SPOT_PAPER_BACKED_8788"
    const val MIN_DECISIVE_8788 = 20
    const val LOSS_STOP_SOL_8788 = 0.1
    const val MAX_PER_HOUR_8788 = 4
    @Volatile var enabled8788: Boolean = true

    @Volatile private var startMs8788 = 0L
    @Volatile private var tripped8788 = false
    @Volatile private var stopCheckedAtMs8788 = 0L
    // V5.0.8806 — owner: "the crypto trader still isn't buying anything at all despite its own tactics showing decent returns
    // in paper". The backing only ever answered lane CRYPTO_SPOT (static majors); every coin the crypto trader actually finds
    // is a dynamic alt, lane CRYPTO_ALT, so on the 5.0.8802 report it was never even consulted (backed=0 record=-) while 176
    // candidates died at LIVE_NON_POSITIVE_EXPECTANCY_7828. Each spot lane is now backed by ITS OWN paper record; the hourly
    // cap and the -0.1 SOL automatic stop are shared across them. CRYPTO_LEV is never backed.
    val BACKED_LANES_8806 = setOf(LANE_8788, "CRYPTO_ALT")
    private val backed8788 = AtomicLong(0L)
    private val admitTimes8788 = java.util.ArrayDeque<Long>()
    // A candidate clearing the EV exception is not yet an executable intent.
    // Hold a short-lived permit while the *remaining* canonical gates and
    // intent registration complete; only registered intents spend the quota.
    private val pendingPermits8832 = linkedMapOf<String, Long>()
    private const val PERMIT_TTL_MS_8832 = 90_000L
    @Volatile private var prefs8788: android.content.SharedPreferences? = null

    /** Pure: does a lane record of [wins] / [losses] decisive closes, [meanPct], [totalSol] and [pfEdgePp] back live entries? */
    fun paperBacks8788(wins: Int, losses: Int, meanPct: Double, totalSol: Double, pfEdgePp: Double): Boolean =
        wins + losses >= MIN_DECISIVE_8788 && meanPct.isFinite() && meanPct > 0.0 &&
            totalSol.isFinite() && totalSol > 0.0 && pfEdgePp.isFinite() && pfEdgePp > 0.0

    // V5.0.9842 — record8883 (twin record else paper record, for the lane backing) removed with the lane backing (R300).

    /** Pure: has [realisedSol] since the first backed admit reached the automatic stop? */
    fun lossStopHit8788(realisedSol: Double): Boolean = realisedSol.isFinite() && realisedSol <= -LOSS_STOP_SOL_8788

    /** Boot (LearningResetSweep7781.applyPendingAtBoot): read the persisted window and trip. */
    @Synchronized fun load8788(ctx: android.content.Context) {
        val p = try { ctx.applicationContext.getSharedPreferences("aate_crypto_spot_backing_8788", android.content.Context.MODE_PRIVATE) } catch (_: Throwable) { return }
        prefs8788 = p
        startMs8788 = maxOf(startMs8788, p.getLong("start_ms", 0L))
        tripped8788 = tripped8788 || p.getBoolean("tripped", false)
        // The hourly quota must not reset when Android restarts this process.
        val now = System.currentTimeMillis()
        p.getString("admitted_at_ms_8832", "").orEmpty().split(',')
            .mapNotNull { it.toLongOrNull() }
            .filter { it in (now - 3_600_000L)..now }
            .forEach { if (it !in admitTimes8788) admitTimes8788.addLast(it) }
        prunePermits8832(now)
    }

    private fun persist8788() {
        try {
            prefs8788?.edit()?.putLong("start_ms", startMs8788)
                ?.putBoolean("tripped", tripped8788)
                ?.putString("admitted_at_ms_8832", admitTimes8788.joinToString(","))?.apply()
        } catch (_: Throwable) {}
    }

    // V5.0.9842 (R300) — superseded: recordBacks8788 (the lane's paper / twin record), cellVerdict8886 (the trend cell's twin
    // record) and effective8886 / effective8910 (which of those pooled records decided) are removed. The coin's own read
    // decides (ownRead9842 below).
    private val ownBacked9842 = AtomicLong(0L)
    private val ownRefused9842 = java.util.concurrent.ConcurrentHashMap<String, AtomicLong>()

    /** R300: does [read] (the candidate's own CryptoTrend8886 read, "T3F1V1") back it? Each refusal is counted by its part. */
    private fun ownRead9842(read: String?): Boolean {
        val why = com.lifecyclebot.perps.CryptoTrend8886.ownReadRefusal9842(read) ?: return true
        val k = why.substringBefore("_9842")
        (ownRefused9842[k] ?: if (ownRefused9842.size >= 16) return false else ownRefused9842.computeIfAbsent(k) { AtomicLong(0L) }).incrementAndGet()
        return false
    }

    // V5.0.8910 — the candidate's strategy (STRATEGY7803) on the twin's strategy record (CryptoTwin8883.strategyRecord8910).
    // V5.0.9842 — it ranks a coin's own strategies for selection (strategyRank8961) only; it no longer backs or withdraws a live entry.
    private class Cell8886 { @Volatile var atMs = 0L; @Volatile var backs = false; @Volatile var losing = false }
    private val strategies8910 = java.util.concurrent.ConcurrentHashMap<String, Cell8886>()

    /** (backs, losing) of [lane]'s [strategy] in LIVE with paper off; (false, false) with no strategy, no record or outside that mode. */
    private fun strategyVerdict8910(lane: String, strategy: String?, nowMs: Long): Pair<Boolean, Boolean> {
        val st = strategy ?: return false to false
        val key = com.lifecyclebot.perps.CryptoTwin8883.strategyKey8910(lane, st) ?: return false to false
        if (!(try { com.lifecyclebot.engine.LiveNoPaper8184.closeOutInLive8872() } catch (_: Throwable) { false })) return false to false
        val r = strategies8910[key] ?: if (strategies8910.size >= 128) return false to false else strategies8910.getOrPut(key) { Cell8886() }
        if (nowMs - r.atMs < 60_000L) return r.backs to r.losing
        r.atMs = nowMs
        val rec = try { com.lifecyclebot.perps.CryptoTwin8883.strategyRecord8910(lane, st) } catch (_: Throwable) { null }
        val k = try { com.lifecyclebot.perps.CryptoTwin8883.gradedStrategies8910(lane) } catch (_: Throwable) { 0 }
        r.backs = rec != null && com.lifecyclebot.perps.CryptoTrend8886.cellBacks8886(rec.first.wins, rec.first.losses,
            rec.first.meanPnlPct, rec.first.totalSolPnl, rec.first.pfExpectancyPp, rec.second, k)
        r.losing = rec != null && com.lifecyclebot.perps.CryptoTrend8886.cellLosing8886(rec.second)
        return r.backs to r.losing
    }

    /** Strategy selection uses its own measured record before the generic score; admission still rechecks all gates. */
    @Synchronized fun strategyRank8961(lane: String, strategy: String, nowMs: Long = System.currentTimeMillis()): Int {
        if (lane !in BACKED_LANES_8806) return 0
        val (backs, losing) = strategyVerdict8910(lane, strategy, nowMs)
        return PocketHunt8961.recordRank(backs, losing)
    }

    private fun stopped8788(nowMs: Long): Boolean {
        if (tripped8788) return true
        if (startMs8788 <= 0L || nowMs - stopCheckedAtMs8788 < 60_000L) return false
        stopCheckedAtMs8788 = nowMs
        val realised = try {
            com.lifecyclebot.engine.LiveEntrySafetyHold.LiveConfidenceStats.byLane8280(startMs8788)
                .filterKeys { it.trim().uppercase() in BACKED_LANES_8806 }.values.sumOf { it.expectancySol * it.canonicalN }
        } catch (_: Throwable) { 0.0 }
        if (lossStopHit8788(realised)) {
            tripped8788 = true
            persist8788()
            try { PipelineHealthCollector.labelInc("CRYPTO_SPOT_PAPER_BACKING_LOSS_STOP_8788") } catch (_: Throwable) {}
        }
        return tripped8788
    }

    private fun prunePermits8832(nowMs: Long) {
        while (admitTimes8788.isNotEmpty() && nowMs - admitTimes8788.peekFirst() > 3_600_000L) admitTimes8788.pollFirst()
        pendingPermits8832.entries.removeIf { (_, at) -> nowMs - at > PERMIT_TTL_MS_8832 }
    }

    /** Pure regression seam: pending permits count, even before sealing. */
    internal fun room8832(admitted: Int, pending: Int): Boolean =
        admitted >= 0 && pending >= 0 && admitted + pending < MAX_PER_HOUR_8788

    internal enum class Availability8870 { READY, DISABLED_OR_WRONG_LANE, LOSS_STOP, RECORD_NOT_BACKING, CAPACITY }

    /** Capacity is temporary scheduling state; it is not evidence that a signal's expectancy is negative. */
    internal fun classifyAvailability8870(enabled: Boolean, eligibleLane: Boolean, stopped: Boolean,
                                         recordBacks: Boolean, admitted: Int, pending: Int): Availability8870 = when {
        !enabled || !eligibleLane -> Availability8870.DISABLED_OR_WRONG_LANE
        stopped -> Availability8870.LOSS_STOP
        !recordBacks -> Availability8870.RECORD_NOT_BACKING
        !room8832(admitted, pending) -> Availability8870.CAPACITY
        else -> Availability8870.READY
    }

    /** V5.0.9842 (R300): [read] is the candidate's own read (CryptoTrend8886.READ_9842); [strategy] no longer decides. */
    @Suppress("UNUSED_PARAMETER")
    @Synchronized internal fun availability8870(lane: String?, nowMs: Long, read: String? = null, strategy: String? = null): Availability8870 {
        val l = lane?.trim()?.uppercase().orEmpty()
        if (!enabled8788 || l !in BACKED_LANES_8806) return Availability8870.DISABLED_OR_WRONG_LANE
        if (stopped8788(nowMs)) return Availability8870.LOSS_STOP
        val own = ownRead9842(read)
        prunePermits8832(nowMs)
        return classifyAvailability8870(true, true, false, own, admitTimes8788.size, pendingPermits8832.size)
    }

    fun capacityWait8870(lane: String?, nowMs: Long, read: String? = null, strategy: String? = null): Boolean =
        availability8870(lane, nowMs, read, strategy) == Availability8870.CAPACITY

    /**
     * Read-only eligibility at the EV gate. An Oracle / Cortex / sizing refusal
     * must not consume a live backing slot or masquerade as an approval.
     */
    @Synchronized fun backs8788(lane: String?, nowMs: Long, read: String? = null, strategy: String? = null): Boolean {
        return availability8870(lane, nowMs, read, strategy) == Availability8870.READY
    }

    /** Reserve only once every *other* canonical gate, including sizing, passed. */
    @Synchronized fun reserve8832(lane: String?, nowMs: Long, attemptId: String, read: String? = null, strategy: String? = null): Boolean {
        if (attemptId.isBlank() || pendingPermits8832.containsKey(attemptId)) return false
        if (!backs8788(lane, nowMs, read, strategy)) {
            try { PipelineHealthCollector.labelInc("CRYPTO_SPOT_PAPER_BACKING_RATE_OR_PROOF_REFUSE_8832") } catch (_: Throwable) {}
            return false
        }
        pendingPermits8832[attemptId] = nowMs
        ownBacked9842.incrementAndGet()   // V5.0.9842 — reserved on the coin's own read
        return true
    }

    /** Count an approval only after the exact immutable intent was registered. */
    @Synchronized fun commit8832(attemptId: String): Boolean {
        val reservedAt = pendingPermits8832.remove(attemptId) ?: return false
        admitTimes8788.addLast(reservedAt)
        if (committed8930.size >= 64) committed8930.remove(committed8930.keys.first())
        committed8930[attemptId] = reservedAt
        if (startMs8788 <= 0L) startMs8788 = reservedAt
        backed8788.incrementAndGet()
        persist8788()
        try { PipelineHealthCollector.labelInc("CRYPTO_SPOT_PAPER_BACKED_8788") } catch (_: Throwable) {}
        return true
    }

    /** Registration failure releases its permit without counting an approval. */
    @Synchronized fun release8832(attemptId: String) { pendingPermits8832.remove(attemptId) }

    // ── V5.0.8931 §AN_UNFILLED_ADMIT_GIVES_ITS_SLOT_BACK — 22 Nov 04:08: the hourly cap read hourly=4 at 21 minutes up with no live
    // crypto position held and none opened this session (backed=0, live closes cryptoEngine=n0), and 248 candidates the
    // CRYPTO_ALT record backs (twin n400 +2.9 %, pfEdge +2.7) waited on CRYPTO_PAPER_BACKING_CAPACITY_8870. A slot was spent
    // when the intent was registered and kept for the hour whatever became of it. An admitted intent that ends before it was
    // ever dispatched (failed, deferred, cancelled or expired: no transaction was sent) now gives its slot back; a confirmed
    // fill, or a dispatched swap whatever its end, keeps it. The cap (4 an hour) and the -0.1 SOL stop are unchanged. ──
    private val committed8930 = LinkedHashMap<String, Long>()   // attemptId -> the admit time it spent
    private val refunded8930 = AtomicLong(0L)

    /** CanonicalEntryAuthority6551: [attemptId]'s intent ended [filled] (true: the slot stays spent) or without a fill. */
    @Synchronized fun intentEnded8930(attemptId: String, filled: Boolean) {
        val at = committed8930.remove(attemptId) ?: return
        if (filled) return
        if (admitTimes8788.remove(at)) {
            refunded8930.incrementAndGet()
            persist8788()
            try { PipelineHealthCollector.labelInc("CRYPTO_BACKING_SLOT_REFUNDED_UNFILLED_8930") } catch (_: Throwable) {}
        }
    }

    internal fun refundedForTest8930(): Long = refunded8930.get()
    @Synchronized internal fun committedForTest8930(attemptId: String, atMs: Long) { pendingPermits8832[attemptId] = atMs; commit8832(attemptId) }
    @Synchronized internal fun clearForTest8930() { admitTimes8788.clear(); committed8930.clear(); pendingPermits8832.clear(); refunded8930.set(0L) }
    internal fun admitsForTest8930(): Int = synchronized(this) { admitTimes8788.size }

    /** Brief (V5.0.9842): live entries backed on the coin's own read, and refusals by the part of the read that refused. */
    fun cellStatusLine8886(): String {
        val refused = ownRefused9842.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }
        return "cryptoOwnRead9842[backedReserved=${ownBacked9842.get()} refused{$refused} " +
            "rule=a live crypto entry is backed by the coin's own read: chart rising over its read horizons (or a down day reclaimed), its buyers leading its last 5 min, those 5 min above its own day's pace; no lane, cell or strategy record decides]"
    }

    fun statusLine8788(): String =
        "cryptoSpotPaperBacking8788[on=$enabled8788 backed=${backed8788.get()} reserved=${pendingPermits8832.size} hourly=${admitTimes8788.size} refundedUnfilled8930=${refunded8930.get()} backedOn=ownRead9842 stop=-${LOSS_STOP_SOL_8788}SOL tripped=$tripped8788 maxPerHour=$MAX_PER_HOUR_8788]"
}
