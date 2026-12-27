package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.WalletManager
import com.lifecyclebot.network.ChainLaunchFeed8179
import com.lifecyclebot.network.HeliusCurveTape8354
import com.lifecyclebot.network.PumpRoute9118
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

/** Recover only a fully bracketed create-to-two-second window from the program-owned curve's history. */
internal object LaunchWindow9292 {
    private data class Seen(val birth: Long, val signature: String, val creator: String, val received: Long, val pct: Double, val final9728: Boolean)
    // Keep only the proven contribution of the create itself. The full history still has
    // to bracket the opening, and every subsequent transaction still has to be read.
    private class Creation9755(val creator: String, val signature: String, val birth: Long,
                               val slot: Long, val supply: Double, val buyers: Map<String, Pair<Long, Double>>)
    private val creations9755 = LinkedHashMap<String, Creation9755>()

    /** Called after the birth reader verifies the signed mint initialization and complete event logs. */
    internal fun rememberCreate9755(mint: String, creator: String, signature: String, birth: Long,
                                    tx: JSONObject, logs: List<String>) {
        val slot = tx.optLong("slot", 0L)
        if (slot <= 0L) return
        val supply = createdSupply9728(tx, mint)
        if (supply <= 0.0) return
        val buys = HashMap<String, Pair<Long, Double>>()
        if (!collectWindowTrade(mint, creator, true, birth / 1000L, logs, buys) || buys.size > MAX_WINDOW_TX_9728) return
        val proof = Creation9755(creator, signature, birth, slot, supply, buys)
        synchronized(creations9755) {
            creations9755[mint] = proof
            if (creations9755.size > 128) creations9755.remove(creations9755.keys.first())
        }
    }

    private val answers = ConcurrentHashMap<String, Seen>()
    private val pending = ConcurrentHashMap.newKeySet<String>()
    private val worker by lazy {
        ThreadPoolExecutor(2, 2, 15L, TimeUnit.SECONDS, ArrayBlockingQueue<Runnable>(16),
            { r -> Thread(r, "launch-window-proof").apply { isDaemon = true } }, ThreadPoolExecutor.AbortPolicy()).apply { allowCoreThreadTimeOut(true) }
    }
    // V5.0.9348 — measurement: 9 Dec 17:55 (5.0.9347) launchEdge9275 PASS=2 against UNSEEN=460 with the 9346 walk-back in:
    //    nothing reported what a window read ended on.
    private val ends9348 = ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()
    private fun end9348(k: String) { ends9348.computeIfAbsent(k) { java.util.concurrent.atomic.AtomicLong(0L) }.incrementAndGet() }
    fun statusLine9348(): String = "launchWindow9348{" + ends9348.entries.sortedByDescending { it.value.get() }
        .joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } + " answers=${answers.size} pending=${pending.size} rule=what each sniper-window read of a launch ended on; measurement only}"

    fun read(mint: String, creator: String, signature: String, birth: Long): Double {
        val now = System.currentTimeMillis()
        if (signature.isBlank() || creator.isBlank()) end9348("NO_SIGNATURE_OR_CREATOR") else if (now - birth !in 3_000L..3_600_000L) end9348("OUTSIDE_3S_TO_1H")
        if (signature.isBlank() || creator.isBlank() || now - birth !in 3_000L..3_600_000L) return Double.NaN
        answers[mint]?.takeIf { it.birth == birth && it.signature == signature && it.creator == creator }?.let {
            if (it.final9728 || now - it.received < UNREAD_RETRY_MS_9728) return it.pct
        }
        // V5.0.9346 — the worker's own budget (off the decision: this call answers NaN at once and the answer re-runs the coin)
        val deadline = System.nanoTime() + WORK_BUDGET_MS_9346 * 1_000_000L
        if (pending.add(mint)) try {
            val generation = com.lifecyclebot.engine.BotRuntimeController.currentGeneration()
            worker.execute {
                try {
                    // Queue saturation is not evidence about the coin. A later pass may retry.
                    if (System.nanoTime() >= deadline) return@execute
                    val answer = runCatching { recover(mint, creator, signature, birth, deadline) }.getOrNull()
                    val result = answer ?: Double.NaN
                    end9348(if (result.isFinite()) "READ_OK" else if (System.nanoTime() >= deadline) "BUDGET_SPENT_UNREAD" else "UNREAD")
                    if (answers.size >= 1500) answers.entries.removeIf { now - it.value.birth > 3_600_000L }
                    if (answers.size < 1500 || answers.containsKey(mint)) {
                        val received = System.currentTimeMillis()
                        answers[mint] = Seen(birth, signature, creator, received, result, final9728 = answer != null)
                        if (result.isFinite()) ChainConfirm8950.rerun8957(mint, received, generation)
                    }
                } finally { pending.remove(mint) }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) { pending.remove(mint); end9348("QUEUE_FULL") }
        return Double.NaN
    }

    /** [anchored9728]: the rows were asked from a signature whose block is already past the window, so its end is proven. */
    internal fun bracket(rows: JSONArray, create: String, born: Long, anchored9728: Boolean = false): List<Pair<String, Long>>? {
        val selected = ArrayList<Pair<String, Long>>()
        var after = anchored9728
        var previous = Long.MAX_VALUE
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: return null
            val t = row.optLong("blockTime", 0L)
            val sig = row.optString("signature")
            if (t <= 0 || t > previous || sig.isBlank() || !row.has("err")) return null
            previous = t
            if (t > born + 2) { after = true; continue }
            if (t < born) return null
            if (row.isNull("err")) selected.add(sig to t)
            if (sig == create) return if (after && t == born && row.isNull("err"))
                selected.asReversed() else null
        }
        return null
    }

    private fun recover(mint: String, creator: String, signature: String, birth: Long, deadline: Long): Double? {
        val wallet = WalletManager.getWallet() ?: run { note9346("NO_WALLET_9436"); return null }
        return window9728(mint, creator, signature, birth, deadline) { method, params ->
            wallet.boundedTradeRead9292(method, params, (deadline - System.nanoTime()) / 1_000_000L)
        }
    }

    /**
     * The first two seconds of one launch, through [get] (one bounded chain read): the share its non-creator buyers took; NaN when
     * the opening can never be read (not asked again); null when this read failed.
     */
    internal fun window9728(mint: String, creator: String, signature: String, birth: Long, deadline: Long,
                            get: (String, JSONArray) -> JSONObject?): Double? {
        // V5.0.9346 — 9 Dec, 52 min on 5.0.9345: launch facts UNSEEN held 267 launch decisions and 58 of 99 runner-pick looks;
        //    sniperUnread9340{CREATE_RECOVERED=687}. One page of the curve's newest 128 signatures reaches the create only on a
        //    curve with under ~128 transactions, so every busy launch (the ones a lane wants) stayed unread for its hour.
        //    The history is walked back to the create: up to [MAX_PAGES_9346] pages of [PAGE_9346], only the window kept.
        val born = birth / 1000L
        val kept = JSONArray()
        fun transaction(sig: String): JSONObject? = get("getTransaction", JSONArray().put(sig).put(JSONObject().put("encoding", "json")
            .put("commitment", "confirmed").put("maxSupportedTransactionVersion", ChainLaunchFeed8179.MARKET_TX_VERSION_9101)))?.optJSONObject("result")
        // V5.0.9728 — 24 Dec (5.0.9727): one read of 97 ended READ_OK while some 1,700 lane decisions waited on it, on coins
        //    every other door had passed. A launch's own transaction states its supply (28 reads ended SUPPLY_UNREAD) and its
        //    slot; a block a few seconds later gives a signature to ask the curve's history FROM, so one small page is the
        //    opening itself however busy the coin became (29 ended CREATE_PAST_4000_TX after four pages of 220 KB). Read on
        //    seven launches of the day: seven openings complete, the same rows as the whole history where that still fitted.
        if (System.nanoTime() >= deadline) return null
        val proof = synchronized(creations9755) { creations9755[mint] }?.takeIf {
            it.birth == birth && it.creator == creator && it.signature == signature &&
                System.currentTimeMillis() - birth in 3_000L..3_600_000L
        }
        val created = if (proof == null) transaction(signature) else null
        if (proof == null && created == null) { note9346("CREATE_TX_UNREAD_9728"); return null }
        val supply = proof?.supply ?: createdSupply9728(checkNotNull(created), mint)
        if (!(supply > 0.0)) { note9346("SUPPLY_UNREAD_9436"); return null }
        var before: String? = null
        val slot = proof?.slot ?: checkNotNull(created).optLong("slot", 0L)
        if (slot > 0L) for (ahead in ANCHOR_SLOTS_9728) {
            if (System.nanoTime() >= deadline) break
            val block = get("getBlock", JSONArray().put(slot + ahead).put(JSONObject().put("transactionDetails", "signatures")
                .put("rewards", false).put("commitment", "confirmed")
                .put("maxSupportedTransactionVersion", ChainLaunchFeed8179.MARKET_TX_VERSION_9101)))?.optJSONObject("result") ?: continue
            before = anchor9728(block, born)
            if (before != null) break
        }
        val anchored = before != null
        note9346(if (anchored) "ANCHORED_9728" else "NO_ANCHOR_9728")
        var reached = false
        var pages9346 = 0
        while (pages9346++ < MAX_PAGES_9346) {
            val opts = JSONObject().put("limit", PAGE_9346).put("commitment", "confirmed")
            if (before != null) opts.put("before", before)
            val page = get("getSignaturesForAddress", JSONArray().put(PumpRoute9118.curveOf9118(mint)).put(opts))?.optJSONArray("result")
                ?: run { note9346("RPC_NO_ANSWER"); return null }
            if (!keepWindow9346(page, born, kept)) { note9346("ROW_INVALID"); return null }
            val last = page.optJSONObject(page.length() - 1)
            reached = page.length() < PAGE_9346 || (last != null && last.optLong("blockTime", 0L) < born) ||
                (0 until page.length()).any { page.optJSONObject(it)?.optString("signature") == signature }
            if (reached) break
            before = last?.optString("signature")?.takeIf { it.isNotBlank() } ?: return null
            if (System.nanoTime() >= deadline) { note9346("DEADLINE_IN_HISTORY"); return null }
        }
        if (!reached) { note9346("CREATE_PAST_${MAX_PAGES_9346 * PAGE_9346}_TX"); return null }
        val sigs = bracket(kept, signature, born, anchored) ?: run { note9346("NO_BRACKET"); return null }
        if (proof != null) {
            // A signature at a different slot cannot inherit an earlier RPC view of the create.
            val row = (0 until kept.length()).asSequence().map { kept.getJSONObject(it) }
                .first { it.optString("signature") == signature }
            if (row.optLong("slot", 0L) != proof.slot) { note9346("CREATE_SLOT_UNPROVEN_9755"); return null }
            note9346("CREATE_REUSED_9755")
        }
        note9346("BRACKETED")
        val buys = HashMap<String, Pair<Long, Double>>()
        // A padded opening (24 Dec: 200 to 373 transactions in two seconds, most naming the curve and trading nothing) is not read
        // one by one and not asked again: the launch's hour passes with its first buyers unread, as it did past 12 before.
        if (sigs.size > MAX_WINDOW_TX_9728) { note9346("OPENING_PADDED_9728"); return Double.NaN }
        for ((sig, t) in sigs) {
            if (sig == signature && proof != null) {
                buys.putAll(proof.buyers)
            } else {
                val tx = (if (sig == signature) created else transaction(sig)) ?: run { note9346("WINDOW_TX_UNREAD_9728"); return null }
                if (tx.optLong("blockTime") != t || tx.optJSONObject("transaction")?.optJSONArray("signatures")?.optString(0) != sig) return null
                val meta = tx.optJSONObject("meta") ?: return null
                if (!meta.has("err") || !meta.isNull("err")) return null
                val raw = meta.optJSONArray("logMessages") ?: return null
                val logs = List(raw.length()) { raw.optString(it) }
                if (!collectWindowTrade(mint, creator, sig == signature, t, logs, buys)) { note9346("WINDOW_TX_UNPROVEN_9728"); return null }
            }
            // Buys only add: once the opening already holds the refusing share, the rest of it cannot change the answer.
            val soFar = 100.0 * buys.values.sumOf { it.second } / supply
            if (soFar.isFinite() && soFar >= LaunchEdge9275.MAX_SNIPER_PCT_9275 && soFar <= 100.0) return soFar
        }
        if (System.nanoTime() > deadline) return null
        return (100.0 * buys.values.sumOf { it.second } / supply).takeIf { it.isFinite() && it in 0.0..100.0 }
    }

    internal const val MAX_WINDOW_TX_9728 = 40
    /** An unread window is asked again after this long, by the next judgement of the coin (was 30 s of a one-hour launch). */
    private const val UNREAD_RETRY_MS_9728 = 8_000L
    /** Slots after the create at which a block is asked for its last signature; the first past the window is used. */
    private val ANCHOR_SLOTS_9728 = longArrayOf(16L, 17L, 26L, 40L)

    /** Pure: the last signature of [block] when that block lies past the window of a launch born at [born], else null. */
    internal fun anchor9728(block: JSONObject, born: Long): String? {
        if (block.optLong("blockTime", 0L) <= born + 2) return null
        val sigs = block.optJSONArray("signatures") ?: return null
        return sigs.optString(sigs.length() - 1).takeIf { it.isNotBlank() }
    }

    /** Pure: what the launch's own transaction minted of [mint] (whole tokens, every holder's balance after it), or 0. */
    internal fun createdSupply9728(tx: JSONObject, mint: String): Double {
        val after = tx.optJSONObject("meta")?.optJSONArray("postTokenBalances") ?: return 0.0
        var raw = java.math.BigDecimal.ZERO
        for (i in 0 until after.length()) {
            val row = after.optJSONObject(i) ?: continue
            if (row.optString("mint") != mint) continue
            val amount = row.optJSONObject("uiTokenAmount") ?: return 0.0
            val units = amount.optString("amount").toBigDecimalOrNull() ?: return 0.0
            raw += units.movePointLeft(amount.optInt("decimals", -1).takeIf { it in 0..18 } ?: return 0.0)
        }
        return raw.toDouble().takeIf { it.isFinite() && it > 0.0 } ?: 0.0
    }

    internal const val PAGE_9346 = 1000
    internal const val MAX_PAGES_9346 = 4
    internal const val WORK_BUDGET_MS_9346 = 10_000L
    private fun note9346(k: String) { try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("LAUNCH_WINDOW_9346_$k") } catch (_: Throwable) {}; end9348("WHY_$k") }   // V5.0.9436 — the reason is printed, not only counted

    /**
     * Pure (V5.0.9346): append to [kept] what [bracket] needs of one history [page] (newest first): the first row after the
     * window (later than [born] + 2 s) and every row at or before it. False when a row has no time or signature.
     */
    internal fun keepWindow9346(page: JSONArray, born: Long, kept: JSONArray): Boolean {
        for (i in 0 until page.length()) {
            val row = page.optJSONObject(i) ?: return false
            val t = row.optLong("blockTime", 0L)
            if (t <= 0L || row.optString("signature").isBlank()) return false
            if (t > born + 2) {
                val prev = kept.optJSONObject(kept.length() - 1)
                if (prev != null && prev.optLong("blockTime", 0L) > born + 2) kept.put(kept.length() - 1, row) else kept.put(row)
            } else kept.put(row)
        }
        return true
    }

    internal fun collectWindowTrade(mint: String, creator: String, creation: Boolean, second: Long,
                                    logs: List<String>, buys: MutableMap<String, Pair<Long, Double>>): Boolean {
        if (logs.isEmpty() || logs.any { it.contains("truncated", true) }) return false
        // V5.0.9728 — complete logs in which the pump program was never invoked hold no trade of any pump coin (24 Dec: openings
        // padded with transactions that only name the curve). Skipped, not a failed read; the create itself must be proven below.
        val pumpInvoked = "Program ${HeliusCurveTape8354.PUMP_PROGRAM_8354} invoke"
        if (!creation && logs.none { it.startsWith(pumpInvoked) }) return true
        val emitted = HeliusCurveTape8354.pumpEmitted9105(logs)
        val verifiedCreate = creation && emitted.any { i ->
            ChainLaunchFeed8179.decodeCreateEventLine8840(logs[i])?.let { it.mint == mint && it.creator == creator } == true
        }
        if (creation && !verifiedCreate) return false
        var matchedTrade = false
        for (i in emitted) {
            val line = logs[i]
            if (!line.startsWith("Program data: vdt/007m")) continue
            val ev = ChainLaunchFeed8179.openingTrade(line) ?: return false
            if (ev.mint != mint) continue
            matchedTrade = true
            if (!ev.isBuy || ev.user == creator) continue
            if (ev.user.isBlank() || !ev.tokens.isFinite() || ev.tokens <= 0) return false
            val first = buys[ev.user]
            if (first == null || second == first.first) buys[ev.user] = second to ((first?.second ?: 0.0) + ev.tokens)
        }
        // A verified create can stand alone. Every other transaction in the bracket must
        // account for a trade of this mint before the resulting share can reach admission.
        return verifiedCreate || matchedTrade
    }

}
