package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AuthorityTable8887
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** V5.0.9699 — the authority pass made in the lab process reads back as the pass this process makes, bit for bit. */
class Aate9699LabAuthorityTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun theLabsFileIsTheSamePassBitForBit() {
        val now = 1_798_000_000_000L
        val rows = tmp.newFile("rows.jsonl")
        rows.bufferedWriter().use { w ->
            for (i in 0 until 900) for (h in AuthorityTable8887.HORIZONS_8887) {
                val at = now - h - (i + 1) * 60_000L
                val net = if (i % 17 == 0) "null" else (i % 41 - 20 + i / 1000.0).toString()
                w.write("{\"t\":$at,\"horizonMs\":$h,\"mint\":\"Mint${i % 300}\",\"lane\":\"${if (i % 2 == 0) "EXPRESS" else "CORE"}\",\"admitted\":${i % 3 == 0}," +
                    "\"stage\":\"BASE_\u00e9\",\"setup\":\"S${i % 5}\",\"pred\":${i % 7},\"v3\":${i % 40},\"mcap\":${1000 + i},\"liq\":${500 + i},\"net\":$net,\"reason\":\"NATIVE_READY\"}\n")
            }
            w.write("{\"t\":1,\"horizonMs\":36")   // the writer is mid-line
        }
        val (here, back) = AuthorityTable8887.roundTripForTest9699(rows, now, tmp.newFile("out.bin"))
        assertTrue("the fixture must grade cells", here.contains("EXPRESS") && here.contains("CORE"))
        assertEquals(here, back)
    }
}
