package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.NativeCore9765
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** V5.0.9988 (R632): the readable Copy made in Rust is the Kotlin's text, character for character. */
class Aate9988ReportCopyTest {
    private val lines = listOf(
        "", "   ", "\t", "  KEY_A 0", "  KEY_B: 0.00", "  KEY = 5", "  X 12", "  Y -3", "  NOPE_* : none", "x * : none",
        "  lane record: a[n7 exp 1.5] b[n2 exp 9] c[n9 exp -3.25] d[n12 exp +0.5] e[n6 exp 4] f[n8 exp 4] g[n9 exp 1] h[n5 exp 0] i[n70 exp 2] j[n5 exp 8] tail text",
        "  r record: q[n5 x] w[n6 exp 2] e[n8 exp 2]", "gap=900ms foo.bar", "  gap=12ms nativePollOnce", "  gap= 7ms Idle\r", "  gap=3ms MessageQueue.next",
        "  ANR seen = 4", "zanr=3", "  \u26a0 thing", "  \ud83d\uded1 stop 0", "  crash count: 0", "  timeout=7", "fail at: 1", "  a\rb 5", "  c: 9\r",
        "\u0130dle", "\u0131dle frame", "recent:", "    row one", "    row two", "    row three", "    row four", "x".repeat(1_600), "y".repeat(800),
        " ".repeat(70) + "z", "dup line that is long enough to be deduplicated by the copy budget pass, really long",
        "  COUNTER_ALPHA_FAULT          17", "  COUNTER_BETA                 3", "  COUNTER_GAMMA_STALL          9", "  plain words here",
    )
    private val titles = listOf(
        "Recent events (last 9)", "Labelled counters", "Pre-freeze rolling main-thread sample", "Mathematical Edge Engine", "Top intaked symbols",
        "Crypto Universe Discovery", "MEME SPECIALIST ROLE LIVENESS", "CORRECTNESS GUARDS", "WALLET SURFACES", "Tactic Switcher", "Plain section",
        "Intake by source", "Decision verdicts", "AATE Pipeline Health Snapshot", "Background Runtime Progress", " ",
    )

    private fun doc(seed: Long, big: Boolean): String {
        val r = java.util.Random(seed)
        val sb = StringBuilder()
        if (r.nextInt(3) == 0) sb.append("preamble line\n")
        val sections = 3 + r.nextInt(if (big) 160 else 25)
        val made = ArrayList<String>()
        repeat(sections) {
            if (made.isNotEmpty() && r.nextInt(8) == 0) { sb.append(made[r.nextInt(made.size)]); return@repeat }
            val one = StringBuilder("===== ${titles[r.nextInt(titles.size)]} =====\n")
            val n = 1 + r.nextInt(if (big && r.nextInt(4) == 0) 3_000 else 60)
            repeat(n) { k ->
                if (r.nextInt(3) == 0) one.append("  COUNTER_$k:").append(" ".repeat(1 + r.nextInt(4))).append(r.nextInt(50) - 5).append('\n')
                else one.append(lines[r.nextInt(lines.size)]).append('\n')
            }
            made.add(one.toString())
            sb.append(one)
        }
        var s = sb.toString()
        if (r.nextBoolean()) s = s.trimEnd('\n')
        if (r.nextInt(5) == 0) s = "\n\n" + s
        return s
    }

    @Test fun rustMakesTheKotlinTextOnMixedReports() {
        assumeTrue(NativeCore9765.loaded())
        var budgeted = 0
        for (seed in 1L..120L) {
            val raw = doc(seed, big = seed % 3L == 0L)
            val info = IntArray(2)
            val rust = ReportCopy9988.native9988(raw, info)
            val kotlin = ReportBudget8176.forCopyKotlin8176(raw)
            if (kotlin.contains("===== COPY BUDGET 8176 =====")) budgeted++
            assertEquals("seed $seed code ${info[0]}", kotlin, rust)
        }
        assertTrue("the budget pass ran", budgeted > 5)
    }

    @Test fun anEmptyReportIsEmpty() {
        assumeTrue(NativeCore9765.loaded())
        assertEquals("", ReportCopy9988.native9988("", IntArray(2)))
    }

    @Test fun textWhereThePhoneRulesCouldPartGoesToKotlin() {
        assumeTrue(NativeCore9765.loaded())
        for (odd in listOf("\u000b", "\u000c", "\u0085", "\u2028", "\u017f", "\u212a", "\u0661", "\ud800x", "\ud801\udc00")) {
            val raw = "===== Labelled counters =====\n  A$odd 3\n  B 0\n"
            val info = IntArray(2)
            assertNull(ReportCopy9988.native9988(raw, info))
            assertEquals(-3, info[0])
            assertEquals(ReportBudget8176.forCopyKotlin8176(raw), ReportBudget8176.forCopy8176(raw))
        }
    }

    @Test fun aSmallScratchAsksForMore() {
        assumeTrue(NativeCore9765.loaded())
        val info = IntArray(2)
        val raw = doc(7L, big = false)
        assertNull(NativeCore9765.reportCopy(raw, java.nio.ByteBuffer.allocateDirect(64), info))
        assertEquals(-4, info[0])
        assertTrue(info[1] > 64)
    }

    @Test fun theCopyGoesThroughRustFirst() {
        val src = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ReportBudget8176.kt").readText()
        assertTrue(src.contains("fun forCopy8176(raw: String): String = ReportCopy9988.copy(raw) ?: forCopyKotlin8176(raw)"))
        val copy = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ReportCopy9988.kt").readText()
        assertTrue(copy.contains("val k = ReportBudget8176.forCopyKotlin8176(raw)"))
        assertTrue(copy.contains("if (k != out)"))
    }
}
