package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LanePocket8934
import com.lifecyclebot.engine.truth.LaunchPrints8942
import com.lifecyclebot.engine.truth.ResearchFollow8884
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.8945 — an unwatched launch at its 20th print goes through the protected intake and the fast lane; the research
 * follow-up names why each read failed; the lane pocket's and the follow-up's repeated words are held once.
 */
class Aate8945MilestoneIntakeTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun anUnwatchedTwentiethPrintGoesThroughTheProtectedIntakeOnce() {
        val bot = src("engine/BotService.kt")
        // 9302 retains the early/20th read and retries at the already bounded 40th/80th
        // milestones when missing intake facts arrive later. Each keeps its own once-key.
        val listener = bot.substringAfter("LaunchPrints8942.listener8942 = listener8942@")
            .substringBefore("// V5.0.9234")
        assertTrue(listener.contains("else if (status.running)"))
        assertTrue(listener.contains("LaunchPrints8942.noteNotWatched8942()"))
        assertFalse("the later witnessed milestones must reach protected intake", listener.contains("return@listener8942"))
        assertTrue(listener.contains("promoteHotLaunchNow7921(mint, sym8945, name8945, streamGeneration, source8945 = \"LAUNCH_PRINTS_8942\", onceKey8945 = \"\$mint|8942|\$n\")"))
        assertTrue("the same protected intake", bot.contains("                    source = source8945,\n                    marketCapUsd = capUsd8165,"))
        val promote = bot.substringAfter("private fun promoteHotLaunchNow7921(").substringBefore("private fun catastrophicConfirmed7927(")
        val intake = promote.indexOf("admitProtectedMemeIntake(")
        val dispatch = promote.indexOf("fastLaneEvaluate7277(mint, cfg, source8945, onceKey = onceKey8945,\n                heardNudge9321 = heardNudge9321)")
        assertTrue("the same protected intake precedes the same exact milestone-key dispatch", intake >= 0 && dispatch > intake)
        assertTrue(promote.indexOf("handedToFastLane9321 = true") > dispatch)
        assertTrue("an unperformed optional heard handoff is released without asserting a pass", promote.contains(
            "finally { if (!handedToFastLane9321) heardNudge9321?.finish9321(false) }"))
        assertTrue(src("engine/market/LaunchTape7921.kt").contains("fun symbolName8945(mint: String): Pair<String, String>"))

        LaunchPrints8942.resetForTest8942()
        try {
            val mint = "7GCihgDB8fe6KNjn2MYtkzZcRjQy3t9GHdC8uHYmpump"
            val dispatched = ArrayList<Pair<String, Int>>()
            LaunchPrints8942.listener8942 = { m, n -> dispatched.add(m to n) }
            for (n in 1..120) LaunchPrints8942.onPrint8942(mint, 1_000_000L + n * 1_000L)
            assertEquals("one callback per authorized milestone, not every print",
                listOf(mint to 3, mint to 20, mint to 40, mint to 80), dispatched)
        } finally { LaunchPrints8942.resetForTest8942() }
    }

    @Test fun theFollowUpNamesItsFailuresAndWordsAreHeldOnce() {
        val f = src("engine/truth/ResearchFollow8884.kt")
        assertTrue(f.contains("if (!resp.isSuccessful) { why8945(host, \"HTTP_\${resp.code}\"); null }"))
        assertTrue(f.contains("readFailed8945{"))
        val a = ResearchFollow8884.word8945(String(charArrayOf('M', 'O', 'O', 'N')))
        assertSame(a, ResearchFollow8884.word8945(String(charArrayOf('M', 'O', 'O', 'N'))))
        val x = LanePocket8934.features8934("abc", "BASE_START", "NONE", 30.0, 12.0, 25_000.0, 15_000.0)
        val y = LanePocket8934.features8934("abd", "BASE_START", "NONE", 30.0, 12.0, 25_000.0, 15_000.0)
        assertEquals(x, y)
        for (i in x.indices) assertSame("each feature word is one object", x[i], y[i])
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 133. The unwatched launch, the follow-up's failures, the repeated words (8945)"))
    }
}
