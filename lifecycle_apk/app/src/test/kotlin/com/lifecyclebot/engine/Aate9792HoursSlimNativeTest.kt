package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HoursSlim9597
import com.lifecyclebot.engine.truth.NativeCore9765
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

/** V5.0.9792 (R255) — the Rust cut of the hours file gives the Kotlin reference's bytes, row for row. */
class Aate9792HoursSlimNativeTest {
    private val mint = "63hc4n3M1wjJCie9Ri1t78971Ky51uH3MBkr1dYBpump"
    private val rows = listOf(
        "{\"t\":1797372553000,\"mint\":\"$mint\",\"lane\":\"SHITCOIN\",\"admitted\":\"TRUE\",\"diag\":{\"mint\":\"nested\",\"x\":[1,{\"y\":\"a\\\\\\\"b\"}]},\"net\":12.0}",
        "{\"mint\":\"$mint\",\"t\":null,\"net\":1}",
        "{\"mint\": \"$mint\", \"t\": 1, \"reason\": \"" + "\\u00e9".repeat(79) + "\\ud83d\\ude00tail\", \"path9013\": {\"dip\": -3.1}}",
        "{\"mint\":\"$mint\",\"t\":1,\"reason\":\"" + "é".repeat(79) + "😀\",\"admitted\":3,\"heldPeakPct\":null}",
        "{\"mint\":\"$mint\",\"t\":1,\"lane\":\"MOON",
        "not json", "", "{\"mint\":\"\",\"t\":1}")

    private fun cut(native: Boolean): ByteArray {
        HoursSlim9597.resetForTest9792()
        val src = (rows.joinToString("\n")).toByteArray()
        val out = ByteArrayOutputStream()
        if (native) {
            val so = File("src/main/jniLibs/x86_64/libaate_core.so")
            assertTrue(NativeCore9765.loadFileForTest(so.absolutePath))
            val buf = src + '\n'.code.toByte(); val o = ByteArray(buf.size + 4096)
            val packed = NativeCore9765.slimRows(buf, buf.size, o)
            assertEquals("every line read", buf.size.toLong(), packed ushr 32)
            out.write(o, 0, (packed and 0xffffffffL).toInt())
        } else HoursSlim9597.slimLinesKotlin9792(src + '\n'.code.toByte(), src.size + 1, out)
        return out.toByteArray()
    }

    @Test fun rustAndKotlinGiveTheSameBytes() {
        val k = cut(false)
        assertEquals(String(k), String(cut(true)))
        val lines = String(k, Charsets.UTF_8).trimEnd('\n').split('\n')
        assertEquals("the three rows with a coin and a time", 3, lines.size)
        assertEquals("{\"mint\":\"$mint\",\"t\":1797372553000,\"net\":12.0,\"lane\":\"SHITCOIN\",\"admitted\":true}", lines[0])
        assertTrue("a cut surrogate pair is a ?", lines[1].contains("\\u00e9\\u00e9?\"") || lines[1].endsWith("?\",\"path9013\":{\"dip\": -3.1}}"))
        assertTrue(lines[2].endsWith("é?\"}"))
    }

    @Test fun theExportCutsTheWholeFileTheSameWay() {
        val text = (rows.joinToString("\n") + "\n").repeat(3000).toByteArray()
        HoursSlim9597.resetForTest9792()
        val k = ByteArrayOutputStream().also { HoursSlim9597.slimLinesKotlin9792(text, text.size, it) }.toByteArray()
        assertTrue(NativeCore9765.loadFileForTest(File("src/main/jniLibs/x86_64/libaate_core.so").absolutePath))
        val n = ByteArrayOutputStream()
        assertEquals(9000L, HoursSlim9597.cut9792(ByteArrayInputStream(text), n))
        assertTrue(n.toByteArray().contentEquals(k))
        assertTrue(HoursSlim9597.line9792(), HoursSlim9597.line9792().contains("mismatches=0"))
    }
}
