package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalTokenBirthTime7440
import com.lifecyclebot.engine.truth.LaunchFacts8840
import com.lifecyclebot.engine.truth.PerCoinTruth9256
import com.lifecyclebot.engine.truth.StoredBirth8418
import com.lifecyclebot.engine.truth.TokenBirthHydrator7441
import com.lifecyclebot.engine.truth.TruePathLabel9264
import com.lifecyclebot.engine.truth.VaultFollow9076
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9515 — a create the phone heard is a coin's birth with no paid read (also after a restart), a coin printing now is
 * walked on its own lane ahead of the restart re-checks, a coin decided again is followed at the fast cadence from its latest
 * decision, and a row with no path says why (cause and venue); a quiet curve enters at its standing price, labelled.
 */
class Aate9515BirthTruthTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private val hold = VaultFollow9076.HOLD_MS_9076

    @Test fun aHeardCreateWithItsSignatureIsAProgramCreateBirth() {
        val now = System.currentTimeMillis()
        val r = CanonicalTokenBirthTime7440.savedCreateOf9515((now - 40_000L) to "sigAAA", now)
        assertNotNull(r)
        assertEquals(now - 40_000L, r!!.birthMs)
        assertEquals(CanonicalTokenBirthTime7440.Source.PROGRAM_CREATE_TIME_9465, r.source)
        assertNull(CanonicalTokenBirthTime7440.savedCreateOf9515((now - 40_000L) to " ", now))
        assertNull(CanonicalTokenBirthTime7440.savedCreateOf9515(0L to "sigAAA", now))
        assertNull(CanonicalTokenBirthTime7440.savedCreateOf9515(null, now))
    }

    @Test fun theResolverReadsTheCreateLaunchFactsHeard() {
        LaunchFacts8840.resetForTest8840()
        val mint = "Aate9515HeardCreateMintAAAAAAAAAAAAAAAAAAAA"
        val now = System.currentTimeMillis()
        val chainSec = now / 1000L - 30L
        assertNull(LaunchFacts8840.heardCreate9515(mint))
        LaunchFacts8840.onCreate8840(mint, "Creator9515WalletAAAAAAAAAAAAAAAAAAAAAAAAAA", "createSig9515", now, chainSecond = chainSec)
        assertEquals(chainSec * 1000L to "createSig9515", LaunchFacts8840.heardCreate9515(mint))
        assertEquals(chainSec * 1000L, CanonicalTokenBirthTime7440.peekBirthMs8418(mint, now))
        val res = CanonicalTokenBirthTime7440.resolve(mint, now)
        assertEquals(chainSec * 1000L, res?.birthMs)
        assertEquals(CanonicalTokenBirthTime7440.Source.PROGRAM_CREATE_TIME_9465, res?.source)
        assertTrue(CanonicalTokenBirthTime7440.statusLine9515().contains("birthFromSavedCreate9515="))
        // a create heard without a chain time is not a birth
        val noTime = "Aate9515HeardCreateMintBBBBBBBBBBBBBBBBBBBB"
        LaunchFacts8840.onCreate8840(noTime, "Creator9515WalletBBBBBBBBBBBBBBBBBBBBBBBBBB", "createSigB", now)
        assertNull(LaunchFacts8840.heardCreate9515(noTime))
        LaunchFacts8840.resetForTest8840()
    }

    @Test fun aStoredFloorWithAHeardCreateIsNotSentToThePaidRecheck() {
        StoredBirth8418.resetForTest8418()
        val asked = ArrayList<String>()
        val stored = System.currentTimeMillis() - 120_000L
        val held = "Aate9515StoredBirthHeldAAAAAAAAAAAAAAAAAAAA"
        assertEquals(StoredBirth8418.Class8418.HISTORY_FLOOR, StoredBirth8418.onLoaded8418(held, stored, 0, heardCreate9515 = { true }) { asked.add(it) })
        assertTrue(asked.isEmpty())
        assertTrue(StoredBirth8418.statusLine8418().contains("requeueSaved9515=1"))
        // without a heard create the 8418 re-check is unchanged
        val notHeld = "Aate9515StoredBirthNotHeldBBBBBBBBBBBBBBBBB"
        StoredBirth8418.onLoaded8418(notHeld, stored, 0, heardCreate9515 = { false }) { asked.add(it) }
        assertEquals(listOf(notHeld), asked)
        assertTrue(StoredBirth8418.statusLine8418().contains("unprovenToFloor=2"))
        StoredBirth8418.resetForTest8418()
    }

    @Test fun aCoinPrintingInTheLastMinuteIsUrgent() {
        val now = 1_800_000_000_000L
        assertEquals(60_000L, TokenBirthHydrator7441.URGENT_PRINT_MS_9515)
        assertTrue(TokenBirthHydrator7441.printingNow9515(now - 30_000L, now))
        assertTrue(TokenBirthHydrator7441.printingNow9515(now - 60_000L, now))
        assertFalse(TokenBirthHydrator7441.printingNow9515(now - 60_001L, now))
        assertFalse(TokenBirthHydrator7441.printingNow9515(null, now))
        assertFalse(TokenBirthHydrator7441.printingNow9515(0L, now))
        assertTrue(TokenBirthHydrator7441.statusLine7441().contains("urgent9515{urgentAsked9515="))
        assertTrue(TokenBirthHydrator7441.statusLine7441().contains("droppedRecheck9515="))
    }

    @Test fun theFollowCadenceRunsFromTheLatestDecision() {
        val t0 = 1_800_000_000_000L
        assertEquals(t0 + 3L * 3_600_000L, VaultFollow9076.latestDecisionOf9515(t0, t0 + hold + 3L * 3_600_000L))
        assertEquals(t0, VaultFollow9076.latestDecisionOf9515(t0, t0 + hold))
        assertEquals(65_000L, VaultFollow9076.RECENT_DECISION_MS_9515)
        assertTrue(VaultFollow9076.decidedRecently9515(t0, t0 + 65_000L))
        assertFalse(VaultFollow9076.decidedRecently9515(t0, t0 + 65_001L))
        assertTrue(VaultFollow9076.refollows9515(t0, t0 + 2L * 3_600_000L))    // 60 s cadence back to 30 s
        assertTrue(VaultFollow9076.refollows9515(t0, t0 + 5L * 3_600_000L))    // 10 min cadence back to 30 s
        assertFalse(VaultFollow9076.refollows9515(t0, t0 + 10L * 60_000L))     // still 30 s
        // a restored series carries its latest decision (its hold ends 24 h after it)
        val f = File.createTempFile("vault9515", ".bin.gz")
        try {
            val s = VaultFollow9076.Series9076(t0).also { it.untilMs = t0 + hold + 2L * 3_600_000L; it.add(t0 + 1_000L, 1.0) }
            VaultFollow9076.write9076(f, listOf("Aate9515VaultMintAAAAAAAAAAAAAAAAAAAAAAAAA" to s))
            val back = VaultFollow9076.read9076(f, t0 + 3L * 3_600_000L).single().second
            assertEquals(t0 + 2L * 3_600_000L, back.lastDecisionMs9515)
        } finally { f.delete() }
    }

    @Test fun aQuietCurveEntersAtItsStandingPriceLabelled() {
        val at = 1_800_000_000_000L
        val px = 3.0e-8
        val carried = TruePathLabel9264.quietCarry9515(null, at, px to (at - 20_000L), px)
        assertNotNull(carried)
        assertEquals(listOf((at + 5_000L) to px), carried!!.toList())
        val cols = TruePathLabel9264.columns9264(carried, at)
        assertTrue(cols, cols.contains("\"tpEntry9515\":\"QUIET_CARRY_9515\""))
        assertTrue(cols, cols.contains("\"tpEntryMs9308\":${at + 5_000L}"))
        assertFalse(TruePathLabel9264.columns9264(listOf((at + 70_000L) to px), at).contains("tpEntry9515"))
        // no proof, a later print, a price that moved, a path with its own entry or a USD follow: no carry
        assertNull(TruePathLabel9264.quietCarry9515(null, at, px to (at - 20_000L), null))
        assertNull(TruePathLabel9264.quietCarry9515(null, at, px to (at - 20_000L), px * 1.01))
        assertNull(TruePathLabel9264.quietCarry9515(null, at, px to (at + 6_000L), px))
        assertNull(TruePathLabel9264.quietCarry9515(listOf((at + 10_000L) to px), at, px to (at + 10_000L), px))
        assertNull(TruePathLabel9264.quietCarry9515(listOf((at + 90_000L) to px), at, px to (at - 20_000L), px))
        val usd = PerCoinTruth9256.ObservedPath9320(emptyList(), "VAULT_FOLLOW_9076", "USD_PER_TOKEN", "NO_TAPE")
        assertNull(TruePathLabel9264.quietCarry9515(usd, at, px to (at - 20_000L), px))
    }

    @Test fun anEmptyRowSaysWhyAndWhere() {
        val at = 1_800_000_000_000L
        assertEquals("notFollowed9515", TruePathLabel9264.emptyCause9515(null, at, null))
        assertEquals("noPrints9515", TruePathLabel9264.emptyCause9515(emptyList(), at, 0))
        assertEquals("vaultSparse9515", TruePathLabel9264.emptyCause9515(null, at, 2))
        assertEquals("noEntry9515", TruePathLabel9264.emptyCause9515(listOf((at + 120_000L) to 1.0), at, 5))
        assertEquals("PUMP_CURVE", TruePathLabel9264.venue9515(0.0, pumpMint = true, graduated = false))
        assertEquals("RAYDIUM", TruePathLabel9264.venue9515(3.0, pumpMint = false, graduated = false))
        assertEquals("PUMPSWAP", TruePathLabel9264.venue9515(Double.NaN, pumpMint = true, graduated = true))
        assertEquals("PUMP_CURVE", TruePathLabel9264.venue9515(Double.NaN, pumpMint = true, graduated = false))
        assertEquals("UNREAD", TruePathLabel9264.venue9515(Double.NaN, pumpMint = false, graduated = false))
        val line = TruePathLabel9264.statusLine9264()
        assertTrue(line, line.contains("noTape9515{") && line.contains("noTapeVenue9515{") && line.contains("quietCarry9515="))
    }

    @Test fun theNewReadsAreWired() {
        val canon = src("engine/truth/CanonicalTokenBirthTime7440.kt")
        assertTrue(canon.contains("savedCreate9515(m, nowMs, candidates.isEmpty())?.let { candidates += it }"))
        assertTrue(canon.contains("LaunchFacts8840.heardCreate9515(m)"))
        val stored = src("engine/truth/StoredBirth8418.kt")
        assertTrue(stored.contains("if (savedInstead9515(m, heardCreate9515)) requeueSaved9515.incrementAndGet() else try { queue(m) } catch (_: Throwable) {}"))
        assertTrue(stored.contains("queue: (String) -> Unit = { m -> TokenBirthHydrator7441.requestRecheck9515(m) }"))
        val hyd = src("engine/truth/TokenBirthHydrator7441.kt")
        assertTrue(hyd.contains("if (urgent) launchUrgent9515(ticket) else launch9310(ticket)"))
        assertTrue(hyd.contains("?: run { if (urgent) moveUrgent9515(m); return }"))
        assertTrue(hyd.contains("(evicted as? Walk8287)?.let { noteDropped9515(it.ticket.mint) }"))
        assertTrue(hyd.contains("if (urgentPending9515.remove(mint)) urgentProven9515.incrementAndGet()"))
        // 9513's short page still runs before the 100-credit oldest-first read
        assertTrue(hyd.indexOf("shortPage9513(mint, state)) return") in 0 until hyd.indexOf("val first = if (helius8951.isBlank()) null else firstTx8951(helius8951, mint)"))
        val vault = src("engine/truth/VaultFollow9076.kt")
        assertTrue(vault.contains("val cadence = cadenceMs9076(nowMs - s.lastDecisionMs9515)"))
        assertTrue(vault.contains("redecided9515(s, atMs)"))
        assertTrue(vault.contains("decidedRecently9515(it.second.lastDecisionMs9515, nowMs)"))
        val tp = src("engine/truth/TruePathLabel9264.kt")
        assertTrue(tp.contains("columns9264(withQuietCarry9515(mint, prints, atMs), atMs)"))
        assertTrue(tp.contains("if (c.isEmpty()) noteEmpty9515(mint, prints, atMs, venueCode9515)"))
        assertTrue(tp.contains("withQuietCarry9515(mint, PerCoinTruth9256.pathOf9273(mint, a, b), a)"))
        assertTrue(src("engine/truth/LaunchFacts8840.kt").contains("fun heardCreate9515(mint: String): Pair<Long, String>?"))
    }
}
