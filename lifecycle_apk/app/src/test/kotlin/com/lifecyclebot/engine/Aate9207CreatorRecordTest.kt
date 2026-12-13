package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CreatorRecord9207
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * V5.0.9207 — 30 Nov - 2 Dec, pump.fun decisions whose label saw the coin: no recorded field separated the coins that ran
 * (+25 % before -15 %) from the ones that stopped out, and the deployer input of the unified score was 0 on all 13,951
 * rows (it learns only from the bot's own closed trades). The deployer's own record and the curve's progress are now
 * written on every research row — recorded only — so they can be graded the same way.
 */
class Aate9207CreatorRecordTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private val dev = "7GCihgDB8fe6KNjn2MYtkzZcRjQy3t9GHdC8uHYmW2hr"
    private val other = "9xQeWvG816bUx9EPjHmaT23yvVM2ZWbrrpZb9PusVFqq"
    private fun mint(i: Int) = "Mint${i}xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxpump"

    @Before fun setUp() = CreatorRecord9207.resetForTest9207()
    @After fun tearDown() = CreatorRecord9207.resetForTest9207()

    @Test fun aCoinCarriesItsDeployersRecordAsItStoodWhenTheCoinWasFirstSeen() {
        val c = CreatorRecord9207
        assertNull("a coin whose deployer is not known has no record, never a zero", c.at9207(mint(1)))
        c.noteCoin9207(dev, mint(1), 1_000_000L)
        assertEquals(CreatorRecord9207.At9207(0, 0, Double.NaN), c.at9207(mint(1)))
        c.noteCoin9207(dev, mint(1), 1_500_000L)   // heard again from another feed: one coin counts once
        c.noteGraduated9207(mint(1))
        c.noteGraduated9207(mint(1))               // read complete again: credited once
        c.noteCoin9207(dev, mint(2), 1_090_000L)
        val second = c.at9207(mint(2))!!
        assertEquals(1, second.priorCoins); assertEquals(1, second.priorGraduated); assertEquals(90.0, second.gapS, 1e-9)
        assertEquals("the first coin's own row does not change when a later coin arrives", 0, c.at9207(mint(1))!!.priorCoins)
        c.noteCoin9207(other, mint(3), 1_100_000L)
        assertEquals("another deployer's record is its own", 0, c.at9207(mint(3))!!.priorCoins)
        c.noteCoin9207("short", mint(4), 1_100_000L)
        assertNull("a value that is not a wallet is not a deployer", c.at9207(mint(4)))
        c.noteGraduated9207(mint(9))               // a coin never linked to a deployer credits nobody
        val line = c.statusLine9207()
        assertTrue(line, line.contains("deployers=2") && line.contains("withTwoOrMoreCoins=1") && line.contains("withAGraduate=1") &&
            line.contains("coinsNoted=3") && line.contains("graduationsCredited=1"))
        assertNotNull(c.forRow9207(mint(2))); assertNull(c.forRow9207(mint(8)))
        assertTrue(c.statusLine9207().contains("rows{deployerKnown=1 unknown=1}"))
    }

    @Test fun aSavedLineIsReadBackOrRefused() {
        val p = CreatorRecord9207.parse9207("$dev\t5\t2\t1700000000000")!!
        assertEquals(dev, p.first); assertEquals(5, p.second.coins); assertEquals(2, p.second.graduated)
        assertNull("more graduates than coins is not a record", CreatorRecord9207.parse9207("$dev\t1\t2\t1"))
        assertNull(CreatorRecord9207.parse9207("$dev\t5\t2"))
        assertNull(CreatorRecord9207.parse9207("short\t5\t2\t1"))
    }

    @Test fun itIsRecordedOnlyAndWiredWhereEveryFeedPasses() {
        assertTrue(src("engine/OperatorRegistry.kt").contains("CreatorRecord9207.noteCoin9207(creatorWallet, mint)"))
        assertTrue(src("network/PumpCurveKeys7269.kt").contains("CreatorRecord9207.noteGraduated9207(m)"))
        val rows = src("engine/truth/ResearchRows8877.kt")
        assertTrue(rows.contains("CreatorRecord9207.forRow9207(mint)?.let { c -> o.put(\"crCoins\", c.priorCoins).put(\"crGrad\", c.priorGraduated); n(\"crGapS\", c.gapS) }"))
        assertTrue(rows.contains("CurveProgress9108.reading9108(mint, atMs)?.let { curve ->"))
        assertTrue(rows.contains("n(\"cvProg\", CurveProgress9108.fraction9108(curve.realTokens))"))
        assertTrue(rows.contains("o.put(\"cvEventMs9470\", curve.atMs).put(\"cvReceivedMs9470\", curve.receivedMs)"))
        assertTrue(src("engine/DiagnosisBrief8438.kt").contains("CreatorRecord9207.statusLine9207()"))
        // nothing that admits, refuses, sizes or scores reads it yet
        val root = File("src/main/kotlin/com/lifecyclebot")
        val readers = root.walkTopDown().filter { it.isFile && it.extension == "kt" && it.readText().contains("CreatorRecord9207.") }.map { it.name }.toSet()
        assertEquals(setOf("OperatorRegistry.kt", "PumpCurveKeys7269.kt", "ResearchRows8877.kt", "DiagnosisBrief8438.kt"), readers)
        assertFalse(src("engine/truth/CreatorRecord9207.kt").contains("CandidateAdmission8136"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 313. The deployer and the curve are on the row (9207)"))
    }
}
