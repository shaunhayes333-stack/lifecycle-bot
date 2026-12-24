package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HolderMemory9727
import com.lifecyclebot.engine.truth.OnChainHolderConcentration7379
import com.lifecyclebot.engine.truth.TradeTape8100
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** V5.0.9727 — what cannot change between two holder lists is read once; a failed read is never kept as a fact. */
class Aate9727HolderMemoryTest {
    private val now = System.currentTimeMillis()
    @Before fun before() = HolderMemory9727.resetForTest()
    @After fun after() = HolderMemory9727.resetForTest()

    @Test fun anAccountsOwnerIsAskedOnce() {
        val asked = ArrayList<List<String>>()
        val read = { keys: List<String> -> asked.add(keys); keys.associateWith { "owner-of-$it" } }
        assertEquals(mapOf("a" to "owner-of-a", "b" to "owner-of-b"), HolderMemory9727.owners(listOf("a", "b"), now, read))
        assertEquals("only the new account is asked", mapOf("b" to "owner-of-b", "c" to "owner-of-c"), HolderMemory9727.owners(listOf("b", "c"), now, read))
        assertEquals(listOf(listOf("a", "b"), listOf("c")), asked)
        HolderMemory9727.owners(listOf("a"), now + 31 * 60_000L, read)
        assertEquals("and asked again when the fact is old", 3, asked.size)
    }

    @Test fun aFailedReadIsNoFactAndLosesNoneOfWhatWasKnown() {
        assertNull("an unread owner leaves the list unanswered", HolderMemory9727.owners(listOf("a"), now) { null })
        HolderMemory9727.programs(listOf("p"), now) { mapOf("p" to "program") }
        assertEquals(mapOf("p" to "program"), HolderMemory9727.programs(listOf("p", "q"), now) { null })
        HolderMemory9727.owners(listOf("gone"), now) { mapOf("gone" to "") }
        var again = 0
        HolderMemory9727.owners(listOf("gone"), now) { again++; mapOf("gone" to "x") }
        assertEquals("an account that was not there is looked for again", 1, again)
    }

    @Test fun aCoinNobodyHoldsIsAskedAgainWhenSomebodyTradesIt() {
        assertTrue(HolderMemory9727.stillEmpty(now, null, now + 1_000L))
        assertTrue(HolderMemory9727.stillEmpty(now, now - 1L, now + 1_000L))
        assertFalse("a trade since then", HolderMemory9727.stillEmpty(now, now + 1L, now + 1_000L))
        assertFalse("too old", HolderMemory9727.stillEmpty(now, null, now + HolderMemory9727.EMPTY_MS))
        assertFalse("never read", HolderMemory9727.stillEmpty(null, null, now))
        val mint = "Empty9727BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBpump"
        assertFalse(HolderMemory9727.empty(mint, now))
        HolderMemory9727.noteEmpty(mint, now - 10_000L)
        assertTrue(HolderMemory9727.empty(mint, now))
        assertNull("nobody holding it is still no proof that it is safe", OnChainHolderConcentration7379.observation8522(mint))
        TradeTape8100.note8285(mint, 3.0e-8, 1.0, 3.3e7, true, TradeTape8100.SRC_HELIUS_8169, signature = "s9727", eventMs = now - 1_000L,
            recvMs = now, wallet = "W9727")
        assertFalse("its first buyer reopens it", HolderMemory9727.empty(mint, now))
    }
}
