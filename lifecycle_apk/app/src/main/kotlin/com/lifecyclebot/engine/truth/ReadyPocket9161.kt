package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.PipelineHealthCollector
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9161 §THE_MEASURED_POCKET_ADMITS_ON_ITS_OWN_RECORD — owner, 1 Dec 21:12: "its still not hitting the good trade entry
 * pockets, it's fallen off as far as profitability goes". PocketFunnel9125 measured where the pocket's coins stop and changed
 * nothing; this lets the pocket answer for itself, on the device's own labels.
 *
 * The pocket (PocketFunnel9125.inPocket9125): liquidity >= $8.7k, V3 >= 35, the edge model's forecast >= +2.1 %. The owner's
 * data to 1 Dec 22:20, meme lanes, the decisions their native specialist made READY (the labels' "admitted"):
 *  - 15-minute labels (the edge dataset these records learn from, one per coin per lane per 15 min): n511 +34.0 % +- 2.2,
 *    median +20.7 %; MOONSHOT n159 +34.6 +- 3.9, EXPRESS n147 +34.7 +- 4.1, SHITCOIN n146 +38.0 +- 4.2, CORE n59 +20.1 +- 5.2;
 *    29 Nov n55 +10.5, 30 Nov n149 +40.5, 1 Dec n307 +35.0; filled rows only n304 +32.1 +- 2.8.
 *  - hour research rows, the FIRST such decision per coin: n253 +20.5 % +- 3.7, median +16.8 %, +25 % reached by 50 %;
 *    first half +13.3 +- 5.4, second half +27.6 +- 4.9; every day positive; MOONSHOT n83 +17.4, SHITCOIN n71 +18.5, EXPRESS
 *    n70 +25.7, CORE n26 +21.6.
 *  - the same pocket NOT made ready by any lane: n205 -0.9 % (hour); a forecast below 0 among ready coins: n2,493 -10.9 /
 *    -5.6 % (EDGE_MODEL_NEGATIVE_8537 refuses those correctly).
 * Live: pocket9125 seen 21 -> admitted 2 -> executed 0 in 6 h (20:57), seen 2 -> admitted 0 (22:24). About 84 coins a day.
 *
 * AgreementPocket8874's machinery on this pocket: one record per LANE, decaying, net as labelled (PayingCell8723.outcome8723),
 * PROVEN at 30+ labels with the mean above zero by two standard errors, seeded from the device's own dataset
 * (DatasetReplay8863, its checkpoint) and then filed from every live label (EdgeModel8537.learn) whose decision was READY.
 * A coin in the pocket whose lane's record is proven carries it as market-cell evidence (CandidateAdmission8136) with a
 * paying cell's precedence: hard safety, structure, sellability, fresh price, executable economics, the coin's own loss
 * patterns and every live-money door after admission still outrank it. Its admissions are their own door in
 * LiveDiscipline8985 (fine key ...|READY_POCKET_9161), so the lane's other losing doors do not hold it and its own live
 * closes do. A lane whose pocket stops paying stops admitting by itself.
 *
 * V5.0.9177 §THE_MEASURED_POCKET_CARRIES_ITS_MEASURED_AUTHORITY — owner, 2 Dec 05:24: "a scoring system that is defensive but has
 * been created of the mis read and mistrained data". The pocket is now the one the hour measured (PocketFunnel9125.inPocket9177:
 * off pump.fun, liq >= $8.7k, forecast >= 0, launch age <= 10 min; bank n1,196 +41.0 % +- 2.6, both halves). The 9162 run
 * (28 min) showed where its coins died, and the bank graded each door's premise ON THIS POCKET (READY, first per coin, hour):
 *  - LIVE_DOOR_PROVEN_LOSING_8985 (675 refusals): [LiveDiscipline8985] judged a carried coin on the lane's COARSE door until its
 *    own door held 6 closes — the coarse door's closes were forecast -15..+4 coins at $1.4-3.9k liquidity (9128b: 1 win of
 *    11), so the pocket's own door could never earn its closes. A carried coin is judged on its own door only.
 *  - EXECUTION_ECONOMICS_8136 (720) and PRE_BROADCAST_NET_EV_NONPOSITIVE_8153 (WEIRDCORE, 124 s lost after a clean sim): the
 *    gross was StrategyMove8153's hand-built move (lane mandate, minus the run from the hour's low); the record's after-cost
 *    lower bound was read only when that move was missing. On READY coins the "spent move" premise is backwards (runup from
 *    the low 100-300 %: +8.4 % n717; under 50 %: -6.3 .. -8.6 %). The pocket's lower bound now answers a weaker hand-built
 *    move ([CandidateAdmission8136.pocketGross9177]); the admission proof carries it to the sizer and the broadcast seal.
 *  - TOP_HOLDER_CONCENTRATION (top-10 arm), MICRO_CAP_HOLDERS_9138, the top-10 risk text: refused pocket coins earned more
 *    than the ones passed — top-10 rule n54 +61.3 % +- 12.7 vs +35.3 %; micro-cap concentrated n59 +67.8 % vs +34.9 %;
 *    micro-cap holders unread n103 +60.1 % vs +34.4 % (both halves each). A carried coin is not refused on them
 *    ([answerHolder9177], [answersTop10_9177]); one wallet at 5 % or more still refuses (no pocket coin carried the reading).
 * The answers bind only while the coin carries the lane's proven pocket record, so a lane whose pocket stops paying on the
 * device's own labels loses them by itself. Counted per door: `answered9177{...}` in the status line.
 *
 * V5.0.9203 §THE_POCKET_RECORD_HOLDS_ONLY_LABELS_THAT_SAW_THE_COIN — owner, 3 Dec 00:43: "what have you done about correcting the
 * bad code you've written in ready[pocket] because you were reading the data totally wrong". Every figure above came from
 * labels that never saw the coin's low: 63 % (PumpSwap) and 76 % (Meteora) of the bank's rows record a low of exactly 0, and
 * PumpSwap rows on 0-3 accepted marks read +44.1 % against +1.0 % at 31+ marks (rug 11.8 % vs 36.4 %); 巴菲特 was labelled
 * +2.4 % on 3 marks and lost 97 % live. 9185 shut the safety doors this record opened; until now the record itself was still
 * the bank's (EXPRESS n68 +31.2 %*, MOONSHOT n68 +32.9 %*, SHITCOIN n59 +33.6 %* on the 00:19 report) and still admitted a
 * coin as evidence, answered a weaker economics move, kept its admissions off the lane's losing door and let it past the
 * wallet's "top 10" risk text. Now:
 *  - the record is filed only from a live label that accepted more than [ResearchRows8877.MIN_ACCEPTED_9191] marks this run
 *    ([withLabelMarks9203]: a label restored across a restart has no count and is not filed);
 *  - the dataset seed files only rows that carry the verdict (V5.0.9204: "sawLow9204", written with each label), so every
 *    row from before files nothing; the checkpoint policy changes so the bank's record is dropped once ("readyPocket=9203");
 *  - the "top 10" wallet risk text binds again ([SAFETY_ANSWERED_9185] gates PreTradeHardGate's reading of [carries9177]).
 * The pocket admits, answers economics and keeps its own door again only once a lane holds 30 such labels at a mean above two
 * standard errors (PayingCell8723.paying8723, unchanged).
 */
object ReadyPocket9161 {
    const val KIND_9161 = "READY_POCKET_9161"
    private const val PROOF_SE = 2.0
    private const val DECAY = PocketLedger8610.DECAY
    private const val REFILE_MS = 15L * 60_000L

    private class Cell { var n = 0.0; var sum = 0.0; var sq = 0.0; var ran = 0.0 }
    private val cells = ConcurrentHashMap<String, Cell>()
    private val lastFiled = ConcurrentHashMap<String, Long>()
    @Volatile private var ready = false
    @Volatile private var loading = false
    private val learned = AtomicLong(0L)
    private val served = ConcurrentHashMap<String, AtomicLong>()
    private val admission = ConcurrentHashMap<String, AtomicLong>()
    /** V5.0.9177 — mint -> when it last carried a proven pocket record as admission evidence (any lane). */
    private val carried = ConcurrentHashMap<String, Long>()
    private val answered = ConcurrentHashMap<String, AtomicLong>()
    private const val CARRY_TTL_MS_9177 = 10L * 60_000L
    /** The holder door's refusal (PreTradeHardGate.holderBlock9019) a carried coin answers on its top-10 arm. */
    internal const val HOLDER_9177 = "TOP_HOLDER_CONCENTRATION"
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "readyPocket9161").apply { isDaemon = true } }

    /** Pure: is a Solana coin [mint] with [liq] / launch age [ageMin] / [predPct] in the pocket (V5.0.9177: PocketFunnel9125.inPocket9177)? */
    internal fun inPocket9161(mint: String, liq: Double, ageMin: Double, predPct: Double): Boolean =
        com.lifecyclebot.network.HeliusSolanaScope7819.isSolanaMint7819(mint) && PocketFunnel9125.inPocket9177(mint, liq, ageMin, predPct)

    /** Pure: the record [lane]'s pocket coins are filed under; null off the meme lanes. */
    internal fun key9161(lane: String): String? =
        lane.trim().uppercase().takeIf { it.isNotBlank() && AgreementPocket8874.memeLane8895(it) }?.let { "${it}_READY9161" }

    private fun add(mint: String, key: String, atMs: Long, net: Double) {
        val last = lastFiled["$mint|$key"]
        if (last != null && atMs >= last && atMs - last < REFILE_MS) return
        if (lastFiled.size > 20_000) lastFiled.entries.removeIf { atMs - it.value > REFILE_MS }
        lastFiled["$mint|$key"] = atMs
        val y = PayingCell8723.outcome8723(net)
        val c = cells.getOrPut(key) { Cell() }
        synchronized(c) {
            c.n = c.n * DECAY + 1.0; c.sum = c.sum * DECAY + y; c.sq = c.sq * DECAY + y * y
            c.ran = c.ran * DECAY + (if (net >= 100.0) 1.0 else 0.0)
        }
        learned.incrementAndGet()
    }

    /** EdgeModel8537.learn: file one labelled decision when it was READY and its coin was in the pocket at the decision. */
    fun learn9161(mint: String, lane: String, liq: Double, ageMin: Double, predPct: Double, admitted: Boolean, net: Double, atMs: Long) {
        if (!admitted || !net.isFinite() || !inPocket9161(mint, liq, ageMin, predPct)) return
        val key = key9161(lane) ?: return
        if (!LabelSight9204.seen9204()) { unseen9203.incrementAndGet(); return }   // V5.0.9203
        ensureLoaded()
        io.execute { try { DatasetReplay8863.afterSeed9043 { ready = true; add(mint, key, atMs, net) } } catch (_: Throwable) {} }
    }

    private val unseen9203 = AtomicLong(0L)
    /** V5.0.9203 — learn one label with its verdict visible (V5.0.9204: LabelSight9204 holds it for every PAYS record). */
    fun withLabelMarks9203(sawLow: Boolean, block: () -> Unit) = LabelSight9204.with9204(sawLow, block)

    /** Pure (V5.0.9203): a label saw its coin when it accepted more than 3 marks in this run (a restored label's count is unknown). */
    internal fun sawLowPure9203(restored: Boolean, accepted: Int): Boolean = LabelSight9204.sawLowPure(restored, accepted)

    private fun recordOf(key: String): DoubleArray? {
        if (!ready) { ensureLoaded(); return null }
        val c = cells[key] ?: return null
        return synchronized(c) { doubleArrayOf(c.n, c.sum, c.sq, c.ran) }
    }

    /** Pure: the admission record of a lane's pocket [r] = (n, sum, sum of squares, runners), when it is proven to pay. */
    internal fun evidenceOf9161(key: String, r: DoubleArray?): CandidateAdmission8136.Evidence8136? {
        if (r == null || r.size < 4 || !PayingCell8723.paying8723(r[0], r[1], r[2])) return null
        val m = r[1] / r[0]
        val se = kotlin.math.sqrt(((r[2] / r[0]) - m * m).coerceAtLeast(0.0) / r[0])
        return CandidateAdmission8136.Evidence8136(KIND_9161, key, r[0].toInt(), m, PROOF_SE * se, runnerRate = r[3] / r[0])
    }

    /**
     * CandidateAdmission8136.candidateFor8136: [ts] in [lane] as admission evidence when the coin is in the pocket now
     * ([predPct] = the edge model's forecast for this decision) and the lane's pocket record is proven, else null.
     */
    fun evidence9161(ts: TokenState, lane: String, predPct: Double?, nowMs: Long = System.currentTimeMillis()): CandidateAdmission8136.Evidence8136? = try {
        val pred = predPct ?: Double.NaN
        if (!pred.isFinite() || pred < PocketFunnel9125.PRED_MIN_9177) null else {
            val raw = EdgeModel8537.rawFor8610(ts, lane, nowMs)
            val key = key9161(raw.lane)
            if (key == null || !inPocket9161(ts.mint, raw.liq, raw.ageMin, pred)) null
            else evidenceOf9161(key, recordOf(key))?.also { e ->
                served.computeIfAbsent(e.id) { AtomicLong(0L) }.incrementAndGet()
                carried[ts.mint] = nowMs   // V5.0.9177 — the buy door and the holder rules read it ([carries9177])
                if (carried.size > 5_000) carried.entries.removeIf { nowMs - it.value > CARRY_TTL_MS_9177 }
            }
        }
    } catch (_: Throwable) { null }

    /** V5.0.9177 — did [mint] carry a proven pocket record as admission evidence in the last [CARRY_TTL_MS_9177]? */
    fun carries9177(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean =
        carried[mint]?.let { nowMs - it in 0L..CARRY_TTL_MS_9177 } ?: false

    /** V5.0.9177 — a door this pocket answered for a carried coin (counted; [quiet] for the admission's own probe of the buy door). */
    fun noteAnswered9177(door: String, quiet: Boolean = false) {
        if (quiet) return
        if (answered.size < 32 || answered.containsKey(door)) answered.computeIfAbsent(door) { AtomicLong(0L) }.incrementAndGet()
        try { PipelineHealthCollector.labelInc("READY_POCKET_ANSWERED_9177_$door") } catch (_: Throwable) {}
    }

    /**
     * Pure (V5.0.9177): does a carried coin answer the holder door's TOP-10 arm? Only when it carries the pocket
     * ([carriedNow]) and the single-wallet arm would not refuse it on its own ([singleWalletBlock] null).
     */
    internal fun answersTop10Pure9177(carriedNow: Boolean, singleWalletBlock: String?): Boolean =
        SAFETY_ANSWERED_9185 && carriedNow && singleWalletBlock == null   // V5.0.9185 — the holder door stands

    /**
     * V5.0.9185 §THE_POCKET_ANSWERS_NO_SAFETY_DOOR — owner, 2 Dec 13:22 on 5.0.9181: "its now buying complete fucking bullshit.
     * ive been rugged three times". His screens of the two newest holds: "Bonk" (a copycat of BONK's symbol) and "The Bat",
     * both flat since 13:04 / 12:50 with market cap and liquidity unreadable (pools pulled); the wallet app's risk read of the
     * first: large amount of LP unlocked, top 10 holders over 70 %, single holder ownership, high ownership over 80 %, low
     * liquidity, copycat. Those are the doors 9177 (top-10 / micro-cap concentration) and 9178 (LP lock / ownership / band)
     * let the pocket answer. The pocket's record that justified it was read on hour labels that keep the last mark before a
     * price disappears (2 Dec export: 巴菲特 label +2.4 % / low 0.0 vs live -97 %; Warren label +3.6 % / low 0.0 vs a 1e-13
     * sell quote; 63-76 % of the bank's pocket rows record a low of exactly 0). 9181's live buys today: Warren, 巴菲特 and
     * 5mCTXjeV (after our exit) went to -92..-100 % inside their hour, Bonk and The Bat stopped trading; Coin and BUFFETT did
     * not. The pocket keeps its admission evidence,
     * its own-door judgment and its lower-bound pricing; it no longer answers any safety door (holder concentration, LP lock /
     * ownership, the LP band, micro-cap concentration) until the labels book a vanished price as the crash it was.
     */
    internal const val SAFETY_ANSWERED_9185 = false

    /** PreTradeHardGate (the buy door): may [mint]'s top-10 concentration pass? [singleWalletBlock] = the single-wallet arm alone. */
    fun answersTop10_9177(mint: String, singleWalletBlock: String?, quiet: Boolean, nowMs: Long = System.currentTimeMillis()): Boolean =
        answersTop10Pure9177(carries9177(mint, nowMs), singleWalletBlock).also { if (it) noteAnswered9177("BUY_DOOR_TOP10", quiet) }

    /** CandidateAdmission8136.candidateFor8136: the admission's holder refusal [refusal] for [mint], answered on its top-10 arm. */
    fun answerHolder9177(refusal: String?, mint: String, nowMs: Long = System.currentTimeMillis()): String? {
        if (refusal != HOLDER_9177) return refusal
        val single = try { com.lifecyclebot.engine.PreTradeHardGate.singleWalletBlock9177(mint) } catch (_: Throwable) { HOLDER_9177 }
        if (!answersTop10Pure9177(carries9177(mint, nowMs), single)) return refusal
        noteAnswered9177("ADMISSION_TOP10")
        return null
    }

    /*
     * V5.0.9178 §THE_POCKET_S_LP_IS_ITS_OWN_RECORD — the LP rule (LiquidityOwnership8522: an ordinary pool needs 70 %+ of its LP
     * locked, proven, before a live buy) was built for the general case. The pocket is off pump.fun by definition, so it is the
     * whole of the rule's reach; the bank (READY first per coin in the pocket, the hour after, 35 % trail, 6.4 % round trip):
     *   LP read 0 % locked            n569  +37.7 % +- 2.9  (halves +38.7 / +37.1)
     *   LP not read                   n613  +44.8 % +- 4.2  (halves +51.8 / +38.7)
     *   LP read 100 % locked          n13   +9.5 %
     * Rugs are inside those means: 4.1 % of pocket coins fell 80 %+ within the hour, and 99.4 % of the pocket's decisions in
     * the research span carry an outcome (no survivor bias). The 9162 run: the door waited LP_OWNERSHIP_PROOF_PENDING_8522
     * 521 times in 28 min. For a coin carrying the pocket's proven record ([carries9177]) the LP lock answer (BLOCKED for the
     * lock, or PENDING for an unproven ownership) is PROVEN by that record ([answerLp9178]); the pool's exit depth, the
     * liquidity floors, authorities, holders, sellability and RugCheck still decide. The safety checker's live LP band is a
     * penalty for a coin of the pocket's shape ([pocketShape9178]) so the door, not intake, decides; and an admission whose
     * only hard-safety reasons are that band is answered the same way ([answerLpBand9178]).
     */
    private val LP_ANSWERED_9178 = setOf("LP_UNLOCKED_CONFIRMED_8522", "LP_LOCK_BELOW_REQUIRED_8522", "LP_OWNERSHIP_PROOF_PENDING_8522")
    const val LP_REASON_9178 = "READY_POCKET_LP_9178"

    /** Pure: does a carried coin ([carriedNow]) answer the LP result [r]? Only the lock and the ownership proof. */
    internal fun answersLpPure9178(r: com.lifecyclebot.engine.LiquidityOwnership8522.Result, carriedNow: Boolean): Boolean =
        SAFETY_ANSWERED_9185 && carriedNow && r.status != com.lifecyclebot.engine.LiquidityOwnership8522.Status.PROVEN && r.reason in LP_ANSWERED_9178

    /**
     * V5.0.9184 §THE_POCKET_ANSWERS_THE_LP_ONLY_WHERE_ITS_RECORD_HAS_NO_RUGS — 2 Dec, 5.0.9181: the pocket's four live buys were
     * all PumpSwap-venue coins (research rows venue 1) and three of them went to -92..-100 % inside their hour (Warren, 5mCTXjeV,
     * 巴菲特 Nu4Q4wsx: two of them pool pulls the LP answer had let through). The bank behind 9178's answer: PumpSwap pocket rows
     * n353 with a low at or under -80 % in 12.2 %, and 32.6 % of the 132 whose hour recorded any low (63 % recorded none);
     * Meteora n788: 0.1 % / 0.5 %. The owner's export of 2 Dec 12:18 (29 Nov - 2 Dec): PumpSwap pocket n92 rug 25 % (the
     * best-observed labels, 31+ accepted marks, rug 36 % and mean net +1.0 %), Meteora n134 rug 0 %. The pocket's record still
     * answers the LP door for a coin on a known venue other than PumpSwap; a PumpSwap or unread venue meets the LP door as before.
     * Pure: is the coin's venue code ([LearnerColumns8798.venueOf]) one whose record lets the pocket answer its LP?
     */
    internal fun lpVenueAnswered9184(venueCode: Double): Boolean = venueCode.isFinite() && venueCode != VENUE_PUMPSWAP_9184
    internal const val VENUE_PUMPSWAP_9184 = 1.0
    private val lpVenueRefused9184 = AtomicLong(0L)

    private val testVenues9184 = ConcurrentHashMap<String, Double>()
    internal fun venueForTest9184(mint: String, code: Double) { testVenues9184[mint] = code }

    /** The venue code of [mint]'s live token state, NaN when unread. */
    internal fun venueCode9184(mint: String): Double {
        testVenues9184[mint]?.let { return it }
        return try {
            val ts = com.lifecyclebot.engine.BotService.status.tokens[mint]
            if (ts == null) Double.NaN
            else LearnerColumns8798.venueOf(mint, ts.tokenMap.venue, ts.tokenMap.dexId, ts.lastPriceDex, ts.tokenMap.migratedOrGraduated,
                poolDex = com.lifecyclebot.network.DexPools8285.dataPool8285(mint)?.dexId.orEmpty())
        } catch (_: Throwable) { Double.NaN }
    }

    /** A carried coin whose LP the pocket may answer: carried, and on a venue [lpVenueAnswered9184] admits (counted when not). */
    internal fun carriesLp9184(mint: String, nowMs: Long): Boolean {
        if (!SAFETY_ANSWERED_9185 || !carries9177(mint, nowMs)) return false   // V5.0.9185
        if (lpVenueAnswered9184(venueCode9184(mint))) return true
        lpVenueRefused9184.incrementAndGet()
        return false
    }

    /** PreTradeHardGate / BuyRouteSafety8522: the LP answer for [mint]; [raw] = the LP-state record's own probe (files it unanswered). */
    fun answerLp9178(r: com.lifecyclebot.engine.LiquidityOwnership8522.Result, mint: String, nowMs: Long, raw: Boolean, quiet: Boolean = false): com.lifecyclebot.engine.LiquidityOwnership8522.Result {
        // superseded by V5.0.9184 — the venue is read too; was "!answersLpPure9178(r, carries9177(mint, nowMs))"
        if (raw || !answersLpPure9178(r, carriesLp9184(mint, nowMs))) return r
        noteAnswered9177("LP_${r.status.name}", quiet)
        return com.lifecyclebot.engine.LiquidityOwnership8522.Result(com.lifecyclebot.engine.LiquidityOwnership8522.Status.PROVEN, LP_REASON_9178,
            "measured READY pocket carried; was ${r.reason}: ${r.detail.take(120)}")
    }

    /** Pure: is every hard-safety reason in [hardReasons] the safety checker's live LP band ("LP only N% locked ...")? */
    internal fun lpBandOnly9178(hardReasons: List<String>): Boolean = hardReasons.isNotEmpty() && hardReasons.all { it.startsWith("LP only ") }

    /** CandidateAdmission8136.candidateFor8136: a HARD_BLOCK [refusal] whose only reasons are the LP band, answered for a carried coin. */
    fun answerLpBand9178(refusal: String?, hardReasons: List<String>, mint: String, nowMs: Long = System.currentTimeMillis()): String? {
        if (refusal == null || !refusal.startsWith("HARD_BLOCK:") || !lpBandOnly9178(hardReasons) || !carriesLp9184(mint, nowMs)) return refusal   // V5.0.9184 — + venue
        noteAnswered9177("ADMISSION_LP_BAND")
        return null
    }

    /** TokenSafetyChecker (LIVE): is [mint] of the pocket's observable shape (off pump.fun, liq >= $8.7k, launch age <= 10 min)? */
    fun pocketShape9178(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean = try {
        val ts = com.lifecyclebot.engine.BotService.status.tokens[mint]
        if (ts == null) false else {
            val raw = EdgeModel8537.rawFor8610(ts, "", nowMs)
            SAFETY_ANSWERED_9185 && inPocket9161(mint, raw.liq, raw.ageMin, PocketFunnel9125.PRED_MIN_9177) && lpVenueAnswered9184(venueCode9184(mint))   // V5.0.9184 / 9185
        }
    } catch (_: Throwable) { false }

    /** CandidateAdmission8136 (LIVE): what the admission decided of a coin that carried the pocket — counted, never acted on. */
    fun noteAdmission9161(terminal: String, reason: String) {
        val k = "$terminal:${reason.take(48)}"
        if (admission.size < 64 || admission.containsKey(k)) admission.computeIfAbsent(k) { AtomicLong(0L) }.incrementAndGet()
    }

    private fun ensureLoaded() {
        if (ready || loading) return
        synchronized(this) { if (ready || loading) return; loading = true }
        io.execute {
            // seeded by the one shared read of the dataset (DatasetReplay8863); a live label queued behind it is filed after.
            try {
                ready = DatasetReplay8863.await8863()
                if (!ready) PipelineHealthCollector.labelInc("READY_POCKET_9161_LOAD_FAILED")
            } catch (_: Throwable) { try { PipelineHealthCollector.labelInc("READY_POCKET_9161_LOAD_FAILED") } catch (_: Throwable) {} }
            finally { loading = false }
        }
    }

    /** DatasetReplay8863: one accepted row of the device's own labelled decisions, oldest first as they were written. */
    internal fun seedRow8863(o: JSONObject) {
        fun d(k: String) = if (o.isNull(k)) Double.NaN else o.optDouble(k, Double.NaN)
        if (!o.optBoolean("admitted", false)) return
        val net = d("net"); if (!net.isFinite()) return
        // V5.0.9203/9204 — only a row whose label saw the coin (LabelSight9204: "sawLow9204"); rows before 9204 carry no verdict
        if (!LabelSight9204.rowSeen9204(o)) { seedSkipped9203.incrementAndGet(); return }
        val mint = ResearchAsset9085.identity(o)
        if (!inPocket9161(mint, d("liq"), d("age"), d("pred"))) return
        val key = key9161(o.optString("lane")) ?: return
        add(mint, key, o.optLong("t", 0L), net)
    }
    private val seedSkipped9203 = AtomicLong(0L)

    /** Brief: every lane's pocket record (* = proven), how often each served as evidence, and what the admission did with it. */
    fun statusLine9161(): String {
        val recs = cells.entries.map { (k, c) -> synchronized(c) { Triple(k, doubleArrayOf(c.n, c.sum, c.sq, c.ran), PayingCell8723.paying8723(c.n, c.sum, c.sq)) } }
            .sortedByDescending { it.second[0] }
            .joinToString(",") { (k, r, p) -> "${k.removeSuffix("_READY9161")}=n${r[0].toInt()}/${"%+.1f".format(java.util.Locale.US, r[1] / r[0])}%/run${(100.0 * r[3] / r[0]).toInt()}%${if (p) "*" else ""}" }
            .ifBlank { "-" }
        val used = served.entries.sortedBy { it.key }.joinToString(",") { "${it.key.removeSuffix("_READY9161")}=${it.value.get()}" }.ifBlank { "-" }
        val adm = admission.entries.sortedByDescending { it.value.get() }.take(8).joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }
        val ans = answered.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }
        return "readyPocket9161{${if (ready) "ready" else "loading"} filed=${learned.get()} unseenNotFiled9203=${unseen9203.get()} seedSkipped9203=${seedSkipped9203.get()} lanes{$recs} served{$used} liveAdmission{$adm} answered9177{$ans} lpVenueRefused9184=${lpVenueRefused9184.get()} " +
            "rule=a READY meme coin off pump.fun with liq>=\$8.7k, forecast>=0, launch age<=10 min (V5.0.9177) carries its lane's pocket record as " +
            "admission evidence once that record is proven (n>=30, mean>2SE, decaying) on labels that saw the coin (>3 marks this run, V5.0.9203; " +
            "no dataset seed); then it is judged on its own live door and its lower bound answers a weaker hand-built move. Every safety door " +
            "binds (V5.0.9185/9203)}"
    }

    internal fun writeSeed9043(out: java.io.DataOutputStream) {
        out.writeLong(learned.get())
        out.writeInt(cells.size)
        for ((key, cell) in cells) synchronized(cell) {
            out.writeUTF(key); out.writeDouble(cell.n); out.writeDouble(cell.sum); out.writeDouble(cell.sq); out.writeDouble(cell.ran)
        }
        out.writeInt(lastFiled.size)
        for ((key, at) in lastFiled) { out.writeUTF(key); out.writeLong(at) }
    }

    internal fun readSeed9043(input: java.io.DataInputStream) {
        clearSeed9043()
        learned.set(input.readLong().also { require(it >= 0L) })
        repeat(DatasetSeedCheckpoint9043.count(input)) {
            val key = input.readUTF()
            val cell = Cell()
            cell.n = DatasetSeedCheckpoint9043.finite(input).also { require(it >= 0.0) }
            cell.sum = DatasetSeedCheckpoint9043.finite(input)
            cell.sq = DatasetSeedCheckpoint9043.finite(input).also { require(it >= 0.0) }
            cell.ran = DatasetSeedCheckpoint9043.finite(input).also { require(it >= 0.0) }
            require(cells.putIfAbsent(key, cell) == null) { "duplicate checkpoint cell" }
        }
        repeat(DatasetSeedCheckpoint9043.count(input)) {
            val key = input.readUTF(); val at = input.readLong()
            require(lastFiled.putIfAbsent(key, at) == null) { "duplicate checkpoint observation" }
        }
    }

    internal fun clearSeed9043() { cells.clear(); learned.set(0L); lastFiled.clear() }

    internal fun resetForTests9161() { clearSeed9043(); served.clear(); admission.clear(); carried.clear(); answered.clear(); testVenues9184.clear(); lpVenueRefused9184.set(0L); ready = true; loading = false }
    internal fun carryForTest9177(mint: String, atMs: Long) { carried[mint] = atMs }
    internal fun addForTest9161(mint: String, lane: String, atMs: Long, net: Double) { key9161(lane)?.let { add(mint, it, atMs, net) } }
    internal fun recordForTest9161(lane: String): DoubleArray? = key9161(lane)?.let { recordOf(it) }
}
