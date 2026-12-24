package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.TokenBirthHydrator7441
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9727 (P0-08) — a pump.fun coin's birth is one read of the account only its create transaction names. */
class Aate9727BirthInOneReadTest {
    /** The addresses the chain answered on 24 Dec with one row each: the create. */
    @Test fun theCreateOnlyAccountIsTheOneTheChainAnswered() {
        assertEquals("GsjUnK3wNKEqLzr6VpGL8DohBS726hZoJpbQfB3aFb9S",
            TokenBirthHydrator7441.createOnlyAccount9727("4zNvaRvz75H8GvNEzKJ1vBoAgBJd7zvC4gqpNdxjpump"))
        assertEquals("2MUx5YzAjiFrmUURFwDx36kYJHR37paJ4Rg5Bvi7K5tk",
            TokenBirthHydrator7441.createOnlyAccount9727("8SvRb9mdVjy9RyHmR8MJshzzMsWDNzamY6RWSbCKpump"))
        assertEquals("AVEpPqa6H4qSZMVWxyYg94S38uJZPq39Xvt9CnQbPq1C",
            TokenBirthHydrator7441.createOnlyAccount9727("B5hLR9k5tc9jZwf7yqFD7XuAqqrQ7LRNTPxDsXk6book"))
        assertNull(TokenBirthHydrator7441.createOnlyAccount9727("not-a-mint"))
        assertNull(TokenBirthHydrator7441.createOnlyAccount9727(""))
    }

    @Test fun theRowIsProvenByTheMintInitCheckAndAsksBeforeTheLongReads() {
        val src = listOf("src/main/kotlin", "app/src/main/kotlin", "lifecycle_apk/app/src/main/kotlin")
            .map { File(it, "com/lifecyclebot/engine/truth/TokenBirthHydrator7441.kt") }.first { it.exists() }.readText()
        val hydrate = src.substringAfter("private fun hydrate(").substringBefore("private fun firstTx8951(")
        val named = hydrate.indexOf("if (pumpName9727 && createOnlyBirth9727(mint, state)) return")
        val other = hydrate.indexOf("if (!pumpName9727 && createOnlyBirth9727(mint, state)) return")
        assertTrue(named in 0 until hydrate.indexOf("shortPage9513(mint, state)) return"))
        assertTrue(other in 0 until hydrate.indexOf("firstTx8951(helius8951, mint)"))
        val step = src.substringAfter("private fun createOnlyBirth9727(").substringBefore("/** Pure (V5.0.9513): may a short page's")
        assertTrue("never a birth by itself", step.contains("proveAndPublish8418(rpc, mint, state)"))
        assertTrue(step.contains("if (!shortPageEnds9513(scan))"))
    }
}
