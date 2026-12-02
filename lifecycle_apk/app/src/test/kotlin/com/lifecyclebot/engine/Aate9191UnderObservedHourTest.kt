package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ResearchRows8877
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** V5.0.9191 — an hour row whose label accepted three marks or fewer is unknown to the pockets (巴菲特: 3 marks, +2.4 % vs -97 % live). */
class Aate9191UnderObservedHourTest {
    @Test fun aThinHourIsUnknown() {
        assertTrue(ResearchRows8877.underObserved9191(0))
        assertTrue(ResearchRows8877.underObserved9191(3))
        assertFalse(ResearchRows8877.underObserved9191(4))
        assertFalse("no diag (the shipped seed): read as before", ResearchRows8877.underObserved9191(-1))
        val thin = JSONObject("""{"t":1,"horizonMs":3600000,"mint":"Nu4Q4wsxPsGpz5shrg3LJgJtTcbBvUgZ7AwXKZ1iMDN","lane":"EXPRESS","admitted":true,"net":2.4,"gross":5.4,"cost":3.0,"peakPct":5.4,"minPct":0.0,"reason":"NATIVE_READY","diag8891":{"accepted":3}}""")
        assertTrue(ResearchRows8877.rowNet8983(thin).isNaN())
        assertTrue(ResearchRows8877.unpricedLine8992().contains("underObserved9191"))
        assertTrue(ResearchRows8877.unpricedLine8992().endsWith("rule=UNKNOWN_NOT_MINUS_100]"))
        val lab = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/ForwardReturnLabeler7731.kt").readText()
        assertTrue(lab.contains("if (!o.restored9191 && ResearchRows8877.underObserved9191(o.accepted8891)) { o.edge8537 = null;"))
        assertTrue("a restored hour's count is unknown", lab.contains("if (o.restored9191) -1 else o.accepted8891"))
    }
}
