package com.lifecyclebot.engine.truth

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * V5.0.9075 §HEARD_TO_DECISION_INSIDE_FIVE_SECONDS — owner, 29 Nov 17:44: "trade timing to decision has to come down inside
 * 5 seconds. that is the only acceptance."
 *
 * The launch-hour export of 29 Nov 12:18 (5.0.9068, 88 min up): of 12,114 launches with prints, 5,260 got a lane decision;
 * the decided ones that went 2x got it a median 89 s after birth (p25-p75 50-157 s), and 942 of the 2,471 that went 2x got
 * none. DecisionLatency8882 times only the coins that WERE decided, inside their first hour, so a coin heard and never
 * decided — the worst case — is invisible to it. This clock starts when the bot first HEARS a coin (a pump.fun create frame,
 * before the create throttle; the first live print on the launch tape; or, failing both, its watchlist entry) and stops at
 * its first lane decision (any verdict, ForwardReturnLabeler7731.observe). A coin still undecided [EXPIRE_MS_9075] after it
 * was heard is counted as never decided, and a coin waiting longer than five seconds counts against the acceptance while it
 * waits. Measurement only: nothing here changes a decision.
 */
object HeardClock9075 {
    internal const val TARGET_MS_9075 = 5_000L
    internal const val TARGET_MS_9508 = 10_000L
    internal const val EXPIRE_MS_9075 = 10L * 60_000L
    private const val KEEP_9075 = 2_000
    private const val OPEN_CAP_9075 = 20_000
    private const val SWEEP_EVERY_MS_9075 = 1_000L
    // 9640: a completed pipeline pass is not new market evidence. In the exact 9638
    // smoke, 117 first HEARD claims caused 706 fallback handoffs; 621 FAST_LANE
    // passes repeated an identical evidence fingerprint into the identical gate.
    // Causal input owners already wake the exact mint when birth, supply, reserves
    // or proof land. Preserve one fallback before the strict ten-second deadline for
    // a missed callback, but never turn the clock into a three-second polling loop.
    internal const val FALLBACK_FROM_HEARD_MS_9640 = 6_000L
    internal const val MIN_AFTER_FIRST_MS_9640 = 3_000L
    internal const val NEVER_9075 = Long.MAX_VALUE
    private val SOURCES_9075 = listOf("CREATE", "PRINT", "WATCHLIST")

    internal class Heard(val atMs: Long, val src: String) {
        val nudge9321 = AtomicReference<Nudge9321?>(null)
        @Volatile var attempted9321 = false
        @Volatile var attemptedAt9499 = 0L
        @Volatile var fallbackAttempted9640 = false
    }
    private class Ring { val ms = LongArray(KEEP_9075); var n = 0L }

    private val open = ConcurrentHashMap<String, Heard>()
    private val resolved = ConcurrentHashMap<String, Long>()
    private val rings = ConcurrentHashMap<String, Ring>()
    private val heardN = ConcurrentHashMap<String, AtomicLong>()
    private val decidedN = AtomicLong(0L)
    private val neverN = AtomicLong(0L)
    private val overflow = AtomicLong(0L)
    private val lastSweep = AtomicLong(0L)

    internal const val MAX_WAITING_ROWS_9309 = 256
    private const val WAITING_READ_BUDGET_NS_9309 = 25_000_000L
    internal data class WaitingRow9309(val mint: String, val heardAtMs: Long, val source: String,
                                      val ageAtSampleStartMs: Long, val nudgeMarkerPresent: Boolean)
    internal data class WaitingSnapshot9309(
        val sampleStartedAtMs: Long, val sampleEndedAtMs: Long, val rowLimit: Int, val scanLimit: Int,
        val openSizeBeforeApprox: Int, val openSizeAfterApprox: Int, val inspected: Int,
        val waitingPastTargetInInspected: Int, val changedBeforeIdentityCheck: Int,
        val stopReason: String, val rows: List<WaitingRow9309>,
    )

    /**
     * A read-only prefix of the existing process clock. No sweep, persistence, nudge or bin lock.
     * Concurrent changes can occur between every read; neither size nor the inspected prefix is a census.
     * The caller's existing capture deadline also bounds preparation, with at most 25 ms for this read.
     */
    internal fun waitingDiagnostics9309(limit: Int, captureDeadlineNs: Long,
                                       wallNow: () -> Long = System::currentTimeMillis,
                                       nanoNow: () -> Long = System::nanoTime): WaitingSnapshot9309 {
        val started = wallNow()
        val startedNs = nanoNow()
        val deadline = minOf(captureDeadlineNs, startedNs + WAITING_READ_BUDGET_NS_9309)
        val rowLimit = limit.coerceIn(0, MAX_WAITING_ROWS_9309)
        val before = open.size
        val rows = ArrayList<WaitingRow9309>(rowLimit)
        val iterator = open.entries.iterator()
        var inspected = 0
        var waiting = 0
        var changed = 0
        val stop: String
        while (true) {
            if (nanoNow() >= deadline) { stop = "TIME_BUDGET"; break }
            if (rows.size >= rowLimit) { stop = "ROW_LIMIT"; break }
            if (inspected >= OPEN_CAP_9075) { stop = "SCAN_LIMIT"; break }
            if (!iterator.hasNext()) { stop = "ITERATION_END"; break }
            val entry = iterator.next()
            val h = entry.value
            inspected++
            val age = started - h.atMs
            if (age <= TARGET_MS_9075) continue
            waiting++
            // Opportunistic identity check only: a later decision can still follow this read.
            if (open[entry.key] !== h || resolved.containsKey(entry.key)) { changed++; continue }
            rows += WaitingRow9309(entry.key, h.atMs, h.src, age, h.attempted9321)
        }
        return WaitingSnapshot9309(started, wallNow(), rowLimit, OPEN_CAP_9075, before, open.size,
            inspected, waiting, changed, stop, rows)
    }

    /** AdmissionBirth8144 (create frame), LaunchHour8628 (live print): the bot heard [mint] at [atMs] from [src]. */
    fun heard9075(mint: String, atMs: Long, src: String) {
        val m = mint.trim()
        if (m.length !in 32..44) return
        var added = false
        var full = false
        // The same per-mint transition owns hearing, deciding and expiry. A feed cannot
        // recreate an open clock after a concurrent first decision has resolved it.
        open.compute(m) { _, prior ->
            when {
                resolved.containsKey(m) -> null
                prior != null -> prior
                open.size >= OPEN_CAP_9075 -> { full = true; null }
                else -> Heard(atMs, src).also {
                    heardN.computeIfAbsent(src) { AtomicLong(0L) }.incrementAndGet()
                    added = true
                }
            }
        }
        if (full) { overflow.incrementAndGet(); sweep9075(atMs); return }
        if (!added) return
        // This callback can spill to SQLite; it must never run under the map's mint lock.
        CoinGrades9286.decision(m,"","", "MARKET",atMs,"HEARD",detail = org.json.JSONObject().put("source",src))
        sweep9075(atMs)
    }

    /**
     * ForwardReturnLabeler7731.observe: a lane decided on [mint] at [atMs]. The first one stops the clock; a coin the clock
     * never heard starts from its watchlist entry [watchlistMs] when that lies inside the last hour.
     */
    fun decided9075(mint: String, atMs: Long, watchlistMs: Long) {
        val m = mint.trim()
        if (m.isBlank()) return
        var timed = false
        open.compute(m) { _, prior ->
            if (!resolved.containsKey(m)) {
                val h = prior ?: if (watchlistMs in (atMs - 3_600_000L)..atMs) Heard(watchlistMs, "WATCHLIST")
                    .also { heardN.computeIfAbsent("WATCHLIST") { AtomicLong(0L) }.incrementAndGet() } else null
                resolved[m] = atMs
                if (h != null) {
                    timing9080[m] = Discovery9496(h.atMs, atMs, filled9080.contains(m))
                    decidedN.incrementAndGet()
                    add9075(h.src, (atMs - h.atMs).coerceAtLeast(0L))
                    timed = true
                }
            }
            null
        }
        if (timed) sweep9075(atMs)
    }

    private fun add9075(src: String, ms: Long) {
        val r = rings.computeIfAbsent(src) { Ring() }
        synchronized(r) { r.ms[(r.n % KEEP_9075).toInt()] = ms; r.n++ }
    }

    // V5.0.9079 / 9640 — BotService wires this clock to the fast lane with one key per coin. The clock owns an initial
    // attempt and one bounded fallback; exact InputLanded9411 callbacks, not this clock, own later evidence-driven wakes.
    // Each sweep still admits at most two claims and the original episode remains bounded to 30 seconds.
    @Volatile var nudge9079: ((Nudge9321) -> Unit)? = null
    private val nudges9079 = AtomicLong(0L)
    private val firstNudges9533 = AtomicLong(0L)
    private val retryNudges9533 = AtomicLong(0L)
    private val fullPassNudges9533 = AtomicLong(0L)
    private val noFullPassNudges9533 = AtomicLong(0L)

    /** One pending handoff for this exact heard episode; a returned pass may still have no lane verdict. */
    class Nudge9321 internal constructor(val mint: String, private val heard: Heard) {
        private val finished = AtomicBoolean(false)

        fun current9321(nowMs: Long = System.currentTimeMillis()): Boolean =
            !finished.get() && open[mint] === heard && heard.nudge9321.get() === this &&
                !resolved.containsKey(mint) && nudgeDue9079(nowMs - heard.atMs)

        /**
         * A returned pass can stop before every lane (pending data, dedupe or a pre-lane gate).
         * Keep the original episode eligible until its real decision callback resolves it. The
         * existing sweep budget, first-attempt priority and original thirty-second window still
         * govern retries; completing work never publishes a first decision or renews that window.
         */
        fun finish9321(completedPass: Boolean) {
            if (!finished.compareAndSet(false, true)) return
            if (completedPass) fullPassNudges9533.incrementAndGet() else noFullPassNudges9533.incrementAndGet()
            if (!completedPass || open[mint] === heard) heard.nudge9321.compareAndSet(this, null)
        }
    }

    /** Pure: is this original heard age inside the unchanged handoff window? */
    internal fun nudgeDue9079(ageMs: Long): Boolean = ageMs in SWEEP_EVERY_MS_9075..30_000L

    /**
     * 9642: remaining owner-acceptance budget for the original unresolved heard episode.
     * A late hydration answer remains stored on TokenState for the ordinary supervisor, but it
     * must not create another expedited full-pipeline pass after that pass can no longer meet the
     * strict ten-second acceptance. Null means the mint is already decided or has no current clock.
     */
    internal fun strictBudgetRemaining9642(mint: String, nowMs: Long = System.currentTimeMillis()): Long? {
        val heard = open[mint] ?: return null
        if (resolved.containsKey(mint) || open[mint] !== heard) return null
        return TARGET_MS_9508 - (nowMs - heard.atMs).coerceAtLeast(0L)
    }

    /** At most every [SWEEP_EVERY_MS_9075]: coins heard [EXPIRE_MS_9075] ago and still undecided are never decided. */
    // A quiet feed is not a timer. Reuse the same one-second CAS, two-claim budget and expiry.
    internal fun pulse9478(expected: (Nudge9321) -> Unit, nowMs: Long) {
        if (nudge9079 === expected && open.isNotEmpty()) sweep9075(nowMs)
    }

    /** V5.0.9509 — retries go in attempt order; attempts made in the same sweep go in heard order, never map order. */
    private fun retryBefore9509(h: Heard, current: Heard?): Boolean = current == null ||
        h.attemptedAt9499 < current.attemptedAt9499 || (h.attemptedAt9499 == current.attemptedAt9499 && h.atMs < current.atMs)

    internal fun sweep9075(nowMs: Long, force: Boolean = false) {
        val last = lastSweep.get()
        if (!force && nowMs - last < SWEEP_EVERY_MS_9075) return
        if (!lastSweep.compareAndSet(last, nowMs)) return
        var timely: Map.Entry<String, Heard>? = null
        var oldest: Map.Entry<String, Heard>? = null
        var nextOldest: Map.Entry<String, Heard>? = null
        var retryTimely: Map.Entry<String, Heard>? = null
        var retryOldest: Map.Entry<String, Heard>? = null
        var retryNextOldest: Map.Entry<String, Heard>? = null
        val listener = nudge9079
        for (entry in open.entries) {
            val (m, h) = entry
            val age = nowMs - h.atMs
            if (age >= EXPIRE_MS_9075) {
                open.computeIfPresent(m) { _, current ->
                    if (current !== h) current else {
                        if (!resolved.containsKey(m)) {
                            resolved[m] = nowMs
                            neverN.incrementAndGet()
                            add9075(h.src, NEVER_9075)
                        }
                        null
                    }
                }
                continue
            }
            if (listener == null || !nudgeDue9079(age) || h.nudge9321.get() != null) continue
            if (!h.attempted9321) {
                if (age <= TARGET_MS_9075 && h.atMs < (timely?.value?.atMs ?: Long.MAX_VALUE)) timely = entry
                if (h.atMs < (oldest?.value?.atMs ?: Long.MAX_VALUE)) {
                    nextOldest = oldest
                    oldest = entry
                } else if (h.atMs < (nextOldest?.value?.atMs ?: Long.MAX_VALUE)) nextOldest = entry
            } else {
                // A released worker means only that a pass returned, not that new
                // causal input landed. InputLanded9411 owns immediate evidence
                // wakes; this clock supplies a bounded fallback on the original
                // heard episode without restarting or hiding its latency. One
                // fallback covers a missed causal callback; later evidence wakes
                // through InputLanded9411 instead of polling the whole pipeline.
                if (h.fallbackAttempted9640 || age < FALLBACK_FROM_HEARD_MS_9640 ||
                    nowMs - h.attemptedAt9499 < MIN_AFTER_FIRST_MS_9640) continue
                if (age <= TARGET_MS_9075 && retryBefore9509(h, retryTimely?.value)) retryTimely = entry
                if (retryBefore9509(h, retryOldest?.value)) {
                    retryNextOldest = retryOldest
                    retryOldest = entry
                } else if (retryBefore9509(h, retryNextOldest?.value)) retryNextOldest = entry
            }
        }
        // One slot before the five-second deadline and one for the oldest eligible waiting mint.
        // Both slots serve the backlog when there is no new mint. Recheck after concurrent decisions.
        fun dispatch(entry: Map.Entry<String, Heard>?) {
            if (entry == null || listener == null) return
            val claim = Nudge9321(entry.key, entry.value)
            var owned = false
            var retry = false
            open.computeIfPresent(entry.key) { _, current ->
                val available = !current.attempted9321 || !current.fallbackAttempted9640
                if (current === entry.value && available && !resolved.containsKey(entry.key) &&
                    current.nudge9321.compareAndSet(null, claim)) {
                    retry = current.attempted9321
                    if (retry) current.fallbackAttempted9640 = true
                    current.attemptedAt9499 = nowMs
                    current.attempted9321 = true
                    owned = true
                }
                current
            }
            if (!owned) return
            if (listener !== nudge9079) {
                // The snapshotted callback was replaced before it received this
                // claim. Do not spend the episode's only fallback on no handoff.
                if (retry) open.computeIfPresent(entry.key) { _, current ->
                    if (current === entry.value) current.fallbackAttempted9640 = false
                    current
                }
                claim.finish9321(false)
                return
            }
            nudges9079.incrementAndGet()
            if (retry) retryNudges9533.incrementAndGet() else firstNudges9533.incrementAndGet()
            try { listener(claim) } catch (_: Throwable) { claim