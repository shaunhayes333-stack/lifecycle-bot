package com.lifecyclebot.engine.truth

/**
 * V5.0.9582 §A_QUALIFIED_COIN_IS_FOLLOWED_AND_RE_LOOKED_AT_WHEN_IT_DOUBLES — owner, 16 Dec: "you cant be using the data right
 * or looking the right way"; "relook goes live immediately".
 *
 * Reference case (5.0.9568, Brisbane 16 Dec): 63hc4n3M1wjJCie9Ri1t78971Ky51uH3MBkr1dYBpump. 04:29:13 first decision at a
 * $2,588 cap, SHITCOIN and EXPRESS natively qualified, admission refused LIVE_STAGE_UNREAD_8711. Last look 04:31:42 at
 * $4.66k. No lane decision for 7 h 15 min; next look 11:46:27 at $861k. The coin had left every watch.
 *
 * This object keeps every coin a lane natively qualified or admitted on a bounded follow list, marked only from prices the
 * bot already holds. When a followed coin's price reaches [TRIGGER_X] times its price at the bot's last look and it printed
 * inside [PRINT_FRESH_MS]:
 *  - it asks for one ordinary full lane decision ([onReLook]; BotService runs the coin's whole pipeline, live in LIVE). Every
 *    lane, safety check, admission and the final gate decide exactly as for any coin. The first-heard clock is not touched;
 *  - it opens one SHADOW buy under the simulated rule (half out at +50 % net, the rest at +200 % net, 15 % stop, cost on
 *    every leg), independent of the lane verdicts, graded on the marks in order: target before stop. The shadow buy is a
 *    record only. It holds no order authority and can never produce a ticket.
 *
 * Simulation this implements (tools/relook_sim.py on aate_edge_research_8877, 13-16 Dec): 60 min window 426 buys, 199 won
 * +50 %, 122 stopped, median +16.0 %. Its limits are carried in docs/build-evidence.json: the windows hold only peak and end
 * price, the buy was assumed to land at the doubling price, and the bot had never re-looked.
 *
 * Storage is fixed-size primitive arrays; a mark allocates nothing.
 *
 * V5.0.9583 — a followed coin is priced on ONE venue at a time. 5.0.9582 on the phone (17 Dec 02:43, 646 s): the held mark is
 * the newest across a coin's venues, so CYygHcUZ's look price 8.0e-9 was followed six seconds later by 2.9e-6 (366x), a
 * "doubling" that never traded, and 7DMvMgPF's shadow buy at 3.32e-6 was stopped 0.7 s later by 2.48e-6 from another venue.
 * 13 of 17 shadow buys read STOPPED on such pairs. A mark from another venue is now counted and left out; when the coin's
 * own venue has been silent past [PRINT_FRESH_MS_9582] the coin moves to the venue that is printing, its last-look price
 * restarts there, and an open shadow buy closes VENUE_CHANGED at its last price on the old venue. No doubling is read across
 * two venues.
 */
object SurvivorFollow9582 {
    const val ORIGIN_9582 = "SURVIVOR_RELOOK_9582"
    const val CAP_9582 = 2_000
    private const val TRIGGER_X_9582 = 2.0
    // V5.0.9589 — the early step: 1.25x to under 3x the last look, inside 15 minutes of the coin's first qualification
    internal const val EARLY_X_9589 = 1.25
    internal const val EARLY_MAX_X_9589 = 3.0
    private const val EARLY_WINDOW_MS_9589 = 15L * 60_000L
    private const val EARLY_VALID_MS_9589 = 60_000L
    private const val PRINT_FRESH_MS_9582 = 60_000L
    private const val PER_MINT_MS_9582 = 60_000L
    internal const val JUMP_X_9596 = 20.0
    private const val PER_MINUTE_9582 = 20
    private const val HALF1_NET_9582 = 50.0
    private const val HALF2_NET_9582 = 200.0
    private const val STOP_PCT_9582 = 15.0
    private const val DEFAULT_COST_PCT_9582 = 3.0
    private const val LIFE_MS = 12L * 3_600_000L
    private const val DEAD_MS = 30L * 60_000L
    private const val RECENT = 48
    private const val VERDICT_WINDOW_MS = 120_000L

    /** BotService: run the coin's full pipeline now (mint, re-look key). Null until the runtime starts. */
    @Volatile var onReLook: ((String, String) -> Unit)? = null

    private val index = HashMap<String, Int>(CAP_9582 * 2)
    private val mints = arrayOfNulls<String>(CAP_9582)
    private val firstQualMs = LongArray(CAP_9582)
    private val firstPx = DoubleArray(CAP_9582)
    private val lastLookPx = DoubleArray(CAP_9582)
    private val highPx = DoubleArray(CAP_9582)
    private val lastPx = DoubleArray(CAP_9582)
    private val lastMarkMs = LongArray(CAP_9582)
    private val venueOf = arrayOfNulls<String>(CAP_9582)
    private val reLooks = IntArray(CAP_9582)
    private val lastReLookMs = LongArray(CAP_9582)
    private val stepBase9751 = DoubleArray(CAP_9582)
    private val earlyX9589 = DoubleArray(CAP_9582)
    private val earlyAtMs9589 = LongArray(CAP_9582)
    private val lastDoubleMs9589 = LongArray(CAP_9582)    // the 2x rule's own per-coin limit: an early step never delays a doubling
    private val earlyLookPx9589 = DoubleArray(CAP_9582)   // the early step's own base: the 2x rule keeps lastLookPx untouched
    private var earlySteps9589 = 0L
    // shadow buy: 0 none, 1 whole position open, 2 first half sold
    private val shState = ByteArray(CAP_9582)
    private val shEntryPx = DoubleArray(CAP_9582)
    private val shLevelPx = DoubleArray(CAP_9582)
    private val shLookPx = DoubleArray(CAP_9582)
    private val shTrigMs = LongArray(CAP_9582)
    private val shCost = DoubleArray(CAP_9582)
    private val verdict = arrayOfNulls<String>(CAP_9582)
    private val verdictMs = LongArray(CAP_9582)
    private val verdictAdmitMs = LongArray(CAP_9582)
    private var size = 0

    private val minuteStamps = LongArray(PER_MINUTE_9582)
    private var minuteAt = 0

    private var followed = 0L; private var evicted = 0L; private var refusedFull = 0L; private var expired = 0L
    private var doublings = 0L; private var reLookCount = 0L; private var rateLimited = 0L; private var reLookAdmitted = 0L
    private var shadowBuys = 0L; private var won50 = 0L; private var over200 = 0L; private var stopped = 0L; private var flat = 0L
    private val gaps = DoubleArray(256); private var gapN = 0
    private var otherVenueMarks = 0L; private var venueMoves = 0L; private var venueClosed = 0L
    private var unitJumps9596 = 0L
    private val recent = arrayOfNulls<String>(RECENT); private var recentAt = 0

    /** Pure: the shadow rule's net (%) for a closed buy. [firstHalfSold] at +50 net; the rest left at [restGrossPct] gross. */
    fun net9582(firstHalfSold: Boolean, restGrossPct: Double, costPct: Double): Double {
        val rest = when {
            restGrossPct >= HALF2_NET_9582 + costPct -> HALF2_NET_9582
            restGrossPct <= -STOP_PCT_9582 -> -STOP_PCT_9582 - costPct
            else -> restGrossPct - costPct
        }
        return if (firstHalfSold) 0.5 * HALF1_NET_9582 + 0.5 * rest else rest
    }

    /** Pure: does [px] against the last-look price [lookPx], printed [printAgeMs] ago, trigger a re-look? */
    fun triggers9582(px: Double, lookPx: Double, printAgeMs: Long): Boolean =
        px.isFinite() && lookPx.isFinite() && lookPx > 0.0 && px >= TRIGGER_X_9582 * lookPx && printAgeMs in 0L..PRINT_FRESH_MS_9582

    /**
     * Pure (V5.0.9596): one mark [px] 20x or more above the coin's previous mark [prevPx] on the same venue is a price in a
     * different unit or pool, not a move the 2x rule buys. 17 Dec (5.0.9589): 13wobjGs went from $0.0000333 to $134.44 in one
     * mark (4,033,774x) and a shadow buy was opened on it.
     */
    fun unitJump9596(px: Double, prevPx: Double): Boolean =
        px.isFinite() && prevPx.isFinite() && prevPx > 0.0 && px >= JUMP_X_9596 * prevPx

    /** Pure (V5.0.9589): [px] is an early step from [lookPx]: 1.25x to under 3x, a fresh print, inside the first 15 minutes. */
    fun earlyStep9589(px: Double, lookPx: Double, printAgeMs: Long, sinceFirstMs: Long): Boolean =
        px.isFinite() && lookPx.isFinite() && lookPx > 0.0 && px >= EARLY_X_9589 * lookPx && px < EARLY_MAX_X_9589 * lookPx &&
            printAgeMs in 0L..PRINT_FRESH_MS_9582 && sinceFirstMs in 0L..EARLY_WINDOW_MS_9589

    private fun retireStep9751(i: Int) {
        earlyAtMs9589[i] = 0L
        earlyX9589[i] = 0.0
        stepBase9751[i] = 0.0
    }

    /** EarlyReLook9589: the step (x the last look) of [mint]'s early re-look fired in the last minute, else NaN. */
    @Synchronized fun earlyStepFor9589(mint: String, nowMs: Long): Double {
        val i = index[mint] ?: return Double.NaN
        return if (earlyAtMs9589[i] > 0L && nowMs - earlyAtMs9589[i] in 0L..EARLY_VALID_MS_9589 &&
            nowMs >= lastMarkMs[i] && nowMs - firstQualMs[i] in 0L..EARLY_WINDOW_MS_9589) earlyX9589[i] else Double.NaN
    }

    /**
     * SpecialistCandidateBooks7803: a lane published [stage] for [mint]. QUALIFIED and READY start the follow, whatever the
     * later admission or final-gate verdict; any publication of a followed coin is a look and resets its last-look price.
     */
    @Synchronized fun onPublished(mint: String, stage: String, nowMs: Long) {
        if (mint.isBlank() || nowMs <= 0L) return
        val i = index[mint]
        if (i != null) { if (lastPx[i] > 0.0) { lastLookPx[i] = lastPx[i]; earlyLookPx9589[i] = lastPx[i] }; return }
        if (stage != "QUALIFIED" && stage != "READY") return
        val slot = if (size < CAP_9582) freeSlot() else evictFor(nowMs)
        if (slot < 0) { refusedFull++; return }
        clear(slot)
        mints[slot] = mint; index[mint] = slot; firstQualMs[slot] = nowMs; size++; followed++
    }

    /**
     * CandidateAdmission8136: what [lane]'s admission decided of [mint] within two minutes of a re-look (a record only).
     * The first verdict after each re-look is kept beside the coin's shadow buy.
     */
    @Synchronized fun noteAdmission(mint: String, lane: String, admitted: Boolean, reason: String, nowMs: Long) {
        val i = index[mint] ?: return
        if (lastReLookMs[i] <= 0L || nowMs - lastReLookMs[i] !in 0L..VERDICT_WINDOW_MS) return
        if (admitted && verdictAdmitMs[i] < lastReLookMs[i]) { verdictAdmitMs[i] = nowMs; reLookAdmitted++ }
        if (verdictMs[i] >= lastReLookMs[i]) return
        verdictMs[i] = nowMs
        verdict[i] = (if (admitted) "ADMIT@" else "REFUSE:" + reason.take(48) + "@") + lane.take(16)
    }

    // V5.0.9599 — owner, 17 Dec: "it has to capture these trades early". The 14:57 report: fillGapP50=24.7 % and 1,153 of
    //    1,955 followed coins unmarked. A followed coin was priced only by the labeler's 5 s sweep, and only when other work had
    //    already left a mark for it, so a doubling was seen late or never. Each witnessed curve print now marks its own coin.
    private var printMarks9599 = 0L
    private var printFires9599 = 0L
    private var printStale9599 = 0L
    /** A print older than this at receipt is history (a back-filled page), not a mark. LaunchReplay8744.LIVE_LAG_MS_8748 is the tape's own bound. */
    internal const val PRINT_LIVE_LAG_MS_9599 = 15_000L
    /** The chain time of the last print applied to a slot: prints are ordered against prints, the sweep against receipt time. */
    private val lastPrintEventMs9599 = LongArray(CAP_9582)

    /** Pure: the curve venue alone feeds the follow list from prints (a pool print can name its venue two ways). */
    internal fun printFeeds9599(venue: String): Boolean = venue == "pump.curve"

    /** Pure: a print's USD price from its SOL price; NaN when either is unread. */
    internal fun printUsd9599(priceSol: Double, solUsd: Double): Double =
        if (!priceSol.isFinite() || priceSol <= 0.0 || !solUsd.isFinite() || solUsd <= 0.0) Double.NaN else priceSol * solUsd

    /** TradeTape8100, before it reads a SOL rate: is this print's coin followed on a venue prints may mark? */
    fun follows9599(mint: String, venue: String): Boolean {
        if (!printFeeds9599(venue)) return false
        synchronized(this) { return index.containsKey(mint) }
    }

    /**
     * TradeTape8100, on a witnessed print of a followed coin: the same marking the sweep does. The mark is stamped with the
     * phone's RECEIPT time, the clock the sweep's marks carry, so the two sources order against each other; the print's chain
     * time orders prints against prints and is its age. A print received more than [PRINT_LIVE_LAG_MS_9599] after it traded
     * is a history page and marks nothing.
     */
    fun onPrint9599(mint: String, eventMs: Long, priceSol: Double, recvMs: Long, venue: String, solUsd: Double): Boolean {
        if (!printFeeds9599(venue) || eventMs <= 0L || eventMs > recvMs) return false
        if (recvMs - eventMs > PRINT_LIVE_LAG_MS_9599) { synchronized(this) { if (index.containsKey(mint)) printStale9599++ }; return false }
        val usd = printUsd9599(priceSol, solUsd)
        if (usd.isNaN()) return false
        val fired = mark9599(mint, usd, recvMs, recvMs, venue, eventMs)
        if (fired) synchronized(this) { printFires9599++ }
        return fired
    }

    /**
     * One price the bot already holds for a followed coin: [px] USD per token, printed at [observedAtMs]. Returns true when
     * this mark triggered a re-look. Allocates nothing unless a shadow buy closes or a re-look is dispatched. [venue] is the
     * pool or curve the price was read on: a coin is compared only with its own venue (5.0.9583).
     */
    fun onMark(mint: String, px: Double, observedAtMs: Long, nowMs: Long, venue: String): Boolean =
        mark9599(mint, px, observedAtMs, nowMs, venue, 0L)

    /** [printEventMs] > 0: a tape print (its chain time); 0: a mark the sweep found. */
    private fun mark9599(mint: String, px: Double, observedAtMs: Long, nowMs: Long, venue: String, printEventMs: Long): Boolean {
        val fire: String?
        val doubled9600: Boolean
        val print = printEventMs > 0L
        synchronized(this) {
            val i = index[mint] ?: return false
            if (!px.isFinite() || px <= 0.0 || observedAtMs > nowMs || venue.isBlank()) return false
            // V5.0.9599 — a print is refused when an older one (by chain time) or a later-received mark already stands; prints of
            //    one chain second are taken in arrival order. A sweep mark is refused at or before the last mark's receipt.
            if (print) { if (observedAtMs < lastMarkMs[i] || printEventMs < lastPrintEventMs9599[i]) return false }
            else if (observedAtMs <= lastMarkMs[i]) return false
            val ageMs = if (print) nowMs - printEventMs else nowMs - observedAtMs
            val bound = venueOf[i]
            if (bound != null && bound != venue) {
                if (observedAtMs - lastMarkMs[i] <= PRINT_FRESH_MS_9582) { otherVenueMarks++; return false }
                // The coin's own venue went silent and another is printing: the follow moves there and starts a new look.
                if (shState[i].toInt() != 0) { venueClosed++; close(i, if (shState[i].toInt() == 2) "WON50_REST_VENUE_CHANGED" else "VENUE_CHANGED", (lastPx[i] / shEntryPx[i] - 1.0) * 100.0, nowMs) }
                retireStep9751(i)
                lastPrintEventMs9599[i] = printEventMs
                venueOf[i] = venue; venueMoves++
                lastPx[i] = px; lastMarkMs[i] = observedAtMs; lastLookPx[i] = px; earlyLookPx9589[i] = px
                return false
            }
            if (bound == null) venueOf[i] = venue
            if (print) { lastPrintEventMs9599[i] = printEventMs; printMarks9599++ }
            if (unitJump9596(px, lastPx[i])) {
                // V5.0.9596 — a new look starts at the jumped price: no doubling, no early step, no shadow buy on it
                if (shState[i].toInt() != 0) close(i, if (shState[i].toInt() == 2) "WON50_REST_PRICE_JUMP_9596" else "PRICE_JUMP_9596", (lastPx[i] / shEntryPx[i] - 1.0) * 100.0, nowMs)
                retireStep9751(i)
                unitJumps9596++
                lastPx[i] = px; lastMarkMs[i] = observedAtMs; lastLookPx[i] = px; earlyLookPx9589[i] = px
                return false
            }
            lastPx[i] = px; lastMarkMs[i] = observedAtMs
            if (firstPx[i] <= 0.0) { firstPx[i] = px; lastLookPx[i] = px; highPx[i] = px; return false }
            if (px > highPx[i]) highPx[i] = px
            if (shState[i].toInt() != 0) gradeOpen(i, px, nowMs)
            val doubling9589 = triggers9582(px, lastLookPx[i], ageMs)
            // A follow step belongs to the move that opened it. A collapse, an
            // overshoot or a new doubling ends it even if the next review is throttled.
            if (earlyAtMs9589[i] > 0L && (doubling9589 ||
                !earlyStep9589(px, stepBase9751[i], ageMs, nowMs - firstQualMs[i]))) retireStep9751(i)
            // V5.0.9589 — a 1.25x-3x step inside the first 15 minutes is a re-look too (no shadow buy: that grades the 2x rule)
            val earlyBase9589 = if (earlyLookPx9589[i] > 0.0) earlyLookPx9589[i] else lastLookPx[i]
            val early9589 = !doubling9589 && earlyStep9589(px, earlyBase9589, ageMs, nowMs - firstQualMs[i])
            if (!doubling9589 && !early9589) return false
            if (doubling9589) doublings++ else earlySteps9589++
            val since9589 = if (doubling9589) lastDoubleMs9589[i] else lastReLookMs[i]
            if (nowMs - since9589 < PER_MINT_MS_9582 && since9589 > 0L || !minuteRoom(nowMs)) { rateLimited++; return false }
            val look = lastLookPx[i]
            reLooks[i]++; lastReLookMs[i] = nowMs; reLookCount++
            verdict[i] = null
            verdictMs[i] = 0L
            minuteStamps[minuteAt] = nowMs; minuteAt = (minuteAt + 1) % PER_MINUTE_9582
            if (doubling9589) { lastLookPx[i] = px; lastDoubleMs9589[i] = nowMs }
            earlyLookPx9589[i] = px
            if (early9589) {
                stepBase9751[i] = earlyBase9589
                earlyX9589[i] = px / earlyBase9589
                // A delayed review must not renew the lifetime of a stale print.
                earlyAtMs9589[i] = if (print) printEventMs else observedAtMs
            }
            if (doubling9589 && shState[i].toInt() == 0) {
                // The fill is the mark that showed the doubling, not the 2.0x level: the gap between the two is measured.
                shState[i] = 1; shEntryPx[i] = px; shLevelPx[i] = TRIGGER_X_9582 * look; shLookPx[i] = look; shTrigMs[i] = nowMs
                shCost[i] = DEFAULT_COST_PCT_9582   // the route's own cost is not read here yet: every shadow line says costPct
                shadowBuys++
                gaps[gapN % gaps.size] = (px / shLevelPx[i] - 1.0) * 100.0; gapN++
            }
            doubled9600 = doubling9589
            fire = "$mint|${reLooks[i]}"
        }
        val key = fire ?: return false
        // V5.0.9600 — the early desk hears the step; the re-look below is this coin's full pass
        try { EarlyDesk9600.onSignal(mint, if (doubled9600) "DOUBLED" else "FOLLOW_STEP", nowMs, ownPass = true) } catch (_: Throwable) {}
        try { onReLook?.invoke(mint, key) } catch (_: Throwable) {}
        return true
    }

    private fun minuteRoom(nowMs: Long): Boolean {
        val oldest = minuteStamps[minuteAt]
        return oldest == 0L || nowMs - oldest >= 60_000L
    }

    private fun gradeOpen(i: Int, px: Double, nowMs: Long) {
        val g = (px / shEntryPx[i] - 1.0) * 100.0
        val c = shCost[i]
        if (shState[i].toInt() == 1 && g >= HALF1_NET_9582 + c) { shState[i] = 2; won50++ }
        if (shState[i].toInt() == 2 && g >= HALF2_NET_9582 + c) { over200++; close(i, "OVER200", g, nowMs); return }
        if (g <= -STOP_PCT_9582) { if (shState[i].toInt() == 1) stopped++; close(i, if (shState[i].toInt() == 2) "WON50_REST_STOPPED" else "STOPPED", g, nowMs) }
    }

    private fun close(i: Int, result: String, grossPct: Double, nowMs: Long) {
        val net = net9582(shState[i].toInt() == 2, grossPct, shCost[i])
        recent[recentAt] = "SURVIVOR_SHADOW_9582 mint=${mints[i]} triggerMs=${shTrigMs[i]} lookPx=${shLookPx[i]} triggerPx=${shLevelPx[i]} " +
            "fillPx=${shEntryPx[i]} fillBasis=TRIGGER_MARK fillGapPct=${f1((shEntryPx[i] / shLevelPx[i] - 1.0) * 100.0)} costPct=${f1(shCost[i])} " +
            "result=$result net=${f1(net)} closedMs=$nowMs reLooks=${reLooks[i]} venue=${venueOf[i] ?: "-"} firstVerdictAfterReLook=${verdict[i] ?: "NONE_RECORDED"}"
        recentAt = (recentAt + 1) % RECENT
        shState[i] = 0
    }

    /** ForwardReturnLabeler7731 tick: end the 12 h life of coins that are dead or back under their first price. */
    @Synchronized fun expire(nowMs: Long) {
        if (size == 0) return
        for (i in 0 until CAP_9582) {
            mints[i] ?: continue
            if (nowMs - firstQualMs[i] <= LIFE_MS || aliveAboveFirst(i, nowMs)) continue
            if (shState[i].toInt() != 0) { flat++; close(i, if (shState[i].toInt() == 2) "WON50_REST_FLAT" else "FLAT", (lastPx[i] / shEntryPx[i] - 1.0) * 100.0, nowMs) }
            remove(i); expired++
        }
    }

    private fun aliveAboveFirst(i: Int, nowMs: Long): Boolean =
        firstPx[i] > 0.0 && lastPx[i] > firstPx[i] && nowMs - lastMarkMs[i] <= DEAD_MS

    /** Pure (5.0.9595): a followed coin is still in scope while it printed (or was first qualified) inside the dead window. */
    fun inScopePure9595(followed: Boolean, quietMs: Long): Boolean = followed && quietMs in 0L..DEAD_MS

    /** GlobalTradeRegistry: is [mint] a coin this list is still following? Such a coin keeps its probation row. */
    @Synchronized fun inScope9595(mint: String, nowMs: Long): Boolean {
        val i = index[mint] ?: return false
        return inScopePure9595(true, nowMs - (if (lastMarkMs[i] > 0L) lastMarkMs[i] else firstQualMs[i]))
    }

    private fun freeSlot(): Int { for (i in 0 until CAP_9582) if (mints[i] == null) return i; return -1 }

    /** At capacity: the oldest dead coin (no print for 30 min) that is not above its first price; -1 when none may go. */
    private fun evictFor(nowMs: Long): Int {
        var best = -1
        for (i in 0 until CAP_9582) {
            mints[i] ?: continue
            val quietSince = if (lastMarkMs[i] > 0L) lastMarkMs[i] else firstQualMs[i]
            if (nowMs - quietSince <= DEAD_MS || (firstPx[i] > 0.0 && lastPx[i] > firstPx[i]) || shState[i].toInt() != 0) continue
            if (best < 0 || firstQualMs[i] < firstQualMs[best]) best = i
        }
        if (best >= 0) { remove(best); evicted++ }
        return best
    }

    private fun remove(i: Int) { mints[i]?.let { index.remove(it) }; clear(i); size-- }

    private fun clear(i: Int) {
        mints[i] = null; firstQualMs[i] = 0L; firstPx[i] = 0.0; lastLookPx[i] = 0.0; highPx[i] = 0.0; lastPx[i] = 0.0
        lastMarkMs[i] = 0L; lastPrintEventMs9599[i] = 0L; venueOf[i] = null; reLooks[i] = 0; lastReLookMs[i] = 0L; retireStep9751(i); earlyLookPx9589[i] = 0.0; lastDoubleMs9589[i] = 0L; shState[i] = 0; verdict[i] = null; verdictMs[i] = 0L; verdictAdmitMs[i] = 0L
    }

    /** ForwardReturnLabeler7731 tick: the followed mint in slot [i], or null. */
    @Synchronized fun mintAt(i: Int): String? = if (i in 0 until CAP_9582) mints[i] else null

    private fun f1(x: Double): String = if (x.isFinite()) (Math.round(x * 10.0) / 10.0).toString() else "-"

    private fun gapP50(): String {
        val n = minOf(gapN, gaps.size)
        if (n == 0) return "-"
        val s = gaps.copyOf(n); s.sort()
        return f1(s[n / 2])
    }

    @Synchronized fun line(): String {
        var open = 0; var unmarked = 0
        for (i in 0 until CAP_9582) { mints[i] ?: continue; if (shState[i].toInt() != 0) open++; if (firstPx[i] <= 0.0) unmarked++ }
        return "survivorFollow9582{followed=$followed active=$size unmarked=$unmarked evicted=$evicted expired=$expired refusedFull=$refusedFull " +
            "doublings=$doublings earlySteps9589=$earlySteps9589 reLooks=$reLookCount rateLimited=$rateLimited reLookAdmitted=$reLookAdmitted shadowBuys=$shadowBuys " +
            "won50=$won50 over200=$over200 stopped=$stopped flat=$flat open=$open fillGapP50=${gapP50()}% printMarks9599=$printMarks9599 printFires9599=$printFires9599 printStale9599=$printStale9599 " +
            "otherVenueMarks9583=$otherVenueMarks venueMoves9583=$venueMoves venueClosed9583=$venueClosed priceJumps9596=$unitJumps9596 " +
            "rule=re-look at ${TRIGGER_X_9582}x the last look on the coin's own venue; shadow half +50 half +200 stop 15; shadow is a record, not an order}"
    }

    /**
     * V5.0.9982 (R631) — the rows are copied under this object's lock (a few array copies) and written after it is released.
     * Building 70 KB of text inside the lock held the lanes' calls (earlyStepFor9589, onPublished, noteAdmission, inScope9595)
     * for the whole write; since 5.0.9979 the report builds at background priority, so they could wait behind it. Same text.
     */
    fun section(): String {
        val head: String; val m: Array<String?>; val q: LongArray; val fp: DoubleArray; val ll: DoubleArray; val hp: DoubleArray
        val lp: DoubleArray; val lm: LongArray; val vo: Array<String?>; val rl: IntArray; val vd: Array<String?>; val st: ByteArray
        val ep: DoubleArray; val rc = ArrayList<String>(RECENT)
        synchronized(this) {
            head = line()
            m = mints.copyOf(); q = firstQualMs.copyOf(); fp = firstPx.copyOf(); ll = lastLookPx.copyOf(); hp = highPx.copyOf()
            lp = lastPx.copyOf(); lm = lastMarkMs.copyOf(); vo = venueOf.copyOf(); rl = reLooks.copyOf(); vd = verdict.copyOf()
            st = shState.copyOf(); ep = shEntryPx.copyOf()
            for (k in 0 until RECENT) recent[(recentAt + k) % RECENT]?.let { rc.add(it) }
        }
        return buildString {
            appendLine(head)
            for (i in 0 until CAP_9582) {
                val mint = m[i] ?: continue
                if (st[i].toInt() == 0 && rl[i] == 0) continue
                appendLine("SURVIVOR_FOLLOW_9582 mint=$mint firstQualifiedMs=${q[i]} firstPx=${fp[i]} lastLookPx=${ll[i]} " +
                    "highPx=${hp[i]} lastPx=${lp[i]} lastMarkMs=${lm[i]} venue=${vo[i] ?: "-"} reLooks=${rl[i]} " +
                    "firstVerdictAfterReLook=${vd[i] ?: "NONE_RECORDED"} shadow=${when (st[i].toInt()) { 1 -> "OPEN"; 2 -> "OPEN_HALF_SOLD"; else -> "NONE" }}" +
                    (if (st[i].toInt() != 0) " fillPx=${ep[i]} nowPct=${f1((lp[i] / ep[i] - 1.0) * 100.0)}" else ""))
            }
            for (line in rc) appendLine(line)
        }
    }

    /** Restart: the follow rows as text, one coin per line (open shadow buys are not carried: their tape is broken). */
    @Synchronized fun encode(): String = buildString {
        for (i in 0 until CAP_9582) {
            val m = mints[i] ?: continue
            append(m).append('|').append(firstQualMs[i]).append('|').append(firstPx[i]).append('|').append(lastLookPx[i]).append('|')
                .append(highPx[i]).append('|').append(lastPx[i]).append('|').append(lastMarkMs[i]).append('|').append(reLooks[i])
                // Keep both reference prices and both cooldowns. A restart never
                // revives an early admission signal or an open shadow position.
                .append('|').append(earlyLookPx9589[i]).append('|').append(lastReLookMs[i])
                .append('|').append(lastDoubleMs9589[i]).append('|').append(lastPrintEventMs9599[i])
                .append('|').append(venueOf[i] ?: "").append('\n')
        }
    }

    @Synchronized fun restore(text: String, nowMs: Long) {
        for (row in text.lineSequence()) {
            val p = row.split('|')
            if ((p.size !in 8..9 && p.size != 13) || index.containsKey(p[0]) || size >= CAP_9582) continue
            val at = p[1].toLongOrNull() ?: continue
            if (p[0].isBlank() || nowMs - at > LIFE_MS || at > nowMs) continue
            val slot = freeSlot(); if (slot < 0) return
            clear(slot)
            mints[slot] = p[0]; index[p[0]] = slot; firstQualMs[slot] = at; size++
            firstPx[slot] = p[2].toDoubleOrNull() ?: 0.0; lastLookPx[slot] = p[3].toDoubleOrNull() ?: 0.0
            highPx[slot] = p[4].toDoubleOrNull() ?: 0.0; lastPx[slot] = p[5].toDoubleOrNull() ?: 0.0
            lastMarkMs[slot] = p[6].toLongOrNull() ?: 0L; reLooks[slot] = p[7].toIntOrNull() ?: 0
            if (p.size == 13) {
                earlyLookPx9589[slot] = p[8].toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
                lastReLookMs[slot] = p[9].toLongOrNull()?.takeIf { it in at..nowMs } ?: 0L
                lastDoubleMs9589[slot] = p[10].toLongOrNull()?.takeIf { it in at..lastReLookMs[slot] } ?: 0L
                lastPrintEventMs9599[slot] = p[11].toLongOrNull()?.takeIf { it in 1L..nowMs } ?: 0L
                // The previous pass belongs to the old process. No subsequent
                // ordinary admission may answer it as though it just fired.
                verdictMs[slot] = lastReLookMs[slot]
                verdictAdmitMs[slot] = lastReLookMs[slot]
            }
            venueOf[slot] = p.getOrNull(if (p.size == 13) 12 else 8)?.takeIf { it.isNotBlank() }
        }
    }

    private const val FILE_9582 = "aate_survivor_follow_9582.txt"
    @Volatile private var file9582: java.io.File? = null
    @Volatile private var savedAtMs = 0L

    /** Boot (LearningResetSweep7781.applyPendingAtBoot): read the follow rows a previous process saved. */
    fun load(dir: java.io.File, nowMs: Long = System.currentTimeMillis()) {
        val f = java.io.File(dir, FILE_9582); file9582 = f
        try { if (f.isFile) restore(f.readText(), nowMs) } catch (_: Throwable) {}
    }

    /** ForwardReturnLabeler7731 tick: save the rows at most every five minutes (one bounded text file, replaced whole). */
    fun saveIfDue(nowMs: Long) {
        val f = file9582 ?: return
        if (nowMs - savedAtMs < 5L * 60_000L) return
        savedAtMs = nowMs
        try { val tmp = java.io.File(f.parentFile, f.name + ".tmp"); tmp.writeText(encode()); tmp.renameTo(f) } catch (_: Throwable) {}
    }

    @Synchronized internal fun resetForTest() {
        index.clear(); for (i in 0 until CAP_9582) clear(i); size = 0
        minuteStamps.fill(0L); minuteAt = 0; gapN = 0; recent.fill(null); recentAt = 0
        followed = 0; evicted = 0; refusedFull = 0; expired = 0; doublings = 0; earlySteps9589 = 0; reLookCount = 0; rateLimited = 0; reLookAdmitted = 0; printMarks9599 = 0; printFires9599 = 0; printStale9599 = 0
        shadowBuys = 0; won50 = 0; over200 = 0; stopped = 0; flat = 0; otherVenueMarks = 0; venueMoves = 0; venueClosed = 0; unitJumps9596 = 0
        onReLook = null; file9582 = null; savedAtMs = 0L
    }

    @Synchronized internal fun countsForTest(): LongArray =
        longArrayOf(followed, size.toLong(), doublings, reLookCount, rateLimited, shadowBuys, won50, over200, stopped, flat, evicted, refusedFull)

    @Synchronized internal fun venueCountsForTest(): LongArray = longArrayOf(otherVenueMarks, venueMoves, venueClosed)

    @Synchronized internal fun lastShadowLineForTest(): String? = recent[(recentAt + RECENT - 1) % RECENT]
}
