package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AddressMap9729
import com.lifecyclebot.engine.truth.CompactIdMap9729
import com.lifecyclebot.engine.truth.NativeBytes9729
import com.lifecyclebot.engine.truth.NativeMemory9729
import com.lifecyclebot.engine.truth.NativeRowList9729
import com.lifecyclebot.engine.truth.NativeRows9729
import com.lifecyclebot.engine.truth.NativeTable9729
import com.lifecyclebot.engine.truth.NativeText9729
import java.math.BigInteger
import java.util.Random
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

/** V5.0.9729 — every structure outside the heap answers exactly as the collection it replaced. */
class Aate9729NativeMemoryTest {
    @After fun back() { NativeMemory9729.onlyHeapForTest9729 = false }

    private val alphabet = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
    private fun base58(b: ByteArray): String {
        var n = BigInteger(1, b); val sb = StringBuilder()
        while (n.signum() > 0) { val (q, r) = n.divideAndRemainder(BigInteger.valueOf(58)); sb.append(alphabet[r.toInt()]); n = q }
        for (x in b) if (x.toInt() == 0) sb.append('1') else break
        return sb.reverse().toString()
    }
    private fun address(r: Random, zeros: Int = 0) = base58(ByteArray(32).also { r.nextBytes(it); for (i in 0 until zeros) it[i] = 0 })

    @Test fun aBlockIsZeroedOutsideTheHeapAndTheFallbackStillWorks() {
        val b = NativeMemory9729.block(10)
        assertTrue(b.capacity() >= 10); assertTrue("not a Java array", b.isDirect); for (i in 0 until b.capacity()) assertEquals(0.toByte(), b.get(i))
        NativeMemory9729.onlyHeapForTest9729 = true
        val h = NativeMemory9729.block(5000)
        assertFalse(h.isDirect); assertEquals(8192, h.capacity())
        val t = NativeTable9729(); t.put("a", 1L); assertEquals(1L, t.get("a"))
        assertTrue(NativeMemory9729.line().contains("heapFallback="))
    }

    @Test fun anAddressComesBackAsItsOwnText() {
        val r = Random(9729)
        val k = LongArray(12)
        for (z in 0..32) repeat(20) {
            val a = address(r, z)
            assertTrue(a, AddressMap9729.decode(a, k)); assertEquals(a, AddressMap9729.encode(k, 0))
        }
        for (bad in listOf("", "short", "O".repeat(40), "0".repeat(43), "z".repeat(44), "1".repeat(33), "é".repeat(40))) assertFalse(bad, AddressMap9729.decode(bad, k))
        assertEquals("So11111111111111111111111111111111111111112", "So11111111111111111111111111111111111111112".also { AddressMap9729.decode(it, k) }.let { AddressMap9729.encode(k, 0) })
    }

    @Test fun theAddressMapAnswersAsAHashMap() {
        val r = Random(1); val m = AddressMap9729(); val ref = HashMap<String, Long>()
        val names = List(4000) { if (it % 50 == 0) "test-mint-$it" else address(r, if (it % 97 == 0) 3 else 0) }
        repeat(40_000) { i ->
            val n = names[r.nextInt(names.size)]; val v = r.nextInt(1_000_000).toLong()
            val had = ref[n] ?: AddressMap9729.ABSENT
            when (r.nextInt(3)) {
                0 -> { assertEquals(had, m.put(n, v)); ref[n] = v }
                1 -> { assertEquals(had, m.putIfAbsent(n, v)); ref.putIfAbsent(n, v) }
                else -> { assertEquals(had, m.get(n)); assertEquals(n in ref, m.contains(n)) }
            }
            if (i % 9_999 == 0) { val cut = r.nextInt(500_000).toLong(); m.retain { it >= cut }; ref.values.removeAll { it < cut } }
            if (i % 5_000 == 0) assertEquals(ref.size, m.size())
        }
        val got = HashMap<String, Long>(); m.forEach { a, v -> assertNull(got.put(a, v)) }
        assertEquals(ref, got); assertEquals(ref.values.sorted(), m.values().sorted())
        m.clear(); assertEquals(0, m.size()); assertFalse(m.contains(names[1]))
    }

    @Test fun theTextTableAnswersAsAHashMapThroughRemovalsAndRebuilds() {
        val r = Random(2); val t = NativeTable9729(); val ref = HashMap<String, Long>()
        val names = List(6000) { i -> when (i % 4) { 0 -> "k$i"; 1 -> address(r) + "|" + i; 2 -> "漢字é$i"; else -> "é".repeat(i % 7) + "#$i" } } + ""
        repeat(120_000) { i ->
            val n = names[r.nextInt(names.size)]; val v = r.nextInt(100_000).toLong() - 50_000L
            val had = ref[n] ?: NativeTable9729.ABSENT
            when (r.nextInt(6)) {
                0, 1 -> { assertEquals(had, t.put(n, v)); ref[n] = v }
                2 -> { assertEquals(had, t.putIfAbsent(n, v)); ref.putIfAbsent(n, v) }
                3 -> { assertEquals(had, t.remove(n)); ref.remove(n) }
                4 -> { val e = if (r.nextBoolean()) had else 7L; val ok = n in ref && ref[n] == e; assertEquals(ok, t.replace(n, e, v)); if (ok) ref[n] = v }
                else -> { assertEquals(had, t.get(n)); assertEquals(n in ref, t.contains(n)) }
            }
            if (i % 30_000 == 29_999) { t.removeIf { it < -20_000L }; ref.values.removeAll { it < -20_000L } }
            if (i % 10_000 == 0) assertEquals(ref.size, t.size())
        }
        val got = HashMap<String, Long>(); t.forEach { a, v -> assertNull(got.put(a, v)) }
        assertEquals(ref, got)
    }

    @Test fun trimmingKeepsTheNewestAndExactlyThatMany() {
        val t = NativeTable9729()
        for (i in 0 until 5000) t.put("s$i", (i / 3).toLong())   // values repeat, so the cut falls inside a tie
        t.keepLargest(1000); assertEquals(1000, t.size())
        for (i in 4002 until 5000) assertTrue("s$i", t.contains("s$i"))
        for (i in 0 until 3999) assertFalse("s$i", t.contains("s$i"))
        t.keepLargest(1000); assertEquals(1000, t.size()); t.keepLargest(0); assertEquals(0, t.size()); assertEquals(NativeTable9729.ABSENT, t.get("s4999"))
    }

    @Test fun theTableStaysBoundedWhenKeysComeAndGo() {
        val t = NativeTable9729(); var most = 0L
        for (i in 0 until 200_000) { t.put("identity-$i", i.toLong()); if (i >= 1000) t.remove("identity-${i - 1000}"); most = maxOf(most, t.bytes()) }
        assertEquals(1000, t.size()); assertTrue("$most", most < 1_000_000L)
    }

    @Test fun theIdMapAnswersAsAHashMap() {
        val r = Random(3); val m = CompactIdMap9729(); val ref = HashMap<String, String>()
        repeat(60_000) {
            val n = "trade-${r.nextInt(3000)}"
            when (r.nextInt(4)) {
                0, 1 -> { val v = "v$it"; assertEquals(ref.put(n, v), m.put(n, v)) }
                2 -> assertEquals(ref.remove(n), m.remove(n))
                else -> { assertEquals(ref[n], m[n]); assertEquals(n in ref, m.containsKey(n)) }
            }
        }
        assertEquals(ref, m.toMap()); assertEquals(ref.keys, m.idSet()); assertEquals(ref.size, m.size)
        val s = m.asSet(); val one = ref.keys.first()
        assertFalse(s.add(one)); assertTrue(s.remove(one)); assertFalse(one in s); assertTrue(s.add(one)); s.clear(); assertEquals(0, m.size)
    }

    @Test fun bytesReadBackAcrossBlocks() {
        val r = Random(4); val b = NativeBytes9729(); val all = java.io.ByteArrayOutputStream()
        repeat(200) { val p = ByteArray(r.nextInt(9_000)); r.nextBytes(p); b.append(p, 0, p.size); all.write(p) }
        val want = all.toByteArray(); assertEquals(want.size.toLong(), b.length); assertTrue(want.size > 2 * NativeBytes9729.BLOCK)
        assertArrayEquals(want, b.input().readBytes())
        assertArrayEquals(want.copyOfRange(262_000, 263_000), b.input(262_000L, 263_000L).readBytes())
        assertEquals(want[262_143], b.byteAt(262_143L))
    }

    @Test fun aLongTextIsTheSameTextAndItsPiecesAreItsUtf8() {
        val r = Random(5); val t = NativeText9729(); val want = StringBuilder()
        val bits = listOf("abc", "{\"k\":1.25E-7}", "é", "漢", "\uD83D\uDE80", "\n", "x".repeat(40_000))
        repeat(3_000) { val s = bits[if (r.nextInt(400) == 0) 6 else r.nextInt(6)]; t.buffer().append(s); t.drain(); want.append(s) }
        t.write("\uD83D").write("\uDE80").write("tail"); want.append("\uD83D\uDE80tail")
        t.close()
        assertEquals(want.toString(), t.toString()); assertEquals(want.length, t.length)
        assertEquals(want.toString().toByteArray(Charsets.UTF_8).size.toLong(), t.utf8Length())
        val back = StringBuilder(); var last = -1
        val n = t.pieces(10_000) { i, p -> assertEquals(last + 1, i); last = i; assertTrue(p.size <= 10_000); back.append(String(p, Charsets.UTF_8)) }
        assertEquals(want.toString(), back.toString()); assertEquals(last + 1, n)
        assertEquals("ab" + t.toString() + "c", NativeText9729().write("ab").write(t).write("c").close().toString())
        assertEquals("", NativeText9729().close().toString())
    }

    @Test fun numberRowsKeepEveryBitAndPlacesAreReused() {
        val s = NativeRows9729(3)
        val odd = doubleArrayOf(Double.NaN, -0.0, Double.fromBits(0x7ff8000000000123L))
        val a = s.add(odd); val b = s.add(doubleArrayOf(1.0, Double.NEGATIVE_INFINITY, Double.MIN_VALUE))
        assertArrayEquals(odd.map { it.toRawBits() }.toLongArray(), s.get(a).map { it.toRawBits() }.toLongArray())
        s.release(a); assertEquals(a, s.add(doubleArrayOf(4.0, 5.0, 6.0))); assertEquals(1.0, s.get(b)[0], 0.0)
        for (i in 0 until 5_000) s.add(doubleArrayOf(i.toDouble(), 0.0, 0.0)); assertEquals(4.0, s.get(a)[0], 0.0)
    }

    private class R(val id: Int, val x: DoubleArray)
    @Test fun theRowListAnswersAsAnArrayList() {
        val r = Random(6); val ref = ArrayList<R>()
        val l = NativeRowList9729<R>({ it.x }, { R(it.id, DoubleArray(0)) }, { k, x -> R(k.id, x) })
        fun same() { assertEquals(ref.size, l.size); for (i in ref.indices) { assertEquals(ref[i].id, l[i].id); assertArrayEquals(ref[i].x, l[i].x, 0.0) } }
        var id = 0
        repeat(5_000) {
            val row = R(id++, DoubleArray(if (r.nextInt(40) == 0) 3 else 7) { r.nextGaussian() })
            when (r.nextInt(5)) {
                0, 1, 2 -> { ref.add(row); l.add(row) }
                3 -> if (ref.isNotEmpty()) { val i = r.nextInt(ref.size); assertEquals(ref.removeAt(i).id, l.removeAt(i).id) }
                else -> if (ref.isNotEmpty()) { val i = r.nextInt(ref.size); ref[i] = row; l[i] = row }
            }
        }
        same()
        ref.sortBy { it.x[0] }; l.sortBy { it.x[0] }; same()
        ref.subList(0, 100).clear(); l.subList(0, 100).clear(); same()
        val copy = ArrayList(l); l.clear(); l.addAll(copy); same()
        l.clear(); assertTrue(l.isEmpty())
    }
}
