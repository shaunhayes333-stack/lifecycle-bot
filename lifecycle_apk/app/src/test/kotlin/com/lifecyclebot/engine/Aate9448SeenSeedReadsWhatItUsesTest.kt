package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EdgeModel8537 as E
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9448 — the seen seed decodes only marked lines and reads only the keys its checks read; the same rows give the same answers. */
class Aate9448SeenSeedReadsWhatItUsesTest {
    @Test fun topLevelValuesWalkNestedValuesAndStrings() {
        val line = """{"a":1,"lane":"MOON{SHOT}","x":{"t":5,"s":"q\"}]","arr":[1,{"b":[2,3]}]},"t":-1.5e3 ,"net":null,"fill":true,"y":[ "}" ],"labelRecipe9043":{"k":[1,2],"s":"a\\b"}}"""
        val v = E.topLevelValues9448(line, setOf("lane", "t", "net", "fill", "labelRecipe9043", "absent"))!!
        assertEquals("\"MOON{SHOT}\"", v["lane"]); assertEquals("-1.5e3", v["t"]); assertEquals("null", v["net"]); assertEquals("true", v["fill"])
        assertEquals("{\"k\":[1,2],\"s\":\"a\\\\b\"}", v["labelRecipe9043"])
        assertEquals(listOf("lane", "t", "net", "fill", "labelRecipe9043"), v.keys.toList())
        assertNull("not one object", E.topLevelValues9448("""{"a":1} x""", setOf("a")))
        assertNull("unterminated", E.topLevelValues9448("""{"a":"x""", setOf("a")))
        assertNull("escaped name: the full parse reads it", E.topLevelValues9448("{\"la\\u006ee\":\"X\"}", setOf("lane")))   // V5.0.9449 — the name written with a backslash-u escape (the raw string had lost it)
        assertEquals(emptyMap<String, String>(), E.topLevelValues9448("{ }", setOf("a")))
    }

    @Test fun realRowsReadTheSameThroughEitherParser() {
        val lines = File("src/test/resources/edge_rows_9448.jsonl").readLines().filter { it.isNotBlank() }
        assertTrue(lines.size >= 6)
        for (line in lines) {
            val full = JSONObject(line)
            val light = E.seenRow9448(line)!!
            for (k in E.SEEN_KEYS_9448) {
                assertEquals(k, full.has(k), light.has(k))
                if (full.has(k)) assertEquals(k, full.get(k).toString(), light.get(k).toString())
            }
            assertEquals(com.lifecyclebot.engine.truth.LabelSight9204.rowSeen9204(full), com.lifecyclebot.engine.truth.LabelSight9204.rowSeen9204(light))
            val a = runCatching { E.tierSeedRow8868(full) }; val b = runCatching { E.tierSeedRow8868(light) }
            assertEquals(a.getOrNull(), b.getOrNull())
            assertEquals(a.exceptionOrNull()?.javaClass, b.exceptionOrNull()?.javaClass)
        }
    }

    @Test fun markedLinesSplitAsForEachLineDoes() {
        val f = File.createTempFile("seen9448", ".jsonl")
        try {
            val mark = "\"sawLow9204\":true"
            f.writeBytes(("a$mark\r\nb\rc$mark\n\nd$mark\r\r$mark é tail$mark").toByteArray(Charsets.UTF_8))
            for (skip in 0..7) {
                val want = ArrayList<String>(); var i = 0
                f.forEachLine { if (i++ >= skip && it.contains(mark)) want.add(it) }
                val got = ArrayList<String>()
                E.forEachMarkedLine9448(f, skip, mark.toByteArray(Charsets.US_ASCII)) { got.add(it) }
                assertEquals("skip=$skip", want, got)
            }
            assertEquals(E.countLines8863(f), run { var n = 0; f.forEachLine { n++ }; n })
        } finally { f.delete() }
    }

    @Test fun theWiring() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/EdgeModel8537.kt").readText()
        // V5.0.10010 (R638): the same reader takes the rows as one function, on the whole file or from the seen checkpoint on
        assertTrue(s.contains("} else forEachMarkedLine9448(file, skip9448, SEEN_MARK_9448, row)"))
        assertTrue(s.contains("lines += forEachMarkedLineRange10010(file, from, end, 0, SEEN_MARK_9448, row)"))
        assertTrue(s.contains("val o = seenRow9448(line) ?: org.json.JSONObject(line)"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/network/HeliusWebSocket.kt").readText().contains("decisionEvidence8397 || decisionAsk9448 || mint in pinnedMints7807()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9448."))
    }
}
