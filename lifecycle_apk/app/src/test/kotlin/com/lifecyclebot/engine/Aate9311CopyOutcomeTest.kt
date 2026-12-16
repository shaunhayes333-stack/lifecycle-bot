package com.lifecyclebot.engine

import android.content.ContextWrapper
import android.content.SharedPreferences
import com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464
import com.lifecyclebot.engine.truth.EntryStrategySnapshot6450
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import java.io.File
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentHashMap

/** Explicit preference boundary: commit(false) mutates memory like Android but leaves disk unchanged. */
internal class CopyPreferences9311 {
    val memory = ConcurrentHashMap<String, String>()
    val disk = ConcurrentHashMap<String, String>()
    var failCommits = 0
    val unreadableKeys = ConcurrentHashMap.newKeySet<String>()
    val prefs = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences::class.java)) { _, m, args ->
        when (m.name) {
            "getString" -> {
                val key = args!![0] as String
                check(key !in unreadableKeys) { "read unavailable" }
                memory[key] ?: args[1]
            }
            "getAll" -> HashMap(memory)
            "contains" -> memory.containsKey(args!![0] as String)
            "edit" -> editor()
            else -> null
        }
    } as SharedPreferences
    private fun editor(): SharedPreferences.Editor {
        val changes = HashMap<String, String?>()
        var clear = false
        return Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences.Editor::class.java)) { proxy, m, args ->
            fun applyTo(target: MutableMap<String, String>) {
                if (clear) target.clear()
                changes.forEach { (k, v) -> if (v == null) target.remove(k) else target[k] = v }
            }
            when (m.name) {
                "putString" -> { changes[args!![0] as String] = args[1] as String?; proxy }
                "remove" -> { changes[args!![0] as String] = null; proxy }
                "clear" -> { clear = true; proxy }
                "commit", "apply" -> {
                    applyTo(memory)
                    if (m.name == "commit" && failCommits > 0) { failCommits--; false }
                    else { applyTo(disk); if (m.name == "commit") true else null }
                }
                else -> proxy
            }
        } as SharedPreferences.Editor
    }
    fun restart(): CopyPreferences9311 = CopyPreferences9311().also { it.memory.putAll(disk); it.disk.putAll(disk) }
}

internal class CopyContext9311 : ContextWrapper(null) {
    private val stores = ConcurrentHashMap<String, CopyPreferences9311>()
    override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences =
        stores.computeIfAbsent(requireNotNull(name)) { CopyPreferences9311() }.prefs
}

class Aate9311CopyOutcomeTest {
    private val mint = "TestMint9311aaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
    private val wallet = "TestWallet9311bbbbbbbbbbbbbbbbbbbbbbbbbbbb"
    private fun evidence(mode: String = "LIVE", version: Long = 7L) =
        CopyEntryEvidence9311(wallet, mint, 1_000L, 1L, 2L, mode, version)
    private fun snapshot(pid: String = "LIVE:control:1", mode: String = "LIVE", copy: CopyEntryEvidence9311? = evidence(mode)) =
        EntryStrategySnapshot6450.Snapshot(positionId = pid, mint = mint, entryLane = "MOONSHOT", entryStrategyPid = "",
            entryTactic = "MOMENTUM", entryRiskProfile = "", entryExitProfile = "", entrySource = "COPY_TRADE",
            entryScore = 71, entryLiquiditySol = 1.0, entryMarketCapUsd = 30_671.410098591492,
            entryTimestampMs = 2_000L, entryThresholdSnapshot = "", mode8090 = mode,
            candidateVersion8090 = 7L, copyEntry9311 = copy)
    private fun envelope(pid: String = "LIVE:control:1", mode: String = "LIVE", pnl: Double = 0.0178869,
                         terminal: Boolean = true) = CanonicalFinalizedTradeBus6464.Envelope(
        tradeId = "terminal:$pid", atMs = 5_000L, realizedPnlSol = pnl, realizedReturnPct = 34.597485,
        mint = mint, lane = "MOONSHOT", positionId = pid, mode = mode, terminal = terminal,
    )
    private fun engine(prefs: CopyPreferences9311, paper: () -> Boolean = { false }) = CopyTradeEngine(
        CopyContext9311(), { _, _, _, _ -> SmartMoneyBridgeHealth7422.Disposition.CANDIDATE_CREATED }, {}, paper, prefs.prefs,
    ).also { it.addWallet(wallet, "control") }

    @Test fun terminalConsumerCountsOneWholePositionAndNeverPartialLegs() {
        val prefs = CopyPreferences9311(); val engine = engine(prefs)
        // Sanitized arithmetic control from HZaqG2tQ: raw quantities and proceeds retain the observed three-sale sequence.
        // The attribution wallet below is a test fixture; the historical position is not asserted to have been Copy-owned.
        val sold = longArrayOf(22_295_897_230L, 16_721_922_923L, 50_165_768_770L)
        assertEquals(89_183_588_923L, sold.sum())
        val proceeds = doubleArrayOf(0.018493021, 0.013854049, 0.03752333)
        assertEquals(0.0698704, proceeds.sum(), 1e-12)
        assertEquals(35.14584139264991, (proceeds.sum() - 0.051700) / 0.051700 * 100.0, 1e-10)
        assertEquals(CopyOutcomeLedger9311.Result.INVALID,
            engine.onCanonicalFinalized9311(envelope(pnl = 0.005568021000434775, terminal = false), snapshot()))
        assertEquals(CopyOutcomeLedger9311.Result.INVALID,
            engine.onCanonicalFinalized9311(envelope(pnl = 0.004160299000036231, terminal = false), snapshot()))
        assertEquals(0, engine.getWallets().single().totalCopied)
        assertEquals(CopyOutcomeLedger9311.Result.APPLIED, engine.onCanonicalFinalized9311(envelope(), snapshot()))
        assertEquals(1, engine.getWallets().single().totalCopied)
        assertEquals(0.0178869, engine.getWallets().single().totalPnlSol, 0.0)
        assertNotEquals(0.008442079999528992, engine.getWallets().single().totalPnlSol, 1e-12)
        assertEquals(CopyOutcomeLedger9311.Result.DUPLICATE, engine.onCanonicalFinalized9311(envelope().copy(tradeId = "redispatch"), snapshot()))
        assertEquals(1, engine.getWallets().single().totalCopied)
    }

    @Test fun restartsAndSeparateReentriesRetainExactIdempotencyAndMode() {
        val initial = CopyPreferences9311(); val a = engine(initial)
        assertEquals(CopyOutcomeLedger9311.Result.APPLIED, a.onCanonicalFinalized9311(envelope(), snapshot()))
        val restored = engine(initial.restart())
        assertEquals(CopyOutcomeLedger9311.Result.DUPLICATE, restored.onCanonicalFinalized9311(envelope(), snapshot()))
        assertEquals(CopyOutcomeLedger9311.Result.APPLIED, restored.onCanonicalFinalized9311(envelope("LIVE:control:2", pnl = -0.01), snapshot("LIVE:control:2")))
        assertEquals(2, restored.getWallets().single().totalCopied)
        assertEquals(0.0078869, restored.getWallets().single().totalPnlSol, 1e-12)
        assertEquals(CopyOutcomeLedger9311.Result.CONFLICT,
            restored.onCanonicalFinalized9311(envelope(pnl = -0.99), snapshot()))
        assertEquals(2, restored.getWallets().single().totalCopied)
    }

    @Test fun failedCommitDoesNotBecomeAnAckThroughItsInMemoryReceipt() {
        val prefs = CopyPreferences9311(); val engine = engine(prefs)
        prefs.failCommits = 2
        assertEquals(CopyOutcomeLedger9311.Result.RETRY, engine.onCanonicalFinalized9311(envelope(), snapshot()))
        assertEquals(0, engine.getWallets().single().totalCopied)
        assertTrue(prefs.disk.isEmpty())
        assertEquals(CopyOutcomeLedger9311.Result.RETRY, engine.onCanonicalFinalized9311(envelope(), snapshot()))
        assertEquals(0, engine.getWallets().single().totalCopied)
        assertEquals(CopyOutcomeLedger9311.Result.DUPLICATE, engine.onCanonicalFinalized9311(envelope(), snapshot()))
        assertEquals(1, engine.getWallets().single().totalCopied)
        assertEquals(2, prefs.disk.size)
        val restored = engine(prefs.restart())
        assertEquals(CopyOutcomeLedger9311.Result.DUPLICATE, restored.onCanonicalFinalized9311(envelope(), snapshot()))
        assertEquals(1, restored.getWallets().single().totalCopied)
    }

    @Test fun paperLossesCannotPauseLiveWalletAndLiveLossesCannotPausePaper() {
        var paper = false
        val engine = engine(CopyPreferences9311()) { paper }
        repeat(10) { i ->
            assertEquals(CopyOutcomeLedger9311.Result.APPLIED,
                engine.onCanonicalFinalized9311(envelope("PAPER:control:$i", "PAPER", -0.01), snapshot("PAPER:control:$i", "PAPER")))
        }
        assertEquals(0, engine.getWallets().single().totalCopied)
        assertFalse(engine.getWallets().single().isPaused)
        paper = true
        assertEquals(10, engine.getWallets().single().totalCopied)
        assertTrue(engine.getWallets().single().isPaused)
        paper = false
        assertFalse(engine.getWallets().single().isPaused)

        val separate = engine(CopyPreferences9311()) { paper }
        paper = true
        repeat(10) { i ->
            assertEquals(CopyOutcomeLedger9311.Result.APPLIED,
                separate.onCanonicalFinalized9311(envelope("LIVE:other:$i", "LIVE", -0.01), snapshot("LIVE:other:$i", "LIVE")))
        }
        assertEquals(0, separate.getWallets().single().totalCopied)
        assertFalse(separate.getWallets().single().isPaused)
        paper = false
        assertTrue(separate.getWallets().single().isPaused)
    }

    @Test fun unreadableOutcomeHistoryDefersOnlyItsWalletAndNeverBecomesZeroPerformance() {
        for (corrupt in listOf(true, false)) {
            val prefs = CopyPreferences9311()
            val badKey = "wallet:LIVE:$wallet"
            if (corrupt) prefs.prefs.edit().putString(badKey, "{invalid").commit()
            else prefs.unreadableKeys.add(badKey)
            val messages = ArrayList<String>()
            val dispatched = ArrayList<String>()
            val engine = CopyTradeEngine(CopyContext9311(), { _, w, _, _ ->
                dispatched.add(w); SmartMoneyBridgeHealth7422.Disposition.CANDIDATE_CREATED
            }, messages::add, { false }, prefs.prefs)
            engine.addWallet(wallet, "TopTrader_bad")
            val healthy = "HealthyWallet9311cccccccccccccccccccccccccc"
            engine.addWallet(healthy, "healthy")
            val beforeDisk = HashMap(prefs.disk)
            val projected = engine.getWallets()
            val unavailable = projected.single { it.address == wallet }
            assertFalse(unavailable.outcomesAvailable9311)
            assertFalse(unavailable.isActive)
            assertTrue(projected.single { it.address == healthy }.outcomesAvailable9311)
            assertTrue(CopyTradeEngine.boardSync8713(projected, emptyList()).second.isEmpty())
            assertEquals(1, engine.getStats().unavailableWallets9311)
            engine.onSwapDetected(mint, wallet, 0.1, true)
            engine.onSwapDetected(mint, healthy, 0.1, true)
            assertEquals(listOf(healthy), dispatched)
            assertEquals(CopyOutcomeLedger9311.Result.RETRY, engine.onCanonicalFinalized9311(envelope(), snapshot()))
            assertEquals(beforeDisk, prefs.disk)
            assertEquals(1, messages.count { it.startsWith("Copy outcome history unavailable") })

            prefs.unreadableKeys.clear()
            prefs.prefs.edit().putString(badKey, "{\"trades\":2,\"wins\":1,\"losses\":1,\"pnlSol\":0.02}").commit()
            val recovered = engine.getWallets().single { it.address == wallet }
            assertTrue(recovered.outcomesAvailable9311)
            assertTrue(recovered.isActive)
            assertEquals(2, recovered.totalCopied)
            assertEquals(0, engine.getStats().unavailableWallets9311)
        }
    }

    @Test fun existingWalletHistoryIsPreservedAndOnlyNewModeReceiptsAreAdded() {
        val ctx = CopyContext9311()
        val legacy = "[{\"address\":\"$wallet\",\"label\":\"legacy\",\"isActive\":true,\"totalCopied\":12,\"wins\":7,\"losses\":5,\"totalPnlSol\":0.125,\"addedAt\":123}]"
        ctx.getSharedPreferences("copy_wallets", 0).edit().putString("wallets", legacy).commit()
        var paper = false
        val engine = CopyTradeEngine(ctx, { _, _, _, _ -> SmartMoneyBridgeHealth7422.Disposition.CANDIDATE_CREATED },
            {}, { paper }, CopyPreferences9311().prefs)
        engine.loadWallets()
        val named = com.lifecyclebot.engine.truth.NamedTraders9020.WALLETS_9020
        assertEquals(50, named.size)
        val seeded = engine.getWallets()
        assertEquals(named.toSet() + wallet, seeded.map { it.address }.toSet())
        val legacyBefore = seeded.single { it.address == wallet }
        assertEquals(12, legacyBefore.totalCopied)
        assertEquals(7, legacyBefore.wins)
        assertEquals(5, legacyBefore.losses)
        assertEquals(0.125, legacyBefore.totalPnlSol, 0.0)
        val savedAfterSeeding = ctx.getSharedPreferences("copy_wallets", 0).getString("wallets", null)
        assertNotNull(savedAfterSeeding)
        assertEquals(CopyOutcomeLedger9311.Result.APPLIED, engine.onCanonicalFinalized9311(envelope(), snapshot()))
        val live = engine.getWallets().single { it.address == wallet }
        assertEquals(13, live.totalCopied)
        assertEquals(8, live.wins)
        assertEquals(5, live.losses)
        assertEquals(0.1428869, live.totalPnlSol, 1e-12)
        paper = true
        val paperView = engine.getWallets().single { it.address == wallet }
        assertEquals(12, paperView.totalCopied)
        assertEquals(7, paperView.wins)
        assertEquals(5, paperView.losses)
        assertEquals(0.125, paperView.totalPnlSol, 0.0)
        assertEquals(legacyBefore, paperView)
        assertEquals("canonical outcomes do not rewrite the legacy and named wallet list", savedAfterSeeding,
            ctx.getSharedPreferences("copy_wallets", 0).getString("wallets", null))
    }

    @Test fun absentOrWrongEntryIdentityDoesNotInventAResult() {
        val engine = engine(CopyPreferences9311())
        assertEquals(CopyOutcomeLedger9311.Result.UNATTRIBUTED, engine.onCanonicalFinalized9311(envelope(), snapshot(copy = null)))
        for (bad in listOf(snapshot().copy(positionId = "other"), snapshot().copy(mint = "other"),
            snapshot().copy(mode8090 = "PAPER"), snapshot(copy = evidence(version = 8L))))
            assertEquals(CopyOutcomeLedger9311.Result.INVALID, engine.onCanonicalFinalized9311(envelope(), bad))
        assertEquals(CopyOutcomeLedger9311.Result.INVALID, engine.onCanonicalFinalized9311(envelope().copy(learningEligible = false), snapshot()))
        assertEquals(CopyOutcomeLedger9311.Result.INVALID, engine.onCanonicalFinalized9311(envelope(pnl = Double.NaN), snapshot()))
        assertEquals(0, engine.getWallets().single().totalCopied)
    }

    @Test fun entryCodecPreservesDelayedSignalWithoutConsultingCurrentMode() {
        val source = snapshot()
        val restored = EntryStrategySnapshot6450.decodeSnapshot(EntryStrategySnapshot6450.encodeSnapshot(source).toString(), source.positionId)
        assertEquals(source, restored)
        val copyEntry = requireNotNull(restored.copyEntry9311)
        assertEquals(wallet, copyEntry.wallet)
        assertEquals(1_000L, copyEntry.observedAtMs)
        assertNull(CopyEntryEvidence9311.decode(evidence().json().apply { remove("generation") }))
        assertNull(CopyEntryEvidence9311.decode(evidence().json().put("mint", "")))
        val legacy = EntryStrategySnapshot6450.encodeSnapshot(source).apply { remove("copyEntry9311") }
        assertNull(EntryStrategySnapshot6450.decodeSnapshot(legacy.toString(), source.positionId).copyEntry9311)
    }

    @Test fun passEvidenceIsImmutableNestedScopedAndExpiresAtOriginalEventDeadline() {
        val old = CopySignalHandoff9311.Signal(1, mint, wallet, 2, false, 1_000, 10_000)
        val newer = old.copy(id = 2, wallet = "another", observedAtMs = 2_000, expiresAtNs = 20_000)
        var sealed: CopyEntryEvidence9311? = null
        CopySignalAttribution9311.withSignal(old) {
            sealed = CopySignalAttribution9311.capture(mint, "LIVE", 7, 9_999)
            CopySignalAttribution9311.withSignal(newer) { assertEquals("another", CopySignalAttribution9311.capture(mint, "LIVE", 8, 15_000)!!.wallet) }
            assertEquals(wallet, CopySignalAttribution9311.capture(mint, "LIVE", 7, 9_999)!!.wallet)
            assertNull(CopySignalAttribution9311.capture(mint, "PAPER", 7, 9_999))
            assertNull(CopySignalAttribution9311.capture("other", "LIVE", 7, 9_999))
            assertNull(CopySignalAttribution9311.capture(mint, "LIVE", 7, 10_000))
        }
        assertNull(CopySignalAttribution9311.capture(mint, "LIVE", 7, 9_999))
        assertEquals(wallet, sealed!!.wallet)
        assertEquals(1_000L, sealed!!.observedAtMs)
    }

    @Test fun pendingRecoveryRestoresByPositionAndKeepsTheOriginalCandidateAcrossReentry() {
        val disk = HashMap<String, String>()
        fun book() = PendingAttemptBook9311({ disk[it] }, { k, v -> disk[k] = v; true })
        val first = LivePendingAttempt7868.Binding("attempt1", "MOONSHOT", 1_000L, snapshot().copy(positionId = "", entryPolicySnapshotId = "attempt1:7871"), 7, "LIVE:control:1", mint)
        val b = book(); assertTrue(b.bind(first))
        val next = first.copy(attemptId = "attempt2", positionId = "LIVE:control:2",
            candidateVersion7876 = 8, entry7871 = snapshot().copy(positionId = "", candidateVersion8090 = 8, copyEntry9311 = evidence(version = 8), entryPolicySnapshotId = "attempt2:7871"))
        assertTrue(b.bind(next))
        val restored = book()
        assertEquals(first, restored.forPosition(mint, first.positionId, 3_000))
        assertEquals(next, restored.forPosition(mint, next.positionId, 3_000))
        assertEquals(first, restored.forPosition(mint, first.positionId, 3_500))
        // Canonical promotion may have committed before the entry snapshot write; replay the same saved entry.
        val afterPromotion = promotedEntrySnapshot7871(restored.forPosition(mint, first.positionId, 3_500)!!.entry7871,
            first.positionId, 0.00002)
        assertEquals(first.positionId, afterPromotion!!.positionId)
        assertEquals(first.entry7871!!.copyEntry9311, afterPromotion.copyEntry9311)
        assertNull(restored.forPosition("wrong", first.positionId, 3_000))
        assertNull(restored.forPosition(mint, first.positionId, 999))
        assertNull(restored.forPosition(mint, first.positionId, 1_801_001))
        assertFalse(restored.bind(next.copy(positionId = first.positionId)))
        assertEquals(first, restored.forPosition(mint, first.positionId, 3_000))
    }

    @Test fun pendingPersistenceRetriesAndRejectsCrossMintSnapshot() {
        val disk = HashMap<String, String>(); var succeeds = false
        val book = PendingAttemptBook9311({ disk[it] }, { k, v -> if (succeeds) { disk[k] = v; true } else false })
        val b = LivePendingAttempt7868.Binding("attempt", "MOONSHOT", 1_000L, snapshot().copy(positionId = "", entryPolicySnapshotId = "attempt:7871"), 7, "LIVE:control:1", mint)
        assertFalse(book.bind(b)); assertTrue(disk.isEmpty())
        assertEquals(b, book.forPosition(mint, b.positionId, 2_000))
        succeeds = true
        assertEquals(b, book.forPosition(mint, b.positionId, 2_000))
        assertEquals(1, disk.size)
        assertFalse(book.bind(b.copy(positionId = "other", mint = "other")))
        assertEquals(1, disk.size)
    }

    @Test fun unreadablePendingRecordNeverBecomesPermissionToReplaceItsIdentity() {
        val disk = HashMap<String, String>()
        val first = LivePendingAttempt7868.Binding("attempt", "MOONSHOT", 1_000L, snapshot().copy(positionId = "", entryPolicySnapshotId = "attempt:7871"), 7, "LIVE:control:1", mint)
        val seed = PendingAttemptBook9311({ disk[it] }, { k, v -> disk[k] = v; true })
        assertTrue(seed.bind(first))
        val key = disk.keys.single()
        val original = disk.getValue(key)
        val malformed = listOf("{not-json", JSONObject(original).put("positionId", "another").toString(),
            JSONObject(original).put("entry", "not-an-object").toString(),
            JSONObject(original).apply { getJSONObject("entry").put("copyEntry9311", "invalid") }.toString(),
            JSONObject(original).apply { getJSONObject("entry").put("mint", "other-mint") }.toString())
        for (raw in malformed) {
            disk[key] = raw
            var writes = 0
            val restored = PendingAttemptBook9311({ disk[it] }, { k, v -> writes++; disk[k] = v; true })
            assertNull(restored.forPosition(mint, first.positionId, 2_000))
            assertFalse(restored.bind(first))
            assertFalse(restored.bind(first.copy(attemptId = "replacement")))
            assertEquals(raw, disk[key])
            assertEquals(0, writes)
        }
        var writes = 0
        val unavailable = PendingAttemptBook9311({ error("store unavailable") }, { _, _ -> writes++; true })
        assertFalse(unavailable.bind(first))
        assertNull(unavailable.forPosition(mint, first.positionId, 2_000))
        assertEquals(0, writes)
    }

    @Test fun restartAfterCanonicalPromotionBeforeSnapshotResumesTheExactEntryAndTerminalOutcome() {
        val pendingDisk = HashMap<String, String>()
        val entryDisk = HashMap<String, String>()
        fun book() = PendingAttemptBook9311({ pendingDisk[it] }, { k, v -> pendingDisk[k] = v; true })
        fun readEntry(pid: String) = entryDisk[pid]?.let { EntryStrategySnapshot6450.decodeSnapshot(it, pid) }
        val pid = "LIVE:control:1"
        val frozen = snapshot().copy(positionId = "", entryPolicySnapshotId = "sealed-attempt:7871")
        val binding = LivePendingAttempt7868.Binding("sealed-attempt", "MOONSHOT", 1_000L, frozen, 7, pid, mint)
        val beforeCrash = book()
        assertTrue(beforeCrash.bind(binding))
        var completionCalls = 0
        val onExecuted: (LivePendingAttempt7868.Binding) -> String = { b ->
            assertEquals(binding, b); completionCalls++; "original-variant"
        }
        // The canonical row is already OPEN. Simulate process death at its following snapshot-write boundary.
        try {
            beforeCrash.completePromotedEntry(mint, pid, 0.00002, ::readEntry, onExecuted,
                { throw IllegalStateException("process died after canonical promotion") }, nowMs = 2_000L)
            fail("expected interruption before entry persistence")
        } catch (e: IllegalStateException) { assertEquals("process died after canonical promotion", e.message) }
        assertTrue(entryDisk.isEmpty())

        val afterRestart = book()
        val seal: (EntryStrategySnapshot6450.Snapshot) -> Boolean = { s ->
            entryDisk[s.positionId] = EntryStrategySnapshot6450.encodeSnapshot(s).toString(); true
        }
        assertTrue(afterRestart.completePromotedEntry(mint, pid, 0.00002, ::readEntry, onExecuted, seal, nowMs = 3_000L))
        val recovered = readEntry(pid)!!
        assertEquals(binding.entry7871!!.copyEntry9311, recovered.copyEntry9311)
        assertEquals(pid, recovered.positionId)
        assertEquals("original-variant", recovered.entryStrategyVariantId)
        assertEquals(0.00002, recovered.entryPriceUsd, 0.0)
        assertFalse(afterRestart.completePromotedEntry(mint, pid, 0.00002, ::readEntry, onExecuted, seal, nowMs = 3_100L))
        assertEquals(2, completionCalls) // one interrupted completion and one resumed; no duplicate after the entry exists.

        val resultPrefs = CopyPreferences9311()
        val consumer = engine(resultPrefs)
        assertEquals(CopyOutcomeLedger9311.Result.APPLIED, consumer.onCanonicalFinalized9311(envelope(pid), recovered))
        assertEquals(1, consumer.getWallets().single().totalCopied)
        assertEquals(0.0178869, consumer.getWallets().single().totalPnlSol, 0.0)
        assertEquals(CopyOutcomeLedger9311.Result.DUPLICATE,
            engine(resultPrefs.restart()).onCanonicalFinalized9311(envelope(pid), recovered))
    }

    @Test fun productionWiringUsesCanonicalTerminalAndExactPendingPosition() {
        fun src(name: String) = File("src/main/kotlin/com/lifecyclebot/$name").readText()
        val executor = src("engine/Executor.kt")
        assertFalse(executor.contains("?.recordResult("))
        assertFalse(executor.contains("am.copyTriggerWallet"))
        assertTrue(executor.contains("pendingProofBind7868(sealedIntent7835, canonicalAttemptPosition7863, capturedEntry9508)"))
        val recovery = src("engine/LiveCanonicalRecovery6686.kt")
        assertTrue(recovery.contains("completePromotedEntryEvidence9311(mint, pendingSameMint7133.positionId, promoPrice7876)"))
        assertTrue(recovery.contains("LivePendingAttempt7868.completePromotedEntry9311(mint, positionId, entryPriceUsd"))
        val replay = recovery.indexOf("completePromotedEntryEvidence9311(position.mint, position.positionId, position.entryPriceUsd)")
        assertTrue(replay >= 0 && replay < recovery.indexOf("existingLive.contains(mint)", replay))
        assertTrue(src("engine/truth/CanonicalFinalizedTradeBus6464.kt").contains("\"CopyTrade9311\""))
        assertTrue(src("engine/truth/FinalizedBusConsumerBridge6465.kt").contains("engine.onCanonicalFinalized9311(env, entry)"))
        assertTrue(src("engine/BotService.kt").contains("CopySignalAttribution9311.withSignal(copySignal9311)"))
        assertTrue(src("engine/OffloadedPrefs8501.kt").contains("\"copy_outcomes_9311\""))
        assertTrue(src("engine/CopyOutcomeLedger9311.kt").contains("OffloadedPrefs8501.readStringStrict9311"))
        assertTrue(src("engine/LivePendingAttempt7868.kt").contains("LearningPersistence::loadImmutableExecutionEvidenceStrict9311"))
    }
}
