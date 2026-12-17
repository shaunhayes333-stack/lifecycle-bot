package com.lifecyclebot.network

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * V5.0.9369 §TWO_GB_A_DAY — owner, 10 Dec 18:22: "cut it right back thats fucking insane!!!!! max 2 gig a day. stop streaming
 * rubbish" (18:05: "over 120 gig in 2 days"). Measured (16:15 report, 5.0.9364, UTC day to 06:15): the three firehoses alone moved
 * ~7.0 GB in 6.25 h — the pump.fun program logs stream (MINT_LOGS 2,492 MB; 47 % of its frames failed transactions the stream
 * cannot filter), the watched-wallet stream (SMART_MONEY_STREAM 2,236 MB; 4 buys seen in the session) and the per-mint full
 * transaction tape (HELIUS_TAPE_8307 2,188 MB; 85 % of its transactions not swaps). None of them can fit in 2 GB a day.
 *
 * The rule, by the phone's own count for this app (TrafficStats, local day, kept across restarts):
 *  - the program firehose and the wallet firehose never stream (superseding 8475 "lean on helius" for the program stream: the
 *    tape comes from PumpPortal's per-coin trades, or the per-mint fallback);
 *  - the per-mint full-transaction tape streams only while the day is under its pace ([pace9369]);
 *  - at the day's [DAY_BUDGET_BYTES_9369] every HTTP call that is not execution (sends, blockhash, balances, fees, Jupiter /
 *    PumpPortal trade routes) is refused locally, and no new per-mint stream opens, until the next local day.
 */
// ── V5.0.9370 §SPEND_THE_DAY_ON_WHAT_TRADES — owner, 10 Dec 18:30: "raise it to 4 gig. be smarter about how he handle data. the
//    meme trader still needs to function correctly just not burn thru 500 gig of data a week". The budget is 4 GB a day, spent by
//    priority against the day's pace (150 MB + budget x the share of the local day gone), by the phone's own count:
//      1. execution (sends, blockhash, balances, fees, Jupiter / Jito / PumpPortal trade routes) — always;
//      2. the pump.fun program tape (the meme trader's view of every launch's trades) — while the day is under pace, with a
//         100 MB margin before it comes back on, so it runs in long stretches, not flickers; at the true wire cost the phone
//         counts, so if the stream is compressed on the wire it simply runs more of the day;
//      3. the per-mint full-transaction tape — only under three quarters of pace (it yields first);
//      4. Helius enrichment reads (transaction history, parsed transactions, DAS) — refused while the day is over pace;
//      5. the watched-wallet firehose — never (2,236 MB in 6.25 h for 4 buys seen).
//    Past the day's budget only execution goes out. ──
object DataBudget9369 {
    // V5.0.9454 — owner, 12 Dec 21:11: the daily data cap is 10 GB (asked "what should the new daily data cap be"; was 4 GB).
    //    The 20:27 report: the count less the program tape ran ~950 MB an hour (263 MB in 16.6 min), so 4 GB lasted about
    //    four hours and the streams stopped at 3 GB. The bands keep 9390's shape against the new cap: streams stop at three
    //    quarters of it (7.5 GB, as 3 GB was of 4); trading reads go on to the cap; from 10 GB execution only, so 10 GB is
    //    the most a day can cost (it was 6 GB).
    const val DAY_BUDGET_BYTES_9369 = 10_000_000_000L   // V5.0.9454 — owner set the cap to 10 GB (12 Dec 21:11); V5.0.9370 raised 2 GB to 4 GB
    internal const val PROGRAM_MARGIN_BYTES_9370 = 100_000_000L
    @Volatile private var programOn9370 = true
    private val programFlips9370 = java.util.concurrent.atomic.AtomicLong(0L)
    private val enrichmentRefused9370 = java.util.concurrent.atomic.AtomicLong(0L)

    /** Pure: the program tape's next state — off once the day passes pace, on again only [margin] under it. */
    internal fun programNext9370(on: Boolean, used: Long, pace: Long, margin: Long = PROGRAM_MARGIN_BYTES_9370): Boolean =
        if (on) used <= pace else used < pace - margin

    // ── V5.0.9389 §THE_STREAMS_LEAVE_THE_REST_OF_THE_DAY_ITS_SHARE — owner, 10 Dec 23:29: "seems totally dead". The 23:29 report
    //    (5.0.9388, up 8.3 min): dataBudget9369[today=4013MB pace=4000MB spent=true refusedHttp=55674]. The program tape ran
    //    while the day was under pace; near the day's end pace reaches the budget itself (pace = 150 MB + budget x the day
    //    gone, capped at the budget), so the tape could spend the last of the 4 GB and leave nothing for the rest: past the
    //    budget only execution goes out (R50), every price, pool and safety read was refused, and the bot stood still until
    //    local midnight. The tape there was 124 frames a second at 1.76 KB (44 % failed transactions the logs filter cannot
    //    drop), about 780 MB an hour. Now both tapes ration against the pace LESS a reserve for the rest of the local day's
    //    other traffic: the hours left x the app's measured rate while the program tape is off (the day's whole average —
    //    an upper bound, as it includes the tape — until 10 minutes of tape-off traffic are measured; the cap's even spread,
    //    budget / 24 h, before either exists), plus 150 MB. The cap, the priority order and R50 are unchanged. ──
    internal const val RESERVE_FLOOR_BYTES_9389 = 150_000_000L

    // ── V5.0.9390 §TRADING_OUTLASTS_THE_STREAMS — owner, 10 Dec 23:44: "do what will bring back trading but the internet data use
    //    reasonable" (23:42: what a day costs "at a pace that won't send me broke"). Measured by the phone (TrafficStats): 1.2-1.7
    //    GB an hour with the program tape on; the tape alone 175-780 MB an hour. At 4 GB only execution went out (R50 as it was),
    //    so the bot read no price, pool or safety fact and stood still. Now the day is spent in bands:
    //      under [STREAMS_STOP_BYTES_9390] (3 GB): as before (tapes paced with the 9389 reserve);
    //      from 3 GB: every stream that is not a held position's stops (program tape, per-mint tape, per-mint log subscriptions
    //        trimmed to the held positions') and Helius enrichment reads wait — trading reads (prices, pools, quotes, chain
    //        reads, safety) and execution go on;
    //      from [TRADING_CEILING_BYTES_9390] (6 GB): only execution, until the next local day (R50's stop, moved from 4 GB).
    //    The 4 GB day remains the target the tapes are paced to; 6 GB is the most a day can cost. ──
    const val STREAMS_STOP_BYTES_9390 = 7_500_000_000L   // V5.0.9454 — three quarters of the 10 GB cap (was 3 GB of 4)
    const val TRADING_CEILING_BYTES_9390 = 10_000_000_000L   // V5.0.9454 — the cap itself: the most a day can cost (was 6 GB)
    private val streamsHeldRefused9390 = java.util.concurrent.atomic.AtomicLong(0L)

    /** Streams that are not a held position's stop from [STREAMS_STOP_BYTES_9390] for the rest of the local day. */
    fun streamsHeld9390(nowMs: Long = System.currentTimeMillis()): Boolean = usedToday9369(nowMs) >= STREAMS_STOP_BYTES_9390

    /** Pure: the band a request falls in at [used] bytes today: 0 everything, 1 trading reads + execution, 2 past the cap (V5.0.9597: trading reads + execution, background waits; was execution only). */
    internal fun band9390(used: Long): Int = when {
        used >= TRADING_CEILING_BYTES_9390 -> 2
        used >= STREAMS_STOP_BYTES_9390 -> 1
        else -> 0
    }
    internal const val OFF_RATE_MIN_MS_9389 = 10L * 60_000L
    @Volatile private var offBytes9389 = 0L
    @Volatile private var offMs9389 = 0L
    @Volatile private var lastSampleMs9389 = 0L
    @Volatile private var lastSampleUsed9389 = -1L
    @Volatile private var firstSampleMs9389 = 0L

    /** Pure: bytes the rest of the local day needs — [hoursLeft] x [bytesPerHour] + [floor]. */
    internal fun reserve9389(dayFraction: Double, bytesPerHour: Double, floor: Long = RESERVE_FLOOR_BYTES_9389): Long {
        val hoursLeft = (1.0 - dayFraction.coerceIn(0.0, 1.0)) * 24.0
        return floor + (hoursLeft * bytesPerHour.coerceAtLeast(0.0)).toLong()
    }

    /** Pure: the app's rate for the reserve — measured tape-off rate, else the day's average, else the cap's even spread. */
    internal fun rate9389(offBytes: Long, offMs: Long, usedToday: Long, elapsedMs: Long, budget: Long = DAY_BUDGET_BYTES_9369): Double = when {
        offMs >= OFF_RATE_MIN_MS_9389 -> offBytes * 3_600_000.0 / offMs
        elapsedMs >= OFF_RATE_MIN_MS_9389 -> usedToday * 3_600_000.0 / elapsedMs
        else -> budget / 24.0
    }

    /** The tapes' pace: the day's pace less what the rest of the day needs for everything else. */
    // V5.0.9394 — superseded the 9389 reserve: on the 01:07 report (5.0.9393) it read tapePace9389=-3623MB at 01:07 — before any
    //    tape-off rate was measured it charged the rest of the day at the cap's even spread (167 MB/h x 22.9 h = 3.8 GB), so both
    //    tapes stayed off all day: heard live prints fell from 325 to 20 in a session, the runner hunter tracked 8 coins (130 the
    //    session before). The 3 GB streams stop (9390) already keeps the rest of the day for trading reads, so the tapes are
    //    paced to the day's pace, capped at 3 GB; the tape-off rate is still measured and shown.
    // V5.0.9404 §THE_TAPES_ARE_PACED_FROM_WHEN_THE_COUNT_BEGAN — owner, 11 Dec 04:02: "fix all identified issues". 03:43 report
    //    (5.0.9402, 8.6 min after the owner's restart reset the count, 9392): dataBudget9369[today=650MB pace=771MB tapePace=771MB
    //    programTape=ON]; netBytes9368 metered 482 MB in 8.4 min (3,441 MB/h), ws:MINT_LOGS 264 MB. The pace was the day's share
    //    from LOCAL MIDNIGHT (150 MB + 4 GB x 0.155 of the day at 03:43), so a count that had just begun at 0 held 771 MB of
    //    allowance and the program tape spent 650 MB of it in nine minutes before rationing. The same burst follows every owner
    //    restart, and a day's first start after midnight. The tapes now pace from when the count began — the later of local
    //    midnight and this day's first reading / the owner's reset (firstSampleMs9389, saved with the day) — so the allowance
    //    grows at the budget's even rate (4 GB / 24 h, about 167 MB an hour, after the 150 MB start) from the moment counting
    //    began. The 4 GB target, the 3 GB streams stop, the 6 GB ceiling and the priority order are unchanged.
    private fun tapePace9389(nowMs: Long): Long = minOf(pace9369(windowFraction9404(dayFraction(nowMs), if (firstSampleMs9389 > 0L) nowMs - firstSampleMs9389 else 0L)), DAY_BUDGET_BYTES_9369, STREAMS_STOP_BYTES_9390)

    /** Pure (V5.0.9404): the share of the day the tapes have earned — from local midnight or from when the count began, the smaller. */
    internal fun windowFraction9404(dayFraction: Double, sinceCountBeganMs: Long): Double =
        minOf(dayFraction.coerceIn(0.0, 1.0), sinceCountBeganMs.coerceAtLeast(0L) / 86_400_000.0)

    /** The pump.fun program tape: rationed against the day's pace less the rest of the day's reserve (V5.0.9389). */
    fun programTapeAllowed9370(nowMs: Long = System.currentTimeMillis()): Boolean {
        val next = programNext9370(programOn9370, usedToday9369(nowMs), tapePace9389(nowMs))
        if (next != programOn9370) { programOn9370 = next; programFlips9370.incrementAndGet() }
        if (!next) paceWouldHold9429.incrementAndGet()
        return PUMP_STREAM_ON_9429 || next   // V5.0.9429 — owner 11 Dec 15:04: the pump stream stays on; the pace is reported only
    }

    /** V5.0.9429 — owner, 11 Dec 15:04: "we need the pump stream on dude". */
    const val PUMP_STREAM_ON_9429 = true
    /** Pure: the day's spend allowed by [dayFraction] of the local day, with a 150 MB start. */
    fun pace9369(dayFraction: Double, budget: Long = DAY_BUDGET_BYTES_9369): Long =
        (150_000_000L + budget * dayFraction.coerceIn(0.0, 1.0)).toLong().coerceAtMost(budget)

    @Volatile private var day = -1L
    @Volatile private var lastRaw = -1L
    @Volatile private var used = 0L
    @Volatile private var lastSaveMs = 0L
    @Volatile private var loaded = false
    private val refused = java.util.concurrent.atomic.AtomicLong(0L)
    private val firehoseHeld = java.util.concurrent.atomic.AtomicLong(0L)

    private fun localDay(nowMs: Long): Long {
        val off = try { java.util.TimeZone.getDefault().getOffset(nowMs).toLong() } catch (_: Throwable) { 0L }
        return (nowMs + off) / 86_400_000L
    }
    private fun dayFraction(nowMs: Long): Double {
        val off = try { java.util.TimeZone.getDefault().getOffset(nowMs).toLong() } catch (_: Throwable) { 0L }
        return ((nowMs + off) % 86_400_000L) / 86_400_000.0
    }
    private fun raw(): Long = try {
        val uid = android.os.Process.myUid()
        val rx = android.net.TrafficStats.getUidRxBytes(uid); val tx = android.net.TrafficStats.getUidTxBytes(uid)
        if (rx < 0L || tx < 0L) -1L else rx + tx
    } catch (_: Throwable) { -1L }

    private fun prefs() = try { com.lifecyclebot.AATEApp.appContextOrNull()?.getSharedPreferences("data_budget_9369", 0) } catch (_: Throwable) { null }

    /** Pure: the day's bytes after a read of [raw] (the uid counter since boot; it restarts at 0 after a reboot). */
    internal fun advance9369(usedBefore: Long, lastRaw: Long, raw: Long): Long = when {
        raw < 0L -> usedBefore
        lastRaw < 0L -> usedBefore
        raw >= lastRaw -> usedBefore + (raw - lastRaw)
        else -> usedBefore + raw   // the phone restarted: its counter began again at 0
    }

    // ── V5.0.9429 §THE_PUMP_STREAM_STAYS_ON — owner, 11 Dec 15:04: "we need the pump stream on dude". The 14:40 report: the
    //    pump.fun program tape was off the whole session (curveTape8354 transport=NONE fallback=DATA_BUDGET_9369 bytesToday=0,
    //    dataBudget9369 programTape=OFF); launchEdge9275 read UNSEEN_EXPRESS=334 UNSEEN_MOONSHOT=41 UNSEEN_SHITCOIN=161, the
    //    runner hunter and the labeler saw only coins PumpPortal was asked for. The data budget no longer holds the program tape
    //    (programTapeAllowed9370 answers true; what the pace would have said is counted, paceWouldHold9429). The tape's own bytes
    //    (HeliusCurveTape8354.noteBytes8354, frame text; the socket is not compressed, wireDeflate=off) are counted per day and
    //    left out of the budget's count, so the tape never pushes the rest of the bot into the 3 GB streams stop or the 6 GB
    //    execution-only ceiling: the 4 GB pace, the bands and the priority order now apply to everything else. The tape is still
    //    bounded by its Helius credit governor (programAffordable8354 / highBytesPerMin8731). Measured cost of the tape on 10 Dec:
    //    175-780 MB an hour on top of the budget. ──
    private val tape9429 = java.util.concurrent.atomic.AtomicLong(0L)
    private val paceWouldHold9429 = java.util.concurrent.atomic.AtomicLong(0L)

    /** HeliusCurveTape8354: [bytes] of one program-tape frame arrived (counted apart from the budget). */
    fun noteProgramTape9429(bytes: Long, nowMs: Long = System.currentTimeMillis()) {
        if (bytes <= 0L) return
        tape9429.addAndGet(bytes)   // lock-free: a frame never waits on the phone's counter (the day's roll resets it)
    }

    /** Pure (V5.0.9429): the budget's count — the phone's count less the program tape's own bytes, never below 0. */
    internal fun budgetCount9429(phone: Long, tape: Long): Long = (phone - tape.coerceAtLeast(0L)).coerceAtLeast(0L)

    /** The budget's bytes today: everything the app moved except the pump.fun program tape (V5.0.9429). */
    @Synchronized private fun usedToday9369(nowMs: Long = System.currentTimeMillis()): Long = budgetCount9429(phoneToday9429(nowMs), tape9429.get())

    /** The app's bytes today (received + sent), as the phone counts them. */
    @Synchronized private fun phoneToday9429(nowMs: Long = System.currentTimeMillis()): Long {
        val d = localDay(nowMs)
        val r = raw()
        if (!loaded) {
            loaded = true
            prefs()?.let { p -> if (p.getLong("day", -1L) == d) { used = p.getLong("used", 0L); lastRaw = p.getLong("raw", -1L); tape9429.set(p.getLong("tape9429", 0L))
                offBytes9389 = p.getLong("offBytes9389", 0L); offMs9389 = p.getLong("offMs9389", 0L)
                firstSampleMs9389 = p.getLong("firstMs9389", 0L).takeIf { it in 1L..nowMs } ?: 0L } }
            if (lastRaw < 0L) lastRaw = r   // a first day starts at this read; a saved day continues (a reboot is read by advance9369)
            day = d
        }
        if (d != day) { day = d; used = 0L; lastRaw = r; offBytes9389 = 0L; offMs9389 = 0L; lastSampleUsed9389 = -1L; firstSampleMs9389 = nowMs; tape9429.set(0L) }
        used = advance9369(used, lastRaw, r)
        if (r >= 0L) lastRaw = r
        // V5.0.9389 — the tape-off rate: bytes between two reads while the program tape was off (gaps over 5 min not counted)
        if (firstSampleMs9389 == 0L) firstSampleMs9389 = nowMs
        if (!programOn9370 && lastSampleUsed9389 in 0L..used && nowMs - lastSampleMs9389 in 1L..300_000L) {
            offBytes9389 += used - lastSampleUsed9389; offMs9389 += nowMs - lastSampleMs9389
        }
        lastSampleMs9389 = nowMs; lastSampleUsed9389 = used
        if (nowMs - lastSaveMs > 60_000L) {
            lastSaveMs = nowMs
            try { prefs()?.edit()?.putLong("day", d)?.putLong("used", used)?.putLong("raw", lastRaw)?.putLong("tape9429", tape9429.get())
                ?.putLong("offBytes9389", offBytes9389)?.putLong("offMs9389", offMs9389)?.putLong("firstMs9389", firstSampleMs9389)?.apply() } catch (_: Throwable) {}
        }
        return used
    }

    // ── V5.0.9392 §AN_OWNER_RESTART_BEGINS_THE_DAY'S_COUNT_AGAIN — owner, 11 Dec 00:05: "a stop and bot restart should reset the
    //    meter". The owner's Stop (the Stop button, an operator stop or a halt reset — BotService.stopBot's operatorStop7928) is
    //    remembered across a process death; the next Start sets the day's count to 0 (the bands, the tape pace and the 9389
    //    reserve measure from there) and begins the report's meters (NetBytes9368, WireSockets9391) again. A restart the
    //    owner did not ask for (a crash, the stall sentinel, an install, Android's restart) does not reset it. ──
    @Volatile private var ownerStopped9392 = false
    private val ownerResets9392 = java.util.concurrent.atomic.AtomicLong(0L)
    @Volatile private var lastReset9392 = 0L

    /** BotService.stopBot: the owner stopped the bot. */
    fun noteOwnerStop9392() {
        ownerStopped9392 = true
        try { prefs()?.edit()?.putBoolean("ownerStopped9392", true)?.apply() } catch (_: Throwable) {}
    }

    /** BotService.startBot: after the owner's Stop, the day's count and the report's meters begin again. */
    fun ownerRestart9392(nowMs: Long = System.currentTimeMillis()) {
        val p = prefs()
        if (!ownerStopped9392 && p?.getBoolean("ownerStopped9392", false) != true) return
        ownerStopped9392 = false
        synchronized(this) {
            phoneToday9429(nowMs)   // loads the saved day first
            used = 0L; lastRaw = raw(); offBytes9389 = 0L; offMs9389 = 0L; lastSampleUsed9389 = -1L; firstSampleMs9389 = nowMs; tape9429.set(0L)
            programOn9370 = true; lastSaveMs = 0L
        }
        try { p?.edit()?.putBoolean("ownerStopped9392", false)?.putLong("day", localDay(nowMs))?.putLong("used", 0L)?.putLong("raw", lastRaw)?.putLong("tape9429", 0L)
            ?.putLong("offBytes9389", 0L)?.putLong("offMs9389", 0L)?.putLong("firstMs9389", nowMs)?.apply() } catch (_: Throwable) {}
        try { NetBytes9368.reset9392() } catch (_: Throwable) {}
        try { WireSockets9391.reset9392() } catch (_: Throwable) {}
        ownerResets9392.incrementAndGet(); lastReset9392 = nowMs
    }

    /** The watched-wallet firehose: never (owner, 10 Dec 18:22). V5.0.9370: the program tape is rationed ([programTapeAllowed9370]). */
    fun firehoseAllowed9369(): Boolean { firehoseHeld.incrementAndGet(); return false }

    /** The per-mint full-transaction tape: only under three quarters of the day's pace (V5.0.9370: it yields before the program tape). */
    fun perMintTapeAllowed9369(nowMs: Long = System.currentTimeMillis()): Boolean = usedToday9369(nowMs) < tapePace9389(nowMs) * 3 / 4   // V5.0.9389

    /** V5.0.9370 — the day is over its pace: Helius enrichment reads wait. */
    private fun overPace9370(nowMs: Long): Boolean = usedToday9369(nowMs) > pace9369(dayFraction(nowMs))

    /** Same pacing and stream boundaries as Gate for the launch feed's untagged Helius getTransaction.
     * Avoid charging MARKET_SWEEP for a known local refusal. Gate still checks the actual request. */
    internal fun launchHeld9496(used: Long, pace: Long): Boolean =
        used > pace || used >= STREAMS_STOP_BYTES_9390 || used >= TRADING_CEILING_BYTES_9390

    internal fun launchHeld9496(nowMs: Long): Boolean =
        launchHeld9496(usedToday9369(nowMs), pace9369(dayFraction(nowMs)))


    /** Pure: is a request Helius enrichment (history, parsed transactions, DAS) — the first HTTP to wait when over pace? */
    internal fun enrichment9370(host: String, path: String, methods: List<String>): Boolean {
        val h = host.lowercase()
        if (!h.contains("helius")) return false
        return try { com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.tierFor(h, path, methods) == com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.Tier.ENRICHMENT } catch (_: Throwable) { false }
    }

    /** The day is spent: only execution goes out. V5.0.9390: at the trading ceiling (6 GB), no longer at the 4 GB pace target. */
    fun spent9369(nowMs: Long = System.currentTimeMillis()): Boolean = usedToday9369(nowMs) >= TRADING_CEILING_BYTES_9390

    /** Pure: is a request to [host][path] with JSON-RPC [methods] execution (always allowed)? */
    internal fun execution9369(host: String, path: String, methods: List<String>): Boolean {
        val h = host.lowercase()
        if (SenderRoute9477.matches(h, path)) return true
        if (h.contains("jup.ag") || h.contains("jupiter") || h.contains("jito") || h.contains("sender.helius-rpc.com")) return true
        if (h.contains("pumpportal.fun") && path.startsWith("/api/trade")) return true
        return methods.isNotEmpty() && try {
            com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.tierFor(h, path, methods) == com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.Tier.EXECUTION
        } catch (_: Throwable) { false }
    }

    // ── V5.0.9425 §THE_BUDGET_WAIT_IS_OURS — the 14:40 report (5.0.9424): helius sr=70% 5xx=20, last_err {"error":"DATA_BUDGET_9369"};
    //    fullHolders9410{asked=79 http503=75 mintUnread=75 resolved=3}; holderRead9401{asked=1179 resolved=21 supply=561 largest=251};
    //    the buy door waited HOLDER_DISTRIBUTION_PENDING 1,217 times. This gate's 599 carried no synthetic mark, so HealthAwareHttp,
    //    HeliusCreatorHistory and KeylessRpc8359 recorded the app's own enrichment wait as Helius failing: the "helius" label locked
    //    out, and every Helius rung of the buy door's holder reads (supply, largest accounts, owners, the full list) was skipped or
    //    answered with a synthetic 503. The wait now carries the same mark as the circuit's and GeckoHostBudget8382's refusals, and a
    //    request tagged [DoorRead9425] is a trading read that goes out until the day is spent. ──
    /** OkHttp request tag: this read answers the buy door now (a trading read, never enrichment). */
    object DoorRead9425
    private val doorReadsLet9425 = java.util.concurrent.atomic.AtomicLong(0L)

    // ── V5.0.9597 §TRADING_READS_OUTLAST_THE_CAP — owner, 17 Dec (13:22 "bit is doing 0 trading"; 14:57 "its doing absolutely
    //    fucking nothing"; asked how to fix it, chose "Keep trading past cap"). The 13:22 (5.0.9595) and 14:57 (5.0.9596)
    //    reports: dataBudget9369[today=15216MB / 15755MB budget=10000MB band9390=EXECUTION_ONLY refusedHttp=55835 / 67850]. Past
    //    the cap every price, pool and safety read was answered locally, so rugcheckCalls9074{5XX=17}, pumpFunLp9032 rpcFailed
    //    52 of 52, both keyless RPCs http599 only, supply resolved 0 of 1,112, and each coin at the buy check was refused
    //    PRETRADE_HARD_BLOCK_FREEZE_AUTHORITY_UNVERIFIED_7238: 20 -> admitted 0 -> ticket 0, from mid-morning to local midnight.
    //    superseded: R50's "from 10 GB execution only". Past the cap the streams still stay shut (spent9369 is unchanged for
    //    HeliusWebSocket) and background research still waits ([background9597]); the trading reads of the 7.5 GB band
    //    (prices, pools, quotes, chain reads, safety) go on. The 10 GB figure, the bands below it and the tape rule are
    //    unchanged. Cost: the reads that go on are counted (pastCapReads9597) and still add to the day's count. ──
    private val pastCapLet9597 = java.util.concurrent.atomic.AtomicLong(0L)
    internal const val LONG_HISTORY_ROWS_9597 = 200
    private val LIMIT_RE_9597 = Regex("\"limit\"\\s*:\\s*(\\d+)")

    /** Pure: past the cap, is this request background research that waits for the next local day (not a trading read)? */
    internal fun background9597(host: String, path: String, methods: List<String>, body: String): Boolean {
        val h = host.lowercase()
        if (enrichment9370(h, path, methods)) return true                       // Helius history / parsed transactions / DAS
        if (h.endsWith("turso.io") || h == "t.me" || h.endsWith(".t.me") || h.contains("telegram")) return true   // collective store, social scrape
        if (h.contains("geckoterminal") || h.contains("coindesk") || h.contains("cointelegraph") || h.contains("decrypt.co")) return true   // candle history, news
        // a long signature-history page (the birth walk's 1,000 rows, ~60 KB); the 200-row short page (9513) still goes
        if ("getSignaturesForAddress" in methods) {
            val limit = LIMIT_RE_9597.find(body)?.groupValues?.get(1)?.toIntOrNull() ?: 1000
            if (limit > LONG_HISTORY_ROWS_9597) return true
        }
        return false
    }

    /** Application interceptor: once the day's budget is spent, a background call is answered locally (599), never sent (V5.0.9597: trading reads go on). */
    object Gate : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val req = chain.request()
            val now = System.currentTimeMillis()
            val spent = spent9369(now)
            val held9390 = streamsHeld9390(now)   // V5.0.9390 — from 3 GB Helius enrichment waits as it does over pace
            if (!spent && !(req.url.host.contains("helius", true) && (overPace9370(now) || held9390))) return chain.proceed(req)
            val body = try {
                val b = req.body
                if (b == null || b.contentLength() !in 1L..65_536L) "" else okio.Buffer().also { b.writeTo(it) }.readUtf8()
            } catch (_: Throwable) { "" }
            val methods = if (body.isEmpty()) emptyList() else HeliusCreditMeterInterceptor7881.methodsIn(body)
            if (execution9369(req.url.host, req.url.encodedPath, methods)) return chain.proceed(req)
            // V5.0.9425 — the buy door's own holder proof (FullHolderRead9410) is a trading read, not enrichment: it goes out until the day is spent
            if (!spent && doorRead9425(req)) { doorReadsLet9425.incrementAndGet(); return chain.proceed(req) }
            if (!spent && !enrichment9370(req.url.host, req.url.encodedPath, methods)) return chain.proceed(req)   // over pace / past 3 GB: only enrichment waits
            // V5.0.9597 — past the cap a trading read (or the buy door's own read) still goes out; background research waits
            if (spent && (doorRead9425(req) || !background9597(req.url.host, req.url.encodedPath, methods, body))) { pastCapLet9597.incrementAndGet(); return chain.proceed(req) }
            if (spent) refused.incrementAndGet() else enrichmentRefused9370.incrementAndGet()
            return refusal9425(req)
        }
    }

    /** Pure: is [req] tagged as the buy door's own read ([DoorRead9425])? */
    internal fun doorRead9425(req: okhttp3.Request): Boolean = req.tag(DoorRead9425::class.java) != null

    /** Pure: this gate's local answer — a 599 marked as the app's own refusal, so no caller records it as the provider failing. */
    internal fun refusal9425(req: okhttp3.Request): Response =
        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(599).message("DATA_BUDGET_9369")
            .header(HostCircuitInterceptor.SYNTHETIC_HEADER_6969, "1")   // V5.0.9425 — our own wait, never the provider's failure
            .body("{\"error\":\"DATA_BUDGET_9369\"}".toResponseBody("application/json".toMediaType())).build()

    /**
     * Pure (V5.0.9598): the report's own sentence once the day's data cap is passed; null under it. The 13:22 and 14:57
     * reports of 17 Dec named "RugCheck is not answering (5XX=17)" for a stall that was this cap answering 55,835 and
     * 67,850 reads locally: the cause has to be the first thing the fix queue says.
     */
    internal fun capFix9598(usedBytes: Long, refusedReads: Long, pastCapReads: Long, ownerResets: Long): String? {
        if (usedBytes < TRADING_CEILING_BYTES_9390) return null
        return "Daily data cap passed (today ${usedBytes / 1_000_000} MB of ${DAY_BUDGET_BYTES_9369 / 1_000_000} MB): streams are shut and " +
            "background research waits until local midnight; $refusedReads read(s) were answered locally as 599 DATA_BUDGET_9369 and " +
            "$pastCapReads trading read(s) were sent past the cap. A provider shown as 5XX or 599 beside this line is this cap, not the provider. " +
            "Owner resets today: $ownerResets -> Stop then Start resets the day's count (DataBudget9369.ownerRestart9392)"
    }
    fun capFix9598(nowMs: Long = System.currentTimeMillis()): String? =
        capFix9598(usedToday9369(nowMs), refused.get(), pastCapLet9597.get(), ownerResets9392.get().toLong())

    fun statusLine9369(nowMs: Long = System.currentTimeMillis()): String {
        val u = usedToday9369(nowMs); val p = pace9369(dayFraction(nowMs))
        return "dataBudget9369[today=${u / 1_000_000}MB pace=${p / 1_000_000}MB budget=${DAY_BUDGET_BYTES_9369 / 1_000_000}MB " +
            "tapePace9389=${tapePace9389(nowMs) / 1_000_000}MB offTapeRate9389=${if (offMs9389 >= OFF_RATE_MIN_MS_9389) "${offBytes9389 * 3_600_000L / offMs9389 / 1_000_000}MB/h" else "unmeasured"} " +
            "${try { GradStream9447.statusLine() } catch (_: Throwable) { "gradStream9447[-]" }} programTape=ON(owner9429) paceSays=${if (programOn9370) "ON" else "OFF"} paceWouldHold9429=${paceWouldHold9429.get()} tape9429=${tape9429.get() / 1_000_000}MB phone=${phoneToday9429(nowMs) / 1_000_000}MB flips=${programFlips9370.get()} perMintTape=${if (u < tapePace9389(nowMs) * 3 / 4) "ON" else "OFF"} " +
            "ownerResets9392=${ownerResets9392.get()}${if (lastReset9392 > 0L) "@${(System.currentTimeMillis() - lastReset9392) / 60_000}minAgo" else ""} " +
            "band9390=${listOf("ALL", "TRADING_READS_AND_EXECUTION", "TRADING_READS_PAST_CAP_9597")[band9390(u)]} pastCapReads9597=${pastCapLet9597.get()} streamsStop=${STREAMS_STOP_BYTES_9390 / 1_000_000}MB ceiling=${TRADING_CEILING_BYTES_9390 / 1_000_000}MB " +
            "spent=${u >= TRADING_CEILING_BYTES_9390} refusedHttp=${refused.get()} enrichmentWaited=${enrichmentRefused9370.get()} doorReads9425=${doorReadsLet9425.get()} walletStreamHeld=${firehoseHeld.get()} " +
            "rule=network usage only. Local day allowance ${DAY_BUDGET_BYTES_9369 / 1_000_000} MB excluding the program tape. " +
            "Trading reads and execution from ${STREAMS_STOP_BYTES_9390 / 1_000_000} MB. " +
            "From ${TRADING_CEILING_BYTES_9390 / 1_000_000} MB streams stay shut and background research waits; trading reads and execution go on (9597). Program tape remains on.]"
    }
}
