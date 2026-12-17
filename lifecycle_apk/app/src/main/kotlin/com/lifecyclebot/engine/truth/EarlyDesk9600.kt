package com.lifecyclebot.engine.truth

/**
 * V5.0.9600 §THE_EARLY_DESK — owner, 17 Dec: "we have to build an early signal engine, tied to the cheat sheets, signal
 * engines, llm and runner engines. we have the data across thousands of coins"; "it has to change dude. its not on
 * averages!!!! it has minimum profit targets that are not 6%"; "132 gave 100% plus we should of bought and traded every
 * single one ... for a win of at least 75%. the 18 that ran 1000% plus we should be hitting at least ten of those with a
 * minimum win of 800%"; "it has to capture these trades early and ride/hold/manage the token".
 *
 * What was measured first (hours export 14-17 Dec, each coin on its own row, 5.0.9599 notes in docs/DATA_MAP.md): no reading
 * taken at the bot's look separates the coins that doubled from the rest, a model over all 118 readings does not hold over
 * four hours, and the early readings are absent at most looks (first-block buyers 83 %, holder speed 79 %, new buyers 64 %).
 * The engines that DO read a coin's first minutes already run, each alone: the run tape (RunTape8293: a run or a base
 * break on the executed prints), the early buyers (EarlyBuyers9573: a wallet with an earlier runner bought this one), the
 * runner hunter (RunnerHunter9230: its model's pick), the follow list (SurvivorFollow9582: an early step or a doubling since
 * the last look) and the owner's signals on the tape (LaunchSniper8748 / SignalTape8828). Each hands its coin over on its
 * own and none knows another fired on the same coin seconds earlier; each is graded on a mean.
 *
 * This desk is the one place they meet, coin by coin:
 *  - [onSignal]: an engine says "this coin, now". The desk keeps the coin's own list of who fired and when.
 *  - CONFLUENCE: two DIFFERENT engines on the same coin inside [CONFLUENCE_MS_9600] ask for one ordinary full pass now
 *    ([onConfluence]; BotService runs the coin through every lane, cheat-sheet band, safety check, admission and the final
 *    gate, live in LIVE, exactly as a re-look does). The desk buys nothing, sizes nothing and refuses nothing.
 *  - TARGETS, not a mean: from the first print the phone receives AFTER the signal (the price a buy could have had), the
 *    coin's own later prints say whether it reached +25 %, +75 % and +800 % BEFORE it printed 15 % under that price, in the
 *    order they happened. Each coin ends as T25 / T75 / T800, STOP_FIRST, FLAT_4H, or is still OPEN. The report counts coins
 *    and lists them; it prints no average. One ledger from the first signal, one from the confluence.
 *
 * Limits, stated on the line: a print price is not a fill (no cost, no slippage, no latency beyond the next print); the price
 * series is the venue of the first print, so a coin that migrates is graded as far as that venue printed; the ledger is in
 * memory and a restart drops the open coins. A count here is evidence about a signal, never a booked result.
 */
object EarlyDesk9600 {
    const val ORIGIN_9600 = "EARLY_DESK_9600"
    const val CAP_9600 = 1_500
    const val CONFLUENCE_MS_9600 = 180_000L
    private const val GRADE_MS_9600 = 4L * 3_600_000L
    private const val STOP_PCT_9600 = 15.0
    private const val PER_MINUTE_9600 = 10
    private const val JUMP_X_9600 = 20.0
    private const val ROWS_9600 = 24

    /** The engines that can speak, and the family each belongs to: two kinds of one family are one engine, not a confluence. */
    private val KINDS_9600 = arrayOf("RUN_TAPE", "BASE_BREAK", "EARLY_BUYER", "RUNNER_HUNTER", "FOLLOW_STEP", "DOUBLED", "SIGNAL_TAPE")
    private val FAMILY_9600 = intArrayOf(0, 0, 1, 2, 3, 3, 4)
    private val TARGETS_9600 = doubleArrayOf(25.0, 75.0, 800.0)

    /** Set by BotService: one ordinary full pass for the coin (mint, once-key). */
    @Volatile var onConfluence: ((String, String) -> Unit)? = null
    /** Set by BotService: the onboard LLM's grade of the launch, when it has one. Shown on the coin's row; decides nothing here. */
    @Volatile var llmGrade: ((String) -> Int?)? = null

    internal class Leg {
        var armMs = 0L; var entryPx = 0.0; var entryMs = 0L
        var hiPct = 0.0; var lowPct = 0.0
        var hit = 0; val hitMs = LongArray(3); var stopMs = 0L; var jumped = false
    }

    internal class Coin(val mint: String, val firstMs: Long) {
        val lastMs = LongArray(KINDS_9600.size)
        var kinds = 0; var venue: String? = null; var lastPx = 0.0; var lastPrintMs = 0L
        val first = Leg(); val conf = Leg(); var confMs = 0L; var confKinds = 0
    }

    private val coins = java.util.concurrent.ConcurrentHashMap<String, Coin>()
    private val signals = java.util.concurrent.atomic.AtomicLongArray(KINDS_9600.size)
    private val confluences = java.util.concurrent.atomic.AtomicLong()
    private val dispatched = java.util.concurrent.atomic.AtomicLong()
    private val rateLimited = java.util.concurrent.atomic.AtomicLong()
    private val coveredByOwnPass = java.util.concurrent.atomic.AtomicLong()
    private val otherVenue = java.util.concurrent.atomic.AtomicLong()
    private val evictedOpen = java.util.concurrent.atomic.AtomicLong()
    /** Outcomes of coins that left the desk, [first leg, confluence leg] x [NO_PRINT, T25, T75, T800, STOP_FIRST, FLAT_4H, PRICE_JUMP]. */
    private val gone = Array(2) { java.util.concurrent.atomic.AtomicLongArray(7) }
    private val minuteStamps = LongArray(PER_MINUTE_9600); private var minuteAt = 0

    // ── pure rules ──

    /** One print applied to one leg. Targets count only until the first print 15 % under the entry. */
    internal fun step9600(leg: Leg, px: Double, atMs: Long) {
        if (leg.entryPx <= 0.0 || leg.stopMs > 0L || leg.jumped) return
        val pct = (px / leg.entryPx - 1.0) * 100.0
        if (pct > leg.hiPct) leg.hiPct = pct
        if (pct < leg.lowPct) leg.lowPct = pct
        if (pct <= -STOP_PCT_9600) { leg.stopMs = atMs; return }
        for (k in TARGETS_9600.indices) if (leg.hit and (1 shl k) == 0 && pct >= TARGETS_9600[k]) { leg.hit = leg.hit or (1 shl k); leg.hitMs[k] = atMs }
    }

    /** NO_PRINT, T25, T75, T800, STOP_FIRST, FLAT_4H, PRICE_JUMP or OPEN. A stop after +25 % was reached leaves the coin at the target it reached. */
    internal fun outcome9600(leg: Leg, nowMs: Long): String = when {
        leg.armMs <= 0L -> "-"
        leg.hit and 4 != 0 -> "T800"
        leg.hit and 2 != 0 -> "T75"
        leg.hit and 1 != 0 -> "T25"
        leg.stopMs > 0L -> "STOP_FIRST"
        leg.jumped -> "PRICE_JUMP"
        leg.entryPx <= 0.0 -> if (nowMs - leg.armMs >= GRADE_MS_9600) "NO_PRINT" else "OPEN"
        nowMs - leg.entryMs >= GRADE_MS_9600 -> "FLAT_4H"
        else -> "OPEN"
    }

    internal fun family9600(kind: Int): Int = FAMILY_9600[kind]

    /** Another family spoke on this coin inside the window. */
    internal fun confluence9600(lastMs: LongArray, kind: Int, nowMs: Long): Boolean {
        for (j in lastMs.indices) {
            if (FAMILY_9600[j] == FAMILY_9600[kind] || lastMs[j] <= 0L) continue
            if (nowMs - lastMs[j] in 0L..CONFLUENCE_MS_9600) return true
        }
        return false
    }

    internal fun unitJump9600(px: Double, prevPx: Double): Boolean =
        prevPx > 0.0 && (px >= JUMP_X_9600 * prevPx || px * JUMP_X_9600 <= prevPx)

    // ── feeds ──

    fun tracks9600(mint: String): Boolean = coins.containsKey(mint)

    /**
     * An engine names a coin. Returns true when this signal made the coin's confluence and the desk asked for the full pass.
     * [ownPass]: the engine is running its own full pass for this coin at this moment (a follow-list re-look, a runner pick,
     * an armed rule fire), so the confluence is recorded and graded and no second pass is asked for.
     */
    fun onSignal(mint: String, kind: String, nowMs: Long, ownPass: Boolean = false): Boolean {
        val k = KINDS_9600.indexOf(kind)
        if (k < 0 || mint.isBlank() || nowMs <= 0L) return false
        var c = coins[mint]
        if (c == null) {
            if (coins.size >= CAP_9600) evict(nowMs)
            val fresh = Coin(mint, nowMs)
            c = coins.putIfAbsent(mint, fresh) ?: fresh
        }
        var key: String? = null
        synchronized(c) {
            if (c.first.armMs == 0L) c.first.armMs = nowMs
            if (c.lastMs[k] == 0L) signals.incrementAndGet(k)
            val meets = confluence9600(c.lastMs, k, nowMs)
            c.lastMs[k] = nowMs; c.kinds = c.kinds or (1 shl k)
            if (meets && c.confMs == 0L) {
                c.confMs = nowMs; c.conf.armMs = nowMs; c.confKinds = c.kinds
                confluences.incrementAndGet()
                if (ownPass) coveredByOwnPass.incrementAndGet()
                else if (minuteRoom(nowMs)) key = "$mint|9600|$nowMs" else rateLimited.incrementAndGet()
            }
        }
        val fire = key ?: return false
        dispatched.incrementAndGet()
        try { onConfluence?.invoke(mint, fire) } catch (_: Throwable) {}
        return true
    }

    /** A witnessed executed print of a coin the desk holds. The first print received after a signal is that leg's entry price. */
    fun onPrint9600(mint: String, eventMs: Long, priceSol: Double, recvMs: Long, venue: String) {
        val c = coins[mint] ?: return
        if (!priceSol.isFinite() || priceSol <= 0.0 || eventMs <= 0L || eventMs > recvMs || venue.isBlank()) return
        synchronized(c) {
            val bound = c.venue
            if (bound == null) c.venue = venue else if (bound != venue) { otherVenue.incrementAndGet(); return }
            if (unitJump9600(priceSol, c.lastPx)) {
                for (leg in arrayOf(c.first, c.conf)) if (leg.entryPx > 0.0 && leg.stopMs == 0L) leg.jumped = true
                c.lastPx = priceSol; c.lastPrintMs = recvMs
                return
            }
            c.lastPx = priceSol; c.lastPrintMs = recvMs
            for (leg in arrayOf(c.first, c.conf)) {
                if (leg.armMs <= 0L) continue
                if (leg.entryPx <= 0.0) { if (recvMs > leg.armMs) { leg.entryPx = priceSol; leg.entryMs = recvMs }; continue }
                step9600(leg, priceSol, recvMs)
            }
        }
    }

    private fun minuteRoom(nowMs: Long): Boolean = synchronized(minuteStamps) {
        if (nowMs - minuteStamps[minuteAt] < 60_000L && minuteStamps[minuteAt] > 0L) return false
        minuteStamps[minuteAt] = nowMs; minuteAt = (minuteAt + 1) % PER_MINUTE_9600
        true
    }

    private fun slot(o: String): Int = when (o) { "NO_PRINT" -> 0; "T25" -> 1; "T75" -> 2; "T800" -> 3; "STOP_FIRST" -> 4; "FLAT_4H" -> 5; "PRICE_JUMP" -> 6; else -> -1 }

    /** The desk is full: the coin whose first signal is oldest leaves, and its outcomes stay in the counts. */
    private fun evict(nowMs: Long) {
        var oldest: Coin? = null
        for (c in coins.values) if (oldest == null || c.firstMs < oldest.firstMs) oldest = c
        val c = oldest ?: return
        if (coins.remove(c.mint) == null) return
        synchronized(c) {
            for ((i, leg) in arrayOf(c.first, c.conf).withIndex()) {
                val s = slot(outcome9600(leg, nowMs))
                if (s >= 0) gone[i].incrementAndGet(s) else if (leg.armMs > 0L) evictedOpen.incrementAndGet()
            }
        }
    }

    // ── report ──

    private fun kindsOf(mask: Int): String {
        val sb = StringBuilder()
        for (k in KINDS_9600.indices) if (mask and (1 shl k) != 0) { if (sb.isNotEmpty()) sb.append('+'); sb.append(KINDS_9600[k]) }
        return if (sb.isEmpty()) "-" else sb.toString()
    }

    private fun counts(i: Int, nowMs: Long): String {
        val n = LongArray(7) { gone[i].get(it) }; var open = 0L
        for (c in coins.values) synchronized(c) {
            val leg = if (i == 0) c.first else c.conf
            if (leg.armMs > 0L) { val s = slot(outcome9600(leg, nowMs)); if (s >= 0) n[s]++ else open++ }
        }
        // a coin that reached +75 % also reached +25 %: the three target counts are nested, not exclusive
        val t25 = n[1] + n[2] + n[3]; val t75 = n[2] + n[3]
        return "coins=${t25 + n[4] + n[5] + n[0] + n[6] + open} reached+25=$t25 reached+75=$t75 reached+800=${n[3]} STOP_FIRST=${n[4]} FLAT_4H=${n[5]} " +
            "OPEN=$open NO_PRINT=${n[0]} PRICE_JUMP=${n[6]}"
    }

    fun line(nowMs: Long = System.currentTimeMillis()): String {
        val sig = StringBuilder()
        for (k in KINDS_9600.indices) { if (k > 0) sig.append(' '); sig.append(KINDS_9600[k]).append('=').append(signals.get(k)) }
        return "earlyDesk9600[held=${coins.size} coinsBySignal{$sig} confluence=${confluences.get()} fullPassAsked=${dispatched.get()} " +
            "engineRanItsOwnPass=${coveredByOwnPass.get()} rateLimited=${rateLimited.get()} otherVenuePrints=${otherVenue.get()} leftWhileOpen=${evictedOpen.get()} | " +
            "firstSignal{${counts(0, nowMs)}} | confluence{${counts(1, nowMs)}} " +
            "rule=one row per coin; entry = the first print received after the signal; a target counts only if the coin's own prints reached it " +
            "before printing ${STOP_PCT_9600.toInt()}% under that entry; print prices, no cost, not fills; counts of coins, no mean; " +
            "confluence = two different engines on one coin inside ${CONFLUENCE_MS_9600 / 1000}s -> one ordinary full pass, every lane and safety check decides]"
    }

    private fun legText(name: String, leg: Leg, nowMs: Long): String {
        if (leg.armMs <= 0L) return "$name=-"
        val o = outcome9600(leg, nowMs)
        if (leg.entryPx <= 0.0) return "$name=$o"
        val t = StringBuilder()
        for (k in TARGETS_9600.indices) if (leg.hit and (1 shl k) != 0) t.append(" t").append(TARGETS_9600[k].toInt()).append('=').append((leg.hitMs[k] - leg.entryMs) / 1000).append('s')
        if (leg.stopMs > 0L) t.append(" stopAt=").append((leg.stopMs - leg.entryMs) / 1000).append('s')
        return "$name=$o entryPxSol=${leg.entryPx} entryAfterSignalMs=${leg.entryMs - leg.armMs} high=${"%+.0f".format(leg.hiPct)}% low=${"%+.0f".format(leg.lowPct)}%$t"
    }

    fun section(nowMs: Long = System.currentTimeMillis()): String = buildString {
        appendLine(line(nowMs))
        val all = coins.values.sortedByDescending { it.firstMs }
        val shown = LinkedHashSet<Coin>()
        for (c in all) if (c.confMs > 0L && shown.size < ROWS_9600 / 2) shown.add(c)
        for (c in all) if (shown.size < ROWS_9600) shown.add(c)
        for (c in shown) synchronized(c) {
            val llm = try { llmGrade?.invoke(c.mint) } catch (_: Throwable) { null }
            appendLine("EARLY_DESK_9600 mint=${c.mint} firstSignalMs=${c.firstMs} engines=${kindsOf(c.kinds)} venue=${c.venue ?: "-"} " +
                "llm=${llm ?: "-"} ${legText("first", c.first, nowMs)} | confluenceMs=${if (c.confMs > 0L) c.confMs.toString() else "-"} " +
                legText("confluence", c.conf, nowMs))
        }
    }

    internal fun resetForTest9600() {
        coins.clear(); confluences.set(0); dispatched.set(0); rateLimited.set(0); coveredByOwnPass.set(0); otherVenue.set(0); evictedOpen.set(0)
        for (k in KINDS_9600.indices) signals.set(k, 0)
        for (g in gone) for (i in 0 until 7) g.set(i, 0)
        synchronized(minuteStamps) { java.util.Arrays.fill(minuteStamps, 0L); minuteAt = 0 }
        onConfluence = null; llmGrade = null
    }

    internal fun coinForTest9600(mint: String): Coin? = coins[mint]
    internal fun heldForTest9600(): Int = coins.size
}
