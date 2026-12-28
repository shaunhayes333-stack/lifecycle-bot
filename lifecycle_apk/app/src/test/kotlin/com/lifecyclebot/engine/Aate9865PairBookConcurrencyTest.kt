package com.lifecyclebot.engine

import com.lifecyclebot.network.QuoteTruth8952
import com.lifecyclebot.network.ChainLaunchFeed8179
import com.lifecyclebot.engine.truth.AddressMap9729
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.Executors
import java.util.Random

class Aate9865PairBookConcurrencyTest {
    private val quote = ChainLaunchFeed8179.USDC_8179
    private val paired = "XsDoVfqeBukxuZHWhdvWHBhgEHjGNst4MLodqsJHzoB"
    private fun mint(i: Int): String = AddressMap9729.encode(longArrayOf(1L,2L,3L,i.toLong()),0)

    @Test fun decisionReadsDoNotWaitForThePairWriterMonitor() {
        val b = QuoteTruth8952.PairBook9729()
        val key=mint(1); b.put(key,quote)
        val locked=CountDownLatch(1); val release=CountDownLatch(1)
        val e=Executors.newFixedThreadPool(2)
        try {
            val writer=e.submit {
                synchronized(b) {
                    locked.countDown()
                    check(release.await(10,TimeUnit.SECONDS))
                }
            }
            assertTrue(locked.await(2,TimeUnit.SECONDS))
            // Old get() blocks until the writer releases the monitor. Exact
            // quote, missing-key status and captured rows must all answer while held.
            val read = e.submit<Boolean> {
                b[key] == quote && !b.containsKey(mint(2)) && b.size == 1 &&
                    b.rows().toMap() == mapOf(key to quote)
            }
            assertTrue(read.get(2,TimeUnit.SECONDS))
            release.countDown(); writer.get(2,TimeUnit.SECONDS)
        } finally { release.countDown(); e.shutdownNow() }
    }

    @Test fun pausedCheckpointEnumerationNeitherBlocksWritesNorChangesItsCapturedRows() {
        val b=QuoteTruth8952.PairBook9729()
        repeat(150){ b.put(mint(it),quote) }
        val original=b.rows().toMap()
        val paused=CountDownLatch(1); val release=CountDownLatch(1)
        val e=Executors.newFixedThreadPool(2)
        try {
            val saved=e.submit<Map<String,String>> {
                val rows=HashMap<String,String>()
                b.forEachSnapshot9865 { key,q ->
                    if(rows.isEmpty()) { paused.countDown(); check(release.await(10,TimeUnit.SECONDS)) }
                    rows[key]=q
                }
                rows
            }
            assertTrue(paused.await(2,TimeUnit.SECONDS))
            val write=e.submit<Boolean> {
                b.put(mint(0),paired)
                b.put(mint(150),paired)
                b.dropOldest(1)
                b[mint(0)]==paired && b[mint(150)]==paired && !b.containsKey(mint(1))
            }
            assertTrue(write.get(2,TimeUnit.SECONDS))
            release.countDown()
            assertEquals(original,saved.get(2,TimeUnit.SECONDS))
        } finally { release.countDown(); e.shutdownNow() }
    }

    @Test fun packedSnapshotMatchesOldestOrderAndExactKeysWithReadOnlyFallbackText() {
        val b=QuoteTruth8952.PairBook9729()
        val ref=LinkedHashMap<String,String>()
        val r=Random(9865)
        val keys=(0..500).map(::mint) + listOf("fallback","leadingZero", "1".repeat(33))
        repeat(10_000) {
            val k=keys[r.nextInt(keys.size)]
            when(r.nextInt(6)) {
                0 -> {
                    val old=ref[k]
                    assertEquals(old,b.putIfAbsent(k,quote))
                    if(old==null) ref[k]=quote
                }
                1 -> {
                    val n=r.nextInt(5)
                    b.dropOldest(n)
                    repeat(n.coerceAtMost(ref.size)){ref.remove(ref.keys.first())}
                }
                2 -> assertEquals(ref[k],b[k])
                else -> {
                    val q=if(r.nextBoolean()) quote else paired
                    assertEquals(ref.remove(k),b.put(k,q)); ref[k]=q
                }
            }
            assertEquals(ref.size,b.size)
            if(it%101==0) assertEquals(ref,b.rows().toMap())
        }
        assertEquals(ref,b.rows().toMap())
    }

    @Test fun bulkRestoreRetainsLiveQuotesAndMatchesSequentialRestoreEvictionOrder() {
        val live = QuoteTruth8952.PairBook9729(); val reference = QuoteTruth8952.PairBook9729()
        val disk = LinkedHashMap<String,String>()
        repeat(2400) { i -> disk[if(i%17==0) "not-a-mint:$i" else mint(i)] = "disk:"+(i%300) }
        for ((i,k) in disk.keys.withIndex()) if (i%11==0) { live.put(k,paired); reference.put(k,paired) }
        live.restoreAbsent9865(disk); disk.forEach { (k,v)->reference.putIfAbsent(k,v) }
        assertEquals(reference.rows().toMap(),live.rows().toMap())
        repeat(3) { live.dropOldest(213); reference.dropOldest(213)
            assertEquals(reference.rows().toMap(),live.rows().toMap()) }
    }

    @Test fun supersededRowsCompactWithoutLosingQuoteOrRetainingDeadVersions() {
        val b=QuoteTruth8952.PairBook9729();val key=mint(4)
        repeat(8000){b.put(key,if(it%2==0)quote else paired)}
        assertEquals(1,b.size);assertEquals(mapOf(key to paired),b.rows().toMap())
        assertTrue("bounded packed arena waves, not a per-update resident record",b.bytes() in 1..(3*512*56).toLong())
        b.clear();assertEquals(0L,b.bytes())
    }
    @Test fun nativeFrontierIsStableAcrossCompactionOrClearDuringCheckpoint() {
        val b=QuoteTruth8952.PairBook9729();repeat(20){b.put(mint(it),quote)}
        val expect=b.rows().toMap();val got=HashMap<String,String>()
        b.forEachSnapshot9865{k,q->
            if(got.isEmpty()){repeat(2049){b.put(mint(2),if(it%2==0) quote else paired)};b.clear();b.put(k,paired)}
            got[k]=q
        }
        assertEquals(expect,got);assertEquals(1,b.size)
    }

    @Test fun unreadOrUnnamedDenominationCannotBecomeSolOrDerivePool() {
        val base=mint(99)
        val loaded=QuoteTruth8952::class.java.getDeclaredField("loaded9107").apply{isAccessible=true}
        QuoteTruth8952.resetForTest8952()
        try {
            loaded.setBoolean(QuoteTruth8952,false)
            assertFalse(QuoteTruth8952.solCurveKnown9865(base))
            assertNull(QuoteTruth8952.lamportFactor9106(base))
            QuoteTruth8952.noteNonSol8952(base,QuoteTruth8952.OTHER,Double.NaN)
            assertFalse(QuoteTruth8952.solCurveKnown9865(base))
            assertTrue(QuoteTruth8952.nonSol8952(base))
            assertNull(QuoteTruth8952.lamportFactor9106(base))
            QuoteTruth8952.notePair9106(base,quote)
            assertEquals(quote,QuoteTruth8952.quoteMintOf9105(base))
            assertFalse(QuoteTruth8952.solCurveKnown9865(base))
            loaded.setBoolean(QuoteTruth8952,true)
            assertTrue(QuoteTruth8952.solCurveKnown9865(mint(100)))
            assertEquals(1.0,QuoteTruth8952.lamportFactor9106(mint(100))!!,0.0)
            assertFalse(QuoteTruth8952.solCurveKnown9865(base))
        } finally { QuoteTruth8952.resetForTest8952() }
    }
}
