package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.OperatorRegistry
import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.engine.WhaleDetector
import com.lifecyclebot.network.PumpCurveKeys7269

/**
 * V5.0.7401 — launch timing authority.
 *
 * A watchlist timestamp is not a token birth timestamp. A token first noticed
 * after a pump must never be relabelled "fresh" merely because it just entered
 * this process. This authority anchors pump.fun launches to the create frame
 * and separates pre-pump ignition from post-pump/fade.
 *
 * No network calls. No hard safety decisions. It is phase truth used by routing
 * and scanners so an old/fading launch is not handed to PROJECT_SNIPER.
 */
object LaunchPhaseAuthority7401 {
    // V5.0.7408 — lane/tool fan-out was recalculating the same launch truth
    // hundreds of times per bot cycle. Cache only across the current observation
    // burst; 750ms is short enough for launch trading while collapsing duplicate
    // reads from V3/specialists/tools.
    private data class Cached7408(val atMs: Long, val snapshot: Snapshot,
        val quoteAt: Long, val quote: Double, val tail: com.lifecyclebot.data.Candle?, val usedAt: Long)
    private data class PhaseEmit7408(val phase: Phase, val atMs: Long)
    private val cache7408 = java.util.concurrent.ConcurrentHashMap<String, Cached7408>()
    private val phaseEmit7408 = java.util.concurrent.ConcurrentHashMap<String, PhaseEmit7408>()
    // V5.0.7425 — session high-water survives local history-window churn. A
    // watchlist/history refresh must not erase the fact that a token already pumped.
    private val observedPeak7425 = java.util.concurrent.ConcurrentHashMap<String, LaunchPeak9476.Session>()
    private const val SNAPSHOT_TTL_MS_7408 = 750L
    private const val SAME_PHASE_EMIT_MS_7408 = 5_000L

    enum class Phase {
        PRE_IGNITION,
        IGNITION,
        EXPANDING,
        POST_PUMP_FADE,
        MATURE_OR_UNKNOWN,
        METADATA_HYDRATING,
    }

    data class Snapshot(
        val phase: Phase,
        val ageMs: Long,
        val createMultiple: Double?,
        val buySharePct: Double,
        val buyTx60s: Int,
        val sellTx60s: Int,
        val distinctBuyers60s: Int,
        val devBuyTx60s: Int,
        val devSellTx60s: Int,
        val accelerationRising: Boolean,
        val largestBuyerSharePct60s: Double = 0.0,
        val top3BuyerSharePct60s: Double = 0.0,
        val repeatBuyerWallets60s: Int = 0,
        val smartMoneyBuyers60s: Int = 0,
        // NaN means no usable price/peak observation. Existing numeric consumers then abstain.
        val currentVsRecentPeak: Double,
        val reason: String,
        val birthResolved: Boolean = true,
        val birthSource: String = "",
        // V5.0.8136 — the flow's provenance (LaunchEvidence8136) and its counts stated only from swap records: null =
        // unknown (no swap feed covers the mint), never a zero read from a missing feed. The Int fields above keep
        // their legacy 0 for existing readers. [lifecycle8136] is the ordered launch state (LaunchLifecycle8136).
        val flowProvenance8136: String = "NONE",
        val buyersKnown8136: Int? = null,
        val buyTxKnown8136: Int? = null,
        val accelerationKnown8136: Boolean? = null,
        val buyerVelocityPerMin8136: Double? = null,
        val lifecycle8136: LaunchLifecycle8136.State8136? = null,
    ) {
        val early: Boolean get() = phase == Phase.PRE_IGNITION || phase == Phase.IGNITION
        val tooLateForSnipe: Boolean get() = phase == Phase.POST_PUMP_FADE
    }

    // V5.0.7767 — the one launch-age rule; unknown stays "late".
    fun trueAgeMs(ts: TokenState, nowMs: Long = System.currentTimeMillis()): Long =
        CanonicalTokenBirthTime7440.launchAgeMs7767(ts, nowMs) ?: Long.MAX_VALUE

    // V5.0.8553 D4 — the one age (resolved birth, else the earliest birth already evidenced); superseded: the bare resolution
    fun resolvedAgeMs(ts: TokenState, nowMs: Long = System.currentTimeMillis()): Long? =
        CanonicalTokenBirthTime7440.launchAgeMs7767(ts, nowMs)


    // V5.0.7402 — CI's kotlin_expression_body_return gate (and the real
    // Kotlin compiler behind it) rejects a bare `return` inside an
    // expression-body function's `= try { ... }`. Converted to block body;
    // logic/behavior unchanged from the 7401 version.
    private fun createMultiple(ts: TokenState): Double? {
        return try {
            // V5.0.9946 (R940) — the launch starts where its first block closes (a create-slot bundle is not a later chase)
            val createSol = LaunchFacts8840.launchBaseSol9946(ts.mint) ?: return null
            val solUsd = com.lifecyclebot.engine.WalletManager.lastKnownSolPrice
            val px = ts.lastPrice
            if (!createSol.isFinite() || createSol <= 0.0 || !solUsd.isFinite() || solUsd <= 0.0 ||
                !px.isFinite() || px <= 0.0) null
            else EconomicUnitInvariant7061.usdToSol(px, solUsd) / createSol
        } catch (_: Throwable) { null }
    }

    private data class Extras8136(val flow: LaunchEvidence8136.FlowRead8136, val state: LaunchLifecycle8136.State8136?)

    /**
     * V5.0.8136 — this read's launch flow restated with its provenance (swap records vs price-only vs nothing), and the
     * ordered lifecycle (LaunchLifecycle8136) advanced with that evidence at decision time [nowMs]. A swap feed
     * "covers" the mint when the keyed PumpPortal stream is live for it or a swap record arrived recently; then an
     * empty tape is a real zero, otherwise the counts are unknown.
     */
    private fun extras8136(
        ts: TokenState,
        mint: String,
        nowMs: Long,
        ageMs: Long?,
        flow: WhaleDetector.LaunchFlow,
        multiple: Double?,
        phase: Phase,
        based9727: Boolean,
    ): Extras8136 {
        val streamCovers = try { com.lifecyclebot.network.PumpFunWS.tradeStreamCoversMint8136(mint) } catch (_: Throwable) { false }
        val covers = streamCovers || LaunchEvidence8136.swapSeenRecently8136(mint, nowMs)
        val priced = (ts.lastPrice.isFinite() && ts.lastPrice > 0.0) || LaunchEvidence8136.priceSeenRecently8136(mint, nowMs)
        val read = LaunchEvidence8136.restate8136(
            tradeCount60s = flow.buyTx60s + flow.sellTx60s,
            swapFeedCovers = covers,
            priceObserved = priced,
            buyers60s = flow.distinctBuyers60s,
            buyTx60s = flow.buyTx60s,
            sellTx60s = flow.sellTx60s,
            buySharePct = flow.buySharePct,
            accelerationRising = flow.accelerationRising,
        )
        val state = try {
            val migrated = (try { ts.tokenMap.migratedOrGraduated } catch (_: Throwable) { false }) ||
                (try { PumpCurveKeys7269.isGraduated7392(mint) } catch (_: Throwable) { false })
            val ev = LaunchLifecycle8136.Evidence8136(
                atMs = nowMs,
                ageMs = ageMs,
                migrated = migrated,
                provenance = read.provenance,
                buyTx60s = read.buyTx60s,
                buyers60s = read.buyers60s,
                buySharePct = read.buySharePct,
                accelerationRising = read.accelerationRising,
                devSold = flow.devSellTx60s > 0,
                createMultiple = multiple,
                fade = phase == Phase.POST_PUMP_FADE,
                based9727 = based9727,
            )
            LaunchLifecycle8136.observe8136(mint, ev, nowMs)
        } catch (_: Throwable) { null }
        return Extras8136(read, state)
    }

    /**
     * V5.0.8535 §P0-09 — pure: the launch age the phase read uses. The canonical birth first; else the admission's proven
     * witness age ([provenAgeMs]: AdmissionBirth8144 create frame / chain mint init / pair created / pump coin record,
     * already classified in-window by the caller); else unknown (MAX_VALUE, unresolved). The sniper proved an in-window
     * age through those witnesses and was then re-deferred here as BIRTH_METADATA_HYDRATING_7449 because this read knew
     * only the canonical birth (8529: 1,261 hydrating, 0 native allows) — and `lateByAge` read MAX_VALUE as "late".
     */
    fun birthRead8535(canonicalBirthMs: Long?, provenAgeMs: Long?, nowMs: Long): Pair<Long, Boolean> = when {
        canonicalBirthMs != null -> (nowMs - canonicalBirthMs).coerceAtLeast(0L) to true
        provenAgeMs != null && provenAgeMs >= 0L -> provenAgeMs to true
        else -> Long.MAX_VALUE to false
    }

    /** A witnessed create / mint / pool origin is resolved birth proof, even without an aggregator birth row. */
    fun birthHydrating8847(birthKnown8535: Boolean): Boolean = !birthKnown8535

    fun snapshot(ts: TokenState, nowMs: Long = System.currentTimeMillis(), provenAgeMs8535: Long? = null): Snapshot {
        val mintKey7408 = ts.mint
        val quoteAt9476 = ts.lastPriceUpdate
        val quote9476 = ts.lastPrice
        val tail9476 = try { synchronized(ts.history) { ts.history.lastOrNull() } } catch (_: Exception) { null }
        if (mintKey7408.isNotBlank()) {
            val cached7408 = cache7408[mintKey7408]
            // V5.0.8535 §P0-09 — a cached unresolved-birth read does not outlive a caller that now holds a proven witness age.
            if (cached7408 != null && nowMs - cached7408.atMs in 0L..SNAPSHOT_TTL_MS_7408 &&
                cached7408.quoteAt == quoteAt9476 && cached7408.quote == quote9476 &&
                cached7408.tail === tail9476 &&
                (!cached7408.snapshot.currentVsRecentPeak.isFinite() || LaunchPeak9476.fresh(cached7408.usedAt, nowMs)) &&
                (provenAgeMs8535 == null || cached7408.snapshot.birthResolved)) {
                return cached7408.snapshot
            }
        }
        val birth7440 = CanonicalTokenBirthTime7440.resolve(ts.mint, nowMs)
        val (age, birthKnown8535) = birthRead8535(birth7440?.birthMs, provenAgeMs8535, nowMs)
        val witnessBirth8535 = birth7440 == null && birthKnown8535
        if (witnessBirth8535) try { PipelineHealthCollector.labelInc("LAUNCH_PHASE_BIRTH_FROM_WITNESS_8535") } catch (_: Throwable) {}
        val dev = try { OperatorRegistry.getDevWallet(ts.mint) } catch (_: Throwable) { null }
        val flow = try { WhaleDetector.launchFlow7401(ts.mint, dev, nowMs) }
            catch (_: Throwable) { WhaleDetector.LaunchFlow(0,0,0.0,0.0,0,0,0,0,0,false,50.0) }
        val smartMoney7450 = try {
            SmartMoneyFeed6394.smartMoneyBuysLast60s(ts.mint, nowMs)
        } catch (_: Throwable) { 0 }

        val bars9476 = try { com.lifecyclebot.engine.SignalHistory9302.read(ts.history, priceCount = 16)
            .candles } catch (_: Throwable) { emptyList() }
        val window9476 = LaunchPeak9476.read(quote9476, quoteAt9476, bars9476, nowMs)
        val session9476 = if (mintKey7408.isNotBlank() && window9476.session.protective > 0.0) {
            observedPeak7425.merge(mintKey7408, window9476.session) { old, fresh -> old.merge(fresh) }
                ?: window9476.session
        } else window9476.session
        // Separate protective direction from the price evidence exported to FDG and Cortex.
        val protectivePrice9476 = quote9476.takeIf { it.isFinite() && it > 0.0 && quoteAt9476 <= nowMs }
            ?: window9476.protectiveLast
        val protectiveRatio9476 = LaunchPriceTruth9308.peakRatio(protectivePrice9476, session9476.protective) ?: Double.NaN
        val peakPos = window9476.ratio(session9476, nowMs)
        val multiple = createMultiple(ts)
        // Superseded by V5.0.9308: a non-finite change is unknown, not an observed flat return.
        val acute5m7425 = LaunchPriceTruth9308.finiteChange(ts.lastPriceChange5m)
        val hourlyChange9308 = LaunchPriceTruth9308.finiteChange(ts.lastPriceChange1h)
        val acuteCascade7425 = LaunchPriceTruth9308.acuteCascade(acute5m7425)
        val pumpedThenReversed7425 = LaunchPriceTruth9308.pumpedThenReversed(hourlyChange9308, acute5m7425)
        // V5.0.9727 §A_BASE_STARTS_A_NEW_LIFE (P1-04) — the session peak is never forgotten, so a coin once 20 % under it read
        // POST_PUMP_FADE for the rest of its life: -25 on the V3 score, -10 in MOONSHOT, its breakout tactics zeroed, however long
        // it had since held a base. A coin on a base ([TokenBase9727.baseHighOf9727]) is measured from the base's own high: under
        // 80 % of THAT it is falling again. A sharp five-minute fall, a developer sale and a pump just reversed still fade it.
        val underPeak9727 = protectiveRatio9476 < 0.80 || peakPos < 0.80
        val basePos9727 = if (!underPeak9727 || age <= 180_000L) null else try {
            TokenBase9727.baseHighOf9727(ts, protectivePrice9476, nowMs)?.let { protectivePrice9476 / it }
        } catch (_: Throwable) { null }
        if (basePos9727 != null) try { PipelineHealthCollector.labelInc("LAUNCH_FADE_READ_FROM_BASE_9727") } catch (_: Throwable) {}
        val observedPeakBreak7425 = window9476.usableBars >= 4 &&
            (basePos9727?.let { it < 0.78 } ?: (protectiveRatio9476 < 0.78 || peakPos < 0.78))

        val sellDominant = flow.sellTx60s >= 3 &&
            (flow.buySharePct < 45.0 || flow.sellTx60s > flow.buyTx60s)
        val devDump = flow.devSellTx60s > 0
        val alreadyExpanded = multiple != null && multiple >= 2.5
        val rolledOver = basePos9727?.let { it < 0.80 } ?: underPeak9727
        val lateByAge = age > 180_000L

        val creatorKnown = !dev.isNullOrBlank()
        // Dev participation is additive evidence, not a prerequisite. The
        // create socket can be ahead of wallet-enriched trade callbacks; lack
        // of a dev trade sample must not make us wait until the pump is obvious.
        val broadOrganic7450 =
            flow.distinctBuyers60s >= 3 &&
            flow.largestBuyerSharePct60s <= 65.0
        val coordinatedIgnition7450 =
            flow.largestBuyerSharePct60s >= 40.0 ||
            flow.repeatBuyerWallets60s >= 2 ||
            flow.devBuyTx60s > 0 ||
            smartMoney7450 >= 2

        val ignitionEvidence =
            age <= 90_000L &&
            !devDump &&
            flow.buyTx60s >= 3 &&
            flow.distinctBuyers60s >= 2 &&
            flow.buySharePct >= 60.0 &&
            flow.accelerationRising &&
            (multiple == null || multiple < 1.8) &&
            (creatorKnown || broadOrganic7450 || coordinatedIgnition7450)

        val earlyInterest =
            age <= 120_000L &&
            !devDump &&
            flow.buyTx60s >= 2 &&
            flow.buySharePct >= 55.0 &&
            (multiple == null || multiple < 1.5)

        val phase = when {
            birthHydrating8847(birthKnown8535) -> Phase.METADATA_HYDRATING
            // V5.0.7425 — direction outranks youth. A token down sharply in the
            // current 5m window, or materially below an already observed peak,
            // cannot be called EXPANDING merely because createMultiple is absent
            // or the bot noticed it less than three minutes ago.
            devDump || acuteCascade7425 || pumpedThenReversed7425 || observedPeakBreak7425 ||
                (alreadyExpanded && (sellDominant || rolledOver)) ||
                (lateByAge && (sellDominant || rolledOver)) -> Phase.POST_PUMP_FADE
            ignitionEvidence -> Phase.IGNITION
            earlyInterest -> Phase.PRE_IGNITION
            age <= 180_000L && !sellDominant && (multiple == null || multiple < 2.5) -> Phase.EXPANDING
            else -> Phase.MATURE_OR_UNKNOWN
        }
        // V5.0.8136 — provenance + the ordered lifecycle, beside (not inside) the legacy routing above.
        val ext8136 = extras8136(ts, mintKey7408, nowMs, if (birthKnown8535) age else null, flow, multiple, phase, basePos9727 != null)

        val reason = buildString {
            append("ageMs=").append(if (birthKnown8535) age else -1L)
            append(" birth=").append(birth7440?.source?.name ?: if (witnessBirth8535) "WITNESS_8535" else "HYDRATING")
            append(" mult=").append(multiple?.let { "%.2f".format(it) } ?: "?")
            append(" flow=").append(flow.buyTx60s).append("B/").append(flow.sellTx60s).append("S")
            append(" buyShare=").append("%.0f".format(flow.buySharePct))
            append(" buyers=").append(flow.distinctBuyers60s)
            append(" devB/S=").append(flow.devBuyTx60s).append('/').append(flow.devSellTx60s)
            append(" accel=").append(flow.accelerationRising)
            append(" largestBuyer=").append("%.0f".format(flow.largestBuyerSharePct60s))
            append(" top3=").append("%.0f".format(flow.top3BuyerSharePct60s))
            append(" repeatWallets=").append(flow.repeatBuyerWallets60s)
            append(" smartMoney=").append(smartMoney7450)
            append(" peakAt9476=").append(window9476.session.through)
            append(" peakPos=").append(peakPos.takeIf { it.isFinite() }?.let { "%.2f".format(it) } ?: "?")
            append(" chg5m=").append(acute5m7425?.let { "%.1f".format(it) } ?: "?")
            append(" chg1h=").append(hourlyChange9308?.let { "%.1f".format(it) } ?: "?")
            append(" acuteFade=").append(acuteCascade7425 || pumpedThenReversed7425 || observedPeakBreak7425)
            append(" prov8136=").append(ext8136.flow.provenance.name)
            append(" stage8136=").append(ext8136.state?.stage?.name ?: "-")
        }
        val out7408 = Snapshot(
            phase, age, multiple, flow.buySharePct, flow.buyTx60s, flow.sellTx60s,
            flow.distinctBuyers60s, flow.devBuyTx60s, flow.devSellTx60s,
            flow.accelerationRising,
            flow.largestBuyerSharePct60s, flow.top3BuyerSharePct60s,
            flow.repeatBuyerWallets60s, smartMoney7450,
            peakPos, reason,
            birthResolved = birthKnown8535,
            birthSource = birth7440?.source?.name ?: if (witnessBirth8535) "WITNESS_8535" else "",
            flowProvenance8136 = ext8136.flow.provenance.name,
            buyersKnown8136 = ext8136.flow.buyers60s,
            buyTxKnown8136 = ext8136.flow.buyTx60s,
            accelerationKnown8136 = ext8136.flow.accelerationRising,
            buyerVelocityPerMin8136 = ext8136.flow.buyersPerMin,
            lifecycle8136 = ext8136.state,
        )
        if (mintKey7408.isNotBlank()) {
            cache7408[mintKey7408] = Cached7408(nowMs, out7408, quoteAt9476, quote9476, tail9476, window9476.session.through)
            val prior7408 = phaseEmit7408[mintKey7408]
            if (prior7408 == null || prior7408.phase != phase || nowMs - prior7408.atMs >= SAME_PHASE_EMIT_MS_7408) {
                phaseEmit7408[mintKey7408] = PhaseEmit7408(phase, nowMs)
                try { PipelineHealthCollector.labelInc("LAUNCH_PHASE_7401_${phase.name}") } catch (_: Throwable) {}
            }
            if (cache7408.size > 20_000) {
                val cutoff7408 = nowMs - 60_000L
                try { cache7408.entries.removeIf { it.value.atMs < cutoff7408 } } catch (_: Throwable) {}
                try { phaseEmit7408.entries.removeIf { it.value.atMs < cutoff7408 } } catch (_: Throwable) {}
                // Keep peak memory only while the mint remains recently observed.
                val liveKeys7425 = cache7408.keys
                try { observedPeak7425.keys.removeIf { it !in liveKeys7425 } } catch (_: Throwable) {}
            }
        } else {
            try { PipelineHealthCollector.labelInc("LAUNCH_PHASE_7401_${phase.name}") } catch (_: Throwable) {}
        }
        return out7408
    }
}
