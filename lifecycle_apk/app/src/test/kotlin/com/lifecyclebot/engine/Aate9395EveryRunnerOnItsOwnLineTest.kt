package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AdmissionRunnerTrace8144.Trace8144
import com.lifecyclebot.engine.truth.RunnerCapture8017
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9395 — the report writes every runner of the day on its own line with its full decision trace. */
class Aate9395EveryRunnerOnItsOwnLineTest {
    private val t0 = 1_700_000_000_000L
    private val trace = Trace8144(
        mint = "RUN9395pump", symbol = "RUNR", lane = "MOONSHOT", peakPct = 1_315.0, detectedAtMs = t0 + 3_600_000L,
        firstSeenMs = t0, source = "PUMP_FUN_NEW", birthKind = "KNOWN", birthSource = "PUMP_CREATE_EVENT", birthAgeMs = 45_000L,
        liquidityUsd = 6_000.0, nativeAtMs = t0 + 5_000L, natives = "MOONSHOT:Y:62:MOONSHOT_NATIVE_ALLOW|CORE:N:31:NATIVE_MCAP_TOO_LOW",
        qualified = "MOONSHOT", setup = "LAUNCH_LADDER_PROVEN", admission = "REFUSE:SAFETY_REFUSED_8136", fdgLane = "", fdgVerdict = "", handoff = "",
        refusedBy = "SAFETY_REFUSED_8136", downstream = "", markPx = 1.2e-5, windowAtMs = t0 + 5_000L, windowCostPct = 6.5,
        windowCostMeasured = true, route = "CURVE", held = false, safety9114 = "TOP_HOLDER_CONCENTRATION top10=41",
    )

    @Test fun aRunnersLineCarriesItsWholeStory() {
        val l = RunnerCapture8017.coinLine9395("RUN9395pump", "RUNR", 1_315.0, "MOONSHOT", "SAFETY", "SAFETY_REFUSED_8136", "", "", trace, t0 + 7_200_000L)
        for (part in listOf("RUN9395pump", "+1315%", "stage=SAFETY", "seen=120minAgo", "birth=KNOWN/45s", "liq=$6000",
            "natives=[MOONSHOT:Y:62:MOONSHOT_NATIVE_ALLOW|CORE:N:31:NATIVE_MCAP_TOO_LOW]", "qualified=[MOONSHOT]",
            "admission=REFUSE:SAFETY_REFUSED_8136", "safety=TOP_HOLDER_CONCENTRATION top10=41", "route=CURVE"))
            assertTrue(part, l.contains(part))
        assertTrue(RunnerCapture8017.coinLine9395("m", "s", 400.0, "CORE", "GATE_REFUSED", "", "", "", null, t0).endsWith("trace=none"))
    }

    @Test fun theReportHasTheSection() {
        val p = File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        assertTrue(p.contains("RUNNERS, COIN BY COIN (§9395)") && p.contains("RunnerCapture8017.coinSection9395()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9395."))
    }
}
