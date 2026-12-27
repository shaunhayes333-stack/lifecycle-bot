package com.lifecyclebot.engine

import com.lifecyclebot.ui.CryptoEntryPanel9764
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Aate9764CryptoEntryPanelTest {
    private val scanning = CryptoEntryPanel9764(
        allowLive = true, paper = false, botRunning = true, scannerHealthy = true,
        hasRuntime = true, autoTrade = true, paused = false, consistent = true, epoch = 42L,
    )

    @Test fun runningWorkerDoesNotMeanLiveBuysAreEnabled() {
        assertEquals("Live buys off", scanning.copy(allowLive = false).status)
        assertEquals("Paper study", scanning.copy(paper = true, allowLive = false).status)
        assertEquals("Paper study", scanning.copy(paper = true).status)
        assertEquals("PAPER", scanning.copy(paper = true).mode)
        assertEquals("LIVE", scanning.mode)
        assertEquals("Scanning", scanning.status)
    }

    @Test fun independentRuntimeBlocksRemainVisible() {
        assertEquals("AATE stopped", scanning.copy(botRunning = false).status)
        assertEquals("Meme & Markets off", scanning.copy(hasRuntime = false).status)
        assertEquals("Scanner inactive", scanning.copy(scannerHealthy = false).status)
        assertEquals("Auto trade off", scanning.copy(autoTrade = false).status)
        assertEquals("Entries paused", scanning.copy(paused = true).status)
        assertEquals("Mode changing", scanning.copy(consistent = false).status)
        assertEquals("SYNC", scanning.copy(consistent = false).mode)
    }

    @Test fun staleConfirmationCannotArmANewBook() {
        val shown = scanning.copy(allowLive = false, paper = true)
        assertTrue(shown.acceptsConfirmation(shown))
        assertFalse(shown.acceptsConfirmation(shown.copy(paper = false)))
        assertFalse(shown.acceptsConfirmation(shown.copy(epoch = 43L)))
        assertFalse(shown.acceptsConfirmation(shown.copy(consistent = false)))
        assertFalse(shown.acceptsConfirmation(shown.copy(allowLive = true)))
    }

    @Test fun onlyAnExplicitLiveBuyChangeWritesTheCryptoPreference() {
        val ui = File("src/main/kotlin/com/lifecyclebot/ui/CryptoAltActivity.kt").readText()
        assertTrue(ui.contains("requestEntries9764(!state.allowLive)"))
        assertTrue(ui.contains("state.allowLive, ::requestEntries9764"))
        assertTrue(ui.contains(".setPositiveButton(\"Allow live buys\") { _, _ -> saveEntries9764(true, shown) }"))
        val write = ui.substringAfter("private fun saveEntries9764(").substringBefore("private fun updateBrainIndicator()")
        assertTrue(write.contains("!shown.acceptsConfirmation("))
        assertTrue(write.contains("ConfigStore.saveCryptoEntries9764(ctx, enable)"))
        assertTrue(write.indexOf("CryptoAltTrader.reapplySettings9764(ctx)") > write.indexOf("ConfigStore.saveCryptoEntries9764(ctx, enable)"))
        assertFalse(ui.contains("CryptoAltTrader.setLiveMode("))
        assertFalse(ui.contains("CryptoAltTrader.start("))
        assertFalse(ui.contains("CryptoAltTrader.stop("))
    }

    @Test fun marketsCanShowBothDesksWithoutRestartingOrSellingCrypto() {
        val ui = File("src/main/kotlin/com/lifecyclebot/ui/MultiAssetActivity.kt").readText()
        assertTrue(ui.contains("CryptoAltActivity::class.java"))
        assertTrue(ui.contains("cryptoEntryPanel9764(applicationContext)"))
        assertTrue(ui.contains("XsDesk.isRunning8804()"))
        assertFalse(ui.contains("CryptoAltTrader.start("))
        assertFalse(ui.contains("CryptoAltTrader.stop("))
        assertFalse(ui.contains("CryptoAltTrader.closeAllPositions("))
        assertFalse(ui.contains("CryptoAltTrader.setLiveMode("))
    }
}
