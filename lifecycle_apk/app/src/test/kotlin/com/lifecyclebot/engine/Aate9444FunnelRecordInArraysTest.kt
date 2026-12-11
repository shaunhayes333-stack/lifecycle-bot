package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.SpecialistCausalFunnel6625 as F
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9444 — a funnel record's stages and outcomes in arrays read exactly as the LinkedHashMap / LinkedHashSet they replace. */
class Aate9444FunnelRecordInArraysTest {
    @Test fun stagesMatchALinkedHashMap() {
        val rnd = java.util.Random(9444)
        repeat(300) {
            val a = F.StageTimes9444(); val b = LinkedHashMap<F.Stage, Long>()
            repeat(rnd.nextInt(30)) {
                val st = F.Stage.values()[rnd.nextInt(F.Stage.values().size)]
                when (rnd.nextInt(5)) {
                    0 -> assertEquals(b.remove(st), a.remove(st))
                    else -> { val v = 1_000L + rnd.nextInt(1_000_000); assertEquals(b.put(st, v), a.put(st, v)) }
                }
                assertEquals(b.size, a.size)
                assertEquals(b.keys.toList(), a.keys.toList())          // insertion order kept
                assertEquals(b.values.toList(), a.values.toList())
                assertEquals(b.values.maxOrNull(), a.values.maxOrNull())
                for (s in F.Stage.values()) { assertEquals(s in b, s in a); assertEquals(b[s], a[s]) }
                assertEquals(b, a); assertEquals(b.hashCode(), a.hashCode())
            }
        }
        assertNull(F.StageTimes9444()[F.Stage.OPEN])
    }

    @Test fun outcomesMatchALinkedHashSet() {
        val rnd = java.util.Random(4449)
        val words = listOf("FDG_ALLOW", "MARK_READY", "SIZED_EXECUTABLE", "SIZE", "ORPHAN_EXEC_NO_TICKET_7537", "DISCOVER", "x")
        repeat(300) {
            val a = F.Outcomes9444(); val b = LinkedHashSet<String>()
            repeat(rnd.nextInt(25)) {
                val w = String(words[rnd.nextInt(words.size)].toCharArray())   // a fresh String each time
                assertEquals(b.add(w), a.add(w))
                assertEquals(b.toList(), a.toList())
                for (x in words) assertEquals(x in b, x in a)
            }
            val ia = a.iterator(); val ib = b.iterator()
            while (ib.hasNext()) { assertEquals(ib.next(), ia.next()); if (rnd.nextBoolean()) { ib.remove(); ia.remove() } }
            assertFalse(ia.hasNext())
            assertEquals(b.toList(), a.toList()); assertEquals(b, a)
        }
        assertTrue(F.Outcomes9444().isEmpty())
    }

    @Test fun theWiring() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/MemeExecutionFunnelReceivers6625.kt").readText()
        assertTrue(s.contains("val stages: MutableMap<Stage, Long> = StageTimes9444(),"))
        assertTrue(s.contains("val outcomes: MutableSet<String> = Outcomes9444(),"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9444."))
    }
}
