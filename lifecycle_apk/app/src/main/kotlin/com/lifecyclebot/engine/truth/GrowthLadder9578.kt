package com.lifecyclebot.engine.truth

import kotlin.math.ln

/**
 * V5.0.9578 §GROWTH_LADDER (R162). Owner, 14 December Brisbane: "give me something specifically around the $25 starting
 * balance to $1,000,000 target", then "start it but actually make it work!!!! no aggregate data bullshit".
 *
 * $25 to $1,000,000 is 15.29 doublings. The ladder is those doublings as 16 rungs and one rule for the live stake. The rule
 * reads the account's own closes and the coin in hand. It reads no lane record and no average over coins.
 *
 *   rung      k = 0..15, floor $25 x 2^k; rung 15 ends at $1,000,000. A balance under $25 is under the start line.
 *   index     the balance's growth from trading alone: every live close multiplies it by 1 + realised SOL / balance before
 *             the close. A deposit or a withdrawal does not move it.
 *   anchor    the index level full size is measured from: never more than one doubling under the index, never above it.
 *   earned    log2(index / anchor), 0 to 1: the share of a rung the account has climbed by trading since its last low.
 *             It starts at 0. One rung of growth earns 1; any fall gives that share back; a halving returns it to 0.
 *   stake     base + (risk - base) x earned. risk is the risk authority's size for this coin (its own stop and cost, the
 *             balance, the lane cap, pool depth and tradeable cash); base is the sealed executable minimum. The stake is
 *             never above risk and never under base.
 *   depth     on an active pump.fun curve the ladder's lift is cut so the curve's real SOL is at least 4 x this coin's
 *             stake (the owner's yes of 14 December 23:11 to scaling the exit check with the stake). Never under base.
 *
 * So a balance that is not growing buys at the minimum whatever its size, and a balance that is growing buys the risk
 * authority's full size, which scales with the balance: that is the compounding. The rung guard is the same number: a drop
 * shrinks the stake by the share of a rung lost and the bot keeps trading.
 *
 * This file is pure. The $25 and $1,000,000 it holds are the one copy (GrowthObjective9512 reads them here).
 */
object GrowthLadder9578 {
    const val START_USD_9578 = 25.0
    const val GOAL_USD_9578 = 1_000_000.0
    private const val RUNGS_9578 = 16
    /** The rung below rung 0: a balance under the start line. */
    private const val UNDER_START_9578 = -1
    /** Real SOL on an active curve per SOL of stake before the ladder lifts a stake into it. */
    private const val EXIT_DEPTH_MULT_9578 = 4.0
    private const val LEDGER_MAX_9578 = 40
    private const val PENDING_MAX_9578 = 64
    private const val SEEN_MAX_9578 = 32

    /** Pure: the floor of [rung] in USD; the goal for anything above the last rung. */
    fun floorUsd9578(rung: Int): Double =
        if (rung >= RUNGS_9578) GOAL_USD_9578 else START_USD_9578 * Math.pow(2.0, rung.coerceAtLeast(0).toDouble())

    /** Pure: the rung a balance stands on: -1 under $25, 0..15, 16 at the goal. */
    fun rungOf9578(usd: Double): Int {
        if (!usd.isFinite() || usd < START_USD_9578) return UNDER_START_9578
        if (usd >= GOAL_USD_9578) return RUNGS_9578
        return (ln(usd / START_USD_9578) / ln(2.0) + 1e-9).toInt().coerceIn(0, RUNGS_9578 - 1)
    }

    /** Pure: the next floor above a balance on [rung]: $25 from under the start line, the goal from the last rung. */
    fun nextFloorUsd9578(rung: Int): Double = if (rung < 0) START_USD_9578 else floorUsd9578(rung + 1)

    data class Index9578(val idx: Double = 1.0, val anchor: Double = 1.0)

    /** Pure: the index after one live close of [pnlSol] taken from a balance of [equityBeforeSol]. */
    fun step9578(i: Index9578, pnlSol: Double, equityBeforeSol: Double): Index9578 {
        if (!pnlSol.isFinite() || !equityBeforeSol.isFinite() || equityBeforeSol <= 0.0) return i
        val idx = i.idx * (1.0 + pnlSol / equityBeforeSol).coerceAtLeast(1e-6)
        return Index9578(idx, minOf(maxOf(i.anchor, idx / 2.0), idx))
    }

    /** Pure: the share of a rung climbed by trading since the last low, 0 to 1. */
    fun earned9578(i: Index9578): Double =
        if (!(i.idx > 0.0) || !(i.anchor > 0.0)) 0.0 else (ln(i.idx / i.anchor) / ln(2.0)).coerceIn(0.0, 1.0)

    /** Pure: the stake for one coin between [baseSol] and [riskSol]. An unreadable input leaves [riskSol] as it is. */
    fun stake9578(riskSol: Double, baseSol: Double, earned: Double): Double {
        if (!riskSol.isFinite() || riskSol <= 0.0 || !baseSol.isFinite() || baseSol <= 0.0 || !earned.isFinite()) return riskSol
        if (riskSol <= baseSol) return riskSol
        return baseSol + (riskSol - baseSol) * earned.coerceIn(0.0, 1.0)
    }

    /** Pure: [stakeSol] cut so [realSol] of curve is at least 4 x the stake; never under [baseSol]. Unread leaves it. */
    fun depthCut9578(stakeSol: Double, baseSol: Double, realSol: Double?): Double {
        if (realSol == null || !realSol.isFinite() || realSol < 0.0 || !stakeSol.isFinite()) return stakeSol
        if (stakeSol * EXIT_DEPTH_MULT_9578 <= realSol) return stakeSol
        return minOf(stakeSol, maxOf(baseSol, realSol / EXIT_DEPTH_MULT_9578))
    }

    /** One sealed live size: the coin, what the risk authority asked, and what the ladder sealed. */
    data class Seal9578(val atMs: Long, val mint: String, val lane: String, val riskSol: Double, val baseSol: Double,
                        val stakeSol: Double, val earned: Double, val rung: Int, val cut: Boolean)

    /** One closed live trade joined to its seal. [riskPnlSol] is the same close re-netted at the risk authority's size. */
    data class Trade9578(val seal: Seal9578, val closedAtMs: Long, val pnlSol: Double, val riskPnlSol: Double,
                         val balanceUsd: Double, val rungAfter: Int)

    data class RungStat9578(val closes: Int = 0, val wins: Int = 0, val netSol: Double = 0.0)

    data class State9578(
        val index: Index9578 = Index9578(), val closes: Int = 0, val unindexed: Int = 0,
        val equitySol: Double = Double.NaN, val solUsd: Double = Double.NaN,
        val rung: Int = UNDER_START_9578, val highRung: Int = UNDER_START_9578, val rungSinceMs: Long = 0L,
        val lifted: Long = 0L, val heldAtBase: Long = 0L, val cuts: Long = 0L,
        val stats: Map<Int, RungStat9578> = emptyMap(), val pending: Map<String, Seal9578> = emptyMap(),
        val ledger: List<Trade9578> = emptyList(), val seen: List<String> = emptyList(),
    ) {
        val balanceUsd: Double get() = equitySol * solUsd
    }

    /** Pure: the state after reading the balance: the rung it stands on and the highest rung reached. */
    fun observe9578(s: State9578, equitySol: Double, solUsd: Double, nowMs: Long): State9578 {
        if (!equitySol.isFinite() || equitySol <= 0.0 || !solUsd.isFinite() || solUsd <= 0.0) return s
        val rung = rungOf9578(equitySol * solUsd)
        return s.copy(equitySol = equitySol, solUsd = solUsd, rung = rung, highRung = maxOf(s.highRung, rung),
            rungSinceMs = if (rung != s.rung || s.rungSinceMs == 0L) nowMs else s.rungSinceMs)
    }

    /** Pure: the seal for one coin and the state that remembers it until the coin closes. */
    fun seal9578(s: State9578, mint: String, lane: String, riskSol: Double, baseSol: Double, realSol: Double?, nowMs: Long): Pair<State9578, Seal9578> {
        val earned = earned9578(s.index)
        val laddered = stake9578(riskSol, baseSol, earned)
        val stake = depthCut9578(laddered, baseSol, realSol)
        val cut = stake < laddered - 1e-12
        val seal = Seal9578(nowMs, clean9578(mint), clean9578(lane), riskSol, baseSol, stake, earned, s.rung, cut)
        val pending = LinkedHashMap(s.pending).also { it.remove(seal.mint); it[seal.mint] = seal }
        while (pending.size > PENDING_MAX_9578) pending.remove(pending.keys.first())
        val atBase = stake < riskSol - 1e-12
        return s.copy(pending = pending, lifted = s.lifted + if (atBase) 0 else 1, heldAtBase = s.heldAtBase + if (atBase) 1 else 0,
            cuts = s.cuts + if (cut) 1 else 0) to seal
    }

    internal const val LATE_CLOSE_MS_9721 = 3_600_000L

    /**
     * V5.0.9721 §AN_OLD_CLOSE_IS_NOT_TODAYS. The close bus delivers its history again after a restart, and [State9578.seen] keeps
     * a bounded number of ids: the 24 Dec report (5.0.9719) counted 7,625 closes on a journal of 2,477, joined closes of early
     * November to that day's seals and took their losses off that day's balance ($0.00 to $15.82 beside a wallet near $20).
     * Pure: a close counts when it settled within the hour, or when it settled after this coin's own waiting seal.
     */
    internal fun countsClose9721(sealAtMs: Long?, settledAtMs: Long, nowMs: Long): Boolean =
        nowMs - settledAtMs <= LATE_CLOSE_MS_9721 || (sealAtMs != null && settledAtMs >= sealAtMs)

    /** Pure: the state after one live close. A close already counted (same [positionId]) changes nothing. */
    fun closed9578(s: State9578, positionId: String, mint: String, pnlSol: Double, atMs: Long, fixedSol: Double,
                   nowMs: Long = atMs, observedAtMs: Long = 0L): State9578 {
        val id = clean9578(positionId)
        if (!pnlSol.isFinite() || (id.isNotBlank() && id in s.seen)) return s
        if (!countsClose9721(s.pending[clean9578(mint)]?.atMs, atMs, nowMs)) return s
        val indexed = s.equitySol.isFinite() && s.equitySol > 0.0
        val index = if (indexed) step9578(s.index, pnlSol, s.equitySol) else s.index
        // V5.0.9721 — a balance read after the sale settled already holds its result; only a later sale moves it.
        val equity = if (indexed && atMs > observedAtMs) maxOf(0.0, s.equitySol + pnlSol) else s.equitySol
        val stat = s.stats[s.rung] ?: RungStat9578()
        val stats = s.stats + (s.rung to RungStat9578(stat.closes + 1, stat.wins + if (pnlSol > 0.0) 1 else 0, stat.netSol + pnlSol))
        val rungAfter = if (indexed && s.solUsd.isFinite()) rungOf9578(equity * s.solUsd) else s.rung
        val key = clean9578(mint)
        val seal = s.pending[key]
        val ledger = if (seal == null) s.ledger else (s.ledger + Trade9578(seal, atMs, pnlSol,
            renet9578(pnlSol, seal.stakeSol, seal.riskSol, fixedSol), equity * s.solUsd, rungAfter)).takeLast(LEDGER_MAX_9578)
        return s.copy(index = index, closes = s.closes + 1, unindexed = s.unindexed + if (indexed) 0 else 1, equitySol = equity,
            rung = rungAfter, highRung = maxOf(s.highRung, rungAfter), rungSinceMs = if (rungAfter != s.rung) atMs else s.rungSinceMs,
            stats = stats, pending = s.pending - key, ledger = ledger, seen = (s.seen + id).filter { it.isNotBlank() }.takeLast(SEEN_MAX_9578))
    }

    /** Pure: a close of [pnlSol] at [stakeSol] re-netted at [otherSol]: the fixed round trip [fixedSol] is charged once. */
    private fun renet9578(pnlSol: Double, stakeSol: Double, otherSol: Double, fixedSol: Double): Double {
        if (!pnlSol.isFinite() || !(stakeSol > 0.0) || !(otherSol > 0.0)) return Double.NaN
        val fixed = if (fixedSol.isFinite() && fixedSol > 0.0) fixedSol else 0.0
        return (pnlSol + fixed) * otherSol / stakeSol - fixed
    }

    // ── state as text (LearningPersistence blob) ─────────────────────────────────────────────────────────────────────

    private fun clean9578(v: String): String = v.trim().replace('|', '_').replace('\n', '_')
    private fun sealFields9578(x: Seal9578): String =
        listOf(x.atMs, x.mint, x.lane, x.riskSol, x.baseSol, x.stakeSol, x.earned, x.rung, if (x.cut) 1 else 0).joinToString("|")
    private fun sealOf9578(f: List<String>, at: Int): Seal9578 = Seal9578(f[at].toLong(), f[at + 1], f[at + 2], f[at + 3].toDouble(),
        f[at + 4].toDouble(), f[at + 5].toDouble(), f[at + 6].toDouble(), f[at + 7].toInt(), f[at + 8] == "1")

    /** Pure: the state as lines of text. */
    fun encode9578(s: State9578): String {
        val sb = StringBuilder("ladder9578|1\n")
        sb.append(listOf("i", s.index.idx, s.index.anchor, s.closes, s.unindexed, s.equitySol, s.solUsd, s.rung, s.highRung,
            s.rungSinceMs, s.lifted, s.heldAtBase, s.cuts).joinToString("|")).append('\n')
        for ((k, v) in s.stats) sb.append("r|$k|${v.closes}|${v.wins}|${v.netSol}\n")
        for (p in s.pending.values) sb.append("p|").append(sealFields9578(p)).append('\n')
        for (t in s.ledger) sb.append("t|").append(sealFields9578(t.seal)).append("|${t.closedAtMs}|${t.pnlSol}|${t.riskPnlSol}|${t.balanceUsd}|${t.rungAfter}\n")
        for (id in s.seen) sb.append("s|").append(id).append('\n')
        return sb.toString()
    }

    /** Pure: the state from [text]; a fresh state for anything unreadable. A bad line is dropped, the rest kept. */
    fun decode9578(text: String?): State9578 {
        val lines = text?.lines().orEmpty()
        if (lines.firstOrNull() != "ladder9578|1") return State9578()
        var s = State9578()
        val stats = LinkedHashMap<Int, RungStat9578>(); val pending = LinkedHashMap<String, Seal9578>()
        val ledger = ArrayList<Trade9578>(); val seen = ArrayList<String>()
        for (line in lines.drop(1)) try {
            val f = line.split('|')
            when (f[0]) {
                "i" -> s = s.copy(index = Index9578(f[1].toDouble(), f[2].toDouble()), closes = f[3].toInt(), unindexed = f[4].toInt(),
                    equitySol = f[5].toDouble(), solUsd = f[6].toDouble(), rung = f[7].toInt(), highRung = f[8].toInt(),
                    rungSinceMs = f[9].toLong(), lifted = f[10].toLong(), heldAtBase = f[11].toLong(), cuts = f[12].toLong())
                "r" -> stats[f[1].toInt()] = RungStat9578(f[2].toInt(), f[3].toInt(), f[4].toDouble())
                "p" -> sealOf9578(f, 1).let { pending[it.mint] = it }
                "t" -> ledger.add(Trade9578(sealOf9578(f, 1), f[10].toLong(), f[11].toDouble(), f[12].toDouble(), f[13].toDouble(), f[14].toInt()))
                "s" -> if (f[1].isNotBlank()) seen.add(f[1])
            }
        } catch (_: Exception) {}
        val ok = s.index.idx.isFinite() && s.index.idx > 0.0 && s.index.anchor.isFinite() && s.index.anchor > 0.0
        return (if (ok) s else s.copy(index = Index9578())).copy(stats = stats, pending = pending, ledger = ledger, seen = seen)
    }

    // ── replay ───────────────────────────────────────────────────────────────────────────────────────────────────────

    /** One live close as the replay reads it. [stakeSol] is the stake the bot took. */
    data class Close9578(val atMs: Long, val mint: String, val lane: String, val stakeSol: Double, val sol: Double)

    /** Pure: the stake a close was taken at, from its realised SOL and %; NaN when the % is too small to divide by. */
    fun stakeOf9578(sol: Double, pct: Double): Double =
        if (!sol.isFinite() || !pct.isFinite() || kotlin.math.abs(pct) < 1.0) Double.NaN else kotlin.math.abs(sol / (pct / 100.0))

    /** One replayed close: what the bot did beside what the ladder stakes and banks, and where that leaves the balance. */
    data class Row9578(val c: Close9578, val earned: Double, val ladderStakeSol: Double, val ladderSol: Double,
                       val balanceSol: Double, val balanceUsd: Double, val rung: Int, val skipped: Boolean)

    /** A replayed stake is never more than this share of the replayed balance (the risk authority's widest lane cap). */
    private const val MAX_BALANCE_SHARE_9578 = 0.30

    /**
     * Pure: walk the ladder from [startSol] (the $25 start in SOL) through [closes] in time order, one row per close. The coin's risk size is the stake
     * the bot actually took, never more than 30 % of the replayed balance; [baseSol] is the executable minimum; the close
     * is re-netted at the ladder's stake with the fixed round trip [fixedSol] charged once. A balance that cannot fund the
     * minimum skips the close.
     */
    fun replay9578(closes: List<Close9578>, startSol: Double, baseSol: Double, fixedSol: Double, solUsd: Double): List<Row9578> {
        if (!baseSol.isFinite() || baseSol <= 0.0 || !solUsd.isFinite() || solUsd <= 0.0 || !startSol.isFinite() || startSol <= 0.0) return emptyList()
        var balance = startSol
        var index = Index9578()
        val out = ArrayList<Row9578>()
        for (c in closes.sortedBy { it.atMs }) {
            val earned = earned9578(index)
            val risk = minOf(c.stakeSol, balance * MAX_BALANCE_SHARE_9578)
            val readable = c.stakeSol.isFinite() && c.stakeSol > 0.0 && c.sol.isFinite()
            if (!readable || balance <= baseSol) {
                out.add(Row9578(c, earned, 0.0, 0.0, balance, balance * solUsd, rungOf9578(balance * solUsd), true)); continue
            }
            val stake = stake9578(maxOf(risk, baseSol), baseSol, earned)
            val pnl = renet9578(c.sol, c.stakeSol, stake, fixedSol)
            index = step9578(index, pnl, balance)
            balance = maxOf(0.0, balance + pnl)
            out.add(Row9578(c, earned, stake, pnl, balance, balance * solUsd, rungOf9578(balance * solUsd), false))
        }
        return out
    }

    // ── report text ──────────────────────────────────────────────────────────────────────────────────────────────────

    private fun f4(v: Double): String = if (v.isFinite()) "%.4f".format(java.util.Locale.US, v) else "-"
    private fun s4(v: Double): String = if (v.isFinite()) "%+.4f".format(java.util.Locale.US, v) else "-"
    private fun f2(v: Double): String = if (v.isFinite()) "%.2f".format(java.util.Locale.US, v) else "-"
    private fun usd(v: Double): String = if (v.isFinite()) "$%.2f".format(java.util.Locale.US, v) else "-"

    /** Pure: a rung as the report names it. */
    fun rungName9578(rung: Int): String = when {
        rung < 0 -> "under the \$25 start"
        rung >= RUNGS_9578 -> "goal reached"
        else -> "rung ${rung + 1} of $RUNGS_9578 (${usd(floorUsd9578(rung))} to ${usd(floorUsd9578(rung + 1))})"
    }

    /** Pure: the one status line: where the balance stands, what the next rung needs, and what the ladder is sealing. */
    fun line9578(s: State9578): String {
        val bal = s.balanceUsd
        if (!bal.isFinite()) return "ladder9578{no live balance read yet; earned=${f2(earned9578(s.index))} closes=${s.closes}}"
        val next = nextFloorUsd9578(s.rung)
        val stat = s.stats[s.rung] ?: RungStat9578()
        return "ladder9578{balance=${usd(bal)} ${rungName9578(s.rung)} next=${usd(next)} needs=+${usd(next - bal)} (+${f2((next / bal - 1.0) * 100.0)}%) " +
            "highest=${rungName9578(s.highRung)} | on this rung closes=${stat.closes} wins=${stat.wins} net=${s4(stat.netSol)} SOL | " +
            "index=${f4(s.index.idx)} anchor=${f4(s.index.anchor)} earned=${f2(earned9578(s.index))} closesIndexed=${s.closes - s.unindexed}/${s.closes} | " +
            "seals atRiskSize=${s.lifted} heldUnderRiskSize=${s.heldAtBase} cutForCurveDepth=${s.cuts} openSeals=${s.pending.size}}"
    }

    /** Pure: the live ledger, one closed coin per row, newest last: its seal and what it banked. */
    fun ledgerRows9578(s: State9578): List<String> {
        if (s.ledger.isEmpty()) return listOf("ladder9578 trades: none sealed by the ladder has closed yet")
        return listOf("ladder9578 trades (each coin sealed by the ladder, newest last):") + s.ledger.map { t ->
            "  ${t.closedAtMs} ${t.seal.mint} ${t.seal.lane} ${rungName9578(t.seal.rung)} earned=${f2(t.seal.earned)} risk size=${f4(t.seal.riskSol)} " +
                "minimum=${f4(t.seal.baseSol)} staked=${f4(t.seal.stakeSol)}${if (t.seal.cut) " (cut for curve depth)" else ""} banked=${s4(t.pnlSol)} " +
                "at risk size=${s4(t.riskPnlSol)} | balance ${usd(t.balanceUsd)} ${rungName9578(t.rungAfter)}"
        }
    }

    /** Pure: the replay as report rows: every rung change, then the last [tail] closes, one coin per row. */
    fun replayRows9578(rows: List<Row9578>, tail: Int): List<String> {
        if (rows.isEmpty()) return listOf("ladder9578 replay from \$25: no live closes to walk, or no minimum or SOL price read")
        val out = ArrayList<String>()
        val last = rows.last()
        out.add("ladder9578 replay from \$25 over ${rows.size} live closes in time order: took ${rows.count { !it.skipped }}, " +
            "ends ${usd(last.balanceUsd)} ${rungName9578(last.rung)}")
        var prev = 0
        for (r in rows) {
            if (r.rung != prev) out.add("  rung change at ${r.c.atMs} on ${r.c.mint}: ${rungName9578(prev)} -> ${rungName9578(r.rung)} balance ${usd(r.balanceUsd)}")
            prev = r.rung
        }
        for (r in rows.takeLast(tail.coerceAtLeast(0))) {
            out.add("  ${r.c.atMs} ${r.c.mint} ${r.c.lane} bot staked=${f4(r.c.stakeSol)} banked=${s4(r.c.sol)} | " +
                (if (r.skipped) "ladder skipped (balance under the minimum or no readable stake)"
                 else "earned=${f2(r.earned)} ladder staked=${f4(r.ladderStakeSol)} banked=${s4(r.ladderSol)}") +
                " | balance ${usd(r.balanceUsd)} ${rungName9578(r.rung)}")
        }
        return out
    }
}
