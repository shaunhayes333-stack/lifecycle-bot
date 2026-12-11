package com.lifecyclebot.engine

import com.lifecyclebot.network.DataBudget9369
import com.lifecyclebot.network.HostCircuitInterceptor
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9425 — the data budget's own wait is marked as the app's refusal, so no caller records it as Helius failing
 * (the 14:40 report: helius 5xx=20 last_err DATA_BUDGET_9369, fullHolders9410 http503=75 of 79), and the buy door's
 * full holder read is a trading read that goes out until the day is spent.
 */
class Aate9425BudgetWaitIsOursTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun theWaitCarriesTheSyntheticMark() {
        val req = Request.Builder().url("https://mainnet.helius-rpc.com/?api-key=x").build()
        val r = DataBudget9369.refusal9425(req)
        assertEquals(599, r.code)
        assertTrue("our own wait is never Helius's failure", HostCircuitInterceptor.isSyntheticBlock(r))
        r.close()
    }

    @Test fun theDoorReadIsTagged() {
        val plain = Request.Builder().url("https://mainnet.helius-rpc.com/").build()
        val door = plain.newBuilder().tag(DataBudget9369.DoorRead9425::class.java, DataBudget9369.DoorRead9425).build()
        assertFalse(DataBudget9369.doorRead9425(plain))
        assertTrue(DataBudget9369.doorRead9425(door))
    }

    @Test fun theWiring() {
        val d = src("network/DataBudget9369.kt")
        assertTrue(d.indexOf("if (!spent && doorRead9425(req))") in 1 until d.indexOf("if (!spent && !enrichment9370(req.url.host"))
        assertTrue(d.contains("return refusal9425(req)"))
        val f = src("engine/truth/FullHolderRead9410.kt")
        assertTrue(f.contains(".tag(com.lifecyclebot.network.DataBudget9369.DoorRead9425::class.java, com.lifecyclebot.network.DataBudget9369.DoorRead9425)"))
        assertTrue(f.indexOf("inc(\"ownBlock\${r.code}\")") in 1 until f.indexOf("inc(\"http\${r.code}\")"))
        val h = src("network/HeliusCreatorHistory.kt")
        assertTrue(h.indexOf("HELIUS_CREATOR_HISTORY_OWN_WAIT_") in 1 until h.indexOf("ApiHealthMonitor.record(\"helius\", resp.code"))
        val c = src("engine/truth/HeliusSwapCandles7819.kt")
        assertTrue(c.contains("if (resp.header(com.lifecyclebot.network.HostCircuitInterceptor.SYNTHETIC_HEADER_6969) == null) {"))
        val t = src("engine/CopyTradeEngine.kt")
        assertTrue(t.indexOf("if (!com.lifecyclebot.network.HostCircuitInterceptor.isSyntheticBlock(resp)) {") in 1 until t.indexOf("ApiHealthMonitor.record(host, resp.code, System.currentTimeMillis() - start)"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9425."))
    }
}
