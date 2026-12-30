package com.lifecyclebot.engine.truth

/**
 * V5.0.9526 §THE_MANDATE_MINUS_THE_RUN_IS_A_LEARNED_VERDICT — owner, 14 Dec 22:29: "youve made it read, scan, judge and score
 * and trade on aggregate data"; 23:12: "any locked rules that no longer make sense modify"; 13 Dec 00:33 (9461): "everything is
 * meant to be built from a first trade mindset and then self improve from there. we seem to be locking in behaviour instead of
 * it staying fluid."
 *
 * The fault this ends (22:01 report, build 9511, the runner rows coin by coin). The entry test compares the coin's expected
 * move with its round-trip cost. When the move is priced on the lane's fixed mandate (basis MANDATE: one number per lane,
 * the same for every coin in it), StrategyMove8153.remaining8529 subtracts the coin's own run from its low and keeps what is
 * "left": a coin that has run as far as the lane's number and sits at its high is given 0 %, and 0 % never clears a cost. A
 * forming runner is exactly that coin. 27 of the 141 named 4x runners were scored at exactly 0.0 % this way. On 10 of them
 * the row shows no safety, structure or creator refusal beside it: JEMO +909 %, EED2GB +795 %, 29U4x7 +734 %, HhRJEB +626 %,
 * 9Rnuds +613 %, the coin printed as a diamond +428 %, GyUL6h +428 %, AUGMENTE +322 %, 2q7Wap +322 %, 645w4D +312 %. The other
 * 17 (XRPUP +2124 %, WANGCAI +478 %, NASA +471 % ...) also carry one of those refusals, which this build leaves in force.
 * The subtraction assumes every coin in a lane moves the lane's number in total and no further. That is a verdict about
 * buying a coin that already ran, the same family as MEME_BUYS_THE_HIGH_8582 and CHASING_SPIKE_8065, which 9461 made learned
 * doors; this one stayed bound on every coin because it sits inside the cost arithmetic (EXECUTION_ECONOMICS_8136).
 *
 * From 5.0.9529 the pre-cut figure is a shadow projection only. A negative test with no proof cannot
 * give the original lane target economic authority. Track subsequent outcomes including missed runners.
 *
 * Each coin the cut refused is kept on its own row in the decision-census shape (PerCoinBind9520.census9526: full mint, the
 * decision time, verdict, door, the coin's price, liquidity, market cap, pool and venue), then its run from its low, room to
 * its high, the lane mandate, what the cut left and its cost. Counts of rows only; no average is taken over the rows.
 */
object SpentMove9526 {
    const val DOOR_9526 = "MANDATE_MOVE_SPENT_9526"
    private const val RULE_9526 = "remaining move priced at cost. Full mandate comparison is shadow only"

    /** The existing proof result, with its absence reason retained. No state here grants an admission or an order. */
    enum class Proof9527(val binds: Boolean) {
        NOT_RECORD_DOOR(true), NO_APP(true), LANE_NOT_GRADED(true), CERTIFIED(true),
        MISSING_CONTEXT(false), LIVE_UNGRADED(false),
    }

    data class Episode9527(val mint: String, val lane: String, val mode: String, val candidateVersion: Long,
                           val candidateAtMs: Long, val runtimeGeneration: Long)

    @PublishedApi internal val episodeContext9527 = ThreadLocal<Episode9527>()

    /** Only the synchronous admission builder supplies this identity. Nested scopes restore it even on failure. */
    internal inline fun <T> withEpisode9527(mint: String, lane: String, mode: String, candidateVersion: Long,
                                            candidateAtMs: Long, runtimeGeneration: Long, block: () -> T): T {
        val previous = episodeContext9527.get()
        episodeContext9527.set(Episode9527(mint, lane, mode, candidateVersion, candidateAtMs, runtimeGeneration))
        return try { block() } finally {
            if (previous == null) episodeContext9527.remove() else episodeContext9527.set(previous)
        }
    }

    /**
     * Pure. Is the lane-mandate cut the thing refusing this entry? The read is priced on the lane's fixed mandate, the cut
     * lowered the number ([leftPct] under [uncutPct]), the number before the cut clears the coin's cost and the cut one does not.
     */
    fun cutDecides9526(basis: String, uncutPct: Double, leftPct: Double, uncutClears: Boolean, leftClears: Boolean): Boolean =
        basis == "MANDATE" && uncutPct.isFinite() && leftPct.isFinite() && leftPct < uncutPct && uncutClears && !leftClears

    data class Row9526(
        val mint: String, val symbol: String, val lane: String, val runFromLowPct: Double, val roomToHighPct: Double,
        val mandatePct: Double, val leftPct: Double, val costPct: Double, val bound: Boolean, val atMs: Long,
        val facts: PerCoinBind9520.Facts9526 = PerCoinBind9520.Facts9526(),
        val setup9527: String? = null, val proof9527: Proof9527? = null, val margin9527: Double = Double.NaN,
        val episode9527: Episode9527? = null, val watchlistMs9527: Long = 0L, val lastExitMs9527: Long = 0L,
        val shadowGross9529: Double = Double.NaN,
    )

    /** First observed cost decision and its latest reread; neither receipt is a ticket, fill or profitable forecast. */
    data class Receipt9527(val first: Row9526, val latest: Row9526, val reads: Long)
    private data class ReceiptKey9527(val mint: String, val lane: String, val setup: String?, val mode: String?,
                                      val candidateVersion: Long, val runtimeGeneration: Long,
                                      val watchlistMs: Long, val lastExitMs: Long, val bound: Boolean)
    private class Retained9527(val first: Row9526) {
        var latest = first
        var reads = 1L
    }

    internal const val MAX_ROWS_9526 = 240
    internal const val MAX_PRINT_9526 = 60
    internal const val MAX_RECEIPTS_9527 = 240
    internal const val MAX_PRINT_RECEIPTS_9527 = 60
    private val rows = LinkedHashMap<String, Row9526>()
    private val receipts9527 = LinkedHashMap<ReceiptKey9527, Retained9527>()
    private var evictedReceipts9527 = 0L

    /**
     * The legacy view remains latest per coin/lane. Separately retain the first decision per exact admission/setup/verdict,
     * so a later price read cannot rewrite its clock or facts. Unjoined reads explicitly retain only watchlist/exit context.
     * Both books are bounded; retention does not manufacture a fill join or survive a process restart.
     */
    fun note9526(mint: String, symbol: String, lane: String, runFromLowPct: Double, roomToHighPct: Double, mandatePct: Double,
                 leftPct: Double, costPct: Double, bound: Boolean, atMs: Long,
                 facts: PerCoinBind9520.Facts9526 = PerCoinBind9520.Facts9526(),
                 setup9527: String? = null, proof9527: Proof9527? = null, margin9527: Double = Double.NaN,
                 watchlistMs9527: Long = 0L, lastExitMs9527: Long = 0L, shadowGross9529: Double = Double.NaN) {
        if (mint.isBlank()) return
        val key = "$lane|$mint"
        val episode = episodeContext9527.get()?.takeIf {
            it.mint == mint && it.lane == lane && it.candidateVersion > 0L && (it.mode == "LIVE" || it.mode == "PAPER")
        }
        val row = Row9526(mint, symbol.take(16), lane, runFromLowPct, roomToHighPct, mandatePct, leftPct, costPct, bound,
            atMs, facts, setup9527?.takeIf { it.isNotBlank() }, proof9527, margin9527, episode, watchlistMs9527, lastExitMs9527, shadowGross9529)
        val receiptKey = ReceiptKey9527(mint, lane, row.setup9527, episode?.mode, episode?.candidateVersion ?: 0L,
            episode?.runtimeGeneration ?: -1L, if (episode == null) watchlistMs9527 else 0L,
            if (episode == null) lastExitMs9527 else 0L, bound)
        synchronized(rows) {
            rows.remove(key)
            rows[key] = row
            while (rows.size > MAX_ROWS_9526) {
                val oldest = rows.entries.iterator().next()
                rows.remove(oldest.key)
            }
            val retained = receipts9527[receiptKey]
            if (retained == null) {
                receipts9527[receiptKey] = Retained9527(row)
                if (receipts9527.size > MAX_RECEIPTS_9527) {
                    val oldest = receipts9527.entries.iterator()
                    oldest.next()
                    oldest.remove()
                    evictedReceipts9527++
                }
            } else {
                retained.latest = row
                if (retained.reads < Long.MAX_VALUE) retained.reads++
            }
        }
    }

    // Lookup only on admission. The row is immutable and follows the proof through a re-seal.
    // Never pick the last price for a mint when the exact candidate cannot be found.
    internal fun freeze9529(mode: String, mint: String, lane: String, version: Long, setup: String?,
                            atMs: Long, generation: Long): Row9526? {
        if (mode != "LIVE" || mint.isBlank() || lane.isBlank() || version <= 0L ||
            setup.isNullOrBlank() || atMs <= 0L || generation <= 0L) return null
        val key = ReceiptKey9527(mint, lane, setup, mode, version, generation, 0L, 0L, true)
        return synchronized(rows) {
            val pair = receipts9527[key] ?: return@synchronized null
            val a = pair.first.takeIf { it.episode9527?.candidateAtMs == atMs }
            val b = pair.latest.takeIf { it.episode9527?.candidateAtMs == atMs }
            // Same clock with contradictory economic facts is ambiguous.
            if (a != null && b != null && (a.leftPct != b.leftPct || a.costPct != b.costPct ||
                    a.mandatePct != b.mandatePct || a.facts != b.facts)) null else a ?: b
        }
    }

    internal data class Landed9529(val pid: String, val mint: String, val lane: String, val version: Long,
        val generation: Long, val at: Long, val setup: String?, val gross: Double, val cost: Double,
        val decisionBasis: String, val read: Row9526?)
    private val landed9529 = LinkedHashMap<String, Landed9529>()
    private var evicted9529 = 0L

    internal fun record9529(item: Landed9529): Boolean {
        if (item.pid.isBlank() || item.mint.isBlank() || item.lane.isBlank() || item.version <= 0 ||
            item.at <= 0 || item.generation <= 0) return false
        item.read?.let { r ->
            val e = r.episode9527 ?: return false
            if (e.mode != "LIVE" || e.mint != item.mint || e.lane != item.lane ||
                e.candidateVersion != item.version || e.candidateAtMs != item.at ||
                e.runtimeGeneration != item.generation || r.setup9527 != item.setup) return false
        }
        return synchronized(landed9529) {
            if (item.pid in landed9529) return@synchronized false
            if (landed9529.size >= 32) {
                landed9529.remove(landed9529.keys.first())
                evicted9529++
            }
            landed9529[item.pid] = item
            true
        }
    }

    /** Export only. The sealed gross can differ from the move input when another proven setup supplied it. */
    internal fun landedLine9529(): String {
        val (snapshot, evicted) = synchronized(landed9529) { landed9529.values.toList() to evicted9529 }
        val body = snapshot.joinToString(" · ") { lot ->
            val r = lot.read
            "pid=${word9527(lot.pid)} mint=${lot.mint} lane=${lot.lane} v=${lot.version} gen=${lot.generation}" +
                " admissionMs=${lot.at} setup=${word9527(lot.setup)} sealedGross=${lot.gross} cost=${lot.cost}" +
                " basis=${word9527(lot.decisionBasis)}" +
                if (r == null) " spentInput=UNKNOWN" else
                    " spentInput=EXACT observedMs=${r.atMs} left=${r.leftPct} mandate=${r.mandatePct}" +
                    " run=${r.runFromLowPct} room=${r.roomToHighPct} margin=${r.margin9527} inputCost=${r.costPct}" +
                    " shadowGross=${r.shadowGross9529} proof=${r.proof9527} px=${r.facts.priceUsd} pool=${word9527(r.facts.pool)}"
        }
        return "landedMove9529[processOnly=true rows=${snapshot.size}/32 evicted=$evicted lots{$body}]"
    }

    fun rows9526(): List<Row9526> = synchronized(rows) { rows.values.toList() }

    /** V5.0.9897 — the cut refused this decision only when its proof binds; a row with no proof recorded keeps its own verdict. */
    internal fun refused9897(r: Row9526): Boolean = r.bound && r.proof9527?.binds != false

    internal fun receipts9527(): List<Receipt9527> = synchronized(rows) {
        receipts9527.values.map { Receipt9527(it.first, it.latest, it.reads) }
    }

    internal fun reset9526() { synchronized(rows) {
        rows.clear(); receipts9527.clear(); evictedReceipts9527 = 0L
    }; synchronized(landed9529) { landed9529.clear(); evicted9529 = 0L }; episodeContext9527.remove() }

    private fun pct(v: Double) = if (v.isFinite()) "%+.1f".format(java.util.Locale.US, v) else "-"
    private fun word9527(value: String?) = value?.takeIf { it.isNotBlank() }?.map {
        if (it.isWhitespace() || it in "{}[]|=") '_' else it
    }?.joinToString("") ?: "-"

    /** Formatting is export-only. Joined decisions print before unjoined observations; omitted/evicted counts stay visible. */
    private fun receiptLine9527(): String {
        val snapshot = synchronized(rows) {
            receipts9527.values.map { Receipt9527(it.first, it.latest, it.reads) } to evictedReceipts9527
        }
        val all = snapshot.first
        val newest = all.asReversed()
        val shown = (newest.filter { it.first.episode9527 != null } + newest.filter { it.first.episode9527 == null })
            .take(MAX_PRINT_RECEIPTS_9527)
        val text = shown.joinToString(" · ") { receipt ->
            val r = receipt.first
            val e = r.episode9527
            PerCoinBind9520.census9526(r.mint, r.symbol, r.lane, r.atMs, r.bound, DOOR_9526, r.facts, shadow = r.bound && !refused9897(r)) +
                " setup=${word9527(r.setup9527)} proof=${r.proof9527?.name ?: "UNKNOWN"}" +
                " mode=${e?.mode ?: "UNKNOWN"} candidateVersion=${e?.candidateVersion ?: "UNKNOWN"}" +
                " runtimeGeneration=${e?.runtimeGeneration ?: "UNKNOWN"} candidateAtMs=${e?.candidateAtMs ?: "UNKNOWN"}" +
                " join=${if (e == null) "UNJOINED" else "ADMISSION_INPUT"} watchlistMs=${r.watchlistMs9527} lastExitMs=${r.lastExitMs9527}" +
                " run=${pct(r.runFromLowPct)}% room=${pct(r.roomToHighPct)}% mandate=${pct(r.mandatePct)}%" +
                " left=${pct(r.leftPct)}% cost=${pct(r.costPct)}% margin=${pct(r.margin9527)}" +
                " selected=${pct(r.leftPct)}% selectedBasis=CUT_COMPARISON shadowGross=${pct(r.shadowGross9529)}%" +
                " lastReadMs=${receipt.latest.atMs} reads=${receipt.reads}"
        }.ifBlank { "none yet" }
        return "retainedMove9527[rows=${all.size}/$MAX_RECEIPTS_9527 printed=${shown.size}" +
            " omitted=${all.size - shown.size} evicted=${snapshot.second} persistence=PROCESS_ONLY verdictScope=CUT_COMPARISON firstDecisions{$text}]"
    }

    /** Count distinct mints and lane rows from one bounded snapshot. One mint can have both verdicts. */
    fun line9526(): String {
        val all = rows9526()
        val advisoryMints = HashSet<String>()
        val boundMints = HashSet<String>()
        for (row in all) {
            if (refused9897(row)) boundMints.add(row.mint) else advisoryMints.add(row.mint)
        }
        val shared = advisoryMints.count { it in boundMints }
        val unique = advisoryMints.size + boundMints.size - shared
        val shown = all.takeLast(MAX_PRINT_9526).asReversed()
        val coins = if (shown.isEmpty()) "none yet" else shown.joinToString(" · ") { r ->
            PerCoinBind9520.census9526(r.mint, r.symbol, r.lane, r.atMs, r.bound, DOOR_9526, r.facts, shadow = r.bound && !refused9897(r)) +
                " run=${pct(r.runFromLowPct)}% room=${pct(r.roomToHighPct)}% mandate=${pct(r.mandatePct)}% " +
                "left=${pct(r.leftPct)}% cost=${pct(r.costPct)}%"
        }
        return "spentMove9526[advisoryCoins=${advisoryMints.size} boundCoins=${boundMints.size} rows=${all.size}/$MAX_ROWS_9526 " +
            "printed=${shown.size} door=$DOOR_9526 verdictScope=CUT_COMPARISON " +
            "rowUnit=LANE_MINT distinctCoins=$unique bothVerdicts=$shared rule=$RULE_9526 coins{$coins}] " + receiptLine9527() + " " + landedLine9529()
    }
}
