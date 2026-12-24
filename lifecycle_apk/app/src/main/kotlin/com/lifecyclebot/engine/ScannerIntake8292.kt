package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ForwardReturnLabeler7731
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/**
 * V5.0.8292 — scanner / intake source identity.
 *
 * Every scanner callback reached intake as source "SCANNER_DIRECT_<X>" with
 * allSources {X, "SCANNER_DIRECT"}, a watched mint was then re-admitted with
 * allSources {X, "REGISTRY_DUPLICATE_HYDRATE"}, and the chain launch feed tagged
 * "CHAIN_LAUNCH_8179" beside its own source. Those are intake PATHWAYS — how a
 * sighting reached admitProtectedMemeIntake — not discovery sources. They were:
 *  - learned as sources by ScannerSourceBrain (5.0.8286: "SCANNER_DIRECT n=139
 *    WR 16% LEARNED" is the union of every scanner, not a scanner);
 *  - counted as a second, confirming source (allSources.size >= 2), so the brain's
 *    probation shaping for weak single-source feeds could never fire on a scanner
 *    sighting;
 *  - read as a "distinct scanner" by probation, promoting a row on its own echo.
 */
object ScannerSourceTags8292 {
    /** Intake pathways: never a discovery source, never a confirmation. */
    val PATHWAY_TAGS_8292: Set<String> = setOf("SCANNER_DIRECT", "SCANNER_HEAL", "REGISTRY_DUPLICATE_HYDRATE", "LANE_POCKET_RECOVERY_8961")

    /** Feed wrappers / cohorts that are real provenance but never an independent second source. */
    // V5.0.8633 — the boot warmup re-seed is a pathway too: {WIN_MEMORY, HOT_CONVICTION_WARMUP_6282} is one memory, not two feeds.
    private val WRAPPER_TAGS_8292: Set<String> = setOf("CHAIN_LAUNCH_8179", "PROBATION", "HOT_CONVICTION_WARMUP_6282")

    // V5.0.8633 — superseded ALIASES_8292 (PUMP_PORTAL_WS/PUMPPORTAL -> PUMP_PORTAL, RAYDIUM_NEW -> RAYDIUM_NEW_POOL):
    // the endpoint map now lives in SourceTruth8633.endpointOf8633, which keeps those and adds the DexScreener /
    // market-sweep aliases, so every counter reads one endpoint table.

    fun isPathwayTag8292(raw: String): Boolean = raw.trim().uppercase() in PATHWAY_TAGS_8292

    /** Pure: the discovery source inside one tag ("SCANNER_DIRECT_DEX_BOOSTED" -> "DEX_BOOSTED"); "" for a pathway. */
    fun canonicalTag8292(raw: String): String {
        val s = raw.trim().uppercase().removePrefix("SCANNER_DIRECT_").removePrefix("SCANNER_HEAL_").trim()
        return if (s.isBlank() || s in PATHWAY_TAGS_8292) "" else s
    }

    /** Pure: the real discovery sources in a compound provenance string, first-seen order. */
    fun realSources8292(provenance: String): List<String> =
        provenance.split(',', ';', '|', '/', '+').map { canonicalTag8292(it) }.filter { it.isNotBlank() }.distinct()

    /** Pure: the canonical compound key ("PUMP_FUN_NEW,SCANNER_DIRECT" -> "PUMP_FUN_NEW"); "" when nothing real remains. */
    fun canonicalCompound8292(provenance: String): String = realSources8292(provenance).joinToString(",")

    /** Pure: independent feeds behind one sighting. Pathways, wrappers and aliases add none. */
    fun independentSourceCount8292(source: String, allSources: Collection<String>): Int =
        (allSources + source).flatMap { realSources8292(it) }
            .filter { it !in WRAPPER_TAGS_8292 }
            .map { SourceTruth8633.endpointOf8633(it) }
            .distinct().size

    /**
     * Pure: provenance a probation promotion carries into intake. "PROBATION" stays first (the cell family the
     * forward labels already book the pathway under), then the scanners that actually found the coin — before
     * 8292 a promotion arrived as allSources {"PROBATION"} and its discovering scanner was lost to all learning.
     */
    fun probationPromotionSources8292(originalSource: String, addedBy: String): Set<String> {
        val out = linkedSetOf("PROBATION")
        for (raw in listOf(originalSource, addedBy)) {
            for (part in raw.split(',', '|', '+')) {
                if (part.trim().uppercase().startsWith("PROBATION_DEMOTE:")) continue  // the demote reason, not a source
                val n = GlobalTradeRegistry.normalizeProbationSource7819(part)
                if (n.isNotBlank() && n != "PROBATION") out.add(n)
            }
        }
        // V5.0.8303 — a PumpPortal launch parked in probation (cold-pump / budget / over-cap / demoted) is still a
        // PumpPortal launch: its feed leads, so at $10k-$100k under 15 minutes it reads the PUMP_PORTAL_WS cell its
        // population is graded in, not PROBATION|... Every other promotion keeps PROBATION first (unchanged).
        if (FreshLaunchIntake8303.SOURCE_8303 in out) {
            val lead8303 = linkedSetOf(FreshLaunchIntake8303.SOURCE_8303)
            lead8303.addAll(out)
            return lead8303
        }
        return out
    }
}

/**
 * V5.0.8292 — what a source's forward record may do at intake.
 *
 * V5.0.9728 (R214) §A_COIN_IS_NOT_ITS_SCANNER — owner, 24 Dec: "grade coins on their on merits not aggregate data hard rule!".
 * 5.0.9727, 16 minutes on the phone: 421 parked coins were refused their timeout release because the PROBATION pathway's pooled
 * record lost, and 323 more were parked at intake because their scanner's did; 351 heard coins with a price never got a look.
 * The source's record no longer parks, holds, ranks or scores a coin. What the coin itself shows does:
 *  - a parked coin is released at its timeout unless it is a curve coin whose own hour holds not one buyer's trade
 *    ([heldAtTimeout9728]); the first trade releases it;
 *  - the merge queue keeps only the re-serve penalty beside the coin's own tape.
 */
object ScannerSourceQuality8292 {
    const val REPEAT_WINDOW_MS_8292 = 10L * 60_000L
    private const val REPEAT_PENALTY_8292 = 12

    /** Pure: rank delta for one merge entry (the re-serve penalty). */
    fun mergeRankDelta8292(lastEmitAgeMs: Long?): Int =
        if (lastEmitAgeMs != null && lastEmitAgeMs in 0L until REPEAT_WINDOW_MS_8292) -REPEAT_PENALTY_8292 else 0

    /** Pure: a parked coin waits past its timeout only while it is an active curve coin and no buyer but its creator has traded it. */
    internal fun heldAtTimeout9728(curveCoin: Boolean, tradedUsd: Double): Boolean = curveCoin && !(tradedUsd > 0.0)

    /** Live: [entry]'s own hour, asked at its timeout. Logged once per row. */
    fun timeoutPromoteWithheld8292(entry: GlobalTradeRegistry.ProbationEntry): Boolean {
        val curve = try {
            com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(entry.mint) && !com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(entry.mint)
        } catch (_: Throwable) { false }
        if (!heldAtTimeout9728(curve, if (curve) com.lifecyclebot.engine.truth.CurveTruth9352.witnessedVolumeUsd9352(entry.mint, 1.0) else 0.0)) return false
        if (entry.promotionReason != UNTRADED_REASON_9728) {
            entry.promotionReason = UNTRADED_REASON_9728
            try { PipelineHealthCollector.labelInc(UNTRADED_REASON_9728) } catch (_: Throwable) {}
        }
        return true
    }

    private const val UNTRADED_REASON_9728 = "PROBATION_TIMEOUT_HELD_NO_BUYER_YET_9728"
}

/**
 * V5.0.8292 — the scanner re-served watched mints every poll. isSeen() remembers a sighting for 12 s, after
 * which a mint already on the watchlist was emitted again by every list that still carried it (DEX boosted /
 * trending / gainers), each emit costing two or three intake calls: 5.0.8286 last10m new=216 repeat=1300. The
 * watchlist refreshes its own price; the same source re-serving the same watched mint inside 5 minutes is no
 * new evidence. A different source is.
 */
object ScannerReemitGate8292 {
    const val WATCHED_REEMIT_MS_8292 = 5L * 60_000L
    private val lastEmit = ConcurrentHashMap<String, Long>()

    /** Pure decision. */
    fun suppress8292(lastEmitAtMs: Long?, watched: Boolean, nowMs: Long): Boolean =
        watched && lastEmitAtMs != null && (nowMs - lastEmitAtMs) in 0L until WATCHED_REEMIT_MS_8292

    fun shouldSuppress8292(mint: String, source: String, watched: Boolean, nowMs: Long = System.currentTimeMillis()): Boolean =
        suppress8292(lastEmit["$mint|$source"], watched, nowMs)

    fun note8292(mint: String, source: String, nowMs: Long = System.currentTimeMillis()) {
        lastEmit["$mint|$source"] = nowMs
        if (lastEmit.size > 20_000) lastEmit.entries.removeIf { nowMs - it.value > WATCHED_REEMIT_MS_8292 }
    }
}
