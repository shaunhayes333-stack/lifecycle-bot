package com.lifecyclebot.network

import com.lifecyclebot.engine.ErrorLogger
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8354 §THE_CURVE_TAPE_COMES_FROM_THE_HELIUS_WE_PAY_FOR.
 *
 * PumpPortal meters `subscribeTokenTrade` per frame; the per-mint subscriptions drained the owner's data wallet (~$40 in
 * a day on 5.0.8352). That stream is now OFF unless the owner switches it on (BotConfig.pumpPortalTradeStreamEnabled,
 * Settings "PumpPortal token trade stream (paid per frame)"); the create and migration streams stay on. The bonding-
 * curve trade tape comes from the Helius plan instead:
 *  - ONE program-wide subscription on the pump.fun bonding-curve program ([PUMP_PROGRAM_8354]) — the Enhanced socket's
 *    `transactionSubscribe accountInclude=[program]` (HeliusEnhancedWS, when the plan accepts it: enhancedWs=OK), else
 *    a standard `logsSubscribe {mentions:[program]}` on HeliusWebSocket's shared socket (HeliusSocketShare8191, the 8191
 *    transport). PumpSwap (post-migration) is already covered by PumpSwapTape8307 and is not subscribed twice.
 *  - every notification's anchor `Program data:` TradeEvent is decoded (ChainLaunchFeed8179.decodeTradeEvent8179) and a
 *    decoded trade writes exactly what a PumpPortal trade frame wrote: CurveReserves7951.noteFrame7951 (reserves, price,
 *    the 8346 liquidity tick), the LaunchEvidence8136 swap (same dedup key), the mark + detail callbacks PumpFunWS fires
 *    (PumpFunWS.emitHeliusCurve8354: band entry, mark, candles, launch tape) and a TradeTape8100 print with source
 *    [SRC_HELIUS_CURVE_8354]. PriceShapeBars8287, the rung triggers (RunnerFunnel8331 accepts a HELIUS source), the
 *    labeler and LiquidityTruth8037 see no difference.
 *  - client-side filter: a print is kept only for a mint the bot cares about (held, watchlist, lifecycle launch, setup
 *    watch, near-decision, or asked for by [ask8354]); every other trade is counted and dropped, never stored.
 *  - bytes: the same marks as PumpSwapTape8307's governor (over 3 MB/min step down, under 0.4 MB/min step back): level 0
 *    full transactions, level 1 logs only, level 2 per-mint fallback. A minute already over the mark steps down at once,
 *    so one probe never costs more than ~3 MB; the fallback holds 30 min doubling to 4 h. Credits: the frames are metered
 *    by HeliusCreditEconomy7881.meterWs (the figure overBudget8066 reads); the program stream stops when its projected
 *    spend for the rest of the day passes [PROGRAM_SHARE_8354] of the day's credits, or the day is over budget.
 *  - fallback = per-mint: held + near-decision coins keep their per-mint Helius streams (HeliusWebSocket.subscribeToken,
 *    PumpSwapTape8307's parsed tape), and PumpFunWS.watchForSetup8191's ask lands there ([ask8354]). The status line
 *    says which source carries the tape and why.
 * Nothing is inferred: only decoded trades, their own reserves and sizes.
 */
object HeliusCurveTape8354 {
    private const val TAG = "HeliusCurveTape8354"
    const val PUMP_PROGRAM_8354 = "6EF8rrecthR5Dkzon8Nwu78hRvfCKubJ14M5uBEwF6P"
    /** TradeTape8100 source of a program-tape print (contains HELIUS: RunnerFunnel8331.CURVE_SOURCES_8331 accepts it). */
    const val SRC_HELIUS_CURVE_8354 = "HELIUS_CURVE_8354"
    internal const val HIGH_BYTES_PER_MIN_8354 = 3_145_728L
    internal const val LOW_BYTES_PER_MIN_8354 = 400_000L
    /** The program stream may spend at most this share of the day's Helius credits (HeliusCreditEconomy7881: 300k/day). */
    internal const val PROGRAM_SHARE_8354 = 0.40
    internal const val DAILY_CREDITS_8354 = 300_000.0
    internal const val FALLBACK_BASE_MS_8354 = 30L * 60_000L
    internal const val FALLBACK_MAX_MS_8354 = 4L * 60L * 60_000L
    internal const val ASK_TTL_MS_8354 = 10L * 60_000L
    private const val ASK_MAX_8354 = 64
    // Historical REAL prints from program notifications, bounded independently of the 400-mint live trade tape.
    private const val PRECARE_MINTS_8751 = 512
    private const val PRECARE_PRINTS_PER_MINT_8751 = 32
    private const val PRECARE_TTL_MS_8751 = 5L * 60_000L
    private const val REHOME_PER_SYNC_8751 = 4
    private const val PER_MINT_RETRY_MS_8751 = 20_000L
    private const val PROGRAM_ACK_GRACE_MS_8751 = 15_000L
    private const val PROGRAM_PRINT_IDLE_MS_8751 = 45_000L
    /** V5.0.9247 — the logs hand-off wait histogram's edges (ms). */
    private val WAIT_EDGES_MS_9247 = longArrayOf(10, 100, 1_000, 5_000, 15_000, 30_000)
    internal const val LEVEL_ENHANCED_8354 = 0
    internal const val LEVEL_LOGS_8354 = 1
    internal const val LEVEL_PER_MINT_8354 = 2
    /** Request ids of the logs subscription: above HeliusWebSocket's counter, below ChainLaunchFeed8179's FEED_ID_BASE_8191. */
    private const val LOGS_ID_BASE_8354 = 900_000_000

    enum class Source8354 { PUMPPORTAL, HELIUS_PROGRAM, HELIUS_PER_MINT, OFF }
    // V5.0.9725 — FREE_NODE: the same program stream from the free node, compressed, on its own socket (FreeTape9725)
    enum class Transport8354 { ENHANCED, LOGS, FREE_NODE, NONE }

    // ── pure ──

    /** Pure: is a decoded trade of a mint kept (stored) — only when the bot cares about the mint. */
    fun keep8354(held: Boolean, watched: Boolean, lifecycle: Boolean, near: Boolean, asked: Boolean): Boolean =
        held || watched || lifecycle || near || asked

    /** Pure: the next governor level after a minute of [bytesLastMinute] (PumpSwapTape8307's marks: >3 MB down, <0.4 MB up). */
    fun nextLevel8354(level: Int, bytesLastMinute: Long, high: Long = HIGH_BYTES_PER_MIN_8354, low: Long = LOW_BYTES_PER_MIN_8354): Int = when {
        bytesLastMinute > high -> (level + 1).coerceAtMost(LEVEL_PER_MINT_8354)
        bytesLastMinute < low -> (level - 1).coerceAtLeast(LEVEL_ENHANCED_8354)
        else -> level.coerceIn(LEVEL_ENHANCED_8354, LEVEL_PER_MINT_8354)
    }

    /**
     * V5.0.8731 — owner: "1 and 2" (fund the market-wide trade feed; raise the Helius plan). 8727 live: the program tape sat
     * in its per-mint fallback (fallback=BYTES_OVER_3MB_MIN, stepDowns=2) while the per-mint streams moved 3.5 GB (HELIUS_TAPE
     * 2.3 GB, MINT_LOGS 1.2 GB) and the bot saw executed trades on about six coins. The 3 MB/min mark was a fixed number
     * beside a credit budget that already bounds the stream (programAffordable8354). The mark is now what the program's share
     * of the day's credits pays for per minute ([highBytesPerMin8731]), never below the old 3 MB: a bigger plan is a wider
     * tape, the 400k default is about 5.5 MB/min. The step-back mark keeps the same ratio.
     */
    fun highBytesPerMin8731(dailyCredits: Double, share: Double = PROGRAM_SHARE_8354): Long {
        val perMinCredits = dailyCredits.coerceAtLeast(0.0) * share / 1_440.0
        val bytes = com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.wsBytesForCredits8731(perMinCredits)
        return maxOf(HIGH_BYTES_PER_MIN_8354, bytes)
    }

    /** Pure: the step-back mark for a step-down mark of [high] (the 0.4 MB : 3 MB ratio). */
    fun lowBytesPerMin8731(high: Long): Long = high * LOW_BYTES_PER_MIN_8354 / HIGH_BYTES_PER_MIN_8354

    private fun dailyCredits8731(): Double = try { com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.DAILY_BUDGET_CREDITS } catch (_: Throwable) { 400_000.0 }

    /** Pure: how long the per-mint fallback holds after the [nth] (1-based) step-down: 30 min doubling, capped at 4 h. */
    fun fallbackHoldMs8354(nth: Int): Long = (FALLBACK_BASE_MS_8354 shl (nth - 1).coerceIn(0, 3)).coerceAtMost(FALLBACK_MAX_MS_8354)

    /**
     * Pure: may the program stream run — never over the day's budget, and its spend so far plus the current pace for the
     * rest of the day must stay inside its share of the day's credits.
     */
    fun programAffordable8354(
        programCreditsToday: Double, bytesPerMin: Long, dayFraction: Double, overBudget: Boolean,
        budget: Double = DAILY_CREDITS_8354, share: Double = PROGRAM_SHARE_8354,
    ): Boolean {
        if (overBudget) return false
        val minutesLeft = (1.0 - dayFraction.coerceIn(0.0, 1.0)) * 1_440.0
        val projected = programCreditsToday + com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.creditsForWsBytes(bytesPerMin.coerceAtLeast(0L)) * minutesLeft
        return projected <= budget * share
    }

    /** Pure: the tape's source and transport this tick. PumpPortal ON = today's behaviour; the program tape stands down. */
    fun decide8354(
        pumpPortalOn: Boolean, level: Int, inFallbackHold: Boolean, affordable: Boolean, enhancedOk: Boolean, sharedUp: Boolean,
    ): Pair<Source8354, Transport8354> = when {
        // superseded by V5.0.8475 — owner: "lean on the data we are already getting from helius". PumpPortal delivering no longer
        // switches the program tape OFF (was `pumpPortalOn -> PUMPPORTAL / NONE`): PumpPortal streams only its subscribed coins,
        // the program subscription decodes every trade on every curve — the reserves the labeler, the held marks and the
        // launch desks read for coins no stream was asked for. The byte governor and the credit budget still bound it.
        inFallbackHold || !affordable || level >= LEVEL_PER_MINT_8354 -> Source8354.HELIUS_PER_MINT to Transport8354.NONE
        // V5.0.9246 §THE_LIGHTER_TRANSPORT_FIRST — superseded `level == LEVEL_ENHANCED_8354 && enhancedOk -> ENHANCED` ahead of
        //    logs (8829). The reports' own perTransport8829: Enhanced 7.5-10.1 kB a frame (every frame a trade), logs 1.0-1.6 kB a
        //    frame with 46-80 % failed transactions = 2.3-5.7 kB a decoded trade (12 builds, 1-4 Dec) — logs carry a trade in a
        //    quarter to two thirds of the bytes. The phone's link, not the credits, is the limit: prints under 2 s behind the
        //    chain were 53-73 % on the runs whose trades came mostly by logs (Enhanced <= 26 %: 9212, 9216, 9224, 9230) and 22-36 %
        //    on the runs carried by Enhanced (>= 45 %: 9215, 9230, 9245; 9220 at 63 % read 61 % in 11 minutes). Logs first;
        //    Enhanced carries the tape only while the shared socket is down.
        sharedUp -> Source8354.HELIUS_PROGRAM to Transport8354.LOGS
        // V5.0.8475 — the logs transport needs the shared socket; without it the tape sat at level 1 with NO transport for the
        // whole run (8471: transport=NONE fallback=NO_TRANSPORT enhancedSub=NONE logsSub=NONE while enhancedWs=OK) and nothing
        // ever stepped it back up (the level moves only while bytes flow). Enhanced, under its byte governor, carries it then.
        enhancedOk -> Source8354.HELIUS_PROGRAM to Transport8354.ENHANCED
        else -> Source8354.HELIUS_PER_MINT to Transport8354.NONE
    }

    /** V5.0.10017 — the status line's reason while the free node carries because Helius has no transport. */
    internal const val FREE_NODE_BACKUP_10017 = "HELIUS_NONE_FREE_NODE_BACKUP_10017"

    /**
     * Pure (V5.0.10017, R198): the tape's feed this tick. Helius's choice ([helius], from [decide8354]) carries it whenever it
     * has a transport; the free node carries it only while Helius has none and the free node delivers on time and whole.
     */
    internal fun feedOf10017(helius: Pair<Source8354, Transport8354>, freeCarries: Boolean): Pair<Source8354, Transport8354> =
        if (helius.second == Transport8354.NONE && freeCarries) Source8354.HELIUS_PROGRAM to Transport8354.FREE_NODE else helius

    /** Pure: the status line's fallback reason. */
    internal fun fallbackWhy8354(src: Source8354, pumpPortalOn: Boolean, inHold: Boolean, affordable: Boolean, overBudget: Boolean, level: Int, transport: Transport8354): String = when {
        // 8509: PumpPortal may be live *while* the Helius program feed is shut off by the byte governor. The old
        // order always reported PUMPPORTAL_ON, hiding the actual cause (8508: level=2, 873 s in hold, zero asks).
        src == Source8354.HELIUS_PROGRAM -> "-"
        overBudget -> "HELIUS_OVER_BUDGET"
        !affordable -> "PROGRAM_SHARE_EXHAUSTED"
        inHold -> "BYTES_OVER_${HIGH_BYTES_PER_MIN_8354 / 1_048_576L}MB_MIN"   // pure: the floor mark (the plan's mark is on the status line)
        level >= LEVEL_PER_MINT_8354 -> "BYTES_LEVEL"
        transport == Transport8354.NONE -> "NO_TRANSPORT"
        pumpPortalOn -> "PUMPPORTAL_ON"
        else -> "-"
    }

    /** A rejected logs subscription is not a usable transport, even when the shared socket itself is connected. */
    internal fun sharedLogsEligible8509(attached: Boolean, refusedUntilMs: Long, nowMs: Long): Boolean =
        attached && nowMs >= refusedUntilMs

    /** A socket selected as transport is not proof that its trade subscription is delivering. */
    internal fun needsPerMint8751(tr: Transport8354, selectedAgeMs: Long, acknowledged: Boolean, printIdleMs: Long): Boolean =
        tr == Transport8354.NONE ||
            (selectedAgeMs >= PROGRAM_ACK_GRACE_MS_8751 && !acknowledged) ||
            (selectedAgeMs >= PROGRAM_PRINT_IDLE_MS_8751 && printIdleMs >= PROGRAM_PRINT_IDLE_MS_8751)

    // ── state ──

    @Volatile private var source = Source8354.OFF
    @Volatile private var transport = Transport8354.NONE
    @Volatile private var level = LEVEL_ENHANCED_8354
    @Volatile private var why = "-"
    @Volatile private var fallbackUntilMs = 0L
    @Volatile private var transportSelectedAt8751 = 0L
    @Volatile private var lastProgramPrintAt8751 = 0L
    @Volatile private var fallbackN = 0
    @Volatile private var minute = 0L
    @Volatile private var bytesLastMinute = 0L
    @Volatile private var day = 0L
    private val bytesMinute = AtomicLong(0L)
    private val bytesToday = AtomicLong(0L)
    private val heliusPrints = AtomicLong(0L)
    private val pumpPortalPrints = AtomicLong(0L)
    private val kept = AtomicLong(0L)
    private val dropped = AtomicLong(0L)
    private val duplicates = AtomicLong(0L)
    private val malformed = AtomicLong(0L)
    private val frames = AtomicLong(0L)
    private val failedTx = AtomicLong(0L)
    // V5.0.8829 — each transport's own frames, bytes and failed transactions: which one is the lighter tape is measured
    private val enhFrames8829 = AtomicLong(0L); private val enhBytes8829 = AtomicLong(0L); private val enhFailed8829 = AtomicLong(0L)
    private val logsFrames8829 = AtomicLong(0L); private val logsBytes8829 = AtomicLong(0L); private val logsFailed8829 = AtomicLong(0L)
    private val asks = AtomicLong(0L)
    private val perMintAsks = AtomicLong(0L)
    private val fallbackRehomes8751 = AtomicLong(0L)
    private val fallbackUnavailable8751 = AtomicLong(0L)
    private val precareSaved8751 = AtomicLong(0L)
    private val precareReplayed8751 = AtomicLong(0L)
    private val precareEvicted8751 = AtomicLong(0L)
    private val stepDowns = AtomicLong(0L)
    private val askedAt = ConcurrentHashMap<String, Long>()
    private val perMintAttemptAt8751 = ConcurrentHashMap<String, Long>()
    private val perMintLastState8751 = ConcurrentHashMap<String, TapeState8386>()
    private data class PrecarePrint8751(
        val ev: ChainLaunchFeed8179.TradeEvent8179, val signature: String, val priceSol: Double,
        val eventMs: Long, val receivedMs: Long,
        val witness: com.lifecyclebot.engine.truth.PrintWitness8750.Verdict,
    )
    private val precare8751 = java.util.LinkedHashMap<String, ArrayDeque<PrecarePrint8751>>(128, 0.75f, true)
    private val precareLock8751 = Any()
    @Volatile private var heldSet: Set<String> = emptySet()
    @Volatile private var nearSet: Set<String> = emptySet()
    @Volatile private var watch: ((String) -> Boolean)? = null
    @Volatile private var perMint: ((String) -> TapeState8386)? = null

    // logs transport (shared standard socket)
    private val nextLogsId = AtomicInteger(LOGS_ID_BASE_8354)
    @Volatile private var logsReqId = -1
    @Volatile private var logsSubId = -1L
    @Volatile private var logsWanted = false
    @Volatile private var logsRefusedUntilMs8509 = 0L
    private val logsPending = ConcurrentHashMap<Int, Boolean>()
    @Volatile private var shareInstalled = false
    // V5.0.9513 — the second logs subscription: mentions = pump.fun's event authority (PumpDataCost9513's trial / lighter feed)
    @Volatile private var eaReqId9513 = -1
    @Volatile private var eaSubId9513 = -1L
    private val eaPending9513 = ConcurrentHashMap<Int, Boolean>()

    fun source8354(): Source8354 = source

    private fun dayFraction(nowMs: Long): Double = (nowMs % 86_400_000L) / 86_400_000.0

    private fun programCreditsToday(): Double = com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.creditsForWsBytes(bytesToday.get())

    private fun rollClocks(nowMs: Long) {
        val m = nowMs / 60_000L
        if (m != minute) synchronized(this) {
            if (m != minute) {
                val last = bytesMinute.getAndSet(0L)
                bytesLastMinute = last
                if (minute != 0L && transport != Transport8354.NONE) {
                    val high = highBytesPerMin8731(dailyCredits8731())
                    level = nextLevel8354(level, last, high, lowBytesPerMin8731(high))
                }
                minute = m
            }
        }
        val d = nowMs / 86_400_000L
        if (d != day) { day = d; bytesToday.set(0L) }
    }

    /** PumpFunWS.tapeFrame8285: a PumpPortal print reached the tape (for the prints{} comparison on the status line). */
    fun notePumpPortalPrint8354() { pumpPortalPrints.incrementAndGet() }

    private fun askedNow(mint: String, nowMs: Long): Boolean = (askedAt[mint] ?: 0L).let { it > 0L && nowMs - it <= ASK_TTL_MS_8354 }

    /** V5.0.9726 — records the program's Mayhem mark for [mint]; true when its message is to be dropped (banned and not held). */
    internal fun dropMayhem9726(mint: String, stated: Boolean?): Boolean {
        if (stated != null) MayhemMark9726.note(mint, stated)
        if (!MayhemMark9726.banned(mint)) return false
        val held = mint in heldSet || (try { com.lifecyclebot.engine.BotService.status.tokens[mint]?.position?.isOpen == true } catch (_: Throwable) { false })
        if (held) return false
        MayhemMark9726.printDropped()
        return true
    }

    /** Does the bot care about [mint] right now (held / watchlist / lifecycle launch / setup watch / near decision / asked)? */
    private fun cares8354(mint: String, nowMs: Long): Boolean {
        if (mint.isBlank()) return false
        val held = mint in heldSet || (try { PumpFunWS.caresAbout8354(mint, nowMs) } catch (_: Throwable) { false })
        val watched = try { watch?.invoke(mint) == true } catch (_: Throwable) { false }
        val near = mint in nearSet || (try { com.lifecyclebot.engine.DataPipeline8191.nearDecision8191(mint, nowMs) } catch (_: Throwable) { false })
        // V5.0.8475 — a coin with a forward label pending keeps its prints: its 5-minute / hour reads come from this tape.
        val labelled = try { com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.isPendingMint8475(mint, nowMs) } catch (_: Throwable) { false }
        return keep8354(held, watched, false, near, askedNow(mint, nowMs) || labelled)
    }

    /**
     * PumpFunWS.watchForSetup8191 (PumpPortal trade stream OFF): the evaluated coin asks for its tape. On the program tape
     * its prints are kept from now on; on the per-mint fallback the coin gets its own Helius stream. True when a stream
     * carries it now.
     */
    sealed class TapeState8386 {
        data class Unavailable(val reason: String): TapeState8386()
        object Queued: TapeState8386()
        object Acknowledged: TapeState8386()
        data class Delivering(val lastValidEventAt: Long): TapeState8386()
    }
    private val waiting8386 = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun needsFallback8751(nowMs: Long): Boolean {
        val ack = when (transport) {
            Transport8354.ENHANCED -> try { HeliusEnhancedWS.curveSubState8354() == "ACK" } catch (_: Throwable) { false }
            // V5.0.9513 — either mention carries the tape; V5.0.9757 — past its start it must also be on time without holes
            Transport8354.LOGS -> (logsSubId >= 0L || eaSubId9513 >= 0L) &&
                (nowMs - transportSelectedAt8751 < 3 * PROGRAM_ACK_GRACE_MS_8751 || FreeTape9725.heliusOnTime(nowMs))
            Transport8354.FREE_NODE -> FreeTape9725.carries(nowMs)
            Transport8354.NONE -> false
        }
        val selectedAge = (nowMs - transportSelectedAt8751).coerceAtLeast(0L)
        val idle = if (lastProgramPrintAt8751 > 0L) (nowMs - lastProgramPrintAt8751).coerceAtLeast(0L) else selectedAge
        return needsPerMint8751(transport, selectedAge, ack, idle)
    }
    internal fun freshEvent8386(eventAt: Long, requestedAt: Long, now: Long): Boolean =
        eventAt > 0 && eventAt >= requestedAt && now - eventAt in 0L..30_000L

    fun onValidEvent8386(mint: String, eventAt: Long, now: Long) {
        val after = waiting8386[mint] ?: return
        if (!freshEvent8386(eventAt, after, now) || !waiting8386.remove(mint, after)) return
        perMintAttemptAt8751.remove(mint); perMintLastState8751.remove(mint)
        com.lifecyclebot.engine.HandoffReceiverTasks8153.onHydrated8343(mint, now)
    }

    /** Return a genuine per-mint ACK/QUEUED/UNAVAILABLE state, backed off so sync cannot churn subscriptions. */
    private fun requestPerMint8751(mint: String, nowMs: Long, cb: (String) -> TapeState8386): TapeState8386 {
        val at = perMintAttemptAt8751[mint]
        if (at != null && nowMs - at in 0L until PER_MINT_RETRY_MS_8751)
            return perMintLastState8751[mint] ?: TapeState8386.Unavailable("subscription_state_unknown")
        perMintAttemptAt8751[mint] = nowMs
        perMintAsks.incrementAndGet()
        val result = try { cb(mint) } catch (_: Exception) { TapeState8386.Unavailable("subscription_error") }
        perMintLastState8751[mint] = result
        if (result is TapeState8386.Unavailable) fallbackUnavailable8751.incrementAndGet()
        return result
    }

    /** Rehome queued asks when program transport is missing, unacknowledged, or not decoding.
     * The existing adaptive socket enforces its independent subscription cap; no wider firehose is created. */
    private fun rehomePending8751(nowMs: Long) {
        if (!needsFallback8751(nowMs)) return
        val cb = perMint ?: return
        waiting8386.entries.removeIf { nowMs - it.value > ASK_TTL_MS_8354 }
        perMintAttemptAt8751.keys.removeIf { !waiting8386.containsKey(it) }
        perMintLastState8751.keys.removeIf { !waiting8386.containsKey(it) }
        val pending = waiting8386.entries.filter { nowMs - it.value in 0L..ASK_TTL_MS_8354 }
            .sortedWith(compareByDescending<Map.Entry<String, Long>> { it.key in heldSet }
                .thenByDescending { it.key in nearSet }.thenByDescending { it.value })
        var issued = 0
        for (item in pending) {
            if (issued >= REHOME_PER_SYNC_8751) break
            val last = perMintAttemptAt8751[item.key]
            if (last != null && nowMs - last in 0L until PER_MINT_RETRY_MS_8751) continue
            issued++
            fallbackRehomes8751.incrementAndGet()
            requestPerMint8751(item.key, nowMs, cb)
        }
    }

    fun askState8386(mint: String, nowMs: Long = System.currentTimeMillis()): TapeState8386 {
        if (!HeliusSolanaScope7819.isSolanaMint7819(mint)) return TapeState8386.Unavailable("invalid_mint")
        asks.incrementAndGet()
        if (askedAt.size >= ASK_MAX_8354) {
            askedAt.entries.removeIf { nowMs - it.value > ASK_TTL_MS_8354 }
            if (askedAt.size >= ASK_MAX_8354) askedAt.entries.minByOrNull { it.value }?.key?.let {
                askedAt.remove(it); waiting8386.remove(it); perMintAttemptAt8751.remove(it); perMintLastState8751.remove(it)
            }
        }
        waiting8386.entries.removeIf { nowMs - it.value > ASK_TTL_MS_8354 }
        // Promotion retains subsequent live prints even when pre-care replay already provides a fresh observation.
        askedAt[mint] = nowMs
        replayPrecare8751(mint, nowMs)
        val last = com.lifecyclebot.engine.truth.TradeTape8100.latestValidEvent8386(mint)
        if (freshEvent8386(last, 0L, nowMs)) {
            waiting8386.remove(mint)
            return TapeState8386.Delivering(last)
        }
        waiting8386.putIfAbsent(mint, nowMs)
        if (!needsFallback8751(nowMs)) return TapeState8386.Queued
        val cb = perMint ?: return TapeState8386.Unavailable("no_socket_callback")
        return requestPerMint8751(mint, nowMs, cb)
    }

    /** Compatibility Boolean means DATA delivered, never a merely requested subscription. */
    fun ask8354(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean =
        askState8386(mint, nowMs) is TapeState8386.Delivering

    /**
     * DataOrchestrator.syncHeliusTape8307 (every 10 s): the held and near-decision sets, the watchlist test, the per-mint
     * fallback, and the decision which transport carries the program tape now.
     */
    fun sync8354(held: Collection<String>, near: Collection<String>, nowMs: Long, watchlist: (String) -> Boolean, perMintAsk: (String) -> TapeState8386) {
        try {
            heldSet = held.toSet(); nearSet = near.toSet(); watch = watchlist; perMint = perMintAsk
            installShare()
            rollClocks(nowMs)
            // V5.0.10017 (R198 amended) — the free node's own socket is kept open and renewed here, as the backup and cross-check
            // of Helius's stream, never as a reason to stand Helius down.
            FreeTape9725.tick(nowMs)
            try { HeldTape9726.sync(held, nowMs) } catch (_: Throwable) {}   // V5.0.9726
            // V5.0.9813 (R274) — on mobile data with the owner's switch off, neither the free node nor Helius carries the whole
            // program stream: the held and near-decision coins keep their own streams, as on an overloaded link.
            if (!FreeTape9725.applyMobile9813(nowMs)) {
                why = "MOBILE_WHOLE_STREAM_OFF_9813"
                apply(Source8354.HELIUS_PER_MINT, Transport8354.NONE, nowMs)
                rehomePending8751(nowMs)
                return
            }
            // V5.0.8462 — PumpPortal carries the tape only while it delivers (switch on is not enough: 8457 wallet unfunded).
            val pumpPortalOn = try { PumpFunWS.tradeStreamDelivering8462(nowMs) } catch (_: Throwable) { false }
            // V5.0.8399 — the program curve tape has its own byte governor (programAffordable8354): only the HARD day cap stops it.
            val over = try { com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.overHardBudget8399(nowMs) } catch (_: Throwable) { false }
            val inHold = nowMs < fallbackUntilMs
            // the hold served: re-probe. V5.0.8829 — on the Enhanced socket when the plan has it: that subscription asks the server
            // for successful transactions only ("failed": false), while every logs notification carries the failed ones too
            // (5.0.8820 report: failedTx=106,502 of 158,085 program frames). Logs only when Enhanced is not available.
            if (!inHold && fallbackUntilMs > 0L) {
                fallbackUntilMs = 0L
                level = if (try { HeliusEnhancedWS.enhancedOk8354() } catch (_: Throwable) { false }) LEVEL_ENHANCED_8354 else LEVEL_LOGS_8354
            }
            val affordable = programAffordable8354(programCreditsToday(), bytesLastMinute, dayFraction(nowMs), over, budget = dailyCredits8731())
            val enhancedOk = try { HeliusEnhancedWS.enhancedOk8354() } catch (_: Throwable) { false }
            // V5.0.9723 — every pump.fun trade is 21 MB a minute: on the free node the tape stays per coin (its trades are complete there).
            val sharedUp = !OwnFeed9723.coinSocketFree && sharedLogsEligible8509(HeliusSocketShare8191.attached8191(), logsRefusedUntilMs8509, nowMs)
            // V5.0.10017 (R198 amended; owner 1 Jan 2027: "Use Helius when late", "helius is the core") — Helius's program stream
            // is the trade tape, under its byte governor, its credit budget and the day's 4 GB pace (apply). The free node runs
            // beside it on its own socket, and carries the tape only while Helius has no transport. Removed: 9725's stand-down of
            // Helius while the free node delivered, and 9757's switch-off of Helius while the free node ran late (LINK_OVERLOADED_9757:
            // on 1 Jan from 1:57 PM the free node was late while Helius's own trades came in under a second, and the tape fell to
            // 709 trades in 5.6 min, against 72,534 in 14.5 min at 3:21 AM).
            val helius = decide8354(pumpPortalOn, level, inHold, affordable, enhancedOk, sharedUp)
            val (src, tr) = feedOf10017(helius, FreeTape9725.carries(nowMs))
            why = if (tr == Transport8354.FREE_NODE) FREE_NODE_BACKUP_10017 else fallbackWhy8354(src, pumpPortalOn, inHold, affordable, over, level, tr)
            apply(src, tr, nowMs)
            rehomePending8751(nowMs)
        } catch (_: Throwable) {}
    }

    private fun apply(src0: Source8354, tr0: Transport8354, nowMs: Long) {
        // V5.0.9369 — owner, 10 Dec 18:22: "max 2 gig a day. stop streaming rubbish". V5.0.9370 (18:30: "raise it to 4 gig ... the
        // meme trader still needs to function correctly"): the program stream runs while the day is under its 4 GB pace
        // (DataBudget9369.programTapeAllowed9370); off pace, PumpPortal's per-coin trades carry the tape, else the per-mint fallback.
        val held9369 = tr0 != Transport8354.NONE && !DataBudget9369.programTapeAllowed9370(nowMs)   // V5.0.9370 — rationed, not never
        val src = if (!held9369) src0 else if (try { PumpFunWS.tradeStreamDelivering8462(nowMs) } catch (_: Throwable) { false }) Source8354.PUMPPORTAL else Source8354.HELIUS_PER_MINT
        val tr = if (held9369) Transport8354.NONE else tr0
        if (held9369) why = "DATA_BUDGET_9369"
        val changed = src != source || tr != transport
        source = src; transport = tr
        if (changed) { transportSelectedAt8751 = nowMs; lastProgramPrintAt8751 = 0L }
        try { HeliusEnhancedWS.setCurveProgram8354(tr == Transport8354.ENHANCED) } catch (_: Throwable) {}
        setLogs(tr == Transport8354.LOGS)
        if (changed) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CURVE_TAPE_SOURCE_8354_${src.name}_${tr.name}") } catch (_: Throwable) {}
            ErrorLogger.info(TAG, "curve tape source=$src transport=$tr level=$level why=$why")
        }
    }

    /** A minute already over the mark steps down at once (never a full minute of a firehose); level 2 holds the fallback. */
    private fun stepDownNow(nowMs: Long) {
        synchronized(this) {
            if (nowMs < fallbackUntilMs) return
            stepDowns.incrementAndGet()
            level = (level + 1).coerceAtMost(LEVEL_PER_MINT_8354)
            if (level >= LEVEL_PER_MINT_8354) {
                fallbackN++
                fallbackUntilMs = nowMs + fallbackHoldMs8354(fallbackN)
            }
            bytesMinute.set(0L)
        }
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CURVE_TAPE_STEP_DOWN_8354") } catch (_: Throwable) {}
        val pumpPortalOn = try { PumpFunWS.tradeStreamDelivering8462(nowMs) } catch (_: Throwable) { false }   // V5.0.8462
        val enhancedOk = try { HeliusEnhancedWS.enhancedOk8354() } catch (_: Throwable) { false }
        val inHold = nowMs < fallbackUntilMs
        val (src, tr) = decide8354(pumpPortalOn, level, inHold, true, enhancedOk, !OwnFeed9723.coinSocketFree && HeliusSocketShare8191.attached8191())
        why = fallbackWhy8354(src, pumpPortalOn, inHold, true, false, level, tr)
        apply(src, tr, nowMs)
    }

    /** Bytes of one program-tape frame (either transport): the governor's clock. V5.0.8829: [viaLogs] names the transport. */
    fun noteBytes8354(bytes: Int, nowMs: Long = System.currentTimeMillis(), viaLogs: Boolean = false) {
        if (bytes <= 0) return
        rollClocks(nowMs)
        frames.incrementAndGet()
        if (viaLogs) { logsFrames8829.incrementAndGet(); logsBytes8829.addAndGet(bytes.toLong()) }
        else { enhFrames8829.incrementAndGet(); enhBytes8829.addAndGet(bytes.toLong()) }
        bytesToday.addAndGet(bytes.toLong())
        try { DataBudget9369.noteProgramTape9429(bytes.toLong(), nowMs) } catch (_: Throwable) {}   // V5.0.9429 — counted apart from the budget
        if (bytesMinute.addAndGet(bytes.toLong()) > highBytesPerMin8731(dailyCredits8731()) &&
            transport != Transport8354.NONE && transport != Transport8354.FREE_NODE) stepDownNow(nowMs)   // V5.0.9725 — the last Helius frames after the free node took over
    }

    // ── decoded trades ──

    /** A bounded ring of actually decoded program prints, retaining the original chain and receipt timestamps. */
    private fun bufferPrecare8751(ev: ChainLaunchFeed8179.TradeEvent8179, sig: String, priceSol: Double,
                                  eventMs: Long, recvMs: Long, witness: com.lifecyclebot.engine.truth.PrintWitness8750.Verdict) {
        synchronized(precareLock8751) {
            val q = precare8751.getOrPut(ev.mint) { ArrayDeque() }
            while (q.isNotEmpty() && recvMs - q.first().receivedMs > PRECARE_TTL_MS_8751) q.removeFirst()
            if (sig.isNotBlank() && q.any { it.signature == sig && it.ev.isBuy == ev.isBuy }) return
            q.addLast(PrecarePrint8751(ev, sig, priceSol, eventMs, recvMs, witness))
            precareSaved8751.incrementAndGet()
            while (q.size > PRECARE_PRINTS_PER_MINT_8751) { q.removeFirst(); precareEvicted8751.incrementAndGet() }
            while (precare8751.size > PRECARE_MINTS_8751) {
                val eldest = precare8751.keys.iterator().next()
                precareEvicted8751.addAndGet(precare8751.remove(eldest)?.size?.toLong() ?: 0L)
            }
        }
    }

    // ── V5.0.9257 §THE_PHONE_GRADES_EVERY_COIN_ON_EVERYTHING_IT_SAW ───────────────────────────────────────────────────────
    // Owner, 4 Dec 18:51: "it should be and was designed to be grading tokens in real time on board the app and phone". The
    // program tape decodes every pump.fun trade; for a coin no lane watched yet it went to LaunchTape7921, the launch-hour
    // record (LaunchHour8628, every witnessed print, 48 h) and a 32-print / 5-minute pre-care buffer — never to TradeTape8100,
    // the tape every lane's own features read (swaps, buy pressure, change, shape, the one-minute chart, buyer flow). 5.0.9244,
    // 3 h: launchTape unobserved on 338,042 of 427,132 feature evaluations, swaps on 248,268; meme families m1 empty 6,142 of
    // 7,579, flow unknown 6,725; MOONSHOT 1,052 evaluated -> 611 with features; PROJECT_SNIPER 238 -> 136. When a lane first
    // looks at a coin (ask / first cared print), the coin's own history from the phone's record is replayed into that tape —
    // history only (no live mark, no sniper wake), each print already witnessed, deduplicated by signature — off the tape's
    // thread. The lanes then grade the coin on everything it did since birth, not on the last five minutes.
    private const val HYDRATE_WINDOW_MS_9257 = 65L * 60_000L   // TradeTape8100's own window
    private const val HYDRATE_MAX_9257 = 800                    // TradeTape8100's own per-coin cap
    private const val HYDRATE_AGAIN_MS_9257 = 30L * 60_000L
    private val hydratedAt9257 = ConcurrentHashMap<String, Long>()
    private val hydratedMints9257 = AtomicLong(0L)
    private val hydratedPrints9257 = AtomicLong(0L)
    private val hydrateEmpty9257 = AtomicLong(0L)
    private val hydrateDeferred9320 = AtomicLong(0L)
    private val hydrateFailed9320 = AtomicLong(0L)
    private val hydrator9257 by lazy {
        java.util.concurrent.ThreadPoolExecutor(1, 1, 30L, java.util.concurrent.TimeUnit.SECONDS,
            java.util.concurrent.LinkedBlockingQueue<Runnable>(2_000)) { r -> Thread(r, "tape-hydrate-9257").apply { isDaemon = true } }.also { com.lifecyclebot.util.IdleThreads9728.release(it) }
            .apply { rejectedExecutionHandler = java.util.concurrent.ThreadPoolExecutor.AbortPolicy() }
    }
    private val hydration9320 by lazy { HistoryHydrationScheduler9320(
        completedAt = hydratedAt9257,
        due = ::hydrateDue9257,
        enqueue = { hydrator9257.execute(it) },
        read = ::replayHistory9257,
        failed = { hydrateFailed9320.incrementAndGet() },
    ) }

    /** Pure: is a hydration due for a coin last hydrated at [lastMs] ([null] = never)? */
    internal fun hydrateDue9257(lastMs: Long?, nowMs: Long): Boolean = lastMs == null || nowMs - lastMs >= HYDRATE_AGAIN_MS_9257

    /** Pure: may a stored print of feed [src] be replayed as a bonding-curve print? (curve feeds only; a pool print keeps its venue) */
    internal fun curveFeed9257(src: String): Boolean = src == SRC_HELIUS_CURVE_8354 || src == com.lifecyclebot.engine.truth.TradeTape8100.SRC_CURVE_8169

    private fun hydrate9257(mint: String, nowMs: Long) {
        if (!PumpCurveKeys7269.isPumpMint8658(mint)) return
        requestLocalHistory9877(mint, nowMs)
        // V5.0.9932 (R612) — the trades between the coin's chain birth and the first one this phone heard, read once from the free nodes
        try { com.lifecyclebot.engine.truth.ChainGap9932.request9932(mint, nowMs) } catch (_: Throwable) {}
    }

    /**
     * V5.0.9932 (R612) — one trade of a coin's gap (ChainGap9932: the curve's own program-emitted TradeEvent in a confirmed
     * transaction), taped as stored history exactly as a replayed curve print is: signature-deduplicated, history only.
     */
    internal fun gapPrint9932(ev: ChainLaunchFeed8179.TradeEvent8179, sig: String, nowMs: Long): Boolean {
        val mint = ev.mint
        if (sig.isBlank() || !PumpCurveKeys7269.isPumpMint8658(mint)) return false
        if (!(ev.sol > 0.0 && ev.tokens > 0.0 && ev.virtualSol > 0.0 && ev.virtualTokens > 0.0)) return false
        val priceSol = ev.virtualSol / ev.virtualTokens
        if (!priceSol.isFinite() || priceSol <= 0.0) return false
        val eventMs = PumpSwapTape8307.eventMs8307(ev.timestampSec, nowMs)
        if (eventMs <= 0L || eventMs > nowMs) return false
        // Not LaunchEvidence8136.noteSwap8136: that marks the coin as trading now. The gap ends before the first heard second.
        return com.lifecyclebot.engine.truth.TradeTape8100.note8285(
            mint, priceSol, ev.sol, ev.tokens, ev.isBuy, SRC_HELIUS_CURVE_8354,
            pool = com.lifecyclebot.engine.truth.TradeTape8100.VENUE_CURVE_8285, signature = sig,
            eventMs = eventMs, recvMs = nowMs, wallet = ev.user,
            priceBasis8750 = com.lifecyclebot.engine.truth.PrintWitness8750.Basis.RESERVES,
            witness8750 = com.lifecyclebot.engine.truth.PrintWitness8750.Verdict.WITNESSED, historyOnly8751 = true,
        )
    }

    // Also called for a qualified pool coin waiting for its own signed trades.
    // Same bounded worker, same per-mint cooldown; no provider requests.
    internal fun requestLocalHistory9877(mint: String, nowMs: Long) {
        if (!HeliusSolanaScope7819.isSolanaMint7819(mint)) return
        if (hydratedAt9257.size > 6_000) hydratedAt9257.entries.removeIf { nowMs - it.value > HYDRATE_AGAIN_MS_9257 }
        if (hydration9320.request(mint, nowMs) == HistoryHydrationScheduler9320.Admission.DEFERRED)
            hydrateDeferred9320.incrementAndGet()
    }

    private fun replayHistory9257(mint: String, nowMs: Long) {
        val rows = com.lifecyclebot.engine.truth.LaunchHour8628.history9257(mint, nowMs - HYDRATE_WINDOW_MS_9257, HYDRATE_MAX_9257)
            ?: throw IllegalStateException("launch history unavailable")
        if (rows.isEmpty()) { hydrateEmpty9257.incrementAndGet(); return }
        val n = replayStoredTrades9877(mint, rows, nowMs)
        hydratedMints9257.incrementAndGet(); hydratedPrints9257.addAndGet(n)
        // Data arrival, not a synthetic price move: re-read every gate on the coin's tape.
        if (n > 0L) try { com.lifecyclebot.engine.truth.ChartTurn9727.onTrade(mint, System.currentTimeMillis()) } catch (_: Exception) {}
    }

    /** The DB already stored the original venue. Do not relabel AMM swaps as curve
     * swaps, or borrow a later pool's identity for an old unknown-venue print. */
    internal fun replayVenue9877(mint: String, src: String, venue: String): String? =
        if (curveFeed9257(src)) com.lifecyclebot.engine.truth.TradeTape8100.VENUE_CURVE_8285
        else venue.takeIf { it != mint && HeliusSolanaScope7819.isSolanaMint7819(it) }

    internal fun replayStoredTrades9877(mint: String, rows: List<com.lifecyclebot.engine.truth.LaunchHour8628.Hist9257>, nowMs: Long): Long {
        var n = 0L
        for (h in rows) {
            val venue = replayVenue9877(mint, h.src, h.venue) ?: continue
            val curve = curveFeed9257(h.src)
            // Preserve the old curve-record compatibility; a new pool replay
            // requires its actual persisted receipt clock as well as its venue.
            val receipt = if (curve) maxOf(h.recvMs, h.t) else h.recvMs
            if (!(h.price.isFinite() && h.price > 0.0 && h.sol.isFinite() && h.sol > 0.0) ||
                h.sig.isBlank() || h.t !in 1L..nowMs || receipt !in h.t..nowMs) continue
            try {
                if (com.lifecyclebot.engine.truth.TradeTape8100.note8285(
                        mint, h.price, h.sol, h.sol / h.price, h.buy, h.src,
                        pool = venue, signature = h.sig,
                        eventMs = h.t, recvMs = receipt, wallet = h.wallet,
                        priceBasis8750 = if (curve) com.lifecyclebot.engine.truth.PrintWitness8750.Basis.RESERVES
                            else com.lifecyclebot.engine.truth.PrintWitness8750.Basis.TRADE_RATIO,
                        witness8750 = com.lifecyclebot.engine.truth.PrintWitness8750.Verdict.WITNESSED, historyOnly8751 = true,
                    )) n++
            } catch (_: Throwable) { /* one malformed stored print cannot stop the replay */ }
        }
        return n
    }

    /**
     * V5.0.9728 — is the free node already bringing [mint]'s trades? Its program stream carries every bonding-curve trade, so while
     * it delivers and has brought this coin's in the last [FREE_CARRIED_MS_9728], the same coin's own Helius streams are second
     * copies: 109,181 per-coin messages (123 MB) in 16 minutes beside it on the report of 25 Dec. A coin on a pool is never carried.
     */
    fun carriedFree9728(mint: String, nowMs: Long): Boolean =
        FreeTape9725.carries(nowMs) && PumpCurveKeys7269.isPumpMint8658(mint) && !PumpFunWS.pumpSwapMint8307(mint) &&
            recentPrints9260(mint, nowMs, FREE_CARRIED_MS_9728) > 0
    private const val FREE_CARRIED_MS_9728 = 5L * 60_000L

    /** V5.0.9260 — executed prints of [mint] the phone saw in the last [windowMs]: the lanes' tape (a watched coin) or the pre-care buffer. */
    fun recentPrints9260(mint: String, nowMs: Long, windowMs: Long): Int {
        val tape = try { com.lifecyclebot.engine.truth.TradeTape8100.executedCount8287(mint, nowMs, windowMs) } catch (_: Throwable) { null } ?: 0
        val pre = synchronized(precareLock8751) { precare8751[mint]?.count { nowMs - it.eventMs in 0L..windowMs } ?: 0 }
        return maxOf(tape, pre)
    }

    fun hydrateLine9257(): String = "tapeHydrate9257{coins=${hydratedMints9257.get()} prints=${hydratedPrints9257.get()} " +
        "noHistory=${hydrateEmpty9257.get()} deferred9320=${hydrateDeferred9320.get()} failed9320=${hydrateFailed9320.get()} queued=${try { hydrator9257.queue.size } catch (_: Throwable) { 0 }} rule=when a lane first looks " +
        "at a pump.fun coin its whole witnessed history on this phone (launch-hour record, 65 min, 800 prints) is replayed into the " +
        "lanes' tape (history only, signature-deduplicated) so its features read everything the coin did}"

    /** Historical delivery updates the tape, not live marks, sniper triggers or subscription readiness. */
    private fun replayPrecare8751(mint: String, nowMs: Long) {
        hydrate9257(mint, nowMs)   // V5.0.9257 — the coin's whole witnessed history first; the pre-care buffer dedups against it
        val saved = synchronized(precareLock8751) { precare8751.remove(mint)?.toList() ?: emptyList() }
        for (p in saved) {
            if (nowMs - p.receivedMs !in 0L..PRECARE_TTL_MS_8751) continue
            try {
                val ev = p.ev
                val key = com.lifecyclebot.engine.truth.LaunchEvidence8136.dedupKey8136(mint, p.signature,
                    ev.user, ev.isBuy, ev.sol, ev.virtualSol, ev.virtualTokens)
                if (!com.lifecyclebot.engine.truth.LaunchEvidence8136.noteSwap8136(mint, key)) continue
                if (com.lifecyclebot.engine.truth.TradeTape8100.note8285(
                        mint, p.priceSol, ev.sol, ev.tokens, ev.isBuy, SRC_HELIUS_CURVE_8354,
                        pool = com.lifecyclebot.engine.truth.TradeTape8100.VENUE_CURVE_8285, signature = p.signature,
                        eventMs = p.eventMs, recvMs = p.receivedMs, wallet = ev.user,
                        priceBasis8750 = com.lifecyclebot.engine.truth.PrintWitness8750.Basis.RESERVES,
                        witness8750 = p.witness, historyOnly8751 = true,
                    )) precareReplayed8751.incrementAndGet()
            } catch (_: Throwable) { /* a malformed old print cannot stop the new live feed */ }
        }
    }


    /**
     * One decoded pump.fun TradeEvent of transaction [sig]: filtered, then written exactly as a PumpPortal trade frame is.
     * Returns true when the print was kept and taped.
     */
    fun onTradeEvent8354(ev: ChainLaunchFeed8179.TradeEvent8179, sig: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val mint = ev.mint
        LaunchTraded9726.traded(mint, nowMs)
        if (dropMayhem9726(mint, ev.mayhem9726)) { dropped.incrementAndGet(); return false }   // V5.0.9726 — banned: read no further
        var lap9209 = System.nanoTime()   // V5.0.9209 — each step of a print's path on this thread is timed (FanoutClock9209); measured only
        // A decoded pump.fun-shaped event is not authority to apply its invariant to a non-pump launchpad.
        if (!PumpCurveKeys7269.isPumpMint8658(mint)) { dropped.incrementAndGet(); return false }
        if (mint.isBlank() || !(ev.sol.isFinite() && ev.sol > 0.0 && ev.tokens.isFinite() && ev.tokens > 0.0 &&
                ev.virtualSol.isFinite() && ev.virtualSol > 0.0 && ev.virtualTokens.isFinite() && ev.virtualTokens > 0.0)) {
            bad8952(if (!(ev.sol > 0.0)) "ZERO_QUOTE" else if (!(ev.tokens > 0.0)) "ZERO_TOKENS" else "ZERO_RESERVES"); return false
        }
        // Validate the derived price before touching reserves or any voter-facing market evidence. Even two positive,
        // individually finite reserves can overflow their ratio; such a frame must not hydrate a mint.
        val priceSol = ev.virtualSol / ev.virtualTokens
        if (!priceSol.isFinite() || priceSol <= 0.0) { bad8952("PRICE"); return false }
        // V5.0.8841: the reserves and actual executed token quantity must agree
        // BEFORE writing the new price as its own reference. Prevent a bad-decimal
        // decode or a duplicate provider frame from poisoning the shared curve.
        if (com.lifecyclebot.engine.truth.PrintWitness8750.verdict8750(
                priceSol, ev.sol, ev.tokens, null, com.lifecyclebot.engine.truth.PrintWitness8750.Basis.RESERVES,
            ) != com.lifecyclebot.engine.truth.PrintWitness8750.Verdict.RESERVES) {
            bad8952("EXEC_VS_RESERVES_" + ev.quote8952); return false
        }
        if (com.lifecyclebot.engine.truth.TradeTape8100.duplicateSignedLaunch8841(mint, sig, ev.isBuy, priceSol)) {
            duplicates.incrementAndGet(); return false
        }
        // V5.0.8475 — the curve's reserves are written for EVERY decoded trade, before the care filter: they are the price,
        // real SOL and liquidity tick of that coin (bounded store, 60-min TTL). 8471 dropped 1,828 of 2,368 decoded prints
        // and their reserves with them, while the labeler lost 1,519 marks for want of a source.
        // V5.0.9108 — the curve's token side, the same for every quote asset (progress, multiple to completion)
        try { com.lifecyclebot.engine.truth.CurveProgress9108.note9108(mint, ev.virtualTokens, ev.realTokens, PumpSwapTape8307.eventMs8307(ev.timestampSec, nowMs), receivedMs = nowMs) } catch (_: Throwable) {}
        // V5.0.9106 — a paired curve's event states its own virtual and real reserves, already valued in SOL at its quote
        //    asset's chain rate: filed as the curve's reading (the 30-SOL arithmetic of a frame never runs on it)
        // V5.0.9729 — the trade's own chain second, and only when nothing later is known about this curve (0 = older)
        // V5.0.9918 (R607) — the event's own reserves at its own chain second go into the coin's record first
        try {
            com.lifecyclebot.engine.truth.CurveReserves7951.noteChainReserves9918(mint, ev.virtualSol, ev.virtualTokens,
                if (ev.quote8952 != QuoteTruth8952.SOL || ev.mayhem9726 == true) ev.realSol else Double.NaN,
                PumpSwapTape8307.eventMs8307(ev.timestampSec, nowMs), converted9106 = ev.quote8952 != QuoteTruth8952.SOL)
        } catch (_: Throwable) {}
        val tradeAt9729 = com.lifecyclebot.engine.truth.CurveReserves7951.tradeAt9729(mint, PumpSwapTape8307.eventMs8307(ev.timestampSec, nowMs), nowMs)
        if (tradeAt9729 > 0L) try {
            if (ev.quote8952 != QuoteTruth8952.SOL && ev.realSol.isFinite() && ev.realSol >= 0.0)
                com.lifecyclebot.engine.truth.CurveReserves7951.noteAccount7951(mint, ev.virtualSol, ev.virtualTokens, ev.realSol, tradeAt9729, converted9106 = true, byTrade9729 = true)
            // V5.0.9726 — a held Mayhem coin's real SOL is what the event states, never its rewritten virtual side less 30
            else if (ev.mayhem9726 == true && ev.realSol.isFinite() && ev.realSol >= 0.0)
                com.lifecyclebot.engine.truth.CurveReserves7951.noteAccount7951(mint, ev.virtualSol, ev.virtualTokens, ev.realSol, tradeAt9729, byTrade9729 = true)
            else com.lifecyclebot.engine.truth.CurveReserves7951.noteFrame7951(mint, ev.virtualSol, ev.virtualTokens, tradeAt9729, byTrade9729 = true)
        } catch (_: Throwable) {}
        // V5.0.8859 — does this print start where the coin's last one ended? (the curve's own proof of a quiet stretch; measured)
        try {
            com.lifecyclebot.engine.truth.CurveContinuity8859.onFrame8859(mint, PumpSwapTape8307.eventMs8307(ev.timestampSec, nowMs),
                ev.virtualSol, ev.virtualTokens, ev.sol, ev.tokens, ev.isBuy)
        } catch (_: Throwable) {}
        // V5.0.8750 — the program-wide stream's continuity: a quiet curve's last price stands only while it has no gap
        if (source == Source8354.HELIUS_PROGRAM) try { com.lifecyclebot.engine.truth.QuietCurve8750.noteProgramPrint8750(nowMs) } catch (_: Throwable) {}
        // V5.0.9515 — a chain second ahead of this clock within TradeTape8100.FUTURE_STAMP_TOL_MS_9515 is taken at receipt
        val eventMs8748 = com.lifecyclebot.engine.truth.TradeTape8100.admitStamp9515(PumpSwapTape8307.eventMs8307(ev.timestampSec, nowMs), nowMs)
        if (eventMs8748 < 0L) { bad8952("FUTURE_STAMP_9515"); return false }
        com.lifecyclebot.engine.truth.FanoutClock9209.lap(com.lifecyclebot.engine.truth.FanoutClock9209.PRE, lap9209)
        // V5.0.8748 / 8750 — every decoded pump.fun print, before the care filter, becomes launch evidence (history + sniper)
        // through the one witnessed route; the verdict travels with the print into the tape below.
        val witness8750 = try {
            com.lifecyclebot.engine.truth.TradeTape8100.launchEvidence8750(mint, priceSol, ev.sol, ev.tokens, ev.isBuy, SRC_HELIUS_CURVE_8354,
                sig.trim(), eventMs8748, nowMs, com.lifecyclebot.engine.truth.PrintWitness8750.Basis.RESERVES, wallet = ev.user, venue = com.lifecyclebot.engine.truth.TradeTape8100.VENUE_CURVE_8285)
        } catch (_: Throwable) { com.lifecyclebot.engine.truth.PrintWitness8750.Verdict.UNWITNESSED }
        lap9209 = System.nanoTime()   // the witnessed route above times its own steps
        if (witness8750 == com.lifecyclebot.engine.truth.PrintWitness8750.Verdict.OUT_OF_BAND) { bad8952("OUT_OF_BAND"); return false }
        if (source == Source8354.HELIUS_PROGRAM) lastProgramPrintAt8751 = nowMs
        if (!cares8354(mint, nowMs)) {
            // V5.0.8798 — an unwatched launch still builds its launch tape from birth (crowd, dev sell, peak, low): the
            // learners and the launch promotion read it the moment a desk looks. Watched mints reach it via PumpFunWS only.
            try { com.lifecyclebot.engine.market.LaunchTape7921.onProgramPrint8798(mint, ev.user, ev.sol, ev.isBuy, priceSol, eventMs8748) } catch (_: Throwable) {}
            bufferPrecare8751(ev, sig.trim(), priceSol, eventMs8748, nowMs, witness8750)
            com.lifecyclebot.engine.truth.FanoutClock9209.lap(com.lifecyclebot.engine.truth.FanoutClock9209.CARE, lap9209)
            dropped.incrementAndGet(); return false
        }
        replayPrecare8751(mint, nowMs)
        lap9209 = com.lifecyclebot.engine.truth.FanoutClock9209.lap(com.lifecyclebot.engine.truth.FanoutClock9209.CARE, lap9209)
        val key = com.lifecyclebot.engine.truth.LaunchEvidence8136.dedupKey8136(mint, sig, ev.user, ev.isBuy, ev.sol, ev.virtualSol, ev.virtualTokens)
        if (!com.lifecyclebot.engine.truth.LaunchEvidence8136.noteSwap8136(mint, key)) { duplicates.incrementAndGet(); return false }
        try { CurveFees9106.note9106(mint, ev.quote8952, ev.fees9106) } catch (_: Throwable) {}   // V5.0.9106 — the fee this trade states it paid
        kept.incrementAndGet()   // V5.0.8356 — a kept print is one that passed the dedup, not one that merely passed the filter
        // The mark (band entry, position mark, candles) and the detail (launch tape, candles) PumpFunWS's frame fires.
        val mcapSol = com.lifecyclebot.engine.truth.MintSupply8418.capSolOrZero8418(mint, priceSol)   // V5.0.8418 — verified supply x print; 0 = unknown (was x 1e9)
        val taped = try {
            com.lifecyclebot.engine.truth.TradeTape8100.note8285(
                mint, priceSol, ev.sol, ev.tokens, ev.isBuy, SRC_HELIUS_CURVE_8354,
                pool = com.lifecyclebot.engine.truth.TradeTape8100.VENUE_CURVE_8285, signature = sig,
                eventMs = eventMs8748, recvMs = nowMs,
                wallet = ev.user,
                priceBasis8750 = com.lifecyclebot.engine.truth.PrintWitness8750.Basis.RESERVES, witness8750 = witness8750,
            )
        } catch (_: Throwable) { false }
        lap9209 = com.lifecyclebot.engine.truth.FanoutClock9209.lap(com.lifecyclebot.engine.truth.FanoutClock9209.TAPE, lap9209)
        if (taped) {
            // No second scanner/decision price for a signed print the tape refused.
            // V5.0.8952 — a non-SOL curve's "SOL in the curve" is its real quote reserves in SOL over the 30-SOL convention the
            // consumers subtract (they read raised = vSol - 30); its virtual reserves are not a 30-SOL curve's
            val vSolIn8952 = if (ev.quote8952 == QuoteTruth8952.SOL) ev.virtualSol
                else (if (ev.realSol.isFinite() && ev.realSol >= 0.0) ev.realSol else 0.0) + PumpFunWS.PUMP_INITIAL_VIRTUAL_SOL_7744
            try { PumpFunWS.emitHeliusCurve8354(mint, priceSol, mcapSol, ev.isBuy, ev.user, ev.sol, vSolIn8952, tradeAt9729) } catch (_: Throwable) {}
            heliusPrints.incrementAndGet()
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc(if (ev.isBuy) "CURVE_TAPE_PRINT_BUY_8354" else "CURVE_TAPE_PRINT_SELL_8354") } catch (_: Throwable) {}
        }
        com.lifecyclebot.engine.truth.FanoutClock9209.lap(com.lifecyclebot.engine.truth.FanoutClock9209.MARKS, lap9209)
        return taped
    }

    internal const val CREATE_LINE_PREFIX_8840 = "Program data: G3KpTd7r"

    /** V5.0.8840 — every pump.fun CreateEvent in one transaction's logs names its creator (LaunchFacts8840). */
    internal fun creates8840(logs: List<String>, sig: String, nowMs: Long): Int = creates9728(PumpTx9728.of(logs, sig), nowMs)

    /** V5.0.9105 — a CreateEvent the pump.fun program emitted is a pump.fun coin whatever its address ([PumpTx9728.creates] holds only those). */
    private fun creates9728(tx: PumpTx9728, nowMs: Long): Int {
        var n = 0
        for (ev in tx.creates) {
            if (!PumpCurveKeys7269.isPumpMint8658(ev.mint))
                try { PumpMints9105.confirm9105(ev.mint, "PROGRAM_CREATE") } catch (_: Throwable) {}
            if (!PumpCurveKeys7269.isPumpMint8658(ev.mint)) continue
            // V5.0.9726 — a Mayhem coin is banned from its launch message on: nothing about it is recorded
            ev.mayhem9726?.let { MayhemMark9726.note(ev.mint, it, nowMs) }
            if (ev.mayhem9726 == true) continue
            // V5.0.9940 (R615) — the supply the program stated at birth: the coin's cap is readable from its first trade
            try { com.lifecyclebot.engine.truth.MintSupply8418.fromCreateEvent9940(ev.mint, ev.supply9723, nowMs)?.let { com.lifecyclebot.engine.truth.MintSupply8418.accept8418(it) } } catch (_: Throwable) {}
            LaunchTraded9726.launched(ev.mint, tradedAtBirth = tx.trades.any { it.mint == ev.mint }, nowMs = nowMs)
            // V5.0.8952 — a coin born on a USDC or pump.fun-coin quote is never read on the 30-SOL curve
            QuoteTruth8952.kind8952(ev.quoteMint8952).let { k -> if (k != QuoteTruth8952.SOL) QuoteTruth8952.noteNonSol8952(ev.mint, k, Double.NaN, nowMs) }
            QuoteTruth8952.notePair9106(ev.mint, ev.quoteMint8952)   // V5.0.9106 — the coin's quote asset by its own mint, from birth
            // V5.0.9890 (R700) — the curve's token side as it was born: a paired coin's price stands only while tokens remain, and
            //    29 Dec 04:46 3jJW4yw9 (PUMP-quoted) was promoted twice and ended NO_PRICE both times with no trade yet to say so.
            //    The creator's own buy in the same transaction states the reading after it, so it is left to that trade.
            if (tx.trades.none { it.mint == ev.mint }) try {
                com.lifecyclebot.engine.truth.CurveProgress9108.note9108(ev.mint, ev.virtualTokens9723, ev.realTokens9890,
                    PumpSwapTape8307.eventMs8307(ev.timestampSec, nowMs), receivedMs = nowMs)
            } catch (_: Throwable) {}
            try { com.lifecyclebot.engine.truth.LaunchFacts8840.onCreate8840(ev.mint, ev.creator, tx.sig.trim(), nowMs, chainSecond = ev.timestampSec) } catch (_: Throwable) {}
            // V5.0.9079 — the program tape's CreateEvent is the launch's birth, witnessed as directly as a PumpPortal create
            // frame (the 12:18 run: 556 PumpPortal creates in 88 min against ~10 tape births a minute; a coin born on the tape
            // read NATIVE_AGE_UNOBSERVED_DEFER in every lane until a hydrator walked its history)
            // superseded by V5.0.9465 — noteCreateFrame8144(ev.mint, nowMs) dated the mint from delayed receipt.
            // The decoded program timestamp dates birth; nowMs still owns hearing and delivery. Old layouts keep fallback.
            try { com.lifecyclebot.engine.truth.AdmissionBirth8144.noteCreateFrame8144(ev.mint, nowMs, ev.timestampSec) } catch (_: Throwable) {}
            try { PumpDataCost9513.heard9513(ev.mint, PumpDataCost9513.Heard9513.TAPE, nowMs) } catch (_: Throwable) {}   // V5.0.9513
            n++
        }
        return n
    }

    /**
     * The TradeEvents in one transaction's log lines (pure without [sig]). V5.0.9515 — with the transaction's [sig], a trade
     * on a paired curve whose quote has no rate yet is kept (PumpSwapTape8307.bufferPaired9515) and replayed as history.
     */
    internal fun tradesInLogs8354(logs: List<String>, sig: String = "", nowMs: Long = 0L): List<ChainLaunchFeed8179.TradeEvent8179> =
        trades9728(PumpTx9728.of(logs, sig), nowMs)

    private fun trades9728(tx: PumpTx9728, nowMs: Long): List<ChainLaunchFeed8179.TradeEvent8179> {
        val out = ArrayList<ChainLaunchFeed8179.TradeEvent8179>(tx.trades.size)
        for (t in tx.trades) {
            val ev = try { ChainLaunchFeed8179.decodeTradeEvent8179(t.bytes) } catch (_: Throwable) { null }
            // a trade whose quote asset has no price yet is not taped, but the program still named its coin
            if (ev == null && tx.sig.isNotBlank()) {
                ChainLaunchFeed8179.pairedQuote9515(t.bytes)?.let { quote -> PumpSwapTape8307.bufferPaired9515(quote, t.bytes, tx.sig.trim(), nowMs) }
                LaunchTraded9726.traded(t.mint, nowMs)
            }
            if (t.emitted == true) try { PumpMints9105.confirm9105(t.mint, "PROGRAM_TRADE") } catch (_: Throwable) {}
            if (ev != null) out.add(ev)
        }
        if (tx.sig.isNotBlank()) replayPaired9515(nowMs)
        return out
    }

    /** V5.0.9728 — one transaction, whichever stream brought it: its creates, then its trades. Returns the prints taped. */
    private fun tape9728(tx: PumpTx9728, nowMs: Long): Int {
        creates9728(tx, nowMs)   // V5.0.8840 — the creator, before the create transaction's own buy is taped
        return trades9728(tx, nowMs).count { onTradeEvent8354(it, tx.sig, nowMs) }
    }

    /** V5.0.9515 — kept paired trades whose quote now has a rate: decoded at that rate and taped as history (never live). */
    private fun replayPaired9515(nowMs: Long) {
        try { PumpSwapTape8307.warmQuotes9726(nowMs) } catch (_: Throwable) {}   // V5.0.9726 — active quote assets are re-read before their rate lapses
        val due = try { PumpSwapTape8307.duePaired9515(nowMs) } catch (_: Throwable) { emptyList() }
        for ((rate, kept) in due) for (p in kept) try {
            val ev = ChainLaunchFeed8179.decodeTradeEvent8952(p.bytes, replay9515 = true) { rate } ?: continue
            // V5.0.10018 (R420) — a kept paired trade priced within the quote rate's own 60 s of its chain second is a live trade,
            //    taped by the one live path at its true lateness; only an older one is history
            val live = PumpSwapTape8307.replayLive10018(PumpSwapTape8307.eventMs8307(ev.timestampSec, nowMs), nowMs)
            val taped = if (live) onTradeEvent8354(ev, p.sig, nowMs) else historyPrint9515(ev, p.sig, p.receivedMs, nowMs)
            if (taped) PumpSwapTape8307.notePairedReplayed9515(live)
        } catch (_: Throwable) { /* one malformed kept trade cannot stop the others */ }
    }

    /** One replayed paired trade, history only: a watched coin's tape, else the pre-care buffer (as a live print would go). */
    private fun historyPrint9515(ev: ChainLaunchFeed8179.TradeEvent8179, sig: String, receivedMs: Long, nowMs: Long): Boolean {
        val mint = ev.mint
        if (sig.isBlank() || !PumpCurveKeys7269.isPumpMint8658(mint)) return false
        if (!(ev.sol > 0.0 && ev.tokens > 0.0 && ev.virtualSol > 0.0 && ev.virtualTokens > 0.0)) return false
        val priceSol = ev.virtualSol / ev.virtualTokens
        if (!priceSol.isFinite() || priceSol <= 0.0) return false
        val eventMs = com.lifecyclebot.engine.truth.TradeTape8100.admitStamp9515(PumpSwapTape8307.eventMs8307(ev.timestampSec, receivedMs), receivedMs)
        if (eventMs <= 0L) return false
        if (!cares8354(mint, nowMs)) {
            val w = com.lifecyclebot.engine.truth.PrintWitness8750.check8750(mint, priceSol, ev.sol, ev.tokens, eventMs, receivedMs,
                com.lifecyclebot.engine.truth.PrintWitness8750.Basis.RESERVES, SRC_HELIUS_CURVE_8354, sig, ev.user)
            if (w == com.lifecyclebot.engine.truth.PrintWitness8750.Verdict.OUT_OF_BAND) return false
            bufferPrecare8751(ev, sig, priceSol, eventMs, receivedMs, w)
            return true
        }
        val key = com.lifecyclebot.engine.truth.LaunchEvidence8136.dedupKey8136(mint, sig, ev.user, ev.isBuy, ev.sol, ev.virtualSol, ev.virtualTokens)
        if (!com.lifecyclebot.engine.truth.LaunchEvidence8136.noteSwap8136(mint, key)) return false
        return com.lifecyclebot.engine.truth.TradeTape8100.note8285(
            mint, priceSol, ev.sol, ev.tokens, ev.isBuy, SRC_HELIUS_CURVE_8354,
            pool = com.lifecyclebot.engine.truth.TradeTape8100.VENUE_CURVE_8285, signature = sig,
            eventMs = eventMs, recvMs = receivedMs, wallet = ev.user,
            priceBasis8750 = com.lifecyclebot.engine.truth.PrintWitness8750.Basis.RESERVES, historyOnly8751 = true,
        )
    }

    /**
     * V5.0.9105 — Pure: the indexes of the `Program data:` lines the pump.fun bonding-curve program itself emitted, read from
     * the log's invoke stack ("Program <id> invoke [n]" pushes, "Program <id> success" / "failed" pops; a data line belongs
     * to the program on top). A line is never vouched for when the stack cannot say (a truncated log).
     */
    internal fun pumpEmitted9105(logs: List<String>): Set<Int> {
        val stack = ArrayList<String>(4)
        val out = HashSet<Int>(2)
        for ((i, raw) in logs.withIndex()) {
            val l = raw.trim()
            when {
                l.startsWith("Program data:") -> if (stack.lastOrNull() == PUMP_PROGRAM_8354) out.add(i)
                l.startsWith("Program ") && l.contains(" invoke [") -> stack.add(l.removePrefix("Program ").substringBefore(' '))
                l.startsWith("Program ") && (l.endsWith(" success") || l.contains(" failed")) -> {
                    val id = l.removePrefix("Program ").substringBefore(' ')
                    val at = stack.lastIndexOf(id)
                    if (at >= 0) while (stack.size > at) stack.removeAt(stack.size - 1)
                }
                l.startsWith("Log truncated") -> stack.clear()
            }
        }
        return out
    }

    private fun isNull(o: Any?): Boolean = o == null || o == JSONObject.NULL

    /**
     * HeliusEnhancedWS: one transaction of the program subscription (full; V5.0.8829 base64-encoded: only the signature,
     * meta.err and meta.logMessages are read, and those stay JSON). Returns prints taped. Never throws.
     */
    fun onEnhancedTx8354(result: JSONObject, nowMs: Long = System.currentTimeMillis()): Int = try {
        val sig = result.optString("signature", "")
        val wrapper = result.optJSONObject("transaction")
        val meta = wrapper?.optJSONObject("meta") ?: result.optJSONObject("meta")
        if (meta == null || sig.isBlank() || !isNull(meta.opt("err"))) { failedTx.incrementAndGet(); enhFailed8829.incrementAndGet(); 0 }
        else {
            val arr = meta.optJSONArray("logMessages")
            val logs = ArrayList<String>(arr?.length() ?: 0)
            if (arr != null) for (i in 0 until arr.length()) logs.add(arr.optString(i, ""))
            tape9728(PumpTx9728.of(logs, sig), nowMs)
        }
    } catch (_: Throwable) { 0 }

    // ── logs transport over HeliusSocketShare8191 ──

    private fun installShare() {
        if (shareInstalled) return
        synchronized(this) {
            if (shareInstalled) return
            shareInstalled = true
            HeliusSocketShare8191.router8354 = { text -> route(text) }
            HeliusSocketShare8191.onChange8354 = { attached ->
                logsSubId = -1L; logsReqId = -1; logsPending.clear()
                eaSubId9513 = -1L; eaReqId9513 = -1; eaPending9513.clear()   // V5.0.9513 — a new socket has neither subscription
                if (attached && logsWanted) setLogs(true)
            }
        }
    }

    private fun setLogs(on: Boolean) {
        val was = logsWanted
        logsWanted = on
        // V5.0.9513 — which mention(s) the logs transport subscribes: the program (as before), the event authority once a
        // side-by-side trial proved it carries the same events for fewer bytes, or both while a trial runs. A subscription is
        // released only once the server acknowledged it (a pending one is released on the next sync).
        val (wantProgram, wantEa) = PumpDataCost9513.mentions9513(on, logsSubId >= 0L, eaSubId9513 >= 0L)
        if (wantProgram && (logsSubId < 0L && logsReqId < 0)) sendLogsSubscribe()
        else if (!on && was) sendLogsUnsubscribe()
        else if (on && !wantProgram && logsSubId >= 0L) sendLogsUnsubscribe()
        if (wantEa && eaSubId9513 < 0L && eaReqId9513 < 0) sendEaSubscribe9513()
        else if (!wantEa && (eaSubId9513 >= 0L || (!on && eaReqId9513 >= 0))) sendEaUnsubscribe9513()
    }

    private fun sendEaSubscribe9513() {
        if (!HeliusSocketShare8191.attached8191()) return
        val id = nextLogsId.getAndIncrement()
        eaReqId9513 = id
        eaPending9513[id] = true
        val sent = HeliusSocketShare8191.send8191(JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", "logsSubscribe")
            .put("params", JSONArray().put(JSONObject().put("mentions", JSONArray().put(PumpRoute9118.PUMP_EVENT_AUTHORITY_9118)))
                .put(JSONObject().put("commitment", "processed"))).toString())
        if (!sent) { eaReqId9513 = -1; eaPending9513.remove(id) }
    }

    private fun sendEaUnsubscribe9513() {
        val sub = eaSubId9513
        eaSubId9513 = -1L; eaReqId9513 = -1; eaPending9513.clear()
        if (sub < 0L) return
        val id = nextLogsId.getAndIncrement()
        eaPending9513[id] = false
        HeliusSocketShare8191.send8191(JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", "logsUnsubscribe")
            .put("params", JSONArray().put(sub)).toString())
    }

    /** V5.0.9513 — the event-authority subscription's replies (true when [rid] was one of its requests). */
    private fun routeEaReply9513(rid: Long, text: String): Boolean {
        if (rid > Int.MAX_VALUE || !eaPending9513.containsKey(rid.toInt())) return false
        val subscribe = eaPending9513.remove(rid.toInt()) ?: return true
        if (subscribe && rid.toInt() == eaReqId9513) {
            val o = try { JSONObject(text) } catch (_: Throwable) { null }
            val r = o?.opt("result")
            eaReqId9513 = -1
            if (r is Number) eaSubId9513 = r.toLong()
            else {
                ErrorLogger.warn(TAG, "event-authority logsSubscribe refused code=${o?.optJSONObject("error")?.optInt("code", 0) ?: 0}; program mention carries on")
                PumpDataCost9513.eaRefused9513()
            }
        }
        return true
    }

    /** V5.0.9513 — PumpDataCost9513's per-launch line: the program tape's bytes today. */
    internal fun bytesToday9513(): Long = bytesToday.get()

    private fun sendLogsSubscribe() {
        if (!HeliusSocketShare8191.attached8191()) return
        val id = nextLogsId.getAndIncrement()
        logsReqId = id
        logsPending[id] = true
        val sent = HeliusSocketShare8191.send8191(JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", "logsSubscribe")
            .put("params", JSONArray().put(JSONObject().put("mentions", JSONArray().put(PUMP_PROGRAM_8354)))
                .put(JSONObject().put("commitment", "processed"))).toString())
        if (!sent) { logsReqId = -1; logsPending.remove(id) }
    }

    private fun sendLogsUnsubscribe() {
        val sub = logsSubId
        logsSubId = -1L; logsReqId = -1; logsPending.clear()
        if (sub < 0L) return
        val id = nextLogsId.getAndIncrement()
        logsPending[id] = false
        HeliusSocketShare8191.send8191(JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", "logsUnsubscribe")
            .put("params", JSONArray().put(sub)).toString())
    }

    /** HeliusWebSocket's reader (via the share): claim the replies to this tape's requests and its own notifications. */
    private fun route(text: String): Boolean {
        val rid = HeliusSocketShare8191.replyId8191(text)
        if (rid != null) {
            if (routeEaReply9513(rid, text)) return true   // V5.0.9513 — the event-authority subscription's own replies
            if (rid > Int.MAX_VALUE || !logsPending.containsKey(rid.toInt())) return false
            val subscribe = logsPending.remove(rid.toInt()) ?: return true
            if (subscribe && rid.toInt() == logsReqId) {
                val o = try { JSONObject(text) } catch (_: Throwable) { null }
                val r = o?.opt("result")
                logsReqId = -1
                if (r is Number) logsSubId = r.toLong()
                else {
                    val e = o?.optJSONObject("error")
                    // A socket can be healthy while this particular subscription is forbidden. Give the per-mint /
                    // enhanced route a chance on the next sync instead of retrying a rejected subscribe every 10 s.
                    logsRefusedUntilMs8509 = System.currentTimeMillis() + 60_000L
                    // The provider's free-form error description can echo a URL or key; log only its numeric code.
                    ErrorLogger.warn(TAG, "program logsSubscribe refused code=${e?.optInt("code", 0) ?: 0}; retry in 60s, use alternate tape")
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CURVE_TAPE_LOGS_SUB_ERROR_8354") } catch (_: Throwable) {}
                }
            }
            return true
        }
        val sub = logsSubId
        val eaSub = eaSubId9513
        if (sub < 0L && eaSub < 0L) return false
        val sid = HeliusSocketShare8191.subscriptionId8191(text) ?: return false
        val fromEa = eaSub >= 0L && sid == eaSub
        if (sid != sub && !fromEa) return false
        val nowMs = System.currentTimeMillis()
        // V5.0.9513 — one mention feeds the tape; while a trial runs the other is measured only (signatures and bytes)
        PumpDataCost9513.noteTrialFrame9513(text, fromEa, nowMs)
        val feedEa = eaSub >= 0L && (PumpDataCost9513.feed9513() == PumpDataCost9513.Mention9513.EVENT_AUTHORITY || sub < 0L)
        if (fromEa != feedEa) {
            PumpDataCost9513.noteMeasuredOnly9513(text.length)
            try { DataBudget9369.noteProgramTape9429(text.length.toLong(), nowMs) } catch (_: Throwable) {}
            return true
        }
        PumpDataCost9513.eventless9513(text)
        noteBytes8354(text.length, viaLogs = true)
        enqueueLogs9247(text, System.currentTimeMillis())
        return true
    }

    // ── V5.0.9247 §THE_SOCKET_READER_ONLY_READS ─────────────────────────────────────────────────────────────────────────
    // 4 Dec 15:48 report (5.0.9246, the program tape on logs): 12,698 logs frames in 340 s, prints behind the chain
    // <2 s=281, 20-60 s=1,024 of 1,794; the standard socket's own reader parsed every frame and ran the whole tape on it
    // (TradeTape8100's fan-out), so the next frame — and the socket's pong — waited behind that work (OkHttp reads the pong
    // on the same thread). A logs frame is now handed over at arrival (V5.0.9728: its event lines only, to its coin's ordered
    // lane); the reader goes straight back to the socket. The wait in the hand-off is measured apart from the work, so the report tells network lag from tape lag.
    // A print's receive time stays the time its work starts (what the bot can act on). The queue is bounded: past
    // [LOGS_QUEUE_CAP_9247] frames the oldest is dropped and counted. Capacity alone does not prove a frame stale;
    // valid-print coverage under overload remains an explicit runtime acceptance check.
    internal const val LOGS_QUEUE_CAP_9247 = 4_096
    internal const val PROGRAM_DATA_9420 = "Program data: "
    private class Queued9728(val tx: PumpTx9728, val arrivedMs: Long)
    internal class ParsedLogsFrame9654(val sig: String, val logs: ArrayList<String>)
    private val noEventFrames9420 = AtomicLong(0L)
    private val logsDropped9247 = AtomicLong(0L)
    // V5.0.9728 — ordered per coin, on [TAPE_LANES_9728] threads; the cap counts transactions of a few hundred bytes, not whole frames
    internal const val TAPE_LANES_9728 = 3
    private val lanes9728 = CoinLanes9728<Queued9728>("curve-tape", TAPE_LANES_9728, LOGS_QUEUE_CAP_9247, { logsDropped9247.incrementAndGet() }, ::onQueued9728)
    private val logsWaitHist9247 = java.util.concurrent.atomic.AtomicLongArray(WAIT_EDGES_MS_9247.size + 1)

    /**
     * V5.0.9654 — zero-DOM extractor for standard Solana logsNotification JSON frames (no JSONObject/HashMap/JSONArray).
     * Returns null when the frame has unexpected escaping/format so caller falls back to NetParseGuard8305.parseObject8305.
     */
    internal fun parseLogsFrame9654(text: String): ParsedLogsFrame9654? {
        if (!text.contains("\"err\":null")) return null
        val sigKey = text.indexOf("\"signature\":\"")
        if (sigKey < 0) return null
        val sigStart = sigKey + 13
        val sigEnd = text.indexOf('"', sigStart)
        if (sigEnd <= sigStart) return null
        val sig = text.substring(sigStart, sigEnd)
        if (sig.indexOf('\\') >= 0) return null
        val logsKey = text.indexOf("\"logs\":[", sigEnd)
        val logsStartKey = if (logsKey >= 0) logsKey else text.indexOf("\"logs\":[")
        if (logsStartKey < 0) return null
        var pos = logsStartKey + 8
        val len = text.length
        val logs = ArrayList<String>(24)
        while (pos < len) {
            while (pos < len && (text[pos] == ' ' || text[pos] == '\n' || text[pos] == '\r' || text[pos] == '\t' || text[pos] == ',')) pos++
            if (pos >= len) return null
            val ch = text[pos]
            if (ch == ']') return ParsedLogsFrame9654(sig, logs)
            if (ch != '"') return null
            val s = pos + 1
            var e = s
            while (e < len) {
                val c = text[e]
                if (c == '\\') return null // escaped char -> use full JSON parser fallback
                if (c == '"') break
                e++
            }
            if (e >= len) return null
            logs.add(text.substring(s, e))
            pos = e + 1
        }
        return null
    }

    /** Pure (V5.0.9962, R622): the non-negative integer right after [key] in [text], or null. */
    internal fun longAfter9962(text: String, key: String): Long? {
        val k = text.lastIndexOf(key)
        if (k < 0) return null
        var i = k + key.length
        while (i < text.length && text[i] == ' ') i++
        var v = 0L; var any = false
        while (i < text.length && text[i] in '0'..'9') { v = v * 10 + (text[i] - '0'); i++; any = true }
        return if (any) v else null
    }

    /** V5.0.9725 — FreeTape9725's reader: one frame of the free node's program stream, taped the same way as Helius's. */
    internal fun onFreeFrame9725(text: String, arrivedMs: Long, link: Long) = enqueueLogs9247(text, arrivedMs, link)

    private fun enqueueLogs9247(text: String, arrivedMs: Long, link9725: Long = 0L) {
        if (LogsEnvelope9290.failed(text)) {
            failedTx.incrementAndGet()
            if (link9725 == 0L) logsFailed8829.incrementAndGet()
            return
        }
        // V5.0.9420 — a frame with no "Program data: " line carries no CreateEvent or TradeEvent: it is counted and never queued or parsed.
        if (!text.contains(PROGRAM_DATA_9420)) { noEventFrames9420.incrementAndGet(); return }
        val tx = try { PumpTx9728.read(text) } catch (_: OutOfMemoryError) { NetParseGuard8305.dropOom8305("CURVE_TAPE_8354"); null } catch (_: Throwable) { null }
        if (tx == null || (tx.creates.isEmpty() && tx.trades.isEmpty())) { noEventFrames9420.incrementAndGet(); return }
        // V5.0.9728 — how late a stream is, and whether it is alive, is read where the frame arrives. It was read when the tape's
        // thread got to the frame: a busy app made a healthy free node look dead, and Helius's whole stream was opened beside it.
        tx.trades.firstOrNull()?.let { FreeTape9725.noteArrival(it.chainSec, arrivedMs, link9725) }
        for ((coin, part) in tx.byCoin()) lanes9728.offer(coin, Queued9728(part, arrivedMs))
    }

    /** One transaction of one coin, on that coin's lane. */
    private fun onQueued9728(q: Queued9728) {
        val t0 = System.nanoTime()
        val nowMs = System.currentTimeMillis()
        logsWaitHist9247.incrementAndGet(waitBucket9247(nowMs - q.arrivedMs))
        val a9301 = try { com.lifecyclebot.engine.AllocMeter9261.begin9263() } catch (_: Throwable) { null }
        try { tape9728(q.tx, nowMs) } catch (_: OutOfMemoryError) { NetParseGuard8305.dropOom8305("CURVE_TAPE_8354") } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.AllocMeter9261.end9263("CURVE_TAPE_FRAME_9301", a9301) } catch (_: Throwable) {}
        noteFrameWork9208(System.nanoTime() - t0)   // the lanes' work per transaction (the 9208 reader meter)
    }

    /** Pure: the hand-off wait bucket of [waitMs] (edges [WAIT_EDGES_MS_9247]). */
    internal fun waitBucket9247(waitMs: Long): Int = WAIT_EDGES_MS_9247.indexOfFirst { waitMs < it }.let { if (it < 0) WAIT_EDGES_MS_9247.size else it }

    fun handoffLine9247(): String = "logsHandoff9247{queued=${lanes9728.size} dropped=${logsDropped9247.get()} noEventNotQueued9420=${noEventFrames9420.get()} wait{" +
        WAIT_EDGES_MS_9247.indices.joinToString(" ") { "<${WAIT_EDGES_MS_9247[it]}ms=${logsWaitHist9247.get(it)}" } +
        " >=${WAIT_EDGES_MS_9247.last()}ms=${logsWaitHist9247.get(WAIT_EDGES_MS_9247.size)}} rule=a trade's wait between the socket " +
        "reader handing it over and its coin's lane ($TAPE_LANES_9728 of them) starting it; remaining lag may include source, transport or scheduling}"

    // ── report ──

    /** Pure (V5.0.8829): one transport's frames, mean frame size, and the share of its frames that were failed transactions. */
    internal fun transportLine8829(frames: Long, bytes: Long, failed: Long, name: String): String =
        if (frames <= 0L) "$name=-" else "$name=n$frames/${bytes / frames}B/failed${(100L * failed / frames)}%"

    /**
     * curveTape8354[source= transport= prints{helius=,pumpportal=} kept= dropped= bytes/min= credits= fallback=…]: which
     * feed carries the bonding-curve tape, what it kept and dropped, what it costs, and why it fell back.
     */
    // V5.0.8952 — the 23:03 capture: malformed=5,473 of 41,323 frames, one number for every reason. Each refusal is named.
    private val badWhy8952 = java.util.concurrent.ConcurrentHashMap<String, AtomicLong>()
    private fun bad8952(why: String) {
        malformed.incrementAndGet()
        if (badWhy8952.size < 16 || badWhy8952.containsKey(why)) badWhy8952.computeIfAbsent(why) { AtomicLong(0L) }.incrementAndGet()
    }

    // ── V5.0.9208 §HOW_BUSY_IS_THE_THREAD_THAT_READS_THE_TAPE ──
    // Measured, 2 Dec 12:06 (5.0.9181): LaunchSniper8748 tapeLag p50 12 s, p75 20 s, p90 60 s (1 Dec 02:30: 12 / 60 / 240 s) on
    // 158,032 program frames in 91.5 min (29 a second, 8,302 bytes each); 28,108 of 69,672 prints late. A launch bought 10-20 s
    // after birth paid on 9-11 of 11 days and the same coins lost by 40-60 s (docs/DATA_MAP.md section 314). Every frame is
    // parsed and fanned out to the whole tape (TradeTape8100: the launch store, the runner model, launch facts, own bars,
    // the sniper ...) on the websocket's ONE reader thread, and a print's receive time is stamped when that work starts: a
    // reader that is busy all the time reads the next frame late, and the lateness shows as tape lag. This measures it —
    // the share of wall time the reader spent inside program frames, and how long each took. Measurement only.
    private val FRAME_EDGES_MS_9208 = longArrayOf(2, 5, 10, 20, 35, 100, 500)
    private val frameHist9208 = java.util.concurrent.atomic.AtomicLongArray(FRAME_EDGES_MS_9208.size + 1)
    private val frameNs9208 = AtomicLong(0L)
    private val frameMaxNs9208 = AtomicLong(0L)
    private val frameN9208 = AtomicLong(0L)
    @Volatile private var frameSinceMs9208 = 0L

    /** Pure: the share of [wallMs] spent working [workNs], percent (0 when the window is empty). */
    internal fun busyPct9208(workNs: Long, wallMs: Long): Double =
        if (wallMs <= 0L || workNs <= 0L) 0.0 else (workNs / 1_000_000.0 / wallMs * 100.0).coerceAtMost(100.0)

    /** HeliusEnhancedWS.onMessage: one program frame took [ns] on the reader thread, from the frame's arrival to the end of its fan-out. */
    fun noteFrameWork9208(ns: Long, nowMs: Long = System.currentTimeMillis()) {
        if (ns < 0L) return
        if (frameSinceMs9208 == 0L) frameSinceMs9208 = nowMs
        frameN9208.incrementAndGet(); frameNs9208.addAndGet(ns)
        if (ns > frameMaxNs9208.get()) frameMaxNs9208.set(ns)
        val ms = ns / 1_000_000L
        frameHist9208.incrementAndGet(FRAME_EDGES_MS_9208.indexOfFirst { ms < it }.let { if (it < 0) FRAME_EDGES_MS_9208.size else it })
    }

    fun readerLine9208(nowMs: Long = System.currentTimeMillis()): String {
        val n = frameN9208.get()
        val wall = if (frameSinceMs9208 > 0L) nowMs - frameSinceMs9208 else 0L
        val hist = FRAME_EDGES_MS_9208.indices.joinToString(" ") { "<${FRAME_EDGES_MS_9208[it]}ms=${frameHist9208.get(it)}" } +
            " >=${FRAME_EDGES_MS_9208.last()}ms=${frameHist9208.get(FRAME_EDGES_MS_9208.size)}"
        return "tapeReader9208{programFrames=$n framesPerSec=${if (wall > 0L) "%.1f".format(n * 1000.0 / wall) else "-"} " +
            "readerBusy=${"%.0f".format(busyPct9208(frameNs9208.get() / TAPE_LANES_9728, wall))}% perFrame{$hist} maxMs=${frameMaxNs9208.get() / 1_000_000L} " +
            "rule=$TAPE_LANES_9728 lanes run the whole tape on every transaction, ordered per coin; busy = mean of the lanes; " +
            "lanes busy near 100 % are reading late}"
    }

    internal fun resetReaderForTest9208() {
        for (i in 0 until frameHist9208.length()) frameHist9208.set(i, 0L)
        frameNs9208.set(0L); frameMaxNs9208.set(0L); frameN9208.set(0L); frameSinceMs9208 = 0L
    }

    fun statusLine8354(nowMs: Long = System.currentTimeMillis()): String {
        val holdLeftS = ((fallbackUntilMs - nowMs) / 1000L).coerceAtLeast(0L)
        val bufferedMints = synchronized(precareLock8751) { precare8751.size }
        return "curveTape8354[source=${source.name} transport=${transport.name} level=$level " +
            "prints{helius=${heliusPrints.get()},pumpportal=${pumpPortalPrints.get()}} kept=${kept.get()} dropped=${dropped.get()} " +
            "precare{mints=$bufferedMints,saved=${precareSaved8751.get()},replayed=${precareReplayed8751.get()},evicted=${precareEvicted8751.get()}} " +
            "bytes/min=${bytesLastMinute} bytesToday=${bytesToday.get()} credits=${"%.0f".format(programCreditsToday())} " +
            "fallback=$why holdLeftS=$holdLeftS stepDowns=${stepDowns.get()} frames=${frames.get()} failedTx=${failedTx.get()} " +
            "perTransport8829{${transportLine8829(enhFrames8829.get(), enhBytes8829.get(), enhFailed8829.get(), "enhanced")} " +
            "${transportLine8829(logsFrames8829.get(), logsBytes8829.get(), logsFailed8829.get(), "logs")}} " +
            "dup=${duplicates.get()} malformed=${malformed.get()}{${badWhy8952.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}=${it.value.get()}" }}} " +
            "${QuoteTruth8952.statusLine8952()} asks=${asks.get()} perMintAsks=${perMintAsks.get()} " +
            "pending=${waiting8386.size} rehomes=${fallbackRehomes8751.get()} perMintUnavailable=${fallbackUnavailable8751.get()} " +
            "programNeedsFallback=${needsFallback8751(nowMs)} " +
            "enhancedSub=${try { HeliusEnhancedWS.curveSubState8354() } catch (_: Throwable) { "-" }} logsSub=${if (logsSubId >= 0L) "ACK" else if (logsReqId >= 0) "PENDING" else "NONE"} " +
            "eaSub9513=${if (eaSubId9513 >= 0L) "ACK" else if (eaReqId9513 >= 0) "PENDING" else "NONE"} feed9513=${PumpDataCost9513.feed9513()} " +
            "logsRetryInSec8509=${((logsRefusedUntilMs8509 - nowMs).coerceAtLeast(0L) / 1000L)}]"
    }

    internal fun resetForTest8354() {
        source = Source8354.OFF; transport = Transport8354.NONE; level = LEVEL_ENHANCED_8354; why = "-"
        fallbackUntilMs = 0L; fallbackN = 0; minute = 0L; bytesLastMinute = 0L; day = 0L
        transportSelectedAt8751 = 0L; lastProgramPrintAt8751 = 0L
        bytesMinute.set(0L); bytesToday.set(0L); heliusPrints.set(0L); pumpPortalPrints.set(0L); kept.set(0L); dropped.set(0L)
        duplicates.set(0L); malformed.set(0L); frames.set(0L); failedTx.set(0L); asks.set(0L); perMintAsks.set(0L); stepDowns.set(0L)
        askedAt.clear(); waiting8386.clear(); heldSet = emptySet(); nearSet = emptySet(); watch = null; perMint = null
        fallbackRehomes8751.set(0L); fallbackUnavailable8751.set(0L)
        precareSaved8751.set(0L); precareReplayed8751.set(0L); precareEvicted8751.set(0L)
        perMintAttemptAt8751.clear(); perMintLastState8751.clear()
        synchronized(precareLock8751) { precare8751.clear() }
        logsRefusedUntilMs8509 = 0L
    }
}
