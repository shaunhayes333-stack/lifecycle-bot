package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.JsonRows9728
import com.lifecyclebot.engine.truth.ObservationCheckpointText9325
import java.io.StringWriter
import kotlin.random.Random
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class Aate9764CheckpointQuoteTest {
    // The 9763 character-at-a-time output, including its exact choice of escape spelling.
    private fun legacy(s: String) = buildString {
        append('"')
        for (c in s) when {
            c == '"' || c == '\\' -> append('\\').append(c)
            c == '\n' -> append("\\n")
            c < ' ' || c == '\u2028' || c == '\u2029' -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
            else -> append(c)
        }
        append('"')
    }

    private fun compare(key: String, value: String) {
        val expected = "{" + legacy(key) + ":" + legacy(value) + "}"
        val actual = ObservationCheckpointText9325().put(key, value).finish()
        assertEquals(expected, actual)
        assertArrayEquals(expected.toByteArray(), actual.toByteArray())
    }

    @Test fun everyUtf16CodeUnitMatchesInBothFieldNamesAndValues() {
        for (base in 0..65535 step 256) {
            val s = String(CharArray(256) { (base + it).toChar() })
            compare(s, s)
        }
    }

    @Test fun ordinaryRunsAndAdjacentEscapesMatchAtBothEnds() {
        val text = "asset/Ω東京🙂".repeat(512)
        for (s in listOf("", "plain", text, "\n$text", "$text\\", "\u0000\"\n\\\u2028\u2029",
            "\r\b\t\u000c\u001f$text\"$text\n", "\uD800\\\uDC00")) {
            compare(s, s)
        }
    }

    @Test fun randomMixturesMatchIncludingIsolatedSurrogates() {
        val random = Random(9764)
        val escapes = "\"\\\n\u0000\u001f\u2028\u2029"
        repeat(1_000) {
            val s = String(CharArray(random.nextInt(256)) {
                if (random.nextInt(4) == 0) escapes.random(random) else random.nextInt(65536).toChar()
            })
            compare("k$s", s)
        }
    }

    @Test fun nestedObjectsAndReusedRowsDoNotLeakPreviousText() {
        val sink = StringWriter()
        val rows = JsonRows9728(sink)
        val samples = listOf("first\nrow", "", "all safe", "q\"\\\u2029")
        for (s in samples) rows.row { put("items", JSONArray().put(JSONObject().put(s, s))) }
        rows.end()
        val expected = samples.joinToString(",", "[", "]") {
            "{\"items\":[{" + legacy(it) + ":" + legacy(it) + "}]}"
        }
        assertEquals(expected, sink.toString())
    }
}
