package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.PipelineHealthCollector
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8874 §WHERE_THE_SCORE_AND_THE_FORECAST_AGREE — owner, 20 Nov: "please finish out the full list of work from our
 * document please and remember this has to boost profits and return to capturing runners". The plan's first admit path:
 * the coins on which the V3 score and the edge model's forecast agree.
 *
 * The owner's edge datasets, 9-19 Nov (178,113 labelled decisions after EdgeModel8537.replayAccept8642's own rules: filled,
 * venue-scoped, a new price seen), one label per coin per lane per 15 minutes, gain kept to the pocket cap: coins NOT minted
 * on pump.fun, at a $5k-$20k cap, with a V3 score of 23 or more and a forecast of +10 % or more. 611 lane labels, +35.2 %
 * net each at the label. Per lane, mean less two standard errors: MANIPULATED n81 +40.5 % (+23.8), CORE n71 +44.3 (+24.9),
 * EXPRESS n70 +34.6 (+16.3), MOONSHOT n68 +36.2 (+17.3), SHITCOIN n66 +40.1 (+20.8), CYCLIC n58 +36.7 (+14.9), QUALITY n47
 * +26.4 (+3.6), BLUECHIP n45 +30.9 (+8.0), TREASURY n35 +23.2 (+2.7) — each positive in both halves of the period, on 7-10
 * separate days; CASHGEN and PROJECT_SNIPER are positive but not yet proven. One coin per day: positive on every day from
 * 9 to 19 Nov. The same rule on pump.fun mints: n47, +0.8 %. Nearly every one of these coins is under five minutes old.
 * About three in four of them already sat in a proven PayingCell8723 cell at the moment of decision; the rest (141 lane
 * labels, +31.4 %) carried no admitting evidence.
 *
 * This is PayingCell8723's machinery on that pocket: one record per LANE (8724: a lane is authorised only by its own labels,
 * at its own horizon and cost), decaying, net as printed (no stop assumed), the gain kept to the pocket cap, PROVEN at 30+
 * labels with the mean above zero by two standard errors, seeded from the device's own dataset (DatasetReplay8863) and then
 * filed from every live label (EdgeModel8537.learn). A coin in the pocket whose lane's record is proven carries it as
 * market-cell evidence (CandidateAdmission8136), with the same precedence as a paying cell: it answers the lane-wide priors
 * and the generic unobserved-flow / unread-stage waits; hard safety, structure, sellability, the LP-lock rule, executable
 * economics, the coin's own chart shapes and the losing record of the setup it trades as all still outrank it. A lane
 * whose pocket stops paying stops admitting by itself. The sizing is the lane's own.
 */
object AgreementPocket8874 {
    private const val V3_MIN_8874 = 23.0
    private const val FORECAST_MIN_PCT_8874 = 10.0
    private const val MCAP_LO_USD_8874 = 5_000.0
    private const val MCAP_HI_USD_8874 = 20_000.0
    const val KIND_8874 = "AGREEMENT_POCKET"
    private const val MIN_N = PayingCell8723.MIN_N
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
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "agreement8874").apply { isDaemon = true } }

    /** Pure: is a coin minted at [mint], at [mcapUsd], with V3 score [v3] and forecast [predPct] (net %) in the pocket? */
    fun inPocket8874(mint: String, mcapUsd: Double, v3: Double, predPct: Double): Boolean =
        // V5.0.8878 — a Solana mint: the dataset also labels the EVM desks' coins ("bsc|0x..."), which are not this pocket
        com.lifecyclebot.network.HeliusSolanaScope7819.isSolanaMint7819(mint) && MarketCohort8701.origin8701(mint) == "OTHER" &&
            mcapUsd.isFinite() && mcapUsd >= MCAP_LO_USD_8874 && mcapUsd < MCAP_HI_USD_8874 &&
            v3.isFinite() && v3 >= V3_MIN_8874 && predPct.isFinite() && predPct >= FORECAST_MIN_PCT_8874

    /** Pure: the record [lane]'s pocket coins are filed under; null for a blank lane. */
    fun key8874(lane: String): String? = lane.trim().uppercase().takeIf { it.isNotBlank() }?.let { "${it}_AGREE" }

    /** V5.0.9204 — labels (live or seed rows) not filed because they never saw their coin (LabelSight9204). */
    private val unseen9204 = AtomicLong(0L)
    internal fun unseenLine9204(): String = "agreementUnseenNotFiled9204=${unseen9204.get()}"

    private fun add(mint: String, key: String, atMs: Long, net: Double) {
        val last = lastFiled["$mint|$key"]
        if (last != null && atMs >= last && atMs - last < REFILE_MS) return
        if (lastFiled.size > 20_000) lastFiled.entries.removeIf { atMs - it.value > REFILE_MS }
        lastFiled["$mint|$key"] = atMs
        addCoin8895(mint, key.removeSuffix("_AGREE"), atMs, net)   // V5.0.8895 — and the coin record
        val y = PayingCell8723.outcome8723(net)
        val c = cells.getOrPut(key) { Cell() }
        synchronized(c) {
            c.n = c.n * DECAY + 1.0; c.sum = c.sum * DECAY + y; c.sq = c.sq * DECAY + y * y
            c.ran = c.ran * DECAY + (if (net >= 100.0) 1.0 else 0.0)
        }
        learned.incrementAndGet()
    }

    /** EdgeModel8537.learn: file one labelled decision when its coin was in the pocket at the decision. */
    fun learn8874(mint: String, lane: String, mcapUsd: Double, v3: Double, predPct: Double, net: Double, atMs: Long) {
        if (!net.isFinite() || !inPocket8874(mint, mcapUsd, v3, predPct)) return
        val key = key8874(lane) ?: return
        // V5.0.9204 — the lane record and the coin record file only a label that saw its coin (LabelSight9204)
        if (!LabelSight9204.seen9204()) { unseen9204.incrementAndGet(); return }
        ensureLoaded()
        io.execute { try { DatasetReplay8863.afterSeed9043 { ready = true; add(mint, key, atMs, net) } } catch (_: Throwable) {} }
    }

    private fun recordOf(key: String): DoubleArray? {
        if (!ready) { ensureLoaded(); return null }
        val c = cells[key] ?: return null
        return synchronized(c) { doubleArrayOf(c.n, c.sum, c.sq, c.ran) }
    }

    /** Pure: the admission record of a lane's pocket [r] = (n, sum, sum of squares, runners), when it is proven to pay. */
    fun evidenceOf8874(key: String, r: DoubleArray?): CandidateAdmission8136.Evidence8136? {
        if (r == null || r.size < 4 || !PayingCell8723.paying8723(r[0], r[1], r[2])) return null
        val m = r[1] / r[0]
        val se = kotlin.math.sqrt(((r[2] / r[0]) - m * m).coerceAtLeast(0.0) / r[0])
        // carried at the proof's own margin, as PayingCell8723 does: the admission's mean - SE is the proven lower bound
        return CandidateAdmission8136.Evidence8136(KIND_8874, key, r[0].toInt(), m, PROOF_SE * se, runnerRate = r[3] / r[0])
    }

    /**
     * CandidateAdmission8136.candidateFor8136: [ts] in [lane] as admission evidence when the coin is in the pocket now
     * ([predPct] = the edge model's forecast for this decision) and the lane's pocket record is proven, else null.
     */
    fun evidence8874(ts: TokenState, lane: String, predPct: Double?, nowMs: Long = System.currentTimeMillis()): CandidateAdmission8136.Evidence8136? = try {
        val pred = predPct ?: Double.NaN
        val solana = try { com.lifecyclebot.network.HeliusSolanaScope7819.isSolanaMint7819(ts.mint) } catch (_: Throwable) { false }
        if (!solana || !pred.isFinite() || pred < FORECAST_MIN_PCT_8874 || MarketCohort8701.origin8701(ts.mint) != "OTHER") null else {
            val raw = EdgeModel8537.rawFor8610(ts, lane, nowMs)
            val key = key8874(raw.lane)
            if (key == null || !inPocket8874(ts.mint, raw.mcap, raw.v3, pred)) null
            else (evidenceOf8874(key, recordOf(key)) ?: coinEvidence8895(raw.lane, recordOf(key)))   // V5.0.8895 — then the coin record
                ?.also { e -> served.computeIfAbsent(e.id) { AtomicLong(0L) }.incrementAndGet() }
        }
    } catch (_: Throwable) { null }

    /**
     * V5.0.8928 — ExploreLive8733: is [ts] in the pocket in a lane whose pocket record (or the coin record) is proven, at a
     * cap of [capLoUsd] up to the pocket's ceiling? The forecast is each proven lane's own quiet verdict (no side effects).
     * Returns that lane, or null.
     */
    // superseded by V5.0.8939 — provenLaneFor8928 (its one caller the careful path) is pocketVerdict8939 below, which asks the
    // coin's V3 only when told to and names a miss
    /**
     * V5.0.8939 §THE_CAREFUL_PATH_TAKES_ITS_PROVEN_COHORT — owner, 22 Nov 14:57: "where's the trade volume gone? where are the
     * big winners????". The one refused cohort in the research rows that pays at the hour is the paying-cell coins the buy door
     * left waiting on a safety proof (LPSTATE8725_PENDING, 20-22 Nov, one row per coin): n107 +20.3 % +-6.6; with a forecast
     * of +10 % or more at a $10k-$20k cap n46 +44.2 % +-7.5, median +31.2 %, both halves positive (+42.2 / +46.2), ex-top-3
     * +34.9 %, 2 % drained. The careful path (ExploreLive8733) also asked the agreement pocket's V3 >= 23 of the coin, which
     * halves that cohort: V3 >= 23 n24 +55.6 %, V3 under 23 n22 +31.8 % +-8.1 — both pay. With [requireV3] false the coin's
     * own V3 is not asked; the lane must still carry the pocket's proven evidence and the coin its forecast, cap and origin.
     * Pure apart from the records; (lane or null, why not: ORIGIN / CAP / V3 / NO_LANE_EVIDENCE / FORECAST, else IN).
     */
    fun pocketVerdict8939(ts: TokenState, capLoUsd: Double, nowMs: Long = System.currentTimeMillis(), requireV3: Boolean = true): Pair<String?, String> = try {
        val solana = try { com.lifecyclebot.network.HeliusSolanaScope7819.isSolanaMint7819(ts.mint) } catch (_: Throwable) { false }
        if (!solana || MarketCohort8701.origin8701(ts.mint) != "OTHER") null to "ORIGIN" else {
            val base = EdgeModel8537.rawFor8610(ts, EdgeModel8537.LANES.first(), nowMs)
            if (!base.mcap.isFinite() || base.mcap < capLoUsd || base.mcap >= MCAP_HI_USD_8874) null to "CAP"
            else if (requireV3 && !(base.v3 >= V3_MIN_8874)) null to "V3"
            else {
                val coin = coinRecord8895()
                val research = researchRecord8929()   // V5.0.8929 — the research rows' coin record, which a learning reset leaves
                val books8947 = arrayOf(coinValues8947(), researchValues8947())   // V5.0.8947 — the same records, graded per coin
                val lanes = EdgeModel8537.LANES.filter { l ->
                    val laneRec = key8874(l)?.let { recordOf(it) }
                    key8874(l)?.let { evidenceOf8874(it, laneRec) } != null || coinEvidenceOf8895(l, laneRec, coin) != null ||
                        coinEvidenceOf8895(l, laneRec, research) != null || cautious8947(l, laneRec, *books8947)
                }
                if (lanes.isEmpty()) null to "NO_LANE_EVIDENCE" else {
                    val v = EdgeModel8537.quietVerdicts8869(ts, lanes, nowMs)
                    // the pocket's own test of the coin, its V3 asked only when [requireV3]
                    val lane = lanes.firstOrNull { l -> v[l]?.predPct?.let { it.isFinite() &&
                        inPocket8874(ts.mint, base.mcap, if (requireV3) base.v3 else V3_MIN_8874, it) } == true }
                    if (lane == null) null to "FORECAST" else lane to "IN"
                }
            }
        }
    } catch (_: Throwable) { null to "ERROR" }

    /** CandidateAdmission8136 (LIVE): what the admission decided of a coin that carried the pocket — counted, never acted on. */
    fun noteAdmission8874(terminal: String, reason: String) {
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
                if (!ready) PipelineHealthCollector.labelInc("AGREEMENT_POCKET_8874_LOAD_FAILED")
            }
            catch (_: Throwable) { try { PipelineHealthCollector.labelInc("AGREEMENT_POCKET_8874_LOAD_FAILED") } catch (_: Throwable) {} }
            finally { loading = false }
        }
    }

    /** DatasetReplay8863: one accepted row of the device's own labelled decisions, oldest first as they were written. */
    internal fun seedRow8863(o: JSONObject) {
        fun d(k: String) = if (o.isNull(k)) Double.NaN else o.optDouble(k, Double.NaN)
        val net = d("net"); if (!net.isFinite()) return
        if (!LabelSight9204.rowSeen9204(o)) { unseen9204.incrementAndGet(); return }   // V5.0.9204 — only a row that saw its coin
        val mint = ResearchAsset9085.identity(o)
        if (!inPocket8874(mint, d("mcap"), d("v3"), d("pred"))) return
        val key = key8874(o.optString("lane")) ?: return
        add(mint, key, o.optLong("t", 0L), net)
    }

    /** Brief: every lane's pocket record, which are proven, how often each admitted evidence, and what the admission did. */
    fun statusLine8874(): String {
        val rows = cells.entries.map { (k, c) -> synchronized(c) { Triple(k, doubleArrayOf(c.n, c.sum, c.sq, c.ran), PayingCell8723.paying8723(c.n, c.sum, c.sq)) } }
            .sortedByDescending { it.second[0] }
        val recs = rows.joinToString(",") { (k, r, p) ->
            "${k.removeSuffix("_AGREE")}=n${r[0].toInt()}/${"%+.1f".format(r[1] / r[0])}%/run${(100.0 * r[3] / r[0]).toInt()}%${if (p) "*" else ""}" }.ifBlank { "-" }
        val used = served.entries.sortedBy { it.key }.joinToString(",") { "${it.key.removeSuffix("_AGREE")}=${it.value.get()}" }.ifBlank { "-" }
        val adm = admission.entries.sortedByDescending { it.value.get() }.take(8).joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }
        val coin = coinRecord8895()
        val coinLine = if (coin[0] < 1.0) "n0" else "n${coin[0].toInt()}/${"%+.1f".format(coin[1] / coin[0])}%±${"%.1f".format(se8895(coin))}" +
            "/run${(100.0 * coin[3] / coin[0]).toInt()}%${if (PayingCell8723.paying8723(coin[0], coin[1], coin[2])) "*" else ""}"
        return "agreement8874[ready=$ready learned=${learned.get()} ${unseenLine9204()} coins8895{$coinLine} ${researchLine8929()} " +
            "proof8947{coins=${ProofBar8947.line8947(coinValues8947())} research=${ProofBar8947.line8947(researchValues8947())}} lanes{$recs} carried{$used} liveAdmission{$adm} " +
            "rule=not pump.fun, cap \$5k-\$20k, V3>=${V3_MIN_8874.toInt()}, forecast>=+${FORECAST_MIN_PCT_8874.toInt()}%; per lane, one label per coin per 15 min, " +
            "* = n>=${MIN_N.toInt()} mean-${PROOF_SE.toInt()}SE>0 (admits as market-cell evidence); 8895: the last $COIN_WINDOW_8895 pocket coins, each at its " +
            "worst meme-lane label, prove the pocket for every meme lane whose own pocket labels are not proven losing]"
    }


    // ── V5.0.8895 §THE_POCKET_IS_PROVEN_ON_COINS ──
    // Owner, 20 Nov: "how do we improve the trade selection logic?? ... you have to stop saying it cant find runners". 8874's
    // pocket had admitted no coin: its proof is per lane at 30 labels, and the same coins are split over 16 lane records — on
    // 5.0.8893 the largest held 25 (MOONSHOT +42.7 %, MANIPULATED n24 +52.5 %, EXPRESS n22 +35.1 %, CORE n20 +61.5 % ...,
    // carried{-}); the phone's dataset replay starts at its learning line, so it never caught up. Counted on COINS the same
    // rule is already proven: 17-20 Nov edge dataset, first decision per coin, 46 coins at +42.8 % +-10.2 (median +30.7 %,
    // 80 % won, +28.9 % without the best three), 3 of them lost half or more inside 15 minutes.
    // The coin record: the last [COIN_WINDOW_8895] pocket coins, each held ONCE at its WORST meme-lane label (outcome8723:
    // gain kept to the pocket cap, a total loss -100 %) among the labels of its first 15 minutes — the 8724 audit's point that
    // one lane's outcome must not authorise another is met by giving every lane the outcome of the lane that did worst on
    // that coin. It proves on the paying cell's own bar (30 coins, mean above zero by two SE). A meme lane carries it when its
    // own per-lane pocket record has not been proven LOSING (30 labels, mean below zero by two SE); a lane whose own record
    // proves first keeps using that one. It is the same evidence kind with the same precedence as before: every hard safety
    // check, the LP-lock rule, sellability, executable economics, the coin's own avoid shapes and the named setup it trades as
    // still decide. Nothing is refused here that was not refused before.
    private const val COIN_WINDOW_8895 = 200
    private const val COIN_REVISE_MS_8895 = 15L * 60_000L
    const val COIN_ID_8895 = "COINS_AGREE"
    private class Coin8895(val firstMs: Long, var worstNet: Double)
    private val coins8895 = LinkedHashMap<String, Coin8895>()   // guarded by itself; oldest first

    /** Pure: is [lane] a meme lane whose labels file the coin record (EdgeModel8537.LANES)? */
    internal fun memeLane8895(lane: String): Boolean = lane.trim().uppercase() in EdgeModel8537.LANES

    private fun addCoin8895(mint: String, lane: String, atMs: Long, net: Double) {
        if (!memeLane8895(lane) || !net.isFinite()) return
        synchronized(coins8895) {
            val c = coins8895[mint]
            if (c == null) {
                coins8895[mint] = Coin8895(atMs, net)
                while (coins8895.size > COIN_WINDOW_8895) coins8895.remove(coins8895.keys.first())
            } else if (kotlin.math.abs(atMs - c.firstMs) < COIN_REVISE_MS_8895 && net < c.worstNet) c.worstNet = net
        }
    }

    /** (n, sum, sum of squares, runners) of the coin record: each coin at its worst meme-lane label. */
    internal fun coinRecord8895(): DoubleArray = synchronized(coins8895) {
        var n = 0.0; var sum = 0.0; var sq = 0.0; var ran = 0.0
        for (c in coins8895.values) {
            val y = PayingCell8723.outcome8723(c.worstNet)
            n += 1.0; sum += y; sq += y * y; if (c.worstNet >= 100.0) ran += 1.0
        }
        doubleArrayOf(n, sum, sq, ran)
    }

    private fun se8895(r: DoubleArray): Double {
        if (r[0] < 2.0) return Double.NaN
        val m = r[1] / r[0]
        return kotlin.math.sqrt(((r[2] / r[0]) - m * m).coerceAtLeast(0.0) / r[0])
    }

    /** Pure: is a lane pocket record [r] (n, sum, sq, ...) proven LOSING — the mirror of PayingCell8723.paying8723? */
    internal fun losing8895(r: DoubleArray?): Boolean {
        if (r == null || r.size < 3 || !(r[0] >= MIN_N)) return false
        val m = r[1] / r[0]
        val se = kotlin.math.sqrt(((r[2] / r[0]) - m * m).coerceAtLeast(0.0) / r[0])
        return m.isFinite() && se.isFinite() && m + PROOF_SE * se < 0.0
    }

    /** Pure: the coin record [coin] as [lane]'s evidence, given that lane's own pocket record [laneRecord]; null unless it proves. */
    internal fun coinEvidenceOf8895(lane: String, laneRecord: DoubleArray?, coin: DoubleArray): CandidateAdmission8136.Evidence8136? {
        if (!memeLane8895(lane) || losing8895(laneRecord) || !PayingCell8723.paying8723(coin[0], coin[1], coin[2])) return null
        val m = coin[1] / coin[0]
        return CandidateAdmission8136.Evidence8136(KIND_8874, COIN_ID_8895, coin[0].toInt(), m, PROOF_SE * se8895(coin), runnerRate = coin[3] / coin[0])
    }

    private fun coinEvidence8895(lane: String, laneRecord: DoubleArray?): CandidateAdmission8136.Evidence8136? =
        if (!ready || ProofBar8947.tier8947(coinValues8947()) != ProofBar8947.FULL_8947) null   // V5.0.8947 — full size only on FULL
        else coinEvidenceOf8895(lane, laneRecord, coinRecord8895())

    /** V5.0.8947 — the coin record's outcomes, one per coin, oldest first (as [coinRecord8895] grades them). */
    internal fun coinValues8947(): List<Double> = synchronized(coins8895) { coins8895.values.map { PayingCell8723.outcome8723(it.worstNet) } }

    /** V5.0.8947 — the research coin record's outcomes, one per coin, oldest first; empty until the file has been read. */
    internal fun researchValues8947(): List<Double> {
        ensureResearch8929()
        if (!researchReady8929) return emptyList()
        return synchronized(research8929) { research8929.values.map { PayingCell8723.outcome8723(it.worstNet) } }
    }

    /** V5.0.8947 — Pure: [lane] may open the careful path on a per-coin record graded CAUTIOUS or better (20+ coins that hold). */
    internal fun cautious8947(lane: String, laneRecord: DoubleArray?, vararg books: List<Double>): Boolean =
        memeLane8895(lane) && !losing8895(laneRecord) && books.any { ProofBar8947.tier8947(it) >= ProofBar8947.CAUTIOUS_8947 }

    internal fun addCoinForTest8895(lane: String, mint: String, net: Double, atMs: Long) = addCoin8895(mint, lane, atMs, net)

    // ── V5.0.8929 §THE_POCKET_SURVIVES_A_RESET ──
    // Owner, 22 Nov 04:12: "I reset learning to clear bad learnt data". The reset's learning line made the dataset replay refuse
    // all 101,408 rows (datasetSeed8863 parsed=0), so every lane record and the 8895 coin record restarted at zero and 8928's
    // careful path refused all 119 coins it saw as NOT_IN_POCKET. The research rows (ResearchRows8877: each decision's
    // executable hour net, after cost) are observations, not learned weights, and the reset leaves them. On the owner's
    // 20-21 Nov rows the pocket (not pump.fun, $5k-$20k, V3 >= 23, forecast >= +10 %, each coin once at its worst meme-lane
    // hour read within 15 minutes of its first) is 62 coins at +40.8 % +-8.1 (lower bound +24.7 %; 20 Nov +33.7, 21 Nov +45.2).
    // This is a third coin record built the 8895 way from those rows: seeded from the device's research file, filed from
    // every hour row as it is written. It proves on the same bar (30 coins, mean above zero by two SE) and serves ONLY
    // ExploreLive8733's careful path ([pocketVerdict8939]); the full-size admission (evidence8874) is unchanged.
    private const val HOUR_MS_8929 = 3_600_000L
    private val research8929 = LinkedHashMap<String, Coin8895>()   // guarded by itself; oldest first
    @Volatile private var researchReady8929 = false
    @Volatile private var researchLoading8929 = false
    private val researchRows8929 = AtomicLong(0L)

    /** Pure: one research row (ResearchRows8877.line8877) as the pocket's (mint, time, hour net), or null when not a pocket coin's meme-lane hour read. */
    internal fun researchRow8929(o: JSONObject): Triple<String, Long, Double>? {
        if (o.optLong("horizonMs", 0L) != HOUR_MS_8929) return null
        fun d(k: String) = if (o.isNull(k)) Double.NaN else o.optDouble(k, Double.NaN)
        val net = ResearchRows8877.rowNet8983(o)   // V5.0.8983 row reader; V5.0.8992 — an unpriced read is unknown, not filed
        val mint = ResearchAsset9085.identity(o)
        if (!net.isFinite() || !memeLane8895(o.optString("lane")) || !inPocket8874(mint, d("mcap"), d("v3"), d("pred"))) return null
        return Triple(mint, o.optLong("t", 0L), net)
    }

    private fun addResearch8929(mint: String, atMs: Long, net: Double) {
        researchRows8929.incrementAndGet()
        synchronized(research8929) {
            val c = research8929[mint]
            if (c == null) {
                research8929[mint] = Coin8895(atMs, net)
                while (research8929.size > COIN_WINDOW_8895) research8929.remove(research8929.keys.first())
            } else if (kotlin.math.abs(atMs - c.firstMs) < COIN_REVISE_MS_8895 && net < c.worstNet) c.worstNet = net
        }
    }

    /** ResearchRows8877.note8877: every hour row as it is written (cheap text test first). */
    fun learnLine8929(line: String) {
        if (!line.contains("\"horizonMs\":3600000") || line.contains("\"pred\":null")) return
        ensureResearch8929()
        try { researchRow8929(JSONObject(line))?.let { (m, t, n) -> addResearch8929(m, t, n) } } catch (_: Throwable) {}
    }

    /** (n, sum, sum of squares, runners) of the research coin record; empty until the file has been read. */
    internal fun researchRecord8929(): DoubleArray {
        ensureResearch8929()
        if (!researchReady8929) return doubleArrayOf(0.0, 0.0, 0.0, 0.0)
        return synchronized(research8929) {
            var n = 0.0; var sum = 0.0; var sq = 0.0; var ran = 0.0
            for (c in research8929.values) {
                val y = PayingCell8723.outcome8723(c.worstNet)
                n += 1.0; sum += y; sq += y * y; if (c.worstNet >= 100.0) ran += 1.0
            }
            doubleArrayOf(n, sum, sq, ran)
        }
    }

    /** Seed once from the device's research file, oldest first (streamed). */
    private fun ensureResearch8929() {
        if (researchReady8929 || researchLoading8929) return
        synchronized(research8929) { if (researchReady8929 || researchLoading8929) return; researchLoading8929 = true }
        io.execute {
            try { com.lifecyclebot.engine.JobCost8813.measureBackground8817("agreementLoad9367") {   // V5.0.9371 — takes the batch turn   // V5.0.9367 — its own thread's bytes and wall (JobCost8813)
                // V5.0.8990 — the shipped rows first, then the device's own (the window keeps the newest coins)
                ResearchRows8877.forEachSeedLine8990 { l ->
                    if (l.contains("\"horizonMs\":3600000") && !l.contains("\"pred\":null"))
                        try { researchRow8929(JSONObject(l))?.let { (m, t, n) -> addResearch8929(m, t, n) } } catch (_: Throwable) {}
                }
                ResearchRows8877.file8877()?.takeIf { it.exists() }?.useLines { lines ->
                    lines.forEach { l ->
                        if (l.contains("\"horizonMs\":3600000") && !l.contains("\"pred\":null"))
                            try { researchRow8929(JSONObject(l))?.let { (m, t, n) -> addResearch8929(m, t, n) } } catch (_: Throwable) {}
                    }
                }
            }; researchReady8929 = true } catch (_: com.lifecyclebot.engine.JobCost8813.BatchDeferred9043) {   // V5.0.9371 — deferred: asked again on the next read
            } catch (_: Throwable) { researchReady8929 = true; try { PipelineHealthCollector.labelInc("AGREEMENT_RESEARCH_8929_LOAD_FAILED") } catch (_: Throwable) {} }
            finally { researchLoading8929 = false }
        }
    }

    private fun researchLine8929(): String {
        val r = researchRecord8929()
        return if (r[0] < 1.0) "research8929{${if (researchReady8929) "n0" else "loading"}}"
        else "research8929{n${r[0].toInt()}/${"%+.1f".format(r[1] / r[0])}%±${"%.1f".format(se8895(r))}/run${(100.0 * r[3] / r[0]).toInt()}%" +
            "${if (PayingCell8723.paying8723(r[0], r[1], r[2])) "*" else ""} rows=${researchRows8929.get()}}"
    }

    internal fun resetResearchForTest8929(ready: Boolean = true) { synchronized(research8929) { research8929.clear() }; researchReady8929 = ready; researchLoading8929 = false; researchRows8929.set(0L) }
    internal fun addResearchForTest8929(mint: String, net: Double, atMs: Long) = addResearch8929(mint, atMs, net)

    internal fun resetForTest8874() { cells.clear(); lastFiled.clear(); served.clear(); admission.clear(); learned.set(0L); ready = true; synchronized(coins8895) { coins8895.clear() } }
    internal fun addForTest8874(lane: String, mint: String, net: Double, atMs: Long) { add(mint, key8874(lane) ?: return, atMs, net) }
    internal fun recordForTest8874(lane: String): DoubleArray? = key8874(lane)?.let { recordOf(it) }

    // V5.0.9043: called only by the shared seed owner, before live-label workers leave await8863.
    internal fun writeSeed9043(out: java.io.DataOutputStream) {
        out.writeLong(learned.get())
        out.writeInt(cells.size)
        for ((key, cell) in cells) synchronized(cell) {
            out.writeUTF(key); out.writeDouble(cell.n); out.writeDouble(cell.sum); out.writeDouble(cell.sq)
            out.writeDouble(cell.ran)
        }
        out.writeInt(lastFiled.size)
        for ((key, at) in lastFiled) { out.writeUTF(key); out.writeLong(at) }
        synchronized(coins8895) {
            out.writeInt(coins8895.size)
            for ((mint, coin) in coins8895) { out.writeUTF(mint); out.writeLong(coin.firstMs); out.writeDouble(coin.worstNet) }
        }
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
        synchronized(coins8895) {
            repeat(DatasetSeedCheckpoint9043.count(input, COIN_WINDOW_8895)) {
                val mint = input.readUTF(); val at = input.readLong(); val net = DatasetSeedCheckpoint9043.finite(input)
                require(coins8895.put(mint, Coin8895(at, net)) == null) { "duplicate checkpoint coin" }
            }
        }
    }

    internal fun clearSeed9043() {
        cells.clear(); learned.set(0L)
        lastFiled.clear()
        synchronized(coins8895) { coins8895.clear() }


    }
}

