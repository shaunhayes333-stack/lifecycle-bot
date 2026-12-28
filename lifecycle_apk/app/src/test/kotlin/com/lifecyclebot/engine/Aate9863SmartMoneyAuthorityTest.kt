package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.SmartMoney8756
import com.lifecyclebot.engine.truth.WalletLedger8860
import org.junit.Assert.*
import org.junit.Test

class Aate9863SmartMoneyAuthorityTest {
    @Test fun archivedOnlyWalletsParticipateInForwardTestLikeLive() {
        val old = mapOf("winner" to WalletLedger8860.Rec(8, 12.0, 8.0, 0),
            "loser" to WalletLedger8860.Rec(8, -12.0, 8.0, 0))
        val records = SmartMoney8756.keptForReplay9863(emptyMap(), listOf("winner","loser","unseen"),old)
        assertEquals(8,records[0]!!.n)
        assertEquals(8,records[1]!!.n)
        assertNull(records[2])
        val v = SmartMoney8756.Variant(3,0.0,SmartMoney8756.Mode.SINGLE,1.0)
        assertEquals(setOf(0), SmartMoney8756.provenSet8756(records,v))
    }

    @Test fun newGradeCannotCreditPreviousWalletPrint() {
        val v = SmartMoney8756.Variant(3,0.0,SmartMoney8756.Mode.CONVERGE,1.0)
        val mint = "Mint9863aaaaaaaaaaaaaaaaaaaaaaaaaaaaaapump"
        val t = 1_800_000_000_000L
        SmartMoney8756.resetForTest8756()
        try {
            SmartMoney8756.setLiveForTest8756(v,setOf("W1","W2"),null)
            SmartMoney8756.onPrint8756(mint,"W1",t,true,0.5,t+1_000)
            assertEquals(1,SmartMoney8756.provenBuyers8756(mint,60_000,t+2_000))
            SmartMoney8756.setLiveForTest8756(v,setOf("W2"),null)
            assertEquals(0,SmartMoney8756.provenBuyers8756(mint,60_000,t+2_000))
            SmartMoney8756.onPrint8756(mint,"W2",t+3_000,true,0.5,t+4_000)
            assertEquals(1,SmartMoney8756.provenBuyers8756(mint,60_000,t+5_000))
            assertNull(SmartMoney8756.evidence8756(mint,t+5_000))
        } finally { SmartMoney8756.resetForTest8756() }
    }
}
