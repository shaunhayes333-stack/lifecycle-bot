package com.lifecyclebot.engine

import com.lifecyclebot.network.ChainLaunchFeed8179
import com.lifecyclebot.network.MarketKey9107
import com.lifecyclebot.network.QuoteTruth8952
import org.junit.After
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class Aate9320QuoteIdentityTest {
    private val mint = "FE3Ks2qEkpqELyJzGaGPKQePM1wwawTJR6csS1pApump"
    private val other = "HMJBpHAaDYYm3D9mWYQ31wu4oEm7k3xThd3SfBFzpump"
    private val quote = "XsDoVfqeBukxuZHWhdvWHBhgEHjGNst4MLodqsJHzoB"

    @Before @After fun clear() { QuoteTruth8952.resetForTest8952() }

    private fun field(name: String) = QuoteTruth8952::class.java.getDeclaredField(name).apply { isAccessible = true }
    private fun unread() { field("loaded9107").setBoolean(QuoteTruth8952, false) }
    private fun checkpoint() = Files.createTempDirectory("aate-quote-9320").toFile().resolve("pairs.txt")

    @Test fun authenticatedPairIsNonSolBeforeTheFirstTradePrice() {
        QuoteTruth8952.notePair9106(mint, quote)
        assertEquals(quote, QuoteTruth8952.quoteMintOf9105(mint))
        assertTrue(QuoteTruth8952.nonSol8952(mint))
        assertEquals("PUMP_PAIRED_ASSET", MarketKey9107.of9107(mint))
        assertNull("unknown quote rate cannot become a unit SOL conversion", QuoteTruth8952.lamportFactor9106(mint, 1_000L))
    }

    @Test fun unpricedTradeQuoteStillProtectsTheAccountUnits() {
        QuoteTruth8952.noteQuoteMint9105(quote, mint, Double.NaN, false, 1_000L)
        assertTrue(QuoteTruth8952.nonSol8952(mint))
        assertNull(QuoteTruth8952.lamportFactor9106(mint, 1_000L))
    }

    @Test fun stableQuoteIdentityIsKeptWithoutFabricatingAMarketRate() {
        QuoteTruth8952.notePair9106(mint, ChainLaunchFeed8179.USDC_8179)
        assertTrue(QuoteTruth8952.nonSol8952(mint))
        assertEquals("PUMP_PAIRED_USDC", MarketKey9107.of9107(mint))
        assertEquals(ChainLaunchFeed8179.USDC_8179, QuoteTruth8952.quoteMintOf9105(mint))
    }

    @Test fun ordinarySolAndAnotherMintKeepTheirOwnIdentity() {
        QuoteTruth8952.notePair9106(mint, quote)
        QuoteTruth8952.notePair9106(other, ChainLaunchFeed8179.WSOL_8179)
        assertFalse(QuoteTruth8952.nonSol8952(other))
        assertNull(QuoteTruth8952.quoteMintOf9105(other))
        assertEquals(1.0, requireNotNull(QuoteTruth8952.lamportFactor9106(other, 1_000L)), 0.0)
    }

    @Test fun retainedExactQuoteSurvivesIndependentKindCacheEviction() {
        QuoteTruth8952.noteNonSol8952(mint, QuoteTruth8952.OTHER, Double.NaN, 1_000L)
        QuoteTruth8952.notePair9106(mint, quote)
        (QuoteTruth8952::class.java.getDeclaredField("nonSol").apply { isAccessible = true }
            .get(QuoteTruth8952) as MutableMap<*, *>).clear()
        assertTrue(QuoteTruth8952.nonSol8952(mint))
        assertNull(QuoteTruth8952.lamportFactor9106(mint, 1_000L))
    }

    @Test fun quoteMintProducerUsesTheSameTrimmedFullMintAsItsReaders() {
        QuoteTruth8952.noteQuoteMint9105(quote, " $mint ", Double.NaN, false, 1_000L)
        assertEquals(quote, QuoteTruth8952.quoteMintOf9105(mint))
        assertTrue(QuoteTruth8952.nonSol8952(" $mint "))
        assertNull(QuoteTruth8952.lamportFactor9106(mint, 1_000L))
    }

    @Test fun unreadRegistryCannotCertifyDefaultSolBeforeRestore() {
        unread()
        assertFalse(QuoteTruth8952.quoteIdentityReady9320(mint))
        assertNull(QuoteTruth8952.lamportFactor9106(mint, 1_000L))
        assertEquals("PUMP_QUOTE_UNKNOWN", MarketKey9107.of9107(mint))
    }

    @Test fun observedPairIsUsableWhileItsOldRegistryIsStillUnavailable() {
        unread()
        QuoteTruth8952.notePair9106(mint, quote)
        assertTrue(QuoteTruth8952.quoteIdentityReady9320(mint))
        assertTrue(QuoteTruth8952.nonSol8952(mint))
        assertEquals("PUMP_PAIRED_ASSET", MarketKey9107.of9107(mint))
        assertNull(QuoteTruth8952.lamportFactor9106(mint, 1_000L))
        assertFalse(QuoteTruth8952.quoteIdentityReady9320(other))
    }

    @Test fun absentRegistryCompletesRestoreWithoutInventingAPair() {
        val f = checkpoint()
        try {
            unread()
            assertTrue(QuoteTruth8952.restorePairs9320(f))
            assertTrue(QuoteTruth8952.quoteIdentityReady9320(mint))
            assertEquals(1.0, requireNotNull(QuoteTruth8952.lamportFactor9106(mint, 1_000L)), 0.0)
        } finally { f.parentFile.deleteRecursively() }
    }

    // V5.0.9902 — superseded by V5.0.9896 (R950): one bad line is skipped and counted, never a failed book. 9320 refused the
    // whole file for one bad row, so every good pair in it stayed unread (LOAD_FAILED, retried every second) and those coins
    // had no quote basis. The good row loads; the bad row is counted and is not written back.
    @Test fun malformedRowIsSkippedAndCountedWhileTheGoodRowsLoad() {
        val f = checkpoint()
        try {
            f.writeText("$mint $quote\ninvalid-row\n")
            unread()
            assertTrue(QuoteTruth8952.restorePairs9320(f))
            assertEquals(quote, QuoteTruth8952.quoteMintOf9105(mint))
            assertTrue(QuoteTruth8952.quoteIdentityReady9320(mint))
            assertTrue(QuoteTruth8952.nonSol8952(mint))
            assertEquals(1, field("restoreSkipped9896").getInt(QuoteTruth8952))
            assertTrue(QuoteTruth8952.statusLine8952().contains("skipped9896=1"))
            assertTrue(QuoteTruth8952.savePairs9320(f, 5_000L))
            assertFalse(f.readText().contains("invalid-row"))
            assertTrue(f.readText().contains("$mint $quote"))
        } finally { f.parentFile.deleteRecursively() }
    }

    @Test fun nullStorageDoesNotPermanentlyMarkTheRegistryLoaded() {
        unread()
        assertFalse(QuoteTruth8952.restorePairs9320(null))
        assertFalse(QuoteTruth8952.quoteIdentityReady9320(mint))
        val f = checkpoint()
        try {
            f.writeText("$mint $quote\n")
            assertTrue(QuoteTruth8952.restorePairs9320(f))
            assertEquals(quote, QuoteTruth8952.quoteMintOf9105(mint))
        } finally { f.parentFile.deleteRecursively() }
    }

    @Test fun observedMappingWinsAnOlderDiskMappingDuringRestore() {
        val f = checkpoint()
        try {
            f.writeText("$mint $quote\n")
            unread()
            QuoteTruth8952.notePair9106(mint, ChainLaunchFeed8179.USDC_8179)
            assertTrue(QuoteTruth8952.restorePairs9320(f))
            assertEquals(ChainLaunchFeed8179.USDC_8179, QuoteTruth8952.quoteMintOf9105(mint))
        } finally { f.parentFile.deleteRecursively() }
    }

    @Test fun failedReplacementKeepsLastGoodBytesDirtyAndItsOriginalClock() {
        val f = checkpoint()
        try {
            f.writeText("$other $quote\n")
            QuoteTruth8952.notePair9106(mint, quote)
            val oldClock = field("savedAt9107").getLong(QuoteTruth8952)
            assertFalse(QuoteTruth8952.savePairs9320(f, 5_000L) { _, _ -> false })
            assertEquals("$other $quote\n", f.readText())
            assertEquals(oldClock, field("savedAt9107").getLong(QuoteTruth8952))
            assertTrue(field("dirty9107").getBoolean(QuoteTruth8952))
            assertTrue(QuoteTruth8952.savePairs9320(f, 6_000L))
            assertEquals(6_000L, field("savedAt9107").getLong(QuoteTruth8952))
            assertTrue(f.readText().contains("$mint $quote"))
        } finally { f.parentFile.deleteRecursively() }
    }

    @Test fun concurrentNewObservationKeepsNextCheckpointDirty() {
        val f = checkpoint()
        try {
            QuoteTruth8952.notePair9106(mint, quote)
            assertTrue(QuoteTruth8952.savePairs9320(f, 5_000L) { tmp, target ->
                QuoteTruth8952.notePair9106(other, quote)
                tmp.renameTo(target)
            })
            assertFalse(f.readText().contains(other))
            assertTrue(field("dirty9107").getBoolean(QuoteTruth8952))
            assertTrue(QuoteTruth8952.savePairs9320(f, 6_000L))
            assertTrue(f.readText().contains(other))
        } finally { f.parentFile.deleteRecursively() }
    }

    @Test fun checkpointRetainsEveryKnownPairBeyondTheOldEightThousandSlice() {
        val f = checkpoint()
        val mints = (0..9_000).map { "1".repeat(32) + it.toString().padStart(8, '0').map { c -> "123456789A"[c - '0'] }.joinToString("") }
        try {
            mints.forEach { QuoteTruth8952.notePair9106(it, quote) }
            assertTrue(QuoteTruth8952.savePairs9320(f, 5_000L))
            assertEquals(mints.size, f.readLines().size)
            clear(); unread()
            assertTrue(QuoteTruth8952.restorePairs9320(f))
            mints.forEach { assertEquals(it, quote, QuoteTruth8952.quoteMintOf9105(it)) }
        } finally { f.parentFile.deleteRecursively() }
    }
}
