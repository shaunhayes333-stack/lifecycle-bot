package com.lifecyclebot.engine
import java.util.concurrent.*
import org.junit.Assert.*
import org.junit.Test
class DelayedPublicationTest {
    private val later = SafetyReport(tier=SafetyTier.HARD_BLOCK,checkedAt=10880, evaluatedPool8522="curve",
        evaluatedForPaper8522=false,hardBlockReasons=listOf("concentration"))
    private val older = later.copy(tier=SafetyTier.SAFE, checkedAt=10600,hardBlockReasons=emptyList())
    @Test fun hardBlockSurvivesLateCompletionAndWakes() {
        val cache = ConcurrentHashMap<String,SafetyReport>()
        val key="example"
        val first=TokenSafetyChecker.PendingSafety9755()
        val release=CountDownLatch(1)
        val pool=Executors.newSingleThreadExecutor()
        try {
            val delayed = pool.submit<SafetyReport> {
                check(release.await(3, TimeUnit.SECONDS))
                val selected=TokenSafetyChecker.publishSafety(cache,key,older,11000)
                first.publish(selected)
                selected
            }
            assertSame(later,TokenSafetyChecker.publishSafety(cache,key,later,10900))
            release.countDown()
            val selected=delayed.get(3,TimeUnit.SECONDS)
            assertSame(later,cache[key])
            assertSame(later,selected)
            assertSame(later,first.await(0))
        } finally {release.countDown();pool.shutdownNow()}
    }
    @Test fun equalClockConflictAndUnrelatedEvidence() {
        fun choose(current:SafetyReport,incoming:SafetyReport=older,t:Long=11000L) =
            TokenSafetyChecker.publishSafety(ConcurrentHashMap(mapOf("a" to current)), "a", incoming, t)
        val tie=later.copy(checkedAt=older.checkedAt)
        assertSame(tie,choose(tie))
        assertSame(older,choose(later.copy(evaluatedPool8522="other")))
        assertSame(older,choose(later.copy(evaluatedForPaper8522=true)))
        assertSame(older,choose(later,t=150000))
        assertSame(older,choose(later,t=10700))
        val newer=older.copy(checkedAt=10999)
        assertSame(newer,choose(later,newer))
        assertSame(later,choose(newer,later))
        assertSame(older,choose(later.copy(topHolderPct=41.0,topHolderObservedAtMs8522=0L)))
    }
}
