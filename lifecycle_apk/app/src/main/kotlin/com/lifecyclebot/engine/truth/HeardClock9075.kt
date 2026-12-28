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
        // Sequence in the source ring. No mint kept by the ring and no reader lock on the open cohort.
        @Volatile var recordedAt9075 = 0L
        val nudge9321 = AtomicReference<Nudge9321?>(null)
        @Volatile var attempted9321 = false
        @Volatile var attemptedAt9499 = 0L
        @Volatile var fallbackAttempted9640 = false
        // A failed dispatch retains its original deadline but goes behind untouched peers.
        @Volatile var missedSlotAt9645 = 0L
        /** V5.0.9773 — what this coin's last hand-off without a full pass ended on, and how many did. */
        @Volatile var lastEnd9773: String? = null
        @Volatile var ends9773 = 0
        // Per original heard episode. Scheduler budgets roll back on a missed slot.
        // Callbacks and restored slots are serial for an owned claim. Sweeps can overlap,
        // so record idempotent witnesses, never infer a count or a verdict from them.
        @Volatile var callbacks = 0
        @Volatile var restoredSlots = 0
        @Volatile var sawUntraded = false
        @Volatile var sawEligible = false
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
    fun decided9075(mint: String, atMs: Long, watchlistMs: Long) =
        recordDecision9075(mint, atMs, watchlistMs, false)

    // MultiChainMemeLane7962 and CrossAssetCortex7931 store pair birth (or
    // reconstructed age) here for age bands. It is not our observation time.
    // CryptoLaneDesk7391 keeps its feed as source and writes ageHours into the
    // watchlist field. Match the typed price lineage used by observeCryptoDesk.
    internal fun assetAgeOnly9783(source: String, priceSource: String = ""): Boolean =
        com.lifecyclebot.engine.NativeDecisionEnrollment8372.isCryptoDesk(priceSource) ||
        source == "MULTICHAIN" || source.startsWith("XC_") || source.startsWith("XASSET_")

    internal fun decidedWithAssetAge9075(mint: String, atMs: Long, pairMs: Long) =
        recordDecision9075(mint, atMs, pairMs, true)

    internal fun firstSeen9783(source: String, watchlistMs: Long, heardMs: Long, priceSource: String = ""): Long =
        if (assetAgeOnly9783(source, priceSource)) heardMs else watchlistMs

    private fun recordDecision9075(mint: String, atMs: Long, watchlistMs: Long, assetAgeOnly: Boolean) {
        val m = mint.trim()
        if (m.isBlank()) return
        var timed = false
        open.compute(m) { _, prior ->
            if (!resolved.containsKey(m)) {
                val recent = watchlistMs > 0L && watchlistMs in (atMs - 3_600_000L)..atMs
                val h = prior ?: if (!assetAgeOnly && recent) Heard(watchlistMs, "WATCHLIST")
                    .also { heardN.computeIfAbsent("WATCHLIST") { AtomicLong(0L) }.incrementAndGet() } else null
                resolved[m] = atMs
                if (h == null) {
                    val missingSource = if (assetAgeOnly) "ASSET_AGE_ONLY" else "NO_ARRIVAL"
                    // Keep every decision, including old/absent pair dates. No false
                    // zero, latency pass, fill clock or new opportunity to dispatch.
                    timing9080.remove(m)
                    add9075(Heard(0L, missingSource), -1L)
                    // Preserve the historical discovery counter and untimed fill semantics.
                    if (assetAgeOnly) decidedN.incrementAndGet()
                    synchronized(unknown9783) {
                        if (unknown9783.size >= SLOW_KEEP_9773) unknown9783.removeFirst()
                        unknown9783.addLast(Triple(m, atMs, missingSource))
                    }
                    timed = recent  // preserve the original sweep condition
                } else {
                    synchronized(filled9080) {
                        timing9080[m] = Discovery9496(h.atMs, atMs, filled9080.contains(m))
                    }
                    decidedN.incrementAndGet()
                    // Keep the decision but distinguish an invalid clock from a real zero span.
                    val span = if (h.atMs in 1L..atMs) atMs - h.atMs else -1L
                    add9075(h, span)
                    if (span > TARGET_MS_9075) noteSlow9773(m, h, span)
                    timed = true
                }
            }
            null
        }
        if (timed) sweep9075(atMs)
    }

    // ── V5.0.9773 §EACH_SLOW_COIN_BY_NAME — owner standard: speed is measured per coin before anything is changed. 5.0.9771's
    //    acceptance line (28 Dec 05:00) read heard -> decision p50 132 s over 931 coins and gave only totals; 302 of the 421
    //    hand-offs with no full pass ended PROBATION_WATCHED_9764, none named. Each coin that took longer than 5 s, or was never
    //    decided, is kept with its source, its span and what its hand-offs ended on, and the longest-waiting open coins are
    //    listed the same way. Measurement only: nothing here changes a decision. ──
    internal data class Slow9773(val mint: String, val src: String, val heardAtMs: Long, val spanMs: Long, val tries: Int,
                                 val lastEnd: String, val ends: Int, val restored: Int = 0,
                                 val untraded: Boolean = false, val eligible: Boolean = false)
    private const val SLOW_KEEP_9773 = 200
    private val slow9773 = ArrayDeque<Slow9773>()
    private val unknown9783 = ArrayDeque<Triple<String, Long, String>>()

    private fun snapshot9773(mint: String, h: Heard, spanMs: Long) =
        Slow9773(mint, h.src, h.atMs, spanMs, h.callbacks, h.lastEnd9773 ?: "-", h.ends9773,
            h.restoredSlots, h.sawUntraded, h.sawEligible)

    private fun noteSlow9773(mint: String, h: Heard, spanMs: Long) {
        val row = snapshot9773(mint, h, spanMs)
        synchronized(slow9773) { slow9773.addLast(row); while (slow9773.size > SLOW_KEEP_9773) slow9773.removeFirst() }
    }

    /** Pure: [rows]'s slowest [n] (never first), one line each. */
    internal fun slowLines9773(rows: List<Slow9773>, n: Int, nowMs: Long, waiting: Boolean): List<String> =
        rows.sortedByDescending { it.spanMs }.take(n).map { r ->
            val span = when (r.spanMs) {
                NEVER_9075 -> "never"
                in 0L..EXPIRE_MS_9075 -> {
                    // Milliseconds rounded half up to one decimal second, without a Formatter per row.
                    val tenths = (r.spanMs + 50L) / 100L
                    "${tenths / 10}.${tenths % 10}s"
                }
                else -> "%.1fs".format(java.util.Locale.US, r.spanMs / 1000.0)
            }
            "${r.mint} src=${r.src} ${if (waiting) "waiting" else "decidedAfter"}=$span heardAgo=${((nowMs - r.heardAtMs) / 1000L).coerceAtLeast(0L)}s " +
                "handoffs=${r.tries} endedWithoutPass=${r.ends} lastEnd=${r.lastEnd} " +
                "releasedNoSlot=${r.restored} sawUntradedSweep=${r.untraded} sawEligibleSweep=${r.eligible}"
        }

    // Keep only the requested oldest identities, reusing slots on replacement.
    // The newest (last encountered on ties) is evicted first, preserving stable sort.
    private class Sample(var mint: String, var heard: Heard, var order: Int) : Comparable<Sample> {
        override fun compareTo(other: Sample): Int {
            val byTime = other.heard.atMs.compareTo(heard.atMs)
            return if (byTime == 0) other.order.compareTo(order) else byTime
        }
    }

    /** TradePath9074: independent snapshot, all open ages counted even for a zero-size sample. */
    fun perCoin9773(nowMs: Long = System.currentTimeMillis(), n: Int = 12): List<String> {
        val done = synchronized(slow9773) { slow9773.toList() }
        val unknown = synchronized(unknown9783) { unknown9783.toList().takeLast(n.coerceAtLeast(0)) }
        val oldest = java.util.PriorityQueue<Sample>()
        var count = 0
        open.forEach { m, h ->
            if (!resolved.containsKey(m) && nowMs - h.atMs > TARGET_MS_9075) {
                count++
                if (oldest.size < n) oldest.add(Sample(m, h, count))
                else if (n > 0 && h.atMs < oldest.element().heard.atMs) {
                    val slot = oldest.remove()
                    slot.mint = m
                    slot.heard = h
                    slot.order = count
                    oldest.add(slot)
                }
            }
        }
        val sample = ArrayList<Slow9773>(oldest.size)
        while (oldest.isNotEmpty()) {
            val slot = oldest.remove()
            sample.add(snapshot9773(slot.mint, slot.heard, nowMs - slot.heard.atMs))
        }
        sample.reverse()
        return listOf("slowest decided (§9773, of the last $SLOW_KEEP_9773 over 5 s or never):") + slowLines9773(done, n, nowMs, false).map { "  $it" } +
            "longest waiting now (§9773, $count open past 5 s):" + slowLines9773(sample, n, nowMs, true).map { "  $it" } +
            unknown.map { (mint, at, source) -> "  $mint src=$source decidedAtMs=$at firstHeard=unknown" }
    }

    private val bannedN9726 = AtomicLong(0L)
    /** V5.0.9726 — set by LaunchTraded9726: is this a launch nobody has traded yet; and the call when such a clock runs out. */
    @Volatile internal var untradedLaunch9726: ((String, Long) -> Boolean)? = null
    @Volatile internal var launchExpired9726: ((String) -> Unit)? = null

    /** V5.0.9726 — [mint] is a Mayhem coin: no lane will judge it, so its clock is closed and counted apart, never as a decision. */
    internal fun banned9726(mint: String, nowMs: Long) {
        open.compute(mint.trim()) { m, prior ->
            if (resolved.putIfAbsent(m, nowMs) == null && prior != null) bannedN9726.incrementAndGet()
            null
        }
    }

    private fun add9075(h: Heard, ms: Long) {
        val src = h.src
        val r = rings.computeIfAbsent(src) { Ring() }
        synchronized(r) { r.ms[(r.n % KEEP_9075).toInt()] = ms; r.n++; h.recordedAt9075 = r.n }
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
    private val noSlotReleased9644 = AtomicLong(0L)
    private val obsoleteRelease9645 = AtomicLong(0L)
    private val replacedListener9645 = AtomicLong(0L)

    /** V5.0.9727 §EVERY_HANDOFF_ENDS_FOR_A_REASON — P0-10 of the 24 Dec repair order. What each hand-off without a full pass ended on. */
    private val ends9727 = ConcurrentHashMap<String, AtomicLong>()
    internal fun ends9727(): Map<String, Long> = ends9727.mapValues { it.value.get() }

    /** One pending handoff for this exact heard episode; a returned pass may still have no lane verdict. */
    class Nudge9321 internal constructor(val mint: String, private val heard: Heard) {
        private val finished = AtomicBoolean(false)
        @Volatile private var retryOwned9644 = false
        @Volatile private var priorAttemptedAt9644 = 0L
        /** V5.0.9727 — why no full pass is coming, set where it is known; a hand-off that names nothing is counted UNNAMED. */
        @Volatile internal var why9727: String? = null
        @Volatile internal var whyOf9727: (() -> String)? = null

        internal fun owned9644(retry: Boolean, priorAttemptedAt: Long) {
            retryOwned9644 = retry
            priorAttemptedAt9644 = priorAttemptedAt
        }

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
            if (completedPass) fullPassNudges9533.incrementAndGet() else {
                noFullPassNudges9533.incrementAndGet()
                val why = why9727 ?: if (resolved.containsKey(mint)) "ALREADY_DECIDED" else try {
                    whyOf9727?.invoke() ?: "UNNAMED"
                } catch (_: Exception) { "REASON_UNAVAILABLE" }
                if (ends9727.size < 64 || ends9727.containsKey(why)) ends9727.computeIfAbsent(why) { AtomicLong(0L) }.incrementAndGet()
                heard.lastEnd9773 = why; heard.ends9773++   // V5.0.9773 — per coin
            }
            if (!completedPass || open[mint] === heard) heard.nudge9321.compareAndSet(this, null)
        }

        /**
         * A handoff that never owned a fast-lane slot did not attempt the pipeline. Restore only this claim's state so the
         * original heard episode can use available capacity on the next sweep; its first-sight clock and 30-second window
         * never restart. A retry restores the prior first-attempt timestamp and does not gain another fallback.
         */
        internal fun releaseNoSlot9644(dispatched: Boolean = true) {
            if (!finished.compareAndSet(false, true)) return
            var restored = false
            open.computeIfPresent(mint) { _, current ->
                if (current === heard && !resolved.containsKey(mint) && current.nudge9321.compareAndSet(this, null)) {
                    if (dispatched) {
                        current.restoredSlots++
                        current.missedSlotAt9645 = current.attemptedAt9499
                    }
                    if (retryOwned9644) {
                        current.fallbackAttempted9640 = false
                        current.attemptedAt9499 = priorAttemptedAt9644
                    } else {
                        current.attempted9321 = false
                        current.attemptedAt9499 = priorAttemptedAt9644
                    }
                    restored = true
                }
                current
            }
            // A decision or expiry racing a no-slot completion retires this handoff too.
            // A listener change before handoff was never counted as dispatched.
            if (!dispatched) replacedListener9645.incrementAndGet()
            else if (restored) noSlotReleased9644.incrementAndGet()
            else obsoleteRelease9645.incrementAndGet()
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
        if (resolved.containsKey(mint) || open[mint] !== heard || nowMs < heard.atMs || heard.atMs <= 0L) return null
        return TARGET_MS_9508 - (nowMs - heard.atMs)
    }

    /** At most every [SWEEP_EVERY_MS_9075]: coins heard [EXPIRE_MS_9075] ago and still undecided are never decided. */
    // A quiet feed is not a timer. Reuse the same one-second CAS, two-claim budget and expiry.
    internal fun pulse9478(expected: (Nudge9321) -> Unit, nowMs: Long) {
        if (nudge9079 === expected && open.isNotEmpty()) sweep9075(nowMs)
    }

    /** V5.0.9509 — retries go in attempt order; attempts made in the same sweep go in heard order, never map order. */
    private fun firstBefore9645(h: Heard, current: Heard?): Boolean = current == null ||
        h.missedSlotAt9645 < current.missedSlotAt9645 ||
        (h.missedSlotAt9645 == current.missedSlotAt9645 && h.atMs < current.atMs)

    private fun retryBefore9509(h: Heard, current: Heard?): Boolean = current == null ||
        h.missedSlotAt9645 < current.missedSlotAt9645 ||
        (h.missedSlotAt9645 == current.missedSlotAt9645 &&
            (h.attemptedAt9499 < current.attemptedAt9499 || (h.attemptedAt9499 == current.attemptedAt9499 && h.atMs < current.atMs)))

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
                            try { launchExpired9726?.invoke(m) } catch (_: Throwable) {}
                            add9075(h, NEVER_9075)
                            noteSlow9773(m, h, NEVER_9075)
                        }
                        null
                    }
                }
                continue
            }
            if (listener == null || !nudgeDue9079(age) || h.nudge9321.get() != null) continue
            if (untradedLaunch9726?.invoke(m, nowMs) == true) {
                h.sawUntraded = true
                continue   // V5.0.9726 — its turn comes with its first trade
            }
            if (!h.attempted9321) {
                h.sawEligible = true
                if (age <= TARGET_MS_9075 && firstBefore9645(h, timely?.value)) timely = entry
                if (firstBefore9645(h, oldest?.value)) {
                    nextOldest = oldest
                    oldest = entry
                } else if (firstBefore9645(h, nextOldest?.value)) nextOldest = entry
            } else {
                // A released worker means only that a pass returned, not that new
                // causal input landed. InputLanded9411 owns immediate evidence
                // wakes; this clock supplies a bounded fallback on the original
                // heard episode without restarting or hiding its latency. One
                // fallback covers a missed causal callback; later evidence wakes
                // through InputLanded9411 instead of polling the whole pipeline.
                if (h.fallbackAttempted9640 || age < FALLBACK_FROM_HEARD_MS_9640 ||
                    nowMs - h.attemptedAt9499 < MIN_AFTER_FIRST_MS_9640) continue
                h.sawEligible = true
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
                // A concurrent sweep may have completed a first pass after this candidate was selected.
                val available = !current.attempted9321 || (!current.fallbackAttempted9640 &&
                    nowMs - current.atMs >= FALLBACK_FROM_HEARD_MS_9640 &&
                    nowMs - current.attemptedAt9499 >= MIN_AFTER_FIRST_MS_9640)
                if (current === entry.value && available && !resolved.containsKey(entry.key) &&
                    current.nudge9321.compareAndSet(null, claim)) {
                    retry = current.attempted9321
                    claim.owned9644(retry, current.attemptedAt9499)
                    current.missedSlotAt9645 = 0L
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
                claim.releaseNoSlot9644(dispatched = false)
                return
            }
            entry.value.callbacks++
            nudges9079.incrementAndGet()
            if (retry) retryNudges9533.incrementAndGet() else firstNudges9533.incrementAndGet()
            try { listener(claim) } catch (_: Throwable) { claim.finish9321(false) }
        }
        // Preserve the original first-attempt coverage. Released attempts fill otherwise unused
        // slots; repeated refusals cannot displace a mint that has never reached the callback.
        val first = timely ?: oldest
        val second = if (first?.key == oldest?.key) nextOldest else oldest
        val retryFirst = retryTimely ?: retryOldest
        val retrySecond = if (retryFirst?.key == retryOldest?.key) retryNextOldest else retryOldest
        dispatch(first ?: retryFirst)
        dispatch(second ?: if (first != null) retryFirst else retrySecond)
        if (resolved.size > 40_000) resolved.entries.removeIf { nowMs - it.value > 2 * 3_600_000L }
        if (timing9080.size > 20_000) timing9080.entries.removeIf { nowMs - it.value.decided > 2 * 3_600_000L }
    }

    /** Pure: the [p] quantile of [v] (NEVER_9075 sorts last); -1 when empty. */
    internal fun quantile9075(v: List<Long>, p: Double): Long = sortedQuantile9075(v.sorted(), p)

    private fun sortedQuantile9075(sorted: List<Long>, p: Double): Long =
        if (sorted.isEmpty()) -1L else sorted[((sorted.size - 1) * p).toInt()]

    private data class FiveSecondFigures9075(val line: String, val count: Int, val p90Ms: Long)

    /** Pure: one source's figures from its resolved [done] latencies and the ages of its coins still [waiting]. */
    internal fun figures9075(done: List<Long>, waiting: List<Long>): String = fiveSecondFigures9075(done, waiting).line

    private fun fiveSecondFigures9075(done: List<Long>, waiting: List<Long>): FiveSecondFigures9075 {
        val late = waiting.filter { it > TARGET_MS_9075 }   // already past the target: at least this late
        val all = done + late
        if (all.isEmpty()) return FiveSecondFigures9075("n=0", 0, -1L)
        val measurable = all.filter { it >= 0L }.sorted()
        val inside = measurable.count { it <= TARGET_MS_9075 }
        val unknown = all.size - measurable.size
        val p90 = sortedQuantile9075(measurable, 0.9)
        fun s(ms: Long) = when { ms < 0L -> "-"; ms == NEVER_9075 -> "never"; else -> "%.1fs".format(java.util.Locale.US, ms / 1000.0) }
        val line = "n=${all.size} within5s=${100 * inside / all.size}% p50=${s(sortedQuantile9075(measurable, 0.5))} p90=${s(p90)} " +
            "never=${done.count { it == NEVER_9075 }} waitingPast5s=${late.size}" +
            if (unknown > 0) " unknownClock=$unknown" else ""
        return FiveSecondFigures9075(line, all.size, p90)
    }

    /** Strict owner target, alongside the unchanged five-second view. Pending coins cannot count as successes. */
    internal fun figures9508(done: List<Long>, waiting: List<Long>): String {
        val inside = done.count { it in 0L until TARGET_MS_9508 }
        val late = done.count { it >= TARGET_MS_9508 && it != NEVER_9075 }
        val never = done.count { it == NEVER_9075 }
        val overdue = waiting.count { it >= TARGET_MS_9508 }
        val pending = waiting.count { it in 0L until TARGET_MS_9508 }
        val unknown = done.count { it < 0L } + waiting.size - pending - overdue
        val total = done.size + waiting.size
        val percent = if (total == 0) "-" else "${100 * inside / total}%"
        return "n=$total within10s=$percent passed=$inside failed=${late + never + overdue} " +
            "lateDecided=$late never=$never waitingPast10s=$overdue pendingUnder10s=$pending" +
            if (unknown > 0) " unknownClock=$unknown" else ""
    }

    private fun snapshot9075(nowMs: Long): Map<String, Pair<List<Long>, List<Long>>> {
        val out = HashMap<String, Pair<List<Long>, List<Long>>>()
        // An open episode can settle between the map walk and the ring read.
        // Sample its membership alongside the ring cursor. Never lock a mint here.
        val waiting = open.values.groupBy { it.src }
        for (src in (SOURCES_9075 + rings.keys + waiting.keys).distinct()) {
            val cohort = waiting[src].orEmpty()
            val r = rings[src]
            out[src] = if (r == null) emptyList<Long>() to cohort.map { nowMs - it.atMs }
            else {
                val (cursor, done) = synchronized(r) {
                    r.n to (0 until minOf(r.n, KEEP_9075.toLong()).toInt()).map { r.ms[it] }
                }
                done to cohort.mapNotNull { if (it.recordedAt9075 in 1L..cursor) null else nowMs - it.atMs }
            }
        }
        return out
    }

    /** The p90 of every source together, ms (NEVER_9075 when the p90 coin was never decided; -1 with no coins). */
    fun p90Ms9075(nowMs: Long = System.currentTimeMillis()): Long {
        val s = snapshot9075(nowMs).values
        return quantile9075(s.flatMap { it.first }.filter { it >= 0L } + s.flatMap { v -> v.second.filter { it > TARGET_MS_9075 } }, 0.9)
    }

    fun coins9075(nowMs: Long = System.currentTimeMillis()): Int {
        val s = snapshot9075(nowMs).values
        return s.sumOf { it.first.size } + s.sumOf { v -> v.second.count { it > TARGET_MS_9075 } }
    }

    fun heardTotal9075(): Long = heardN.values.sumOf { it.get() }
    fun decidedTotal9075(): Long = decidedN.get()

    internal data class AcceptanceReport9075(val line: String, val count: Int, val p90Ms: Long)

    /** Brief (TradePath9074's acceptance line): every source together, then each one. */
    fun line9075(nowMs: Long = System.currentTimeMillis()): String = acceptanceReport9075(nowMs).line

    /** The headline and its diagnosis use this one sampled cohort even as decisions continue. */
    internal fun acceptanceReport9075(nowMs: Long): AcceptanceReport9075 {
        sweep9075(nowMs)
        val s = snapshot9075(nowMs)
        val done = s.values.flatMap { it.first }
        val waiting = s.values.flatMap { it.second }
        val all = fiveSecondFigures9075(done, waiting)
        val dropped = overflow.get()
        val per = s.entries.filter { it.value.first.isNotEmpty() || it.value.second.isNotEmpty() }
            .joinToString(" ") { (k, v) -> "$k{${figures9075(v.first, v.second)} heard=${heardN[k]?.get() ?: 0}}" }
        val ten = figures9508(done, waiting)
        val handoffs9533 = nudges9079.get()
        val finished9533 = fullPassNudges9533.get() + noFullPassNudges9533.get() + noSlotReleased9644.get() + obsoleteRelease9645.get()
        val line = "heardToDecision9075{ALL ${all.line} · ${per.ifBlank { "-" }} open=${waiting.size} overflow=$dropped nudged9079=${nudges9079.get()}} " +
            "target=p90<=5s rule=from the first create frame, live print or watchlist entry to the first lane decision, per coin; " +
            "undecided ${EXPIRE_MS_9075 / 60_000} min after = never " +
            "heardUnder10s9508{$ten overflowUnknown=$dropped target=each<10s scope=retained_decisions_plus_all_waiting} " +
            "heardRetry9533{handoffs=$handoffs9533 first=${firstNudges9533.get()} retry=${retryNudges9533.get()} " +
            "fullPass=${fullPassNudges9533.get()} noFullPass=${noFullPassNudges9533.get()} inFlight=${(handoffs9533 - finished9533).coerceAtLeast(0L)} " +
            "noSlotReleased9644=${noSlotReleased9644.get()} alreadyResolved9645=${obsoleteRelease9645.get()} " +
            "listenerReplaced9645=${replacedListener9645.get()} " +
            "fallbackCap9640=1 fallbackFromHeardMs=$FALLBACK_FROM_HEARD_MS_9640 minAfterFirstMs=$MIN_AFTER_FIRST_MS_9640 " +
            "scope=original_heard_episode} noFullPassWhy9727{" + ends9727.entries.sortedByDescending { it.value.get() }.take(16)
                .joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } + "} mayhemClosed9726=${bannedN9726.get()}"
        return AcceptanceReport9075(line, all.count, all.p90Ms)
    }

    // ── V5.0.9080 §FROM_THE_DECISION_TO_THE_FILL — the spec's entry build: the 5 s acceptance is heard -> decision; what the
    //    owner is paid on is the fill. Each live buy that lands (TradeVerifier.verifyBuy) is timed from its coin's first lane
    //    decision and from when the coin was heard, once per coin per run. Measurement only. ──
    private class Discovery9496(val heard: Long, val decided: Long, @Volatile var consumed: Boolean) {
        fun stamps() = longArrayOf(heard, decided)
    }
    private val timing9080 = ConcurrentHashMap<String, Discovery9496>()
    // Retain recent untimed receipts. A timed mint also carries a consumed bit on
    // its actual episode, so evicting an old key cannot time that episode again.
    private val filled9080 = java.util.Collections.synchronizedSet(LinkedHashSet<String>())
    private val decisionToFill9080 = Ring()
    private val heardToFill9080 = Ring()
    private val fillUntimed9080 = AtomicLong(0L)

    /** ExecTrace9087: [mint]'s heard time and first lane decision time, or null when the clock did not time it. */
    fun timing9087(mint: String): LongArray? = timing9080[mint.trim()]?.stamps()

    /** First sight stays in the discovery statistics. It cannot time a later position in the same mint. */
    internal fun timingForBuy9496(mint: String, ticketMs: Long, nowMs: Long): LongArray? {
        val key = mint.trim()
        val t = timing9080[key] ?: return null
        if (t.consumed || filled9080.contains(key) || ticketMs !in 0L..nowMs) return null
        val end = if (ticketMs > 0L) ticketMs else nowMs
        return if (t.heard in 1L..t.decided && t.decided <= end) t.stamps() else null
    }

    /** TradeVerifier.verifyBuy (landed): a live buy of [mint] filled at [atMs]. */
    fun filled9080(mint: String, atMs: Long) {
        val m = mint.trim()
        try { RunnerHunter9230.filled9416(m, atMs) } catch (_: Throwable) {}   // V5.0.9416 — a pick's own pick -> fill clock
        if (m.isBlank()) return
        val t = synchronized(filled9080) {
            val episode = timing9080[m]
            if (episode?.consumed == true || !filled9080.add(m)) return
            episode?.consumed = true
            if (filled9080.size > 20_000) {
                val oldest = filled9080.iterator()
                oldest.next()
                oldest.remove()
            }
            episode?.stamps()
        }
        val gap = discoveryFillSpans9564(t?.get(0) ?: 0L, t?.get(1) ?: 0L, atMs)
            ?: run { fillUntimed9080.incrementAndGet(); return }
        synchronized(decisionToFill9080) { decisionToFill9080.ms[(decisionToFill9080.n % KEEP_9075).toInt()] = gap.first; decisionToFill9080.n++ }
        synchronized(heardToFill9080) { heardToFill9080.ms[(heardToFill9080.n % KEEP_9075).toInt()] = gap.second; heardToFill9080.n++ }
    }

    /** Clock inversions do not become zero-latency fills. */
    internal fun discoveryFillSpans9564(heard: Long, firstDecision: Long, confirmed: Long): Pair<Long, Long>? =
        if (heard > 0L && heard <= firstDecision && firstDecision <= confirmed)
            (confirmed - firstDecision) to (confirmed - heard) else null

    private fun ringValues9080(r: Ring): List<Long> = synchronized(r) { (0 until minOf(r.n, KEEP_9075.toLong()).toInt()).map { r.ms[it] } }

    /** Discovery context only: first lane decision -> fill and heard -> fill; not sealed buy latency. */
    fun fillLine9080(): String {
        fun s(ms: Long) = if (ms < 0L) "-" else "%.1fs".format(java.util.Locale.US, ms / 1000.0)
        val d = ringValues9080(decisionToFill9080); val h = ringValues9080(heardToFill9080)
        return "liveFill9080{n=${d.size} firstLaneDecision->fill p50=${s(quantile9075(d, 0.5))} p90=${s(quantile9075(d, 0.9))} " +
            "heard->fill p50=${s(quantile9075(h, 0.5))} p90=${s(quantile9075(h, 0.9))} untimed=${fillUntimed9080.get()}}"
    }

    internal fun resetForTest9075() {
        timing9080.clear(); filled9080.clear(); fillUntimed9080.set(0L)
        synchronized(decisionToFill9080) { decisionToFill9080.n = 0L }; synchronized(heardToFill9080) { heardToFill9080.n = 0L }
        nudges9079.set(0L); firstNudges9533.set(0L); retryNudges9533.set(0L)
        fullPassNudges9533.set(0L); noFullPassNudges9533.set(0L); noSlotReleased9644.set(0L); nudge9079 = null; ends9727.clear()
        obsoleteRelease9645.set(0L); replacedListener9645.set(0L)
        bannedN9726.set(0L)
        synchronized(slow9773) { slow9773.clear() }
        synchronized(unknown9783) { unknown9783.clear() }
        open.clear(); resolved.clear(); rings.clear(); heardN.clear(); decidedN.set(0L); neverN.set(0L); overflow.set(0L); lastSweep.set(0L)
    }
}
