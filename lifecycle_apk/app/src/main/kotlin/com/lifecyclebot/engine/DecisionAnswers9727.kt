package com.lifecyclebot.engine

/**
 * V5.0.9727 §ONE_ANSWER_PER_METRIC_PER_DECISION. Owner, 24 December: "one answer for the same metric should answer all
 * subsequent questions on the same metric in that decision."
 *
 * Counted on the production calls of one three-lane decision: the coin's birth was resolved 116 times (280 at most), its
 * playbook input key 265 times, its market cap 86 times, its whole feature frame 12 times and its life stage 17 times. Each asked every source again, and two gates of one decision could
 * be told two different things. The first answer now serves the rest of the decision, on the thread that decides.
 *
 * It ends with the decision. It starts afresh when a stage of the pass ends (that is where new market data is applied), after
 * a timed provider read, and after [INSTANT_MS], so a pass that waited never acts on what it knew before the wait. "Unknown"
 * is an answer for that same instant only. Prices, quotes, balances and stops are never kept here.
 */
object DecisionAnswers9727 {
    enum class Metric { BIRTH, INPUT_KEY, MCAP_SUPPLY, FEATURES, STAGE, ENTRY_FLOW, STAGE_ON_FLOW, OBSERVATION, PLAN_BARS, ENTRY_BARS }

    const val INSTANT_MS = 1_000L
    private object Unknown

    private class Sheet(val mint: String) {
        var openedNs = System.nanoTime()
        val answers = arrayOfNulls<Any>(Metric.values().size)
        val subjects = arrayOfNulls<Any>(Metric.values().size)
        val stamps = LongArray(Metric.values().size)
        val clocks = LongArray(Metric.values().size)
        fun renew() { openedNs = System.nanoTime(); answers.fill(null); subjects.fill(null) }
    }

    private val local = ThreadLocal<Sheet?>()
    private val asked = java.util.concurrent.atomic.AtomicLong(0L)
    private val served = java.util.concurrent.atomic.AtomicLong(0L)

    /** One decision on [mint]. A decision step called inside another on the same coin joins it. */
    fun <R> decide(mint: String, body: () -> R): R {
        val outer = local.get()
        if (mint.isBlank() || outer?.mint == mint) return body()
        local.set(Sheet(mint))
        try { return body() } finally { if (outer == null) local.remove() else local.set(outer) }
    }

    /** New evidence was applied or waited for on this thread: the next question is asked again. */
    fun renew() { local.get()?.renew() }

    /**
     * [metric] of [mint] in this decision; [ask] runs once. [subject]: the object the answer was read from; [stamp]: its
     * newest fact (a price written to the row, a position opened); [atMs]: the moment asked about. An answer from another
     * subject or stamp, or from more than [INSTANT_MS] away, is not this one.
     */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> of(metric: Metric, mint: String, subject: Any? = null, stamp: Long = 0L, atMs: Long = 0L, ask: () -> T?): T? {
        val sheet = local.get()
        if (sheet == null || sheet.mint != mint) return ask()
        if (System.nanoTime() - sheet.openedNs > INSTANT_MS * 1_000_000L) sheet.renew()
        val i = metric.ordinal
        val held = sheet.answers[i]
        if (held != null && sheet.subjects[i] === subject && sheet.stamps[i] == stamp &&
            kotlin.math.abs(sheet.clocks[i] - atMs) <= INSTANT_MS) { served.incrementAndGet(); return if (held === Unknown) null else held as T }
        val opened = sheet.openedNs
        val answer = ask()
        asked.incrementAndGet()
        if (sheet.openedNs == opened) { sheet.answers[i] = answer ?: Unknown; sheet.subjects[i] = subject; sheet.stamps[i] = stamp; sheet.clocks[i] = atMs }
        return answer
    }

    /** (asked, served) since start. */
    internal fun counts(): Pair<Long, Long> = asked.get() to served.get()

    fun statusLine(): String = "decisionAnswers9727{asked=${asked.get()} served=${served.get()}}"
}
