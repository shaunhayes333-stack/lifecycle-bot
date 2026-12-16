package com.lifecyclebot.engine.truth

import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File

/** 9540 — retry work is bounded by unresolved identities, not retained terminals x consumers. */
class Aate9540FinalityRetryBudgetTest {
    @Before fun reset() = CanonicalFinalizedTradeBus6464.resetForTest()
    @After fun clear() = CanonicalFinalizedTradeBus6464.resetForTest()

    @Test fun retryIsBoundedFairAndSettledByExactIdentity() {
        val consumer = "TEST_9540"
        CanonicalFinalizedTradeBus6464.registerConsumer(consumer)
        repeat(101) { n ->
            val id = "trade-$n"
            assertTrue(CanonicalFinalizedTradeBus6464.publish(
                CanonicalFinalizedTradeBus6464.Envelope(
                    tradeId = id,
                    positionId = "position-$n",
                    mint = "mint-$n",
                    mode = "LIVE",
                    lane = "QUALITY",
                    realizedPnlSol = -0.001,
                    realizedReturnPct = -2.0,
                    atMs = n.toLong() + 1L,
                ),
            ))
            CanonicalFinalizedTradeBus6464.deliverToConsumers(
                CanonicalFinalizedTradeBus6464.Envelope(
                    tradeId = id,
                    positionId = "position-$n",
                    mint = "mint-$n",
                    mode = "LIVE",
                    lane = "QUALITY",
                    realizedPnlSol = -0.001,
                    realizedReturnPct = -2.0,
                    atMs = n.toLong() + 1L,
                ),
            ) { _, _ -> false }
        }

        val seen = LinkedHashSet<String>()
        repeat(4) {
            val batch = CanonicalFinalizedTradeBus6464.retryBatch9540(consumer, Long.MAX_VALUE, 10_000)
            assertTrue(batch.size <= 32)
            batch.forEach { seen.add(it.tradeId) }
            // A real refusal goes to the tail; later identities still receive a turn.
            batch.forEach { env ->
                CanonicalFinalizedTradeBus6464.deliverToConsumers(env) { _, _ -> false }
            }
        }
        assertEquals(101, seen.size)

        CanonicalFinalizedTradeBus6464.ack(consumer, "trade-0")
        CanonicalFinalizedTradeBus6464.exclude(consumer, "trade-1", "TEST_EXCLUSION_9540")
        val pending = CanonicalFinalizedTradeBus6464.pending(consumer, 200)
        assertFalse("ACK must settle its own identity", "trade-0" in pending)
        assertFalse("exclusion must settle its own identity", "trade-1" in pending)
    }

    @Test fun sourceHasNoRetryHistoryCrossProductOrAllocateThenTake() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalFinalizedTradeBus6464.kt").readText()
        val retry = source.substringAfter("fun redeliverPending6486()")
            .substringBefore("fun requestRetry6486()")
        assertFalse(retry.contains("for (env in canonicalSeen.values)"))
        assertFalse(retry.contains("canonicalSeen.values.filter"))
        val pending = source.substringAfter("fun pending(consumer: String")
            .substringBefore("fun canonicalUnique()")
        assertFalse(pending.contains("canonicalSeen.keys.filter"))
        assertTrue(source.contains("private const val RETRY_BATCH_9540 = 32"))
        assertTrue(source.contains("val pending = pendingRetries9540[\"ModeLearning9465\"]"))
    }
}
