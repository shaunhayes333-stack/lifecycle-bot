package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchReplay8744
import com.lifecyclebot.engine.truth.LaunchSniper8748
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9212 — the 3 Dec 03:08 report, 10 minutes after a restart: four of six armed launch fires were on coins 52-56
 * minutes old at caps of $13,932 to $395,927. The tracker starts empty, so the first three live buys it saw of an old coin
 * met "cap $5k, 3 buys in 60 s". A fire is the launch reaching its cap in front of this process.
 */
class Aate9212LaunchFireIsACrossingTest {
    private val s = LaunchSniper8748

    @Test fun aFireNeedsTheCrossingSeenOrTheCoinHeardFromBirth() {
        assertTrue("heard at birth, already over the cap on the dev's own buy", s.crossingSeen9212(0L, false))
        assertTrue(s.crossingSeen9212(LaunchReplay8744.LIVE_LAG_MS_8748, false))
        assertFalse("first seen 16 s old and never under the cap", s.crossingSeen9212(LaunchReplay8744.LIVE_LAG_MS_8748 + 1_000L, false))
        assertFalse("AYqrdN: first seen 3,111 s old at $395,927", s.crossingSeen9212(3_111_000L, false))
        assertTrue("first seen late but under the cap, then crossed", s.crossingSeen9212(120_000L, true))
        assertFalse("an unset age proves nothing", s.crossingSeen9212(-1L, false))
    }

    @Test fun wired() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/LaunchSniper8748.kt").readText()
        val seen = src.indexOf("if (s.firstAgeMs9212 < 0L) s.firstAgeMs9212 = eventMs - s.bornMs")
        val below = src.indexOf("if (live && result != null && cap < result.rule.capUsd) s.belowCap9212 = true")
        val trigger = src.indexOf("if (triggers8748(result.rule, cap, s.buys.size, s.totalBuys)) {")
        val guard = src.indexOf("if (!crossingSeen9212(s.firstAgeMs9212, s.belowCap9212)) lateFirstSight9212.incrementAndGet()")
        val fire = src.indexOf("else fires.add(Fire(mint, recvMs, eventMs - s.bornMs, cap, result.rule.id,")
        assertTrue("the first sight and the under-cap print are noted before the trigger is read", seen in 0 until below && below < trigger)
        assertTrue("the trigger is spent either way; only a seen crossing fires", trigger < guard && guard < fire)
        assertTrue(src.contains("noBirth=\${unborn.get()} \${lateFirstSightLine9212()} "))
        assertTrue(s.lateFirstSightLine9212().startsWith("lateFirstSight9212="))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 318. A launch fire is a crossing this process saw (9212)"))
    }
}
