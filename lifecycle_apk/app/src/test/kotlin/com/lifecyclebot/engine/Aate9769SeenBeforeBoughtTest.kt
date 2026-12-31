package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.BuyTradeReads9760
import com.lifecyclebot.engine.truth.BuyTradeReads9760.Turn
import com.lifecyclebot.engine.truth.ChartDirection9607
import com.lifecyclebot.engine.truth.EvidenceWait8948
import com.lifecyclebot.engine.truth.TradeTape8100
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File

/** V5.0.9769 — the coin about to be bought is the one whose trades are read; a launch nobody saw trade is seen before it is signed. */
class Aate9769SeenBeforeBoughtTest {
    private val cd = ChartDirection9607
    private val t0 = 1_798_389_500_000L
    private val asked = mutableListOf<String>()
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Before fun before() { EvidenceWait8948.resetForTest8948(); asked.clear(); cd.askBuying9769 = { asked += it; true } }
    @After fun after() { EvidenceWait8948.resetForTest8948(); cd.askBuying9769 = null }

    @Test fun aCoinAtItsBuyFindsATurnWhenTheOthersAreSpent() {
        val b = BuyTradeReads9760(perMin = 2, workers = 1, buyingPerMin = 1)
        assertEquals(Turn.START, b.ask("looked-at-1", t0)); b.finish("looked-at-1", t0 + 10L, 3)
        assertEquals(Turn.START, b.ask("looked-at-2", t0 + 20L)); b.finish("looked-at-2", t0 + 30L, 3)
        assertEquals("the ordinary turns are spent", Turn.FULL, b.ask("DgwgCo", t0 + 40L))
        assertEquals("the buy's own turn is not", Turn.START, b.ask("DgwgCo", t0 + 40L, buying = true))
        b.finish("DgwgCo", t0 + 50L, 7)
        assertEquals("and it is bounded", Turn.FULL, b.ask("4cvzoT", t0 + 60L, buying = true))
        assertEquals(Turn.START, b.ask("4cvzoT", t0 + 60_100L, buying = true))
    }

    @Test fun theOrdinaryReadsKeepEveryTurnTheyHad() {
        val b = BuyTradeReads9760(perMin = 2, workers = 1, buyingPerMin = 2)
        assertEquals(Turn.START, b.ask("a", t0))
        assertEquals("the one worker is busy; the buy has its own", Turn.START, b.ask("buy", t0 + 1L, buying = true))
        b.finish("a", t0 + 2L, 1); b.finish("buy", t0 + 3L, 1)
        assertEquals("the buy took none of the ordinary two", Turn.START, b.ask("c", t0 + 4L)); b.finish("c", t0 + 5L, 1)
        assertEquals(Turn.FULL, b.ask("d", t0 + 6L))
        b.ask("late", t0 + 7L, buying = true); b.release("late")
        assertEquals("a turn never sent comes back", Turn.START, b.ask("late2", t0 + 8L, buying = true))
    }

    @Test fun theWaitEndsWhenItsTradesArriveAndNeverPassesItsLimit() {
        var clock = 0L; val pause: (Long) -> Unit = { clock += it }
        assertTrue(cd.awaitSeen9769(true, cd.SEE_LAUNCH_MS_9769, { clock }, pause) { clock >= 700L }); assertEquals(700L, clock)
        clock = 0L
        assertFalse(cd.awaitSeen9769(true, cd.SEE_LAUNCH_MS_9769, { clock }, pause) { false }); assertEquals(2_000L, clock)
        clock = 0L
        assertFalse("nobody is reading it: no wait at all", cd.awaitSeen9769(false, 2_000L, { clock }, pause) { false }); assertEquals(0L, clock)
        assertTrue("inside the owner's ten seconds", cd.SEE_LAUNCH_MS_9769 <= 2_000L)
    }

    @Test fun anOlderOrUnknownCoinWaitsForNothing() {
        assertFalse(cd.seeLaunch9769(TokenState(mint = "rushTurRLznnhH2JrdopmDJUgB9i9QabE5sPRu4d8Tr", symbol = "RUSH"), t0))
        assertTrue(asked.isEmpty())
    }

    @Test fun aFullPageIsNotTheCoinsWholeStory() {
        assertFalse("its first trades were already on file", cd.notePartHistory9769("m", wasUnseen = false, rows = 100, pageLimit = 100, nowMs = t0))
        assertFalse("a short page holds them all", cd.notePartHistory9769("m", wasUnseen = true, rows = 41, pageLimit = 100, nowMs = t0))
        assertTrue(cd.notePartHistory9769("m", wasUnseen = true, rows = 100, pageLimit = 100, nowMs = t0))
    }

    @Test fun aQualifiedCoinShortOfItsTradesAsksForThem() {
        val ts = TokenState(mint = "pocket-mint", symbol = "P")
        EvidenceWait8948.note8948(ts, "LANE_POCKET", "DEFER_DATA", "DATA_INCOMPLETE_DEFER_8136", listOf("PRICE_STALE"), t0)
        assertTrue("another missing proof does not spend a read", asked.isEmpty())
        EvidenceWait8948.note8948(ts, "LANE_POCKET", "DEFER_DATA", "DATA_INCOMPLETE_DEFER_8136", listOf("ENTRY_WAIT_FLOW_UNOBSERVED"), t0 + 21_000L)
        assertEquals(listOf("pocket-mint"), asked)
        assertTrue(EvidenceWait8948.statusLine8948(t0 + 21_000L).contains("flowTradesAsked9769=1"))
    }

    @Test fun tradesReadBackAnswerTheFlowTheCoinWaitedOn() {
        val q = TradeTape8100.TapeBuf9652(16, 200)
        for (i in 0 until 4) { val at = t0 - 40_000L + i * 9_000L; q.insertOrdered(at, 1e-7 * (1 + i * 0.01), 0.5, i != 2, false, 0, 0, t0 - 100L, 0.0, false, false) }
        val f = TradeTape8100.entryFlowOf8506(q, t0, 0L)!!
        assertEquals(3, f.buys); assertEquals(1, f.sells); assertTrue(f.active && f.move > 0.0)
    }

    @Test fun theReadComesBeforeEveryOtherLastCheckAndTheRemovedGateStaysRemoved() {
        val plan = src("engine/truth/TradePlan7739.kt").substringAfter("fun preBroadcastStageRefusal8850(")
        assertTrue(plan.indexOf("ChartDirection9607.seeLaunch9769(ts, nowMs)") in 1 until plan.indexOf("EntryZone9627.beforeSigning(ts, nowMs)"))
        val door = src("engine/truth/ChartDirection9607.kt").substringAfter("internal fun demandBeforeSigning(").substringBefore("\n    }\n")
        // V5.0.9952 (R954) — the launch probation and the one live rule (a fall, nobody buying, thin at its own high) refuse at the send
        assertTrue(door.contains("ownBuyers9826(w, ts.mint, nowMs)"))
        assertTrue("the launch probation and the live chart rule", door.trimEnd().endsWith("return early ?: executionWait9884(wait, share, seen9884, reclaim9891, bought9952, hold10001).also { noteAtTop9805(it) }"))
        assertTrue(src("engine/DataOrchestrator.kt").contains("ChartDirection9607.askBuying9769 = { mint ->"))
        assertTrue(src("engine/truth/HeliusSwapCandles7819.kt").contains("reserveStage9727(HeliusCreditEconomy7881.Consumer.SWAP_CANDLES, 100.0, nowMs)"))
    }
}

/** V5.0.9769 — asking "does a proven combination fit this coin" from the proven side gives the answer the 300 built keys gave. */
class Aate9769ProvenFitTest {
    private val m = com.lifecyclebot.engine.truth.SpecialistMiner7972
    @Test fun everyKeyAnswersAsTheBuiltListDid() {
        val r = java.util.Random(9769L)
        val names = listOf("mc", "age", "bp", "st", "hv", "dev", "bpm", "c5", "grad", "mh", "src", "liq", "hr", "vol")
        val markets = listOf(null, "mkt=SOL_CURVE", "mkt=USDC", "mkt=NA", "mkt=", "mkt=X_UNKNOWN")
        fun facts() = (names.filter { r.nextInt(4) > 0 }.map { "$it=${"ABC"[r.nextInt(3)]}" } +
            listOfNotNull(markets[r.nextInt(6)]) + (if (r.nextInt(12) == 0) listOf("mkt=USDC") else emptyList())).shuffled(r)
        val lanes = listOf("MOONSHOT", "EXPRESS", "MANIPULATED")
        var held = 0; var not = 0
        repeat(120) {
            val f = facts(); val lane = lanes[r.nextInt(3)]; val built = m.combosForTest8419(lane, f).toSet()
            val keys = built.shuffled(r).take(12) + m.combosForTest8419(lanes[r.nextInt(3)], facts()).shuffled(r).take(25)
            for (k in keys) {
                val fits = m.fits9769(k.split('|'), lane, f)
                assertEquals("$k in $lane of $f", k in built, fits); if (fits) held++ else not++
            }
        }
        assertTrue("both answers were seen: $held $not", held > 200 && not > 200)
    }
    @Test fun aWrongKeyNeverFits() {
        val f = listOf("mc=A", "age=B", "src=C", "bp=A")
        assertFalse("out of order", m.fits9769("EXPRESS|mc=A|age=B".split('|'), "EXPRESS", f))
        assertFalse("a triple with a fact outside CORE", m.fits9769("EXPRESS|age=B|mc=A|src=C".split('|'), "EXPRESS", f))
        assertTrue(m.fits9769("EXPRESS|age=B|mc=A".split('|'), "EXPRESS", f)); assertFalse(m.fits9769("EXPRESS|age=B|mc=A".split('|'), "MOONSHOT", f))
    }
}
