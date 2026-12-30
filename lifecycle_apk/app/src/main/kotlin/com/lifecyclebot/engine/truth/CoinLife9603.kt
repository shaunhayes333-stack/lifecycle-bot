package com.lifecyclebot.engine.truth

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

/**
 * V5.0.9603 §THE_COINS_WHOLE_LIFE_TIMES_THE_BUY — owner, 17 Dec: "this is another stupid fucking regression. it has the
 * ability to read the tokens way fucking better than that and has bought at the right time in the token life cycles
 * successfully before".
 *
 * What was wrong, in the code: the stage read (TokenMetricStageRouter) measured "where is this coin against its peak"
 * over the last 24 prices it held, and the phone holds a short history that starts again at every restart. A coin
 * hours past its peak therefore read peakPos 0.9-1.0 on a flat tail: a fresh base, a breakout at its high. The 17 Dec
 * 19:38 report, the bot's own live buys against each coin's own tape:
 *   DMR 63hc4n      bought at 0.32 of a peak 10 h 39 min old   -3.7 %
 *   TwEp1d          bought at 0.44 of a peak 3 h 45 min old    -13.4 % in 120 s
 *   BCP7KB          bought at 0.80 of a peak 3 h 22 min old    -16.0 % in 180 s
 *   7JmUG1          bought at 0.58 of a peak 99 min old        -21.4 %
 *   jHT5o1          bought at 0.58 of a peak 50 min old        -15.1 %
 *   EQ4DWJ          bought at 0.42 of a peak 40 min old        -1.5 %
 *   BRZ5ae          bought at 0.34 of a peak 27 min old        -9.3 %
 *   Matrioshka 9HPjA1 bought at 0.31 of its peak               -13.4 % in 120 s
 * Every one lost; no buy in that report at 0.60 or less of an older peak, or under a peak more than an hour old, won.
 * The winners were bought on the way up (DCzzug at 0.83 of a peak under 11 minutes old, +43.3 %). Matrioshka's earlier
 * high has no time in the report, so the rule's verdict on it is not claimed.
 *
 * This object is the coin's life: its highest held price since the bot first heard it, seeded once from the 48 h
 * executed tape (LaunchHour8628) so a restart or a late discovery cannot forget the run that already happened. The
 * stage read asks it on every read and stages a coin PAST_PEAK from it; the single admission refuses a LIVE buy of a
 * PAST_PEAK coin with [REASON_9603], and no advisory list, pick, role, launch edge or mirror may pass that reason.
 * A dip lane still buys the confirmed reclaim (the sheet's own reclaim rule), and the coin is an ordinary candidate
 * again the moment it trades back above the band.
 *
 * Hot path: one map lookup and a few compares under the coin's own lock. The tape read runs on one thread just under
 * normal priority (a starved read would let a buy through unread), one coin at a time, read-only on a WAL database.
 */
object CoinLife9603 {
    const val REASON_9603 = "LIFE_SPENT_9603"
    const val PENDING_9603 = "LIFE_LOOKUP_9603"
    const val WAIT_9603 = "PAST_PEAK"

    /** A coin at this share of its life peak or less, with the peak at least [DEEP_PEAK_AGE_MIN_9603] old, is past it. */
    const val DEEP_SHARE_9603 = 0.60
    const val DEEP_PEAK_AGE_MIN_9603 = 10.0
    /** A coin still under this share of a peak at least [STALE_PEAK_AGE_MIN_9603] old is past it too. */
    const val STALE_SHARE_9603 = 0.85
    const val STALE_PEAK_AGE_MIN_9603 = 60.0

    /** A peak needs marks in two different slots of this length: one bad tick cannot set a coin's life high. */
    const val CORROBORATE_MS_9603 = 5_000L
    /** A live buy waits at most this long for the tape's answer on a coin the bot has not read yet. */
    const val SEED_WAIT_MS_9603 = 5_000L
    /** The tape's last print anchors its prices to the current mark when the two are this close in time. */
    private const val ANCHOR_MS_9603 = 120_000L
    /** A coin unread for this long is seeded again: its peak may have printed while the bot was not looking. */
    private const val REGAP_MS_9603 = 600_000L
    /** A coin's life is the 48 h the tape keeps. A peak older than that is forgotten and the coin is read again. */
    private const val HORIZON_MS_9603 = 48L * 3_600_000L
    private const val CAP_9603 = 3_000
    private const val QUEUE_9603 = 96
    private const val RING_9603 = 40
    private const val NOTES_9603 = 256

    /**
     * V5.0.9606 §A_COIN_FALLING_FROM_A_FRESH_TOP_ON_SELLS_WAITS — owner, 17 Dec 23:04 report (5.0.9605 live): "nearly
     * everything it buys has just pumped, is at peak or is flat"; "build the peak guard and stop landing fix".
     * ON1 (ygUTcDWE, QUALITY): its tape peaked x1.50 81 s after its first print; the bot bought 282 s in at about x0.84
     * (0.56 of a peak 3.4 minutes old) while that stretch of its own tape was 6.83 SOL of buys against 27.16 SOL of
     * sells, and sold 19 s later at -27.0 %. The 9603 bands start at a 10-minute-old peak, so a top minutes old was
     * read as an ordinary candidate. Two of the coin's own readings must agree, both current: it is under
     * [FADE_SHARE_9606] of its own peak, that peak at least [FADE_PEAK_AGE_MIN_9606] old (a coin still printing its
     * high is not under a top), and its own executed prints of the last minute are sells for [FADE_SELL_SHARE_PCT_9606] %
     * of the SOL or more over [FADE_MIN_PRINTS_9606]+ prints read inside [FADE_FLOW_AGE_MS_9606]. A missing reading is
     * unknown and refuses nothing. The coin is an ordinary candidate again the moment its tape turns or it reclaims.
     * Not claimed: 9vSCAK and stonks were bought AT their high, and the bot's 2,360 graded coins do not show a coin at
     * its high doing worse than any other, so this guard does not touch them.
     */
    const val FADE_REASON_9606 = "LIFE_SPENT_9603_FRESH_TOP_FADING_9606"
    const val FADE_SHARE_9606 = 0.90
    const val FADE_PEAK_AGE_MIN_9606 = 20.0 / 60.0
    const val FADE_SELL_SHARE_PCT_9606 = 60.0
    const val FADE_MIN_PRINTS_9606 = 6.0
    const val FADE_FLOW_AGE_MS_9606 = 30_000L

    /**
     * V5.0.9724 §A_COIN_THAT_HAS_NOT_MOVED_IN_AN_HOUR_WAITS — owner 24 Dec: "fix the late buying ... as a priority".
     * A LIVE buy waits while every price of the coin's own last hour sits inside [FLAT_RANGE_PCT_9724]: 85cQsF (1.7 %,
     * -4.1 %) and 2akXpu (2.1 %, -4.3 %) were bought hours into their lives with nothing left moving. It is a wait on
     * the coin's own prices, not a cost test: the first price outside the band ends it on the next pass.
     */
    const val FLAT_REASON_9724 = "LIFE_SPENT_9603_FLAT_HOUR_9724"
    private const val FLAT_RANGE_PCT_9724 = 4.0
    private const val FLAT_SLOT_MS_9724 = 300_000L
    private const val FLAT_SLOTS_9724 = 12
    // A four-point burst in twenty minutes does not establish a flat hour.
    // Cover all twelve five-minute buckets. Prices are still dated by their
    // actual observation and duplicates cannot manufacture extra buckets.

    /** The low and high of each 5-minute slot of the last hour, by the PRICE's own clock: a stuck feed adds no slot. */
    class Hour9724 {
        private val slot = LongArray(FLAT_SLOTS_9724)
        private val lo = DoubleArray(FLAT_SLOTS_9724)
        private val hi = DoubleArray(FLAT_SLOTS_9724)

        fun mark(px: Double, atMs: Long) {
            if (!px.isFinite() || px <= 0.0 || atMs <= 0L) return
            val s = atMs / FLAT_SLOT_MS_9724
            val i = (s % FLAT_SLOTS_9724).toInt()
            if (s < slot[i]) return
            if (s > slot[i]) { slot[i] = s; lo[i] = px; hi[i] = px; return }
            if (px < lo[i]) lo[i] = px
            if (px > hi[i]) hi[i] = px
        }

        fun merge(o: Hour9724) {
            for (i in 0 until FLAT_SLOTS_9724) if (o.slot[i] > 0L) {
                val at = o.slot[i] * FLAT_SLOT_MS_9724
                mark(o.lo[i], at); mark(o.hi[i], at)
            }
        }

        /** High over low of the last hour in %, or NaN when the hour is not read (too few slots, too short, or not current). */
        fun rangePct(nowMs: Long): Double {
            val now = nowMs / FLAT_SLOT_MS_9724
            var n = 0; var low = Double.MAX_VALUE; var high = 0.0
            for (i in 0 until FLAT_SLOTS_9724) {
                val s = slot[i]
                if (s <= 0L || s > now || now - s >= FLAT_SLOTS_9724) continue
                n++
                if (lo[i] < low) low = lo[i]
                if (hi[i] > high) high = hi[i]
            }
            if (n != FLAT_SLOTS_9724) return Double.NaN
            return (high / low - 1.0) * 100.0
        }
    }

    /** Pure: an hour that was read and stayed inside the band. An unread hour answers false. */
    fun flat9724(rangePct: Double): Boolean = rangePct.isFinite() && rangePct < FLAT_RANGE_PCT_9724

    private val flats = AtomicLong()

    /** The admission's read: the coin's own last-hour range when a LIVE buy waits on it, else null. */
    fun flatHour9724(mint: String, nowMs: Long): String? {
        val rec = recs[mint] ?: return null
        val range = synchronized(rec) { rec.hour.rangePct(nowMs) }
        return if (flat9724(range)) "range60m=%.1f%%".format(java.util.Locale.US, range) else null
    }

    /** The stage read's call: the last hour of [history] rows and the price just read, each by its own clock. */
    fun noteHour9724(mint: String, current: Double, priceAtMs: Long, nowMs: Long, history: Hour9724?) {
        val rec = recs[mint] ?: return
        synchronized(rec) {
            if (history != null) rec.hour.merge(history)
            if (priceAtMs in 1L..nowMs) rec.hour.mark(current, priceAtMs)
        }
    }

    fun noteFlat9724() { flats.incrementAndGet() }

    /** The coin's own last minute of executed prints: buys' share of the SOL, prints in the minute, newest print's time. */
    data class Flow9606(val buySharePct: Double, val printsPerMin: Double, val atMs: Long)

    /** Pure: under a fresh top and selling. Any unread value answers false. */
    fun fadingFromFreshTop9606(share: Double, peakAgeMin: Double, buySharePct: Double, printsPerMin: Double, flowAgeMs: Long): Boolean {
        if (!share.isFinite() || !peakAgeMin.isFinite() || !buySharePct.isFinite() || !printsPerMin.isFinite()) return false
        if (share <= 0.0 || share >= FADE_SHARE_9606 || peakAgeMin < FADE_PEAK_AGE_MIN_9606) return false
        if (flowAgeMs !in 0L..FADE_FLOW_AGE_MS_9606 || printsPerMin < FADE_MIN_PRINTS_9606) return false
        return 100.0 - buySharePct >= FADE_SELL_SHARE_PCT_9606
    }

    /** Where a coin's last minute of prints comes from. A test replaces it; the app reads the executed tape's buyer flow. */
    @Volatile internal var flowSource9606: (String, Long) -> Flow9606? = { mint, now ->
        com.lifecyclebot.engine.market.BuyerFlow8666.read(mint, now)?.let { Flow9606(it.buySharePct, it.txPerMin, it.atMs) }
    }
    private val fades = AtomicLong(0L)

    /** The admission's read: non-null (share@age and the sell share) when a LIVE buy of this coin waits as fading from a fresh top. */
    fun fading9606(mint: String, nowMs: Long): String? {
        val pos = position9603(mint, nowMs)
        if (!pos.read || pos.share >= FADE_SHARE_9606 || pos.peakAgeMin < FADE_PEAK_AGE_MIN_9606) return null
        val flow = try { flowSource9606(mint, nowMs) } catch (_: Throwable) { null } ?: return null
        if (!fadingFromFreshTop9606(pos.share, pos.peakAgeMin, flow.buySharePct, flow.printsPerMin, nowMs - flow.atMs)) return null
        return "%s sells=%.0f%% prints=%.0f".format(java.util.Locale.US, pos.compact, 100.0 - flow.buySharePct, flow.printsPerMin)
    }

    fun noteFade9606() { fades.incrementAndGet() }

    /** The rule itself. Pure: the share of the corroborated life peak, and that peak's age in minutes. */
    fun pastPeak9603(share: Double, peakAgeMin: Double): Boolean {
        if (!share.isFinite() || !peakAgeMin.isFinite() || share <= 0.0) return false
        return (peakAgeMin >= DEEP_PEAK_AGE_MIN_9603 && share <= DEEP_SHARE_9603) ||
            (peakAgeMin >= STALE_PEAK_AGE_MIN_9603 && share < STALE_SHARE_9603)
    }

    /**
     * V5.0.9896 (R950) §A_MARK_IN_ANOTHER_UNIT_IS_NOT_THE_COINS_PRICE — 29 Dec 04:46 report (5.0.9842): FUeQC7 (+385 % runner)
     * was refused LIFE_SPENT_9603 "at 0.01 of a peak 976 min old" and then marked "+600 %" above that refusal, while its own tape
     * held it at x0.63 of its first print against a x6.53 peak (0.096 of the peak): the refusal mark was about ten times below
     * the coin's own trades. A USD mark that disagrees with the coin's own newest trade (inside [ANCHOR_MS_9603], at the fresh
     * SOL rate) by more than [MARK_TAPE_SPREAD_9896] either way is in another unit or stale; the coin's own trade is its price.
     * Pure: without a fresh print or a fresh rate the mark stands as it is.
     */
    internal fun markOnTape9896(markUsd: Double, lastPrint: Pair<Double, Long>?, nowMs: Long, solUsd: Double): Double {
        val (sol, at) = lastPrint ?: return markUsd
        if (!sol.isFinite() || sol <= 0.0 || !solUsd.isFinite() || solUsd <= 0.0 || nowMs - at !in 0L..ANCHOR_MS_9603) return markUsd
        val tapeUsd = sol * solUsd
        val ratio = markUsd / tapeUsd
        return if (ratio in (1.0 / MARK_TAPE_SPREAD_9896)..MARK_TAPE_SPREAD_9896) markUsd else tapeUsd
    }
    internal const val MARK_TAPE_SPREAD_9896 = 2.0
    /** The coin's own newest trade (SOL per token, event time). A test replaces it. */
    @Volatile internal var lastPrintSource9896: (String) -> Pair<Double, Long>? = { TradeTape8100.lastPrint8360(it) }
    @Volatile internal var solUsdSource9896: (Long) -> Double = { now -> com.lifecyclebot.engine.WalletManager.freshSolPrice8163(now) }
    private val marksMended9896 = AtomicLong(0L)

    /**
     * A tape price (SOL per token) in the unit of the current mark (USD per token). With a fresh last print no rate is
     * crossed: the peak is the current mark scaled by the tape's own peak / last ratio. With a quiet tape the SOL rate is
     * used only when it agrees with the mark inside 5x either way; otherwise the peak stays unread (NaN), never guessed.
     */
    fun tapePeakUsd9603(currentUsd: Double, currentAtMs: Long, peakSol: Double, lastSol: Double, lastAtMs: Long, solUsd: Double): Double {
        if (!peakSol.isFinite() || peakSol <= 0.0 || !currentUsd.isFinite() || currentUsd <= 0.0) return Double.NaN
        if (!lastSol.isFinite() || lastSol <= 0.0) return Double.NaN
        if (abs(currentAtMs - lastAtMs) <= ANCHOR_MS_9603) return currentUsd * peakSol / lastSol
        if (!solUsd.isFinite() || solUsd <= 0.0) return Double.NaN
        val agree = currentUsd / (lastSol * solUsd)
        return if (agree in 0.2..5.0) peakSol * solUsd else Double.NaN
    }

    /**
     * The highest mark of the best two [CORROBORATE_MS_9603] slots of a coin's life. The lower of the two is the peak the
     * rule measures from, so a climb is read from the slot before its top and a single spike is not a peak at all.
     * Marks may arrive in any order (history, tape, live): the answer depends on the marks, not on their order.
     */
    class Peak9603 {
        var topPx = 0.0; private set
        var topAt = 0L; private set
        var runPx = 0.0; private set
        var runAt = 0L; private set

        fun mark(px: Double, atMs: Long) {
            if (!px.isFinite() || px <= 0.0 || atMs <= 0L) return
            val slot = atMs / CORROBORATE_MS_9603
            when {
                topPx > 0.0 && slot == topAt / CORROBORATE_MS_9603 -> if (px > topPx) { topPx = px; topAt = atMs }
                px > topPx -> { if (topPx > 0.0) { runPx = topPx; runAt = topAt }; topPx = px; topAt = atMs }
                runPx > 0.0 && slot == runAt / CORROBORATE_MS_9603 -> if (px > runPx) { runPx = px; runAt = atMs }
                px > runPx -> { runPx = px; runAt = atMs }
            }
        }

        fun clear() { topPx = 0.0; topAt = 0L; runPx = 0.0; runAt = 0L }

        val peakPx: Double get() = if (runPx > 0.0) runPx else Double.NaN
        val peakAt: Long get() = if (runPx > 0.0) maxOf(topAt, runAt) else 0L
    }

    /** What the tape holds for one coin, in the tape's own unit (SOL per token). */
    data class TapeLife9603(val topSol: Double, val topAt: Long, val runSol: Double, val runAt: Long,
                            val lastSol: Double, val lastAt: Long, val solUsd: Double)

    data class Position9603(val share: Double, val peakAgeMin: Double, val seeded: Boolean) {
        val read: Boolean get() = share.isFinite() && peakAgeMin.isFinite()
        val pastPeak: Boolean get() = pastPeak9603(share, peakAgeMin)
        private var compactText9764: String? = null
        val compact: String get() = compactText9764 ?: compactUncached9764().also { compactText9764 = it }
        private fun compactUncached9764(): String = if (read) "%.2f@%dm".format(java.util.Locale.US, share, peakAgeMin.toInt()) else "unread"
    }
    private val UNREAD = Position9603(Double.NaN, Double.NaN, false)

    private const val SEED_NONE = 0
    private const val SEED_ASKED = 1
    private const val SEED_DONE = 2
    private const val SEED_EMPTY = 3

    private val seedSequence9878 = java.util.concurrent.atomic.AtomicLong()
    internal fun historyRevision9878(mint: String): Long = recs[mint]?.historyRevision ?: 0L

    private class Rec {
        @Volatile var historyRevision = 0L
        val peak = Peak9603()
        val hour = Hour9724()   // V5.0.9724
        var lastPx = 0.0
        var lastAt = 0L
        var seed = SEED_NONE
        var askedAt = 0L
        // Synchronized on this record. All lanes share the same history answer.
        var waiting9746 = false
        var claim9746: String? = null
        fun position(current: Double, nowMs: Long): Position9603 {
            val p = peak.peakPx
            if (!p.isFinite() || p <= 0.0 || current <= 0.0) return Position9603(Double.NaN, Double.NaN, seed == SEED_DONE)
            return Position9603(current / p, (nowMs - peak.peakAt).coerceAtLeast(0L) / 60_000.0, seed == SEED_DONE)
        }
    }

    private class Refusal(val mint: String, val lane: String, val share: Double, val peakAgeMin: Double, val px: Double, val at: Long) {
        var highPx = px
        var lastPx = px
        var lastAt = at
        var times = 1
    }

    private val recs = ConcurrentHashMap<String, Rec>()
    private val refused = LinkedHashMap<String, Refusal>()
    @Volatile private var refusedCount = 0
    private val admits = ConcurrentHashMap<String, String>()
    private val queue = LinkedBlockingDeque<String>(QUEUE_9603)
    // V5.0.9604 — the one thread that reads the tape is owned here by reference, so it can be told to stop. 9603 kept
    // only a started flag: a seeder left running by an earlier caller took the next coin off the queue, and a test
    // that drains the queue itself found it empty (the one new failure of 9603's full test run).
    private val seeder = AtomicReference<Thread?>(null)
    private val refusals = AtomicLong(0L)
    private val pendings = AtomicLong(0L)
    private val seedsDone = AtomicLong(0L)
    private val seedsEmpty = AtomicLong(0L)
    private val seedsUnanchored = AtomicLong(0L)
    private val seedsDropped = AtomicLong(0L)
    private val seedsFailed = AtomicLong(0L)

    /** Where a coin's tape life comes from. A test replaces it; the app reads the 48 h tape. */
    @Volatile internal var tapeSource9603: (String, Long) -> TapeLife9603? = { mint, now -> CoinLifeTape9603.read(mint, now) }
    /** False in a test that drains the queue itself. */
    @Volatile internal var background9603 = true

    /**
     * The stage read's call, on every read: remember this mark and the history's own two highest, ask the tape once for a
     * coin old enough to have a past, and answer where the coin stands against its life peak.
     */
    fun observe9603(mint: String, mark: Double, nowMs: Long, history: Peak9603?, ageMin: Double): Position9603 {
        if (mint.isBlank() || !mark.isFinite() || mark <= 0.0 || nowMs <= 0L) return UNREAD
        // V5.0.9896 (R950) — the mark is checked against the coin's own newest trade before it is read against its peak.
        val current = try {
            markOnTape9896(mark, lastPrintSource9896(mint), nowMs, solUsdSource9896(nowMs))
        } catch (_: Throwable) { mark }
        if (current != mark) marksMended9896.incrementAndGet()
        val rec = recs[mint] ?: run {
            if (recs.size >= CAP_9603) evict(nowMs)
            recs.computeIfAbsent(mint) { Rec() }
        }
        val pos = synchronized(rec) {
            // A clock that ran backwards by a minute, or a peak older than the tape keeps: the life is read afresh.
            if (nowMs + 60_000L < rec.lastAt || (rec.peak.peakAt > 0L && nowMs - rec.peak.peakAt > HORIZON_MS_9603)) {
                rec.peak.clear()
                if (rec.seed != SEED_ASKED) rec.seed = SEED_NONE
            }
            if (rec.lastAt > 0L && nowMs - rec.lastAt > REGAP_MS_9603 && rec.seed != SEED_ASKED) rec.seed = SEED_NONE
            if (history != null && history.topAt > 0L && nowMs - minOf(history.topAt, history.runAt.takeIf { it > 0L } ?: history.topAt) <= HORIZON_MS_9603) {
                rec.peak.mark(history.topPx, history.topAt); rec.peak.mark(history.runPx, history.runAt)
            }
            rec.peak.mark(current, nowMs)
            rec.lastPx = current; rec.lastAt = nowMs
            val young = ageMin.isFinite() && ageMin < DEEP_PEAK_AGE_MIN_9603
            if (!young && rec.seed == SEED_NONE) ask(mint, rec, nowMs, urgent = false)
            rec.position(current, nowMs)
        }
        if (refusedCount > 0) synchronized(refused) {
            refused[mint]?.let { r -> if (current > r.highPx) r.highPx = current; r.lastPx = current; r.lastAt = nowMs }
        }
        return pos
    }

    /** V5.0.9897 (R174/R403): when this coin's own corroborated life peak was printed (ms), or 0 when it has none. */
    fun peakAt9897(mint: String): Long {
        val rec = recs[mint] ?: return 0L
        return synchronized(rec) { rec.peak.peakAt }
    }

    /** The last answer for a coin without a new mark (the admission's own read of what the stage read just saw). */
    fun position9603(mint: String, nowMs: Long): Position9603 {
        val rec = recs[mint] ?: return UNREAD
        return synchronized(rec) { rec.position(rec.lastPx, nowMs) }
    }

    /**
     * True while the tape's answer for this coin was asked less than [SEED_WAIT_MS_9603] ago. A live buy of a coin the bot
     * has never read waits this long for its life, then goes on what is known: a slow tape never holds a buy.
     */
    fun pending9603(mint: String, ageMin: Double, nowMs: Long): Boolean {
        if (ageMin.isFinite() && ageMin < DEEP_PEAK_AGE_MIN_9603) return false
        val rec = recs[mint] ?: return false
        return synchronized(rec) {
            if (rec.seed == SEED_NONE) { ask(mint, rec, nowMs, urgent = true); rec.seed == SEED_ASKED }
            else rec.seed == SEED_ASKED && nowMs - rec.askedAt in 0L until SEED_WAIT_MS_9603
        }
    }

    private fun ask(mint: String, rec: Rec, nowMs: Long, urgent: Boolean) {
        val queued = if (urgent) queue.offerFirst(mint) else queue.offerLast(mint)
        if (!queued) { seedsDropped.incrementAndGet(); return }
        rec.seed = SEED_ASKED; rec.askedAt = nowMs
        rec.waiting9746 = false
        rec.claim9746 = null
        if (background9603 && seeder.get() == null) startSeeder()
    }

    /** Starts the tape reader unless one is running. It works only while it is the owned one, and gives the place up when it ends. */
    private fun startSeeder() {
        val t = Thread({
            val me = Thread.currentThread()
            try {
                while (seeder.get() === me) {
                    try { val mint = queue.takeFirst(); try { seedOne9603(mint, System.currentTimeMillis()) } finally { judgeAgain9746(mint) } } catch (_: InterruptedException) { break } catch (_: Throwable) {}
                }
            } finally { seeder.compareAndSet(me, null) }
        }, "coin-life-9603").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 }
        if (!seeder.compareAndSet(null, t)) return
        try { t.start() } catch (_: Throwable) { seeder.compareAndSet(t, null) }
    }

    /** Ends the tape reader and waits for it to leave, so whoever calls next is alone with the queue. */
    private fun stopSeeder() {
        val t = seeder.getAndSet(null) ?: return
        t.interrupt()
        try { t.join(2_000L) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
    }

    /** One coin's tape read applied to its life. Internal so a test can drain the queue on its own thread. */
    internal fun seedOne9603(mint: String, nowMs: Long) {
        val rec = recs[mint] ?: return
        val tape = try { tapeSource9603(mint, nowMs) } catch (_: Throwable) { seedsFailed.incrementAndGet(); null }
        synchronized(rec) {
            if (tape == null || tape.topSol <= 0.0) { rec.seed = SEED_EMPTY; seedsEmpty.incrementAndGet(); return }
            val top = tapePeakUsd9603(rec.lastPx, rec.lastAt, tape.topSol, tape.lastSol, tape.lastAt, tape.solUsd)
            val run = tapePeakUsd9603(rec.lastPx, rec.lastAt, tape.runSol, tape.lastSol, tape.lastAt, tape.solUsd)
            if (!top.isFinite() || !run.isFinite()) { rec.seed = SEED_EMPTY; seedsUnanchored.incrementAndGet(); return }
            rec.peak.mark(top, tape.topAt); rec.peak.mark(run, tape.runAt)
            rec.seed = SEED_DONE; rec.historyRevision = seedSequence9878.incrementAndGet(); seedsDone.incrementAndGet()
        }
    }

    internal fun drain9603(nowMs: Long) { while (true) { val m = queue.pollFirst() ?: break; seedOne9603(m, nowMs); judgeAgain9746(m) } }

    private fun evict(nowMs: Long) {
        val cutoff = nowMs - 30 * 60_000L
        recs.entries.removeIf { it.value.lastAt < cutoff && it.value.seed != SEED_ASKED }
        if (recs.size < CAP_9603) return
        val oldest = recs.entries.sortedBy { it.value.lastAt }.take(CAP_9603 / 10).map { it.key }
        for (k in oldest) recs.remove(k)
    }

    /** The admission refused a live buy of this coin as past its peak: keep the coin so the report can grade the refusal. */
    fun noteRefusal9603(mint: String, lane: String, nowMs: Long) {
        refusals.incrementAndGet()
        val rec = recs[mint] ?: return
        val read = synchronized(rec) { rec.position(rec.lastPx, nowMs) to rec.lastPx }
        val px = read.second
        if (px <= 0.0) return
        synchronized(refused) {
            val had = refused[mint]
            if (had != null) { had.times++; return }
            if (refused.size >= RING_9603) refused.remove(refused.keys.first())
            refused[mint] = Refusal(mint, lane, read.first.share, read.first.peakAgeMin, px, nowMs)
            refusedCount = refused.size
        }
    }

    fun notePending9603(mint: String) {
        pendings.incrementAndGet()
        val rec = recs[mint] ?: return
        synchronized(rec) {
            if (rec.seed == SEED_NONE || rec.claim9746 != null) return
            rec.waiting9746 = true
        }
        // The answer may already have landed while this decision was being made.
        judgeAgain9746(mint)
    }

    private val attempts9746 = AtomicLong()

    /** Every lane waiting on this history read shares one callback. Never dispatch under the coin lock. */
    private fun judgeAgain9746(mint: String) {
        val rec = recs[mint] ?: return
        val dispatch = ChartTurn9727.rerun ?: return
        val key = synchronized(rec) {
            if (recs[mint] !== rec || !rec.waiting9746 || rec.claim9746 != null ||
                (rec.seed != SEED_DONE && rec.seed != SEED_EMPTY)) return
            "$mint|9746|${attempts9746.incrementAndGet()}".also { rec.claim9746 = it }
        }
        try { dispatch(mint, key) } catch (_: Throwable) { retryHistory9746(mint, key) }
    }

    /** A stale completion cannot release a new request or undo a retained replay. */
    internal fun retryHistory9746(mint: String, key: String) {
        val rec = recs[mint] ?: return
        synchronized(rec) {
            if (rec.waiting9746 && rec.claim9746 == key) {
                rec.waiting9746 = false
                rec.claim9746 = null
            }
        }
    }

    internal fun takenHistory9746(mint: String, key: String) {
        val rec = recs[mint] ?: return
        synchronized(rec) { if (rec.claim9746 == key) rec.waiting9746 = false }
    }

    internal fun currentHistory9746(mint: String, key: String): Boolean {
        val rec = recs[mint] ?: return false
        return synchronized(rec) { recs[mint] === rec && rec.claim9746 == key }
    }

    /** A live admission, by coin and lane: the door that said yes, the stage it read and the coin's life at that moment. */
    fun noteAdmit9603(mint: String, lane: String, door: String, stage: String, nowMs: Long) {
        if (admits.size >= NOTES_9603) admits.clear()
        val note = "lane=${lane.uppercase()} door=${door.take(48)} stage=${stage.ifBlank { "?" }} life=${position9603(mint, nowMs).compact}"
        admits["$mint|${lane.uppercase()}"] = note
        admits[mint] = note
    }

    /** The admission that [lane] last gave [mint]; the executor can name the lane differently, so the coin's newest admission answers then. */
    fun admitNote9603(mint: String, lane: String): String = admits["$mint|${lane.uppercase()}"] ?: admits[mint].orEmpty()

    /** The report section: the rule, its counts, and every coin it refused with what that coin did afterwards. */
    fun section(nowMs: Long = System.currentTimeMillis()): String = buildString {
        appendLine("  rule: a LIVE buy is refused ($REASON_9603) when the coin is at ${DEEP_SHARE_9603} or less of its own peak and that peak is")
        appendLine("        ${DEEP_PEAK_AGE_MIN_9603.toInt()}+ min old, or under ${STALE_SHARE_9603} of a peak ${STALE_PEAK_AGE_MIN_9603.toInt()}+ min old. DIP_HUNTER still buys a confirmed reclaim.")
        appendLine("  fresh top (9606): a LIVE buy also waits while the coin is under ${FADE_SHARE_9606} of a peak ${(FADE_PEAK_AGE_MIN_9606 * 60).toInt()}+ s old and its own last-minute prints are ${FADE_SELL_SHARE_PCT_9606.toInt()}%+ sells by SOL (${FADE_MIN_PRINTS_9606.toInt()}+ prints); waits=${fades.get()} (each is graded in the rows below)")
        appendLine("  flat hour (9724): a LIVE buy also waits while the coin's own prices of the last hour (4+ five-minute slots over 20+ min, by the price's own clock) stay inside $FLAT_RANGE_PCT_9724 %; the first move out of it ends the wait; waits=${flats.get()} (each is graded in the rows below)")
        appendLine("  coinsRead=${recs.size} refusals=${refusals.get()} waitedForTape=${pendings.get()} tapeSeeds: read=${seedsDone.get()} " +
            "noPrints=${seedsEmpty.get()} unanchored=${seedsUnanchored.get()} failed=${seedsFailed.get()} queueFull=${seedsDropped.get()} waiting=${queue.size} " +
            "marksOnOwnTrade9896=${marksMended9896.get()}")
        val rows = synchronized(refused) { refused.values.map { r -> gradeLine9603(r, nowMs) } }
        if (rows.isEmpty()) { appendLine("  no live buy refused as past its peak in this session"); return@buildString }
        appendLine("  coins refused as past their peak, and what each did after the refusal (highest and latest mark the bot heard):")
        for (row in rows.asReversed()) appendLine(row)
    }

    private fun gradeLine9603(r: Refusal, nowMs: Long): String {
        val high = (r.highPx / r.px - 1.0) * 100.0
        val last = (r.lastPx / r.px - 1.0) * 100.0
        val agoMin = (nowMs - r.at) / 60_000L
        val markAgeS = (nowMs - r.lastAt) / 1000L
        return "    ${r.mint.take(6)} ${r.lane.padEnd(14)} at %.2f of a peak %d min old, %d min ago, refused x%d: high after %+.1f%%, now %+.1f%% (mark %d s old)".format(
            java.util.Locale.US, r.share, r.peakAgeMin.toInt(), agoMin, r.times, high, last, markAgeS)
    }

    internal fun resetForTest9603() {
        stopSeeder()
        recs.clear(); admits.clear(); queue.clear(); synchronized(refused) { refused.clear(); refusedCount = 0 }
        fades.set(0L); flats.set(0L); flowSource9606 = { mint, now -> com.lifecyclebot.engine.market.BuyerFlow8666.read(mint, now)?.let { Flow9606(it.buySharePct, it.txPerMin, it.atMs) } }
        refusals.set(0L); pendings.set(0L); seedsDone.set(0L); seedsEmpty.set(0L); seedsUnanchored.set(0L); seedsDropped.set(0L); seedsFailed.set(0L)
    }
}
