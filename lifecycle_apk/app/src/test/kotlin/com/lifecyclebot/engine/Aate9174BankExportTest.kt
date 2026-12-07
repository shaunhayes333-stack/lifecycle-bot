package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File

/** V5.0.9174 — the owner's export of every data store: data stores only, no settings, no file holding a real secret. */
class Aate9174BankExportTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun onlyDataStoresAndNothingNamedLikeAKey() {
        for (ok in listOf("trade_history.db", "lifecycle_trades.db", "runner_rows_8861.bin", "edge_dataset_8537.jsonl", "mind_8842.json",
                "research_seed_8990.bin", "launch_hour_8628.db", "permanent_coin_grades.db", "stop_learner_8042.txt")) assertNull(ok, BankExport9174.refusal9174(ok))
        for (bad in listOf("prefs_offload_8501.db", "bot_config.json", "wallet_ledger_8860.bin", "host_wallet_token_tracker.json",
                "hl_secure_8795.xml", "aate_signed_tx_8085.db", "voices.bin", "trade_history.db-wal", "trade_history.db-journal",
                "heapmap_last_8866.txt", "api_keys.json", "mnemonic.txt", "private.bin"))
            assertEquals(bad, "NAME_SENSITIVE", BankExport9174.refusal9174(bad))
        assertEquals("NOT_A_DATA_STORE", BankExport9174.refusal9174("cached_sound.ogg"))
    }

    @Test fun aFileHoldingASecretIsFoundEvenAcrossTheReadBoundary() {
        val secret = "5KJvsngHeMpm884wtkJNzQGaCErckhHJBGFsvd3VyK5qMZXj3hS".toByteArray()
        val big = ByteArray((1 shl 20) + 200) { 'a'.code.toByte() }
        secret.copyInto(big, (1 shl 20) - 10)   // straddles the first 1 MB read
        assertTrue(BankExport9174.holdsSecret9174(ByteArrayInputStream(big), listOf(secret)))
        val clean = ByteArray((1 shl 20) + 200) { 'a'.code.toByte() }
        assertFalse(BankExport9174.holdsSecret9174(ByteArrayInputStream(clean), listOf(secret)))
        assertFalse("a short value is never a key", BankExport9174.holdsSecret9174(ByteArrayInputStream("abc".toByteArray()), listOf("abc".toByteArray())))
        assertEquals(3, BankExport9174.indexOf9174("xyzabc".toByteArray(), "abc".toByteArray()))
        assertEquals(-1, BankExport9174.indexOf9174("xyzab".toByteArray(), "abc".toByteArray()))
    }

    @Test fun itRunsOnlyOnTheOwnersTapAndNeverWalksSettingsOrCache() {
        val s = src("engine/BankExport9174.kt")
        assertTrue(s.contains("onEnter { it.name != \"shared_prefs\" && it.name != \"cache\" }"))
        assertTrue("unreadable counts as holding a secret", s.contains("catch (_: Throwable) { true }) \"HOLDS_A_SECRET_OR_UNREADABLE\""))
        assertTrue(s.contains("MultiChainWalletVault6546.load(app)?.let { out.add(it.mnemonic); out.add(it.solanaPrivateKeyB58) }"))
        assertTrue(s.contains("com.lifecyclebot.hyperliquid.HlSettings.read(app)?.let { out.add(it.agentKey) }"))
        val ui = src("ui/PipelineHealthActivity.kt")
        assertTrue(ui.contains("findViewById<Button>(R.id.copyButton).setOnLongClickListener { offerBankExport9174(); true }"))
        assertTrue(ui.contains("com.lifecyclebot.engine.BankExport9174.start9174(app)"))
        assertTrue(BankExport9174.offer9174().contains("never included"))
        assertTrue(src("engine/DiagnosisBrief8438.kt").contains("BankExport9174.statusLine9174()"))
        assertTrue(BankExport9174.statusLine9174().startsWith("bankExport9174[none taken]"))
    }
}
