package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HunterTape9384 as T
import com.lifecyclebot.engine.truth.HunterSelf9462 as S
import com.lifecyclebot.engine.truth.RunnerHunter9230 as H
import com.lifecyclebot.engine.truth.TreeRanker8737
import org.junit.Assert.*
import org.junit.Before
import org.junit.After
import org.junit.Test
import java.io.*

/** Actual codec, scorer and grader; provider/UI/shadow side effects are explicitly outside the deterministic owner fixture. */
class Aate9465HunterContinuityTest {
    @Before fun before() { H.resetForTest9230(); H.installForTest9230(null); S.resetForTest9462() }
    @After fun after() { H.resetForTest9230(); H.installForTest9230(null); S.resetForTest9462() }
    private fun bars() = listOf(
        doubleArrayOf(0.0, 1.0, 1.0, 1.0, 1.0, 2.0, 1.0, 0.123456789012345, 0.5),
        doubleArrayOf(10.0, 1.0, 1.0, 1.0, 1.0, 2.0, 1.0, 1.0, 0.5),
        doubleArrayOf(20.0, 1.0, 1.0, .8, .8, 2.0, 1.0, 1.0, .5),
        doubleArrayOf(30.0, .8, .8, .5, .5, 2.0, 1.0, 1.0, .5),
        // A confirmed stop at 40s and delayed sale at 50s, never an early horizon mark.
        doubleArrayOf(40.0, .5, .5, .4, .5, 2.0, 1.0, 1.0, .5),
        doubleArrayOf(50.0, .5, .5, .5, .5, 2.0, 1.0, 1.0, .5))
    private fun receipt(id: String = "generation:1", bar: Int = 0, threshold: Int = 0, lag: Long = 25000L,
                        source: T.Model9465 = H.shippedProducer9465, timely: Boolean = true,
                        features: DoubleArray = DoubleArray(45) { it + .123456789012345 }) =
        T.Scored9465(bar, threshold, 20.0, true, lag, features, source, 1000L + (bar + 1L) * 10000L,
            1000L + (bar + 1L) * 10000L + lag, 50.0, 10.0, id, timely, true)
    private fun saved(mint: String = "full-mint", score: List<T.Scored9465> = listOf(receipt()), b: List<DoubleArray> = bars()) =
        T.Saved(mint, 1000L, false, 3, true, 2, false, 60000L, 6L, b,
            score.map { doubleArrayOf(it.barIdx.toDouble(), it.thrIdx.toDouble(), it.score, if (it.pick) 1.0 else 0.0) }, score,
            3, listOf(DoubleArray(8) { it + .0123456789 }, null, DoubleArray(8) { it + .987654321 }, null, null, null, null),
            doubleArrayOf(3.0, 1.0, 2.0), doubleArrayOf(60.0, .5, .7, .4, .6, 3.0, 1.0, .4, .1),
            T.Pick9465(36000L, .00001, 20.0, 0, 35.0, 400L, score.firstOrNull()?.receipt9465 ?: "unknown"))
    private fun encoded(s: T.Saved): ByteArray = ByteArrayOutputStream().also { T.write(DataOutputStream(it), 60000L, 60000L, listOf(s)) }.toByteArray()
    private fun decoded(s: T.Saved): T.Saved = requireNotNull(T.read(DataInputStream(ByteArrayInputStream(encoded(s))))).coins.single()
    private fun bits(a: DoubleArray, b: DoubleArray) { assertArrayEquals(a.map { it.toRawBits() }.toLongArray(), b.map { it.toRawBits() }.toLongArray()) }

    @Test fun exactBarsFeaturesClocksAndFullUtf16IdentitySurviveActualCodecAndOwnerRestore() {
        val x = DoubleArray(45) { it + .123456789012345 }; x[3] = Double.fromBits(0x7ff8000000000011L); x[4] = -0.0
        val source = H.shippedProducer9465.copy(source = T.Source9465.SELF, generation = "model-A")
        val original = saved("Aa|BB:\uD800/full-id", listOf(receipt(features = x, source = source)))
        val restored = H.roundTripStateForTest9465(decoded(original))
        assertEquals(original.mint, restored.mint); assertEquals(3, restored.cutIdx9465)
        original.bars.zip(restored.bars).forEach { bits(it.first, it.second) }
        bits(original.open9465!!, restored.open9465!!); bits(original.dev9465!!, restored.dev9465!!)
        original.cuts9465.zip(restored.cuts9465).forEach { (a,b) -> if (a == null) assertNull(b) else bits(a, b!!) }
        val score = restored.scored9465.single()
        bits(x, requireNotNull(score.x9462)); assertEquals(25000L, score.lagMs9461)
        assertEquals(source, score.producer9465); assertEquals(true, score.self9462)
        assertEquals("generation:1", score.receipt9465); assertEquals(50.0, score.actualScore9465!!, 0.0)
        assertEquals(400L, restored.pick9465!!.dispatchIdentity)
        assertEquals(original.pick9465!!.atMs, restored.pick9465!!.atMs)
    }

    @Test fun v1ReadsAsUnknownNeverZeroLatencyOrShippedAndKeepsItsOriginalBars() {
        val bytes = ByteArrayOutputStream(); val o = DataOutputStream(bytes)
        o.writeInt(0x48543834);o.writeInt(1);o.writeLong(60000L);o.writeLong(60000L);o.writeInt(1)
        o.writeUTF("legacy");o.writeLong(1000L);o.writeBoolean(false);o.writeInt(1);o.writeBoolean(true);o.writeInt(0);o.writeBoolean(false);o.writeLong(60000L);o.writeLong(5L)
        o.writeInt(bars().size);bars().forEach { b -> b.forEach { o.writeFloat(it.toFloat()) } }
        o.writeInt(1);o.writeInt(0);o.writeInt(0);o.writeDouble(20.0);o.writeBoolean(true)
        val restored = requireNotNull(T.read(DataInputStream(ByteArrayInputStream(bytes.toByteArray())))).coins.single()
        val score = H.roundTripStateForTest9465(restored).scored9465.single()
        assertNull(score.lagMs9461);assertNull(score.x9462);assertNull(score.producer9465);assertNull(score.self9462);assertNull(score.timely9465)
        H.gradeStateForTest9465(restored, 100000L)
        assertEquals(0, H.lagSamplesForTest9465());assertEquals(0, H.forwardForTest9465(H.shippedProducer9465).first)
        assertEquals(1, H.forwardForTest9465(null).first);assertTrue(S.rowsForTest9465().isEmpty())
    }

    @Test fun badVersionTruncationAndTrailingPayloadDoNotPartiallyRestore() {
        val b = encoded(saved())
        assertNull(T.read(DataInputStream(ByteArrayInputStream(b.copyOf(b.size - 1)))))
        assertNull(T.read(DataInputStream(ByteArrayInputStream(b + byteArrayOf(1)))))
        val bad = b.copyOf();bad[7]=99
        assertNull(T.read(DataInputStream(ByteArrayInputStream(bad))))
        assertTrue(T.restorable(0L,T.MAX_GAP_MS_9384));assertFalse(T.restorable(0L,T.MAX_GAP_MS_9384+1))
    }

    @Test fun malformedContinuationShapesAndInfiniteFeaturesCannotEnterTheOwner() {
        val s=saved()
        fun malformed(cuts:List<DoubleArray?> = s.cuts9465,dev:DoubleArray? = s.dev9465,open:DoubleArray? = s.open9465,
                      score:List<T.Scored9465> = s.scored9465) = T.Saved(s.mint,s.bornMs,s.paired,s.crossed,s.picked,s.copyBits,
            s.graded15m,s.lastSeen,s.openBucket,s.bars,s.scored,score,s.cutIdx9465,cuts,dev,open,s.pick9465)
        for (bad in listOf(malformed(cuts=listOf(DoubleArray(7))),malformed(dev=DoubleArray(2)),malformed(open=DoubleArray(8)),
            malformed(score=listOf(receipt(features=DoubleArray(45).also {it[4]=Double.POSITIVE_INFINITY})))) ) {
            assertNull(T.read(DataInputStream(ByteArrayInputStream(encoded(bad)))))
        }
    }

    @Test fun actualGraderHasIdenticalOutcomeAfterRestartAndDoesNotCreditItTwice() {
        val original = saved();H.gradeStateForTest9465(original, 100000L)
        val before = H.forwardForTest9465(H.shippedProducer9465)
        assertEquals(1, before.first);assertEquals(-3.0, before.second, 1e-12);assertEquals(1,H.lagSamplesForTest9465())
        H.gradeStateForTest9465(decoded(original),100001L)
        assertEquals(before,H.forwardForTest9465(H.shippedProducer9465));assertEquals(1,H.lagSamplesForTest9465())
        assertEquals(1,S.rowsForTest9465().size)
        H.resetForTest9230();S.resetForTest9462();H.gradeStateForTest9465(decoded(original),100000L)
        assertEquals(before,H.forwardForTest9465(H.shippedProducer9465));assertEquals(1,H.lagSamplesForTest9465())
    }

    @Test fun lateQualifiedCrossingDoesNotStealTheLaterTimelyPicksGrade() {
        val old = receipt(id="late",bar=0,threshold=0,timely=false)
        val timely = receipt(id="timely",bar=2,threshold=1,lag=1000L,timely=true)
        H.gradeStateForTest9465(saved(score=listOf(old,timely)),100000L)
        assertEquals(-3.0,H.forwardForTest9465(H.shippedProducer9465).second,1e-12)
        assertEquals(2,S.rowsForTest9465().size)
    }

    @Test fun modelGenerationOwnsItsEvidenceEvenWhenCurrentSelfChanges() {
        val a = self("A",30.0);val b=self("B",70.0)
        val score=receipt(source=a.producer9465,lag=1000L)
        H.pickForTest9230("mint",H.Pick9230(100000L,.001,20.0,0,35.0,receipt9465=score))
        // superseded by V5.0.9561 (R155) — the pick's expected net is its own coin's score (20.0); its producer keeps the spread
        S.installForTest9465(a);assertEquals(20.0,H.fireRecord9230("mint",100001L)!!,0.0)
        S.installForTest9465(b);assertEquals(20.0,H.fireRecord9230("mint",100001L)!!,0.0)
        S.installForTest9465(null);assertEquals(20.0,H.fireRecord9230("mint",100001L)!!,0.0)
        assertEquals(H.recordProducer9465(a.producer9465)[2],H.recordFor9231("mint")[2],0.0)
        repeat(H.MIN_FORWARD_N_9230) { i -> H.gradeStateForTest9465(saved("coin-$i",listOf(receipt("a-$i",lag=1000L,source=a.producer9465))),100000L) }
        assertFalse(H.armedProducer9465(a.producer9465));assertTrue(H.armedProducer9465(b.producer9465));assertTrue(H.armed9230())
        assertEquals(60,H.forwardForTest9465(a.producer9465).first);assertEquals(0,H.forwardForTest9465(b.producer9465).first)
    }

    @Test fun laterPairedClassificationCannotCreditSolOrSelfAuthority() {
        val q=com.lifecyclebot.network.QuoteTruth8952
        q.resetForTest8952()
        try {
            val source=self("original-sol-producer",30.0).producer9465
            val original=saved("late-paired-mint",listOf(receipt(source=source)))
            assertFalse(original.paired)
            q.noteNonSol8952(original.mint,"USDC",1.0,60000L)
            H.gradeStateForTest9465(decoded(original),100000L)
            assertEquals(0,H.forwardForTest9465(source).first)
            assertEquals(0,H.forwardForTest9465(H.shippedProducer9465).first)
            assertEquals(1,H.forwardForTest9465(source.copy(source=T.Source9465.PAIRED)).first)
            assertTrue(S.rowsForTest9465().isEmpty())
            assertEquals(source,decoded(original).scored9465.single().producer9465)
        } finally { q.resetForTest8952() }
    }

    @Test fun inactiveGenerationStorageIsBoundedWhileCurrentPendingAndOriginalFiresRemain() {
        val current=self("current",30.0);val pending=self("pending",40.0);val firing=self("firing",50.0)
        val currentState=saved("current-mint",listOf(receipt("current-r",source=current.producer9465)))
        val pendingState=saved("pending-mint",listOf(receipt("pending-r",source=pending.producer9465)))
        val firingState=saved("firing-mint",listOf(receipt("firing-r",source=firing.producer9465)))
        H.gradeStateForTest9465(currentState,100000L);H.gradeStateForTest9465(pendingState,100000L);H.gradeStateForTest9465(firingState,100000L)
        S.installForTest9465(current)
        val release=H.retainPendingForTest9465(pendingState)
        H.pickForTest9230("firing-mint",H.Pick9230(100000L,.001,20.0,0,35.0,receipt9465=firingState.scored9465.single()))
        repeat(H.MAX_INACTIVE_MODELS_9465+12) { i ->
            val producer=self("inactive-$i",30.0).producer9465
            H.gradeStateForTest9465(saved("inactive-mint-$i",listOf(receipt("inactive-$i",source=producer))),100001L+i)
        }
        val kept=H.modelGenerationsForTest9465()
        assertEquals(H.MAX_INACTIVE_MODELS_9465+3,kept.size)
        assertTrue(kept.containsAll(listOf("current","pending","firing")))
        val muchLater=100000L+H.INACTIVE_MODEL_AGE_MS_9465+1000L
        H.pruneModelRecords9465(muchLater)
        assertEquals(setOf("current","pending"),H.modelGenerationsForTest9465())
        release();H.pruneModelRecords9465(muchLater)
        assertEquals(setOf("current"),H.modelGenerationsForTest9465())
        S.installForTest9465(null);H.pruneModelRecords9465(muchLater)
        assertTrue(H.modelGenerationsForTest9465().isEmpty())
    }

    @Test fun legacyLifetimeCountIsNotInventedAsTheTargetBandDenominator() {
        val legacy=org.json.JSONArray().put(847).put(100.0).put(1000.0).put(100.0).put(2).put(1).put(0)
        val r=H.Rec9230();H.decodeRecord9465(r,legacy)
        assertEquals(847,r.n);assertEquals(1,r.win25to200);assertEquals(0,r.targetObserved9465)
        for (value in listOf(-15.0,10.0,50.0,10000.0)) r.add(value,value/100.0)
        assertEquals(851,r.n);assertEquals(2,r.win25to200);assertEquals(1,r.win200plus)
        assertEquals(4,r.targetObserved9465);assertEquals(1,r.targetWon25to2009465);assertEquals(1,r.targetWon200plus9465)
        val restored=H.Rec9230();H.decodeRecord9465(restored,H.encodeRecord9465(r))
        assertEquals(847,restored.n-restored.targetObserved9465)
        assertEquals(10145.0,restored.sum,0.0) // raw 100x+ label survives; no target-count or reporting cap
        assertEquals(1,restored.targetWon200plus9465)
    }

    @Test fun pickArrivingDuringAnEarlierSnapshotIsVisibleOnlyOnTheNextClockAndNeverRenews() {
        val p=H.Pick9230(100001L,.001,20.0,0,35.0)
        H.pickForTest9230("mint",p)
        assertNull(H.activePickKey9311("mint",100000L))
        val key=requireNotNull(H.activePickKey9311("mint",100002L))
        assertEquals(29999L,H.remainingPickMs9311("mint",key,100002L))
        assertEquals(0L,H.remainingPickMs9311("mint",key,130002L))
        assertEquals(100001L,p.atMs)
    }

    @Test fun scoringKeepsActualSelfScoreAndShippedComparisonWithExistingThresholdOrder() {
        H.installForTest9230(H.parseModel9230("{\"names\":[],\"base\":20,\"cut\":10,\"trees\":[]}"))
        val self=self("producer-A",30.0);S.installForTest9465(self)
        val state=T.Saved("mint",1000L,false,0,false,0,false,11001L,0L,listOf(bars().first()),emptyList(),cutIdx9465=1,
            cuts9465=listOf(DoubleArray(8){it.toDouble()},null,null,null,null,null,null),dev9465=doubleArrayOf(4.0,2.0,1.0))
        val scored=H.scoreStateForTest9465(state,12000L)
        assertEquals(11,scored.scored9465.size);assertEquals(listOf(0),scored.scored9465.filter {it.pick}.map {it.thrIdx})
        assertEquals(self.producer9465,scored.scored9465.first().producer9465)
        assertEquals(20.0,scored.scored9465.first().score,0.0);assertEquals(50.0,scored.scored9465.first().actualScore9465!!,0.0)
        assertEquals(11000L,scored.scored9465.first().decisionMs9465);assertEquals(1000L,scored.scored9465.first().lagMs9461)
    }

    @Test fun selfPickPublishesSelectingScoreAndLegacyTapeRestoresTheSameScore() {
        H.installForTest9230(H.parseModel9230("""{"names":[],"base":-12,"cut":10,"trees":[]}"""))
        S.installForTest9465(self("producer-score-identity", 30.0))
        val state = T.Saved("full-mint", 1000L, false, 0, false, 0, false, 11001L, 0L,
            listOf(bars().first()), emptyList())
        val scored = H.scoreStateForTest9465(state, 12000L)
        val selected = scored.scored9465.single { it.pick }
        val pick = requireNotNull(scored.pick9465)
        assertEquals(-12.0, selected.score, 0.0) // shipped comparator did not select
        assertEquals(50.0, selected.actualScore9465!!, 0.0)
        assertEquals(50.0, pick.score, 0.0)
        val legacy = T.Saved(scored.mint, scored.bornMs, scored.paired, scored.crossed, scored.picked, scored.copyBits,
            scored.graded15m, scored.lastSeen, scored.openBucket, scored.bars, scored.scored, scored.scored9465,
            scored.cutIdx9465, scored.cuts9465, scored.dev9465, scored.open9465, pick.copy(score = selected.score))
        val restored = requireNotNull(H.roundTripStateForTest9465(decoded(legacy)).pick9465)
        assertEquals(50.0, restored.score, 0.0)
        assertEquals(pick.copy(score = 50.0), restored) // no time, identity, or mark refresh
    }

    @Test fun futureScoreUsesSameLosslessClosedBarsCutsAndDevAfterRestore() {
        H.installForTest9230(H.parseModel9230("{\"names\":[],\"base\":20,\"cut\":10,\"trees\":[]}"))
        val base=saved(score=emptyList(),b=bars().take(3))
        fun ready(s:T.Saved)=T.Saved(s.mint,s.bornMs,s.paired,0,false,s.copyBits,s.graded15m,s.lastSeen,s.openBucket,s.bars,emptyList(),
            cutIdx9465=s.cutIdx9465,cuts9465=s.cuts9465,dev9465=s.dev9465,open9465=s.open9465)
        val a=H.scoreStateForTest9465(ready(base),32000L);val b=H.scoreStateForTest9465(ready(decoded(base)),32000L)
        assertEquals(a.scored9465.size,b.scored9465.size)
        a.scored9465.zip(b.scored9465).forEach { (x,y) -> bits(x.x9462!!,y.x9462!!);assertEquals(x.pick,y.pick);assertEquals(x.actualScore9465,y.actualScore9465) }
    }

    private fun self(generation:String, mean:Double):S.Self9462 {
        val model=TreeRanker8737.Model(50.0,List(45){doubleArrayOf(0.0)},emptyList(),100,100000L)
        val stat=S.Stat9462(40,mean,1.0,20,10)
        return S.Self9462(model,10.0,stat,stat,stat,100,100000L,true,generation9465=generation)
    }
}
