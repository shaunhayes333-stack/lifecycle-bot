package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.TokenFacts
import com.lifecyclebot.engine.truth.TradeTape8100

/**
 * V5.0.8236 §A_DEFAULT_IS_NOT_A_READING — across every trader, lane and specialist.
 *
 * 7925 made the rule for the setup classifier (buy pressure 50, change 0, one-point history are defaults, not readings);
 * 8140 made it for liquidity (unread pool defers, never "low"); 8190 for MANIPULATED's mcap. The 8233/8235 forensics
 * show the other native rules still refusing on the same defaults: EXPRESS NO_CONTINUATION "0.0% < 1.0%" (2,197), QUALITY /
 * BLUECHIP / MOONSHOT / DIP_HUNTER "MCAP_TOO_LOW: $0" on an unhydrated cap, DIP_HUNTER "NOT_A_DIP: 0.0%" on no price
 * history, TREASURY "neutral_momentum;balanced_book" on V3 scores nobody computed (701), and the crypto desk scoring
 * bp=50.0 / chg=0.0 provider rows as flat. Each is a terminal refusal of a coin whose input simply has not arrived.
 *
 * One pure mapping, applied where every meme specialist's native verdict is assembled (SpecialistBrainBridge7542) and in
 * the crypto desk: a refusal whose rule fired on an input that is unobserved becomes a DEFER (re-evaluated when the
 * input lands; "DEFER" is non-terminal to RejectTaxonomy / the veto audit). A real reading below the rule's bar still
 * refuses; safety, rugcheck and liquidity rules are never mapped here.
 */
object LaneInputTruth8236 {
    const val MCAP_DEFER = "NATIVE_MCAP_UNHYDRATED_DEFER_8236"
    const val MOMENTUM_DEFER = "NATIVE_MOMENTUM_UNOBSERVED_DEFER_8236"
    private const val BUY_PRESSURE_DEFER = "NATIVE_BUY_PRESSURE_UNOBSERVED_DEFER_8236"
    const val PRICE_HISTORY_DEFER = "NATIVE_PRICE_HISTORY_UNOBSERVED_DEFER_8236"
    const val V3_UNSCORED_DEFER = "NATIVE_V3_UNSCORED_DEFER_8236"
    const val CRYPTO_DEFER = "CRYPTO_INPUT_UNOBSERVED_DEFER_8236"

    /**
     * V5.0.8951 — Pure: the chain-readable inputs an [Inputs8236] lacks (ChainConfirm8950 names): an unread cap is a price
     * and a supply; unread momentum / price history / buy pressure are the coin's own swap history. V3 is not a chain input.
     */
    fun missing8951(inp: Inputs8236): List<String> {
        val out = ArrayList<String>(4)
        if (!inp.mcap) { out += "PRICE"; out += "SUPPLY" }
        if (!inp.momentum || !inp.priceHistory) out += "HISTORY"
        if (!inp.buyPressure) out += "BP"
        return out
    }

    /** Which native inputs have actually been observed for a token (metadata, not value guesses). */
    data class Inputs8236(
        val mcap: Boolean,
        val momentum: Boolean,
        val buyPressure: Boolean,
        val priceHistory: Boolean,
        val v3: Boolean,
    )

    fun observed8236(ts: TokenState, historyPoints: Int): Inputs8236 = Inputs8236(
        mcap = ts.lastMcap.isFinite() && ts.lastMcap > 0.0,
        momentum = ts.priceChangeObservedAtMs8084 > 0L || historyPoints >= 2 || ts.momentum != null,
        buyPressure = ts.buyPressureObservedAtMs8084 > 0L,
        priceHistory = historyPoints >= 2,
        v3 = ts.lastV3Score != null,
    )

    // V5.0.8598 §FEED — was 120_000L. The trade tape's own freshness was widened 120 s -> 300 s in 8317 ("a read two
    // minutes after the last print returned null STALE"), but this gate — which decides whether the specialist brain
    // treats buy pressure / 5m change as OBSERVED (SpecialistBrainBridge7542.observedBp8491) — was never aligned. At 120 s
    // the brain read ~91% of buy-pressure snapshots as unobserved (dump: buy_pressure 13270/1189) and deferred eligible
    // runners with NATIVE_ELIGIBLE_ON_UNOBSERVED_INPUT_DEFER_8535:BUY_PRESSURE. Match the tape's 300 s window.
    internal fun fresh8491(atMs: Long, nowMs: Long): Boolean = atMs > 0L && nowMs - atMs in 0L..300_000L

    /** Both native and playbook reads use the same timestamp boundary. Six sized
     * executions strictly after the external observation can replace it in either
     * direction. A price-only update, a single transaction or a stale tape cannot. */
    internal fun newerExecutedPressure9883(tape: TradeTape8100.Read?, observed: Long, nowMs: Long): Boolean =
        tape != null && tape.sixthExecutionAt > observed &&
            tape.sixthExecutionAt <= tape.flowAtMs && fresh8491(tape.flowAtMs, nowMs) &&
            tape.executedBp?.let { it.isFinite() && it in 0.0..100.0 } == true

    // Preserve the provider-first rule. A previous fallback is a rolling window, never a
    // second independent provider. Reuse the versioned tape cache until a print arrives or ages out.
    internal fun buyPressure8491(ts: TokenState, nowMs: Long): Double? {
        val prior = TokenFacts.fact(ts, TokenFacts.Field.BUY_PRESSURE_PCT)
        val observed = ts.buyPressureObservedAtMs8084
        val provider = ts.lastBuyPressurePct.takeIf {
            prior?.source != "TAPE_8100" && fresh8491(observed, nowMs) && it.isFinite() && it in 0.0..100.0
        }
        val tape = try { TradeTape8100.read8100(ts.mint, nowMs) } catch (_: Throwable) { null } ?: return provider ?: ownFlow9943(ts.mint, nowMs)?.second
        // A new mark or a lone transaction cannot displace a provider observation.
        if (provider != null && !newerExecutedPressure9883(tape, observed, nowMs)) return provider
        val bp = tape.executedBp?.takeIf { fresh8491(tape.flowAtMs, nowMs) && it.isFinite() && it in 0.0..100.0 } ?: return provider ?: ownFlow9943(ts.mint, nowMs)?.second
        if (prior?.observedAtMs != tape.flowAtMs || prior.value != bp)
            TokenFacts.noteTapeRead(ts, bp, null, tape.flowAtMs, nowMs)
        return bp
    }

    internal fun change5m8491(ts: TokenState, nowMs: Long): Double? {
        val prior = TokenFacts.fact(ts, TokenFacts.Field.CHANGE_5M_PCT)
        if (prior?.source != "TAPE_8100" && fresh8491(ts.priceChangeObservedAtMs8084, nowMs))
            ts.lastPriceChange5m.takeIf { it.isFinite() }?.let { return it }
        val tape = try { TradeTape8100.read8100(ts.mint, nowMs) } catch (_: Throwable) { null } ?: return ownFlow9943(ts.mint, nowMs)?.first
        val change = tape.chg?.first?.takeIf { fresh8491(tape.markAtMs, nowMs) && it.isFinite() } ?: return ownFlow9943(ts.mint, nowMs)?.first
        if (prior?.observedAtMs != tape.markAtMs || prior.value != change)
            TokenFacts.noteTapeRead(ts, null, change, tape.markAtMs, nowMs)
        return change
    }

    /**
     * V5.0.9943 (R616) §MOMENTUM_FROM_THE_COINS_OWN_TRADES — when the lanes' trade tape holds no fresh read of the coin, its 5 minute
     * change (%) and buy pressure (%) as its own record read them from its own trades (CoinRecord9909.flow9943, CoinCortex9926's read
     * in Rust, kept from its chain birth by R612): the move over the last 300 s, or since its first trade while it has traded
     * under 300 s and 3+ times. Only a read made in the last [OWN_FLOW_READ_MS_9943] of a coin whose newest trade is fresh
     * ([fresh8491]); either value null when unread. 5.0.9902: 8 runners waited NATIVE_MOMENTUM_UNOBSERVED (5J1jLq, 8TPMc2, TOKENS,
     * zuzqTt, HbRcia, 2VbLWt, EoVeHc, 6mP1gz) on a tape window that held no fresh read of them.
     */
    internal fun ownFlow9943(mint: String, nowMs: Long): Pair<Double?, Double?>? {
        val f: com.lifecyclebot.engine.truth.CoinRecord9909.Flow9943 = try { com.lifecyclebot.engine.truth.CoinRecord9909.flowRead9943(mint) } catch (_: Throwable) { null } ?: return null
        return own9943(f.move5m, f.buyShare300, f.newestTradeMs, f.readAtMs, nowMs)
    }

    /** Pure (V5.0.9943): the record's own-trade flow as (5 m change %, buy pressure %), or null when the read is stale or empty. */
    internal fun own9943(move5m: Double, buyShare300: Double, newestTradeMs: Long, readAtMs: Long, nowMs: Long): Pair<Double?, Double?>? {
        if (nowMs - readAtMs !in 0L..OWN_FLOW_READ_MS_9943 || !fresh8491(newestTradeMs, nowMs)) return null
        val chg = (move5m * 100.0).takeIf { it.isFinite() }
        val bp = (buyShare300 * 100.0).takeIf { it.isFinite() && it in 0.0..100.0 }
        return if (chg == null && bp == null) null else chg to bp
    }
    internal const val OWN_FLOW_READ_MS_9943 = 60_000L

    private val MCAP_RULES = listOf("MCAP_TOO_LOW", "MCAP TOO LOW", "MCAP_TOO_LOW_", "MCAP=UNKNOWN")
    private val MOMENTUM_RULES = listOf("NO_CONTINUATION", "NO_MOMENTUM", "MOMENTUM_TOO_LOW", "WEAK_MOMENTUM:", "MOM=")
    private val V3_RULES = listOf("NEUTRAL_MOMENTUM", "BALANCED_BOOK", "WEAK_MOMENTUM_", "NO_CONFIRMED_SCALP_SETUP")
    private val BP_RULES = listOf("SELL_PRESSURE", "LOW_BUY_PRESSURE", "BUY_PRESSURE_TOO_LOW", "BUYP=", "BUY_PRESSURE:")
    private val NEVER_MAPPED = listOf("RUG", "SAFETY", "HONEYPOT", "LIQ", "BLOCK", "BLACKLIST", "SELLABILITY")

    /** Pure: the DEFER that replaces a native [reason] fired on an unobserved input, or null when the refusal stands. */
    fun deferFor8236(lane: String, reason: String, inp: Inputs8236): String? {
        val r = reason.uppercase()
        if (r.isBlank() || r.contains("_DEFER") || NEVER_MAPPED.any { r.contains(it) }) return null
        val defer = when {
            !inp.mcap && MCAP_RULES.any { r.contains(it) } && !r.contains("TOO_HIGH") -> MCAP_DEFER
            !inp.priceHistory && r.contains("NOT_A_DIP") -> PRICE_HISTORY_DEFER
            !inp.momentum && !inp.buyPressure && MOMENTUM_RULES.any { r.contains(it) } -> MOMENTUM_DEFER
            !inp.v3 && V3_RULES.any { r.contains(it) } -> V3_UNSCORED_DEFER
            !inp.buyPressure && BP_RULES.any { r.contains(it) } -> BUY_PRESSURE_DEFER
            else -> null
        } ?: return null
        count8236("${defer}_$lane")
        return "$defer:${reason.take(60)}"
    }

    const val ELIGIBLE_UNOBSERVED_DEFER_8535 = "NATIVE_ELIGIBLE_ON_UNOBSERVED_INPUT_DEFER_8535"
    /** Lanes whose native score takes buy pressure as a bullish witness (the bridge fed them 50.0 when it was unobserved). */
    private val BP_WITNESS_LANES_8535 = setOf("QUALITY", "BLUECHIP", "MOONSHOT", "DIP_HUNTER", "CASHGEN", "MANIPULATED")
    /** Lanes whose native score takes the volume ratio as a bullish witness (the bridge fed 1.0 when unmeasured). */
    private val VOLUME_WITNESS_LANES_8535 = setOf("DIP_HUNTER")

    /**
     * V5.0.8535 §P0-05 — the 8236 correction ([deferFor8236]) mapped REFUSALS fired on an unobserved input to a DEFER but
     * skipped ELIGIBLE opinions, so a lane whose rule scored the 50.0 buy-pressure default or the 1.0 volume default as a
     * reading could still qualify a coin (QualityTraderAI / BlueChip / CashGen points for bp 50, DipHunter for volume 1.0).
     * Pure: the DEFER that replaces an eligible opinion of [lane] built on an unobserved required witness, or null.
     */
    fun eligibleOnUnobserved8535(lane: String, inp: Inputs8236, volumeObserved: Boolean): String? {
        val l = lane.uppercase()
        val missing = when {
            l in BP_WITNESS_LANES_8535 && !inp.buyPressure -> "BUY_PRESSURE"
            l in VOLUME_WITNESS_LANES_8535 && !volumeObserved -> "VOLUME"
            else -> return null
        }
        count8236("${ELIGIBLE_UNOBSERVED_DEFER_8535}_$l")
        return "$ELIGIBLE_UNOBSERVED_DEFER_8535:$missing"
    }

    /**
     * Pure: missing provider fields defer. A provider-confirmed zero count / 0% move is
     * observed inactivity, not an excuse to retry the same token indefinitely.
     * Legacy callers without provenance retain their conservative behavior.
     */
    fun cryptoInputsUnobserved8236(
        buys24h: Int, sells24h: Int, change24hPct: Double,
        observedTransactions: Boolean = false, observedPriceChange: Boolean = false,
    ): Boolean = !observedTransactions && !observedPriceChange &&
        buys24h + sells24h <= 0 && (!change24hPct.isFinite() || change24hPct == 0.0)

    private fun count8236(label: String) {
        try { PipelineHealthCollector.labelInc(label) } catch (_: Throwable) {}
    }
}
