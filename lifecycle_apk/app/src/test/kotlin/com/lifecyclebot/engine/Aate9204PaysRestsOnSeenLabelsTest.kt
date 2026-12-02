package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LabelSight9204
import com.lifecyclebot.engine.truth.PayingCell8723
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9204 — owner, 3 Dec 00:47: "the whole app has been built on misinterpreted data". A label that accepted 3 marks or
 * fewer never saw its coin's low and is optimistic; every record that says a coin PAYS now rests only on labels that saw it.
 */
class Aate9204PaysRestsOnSeenLabelsTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun theVerdictTravelsWithTheLabel() {
        assertEquals("outside a label's learning: no field", "", LabelSight9204.field9204())
        assertFalse(LabelSight9204.seen9204())
        LabelSight9204.with9204(true) {
            assertTrue(LabelSight9204.seen9204())
            assertEquals(",\"sawLow9204\":true", LabelSight9204.field9204())
        }
        LabelSight9204.with9204(false) { assertEquals(",\"sawLow9204\":false", LabelSight9204.field9204()) }
        assertFalse("cleared after", LabelSight9204.seen9204())
        assertTrue(LabelSight9204.rowSeen9204(JSONObject().put("sawLow9204", true)))
        assertFalse("a row from before 9204 is unseen", LabelSight9204.rowSeen9204(JSONObject().put("net", 40.0)))
        assertFalse(LabelSight9204.sawLowPure(false, 3)); assertTrue(LabelSight9204.sawLowPure(false, 4)); assertFalse(LabelSight9204.sawLowPure(true, 50))
    }

    @Test fun thePayingCellFilesOnlySeenLabels() {
        PayingCell8723.resetForTest8723()
        PayingCell8723.learn8723("4tE4fQb2C4pFRG4H3SrfjKY3kUkEWUqN5GETbrrLmeta", "MOONSHOT", 4.0, 20_000.0, 40.0, 1_000L)
        PayingCell8723.seedRow8863(JSONObject().put("t", 2_000L).put("mint", "4tE4fQb2C4pFRG4H3SrfjKY3kUkEWUqN5GETbrrLmeta")
            .put("lane", "MOONSHOT").put("age", 4.0).put("liq", 20_000.0).put("net", 40.0))
        assertTrue(PayingCell8723.statusLine8723().contains("unseenNotFiled9204=2"))
        PayingCell8723.resetForTest8723()
    }

    @Test fun wired() {
        val e = src("engine/truth/EdgeModel8537.kt")
        assertTrue(e.contains("Verdict(p, p.isFinite() && sv != null && authority(sv.selN, sv.selMean, sv.selSe, sv.allMean), key, trained,"))
        assertTrue(e.contains("val tier8868 = tierOf8868(p, sv)"))
        assertTrue("refusals keep every label", e.contains("refuses8715 = p.isFinite() && (stageAuthority8855 ?: (o != null && refusalAuthority8715(o.refN"))
        assertTrue(e.contains("LabelSight9204.field9204() +"))
        assertTrue(e.contains("seedSeen9204(File(f.parentFile, DATASET_FILE))"))
        val a = src("engine/truth/AgreementPocket8874.kt")
        assertTrue(a.contains("if (!LabelSight9204.seen9204()) { unseen9204.incrementAndGet(); return }"))
        assertTrue(a.contains("if (!LabelSight9204.rowSeen9204(o)) { unseen9204.incrementAndGet(); return }"))
        assertTrue(src("engine/truth/DatasetReplay8863.kt").contains(";readyPocket=9203;paysSeen=9204\""))
    }
}
