package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.*
import com.lifecyclebot.network.QuoteTruth8952
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal

/** A retired curve remains in history; current shadow/label readers must select this mint's live venue. */
class Aate9311MigrationMarkProvenanceTest {
    private val migration = LaunchpadMigration8911
    private val curvePx = 0.00002343
    private val dexPx = 0.00003172
    private val pool = "DexPool9311aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"

    @Before fun reset() {
        migration.resetForTest8911()
        CanonicalPriceMarkRegistry6522.resetForTest()
        TradeTape8100.resetForTest8100()
    }

    @After fun cleanup() = reset()

    private fun tick(mint: String, at: Long, source: String = "CURVE_ACCOUNT_7951", price: Double = curvePx) =
        TokenState(mint = mint, lastPrice = price, lastPriceUpdate = at, lastPriceSource = source)

    private fun mark(mint: String, venue: String, source: String, price: Double, at: Long,
                     purpose: CanonicalMarkPurpose6570) = CanonicalPriceMark6522(
        mint = mint, pairId = venue, baseMint = mint, quoteMint = "So11111111111111111111111111111111111111112",
        source = source, timestampMs = at, priceUsd = PriceUsd(BigDecimal.valueOf(price)), liquidityUsd = null,
        purpose = purpose,
    )

    @Test fun sourceClassifierNeverGuessesCurveFromUnknownOrDex() {
        for (source in listOf("CURVE_ACCOUNT", "CURVE_FRAME", "CURVE_ACCOUNT_7951", "HELIUS_CURVE_8354",
            "CURVE_RESERVES_7951", "PUMP_CURVE_RPC_7951", "PUMP_PORTAL_TRADE_WS_7278", "curve")) {
            assertTrue(source, migration.curveSource9311(source))
        }
        assertTrue(migration.curveSource9311("TAPE_PRINT", "pump.curve"))
        for (source in listOf("", "UNKNOWN", "DEX_PAIR", "PUMPSWAP_VAULT_WS_8018", "pumpswap")) {
            assertFalse(source, migration.curveSource9311(source, pool))
        }
        migration.markForTest8911("Known9311pump")
        assertFalse("migration proof cannot invent a missing source or venue", migration.completedCurve9311("Known9311pump", "", ""))
    }

    @Test fun aCurveTickBecomesHistoricalOnlyAfterThisMintMigrates() {
        val now = System.currentTimeMillis()
        val mint = "TickOnly9311pump"
        val state = tick(mint, now - 500L)
        assertEquals(curvePx, ShadowMark8360.observedTimed8372(state, mint, now)!!.priceUsd, 0.0)
        migration.markForTest8911("Different9311pump")
        assertNotNull("another token's graduation cannot retire this price", ShadowMark8360.observedTimed8372(state, mint, now))
        migration.markForTest8911(mint)
        assertNull("the same cached curve price cannot fill/mark a present shadow after graduation",
            ShadowMark8360.observedTimed8372(state, mint, now))
        assertEquals("the raw historical tick is preserved", curvePx, state.lastPrice, 0.0)
        assertEquals(now - 500L, state.lastPriceUpdate)
        assertNull("a token-state row cannot price a different mint", ShadowMark8360.observedTimed8372(state, "WrongIdentity9311", now))
        val dex = tick(mint, now - 300L, "PUMPSWAP_VAULT_WS_8018", dexPx)
        assertEquals(dexPx, ShadowMark8360.observedTimed8372(dex, mint, now)!!.priceUsd, 0.0)
    }

    @Test fun pairedCurveUsesItsOwnMigrationProofWithoutSolCompletionMath() {
        val now = System.currentTimeMillis()
        val mint = "UsdcCurve9311pump"
        QuoteTruth8952.noteNonSol8952(mint, QuoteTruth8952.USDC, 0.0001, now)
        val state = tick(mint, now - 10L, price = 0.0173)
        assertNotNull("USD price size cannot retire an active non-SOL curve", ShadowMark8360.observedTimed8372(state, mint, now))
        migration.markForTest8911(mint)
        assertNull(ShadowMark8360.observedTimed8372(state, mint, now))
        assertEquals(0.0173, state.lastPrice, 0.0)
    }

    @Test fun newerRetiredCurveCannotHideAnOlderFreshDexMark() {
        val now = System.currentTimeMillis()
        val mint = "RegistryMigration9311pump"
        assertTrue(CanonicalPriceMarkRegistry6522.publish(mark(mint, pool, "DEX_PAIR", dexPx, now - 2_000L,
            CanonicalMarkPurpose6570.HELD_INDICATIVE)))
        assertTrue(CanonicalPriceMarkRegistry6522.publish(mark(mint, "pump.curve", "CURVE_ACCOUNT", curvePx, now - 1_000L,
            CanonicalMarkPurpose6570.EXIT_ECONOMIC)))
        assertEquals(curvePx, ForwardReturnLabeler7731.observedMark8372(mint, now)!!.first, 0.0)
        migration.markForTest8911(mint)
        val observed = ForwardReturnLabeler7731.observedMark8372(mint, now)!!
        assertEquals(dexPx, observed.first, 0.0)
        assertEquals("the older valid source clock is retained", now - 2_000L, observed.second)
        val typed = ForwardReturnLabeler7731.typedMark8386(mint, { null }, now)!!
        assertEquals(pool, typed.venue)
        assertEquals(dexPx, typed.usd, 0.0)
        assertEquals(now - 2_000L, typed.observedAtMs)
        val shadow = ShadowMark8360.observedTimed8372(tick(mint, now - 500L), mint, now)!!
        assertEquals(dexPx, shadow.priceUsd, 0.0)
        assertEquals(now - 2_000L, shadow.observedAtMs)
    }

    @Test fun retiredCurveAloneDoesNotSuppressIndependentPriceRecovery() {
        val now = System.currentTimeMillis()
        val mint = "NoDexYet9311pump"
        assertTrue(CanonicalPriceMarkRegistry6522.publish(mark(mint, "pump.curve", "CURVE_FRAME", curvePx, now - 1_000L,
            CanonicalMarkPurpose6570.EXIT_ECONOMIC)))
        migration.markForTest8911(mint)
        assertNull(ForwardReturnLabeler7731.observedMark8372(mint, now))
        assertNull(ForwardReturnLabeler7731.typedMark8386(mint, { null }, now))
        assertFalse("a retired price cannot make Jupiter/pool recovery think the coin is observed",
            ShadowMark8360.observedOtherThan8821(mint, now, 60_000L))
        assertNull(ShadowMark8360.observedTimed8372(null, mint, now))
        assertNotNull("raw source history is not deleted", CanonicalPriceMarkRegistry6522.get(mint, CanonicalMarkPurpose6570.EXIT_ECONOMIC))
    }

    @Test fun sourceExpiryAndFutureClocksRemainUnusableAfterMigration() {
        val now = System.currentTimeMillis()
        val mint = "ExpiredDex9311pump"
        migration.markForTest8911(mint)
        assertTrue(CanonicalPriceMarkRegistry6522.publish(mark(mint, pool, "DEX_PAIR", dexPx, now - 60_001L,
            CanonicalMarkPurpose6570.HELD_INDICATIVE)))
        assertTrue(CanonicalPriceMarkRegistry6522.publish(mark(mint, pool, "DEX_PAIR", dexPx, now + 1_000L,
            CanonicalMarkPurpose6570.EXIT_ECONOMIC)))
        assertNull(ForwardReturnLabeler7731.observedMark8372(mint, now))
        assertNull(ForwardReturnLabeler7731.typedMark8386(mint, { null }, now))
        assertNull(ShadowMark8360.observedTimed8372(tick(mint, now - 60_001L, "DEX_PAIR", dexPx), mint, now))
    }

    @Test fun priceOnlyTapePreservesVenueAndEventTimeWithoutInventingVolume() {
        val now = System.currentTimeMillis()
        val mint = "PriceOnlyTape9311pump"
        TradeTape8100.notePrice8169(mint, 0.00000123, TradeTape8100.SRC_CURVE_8169, now - 3_000L)
        val curve = TradeTape8100.lastObservation9311(mint)!!
        assertEquals("curve", curve.source)
        assertEquals("pump.curve", curve.pool)
        assertEquals(now - 3_000L, curve.atMs)
        assertTrue(curve.priceOnly)
        assertEquals(0.0, curve.sol, 0.0)
        TradeTape8100.notePrice8169(mint, 0.00000156, TradeTape8100.SRC_PUMPSWAP_8169, now - 1_000L)
        // A delayed older curve delivery cannot become the newest observation or lose the new pool's identity.
        TradeTape8100.notePrice8169(mint, 0.00000124, TradeTape8100.SRC_CURVE_8169, now - 2_000L)
        val latest = TradeTape8100.lastObservation9311(mint)!!
        assertEquals("pumpswap", latest.source)
        assertEquals("pump.amm", latest.pool)
        assertEquals(now - 1_000L, latest.atMs)
        assertEquals(latest.priceSol to latest.atMs, TradeTape8100.lastPrint8360(mint))
        assertTrue(TradeTape8100.prints8128(mint, now, 60_000L).isEmpty())
    }

    @Test fun witnessedTapeFollowsTheActualNewPoolAfterGraduation() {
        val now = System.currentTimeMillis()
        val mint = "ExecutedTape9311pump"
        WalletManager.noteObservedSolPrice7042(100.0, now)
        val px = 0.0000001234
        assertTrue(TradeTape8100.note8285(mint, px, 0.25, 0.25 / px, true, TradeTape8100.SRC_HELIUS_8169,
            pool = "pump.curve", signature = "9311-curve", eventMs = now - 1_000L, recvMs = now,
            priceBasis8750 = PrintWitness8750.Basis.RESERVES))
        assertTrue(ShadowMark8360.observedOtherThan8821(mint, now, 60_000L))
        migration.markForTest8911(mint)
        assertFalse(ShadowMark8360.observedOtherThan8821(mint, now, 60_000L))
        assertNull(ShadowMark8360.observedTimed8372(null, mint, now))
        val dex = px * 1.2
        assertTrue(TradeTape8100.note8285(mint, dex, 0.3, 0.3 / dex, true, TradeTape8100.SRC_PUMPSWAP_8169,
            pool = pool, signature = "9311-dex", eventMs = now, recvMs = now,
            priceBasis8750 = PrintWitness8750.Basis.RESERVES))
        val latest = TradeTape8100.lastObservation9311(mint)!!
        assertEquals(pool, latest.pool)
        assertTrue(ShadowMark8360.observedOtherThan8821(mint, now, 60_000L))
        val observed = ShadowMark8360.observedTimed8372(null, mint, now)!!
        assertEquals(dex * 100.0, observed.priceUsd, 1e-18)
        assertEquals(now, observed.observedAtMs)
    }

    @Test fun aHorizonCurveResponseCannotReplaceOrRestampAnIndependentDexAnswer() {
        val now = System.currentTimeMillis()
        val mint = "HorizonCurve9311pump"
        ForwardReturnLabeler7731.noteOffWatchResponse(mapOf(mint to dexPx), now - 2_000L, "DEXSCREENER")
        // The RPC publishes its source-dated observation before returning a plain price map to the horizon worker.
        assertTrue(CanonicalPriceMarkRegistry6522.publish(mark(mint, "pump.curve", "CURVE_ACCOUNT", curvePx, now - 1_000L,
            CanonicalMarkPurpose6570.EXIT_ECONOMIC)))
        ForwardReturnLabeler7731.noteOffWatchResponse(mapOf(mint to curvePx), now - 500L, "CURVE_ACCOUNT")
        val active = ForwardReturnLabeler7731.observedMark8372(mint, now)!!
        assertEquals(curvePx, active.first, 0.0)
        assertEquals("the curve keeps its account observation clock, not the horizon callback clock", now - 1_000L, active.second)
        migration.markForTest8911(mint)
        val migrated = ForwardReturnLabeler7731.observedMark8372(mint, now)!!
        assertEquals(dexPx, migrated.first, 0.0)
        assertEquals(now - 2_000L, migrated.second)
        val typed = ForwardReturnLabeler7731.typedMark8386(mint, { null }, now)!!
        assertEquals(dexPx, typed.usd, 0.0)
        assertEquals(now - 2_000L, typed.observedAtMs)
        assertEquals("the provider did not identify a pool; one cannot be invented", "", typed.venue)
    }

    @Test fun aCurveResponseWithoutItsTypedObservationCannotCreateAnOffWatchPrice() {
        val now = System.currentTimeMillis()
        val mint = "HorizonUnknown9311pump"
        ForwardReturnLabeler7731.noteOffWatchResponse(mapOf(mint to curvePx), now, "CURVE_ACCOUNT")
        assertNull(ForwardReturnLabeler7731.observedMark8372(mint, now))
        migration.markForTest8911(mint)
        assertNull(ForwardReturnLabeler7731.typedMark8386(mint, { null }, now))
        assertFalse(ShadowMark8360.observedOtherThan8821(mint, now, 60_000L))
        // Other providers still retain their own positive response and exact receipt time, without a guessed venue.
        ForwardReturnLabeler7731.noteOffWatchResponse(mapOf(mint to dexPx), now - 1L, "JUPITER")
        assertEquals(dexPx to now - 1L, ForwardReturnLabeler7731.observedMark8372(mint, now))
        assertEquals("", ForwardReturnLabeler7731.typedMark8386(mint, { null }, now)!!.venue)
    }
}
