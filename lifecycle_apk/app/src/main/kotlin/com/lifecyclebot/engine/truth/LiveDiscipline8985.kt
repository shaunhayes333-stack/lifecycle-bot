package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.WalletAccountCache
import com.lifecyclebot.engine.WalletManager
import com.lifecyclebot.engine.LearningPersistence
import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8985 §THE_DOOR_ANSWERS_FOR_ITS_LIVE_MONEY — owner, 24 Nov 21:44: "how does the bot interpret this data in a live state
 * and then tune off it?? self discovery and tuning learning and self discipline are an inherent part of what aate is."
 *
 * What the 21:27 capture (5.0.8984) measured: every learner that admits a live buy proves itself on forward labels and
 * research rows (pockets, agreement, lane triggers, the runner model, the lab), and the live money those admissions
 * then made was recorded but never answered back to the door that let them in. EntryReceipt8500 grades each live close
 * by its admission door ("read-only evidence: it never admits, refuses or sizes anything"); LiveTruth8064 refuses only a
 * named SETUP proven losing in 6 h, and live closes spread over so many setups (11:52: DIAMOND_HANDS_RUNNER n2,
 * RUNUP_HOLD_8383 n3, MICRO_FLAG n2 ...) that none reached its n=5: setupRefused=0 on both captures. Meanwhile the paper
 * book, trading every candidate the paper way and filing each close by what LIVE decided, read LIVE_ADMIT negative in
 * every meme lane (MOONSHOT n35 -9.5 %, SHITCOIN n5 -22.8 %, EXPRESS n4 -33.2 %, CASHGEN n48 -7.0 %, TREASURY n10 -7.6 %)
 * and the live window 69 closes, 28 % won, PF 0.59 — while the same doors kept admitting.
 *
 * Here every LIVE admission is filed under the door that admitted it — the admission reason, and the market-cell evidence
 * it carried (lane pocket, base pocket, agreement, launch rule, runner model, lab strategy ...) — and the realised net of
 * the position it bought is filed back under both when it closes (the canonical finalized bus, the honest era only). A
 * door whose live closes are proven losing ([provenLosing8985]: the last [WINDOW_N_8985] closes within [WINDOW_MS_8985],
 * n >= [MIN_N_8985], mean + SE < 0, net of every fee — LiveTruth8064's bar) keeps exactly one live position open at a time
 * (the probe): its record keeps learning and it re-opens by itself the moment its closes stop proving a loss. A second
 * admission through it while its probe is open is refused (specific: terminal) as [REASON_8985]. A door proven paying
 * (mean - SE > 0) is named in the brief. Nothing is deleted, no gate is removed: the doors are made to answer for money.
 */
object LiveDiscipline8985 {
    const val REASON_8985 = "LIVE_DOOR_PROVEN_LOSING_8985"
    private const val MIN_N_8985 = 6
    const val WINDOW_N_8985 = 20
    private const val WINDOW_MS_8985 = 72L * 60L * 60_000L
    private const val PENDING_TTL_MS_8985 = 6L * 60L * 60_000L
    private const val POSITION_PREFIX = "pid:"
    private var lastRecoveryMs = 0L
    private const val MAX_KEYS_8985 = 400
    private const val MAX_PENDING_8985 = 600
    private const val KEY_8985 = "LIVE_DISCIPLINE_8985"
    private const val NATIVE_8985 = "NATIVE"

    /** cohort key -> [atMs, netPct] of live closes, newest last. */
    private val books = ConcurrentHashMap<String, ArrayDeque<DoubleArray>>()
    /** mint -> "fine\u0001coarse\u0001atMs": the door of the newest LIVE admission of that mint, awaiting its buy. */
    private val pending = ConcurrentHashMap<String, String>()
    /** mint -> "fine\u0001coarse\u0001atMs": a live position that filled through that door, awaiting its close. */
    private val held = ConcurrentHashMap<String, String>()
    private val probes = AtomicLong(0)
    private val refused = AtomicLong(0)
    private val stoodAside9729 = AtomicLong(0)   // V5.0.9729 — coins the losing record of a door would have refused, and did not
    /** V5.0.9179 — admissions judged on their own door only ([ownDoorOnly9177]), so the report shows the rule acting. */
    private val ownDoor9177 = AtomicLong(0)
    private val filed = AtomicLong(0)
    private val unattributed = AtomicLong(0)
    private val subscribed = AtomicBoolean(false)
    @Volatile private var loaded = false

    /** Pure: the admission reason without its execution suffixes ("SPECIFIC_EDGE_PROVEN_8136+GRAB" -> "SPECIFIC_EDGE_PROVEN_8136"). */
    fun doorCore8985(reason: String?): String = reason.orEmpty().substringBefore('+').trim().uppercase().take(48).ifBlank { "UNKNOWN" }

    /** Pure: the coarse cohort (lane + door) and the fine one (lane + door + the market-cell evidence carried, NATIVE when none). */
    private fun coarse8985(lane: String, reason: String?): String = "${lane.trim().uppercase()}|${doorCore8985(reason)}"
    fun fine8985(lane: String, reason: String?, evidence: String?): String =
        "${coarse8985(lane, reason)}|${evidence?.trim()?.uppercase()?.take(32)?.ifBlank { null } ?: NATIVE_8985}"

    /** Pure: mean and standard error of [xs] (NaN SE below two values). */
    private fun meanSe8985(xs: List<Double>): Pair<Double, Double> {
        val v = xs.filter { it.isFinite() }
        if (v.isEmpty()) return Double.NaN to Double.NaN
        val m = v.average()
        if (v.size < 2) return m to Double.NaN
        val variance = v.sumOf { (it - m) * (it - m) } / (v.size - 1)
        return m to kotlin.math.sqrt(variance / v.size)
    }

    /** Pure: a book of live net returns is proven losing — n >= [MIN_N_8985] and mean + SE < 0 (LiveTruth8064's bar). */
    fun provenLosing8985(xs: List<Double>): Boolean {
        val v = xs.filter { it.isFinite() }
        if (v.size < MIN_N_8985) return false
        val (m, se) = meanSe8985(v)
        return se.isFinite() && m + se < 0.0
    }

    /** Pure: proven paying — n >= [MIN_N_8985] and mean - SE > 0. */
    fun provenPaying8985(xs: List<Double>): Boolean {
        val v = xs.filter { it.isFinite() }
        if (v.size < MIN_N_8985) return false
        val (m, se) = meanSe8985(v)
        return se.isFinite() && m - se > 0.0
    }

    /** Pure: the window a door is judged on — its last [WINDOW_N_8985] closes no older than [WINDOW_MS_8985]. */
    fun window8985(rows: List<DoubleArray>, nowMs: Long): List<Double> =
        rows.filter { nowMs - it[0].toLong() in 0L..WINDOW_MS_8985 }.takeLast(WINDOW_N_8985).map { it[1] }

    private fun windowOf(key: String, nowMs: Long): List<Double> = synchronized(this) { books[key]?.toList() }?.let { window8985(it, nowMs) }.orEmpty()

    /** The book that judges a door: the fine one once it holds [MIN_N_8985] closes, else the coarse one. */
    private fun judgedKey8985(fine: String, coarse: String, nowMs: Long): String =
        if (windowOf(fine, nowMs).size >= MIN_N_8985) fine else coarse

    /**
     * Pure (V5.0.9177 §A_CARRIED_POCKET_ANSWERS_ON_ITS_OWN_DOOR): which book judges an admission carrying market evidence of
     * [kind]. The measured READY pocket (ReadyPocket9161) is judged on its own door only: until that door held 6 closes the
     * coarse door judged it, and the coarse door's closes were other coins (9128b: forecast -15..+4 at $1.4-3.9k liquidity,
     * 1 win of 11), so 9162 refused 675 admissions LIVE_DOOR_PROVEN_LOSING_8985 and the pocket's own door never earned a close.
     * Every other door keeps the fine-then-coarse rule.
     */
    fun ownDoorOnly9177(kind: String?): Boolean = kind == ReadyPocket9161.KIND_9161 || kind == DeepPool9569.KIND_9569 || kind == EarlyReLook9589.KIND_9589   // V5.0.9569, 9589

    // A complete portfolio reconciliation can establish occupancy without supplying a realised return.
    // Keep the original receipt available to the finality listener, including after a restart.
    private data class ProbeCheck(val receipt: String, val mint: String, val reason: String)
    private data class InventoryCheck(val owner: String, val checkedAt: Long, val rows: Map<String, ProbeCheck>)
    @Volatile private var inventoryCheck = InventoryCheck("", 0L, emptyMap())

    @Synchronized internal fun inventory9224(inputs: ReconcileClassifier8144.Inputs8144, matched: Boolean,
            wallet: WalletAccountCache.Evidence?, owner: String, nowMs: Long) {
        ensure8985()
        val rows = held.mapValues { (key, receipt) ->
            val parts = receipt.split('\u0001')
            val mint = if (key.startsWith(POSITION_PREFIX)) parts.getOrNull(3).orEmpty() else key
            val entryAt = parts.getOrNull(2)?.toLongOrNull() ?: 0L
            val reason = when {
                mint.isBlank() || entryAt <= 0L -> "RECEIPT_INCOMPLETE"
                !matched || !inputs.chainComplete || inputs.chain == null || inputs.hostOpenMints == null -> "INVENTORY_UNVERIFIED"
                wallet == null || !wallet.complete || owner.isBlank() || wallet.owner != owner -> "WALLET_UNVERIFIED"
                wallet.observedAtMs <= entryAt || nowMs - wallet.observedAtMs !in 0L..360_000L -> "WALLET_CLOCK"
                inputs.lots.any { it.mint == mint } || mint in inputs.hostOpenMints -> "OPEN_LOT"
                mint in inputs.pendingMints || mint in inputs.frozenMints -> "PENDING_OR_FROZEN"
                (inputs.chain[mint]?.signum() ?: 0) != 0 || (wallet.tokens[mint]?.raw?.signum() ?: 0) != 0 -> "WALLET_HOLDING"
                else -> "FLAT_AWAITING_CLOSE"
            }
            ProbeCheck(receipt, mint, reason)
        }
        inventoryCheck = InventoryCheck(owner, nowMs, rows)
    }

    internal fun openThrough8985(key: String, owner: String = WalletManager.currentPubkey(),
                                 nowMs: Long = System.currentTimeMillis()): Int {
        val check = inventoryCheck
        val current = owner.isNotBlank() && owner == check.owner && nowMs - check.checkedAt in 0L..360_000L
        return held.entries.count { (id, receipt) ->
            val parts = receipt.split('\u0001')
            val proof = check.rows[id]
            (parts.getOrNull(0) == key || parts.getOrNull(1) == key) &&
                !(current && proof?.receipt == receipt && proof.reason == "FLAT_AWAITING_CLOSE")
        }
    }

    /**
     * CandidateAdmission8136, after the buy-door proof: a LIVE admit through a door proven losing on live closes keeps one
     * probe open at a time; a second is refused (specific: the live gate's terminal). Every LIVE admit's door is noted so
     * the position it buys is filed back under it. Paper, shadow rehearsals and non-admits pass unchanged.
     */
    fun discipline8985(c: CandidateAdmission8136.Candidate8136, d: CandidateAdmission8136.Decision8136, nowMs: Long): CandidateAdmission8136.Decision8136 {
        if (!c.live || !d.admitted) return d
        if (try { FdgGate8365.shadowOnly8393() } catch (_: Throwable) { true }) return d
        ensure8985()
        reconcileHeld9162(nowMs)
        val fine = fine8985(c.lane, d.reason, c.marketCell8723?.kind)
        val coarse = coarse8985(c.lane, d.reason)
        val judged = if (ownDoorOnly9177(c.marketCell8723?.kind)) fine.also { ownDoor9177.incrementAndGet() } else judgedKey8985(fine, coarse, nowMs)   // V5.0.9177
        val xs = windowOf(judged, nowMs)
        // V5.0.9729 (R194, R214) — the closes of a door are the closes of OTHER coins, so they refuse no coin. 9708 left this door out
        // of its list. 25 Dec: 6jWn6h passed MOONSHOT's own admission at a $2.9k cap, was refused here alone and ran +882 %.
        // The door keeps its record and is counted; the coin is judged on its own facts by every gate before and after this one.
        val otherCoinsOnly9729 = PerCoinTruth9256.pooledRecordOnly9708
        if (provenLosing8985(xs) && openThrough8985(judged) > 0 && otherCoinsOnly9729) {
            stoodAside9729.incrementAndGet()
            try { PipelineHealthCollector.labelInc("POOLED_RECORD_ONLY_9708_$REASON_8985") } catch (_: Throwable) {}
        } else if (provenLosing8985(xs) && openThrough8985(judged) > 0) {
            refused.incrementAndGet()
            try { PipelineHealthCollector.labelInc("${REASON_8985}_${judged.take(80)}") } catch (_: Throwable) {}
            val (m, se) = meanSe8985(xs)
            return d.copy(terminal = CandidateAdmission8136.Terminal8136.REFUSE, reason = REASON_8985, specific = true,
                trace = d.trace + "liveDiscipline8985 door=$judged n=${xs.size} mean=${"%+.1f".format(m)} se=${"%.1f".format(se)} probeOpen=1")
        }
        if (provenLosing8985(xs)) {
            probes.incrementAndGet()
            try { PipelineHealthCollector.labelInc("LIVE_DOOR_PROBE_8985_${judged.take(80)}") } catch (_: Throwable) {}
        }
        notePending8985("${c.lane.trim().uppercase()}|${c.mint}", fine, coarse, nowMs)
        return d
    }

    /** V5.0.8988 — is the door that [mint]'s newest LIVE admission was noted under proven PAYING on its own live closes? */
    fun doorPaying8988(mint: String, lane: String = "", nowMs: Long = System.currentTimeMillis()): Boolean {
        val p = pending["${lane.trim().uppercase()}|$mint"]?.split('\u0001') ?: return false
        if (nowMs - (p.getOrNull(2)?.toLongOrNull() ?: return false) !in 0L..PENDING_TTL_MS_8985) return false
        val fine = p.getOrNull(0) ?: return false
        val coarse = p.getOrNull(1) ?: return false
        return provenPaying8985(windowOf(judgedKey8985(fine, coarse, nowMs), nowMs))
    }

    private fun notePending8985(mint: String, fine: String, coarse: String, nowMs: Long) {
        if (mint.isBlank()) return
        pending[mint] = "$fine\u0001$coarse\u0001$nowMs"
        if (pending.size > MAX_PENDING_8985) pending.entries.removeIf { nowMs - (it.value.substringAfterLast('\u0001').toLongOrNull() ?: 0L) > PENDING_TTL_MS_8985 }
    }

    /** EntryReceipt8500.onLiveBuy8500: a landed LIVE buy holds the door its admission was noted under (or its receipt's door). */
    @Synchronized fun onLiveBuy8985(mint: String, lane: String, receiptDoor: String?, nowMs: Long = System.currentTimeMillis(),
                                    positionId: String = "", marketKind: String = "") {
        if (mint.isBlank()) return
        ensure8985()
        val key = if (positionId.isBlank()) mint else POSITION_PREFIX + positionId
        if (held.containsKey(key)) return
        if (positionId.isNotBlank() && CanonicalFinalityPersistence6486.durableEventForPosition7459(positionId)?.let {
                it.mint == mint && confirmed9162(it)
            } == true) return
        val fine = fine8985(lane, receiptDoor, marketKind.takeIf { it.isNotBlank() })
        val coarse = coarse8985(lane, receiptDoor)
        held[key] = "$fine\u0001$coarse\u0001$nowMs\u0001$mint"
        persist8985()
    }

    private fun confirmed9162(e: CanonicalTradeFinalizedBus6450.Event): Boolean =
        e.mode.equals("live", true) && CanonicalTradeFinalizedBus6450.chainFinalized8419(e.economicFinality)

    // Restore only from an exact, durable terminal. An empty wallet view or elapsed TTL is insufficient.
    @Synchronized private fun reconcileHeld9162(nowMs: Long) {
        if (held.isEmpty() || !CanonicalFinalityPersistence6486.isReady8076() || nowMs - lastRecoveryMs in 0L until 15_000L) return
        lastRecoveryMs = nowMs
        recoverHeld9162(CanonicalPositionAuthority6441::uniqueLivePositionNear9162,
            CanonicalFinalityPersistence6486::durableEventForPosition7459)
    }

    @Synchronized internal fun recoverHeld9162(legacyPosition: (String, Long) -> String?,
                                                 terminal: (String) -> CanonicalTradeFinalizedBus6450.Event?) {
        for ((key, value) in held.entries.toList()) {
            val id = if (key.startsWith(POSITION_PREFIX)) key.removePrefix(POSITION_PREFIX) else {
                val at = value.split('\u0001').getOrNull(2)?.toLongOrNull() ?: continue
                legacyPosition(key, at) ?: continue
            }
            val event = terminal(id) ?: continue
            if (!confirmed9162(event) || event.positionId != id || !LiveTruth8064.honestEra8070(event.producedByVersion7103)) continue
            if (key.startsWith(POSITION_PREFIX)) {
                onLiveClose8985(event.mint, event.netReturnPct, event.settledAtMs, id)
            } else if (event.mint == key && held.remove(key, value)) {
                // Legacy books could be attributed to another lane. Release the proven terminal without teaching it.
                persist8985()
            }
        }
    }

    @Synchronized internal fun onLiveClose8985(mint: String, netPct: Double, atMs: Long, positionId: String = "") {
        if (mint.isBlank() || !netPct.isFinite()) return
        val key = if (positionId.isBlank()) mint else POSITION_PREFIX + positionId
        val h = held[key]
        if (h == null) { unattributed.incrementAndGet(); return }
        val boundMint = h.split('\u0001').getOrNull(3)
        if (boundMint != null && boundMint != mint) return
        if (!held.remove(key, h)) return
        val parts = h.split('\u0001')
        val t = if (atMs > 0L) atMs else System.currentTimeMillis()
        synchronized(this) {
            for (k in listOfNotNull(parts.getOrNull(0), parts.getOrNull(1)).distinct()) {
                if (books.size >= MAX_KEYS_8985 && !books.containsKey(k)) continue
                // This book stores the canonical realized net. Fee-inclusive losses can exceed -100%, and an
                // authentic large runner is not a synthetic +10,000% result. Finite validation above remains;
                // an unrepresentable statistical moment abstains through the existing finite-SE proof check.
                books.getOrPut(k) { ArrayDeque() }.apply { addLast(doubleArrayOf(t.toDouble(), netPct)); while (size > WINDOW_N_8985 * 2) removeFirst() }
            }
        }
        filed.incrementAndGet()
        persist8985()
    }

    private fun ensure8985() {
        if (subscribed.compareAndSet(false, true)) try {
            CanonicalTradeFinalizedBus6450.subscribe { e ->
                if (confirmed9162(e) && LiveTruth8064.honestEra8070(e.producedByVersion7103))
                    onLiveClose8985(e.mint, e.netReturnPct, e.settledAtMs, e.positionId)
            }
        } catch (_: Throwable) { subscribed.set(false) }
        if (loaded || !(try { LearningPersistence.ready() } catch (_: Throwable) { false })) return
        synchronized(this) {
            if (loaded) return
            loaded = true
            try { decode8985(LearningPersistence.load(KEY_8985)) } catch (_: Throwable) {}
        }
    }

    internal fun encode8985(): String {
        val b = org.json.JSONObject()
        synchronized(this) { for ((k, q) in books) b.put(k, org.json.JSONArray().apply { q.forEach { put(org.json.JSONArray().put(it[0]).put(it[1])) } }) }
        val h = org.json.JSONObject().apply { held.forEach { (k, v) -> put(k, v) } }
        val p = org.json.JSONObject().apply { pending.forEach { (k, v) -> put(k, v) } }
        return org.json.JSONObject().put("books", b).put("held", h).put("pending", p).toString()
    }

    internal fun decode8985(raw: String?) {
        if (raw.isNullOrBlank()) return
        val o = org.json.JSONObject(raw)
        o.optJSONObject("books")?.let { b ->
            for (k in b.keys()) {
                val a = b.optJSONArray(k) ?: continue
                val q = ArrayDeque<DoubleArray>()
                for (i in 0 until a.length()) a.optJSONArray(i)?.let { r -> if (r.length() == 2) q.addLast(doubleArrayOf(r.optDouble(0), r.optDouble(1))) }
                synchronized(this) { if (!books.containsKey(k)) books[k] = q }
            }
        }
        o.optJSONObject("held")?.let { h -> for (k in h.keys()) held.putIfAbsent(k, h.optString(k)) }
        o.optJSONObject("pending")?.let { p -> for (k in p.keys()) pending.putIfAbsent(k, p.optString(k)) }
    }

    private fun persist8985() {
        if (!loaded) return   // never overwrite the stored book with an unrestored one
        try { LearningPersistence.save(KEY_8985, encode8985()) } catch (_: Throwable) {}
    }

    /** Brief: each door's live record, worst first, PROVEN_LOSING / PAYING named, with how many it refused and probed. */
    fun line8985(nowMs: Long = System.currentTimeMillis()): String {
        ensure8985()
        val keys = synchronized(this) { books.keys.toList() }
        val rows = keys.mapNotNull { k ->
            val xs = windowOf(k, nowMs)
            if (xs.isEmpty()) null else Triple(k, xs, meanSe8985(xs))
        }.sortedBy { it.third.first }
        val body = rows.take(12).joinToString(" ") { (k, xs, ms) ->
            val tag = when { provenLosing8985(xs) -> " PROVEN_LOSING open=${openThrough8985(k)}"; provenPaying8985(xs) -> " PAYING"; else -> "" }
            "$k{n${xs.size} w${xs.count { it > 0.0 }} ${"%+.1f".format(ms.first)}%${if (ms.second.isFinite()) "±${"%.1f".format(ms.second)}" else ""}$tag}"
        }.ifBlank { "-" }
        val check = inventoryCheck
        val probeRows = held.entries.take(12).joinToString(" ") { (id, receipt) ->
            val row = check.rows[id]?.takeIf { it.receipt == receipt }
            val mint = row?.mint ?: receipt.split('\u0001').getOrNull(3) ?: id
            "$id/$mint=${row?.reason ?: "AWAITING_RECONCILE"}"
        }
        return "liveDiscipline8985[filed=${filed.get()} unattributed=${unattributed.get()} held=${held.size} probes=${probes.get()} refused=${refused.get()} otherCoinsRecordNotUsed9729=${stoodAside9729.get()} ownDoorOnly9177=${ownDoor9177.get()} " +
            "inventoryAgeMs=${if (check.checkedAt > 0L) nowMs - check.checkedAt else -1L} probes9224{$probeRows} doors{$body} rule=each LIVE admission is filed under its door (reason + evidence carried); a door whose last $WINDOW_N_8985 live closes " +
            "(72 h, n>=$MIN_N_8985) are mean+SE<0 keeps one probe position open at a time, the rest refused until its record stops proving a loss]"
    }

    internal fun resetForTest8985() {
        synchronized(this) { books.clear() }
        lastRecoveryMs = 0L
        inventoryCheck = InventoryCheck("", 0L, emptyMap())
        pending.clear(); held.clear(); probes.set(0); refused.set(0); filed.set(0); unattributed.set(0); loaded = true
        subscribed.set(true)
    }
}
