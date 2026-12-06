package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.BirthHydrationRequests9310
import com.lifecyclebot.engine.truth.LaunchFacts8840
import com.lifecyclebot.engine.truth.TokenBirthHydrator7441
import com.lifecyclebot.network.ChainLaunchFeed8179
import com.lifecyclebot.network.HeliusCurveTape8354
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class Aate9310LaunchFactsRecoveryTest {
    @Before fun reset() {
        LaunchFacts8840.resetForTest8840()
        LaunchFacts8840.DevHistory8840.resetForTest8840()
    }
    @After fun clear() = reset()

    @Test fun queuedBirthRequestIsPromotedWithoutASecondJob() {
        val requests = BirthHydrationRequests9310()
        val ticket = requests.admit("mint", false, 0L)!!
        assertNull(requests.admit("mint", true, 7L))
        assertEquals(1, requests.size)
        assertEquals(BirthHydrationRequests9310.Purpose(true, 7L), requests.begin(ticket))
        assertFalse(requests.finish(ticket))
        assertEquals(0, requests.size)
    }

    @Test fun requestArrivingDuringBirthOnlyPassGetsExactlyOneFactsContinuation() {
        val requests = BirthHydrationRequests9310()
        val ticket = requests.admit("mint", false, 0L)!!
        val started = CountDownLatch(1)
        val promoted = CountDownLatch(1)
        val worker = Executors.newSingleThreadExecutor()
        try {
            val continuation = worker.submit<Boolean> {
                assertFalse(requests.begin(ticket)!!.launchFacts)
                started.countDown()
                assertTrue(promoted.await(2, TimeUnit.SECONDS))
                requests.finish(ticket)
            }
            assertTrue(started.await(2, TimeUnit.SECONDS))
            repeat(100) { assertNull(requests.admit("mint", true, 8L)) }
            promoted.countDown()
            assertTrue(continuation.get(2, TimeUnit.SECONDS))
            assertEquals(1, requests.size)
            assertEquals(BirthHydrationRequests9310.Purpose(true, 8L), requests.begin(ticket))
            repeat(100) { assertNull(requests.admit("mint", true, 8L)) }
            assertFalse("The facts attempt has serviced the promotion", requests.finish(ticket))
            assertEquals(0, requests.size)
        } finally { promoted.countDown(); worker.shutdownNow() }
    }

    @Test fun staleDropOrCompletionCannotEraseAReplacementMintRequest() {
        val requests = BirthHydrationRequests9310()
        val old = requests.admit("mint", true, 1L)!!
        requests.drop(old)
        val fresh = requests.admit("mint", true, 2L)!!
        requests.drop(old)
        assertFalse(requests.finish(old))
        assertNull(requests.begin(old))
        assertTrue("mint" in requests)
        assertEquals(BirthHydrationRequests9310.Purpose(true, 2L), requests.begin(fresh))
        assertFalse(requests.finish(fresh))
    }

    @Test fun oldStartedGenerationCannotSwallowANewGenerationsFactsRequest() {
        val requests = BirthHydrationRequests9310()
        val ticket = requests.admit("mint", true, 11L)!!
        assertEquals(BirthHydrationRequests9310.Purpose(true, 11L), requests.begin(ticket))
        assertTrue(requests.promote("mint", 12L))
        assertTrue("Completion of generation 11 still owes generation 12", requests.finish(ticket))
        assertEquals(BirthHydrationRequests9310.Purpose(true, 12L), requests.begin(ticket))
        assertFalse(requests.finish(ticket))
        assertFalse(requests.promote("mint", 12L))
    }

    @Test fun knownBirthOnlyAnswersAgeAndCannotCancelAMissingCreateProof() {
        val knownBirth = System.currentTimeMillis() - 30_000L
        assertFalse(TokenBirthHydrator7441.walkNeeded8346(knownBirth))
        assertTrue(TokenBirthHydrator7441.walkNeeded8346(knownBirth, requiresCreate9310 = true))
        assertTrue(TokenBirthHydrator7441.walkNeeded8346(null))
        assertTrue(TokenBirthHydrator7441.walkNeeded8346(null, requiresCreate9310 = true))
    }

    private data class Fixture(val mint: String, val creator: String, val signature: String, val tx: JSONObject)
    private fun fixture(): Fixture {
        val second = System.currentTimeMillis() / 1000L - 30L
        val bytes = ByteBuffer.allocate(8 + 12 + 32 * 4 + 8).order(ByteOrder.LITTLE_ENDIAN)
            .put(byteArrayOf(27, 114, -87, 77, -34, -21, 99, 118)).putInt(0).putInt(0).putInt(0)
        for (k in 1..4) bytes.put(ByteArray(32) { k.toByte() })
        bytes.putLong(second)
        val event = ChainLaunchFeed8179.decodeCreateEvent8840(bytes.array())!!
        val program = HeliusCurveTape8354.PUMP_PROGRAM_8354
        val logs = JSONArray().put("Program $program invoke [1]")
            .put("Program data: " + Base64.getEncoder().encodeToString(bytes.array())).put("Program $program success")
        val signature = "creation-signature"
        val ix = JSONObject().put("program", "spl-token").put("parsed", JSONObject().put("type", "initializeMint2")
            .put("info", JSONObject().put("mint", event.mint)))
        val tx = JSONObject().put("blockTime", second)
            .put("meta", JSONObject().put("err", JSONObject.NULL).put("logMessages", logs))
            .put("transaction", JSONObject().put("signatures", JSONArray().put(signature))
                .put("message", JSONObject().put("instructions", JSONArray().put(ix))))
        return Fixture(event.mint, event.creator, signature, tx)
    }

    @Test fun exactSuccessfulCreateRecoversItsCreatorButDoesNotInventSniperShare() {
        val f = fixture()
        assertTrue(LaunchFacts8840.needsCreateRecovery9310(f.mint))
        assertTrue(TokenBirthHydrator7441.recoverCreate9310(f.tx, f.mint, f.signature))
        assertFalse("The complete create anchor is delegated to the existing window reader",
            LaunchFacts8840.needsCreateRecovery9310(f.mint))
        val facts = LaunchFacts8840.entryFacts9278(f.mint)!!
        assertEquals(0, facts.first)
        assertTrue("A create receipt is not evidence that zero tokens were sniped", facts.second.isNaN())
    }

    @Test fun unauthenticatedOrUnrelatedTransactionsCannotSupplyLaunchFacts() {
        val f = fixture()
        val wrongSignature = JSONObject(f.tx.toString()).apply {
            getJSONObject("transaction").put("signatures", JSONArray().put("other-signature"))
        }
        val failed = JSONObject(f.tx.toString()).apply { getJSONObject("meta").put("err", "failed") }
        val missingStatus = JSONObject(f.tx.toString()).apply { getJSONObject("meta").remove("err") }
        val otherProgram = JSONObject(f.tx.toString()).apply {
            getJSONObject("meta").getJSONArray("logMessages").put(0, "Program other-program invoke [1]")
        }
        val truncated = JSONObject(f.tx.toString()).apply { getJSONObject("meta").getJSONArray("logMessages").put("Log truncated") }
        val old = JSONObject(f.tx.toString()).put("blockTime", System.currentTimeMillis() / 1000L - 3_601L)
        for (tx in listOf(wrongSignature, failed, missingStatus, otherProgram, truncated, old)) {
            assertFalse(TokenBirthHydrator7441.recoverCreate9310(tx, f.mint, f.signature))
            assertNull(LaunchFacts8840.entryFacts9278(f.mint))
        }
        assertFalse(TokenBirthHydrator7441.recoverCreate9310(f.tx, "different-mint", f.signature))
        assertNull(LaunchFacts8840.entryFacts9278(f.mint))
    }

    @Test fun creatorWithoutASignedCreationAnchorStillNeedsRecovery() {
        val f = fixture()
        LaunchFacts8840.onCreate8840(f.mint, f.creator, "")
        assertTrue(LaunchFacts8840.needsCreateRecovery9310(f.mint))
        assertTrue(LaunchFacts8840.entryFacts9278(f.mint)!!.second.isNaN())
        assertTrue(TokenBirthHydrator7441.recoverCreate9310(f.tx, f.mint, f.signature))
        assertFalse(LaunchFacts8840.needsCreateRecovery9310(f.mint))
        assertTrue(LaunchFacts8840.entryFacts9278(f.mint)!!.second.isNaN())
    }
}
