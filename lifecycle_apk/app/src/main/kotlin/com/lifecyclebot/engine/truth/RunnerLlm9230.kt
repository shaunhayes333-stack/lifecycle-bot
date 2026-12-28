package com.lifecyclebot.engine.truth

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9230 — the onboard LLM council's grade of a launch (KeylessLlmClient: the owner's Grok key routes to xAI; Groq,
 * Gemini, OpenRouter after it). Asked once per launch when it first reaches the lowest cap, from its name, symbol and chain
 * facts, in the background ([MAX_PER_HOUR_9230] an hour); the answer is a strict JSON grade. The grade rides with the pick and
 * is graded against the pick's own outcome. It changes nothing until its own record proves it: with [ADOPT_N_9230]+ graded
 * picks, picks graded at or above the median must beat those below by more than two standard errors; from then a pick
 * graded below the median is not taken ([filters9230]).
 */
object RunnerLlm9230 {
    private const val MAX_PER_HOUR_9230 = 120
    private const val ADOPT_N_9230 = 100
    private const val META_MAX = 6_000

    /** The script the council runs (system prompt). */
    private const val SYSTEM_9230 = "You grade brand-new pump.fun memecoins for a trading bot. Most launches die within minutes; a few run 2x to 100x. " +
        "Judge only what is given: the name and ticker (meme strength, timeliness, originality, copycat or scam signs) and the chain facts " +
        "(holder concentration, bundles, snipers, creator history). Be calibrated: a typical launch is 20-40."
    private val meta = ConcurrentHashMap<String, Pair<String, String>>()
    private val grades = ConcurrentHashMap<String, Int>()
    private val inflight = ConcurrentHashMap.newKeySet<String>()
    private val calls = java.util.ArrayDeque<Long>()
    private val asked = AtomicLong(); private val answered = AtomicLong(); private val unparsed = AtomicLong(); private val noAnswer = AtomicLong()
    private val noMeta = AtomicLong(); private val budget = AtomicLong()
    private val exec = com.lifecyclebot.util.AppDispatchers.lowPriorityResearch

    /** PumpFunWS create frame: the launch's name and symbol. */
    fun onCreate9230(mint: String, name: String, symbol: String) {
        if (mint.isBlank()) return
        if (meta.size >= META_MAX) meta.clear()
        meta[mint] = name.take(48) to symbol.take(16)
        TickerOrigin9570.onCreate9570(mint, symbol)   // V5.0.9570 — was this ticker new? (HunterCoins9570 rows)
        CopyLaunch9844.onCreate9844(mint, symbol, System.currentTimeMillis())   // V5.0.9844 (R306, R307) — its copy row
    }

    /** Pure: the grade (0-100) in an answer, or null. Reads `"grade": 72`, `"grade":"72"`, a fenced or prose-wrapped JSON. */
    fun parse9230(text: String?): Int? {
        val m = com.lifecyclebot.engine.Rx9764.of("\"?grade\"?\\s*[:=]\\s*\"?([0-9]{1,3})", RegexOption.IGNORE_CASE).find(text ?: return null) ?: return null
        return m.groupValues[1].toIntOrNull()?.takeIf { it in 0..100 }
    }

    /** Pure: the user prompt for a launch. */
    fun prompt9230(name: String, symbol: String, facts: LaunchFacts8840.Facts?, dev: Triple<Int, Int, Int>?, ageS: Long): String = buildString {
        append("Launch: name=\"").append(name).append("\" ticker=\"").append(symbol).append("\" age_s=").append(ageS).append('\n')
        if (facts != null) {
            fun f(k: String, v: Double) { if (v.isFinite()) append(k).append('=').append("%.2f".format(java.util.Locale.US, v)).append("; ") }
            append("chain: unique_buyers=").append(facts.uniqueBuyers).append("; prints=").append(facts.prints).append("; ")
            f("top1_pct", facts.top1Pct); f("top5_pct", facts.top5Pct); f("bundle_pct", facts.bundlePct); f("sniper_pct", facts.sniperPct)
            f("dev_held_pct", facts.devHeldPct); f("dev_sold_frac", facts.devSoldFrac); append('\n')
        }
        if (dev != null) append("creator: prior_launches=").append(dev.first).append(" prior_runners=").append(dev.second).append(" prior_dumps=").append(dev.third).append('\n')
        append("Answer ONLY JSON: {\"grade\": 0-100, \"archetype\": \"<2 words>\", \"flags\": [\"<short>\"], \"why\": \"<12 words>\"}")
    }

    /** RunnerHunter9230 (first cap): ask in the background when budget allows; never blocks. */
    fun request9230(mint: String, bornMs: Long) {
        if (grades.containsKey(mint) || !inflight.add(mint)) return
        val nm = meta[mint]
        if (nm == null) { noMeta.incrementAndGet(); inflight.remove(mint); return }
        val now = System.currentTimeMillis()
        synchronized(calls) {
            while (calls.isNotEmpty() && now - calls.first() > 3_600_000L) calls.removeFirst()
            if (calls.size >= MAX_PER_HOUR_9230) { budget.incrementAndGet(); inflight.remove(mint); return }
            calls.addLast(now)
        }
        asked.incrementAndGet()
        val snap = try { LaunchFacts8840.snapshot8840(mint) } catch (_: Throwable) { null }
        val user = prompt9230(nm.first, nm.second, snap?.first, snap?.second, (now - bornMs) / 1000L)
        try {
            exec.execute {
                try {
                    val text = com.lifecyclebot.network.KeylessLlmClient.runChat(SYSTEM_9230, user, 140)
                    val g = parse9230(text)
                    when {
                        g != null -> { if (grades.size > META_MAX) grades.clear(); grades[mint] = g; answered.incrementAndGet() }
                        text.isNullOrBlank() -> noAnswer.incrementAndGet()
                        else -> unparsed.incrementAndGet()
                    }
                } catch (_: Throwable) { noAnswer.incrementAndGet() } finally { inflight.remove(mint) }
            }
        } catch (_: Throwable) { inflight.remove(mint) }
    }

    fun grade9230(mint: String): Int? = grades[mint]

    // the grade's own record: (grade, pick net) pairs
    private val book = java.util.ArrayDeque<DoubleArray>()
    @Volatile private var adoptedMedian = Double.NaN

    /** RunnerHunter9230: a pick's grade and outcome, when both exist. */
    internal fun note9230(grade: Int?, net: Double) {
        if (grade == null || !net.isFinite()) return
        synchronized(book) {
            book.addLast(doubleArrayOf(grade.toDouble(), net))
            while (book.size > 2_000) book.removeFirst()
            adoptedMedian = adopt9230(book.toList()) ?: Double.NaN
        }
    }

    /** Pure: the median grade to filter at when the record proves the upper half beats the lower (n >= [ADOPT_N_9230]), else null. */
    fun adopt9230(rows: List<DoubleArray>): Double? {
        if (rows.size < ADOPT_N_9230) return null
        val med = rows.map { it[0] }.sorted()[rows.size / 2]
        val hi = rows.filter { it[0] >= med }.map { it[1] }; val lo = rows.filter { it[0] < med }.map { it[1] }
        if (hi.size < 30 || lo.size < 30) return null
        fun mse(x: List<Double>): Pair<Double, Double> { val m = x.average(); return m to x.sumOf { (it - m) * (it - m) } / (x.size - 1) / x.size }
        val (mh, vh) = mse(hi); val (ml, vl) = mse(lo)
        return med.takeIf { mh - ml > 2.0 * kotlin.math.sqrt(vh + vl) }
    }

    fun llmAdopted9230(): Boolean = adoptedMedian.isFinite()

    /** RunnerHunter9230: does the adopted grade filter refuse [mint]'s pick? (Never before adoption, never without a grade.) */
    fun filters9230(mint: String): Boolean {
        val med = adoptedMedian
        if (!med.isFinite()) return false
        val g = grades[mint] ?: return false
        return g < med
    }

    fun line9230(): String = "runnerLlm9230[asked=${asked.get()} answered=${answered.get()} unparsed=${unparsed.get()} noAnswer=${noAnswer.get()} " +
        "noName=${noMeta.get()} overBudget=${budget.get()} graded=${synchronized(book) { book.size }} adopted=${if (llmAdopted9230()) "median>=${adoptedMedian.toInt()}" else "no"}]"
}
