package com.lifecyclebot.engine.truth

/**
 * V5.0.9442 §EVERY_HOLDER_REFUSAL_KEEPS_WHOSE_WALLET_AND_WHETHER_IT_CLEARED — owner, 12 Dec 00:57 / 01:04: the 5.0.8114 /
 * 9060 range caught +75 % to +1,100 % runners and "the bot needs that behaviour back". The 23:35 report (5.0.9436):
 * runnerSafety9081 — nine of the ten largest runners refused on safety were TOP_HOLDER_CONCENTRATION (+3,634 %, +2,014 %,
 * +843 %, +745 %, +644 %, +621 %, +585 %, +578 %, +566 %), most first decided seconds after birth near a $3k cap (3kLqEBFK:
 * EXPRESS and SHITCOIN admitted at 6 s old). The ledger kept the finding's name only, so it could not say whose wallet held
 * the share (the creator's own buy, a sniper, a bundle), how large it was, how often the coin was asked again, or whether
 * the wallet later fell under the line. Each holder refusal now keeps, per coin: the first and last refusal (age, cap, the
 * largest unnamed wallet's share, the arm that refused), the creator's held share and initial buy from the launch tape
 * (LaunchFacts8840) and whether the largest wallet IS the creator, the count of refusals, and the first later pass of the
 * same holder check (its share and seconds after the first refusal). Measurement only: the rule is unchanged (R33 / R39 / R64).
 */
object HolderRefusal9442 {
    private const val KEEP = 5_000
    internal const val DEV_MATCH_PTS = 0.05

    internal class Rec(val firstMs: Long, val firstAgeS: Long, val firstMcap: Double, val firstPct: Double, val arm: String,
                       val devHeldPct: Double, val devInitPct: Double, val topIsDev: Boolean, val sniperPct: Double, val bundlePct: Double) {
        var lastMs = firstMs; var lastPct = firstPct; var count = 1
        var clearedMs = 0L; var clearedPct = Double.NaN
    }

    private val recs = object : LinkedHashMap<String, Rec>(256, 0.75f, false) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Rec>?): Boolean = size > KEEP
    }
    private var refused = 0L; private var cleared = 0L

    /** Pure: is the largest unnamed wallet ([topPct]) the creator's own holding ([devHeldPct])? */
    internal fun topIsDev9442(topPct: Double, devHeldPct: Double): Boolean =
        topPct.isFinite() && devHeldPct.isFinite() && devHeldPct > 0.0 && kotlin.math.abs(topPct - devHeldPct) <= DEV_MATCH_PTS

    /** PreTradeHardGate: [mint] refused on holder concentration by [arm] with its largest unnamed wallet at [pct] %. */
    @Synchronized fun noteRefused(mint: String, arm: String, pct: Double, mcapUsd: Double, birthMs: Long?, nowMs: Long) {
        if (mint.isBlank()) return
        refused++
        val r = recs[mint]
        if (r != null) { r.lastMs = nowMs; r.lastPct = pct; r.count++; return }
        val f = try { LaunchFacts8840.snapshot8840(mint)?.first } catch (_: Throwable) { null }
        val dev = f?.devHeldPct ?: Double.NaN
        recs[mint] = Rec(nowMs, if (birthMs != null && birthMs in 1L..nowMs) (nowMs - birthMs) / 1000L else -1L, mcapUsd, pct, arm.take(24),
            dev, f?.devInitPct ?: Double.NaN, topIsDev9442(pct, dev), f?.sniperPct ?: Double.NaN, f?.bundlePct ?: Double.NaN)
    }

    /** PreTradeHardGate: [mint]'s holder check passed with its largest unnamed wallet read at [pct] % (no reading: not a pass). */
    @Synchronized fun notePassed(mint: String, pct: Double, nowMs: Long) {
        if (!pct.isFinite()) return
        val r = recs[mint] ?: return
        if (r.clearedMs > 0L) return
        r.clearedMs = nowMs; r.clearedPct = pct; cleared++
    }

    /** Pure: one coin's record as text. */
    internal fun text9442(r: Rec): String {
        fun p(v: Double) = if (v.isFinite()) "%.1f%%".format(java.util.Locale.US, v) else "?"
        val cap = if (r.firstMcap.isFinite() && r.firstMcap > 0.0) "$%.1fk".format(java.util.Locale.US, r.firstMcap / 1000.0) else "?"
        return "first{age=${if (r.firstAgeS >= 0) "${r.firstAgeS}s" else "?"} cap=$cap wallet=${p(r.firstPct)} arm=${r.arm} dev=${p(r.devHeldPct)} " +
            "devInit=${p(r.devInitPct)} topIsDev=${r.topIsDev} snipers=${p(r.sniperPct)} bundle=${p(r.bundlePct)}} refusals=${r.count} " +
            "over=${(r.lastMs - r.firstMs) / 1000L}s last=${p(r.lastPct)} cleared=" +
            (if (r.clearedMs > 0L) "${(r.clearedMs - r.firstMs) / 1000L}s@${p(r.clearedPct)}" else "never")
    }

    /** RunnerCapture8017's runner safety ledger: [mint]'s record, or "" when it has none. */
    @Synchronized fun brief(mint: String): String = recs[mint]?.let { text9442(it) }.orEmpty()

    @Synchronized fun statusLine(): String {
        val all = recs.values.toList()
        val dev = all.count { it.topIsDev }
        val clr = all.filter { it.clearedMs > 0L }.map { (it.clearedMs - it.firstMs) / 1000L }.sorted()
        return "holderRefusal9442[coins=${all.size} refusals=$refused topIsDev=$dev clearedLater=${clr.size} " +
            "clearP50=${if (clr.isEmpty()) "-" else "${clr[clr.size / 2]}s"} passesAfterRefusal=$cleared " +
            "rule=per coin: whose wallet refused it (creator / other), how big, how often asked, and the first later pass; measurement only]"
    }

    @Synchronized internal fun resetForTest() { recs.clear(); refused = 0; cleared = 0 }
}
