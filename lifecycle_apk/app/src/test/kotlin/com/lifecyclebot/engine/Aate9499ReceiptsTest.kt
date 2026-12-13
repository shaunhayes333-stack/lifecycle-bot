package com.lifecyclebot.engine

import com.lifecyclebot.engine.WholeExitExport9499.Owner
import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal

class Aate9499ReceiptsTest {
    @Test fun allSeventeenFinalNetsStaySeparateFromSaleSliceTotals() {
        val ledger = WholeExitExport9499()
        val nets = listOf(824003, -2676343, 20977853, -9719331, -8088738, -7011768, -5992822,
            -7118966, -3493705, -233182, -3689695, -5271591, 43576860, -20808755, -980759, 37399407, -11191152)
        nets.forEachIndexed { i, n ->
            ledger.add("lot$i", "mint$i", "evt$i", true, BigDecimal.valueOf(n.toLong(), 9).toPlainString(),
                if (i in setOf(2, 12, 15)) Owner.MANUAL else Owner.AUTOMATIC)
        }
        val r = ledger.rows().toMap()
        assertEquals("0.016501316", r["LIVE finalized positions net (SOL)"])
        assertEquals("0.101954120", r["LIVE finalized MANUAL net (SOL)"])
        assertEquals("-0.085452804", r["LIVE finalized AUTOMATIC net (SOL)"])
        assertEquals("1", r["LIVE finalized AUTOMATIC positive"])
        assertEquals("13", r["LIVE finalized AUTOMATIC negative"])
    }

    @Test fun partialsReentryAndConflictsCannotCreateBotWins() {
        val b = WholeExitExport9499()
        b.add("a","mint","slice",false,"0.90",Owner.MANUAL)
        repeat(2) { b.add("a","mint","done",true,"0.12",Owner.AUTOMATIC) }
        b.add("b","mint","new",true,"-0.05",Owner.AUTOMATIC)
        b.add("c","mint","lost",true,"",Owner.AUTOMATIC)
        b.add("d","mint","same",true,"1.0",Owner.AUTOMATIC)
        b.add("e","mint","same",true,"1.0",Owner.AUTOMATIC)
        b.add("f","mint","x",true,"0.33",Owner.AUTOMATIC)
        b.add("f","mint","y",true,"0.12",Owner.AUTOMATIC)
        val r = b.rows().toMap()
        assertEquals("0.07", r["LIVE finalized positions net (SOL)"])
        assertEquals("0.12", r["LIVE finalized MIXED net (SOL)"])
        assertEquals("-0.05", r["LIVE finalized AUTOMATIC net (SOL)"])
        assertEquals("4", r["LIVE unavailable or conflicting terminals"])
        assertEquals("1", r["LIVE duplicate terminal rows"])
        assertEquals("", r["LIVE finalized MANUAL net (SOL)"])
    }
}
