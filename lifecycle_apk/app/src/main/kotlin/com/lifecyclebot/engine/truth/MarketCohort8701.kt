package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import java.util.concurrent.ConcurrentHashMap

/**
 * V5.0.8701 §THE_WHOLE_NETWORK — owner: "it's meant to be the entire sol network, not just pump fun".
 *
 * The 8689 edge dataset (8,929 decisions, one per coin per 15 minutes, net of cost, both halves of the run):
 *   pump.fun-minted coins, every pool size and age     -4 .. -20 %   (6,259 decisions; 73 % of everything the bot judged)
 *   other Solana coins, pool $5k - $20k                +8.8 % / +6.1 % (267 decisions; a few large winners carry it)
 *   other Solana coins, pool under $5k                 -8 .. -11 %
 *   other Solana coins, pool $100k and over            -2 .. -4 %    (the median coin does not move; the cost is the loss)
 * No lane, source or score separated winners from losers in that data; where the coin was minted and how deep its pool is did.
 *
 * Nothing here is trusted on one dataset. Every Solana coin a lane judges is also filed, once per 15 minutes, under its
 * origin x pool-depth cohort (one more book of the lane's own forward label: executable marks, net of cost). A cohort becomes a
 * LIVE edge only when its own record is proven positive on the bar every plan cohort is held to
 * (LiveEdgeGate7877.cohortProvenPositive7948: 100+ labels, mean minus one standard error above zero, not outlier-suspect).
 * Nothing here refuses a coin.
 */
object MarketCohort8701 {
    private const val PREFIX_8701 = "ORIGIN8701_"
    private const val REFILE_MS_8701 = 15L * 60_000L
    private val ORIGINS_8701 = listOf("PUMP", "PUMP_PAIRED", "OTHER")

    /**
     * V5.0.9107 — the origin a coin's forward labels are FILED under: a pump.fun coin quoted in another asset (a Custom
     * Pair) has its own books, so the paired market is proven or not on its own labels. [origin8701] (pump.fun or not)
     * is unchanged for every reader that asks where a coin was minted.
     */
    fun cohortOrigin9107(mint: String): String =
        if (origin8701(mint) == "PUMP" && (try { com.lifecyclebot.network.QuoteTruth8952.nonSol8952(mint.trim()) } catch (_: Throwable) { false })) "PUMP_PAIRED"
        else origin8701(mint)
    private val BANDS_8701 = listOf("POOL_LT5K", "POOL_5K_20K", "POOL_20K_100K", "POOL_GE100K", "POOL_UNREAD")
    private val lastFiled8701 = ConcurrentHashMap<String, Long>()

    /** Pure: where the coin was minted. pump.fun mints its coins with addresses ending "pump", on its curve and after it. */
    fun origin8701(mint: String): String = if (com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint.trim())) "PUMP" else "OTHER"

    /** Pure: the pool-depth band of [liqUsd]. An unread depth is its own band, never the thinnest one. */
    fun poolBand8701(liqUsd: Double): String = when {
        !liqUsd.isFinite() || liqUsd <= 0.0 -> "POOL_UNREAD"
        liqUsd < 5_000.0 -> "POOL_LT5K"
        liqUsd < 20_000.0 -> "POOL_5K_20K"
        liqUsd < 100_000.0 -> "POOL_20K_100K"
        else -> "POOL_GE100K"
    }

    /** Pure: the forward-label cohort of a coin minted at [mint] with a pool of [liqUsd]. */
    fun cohort8701(mint: String, liqUsd: Double): String = PREFIX_8701 + cohortOrigin9107(mint) + "_" + poolBand8701(liqUsd)

    /**
     * V5.0.8717 §A_FRESH_LAUNCH_IS_ITS_OWN_COHORT — the 8712 edge dataset, one row per coin: under five minutes old with a
     * $10k-50k pool, 124 coins, +13.7 % net at 15 minutes (41 % win, 27 % ran 50 %+), positive in each third of the three
     * days (+4.8 / +16.1 / +20.1), 63 % of them not pump.fun — while the same pool bands at every older age lost. The
     * origin x pool book pooled both, so the one paying group read as a small loss (OTHER 5K_20K +0.8 %, 20K_100K -3.8 %)
     * and could never be proven. A coin whose birth is known and under [FRESH_MIN_8717] minutes old is filed, and read,
     * under its own FRESH cohort; a coin of unknown birth stays where it was. The age edge is the edge model's first
     * (EdgeModel8537.AGE_EDGES), not a new number.
     */
    val FRESH_MIN_8717: Double get() = EdgeModel8537.AGE_EDGES.first()

    /** Pure: the cohort of a coin [ageMin] minutes old (NaN / negative = unknown birth). */
    fun cohortAt8717(mint: String, liqUsd: Double, ageMin: Double): String =
        if (ageMin.isFinite() && ageMin >= 0.0 && ageMin < FRESH_MIN_8717) PREFIX_8701 + cohortOrigin9107(mint) + "_FRESH_" + poolBand8701(liqUsd)
        else cohort8701(mint, liqUsd)

    private fun ageMin8717(ts: TokenState, nowMs: Long): Double =
        try { CanonicalTokenBirthTime7440.launchAgeMs7767(ts, nowMs)?.let { it / 60_000.0 } } catch (_: Throwable) { null } ?: Double.NaN

    private fun cohortOf8717(ts: TokenState, nowMs: Long): String = cohortAt8717(ts.mint, depth(ts), ageMin8717(ts, nowMs))

    /** Pure: is a coin last filed at [lastMs] due again at [nowMs]? */
    internal fun due8701(lastMs: Long?, nowMs: Long): Boolean = lastMs == null || nowMs < lastMs || nowMs - lastMs >= REFILE_MS_8701

    private fun solana(ts: TokenState): Boolean =
        try { com.lifecyclebot.network.HeliusSolanaScope7819.isSolanaMint7819(ts.mint) } catch (_: Throwable) { false }

    private fun depth(ts: TokenState): Double =
        try { LiquidityTruth8037.hydrate8037(ts) } catch (_: Throwable) { ts.lastLiquidityUsd }

    /**
     * ForwardReturnLabeler7731.observe: the cohort a new observation of [ts] is also graded into, at most once per coin per
     * 15 minutes; null when the coin is not a Solana mint or was claimed inside that window. V5.0.8709 — no second
     * observation is made: the cohort is one more book of the lane's own label (8701 filed a duplicate observation per
     * coin, doubling the pending labels and the restart snapshot).
     */
    fun claim8701(ts: TokenState, nowMs: Long): String? {
        if (!solana(ts)) return null
        if (!due8701(lastFiled8701[ts.mint], nowMs)) return null
        if (lastFiled8701.size > 6_000) lastFiled8701.entries.removeIf { nowMs - it.value > REFILE_MS_8701 }
        lastFiled8701[ts.mint] = nowMs
        return cohortOf8717(ts, nowMs)
    }

    /** LiveEdgeGate7877: [ts]'s cohort when its own forward record is proven positive, else null. */
    fun measuredProven8701(ts: TokenState): String? {
        if (!solana(ts)) return null
        val cohort = cohortOf8717(ts, System.currentTimeMillis())
        val stat = try { ForwardReturnLabeler7731.laneStatFor7737(cohort) } catch (_: Throwable) { null }
        return if (LiveEdgeGate7877.cohortProvenPositive7948(stat)) cohort else null
    }

    /**
     * V5.0.8969 — ChainConfirm8950: [ts]'s cohort when its own forward record is CLEARLY losing (n100+, 75 %+ resolved,
     * mean + 2 SE below zero — a stricter bar than the 8703 door's one SE, because a skipped read is a coin left unseen).
     * Reads the coin's held pool depth only (no fetch, no write); an unread pool is never judged.
     */
    fun clearlyLosing8969(ts: TokenState, nowMs: Long): String? {
        if (!solana(ts)) return null
        val liq = ts.lastLiquidityUsd
        if (!(liq.isFinite() && liq > 0.0)) return null
        val cohort = cohortAt8717(ts.mint, liq, ageMin8717(ts, nowMs))
        val stat = try { ForwardReturnLabeler7731.laneStatFor7737(cohort) } catch (_: Throwable) { null }
        return if (clearlyLosingStat8969(stat)) cohort else null
    }

    /** Pure (V5.0.8969). */
    internal fun clearlyLosingStat8969(stat: ForwardReturnLabeler7731.CellStat?): Boolean =
        stat != null && stat.n60 >= 100 && stat.resolvedShare >= 0.75 && stat.stderr60Pct.isFinite() &&
            stat.meanNet60Pct.isFinite() && stat.meanNet60Pct + 2.0 * stat.stderr60Pct < 0.0

    /**
     * V5.0.9558 §THE_PROVEN_ORIGIN_ANSWERS_THE_LANE_PRIORS — 5.0.9555 capture: OTHER_FRESH 5K_20K n323 +75.4 % (74 % won) and
     * 20K_100K n763 +34.1 % (81 % won) at 60 min, net of cost at executable marks, while every PUMP cohort is LOSING; the
     * 8712 / 8895 / 8893 datasets read the same split. A coin of such a cohort is a narrower, proven group than the lane-wide
     * stage / high / origin priors, so it answers them as a proven pocket does. Bar: the cohort is proven ([cohortProvenPositive7948])
     * AND its mean clears two standard errors. Reads held fields only. Safety, economics, named losing setups still refuse.
     */
    fun answersPriors9558(ts: TokenState, nowMs: Long): String? {
        if (!solana(ts)) return null
        val liq = ts.lastLiquidityUsd
        if (!(liq.isFinite() && liq > 0.0)) return null
        val cohort = cohortAt8717(ts.mint, liq, ageMin8717(ts, nowMs))
        val stat = try { ForwardReturnLabeler7731.laneStatFor7737(cohort) } catch (_: Throwable) { null }
        return if (answersStat9558(stat)) cohort else null
    }

    /** Pure (V5.0.9558). */
    internal fun answersStat9558(stat: ForwardReturnLabeler7731.CellStat?): Boolean =
        LiveEdgeGate7877.cohortProvenPositive7948(stat) && stat != null && stat.meanNet60Pct - 2.0 * stat.stderr60Pct > 0.0

    private val live9558 = ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()

    /** CandidateAdmission8136 (LIVE): where each live candidate of a prior-answering cohort ended (measurement only). */
    fun noteLive9558(ts: TokenState, terminal: String, reason: String?, nowMs: Long) {
        val cohort = answersPriors9558(ts, nowMs) ?: return
        val k = cohort.removePrefix(PREFIX_8701) + "|" + terminal + ":" + reason.orEmpty().substringBefore(':').take(40)
        if (live9558.size < 64 || live9558.containsKey(k)) live9558.computeIfAbsent(k) { java.util.concurrent.atomic.AtomicLong(0L) }.incrementAndGet()
    }

    fun funnelLine9558(): String = "provenOrigin9558{" + live9558.entries.sortedByDescending { it.value.get() }
        .joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } +
        " rule=a coin of an origin cohort proven at mean-2SE>0 answers the lane-wide stage/high/origin priors}"

    /**
     * V5.0.8703 — LaneAuthority8577: [ts]'s cohort when its own forward record is proven LOSING, else null. Live capital is
     * steered by the same record that can grant an edge: a coin from a cohort the bot has watched lose 100+ times (net of
     * cost, at executable marks) is bought LIVE only on proven evidence of its own. The record is live — a cohort that
     * stops losing stops refusing — and the door itself retires on the one selection-gate rule if the coins it refuses win.
     */
    fun provenLosing8703(ts: TokenState): String? {
        if (!solana(ts)) return null
        val cohort = cohortOf8717(ts, System.currentTimeMillis())
        val stat = try { ForwardReturnLabeler7731.laneStatFor7737(cohort) } catch (_: Throwable) { null }
        return if (LiveEdgeGate7877.cohortProvenLosing8703(stat)) cohort else null
    }

    /**
     * V5.0.8895 §LOOK_FIRST_WHERE_THE_COHORT_PAYS — owner, 20 Nov: "if it cant [find runners] then we are doing many things
     * wrong even just at the hunter and scanner sources". The 17-20 Nov edge dataset, first decision per coin: pump.fun mints
     * were 85 % of the coins the bot judged (5,644 coins, -8.4 %, 11 % won); not-pump.fun coins at a $5k-$20k cap made
     * +18.1 % +-3.9 (284 coins, 57 % won); the PumpPortal feed brought 3,343 coins (96 % pump.fun) at -12.9 %. On the phone
     * (5.0.8893) this very book read OTHER_FRESH 5K_20K n63 +31.7 %, 20K_100K n98 +34.5 % against PUMP_FRESH LT5K n1300
     * -14.1 %. The watchlist order spent its span on the stage record (8855) and before that on hand freshness / pump-source
     * boosts; where the coin was minted, its age and its pool — the split this book proves — was not in it.
     * Now each coin's cohort is ranked among the cohorts graded on [EdgeModel8537.AUTH_MIN_N]+ labels by their own forward
     * mean, and BotService adds that rank's share of the same span. It only orders the looks; nothing is refused, nothing is
     * admitted, and a coin of an ungraded cohort sits in the middle. Read once per coin per 10 s, from the coin's own fields.
     */
    private const val SHARE_TTL_MS_8895 = 10_000L
    @Volatile private var meansAt8895 = 0L
    @Volatile private var means8895: Map<String, Double> = emptyMap()
    private val cohortCache8895 = ConcurrentHashMap<String, Pair<Long, String>>()

    /** Pure: [cohort]'s rank share (0 worst .. 1 best) among graded [means]; 0.5 when it is not graded; null under two graded. */
    fun shareOf8895(means: Map<String, Double>, cohort: String): Double? {
        if (means.size < 2) return null
        val order = means.entries.sortedBy { it.value }.map { it.key }
        val i = order.indexOf(cohort)
        return if (i < 0) 0.5 else i.toDouble() / (order.size - 1)
    }

    private fun gradedMeans8895(nowMs: Long): Map<String, Double> {
        if (nowMs - meansAt8895 in 0L until SHARE_TTL_MS_8895) return means8895
        val m = HashMap<String, Double>()
        for (o in ORIGINS_8701) for (fresh in listOf("", "FRESH_")) for (b in BANDS_8701) {
            val k = "$PREFIX_8701${o}_$fresh$b"
            val st = try { ForwardReturnLabeler7731.laneStatFor7737(k) } catch (_: Throwable) { null } ?: continue
            if (st.n60 >= EdgeModel8537.AUTH_MIN_N && st.meanNet60Pct.isFinite()) m[k] = st.meanNet60Pct
        }
        means8895 = m; meansAt8895 = nowMs
        return m
    }

    /** BotService's watchlist order: [ts]'s cohort's rank share among the graded cohorts, or null (not Solana / under two graded). */
    fun cohortShare8895(ts: TokenState, nowMs: Long = System.currentTimeMillis()): Double? {
        if (!solana(ts)) return null
        val cohort = cohortCache8895[ts.mint]?.takeIf { nowMs - it.first in 0L until SHARE_TTL_MS_8895 }?.second
            ?: cohortAt8717(ts.mint, ts.lastLiquidityUsd, ageMin8717(ts, nowMs)).also {
                if (cohortCache8895.size > 4_000) cohortCache8895.clear()
                cohortCache8895[ts.mint] = nowMs to it
            }
        return shareOf8895(gradedMeans8895(nowMs), cohort)
    }

    fun statusLine8701(): String = "marketCohort8701[" + ORIGINS_8701.flatMap { o -> listOf(o to "", o to "FRESH_") }.joinToString(" | ") { (o, fresh) ->
        o + (if (fresh.isEmpty()) "" else "_FRESH") + "{" + BANDS_8701.joinToString(",") { b ->
            val s = try { ForwardReturnLabeler7731.laneStatFor7737("$PREFIX_8701${o}_$fresh$b") } catch (_: Throwable) { null }
            b.removePrefix("POOL_") + "=" + (if (s == null) "n0" else "n${s.n60}/${"%+.1f".format(s.meanNet60Pct)}%" +
                (if (LiveEdgeGate7877.cohortProvenPositive7948(s)) "/PROVEN" else if (LiveEdgeGate7877.cohortProvenLosing8703(s)) "/LOSING" else ""))
        } + "}"
    } + "]"
}
