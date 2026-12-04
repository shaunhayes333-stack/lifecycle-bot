package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.RunnerHunter9230
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9251 — the runner hunter starts at 35 SOL of cap (was 60): every first close over 35 / 45 SOL paid +9.0 / +10.0 %
 * unselected; retrained on 62,263 crossings (22 Nov - 4 Dec), walk-forward picks n1,605 (178 a day) +12.8 % +/- 2.9 against
 * n1,099 (122 a day) +13.0 % +/- 3.5 on the old levels.
 */
class Aate9251HunterLevelsTest {
    @Test fun theLevelsStartAtTheFirstBar() {
        // superseded by V5.0.9252 — level 0.0 (the launch's first closed bar, the minimum cap) leads the list; was 35.0 first
        assertArrayEquals(doubleArrayOf(0.0, 35.0, 45.0, 60.0, 100.0, 150.0, 220.0, 330.0, 500.0, 750.0, 1_100.0), RunnerHunter9230.THR_SOL_9230, 0.0)
        assertEquals(15.35, RunnerHunter9230.SHIPPED_MEAN_9230, 0.0)
        val m = RunnerHunter9230.parseModel9230(File("src/main/assets/${RunnerHunter9230.ASSET_9230}").readText())
        assertEquals(150, m.trees)
        assertEquals(12.75, m.cut, 0.01)
        assertTrue(File("src/main/assets/${RunnerHunter9230.ASSET_9230}").readText().contains("first bar and cap levels 35..1100 SOL"))
    }

    @Test fun theDataMapCarriesTheChange() {
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 356. The hunter's levels start where the money is (9251)") && File("../../docs/DATA_MAP.md").readText().contains("## 357. From the first bar (9252)"))
    }
}
