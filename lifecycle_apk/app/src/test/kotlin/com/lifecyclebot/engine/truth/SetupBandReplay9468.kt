package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.truth.SetupBand9342.Verdict
import com.lifecyclebot.engine.truth.SetupBand9342.verdict
import java.util.concurrent.ConcurrentHashMap

/** Offline comparison only. Never consulted by live admission. */
object SetupBandReplay9468 {
    private const val MAX_KEYS = 30_000
    private fun zone(v: Double) = SetupBand9342.zone(v)
    private fun liqZone(v: Double) = SetupBand9342.liqZone(v)
    private fun ageZone(v: Double) = SetupBand9342.ageZone(v)
    private fun modeKey9347(v: String) = SetupBand9342.modeKey9347(v)
    private val NO_SETUP = setOf("", "NA", "NONE", "NO_TRIGGER", "NO_SETUP", "UNKNOWN")

    private class Stat { var n = 0; var sum = 0.0; var sumSq = 0.0; var nA = 0; var sumA = 0.0; var nB = 0; var sumB = 0.0 }
    private val stats = ConcurrentHashMap<String, Stat>()
    private fun key(lane: String, setup: String, z: Int, dim: Char = 'M') = "$lane|$setup|$dim$z"

    // 9468: a mint contributes once per distinct marginal band, even when earlier rows
    // lacked that dimension. Keep history and statistics together at capacity. Never
    // clear membership while its votes survive. 1 MiB primitive payload (+512 KiB).
    private val seen = LongArray(1 shl 16)
    private val votes = LongArray(seen.size)
    private val modeBits = HashMap<String, Int>()
    private var seenN = 0
    @Volatile private var overflow = 0L
    private fun slot(lane: String, setup: String, mint: String): Int {
        var h = -3750763034362895579L
        fun feed(s: String) {
            h = (h xor s.length.toLong()) * 1099511628211L
            for (c in s) h = (h xor c.code.toLong()) * 1099511628211L
        }
        feed(lane); feed(setup); feed(mint)
        if (h == 0L) h = 1L
        var i = (h xor (h ushr 32)).toInt() and (seen.size - 1)
        while (seen[i] != 0L) {
            if (seen[i] == h) return i
            i = (i + 1) and (seen.size - 1)
        }
        if (seenN >= seen.size * 3 / 4) { overflow++; return -1 }
        seen[i] = h
        seenN++
        return i
    }


    /** LanePocket8934.file: one design-horizon row of [lane] ([net] % net of cost; NaN = unread, not filed). */
    @Synchronized fun learn(lane: String, setup: String, mint: String, mcapUsd: Double, net: Double,
                            liqUsd: Double = Double.NaN, ageMin: Double = Double.NaN, mode: String = "") {
        val s = setup.trim().uppercase()
        val z = zone(mcapUsd); val lz = liqZone(liqUsd); val az = ageZone(ageMin); val tm = modeKey9347(mode)
        if (lane.isBlank() || mint.isBlank() || (z < 0 && lz < 0 && az < 0 && tm.isEmpty()) || !net.isFinite() || s in NO_SETUP) return
        val canonicalLane = lane.trim().uppercase()
        val i = slot(canonicalLane, s, mint)
        if (i < 0) return

        val v = net.coerceIn(-100.0, 300.0)
        fun add(bit: Int, z: Int, dim: Char) {
            if (z < 0) return
            val mask = 1L shl bit
            if (votes[i] and mask != 0L) return
            val k = if (dim == 'T') "$canonicalLane|$s|T$tm" else key(canonicalLane, s, z, dim)
            val st = stats[k] ?: run { if (stats.size >= MAX_KEYS) { overflow++; return }; Stat().also { stats[k] = it } }
            votes[i] = votes[i] or mask
            st.n++; st.sum += v; st.sumSq += v * v
            if (st.n % 2 == 1) { st.nA++; st.sumA += v } else { st.nB++; st.sumB += v }
        }
        // 11 cap, 9 liquidity, 8 age and up to 36 mode cells.
        add(z, z, 'M')
        add(11 + lz, lz, 'L')
        add(20 + az, az, 'A')
        if (tm.isNotEmpty()) {
            val bit = modeBits[tm] ?: (28 + modeBits.size).also { if (it < 64) modeBits[tm] = it }
            if (bit < 64) add(bit, 0, 'T') else overflow++
        }

    }

    /** The verdict of [setup] in [lane] at [mcapUsd]; UNPROVEN for an unknown cap, a setup-less read or a thin record. */
    fun verdictOf(lane: String, setup: String?, mcapUsd: Double, liqUsd: Double = Double.NaN, ageMin: Double = Double.NaN, mode: String = ""): Verdict {
        val s = setup?.trim()?.uppercase().orEmpty()
        if (s in NO_SETUP) return Verdict.UNPROVEN
        val l = lane.trim().uppercase()
        // the coin's cap, liquidity and age zones each have their own record: one that loses avoids; else one that pays favours
        var pays = false
        val tm = modeKey9347(mode)
        val keys = listOf(zone(mcapUsd) to 'M', liqZone(liqUsd) to 'L', ageZone(ageMin) to 'A').filter { it.first >= 0 }.map { key(l, s, it.first, it.second) } +
            (if (tm.isNotEmpty()) listOf("$l|$s|T$tm") else emptyList())
        for (k in keys) {
            val st = stats[k] ?: continue
            when (synchronized(this) { verdict(st.n, st.sum, st.sumSq, st.nA, st.sumA, st.nB, st.sumB) }) {
                Verdict.LOSES -> return Verdict.LOSES
                Verdict.PAYS -> pays = true
                Verdict.UNPROVEN -> {}
            }
        }
        return if (pays) Verdict.PAYS else Verdict.UNPROVEN
    }

    fun capacityMiss9468(): Long = overflow
    @Synchronized internal fun resetForTest() {
        stats.clear()
        seen.fill(0L)
        seenN = 0
        votes.fill(0L)
        modeBits.clear()
        overflow = 0L
    }

    fun fileForTest8934(o: org.json.JSONObject) {
        val lane = o.optString("lane").trim().uppercase()
        if (o.optString("reason").startsWith("LATE_READ_8884:")) return
        val h8991 = o.optLong("horizonMs")
        fun d(k: String) = if (o.isNull(k)) Double.NaN else o.optDouble(k, Double.NaN)
        val hold9308 = LaneGrade9077.DESIGNS_9077[lane]?.holdMs
        val mcap = ResearchAsset9085.decisionCap9492(o)
        // 9468: setup proof belongs to the lane's complete design, even where
        // the endpoint pocket below has a shorter research horizon.
        val setupHorizon = hold9308?.let { LaneGrade9077.recordHorizonMs9077(it) } ?: LanePocket8934.horizon8934(lane)
        val managed9308 = LanePocketBasis9308.requiresManagedExit(lane, h8991, hold9308)
        val lane9077 = if (managed9308) CoinGrades9286.modeledNet9290(o) else null
        if (h8991 == setupHorizon) {
            val bandNet9468 = when {
                hold9308 == null -> ResearchRows8877.rowNet8983(o).takeIf { it.isFinite() }
                managed9308 -> lane9077
                else -> CoinGrades9286.modeledNet9290(o)
            }
            if (bandNet9468 != null) {
                learn(lane, o.optString("setup"), ResearchAsset9085.identity(o), mcap, bandNet9468, d("liq"), LanePocket8934.rowExtras9002(o).first, o.optString("mode9347"))
            }
        }
    }
}
