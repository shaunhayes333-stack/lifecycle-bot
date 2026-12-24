package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.network.PumpCurveKeys7269
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9032 §A_PUMP_FUN_COIN'S_LP_IS_NOT_A_QUESTION — owner, 26 Nov 21:56: "fix the lp rule on pumpfun coins. only mayhem
 * coins have weird liq. open it up please." The 26 Nov 21:03 report (5.0.9030, 13 min): the buy door's unread proofs were
 * LP_OWNERSHIP_PROOF_PENDING_8522 = 2,967 of 4,988 (holders 561, RugCheck 479, liquidity 210); three in four of the coins
 * it decides on are pump.fun coins. 9007 / 9021 proved a pump.fun coin's LP only while its curve had a reading inside six
 * hours that held the exit floor of real SOL, and only before graduation; after graduation it waited on a provider's figure
 * or a pool read, and a provider report of an unlocked pool refused it.
 *
 * The rule now, for the LP question only: a pump.fun coin that is not Mayhem has no liquidity a dev can pull. On its curve
 * the pump.fun program holds it; at graduation the program moves it to the canonical PumpSwap pool and burns the LP. So the
 * LP rule is PROVEN for a coin that (a) ends in "pump", (b) the pump.fun program itself is known to have made — its curve
 * was seen on the program's own stream or read from its account, it is recorded graduated from a proven source, or its
 * bonding-curve account (the program's own address for that mint, which only the program can create) is read here and
 * exists under the program — and (c) is not Mayhem by its chain supply. (b) is what keeps a mint that merely ends in
 * "pump" (four characters anyone can grind) out: it has no such account. A coin not yet known is read at once, one small
 * account read, and the answer resumes a ticket waiting on it.
 *
 * 9105 expanded the namespace to suffixless program-attested mints. 9302 also consumes that durable attestation here:
 * a verified create or an unpriced trade can prove origin before reserves or a remembered curve key exist. No ordinary
 * PumpSwap pool label is an origin attestation; the canonical migration reader verifies the Pump-derived authority.
 *
 * Unchanged: Mayhem coins are still refused by MayhemMode7943; the curve's exit depth, pool depth, holders, RugCheck, the
 * mint and freeze authorities and every other door still decide. The 70 % rule for coins that are not pump.fun coins is
 * unchanged.
 */
object PumpFunCoin9032 {
    const val REASON_9032 = "PUMP_FUN_LP_BY_CONSTRUCTION_9032"
    private const val PUMP_PROGRAM_9032 = com.lifecyclebot.network.SolanaSwapEvidence8506.PUMP
    internal const val ABSENT_RETRY_MS_9032 = 10L * 60_000L
    internal const val ASK_GAP_MS_9032 = 5_000L
    internal const val MAX_PROVEN_9032 = 12_000

    private val proven: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val absent = ConcurrentHashMap<String, Long>()
    private val lastAsk = ConcurrentHashMap<String, Long>()
    private val inFlight: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val asked = AtomicLong(0L)
    private val provenByRead = AtomicLong(0L)
    private val absentByRead = AtomicLong(0L)
    private val rpcFailed = AtomicLong(0L)
    private val served = AtomicLong(0L)
    private val mayhem = AtomicLong(0L)

    /** Pure: a recognized Pump mint the program made answers the LP rule unless its chain supply identifies Mayhem. */
    /**
     * V5.0.9456 — a coin the pump.fun program made whose chain-read supply is Mayhem's: a fact, refused at once by the owner's rule
     * ("mayhem coins stay refused"). It waited as LP_OWNERSHIP_PROOF_PENDING (lpWait9355 PUMP_MAYHEM_CURVE 5-6 coins a report)
     * until its defer budget ran out, a wait for a proof that could never change the answer. An unread supply stays a wait.
     */
    fun mayhemProven9456(mint: String): Boolean = try {
        val m = mint.trim()
        PumpCurveKeys7269.isPumpMint8658(m) && programKnows9032(m) &&
            mayhemFact9456(OnChainSupplyAuthority7075.supplyOf7075(m))
    } catch (_: Throwable) { false }

    /** Pure (V5.0.9456): a read supply that is Mayhem's. */
    fun mayhemFact9456(chainSupply: Double): Boolean =
        chainSupply > 0.0 && com.lifecyclebot.engine.MayhemMode7943.mayhemSupply(chainSupply)

    fun byConstruction9032(pumpSuffix: Boolean, programKnows: Boolean, chainSupply: Double): Boolean =
        pumpSuffix && programKnows && !(chainSupply > 0.0 && com.lifecyclebot.engine.MayhemMode7943.mayhemSupply(chainSupply))

    /** Pure: what a read of the mint's bonding-curve address says — true the program's account, false none / another owner. */
    fun curveAccountIsPumps9032(accountPresent: Boolean, owner: String): Boolean = accountPresent && owner == PUMP_PROGRAM_9032

    // V5.0.9381 — the full set was wiped at 12,000 ("re-proven on the next look"): every proven coin went back to unanswered at
    //    once, and the program reads re-ran for all of them through a 64-slot queue. Now the oldest quarter leaves, in the order proven.
    private val provenOrder9381 = java.util.concurrent.ConcurrentLinkedQueue<String>()
    private val evicted9381 = AtomicLong(0L)
    private val dropped9381 = AtomicLong(0L)

    private fun remember(m: String) {
        if (!proven.add(m)) return
        provenOrder9381.offer(m)
        if (proven.size >= MAX_PROVEN_9032) {
            while (proven.size > MAX_PROVEN_9032 * 3 / 4) { val old = provenOrder9381.poll() ?: break; if (proven.remove(old)) evicted9381.incrementAndGet() }
        }
    }

    /** Is [mint] a coin the pump.fun program made, by the program's own evidence? Never by the suffix alone. */
    fun programKnows9032(mint: String): Boolean {
        val m = mint.trim()
        if (!PumpCurveKeys7269.isPumpMint8658(m)) return false
        if (proven.contains(m)) return true
        val known = try {
            // 9302: a verified CreateEvent/unpriced TradeEvent can name the coin before it has reserves or a curve key.
            // The durable registry also carries canonical-migration and validated account attestations. It is keyed by
            // the full mint; a PumpPortal label, ordinary PumpSwap pool or vanity suffix does not register an attestation.
            com.lifecyclebot.network.PumpMints9105.known9105(m) ||
                CurveReserves7951.known7951(m) || PumpCurveKeys7269.keyFor(m) != null || PumpCurveKeys7269.isGraduated7392(m)
        } catch (_: Throwable) { false }
        if (known) remember(m)
        return known
    }

    // ── V5.0.9363 §A_GRADUATED_COIN'S_CANONICAL_POOL_PROVES_ITS_ORIGIN — owner, 10 Dec 13:20: "its barely buying anything at all
    //    now". The phone's edge dataset (88,337 decisions, 6-10 Dec), one row per coin: pump.fun coins on PumpSwap in their
    //    first 30 minutes with the ten largest holders under 20 % — n448, managed-exit net +36.9 % ±11.1, 58 % winners, 18 %
    //    reaching +50 %, positive on each of the four days. Of the 121 such coins the bot decided on, the meme lanes admitted 105;
    //    LPSTATE8725 then filed 566 LP decisions on 199 pocket coins (LP_BLOCKED:LT30/NOT_DLMM_pAMMBay6, PENDING:DEFER_SAFETY_PROOF),
    //    463 of them on coins without the "pump" suffix, which this object could not prove. pump.fun's docs
    //    (PUMP_PROGRAM_README.md): at migration "The LP tokens received from the PumpSwap pool are then burnt." The canonical
    //    pool is the PDA ["pool", 0, pool-authority(mint), mint, WSOL] (GradTicks8018.canonicalPool8144) whose creator seed is the
    //    pump program's own PDA, so only pump.fun's migration can create it. A provider market AT that address therefore proves
    //    the coin pump.fun-made and graduated: the registry is told (PumpMints9105, as PumpRoute9118 does on the same account),
    //    the coin is marked graduated, and the 9032 rule answers its LP (Mayhem still excluded: "only mayhem coins have weird
    //    liq"). A pool at any other address proves nothing and is judged as before. ──
    private val canonical9363 = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val canonicalSeen9363 = AtomicLong(0L)

    /** Pure (V5.0.9363): is the canonical pool among the market [keys]? */
    internal fun canonicalAmong9363(canonical: String?, keys: List<String>): Boolean =
        !canonical.isNullOrBlank() && keys.any { it.trim() == canonical }

    /** V5.0.9363 — true (and recorded) when one of [poolKeys] is [mint]'s canonical PumpSwap pool. */
    fun canonicalMarket9363(mint: String, poolKeys: List<String>): Boolean {
        val m = mint.trim()
        if (m.isBlank() || poolKeys.none { it.isNotBlank() }) return false
        val c = canonical9363[m] ?: (try { com.lifecyclebot.network.GradTicks8018.canonicalPool8144(m) } catch (_: Throwable) { null } ?: return false)
            .also { if (canonical9363.size > 6_000) canonical9363.clear(); canonical9363[m] = it }
        if (!canonicalAmong9363(c, poolKeys)) return false
        if (!proven.contains(m)) {
            try { com.lifecyclebot.network.PumpMints9105.confirm9105(m, "CANONICAL_POOL_MARKET_9363") } catch (_: Throwable) {}
            remember(m)
            try { TokenFacts.markGraduated(m, "CANONICAL_POOL_MARKET_9363") } catch (_: Throwable) {}   // the one graduation store
            canonicalSeen9363.incrementAndGet()
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PUMP_FUN_COIN_PROVEN_BY_CANONICAL_POOL_9363") } catch (_: Throwable) {}
        }
        return true
    }

    /** The LP rule's answer for [mint]: true = PROVEN by construction. An unknown "pump" mint is read (async) and answers false now. */
    fun lpByConstruction9032(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val m = mint.trim()
        if (!PumpCurveKeys7269.isPumpMint8658(m)) return false
        if (!programKnows9032(m)) { request9032(m, nowMs); return false }
        val supply = try { OnChainSupplyAuthority7075.supplyOf7075(m) } catch (_: Throwable) { 0.0 }
        val ok = byConstruction9032(true, true, supply)
        if (ok) served.incrementAndGet() else mayhem.incrementAndGet()
        return ok
    }

    /**
     * V5.0.9352 §AN_UNANSWERED_PUMP_PROOF_IS_NOT_AN_UNLOCKED_POOL — a coin with pump.fun's mint shape whose origin the program
     * has not yet answered (no attestation, its bonding-curve account not yet read, or the read failed) is UNANSWERED, not
     * a pool a dev can pull. [proofPending9290] is true only while the read is in flight: in the gap after a failed read
     * (pumpFunLp9032 rpcFailed) or between asks ([ASK_GAP_MS_9032]) the safety report read the curve's "0 % LP locked" as a
     * rug, and BotService stamped the mint rejected and banned for good (ScannerHardRejectStore / BannedTokens) before the
     * proof could land. True from the first look until the program answers either way; a mint whose curve address was
     * read and is NOT the program's ([ABSENT_RETRY_MS_9032]) is answered: false, judged as any other coin.
     */
    internal fun open9352(pumpShaped: Boolean, programKnows: Boolean, absentAgeMs: Long?): Boolean =
        pumpShaped && !programKnows && !(absentAgeMs != null && absentAgeMs in 0L until ABSENT_RETRY_MS_9032)

    fun proofOpen9352(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean = try {
        val m = mint.trim()
        val pump = PumpCurveKeys7269.isPumpMint8658(m)
        if (!pump) originOpen9399(m, nowMs)   // V5.0.9399 — a suffix-less mint's origin is asked, not assumed
        else {
            val known = programKnows9032(m)
            if (!known) request9032(m, nowMs)
            open9352(true, known, absent[m]?.let { nowMs - it })
        }
    } catch (_: Throwable) { false }

    // ── V5.0.9399 §A_SUFFIX_LESS_COIN_IS_ASKED_WHERE_IT_WAS_MADE ──────────────────────────────────────────────────────────
    // Owner 11 Dec 02:07 / 02:19: "fix all now ... everything is meant to be per the coin it looks at"; "keep going on the
    // other work". pump.fun's program does not use the mint's text: proof of origin is its own account at the PDA
    // ["bonding-curve", mint] (pump-public-docs, create / create_v2); the "pump" suffix is a front-end convention. Every
    // isPumpMint8658 rule (off-pump thin-liquidity refusal, the LP rule, the launch zone, curve pricing) read a suffix-less
    // coin as off pump.fun until the program tape happened to hear it, and the one read that answers it (this object's
    // zero-length getAccountInfo) returned at once for a suffix-less mint. 01:07 report: pumpMints9105 known=33,135 of which
    // 33,109 suffix-less, confirmed by a chain read: 1. Now the first look at a suffix-less mint asks the same read (single
    // flight, own queue); while it is in flight, for at most [ORIGIN_WAIT_MS_9399], the coin is UNANSWERED (proofOpen9352
    // true, so no LP hard block and no permanent stamp lands before the answer); a coin the program made is registered
    // (PumpMints9105, source CURVE_ACCOUNT_9399) and judged as pump.fun from then on; any other answer is final for
    // [ORIGIN_ABSENT_KEEP_MS_9399] and the coin is judged exactly as before. LP rules for coins pump.fun did not make are
    // unchanged.
    internal const val ORIGIN_WAIT_MS_9399 = 20_000L
    internal const val ORIGIN_ABSENT_KEEP_MS_9399 = 6L * 60L * 60_000L
    private const val ORIGIN_MAX_9399 = 30_000
    private val originFirstAsk9399 = ConcurrentHashMap<String, Long>()
    private val originAbsent9399 = ConcurrentHashMap<String, Long>()
    private val originInFlight9399: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val originAsked9399 = AtomicLong(0L)
    private val originMade9399 = AtomicLong(0L)
    private val originNot9399 = AtomicLong(0L)
    private val originFailed9399 = AtomicLong(0L)
    private val originDropped9399 = AtomicLong(0L)

    /** Pure: is a suffix-less mint's origin still unanswered — asked, no answer, inside the wait. */
    internal fun originUnanswered9399(firstAskAgeMs: Long?, answeredAbsent: Boolean, made: Boolean): Boolean =
        !made && !answeredAbsent && firstAskAgeMs != null && firstAskAgeMs in 0L until ORIGIN_WAIT_MS_9399

    /** A suffix-less [mint]: ask its origin (once) and say whether the answer is still outstanding. */
    fun originOpen9399(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val m = mint.trim()
        if (m.length !in 32..44 || PumpCurveKeys7269.hasSuffix9107(m)) return false
        if (com.lifecyclebot.network.PumpMints9105.known9105(m)) return false
        val absentAt = originAbsent9399[m]
        if (absentAt != null && nowMs - absentAt in 0L until ORIGIN_ABSENT_KEEP_MS_9399) return false
        if (absentAt != null) originAbsent9399.remove(m)
        val first = originFirstAsk9399.putIfAbsent(m, nowMs) ?: nowMs
        if (first == nowMs || nowMs - first >= ORIGIN_WAIT_MS_9399) askOrigin9399(m, nowMs)
        return originUnanswered9399(nowMs - (originFirstAsk9399[m] ?: first), originAbsent9399.containsKey(m),
            com.lifecyclebot.network.PumpMints9105.known9105(m))
    }

    private fun askOrigin9399(m: String, nowMs: Long) {
        val curve = PumpCurveKeys7269.curveKeyAny9399(m) ?: return
        if (!originInFlight9399.add(m)) return
        originFirstAsk9399[m] = nowMs
        if (originFirstAsk9399.size > ORIGIN_MAX_9399) originFirstAsk9399.entries.removeIf { nowMs - it.value > ORIGIN_ABSENT_KEEP_MS_9399 }
        if (originAbsent9399.size > ORIGIN_MAX_9399) originAbsent9399.entries.removeIf { nowMs - it.value > ORIGIN_ABSENT_KEEP_MS_9399 }
        try {
            originExec9399.execute {
                try { readOrigin9399(m, curve) } catch (_: Throwable) { originFailed9399.incrementAndGet() } finally { originInFlight9399.remove(m) }
            }
        } catch (_: Throwable) { originInFlight9399.remove(m); originFirstAsk9399.remove(m); originDropped9399.incrementAndGet() }
    }

    private fun readOrigin9399(m: String, curve: String) {
        originAsked9399.incrementAndGet()
        val res = com.lifecyclebot.network.KeylessRpc8359.post8359(http, "getAccountInfo", JSONArray().put(curve).put(
            JSONObject().put("encoding", "base64").put("commitment", "confirmed").put("dataSlice", JSONObject().put("offset", 0).put("length", 0))),
            "9399", maxRungs = 3)
        if (res == null || !res.has("value")) { originFailed9399.incrementAndGet(); return }   // asked again after the wait
        val v = res.optJSONObject("value")
        if (curveAccountIsPumps9032(v != null, v?.optString("owner").orEmpty())) {
            com.lifecyclebot.network.PumpMints9105.confirm9105(m, "CURVE_ACCOUNT_9399")
            remember(m)
            originMade9399.incrementAndGet()
            try { PipelineHealthCollector.labelInc("PUMP_FUN_ORIGIN_PROVEN_WITHOUT_SUFFIX_9399") } catch (_: Throwable) {}
            try { com.lifecyclebot.engine.SafetyRefreshQueue.request(m) } catch (_: Throwable) {}
            try { com.lifecyclebot.engine.TicketRetry8327.onProofLanded8330(m) } catch (_: Throwable) {}
        } else {
            originAbsent9399[m] = System.currentTimeMillis()
            originNot9399.incrementAndGet()
        }
    }

    private val originExec9399: java.util.concurrent.ThreadPoolExecutor by lazy {
        java.util.concurrent.ThreadPoolExecutor(
            1, 2, 30L, TimeUnit.SECONDS, java.util.concurrent.ArrayBlockingQueue<Runnable>(128),
            { r -> Thread(r, "pump-origin-9399").apply { isDaemon = true } },
            java.util.concurrent.ThreadPoolExecutor.AbortPolicy(),
        ).also { com.lifecyclebot.util.IdleThreads9728.release(it) }
    }

    // ── V5.0.9408 §THE_POOL_READER_THAT_FINDS_A_PUMP_CURVE_PROVES_THE_ORIGIN — owner, 11 Dec 04:14: "address all of this now
    //    properly". Research (report 'Decision path repairs and past winners', LP section): a pump.fun coin without the suffix and
    //    not yet in the registry had its selected "pool" at its own bonding-curve address; the pool-lock reader (PoolLock8895)
    //    read that account, saw the pump.fun program as owner and filed it UNSUPPORTED (9402 report otherPrograms8937{6EF8rrec=5}),
    //    and the next look hard-blocked it LP_UNREADABLE_FOR_POOL (LiquidityOwnership8522) before the 9399 origin read could
    //    answer. NETs 7cYdXANsKJRJgE5JtLgVTvf7jhwYzJNBHX1DFetSQEr4 (EXPRESS, $11,952 liquidity, other checks passed) went +314 %
    //    after that refusal. An account owned by the pump.fun program at the mint's own bonding-curve PDA is the same proof the
    //    9032 / 9399 reads take; it is now recorded as one (registry, safety refresh, held tickets resume). ──
    private val curveSeenByPoolRead9408 = AtomicLong(0L)

    /** Pure: is [owner]'s account at [pool] the [mint]'s own pump.fun bonding curve? */
    internal fun ownCurve9408(pool: String, owner: String, mintCurve: String?): Boolean =
        owner == PUMP_PROGRAM_9032 && mintCurve != null && pool.trim() == mintCurve

    /** PoolLock8895: a pool read found [mint]'s own pump.fun bonding curve at [pool] (true = recorded as origin proof). */
    fun curveSeenByPoolRead9408(mint: String, pool: String, owner: String): Boolean {
        val m = mint.trim()
        if (!ownCurve9408(pool, owner, PumpCurveKeys7269.curveKeyAny9399(m))) return false
        curveSeenByPoolRead9408.incrementAndGet()
        com.lifecyclebot.network.PumpMints9105.confirm9105(m, "POOL_READ_CURVE_9408")
        remember(m)
        absent.remove(m); originAbsent9399.remove(m)
        try { PipelineHealthCollector.labelInc("PUMP_FUN_ORIGIN_PROVEN_BY_POOL_READ_9408") } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.SafetyRefreshQueue.request(m) } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.TicketRetry8327.onProofLanded8330(m) } catch (_: Throwable) {}
        return true
    }

    fun originLine9399(): String = "origin9399{asked=${originAsked9399.get()} madeByPump=${originMade9399.get()} notPump=${originNot9399.get()} " +
        "failed=${originFailed9399.get()} queueDropped=${originDropped9399.get()} inFlight=${originInFlight9399.size} curveSeenByPoolRead9408=${curveSeenByPoolRead9408.get()}}"

    /** Read [mint]'s bonding-curve address once (single flight, at most every [ASK_GAP_MS_9032]; an absent one again after [ABSENT_RETRY_MS_9032]). */
    internal fun proofPending9290(mint: String): Boolean = inFlight.contains(mint.trim())

    private fun request9032(mint: String, nowMs: Long = System.currentTimeMillis()) {
        val m = mint.trim()
        if (!PumpCurveKeys7269.isPumpMint8658(m) || proven.contains(m)) return
        absent[m]?.let { if (nowMs - it in 0L until ABSENT_RETRY_MS_9032) return }
        lastAsk[m]?.let { if (nowMs - it in 0L until ASK_GAP_MS_9032) return }
        val curve = try { PumpCurveKeys7269.canonicalCurveKey7392(m) } catch (_: Throwable) { null } ?: return
        if (!inFlight.add(m)) return
        lastAsk[m] = nowMs
        if (lastAsk.size > 6_000) lastAsk.entries.removeIf { nowMs - it.value > ASK_GAP_MS_9032 }
        if (absent.size > 6_000) absent.entries.removeIf { nowMs - it.value > ABSENT_RETRY_MS_9032 }
        try { exec.execute { try { read(m, curve) } catch (_: Throwable) {} finally { inFlight.remove(m) } } }
        catch (_: Throwable) { inFlight.remove(m); lastAsk.remove(m); dropped9381.incrementAndGet() }   // V5.0.9381 — counted; asked again on the next look
    }

    private fun read(m: String, curve: String) {
        asked.incrementAndGet()
        val res = com.lifecyclebot.network.KeylessRpc8359.post8359(http, "getAccountInfo", JSONArray().put(curve).put(
            JSONObject().put("encoding", "base64").put("commitment", "confirmed").put("dataSlice", JSONObject().put("offset", 0).put("length", 0))),
            "9032", maxRungs = 3)
        if (res == null || !res.has("value")) { rpcFailed.incrementAndGet(); return }
        val v = res.optJSONObject("value")
        if (curveAccountIsPumps9032(v != null, v?.optString("owner").orEmpty())) {
            remember(m)
            absent.remove(m)
            provenByRead.incrementAndGet()
            try { PipelineHealthCollector.labelInc("PUMP_FUN_COIN_PROVEN_BY_CURVE_ACCOUNT_9032") } catch (_: Throwable) {}
            // the safety report is re-made with the LP answered, and a ticket held on the proof resumes now
            try { com.lifecyclebot.engine.SafetyRefreshQueue.request(m) } catch (_: Throwable) {}
            try { com.lifecyclebot.engine.TicketRetry8327.onProofLanded8330(m) } catch (_: Throwable) {}
        } else {
            absent[m] = System.currentTimeMillis()
            absentByRead.incrementAndGet()
            try { PipelineHealthCollector.labelInc("PUMP_SUFFIX_NOT_A_PUMP_FUN_COIN_9032") } catch (_: Throwable) {}
        }
    }

    private val exec: java.util.concurrent.ThreadPoolExecutor by lazy {
        java.util.concurrent.ThreadPoolExecutor(
            1, 2, 30L, TimeUnit.SECONDS, java.util.concurrent.ArrayBlockingQueue<Runnable>(64),
            { r -> Thread(r, "pump-coin-9032").apply { isDaemon = true } },
            java.util.concurrent.ThreadPoolExecutor.AbortPolicy(),
        ).also { com.lifecyclebot.util.IdleThreads9728.release(it) }
    }

    private val http: OkHttpClient by lazy {
        com.lifecyclebot.network.SharedHttpClient.builder()
            .connectTimeout(2, TimeUnit.SECONDS).readTimeout(4, TimeUnit.SECONDS).callTimeout(4, TimeUnit.SECONDS).build()
    }

    fun line9032(): String = "pumpFunLp9032[served=${served.get()} mayhemNotOpened=${mayhem.get()} known=${proven.size} asked=${asked.get()} " +
        "provenByRead=${provenByRead.get()} provenByCanonicalPool9363=${canonicalSeen9363.get()} queueFullDropped9381=${dropped9381.get()} evictedOldest9381=${evicted9381.get()} notPumpFun=${absentByRead.get()} rpcFailed=${rpcFailed.get()} rule=a coin that the pump.fun " +
        "program made (registry attestation, its curve seen on the program's stream, read from its account, recorded graduated, or its bonding-curve account read here) " +
        "and that is not Mayhem by chain supply has its LP rule PROVEN; the suffix alone proves nothing]"

    internal fun rememberForTest9032(mint: String) { remember(mint.trim()) }
    internal fun resetForTest9032() {
        proven.clear(); provenOrder9381.clear(); absent.clear(); lastAsk.clear(); inFlight.clear()
        asked.set(0L); provenByRead.set(0L); absentByRead.set(0L); rpcFailed.set(0L); served.set(0L); mayhem.set(0L)
    }
}
