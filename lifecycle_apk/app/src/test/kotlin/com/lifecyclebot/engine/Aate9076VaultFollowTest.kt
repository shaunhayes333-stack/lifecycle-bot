package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PrintWitness8750
import com.lifecyclebot.engine.truth.ResearchRows8877
import com.lifecyclebot.engine.truth.VaultFollow9076
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9076 — every decided meme coin is read on chain to its last horizon, a sampled or unpriced research row is refiled
 * from that witnessed path, and each CURVE_PHYSICS refusal is classed (a supply that is no pump.fun curve supply is no
 * judgement).
 */
class Aate9076VaultFollowTest {
    private val v = VaultFollow9076
    private val t0 = 1_800_000_000_000L
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    /** 30 s points for an hour: a dip to -10 %, a climb to 2x at 10 min, then 1.5x to the hour. */
    private fun hour(skip: IntRange = IntRange.EMPTY): VaultFollow9076.Series9076 {
        val s = VaultFollow9076.Series9076(t0)
        for (i in 0..120) {
            if (i in skip) continue
            val px = when { i == 0 -> 1.0; i < 5 -> 0.9; i <= 20 -> 1.0 + (i - 5) / 15.0; else -> 1.5 }
            s.add(t0 + i * 30_000L, px)
        }
        return s
    }

    @Test fun theCadenceAndTheGapAPathMayHave() {
        assertEquals(30_000L, v.cadenceMs9076(0L))
        assertEquals(60_000L, v.cadenceMs9076(2L * 3_600_000L))
        assertEquals(600_000L, v.cadenceMs9076(5L * 3_600_000L))
        assertEquals(90_000L, v.gapAllowedMs9076(10_000L))
        assertTrue(v.followedLane9076("SHITCOIN") && !v.followedLane9076("CRYPTO_BLUECHIP"))
    }

    @Test fun aWitnessedHourFromTheChainPath() {
        val s = hour()
        val (p, why) = v.path9076(s.points(), s.firstMs, t0, t0 + 3_600_000L)
        assertEquals("OK", why)
        p!!
        assertEquals(50.0, p.closePct, 1e-3)
        assertEquals(100.0, p.peakPct, 1e-3)
        assertEquals("the low before the peak", -10.0, p.dipBeforePeakPct, 1e-3)
        assertEquals(-10.0, p.minPct, 1e-3)
        assertEquals(600_000L, p.peakAfterMs)
        assertEquals(121, p.points)
        assertEquals(30L, p.maxGapS)
        assertEquals("NO_ENTRY", v.path9076(s.points(), s.firstMs, t0 - 300_000L, t0 + 3_600_000L).second)
        assertEquals("NO_CLOSE", v.path9076(s.points(), s.firstMs, t0, t0 + 2L * 3_600_000L).second)
        val holed = hour(40..50)
        assertEquals("a gap over three cadences", "GAP", v.path9076(holed.points(), holed.firstMs, t0, t0 + 3_600_000L).second)
    }

    @Test fun aForwardLabelCannotBorrowAPriceBeforeDecisionOrAfterHorizon() {
        val end = t0 + 90_000L
        val marks = listOf(t0 - 1_000L to 0.2, t0 + 10_000L to 1.0,
            end to 1.25, end + 10_000L to 10.0)
        val path = v.path9076(marks, t0 - 1_000L, t0, end).first!!
        assertEquals(10L, path.entryLagS)
        assertEquals(25.0, path.peakPct, 1e-8)
        assertEquals(25.0, path.closePct, 1e-8)
    }

    @Test fun aSampledRowIsRefiledWitnessed() {
        val s = hour()
        val row = "{\"t\":$t0,\"horizonMs\":3600000,\"mint\":\"VauLtMint1111111111111111111111111pump\",\"lane\":\"SHITCOIN\",\"admitted\":false," +
            "\"stage\":\"EARLY\",\"setup\":\"x\",\"pred\":null,\"v3\":40,\"mcap\":9000,\"liq\":5000,\"cost\":3,\"net\":null,\"gross\":null," +
            "\"peakPct\":null,\"heldPeakPct\":null,\"minPct\":null,\"reason\":\"NO_PRICE_JUP_8884:LOSTMARK8983/NATIVE_READY\"}"
        val up = v.upgrade9076(row) { s }
        assertNotNull(up)
        val o = JSONObject(up!!)
        assertEquals("VAULT_9076:NATIVE_READY", o.getString("reason"))
        assertEquals(47.0, o.getDouble("net"), 1e-3)
        assertEquals(100.0, o.getDouble("heldPeakPct"), 1e-3)
        assertEquals(-10.0, o.getJSONObject("path9013").getDouble("dip"), 1e-3)
        assertEquals(121, o.getJSONObject("vault9076").getInt("n"))
        assertEquals("NO_PRICE_JUP_8884", o.getJSONObject("vault9076").getString("was"))
        assertEquals("WITNESSED", ResearchRows8877.witness9075(o))
        assertEquals("REFUSE:NATIVE_READY", ResearchRows8877.verdict9075(o))
        assertNull("a late read is not refiled", v.upgrade9076(row.replace("NO_PRICE_JUP_8884:", "LATE_READ_8884:")) { s })
        assertNull("a row already witnessed is not refiled", v.upgrade9076(row.replace("NO_PRICE_JUP_8884:LOSTMARK8983/", "")) { s })
        assertNull("an unfollowed coin is filed as it was", v.upgrade9076(row) { null })
    }

    @Test fun theFollowSurvivesARestart() {
        val f = File.createTempFile("vault9076", ".bin.gz")
        try {
            v.write9076(f, listOf("MintA" to hour()))
            val back = v.read9076(f, t0 + 60_000L)
            assertEquals(1, back.size)
            assertEquals(121, back[0].second.points().size)
            assertEquals(1.5, back[0].second.points().last().second, 1e-6)
            assertTrue("past its hold it is not restored", v.read9076(f, t0 + VaultFollow9076.HOLD_MS_9076 + 1L).isEmpty())
        } finally { f.delete() }
        val full = VaultFollow9076.Series9076(t0)
        for (i in 0 until 2_000) full.add(t0 + 3_600_000L + i * 60_000L, 1.0 + i)
        assertTrue(full.points().size <= VaultFollow9076.MAX_POINTS_9076)
    }

    @Test fun aCurvePhysicsRefusalIsClassed() {
        val w = PrintWitness8750
        assertEquals("SUPPLY_UNITS", w.physicsClass9076(1e-8, 1e-8, 1e15))
        assertEquals("PRICE_UNITS", w.physicsClass9076(2.8e-5, 2.8e-8, 1e9))
        assertEquals("CURVE_AGREES", w.physicsClass9076(5e-8, 4e-8, 1e9))
        assertEquals("PRICE_DISAGREES", w.physicsClass9076(5e-7, 1e-8, 1e9))
        assertEquals("NO_CURVE_PRICE", w.physicsClass9076(5e-7, null, 1e9))
        assertNull("a raw-unit supply is no curve supply", w.curveSupply9076(1e15, true))
        assertEquals(2e9, w.curveSupply9076(2e9, true)!!, 0.0)
        assertEquals("off pump.fun the supply is not judged here", 1e15, w.curveSupply9076(1e15, false)!!, 0.0)
        assertNull(w.curveSupply9076(null, true))
        assertTrue(w.physicsLine9076().startsWith("curvePhysics9076{"))
    }

    @Test fun wired() {
        assertTrue(src("engine/truth/ForwardReturnLabeler7731.kt").contains("VaultFollow9076.follow9076(ts.mint, l, nowMs)"))
        assertTrue(src("engine/truth/ResearchFollow8884.kt").contains("(try { VaultFollow9076.upgrade9076(line) } catch (_: Throwable) { null })?.let { ResearchRows8877.note8877(it, nowMs); return }"))
        assertTrue(src("engine/truth/ResearchEvidence9043.kt").contains("\"VAULT_9076:\")"))
        assertTrue(src("engine/PipelineHealthCollector.kt").contains("VaultFollow9076.statusLine9076()"))
        assertTrue(src("engine/truth/PrintWitness8750.kt").contains("\${physicsLine9076()}"))
    }
}
