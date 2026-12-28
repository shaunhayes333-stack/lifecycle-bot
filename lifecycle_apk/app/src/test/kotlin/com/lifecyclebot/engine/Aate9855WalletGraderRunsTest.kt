package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchReplay8744
import com.lifecyclebot.engine.truth.SmartMoney8756
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9855 (R600) — the wallet grader runs on its own schedule, and bump bots' follows stay out of a wallet's record. */
class Aate9855WalletGraderRunsTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    private fun path(rows: List<Triple<Int, Boolean, Double>>): LaunchReplay8744.Path8748 {
        val n = rows.size
        return LaunchReplay8744.Path8748(LongArray(n) { it * 1_000L + 5_000L }, DoubleArray(n) { 1e-6 }, BooleanArray(n) { rows[it].second },
            BooleanArray(n) { true }, 0, DoubleArray(n) { rows[it].third }, IntArray(n) { rows[it].first }, 1L)
    }

    @Test fun aWalletThatChurnsWithoutHoldingIsABumpBot() {
        // wallet 1: ten 1-SOL trades, buy/sell in turn, ends +0.1 SOL net -> gross 10.1 / net 0.1 = 101 > 50
        val bump = (0 until 10).map { Triple(1, it % 2 == 0, if (it == 0) 1.1 else 1.0) }
        // wallet 2: one buy, held; wallet 3: buys and sells out once (2 trades, under the trade floor)
        val x = path(bump + listOf(Triple(2, true, 0.5), Triple(3, true, 0.4), Triple(3, false, 0.4)))
        assertEquals(setOf(1), SmartMoney8756.bumpWallets9855(x))
    }

    @Test fun aTraderWhoAddsAndTrimsIsNotABumpBot() {
        // six trades, net +3 SOL of 9 traded: ratio 3
        val x = path(listOf(Triple(4, true, 2.0), Triple(4, true, 2.0), Triple(4, false, 1.0), Triple(4, true, 1.0), Triple(4, false, 0.5), Triple(4, false, 0.5)))
        assertTrue(SmartMoney8756.bumpWallets9855(x).isEmpty())
    }

    @Test fun theGraderIsALiveLearnerAndBumpBotsAreLeftOutOfEveryRecord() {
        val eb = src("engine/EngineBudget9133.kt")
        assertTrue(eb.contains("setOf(\"launchAge9073\", \"catchHead9069\", \"pathShelf9575\", \"xsDesk\", \"hlDesk\") + WALLET_GRADER_LEARNERS_9855"))
        assertTrue("declared before the set that reads it", eb.indexOf("internal val WALLET_GRADER_LEARNERS_9855: Set<String> = setOf(\"smartMoney8756\")") in 0 until eb.indexOf("internal val LIVE_LEARNERS_9171"))
        assertTrue(src("engine/truth/SmartMoney8756.kt").contains("val bump = bumpWallets9855(x); if (bump.isEmpty()) f else f.filterKeys { it !in bump }"))
        assertTrue(src("engine/truth/WalletLedger8860.kt").contains("if (w in bump9855) continue"))
    }
}
