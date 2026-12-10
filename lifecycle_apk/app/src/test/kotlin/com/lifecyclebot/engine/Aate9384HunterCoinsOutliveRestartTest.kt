package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HunterTape9384 as T
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/** V5.0.9384 — the runner hunter's tracked coins are saved every 2 min and put back after a restart under 5 min. */
class Aate9384HunterCoinsOutliveRestartTest {
    @Test fun aCoinRoundTrips() {
        val bars = listOf(doubleArrayOf(10.0, 1e-7, 1.2e-7, 0.9e-7, 1.1e-7, 3.0, 1.0, 0.5, 0.1), doubleArrayOf(20.0, 1.1e-7, 1.5e-7, 1.0e-7, 1.4e-7, 5.0, 2.0, 0.9, 0.2))
        val c = T.Saved("Mint9384AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAApump", 1_000L, false, 0b11, true, 1, false, 2_000L, 2L, bars,
            listOf(doubleArrayOf(1.0, 2.0, 13.5, 1.0)))
        val bo = ByteArrayOutputStream()
        T.write(DataOutputStream(bo), 5_000L, 4_000L, listOf(c))
        val r = T.read(DataInputStream(ByteArrayInputStream(bo.toByteArray())))!!
        assertEquals(5_000L, r.savedAtMs); assertEquals(4_000L, r.chainNowMs); assertEquals(1, r.coins.size)
        val x = r.coins[0]
        assertEquals(c.mint, x.mint); assertEquals(0b11, x.crossed); assertTrue(x.picked); assertEquals(2, x.bars.size)
        assertEquals(1.4e-7, x.bars[1][4], 1e-13); assertEquals(13.5, x.scored[0][2], 0.0); assertEquals(1.0, x.scored[0][3], 0.0)
    }

    @Test fun aForeignOrCutFileIsRefusedAndAnOldSaveIsNotRestored() {
        assertNull(T.read(DataInputStream(ByteArrayInputStream(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)))))
        val bo = ByteArrayOutputStream(); T.write(DataOutputStream(bo), 1L, 1L, listOf(T.Saved("m", 1L, false, 0, false, 0, false, 1L, 0L, listOf(DoubleArray(9)), emptyList())))
        assertNull(T.read(DataInputStream(ByteArrayInputStream(bo.toByteArray().copyOf(bo.size() - 6)))))
        assertTrue(T.restorable(0L, T.MAX_GAP_MS_9384)); assertFalse(T.restorable(0L, T.MAX_GAP_MS_9384 + 1)); assertFalse(T.restorable(10L, 0L))
    }

    @Test fun theWiring() {
        val h = File("src/main/kotlin/com/lifecyclebot/engine/truth/RunnerHunter9230.kt").readText()
        assertTrue(h.contains("        saveSoon9384(nowMs)\n    }"))
        assertTrue(h.contains("restore9384(ctx)   // V5.0.9384"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9384."))
    }
}
