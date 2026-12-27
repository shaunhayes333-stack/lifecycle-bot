package com.lifecyclebot.perps

import com.lifecyclebot.data.Candle
import com.lifecyclebot.network.PairInfo
import com.lifecyclebot.perps.DynamicAltTokenRegistry as Registry
import java.util.concurrent.ConcurrentHashMap
import org.junit.Assert.*
import org.junit.Test

/** Controlled pair observations. No provider request or wallet access. */
class Aate9773HandoffTest {
    private val now = System.currentTimeMillis()
    private val mint = "3NZ9JMVBmGAqocybic2c7LQCJScmgsAZ6vQqTDzcqmJh"
    private val row = Registry.DynToken(mint, "WBTC", "Wrapped BTC", chainId = "solana",
        liquidityUsd = 325297.0, source = "meme_watch_8789")
    private val candle = Candle(now - 3_000L, 50128.35, 143858735.0, 68551.0, 410000.0)
    private val pair = PairInfo("B5EwJVDuAauzUEEdwvbuXzbFFgEYnUqqS37TUM1c4PQA", "WBTC",
        "Wrapped BTC", "", candle, now - 200_000_000L, 325297.0, fdv = 999999999.0,
        baseTokenAddress = mint, chainId = "solana", buysM5 = 3, sellsM5 = 2, volumeM5 = 2000.0)

    @Test fun watchAndHuntCanReachTheQueueWithTheOriginalProviderClock() {
        for (source in listOf("meme_watch_8789", "market_hunt_7807")) {
            val pending = row.copy(source = source)
            assertFalse(Registry.cryptoAsset8970(pending))
            val hit = requireNotNull(Registry.observedHandoff9773(pending, pair, now))
            assertTrue(Registry.cryptoAsset8970(hit))
            assertTrue(hit.hasTrustedMarketCap6492)
            assertEquals(candle.marketCap, hit.mcap, 0.0)
            assertEquals(candle.ts, hit.priceObservedAtMs8372)
            assertEquals(candle.ts, hit.shortWindowObservedAtMs8832)
            assertEquals(0L, hit.txns24hObservedAtMs8752)
            assertEquals(3, hit.buys5m8832)
            assertEquals(pair.pairAddress, hit.pairAddress)
        }
    }

    @Test fun cacheMissRetriesAndConcurrentUpdatesWin() {
        val key = row.canonicalIdentity6544
        val rows = ConcurrentHashMap<String, Registry.DynToken>()
        rows[key] = row
        Registry.hydrateHandoffs9773(rows, now) { _, _ -> null }
        assertSame(row, rows[key])
        Registry.hydrateHandoffs9773(rows, now) { requested, _ -> pair.takeIf { requested == mint } }
        assertTrue(Registry.cryptoAsset8970(requireNotNull(rows[key])))
        val newer = row.copy(price = 51_000.0, priceObservedAtMs8372 = now)
        rows[key] = row
        Registry.hydrateHandoffs9773(rows, now) { _, _ -> rows[key] = newer; pair }
        assertSame(newer, rows[key])
    }

    @Test fun missingGeckoCreationTimeCannotQualifyASmallCoinAsADayOld() {
        val body = """{"data":[{"attributes":{"name":"TEST / SOL","base_token_price_usd":"1",
            "market_cap_usd":"150000"},"relationships":{"base_token":{"data":{"id":"solana_$mint"}}}}]}"""
        val undated = Registry.parseGeckoPools8870(body, "solana", true, now, now).single()
        assertFalse(Registry.cryptoAsset8970(undated))
        assertEquals(0.0, undated.ageHours, 0.0)
    }

    @Test fun neitherFdvNorAnUnknownAgeCanMeetTheCapAndDayRule() {
        assertFalse(Registry.cryptoAsset8970(row.copy(fdv = pair.fdv, ageHours = 30.0)))
        assertNull(Registry.observedHandoff9773(row, pair.copy(candle = candle.copy(marketCap = 0.0)), now))
        val small = pair.copy(candle = candle.copy(marketCap = 150000.0))
        assertNull(Registry.observedHandoff9773(row.copy(ageHours = 999.0),
            small.copy(pairCreatedAt = 0L, pairCreatedAtMs = 0L), now))
        assertNotNull(Registry.observedHandoff9773(row, small, now))
    }

    @Test fun noStaleSyntheticWrongChainOrWrongBaseSnapshots() {
        for (bad in listOf(pair.copy(chainId = "base"), pair.copy(tokenAddress = mint.lowercase()),
            pair.copy(baseTokenAddress = mint.lowercase()), pair.copy(candle = candle.copy(synthetic = true)),
            pair.copy(candle = candle.copy(ts = now + 1)), pair.copy(candle = candle.copy(ts = now - 45_000)),
            pair.copy(candle = candle.copy(ts = 0)))) {
            assertNull(Registry.observedHandoff9773(row, bad, now))
        }
        assertNull(Registry.observedHandoff9773(row.copy(priceObservedAtMs8372 = now), pair, now))
        assertNull(Registry.observedHandoff9773(row.copy(pairAddress = "another"), pair, now))
        assertNull(Registry.observedHandoff9773(row.copy(isStatic = true), pair, now))
    }
}
