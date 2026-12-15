package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8144 §UNKNOWN_IS_NOT_OLD_AND_OLD_IS_NOT_UNKNOWN.
 *
 * 5.0.8142: PROJECT_SNIPER refused 2,015 times as BIRTH_METADATA_HYDRATING and qualified zero. A launch age had one
 * resolved-or-nothing answer (CanonicalTokenBirthTime7440), so every mint whose chain birth had not landed read
 * "hydrating" for ever, whether it was a 40-second launch whose create frame the throttle dropped or a three-day-old
 * token with 60,000 signatures that the RPC pager (TokenBirthHydrator7441) gave up on at its page budget.
 *
 * A birth is now read from every witness, with what each one proves:
 *  - KNOWN: a direct witness of the creation — the PumpPortal create frame (any frame, before the create throttle),
 *    pump.fun's own coin record (created_timestamp), the first pool / pair creation, the mint's oldest successful
 *    signature with its history read to the end, or the persisted token-meta copy of one of those. Earliest wins.
 *  - PROVEN_OLDER_THAN: no direct witness, but the token provably existed at some time T — a successful signature seen
 *    while paging back through its history, or the bot's own first sighting of it. Its age is at least now - T, so a
 *    launch window it is already past is a REFUSE (old), never a "hydrating" defer.
 *  - UNKNOWN: nothing observed. Unknown is never fresh and never old: launch lanes DEFER.
 * Nothing is estimated: a lower bound is reported as a lower bound and never as the birth.
 */
object AdmissionBirth8144 {

    enum class Kind8144 { KNOWN, PROVEN_OLDER_THAN, UNKNOWN }
    enum class Window8144 { IN_WINDOW, PAST_WINDOW, UNKNOWN_DEFER }

    /** Every birth witness for one mint at decision time (epoch ms); 0 = not observed. */
    data class Witness8144(
        val createFrameMs: Long = 0L,
        val pumpRecordMs: Long = 0L,
        val pairCreatedMs: Long = 0L,
        val oldestSignatureMs: Long = 0L,
        val metaCreationMs: Long = 0L,
        /** Oldest successful signature seen while the history was NOT yet read to its end (a lower bound only). */
        val historyFloorMs: Long = 0L,
        /** When this bot first saw the mint (a lower bound only: nothing is seen before it exists). */
        val firstSeenMs: Long = 0L,
        /**
         * V5.0.8169 — the creation time of a pool that is NOT the launch itself (a graduated PumpSwap / Raydium pair, any
         * DexScreener best pair other than a pump mint's own bonding curve): the token existed then, so a lower bound only.
         */
        val poolFloorMs: Long = 0L,
        /** V5.0.8179 — the block time of a confirmed transaction that initialised this mint (ChainLaunchFeed8179): its birth. */
        val chainMintInitMs: Long = 0L,
        /** V5.0.9465 — the create frame supplied validated program event seconds, not just an arrival clock. */
        val createFrameChainTime9465: Boolean = false,
    )

    /** [birthMs] is set only for KNOWN; [minAgeMs] is the age for KNOWN and the proven lower bound for PROVEN_OLDER_THAN. */
    data class Read8144(val kind: Kind8144, val birthMs: Long, val minAgeMs: Long, val source: String)

    internal const val MIN_VALID_MS_8144 = 1_577_836_800_000L
    private const val FUTURE_SLACK_MS_8144 = 60_000L

    internal fun plausible8144(ms: Long, nowMs: Long): Boolean = ms >= MIN_VALID_MS_8144 && ms <= nowMs + FUTURE_SLACK_MS_8144

    /** Pure: pump.fun's created_timestamp arrives in seconds on some endpoints and in ms on others. */
    fun epochMs8144(raw: Long): Long = when {
        raw <= 0L -> 0L
        raw < 100_000_000_000L -> raw * 1000L
        else -> raw
    }

    /** Pure: the birth the witnesses support at [nowMs] (direct witnesses first, earliest wins; then lower bounds). */
    fun read8144(w: Witness8144, nowMs: Long): Read8144 {
        // V5.0.8418 §THE_CHAIN_PROOF_WINS — pump.fun's created_timestamp is an API observation of the creation; when the
        // transaction that initialised the mint is held (proven oldest signature, chain mint init) the record is not used.
        val chainProof8418 = plausible8144(w.oldestSignatureMs, nowMs) || plausible8144(w.chainMintInitMs, nowMs)
        val direct = listOf(
            (if (w.createFrameChainTime9465) PROGRAM_CREATE_TIME_9465 else "CREATE_FRAME") to w.createFrameMs,
            "PUMP_COIN_RECORD" to (if (chainProof8418) 0L else w.pumpRecordMs),
            "PAIR_CREATION" to w.pairCreatedMs,
            "OLDEST_SIGNATURE" to w.oldestSignatureMs,
            "TOKEN_META" to w.metaCreationMs,
            "CHAIN_MINT_INIT" to w.chainMintInitMs,   // V5.0.8179
        ).filter { plausible8144(it.second, nowMs) }
        direct.minByOrNull { it.second }?.let { (src, ms) ->
            return Read8144(Kind8144.KNOWN, ms, (nowMs - ms).coerceAtLeast(0L), src)
        }
        val floors = listOf("HISTORY_FLOOR" to w.historyFloorMs, "POOL_FLOOR" to w.poolFloorMs, "FIRST_SEEN" to w.firstSeenMs)
            .filter { plausible8144(it.second, nowMs) && it.second <= nowMs }
        floors.minByOrNull { it.second }?.let { (src, ms) ->
            return Read8144(Kind8144.PROVEN_OLDER_THAN, 0L, nowMs - ms, src)
        }
        return Read8144(Kind8144.UNKNOWN, 0L, 0L, "UNKNOWN")
    }

    /** Pure: a launch window ([windowMs]) against a birth read. A lower bound past the window is proof of age. */
    fun window8144(r: Read8144, windowMs: Long): Window8144 = when (r.kind) {
        Kind8144.KNOWN -> if (r.minAgeMs > windowMs) Window8144.PAST_WINDOW else Window8144.IN_WINDOW
        Kind8144.PROVEN_OLDER_THAN -> if (r.minAgeMs > windowMs) Window8144.PAST_WINDOW else Window8144.UNKNOWN_DEFER
        Kind8144.UNKNOWN -> Window8144.UNKNOWN_DEFER
    }

    // ── runtime witnesses (bounded, earliest kept) ──

    private const val CAP_8144 = 8_000
    // superseded by V5.0.9465 — ConcurrentHashMap<String, Long> retained an arrival as if it were the program's time.
    // Same bounded map; a typed value keeps source-time provenance without a second per-mint history.
    internal data class CreateFrame9465(val birthMs: Long, val chainTime: Boolean) {
        val source: String get() = if (chainTime) PROGRAM_CREATE_TIME_9465 else "CREATE_FRAME"
    }
    private val createFrames = ConcurrentHashMap<String, CreateFrame9465>()
    private val pumpRecords = ConcurrentHashMap<String, Long>()
    private val oldestSigs = ConcurrentHashMap<String, Long>()
    private val historyFloors = ConcurrentHashMap<String, Long>()
    private val observedFloors8394 = ConcurrentHashMap<String, Long>()
    private val reads = ConcurrentHashMap<String, AtomicLong>()
    // V5.0.8169 — DexScreener pair creation, already on the wire (best pair, sweep enrichment) and dropped: a pump mint's
    // own bonding-curve pair is its create event (direct); any other pool only proves the token existed then (a floor).
    private val curvePairs8169 = ConcurrentHashMap<String, Long>()
    private val poolFloors8169 = ConcurrentHashMap<String, Long>()
    // V5.0.8179 — mints whose initialisation the chain launch feed saw in a confirmed pool-creation transaction.
    private val chainMintInits8179 = ConcurrentHashMap<String, Long>()
    // V5.0.8169 — distinct mints a launch lane had to defer as UNKNOWN, keyed by feed and pump suffix.
    private val unknownMints8169 = ConcurrentHashMap<String, String>()

    private fun makeRoom8144(map: ConcurrentHashMap<String, Long>, mint: String) {
        if (map.size >= CAP_8144 && !map.containsKey(mint)) {
            // The oldest births matter least to a launch window; an evicted one is re-proven old by its history floor.
            try { map.entries.sortedBy { it.value }.take(CAP_8144 / 10).forEach { map.remove(it.key) } } catch (_: Throwable) {}
        }
    }

    private fun putEarliest8144(map: ConcurrentHashMap<String, Long>, mint: String, ms: Long) {
        val m = mint.trim()
        if (m.length !in 32..44 || !plausible8144(ms, System.currentTimeMillis())) return
        makeRoom8144(map, m)
        map.merge(m, ms) { a, b -> minOf(a, b) }
    }

    private fun firstReadablePumpRecord8144(mint: String, ms: Long, now: Long): Boolean {
        if (mint.length !in 32..44 || !plausible8144(ms, now)) return false
        makeRoom8144(pumpRecords, mint)
        // The map update, not a prior containsKey read, owns the first usable publication.
        var newlyReadable = false
        pumpRecords.compute(mint) { _, prior ->
            newlyReadable = ms <= now && (prior == null || prior > now)
            if (prior == null) ms else minOf(prior, ms)
        }
        return newlyReadable
    }

    private fun count8144(label: String) {
        reads.computeIfAbsent(label) { AtomicLong(0) }.incrementAndGet()
        try { PipelineHealthCollector.labelInc(label) } catch (_: Throwable) {}
    }

    internal const val PROGRAM_CREATE_TIME_9465 = "PROGRAM_CREATE_TIME_9465"

    /** Program seconds are source time (not an exact wall clock). Missing/invalid seconds keep the existing arrival fallback. */
    internal fun createFrame9465(receiptMs: Long, chainSecond: Long): CreateFrame9465 {
        // Check seconds before multiplying: a future value, millisecond-valued input or overflow is never promoted.
        val chain = receiptMs >= MIN_VALID_MS_8144 && chainSecond in (MIN_VALID_MS_8144 / 1000L)..(receiptMs / 1000L)
        return CreateFrame9465(if (chain) chainSecond * 1000L else receiptMs, chain)
    }

    private fun putCreateFrame9465(mint: String, frame: CreateFrame9465) {
        val m = mint.trim()
        if (m.length !in 32..44 || !plausible8144(frame.birthMs, System.currentTimeMillis())) return
        if (createFrames.size >= CAP_8144 && !createFrames.containsKey(m)) {
            // The same earliest-birth/oldest-tenth retirement policy as putEarliest8144.
            try { createFrames.entries.sortedBy { it.value.birthMs }.take(CAP_8144 / 10).forEach { createFrames.remove(it.key) } } catch (_: Throwable) {}
        }
        createFrames.merge(m, frame) { a, b ->
            if (b.birthMs < a.birthMs || b.birthMs == a.birthMs && b.chainTime && !a.chainTime) b else a
        }
    }

    /** A create arrived at [atMs]; authenticated program seconds may date its birth. Heard/dispatch time stays [atMs]. */
    fun noteCreateFrame8144(mint: String, atMs: Long = System.currentTimeMillis(), chainSecond9465: Long = 0L) {
        val frame9465 = createFrame9465(atMs, chainSecond9465)
        if (!createFrames.containsKey(mint.trim())) try { MarketEvidence8346.noteBirthPumpCreate8346() } catch (_: Throwable) {}   // V5.0.8346
        // superseded by V5.0.9465 — LaunchHour8628.birth(mint.trim(), atMs)
        LaunchHour8628.birth(mint.trim(), frame9465.birthMs)
        try { HeardClock9075.heard9075(mint, atMs, "CREATE") } catch (_: Throwable) {}   // V5.0.9075 — the heard-to-decision clock starts
        // V5.0.9217 — the supply is asked for at the create (once per mint), so a trigger seconds later has a verified cap
        if (!createFrames.containsKey(mint.trim())) try { MintSupply8418.wholeOrRequest8418(mint.trim()) } catch (_: Throwable) {}
        // superseded by V5.0.9465 — putEarliest8144(createFrames, mint, atMs)
        putCreateFrame9465(mint, frame9465)
    }

    /** pump.fun coin record (mark fan-out, new-coin scan, birth hydrator): its created_timestamp is the create event. */
    fun notePumpCoinRecord8144(mint: String, createdTimestampRaw: Long) {
        val ms = epochMs8144(createdTimestampRaw)
        if (ms > 0L) {
            if (!pumpRecords.containsKey(mint.trim())) try { MarketEvidence8346.noteBirthPumpCreate8346() } catch (_: Throwable) {}   // V5.0.8346
            LaunchHour8628.birth(mint.trim(), ms)
            val m = mint.trim()
            val now = System.currentTimeMillis()
            if (firstReadablePumpRecord8144(m, ms, now)) {
                // Like the completed RPC walk, notify only after the witness is readable.
                // A repeated scan, a stale/future age or a record displaced by chain proof cannot reopen this lane.
                if (now - ms in 0L..LaunchChase7280.FRESH_WINDOW_MS) {
                    val birth = LaunchBirth8169.launchBirth8169(m, now)
                    if (birth?.source == "PUMP_COIN_RECORD" && birth.birthMs == ms) {
                        InputLanded9411.landed9411(m, InputLanded9411.BIRTH_9411, now)
                    }
                }
            }
        }
    }

    /** Discovery observation is a minimum-age witness, never a chain signature or verified birth. */
    fun noteObservation8394(mint: String, atMs: Long) = putEarliest8144(observedFloors8394, mint, atMs)

    /**
     * TokenBirthHydrator7441: the mint's history was read to its end AND (V5.0.8418) its oldest successful transaction
     * ran InitializeMint / InitializeMint2 on this mint. An oldest row that did not is only [noteHistoryFloor8144].
     */
    fun noteOldestSignature8144(mint: String, ms: Long) {
        if (!oldestSigs.containsKey(mint.trim())) try { MarketEvidence8346.noteBirthSignatureWalk8346() } catch (_: Throwable) {}   // V5.0.8346
        LaunchHour8628.birth(mint.trim(), ms)
        putEarliest8144(oldestSigs, mint, ms)
    }

    /** TokenBirthHydrator7441: a successful signature seen while paging back (history not yet complete): a lower bound. */
    fun noteHistoryFloor8144(mint: String, ms: Long) = putEarliest8144(historyFloors, mint, ms)

    /**
     * V5.0.8169 — DexscreenerApi.parsePair / MarketSweep7297 enrichment: a pair for [mint] created at [createdMs]. The
     * pump.fun bonding-curve pair of a pump mint is the create event (a direct witness, PAIR_CREATION); every other pool
     * is a lower bound of the age (POOL_FLOOR) — never read as the birth, so a graduated pool never makes a token young.
     */
    fun notePairCreated8169(mint: String, dexId: String?, createdMs: Long) {
        when (LaunchBirth8169.pairProof8169(mint, dexId.orEmpty(), createdMs, System.currentTimeMillis())) {
            LaunchBirth8169.PairProof8169.BIRTH -> {
                if (!curvePairs8169.containsKey(mint.trim())) try { MarketEvidence8346.noteBirthPairCreated8346() } catch (_: Throwable) {}   // V5.0.8346
                LaunchHour8628.birth(mint.trim(), createdMs)
                putEarliest8144(curvePairs8169, mint, createdMs)
            }
            LaunchBirth8169.PairProof8169.FLOOR -> putEarliest8144(poolFloors8169, mint, createdMs)
            LaunchBirth8169.PairProof8169.NONE -> {}
        }
    }

    /**
     * V5.0.8179 — ChainLaunchFeed8179: a confirmed transaction at [blockTimeMs] initialised [mint] (spl-token /
     * token-2022 initializeMint in the same transaction that created its pool). A direct witness of the creation; a pool
     * created for an already existing mint is never recorded here (that is a floor, [notePairCreated8169]).
     */
    fun noteChainMintInit8179(mint: String, blockTimeMs: Long) {
        if (!chainMintInits8179.containsKey(mint.trim())) try { MarketEvidence8346.noteBirthChainLaunch8346() } catch (_: Throwable) {}   // V5.0.8346
        LaunchHour8628.birth(mint.trim(), blockTimeMs)
        putEarliest8144(chainMintInits8179, mint, blockTimeMs)
    }

    internal fun chainMintInitMs8179(mint: String): Long? = chainMintInits8179[mint.trim()]

    /** V5.0.8169 — the direct create witnesses held here, each by name (LaunchBirth8169.launchBirth8169 reads them). */
    internal fun createFrameMs8169(mint: String): Long? = createFrames[mint.trim()]?.birthMs
    internal fun createFrameRead9465(mint: String): CreateFrame9465? = createFrames[mint.trim()]
    internal fun pumpRecordMs8169(mint: String): Long? = pumpRecords[mint.trim()]
    internal fun curvePairMs8169(mint: String): Long? = curvePairs8169[mint.trim()]
    internal fun oldestSignatureMs8169(mint: String): Long? = oldestSigs[mint.trim()]

    /** All existing pool producers, including Jupiter's firstPool, already write PoolCreationTime7385. A pool
     * proves the token existed then, not that its mint was created then. Keep that lower bound across handoffs. */
    internal fun poolFloorMs8417(mint: String): Long? = listOfNotNull(
        poolFloors8169[mint.trim()], PoolCreationTime7385.createdAtMs(mint.trim()),
    ).filter { plausible8144(it, System.currentTimeMillis()) }.minOrNull()

    /** Cheap lower bound for birth-walk scheduling; it never manufactures a verified creation time. */
    internal fun existenceFloorMs8417(mint: String): Long? = listOfNotNull(
        poolFloorMs8417(mint), historyFloors[mint.trim()], observedFloors8394[mint.trim()],
    ).minOrNull()

    /** CanonicalTokenBirthTime7440: the pump create event witnessed here (create frame or pump.fun coin record), or null. */
    fun pumpCreateMs8144(mint: String): Long? {
        val m = mint.trim()
        return listOfNotNull(createFrames[m]?.birthMs, pumpRecords[m]).minOrNull()
    }

    /** The witnesses this object holds for [ts] (the canonical resolver's own witnesses are read by it, not here). */
    internal fun witnessFor8144(ts: TokenState): Witness8144 {
        val m = ts.mint.trim()
        val frame9465 = createFrames[m]
        return Witness8144(
            createFrameMs = frame9465?.birthMs ?: 0L,
            createFrameChainTime9465 = frame9465?.chainTime == true,
            pumpRecordMs = pumpRecords[m] ?: 0L,
            oldestSignatureMs = oldestSigs[m] ?: 0L,
            historyFloorMs = historyFloors[m] ?: 0L,
            firstSeenMs = listOf(ts.addedToWatchlistAt, observedFloors8394[m] ?: 0L).filter { it > 0L }.minOrNull() ?: 0L,
            pairCreatedMs = curvePairs8169[m] ?: 0L,   // V5.0.8169 — a pump mint's own bonding-curve pair (direct)
            poolFloorMs = poolFloorMs8417(m) ?: 0L,     // every pool producer, always a lower bound
            chainMintInitMs = chainMintInits8179[m] ?: 0L,   // V5.0.8179 — mint initialised on chain (direct)
        )
    }

    fun readFor8144(ts: TokenState, nowMs: Long = System.currentTimeMillis()): Read8144 {
        val w = witnessFor8144(ts)
        val verified = CanonicalTokenBirthTime7440.resolve(ts.mint, nowMs)?.birthMs ?: 0L
        return read8144(w.copy(metaCreationMs = verified), nowMs)
    }

    /**
     * ProjectSniperAI / launch lanes, when the canonical birth is unresolved: the age to judge the launch window on —
     * the real age when a witness here knows the birth, the proven lower bound when it is already past [windowMs] (the
     * token is old and is handed on, not left "hydrating"), else null (unknown: defer).
     */
    fun provenAgeMs8144(ts: TokenState, windowMs: Long, nowMs: Long = System.currentTimeMillis()): Long? {
        val r = readFor8144(ts, nowMs)
        return when (window8144(r, windowMs)) {
            Window8144.IN_WINDOW -> {
                count8144("BIRTH_8144_KNOWN_${r.source}")
                try { MarketEvidence8346.noteSniperReleased8346() } catch (_: Throwable) {}   // V5.0.8346 — released by a witness, not left hydrating
                r.minAgeMs
            }
            Window8144.PAST_WINDOW -> { count8144("BIRTH_8144_PROVEN_PAST_WINDOW_${r.source}"); r.minAgeMs }
            Window8144.UNKNOWN_DEFER -> { count8144("BIRTH_8144_UNKNOWN_DEFER"); noteUnknown8169(ts); null }
        }
    }

    /** V5.0.8169 — one distinct UNKNOWN mint, keyed by its feed and pump suffix (bounded; the first sighting names it). */
    private fun noteUnknown8169(ts: TokenState) {
        val m = ts.mint.trim()
        if (m.isBlank() || unknownMints8169.containsKey(m)) return
        if (unknownMints8169.size >= CAP_8144) unknownMints8169.clear()
        unknownMints8169[m] = LaunchBirth8169.unknownKey8169(m, ts.source)
    }

    /** The proven lower bound of [ts]'s age (ms) from this object's witnesses, or null when nothing proves one. */
    fun provenMinAgeMs8144(ts: TokenState, nowMs: Long = System.currentTimeMillis()): Long? =
        readFor8144(ts, nowMs).takeIf { it.kind != Kind8144.UNKNOWN }?.minAgeMs

    fun statusLine8144(): String =
        "birth8144[frames=${createFrames.size} pumpRecords=${pumpRecords.size} oldestSig=${oldestSigs.size} floors=${historyFloors.size} " +
            "reads{${reads.entries.sortedByDescending { it.value.get() }.take(6).joinToString(",") { "${it.key.removePrefix("BIRTH_8144_")}=${it.value.get()}" }.ifBlank { "-" }}} " +
            // V5.0.8169 — the pair witnesses, the distinct birthless mints by feed, and the sniper's cheap age pre-filter.
            "curvePairs8169=${curvePairs8169.size} poolFloors8169=${poolFloors8169.size} chainMintInits8179=${chainMintInits8179.size} " +
            "unknownMints8169{${LaunchBirth8169.histogram8169(unknownMints8169.values, 5)}} ${LaunchBirth8169.sniperScopeLine8169()}] " +
            TokenBirthHydrator7441.statusLine7441() + " " + (try { MarketEvidence8346.birthLine8346() } catch (_: Throwable) { "birth8346[unavailable]" }) +   // V5.0.8346
            " " + (try { com.lifecyclebot.engine.FreshLaunchIntake8303.statusLine8303() } catch (_: Throwable) { "freshLaunch8303[unavailable]" })  // V5.0.8303
}
