package com.lifecyclebot

import android.app.Application
import android.content.Intent
import com.lifecyclebot.engine.BotService
import com.lifecyclebot.engine.ErrorLogger
import com.lifecyclebot.engine.ServiceWatchdog

/**
 * AATEApp — Application class
 * ═══════════════════════════════════════════════════════════════════════
 *
 * Initializes error logging BEFORE any Activity or Service starts.
 * Sets up a global uncaught exception handler to catch ALL crashes.
 * 
 * RESILIENCE STRATEGY:
 * - Log all crashes to ErrorLogger database
 * - For non-fatal exceptions (ConcurrentModification, NullPointer in background),
 *   attempt to continue without crashing
 * - Schedule service restart if bot was running
 * - WorkManager watchdog for reliable service monitoring
 */
class AATEApp : Application() {

    companion object {
        // V5.9.104: global app context accessor for static utilities
        // (MarketsLiveExecutor, etc.) that need to load BotConfig.
        @Volatile private var _appCtx: android.content.Context? = null
        private val visibleActivities6487 = java.util.concurrent.atomic.AtomicInteger(0)
        fun appContextOrNull(): android.content.Context? = _appCtx
        fun isAnyActivityVisible6487(): Boolean = visibleActivities6487.get() > 0

        /**
         * V5.0.7109 — when the app last had NO visible activity.
         *
         * V5.0.7049 correctly diagnosed that Choreographer frame gaps were
         * timing how long the operator spent in another app, and gated the
         * accounting on isAnyActivityVisible6487(). But that question is asked
         * in the frame callback — which by definition only runs once a frame
         * ARRIVES, and a frame only arrives once the app is visible again. So
         * the gate is evaluated at the END of the gap it is meant to classify,
         * and always sees `true`.
         *
         * The device proves it: MAIN_UI_STOP_INACTIVATED_6300 = 7 background
         * cycles, and FRAME_GAP_WHILE_UI_NOT_VISIBLE_7049 = 0. The label 7049
         * added has never once fired, while maxFrameGap reports 41,791ms.
         *
         * A gap has to be judged over its DURATION, not at its end. This stamp
         * lets the collector ask the only question that answers that: was the
         * app invisible at any point inside this window.
         */
        @Volatile private var lastInvisibleAtMs7109: Long = 0L
        fun lastInvisibleAtMs7109(): Long = lastInvisibleAtMs7109
    }

    override fun onCreate() {
        super.onCreate()
        _appCtx = applicationContext
        com.lifecyclebot.engine.CompilerPriority9726.raise9726()   // V5.0.9726 — first, in the lab process too
        // V5.0.8906 — the lab process (LabProcess8906, android:process=":lab8906") runs offline exports on its own heap: it
        // must not sweep, mark a process start, apply a learning reset, start the memory guard, open the journal or the bot.
        if (com.lifecyclebot.engine.LabProcess8906.isLabProcess8906(this)) return
        // V5.0.8866 — a raw heap dump a killed process left in the private cache holds the wallet's keys: deleted first.
        try { com.lifecyclebot.engine.HeapMap8866.sweep8866(this) } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.CpuSample8892.sweep8892(this) } catch (_: Throwable) {}   // V5.0.8892
        try { com.lifecyclebot.engine.HotFrames9031.start9031() } catch (_: Throwable) {}   // V5.0.9031 — the running-code sampler
        try { com.lifecyclebot.network.CachedDns9157.warm9798(filesDir) } catch (_: Throwable) {}   // V5.0.9798 — last run's hosts, refreshed now
        // V5.0.7717 — load the previous process's crash verdict first, so a
        // startup crash in the last run keeps optional doctrine layers off in
        // this one and the report can print the trace.
        try {
            com.lifecyclebot.engine.truth.StartupCrashGuard7717.markProcessStart(this, com.lifecyclebot.BuildConfig.VERSION_NAME)
        } catch (_: Throwable) {}
        // V5.0.6487 — this is a per-process prompt latch, not durable consent.
        // Clearing here lets every fresh process remind the operator until Android
        // confirms unrestricted battery access; service restarts in this process do not spam.
        try {
            getSharedPreferences(BotService.RUNTIME_PREFS, MODE_PRIVATE).edit()
                .putBoolean("battery_opt_prompted_session", false).apply()
        } catch (_: Throwable) {}
        
        // Initialize ErrorLogger FIRST - before anything else
        try {
            ErrorLogger.init(this)
            ErrorLogger.info("App", "Application onCreate - ErrorLogger initialized")
        } catch (e: Exception) {
            android.util.Log.e("AATEApp", "Failed to init ErrorLogger: ${e.message}", e)
        }

        // V5.0.7781 — finish an operator "reset all learning" before any
        // learner reloads its store, so a reset really starts from zero.
        try { com.lifecyclebot.engine.truth.LearningResetSweep7781.applyPendingAtBoot(this) } catch (_: Throwable) {}
        // V5.0.7977 — heap watch: trim the learning caches before Android's heap limit.
        try { com.lifecyclebot.engine.MemoryGuard7977.start7977() } catch (_: Throwable) {}

        // V5.9.431 — Initialize TradeHistoryStore EARLY so the journal starts
        // logging immediately regardless of whether the bot is running or the
        // user opens JournalActivity before MainActivity. Prior to this, the
        // SQLite store only initialized inside BotService.startBot() (line
        // 389) and MainActivity.onCreate, which meant any trade recorded
        // before those ran was silently dropped by the null ioHandler, and a
        // user opening Journal while the bot was OFF saw an empty list.
        try {
            com.lifecyclebot.engine.TradeHistoryStore.init(this)
            ErrorLogger.info("App", "TradeHistoryStore initialized — journal persistence active")
        } catch (e: Exception) {
            ErrorLogger.error("App", "TradeHistoryStore init failed: ${e.message}", e)
        }

        // Delayed, bounded local diagnostic capture; no main-thread IO or remote opt-in at startup.
        try { com.lifecyclebot.engine.AutoDiagnostics9302.start(applicationContext) } catch (_: Exception) {}

        // V5.0.6684 — one durable adaptive-control-plane lifecycle.
        // Non-blocking/idempotent: Lab, Sentience, SSI and lane re-proof remain
        // alive even if BotService is split/refactored again.
        try {
            com.lifecyclebot.engine.AdaptiveIntelligenceRuntime6684.start(applicationContext)
            ErrorLogger.info("App", "AdaptiveIntelligenceRuntime6684 started")
        } catch (e: Throwable) {
            ErrorLogger.warn("App", "AdaptiveIntelligenceRuntime6684 start failed: ${e.message}")
        }

        // V5.0.8527 — encrypted Treasury prefs may wait for Android Keystore
        // for multiple seconds. An emulator ANR captured the UI thread inside
        // TreasuryManager.restore -> EncryptedSharedPreferences -> KeyStore.get.
        // Bind persistence immediately, but perform the actual restore off-main.
        // BotService.startBot calls restore again on its worker and joins the
        // same single-flight restore before trading; no treasury snapshot is lost.
        try {
            com.lifecyclebot.engine.TreasuryManager.restoreAsync8527(applicationContext)
            ErrorLogger.info("App", "TreasuryManager background restore scheduled — treasury persistence active")
        } catch (e: Exception) {
            ErrorLogger.error("App", "TreasuryManager restore scheduling failed: ${e.message}", e)
        }

        // V5.0.6405 §1+§2 — CRASH-SAFE PORTFOLIO STORE.
        // Attach the SQLite WAL-backed portfolio store early so every
        // buy/sell verify event and canonical position upsert lands in
        // an ACID transaction from the very first tick. Attach is
        // idempotent — subsequent starts are no-ops.
        try {
            com.lifecyclebot.engine.truth.PortfolioStore6405.attach(this)
            ErrorLogger.info("App", "PortfolioStore6405 attached — SQLite WAL portfolio persistence active")
        } catch (e: Exception) {
            ErrorLogger.error("App", "PortfolioStore6405 attach failed: ${e.message}", e)
        }

        // V5.0.6437 P1 — IDEMPOTENCY KEY STORE (SQLite WAL, ACID).
        // Persists BUY:runId:positionId and SELL:runId:positionId:generation
        // keys so a mid-transaction process restart cannot resubmit a live
        // order. Attach is idempotent.
        try {
            com.lifecyclebot.engine.truth.IdempotencyKeyStore6437.attach(this)
            ErrorLogger.info("App", "IdempotencyKeyStore6437 attached — idempotency-key persistence active")
        } catch (e: Exception) {
            ErrorLogger.error("App", "IdempotencyKeyStore6437 attach failed: ${e.message}", e)
        }

        // V5.0.6504 §1 — FILL LOT LEDGER (SQLite WAL, ACID).
        // Immutable canonical (mint, lotId, side, qty_token_raw, lamports,
        // finalized) rows. Position qty = Σ finalized BUY − Σ finalized SELL.
        // Feeds §10 realized-PnL rebuild + §1 auto-repair on
        // QTY_DIVERGES_FROM_CANONICAL. Attach is idempotent.
        try {
            com.lifecyclebot.engine.truth.FillLotLedger6504.attach(this)
            ErrorLogger.info("App", "FillLotLedger6504 attached — immutable fill lot ledger active")
        } catch (e: Exception) {
            ErrorLogger.error("App", "FillLotLedger6504 attach failed: ${e.message}", e)
        }

        // V5.0.6439 — CAPITAL PRESERVATION CREED + PAPER↔LIVE PARITY.
        // Log the creed constants and the mandatory-parity artefact list at
        // boot so the operator's next dump shows what the bot is aiming for
        // and which learners MUST survive a paper→live flip.
        try {
            ErrorLogger.info(
                "App",
                "CapitalPreservationCreed6439: ${com.lifecyclebot.engine.truth.CapitalPreservationCreed6439.statusLine()}",
            )
            com.lifecyclebot.engine.truth.PaperLiveParityCreed6439.logCreed()
            // V5.0.6988 — and then actually check it. logCreed only ever
            // printed the hardcoded artefact list; verify6988 runs a real
            // census of the mode-keyed learners and names any whose learning
            // would not survive the paper→live flip.
            com.lifecyclebot.engine.truth.PaperLiveParityCreed6439.verify6988()
        } catch (e: Exception) {
            ErrorLogger.warn("App", "Creed emit failed: ${e.message}")
        }

        // V5.0.6439 — FEE WALLET DIVERGENCE CHECK.
        // Operator complaint: "live trading transaction fees still aren't
        // being sent to the two coded wallets. They should send on every
        // transaction. They don't send EVER!" Log the current live wallet
        // self-address vs the two hard-coded fee wallets so a self-loop
        // (fee wallet == self, which V5.9.1504 silently redirects) is
        // visible at boot.
        try {
            val selfPk = try {
                com.lifecyclebot.engine.WalletManager.getWallet()?.publicKeyB58 ?: "no_wallet"
            } catch (_: Throwable) { "wallet_error" }
            ErrorLogger.info(
                "App",
                "FEE_WALLET_DIVERGENCE_CHECK_6439 self=$selfPk fw1=A8QPQrPwoc7kxhemPxoUQev67bwA5kVUAuiyU8Vxkkpd fw2=82CAPB9HxXKZK97C12pqkWcjvnkbpMLCg2Ex2hPrhygA",
            )
            com.lifecyclebot.engine.ForensicLogger.lifecycle(
                "FEE_WALLET_DIVERGENCE_CHECK_6439",
                "self=$selfPk selfEqualsFw1=${selfPk.equals("A8QPQrPwoc7kxhemPxoUQev67bwA5kVUAuiyU8Vxkkpd", false)} selfEqualsFw2=${selfPk.equals("82CAPB9HxXKZK97C12pqkWcjvnkbpMLCg2Ex2hPrhygA", false)}",
            )
        } catch (e: Exception) {
            ErrorLogger.warn("App", "FEE_WALLET_DIVERGENCE_CHECK_6439 failed: ${e.message}")
        }

        // V5.0.6441 §11 — STARTUP INVARIANT GATE. Close the gate at boot
        // so scanner + learner outcome ingestion are deferred until the
        // canonical position/account reconstruction has finished. We open
        // the gate immediately after portfolio + idempotency store attach
        // (both of which are the reconstruction inputs). A 30s auto-open
        // fallback protects against a bug halting the bot forever.
        try {
            com.lifecyclebot.engine.truth.StartupInvariantGate6441.markReconstructing()
            // Reconstruction inputs already attached above (PortfolioStore +
            // IdempotencyKeyStore). Emit the reconstruction-complete signal
            // now — any future migration that reads events from the ledger
            // and rebuilds CanonicalPositionAuthority6441 will slot in
            // between these two calls.
            com.lifecyclebot.engine.truth.StartupInvariantGate6441.markReconstructionComplete()
        } catch (e: Exception) {
            ErrorLogger.warn("App", "StartupInvariantGate6441 setup failed: ${e.message}")
        }

        // V5.0.6405 §3 — RESTART REPLAY. Rehydrate the in-memory
        // CheckpointRecoveryAuthority6405 from the ACID portfolio
        // store so restarts pick up open positions from the durable
        // ledger (not SharedPreferences). Then run replay() which
        // retires terminal-with-zero-remaining rows and surfaces
        // TERMINAL_WITH_NONZERO_REMAINING integrity violations.
        // Runs on a background thread — SQLite IO must not block main.
        //
        // V5.0.6405 hotfix — delay 3s so the first Activity frame
        // paints before we compete with the UI thread for SQLite
        // open. Operator ANR snapshot showed MainActivity.onCreate
        // as the top blocking site; keep the boot-critical path
        // free of any DB IO the UI doesn't need immediately.
        Thread({
            try { Thread.sleep(3_000L) } catch (_: InterruptedException) { return@Thread }
            try {
                val open = com.lifecyclebot.engine.truth.PortfolioStore6405.openPositions()
                open.forEach { p ->
                    com.lifecyclebot.engine.truth.CheckpointRecoveryAuthority6405.upsert(
                        com.lifecyclebot.engine.truth.CheckpointRecoveryAuthority6405.OpenPosition(
                            wallet = p.wallet,
                            mint = p.mint,
                            positionGeneration = p.positionGeneration,
                            entryRaw = p.entryRaw,
                            soldRaw = p.soldRaw,
                            entryLamports = p.entryLamports,
                            isPaper = p.isPaper,
                        ),
                    )
                    if (p.positionGeneration > 0L) {
                        com.lifecyclebot.engine.truth.PositionGenerationBridge6405
                            .set(p.mint, p.positionGeneration)
                        com.lifecyclebot.engine.truth.DecimalIntegrityAuthority6405
                            .recordEntryRaw(p.mint, p.positionGeneration, p.entryRaw)
                        if (p.soldRaw.signum() > 0) {
                            com.lifecyclebot.engine.truth.DecimalIntegrityAuthority6405
                                .recordSoldRaw(p.mint, p.positionGeneration, p.soldRaw)
                        }
                    }
                }
                val report = com.lifecyclebot.engine.truth.CheckpointRecoveryAuthority6405.replay()
                ErrorLogger.info(
                    "App",
                    "CheckpointRecoveryAuthority6405 replay complete: " +
                        "restored=${open.size} kept=${report.kept} retired=${report.retired} " +
                        "violations=${report.integrityViolations.size}",
                )
                report.integrityViolations.take(5).forEach { v ->
                    ErrorLogger.warn("App", "6405 replay integrity violation: $v")
                }
            } catch (e: Throwable) {
                ErrorLogger.warn("App", "PortfolioStore6405 restart replay failed: ${e.message}")
            }
        }, "6405-restart-replay").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()

        // V5.0.6405 §15 — PORTFOLIO INVARIANT RUNNER.
        // Every 30s, verify open positions against I1..I4 so I3
        // (over-sold) violations surface in the operator dashboard
        // immediately rather than at end-of-tick reconciliation.
        //
        // V5.0.6405 §A — CLEAN CYCLE BRIDGE.
        // Each clean pass advances the CanonicalLedgerParityHold6387
        // counter. After 5 consecutive clean cycles (2m30s of stable
        // invariants) the hold auto-releases. The 6387 hold latch was
        // never wired to a real reconciler; the 6405 invariant runner
        // IS a real reconciler over the ACID portfolio store, so it
        // takes ownership of the clean-cycle signal here.
        Thread({
            try { Thread.sleep(60_000L) } catch (_: InterruptedException) { return@Thread }
            while (!Thread.currentThread().isInterrupted) {
                try {
                    val open = com.lifecyclebot.engine.truth.CheckpointRecoveryAuthority6405
                        .openPositions()
                    val report = com.lifecyclebot.engine.truth.PortfolioInvariants6405
                        .verify(open)
                    if (report.allPass) {
                        try {
                            com.lifecyclebot.engine.truth.CanonicalLedgerParityHold6387
                                .onCleanCycle()
                            // Once the ledger hold has cleared its clean-cycle bar
                            // (proven by isActive()==false), the price-identity
                            // validation guarantee is also satisfied by §5+§6, so
                            // release the false-profit-trigger hold too. Otherwise
                            // it stays permanently active (its disable() never
                            // fires from anywhere in the codebase).
                            if (!com.lifecyclebot.engine.truth.CanonicalLedgerParityHold6387
                                    .isActive() &&
                                com.lifecyclebot.engine.truth.FalseProfitTriggerHold6387
                                    .isActive()
                            ) {
                                com.lifecyclebot.engine.truth.FalseProfitTriggerHold6387
                                    .disable()
                                com.lifecyclebot.engine.ForensicLogger.lifecycle(
                                    "FALSE_PROFIT_TRIGGER_HOLD_RELEASED_6405",
                                    "reason=ledger_parity_hold_clean_gate=passed " +
                                        "price_identity=§5+§6_authorities_active",
                                )
                            }
                        } catch (_: Throwable) {}
                    } else {
                        report.violations.take(3).forEach { v ->
                            ErrorLogger.warn("App", "6405 invariant violation: $v")
                        }
                        try {
                            com.lifecyclebot.engine.truth.CanonicalLedgerParityHold6387
                                .onInvariantFailure(report.violations.first())
                        } catch (_: Throwable) {}
                    }
                } catch (_: Throwable) {}
                try { Thread.sleep(30_000L) } catch (_: InterruptedException) { break }
            }
        }, "6405-invariant-runner").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()

        // V5.9.14: Initialize SymbolicContext — loads persisted mood/edge state
        try {
            com.lifecyclebot.engine.SymbolicContext.init(this)
            ErrorLogger.info("App", "SymbolicContext restored: ${com.lifecyclebot.engine.SymbolicContext.getDiagnostics()}")
        } catch (e: Exception) {
            ErrorLogger.error("App", "SymbolicContext init failed: ${e.message}", e)
        }

        // V5.9.19: AUTO-RECOVERY from paper-wallet inflation bug (V5.9.18 regression).
        // If a user's persisted paper wallet is absurdly high (> 10000 SOL) we reset
        // it to the default 11.76 SOL on boot. Without this, the inflated state
        // triggers hundreds of oversized positions and long startup hangs/black
        // screens on relaunch. Learning state is preserved; only cash resets.
        try {
            val paperPrefs = getSharedPreferences("bot_paper_wallet", MODE_PRIVATE)
            val persistedSol = paperPrefs.getFloat("paper_wallet_sol", 11.7647f).toDouble()
            if (persistedSol > 10_000.0) {
                val freshSol = 11.7647f
                paperPrefs.edit().putFloat("paper_wallet_sol", freshSol).apply()
                ErrorLogger.warn("App",
                    "🧯 Paper wallet auto-reset: was ${"%.2f".format(persistedSol)} SOL " +
                    "(inflated by pre-V5.9.18 bug) → reset to $freshSol SOL. Learning preserved.")
                // Also wipe the fluid learning simulated balance so it doesn't re-inflate.
                try { getSharedPreferences("fluid_learning", MODE_PRIVATE)
                    .edit().remove("simulatedBalanceSol").remove("simulatedPeakSol").apply() } catch (_: Exception) {}
                // And clear any persisted positions (they reference the inflated wallet).
                try { getSharedPreferences("position_persistence_v1", MODE_PRIVATE)
                    .edit().clear().apply() } catch (_: Exception) {}
            }
        } catch (e: Exception) {
            ErrorLogger.error("App", "Paper wallet recovery check failed: ${e.message}", e)
        }
        
        // V5.9.999b — SharedPreferences PREWARM.
        //
        // Operator ANR dump V5.9.999 showed 758 ms freezes on
        // CurrencyManager.selectedCurrency and similar SP reads from the
        // UI thread. SharedPreferencesImpl loads its XML file lazily via
        // awaitLoadedLocked() on first read — that load is what was
        // blocking. Trigger every hot-path SP file on a background thread
        // NOW so the disk parse is done before any Activity reads them.
        // Each getSharedPreferences().all forces the load to finish.
        Thread({
            val files = listOf(
                "currency_prefs",
                "bot_paper_wallet",
                "fluid_learning",
                "position_persistence_v1",
                BotService.RUNTIME_PREFS,
            )
            for (f in files) {
                try { getSharedPreferences(f, MODE_PRIVATE).all }
                catch (_: Throwable) {}
            }
        }, "SP-prewarm").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()

        // Set up global uncaught exception handler
        setupCrashHandler()
        // V5.0.9268 — a bot meant to run that has decided nothing for 10 min restarts itself like a crash (StallSentinel9268)
        try { com.lifecyclebot.engine.StallSentinel9268.start9268(this) } catch (_: Throwable) {}
        // V5.0.9989 (R633) — the bot stays a foreground service: the process's own importance is read every 10 s and a loss is put back
        try { com.lifecyclebot.engine.FgsGuard9990.start9990(this) } catch (_: Throwable) {}

        // V5.9.1153 — 24/7 runtime contract guard.
        // Activity navigation/backgrounding must never imply bot stop. If all
        // AATE activities stop while the bot was intended to run, renew watchdog
        // alarms and re-kick BotService if the runtime is inactive.
        installBackgroundRuntimeGuard()
        
        // V5.9.913 — RESURRECTION-IN-APPLICATION-ONCREATE.
        //
        // Previous code only scheduled the 15-minute periodic WorkManager
        // watchdog when the app process re-launched after a kill. That
        // meant after an OS kill, the bot stayed dead for up to 15 MINUTES
        // even though the app process is already alive at this moment —
        // we should restart the service NOW.
        //
        // Additionally, Application.onCreate is one of the few places we
        // CAN start a foreground service from a background context with
        // confidence — it runs on the system's app-launch path, which is
        // exempt from background FGS restrictions.
        //
        // Strategy:
        //   1. Check wasRunning && !manualStop (existing condition).
        //   2. Schedule the WorkManager watchdog (existing).
        //   3. ALSO immediately start the service via startForegroundService.
        //   4. If the direct start throws, fall back to a 1s setAlarmClock
        //      (same trick used by WatchdogWorker — bypasses bg restrictions).
        try {
            val prefs = getSharedPreferences(BotService.RUNTIME_PREFS, MODE_PRIVATE)
            val wasRunning = prefs.getBoolean(BotService.KEY_WAS_RUNNING_BEFORE_SHUTDOWN, false)
            val manualStop = prefs.getBoolean(BotService.KEY_MANUAL_STOP_REQUESTED, false)
            if (wasRunning && !manualStop) {
                ServiceWatchdog.schedule(this)
                ErrorLogger.info("App", "ServiceWatchdog scheduled (bot was running)")

                // V5.9.913 — immediately resurrect the BotService rather than
                // waiting 15 minutes for the first WorkManager check.
                val startIntent = android.content.Intent(this, BotService::class.java).apply {
                    action = BotService.ACTION_START
                }
                var directOk = false
                try {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                        startForegroundService(startIntent)
                    } else {
                        startService(startIntent)
                    }
                    directOk = true
                    ErrorLogger.info("App", "BotService resurrected via direct startForegroundService")
                } catch (fgsBlocked: Throwable) {
                    ErrorLogger.warn(
                        "App",
                        "Direct FGS start from onCreate failed (${fgsBlocked.javaClass.simpleName}: ${fgsBlocked.message}) — falling through to AlarmClock"
                    )
                }
                if (!directOk) {
                    try {
                        val am = getSystemService(android.app.AlarmManager::class.java)
                        if (am != null) {
                            val pi = android.app.PendingIntent.getService(
                                this, 9902, startIntent,
                                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
                            )
                            val showPi = android.app.PendingIntent.getActivity(
                                this, 9903,
                                android.content.Intent(this, com.lifecyclebot.ui.MainActivity::class.java),
                                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
                            )
                            am.setAlarmClock(
                                android.app.AlarmManager.AlarmClockInfo(
                                    System.currentTimeMillis() + 1_000L, showPi
                                ),
                                pi
                            )
                            ErrorLogger.info("App", "BotService resurrection scheduled via 1s AlarmClock fallback")
                        }
                    } catch (e: Throwable) {
                        ErrorLogger.error("App", "Resurrection AlarmClock fallback failed: ${e.message}", e)
                    }
                }
            }
        } catch (e: Exception) {
            ErrorLogger.error("App", "Failed to schedule watchdog: ${e.message}", e)
        }
        
        try { com.lifecyclebot.engine.CompiledAhead9765.start(this, com.lifecyclebot.BuildConfig.VERSION_NAME) } catch (_: Throwable) {}   // V5.0.9765
        ErrorLogger.info("App", "AATE Application started successfully")
    }
    
    private fun installBackgroundRuntimeGuard() {
        try {
            registerActivityLifecycleCallbacks(object : android.app.Application.ActivityLifecycleCallbacks {
                private val bgHandler = android.os.Handler(android.os.Looper.getMainLooper())
                private val backgroundCheck = Runnable { verifyRuntimeAfterBackground("activity_background") }

                override fun onActivityStarted(activity: android.app.Activity) {
                    visibleActivities6487.incrementAndGet()
                    bgHandler.removeCallbacks(backgroundCheck)
                }

                override fun onActivityStopped(activity: android.app.Activity) {
                    val remaining = visibleActivities6487.updateAndGet { if (it > 0) it - 1 else 0 }
                    // V5.0.7109 — stamp the moment the app has nothing visible,
                    // BEFORE the delayed background-check below, because the
                    // Choreographer stops receiving vsync from right here. This
                    // is the instant a frame gap starts accruing for a reason
                    // that is not a main-thread stall.
                    if (remaining == 0) lastInvisibleAtMs7109 = System.currentTimeMillis()
                    if (remaining == 0) {
                        // Delay one beat so in-app Activity transitions (Main -> Pipeline,
                        // Main -> Journal, etc.) can start the next Activity without being
                        // misclassified as app background.
                        bgHandler.removeCallbacks(backgroundCheck)
                        bgHandler.postDelayed(backgroundCheck, 2_500L)
                    }
                }

                override fun onActivityCreated(activity: android.app.Activity, savedInstanceState: android.os.Bundle?) {
                    com.lifecyclebot.engine.ActivityCensus8865.noteCreated8865(activity.javaClass.simpleName)   // V5.0.8865
                }
                override fun onActivityResumed(activity: android.app.Activity) {}
                override fun onActivityPaused(activity: android.app.Activity) {}
                override fun onActivitySaveInstanceState(activity: android.app.Activity, outState: android.os.Bundle) {}
                override fun onActivityDestroyed(activity: android.app.Activity) {
                    com.lifecyclebot.engine.ActivityCensus8865.noteDestroyed8865(activity.javaClass.simpleName)   // V5.0.8865
                }
            })
            ErrorLogger.info("App", "Background runtime guard installed")
        } catch (e: Throwable) {
            ErrorLogger.warn("App", "Background runtime guard install failed: ${e.message}")
        }
    }

    private fun verifyRuntimeAfterBackground(reason: String) {
        try {
            val prefs = getSharedPreferences(BotService.RUNTIME_PREFS, MODE_PRIVATE)
            val wasRunning = prefs.getBoolean(BotService.KEY_WAS_RUNNING_BEFORE_SHUTDOWN, false)
            val manualStop = prefs.getBoolean(BotService.KEY_MANUAL_STOP_REQUESTED, false)
            val runtimeActive = try { BotService.isRuntimeActive() } catch (_: Throwable) { false }
            val runtimeHealthy = try { BotService.isBackgroundRuntimeHealthy6487() } catch (_: Throwable) { false }
            val intendedToRun = wasRunning || runtimeActive
            if (!intendedToRun || manualStop) return

            if (runtimeActive && !wasRunning) {
                // Repair stale intent state. Runtime truth says the bot is active,
                // therefore future OS kills/background restarts must treat it as
                // intended-to-run unless the user explicitly stops it.
                try {
                    prefs.edit()
                        .putBoolean(BotService.KEY_WAS_RUNNING_BEFORE_SHUTDOWN, true)
                        .putBoolean(BotService.KEY_MANUAL_STOP_REQUESTED, false)
                        .apply()
                } catch (_: Throwable) {}
            }

            // Renew both watchdog layers while the app goes background. This is a
            // preserve-only path: it never sends ACTION_STOP and never mutates the
            // manual-stop latch.
            try { ServiceWatchdog.schedule(this) } catch (_: Throwable) {}
            try { ServiceWatchdog.scheduleAlarm(this) } catch (_: Throwable) {}

            if (runtimeActive && runtimeHealthy) {
                ErrorLogger.info("App", "Background guard: runtime healthy; keepalive renewed ($reason)")
                return
            }

            val recoveryAction = if (runtimeActive) BotService.ACTION_LOOP_HEARTBEAT else BotService.ACTION_START
            ErrorLogger.warn("App", "Background guard: intended runtime unhealthy; action=$recoveryAction active=$runtimeActive healthy=$runtimeHealthy ($reason)")
            val startIntent = Intent(this, BotService::class.java).apply {
                action = recoveryAction
                putExtra(BotService.EXTRA_USER_REQUESTED, false)
            }
            var directOk = false
            try {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) startForegroundService(startIntent)
                else startService(startIntent)
                directOk = true
                ErrorLogger.info("App", "Background guard: BotService startForegroundService issued")
            } catch (fgsBlocked: Throwable) {
                ErrorLogger.warn("App", "Background guard direct FGS start failed (${fgsBlocked.javaClass.simpleName}: ${fgsBlocked.message}) — scheduling AlarmClock")
            }
            if (!directOk) scheduleStartAlarm(startIntent, requestCode = 9913, showCode = 9914, delayMs = 1_000L, label = "background_guard")
        } catch (e: Throwable) {
            ErrorLogger.warn("App", "Background runtime verification failed: ${e.message}")
        }
    }

    private fun scheduleStartAlarm(
        startIntent: Intent,
        requestCode: Int,
        showCode: Int,
        delayMs: Long,
        label: String,
    ) {
        try {
            val am = getSystemService(android.app.AlarmManager::class.java) ?: return
            val pi = android.app.PendingIntent.getService(
                this, requestCode, startIntent,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
            )
            val showPi = android.app.PendingIntent.getActivity(
                this, showCode,
                Intent(this, com.lifecyclebot.ui.MainActivity::class.java),
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
            )
            am.setAlarmClock(
                android.app.AlarmManager.AlarmClockInfo(System.currentTimeMillis() + delayMs, showPi),
                pi
            )
            ErrorLogger.info("App", "BotService ACTION_START scheduled via AlarmClock ($label delayMs=$delayMs)")
        } catch (e: Throwable) {
            ErrorLogger.error("App", "AlarmClock start scheduling failed ($label): ${e.message}", e)
        }
    }

    private fun setupCrashHandler() {
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            // V5.0.7717 — synchronous record before anything else: prefs with
            // commit() and files/last_crash_7717.txt. ErrorLogger below is
            // asynchronous and the default handler kills the process in
            // milliseconds, which is how 5.0.7715's crash was never readable.
            try {
                com.lifecyclebot.engine.truth.StartupCrashGuard7717.recordCrash(
                    this, thread, throwable, com.lifecyclebot.BuildConfig.VERSION_NAME,
                )
            } catch (_: Throwable) {}
            try {
                // Log the crash to our database
                ErrorLogger.crash(
                    "CRASH",
                    "UNCAUGHT EXCEPTION in thread '${thread.name}': ${throwable.javaClass.simpleName}: ${throwable.message}",
                    throwable
                )
                
                // Also log to Android's logcat
                android.util.Log.e("AATEApp", "=== UNCAUGHT CRASH ===", throwable)
                android.util.Log.e("AATEApp", "Thread: ${thread.name}")
                android.util.Log.e("AATEApp", "Exception: ${throwable.javaClass.name}")
                android.util.Log.e("AATEApp", "Message: ${throwable.message}")
                android.util.Log.e("AATEApp", "Stack trace:")
                throwable.printStackTrace()
                
                // Log the cause chain
                var cause = throwable.cause
                var depth = 0
                while (cause != null && depth < 5) {
                    ErrorLogger.error(
                        "CRASH",
                        "Caused by [${depth}]: ${cause.javaClass.simpleName}: ${cause.message}",
                        cause
                    )
                    android.util.Log.e("AATEApp", "Caused by: ${cause.javaClass.name}: ${cause.message}")
                    cause = cause.cause
                    depth++
                }
                
                // Check if this is a recoverable exception in a background thread
                val isBackgroundThread = thread.name.contains("Dispatcher") || 
                                        thread.name.contains("worker") ||
                                        thread.name.contains("pool")
                val isRecoverable = isRecoverableException(throwable)
                
                if (isBackgroundThread && isRecoverable) {
                    ErrorLogger.warn("CRASH", "Recoverable exception in background thread - attempting to continue")
                    android.util.Log.w("AATEApp", "Recoverable exception - NOT crashing app")
                    
                    // Schedule service restart if bot was supposed to be running
                    scheduleServiceRestart(force = false)
                    
                    // Don't call default handler - swallow the exception
                    return@setDefaultUncaughtExceptionHandler
                }
                
            } catch (e: Exception) {
                // If even logging fails, at least print to logcat
                android.util.Log.e("AATEApp", "Failed to log crash: ${e.message}")
                android.util.Log.e("AATEApp", "Original crash: ${throwable.message}", throwable)
            }
            
            // Fatal process crash: if the bot was supposed to be running, schedule
            // resurrection BEFORE delegating to Android's default crash handler. A main
            // thread UI crash kills the whole process, so a live loop right now is not
            // enough — it will be gone in milliseconds.
            // V5.0.7719 — a startup crash is not resurrected: the restart is
            // what re-crashed the process on the login screen.
            val crashLoop7719 = try { com.lifecyclebot.engine.truth.StartupCrashGuard7717.inCrashLoop() } catch (_: Throwable) { false }
            if (!crashLoop7719) try { scheduleServiceRestart(force = true) } catch (_: Throwable) {}

            // Call the default handler to show the crash dialog / terminate
            defaultHandler?.uncaughtException(thread, throwable)
        }
        
        ErrorLogger.info("App", "Global crash handler installed with recovery support")
    }
    
    /**
     * Determines if an exception is recoverable (shouldn't crash the app)
     */
    private fun isRecoverableException(throwable: Throwable): Boolean {
        val exceptionName = throwable.javaClass.simpleName
        val message = throwable.message ?: ""
        
        // List of exceptions that are recoverable in background threads
        val recoverableExceptions = listOf(
            "ConcurrentModificationException",
            "IndexOutOfBoundsException",
            "NoSuchElementException",
            "IllegalStateException",
            "NullPointerException",
            "NumberFormatException",
            "JSONException",
            "SocketTimeoutException",
            "UnknownHostException",
            "IOException",
            "SSLException",
        )
        
        // Check the exception and its cause chain
        var current: Throwable? = throwable
        var depth = 0
        while (current != null && depth < 5) {
            if (recoverableExceptions.any { current!!.javaClass.simpleName.contains(it) }) {
                return true
            }
            current = current.cause
            depth++
        }
        
        return false
    }
    
    /**
     * Schedules a service restart if the bot was running
     */
    private fun scheduleServiceRestart(force: Boolean = false) {
        try {
            val prefs = getSharedPreferences(BotService.RUNTIME_PREFS, MODE_PRIVATE)
            val wasRunning = prefs.getBoolean(BotService.KEY_WAS_RUNNING_BEFORE_SHUTDOWN, false)
            val manualStop = prefs.getBoolean(BotService.KEY_MANUAL_STOP_REQUESTED, false)

            // V5.9.1074 — fatal UI/process crashes must schedule resurrection even
            // if BotService.isRuntimeActive() is true at crash time, because the
            // default handler is about to terminate the process and kill that live
            // loop. Non-fatal recoverable background exceptions still use the old
            // random-restart guard and schedule only if runtime is actually inactive.
            val isRunningNow = try { BotService.isRuntimeActive() } catch (_: Throwable) { false }
            if (wasRunning && !manualStop && (force || !isRunningNow)) {
                ErrorLogger.info("App", "Bot was running - scheduling restart in 3 seconds force=$force runningNow=$isRunningNow")
                
                val restartIntent = Intent(this, BotService::class.java).apply {
                    action = BotService.ACTION_START
                }
                val pi = android.app.PendingIntent.getService(
                    this, 999, restartIntent,
                    android.app.PendingIntent.FLAG_ONE_SHOT or android.app.PendingIntent.FLAG_IMMUTABLE
                )
                val am = getSystemService(android.app.AlarmManager::class.java)
                am?.setExactAndAllowWhileIdle(
                    android.app.AlarmManager.RTC_WAKEUP,
                    System.currentTimeMillis() + 3_000,
                    pi
                )
            }
        } catch (e: Exception) {
            android.util.Log.e("AATEApp", "Failed to schedule restart: ${e.message}")
        }
    }
}
