package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8750 §EVERY_PRINT_HAS_A_WITNESS — external review of 21641a619 (verified): most tape sources hand TradeTape8100 a
 * price computed from the print itself (sol / tokens: PumpSwap events, pool balance deltas, ProofData, OHLCV, validator),
 * and LaunchHour8628's 8x check then compared that price with itself. A decimal or unit error in a decode (a 9-decimal
 * token read as 6, a non-SOL quote) passed every check and reached the tape, its candles, the label marks, the sniper and
 * the launch replay.
 *
 * Now every print is judged against a witness:
 *  - RESERVES: the caller DECLARES its price a reserves price ([Basis.RESERVES]: pump.fun curve virtual reserves) and the
 *    print's own SOL / tokens agrees with it within [BAND]x (different fields of the same event), as does any independent reading;
 *  - WITNESSED: the price is the print's own ratio and an INDEPENDENT reading of the same coin agrees within [BAND]x: the
 *    curve account (CurveReserves7951), the pool's own vaults (OnChainDepth8038), or the last witnessed print, each no older
 *    than [REF_MAX_AGE_MS];
 *  - OUT_OF_BAND: the witness disagrees — refused and counted (a unit error, never a market move: 8x inside a few minutes);
 *  - UNWITNESSED: nothing independent exists yet — it stays in the in-memory tape (flow, candles) but never reaches the launch
 *    history, the sniper or a label mark, and the coin's pool vaults are asked for, so its next prints are witnessed.
 * Buyer flow (who bought, how much SOL) is recorded before this check: it does not depend on the price.
 */
object PrintWitness8750 {
    private const val BAND = 8.0
    private const val REF_MAX_AGE_MS = 10L * 60_000L
    private const val SAME_RATIO = 1e-6
    private const val MAX_TRACKED = 20_000

    enum class Verdict { RESERVES, WITNESSED, OUT_OF_BAND, UNWITNESSED }

    // ── V5.0.8800 §THE_COIN_IS_ITS_OWN_WITNESS ─────────────────────────────────────────────────────────────────────────
    //
    // Owner, on "plumber" (9a13…pump: watched from +78 s, admitted by its lanes 566 times, never bought, ran ~14x): at
    // +18.5 min a print 500x its price set its peak, and a second stream kept printing a fixed price 7x under it. Every lane
    // and learner then read "96 % under its peak" — a rug — while it ran. The launch-hour exports carry such prints on 34 %
    // of launches (777 of 2,255 on 5.0.8797), clustered at 10x and 100x. The 8x band let a 7x print through, and a
    // 500x one passed whenever its "independent" reading was as wrong as it was (a completed curve's frozen reserves).
    //
    // So a print must also agree with the coin's OWN recent market: within [CONSENSUS_BAND]x of the median of its last
    // [CONSENSUS_KEEP] accepted prints inside [CONSENSUS_WINDOW_MS], once [CONSENSUS_MIN] exist. A genuine re-pricing (a fast
    // pump, a venue change) is taken when [SHIFT_N] consecutive outliers agree with each other within [SHIFT_AGREE]x inside
    // [SHIFT_WINDOW_MS]: the coin's consensus then restarts from them. One stray print (or a stream of them interleaved with
    // real trades) never moves the peak, the low, the candles, the launch tape or a label again.
    private const val CONSENSUS_BAND = 3.0
    private const val CONSENSUS_KEEP = 9
    private const val CONSENSUS_MIN = 5
    private const val CONSENSUS_WINDOW_MS = 3L * 60_000L
    private const val SHIFT_N = 3
    private const val SHIFT_AGREE = 1.5
    private const val SHIFT_WINDOW_MS = 60_000L

    class Consensus8800 {
        val accepted = ArrayDeque<Pair<Double, Long>>()     // (price SOL, chain ms), oldest first
        val outliers = ArrayDeque<Out8801>()
    }

    /** One refused print waiting to prove a re-pricing: its price, chain time, signature and trader (blank: unstated). */
    class Out8801(val px: Double, val at: Long, val sig: String, val wallet: String)

    // V5.0.8801 (external review of 8800, verified): five UNWITNESSED prints could build a coin's baseline, and three copies
    // of one wrong price from one feed re-priced it. A baseline is now built only from witnessed prints, and a re-pricing
    // needs independent trades: different signatures, more than one price, and more than one trader where traders are named.
    private const val DISTINCT_PRICE_8801 = 1e-9

    /** Pure: are these refused prints independent trades — not one feed repeating one price, nor one wallet alone? */
    fun shiftIndependent8801(run: List<Out8801>): Boolean {
        if (run.isEmpty()) return false
        val lo = run.minOf { it.px }; val hi = run.maxOf { it.px }
        if (!(hi > lo * (1.0 + DISTINCT_PRICE_8801))) return false            // a stuck or foreign quote, never a market
        // V5.0.8838 — 8801 only checked that NON-BLANK signatures were unique;
        // three different anonymous quote values therefore passed as three
        // independent on-chain trades. Without a signature there is NO proof
        // that a stream's repeated observations are separate transactions.
        val sigs = run.map { it.sig.trim() }
        if (sigs.any { it.isBlank() } || sigs.distinct().size != run.size) return false
        val namedWallets = run.map { it.wallet.trim() }.filter { it.isNotBlank() }
        if (namedWallets.isNotEmpty() && namedWallets.distinct().size < 2) return false
        return true
    }

    /** Pure: the median of the prices in [prints] no older than [CONSENSUS_WINDOW_MS] before [atMs]; null under [CONSENSUS_MIN]. */
    fun median8800(prints: Collection<Pair<Double, Long>>, atMs: Long): Double? {
        // Event-time order matters: an already-seen FUTURE print cannot be a
        // reference for a late event. The old one-sided age check admitted it.
        val xs = prints.filter { atMs - it.second in 0L..CONSENSUS_WINDOW_MS && it.first.isFinite() && it.first > 0.0 }
            .map { it.first }.sorted()
        if (xs.size < CONSENSUS_MIN) return null
        return if (xs.size % 2 == 1) xs[xs.size / 2] else (xs[xs.size / 2 - 1] + xs[xs.size / 2]) / 2.0
    }

    private fun inBand8800(a: Double, b: Double, band: Double): Boolean = a > 0.0 && b > 0.0 && (a / b).let { it.isFinite() && it in (1.0 / band)..band }

    /**
     * Pure: does [priceSol] at [atMs] stand against the coin's consensus [c]? Updates [c] (accepted prints, the outlier run).
     * Returns true for an accepted print (in band, no consensus yet, or a confirmed re-pricing), false for an outlier.
     * V5.0.8801 — only a [witnessed] print builds the baseline or counts toward a re-pricing; an unwitnessed one is judged
     * by the baseline (and passes while none exists) but leaves it as it was.
     */
    fun consensus8800(c: Consensus8800, priceSol: Double, atMs: Long, witnessed: Boolean = true, sig: String = "", wallet: String = ""): Boolean {
        val med = median8800(c.accepted, atMs)
        if (med == null || inBand8800(priceSol, med, CONSENSUS_BAND)) {
            if (witnessed) {
                c.accepted.addLast(priceSol to atMs)
                while (c.accepted.size > CONSENSUS_KEEP) c.accepted.removeFirst()
                c.outliers.clear()
            }
            return true
        }
        if (!witnessed) return false
        c.outliers.addLast(Out8801(priceSol, atMs, sig, wallet))
        while (c.outliers.isNotEmpty() && atMs - c.outliers.first().at > SHIFT_WINDOW_MS) c.outliers.removeFirst()
        while (c.outliers.size > SHIFT_N) c.outliers.removeFirst()
        val run = c.outliers.toList()
        if (run.size >= SHIFT_N && run.all { r -> run.all { inBand8800(r.px, it.px, SHIFT_AGREE) } } && shiftIndependent8801(run)) {
            c.accepted.clear(); run.forEach { c.accepted.addLast(it.px to it.at) }; c.outliers.clear()
            shifts8800.incrementAndGet()
            return true
        }
        return false
    }

    // ── V5.0.9753 §A_TRADE_PROVES_ITS_OWN_MOVE — one buy of 64.2 SOL took 5oyBbw's curve from 17 to 82 SOL at 130 s: 5.6x in
    //    one trade. The 3x band above called it a phantom and dropped it with the next two trades; a dump of the same size is
    //    dropped the same way, so a crash reached no stop until three more traders had sold under it. On the recorded tapes
    //    1,008 of 8,628 coins fell more than 3x between two neighbouring trades and 788 rose as much.
    //    A constant-product venue prices a trade at the geometric mean of the price before and after it. So a trade states the
    //    price it started from: a curve print (its price is the one AFTER the trade) started at executed² / price; a pool event
    //    names its reserves before the trade. When that starting price fits the coin's own recent trades, the move is the
    //    trade's own size: it is taped at once and the coin's consensus restarts from the price it left. A decimal error, a
    //    foreign pool or a stuck quote is off at the start as well, and is refused as before. ──

    /** The price a trade started from and the price it left, SOL per token. */
    class Moved9753(val before: Double, val after: Double)

    /** Pure: a reserves-priced print's own move, read from its executed SOL and tokens; null without both. */
    internal fun curveMove9753(priceAfter: Double, sol: Double, tokens: Double): Moved9753? {
        if (!(priceAfter > 0.0 && sol > 0.0 && tokens > 0.0)) return null
        val executed = sol / tokens
        val before = executed * executed / priceAfter
        return if (before.isFinite() && before > 0.0) Moved9753(before, priceAfter) else null
    }

    /**
     * Pure: is this trade the reason the price left the coin's band? True only while the coin has a consensus, the trade is
     * not older than its newest accepted print, the price it started from is in band, and its own price or the one it left is not.
     */
    internal fun ownMove9753(c: Consensus8800, priceSol: Double, moved: Moved9753, atMs: Long): Boolean {
        val med = median8800(c.accepted, atMs) ?: return false
        if (c.accepted.any { it.second > atMs }) return false
        if (!(moved.after > 0.0 && moved.after.isFinite()) || !inBand8800(moved.before, med, CONSENSUS_BAND)) return false
        val lo = minOf(moved.before, moved.after) * 0.8; val hi = maxOf(moved.before, moved.after) * 1.25
        if (priceSol !in lo..hi) return false
        return !inBand8800(priceSol, med, CONSENSUS_BAND) || !inBand8800(moved.after, med, CONSENSUS_BAND)
    }

    /** The coin's consensus restarts at the price a proven trade left, at full strength: the next stray print is still judged. */
    internal fun restart9753(c: Consensus8800, after: Double, atMs: Long) {
        c.accepted.clear(); c.outliers.clear()
        repeat(CONSENSUS_MIN) { c.accepted.addLast(after to atMs) }
    }

    /** mint -> its last proven move: when it arrived, its chain time, the price it left. A reading taken before it does not price the coin after it. */
    private class Proven9753(val recvMs: Long, val atMs: Long, val after: Double)
    private val moved9753 = ConcurrentHashMap<String, Proven9753>()
    private val ownMoves9753 = AtomicLong()

    /** The live check: true when [moved] explains this print; the consensus is restarted. */
    private fun provesOwnMove9753(mint: String, priceSol: Double, moved: Moved9753?, atMs: Long, nowMs: Long): Boolean {
        val c = consensus[mint] ?: return false
        if (moved == null) return false
        val own = synchronized(c) { ownMove9753(c, priceSol, moved, atMs).also { if (it) restart9753(c, moved.after, atMs) } }
        if (!own) return false
        if (moved9753.size > MAX_TRACKED) moved9753.entries.removeIf { nowMs - it.value.recvMs > REF_MAX_AGE_MS }
        moved9753[mint] = Proven9753(nowMs, atMs, moved.after)
        ownMoves9753.incrementAndGet()
        return true
    }

    // ── V5.0.8801 §A_PRICE_MUST_FIT_THE_COIN ──────────────────────────────────────────────────────────────────────────
    //
    // The 8800 consensus removes isolated spikes, not a feed that is wrong all the time: 15.7 % of the 5.0.8797 dataset's
    // decisions (235 of 950 coins) carried a price path more than 2.5x away from the coin's own reported market cap, and
    // "plumber"'s whole first hour after graduation ran ~21x high. Two physical facts now bound every print:
    //  - CURVE: a coin on an active pump.fun bonding curve trades between the curve's opening price and its graduation price
    //    (cap ~28 .. ~410 SOL at 1e9 supply); a print outside [CURVE_MIN_CAP_SOL, CURVE_MAX_CAP_SOL] is a unit error;
    //  - ANCHOR: price x supply x SOL/USD may not sit more than [ANCHOR_BAND]x ABOVE the cap an independent source reported
    //    for the coin in the last [ANCHOR_MAX_AGE_MS] (TokenFacts.anchorMcap8801: DexScreener, Birdeye, pump.fun API, curve
    //    account). The allowance grows with the anchor's age (a real run moves the price before the next provider read), and
    //    it is one-sided on purpose: a print far UNDER the anchor may be a real crash, and a crash must always reach the
    //    stops (StopMarkConfirm8418 reads these prints); an isolated low is the consensus's to refuse, a persistent one is a
    //    producer bug repaired at its source (PumpSwapTape8307 maps a pool only once chain has proven it).
    // Every refusal is counted by feed and reason (the report names the producer to repair).
    private const val CURVE_MIN_CAP_SOL = 20.0
    private const val CURVE_MAX_CAP_SOL = 1_000.0
    private const val PUMP_SUPPLY = 1.0e9
    private const val ANCHOR_BAND = 4.0
    private const val ANCHOR_MAX_AGE_MS = 120_000L

    /** Pure: why [priceSol] cannot be this coin's price (null = it can). [anchorAgeMs] is how old [anchorCapUsd] is. */
    fun physicsRefusal8801(priceSol: Double, onActiveCurve: Boolean, supplyWhole: Double, solUsd: Double,
                           anchorCapUsd: Double?, anchorAgeMs: Long = 0L, curveSupplyWhole: Double = supplyWhole): String? {
        if (!(priceSol > 0.0) || !priceSol.isFinite()) return "NOT_A_PRICE"
        // V5.0.8805 — the curve's cap is price x the coin's OWN supply: 8802 assumed 1e9 and refused 10,649 prints in 44 min,
        // mayhem-mode coins (2e9 at launch) among them. An unknown supply is no judgement (the live curve still witnesses).
        if (onActiveCurve && curveSupplyWhole > 0.0 && (priceSol * curveSupplyWhole !in CURVE_MIN_CAP_SOL..CURVE_MAX_CAP_SOL)) return "CURVE_PHYSICS"
        if (anchorCapUsd != null && anchorCapUsd > 0.0 && supplyWhole > 0.0 && solUsd > 0.0) {
            val r = priceSol * supplyWhole * solUsd / anchorCapUsd
            if (!r.isFinite() || r > anchorAllowance8801(anchorAgeMs)) return "MCAP_ANCHOR"
        }
        return null
    }

    /** Pure: how far above an independent cap [ageMs] old a print may sit: [ANCHOR_BAND]x fresh, +[ANCHOR_BAND]x a minute. */
    fun anchorAllowance8801(ageMs: Long): Double = ANCHOR_BAND * (1.0 + maxOf(0L, ageMs) / 60_000.0)

    // V5.0.8801 (external review of 8800, verified): the curve reader refuses a coin KNOWN to have graduated, but a
    // graduation the bot missed (a Helius outage) left the frozen curve standing as the coin's witness, and as its "on the
    // curve" physics. A curve reading is now this coin's only while it is recent, short of completion (the curve completes
    // at ~85 real SOL and freezes there), and no wSOL PumpSwap pool of the coin is proven on chain.
    private const val CURVE_REF_MAX_AGE_MS = 120_000L
    private const val CURVE_COMPLETE_REAL_SOL = 84.0

    /** Pure: may a curve reading of [realSol], [ageMs] old, stand as the coin's price? */
    fun curveUsable8801(realSol: Double, ageMs: Long, provenPool: Boolean): Boolean =
        !provenPool && realSol.isFinite() && realSol >= 0.0 && realSol < CURVE_COMPLETE_REAL_SOL && ageMs in -60_000L..CURVE_REF_MAX_AGE_MS

    /** The coin's live curve, or null (unknown, stale, at completion, graduated, or a proven pool). */
    private fun liveCurve8801(mint: String, nowMs: Long): CurveReserves7951.ExitReserveObservation? = try {
        CurveReserves7951.activeExitObservation(mint, nowMs, CURVE_REF_MAX_AGE_MS)?.takeIf {
            curveUsable8801(it.realSol, nowMs - it.observedAtMs, com.lifecyclebot.network.PumpSwapTape8307.hasProvenPool8801(mint))
        }
    } catch (_: Throwable) { null }

    /** Pure (V5.0.8803): may a cap of [capUsd] be a pump coin's on a live curve ([onLiveCurve]) at [solUsd]? */
    fun curveCapOk8803(capUsd: Double, solUsd: Double, onLiveCurve: Boolean): Boolean {
        if (!onLiveCurve || !(capUsd > 0.0)) return true
        val capSol = EconomicUnitInvariant7061.usdToSol(capUsd, solUsd)
        return !capSol.isFinite() || capSol in CURVE_MIN_CAP_SOL..CURVE_MAX_CAP_SOL      // no SOL price: no judgement
    }

    /** TokenFacts (V5.0.8803): the market-cap fact obeys the same curve physics as every print. */
    internal fun curveCapAllowed8803(mint: String, capUsd: Double, solUsd: Double, nowMs: Long): Boolean {
        val pump = try { com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint) } catch (_: Throwable) { false }
        if (!pump) return true
        return curveCapOk8803(capUsd, solUsd, liveCurve8801(mint, nowMs) != null)
    }

    // ── V5.0.9076 §WHY_A_CURVE_PRINT_IS_REFUSED — the 29 Nov 12:18 report: CURVE_PHYSICS refused 14,699 Helius curve prints
    //    and 7,302 bar prints in 88 min, with nothing saying whether the print, the supply or the market was wrong. Each
    //    refusal is now classed against the coin's live curve price and its supply, and the last ones are kept as samples:
    //      SUPPLY_UNITS     the supply read is not a pump.fun curve supply (1e9 tokens, 2e9 in mayhem mode; 0.5e9-2.5e9 here)
    //      PRICE_UNITS      the print is a power of a thousand away from the curve (a decimals error in the decode)
    //      CURVE_AGREES     the print agrees with the curve within 3x: the curve itself sits outside the band
    //      PRICE_DISAGREES  any other ratio; NO_CURVE_PRICE  no live curve price to class it against
    //    And the decode fault the first class names is repaired at its root: a pump.fun coin's curve supply is a protocol
    //    constant, so a supply read outside 0.5e9-2.5e9 is no supply for the curve check (unknown is no judgement, as 8805
    //    already does for an unread one); the live curve and the coin's own consensus still witness every print. ──
    internal const val PUMP_SUPPLY_MIN_9076 = 0.5e9
    internal const val PUMP_SUPPLY_MAX_9076 = 2.5e9

    /** Pure: the class of a CURVE_PHYSICS refusal of [priceSol] against the live curve's [curveSol] and the [supplyWhole] used. */
    internal fun physicsClass9076(priceSol: Double, curveSol: Double?, supplyWhole: Double): String {
        if (!(supplyWhole in PUMP_SUPPLY_MIN_9076..PUMP_SUPPLY_MAX_9076)) return "SUPPLY_UNITS"
        if (curveSol == null || !(curveSol > 0.0) || !curveSol.isFinite()) return "NO_CURVE_PRICE"
        val r = priceSol / curveSol
        if (!(r > 0.0) || !r.isFinite()) return "PRICE_DISAGREES"
        if (r in (1.0 / 3.0)..3.0) return "CURVE_AGREES"
        val decades = kotlin.math.log10(r)
        val k = kotlin.math.round(decades / 3.0)
        return if (k != 0.0 && kotlin.math.abs(decades - k * 3.0) < 0.5) "PRICE_UNITS" else "PRICE_DISAGREES"
    }

    /** Pure (V5.0.9076): the supply the curve check may use for a pump.fun coin: null when the read is not a curve supply. */
    internal fun curveSupply9076(known: Double?, pump: Boolean): Double? =
        if (known == null || !pump || known in PUMP_SUPPLY_MIN_9076..PUMP_SUPPLY_MAX_9076) known else null

    private val physicsCounts9076 = ConcurrentHashMap<String, AtomicLong>()
    private val physicsSamples9076 = java.util.ArrayDeque<String>()
    private val supplyIgnored9076 = AtomicLong(0L)

    private fun notePhysics9076(src: String, mint: String, priceSol: Double, curveSol: Double?, supply: Double) {
        val cls = physicsClass9076(priceSol, curveSol, supply)
        physicsCounts9076.computeIfAbsent(cls) { AtomicLong(0L) }.incrementAndGet()
        fun g(v: Double?) = if (v != null && v.isFinite()) "%.3g".format(java.util.Locale.US, v) else "-"
        synchronized(physicsSamples9076) {
            physicsSamples9076.addLast("$cls|${src.take(20)}|$mint|px=${g(priceSol)}|curve=${g(curveSol)}|supply=${g(supply)}|capSol=${g(priceSol * supply)}")
            while (physicsSamples9076.size > 8) physicsSamples9076.removeFirst()
        }
    }

    /** Report: CURVE_PHYSICS refusals by class, the supplies set aside, and the last samples. */
    fun physicsLine9076(): String = "curvePhysics9076{${physicsCounts9076.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }} " +
        "supplyNotACurveSupply=${supplyIgnored9076.get()} samples=[${synchronized(physicsSamples9076) { physicsSamples9076.joinToString(" ; ") }}]}"

    // ── V5.0.9515 §A_PAIRED_CURVE_IS_JUDGED_BY_ITS_OWN_CURVE — the 14 Dec 22:01 capture: HELIUS_CURVE_8354:CURVE_PHYSICS
    //    refused 2,174 prints; 3,911 of 3,914 classed CURVE_AGREES (the print equals the coin's own live curve) at capSol
    //    3.66-15, under a SOL curve's own opening cap (~28). A curve quoted in USDC or another coin (QuoteTruth8952.nonSol8952)
    //    is worth less in SOL than the SOL band assumes; it is judged by its own live curve (9076's CURVE_AGREES, 3x). ──
    private val pairedCurveAccepted9515 = AtomicLong(0L)

    /** Pure: may a paired curve's print the SOL cap band would refuse stand, because it agrees with its own live curve? */
    internal fun pairedCurveOk9515(paired: Boolean, priceSol: Double, curveSol: Double?, curveSupplyWhole: Double): Boolean =
        paired && physicsRefusal8801(priceSol, true, Double.NaN, 0.0, null, curveSupplyWhole = curveSupplyWhole) == "CURVE_PHYSICS" &&
            physicsClass9076(priceSol, curveSol, curveSupplyWhole) == "CURVE_AGREES"

    /** [physics8801]: true (counted) when [mint] is a paired curve whose print agrees with its own live curve. */
    private fun pairedCurve9515(mint: String, priceSol: Double, curveSol: Double?, curveSupplyWhole: Double): Boolean {
        val paired = try { com.lifecyclebot.network.QuoteTruth8952.nonSol8952(mint) } catch (_: Throwable) { false }
        if (!pairedCurveOk9515(paired, priceSol, curveSol, curveSupplyWhole)) return false
        pairedCurveAccepted9515.incrementAndGet()
        return true
    }

    /** V5.0.9515 — the quote coin's last accepted (RESERVES / WITNESSED) print: (SOL per whole token, chain ms), or null. */
    internal fun lastWitnessed9515(mint: String): Pair<Double, Long>? = lastWitnessed[mint]

    /** The live inputs of [physicsRefusal8801] for [mint]. */
    private fun physics8801(mint: String, priceSol: Double, nowMs: Long, src: String = ""): String? {
        val pump = try { com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint) } catch (_: Throwable) { false }
        val live9076 = if (pump) liveCurve8801(mint, nowMs) else null
        val onCurve = live9076 != null
        // the coin's verified supply (mint account / DAS), never an assumed one
        val verified = (try { MintSupply8418.wholeOrZero8418(mint) } catch (_: Throwable) { 0.0 })
        val fact = (try {
            com.lifecyclebot.engine.BotService.status.tokens[mint]?.let { TokenFacts.fact(it, TokenFacts.Field.SUPPLY_WHOLE)?.value }
        } catch (_: Throwable) { null }) ?: 0.0
        val known: Double? = if (verified > 0.0) verified else if (fact > 0.0) fact else null
        val curveSupply = curveSupply9076(known, pump)
        if (onCurve && known != null && curveSupply == null) supplyIgnored9076.incrementAndGet()
        val curveSol9076 = live9076?.let { CurveReserves7951.priceSol7951(it.virtualSol, it.virtualTokens) }
        // V5.0.9515 — a paired curve that agrees with its own live curve is not held to the SOL cap band
        val band9515 = onCurve && !pairedCurve9515(mint, priceSol, curveSol9076, curveSupply ?: Double.NaN)
        val anchor = TokenFacts.anchorMcap8801(mint, nowMs, ANCHOR_MAX_AGE_MS)
            ?.takeIf { it.observedAtMs > (moved9753[mint]?.recvMs ?: 0L) }   // V5.0.9753 — a cap reported before the coin's proven move
            ?: return physicsRefusal8801(priceSol, band9515, Double.NaN, 0.0, null, curveSupplyWhole = curveSupply ?: Double.NaN)
                .also { if (it == "CURVE_PHYSICS") notePhysics9076(src, mint, priceSol, curveSol9076, curveSupply ?: Double.NaN) }
        // the anchor is one-sided (too HIGH only), so for a pump coin of unread supply 1e9 is the safe side: a 2e9 mayhem
        // coin's cap reads half, never over its anchor
        // V5.0.9076 — a pump.fun coin's anchor check uses the same curve supply (a raw-unit read would refuse every print as MCAP_ANCHOR)
        val supply = (if (pump) curveSupply else known) ?: if (pump) PUMP_SUPPLY else Double.NaN
        val solUsd = try { com.lifecyclebot.engine.WalletManager.lastKnownSolPrice } catch (_: Throwable) { 0.0 }
        return physicsRefusal8801(priceSol, band9515, supply, solUsd, anchor.value, nowMs - anchor.observedAtMs, curveSupplyWhole = curveSupply ?: Double.NaN)
            .also { if (it == "CURVE_PHYSICS") notePhysics9076(src, mint, priceSol, curveSol9076, curveSupply ?: Double.NaN) }
    }

    private val refusedBy8801 = ConcurrentHashMap<String, AtomicLong>()
    private fun refused8801(src: String, why: String) {
        if (refusedBy8801.size < 200) refusedBy8801.computeIfAbsent("${src.ifBlank { "?" }.take(28)}:$why") { AtomicLong() }.incrementAndGet()
        else refusedBy8801.computeIfAbsent("OTHER:$why") { AtomicLong() }.incrementAndGet()
    }

    private val consensus = ConcurrentHashMap<String, Consensus8800>()
    private val outliers8800 = AtomicLong()
    private val shifts8800 = AtomicLong()

    /** The live check, updating [mint]'s consensus. */
    private fun consensusAccepts8800(mint: String, priceSol: Double, atMs: Long, nowMs: Long, witnessed: Boolean, sig: String, wallet: String): Boolean {
        if (consensus.size > MAX_TRACKED) consensus.entries.removeIf { e -> synchronized(e.value) { e.value.accepted.lastOrNull()?.second ?: 0L } < nowMs - CONSENSUS_WINDOW_MS }
        val c = consensus.computeIfAbsent(mint) { Consensus8800() }
        return synchronized(c) { consensus8800(c, priceSol, atMs, witnessed, sig, wallet) }
    }

    /**
     * DataOrchestrator.onTradePrint7819 (the candle / launch-tape / mark-bar path, fed by feeds that do not all pass
     * [check8750]): read-only — may [priceSol] of [mint] set a bar, a peak or a low? True while the coin has no consensus.
     */
    fun consensusAllows8800(mint: String, priceSol: Double, nowMs: Long = System.currentTimeMillis()): Boolean {
        // V5.0.8801 — the bar path obeys the same physics as the print route
        physics8801(mint, priceSol, nowMs, "BAR_PATH")?.let { refused8801("BAR_PATH", it); return false }
        val c = consensus[mint] ?: return true
        val med = synchronized(c) { median8800(c.accepted, nowMs) } ?: return true
        return inBand8800(priceSol, med, CONSENSUS_BAND)
    }

    /**
     * V5.0.8750 (review of e0c6f3e) — where the caller's price came from, declared by the caller, never inferred from the
     * numbers: RESERVES only for a price read from the venue's own reserves fields of the same event (pump.fun curve virtual
     * reserves: HeliusCurveTape8354, PumpPortal curve frames); everything else is TRADE_RATIO and needs an independent reading.
     */
    enum class Basis { RESERVES, TRADE_RATIO }

    /** Pure: is [priceSol] this print's own SOL / tokens (true also when the print has no usable quantity)? */
    fun ownRatio8750(priceSol: Double, sol: Double, tokens: Double): Boolean =
        sol.isFinite() && sol > 0.0 && tokens.isFinite() && tokens > 0.0 && kotlin.math.abs(priceSol * tokens / sol - 1.0) < SAME_RATIO

    private fun within(a: Double, b: Double): Boolean {
        if (!(a > 0.0 && b > 0.0 && a.isFinite() && b.isFinite())) return false
        val m = a / b
        return m.isFinite() && m in (1.0 / BAND)..BAND
    }

    /**
     * Pure: the verdict on one print of declared [basis] given an independent reference price [refSol] (null when none).
     * A RESERVES price is cross-checked against its own trade's SOL / tokens (different fields of the same event: a decimal
     * error in either shows) and against any independent reading; any other price must agree with an independent reading.
     */
    fun verdict8750(priceSol: Double, sol: Double, tokens: Double, refSol: Double?, basis: Basis = Basis.TRADE_RATIO): Verdict {
        if (!(priceSol > 0.0) || !priceSol.isFinite()) return Verdict.OUT_OF_BAND
        if (refSol != null && !within(priceSol, refSol)) return Verdict.OUT_OF_BAND
        if (basis == Basis.RESERVES) {
            val hasQty = sol.isFinite() && sol > 0.0 && tokens.isFinite() && tokens > 0.0
            if (hasQty && !within(sol / tokens, priceSol)) return Verdict.OUT_OF_BAND
            return Verdict.RESERVES
        }
        return if (refSol != null) Verdict.WITNESSED else Verdict.UNWITNESSED
    }

    private val lastWitnessed = ConcurrentHashMap<String, Pair<Double, Long>>()
    private val counts = Verdict.values().associateWith { AtomicLong() }
    private val vaultAsks = AtomicLong()
    private val askedAt = ConcurrentHashMap<String, Long>()
    private const val ASK_GAP_MS = 60_000L

    /** The newest independent price of [mint] (SOL per token) no older than [REF_MAX_AGE_MS], or null. */
    private fun reference8750(mint: String, nowMs: Long): Double? {
        liveCurve8801(mint, nowMs)?.let { o ->   // V5.0.8801 — never a frozen (missed-graduation) curve
            val p = CurveReserves7951.priceSol7951(o.virtualSol, o.virtualTokens)
            if (p > 0.0 && p.isFinite()) return p
        }
        val proven = moved9753[mint]
        try {
            OnChainDepth8038.freshRead8198(mint, REF_MAX_AGE_MS, nowMs)?.takeIf { it.atMs > (proven?.recvMs ?: 0L) }?.let { r ->
                val p = OnChainDepth8038.priceUsd8038(r.quoteSol, r.baseTokens, 1.0)
                if (p > 0.0 && p.isFinite()) return p
            }
        } catch (_: Throwable) {}
        val last = lastWitnessed[mint]
        if (proven != null && nowMs - proven.recvMs in 0L..REF_MAX_AGE_MS && proven.atMs >= (last?.second ?: 0L)) return proven.after
        return last?.takeIf { nowMs - it.second in 0L..REF_MAX_AGE_MS }?.first
    }

    /**
     * TradeTape8100.note8285: the verdict on this print of [mint] at chain time [atMs]. OUT_OF_BAND keeps it out of the tape
     * entirely. Only RESERVES / WITNESSED prints reach the launch history, the sniper and the label marks; an UNWITNESSED one
     * stays in the in-memory tape (flow, candles) and asks for the coin's pool vaults. Never throws.
     */
    fun check8750(mint: String, priceSol: Double, sol: Double, tokens: Double, atMs: Long, nowMs: Long, basis: Basis = Basis.TRADE_RATIO,
                  src: String = "", sig: String = "", wallet: String = "", moved9753: Moved9753? = null): Verdict = try {
        // V5.0.9753 — a trade whose own size explains the move is judged by where it started, never by the prices it left behind
        val own = provesOwnMove9753(mint, priceSol, if (basis == Basis.RESERVES) curveMove9753(priceSol, sol, tokens) else moved9753, atMs, nowMs)
        val v00 = if (own) verdict8750(priceSol, sol, tokens, null, basis).let { if (it == Verdict.UNWITNESSED) Verdict.WITNESSED else it }
            else verdict8750(priceSol, sol, tokens, reference8750(mint, nowMs), basis)
        if (v00 == Verdict.OUT_OF_BAND) refused8801(src, "WITNESS_8X")
        // V5.0.8801 — the coin's physics (curve range, independent cap) before anything else
        val physics = if (v00 != Verdict.OUT_OF_BAND) physics8801(mint, priceSol, nowMs, src) else null
        if (physics != null) { refused8801(src, physics); try { PipelineHealthCollector.labelInc("TAPE_PRINT_PHYSICS_REFUSED_8801") } catch (_: Throwable) {} }
        val v0 = if (physics != null) Verdict.OUT_OF_BAND else v00
        // V5.0.8800 — an otherwise acceptable print still has to agree with the coin's own recent market.
        val v = if (v0 != Verdict.OUT_OF_BAND && !own &&
            !consensusAccepts8800(mint, priceSol, atMs, nowMs, witnessed = v0 != Verdict.UNWITNESSED, sig = sig, wallet = wallet)) {
            refused8801(src, "CONSENSUS")
            outliers8800.incrementAndGet()
            try { PipelineHealthCollector.labelInc("TAPE_PRINT_CONSENSUS_OUTLIER_8800") } catch (_: Throwable) {}
            Verdict.OUT_OF_BAND
        } else v0
        counts[v]?.incrementAndGet()
        when (v) {
            Verdict.RESERVES, Verdict.WITNESSED -> {
                if (lastWitnessed.size > MAX_TRACKED) lastWitnessed.entries.removeIf { nowMs - it.value.second > REF_MAX_AGE_MS }
                lastWitnessed.merge(mint, priceSol to atMs) { old, new -> if (new.second >= old.second) new else old }
            }
            Verdict.OUT_OF_BAND -> try { PipelineHealthCollector.labelInc("TAPE_PRINT_OUT_OF_BAND_8750") } catch (_: Throwable) {}
            Verdict.UNWITNESSED -> {
                val prior = askedAt[mint]
                if ((prior == null || nowMs - prior !in 0L..ASK_GAP_MS) && com.lifecyclebot.AATEApp.appContextOrNull() != null) {
                    if (askedAt.size > MAX_TRACKED) askedAt.entries.removeIf { nowMs - it.value > ASK_GAP_MS }
                    askedAt[mint] = nowMs
                    try { OnChainDepth8038.requestMints8543(listOf(mint), REF_MAX_AGE_MS); vaultAsks.incrementAndGet() } catch (_: Throwable) {}
                }
            }
        }
        v
    } catch (_: Throwable) { Verdict.UNWITNESSED }

    /**
     * V5.0.8838 — proof belongs to this observed price AND event time, not any
     * print earlier than the most recent witness. The old >= test allowed an
     * UNWITNESSED tape row to become "witnessed" retroactively when a later
     * unrelated price arrived. Callers with a price must bind both fields.
     */
    fun witnessedPrint8750(mint: String, atMs: Long, priceSol: Double): Boolean =
        atMs > 0L && priceSol.isFinite() && priceSol > 0.0 &&
            lastWitnessed[mint]?.let { it.second == atMs && it.first == priceSol } == true

    /** Legacy timestamp-only API, conservative: only the exact newest witnessed event can qualify. */
    fun witnessedPrint8750(mint: String, atMs: Long): Boolean =
        atMs > 0L && lastWitnessed[mint]?.second == atMs

    fun statusLine8750(): String = "printWitness8750[" + Verdict.values().joinToString(" ") { "${it.name.lowercase()}=${counts[it]?.get() ?: 0}" } +
        " vaultAsks=${vaultAsks.get()} tracked=${lastWitnessed.size} refusedBy8801{${refusedBy8801.entries.sortedByDescending { it.value.get() }.take(14).joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }}} consensus8800[outliers=${outliers8800.get()} shifts=${shifts8800.get()} mints=${consensus.size}] ${physicsLine9076()} " +
        "pairedCurveAccepted9515=${pairedCurveAccepted9515.get()} ownMoves9753=${ownMoves9753.get()} " +
        "rule=a print enters the tape only when an independent reading of the coin agrees within ${BAND.toInt()}x and the coin's own last prints agree within ${CONSENSUS_BAND.toInt()}x " +
        "(a trade that proves its own move is taken at once; any other re-pricing on $SHIFT_N agreeing, independent, witnessed prints inside ${SHIFT_WINDOW_MS / 1000}s; only witnessed prints build the baseline)]"
}
