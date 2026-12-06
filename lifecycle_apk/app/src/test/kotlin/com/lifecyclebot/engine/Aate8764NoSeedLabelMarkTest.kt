package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.TokenFacts
import com.lifecyclebot.engine.truth.ForwardReturnLabeler7731
import com.lifecyclebot.data.TokenState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.8764 — code audit (data P0-3): no intake seed becomes a label's basis or outcome mark. */
class Aate8764NoSeedLabelMarkTest {
    @Test fun every_seed_label_is_a_seed() {
        for (s in listOf("PUMP_FUN_BC_SYNTHETIC", "CHAIN_SUPPLY_CAP_SEED_7280", "PUMP_FUN_SOURCE_NATIVE_MCAP_SEED_6401", "SYNTHETIC_FALLBACK"))
            assertTrue(s, TokenFacts.seedPrice8559(s))
        for (s in listOf("DEXSCREENER_PAIR_POLL", "PUMP_PORTAL_TRADE_WS_7278", "CURVE_ACCOUNT", "", null))
            assertFalse("$s", TokenFacts.seedPrice8559(s))
    }

    @Test fun the_token_state_candidate_refuses_a_seed() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/ForwardReturnLabeler7731.kt").readText()
        assertTrue(src.contains("ts.lastPrice == px && !TokenFacts.seedPrice8559(ts.lastPriceSource) &&"))
        assertTrue(src.contains("!LaunchpadMigration8911.completedCurve9311(mint, ts.lastPriceSource, ts.lastPricePoolAddr)"))
        val mint = "SeedLabel9313AAAAAAAAAAAAAAAAAAAAAAA"
        val now = System.currentTimeMillis()
        val ts = TokenState(mint = mint).apply { lastPrice = 0.004; lastPriceUpdate = now - 2_000L }
        val previous = BotService.status.tokens.put(mint, ts)
        try {
            for (seed in listOf("PUMP_FUN_BC_SYNTHETIC", "CHAIN_SUPPLY_CAP_SEED_7280", "PUMP_FUN_SOURCE_NATIVE_MCAP_SEED_6401", "SYNTHETIC_FALLBACK")) {
                ts.lastPriceSource = seed
                assertNull(seed, ForwardReturnLabeler7731.typedMark8386(mint, { ts.lastPrice }, now))
            }
            ts.lastPriceSource = "DEXSCREENER_PAIR_POLL"
            val observed = requireNotNull(ForwardReturnLabeler7731.typedMark8386(mint, { ts.lastPrice }, now))
            assertEquals(ts.lastPrice, observed.usd, 0.0)
            assertEquals(ts.lastPriceUpdate, observed.observedAtMs)
            assertEquals("TOKEN_STATE", observed.source)
            assertNull("the bare loop price cannot borrow a different state's observation",
                ForwardReturnLabeler7731.typedMark8386(mint, { ts.lastPrice * 2.0 }, now))
            ts.lastPriceUpdate = now - 60_000L
            assertNull("reading an old state cannot refresh its source clock",
                ForwardReturnLabeler7731.typedMark8386(mint, { ts.lastPrice }, now))
        } finally {
            if (previous == null) BotService.status.tokens.remove(mint, ts) else BotService.status.tokens[mint] = previous
        }
    }
}
