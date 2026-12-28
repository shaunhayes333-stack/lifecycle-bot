package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8950 §WHAT_A_DECISION_NEEDS_IS_CONFIRMED_ON_CHAIN
 *
 * Owner, 22 Nov 23:57: "that goes for everything data related. if we need it to make a trade decision, hold, exit appraisal,
 * confirm it on chain." Before, a missing or stale input was mostly WAITED for: the cycle's next pass, a free source's
 * grace, a provider's batch. Now the input itself is read from the chain the moment a LIVE decision, hold or exit lacks it:
 *
 *   PRICE_DEPTH  the price and the depth: the pump.fun curve's reserves, or the pool's own vaults
 *                (OnChainDepth8038.needDepth8047: curve account / pool vault balances);
 *   HISTORY      the run-up, the distance from the peak, the drawdown, the 5 m / 1 h change, the buy / sell split, the stage:
 *                the coin's own swap history from its curve or pool (StageRead8950 -> HeliusSwapCandles7819, no grace);
 *   AUTHORITY    mint and freeze authority (AuthorityProofPrefetch8136: the mint account);
 *   HOLDERS      top-holder concentration over wallet owners (OnChainHolderConcentration7379: the largest token accounts);
 *   LP           the pool's LP lock (PoolLock8895: the pool's own accounts, per pool the coin names);
 *   SAFETY       the safety report around them: a current report and a cycle slot (SafetyProofPriority8310).
 *
 * Each (coin, input) is read at most once per [GAP_MS_8950]; the reads run off the caller's thread. Callers:
 * LiveEdgeGate7877 (every LIVE candidate the admission deferred on data, with the wait's own causes), EvidenceWait8948
 * (a proven coin's wait), StageRead8950 (an UNKNOWN stage), MissingMarkExitVeto6835 (an exit appraisal with no mark) and
 * SellReconciler (a held position with no price). Nothing is decided here: the same admission, door, FDG and exits read
 * what the chain answered. [statusLine8950] counts asks by use and input.
 */
object ChainConfirm8950 {
    private const val GAP_MS_8950 = 20_000L
    private const val CAP_8950 = 8_000

    enum class Input8950 { PRICE_DEPTH, HISTORY, AUTHORITY, HOLDERS, LP, SAFETY, SUPPLY, LAUNCH_FACTS }

    private val lastAsk = ConcurrentHashMap<String, Long>()   // "mint|input" -> last asked
    private val asks = ConcurrentHashMap<String, AtomicLong>()  // "use:input" -> count
    private val io = com.lifecyclebot.util.IdleThreads9728.fixed(2) { r -> Thread(r, "chain-confirm-8950").apply { isDaemon = true } }
    private data class Read9052(val ts: TokenState, val input: Input8950, val use: String, val generation: Long)
    private val readQueue9052 = EvidenceReadQueue9052<Read9052>()
    private val queued9052 = AtomicLong()
    private val promoted9052 = AtomicLong()
    private val coalesced9052 = AtomicLong()
    private val full9052 = AtomicLong()
    private val expired9052 = AtomicLong()
    private val failed9052 = AtomicLong()
    private val throttled9052 = AtomicLong()
    private val queueDelayTotal9052 = AtomicLong()
    private val queueDelayMax9052 = AtomicLong()
    private val dispatched9052 = AtomicLong()
    private val fallbackAt9052 = LinkedHashMap<String,Long>()
    // Reuse the existing two workers. One is reserved for holds/exits and
    // urgent decision proofs; the other also serves normal discovery/research.
    private val readers9052 by lazy {
        repeat(2) { worker ->
            io.execute {
                while (!Thread.currentThread().isInterrupted) {
                    val job = try { readQueue9052.take(urgentOnly = worker == 0) }
                        catch (_: InterruptedException) { Thread.currentThread().interrupt(); return@execute }
                    try { dispatch9052(job) }
                    catch (_: Exception) { failed9052.incrementAndGet() }
                    finally { readQueue9052.complete(job.key) }
                }
            }
        }
    }

    /** Pure: the chain inputs that answer the admission / door / exit names in [missing] (missing inputs and defer causes). */
    fun inputsOf8950(missing: Collection<String>): Set<Input8950> {
        val out = LinkedHashSet<Input8950>()
        for (raw in missing) {
            val named = raw.substringBefore(':').trim().uppercase()
            // Admission wraps the concrete missing proof. Decode that field before the
            // generic safety fallback: a liquidity wait needs its own price/depth read.
            val m = named.removePrefix("CRITICAL_").removePrefix("BUY_DOOR_PROOF_").removePrefix("CRITICAL_")
            when {
                m.isEmpty() || m == "FALLING_HOUR" || m == "UNNAMED" -> {}
                m == "LAUNCH_FACTS_UNSEEN" || m == "LAUNCH_FACTS_WAIT_9275" -> out += Input8950.LAUNCH_FACTS
                // V5.0.9832 — a sniper-heavy launch waiting for its snipers' exit (R281) is waiting on its own trade tape
                m == "LAUNCH_SNIPERS_WAIT_EXIT_9820" || m == "SNIPER_EXIT_9820" -> out += Input8950.HISTORY
                m in PRICE_8950 || m.startsWith("PRICE_") || m.startsWith("EXECUTABLE_PRICE_") ||
                    m.startsWith("DEPTH_") || m.startsWith("LIQ") -> out += Input8950.PRICE_DEPTH
                m in HISTORY_8950 || m.startsWith("ENTRY_WAIT_FLOW") || m.startsWith("ENTRY_WAIT_STAGE") -> out += Input8950.HISTORY
                m == "MOVE" || m == "MOVE_UNREAD" -> { out += Input8950.PRICE_DEPTH; out += Input8950.HISTORY }
                m.contains("AUTHORITY") || m.contains("FREEZE") -> out += Input8950.AUTHORITY
                m == "SUPPLY" || m.startsWith("SUPPLY_") || m == "MCAP" || m.startsWith("MCAP_UNHYDRATED") ||
                    m == "DECIMALS" || m.startsWith("DECIMALS_") -> { out += Input8950.SUPPLY; out += Input8950.PRICE_DEPTH }
                m.contains("HOLDER") -> { out += Input8950.HOLDERS; out += Input8950.SAFETY }
                m.startsWith("LP") || m.contains("LP_OWNERSHIP") || m.contains("POOL_PROOF") -> out += Input8950.LP
                m.startsWith("PROOF") || named.contains("BUY_DOOR_PROOF") || m.contains("SAFETY") || m.contains("RUGCHECK") || m.contains("CRITICAL_PROOF") ->
                    { out += Input8950.SAFETY; out += Input8950.AUTHORITY; out += Input8950.HOLDERS; out += Input8950.LP }
            }
        }
        return out
    }
    private val PRICE_8950 = setOf("PRICE", "PRICE_STALE", "EXECUTABLE_PRICE", "ECONOMICS", "COST_UNKNOWN", "LIQUIDITY", "DEPTH", "MARK", "NO_MARK")
    private val HISTORY_8950 = setOf("SHAPE", "CHG", "BP", "SWAPS", "TAPE", "TAPE8100", "CORE", "BARS", "CANDLES", "HISTORY",
        "MOVE_HISTORY_SPARSE", "STAGE", "STAGE_UNRESOLVED", "FLOW_UNOBSERVED", "VOLACCEL", "OPP", "LAUNCHTAPE")

    /** Pure: may [input] be asked for a coin last asked at [lastMs] (0 = never)? */
    internal fun due8950(lastMs: Long, nowMs: Long, gapMs: Long = GAP_MS_8950): Boolean = lastMs <= 0L || nowMs - lastMs >= gapMs

    /**
     * V5.0.8986 §A_PRICE_IS_REREAD_INSIDE_ITS_OWN_STALENESS_BAR — a LIVE price is stale after 15 s on a hot launch and 30 s
     * otherwise (PriceAge8549), and a (coin, input) could be asked once per 20 s: a hot coin priced at t was stale from
     * t+15 s and could not be read again until t+20 s, on every pass. The price/depth read of a decision-path use
     * (DECISION / LANE / EVIDENCE / EXEC) may now be asked every [PRICE_GAP_MS_8986], under the shortest bar; the vault
     * read itself is skipped while one under 5 s old exists (OnChainDepth8038.PRICE_SYNC_MAX_MS_8847). Other inputs keep 20 s.
     */
    // V5.0.9147 — owner, 1 Dec: a buy lands within 5 s of its decision (DecisionWindow9145), and Helius is a paid stream. The
    //    17:34 report read 63 % of live meme decisions on a price older than 5 s (decisionPriceAge8549 MOONSHOT 2,585 <= 5 s of
    //    6,752). A decision-path coin's price / depth is now re-read every 4 s (was 10 s); the vault read is still skipped while
    //    a reading under OnChainDepth8038.PRICE_SYNC_MAX_MS_8847 exists.
    internal const val PRICE_GAP_MS_8986 = 4_000L
    internal fun gapFor8986(input: Input8950, use: String): Long =
        if (input == Input8950.PRICE_DEPTH && use.uppercase() in RERUN_USES_8957) PRICE_GAP_MS_8986 else GAP_MS_8950

    private fun live8950(): Boolean = try { !com.lifecyclebot.engine.RuntimeModeAuthority.isPaper() } catch (_: Throwable) { false }

    /** [use] (DECISION / EVIDENCE / STAGE / HOLD / EXIT) of [ts] lacks [missing]: read each from the chain now (LIVE). */
    fun confirm8950(ts: TokenState, missing: Collection<String>, use: String, nowMs: Long = System.currentTimeMillis()) {
        if (!live8950()) return
        val mint = com.lifecyclebot.perps.DynamicAltTokenRegistry.solanaMintOf8866(ts.mint) ?: return
        val local = if (mint == ts.mint) ts else ts.copy(mint = mint)
        // V5.0.9310 — an origin/pool/age population cannot say what this unread coin will do.
        // In particular, withholding its stage/flow history prevents its own native setup from
        // ever earning a decision. Hydrate through the existing bounded, deduplicated queue;
        // its reserved holding/decision capacity and the providers' budgets still own capacity.
        val inputs = inputsOf8950(missing)
        if (inputs.isEmpty() && missing.isNotEmpty()) unmapped8957.incrementAndGet()
        if (use.uppercase() in DISCOVERY_USES_8969) discoveryInputs9310.addAndGet(inputs.size.toLong())
        for (input in inputs) ask8950(local, input, use, nowMs)
        // A fallback is armed at actual dispatch, not while a job is waiting.
    }

    /** Discovery requests use the same per-input queue as decisions, at their existing lower priority. */
    internal val DISCOVERY_USES_8969 = setOf("STAGE", "LANE")
    private val discoveryInputs9310 = AtomicLong(0L)

    // Keep the report entry point so older diagnostic readers can still locate this section.
    fun skipLine8969(): String = "discoverySkipped8969{legacyCohortVeto=off requestedInputs9310=${discoveryInputs9310.get()}" +
        " rule=each STAGE / LANE request asks for this coin's missing inputs through the bounded priority queue;" +
        " per-input freshness, duplicate suppression, provider budgets and reserved hold/exit capacity still apply; no trade authority}"

    /**
     * V5.0.8957 §ANSWERED_NOT_LOOPED — owner: "a one time chain ping to fill the data deferral gaps when required. no
     * waiting for the loop to come back." 8950 asked the chain at once but only the stage read re-ran the coin when its
     * answer landed; price/depth, supply, authority, holders, LP and safety answers sat until the scan loop came back to
     * the coin (EvidenceWait8948's own re-run fired at 0 s and 1.5 s, before the async reads it had just queued could land).
     * One ping per (coin, input) per [GAP_MS_8950] now re-runs that coin's full pipeline once the reads have had time to
     * land ([RERUN_AFTER_MS_8957]), each pass deduplicated per coin and slot. Every gate decides as before.
     */
    @Volatile var answered8957: ((mint: String, onceKey: String) -> Unit)? = null
    // V5.0.8962 — a stage read is not a decision ping: STAGE left this set (its 7,276 price/depth answers in 37 min took the
    // fast lane from the signals; FastLane8962). Its history answer still re-runs the coin through StageRead8950.direct8950.
    internal val RERUN_USES_8957 = setOf("DECISION", "LANE", "EVIDENCE", "EXEC")
    internal val RERUN_AFTER_MS_8957 = listOf(2_500L, 7_000L)
    private val reruns8957 = AtomicLong(0L)
    private val unmapped8957 = AtomicLong(0L)
    private val staleWake9053 = AtomicLong(0L)
    /** Delayed decision callbacks cannot cross a stop/start or listener replacement. */
    internal fun sameWake9053(captured: Long, current: Long, running: Boolean, listenerSame: Boolean): Boolean =
        captured == current && listenerSame && (captured == 0L || running)

    private fun wakeCurrent9053(generation: Long, callback: ((String, String) -> Unit)): Boolean =
        sameWake9053(generation, com.lifecyclebot.engine.BotRuntimeController.currentGeneration(),
            com.lifecyclebot.engine.BotRuntimeController.isLiveGeneration(generation), callback === answered8957)

    internal fun rerun8957(mint: String, nowMs: Long,
                          generation: Long = com.lifecyclebot.engine.BotRuntimeController.currentGeneration()) {
        val callback = answered8957 ?: return
        val slot = nowMs / GAP_MS_8950
        for ((i, d) in RERUN_AFTER_MS_8957.withIndex()) try {
            sched8951.schedule({
                if (!wakeCurrent9053(generation, callback)) { staleWake9053.incrementAndGet(); return@schedule }
                try { callback(mint, "$mint|8957|$slot|$generation|$i"); reruns8957.incrementAndGet() } catch (_: Throwable) {}
            }, d, java.util.concurrent.TimeUnit.MILLISECONDS)
        } catch (_: Throwable) {}
    }

    /** A held position / exit known by its mint only: its token state, then [confirm8950]. */
    fun confirmMint8950(mint: String, missing: Collection<String>, use: String, nowMs: Long = System.currentTimeMillis()) {
        val bare = com.lifecyclebot.perps.DynamicAltTokenRegistry.solanaMintOf8866(mint) ?: return
        // Ownership of a live holding must not depend on membership of the meme scanner's watchlist.
        val ts = try { com.lifecyclebot.engine.HandoffRoute8180.tokenFor8180(bare) } catch (_: Throwable) { null }
            ?: TokenState(mint = bare)
        confirm8950(ts, missing, use, nowMs)
    }

    // Pending entry assessments only. The observation's own clock must follow the ask.
    internal fun needsTimedFallback8959(inputs: Set<Input8950>) = inputs.any {
        it != Input8950.PRICE_DEPTH && it != Input8950.HISTORY
    }
    private data class DepthAsk9053(val at: Long, val generation: Long)
    private val waitingDepth8959 = java.util.LinkedHashMap<String, DepthAsk9053>()
    private val marketAnswers8959 = AtomicLong()
    internal fun armDepth8959(mint: String, at: Long,
                              generation: Long = com.lifecyclebot.engine.BotRuntimeController.currentGeneration()) = synchronized(waitingDepth8959) {
        if (waitingDepth8959.size >= CAP_8950 && !waitingDepth8959.containsKey(mint))
            waitingDepth8959.remove(waitingDepth8959.keys.first())
        waitingDepth8959[mint] = DepthAsk9053(at, generation)
    }
    private fun claimDepthReceipt9053(mint: String, observed: Long, now: Long): DepthAsk9053? = synchronized(waitingDepth8959) {
        val asked = waitingDepth8959[mint] ?: return@synchronized null
        if (asked.generation != com.lifecyclebot.engine.BotRuntimeController.currentGeneration() ||
            now - asked.at !in 0L..GAP_MS_8950) {
            waitingDepth8959.remove(mint); return@synchronized null
        }
        if (observed < asked.at || now - observed !in 0L..OnChainDepth8038.PRICE_SYNC_MAX_MS_8847) return@synchronized null
        waitingDepth8959.remove(mint)
    }
    internal fun claimDepth8959(mint: String, observed: Long, now: Long): Long? = claimDepthReceipt9053(mint, observed, now)?.at

    fun marketObserved8959(mint: String, observed: Long) {
        val asked = claimDepthReceipt9053(mint, observed, System.currentTimeMillis()) ?: return
        val callback = answered8957 ?: return
        sched8951.execute {
            if (!wakeCurrent9053(asked.generation, callback)) { staleWake9053.incrementAndGet(); return@execute }
            if (live8950() && System.currentTimeMillis() - observed in 0L..OnChainDepth8038.PRICE_SYNC_MAX_MS_8847) {
                callback(mint, "$mint|market8959|${asked.at}|${asked.generation}")
                marketAnswers8959.incrementAndGet()
            }
        }
    }

    /** A worker/budget refusal is not an answered request. Retry through the same budgets after a short backoff. */
    fun historyNotScheduled8961(mint: String, askedMs: Long) {
        synchronized(lastAsk) {
            val key = "$mint|${Input8950.HISTORY.name}"
            val at = lastAsk[key] ?: return
            if (at <= askedMs) lastAsk[key] = askedMs - GAP_MS_8950 + 5_000L
        }
    }

    private fun priority9052(ts: TokenState, use: String, nowMs: Long): Int = when (use) {
        "HOLD", "EXIT", "RUG_VERIFY" -> 0
        "DECISION", "EVIDENCE", "EXEC" -> 1
        "LANE" -> if (com.lifecyclebot.engine.market.PocketRecovery8961.pending8969(ts.mint,nowMs) ||
            com.lifecyclebot.engine.market.BuyerFlow8666.freshEvidence9049(ts.mint,nowMs)) 1 else 2
        "STAGE" -> 3
        else -> 4
    }

    private fun ask8950(ts: TokenState, input: Input8950, use: String, nowMs: Long): Boolean {
        val normalized=use.uppercase()
        val key = "${ts.mint}|${input.name}"
        // The timestamp is the last actual dispatch, NOT the enqueue time.
        // Full/expired jobs therefore cannot consume a provider's retry gap.
        val due = synchronized(lastAsk) { due8950(lastAsk[key] ?: 0L, nowMs, gapFor8986(input, normalized)) }
        if (!due) return false
        val priority=priority9052(ts,normalized,nowMs)
        val ttl=when(priority){0->10_000L;1->5_000L;2,3->8_000L;else->30_000L}
        val request=Read9052(ts,input,normalized,com.lifecyclebot.engine.BotRuntimeController.currentGeneration())
        return when(readQueue9052.offer(key,priority,System.nanoTime(),ttl,request)){
            EvidenceReadQueue9052.Result.QUEUED -> { queued9052.incrementAndGet(); readers9052; true }
            EvidenceReadQueue9052.Result.PROMOTED -> { promoted9052.incrementAndGet(); readers9052; true }
            EvidenceReadQueue9052.Result.COALESCED -> { coalesced9052.incrementAndGet(); false }
            EvidenceReadQueue9052.Result.FULL -> { full9052.incrementAndGet(); false }
        }
    }

    private fun dispatch9052(job: EvidenceReadQueue9052.Work<Read9052>) {
        val req=job.value
        val ns=System.nanoTime()
        if (job.expired(ns) || !live8950() ||
            req.generation!=com.lifecyclebot.engine.BotRuntimeController.currentGeneration()){
            expired9052.incrementAndGet();return
        }
        val now=System.currentTimeMillis()
        synchronized(lastAsk) {
            if (!due8950(lastAsk[job.key] ?: 0L,now,gapFor8986(req.input,req.use))) {
                throttled9052.incrementAndGet();return
            }
            if(lastAsk.size>=CAP_8950)lastAsk.entries.removeIf{now-it.value>GAP_MS_8950}
            lastAsk[job.key]=now
        }
        val delay=((ns-job.enqueuedNs)/1_000_000L).coerceAtLeast(0L)
        dispatched9052.incrementAndGet();queueDelayTotal9052.addAndGet(delay)
        queueDelayMax9052.getAndUpdate{maxOf(it,delay)}
        asks.computeIfAbsent("${req.use.take(12)}:${req.input.name}") { AtomicLong(0L) }.incrementAndGet()
        val ts=req.ts
        val mint=ts.mint
        val ping=req.use in RERUN_USES_8957
        when(req.input){
            Input8950.PRICE_DEPTH -> {
                if(ping)armDepth8959(mint,now,req.generation)
                OnChainDepth8038.needDepth8047(ts,now,decisionPing8959=ping)
            }
            Input8950.HISTORY -> StageRead8950.askChain8950(ts,now)
            Input8950.AUTHORITY -> AuthorityProofPrefetch8136.prefetchIfLive8136(mint)
            Input8950.HOLDERS -> OnChainHolderConcentration7379.observation8522(mint,maxAgeMs=60_000L)
            Input8950.LP -> poolsOf8950(ts).forEach{PoolLock8895.request8895(mint,it)}
            Input8950.SAFETY -> com.lifecyclebot.engine.SafetyProofPriority8310.noteDeferred8310(mint,"CHAIN_CONFIRM_8950")
            Input8950.SUPPLY -> OnChainSupplyAuthority7075.requestAsync7075(mint)
            Input8950.LAUNCH_FACTS -> TokenBirthHydrator7441.requestLaunchFacts9310(mint)
        }
        if(ping && needsTimedFallback8959(setOf(req.input))) {
            val run=synchronized(fallbackAt9052){
                val key=mint+"|"+req.generation
                if(fallbackAt9052.size>=CAP_8950)fallbackAt9052.entries.removeIf{now-it.value>GAP_MS_8950}
                val prev=fallbackAt9052[key] ?: 0L
                if(prev>0L && now-prev in 0L until GAP_MS_8950)false
                else { if(fallbackAt9052.size>=CAP_8950)fallbackAt9052.remove(fallbackAt9052.keys.first())
                    fallbackAt9052[key]=now;true }
            }
            if(run)rerun8957(mint,System.currentTimeMillis(),req.generation)
        }
    }

    private fun queueLine9052(): String {
        val (pending,active)=readQueue9052.counts()
        val n=dispatched9052.get()
        return "readQueue9052{pending=$pending active=$active queued=${queued9052.get()} promoted=${promoted9052.get()} "+
            "coalesced=${coalesced9052.get()} full=${full9052.get()} expired=${expired9052.get()} queueExpired9058=${readQueue9052.expiredWaiting9058()} throttle=${throttled9052.get()} "+
            "dispatch=$n failed=${failed9052.get()} avgQueueMs=${if(n>0L)queueDelayTotal9052.get()/n else 0L} maxQueueMs=${queueDelayMax9052.get()}}"
    }

    private fun poolsOf8950(ts: TokenState): List<String> =
        listOf(ts.lastPricePoolAddr, ts.pairAddress, ts.tokenMap.poolAddress, ts.tokenMap.pairAddress)
            .map { it.trim() }.filter { it.length in 32..44 && it != ts.mint }.distinct()

    /**
     * V5.0.8951 §AN_UNREAD_INTAKE_IS_READ_NOT_PARKED — 23:03 capture: INTAKE_LIQ_UNREAD_PROBATION_8418 1,438. A coin that
     * arrived with liquidity AND cap both unread was parked cold in probation until a later sighting or the probation
     * clock. A pump.fun coin's depth is its bonding curve: its account is read from the chain at once
     * (OnChainDepth8038.needCurve8039) and checked [PROBATION_CHECKS_MS_8951] later; once the chain shows real SOL in the
     * curve (or its graduated pool) the coin is promoted onto the watchlist (GlobalTradeRegistry.promoteFromProbation),
     * where every intake-to-FDG gate judges it on that reading. A real dust reading is still refused by those gates; a curve
     * the chain does not answer stays in probation as before. Other venues are counted (their pool is named by the pair
     * read the probation's next sighting asks for).
     */
    fun probation8951(mint: String, nowMs: Long = System.currentTimeMillis()) {
        if (mint.length !in 32..44) return
        val generation = probationIo9327.generation()
        if (!probationIo9327.active(generation)) return
        if (!probationIo9327.pumpMint(mint)) { probationOther8951.incrementAndGet(); return }
        probationAsked8951.incrementAndGet()
        val offered = probationClaims9327.offer(mint, nowMs, generation)
        // File the exact wait before asking. A full queue leaves the registry candidate and provider request intact.
        try { probationIo9327.needCurve(mint, nowMs) } catch (_: Throwable) {}
        val ask = offered?.ask ?: return
        queueProbationCheck9327(ask, last = false, answer = false)
        if (!offered.fresh) return // the original three fallback clocks are not multiplied or restarted
        for (d in PROBATION_CHECKS_MS_8951) try {
            probationIo9327.schedule(Runnable { runProbationCheck9327(ask, d == PROBATION_CHECKS_MS_8951.last()) }, d)
        } catch (_: Throwable) {}
    }

    private fun currentProbation9327(ask: CurveAnswerClaims9327.Ask): Boolean =
        probationClaims9327.current(ask) && probationIo9327.active(ask.generation)

    private fun runProbationCheck9327(ask: CurveAnswerClaims9327.Ask, last: Boolean) {
        val claim = probationClaims9327.claimCheck(ask) ?: return
        if (!claim.start()) return
        try { probationCheck8951(ask, last) } finally { probationClaims9327.releaseCheck(claim) }
    }

    private fun queueProbationCheck9327(ask: CurveAnswerClaims9327.Ask, last: Boolean, answer: Boolean) {
        val claim = probationClaims9327.claimCheck(ask) ?: return
        try {
            probationIo9327.execute(Runnable {
                if (claim.start()) try {
                    if (answer) onAnswer9326.incrementAndGet()
                    probationCheck8951(ask, last)
                } finally { probationClaims9327.releaseCheck(claim) }
            })
        } catch (_: Throwable) {
            if (claim.cancelQueued()) probationClaims9327.releaseCheck(claim)
        }
    }

    private fun probationCheck8951(ask: CurveAnswerClaims9327.Ask, last9326: Boolean = false) {
        if (!currentProbation9327(ask)) { probationClaims9327.expire(ask); return }
        val mint = ask.mint
        val sol = try { probationIo9327.liquidity(mint) } catch (_: Throwable) { 0.0 }
        if (!currentProbation9327(ask)) return
        if (!promotes8951(sol)) { if (last9326) probationClaims9327.expire(ask); return }
        if (!probationClaims9327.isPromoted(ask)) {
            val added = try { probationIo9327.promote(mint) } catch (_: Throwable) { false }
            // Once promoted, retries must not depend on removing the same probation row a second time.
            val onWatchlist = added || try { probationIo9327.watched(mint) } catch (_: Throwable) { false }
            if (!onWatchlist || !currentProbation9327(ask) || !probationClaims9327.markPromoted(ask)) return
            if (added) {
                probationPromoted8951.incrementAndGet()
                waitHist9326.incrementAndGet(waitBucket9326(probationIo9327.nowMs() - ask.atMs))
            }
        }
        val cb = promoted9326 ?: return
        val dispatch = probationClaims9327.dispatch(ask) ?: return
        try { cb(dispatch) } catch (_: Throwable) { dispatch.finish(false) }
    }

    // ── V5.0.9326 §A_PARKED_COIN_IS_DECIDED_WHEN_ITS_CURVE_ANSWERS ─────────────────────────────────────────────────────
    // 8 Dec 02:31 report (5.0.9325, LIVE, 3.7 min): heard 527 coins, INTAKE_LIQ_UNREAD_PROBATION_8418 243, curveAsked 218,
    // promoted 155; first decision p50 103 s, 4 % inside 5 s; the heard nudge fired 265 times and 22 reached a pass. A coin
    // heard before its liquidity is read parks in probation and asks its curve (8951). The answer was then looked at on a
    // clock (3 s, 10 s, 30 s after the ask) and a promoted coin was only put on the registry watchlist: no TokenState, no
    // pass, until the next scan loop found it. Owner rule: reassess as soon as the verified answer lands, no added timers.
    // Now the curve observation itself (CurveReserves7951 account read or frame) promotes the waiting coin and hands it to
    // BotService, which runs the protected intake and the fast lane at once. Every gate stands; the three clock checks stay
    // as the fallback for an answer that arrived before the ask was filed. Nothing is decided here.
    internal const val PENDING_CAP_9326 = 4_000
    internal const val WAKE_GAP_MS_9326 = 60_000L
    internal interface ProbationIo9327 {
        fun generation(): Long
        fun active(generation: Long): Boolean
        fun pumpMint(mint: String): Boolean
        fun needCurve(mint: String, nowMs: Long)
        fun liquidity(mint: String): Double
        fun promote(mint: String): Boolean
        fun watched(mint: String): Boolean
        fun execute(task: Runnable)
        fun schedule(task: Runnable, delayMs: Long)
        fun nowMs(): Long
    }
    @Volatile internal var probationIo9327: ProbationIo9327 = object : ProbationIo9327 {
        override fun generation() = com.lifecyclebot.engine.BotRuntimeController.currentGeneration()
        override fun active(generation: Long) = live8950() && com.lifecyclebot.engine.BotRuntimeController.isLiveGeneration(generation)
        override fun pumpMint(mint: String) = com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint)
        override fun needCurve(mint: String, nowMs: Long) = OnChainDepth8038.needCurve8039(mint, nowMs)
        override fun liquidity(mint: String) = CurveReserves7951.liquiditySol7951(mint)
        override fun promote(mint: String) = com.lifecyclebot.engine.GlobalTradeRegistry.promoteFromProbation(mint, "CHAIN_CURVE_READ_8951").added
        override fun watched(mint: String) = com.lifecyclebot.engine.GlobalTradeRegistry.getEntry(mint) != null
        override fun execute(task: Runnable) { sched8951.execute(task) }
        override fun schedule(task: Runnable, delayMs: Long) { sched8951.schedule(task, delayMs, java.util.concurrent.TimeUnit.MILLISECONDS) }
        override fun nowMs() = System.currentTimeMillis()
    }
    private val probationClaims9327 = CurveAnswerClaims9327(PENDING_CAP_9326, WAKE_GAP_MS_9326, 30_000L) { probationIo9327.nowMs() }
    private val onAnswer9326 = AtomicLong(0L)
    private val WAIT_EDGES_MS_9326 = longArrayOf(500L, 1_000L, 3_000L, 10_000L, 30_000L)
    private val waitHist9326 = java.util.concurrent.atomic.AtomicLongArray(WAIT_EDGES_MS_9326.size + 1)
    @Volatile internal var promoted9326: ((CurveAnswerClaims9327.Dispatch) -> Unit)? = null

    /** Pure: the bucket of an ask-to-promotion wait. */
    internal fun waitBucket9326(ms: Long): Int = WAIT_EDGES_MS_9326.indexOfFirst { ms < it }.let { if (it < 0) WAIT_EDGES_MS_9326.size else it }

    /** Pure: may this coin's pipeline be woken now, given when it was last woken? */
    internal fun wakeDue9326(lastWokenMs: Long?, nowMs: Long): Boolean = lastWokenMs == null || nowMs - lastWokenMs >= WAKE_GAP_MS_9326

    /** CurveReserves7951: a curve observation was stored for [mint]. One map read for a coin nobody is waiting on. */
    fun curveObserved9326(mint: String) {
        val ask = probationClaims9327.get(mint) ?: return
        queueProbationCheck9327(ask, last = false, answer = true)
    }

    internal fun probationLine9326(): String {
        val (pending, wakes, full) = probationClaims9327.counts()
        return " onAnswer9326{pending=$pending checks=${onAnswer9326.get()} wakes=$wakes full=$full askToPromote{" +
            WAIT_EDGES_MS_9326.indices.joinToString(" ") { "<${WAIT_EDGES_MS_9326[it]}ms=${waitHist9326.get(it)}" } +
            " >=${WAIT_EDGES_MS_9326.last()}ms=${waitHist9326.get(WAIT_EDGES_MS_9326.size)}}} intakeParked9333=${probationClaims9327.parkedByIntake()}"
    }

    internal fun resetForTest9326() {
        probationClaims9327.clear(); onAnswer9326.set(0L)
        for (i in 0 until waitHist9326.length()) waitHist9326.set(i, 0L)
    }
    internal fun pendingForTest9326(mint: String, atMs: Long) {
        probationClaims9327.offer(mint, atMs, probationIo9327.generation())
    }
    internal fun isPendingForTest9326(mint: String): Boolean = probationClaims9327.get(mint) != null

    /** Pure: [liquiditySol] read from the chain promotes a probation coin when it is a real reading. */
    internal fun promotes8951(liquiditySol: Double): Boolean = liquiditySol.isFinite() && liquiditySol > 0.0

    private val PROBATION_CHECKS_MS_8951 = listOf(3_000L, 10_000L, 30_000L)
    private val sched8951 = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "chain-probation-8951").apply { isDaemon = true } }
    private val probationAsked8951 = AtomicLong(0L)
    private val probationPromoted8951 = AtomicLong(0L)
    private val probationOther8951 = AtomicLong(0L)

    /** Brief: asks by use and input. */
    fun statusLine8950(): String =
        "chainConfirm8950[" + asks.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } +
            " marketAnswers8959=${marketAnswers8959.get()} staleWake9053=${staleWake9053.get()} reruns8957=${reruns8957.get()} unmapped8957=${unmapped8957.get()} probation8951{curveAsked=${probationAsked8951.get()} promoted=${probationPromoted8951.get()} otherVenue=${probationOther8951.get()}}" + probationLine9326() +
            " " + queueLine9052() + " rule=a LIVE decision, hold or exit missing an input reads it from the chain now (price/depth: curve or pool vaults; supply: the mint; " +
            "history/stage: the coin's swap history; authority; holders; LP lock; safety report), each (coin, input) at most every " +
            "${GAP_MS_8950 / 1000}s, and the coin's pipeline re-runs when the answers land (2.5 s, 7 s); nothing decided here]"
}
