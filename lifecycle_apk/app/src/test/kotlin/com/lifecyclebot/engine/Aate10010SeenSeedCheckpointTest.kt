package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EdgeModel8537 as E
import com.lifecyclebot.engine.truth.EdgeObservationBook9645
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import kotlin.random.Random

/** V5.0.10010 (R638): the seen seed read from its checkpoint and the rows appended since sees what a whole read sees. */
class Aate10010SeenSeedCheckpointTest {
    @Test fun a_range_read_split_at_any_line_start_hands_over_the_same_lines() {
        val rnd = Random(10010); val mark = "\"s\":true".toByteArray(Charsets.US_ASCII)
        repeat(400) {
            val sb = StringBuilder()
            repeat(rnd.nextInt(0, 50)) {
                sb.append(if (rnd.nextBoolean()) "{\"s\":true,\"x\":${rnd.nextInt()}}" else "{\"y\":\"${"é".repeat(rnd.nextInt(0, 3))}\"}")
                sb.append(listOf("\n", "\r\n", "\r", "\n\n")[rnd.nextInt(4)])
            }
            if (rnd.nextInt(6) == 0) sb.append("{\"s\":true,\"z\":\"" + "A".repeat(rnd.nextInt(70_000, 140_000)) + "\"}\n")
            if (rnd.nextBoolean()) sb.append("{\"s\":true,\"partial")
            val f = File.createTempFile("seen", ".jsonl"); f.writeText(sb.toString())
            val whole = ArrayList<String>(); E.forEachMarkedLine9448(f, 0, mark) { whole.add(it) }
            val bytes = f.readBytes(); var end = 0L
            for (i in bytes.indices.reversed()) if (bytes[i] == 10.toByte()) { end = i + 1L; break }
            val starts = (0 until end.toInt()).filter { it == 0 || bytes[it - 1] == 10.toByte() }
            val cut = if (starts.isEmpty()) 0L else starts[rnd.nextInt(starts.size)].toLong()
            val split = ArrayList<String>()
            E.forEachMarkedLineRange10010(f, 0L, cut, 0, mark) { split.add(it) }
            E.forEachMarkedLineRange10010(f, cut, end, 0, mark) { split.add(it) }
            E.forEachMarkedLineRange10010(f, end, Long.MAX_VALUE, 0, mark) { split.add(it) }
            assertEquals(whole, split)
            f.delete()
        }
    }

    @Test fun every_seen_record_and_the_book_round_trip() {
        val rnd = Random(3)
        val buckets = HashMap<String, E.Oos>()
        repeat(40) { k -> val o = E.Oos(); repeat(rnd.nextInt(1, 30)) { o.add(rnd.nextDouble(-20.0, 40.0), rnd.nextDouble(-100.0, 900.0)) }; buckets["net|L$k|m"] = o }
        val book = EdgeObservationBook9645()
        repeat(50) { book.record(EdgeObservationBook9645.Key("m$it", "CORE", it.toLong(), 3_600_000L, "LIVE", 8801),
            EdgeObservationBook9645.Outcome(it % 2 == 0, it * 1.5, it * 0.5, true, false)) }
        val bytes = ByteArrayOutputStream().also { b -> DataOutputStream(b).use { E.writeSeen10010(it, buckets, book) } }.toByteArray()
        val back = HashMap<String, E.Oos>(); val book2 = EdgeObservationBook9645()
        E.readSeen10010(DataInputStream(ByteArrayInputStream(bytes)), back, book2)
        assertEquals(buckets.keys, back.keys)
        for ((k, o) in buckets) { val b = back.getValue(k)
            assertEquals(listOf(o.selN, o.selWin, o.allN, o.negN, o.refN, o.keepN), listOf(b.selN, b.selWin, b.allN, b.negN, b.refN, b.keepN))
            assertEquals(listOf(o.selSum, o.selSq, o.allSum, o.negSum, o.refSum, o.refSq, o.keepSum, o.keepSq).map { it.toRawBits() },
                listOf(b.selSum, b.selSq, b.allSum, b.negSum, b.refSum, b.refSq, b.keepSum, b.keepSq).map { it.toRawBits() })
            assertTrue(o.tierN.contentEquals(b.tierN) && o.tierSum.contentEquals(b.tierSum) && o.tierSq.contentEquals(b.tierSq))
        }
        val again = ByteArrayOutputStream().also { b -> DataOutputStream(b).use { E.writeSeen10010(it, back, book2) } }.toByteArray()
        assertTrue("the book and the records write back byte for byte", bytes.contentEquals(again))
    }

    @Test fun the_seed_reads_only_the_rows_after_its_checkpoint_while_the_file_is_the_window() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/EdgeModel8537.kt").readText()
        assertTrue(s.contains("val c = DatasetSeedCheckpoint9043.restore(ckpt, file, policy) { input -> readSeen10010(input, buckets, seed) }"))
        assertTrue(s.contains("if (skip9448 == 0) {"))
        assertTrue(s.contains("forEachMarkedLineRange10010(file, end, Long.MAX_VALUE, 0, SEEN_MARK_9448, row)   // an in-progress last line, as before"))
        assertTrue(s.contains("build=\${try { com.lifecyclebot.BuildConfig.VERSION_NAME }"))
    }
}
