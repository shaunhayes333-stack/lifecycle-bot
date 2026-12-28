package com.lifecyclebot.xstocks

import android.content.Context
import com.lifecyclebot.desks.DeskJournal8802
import com.lifecyclebot.hyperliquid.HlBrain
import com.lifecyclebot.hyperliquid.HlDesk
import com.lifecyclebot.hyperliquid.HlHistory
import com.lifecyclebot.hyperliquid.HlStore
import com.lifecyclebot.perps.PerpsDirection
import com.lifecyclebot.perps.PerpsMarket
import com.lifecyclebot.perps.TokenizedAssetRegistry
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * V5.0.8802 §XSTOCKS_SPOT_DESK — owner, on GPT's audit of 8800: "the stock trader had genuine trading functionality" and
 * retiring it whole (8797) was too broad. Solana xStocks are real tokenized shares, bought and sold with SOL; what was
 * wrong was the trader around them (a "SHORT" that was a SOL -> USDC swap, "3x leverage" that bought three times the
 * tokens, a price that was the underlying's Pyth quote, a hardcoded $10M of liquidity, US-hours-only trading).
 *
 * This desk trades them as what they are — long or flat, 1x, out of the trading wallet:
 *  - universe: every stock / ETF / metal xStock the registry maps to a mint (TokenizedAssetRegistry);
 *  - history: each token's own daily candles on its deepest pool (XsApi.dailyBars), so the record is the instrument held;
 *  - prices and costs: an executable Jupiter round trip every hour at the desk's own size (XsApi.roundTrip): the ask it
 *    pays, the bid it gets, the spread + impact + route fees measured, plus the 0.5 % app fee MarketsLiveExecutor takes
 *    on every spot trade; an unmeasured token is charged [UNMEASURED_COST_SIDE] until quoted;
 *  - the brain: HlBrain, long-only (every family graded as it can actually be held), chosen on the first half of the
 *    history, graded on the second, ARMED only when the second half's mean less one SE is above zero; exposure is
 *    half-Kelly of the weaker half, at most 1 (spot has no leverage);
 *  - 24/7: xStocks trade on Solana around the clock; the measured cost is what the hour's market charges;
 *  - PAPER always trades the blend (USD book); LIVE only when the owner's switch is on, the wallet exists, the brain is
 *    ARMED and no stop has fired. Live orders are MarketsLiveExecutor's proof routes: a position opens canonically only on
 *    the token delta of its own transaction, and closes on that transaction's SOL proceeds; every fill also reaches the
 *    desk's trade book (DeskJournal8802). A position is sized when it opens and sold whole when its weight goes to zero.
 *
 * V5.0.9842 §EACH_XSTOCK_ARMS_ON_ITS_OWN_HISTORY (R301) — owner, 29 Dec 2026: "it also used to trade sol xstocks and other
 * stocks and stopped". Two faults kept every xStock out since 1 Dec (5.0.9133): the desk ran only while ARMED or while the
 * phone was charging with the loop under 5 s (EngineBudget9133), and only its daily evaluation could arm it, so it never ran
 * and never armed (5.0.9833 report: gecko ok=0 fail=0, quotes ok=0, history=0d, xsDesk ran=0 skipped=6); and ARMED was one
 * flag for one blended book over all ~35 tokens, so no single xStock could arm on its own record. Now the desk is a live
 * learner (EngineBudget9133.LIVE_LEARNERS_9171: it arms only by running), and every xStock is evaluated on ITS OWN panel:
 * HlBrain's families chosen on the first half of that token's own history (its own pool bars, the share's before them),
 * graded on the second, armed when its own second half holds >= 120 days with mean less one SE above zero; its weight and
 * its half-Kelly exposure are its own. Each coin's verdict is kept across a restart. Live opens only armed coins.
 */
object XsDesk {
    private const val TICK_MS = 60_000L
    private const val QUOTE_EVERY_MS = 60L * 60_000L
    private const val RISK_EVERY_MS = 5L * 60_000L
    private const val DAY_MS = 86_400_000L
    private const val SETTLE_MS = 10L * 60_000L
    private const val HISTORY_DAYS = 420
    private const val MIN_LISTED_DAYS = 60
    private const val POOL_REFRESH_DAYS = 7L
    private const val CALL_GAP_MS = 2_500L
    private const val QUOTE_MAX_AGE_MS = 24L * 60L * 60_000L
    private const val MARK_MAX_AGE_MS = 3L * 60L * 60_000L
    private const val PAPER_START_USD = 1_000.0
    private const val APP_FEE_SIDE = 0.005
    private const val UNMEASURED_COST_SIDE = 0.02
    private const val MIN_LIVE_SOL = 0.02
    private const val LANE = "XSTOCKS"
    private const val FILE = "xs_desk_8802.json"

    data class Sym(val symbol: String, val mint: String, val market: PerpsMarket) { val coin: String get() = "xs:$symbol" }

    @Volatile private var app: Context? = null
    private val started = AtomicBoolean(false)
    private val lock = Any()

    private val pools = ConcurrentHashMap<String, Pair<String, Long>>()      // symbol -> (pool, day read)
    private val mints = ConcurrentHashMap<String, XsApi.MintInfo>()
    private val quotes = ConcurrentHashMap<String, XsApi.RoundTrip>()
    private val histories = ConcurrentHashMap<String, HlHistory>()
    @Volatile private var universe: List<Sym> = emptyList()
    @Volatile private var excluded: Map<String, String> = emptyMap()
    /**
     * V5.0.9842 (R301) — one xStock's own verdict: armed on its own history, its weight today in [0, 1] and its own half-Kelly
     * exposure (at most 1, spot); [days] / [testMeanPct] / [testSePct] are its own panel and second half.
     */
    internal data class CoinEval9842(val armed: Boolean, val target: Double, val exposure: Double, val days: Int,
                                     val testDays: Int, val testMeanPct: Double, val testSePct: Double, val families: String)
    @Volatile private var coinEvals9842: Map<String, CoinEval9842> = emptyMap()
    /** V5.0.9133 / 9842 — any xStock is armed on its own record, or the desk holds a live xStock. */
    internal fun armed9133(): Boolean = coinEvals9842.values.any { it.armed } || heldSymbols().isNotEmpty()
    @Volatile private var panelSyms: List<String> = emptyList()
    /** Every evaluated coin's weight today (paper trades them all); live opens only the armed ones ([liveTargets9842]). */
    @Volatile private var targets: Map<String, Double> = emptyMap()
    @Volatile private var lastEvalDay = -1L
    // V5.0.8810 — a day whose history reads went unanswered is asked again, not marked evaluated (8809: every stock
    // NO_HISTORY for the day after 34 of 36 reads were refused locally).
    @Volatile private var historyRetryAt8810 = 0L
    @Volatile private var historyUnanswered8810 = 0
    @Volatile private var historyPasses8810 = 0
    @Volatile private var unansweredSymbols8961: Set<String> = emptySet()
    private var panelDay8961 = -1L
    private var evaluatedSymbols8961: Set<String> = emptySet()
    @Volatile private var pocketResearchLine8961 = "xsPockets8961[researchOnly=true notRun noLiveAuthority]"
    private var researchPanel8961: HlBrain.Panel? = null
    private var researchCostSymbols8961: Set<String> = emptySet()
    private var researchNextAttempt8961 = 0L
    private var researchFailed8961 = false
    private const val HISTORY_RETRY_MS_8810 = 10L * 60_000L
    private const val HISTORY_DEADLINE_MS_8810 = 6L * 60L * 60_000L
    @Volatile private var quotesAt = 0L
    @Volatile private var riskAt = 0L

    // paper book (USD; units are raw / 10^decimals of each token)
    private var paperCash = PAPER_START_USD
    private val paperUnits = HashMap<String, Double>()
    private val paperDays = ArrayList<Pair<Long, Double>>()

    // live (SOL)
    @Volatile private var killed = false
    @Volatile private var killReason = ""
    @Volatile private var realisedSol = 0.0
    @Volatile private var liveDay = -1L
    @Volatile private var dayStartNav = Double.NaN
    @Volatile private var peakNav = Double.NaN
    @Volatile private var lastNav = Double.NaN
    @Volatile private var lastLive = "-"
    private val orderLog = ArrayDeque<String>()
    @Volatile private var status = "not started"

    fun ensureStarted(ctx: Context) {
        app = ctx.applicationContext
        if (!started.compareAndSet(false, true)) return
        try { DeskJournal8802.init(ctx.applicationContext.filesDir) } catch (_: Throwable) {}
        val t = Thread({
            restore()
            var running = true
            while (running) {
                try { tick(System.currentTimeMillis()) } catch (e: Throwable) { status = "tick error ${e.javaClass.simpleName}" }
                try { Thread.sleep(TICK_MS) } catch (_: InterruptedException) { running = false }
            }
        }, "xs-desk-8802")
        t.isDaemon = true
        t.priority = Thread.MIN_PRIORITY
        t.start()
    }

    private fun epochDay(ms: Long): Long = Math.floorDiv(ms, DAY_MS)
    private fun sleepQuietly(ms: Long) { try { Thread.sleep(ms) } catch (_: InterruptedException) {} }
    private fun cfg(): XsSettings.Config? = app?.let { XsSettings.read(it) }
    private fun solUsd(): Double? = try { com.lifecyclebot.engine.SolUsd8418.liveOrNull() } catch (_: Throwable) { null }
    private fun hasWallet(): Boolean = try { com.lifecyclebot.engine.WalletManager.getWallet() != null } catch (_: Throwable) { false }

    /** Pure: the tradeable xStocks of [markets]: stocks and metals the registry maps to a mint, one per mint. */
    internal fun universeOf(markets: List<PerpsMarket>, mintFor: (String) -> String?): List<Sym> =
        markets.filter { it.isStock || it.isMetal }.mapNotNull { m -> mintFor(m.symbol)?.let { Sym(m.symbol, it, m) } }.distinctBy { it.mint }

    private fun tick(now: Long) {
        if (universe.isEmpty()) universe = universeOf(PerpsMarket.values().toList()) { TokenizedAssetRegistry.mintFor(it) }
        val today = epochDay(now)
        serviceLiveRisk8957()
        // V5.0.9133 / 9842 (R301) — the desk is a live learner (EngineBudget9133.LIVE_LEARNERS_9171): it runs on its schedule and
        //    is held back only under HARD / CRITICAL memory pressure; live risk ran above
        if (!com.lifecyclebot.engine.EngineBudget9133.mayRun9133("xsDesk")) {
            status = "held: engineBudget9133 (memory pressure HARD/CRITICAL)"
            return
        }
        if (now - quotesAt >= QUOTE_EVERY_MS) refreshQuotes(now)
        if (today != lastEvalDay && now - today * DAY_MS >= SETTLE_MS && now >= historyRetryAt8810) daily(now, today)
        retryPocketResearch8961()
        synchronized(lock) { paperDay(today) }
        serviceLiveRisk8957()
        status = "ok"
    }

    /** History/quote sweeps can take minutes. Service held risk between reads, using the actual current clock. */
    private fun serviceLiveRisk8957() {
        val now = System.currentTimeMillis()
        if (now - riskAt < RISK_EVERY_MS) return
        liveRisk(now, epochDay(now))
    }

    // ── data ──

    private fun probeLamports(): Long {
        val budget = cfg()?.budgetSol?.takeIf { it > 0.0 } ?: XsSettings.DEFAULT_BUDGET_SOL
        return (maxOf(0.05, budget * 0.25) * 1e9).toLong()       // a typical position of the desk
    }

    private fun refreshQuotes(now: Long) {
        val held = heldSymbols()
        val want = universe.filter { panelSyms.isEmpty() || it.symbol in panelSyms || targets.containsKey(it.symbol) || it.symbol in held }
        val lamports = probeLamports()
        for (s in want.sortedByDescending { it.symbol in held }) {
            if (mints[s.symbol] == null) XsApi.mintInfo(s.mint)?.let { mints[s.symbol] = it }
            XsApi.roundTrip(s.mint, lamports)?.let { quotes[s.symbol] = it }
            serviceLiveRisk8957()
            sleepQuietly(CALL_GAP_MS)
        }
        quotesAt = now
    }

    /** Pure: one side's cost of [symbol]: the measured half round trip (when fresh) plus the app fee. */
    internal fun costSideOf(q: XsApi.RoundTrip?, nowMs: Long): Double {
        val measured = q?.takeIf { nowMs - it.atMs in 0L..QUOTE_MAX_AGE_MS }?.costSide?.takeIf { it.isFinite() }
        return (measured ?: UNMEASURED_COST_SIDE) + APP_FEE_SIDE
    }

    private fun costSide(symbol: String): Double = costSideOf(quotes[symbol], System.currentTimeMillis())

    private fun history(s: Sym): HlHistory = histories.getOrPut(s.symbol) { app?.filesDir?.let { HlStore.load(it, s.coin) } ?: HlHistory(s.coin) }

    /** Brings [h] up to yesterday; false when a read went unanswered (true when current, or answered even if empty). */
    private fun fillBars(s: Sym, h: HlHistory, today: Long): Boolean {
        if (h.lastBarDay() >= today - 1) return true
        val cached = pools[s.symbol]
        val pool = if (cached != null && today - cached.second < POOL_REFRESH_DAYS) cached.first else {
            sleepQuietly(CALL_GAP_MS)
            val found = XsApi.poolsOrNull8810(s.mint)
            if (found == null && cached == null) return false                                         // unanswered, nothing known
            found?.firstOrNull()?.address?.also { pools[s.symbol] = it to today } ?: cached?.first ?: return true   // answered: no pool
        }
        sleepQuietly(CALL_GAP_MS)
        val bars = XsApi.dailyBarsOrNull8810(pool, s.mint) ?: return false
        for ((d, b) in bars) if (d < today) h.bars[d] = b      // a day still trading is not a bar
        return true
    }

    /** V5.0.8930 — the panel's copy of [s]'s history: a stock's own bars with its share's before them; the stored [h] unchanged. */
    private fun panelHistory8930(s: Sym, h: HlHistory, today: Long): HlHistory {
        if (!s.market.isStock) return h
        val fromDay = today - 1 - HISTORY_DAYS + 1
        val bars = try { XsUnderlying8930.panelBars8930(s.symbol, h.bars, fromDay, today) } catch (_: Throwable) { h.bars }
        if (bars === h.bars) return h
        sleepQuietly(CALL_GAP_MS)
        return HlHistory(h.coin).also { it.bars.putAll(bars) }
    }

    /** Pure (V5.0.8810): ask the day's history again (not evaluate) when reads went unanswered and the deadline is ahead. */
    internal fun historyRetry8810(unanswered: Int, sinceMidnightMs: Long): Boolean = unanswered > 0 && sinceMidnightMs < HISTORY_DEADLINE_MS_8810

    /** Pure (R301): one token's own evaluation as its verdict; an evaluation that could not run is unarmed and flat. */
    internal fun coinEvalOf9842(ev: HlBrain.Evaluation?): CoinEval9842 {
        if (ev == null) return CoinEval9842(false, 0.0, 0.0, 0, 0, Double.NaN, Double.NaN, "-")
        val w = ev.targets.firstOrNull()?.takeIf { it.isFinite() }?.coerceIn(0.0, 1.0) ?: 0.0
        return CoinEval9842(ev.armed, w, ev.leverage.coerceIn(0.0, 1.0), ev.days, ev.test?.days ?: 0,
            ev.test?.meanPct ?: Double.NaN, ev.test?.sePct ?: Double.NaN,
            ev.blend.keys.joinToString("+") { it.id }.ifBlank { "-" })
    }

    /**
     * Pure (R301): the desk's book from each coin's own weight: every coin wanting a position shares the budget equally,
     * each at its own weight (paper). The budget split is capital, not evidence: no coin's verdict reads another's.
     */
    internal fun targetsOf9842(evals: Map<String, CoinEval9842>): Map<String, Double> {
        val wanting = evals.filterValues { it.target > 0.0 }
        if (wanting.isEmpty()) return emptyMap()
        return wanting.mapValues { (_, e) -> e.target / wanting.size }
    }

    /** Pure (R301): the live book: only coins armed on their own record, each at its own weight and its own exposure. */
    internal fun liveTargets9842(evals: Map<String, CoinEval9842>): Map<String, Double> {
        val armed = evals.filterValues { it.armed && it.target > 0.0 && it.exposure > 0.0 }
        if (armed.isEmpty()) return emptyMap()
        return armed.mapValues { (_, e) -> e.target * e.exposure / armed.size }
    }

    private fun daily(now: Long, today: Long) {
        val dir = app?.filesDir
        val ready = ArrayList<HlHistory>()
        val excl = LinkedHashMap<String, String>()
        val unansweredSyms = linkedSetOf<String>()
        var unanswered = 0
        for ((i, s) in universe.withIndex()) {
            serviceLiveRisk8957()
            status = "loading history ${i + 1}/${universe.size}"   // V5.0.8805
            val h = history(s)
            val answered = fillBars(s, h, today)
            if (!answered) { unanswered++; unansweredSyms.add(s.symbol) }
            h.trim(today - HISTORY_DAYS - 30)
            if (dir != null) HlStore.save(dir, h)
            // V5.0.8930 — listed on the token's own bars; graded on them with the share's history before them (XsUnderlying8930)
            if (answered && h.bars.size >= MIN_LISTED_DAYS) ready.add(panelHistory8930(s, h, today))
            else excl[s.symbol] = if (!answered) "HISTORY_UNANSWERED" else if (h.bars.isEmpty()) "NO_HISTORY" else "TOO_NEW_${h.bars.size}d"
        }
        unansweredSymbols8961 = unansweredSyms
        excluded = excl
        historyUnanswered8810 = unanswered
        historyPasses8810++
        // A provider outage on startup is not a completed daily evaluation. Keep retrying after the six-hour deadline.
        if (ready.isEmpty()) { historyRetryAt8810 = System.currentTimeMillis() + HISTORY_RETRY_MS_8810; return }
        // Evaluate the current instruments even when another provider read is unanswered.
        // Keep the incomplete pass retryable; it must not seal the whole desk until tomorrow.
        if (unanswered == 0) { lastEvalDay = today; historyPasses8810 = 0 }
        else historyRetryAt8810 = System.currentTimeMillis() + HISTORY_RETRY_MS_8810
        val readySymbols = ready.map { it.coin.removePrefix("xs:") }.toSet()
        if (!XsRecovery8961.needsEvaluation(today, readySymbols, panelDay8961, evaluatedSymbols8961)) return
        val panel = HlDesk.panelOf(ready, today - 1, HISTORY_DAYS) { coin -> costSide(coin.removePrefix("xs:")) }
        // V5.0.9842 (R301) — each xStock on its own panel: its own families, its own halves, its own arming and exposure. The
        //    blended book over every token (one ARMED flag for all of them) is removed; the full panel remains for research only.
        val evals = LinkedHashMap<String, CoinEval9842>()
        for (h in ready) {
            serviceLiveRisk8957()
            val sym = h.coin.removePrefix("xs:")
            val own = HlDesk.panelOf(listOf(h), today - 1, HISTORY_DAYS) { costSide(sym) }
            evals[sym] = coinEvalOf9842(try { HlBrain.evaluate(own, 1.0, longOnly = true) } catch (_: Throwable) { null })
        }
        coinEvals9842 = evals
        panelSyms = evals.keys.toList()
        targets = targetsOf9842(evals)
        panelDay8961 = today
        evaluatedSymbols8961 = readySymbols
        synchronized(lock) { paperRebalance(now) }
        liveRebalance("DAILY", now)
        save()
        researchPockets8961(panel)
    }

    /** Research is refreshed with an actual changed daily panel; it never changes targets or the live gate. */
    private fun researchPockets8961(panel: HlBrain.Panel) {
        researchPanel8961 = panel
        researchCostSymbols8961 = freshResearchCosts8961(panel, System.currentTimeMillis())
        researchNextAttempt8961 = System.currentTimeMillis() + HISTORY_RETRY_MS_8810
        researchFailed8961 = true
        try {
            val report = XsPocketResearch8961.analyze(panel, quotes.mapValues { it.value.atMs }, universe.size,
                System.currentTimeMillis(), betweenChunks = { serviceLiveRisk8957() })
            pocketResearchLine8961 = report.summary()
            researchFailed8961 = false
            app?.filesDir?.let { dir ->
                val file = File(dir, "xs_pockets_8961.json")
                val tmp = File(file.path + ".tmp")
                tmp.writeText(report.json().put("summary", pocketResearchLine8961).toString())
                if (!tmp.renameTo(file)) { pocketResearchLine8961 += " persistFailed"; researchFailed8961 = true }
            }
        } catch (e: Exception) {
            researchFailed8961 = true
            pocketResearchLine8961 = "xsPockets8961[researchOnly=true failed=${e.javaClass.simpleName} noLiveAuthority]"
        }
    }

    private fun freshResearchCosts8961(panel: HlBrain.Panel, now: Long): Set<String> =
        panel.coins.map { it.removePrefix("xs:") }.filterTo(linkedSetOf()) { symbol ->
            quotes[symbol]?.let { now - it.atMs in 0L..QUOTE_MAX_AGE_MS && it.costSide.isFinite() } == true
        }

    /** A newly answered quote or a failed analysis retries research, independently of all trading/rebalance clocks. */
    private fun retryPocketResearch8961() {
        val p = researchPanel8961 ?: return
        val now = System.currentTimeMillis()
        if (!XsRecovery8961.researchDue(now, researchNextAttempt8961, researchFailed8961,
                researchCostSymbols8961, freshResearchCosts8961(p, now))) return
        val currentCosts = DoubleArray(p.coins.size) { costSide(p.coins[it].removePrefix("xs:")) }
        researchPockets8961(HlBrain.Panel(p.coins, p.firstDay, p.close, p.volUsd, p.funding, p.oiUsd, p.premium, currentCosts))
    }

    // ── marks ──

    /** Pure: [symbol]'s USD mark per unit: the fresh quote's mid, else the last daily close. */
    internal fun markOf(q: XsApi.RoundTrip?, decimals: Int?, solUsd: Double?, lastClose: Double?, nowMs: Long): Double {
        if (q != null && decimals != null && solUsd != null && solUsd > 0.0 && nowMs - q.atMs in 0L..MARK_MAX_AGE_MS) {
            val mid = (q.askUsd(decimals, solUsd) + q.bidUsd(decimals, solUsd)) / 2.0
            if (mid.isFinite() && mid > 0.0) return mid
        }
        return lastClose?.takeIf { it > 0.0 } ?: Double.NaN
    }

    private fun mark(symbol: String): Double {
        val h = histories[symbol]
        val close = h?.bars?.lastEntry()?.value?.get(3)
        return markOf(quotes[symbol], mints[symbol]?.decimals, solUsd(), close, System.currentTimeMillis())
    }

    // ── paper ──

    private fun paperEquity(): Double = paperCash + paperUnits.entries.sumOf { (s, u) -> mark(s).let { if (it.isFinite()) u * it else 0.0 } }

    private fun paperRebalance(now: Long) {
        val eq = paperEquity()
        if (!(eq > 0.0)) return
        // Keep unanswered holdings in place; only their remaining equity may be assigned to the answered panel.
        val parked = paperUnits.filterKeys { it in unansweredSymbols8961 }.entries.sumOf { (s, units) ->
            val price = mark(s)
            if (!price.isFinite()) return
            units * price
        }
        val available = (eq - parked).coerceAtLeast(0.0)
        val exposure = 1.0   // V5.0.9842 — paper holds each coin at its own weight; live sizes by each coin's own exposure
        for (s in XsRecovery8961.rebalanceSymbols(targets.keys, paperUnits.keys, unansweredSymbols8961)) {
            val m = mark(s)
            if (!m.isFinite()) continue
            val cur = (paperUnits[s] ?: 0.0) * m
            val want = (targets[s] ?: 0.0) * available * exposure
            val delta = want - cur
            if (abs(delta) < 1.0) continue                                     // under a dollar: not worth a swap
            val fee = abs(delta) * costSide(s)
            paperCash -= delta + fee
            val units = (paperUnits[s] ?: 0.0) + delta / m
            if (abs(units * m) < 0.01) paperUnits.remove(s) else paperUnits[s] = units
            try { DeskJournal8802.record(DeskJournal8802.Fill(now, "XSTOCKS", "PAPER", s, delta / m, m, fee, "DAILY")) } catch (_: Throwable) {}
        }
    }

    private fun paperDay(today: Long) {
        if (paperDays.isEmpty() || paperDays.last().first != today) {
            val eq = paperEquity()
            if (eq > 0.0) { paperDays.add(today to eq); while (paperDays.size > 400) paperDays.removeAt(0) }
        }
    }

    private fun paperReturns(): DoubleArray =
        if (paperDays.size < 2) DoubleArray(0) else DoubleArray(paperDays.size - 1) { i -> paperDays[i + 1].second / paperDays[i].second - 1.0 }

    // ── live ──

    private fun livePositions(): List<com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Position> = try {
        com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.openPositions().filter { it.lane == LANE && it.mode == "live" }
    } catch (_: Throwable) { emptyList() }

    private fun heldSymbols(): Set<String> = livePositions().map { it.symbol }.toSet()

    /** Pure: why live may not trade now, or null. */
    internal fun liveGate(settingsRefusal: String?, armed: Boolean, killed: Boolean): String? = when {
        settingsRefusal != null -> settingsRefusal
        killed -> "STOP_HIT_SWITCH_LIVE_OFF_AND_ON"
        !armed -> "BRAIN_NOT_ARMED"
        else -> null
    }

    internal data class RebalanceActions8961(val closeSymbols: Set<String>, val entryRefusal: String?) {
        val mayOpen: Boolean get() = entryRefusal == null
    }

    /** Losing entry support cannot strand an answered zero-target holding. Unknown history is still a wait. */
    internal fun rebalanceActions8961(settingsRefusal: String?, evaluated: Boolean, armed: Boolean, killed: Boolean,
                                     targets: Map<String, Double>, held: Set<String>, unanswered: Set<String>): RebalanceActions8961 {
        if (settingsRefusal != null || !evaluated)
            return RebalanceActions8961(emptySet(), settingsRefusal ?: "NO_EVALUATION")
        val answered = XsRecovery8961.rebalanceSymbols(targets.keys, held, unanswered)
        val close = held.filterTo(linkedSetOf()) { it in answered && (targets[it] ?: 0.0) <= 0.0 }
        return RebalanceActions8961(close, liveGate(null, armed, killed))
    }

    /** Pure: which stop (if any) [nav] breaks against the day's start and the peak. */
    internal fun stopHit(nav: Double, dayStart: Double, peak: Double, dailyStopPct: Double, maxDrawdownPct: Double): String? = when {
        !(nav > 0.0) -> null
        dayStart > 0.0 && nav < dayStart * (1.0 - dailyStopPct / 100.0) -> "DAILY_STOP"
        peak > 0.0 && nav < peak * (1.0 - maxDrawdownPct / 100.0) -> "DRAWDOWN_STOP"
        else -> null
    }

    /** Pure: the SOL each target gets to open with: weight x exposure x budget, none under [MIN_LIVE_SOL]. */
    internal fun openSizes(targets: Map<String, Double>, exposure: Double, budgetSol: Double, held: Set<String>): Map<String, Double> =
        targets.filterKeys { it !in held }.mapValues { (_, w) -> w * exposure.coerceIn(0.0, 1.0) * budgetSol }.filterValues { it >= MIN_LIVE_SOL }

    /** The desk's live value in SOL: budget + realised + what its open positions would sell for now less their cost. */
    private fun nav(budgetSol: Double): Double? {
        val sol = solUsd() ?: return null
        var unrealised = 0.0
        for (p in livePositions()) {
            val bid = quotes[p.symbol]?.takeIf { System.currentTimeMillis() - it.atMs in 0L..MARK_MAX_AGE_MS }?.bidUsd(p.tokenDecimals, sol) ?: return null
            val units = p.remainingQtyRaw.toBigDecimal().movePointLeft(p.tokenDecimals).toDouble()
            unrealised += units * bid / sol - (p.entryCostSol - p.soldCostBasisSol)
        }
        return budgetSol + realisedSol + unrealised
    }

    private fun note(s: String) {
        lastLive = s
        synchronized(orderLog) {
            orderLog.addLast(java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.US).format(java.util.Date()) + " " + s)
            while (orderLog.size > 40) orderLog.removeFirst()
        }
    }

    /** Re-read this desk's own switch after quote/build, including outstanding signed entries in its budget. */
    internal fun maySign9764(symbol: String, mint: String, sizeSol: Double): Boolean {
        val config = cfg() ?: return false
        val gate = liveGate(XsSettings.liveRefusal(config, hasWallet()), coinEvals9842[symbol]?.armed == true, killed)   // R301: this coin's own
        val book = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441
        val opened = book.openPositions().filter { it.lane == LANE && it.mode == "live" }
        val pending = book.pendingEntryLivePositions8418().values.map { id ->
            book.getPosition(id) ?: return false
        }.filter { it.lane == LANE }
        val committed = (opened + pending).distinctBy { it.positionId }
        return XsRecovery8961.maySign9764(gate,
            universe.any { it.symbol == symbol && it.mint == mint } && symbol in liveTargets9842(coinEvals9842) && symbol !in unansweredSymbols8961,
            committed.any { it.mint == mint || it.symbol == symbol }, config.budgetSol,
            committed.sumOf { (it.entryCostSol - it.soldCostBasisSol).coerceAtLeast(0.0) }, sizeSol, MIN_LIVE_SOL)
    }

    private fun open(s: Sym, sizeSol: Double, why: String, now: Long) {
        val sol = solUsd() ?: run { note("$why ${s.symbol}: SOL/USD unknown, no order"); return }
        val ask = quotes[s.symbol]?.let { q -> mints[s.symbol]?.let { q.askUsd(it.decimals, sol) } } ?: Double.NaN
        if (!ask.isFinite()) { note("$why ${s.symbol}: no executable quote, no order"); return }
        val id = "XS8802:${s.symbol}:$now"
        val fill = try {
            kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                com.lifecyclebot.perps.MarketsLiveExecutor.executeLiveTradeProof6486(id, s.market, PerpsDirection.LONG, sizeSol, 1.0, ask, LANE)
            }
        } catch (e: Throwable) { note("$why BUY ${s.symbol}: ${e.javaClass.simpleName}"); return }
        if (!fill.confirmed) { note("$why BUY ${s.symbol} ${"%.4f".format(sizeSol)} SOL: ${fill.state} ${fill.reason.take(80)}"); return }
        val units = fill.filledQtyRaw.toBigDecimal().movePointLeft(fill.decimals).toDouble()
        val px = if (units > 0.0) fill.principalSol * sol / units else ask
        note("$why BUY ${s.symbol} ${"%.4f".format(fill.principalSol)} SOL -> ${"%.6g".format(units)} @ \$${"%.4f".format(px)} sig=${fill.signature?.take(12)}")
        try { DeskJournal8802.record(DeskJournal8802.Fill(now, "XSTOCKS", "LIVE", s.symbol, units, px, fill.feeSol * sol, why, fill.signature.orEmpty())) } catch (_: Throwable) {}
    }

    private fun close(p: com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Position, why: String, now: Long) {
        val s = universe.firstOrNull { it.symbol == p.symbol } ?: return
        val r = try {
            kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                com.lifecyclebot.perps.MarketsLiveExecutor.closeLivePositionProof6486(p.positionId, s.market, PerpsDirection.LONG,
                    p.entryCostSol, 1.0, LANE, exitReason = "XS8802_$why", entryTactic = "XS8802")
            }
        } catch (e: Throwable) { note("$why SELL ${p.symbol}: ${e.javaClass.simpleName}"); return }
        if (!r.confirmed) { note("$why SELL ${p.symbol}: ${r.reason.take(80)}"); return }
        val basis = p.entryCostSol - p.soldCostBasisSol
        realisedSol += r.proceedsSol - basis
        val sol = solUsd() ?: 0.0
        val units = r.soldQtyRaw.toBigDecimal().movePointLeft(p.tokenDecimals).toDouble()
        note("$why SELL ${p.symbol} ${"%.6g".format(units)} -> ${"%.4f".format(r.proceedsSol)} SOL (cost ${"%.4f".format(basis)})")
        if (units > 0.0 && sol > 0.0) try {
            DeskJournal8802.record(DeskJournal8802.Fill(now, "XSTOCKS", "LIVE", p.symbol, -units, r.proceedsSol * sol / units, 0.0, why, r.signature.orEmpty()))
        } catch (_: Throwable) {}
        save()
    }

    private fun liveRebalance(why: String, now: Long) {
        val cfg = cfg()
        val evals = coinEvals9842
        val live = liveTargets9842(evals)   // V5.0.9842 (R301) — armed coins only, each on its own record
        val held = livePositions()
        // A held coin closes when its own weight goes to zero (its own evaluation answered); it opens only while armed itself.
        val actions = rebalanceActions8961(XsSettings.liveRefusal(cfg, hasWallet()), evals.isNotEmpty(),
            live.isNotEmpty(), killed, targets, held.map { it.symbol }.toSet(), unansweredSymbols8961)
        for (p in held) if (p.symbol in actions.closeSymbols) close(p, why, now)
        if (!actions.mayOpen || cfg == null) { lastLive = "not opening: ${actions.entryRefusal}"; return }
        // Re-read after closing: failed sells still own their capital and cannot finance a replacement position.
        val retained = livePositions()
        val committed = retained.sumOf { (it.entryCostSol - it.soldCostBasisSol).coerceAtLeast(0.0) }
        val proposed = openSizes(live, 1.0, cfg.budgetSol, retained.map { it.symbol }.toSet())   // exposure is inside each coin's weight
        val sizes = XsRecovery8961.boundOpenSizes(proposed, cfg.budgetSol, committed, MIN_LIVE_SOL)
        for ((sym, size) in sizes) universe.firstOrNull { it.symbol == sym }?.let { open(it, size, why, now) }
        if (sizes.isEmpty()) lastLive = "$why: on target (${held.size} held, ${live.size} armed)"
    }

    private fun liveRisk(now: Long, today: Long) {
        // A stop closes on confirmed fills. Failed sells remain owned and must be retried after the desk is killed.
        if (killed) {
            riskAt = now
            for (p in livePositions()) close(p, killReason.ifBlank { "STOP_RETRY" }, now)
            return
        }
        val cfg = cfg() ?: return
        if (XsSettings.liveRefusal(cfg, hasWallet()) != null) return
        val nav = nav(cfg.budgetSol) ?: return
        riskAt = now
        lastNav = nav
        if (liveDay != today) { liveDay = today; dayStartNav = nav; save() }
        if (!(peakNav >= nav)) { peakNav = nav; save() }
        val hit = stopHit(nav, dayStartNav, peakNav, cfg.dailyStopPct, cfg.maxDrawdownPct) ?: return
        val held = livePositions()
        if (held.isEmpty()) return
        killed = true; killReason = hit
        note("$hit: NAV ${"%.4f".format(nav)} SOL (day start ${"%.4f".format(dayStartNav)}, peak ${"%.4f".format(peakNav)}) -> sell all, live off")
        for (p in held) close(p, hit, now)
        save()
    }

    /** HyperliquidActivity (xStocks section): the owner switched live back on after a stop. */
    fun clearKill() { killed = false; killReason = ""; peakNav = Double.NaN; liveDay = -1L; save() }

    /** HyperliquidActivity: sell every live xStocks position now and switch live off. */
    fun sellAllNow(): String {
        val ctx = app ?: return "not started"
        val cfg = XsSettings.read(ctx) ?: return "settings unreadable"
        XsSettings.write(ctx, cfg.copy(live = false))
        Thread({ val now = System.currentTimeMillis(); for (p in livePositions()) close(p, "SELL_ALL", now) }, "xs-sell-8802").start()
        return "selling ${livePositions().size} xStocks positions; live switched off"
    }

    /** V5.0.8804 — the Markets screen: every open paper and live xStocks position. */
    fun positionRows8804(): List<DeskJournal8802.DeskRow> {
        val rows = ArrayList<DeskJournal8802.DeskRow>()
        synchronized(lock) {
            for ((s, u) in paperUnits) rows.add(DeskJournal8802.DeskRow("XSTOCKS", "PAPER", s, u,
                DeskJournal8802.lot("XSTOCKS", "PAPER", s)?.second ?: Double.NaN, mark(s)))
        }
        val sol = solUsd()
        for (p in livePositions()) {
            val units = p.remainingQtyRaw.toBigDecimal().movePointLeft(p.tokenDecimals).toDouble()
            val avg = if (units > 0.0 && sol != null) (p.entryCostSol - p.soldCostBasisSol) * sol / units else Double.NaN
            rows.add(DeskJournal8802.DeskRow("XSTOCKS", "LIVE", p.symbol, units, avg, mark(p.symbol), "desk:XSTOCKS:${p.positionId}"))
        }
        return rows
    }

    /** V5.0.8804 — the Markets screen's close button on one live xStocks position (sold for SOL now). */
    fun closeLive8804(positionId: String): Boolean {
        val p = livePositions().firstOrNull { it.positionId == positionId } ?: return false
        close(p, "USER", System.currentTimeMillis())
        return livePositions().none { it.positionId == positionId }
    }

    fun isRunning8804(): Boolean = started.get()

    // ── persistence ──

    private fun file(): File? = app?.filesDir?.let { File(it, FILE) }

    private fun save() {
        try {
            val f = file() ?: return
            val o = JSONObject()
            synchronized(lock) {
                o.put("paperCash", paperCash)
                o.put("paperUnits", JSONObject().also { u -> for ((k, v) in paperUnits) u.put(k, v) })
                o.put("paperDays", JSONArray().also { a -> for ((d, e) in paperDays) a.put(JSONArray().put(d).put(e)) })
            }
            o.put("pools", JSONObject().also { p -> for ((k, v) in pools) p.put(k, JSONArray().put(v.first).put(v.second)) })
            // V5.0.9842 (R301) — each coin's own verdict survives a restart (it was lost on every restart, unarmed again)
            o.put("coinEvals9842", JSONObject().also { c -> for ((k, e) in coinEvals9842) c.put(k, JSONArray().put(e.armed).put(e.target)
                .put(e.exposure).put(e.days).put(e.testDays).put(if (e.testMeanPct.isFinite()) e.testMeanPct else 0.0)
                .put(if (e.testSePct.isFinite()) e.testSePct else 0.0).put(e.families)) })
            o.put("killed", killed).put("killReason", killReason).put("realisedSol", realisedSol).put("liveDay", liveDay)
                .put("dayStartNav", if (dayStartNav.isFinite()) dayStartNav else -1.0).put("peakNav", if (peakNav.isFinite()) peakNav else -1.0)
            val tmp = File(f.path + ".tmp")
            tmp.writeText(o.toString())
            tmp.renameTo(f)
        } catch (_: Throwable) {}
    }

    private fun restore() {
        try {
            app?.filesDir?.let { File(it, "xs_pockets_8961.json") }?.takeIf { it.exists() }?.let {
                val old = JSONObject(it.readText())
                pocketResearchLine8961 = old.optString("summary", pocketResearchLine8961) +
                    " restoredAtMs=${old.optLong("atMs", 0L)} needsRefresh"
            }
        } catch (_: Exception) {}
        try {
            val f = file()?.takeIf { it.exists() } ?: return
            val o = JSONObject(f.readText())
            synchronized(lock) {
                paperCash = o.optDouble("paperCash", PAPER_START_USD)
                o.optJSONObject("paperUnits")?.let { u -> for (k in u.keys()) paperUnits[k] = u.getDouble(k) }
                o.optJSONArray("paperDays")?.let { a -> for (i in 0 until a.length()) { val p = a.getJSONArray(i); paperDays.add(p.getLong(0) to p.getDouble(1)) } }
            }
            o.optJSONObject("pools")?.let { p -> for (k in p.keys()) { val v = p.getJSONArray(k); pools[k] = v.getString(0) to v.getLong(1) } }
            o.optJSONObject("coinEvals9842")?.let { c ->
                val evals = LinkedHashMap<String, CoinEval9842>()
                for (k in c.keys()) { val a = c.getJSONArray(k)
                    evals[k] = CoinEval9842(a.getBoolean(0), a.getDouble(1), a.getDouble(2), a.getInt(3), a.getInt(4), a.getDouble(5), a.getDouble(6), a.optString(7, "-")) }
                coinEvals9842 = evals; panelSyms = evals.keys.toList(); targets = targetsOf9842(evals)
            }
            killed = o.optBoolean("killed", false); killReason = o.optString("killReason", "")
            realisedSol = o.optDouble("realisedSol", 0.0); liveDay = o.optLong("liveDay", -1L)
            dayStartNav = o.optDouble("dayStartNav", -1.0).let { if (it > 0.0) it else Double.NaN }
            peakNav = o.optDouble("peakNav", -1.0).let { if (it > 0.0) it else Double.NaN }
        } catch (_: Throwable) {}
    }

    // ── report ──

    private fun line(r: HlBrain.Result?): String = r?.let {
        "n${it.days}d ${"%+.3f".format(it.meanPct)}±${"%.3f".format(it.sePct)}%/d sh${"%.2f".format(it.sharpe)} tot${"%+.1f".format(it.totalPct)}% " +
            "dd${"%.1f".format(it.maxDrawdownPct)}% turn${"%.2f".format(it.turnover)}"
    } ?: "-"

    fun statusLine(): String {
        val evals = coinEvals9842
        val now = System.currentTimeMillis()
        val paper = synchronized(lock) {
            val g = HlBrain.grade("paper", paperReturns())
            "equity\$${"%.2f".format(paperEquity())} days=${paperDays.size} positions=${paperUnits.size}" + (g?.let { " record{${line(it)}}" } ?: "")
        }
        val cfg = cfg()
        val gate = liveGate(XsSettings.liveRefusal(cfg, hasWallet()), evals.values.any { it.armed }, killed)
        val armedLine = evals.entries.filter { it.value.armed }.joinToString(" ") { (k, e) ->
            "$k{test${e.testDays}d ${"%+.3f".format(e.testMeanPct)}±${"%.3f".format(e.testSePct)}%/d exp${"%.2f".format(e.exposure)} w${"%.2f".format(e.target)} ${e.families}}"
        }.ifBlank { "-" }
        val shadowLine = evals.entries.filter { !it.value.armed }.sortedByDescending { it.value.testMeanPct - it.value.testSePct }.take(8)
            .joinToString(" ") { (k, e) -> "$k{${e.days}d test${e.testDays}d ${"%+.3f".format(e.testMeanPct)}±${"%.3f".format(e.testSePct)}}" }.ifBlank { "-" }
        val costs = quotes.entries.sortedBy { it.key }.take(10).joinToString(" ") { (s, q) ->
            "$s=${"%.2f".format(costSideOf(q, now) * 100)}%${if (now - q.atMs > QUOTE_MAX_AGE_MS) "(stale)" else ""}"
        }
        val held = livePositions()
        return "xstocks8802[$status ${XsApi.line()} ${XsUnderlying8930.line8930()} history8810{unanswered=$historyUnanswered8810 passesToday=$historyPasses8810 " +
            "retryInS=${((historyRetryAt8810 - now) / 1000).coerceAtLeast(0)}} universe=${universe.size} graded=${panelSyms.size} excluded{${excluded.entries.take(10).joinToString(" ") { "${it.key}:${it.value}" }}} " +
            "history=${evals.values.maxOfOrNull { it.days } ?: 0}d coinsArmed9842=${evals.values.count { it.armed }}/${evals.size} armed{$armedLine} shadow{$shadowLine} " +
            "targets{${targets.entries.sortedByDescending { it.value }.joinToString(" ") { "${it.key}${"%.0f".format(it.value * 100)}%" }.ifBlank { "flat" }}} " +
            "costSide{${costs.ifBlank { "unquoted" }}} scaledUi{${mints.entries.filter { it.value.multiplier != 1.0 }.joinToString(" ") { "${it.key}x${"%.4f".format(it.value.multiplier)}" }.ifBlank { "none" }}} " +
            "paper{$paper} live{${gate ?: "ON"}${if (killReason.isNotEmpty()) "($killReason)" else ""} held=${held.size}{${held.joinToString(",") { it.symbol }}} " +
            "budget=${cfg?.budgetSol ?: 0.0}SOL nav=${if (lastNav.isFinite()) "%.4f".format(lastNav) else "-"} realised=${"%+.4f".format(realisedSol)}SOL last=${lastLive.take(140)}} " +
            "rule=long or flat, 1x; executable Jupiter round trip + 0.5% app fee per side; history = the token's own pool; each xStock armed on its own history: its own second half >= ${HlBrain.MIN_TEST_DAYS}d and mean - SE > 0 (R301); 24/7] " +
            pocketResearchLine8961
    }

    fun orderLogLines(): List<String> = synchronized(orderLog) { orderLog.toList().asReversed() }
}
