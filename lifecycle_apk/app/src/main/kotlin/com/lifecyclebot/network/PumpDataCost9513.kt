package com.lifecyclebot.network

import com.lifecyclebot.engine.ErrorLogger
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9513 §PUMP_DATA_COST — owner, 14 Dec Brisbane: "the pumped is insanely heavy on data. surely we can back door something
 * and get tbe same data free and heaps less data heavy" and "its about fixing what we have and building on it at the same time".
 *
 * Measured, 14 Dec 22:01 report (5.0.9511, 460 s up): the pump.fun program tape (Helius logsSubscribe, mentions = the pump.fun
 * program) carried 162 MB in 105,557 frames, 16.9 MB a minute (about 24 GB a day at that pace against the owner's 10 GB day);
 * 75,286 of 96,918 frames (78 %) held no "Program data:" line, so no CreateEvent or TradeEvent (logsHandoff9247
 * noEventNotQueued9420). PumpPortal's paid trade stream had 96,373 of its 100,000 daily frames spent and skipped 1,388 launch
 * subscriptions for budget; the free tape then ignored those launches too, because its keep filter read the paid lifecycle set.
 * Helius credits: 450,882 today, getTransactionsForAddress 217.0k of them (TokenBirthHydrator7441's 100-credit birth read).
 *
 * Four changes, all on legitimate sources inside their published terms (Helius standard websocket, Solana public RPC methods):
 *  1. Free care: every launch joins the free program tape's keep set for [FREE_CARE_TTL_MS_9513] whatever PumpPortal's paid
 *     budget says ([careLaunch9513] / [freeCare9513]). The 0.10 SOL PumpPortal cap is unchanged.
 *  2. Event-authority mention: every pump.fun instruction that emits an event lists the program's event authority
 *     ([PumpRoute9118.PUMP_EVENT_AUTHORITY_9118], the IDL's event_authority account) and emits its event through it, so a logs
 *     subscription that mentions the event authority should carry the same events without the eventless frames. It is never
 *     assumed: both subscriptions run side by side for [TRIAL_MS_9513] and the tape moves to the event-authority mention only
 *     when it carried at least [MIN_COMPARED_9513] of the program mention's event-carrying signatures with at most
 *     [MAX_MISS_PCT_9513] % missed and at most [MAX_BYTES_RATIO_9513] of the bytes ([verdict9513]). The trial runs again every
 *     [RETRIAL_MS_9513]; anything short of the bar keeps the program mention. The pump.fun stream stays on throughout (R93).
 *  3. The eventless frames are sampled and named ([eventless9513]) so the report shows what the 78 % were.
 *  4. Launches heard today, per source, and the day's cost per launch (tape bytes, Helius credits, PumpPortal frames) on one line.
 */
object PumpDataCost9513 {

    // ── 1. free care ──
    internal const val FREE_CARE_TTL_MS_9513 = 6L * 60_000L   // PumpFunWS's launch window (LIFECYCLE_TTL_MS_7420)
    internal const val FREE_CARE_MAX_9513 = 512
    private val freeCare = ConcurrentHashMap<String, Long>()
    private val cared = AtomicLong(0L)
    private val careEvicted = AtomicLong(0L)

    /** PumpFunWS.registerFreshLifecycle7420: the launch's prints on the free program tape are kept for its first minutes. */
    fun careLaunch9513(mint: String, nowMs: Long = System.currentTimeMillis()) {
        if (mint.isBlank()) return
        if (freeCare.put(mint, nowMs) == null) cared.incrementAndGet()
        if (freeCare.size > FREE_CARE_MAX_9513) {
            freeCare.entries.removeIf { nowMs - it.value > FREE_CARE_TTL_MS_9513 }
            while (freeCare.size > FREE_CARE_MAX_9513) {
                val oldest = freeCare.entries.minByOrNull { it.value }?.key ?: break
                if (freeCare.remove(oldest) != null) careEvicted.incrementAndGet()
            }
        }
    }

    /** PumpFunWS.caresAbout8354: a launch inside its free-care window. */
    fun freeCare9513(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean =
        freeCare[mint]?.let { nowMs - it in 0L..FREE_CARE_TTL_MS_9513 } ?: false

    // ── 4. launches heard today ──
    enum class Heard9513 { PUMPPORTAL, TAPE }
    private const val HEARD_RECENT_9513 = 4_096
    private val heardRecent = object : java.util.LinkedHashMap<String, Int>(1_024, 0.75f, false) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int>?): Boolean = size > HEARD_RECENT_9513
    }
    @Volatile private var heardDay = 0L
    private val heardToday = AtomicLong(0L)
    private val heardPumpPortal = AtomicLong(0L)
    private val heardTape = AtomicLong(0L)
    private val heardBoth = AtomicLong(0L)

    /** A pump.fun launch heard: PumpFunWS's create frame or the program tape's CreateEvent (each launch counted once). */
    fun heard9513(mint: String, via: Heard9513, nowMs: Long = System.currentTimeMillis()) {
        if (mint.isBlank()) return
        val bit = if (via == Heard9513.PUMPPORTAL) 1 else 2
        synchronized(heardRecent) {
            val d = nowMs / 86_400_000L
            if (d != heardDay) { heardDay = d; heardToday.set(0L); heardPumpPortal.set(0L); heardTape.set(0L); heardBoth.set(0L); heardRecent.clear() }
            val was = heardRecent[mint] ?: 0
            if (was and bit != 0) return
            heardRecent[mint] = was or bit
            if (was == 0) heardToday.incrementAndGet() else heardBoth.incrementAndGet()
            if (bit == 1) heardPumpPortal.incrementAndGet() else heardTape.incrementAndGet()
        }
    }

    // ── 2. the event-authority trial ──
    enum class Mention9513 { PROGRAM, EVENT_AUTHORITY }
    private enum class Trial9513 { IDLE, WANT, RUN }
    internal const val TRIAL_MS_9513 = 3L * 60_000L
    internal const val TRIAL_EDGE_MS_9513 = 15_000L
    internal const val TRIAL_ACK_WAIT_MS_9513 = 2L * 60_000L
    internal const val RETRIAL_MS_9513 = 6L * 60L * 60_000L
    internal const val MIN_COMPARED_9513 = 300
    internal const val MAX_MISS_PCT_9513 = 0.5
    internal const val MAX_BYTES_RATIO_9513 = 0.8
    private const val TRIAL_SIGS_MAX_9513 = 40_000

    data class Verdict9513(val adopt: Boolean, val compared: Int, val missed: Int, val extra: Int,
                           val programBytes: Long, val eaBytes: Long, val why: String)

    /**
     * Pure: the trial's verdict. [programSigs] are the event-carrying, successful signatures the program mention delivered
     * inside the trial's inner window (edges trimmed); [eaSigs] every such signature the event-authority mention delivered in
     * the whole trial. Adopt only when enough were compared, at most [maxMissPct] % of them were missed, and the
     * event-authority mention cost at most [maxBytesRatio] of the program mention's bytes over the same trial.
     */
    fun verdict9513(programSigs: Set<String>, eaSigs: Set<String>, programBytes: Long, eaBytes: Long,
                    eaInnerSigs: Set<String> = eaSigs, programAllSigs: Set<String> = programSigs,
                    minCompared: Int = MIN_COMPARED_9513, maxMissPct: Double = MAX_MISS_PCT_9513,
                    maxBytesRatio: Double = MAX_BYTES_RATIO_9513): Verdict9513 {
        val compared = programSigs.size
        val missed = programSigs.count { it !in eaSigs }
        val extra = eaInnerSigs.count { it !in programAllSigs }
        val why = when {
            compared < minCompared -> "TOO_FEW_$compared"
            missed * 100.0 > maxMissPct * compared -> "MISSED_$missed"
            programBytes <= 0L || eaBytes > maxBytesRatio * programBytes -> "NOT_LIGHTER"
            else -> "SAME_EVENTS_FEWER_BYTES"
        }
        return Verdict9513(why == "SAME_EVENTS_FEWER_BYTES", compared, missed, extra, programBytes, eaBytes, why)
    }

    @Volatile private var feedEa = false
    @Volatile private var trial = Trial9513.IDLE
    @Volatile private var trialStartMs = 0L
    @Volatile private var wantSinceMs = 0L
    @Volatile private var nextTrialMs = 0L
    @Volatile private var last: Verdict9513? = null
    private val trials = AtomicLong(0L)
    private val adopted = AtomicLong(0L)
    private val trialLock = Any()
    private val programTrialSigs = HashMap<String, Long>()
    private val eaTrialSigs = HashMap<String, Long>()
    private val programTrialBytes = AtomicLong(0L)
    private val eaTrialBytes = AtomicLong(0L)
    private val measuredOnlyBytes = AtomicLong(0L)
    private val eaRefused = AtomicLong(0L)

    /** The mention whose frames feed the tape (the other, while a trial runs, is measured only). */
    fun feed9513(): Mention9513 = if (feedEa) Mention9513.EVENT_AUTHORITY else Mention9513.PROGRAM

    /**
     * HeliusCurveTape8354.setLogs, every sync: which mentions should be subscribed now (program, event authority) given the
     * logs transport is [on], and the trial's clock. [programLive] / [eaLive]: the subscriptions the server has acknowledged.
     */
    fun mentions9513(on: Boolean, programLive: Boolean, eaLive: Boolean, nowMs: Long = System.currentTimeMillis()): Pair<Boolean, Boolean> {
        synchronized(trialLock) {
            if (!on) {
                if (trial != Trial9513.IDLE) { trial = Trial9513.IDLE; clearTrial(); nextTrialMs = nowMs + 5L * 60_000L }
                return false to false
            }
            when (trial) {
                Trial9513.IDLE -> if (nowMs >= nextTrialMs) { trial = Trial9513.WANT; wantSinceMs = nowMs; clearTrial() }
                Trial9513.WANT -> when {
                    programLive && eaLive -> { trial = Trial9513.RUN; trialStartMs = nowMs }
                    nowMs - wantSinceMs > TRIAL_ACK_WAIT_MS_9513 -> endTrial(nowMs, Verdict9513(false, 0, 0, 0, 0L, 0L, "NOT_ACKNOWLEDGED"))
                }
                Trial9513.RUN -> when {
                    !programLive || !eaLive -> { trial = Trial9513.WANT; wantSinceMs = nowMs; clearTrial() }
                    nowMs - trialStartMs >= TRIAL_MS_9513 -> endTrial(nowMs, judge(nowMs))
                }
            }
            val both = trial != Trial9513.IDLE
            return (both || !feedEa) to (both || feedEa)
        }
    }

    /** HeliusCurveTape8354: the server refused the event-authority subscription (the program mention carries on). */
    fun eaRefused9513(nowMs: Long = System.currentTimeMillis()) {
        eaRefused.incrementAndGet()
        synchronized(trialLock) { if (trial != Trial9513.IDLE) endTrial(nowMs, Verdict9513(false, 0, 0, 0, 0L, 0L, "REFUSED")) }
    }

    /** HeliusCurveTape8354.route: one logs frame of either mention while a trial runs (signatures and bytes only). */
    fun noteTrialFrame9513(text: String, ea: Boolean, nowMs: Long = System.currentTimeMillis()) {
        if (trial != Trial9513.RUN) return
        (if (ea) eaTrialBytes else programTrialBytes).addAndGet(text.length.toLong())
        if (LogsEnvelope9290.failed(text) || !text.contains(HeliusCurveTape8354.PROGRAM_DATA_9420)) return
        val sig = signature9513(text) ?: return
        synchronized(trialLock) {
            if (trial != Trial9513.RUN) return
            val m = if (ea) eaTrialSigs else programTrialSigs
            if (m.size < TRIAL_SIGS_MAX_9513) m.putIfAbsent(sig, nowMs)
        }
    }

    /** HeliusCurveTape8354.route: a frame of the mention that is not feeding the tape (still real data on the phone). */
    fun noteMeasuredOnly9513(bytes: Int) { if (bytes > 0) measuredOnlyBytes.addAndGet(bytes.toLong()) }

    private fun judge(nowMs: Long): Verdict9513 {
        val lo = trialStartMs + TRIAL_EDGE_MS_9513
        val hi = nowMs - TRIAL_EDGE_MS_9513
        val inner = programTrialSigs.filterValues { it in lo..hi }.keys
        val eaInner = eaTrialSigs.filterValues { it in lo..hi }.keys
        return verdict9513(inner, eaTrialSigs.keys, programTrialBytes.get(), eaTrialBytes.get(),
            eaInnerSigs = eaInner, programAllSigs = programTrialSigs.keys)
    }

    private fun endTrial(nowMs: Long, v: Verdict9513) {
        trials.incrementAndGet()
        last = v
        if (v.adopt && !feedEa) adopted.incrementAndGet()
        feedEa = v.adopt
        trial = Trial9513.IDLE
        nextTrialMs = nowMs + RETRIAL_MS_9513
        clearTrial()
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMP_EA_TRIAL_9513_${v.why.substringBefore('_').ifBlank { "END" }}") } catch (_: Throwable) {}
        try { ErrorLogger.info("PumpDataCost9513", "event-authority trial: ${v.why} compared=${v.compared} missed=${v.missed} extra=${v.extra} bytes=${v.eaBytes}/${v.programBytes} feed=${feed9513()}") } catch (_: Throwable) {}
    }

    private fun clearTrial() {
        programTrialSigs.clear(); eaTrialSigs.clear(); programTrialBytes.set(0L); eaTrialBytes.set(0L)
    }

    /** Pure: the transaction signature of a compact logsNotification frame (null when the layout is not the compact one). */
    fun signature9513(text: String): String? {
        val key = "\"signature\":\""
        val i = text.indexOf(key)
        if (i < 0 || i > 384) return null
        val start = i + key.length
        var j = start
        while (j < text.length && j - start <= 100 && (text[j] in 'a'..'z' || text[j] in 'A'..'Z' || text[j] in '0'..'9')) j++
        if (j >= text.length || text[j] != '"' || j - start < 64) return null
        return text.substring(start, j)
    }

    // ── 3. what the eventless frames are ──
    internal const val EVENTLESS_SAMPLE_9513 = 64
    private val eventlessSeen = AtomicLong(0L)
    private val eventlessWhy = ConcurrentHashMap<String, AtomicLong>()

    /** Pure: why a logs frame with no "Program data:" line carried no event — the first pump.fun instruction it ran, if any. */
    fun eventlessWhy9513(text: String): String {
        if (text.contains("Log truncated")) return "TRUNCATED"
        val invoke = "Program ${HeliusCurveTape8354.PUMP_PROGRAM_8354} invoke ["
        val at = text.indexOf(invoke)
        if (at < 0) return "NOT_INVOKED"
        val ix = "Program log: Instruction: "
        val k = text.indexOf(ix, at)
        if (k < 0) return "NO_INSTRUCTION_LOG"
        var e = k + ix.length
        while (e < text.length && e - k < 64 && text[e].isLetterOrDigit()) e++
        return text.substring(k + ix.length, e).ifBlank { "NO_INSTRUCTION_LOG" }
    }

    /** HeliusCurveTape8354.route: every [EVENTLESS_SAMPLE_9513]th frame that feeds the tape, when it carries no event, is named. */
    fun eventless9513(text: String) {
        if (eventlessSeen.incrementAndGet() % EVENTLESS_SAMPLE_9513 != 0L) return
        if (text.contains(HeliusCurveTape8354.PROGRAM_DATA_9420)) return
        val why = eventlessWhy9513(text)
        if (eventlessWhy.size < 16 || eventlessWhy.containsKey(why)) eventlessWhy.computeIfAbsent(why) { AtomicLong(0L) }.incrementAndGet()
    }

    // ── the report ──

    /** Pure: a per-launch share as text ("-" before the first launch). */
    internal fun perLaunch9513(total: Double, launches: Long): String = if (launches <= 0L) "-" else "%.1f".format(total / launches)

    fun line9513(nowMs: Long = System.currentTimeMillis()): String {
        val heard = heardToday.get()
        val tapeBytes = try { HeliusCurveTape8354.bytesToday9513() } catch (_: Throwable) { 0L }
        val credits = try { com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.creditsToday7888(nowMs) } catch (_: Throwable) { 0.0 }
        val pp = try { PumpFunWS.launchCost9513() } catch (_: Throwable) { LongArray(3) }
        val v = last
        val trialText = if (v == null) "-" else "${v.why} compared=${v.compared} missed=${v.missed} extra=${v.extra} bytes=${v.eaBytes}/${v.programBytes}"
        val nextS = ((nextTrialMs - nowMs).coerceAtLeast(0L)) / 1000L
        val birth = try { com.lifecyclebot.engine.truth.TokenBirthHydrator7441.shortPageLine9513() } catch (_: Throwable) { "shortPage9513{-}" }
        return "pumpData9513[feed=${feed9513()} trial=${trial.name} trials=${trials.get()} adopted=${adopted.get()} last{$trialText} " +
            "nextTrialS=$nextS eaRefused=${eaRefused.get()} measuredOnlyBytes=${measuredOnlyBytes.get()} " +
            "launchesToday{heard=$heard pumpportal=${heardPumpPortal.get()} tape=${heardTape.get()} both=${heardBoth.get()} " +
            "freeCared=${cared.get()} freeCareNow=${freeCare.size} careEvicted=${careEvicted.get()} ppAsked=${pp[1]} ppSkippedBudget=${pp[2]}} " +
            "perLaunchToday{tapeKB=${perLaunch9513(tapeBytes / 1024.0, heard)} heliusCredits=${perLaunch9513(credits, heard)} ppFrames=${perLaunch9513(pp[0].toDouble(), heard)}} " +
            "eventless{${eventlessWhy.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}=${it.value.get()}" }}} $birth " +
            "rule=every launch is read free on the program tape whatever PumpPortal's paid budget; the tape moves to the event-authority " +
            "mention only after a side-by-side trial shows the same events for fewer bytes, retried every 6 h]"
    }

    internal fun resetForTest9513() {
        freeCare.clear(); cared.set(0L); careEvicted.set(0L)
        synchronized(heardRecent) { heardRecent.clear(); heardDay = 0L; heardToday.set(0L); heardPumpPortal.set(0L); heardTape.set(0L); heardBoth.set(0L) }
        synchronized(trialLock) { feedEa = false; trial = Trial9513.IDLE; trialStartMs = 0L; wantSinceMs = 0L; nextTrialMs = 0L; last = null; clearTrial() }
        trials.set(0L); adopted.set(0L); measuredOnlyBytes.set(0L); eaRefused.set(0L); eventlessSeen.set(0L); eventlessWhy.clear()
    }
}
