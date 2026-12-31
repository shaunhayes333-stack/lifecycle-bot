package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.PipelineHealthCollector
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8934 §EACH_LANE_ITS_OWN_POCKET — owner, 22 Nov 05:44-06:35: "are all of the specialists, traders, lanes being fed coins
 * that can make money within their designed intent?" then "fix it properly. that means all lanes specialists and traders".
 *
 * The lane hunters already deal each lane coins in its own cap band (LaneHunter7297: QUALITY $75k-$1M, BLUECHIP $1M+, TREASURY /
 * CASHGEN $1M-$5M ...). What was missing is each lane's own record of WHICH of those in-band coins pay, at the lane's own
 * hold, from data a learning reset leaves. The research rows (ResearchRows8877: every lane's decision on every coin, its
 * executable net after cost at 1 h, and at 4 h / 24 h from ResearchFollow8884) hold it. On the owner's 20-21 Nov rows, each coin
 * once per lane at its first read inside the lane's band, single features and pairs (origin, stage, setup, V3, forecast,
 * pool, cap), kept only when 30+ coins, both time halves positive, and the mean without the best three clears the family-
 * deflated margin (CryptoTrend8886.familyZ8886 over the cells holding 30+ coins):
 *   CORE 7 cells (best: off pump.fun + forecast >= +10 %, n98 +39.2 %, +33.7 % without the best three), MANIPULATED 6,
 *   SHITCOIN 4 (two of them its LAUNCH_CONTINUATION setup at $10k-$20k, n36 +48.6 %), MOONSHOT 4, EXPRESS 4, DIP_HUNTER 1
 *   (off pump.fun, pool under $5k, n46 +8.1 %); QUALITY (n301 in band, -6.1 %), BLUECHIP (n123, -3.7 %), TREASURY / CASHGEN
 *   (n45, -6.5 %), PROJECT_SNIPER and CYCLIC none; every CRYPTO_* lane none.
 *
 * This ledger is that search, run on the device: seeded from the research file, filed from every row as it is written, mined
 * every hour. Each lane is read at its designed hold ([horizon8934]: BLUECHIP holds up to 8 h and reads at 4 h; every other
 * lane holds an hour or less and reads at 1 h). A coin in a lane's proven cell carries that cell as market-cell evidence in
 * CandidateAdmission8136 (after the base pocket), with the agreement / base pockets' precedence: hard safety, the LP-lock rule,
 * sellability, executable economics, the coin's avoid shapes and the losing record of the setup it trades as all still decide.
 * A lane with no proven cell gets nothing from here, and that is printed (`proven{...}`), not guessed. The CRYPTO_* lanes are
 * mined and printed (they enter through CanonicalAssetEntryContract6551 and their own twin records); none is proven today.
 */
object LanePocket8934 {
    const val KIND_8934 = "LANE_POCKET"
    internal const val MIN_COINS_8934 = 30
    internal const val MIN_HALF_8934 = 8
    private const val MAX_COINS_8934 = 3_000
    private const val MINE_EVERY_MS_8934 = 20L * 60_000L   // V5.0.9373 — owner: "make them fluid. let them slide up and down" (was 60 min)
    private const val H1_8934 = 3_600_000L
    private const val H4_8934 = 4L * 3_600_000L

    /** One coin's first in-band read in a lane: its features ("k=v") at the decision, when, and the read's net. */
    internal class Coin8934(val atMs: Long, val feats: List<String>, val net: Double,
                            val nextSetups: List<Coin8934> = emptyList())

    /** One full feature row per mint. Additional decisions teach only their exact stage/setup pair.
     * Horizon labels can arrive out of order. Select by observation time before looking at the result. */
    internal fun retainDecision(first: Coin8934, incoming: Coin8934): Coin8934 {
        val earlier = incoming.atMs < first.atMs
        val base = if (earlier) incoming else first
        val other = if (earlier) first else incoming
        val pair = PocketHunt8961.timingPair(other.feats)
        val originalPair = PocketHunt8961.timingPair(base.feats)
        if (!earlier && (pair == null || pair == originalPair ||
            first.nextSetups.any { it.feats == pair && it.atMs <= other.atMs })) return first
        val extra = first.nextSetups.filterTo(ArrayList()) { it.feats != originalPair }
        if (pair != null && pair != originalPair) extra.add(Coin8934(other.atMs, pair, other.net))
        val retained = extra.sortedBy { it.atMs }.distinctBy { it.feats }.take(6)
        return Coin8934(base.atMs, base.feats, base.net, retained)
    }

    /** One proven cell of a lane: its conditions, coins, mean / SE / mean without the best three (outcome %), and the margin. */
    data class Cell8934(val conds: List<String>, val n: Int, val mean: Double, val se: Double, val exTop3: Double, val z: Double, val runRate: Double) {
        val id: String get() = conds.joinToString("&")
    }

    private data class Publication9061(val at:Long,val native:Map<String,List<Cell8934>>,val extended:Map<String,List<Cell8934>>,
                                       val paired9744:Map<String,Int> = emptyMap())

    // ── V5.0.9744 §A_PAIRED_COIN_WITH_NO_RECORD_OF_ITS_OWN_IS_READ_ON_PUMP_FUN_S — 9110 gave a pump.fun coin paired with
    //    another asset its own origin word (PUMP_PAIRED), so no cell earned on pump.fun coins (origin=PUMP) ever fitted one,
    //    and a paired cell needs [MIN_COINS_8934] paired coins in the lane's book. Paired coins were mostly unpriced (26 Dec:
    //    47 % of quote-rate asks found none), so that book stayed empty and every paired coin carried no pocket: unknown was
    //    read as "no evidence". Until a lane's book (or a longer horizon's) holds [MIN_COINS_8934] paired coins, a paired coin
    //    that fits none of the lane's cells as PUMP_PAIRED is read as the pump.fun coin it is. From then on only its own. ──
    internal const val PAIRED_WORD_9744 = "origin=PUMP_PAIRED"
    internal const val PUMP_WORD_9744 = "origin=PUMP"
    private val pairedBackoff9744 = AtomicLong(0L)

    /** Pure: the features a paired coin is also read with while its lane has [pairedCoins] paired coins on record; null = none. */
    internal fun pairedParent9744(feats: Set<String>, pairedCoins: Int): Set<String>? =
        if (PAIRED_WORD_9744 !in feats || pairedCoins >= MIN_COINS_8934) null else (feats - PAIRED_WORD_9744) + PUMP_WORD_9744

    private fun pairedKey9744(lane: String, horizon: Long) = if (horizon == horizon8934(lane)) lane else extKey8991(lane, horizon)
    @Volatile private var publication9061:Publication9061?=null

    /** One immutable miner publication shared by native timing research and live admission. */
    private fun match9061(lane:String,feats:Set<String>,blind:Boolean,at:Long,publication:Publication9061?=publication9061):Pair<Cell8934,Long>? {
        val p=publication?.takeIf{at>=it.at}?:return null
        p.native[lane].orEmpty().firstOrNull{fits9003(it.conds,feats,blind)}?.let{return it to horizon8934(lane)}
        for(h in EXT_HORIZONS_8991)p.extended[extKey8991(lane,h)].orEmpty()
            .firstOrNull{fits9003(it.conds,feats,blind)}?.let{return it to h}
        // V5.0.9744 — a paired coin with no paired record in this lane yet: the lane's pump.fun cells
        pairedParent9744(feats,p.paired9744[lane]?:0)?.let{parent->
            p.native[lane].orEmpty().firstOrNull{fits9003(it.conds,parent,blind)}?.let{pairedBackoff9744.incrementAndGet();return it to horizon8934(lane)}}
        for(h in EXT_HORIZONS_8991)pairedParent9744(feats,p.paired9744[extKey8991(lane,h)]?:0)?.let{parent->
            p.extended[extKey8991(lane,h)].orEmpty().firstOrNull{fits9003(it.conds,parent,blind)}?.let{pairedBackoff9744.incrementAndGet();return it to h}}
        return null
    }

    /** Same native pocket matcher, frozen before outcome grading. No learner is re-read at label maturity. */
    internal fun context9061(mint:String,lane:String,setup:String,stage:String,v3:Double,pred:Double,
                             liq:Double,mcap:Double,age:Double,buyers:Double,at:Long):LanePocketContext9061.Snapshot? {
        val p=publication9061?.takeIf{at-it.at in 0L..LanePocketContext9061.TTL}?:return null
        if(setup.isBlank())return null
        if(!lane.startsWith("CRYPTO_")){
            val b=band(lane)?:return null
            if(!inBand8934(mcap,b.first,b.second))return null
        }
        val feats=features8934(mint,stage,setup,v3,pred,liq,mcap,age,buyers,lane).toSet()
        val c=match9061(lane,feats,ageBlindBarred9003(lane,age),at,p)
        // A lane with no mined book is unknown, not evidence of no pocket.
        if(c==null && lane !in p.native && EXT_HORIZONS_8991.none{extKey8991(lane,it) in p.extended})return null
        return if(c==null)LanePocketContext9061.Snapshot(lane,setup,at,p.at,false)
            else LanePocketContext9061.Snapshot(lane,setup,at,p.at,true,c.first.id,c.second,c.first.n,
                c.first.mean,c.first.z*c.first.se,c.first.runRate,
                LanePocketBasis9308.requiresManagedExit(lane,c.second,LaneGrade9077.DESIGNS_9077[lane]?.holdMs))
    }

    // ── pure ──

    /** Pure: the research horizon a lane is read at — BLUECHIP (holds up to 8 h) at 4 h, every other lane at 1 h. */
    internal fun horizon8934(lane: String): Long = if (lane.trim().uppercase() == "BLUECHIP") H4_8934 else H1_8934

    private fun bucket(x: Double, cuts: DoubleArray, names: Array<String>): String {
        if (!x.isFinite()) return "NA"
        for (i in cuts.indices) if (x < cuts[i]) return names[i]
        return names.last()
    }

    /** Pure: the seven features of a decision, as the research row records them (each feature word held once, 8945). */
    internal fun features8934(mint: String, stage: String, setup: String, v3: Double, pred: Double, liq: Double, mcap: Double,
                              ageMin: Double = Double.NaN, buyers60: Double = Double.NaN, lane: String = "",
                              top10: Double = Double.NaN, venue: Double = Double.NaN): List<String> = (listOf(
        "origin=" + MarketCohort8701.cohortOrigin9107(mint),   // V5.0.9110 — a paired coin's pockets are its own (PUMP_PAIRED)
        "stage=" + stage.ifBlank { "NA" },
        "setup=" + setup.ifBlank { "NA" },
        "v3=" + bucket(v3, doubleArrayOf(15.0, 23.0, 35.0), arrayOf("<15", "15-23", "23-35", "35+")),
        "pred=" + bucket(pred, doubleArrayOf(-5.0, 0.0, 5.0, 10.0), arrayOf("<-5", "-5-0", "0-5", "5-10", "10+")),
        "liq=" + bucket(liq, doubleArrayOf(5e3, 2e4, 1e5, 5e5), arrayOf("<5k", "5-20k", "20-100k", "100-500k", "500k+")),
        "mcap=" + bucket(mcap, doubleArrayOf(1e4, 2e4, 1e5, 1e6), arrayOf("<10k", "10-20k", "20-100k", "100k-1M", "1M+")),
    ) + moreFeatures9002(ageMin, buyers60) + listOfNotNull(laneBandWord9337(lane, mcap)) + holderVenue9373(top10, venue)).map { word8945(it) }

    /**
     * V5.0.9373 — the two features the 10 Dec edge dataset (93,367 decisions) separated on that this book never had: the ten
     * largest holders' share (graduated coins under 20 % paid, every band at 20 %+ lost) and the venue (PumpSwap / Meteora /
     * Raydium / the pump.fun curve: the PumpSwap-under-5-minutes cell held out of sample in seven lanes). Absent values add
     * no word, so a row without them mines exactly as before. Venue codes are LearnerColumns8798.venueOf's.
     */
    internal fun holderVenue9373(top10: Double, venue: Double): List<String> {
        val out = ArrayList<String>(2)
        if (top10.isFinite() && top10 >= 0.0) out += "top10=" + bucket(top10, doubleArrayOf(20.0, 35.0, 60.0), arrayOf("<20", "20-35", "35-60", "60+"))
        if (venue.isFinite() && venue >= 0.0) out += "venue=" + when (venue.toInt()) {
            0 -> "CURVE"; 1 -> "PUMPSWAP"; 2, 3 -> "RAYDIUM"; 4 -> "METEORA"; 5 -> "ORCA"; else -> "OTHER" }
        return out
    }

    /** Pure (V5.0.9373): a research row's top-10 share and venue code, from the row or its own decision's precursor (NaN when absent). */
    internal fun rowHolderVenue9373(o: JSONObject): Pair<Double, Double> {
        val at = o.optLong("t")
        val p = o.optJSONObject("precursor9049")?.takeIf {
            it.optInt("v") == 1 && it.optString("assetId") == ResearchAsset9085.identity(o) &&
                it.optString("lane") == o.optString("lane") && it.optLong("atMs") == at
        }
        val top = o.optDouble("top", Double.NaN).takeIf { it.isFinite() } ?: p?.optDouble("top", Double.NaN) ?: Double.NaN
        val venue = o.optDouble("venue", Double.NaN).takeIf { it.isFinite() } ?: p?.optDouble("venue", Double.NaN) ?: Double.NaN
        return top to venue
    }

    /**
     * V5.0.9337 §EACH_LANE_MINES_ITS_OWN_BUY_BAND — owner, 8 Dec: "it must find the right pockets and buy bands for each
     * individual lane trader and set up". The cap feature above is one market-wide cut (<10k / 10-20k / 20-100k / 100k-1M /
     * 1M+): QUALITY's whole $75k-$1M band is two words of it, BLUECHIP's and TREASURY's one, so those desks could never mine
     * WHERE inside their own band they pay, alone or per setup. This word is the coin's place in the lane's own hunt band
     * (LaneCheatSheet8323, the trader's constants): the low, middle or top third on a log scale; an open-ended band is read
     * over two decades from its floor. Alone and paired with setup / stage / age like every feature, under the same proof.
     * A coin outside the band, an unknown cap, a CRYPTO_* lane or a call without a lane adds no word, so existing cells
     * mine and match exactly as before.
     */
    internal fun laneBandWord9337(lane: String, mcap: Double): String? {
        val l = lane.trim().uppercase()
        if (l.isBlank() || l.startsWith("CRYPTO_") || !mcap.isFinite() || mcap <= 0.0) return null
        val (lo0, hi0) = band(l) ?: return null
        if (mcap < lo0 || (hi0.isFinite() && hi0 < 1e15 && mcap > hi0)) return null
        // the trader's own zones where it declares them; a lane without declared zones reads thirds of its own band
        designedZone9337(l, mcap)?.let { return "band=$it" }
        return bandThird9337(mcap, lo0, hi0)?.let { "band=$it" }
    }
    /**
     * Pure: the zone a trader's own code puts [mcap] in. MOONSHOT: MoonshotTraderAI.detectSpaceMode (ORBITAL under $100k,
     * LUNAR to the $500k entry ceiling). QUALITY: QualityTraderAI's cap score ladder ($100-350k sweet spot, $350-600k,
     * $600k-1M, and the $75-100k entry edge below it). BLUECHIP: BlueChipTraderAI's cap score ladder ($1-2M, 2-3M, 3-5M,
     * 5-10M, 10M+). SHITCOIN: before / after ShitCoinTraderAI's $30k graduation threshold. Null for a lane with no zones.
     */
    internal fun designedZone9337(lane: String, mcap: Double): String? = when (lane) {
        "MOONSHOT" -> if (mcap < 100_000.0) "ORBITAL" else "LUNAR"
        "QUALITY" -> when { mcap < 100_000.0 -> "EDGE"; mcap <= 350_000.0 -> "SWEET"; mcap <= 600_000.0 -> "GOOD"; else -> "UPPER" }
        "BLUECHIP" -> when { mcap < 2e6 -> "1-2M"; mcap < 3e6 -> "2-3M"; mcap < 5e6 -> "3-5M"; mcap < 1e7 -> "5-10M"; else -> "10M+" }
        "SHITCOIN" -> if (mcap < 30_000.0) "PRE_GRAD" else "GRADUATED"
        else -> null
    }
    /** Pure: LOW / MID / HIGH third of [lo]..[hi] on a log scale ([hi] unbounded reads as [lo] x 100); null outside it. */
    internal fun bandThird9337(mcap: Double, lo: Double, hi: Double): String? {
        if (!mcap.isFinite() || !lo.isFinite() || lo <= 0.0) return null
        val top = if (hi.isFinite() && hi < 1e15 && hi > lo) hi else lo * 100.0
        if (mcap < lo || (hi.isFinite() && hi < 1e15 && mcap > hi)) return null
        val t = (kotlin.math.ln(mcap) - kotlin.math.ln(lo)) / (kotlin.math.ln(top) - kotlin.math.ln(lo))
        return when { t < 1.0 / 3.0 -> "LOW"; t < 2.0 / 3.0 -> "MID"; else -> "HIGH" }
    }

    /**
     * V5.0.9002 §EVERY_LANE_MINES_WHERE_ITS_WINNERS_FORM — owner, 25 Nov 15:55: "this shouldn't just be a meme coin thing.
     * this should be a whole aate stack thing. the big winners in every trader lane specialist etc are what make this worth
     * while". Measured on the 20-25 Nov research rows joined to the decision dataset (13,366 first reads of a coin by a
     * lane, 2,402 coins, graded at the hour): a coin over a day old doubled inside the hour 0 times in 1,357 reads, a coin
     * under 15 minutes old 10.7 % of the time (n 6,213); $1M+ caps 0.3 %; and the one stage that pays is BASE_START on a
     * coin under 15 minutes old (n 1,022 outside the LP-unlocked cohort, +21.2 % +- 3.2, 14.7 % doubling; first half -1.8 %,
     * second +38.8 %, so not yet proven by this miner's own rule). The research row never carried the coin's age, and the
     * buyer count it has carried since 8924 was not a pocket feature, so no lane could mine either. Both are features now,
     * alone and paired with the seven above, for every lane the miner reads (meme and CRYPTO_*), under the same proof
     * (30+ coins, both time halves positive, the mean without its best three > z SE). A value that was not read adds no
     * feature (never an "NA" cell), so rows written before 9002 and the shipped seed mine exactly as they did.
     */
    internal fun moreFeatures9002(ageMin: Double, buyers60: Double): List<String> {
        val out = ArrayList<String>(2)
        if (ageMin.isFinite() && ageMin >= 0.0) out += "age=" + AgeProof9001.band9001(ageMin)
        if (buyers60.isFinite() && buyers60 >= 0.0) out += "buyers=" + bucket(buyers60, doubleArrayOf(10.0, 30.0, 80.0), arrayOf("<10", "10-30", "30-80", "80+"))
        return out
    }

    /** Pure: the age and 60 s distinct-buyer count a research row carries (NaN when it carries none). */
    internal fun rowExtras9002(o: JSONObject): Pair<Double, Double> {
        val at = o.optLong("t")
        val precursor = o.optJSONObject("precursor9049")?.takeIf {
            it.optInt("v") == 1 && it.optString("assetId") == ResearchAsset9085.identity(o) &&
                it.optString("lane") == o.optString("lane") && it.optLong("atMs") == at
        }
        val age = o.optDouble("age", Double.NaN).takeIf { it.isFinite() } ?: precursor?.optDouble("age", Double.NaN) ?: Double.NaN
        val f = o.optJSONObject("flow8924") ?: precursor?.optJSONObject("flow")
        val buyers = f?.takeIf {
            // Legacy direct rows are retained. A stamped flow must be from
            // the decision's own causal freshness window, never the recovery.
            if (it.has("ev9056")) ResearchRows8877.flowEvidence9056(it, at)?.let { e -> e.publicationClock9058 && e.identities60 } == true
            else !it.has("asOfMs") || at - it.optLong("asOfMs") in 0L..20_000L
        }?.optDouble("buyers60", Double.NaN) ?: Double.NaN
        return age to buyers
    }

    // V5.0.8945 — the 19:34 heap map: this pocket's books held 7.0 MB for 15,878 coins, nearly all of it seven freshly built
    // feature strings per coin, though the features take a few hundred distinct values; each is now held once (bounded).
    private val words8945 = java.util.concurrent.ConcurrentHashMap<String, String>()
    private fun word8945(s: String): String = if (words8945.size >= 2_000) s else (words8945.putIfAbsent(s, s) ?: s)

    /** Pure: every cell a feature list belongs to — each feature alone and each pair. */
    internal fun cellsOf8934(feats: List<String>): List<List<String>> {
        val out = ArrayList<List<String>>(feats.size * (feats.size + 1) / 2)
        for (i in feats.indices) {
            out += listOf(feats[i])
            for (j in i + 1 until feats.size) out += listOf(feats[i], feats[j])
        }
        return out
    }

    /** Pure: is [mcap] inside [lane]'s hunt band ([lo], [hi])? */
    /** V5.0.9336 — pure-ish: is [mcap] inside [lane]'s own hunt band? Unknown cap, an unbanded lane and CRYPTO_* read true. */
    internal fun inLaneBand9336(lane: String, mcap: Double): Boolean {
        val l = lane.trim().uppercase()
        if (l.startsWith("CRYPTO_") || !mcap.isFinite() || mcap <= 0.0) return true
        val (lo, hi) = band(l) ?: return true
        return inBand8934(mcap, lo, hi)
    }
    internal fun inBand8934(mcap: Double, lo: Double, hi: Double): Boolean = mcap.isFinite() && mcap > 0.0 && mcap >= lo && mcap <= hi

    /**
     * Pure: the proven cells of one lane's [coins] (time order). Each coin counts once per cell; [splitMs] splits the halves.
     * Proven: [MIN_COINS_8934]+ coins, [MIN_HALF_8934]+ in each half with both halves' means above zero, and the mean without
     * the best three above z x SE, z deflated for the cells holding [MIN_COINS_8934]+ coins.
     */
    internal fun mine8934(coins: List<Coin8934>, splitMs: Long): List<Cell8934> = mineAll9012(coins, splitMs).first

    /**
     * V5.0.9012 §THE_WHOLE_POCKET_MAP — owner, 25 Nov 19:47: "we were meant to be building out and identifying smart pockets
     * for every single lane trader set up specialists. we have ignored hundreds. not just one lane. for everything."
     * Audit of every research row in the chat (190,369 rows, 20-25 Nov; 52 lane keys, 81 setups; each lane at 1 h, 4 h and
     * 24 h; this miner's features and proof):
     *  - every lane loses on average at every horizon (1 h -2..-17 %, 4 h -4..-41 %, 24 h -5..-43 %) except the crypto
     *    desk's reads at 4 h (CRYPTO_EXPRESS +5.3 %, CRYPTO_SHITCOIN +2.8 %, CRYPTO_CORE +0.5 %);
     *  - proven cells: 24-30 in each of CORE / MOONSHOT / SHITCOIN / EXPRESS / MANIPULATED, 13 in CYCLIC, 4 in QUALITY, 1
     *    in BLUECHIP at 1 h — and they are ONE pocket read by eight lanes (an off-pump coin at BASE_START, cap $10-20k,
     *    forecast 10+: +33..+39 %, both halves, 67-71 % winners), a one-hour trade (the same stage held 4 h: n57-72,
     *    -57..-68 %); at 4 h CRYPTO_EXPRESS 8 and CRYPTO_CORE 2 (a pump.fun coin under a $10k cap on the desk's watch list:
     *    +26..+28 %, halves +33 / +19..+24 %, 18 % winners), a horizon no crypto lane was mined at;
     *  - setups: of every lane x setup with 30+ coins (5-16 a lane) none proves, 3-9 a lane are proven losing, and the nine
     *    CRYPTO_* lanes carry no setup at all on their rows (four values, all "NONE"-like), so theirs cannot be read.
     * The status named a lane's best proven cell or "none" and nothing else: not how many cells a lane holds, how many of
     * them lose, how near its best unproven one is or why it fails, or that five lanes' "own" pockets were one shared
     * cell. The miner now returns that survey with the proven cells from the same pass (no second pass, no extra books for
     * it), every lane and horizon, and files the crypto lanes' 4 h / 24 h reads too (report only: [evidence8934] serves no
     * crypto lane, unchanged).
     */
    data class Survey9012(val cells: Int, val proven: Int, val losing: Int, val nearest: Cell8934?, val nearestWhy: String)

    /** Pure: [mine8934]'s proven cells and the survey of everything else the book holds, in one pass. */
    internal fun mineAll9012(coins: List<Coin8934>, splitMs: Long): Pair<List<Cell8934>, Survey9012> {
        val byCell = HashMap<List<String>, MutableList<Coin8934>>()
        for (coin in coins) {
            for (cell in cellsOf8934(coin.feats)) byCell.getOrPut(cell) { ArrayList() }.add(coin)
            for (later in coin.nextSetups) byCell.getOrPut(later.feats) { ArrayList() }.add(later)
        }
        val k = byCell.values.count { it.size >= MIN_COINS_8934 }
        if (k == 0) return emptyList<Cell8934>() to Survey9012(0, 0, 0, null, "")
        val z = maxOf(2.0, try { com.lifecyclebot.perps.CryptoTrend8886.familyZ8886(k) } catch (_: Throwable) { 3.0 })
        val out = ArrayList<Cell8934>()
        // V5.0.9154 — the lane's own runner rate, the base a cell's runner proof is measured against
        val laneRate9154 = RunnerProof9154.rate9154(coins.map { it.net })
        var losing9012 = 0; var near9012: Cell8934? = null; var nearWhy9012 = ""; var nearScore9012 = Double.NEGATIVE_INFINITY
        for ((cell, v) in byCell) {
            if (v.size < MIN_COINS_8934) continue
            val ys = v.map { PayingCell8723.outcome8723(it.net) }
            val n = ys.size
            val mean = ys.sum() / n
            val se = kotlin.math.sqrt((ys.sumOf { it * it } / n - mean * mean).coerceAtLeast(0.0) / n)
            val sorted = ys.sorted()
            val exTop3 = sorted.take(n - 3).sum() / (n - 3)
            val first = v.filter { it.atMs < splitMs }.map { PayingCell8723.outcome8723(it.net) }
            val second = v.filter { it.atMs >= splitMs }.map { PayingCell8723.outcome8723(it.net) }
            val halfThin = first.size < MIN_HALF_8934 || second.size < MIN_HALF_8934
            val halvesOk = !halfThin && first.sum() > 0.0 && second.sum() > 0.0
            val c9012 = Cell8934(cell, n, mean, se, exTop3, z, v.count { it.net >= 100.0 }.toDouble() / n)
            if (halvesOk && exTop3 > z * se) { out += c9012; continue }
            // V5.0.9373 — or its whole mean, runners counted, clears the same margin with both halves positive and the mean
            // without its single best coin still above zero (owner: the old bar "excludes big runners to create a smaller average")
            if (runnersCounted9373(halvesOk, mean, se, z, sorted)) { out += c9012; continue }
            // V5.0.9154 — or it runs more often than its lane by the same margin (both halves' means positive)
            if (!halfThin && RunnerProof9154.proves9154(RunnerProof9154.runners9154(v.map { it.net }), n, laneRate9154, z,
                    first.average(), second.average())) { out += c9012; continue }
            // V5.0.9012 — the survey: a cell losing on both halves with its mean under zero by the same margin, and the
            // unproven cell nearest its bar, with the test it fails
            if (!halfThin && first.sum() < 0.0 && second.sum() < 0.0 && mean + z * se < 0.0) losing9012++
            val score = exTop3 - z * se
            if (score > nearScore9012) {
                nearScore9012 = score; near9012 = c9012
                nearWhy9012 = if (halfThin) "HALF_THIN" else if (!halvesOk) "A_HALF_NOT_POSITIVE" else "MARGIN"
            }
        }
        val sorted = out.sortedWith(compareByDescending<Cell8934> { PocketHunt8961.timingPair(it.conds) != null }
            .thenByDescending { it.exTop3 - it.z * it.se })
        return sorted to Survey9012(k, sorted.size, losing9012, near9012, nearWhy9012)
    }

    /**
     * V5.0.9373 §A_POCKET_KEEPS_ITS_RUNNERS — owner, 10 Dec 19:48: "the pockets coukd be doing way way better. we still read the
     * tokens wrong anyway and excludes big runners to create a smaller average. runner capture must also remain a priority".
     * The proof above asks the mean WITHOUT the best three coins to clear z x SE, so a cell whose edge is its runners (the
     * coins the bot exists to catch) never proved. This path proves a cell on its whole mean, runners counted: both time halves
     * positive, mean - z x SE above zero (the runners' spread widens SE, so the bar rises with them), and the mean without its
     * single best coin above zero (one coin alone cannot make a pocket). [sortedAsc]: the cell's outcomes, ascending.
     */
    internal fun runnersCounted9373(halvesOk: Boolean, mean: Double, se: Double, z: Double, sortedAsc: List<Double>): Boolean {
        if (!halvesOk || sortedAsc.size < MIN_COINS_8934 || !(mean - z * se > 0.0)) return false
        val exBest = sortedAsc.take(sortedAsc.size - 1).sum() / (sortedAsc.size - 1)
        return exBest > 0.0
    }

    /** Pure (V5.0.9012): the cell ids proven in [minLanes]+ of [proven]'s lanes — one market pocket read by several lanes. */
    internal fun sharedIds9012(proven: Map<String, List<Cell8934>>, minLanes: Int = 3): Set<String> {
        val n = HashMap<String, Int>()
        for (cells in proven.values) for (id in cells.map { it.id }.toSet()) n[id] = (n[id] ?: 0) + 1
        return n.filterValues { it >= minLanes }.keys
    }

    /** Pure (V5.0.9012): one lane's entry of the pocket map. */
    internal fun mapEntry9012(key: String, s: Survey9012, own: Int): String =
        "$key:k${s.cells}/p${s.proven}" + (if (s.proven > 0) "(own$own)" else "") + "/l${s.losing}" +
            (s.nearest?.takeIf { s.proven == 0 }?.let { "~[${it.id.take(48)} n${it.n} ${"%+.1f".format(it.mean)}% ex3${"%+.1f".format(it.exTop3)} ${s.nearestWhy}]" } ?: "")

    /**
     * V5.0.8991 §A_POCKET_S_RANGE_IS_EVERY_HORIZON_IT_PROVES_AT — owner, 24 Nov 23:00: "we need to extend the time range of
     * the pockets where appropriate". Two ranges were short. (1) The data: the research file kept 45,000-60,000 lines, set
     * when it held one hour row a decision; since 8884 each decision also writes its 4 h and 24 h rows, so the file — and
     * every pocket mined from it — spanned 2.3 days (the 24 Nov export: 64,519 lines, decisions 22 Nov 04:38 to 24 Nov),
     * and a 24 h row had at most a day of history behind it (ResearchRows8877 now keeps about a week). (2) The horizon:
     * a meme lane was mined at 1 h only, though its 4 h and 24 h reads are in the same file. Each lane is now mined at
     * every longer horizon too ([EXT_HORIZONS_8991]) on the held net, an unpriced read counted -100 % (8983), by the same
     * rule ([mine8934]: 30+ coins, both time halves positive, the mean without its best three > z SE). A coin in no
     * hour cell that sits in a cell proven at a longer horizon carries that cell as its evidence, named with its horizon.
     * Measured on the 24 Nov rows by this rule: 1 h proves cells in MOONSHOT, CORE, EXPRESS and MANIPULATED; 4 h and 24 h
     * prove none in any lane (lane means -30 % to -46 % at 4 h; the hour-proven off-pump cohort n202 reads +25.4 % at
     * 1 h, then 158 unpriced and the 44 priced -9.2 % at 4 h). So nothing is extended today on the evidence; the range
     * extends by itself, per lane and cell, when a longer horizon proves. A held position's clock is unchanged: a time exit
     * already holds only on the coin's own live metrics (HoldSupport8964).
     */
    internal val EXT_HORIZONS_8991 = longArrayOf(H4_8934, 24L * 3_600_000L)
    private val extBooks8991 = ConcurrentHashMap<String, LinkedHashMap<String, Coin8934>>()   // "LANE@4h" -> mint -> its first in-band read
    @Volatile private var provenExt8991: Map<String, List<Cell8934>> = emptyMap()
    private val servedExt8991 = AtomicLong(0L)

    /** Pure: the book of [lane]'s reads at [horizonMs] ("MOONSHOT@4h"). */
    internal fun extKey8991(lane: String, horizonMs: Long): String = "${lane.trim().uppercase()}@${horizonMs / 3_600_000L}h"

    /**
     * Pure: is [horizonMs] a longer horizon [lane] is also mined at?
     * V5.0.9012 — the crypto lanes too (was: never a crypto lane): the only horizon a crypto lane's reads prove at is 4 h
     * (CRYPTO_EXPRESS 8 cells, CRYPTO_CORE 2; none at 1 h, where the round trip is the whole move). Mined and reported;
     * [evidence8934] still serves no crypto lane.
     */
    internal fun extended8991(lane: String, horizonMs: Long): Boolean {
        val l = lane.trim().uppercase()
        return horizonMs > horizon8934(l) && EXT_HORIZONS_8991.any { it == horizonMs }
    }

    /** Pure: is [line] a research row any book here files (the hour, 4 h or 24 h read)? */
    internal fun wanted8991(line: String): Boolean =
        line.contains("\"horizonMs\":3600000") || line.contains("\"horizonMs\":14400000") || line.contains("\"horizonMs\":86400000")

    private fun fileExt8991(o: JSONObject, lane: String, horizonMs: Long) {
        val net = ResearchRows8877.rowNet8983(o)
        if (!net.isFinite()) return
        fun d(k: String) = if (o.isNull(k)) Double.NaN else o.optDouble(k, Double.NaN)
        val mcap = ResearchAsset9085.decisionCap9492(o)
        if (!lane.startsWith("CRYPTO_")) {   // V5.0.9012 — crypto lanes are unbanded, as at their own hour
            val (lo, hi) = band(lane) ?: return
            if (!inBand8934(mcap, lo, hi)) return
        }
        val mint = ResearchAsset9085.identity(o)
        if (mint.isBlank()) return
        val coin = Coin8934(o.optLong("t", 0L), features8934(mint, o.optString("stage"), o.optString("setup"), d("v3"), d("pred"), d("liq"), mcap, rowExtras9002(o).first, rowExtras9002(o).second, lane, rowHolderVenue9373(o).first, rowHolderVenue9373(o).second), net)   // V5.0.9373
        val book = extBooks8991.getOrPut(extKey8991(lane, horizonMs)) { LinkedHashMap() }
        synchronized(book) {
            val previous = book[mint]
            if (previous != null) {
                book[mint] = retainDecision(previous, coin)
                return
            }
            book[mint] = coin
            while (book.size > MAX_COINS_8934) book.remove(book.keys.first())
        }
    }

    // ── state ──

    private val books = ConcurrentHashMap<String, LinkedHashMap<String, Coin8934>>()   // lane -> mint -> its first in-band read
    @Volatile private var proven: Map<String, List<Cell8934>> = emptyMap()
    @Volatile private var survey9012: Map<String, Survey9012> = emptyMap()   // V5.0.9012 — per lane and per "LANE@4h" / "LANE@24h"

    /** V5.0.9012 status: every lane and horizon the miner reads — cells, proven (own = not the shared market pocket), losing, and the nearest unproven cell with the test it fails. */
    fun pocketMapLine9012(): String {
        val sv = survey9012
        val shared = sharedIds9012(proven)
        return "pocketMap9012{" + sv.entries.sortedBy { it.key }.joinToString(" ") { (k, s) ->
            val cells = proven[k] ?: provenExt8991[k].orEmpty()
            mapEntry9012(k, s, cells.count { it.id !in shared })
        }.ifBlank { "-" } + " sharedPockets=${shared.size} rule=k cells with 30+ coins / p proven (own = not proven in 3+ lanes) / l losing on both halves by the same margin; ~ the nearest unproven cell and the test it fails}"
    }
    @Volatile private var minedAtMs = 0L
    @Volatile private var ready = false
    @Volatile private var loading = false
    @Volatile private var loadNotBefore8961 = 0L
    private val rows = AtomicLong(0L)
    private val exitsGraded8971 = AtomicLong(0L)
    private val laneGraded9077 = AtomicLong(0L)
    private val unavailableManaged9308 = AtomicLong(0L)
    private val endpointOnlyManaged9050 = AtomicLong(0L)
    private val served = ConcurrentHashMap<String, AtomicLong>()
    private val huntDecisions8961 = ConcurrentHashMap<String, PocketHunt8961.Observation>()
    private val io = com.lifecyclebot.util.AppDispatchers.lowPriorityPersistence

    private fun band(lane: String): Pair<Double, Double>? = try {
        com.lifecyclebot.engine.cortex.LaneCheatSheet8323.mcapMin8323(lane) to com.lifecyclebot.engine.cortex.LaneCheatSheet8323.huntMcapMax8435(lane)
    } catch (_: Throwable) { null }

    /** One research row into its lane's book: the lane's designed horizon only, inside the lane's hunt band (crypto lanes unbanded). */
    private fun file(o: JSONObject) {
        // Historical files can contain numeric late marks written before 8957. Those are not four-hour evidence.
        if (o.optString("reason").startsWith("LATE_READ_8884:")) return
        val lane = o.optString("lane").trim().uppercase()
        if (lane.isBlank() || lane.startsWith("LPSTATE") || lane.startsWith("SETUP") || lane.startsWith("PLANWAIT") || lane.startsWith("ORIGIN")) return
        val h8991 = o.optLong("horizonMs", 0L)
        // V5.0.9440 — every lane's one-hour row is replayed on the owner's exit shape, per coin (before the design-horizon cut)
        try { StopTargetPocket9440.learn(o, lane, ResearchAsset9085.identity(o), ResearchAsset9085.decisionCap9492(o), ResearchRows8877.rowNet8983(o)) } catch (_: Throwable) {}
        if (h8991 != horizon8934(lane)) { if (extended8991(lane, h8991)) fileExt8991(o, lane, h8991); return }   // V5.0.8991
        fun d(k: String) = if (o.isNull(k)) Double.NaN else o.optDouble(k, Double.NaN)
        val hold9308 = LaneGrade9077.DESIGNS_9077[lane]?.holdMs
        val managed9308 = LanePocketBasis9308.requiresManagedExit(lane, h8991, hold9308)
        // A witnessed early stop/target has its own clock. A later missing endpoint cannot erase either outcome.
        val lane9077 = if (managed9308) CoinGrades9286.modeledNet9290(o) else null
        val net = ResearchRows8877.rowNet8983(o) // endpoint only; never substitute -100% for an unread endpoint
        val mcap = ResearchAsset9085.decisionCap9492(o)
        // V5.0.9342 — every lane x setup x cap zone keeps its own record (before the hunt-band cut: a zone outside it is a zone too)
        if (SetupBand9342.frozenHigh9348(d("gross"), d("peakPct"), d("minPct"))) SetupBand9342.noteFrozen9348()   // V5.0.9348 — counted; superseded by V5.0.9415: not filed (rowNet8983 reads it UNKNOWN)
        // The setup and its owning lane must grade the same witnessed exit. An unobserved
        // managed path cannot spend the mint's first-sight slot with a later endpoint.
        val graded = LanePocketBasis9308.outcome(lane, h8991, hold9308, net, lane9077)
        if (graded != null) try { SetupBand9342.learn(lane, o.optString("setup"), ResearchAsset9085.identity(o), mcap, graded, d("liq"), rowExtras9002(o).first, o.optString("mode9347")) } catch (_: Throwable) {}
        if (!lane.startsWith("CRYPTO_")) {
            val (lo, hi) = band(lane) ?: return
            if (!inBand8934(mcap, lo, hi)) return
        }
        val mint = ResearchAsset9085.identity(o)
        if (mint.isBlank()) return
        // V5.0.8971 — a meme lane's coin is graded under the lane's own exits (stop first, then the doctrine line from +10 %),
        // exactly as the base pocket grades its coins (BasePocket8904.doctrineNet8910); a row without its low / peak read keeps
        // the hour's net. 24 Nov research (27.4 h): proven cells CORE 9 -> 28, MOONSHOT 15 -> 27, SHITCOIN 22 -> 28,
        // EXPRESS 15 -> 28, MANIPULATED 12 -> 27; every other lane none either way. Crypto lanes keep the held net.
        // 9050: the recovered hour contains endpoint/sampled-high research only.
        // Its endpoint/extrema cannot stand in for managed-exit proof. An independently clocked current-basis
        // exit still counts, even when that later endpoint is unpriced. Declared endpoint books keep their horizon.
        val sampled9050 = RunnerResearchContract9050.sampledEndpoint(o.optString("reason"), o.optString("pathKind9050"))
        if (sampled9050 && managed9308 && lane9077 == null) {
            endpointOnlyManaged9050.incrementAndGet()
            return
        }
        // Superseded by V5.0.9308: an absent/legacy lane exit cannot fall through to an unordered
        // low/peak doctrine and then count as the lane's witnessed managed result. Both startup imports
        // and new rows use this same reader; original research and seed files are retained unchanged.
        if (graded == null) { if (managed9308) unavailableManaged9308.incrementAndGet(); return }
        if (lane9077 != null) laneGraded9077.incrementAndGet()
        // A native/extended horizon shorter than the lane design (e.g. CORE 1h / BLUECHIP 4h)
        // remains endpoint research, not a completed longer-held position. Crypto endpoints remain separate.
        if (graded != net) exitsGraded8971.incrementAndGet()
        val hv9373 = rowHolderVenue9373(o)   // V5.0.9373
        val coin = Coin8934(o.optLong("t", 0L), features8934(mint, o.optString("stage"), o.optString("setup"), d("v3"), d("pred"), d("liq"), mcap, rowExtras9002(o).first, rowExtras9002(o).second, lane, hv9373.first, hv9373.second), graded)
        val book = books.getOrPut(lane) { LinkedHashMap() }
        synchronized(book) {
            val previous = book[mint]
            if (previous != null) {
                book[mint] = retainDecision(previous, coin)
                return
            }
            book[mint] = coin
            while (book.size > MAX_COINS_8934) book.remove(book.keys.first())
        }
        rows.incrementAndGet()
    }

    /** ResearchRows8877.note8877: every row as it is written (cheap text test first). */
    fun learnLine8934(line: String) {
        if (!wanted8991(line)) return
        ensureLoaded()
        io.execute {
            try { file(ResearchRow9729.of(line)) } catch (_: Throwable) {}
            mineIfDue(System.currentTimeMillis())
        }
    }

    /** V5.0.9449 — ResearchScan9385's first run asks every pocket to join its one read (this pocket's own load trigger). */
    internal fun join9449() = ensureLoaded()

    private fun ensureLoaded() {
        val now = System.currentTimeMillis()
        if (ready || loading || now < loadNotBefore8961) return
        synchronized(this) {
            if (ready || loading || now < loadNotBefore8961) return
            val f = ResearchRows8877.file8877()
            if (f == null || (!f.isFile && seeded8990)) { loadNotBefore8961 = now + 5_000L; return }
            loading = true
        }
        // V5.0.9385 — read by the one shared scan (ResearchScan9385): the shipped rows first (once), then the device's file; each
        // wanted row is parsed once on the scan thread and filed here on this pocket's own thread, in order, in batches.
        ResearchScan9385.register9385(scan9385)
        ResearchScan9385.request9385()
    }

    @Volatile private var seedPass9385 = false
    @Volatile private var seedRows9385 = 0
    @Volatile private var sawFile9385 = false
    internal const val BATCH_9385 = 128   // declared before its first use: an object's members initialise in order
    private val pending9385 = ArrayList<JSONObject>(BATCH_9385)
    internal const val HANDOFFS_9478 = 2
    private val inFlight9385 = java.util.concurrent.Semaphore(HANDOFFS_9478)

    /** Hand a batch of parsed rows to this pocket's thread (at most two batches outstanding plus the batch being filled. Only the reader waits). */
    private fun hand9385(batch: List<JSONObject>) {
        inFlight9385.acquireUninterruptibly()    // a transient interrupt must not strand a full pending buffer
        try {
            io.execute { try { for (r in batch) try { file(r); SharedRunnerLab9051.restore9098(r) } catch (_: Exception) {} } finally { inFlight9385.release() } }
        } catch (_: Throwable) { inFlight9385.release() }
    }

    private val scan9385 = ResearchScan9385.Consumer("lane", seed = true,
        wants = { !ready },
        start = { seedPass9385 = !seeded8990; seeded8990 = true; seedRows9385 = 0; sawFile9385 = false; pending9385.clear() },
        beforeFile = { f -> sawFile9385 = true; CoinGrades9286.importRetained(f) },
        line = { l, o, seed ->
            if (!seed || seedPass9385) {
                if (seed) seedRows9385++
                if (wanted8991(l)) o()?.let { pending9385.add(it); if (pending9385.size >= BATCH_9385) { hand9385(ArrayList(pending9385)); pending9385.clear() } }
            }
        },
        done = { ok ->
            if (ok && pending9385.isNotEmpty()) hand9385(ArrayList(pending9385))
            pending9385.clear()
            val loaded = ok && (sawFile9385 || seedRows9385 > 0)
            try {
                io.execute {
                    try { ready = loaded; if (loaded) mine(System.currentTimeMillis()) else loadNotBefore8961 = System.currentTimeMillis() + 5_000L }
                    finally { loading = false }
                }
            } catch (_: Throwable) { loading = false }
        })

    @Volatile private var seeded8990 = false
    private fun fileLine8990(l: String) {
        if (wanted8991(l)) try {
            val row = ResearchRow9729.of(l)
            file(row)
            SharedRunnerLab9051.restore9098(row)
        } catch (_: Exception) {}
    }

    /** A missing context/file or failed read is retryable; an existing empty research file is a legitimate empty book. */
    internal fun loadFile8961(source: java.io.File): Boolean = try {
        if (!source.isFile) false else {
            CoinGrades9286.importRetained(source)
            source.useLines { lines -> lines.forEach { l ->
                fileLine8990(l)
            } }
            true
        }
    } catch (_: Throwable) {
        try { PipelineHealthCollector.labelInc("LANE_POCKET_8934_LOAD_FAILED") } catch (_: Throwable) {}
        false
    }

    private fun mineIfDue(nowMs: Long) { if (nowMs - minedAtMs >= MINE_EVERY_MS_8934) mine(nowMs) }

    private fun mine(nowMs: Long) {
        minedAtMs = nowMs
        val surveys = HashMap<String, Survey9012>()
        val out = HashMap<String, List<Cell8934>>()
        val paired9744 = HashMap<String, Int>()
        for ((lane, book) in books) {
            val coins = synchronized(book) { book.values.sortedBy { it.atMs } }
            paired9744[lane] = coins.count { PAIRED_WORD_9744 in it.feats }
            if (coins.size < MIN_COINS_8934) continue
            val split = coins[coins.size / 2].atMs
            val both = try { mineAll9012(coins, split) } catch (_: Throwable) { null }   // V5.0.9012 — the survey from the same pass
            out[lane] = both?.first ?: emptyList()
            both?.second?.let { surveys[lane] = it }
        }
        proven = out
        // V5.0.8991 — and each lane's longer horizons, by the same rule on the held net
        val ext = HashMap<String, List<Cell8934>>()
        for ((key, book) in extBooks8991) {
            val coins = synchronized(book) { book.values.sortedBy { it.atMs } }
            paired9744[key] = coins.count { PAIRED_WORD_9744 in it.feats }
            if (coins.size < MIN_COINS_8934) continue
            val both = try { mineAll9012(coins, coins[coins.size / 2].atMs) } catch (_: Throwable) { null }
            ext[key] = both?.first ?: emptyList()
            both?.second?.let { surveys[key] = it }
        }
        provenExt8991 = ext
        survey9012 = surveys
        publication9061=Publication9061(maxOf(nowMs,System.currentTimeMillis()),out.toMap(),ext.toMap(),paired9744.toMap())
    }

    /**
     * CandidateAdmission8136: [ts] in [lane] as admission evidence when the coin sits in one of the lane's proven cells now
     * ([predPct] = the edge model's forecast for this decision); the best such cell, else null. Meme lanes only.
     */
    fun evidence8934(ts: TokenState, lane: String, predPct: Double?, nowMs: Long = System.currentTimeMillis(), nativeSetup9061:String?=null): CandidateAdmission8136.Evidence8136? {
        try {
            ensureLoaded()
            val l = lane.trim().uppercase()
            val cells = proven[l]
            val ext = EXT_HORIZONS_8991.flatMap { h -> provenExt8991[extKey8991(l, h)].orEmpty().map { it to h } }   // V5.0.8991
            if (!ready || (cells.isNullOrEmpty() && ext.isEmpty()) || l.startsWith("CRYPTO_")) return null
            val (lo, hi) = band(l) ?: return null
            if (!inBand8934(ts.lastMcap, lo, hi)) return null
            val raw = EdgeModel8537.rawFor8610(ts, l, nowMs)
            val stage = try { com.lifecyclebot.engine.TokenMetricStageRouter.snapshot(ts).stage.name } catch (_: Throwable) { "" }
            val setup = nativeSetup9061 ?: try { com.lifecyclebot.engine.ExitProfile7955.entrySetup7955(ts, l, nowMs) } catch (_: Throwable) { "" }
            val liq = (try { LiquidityTruth8037.hydrate8037(ts) } catch (_: Throwable) { ts.lastLiquidityUsd }).let { if (it.isFinite()) it else 0.0 }
            val buyers9002 = try { com.lifecyclebot.engine.market.BuyerFlow8666.read(ts.mint, nowMs)?.distinctBuyers60s?.toDouble() ?: Double.NaN } catch (_: Throwable) { Double.NaN }
            val feats = features8934(ts.mint, stage, setup, raw.v3, predPct ?: Double.NaN, liq, ts.lastMcap, raw.ageMin, buyers9002, l,
                raw.top, LearnerColumns8798.valueOf8873(raw.ext, "venue")).toSet()   // V5.0.9373 — the holder and venue words, live as filed
            val blind9003 = ageBlindBarred9003(l, raw.ageMin)
            val match=match9061(l,feats,blind9003,nowMs)?:return null
            val c=match.first;val horizon=match.second
            if(horizon!=horizon8934(l))servedExt8991.incrementAndGet()
            else served.computeIfAbsent(l){AtomicLong(0L)}.incrementAndGet()
            val id=if(horizon==horizon8934(l))"LANE8934:$l:${c.id}" else "LANE8934:${extKey8991(l,horizon)}:${c.id}"
            return CandidateAdmission8136.Evidence8136(KIND_8934,id,c.n,c.mean,c.z*c.se,runnerRate=c.runRate)
        } catch (_: Throwable) { return null }
    }

    /**
     * V5.0.9003 §A_POCKET_IS_PROOF_ONLY_WHERE_IT_WAS_EARNED — owner, 25 Nov 16:04: "keep going. we have to unlock this
     * trading logic". The 12:01 pipeline: of the specific proofs let through, 2,340 were LANE_POCKET (MOONSHOT 928, EXPRESS
     * 601, SHITCOIN 590, CORE 221) against 50 setups and 9 base pockets — the pocket is the proof behind the live buys, and
     * its cells never knew the coin's age. On the 22-25 Nov rows the cells of that kind pay young and lose old:
     * origin=OTHER +20.4 % under 15 minutes (n 1,529) / -3.6 % past a day (n 274, none doubled); pool $5k-$20k +13.6 % /
     * -21.8 % at 15-60 minutes, -10.7 % at 1-24 h, -4.5 % past a day; forecast >= +5 % +23.3 % / -16.7 % at 15-60 minutes.
     * Such a cell is earned on coins minutes old and was being served to coins hours or days old (9001 left the pockets
     * unshifted on the belief that they carried their age; only the admission cell does). So LIVE, a cell that names no age
     * is not served to a coin whose age band the lane is measured to lose in on its own admitted labels
     * (AgeProof9001.bandLoses9003: 100+ labels, mean + SE under zero). A cell that names the coin's age (9002) is always
     * served, so a lane that proves an old-coin cell trades it; a band that stops losing is served again; paper is unchanged.
     * No refusal is added: the candidate simply carries no pocket evidence and goes on to its other proofs.
     */
    internal fun fits9003(conds: List<String>, feats: Set<String>, ageBlindBarred: Boolean): Boolean =
        feats.containsAll(conds) && PocketHunt8961.applicable(conds, feats) && (!ageBlindBarred || conds.any { it.startsWith("age=") })

    private fun ageBlindBarred9003(lane: String, ageMin: Double): Boolean = try {
        !com.lifecyclebot.engine.RuntimeModeAuthority.isPaper() && AgeProof9001.bandLoses9003(lane, ageMin)
    } catch (_: Throwable) { false }

    /** Every candidate assessment, regardless of which evidence source wins, supplies its already-computed forecast. */
    fun noteHuntDecision8961(ts: TokenState, lane: String, stage: String, predPct: Double?, nowMs: Long, setup: String) {
        if (!PocketHunt8961.fresh(ts.lastPriceUpdate, nowMs)) return
        val v3 = ts.lastV3Score?.toDouble() ?: ts.entryScore.takeIf { it != 0.0 } ?: Double.NaN
        rememberHuntDecision8961(lane, ts.mint, features8934(ts.mint, stage, setup, v3,
            predPct ?: Double.NaN, Double.NaN, Double.NaN).toSet(), ts.lastPriceUpdate, nowMs)
    }

    internal fun rememberHuntDecision8961(lane: String, mint: String, features: Set<String>, observedAtMs: Long, nowMs: Long) {
        if (!PocketHunt8961.fresh(observedAtMs, nowMs)) return
        val key = "${lane.trim().uppercase()}|$mint"
        if (huntDecisions8961.size >= 4_096 && !huntDecisions8961.containsKey(key)) {
            huntDecisions8961.entries.removeIf { !PocketHunt8961.fresh(it.value.observedAtMs, nowMs) }
            if (huntDecisions8961.size >= 4_096) return
        }
        huntDecisions8961[key] = PocketHunt8961.Observation(features, observedAtMs)
    }

    /** Read the lane's existing pocket book at discovery, including unresolved features for bounded hydration. */
    fun huntMatch8961(lane: String, mint: String, liq: Double, mcap: Double, observedAtMs: Long,
                      nowMs: Long): PocketHunt8961.Match {
        // V5.0.9955 (R955): the coin's own forming read only; the pooled cells are no longer loaded or matched
        val laneKey = lane.trim().uppercase()
        val decision = huntDecisions8961["$laneKey|$mint"]
        val research = PocketHunt8961.formingResearch(decision, observedAtMs, nowMs)
        val cells = proven[laneKey].orEmpty()
        if (!ready || cells.isEmpty()) return research
        val sweep = features8934(mint, "NA", "NA", Double.NaN, Double.NaN,
            liq.takeIf { it > 0.0 } ?: Double.NaN, mcap.takeIf { it > 0.0 } ?: Double.NaN, lane = laneKey).toSet()
        val observed = PocketHunt8961.withDecision(sweep, decision, nowMs)
        return cells.map { PocketHunt8961.match(it.conds, observed, observedAtMs, nowMs) }
            .maxByOrNull { it.ordinal }?.let { maxOf(it, research) } ?: research
    }

    fun statusLine8934(): String {
        val coins = books.entries.sortedBy { it.key }.joinToString(",") { (k, v) -> "$k=${synchronized(v) { v.size }}" }.ifBlank { "-" }
        val p = proven.entries.sortedBy { it.key }.joinToString(" ") { (k, v) ->
            if (v.isEmpty()) "$k=none" else "$k=${v.size}[${v.first().id} n${v.first().n} ${"%+.1f".format(v.first().mean)}% ex3${"%+.1f".format(v.first().exTop3)} z${"%.2f".format(v.first().z)}]"
        }.ifBlank { "-" }
        val used = served.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }
        // V5.0.8991 — the longer horizons: coins filed and cells proven per "LANE@4h" / "LANE@24h"
        val extLine = extBooks8991.entries.sortedBy { it.key }.joinToString(",") { (k, v) ->
            val pr = provenExt8991[k].orEmpty()
            "$k=${synchronized(v) { v.size }}" + (if (pr.isEmpty()) "" else "/proven${pr.size}[${pr.first().id} n${pr.first().n} ${"%+.1f".format(pr.first().mean)}%]")
        }.ifBlank { "-" }
        return pocketMapLine9012() + "\n               " + "lanePocket8934[ready=$ready rows=${rows.get()} exitsGraded8971=${exitsGraded8971.get()} laneGraded9077=${laneGraded9077.get()} unavailableManaged9308=${unavailableManaged9308.get()} endpointOnlyManaged9050=${endpointOnlyManaged9050.get()} coins{$coins} proven{$p} served{$used} extended8991{$extLine servedExt=${servedExt8991.get()}} minedAgoMin=${if (minedAtMs > 0L) (System.currentTimeMillis() - minedAtMs) / 60_000L else -1L} " +
            "rule=each lane's in-band coins at its declared research horizon (BLUECHIP 4 h, others 1 h); native 1h designs that fit use witnessed managed exits, longer designs and extended horizons use endpoint research, not realized profit; one coin once; a single feature or a pair proves at 30+ coins, " +
            "both halves positive, mean without the best three > z SE (z deflated over the lane's cells); meme lanes carry it as market-cell evidence]" + " " + SetupBand9342.statusLine() + " " + StopTargetPocket9440.statusLine()
    }

    internal fun provenExtForTest8991(lane: String, horizonMs: Long): List<Cell8934> = provenExt8991[extKey8991(lane, horizonMs)].orEmpty()
    internal fun resetForTest8934() { publication9061=null; extBooks8991.clear(); provenExt8991 = emptyMap(); servedExt8991.set(0L); books.clear(); proven = emptyMap(); survey9012 = emptyMap(); served.clear(); huntDecisions8961.clear(); rows.set(0L); exitsGraded8971.set(0L); laneGraded9077.set(0L); unavailableManaged9308.set(0L); endpointOnlyManaged9050.set(0L); ready = true; loading = false; loadNotBefore8961 = 0L; minedAtMs = 0L }
    internal fun fileForTest8934(o: JSONObject) = file(o)
    internal fun mineForTest8934() = mine(System.currentTimeMillis())
    internal fun provenForTest8934(lane: String): List<Cell8934> = proven[lane].orEmpty()
}
