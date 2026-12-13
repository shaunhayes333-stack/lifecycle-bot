package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.NativePricePass9492 as Pass
import com.lifecyclebot.engine.truth.LabelRecovery9492 as Gap
import com.lifecyclebot.engine.truth.LabelMark8386
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Aate9492DecisionEvidenceTest {
    private val now = 1_800_000_000_000L
    private fun mark(mint: String="a", stamp: Long=now-55, read: Long=now) =
        Pass.Read(LabelMark8386(mint,"pool",.001,stamp,read,"TAPE",independentBasis=true))

    @Test fun oneReadPerNativePassIncludingMissingAndContradicted() {
        for (answer in listOf(mark(), Pass.NO_PRICE, Pass.CONTRADICTED)) {
            val ts = Any()
            val pass = Pass(ts, "a", now, "LIVE")
            var reads = 0
            repeat(12) { assertSame(answer,pass.read(ts,"a",now,"LIVE") { reads++; answer }) }
            assertEquals(1,reads)
            val next = Pass(ts,"a",now,"LIVE")
            assertNotSame(answer,next.read(ts,"a",now,"LIVE") { mark() })
        }
    }

    @Test fun neverLendAnotherClockStateMintOrModeAPrice() {
        val ts = Any()
        val pass = Pass(ts,"a",now,"LIVE")
        val m = mark()
        assertSame(m,pass.read(ts,"a",now,"LIVE") { m })
        assertSame(Pass.NO_PRICE,pass.read(Any(),"a",now,"LIVE") { Pass.NO_PRICE })
        assertSame(Pass.NO_PRICE,pass.read(ts,"b",now,"LIVE") { Pass.NO_PRICE })
        assertSame(Pass.NO_PRICE,pass.read(ts,"a",now+1,"LIVE") { Pass.NO_PRICE })
        assertSame(Pass.NO_PRICE,pass.read(ts,"a",now,"PAPER") { Pass.NO_PRICE })
        assertSame(m,pass.read(ts,"a",now,"LIVE") { error("should reuse only the original") })
    }

    @Test fun noFutureObservationOrWrongReadClock() {
        val ts=Any()
        for (wrong in listOf(mark("b"), mark(stamp=now+1), mark(read=now+1))) {
            val pass=Pass(ts,"a",now,"LIVE")
            assertNull(pass.read(ts,"a",now,"LIVE") { wrong }.mark)
        }
    }

    private fun point(t: Long, p: Double=1.0, venue: String="pool", sig: String="s$t") =
        Gap.Print(t+1,t+5,p,venue,sig,1)

    @Test fun signedContemporaneousPrintsOnly() {
        assertTrue(point(now).valid(now,now+5))
        assertFalse(point(now).valid(now,now+4))
        assertFalse(point(now-1).valid(now,now+5))
        assertFalse(point(now,Double.NaN).valid(now,now+100))
        assertFalse(point(now,venue="").valid(now,now+100))
        assertFalse(point(now,sig="").valid(now,now+100))
        assertFalse(Gap.Print(now+1,now+30_002,1.0,"pool","sig",1).valid(now,now+60_000))
        assertFalse(Gap.Print(now+2,now+1,1.0,"pool","sig",1).valid(now,now+60_000))
    }

    @Test fun aTapeMoveCanNeverBecomeARealizedReturn() {
        val result=Gap.evidence(now,now+86_460_000L) { t ->
            when (t-now) {
                0L -> point(t,2.0)
                300_000L -> point(t,3.0)
                3_600_000L -> point(t,8.0,"other")
                14_400_000L -> point(t,4.0,sig="s$now")
                else -> null
            }
        }
        val rows=result.getJSONArray("observations")
        assertEquals(4,rows.length())
        assertEquals(50.0,rows.getJSONObject(0).getDouble("tapeChangePct"),0.0)
        assertEquals("VENUE_CHANGED",rows.getJSONObject(1).getString("state"))
        assertEquals("SAME_TRANSACTION",rows.getJSONObject(2).getString("state"))
        assertEquals("MISSING_PRINT",rows.getJSONObject(3).getString("state"))
        for (i in 1..3) assertTrue(rows.getJSONObject(i).isNull("tapeChangePct"))
        assertFalse(result.has("net"))
    }

    @Test fun incompleteWindowsAndNoReferenceRemainUnscored() {
        val result=Gap.evidence(now,now+300_010L) { t -> point(t) }.getJSONArray("observations")
        for (i in 0..3) {
            assertTrue(result.getJSONObject(i).isNull("tapeChangePct"))
            assertEquals("OPEN_WINDOW",result.getJSONObject(i).getString("state"))
        }
        val missing=Gap.evidence(now,now+361_000L) { t -> if (t==now) null else point(t) }
        assertTrue(missing.isNull("reference"))
        assertEquals("MISSING_REFERENCE",missing.getJSONArray("observations").getJSONObject(0).getString("state"))
    }

    @Test fun decisionFeaturesDoNotMoveWhenTheEntryIsRebased() {
        val p = org.json.JSONObject().put("v",1).put("rawPresent",true).put("assetId","abc")
            .put("lane","MOONSHOT").put("atMs",now).put("mcap",6593.45218126607)
        val row = org.json.JSONObject().put("mint","abc").put("lane","MOONSHOT").put("t",now)
            .put("mcap",10844.4).put("cost",2.99304).put("precursor9049",p)
        fun cap() = com.lifecyclebot.engine.truth.ResearchAsset9085.decisionCap9492(row)
        assertEquals(6593.45218126607,cap(),0.0)
        assertEquals(10844.4,row.getDouble("mcap"),0.0)
        assertEquals(2.99304,row.getDouble("cost"),0.0)
        row.put("mcap",40000)
        assertTrue(cap() < 10000)
        for ((field, bad) in listOf("assetId" to "ABC", "lane" to "CORE", "atMs" to now+1,
            "v" to 2, "rawPresent" to false, "mcap" to -1, "mcap" to org.json.JSONObject.NULL)) {
            val old = p.get(field)
            p.put(field,bad)
            assertTrue(field,cap().isNaN())
            p.put(field,old)
        }
        row.put("precursor9049",org.json.JSONObject.NULL)
        assertTrue(cap().isNaN())
        row.remove("precursor9049")
        assertEquals(40000.0,cap(),0.0)
        row.put("reason","DEX_9015:LOSTMARK8983/NATIVE_READY")
        assertTrue(cap().isNaN())
    }

    @Test fun modelAndEvidenceHaveSeparateWriters() {
        val base=File("src/main/kotlin/com/lifecyclebot/engine")
        val f=base.resolve("truth/ForwardReturnLabeler7731.kt").readText()
        assertTrue(f.contains("nativePass9492?.read(ts, ts.mint, nowMs, observationMode9059)"))
        val full=f.substringAfter("if (pending.size >= pendingCap9463()) {","").substringBefore("val ageMs =")
        assertTrue(full.contains("LaunchHour8628.gap9492"))
        assertFalse(full.contains("pending[key] ="))
        val export=base.resolve("truth/LaunchHour8628.kt").readText()
        assertTrue(export.contains(".put(\"trainingEligible\",false)"))
        assertTrue(export.contains("exportGaps9492(db, w, now, gapMax9492, limits[1])"))
        assertTrue(Gap.PRINT.contains("history_only=0"))
    }
}
