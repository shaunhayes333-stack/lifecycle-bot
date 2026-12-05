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
    private data class Seen(val birth: Long, val signature: String, val creator: String, val received: Long, val pct: Double)
    private val answers = ConcurrentHashMap<String, Seen>()
    private val pending = ConcurrentHashMap.newKeySet<String>()
    private val worker by lazy {
        ThreadPoolExecutor(1, 2, 15L, TimeUnit.SECONDS, ArrayBlockingQueue<Runnable>(16),
            { r -> Thread(r, "launch-window-proof").apply { isDaemon = true } }, ThreadPoolExecutor.AbortPolicy())
    }
    fun read(mint: String, creator: String, signature: String, birth: Long): Double {
        val now = System.currentTimeMillis()
        if (signature.isBlank() || creator.isBlank() || now - birth !in 3_000L..3_600_000L) return Double.NaN
        answers[mint]?.takeIf { it.birth == birth && it.signature == signature && it.creator == creator }?.let {
            if (it.pct.isFinite() || now - it.received < 30_000L) return it.pct
        }
        val deadline = System.nanoTime() + 2_500_000_000L
        if (pending.add(mint)) try {
            worker.execute {
                try {
                    val result = runCatching { recover(mint, creator, signature, birth, deadline) }.getOrNull() ?: Double.NaN
                    if (answers.size >= 1500) answers.entries.removeIf { now - it.value.birth > 3_600_000L }
                    if (answers.size < 1500 || answers.containsKey(mint))
                        answers[mint] = Seen(birth, signature, creator, System.currentTimeMillis(), result)
                } finally { pending.remove(mint) }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) { pending.remove(mint) }
        return Double.NaN
    }

    internal fun bracket(rows: JSONArray, create: String, born: Long): List<Pair<String, Long>>? {
        val selected = ArrayList<Pair<String, Long>>()
        var after = false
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
            if (sig == create) return if (after && t == born && row.isNull("err") && selected.size <= 12)
                selected.asReversed() else null
        }
        return null
    }

    private fun recover(mint: String, creator: String, signature: String, birth: Long, deadline: Long): Double? {
        val wallet = WalletManager.getWallet() ?: return null
        val supply = MintSupply8418.wholeOrZero8418(mint)
        if (!supply.isFinite() || supply <= 0) return null
        if (System.nanoTime() >= deadline) return null
        fun get(method: String, params: JSONArray) =
            wallet.boundedTradeRead9292(method, params, (deadline - System.nanoTime()) / 1_000_000L)
        val page = get("getSignaturesForAddress", JSONArray().put(PumpRoute9118.curveOf9118(mint))
            .put(JSONObject().put("limit", 128).put("commitment", "confirmed")))?.optJSONArray("result") ?: return null
        val sigs = bracket(page, signature, birth / 1000L) ?: return null
        val buys = HashMap<String, Pair<Long, Double>>()
        for ((sig, t) in sigs) {
            val tx = get("getTransaction", JSONArray().put(sig).put(JSONObject().put("encoding","json")
                .put("commitment","confirmed").put("maxSupportedTransactionVersion",0)))?.optJSONObject("result") ?: return null
            if (tx.optLong("blockTime") != t || tx.optJSONObject("transaction")?.optJSONArray("signatures")?.optString(0) != sig) return null
            val meta = tx.optJSONObject("meta") ?: return null
            if (!meta.has("err") || !meta.isNull("err")) return null
            val raw = meta.optJSONArray("logMessages") ?: return null
            val logs = List(raw.length()) { raw.optString(it) }
            if (logs.isEmpty() || logs.any { it.contains("truncated",true) }) return null
            val emitted = HeliusCurveTape8354.pumpEmitted9105(logs)
            if (sig == signature && emitted.none { ChainLaunchFeed8179.decodeCreateEventLine8840(logs[it])?.let { e -> e.mint == mint && e.creator == creator } == true }) return null
            var matchedTrade = false
            for (i in emitted) {
                val line = logs[i]
                if (!line.startsWith("Program data: vdt/007mYe")) continue
                val ev = ChainLaunchFeed8179.decodeTradeEventLine8179(line) ?: return null
                if (ev.mint != mint) continue
                matchedTrade = true
                if (!ev.isBuy || ev.user == creator) continue
                if (ev.user.isBlank() || !ev.tokens.isFinite() || ev.tokens <= 0) return null
                val first = buys[ev.user]
                if (first == null || t == first.first) buys[ev.user] = t to ((first?.second ?: 0.0) + ev.tokens)
            }
            if (!matchedTrade) return null
        }
        if (System.nanoTime() > deadline) return null
        return (100.0 * buys.values.sumOf { it.second } / supply).takeIf { it.isFinite() && it in 0.0..100.0 }
    }
}
