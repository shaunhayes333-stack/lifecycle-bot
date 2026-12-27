package com.lifecyclebot.perps

import com.lifecyclebot.engine.truth.AssetClass
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class Aate9769CryptoMintOccupancyTest {
    private val wbtc = "3NZ9JMVBmGAqocybic2c7LQCJScmgsAZ6vQqTDzcqmJh"
    private val kmno = "KMNo3nJsBXfcpJTVhZcXLW7RmTwTt4GVFE7suUBo9sS"

    @Test fun restoredDynamicWbtcBlocksStaticWbtcAndTheReverseBeforePaperDebit() {
        val crypto = AssetClass.CRYPTO_ALT
        val meme = AssetClass.SOLANA_TOKEN
        fun same(a: String, b: String, desk: AssetClass = crypto) =
            CryptoMintOccupancy9769.samePaperAsset(a, desk, b, crypto)
        assertTrue(same("solana|$wbtc", wbtc))
        assertTrue(same(wbtc, "solana|$wbtc"))
        assertTrue(same(wbtc, wbtc, meme)) // preserve the existing exact-key guard
        assertTrue(same(wbtc, "solana|$wbtc", meme))
        assertFalse(same("solana|$wbtc", kmno))
        assertFalse(same("solana|$wbtc", wbtc.dropLast(1) + "H"))
        assertFalse(same("base|$wbtc", wbtc))
    }

    @Test fun pixelCannotBeDebitedTwiceAcrossCryptoAndMoonshot() {
        val pixel = "EkDGB5fbPXiRmDDjxKcC7dFjzvFZj2KT9t7oeyyPx4SX"
        val crypto = AssetClass.CRYPTO_ALT
        val meme = AssetClass.SOLANA_TOKEN
        fun matches(held: String, first: AssetClass, incoming: String, second: AssetClass) =
            CryptoMintOccupancy9769.samePaperAsset(held, first, incoming, second)
        assertTrue(matches("solana|$pixel", crypto, pixel, meme))
        assertTrue(matches(pixel, meme, "solana|$pixel", crypto))
        assertFalse(matches("solana|$pixel", crypto, wbtc, meme))
        assertFalse(matches("solana|$pixel", crypto, pixel.dropLast(1) + 'x', meme))
        assertFalse(matches("base|$pixel", crypto, pixel, meme))
        assertFalse(matches("solana|$pixel", crypto, pixel, AssetClass.STOCK))
        assertFalse(matches(pixel, AssetClass.FOREX, "solana|$pixel", crypto))
    }

    @Test fun overlapAndPendingConfirmationBlockOnlyThatMintAndBook() = runTest {
        val gate = CryptoMintOccupancy9769()
        val receipt = CompletableDeferred<Unit>()
        val alias = requireNotNull(DynamicAltTokenRegistry.solanaMintOf8866("solana|$wbtc"))
        var pending = false
        val sent = mutableListOf<String>()
        launch {
            assertTrue(gate.attempt(alias, true, { false }) {
                sent += "dynamic"
                receipt.await()
                pending = true
            })
        }
        runCurrent()
        assertTrue(gate.claimed(wbtc, true))
        assertFalse(gate.attempt(wbtc, true, { false }) { sent += "duplicate" })
        assertTrue(gate.attempt(kmno, true, { false }) { sent += "different mint" })
        assertTrue(gate.attempt(wbtc, false, { false }) { sent += "different book" })
        receipt.complete(Unit)
        runCurrent()
        assertFalse(gate.claimed(wbtc, true))
        assertFalse(gate.attempt(wbtc, true, { pending }) { sent += "pending duplicate" })
        pending = false
        assertTrue(gate.attempt(wbtc, true, { pending }) { sent += "fresh re-entry" })
        assertEquals(listOf("dynamic", "different mint", "different book", "fresh re-entry"), sent)
    }

    @Test fun throwingSubmissionReleasesTheInProcessClaim() = runTest {
        val gate = CryptoMintOccupancy9769()
        val result = runCatching { gate.attempt(wbtc, false, { false }) { error("test") } }
        assertTrue(result.isFailure)
        assertFalse(gate.claimed(wbtc, false))
        assertTrue(gate.attempt(wbtc, false, { false }) {})
    }

    @Test fun liveAndPaperUseTheSameClaimAndTheReducerChecksBeforeDebit() {
        val root = File("src/main/kotlin/com/lifecyclebot")
        val scanner = root.resolve("perps/CryptoAltTrader.kt").readText()
        val selected = scanner.substringAfter("for ((signal, verdict) in v3Filtered)")
        assertTrue(selected.indexOf("spotOccupied9769(mint9769, scanPaper7803)") in
            0 until selected.indexOf("evictWeakestForReplacement(signal.score"))
        assertTrue(scanner.contains("mintOccupancy9769.attempt(mint, paper,"))
        assertTrue(scanner.contains("entries.findPending(mint, mode)"))
        assertTrue(scanner.contains("entries.findPending(\"solana|\$mint\", mode)"))
        val tx = root.resolve("engine/truth/CanonicalPaperTransaction6486.kt").readText()
            .substringAfter("val duplicateOpenSameMode6605")
        assertTrue(tx.indexOf("CryptoMintOccupancy9769.samePaperAsset(") in
            0 until tx.indexOf("PaperAccountLedger6430.onBuyAtomic6632("))
        assertTrue(tx.contains("p.mode.equals(incomingMode6605, ignoreCase = true)"))
    }
}
