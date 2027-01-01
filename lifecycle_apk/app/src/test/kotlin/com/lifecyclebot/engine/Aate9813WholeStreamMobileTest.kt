package com.lifecyclebot.engine

import com.lifecyclebot.network.FreeTape9725
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9813 (R274) — Wi-Fi always has the whole pump.fun trade stream; on mobile data the owner's Settings switch decides. */
class Aate9813WholeStreamMobileTest {
    @Test fun wifiAlwaysMobileBySwitch() {
        assertTrue(FreeTape9725.wholeStreamAllowed9813(metered = false, mobileOn = false))
        assertTrue(FreeTape9725.wholeStreamAllowed9813(metered = false, mobileOn = true))
        assertTrue(FreeTape9725.wholeStreamAllowed9813(metered = true, mobileOn = true))
        assertFalse(FreeTape9725.wholeStreamAllowed9813(metered = true, mobileOn = false))
    }

    @Test fun offOnMobileTheCoinsKeepTheirOwnStreams() {
        val tape = File("src/main/kotlin/com/lifecyclebot/network/HeliusCurveTape8354.kt").readText()
        val i = tape.indexOf("if (!FreeTape9725.applyMobile9813(nowMs)) {")
        assertTrue(i > 0 && i < tape.indexOf("feedOf10017(helius, FreeTape9725.carries(nowMs))"))   // V5.0.10017
        assertTrue(tape.substring(i, i + 400).contains("apply(Source8354.HELIUS_PER_MINT, Transport8354.NONE, nowMs)"))
    }

    @Test fun theSwitchIsInSettingsAndSaved() {
        assertTrue(File("src/main/res/layout/dialog_settings.xml").readText().contains("@+id/switchWholeStreamMobile9813"))
        val cfg = File("src/main/kotlin/com/lifecyclebot/data/BotConfig.kt").readText()
        assertTrue(cfg.contains("putBoolean(com.lifecyclebot.network.FreeTape9725.MOBILE_SETTING_KEY_9813, cfg.wholeStreamOnMobile9813)"))
        assertTrue(cfg.contains("wholeStreamOnMobile9813 = p.getBoolean(com.lifecyclebot.network.FreeTape9725.MOBILE_SETTING_KEY_9813, true)"))
    }
}
