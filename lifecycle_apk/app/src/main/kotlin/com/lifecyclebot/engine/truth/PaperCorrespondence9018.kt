package com.lifecyclebot.engine.truth

import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9018 §PAPER_TEACHES_LIVE_ONLY_WHERE_LIVE_WOULD_HAVE_TRADED — owner, 25 Nov 21:10: "take whats actually valuable only
 * from the paper trading that directly corresponds to the live trading. ensure what is learnt from paper doesn't distort live
 * in a negative way. paper ignores many live rules but delivers alot of very useful data patterns hold lengths etc etc also
 * should be helping find pockets for the meme and crypto traders".
 *
 * Measured (TUNING §8618, the paper meme book beside LIVE, 4,447 closes filed by what LIVE decided on the same coin):
 *   live admitted the coin too      n=119    mean -7.1 %   -0.84 SOL   runners(>=+100 %) 0
 *   live refused the coin           n=4,267  mean -4.6 %  -19.83 SOL   runners 34
 *   live never judged it            n=61     mean +21.5 %  +1.31 SOL   runners 1
 * 97 % of what paper traded were coins live would not buy, and every paper runner but one was among them. A record of the
 * whole paper book therefore describes trades live never takes. Two things it does hold: which live door stood in front of
 * the runners (EXPRESS behind EXECUTION_ECONOMICS n274 +16.6 %, 4 runners; SHITCOIN and CORE behind DATA_INCOMPLETE_DEFER
 * n295 +4.0 % / n66 +7.5 %, 7 runners), and how long winners and losers are held.
 * That record stopped on 20 Nov: the paper meme book is off while LIVE runs (8872), and in PAPER mode no live verdict
 * exists, so a PAPER-mode trade carried no word on whether live would have taken it.
 *
 * What this does:
 *  1. In PAPER mode, every candidate the paper decision ADMITS is also decided the LIVE way (the same candidate rebuilt
 *     with live's inputs, CandidateAdmission8136.decide8136 with its record doors): WOULD_ADMIT, or WOULD_REFUSE:<door>.
 *     It is a what-if of the admission's core decision — the lane-authority, mirror and discipline layers that sit on
 *     top of it in LIVE are not replayed — and it is stamped on the exact candidate version until its paper position closes.
 *  2. Each terminal PAPER close is filed by that stamp, per lane, with its coin's age band and its setup: closes, mean,
 *     standard error, wins, runners, the two alternating-day halves, and how long winners and losers were held.
 *  3. THE CORRESPONDING RECORD of a lane is its WOULD_ADMIT closes only ([proof9018]). That is the paper record a live
 *     decision may read.
 *  4. One existing paper-to-live authority is narrowed with it: the MOONSHOT mirror (8757) overrides a learned live door
 *     on the paper book's say-so. It no longer overrides a door whose OWN paper record — paper trades on coins that same
 *     door refuses — proves they lose ([doorProvenLosing9018]: 30+ closes, mean + 2 SE < 0). It never widens the mirror.
 *  5. Pockets are reported, not acted on: a door, age band or setup whose paper closes are proven positive (30+ closes,
 *     mean - 2 SE > 0, both day halves positive) is listed as a hypothesis. A lane pocket is still served to live only by
 *     its own proof on the research rows (LanePocket8934); paper names where to look.
 * Nothing here refuses a live candidate, sizes or sells. Status: `paperCorrespondence9018[...]` in the brief.
 */
object PaperCorrespondence9018 {
    internal const val MIN_N_9018 = 30
    internal const val MIN_HALF_N_9018 = 10
    const val WOULD_ADMIT_9018 = "WOULD_ADMIT"
    const val REFUSE_PREFIX_9018 = "WOULD_REFUSE:"
    const val UNREAD_9018 = "LIVE_UNREAD"
    private const val MAX_STAMPS = 3_000
    private const val MAX_CELLS = 900
    // Candidate identities are a bounded hot record, not a FIFO that stops for 48 hours.
    // Keep a full ticket-ceiling interval even for unbound candidates. Active lots and
    // retained execution intents have no age-based eviction (including older open lots).
    private const val STAMP_GRACE_MS_9863 = AdaptiveTicketTtl6626.TTL_CEILING_MS_6626
    private const val STAMP_RECLAIM_BATCH_9863 = 256
    private const val FILE = "paper_correspondence_9018.json"
    internal const val CONSUMER_9864 = "PaperCorrespondence9018"
    private const val SEAL_RETRY_MS_9864 = 10 * 60_000L
    internal const val BASIS_9320 = "EXACT_CANDIDATE_POSITION_9320"

    private data class Stamp(val verdict: String, val ageBand: String, val setup: String, val atMs: Long,
                             val version: Long, val ambiguous: Boolean = false)

    internal class Cell {
        var n = 0; var wins = 0; var runners = 0; var sum = 0.0; var sumSq = 0.0
        var evenN = 0; var evenSum = 0.0; var oddN = 0; var oddSum = 0.0
        var holdWinMs = 0L; var holdLossMs = 0L
    }

    data class Proof9018(val n: Int, val mean: Double, val se: Double, val winRate: Double, val runners: Int,
                         val evenN: Int, val evenMean: Double, val oddN: Int, val oddMean: Double,
                         val holdWinMin: Double, val holdLossMin: Double)

    private val stamps = ConcurrentHashMap<String, Stamp>()
    private val cells = ConcurrentHashMap<String, Cell>()
    // Older aggregates cannot recover which overwritten latest-mint stamp was consumed. Keep their payload intact,
    // separately from prospective exact-position evidence; it remains diagnostic, never a newly certified door proof.
    private var legacy9018: JSONObject? = null
    private val closedPositions9320 = LinkedHashMap<String, Long>()
    private val stamped = AtomicLong(); private val filed = AtomicLong(); private val doorHeld = AtomicLong()
    private val missingSeal9320 = AtomicLong()
    private val reclaimed9863 = AtomicLong()
    private val capacityHeld9863 = AtomicLong()
    @Volatile private var restored = false
    @Volatile private var savedAtMs = 0L
    // Both are persisted with the aggregate: installation boundary prevents historical replay
    // of rows the former one-shot learner may already have folded; retired IDs remain excluded
    // by the timestamp watermark even if their separate bus ACK had not reached storage.
    @Volatile private var retryCutover9864 = 0L
    @Volatile private var retiredBefore9864 = 0L
    private var lastCutoverAttempt9864 = 0L

    // ── pure rules ──

    /** Pure: a live refusal reason as its door ("CANDIDATE_ADMISSION_8136_X:detail" -> "X"). */
    fun door9018(reason: String?): String =
        reason.orEmpty().trim().removePrefix("CANDIDATE_ADMISSION_8136_").substringBefore(':').take(48).ifBlank { "?" }

    /** Pure: the stamp of a live what-if. */
    fun verdictKey9018(liveAdmitted: Boolean, liveReason: String?): String =
        if (liveAdmitted) WOULD_ADMIT_9018 else REFUSE_PREFIX_9018 + door9018(liveReason)

    /** Pure: ADMIT / REFUSE / UNREAD. */
    fun class9018(verdict: String): String = when {
        verdict == WOULD_ADMIT_9018 -> "ADMIT"
        verdict.startsWith(REFUSE_PREFIX_9018) -> "REFUSE"
        else -> "UNREAD"
    }

    internal fun proofOf9018(c: Cell): Proof9018 = synchronized(c) {
        val n = c.n
        val mean = if (n > 0) c.sum / n else Double.NaN
        val variance = if (n > 1) ((c.sumSq - n * mean * mean) / (n - 1)).coerceAtLeast(0.0) else Double.NaN
        val losses = n - c.wins
        Proof9018(n, mean, if (n > 1) kotlin.math.sqrt(variance / n) else Double.NaN, if (n > 0) c.wins.toDouble() / n else Double.NaN, c.runners,
            c.evenN, if (c.evenN > 0) c.evenSum / c.evenN else Double.NaN, c.oddN, if (c.oddN > 0) c.oddSum / c.oddN else Double.NaN,
            if (c.wins > 0) c.holdWinMs / 60_000.0 / c.wins else Double.NaN, if (losses > 0) c.holdLossMs / 60_000.0 / losses else Double.NaN)
    }

    /** Pure: enough closes, the mean above zero by two standard errors, and positive on both alternating-day halves. */
    fun provenPositive9018(p: Proof9018): Boolean =
        p.n >= MIN_N_9018 && p.se.isFinite() && p.mean - 2.0 * p.se > 0.0 &&
            p.evenN >= MIN_HALF_N_9018 && p.oddN >= MIN_HALF_N_9018 && p.evenMean > 0.0 && p.oddMean > 0.0

    /** Pure: enough closes and the mean below zero by two standard errors. */
    fun provenLosing9018(p: Proof9018): Boolean = p.n >= MIN_N_9018 && p.se.isFinite() && p.mean + 2.0 * p.se < 0.0

    // ── the record ──

    private fun lane9320(lane: String) = CanonicalLaneIdentity6506.canonical(lane).trim().uppercase()
    private fun stampKey(lane: String, mint: String, version: Long) = lane9320(lane) + "|" + mint + "|" + version
    private fun setup9320(setup: String?) = setup.orEmpty().replace("|", "/").take(40)

    /**
     * CandidateAdmission8136.assess8136 (PAPER mode, the paper decision admitted [mint] in [lane]): what the LIVE decision
     * said of the same candidate, the coin's age and the setup the paper decision chose.
     */
    @Synchronized fun noteAdmission9018(mint: String, lane: String, liveAdmitted: Boolean, liveReason: String?, ageMin: Double, setup: String?, nowMs: Long,
                                       candidateVersion9320: Long = 0L) {
        if (mint.isBlank() || lane.isBlank() || candidateVersion9320 <= 0L || nowMs <= 0L) return
        if (!restore()) return
        val key = stampKey(lane, mint, candidateVersion9320)
        if (!stamps.containsKey(key) && stamps.size >= MAX_STAMPS) {
            // If the canonical inventory has not been loaded, do not assume an empty book.
            val protected = protectedMints9863()
            if (protected != null) reclaim9863(nowMs, protected)
            if (stamps.size >= MAX_STAMPS) {
                capacityHeld9863.incrementAndGet()
                return
            }
        }
        val next = Stamp(verdictKey9018(liveAdmitted, liveReason), TuningReport8618.ageBand8618(ageMin), setup9320(setup), nowMs, candidateVersion9320)
        val prior = stamps[key]
        // Repeated evaluations cannot rewrite an executed candidate. Conflicting results under the same identity are
        // unknown, rather than choosing whichever one happened to run last.
        stamps[key] = if (prior == null) next else prior.copy(ambiguous = prior.ambiguous || prior.verdict != next.verdict || prior.setup != next.setup)
        stamped.incrementAndGet()
        // When the startup checkpoint could not be established, the first fresh stamp can retry
        // the cutover+stamp together. Do not retry package/IO on every candidate.
        if (retryCutover9864 <= 0L) ensureCutover9864(nowMs)
        if (nowMs - savedAtMs > 60_000L) save(nowMs)
    }

    /**
     * Protection is conservative by mint, not an alternative verdict lookup. This includes
     * the fill-to-snapshot window, where the canonical position exists but the precise
     * candidate version is not available yet. No new or old stamp can be transferred
     * between positions as a result of this protection.
     */
    private fun protectedMints9863(): Set<String>? = try {
        if (!CanonicalPositionAuthority6441.bookLoaded9729()) null
        else HashSet<String>().apply {
            for (p in CanonicalPositionAuthority6441.openPositions()) if (p.mode.equals("PAPER", true)) add(p.mint)
            for (p in CanonicalPositionAuthority6441.pendingEntryPositions6461()) if (p.mode.equals("PAPER", true)) add(p.mint)
            // A recently closed receipt may still be waiting for its entry seal or a
            // replay of the exact terminal. Keep its stamp until receipt settlement or
            // the grace window, rather than reclaiming as the sell commits.
            val now = System.currentTimeMillis()
            for (p in CanonicalPositionAuthority6441.closedPositions()) {
                if (!p.mode.equals("PAPER", true) || closedPositions9320.containsKey(p.positionId)) continue
                val recent = p.lastMutationMs in (now - STAMP_GRACE_MS_9863)..now
                val cutover = retryCutover9864
                val unsettled = (cutover <= 0L || p.lastMutationMs > cutover) &&
                    !CanonicalFinalizedTradeBus6464.paperCorrespondenceSettled9864(p.positionId)
                if (recent || unsettled) add(p.mint)
            }
            addAll(com.lifecyclebot.engine.ExecutableOpenGate.paperRetainedTicketMints9863())
        }
    } catch (_: Throwable) { null }

    /** Reclaim in batches so a saturated book does not repeatedly scan 3,000 rows per candidate. */
    @Synchronized internal fun reclaim9863(nowMs: Long, protected: Set<String>): Int {
        val victims = stamps.entries.asSequence().filter { (key, stamp) ->
            val mint = key.substringAfter('|').substringBeforeLast('|')
            nowMs - stamp.atMs > STAMP_GRACE_MS_9863 && mint.isNotBlank() && mint !in protected
        }.sortedWith(compareBy<Map.Entry<String, Stamp>> { it.value.atMs }.thenBy { it.key })
            .take(STAMP_RECLAIM_BATCH_9863).map { it.key }.toList()
        for (key in victims) stamps.remove(key)
        reclaimed9863.addAndGet(victims.size.toLong())
        return victims.size
    }

    private fun updatedCell9864(old: Cell?, netPct: Double, holdMs: Long, atMs: Long): Cell {
        val c = Cell()
        if (old != null) synchronized(old) {
            c.n = old.n; c.wins = old.wins; c.runners = old.runners; c.sum = old.sum; c.sumSq = old.sumSq
            c.evenN = old.evenN; c.evenSum = old.evenSum; c.oddN = old.oddN; c.oddSum = old.oddSum
            c.holdWinMs = old.holdWinMs; c.holdLossMs = old.holdLossMs
        }
        val hold = holdMs.coerceAtLeast(0L)
        if (netPct > 0.0) { c.wins += 1; c.holdWinMs += hold } else c.holdLossMs += hold
        if (netPct >= 100.0) c.runners += 1
        if ((atMs / 86_400_000L) % 2L == 0L) { c.evenN += 1; c.evenSum += netPct }
        else { c.oddN += 1; c.oddSum += netPct }
        c.sum += netPct; c.sumSq += netPct * netPct; c.n += 1
        return c
    }

    internal enum class Delivery9864 { APPLIED, DUPLICATE, RETRY, EXCLUDED }
    internal data class Receipt9864(val result: Delivery9864, val reason: String = "")

    private fun installAt9864(nowMs: Long): Long? = try {
        val context = com.lifecyclebot.AATEApp.appContextOrNull()
        @Suppress("DEPRECATION")
        if (context == null) null else context.packageManager.getPackageInfo(context.packageName, 0)
            .lastUpdateTime.takeIf { it in 1L..nowMs }
    } catch (_: Throwable) { null }

    /** Freeze the first retry-capable install's timestamp, not the first close delivery and not every restart. */
    @Synchronized internal fun prepareRetry9864(installAtMs: Long?, nowMs: Long,
                                                  persist: (Long, String) -> Boolean = ::writeCheckpoint9864): Boolean {
        if (!restore()) return false
        if (retryCutover9864 > 0L) return true
        val cutover = installAtMs?.takeIf { it in 1L..nowMs } ?: return false
        // Publish only after the checkpoint is durable. A failed write leaves the old state intact.
        if (!persist(nowMs, encodeProjected9864(cutover = cutover))) return false
        retryCutover9864 = cutover
        return true
    }

    /** Persist during startup, before any new terminal can be left pending across a later app upgrade. */
    internal fun initializeRetryCutover9864(nowMs: Long = System.currentTimeMillis()) {
        ensureCutover9864(nowMs, boot = true)
    }

    @Synchronized private fun ensureCutover9864(nowMs: Long, boot: Boolean = false): Boolean {
        if (retryCutover9864 > 0L) return true
        if (!restore()) return false
        if (retryCutover9864 > 0L) return true
        if (lastCutoverAttempt9864 > 0L && nowMs - lastCutoverAttempt9864 in 0L until 30_000L) return false
        lastCutoverAttempt9864 = nowMs
        return prepareRetry9864(installAt9864(nowMs), nowMs) { at, body ->
            // Boot establishes only the boundary, without postponing the first new stamp's checkpoint.
            writeCheckpoint9864(if (boot) 0L else at, body)
        }
    }

    /** Cheap, exact exclusion before the bridge asks for old terminal proofs. No admission or PnL mutation here. */
    internal fun earlyExclusion9864(env: CanonicalFinalizedTradeBus6464.Envelope, nowMs: Long = System.currentTimeMillis()): String? {
        if (!env.mode.equals("PAPER", true)) return "PAPER_CORRESPONDENCE_NOT_PAPER_9864"
        if (!env.terminal || !env.learningEligible || !env.realizedReturnPct.isFinite() ||
            !(env.realizedReturnPct * env.realizedReturnPct).isFinite() || env.positionId.isBlank() ||
            env.mint.isBlank() || env.lane.isBlank() || env.atMs <= 0L || env.economicEventId.isBlank())
            return "PAPER_CORRESPONDENCE_NO_EXACT_ELIGIBLE_TERMINAL_9864"
        return historicalExclusion9864(env.atMs, nowMs)
    }

    @Synchronized private fun historicalExclusion9864(atMs: Long, nowMs: Long): String? {
        if (!ensureCutover9864(nowMs)) return null
        return if (atMs <= maxOf(retryCutover9864, retiredBefore9864)) "PAPER_CORRESPONDENCE_HISTORICAL_UNKNOWN_9864" else null
    }

    /** Called only by the canonical bridge after its proof, epoch, quarantine and eligibility checks. */
    internal fun deliverTerminal9864(env: CanonicalFinalizedTradeBus6464.Envelope, nowMs: Long = System.currentTimeMillis()): Receipt9864 {
        earlyExclusion9864(env, nowMs)?.let { return Receipt9864(Delivery9864.EXCLUDED, it) }
        if (retryCutover9864 <= 0L) return Receipt9864(Delivery9864.RETRY, "PAPER_CORRESPONDENCE_STORAGE_UNAVAILABLE_9864")
        val entry = try { EntryStrategySnapshot6450.snapshot(env.positionId) } catch (_: Throwable) { null }
        val missingConfirmed = entry == null && nowMs - env.atMs > SEAL_RETRY_MS_9864 &&
            EntryStrategySnapshot6450.confirmedMissing9864(env.positionId, nowMs)
        return deliverExact9864(env, entry, nowMs, retryCutover9864, missingConfirmed, ::writeCheckpoint9864)
    }

    /**
     * A missing exact seal retries through the canonical bus. After the ten-minute grace, only
     * an authoritative negative entry read can retire it; failed storage/restore stays pending.
     * A present but invalid immutable seal is not a different position's lesson. Commit the
     * aggregate and identity together before ACK.
     */
    @Synchronized internal fun deliverExact9864(env: CanonicalFinalizedTradeBus6464.Envelope,
        entry: EntryStrategySnapshot6450.Snapshot?, nowMs: Long, installAtMs: Long?,
        missingConfirmed: Boolean, persist: (Long, String) -> Boolean): Receipt9864 {
        if (!env.mode.equals("PAPER", true)) return Receipt9864(Delivery9864.EXCLUDED, "PAPER_CORRESPONDENCE_NOT_PAPER_9864")
        if (!env.terminal || !env.learningEligible || !env.realizedReturnPct.isFinite() ||
            !(env.realizedReturnPct * env.realizedReturnPct).isFinite() || env.positionId.isBlank() ||
            env.mint.isBlank() || env.lane.isBlank() || env.atMs <= 0L || env.economicEventId.isBlank())
            return Receipt9864(Delivery9864.EXCLUDED, "PAPER_CORRESPONDENCE_NO_EXACT_ELIGIBLE_TERMINAL_9864")
        // Storage/dependency loss is not evidence that an exact eligible close is unlearnable.
        if (!prepareRetry9864(installAtMs, nowMs, persist))
            return Receipt9864(Delivery9864.RETRY, "PAPER_CORRESPONDENCE_STORAGE_UNAVAILABLE_9864")
        if (env.atMs <= maxOf(retryCutover9864, retiredBefore9864))
            return Receipt9864(Delivery9864.EXCLUDED, "PAPER_CORRESPONDENCE_HISTORICAL_UNKNOWN_9864")
        if (closedPositions9320.containsKey(env.positionId)) return Receipt9864(Delivery9864.DUPLICATE)
        if (entry == null) {
            missingSeal9320.incrementAndGet()
            val permanent = missingConfirmed && nowMs - env.atMs > SEAL_RETRY_MS_9864
            return Receipt9864(if (permanent) Delivery9864.EXCLUDED else Delivery9864.RETRY,
                "PAPER_CORRESPONDENCE_ENTRY_SEAL_UNAVAILABLE_9864")
        }
        if (!validSeal9864(entry, env.positionId, env.mint, env.lane, env.atMs)) {
            missingSeal9320.incrementAndGet()
            return Receipt9864(Delivery9864.EXCLUDED, "PAPER_CORRESPONDENCE_ENTRY_SEAL_UNPROVEN_9864")
        }
        return grade9864(env.mint, env.lane, env.realizedReturnPct, env.holdingTimeMs,
            env.atMs, env.positionId, entry, nowMs, persist)
    }

    private fun validSeal9864(entry: EntryStrategySnapshot6450.Snapshot, positionId: String, mint: String,
                              lane: String, atMs: Long): Boolean =
        positionId.isNotBlank() && entry.positionId == positionId && entry.mint == mint &&
            CanonicalLaneIdentity6506.sameLane(entry.entryLane, lane) && entry.mode8090.equals("PAPER", true) &&
            entry.candidateVersion8090 > 0L && entry.entryTimestampMs in 1L..atMs

    /** Pure fixture entry. Production delivery above also requires canonical terminal proof and durable checkpoint. */
    @Synchronized internal fun closeWithEntry9320(mode: String, terminal: Boolean, mint: String, lane: String,
                                                 netPct: Double, holdMs: Long, atMs: Long, positionId: String,
                                                 entry: EntryStrategySnapshot6450.Snapshot?) {
        if (!terminal || !mode.equals("paper", true) || !netPct.isFinite() || !(netPct * netPct).isFinite() ||
            mint.isBlank() || lane.isBlank() || atMs <= 0L || !restore()) return
        if (positionId.isNotBlank() && closedPositions9320.containsKey(positionId)) return
        val seal = entry?.takeIf { validSeal9864(it, positionId, mint, lane, atMs) }
        if (positionId.isNotBlank() && seal == null) { missingSeal9320.incrementAndGet(); return }
        grade9864(mint, lane, netPct, holdMs, atMs, positionId, seal, atMs) { _, _ -> true }
    }

    private fun grade9864(mint: String, lane: String, netPct: Double, holdMs: Long, atMs: Long, positionId: String,
                          seal: EntryStrategySnapshot6450.Snapshot?, nowMs: Long,
                          persist: (Long, String) -> Boolean): Receipt9864 {
        val l = lane9320(lane)
        val key = seal?.let { stampKey(l, mint, it.candidateVersion8090) }
        val s = key?.let { stamps[it] }?.takeIf { !it.ambiguous && it.version == seal.candidateVersion8090 &&
            it.atMs <= seal.entryTimestampMs }
        val verdict = s?.verdict ?: UNREAD_9018
        val cls = class9018(verdict)
        val updates = LinkedHashMap<String, Cell>(3)
        fun add(key: String): Boolean {
            val before = cells[key]
            if (before == null && cells.size + updates.keys.count { !cells.containsKey(it) } >= MAX_CELLS) return false
            updates[key] = updatedCell9864(before, netPct, holdMs, atMs)
            return true
        }
        if (!add("$l|$verdict")) return Receipt9864(Delivery9864.EXCLUDED, "PAPER_CORRESPONDENCE_CELL_CAPACITY_9864")
        if (s != null) {
            add("$l|$cls|age=${s.ageBand}")
            if (s.setup.isNotBlank() && s.setup == setup9320(seal?.entrySetup)) add("$l|$cls|setup=${s.setup}")
        }
        val retired = if (positionId.isNotBlank() && closedPositions9320.size >= MAX_STAMPS * 2)
            closedPositions9320.entries.minWithOrNull(compareBy<Map.Entry<String, Long>> { it.value }.thenBy { it.key }) else null
        // An old missing ACK may reappear after its ID is trimmed. Exclude rather than duplicate any
        // late receipt inside the retired time boundary. No fabricated read or hindsight grade.
        val nextWatermark = maxOf(retiredBefore9864, retired?.value ?: 0L)
        val projected = encodeProjected9864(updates, positionId, atMs, retired?.key, nextWatermark)
        if (!persist(nowMs, projected)) return Receipt9864(Delivery9864.RETRY, "PAPER_CORRESPONDENCE_CHECKPOINT_FAILED_9864")
        cells.putAll(updates)
        if (positionId.isNotBlank()) {
            retired?.let { closedPositions9320.remove(it.key) }
            closedPositions9320[positionId] = atMs
            retiredBefore9864 = nextWatermark
        }
        filed.incrementAndGet()
        return Receipt9864(Delivery9864.APPLIED)
    }

    /** A lane's record under one stamp ([WOULD_ADMIT_9018] is the lane's CORRESPONDING record), or null when it has none. */
    fun proof9018(lane: String, verdict: String = WOULD_ADMIT_9018): Proof9018? {
        if (!restore()) return null
        return cells[lane9320(lane) + "|" + verdict]?.let { proofOf9018(it) }
    }

    /**
     * PaperMirror8757: do the paper trades on coins that LIVE's door [liveReason] refuses in [lane] prove a loss? Then the
     * paper book's say-so is not a reason to override that door. Counted when it holds the mirror.
     */
    fun doorProvenLosing9018(lane: String, liveReason: String?): Boolean {
        val p = proof9018(lane, REFUSE_PREFIX_9018 + door9018(liveReason)) ?: return false
        if (!provenLosing9018(p)) return false
        doorHeld.incrementAndGet()
        return true
    }

    // ── persistence ──

    private fun file(): java.io.File? = try {
        com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir?.let { java.io.File(it, FILE) }
    } catch (_: Throwable) { null }

    @Synchronized internal fun encode9018(): String = encodeProjected9864()

    private fun encodeProjected9864(overrides: Map<String, Cell> = emptyMap(),
        newPositionId: String = "", positionAtMs: Long = 0L, retiredId: String? = null,
        watermark: Long = retiredBefore9864, cutover: Long = retryCutover9864): String = JSONObject().also { root ->
        root.put("basis", BASIS_9320)
        root.put("retryCutover9864", cutover).put("retiredBefore9864", watermark)
        val c = JSONObject()
        fun putCell(k: String, v: Cell) = synchronized(v) {
            c.put(k, JSONArray().put(v.n).put(v.wins).put(v.runners).put(v.sum).put(v.sumSq).put(v.evenN).put(v.evenSum)
                .put(v.oddN).put(v.oddSum).put(v.holdWinMs).put(v.holdLossMs))
        }
        for ((k, v) in cells) putCell(k, overrides[k] ?: v)
        for ((k, v) in overrides) if (!cells.containsKey(k)) putCell(k, v)
        root.put("cells", c)
        val s = JSONObject()
        for ((k, v) in stamps) s.put(k, JSONArray().put(v.verdict).put(v.ageBand).put(v.setup).put(v.atMs).put(v.version).put(v.ambiguous))
        root.put("stamps", s)
        val closed = JSONObject()
        for ((id, at) in closedPositions9320) if (id != retiredId) closed.put(id, at)
        if (newPositionId.isNotBlank()) closed.put(newPositionId, positionAtMs)
        root.put("closedPositions9320", closed)
        legacy9018?.let { root.put("legacy9018", it) }
    }.toString()

    @Synchronized internal fun decode9018(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return true
        return try {
            val root = JSONObject(raw)
            if (root.optString("basis") != BASIS_9320) { legacy9018 = root; return true }
            val restoredCells = LinkedHashMap<String, Cell>()
            val restoredStamps = LinkedHashMap<String, Stamp>()
            val restoredPositions = LinkedHashMap<String, Long>()
            val cutover = root.optLong("retryCutover9864", 0L)
            val watermark = root.optLong("retiredBefore9864", 0L)
            require(cutover >= 0L && watermark >= 0L)
            root.optJSONObject("cells")?.let { c ->
                require(c.length() <= MAX_CELLS)
                for (k in c.keys()) {
                    val a = c.getJSONArray(k); require(a.length() == 11)
                    restoredCells[k] = Cell().apply {
                        n = a.getInt(0); wins = a.getInt(1); runners = a.getInt(2); sum = a.getDouble(3); sumSq = a.getDouble(4)
                        evenN = a.getInt(5); evenSum = a.getDouble(6); oddN = a.getInt(7); oddSum = a.getDouble(8)
                        holdWinMs = a.getLong(9); holdLossMs = a.getLong(10)
                        require(n >= 0 && wins in 0..n && runners in 0..wins && evenN >= 0 && oddN >= 0 && evenN.toLong() + oddN == n.toLong())
                        require(sum.isFinite() && sumSq.isFinite() && sumSq >= 0.0 && evenSum.isFinite() && oddSum.isFinite() && holdWinMs >= 0L && holdLossMs >= 0L)
                    }
                }
            }
            root.optJSONObject("stamps")?.let { s ->
                require(s.length() <= MAX_STAMPS)
                for (k in s.keys()) {
                    val a = s.getJSONArray(k); require(a.length() == 6 && a.getLong(3) > 0L && a.getLong(4) > 0L)
                    require(k.substringAfterLast('|').toLongOrNull() == a.getLong(4))
                    restoredStamps[k] = Stamp(a.getString(0), a.getString(1), a.getString(2), a.getLong(3), a.getLong(4), a.getBoolean(5))
                }
            }
            root.optJSONObject("closedPositions9320")?.let { p ->
                require(p.length() <= MAX_STAMPS * 2)
                for (k in p.keys()) { val at = p.getLong(k); require(k.isNotBlank() && at > 0L); restoredPositions[k] = at }
            }
            cells.clear(); cells.putAll(restoredCells); stamps.clear(); stamps.putAll(restoredStamps)
            closedPositions9320.clear(); closedPositions9320.putAll(restoredPositions); legacy9018 = root.optJSONObject("legacy9018")
            retryCutover9864 = cutover; retiredBefore9864 = watermark
            true
        } catch (_: Throwable) { false }
    }

    @Synchronized private fun restore(): Boolean {
        if (restored) return true
        val f = file() ?: return false   // no application context yet: asked again
        try { if (!f.exists() || decode9018(f.readText())) restored = true } catch (_: Throwable) {}
        return restored
    }

    @Synchronized private fun save(nowMs: Long) {
        if (restored && file() != null) writeCheckpoint9864(nowMs, encode9018())
    }

    /** A successful ACK must mean the aggregate and its dedupe identity reached the same file. */
    private fun writeCheckpoint9864(nowMs: Long, body: String): Boolean {
        val f = file() ?: return false
        if (!restored) return false
        val tmp = java.io.File(f.parentFile, f.name + ".tmp")
        return try {
            java.io.FileOutputStream(tmp).use { out ->
                out.write(body.toByteArray(Charsets.UTF_8))
                out.fd.sync()
            }
            if (!tmp.renameTo(f)) { tmp.delete(); false }
            else { savedAtMs = nowMs; true }
        } catch (_: Throwable) { tmp.delete(); false }
    }

    // ── report ──

    private fun fmt(p: Proof9018): String =
        "n${p.n}/${"%+.1f".format(p.mean)}%" + (if (p.se.isFinite()) "±${"%.1f".format(p.se)}" else "") + (if (p.runners > 0) "/r${p.runners}" else "")

    fun statusLine9018(): String {
        restore()
        val all = cells.entries.map { it.key to proofOf9018(it.value) }
        val byVerdict = all.filter { it.first.count { ch -> ch == '|' } == 1 }
        fun total(cls: String): String {
            val rows = byVerdict.filter { class9018(it.first.substringAfter('|')) == cls }
            val n = rows.sumOf { it.second.n }
            return if (n == 0) "n0" else "n$n/${"%+.1f".format(rows.sumOf { it.second.mean * it.second.n } / n)}%"
        }
        val corresponding = byVerdict.filter { it.first.endsWith("|$WOULD_ADMIT_9018") }.sortedByDescending { it.second.n }.take(10)
            .joinToString(",") { "${it.first.substringBefore('|')}:${fmt(it.second)}" }.ifBlank { "-" }
        val doorsLosing = byVerdict.filter { it.first.contains("|$REFUSE_PREFIX_9018") && provenLosing9018(it.second) }.sortedByDescending { it.second.n }.take(6)
            .joinToString(",") { "${it.first.replace("|$REFUSE_PREFIX_9018", ">")}:${fmt(it.second)}" }.ifBlank { "-" }
        val pockets = all.filter { !it.first.endsWith("|$UNREAD_9018") && provenPositive9018(it.second) }.sortedByDescending { it.second.mean * it.second.n }.take(8)
            .joinToString(",") { "${it.first.replace(REFUSE_PREFIX_9018, "refusedBy>")}:${fmt(it.second)}" }.ifBlank { "none proven yet" }
        val holds = byVerdict.groupBy { it.first.substringBefore('|') }.entries.sortedByDescending { e -> e.value.sumOf { it.second.n } }.take(8)
            .joinToString(",") { (lane, rows) ->
                val w = rows.filter { it.second.holdWinMin.isFinite() }; val l = rows.filter { it.second.holdLossMin.isFinite() }
                fun wavg(xs: List<Pair<String, Proof9018>>, hold: (Proof9018) -> Double, weight: (Proof9018) -> Double): String {
                    val den = xs.sumOf { weight(it.second) }
                    return if (den > 0.0) "%.0fm".format(xs.sumOf { hold(it.second) * weight(it.second) } / den) else "-"
                }
                "$lane:win=${wavg(w, { it.holdWinMin }, { it.winRate * it.n })}/loss=${wavg(l, { it.holdLossMin }, { (1.0 - it.winRate) * it.n })}"
            }.ifBlank { "-" }
        return "paperCorrespondence9018[closes=${filed.get()} liveWouldAdmit=${total("ADMIT")} liveWouldRefuse=${total("REFUSE")} unread=${total("UNREAD")} " +
            "corresponding{$corresponding} doorsProvenLosing{$doorsLosing} mirrorHeldByDoor=${doorHeld.get()} pocketHypotheses{$pockets} " +
            "holds{$holds} stamped=${stamped.get()} retainedCandidates=${stamps.size} missingSealAttempts=${missingSeal9320.get()} reclaimed9863=${reclaimed9863.get()} capacityHeld9863=${capacityHeld9863.get()} retryCutover9864=$retryCutover9864 retiredBefore9864=$retiredBefore9864 basis=$BASIS_9320 legacyRetained=${legacy9018 != null} " +
            "rule=a PAPER close is filed by what the LIVE decision said of the same candidate; a lane's corresponding record is its WOULD_ADMIT closes; " +
            "a pocket here is a hypothesis (n$MIN_N_9018+, mean-2SE>0, both day halves positive), served to live only by its own research-row proof]"
    }

    @Synchronized internal fun resetForTest9018() { stamps.clear(); cells.clear(); legacy9018 = null; closedPositions9320.clear(); stamped.set(0L); filed.set(0L); doorHeld.set(0L); missingSeal9320.set(0L); reclaimed9863.set(0L); capacityHeld9863.set(0L); retryCutover9864 = 0L; retiredBefore9864 = 0L; lastCutoverAttempt9864 = 0L; restored = true; savedAtMs = 0L }
}
