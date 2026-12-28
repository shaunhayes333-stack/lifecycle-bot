package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.network.SignedTxLedger8085
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.Callable
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Delayed
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** Executes the production scheduler/dispatcher; no sleep, RPC, signature or economic fill. */
class Aate9304TicketRetryContinuityTest {
    private class ClockPool : AbstractExecutorService(), ScheduledExecutorService {
        data class Job(val delayMs: Long, val task: Runnable)
        val jobs = ArrayList<Job>()
        val ready = ArrayList<Runnable>()
        private var stopped = false
        override fun execute(command: Runnable) { ready.add(command) }
        override fun schedule(command: Runnable, delay: Long, unit: TimeUnit): ScheduledFuture<*> {
            jobs.add(Job(unit.toMillis(delay), command))
            return object : CompletableFuture<Unit>(), ScheduledFuture<Unit> {
                override fun getDelay(unit: TimeUnit): Long = 0L
                override fun compareTo(other: Delayed): Int = 0
            }
        }
        override fun <V> schedule(callable: Callable<V>, delay: Long, unit: TimeUnit): ScheduledFuture<V> = error("unused")
        override fun scheduleAtFixedRate(command: Runnable, initial: Long, period: Long, unit: TimeUnit): ScheduledFuture<*> = error("unused")
        override fun scheduleWithFixedDelay(command: Runnable, initial: Long, delay: Long, unit: TimeUnit): ScheduledFuture<*> = error("unused")
        override fun shutdown() { stopped = true }
        override fun shutdownNow(): MutableList<Runnable> { stopped = true; return mutableListOf() }
        override fun isShutdown(): Boolean = stopped
        override fun isTerminated(): Boolean = stopped
        override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = stopped
        fun guards(): Int = jobs.count { it.delayMs == 2_500L }
        fun drain() { while (ready.isNotEmpty()) ready.removeAt(0).run() }
        fun guard(drain: Boolean = true) {
            val index = jobs.indexOfFirst { it.delayMs == 2_500L }
            assertTrue("a bounded guard must remain scheduled", index >= 0)
            jobs.removeAt(index).task.run()
            if (drain) drain()
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> map(owner: Any, name: String): MutableMap<String, T> =
        owner.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(owner) as MutableMap<String, T>

    private inner class Fixture : AutoCloseable {
        val pool = ClockPool()
        val loop = kotlinx.coroutines.Job()
        val generation: Long
        private val priorMode = RuntimeModeAuthority.current()
        val mint = "retry9304-mint-${System.nanoTime()}"
        val attempt = "retry9304-attempt-${System.nanoTime()}"
        val token = TokenState(mint).apply {
            lastPrice = 1.0
            position = position.copy(isPaperPosition = false)
        }
        private val poolField = TicketRetry8327.javaClass.getDeclaredField("poolRef8330").apply { isAccessible = true }
        private val priorPool = poolField.get(TicketRetry8327)
        val ticket = ExecutableOpenGate.ExecutionIntent(attempt, "candidate9304", 9L, mint, "LIVE", "CORE",
            "BUY", true, 9L, 0.012, System.currentTimeMillis(), "FIXTURE",
            executableMarkPriceUsd6613 = 1.0, expiresAtMs6613 = System.currentTimeMillis() + 90_000L)
        private val tickets = map<ExecutableOpenGate.ExecutionIntent>(ExecutableOpenGate, "executionTickets")
        private val intents = map<ExecutableOpenGate.ExecutionIntent>(ExecutableOpenGate, "activeExecutionIntents6519")
        private val stages = ToolkitSignalSheet::class.java.getDeclaredField("deskStageOnce7481").apply { isAccessible = true }
            .get(ToolkitSignalSheet) as com.lifecyclebot.engine.truth.NativeTable9729
        private val tokens = BotService.status.tokens
        private val intentKey = "LIVE:$mint:9"
        init {
            BotRuntimeController.resetForTests()
            generation = BotRuntimeController.beginStart(paperMode = false, enabledTraders = "MEME")
            BotRuntimeController.registerJob(generation, "botLoop", loop)
            BotRuntimeController.publishRunning(generation)
            RuntimeModeAuthority.publishRuntimeStart(paperMode = false, autoTrade = true)
            TicketRetry8327.resetForTests8327()
            poolField.set(TicketRetry8327, pool)
            tickets[attempt] = ticket
            intents[intentKey] = ticket
            synchronized(tokens) { tokens[mint] = token }
        }
        fun hold(cause: String, run: () -> Boolean) {
            TicketRetry8327.registerResume8330("CORE", attempt, mint, run)
            assertNull(TicketRetry8327.retryOrTerminal8327("CORE", attempt, "LIVE_BUY_NOT_OPENED_7948:$cause"))
        }
        fun removeToken() { synchronized(tokens) { tokens.remove(mint) } }
        fun restoreToken() { synchronized(tokens) { tokens[mint] = token } }
        fun terminalRecorded(): Boolean = stages.contains("CORE|EXEC_REFUSED|$attempt")
        override fun close() {
            TicketRetry8327.resetForTests8327()
            poolField.set(TicketRetry8327, priorPool)
            tickets.remove(attempt)
            intents.remove(intentKey)
            stages.remove("CORE|EXEC_REFUSED|$attempt")
            removeToken()
            map<SignedTxLedger8085.Entry>(SignedTxLedger8085, "rows").remove(attempt)
            loop.cancel()
            BotRuntimeController.resetForTests()
            RuntimeModeAuthority.publishRuntimeStart(priorMode.authority == RuntimeModeAuthority.Mode.PAPER, priorMode.autoTrade)
        }
    }

    @Test fun nonterminalPriceRefusalKeepsOneGuardEvenWhileDispatchHasConsumedTheArm() {
        for (cause in listOf("TOKEN_MAP_ROUTE_PENDING_7371", "MUTEX_BUSY_DEFERRED", "BUY_LEASE_DEFERRED_8496")) {
            Fixture().use { f ->
                var calls = 0
                f.token.lastPrice = 1.06
                f.hold(cause) { calls++; TicketRetry8327.onExec8327(f.attempt); true }
                f.pool.guard(drain = false)
                assertNull("dispatch owns the arm until refusal re-arms it", TicketRetry8327.armedHolds8330(f.attempt))
                assertEquals("recurrence cannot depend on that consumed arm", 1, f.pool.guards())
                f.pool.drain()
                assertEquals(0, calls)
                assertEquals(1, TicketRetry8327.armedHolds8330(f.attempt))
                repeat(2) { f.pool.guard(); assertEquals(1, f.pool.guards()) }
                assertEquals("guard refusals do not spend wrapper attempts", 1, TicketRetry8327.armedHolds8330(f.attempt))
                f.token.lastPrice = 1.04
                f.pool.guard()
                assertEquals("no new route/mutex event is needed after the price recovers", 1, calls)
                assertFalse(TicketRetry8327.hasResume8330(f.attempt))
                f.pool.guard() // the one queued successor sees the completed hold and stops
                assertEquals(0, f.pool.guards())
                assertEquals(1, calls)
            }
        }
    }

    @Test fun missingTokenCanReturnWithoutSpendingTheHoldBudget() {
        Fixture().use { f ->
            var calls = 0
            f.removeToken()
            f.hold("TOKEN_MAP_PENDING_DEFERRED_7371") { calls++; TicketRetry8327.onExec8327(f.attempt); true }
            repeat(3) { f.pool.guard(); assertEquals(1, f.pool.guards()) }
            assertEquals(0, calls)
            assertEquals(1, TicketRetry8327.armedHolds8330(f.attempt))
            f.restoreToken()
            f.pool.guard()
            assertEquals(1, calls)
        }
    }

    @Test fun onlyWrapperFailuresConsumeTheFourHoldsAndSupersededGuardChainsStop() {
        Fixture().use { f ->
            val reason = "LIVE_BUY_NOT_OPENED_7948:MUTEX_BUSY_DEFERRED"
            var calls = 0
            var terminal: String? = null
            f.hold("MUTEX_BUSY_DEFERRED") {
                calls++
                terminal = TicketRetry8327.retryOrTerminal8327("CORE", f.attempt, reason)
                if (terminal != null) TicketRetry8327.onTerminal8327(f.attempt)
                false
            }
            while (f.pool.guards() > 0) {
                f.pool.guard()
                assertTrue("one active chain and at most one superseded successor", f.pool.guards() <= 2)
            }
            assertEquals(4, calls)
            assertEquals("MUTEX_BUSY_DEFERRED_RETRY_BUDGET_8327", terminal)
            assertEquals(0, TicketRetry8327.heldCount8327())
            assertEquals(4, TicketRetry8327.MAX_HOLDS_8327)
            assertEquals(90_000L, TicketRetry8327.HOLD_TTL_MS_8327)
        }
    }

    @Test fun reserveObservationAndTerminalBackoffCannotAcquireAPeriodicRetry() {
        Fixture().use { f ->
            f.hold("CURVE_RESERVES_STALE_DEFER_8174") { fail("reserve guard cannot call the wrapper"); false }
            assertEquals(0, f.pool.guards())
            assertEquals(1, TicketRetry8327.armedHolds8330(f.attempt))
            assertFalse(TicketRetry8327.triggerMatches8330("CURVE_RESERVES_STALE_DEFER_8174", TicketRetry8327.TRIGGER_GUARD_8330))
        }
        Fixture().use { f ->
            val reason = "LIVE_BUY_NOT_OPENED_7948:BUY_LEASE_BACKOFF_ENDS_TICKET_8545"
            assertEquals(reason, TicketRetry8327.retryOrTerminal8327("CORE", f.attempt, reason))
            assertEquals(0, TicketRetry8327.heldCount8327())
            assertEquals(0, f.pool.guards())
        }
    }

    @Test fun expiredOrTerminalHoldsCannotStartOrContinueAGuardChain() {
        Fixture().use { f ->
            var calls = 0
            f.hold("MUTEX_BUSY_DEFERRED") { calls++; false }
            TicketRetry8327.onTerminal8327(f.attempt)
            f.pool.guard()
            assertEquals(0, calls)
            assertEquals(0, f.pool.guards())
            val expired = TicketRetry8327.Hold8327("CORE", f.attempt, "MUTEX_BUSY_DEFERRED",
                System.currentTimeMillis() - TicketRetry8327.HOLD_TTL_MS_8327 - 1L, 1)
            map<TicketRetry8327.Hold8327>(TicketRetry8327, "held8327")[f.attempt] = expired
            TicketRetry8327.javaClass.getDeclaredMethod("scheduleGuard", TicketRetry8327.Hold8327::class.java)
                .apply { isAccessible = true }.invoke(TicketRetry8327, expired)
            assertEquals(0, f.pool.guards())
        }
    }

    @Test fun signedOrConfirmedAttemptIsNeverSentAgainOnARecurringGuard() {
        for (state in listOf(SignedTxLedger8085.State.SIGNED, SignedTxLedger8085.State.OUTCOME_UNKNOWN, SignedTxLedger8085.State.CONFIRMED)) {
            Fixture().use { f ->
                var calls = 0
                f.hold("MUTEX_BUSY_DEFERRED") { calls++; false }
                val now = System.currentTimeMillis()
                map<SignedTxLedger8085.Entry>(SignedTxLedger8085, "rows")[f.attempt] = SignedTxLedger8085.Entry(
                    f.attempt, "", "", f.mint, "BUY", 2L, "", f.attempt, "TEST", now, state, now)
                f.pool.guard()
                assertEquals(state.name, 0, calls)
                assertEquals(0, TicketRetry8327.heldCount8327())
                if (state != SignedTxLedger8085.State.CONFIRMED) {
                    assertSame("an unresolved signature retains its sealed/pending economic owner", f.ticket,
                        ExecutableOpenGate.ticketForAttempt(f.attempt))
                    assertFalse("no unexecuted terminal may be booked against a pending signed transaction", f.terminalRecorded())
                    assertFalse("only retry bookkeeping is retired", TicketRetry8327.hasResume8330(f.attempt))
                }
                f.pool.guard()
                assertEquals(0, f.pool.guards())
            }
        }
    }

    @Test fun anotherAttemptsSignatureDoesNotBorrowTheHeldAttemptsPendingExemption() {
        Fixture().use { f ->
            var calls = 0
            f.hold("MUTEX_BUSY_DEFERRED") { calls++; false }
            val now = System.currentTimeMillis()
            val signed = SignedTxLedger8085.Entry(f.attempt, "", "", f.mint, "BUY", 2L, "", "other-attempt",
                "TEST", now, SignedTxLedger8085.State.SIGNED, now)
            map<SignedTxLedger8085.Entry>(SignedTxLedger8085, "rows")[f.attempt] = signed
            f.pool.guard()
            assertEquals(0, calls)
            assertEquals(0, TicketRetry8327.heldCount8327())
            assertTrue("the stale unsigned hold still follows the existing terminal accounting", f.terminalRecorded())
            assertSame("the other attempt's signature remains untouched", signed, SignedTxLedger8085.unresolvedAttempt8198("other-attempt"))
        }
    }

    @Test fun stopRestartAndModeChangeFenceTheCapturedCallbackBeforeItsWrapperRuns() {
        for (change in listOf("stop", "restart", "mode")) Fixture().use { f ->
            var calls = 0
            f.hold("MUTEX_BUSY_DEFERRED") { calls++; false }
            when (change) {
                "stop" -> BotRuntimeController.beginStopping("test9304")
                "restart" -> {
                    BotRuntimeController.beginStopping("test9304")
                    BotRuntimeController.publishStopped(f.generation)
                    val next = BotRuntimeController.beginStart(paperMode = false, enabledTraders = "MEME")
                    BotRuntimeController.registerJob(next, "botLoop", f.loop)
                    BotRuntimeController.publishRunning(next)
                    assertNotEquals(f.generation, next)
                    assertTrue(BotRuntimeController.isLiveGeneration(next))
                }
                "mode" -> RuntimeModeAuthority.publishConfig(paperMode = true, autoTrade = true)
            }
            f.pool.guard()
            assertEquals(change, 0, calls)
            assertEquals(0, TicketRetry8327.heldCount8327())
            val why = if (change == "mode") "RUNTIME_MODE_CHANGED_9304" else "RUNTIME_STOPPED_OR_RESTARTED_9304"
            assertTrue(TicketRetry8327.suffix8327("CORE").contains(why))
            f.pool.guard()
            assertEquals(0, f.pool.guards())
        }
    }

    @Test fun stoppingAfterSigningRetiresRetriesWithoutFailingTheSignedOwner() {
        Fixture().use { f ->
            var calls = 0
            f.hold("MUTEX_BUSY_DEFERRED") { calls++; false }
            val now = System.currentTimeMillis()
            map<SignedTxLedger8085.Entry>(SignedTxLedger8085, "rows")[f.attempt] = SignedTxLedger8085.Entry(
                f.attempt, "", "", f.mint, "BUY", 2L, "", f.attempt, "TEST", now, SignedTxLedger8085.State.SIGNED, now)
            BotRuntimeController.beginStopping("test9304")
            f.pool.guard()
            assertEquals(0, calls)
            assertEquals(0, TicketRetry8327.heldCount8327())
            assertFalse(TicketRetry8327.hasResume8330(f.attempt))
            assertFalse(f.terminalRecorded())
            assertSame(f.ticket, ExecutableOpenGate.ticketForAttempt(f.attempt))
        }
    }

    @Test fun signatureProducedDuringResumeDoesNotRearmAnotherBuy() {
        Fixture().use { f ->
            var calls = 0
            f.hold("MUTEX_BUSY_DEFERRED") {
                calls++
                val now = System.currentTimeMillis()
                map<SignedTxLedger8085.Entry>(SignedTxLedger8085, "rows")[f.attempt] = SignedTxLedger8085.Entry(
                    f.attempt, "", "", f.mint, "BUY", 2L, "", f.attempt, "TEST", now, SignedTxLedger8085.State.SIGNED, now)
                false // Executor.unexecutedTicket leaves this exact signed owner with the reconciler.
            }
            f.pool.guard()
            assertEquals(1, calls)
            assertNull(TicketRetry8327.armedHolds8330(f.attempt))
            repeat(3) { TicketRetry8327.onMutexReleased8330(); f.pool.drain(); f.pool.guard() }
            assertEquals("the signed wrapper's false return grants no further dispatch", 1, calls)
            assertFalse(f.terminalRecorded())
            assertSame(f.ticket, ExecutableOpenGate.ticketForAttempt(f.attempt))
        }
    }

    @Test fun scopedGenerationSurvivesPreflightRestartAndIsRemovedEvenWhenTheWrapperThrows() {
        for (throws in listOf(false, true)) Fixture().use { f ->
            assertNull(TicketRetry8327.resumedGeneration9304())
            assertNull(TicketRetry8327.resumedRuntimeRefusal9304())
            f.hold("MUTEX_BUSY_DEFERRED") {
                assertEquals(f.generation, TicketRetry8327.resumedGeneration9304())
                assertNull(TicketRetry8327.resumedRuntimeRefusal9304())
                BotRuntimeController.beginStopping("preflight9304")
                BotRuntimeController.publishStopped(f.generation)
                val next = BotRuntimeController.beginStart(paperMode = false, enabledTraders = "MEME")
                BotRuntimeController.registerJob(next, "botLoop", f.loop)
                BotRuntimeController.publishRunning(next)
                assertTrue(BotRuntimeController.isLiveGeneration(next))
                assertEquals("the later runtime cannot replace the callback's generation", f.generation,
                    TicketRetry8327.resumedGeneration9304())
                assertEquals("RUNTIME_STOPPED_OR_RESTARTED_9304", TicketRetry8327.resumedRuntimeRefusal9304())
                if (throws) throw IllegalStateException("controlled wrapper exception")
                false
            }
            f.pool.guard()
            assertNull("scope cannot leak into the worker's next order", TicketRetry8327.resumedGeneration9304())
            assertNull(TicketRetry8327.resumedRuntimeRefusal9304())
        }
    }

    @Test fun currentNestedResumeScopeIsRestoredAfterTheInnerWrapperReturnsOrThrows() {
        Fixture().use { f ->
            val prior = TicketRetry8327.Resume8330("CORE", "outer9304", f.mint, System.currentTimeMillis()) { false }
            @Suppress("UNCHECKED_CAST")
            val scope = TicketRetry8327.javaClass.getDeclaredField("runningResume9304").apply { isAccessible = true }
                .get(TicketRetry8327) as ThreadLocal<TicketRetry8327.Resume8330?>
            for (throws in listOf(false, true)) {
                scope.set(prior)
                f.hold("MUTEX_BUSY_DEFERRED") {
                    assertNotSame(prior, scope.get())
                    if (throws) throw IllegalStateException("controlled nested wrapper exception")
                    false
                }
                f.pool.guard()
                assertSame(prior, scope.get())
                TicketRetry8327.onTerminal8327(f.attempt)
                scope.remove()
                while (f.pool.guards() > 0) f.pool.guard()
            }
        }
    }

    @Test fun coreRegistersOnlyValidatedLiveIntentAndUsesTheExistingFailureAndLearningPaths() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val v3 = source.substringAfter("    fun v3Buy(").substringBefore("\n    // ═")
        val live = v3.substringAfter("if (wallet == null)")
        val registration = live.indexOf("TicketRetry8327.registerResume8330(exactIntent6533.canonicalLane, effectiveAttemptId, ts.mint)")
        assertTrue(registration > live.indexOf("V3_LIVE_BUY_NO_WALLET_PREOPEN"))
        assertTrue(registration < live.indexOf("liveBuy("))
        assertTrue(v3.indexOf("exactIntent6533.mode !=") < v3.indexOf("registerResume8330"))
        assertTrue(v3.contains("v3Buy(ts, sealedSize7858, walletSol, sealedScore7858, v3Band, v3Confidence, wallet,"))
        assertTrue(v3.contains("effectiveFinalityPrechecked, effectiveAttemptId)"))
        val notOpened = v3.substringAfter("if (!openedByV3Buy4462) {").substringBefore("com.lifecyclebot.v3.V3EngineManager.recordEntry(")
        assertTrue(notOpened.contains("if (!isPaper) unexecutedTicket7948(exactIntent6533.canonicalLane, effectiveAttemptId,"))
        assertTrue(notOpened.contains("namedUnexecuted8252(ts.mint, \"LIVE_BUY_NOT_OPENED_7948\")"))
        assertTrue(notOpened.contains("return false"))
        assertEquals(1, Regex("registerResume8330\\(").findAll(v3).count())
        assertEquals(1, Regex("unexecutedTicket7948\\(").findAll(v3).count())
        val buy = source.substringAfter("    private fun liveBuyBody9574(").substringBefore("    // ── sell")
        assertTrue(buy.indexOf("val buyLeaseGeneration = liveBuyGeneration9304(ts.mint) ?: return false") in
            0 until buy.indexOf("val buyLease = ExecutionAttemptLease.acquire("))
        val send = source.substringAfter("    private fun buySend8085(").substringBefore("\n    /**")
        assertTrue(send.indexOf("TicketRetry8327.resumedRuntimeRefusal9304()") in
            0 until send.indexOf("SignedTxLedger8085.intend("))
        val catch = buy.substringAfter("} catch (e: Exception) {\n            val safe = security.sanitiseForLog")
        assertTrue(catch.indexOf("unresolvedAttempt8198(recoveredLiveAttemptId)?.signature") in
            0 until catch.indexOf("if (sentSig7733 == null && e is"))
    }

    @Test fun everyNativeBuyRouteUsesTheFinalWalletFenceAndPropagatesCancellationWithPriorSignatures() {
        val wallet = File("src/main/kotlin/com/lifecyclebot/network/SolanaWallet.kt").readText()
        val sign = wallet.substringAfter("    private fun signTracked8085(").substringBefore("    private fun guardDuplicate8085(")
        val fence = sign.indexOf("TicketRetry8327.resumedRuntimeRefusal9304()")
        assertTrue(sign.indexOf("guardDuplicate8085(intent, tx9852)") in 0 until fence)
        assertTrue(fence in 0 until sign.indexOf("val signed = signSerializedTransaction6649(tx9852)"))   // V5.0.9854 (R500): a live sell signs on the durable nonce
        assertTrue(sign.contains("if (intent?.side.equals(\"BUY\", true))"))
        assertTrue(sign.indexOf("val signed =") < sign.indexOf("SignedTxLedger8085.record("))
        val normal = wallet.substringAfter("    fun signAndSend(").substringBefore("    private fun signTracked8085(")
        val ultra = wallet.substringAfter("    private fun signAndExecuteUltra(").substringBefore("\n    private fun ")
        assertTrue(normal.contains("signTracked8085(txBase64, SignedTxLedger8085.consumeIntent(), nonce9852 = true)"))
        assertTrue(ultra.contains("signTracked8085(txBase64, SignedTxLedger8085.consumeIntent())"))
        val executor = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        for ((method, receipt) in listOf("tryMeteoraDbcBuy9119" to "submittedSig", "tryRaydiumBuy7325" to "submittedSig8397", "tryPumpPortalBuy" to "submittedSig8397")) {
            val body = executor.substringAfter("    private fun $method(").substringBefore("\n    private fun ")
            val cancellation = body.substringAfter("catch (e: com.lifecyclebot.engine.truth.LaunchSniper8748.DispatchRefused9043) {").substringBefore("} catch")
            assertTrue(method, cancellation.contains("$receipt?.let { throw SolanaWallet.SentButUnconfirmed7733(it, e) }"))
            assertTrue(method, cancellation.contains("throw e"))
            if (method != "tryRaydiumBuy7325") assertTrue(method, body.contains("wallet.signSendAndConfirm("))
            else assertTrue(body.contains("sendObserver8397 = { send ->"))
        }
    }
}
