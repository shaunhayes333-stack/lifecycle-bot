package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test

class Aate9095RateLimitTest {
    @Test fun concurrentMintResponsesShareOneProviderCooldown() {
        val r = RugcheckScore8399
        val start = 1_800_000_000_000L
        r.resetForTest9074()
        try {
            assertTrue(r.noteCall9074(429, false, start))
            repeat(8) { assertTrue(r.noteCall9074(429, false, start + it + 1)) }
            assertFalse(r.noteCall9074(200, true, start + 100))
            assertTrue(r.backingOff9074(start + 59_999))
            assertFalse(r.backingOff9074(start + 60_000))
            assertTrue(r.noteCall9074(429, false, start + 60_000, start - 1))
            assertFalse(r.backingOff9074(start + 60_000))
            assertTrue(r.noteCall9074(429, false, start + 60_000))
            assertTrue(r.backingOff9074(start + 179_999))
            assertFalse(r.backingOff9074(start + 180_000))
            assertFalse(r.noteCall9074(200, true, start + 180_010))
            assertTrue(r.noteCall9074(429, false, start + 181_000))
            assertFalse(r.backingOff9074(start + 241_000))
            assertEquals(12L, r.outcomes9074()["429"])
        } finally {
            r.resetForTest9074()
        }
    }
}
