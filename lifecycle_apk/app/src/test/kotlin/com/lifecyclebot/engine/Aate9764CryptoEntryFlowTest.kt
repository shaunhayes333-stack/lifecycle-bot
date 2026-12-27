package com.lifecyclebot.engine

import com.lifecyclebot.perps.CryptoEntryFlow9764
import com.lifecyclebot.perps.CryptoSignalPriority8961
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class Aate9764CryptoEntryFlowTest {
    private fun source(path: String) = File("src/main/kotlin/com/lifecyclebot/$path.kt").readText()

    @Test fun everyWorkerIsRequiredForAHealthyScanner() {
        for (mask in 0..15) {
            assertEquals(mask == 15, CryptoEntryFlow9764.healthy(
                mask and 1 != 0, mask and 2 != 0, mask and 4 != 0, mask and 8 != 0))
        }
    }

    @Test fun onlyTheCurrentActiveLiveBookCanSend() {
        for (mask in 0..31) {
            val refusal = CryptoEntryFlow9764.refusal(mask and 1 != 0, mask and 2 != 0,
                mask and 4 != 0, mask and 8 != 0, mask and 16 != 0)
            assertEquals(mask == 15, refusal == null)
            if (mask and 1 == 0) assertEquals("CRYPTO_TOGGLE_OFF_8043", refusal)
        }
    }

    private data class Signal(val id: String, val score: Int, val plausible: Boolean)
    @Test fun unreachableOffersCannotTakeEverySlotAndTheStudyBookKeepsItsRank() {
        val study = (1..25).map { Signal("unknown|$it", 100 - it, false) }
        val first = Signal("solana|orcaEKTdK7LKz57vaAYr9QeNsVEPfiu6QeMU1kektZE", 65, true)
        val second = Signal("solana|TNSRxcUxoT9xBG3de7PiJyTDYu7kskLqcpddxnEJAS6", 49, true)
        val rows = study + second + first
        assertEquals(study, CryptoSignalPriority8961.order(rows, 25, { 0 }, { it.score }, { 0 }))
        assertEquals(listOf(first, second) + study.take(23), CryptoSignalPriority8961.order(
            rows, 25, { 0 }, { it.score }, { 0 }, { it.plausible }))
        assertEquals(study.take(25), CryptoSignalPriority8961.order(study, 25, { 0 }, { it.score }, { 0 }, { false }))
    }

    @Test fun fanoutNeverRestampsOrCrossesAssets() {
        fun ok(mint: String = "A", price: Double = 1.0, time: Long = 5_000, sources: Int = 1,
               corroborated: Boolean = false) = CryptoEntryFlow9764.usable("A", mint, price, time, 20_000,
            15_000, sources, corroborated)
        assertTrue(ok())
        assertTrue(ok(sources = 3, corroborated = true))
        assertFalse(ok(mint = "a"))
        assertFalse(ok(mint = "other"))
        for (px in listOf(0.0, Double.NaN, Double.POSITIVE_INFINITY, -1.0)) assertFalse(ok(price = px))
        for (ts in listOf(0L, 4_999L, 20_001L)) assertFalse(ok(time = ts))
        assertFalse(ok(sources = 0))
        assertFalse(ok(sources = 2))
    }

    @Test fun onlyDeliberateSettingsChangesOwnTheSwitchAndPublicationPrecedesReapply() {
        val cfg = source("data/BotConfig")
        assertTrue(cfg.contains("if (!prefs(ctx).contains(\"crypto_alts_enabled\"))"))
        val sheet = source("ui/SettingsBottomSheet")
        assertFalse(sheet.contains("switchCryptoAltsTrader.setOnCheckedChangeListener"))
        assertTrue(sheet.contains("cryptoAltsEnabled = switchCryptoAltsTrader.isChecked"))
        assertTrue(source("ui/MainActivity").contains("cryptoChange9764 = newConfig.cryptoAltsEnabled.takeIf"))
        val save = source("ui/BotViewModel").substringAfter("fun saveSettings9764(")
        val write = save.indexOf("ConfigStore.save(ctx, cfg)")
        val disable = save.indexOf("ConfigStore.saveCryptoEntries9764(ctx, false)")
        val enable = save.indexOf("ConfigStore.saveCryptoEntries9764(ctx, true)")
        assertTrue(disable in 0 until write && write < enable && enable < save.indexOf("CryptoAltTrader.reapplySettings9764(ctx)"))
        assertTrue(File("src/main/res/layout/dialog_settings.xml").readText().contains("switchCryptoAltsTrader"))
    }

    @Test fun marketsRechecksTheStockDeskAfterTheBuild() {
        fun may(gate: String? = null, exact: Boolean = true, occupied: Boolean = false, budget: Double = 0.1,
                committed: Double = 0.05, amount: Double = 0.05) =
            com.lifecyclebot.xstocks.XsRecovery8961.maySign9764(gate, exact, occupied, budget, committed, amount, 0.02)
        assertTrue(may())
        for (why in listOf("BRAIN_NOT_ARMED", "LIVE_OFF", "STOP_HIT_SWITCH_LIVE_OFF_AND_ON")) assertFalse(may(why))
        assertFalse(may(exact = false))
        assertFalse(may(occupied = true))
        assertFalse(may(committed = 0.051))
        assertFalse(may(amount = 0.019))
        assertFalse(may(budget = Double.NaN))
        assertTrue(source("xstocks/XsDesk").contains("pendingEntryLivePositions8418().values"))
        assertTrue(source("perps/MarketsLiveExecutor").contains("XsDesk.maySign9764("))
        val spot = source("engine/UniversalBridgeEngine").substringAfter("if (spotBuy9764) {")
        assertTrue(spot.indexOf("allowSpot9764?.invoke()") in 0 until spot.indexOf("wallet.signSendAndConfirm("))
    }

    @Test fun rankAndPriceDoNotReplaceCanonicalTradeProof() {
        val scan = source("perps/CryptoAltTrader")
        val rank = scan.indexOf("val topDyn = CryptoSignalPriority8961.order")
        val refresh = scan.indexOf("refreshSelected9764(topDyn)")
        assertTrue(rank in 0 until refresh && refresh < scan.indexOf("for ((signalIndex6567, sig) in topDyn"))
        assertTrue(scan.contains("pricedForNextScan9764.drainTo(warmedIds9764)"))
        assertTrue(scan.contains("LEVERAGE_VENUE_AVAILABLE_7183 && market.symbol.uppercase()"))
        assertTrue(scan.indexOf("else liveEntryRefusal9764()") in 0 until scan.indexOf("markDispatch(canonicalCryptoIntent6565)"))
        assertTrue(scan.contains("CanonicalEntryAuthority6551.submit("))
        assertTrue(scan.contains("freshDynamicEntryBasis7275(signal, isSpot"))
        val registry = source("perps/DynamicAltTokenRegistry")
        assertTrue(registry.contains("registry[canonicalIdentity6544(\"solana\", mint)]"))
        assertTrue(registry.contains("CryptoEntryFlow9764.usable(mint,"))
    }
}
