package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PumpFunCoin9032 as P
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9399 — a suffix-less coin's origin is read from pump.fun's own curve account before any rule calls it off pump.fun. */
class Aate9399SuffixLessCoinsAreAskedTest {
    @Test fun theWait() {
        assertTrue("asked, no answer yet", P.originUnanswered9399(1_000L, false, false))
        assertFalse("the wait is over: judged as before", P.originUnanswered9399(P.ORIGIN_WAIT_MS_9399, false, false))
        assertFalse("pump.fun made it: answered", P.originUnanswered9399(1_000L, false, true))
        assertFalse("its curve account is not the program's: answered", P.originUnanswered9399(1_000L, true, false))
        assertFalse("never asked", P.originUnanswered9399(null, false, false))
        assertFalse("a suffixed mint is not this path", P.originOpen9399("So11111111111111111111111111111111111111pump"))
        assertEquals(20_000L, P.ORIGIN_WAIT_MS_9399)
    }

    @Test fun theCurveAddressOfAnyMint() {
        // the PDA ["bonding-curve", mint] is a function of the mint alone
        val a = com.lifecyclebot.network.PumpCurveKeys7269.curveKeyAny9399("DpLhNB35HSmbNWcw8sSikw8JWWJSjnCCuTq3h8g9BYhs")
        assertNotNull(a)
        assertEquals(a, com.lifecyclebot.network.PumpCurveKeys7269.curveKeyAny9399(" DpLhNB35HSmbNWcw8sSikw8JWWJSjnCCuTq3h8g9BYhs "))
        assertEquals(null, com.lifecyclebot.network.PumpCurveKeys7269.curveKeyAny9399("short"))
    }

    @Test fun theWiring() {
        val g = File("src/main/kotlin/com/lifecyclebot/engine/PreTradeHardGate.kt").readText()
        val i = g.indexOf("return deferSafetyProof(ts, \"PUMP_ORIGIN_PROOF_PENDING_9399\"")
        assertTrue(i > 0 && i < g.indexOf("offPumpThinLiq9127(com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint),"))
        val c = File("src/main/kotlin/com/lifecyclebot/engine/truth/PumpFunCoin9032.kt").readText()
        assertTrue(c.contains("if (!pump) originOpen9399(m, nowMs)"))
        assertTrue(c.contains("com.lifecyclebot.network.PumpMints9105.confirm9105(m, \"CURVE_ACCOUNT_9399\")"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/TradePath9074.kt").readText().contains("PumpFunCoin9032.originLine9399()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9399."))
    }
}
