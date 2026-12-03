package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PerTokenRank9144
import com.lifecyclebot.engine.truth.PerTokenRank9144.Scorer9144
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9229 — the band under $30k held two coin sets: the model's top fifth at $10k-$30k won on every measured day (+10 to
 * +30 %, 49-69 % win), under $10k its median was -3.5 % with 13-28 % wins; on the 2 Dec launch paths every lane's picks under
 * $10k lost except PROJECT_SNIPER. Each lane's own labels now judge the two apart. The prior is unchanged ($100k and over).
 */
class Aate9229TenKBandTest {
    @Test fun tenKIsItsOwnBand() {
        assertEquals(0, PerTokenRank9144.capBand9226(9_999.0))
        assertEquals(1, PerTokenRank9144.capBand9226(10_000.0))
        assertEquals(1, PerTokenRank9144.capBand9226(29_999.0))
        assertFalse("no prior on either small band", PerTokenRank9144.bandLosesPure9226(0, 0, Double.NaN, Double.NaN))
        assertTrue("its own losing record closes it", PerTokenRank9144.bandLosesPure9226(0, 60, -6.0, 1.5))
        // 300 coins: under $10k lose, $10k-$30k win; the two are graded apart
        val rows = (0 until 300).map { i -> doubleArrayOf(i.toDouble(), i.toDouble(), if (i % 2 == 0) -8.0 - (i % 3) else 12.0 + (i % 3), 2.0,
            if (i % 2 == 0) 6_000.0 else 22_000.0) }
        val st = PerTokenRank9144.bandStats9226(rows, Scorer9144.MODEL)
        assertTrue(st[0][0].toInt() >= 30 && st[0][1] < -7.0)
        assertTrue(st[1][0].toInt() >= 30 && st[1][1] > 11.0)
        assertEquals(-1, PerTokenRank9144.bandVerdict9226(st[0][0].toInt(), st[0][1], st[0][2]))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/truth/PerTokenRank9144.kt").readText().contains("listOf(\"<10k\", \"10-30k\""))
    }

    @Test fun theDataMapCarriesTheChange() {
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 334. The smallest cap band is split at \$10k (9229)"))
    }
}
