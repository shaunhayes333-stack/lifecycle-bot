package com.lifecyclebot.engine
import com.lifecyclebot.engine.truth.*
import com.lifecyclebot.v3.scoring.*
import org.junit.Assert.*
import org.junit.Test

class AateSealedTrustTest {
    @Test fun oldSymmetricTrustIsLocalToTheVerifiedVoteAndSurvivesRestore() {
        val book = SealedLayerTrust
        book.clear()
        val now = System.currentTimeMillis()
        val c = ScoreComponent("momentum", 10, "test")
        fun e(i:Int) = CanonicalFinalizedTradeBus6464.Envelope("T$i", now+i, .01, 25.0, "M$i", "QUALITY", "P$i", "live", "LIVE_FINALIZED", exitReason="TAKE", economicEventId="E$i")
        fun s(i:Int) = EntryStrategySnapshot6450.Snapshot("P$i", "M$i", "QUALITY", "", "", "", "", "SCAN", 40, 1.0, 50000.0, now-100, "", mode8090="live", educationScores8491="""{"momentum":10,"volume":-10}""")
        try {
            assertFalse(book.learn(e(0).copy(terminal=false),s(0)))
            assertFalse(book.learn(e(0).copy(exitReason="MANUAL"),s(0)))
            assertFalse(book.learn(e(0),s(0).copy(mint="other")))
            assertFalse(book.learn(e(0).copy(proofState="PAPER_SIMULATED"),s(0)))
            assertFalse(book.learn(e(0),s(0).copy(mode8090="paper")))
            for(i in 1..19) assertTrue(book.learn(e(i),s(i)))
            assertEquals(c,book.view("LIVE","QUALITY")!!.vote(c,false))
            assertTrue(book.learn(e(20),s(20)))
            val v = book.view("LIVE","QUALITY")!!
            assertEquals(14,v.vote(c,false).value)
            assertEquals(-7,v.vote(c.copy(name="volume",value=-10),false).value)
            assertEquals(10,v.vote(c,true).value)
            assertEquals(10,v.vote(c.copy(fatal=true),false).value)
            assertNull(book.view("PAPER","QUALITY")); assertNull(book.view("LIVE","MOONSHOT"))
            val save = book.exportState(); book.clear(); book.importState(save)
            assertFalse(book.learn(e(20),s(20)))
            for(i in 21..50) assertTrue(book.learn(e(i),s(i)))
            assertEquals(14,book.view("LIVE","QUALITY")!!.vote(c,true).value)
        } finally { book.clear() }
    }
}
