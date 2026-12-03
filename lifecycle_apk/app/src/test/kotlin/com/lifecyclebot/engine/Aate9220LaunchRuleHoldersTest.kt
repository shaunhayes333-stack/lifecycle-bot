package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchSniper8748
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9220 — 3 Dec 12:50 on 5.0.9216, 7.8 min: the proven launch rule's evidence was on 21 coins, 18 refused and 3
 * deferred, 17 of the refusals `safety8943{TOP_HOLDER_CONCENTRATION=17}`; the rule itself read
 * `cap$5k buys>=3 tp3x stop20% DOCTRINE +25s n14773 mean+3.7±1.1% exBest+3.2% win19% 2x+6% PROVEN`. 5.0.9219 read a
 * launch-age fire's holders from its own trades; a coin carrying this rule's live armed fire is the same launch.
 */
class Aate9220LaunchRuleHoldersTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun aCoinCarryingTheProvenLaunchRulesLiveFireIsReadAsALaunch() {
        val gate = src("engine/PreTradeHardGate.kt")
        assertTrue(gate.contains("LaunchAge9073.firing9219(mint, nowMs) || com.lifecyclebot.engine.truth.LaunchSniper8748.firing9220(mint, nowMs)"))
        assertTrue("only an ARMED fire inside its own graded window, read without serving it",
            src("engine/truth/LaunchSniper8748.kt").contains("fun firing9220(mint: String, nowMs: Long): Boolean = fires[mint]?.let { it.mint == mint && liveFire8959(it, nowMs) } == true"))
        val mint = "Aate9220NoFire11111111111111111111111111111"
        assertFalse(LaunchSniper8748.firing9220(mint, System.currentTimeMillis()))
        assertNull("a coin with no live fire has no launch read", PreTradeHardGate.launchSingleRead9219(mint, System.currentTimeMillis()))
        assertTrue(PreTradeHardGate.launchHoldersLine9219().contains("launch-age head or proven launch rule"))
    }

    @Test fun theDataMapCarriesTheChange() {
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 326. The proven launch rule's coins are read as launches too (9220)"))
    }
}
