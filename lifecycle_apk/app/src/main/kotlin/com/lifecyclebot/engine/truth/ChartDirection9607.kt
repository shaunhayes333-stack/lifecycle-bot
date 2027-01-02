package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9607 §EVERY_LANE_BUYS_A_GREEN_CHART_FIRST, rewritten in V5.0.9609 — owner, 18 Dec 00:38: "I cant keep buying highs
 * dude", "all lanes should be trying to buy into a green chart as a priority!"; 02:34, on the 9607 build: "its blocking
 * everything"; 02:35: "it pulls the full token history when it draws the data per mint. theres no excuse".
 *
 * What the lanes did before 9607, from his 17 and 18 Dec reports, buy by buy:
 *   below the coin's previous bar (falling): 7JmUG1 -21.4 %, jHT5o1 -15.1 %, 63hc4n -3.7 %, 4nudep -8.9 %, ALTSZN
 *     -9.6 %, EQ4DWJ -1.5 %, 85cQsF -3.5 %. No winner in either report was bought below its previous bar.
 *   flat at its own high after the run: 62d38G (2 min after its peak, tape flat) -10.6 %, HfMbPy (96 s after) -0.8 %.
 *   the winners were bought rising: DCzzug +43.3 %, APKu58 +25.8 %, 8i51XN +13.7 %, 7Z1rLv +11.2 %, 3HKKrX +6.8 %,
 *     DUeoVq +5.0 %.
 *
 * What 9607 got wrong, from his 02:33 report on it (630 s up, no buy):
 *   it read the bot's own polled candles since first sight (TokenState.history), not the coin's trade history, so a new
 *     coin had "no chart": 3,236 of 11,033 reads waited NO_CHART_YET. CT1ZRn was refused with 32 prints on its tape
 *     (x7.08 at 15 s, x12.0 at 30 s; the report lists it +3159 %); 4kFXFn (+116.6 % since), CdsnnU (+96.6 %).
 *   a polled mark that had not moved read "60s=+0.0%", so a coin rising between polls read not green at its own high:
 *     8hc8um (+156.1 % since), Ownix81 (refused at 22 s old, the report lists it +1418 %).
 *   two polled marks made a RED read that then stood: Cq7vDL (RED 60s=-22.2 %, +64.5 % since).
 *   the wait stopped armed launch fires (STOPPED:CHART_NOT_GREEN_9607_NO_CHART_YET=95, STALLED_AT_HIGH=9), which the
 *     launch door (R20, the owner's 5 Dec rule) passes on its own record, and the authorizer's second read refused 24
 *     buys the admission had already taken (TRADE_AUTH_REFUSAL_7857|...STALLED_AT_HIGH).
 *   his word was "as a priority"; it only refused, and it never put a green coin ahead of another.
 *   It also refused coins that then fell (71MLU8 -42.1 %, H3wbaX -62.9 %, 6w6F53 -88.7 %): the read is kept, on real data.
 *
 * The read (one definition, every lane). Prices come from the coin's own trade history: the lanes' tape
 * (TradeTape8100), which the live streams write and HeliusCurveTape8354.hydrate9257 fills with the coin's whole
 * witnessed history (the 48 h launch-hour record) when a lane first looks. The current price is the newest print; a
 * window's reference is the newest print at or before its start, and a coin younger than the window uses its first
 * print (at least [TAPE_MIN_SPAN_MS_9609] old), so a coin seconds old has a chart. Only when the tape has fewer than two
 * prints of the coin, or its newest print is older than [TAPE_FRESH_MS_9609], are the polled candles read instead.
 *   GREEN  up [MOVE_PCT_9607] % or more against the price [SHORT_MS_9607] ago and not below the price [LONG_MS_9607] ago
 *   RED    down [MOVE_PCT_9607] % or more against both
 *   MIXED  anything else
 *   UNREAD no reference price
 * V5.0.9762 — the owner removed the gate: the waits described below are read and recorded, and only the launch probation
 *   ([bindingWait9762]) still holds a live buy.
 * What the read does:
 *   priority  the bot's pass puts coins whose tape reads GREEN ahead of the other watched coins (BotService
 *             selectOrderedMintsForCycle, up to half the pass), and CORE takes a GREEN coin no specialist qualified on (R178).
 *   wait      a LIVE buy waits ([REASON_9607]) only on a REAL read: from the tape, [REAL_MIN_PRINTS_9609]+ prints, the
 *             newest within [TAPE_FRESH_MS_9609]. It waits while that read is RED, and while the coin is at
 *             [HIGH_SHARE_9607]+ of its own high (CoinLife9603) without being GREEN, unless its chart cleared in the last
 *             [CLEAR_HOLD_MS_9609] (the admission took it on that read; the authorizer's second look seconds later is
 *             the same decision). A missing chart never makes a buy wait on DIRECTION (since 9735 it waits for buyers).
 *             V5.0.9705 — owner, 23 Dec 22:26, asked whether a live buy should also wait on a red or stalled chart read from
 *             polled prices or two trades: "dumb if we didnt". BOND (RED -13.2 %, polled 8) -2.0 %, Hatchroom (+0.0 % at its
 *             high, polled 8) -13.6 %, ELON (polled 7) -4.3 %, SON (polled 5) -5.1 % and Monkey (two trades) -23.2 % were
 *             bought past the wait that way. Such a read counts once the coin is proven over an hour old ([steady9705]): all
 *             five were 19 hours or older. The coins 9607 wrongly held (Ownix81 at 22 s, Cq7vDL on two marks, CT1ZRn) were
 *             launches, whose thin early reads still never make a buy wait.
 * The wait binds for a lane's own buy and a model pick (LaneAuthority8577, PaperMirror8757, PerTokenRank9144). An armed
 * launch fire and a launch door pass are not stopped by it (LaneAuthority8577.FIRE_ADVISORY_9025, LaunchEdge9275): R20
 * is unchanged for a coin stalled at its high; since V5.0.9742 its buyers and sellers ([waveWait9735]) bind there too. Not a learned door; it changes with a backtest and the owner's word (LOCKED RULE R177). Paper is not
 * held. Every wait is kept by coin, by reason, with the first and the latest read, so the report grades it coin by coin.
 */
object ChartDirection9607 {
    const val REASON_9607 = "CHART_NOT_GREEN_9607"
    const val RED_REASON_9607 = "CHART_NOT_GREEN_9607_RED"
    const val HIGH_REASON_9607 = "CHART_NOT_GREEN_9607_STALLED_AT_HIGH"

    // ── V5.0.9735 §NOT_HIGH_NOT_FLAT_NOT_DYING — owner, 26 Dec 00:31: "I want you to change any rule costing money", "you built
    //    it to buy high flat or dying coins". The wait above needs a good chart that reads badly, so a coin with no trades, or
    //    whose buyers had left, was bought. Of his 344 closed live buys of 15 to 25 Dec, read on each coin's own bars before the
    //    buy, 280 were one of the three below: 71 won, -0.418 SOL (-0.086 to the 21st, -0.331 after). The other 64 lost too
    //    (22 won, -0.136), so this stops losses and is not a profit rule. It also stops winners: 84CcPq +379 %, HtZLTV +118 %.
    const val NO_BUYERS_REASON_9735 = "CHART_NOT_GREEN_9607_NO_BUYERS_9735"
    const val SELLERS_REASON_9735 = "CHART_NOT_GREEN_9607_SELLERS_AHEAD_9735"
    const val TOP_REASON_9735 = "CHART_NOT_GREEN_9607_AT_TOP_NO_PULLBACK_9735"
    private const val MIN_BUYS_9735 = 3
    private const val TOP_SHARE_9735 = 0.95
    private const val PULLBACK_9735 = 0.10
    const val LAUNCH_FLOW_MS_9735 = 60_000L
    const val OLDER_FLOW_MS_9735 = 600_000L
    private const val WAVE_MS_9735 = 3_900_000L

    /** What the coin's own trades say about its wave now: buys and SOL each way in the flow window, and its place under its high. */
    data class Wave9735(val buys: Int, val buySol: Double, val sellSol: Double, val share: Double, val pulledBack: Double,
                        val freshSelling: Boolean = false,
                        /** V5.0.9853 (R311): the coin's own whole-tape buying and selling, and how long its tape runs (read at its high). */
                        val lifeBuySol: Double = Double.NaN, val lifeSellSol: Double = Double.NaN, val lifeSpanMs: Long = 0L,
                        val flowMs: Long = 0L, val observedSol9878: Boolean = buySol > 0.0 || sellSol > 0.0,
                        /** V5.0.9910 (R936): the coin's own signed wallets carry it at its high ([topSupport9910]). */
                        val supported9910: Boolean = false,
                        /** V5.0.9928 (R936): the largest single buy print in the flow window (one buy is one wallet). */
                        val maxBuySol9928: Double = 0.0)
    internal const val TURN_WAIT_9750 = "${SELLERS_REASON_9735}_FRESH_TURN_9750"
    private const val FLOW_BAR_MS = 15_000L
    private const val FRESH_TRADE_MS = 3_000L

    /**
     * Pure: the wave of the tape [q] (its deciding venue) at [nowMs], its flow counted over [flowMs]. V5.0.9737 — one walk
     * back from the newest print, nothing copied: 9735 built up to 800 print objects on every admission. The tape is in time
     * order, so the walk ends with the flow window unless the coin has buyers ahead and may be at its top; only then is its
     * place under its high (first print of the high, lowest after it) read, and otherwise that is unread (NaN).
     */
    internal fun waveOf9735(q: TradeTape8100.TapeBuf9652, nowMs: Long, flowMs: Long, lifeShare: Double, flowOnly: Boolean = false): Wave9735 {
        val venueId = TradeTape8100.venueIdLocked9652(q, false, nowMs, observedByCutoff = true)
        val underLifeHigh = lifeShare.isFinite() && lifeShare <= TOP_SHARE_9735
        var buys = 0; var buySol = 0.0; var sellSol = 0.0
        var high = 0.0; var low = Double.NaN; var last = Double.NaN; var least = Double.MAX_VALUE
        // One rolling young-bar interval inside the existing pass. Count and capital must agree
        // with a falling executed price. A single seller, a quote or a stale move is insufficient.
        var recentBuys = 0; var recentSells = 0
        var bought = 0.0; var sold = 0.0
        var maxBuy = 0.0
        var firstPx = 0.0; var newestPx = 0.0
        var firstAt = 0L; var newestAt = 0L
        var inFlow = true
        var i = q.size - 1
        while (i >= 0) {
            val at = q.atMsAt(i)
            val age = nowMs - at
            if (inFlow && age > flowMs) {
                inFlow = false
                if (flowOnly || buys < MIN_BUYS_9735 || buySol <= sellSol || underLifeHigh) {
                    high = 0.0
                    break
                }
            }
            if (age > WAVE_MS_9735) break
            val px = q.priceSolAt(i)
            val pid = q.poolIdAt(i)
            if (age >= 0L && q.recvMsAt(i) <= nowMs && px.isFinite() && px > 0.0 && (venueId == 0 || pid == 0 || pid == venueId)) {
                if (last.isNaN()) last = px
                if (px < least) least = px
                if (px >= high) { high = px; low = least }
                if (inFlow && !q.isPriceOnlyAt(i)) {
                    val sol = q.solAt(i)
                    if (sol.isFinite() && sol > 0.0) {
                        val isBuy = q.isBuyAt(i)
                        if (isBuy) { buys++; buySol += sol; if (sol > maxBuy) maxBuy = sol } else sellSol += sol
                        if (age <= FLOW_BAR_MS && at > 0L && !q.isInferredAt(i)) {
                            if (newestAt == 0L) { newestPx = px; newestAt = at }
                            firstPx = px; firstAt = at
                            if (isBuy) { recentBuys++; bought += sol } else { recentSells++; sold += sol }
                        }
                    }
                }
            }
            i--
        }
        val selling = recentSells >= 3 && recentSells > recentBuys && sold > bought && sold.isFinite() &&
            newestAt - firstAt >= TAPE_MIN_SPAN_MS_9609 && nowMs - newestAt in 0L..FRESH_TRADE_MS &&
            newestPx <= firstPx * (1.0 - MOVE_PCT_9607 / 100.0)
        // V5.0.9853 (R311): at its own high the coin's whole tape is read once more for its own pace and balance
        var lifeBuy = Double.NaN; var lifeSell = Double.NaN; var lifeSpan = 0L
        if (!flowOnly && lifeShare.isFinite() && lifeShare >= TOP_SHARE_9735) {
            lifeBuy = 0.0; lifeSell = 0.0
            var oldest = 0L
            for (k in 0 until q.size) {
                if (q.isPriceOnlyAt(k)) continue
                val at = q.atMsAt(k)
                if (at <= 0L || at > nowMs || q.recvMsAt(k) > nowMs) continue
                val pid = q.poolIdAt(k)
                if (venueId != 0 && pid != 0 && pid != venueId) continue
                val sol = q.solAt(k)
                if (!sol.isFinite() || sol <= 0.0) continue
                if (oldest == 0L || at < oldest) oldest = at
                if (q.isBuyAt(k)) lifeBuy += sol else lifeSell += sol
            }
            lifeSpan = if (oldest > 0L) nowMs - oldest else 0L
        }
        return if (high > 0.0) Wave9735(buys, buySol, sellSol, last / high, 1.0 - low / high, selling, lifeBuy, lifeSell, lifeSpan, flowMs,
                maxBuySol9928 = maxBuy)
            else Wave9735(buys, buySol, sellSol, Double.NaN, Double.NaN, selling, lifeBuy, lifeSell, lifeSpan, flowMs, maxBuySol9928 = maxBuy)
    }

    /**
     * Pure: why a LIVE buy waits on the coin's wave, or null. Dying or flat: under [MIN_BUYS_9735] buys in the window, or no
     * more SOL bought than sold. High: within 5 % of its high without having pulled back 10 % from it. [lifeShare] is the
     * share of the coin's whole-life high ([CoinLife9603]); a coin well under that is not at its top whatever the tape holds.
     */
    fun waveWait9735(w: Wave9735, lifeShare: Double): String? = demandWait(w) ?: when {
        w.share > TOP_SHARE_9735 && w.pulledBack < PULLBACK_9735 && !(lifeShare.isFinite() && lifeShare <= TOP_SHARE_9735) &&
            !w.supported9910 -> TOP_REASON_9735
        thinAtTop9852(w, lifeShare) -> THIN_AT_TOP_REASON_9852
        else -> null
    }

    /**
     * V5.0.9852 §AT_ITS_HIGH_BUYERS_MEAN_REAL_SOL (R311, amends R265 / R276) — the exits worker's coin-by-coin read (29 Dec):
     * SPEED (5ikSNV8p) was bought in paper at +64 s at x26.5 of its first print, at its own high; the x26 was the creator's own
     * 85 SOL buy in the first second, and the wave at the buy held a few buys of 0.29 SOL in all with none sold, which passed
     * "buyers arriving". It went sideways (58.6 SOL sold against 31.6 bought from 2 to 5 min) and a 130 SOL sell at 18 min took
     * 77 %: -78.3 %. UMBERFINCH (DcKSdNAJ) was bought at 9 min 40 s within 13 % of its x4.70 high, after its run, 51.4 SOL bought
     * against 37.6 sold in its 5 to 10 min bucket, and sold at -25.2 %.
     * V5.0.9853 — owner (relayed 29 Dec): lines move with each coin, no fixed numbers (5.0.9852 had 3 SOL and 1.5x). At
     * [TOP_SHARE_9735] of its own whole-life high, the current wave must buy at least at the coin's OWN pace (its whole tape's
     * SOL bought, scaled to the wave's length; all of it when the tape is younger than the wave) and with a buyer share of the
     * wave's SOL at least the coin's OWN whole-tape buyer share. A small coin and a big coin are each held to their own flow.
     * SPEED at +64 s: its own pace is ~80 SOL a minute (the creator's 85 SOL), the wave bought 0.29: it waits. Below its high
     * nothing changes (613w3AVZ, a dip 11 % under its high, stays bought). With no tape read, this decides nothing.
     */
    const val THIN_AT_TOP_REASON_9852 = "CHART_NOT_GREEN_9607_THIN_BUYERS_AT_TOP_9852"

    /** Pure (R311): at its own high, is the current wave's buying under the coin's own pace or its own buyer balance? */
    internal fun thinAtTop9852(w: Wave9735, lifeShare: Double): Boolean {
        if (!(lifeShare.isFinite() && lifeShare >= TOP_SHARE_9735)) return false
        val life = w.lifeBuySol + w.lifeSellSol
        if (!w.lifeBuySol.isFinite() || !w.lifeSellSol.isFinite() || !(life > 0.0) || w.lifeSpanMs <= 0L || w.flowMs <= 0L) return false
        val pace = w.lifeBuySol * minOf(1.0, w.flowMs.toDouble() / w.lifeSpanMs.toDouble())
        val wave = w.buySol + w.sellSol
        if (!w.buySol.isFinite() || !(wave > 0.0)) return true
        // The short wave and lifetime totals are summed in opposite directions.
        // Treat only round-off equality as equal; don't invent thin demand from a last-bit difference.
        fun below(a: Double, b: Double) = a < b - 1e-12 * maxOf(1.0, kotlin.math.abs(a), kotlin.math.abs(b))
        return below(w.buySol, pace) || below(w.buySol / wave, w.lifeBuySol / life)
    }

    // R227 is common to admission and each live route. A ticket, a reserve price,
    // or another lane's last diagnostic cannot certify demand when the order is built.
    internal fun demandWait(w: Wave9735?): String? = when {
        w == null || w.buys < MIN_BUYS_9735 -> NO_BUYERS_REASON_9735
        !w.buySol.isFinite() || !w.sellSol.isFinite() || w.buySol <= w.sellSol -> SELLERS_REASON_9735
        else -> null
    }

    // Keep the original 60s/10m demand test intact. A fresh reversal is a separate,
    // retryable condition shared by live admission, the wake and the last unsigned read.
    internal fun liveDemandWait(w: Wave9735): String? {
        // The longer window's advisory seller label cannot hide an executed reversal.
        val demand = demandWait(w)
        return if (w.freshSelling && demand != NO_BUYERS_REASON_9735) TURN_WAIT_9750 else demand
    }

    /** The route can cross the first-wave deadline or turn red even if the polled price never changed.
     * Reuse the admission definitions on a single locked tape. A stalled launch keeps its R20 treatment.
     * This is a read only. It cannot refresh a previous clearance or start a new clock. */
    internal fun signingWait9750(q: TradeTape8100.TapeBuf9652, nowMs: Long, older: Boolean,
                                 launch: Boolean, lifeShare: Double, clearedAgo: Long,
                                 completeLaunchHistory: Boolean = true,
                                 ownBuyers: (Wave9735) -> Wave9735 = { it }): String? {
        val window = if (older) OLDER_FLOW_MS_9735 else LAUNCH_FLOW_MS_9735
        val wave = ownBuyers(waveOf9735(q, nowMs, window, lifeShare))   // V5.0.9827 — the same wallet and boost reads as admission
        val demand = liveDemandWait(wave)
        // A seller-led dip can pass on a rising chart. Read the direction before
        // returning the advisory seller label or the RED branch is unreachable.
        if (demand != null && demand != SELLERS_REASON_9735) return demand
        val marks = TradeTape8100.chartMarksOf9609(q, nowMs, SHORT_MS_9607, SHORT_MAX_AGE_MS_9607,
            LONG_MS_9607, LONG_MAX_AGE_MS_9607, TAPE_MIN_SPAN_MS_9609)
        val direction = tapeRead9609(marks, nowMs)?.let { wait9607(it, lifeShare, clearedAgo) }
        if (direction == RED_REASON_9607) return direction
        if (demand != null) return demand
        bindingFlowWait(direction, waveWait9735(wave, lifeShare))?.let { return it }
        val run = if (launch) runOf9744(q, nowMs) else return null
        // A full latest-trade page does not prove the opener was absent.
        // Same R9769 rule at admission and signing; current demand and run timing still bind.
        val early = if (completeLaunchHistory) earlyWait9751(run) else null
        return early ?: runWait9744(run.fromMoney9751(), nowMs)
    }

    /**
     * V5.0.9845 (R304): read only, no counters. The coin's own run now: its buyers arriving in its current wave (R276's
     * demand read, wallet-capped and boost-free) with no fresh selling turn, and not stalled at the top of its own wave.
     */
    internal fun runNow9840(ts: TokenState, nowMs: Long): Boolean = runNowOf9942(ts.mint, nowMs, olderFlow(ts, nowMs))

    /** V5.0.9942 (R937): the same read from the coin's own tape alone, for a coin that has no TokenState (off the watchlist). */
    internal fun runNowOf9942(mint: String, nowMs: Long, older: Boolean): Boolean {
        val share = try { CoinLife9603.position9603(mint, nowMs).share } catch (_: Throwable) { Double.NaN }
        val w = waveOfCoin9735(mint, nowMs, older, share)
        if (w === absentTape || w === failedTape) return false
        return liveDemandWait(w) == null && waveWait9735(w, share) == null
    }

    internal fun ownDemandNow9882(ts: TokenState, nowMs: Long): Boolean {
        val share = try { CoinLife9603.position9603(ts.mint, nowMs).share } catch (_: Throwable) { Double.NaN }
        val w = waveOfCoin9735(ts.mint, nowMs, olderFlow(ts, nowMs), share)
        return w !== absentTape && w !== failedTape && liveDemandWait(w) == null
    }

    internal fun demandBeforeSigning(ts: TokenState, nowMs: Long): String? {
        val older = olderFlow(ts, nowMs)
        val launch = launchHour9744(ts, nowMs)
        val share = try { CoinLife9603.position9603(ts.mint, nowMs).share } catch (_: Throwable) { Double.NaN }
        val clearedAgo = cleared[ts.mint]?.let { nowMs - it } ?: -1L
        var wait: String? = NO_BUYERS_REASON_9735
        // V5.0.9891 (R930) — the admission's own read of this coin, if fresh: it saw the tape's silence or its unheard move.
        val admitted9891 = notes[ts.mint]?.takeIf { nowMs - it.atMs in 0L..SIGN_NOTE_MS_9891 }
        var seen9884 = admitted9891?.observed9884 == true
        var reclaim9891 = false
        // R954: a coin with no wave on the tape at the send has no buy in it.
        var bought9952 = false
        try {
            TradeTape8100.onTape9737(ts.mint) {
                val wv = ownBuyers9826(waveOf9735(it, nowMs, if (older) OLDER_FLOW_MS_9735 else LAUNCH_FLOW_MS_9735, share), ts.mint, nowMs)
                seen9884 = seen9884 || wv.observedSol9878
                reclaim9891 = reclaims9816(wv)
                bought9952 = waveBought9952(wv)
                wait = signingWait9750(it, nowMs, older, launch, share, clearedAgo,
                    completeLaunchHistory = !partHistory9769.containsKey(ts.mint)) { w ->
                    ownBuyers9826(w, ts.mint, nowMs)
                }
            }
        } catch (_: Throwable) {}
        signedReading9762.getOrPut(wait ?: "NONE") { AtomicLong(0L) }.incrementAndGet()
        val early = try { earlyOf9751(ts, nowMs) } catch (_: Throwable) { null }
        // V5.0.9884 — the same rule as the approval: a wave read binds only when the coin's own trades were seen.
        // V5.0.10001 (R414) — the same read-first hold at the send: unread trades are fetched before the coin is bought.
        val hold10001 = !seen9884 && wait?.startsWith(NO_BUYERS_REASON_9735) == true && holdUnread10001(ts.mint, nowMs)
        val bound = early ?: extensionNow10019(ts, nowMs) ?: executionWait9884(wait, share, seen9884, reclaim9891, bought9952, hold10001)
        // A pullback admitted on its recent buyers keeps that answer at the send only while the same flow still holds.
        val exemptAt = exempted10019[ts.mint]
        val sent = if (bound != null && exemptAt != null && nowMs - exemptAt in 0L..FLOW_FRESH_MS_10019 &&
            exempts10019(ts.mint, "FIRST_PULLBACK", bound, nowMs)) null else bound
        return sent.also { noteAtTop9805(it) }
    }

    // ── V5.0.9744 §A_COIN_IS_BOUGHT_IN_ITS_FIRST_WAVE_OR_AFTER_ITS_RUN_HAS_RESET — owner, 26 Dec 23:46: "it still doesn't
    //    identify the right time to buy a token", "most tokens it does buy its buying in the wrong wave this is a code and
    //    logic issue". The wave read above ([waveWait9735]) asks only whether buyers are ahead in the last minute and whether
    //    the coin sits at its top. It does not ask WHICH wave: a coin whose buyers arrived two minutes ago and one whose run is
    //    ten minutes old read the same. The phone's own saved 10-second tape (runner_hunter_tape_9384, 20 Dec: 1,333 pump.fun
    //    launches, 225 with enough bars, every read this wait lets through, filled at the next trade, 5.5 % cost, 15 % stop,
    //    35 % trail past +50 %):
    //      within 30 s of the coin's third buy (its first wave)   n105 / 89 coins  +29.7 %, +12.7 % without the best three
    //      later, the run reset                                   n131 / 37 coins   +5.8 %,  +2.6 %, 43 % won
    //      later, still the same run                              n230 / 62 coins   -9.4 %, -12.2 %, 15 % won
    //    The last row is negative in both halves of the coins (-5.1 % / -14.9 %) and at a 60 s window and 7 % / 15 % swings
    //    (-7.5 % to -12.1 %). Inside it: a new high after a higher low -16.6 % (5 % won), a higher-low reclaim -13.7 %, a bounce
    //    under a lower low -18.5 %. "Reset" is read on the coin's own 10-second closes: its swings of [SWING_9744] or more;
    //    the run has reset when no swing high has completed yet (the coin is still on its first leg) or its last completed
    //    swing high is under the one before (the run ended and came down). Everything else after the first wave is the same
    //    run, bought late. It binds LIVE, on a pump.fun coin whose birth is known and under an hour old (what the tape covers);
    //    an older coin, a coin of unknown birth and paper are unchanged. No fixed score, size, stop or lane rule moves. ──
    const val SAME_RUN_REASON_9744 = "CHART_NOT_GREEN_9607_SAME_RUN_LATE_9744"
    internal const val FIRST_WAVE_MS_9744 = 30_000L
    internal const val SWING_9744 = 0.10
    internal const val RUN_BAR_MS_9744 = 10_000L
    private const val LAUNCH_HOUR_MS_9744 = 3_600_000L

    /** The coin's run on its own tape: when its third buy printed (0 = not yet), its completed swing highs, and whether the last is under the one before. */
    data class Run9744(val thirdBuyAtMs: Long, val swingHighs: Int, val highsFalling: Boolean) {
        val reset: Boolean get() = swingHighs == 0 || highsFalling
        /** V5.0.9751 — net SOL traded in after the opener's seconds (NaN: the tape's start is gone), and when it first reached [OUTSIDE_SOL_9751]. */
        var outsideSol9751 = Double.NaN; internal set
        var moneyAtMs9751 = 0L; internal set
        /** A coin held for its money has its first wave when the money comes, not at the third dust buy it was held through. */
        internal fun fromMoney9751(): Run9744 = if (moneyAtMs9751 <= thirdBuyAtMs || thirdBuyAtMs <= 0L) this else copy(thirdBuyAtMs = moneyAtMs9751)
    }

    // ── V5.0.9751 §AN_EARLY_LAUNCH_IS_WATCHED_UNTIL_REAL_MONEY_COMES — owner, 27 Dec: "just probate early launches until they
    //    show a quality trigger". In its first seconds a launch's chart is its opener's own buy. The trigger is the coin's own
    //    tape: [OUTSIDE_SOL_9751] SOL more bought than sold after the opener's first [OPENER_MS_9751] ms. Until then a pump.fun
    //    coin of known birth under an hour old is not bought LIVE; it waits in probation (EarlyProbation9751). ──
    const val EARLY_REASON_9751 = "CHART_NOT_GREEN_9607_EARLY_PROBATION_9751"
    internal const val OUTSIDE_SOL_9751 = 2.0
    internal const val OPENER_MS_9751 = 3_000L
    internal const val BUYOUT_X_9754 = 3.0

    /** Pure: is this launch still waiting for money that is not its opener's? An unknown sum is not a wait. */
    internal fun earlyWait9751(r: Run9744?): String? =
        if (r != null && r.outsideSol9751 < OUTSIDE_SOL_9751) EARLY_REASON_9751 else null

    private fun runOfCoin9751(mint: String, nowMs: Long): Run9744? =
        try { TradeTape8100.onTape9737(mint) { runOf9744(it, nowMs) } } catch (_: Throwable) { null }

    /** Why a LIVE launch stays in probation, or null: it is older, of unknown birth, has no tape, or its money came. */
    internal fun earlyOf9751(ts: TokenState, nowMs: Long): String? =
        if (launchHour9744(ts, nowMs) && !partHistory9769.containsKey(ts.mint)) earlyWait9751(runOfCoin9751(ts.mint, nowMs)) else null

    /**
     * V5.0.9769 — [mint]'s tape starts with one full page of its newest trades: its first ones, and so its opener and its early money,
     * are not on it. As with a tape whose start was dropped (9751), an unknown sum is not a wait.
     */
    private val partHistory9769 = ConcurrentHashMap<String, Long>()
    internal fun unseen9769(mint: String, nowMs: Long): Boolean = runOfCoin9751(mint, nowMs) == null
    internal fun notePartHistory9769(mint: String, wasUnseen: Boolean, rows: Int, pageLimit: Int, nowMs: Long): Boolean {
        if (!wasUnseen || rows < pageLimit) return false
        if (partHistory9769.size >= CAP_9607) partHistory9769.clear()
        partHistory9769[mint] = nowMs
        return true
    }

    /** Releases an already parked coin only when its own tape witnesses the net demand trigger. */
    internal fun hasOutsideMoney9751(run: Run9744?): Boolean {
        val netSol = run?.outsideSol9751 ?: return false
        return netSol.isFinite() && netSol >= OUTSIDE_SOL_9751
    }

    internal fun moneyCame9751(mint: String, nowMs: Long): Boolean =
        hasOutsideMoney9751(runOfCoin9751(mint, nowMs))

    /** Pure: swings of [swing] or more over a price path fed in time order (a zigzag); only the last two completed highs are kept. */
    internal class Swings9744(private val swing: Double = SWING_9744, private val originMs: Long = 0L) {
        private var dir = 0; private var lo = Double.NaN; private var hi = Double.NaN; private var ext = Double.NaN
        var highs = 0; private set
        private var lastHigh = Double.NaN; private var prevHigh = Double.NaN
        val highsFalling: Boolean get() = highs >= 2 && lastHigh < prevHigh
        private fun high(p: Double) { prevHigh = lastHigh; lastHigh = p; highs++ }
        fun add(p: Double) {
            if (!p.isFinite() || p <= 0.0) return
            if (lo.isNaN()) { lo = p; hi = p; ext = p; return }
            when (dir) {
                0 -> {
                    if (p < lo) lo = p
                    if (p > hi) hi = p
                    if (p >= lo * (1.0 + swing)) { dir = 1; ext = p } else if (p <= hi * (1.0 - swing)) { high(hi); dir = -1; ext = p }
                }
                1 -> if (p > ext) ext = p else if (p <= ext * (1.0 - swing)) { high(ext); dir = -1; ext = p }
                else -> if (p < ext) ext = p else if (p >= ext * (1.0 + swing)) { dir = 1; ext = p }
            }
        }

        // Carry the open bucket across a ring eviction. Only the copy used for
        // the current read may finish it, as the next print can change its close.
        private var buys = 0
        private var third = 0L
        private var bucket = Long.MIN_VALUE
        private var close = Double.NaN
        private var firstTrade = 0L
        private var outside = 0.0
        private var moneyAt = 0L
        fun snapshot(): Swings9744 = Swings9744(swing, originMs).also {
            it.dir = dir; it.lo = lo; it.hi = hi; it.ext = ext
            it.highs = highs; it.lastHigh = lastHigh; it.prevHigh = prevHigh
            it.buys = buys; it.third = third; it.bucket = bucket; it.close = close
            it.firstTrade = firstTrade; it.outside = outside; it.moneyAt = moneyAt
        }

        fun observe(q: TradeTape8100.TapeBuf9652, i: Int) {
            val at = q.atMsAt(i)
            val px = q.priceSolAt(i)
            if (at <= 0L || !px.isFinite() || px <= 0.0) return
            val sol = if (q.isPriceOnlyAt(i)) 0.0 else q.solAt(i)
            if (sol.isFinite() && sol > 0.0) {
                val buy = q.isBuyAt(i)
                if (third == 0L && buy && ++buys == MIN_BUYS_9735) third = at
                if (firstTrade == 0L) firstTrade = at
                // V5.0.9754 — one wallet buying the curve out (the price left more than [BUYOUT_X_9754]x higher by one trade) is not
                // buyers arriving: its SOL opens no launch. A sale always counts.
                val buyout = buy && px > close * BUYOUT_X_9754
                if (at - firstTrade >= OPENER_MS_9751 && !buyout) {
                    outside += if (buy) sol else -sol
                    if (moneyAt == 0L && outside >= OUTSIDE_SOL_9751) moneyAt = at
                }
            }
            // The 9384 calibration bars close on mint age (RunnerHunter9230.onPrint9230).
            // UTC boundaries can split a single bar or bury a real peak in the next bar.
            val b = (at - originMs) / RUN_BAR_MS_9744
            if (b != bucket) {
                if (!close.isNaN()) add(close)
                bucket = b
            }
            close = px
        }

        fun finish(): Run9744 {
            if (!close.isNaN()) add(close)
            return Run9744(third, highs, highsFalling).also { it.outsideSol9751 = outside; it.moneyAtMs9751 = moneyAt }
        }
    }

    /**
     * A full tape is not a new launch. Fold discarded prints into at most four
     * named venue states, plus an unnamed-only seed for venues seen later.
     * No trade objects or price series are retained. A backfill crossing the
     * cut, an unknown pool after named history or a missing venue at capacity
     * falls back to the retained tape rather than guessing a new refusal.
     */
    internal class RunPrefix(originMs: Long = 0L) {
        private val unnamed = Swings9744(originMs = originMs)
        private val ids = IntArray(4)
        private val states = arrayOfNulls<Swings9744>(ids.size)
        private var count = 0
        private var first = 0L
        private var last = 0L
        private var received = 0L
        private var namedTrade = false
        private var ordered = true

        fun evict(q: TradeTape8100.TapeBuf9652) {
            if (!ordered) return
            val at = q.atMsAt(0)
            if (at <= 0L || at < last) { ordered = false; return }
            if (first == 0L) first = at
            last = at
            received = maxOf(received, q.recvMsAt(0))
            if (at - first > LAUNCH_HOUR_MS_9744) { ordered = false; return }
            val pid = q.poolIdAt(0)
            if (pid == 0) {
                unnamed.observe(q, 0)
                for (i in 0 until count) states[i]?.observe(q, 0)
                return
            }
            if (!q.isPriceOnlyAt(0)) namedTrade = true
            var i = 0
            while (i < count && ids[i] != pid) i++
            if (i == ids.size) return
            if (i == count) {
                ids[i] = pid
                states[i] = unnamed.snapshot()
                count++
            }
            states[i]?.observe(q, 0)
        }

        fun resume(q: TradeTape8100.TapeBuf9652, venue: Int, nowMs: Long): Swings9744? {
            if (!ordered || q.size == 0 || nowMs < last || nowMs < received ||
                q.firstAtMs() < last || nowMs - first > LAUNCH_HOUR_MS_9744) return null
            if (venue == 0 && count != 0) return null
            // A price-only pool cannot replace an earlier named trade as venue evidence.
            if (namedTrade && TradeTape8100.venueIdLocked9652(q, true, nowMs, observedByCutoff = true) != venue) return null
            for (i in 0 until count) if (ids[i] == venue) return states[i]?.snapshot()
            return if (count < ids.size) unnamed.snapshot() else null
        }
    }

    /** Pure: replay the retained prints over an independent copy of their venue's evicted prefix. */
    internal fun runOf9744(q: TradeTape8100.TapeBuf9652, nowMs: Long): Run9744 {
        val venueId = TradeTape8100.venueIdLocked9652(q, false, nowMs, observedByCutoff = true)
        val resumed = q.runPrefix?.resume(q, venueId, nowMs)
        val z = resumed ?: Swings9744(originMs = q.runOriginMs())
        for (i in 0 until q.size) {
            if (q.atMsAt(i) > nowMs) break
            if (q.recvMsAt(i) > nowMs) continue
            val pid = q.poolIdAt(i)
            if (venueId == 0 || pid == 0 || pid == venueId) z.observe(q, i)
        }
        val r = z.finish()
        // V5.0.9751 — a tape whose first trades are gone and cannot be resumed does not know its opener: no sum, no wait.
        if (q.runPrefix != null && resumed == null) { r.outsideSol9751 = Double.NaN; r.moneyAtMs9751 = 0L }
        return r
    }

    /** Pure: why a LIVE buy of a launch-hour coin waits on its run, or null: past its first wave and its run has not reset. */
    fun runWait9744(r: Run9744, nowMs: Long): String? =
        if (r.thirdBuyAtMs > 0L && nowMs - r.thirdBuyAtMs >= FIRST_WAVE_MS_9744 && !r.reset) SAME_RUN_REASON_9744 else null

    /** Is [ts] a pump.fun coin whose birth is known and under an hour ago (the coins the 9744 tape covers)? Unknown is no. */
    internal fun launchHour9744(ts: TokenState, nowMs: Long): Boolean = try {
        com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(ts.mint) &&
            CanonicalTokenBirthTime7440.launchAgeMs7767(ts, nowMs)?.let { it in 0L..LAUNCH_HOUR_MS_9744 } == true
    } catch (_: Throwable) { false }

    /** V5.0.9764 — the same launch hour for a coin intake parked in probation, which has no [TokenState] yet. Unknown is no. */
    internal fun launchHourOf9764(mint: String, nowMs: Long): Boolean = try {
        com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint) &&
            CanonicalTokenBirthTime7440.resolve(mint, nowMs)?.let { nowMs - it.birthMs in 0L..LAUNCH_HOUR_MS_9744 } == true
    } catch (_: Throwable) { false }

    private val sameRunWaits9744 = AtomicLong(0L)
    private val firstWavePasses9744 = AtomicLong(0L)
    private val resetPasses9744 = AtomicLong(0L)

    // R177 carries a stalled direction, never a standing R227 waiver for fresh flow or a new top.
    // V5.0.9742 — a launch door and an armed fire pass STALLED_AT_HIGH (R20), so that answer must not stand in front of "nobody is
    // buying" or "sellers are ahead", which nothing passes (R227). Gemini (DkTQGi, 26 Dec, two buys in its life) was bought that way.
    internal fun recheck9735(direction: String?, waveWait: String?): String? =
        if (direction == HIGH_REASON_9607 && (waveWait == NO_BUYERS_REASON_9735 || waveWait == SELLERS_REASON_9735 ||
                waveWait == THIN_AT_TOP_REASON_9852)) waveWait   // V5.0.9952 (R954): a stall does not hide its thin wave
        else if (direction == HIGH_REASON_9607 && (waveWait == SAME_RUN_REASON_9744 || waveWait == TURN_WAIT_9750)) waveWait
        else direction ?: waveWait

    // A stalled launch can pass the top check under R20, so that check must
    // not short-circuit the independent late-run test. recheck9735 retains
    // STALLED_AT_HIGH itself unless a binding reason takes priority.
    internal fun bindingFlowWait(direction: String?, wait: String?): String? =
        if (direction == HIGH_REASON_9607 && wait == TOP_REASON_9735) null else wait

    /** Pure: is the wave read? Not for a RED coin: nothing passes RED, so its wave cannot change the answer (9737). */
    internal fun readsWave9742(direction: String?): Boolean = direction == null || direction == HIGH_REASON_9607 ||
        direction == RED_REASON_9607   // V5.0.9816 (R276) — a falling coin passes when its own buyers reclaim, so its wave is read

    // Keep the same conservative wait while distinguishing an unavailable tape
    // from a successful observation with fewer than three qualifying buys.
    /** V5.0.9757 — a buy waits only because no trade of the coin was ever read: ask for them (DataOrchestrator). Never blocks. */
    @Volatile internal var askTrades9757: ((String) -> Unit)? = null

    /** V5.0.9769 — the same for a coin at its live buy or qualified and short only of its trades; true when a reader has it in hand. */
    @Volatile internal var askBuying9769: ((String) -> Boolean)? = null
    internal const val SEE_LAUNCH_MS_9769 = 2_000L
    private const val SEEN_GAP_MS_9769 = 60_000L
    private val signingSeen9769 = ConcurrentHashMap<String, Long>()
    private val launchesSeen9769 = AtomicLong(0L); private val launchesUnseen9769 = AtomicLong(0L)

    /** Pure: waits for [seen] up to [maxMs] on [clock]; true once it holds. A reader that has nothing in hand is not waited for. */
    internal fun awaitSeen9769(inHand: Boolean, maxMs: Long, clock: () -> Long, pause: (Long) -> Unit, seen: () -> Boolean): Boolean {
        if (seen()) return true
        if (!inHand) return false
        val from = clock()
        while (clock() - from in 0L until maxMs) { pause(50L); if (seen()) return true }
        return false
    }

    /**
     * V5.0.9769 §A_LAUNCH_IS_SEEN_BEFORE_IT_IS_SIGNED — the owner's probation (9751) asks whether anyone but the opener has bought. For a
     * launch with no trade on file it had no answer and let the buy through: "it cant buy blind". The coin's own trades are read here,
     * just before signing, for at most [SEE_LAUNCH_MS_9769]; the probation then answers on them. Unread after that, the buy goes on as
     * before. A launch already seen, an older coin and a coin looked at within a minute wait for nothing. True when it waited.
     */
    internal fun seeLaunch9769(ts: TokenState, nowMs: Long): Boolean {
        val ask = askBuying9769 ?: return false
        if (!launchHour9744(ts, nowMs) || runOfCoin9751(ts.mint, nowMs) != null) return false
        if (signingSeen9769.size >= CAP_9607) signingSeen9769.clear()
        val last = signingSeen9769[ts.mint]
        if (last != null && nowMs - last in 0L until SEEN_GAP_MS_9769) return false
        signingSeen9769[ts.mint] = nowMs
        val saw = try {
            awaitSeen9769(ask(ts.mint), SEE_LAUNCH_MS_9769, { System.nanoTime() / 1_000_000L }, { Thread.sleep(it) }) {
                runOfCoin9751(ts.mint, System.currentTimeMillis()) != null
            }
        } catch (e: InterruptedException) { Thread.currentThread().interrupt(); false } catch (_: Exception) { false }
        (if (saw) launchesSeen9769 else launchesUnseen9769).incrementAndGet()
        return true
    }

    // ── V5.0.9771 §A_COIN_HARDLY_ANYONE_TRADES_IS_NOT_SIGNED (R243) — owner: "it cant buy blind". Coins past their launch hour were
    //    bought with none of their trades read; their own minutes before the buy (docs/DATA_MAP.md, 5.0.9771) show many had traded in
    //    two to five of the last ten. The coin's own trades are read just before signing, for at most [SEE_LAUNCH_MS_9769]. Read, and
    //    traded in fewer than [TRADED_MINUTES_9771] of its last ten minutes, it waits for buyers (ChartTurn9727) with every gate standing.
    //    Not read, it goes on as before. One coin's own read, never a group's. ──
    const val QUIET_REASON_9771 = NO_BUYERS_REASON_9735 + "_HARDLY_TRADED_9771"
    internal const val TRADED_MINUTES_9771 = 6
    internal const val TRADED_WINDOW_MS_9771 = 600_000L
    /** One page of the coin's own trades: the minutes it traded in the window (-1: the page cannot say), and when it was read. */
    internal data class Traded9771(val minutes: Int, val atMs: Long)
    private val traded9771 = ConcurrentHashMap<String, Traded9771>()
    private val quietReads9771 = AtomicLong(0L); private val quietUnread9771 = AtomicLong(0L); private val quietWaits9771 = AtomicLong(0L)

    /**
     * Pure: in how many different minutes of the window before [nowMs] did [tradesAtMs] fall? -1 (unknown) when rows came and none is a
     * trade, when a [full] page does not reach back over the window, or when nothing older than the window is on it: a coin just born.
     */
    internal fun tradedMinutes9771(rows: Int, tradesAtMs: List<Long>, full: Boolean, nowMs: Long): Int {
        if (rows <= 0) return 0
        val from = nowMs - TRADED_WINDOW_MS_9771
        if (tradesAtMs.none { it in 1L until from }) return -1
        return tradesAtMs.asSequence().filter { it in from..nowMs }.map { it / 60_000L }.distinct().count().let { if (full && it == 0) -1 else it }
    }

    internal fun noteTraded9771(mint: String, rows: Int, tradesAtMs: List<Long>, full: Boolean, nowMs: Long) {
        if (traded9771.size >= CAP_9607) traded9771.clear()
        traded9771[mint] = Traded9771(tradedMinutes9771(rows, tradesAtMs, full, nowMs), nowMs)
    }

    private fun tapeTraded9771(mint: String, nowMs: Long): Boolean =
        TradeTape8100.tradesAcrossMinutes9727(mint, nowMs, TRADED_WINDOW_MS_9771, TRADED_MINUTES_9771)

    /** Reads the trades of a coin past its first ten minutes (V5.0.9788, R252) whose own tape does not show it trading. True when it waited for them. */
    internal fun seeQuiet9771(ts: TokenState, nowMs: Long): Boolean {
        val ask = askBuying9769 ?: return false
        if (firstTenMinutes9788(ts, nowMs) || tapeTraded9771(ts.mint, nowMs)) return false
        val read = traded9771[ts.mint]
        if (read != null && nowMs - read.atMs in 0L until SEEN_GAP_MS_9769) return false
        if (signingSeen9769.size >= CAP_9607) signingSeen9769.clear()
        val last = signingSeen9769[ts.mint]
        if (last != null && nowMs - last in 0L until SEEN_GAP_MS_9769) return false
        signingSeen9769[ts.mint] = nowMs
        val saw = try {
            awaitSeen9769(ask(ts.mint), SEE_LAUNCH_MS_9769, { System.nanoTime() / 1_000_000L }, { Thread.sleep(it) }) {
                (traded9771[ts.mint]?.atMs ?: 0L) >= nowMs || tapeTraded9771(ts.mint, System.currentTimeMillis())
            }
        } catch (e: InterruptedException) { Thread.currentThread().interrupt(); false } catch (_: Exception) { false }
        (if (saw) quietReads9771 else quietUnread9771).incrementAndGet()
        return true
    }

    /** Why a LIVE coin past its first ten minutes waits (V5.0.9788, R252), or null: not read in the last minute, trading, or a page that cannot say. */
    internal fun quietOf9771(ts: TokenState, nowMs: Long): String? {
        // V5.0.9805 (R243 amended) — the refusal holds until the coin's own trades change: a newer read, or its tape trading.
        //    It lapsed after a minute: E9TE8T was refused at 22:43:38 on 4 trades and no buyers and signed 81 s later on the
        //    same facts (-7.1 % open).
        if (!quietHolds9805(traded9771[ts.mint], nowMs, firstTenMinutes9788(ts, nowMs), tapeTraded9771(ts.mint, nowMs))) return null
        quietWaits9771.incrementAndGet()
        return QUIET_REASON_9771
    }

    /** Pure (V5.0.9805, R243): does a quiet read hold a LIVE buy? Until a newer read says it trades, or its own tape does. */
    internal fun quietHolds9805(read: Traded9771?, nowMs: Long, firstTenMinutes: Boolean, tapeTrading: Boolean): Boolean =
        read != null && read.atMs <= nowMs && read.minutes in 0 until TRADED_MINUTES_9771 && !firstTenMinutes && !tapeTrading

    /**
     * V5.0.9788 §A_QUIET_LAUNCH_IS_NOT_SIGNED_EITHER (R252, amends R243) — owner, 28 Dec 2026: "smaller losses bigger wins"; "change
     * what ever locked rules no longer make sense. back tested changes". R243 skipped a pump.fun coin's whole first hour. The
     * owner's 28 Dec reports (16:02 and 16:20, rows by coin) show the live buys made 10 to 60 minutes after a coin's first print
     * on a tape with almost no trades: BxhRFAin (6 prints in its life, bought at 18 min) -11.1 %, CLuLCwPt (16, 11 min) -4.3 %,
     * C1qyL1Q6 (11, 13 min) -8.2 %, rushTurR (32, 29 min) -14.4 %, 4cvzoThg (41, 30 min) -10.4 %, 2q68mqEb (no buy in the 10 min
     * before, 37 min) -12.4 %. From ten minutes old a launch has the same ten-minute window as an older coin, so the same read
     * and line apply; under ten minutes it stays the launch probation's (EarlyProbation9751), where the young winners were.
     */
    internal const val QUIET_FROM_AGE_MS_9788 = TRADED_WINDOW_MS_9771

    /** Pure: is a coin of launch age [ageMs] still inside the first minutes this read leaves to the probation? Unknown age is not. */
    internal fun firstTenMinutesOf9788(ageMs: Long?): Boolean = ageMs != null && ageMs in 0L until QUIET_FROM_AGE_MS_9788

    private fun firstTenMinutes9788(ts: TokenState, nowMs: Long): Boolean = try {
        launchHour9744(ts, nowMs) && firstTenMinutesOf9788(CanonicalTokenBirthTime7440.launchAgeMs7767(ts, nowMs))
    } catch (_: Throwable) { false }

    internal fun seenLine9771(): String = "seenBeforeBuy{launchRead9769=${launchesSeen9769.get()} launchUnread9769=${launchesUnseen9769.get()} " +
        "olderRead9771=${quietReads9771.get()} olderUnread9771=${quietUnread9771.get()} hardlyTradedWaits9771=${quietWaits9771.get()}}"

    /**
     * Pure (V5.0.9760): the coin's polled price moved in the last minute while its own tape has nothing that recent ([tapeRead9609]
     * gave no read, so the polled one stands). Somebody traded it and it was not heard: HRgXGX +10.6 % in 60 s, 37 times "no buyers".
     */
    internal fun unheardMove9760(read: Read9607): Boolean = read.source == MARKS_SOURCE_9609 && read.state != State9607.UNREAD &&
        kotlin.math.abs(read.shortPct) >= MOVE_PCT_9607

    // Price-only, stale or other-venue tape supplies no execution sample for this gate.
    // Zero distinct wallets with observed SOL is still observed flow, not missing data.
    internal fun missingWave9878(w: Wave9735?): Boolean =
        w != null && !w.observedSol9878 && w.buys == 0 && w.buySol == 0.0 && w.sellSol == 0.0

    private val absentTape = Wave9735(0, 0.0, 0.0, Double.NaN, Double.NaN)
    private val failedTape = absentTape.copy()
    private fun waveOfCoin9735(mint: String, nowMs: Long, older: Boolean, lifeShare: Double): Wave9735 =
        ownBuyers9826((try { TradeTape8100.onTape9737(mint) { waveOf9735(it, nowMs, if (older) OLDER_FLOW_MS_9735 else LAUNCH_FLOW_MS_9735, lifeShare) } }
        catch (_: Throwable) { failedTape }) ?: absentTape, mint, nowMs)

    /**
     * V5.0.9827 §BUYERS_ARE_WALLETS (R284, part of R276) — cheat sheet #8 (relayed 29 Dec 02:09): one-sided buy flow counts only
     * with many distinct wallets still buying. The wave counted buy PRINTS: three buys from one wallet read as buyers arriving.
     * BuyerFlow8666 holds the coin's signed prints by wallet; when it has a print from the last minute, the wave's buyers are
     * at most its distinct buyers of that minute, so one or two wallets pumping read as no buyers and the buy waits. With no
     * signed print in the minute the wave is read as before. The graduation boost (R278) is applied after, at admission and
     * at signing alike (signing did not read it before).
     */
    internal const val OWN_BUYERS_FRESH_MS_9826 = 60_000L
    internal fun walletCapped9826(w: Wave9735, distinctBuyers60s: Int?, lastPrintAtMs: Long?, nowMs: Long): Wave9735 {
        if (w === absentTape || w === failedTape || distinctBuyers60s == null || lastPrintAtMs == null) return w
        if (nowMs - lastPrintAtMs !in 0L..OWN_BUYERS_FRESH_MS_9826 || distinctBuyers60s >= w.buys) return w
        return w.copy(buys = distinctBuyers60s.coerceAtLeast(0))
    }
    internal fun ownBuyers9826(w: Wave9735, mint: String, nowMs: Long): Wave9735 {
        val v = try { com.lifecyclebot.engine.market.BuyerFlow8666.read(mint, nowMs) } catch (_: Throwable) { null }
        val own = boostless9819(walletCapped9826(w, v?.distinctBuyers60s, v?.atMs, nowMs), mint, nowMs)
        if (own === absentTape || own === failedTape || v == null) return own
        val mcapSol = try {
            val usd = com.lifecyclebot.engine.BotService.status.tokens[mint]?.lastMcap ?: 0.0
            val sol = PriceShapeBars8287.solUsd8287(nowMs)
            if (usd > 0.0 && sol > 0.0) usd / sol else Double.NaN
        } catch (_: Throwable) { Double.NaN }
        // V5.0.9930: the same minute by wallet, the creator's own buys left out
        val spread = try {
            if (own.flowMs > 0L) com.lifecyclebot.engine.market.BuyerFlow8666.spread9930(mint, nowMs, own.flowMs,
                LaunchFacts8840.creatorOf9930(mint)) else null
        } catch (_: Throwable) { null }
        val supported = topSupport9910(own, v.distinctBuyers60s, v.atMs, mcapSol, nowMs, spread)
        return if (supported == own.supported9910) own else own.copy(supported9910 = supported)
    }

    /*
     * V5.0.9910 §AT_ITS_HIGH_ITS_OWN_BUYERS_CARRY_IT (R936, amends R265 and R227's top) — owner, 31 Dec 06:00 Brisbane, on the
     * wait at a coin's own high: "1 is ok if the token supports it". mimbo (pAbky8, 5.0.9902) waited AT_TOP_NO_PULLBACK 118
     * times while its own buyers took it +740 %: a coin rising on its own buying never pulls back 10 %.
     * V5.0.9911 — "supports it" is the coin against itself, through its stage (owner: "you don't treat a 2k market cap fresh
     * launch like you treat a coin at 2 million"); 9910's one fraction of cap would need about 3,400 SOL net in a minute of a
     * $2,000,000 coin. Always: its signed wallets of the last minute (BuyerFlow8666, under a minute old) show three or more
     * distinct buyers, its wave keeps three buys after the wallet cap and the graduation boost, and more SOL is bought than sold.
     *  - A coin with a full window of its own tape before this one (9963: see TOP_PACE_X_9911): its wave buys at [TOP_PACE_X_9911] times or more its own
     *    earlier pace, with a buyer share no lower than its own earlier share. Report 31 Dec 05:12, runner chart buckets at a
     *    new high: FpC2Ng 30-60 s x2.19, 24.89 SOL bought / 2.55 sold against 2.08 bought before (12x, supported; then x4.53);
     *    Dittmann 15-30 s x1.70, 53.65 / 36.73 against 20.17 (2.7x, supported; then x3.05); FELON 30-60 s x2.41, 20.10 / 7.74
     *    against 25.39 (0.8x, waits; then x22.3, a miss); Hovericius 1-2 m x2.47, 24.61 / 26.45 (sellers ahead, waits).
     *  - A coin younger than one window (its first minute): no earlier pace exists, so its net SOL in is read against its own
     *    size, at least [TOP_NET_SHARE_9910] of its cap in SOL. mimbo: 16.4 of about 67 SOL (24 %), supported. SPEED (R311):
     *    0.29 SOL into a large cap, waits.
     * Unread wallets, cap or SOL price support nothing and the pullback test stands. R311, the fresh selling turn and the
     * stall still bind. 71yxWD and every protected record kept no wallet read and replay unchanged.
     */
    internal const val TOP_NET_SHARE_9910 = 0.10
    // V5.0.9963 (R936 amended) — owner 31 Dec on 5.0.9955: "its interpreting that data wrong". A coin carried up by its own
    //    buyers keeps buying at its own pace; it does not double it. Twice its earlier pace and no lower a buy share than
    //    before read a strong, steady run as unsupported: FELON (20.10 bought / 7.74 sold in 30 s against 25.39 / 8.73 before,
    //    0.8x its pace and a 72 % against 74 % buy share) waited and then ran x22.3; New_year (m53ZCH) waited AT_TOP_NO_PULLBACK
    //    50 times at +139.5 % in 60 s with 216 prints and ran +114 % past its first wait. Now its buying must not have faded
    //    under half its own earlier pace, and its buyers must hold their earlier share or outbuy its sellers two to one by SOL.
    //    Three or more net-buying wallets, no one wallet over half, more bought than sold, the thin-at-top read (R311), the
    //    fresh selling turn and the stall all still bind.
    internal const val TOP_PACE_X_9911 = 0.5
    internal const val TOP_BUY_SELL_X_9963 = 2.0
    internal const val ONE_BUY_SHARE_9928 = 0.5
    internal fun topSupport9910(w: Wave9735, distinctBuyers60s: Int, viewAtMs: Long, mcapSol: Double, nowMs: Long,
                                spread: com.lifecyclebot.engine.market.BuyerFlow8666.Spread9930? = null): Boolean {
        if (viewAtMs <= 0L || nowMs - viewAtMs !in 0L..OWN_BUYERS_FRESH_MS_9826) return false
        if (w.buys < MIN_BUYS_9735 || distinctBuyers60s < MIN_BUYS_9735) return false
        if (!w.buySol.isFinite() || !w.sellSol.isFinite() || w.flowMs <= 0L) return false
        // V5.0.9928 / 9930: one wallet is not the coin's buyers. With its signed wallets of the window (BuyerFlow8666), each
        // wallet's net SOL, the creator's buys left out: three or more net buyers, the largest one wallet no more than half
        // of their buying, and the support read without it. Without wallets, one buy print stands for one wallet.
        // (mimbo: the creator's 15.98 SOL at birth, then one wallet's 59.0 SOL at 31 s, 75.0 of its 87.07 SOL)
        val byWallet = spread != null && spread.wallets > 0 && nowMs - spread.atMs in 0L..OWN_BUYERS_FRESH_MS_9826
        val all = if (byWallet) spread!!.bought else w.buySol
        val sell = if (byWallet) spread!!.sold else w.sellSol
        val top = (if (byWallet) spread!!.top else w.maxBuySol9928).takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        if (byWallet && spread!!.wallets < MIN_BUYS_9735) return false
        if (top > ONE_BUY_SHARE_9928 * all) return false
        val buy = all - top
        if (buy <= sell) return false
        val priorMs = w.lifeSpanMs - w.flowMs
        if (priorMs >= w.flowMs && w.lifeBuySol.isFinite() && w.lifeSellSol.isFinite()) {
            val priorBuy = (w.lifeBuySol - w.buySol).coerceAtLeast(0.0)
            val priorSell = (w.lifeSellSol - w.sellSol).coerceAtLeast(0.0)
            val pace = buy / w.flowMs >= TOP_PACE_X_9911 * priorBuy / priorMs
            val share = priorBuy + priorSell <= 0.0 || buy / (buy + sell) >= priorBuy / (priorBuy + priorSell) ||
                buy >= TOP_BUY_SELL_X_9963 * sell
            return pace && share
        }
        return mcapSol.isFinite() && mcapSol > 0.0 && buy - sell >= TOP_NET_SHARE_9910 * mcapSol
    }

    /**
     * V5.0.9819 §BOOST_IS_NOT_BUYERS (R278, part of R276) — since 21 Jul 2026 pump.fun buys and burns into a graduated
     * coin's new PumpSwap pool for about 5 minutes (research E2: The Block, 29 Jul 2026; about 17.6 SOL on SOL pairs). Those
     * prints are the protocol, not buyers arriving, so for [BOOST_MS_9819] after this process first saw the coin graduate
     * its wave carries no buyers (its sellers stay). Mayhem coins get no boost and are read as they are. Downside: a coin
     * with real buyers in its first five pool minutes waits until the window ends.
     */
    internal const val BOOST_MS_9819 = 300_000L
    internal fun inBoost9819(graduatedAtMs: Long?, mayhem: Boolean, nowMs: Long): Boolean =
        !mayhem && graduatedAtMs != null && graduatedAtMs > 0L && nowMs - graduatedAtMs in 0L until BOOST_MS_9819
    internal fun boostless9819(w: Wave9735, mint: String, nowMs: Long): Wave9735 {
        if (w === absentTape || w === failedTape || w.buys == 0) return w
        val grad = try { com.lifecyclebot.network.PumpCurveKeys7269.graduatedAtMs8546(mint) } catch (_: Throwable) { null }
        val mayhem = try { com.lifecyclebot.network.MayhemMark9726.banned(mint) } catch (_: Throwable) { false }
        // V5.0.9861 (R402): the coin's own boost window from its chain events answers first; no record keeps R278's 5 minutes
        val chain = try { com.lifecyclebot.network.BoostEvents9857.running9857(mint, nowMs) } catch (_: Throwable) { null }
        return if (boostNow9857(chain, grad, mayhem, nowMs)) w.copy(buys = 0, buySol = 0.0) else w
    }

    /** Pure (V5.0.9861, R402): the chain's answer when it has one (Mayhem never boosts), else R278's fixed window. */
    internal fun boostNow9857(chain: Boolean?, graduatedAtMs: Long?, mayhem: Boolean, nowMs: Long): Boolean =
        if (chain != null) chain && !mayhem else inBoost9819(graduatedAtMs, mayhem, nowMs)

    const val SHORT_MS_9607 = 60_000L
    const val LONG_MS_9607 = 300_000L
    private const val SHORT_MAX_AGE_MS_9607 = 300_000L
    private const val LONG_MAX_AGE_MS_9607 = 1_800_000L
    const val MIN_SPAN_MS_9607 = 30_000L
    const val MOVE_PCT_9607 = 1.0
    const val HIGH_SHARE_9607 = 0.97
    const val TAPE_SOURCE_9609 = "TAPE"
    const val MARKS_SOURCE_9609 = "POLLED"
    const val TAPE_MIN_SPAN_MS_9609 = 3_000L
    const val TAPE_FRESH_MS_9609 = 60_000L
    const val REAL_MIN_PRINTS_9609 = 3
    const val CLEAR_HOLD_MS_9609 = 15_000L
    /** V5.0.9705 — a polled read of this many prices, or a fresh two-print tape, counts for a coin past its first hour. */
    private const val STEADY_MIN_MARKS_9705 = 5
    private const val FIRST_HOUR_MS_9705 = 3_600_000L
    private const val CAP_9607 = 4_096
    private const val NOTE_MAX_AGE_MS_9607 = 120_000L

    enum class State9607 { GREEN, MIXED, RED, UNREAD }

    /**
     * One read: the state, the 60 s and 5 min moves in %, how old the 60 s reference price is, how many prices the
     * source held, which source it was and how old its newest price is (-1 = not known). NaN = not read.
     */
    data class Read9607(val state: State9607, val shortPct: Double, val longPct: Double, val refAgeMs: Long, val marks: Int,
                        val source: String = MARKS_SOURCE_9609, val newestAgeMs: Long = -1L) {
        val green: Boolean get() = state == State9607.GREEN
        /** A read a buy may be made to wait on: the coin's own trade history, enough of it, and current. */
        val real: Boolean get() = source == TAPE_SOURCE_9609 && state != State9607.UNREAD && marks >= REAL_MIN_PRINTS_9609 &&
            newestAgeMs in 0L..TAPE_FRESH_MS_9609
        /** V5.0.9705 — a thinner read a buy may wait on once the coin is past its first hour. */
        val steady9705: Boolean get() = state != State9607.UNREAD && (if (source == TAPE_SOURCE_9609) newestAgeMs in 0L..TAPE_FRESH_MS_9609
            else marks >= STEADY_MIN_MARKS_9705)
        val compact: String get() = (if (state == State9607.UNREAD) "UNREAD" else
            "${state.name} 60s=${"%+.1f".format(java.util.Locale.US, shortPct)}% 5m=${"%+.1f".format(java.util.Locale.US, longPct)}%") +
            " ${source.lowercase()}=$marks"
    }
    private fun unread(marks: Int, source: String = MARKS_SOURCE_9609, newestAgeMs: Long = -1L) =
        Read9607(State9607.UNREAD, Double.NaN, Double.NaN, -1L, marks, source, newestAgeMs)

    /** Pure: the one definition of green, red and mixed, from the 60 s move [s] and the 5 min move [l] in %. */
    fun stateOf9609(s: Double, l: Double): State9607 = when {
        !s.isFinite() || !l.isFinite() -> State9607.UNREAD
        s >= MOVE_PCT_9607 && l >= 0.0 -> State9607.GREEN
        s <= -MOVE_PCT_9607 && l <= -MOVE_PCT_9607 -> State9607.RED
        else -> State9607.MIXED
    }

    /**
     * Pure: the chart read from the coin's own trade history ([m], TradeTape8100.chartMarks9609). Null when the tape
     * cannot give one (fewer than two prints, or its newest print is older than [TAPE_FRESH_MS_9609]): the caller reads
     * the polled candles. UNREAD when every print is younger than [TAPE_MIN_SPAN_MS_9609].
     */
    fun tapeRead9609(m: TradeTape8100.ChartMarks9609?, nowMs: Long): Read9607? {
        if (m == null || m.n < 2 || !m.newestPx.isFinite() || m.newestPx <= 0.0) return null
        val newestAge = nowMs - m.newestAtMs
        if (newestAge !in 0L..TAPE_FRESH_MS_9609) return null
        if (m.shortAtMs <= 0L || !m.shortPx.isFinite() || m.shortPx <= 0.0) return unread(m.n, TAPE_SOURCE_9609, newestAge)
        val longPx = if (m.longAtMs > 0L && m.longPx.isFinite() && m.longPx > 0.0) m.longPx else m.shortPx
        val s = (m.newestPx / m.shortPx - 1.0) * 100.0
        val l = (m.newestPx / longPx - 1.0) * 100.0
        return Read9607(stateOf9609(s, l), s, l, nowMs - m.shortAtMs, m.n, TAPE_SOURCE_9609, newestAge)
    }

    /**
     * Pure: the chart read of [current] at [nowMs] against polled [marks] (time ms, price; any order, one unit). A
     * window's reference is the last mark at or before its start (not older than its max age); a coin watched for less
     * than the window uses its first mark inside it, which must be [MIN_SPAN_MS_9607] old. Never a REAL read.
     */
    fun read9607(marks: List<Pair<Long, Double>>, current: Double, nowMs: Long): Read9607 {
        return references(marks, current, nowMs, { it.first }, { it.second })
    }

    // Stable ties: last on/before the boundary, first inside the window. History may be unordered.
    private inline fun <T> references(rows: Iterable<T>, current: Double, now: Long,
                                      time: (T) -> Long, price: (T) -> Double): Read9607 {
        var count = 0
        var shortAt = 0L; var longAt = 0L
        var shortPx = 0.0; var longPx = 0.0
        for (row in rows) {
            val at = time(row); val px = price(row)
            if (at !in 1L..now || !px.isFinite() || px <= 0.0) continue
            count++
            if (better(at, shortAt, now, SHORT_MS_9607, SHORT_MAX_AGE_MS_9607)) { shortAt = at; shortPx = px }
            if (better(at, longAt, now, LONG_MS_9607, LONG_MAX_AGE_MS_9607)) { longAt = at; longPx = px }
        }
        if (shortAt == 0L || !current.isFinite() || current <= 0.0) return unread(count)
        val s = (current / shortPx - 1.0) * 100.0
        val l = (current / (if (longAt == 0L) shortPx else longPx) - 1.0) * 100.0
        return Read9607(stateOf9609(s, l), s, l, now - shortAt, count)
    }

    private fun better(at: Long, best: Long, now: Long, window: Long, limit: Long): Boolean {
        if (now - at !in MIN_SPAN_MS_9607..limit) return false
        val cut = now - window
        return best == 0L || if (at <= cut) best > cut || at >= best else best > cut && at < best
    }

    /**
     * Pure: the reason a LIVE buy waits on [read], or null. Only a REAL read makes a buy wait. [highShare] is the coin's
     * share of its own high (NaN = not read, which never waits); [clearedAgoMs] is how long ago this coin's chart last
     * cleared on a real read (-1 = never): inside [CLEAR_HOLD_MS_9609] a chart that has only stopped rising at its high
     * does not take back the buy. A RED read always waits. [pastFirstHour] (the coin's age is proven): a [Read9607.steady9705]
     * read counts too.
     */
    fun wait9607(read: Read9607, highShare: Double, clearedAgoMs: Long = -1L, pastFirstHour: Boolean = false): String? = when {
        !read.real && !(pastFirstHour && read.steady9705) -> null
        read.state == State9607.RED -> RED_REASON_9607
        !read.green && highShare.isFinite() && highShare >= HIGH_SHARE_9607 && clearedAgoMs !in 0L..CLEAR_HOLD_MS_9609 -> HIGH_REASON_9607
        else -> null
    }

    /** The polled candles of [ts]: the read's second source. Empty when the history cannot be read. */
    private fun marks9607(ts: TokenState) = ts.history

    private fun read9607(history: ArrayDeque<com.lifecyclebot.data.Candle>, current: Double, nowMs: Long): Read9607 = try {
        synchronized(history) { references(history, current, nowMs, { it.ts }, { it.priceUsd }) }
    } catch (_: Exception) { unread(0) }

    /** The coin's read from its own trade history; null when the tape cannot give one. No side effect. */
    private fun tapeOf9609(mint: String, nowMs: Long): Read9607? = try {
        tapeRead9609(TradeTape8100.chartMarks9609(mint, nowMs, SHORT_MS_9607, SHORT_MAX_AGE_MS_9607, LONG_MS_9607,
            LONG_MAX_AGE_MS_9607, TAPE_MIN_SPAN_MS_9609), nowMs)
    } catch (_: Throwable) { null }

    /** The pass order's question (BotService): does [mint]'s own trade history read GREEN right now? No side effect. */
    fun greenOnTape9609(mint: String, nowMs: Long): Boolean = tapeOf9609(mint, nowMs)?.green == true

    /** V5.0.9727 — has [mint] turned up on enough of its own current trades for a live decision ([Read9607.real])? No side effect. */
    fun turnedOnTape9727(mint: String, nowMs: Long): Boolean = tapeOf9609(mint, nowMs)?.let { it.green && it.real } == true

    /** Only the order of already-green candidates changes. Strong recent demand takes the first
     * review slots. Preserve source order in each group, the live half cap and the original paper order. */
    internal fun greenReviews9750(order: List<String>, picked: Set<String>, limit: Int,
                                  green: (String) -> Boolean, leading: (String) -> Boolean): List<String> {
        if (limit <= 0) return emptyList()
        val first = ArrayList<String>()
        val rest = ArrayList<String>()
        // Once the previous selector would have filled its slots, inspect at most
        // one more slice of eligible mints. A long list of weak greens cannot
        // force the supervisor to rescan the whole watch list for better flow.
        var remaining = limit
        for (mint in order) {
            if (mint in picked) continue
            if (first.size + rest.size >= limit) {
                if (remaining == 0) break
                remaining--
            }
            if (!green(mint) || mint in first || mint in rest) continue
            if (leading(mint)) {
                first.add(mint)
                if (first.size == limit) return first
            } else if (rest.size < limit) rest.add(mint)
        }
        for (mint in rest) {
            if (first.size == limit) break
            first.add(mint)
        }
        return first
    }

    // Scheduling only. An older coin with a quiet minute keeps its full ten-minute entry check.
    internal fun leadingMinute9750(mint: String, nowMs: Long): Boolean = try {
        TradeTape8100.onTape9737(mint) {
            liveDemandWait(waveOf9735(it, nowMs, LAUNCH_FLOW_MS_9735, Double.NaN, flowOnly = true)) == null
        } == true
    } catch (_: Throwable) { false }

    private val greenFirstPasses9609 = AtomicLong(0L)
    private val greenFirstCoins9609 = AtomicLong(0L)
    /** Counted by the pass order: [n] green coins were put ahead of the rest of this pass. */
    fun noteGreenFirst9609(n: Int) { if (n > 0) { greenFirstPasses9609.incrementAndGet(); greenFirstCoins9609.addAndGet(n.toLong()) } }

    // ── V5.0.9608 — CORE buys a green chart (owner, 18 Dec: "core should be hitting anything moving in a green direction") ──
    const val CORE_GREEN_REASON_9608 = "CORE_GREEN_CHART_9608"
    const val GREEN_SETUP_9608 = "GREEN_CHART_9608"
    private val coreGreens9608 = AtomicLong(0L)

    /** The coin's chart read with no side effect (no note, no counter): its trade history first, the polled candles second. */
    fun readOf9608(ts: TokenState, nowMs: Long): Read9607 = tapeOf9609(ts.mint, nowMs) ?: read9607(marks9607(ts), ts.lastPrice, nowMs)

    /**
     * Pure. CORE takes a coin on its chart alone when the chart is GREEN, no specialist lane qualified on the coin
     * ([qualifiedSpecialists] == 0: a qualified specialist owns it, or the ensemble does), its pool is read and safety
     * has not blocked it. Before 9608 CORE had no direction test at all: it needed two specialists to agree, or a V3
     * score with buy pressure, and then a playbook setup, so a rising coin no specialist fitted was never CORE's.
     */
    fun coreGreen9608(read: Read9607, qualifiedSpecialists: Int, liquidityUsd: Double, safetyBlocked: Boolean): Boolean =
        read.green && qualifiedSpecialists == 0 && liquidityUsd.isFinite() && liquidityUsd > 0.0 && !safetyBlocked

    /** Counted where CORE's native opinion is formed, for the report's chart section. */
    fun noteCoreGreen9608() {
        coreGreens9608.incrementAndGet()
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc(CORE_GREEN_REASON_9608) } catch (_: Throwable) {}
    }

    // ── what the admission asked, kept for the buy leg's row and the report ──
    /** [reason]: what the coin's chart read; [wait]: what a LIVE buy waits on ([bindingWait9762]). */
    internal class Note(val atMs: Long, val compact: String, val reason: String?, val share: Double = Double.NaN, val reclaim: Boolean = false,
                        /** V5.0.9884 — were the coin's own trades seen when this was read ([observed9884])? */
                        val observed9884: Boolean = false,
                        /** V5.0.9952 (R954) — did the read wave hold a buy ([waveBought9952])? */
                        val bought9952: Boolean = true,
                        /** V5.0.10001 (R414) — a live coin with its trades unread, held while they are fetched ([holdUnread10001]). */
                        val unreadHold10001: Boolean = false,
                        /** V5.0.10008 (R415) — CORE's wait on a young coin at its top bought thin ([coreYoungTopWait10008]); V5.0.10012 (R416) also SHITCOIN's wait on a new coin ([shitcoinYoungWait10012]); V5.0.10015 (R419) also the 5 SOL wait at a coin's top ([thinTopWait10015]). */
                        val coreWait10008: String? = null) {
        val wait: String? get() = coreWait10008 ?: executionWait9884(reason, share, observed9884, reclaim, bought9952, unreadHold10001)
        // Set before publishing the note: unread trade flow is not observed thin demand.
        internal var needsFlowRead9874 = false
    }

    /** Only a live, independently qualified candidate can spend the existing reserved buy-read turns.
     * An observed quiet/weak wave is not missing data, and this request cannot admit a coin. */
    internal fun prioritizeFlowRead9874(mint: String, note: Note?, live: Boolean, qualified: Boolean): Boolean {
        if (!live || !qualified || note?.needsFlowRead9874 != true || note.reason != NO_BUYERS_REASON_9735) return false
        return try { askBuying9769?.invoke(mint) == true } catch (_: Throwable) { false }
    }

    // V5.0.9762 §THE_GREEN_CHART_GATE_IS_REMOVED — owner, 27 Dec 22:17, on 5.0.9759: "it no longer trades at all. thete a green
    //    chart gate that will never work it needs to be removed." 115 coins judged in 18 minutes, none approved, 94 of them
    //    stopped here for no buyers, most with no trade read at all while their price rose (6oC6iD, +99.7 %). The chart is
    //    still read: rising coins are looked at first, and every buy's row keeps what its chart said. It refuses nothing. The
    //    one wait left is the owner's own of the same day: a new launch stays in probation until real money comes (R233).
    /** A reason with no height and no seen trades: only the launch probation holds (V5.0.9884). */
    internal fun bindingWait9762(reason: String?): String? = executionWait9884(reason, Double.NaN, false)

    // ── V5.0.10019 — owner: stop buying the top of a vertical minute; let a qualified pullback/base with buyers back in. ──
    const val EXTENSION_REASON_10019 = "${REASON_9607}_EXTENDED_60S_10019"
    internal const val EXTENSION_CAP_PCT_10019 = 35.0
    internal const val LAUNCH_GRACE_MS_10019 = 15_000L
    private const val FLOW_PRINTS_10019 = 8
    private const val FLOW_MIN_PRINTS_10019 = 4
    private const val FLOW_FRESH_MS_10019 = 30_000L
    private val PULLBACK_SETUPS_10019 = listOf("FIRST_PULLBACK", "HIGHER_LOW_CONTINUATION", "TREND_PULLBACK", "PRE_IGNITION_BASE")
    private val exempted10019 = ConcurrentHashMap<String, Long>()

    /** Pure: a live buy of a coin up more than [EXTENSION_CAP_PCT_10019] in 60 s waits; an armed fire in the first 15 s is exempt. */
    internal fun extensionWait10019(chg60Pct: Double, launchGrace: Boolean): String? =
        if (!launchGrace && chg60Pct.isFinite() && chg60Pct > EXTENSION_CAP_PCT_10019) EXTENSION_REASON_10019 else null

    /** Pure: does [setup] with a rising 5 m and buyers on at least half of the last prints pass a no-buyers / thin-top wait? */
    internal fun pullbackFlowOk10019(setup: String?, wait: String, chg5mPct: Double, buys: Int, prints: Int): Boolean =
        (wait.startsWith(NO_BUYERS_REASON_9735) || wait == THIN_TOP_REASON_10015) &&
            setup != null && PULLBACK_SETUPS_10019.any { setup.uppercase().contains(it) } &&
            chg5mPct.isFinite() && chg5mPct > 0.0 && prints >= FLOW_MIN_PRINTS_10019 && buys * 2 >= prints

    private fun marks10019(mint: String, nowMs: Long) = TradeTape8100.chartMarks9609(mint, nowMs, SHORT_MS_9607,
        SHORT_MAX_AGE_MS_9607, LONG_MS_9607, LONG_MAX_AGE_MS_9607, TAPE_MIN_SPAN_MS_9609)

    private fun pct10019(now: Double, then: Double): Double = if (now > 0.0 && then > 0.0) (now / then - 1.0) * 100.0 else Double.NaN

    private fun extensionNow10019(ts: TokenState, nowMs: Long): String? = try {
        val m = marks10019(ts.mint, nowMs)
        if (m == null || nowMs - m.newestAtMs !in 0L..FLOW_FRESH_MS_10019) null else {
            val age = CanonicalTokenBirthTime7440.launchAgeMs7767(ts, nowMs)
            val grace = age != null && age in 0L..LAUNCH_GRACE_MS_10019 && LaunchSniper8748.capturedFire9043(ts.mint, nowMs) != null
            extensionWait10019(pct10019(m.newestPx, m.shortPx), grace)
        }
    } catch (_: Throwable) { null }

    /** [pullbackFlowOk10019] read from the coin's own tape; a pass is remembered for the send-time check. */
    internal fun exempts10019(mint: String, setup: String?, wait: String, nowMs: Long): Boolean = try {
        val m = marks10019(mint, nowMs)
        var buys = 0; var prints = 0
        TradeTape8100.onTape9737(mint) { q ->
            var k = q.size - 1
            while (k >= 0 && prints < FLOW_PRINTS_10019) {
                if (!q.isPriceOnlyAt(k) && nowMs - q.atMsAt(k) in 0L..FLOW_FRESH_MS_10019) { prints++; if (q.isBuyAt(k)) buys++ }
                k--
            }
        }
        val ok = m != null && pullbackFlowOk10019(setup, wait, pct10019(m.newestPx, m.longPx), buys, prints)
        if (ok) { if (exempted10019.size >= CAP_9607) exempted10019.clear(); exempted10019[mint] = nowMs }
        ok
    } catch (_: Throwable) { false }

    /** The values a live buy can wait on (R954): the admission refuses only these, whatever [Note.wait] it was handed. */
    internal fun executionChartWait9882(reason: String?): String? = reason?.takeIf { it == EARLY_REASON_9751 || it == RED_REASON_9607 || it.startsWith(NO_BUYERS_REASON_9735) || it == THIN_AT_TOP_REASON_9852 || it == CORE_THIN_YOUNG_TOP_REASON_10008 || it == SHITCOIN_TOO_YOUNG_REASON_10012 || it == THIN_TOP_REASON_10015 || it == EXTENSION_REASON_10019 }

    // ── V5.0.10008 §A_YOUNG_COIN_AT_ITS_TOP_NEEDS_REAL_BUYING_IN_CORE (R415) — owner, 1 Jan, "build bith", on 5.0.10004 LIVE ("its
    //    slipped backwards"): 7 of the lane's 9 CORE buys since 6:13 AM lost, the young ones bought at their own top on thin
    //    buying. R311 ([thinAtTop9852]) reads a coin's buying against its OWN pace, but a coin a few minutes old has no pace of
    //    its own yet: its whole life is the window. For those, CORE waits until the coin's flow minute holds the bar of SOL
    //    bought, learned from CORE's own closes of such coins ([WinnerMemory9987.coreBar10008], starting at 8 SOL). On the
    //    coins' own reads: EcWZCR (0 min, 2.38 SOL, -7.0 %) and 6QQwDT (6 min, 5.53 SOL, -21.6 %) wait; JDwf31 (3 min, 14.14
    //    SOL, +85.5 %) and Ho6Q8Q (7 min, 8.07 SOL, +14.3 %) are bought. A coin of unread birth or height, an unread wave (R414
    //    owns it), an older coin and every other lane are unchanged. ──
    // ── V5.0.10012 §A_SHITCOIN_BUY_WAITS_FOR_THE_COIN_TO_LIVE (R416) — owner, 1 Jan: "the wait is what is making us money!!!!",
    //    answering whether SHITCOIN waits until a coin is 90 seconds old. Every LIVE SHITCOIN buy of a coin under 90 s old lost:
    //    AdAE71 -27.3 % (22 s), Cq9yT3 -7.4 % (30 s), FnyVCx -16.6 % (46 s), AUuaD5 -24.8 % (47 s), 83Vvvw -24.9 % (52 s), BcqP39
    //    -10.1 % (0 min, 1 Jan); its youngest winner, 5697cV +41.1 %, was bought at 119 s. SHITCOIN now waits until the coin's
    //    own life reaches the wait learned from the lane's closes ([WinnerMemory9987.shitWait10012], 90 s to start). A coin of
    //    unread birth and every other lane are unchanged; the coin stays watched and is bought on a later look. ──
    const val SHITCOIN_TOO_YOUNG_REASON_10012 = "${REASON_9607}_SHITCOIN_TOO_YOUNG_10012"
    @Volatile internal var shitWait10012: () -> Double = { try { WinnerMemory9987.shitWait10012() } catch (_: Throwable) { WinnerMemory9987.SHIT_WAIT_START_S_10012 } }

    /** Pure (R416): does a SHITCOIN buy of a coin [ageMs] old wait under [waitS] seconds? */
    internal fun shitcoinYoungWait10012(lane: String, ageMs: Long?, waitS: Double): String? = when {
        !lane.equals("SHITCOIN", ignoreCase = true) -> null
        ageMs == null || ageMs < 0L || !waitS.isFinite() -> null
        ageMs < (waitS * 1_000.0).toLong() -> SHITCOIN_TOO_YOUNG_REASON_10012
        else -> null
    }

    const val CORE_THIN_YOUNG_TOP_REASON_10008 = "${REASON_9607}_CORE_THIN_YOUNG_TOP_10008"
    internal const val YOUNG_MS_10008 = 600_000L
    @Volatile internal var coreBar10008: () -> Double = { try { WinnerMemory9987.coreBar10008() } catch (_: Throwable) { WinnerMemory9987.CORE_BAR_START_10008 } }

    /** Pure (R415): does a CORE buy of a coin [ageMs] old at [share] of its own high, with [wave] read, wait under [bar]? */
    internal fun coreYoungTopWait10008(lane: String, ageMs: Long?, share: Double, wave: Wave9735?, bar: Double): String? = when {
        !lane.equals("CORE", ignoreCase = true) -> null
        ageMs == null || ageMs < 0L || ageMs >= YOUNG_MS_10008 -> null
        !(share.isFinite() && share >= TOP_SHARE_9735) -> null
        wave == null || wave === absentTape || wave === failedTape -> null
        !(wave.buySol >= bar) -> CORE_THIN_YOUNG_TOP_REASON_10008
        else -> null
    }

    // ── V5.0.10015 §A_COIN_AT_ITS_TOP_NEEDS_FIVE_SOL_OF_BUYING (R419) — owner, 1 Jan 18:52, on the 8 SOL minimum proposed for
    //    young SHITCOIN coins: "5 sol. it really should apply where ever it makes sense". A SHITCOIN or EXPRESS coin of any age,
    //    or a CORE coin 10 minutes or older, at 0.95+ of its own high waits until its read flow window holds [TOP_BAR_SOL_10015]
    //    SOL bought. A young CORE coin keeps R415's own bar. MOONSHOT is left out: its winners Bg91dS (+7.3 %, 4.75 SOL) and
    //    8pyD4T (+3.3 %, 2.41 SOL) would have waited. An unread or absent wave is not thin buying (R414 owns it). On the coins'
    //    own reads: UXK6kw (1.22 SOL, -2.1 %) waits, and so does CM8HcX (0.98 SOL, +0.5 %). ──
    const val THIN_TOP_REASON_10015 = "${REASON_9607}_THIN_TOP_10015"
    internal const val TOP_BAR_SOL_10015 = 5.0

    // V5.0.10016 — owner, 1 Jan 19:00: "shouldn't it be fluid per coin". 5 SOL is the most asked; a coin of a size whose live
    // winners were bought on less is asked for that much only ([WinnerMemory9987.topBar10016]).
    @Volatile internal var topBar10016: (Double) -> Double = { cap ->
        try { WinnerMemory9987.topBar10016(cap, TOP_BAR_SOL_10015) } catch (_: Throwable) { TOP_BAR_SOL_10015 }
    }

    /** Pure (R419): does a buy in [lane] of a coin [ageMs] old at [share] of its own high, with [wave] read, wait under [bar]? */
    internal fun thinTopWait10015(lane: String, ageMs: Long?, share: Double, wave: Wave9735?, bar: Double = TOP_BAR_SOL_10015): String? = when {
        !thinTopLane10015(lane) -> null
        lane.equals("CORE", ignoreCase = true) && (ageMs == null || ageMs < YOUNG_MS_10008) -> null
        !(share.isFinite() && share >= TOP_SHARE_9735) -> null
        wave == null || wave === absentTape || wave === failedTape || missingWave9878(wave) -> null
        !(wave.buySol >= bar) -> THIN_TOP_REASON_10015
        else -> null
    }

    internal fun thinTopLane10015(lane: String): Boolean =
        lane.equals("SHITCOIN", ignoreCase = true) || lane.equals("EXPRESS", ignoreCase = true) || lane.equals("CORE", ignoreCase = true)

    // ── V5.0.10001 §A_LIVE_BUY_READS_ITS_OWN_TRADES_FIRST (R414, amends R954 and R930) — owner, 1 Jan, on 5.0.9986 LIVE ("id
    //    rather it miss a little than keep buying losers"; coordinator: fix what admitted the losers, coin by coin). Every live
    //    buy of 1 Jan 03:21 to 06:12 went in on a wave its tape had not read: NO_TAPE, or 0 buys on the tape while the price
    //    moved. Read afterwards from the chain, the minute before each buy held:
    //      Axon 4KfeKM (SHITCOIN, -3.4 %)  1 buy 0.048 SOL, 2 sells 1.02 SOL    CQs48C (SHITCOIN, -3.9 %)  1 buy 0.052 SOL, 4 sells
    //      zCATS (+18.3 %)  9 buys 1.52 SOL    FGynw1 (+15.8 %)  2 buys 0.34    Axon (CORE, +6.1 %)  2 buys 0.15    FPmKgo (+1.8 %)  2 buys 0.24
    //    With its trades read, R954's own rule (no buyer, or only dust under 0.10 SOL) holds the two losers and none of the four
    //    winners. Until now an unread coin was never held, so the rule never saw them. A live coin whose own trades are unread
    //    now waits while they are fetched ([askBuying9769], the buy's own turns): from the first ask, up to [READ_GRACE_MS_10001];
    //    once read, R954 decides on its trades as before; still unread after the grace, it is bought as before (an unread tape
    //    is no evidence: 6oC6iD +99.7 %, 8LfGm2 +42.8 % were bought unread). A new episode starts after [EPISODE_MS_10001]. Live only. ──
    const val UNREAD_REASON_10001 = "${NO_BUYERS_REASON_9735}_UNREAD_10001"
    internal const val READ_GRACE_MS_10001 = 20_000L
    internal const val EPISODE_MS_10001 = 300_000L
    private val asked10001 = ConcurrentHashMap<String, Long>()

    /** Pure: is a coin first asked for its trades at [askedAtMs] still inside its read grace at [nowMs]? */
    internal fun inReadGrace10001(askedAtMs: Long, nowMs: Long): Boolean = nowMs - askedAtMs in 0L until READ_GRACE_MS_10001

    /** A live coin with its trades unread: ask for them once an episode and hold it while inside the grace. */
    internal fun holdUnread10001(mint: String, nowMs: Long): Boolean {
        val at = asked10001[mint]
        if (at == null || nowMs - at >= EPISODE_MS_10001 || nowMs < at) {
            if (asked10001.size >= CAP_9607) asked10001.clear()
            asked10001[mint] = nowMs
            try { askBuying9769?.invoke(mint) } catch (_: Throwable) {}
            return true
        }
        return inReadGrace10001(at, nowMs)
    }

    // ── V5.0.9952 §THE_LIVE_CHART_WAIT_IS_5_0_9793S_AGAIN (R954, amends R227 R237 R265 R276 R311 R930 R933) — owner, 31 Dec:
    //    "9793 and 9771 / I want whats here now but the good behaviour and trading found"; "you need to fix the code". On
    //    5.0.9793 (known-good-5.0.9793) the chart refused no live buy but a launch's probation (9751): every direction, top,
    //    stall, run and wave read was a record (9762, owner 27 Dec: "thete a green chart gate that will never work it needs to
    //    be removed"). 9805, 9816, 9852, 9884 and 9891 made five of those reads bind again. On 5.0.9951 (report 31 Dec 16:07,
    //    474 s) the chart wait held, coin by coin: 3fX1NG (EXPRESS, at its top x30, stalled at its high x32, under three buys
    //    x38; +177.9 % since its first wait), FZaB3k (EXPRESS, at its top x95, under three buys x84; +202.3 %), 6Hk8DB
    //    (EXPRESS, at its top x19, under three buys x24; +35.2 %); and the protected replay refuses CM8HcX49, a 5.0.9793 buy
    //    (+0.5 %, one buy of 0.98 SOL against 0.84 sold, at its high). A LIVE buy now waits on three reads only:
    //      - a launch in probation (R233), as on 5.0.9793;
    //      - a fall read on the coin's own price with no reclaim by its own buyers (R933, 9905): 6tnF34/OBLIT (RED -11.3 %, 0
    //        buys), and P1VmRr on 9951 after its first wait (RED x97, -53.8 % since);
    //      - a read wave in which NOBODY bought (0 buys, or no trade on its tape while its price did not move unheard):
    //        94gHQf (-13.2 %, at its high, 0 buys) and C44Mhq (-24.0 %, no trade ever heard, flat). Both were bought on
    //        5.0.9803 and 5.0.9812 under 5.0.9793's own chart rule; one buyer in the window is enough to pass (CM8HcX49);
    //      - at its own high, a wave buying under the coin's OWN pace or its OWN buyer balance (R311, 9852): SPEED (5ikSNV8p,
    //        x26.5 on the creator's 85 SOL, 0.29 SOL bought in the minute, -78.3 %) and UMBERFINCH (DcKSdNAJ, -25.2 %). It held
    //        none of the three 9951 runners above.
    //    Records again, never a wait: at its top without a pullback (R265), stalled at its high and the fresh selling turn
    //    (R276), the same run bought late (R230), one or two buys in the window, and sellers
    //    ahead (613w3AVZ, +33.5 %, a dip). Downside, named: 8pyD4T (-3.3 %, stalled at its high, 10 buys) and 2H3oWM (-0.3 %,
    //    one buy, a 5.0.9793 buy) are bought again; the stops own them. A coin whose trades were not read is held only while
    //    they are fetched (V5.0.10001, R414, [holdUnread10001]); after that grace it is bought unread as before. [bought]: the read wave held at least one buy ([waveBought9952]).
    internal fun executionWait9884(reason: String?, share: Double, observed: Boolean, reclaim: Boolean = true,
                                   bought: Boolean = true, unreadHold: Boolean = false): String? = when {
        reason == null -> null
        reason == EARLY_REASON_9751 -> reason
        reason == RED_REASON_9607 -> if (reclaim) null else reason
        !observed -> if (unreadHold && reason.startsWith(NO_BUYERS_REASON_9735)) UNREAD_REASON_10001 else null
        reason.startsWith(NO_BUYERS_REASON_9735) && !bought -> reason
        reason == THIN_AT_TOP_REASON_9852 -> reason
        else -> null
    }

    /**
     * Pure (R954): did the coin's read wave hold a buyer? No tape, a failed read or no wave is no buy.
     * V5.0.9971 (R954 amended) — owner 1 Jan on 5.0.9969 LIVE ("much improvement"; lock what works, fix the losers): one dust
     * buy is not a buyer. Every live buy whose wave held only buys under [MIN_BOUGHT_SOL_9971] SOL lost: Cq9yT3 (1 buy, 0.01
     * SOL, -7.4 % on 9969), 2H3oWM (0.01 SOL, -0.3 % on 9793), CLuLCw (0.00 SOL, -12.7 % and -4.3 % on 9793). The winners held
     * real buying: CM8HcX (1 buy, 0.98 SOL), 613w3A (3 buys, 0.42 SOL), and on 9969 JDwf31 (15 buys, 14.14 SOL, +85.5 %),
     * Ho6Q8Q (8 buys, 8.07 SOL, +14.3 %), GSdYrk (3 buys, 20.10 SOL, +4.5 %). A wave with no tape is unchanged (8LfGm2, a
     * +42.4 % winner, was bought on no tape).
     */
    internal const val MIN_BOUGHT_SOL_9971 = 0.10
    internal fun waveBought9952(wave: Wave9735?): Boolean =
        wave != null && wave !== absentTape && wave !== failedTape && wave.buys > 0 && wave.buySol >= MIN_BOUGHT_SOL_9971

    /**
     * Pure (R930): were the coin's own trades seen? Yes when SOL traded on its tape in the window; and yes when nothing traded
     * and its price did not move unheard ([unheardMove], [unheardMove9760]): that silence is what the coin is doing. A failed
     * read, or a quiet tape while the price moved, is unread: its trades are asked for and nothing is held (6oC6iD, 27 Dec).
     */
    internal fun observed9884(wave: Wave9735?, unheardMove: Boolean = false, priceSeen: Boolean = true): Boolean = when {
        wave == null || wave === failedTape -> false
        wave.observedSol9878 -> true
        // V5.0.9901 (R930): no trade ever heard and no price read either is nothing seen, not a silence (R237)
        wave === absentTape && !priceSeen -> false
        else -> !unheardMove
    }

    /** The no-trade-ever-heard wave, for the per-coin replay of a coin whose record has no tape (R930). */
    internal val noTape9891: Wave9735 get() = absentTape
    internal const val SIGN_NOTE_MS_9891 = 60_000L

    // V5.0.9805 (R265) — owner, 28 Dec 22:54 on 5.0.9803, "all now" to "buying at a high only with buyers arriving": at its
    //    own high a coin is bought only with buyers in its wave. Since 5.0.9952 (R954) that is the whole of it: a read wave with
    //    no buy waits (94gHQf, 0 buys, -13.2 %), one with buyers is bought at its high (CM8HcX49), stalled or not (3fX1NG).
    //    Counted here: each live wait the chart held, by its word.
    private val atTopWaits9805 = ConcurrentHashMap<String, AtomicLong>()

    /*
     * V5.0.9816 (R276) — owner, 29 Dec 01:21 on 5.0.9812 LIVE: "still blocking everything and buys are in the wrong wave ...
     * trading blind still trades better than this". Kept from it since 5.0.9952 (R954): a fall (RED) waits unless the coin's own
     * wave shows buyers reclaiming ([reclaims9816]; OBLIT/6tnF34, Fppk9f), and a wave with nobody buying waits (94gHQf, C44Mhq).
     * Its stall at the high and its fresh selling turn are records again: they held 3fX1NG (+177.9 %) on 5.0.9951.
     */
    /** Pure (R276): the coin's own wave shows buyers reclaiming: buyers lead in SOL and no fresh selling turn. */
    internal fun reclaims9816(wave: Wave9735?): Boolean =
        wave != null && wave !== absentTape && wave !== failedTape && liveDemandWait(wave) == null

    /** Pure: the wave's wait as the admission reads it ([liveWait9607]); the per-coin replay (R266) runs this same function. */
    internal fun flowWait9805(early: String?, direction: String?, wave: Wave9735?, share: Double): String? =
        early ?: wave?.let { liveDemandWait(it) ?: bindingFlowWait(direction, waveWait9735(it, share)) }

    /**
     * Pure: the LIVE buy verdict on one coin's read, the value [Note.wait] holds for the admission and the one the signing door
     * applies (R266 replays it per protected coin; R930). Null = not held. [observed]: [observed9884] of the same read.
     */
    internal fun verdict9805(early: String?, direction: String?, wave: Wave9735?, share: Double, runWait: String? = null,
                             observed: Boolean = observed9884(wave)): String? =
        executionWait9884(recheck9735(direction, flowWait9805(early, direction, wave, share) ?: runWait), share, observed, reclaims9816(wave), waveBought9952(wave))

    private fun noteAtTop9805(wait: String?) {
        if (wait == null || wait == EARLY_REASON_9751) return
        atTopWaits9805.getOrPut(wait.removePrefix(REASON_9607 + "_")) { AtomicLong(0L) }.incrementAndGet()
    }

    /** What the chart read when a live buy was signed, by word: the coins the removed gate would have stopped at the send. */
    private val signedReading9762 = ConcurrentHashMap<String, AtomicLong>()
    private class Waited(@Volatile var lane: String, val firstRead: String, val px: Double, val firstAtMs: Long) {
        @Volatile var lastAtMs = firstAtMs
        @Volatile var lastRead = firstRead
        val red = AtomicLong(0L)
        val high = AtomicLong(0L)
        val top = AtomicLong(0L)
        val noTape = AtomicLong(0L)
        val failedRead = AtomicLong(0L)
        val thin = AtomicLong(0L)
        val sellers = AtomicLong(0L)
        val turn = AtomicLong(0L)
        val lateRun9744 = AtomicLong(0L)
        val early9751 = AtomicLong(0L)
    }
    private val cleared = ConcurrentHashMap<String, Long>()
    private val notes = ConcurrentHashMap<String, Note>()
    private val waited = ConcurrentHashMap<String, Waited>()
    private val reads = AtomicLong(0L)
    private val greens = AtomicLong(0L)
    private val tapeReads = AtomicLong(0L)
    private val polledReads = AtomicLong(0L)
    private val unreadReads = AtomicLong(0L)
    private val heldClear = AtomicLong(0L)
    private val waits = ConcurrentHashMap<String, AtomicLong>()

    /**
     * The admission's one call for a LIVE candidate: reads the chart of [ts], keeps the read for the buy leg's row, and
     * returns the wait reason or null. The share of the coin's own high is CoinLife9603's.
     */
    internal fun liveWait9607(ts: TokenState, lane: String, nowMs: Long): Note {
        val read = readOf9608(ts, nowMs)
        val share = try { CoinLife9603.position9603(ts.mint, nowMs).share } catch (_: Throwable) { Double.NaN }
        val clearedAgo = cleared[ts.mint]?.let { nowMs - it } ?: -1L
        val pastHour9735 = olderFlow(ts, nowMs)
        val old = !read.real && read.steady9705 && pastHour9735
        // V5.0.9735 — the coin's wave answers wherever the direction read lets the buy through. The authorizer's second look
        // inside [CLEAR_HOLD_MS_9609] may carry direction only. Always use current wave evidence.
        // V5.0.9737 — a coin already waiting on its direction is not read again for its wave; V5.0.9742 — unless it is stalled at
        // its high, which a launch passes: its buyers and sellers are read first.
        // V5.0.9751 — a launch still waiting for its money answers that first; its direction and wave say nothing yet.
        val early = earlyOf9751(ts, nowMs)
        val direction = if (early != null) null else wait9607(read, share, clearedAgo, old)
        val wave = if (readsWave9742(direction)) waveOfCoin9735(ts.mint, nowMs, pastHour9735, share) else null
        val flowWait = flowWait9805(early, direction, wave, share)
        // Check run age even when a launch door may pass a stalled high.
        val run = if (wave != null && flowWait == null && launchHour9744(ts, nowMs))
            (try { TradeTape8100.onTape9737(ts.mint) { runOf9744(it, nowMs) } } catch (_: Throwable) { null }) else null
        val runWait = run?.let { runWait9744(it.fromMoney9751(), nowMs) }
        if (run != null) (if (runWait != null) sameRunWaits9744 else if (run.thirdBuyAtMs > 0L && nowMs - run.thirdBuyAtMs < FIRST_WAVE_MS_9744) firstWavePasses9744 else resetPasses9744).incrementAndGet()
        val waveWait = flowWait ?: runWait
        val unheld = wait9607(read, share, pastFirstHour = old) ?: waveWait
        val reason = recheck9735(direction, waveWait)
        if (unheld == null) { if (cleared.size >= CAP_9607) cleared.clear(); cleared[ts.mint] = nowMs }
        if (unheld != null && reason == null) heldClear.incrementAndGet()
        reads.incrementAndGet(); if (read.green) greens.incrementAndGet()
        val sourceCount = when {
            read.state == State9607.UNREAD -> unreadReads
            read.source == TAPE_SOURCE_9609 -> tapeReads
            else -> polledReads
        }
        sourceCount.incrementAndGet()
        if (notes.size >= CAP_9607) notes.clear()
        val observed10001 = observed9884(wave, unheardMove9760(read), read.state != State9607.UNREAD)
        val hold10001 = reason != null && !observed10001 && reason.startsWith(NO_BUYERS_REASON_9735) && holdUnread10001(ts.mint, nowMs)
        val core10008 = lane.equals("CORE", ignoreCase = true) && early == null
        val age10008 = if (core10008) (try { CanonicalTokenBirthTime7440.launchAgeMs7767(ts, nowMs) } catch (_: Throwable) { null }) else null
        val wave10008 = if (core10008 && age10008 != null && age10008 in 0L until YOUNG_MS_10008)
            (wave ?: try { waveOfCoin9735(ts.mint, nowMs, pastHour9735, share) } catch (_: Throwable) { null }) else null
        val bar10008 = if (wave10008 != null) coreBar10008() else WinnerMemory9987.CORE_BAR_START_10008
        val coreWait10008 = coreYoungTopWait10008(lane, age10008, share, wave10008, bar10008)
        val shit10012 = lane.equals("SHITCOIN", ignoreCase = true) && early == null
        val shitAge10012 = if (shit10012) (try { CanonicalTokenBirthTime7440.launchAgeMs7767(ts, nowMs) } catch (_: Throwable) { null }) else null
        val shitWaitS10012 = if (shitAge10012 != null) shitWait10012() else WinnerMemory9987.SHIT_WAIT_START_S_10012
        val youngWait10012 = coreWait10008 ?: shitcoinYoungWait10012(lane, shitAge10012, shitWaitS10012)
        // V5.0.10015 (R419) — the 5 SOL minimum at a coin's top, on the same wave the row prints.
        val top10015 = early == null && youngWait10012 == null && thinTopLane10015(lane) && share >= TOP_SHARE_9735
        val bar10016 = if (top10015) topBar10016(ts.lastMcap) else TOP_BAR_SOL_10015
        val thinWait10015 = if (!top10015) null else thinTopWait10015(lane, age10008, share,
            wave ?: try { waveOfCoin9735(ts.mint, nowMs, pastHour9735, share) } catch (_: Throwable) { null }, bar10016)
        val note = Note(nowMs, "${read.compact} high=${if (share.isFinite()) "%.2f".format(java.util.Locale.US, share) else "?"}" +
            (if (wave == null) "" else if (wave === absentTape) " wave9735=NO_TAPE"
             else if (wave === failedTape) " wave9735=READ_FAILED" else " wave9735=${wave.buys}b/${"%.2f".format(java.util.Locale.US, wave.buySol)}/${"%.2f".format(java.util.Locale.US, wave.sellSol)}SOL") +
            (if (run == null) "" else " run9744=${if (run.thirdBuyAtMs > 0L) "${(nowMs - run.thirdBuyAtMs) / 1000L}s" else "?"}/${run.swingHighs}h/${if (run.reset) "RESET" else "SAME_RUN"}") +
            (if (reason != null) " ${if (executionWait9884(reason, share, observed10001, reclaims9816(wave), waveBought9952(wave), hold10001) != null) "waited" else "read"}=${reason.removePrefix(REASON_9607 + "_")}" else "") +
            (if (coreWait10008 != null) " waited=CORE_THIN_YOUNG_TOP_10008 bar=${"%.1f".format(java.util.Locale.US, bar10008)}SOL" else "") +
            (if (coreWait10008 == null && youngWait10012 != null) " waited=SHITCOIN_TOO_YOUNG_10012 wait=${"%.0f".format(java.util.Locale.US, shitWaitS10012)}s" else "") +
            (if (thinWait10015 != null) " waited=THIN_TOP_10015 bar=${"%.2f".format(java.util.Locale.US, bar10016)}SOL" else ""), reason, share, reclaims9816(wave), observed10001, waveBought9952(wave), hold10001, extensionNow10019(ts, nowMs) ?: youngWait10012 ?: thinWait10015)
        note.needsFlowRead9874 = reason == NO_BUYERS_REASON_9735 &&
            (missingWave9878(wave) || unheardMove9760(read))
        notes[ts.mint] = note
        noteAtTop9805(note.wait)
        if (reason != null) {
            if (wave === absentTape) try { askTrades9757?.invoke(ts.mint) } catch (_: Throwable) {}
            else if (reason == NO_BUYERS_REASON_9735 && unheardMove9760(read)) try { askTrades9757?.invoke(ts.mint) } catch (_: Throwable) {}
            else if (note.needsFlowRead9874) try { askTrades9757?.invoke(ts.mint) } catch (_: Throwable) {}
            waits.getOrPut(reason) { AtomicLong(0L) }.incrementAndGet()
            if (waited.size >= CAP_9607) waited.clear()
            val w = waited.getOrPut(ts.mint) { Waited(lane.uppercase(), read.compact, ts.lastPrice, nowMs) }
            w.lane = lane.uppercase(); w.lastAtMs = nowMs; w.lastRead = read.compact
            when (reason) {
                RED_REASON_9607 -> w.red
                HIGH_REASON_9607 -> w.high
                TOP_REASON_9735 -> w.top
                NO_BUYERS_REASON_9735 -> when {
                    wave === absentTape -> w.noTape
                    wave === failedTape -> w.failedRead
                    missingWave9878(wave) -> w.noTape
                    else -> w.thin
                }
                SELLERS_REASON_9735 -> w.sellers
                TURN_WAIT_9750 -> w.turn
                SAME_RUN_REASON_9744 -> w.lateRun9744
                EARLY_REASON_9751 -> w.early9751
                else -> null
            }?.incrementAndGet()
        }
        return note
    }

    private fun olderFlow(ts: TokenState, nowMs: Long): Boolean =
        (try { AdmissionBirth8144.provenMinAgeMs8144(ts, nowMs) } catch (_: Throwable) { null })?.let { it >= FIRST_HOUR_MS_9705 } == true

    /** The last chart read the admission took of [mint], for the buy leg opened at [nowMs]; "" when none is fresh. */
    fun lastCompact9607(mint: String, nowMs: Long): String {
        val n = notes[mint] ?: return ""
        val age = nowMs - n.atMs
        return if (age in 0L..NOTE_MAX_AGE_MS_9607) "${n.compact} read ${"%.1f".format(java.util.Locale.US, age / 1000.0)}s before the call" else ""
    }

    /**
     * Pure: one waited coin's line, with its waits counted per reason and both its first and its latest read. [px] is the
     * coin's price at its first wait and [nowPx] its price now (NaN = not held any more).
     */
    internal fun waitedLine9609(mint: String, lane: String, red: Long, high: Long, firstRead: String, lastRead: String,
                                px: Double, agoMin: Double, nowPx: Double): String {
        val since = if (px.isFinite() && px > 0.0 && nowPx.isFinite() && nowPx > 0.0)
            "%+.1f%%".format(java.util.Locale.US, (nowPx / px - 1.0) * 100.0) else "?"
        return "    ${mint.take(6)} ${lane.padEnd(14)} RED x$red STALLED_AT_HIGH x$high first ${"%.0f".format(java.util.Locale.US, agoMin)} min ago at [$firstRead] latest [$lastRead]; price since $since"
    }

    /** Report: the rule, the counts, and each coin that waited with its price since (newest first, 24 rows). */
    fun section(nowMs: Long = System.currentTimeMillis()): String = buildString {
        appendLine("CHART DIRECTION (§9607, R177 as rewritten in 9609): the coin's own trade history is read before every LIVE buy")
        appendLine("  green = up ${MOVE_PCT_9607}%+ against the price 60 s ago and not below the price 5 min ago; red = down ${MOVE_PCT_9607}%+ against both.")
        appendLine("  prices: the lanes' trade tape (the coin's full witnessed history; a coin younger than a window uses its first trade); polled candles only when the tape has under 2 prints or none in ${TAPE_FRESH_MS_9609 / 1000} s.")
        appendLine("  COLOUR GATE REMOVED (9762, owner). 9952 (5.0.9793's rule): a live buy waits on the launch probation (9751), a fall its own buyers do not reclaim, and, only when the coin's own trades were seen, a wave in which nobody bought or one buying under its own pace at its own high. Top, stall, same-run and fresh-turn reads are records. An unread tape holds nothing. Below, what each coin's chart read. signed{${signedReading9762.entries.sortedBy { it.key }.joinToString(" ") { "${it.key.removePrefix(REASON_9607 + "_")}=${it.value.get()}" }.ifBlank { "-" }}} = pre-sign checks, including retries and refusals. A check gives no proof of a signature or fill.")
        appendLine("  direction: read on a tape of $REAL_MIN_PRINTS_9609+ prints (past a coin's first hour also two fresh prints or $STEADY_MIN_MARKS_9705+ polled prices): red, or at ${HIGH_SHARE_9607}+ of the coin's own high and not green.")
        appendLine("  wave (9735): read as weak with under $MIN_BUYS_9735 buys or no more SOL bought than sold in ${LAUNCH_FLOW_MS_9735 / 1000} s (${OLDER_FLOW_MS_9735 / 60_000} min past the first hour), within 5 % of its high with no 10 % pullback, or with no trades on the tape.")
        appendLine("  ${seenLine9771()}")
        appendLine("  ${SameLeg9847.line9847()}")
        appendLine("  ${com.lifecyclebot.network.JupiterHolders8128.line9854(nowMs)}")
        appendLine("  ${com.lifecyclebot.network.BoostEvents9857.line9857(nowMs)}")   // V5.0.9861 (R402)   // V5.0.9855 (R400)   // V5.0.9851 (R310)
        appendLine("  reads=${reads.get()} green=${greens.get()} source{tape=${tapeReads.get()} polled=${polledReads.get()} unread=${unreadReads.get()}} waits{${waits.entries.sortedBy { it.key }.joinToString(" ") { "${it.key.removePrefix(REASON_9607 + "_")}=${it.value.get()}" }.ifBlank { "-" }}} heldAfterClear=${heldClear.get()} coinsWaited=${waited.size}")
        appendLine("  run (9744): a pump.fun coin under an hour old, past ${FIRST_WAVE_MS_9744 / 1000} s from its third buy, reads late unless its run has reset (no ${(SWING_9744 * 100).toInt()} % swing high completed yet, or its last swing high under the one before). firstWave=${firstWavePasses9744.get()} reset=${resetPasses9744.get()} sameRunWaits=${sameRunWaits9744.get()}")
        appendLine("  " + EarlyProbation9751.line())
        appendLine("  greenFirst9609: passes=${greenFirstPasses9609.get()} coinsPutFirst=${greenFirstCoins9609.get()} (green coins go ahead of the other watched coins, up to half a pass)")
        appendLine("  coreGreen9608=${coreGreens9608.get()} (R178: CORE takes a GREEN coin no specialist lane qualified on; setup $GREEN_SETUP_9608)")
        val rows = waited.entries.sortedByDescending { it.value.lastAtMs }.take(24)
        for ((mint, w) in rows) {
            val nowPx = try { com.lifecyclebot.engine.BotService.status.tokens[mint]?.lastPrice ?: Double.NaN } catch (_: Throwable) { Double.NaN }
            appendLine(waitedLine9609(mint, w.lane, w.red.get(), w.high.get(), w.firstRead, w.lastRead, w.px, (nowMs - w.firstAtMs) / 60_000.0, nowPx) +
                " AT_TOP_NO_PULLBACK x${w.top.get()} NO_TAPE x${w.noTape.get()} READ_FAILED x${w.failedRead.get()}" +
                " UNDER_THREE_BUYS x${w.thin.get()} SELLERS_AHEAD x${w.sellers.get()} FRESH_TURN x${w.turn.get()}" +
                " SAME_RUN_LATE x${w.lateRun9744.get()} EARLY_PROBATION x${w.early9751.get()} mint=$mint")
        }
    }

    internal fun resetForTest9607() {
        cleared.clear(); notes.clear(); waited.clear(); waits.clear(); signedReading9762.clear(); asked10001.clear(); reads.set(0L); greens.set(0L); coreGreens9608.set(0L)
        tapeReads.set(0L); polledReads.set(0L); unreadReads.set(0L); heldClear.set(0L); sameRunWaits9744.set(0L); firstWavePasses9744.set(0L); resetPasses9744.set(0L); greenFirstPasses9609.set(0L); greenFirstCoins9609.set(0L)
    }
}
