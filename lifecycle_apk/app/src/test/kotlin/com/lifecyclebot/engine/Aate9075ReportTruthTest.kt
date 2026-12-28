package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HeardClock9075
import com.lifecyclebot.engine.truth.ResearchRows8877
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9075 — report truth: the owner's heard-to-decision acceptance is timed per coin (never-decided coins included),
 * every research row says whether its path was witnessed and what the decision was, and the rug follow's walk is off
 * the per-decision path.
 */
class Aate9075ReportTruthTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private val c = HeardClock9075
    private val t0 = 1_800_000_000_000L
    private fun mint(i: Int) = "Mint${i.toString().padStart(36, '0')}"

    @Test fun theClockRunsFromHeardToTheFirstDecision() {
        c.resetForTest9075()
        try {
            c.heard9075(mint(1), t0, "CREATE")
            c.heard9075(mint(1), t0 + 500L, "PRINT")   // heard once: the first source keeps it
            c.decided9075(mint(1), t0 + 2_000L, t0 - 60_000L)
            c.decided9075(mint(1), t0 + 9_000L, t0)       // a later decision is not the first
            assertTrue(c.line9075(t0 + 10_000L), c.line9075(t0 + 10_000L).contains("CREATE{n=1 within5s=100% p50=2.0s p90=2.0s never=0"))
            // a coin never heard by the feeds starts at its watchlist entry
            c.decided9075(mint(2), t0 + 30_000L, t0 + 10_000L)
            assertTrue(c.line9075(t0 + 31_000L).contains("WATCHLIST{n=1 within5s=0% p50=20.0s"))
            assertEquals(2L, c.decidedTotal9075())
            assertEquals(2L, c.heardTotal9075())
        } finally { c.resetForTest9075() }
    }

    @Test fun aCoinNeverDecidedCountsAgainstTheAcceptance() {
        c.resetForTest9075()
        try {
            c.heard9075(mint(3), t0, "PRINT")
            assertTrue("waiting past 5 s is already late", c.line9075(t0 + 8_000L).contains("PRINT{n=1 within5s=0% p50=8.0s p90=8.0s never=0 waitingPast5s=1"))
            assertTrue("waiting under 5 s is not counted yet", c.line9075(t0 + 3_000L).contains("ALL n=0"))
            c.sweep9075(t0 + HeardClock9075.EXPIRE_MS_9075 + 1L, force = true)
            assertTrue(c.line9075(t0 + HeardClock9075.EXPIRE_MS_9075 + 2L).contains("PRINT{n=1 within5s=0% p50=never p90=never never=1"))
            assertEquals(HeardClock9075.NEVER_9075, c.p90Ms9075(t0 + HeardClock9075.EXPIRE_MS_9075 + 2L))
            c.decided9075(mint(3), t0 + HeardClock9075.EXPIRE_MS_9075 + 5L, t0)   // resolved as never: not re-timed
            assertEquals(0L, c.decidedTotal9075())
        } finally { c.resetForTest9075() }
    }

    @Test fun theAcceptanceIsTheBriefsFirstLineAndAFaultWhenMissed() {
        assertEquals(-1L, c.quantile9075(emptyList(), 0.9))
        assertEquals(9L, c.quantile9075((1L..10L).toList(), 0.9))
        assertTrue(c.figures9075(listOf(1_000L, 2_000L, 7_000L), emptyList()).startsWith("n=3 within5s=66% p50=2.0s p90=2.0s"))
        assertFalse("too few coins", TradePath9074.acceptanceMissed9075(19, 90_000L))
        assertTrue(TradePath9074.acceptanceMissed9075(20, 5_001L))
        assertFalse(TradePath9074.acceptanceMissed9075(200, 5_000L))
        assertFalse("no coins timed", TradePath9074.acceptanceMissed9075(200, -1L))
        assertEquals("heard 556 (6.3/min)", TradePath9074.rate9075("heard", 556L, 5_287_000L))
        assertEquals("heard 3 (-/min)", TradePath9074.rate9075("heard", 3L, 10_000L))
        val block = TradePath9074.block9074(ArrayList(), t0)
        assertTrue(block.startsWith("  0 ACCEPTANCE exec5s9115{") || block.startsWith("  0 ACCEPTANCE exec5s9115"))   // V5.0.9801 (R263)
        assertTrue(block.contains("watched before deciding (not a speed target, R263): heardToDecision9075{"))
        assertTrue(src("engine/truth/AdmissionBirth8144.kt").contains("HeardClock9075.heard9075(mint, atMs, \"CREATE\")"))
        assertTrue(src("engine/truth/LaunchHour8628.kt").contains("if (!historyOnly && recvMs - at in 0L..30_000L) try { HeardClock9075.heard9075(mint, recvMs, \"PRINT\") }"))
        assertTrue(src("engine/truth/ForwardReturnLabeler7731.kt").contains("HeardClock9075.decided9075(ts.mint, nowMs, ts.addedToWatchlistAt)"))
    }

    @Test fun theFaultUsesTheSameCohortAsTheHeadlineDuringRestart() {
        c.resetForTest9075()
        try {
            val ages = List(14) { 7_400L } + listOf(159_800L, 369_800L, 400_000L, 500_000L)
            ages.forEachIndexed { i, age -> c.decided9075(mint(i), t0, t0 - age) }
            val first = c.acceptanceReport9075(t0)
            assertEquals(18, first.count)
            assertEquals(369_800L, first.p90Ms)
            assertTrue(first.line.contains("ALL n=18") && first.line.contains("p90=369.8s"))

            repeat(6) { i -> c.decided9075(mint(18 + i), t0, t0 - 500L) }
            val next = c.acceptanceReport9075(t0)
            assertEquals(24, next.count)
            assertEquals(159_800L, next.p90Ms)
            assertTrue(next.line.contains("ALL n=24") && next.line.contains("p90=159.8s"))
            assertNull(TradePath9074.heardAcceptanceFault9075(first))
            assertTrue(TradePath9074.heardAcceptanceFault9075(next).orEmpty().contains("159.8 s over 24 coins"))

            val fixes = ArrayList<DiagnosisBrief8438.Fix8438>()
            assertTrue(TradePath9074.block9074(fixes, t0).contains("ALL n=24"))
            assertEquals("the watch before a decision is never a fault (R263)", 0, fixes.count { it.text.contains("heard-to-decision p90") })
        } finally { c.resetForTest9075() }
    }

    private val witnessed = "{\"t\":1800000000000,\"horizonMs\":3600000,\"mint\":\"Wpump\",\"lane\":\"SHITCOIN\",\"admitted\":false,\"cost\":3," +
        "\"net\":20,\"gross\":23,\"peakPct\":60,\"minPct\":-3,\"reason\":\"NATIVE_MCAP_TOO_LOW\",\"path9013\":{\"dip\":-3,\"tPeakS\":300,\"gb5\":null}}"

    @Test fun everyRowSaysIfItsPathWasSeenAndWhatTheDecisionWas() {
        val r = ResearchRows8877
        r.resetWitnessForTest9075()
        try {
            assertEquals("WITNESSED", r.witness9075(JSONObject(witnessed)))
            assertEquals("REFUSE:NATIVE_MCAP_TOO_LOW", r.verdict9075(JSONObject(witnessed)))
            val sampled = witnessed.replace("\"NATIVE_MCAP_TOO_LOW\"", "\"JUP_8884:NATIVE_MCAP_TOO_LOW\"").replace("\"admitted\":false", "\"admitted\":true")
            assertEquals("SAMPLED", r.witness9075(JSONObject(sampled)))
            assertEquals("the verdict is never the price source", "ADMIT:NATIVE_MCAP_TOO_LOW", r.verdict9075(JSONObject(sampled)))
            val unpriced = witnessed.replace("\"NATIVE_MCAP_TOO_LOW\"", "\"NO_PRICE_JUP_8884:NATIVE_MCAP_TOO_LOW\"").replace("\"net\":20", "\"net\":null")
            assertEquals("UNPRICED", r.witness9075(JSONObject(unpriced)))
            val stamped = r.stamp9075(witnessed)
            val o = JSONObject(stamped)
            assertEquals("WITNESSED", o.getString("witness9075"))
            assertEquals("REFUSE:NATIVE_MCAP_TOO_LOW", o.getString("verdict9075"))
            assertTrue("the ordered head is kept", stamped.startsWith("{\"t\":1800000000000,\"horizonMs\":3600000,"))
            assertEquals("stamped once", stamped, r.stamp9075(stamped))
            r.stamp9075(sampled); r.stamp9075(unpriced)
            assertEquals("WITNESSED=2r/1c SAMPLED=1r/1c UNPRICED=1r/1c", r.witnessLine9075())
        } finally { r.resetWitnessForTest9075() }
        val rows = src("engine/truth/ResearchRows8877.kt")
        val ordinary = rows.substringAfter("fun note8877(").substringBefore("private fun trim8877(")
        val encoded = ordinary.indexOf("val bytes9320 = (stamped9075 + \"\\n\").toByteArray(Charsets.UTF_8)")
        val appended = ordinary.indexOf("f.appendBytes(bytes9320)")
        assertTrue("the exact stamped UTF-8 row is appended before indexing it", encoded >= 0 && appended > encoded &&
            ordinary.indexOf("followIndex9320.ordinaryAppend(f, stamped9075,") > appended)
        assertTrue(rows.contains("\"witness9075{\${witnessLine9075()}} \""))
    }

    @Test fun theRugFollowWalksOnceEveryFiveSeconds() {
        val lp = src("engine/truth/LpStateRecord8725.kt")
        assertTrue(lp.contains("if (!force && nowMs - last < TICK_EVERY_MS_9075) return"))
        assertTrue(lp.contains("tick9070(System.currentTimeMillis(), force = true)"))
    }
}
