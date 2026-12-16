package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HunterSelf9462 as S
import com.lifecyclebot.engine.truth.HunterTape9384 as T
import com.lifecyclebot.engine.truth.RunnerHunter9230 as H
import org.junit.Assert.*
import org.junit.Test
import java.io.*

/** Actual SELF row codec, split, first-pick evaluator and unchanged 80-tree training owner. */
class Aate9465HunterValidationTest {
    private val day=86400000L
    private val start=1800000000000L/day*day-10L*3600000L
    private fun row(mint:String, d:Int, coin:Int, threshold:Int=0, value:Float=if(coin%3==0)45f else -12f,
                    timely:Boolean=true, available:Long?=null, receipt:String="$mint:$threshold"):S.Row9462 {
        val birth=start+d*day+coin*1000L
        val x=DoubleArray(45){0.0};x[0]=threshold.toDouble();x[1]=if(coin%3==0).9 else .1
        val o=S.Observation9465(mint,birth+10000L,birth+11000L,available ?: birth+3600000L,threshold,receipt,
            S.FEATURE_RECIPE_9465,S.TARGET_RECIPE_9465,"source-A","PUMP_SOL",timely,x,if(coin%3==0)2.0 else .1,value.toDouble())
        return S.Row9462(FloatArray(45){x[it].toFloat()},value,birth,o)
    }
    private fun cohort()=(0..2).flatMap { d -> (0 until 300).flatMap { i -> (0..2).map { t -> row("day$d-mint$i",d,i,t) } } }
    private fun now()=start+4*day

    private fun withRunner(data: List<S.Row9462>, ordinaryWin: Float = 45f): List<S.Row9462> = data.map { r ->
        val o = requireNotNull(r.observation9465)
        if (r.y <= 0f) r else {
            val value = if (o.mint.endsWith("-mint0")) 250f else ordinaryWin
            S.Row9462(r.x, value, r.bornMs, o.copy(lineNet9470 = value.toDouble()))
        }
    }

    @Test fun neitherAnOrdinaryOnlyFitNorATailWithTinyOrdinaryWinsCanReplaceShipped() {
        val ordinaryOnly = requireNotNull(S.fitCausal9465(cohort(), now()) { false })
        assertTrue(ordinaryOnly.picks.won25 > 0)
        assertEquals(0, ordinaryOnly.picks.won200)
        assertFalse(ordinaryOnly.serving)

        val tinyOrdinary = requireNotNull(S.fitCausal9465(withRunner(cohort(), 10f), now()) { false })
        assertTrue(tinyOrdinary.picks.won200 > 0)
        assertEquals(10.0, tinyOrdinary.picks.ordinaryWinMean, 0.0)
        assertFalse(tinyOrdinary.serving)
    }

    @Test fun allPositiveOrdinaryExitsCountAndExactly200IsNotARunner() {
        val stats = S.stat9462(listOf(-10.0, 5.0, 15.0, 200.0, 201.0))
        assertEquals(220.0 / 3, stats.ordinaryWinMean, 1e-9)
        assertEquals(1, stats.won25)
        assertEquals(1, stats.won200)
        assertTrue(S.stat9462(listOf(-10.0, 250.0)).ordinaryWinMean.isNaN())
    }

    @Test fun fullMintDayValidationHasNoFutureLabelsAndCountsOnlyTheFirstTimelyPick() {
        val fit=requireNotNull(S.fitCausal9465(withRunner(cohort()),now()){false});val v=requireNotNull(fit.validation9465)
        assertEquals(600,v.trainMints);assertEquals(300,v.testMints)
        assertTrue(v.lastTrainLabelMs<v.firstTestDecisionMs)
        assertTrue(v.trainDays.intersect(v.testDays.toSet()).isEmpty())
        assertEquals(900,v.testRows);assertTrue(v.selected in 40..300)
        assertEquals(v.selected,fit.picks.n);assertEquals(0,v.unknownSelected);assertTrue(fit.serving)
    }

    @Test fun labelsUnavailableAtTheFirstHeldOutDecisionCannotTrainTheModel() {
        val data=cohort().toMutableList();val index=data.indexOfFirst {it.observation9465!!.mint=="day0-mint0"}
        val r=data[index];data[index]=S.Row9462(r.x,r.y,r.bornMs,r.observation9465!!.copy(labelAvailableMs=start+3*day))
        val fit=requireNotNull(S.fitCausal9465(data,now()){false});val v=requireNotNull(fit.validation9465)
        assertEquals(1799,v.trainRows);assertTrue(v.lastTrainLabelMs<v.firstTestDecisionMs)
    }

    @Test fun unknownFirstSelectionCannotBeReplacedByALaterKnownWinner() {
        val first=row("coin",2,0,0,Float.NaN,receipt="first")
        val later=row("coin",2,0,2,200f,receipt="later")
        val other=row("other",2,1,0,-12f)
        val picked=S.firstPicks9465(listOf(later,other,first)){true}
        assertEquals(2,picked.size);assertEquals("first",picked.first().observation9465!!.receipt);assertTrue(picked.first().y.isNaN())
        val data=cohort().toMutableList();val r=data.first { val o=requireNotNull(it.observation9465); o.mint=="day2-mint0" && o.threshold==0 }
        data[data.indexOf(r)]=S.Row9462(r.x,Float.NaN,r.bornMs,r.observation9465)
        val fit=requireNotNull(S.fitCausal9465(data,now()){false})
        assertEquals(1,fit.validation9465!!.unknownSelected);assertFalse("incomplete comparison does not replace the designed shipped flow",fit.serving)
    }

    @Test fun equalDecisionTimeUsesExistingAscendingThresholdOrderAndLateMomentDoesNotConsumeIt() {
        val one=row("same",2,0,1,100f,receipt="level1")
        val zero=row("same",2,0,0,Float.NaN,receipt="first")
        assertEquals("first",S.firstPicks9465(listOf(one,zero)){true}.single().observation9465!!.receipt)
        val late=S.Row9462(zero.x,zero.y,zero.bornMs,zero.observation9465!!.copy(timely=false))
        assertEquals("level1",S.firstPicks9465(listOf(one,late)){true}.single().observation9465!!.receipt)
    }

    @Test fun receiptClockOwnsFirstSelectionWhenChainTimesAndInputOrderDiffer() {
        val oldBar=row("same",2,0,0,Float.NaN,receipt="older-chain-later-receipt")
        val oldObservation=requireNotNull(oldBar.observation9465)
        val receivedLater=S.Row9462(oldBar.x,oldBar.y,oldBar.bornMs,
            oldObservation.copy(observedMs=oldObservation.decisionMs+14000L))
        val newBar=row("same",2,0,1,40f,receipt="newer-chain-earlier-receipt")
        val newObservation=requireNotNull(newBar.observation9465)
        val receivedFirst=S.Row9462(newBar.x,newBar.y,newBar.bornMs,
            newObservation.copy(decisionMs=newObservation.decisionMs+10000L,observedMs=newObservation.observedMs+10000L))
        for (data in listOf(listOf(receivedLater,receivedFirst),listOf(receivedFirst,receivedLater))) {
            assertEquals("newer-chain-earlier-receipt",S.firstPicks9465(data){true}.single().observation9465!!.receipt)
        }
        // Equal receipt clocks use the owner's closed-bar order, then its ascending threshold loop.
        val equalReceipt=S.Row9462(receivedLater.x,receivedLater.y,receivedLater.bornMs,
            requireNotNull(receivedLater.observation9465).copy(observedMs=newObservation.observedMs+10000L))
        assertEquals("older-chain-later-receipt",S.firstPicks9465(listOf(receivedFirst,equalReceipt)){true}.single().observation9465!!.receipt)
    }

    @Test fun identicalStringHashesAndDelimiterCharactersDoNotMergeMintOrReceiptIdentity() {
        assertEquals("Aa".hashCode(),"BB".hashCode())
        val a=row("Aa",2,0,receipt="same|receipt");val b=row("BB",2,0,receipt="same|receipt")
        assertEquals(2,S.firstPicks9465(listOf(a,b)){true}.size)
        val bytes=ByteArrayOutputStream();S.writeRows9465(DataOutputStream(bytes),listOf(a,b))
        val read=requireNotNull(S.readRows9465(DataInputStream(ByteArrayInputStream(bytes.toByteArray()))))
        assertEquals(listOf("Aa","BB"),read.map {it.observation9465!!.mint})
    }

    @Test fun rowCodecPreservesExactFeaturesUnknownOutcomeClocksAndMalformedUtf16() {
        val original=row("full|mint:\uD800",2,0,value=Float.NaN)
        val o=original.observation9465!!;o.exactX[4]=Double.fromBits(0x7ff8000000000011L);o.exactX[5]=.12345678901234567
        val out=ByteArrayOutputStream();S.writeRows9465(DataOutputStream(out),listOf(original))
        val restored=requireNotNull(S.readRows9465(DataInputStream(ByteArrayInputStream(out.toByteArray())))).single()
        assertTrue(restored.y.isNaN());val actual=requireNotNull(restored.observation9465)
        assertTrue(actual.lineNet9470.isNaN());assertEquals(o.mint,actual.mint);assertEquals(o.receipt,actual.receipt);assertEquals(o.labelAvailableMs,actual.labelAvailableMs)
        assertArrayEquals(o.exactX.map {it.toRawBits()}.toLongArray(),actual.exactX.map {it.toRawBits()}.toLongArray())
        assertNull(S.readRows9465(DataInputStream(ByteArrayInputStream(out.toByteArray().copyOf(out.size()-2)))))
        assertNull(S.readRows9465(DataInputStream(ByteArrayInputStream(out.toByteArray()+byteArrayOf(1)))))
    }

    @Test fun legacyRowsStayReadableButCannotInventACausalValidationReceipt() {
        val out=ByteArrayOutputStream();val o=DataOutputStream(out)
        o.writeInt(0x48533932);o.writeInt(45);o.writeInt(1);o.writeLong(start);o.writeFloat(40f);repeat(45){o.writeFloat(it.toFloat())}
        val old=requireNotNull(S.readRows9465(DataInputStream(ByteArrayInputStream(out.toByteArray())))).single()
        assertNull(old.observation9465);assertEquals(40f,old.y,0f)
        assertNull(S.fitCausal9465(List(1000){old},now()){false})
    }

    @Test fun actualRowIntakeIsIdempotentAcrossRepeatedCheckpointGradesAndFullMintCollisions() {
        S.resetForTest9462()
        try {
            fun add(mint:String)=S.addObservation9465(mint,start,T.Scored9465(0,0,20.0,true,1000L,DoubleArray(45),H.shippedProducer9465,
                start+10000L,start+11000L,20.0,10.0,"same",true,false),40.0,2.0,start+3600000L)
            add("Aa");add("Aa");add("BB")
            assertEquals(2,S.rowsForTest9465().size)
        } finally {S.resetForTest9462()}
    }

    @Test fun incompatibleRecipeAndPairedObservationsCannotBorrowUnpairedSelfAuthority() {
        val rows=cohort().map {r->S.Row9462(r.x,r.y,r.bornMs,r.observation9465!!.copy(marketFamily="PUMP_PAIRED_USDC"))}
        assertNull(S.fitCausal9465(rows,now()){false})
        val wrong=cohort().map {r->S.Row9462(r.x,r.y,r.bornMs,r.observation9465!!.copy(featureRecipe="same-width-different-recipe"))}
        assertNull(S.fitCausal9465(wrong,now()){false})
    }
    @Test fun impossibleClockOrderFutureLabelsAndInfiniteFeaturesCannotBecomeServingEvidence() {
        val data=cohort()
        fun changed(change:(S.Observation9465)->S.Observation9465)=data.map {r->S.Row9462(r.x,r.y,r.bornMs,change(r.observation9465!!))}
        assertNull(S.fitCausal9465(changed {it.copy(observedMs=it.decisionMs-1)},now()){false})
        assertNull(S.fitCausal9465(changed {it.copy(labelAvailableMs=it.decisionMs-1)},now()){false})
        assertNull(S.fitCausal9465(changed {it.copy(labelAvailableMs=now()+1)},now()){false})
        assertNull(S.fitCausal9465(changed {o->o.copy(exactX=o.exactX.copyOf().also {it[4]=Double.POSITIVE_INFINITY})},now()){false})
        val missing=data.map {r->val o=requireNotNull(r.observation9465);S.Row9462(r.x.copyOf().also {it[4]=Float.NaN},r.y,r.bornMs,
            o.copy(exactX=o.exactX.copyOf().also {it[4]=Double.NaN}))}
        assertNotNull("NaN is the trained missing-value branch, not fabricated zero or a trade veto",S.fitCausal9465(missing,now()){false})
    }

    @Test fun tightHeapKeepsAllLegacyRowsAndNeverStartsTheFit() {
        S.resetForTest9462()
        try {
            repeat(S.MIN_ROWS_9462) { i ->
                S.addRow9462(DoubleArray(45), -10.0, start + i * 1000L, availableMiB9481 = 79L)
            }
            assertEquals(Triple(0L, S.MIN_ROWS_9462.toLong(), false), S.trainingStateForTest9465())
            assertEquals(S.MIN_ROWS_9462, S.rowsForTest9465().size)
            assertNull(S.serving9462())
        } finally { S.resetForTest9462() }
    }

    @Test fun aNullCausalFitStillWaitsForTheExistingNewRowCadence() {
        S.resetForTest9462()
        try {
            fun add(i:Int) = S.addRow9462(DoubleArray(45),-10.0,start+i*1000L, availableMiB9481 = 80L)
            fun awaitAttempts(n:Long) {
                val deadline=System.nanoTime()+5_000_000_000L
                while (System.nanoTime()<deadline) {
                    val state=S.trainingStateForTest9465()
                    if (state.first>=n && !state.third) return
                    Thread.sleep(5L)
                }
                fail("causal fit did not complete: ${S.trainingStateForTest9465()}")
            }
            repeat(S.MIN_ROWS_9462){add(it)};awaitAttempts(1)
            assertNull(S.serving9462())
            repeat(S.RETRAIN_NEW_ROWS_9462-1){add(1000+it)}
            assertEquals(1L,S.trainingStateForTest9465().first)
            assertEquals(249L,S.trainingStateForTest9465().second)
            add(2000);awaitAttempts(2)
            assertNull(S.serving9462())
        } finally {S.resetForTest9462()}
    }


    @Test fun futureFirstLabelCannotExposeALaterWinner() {
        val data=cohort().toMutableList()
        data[1800]=row("day2-mint0",2,0,0,available=now()+1L)
        val fit=requireNotNull(S.fitCausal9465(data,now()){false})
        assertEquals(1,fit.validation9465!!.unknownBaseline)
        assertEquals(1,fit.validation9465!!.unknownSelected)
        assertFalse(fit.serving)
    }
}
