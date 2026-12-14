package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.TokenFacts
import com.lifecyclebot.engine.sell.ProtectiveExitHandoff9311
import com.lifecyclebot.network.SharedHttpClient

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.lifecyclebot.R
import com.lifecyclebot.data.*
import com.lifecyclebot.network.DexscreenerApi
import com.lifecyclebot.network.SolanaWallet
import com.lifecyclebot.ui.MainActivity
import com.lifecyclebot.v3.scoring.BehaviorAI
import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicBoolean

class BotService : Service() {

    companion object {
        // V5.0.8450 ‚Äî the loop's sleep bounds (seconds); see pollMs8450.
        const val POLL_MIN_S_8450 = 3
        // V5.0.8772 ‚Äî code audit (discovery F3): 5 s, the BotConfig default (was 8: the tuned value sat at the clamp, so every
        // price refresh, entry and label waited 8 s on a loop body of tens of ms).
        const val POLL_MAX_S_8450 = 5

        /** Pure (V5.0.8450): the seconds the bot loop sleeps for a configured [pollSeconds]. */
        fun pollSecondsFor8450(pollSeconds: Int): Int = pollSeconds.coerceIn(POLL_MIN_S_8450, POLL_MAX_S_8450)

        // V5.0.8872 ‚Äî LIVE paper close-out cadence: look once a minute; retry an unpriced lot after 30 s, doubling to 10 min.
        private const val LIVE_PAPER_CHECK_MS_8872 = 60_000L
        private const val LIVE_PAPER_FIRST_RETRY_MS_8872 = 30_000L
        private const val LIVE_PAPER_MAX_RETRY_MS_8872 = 600_000L

        // V5.0.7884 ‚Äî intake rug window bounds (Cortex Phase 0, Marks H1).
        private const val RUG_WINDOW_MAX_MS_7884 = 10L * 60_000L
        private const val RUG_NEWEST_MAX_AGE_MS_7884 = 120_000L
        // 8077: operator restored live participation. This is capability only:
        // each token must still pass its native setup, configured lane policy,
        // sealed FDG, capital, market integrity and execution authorities.
        fun manipulatedBuyerEnabled7609(): Boolean = true

        // V5.9.1355 P0.3 ‚Äî WAIT-override dust-probe controls.
        // Below this liquidity a weak-WAIT candidate is hard-rejected from EXEC
        // (no probe) because there isn't enough depth to even exit a dust probe.
        // V5.9.1361 P0.6/volume ‚Äî was 800.0, which blanket-blocked the large
        // fraction of fresh meme intake sitting under $800 liquidity (operator:
        // LANE_WAIT_OVERRIDE_BLOCKED=8984, projected exec/day collapsed to 107 vs
        // the 500-1000 doctrine floor). A 0.04x DUST probe is ~0.01-0.02 SOL
        // (~$2-4 notional) and exits cleanly against far less than $800 of depth,
        // so the old floor was killing learning volume, not protecting exitability.
        // Lower to $250: still enough to round-trip a dust position, but lets the
        // brain keep getting real outcomes on thin pockets (never-disable mandate:
        // weak pockets trade SMALL, never zero). This does NOT loosen normal-size
        // entry ‚Äî zero-score normal buys stay hard-blocked below.
        // V5.9.1421 ‚Äî QUALITY FLOOR (operator: "I want better and more quality
        // tokens. this isnt a pumpfun bot ... its the full sol network on the
        // memetrader"). Was 250.0 ‚Äî which let $156-300 brand-new pump.fun rugs
        // buy a dust probe. On the FULL Solana network a token under ~$2.5K
        // liquidity is dust/rug, not a tradeable meme candidate. Raise the
        // buy-side floor so the meme lanes will not open ANY position (not even
        // a dust probe) below it. Discovery stays wide open (scanner unchanged);
        // this is purely the BUY decision self-selecting depth. -1 (unknown
        // liquidity) still passes ‚Äî the zero-score gate handles those.
        private const val LANE_PROBE_MIN_LIQ_USD = 1_500.0  // V5.9.1429 2500->1500: re-admit legit $1.5-2.5K tokens (3424 sweet spot), still rejects sub-$1K rug spam

        // V5.0.6604 ¬ßSPECIALIST_CONSENSUS_GATE (troubleshoot_agent P0 fix).
        //   Min UnifiedPolicyHead.predictWinProb required for a MEME specialist
        //   to be elected as primary/rescue owner once its lane head has
        //   graduated to AUTHORITATIVE. Below this floor the head itself has
        //   voted the candidate as a loser; specialist affinity must not
        //   overrule the learned negative signal.
        private const val SPECIALIST_MIN_PWIN_6604 = 0.45

        // V5.9.1455 ‚Äî TICK-TIME catastrophic loss floor for memes (Moonshot/ShitCoin).
        // Evaluated INSIDE the 1Hz openPositionTickLoop on every fresh price ‚Üí no
        // 2s hotExit / 30s sweep slippage window. The lane-specific HARD_FLOOR_STOP
        // (=-15) is retained as the slow-path backstop; this is the fast-path
        // catastrophic kill-switch. Tighter (-10) at operator directive after a
        // -29.4% real-money fill on a -15% stop (V5.9.1454 dump).
        private const val TICK_HARD_FLOOR_PCT = -10.0
        /** V5.0.7739 ‚Äî round-trip cost a plan's first target must clear before it banks half. */
        private const val PLAN_COST_PCT_7739 = 4.0
        private const val RUNNER_LANE_FLOOR_PCT_7330 = -15.0
        /**
         * V5.0.7696 ‚Äî the 500ms rapid monitor's NEGATIVE fluid stop is
         * -(cfg.stopLossPct √ó volatilityMult): with the default 10 and a calm
         * tape that is -8.5, tighter than a runner lane's own first-phase -10
         * (MoonshotTraderAI EARLY_TIGHT_STOP_PCT_7696) and far tighter than its
         * -15 floor. 5.0.7693: MOONSHOT_LUNAR RAPID_FLUID_STOP=42 in ten minutes.
         * On a runner lane a negative fluid stop may not sit above -10; the
         * lane's own stops and the catastrophe/hard-floor exits own that band.
         */
        private const val RUNNER_LANE_MIN_FLUID_STOP_PCT_7696 = -10.0

        // Dust-probe size multiplier (applied via qualityPenalty) ‚Äî tiny, so a
        // weak/blind context can still generate a labelled learning sample
        // without spraying full-size capital into it.
        private const val LANE_DUST_PROBE_SIZE_MULT = 0.04
        // V5.9.1466 ‚Äî PROBE GRADUATION (spec item 8). A probe that shows a real
        // confirmation tick (liquidity materially rising vs first-seen baseline) is
        // no longer dead-end dust ‚Äî it graduates to a larger (still capped) size so
        // confirmed flow finally gets meaningful exposure. ~5√ó the dust floor but
        // still a fraction of a normal buy; the additive-confidence model + lane
        // caps keep full size gated on real conviction.
        private const val LANE_CONFIRMED_PROBE_SIZE_MULT = 0.20
        private const val PROBE_GRADUATION_LIQ_RISE_FRAC = 0.40  // +40% liq vs first-seen = a confirmation tick
        @Volatile private var _instance: java.lang.ref.WeakReference<BotService>? = null
        // V5.9.384 ‚Äî one-shot flag so BacktestEngine.logAssetClassBaseline
        // doesn't rerun on every service restart within the same process
        // (was allocating all 5784 trades √ó 6 replays each time).
        @Volatile private var sessionBacktestRan: Boolean = false
        var instance: BotService?
            get() = _instance?.get()
            set(value) { _instance = if (value != null) java.lang.ref.WeakReference(value) else null }
        const val ACTION_START  = "com.lifecyclebot.START"
        const val ACTION_STOP   = "com.lifecyclebot.STOP"
        // V5.9.675 ‚Äî Doze-proof loop heartbeat. Fired by AlarmManager every
        // 60s via setAlarmClock + setExactAndAllowWhileIdle dual pattern.
        // The handler in onStartCommand checks lastBotLoopTickMs and force-
        // restarts the loop coroutine if it has gone silent for >180s.
        const val ACTION_LOOP_HEARTBEAT = "com.lifecyclebot.LOOP_HEARTBEAT"
        const val EXTRA_USER_REQUESTED = "com.lifecyclebot.USER_REQUESTED"
        const val EXTRA_STOP_SOURCE = "com.lifecyclebot.STOP_SOURCE"
        const val EXTRA_UI_STOP_CONFIRMED = "com.lifecyclebot.UI_STOP_CONFIRMED"
        // V5.9.1081 ‚Äî separates the stuck-loop force-restart rescue from the
        // normal user UI START button. Normal START is now strictly idempotent:
        // start-while-starting and start-while-running both IGNORE (no cancel,
        // no restart). The legacy "userRequested && loopActive" force-restart
        // path now requires this explicit extra to be set, and the UI START
        // button NEVER sets it. Only an explicit "halt_reset"-style operator
        // confirmation can recover from a wedged loop.
        const val EXTRA_FORCE_RESTART_CONFIRMED = "com.lifecyclebot.FORCE_RESTART_CONFIRMED"
        const val RUNTIME_PREFS = "bot_runtime"
        const val KEY_WAS_RUNNING_BEFORE_SHUTDOWN = "was_running_before_shutdown"
        const val KEY_MANUAL_STOP_REQUESTED = "manual_stop_requested"
        const val CHANNEL_ID           = "bot_running"
        const val CHANNEL_TRADE        = "trade_signals"
        const val CHANNEL_TRADE_SILENT = "trade_signals_silent"
        const val NOTIF_ID      = 1

        // V5.9.721 ‚Äî global shutdown flag so all traders can skip heavy AI
        // learning in their closePosition() fast paths during bot stop.
        // Set to true at the START of stopBot(), cleared on startBot().
        @Volatile var isShuttingDown: Boolean = false

        // V5.0.6504 ¬ß5 ‚Äî one-shot latch (mint:entryTime key) so the
        // PAPER_STALE_ZOMBIE_SCRATCH_EXIT lifecycle line + requestSell fire
        // EXACTLY ONCE per eligible position. Cleared by prunePaperZombieLatch
        // when the mint closes so a legitimate re-open + re-timeout still
        // works.
        val paperStaleZombieLatch6504: java.util.concurrent.ConcurrentHashMap.KeySetView<String, Boolean> =
            java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

        // V5.9.1165 ‚Äî permanent-runtime stop contract.
        // The bot may stop only from an explicit confirmed Stop button / halt
        // reset, operator manual stop, or controlled config restart. Unknown
        // ACTION_STOP intents, stale UI instances, notification/task lifecycle
        // churn, or direct calls are rejected. Operator rule: run permanently
        // unless I turn the bot off.
        fun isConfirmedManualStopSource(source: String, uiStopConfirmed: Boolean): Boolean {
            return (source == "ui_stop_button" && uiStopConfirmed) ||
                source == "halt_reset" ||
                source == "operator_manual_stop"
        }

        fun isAllowedStopSource(source: String, uiStopConfirmed: Boolean): Boolean {
            return isConfirmedManualStopSource(source, uiStopConfirmed) || source == "config_restart"
        }

        // ‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê
        // PIPELINE DEBUG HELPERS - trace exactly why tokens don't buy
        // ‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê
        const val DEBUG_PIPELINE = true

        // ‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê
        // V5.9.340: MARKET TRADER MASTER KILL-SWITCH
        // User directive: disable the Market Trader completely while we
        // rewire the AATE scoring/learning stack to match the build
        // #1920-#1947 behavior. This does NOT touch any live buy/sell
        // path ‚Äî it simply forces every Markets sub-trader into the
        // "disabled" state so none of them scan, score, or open new
        // positions. Existing positions still close through their
        // normal exit paths. Flip to false to re-enable.
        // ‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê
        const val MARKET_TRADER_KILL_SWITCH = false  // V5.9.362 ‚Äî reinstated; switches in Settings now drive enable/disable per trader

        /**
         * V5.9.614 ‚Äî AntiChokeManager safety hook. When the choke goes RECOVERY
         * because the watchlist is choked with unpriced pump.fun firehose mints,
         * trigger a soft scanner reset so cooldown/saturation maps clear and
         * the discovery feed can re-prioritise. Soft only ‚Äî never clears
         * seenMints/rejectedMints.
         */
        fun forceScannerSoftResetIfPossible() {
            try {
                val svc = instance ?: return
                val sc = svc.marketScanner ?: return
                sc.forceReset()
            } catch (_: Throwable) { /* never break */ }
        }


        /**
         * V5.9.362 ‚Äî runtime re-apply of the Markets Trader switches. Called
         * from MainActivity right after the Settings sheet save, so toggling
         * Perps/Stocks/Commodities/Metals/Forex/Alts in the UI takes effect
         * without a service restart. The MARKET_TRADER_KILL_SWITCH constant
         * is honoured so dev builds can still globally suppress the stack.
         */
        fun reapplyMarketsTraderSwitches(ctx: android.content.Context) {
            val cfg = com.lifecyclebot.data.ConfigStore.load(ctx)
            val kill = MARKET_TRADER_KILL_SWITCH
            // V5.0.6526 ¬ßTRADER_RUNTIME_PLAN ‚Äî one derivation. reapply()
            // and startBot() both consume this so drift between the two
            // paths is physically impossible.
            val plan = com.lifecyclebot.engine.truth.TraderRuntimePlan6526.from(
                cfg = cfg, marketsKill = kill, marketsLaneOnFn = { isMarketsLaneEnabled(it) },
            )
            val marketsOn = plan.marketsLaneOn
            // V5.0.8797 ‚Äî the Solana markets traders are retired (RetiredMarkets8797): their entries stay off.
            com.lifecyclebot.perps.RetiredMarkets8797.disableEntries()
            // Stop PerpsExecutionEngine immediately when Markets master toggle is turned off
            if (!marketsOn) {
                try {
                    if (com.lifecyclebot.perps.PerpsExecutionEngine.isRunning()) {
                        com.lifecyclebot.perps.PerpsExecutionEngine.stop()
                        ErrorLogger.info("BotService", "üì¥ reapply: Markets OFF ‚Äî PerpsExecutionEngine stopped")
                        instance?.addLog("üì¥ Markets Trader toggled OFF ‚Äî engine stopped")
                    }
                } catch (_: Exception) {}
            }
            val cryptoUniverseOn = plan.cryptoUniverseOn
            try { com.lifecyclebot.perps.CryptoAltTrader.setEnabled(cryptoUniverseOn) } catch (_: Exception) {}
            // V5.0.7515 ‚Äî the registry discovery/reaper clock is part of the
            // Crypto Universe runtime, so it shares the same canonical plan.
            try {
                if (cryptoUniverseOn) com.lifecyclebot.perps.DynamicAltTokenRegistry.startBackgroundDiscovery()
                else com.lifecyclebot.perps.DynamicAltTokenRegistry.stopBackgroundDiscovery()
            } catch (_: Exception) {}
            try {
                // V5.0.6526 ‚Äî publish the WHOLE canonical enabled set from
                // the plan so reapply() and startBot() agree on the exact
                // authority payload. The old code mutated only the CRYPTO
                // bit of the previous snapshot which left stale entries
                // when the operator toggled other lanes mid-session.
                com.lifecyclebot.engine.EnabledTraderAuthority.publish(plan.enabledTraderSet())
            } catch (_: Exception) {}
            if (!cryptoUniverseOn) {
                try {
                    com.lifecyclebot.perps.CryptoAltTrader.stop()
                    ErrorLogger.info("BotService", "CRYPTO_RUNTIME_DISABLED reason=MEME_ONLY_MODE_OR_MARKETS_OFF reapply marketsOn=$marketsOn cryptoToggle=${cfg.cryptoAltsEnabled}")
                    instance?.addLog("üì¥ Crypto Universe disabled ‚Äî Meme-only/Markets-off isolation")
                } catch (_: Exception) {}
            }
            ErrorLogger.info("BotService", "üéöÔ∏è Markets switches re-applied: " +
                "marketsOn=$marketsOn perps=${cfg.perpsEnabled} stocks=${cfg.stocksEnabled} " +
                "comm=${cfg.commoditiesEnabled} metals=${cfg.metalsEnabled} " +
                "forex=${cfg.forexEnabled} alts=${cfg.cryptoAltsEnabled}")
        }

        /**
         * V5.9.469 ‚Äî single source of truth for "should the Markets lane run?".
         *
         * Operator-reported bug: Markets engine kept starting in live whether
         * the toggle was switched on or not. Root cause: the previous formula
         * was `marketsTraderEnabled || tradingMode==1 || tradingMode==2`. With
         * tradingMode defaulting to 2 (BOTH), the OR made the master toggle
         * silently ineffective ‚Äî flipping marketsTraderEnabled=false had no
         * effect because the tradingMode==2 branch overrode it. Watchdog
         * loop kept restarting the engine on every 10th tick.
         *
         * Fix: AND semantics. The master toggle has authority; the trading
         * mode just decides whether the Markets lane is even applicable
         * (mode 0 = MEMES_ONLY ‚Üí markets off; modes 1/2 ‚Üí master toggle
         * decides).
         *
         * Safe at startup AND in the watchdog. Used in both places below.
         */
        fun isMarketsLaneEnabled(cfg: com.lifecyclebot.data.BotConfig): Boolean {
            // V5.0.6618 ¬ßMARKETS_TOGGLE_AUTHORITY (operator directive Feb 2026:
            //   "Markets currently runs even if it's switched off in settings.
            //    Fix that."). Pre-6618, paper mode short-circuited the master
            //   toggle: `if (cfg.paperMode && !KILL) return true`. That was
            //   the V5.0.6069 "PAPER = LEARN EVERYTHING" doctrine ‚Äî good in
            //   isolation but it ignored the user's explicit Markets toggle
            //   because the OR was invisible from Settings.
            //   6618 correction: the user's `marketsTraderEnabled` toggle
            //   has authority over paper mode. The "learn everything"
            //   semantic still applies to sub-lane toggles (stocks/forex/etc.)
            //   AFTER the master toggle is on ‚Äî but a master-off toggle now
            //   shuts Markets down in paper mode too. Kill switch still wins.
            if (MARKET_TRADER_KILL_SWITCH) return false
            if (!cfg.marketsTraderEnabled) return false
            if (cfg.paperMode) return true
            return cfg.tradingMode == 1 || cfg.tradingMode == 2
        }

        // ‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê
        // V5.9.353: Strategy distrust pause
        //
        // User log showed: Trust[SHITCOIN] score=0.085 level=DISTRUSTED
        // WR=0% exp=-19.38 fp=87.5%  ‚Äî yet the bot kept routing tokens to
        // ShitCoin and they all stop-lossed (Scum Ultman -8% in 1 min).
        // When a strategy is provably bleeding, freeze it for 10 min so
        // newer (less-poisoned) strategies get the trade flow.
        // ‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê
        const val STRATEGY_DISTRUST_PAUSE_MS = 2L * 60_000L  // V5.9.726 ‚Äî was 10min, dropped to 2min: 10min lockouts on the only-active SHITCOIN lane were starving the executor (5132 LANE_EVAL, 0 EXEC_BUY in V5.9.725 dump)
        private val strategyPauseUntilMs = java.util.concurrent.ConcurrentHashMap<String, Long>()
        private val rapidEntryWarmupHoldUntilMs = java.util.concurrent.ConcurrentHashMap<String, Long>()

        fun isStrategyPausedByTrust(strategy: String): Pair<Boolean, String> {
            // V5.9.1405 ‚Äî autonomous agenic doctrine. Trust/distrust may shape
            // score, size, routing, or symbolic reflection, but it must never
            // pause/amputate a trading layer. Every strategy has to keep taking
            // samples so it can learn, pivot, and recover from trade #1.
            return false to "agenic_no_pause"
        }


        // ‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê
        // V5.9.352: Meme Bridge override guardrails
        //
        // V5.9.349 made the bridge override V3 on Watch / ShadowOnly /
        // Rejected (non-routing) the moment bridge.shouldEnter was true.
        // With bridge bootstrap floors (techFloor=30 / blendedFloor=25)
        // that fired on nearly every V3 rejection ‚Äî meme WR crashed from
        // 43% to 2% on builds 2215+.
        //
        // Now the override requires a MUCH higher bar than the logging
        // threshold. scoreForEntry() still runs for every token (so the
        // "complete picture" log is intact) ‚Äî but executor.v3Buy only
        // fires when bridge TA conviction is strong, liquidity isn't
        // collapsing, and we haven't already overridden too recently.
        // ‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê
        const val BRIDGE_OVERRIDE_MIN_BLEND  = 60
        const val BRIDGE_OVERRIDE_MIN_TECH   = 55
        const val BRIDGE_OVERRIDE_WINDOW_MS  = 10 * 60 * 1000L  // 10 minutes
        const val BRIDGE_OVERRIDE_MAX_PER_WINDOW = 3
        @Volatile private var bridgeOverrideTimestamps: java.util.ArrayDeque<Long> = java.util.ArrayDeque()

        /**
         * V5.9.352 ‚Äî decide whether a bridge verdict is strong enough to
         * override V3 AND that we haven't hit the rate-limit cap yet.
         * Returns (shouldOverride, reason-if-not).
         */
        fun bridgeOverrideAllowed(
            verdict: com.lifecyclebot.v3.MemeUnifiedScorerBridge.MemeVerdict,
            mint: String,
            symbol: String,
        ): Pair<Boolean, String> {
            if (!verdict.shouldEnter) return false to "shouldEnter=false"
            if (verdict.blendedScore < BRIDGE_OVERRIDE_MIN_BLEND)
                return false to "blend=${verdict.blendedScore}<$BRIDGE_OVERRIDE_MIN_BLEND"
            if (verdict.techScore < BRIDGE_OVERRIDE_MIN_TECH)
                return false to "tech=${verdict.techScore}<$BRIDGE_OVERRIDE_MIN_TECH"
            // Liquidity-collapse veto ‚Äî do not override into a dying pool.
            try {
                val (block, why) = com.lifecyclebot.engine.LiquidityDepthAI.shouldBlockTrade(mint, symbol, isOpenPosition = false)
                if (block) return false to "liq=${why ?: "BLOCK"}"
            } catch (_: Exception) { /* non-fatal */ }
            // Rate limit ‚Äî max N overrides per rolling window.
            val now = System.currentTimeMillis()
            synchronized(bridgeOverrideTimestamps) {
                while (bridgeOverrideTimestamps.isNotEmpty() &&
                       bridgeOverrideTimestamps.peekFirst() < now - BRIDGE_OVERRIDE_WINDOW_MS) {
                    bridgeOverrideTimestamps.pollFirst()
                }
                if (bridgeOverrideTimestamps.size >= BRIDGE_OVERRIDE_MAX_PER_WINDOW) {
                    return false to "rate_limit ${bridgeOverrideTimestamps.size}/$BRIDGE_OVERRIDE_MAX_PER_WINDOW in ${BRIDGE_OVERRIDE_WINDOW_MS / 60_000}m"
                }
                bridgeOverrideTimestamps.addLast(now)
            }
            return true to "ok"
        }

        fun logPipeline(symbol: String, stage: String, msg: String) {
            if (!DEBUG_PIPELINE) return
            ErrorLogger.info("BotService", "[PIPELINE/$stage] $symbol | $msg")
        }

        fun logNoBuy(symbol: String, stage: String, reason: String, mint: String = "", extra: String = "") {
            if (!DEBUG_PIPELINE) return
            val mintTag = if (mint.isNotBlank()) " | mint=${mint.take(12)}" else ""
            val extraTag = if (extra.isNotBlank()) " | $extra" else ""
            ErrorLogger.warn("BotService", "[NO_BUY/$stage] $symbol | $reason$mintTag$extraTag")
        }

        // V5.9.116: Per-mint throttle for layer-level "why I skipped" diagnostics
        // so Quality + ShitCoin Express emit at most one rejection log per mint
        // every 60s instead of spamming. Before this, they skipped silently and
        // the user saw zero trades with zero explanation in the logs.
        private val layerSkipLogThrottle = java.util.concurrent.ConcurrentHashMap<String, Long>()
        private const val LAYER_SKIP_LOG_MIN_INTERVAL_MS = 60_000L

        fun logLayerSkip(layer: String, symbol: String, mint: String, reason: String) {
            val key = "$layer|$mint"
            val now = System.currentTimeMillis()
            val last = layerSkipLogThrottle[key] ?: 0L
            if (now - last < LAYER_SKIP_LOG_MIN_INTERVAL_MS) return
            layerSkipLogThrottle[key] = now
            ErrorLogger.info("BotService", "[$layer SKIP] $symbol | $reason")
        }

        // ‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê
        // UNIFIED PAPER WALLET
        // V5.9.48: Every sub-trader (CryptoAlt, TokenizedStocks, Commodities,
        // Metals, Forex) used to keep its own isolated paper balance. User
        // kept seeing $34K Markets portfolio + $31K P&L while the main dash
        // showed $2,733 ‚Äî because the Markets profits never flowed back into
        // the canonical wallet. One source of truth now lives here: any
        // paper-side trade (open or close) from ANY trader routes through
        // `creditUnifiedPaperSol(delta)`, which delegates to the same
        // safety-clamped callback the Executor already uses.
        // ‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê
        @Deprecated("V5.0.6486: use CanonicalPaperTransaction6486 typed BUY/SELL/REFUND")
        fun creditUnifiedPaperSol(delta: Double, source: String) {
            try {
                ForensicLogger.lifecycle("GENERIC_PAPER_CREDIT_REJECTED_6486", "source=$source delta=${"%.6f".format(delta)}")
                PipelineHealthCollector.labelInc("GENERIC_PAPER_CREDIT_REJECTED_6486")
            } catch (_: Throwable) {}
        }


        fun logBuyHandoff(symbol: String, mint: String, sizeSol: Double, source: String = "", score: Double = 0.0) {
            if (!DEBUG_PIPELINE) return
            val srcTag = if (source.isNotBlank()) " | src=$source" else ""
            val scoreTag = if (score > 0.0) " | score=${score.toInt()}" else ""
            ErrorLogger.info("BotService", "[BUY_HANDOFF] $symbol | mint=${mint.take(12)} | size=${"%.4f".format(sizeSol)}$srcTag$scoreTag")
        }

        // Shared live state ‚Äî observed by UI via polling or flow
        val status = BotStatus()
        lateinit var walletManager: WalletManager
        // V5.9: Track recently closed positions to prevent immediate re-entry (churn prevention)
        val recentlyClosedMs = java.util.concurrent.ConcurrentHashMap<String, Long>()

        /**
         * V5.0.3792 ‚Äî GHOST LIVE-POSITION PURGE (host wallet = source of truth).
         * Operator: "no tokens in my wallet except SOL but the bot thinks there is 3"
         * (RECOVERED rows WSOLP/VDoRrq/DiYVat: Size 0, Entry ‚Äî, phantom qtyToken).
         * When the host-wallet tracker has terminally closed a mint (confirmed zero /
         * dust / absent from a trusted wallet read), the matching live TokenState must
         * also be cleared so the dashboard tile, status.openPositions and the
         * localLiveOpen accounting all drop it. Idempotent and lock-safe; only ever
         * clears a LIVE (non-paper) position so a paper sim book is never touched.
         */
        /**
         * V5.0.4550 ‚Äî ENTRY_AUTHORITY_HELD_STICKY_STATUS_GUARD.
         * A wallet-held / bot-managed LIVE mint must never be evicted from
         * status.tokens/watchlist by source-balance, no-pair, basis-wait, or
         * ghost cleanup paths. Only explicit terminal close/zero-balance finality
         * may remove it. This protects RECOVERED_* rows and real live positions
         * during basis/route/provider degradation.
         */
        fun liveHeldOrManagedMint(mint: String): Boolean {
            if (mint.isBlank()) return false
            try {
                val ts = synchronized(status.tokens) { status.tokens[mint] }
                val pos = ts?.position
                if (pos != null && !pos.isPaperPosition && (pos.isOpen || pos.pendingVerify || pos.qtyToken > 0.0)) return true
            } catch (_: Throwable) {}
            val tracked = try { com.lifecyclebot.engine.HostWalletTokenTracker.getEntry(mint) } catch (_: Throwable) { null } ?: return false
            return try {
                if (tracked.zeroBalanceConfirmedByTwoProviders) return false
                val rawPositive = try { java.math.BigInteger(tracked.rawAmount.trim().ifBlank { "0" }) > java.math.BigInteger.ONE } catch (_: Throwable) { false }
                val uiPositive = tracked.uiAmount.isFinite() && tracked.uiAmount > 1.0
                (tracked.status in com.lifecyclebot.engine.HostWalletTokenTracker.OPEN_STATUSES) || rawPositive || uiPositive
            } catch (_: Throwable) { false }
        }

        fun purgeGhostLivePosition(mint: String, reason: String) {
            if (mint.isBlank()) return
            if (liveHeldOrManagedMint(mint)) {
                try { PipelineHealthCollector.labelInc("ENTRY_AUTHORITY_HELD_GHOST_PURGE_BLOCKED_4550") } catch (_: Throwable) {}
                try { com.lifecyclebot.engine.ForensicLogger.lifecycle("ENTRY_AUTHORITY_HELD_GHOST_PURGE_BLOCKED_4550", "mint=${mint.take(10)} reason=$reason action=preserve_status_watchlist") } catch (_: Throwable) {}
                return
            }
            try {
                synchronized(status.tokens) {
                    val ts = status.tokens[mint] ?: return@synchronized
                    if (ts.position.isPaperPosition) return@synchronized
                    ts.position = com.lifecyclebot.data.Position()  // qtyToken=0 ‚Üí isOpen=false
                    status.tokens.remove(mint)
                }
                recentlyClosedMs[mint] = System.currentTimeMillis()
                try { com.lifecyclebot.v3.V3EngineManager.onPositionClosed(mint) } catch (_: Throwable) {}
                try { com.lifecyclebot.engine.ForensicLogger.lifecycle("GHOST_LIVE_POSITION_PURGED", "mint=${mint.take(10)} reason=$reason") } catch (_: Throwable) {}
            } catch (_: Throwable) {}
        }
        private const val RE_ENTRY_COOLDOWN_MS = 300_000L  // 5 minutes

        // V5.9.148 ‚Äî guards the stop ‚Üí start race. stopBot() flips status.running
        // to false near its top, but then spends 20-60s closing Markets positions
        // and calling .stop() on every trader singleton. If the user tapped START
        // in that window, onStartCommand saw !running and launched startBot(),
        // which initialized the traders ‚Äî then the tail of the OLD stopBot stopped
        // them again. Symptom: "30 button presses, bot won't restart".
        @Volatile
        var stopInProgress = false

        // V5.0.8372 ‚Äî both shadow books are process singletons. A stopping Service
        // retains this lease until its worker actually completes, so a replacement
        // Service cannot tick their mutable legs concurrently during cancellation.
        private val shadowEvidenceTickInFlight8372 = AtomicBoolean(false)
        private val shadowEvidenceInitLock8372 = Any()
        @Volatile private var shadowEvidenceInitialized8372 = false

        // V5.0.3789 ‚Äî STOP PERSISTENCE FINALIZATION LATCH (operator fault #1).
        // A manual stop runs PositionPersistence.clear() as the canonical final
        // state. After that, NO code may re-save stale pre-clear status.tokens
        // (onDestroy crash-recovery save / pre-death flush) until a fresh Start
        // rebuilds canonical state. Without this latch, stopBot cleared persistence
        // and then onDestroy immediately re-saved 4 stale open positions, causing
        // liveStore / host tracker / close ledger / persisted positions to diverge
        // and the reconciler to re-import dead rows on next start.
        @Volatile
        var persistenceFinalizedByStop = false

        @Volatile
        var userStartQueuedDuringStop = false

        // A restart requested while the old service is draining must be delivered
        // to a fresh Service instance.  Starting inside the old service scope lets
        // onDestroy()/scope.cancel() kill the replacement.  This latch covers the
        // short interval between stopBot() completing and the fresh ACTION_START
        // being dispatched on the Android main looper.
        @Volatile
        private var restartAfterStopDispatchPending6518 = false

        /**
         * V5.9.1071 ‚Äî service-owned runtime truth for UI.
         *
         * The UI previously read/wrote status.running directly. That lets an Activity/ViewModel
         * transition make Main show "stopped" while BotService.loopJob is still alive, or worse,
         * makes a subsequent START race the real service state. Runtime truth must be derived
         * from the service-owned loop/stop latches only. This is read-only to UI.
         */
        data class BackgroundRuntimeHealth6487(
            val runtimeActive: Boolean,
            val loopActive: Boolean,
            val foregroundActive: Boolean,
            val authorityActive: Boolean,
            val progressAgeMs: Long,
            val phase: String,
            val healthy: Boolean,
        )

        fun backgroundRuntimeHealth6487(nowMs: Long = System.currentTimeMillis()): BackgroundRuntimeHealth6487 {
            val svc = instance
            val runtimeActive = isRuntimeActive()
            val loopActive = try { svc?.loopJob?.isActive == true } catch (_: Throwable) { false }
            val foregroundActive = try { svc?.serviceForegroundActive6487 == true } catch (_: Throwable) { false }
            val progressAt = try { svc?.lastProgressAtMs ?: 0L } catch (_: Throwable) { 0L }
            val progressAge = if (progressAt > 0L) (nowMs - progressAt).coerceAtLeast(0L) else Long.MAX_VALUE
            val authorityActive = try { com.lifecyclebot.engine.truth.BackgroundTradingAuthority6469.isRuntimeActive() } catch (_: Throwable) { false }
            val phase = try { svc?.currentPhase ?: "NO_SERVICE" } catch (_: Throwable) { "UNKNOWN" }
            val healthy = runtimeActive && loopActive && foregroundActive && authorityActive && progressAge <= 120_000L
            return BackgroundRuntimeHealth6487(runtimeActive, loopActive, foregroundActive, authorityActive, progressAge, phase, healthy)
        }

        fun backgroundLivenessSnapshot6544(): String {
            val svc = instance ?: return "background service=ABSENT"
            return try {
                val pm = svc.getSystemService(Context.POWER_SERVICE) as? PowerManager
                val interactive = pm?.isInteractive ?: true
                val idle = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) pm?.isDeviceIdleMode ?: false else false
                val whitelisted = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) pm?.isIgnoringBatteryOptimizations(svc.packageName) ?: false else true
                val am = svc.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
                val usm = svc.getSystemService(Context.USAGE_STATS_SERVICE) as? android.app.usage.UsageStatsManager
                val standby = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) usm?.appStandbyBucket ?: -1 else -1
                val restricted = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) am?.isBackgroundRestricted ?: false else false
                val uiVisible = try { com.lifecyclebot.AATEApp.isAnyActivityVisible6487() } catch (_: Throwable) { false }
                val wakeHeld = try { svc.wakeLock?.isHeld == true } catch (_: Throwable) { false }
                val wifiHeld = try { svc.wifiLock6032?.isHeld == true } catch (_: Throwable) { false }
                "screenInteractive=$interactive uiVisible=$uiVisible batteryOptWhitelisted=$whitelisted " +
                    "deviceIdle=$idle standbyBucket=$standby backgroundRestricted=$restricted " +
                    "foregroundService=${svc.serviceForegroundActive6487} wakeLockHeld=$wakeHeld wifiLockHeld=$wifiHeld " +
                    "botLoopActive=${svc.loopJob?.isActive == true} phase=${svc.currentPhase} progressAgeMs=${backgroundRuntimeHealth6487().progressAgeMs}"
            } catch (_: Throwable) { "background liveness=UNAVAILABLE" }
        }

        fun isBackgroundRuntimeHealthy6487(): Boolean = backgroundRuntimeHealth6487().healthy

        // V5.0.6517 ‚Äî UI-visible command truth. A queued Start is not a running
        // runtime, but it must never be invisible: MainActivity renders it as
        // "Cancel Start" and can revoke it through the normal confirmed Stop path.
        fun isStartPending6517(): Boolean = try {
            instance?.serviceStartRequested6517?.get() == true && !isRuntimeActive()
        } catch (_: Throwable) { false }

        fun startFailure6517(): String = try {
            instance?.serviceBootstrapFailure6517.orEmpty()
        } catch (_: Throwable) { "" }

        fun isRuntimeActive(): Boolean {
            return try {
                val svc = instance
                val svcLoopActive = try { svc?.loopJob?.isActive == true } catch (_: Throwable) { false }
                // Executing coroutine truth only.  stopInProgress and status.running
                // are intent/UI mirrors, not proof that the pipeline can scan or
                // execute.  Including either produced the operator's impossible
                // "ACTIVE + botLoopActive=false + EXEC=0" snapshot.
                BotRuntimeController.snapshot().runtimeActive || svcLoopActive || svc?.startInProgress == true
            } catch (_: Throwable) {
                try {
                    val svc = instance
                    (svc?.loopJob?.isActive == true) || svc?.startInProgress == true
                } catch (_: Throwable) { false }
            }
        }

        fun heldPositionCountForRescue(): Int {
            return try {
                val statusOpen = try { status.openPositions.size } catch (_: Throwable) { 0 }
                val tokenOpen = try { status.tokens.values.count { it.position.isOpen } } catch (_: Throwable) { 0 }
                val hostOpen = try { com.lifecyclebot.engine.HostWalletTokenTracker.getOpenCount() } catch (_: Throwable) { 0 }
                // V5.0.3796 ‚Äî wallet-truth filtered lifecycle count. Raw openCount()
                // includes stale lifecycle-only rows after host/wallet reconciliation,
                // causing loop header positions=1 while hostOpen=0/walletOpen=0.
                val lifecycleOpen = try { com.lifecyclebot.engine.TokenLifecycleTracker.liveMemeOpenCount() } catch (_: Throwable) { 0 }
                val cashGenOpen = try {
                    com.lifecyclebot.v3.scoring.CashGenerationAI.getPositionsForMode(true).size +
                        com.lifecyclebot.v3.scoring.CashGenerationAI.getPositionsForMode(false).size
                } catch (_: Throwable) { 0 }
                maxOf(statusOpen, tokenOpen, hostOpen, lifecycleOpen, cashGenOpen)
            } catch (_: Throwable) { 0 }
        }

        // V5.9.621 ‚Äî inert-loop watchdog state. Updated on every scanner discovery.
        @Volatile
        var lastScannerDiscoveryMs: Long = 0L

        @Volatile
        var inertWatchdogFiredOnce: Boolean = false

        // V5.9.714-FIX: set at the top of every startBot() call so the
        // pendingVerify force-clear knows if the watchdog has run this session.
        @Volatile
        var botStartTimeMs: Long = 0L
        // Promoted from botLoop() local var ‚Äî needed by manageExits() for
        // pendingVerify force-clear gate (V5.9.714).
        @Volatile
        var lastPendingVerifyWatchdogAt: Long = 0L

        fun isManualStopRequested(ctx: Context): Boolean = try {
            ctx.getSharedPreferences(RUNTIME_PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_MANUAL_STOP_REQUESTED, false)
        } catch (_: Throwable) { false }
    }

    // Coroutine exception handler - logs errors without crashing
    private val exceptionHandler = CoroutineExceptionHandler { context, throwable ->
        ErrorLogger.error("BotService", 
            "Coroutine exception in ${context[CoroutineName]?.name ?: "unknown"}: " +
            "${throwable.javaClass.simpleName}: ${throwable.message}", 
            throwable
        )
        addLog("‚ö†Ô∏è Background error: ${throwable.javaClass.simpleName} - ${throwable.message?.take(50)}")
        
        // Don't crash - just log and continue
        // The SupervisorJob ensures child coroutines don't cancel siblings
    }

    // V5.0.6647 ‚Äî structured service ownership.  Supervisor and exit work
    // are children of this job and run on separate bounded executors, so
    // provider/discovery pressure cannot queue the exit consumer indefinitely.
    private val serviceJob6647 = SupervisorJob()
    private val serviceExecutor6647: java.util.concurrent.ExecutorService =
        java.util.concurrent.Executors.newFixedThreadPool(6) { r ->
            Thread(r, "AATE-Service-6647").apply { isDaemon = true }
        }
    private val supervisorExecutor6647: java.util.concurrent.ExecutorService =
        java.util.concurrent.Executors.newFixedThreadPool(16) { r ->
            Thread(r, "AATE-Entry-6647").apply { isDaemon = true }
        }
    private val exitExecutor6647: java.util.concurrent.ExecutorService =
        java.util.concurrent.Executors.newSingleThreadExecutor { r ->
            Thread(r, "AATE-Exit-Coordinator-6647").apply { isDaemon = true; priority = Thread.NORM_PRIORITY + 1 }
        }
    private val exitWorkerExecutor6647: java.util.concurrent.ExecutorService =
        java.util.concurrent.Executors.newFixedThreadPool(3) { r ->
            Thread(r, "AATE-Exit-Policy-6647").apply { isDaemon = true; priority = Thread.NORM_PRIORITY + 1 }
        }
    // V5.0.6668 ‚Äî the acceptance-window closer is wall-clock infrastructure,
    // not trading work. Keeping it off the bounded service coroutine pool
    // prevents blocking provider tasks from starving the mandatory 120-second
    // smoke verdict (observed after the CI Stop -> Start lifecycle exercise).
    private val acceptanceWindowExecutor6668: java.util.concurrent.ScheduledExecutorService =
        java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "AATE-Acceptance-6668").apply { isDaemon = true }
        }
    @Volatile
    private var acceptanceWindowFuture6668: java.util.concurrent.ScheduledFuture<*>? = null
    private val serviceDispatcher6647 = serviceExecutor6647.asCoroutineDispatcher()
    private val supervisorDispatcher6647 = supervisorExecutor6647.asCoroutineDispatcher()
    private val exitDispatcher6647 = exitExecutor6647.asCoroutineDispatcher()
    private val exitWorkerDispatcher6647 = exitWorkerExecutor6647.asCoroutineDispatcher()
    private val scope = CoroutineScope(serviceJob6647 + serviceDispatcher6647 + exceptionHandler + com.lifecyclebot.engine.AllocOwner9462.of("BotService"))

    /**
     * V5.0.8309 ‚Äî queued tasks per service executor (service, entry, exit coordinator, exit policy). The fixed pools sit on
     * unbounded queues, so a backlog keeps every queued launch's closure (and the token rows it captured) alive after the
     * guard pruned those rows; MemoryGuard7977 counts it in the census. -1 = not a ThreadPoolExecutor.
     */
    fun executorQueues8309(): IntArray = intArrayOf(
        queueDepth8309(serviceExecutor6647), queueDepth8309(supervisorExecutor6647),
        queueDepth8309(exitExecutor6647), queueDepth8309(exitWorkerExecutor6647),
    )

    private fun queueDepth8309(e: java.util.concurrent.ExecutorService): Int =
        (e as? java.util.concurrent.ThreadPoolExecutor)?.queue?.size ?: -1

    /** V5.0.6943 ‚Äî one hive supervisor per service instance. */
    private val hiveSupervisorStarted6943 = java.util.concurrent.atomic.AtomicBoolean(false)
    private val exitScope6647 = CoroutineScope(serviceJob6647 + exitDispatcher6647 + exceptionHandler + CoroutineName("exit-coordinator-6647") + com.lifecyclebot.engine.AllocOwner9462.of("BotService"))
    private val exitWorkerScope6647 = CoroutineScope(serviceJob6647 + exitWorkerDispatcher6647 + exceptionHandler + CoroutineName("exit-policy-6647") + com.lifecyclebot.engine.AllocOwner9462.of("BotService"))
    private val specialistWorkerJobs6647 = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()
    private val specialistRestartAfterMs6647 = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val specialistRestartFailures6647 = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicInteger>()
    @Volatile private var specialistWorkerSupervisor6647: kotlinx.coroutines.Job? = null

    // V5.0.6515 ‚Äî canonical durable replay must never run in Service.onCreate's main thread.
    @Volatile private var canonicalBootstrapReady6515 = false
    @Volatile private var canonicalBootstrapSucceeded6515 = false
    @Volatile private var canonicalBootstrapJob6515: kotlinx.coroutines.Job? = null
    // V5.0.6516 ‚Äî complete persisted-state/service bootstrap barrier.
    @Volatile private var serviceBootstrapReady6516 = false
    @Volatile private var serviceBootstrapSucceeded6516 = false
    @Volatile private var serviceBootstrapJob6516: kotlinx.coroutines.Job? = null
    // `serviceStartQueued6516` owns the single waiter coroutine only.
    // `serviceStartRequested6517` separately owns operator intent so repeated
    // taps are durable and Stop can cancel a deferred start without races.
    private val serviceStartQueued6516 = java.util.concurrent.atomic.AtomicBoolean(false)
    private val serviceStartRequested6517 = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var serviceBootstrapFailure6517: String = ""

    // V5.9.1495 ‚Äî async safety-refresh trigger. Must fire BEFORE FDG's
    // LiveBuyAdmissionGate.SAFETY_STALE_MS (120s) cutoff so the regenerated
    // report lands while still "fresh", closing the 2min‚Äì10min dead zone that
    // produced SAFETY_NOT_READY_STALE live-entry blocks. 30s margin covers the
    // safety check's own 0‚Äì10s network latency + the next loop tick.
    private val SAFETY_REFRESH_TRIGGER_MS: Long =
        (com.lifecyclebot.engine.sell.LiveBuyAdmissionGate.SAFETY_STALE_MS - 30_000L)
            .coerceAtLeast(30_000L)

    /**
     * V5.9.1495 ‚Äî main-thread-safe live SOL balance read for UI preflight.
     *
     * ROOT CAUSE (5.0.3501 WALLET_RPC_ON_MAIN_THREAD): manualBuy/manualSell
     * preflight read `if (cached>0) cached else w.getSolBalance()`. When the
     * cached balance was 0.0 AND the call ran on the UI/Main thread (button
     * handler), getSolBalance()'s V5.9.771 main-thread guard THREW, the catch
     * swallowed it ‚Üí preflight saw 0.0 SOL and could mis-toast "insufficient
     * SOL" or skip the balance guard on a live trade. Dangerous for 10 live
     * testers.
     *
     * Fix at source: never invoke the throwing RPC path on Main. Prefer the
     * cached value; if empty, fall back to WalletManager's last published
     * state (exactly what the top bar shows). Only when we are NOT on Main do
     * we allow the on-demand RPC. No blocking call is ever issued on the UI
     * thread.
     */
    private fun livePreflightWalletSol(w: SolanaWallet?): Double {
        val cached = try {
            com.lifecyclebot.engine.WalletManager.getInstance(applicationContext).state.value.solBalance
        } catch (_: Throwable) { 0.0 }
        if (cached > 0.0) return cached
        val onMain = android.os.Looper.myLooper() === android.os.Looper.getMainLooper()
        if (onMain) {
            // Do NOT trip the RPC guard on Main. Use whatever WalletManager
            // last published (may be 0.0 on a brand-new wallet ‚Äî caller still
            // gets a safe, non-throwing value and a fresh async refresh will
            // populate it shortly).
            return try {
                com.lifecyclebot.engine.WalletManager.getInstance(applicationContext)
                    .state.value.solBalance
            } catch (_: Throwable) { 0.0 }
        }
        return try { w?.getSolBalance() ?: 0.0 } catch (_: Throwable) { 0.0 }
    }

    // V5.9.1557b ‚Äî keep singleton monitor startup OUT of botLoop's coroutine
    // state machine. Inline launches made the already-huge botLoop trip Kotlin's
    // CoroutineTransformer StackOverflowError in release CI.
    private fun startSingletonRuntimeMonitors() {
        ensureSpecialistWorkers6647()
        // V5.0.8795 ‚Äî the Hyperliquid trend desk runs on its own low-priority thread (paper always; live only when allowed)
        try { com.lifecyclebot.hyperliquid.HlDesk.ensureStarted(applicationContext) } catch (_: Throwable) {}
        try { com.lifecyclebot.xstocks.XsDesk.ensureStarted(applicationContext) } catch (_: Throwable) {}   // V5.0.8802 ‚Äî xStocks spot desk
        // V5.0.7272 ¬ßTHE_1HZ_LOOP_SHARED_THREE_THREADS_WITH_815_BLOCKING_CASCADES.
        //
        // 5.0.7271 at 352 s: hotTicks7270=48, OPEN_POS_TICK=44, ten of
        // twenty-one positions with no mark for 285 s, RISK_CLOCK_BLOCKED
        // MARK_STALE=6421, and a +1254% runner unbanked because the fan-out
        // that would have corroborated it runs inside this loop. Both loops
        // below were launched on exitWorkerScope6647, a fixed pool of THREE
        // threads that also carries the twelve specialist workers and, at the
        // canonical exit feed, one mark-refresh coroutine per stale position
        // (CANONICAL_EXIT_MARK_REFRESH_QUEUED_6513=815). Each of those runs the
        // serial Birdeye ‚Üí DexScreener ‚Üí BirdeyeOracle ‚Üí pump.fun cascade with
        // network timeouts, blocking. 815 √ó ~3 s on 3 threads over 352 s is
        // the pool at more than twice capacity, and the coroutine that prices
        // held positions once a second got a thread for the last minute.
        //
        // 7271 made this visible rather than causing it: before, the pair
        // poll re-dated every stale seed as a fresh DexScreener quote, so
        // nothing was ever "stale", nothing was queued, and the loop was fed
        // a lie at 1 Hz. Honest staleness produced the refresh storm, and
        // the storm starved the loop that ends staleness.
        //
        // The two latency-critical loops move to the elastic IO dispatcher
        // (same service job, so stop still cancels them); the refresh jobs
        // move there too (see the exit feed). The exit-policy pool keeps the
        // specialist workers, which is what it was sized for.
        try {
            if (rapidStopLossMonitorJob?.isActive != true) {
                rapidStopLossMonitorJob = scope.launch(hotPathDispatcher7807 + CoroutineName("rapid-stop-6647")) { rapidStopLossMonitor() }
            }
        } catch (_: Throwable) {}
        try {
            if (openPositionTickJob?.isActive != true) {
                openPositionTickJob = scope.launch(hotPathDispatcher7807 + CoroutineName("open-mark-6647")) {
                    openPositionTickLoop(openPosLoopGeneration7283.incrementAndGet())
                }
            }
        } catch (_: Throwable) {}
        // V5.0.8418 ‚Äî the mark loop's supervision no longer depends on the bot loop cycling.
        try { HotExitWatchdog8418.start8418 { hotExitWatchdogTick8418() } } catch (_: Throwable) {}
        try { CashbackClaim9120.start9120() } catch (_: Throwable) {}   // V5.0.9120 ‚Äî claim our own cashback (Cashback coins pay the trader the creator fee)
    }

    /**
     * V5.0.7283 ¬ßTHE LOOP THAT TICKED FORTY-THREE TIMES IN TWENTY MINUTES.
     *
     * 5.0.7281: hotTicks7270=43 in 1192 s with lastGapMs=1003 and
     * maxGapMs=5001 ‚Äî every iteration that returned did so in under five
     * seconds, and the forty-third never returned. 39 held, 33 with no fresh
     * mark, HELD_STALE_TIMEOUT_REFRESH_ONLY=7396, a +1408% runner unbanked.
     * maybeHealHotExit reset the exit lease 25 times; nothing looked at the
     * loop that prices the positions the exits read. Called once per bot
     * cycle beside it. A loop whose current iteration has run past
     * OPEN_POS_LOOP_STALL_MS, or whose job is no longer active while the
     * service runs, is named with its phase and the frames of the thread it
     * started on (ExitSweepTiming7264), cancelled, and relaunched on the next
     * generation. The stuck iteration, if it ever returns, may not write.
     */
    private fun superviseOpenPositionTickLoop7283(openCount: Int, nowMs: Long) {
        // V5.0.8418 ‚Äî the bot loop and HotExitWatchdog8418 both call this; one pass at a time.
        val ran8418 = openPosSuperviseGate8418.runExclusive { superviseOpenPositionTickLoopPass8418(openCount, nowMs) }
        if (!ran8418) HotExitWatchdog8418.noteSkippedBusy8418()
    }

    private val openPosSuperviseGate8418 = HotExitWatchdog8418.Gate8418()

    /**
     * V5.0.8418 ‚Äî the watchdog's pass, on its own thread: supervise the mark loop and bound the per-mint stamp maps,
     * whether or not the bot loop is cycling.
     */
    private fun hotExitWatchdogTick8418() {
        if (!status.running) return
        val now = System.currentTimeMillis()
        val open = try { com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.openPositions().size } catch (_: Throwable) { 0 }
        superviseOpenPositionTickLoop7283(open, now)
        boundServiceStamps8418(now)
    }

    private fun superviseOpenPositionTickLoopPass8418(openCount: Int, nowMs: Long) {
        if (!status.running) return
        val job = openPositionTickJob ?: return
        val inFlightMs = try {
            com.lifecyclebot.engine.truth.ExitSweepTiming7264.hotTickInFlightMs7283(nowMs)
        } catch (_: Throwable) { 0L }
        val dead = !job.isActive
        val stalled = !dead && inFlightMs >= OPEN_POS_LOOP_STALL_MS_7283
        if (!dead && !stalled) return
        if (nowMs - lastOpenPosLoopRelaunchMs7283 < OPEN_POS_LOOP_RELAUNCH_MIN_GAP_MS_7283) return
        lastOpenPosLoopRelaunchMs7283 = nowMs
        val state = if (dead) "DEAD" else "STALLED"
        val phase = try { com.lifecyclebot.engine.truth.ExitSweepTiming7264.hotTickPhase7283() } catch (_: Throwable) { "-" }
        val top = try { com.lifecyclebot.engine.truth.ExitSweepTiming7264.hotTickThreadTop7283(8) } catch (_: Throwable) { "-" }
        try { com.lifecyclebot.engine.truth.ExitSweepTiming7264.onHotTickStall7283(state, phase, inFlightMs, top) } catch (_: Throwable) {}
        try {
            PipelineHealthCollector.labelInc("OPEN_POS_LOOP_${state}_RELAUNCHED_7283")
            ForensicLogger.lifecycle(
                "OPEN_POS_LOOP_RELAUNCHED_7283",
                "state=$state open=$openCount inFlightMs=$inFlightMs phase=$phase $top action=cancel_and_relaunch_next_generation",
            )
        } catch (_: Throwable) {}
        ErrorLogger.warn("BotService", "üì° open-position tick loop $state (inFlight=${inFlightMs}ms phase=$phase) ‚Äî relaunching")
        if (!dead) {
            try { job.cancel(CancellationException("OPEN_POS_LOOP_STALLED_7283")) } catch (_: Throwable) {}
        }
        try {
            openPositionTickJob = scope.launch(hotPathDispatcher7807 + CoroutineName("open-mark-7283")) {
                openPositionTickLoop(openPosLoopGeneration7283.incrementAndGet())
            }
        } catch (_: Throwable) {}
    }

    // V5.0.7288 ¬ßA SELL MAY NOT HOLD THE MARK LOOP.
    //
    // 5.0.7287 at 1677 s: the 1 Hz mark loop ran five iterations. The fifth
    // entered the tick-lock for one mint (phase=tick_lock:chudAJvq), called
    // executor.requestSell synchronously, and never came back; 57 of 61 held
    // positions went stale, no exit could fire on a stale mark, cash stayed
    // locked in them, and the crypto trader starved behind its exposure cap.
    // The three sells this loop issues (crash-proof route, tick hard floor,
    // tick profit lock) are now dispatched on the IO pool. One in flight per
    // mint; a sell still in flight after 60 s may be re-requested, so a hung
    // sell cannot pin its mint forever. The loop goes on pricing the book.
    private val offLoopSellsInFlight7288 = java.util.concurrent.ConcurrentHashMap<String, com.lifecyclebot.engine.sell.SellLot.Dispatch>()
    private val protectiveHandoff9311 = ProtectiveExitHandoff9311()
    // V5.0.7392 ‚Äî the highest profit-lock floor each position has earned, keyed
    // "mint|entryTime". The floor was recomputed from the current tick, so a
    // stale or skipped tick could never remember a lock it had already earned.
    private val tickLockFloor7392 = java.util.concurrent.ConcurrentHashMap<String, Double>()
    // Display only. A retained level does not imply that a sell is currently eligible.
    internal fun savedTickFloor9495(comparisonKey: String): Double? = tickLockFloor7392[comparisonKey]
    private val OFF_LOOP_SELL_RETRY_MS_7288 = 60_000L

    // V5.0.8387 ‚Äî a queued emergency-class sell is retried on the emergency pool at its retry rung (2 s first), not at the
    // next main-loop pass (8385: 21 s mean / 177 s max loop; FbbLXq queued 35.3 s). Same requestSell, same CloseLease.
    private val urgentSellRetryAt8387 = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private fun urgentPendingSell8387(mint: String, reason: String) {
        val now = System.currentTimeMillis()
        val delayMs = com.lifecyclebot.engine.sell.ProtectiveExitClass7807.emergencyRetryDelayMs(1)   // first rung; the queue carries the attempt count
        val prior = urgentSellRetryAt8387[mint]
        if (prior != null && now - prior < delayMs) { try { PipelineHealthCollector.labelInc("PENDING_SELL_URGENT_COALESCED_8387") } catch (_: Throwable) {}; return }
        urgentSellRetryAt8387[mint] = now
        if (urgentSellRetryAt8387.size > 256) urgentSellRetryAt8387.entries.removeIf { now - it.value > 10L * 60_000L }
        scope.launch(com.lifecyclebot.engine.sell.EmergencyExitDispatcher7807.forReason(reason) + CoroutineName("urgent-sell-8387")) {
            kotlinx.coroutines.delay(delayMs)
            val sell = PendingSellQueue.take8387(mint) ?: return@launch
            val ts = synchronized(status.tokens) { status.tokens[mint] }
            if (ts == null || !ts.position.isOpen || ts.position.isPaperPosition) { PendingSellQueue.remove(mint); return@launch }
            val wallet = try { com.lifecyclebot.engine.WalletManager.getWallet() } catch (_: Throwable) { null }
            if (wallet == null) { PendingSellQueue.requeue(sell); return@launch }
            try {
                PipelineHealthCollector.labelInc("PENDING_SELL_URGENT_RETRY_8387")
                ForensicLogger.lifecycle("PENDING_SELL_URGENT_RETRY_8387", "mint=${mint.take(10)} reason=${sell.reason.take(60)} attempt=${sell.retryCount} waitedMs=${System.currentTimeMillis() - now}")
                executor.requestSell(ts, com.lifecyclebot.engine.sell.CloseLease.canonicalReason(sell.reason), wallet, wallet.getSolBalance())
            } catch (e: Exception) {
                PendingSellQueue.requeue(sell)
                ErrorLogger.warn("BotService", "urgent sell retry failed: ${sell.symbol} | ${e.message?.take(60)}")
            }
        }
    }
    // V5.0.9430 ‚Äî a queued non-emergency sell is retried at the B1 5 s cap (ProtectiveExitClass7807.capNormalWindowMs), not at
    //    the main loop's next pass (LDR +14 s -> +235 s, PUMPCHAN +0.3 s -> +251 s, 63jD +238 s -> +433 s). Same requestSell,
    //    same CloseLease and sell locks; take8387 gives each queued sell to one retry only.
    private val normalSellRetryAt9430 = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private fun normalPendingSell9430(mint: String, reason: String) {
        val now = System.currentTimeMillis()
        val delayMs = com.lifecyclebot.engine.sell.ProtectiveExitClass7807.capNormalWindowMs(Long.MAX_VALUE)
        val prior = normalSellRetryAt9430[mint]
        if (prior != null && now - prior in 0L until delayMs) { try { PipelineHealthCollector.labelInc("PENDING_SELL_NORMAL_COALESCED_9430") } catch (_: Throwable) {}; return }
        normalSellRetryAt9430[mint] = now
        if (normalSellRetryAt9430.size > 256) normalSellRetryAt9430.entries.removeIf { now - it.value > 10L * 60_000L }
        scope.launch(com.lifecyclebot.engine.sell.EmergencyExitDispatcher7807.forReason(reason) + CoroutineName("normal-sell-9430")) {
            kotlinx.coroutines.delay(delayMs)
            val sell = PendingSellQueue.take8387(mint) ?: return@launch   // the main loop took it first
            val ts = synchronized(status.tokens) { status.tokens[mint] }
            if (ts == null || !ts.position.isOpen || ts.position.isPaperPosition) { PendingSellQueue.remove(mint); return@launch }
            val wallet = try { com.lifecyclebot.engine.WalletManager.getWallet() } catch (_: Throwable) { null }
            if (wallet == null) { PendingSellQueue.requeue(sell); return@launch }
            try {
                PipelineHealthCollector.labelInc("PENDING_SELL_NORMAL_RETRY_9430")
                ForensicLogger.lifecycle("PENDING_SELL_NORMAL_RETRY_9430", "mint=${mint.take(10)} reason=${sell.reason.take(60)} attempt=${sell.retryCount} waitedMs=${System.currentTimeMillis() - now}")
                executor.requestSell(ts, com.lifecyclebot.engine.sell.CloseLease.canonicalReason(sell.reason), wallet, wallet.getSolBalance())
            } catch (e: Exception) {
                PendingSellQueue.requeue(sell)
                ErrorLogger.warn("BotService", "normal sell retry failed: ${sell.symbol} | ${e.message?.take(60)}")
            }
        }
    }
    /** V5.0.9465 ‚Äî the existing normal retry cadence also wakes definitive, unsubmitted provider failures. */
    private fun normalUnsubmittedSell9465(retry: com.lifecyclebot.engine.sell.NoSignatureLease8315.Retry9465) {
        val owner = com.lifecyclebot.engine.sell.NoSignatureLease8315
        if (!scope.isActive || !status.running || isShuttingDown) { owner.release9465(retry); return }
        val job9465 = scope.launch(com.lifecyclebot.engine.sell.EmergencyExitDispatcher7807.forReason(retry.reason) +
            CoroutineName("normal-unsubmitted-sell-9465")) {
            kotlinx.coroutines.delay((retry.dueAtMs - System.currentTimeMillis()).coerceAtLeast(0L))
            if (!owner.take9465(retry, System.currentTimeMillis())) return@launch
            val ts = synchronized(status.tokens) { status.tokens[retry.key.mint] } ?: return@launch
            fun current9465(): Boolean = owner.current9465(retry, ts.mint, ts.position,
                BotRuntimeController.currentGeneration(), RuntimeModeAuthority.isPaper(), status.running && !isShuttingDown)
            fun pendingSignature9465(): Boolean =
                com.lifecyclebot.network.SignedTxLedger8085.unresolvedFor(ts.mint, "SELL") != null ||
                    TradeVerifier.activeSellSig(ts.mint) != null ||
                    com.lifecyclebot.engine.sell.LivePositionCloseAuthority.isTerminalOrClosing(ts.mint)
            if (!current9465() || pendingSignature9465()) return@launch
            try {
                val wallet = WalletManager.getWallet()
                if (wallet == null) {
                    owner.retryUnsubmitted9465(ts.mint, retry.lot, retry.reason, retry.key.generation, false)
                    return@launch
                }
                val sol9465 = wallet.getSolBalance()
                // Balance reads may outlive a stop/start or re-entry. Keep the original lot through the sell door.
                if (!current9465() || pendingSignature9465()) return@launch
                PipelineHealthCollector.labelInc("NORMAL_NO_SIGNATURE_RETRY_9465")
                ForensicLogger.lifecycle("NORMAL_NO_SIGNATURE_RETRY_9465",
                    "mint=${ts.mint} position=${retry.key.positionId} generation=${retry.key.generation} reason=${retry.reason} waitedMs=${System.currentTimeMillis() - retry.queuedAtMs}")
                executor.requestSell(ts, retry.reason, wallet, sol9465, expectedLot = retry.lot)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (current9465() && !pendingSignature9465())
                    owner.retryUnsubmitted9465(ts.mint, retry.lot, retry.reason, retry.key.generation, false)
                ErrorLogger.warn("BotService", "normal unsubmitted retry failed: ${ts.symbol} | ${e.message?.take(60)}")
            }
        }
        // Also releases a launch cancelled before its body starts; an older completion cannot erase its successor.
        job9465.invokeOnCompletion { owner.release9465(retry) }
    }
    private val RAPID_WAKE_PCT_8008 = -10.0

    /**
     * V5.0.7745 ‚Äî a watched smart-money wallet selling at least half of its
     * holding of a mint the bot holds is the leader's thesis ending (the same
     * reading ModeSpecificExits gives a copy trade: "leader flow invalidated").
     * The position is exited with a STOP reason so the live minimum hold does
     * not delay it.
     */
    private fun smartMoneySellExit7745(sells: List<com.lifecyclebot.network.HeliusPushSwapParser7277.DetectedSell>) {
        if (sells.isEmpty()) return
        for (s in sells) {
            try {
                PipelineHealthCollector.labelInc("SMART_MONEY_PUSH_SELL_DETECTED_7745")
                com.lifecyclebot.engine.truth.NamedTraders9020.noteSell9020(s.mint, s.wallet)   // V5.0.9020
                val ts = status.tokens[s.mint] ?: continue
                if (!ts.position.isOpen || s.soldFraction < 0.5) continue
                val now = System.currentTimeMillis()
                if (now - (modeExitAttemptMs7744[s.mint] ?: 0L) < 20_000L) continue
                modeExitAttemptMs7744[s.mint] = now
                PipelineHealthCollector.labelInc("SMART_MONEY_EXIT_ACTED_7745")
                ForensicLogger.lifecycle("SMART_MONEY_EXIT_7745", "mint=${s.mint.take(10)} symbol=${ts.symbol} wallet=${s.wallet.take(8)} soldPct=${(s.soldFraction * 100).toInt()} sol=${"%.3f".format(s.solReceived)}")
                val cfgS = ConfigStore.load(applicationContext)
                requestSellOffLoop7288(ts, "SMART_MONEY_EXIT_STOP_7745_SOLD${(s.soldFraction * 100).toInt()}PCT", walletManager.getWallet(), status.getEffectiveBalance(cfgS.paperMode))
            } catch (_: Throwable) {}
        }
    }

    private val modeExitAttemptMs7744 = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /**
     * V5.0.8926 ‚Äî owner, 22 Nov 02:09: "if it gets liq pulled im going to be very pissed of". The held coin's own pool is
     * watched (LpPull8926: its liquidity units move only on an add or a withdrawal); 30 %+ pulled below the watched peak sells
     * the whole position at once as an emergency stop (the reason carries LP_PULL and LIQ_DRAIN: ProtectiveExitClass7807,
     * RunnerExitContract8136 and every hold rule read it as an emergency). One attempt per mint per 2 s rung.
     */
    /** V5.0.9445 ‚Äî owner 12 Dec 01:21 "watch them selling off": a wallet that held 5 %+ at entry sold 20 % of it -> sell now. */
    private fun bigHolderSellExit9445(ts: com.lifecyclebot.data.TokenState, wallet: com.lifecyclebot.network.SolanaWallet?, walletSol: Double) {
        try {
            if (!ts.position.isOpen) { com.lifecyclebot.engine.truth.BigHolderWatch9445.release(ts.mint); return }
            val now = System.currentTimeMillis()
            val gain9446 = if (ts.position.entryPrice > 0.0 && ts.lastPrice > 0.0) (ts.lastPrice / ts.position.entryPrice - 1.0) * 100.0 else Double.NaN
            val reason = com.lifecyclebot.engine.truth.BigHolderWatch9445.check(ts.mint, ts.position.entryTime, now, gain9446) ?: return   // V5.0.9446 ‚Äî shadow unless live
            if (now - (modeExitAttemptMs7744[ts.mint] ?: 0L) < com.lifecyclebot.engine.sell.ProtectiveExitClass7807.emergencyRetryDelayMs(1)) return
            modeExitAttemptMs7744[ts.mint] = now
            ForensicLogger.lifecycle("BIG_HOLDER_SELLING_9445", "mint=${ts.mint.take(10)} symbol=${ts.symbol} reason=$reason")
            requestSellOffLoop7288(ts, reason, wallet, walletSol)
        } catch (_: Throwable) {}
    }

    private fun lpPullExit8926(ts: com.lifecyclebot.data.TokenState, wallet: com.lifecyclebot.network.SolanaWallet?, walletSol: Double) {
        try {
            if (!ts.position.isOpen) return
            val pool = ts.tokenMap.poolAddress.ifBlank { ts.lastPricePoolAddr.ifBlank { ts.pairAddress } }
            val drop = com.lifecyclebot.engine.truth.LpPull8926.check8926(ts.mint, pool) ?: return
            val now = System.currentTimeMillis()
            if (now - (modeExitAttemptMs7744[ts.mint] ?: 0L) < com.lifecyclebot.engine.sell.ProtectiveExitClass7807.emergencyRetryDelayMs(1)) return
            modeExitAttemptMs7744[ts.mint] = now
            val reason = "${com.lifecyclebot.engine.truth.LpPull8926.REASON_8926}_DROP${drop.toInt()}PCT"
            PipelineHealthCollector.labelInc("LP_PULL_EXIT_ACTED_8926")
            ForensicLogger.lifecycle("LP_PULL_EXIT_8926", "mint=${ts.mint.take(10)} symbol=${ts.symbol} pool=${pool.take(10)} dropPct=${drop.toInt()}")
            if (requestSellOffLoop7288(ts, reason, wallet, walletSol)) com.lifecyclebot.engine.truth.LpPull8926.noteActed8926(pool)
        } catch (_: Throwable) {}
    }

    /**
     * V5.0.7744 ‚Äî ModeSpecificExits' per-trade-type exits (ignition failed,
     * liquidity draining, reversal reclaim failed, whale band broken, whale or
     * leader flow gone, post-graduation liquidity collapse, trend broken, learned
     * timeout) were computed for every held position and only logged. IMMEDIATE
     * (structure / integrity) now sells; URGENT sells unless a TradePlan7739 plan
     * owns the position, so a generic timeout cannot cut a plan short of its own
     * horizon. A partial exitPct sells that share. One attempt per mint per 20 s.
     */
    private fun actOnModeExit7744(
        ts: com.lifecyclebot.data.TokenState,
        rec: ModeSpecificExits.ExitRecommendation,
        wallet: com.lifecyclebot.network.SolanaWallet?,
        walletSol: Double,
    ) {
        try {
            val pos = ts.position
            if (!rec.shouldExit || !pos.isOpen) return
            val immediate = rec.urgency == ModeSpecificExits.ExitUrgency.IMMEDIATE
            if (!immediate && rec.urgency != ModeSpecificExits.ExitUrgency.URGENT) return
            if (!immediate && com.lifecyclebot.engine.truth.TradePlan7739.planFor(ts.mint, pos.entryTime) != null) return
            val now = System.currentTimeMillis()
            // V5.0.7807 ‚Äî B1: IMMEDIATE (MODE_EXIT_STOP_7744) is class 3 -> 2s rung; URGENT caps at 15s (was 20s).
            if (now - (modeExitAttemptMs7744[ts.mint] ?: 0L) <
                com.lifecyclebot.engine.sell.ProtectiveExitClass7807.retryDelayMs(if (immediate) "MODE_EXIT_STOP_7744" else "MODE_EXIT_7744", 1, 20_000L)) return
            modeExitAttemptMs7744[ts.mint] = now
            if (modeExitAttemptMs7744.size > 1_000) modeExitAttemptMs7744.entries.removeIf { now - it.value > 3_600_000L }
            val tag = rec.reason.uppercase().replace(Regex("[^A-Z0-9]+"), "_").trim('_').take(70)
            // IMMEDIATE carries STOP so the live minimum hold does not delay a structural exit.
            val reason = if (immediate) "MODE_EXIT_STOP_7744_$tag" else "MODE_EXIT_7744_$tag"
            PipelineHealthCollector.labelInc(if (immediate) "MODE_EXIT_IMMEDIATE_ACTED_7744" else "MODE_EXIT_URGENT_ACTED_7744")
            ForensicLogger.lifecycle("MODE_EXIT_ACTED_7744", "mint=${ts.mint.take(10)} symbol=${ts.symbol} urgency=${rec.urgency} exitPct=${rec.exitPct.toInt()} reason=${rec.reason.take(120)}")
            if (rec.exitPct in 1.0..98.9) {
                // V5.0.9511 ‚Äî a live sale starts on its own threads (LiveSellLane9511); paper keeps the IO launch.
                val sale9511: suspend () -> Boolean = {
                    val r9511: Any? = try { executor.requestPartialSellConfirmed6566(ts, rec.exitPct / 100.0, reason, wallet, walletSol) } catch (_: Throwable) {}
                    (r9511 as? Executor.PartialSellReceipt6566)?.applied == true
                }
                if (!LiveSellLane9511.launch9511(scope, ts.position.isPaperPosition, ts.mint, reason, sale9511)) scope.launch(Dispatchers.IO) {
                    sale9511()
                }
            } else {
                requestSellOffLoop7288(ts, reason, wallet, walletSol)
            }
        } catch (_: Throwable) {}
    }

    private val planExitAttemptMs7739 = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /**
     * V5.0.7739 ‚Äî the exit a position's plan owes on this tick, or null. An
     * unconfirmed sub -50% read is not a price (the tick's phantom rule).
     */
    /** V5.0.7766 ‚Äî the plan's first target must clear the one round-trip cost for this position (was a fixed 4%). */
    private fun planCostPct7766(ts: com.lifecyclebot.data.TokenState): Double = try {
        // V5.0.8048 ‚Äî the sell door's own floor (NetEdge8030: the measured-or-model round trip + 1%). The plan and the
        // profit locks priced the model cost alone (lock at cost+0.5), always under the door's floor, so a lock could
        // never sell green. A lock at this break-even clears the door.
        // V5.0.8337 ‚Äî passes ts.mint so the curve's virtual depth prices the impact (depthUsdForImpact8337 inside costPct8030).
        com.lifecyclebot.engine.truth.NetEdge8030.exitFloorPct8030(com.lifecyclebot.engine.truth.NetEdge8030.costPct8030(
            ts.position.tradingMode.ifBlank { "UNKNOWN" }, ts.position.costSol, com.lifecyclebot.engine.truth.LiquidityTruth8037.hydrate8037(ts), ts.mint, ts.lastMcap))
    } catch (_: Throwable) { PLAN_COST_PCT_7739 }

    /**
     * V5.0.7928 ‚Äî the fluid stop, but a profit lock never sits below the round trip.
     * The 9 Oct live export: winners cut at +1.6..+3.8% gross (a scratch or a loss
     * net of cost) by a trail that armed at a 3% peak, while losers ran to -15%.
     * A positive floor under cost+0.5 either locks at net break-even (peak cleared it
     * by 1.5 pts) or is not armed yet (the pre-trail stop applies).
     */
    private fun fluidStop7928(
        ts: com.lifecyclebot.data.TokenState, modeDefaultStop: Double, currentPnlPct: Double, peakPnlPct: Double,
        holdTimeSeconds: Double, volatility: Double, lane: String, returnBasis9465: String? = null,
    ): Double {
        val raw = com.lifecyclebot.v3.scoring.FluidLearningAI.getDynamicFluidStop(modeDefaultStop, currentPnlPct, peakPnlPct, holdTimeSeconds, volatility, lane)
        // V5.0.7935 ‚Äî a runner under its give-back arm peak keeps its room, but a
        // winner that cleared the round trip by a margin never closes red.
        val laneDeferred = try { RunnerExitProfile7277.deferGiveBackLock(lane, peakPnlPct) && !ExitStyle9175.slides9175(ts.mint) } catch (_: Throwable) { false }   // V5.0.9175
        // V5.0.7955 ‚Äî the position's learned exit plan: a runner setup holds like DIAMOND_HANDS
        // in any lane, a pop-and-fade setup never waits, and the lock trails at the learned width.
        val plan7955 = try { ExitProfile7955.planFor7955(ts) } catch (_: Throwable) { null }
        val runnerDeferred = ExitProfile7955.deferGiveBack7955(plan7955, laneDeferred, peakPnlPct)
        // V5.0.9465 ‚Äî NET_SOL_ON_COST already includes entry basis and the quoted exit leg. Raw callers keep cost.
        val costPct = if (returnBasis9465 == com.lifecyclebot.engine.truth.ExitReturnBasis9465.NET_SOL_ON_COST) 0.0 else planCostPct7766(ts)
        val stop = ExitDoctrine8169.runnerAwareStop8169(ts, raw, peakPnlPct, costPct, runnerDeferred) {  // V5.0.8169 ‚Äî + the deferred runner's protective floor
            com.lifecyclebot.v3.scoring.FluidLearningAI.getDynamicFluidStop(modeDefaultStop, currentPnlPct, minOf(peakPnlPct, 2.9), holdTimeSeconds, volatility, lane)
        }
        return ExitProfile7955.applyTrail7955(plan7955, stop, peakPnlPct, costPct)
    }

    private data class RapidFluidLevels9465(val lossStop: Double, val profitStop: Double, val profitNow: Double)

    /** Same existing pre-trail loss rule and profit-floor rule, with explicit independent units. No I/O is added.
     * A missing economic quote cannot remove the raw loss stop; it also cannot borrow an old peak for profit. */
    private fun rapidFluidLevels9465(
        ts: TokenState, rawPnl: Double, paperPeak: Double,
        profit: com.lifecyclebot.engine.truth.PositionDisplayTruth8078.ProfitReturn9465?,
        modeDefaultStop: Double, holdTimeSeconds: Double, volatility: Double,
    ): RapidFluidLevels9465 {
        val lane = ts.position.tradingMode
        if (ts.position.isPaperPosition) {
            val stop = fluidStop7928(ts, modeDefaultStop, rawPnl, paperPeak, holdTimeSeconds, volatility, lane)
            return RapidFluidLevels9465(if (stop <= 0.0) stop else Double.NaN,
                if (stop > 0.0) stop else Double.NaN, rawPnl)
        }
        // This is fluidStop7928's existing preTrail callback, in its raw-price basis. The 2.9 cap keeps it in the
        // pre-profit branch; the actual loss width, volatility, age and lane learning are unchanged.
        val rawPeak = PositionPersistence.nativePeak9465(ts.position.entryPrice, ts.position.highestPrice)
        val lossStop = com.lifecyclebot.v3.scoring.FluidLearningAI.getDynamicFluidStop(modeDefaultStop, rawPnl,
            minOf(rawPeak, 2.9), holdTimeSeconds, volatility, lane).takeIf { it.isFinite() && it <= 0.0 } ?: Double.NaN
        val profitStop = if (profit == null) Double.NaN else fluidStop7928(ts, modeDefaultStop, profit.pnlPct,
            profit.peakPct, holdTimeSeconds, volatility, lane, profit.returnBasis).takeIf { it > 0.0 } ?: Double.NaN
        return RapidFluidLevels9465(lossStop, profitStop, profit?.pnlPct ?: Double.NaN)
    }

    /** V5.0.8489 ‚Äî the tick profit lock arms its full give-back floor at half the lane's learned target (hold target x tpMult). */
    private fun tickLockArm8489(ts: com.lifecyclebot.data.TokenState): Double = try {
        val lane = ts.position.tradingMode
        val target = HoldingLogicLayer.getHoldParams(lane).targetProfitPct
        val mult = try { com.lifecyclebot.engine.learning.LaneExitTuner.getTpMult(lane) } catch (_: Throwable) { 1.0 }
        (target * mult * 0.5).takeIf { it.isFinite() && it > 0.0 } ?: 0.0
    } catch (_: Throwable) { 0.0 }

    /** V5.0.7935 ‚Äî a plan that banked its first target trails the remainder under structure. */
    private fun planTrailsRemainder7935(ts: com.lifecyclebot.data.TokenState): Boolean = try {
        com.lifecyclebot.engine.truth.TradePlan7739.planFor(ts.mint, ts.position.entryTime)?.firstTargetTaken == true
    } catch (_: Throwable) { false }

    /** V5.0.7928 ‚Äî a stop that fires above entry is a profit lock; below, a stop. */
    private fun rapidStopKind7928(stopPct: Double): String = if (stopPct > 0.0) "TRAILING" else "FLUID"

    /** V5.0.8536 ‚Äî the fluid stop never sits inside this coin's round trip + noise (CostBandExit8536); hard floors are separate. */
    private fun fluidStopOutsideCostBand8536(ts: com.lifecyclebot.data.TokenState, stopPct: Double): Double {
        val cost = try { com.lifecyclebot.engine.truth.NetEdge8030.entryCostPct8136(ts, ts.position.tradingMode) } catch (_: Throwable) { Double.NaN }
        val widened = com.lifecyclebot.engine.truth.CostBandExit8536.stopFloorPct(stopPct, cost)
        if (widened != stopPct) try { PipelineHealthCollector.labelInc("FLUID_STOP_WIDENED_OUT_OF_COST_BAND_8536") } catch (_: Throwable) {}
        return widened
    }

    /** V5.0.7792 ‚Äî 7791's Moonshot mcap zone (fluid floor .. MAX_MARKET_CAP_USD). */
    // V5.0.8105 ‚Äî the lane's buy door applies the desk's native-veto retirement (SpecialistBrainBridge7542.doorRetires8105)
    // and names every in-lane refusal on the specialist liveness row, so a lane that evaluates but never intends shows why.
    private fun laneDoor8105(lane: String, eligible: Boolean, reason: String, mint: String = ""): Boolean {
        if (eligible) return false
        // V5.0.8113 ‚Äî or a run the bot confirms live (re-entry ticket / runner grab) ‚Äî the same lane-fit refusals only.
        val runner8113 = mint.isNotBlank() && SpecialistBrainBridge7542.nativeRuleRetirable8048(reason) &&
            (try { RunnerPlay8018.ticketActive8018(mint) } catch (_: Throwable) { false })
        // V5.0.8343 ‚Äî or the grab lane admitted this mint for this lane on its own evidence (mandate refusals only, never safety).
        val grab8343 = mint.isNotBlank() && RunnerGrabLane8343.mandateRefusal8343(reason) && RunnerGrabLane8343.admitted8343(mint, lane)
        // V5.0.9249 ‚Äî a live runner-hunter pick the grab lane admitted: the host's cap / age / liquidity floor does not stop it
        val grabPick9249 = mint.isNotBlank() && RunnerGrabLane8343.pickMandate9249(reason, mint) && RunnerGrabLane8343.admitted8343(mint, lane)
        // V5.0.8869 ‚Äî or the forecast answered this lane's adaptable no on this coin in the fresh desk snapshot.
        val edge8869 = mint.isNotBlank() && SpecialistBrainBridge7542.nativeRuleRetirable8048(reason) &&
            SpecialistBrainBridge7542.edgeRetiredFor8869(mint, lane)
        // V5.0.9270 ‚Äî a lane's liquidity / cap floor follows its own per-coin record (PerCoinTruth9256.floorAside9270)
        val floor9270 = mint.isNotBlank() && com.lifecyclebot.engine.truth.PerCoinTruth9256.floorAside9270(reason, mint, lane)
        val retired = runner8113 || grab8343 || grabPick9249 || edge8869 || floor9270 || SpecialistBrainBridge7542.doorRetires8105(lane, false, reason) { rule, l ->
            com.lifecyclebot.engine.cortex.Cortex7885.vetoRefusesWinners8006(rule, l) ||
                com.lifecyclebot.engine.truth.FilterLedger9078.refusesWinners9078(rule, l, mint9110 = mint)   // V5.0.9078 ‚Äî the door honours the ledger too (9110: on the coin's own market)
        }
        try {
            SpecialistOwnership7951.notePreIntent7951(lane, (if (retired) "LANE_VETO_RETIRED_8105_" else "LANE_") + DecisionReasons8031.rule8031(reason))
            if (retired) PipelineHealthCollector.labelInc("LANE_DOOR_VETO_RETIRED_8105_$lane")
            if (edge8869) PipelineHealthCollector.labelInc("LANE_DOOR_EDGE_MODEL_8869_$lane")
        } catch (_: Throwable) {}
        return retired
    }

    /** Recheck physical native criteria first; the carried inverse can change only its late score verdict. */
    private fun operatorQualityAssessment8522(ts: com.lifecyclebot.data.TokenState,
                                               inputs: SpecialistMarketInputs8522.Read): com.lifecyclebot.v3.scoring.QualityTraderAI.QualitySignal {
        val liquidity9467 = ts.lastLiquidityUsd
        val liquidityContext9467 = SpecialistBrainBridge7542.liquidityContext9467(ts, "QUALITY")
        val raw = com.lifecyclebot.v3.scoring.QualityTraderAI.evaluate(
            mint = ts.mint, symbol = ts.symbol, currentPrice = inputs.price, marketCapUsd = ts.lastMcap,
            liquidityUsd = liquidity9467, buyPressure = (inputs.buyPressurePct ?: 50.0).toInt(),
            tokenAgeMinutes = inputs.age.inputMinutes, holderCount = ts.peakHolderCount.coerceAtLeast(0),
            topHolderPct = laneTopHolderPct7809(ts), v3Score = inputs.v3Score, isMeme = false,
            learnedLiquidityContext9467 = liquidityContext9467,
        )
        val (eligible, reason) = SpecialistInputParity8527.ageDecision8527("QUALITY", raw.shouldEnter, raw.reason, inputs.age)
        return NativeOpportunityDoor8522.quality8522(raw.copy(shouldEnter = eligible, reason = reason),
            SpecialistBrainBridge7542.opportunityDecision8522(ts.mint, "QUALITY", token = ts))
    }

    private fun operatorBlueChipAssessment8522(ts: com.lifecyclebot.data.TokenState,
                                                inputs: SpecialistMarketInputs8522.Read): com.lifecyclebot.v3.scoring.BlueChipTraderAI.BlueChipSignal {
        val liquidity9467 = ts.lastLiquidityUsd
        val liquidityContext9467 = SpecialistBrainBridge7542.liquidityContext9467(ts, "BLUECHIP")
        val raw = com.lifecyclebot.v3.scoring.BlueChipTraderAI.evaluate(
            mint = ts.mint, symbol = ts.symbol, currentPrice = inputs.price, marketCapUsd = ts.lastMcap,
            liquidityUsd = liquidity9467, topHolderPct = laneTopHolderPct7809(ts),
            buyPressurePct = inputs.buyPressurePct ?: 50.0, v3Score = inputs.v3Score,
            v3Confidence = inputs.v3Confidence, momentum = inputs.momentumPct ?: 0.0,
            volatility = ts.volatility ?: 0.0,
            learnedLiquidityContext9467 = liquidityContext9467,
        )
        return NativeOpportunityDoor8522.blueChip8522(raw,
            SpecialistBrainBridge7542.opportunityDecision8522(ts.mint, "BLUECHIP", token = ts))
    }

    private fun operatorCashflowAssessment8522(ts: com.lifecyclebot.data.TokenState,
                                                inputs: SpecialistMarketInputs8522.Read, ageMinutes: Double,
                                                ownerLane: String): com.lifecyclebot.v3.scoring.CashGenerationAI.TreasurySignal {
        val raw = com.lifecyclebot.v3.scoring.CashGenerationAI.evaluate(
            mint = ts.mint, symbol = ts.symbol, currentPrice = inputs.price, liquidityUsd = ts.lastLiquidityUsd,
            topHolderPct = laneTopHolderPct7809(ts), buyPressurePct = inputs.buyPressurePct ?: 50.0,
            v3Score = inputs.v3Score, v3Confidence = inputs.v3Confidence,
            momentum = inputs.momentumPct ?: 0.0, volatility = ts.volatility ?: 0.0,
            discoverySource = ts.source, priceSource = ts.lastPriceSource, priceDex = ts.lastPriceDex,
            tokenAgeMinutes = ageMinutes, ownerLane = ownerLane,
        )
        val choice = SpecialistBrainBridge7542.opportunityDecision8522(ts.mint, ownerLane, token = ts)
        val door = NativeOpportunityDoor8522.cashflow8522(raw, choice)
        // V5.0.8869 ‚Äî the cashflow desks' adaptable no (momentum / buy pressure) answered by the forecast on this coin, as the
        // meme desks' lane door does (laneDoor8105); an operator REFUSE still stands.
        if (door.shouldEnter || choice?.action == NativeOpportunityPolicy8522.Action.REFUSE) return door
        val edge8869 = SpecialistBrainBridge7542.nativeRuleRetirable8048(door.reason) && SpecialistBrainBridge7542.edgeRetiredFor8869(ts.mint, ownerLane)
        if (!edge8869) return door
        try { PipelineHealthCollector.labelInc("LANE_DOOR_EDGE_MODEL_8869_${ownerLane.uppercase()}") } catch (_: Throwable) {}
        return NativeOpportunityDoor8522.cashflowAnswered8869(door, ownerLane)
    }

    /** Re-run the native specialist at the buy door, then apply only a fresh, same-candidate opportunity projection. */
    private fun operatorSniperAssessment8522(ts: com.lifecyclebot.data.TokenState): com.lifecyclebot.v3.scoring.ProjectSniperAI.TargetAssessment {
        val raw = com.lifecyclebot.v3.scoring.ProjectSniperAI.assessTarget(ts, ts.ref)
        return NativeOpportunityDoor8522.sniper8522(raw,
            SpecialistBrainBridge7542.opportunityDecision8522(ts.mint, "PROJECT_SNIPER", token = ts))
    }

    private fun operatorDipAssessment8522(ts: com.lifecyclebot.data.TokenState, recentHigh: Double,
                                          dipVolVsAvg: Double, tokenAgeHours: Double, bounce: Boolean): com.lifecyclebot.v3.scoring.DipHunterAI.DipSignal {
        val liquidity9467 = ts.lastLiquidityUsd
        val liquidityContext9467 = SpecialistBrainBridge7542.liquidityContext9467(ts, "DIP_HUNTER")
        val raw = com.lifecyclebot.v3.scoring.DipHunterAI.evaluate(
            mint = ts.mint,
            symbol = ts.symbol,
            currentPrice = ts.ref,
            highPrice = recentHigh,
            marketCapUsd = ts.lastMcap,
            liquidityUsd = liquidity9467,
            buyPressurePct = ts.lastBuyPressurePct,
            volumeVsAvg = dipVolVsAvg,
            tokenAgeHours = tokenAgeHours,
            holderCount = ts.peakHolderCount.takeIf { it > 0 } ?: 100,
            holderChange24h = holderChange7764(ts),
            isDevSelling = SpecialistInputParity8527.namedDevSelling8527(ts),
            bounceConfirmed = bounce,
            learnedLiquidityContext9467 = liquidityContext9467,
        )
        return NativeOpportunityDoor8522.dip8522(raw,
            SpecialistBrainBridge7542.opportunityDecision8522(ts.mint, "DIP_HUNTER", token = ts), ts.ref, recentHigh)
    }

    /** A source-bound inverse election can change opportunity only, never a hard native or final safety veto. */
    private fun operatorChoice8522(mint: String, lane: String): NativeOpportunityPolicy8522.Decision? =
        if (mint.isBlank()) null else SpecialistBrainBridge7542.opportunityDecision8522(mint, lane)

    private fun laneDoor8105(s: com.lifecyclebot.v3.scoring.MoonshotTraderAI.MoonshotScore, mint: String = ""): com.lifecyclebot.v3.scoring.MoonshotTraderAI.MoonshotScore {
        val choice = operatorChoice8522(mint, "MOONSHOT")
        val projected = NativeOpportunityDoor8522.moonshot8522(s, choice)
        if (choice?.action == NativeOpportunityPolicy8522.Action.REFUSE) return projected
        return if (laneDoor8105("MOONSHOT", projected.eligible, projected.rejectReason, mint))
            projected.resized9320(projected.suggestedSizeSol.coerceAtLeast(0.01)).copy(eligible = true, rejectReason = "") else projected
    }

    private fun laneDoor8105(s: com.lifecyclebot.v3.scoring.ManipulatedTraderAI.ManipSignal, mint: String = ""): com.lifecyclebot.v3.scoring.ManipulatedTraderAI.ManipSignal {
        val choice = operatorChoice8522(mint, "MANIPULATED")
        val projected = NativeOpportunityDoor8522.manipulated8522(s, choice)
        if (choice?.action == NativeOpportunityPolicy8522.Action.REFUSE) return projected
        return if (laneDoor8105("MANIPULATED", projected.shouldEnter, projected.reason, mint))
            projected.copy(shouldEnter = true, positionSizeSol = projected.positionSizeSol.coerceAtLeast(0.01)) else projected
    }

    private fun laneDoor8105(s: com.lifecyclebot.v3.scoring.ShitCoinExpress.ExpressSignal, mint: String = ""): com.lifecyclebot.v3.scoring.ShitCoinExpress.ExpressSignal {
        val choice = operatorChoice8522(mint, "EXPRESS")
        val projected = NativeOpportunityDoor8522.express8522(s, choice)
        if (choice?.action == NativeOpportunityPolicy8522.Action.REFUSE) return projected
        return if (laneDoor8105("EXPRESS", projected.shouldRide, projected.reason, mint))
            projected.copy(shouldRide = true, positionSizeSol = projected.positionSizeSol.coerceAtLeast(0.01),
                rideType = if (projected.rideType == com.lifecyclebot.v3.scoring.ShitCoinExpress.RideType.NO_RIDE) com.lifecyclebot.v3.scoring.ShitCoinExpress.RideType.QUICK_FLIP else projected.rideType,
                estimatedGainPct = if (projected.estimatedGainPct <= 0.0) com.lifecyclebot.v3.scoring.ShitCoinExpress.RideType.QUICK_FLIP.targetPct else projected.estimatedGainPct) else projected
    }

    private fun laneDoor8105(s: com.lifecyclebot.v3.scoring.ShitCoinTraderAI.ShitCoinSignal, mint: String = ""): com.lifecyclebot.v3.scoring.ShitCoinTraderAI.ShitCoinSignal {
        val choice = operatorChoice8522(mint, "SHITCOIN")
        val projected = NativeOpportunityDoor8522.shitcoin8522(s, choice)
        if (choice?.action == NativeOpportunityPolicy8522.Action.REFUSE) return projected
        return if (laneDoor8105("SHITCOIN", projected.shouldEnter, projected.reason, mint))
            projected.resized9320(projected.positionSizeSol.coerceAtLeast(0.01)).copy(shouldEnter = true) else projected
    }

    private fun moonshotMcapInZone7792(ts: com.lifecyclebot.data.TokenState): Boolean = try {
        ts.lastMcap in com.lifecyclebot.v3.scoring.MoonshotTraderAI.minMarketCapUsdFluid7719()..com.lifecyclebot.v3.scoring.MoonshotTraderAI.MAX_MARKET_CAP_USD
    } catch (_: Throwable) { false }

    /**
     * V5.0.8316 ‚Äî MOONSHOT owns a cycle only inside the zone its own lane body accepts (the same three reads:
     * [moonshotMcapInZone7792] || [moonshotUnknownMcapLiquid7792] || a runner-shaped 7044 launch). 8314: 180
     * MOONSHOT_ZONE_DROPPED_AFTER_ADMISSION_7265 ‚Äî hunt claims / ready-owner paths elected MOONSHOT past its $5M ceiling
     * (MoonshotTraderAI.MAX_MARKET_CAP_USD) and the lane dropped the coin after spending the cycle. Out of zone, the first
     * non-MOONSHOT [fallbacks] lane the election ranked owns instead; an operator-forced lane is never rewritten.
     */
    private fun moonshotElectionZone8316(ts: com.lifecyclebot.data.TokenState, classification: ModeRouter.Classification, elected: String, forced: String?, fallbacks: List<String>): String {
        if (forced != null || !elected.equals("MOONSHOT", ignoreCase = true)) return elected
        val runnerShaped = try { com.lifecyclebot.engine.truth.MoonshotFreshLaunchAdmission7044.isRunnerShaped(ts, classification.tradeType) } catch (_: Throwable) { false }
        if (moonshotMcapInZone7792(ts) || moonshotUnknownMcapLiquid7792(ts) || runnerShaped) return elected
        val fallback = fallbacks.firstOrNull { !it.equals("MOONSHOT", ignoreCase = true) } ?: "SHITCOIN"
        try {
            PipelineHealthCollector.labelInc("MOONSHOT_ELECTION_OUT_OF_ZONE_8316")
            ForensicLogger.lifecycle("MOONSHOT_ELECTION_OUT_OF_ZONE_8316",
                "mint=${ts.mint.take(10)} sym=${ts.symbol} mcap=${ts.lastMcap.toInt()} liq=${ts.lastLiquidityUsd.toInt()} fallback=$fallback action=elect_in_zone_lane")
        } catch (_: Throwable) {}
        return RuntimeConfigOverlay.normalizeLane(fallback)
    }

    /** V5.0.7792 ‚Äî 7791's unknown-mcap path: observed liquidity at the bootstrap floor. */
    private fun moonshotUnknownMcapLiquid7792(ts: com.lifecyclebot.data.TokenState): Boolean {
        if (ts.lastMcap > 0.0) return false
        val liq = try { com.lifecyclebot.engine.truth.LiquidityTruth8037.latest8418(TokenMapAuthority.observedLiquidityUsd(ts), ts.lastLiquidityUsd) } catch (_: Throwable) { ts.lastLiquidityUsd }  // V5.0.8418 ‚Äî newest, not largest
        return liq >= com.lifecyclebot.v3.scoring.MoonshotTraderAI.MIN_LIQUIDITY_USD_BOOTSTRAP
    }

    /** V5.0.7887 ‚Äî tick floor: never tighter than -10%, as wide as the lane's own learned stop. */
    private fun tickFloor7887(ts: com.lifecyclebot.data.TokenState): Double =
        try { minOf(TICK_HARD_FLOOR_PCT, com.lifecyclebot.engine.cortex.StopAuthority7887.stopPctFor(ts)) } catch (_: Throwable) { TICK_HARD_FLOOR_PCT }

    private fun planTickRead7739(
        ts: com.lifecyclebot.data.TokenState,
        pnlPctNow: Double,
        peakPct: Double,
        rawTickPnlPctNow: Double,
        execPriceSeen: Boolean,
    ): com.lifecyclebot.engine.truth.TradePlan7739.Exit? {
        val phantom = pnlPctNow < -50.0 && !(execPriceSeen && kotlin.math.abs(pnlPctNow - rawTickPnlPctNow) <= 20.0)
        if (phantom) return null
        return try {
            val pos = ts.position
            val now = System.currentTimeMillis()
            val plan = com.lifecyclebot.engine.truth.TradePlan7739.planFor(ts.mint, pos.entryTime)
            val plan7955 = try { ExitProfile7955.planFor7955(ts, now) } catch (_: Throwable) { null }
            // V5.0.7897 ‚Äî Cortex v3 samples the position (every 3 min) for the exit cortex.
            try { com.lifecyclebot.engine.cortex.CortexExit7897.observe(ts, pnlPctNow, peakPct, now) } catch (_: Throwable) {}
            com.lifecyclebot.engine.truth.TradePlan7739.exitFor(
                plan, pnlPctNow, peakPct, now - pos.entryTime,
                plan != null && com.lifecyclebot.engine.truth.TradePlan7739.trailBroken(ts, now),
                planCostPct7766(ts),
                // V5.0.7955 ‚Äî runner exits follow the setup's learned profile, not the lane alone.
                ExitProfile7955.runnerExits7955(plan7955, RunnerExitProfile7277.isRunnerLane(pos.tradingMode)),
                com.lifecyclebot.engine.truth.TradePlan7739.underwaterMsFor7877(pos.tradingMode),
                if (pos.isPaperPosition) 1.0 else com.lifecyclebot.engine.truth.ExitRegret7752.profitMultFor7888(pos.tradingMode),
            ) ?: (if (TradeExitContract8077.longHold(ts) == true) null  // V5.0.8094 ‚Äî a runner-style trade has no pop-fade clock
                else if (TradeExitContract8077.runnerFromEntry8104(ts)) null  // V5.0.8104 ‚Äî nor does a live meme buy (runner from entry)
                else ExitProfile7955.maxHoldExit7955(plan7955, now - pos.entryTime, pnlPctNow, planCostPct7766(ts)))?.let {
                // V5.0.7955 ‚Äî a pop-and-fade setup past its learned hold takes its profit.
                com.lifecyclebot.engine.truth.TradePlan7739.Exit(com.lifecyclebot.engine.truth.TradePlan7739.ExitKind.FULL, it)
            } ?: ExitProfile7955.noProgressExit7973(
                try { ExitProfile7955.keyProfileFor7962(ts, now) } catch (_: Throwable) { null },
                now - pos.entryTime, pnlPctNow, peakPct, planCostPct7766(ts),
            )?.let {
                // V5.0.7978 ‚Äî SHADOW ONLY. Shipped live in 7973 without proof; its clock is learned
                // from every label (losers peak early), so it could close a slow starter that dips
                // and then runs. It is counted, never acted on, until a record shows it pays.
                try { PipelineHealthCollector.labelInc("NO_PROGRESS_TIME_STOP_SHADOW_7978") } catch (_: Throwable) {}
                null
            } ?: com.lifecyclebot.engine.cortex.CortexExit7897.sellReason(ts, now)?.let {
                // V5.0.7897 ‚Äî the exit cortex's own proven SELL read, through the plan-exit path.
                com.lifecyclebot.engine.truth.TradePlan7739.Exit(com.lifecyclebot.engine.truth.TradePlan7739.ExitKind.FULL, it)
            }
        } catch (_: Throwable) { null }
    }

    /**
     * V5.0.7754 ‚Äî a position with a plan exits on the plan: its structure stop
     * at the setup's invalidation, half at the first target, the runner on a
     * structure trail, and its time stops (TradePlan7739.exitFor). Lane-blind
     * percentage exits that sat inside that plan ‚Äî the 500 ms fluid stop near
     * -8.5% on a calm tape, the rapid take-profit that sold everything at the
     * fluid target, the -10% tick floor and MOONSHOT's -5%-before-+8% stop ‚Äî
     * were cutting the setups the labels say pay (MOONSHOT +13.8% at 60 min,
     * live -11.3%; losers held 121.7 min, winners 16.2 min). Field Manual ¬ß8:
     * the stop goes where the idea is wrong, and winners are let run. A
     * confirmed catastrophe never defers. [wouldFire] is the exit's own verdict.
     */
    private fun planOwnsExit7754(ts: com.lifecyclebot.data.TokenState, wouldFire: Boolean, catastrophic: Boolean, exitName: String, stopSide: Boolean = false): Boolean {
        if (!wouldFire || catastrophic) return false
        if (Tier1Deference8141.tier1(exitName)) return false  // V5.0.8141 ‚Äî a tier-1 exit never defers to the plan
        val plan = try { com.lifecyclebot.engine.truth.TradePlan7739.planFor(ts.mint, ts.position.entryTime) } catch (_: Throwable) { null } ?: return false
        // V5.0.7755 ‚Äî operator: MOONSHOT "found 200-500% moonshot trades on its own
        // before with no issue. live trading". A runner lane keeps its own stops
        // (small losses are half of how a runner pays) and, once the plan has
        // banked half at its first target, its own trailing for the rest. The
        // plan only holds back the runner lane's early full take-profits; its
        // stops and trailing stops (stopSide) protect the position and fire.
        val runner = try { RunnerExitProfile7277.isRunnerLane(ts.position.tradingMode) } catch (_: Throwable) { false }
        if (runner && (stopSide || plan.firstTargetTaken)) return false
        try { PipelineHealthCollector.labelInc("EXIT_DEFERRED_TO_PLAN_7754_$exitName") } catch (_: Throwable) {}
        return true
    }

    /**
     * V5.0.7755 ‚Äî MoonshotTraderAI's exit signal, read through the plan
     * (planOwnsExit7754): HOLD while the plan holds back an early full
     * take-profit. Its stop, trailing stop, rug and mode-upgrade signals pass
     * through. A helper because processTokenCycle sits at the JVM method-size
     * limit (5.0.7754 CI: MethodTooLargeException) and may not grow.
     */
    private fun moonshotExitSignal7755(ts: com.lifecyclebot.data.TokenState, currentPrice: Double): com.lifecyclebot.v3.scoring.MoonshotTraderAI.ExitSignal {
        val sig = com.lifecyclebot.v3.scoring.MoonshotTraderAI.checkExit(ts.mint, currentPrice, isPaper = ts.position.isPaperPosition)
        val hold = com.lifecyclebot.v3.scoring.MoonshotTraderAI.ExitSignal.HOLD
        if (sig == hold) return sig
        val protective = sig == com.lifecyclebot.v3.scoring.MoonshotTraderAI.ExitSignal.STOP_LOSS ||
            sig == com.lifecyclebot.v3.scoring.MoonshotTraderAI.ExitSignal.TRAILING_STOP
        val never = sig == com.lifecyclebot.v3.scoring.MoonshotTraderAI.ExitSignal.RUG_DETECTED ||
            sig == com.lifecyclebot.v3.scoring.MoonshotTraderAI.ExitSignal.MODE_UPGRADE
        return if (planOwnsExit7754(ts, true, never, "MOONSHOT_${sig.name}", stopSide = protective)) hold else sig
    }

    /**
     * V5.0.7764 ‚Äî DipHunter's holder input was a constant 0 (read as "no holder
     * exit"); its contract is null = unknown (7554). The holder trend computed from
     * the poll's holder counts (holderGrowthRate, % over recent candles) once those
     * counts have resolved; unknown otherwise.
     */
    private fun holderChange7764(ts: com.lifecyclebot.data.TokenState): Int? =
        if (ts.holderDataResolved && ts.holderGrowthRate != 0.0) ts.holderGrowthRate.toInt() else null

    /**
     * V5.0.7758 ¬ßTHE_POLL_CARRIES_THE_TAPE_THE_DEAD_SOCKET_USED_TO.
     *
     * DexScreenerWebSocket is disabled (DISABLED_7381) and was the only writer of
     * lastSellPressurePct, lastPriceChange5m and lastPriceChange1h, so sizing, the
     * live rug-risk flag, pump-then-fade staging and the launch phase read 50 / 0 /
     * 0 forever; buy pressure was written from 1h counts while read as 5-minute
     * flow; tokenMap.volume1hUsd/5mUsd had no writer. The pair poll returns all of
     * it. Field Manual ¬ß3: read the tape you trade ‚Äî flow, change and volume
     * belong to the current window. A synthesised pair (no tape) writes nothing.
     */
    private fun applyPollFlow7758(ts: com.lifecyclebot.data.TokenState, pair: com.lifecyclebot.network.PairInfo, evidenceAt8553: Long = System.currentTimeMillis()) {
        try {
            // V5.0.8553 D2 ‚Äî the poll's flow and changes are facts of the store at the PAIR'S fetch time (evidenceAt7271):
            // superseded: stamped "now", so a pair cached up to 135 s passed every flow-freshness window as a fresh reading.
            val m5 = if (pair.buysM5 >= 0 && pair.sellsM5 >= 0) pair.buysM5 + pair.sellsM5 else 0
            val h1 = pair.candle.buysH1 + pair.candle.sellsH1
            when {
                m5 > 0 -> {
                    TokenFacts.writeSnapshot(ts, TokenFacts.Field.TX_PER_MIN, m5 / 5.0, "DEX_PAIR_POLL_M5", TokenFacts.Rank.PROVIDER, evidenceAt8553)
                    TokenFacts.writeSnapshot(ts, TokenFacts.Field.BUY_PRESSURE_PCT, pair.buysM5.toDouble() / m5 * 100.0, "DEX_PAIR_POLL_M5", TokenFacts.Rank.PROVIDER, evidenceAt8553)
                    TokenFacts.writeSnapshot(ts, TokenFacts.Field.SELL_PRESSURE_PCT, pair.sellsM5.toDouble() / m5 * 100.0, "DEX_PAIR_POLL_M5", TokenFacts.Rank.PROVIDER, evidenceAt8553)
                }
                h1 > 0 -> {
                    // an hour's counts standing in for the 5-minute window: a derived reading, ranked as one
                    TokenFacts.writeSnapshot(ts, TokenFacts.Field.TX_PER_MIN, h1 / 60.0, "DEX_PAIR_POLL_H1", TokenFacts.Rank.AGGREGATE, evidenceAt8553)
                    TokenFacts.writeSnapshot(ts, TokenFacts.Field.BUY_PRESSURE_PCT, pair.candle.buysH1.toDouble() / h1 * 100.0, "DEX_PAIR_POLL_H1", TokenFacts.Rank.AGGREGATE, evidenceAt8553)
                    TokenFacts.writeSnapshot(ts, TokenFacts.Field.SELL_PRESSURE_PCT, pair.candle.sellsH1.toDouble() / h1 * 100.0, "DEX_PAIR_POLL_H1", TokenFacts.Rank.AGGREGATE, evidenceAt8553)
                }
            }
            if (pair.priceChangeM5.isFinite()) TokenFacts.writeSnapshot(ts, TokenFacts.Field.CHANGE_5M_PCT, pair.priceChangeM5, "DEX_PAIR_POLL", TokenFacts.Rank.PROVIDER, evidenceAt8553)
            if (pair.priceChangeH1.isFinite()) TokenFacts.writeSnapshot(ts, TokenFacts.Field.CHANGE_1H_PCT, pair.priceChangeH1, "DEX_PAIR_POLL", TokenFacts.Rank.PROVIDER, evidenceAt8553)
            if (pair.candle.volumeH1.isFinite() && pair.candle.volumeH1 > 0.0) ts.tokenMap.volume1hUsd = pair.candle.volumeH1
            if (pair.volumeM5.isFinite() && pair.volumeM5 >= 0.0) ts.tokenMap.volume5mUsd = pair.volumeM5
            // V5.0.7764 ‚Äî tokenMap.creatorOrDevWallet had no writer; the creator is held
            // by OperatorRegistry from the PumpPortal create frame.
            if (ts.tokenMap.creatorOrDevWallet.isBlank()) OperatorRegistry.getDevWallet(ts.mint)?.takeIf { it.isNotBlank() }?.let { ts.tokenMap.creatorOrDevWallet = it }
            PipelineHealthCollector.labelInc(if (m5 > 0) "POLL_FLOW_M5_WRITTEN_7758" else "POLL_FLOW_H1_FALLBACK_7758")
            recordOpportunityTape7807(ts, pair, m5)
        } catch (_: Throwable) {}
    }

    /**
     * V5.0.7807 ‚Äî "OPPORTUNITY_INTELLIGENCE_7777 observations=0": the 7777 tape's
     * only writer was the DexScreener socket callback, and that socket is a
     * no-op since DISABLED_7381. The pair poll carries the same five-minute tape
     * (7758), so it feeds MarketSweep7297's bounded opportunity tape here. Only
     * a real m5 window is recorded (a synthesised pair carries none). Local,
     * O(1), no network, no admission authority.
     * Field Manual L332 ‚Äî record only a valid observation of the traded tape.
     */
    private fun recordOpportunityTape7807(ts: com.lifecyclebot.data.TokenState, pair: com.lifecyclebot.network.PairInfo, m5: Int) {
        if (pair.buysM5 < 0 || pair.sellsM5 < 0 || !pair.volumeM5.isFinite() || !pair.priceChangeM5.isFinite()) return
        try {
            com.lifecyclebot.engine.market.MarketSweep7297.recordRealtime7777(
                mint = ts.mint,
                priceUsd = ts.lastPrice,
                mcapUsd = ts.lastMcap,
                liquidityUsd = ts.lastLiquidityUsd,
                buyPressurePct = ts.lastBuyPressurePct,
                priceChange5mPct = pair.priceChangeM5,
                priceChange1hPct = if (pair.priceChangeH1.isFinite()) pair.priceChangeH1 else 0.0,
                volume5mUsd = pair.volumeM5,
                txCount5m = m5, buys5m = pair.buysM5, sells5m = pair.sellsM5,
            )
            PipelineHealthCollector.labelInc("OPPORTUNITY_TAPE_FROM_POLL_7807")
        } catch (_: Throwable) {}
    }

    /**
     * V5.0.7807 ‚Äî start the resident market sweep / lane hunters on the service
     * scope (stopped in stopBot via ResidentHunterWorker7807.stop). Keys are
     * re-read each run; the emitter reads `marketScanner` lazily so a
     * self-healed scanner keeps receiving hunts. A helper so startBot does not grow.
     * Field Manual L412.
     */
    private fun startResidentHunters7807() {
        try {
            com.lifecyclebot.engine.market.ResidentHunterWorker7807.start(
                scope = scope,
                keys = {
                    val c = ConfigStore.load(applicationContext)
                    c.heliusApiKey to c.jupiterApiKey
                },
                emitter = { snap, picks -> marketScanner?.emitResidentHunt7807(snap, picks) ?: 0 },
            )
        } catch (t: Throwable) {
            ErrorLogger.warn("BotService", "RESIDENT_HUNTER_START_FAILED_7807: ${t.message}")
        }
        startGroqTokenScout7830()
        startTelegramCallSweeper7830()
    }

    /**
     * V5.0.7830 ‚Äî the public-Telegram call sweeper starts and stops with the
     * resident hunters (stopped in stopBot via TelegramCallSweeper7830.stop).
     * Verified mints go to the scanner's normal intake as TELEGRAM_CALL, read
     * lazily like the hunters' emitter. Candidates only, off the bot loop.
     * Field Manual L201 / L412.
     */
    private fun startTelegramCallSweeper7830() {
        try {
            com.lifecyclebot.engine.market.TelegramCallSweeper7830.start(
                context = applicationContext,
                scope = scope,
                emitter = { mint, pair -> marketScanner?.emitTelegramCall7830(mint, pair) ?: "NO_SCANNER" },
            )
        } catch (t: Throwable) {
            ErrorLogger.warn("BotService", "TELEGRAM_SWEEPER_START_FAILED_7830: ${t.message}")
        }
    }

    /**
     * V5.0.7830 ‚Äî the Groq compound web scout starts and stops with the
     * resident hunters (stopped in stopBot via GroqTokenScout7830.stop). The
     * Groq key is re-read each run; verified mints go to the scanner's normal
     * intake, read lazily like the hunters' emitter. Candidates only, never on
     * an entry/exit path. Field Manual L412.
     */
    private fun startGroqTokenScout7830() {
        try {
            com.lifecyclebot.engine.market.GroqTokenScout7830.start(
                scope = scope,
                groqKey = { ConfigStore.load(applicationContext).groqApiKey },
                emitter = { rows -> marketScanner?.emitLlmScout7830(rows) ?: 0 },
            )
        } catch (t: Throwable) {
            ErrorLogger.warn("BotService", "LLM_SCOUT_START_FAILED_7830: ${t.message}")
        }
    }

    /**
     * V5.0.7739 ‚Äî executes the exit a position's plan owes (TradePlan7739).
     * One dispatch per mint per 10 s; the full sell goes through the same
     * off-loop path as the tick floors, the first-target half off the loop.
     */
    private fun planTickExit7739(
        ts: com.lifecyclebot.data.TokenState,
        plan: com.lifecyclebot.engine.truth.TradePlan7739.Plan?,
        exit: com.lifecyclebot.engine.truth.TradePlan7739.Exit,
        pnlPct: Double,
        peakPct: Double,
    ) {
        val now = System.currentTimeMillis()
        val last = planExitAttemptMs7739[ts.mint] ?: 0L
        // V5.0.7807 ‚Äî a breached plan invalidation (STRUCTURE_STOP_7739) is a hard SL
        // (class 3): it re-dispatches on the 2s emergency rung, not the 10s plan spacing.
        if (now - last < com.lifecyclebot.engine.sell.ProtectiveExitClass7807.retryDelayMs(exit.reason, 1, 10_000L)) return
        planExitAttemptMs7739[ts.mint] = now
        if (planExitAttemptMs7739.size > 1_000) planExitAttemptMs7739.entries.removeIf { now - it.value > 3_600_000L }
        try {
            com.lifecyclebot.engine.truth.TradePlan7739.onExit(plan, exit)
            ForensicLogger.lifecycle(
                "PLAN_EXIT_7739",
                "mint=${ts.mint.take(10)} symbol=${ts.symbol} reason=${exit.reason} kind=${exit.kind} holdMin=${(now - ts.position.entryTime) / 60_000L} " +
                    "pnl=${"%.1f".format(pnlPct)}% peak=${"%.1f".format(peakPct)}% setup=${plan?.setup?.name ?: "NONE"} paper=${ts.position.isPaperPosition}",
            )
            val cfgP = ConfigStore.load(applicationContext)
            val walletP = walletManager.getWallet()
            val balP = status.getEffectiveBalance(cfgP.paperMode)
            if (exit.kind == com.lifecyclebot.engine.truth.TradePlan7739.ExitKind.HALF) {
                // V5.0.9511 ‚Äî a live sale starts on its own threads (LiveSellLane9511); paper keeps the IO launch.
                val sale9511: suspend () -> Boolean = {
                    val r9511: Any? = try { executor.requestPartialSellConfirmed6566(ts, 0.5, exit.reason, walletP, balP) } catch (_: Throwable) {}
                    (r9511 as? Executor.PartialSellReceipt6566)?.applied == true
                }
                if (!LiveSellLane9511.launch9511(scope, ts.position.isPaperPosition, ts.mint, exit.reason, sale9511)) scope.launch(Dispatchers.IO) {
                    sale9511()
                }
            } else {
                requestSellOffLoop7288(ts, exit.reason, walletP, balP)
            }
        } catch (_: Throwable) {}
    }

    // V5.0.8008 ‚Äî rug reaction: every pushed mark (curve account, Helius trade, PumpPortal
    // trade) on a held LIVE position at -10% or worse wakes the rapid stop sweep immediately.
    private val rapidWake8008 = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)

    private fun wakeRapidOnFall8008(ts: com.lifecyclebot.data.TokenState, px: Double) {
        val pos = ts.position
        if (!pos.isOpen || pos.isPaperPosition || pos.entryPrice <= 0.0 || !px.isFinite()) return
        if ((px / pos.entryPrice - 1.0) * 100.0 > RAPID_WAKE_PCT_8008) return
        if (rapidWake8008.trySend(Unit).isSuccess) try { PipelineHealthCollector.labelInc("RAPID_WAKE_ON_FALL_8008") } catch (_: Throwable) {}
    }

    private val learningTickInFlight8020 = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * V5.0.8020 ‚Äî the learning ticks (shadow proof, forward labels with their progressive re-grading of every
     * learner, exit regret) leave the trading loop: 8018's worst cycle was 74 s in POST_SUPERVISOR with the heap
     * at 100%, and every second there is a second no exit or entry is evaluated. Single-flight on the default
     * pool; a tick still running skips the next.
     */
    /**
     * V5.0.8450 ‚Äî the bot loop's sleep between cycles: pollSeconds held to [POLL_MIN_S_8450]..[POLL_MAX_S_8450]. 8446 (1.9 h):
     * cycles ran a steady 30-35 s (last ten 30,449..34,553 ms) while the cycle body exceeded 5 s only 4 times ‚Äî the loop
     * was sleeping ~30 s, the LLM tuner's old ceiling for pollSeconds (persisted in the config). Labels, the exit backup
     * and every entry decision waited on that sleep; the owner's cadence is 5 s.
     */
    private fun pollMs8450(c: com.lifecyclebot.data.BotConfig): Long = pollSecondsFor8450(c.pollSeconds) * 1000L

    private fun dispatchLearningTicks8020(tokenStatesCopy: Map<String, com.lifecyclebot.data.TokenState>, nowShadow7307: Long) {
        try { com.lifecyclebot.engine.truth.LabelClock8442.noteLoop8442(nowShadow7307) } catch (_: Throwable) {}   // V5.0.8442 ‚Äî labels on their own 5 s clock
        // V5.0.9453 ¬ßTRADING_FIRST ‚Äî in LIVE, short on memory, the learning ticks wait (path work at most 30 s apart: LiveFirst9269)
        if (LiveFirst9269.holds9453("LEARNING_TICKS_8020", 5_000L, path = true)) return
        if (learningTickInFlight8020.compareAndSet(false, true)) {
            try { markProgress("POST_SUPERVISOR/LEARNING_TICKS_DISPATCHED") } catch (_: Throwable) {}
            scope.launch(kotlinx.coroutines.Dispatchers.Default + CoroutineName("learning-ticks-8020")) {
                val t0 = System.currentTimeMillis()
                try {
                    // V5.0.9263 ‚Äî each tick metered for the bytes it allocates (AllocMeter9261 windows)
                    AllocMeter9261.meter9263("SHADOW_PROOF_7307") { com.lifecyclebot.engine.truth.LaneShadowProof7307.tick({ m ->
                        tokenStatesCopy[m]?.takeIf { nowShadow7307 - it.lastPriceUpdate < 120_000L }?.lastPrice
                    }, nowShadow7307) }
                    // V5.0.7731 ‚Äî forward-return labels for every FDG verdict,
                    // priced from the same closure (canonical mark as fallback).
                    AllocMeter9261.meter9263("LABELER_7731") { com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.tick({ m ->
                        tokenStatesCopy[m]?.takeIf { nowShadow7307 - it.lastPriceUpdate < 120_000L }?.lastPrice
                    }, nowShadow7307) }
                    // V5.0.7752 ‚Äî price closed live trades at their sixty-minute mark.
                    AllocMeter9261.meter9263("EXIT_REGRET_7752") { com.lifecyclebot.engine.truth.ExitRegret7752.tick({ m ->
                        tokenStatesCopy[m]?.takeIf { nowShadow7307 - it.lastPriceUpdate < 120_000L }?.lastPrice
                    }, nowShadow7307) }
                } catch (e: Exception) {
                    ErrorLogger.debug("BotService", "Learning tick error: ${e.message}")
                } finally {
                    val ms = System.currentTimeMillis() - t0
                    if (ms > 10_000L) try { PipelineHealthCollector.labelInc("LEARNING_TICK_SLOW_8020") } catch (_: Throwable) {}
                    learningTickInFlight8020.set(false)
                }
            }
        } else try { PipelineHealthCollector.labelInc("LEARNING_TICK_SKIPPED_IN_FLIGHT_8020") } catch (_: Throwable) {}
    }

    private val shadowEvidenceTickJob8372 = java.util.concurrent.atomic.AtomicReference<Job?>(null)
    private val shadowEvidenceTickEpoch8372 = java.util.concurrent.atomic.AtomicLong(0L)

    private fun initializeShadowEvidence8372() = synchronized(shadowEvidenceInitLock8372) {
        // Both books survive an Android Service recreation within this process.
        // Re-restoring over a draining worker would replace queues/delete active
        // receipts. The first initialization finishes before dispatch is enabled.
        if (!shadowEvidenceInitialized8372) {
            try { com.lifecyclebot.engine.truth.EvidenceShadow8344.init8344(applicationContext) } catch (_: Throwable) {}
            try { com.lifecyclebot.engine.truth.ExploreShadow8347.init8347(applicationContext) } catch (_: Throwable) {}
            shadowEvidenceInitialized8372 = com.lifecyclebot.engine.truth.EvidenceShadow8344.initReady8372() &&
                com.lifecyclebot.engine.truth.ExploreShadow8347.initReady8372()
            if (!shadowEvidenceInitialized8372) try { PipelineHealthCollector.labelInc("SHADOW_EVIDENCE_INIT_RETRY_8372") } catch (_: Throwable) {}
        }
    }

    /**
     * V5.0.8372 ‚Äî EvidenceShadow then ExploreShadow keep their existing order, but
     * book serialization and outcome-learning delivery cannot hold the trading
     * loop. There is at most one worker process-wide, no pending snapshot queue.
     * The generic Executor shadow book stays on its existing serialized path.
     */
    private fun dispatchShadowEvidenceTicks8372(tokenStatesCopy: Map<String, com.lifecyclebot.data.TokenState>) {
        val epoch = shadowEvidenceTickEpoch8372.get()
        if (!status.running || stopInProgress || !scope.isActive) return
        if (!shadowEvidenceTickInFlight8372.compareAndSet(false, true)) {
            try { PipelineHealthCollector.labelInc("SHADOW_EVIDENCE_TICK_COALESCED_8372") } catch (_: Throwable) {}
            return
        }
        try {
            // LAZY installs the completion handler before execution. A worker
            // cancelled before its body starts must release the lease too.
            val job = scope.launch(Dispatchers.Default + CoroutineName("shadow-evidence-ticks-8372"), start = CoroutineStart.LAZY) {
                val t0 = System.currentTimeMillis()
                val a9263: AllocMeter9261.Mark9263? = AllocMeter9261.begin9263()   // V5.0.9263
                try {
                    ensureActive()
                    if (!status.running || stopInProgress || shadowEvidenceTickEpoch8372.get() != epoch) return@launch
                    // Retry only missing restore components, off-loop and under the process worker lease. A failed
                    // preferences read must not permanently strand durable outcome receipts until process restart.
                    if (!shadowEvidenceInitialized8372) initializeShadowEvidence8372()
                    if (!shadowEvidenceInitialized8372) return@launch
                    val nowShadow7307 = System.currentTimeMillis()
                    try { PipelineHealthCollector.labelInc("SHADOW_EVIDENCE_TICK_STARTED_8372") } catch (_: Throwable) {}
                    // V5.0.8652 ‚Äî runner/reclaim entry evidence has a 15-second-to-3-minute
                    // shelf life. Until now the family detector ran AFTER two potentially
                    // large shadow sweeps and paper bookkeeping on this single worker.
                    // Scan the live tape first; the families still open PAPER only, and
                    // the existing shadow order and durability barriers remain intact.
                    try { com.lifecyclebot.engine.truth.MemeStrategies8546.tick8546(tokenStatesCopy, nowShadow7307) }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Throwable) { try { PipelineHealthCollector.labelInc("MEME_FAMILY_TICK_ERROR_8546") } catch (_: Throwable) {} }
                    try { com.lifecyclebot.engine.truth.EvidenceShadow8344.tick8344(tokenStatesCopy, nowShadow7307) }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (e: Throwable) {
                        try { PipelineHealthCollector.labelInc("EVIDENCE_SHADOW_TICK_ERROR_8372") } catch (_: Throwable) {}
                        ErrorLogger.debug("BotService", "Evidence shadow tick error: ${e.message}")
                    }
                    ensureActive()
                    if (!status.running || stopInProgress || shadowEvidenceTickEpoch8372.get() != epoch) return@launch
                    try { com.lifecyclebot.engine.truth.ExploreShadow8347.tick8347(tokenStatesCopy, nowShadow7307) }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (e: Throwable) {
                        try { PipelineHealthCollector.labelInc("EXPLORE_SHADOW_TICK_ERROR_8372") } catch (_: Throwable) {}
                        ErrorLogger.debug("BotService", "Explore shadow tick error: ${e.message}")
                    }
                    // V5.0.8544 ‚Äî the meme paper book beside LIVE marks and exits its own positions (never a live slot)
                    try { com.lifecyclebot.engine.truth.MemePaperTrader8544.tick8544(tokenStatesCopy, nowShadow7307) }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Throwable) { try { PipelineHealthCollector.labelInc("MEME_PAPER_TICK_ERROR_8544") } catch (_: Throwable) {} }
                } finally {
                    AllocMeter9261.end9263("SHADOW_EVIDENCE_8372", a9263)   // V5.0.9263
                    try { PipelineHealthCollector.labelInc("SHADOW_EVIDENCE_TICK_FINISHED_8372") } catch (_: Throwable) {}
                    if (System.currentTimeMillis() - t0 > 10_000L) {
                        try { PipelineHealthCollector.labelInc("SHADOW_EVIDENCE_TICK_SLOW_8372") } catch (_: Throwable) {}
                    }
                }
            }
            shadowEvidenceTickJob8372.set(job)
            job.invokeOnCompletion {
                shadowEvidenceTickJob8372.compareAndSet(job, null)
                shadowEvidenceTickInFlight8372.set(false)
            }
            job.start()
        } catch (e: Throwable) {
            shadowEvidenceTickJob8372.set(null)
            shadowEvidenceTickInFlight8372.set(false)
            if (e is CancellationException) throw e
            try { PipelineHealthCollector.labelInc("SHADOW_EVIDENCE_DISPATCH_ERROR_8372") } catch (_: Throwable) {}
        }
    }

    private fun cancelShadowEvidenceTicks8372(reason: String) {
        // Invalidates even a dispatch between taking its lease and publishing its
        // Job. Do not clear the process lease early: synchronous work may still
        // be draining despite cancellation and must not race a new Service.
        shadowEvidenceTickEpoch8372.incrementAndGet()
        shadowEvidenceTickJob8372.get()?.cancel(CancellationException("shadow-evidence:$reason"))
        try { com.lifecyclebot.engine.truth.ExploreShadow8347.flushOnStop8418() } catch (_: Throwable) {}   // V5.0.8418 ‚Äî forced book flush on stop
    }

    /**
     * V5.0.8630 ‚Äî RunnerDoctrine8584's trail, in the 500 ms monitor: a doctrine winner that falls to its line sells whole.
     * V5.0.8759 ‚Äî it runs after the catastrophe and hard-floor stops (evaluateRapidMonitorExit), prices on the peak two
     * marks agree on and needs two marks under the line (RunnerDoctrine8584.trailDue8759), and reports true only when a
     * sell request was dispatched ‚Äî a coalesced request no longer hides the exits after it.
     */
    private fun doctrineTrail8630(ts: com.lifecyclebot.data.TokenState, pnlPct: Double, peakPct: Double,
                                  wallet: com.lifecyclebot.network.SolanaWallet?, balance: Double): Boolean {
        // V5.0.9465 ‚Äî supersedes raw-price pnlPct against economic peakGainPct. Stops already ran on their own
        // unchanged inputs; only this ordinary profit trail reads the existing peak owner's matching return window.
        val profit9465 = if (ts.position.isPaperPosition) null else
            (com.lifecyclebot.engine.truth.PositionDisplayTruth8078.profitReturn9465(ts) ?: return false)
        val current9465 = profit9465?.pnlPct ?: pnlPct
        val peak9465 = profit9465?.peakPct ?: peakPct
        val markAt9465 = profit9465?.markAtMs ?: ts.lastPriceUpdate
        // V5.0.9230 ‚Äî a runner-hunter entry holds on its own measured trail: from a +25 % peak it sells on a 15 % fall
        val entry = com.lifecyclebot.engine.truth.LaunchEdge9275.managementEntry(ts)
        if (entry != null && entry.hunterPickAtMs > 0L && !ts.position.isPaperPosition) {
            if (!com.lifecyclebot.engine.truth.RunnerHunter9230.trailDue9230(profit9465?.comparisonKey ?: entry.positionId, current9465, peak9465, markAt9465)) return false
            try { PipelineHealthCollector.labelInc("RUNNER_HUNTER_TRAIL_9230") } catch (_: Throwable) {}
            return requestSellOffLoop7288(ts, com.lifecyclebot.engine.truth.RunnerHunter9230.TRAIL_REASON_9230, wallet, balance).also { if (it) TradeStateMachine.startCooldown(ts.mint) }
        }
        val lane = try { RunnerDoctrine8584.entryLane8630(ts) } catch (_: Throwable) { return false }
        // Use the position's sealed launch exit on the same two-mark clock as the lane trail.
        val launchEdge = entry?.launchEdge9278 == true
        if (launchEdge) {
            if (!RunnerDoctrine8584.trailDue8759(profit9465?.comparisonKey ?: ts.position.positionId, lane, current9465, peak9465, markAt9465, launchEdge9278 = true)) return false
            return requestSellOffLoop7288(ts, com.lifecyclebot.engine.truth.LaunchEdge9275.TRAIL_REASON_9278, wallet, balance)
                .also { if (it) TradeStateMachine.startCooldown(ts.mint) }
        }
        // V5.0.8941 ‚Äî a launch rider's trail has its own arm (RunnerDoctrine8584.trailArm8941; V5.0.9011: a 2x peak, was 10x)
        if (!RunnerDoctrine8584.trailDue8759(profit9465?.comparisonKey ?: ts.position.positionId.ifBlank { ts.mint }, lane, current9465, peak9465, markAt9465,
                armPct = RunnerDoctrine8584.trailArm8941(ts))) return false
        try {
            PipelineHealthCollector.labelInc("RUNNER_DOCTRINE_TRAIL_8630_${RunnerDoctrine8584.foldLane8630(lane)}")
            ForensicLogger.lifecycle("RUNNER_DOCTRINE_TRAIL_8630", "mint=${ts.mint.take(10)} sym=${ts.symbol} lane=$lane pnl=${current9465.toInt()} peak=${peak9465.toInt()}")
        } catch (_: Throwable) {}
        return requestSellOffLoop7288(ts, RunnerDoctrine8584.TRAIL_REASON_8630, wallet, balance).also { if (it) TradeStateMachine.startCooldown(ts.mint) }
    }

    /** V5.0.8759 ‚Äî true when a sell request was dispatched (false when coalesced behind one in flight, or not launched). */
    private fun requestSellOffLoop7288(
        ts: com.lifecyclebot.data.TokenState,
        reason: String,
        wallet: com.lifecyclebot.network.SolanaWallet?,
        walletSol: Double,
    ): Boolean {
        val now = System.currentTimeMillis()
        val dispatch = com.lifecyclebot.engine.sell.SellLot.Dispatch(ts.position, now)
        // V5.0.7392 ‚Äî a profit-lock sell may be re-requested after 10 s (a hung
        // first request pinned the win for 60 s while it gave back the peak).
        // V5.0.7807 ‚Äî B1: an emergency is never coalesced behind an in-flight
        // request for more than its 2s first retry rung (the CloseLease still
        // prevents a second concurrent sell); normal windows cap at 15s (was 60s).
        // Field Manual L248.
        val retryMs7392 = when {
            com.lifecyclebot.engine.sell.ProtectiveExitClass7807.isEmergency(reason) ->
                com.lifecyclebot.engine.sell.ProtectiveExitClass7807.emergencyRetryDelayMs(1)
            reason.contains("PROFIT_LOCK") || reason.contains("PEAK") -> 10_000L
            else -> com.lifecyclebot.engine.sell.ProtectiveExitClass7807.capNormalWindowMs(OFF_LOOP_SELL_RETRY_MS_7288)
        }
        val owner = offLoopSellsInFlight7288.compute(ts.mint) { _, prior ->
            if (prior != null && com.lifecyclebot.engine.sell.SellLot.matches(prior.lot, dispatch.lot) &&
                now - prior.atMs in 0L until retryMs7392) prior else dispatch
        }
        if (owner !== dispatch) {
            try { PipelineHealthCollector.labelInc("TICK_SELL_OFF_LOOP_COALESCED_7288") } catch (_: Throwable) {}
            return false
        }
        try {
            // V5.0.7807 ‚Äî B1: emergencies run on their own pool, never behind discovery IO.
            scope.launch(com.lifecyclebot.engine.sell.EmergencyExitDispatcher7807.forReason(reason) + CoroutineName("tick-sell-7288")) {
                // V5.0.7290 ‚Äî the tick loop's "confirmed" catastrophe only checks
                // that the executable price agrees with the raw tick; one wrong
                // identity feeds both. 5.0.7289: RENDER bought at $1.865 and sold
                // three seconds later on TICK_CATASTROPHIC_CONFIRMED_-98PCT for
                // -0.74 SOL, EkDGB5 on -94% for -0.95 SOL. The same question
                // 7289 asks before a risk-clock catastrophe is asked here; a
                // contradicted read holds this mint's slot for the retry window,
                // so the tick loop does not re-ask the stack every second.
                var contradicted7290 = false
                try {
                    if (!com.lifecyclebot.engine.sell.SellLot.matches(dispatch.lot, ts.position)) return@launch
                    if (reason.startsWith("TICK_CATASTROPHIC_CONFIRMED") &&
                        catastropheContradicted7289(ts, ts.lastPrice)
                    ) {
                        contradicted7290 = true
                    } else {
                        executor.requestSell(ts, reason, wallet, walletSol, expectedLot = dispatch.lot)
                    }
                } catch (e: Throwable) {
                    try { com.lifecyclebot.engine.sell.CloseLease.recordRetry(ts.mint, "TICK_SELL_OFF_LOOP_FAILED_7288") } catch (_: Throwable) {}
                    ErrorLogger.warn("BotService", "tick sell off-loop failed ${ts.symbol}: ${e.message}")
                } finally {
                    if (!contradicted7290) offLoopSellsInFlight7288.remove(ts.mint, dispatch)
                }
            }
            try { PipelineHealthCollector.labelInc("TICK_SELL_DISPATCHED_OFF_LOOP_7288") } catch (_: Throwable) {}
            return true
        } catch (_: Throwable) {
            offLoopSellsInFlight7288.remove(ts.mint, dispatch)
            return false
        }
    }

    // V5.0.7807 ¬ßTHE_HOT_MARK_LOOP_MAY_NOT_WAIT_ON_A_PROVIDER_CHAIN.
    //
    // 5.0.7805: OPEN_POS_TICK_GAP_SLOW_7270=37. The 1 Hz held-position mark
    // loop ran the whole rescue chain inline: ParallelMarkFanout7088 (blocks up
    // to 4 s), KeylessPriceSources6996.fillMissing (~2.4 s), the per-mint
    // PriceResolverFallback chain (3 s budget, checked only BEFORE each mint so
    // one slow resolve overran it) and Birdeye. Every held position that the
    // DexScreener batch or its locked venue had ALREADY priced waited for the
    // slowest of those before its mark was applied, and the exits read that
    // mark. The rescue now runs on its own worker, at most one pass in flight;
    // the tick applies only rescue marks younger than MARK_RESCUE_MAX_AGE_MS_7807
    // and never waits for one (Field Manual L240: stale quotes and latency
    // create adverse selection). No provider, cadence, cap or threshold changed.
    private data class RescuedMark7807(val priceUsd: Double, val source: String, val atMs: Long,
                                     val observedAtMs8870: Long = atMs)
    private val markRescueResults7807 = java.util.concurrent.ConcurrentHashMap<String, RescuedMark7807>()
    private val markRescueInFlight7807 = java.util.concurrent.atomic.AtomicBoolean(false)
    private val markRescueGen7807 = java.util.concurrent.atomic.AtomicLong(0L)
    @Volatile private var markRescueStartedAtMs7807 = 0L
    @Volatile private var markRescuePhaseName7807: String = "idle"
    private val MARK_RESCUE_MAX_AGE_MS_7807 = 3_000L
    private val MARK_RESCUE_STUCK_MS_7807 = 30_000L
    private val markRescueExecutor7807: java.util.concurrent.ExecutorService =
        java.util.concurrent.Executors.newCachedThreadPool { r ->
            Thread(r, "AATE-MarkRescue-7807").apply { isDaemon = true }
        }
    private val markRescueDispatcher7807: CoroutineDispatcher = markRescueExecutor7807.asCoroutineDispatcher()

    // V5.0.7807 ‚Äî the two latency-critical held-position loops (1 Hz mark loop
    // and rapid stop monitor) ran on Dispatchers.IO, the same 64-thread pool
    // that intake/discovery fills with blocking OkHttp calls (see the
    // botLoopExecutor note: wedged JNI socket reads never yield). When intake
    // saturated IO, the held-position loops queued for a thread behind
    // discovery. They now own a small dedicated pool that discovery cannot
    // reach (Field Manual L240). Cached (elastic) so an iteration the 7283
    // supervisor abandons cannot exhaust it.
    private val hotPathExecutor7807: java.util.concurrent.ExecutorService =
        java.util.concurrent.Executors.newCachedThreadPool { r ->
            Thread(r, "AATE-HeldHotPath-7807").apply { isDaemon = true; priority = Thread.NORM_PRIORITY + 1 }
        }
    private val hotPathDispatcher7807: CoroutineDispatcher = hotPathExecutor7807.asCoroutineDispatcher()

    private fun markRescuePhase7807(phase: String) { markRescuePhaseName7807 = phase }

    /**
     * V5.0.7807 ‚Äî called once per mark-loop tick. Applies fresh rescue marks for
     * [missingRaw] into the tick's maps, then (if anything is still missing or
     * stale and no pass is in flight) starts one background rescue pass. Never
     * blocks on a provider.
     */
    /**
     * V5.0.8088 ‚Äî the held-mark provider batch, moved out of onCreate verbatim (ART method-size budget).
     * Prices the mints the locked venue could not; every empty chunk carries its typed cause.
     */
    private suspend fun fetchHeldMarkBatches8087(
        dex: com.lifecyclebot.network.DexscreenerApi,
        solanaMints6970: List<String>,
        locked7392: Map<String, com.lifecyclebot.network.LockedVenueMarks7392.Mark>,
        nonSolanaSkipped6970: Int,
        priceMap: HashMap<String, Double>,
        markSource6999: HashMap<String, String>,
    ) {
        val chunks = solanaMints6970.filter { it !in locked7392 }.chunked(30)
        var rateLimitedChunks6970 = 0
        // V5.0.8087 ¬ßP1.5 ‚Äî the cause of every empty chunk, so the report separates a starved
        // limiter from a provider failure from tokens DexScreener simply does not list.
        val emptyCauses8087 = java.util.EnumMap<com.lifecyclebot.network.DexscreenerApi.BatchCause8087, Int>(com.lifecyclebot.network.DexscreenerApi.BatchCause8087::class.java)
        val unlisted8087 = ArrayList<String>()
        fun note8087(r: com.lifecyclebot.network.DexscreenerApi.BatchResult8087, chunk: List<String>) {
            if (r.prices.isEmpty() && chunk.isNotEmpty()) {
                rateLimitedChunks6970++
                emptyCauses8087[r.cause] = (emptyCauses8087[r.cause] ?: 0) + 1
            }
            if (r.cause == com.lifecyclebot.network.DexscreenerApi.BatchCause8087.NO_DATA ||
                r.cause == com.lifecyclebot.network.DexscreenerApi.BatchCause8087.PRICED) unlisted8087.addAll(r.unlisted)
        }
        val failed8087 = com.lifecyclebot.network.DexscreenerApi.BatchResult8087(emptyMap(), com.lifecyclebot.network.DexscreenerApi.BatchCause8087.PROVIDER_FAILED, emptyList())
        if (chunks.size == 1) {
            val oneR = try { dex.batchPriceFetchTyped8087(chunks[0], 200L) } catch (_: Throwable) { failed8087 }
            note8087(oneR, chunks[0])
            val one = oneR.prices
            priceMap.putAll(one)
            for (k in one.keys) markSource6999[k] = "DEXSCREENER_BATCH"
        } else {
            val parts = try {
                kotlinx.coroutines.coroutineScope {
                    chunks.mapIndexed { idx, chunk ->
                        async {
                            // Stagger past RateLimiter.minSpacingMs (25ms).
                            if (idx > 0) kotlinx.coroutines.delay(idx * 30L)
                            try { dex.batchPriceFetchTyped8087(chunk, 200L) } catch (_: Throwable) { failed8087 } // V5.0.7948 ‚Äî wait for the limiter slot
                        }
                    }.awaitAll()
                }
            } catch (_: Throwable) { emptyList() }
            for ((idx, partR) in parts.withIndex()) {
                note8087(partR, chunks.getOrNull(idx) ?: emptyList())
                val part = partR.prices
                priceMap.putAll(part)
                for (k in part.keys) markSource6999[k] = "DEXSCREENER_BATCH"
            }
        }
        if (unlisted8087.isNotEmpty()) {
            // Known-unlisted at the provider: not a collapse, not zero liquidity ‚Äî unknown here, priced
            // from its venue/chain by the rescue below. Counted so the report can show the gap.
            try { PipelineHealthCollector.labelAdd("MARK_PROVIDER_UNLISTED_HELD_8087", unlisted8087.size.toLong()) } catch (_: Throwable) {}
        }
        // An empty batch was previously indistinguishable from "no data".
        // Name it, so a starved limiter can never be silent again.
        if (rateLimitedChunks6970 > 0) {
            try {
                PipelineHealthCollector.labelInc("MARK_BATCH_EMPTY_6970")
                ForensicLogger.lifecycle(
                    "MARK_BATCH_EMPTY_6970",
                    "emptyChunks=$rateLimitedChunks6970/${chunks.size} solanaMints=${solanaMints6970.size} " +
                        "crossAssetSkipped=$nonSolanaSkipped6970 priced=${priceMap.size} " +
                        "cause=" + emptyCauses8087.entries.joinToString(",") { (c, n) -> "${c.name}=$n" }.ifBlank { "unknown" },
                )
                for ((c8087, n8087) in emptyCauses8087) PipelineHealthCollector.labelAdd("MARK_BATCH_EMPTY_CAUSE_8087_${c8087.name}", n8087.toLong())
            } catch (_: Throwable) {}
        }
    }

    /**
     * V5.0.8087 ‚Äî an emergency coalesced onto a running sell's lease is dispatched the moment that
     * attempt ends, on the emergency pool (never behind discovery, never waiting a redispatch window).
     * V5.0.8088 ‚Äî out of onCreate (ART method-size budget).
     */
    /**
     * V5.0.8094 ‚Äî the wallet reconcile (whole-wallet RPC reads) ran ON the trading loop: 8093's slowest cycle spent
     * 13 s in POST_SUPERVISOR/WALLET_RECONCILE, and every entry / exit evaluation waited behind it. It now runs
     * single-flight off the loop: never two at once, and a tick whose previous reconcile is still running skips it.
     */
    private val walletReconcileInFlight8094 = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun reconcileWalletOffLoop8094(w: com.lifecyclebot.network.SolanaWallet) {
        // V5.0.8369 ‚Äî the rent reclaimer's always-on clock (every live loop; never blocks: it schedules on its own worker).
        try { RentReclaimer7927.maybeRun() } catch (_: Throwable) {}
        if (!walletReconcileInFlight8094.compareAndSet(false, true)) {
            try { PipelineHealthCollector.labelInc("WALLET_RECONCILE_SKIPPED_IN_FLIGHT_8094") } catch (_: Throwable) {}
            return
        }
        try {
            scope.launch(Dispatchers.IO) {
                try {
                    WalletReconciler.reconcileWalletHoldings(status, w, isPaperMode = false)
                } catch (e: Exception) {
                    ErrorLogger.debug("BotService", "WalletReconciler error: ${e.message?.take(80)}")
                } finally { walletReconcileInFlight8094.set(false) }
            }
        } catch (_: Throwable) { walletReconcileInFlight8094.set(false) }
    }

    private fun wireEmergencyHandoff8087() {
        // V5.0.8153 ‚Äî every open live position's balance proof and confirmed venue stay warm (low-priority prewarm lane),
        // so a stop's trigger -> broadcast never starts with blocking wallet / venue reads.
        com.lifecyclebot.engine.sell.StopLatencyWiring8153.startPrewarm8153({ WalletManager.getWallet() }, { status.running && !isShuttingDown })
        com.lifecyclebot.engine.sell.CloseLease.ownedHandoff9489 = { mint, reason, owner ->
            dispatchEmergencyLot9489(mint, reason, owner)
        }
        com.lifecyclebot.engine.sell.CloseLease.emergencyHandoff8087 = { mint8087, reason8087 ->
            dispatchEmergencyLot9489(mint8087, reason8087, null)
        }
    }

    private fun dispatchEmergencyLot9489(mint8087: String, reason8087: String, owner: com.lifecyclebot.engine.sell.CloseLease.Lot?) {
        scope.launch(com.lifecyclebot.engine.sell.EmergencyExitDispatcher7807.forReason(reason8087)) {
            val ts8087 = synchronized(status.tokens) { status.tokens[mint8087] }
            val lot = ts8087?.position ?: return@launch
            if (lot.isOpen && !lot.isPaperPosition) {
                if (owner != null && !owner.matches(com.lifecyclebot.engine.sell.CloseLease.Lot(lot.positionId, lot.entryTime))) {
                    try { PipelineHealthCollector.labelInc("STALE_EMERGENCY_HANDOFF_9489") } catch (_: Throwable) {}
                    return@launch
                }
                try {
                    executor.requestSell(ts8087, reason8087, WalletManager.getWallet(),
                        status.getEffectiveBalance(ConfigStore.load(applicationContext).paperMode), expectedLot = lot)
                } catch (_: Throwable) {
                    try { PipelineHealthCollector.labelInc("EXIT_EMERGENCY_HANDOFF_SELL_ERROR_8087") } catch (_: Throwable) {}
                }
            }
        }
    }

    private fun applyMarkRescue7807(
        openMints: List<String>,
        solanaMints6970: List<String>,
        missingRaw: List<String>,
        priceMap: HashMap<String, Double>,
        markSource6999: HashMap<String, String>,
        markObservedAt8870: HashMap<String, Long>,
    ) {
        if (missingRaw.isEmpty()) return
        val now = System.currentTimeMillis()
        val applied = HashSet<String>()
        for (m in missingRaw) {
            val r = markRescueResults7807.remove(m) ?: continue
            if (NativeDecisionEnrollment8372.priceAge8870(r.atMs, now) > MARK_RESCUE_MAX_AGE_MS_7807 ||
                NativeDecisionEnrollment8372.priceAge8870(r.observedAtMs8870, now) > 60_000L) {
                try { PipelineHealthCollector.labelInc("MARK_RESCUE_EXPIRED_7807") } catch (_: Throwable) {}
                continue
            }
            if (!r.priceUsd.isFinite() || r.priceUsd <= 0.0) continue
            priceMap[m] = r.priceUsd
            markSource6999[m] = r.source
            markObservedAt8870[m] = r.observedAtMs8870
            applied.add(m)
        }
        if (applied.isNotEmpty()) {
            try { PipelineHealthCollector.labelInc("MARK_RESCUE_APPLIED_7807") } catch (_: Throwable) {}
        }
        val toRescue = missingRaw.filter { it !in applied }
        if (toRescue.isEmpty()) return
        if (!markRescueInFlight7807.compareAndSet(false, true)) {
            if (now - markRescueStartedAtMs7807 < MARK_RESCUE_STUCK_MS_7807) return
            try {
                PipelineHealthCollector.labelInc("MARK_RESCUE_STUCK_REPLACED_7807")
                ForensicLogger.lifecycle(
                    "MARK_RESCUE_STUCK_REPLACED_7807",
                    "phase=$markRescuePhaseName7807 ageMs=${now - markRescueStartedAtMs7807} action=start_new_pass_old_results_age_checked",
                )
            } catch (_: Throwable) {}
        }
        markRescueStartedAtMs7807 = now
        val gen = markRescueGen7807.incrementAndGet()
        val priced = HashMap<String, Double>(priceMap)
        try {
            scope.launch(markRescueDispatcher7807 + CoroutineName("mark-rescue-7807")) {
                try {
                    runMarkRescue7807(openMints, solanaMints6970, toRescue, priced)
                } catch (_: Throwable) {
                } finally {
                    if (markRescueGen7807.get() == gen) markRescueInFlight7807.set(false)
                    markRescuePhaseName7807 = "idle"
                }
            }
        } catch (_: Throwable) {
            markRescueInFlight7807.set(false)
        }
    }

    /**
     * V5.0.7807 ‚Äî the rescue chain that used to run inline in
     * openPositionTickLoop, moved verbatim. [priced] is the tick's price map at
     * launch so the chain sees exactly what the inline version saw; only marks
     * this pass produced are published to [markRescueResults7807].
     */
    private fun runMarkRescue7807(
        openMints: List<String>,
        solanaMints6970: List<String>,
        missingBeforeKeyless6946Raw: List<String>,
        priced: Map<String, Double>,
    ) {
        val priceMap = HashMap<String, Double>(priced)
        val markSource6999 = HashMap<String, String>()
        val markObservedAt8870 = HashMap<String, Long>()
        val tickStartedAtMs6945 = System.currentTimeMillis()
        // V5.0.6996 ¬ßONE_DEAD_PROVIDER_STOPPED_THE_WHOLE_BOT_TRADING.
        //
        // The 6946 chain below is PER-MINT and capped per tick, so with
        // 97 open positions and DexScreener returning nothing it can
        // only rescue a handful per second. The operator's 5.0.6993
        // snapshot is what that looks like when the primary source is
        // fully dead rather than patchy:
        //
        //     dexscreener  sr=0%  s=0  4xx=5      <- zero all session
        //     Exit scheduler: eval=58,066  SL=0  TP=0  TRAIL=0
        //     Open positions 97 / POSITION_HARD_CAP 100
        //
        // 58,066 exit evaluations fired zero stops because nothing
        // could be priced; inventory then filled to the cap and every
        // lane went SIZING_CHOKED. One provider took the bot out.
        //
        // So try BATCH keyless sources first: DefiLlama (no key, no
        // account, entirely separate infrastructure from the DEX
        // aggregators) then Jupiter's price surface, which was sitting
        // at sr=96% with 217 successful calls in that same snapshot
        // while the positions went unmarked.
        //
        // Whatever those two answer for is removed from the per-mint
        // chain's workload, so the cap below is spent on genuinely
        // hard mints instead of on the bulk.
        var missingBeforeKeyless6946 = missingBeforeKeyless6946Raw
        // V5.0.7088 ¬ßASK EVERY FEED AT ONCE, BEFORE ANY SERIAL CHAIN RUNS.
        //
        // Operator: "dont do a fall back chain run then in parallel
        // please. use helius again. there's too many holes."
        //
        // Everything below this block is serial. 6996's fillMissing runs
        // DefiLlama then Jupiter for the remainder; 6946's loop runs
        // PriceResolverFallback ONE MINT AT A TIME and is capped at 8
        // (24 when boosted). With dexscreener at sr=0% and jupiter_quote
        // at sr=20% on the 5.0.7082 device, that chain left three open
        // positions stale for 83-159 seconds.
        //
        // So six feeds are asked SIMULTANEOUSLY first ‚Äî DexScreener,
        // DefiLlama, Jupiter, Raydium, Helius DAS and pump.fun ‚Äî on one
        // 4s deadline. Total latency is the slowest feed rather than the
        // sum, a dead provider costs only its own absence, and the
        // serial paths below keep their existing behaviour on whatever
        // is genuinely left.
        //
        // The second gain matters more than the speed: agreement between
        // independent feeds is EVIDENCE. The $822,358,177 cap that
        // V5.0.7069 believed and turned into a 1211x could not survive
        // five other feeds reporting $675k ‚Äî it loses on count, and the
        // outlier shows up in the spread instead of in the book.
        if (missingBeforeKeyless6946Raw.isNotEmpty()) {
            markRescuePhase7807("fanout")
            try {
                val fanoutStart7270 = System.currentTimeMillis()
                val fanout7088 = com.lifecyclebot.network.ParallelMarkFanout7088
                    .resolve7088(missingBeforeKeyless6946Raw)
                try { com.lifecyclebot.engine.truth.ExitSweepTiming7264.onFanout(System.currentTimeMillis() - fanoutStart7270) } catch (_: Throwable) {}
                if (fanout7088.isNotEmpty()) {
                    var corroborated7088 = 0
                    for ((m, mk) in fanout7088) {
                        if (!mk.priceUsd.isFinite() || mk.priceUsd <= 0.0) continue
                        // This held-mark consumer already requires a <=60s observation. A stale answer must leave
                        // the mint in the missing set so the remaining providers can still rescue it this pass.
                        if (NativeDecisionEnrollment8372.priceAge8870(mk.observedAtMs8521, System.currentTimeMillis()) > 60_000L) continue
                        // V5.0.7273 ¬ßA_MEDIAN_OF_FEEDS_THAT_DISAGREE_IS_NOT_A_MARK.
                        //
                        // merge7088 returns the median when every feed answered
                        // and none agree, and says so in its own comment: "7077
                        // will decline to qualify the mint". This loop never
                        // asked. It wrote that median to ts.lastPrice, where the
                        // rapid stop monitor reads it raw; with two feeds, one of
                        // them wrong, the median is half the truth, which is a
                        // -50% "catastrophe" on a position that did not move.
                        // 5.0.7272: USDS, WLFI and 72QvBV bought at real prices and
                        // sold six seconds later for 0.000 SOL. A contested pass
                        // leaves the previous mark in place and asks for a repair;
                        // the next pass, or a single unambiguous feed, moves it.
                        if (mk.sourceCount >= 2 && !mk.corroborated) {
                            try {
                                PipelineHealthCollector.labelInc("MARK_CONTESTED_NOT_APPLIED_7273")
                                com.lifecyclebot.engine.truth.MarkIdentityRepairAuthority7236.requestRepair(m, "hot_loop_contested_7273")
                            } catch (_: Throwable) {}
                            continue
                        }
                        priceMap[m] = mk.priceUsd
                        markObservedAt8870[m] = mk.observedAtMs8521
                        // The source label carries the corroboration
                        // state so every downstream reader ‚Äî and the
                        // operator reading a row ‚Äî can tell a mark two
                        // feeds agreed on from one nobody could check.
                        markSource6999[m] = if (mk.corroborated) {
                            "FANOUT_CORROBORATED_7088_x${mk.agreeingCount}"
                        } else {
                            "FANOUT_UNCORROBORATED_7088"
                        }
                        if (mk.corroborated) corroborated7088++
                    }
                    missingBeforeKeyless6946 = missingBeforeKeyless6946Raw.filter { it !in priceMap }
                    PipelineHealthCollector.labelInc("MARK_PARALLEL_FANOUT_7088")
                    ForensicLogger.lifecycle(
                        "MARK_PARALLEL_FANOUT_7088",
                        "requested=${missingBeforeKeyless6946Raw.size} priced=${fanout7088.size} " +
                            "corroborated=$corroborated7088 " +
                            "stillMissing=${missingBeforeKeyless6946.size} " +
                            "note=six_feeds_in_parallel_before_any_serial_chain",
                    )
                }
            } catch (_: Throwable) { /* fail-soft: every serial path below still runs */ }
        }
        if (missingBeforeKeyless6946.isNotEmpty()) {
            markRescuePhase7807("keyless_batch")
            try {
                val rescued6996 = com.lifecyclebot.network.KeylessPriceSources6996
                    .fillMissingObservations8870(missingBeforeKeyless6946)
                if (rescued6996.isNotEmpty()) {
                    for ((m, mark8870) in rescued6996) {
                        val p = mark8870.priceUsd
                        if (p.isFinite() && p > 0.0) {
                            priceMap[m] = p
                            markObservedAt8870[m] = mark8870.observedAtMs
                            markSource6999[m] = "KEYLESS_BATCH_6996"
                        }
                    }
                    missingBeforeKeyless6946 = missingBeforeKeyless6946Raw.filter { it !in priceMap }
                    ForensicLogger.lifecycle(
                        "MARK_KEYLESS_BATCH_RESCUE_6996",
                        "requested=${missingBeforeKeyless6946Raw.size} rescued=${rescued6996.size} " +
                            "stillMissing=${missingBeforeKeyless6946.size} " +
                            "note=batch_keyless_runs_before_the_per_mint_chain",
                    )
                }
            } catch (_: Throwable) { /* fail-soft: per-mint chain still runs */ }
        }

        // V5.0.6946 ¬ßTHE_KEYLESS_FALLBACK_WAS_LIVE_ONLY.
        //
        // Everything below this block falls back to BIRDEYE, which is
        // 401-dead (BIRDEYE_KEY_DEAD_401_STICKY_6503, sr=0%). So a mint
        // DexScreener does not index had no second source at all, which
        // is why the snapshot showed quote freshness missing=371 against
        // fresh=3, and why the exit scheduler logged eval=101151 with
        // SL=0 CATA=0 TP=0 TRAIL=0 ‚Äî it cannot evaluate what it cannot
        // price.
        //
        // PriceResolverFallback already solves exactly this with six
        // KEYLESS sources tried in measured-health order ‚Äî DexScreener,
        // Jupiter Lite, RAYDIUM, PumpFun, GeckoTerminal ‚Äî and it was
        // wired to LiveWalletReconciler only. Paper positions, which is
        // where essentially all of this bot's inventory lives, never
        // reached it. Raydium in particular is a first-class Solana
        // source for graduated and fresh-launch mints and had never been
        // contacted once: it appears nowhere in ApiHealthMonitor.
        //
        // Runs BEFORE the Birdeye path so the keyless chain gets first
        // refusal and Birdeye becomes the last resort it should always
        // have been. Capped per tick so a large missing set cannot stall
        // the 1Hz cadence V5.0.6945 just restored; leftovers are picked
        // up on subsequent ticks.
        if (missingBeforeKeyless6946.isNotEmpty()) {
            val solUsdHint6946 = try { WalletManager.lastKnownSolPrice } catch (_: Throwable) { 0.0 }
            var resolved6946 = 0
            // V5.0.6958 ¬ßTHE_EXIT_PRESSURE_SIGNAL_NOBODY_POLLED.
            //
            // RuntimeTune6833.exitWorkerShouldBoost(openPositions, cashRatio)
            // documents itself as "callers running the exit worker loop poll
            // this to decide whether to raise their scheduling priority." It
            // had ZERO callers. It fires when opens > 45 or cash ratio < 20%,
            // and the operator's snapshot had 94 open positions ‚Äî so the
            // boost condition has been continuously TRUE while the exit path
            // starved, and nothing ever asked.
            //
            // Applied to the thing that is actually the bottleneck rather
            // than to thread priority. 6946 capped this keyless rescue at 8
            // mints per tick to protect the 1Hz cadence. With 94 opens and
            // 371 missing marks that is ~46 seconds to sweep the backlog
            // once ‚Äî and a position the scheduler cannot price is a position
            // it cannot exit, which is the whole defect chain from 6945/6946.
            //
            // Under boost the cap rises to 24, sweeping the same backlog in
            // ~15s. Still bounded, still leaves headroom inside the 1Hz
            // budget (the fixed-rate delay from 6945 absorbs the extra work
            // and the 150ms floor stops a slow pass spinning), and it only
            // widens under exactly the condition the authority was written
            // to detect. Raising thread priority instead was rejected: this
            // app already has an open ANR at maxFrameGap=43s and starving
            // the main thread further to fix an exit problem trades one
            // failure for a worse one.
            val keylessCap6958 = try {
                val opens6958 = openMints.size
                // Cash ratio = free SOL / (free SOL + SOL actually deployed
                // in open positions). Both terms are SOL ‚Äî an earlier draft
                // of this divided SOL by a position COUNT, which is not a
                // ratio of anything and would have made the gate fire on
                // position count alone.
                val cashRatio6958 = try {
                    val freeSol6958 = if (RuntimeModeAuthority.isPaper())
                        status.paperWalletSol else status.walletSol
                    val deployedSol6958 = synchronized(status.tokens) {
                        status.tokens.values
                            .filter { it.position.isOpen }
                            .sumOf { it.position.costSol.coerceAtLeast(0.0) }
                    }
                    val total6958 = freeSol6958 + deployedSol6958
                    if (total6958 > 0.0) freeSol6958 / total6958 else 1.0
                } catch (_: Throwable) { 1.0 }
                if (com.lifecyclebot.engine.truth.RuntimeTune6833
                        .exitWorkerShouldBoost(opens6958, cashRatio6958)) 24 else 8
            } catch (_: Throwable) { 8 }
            // V5.0.7283 ‚Äî `take(cap)` from the head of the same list every
            // tick: when the first eight could not be priced, the ninth
            // and onward were never asked. Rotate the start each tick.
            val chainOrder7283 = if (missingBeforeKeyless6946.size <= 1) missingBeforeKeyless6946 else {
                val off = ((keylessChainCursor7283 % missingBeforeKeyless6946.size) + missingBeforeKeyless6946.size) % missingBeforeKeyless6946.size
                missingBeforeKeyless6946.drop(off) + missingBeforeKeyless6946.take(off)
            }
            var chainWalked7283 = 0
            for (mint in chainOrder7283.take(keylessCap6958)) {
                // The chain is serial and each resolve may walk six providers
                // at up to 4 s each. Past the budget the rest wait for the next
                // tick rather than the tick ‚Äî and the exits ‚Äî for them.
                if (System.currentTimeMillis() - tickStartedAtMs6945 >= KEYLESS_CHAIN_BUDGET_MS_7283) {
                    try { PipelineHealthCollector.labelInc("MARK_KEYLESS_CHAIN_BUDGET_DEFERRED_7283") } catch (_: Throwable) {}
                    break
                }
                chainWalked7283++
                markRescuePhase7807("keyless_chain:${mint.take(8)}")
                val r = try {
                    com.lifecyclebot.engine.sell.PriceResolverFallback.resolve(mint, solUsdHint6946)
                } catch (_: Throwable) { null }
                val px = r?.priceUsd ?: 0.0
                if (px > 0.0) {
                    priceMap[mint] = px
                    markSource6999[mint] = "KEYLESS_" + (r?.source?.name ?: "UNKNOWN")
                    resolved6946++
                    try {
                        PipelineHealthCollector.labelInc("MARK_KEYLESS_FALLBACK_6946_${r?.source?.name ?: "UNKNOWN"}")
                    } catch (_: Throwable) {}
                }
            }
            keylessChainCursor7283 += chainWalked7283.coerceAtLeast(1)
            if (resolved6946 > 0) {
                try {
                    PipelineHealthCollector.labelInc("MARK_KEYLESS_FALLBACK_RESOLVED_6946")
                    ForensicLogger.lifecycle("MARK_KEYLESS_FALLBACK_6946",
                        "missing=${missingBeforeKeyless6946.size} resolved=$resolved6946 note=paper_positions_now_use_the_keyless_chain")
                } catch (_: Throwable) {}
            }
        }

        // Recomputed after the keyless pass so the Birdeye path below
        // only sees mints that are still genuinely unpriced.
        // V5.0.6970 ‚Äî Solana set only; Birdeye's price endpoint is also
        // Solana-scoped, so cross-asset mints here were a guaranteed miss
        // against a budget that is already 401-dead.
        val missing = solanaMints6970.filter { it !in priceMap }
        if (missing.isNotEmpty()) {
            markRescuePhase7807("birdeye")
            // ‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê
            // V5.9.946 ‚Äî BIRDEYE FALLBACK BUDGET DISCIPLINE.
            //
            // Operator V5.9.945 dump revealed THIS loop was the dominant
            // CU burn source ‚Äî not the V5.9.937-942 prefetch. With 55
            // open positions and ~30 DS-missing mints per tick (mostly
            // fresh PUMP_FUN_NEW with liq=$0.0 that DS hasn't indexed),
            // this loop was firing ~30 Birdeye calls every 5s = ~360/min
            // √ó 60min √ó 5CU = ~108K CU/hour, ~2.6M CU/day. Combined
            // with prefetch = 75% monthly burn in 10 hours.
            //
            // The V5.9.924 cost-comment ("8 positions, 3-4 DS misses,
            // ‚â§4 calls/sec") rotted as position cap grew and PUMP_FUN
            // intake exploded. Same anti-pattern as V5.9.945 #87.23.
            //
            // Three discipline knobs:
            //   1. BUDGET GATE ‚Äî respect BirdeyeBudgetGate. If we're
            //      at the daily cap, fall back to last known price
            //      (will trip a hard SL eventually).
            //   2. CHRONIC-MISS BACKOFF ‚Äî if a mint has been DS-missing
            //      for >60s, it's almost certainly rugged or DS-unindexed.
            //      Slow retry to once every 60s instead of 5s. Saves
            //      ~10√ó on the chronic offenders.
            //   3. PER-TICK CAP ‚Äî never burn more than 5 Birdeye calls
            //      from a single tick. If 30 mints are missing, we'll
            //      cycle through them across multiple ticks.
            // ‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê
            val cfg2 = try { ConfigStore.load(applicationContext) } catch (_: Throwable) { null }
            val key = cfg2?.birdeyeApiKey
            if (!key.isNullOrBlank()) {
                val birdeye = try { com.lifecyclebot.network.BirdeyeApi(key) } catch (_: Throwable) { null }
                if (birdeye != null) {
                    val nowMs = System.currentTimeMillis()
                    var burnedThisTick = 0
                    // V5.9.1123 ‚Äî Birdeye emergency conservation: provider
                    // account is ~300% over monthly. Use at most one fallback
                    // price per tick and only through the emergency gate.
                    val perTickCap = 1
                    for (mint in missing) {
                        if (burnedThisTick >= perTickCap) break
                        val lastFb = openPosFallbackLastAttempt[mint] ?: 0L
                        val firstMiss = openPosFallbackFirstMiss.getOrPut(mint) { nowMs }
                        val chronicMs = nowMs - firstMiss
                        // Cooldown: 5s normally, 60s for chronic (>60s missing)
                        val cooldownMs = if (chronicMs > 60_000L) 60_000L else 5_000L
                        if (nowMs - lastFb < cooldownMs) continue
                        // Budget gate ‚Äî if we're at cap, skip. Open-position
                        // safety still has hard-SL via the position's last
                        // known price (price will go stale ‚Üí SL trips later).
                        if (!com.lifecyclebot.engine.BirdeyeBudgetGate.canAffordOpenPositionEmergency(1)) {
                            com.lifecyclebot.engine.BirdeyeBudgetGate.logThrottleIfDue()
                            break
                        }
                        openPosFallbackLastAttempt[mint] = nowMs
                        burnedThisTick++
                        val price = try { birdeye.getTokenPriceEmergency(mint) } catch (_: Throwable) { null }
                        if (price != null && price > 0.0) {
                            priceMap[mint] = price
                            markSource6999[mint] = "BIRDEYE_PRICE_FALLBACK"
                            // Reset chronic counter on success
                            openPosFallbackFirstMiss.remove(mint)
                            val tsRef = status.tokens[mint]
                            if (tsRef != null) {
                                synchronized(tsRef) {
                                    tsRef.lastPriceSource = "BIRDEYE_PRICE_FALLBACK"
                                }
                            }
                            ErrorLogger.info("BotService",
                                "üì° BIRDEYE_FALLBACK: ${mint.take(8)} DS missing ‚Üí birdeye price=$price")
                        }
                    }
                }
            }
            // Clean up tracking for mints no longer in our open set
            openPosFallbackFirstMiss.keys.retainAll(openMints.toSet())
        }
        val doneAt7807 = System.currentTimeMillis()
        for ((m, src) in markSource6999) {
            val px = priceMap[m] ?: continue
            if (px.isFinite() && px > 0.0) markRescueResults7807[m] =
                RescuedMark7807(px, src, doneAt7807, markObservedAt8870[m] ?: doneAt7807)
        }
        try {
            PipelineHealthCollector.labelInc("MARK_RESCUE_PASS_7807")
            ForensicLogger.lifecycle(
                "MARK_RESCUE_PASS_7807",
                "requested=${missingBeforeKeyless6946Raw.size} priced=${markSource6999.size} elapsedMs=${doneAt7807 - tickStartedAtMs6945} action=published_for_next_tick",
            )
        } catch (_: Throwable) {}
    }

    private fun openPosPhase7283(phase: String) {
        try { com.lifecyclebot.engine.truth.ExitSweepTiming7264.onHotTickPhase7283(phase) } catch (_: Throwable) {}
    }

    /** V5.0.8418 ‚Äî a (re)start: hot-tick and awake gauges never measure a gap across the time the bot was stopped. */
    private fun rebaseRuntimeGauges8418() {
        try { com.lifecyclebot.engine.truth.ExitSweepTiming7264.onRuntimeStart8418() } catch (_: Throwable) {}
        try { Awake8010.resetBaseline8418() } catch (_: Throwable) {}
    }

    /** V5.0.8418 ‚Äî nothing held: the iteration sleeps the idle cadence under its own phase name (8416 read "ws_sync"). */
    private fun openPosIdle8418() {
        openPosPhase7283("idle_wait")
        try { com.lifecyclebot.engine.truth.ExitSweepTiming7264.onHotTickIdle8418() } catch (_: Throwable) {}
    }

    private fun ensureSpecialistWorkers6647() {
        if (specialistWorkerSupervisor6647?.isActive == true) return
        // Keep specialist liveness off the saturated scan/execution scope.
        // The exit worker scope is independently dispatched and already owns
        // other latency-critical runtime monitors.
        specialistWorkerSupervisor6647 = exitWorkerScope6647.launch(CoroutineName("specialist-supervisor-6647")) {
            while (status.running) {
                val now = System.currentTimeMillis()
                // V5.0.6653 ‚Äî runtime-owned terminalization.  Stale intents
                // must not depend on the operator opening/copying a report.
                try { com.lifecyclebot.engine.truth.PendingIntentBacklog6625.reap6625(30_000L) } catch (_: Throwable) {}
                try { com.lifecyclebot.engine.truth.ExpressHandoffFunnel6625.reap6627(30_000L) } catch (_: Throwable) {}
                ToolkitSignalSheet.configuredMemeDesks6647().forEach { lane ->
                    val current = specialistWorkerJobs6647[lane]
                    if (current?.isActive == true || now < (specialistRestartAfterMs6647[lane] ?: 0L)) return@forEach
                    val worker = exitWorkerScope6647.launch(CoroutineName("specialist-${lane.lowercase()}-6647")) {
                        val healthySince6647 = System.currentTimeMillis()
                        val registeredJob6647 = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]
                            ?: error("SPECIALIST_JOB_CONTEXT_MISSING")
                        com.lifecyclebot.engine.truth.SpecialistRuntimeRegistry6647.register(lane, "BotService:$lane", registeredJob6647)
                        try {
                            while (status.running) {
                                com.lifecyclebot.engine.truth.SpecialistRuntimeRegistry6647.heartbeat(lane)
                                com.lifecyclebot.engine.truth.SpecialistRuntimeRegistry6647.poll(lane)
                                if (System.currentTimeMillis() - healthySince6647 >= 30_000L) {
                                    specialistRestartFailures6647.remove(lane)
                                }
                                delay(250L)
                            }
                        } finally {
                            com.lifecyclebot.engine.truth.SpecialistRuntimeRegistry6647.stopped(lane, registeredJob6647)
                        }
                    }
                    worker.invokeOnCompletion { cause ->
                        specialistWorkerJobs6647.remove(lane, worker)
                        if (status.running) {
                            val failures = specialistRestartFailures6647
                                .computeIfAbsent(lane) { java.util.concurrent.atomic.AtomicInteger(0) }
                                .incrementAndGet()
                            val backoff = (1_000L shl (failures - 1).coerceIn(0, 5)).coerceAtMost(30_000L)
                            specialistRestartAfterMs6647[lane] = System.currentTimeMillis() + backoff
                            try { ForensicLogger.lifecycle("SPECIALIST_WORKER_RESTART_SCHEDULED_6647", "lane=$lane backoffMs=$backoff cause=${cause?.javaClass?.simpleName ?: "completed"}") } catch (_: Throwable) {}
                        }
                    }
                    specialistWorkerJobs6647[lane] = worker
                }
                delay(1_000L)
            }
        }
    }

    // V5.9.1023 ‚Äî DEDICATED BOT-LOOP DISPATCHER.
    //
    // Operator V5.9.1022 snapshot showed the bot completely dead, stuck in
    // phase=RESCUE_LAUNCHING for 10+ minutes. Every 180s the heartbeat fired
    // a new performServiceScopeRescue ‚Üí scope.launch(Dispatchers.IO) ‚Üí newJob
    // active=true, but botLoop's FIRST line (markProgress("BOTLOOP_BOOT"))
    // never ran. No BOTLOOP_STARTED, no BOTLOOP_RESCUE_THREW ‚Äî the coroutine
    // was queued but never got CPU time.
    //
    // Root cause: Dispatchers.IO thread-pool starvation. The supervisor phase
    // launches up to 100-range OkHttp .execute() blocking calls. When
    // Helius/Birdeye/DexScreener wedge in JNI socket-reads, those calls
    // ignore cancel() (native code is uncancellable). Each rescue cancels
    // the corpse and launches a NEW botLoop on the SAME saturated pool;
    // after a few rescues all 64 default IO threads are wedged and new
    // launches queue indefinitely.
    //
    // Fix: a dedicated OS thread that NEVER shares with Dispatchers.IO. Even
    // if all 64 IO threads are wedged in JNI socket-reads, this thread is
    // alive and ready to execute botLoop. The thread is daemon (won't keep
    // the JVM alive) and exclusive to botLoop/rescue dispatch. Note:
    // Dispatchers.IO.limitedParallelism(1) would NOT suffice ‚Äî it shares the
    // underlying scheduler and would also stall when the parent pool is
    // wedged. We need a separate OS thread to guarantee liveness.
    private val botLoopExecutor: java.util.concurrent.ExecutorService =
        java.util.concurrent.Executors.newSingleThreadExecutor { r ->
            Thread(r, "AATE-BotLoop-Dedicated").apply {
                isDaemon = true
                priority = Thread.NORM_PRIORITY + 1   // mild boost so it preempts cheap IO chatter
            }
        }
    private val botLoopDispatcher: CoroutineDispatcher = botLoopExecutor.asCoroutineDispatcher()

    private val dex    = DexscreenerApi()
    @Volatile private var serviceForegroundActive6487: Boolean = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock6032: android.net.wifi.WifiManager.WifiLock? = null

    private fun ensureRuntimeWifiLock6032(reason: String) {
        try {
            val existing = wifiLock6032
            if (existing?.isHeld == true) return
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? android.net.wifi.WifiManager ?: return
            wifiLock6032 = wm.createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "lifecyclebot:network:always_on_6032").also {
                it.setReferenceCounted(false)
                it.acquire()
            }
            try { ForensicLogger.lifecycle("ALWAYS_ON_WIFI_LOCK_REASSERTED_6032", "reason=$reason held=true runtime=${status.running} loop=${loopJob?.isActive == true} hotExit=${hotExitJob?.isActive == true}") } catch (_: Throwable) {}
        } catch (t: Throwable) {
            try { ErrorLogger.warn("BotService", "ALWAYS_ON_WIFI_LOCK_REASSERT_FAILED_6032 reason=$reason err=${t.message}") } catch (_: Throwable) {}
        }
    }

    private fun ensureRuntimeWakeLock6031(reason: String) {
        try {
            val existing = wakeLock
            if (existing?.isHeld == true) return
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lifecyclebot:trading:always_on_6031").also {
                it.setReferenceCounted(false)
                it.acquire()
            }
            try { ForensicLogger.lifecycle("ALWAYS_ON_WAKELOCK_REASSERTED_6031", "reason=$reason held=true runtime=${status.running} loop=${loopJob?.isActive == true} hotExit=${hotExitJob?.isActive == true}") } catch (_: Throwable) {}
        } catch (t: Throwable) {
            try { ErrorLogger.warn("BotService", "ALWAYS_ON_WAKELOCK_REASSERT_FAILED_6031 reason=$reason err=${t.message}") } catch (_: Throwable) {}
        }
    }

    private fun ensureAlwaysOnRuntimeGuards6031(reason: String) {
        try {
            startForeground(NOTIF_ID, buildRunningNotif())
            serviceForegroundActive6487 = true
        } catch (t: Throwable) {
            serviceForegroundActive6487 = false
            try { PipelineHealthCollector.labelInc("BACKGROUND_FGS_REASSERT_FAILED_6487") } catch (_: Throwable) {}
            try { ErrorLogger.warn("BotService", "foreground reassert failed reason=$reason err=${t.message}") } catch (_: Throwable) {}
        }
        ensureRuntimeWakeLock6031(reason)
        ensureRuntimeWifiLock6032(reason)
        // V5.0.6616 ¬ßBACKGROUND_DOZE_EXEMPTION_AUDIT (operator directive
        //   Feb 2026: "Trading pauses when Android throttles the process
        //   at screen-off"). The service holds PARTIAL_WAKE_LOCK + WiFi
        //   lock + foreground service, but Doze / App Standby / background
        //   restriction can still throttle the process's Alarm/Job
        //   cadence if the user hasn't whitelisted the app in Battery
        //   Optimization. Emit a health label on every guard pass so the
        //   operator can grep for the exact throttling class active while
        //   trading is stalled at screen-off. No behaviour change here ‚Äî
        //   this surfaces the root cause so the user can whitelist via
        //   Settings ‚Üí Battery ‚Üí Battery Optimization ‚Üí LifecycleBot ‚Üí
        //   "Don't optimize". Folded into the 6616 patch as a companion
        //   background-liveness diagnostic; the journal repair proper
        //   lives in JournalEconomicAuthority6616.
        try {
            val pm6613 = getSystemService(Context.POWER_SERVICE) as? PowerManager
            val whitelisted6613 = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M)
                pm6613?.isIgnoringBatteryOptimizations(packageName) ?: false else true
            if (!whitelisted6613) {
                PipelineHealthCollector.labelInc("BACKGROUND_DOZE_RISK_NOT_WHITELISTED_6616")
                ForensicLogger.lifecycle(
                    "BACKGROUND_DOZE_RISK_NOT_WHITELISTED_6616",
                    "reason=$reason whitelisted=false action=user_must_whitelist_in_battery_opt_settings " +
                        "note=partial_wake_lock_alone_cannot_prevent_doze_throttling",
                )
            } else {
                PipelineHealthCollector.labelInc("BACKGROUND_DOZE_EXEMPT_WHITELISTED_6616")
            }
            val am6613 = getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
            val restricted6613 = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P)
                am6613?.isBackgroundRestricted ?: false else false
            if (restricted6613) {
                PipelineHealthCollector.labelInc("BACKGROUND_ANDROID_RESTRICTED_6616")
                ForensicLogger.lifecycle(
                    "BACKGROUND_ANDROID_RESTRICTED_6616",
                    "reason=$reason isBackgroundRestricted=true action=user_must_disable_restrict_background_activity",
                )
            }
            val usm6613 = getSystemService(Context.USAGE_STATS_SERVICE) as? android.app.usage.UsageStatsManager
            val bucket6613 = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P)
                usm6613?.appStandbyBucket ?: -1 else -1
            // Bucket >= 30 (RARE) or 40 (RESTRICTED) severely throttles alarms.
            if (bucket6613 >= 30) {
                PipelineHealthCollector.labelInc("BACKGROUND_ANDROID_STANDBY_BUCKET_${bucket6613}_6616")
                ForensicLogger.lifecycle(
                    "BACKGROUND_ANDROID_STANDBY_RESTRICTED_6616",
                    "reason=$reason bucket=$bucket6613 action=doze_and_alarm_throttling_active",
                )
            }
        } catch (_: Throwable) {}
        try { scheduleKeepAliveAlarm() } catch (_: Throwable) {}
        try { ServiceWatchdog.scheduleAlarm(applicationContext) } catch (_: Throwable) {}
        val held = try { heldPositionCountForRescue() } catch (_: Throwable) { 0 }
        val shouldRun = try {
            val rp = getSharedPreferences(RUNTIME_PREFS, Context.MODE_PRIVATE)
            rp.getBoolean(KEY_WAS_RUNNING_BEFORE_SHUTDOWN, false) && !rp.getBoolean(KEY_MANUAL_STOP_REQUESTED, false)
        } catch (_: Throwable) { status.running }
        if ((status.running || shouldRun || held > 0) && hotExitJob?.isActive != true) {
            try { ensureHotExitAlive() } catch (_: Throwable) {}
        }
        if ((shouldRun || held > 0) && loopJob?.isActive != true && !startInProgress && !stopInProgress) {
            try {
                ForensicLogger.lifecycle("ALWAYS_ON_RUNTIME_RESCUE_6031", "reason=$reason held=$held shouldRun=$shouldRun statusRunning=${status.running} loopActive=false hotExit=${hotExitJob?.isActive == true}")
            } catch (_: Throwable) {}
            try { scope.launch { startBot() } } catch (_: Throwable) {}
        }
    }
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var wallet: SolanaWallet? = null

    // V5.9.73: track in-flight wallet connect so startBot() returns
    // immediately instead of blocking for 30‚Äì90s while RPC fallbacks
    // sequentially time out. stopBot() / mode switch can cancel it cleanly.
    @Volatile private var walletConnectJob: kotlinx.coroutines.Job? = null
    private lateinit var strategy: LifecycleStrategy
    internal lateinit var executor: Executor
    private lateinit var sentimentEngine: SentimentEngine
    private lateinit var safetyChecker: TokenSafetyChecker
    private lateinit var securityGuard: SecurityGuard
    private var orchestrator: DataOrchestrator? = null
    private var marketScanner: SolanaMarketScanner? = null

    // V5.9.634c ‚Äî freeze-detector state. Lives on the class (not as botLoop
    // locals) so the detector body can be extracted into runFreezeDetectorTick
    // and keep botLoop under the JVM 64KB per-method bytecode limit.
    private var freezeLastExecCount: Long = -1L
    private var freezeLastExecChangeMs: Long = 0L
    private var freezeRecoveryFiredAt: Long = 0L
    internal var tradeDb: TradeDatabase? = null
    internal var botBrain: BotBrain? = null
    lateinit var soundManager: SoundManager
    lateinit var currencyManager: CurrencyManager
    lateinit var notifHistory: NotificationHistory
    lateinit var tradeJournal: TradeJournal
    lateinit var autoMode: AutoModeEngine
    lateinit var copyTradeEngine: CopyTradeEngine
    private val copySignalHandoff9311 = CopySignalHandoff9311()
    private val copyIntakeSlots9311 = java.util.concurrent.Semaphore(4)

    // V5.0.7277 ¬ßFIVE SECONDS IS NOT SNIPING.
    //
    // PumpPortal delivered 585 launches per half hour on 5.0.7274; each one
    // waited for the next bot-loop cycle (5‚Äì9 s, 68 s worst) before V3, FDG,
    // lane election and ticketing ran, by which time a $3k-cap launch had
    // moved 3x or died. The fast lane runs the SAME per-token cycle ‚Äî every
    // gate, every authority ‚Äî immediately on the websocket event, on IO,
    // bounded to two in flight and once per mint per minute. Nothing is
    // bypassed; the wait is removed.
    private val fastLaneOnce7277 = com.lifecyclebot.engine.truth.FastLaneClaims9321()
    // V5.0.7279 ‚Äî two in flight left 229 of 734 event evaluations to the loop
    // (FAST_LANE_SATURATED_7277=229 on 5.0.7278); each pass is network-bound.
    // V5.0.9350 ‚Äî owner, 9 Dec: "theres meant to be 25 slots". 9 Dec 17:55 (5.0.9347): retry9054 expired=490 full=82 and
    // noSlot on every origin with six shared slots. 25 shared slots; under HARD / CRITICAL heap only the first six are
    // given (FastLane8962.heapHolds9350), as before.
    private val fastLaneSemaphore7277 = java.util.concurrent.Semaphore(com.lifecyclebot.engine.truth.FastLane8962.SHARED_SLOTS_9350)
    @Volatile private var loopJob: Job? = null
    @Volatile private var rapidStopLossMonitorJob: Job? = null
    @Volatile private var openPositionTickJob: Job? = null
    // V5.0.7283 ‚Äî generation of the open-position tick loop. A relaunched loop
    // takes the next generation; an iteration of an earlier generation that
    // eventually unblocks may finish, but may not write marks.
    private val openPosLoopGeneration7283 = java.util.concurrent.atomic.AtomicLong(0L)
    @Volatile private var lastOpenPosLoopRelaunchMs7283 = 0L
    private val OPEN_POS_LOOP_STALL_MS_7283 = 30_000L
    private val OPEN_POS_LOOP_RELAUNCH_MIN_GAP_MS_7283 = 60_000L
    // The serial per-mint keyless chain may walk six providers at up to 4 s
    // each per mint; past this much of an iteration the rest wait for the
    // next tick. The cursor rotates the start so the same failing mints do not
    // consume every tick's budget while the ones behind them never get a read.
    private val KEYLESS_CHAIN_BUDGET_MS_7283 = 3_000L
    @Volatile private var keylessChainCursor7283 = 0
    // V5.0.6908 ¬ßONE_MAP_WAS_DOING_TWO_JOBS_AND_THEREFORE_NEITHER.
    //
    // `tokenMintUploadInFlight` was used simultaneously as an in-flight guard
    // AND as a 60s-per-mint rate limiter, and the two uses cancelled out:
    //
    //   val prior = map.put(mint, now) ?: 0L
    //   if (now - prior >= 60_000L) launch { ... finally { map.remove(mint) } }
    //
    // On the path that DID upload, the finally-block removed the entry, so the
    // next intake hit read prior=0L and `now - 0 >= 60_000` was trivially true.
    // The throttle therefore never fired once for any mint that successfully
    // uploaded ‚Äî every scanner re-observation re-uploaded the same row to
    // Turso. That is the opposite of "save data rebuilding across the hive":
    // it spends fleet write quota re-asserting facts the hive already holds,
    // and report_count inflates by one per duplicate so the shared table's own
    // confidence signal is noise.
    //
    // Split into two structures, one fact each: `tokenMintUploadInFlight` is
    // now only ever the in-flight set (removed in `finally`), and
    // `tokenMintLastUploadedMs` is the durable last-success stamp that the
    // interval is measured against (never removed).
    private val tokenMintUploadInFlight = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val tokenMintLastUploadedMs = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val tokenMintUploadSuppressed6908 = java.util.concurrent.atomic.AtomicLong(0L)
    private val tokenMintStampSweepAtMs6908 = java.util.concurrent.atomic.AtomicLong(0L)

    /** V5.0.6908 ‚Äî minimum interval between hive uploads of the same mint. */
    private val TOKEN_MINT_UPLOAD_INTERVAL_MS_6908 = 60_000L

    /**
     * V5.0.6908 ‚Äî the last-upload stamp map is never removed from (that is the
     * whole point: removal is what killed the old throttle), so it needs its
     * own bound. A stamp older than the interval can no longer suppress
     * anything, so dropping it is free. Called on the same path that adds to
     * the map; cheap and amortised.
     */
    private fun sweepTokenMintStamps6908(nowMs: Long) {
        if (tokenMintLastUploadedMs.size < 20_000) return
        if (nowMs - tokenMintStampSweepAtMs6908.get() < 60_000L) return
        tokenMintStampSweepAtMs6908.set(nowMs)
        try {
            val it = tokenMintLastUploadedMs.entries.iterator()
            var dropped = 0
            while (it.hasNext()) {
                val e = it.next()
                if (nowMs - e.value > TOKEN_MINT_UPLOAD_INTERVAL_MS_6908 * 4) { it.remove(); dropped++ }
            }
            if (dropped > 0) PipelineHealthCollector.labelInc("TOKEN_MINT_UPLOAD_STAMPS_SWEPT_6908")
        } catch (_: Throwable) {}
    }

    // V5.9.1081 ‚Äî single-flight startup latch. Set to true the moment
    // ACTION_START is accepted, cleared when startBot() finishes
    // (success or failure). Prevents 10 rapid ACTION_START intents from
    // creating 10 concurrent runtime jobs. Used in addition to (not
    // instead of) loopJob.isActive ‚Äî startInProgress covers the window
    // BETWEEN ACTION_START being accepted and loopJob first becoming
    // active, where loopJob.isActive is still false but a startup is
    // already in flight.
    @Volatile private var startInProgress: Boolean = false

    // V5.9.762 ‚Äî EMERGENT CRITICAL #1: heartbeat/rescue rewrite.
    //
    // The class-level @Volatile loopJob is still here for backward
    // compatibility with the dozens of read-only call sites that just
    // check loopJob?.isActive. But ALL mutation now goes through the
    // synchronized helpers below to guarantee single-loop ownership
    // (CAS semantics on an Android-supported value).
    private val loopJobLock = Any()
    /** Monotonic timestamp updated whenever the loop completes a phase.
     *  The heartbeat reads (now - lastProgressAtMs) to decide whether
     *  the loop is wedged versus merely slow. Updated by markProgress(). */
    @Volatile private var lastProgressAtMs: Long = System.currentTimeMillis()
    // V5.9.935 ‚Äî re-deadlock auto-stop tracking. See heartbeat block where
    // these are read & updated (consecutiveSamePhaseRescues >= 2 within
    // 120s ‚áí auto-stop bot). Volatile because read from alarm receiver
    // thread, written from heartbeat handler thread.
    @Volatile private var lastRescueMs: Long = 0L
    @Volatile private var lastRescuePhase: String = ""
    @Volatile private var consecutiveSamePhaseRescues: Int = 0
    // V5.9.1218/1219 ‚Äî rescue debounce. Runtime 5.0.3185 showed
    // RESCUE_RELAUNCHED_SERVICE_SCOPE=104 while BOT_LOOP_TICK was still
    // advancing. Debounce only when progress is recently healthy; a stale
    // active coroutine must still be rescued.
    private val LOOP_RESCUE_MIN_INTERVAL_MS = 5L * 60_000L
    private val LOOP_RESCUE_FORCE_STALE_MS = 120_000L
    @Volatile private var lastKeepAliveAlarmScheduledMs: Long = 0L

    /** Current pipeline phase (BOT_LOOP_TICK, PRE_SUPERVISOR, SUPERVISOR,
     *  POST_SUPERVISOR, EXIT_SWEEP, CYCLE_EXIT, IDLE). Read by the heartbeat
     *  to decide whether to suppress a rescue while inside a critical
     *  long-running section. */
    @Volatile private var currentPhase: String = "IDLE"
    /** Phases where the loop legitimately runs for many seconds (RPC,
     *  exit sweep, wallet reconcile). The heartbeat will NEVER cancel
     *  a loop that is still inside one of these ‚Äî operator EMERGENT
     *  V5.9.761 dump showed the bot was actually healthy but the
     *  rescue fired anyway and ripped a working SCAN_CB out from under
     *  itself, then GlobalScope-relaunched. We never want that again. */
    private val activePhaseSet = setOf(
        "PRE_SUPERVISOR", "SUPERVISOR", "POST_SUPERVISOR",
        "SCAN_CB", "INTAKE", "SAFETY", "EXIT_SWEEP", "WALLET_SWEEP",
        "BOTLOOP_BOOT",
    )
    /** Heartbeat tolerance ‚Äî only rescue if no progress for this long.
     *  Each cycle is ~15s avg, slowest observed ~99s; 3 * 60s alarm =
     *  180s gives 12 cycle budgets. */
    private val rescueProgressGraceMs = 180_000L
    // V5.9.674 ‚Äî separate watchdog coroutine that pings the bot loop every
    // 30s and force-restarts it if it has not produced a BOT_LOOP_TICK in
    // >180s. Cancelled in stopBot() / startBot crash paths.
    private var loopHeartbeatJob: Job? = null
    /** V5.9.756 ‚Äî Emergent CRITICAL ticket item #4: periodic live-wallet reconciler.
     *  Forensics 2026-05-15: reconciler.totalChecked = 0 even with 3 live host
     *  positions. The per-cycle reconcileNow was being throttled (30 s gap) +
     *  the cycle was apparently not running at the time, so the host wallet
     *  was never being read. This dedicated job ticks every 10 s WHEN
     *  status.running == true AND live mode AND open live positions exist.
     *  Cancelled by stopBot via reconcilerJob?.cancel(). */
    private var reconcilerJob: Job? = null

    /** V5.9.905 ‚Äî HIGH-FREQUENCY EXIT MANAGER.
     *
     * Operator V5.9.899 forensics: MOON peaked at +169% then round-tripped
     * to -27.8% in 3 minutes. PURPLECUP at -45.1% with no STRICT_SL fire.
     * TRUE at -23.8% past the -20% SL still open. Root cause: the bot
     * loop completed only 4 ticks across 319s of uptime (avg cycle 8.1s,
     * max 14.1s) because degraded API keys (birdeye blank, helius
     * placeholder) blew up per-token feature fetches. With the loop
     * stalled, sweepUniversalExits ‚Äî the only place that calls
     * executor.runManageOnly for STRICT_SL / partial ladder / profit
     * lock / peak drawdown ‚Äî only fired 4 times in 5 minutes.
     *
     * The doctrine fix: exit management MUST NOT depend on scanner
     * throughput. This dedicated coroutine ticks every 2s on its own
     * IO dispatcher slot. It only walks open positions and invokes
     * executor.runManageOnly on each. NO scanner work, NO feature
     * fetches, NO entry decisions. Reads ts.lastPrice from the shared
     * TokenState (updated in parallel by scanner / WS feeds) and lets
     * the executor's own getActualPrice resolver decide what's actionable.
     *
     * Cancelled in stopBot() / startBot crash paths.
     */
    private var hotExitJob: Job? = null
    private val hotExitCoverageCursor6663 = java.util.concurrent.atomic.AtomicInteger(0)
    private val fullExitCoverageCursor6663 = java.util.concurrent.atomic.AtomicInteger(0)
    private val manageExitCoverageCursor6663 = java.util.concurrent.atomic.AtomicInteger(0)

    /** Bounded, rotating coverage prevents a stable canonical list from always
     * starting at index zero.  With a large inventory, one slow early position
     * can no longer starve every position behind it from mid-hold and exit
     * management. */
    private fun <T> rotatingExitSlice6663(
        items: List<T>,
        maxItems: Int,
        cursor: java.util.concurrent.atomic.AtomicInteger,
    ): List<T> {
        if (items.isEmpty() || maxItems <= 0) return emptyList()
        if (items.size <= maxItems) return items
        val start = Math.floorMod(cursor.getAndAdd(maxItems), items.size)
        return List(maxItems) { offset -> items[(start + offset) % items.size] }
    }



    // V5.9.1313 ‚Äî HOT-EXIT HEAL HELPER (extracted out of botLoop).
    // Returns true if the hot path was stale and this call handled the exit
    // sweep (resurrected hotExit + forced the inline backup sweep); false if
    // hotExit looks healthy and the caller should run its normal defer logic.
    // Kept as a plain (non-suspend) member fun so botLoop's coroutine state
    // machine stays small ‚Äî inlining this logic overflowed the JVM back-end's
    // method transformer ("Couldn't transform method node: botLoop").
    private fun maybeHealHotExit(loopCount: Int, openCount: Int, nowMs: Long): Boolean {
        if (openCount <= 0) {
            // No open positions ‚Üí nothing to protect. Clear any stale episode so the NEXT
            // real stall logs cleanly (once).
            hotExitStaleEpisodeActive = false
            return false
        }
        val staleMs = nowMs - lastTickExitSweepMs
        // V5.9.1318 (Item 1) ‚Äî operator doctrine: if hot exit is stale > 10s, force-reset
        // and run the universal-SL backup INDEPENDENTLY. Threshold lowered 12s ‚Üí 10s.
        val stale = lastTickExitSweepMs > 0L && staleMs >= 10_000L
        val neverRan = lastTickExitSweepMs == 0L && (nowMs - botLoopStartedAtMs) >= 10_000L
        if (!stale && !neverRan) {
            // Hot exit is healthy again ‚Üí end the stale episode so the next stall re-latches.
            if (hotExitStaleEpisodeActive) {
                hotExitStaleEpisodeActive = false
                try { ForensicLogger.lifecycle("HOT_EXIT_RECOVERED", "loop=$loopCount staleMs=$staleMs") } catch (_: Throwable) {}
            }
            return false
        }
        // We are in a stale episode. Recovery work runs EVERY loop (positions must stay
        // protected), but the loud STALE_RESET log + counter fires ONCE per episode only.
        val firstInEpisode = !hotExitStaleEpisodeActive
        if (firstInEpisode) {
            hotExitStaleEpisodeActive = true
            hotExitStaleResetCount += 1
            try {
                ForensicLogger.lifecycle(
                    "EXIT_COORDINATOR_STALE_RESET",
                    "loop=$loopCount open=$openCount hotExitLockAgeMs=$staleMs neverRan=$neverRan resets=$hotExitStaleResetCount ‚Äî force-reset hot-exit lease + independent universal-SL backup",
                )
            } catch (_: Throwable) {}
            // V5.9.1324 ‚Äî P1-7 surgical: structured stale-reset reason for snapshot.
            try {
                val structuredReason = when {
                    neverRan -> "NEVER_RAN_AFTER_BOT_START"
                    staleMs >= 60_000L -> "LOCK_AGE_>=60s"
                    staleMs >= 30_000L -> "LOCK_AGE_>=30s"
                    staleMs >= 20_000L -> "LOCK_AGE_>=20s"
                    else -> "LOCK_AGE_>=10s"
                }
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EXIT_COORDINATOR_STALE_RESET_REASON_$structuredReason")
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EXIT_COORDINATOR_OPEN_POSITIONS_AT_STALE_${minOf(openCount, 50)}")
                // V5.9.1361 P0.6 ‚Äî deterministic stale release telemetry. The lease
                // is force-reset below (ensureHotExitAlive + independent universal-SL
                // backup request), so the stale hold IS being released every episode;
                // this counter makes that release visible/trendable toward zero.
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EXIT_COORD_STALE_RELEASED")
            } catch (_: Throwable) {}
        }
        // Force-reset the hot-exit lease/lock and resurrect the manager.
        try { ensureHotExitAlive() } catch (_: Throwable) {}
        // V5.9.1522 ‚Äî P0: sell reconciler is mandatory in live; resurrect if down/zombie.
        try { ensureSellReconcilerAlive() } catch (_: Throwable) {}
        // V5.9.1470 (spec item 4) ‚Äî SINGLE-FLIGHT COALESCE. The old code re-requested the
        // coordinator EVERY loop while stale, even though full+universal were already
        // pending/running ‚Äî producing the HOT_EXIT_STALE_RESET storm (pendingFull=true,
        // pendingUniversal=true re-enqueued endlessly). Only (re)request the sweep when
        // there is NOT already a pending one; an in-flight coordinator will drain it.
        val alreadyPending = try { fullExitSweepPending.get() && universalSlSweepPending.get() } catch (_: Throwable) { false }
        if (!alreadyPending) {
            try { requestExitSweepCoordinator(reason = "HOT_EXIT_STALE_RESET", full = true, universal = true) } catch (_: Throwable) {}
        } else {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HOT_EXIT_STALE_COALESCED") } catch (_: Throwable) {}
        }
        return true
    }

    // V5.9.1313 ‚Äî RESTARTABLE / SELF-HEALING HOT-EXIT MANAGER.
    // ROOT CAUSE (operator log session a6f08d82): bot stuck holding open=10
    // pump.fun micros (vol1h=$0) with position age climbing 7s‚Üí58s, ZERO sells,
    // ZERO new entries ‚Äî "it doesn't keep trading". The hotExit 2s manager (the
    // ONLY path that calls executor.runManageOnly ‚Üí STRICT_SL / partials / profit
    // lock / STALE_FEED_EVICT) had gone silent: not a single "_hotExit tick="
    // heartbeat in 90s of logs. The job had died/been cancelled, and because it
    // was launched INLINE in startBot with NO watchdog, nothing restarted it.
    // Meanwhile the botLoop kept blindly deferring every cycle's exits to the
    // dead hot path (EXIT_SWEEP_DEFERRED_TO_HOT_EXIT), so positions could never
    // exit and the 10 slots stayed pinned ‚Üí forcedOpen=10 forever ‚Üí no volume.
    //
    // FIX: own the launch in a restartable function. Idempotent ‚Äî if the job is
    // still alive it's a no-op. If dead/null, relaunch the identical body with a
    // freshly-loaded cfg. The botLoop deferral guard calls this whenever the hot
    // path looks stale, so a dead manager is resurrected within one loop cycle.
    @Volatile private var hotExitLastResurrectMs: Long = 0L
    // V5.9.1318 (Item 1) ‚Äî stale-episode latch. HOT_EXIT_STALE_FORCING_INLINE_SWEEP was
    // firing EVERY loop while stale; the operator wants it ONCE per episode. We latch when
    // we enter a stale episode and only re-arm after a healthy sweep is observed.
    @Volatile private var hotExitStaleEpisodeActive: Boolean = false
    @Volatile private var hotExitStaleResetCount: Long = 0L
    // V5.9.1522 ‚Äî LIVE EXECUTION FINALISATION: reconciler is MANDATORY in live.
    // Extracted from botLoop startup so the P0 watchdog can re-invoke it after a
    // deferred (wallet-not-ready) start or a detected zombie state.
    private fun startSellReconciler(cfg: com.lifecyclebot.data.BotConfig, runtimeGeneration: Long) {
        // V5.9.764 ‚Äî EMERGENT CRITICAL item C: start the SellReconciler
        // watchdog. Runs every 10s in LIVE mode only; scans the host
        // wallet's open tracked positions, force-releases stale sell
        // locks past LOCK_TTL_MS, and re-queues stuck full-exits.
        // No-op if cfg.paperMode==true (the reconciler returns early).
        try {
            com.lifecyclebot.engine.sell.SellReconciler.start(
                scope = scope,
                isPaperMode = cfg.paperMode,
                hostWallet = wallet,
                // V5.9.779 ‚Äî EMERGENT MEME-ONLY: SellReconciler now actively
                // triggers a sell via the executor when it requeues. If the
                // mint is missing from status.tokens (e.g. after a stopBot
                // trim or service kill), we rehydrate a minimal TokenState
                // from the host wallet tracker so the bot can still sell
                // tokens the user holds without restarting the watchlist.
                sellTrigger = { mint, symbol, balance ->
                    DownstreamWorkQueue.reconciliation("reconciler_sell_trigger", mint) {
                        try {
                            val existing = synchronized(status.tokens) { status.tokens[mint] }
                            val ts = existing ?: rehydrateTokenStateFromTracker(mint, symbol, balance)
                            if (ts != null) {
                                val curWallet = WalletManager.getWallet()
                                val curSol = walletManager.state.value.solBalance
                                val trackerStatus = try { com.lifecyclebot.engine.HostWalletTokenTracker.getEntry(mint)?.status?.name ?: "UNKNOWN" } catch (_: Throwable) { "UNKNOWN" }
                                val requeueReason = "RECONCILER_REQUEUE_${trackerStatus}"
                                executor.requestSell(
                                    ts,
                                    requeueReason,
                                    curWallet,
                                    curSol,
                                )
                                try {
                                    ForensicLogger.lifecycle(
                                        "RECONCILER_SELL_TRIGGERED",
                                        "mint=${mint.take(10)} symbol=$symbol balance=$balance trackerStatus=$trackerStatus reason=$requeueReason rehydrated=${existing == null} async=downstream",
                                    )
                                } catch (_: Throwable) {}
                            }
                        } catch (e: Throwable) {
                            ErrorLogger.warn("BotService", "sellTrigger error: ${e.message?.take(80)}")
                        }
                    }
                },
                // V5.9.1496 ‚Äî ZERO-BALANCE CLOSE FINALITY. When the reconciler
                // debounces a zero-balance OPEN_TRACKING row to CLOSED, finish
                // the finality chain: release any lane-primary election the mint
                // still holds (so dup/reentry logic is not polluted by an
                // already-closed mint) and surface the close. We do NOT re-train
                // here: the real sell path already recorded the trade outcome
                // when the position actually sold (that is WHY balance is now 0);
                // re-recording would double-count and corrupt analytics. The
                // PositionCloseLedger stamp inside confirmZeroBalanceClose is the
                // authoritative trainable close record.
                onZeroClose = { mint, symbol, sig ->
                    // V5.0.7362 ‚Äî the reconciler's zero-with-signature close stamps the
                    // ledger only. Resume the canonical close + journal SELL from that
                    // signature (async, idempotent, wallet-matched) so canonical does not
                    // stay OPEN behind a CLOSED ledger.
                    if (!sig.isNullOrBlank()) {
                        try {
                            if (::executor.isInitialized) {
                                val ts7362 = try { status.tokens[mint] } catch (_: Throwable) { null }
                                executor.scheduleLiveSellFinalizationResume7362(mint, sig, WalletManager.getWallet() ?: wallet, ts7362)
                            }
                        } catch (_: Throwable) {}
                    }
                    DownstreamWorkQueue.reconciliation("reconciler_zero_close", mint) {
                        try {
                            val laneGuess = try {
                                synchronized(status.tokens) { status.tokens[mint]?.position?.tradingMode }
                            } catch (_: Throwable) { null }
                            // Release primary across the lanes this mint could hold.
                            val lanesToRelease = listOfNotNull(
                                laneGuess,
                                "SHITCOIN", "MOONSHOT", "BLUECHIP", "QUALITY",
                                "TREASURY", "MANIPULATED", "DIP_HUNTER", "PROJECT_SNIPER",
                                "EXPRESS", "CORE",
                            ).distinct()
                            for (ln in lanesToRelease) {
                                try {
                                    com.lifecyclebot.engine.LaneExecutionCoordinator.releaseIfPrimary(
                                        mint, ln, "ZERO_BALANCE_RECONCILER_CLOSE",
                                    )
                                } catch (_: Throwable) {}
                            }
                            try {
                                ForensicLogger.lifecycle(
                                    "RECONCILER_ZERO_CLOSE_FINALIZED",
                                    "mint=${mint.take(10)} symbol=$symbol sig=${sig ?: "none"} lanesReleased=${lanesToRelease.size} async=downstream",
                                )
                            } catch (_: Throwable) {}
                        } catch (e: Throwable) {
                            ErrorLogger.warn("BotService", "onZeroClose error: ${e.message?.take(80)}")
                        }
                    }
                },
                onHealWalletHeld = { heldMints ->
                    DownstreamWorkQueue.reconciliation("reconciler_heal_wallet_held", heldMints.firstOrNull().orEmpty()) {
                        try { healWalletHeldIntoLiveStore(heldMints) }
                        catch (e: Throwable) { ErrorLogger.warn("BotService", "onHealWalletHeld error: ${e.message?.take(80)}") }
                    }
                },
            )
            BotRuntimeController.markSellReconcilerStarted(runtimeGeneration, com.lifecyclebot.engine.sell.SellReconciler.isStarted)
            try {
                val r = com.lifecyclebot.engine.sell.SellReconciler
                val age = if (r.lastTickAtMs > 0L) System.currentTimeMillis() - r.lastTickAtMs else -1L
                ForensicLogger.lifecycle("SELL_RECONCILER", "running=${r.isStarted} ticks=${r.totalTicks} lastTickAgeMs=$age paperMode=${cfg.paperMode} gen=$runtimeGeneration")
                PipelineHealthCollector.labelInc(if (r.isStarted) "SELL_RECONCILER_RUNNING" else "SELL_RECONCILER_NOT_STARTED")
            } catch (_: Throwable) {}
            if (!cfg.paperMode) {
                scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    try { kotlinx.coroutines.delay(12_000L) } catch (_: Throwable) {}
                    val r = com.lifecyclebot.engine.sell.SellReconciler
                    val age = if (r.lastTickAtMs > 0L) System.currentTimeMillis() - r.lastTickAtMs else Long.MAX_VALUE
                    val healthy = r.isStarted && r.totalTicks > 0L && age < 30_000L
                    if (!healthy) {
                        try {
                            ForensicLogger.lifecycle("SELL_RECONCILER_LIVE_STARTUP_HARD_FAIL", "running=${r.isStarted} ticks=${r.totalTicks} lastTickAgeMs=$age gen=$runtimeGeneration pendingLiveStart=${r.pendingLiveStart}")
                            PipelineHealthCollector.labelInc("SELL_RECONCILER_LIVE_STARTUP_HARD_FAIL")
                        } catch (_: Throwable) {}
                        // V5.0.7706 ‚Äî a hard-fail that only logs is the 5.0.7705
                        // session: start() deferred because the wallet was not
                        // ready (RECONCILER_START_DEFERRED=1), this check fired
                        // once, and nothing ever retried ‚Äî the reconciler never
                        // ticked, no wallet snapshot was applied, no held-mint
                        // auto-heal ran, and GovernorRecovery sat in
                        // BLOCKED_INFRASTRUCTURE for the whole uptime. Retry here,
                        // and the bot loop now retries every cycle as well.
                        try { ensureSellReconcilerAlive() } catch (_: Throwable) {}
                    }
                }
            }
        } catch (e: Throwable) {
            BotRuntimeController.markSellReconcilerStarted(runtimeGeneration, false)
            ErrorLogger.warn("BotService", "SellReconciler start failed: ${e.message}")
        }

        // V5.0.3746 ‚Äî BALANCE PROOF POLLER (operator spec items 2 + 5 + 10).
        // Non-blocking per-mint poller that owns mints in WAITING_BALANCE_PROOF.
        // Lives only in LIVE mode (paper has no on-chain balance to resolve).
        try {
            com.lifecyclebot.engine.sell.BalanceProofPoller.start(
                scope = scope,
                isPaperMode = cfg.paperMode,
                hostWallet = wallet,
                onProofReady = { mint, symbol, reason ->
                    DownstreamWorkQueue.retry("balance_proof_ready_enqueue", mint) {
                        try {
                            // Verified raw amount now exists in SellAmountAuthority's
                            // RPC resolution. Push back into PendingSellQueue as an
                            // ACTIVE retry; BotService's pending-sell processor will
                            // invoke executor.requestSell which acquires a fresh
                            // CloseLease and broadcasts under the verified amount.
                            com.lifecyclebot.engine.PendingSellQueue.add(mint, symbol, reason)
                            try {
                                ForensicLogger.lifecycle(
                                    "BALANCE_PROOF_ENQUEUED_ACTIVE_SELL",
                                    "mint=${mint.take(10)} symbol=$symbol reason=$reason async=downstream",
                                )
                            } catch (_: Throwable) {}
                        } catch (e: Throwable) {
                            ErrorLogger.warn("BotService", "onProofReady error: ${e.message?.take(80)}")
                        }
                    }
                },
                onZeroConfirmed = { mint, symbol, reason ->
                    DownstreamWorkQueue.verification("balance_proof_zero_confirmed", mint) {
                        try {
                            // V5.0.3749 ‚Äî zero proof may close only through the tracker
                        // finality state machine. Do not release lanes / stamp close
                        // just because the poller saw a zero-like state.
                        try {
                            com.lifecyclebot.engine.HostWalletTokenTracker.recordIndependentZeroBalanceProof(
                                mint = mint,
                                sources = setOf("BALANCE_PROOF_POLLER_ZERO_STREAK", "SELL_AMOUNT_AUTHORITY_NONEMPTY_MINT_ABSENT"),
                                reason = "CONFIRMED_ZERO_FINALITY_$reason",
                            )
                        } catch (_: Throwable) {}
                        val closed = try {
                            com.lifecyclebot.engine.HostWalletTokenTracker.confirmZeroBalanceClose(
                                mint = mint,
                                hasConfirmedSellSig = false,
                                reason = "CONFIRMED_ZERO_FINALITY_$reason",
                            )
                        } catch (_: Throwable) { null }
                        if (closed != null) {
                            try {
                                com.lifecyclebot.engine.sell.LivePositionCloseAuthority.finalizeClosed(
                                    mint = mint,
                                    symbol = symbol,
                                    signature = null,
                                    reason = "BALANCE_PROOF_POLLER_ZERO_$reason",
                                    source = "balance_proof_poller_zero",
                                )
                            } catch (_: Throwable) {}
                            val lanesToRelease = listOf(
                                "SHITCOIN", "MOONSHOT", "BLUECHIP", "QUALITY",
                                "TREASURY", "MANIPULATED", "DIP_HUNTER", "PROJECT_SNIPER",
                                "EXPRESS", "CORE",
                            )
                            for (ln in lanesToRelease) {
                                try { com.lifecyclebot.engine.LaneExecutionCoordinator.releaseIfPrimary(mint, ln, "CLOSED_BY_CONFIRMED_ZERO") } catch (_: Throwable) {}
                            }
                            try { ForensicLogger.lifecycle("REAP_CLOSED_CONFIRMED_ZERO", "mint=${mint.take(10)} symbol=$symbol reason=$reason") } catch (_: Throwable) {}
                        } else if (zeroConfirmedWithoutTrackerRow7736(mint, symbol, reason)) {
                            // V5.0.7736 ‚Äî handled: no tracker row to close, canonical row quarantined.
                        } else {
                            try { ForensicLogger.lifecycle("REAP_SKIPPED_BALANCE_UNKNOWN", "mint=${mint.take(10)} symbol=$symbol reason=$reason no_independent_zero_finality_or_last_positive") } catch (_: Throwable) {}
                        }
                        } catch (e: Throwable) {
                            ErrorLogger.warn("BotService", "onZeroConfirmed error: ${e.message?.take(80)}")
                        }
                    }
                },
            )
        } catch (e: Throwable) {
            ErrorLogger.warn("BotService", "BalanceProofPoller start failed: ${e.message}")
        }
    }

    /**
     * V5.0.7736 ‚Äî the poller's zero streak (two complete wallet snapshots without
     * the mint) on a mint the tracker has no open row for. confirmZeroBalanceClose
     * returns null when there is no tracker row, or the tracker already holds it
     * closed, and the canonical LIVE row lived on: 5.0.7735 REAP_SKIPPED_BALANCE_UNKNOWN=2
     * against ZERO_BALANCE_CONFIRMED=4, two recovered ghosts at -99% holding slots.
     * The canonical row is quarantined (no invented sale, as 7362 does), the close
     * authority is finalized and the lanes released. A wallet that later shows the
     * token reopens it through the reconciler's still-held repair.
     */
    private fun zeroConfirmedWithoutTrackerRow7736(mint: String, symbol: String, reason: String): Boolean {
        val entry = try { com.lifecyclebot.engine.HostWalletTokenTracker.getEntry(mint) } catch (_: Throwable) { null }
        // V5.0.8094 forensic ‚Äî STALE_RECOVERY_UNPROVEN means the TRACKER's own proof was inconclusive; this path only runs
        // on the poller's zero streak (two complete wallet snapshots without the mint), which is the conclusive proof.
        // 8093 EcYVFG sat there re-issuing catastrophic exits at -62% against an empty wallet.
        val trackerHasNothing = entry == null ||
            entry.status == com.lifecyclebot.engine.HostWalletTokenTracker.PositionStatus.CLOSED ||
            entry.status == com.lifecyclebot.engine.HostWalletTokenTracker.PositionStatus.CLOSED_SOLD_BY_AATE ||
            entry.status == com.lifecyclebot.engine.HostWalletTokenTracker.PositionStatus.STALE_RECOVERY_UNPROVEN
        if (!trackerHasNothing) return false
        val canon = try {
            com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.openPositions()
                .filter { it.mint == mint && it.mode.equals("live", ignoreCase = true) }
        } catch (_: Throwable) { emptyList() }
        if (canon.isEmpty()) return false
        canon.forEach {
            try { com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.quarantine(it.positionId, "CONFIRMED_ZERO_NO_TRACKER_ROW_7736") } catch (_: Throwable) {}
        }
        // V5.0.9184 ‚Äî the holding is gone for nothing: its loss is booked as a close at proceeds 0 (no sale invented)
        try { com.lifecyclebot.engine.truth.ZeroUnattributed9184.book9184(canon, symbol) } catch (_: Throwable) {}
        try {
            com.lifecyclebot.engine.sell.LivePositionCloseAuthority.finalizeClosed(
                mint = mint, symbol = symbol, signature = null,
                reason = "BALANCE_PROOF_POLLER_ZERO_NO_TRACKER_ROW_7736", source = "balance_proof_poller_zero_7736",
            )
        } catch (_: Throwable) {}
        for (ln in listOf("SHITCOIN", "MOONSHOT", "BLUECHIP", "QUALITY", "TREASURY", "MANIPULATED", "DIP_HUNTER", "PROJECT_SNIPER", "EXPRESS", "CORE")) {
            try { com.lifecyclebot.engine.LaneExecutionCoordinator.releaseIfPrimary(mint, ln, "CLOSED_BY_CONFIRMED_ZERO_7736") } catch (_: Throwable) {}
        }
        try {
            PipelineHealthCollector.labelInc("ZERO_CONFIRMED_NO_TRACKER_ROW_QUARANTINED_7736")
            ForensicLogger.lifecycle(
                "ZERO_CONFIRMED_NO_TRACKER_ROW_QUARANTINED_7736",
                "mint=${mint.take(10)} symbol=$symbol reason=$reason tracker=${entry?.status?.name ?: "none"} canonicalRows=${canon.size} action=quarantine_no_invented_sale",
            )
        } catch (_: Throwable) {}
        return true
    }

    // V5.9.1522 ‚Äî P0 WATCHDOG. Called every botLoop cycle. Guarantees the sell
    // reconciler is alive whenever the runtime is live & active. Covers three
    // illegal states the operator forensic export proved can occur:
    //   1. pendingLiveStart latched (start() ran before wallet ready) + wallet now present
    //   2. reconciler not started while walletHeldMints>0  ‚Üí P0, restart now
    //   3. live zombie: activeJobs>0 but totalTicks==0 (loop never advanced)
    @Volatile private var reconcilerWatchdogLastMs: Long = 0L
    @Volatile private var reconcilerAliveLogMs7706: Long = 0L

    private fun ensureSellReconcilerAlive() {
        val cfg = try { com.lifecyclebot.data.ConfigStore.load(applicationContext) } catch (_: Throwable) { return }
        if (cfg.paperMode) {
            // Paper reconciler is best-effort; start it if somehow down but no P0.
            if (!com.lifecyclebot.engine.sell.SellReconciler.isStarted && status.running) {
                val gen = try { BotRuntimeController.currentGeneration() } catch (_: Throwable) { 0L }
                try { startSellReconciler(cfg, gen) } catch (_: Throwable) {}
            }
            return
        }
        if (!status.running) return
        // debounce restarts (3s) so a transient race can't spawn a storm
        val now = System.currentTimeMillis()
        if (now - reconcilerWatchdogLastMs < 3_000L) return

        val recon = com.lifecyclebot.engine.sell.SellReconciler
        // V5.0.7706 ‚Äî called every bot-loop cycle now; the status line is
        // rate-limited to once a minute so a healthy reconciler is not a
        // forensic row every five seconds.
        if (now - reconcilerAliveLogMs7706 >= 60_000L) {
            reconcilerAliveLogMs7706 = now
            try {
                val age = if (recon.lastTickAtMs > 0L) System.currentTimeMillis() - recon.lastTickAtMs else -1L
                ForensicLogger.lifecycle("SELL_RECONCILER", "running=${recon.isStarted} ticks=${recon.totalTicks} lastTickAgeMs=$age pending=${recon.pendingLiveStart}")
            } catch (_: Throwable) {}
        }
        val walletHeld = try { HostWalletTokenTracker.getActuallyHeldCount() } catch (_: Throwable) { 0 }
        val activeJobs = try { com.lifecyclebot.engine.sell.SellJobRegistry.snapshot().size } catch (_: Throwable) { 0 }
        val zombie = try { recon.isLiveZombie(activeJobs) } catch (_: Throwable) { false }
        val walletReady = try { WalletManager.getWallet() != null } catch (_: Throwable) { false }
        // V5.9.1582 ‚Äî in LIVE, reconciler is mandatory while runtime is RUNNING,
        // even when PositionStore/tracker currently detects zero open positions. It
        // owns wallet truth healing and orphan cleanup; gating start on walletHeld>0
        // leaves sellReconcilerStarted=false and lets stale orphan penalties poison buys.
        val deadWhileLive = (!recon.isStarted || recon.pendingLiveStart) && walletReady
        val deadWhileHeld = (!recon.isStarted || recon.pendingLiveStart) && walletHeld > 0
        val pendingNowSatisfiable = recon.pendingLiveStart && walletReady

        if (zombie || deadWhileLive || deadWhileHeld || pendingNowSatisfiable) {
            reconcilerWatchdogLastMs = now
            val gen = try { BotRuntimeController.currentGeneration() } catch (_: Throwable) { 0L }
            try {
                ForensicLogger.lifecycle(
                    "SELL_RECONCILER_P0_RESTART",
                    "zombie=$zombie deadWhileLive=$deadWhileLive deadWhileHeld=$deadWhileHeld pendingSatisfiable=$pendingNowSatisfiable " +
                    "walletHeld=$walletHeld activeJobs=$activeJobs started=${recon.isStarted} totalTicks=${recon.totalTicks} walletReady=$walletReady",
                )
            } catch (_: Throwable) {}
            try { ErrorLogger.error("BotService", "üö® P0 SELL_RECONCILER restart ‚Äî walletHeld=$walletHeld activeJobs=$activeJobs started=${recon.isStarted} ticks=${recon.totalTicks}") } catch (_: Throwable) {}
            try { recon.stop() } catch (_: Throwable) {}
            try { startSellReconciler(cfg, gen) } catch (e: Throwable) {
                ErrorLogger.warn("BotService", "P0 reconciler restart failed: ${e.message}")
            }
            // nudge an immediate tick so totalTicks advances out of zombie band
            try { recon.requestImmediateTick() } catch (_: Throwable) {}
        }
    }

    private fun ensureHotExitAlive() {
        try {
            if (hotExitJob?.isActive == true) return
        } catch (_: Throwable) {}
        // Debounce resurrections so a transient race can't spawn a storm.
        val nowMs = System.currentTimeMillis()
        if (nowMs - hotExitLastResurrectMs < 3_000L) return
        hotExitLastResurrectMs = nowMs
        val cfg = try { com.lifecyclebot.data.ConfigStore.load(applicationContext) } catch (_: Throwable) { return }
        val runtimeGeneration = try { BotRuntimeController.currentGeneration() } catch (_: Throwable) { 0L }
        try {
            ForensicLogger.lifecycle(
                "HOT_EXIT_RESURRECTED",
                "prevActive=${hotExitJob?.isActive} running=${status.running} gen=$runtimeGeneration ‚Äî relaunching 2s exit manager",
            )
        } catch (_: Throwable) {}
        try { hotExitJob?.cancel() } catch (_: Throwable) {}
        // V5.0.7809 ‚Äî the 2s exit manager runs on the held hot-path pool, not on
        // Dispatchers.IO where discovery's blocking provider calls could leave its
        // delay() resumption waiting for a thread (stale heartbeat, Field Manual L240).
        hotExitJob = scope.launch(hotPathDispatcher7807) {
            try { kotlinx.coroutines.delay(2_000L) } catch (_: Throwable) {}
            var tick = 0L
            while (status.running) {
                tick++
                try {
                    val curWallet = WalletManager.getWallet()
                    val curSol = status.getEffectiveBalance(cfg.paperMode)
                    val openTokens = canonicalExitTokenSnapshot6512()
                    // V5.0.7371 ‚Äî the loop is alive with nothing in its scope. The
                    // watchdog counts open positions across modes, so with only
                    // paper positions open every cycle over 10s read as a dead
                    // hot-exit: 6 false EXIT_COORDINATOR_STALE_RESETs on 5.0.7368.
                    if (openTokens.isEmpty()) lastTickExitSweepMs = System.currentTimeMillis()
                    if (openTokens.isNotEmpty()) {
                        // V5.9.1196 ‚Äî make hotExit the authoritative active
                        // exit-maintenance heartbeat. 3163 showed POST_SUPERVISOR
                        // and openPositionTick still launching duplicate sweeps
                        // while this 2s manager was already walking open positions,
                        // causing EXIT_SWEEP/UNIVERSAL_SL coalesced + reset storms.
                        // Updating this timestamp lets botLoop/openPositionTick defer
                        // to the hot path without weakening hard-floor management.
                        lastTickExitSweepMs = System.currentTimeMillis()
                        val managedThisTick6663 = rotatingExitSlice6663(
                            openTokens, maxItems = 24, cursor = hotExitCoverageCursor6663,
                        )
                        managedThisTick6663.forEach { ts ->
                            // V5.0.7251 ‚Äî this timestamp is a progress heartbeat.
                            // V5.0.7809 ‚Äî each position's unit now runs on its own
                            // single-flight worker (dispatchHotExitUnit7809): a live
                            // sell inside runManageOnly (quote/sign/broadcast/confirm,
                            // multi-second Thread.sleep retries) used to hold this loop
                            // >=10s -> EXIT_COORDINATOR_STALE_RESET with only 4 open,
                            // and every other position's stop waited behind it
                            // (Field Manual L240, L248).
                            try {
                                dispatchHotExitUnit7809(ts, curWallet, curSol)
                            } finally {
                                lastTickExitSweepMs = System.currentTimeMillis()
                            }
                        }

                        // V5.0.5999 ‚Äî WIRED: LaneTransitionManager consulted
                        // every 5 hot-exit ticks (~10s) per open position.
                        // Operator directive 2026-07-02: "layer and trader
                        // promotion is meant to be there for all lanes,
                        // layers and traders." This is the universal
                        // promotion pathway ‚Äî +100% winners ‚Üí MOONSHOT,
                        // +25% established ‚Üí CashGen compounding, mcap-band
                        // rotation, PROJECT_SNIPER graduation, paused-lane
                        // rotation. Every open position gets to be considered
                        // for promotion/rotation without waiting on scanner
                        // cycle time. Non-blocking ‚Äî decisions are logged +
                        // update ts.position.tradingMode; actual exit happens
                        // through the standard exit path.
                        if (tick % 5L == 0L) {
                            openTokens.forEach { ts ->
                                try {
                                    val entry = ts.position.entryPrice
                                    if (entry > 0.0 && ts.lastPrice > 0.0) {
                                        val pnlPct = (ts.lastPrice - entry) / entry * 100.0
                                        val currentLane = ts.position.tradingMode.ifBlank { "STANDARD" }
                                        val td = LaneTransitionManager.evaluate(currentLane, ts, pnlPct)
                                        if (td.decision != LaneTransitionManager.Decision.KEEP) {
                                            LaneTransitionManager.logTransition(ts.mint, ts.symbol, currentLane, td)
                                            // Apply PROMOTE/ROTATE by updating tradingMode.
                                            // EXIT is left to the standard exit sweep (already
                                            // running above via runManageOnly). This avoids
                                            // double-exit racing with the exit sweep.
                                            if ((td.decision == LaneTransitionManager.Decision.PROMOTE ||
                                                 td.decision == LaneTransitionManager.Decision.ROTATE) &&
                                                td.targetLane != null && td.targetLane != currentLane) {
                                                // V5.0.6855 ¬ßPROMOTION_ERASED_THE_ORIGINATING_LANE ‚Äî
                                                // this line overwrote tradingMode in place and kept no
                                                // record, so a +100% winner entered by SHITCOIN closed
                                                // credited entirely to MOONSHOT. Both lanes were then
                                                // learning from a trade one of them never took: the
                                                // originating lane never found out its pick ran, and
                                                // the destination lane's entry statistics were
                                                // inflated by entries it did not make. Position
                                                // .modeHistory exists for exactly this and is already
                                                // persisted (PositionPersistence:784/872) and written
                                                // the same way by the HoldingLogicLayer mode switch at
                                                // Executor:9406 ‚Äî it just was not written here.
                                                //
                                                // Also refuse to re-lane a ghost. EmergentGuardrails
                                                // .shouldBlockPromotion() is the declared authority for
                                                // this and has zero callers, but it blocks whenever its
                                                // legacy registry has no row, and that registry is only
                                                // repopulated on persistence restore ‚Äî so using it here
                                                // would false-block live promotions. The invariant it
                                                // encodes (an active position with real size) is
                                                // checked directly instead.
                                                val promotable6855 = ts.position.isOpen && ts.position.qtyToken > 0.0
                                                if (RunnerExitProfile7277.refusesLaneChange(currentLane, td.targetLane)) {
                                                    // V5.0.7369 ‚Äî a runner-lane entry keeps its runner exits.
                                                } else if (!promotable6855) {
                                                    try { PipelineHealthCollector.labelInc("LANE_PROMOTION_BLOCKED_GHOST_6855") } catch (_: Throwable) {}
                                                } else {
                                                    ts.position.modeHistory = if (ts.position.modeHistory.isEmpty()) {
                                                        "$currentLane>${td.targetLane}"
                                                    } else {
                                                        "${ts.position.modeHistory}>${td.targetLane}"
                                                    }
                                                    ts.position.tradingMode = td.targetLane
                                                    try { PipelineHealthCollector.labelInc("LANE_PROMOTION_APPLIED_6855") } catch (_: Throwable) {}
                                                }
                                            }
                                        }
                                    }
                                } catch (_: Throwable) { /* transition eval must never break hotExit */ }
                            }
                        }

                        // V5.9.1196 ‚Äî low-cadence orphan/treasury sweep backup.
                        // runManageOnly covers strict SL / partials / profit locks
                        // every 2s. The heavier full/universal sweeps are retained
                        // as a 30s backup only when their single-flight gate is free.
                        // This preserves orphan rescue without spawning reset storms.
                        if (tick % 15L == 0L) {
                            try {
                                if (!exitSweepInFlight.get()) {
                                    launchExitSweepAsync("HOT_EXIT_PERIODIC")
                                } else {
                                    ForensicLogger.lifecycle("HOT_EXIT_FULL_SWEEP_SKIPPED", "reason=already_in_flight tick=$tick open=${openTokens.size}")
                                }
                            } catch (_: Throwable) {}
                            try {
                                if (!slSafetyNetInFlight.get()) {
                                    launchUniversalSlSweepAsync(cfg, curWallet)
                                } else {
                                    ForensicLogger.lifecycle("HOT_EXIT_UNIVERSAL_SL_SKIPPED", "reason=already_in_flight tick=$tick open=${openTokens.size}")
                                }
                            } catch (_: Throwable) {}
                        }

                        // V5.9.940 ‚Äî STEALTH MINT-BURN MONITOR producer side.
                        // Every 45 ticks (~90s) poll BirdeyeMintBurnMonitor for
                        // each open position. registerOpen is idempotent so we
                        // just call it every cycle (cheap put on existing key).
                        // check() is suspend ‚Üí launch on the same IO scope so
                        // it never blocks the runManageOnly path.
                        // Unregister mints whose positions have closed (sync diff).
                        if (tick % 45L == 0L) {
                            try {
                                val cfgSnap = cfg
                                val mintBurnKey = cfgSnap.birdeyeApiKey
                                if (mintBurnKey.isNotBlank()) {
                                    val openMintIds = openTokens.map { it.mint }.toSet()
                                    val registered = com.lifecyclebot.engine.BirdeyeMintBurnMonitor.openMintIds()
                                    // Drop mints whose positions have closed
                                    (registered - openMintIds).forEach {
                                        com.lifecyclebot.engine.BirdeyeMintBurnMonitor.unregisterClose(it)
                                    }
                                    // Register + poll each open position
                                    openTokens.forEach { ts ->
                                        val supply = com.lifecyclebot.engine.truth.MintSupply8418.wholeOrRequest8418(ts.mint).takeIf { it > 0.0 }   // V5.0.8418 ‚Äî the mint account's supply first
                                            ?: if (ts.position.entryPrice > 0.0 && ts.position.entryMcap > 0.0) ts.position.entryMcap / ts.position.entryPrice
                                            else 0.0  // superseded by V5.0.8418 ‚Äî no "pump.fun default" 1e9: unknown supply is not registered this cycle (retried next)
                                        if (!com.lifecyclebot.engine.BirdeyeMintBurnMonitor.isRegistered(ts.mint)) {
                                            com.lifecyclebot.engine.BirdeyeMintBurnMonitor.registerOpen(ts.mint, supply)
                                        }
                                        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                            try {
                                                com.lifecyclebot.engine.BirdeyeMintBurnMonitor.check(ts.mint, mintBurnKey)
                                            } catch (_: Throwable) { /* fail-open */ }
                                        }
                                    }
                                }
                            } catch (_: Throwable) { /* fail-open */ }
                        }

                        if (tick % 30L == 0L) {
                            try {
                                ForensicLogger.phase(
                                    ForensicLogger.PHASE.EXIT_GATE,
                                    "_hotExit",
                                    "tick=$tick managed=${managedThisTick6663.size} canonicalOpen=${openTokens.size} openMints cursor=${hotExitCoverageCursor6663.get()}",
                                )
                            } catch (_: Throwable) {}
                        }
                    }
                } catch (e: Exception) {
                    ErrorLogger.debug("BotService", "hotExit tick error: ${e.message}")
                }
                try { kotlinx.coroutines.delay(2_000L) } catch (_: Throwable) { break }
            }
            ErrorLogger.info("BotService", "hotExitJob loop exited (status.running=${status.running})")
        }
        try { BotRuntimeController.registerJob(runtimeGeneration, "hotExit", hotExitJob) } catch (_: Throwable) {}
    }

    /**
     * V5.0.7809 ‚Äî run one position's hot-exit manage unit off the hot loop, at
     * most one in flight per position (ExitHotPath7809). The claim is released
     * on job completion, including a launch into an already-cancelled scope, so
     * a stopped bot cannot leave a mint wedged. Field Manual L240, L248.
     */
    private fun dispatchHotExitUnit7809(
        ts: com.lifecyclebot.data.TokenState,
        wallet: com.lifecyclebot.network.SolanaWallet?,
        walletSol: Double,
    ) {
        val key7809 = ts.mint
        val startedAt7809 = System.currentTimeMillis()
        val selling7948 = try { com.lifecyclebot.engine.sell.CloseLease.sellInFlight7948(key7809) } catch (_: Throwable) { false }
        if (!com.lifecyclebot.engine.sell.ExitHotPath7809.tryBegin(key7809, startedAt7809, selling7948, !selling7948 || com.lifecyclebot.engine.sell.ExitHotPath7809.signedSellPending8189(key7809))) {
            try { PipelineHealthCollector.labelInc("HOT_EXIT_UNIT_COALESCED_7809") } catch (_: Throwable) {}
            return
        }
        try {
            val job7809 = scope.launch(com.lifecyclebot.engine.sell.ExitHotPath7809.unitDispatcher + CoroutineName("hot-exit-unit-7809")) {
                try {
                    executor.runManageOnly(ts, wallet, walletSol)
                } catch (e: Exception) {
                    ErrorLogger.debug("BotService", "hotExit(${ts.symbol}): ${e.message}")
                }
            }
            job7809.invokeOnCompletion { com.lifecyclebot.engine.sell.ExitHotPath7809.end(key7809, startedAt7809) }
        } catch (_: Throwable) {
            com.lifecyclebot.engine.sell.ExitHotPath7809.end(key7809, startedAt7809)
        }
    }

    /**
     * V5.0.7809 ‚Äî the rapid monitor's peak step: ratchet the ONE canonical peak
     * (position.peakGainPct) with this valid tick, then reconcile the
     * PeakAdaptiveTrail tracker keyed by the exact position lifetime. If the
     * canonical peak lost a tick of this lifetime (a concurrent position copy),
     * it receives it back; PEAK_AUTHORITY_DIVERGENCE_6948 now fires only if
     * that repair cannot be applied. Field Manual L268.
     */
    private fun peakAuthorityTick7809(ts: com.lifecyclebot.data.TokenState, pnlPct: Double) {
        try {
            val pos7809 = ts.position
            // V5.0.8080 ‚Äî LIVE peaks ratchet from the chain-verified mark only (PositionDisplayTruth8078).
            val verifiedPnl8080 = com.lifecyclebot.engine.truth.PositionDisplayTruth8078.ratchetPeak8080(ts, pnlPct, "RAPID_7809") ?: return
            if (pos7809.entryTime <= 0L) return
            val key7809 = com.lifecyclebot.engine.truth.PeakAdaptiveTrail6390.canonicalKey7809(ts.mint, pos7809.entryTime)
            val restore7809 = com.lifecyclebot.engine.truth.PeakAdaptiveTrail6390
                .reconcileCanonical7809(key7809, verifiedPnl8080, pos7809.peakGainPct) ?: return
            val live7809 = ts.position
            if (live7809.entryTime == pos7809.entryTime && restore7809 > live7809.peakGainPct) {
                live7809.peakGainPct = restore7809
                PipelineHealthCollector.labelInc("PEAK_CANONICAL_RECEIVED_TICK_7809")
            }
            if (ts.position.peakGainPct + 5.0 < restore7809) {
                ForensicLogger.lifecycle(
                    "PEAK_AUTHORITY_DIVERGENCE_6948",
                    "mint=${ts.mint.take(10)} sym=${ts.symbol} tracked=${"%.1f".format(restore7809)}% " +
                        "position=${"%.1f".format(ts.position.peakGainPct)}% authority=position.peakGainPct key=$key7809",
                )
                PipelineHealthCollector.labelInc("PEAK_AUTHORITY_DIVERGENCE_6948")
            }
        } catch (_: Throwable) {}
    }

    private var notifIdCounter = 100

    /** V5.0.7962 ‚Äî COPY signals route live on settled live proof (the copy perps side trade needs this). */
    private fun copyLiveProven7962(): Boolean =
        com.lifecyclebot.engine.truth.SignalSourceProof7291.isProven(com.lifecyclebot.engine.truth.SignalSourceProof7291.Source.COPY)

    /** V5.0.7962 ‚Äî ...or on forward labels that clear the statistical bar (n>=20, mean-SE>gap, pf>=1.5; self-demoting). */
    private fun copyRouteLive7962(): Boolean =
        com.lifecyclebot.engine.truth.SignalSourceProof7291.liveEligible7962(com.lifecyclebot.engine.truth.SignalSourceProof7291.Source.COPY) ||
            // V5.0.8062 ‚Äî or the copy book clears the meme lane's measured round trip (labels are already net).
            try {
                com.lifecyclebot.engine.truth.SignalSourceProof7291.copyEdgeAtGap8062(
                    com.lifecyclebot.engine.truth.NetEdge8030.costPct8030("SHITCOIN", com.lifecyclebot.engine.truth.NetEdge8030.DEFAULT_TICKET_SOL, 0.0) / 100.0)
            } catch (_: Throwable) { false }

    /** V5.0.7855 ‚Äî device log carries the full ART verifier text (method, dex pc, reason). */
    private fun bootFailure7855(t: Throwable) {
        ErrorLogger.crash("BotService", "SERVICE_BOOTSTRAP_FAILED_6516: ${t.javaClass.simpleName}: ${t.message}", t)
        try { android.util.Log.e("AATE_BOOT_FAIL_7855", "${t.javaClass.name}: ${t.message.orEmpty().take(3000)}", t) } catch (_: Throwable) {}
        try { RuntimeBootstrapWatchdog8144.failure(t) } catch (_: Throwable) {}  // V5.0.8144 ‚Äî which step, which rejected class
    }

    override fun onCreate() {
        PendingSellQueue.urgentRetry8387 = { mint, reason -> urgentPendingSell8387(mint, reason) }   // V5.0.8387
        PendingSellQueue.normalRetry9430 = { mint, reason -> normalPendingSell9430(mint, reason) }   // V5.0.9430
        com.lifecyclebot.engine.sell.NoSignatureLease8315.normalRetry9465 = { normalUnsubmittedSell9465(it) }
        super.onCreate()
        android.util.Log.i("AATE_BOOTSTRAP", "SERVICE_ONCREATE_PHASE_7438 phase=ENTERED")
        instance = this
        // A service object reaching onCreate is the fresh owner requested by the
        // post-stop dispatcher.  It is now safe for ACTION_START to proceed.
        stopInProgress = false
        restartAfterStopDispatchPending6518 = false

        // Must call startForeground() within 5 seconds of startForegroundService() or Android
        // throws ForegroundServiceDidNotStartInTimeException. Do it here before any slow init.
        createChannels()
        startForeground(NOTIF_ID, buildRunningNotif())
        serviceForegroundActive6487 = true
        android.util.Log.i("AATE_BOOTSTRAP", "SERVICE_ONCREATE_PHASE_7438 phase=FOREGROUND_READY")
        ensureRuntimeWakeLock6031("onCreate_after_startForeground")
        ensureRuntimeWifiLock6032("onCreate_after_startForeground")

        try {
            // Initialize error logger first so we can capture any init errors
            ErrorLogger.init(applicationContext)
            android.util.Log.i("AATE_BOOTSTRAP", "SERVICE_ONCREATE_PHASE_7438 phase=LOGGER_READY")
            // V5.0.6515 ‚Äî P0 STARTUP ANR REPAIR. This durable replay previously
            // called SharedPreferences.all and rebuilt up to 8,192 economic events,
            // positions, lots, duplicate refunds, and projections synchronously in
            // Service.onCreate() on Android's main thread. Large real-device history
            // therefore caused an immediate fatal ANR while clean CI installs passed.
            // Start foreground first (above), then perform the complete canonical
            // bootstrap on the service IO scope. startBot() is hard-barriered below:
            // no scanner/executor may run until this succeeds.
            canonicalBootstrapReady6515 = false
            canonicalBootstrapSucceeded6515 = false
            val canonicalCtx6515 = applicationContext
            canonicalBootstrapJob6515 = scope.launch(kotlinx.coroutines.CoroutineName("canonical-bootstrap-6515")) {
                val started6515 = android.os.SystemClock.elapsedRealtime()
                val markCanonical7438: (String) -> Unit = { phase ->
                    android.util.Log.i("AATE_BOOTSTRAP", "CANONICAL_BOOTSTRAP_PHASE_7438 phase=$phase elapsedMs=${android.os.SystemClock.elapsedRealtime() - started6515}")
                    try { CanonicalBootstrapTimeline7557.mark(phase) } catch (_: Throwable) {}
                }
                try { CanonicalBootstrapTimeline7557.beginAttempt() } catch (_: Throwable) {}
                markCanonical7438("JOB_ENTERED")
                try {
                    val startCap6432 = try {
                        com.lifecyclebot.data.ConfigStore.load(canonicalCtx6515).paperSimulatedBalance
                    } catch (_: Throwable) { 11.76 }
                    markCanonical7438("EVENT_REPLAY_START")
                    com.lifecyclebot.engine.truth.EconomicEventSchema6464.init6486(canonicalCtx6515)
                    markCanonical7438("EVENT_REPLAY_DONE")
                    val durableReplayFrame9324 = com.lifecyclebot.engine.truth.EconomicEventSchema6464.replayFrame9324()
                    val durableEconomicEvents6486 = durableReplayFrame9324.events
                    try { ForensicLogger.lifecycle("CANONICAL_REPLAY_FRAME_9324",
                        "version=${durableReplayFrame9324.version} events=${durableEconomicEvents6486.size} exactLots=${durableReplayFrame9324.exactLots.size} " +
                            "legacyMints=${durableReplayFrame9324.legacyUnattributed.perMintQty.size} provenanceComplete=${durableReplayFrame9324.provenanceComplete} reason=${durableReplayFrame9324.provenanceReason}") } catch (_: Throwable) {}
                    // V5.0.7387 ‚Äî a paper<->live switch recreates the service in the SAME
                    // process, where the canonical position and lot authorities (process
                    // singletons) already hold this exact event set. Rebuild only when the
                    // process has not built them yet or the durable event count moved.
                    val eventsN7387 = durableEconomicEvents6486.size
                    if (CanonicalRebuildMemo7387.builtForEvents != eventsN7387) {
                        markCanonical7438("POSITION_REBUILD_START")
                        com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.rebuildPaperFromEvents6486(durableEconomicEvents6486, durableReplayFrame9324)
                        markCanonical7438("POSITION_REBUILD_DONE")
                        com.lifecyclebot.engine.truth.CanonicalLotQuantity6464.rebuildPaperFromEvents6486(durableEconomicEvents6486, durableReplayFrame9324)
                        markCanonical7438("LOT_REBUILD_DONE")
                        CanonicalRebuildMemo7387.builtForEvents = eventsN7387
                    } else {
                        try { PipelineHealthCollector.labelInc("CANONICAL_REBUILD_SKIPPED_SAME_PROCESS_7387") } catch (_: Throwable) {}
                    }
                    markCanonical7438("LEDGER_RESTORE_START")
                    val ledgerRestored6487 = com.lifecyclebot.engine.truth.PaperAccountLedger6430
                        .initPersistent6487(canonicalCtx6515, startCap6432)
                    if (!ledgerRestored6487) {
                        val migrated6487 = com.lifecyclebot.engine.truth.CanonicalPaperReplay6464
                            .migrateLegacyLedgerOnce6487(startCap6432)
                        if (!migrated6487) com.lifecyclebot.engine.truth.PaperAccountLedger6430.persistCurrent6487()
                    }
                    try { com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.setPaperCash(com.lifecyclebot.engine.truth.PaperCapitalAuthority6577.cashSol(), "startup_paper_ledger_authority_6487") } catch (_: Throwable) {}
                    markCanonical7438("INVENTORY_REPAIR_START")
                    val inventoryRepair6490 = com.lifecyclebot.engine.truth.CanonicalPaperTransaction6486.refundDuplicateActiveMintLots6490()
                    markCanonical7438("INVENTORY_REPAIR_DONE")
                    val repairedPaperPositions6490 = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.openPositions().filter { it.mode == "paper" }
                    // V5.0.7246 ‚Äî restart/recovery positions are already canonical
                    // OPEN before any fresh-open hook can fire. Reconcile them out
                    // of discovery now so a restart cannot repopulate held mints
                    // into the watchlist or consume scanner/FDG capacity.
                    try { HeldPositionSupervisor7246.reconcileDiscoveryResidency() } catch (_: Throwable) {}
                    com.lifecyclebot.engine.EmergentGuardrails.rebuildFromCanonical6475(repairedPaperPositions6490)
                    com.lifecyclebot.engine.truth.CanonicalMintOccupancyRegistry6464.reconcileActiveFromCanonical6489(repairedPaperPositions6490)
                    // V5.0.7517 ‚Äî run the existing canonical lifecycle
                    // projection authority after restored inventory is final.
                    try {
                        val lifecycle7517 = com.lifecyclebot.engine.truth.CanonicalLifecycleAuthority6470.audit()
                        PipelineHealthCollector.labelInc("CANONICAL_LIFECYCLE_BOOTSTRAP_SYNC_7517")
                        ForensicLogger.lifecycle(
                            "CANONICAL_LIFECYCLE_BOOTSTRAP_SYNC_7517",
                            "canonicalOpen=${lifecycle7517.canonicalOpen} positionStateOpen=${lifecycle7517.registryOpen} occupancyOpen=${lifecycle7517.occupancyOpen} delta=${lifecycle7517.delta}",
                        )
                    } catch (_: Throwable) {}
                    try { com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.setPaperCash(com.lifecyclebot.engine.truth.PaperCapitalAuthority6577.cashSol(), "startup_duplicate_inventory_repair_6490") } catch (_: Throwable) {}
                    com.lifecyclebot.engine.truth.IndependentReconcilerScheduler6431.start {
                        // The independent 30-second cadence is the durable
                        // account healer. Keep it off the trading loop so a
                        // choked meme cycle cannot also freeze reconciliation.
                        com.lifecyclebot.engine.truth.CanonicalPaperTransaction6486
                            .reconcileJournalAuthority6663()
                        // V5.0.7388 ‚Äî a completed scheduler pass also opens the paper gate.
                        com.lifecyclebot.engine.truth.CanonicalPaperTransaction6486.firstReconcileAttempted7388 = true
                        com.lifecyclebot.engine.truth.ForensicReconciliation6635
                            .reconcile6635()
                    }
                    markCanonical7438("DONE")
                    canonicalBootstrapSucceeded6515 = true
                    try {
                        ForensicLogger.lifecycle("CANONICAL_BOOTSTRAP_READY_6515", "events=${durableEconomicEvents6486.size} positions=${repairedPaperPositions6490.size} duplicateMints=${inventoryRepair6490.duplicateMints} dupLots8820=${inventoryRepair6490.detail8820.replace(' ', '_')} durMs=${android.os.SystemClock.elapsedRealtime() - started6515} thread=${Thread.currentThread().name}")
                        PipelineHealthCollector.labelInc("CANONICAL_BOOTSTRAP_READY_6515")
                    } catch (_: Throwable) {}
                } catch (t: Throwable) {
                    canonicalBootstrapSucceeded6515 = false
                    try { CanonicalBootstrapTimeline7557.mark("CANONICAL_BOOTSTRAP_FAILED") } catch (_: Throwable) {}
                    android.util.Log.e("AATE_BOOTSTRAP", "CANONICAL_BOOTSTRAP_FAILED_6515 type=${t.javaClass.simpleName} phase=UNKNOWN", t)
                    ErrorLogger.crash("BotService", "CANONICAL_BOOTSTRAP_FAILED_6515: ${t.javaClass.simpleName}: ${t.message}", t)
                    try {
                        ForensicLogger.lifecycle("CANONICAL_BOOTSTRAP_FAILED_6515", "type=${t.javaClass.simpleName} msg=${t.message?.take(120)} durMs=${android.os.SystemClock.elapsedRealtime() - started6515}")
                        PipelineHealthCollector.labelInc("CANONICAL_BOOTSTRAP_FAILED_6515")
                    } catch (_: Throwable) {}
                } finally {
                    canonicalBootstrapReady6515 = true
                }
            }
            android.util.Log.i("AATE_BOOTSTRAP", "SERVICE_ONCREATE_PHASE_7438 phase=CANONICAL_JOB_SUBMITTED")
            // V5.9.666 ‚Äî install Choreographer-based ANR / long-frame
            // detector so the in-app Pipeline Health panel captures
            // every main-thread stutter with elapsed delta. onCreate
            // runs on the main thread, so this is the right anchor
            // point. Idempotent.
            try { PipelineHealthCollector.installAnrWatcherOnMainThread() } catch (_: Throwable) {}
            // V5.9.495z8 ‚Äî register canonical learning subscribers once at startup.
            // Idempotent: subsequent calls are no-ops. Wires FluidLearningAI
            // mirror + LayerReadinessRegistry samples to the canonical bus.
            // V5.0.6516 ‚Äî COMPLETE STARTUP FAMILY REPAIR. Everything below
            // can load persisted JSON/SharedPreferences/SQLite, rebuild learning,
            // or start a trader. Running any of it inline in Service.onCreate()
            // makes startup scale with device history and can trigger Android's
            // fatal service ANR. Keep only foreground establishment, ErrorLogger,
            // and the Choreographer hook on main; run the full dependency graph on IO.
            serviceBootstrapReady6516 = false
            serviceBootstrapSucceeded6516 = false
            serviceBootstrapJob6516 = scope.launch(kotlinx.coroutines.CoroutineName("service-bootstrap-6516")) {
                android.util.Log.i("AATE_BOOTSTRAP", "SERVICE_ONCREATE_PHASE_7438 phase=SERVICE_JOB_ENTERED")
                val serviceStarted6516 = android.os.SystemClock.elapsedRealtime()
                val bootstrapPhase6516: (String) -> Unit = { phase ->
                    try {
                        ForensicLogger.lifecycle(
                            "SERVICE_BOOTSTRAP_PHASE_6516",
                            "phase=$phase durMs=${android.os.SystemClock.elapsedRealtime() - serviceStarted6516}",
                        )
                    } catch (_: Throwable) {}
                    // V5.0.7031 ‚Äî the same fact, on a channel the splash can
                    // read. Six named stages have been emitted here since 6516
                    // and only ever to the forensic log, which is not open
                    // during launch and which the splash cannot reach.
                    try { BootstrapProgress7031.note(phase) } catch (_: Throwable) {}
                    try { CanonicalBootstrapTimeline7557.mark(phase) } catch (_: Throwable) {}
                }

                // V5.0.7447 ‚Äî one optional trader must never wedge the whole
                // service bootstrap. 7438 reached MODEL_AND_LAYER_STATE_READY
                // then sat there for the entire smoke window, so every producer
                // below reported started=0 even though their start code existed.
                // Bound each synchronous init/start unit independently and name
                // the exact offender in bootstrap telemetry.
                val traderStep7447: suspend (String, Long, () -> Unit) -> Boolean = { name, timeoutMs, block ->
                    val key = name.uppercase().replace(Regex("[^A-Z0-9_]+"), "_")
                    bootstrapPhase6516("TRADER_${key}_STARTING")
                    try {
                        withTimeout(timeoutMs) {
                            runInterruptible(kotlinx.coroutines.Dispatchers.IO) { block() }
                        }
                        bootstrapPhase6516("TRADER_${key}_READY")
                        try { PipelineHealthCollector.labelInc("TRADER_BOOTSTRAP_READY_7447_$key") } catch (_: Throwable) {}
                        true
                    } catch (t: kotlinx.coroutines.TimeoutCancellationException) {
                        bootstrapPhase6516("TRADER_${key}_TIMEOUT")
                        try {
                            PipelineHealthCollector.labelInc("TRADER_BOOTSTRAP_TIMEOUT_7447_$key")
                            ForensicLogger.lifecycle(
                                "TRADER_BOOTSTRAP_TIMEOUT_7447",
                                "trader=$key timeoutMs=$timeoutMs action=continue_other_traders",
                            )
                        } catch (_: Throwable) {}
                        false
                    } catch (c: kotlinx.coroutines.CancellationException) {
                        throw c
                    } catch (t: Throwable) {
                        bootstrapPhase6516("TRADER_${key}_FAILED")
                        try {
                            PipelineHealthCollector.labelInc("TRADER_BOOTSTRAP_FAILED_7447_$key")
                            ForensicLogger.lifecycle(
                                "TRADER_BOOTSTRAP_FAILED_7447",
                                "trader=$key type=${t.javaClass.simpleName} msg=${t.message?.take(100)} action=continue_other_traders",
                            )
                        } catch (_: Throwable) {}
                        false
                    }
                }
                try {
                    canonicalBootstrapJob6515?.join()
                    check(canonicalBootstrapReady6515 && canonicalBootstrapSucceeded6515) {
                        "canonical bootstrap unavailable"
                    }
                    bootstrapPhase6516("CANONICAL_READY")
                    FeeRetryQueue.init(applicationContext)
                    FeeAccumulator.init(applicationContext)
                    ScannerHardRejectStore.init(applicationContext)
                    CanonicalSubscribers.registerAll()
            // V5.9.1382 ‚Äî ExternalAlphaFeeds: ADDITIVE smart-money + token-safety
            // feeders into CrossTalkFusionEngine. Signal-only, fail-open, off the
            // trade-critical path (own IO coroutine, 90s cadence). Never vetoes,
            // never touches scanner intake. Idempotent start.
            try { com.lifecyclebot.v4.meta.ExternalAlphaFeeds.start(scope) } catch (_: Throwable) {}

            // V5.9.948 ‚Äî TokenMetaCache warm boot. Hydrates persisted token
            // metadata (symbol/pair/logo/pool/dex/last-snapshot) from disk
            // so the bot doesn't re-pay CU + latency to rediscover tokens
            // it's seen before. Best-effort: failure here never blocks
            // anything downstream. Runs off the main thread because cold
            // SQLite open can touch disk; main-thread anchor is the
            // foreground-service requirement, not this cache.
            try {
                val cacheCtx = applicationContext
                Thread {
                    try {
                        val cache = com.lifecyclebot.engine.TokenMetaCache.get(cacheCtx)
                        val n = cache.warmStart()
                        ErrorLogger.info("BotService", "TokenMetaCache warmStart hydrated=$n rows")
                        // V5.0.7069 ‚Äî hand the durable store to the metrics
                        // identity. The authority already works without it
                        // (session-local supply map), so this is the upgrade
                        // from "correct this run" to "correct across restarts",
                        // never a precondition for it running at all.
                        try {
                            com.lifecyclebot.engine.truth.TokenMetricsAuthority7069.installCache7069(cache)
                        } catch (_: Throwable) {}
                        // V5.0.7075 ‚Äî the supply the metrics identity checks
                        // against must come from CHAIN STATE, not from
                        // mcap/price. Without an RPC endpoint the authority
                        // reports nothing known rather than guessing, so this
                        // install is what turns verification on at all.
                        try {
                            // V5.0.7078 ‚Äî ConfigStore lives in com.lifecyclebot.data,
                            // not .engine. The wrong package compiled to
                            // `Unresolved reference: ConfigStore` and broke every
                            // build from 7075 to 7077 inclusive. The enclosing
                            // try/catch could not save it: an unresolved symbol is
                            // a COMPILE failure, and a runtime guard around it
                            // reads as safety while providing none.
                            val cfg7075 = com.lifecyclebot.data.ConfigStore.load(cacheCtx)
                            // V5.0.7280 ‚Äî the ladder's head, not the raw saved field.
                            // Settings saves a blank RPC as the public node, so this
                            // read handed the supply reader and the mark fan-out
                            // api.mainnet-beta.solana.com as rung 0 while the paid
                            // Helius endpoint sat second: 5.0.7279 shows the curve
                            // read circuit-blocked on `solana_rpc` 880 times and
                            // falling to rung 1 (Helius) 677 times per 1,929 passes.
                            val rpc7075 = try {
                                com.lifecyclebot.engine.RuntimeProviderAuthority6685.preferredRpc(explicit = applicationContext)
                            } catch (_: Throwable) { "" }.ifBlank {
                                cfg7075.rpcUrl.trim().ifBlank {
                                    if (cfg7075.heliusApiKey.isNotBlank()) {
                                        "https://mainnet.helius-rpc.com/?api-key=${cfg7075.heliusApiKey}"
                                    } else "https://api.mainnet-beta.solana.com"
                                }
                            }
                            com.lifecyclebot.engine.truth.OnChainSupplyAuthority7075.installRpc7075(rpc7075)
                            // V5.0.7088 ‚Äî the same endpoint drives Helius DAS
                            // getAssetBatch in the parallel mark fan-out. The
                            // operator asked for Helius to be used again, and it
                            // is the healthiest provider on the device
                            // (sr=100% while dexscreener sat at 0%).
                            com.lifecyclebot.network.ParallelMarkFanout7088.installRpc7088(rpc7075)
                        } catch (_: Throwable) {}
                        // Schedule periodic flush + prune.
                        Thread {
                            while (true) {
                                try { Thread.sleep(60_000L) } catch (_: InterruptedException) { return@Thread }
                                try { cache.flushNow() } catch (_: Throwable) {}
                                // V5.9.1470 (spec item 10) ‚Äî evict cold low-hit rows once
                                // the live set grows past 2500 so the cache stays warm and
                                // relevant. Protected 500-token scanner pool is a separate
                                // store and is never touched.
                                try { cache.evictColdSoft(2500) } catch (_: Throwable) {}
                                // V5.0.7979 ‚Äî the archive stays on the device; memory keeps the working set.
                                try { cache.evictToMemoryCap7979() } catch (_: Throwable) {}
                            }
                        }.apply { name = "TokenMetaCache-flush"; isDaemon = true }.start()
                    } catch (t: Throwable) {
                        ErrorLogger.warn("BotService", "TokenMetaCache warmStart failed: ${t.message}")
                    }
                }.apply { name = "TokenMetaCache-warm"; isDaemon = true }.start()
            } catch (_: Throwable) { /* fail-open */ }


            // V5.9.855 ‚Äî passive API key validator. Flags known dead defaults
            // (Emergent Gemini placeholder + Helius "hive-pattern-learn") so
            // consumers gate off cleanly instead of burning a 401 RTT every
            // call. Consumers should call KeyValidator.recordResult(...)
            // after their HTTP and KeyValidator.isLive("...") before next call.
            try {
                val cfg = ConfigStore.load(applicationContext)
                KeyValidator.preflightConfig(
                    geminiKey  = cfg.geminiApiKey,
                    heliusKey  = cfg.heliusApiKey,
                    groqKey    = cfg.groqApiKey,
                    birdeyeKey = cfg.birdeyeApiKey,
                    walletAddress = cfg.walletAddress,
                    jupiterKey = cfg.jupiterApiKey,
                )
            } catch (_: Throwable) { /* preflight is best-effort */ }
            // V5.9.455 ‚Äî ANR FIX.
            // Previously LlmLabEngine.start() ran synchronously on the main
            // thread during onCreate and opened SQLite + seeded strategies,
            // which contributed to the ~2-minute freeze users reported on
            // "Start Live". It's fully optional to the critical boot path
            // (the tick consumer is null-safe via ctxRef) so defer it.
            scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                try { com.lifecyclebot.engine.lab.LlmLabEngine.start(applicationContext) } catch (_: Throwable) {}
            }
            ErrorLogger.info("BotService", "onCreate starting")


            strategy        = LifecycleStrategy(
                cfg   = { ConfigStore.load(applicationContext) },
                brain = { botBrain },
            )
            sentimentEngine = SentimentEngine { ConfigStore.load(applicationContext) }
            safetyChecker   = TokenSafetyChecker { ConfigStore.load(applicationContext) }
            walletManager   = WalletManager.getInstance(applicationContext)  // Use singleton
            soundManager    = SoundManager(applicationContext)
            currencyManager = CurrencyManager(applicationContext)
            notifHistory    = NotificationHistory(applicationContext)
            tradeJournal    = TradeJournal(applicationContext)
            autoMode        = AutoModeEngine(
                cfg         = { ConfigStore.load(applicationContext) },
                status      = status,
                onModeChange = { from, to, reason ->
                addLog("‚ö° MODE: ${from.label} ‚Üí ${to.label}  ($reason)")
                sendTradeNotif("Mode Switch", "${to.label}: $reason",
                    NotificationHistory.NotifEntry.NotifType.INFO)
                soundManager.setEnabled(ConfigStore.load(applicationContext).soundEnabled)
            }
        )
        copyTradeEngine = CopyTradeEngine(
            ctx          = applicationContext,
            onCopySignal = copySignal@{ mint, wallet, sol, observedAtMs ->
                val c = ConfigStore.load(applicationContext)
                if (!isRuntimeActive()) {
                    PipelineHealthCollector.labelInc("COPY_TRADE_SUPPRESSED_RUNTIME_STOPPED_7690")
                    return@copySignal SmartMoneyBridgeHealth7422.Disposition.RUNTIME_STOPPED
                }
                val ts = status.tokens[mint]
                var copyDisposition9311 = SmartMoneyBridgeHealth7422.Disposition.SOURCE_DISABLED
                // V5.0.7277 ‚Äî a copy signal for a mint the watchlist has never
                // seen used to be dropped here (ts == null). It now enters the
                // INSIDER_SHARK route (V3 + FDG + sizing) and the fast lane.
                // V5.0.7291 ‚Äî copy signals always run in paper (paper learns
                // everything; 33 were dropped on 5.0.7289 behind a toggle that
                // defaulted off) and run live once SignalSourceProof7291 has
                // graded them PROVEN on settled closes. The toggle remains a
                // manual live override. Every routed signal is stamped so its
                // close is graded. The direct autoMode copy below is unchanged.
                val copyProven7291 = copyLiveProven7962()
                if (c.copyTradingEnabled || c.paperMode || copyProven7291 || copyRouteLive7962()) {
                    try {
                        com.lifecyclebot.engine.truth.SignalSourceProof7291.stamp(
                            com.lifecyclebot.engine.truth.NamedTraders9020.sourceFor9020(wallet), mint)   // V5.0.9020 ‚Äî the named list is graded on its own record
                    } catch (_: Throwable) {}
                    try {
                        val label7277 = try { copyTradeEngine.getWallets().firstOrNull { it.address == wallet }?.label } catch (_: Throwable) { null } ?: wallet.take(8)
                        com.lifecyclebot.engine.InsiderCopyEngine.copyBuyFromSmartMoney7277(
                            mint = mint, symbol = ts?.symbol?.ifBlank { null } ?: mint.take(6),
                            walletLabel = label7277, confidence = 80,
                        )
                        requestCopyIntake9311(mint, wallet, observedAtMs, c)
                        copyDisposition9311 = SmartMoneyBridgeHealth7422.Disposition.CANDIDATE_CREATED
                    } catch (_: Throwable) {
                        copyDisposition9311 = SmartMoneyBridgeHealth7422.Disposition.ROUTE_UNAVAILABLE
                    }
                } else {
                    try { PipelineHealthCollector.labelInc("SMART_MONEY_COPY_SIGNAL_DISABLED_IN_SETTINGS_7277") } catch (_: Throwable) {}
                }
                // V5.0.7690 ‚Äî operator: "it even fires when the bot is stopped."
                // CopyTradeEngine is wired once in onCreate() and its onCopySignal
                // listener runs for the life of the foreground service ‚Äî it was
                // never gated on BotRuntimeController at all, only on the
                // copyTradingEnabled SETTING. Pressing Stop halts the scan/trade
                // loop but left this listener free to keep firing real buys and
                // real Flash perps opens. isRuntimeActive() is the same proof the
                // rest of the codebase uses to distinguish "service process alive"
                // from "the user actually pressed Start" (see its own doc comment).
                if (ts != null && c.copyTradingEnabled && isRuntimeActive()) {
                    autoMode.triggerCopy(mint, wallet)
                    addLog("üìã COPY BUY triggered: ${mint.take(8)}‚Ä¶ from ${wallet.take(8)}‚Ä¶", mint)
                    // V5.9: also fire copy-perps trade on SOL via MarketsLiveExecutor
                    // V5.0.7320 ‚Äî copy trading is now on by default, and this
                    // side-trade is a 2x SOL long on EVERY copy signal (47 in ten
                    // minutes on a 0.38 SOL wallet). It trades live once the COPY
                    // source is proven on settled closes; the copied token itself
                    // routes through V3/FDG/sizing above either way.
                    if (!c.paperMode && c.heliusApiKey.isNotBlank() && copyProven7291) {
                        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                            try {
                                val copySizeSol = (c.smallBuySol * 0.5).coerceIn(0.01, 0.5)
                                val copyBalance = com.lifecyclebot.perps.PerpsTraderAI.getBalance(false)
                                if (copyBalance.isFinite() && copyBalance > 0.0) {
                                    val result = com.lifecyclebot.perps.PerpsExecutionEngine.manualOpen(
                                        market = com.lifecyclebot.perps.PerpsMarket.SOL,
                                        direction = com.lifecyclebot.perps.PerpsDirection.LONG,
                                        leverage = 2.0,
                                        sizePct = copySizeSol / copyBalance * 100.0,
                                        sourceName = "COPY_PERPS",
                                    )
                                    addLog("üìã COPY PERPS: ${if (result != null) "‚úÖ LONG SOL ${result.sizeSol}‚óé" else "‚ùå Not confirmed"}", mint)
                                }
                            } catch (e: Exception) {
                                ErrorLogger.warn("BotService", "Copy perps error: ${e.message}")
                            }
                        }
                    }
                } else if (ts != null && c.copyTradingEnabled && !isRuntimeActive()) {
                    try { PipelineHealthCollector.labelInc("COPY_TRADE_SUPPRESSED_RUNTIME_STOPPED_7690") } catch (_: Throwable) {}
                }
                copyDisposition9311
            },
            onLog = { msg -> addLog(msg) }
        )
        // V5.9.455 ‚Äî loadWallets() does SharedPreferences + JSON parsing.
        // Cheap in isolation but historically contributed to the onCreate
        // main-thread cost on users with many tracked copy wallets. The
        // engine returns null-safely when queried before this completes.
        scope.launch {
            try { copyTradeEngine.loadWallets() } catch (_: Exception) {}
        }
        securityGuard   = SecurityGuard(
            ctx       = applicationContext,
            cfg       = { ConfigStore.load(applicationContext) },
            onLog     = { msg -> addLog("üîí SECURITY: $msg") },
            onAlert   = { title, body -> sendTradeNotif(title, body, NotificationHistory.NotifEntry.NotifType.INFO) },
        )
        executor = Executor(
            cfg       = { ConfigStore.load(applicationContext) },
            onLog     = ::addLog,
            onNotify  = { title, body, type -> sendTradeNotif(title, body, type) },
            onToast   = { msg -> showToast(msg) },
            security  = securityGuard,
            sounds    = soundManager,
        )
        
        wireEmergencyHandoff8087()  // V5.0.8087

        // Initialize FluidLearning for paper mode simulation
        val cfg = ConfigStore.load(applicationContext)
        FluidLearning.init(applicationContext, cfg.paperSimulatedBalance)
        
        // Initialize TradeHistoryStore for persistent trade stats
        TradeHistoryStore.init(applicationContext)

        // V5.9.438 ‚Äî durable outcome-learning trackers across restarts.
        try { LearningPersistence.init(applicationContext) } catch (_: Exception) {}
        // V5.0.7287 ‚Äî the oracle's edge proof persists; restore it and
        // subscribe before the durable finality replay below publishes.
        try { com.lifecyclebot.engine.truth.OracleEdgeProof7263.attach7287(applicationContext) } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.truth.LaneShadowProof7307.attach7307(applicationContext) } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.truth.SignalSourceProof7291.attach(applicationContext) } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.attach(applicationContext) } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.market.LaneHunter7297.attach(applicationContext) } catch (_: Throwable) {}
        // V5.0.7559 ‚Äî START BUTTON LIVENESS. Durable finalized-outcome replay is
        // historical learning repair, not a prerequisite for creating the runtime.
        // Running initAndReplay() inline here made the UI Start command wait behind
        // thousands of old finalized rows / failed-bus republishes. Canonical
        // position/lot reconstruction has already completed above; attach the
        // consumers now, then replay historical finality on its own IO child.
        // New closes continue to publish through the live canonical bus while this
        // idempotent replay catches history up in the background.
        scope.launch(
            kotlinx.coroutines.Dispatchers.IO +
                kotlinx.coroutines.CoroutineName("post-boot-finality-replay-7559")
        ) {
            try {
                val replayedFinality6486 =
                    com.lifecyclebot.engine.truth.CanonicalFinalityPersistence6486
                        .initAndReplay(applicationContext)
                if (replayedFinality6486 > 0) {
                    PipelineHealthCollector.labelInc("DURABLE_FINALITY_REPLAYED_6486")
                }
                try {
                    ForensicLogger.lifecycle(
                        "DURABLE_FINALITY_REPLAY_BACKGROUND_DONE_7559",
                        "replayed=$replayedFinality6486 action=historical_learning_only",
                    )
                } catch (_: Throwable) {}
            } catch (t: Throwable) {
                try {
                    ForensicLogger.lifecycle(
                        "DURABLE_FINALITY_REPLAY_FAILED_6486",
                        t.message.orEmpty().take(120),
                    )
                    PipelineHealthCollector.labelInc("DURABLE_FINALITY_REPLAY_BACKGROUND_FAILED_7559")
                } catch (_: Throwable) {}
            }
        }

        // V5.0.6382 ‚Äî COLD-BOOT TACTIC RE-DERIVE. Purges phantom Œº drift from
        // pre-V5.0.6373d expectancy math (Œº=+159% at 15% WR was blocking
        // rotation of broken tactics). Runs once per boot; fail-soft.
        //
        // V5.0.6386 ‚Äî HISTORICAL QUARANTINE (Section 10 of directive).
        // Reads the raw journal, tags every live row matching any of the 12
        // corruption criteria, and emits HISTORICAL_QUARANTINE_6386_* counters.
        // Downstream truth-model consumers must ignore quarantined rows.
        //
        // V5.0.6387 ‚Äî FALSE-PROFIT HISTORICAL QUARANTINE + LEGACY_PRE_CANONICAL
        // tagging. Tags every existing row LEGACY_PRE_CANONICAL_6387 and flags
        // rows whose profit exit reasons contradict realised PnL.
        //
        // V5.0.7387 ‚Äî all three are whole-journal passes over HISTORY that no
        // trading decision waits for, and they sat inside the bootstrap every
        // Start waits on (up to ~5 min to first trade, worse on a mode switch).
        // They now run in the background, in the same order, once per boot.
        scope.launch(kotlinx.coroutines.Dispatchers.IO + kotlinx.coroutines.CoroutineName("post-boot-journal-audits-7387")) {
            try { com.lifecyclebot.engine.learning.TacticSwitcher.rederiveFromRawJournal6382() } catch (_: Throwable) {}
            try { com.lifecyclebot.engine.truth.HistoricalQuarantine6386.runOnce() } catch (_: Throwable) {}
            try { com.lifecyclebot.engine.truth.FalseProfitHistoricalQuarantine6387.runOnce() } catch (_: Throwable) {}
            try { PipelineHealthCollector.labelInc("POST_BOOT_JOURNAL_AUDITS_DONE_7387") } catch (_: Throwable) {}
        }
        // V5.0.4307 ‚Äî report-only runtime proof for smart/dormant-system registry
        // and closeout sentinels. No scanner, FDG, sizing, routing, wallet, or
        // execution authority; this only makes theatre-vs-runtime visible.
        try { SmartSystemRuntimeRegistry.emitStartupProof() } catch (_: Throwable) {}
        bootstrapPhase6516("CORE_STORES_READY")


        // V5.9.69: Initialize PatternClassifier ‚Äî online logistic-regression
        // pattern brain that learns from every closed trade.
        try { PatternClassifier.init(applicationContext) } catch (_: Exception) {}

        // V5.9.75: Initialize VoiceManager (mute-by-default).
        try { VoiceManager.init(applicationContext) } catch (_: Exception) {}
        
        // V5.9.455 ‚Äî ANR FIX.
        // BehaviorAI.loadFromHistory() scans every historical trade from
        // SQLite + rebuilds the rolling behaviour vector. On a 4000+ trade
        // history this can take multiple seconds and used to run on the
        // main thread during onCreate. Move it off-main; the tick loop is
        // tolerant of a not-yet-loaded BehaviorAI (its query paths all
        // return neutral defaults until loaded).
        scope.launch {
            try {
                com.lifecyclebot.v3.scoring.BehaviorAI.init(applicationContext)
                com.lifecyclebot.v3.scoring.BehaviorAI.loadFromHistory()
                ErrorLogger.info("BotService", "BehaviorAI initialized and loaded from trade history (off-main)")
            } catch (e: Exception) {
                ErrorLogger.debug("BotService", "BehaviorAI init/load error: ${e.message}")
            }
        }
        
        // V5.0.7253 ‚Äî configure the provider chain independently of Gemini.
        // Previously every saved Groq/OpenRouter/Cerebras/Mistral key was
        // ignored whenever the Gemini field was blank because this entire
        // block was nested under `geminiApiKey.isNotBlank()`.
        GeminiCopilot.init(cfg.geminiApiKey)
        if (cfg.geminiApiKey.isNotBlank()) {
            ErrorLogger.info("BotService", "GeminiCopilot initialized with saved Gemini key")
            // V5.9.361 ‚Äî mirror the universal LLM key into VoiceManager's TTS
            // slot so the existing per-persona OpenAI voices (Cleetus ‚Üí onyx
            // + Florida-redneck instructions etc.) actually take effect.
            // Without this mirror the bot was silently falling back to
            // Android TTS (one default female voice for everyone).
            try { VoiceManager.ensureRemoteKeyMirroredFromGemini(applicationContext, cfg.geminiApiKey) } catch (_: Exception) {}

        }
        // V5.9.915 ‚Äî wire LLM fallback chain (groq ‚Üí openrouter ‚Üí cerebras).
            // Previously GeminiCopilot's openRouterApiKey / cerebrasApiKey
            // slots were ALWAYS blank because nothing called
            // configureFallbackApis() at boot. The fallback chain in
            // pickProviderOrder() then silently skipped both providers,
            // leaving Gemini as the sole LLM path and producing 429
            // backoff cascades whenever the Emergent proxy throttled.
            // With hardcoded keys in BotConfig we now have all four
            // providers live by default.
        try {
                GeminiCopilot.configureFallbackApis(
                    openRouterApiKey = cfg.openRouterApiKey,
                    groqApiKey       = cfg.groqApiKey,
                    cerebrasApiKey   = cfg.cerebrasApiKey,
                    mistralApiKey    = cfg.mistralApiKey,
                )
                ErrorLogger.info(
                    "BotService",
                    "üîë LLM fallback chain wired: groq=${cfg.groqApiKey.isNotBlank()} " +
                    "openrouter=${cfg.openRouterApiKey.isNotBlank()} " +
                    "cerebras=${cfg.cerebrasApiKey.isNotBlank()}"
                )
        } catch (e: Exception) {
            ErrorLogger.warn("BotService", "configureFallbackApis failed: ${e.message}")
        }

        // V5.9.129: Start the Sentience loop ‚Äî LLM ‚Üî Personality ‚Üî Symbolic feedback.
        // Runs every 6 min, reflects on live state, mutates traits + symbolic
        // composites, injects autonomous thoughts into the stream. Guarded by
        // tight clamps (¬±0.06 traits, ¬±0.08 symbolic per cycle).
        try {
            SentienceOrchestrator.start(applicationContext)
            // V5.0.6073 ‚Äî SSI PILOT: the LLM council flies the plane between
            // control-tower checkpoints. Fuses sentience symbolic state, lane
            // truth, meta-cognition and lab summary into a bounded directive
            // (size bias, lane focus/avoid, exit patience) every 5 minutes.
            try { SsiPilotCouncil.start() } catch (_: Throwable) {}
            ErrorLogger.info("BotService", "üåå SentienceOrchestrator started")
        } catch (e: Exception) {
            ErrorLogger.debug("BotService", "SentienceOrchestrator start error: ${e.message}")
        }
        
        // V5.6: Initialize On-Device ML Engine for trade predictions
        try {
            com.lifecyclebot.ml.OnDeviceMLEngine.initialize(applicationContext)
            // V5.9.1255 ‚Äî wire symbolic rule-trust persistence (self-revising rules
            // must survive restarts or they never mature).
            com.lifecyclebot.engine.SymbolicExitReasoner.attachContext(applicationContext)
            try { com.lifecyclebot.engine.AutonomousMetaPolicy.attachContext(applicationContext) } catch (_: Throwable) {}  // V5.9.1260
            try { com.lifecyclebot.engine.ForwardOutcomeModel.attachContext(applicationContext) } catch (_: Throwable) {}  // V5.9.1261
            try { com.lifecyclebot.engine.SignalQualityTracker.attachContext(applicationContext) } catch (_: Throwable) {}  // V5.9.1271
            try { com.lifecyclebot.engine.UnifiedPolicyHead.attachContext(applicationContext) } catch (_: Throwable) {}  // V5.9.1262
            try { com.lifecyclebot.engine.UnifiedExitPolicyHead.attachContext(applicationContext) } catch (_: Throwable) {}  // V5.0.4095
            try { com.lifecyclebot.engine.LayerBrain.attachContext(applicationContext) } catch (_: Throwable) {}  // V5.0.4111 ‚Äî per-layer learning
            try { com.lifecyclebot.engine.StrategyHypothesisEngine.attachContext(applicationContext) } catch (_: Throwable) {}  // V5.9.1263
            ErrorLogger.info("BotService", "üß† ML Engine initialized | ${com.lifecyclebot.ml.OnDeviceMLEngine.getStatus()}")
        } catch (e: Exception) {
            ErrorLogger.debug("BotService", "ML Engine init error: ${e.message}")
        }
        
        // V5.6.9: Initialize Position Persistence for crash recovery
        try {
            PositionPersistence.init(applicationContext)
            val persistedCount = PositionPersistence.getPersistedCount()
            if (persistedCount > 0) {
                ErrorLogger.info("BotService", "üíæ Position Persistence initialized | $persistedCount positions saved")
            } else {
                ErrorLogger.info("BotService", "üíæ Position Persistence initialized | No saved positions")
            }
        } catch (e: Exception) {
            ErrorLogger.error("BotService", "Position Persistence init error: ${e.message}", e)
        }

        // V5.0.6323 ‚Äî Rehydrate the CanonicalBuyFillRegistry from disk so
        // a process restart preserves the immutable on-chain entry basis
        // for every open position. Without this, downstream code
        // (position card, sell journal override, partial-sell toast)
        // would fall back to pos.entryPrice which can drift after lane
        // reclassification, producing the "weird shit with prices"
        // divergence the operator flagged on Pilly.
        try {
            com.lifecyclebot.engine.CanonicalBuyFillRegistry.init(applicationContext)
            val canonCount = com.lifecyclebot.engine.CanonicalBuyFillRegistry.activeCount()
            ErrorLogger.info("BotService", "üîí CanonicalBuyFillRegistry initialized | $canonCount fills restored")
        } catch (e: Exception) {
            ErrorLogger.warn("BotService", "CanonicalBuyFillRegistry init error: ${e.message}")
        }

        // V5.0.6344 ‚Äî immutable FillLotLedger init/rehydrate. Restores the
        // append-only lot ledger keyed by (wallet, mint, buyTxSig) so cost
        // basis survives process restart. Feeds [RealizedPnlConduit6344].
        try {
            com.lifecyclebot.engine.FillLotLedger6344.init(applicationContext)
            val lotCount = com.lifecyclebot.engine.FillLotLedger6344.activeCount()
            ErrorLogger.info("BotService", "üîí FillLotLedger6344 initialized | $lotCount lots restored")
        } catch (e: Exception) {
            ErrorLogger.warn("BotService", "FillLotLedger6344 init error: ${e.message}")
        }

        // V5.0.6328 ‚Äî LiveEntrySafetyHold.init rehydrates the persisted
        // governor window cutoff so canonical trade history from prior
        // sessions still feeds the governor sample. Without this, every
        // restart threw away the WADDLE-era cutoff and re-quarantined
        // every earlier canonical row.
        try {
            com.lifecyclebot.engine.LiveEntrySafetyHold.init(applicationContext)
        } catch (e: Exception) {
            ErrorLogger.warn("BotService", "LiveEntrySafetyHold init error: ${e.message}")
        }

        // V5.0.6238 ‚Äî Live Win DNA Store: transferable knowledge base of winning
        // fingerprints (setup, chart pattern, source/lane/phase route, hold time,
        // exit reason) that every AGI/LLM/SSI/meta-cog/sentience brain can read
        // as a shared bias signal. Feeds compound-growth mentality.
        try {
            com.lifecyclebot.engine.LiveWinDNAStore.init(applicationContext)
        } catch (e: Exception) {
            ErrorLogger.warn("BotService", "LiveWinDNAStore init error: ${e.message}")
        }

        // V5.0.6302 ‚Äî HISTORICAL CORPUS SEED (asset) + DAILY REFRESH.
        // Operator directive: on cold-start, upsert the packaged
        // `assets/historical_corpus.jsonl.gz` into LiveWinDNAStore so fresh
        // installs and post-reinstall wipes still have real Solana shape
        // samples. Idempotent: rows are keyed by synthetic ts derived from
        // row index, so re-seeding every boot upserts the same keys instead
        // of duplicating. Then DailyCorpusRefresher pulls fresh DexScreener
        // data on-device once/24h so the corpus evolves without depending
        // on CI runs.
        try {
            com.lifecyclebot.engine.HistoricalCorpusSeeder.seedFromAssetsAsync(applicationContext)
        } catch (e: Exception) {
            ErrorLogger.warn("BotService", "HistoricalCorpusSeeder start error: ${e.message}")
        }
        try {
            startCorpusAndChartLibrary7950()
        } catch (e: Exception) {
            ErrorLogger.warn("BotService", "DailyCorpusRefresher start error: ${e.message}")
        }

        // V5.0.6246 ‚Äî DeadTokenQuarantine: load the persistent set of mints
        // the bot has permanently given up on (unroutable / unsellable).
        // Operator directive: "just quarantine them permanently if the bot
        // cant sell them." Loading here means the ghosts stay skipped
        // across restarts instead of every boot re-attempting to price them.
        try {
            com.lifecyclebot.engine.DeadTokenQuarantine.init(applicationContext)
        } catch (e: Exception) {
            ErrorLogger.warn("BotService", "DeadTokenQuarantine init error: ${e.message}")
        }

        // V5.0.6247 ‚Äî LiveLaneGovernor: load persistent per-lane pause state
        // so a hard-paused bleeder lane stays paused across restarts until
        // its window expires or shadow-paper proves recovery.
        try {
            com.lifecyclebot.engine.LiveLaneGovernor.init(applicationContext)
        } catch (e: Exception) {
            ErrorLogger.warn("BotService", "LiveLaneGovernor init error: ${e.message}")
        }

        // V5.9.256: Initialize wallet token memory ‚Äî persistent journal of all buys
        // Survives restarts/updates; used by StartupReconciler to recover positions
        // that the scanner hasn't re-discovered yet.
        try {
            WalletTokenMemory.init(applicationContext)
            val openMemory = WalletTokenMemory.getOpenEntries()
            if (openMemory.isNotEmpty()) {
                ErrorLogger.info("BotService", "üíæ WalletTokenMemory: ${openMemory.size} open position(s) in journal: ${openMemory.joinToString(", ") { it.symbol }}")
            } else {
                ErrorLogger.info("BotService", "üíæ WalletTokenMemory: no open positions in journal")
            }
        } catch (e: Exception) {
            ErrorLogger.error("BotService", "WalletTokenMemory init error: ${e.message}", e)
        }

        // V5.9.262: Initialize live-trade end-to-end log store
        try { LiveTradeLogStore.init(applicationContext) } catch (_: Exception) {}

        // V5.9.495z10: Initialize HostWalletTokenTracker ‚Äî canonical lifecycle
        // ledger keyed by mint. Independent of scanner watchlist; survives
        // restarts so the bot can never lose track of wallet-held tokens
        // (STRIKE / WCOR drift fix).
        try { HostWalletTokenTracker.init(applicationContext) } catch (_: Exception) {}

        // V5.9.495z24 ‚Äî Initialize DynamicAltTokenRegistry with disk persistence
        // and start the background discovery loop. Operator: "the registry is
        // meant to be constantly finding new token mints and storing them in
        // persistent memory ‚Äî should have 500+ already". Now hydrates from
        // disk on startup, runs DexScreener+CoinGecko+Jupiter discovery every
        // 5 min in the background, and persists after each cycle.
        try {
            com.lifecyclebot.perps.DynamicAltTokenRegistry.init(applicationContext)
            com.lifecyclebot.perps.DynamicAltTokenRegistry.startBackgroundDiscovery()
            addLog("ü™ô Token registry: ${com.lifecyclebot.perps.DynamicAltTokenRegistry.getStats()}")
        } catch (e: Exception) {
            ErrorLogger.error("BotService", "DynamicAltTokenRegistry init error: ${e.message}", e)
        }

        // V5.9.495z25 ‚Äî Initialize MemeMintRegistry. Persistent meme-mint
        // memory (parallel to DynamicAltTokenRegistry but for the meme
        // scanner). Survives restarts so the bot retains its discovery
        // history across sessions and decisions stay consistent across
        // trades on the same mint.
        try {
            com.lifecyclebot.engine.MemeMintRegistry.init(applicationContext)
            addLog("ü™ô Meme mint registry: ${com.lifecyclebot.engine.MemeMintRegistry.stats()}")
        } catch (e: Exception) {
            ErrorLogger.error("BotService", "MemeMintRegistry init error: ${e.message}", e)
        }

        // V5.9.495z26 ‚Äî Initialize TreasuryWalletManager. Auto-generates a
        // fresh on-chain Solana keypair on first launch, persists the private
        // key to EncryptedSharedPreferences, and exposes the treasury pubkey
        // + balance for the wallet UI. Live-mode profit splits are physically
        // transferred trading‚Üítreasury (see TreasuryManager.contributeFromMemeSell).
        try {
            com.lifecyclebot.engine.TreasuryWalletManager.init(applicationContext)
            val pk = com.lifecyclebot.engine.TreasuryWalletManager.publicKey()
            if (pk.isNotBlank()) {
                addLog("üè¶ Treasury wallet: ${pk.take(8)}‚Ä¶${pk.takeLast(4)}")
            }
        } catch (e: Exception) {
            ErrorLogger.error("BotService", "TreasuryWalletManager init error: ${e.message}", e)
        }

        // V5.9.495z28 ‚Äî TokenLifecycleTracker (operator's 10-item end-to-end
        // overhaul, item 3). Authoritative ledger keyed by mint covering
        // BUY_PENDING ‚Üí CLEARED + RESIDUAL_HELD/RECONCILE_FAILED. Persisted
        // and restored across restarts so positions can never be lost.
        try {
            com.lifecyclebot.engine.TokenLifecycleTracker.init(applicationContext)
            addLog("üìí Lifecycle: ${com.lifecyclebot.engine.TokenLifecycleTracker.openCount()} open ¬∑ ${com.lifecyclebot.engine.TokenLifecycleTracker.stats()}")
        } catch (e: Exception) {
            ErrorLogger.error("BotService", "TokenLifecycleTracker init error: ${e.message}", e)
        }

        // V5.9.495z29 ‚Äî Configure LiveExecutionGate from the saved BotConfig
        // (operator spec item 8: throughput controls). The gate is a
        // single in-process semaphore + rate limiter every live BUY must
        // traverse; daily quota / concurrent ceiling / min spacing / pending
        // verification queues all live here. Reading the config once on
        // start is enough ‚Äî config changes from the settings UI re-call this.
        try {
            val c = ConfigStore.load(applicationContext)
            com.lifecyclebot.engine.LiveExecutionGate.configure(
                com.lifecyclebot.engine.LiveExecutionGate.Config(
                    highThroughputLiveMode             = c.highThroughputLiveMode,
                    maxLiveTradesPerDay                = c.maxLiveTradesPerDay,
                    maxConcurrentLivePositions         = c.maxConcurrentLivePositions,
                    minSecondsBetweenLiveBuys          = c.minSecondsBetweenLiveBuys,
                    maxPendingBuyVerifications         = c.maxPendingBuyVerifications,
                    maxPendingSellVerifications        = c.maxPendingSellVerifications,
                    hotPathTimeoutMs                   = c.hotPathTimeoutMs,
                    walletReconcileTimeoutMs           = c.walletReconcileTimeoutMs,
                    skipSlowBackgroundScansWhenLiveBusy = c.skipSlowBackgroundScansWhenLiveBusy,
                )
            )
        } catch (e: Exception) {
            ErrorLogger.error("BotService", "LiveExecutionGate configure error: ${e.message}", e)
        }
        bootstrapPhase6516("LEARNING_AND_EXECUTION_STORES_READY")
        
        // V5.6.28: Initialize CashGenerationAI for treasury persistence
        try {
            com.lifecyclebot.v3.scoring.CashGenerationAI.init(applicationContext)
        } catch (e: Exception) {
            ErrorLogger.error("BotService", "CashGenerationAI init error: ${e.message}", e)
        }
        
        // V5.6.28d: Initialize SmartSizer for streak persistence
        try {
            SmartSizer.init(applicationContext)
        } catch (e: Exception) {
            ErrorLogger.error("BotService", "SmartSizer init error: ${e.message}", e)
        }
        
        // V5.6.29c: Initialize layer AI persistence
        try {
            com.lifecyclebot.v3.scoring.MoonshotTraderAI.init(applicationContext)
            com.lifecyclebot.v3.scoring.ShitCoinTraderAI.init(applicationContext)
            com.lifecyclebot.v3.scoring.ShitCoinExpress.init(applicationContext)
            com.lifecyclebot.v3.scoring.BlueChipTraderAI.init(applicationContext)
            com.lifecyclebot.v3.scoring.QualityTraderAI.init(applicationContext)
            com.lifecyclebot.v3.scoring.ProjectSniperAI.init(applicationContext)
            // V5.0.4132 ‚Äî DISCIPLINE PASS modules (rolling-WR pause, lane timeout,
            // rug-mint blacklist, scanner-lane bridge brain).
            com.lifecyclebot.engine.LivePauseButton.init(applicationContext)
            com.lifecyclebot.engine.LaneTimeoutGate.init(applicationContext)
            com.lifecyclebot.engine.RugMintBlacklist.init(applicationContext)
            com.lifecyclebot.engine.ScannerLaneBridge.init(applicationContext)
            ErrorLogger.info("BotService", "All layer AI persistence initialized | pause=${com.lifecyclebot.engine.LivePauseButton.tag()} rugBL=${com.lifecyclebot.engine.RugMintBlacklist.size()}")
        } catch (e: Exception) {
            ErrorLogger.error("BotService", "Layer AI init error: ${e.message}", e)
        }
        
        // V5.7: Initialize PerpsTraderAI for leverage trading
        try {
            com.lifecyclebot.perps.PerpsTraderAI.init(applicationContext)
            ErrorLogger.info("BotService", "PerpsTraderAI initialized")
        } catch (e: Exception) {
            ErrorLogger.error("BotService", "PerpsTraderAI init error: ${e.message}", e)
        }
        
        // V5.7: Initialize PerpsLearningBridge for cross-layer perps intelligence
        try {
            com.lifecyclebot.perps.PerpsLearningBridge.init(applicationContext)
            // V5.9.368 ‚Äî clear polluted non-directional layer stats once
            // (BehaviorAI/MetaCognitionAI/FluidLearningAI/etc were being
            // graded against directional outcome ‚Äî produced nonsense
            // accuracy like BehaviorAI 1.3% on 2589 signals). One-shot.
            com.lifecyclebot.perps.PerpsLearningBridge.resetNonDirectionalCorrelationOnce()
            // V5.9.369 ‚Äî initialize + restore leverage preferences for all
            // Markets-layer traders from SharedPreferences. Bug fix: each
            // trader's preferLeverage was a fresh AtomicBoolean(false) on
            // every boot, so user's LEVERAGE choice was being thrown away.
            try {
                com.lifecyclebot.engine.LeveragePreference.init(applicationContext)
                com.lifecyclebot.engine.LeveragePreference.restoreAllTraders()
            } catch (_: Exception) {}
            ErrorLogger.info("BotService", "PerpsLearningBridge initialized - ${com.lifecyclebot.perps.PerpsLearningBridge.getConnectedLayerCount()} layers connected")

            // V5.9.382 ‚Äî one-time demotion wipe. The V5.9.374 uniformity
            // glitch poisoned layer accuracy stats (every MEME layer at
            // 20.2%), which triggered TradingCopilot's aggressive demotion
            // (half the brain silenced at 0.5√ó weight), collapsing meme
            // WR from 33% ‚Üí 4%. Clear the inherited weight map once so the
            // brain starts fresh under the new gentler 0.80/0.90 curve.
            try {
                val p = getSharedPreferences("aate_bot_prefs", android.content.Context.MODE_PRIVATE)
                if (!p.getBoolean("poisoning_recal_v5_9_382", false)) {
                    com.lifecyclebot.engine.TradingCopilot.clearDemotionWeights()
                    p.edit().putBoolean("poisoning_recal_v5_9_382", true).apply()
                    ErrorLogger.info("BotService", "üßπ V5.9.382: cleared inherited layer demotion weights (poisoning recal)")
                }
            } catch (_: Exception) {}

            // V5.9.375 ‚Äî run the offline backtest baseline once on boot so the
            // user sees exactly what the bot did per asset class, segmented.
            // V5.9.384 ‚Äî guarded with a first-boot-per-session flag so it
            // doesn't re-run on every service restart (was allocating all
            // 5784 trades √ó 6 replays on every boot, contributing to OOM).
            try {
                if (!sessionBacktestRan) {
                    sessionBacktestRan = true
                    Thread {
                        try {
                            com.lifecyclebot.backtest.BacktestEngine.logAssetClassBaseline()
                        } catch (e: Exception) {
                            ErrorLogger.debug("Backtest", "baseline log error: ${e.message}")
                        }
                    }.apply { isDaemon = true; name = "BacktestBaseline" }.start()
                }
            } catch (_: Exception) {}
        } catch (e: Exception) {
            ErrorLogger.error("BotService", "PerpsLearningBridge init error: ${e.message}", e)
        }
        bootstrapPhase6516("MODEL_AND_LAYER_STATE_READY")
        
        // V5.7.3: Start ALL market traders ‚Äî ALWAYS run when bot is active
        // V5.7.7: Apply individual sub-trader enabled flags from config before starting
        // V5.9.340: MARKET_TRADER_KILL_SWITCH overrides every Markets sub-trader.
        // V5.9.345: User directive ‚Äî "look at the AATE alts trader, it trades
        // heaps and has good win rate." Keep kill-switch for Perps / Stocks /
        // Commodities / Metals / Forex, but EXEMPT CryptoAlts so it resumes
        // full operation. Alts has a separate scanner + its own trust hooks
        // and was producing +52% WR in the Strategy Trust log pre-kill.
        // V5.9.469: Markets lane gate uses isMarketsLaneEnabled ‚Äî operator
        // reported "markets keeps starting whether the toggle is on or not";
        // root cause was an OR formula that let tradingMode=2 (default) bypass
        // the marketsTraderEnabled toggle. Now AND semantics: toggle has
        // authority. PerpsExecutionEngine + sub-traders only start when
        // isMarketsLaneEnabled(cfg) AND the per-lane toggle is true.
        val marketsStartCfg = com.lifecyclebot.data.ConfigStore.load(applicationContext)
        val marketsKill = MARKET_TRADER_KILL_SWITCH
        val marketsLaneOn = isMarketsLaneEnabled(marketsStartCfg)
        if (marketsKill) {
            ErrorLogger.warn("BotService", "üõë MARKET_TRADER_KILL_SWITCH=ON (excl. Alts) ‚Äî Perps/Stocks/Commodities/Metals/Forex forced OFF")
            addLog("üõë Market Trader disabled (kill-switch) ‚Äî Alts re-enabled per user directive")
        }
        if (!marketsLaneOn) {
            ErrorLogger.info("BotService", "üì¥ Markets lane OFF at startup " +
                "(toggle=${marketsStartCfg.marketsTraderEnabled} mode=${marketsStartCfg.tradingMode}) ‚Äî " +
                "skipping PerpsExecutionEngine + Stocks/Commodities/Metals/Forex starts")
            addLog("üì¥ Markets lane OFF ‚Äî Perps/Stocks/Commodities/Metals/Forex will not run this session")
        }
        // V5.0.6526 ¬ßTRADER_RUNTIME_PLAN ‚Äî one derivation used by every
        // setEnabled call in startBot(). reapply() derives the same plan
        // via the same factory so drift is physically impossible.
        val plan6526 = com.lifecyclebot.engine.truth.TraderRuntimePlan6526.from(
            cfg = marketsStartCfg, marketsKill = marketsKill,
            marketsLaneOnFn = { isMarketsLaneEnabled(it) },
        )
        com.lifecyclebot.perps.RetiredMarkets8797.disableEntries()
        val cryptoUniverseOnAtStart = plan6526.cryptoUniverseOn
        com.lifecyclebot.perps.CryptoAltTrader.setEnabled(cryptoUniverseOnAtStart)
        try {
            if (cryptoUniverseOnAtStart) {
                com.lifecyclebot.perps.DynamicAltTokenRegistry.startBackgroundDiscovery()
                PipelineHealthCollector.labelInc("CRYPTO_DISCOVERY_RUNTIME_STARTED_7515")
            } else {
                com.lifecyclebot.perps.DynamicAltTokenRegistry.stopBackgroundDiscovery()
            }
        } catch (_: Throwable) {}
        if (!cryptoUniverseOnAtStart) {
            try { com.lifecyclebot.perps.CryptoAltTrader.stop() } catch (_: Exception) {}
            ErrorLogger.info("BotService", "CRYPTO_RUNTIME_DISABLED reason=MEME_ONLY_MODE_OR_MARKETS_OFF startup marketsLaneOn=$marketsLaneOn cryptoToggle=${marketsStartCfg.cryptoAltsEnabled}")
        }

        // V5.9.1405 ‚Äî AUTONOMOUS AGENIC MEME-TRADER DOCTRINE.
        // Internal lanes/tools must not be disabled by UI/config toggles. The bot
        // is designed to trade, learn, pivot, and experiment from trade #1 across
        // the full specialist stack. A bad lane must size-shape / learn / pivot ‚Äî
        // not disappear. Live wallet safety still lives in RuntimeModeAuthority,
        // TradeAuthorizer, FDG, hard-rug gates, and executor balance checks; this
        // authority only prevents accidental starvation of learning/execution
        // participants such as CYCLIC, TREASURY/CashGen, ProjectSniper, shadow lab,
        // and the broader toolkit.
        //
        // V5.0.3682 ‚Äî P1 RESTORE MEME-ONLY AUTHORITY (operator deep-audit).
        // The blanket publish(Trader.values()) above broke meme-only isolation:
        // CYCLIC / SNIPER / MARKETS / PERPS kept evaluating every meme candidate,
        // laneEval/intake exploded, FDG ran multiple times per token, executor
        // starved ‚Üí 0 live buys. Compute the enabled set FROM CFG so meme-only
        // mode publishes only MEME. Non-meme-only modes still get the full
        // surface for autonomous learning.
        run {
            // V5.0.6533 ‚Äî publish the same immutable plan already consumed by
            // setEnabled/startup. No second interpretation of mode or sub-toggles.
            com.lifecyclebot.engine.EnabledTraderAuthority.publish(plan6526.enabledTraderSet())
            // V5.0.6563 ‚Äî do not unconditionally disable the Cyclic ring after
            // the runtime plan is built. That stale kill silently overrode the
            // PAPER=LEARN_EVERYTHING watchdog policy and made CYCLIC absent
            // even though its tick path explicitly allowed paper learning.
            val cyclicEnabled6563 = plan6526.paperMode || marketsStartCfg.cyclicTradeEnabled
            try { CyclicTradeEngine.setEnabled(cyclicEnabled6563) } catch (_: Throwable) {}
            try {
                PipelineHealthCollector.labelInc(if (cyclicEnabled6563) "CYCLIC_RUNTIME_ENABLED_6563" else "CYCLIC_RUNTIME_DISABLED_LIVE_TOGGLE_6563")
            } catch (_: Throwable) {}
            // V5.9.789 ‚Äî operator audit Critical Fix 3: comprehensive startup
            // authority dump. The previous publish() call only logged the
            // enabled/disabled trader sets. Operator audit requires the full
            // runtime authority surface to be forensically visible on every
            // start so a "Meme-only run that secretly ran Sniper" can be
            // diagnosed from a single log line.
            try {
                val runtimeModeStr = try { com.lifecyclebot.engine.RuntimeModeAuthority.authority().name } catch (_: Throwable) { "?" }
                val sniperLocalEnabled = try { com.lifecyclebot.v3.scoring.ProjectSniperAI.isEnabled() } catch (_: Throwable) { false }
                val sniperAuthEnabled = com.lifecyclebot.engine.EnabledTraderAuthority.isEnabled(
                    com.lifecyclebot.engine.EnabledTraderAuthority.Trader.PROJECT_SNIPER
                )
                ErrorLogger.info(
                    "BotService",
                    "üîê AUTH_SURFACE_AT_START " +
                        "RuntimeModeAuthority=$runtimeModeStr " +
                        "cfg.paperMode=${cfg.paperMode} " +
                        "ProjectSniperAI.isEnabled=$sniperLocalEnabled " +
                        "sniperAllowed=$sniperAuthEnabled " +
                        "enabledTraders=${com.lifecyclebot.engine.EnabledTraderAuthority.snapshotStr()}"
                )
            } catch (_: Throwable) { /* logging is best-effort */ }
        }

        // V5.0.8797 ‚Äî owner: "also retire what we cant trade". SOL perps, stocks, commodities, metals and forex no longer
        // start for entries; a retired trader still holding positions runs its exits until flat (RetiredMarkets8797).
        // Perps, HIP-3 stocks / indices / metals / commodities trade on the Hyperliquid desk (HlDesk).
        try {
            com.lifecyclebot.perps.RetiredMarkets8797.windDown(applicationContext)
        } catch (e: Exception) {
            ErrorLogger.error("BotService", "RetiredMarkets8797 wind-down error: ${e.message}", e)
        }

        // V5.7.3: Start PerpsAutoReplayLearner for CONTINUOUS learning
        // V5.9.777 ‚Äî EMERGENT MEME-ONLY: gate behind marketsLaneOn. The
        // operator runs Meme Trader only and the auto-replay learner has
        // nothing meaningful to do without perps lanes; it was running
        // unconditionally and contributing to ANR churn.
        if (marketsLaneOn) {
            try {
                check(traderStep7447("PERPS_REPLAY", 8_000L) {
                    com.lifecyclebot.perps.PerpsAutoReplayLearner.start()
                }) { "PERPS_REPLAY_START_NOT_READY_7447" }
                ErrorLogger.info("BotService", "üé¨ TRADER_GATE PERPS_AUTO_REPLAY enabled=true started=true")
            } catch (e: Exception) {
                ErrorLogger.error("BotService", "PerpsAutoReplayLearner start error: ${e.message}", e)
            }
        } else {
            try { com.lifecyclebot.perps.PerpsAutoReplayLearner.stop() } catch (_: Throwable) {}
            ErrorLogger.info("BotService", "üé¨ TRADER_GATE PERPS_AUTO_REPLAY enabled=false started=false (marketsLaneOn=false)")
        }

        // V5.7.4: Start Learning Insights Panel for continuous analysis
        try {
            check(traderStep7447("PERPS_INSIGHTS", 8_000L) {
                com.lifecyclebot.perps.PerpsLearningInsightsPanel.start()
            }) { "PERPS_INSIGHTS_START_NOT_READY_7447" }
            ErrorLogger.info("BotService", "üß† PerpsLearningInsightsPanel STARTED - Continuous Analysis Mode ACTIVE")
        } catch (e: Exception) {
            ErrorLogger.debug("BotService", "PerpsLearningInsightsPanel start error: ${e.message}")
        }

        // V2.0: Start CryptoAltTrader ‚Äî gated by cryptoAltsEnabled toggle.
        // V5.9.776 ‚Äî EMERGENT MEME-ONLY: previously called start() unconditionally
        // even when the UI toggle was OFF, which leaked through to the engine's
        // initial scan (now gated in CryptoAltTrader.start as well, defence-in-depth).
        // V5.0.3744 ‚Äî operator explicit-enable escape hatch. If the operator
        // has cryptoAltsEnabled=true AND marketsTraderEnabled=true, START
        // the trader even when tradingMode==0 (meme-only). The crypto trader
        // runs its own engine loop on its own universe ‚Äî it does NOT inflate
        // meme-lane fanout. Matches the V5.0.3744 escape inside
        // CryptoAltTrader.runtimeDisabledReason.
        try {
            check(traderStep7447("CRYPTO_ALT_INIT", 12_000L) {
                com.lifecyclebot.perps.CryptoAltTrader.init(applicationContext)
                com.lifecyclebot.perps.CryptoAltTrader.setLiveMode(!cfg.paperMode)
            }) { "CRYPTO_ALT_INIT_NOT_READY_7447" }
            // V5.0.6015 ‚Äî startup should follow the same isolated crypto-sidecar
            // doctrine as EnabledTraderAuthority publishing: MEME can run crypto
            // universe without enabling stocks/forex/perps/markets fanout.
            // V5.0.6526 ‚Äî one derivation via TraderRuntimePlan6526.
            val cryptoPlan6526 = com.lifecyclebot.engine.truth.TraderRuntimePlan6526.from(
                cfg = cfg, marketsKill = MARKET_TRADER_KILL_SWITCH,
                marketsLaneOnFn = { isMarketsLaneEnabled(it) },
            )
            val cryptoUniverseOn = cryptoPlan6526.cryptoUniverseOn
            com.lifecyclebot.perps.CryptoAltTrader.setEnabled(cryptoUniverseOn)
            if (cryptoUniverseOn) {
                check(traderStep7447("CRYPTO_ALT_START", 12_000L) {
                    com.lifecyclebot.perps.CryptoAltTrader.start()
                }) { "CRYPTO_ALT_START_NOT_READY_7447" }
                ErrorLogger.info("BotService", "ü™ô TRADER_GATE CRYPTO_ALT enabled=true started=true (explicitMode=${!isMarketsLaneEnabled(cfg)})")
            } else {
                // Make sure any stale instance from a prior run is stopped.
                try { com.lifecyclebot.perps.CryptoAltTrader.stop() } catch (_: Exception) {}
                ErrorLogger.info("BotService", "CRYPTO_RUNTIME_DISABLED reason=MEME_ONLY_MODE cryptoToggle=${cfg.cryptoAltsEnabled} tradingMode=${cfg.tradingMode} markets=${cfg.marketsTraderEnabled}")
            }
        } catch (e: Exception) {
            ErrorLogger.error("BotService", "CryptoAltTrader start error: ${e.message}", e)
        }
        bootstrapPhase6516("TRADER_ENGINES_STARTED")

        // V5.9.54: One-time unified-paper-wallet reconciliation migration.
        // V5.9.48 started crediting every sub-trader open/close into
        // BotService.status.paperWalletSol, but historical realized P&L
        // accumulated in the sub-traders BEFORE that patch landed was never
        // rolled into the main wallet (user saw $13K main vs $98K Markets
        // portfolio + $85K P&L). Once-only: sum lifetime P&L from every
        // sub-trader and credit it to the main wallet, flag set so we never
        // double-count on subsequent boots.
        try {
            reconcileUnifiedPaperWallet()
        } catch (e: Exception) {
            ErrorLogger.warn("BotService", "Unified wallet reconciliation error: ${e.message}")
        }

        // V5.7.3: Start Network Signal Auto-Buyer (disabled by default, paper mode only)
        try {
            // Only start if user has explicitly enabled it
            val cfg = com.lifecyclebot.data.ConfigStore.load(applicationContext)
            // V5.0.7291 ‚Äî always on in paper; live once the hive's signals are
            // PROVEN on settled closes (SignalSourceProof7291), or by toggle.
            val networkProven7291 = com.lifecyclebot.engine.truth.SignalSourceProof7291
                .isProven(com.lifecyclebot.engine.truth.SignalSourceProof7291.Source.NETWORK)
            if (cfg.autoTradeNetworkSignals || cfg.paperMode || networkProven7291) {
                com.lifecyclebot.perps.NetworkSignalAutoBuyer.start(
                    com.lifecyclebot.perps.NetworkSignalAutoBuyer.AutoBuyerConfig(
                        enabled = true,
                        paperModeOnly = cfg.paperMode,
                    )
                )
                ErrorLogger.info("BotService", "üì° NetworkSignalAutoBuyer STARTED - Copy Trade from Hive ACTIVE")
            }
        } catch (e: Exception) {
            ErrorLogger.debug("BotService", "NetworkSignalAutoBuyer start error: ${e.message}")
        }
        
        // V5.9.319: One-time POISONED-LAYER AUTO-RESET migration.
        // After flashing the V5.9.318 isWin fix, layers built up under the
        // V5.9.190 'isWin = pnlPct >= 1.0' contract still have smoothedAccuracy
        // values calibrated against losses-disguised-as-wins. The cumulative
        // Bayesian smoothing means those wrong values won't self-heal in a
        // reasonable time. Detect catastrophic poisoning (avg accuracy < 25%
        // across 10+ active layers with 50+ trades each) and do ONE
        // resetAllLearning() so layers train fresh against the correct
        // direction-accuracy contract.
        try {
            val migrationKey = "v5_9_319_poison_reset_done"
            val prefs = applicationContext.getSharedPreferences("bot_migrations", android.content.Context.MODE_PRIVATE)
            if (!prefs.getBoolean(migrationKey, false)) {
                val maturity = com.lifecyclebot.v3.scoring.EducationSubLayerAI.getAllLayerMaturity().values
                val active = maturity.filter { it.trades >= 50 }
                if (active.size >= 10) {
                    val avgAcc = active.map { it.smoothedAccuracy }.average()
                    if (avgAcc < 0.25) {
                        ErrorLogger.warn("BotService",
                            "üíâ V5.9.319 POISON_RESET triggered ‚Äî avg accuracy=${(avgAcc*100).toInt()}% across ${active.size} active layers. Resetting once.")
                        addLog("üíâ POISON_RESET: layers were poisoned by old learning contract. Wiped & re-training fresh.")
                        com.lifecyclebot.v3.scoring.EducationSubLayerAI.resetAllLearning()
                    } else {
                        ErrorLogger.info("BotService",
                            "‚úÖ V5.9.319 poison check OK ‚Äî avg accuracy=${(avgAcc*100).toInt()}% (>=25%). No reset needed.")
                    }
                }
                prefs.edit().putBoolean(migrationKey, true).apply()
            }
        } catch (e: Exception) {
            ErrorLogger.debug("BotService", "Poison-reset check error: ${e.message}")
        }

        // V5.7.4: Start Insider Tracker AI (Trump/Pelosi/Whale wallet monitoring)
        try {
            com.lifecyclebot.v3.scoring.InsiderTrackerAI.start(heliusApiKey = cfg.heliusApiKey) { signal ->
                // Real-time alert callback for alpha signals
                if (signal.wallet.riskLevel == com.lifecyclebot.v3.scoring.InsiderTrackerAI.RiskLevel.ALPHA) {
                    ErrorLogger.info("BotService", "üîç INSIDER ALERT: ${signal.wallet.label} | ${signal.signalType.name} | ${signal.tokenSymbol ?: "?"}")
                }
                // V5.9.367 ‚Äî dispatch to copy-trade engine: ACCUMULATION/PRE_TWEET
                // ‚Üí memetrader watchlist via WHALE_COPY; DISTRIBUTION on alpha
                // wallets ‚Üí copy-exit across all Markets-layer traders.
                try { com.lifecyclebot.engine.InsiderCopyEngine.onTrackerSignal(signal) } catch (_: Exception) {}
            }
            ErrorLogger.info("BotService", "üîç InsiderTrackerAI STARTED - Watching ${com.lifecyclebot.v3.scoring.InsiderTrackerAI.getAllWallets().size} wallets (Trump/Pelosi/Whales)")
        } catch (e: Exception) {
            ErrorLogger.debug("BotService", "InsiderTrackerAI start error: ${e.message}")
        }

        // V5.9.311: Initialize InsiderWalletTracker (powers Insider Tracker UI +
        // delta-based on-chain signal detection). Periodic scanForSignals() is
        // wired in the main loop below to forward NEW_POSITION/ACCUMULATION
        // /DISTRIBUTION/SELL events into the notification + AI scoring pipeline.
        try {
            com.lifecyclebot.perps.InsiderWalletTracker.init(applicationContext)
            com.lifecyclebot.perps.InsiderWalletTracker.setSignalCallback { signal ->
                ErrorLogger.info("BotService", "üîç INSIDER WALLET SIGNAL: ${signal.walletLabel} | ${signal.action} | ${signal.tokenSymbol} | \$${signal.usdValue.toInt()} | conf=${signal.confidence}%")
                try {
                    com.lifecyclebot.perps.PerpsNotificationManager.notifyInsiderSignal(
                        walletLabel = signal.walletLabel,
                        signalType = signal.action,
                        tokenSymbol = signal.tokenSymbol,
                        confidence = signal.confidence,
                    )
                } catch (_: Exception) {}
                // V5.9.367 ‚Äî dispatch to copy-trade engine: BUY/NEW_POSITION
                // ‚Üí memetrader watchlist via WHALE_COPY scanner; SELL on
                // alpha (smart-money) wallets ‚Üí copy-exit across all
                // Markets-layer traders.
                try { com.lifecyclebot.engine.InsiderCopyEngine.onWalletTrackerSignal(signal) } catch (_: Exception) {}
            }
            val stats = com.lifecyclebot.perps.InsiderWalletTracker.getStats()
            ErrorLogger.info("BotService", "üîç InsiderWalletTracker INITIALIZED ‚Äî ${stats["total_wallets"]} wallets (POL=${stats["political"]}, SMART=${stats["smart_money"]}, CUSTOM=${stats["custom"]})")
        } catch (e: Exception) {
            ErrorLogger.debug("BotService", "InsiderWalletTracker init error: ${e.message}")
        }
        
        // V5.6.28f: Sync RunTracker30D stats with TradeHistoryStore
        try {
            if (com.lifecyclebot.engine.RunTracker30D.isRunActive()) {
                com.lifecyclebot.engine.RunTracker30D.syncStatsFromTradeHistory()
            }
        } catch (e: Exception) {
            ErrorLogger.debug("BotService", "RunTracker30D sync error: ${e.message}")
        }
        
        // V5.9.368 ‚Äî One-shot 72h trust quarantine for TokenizedStockAI.
        // Backstory: the prior 50 stock trades all lost (0% WR) because
        // V3 was running its meme-coin scoring on AAPL/TSLA/etc., dragging
        // every blended score below the trade gate (fixed by V5.9.366's
        // V3 bypass for non-meme assets). Those 50 losses pushed
        // TokenizedStockAI's trust below 0.25 ‚Üí DISTRUSTED ‚Üí TRUST_GATE
        // is now blocking every new entry, so V5.9.366's fix can't prove
        // itself. 72h quarantine lets the new V3-bypass path produce a
        // clean baseline before trust is recomputed. Only triggered if
        // the strategy is currently DISTRUSTED ‚Äî the call is idempotent
        // and harmless on every other launch.
        // V5.9.369 ‚Äî extended to all Markets-layer trader strategies.
        // The pre-V5.9.366 mis-grading was identical for every asset
        // class, so any trader currently DISTRUSTED is in the same
        // recovery situation and deserves the same 72h clean window.
        try {
            val candidates = listOf(
                "TokenizedStockAI",
                "CryptoAltAI",
                "ForexAI",
                "MetalsAI",
                "CommoditiesAI",
            )
            for (name in candidates) {
                val lvl = com.lifecyclebot.v4.meta.StrategyTrustAI.getTrustLevel(name)
                // V5.9.463 ‚Äî SENTIENT-FLUID RETUNE. Do NOT auto-quarantine
                // DISTRUSTED markets traders on boot. Per operator:
                // "nothing should really get to a distrusted state. we
                //  have full loop learning". Distrust ‚Üí coaching, not
                // pause. A quarantine would stop trades ‚Üí no outcomes ‚Üí
                // no learning ‚Üí the strategy can never rebuild trust.
                // We leave the trust record intact; getTrustMultiplier
                // (V5.9.463) shapes sizing at 0.20x floor for heavily
                // underperforming strategies so they keep feeding the
                // learner at low risk.
                if (lvl == com.lifecyclebot.v4.meta.TrustLevel.DISTRUSTED) {
                    ErrorLogger.info("BotService",
                        "üß† COACHING MODE (was V5.9.366 quarantine): $name stays active at " +
                        "coaching-floor size ‚Äî sentient-fluid learning loop will rebuild trust.")
                }
            }
        } catch (e: Exception) {
            ErrorLogger.debug("BotService", "Markets trust quarantine error: ${e.message}")
        }
        bootstrapPhase6516("AUXILIARY_FEEDS_READY")

        // V5.9.646 ‚Äî onCreate-anchored meme scanner self-heal.
        //
        // Operator log dump V5.9.645 confirmed: every other lane (CryptoAlt,
        // Markets, Forex, Metals, Commodities, Perps, Insider, Replay) is
        // alive because they all auto-start inside onCreate(). The meme
        // scanner is the ONLY lane that depends on startBot() running, so
        // any Android lifecycle quirk (START_NOT_STICKY auto-restart, an
        // ACTION_START intent that doesn't propagate, a stop‚Üístart race
        // that flips to the "already running" branch at line 1083, or
        // onCreate firing without onStartCommand) leaves the meme scanner
        // permanently dead while every other engine is producing signals.
        //
        // This onCreate-anchored heal coroutine closes that gap by running
        // bootMemeScanner() periodically, gated only on:
        //   ‚Ä¢ user has NOT manually stopped the bot
        //   ‚Ä¢ some meme-related config toggle is on (memeTraderEnabled,
        //     tradingMode 0/2, fullMarketScan, v3, autoTrade, autoAdd)
        //
        // It does NOT require status.running because the symptom we are
        // fixing is exactly that startBot never set status.running=true.
        scope.launch {
            try {
                kotlinx.coroutines.delay(3_000)  // V5.9.706: reduced from 15s ‚Üí 3s for faster cold-start heal
                while (true) {
                    try {
                        val cfg = ConfigStore.load(applicationContext)
                        val manualStop = isManualStopRequested(applicationContext)
                        val memeWanted = cfg.memeTraderEnabled ||
                            cfg.tradingMode == 0 || cfg.tradingMode == 2 ||
                            cfg.fullMarketScanEnabled ||
                            cfg.v3EngineEnabled ||
                            cfg.autoTrade ||
                            cfg.autoAddNewTokens
                        if (!manualStop && memeWanted) {
                            val sc = marketScanner
                            val alive = try { sc?.isAlive() ?: false } catch (_: Throwable) { false }
                            if (sc == null || !alive) {
                                ErrorLogger.warn(
                                    "BotService",
                                    "ü©π ONCREATE_HEAL: meme scanner ${if (sc==null) "NULL" else "not alive"} ‚Äî booting (manualStop=$manualStop, memeTraderEnabled=${cfg.memeTraderEnabled}, mode=${cfg.tradingMode}, status.running=${status.running})"
                                )
                                bootMemeScanner(reason = "ONCREATE_HEAL")
                            } else {
                                ErrorLogger.debug("BotService", "ONCREATE_HEAL: scanner alive ‚Äî no action")
                            }
                        }
                    } catch (e: Throwable) {
                        ErrorLogger.debug("BotService", "ONCREATE_HEAL tick error: ${e.message}")
                    }
                    kotlinx.coroutines.delay(30_000)
                }
            } catch (_: Throwable) {}
        }


                    serviceBootstrapSucceeded6516 = true
                    serviceBootstrapFailure6517 = ""
                    try {
                        ForensicLogger.lifecycle("SERVICE_BOOTSTRAP_READY_6516", "durMs=${android.os.SystemClock.elapsedRealtime() - serviceStarted6516} thread=${Thread.currentThread().name}")
                        PipelineHealthCollector.labelInc("SERVICE_BOOTSTRAP_READY_6516")
                        // V5.0.7031 ‚Äî the splash's "ready".
                        try { BootstrapProgress7031.markReady() } catch (_: Throwable) {}
                    } catch (_: Throwable) {}
                } catch (t: Throwable) {
                    serviceBootstrapSucceeded6516 = false
                    try { CanonicalBootstrapTimeline7557.mark("SERVICE_BOOTSTRAP_FAILED") } catch (_: Throwable) {}
                    serviceBootstrapFailure6517 = "${t.javaClass.simpleName}: ${t.message.orEmpty().take(1800)}"
                    bootFailure7855(t)
                    try {
                        ForensicLogger.lifecycle("SERVICE_BOOTSTRAP_FAILED_6516", "type=${t.javaClass.simpleName} msg=${t.message?.take(120)} durMs=${android.os.SystemClock.elapsedRealtime() - serviceStarted6516}")
                        PipelineHealthCollector.labelInc("SERVICE_BOOTSTRAP_FAILED_6516")
                    } catch (_: Throwable) {}
                } finally {
                    serviceBootstrapReady6516 = true
                }
            }
        } catch (e: Exception) {
            ErrorLogger.crash("BotService", "onCreate CRASH: ${e.javaClass.simpleName}: ${e.message}", e)
            android.util.Log.e("BotService", "onCreate CRASH: ${e.javaClass.simpleName}: ${e.message}", e)
            // Don't crash the service - log and continue
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // V5.9.707 ‚Äî START_STICKY resurrection handler.
        // When Android kills the process (OOM, aggressive OEM battery manager) and
        // restarts it via START_STICKY, the intent is null. Check wasRunning/manualStop
        // and relaunch the bot if the user had it running before the kill.
        if (intent == null) {
            // V5.0.7719 ‚Äî no sticky resurrection while the last process died at startup.
            if (try { com.lifecyclebot.engine.truth.StartupCrashGuard7717.inCrashLoop() } catch (_: Throwable) { false }) {
                try { ForensicLogger.lifecycle("AUTO_START_REFUSED_CRASH_LOOP_7719", "source=sticky_resurrection") } catch (_: Throwable) {}
                return START_NOT_STICKY
            }
            val rp = getSharedPreferences(RUNTIME_PREFS, Context.MODE_PRIVATE)
            val wasRunning = rp.getBoolean(KEY_WAS_RUNNING_BEFORE_SHUTDOWN, false)
            val manualStop = rp.getBoolean(KEY_MANUAL_STOP_REQUESTED, false)
            ErrorLogger.warn("BotService", "onStartCommand null intent (START_STICKY resurrection) wasRunning=$wasRunning manualStop=$manualStop")
            val held = heldPositionCountForRescue()
            if ((wasRunning || held > 0) && !manualStop) {
                ensureRuntimeWakeLock6031("null_intent_sticky_resurrection")
                ensureRuntimeWifiLock6032("null_intent_sticky_resurrection")
                try { scheduleKeepAliveAlarm() } catch (_: Throwable) {}
                try { ServiceWatchdog.scheduleAlarm(applicationContext) } catch (_: Throwable) {}
            }
            if ((wasRunning || held > 0) && !manualStop && !isRuntimeActive()) {
                try {
                    addLog("üîÑ AUTO-RESURRECT: Bot restarted by OS after unexpected kill/held positions")
                    try { ForensicLogger.lifecycle("STICKY_STRANDED_POSITION_RESCUE", "wasRunning=$wasRunning held=$held manualStop=false") } catch (_: Throwable) {}
                    scope.launch { startBot() }
                } catch (e: Exception) {
                    ErrorLogger.error("BotService", "Resurrection startBot failed: ${e.message}", e)
                }
            }
            return START_STICKY
        }
        when (intent.action) {
            ACTION_START -> {
                val userRequested = intent.getBooleanExtra(EXTRA_USER_REQUESTED, false)
                val forceRestartConfirmed = intent.getBooleanExtra(EXTRA_FORCE_RESTART_CONFIRMED, false)
                val manualStop = isManualStopRequested(applicationContext)

                // V5.9.1081 ‚Äî every ACTION_START gets a REQUESTED breadcrumb so
                // the next snapshot can answer "did 10 START taps create 10
                // runtime jobs or exactly 1?".
                try { ForensicLogger.lifecycle("LIFECYCLE_START_REQUESTED", "userRequested=$userRequested forceRestart=$forceRestartConfirmed manualStop=$manualStop") } catch (_: Throwable) {}
                if (!manualStop) ensureAlwaysOnRuntimeGuards6031("action_start_entry")

                // V5.9.609 ‚Äî stale keep-alive / watchdog / lifecycle alarms must
                // not undo a user stop. Only a fresh UI/user start may clear the
                // manual-stop latch. This fixes the meme bot randomly starting
                // after Stop because an older ACTION_START alarm fired later.
                // V5.0.7719 ‚Äî automatic starts (login pre-kick, crash restart,
                // watchdog, keep-alive, boot) wait out a startup-crash loop; a
                // user Start is honoured. See StartupCrashGuard7717.
                if (!userRequested && try { com.lifecyclebot.engine.truth.StartupCrashGuard7717.inCrashLoop() } catch (_: Throwable) { false }) {
                    try { ForensicLogger.lifecycle("AUTO_START_REFUSED_CRASH_LOOP_7719", "source=action_start userRequested=false") } catch (_: Throwable) {}
                    try { PipelineHealthCollector.labelInc("AUTO_START_REFUSED_CRASH_LOOP_7719") } catch (_: Throwable) {}
                    return START_NOT_STICKY
                }
                if (manualStop && !userRequested) {
                    ErrorLogger.warn("BotService", "Ignoring non-user ACTION_START because manual stop latch is active")
                    try { ForensicLogger.lifecycle("LIFECYCLE_START_IGNORED_MANUAL_STOP_LATCH", "userRequested=false manualStop=true") } catch (_: Throwable) {}
                    cancelAllRestartAlarms()
                    try { ServiceWatchdog.cancel(applicationContext) } catch (_: Exception) {}
                    return START_NOT_STICKY
                }
                if (userRequested) {
                    userStartQueuedDuringStop = stopInProgress || restartAfterStopDispatchPending6518
                    try {
                        getSharedPreferences(RUNTIME_PREFS, Context.MODE_PRIVATE)
                            .edit()
                            .putBoolean(KEY_MANUAL_STOP_REQUESTED, false)
                            .apply()
                    } catch (_: Exception) {}
                }

                // STOP OWNS THIS SERVICE INSTANCE.  Queue before inspecting the
                // old loop Job: that Job can still be active while teardown is in
                // progress, and treating it as a healthy "already running" loop
                // was the race that lost Start and later killed its replacement.
                // No coroutine is launched here; stopBot() dispatches ACTION_START
                // only after its complete tail and Android destroys this instance.
                if (stopInProgress || restartAfterStopDispatchPending6518) {
                    userStartQueuedDuringStop = true
                    serviceStartRequested6517.set(true)
                    addLog("‚è≥ Stop in progress ‚Äî restart queued for a fresh runtime")
                    ErrorLogger.warn("BotService", "Start requested during teardown ‚Äî queued for fresh service")
                    try {
                        ForensicLogger.lifecycle(
                            "LIFECYCLE_START_QUEUED_STOP_IN_PROGRESS",
                            "userRequested=$userRequested stopInProgress=$stopInProgress dispatchPending=$restartAfterStopDispatchPending6518",
                        )
                    } catch (_: Throwable) {}
                    return START_STICKY
                }

                // V5.9.1081 ‚Äî strict idempotency. Three early-exit checks BEFORE
                // any restart logic:
                //   1) startInProgress  ‚Üí a previous ACTION_START is mid-flight.
                //                         IGNORE silently. (User mashing the
                //                         button or alarm storm.)
                //   2) loopJob.isActive ‚Üí bot is already running. IGNORE.
                //                         Never cancel and restart a healthy
                //                         loop from normal ACTION_START.
                //   3) forceRestartConfirmed ‚Üí operator explicitly asked for a
                //                              stuck-loop rescue (e.g. halt_reset
                //                              path). Bypasses the running guard.
                // The normal UI START button NEVER sets EXTRA_FORCE_RESTART_CONFIRMED,
                // so it can never accidentally trigger the cancel+restart path.
                if (startInProgress && !forceRestartConfirmed) {
                    try { ForensicLogger.lifecycle("LIFECYCLE_START_IGNORED_ALREADY_STARTING", "userRequested=$userRequested") } catch (_: Throwable) {}
                    return START_STICKY
                }
                if (loopJob?.isActive == true && !forceRestartConfirmed) {
                    // V5.9.1167 ‚Äî START while loop already exists must repair
                    // truth, not no-op. UI symptom: screen says "Bot stopped";
                    // pressing Start does nothing because this branch returned
                    // while status/runtime controller remained stale false.
                    status.running = true
                    isShuttingDown = false
                    try { com.lifecyclebot.engine.truth.BackgroundTradingAuthority6469.setRuntimeActive(true, "BotService.actionStart.rebind6487") } catch (_: Throwable) {}
                    ensureRuntimeWakeLock6031("action_start_already_running")
                    ensureRuntimeWifiLock6032("action_start_already_running")
                    try { ensureHotExitAlive() } catch (_: Throwable) {}
                    try {
                        getSharedPreferences(RUNTIME_PREFS, Context.MODE_PRIVATE)
                            .edit()
                            .putBoolean(KEY_WAS_RUNNING_BEFORE_SHUTDOWN, true)
                            .putBoolean(KEY_MANUAL_STOP_REQUESTED, false)
                            .apply()
                    } catch (_: Throwable) {}
                    // V5.9.1218 ‚Äî this branch is hit by keep-alive ACTION_START
                    // while the bot is already running. Do not decrypt ConfigStore on
                    // the service/main path; use the already-published runtime authority.
                    val repairPaper = try { RuntimeModeAuthority.isPaper() } catch (_: Throwable) { true }
                    val repairAuto = try { RuntimeModeAuthority.current().autoTrade } catch (_: Throwable) { true }
                    try {
                        RuntimeModeAuthority.publishRuntimeStart(repairPaper, repairAuto)
                        // V5.0.3811 ‚Äî already-running keepalive repair must not reset
                        // session counters. Rebounds are runtime-truth repairs, not new sessions.
                        PipelineHealthCollector.modeSnapshot = if (repairPaper) "PAPER" else "LIVE"
                    } catch (_: Throwable) {}
                    val repairGen = BotRuntimeController.beginStart(
                        paperMode = repairPaper,
                        enabledTraders = try { EnabledTraderAuthority.snapshotStr() } catch (_: Throwable) { "" }
                    )
                    BotRuntimeController.registerJob(repairGen, "botLoop", loopJob)
                    BotRuntimeController.publishRunning(repairGen)
                    try { ForensicLogger.lifecycle("LIFECYCLE_RUNTIME_JOB_ALREADY_EXISTS", "userRequested=$userRequested loopActive=true statusRunning=${status.running} repaired=true gen=$repairGen") } catch (_: Throwable) {}
                    try { ForensicLogger.lifecycle("LIFECYCLE_START_REBOUND_ALREADY_RUNNING", "userRequested=$userRequested repaired=true") } catch (_: Throwable) {}
                    // AlarmManager / ServiceWatchdog binder work showed up in 3185
                    // ANR samples. Re-arm asynchronously for idempotent keep-alive starts.
                    scope.launch {
                        try { scheduleKeepAliveAlarm() } catch (_: Throwable) {}
                        try { ServiceWatchdog.scheduleAlarm(applicationContext) } catch (_: Throwable) {}
                    }
                    return START_STICKY
                }

                if (forceRestartConfirmed && loopJob?.isActive == true) {
                    // V5.9.1081 ‚Äî explicit operator-confirmed force-restart (e.g.
                    // halt_reset, or a future "rescue stuck loop" debug button).
                    // The normal UI START button does NOT set this extra, so it
                    // can never reach this branch. This preserves the V5.9.1068
                    // stuck-loop rescue capability under an explicit gesture.
                    ErrorLogger.warn("BotService", "üÜò EXPLICIT FORCE RESTART: caller set EXTRA_FORCE_RESTART_CONFIRMED=true. Cancelling loop and restarting.")
                    addLog("üÜò Operator-confirmed force-restart ‚Äî cancelling and restarting loop")
                    try { ForensicLogger.lifecycle("LIFECYCLE_FORCE_RESTART_ACCEPTED", "loopActive=true statusRunning=${status.running}") } catch (_: Throwable) {}
                    startInProgress = true
                    scope.launch {
                        try {
                            try {
                                loopJob?.cancel(kotlinx.coroutines.CancellationException("operator force restart"))
                                withTimeoutOrNull(3_000L) { loopJob?.join() }
                            } catch (_: Throwable) {}
                            userStartQueuedDuringStop = false
                            try { ForensicLogger.lifecycle("LIFECYCLE_START_ACCEPTED", "forceRestart=true") } catch (_: Throwable) {}
                            startBot()
                            try { ForensicLogger.lifecycle("LIFECYCLE_RUNTIME_JOB_CREATED", "forceRestart=true loopActive=${loopJob?.isActive == true}") } catch (_: Throwable) {}
                        } finally {
                            startInProgress = false
                        }
                    }
                } else {
                    // Normal accepted start ‚Äî loopJob is null/inactive, no stop
                    // in progress, no manual-stop latch. This is the only path
                    // that creates a fresh runtime job from a normal ACTION_START.
                    userStartQueuedDuringStop = false
                    try { ForensicLogger.lifecycle("LIFECYCLE_START_ACCEPTED", "userRequested=$userRequested fresh=true") } catch (_: Throwable) {}
                    startInProgress = true
                    scope.launch {
                        try {
                            startBot()
                            try { ForensicLogger.lifecycle("LIFECYCLE_RUNTIME_JOB_CREATED", "loopActive=${loopJob?.isActive == true}") } catch (_: Throwable) {}
                        } finally {
                            startInProgress = false
                        }
                    }
                }
            }
            ACTION_STOP  -> {
                val stopSource = intent.getStringExtra(EXTRA_STOP_SOURCE) ?: "unknown_action_stop"
                val uiStopConfirmed = intent.getBooleanExtra(EXTRA_UI_STOP_CONFIRMED, false)
                val isConfirmedManualStop = isConfirmedManualStopSource(stopSource, uiStopConfirmed)
                val isAllowedStop = isAllowedStopSource(stopSource, uiStopConfirmed)
                try { ForensicLogger.lifecycle("ACTION_STOP_RECEIVED", "source=$stopSource user=${intent.getBooleanExtra(EXTRA_USER_REQUESTED, false)} uiConfirmed=$uiStopConfirmed manual=$isConfirmedManualStop allowed=$isAllowedStop") } catch (_: Throwable) {}
                try { ForensicLogger.lifecycle("LIFECYCLE_STOP_REQUESTED", "source=$stopSource manual=$isConfirmedManualStop allowed=$isAllowedStop") } catch (_: Throwable) {}
                // V5.9.1075 ‚Äî reject ambiguous UI stops. Regression RCA:
                // Main rendered START BOT from stale UiState, but its click handler
                // called toggleBot(); toggleBot re-read live runtime truth, saw an
                // active/ghost loop, and sent ACTION_STOP source=ui_stop_button.
                // Operator clicked/expected START; service accepted STOP. Never again.
                if (!isAllowedStop) {
                    val reason = if (stopSource == "ui_stop_button" && !uiStopConfirmed) "missing_ui_stop_confirm" else "unapproved_stop_source"
                    ErrorLogger.error("BotService", "üö´ Rejected ACTION_STOP: source=$stopSource uiConfirmed=$uiStopConfirmed reason=$reason")
                    try { ForensicLogger.lifecycle("ACTION_STOP_REJECTED", "source=$stopSource reason=$reason") } catch (_: Throwable) {}
                    try {
                        getSharedPreferences(RUNTIME_PREFS, Context.MODE_PRIVATE)
                            .edit()
                            .putBoolean(KEY_WAS_RUNNING_BEFORE_SHUTDOWN, true)
                            .putBoolean(KEY_MANUAL_STOP_REQUESTED, false)
                            .apply()
                    } catch (_: Throwable) {}
                    scheduleKeepAliveAlarm()
                    try { ServiceWatchdog.scheduleAlarm(applicationContext) } catch (_: Throwable) {}
                    return START_STICKY
                }
                try { ForensicLogger.lifecycle("LIFECYCLE_STOP_ACCEPTED", "source=$stopSource manual=$isConfirmedManualStop") } catch (_: Throwable) {}
                // Close the race before launching the teardown coroutine.  The old
                // code set this only inside stopBot(), leaving a window where an
                // ACTION_START saw the still-active old Job and was discarded as
                // "already running".  Duplicate stops are idempotent.
                if (stopInProgress) {
                    try { ForensicLogger.lifecycle("LIFECYCLE_STOP_DUPLICATE_IGNORED_6518", "source=$stopSource") } catch (_: Throwable) {}
                    return START_STICKY
                }
                stopInProgress = true
                serviceStartRequested6517.set(false)
                try { ForensicLogger.lifecycle("DEFERRED_START_CANCELLED_BY_STOP_6517", "source=$stopSource") } catch (_: Throwable) {}
                // V5.9.1078 ‚Äî STOP LOOP != LIQUIDATE POSITIONS.
                // Only a confirmed operator stop should arm the manual-stop latch
                // and disarm resurrection. Internal/config/lifecycle stops are soft
                // stops used for restart/recovery and must preserve positions.
                try {
                    getSharedPreferences(RUNTIME_PREFS, Context.MODE_PRIVATE)
                        .edit()
                        .putBoolean(KEY_WAS_RUNNING_BEFORE_SHUTDOWN, !isConfirmedManualStop)
                        .putBoolean(KEY_MANUAL_STOP_REQUESTED, isConfirmedManualStop)
                        .apply()
                } catch (_: Exception) {}
                userStartQueuedDuringStop = !isConfirmedManualStop && stopSource == "config_restart"
                try { acceptanceWindowFuture6668?.cancel(false) } catch (_: Throwable) {}
                acceptanceWindowFuture6668 = null
                status.running = false
                if (isConfirmedManualStop) {
                    cancelAllRestartAlarms()
                    try { ForensicLogger.lifecycle("LIFECYCLE_PENDING_RESTART_CANCELLED", "source=$stopSource") } catch (_: Throwable) {}
                    try { ServiceWatchdog.cancel(applicationContext) } catch (_: Exception) {}
                }
                scope.launch { stopBot(stopSource) }
            }
            ACTION_LOOP_HEARTBEAT -> {
                if (isManualStopRequested(applicationContext)) {
                    cancelLoopHeartbeatAlarm()
                    try { com.lifecyclebot.engine.truth.BackgroundTradingAuthority6469.setRuntimeActive(false, "BotService.loopHeartbeat.manualStop6487") } catch (_: Throwable) {}
                    return START_NOT_STICKY
                }
                // V5.0.6487 ‚Äî heartbeat is the background liveness authority.
                // Reassert FGS + CPU/network locks before evaluating progress so
                // minimized/screen-off recovery does not depend on Activity state.
                ensureAlwaysOnRuntimeGuards6031("loop_heartbeat_6487")
                if (status.running) try { com.lifecyclebot.engine.truth.BackgroundTradingAuthority6469.setRuntimeActive(true, "BotService.loopHeartbeat6487") } catch (_: Throwable) {}
                // V5.9.762 ‚Äî EMERGENT CRITICAL #1: HEARTBEAT REWRITE.
                //
                // Previous V5.9.760 rescue logic still cancelled-and-relaunched
                // the loop whenever sinceLastTickMs > 180s, even though the
                // operator's V5.9.761 dump showed the loop was actually
                // healthy (slow due to SolanaWallet.rpc back-pressure)
                // and only LOOKED dead because BOT_LOOP_TICK is emitted
                // ONCE per cycle and a slow cycle can legitimately take
                // 60‚Äì99s. The result: 104 spurious rescues, scope death,
                // GlobalScope band-aid that masked the cause.
                //
                // New rules (per EMERGENT spec):
                //   1. Track lastProgressAtMs from MULTIPLE phase markers,
                //      not just BOT_LOOP_TICK. A cycle that crosses
                //      PRE_SUPERVISOR / SUPERVISOR / POST_SUPERVISOR /
                //      EXIT_SWEEP / CYCLE_EXIT is making progress.
                //   2. Rescue only fires if:
                //        a) bot supposed to be running AND
                //        b) (active job is null/cancelled/completed) OR
                //           (progress stalled > rescueProgressGraceMs AND
                //            currentPhase is NOT in activePhaseSet)
                //   3. If the loop is slow but progressing ‚Üí HEARTBEAT_OK
                //   4. If stalled but inside an active phase ‚Üí
                //      HEARTBEAT_RESCUE_SUPPRESSED_ACTIVE_PHASE
                //   5. If stalled in idle phase but job is still active ‚Üí
                //      HEARTBEAT_SLOW_NO_RESCUE (DO NOT cancel)
                //   6. If job is genuinely dead ‚Üí relaunch on SERVICE scope
                //      with synchronized(loopJobLock) CAS guard.
                //      No GlobalScope. No ACTION_START intent fallback.
                try {
                    val now = System.currentTimeMillis()
                    val sinceLastTickMs = now - lastBotLoopTickMs
                    val progressGapMs = now - lastProgressAtMs
                    val running = status.running
                    val lj = loopJob
                    val active = lj?.isActive == true
                    val phase = currentPhase
                    val phaseIsActive = phase in activePhaseSet

                    try { com.lifecyclebot.engine.truth.SlowCycleDiagnostic6437.sampleIfWedged7289(now) } catch (_: Throwable) {}
                    ForensicLogger.lifecycle(
                        "LOOP_HEARTBEAT_ALARM",
                        "sinceLastTickSec=${sinceLastTickMs / 1000} progressGapSec=${progressGapMs / 1000} running=$running loopActive=$active phase=$phase"
                    )

                    when {
                        // Bot off ‚Äî nothing to do.
                        !running -> { /* fall through to re-arm */ }

                        // Job dead ‚Üí genuine rescue case (race-checked CAS below).
                        !active -> {
                            ErrorLogger.warn(
                                "BotService",
                                "ü©∫ LOOP_HEARTBEAT(alarm): job is dead/inactive ‚Äî relaunching via service scope. progressGap=${progressGapMs / 1000}s phase=$phase"
                            )
                            ForensicLogger.lifecycle(
                                "LOOP_HEARTBEAT_RESCUE",
                                "reason=job_inactive silentSec=${sinceLastTickMs / 1000} progressGapSec=${progressGapMs / 1000} phase=$phase"
                            )
                            performServiceScopeRescue(lj, phase, progressGapMs)
                        }

                        // Job alive, progress fresh ‚Üí all good.
                        progressGapMs < rescueProgressGraceMs -> {
                            ForensicLogger.lifecycle(
                                "HEARTBEAT_OK",
                                "progressGapSec=${progressGapMs / 1000} phase=$phase active=true"
                            )
                        }

                        // V5.9.914 ‚Äî HARD UPPER BOUND for active-phase suppression.
                        //
                        // Operator dump 2026-05-18 21:00:59 showed
                        // progressGapSec=1920 (32 min) with phase=SUPERVISOR
                        // being suppressed forever. Memory rule #87.5
                        // ("safety gates that EXIST must FIRE") + #87.11
                        // ("exit safety must NOT depend on scanner throughput")
                        // demand a hard ceiling.
                        //
                        // V5.9.936 ‚Äî TIGHTENED FURTHER to 2min (was 5min in V5.9.935,
                        // 10min in V5.9.914). Operator directive: "10 minutes
                        // is way too long, 2 mins."
                        //
                        // The original 10-min was set when supervisor had NO
                        // inner progress ticker, so a legitimate chunk-of-500
                        // run could plausibly take 8+ min before refreshing.
                        // With the V5.9.935 inner ticker (now 10s, see below)
                        // refreshing markProgress every 10s while supervisor
                        // is alive, 2min is plenty of headroom and any longer
                        // gap IS genuinely wedged.
                        //
                        // Math: ticker fires every 10s ‚Üí 12 refreshes in 2min.
                        // For the ceiling to fire, all 12 of those refreshes
                        // would have to fail to register, which means the
                        // supervisor coroutine itself is dead (not just slow).
                        // V5.0.6544 ‚Äî Job.isActive is not proof of liveness. A
                        // running coroutine with no phase beacon for 120s is a
                        // stalled worker regardless of its current phase.
                        progressGapMs >= 120_000L -> {
                            ErrorLogger.warn(
                                "BotService",
                                "ü©∫ LOOP_HEARTBEAT(alarm): FORCED RESCUE ‚Äî progress stalled ${progressGapMs / 1000}s in active phase=$phase (past 2-min ceiling, V5.9.936 with 10s inner ticker)"
                            )
                            ForensicLogger.lifecycle(
                                "HEARTBEAT_RESCUE_PROGRESS_TIMEOUT_6544",
                                "progressGapSec=${progressGapMs / 1000} phase=$phase activePhase=$phaseIsActive ceilingMs=120000"
                            )
                            // V5.9.935 ‚Äî track consecutive same-phase rescues.
                            // If we rescue twice in <120s on the same phase, the
                            // restart isn't fixing anything; auto-stop so UI matches reality.
                            val nowMs = System.currentTimeMillis()
                            val sincePrevRescueMs = nowMs - lastRescueMs
                            if (lastRescuePhase == phase && sincePrevRescueMs in 0..120_000L) {
                                consecutiveSamePhaseRescues++
                            } else {
                                consecutiveSamePhaseRescues = 1
                            }
                            lastRescueMs = nowMs
                            lastRescuePhase = phase

                            if (consecutiveSamePhaseRescues >= 2) {
                                // V5.9.1006 ‚Äî DO NOT SELF-STOP.
                                // The operator's snapshot shows the bot can look stalled in
                                // POST_SUPERVISOR while scanner/intake/exit ticks are still alive.
                                // This branch was literally flipping status.running=false and
                                // cancelling loopJob after two same-phase rescues, creating the
                                // "bot stops itself" failure. A watchdog may rescue/relaunch;
                                // it must never become an autonomous STOP button.
                                ErrorLogger.error(
                                    "BotService",
                                    "üõü BOT REDEADLOCK ‚Äî same phase=$phase $consecutiveSamePhaseRescues times within 120s. Forcing rescue; NOT auto-stopping."
                                )
                                ForensicLogger.lifecycle(
                                    "BOT_REDEADLOCK_RESCUE_NO_AUTOSTOP",
                                    "phase=$phase consecutiveRescues=$consecutiveSamePhaseRescues sincePrevSec=${sincePrevRescueMs/1000} running=${status.running}"
                                )
                                try { addLog("üõü Loop wedged in $phase ‚Äî forcing rescue, bot remains running") } catch (_: Throwable) {}
                                consecutiveSamePhaseRescues = 0
                                performServiceScopeRescue(lj, phase, progressGapMs)
                            } else {
                                performServiceScopeRescue(lj, phase, progressGapMs)
                            }
                        }

                        // Job alive, progress stalled, BUT inside a critical
                        // long-running phase (SUPERVISOR/EXIT_SWEEP/etc.)
                        // AND still within the 10-min ceiling:
                        // suppress rescue, the loop is doing legitimate work.
                        phaseIsActive -> {
                            ErrorLogger.warn(
                                "BotService",
                                "ü©∫ LOOP_HEARTBEAT(alarm): SUPPRESSED ‚Äî progress stalled ${progressGapMs / 1000}s but phase=$phase is in active set (under 10-min ceiling)"
                            )
                            ForensicLogger.lifecycle(
                                "HEARTBEAT_RESCUE_SUPPRESSED_ACTIVE_PHASE",
                                "progressGapSec=${progressGapMs / 1000} phase=$phase"
                            )
                        }

                        // V5.9.919 ‚Äî IDLE/UNKNOWN PHASE CEILING.
                        // Operator V5.9.916 dump showed phase=RESCUE_LAUNCHING
                        // stuck for 242s+ with HEARTBEAT_SLOW_NO_RESCUE
                        // logged every alarm ‚Äî i.e. the rescue's own coroutine
                        // never reached its first markProgress() to advance
                        // the phase out of RESCUE_LAUNCHING. The bot is dead
                        // but heartbeat refuses to nuke it because the job
                        // object is still .isActive=true (queued, never ran).
                        //
                        // 5-min ceiling for non-active phases. If we've been
                        // sitting in IDLE / RESCUE_LAUNCHING / unknown phase
                        // for 5min with no markProgress, the coroutine is
                        // wedged ‚Üí force rescue. Lower than the 10-min
                        // active-phase ceiling because IDLE / RESCUE_LAUNCHING
                        // doing 5min of legitimate work is nonsensical.
                        // V5.9.936 ‚Äî idle/unknown phase ceiling also tightened
                        // 5min ‚Üí 2min. The bot has no business sitting in
                        // RESCUE_LAUNCHING / IDLE / unknown for more than 2 min.
                        progressGapMs >= 120_000L -> {
                            ErrorLogger.warn(
                                "BotService",
                                "ü©∫ LOOP_HEARTBEAT(alarm): FORCED RESCUE ‚Äî progress stalled ${progressGapMs / 1000}s in idle/unknown phase=$phase (past 2-min ceiling, V5.9.936)"
                            )
                            ForensicLogger.lifecycle(
                                "HEARTBEAT_RESCUE_IDLE_PHASE_TIMEOUT",
                                "progressGapSec=${progressGapMs / 1000} phase=$phase ceilingMs=300000"
                            )
                            if (now - lastRescueMs < LOOP_RESCUE_MIN_INTERVAL_MS && active && progressGapMs < LOOP_RESCUE_FORCE_STALE_MS) {
                                ForensicLogger.lifecycle(
                                    "HEARTBEAT_RESCUE_DEBOUNCED_ACTIVE_JOB",
                                    "progressGapSec=${progressGapMs / 1000} phase=$phase sinceLastRescueSec=${(now - lastRescueMs) / 1000}"
                                )
                            } else {
                                performServiceScopeRescue(lj, phase, progressGapMs)
                            }
                        }
                        // Job alive, progress stalled, NOT in a known
                        // active phase, but under the 5-min ceiling.
                        // Log loudly ‚Äî the job will either resume on its own
                        // or trip the ceiling above.
                        else -> {
                            ErrorLogger.warn(
                                "BotService",
                                "ü©∫ LOOP_HEARTBEAT(alarm): SLOW_NO_RESCUE ‚Äî progress stalled ${progressGapMs / 1000}s phase=$phase but job still active"
                            )
                            addLog("‚ö†Ô∏è Loop slow (${progressGapMs / 1000}s no progress, phase=$phase) ‚Äî not cancelling")
                            ForensicLogger.lifecycle(
                                "HEARTBEAT_SLOW_NO_RESCUE",
                                "progressGapSec=${progressGapMs / 1000} phase=$phase active=true"
                            )
                        }
                    }

                    // Re-arm next alarm so the chain keeps going. Only re-arm
                    // while the bot is supposed to be running ‚Äî otherwise the
                    // alarm cancels itself naturally on user Stop via
                    // cancelLoopHeartbeatAlarm().
                    if (running) scheduleLoopHeartbeatAlarm()
                } catch (e: Throwable) {
                    ErrorLogger.warn("BotService", "LOOP_HEARTBEAT alarm handler crashed: ${e.message}")
                }
            }
        }
        // V5.9.707 ‚Äî Reverted START_NOT_STICKY back to START_STICKY now that the
        // manual-stop latch (KEY_MANUAL_STOP_REQUESTED) guards against random restarts.
        //
        // The V5.9.330 rationale was: Journal OOM killed process ‚Üí START_STICKY
        // restarted bot even when user had stopped it. That is now safe because:
        //   a) The manual-stop latch blocks any non-user-requested start.
        //   b) The null-intent branch below checks wasRunning && !manualStop before
        //      calling startBot() ‚Äî so a system-kill resurrection only fires when
        //      the user genuinely had the bot running.
        //
        // START_STICKY: OS auto-restarts service with null intent after system kill.
        // The null-intent handler below uses the same wasRunning/manualStop guards.
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        // V5.0.9465 ‚Äî a destroyed service cannot retain the normal retry callback or clear its replacement's callback.
        if (instance === this) com.lifecyclebot.engine.sell.NoSignatureLease8315.normalRetry9465 = null
        com.lifecyclebot.engine.truth.TradeTape8100.setOnExecutedTrade(null)
        super.onDestroy()
        cancelShadowEvidenceTicks8372("onDestroy")
        // V5.0.6431 ¬ßK ‚Äî stop the independent reconciler scheduler.
        try { com.lifecyclebot.engine.truth.IndependentReconcilerScheduler6431.stop() } catch (_: Throwable) {}
        // V5.0.7731 ‚Äî the forward-label table survives the restart.
        ShutdownFlush8327.bounded8327("FWD_LABELS") { com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.persistNow7731() }  // V5.0.8327 ‚Äî main waits <= 250 ms
        // V5.0.7930 ‚Äî and the Cortex, playbook, exit and timing books (were lost between periodic saves).
        try { com.lifecyclebot.engine.cortex.Cortex7885.persistNow7930() } catch (_: Throwable) {}
        ErrorLogger.warn("BotService", "onDestroy() called - service being destroyed")
        serviceForegroundActive6487 = false
        try { com.lifecyclebot.engine.truth.BackgroundTradingAuthority6469.setRuntimeActive(false, "BotService.onDestroy6487") } catch (_: Throwable) {}

        // V5.9.438 ‚Äî flush outcome-learning trackers so nothing is lost on shutdown.
        try { LearningPersistence.saveAll() } catch (_: Exception) {}

        // V5.9.1473 ‚Äî operator: "updates wipe held tokens and the treasury balance."
        // Positions are already force-saved below; the treasury was the missing
        // piece ‚Äî onDestroy never persisted it, so a system kill (APK update,
        // OOM, Doze) lost every gain since the last 5s-throttled autoSave.
        // Save it unconditionally here, before any restart/branch logic, so it
        // is durable in the ~5s SIGKILL window. Cheap + idempotent.
        try { TreasuryManager.save(applicationContext) } catch (_: Exception) {}

        // V5.9.948 ‚Äî TokenMetaCache shutdown checkpoint. Cheap + idempotent.
        try {
            val flushed = com.lifecyclebot.engine.TokenMetaCache
                .get(applicationContext).flushNow()
            ErrorLogger.info("BotService", "TokenMetaCache shutdown flushed=$flushed dirty rows")
        } catch (_: Throwable) { /* shutdown best-effort */ }
        
        // V5.9.673 ‚Äî DO NOT attempt to liquidate positions on a SYSTEM-INITIATED
        // destroy. The V5.9.661 mandate ("every stop MUST close all positions")
        // was meant for USER-INITIATED stops (which run through stopBot() and
        // already close positions there before destroy fires). When Android
        // kills us for OOM / Doze / battery / ANR reasons, we have ~5 seconds
        // before SIGKILL ‚Äî far less than the 10-30s a Jupiter swap needs.
        // Attempting the swap here usually:
        //   1. Fails because the process dies mid-swap.
        //   2. WORSE: mutates position.isOpen = false locally before the swap
        //      lands, so the AlarmManager-scheduled restart sees no open
        //      position even though the tokens are still on-chain ‚Üí ORPHAN.
        // Operator confirmed RMG buy (+353% gain, 436195 tokens) became
        // invisible to the bot after one such kill-restart cycle. New
        // behaviour: persist position state durably so the restart's
        // PositionPersistence.restorePositions + StartupReconciler chain can
        // re-adopt the position from on-chain truth on next boot.
        val onDestroyHeldCount = heldPositionCountForRescue()
        val onDestroyWasRunning = try {
            getSharedPreferences(RUNTIME_PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_WAS_RUNNING_BEFORE_SHUTDOWN, false)
        } catch (_: Throwable) { false }
        if ((status.running || onDestroyHeldCount > 0 || onDestroyWasRunning) && !isManualStopRequested(applicationContext) && !persistenceFinalizedByStop) {
            try {
                val tokensCopy = synchronized(status.tokens) { status.tokens.toMap() }
                val openCount = maxOf(tokensCopy.values.count { it.position.isOpen }, onDestroyHeldCount)
                ErrorLogger.warn("BotService",
                    "onDestroy: SYSTEM-INITIATED destroy (not manual stop). " +
                    "$openCount open position(s) ‚Äî persisting to disk for restart recovery. " +
                    "NOT attempting close (would orphan positions due to 5s SIGKILL window).")
                // Force-save so the 30s rate-limiter in saveAllPositions does
                // not skip this critical pre-death flush.
                PositionPersistence.saveAllPositions(tokensCopy, force = true)
                ForensicLogger.lifecycle(
                    "ONDESTROY_SYSTEM_KILL",
                    "openCount=$openCount persisted=true closeAttempted=false"
                )
            } catch (e: Exception) {
                ErrorLogger.error("BotService",
                    "onDestroy: Could not persist positions before system kill: ${e.message}", e)
            }

            // Schedule a restart
            // V5.9.674 ‚Äî DUAL-ALARM restart to defeat Android Doze throttling.
            // setExactAndAllowWhileIdle is rate-limited to ~9 MINUTES while
            // the device is in Doze (operator observed exactly that: bot
            // killed, restart deferred ~10 minutes). setAlarmClock bypasses
            // Doze rate-limiting because it is treated as a user-facing alarm.
            // Schedule BOTH:
            //   ‚Ä¢ request code 2: 1s setExactAndAllowWhileIdle (best-effort
            //     fast path when not in Doze)
            //   ‚Ä¢ request code 5: 5s setAlarmClock (Doze-bypass guarantee)
            // This matches onTaskRemoved's two-layer pattern.
            //
            // V5.9.1081 ‚Äî DEDUPE + manual-stop guard. The persistence calls
            // BELOW (EdgeLearning, positions, EntryIntelligence, ExitIntelligence)
            // MUST always run ‚Äî only skip the alarm-scheduling block when the
            // operator has manually stopped.
            val manualStopOnDestroy = try {
                getSharedPreferences(RUNTIME_PREFS, Context.MODE_PRIVATE)
                    .getBoolean(KEY_MANUAL_STOP_REQUESTED, false)
            } catch (_: Throwable) { false }
            if (manualStopOnDestroy) {
                try { ForensicLogger.lifecycle("CRASH_RECOVERY_RESTART_SKIPPED_MANUAL_STOP", "site=onDestroy") } catch (_: Throwable) {}
                ErrorLogger.warn("BotService", "onDestroy: skipping restart ‚Äî manual stop latch active")
            } else {
                cancelAllRestartAlarms()
                try { ForensicLogger.lifecycle("CRASH_RECOVERY_DUPLICATE_CANCELLED", "site=onDestroy") } catch (_: Throwable) {}
                ErrorLogger.warn("BotService", "Bot was running - scheduling DUAL restart alarms (1s + 5s AlarmClock backup)")
                val restartIntent = Intent(applicationContext, BotService::class.java).apply {
                    action = ACTION_START
                }
            val am = getSystemService(android.app.AlarmManager::class.java)

            // Fast-path: 1s setExactAndAllowWhileIdle (works when not Doze)
            val piFast = android.app.PendingIntent.getService(
                this, 2, restartIntent,
                android.app.PendingIntent.FLAG_ONE_SHOT or android.app.PendingIntent.FLAG_IMMUTABLE
            )
            am?.setExactAndAllowWhileIdle(
                android.app.AlarmManager.RTC_WAKEUP,
                System.currentTimeMillis() + 1_000,
                piFast
            )

            // Doze-bypass backup: 5s setAlarmClock ‚Äî fires within seconds
            // even during deep Doze. The fast-path's FLAG_ONE_SHOT means it
            // self-clears once delivered, so if it fires before this backup
            // the backup will land on an already-running service (handled
            // gracefully by the keep-alive branch in onStartCommand at L1142).
            try {
                val piBackup = android.app.PendingIntent.getService(
                    this, 5, restartIntent,
                    android.app.PendingIntent.FLAG_ONE_SHOT or android.app.PendingIntent.FLAG_IMMUTABLE
                )
                val showPi = android.app.PendingIntent.getActivity(
                    this, 6, Intent(applicationContext, com.lifecyclebot.ui.MainActivity::class.java),
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
                )
                am?.setAlarmClock(
                    android.app.AlarmManager.AlarmClockInfo(System.currentTimeMillis() + 5_000, showPi),
                    piBackup
                )
            } catch (e: Exception) {
                ErrorLogger.warn("BotService", "onDestroy: AlarmClock backup failed: ${e.message}")
            }
            try { ForensicLogger.lifecycle("CRASH_RECOVERY_RESTART_SCHEDULED_ONCE", "site=onDestroy rc=2+5") } catch (_: Throwable) {}
            } // V5.9.1081 ‚Äî closing the else branch of manualStopOnDestroy
        }
        
        // Save EdgeLearning thresholds before shutdown
        try {
            val edgeLearningPrefs = getSharedPreferences("edge_learning", android.content.Context.MODE_PRIVATE)
            EdgeLearning.saveToPrefs(edgeLearningPrefs)
            ErrorLogger.info("BotService", "üíæ EdgeLearning saved before destroy")
        } catch (e: Exception) {
            ErrorLogger.error("BotService", "Failed to save EdgeLearning: ${e.message}", e)
        }
        
        // V5.6.9: Save open positions before shutdown for crash recovery.
        // V5.0.3789 ‚Äî but NEVER re-save after a manual stop already finalized
        // persistence (PositionPersistence.clear()). Re-saving stale pre-clear
        // status.tokens here was the root of the stop/restart ledger drift.
        if (!persistenceFinalizedByStop && !isManualStopRequested(applicationContext)) {
            try {
                val tokensCopy = synchronized(status.tokens) { status.tokens.toMap() }
                PositionPersistence.saveAllPositions(tokensCopy, force = true)
                val savedCount = PositionPersistence.getPersistedCount()
                ErrorLogger.info("BotService", "üíæ Position Persistence: Saved $savedCount positions before destroy")
            } catch (e: Exception) {
                ErrorLogger.error("BotService", "Failed to save positions: ${e.message}", e)
            }
        } else {
            try { ForensicLogger.lifecycle("ONDESTROY_SAVE_SUPPRESSED", "reason=PERSISTENCE_FINALIZED_BY_STOP finalizedByStop=$persistenceFinalizedByStop manualStop=${isManualStopRequested(applicationContext)}") } catch (_: Throwable) {}
        }
        
        // Save Entry Intelligence AI before shutdown
        try {
            val entryAiPrefs = getSharedPreferences("entry_intelligence", android.content.Context.MODE_PRIVATE)
            EntryIntelligence.saveToPrefs(entryAiPrefs)
            ErrorLogger.info("BotService", "üíæ EntryIntelligence saved before destroy")
        } catch (e: Exception) {
            ErrorLogger.error("BotService", "Failed to save EntryIntelligence: ${e.message}", e)
        }
        
        // Save Exit Intelligence AI before shutdown
        try {
            val exitAiPrefs = getSharedPreferences("exit_intelligence", android.content.Context.MODE_PRIVATE)
            ExitIntelligence.saveToPrefs(exitAiPrefs)
            ErrorLogger.info("BotService", "üíæ ExitIntelligence saved before destroy")
        } catch (e: Exception) {
            ErrorLogger.error("BotService", "Failed to save ExitIntelligence: ${e.message}", e)
        }
        
        // ‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê
        // SAVE NEW AI LAYERS BEFORE SHUTDOWN
        // ‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê‚ïê
        
        // Save WhaleTrackerAI
        try {
            val whaleAiPrefs = getSharedPreferences("whale_tracker_ai", android.content.Context.MODE_PRIVATE)
            whaleAiPrefs.edit().putString("data", WhaleTrackerAI.saveToJson().toString()).apply()
            ErrorLogger.info("BotService", "üíæ WhaleTrackerAI saved before destroy")
        } catch (e: Exception) {
            ErrorLogger.error("BotService", "Failed to save WhaleTrackerAI: ${e.message}", e)
        }
        
        // Save MarketRegimeAI
        try {
            val regimeAiPrefs = getSharedPreferences("market_regime_ai", android.content.Context.MODE_PRIVATE)
            regimeAiPrefs.edit().putString("data", MarketRegimeAI.saveToJson().toString()).apply()
            ErrorLogger.info("BotService", "üíæ MarketRegimeAI saved before destroy")
        } catch (e: Exception) {
            ErrorLogger.error("BotService", "Failed to save MarketRegimeAI: ${e.message}", e)
        }
        
        // Save MomentumPredictorAI
        try {
            val momentumAiPrefs = getSharedPreferences("momentum_predictor_ai", android.content.Context.MODE_PRIVATE)
            momentumAiPrefs.edit().putString("data", MomentumPredictorAI.saveToJson().toString()).apply()
            ErrorLogger.info("BotService", "üíæ MomentumPredictorAI saved before destroy")
        } catch (e: Exception) {
            ErrorLogger.error("BotService", "Failed to save MomentumPredictorAI: ${e.message}", e)
        }
        
        // Save NarrativeDetectorAI
        try {
            val narrativeAiPrefs = getSharedPreferences("narrative_detector_ai", android.content.Context.MODE_PRIVATE)
            narrativeAiPrefs.edit().putString("data", NarrativeDetectorAI.saveToJson().toString()).apply()
            ErrorLogger.info("BotService", "üíæ NarrativeDetectorAI saved before destroy")
        } catch (e: Exception) {
            ErrorLogger.error("BotService", "Failed to save NarrativeDetectorAI: ${e.message}", e)
        }
        
        // Save TimeOptimizationAI
        try {
            val timeAiPrefs = getSharedPreferences("time_optimization_ai", android.content.Context.MODE_PRIVATE)
            timeAiPrefs.edit().putString("data", TimeOptimizationAI.saveToJson().toString()).apply()
            ErrorLogger.info("BotService", "üíæ TimeOptimizationAI saved before destroy")
        } catch (e: Exception) {
            ErrorLogger.error("BotService", "Failed to save TimeOptimizationAI: ${e.message}", e)
        }
        
        // Save LiquidityDepthAI
        try {
            val liqAiPrefs = getSharedPreferences("liquidity_depth_ai", android.content.Context.MODE_PRIVATE)
            liqAiPrefs.edit().putString("data", LiquidityDepthAI.saveToJson().toString()).apply()
            ErrorLogger.info("BotService", "üíæ LiquidityDepthAI saved before destroy")
        } catch (e: Exception) {
            ErrorLogger.error("BotService", "Failed to save LiquidityDepthAI: ${e.message}", e)
        }
        
        // Save AICrossTalk
        try {
            val crossTalkPrefs = getSharedPreferences("ai_crosstalk", android.content.Context.MODE_PRIVATE)
            crossTalkPrefs.edit().putString("data", AICrossTalk.saveToJson().toString()).apply()
            ErrorLogger.info("BotService", "üíæ AICrossTalk saved before destroy")
        } catch (e: Exception) {
            ErrorLogger.error("BotService", "Failed to save AICrossTalk: ${e.message}", e)
        }
        
        // V5.7: Save PerpsTraderAI
        try {
            com.lifecyclebot.perps.PerpsTraderAI.save(force = true)
            ErrorLogger.info("BotService", "üíæ PerpsTraderAI saved before destroy")
        } catch (e: Exception) {
            ErrorLogger.error("BotService", "Failed to save PerpsTraderAI: ${e.message}", e)
        }
        
        // V5.7: Save PerpsLearningBridge
        try {
            com.lifecyclebot.perps.PerpsLearningBridge.save()
            ErrorLogger.info("BotService", "üíæ PerpsLearningBridge saved before destroy")
        } catch (e: Exception) {
            ErrorLogger.error("BotService", "Failed to save PerpsLearningBridge: ${e.message}", e)
        }
        
        // V5.7.3: Stop PerpsExecutionEngine
        try {
            com.lifecyclebot.perps.PerpsExecutionEngine.stop()
            ErrorLogger.info("BotService", "‚ö° PerpsExecutionEngine stopped")
        } catch (e: Exception) {
            ErrorLogger.error("BotService", "PerpsExecutionEngine stop error: ${e.message}", e)
        }
        
        // V5.7.5: Stop TokenizedStockTrader
        try {
            com.lifecyclebot.perps.TokenizedStockTrader.stop()
            ErrorLogger.info("BotService", "üìà TokenizedStockTrader stopped")
        } catch (e: Exception) {
            ErrorLogger.error("BotService", "TokenizedStockTrader stop error: ${e.message}", e)
        }
        
        // V5.7.3: Stop PerpsAutoReplayLearner
        try {
            com.lifecyclebot.perps.PerpsAutoReplayLearner.stop()
            ErrorLogger.info("BotService", "üé¨ PerpsAutoReplayLearner stopped")
        } catch (e: Exception) {
            ErrorLogger.error("BotService", "PerpsAutoReplayLearner stop error: ${e.message}", e)
        }
        
        // V5.7.3: Stop Network Signal Auto-Buyer
        try {
            com.lifecyclebot.perps.NetworkSignalAutoBuyer.stop()
            ErrorLogger.info("BotService", "üì° NetworkSignalAutoBuyer stopped")
        } catch (e: Exception) {
            ErrorLogger.debug("BotService", "NetworkSignalAutoBuyer stop error: ${e.message}")
        }

        // V5.9.357: Stop Macro Pollers
        try { MacroPollers.stop() } catch (_: Exception) {}
        
        // Shutdown CollectiveLearning
        try {
            com.lifecyclebot.collective.CollectiveLearning.shutdown()
            ErrorLogger.info("BotService", "üåê CollectiveLearning shutdown")
        } catch (e: Exception) {
            ErrorLogger.debug("BotService", "CollectiveLearning shutdown error: ${e.message}")
        }
        
        // Shutdown V3 Engine
        try {
            com.lifecyclebot.v3.V3EngineManager.shutdown()
            ErrorLogger.info("BotService", "‚ö° V3 Engine shutdown")
        } catch (e: Exception) {
            ErrorLogger.debug("BotService", "V3 Engine shutdown error: ${e.message}")
        }
        
        // Shutdown V3 Shadow Learning Engine
        try {
            com.lifecyclebot.v3.learning.ShadowLearningEngine.stop()
            ErrorLogger.info("BotService", "üåë V3 ShadowLearning shutdown")
        } catch (e: Exception) {
            ErrorLogger.debug("BotService", "V3 ShadowLearning shutdown error: ${e.message}")
        }
        
        serviceJob6647.cancel()
        try { HotExitWatchdog8418.stop8418() } catch (_: Throwable) {}
        try { acceptanceWindowFuture6668?.cancel(false) } catch (_: Throwable) {}
        acceptanceWindowFuture6668 = null
        try { acceptanceWindowExecutor6668.shutdownNow() } catch (_: Throwable) {}
        try { exitDispatcher6647.close() } catch (_: Throwable) {}
        try { exitWorkerDispatcher6647.close() } catch (_: Throwable) {}
        try { supervisorDispatcher6647.close() } catch (_: Throwable) {}
        try { serviceDispatcher6647.close() } catch (_: Throwable) {}
        try { exitExecutor6647.shutdownNow() } catch (_: Throwable) {}
        try { exitWorkerExecutor6647.shutdownNow() } catch (_: Throwable) {}
        try { supervisorExecutor6647.shutdownNow() } catch (_: Throwable) {}
        try { entryHydrationExecutor8418.shutdownNow() } catch (_: Throwable) {}
        try { serviceExecutor6647.shutdownNow() } catch (_: Throwable) {}
        try { botLoopExecutor.shutdownNow() } catch (_: Throwable) {}
    }

    /**
     * Called when user swipes the app from the recent apps list.
     * Schedules a restart via a pending intent so the foreground service
     * resumes automatically rather than dying silently.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        ErrorLogger.warn("BotService", "onTaskRemoved() called - app swiped from recents, running=${status.running}")

        // V5.9.1473 ‚Äî persist treasury + learning on task removal too (mirrors
        // onDestroy). Swiping from recents / OEM task-kill is another path that
        // previously dropped treasury gains.
        try { TreasuryManager.save(applicationContext) } catch (_: Exception) {}
        try { LearningPersistence.saveAll() } catch (_: Exception) {}
        
        val taskRemovedHeldCount = heldPositionCountForRescue()
        val taskRemovedWasRunning = try {
            getSharedPreferences(RUNTIME_PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_WAS_RUNNING_BEFORE_SHUTDOWN, false)
        } catch (_: Throwable) { false }
        if ((status.running || taskRemovedHeldCount > 0 || taskRemovedWasRunning) && !isManualStopRequested(applicationContext)) {
            try { ForensicLogger.lifecycle("TASK_REMOVED_STRANDED_POSITION_RESCUE", "statusRunning=${status.running} held=$taskRemovedHeldCount wasRunning=$taskRemovedWasRunning") } catch (_: Throwable) {}
            // V5.9.1081 ‚Äî DEDUPE: cancel any prior pending restart alarms first
            // so onTaskRemoved cannot stack a second pair on top of an existing
            // onDestroy-armed pair.
            cancelAllRestartAlarms()
            try { ForensicLogger.lifecycle("CRASH_RECOVERY_DUPLICATE_CANCELLED", "site=onTaskRemoved") } catch (_: Throwable) {}
            // V5.6.8: Multiple restart mechanisms for aggressive OEMs
            val restartIntent = Intent(applicationContext, BotService::class.java).apply {
                action = ACTION_START
            }
            val am = getSystemService(android.app.AlarmManager::class.java)
            
            // Immediate restart (1 second)
            val pi1 = android.app.PendingIntent.getService(
                this, 1, restartIntent,
                android.app.PendingIntent.FLAG_ONE_SHOT or android.app.PendingIntent.FLAG_IMMUTABLE
            )
            am?.setExactAndAllowWhileIdle(
                android.app.AlarmManager.RTC_WAKEUP,
                System.currentTimeMillis() + 1_000,
                pi1
            )
            
            // Backup restart (5 seconds) with AlarmClock for highest priority
            try {
                val pi2 = android.app.PendingIntent.getService(
                    this, 3, restartIntent,
                    android.app.PendingIntent.FLAG_€m˝”~õ ◊¨¢h≠µÁPëHã[€€ú⁄›ô—X⁄\⁄[€ãòõÿ⁄‘ôX\€€àŒàôô◊ÿÿ]][€àäBàùYBàH[ŸHò[ŸBàÀ»çKåçÃÃå»8†%[àUëHHôYù\ŸYë»ÿ\úöY\»⁄^ôT€€L€»BàÀ»úõÿôH⁄^ôHàò[òX⁄»ô[›»]]‹ö^ôYH””‹ô\à]àÀ»H‹[àÿ]H[àôYù\ŸY\»“VëW÷ëTìÀàò[YHHôYù\ÿ[àÀ»[ú›XYŸàô\‹⁄[ô»]\\»HõÿôKÇàò[ô‘ôYù\ŸY]ôMÃÃå»HXŸôÀú\\ì[ŸH	âà[€€ú⁄›ô—X⁄\⁄[€àOHù[	âÇà[[€€ú⁄›ô—X⁄\⁄[€ãòÿ[ë^X›]J
BàYà
ô‘ôYù\ŸY]ôMÃÃå»	âàYô“\‘›ùX›\ò[õÿ⁄ H¬àûH¬à\[[ôRX[€€X›‹ãõXô[[ò àìS””î“’—ë◊‘ëQïT—QÕÃÃå◊»à
»
[€€ú⁄›ô—X⁄\⁄[€èÀòõÿ⁄‘ôX\€€àŒàïSí”ì’”àäKú›Xú›ö[ô–ôYõ‹ôJ	Œâ KùZŸJ
Kà
BàHÿ]⁄
Œàõ›ÿXõJHﬂBàBàYà
ô“\‘›ùX›\ò[õÿ⁄»ô‘ôYù\ŸY]ôMÃÃå H¬à\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãº'Ê™»ë»’ïP’TêSì–“»€àS””î“’à	›Àúﬁ[Xõ€H	€[€€ú⁄›ô—X⁄\⁄[€èÀòõÿ⁄‘ôX\€€àŒàõõ»ôX\€€àüHäBàôZôX›[€ï[[Y]ûKúôX€‹ô
ìS””î“’—ë»ã[€€ú⁄›ô—X⁄\⁄[€èÀòõÿ⁄‘ôX\€€àŒàôô◊ÿõÿ⁄»äBàH[ŸH¬ÇàÀ»ô\€€ôH[ôŸX[H^X›[€€ú⁄›⁄^ôHôYõ‹ôBàÀ»]]‹ö^ò][€é»›€ú›ôX[H^X›][€àô]\Ÿ\»]Çàò[YÿXﬁS[€€ú⁄›⁄^ôHH

Yà
ô‘ôYXŸY⁄^ôJBà
[€€ú⁄›ÿ€‹ôKú›YŸŸ\›Y⁄^ôT€€
àçJKò€Ÿ\òŸP]X\›
ŸôÀú€X[ù^T€€
Bà[ŸH[€€ú⁄›ÿ€‹ôKú›YŸŸ\›Y⁄^ôT€€
JKò€Ÿ\òŸP]X\›
åJBàÀ»çKåçÃÃÕH8†%[àTTàHõ€ã\›ùX›\ò[ë»ôYù\ÿ[[€¬àÀ»ÿ\úöY\»⁄^ôT€€L€»HçKéKçéLH[ã\⁄^ôHõÿôHŸ[ùàÀ»›]\»H””‹ô\à
S””î“’⁄^ôY^X›]XõOLàX⁄Ÿ]LàÀ»€àKåçÃÃÃ Kà\\àX\õúŒàHô\õ»ë»⁄^ôH€àHõÿôBàÀ»ZŸ\»H[ôI‹»›€à[ôYõÿôH⁄^ôKÇàò[\—YôôX›]ôT⁄^ôHH[€€ú⁄›ô—X⁄\⁄[€èÀú⁄^ôT€€àÀùZŸRYà»]àåYô‘ôYXŸY⁄^ôHXŸôÀú\\ì[ŸHBàŒàYÿXﬁS[€€ú⁄›⁄^ôKò€Ÿ\òŸR[äåK[€€ú⁄›ÿ€‹ôKú›YŸŸ\›Y⁄^ôT€€ò€Ÿ\òŸP]X\›
åJJBàÀ»çKåéà]]‹ö^ôHõ›Y⁄òYP]]‹ö^ô\Çàò[]]ô\›[HòYP]]‹ö^ô\ãò]]‹ö^ôJàô—X⁄\⁄[€çŒÕHH[€€ú⁄›ô—X⁄\⁄[€ã⁄Ÿ[î›]MŒÕHHÀàZ[ùHÀõZ[ùàﬁ[Xõ€HÀúﬁ[Xõ€àÿ€‹ôHH[€€ú⁄›ô—X⁄\⁄[€èÀôYôôX›]ôQ[ùûTÿ€‹ôMÕé»Œà[€€ú⁄›ÿ€‹ôKúÿ€‹ôKà€€ôöY[òŸHH[€€ú⁄›ô—X⁄\⁄[€èÀò€€ôöY[òŸHŒà[€€ú⁄›ÿ€‹ôKò€€ôöY[òŸKà]X[]HH[€€ú⁄›ô—X⁄\⁄[€èÀú]X[]HŒà[€€ú⁄›ÿ€‹ôKú‹XŸS[ŸKô\‹^Sò[YKà\‘\\ì[ŸHHŸôÀú\\ì[ŸKàô\]Y\›Yõ€⁄»HòYP]]‹ö^ô\ãë^X›][€êõ€⁄ÀìS””î“’àùYÿ⁄X⁄‘ÿ€‹ôHHÀúÿYô]KúùYÿ⁄X⁄‘ÿ€‹ôKà\]ZY]HHÀõ\›\]ZY]U\ŸàôTô\€€ôY⁄^ôT€€H[€€ú⁄›ô—X⁄\⁄[€èÀú⁄^ôT€€Œà\—YôôX›]ôT⁄^ôKà
BààYà
X]]ô\›[ö\—^X›]XõJ
JH¬à\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHãº'Ê†”S””î“’H	›Àúﬁ[Xõ€HUU—SíQQ	ÿ]]ô\›[úôX\€€üHäBàH[ŸH¬àò[[€€ú⁄›][\YH]]ô\›[ò][\Yàò[\—YôôX›]ôT⁄^ôHHô\]Z\ôSõ›ù[
]]ô\›[ô^X›][€í[ù[ùŒÕJKúô\€€ôY⁄^ôBàÀ»X‹]Z\ôHö[ò[^X›][€à\õZ]àÀ»çKéKçéLH8†%\Hë»õÿôHôYX›[€àYàë»\ÿY‹ôYYàÀ»çKéKåMMÕH8†%ÿô^Hë»ö[ò[⁄^ôH^X›H⁄[àô\Ÿ[ùÇàÀ»[€€ú⁄›ô]ö[›\€Hõ‹‹ŸYHÿ[Xúò]Y⁄^ôH»ëÀàÀ»[àôX€€\]Y]»›€à⁄^ôH›€ú›ôX[H[ôôY⁄\›\ôYàÀ»‹⁄][€ú»\⁄[ô»Hò]»›YŸŸ\›Y⁄^ôT€€à]ô]ô[ùYàÀ»H[ôK\€XﬁK‹›[H›\ôòXŸHúõ€HôZ[ô»ôYõX›Y[ÇàÀ»X›X[^‹›\ôKàò[òX⁄»ô\Ÿ\ùô\»YÿXﬁHôZ]ö[›\àYÇàÀ»ë»\úõ‹úÀÇàÀ»çKåçLç»8†%Yàë»^\›Àÿô^H]»ö[ò[⁄^ôH^X›KÇàÀ»Lçàÿ[àô\›‹ôHPUH€‹ôH]ôH⁄^ôHYù\à€ZX‹õÀ‹õÿôBàÀ»Ÿ[X[ùX‹»€€\ŸH]ô[›»€‹ôN»\»›€ú›ôX[H[ôHÿ\àÀ»]\›õ›⁄[[ùH€[\]òX⁄»»ò]»›YŸŸ\›Y⁄^ôT€€ÇàYà
ö[ò[^X›][€î\õZ]ùûPX‹]Z\ôQ^X›][€äàZ[ùHÀõZ[ùàﬁ[Xõ€HÀúﬁ[Xõ€à^Y\àHìS””î“’ãà⁄^ôT€€H\—YôôX›]ôT⁄^ôKà][\YH[€€ú⁄›][\Yàö[ò[]TôX⁄X⁄ŸYHùYKà\\ì[ŸHHŸôÀú\\ì[ŸKàùY‘ÿ€‹ôHHÀúÿYô]KúùYÿ⁄X⁄‘ÿ€‹ôKà\]ZY]U\ŸHÀõ\›\]ZY]U\ŸàÿYô]UY\àHÀúÿYô]KùY\ãõò[YKà\›ÿYô]P⁄X⁄”\»HÀõ\›ÿYô]P⁄X⁄Àà
JH¬àûH¬àò[€€X›]ôSXô[HYà
[€€ú⁄›ÿ€‹ôKö\–€€X›]ôPõ€‹›
Hà–””P’UëWHà[ŸHàÇàò[õÿôSõHYà
ô‘ôYXŸY⁄^ôJHà—ë◊‘ì–ëWHà[ŸHàÇàà\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãº'Ê†”S””î“’H	›Àúﬁ[Xõ€HSïñI€€X›]ôSXô[	õÿôSõà
¬àâ€[€€ú⁄›ÿ€‹ôKú‹XŸS[ŸKô[[⁄ö_H	€[€€ú⁄›ÿ€‹ôKú‹XŸS[ŸKô\‹^Sò[Y_Hà
¬àúÿ€‹ôOI€[€€ú⁄›ÿ€‹ôKúÿ€‹ô_H€€ôèI€[€€ú⁄›ÿ€‹ôKò€€ôöY[òŸKù“[ù

_IHà
¬àõXÿ\W		 Àõ\›Xÿ\ÃL
Kù“[ù

_R»à
¬àïI€[€€ú⁄›YôôX›]ôU›ù“[ù

_IH”I€[€€ú⁄›YôôX›]ôT€›ù“[ù

_IHäBààÀ»^X›]H[€€ú⁄›[ùûH8†%]ôH[ŸHù[ú»ôX[€ãX⁄Z[à›ÿ\àûH»€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]í[ù\ïòXŸNMNú›YŸJ]]ô\›[ô^X›][€í[ù[ùŒÕK[€€ú⁄›][\Y[€€ú⁄›ÿ€‹ôKö[ù\éMN
HHÿ]⁄
Œà^Ÿ\[€äHﬂBàò[[€€ú⁄›‹[ôYH^X›]‹ãõ[€€ú⁄›ù^Jà»HÀà⁄^ôT€€H\—YôôX›]ôT⁄^ôKàÿ[]€€HYôôX›]ôPò[[òŸKàÿ[]Hÿ[]à\‘\\àH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKîù[ù[YS[ŸP]]‹ö]Kö\‘\\ä
KÀ»çKéKåMMå»8†%ù[ù[YH]]‹ö]Kõ››[HŸô¬àÿ€‹ôHH[€€ú⁄›ÿ€‹ôKúÿ€‹ôKù—›XõJ
Kà‹XŸS[ŸQ[[⁄öHH[€€ú⁄›ÿ€‹ôKú‹XŸS[ŸKô[[⁄öKà‹XŸS[ŸSò[YHH[€€ú⁄›ÿ€‹ôKú‹XŸS[ŸKô\‹^Sò[YKàö[ò[]TôX⁄X⁄ŸYHùYKà][\YH[€€ú⁄›][\Yà
BàYà
[[€€ú⁄›‹[ôY
H¬à\úõ‹ìŸŸŸ\ãùÿ\õäêõ›Ÿ\ùöXŸHãìS””î“’	›Àúﬁ[Xõ€HïVW”ì’”‘SëQô[X\ŸH]]‹\õZ]»õ»[ôHôY⁄\›ò][€àäBàûH»õ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€JìSëW–ïVW”ì’”‘SëQ‘ëSPT—Qãõ[ôOSS””î“’ﬁ[Xõ€I›Àúﬁ[Xõ€HZ[ùI›ÀõZ[ùùZŸJL
_HäHHÿ]⁄
Œàõ›ÿXõJHﬂBàûH»[ôQ^X›][€ê€€‹ô[ò]‹ãúô[X\ŸRYîö[X\ûJÀõZ[ùìS””î“’ãêïVW”ì’”‘SëQäHHÿ]⁄
Œàõ›ÿXõJHﬂBàûH»ö[ò[^X›][€î\õZ]úô[X\ŸQ^X›][€äÀõZ[ù
HHÿ]⁄
Œàõ›ÿXõJHﬂBàûH»òYP]]‹ö^ô\ãúô[X\ŸT‹⁄][€äÀõZ[ùêïVW”ì’”‘SëQãòYP]]‹ö^ô\ãë^X›][€êõ€⁄ÀìS””î“’
HHÿ]⁄
Œàõ›ÿXõJHﬂBàô]\õÇàBÇàÀ»[ô[ô»›€ô\ú⁄\ÿ\úöY\»õ»][›Y‹ô\]Y\›Yö[ò\⁄\ÀàH^X›ö[ò[]Hÿ[òX⁄»ôYúô\⁄\»]Çàò[[€€ú⁄›[ùûNLÃåH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ìò]]ôQ[ùûTõ⁄ôX›[€éLÃåúôXY
À[€€ú⁄›][\Y
BàYà

Àú‹⁄][€ãú]U⁄Ÿ[ààåÀú‹⁄][€ãú[ô[ô’ô\öYûJH	âà[€€ú⁄›[ùûNLÃåOHù[
H¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKòY‹⁄][€äà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKì[€€ú⁄›‹⁄][€äàZ[ùHÀõZ[ùﬁ[Xõ€HÀúﬁ[Xõ€à[ùûTöXŸHH[€€ú⁄›[ùûNLÃåô[ùûTöXŸU\ŸŒà›XõKìòSãà[ùûT€€H[€€ú⁄›[ùûNLÃåúô[XZ[ö[ô–€‹›€€Œà›XõKìòSãà[ùûU[YHH[€€ú⁄›[ùûNLÃåô[ùûU[YS\ÀàZŸTõŸö]›H[€€ú⁄›YôôX›]ôU››‹‹‹‘›H[€€ú⁄›YôôX›]ôT€›àX\öŸ]ÿ\\ŸH[€€ú⁄›[ùûNLÃåôX⁄\⁄[€ìX\öŸ]ÿ\\ŸŒà›XõKìòSãà\]ZY]U\ŸH[€€ú⁄›[ùûNLÃåôX⁄\⁄[€ì\]ZY]U\ŸŒà›XõKìòSãà[ùûTÿ€‹ôHH[€€ú⁄›ÿ€‹ôKúÿ€‹ôKù—›XõJ
K‹XŸS[ŸHH[€€ú⁄›ÿ€‹ôKú‹XŸS[ŸKà\‘\\ì[ŸHH[€€ú⁄›[ùûNLÃåö\‘\\ã\–€€X›]ôU⁄[õô\àH[€€ú⁄›ÿ€‹ôKö\–€€X›]ôPõ€‹›à[ùûPù^Tô\‹›\ôT›H[€€ú⁄›[ùûNLÃåõÿúŸ\ùò][€äòù^Tò][»äKà[ùûPYŸSZ[ù]\»H[€€ú⁄›[ùûNLÃåõÿúŸ\ùò][€äù⁄Ÿ[êYŸHäKà[ùûR€\ê€›[ùH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ìò]]ôQ[ùûP€€ù^LÃåö€\ê€›[ù
[€€ú⁄›[ùûNLÃå
Kà[ùûU‹€\î›H[€€ú⁄›[ùûNLÃåõÿúŸ\ùò][€äö€\ê€€ò»äKà[ùûTùYÿ⁄X⁄‘ÿ€‹ôHH[€€ú⁄›[ùûNLÃåõÿúŸ\ùò][€äúùYÿ⁄X⁄»äKà[ùûR€\ë‹õ››ò]HH[€€ú⁄›[ùûNLÃåõÿúŸ\ùò][€äö€\ë‹õ››äKà[ùûUõ€[YU\ŸH[€€ú⁄›[ùûNLÃåõÿúŸ\ùò][€äùõ€[YLç\ŸäKà[ùûQ[XQò[î›]HH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]êY\]ôQ[ùûU⁄]ô\‹ŒLçÀô[XSò[YNLç [€€ú⁄›[ùûNLÃåõÿúŸ\ùò][€äô[XQò[àäJKà[ùûP€€ù^LÃåH[€€ú⁄›[ùûNLÃåà
Bà
Bà€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ìò]]ôQ[ùûTõ⁄ôX›[€éLÃåúôYúô\⁄ô\öYöYY
À[€€ú⁄›][\Y
BàYà
[€€ú⁄›[ùûNLÃåò€€ôö\õYY	âà[€€ú⁄›[ùûNLÃåôX⁄\⁄[€ìX\öŸ]ÿ\\ŸOHù[
Bà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì^Y\ïò[ú⁄][€ìX[òYŸ\ãúôY⁄\›\î‹⁄][€äàZ[ùHÀõZ[ùﬁ[Xõ€HÀúﬁ[Xõ€à^Y\àH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì^Y\ïò[ú⁄][€ìX[òYŸ\ãïòY[ô”^Y\ãìS””î“’à[ùûSXÿ\H[€€ú⁄›[ùûNLÃåôX⁄\⁄[€ìX\öŸ]ÿ\\Ÿà[ùûTöXŸHHô\]Z\ôSõ›ù[
[€€ú⁄›[ùûNLÃåô[ùûTöXŸU\Ÿ
Kà
BàBàYà
Àú‹⁄][€ãú]U⁄Ÿ[ààåÀú‹⁄][€ãú[ô[ô’ô\öYûHÀú‹⁄][€ãö\”‹[äBà€€KõYôXﬁX€Xõ›ùåÀïå—[ô⁄[ôSX[òYŸ\ãõ€î‹⁄][€ì‹[ôY
ÀõZ[ù
BÇàÀú‹⁄][€ãùòY[ô”[ŸHHìS””î“’…€[€€ú⁄›ÿ€‹ôKú‹XŸS[ŸKõò[Y_HÇàÀú‹⁄][€ãùòY[ô”[ŸQ[[⁄öHH[€€ú⁄›ÿ€‹ôKú‹XŸS[ŸKô[[⁄öBààYŸ â€[€€ú⁄›ÿ€‹ôKú‹XŸS[ŸKô[[⁄ö_HS””î“’ïVI€€X›]ôSXô[à	›Àúﬁ[Xõ€Hà
¬àâ€[€€ú⁄›ÿ€‹ôKú‹XŸS[ŸKô\‹^Sò[Y_Hà
¬àó		 Àõ\›Xÿ\ÃWÃ
Kù“[ù

_R»Xÿ\à
¬àúÿ€‹ôOI€[€€ú⁄›ÿ€‹ôKúÿ€‹ô_Hà
¬àâ€\—YôôX›]ôT⁄^ôKôõ]
 _H””
ò]œI€[€€ú⁄›ÿ€‹ôKú›YŸŸ\›Y⁄^ôT€€ôõ]
 _JHà
¬àâ⁄Yà
ŸôÀú\\ì[ŸJHîTTàà[ŸHìUëHüHãÀõZ[ù
BààHö[ò[H¬àö[ò[^X›][€î\õZ]úô[X\ŸQ^X›][€äÀõZ[ù
BàBàH[ŸH¬à\õZ]ôYù\ŸYX⁄Ÿ]ŒM
ìS””î“’ãÀúﬁ[Xõ€[€€ú⁄›][\Y
BàBàBàBàBàBàHÀ»€‹ŸHëÀ\ô\]Z\ôY[ŸHõÿ⁄»
[€€ú⁄›çKéKçé BàHÿ]⁄
[€€ë^à^Ÿ\[€äH¬à\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHãº'Ê†”S””î“’H	›Àúﬁ[Xõ€HTîì‘à	€[€€ë^õY\‹ÿYŸ_HäBàö[ò[^X›][€î\õZ]úô[X\ŸQ^X›][€äÀõZ[ù
BàBàBàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»Së[€€ú⁄›]ò[X][€ÇàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dààÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»“U”“SàêQTàHYŸ[à^\»õ‹à	Ã»X\öŸ]ÿ\⁄Ÿ[ú¬àÀ»çKåàíVà\]YXÿ\ò[ôŸH»]õ⁄Y›ô\õ\⁄][€€ú⁄›àÀ»ù[ú»””ê’TîëSïH⁄]åÀôX\›\ûK[ôõYH⁄\àÀ»\ôŸ]»[\ôù[ãò^Y][K[€€ú⁄›úô\⁄][ò⁄\¬àÀ»çåíVà]\›⁄X⁄»ö[ò[^X›][€î\õZ]ôYõ‹ôH^X›][ô¬àÀ»çKåàíVà]\›⁄X⁄»YàôX\›\ûH[ôXYH\»H‹⁄][€àBàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàYà
]Àú‹⁄][€ãö\”‹[à	âà⁄›[ù[êù^S[ôQõ‹êﬁX€JÀî“U”“SàãﬁX€Tö[X\ûS[ôKﬁX€T⁄Y]LåäH	âà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKö\—[òXõY

JH¬àÀ»çKéKççLH8†%õ‹ô[ú⁄X»SëW—UêSX\öŸ\à€»‹\ò]‹àÿ[à‹ô\àÀ»º'ÈÎ”SëW—UêSHà[ô[ú›[ùHŸYH⁄]\à⁄]€⁄[à]ô[ÇàÀ»[ù\ôY]ò[X][€àõ‹àXX⁄ÿ]⁄\›⁄Ÿ[ãÇàõ‹ô[ú⁄X”ŸŸŸ\ãú\ŸJàõ‹ô[ú⁄X”ŸŸŸ\ãîT—KìSëW—UêSàÀúﬁ[Xõ€àõ[ôOT“U”“Sà\\èIÿŸôÀú\\ì[Ÿ_Hå‘ôXYOI›ûH»€€KõYôXﬁX€Xõ›ùåÀïå—[ô⁄[ôSX[òYŸ\ãö\‘ôXYJ
HHÿ]⁄
Œàõ›ÿXõJH»ò[ŸH_H\OI	›Àõ\›\]ZY]U\Ÿù“[ù

_Hÿ€‹ôOI›Àô[ùûTÿ€‹ô_HÇà
BàÀ»çKéKçH8†%å»\»õ›»HY[YH]]‹ö]KàYàå»\»[òXõYàÀ»H\ò[[⁄]€⁄[à^X›][€à]\»›\ô\‹ŸY8†%å»
¬àÀ»ë»X⁄YHH[ùûH[ô^X›]‹ãùå–ù^H\ôõ‹õ\»]⁄]àÀ»H⁄]€⁄[à›Xã]òY\â‹»⁄Y€ò[[ôXYHõ[ôY[ù»å¬àÀ»ÿ€‹ö[ô»\›ôX[KàH⁄]€⁄[àõÿ⁄»ô[XZ[ú»X›]ôH€õBàÀ»\»HêSêP“»⁄[àå»\»\ÿXõY»õ›ôXYKô\Ÿ\ùö[ô¬àÀ»òX⁄›ÿ\ô€€\]Xö[]KÇàÀ»çKéKççL8†%‹\ò]‹à›ô\úöYNà[àTTà[ŸKù[à⁄]€⁄[à[ÇàÀ»TêSS⁄]å»[ú›XYŸà]][ô»]àçKéKçHXYHå»BàÀ»€€HY[YH]]‹ö]Kù]‹\ò]‹â‹»çKéKççH]öXŸH⁄›ŸYå¬àÀ»ô]\õö[ô»–U“‘ëRëP’Qõ‹àSÃ
»ÿ]⁄\›ÿ[ôY]\¬àÀ»
›»\›‹öXÿ[\\à‘à…Kë»õ€‹èLMIJKà⁄]⁄]€⁄[ÇàÀ»]]YHY[YHòY\à€⁄»ëTì»òY\»⁄[H‹û\–[	‹¬àÀ»ïSTö\ôY[[YYX][H8†%õ›ö[ô»H^X›]‹à€‹ö‹»ù]BàÀ»åÀ[€õHY[YHÿ]H\»€»Y⁄à[à\\à[ŸK\ò[[àÀ»⁄]€⁄[à⁄]ô\»Hõ›PTìíSë»^‹›\ôH€àHY[YH›ôX[BàÀ»[ô]»\»ŸYHX›X[ôZôX›[€àôX\€€ú»[àHŸÀÇàÀ»UëH[ô\\àõ›ô]Z[àH\ôX›[ôN»å»€€ùöXù]\¬àÀ»ÿ€‹ö[ôÀ‹ÿYô]Hù]Ÿ\»õ›ô\XŸH\»^X›]‹à]]‹ö]KÇàò[å‘ôXYQõ‹ìY[YT‹[ôHHûH¬àXŸôÀú\\ì[ŸH	âàŸôÀùå—[ô⁄[ôQ[òXõY	âà€€KõYôXﬁX€Xõ›ùåÀïå—[ô⁄[ôSX[òYŸ\ãö\‘ôXYJ
BàHÿ]⁄
Œàõ›ÿXõJH»ò[ŸHBàÀ»çKåçåÃ8†%]ôK‹\\à\ö]Nàå»ôXY[ô\‹»\»ì’›€ô\ú⁄\ŸàBàÀ»\ôX›⁄]€⁄[à^X›]‹à[ôKà]⁄]€⁄[àù[àõ›Y⁄]»›€àë»
¬àÀ»]]‹ö^ô\à][à]ôH€Œ»ùYHå»ò][ÿYô]H›[\õZ[ò]\»BàÀ»[ôHô[›Àà\»ô[[›ô\»HY[à]ôK]õ€[YH⁄⁄ŸH⁄\ôHå»–U“¬àÀ»õ›][ô»ôZôX›»YX[ù⁄]€⁄[àô]ô\àôXX⁄Y^X›]XõK[‹[ãÇàYà
å‘ôXYQõ‹ìY[YT‹[ôJH¬àûH»\[[ôRX[€€X›‹ãõXô[[ò î“U”“Só”UëW’å◊‘TêSS—êSêP“◊ÕåÃäHHÿ]⁄
Œàõ›ÿXõJHﬂBàYà
Àú‹⁄][€ãùòY[ô”[ŸKö\–õ[ö 
JHÀú‹⁄][€ãùòY[ô”[ŸHHî“U”“SàÇàBàÀ»çKçÀéà⁄]€⁄[àù[ú»[ô\[ô[ùH8†%ôX\›\ûH‹⁄][€ú»€â›õÿ⁄»]àù[àô[X\ŸT⁄]€⁄[ê][\åÃ
ôX\€€éà›ö[ôÀô[X\ŸT\õZ]àõ€€X[àHùYKô[X\ŸP]]àõ€€X[àHùYJH¬àûH»[ôQ^X›][€ê€€‹ô[ò]‹ãúô[X\ŸRYîö[X\ûJÀõZ[ùî“U”“SàãôX\€€äHHÿ]⁄
Œàõ›ÿXõJHﬂBàYà
ô[X\ŸT\õZ]
HûH»ö[ò[^X›][€î\õZ]úô[X\ŸQ^X›][€äÀõZ[ù
HHÿ]⁄
Œàõ›ÿXõJHﬂBàYà
ô[X\ŸP]]
HûH»òYP]]‹ö^ô\ãúô[X\ŸT‹⁄][€äÀõZ[ùôX\€€ãòYP]]‹ö^ô\ãë^X›][€êõ€⁄Àî“U”“SäHHÿ]⁄
Œàõ›ÿXõJHﬂBàBàûH¬àÀ»çåíVà⁄X⁄»^X›][€à\õZ]ö\ú›àò[\õZ]ô\›[Hö[ò[^X›][€î\õZ]òÿ[ë^X›]JàZ[ùHÀõZ[ùàﬁ[Xõ€HÀúﬁ[Xõ€àô\]Y\›[ô”^Y\àHî“U”“Sàãà\”‹[î‹⁄][€àHÀú‹⁄][€ãö\”‹[Çà
BààYà
\\õZ]ô\›[ò[›ŸY
H¬à\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHãº'‰™H‘“U”“SóH	›Àúﬁ[Xõ€Hì–“—Q	‹\õZ]ô\›[úôX\€€üHäBàÀ»çKéKççÕ»8†%›\ôòXŸHH⁄[[ùSëW—UêS8°§àë»õ‹ÇàÀ»‹\ò]‹â‹»çKéKççÕà[\⁄›ŸYMSëW—UêS\‹Ÿ\¬àÀ»[ôë»]ò[X][€ú»8†%YX[ö[ô»]ô\ûH⁄Ÿ[àÿ\¬àÀ»⁄[[ùHôZôX›Y€€Y]⁄\ôHô]ŸY[à[ôH[ùûH[ôàÀ»Hö[ò[X⁄\⁄[€ëÿ]Hÿ[àHö[ò[^X›][€î\õZ]àÀ»ÿ\»Hö[YH›\‹X›ôXÿ]\ŸH]»ôZôX›[€ú»€õH]àÀ»\úõ‹ìŸŸŸ\ãôXùY»
Ÿôà[àô[X\ŸHùZ[ K€»BàÀ»‹\ò]‹àô]ô\àÿ]»HôX\€€ãàõ›»ŸH[Z]HôX[àÀ»õ‹ô[ú⁄X»ÿ]H]ô[ù⁄]H\õZ]ôX\€€àô\òò][KÇàûH¬àõ‹ô[ú⁄X”ŸŸŸ\ãôÿ]Jàõ‹ô[ú⁄X”ŸŸŸ\ãîT—KìSëW—UêSàÀúﬁ[Xõ€à[›»Hò[ŸKàôX\€€àHîTìRU—SñNâ‹\õZ]ô\›[úôX\€€üH[ôOT“U”“SàÇà
BàHÿ]⁄
Œàõ›ÿXõJHﬂBàH[ŸH¬àÀ»çKåéM8†%H][ò⁄[ôHôXY»ïQH⁄Z[àYŸH
Z[ùö\ù»Z\à‹ôX][€äKô]ô\ÇàÀ»ÿ]⁄\›ö\ú›\ŸY[é»[ö€õ›€àö\ùYô\ú»[ôå…‹»][ò⁄⁄[ô›»ö[ô»€àùYHYŸKÇàò[⁄Ÿ[êYŸSZ[ù]\»H[ôPYŸS\]ZY]Uù]Mõ][ò⁄YŸSZ[ù]\”‹éM
ÀLåå
BÇàÀ»⁄X⁄»Yà\»]X[YöY\»\»H⁄]€⁄[àÿ[ôY]BàYà
S[ôPYŸS\]ZY]Uù]Mõ][ò⁄[ôPYŸPõÿ⁄ŸYM
Àî“U”“SàäH	âà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKö\‘⁄]€⁄[êÿ[ôY]JàX\öŸ]ÿ\\ŸHÀõ\›Xÿ\à⁄Ÿ[êYŸSZ[ù]\»H⁄Ÿ[êYŸSZ[ù]\¬à
JH¬àÀ»]X›][ò⁄]õ‹õHúõ€H€›\òŸBàò[][ò⁄]õ‹õHH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKô]X›]õ‹õJÀú€›\òŸJBààÀ»Lç»8†%]X[YöXÿ][€à[ô[ùûH⁄\ôH]YX\öŸ]]öY[òŸH[ôÿX⁄Yõ⁄ôX›Y]Y]KÇàò[⁄]€⁄[ìX\öŸ][ú]ŒLç»H‹X⁄X[\›X\öŸ][ú]ŒLåãôõ‹êﬁX€NLåäﬁX€T⁄Y]Låã Bàò[⁄]€⁄[í[ú]ŒLç»H‹X⁄X[\›[ú]\ö]NLçÀú⁄]€⁄[í[ú]ŒLç à⁄]€⁄[ìX\öŸ][ú]ŒLçÀÀúÿYô]Kôö\ú›õÿ⁄‘›\T›
Bàò[⁄]€⁄[ë]öY[òŸNLç»H‹X⁄X[\›[ú]\ö]NLçÀú⁄]€⁄[ë]öY[òŸNLç À⁄]€⁄[ìX\öŸ][ú]ŒLç BààÀ»⁄X⁄»õ‹àVõ€‹››ô[ô[ô¬àò[\—^õ€‹›YHÀú€›\òŸKò€€ùZ[ú êì”‘’QãY€õ‹ôPÿ\ŸHHùYJBàò[^ô[ô[ô‘ò[ö»HYà
Àú€›\òŸKò€€ùZ[ú ïëSëSë»ãY€õ‹ôPÿ\ŸHHùYJJHçH[ŸHààÀ»⁄X⁄»õ‹à€‹Xÿ]‹ÿÿ[H]\õú¬àò[\–€‹Pÿ]H]X›€‹Pÿ]
Àúﬁ[Xõ€
Bààò[‹òYX][€îõŸ‹ô\‹»H⁄]€⁄[ë]öY[òŸNLçÀô‹òYX][€îõŸ‹ô\‹¬ààÀ»çKéKåLŒà””T—H’PTë8†%⁄⁄\⁄]€⁄[à[Z]€àòZ[ö[ôÀ[\]ZY]H⁄Ÿ[ú¬àÀ»\Ÿ\»\]ZY]Q\RI‹»^\›[ô»ô[ô[ò[\⁄\»
ÿ[YH[ô⁄[ôH]àÀ»[ôXYHŸ‹»	¸'‰©»à””T—Hããâ KàYàô[ô\»””T—H‹àêRSÇàÀ»⁄]\”‘ã—Së—Tì’TÀŸH⁄⁄\H]ò[X]H[ù\ô[Hò]\ÇàÀ»[àô[Z[ô»€àå»»ô]»Yù\à⁄]€⁄[à[ôXYH[Z]»UPSQíQQÇàò[\P€€\ŸQ]X›YHûH¬àò[ô[ôH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKì\]ZY]Q\RKò[ò[^ôUô[ô
ÀõZ[ù
Bàô[ôùô[ôOH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKì\]ZY]Q\RKïô[ôê””T—Hà
ô[ôùô[ôOH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKì\]ZY]Q\RKïô[ôëêRSà	âÇà
ô[ôô\]X[]HOH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKì\]ZY]Q\RKë\]X[]Kî”‘ààô[ôô\]X[]HOH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKì\]ZY]Q\RKë\]X[]KëSë—Tì’T JBàHÿ]⁄
Œà^Ÿ\[€äH»ò[ŸHBàYà
\P€€\ŸQ]X›Y
H¬à\úõ‹ìŸŸŸ\ãö[ôõ àêõ›Ÿ\ùöXŸHãàº'‰™H‘“U”“SóH	›Àúﬁ[Xõ€H““T—UêSTURQUW–””T—H]X›Y8†%õ›ÿYôH»[ù\àÇà
BàH[ŸH¬ÇàÀ»çKéKçŒLà8†%‹\ò]‹à]Y]][Hàå»ò][]\›\õZ[ò]H[ôHõ›ÀÇàÀ»⁄\›Hå»õÿ⁄—ò][»ôZôX›Y»õÿ⁄ŸY⁄X⁄»Pì’ëHBàÀ»⁄]€⁄[à]ò[X]H€»HùYÀX‹ö]Xÿ[⁄Ÿ[àô]ô\à]ô[àù[ú¬àÀ»õ›Y⁄HY[YH]X[YöXÿ][€ãà⁄]›]\»›X\ô⁄]€⁄[ÇàÀ»[Z]»HUPSQíQQ⁄Y€ò[]Y\]ôSX\õö[ô—[ô⁄[ôH[ôBàÀ»›ò]YﬁHù\›Ÿ»ôX]\»HõZ\‹ŸY[ùûHà8†%€][ô»BàÀ»ò[ŸK\‹⁄]]ôHôYYàõ›]HHôZôX›[€à»ëRëP’Q—êUS’å¬àÀ»[ô⁄⁄\[ôHòZ[ö[ô»[ù\ô[H
ôZôX›YYôX]\ôH[[Y]ûBàÀ»ÿ[à›[[Z]›€ú›ôX[JKÇàò[å“\‘\\ì[ŸSÿÿ[HŸôÀú\\ì[ŸBàò[å—ò][ôX\€€àH
å—X⁄\⁄[€à\œ»€€KõYôXﬁX€Xõ›ùåÀïå—X⁄\⁄[€ãêõÿ⁄—ò][
OÀúôX\€€àŒààÇàÀ»çKéKåL8†%[€»^òX›ôX\€€àúõ€HôZôX›YàÀ»€\‹»
å—X⁄\⁄[€ãîôZôX›Y\»]»›€ÇàÀ»ôX\€€éà›ö[ôÿöY[
Kà‹\ò]‹àçKéKåL¬àÀ»[\⁄›ŸYLé]ô[ù»ùX⁄Ÿ]Y\»ò\ôBàÀ»îôZôX›Yà[àHçKéKåLà\›Ÿ‹ò[HôXÿ]\ŸBàÀ»HYôXﬁX€H]ô[ù€õHŸŸŸYôX\€€èHõ‹ÇàÀ»õÿ⁄—ò][»ôZôX›YúôX\€€àÿ\»⁄[[ùBàÀ»õ‹Yà[úõ€H⁄X⁄]ô\à€\‹»ÿ\úöY\»]Çàò[å‘ôZôX›YôX\€€àH
å—X⁄\⁄[€à\œ»€€KõYôXﬁX€Xõ›ùåÀïå—X⁄\⁄[€ãîôZôX›Y
OÀúôX\€€àŒààÇàò[å”ŸŸŸYôX\€€àH⁄[à¬àå—ò][ôX\€€ãö\”õ›õ[ö 
HOàå—ò][ôX\€€Çàå‘ôZôX›YôX\€€ãö\”õ›õ[ö 
HOàå‘ôZôX›YôX\€€Çà[ŸHOàäõ€ôJHÇàBàù[àå‘õ›][ô‘ôZôX›õ‹î⁄]€⁄[çåÃ ôX\€€éà›ö[ô Nàõ€€X[àBàY[YP⁄⁄Ÿ\ÕŒMLKùå‘ôZôX›\”[ôTõ›][ôÕŒMLJôX\€€äHÀ»çKåçŒMLH8†%
»“VëW÷ëTì»
ÿ\][õ›⁄Ÿ[àù]
Bàù[àå‘\\ïòZ[ö[ô‘ùYÕåÃ ôX\€€éà›ö[ô Nàõ€€X[àBàôX\€€ãú›\ù’⁄]
ïåŒîïQ◊—êUSàäHàôX\€€ãò€€ùZ[ú îïQ◊–‘íUP–SäHàôX\€€ãò€€ùZ[ú ëVëSQW‘ïQ»ãY€õ‹ôPÿ\ŸHHùYJBàù[àå“\ô›‹‘⁄]€⁄[çåÃ 
Nàõ€€X[à¬àò[õ›][ô‘ôZôX›Hå‘õ›][ô‘ôZôX›õ‹î⁄]€⁄[çåÃ å‘ôZôX›YôX\€€äBàò[\\ïòZ[ö[ô‘ùY»Hå‘\\ïòZ[ö[ô‘ùYÕåÃ å—ò][ôX\€€äBàô]\õà\õ›][ô‘ôZôX›	âà
àå—X⁄\⁄[€à\»€€KõYôXﬁX€Xõ›ùåÀïå—X⁄\⁄[€ãîôZôX›Yà
å—X⁄\⁄[€à\»€€KõYôXﬁX€Xõ›ùåÀïå—X⁄\⁄[€ãêõÿ⁄—ò][	âàJå“\‘\\ì[ŸSÿÿ[	âà\\ïòZ[ö[ô‘ùY JHàå—X⁄\⁄[€à\»€€KõYôXﬁX€Xõ›ùåÀïå—X⁄\⁄[€ãêõÿ⁄ŸY
BàBàò[å‘ôZôX›Y\‘õ›][ôÕåÃHå‘õ›][ô‘ôZôX›õ‹î⁄]€⁄[çåÃ å‘ôZôX›YôX\€€äBàò[å“\ôôZôX›õ‹î⁄]€⁄[àHå“\ô›‹‘⁄]€⁄[çåÃ 
BàYà
å“\ôôZôX›õ‹î⁄]€⁄[äH¬àûH¬à€€KõYôXﬁX€Xõ›ô[ô⁄[ôKëõ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€JàîëRëP’Q—êUS’å»ãàõZ[ùI›ÀõZ[ùHﬁ[OI›Àúﬁ[Xõ€HåœI›å—X⁄\⁄[€ééò€\‹Àöò]òKú⁄[\Sò[Y_HôX\€€èIå”ŸŸŸYôX\€€àãà
BàHÿ]⁄
Œàõ›ÿXõJHﬂBà\úõ‹ìŸŸŸ\ãö[ôõ àêõ›Ÿ\ùöXŸHãàº'‰™H‘“U”“SóH	›Àúﬁ[Xõ€H““T—UêSå◊“Të‘ëRëP’
	›å—X⁄\⁄[€ééò€\‹Àöò]òKú⁄[\Sò[Y_JH8†%[ôHõ›»\õZ[ò]Yõ»]X[YöXÿ][€à[[Y]ûHÇà
BàH[ŸH¬Çàò\à⁄]€⁄[î⁄Y€ò[H[ôQ€‹éLJ€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKô]ò[X]JàZ[ùHÀõZ[ùàﬁ[Xõ€HÀúﬁ[Xõ€à›\úô[ùöXŸHHÀúôYãàX\öŸ]ÿ\\ŸHÀõ\›Xÿ\à\]ZY]U\ŸHÀõ\›\]ZY]U\Ÿà‹€\î›H[ôU‹€\î›ŒJ Kàù^Tô\‹›\ôT›H⁄]€⁄[ë]öY[òŸNLçÀòù^Tô\‹›\ôT›à[€Y[ù[HH⁄]€⁄[í[ú]ŒLçÀõ[€Y[ù[T›àõ€][]HH⁄]€⁄[ë]öY[òŸNLçÀùõ€][]Kà⁄Ÿ[êYŸSZ[ù]\»H⁄Ÿ[êYŸSZ[ù]\Àà][ò⁄]õ‹õHH][ò⁄]õ‹õKà]ïÿ[]H⁄]€⁄[ë]öY[òŸNLçÀô]ïÿ[]à]í€›H⁄]€⁄[ë]öY[òŸNLçÀô]í€›àù[ôT›H⁄]€⁄[í[ú]ŒLçÀòù[ôT›à€ÿ⁄X[ÿ€‹ôHH⁄]€⁄[ë]öY[òŸNLçÀú€ÿ⁄X[ÿ€‹ôKà\’ŸXú⁄]HH⁄]€⁄[ë]öY[òŸNLçÀö\’ŸXú⁄]Kà\’⁄]\àH⁄]€⁄[ë]öY[òŸNLçÀö\’⁄]\ãà\’[Y‹ò[HH⁄]€⁄[ë]öY[òŸNLçÀö\’[Y‹ò[Kà\—⁄]XàHò[ŸKà\—^õ€‹›YH\—^õ€‹›Yà^ô[ô[ô‘ò[ö»H^ô[ô[ô‘ò[öÀà\–€‹Pÿ]H\–€‹Pÿ]à‹òYX][€îõŸ‹ô\‹»H‹òYX][€îõŸ‹ô\‹Àà⁄Ÿ[î›]NÕ»HÀà
KÀõZ[ù
BÇàÀ»çKéKçåN8†%îíQ—HQíT”‘ñHì”‘’
Y]]ôKô]ô\àõÿ⁄‹ KÇàÀ»⁄[àHõ›ô[àŒIH‘à\ò⁄]X›\ôH
Y[YU[öYöYYÿ€‹ô\êúöYŸJBàÀ»Y‹ôY\»\»⁄Ÿ[à⁄›[ôH[ù\ôYù[\€€ôöY[òŸHûH
ÕBàÀ»[ô[ùûHÿ€‹ôHûH
ÃÀà\ôH[Xà€àHÿÿ[H8†%ô]ô\ÇàÀ»‹ôX]\»[à[ùûHH]ò[X]‹àôZôX›Y»ô]ô\àõÿ⁄‹»€ôKÇàYà
ÀòúöYŸPYö\€‹ûPY‹ôY\»	âà⁄]€⁄[î⁄Y€ò[ú⁄›[[ù\äH¬à⁄]€⁄[î⁄Y€ò[H⁄]€⁄[î⁄Y€ò[ò€‹Jà€€ôöY[òŸHH
⁄]€⁄[î⁄Y€ò[ò€€ôöY[òŸH
»JKò€Ÿ\òŸP][‹›
L
Kà[ùûTÿ€‹ôHH
⁄]€⁄[î⁄Y€ò[ô[ùûTÿ€‹ôH
» Kò€Ÿ\òŸP][‹›
L
KàôX\€€àH⁄]€⁄[î⁄Y€ò[úôX\€€à
»à
ÿúöYŸHÇà
BàBÇàÀ»çKéKçåNH8†%QSQHQ—HRH8†%]\õã\ò]HôXYòX⁄»
»^Y\à‘à⁄^ö[ô¬àÀ»
»›ôXZ»Ÿ[H[\[ô»
»€\›\à€‹úô[][€à›X\ôà[õ›[ôYÇàÀ»ÿ€‹ôHùYŸH
ÀÀN⁄^ôHçÃãåKçà€€\›\ù
åòY\ H\»BàÀ»õÀ[‹»ò[\»»å	H]\õàõ[ôûHR»òY\Ààô]ô\àõÿ⁄‹ÀÇàò[⁄]€⁄[ìò\úò]]ôHHûH¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀìY[YSò\úò]]ôPRKô]X›
Àúﬁ[Xõ€
Kò€\›\ÇàHÿ]⁄
Œà^Ÿ\[€äH¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀìY[YSò\úò]]ôPRKê€\›\ãïSí”ì’”ÇàBàò[⁄]€⁄[ì‹[í[ê€\›\àHûH¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKôŸ]X›]ôT‹⁄][€ú 
Kò€›[ù»‹»OÇàù[êÿ]⁄[ô»¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀìY[YSò\úò]]ôPRKô]X›
‹Àúﬁ[Xõ€
Kò€\›\àOH⁄]€⁄[ìò\úò]]ôBàKôŸ]‹ëYò][
ò[ŸJBàBàHÿ]⁄
Œà^Ÿ\[€äH»Bàò[⁄]€⁄[ëYŸHH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀìY[YQYŸPRKô]ò[X]Jà^Y\àH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀìY[YQYŸPRKì^Y\ãî“U”“SãàXÿ\\ŸHÀõ\›Xÿ\à⁄Ÿ[êYŸSZ[ù]\»H⁄Ÿ[êYŸSZ[ù]\ÀùZŸRYà»]ö\—ö[ö]J
H	âà]èHåHŒà›XõKìòSãàù^Tò][‘›H[ôR[ú]ù]åÕãòù^Tô\‹›\ôNLJÀﬁ\›[Kò›\úô[ù[YSZ[\ 
JHŒà›XõKìòSãàõ€[YU\ŸHÀù⁄Ÿ[ìX\ùõ€[YLç\ŸÀùZŸRYà»]ö\—ö[ö]J
H	âà]èHåHŒà›XõKìòSãà\]ZY]U\ŸHÀù⁄Ÿ[ìX\õ\]ZY]U\ŸÀùZŸRYà»]ö\—ö[ö]J
H	âà]èHåHŒàÀõ\›\]ZY]U\ŸùZŸRYà»]ö\—ö[ö]J
H	âà]àåHŒà›XõKìòSãà€\ê€›[ùHÀö\›‹ûKõ\›‹ìù[

OÀö€\ê€›[ùÀùZŸRYà»Àö€\ë]Tô\€€ôY	âà]àHŒàLKà‹€\î›HÀù‹€\î›ÀùZŸRYà»]ö\—ö[ö]J
H	âà][àåãåLåHŒàÀù⁄Ÿ[ìX\ù‹€\ê€€òŸ[ùò][€î›ÀùZŸRYà»]ö\—ö[ö]J
H	âà][àåãåLåHŒàÀúÿYô]Kù‹€\î›ùZŸRYà»ÀúÿYô]Kù‹€\ìÿúŸ\ùôY]\ŒLåà[àSãîﬁ\›[Kò›\úô[ù[YSZ[\ 
H	âà]ö\—ö[ö]J
H	âà][àåãåLåHŒà›XõKìòSãà€\ë‹õ››ò]HHÀö€\ë‹õ››ò]KùZŸRYà»Àö€\ë]Tô\€€ôY	âà]ö\—ö[ö]J
H	âàÀö\›‹ûKò€›[ù»ÿ[ôHOàÿ[ôKö€\ê€›[ùàHèHàHŒà›XõKìòSãàùYÿ⁄X⁄‘ÿ€‹ôHHÀúÿYô]KúùYÿ⁄X⁄‘ÿ€‹ôKù—›XõJ
KùZŸRYà»ÀúÿYô]Kò⁄X⁄ŸY][àSãîﬁ\›[Kò›\úô[ù[YSZ[\ 
H	âà]ö\—ö[ö]J
H	âà][àåãåLåHŒà›XõKìòSãàò\ŸQ[ùûTÿ€‹ôHH⁄]€⁄[î⁄Y€ò[ô[ùûTÿ€‹ôKù—›XõJ
Kàò\úò]]ôP€\›\àH⁄]€⁄[ìò\úò]]ôKà‹[ê€\›\ê€›[ùH⁄]€⁄[ì‹[í[ê€\›\ãà^X›][€ì[ŸHHYà
ŸôÀú\\ì[ŸJHîTTàà[ŸHìUëHãà
BàYà
⁄]€⁄[ëYŸKúÿ€‹ôSùYŸHOHå⁄]€⁄[ëYŸKò€€ôöY[òŸSùYŸHOHå
H¬à⁄]€⁄[î⁄Y€ò[H⁄]€⁄[î⁄Y€ò[ò€‹Jà[ùûTÿ€‹ôHH
⁄]€⁄[î⁄Y€ò[ô[ùûTÿ€‹ôH
»⁄]€⁄[ëYŸKúÿ€‹ôSùYŸKù“[ù

JKò€Ÿ\òŸR[äL
Kà€€ôöY[òŸHH
⁄]€⁄[î⁄Y€ò[ò€€ôöY[òŸH
»⁄]€⁄[ëYŸKò€€ôöY[òŸSùYŸKù“[ù

JKò€Ÿ\òŸR[äL
KàôX\€€àH⁄]€⁄[î⁄Y€ò[úôX\€€à
»à
ŸYŸV»à
»⁄]€⁄[ëYŸKô^[ò][€à
»óHÇà
BàBÇàÀ»çKéKçH8†%ëSS’ëQçKéKç»“‘‘ëRëP’õ‹à⁄]€⁄[ãÇàÀ»Hö[\àõÿ⁄ŸYV–ì”‘’Q—V’ëSëSë»[ùöY\»[ÇàÀ»X\õW›[ö€õ›€ã‹ôW‹[\\Ÿ\»]ÿ€‹ôOå8†%^X›HBàÀ»úô\⁄[\ôù[à][ò⁄\»⁄]‹\úŸH]H]õŸXŸYàÀ»ùZ[LNMI‹»‘ãZ[ã]KMåÀà€Ÿùÿ€‹ö[ô»[ôXYHŸZY⁄¬àÀ»\ŸH⁄Y€ò[Œ»H\ôõ€‹àÿ\»⁄⁄ŸHô\‹›\ôKÇÇÇàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»çåH””T’TïíVà⁄X⁄»õ‹àõ€››ò\õ‹òŸY[ùûBàÀ»\ŸHò]»⁄Y€ò[ÿ€‹ôKõ›⁄]€⁄[î⁄Y€ò[ò€€ôöY[òŸH⁄X⁄X^HôH›¬àÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàò[ò]‘⁄]€⁄[îÿ€‹ôHHÿ[›[]Põ€››ò\ÿ€‹ôJàù^Tô\‹›\ôT›H⁄]€⁄[ë]öY[òŸNLçÀòù^Tô\‹›\ôT›à\]ZY]U\ŸHÀõ\›\]ZY]U\Ÿà[€Y[ù[HH⁄]€⁄[í[ú]ŒLçÀõ[€Y[ù[T›àõ€][]HH⁄]€⁄[ë]öY[òŸNLçÀùõ€][]Kà
Bààò[õ‹òŸPõ€››ò\[ùûHH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀëõZYX\õö[ô–RKú⁄›[õ‹òŸPõ€››ò\[ùûJàÿ€‹ôHHò]‘⁄]€⁄[îÿ€‹ôKà\]ZY]U\ŸHÀõ\›\]ZY]U\Ÿà⁄Ÿ[êYŸSZ[ù]\»H⁄Ÿ[êYŸSZ[ù]\Ààù^Tô\‹›\ôT›H⁄]€⁄[ë]öY[òŸNLçÀòù^Tô\‹›\ôT›à\‘\\àH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKîù[ù[YS[ŸP]]‹ö]Kö\‘\\ä
HÀ»çKéKåMMå»8†%ù[ù[YH]]‹ö]Kõ››[HŸô¬à
BààÀ»çåNà[ù\àYà⁄]€⁄[àÿ^\»Y\»‘àõ€››ò\›ô\úöYHöYŸŸ\ôYàÀ»çKéKåç»íVàå»\ô\ôZôX›UT’ÿ]Hì’úò[ò⁄\Àõ›ù\›õ€››ò\ÇàÀ»ô]ö[›\€Nà⁄]€⁄[î⁄Y€ò[ú⁄›[[ù\à
õ‹òŸPõ€››ò\[ùûH	âà]å“\ôôZôX›	âàY[\
XàÀ»YX[ùHå»êUS
VëSQW‘ïQ◊‘íT“◊ŒL
H€à‘R—Hÿ\»⁄[[ùHû\\‹ŸYûHBàÀ»ö[X\ûH⁄]€⁄[à]\»ŸY[à[àõŸŸ‹ÀàôX\›\ûH[ôXYHÿ]\»€ÿò[BàÀ»
[ôHçç N»⁄]€⁄[àõ›»Z\úõ‹ú»]›ùX›\ôKÇàÀ»çKåçåÃŒà€ôHÿÿ[^€õ€^H›€ú»õ›][ôÀ]úÀZ\ô\›‹õ‹à\»úò[ò⁄ÇàÀ»å»ôZôX›Y
î“U”“Só––SëQUHã»ìP–T’”◊”’»äH\»õ›][ô»€õN¬àÀ»ùYHõÿ⁄ŸY‘ôZôX›YŸò][›^\»\õZ[ò[^Ÿ\\\ã[€õHùY»òZ[ö[ôÀÇàò[å‘ôZîôX\€€àHå‘ôZôX›YôX\€€Çàò[\‘õ›][ô‘ôZôX›Hå‘ôZôX›Y\‘õ›][ôÕåÃàò[ÿ–õÿ⁄—ò][ôX\€€àHå—ò][ôX\€€Çàò[ÿ–õÿ⁄—ò][\‘ùY»Hå‘\\ïòZ[ö[ô‘ùYÕåÃ ÿ–õÿ⁄—ò][ôX\€€äBàò[⁄]€⁄[ïå“\ôôZôX›Hå“\ô›‹‘⁄]€⁄[çåÃ 
BàÀ»çKéKåNŒàô[[›ôY\Xÿ]H⁄X⁄‹»]Ÿ\ôH›]⁄YH	âãY‹õ›\
ÿ\»[ÿ^\À]ùYH€àõÿ⁄—ò][
Bà›\ô\‹ ïSïT—Q—VëT‘“S”àäBàò[⁄]€⁄[í\—[\HûH»RP‹õ‹‹’[Àö\–€€‹ô[ò]Y[\
ÀõZ[ùÀúﬁ[Xõ€
HHÿ]⁄
Œà^Ÿ\[€äH»ò[ŸHBàÀ»çKéKåMMà8†%ÿ[YHõ€››ò\û\\‹»\»ôX\›\ûH]Çàò[⁄]€⁄[ë[\û\\‹»HûH¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀëõZYX\õö[ô–RKôŸ]X\õö[ô‘õŸ‹ô\‹ 
HçàHÿ]⁄
Œà^Ÿ\[€äH»ò[ŸHBàò[⁄]€⁄[ë[\õÿ⁄‹»H⁄]€⁄[í\—[\	âà\⁄]€⁄[ë[\û\\‹¬àÀ»çKéKåLå8†%õ€››ò\›ô\úöYHÿ[õõ›û\\‹»X\õôYàÀ»X]ùX⁄Ÿ]Ààù[ù[YHKååÃMÃH⁄›ŸYõ⁄ôX›YàÀ»^X‹ÀŸ^OLÃåçH⁄[H“U”“SüÃLLÿ\»LïÀÃåéSÇàÀ»⁄]€⁄[ïòY\êRH€‹úôX›Hô]\õú»⁄›[[ù\èYò[ŸBàÀ»õ‹àÃÃL–ìQQ—’PTë»^X›[òﬁH»‘àôX€›ô\ûBàÀ»õ€‹úÀù]õ‹òŸPõ€››ò\[ùûH‘âŸ]òX⁄»»ùYKÇàÀ»ŸY\^‹ò]‹ûHõ€››ò\õ‹àô]]ò[ô\⁄€Z\‹Ÿ\Œ¬àÀ»»õ›õ‹òŸHõ›Y⁄[\\öXÿ[HòYùX⁄Ÿ]ÀÇàò[⁄]ôZôX›ôX\€€ï\\àH⁄]€⁄[î⁄Y€ò[úôX\€€ãù\\òÿ\ŸJ
Bàò[õ‹òŸPõ€››ò\[›ŸYH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKîù[ù[YS[ŸP]]‹ö]Kö\‘\\ä
H	âàõ‹òŸPõ€››ò\[ùûH	âÇà\⁄]ôZôX›ôX\€€ï\\ãò€€ùZ[ú îÃÃL–ìQQ—’PTëäH	âÇà\⁄]ôZôX›ôX\€€ï\\ãò€€ùZ[ú î“U”“Só—Së—Tó–ïP“—U—’PTëäH	âÇà\⁄]ôZôX›ôX\€€ï\\ãò€€ùZ[ú ëVP’Sê÷W‘ëRëP’äH	âÇà\⁄]ôZôX›ôX\€€ï\\ãò€€ùZ[ú ï‘ó‘ëP”’ëTñW‘–”‘ëW—ì”‘àäBàYà
õ‹òŸPõ€››ò\[ùûH	âàYõ‹òŸPõ€››ò\[›ŸY
Hõ›T⁄]€⁄[êõ€››ò\ôYù\ŸYN
À⁄]€⁄[î⁄Y€ò[úôX\€€ãò]‘⁄]€⁄[îÿ€‹ôK⁄]€⁄[î⁄Y€ò[ô[ùûTÿ€‹ôJBàò\à⁄›[[ù\àH\⁄]€⁄[ïå“\ôôZôX›	âà\⁄]€⁄[ë[\õÿ⁄‹»	âÇà
⁄]€⁄[î⁄Y€ò[ú⁄›[[ù\àõ‹òŸPõ€››ò\[›ŸY
BÇàÀ»çKéKåçŒà^X⁄]Ÿ»€»Hõÿ⁄»\»ö\⁄XõH⁄[à]ö\ô\¬àYà
⁄]€⁄[ïå“\ôôZôX›	âà
⁄]€⁄[î⁄Y€ò[ú⁄›[[ù\àõ‹òŸPõ€››ò\[›ŸY
JH¬àò[õÿ⁄‘ôX\€€àH⁄[à
å—X⁄\⁄[€äH¬à\»€€KõYôXﬁX€Xõ›ùåÀïå—X⁄\⁄[€ãêõÿ⁄—ò][Oàïå◊—êUSâ å—X⁄\⁄[€à\»€€KõYôXﬁX€Xõ›ùåÀïå—X⁄\⁄[€ãêõÿ⁄—ò][
KúôX\€€üHÇà\»€€KõYôXﬁX€Xõ›ùåÀïå—X⁄\⁄[€ãêõÿ⁄ŸYOàïå◊–ì–“—QÇà\»€€KõYôXﬁX€Xõ›ùåÀïå—X⁄\⁄[€ãîôZôX›YOàïå◊‘ëRëP’QÇà[ŸHOàïå◊“Të‘ëRëP’ÇàBà\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãº'‰™H‘“U”“SóH	›Àúﬁ[Xõ€HëU—Q	õÿ⁄‘ôX\€€à
⁄]€⁄[î⁄Y€ò[ÿ[ùY[ùûJHäBàBààÀ»çKåçåH8†%õ€››ò\ÿ€‹ôHÿ]H\»\\ã[€õKà]ôHY\¬àÀ»úõ€HòYHHöXH€X[à]ôH›]€€YHôYYòX⁄»[ô]\õZ[ö\›X»õ€ŸãÇàò[\\êõ€››ò\õÿ⁄ŸYåÃH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKîù[ù[YS[ŸP]]‹ö]Kö\‘\\ä
H	âà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀëõZYX\õö[ô–RKú⁄›[õÿ⁄–õ€››ò\òYJ⁄]€⁄[î⁄Y€ò[ò€€ôöY[òŸJBàYà
\\êõ€››ò\õÿ⁄ŸYåÃ
H¬à\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHãº'‰™H‘“U”“SóH	›Àúﬁ[Xõ€HTTó–ì”’’êT–ì–“—Qÿ€‹ôOI‹⁄]€⁄[î⁄Y€ò[ò€€ôöY[òŸ_H	ÿ€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀëõZYX\õö[ô–RKôŸ]õ€››ò\›]\ 
_H8†%úò[ò⁄[ÿÿ[⁄⁄\äBàûH»õ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€Jî“U”“Só–ì”’’êT–îêSê“”––S‘““TÕåÃãúﬁ[Xõ€I›Àúﬁ[Xõ€HZ[ùI›ÀõZ[ùùZŸJL
_Hÿ€‹ôOI‹⁄]€⁄[î⁄Y€ò[ò€€ôöY[òŸ_HäHHÿ]⁄
Œàõ›ÿXõJHﬂBà⁄›[[ù\àHò[ŸBàBààÀ»çKåçÃŒH8†%Xô[Y[ôHÿ€‹NàH[ôK[ÿÿ[ôYù\ÿ[
ë»ô] H^]¬àÀ»€õHH“U”“Sàù^HöXHô]\õê⁄]€⁄[ë[ùûMÃŒKõ›õÿŸ\‹’⁄Ÿ[êﬁX€KàÀ»€»PSíTSUQ—VëT‘À‘ì“ëP’‘”íTTà›[]ò[X]H\»⁄Ÿ[ãÇàYà
⁄›[[ù\äHù[à⁄]€⁄[ë[ùûMÃŒP¬àÀ»çKéKåÕLŒà\›ù\›]\ŸH8†%ôYù\ŸH⁄]€⁄[à[ùöY\»⁄[ÇàÀ»›ò]YﬁUù\›RHô\‹ù»T’ïT’Q
»‘èL	H
»úçÃ	KÇàÀ»ô]ô[ù»H€€ùô\ôŸYXòYXúòZ[àúõ€H€€ù[ùZ[ô»»õYYàÀ»õ›Y⁄\»^Y\àõ‹àLZ[à]H[YKÇàò[
]\ŸY⁄JHHõ›Ÿ\ùöXŸKö\‘›ò]YﬁT]\ŸYûUù\›
î“U”“SàäBàò[›ò]YﬁQ\›ù\›⁄^ôS][åÃHYà
]\ŸY
H¬à\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãº'‰™H‘“U”“SóH	›Àúﬁ[Xõ€HT’ïT’ëP”’ëTñHì–ëH	⁄H⁄^ôS][LåÕHäBàûH»õ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€Jî“U”“Só‘’êUQ÷W—T’ïT’‘ëP”’ëTñW‘ì–ëWÕåÃãúﬁ[Xõ€I›Àúﬁ[Xõ€HZ[ùI›ÀõZ[ùùZŸJL
_H⁄OI⁄HäHHÿ]⁄
Œàõ›ÿXõJHﬂBàåÕBàH[ŸHKåàÀ»çKåçåH8†%õ€››ò\⁄^ôH][\Y\à\»\\ã[€õN»]ôBàÀ»⁄^ö[ô»›^\»õZYÿY\]ôHúõ€H€X\ù⁄^ô\à
»[ôK€X\öŸ]õ€ŸãÇàò[õ€››ò\][\Y\àHYà
€€KõYôXﬁX€Xõ›ô[ô⁄[ôKîù[ù[YS[ŸP]]‹ö]Kö\‘\\ä
JH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀëõZYX\õö[ô–RKôŸ]õ€››ò\⁄^ôS][\Y\ä
H[ŸHKåàÀ»çKéKçåNH8†%\HY[YQYŸPRH⁄^ôH][\Y\à
õ›[ôYçÃãåKç
KÇàò[YŸT⁄^ôS][H⁄]€⁄[ëYŸKú⁄^ôS][\Y\Çàò\àYù\›Y⁄^ôHH
⁄]€⁄[î⁄Y€ò[ú‹⁄][€î⁄^ôT€€
àõ€››ò\][\Y\à
àYŸT⁄^ôS][
à›ò]YﬁQ\›ù\›⁄^ôS][åÃ
Kò€Ÿ\òŸP]X\›
åJBààÀ»çKåãéíVàYàõ€››ò\›ô\úöYHõ‹òŸY[ùûK\ŸHYò][‘”ò[Y\¬àò[⁄]€⁄[ëYôôX›]ôU›HYà
⁄]€⁄[î⁄Y€ò[ùZŸTõŸö]›Hå
HKå[ŸH⁄]€⁄[î⁄Y€ò[ùZŸTõŸö]›àò[⁄]€⁄[ëYôôX›]ôT€›HYà
⁄]€⁄[î⁄Y€ò[ú›‹‹‹‘›èHå
HNå[ŸH⁄]€⁄[î⁄Y€ò[ú›‹‹‹‘›ààÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»çKåàêQHUU‘íVëTàHUT’\‹»ôYõ‹ôHSñH^X›][€ÇàÀ»ô]ô[ù»‹›Y^X›][€àÿ][ô»öYùàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»çKéKçé8†%ë»ÿ]Hõ‹à⁄]€⁄[à]àò[⁄]€⁄[ëô»HûH¬àô”›]€€YP€€ù[ùZ]NNMÀô]ò[X]Jà»HÀàÿ[ôY]HH[ôT]X[YöYYù^QX⁄\⁄[€ä[ôTÿ€‹ôYò\ŸMÃŒJX⁄\⁄[€ã⁄]€⁄[î⁄Y€ò[ô[ùûTÿ€‹ôKù—›XõJ
K⁄]€⁄[î⁄Y€ò[ò€€ôöY[òŸKù—›XõJ
JKî“U”“Sàã€€ôöY[òŸQõ€‹àH⁄]€⁄[î⁄Y€ò[ò€€ôöY[òŸKù—›XõJ
H àçKåçÃŒNà[ùLLÿ\»
åL
ãÀ\]ZY]U\ŸHÀõ\›\]ZY]U\ŸZ[ùõ‹îõÿôHHÀõZ[ù
Kà[ôTÿ€‹ôHH⁄]€⁄[î⁄Y€ò[ô[ùûTÿ€‹ôKù—›XõJ
Kà€€ôöY»HŸôÀàõ‹‹ŸY⁄^ôT€€HYù\›Y⁄^ôKà⁄^ö[ô‘ôXŸZ\LÃåH⁄]€⁄[î⁄Y€ò[ú⁄^ö[ô‘ôXŸZ\LÃåÀúô\⁄^ôY
⁄]€⁄[î⁄Y€ò[ú‹⁄][€î⁄^ôT€€Yù\›Y⁄^ôJKàúòZ[àH^X›]‹ãòúòZ[ãàòY[ô”[ŸUY»HûH»[ŸT‹X⁄YöX—ÿ]\Àôúõ€UòY[ô”[ŸJî“U–”“SàäHHÿ]⁄
Œà^Ÿ\[€äH»ù[Kà‹X⁄X[\›[ôHHî“U”“Sàãà
BàHÿ]⁄
ô—^à^Ÿ\[€äH¬à\úõ‹ìŸŸŸ\ãùÿ\õäêõ›Ÿ\ùöXŸHãº'‰™H‘“U”“SóHë»\úõ‹éà	Ÿô—^õY\‹ÿYŸ_H8†%[ùûHôYù\ŸYäBàù[àBàÀ»çKéKçéH8†%ù[\ë»õ‹ô[ú⁄X»€›[ù\àõ‹à“U”“Sà]àûH¬àÀ»çKåçéNM»8†%”ëHõ‹ô[ú⁄X»õ›»\àë»X⁄\⁄[€ãõ›€ÀàBàÀ»\ŸJ
Hÿ[]›€Ÿ\ôHÿ\úöYYHÿ[YHô\ôX›\»BàÀ»ÿ]J
Hÿ[ô[›»]€»]ô\ûHX⁄\⁄[€à‹õ›H€»T—K—ë¬àÀ»õ›‹»[ôù[\Y\ŸP€›[ù÷»ëë»óH⁄XŸKà]H[›ô\»€ù»BàÀ»ÿ]HôX\€€à€»€ëÿ]H›[Ÿ\»H\ã[[ôHXÿ€›[ù[ôÀÇàõ‹ô[ú⁄X”ŸŸŸ\ãôÿ]Jõ‹ô[ú⁄X”ŸŸŸ\ãîT—KëëÀÀúﬁ[Xõ€à[›»H⁄]€⁄[ëôœÀòÿ[ë^X›]J
HOHùYKàôX\€€àH
⁄]€⁄[ëôœÀõ]»çÃåL»OÇàÀ»çKåçÃåL»0©–W‘ëQïT–S‘ëPT””ëQ”“◊“T◊–W‘ëQïT–S’“U”ì◊‘ëPT””ãÇàÀ»ÿ[ë^X›]J
H\»ò[ŸH⁄[ô]ô\à⁄›[òYH\»ò[ŸK]ô[à⁄]àÀ»õÿ⁄‘ôX\€€àOHù[
ö[ò[X⁄\⁄[€ëÿ]NçåJKàH€Œàõ⁄»òàÀ»\ôYõ‹ôHŸŸŸYHŸ[ùZ[ôHì–“»ôX\€€ôYõ⁄»à8†%éŸàÃàë¬àÀ»õÿ⁄‹»€àH‹\ò]‹â‹»KåçÃåLàù[ãKôKàH›ô\ù⁄[Z[ô¬àÀ»XZõ‹ö]HŸàôYù\ÿ[»Ÿ\ôH[ùòXŸXXõKà\õ›ò[ôX\€€à\»BàÀ»öY[]^Z[ú»H⁄›[òYOYò[ŸHô\ôX›[ôàÀ»ö[ò[X⁄\⁄[€ëÿ]NçŒçMHSëPQHò[òX⁄»»]õ‹àHôZôX›àÀ»^€õ€^Kàÿ[YHò[òX⁄»\ôN»[[Y]ûH€õKõ»ô\ôX›⁄[ôŸ\ÀÇàçÃåLÀòõÿ⁄‘ôX\€€àŒàçÃåLÀò\õ›ò[ôX\€€ãöYêõ[ö»»ëë◊”ì◊‘ëPT””óÕÃåL»àBàHŒàëë◊’ëTëP’–Pî—SïÕÃåL»äH
»à]T“U”“SàäBàHÿ]⁄
Œàõ›ÿXõJHﬂBàÀ»çKéKåLåH8†%ë»\»HTëëU»õ‹à⁄]€⁄[à€ÀÇàÀ»ù[ù[YHŸ»Œåç»⁄›ŸY\ôX›“U”“Sà\\àù^\¬àÀ»Yù\àåÀ—ë»›]Hÿ\»–U““Të”ì◊–ïVKàH€àÀ»çKéKçéLH€ŸH^X⁄]HôX]Yë»\»õ[Ÿ[]\ÀàÀ»Ÿ\»õ›\ôZ⁄[ãÿ]\⁄[ô»Z\€XY[ô»SïñHŸ‹ÀàÀ»]HTTó–ïVW–ì–“—Q—íSêSUK[ô[à€€YH]¬àÀ»\\àòYH€][€ãà›[ô[ô»‹\ò]‹àù[Nàë¬àÀ»]\›\ô]ô]»]ô\ûHòY\à^X›][€à]àòZ[[‹[ÇàÀ»\»ô\Ÿ\ùôY€õHõ‹àë»^Ÿ\[€úÀ€ù[ô\›[ÇàYà
⁄]€⁄[ëô»OHù[	âà\⁄]€⁄[ëôÀòÿ[ë^X›]J
JH¬àò[ÿ–õÿ⁄»H⁄]€⁄[ëôÀòõÿ⁄‘ôX\€€àŒàëë◊–ì–“»ÇàÀ»çKåçÃŒH8†%ò[ã[›]ÿ\\»õ›Y⁄]X⁄[ôÀõ›Hô\ôX›€àBàÀ»⁄Ÿ[éà⁄[[ù[ôK[ÿÿ[⁄⁄\õ»ô]»[[Y]ûKÇàYà
ÿ–õÿ⁄»OHëë◊—êSì’U––TÕÃåÃàäH¬àô[X\ŸT⁄]€⁄[ê][\åÃ
ëë◊—êSì’U––T‘““TÕÃŒHãô[X\ŸT\õZ]Hò[ŸKô[X\ŸP]]Hò[ŸJBàô]\õê⁄]€⁄[ë[ùûMÃŒBàBàÀ»çKéKåLÕç8†%[Y€à“U”“Sà⁄]S””î“’”PSíTSUQà‹]àÀ»Ÿ[ùZ[ôHÿYô]Hõÿ⁄‹»
\ôô]À[ò⁄[ôŸY
Húõ€H€ŸùàÀ»]K\›\ùò][€àõÿ⁄‹»]õ€››ò\⁄›[ì–ëHõ›Y⁄]àÀ»[ûH⁄^ôH€»H[ôHÿ[àö[ò[Hÿ]\à]H[ôX\õà]¬àÀ»›ŸY]‹›àë»ô[XZ[ú»H\ôô]»õ‹à]ô\ûHôX[ö\⁄Œ»ŸBàÀ»€õH›‹ùŸH]ôHõ»]HY]àúõ€H⁄[[ô»HòY\»]àÀ»€›[Ÿ[ô\ò]HH]KàõÿôH\»⁄YK[‹[ã\\ŸH€õKÇàò[⁄YS‹[êõ€››ò\HûH»€€KõYôXﬁX€Xõ›ô[ô⁄[ôKîù[ù[YS[ŸP]]‹ö]Kö\‘\\ä
H	âà€€KõYôXﬁX€Xõ›ô[ô⁄[ôKëúôYTò[ôŸS[ŸKö\’⁄YS‹[ä
HHÿ]⁄
Œàõ›ÿXõJH»ò[ŸHBàò[ÿ‘õÿôXXõHH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKîù[ù[YS[ŸP]]‹ö]Kö\‘\\ä
H	âà⁄YS‹[êõ€››ò\	âà\‘\\êõ€››ò\õÿôXXõQô–õÿ⁄ ÿ–õÿ⁄ BàYà
\ÿ‘õÿôXXõJH¬à\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãº'Ê™»ë»TëëU»€à“U”“Séà	›Àúﬁ[Xõ€H	ÿ–õÿ⁄»äBàûH¬àõ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€Jàî“U”“Só—ë◊“Të’ëU»ãàúﬁ[Xõ€I›Àúﬁ[Xõ€HZ[ùI›ÀõZ[ùùZŸJL
_HôX\€€èIÿ–õÿ⁄»\OI›Àõ\›\]ZY]U\Ÿù“[ù

_HùYœI›ÀúÿYô]KúùYÿ⁄X⁄‘ÿ€‹ô_HÇà
BàHÿ]⁄
Œàõ›ÿXõJHﬂBàôZôX›[€ï[[Y]ûKúôX€‹ô
î“U”“Só—ë◊“Të’ëU»ãÿ–õÿ⁄ Bàô[X\ŸT⁄]€⁄[ê][\åÃ
ëë◊“Të’ëU»ãô[X\ŸT\õZ]Hò[ŸKô[X\ŸP]]Hò[ŸJBàô]\õê⁄]€⁄[ë[ùûMÃŒHÀ»çKåçÃŒH8†%[ôK[ÿÿ[ô]Œ»›\à[ô\»›[ù[à\»ﬁX€BàBàÀ»€Ÿùõÿ⁄»[à⁄YK[‹[àõ€››ò\8°§à[ûHX\õö[ô»õÿôKÇàYù\›Y⁄^ôHH
Yù\›Y⁄^ôH
àåçJKò€Ÿ\òŸP]X\›
åJBà\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãº'ÈÍàë»TTàì”’’êTì–ëH€à“U”“Séà	›Àúﬁ[Xõ€H	ÿ–õÿ⁄»õÿôT⁄^ôOIÿYù\›Y⁄^ôKôõ]
 _H””äBàûH¬àõ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€Jàî“U”“Só—ë◊–ì”’’êT‘ì–ëHãàúﬁ[Xõ€I›Àúﬁ[Xõ€HZ[ùI›ÀõZ[ùùZŸJL
_HôX\€€èIÿ–õÿ⁄»\OI›Àõ\›\]ZY]U\Ÿù“[ù

_HõÿôT€€IÿYù\›Y⁄^ôKôõ]
 _HÇà
BàHÿ]⁄
Œàõ›ÿXõJHﬂBàôZôX›[€ï[[Y]ûKúôX€‹ô
î“U”“Só—ë◊–ì”’’êT‘ì–ëHãÿ–õÿ⁄ BàBÇàÀ»çKåçLç»8†%⁄]€⁄[à]ò[X]Yë»ù]Ÿ\\⁄[ô»ôKQë¬àÀ»Yù\›Y⁄^ôHõ‹à\õZ]Ÿ^X›]‹ãà]û\\‹ŸYLçâ‹»ô\›‹ôYàÀ»€‹ôH⁄^ôH[ô[ûHë»X\õôY\⁄^ôH›\ôòXŸKà\Hë»⁄^ôH€òŸBàÀ»HX⁄\⁄[€à\»^X›]XõN»\\àõ€››ò\õÿôH›ô\úöYHXõ›ôBàÀ»ô[XZ[ú»\\ã[€õH[ô[ù[ù[€ò[H€X[\ãÇàYà
⁄]€⁄[ëôœÀòÿ[ë^X›]J
HOHùYH	âà⁄]€⁄[ëôÀú⁄^ôT€€àå
H¬àò[ôYõ‹ôQô‘⁄^ôMLç»HYù\›Y⁄^ôBàYù\›Y⁄^ôHH⁄]€⁄[ëôÀú⁄^ôT€€àYà
€›[ãõX]òXú ôYõ‹ôQô‘⁄^ôMLç»HYù\›Y⁄^ôJHàåJH¬àûH»õ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€Jî“U”“Só—ë◊—íSêS‘“VëW–TQQÕLç»ãúﬁ[Xõ€I›Àúﬁ[Xõ€HZ[ùI›ÀõZ[ùùZŸJL
_H⁄^ôOIÿôYõ‹ôQô‘⁄^ôMLçÀôõ]

_KOâÿYù\›Y⁄^ôKôõ]

_HäHHÿ]⁄
Œàõ›ÿXõJHﬂBàBàBÇàò[]]ô\›[HòYP]]‹ö^ô\ãò]]‹ö^ôJàô—X⁄\⁄[€çŒÕHH⁄]€⁄[ëôÀ⁄Ÿ[î›]MŒÕHHÀàZ[ùHÀõZ[ùàﬁ[Xõ€HÀúﬁ[Xõ€àÿ€‹ôHH⁄]€⁄[ëôœÀôYôôX›]ôQ[ùûTÿ€‹ôMÕé»Œà⁄]€⁄[î⁄Y€ò[ô[ùûTÿ€‹ôKà€€ôöY[òŸHH⁄]€⁄[ëôœÀò€€ôöY[òŸHŒà⁄]€⁄[î⁄Y€ò[ò€€ôöY[òŸKù—›XõJ
Kà]X[]HH⁄]€⁄[ëôœÀú]X[]HŒàê»ãà\‘\\ì[ŸHHŸôÀú\\ì[ŸKàô\]Y\›Yõ€⁄»HòYP]]‹ö^ô\ãë^X›][€êõ€⁄Àî“U”“SãàùYÿ⁄X⁄‘ÿ€‹ôHHÀúÿYô]KúùYÿ⁄X⁄‘ÿ€‹ôKùZŸRYà»]èHHŒàLà\]ZY]HHÀõ\›\]ZY]U\Ÿà\–ò[õôYHò[õôY⁄Ÿ[úÀö\–ò[õôY
ÀõZ[ù
KàôTô\€€ôY⁄^ôT€€H⁄]€⁄[ëôœÀú⁄^ôT€€ŒàYù\›Y⁄^ôKà
BààYà
X]]ô\›[ö\—^X›]XõJ
JH¬àYà
]]ô\›[ö\‘⁄Y›”€õJ
JH¬à\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãº'‰™H‘“U”“SóH	›Àúﬁ[Xõ€H“Q’◊””ìH	ÿ]]ô\›[úôX\€€üHäBàH[ŸH¬à\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHãº'‰™H‘“U”“SóH	›Àúﬁ[Xõ€HëRëP’Q	ÿ]]ô\›[úôX\€€üHäBàôZôX›[€ï[[Y]ûKúôX€‹ô
î“U”“Sàã]]ô\›[úôX\€€äBàBàH[ŸH¬àÀ»UU‘íVëQHõÿŸYY⁄]^X›][€Çàò[⁄]€⁄[ê][\YH]]ô\›[ò][\Yàò[Yù\›Y⁄^ôHHô\]Z\ôSõ›ù[
]]ô\›[ô^X›][€í[ù[ùŒÕJKúô\€€ôY⁄^ôBààÀ»çåàûH»X‹]Z\ôH^X›][€à\õZ]àò[ÿ[ë^X›]HHö[ò[^X›][€î\õZ]ùûPX‹]Z\ôQ^X›][€äàZ[ùHÀõZ[ùàﬁ[Xõ€HÀúﬁ[Xõ€à^Y\àHî“U”“Sàãà⁄^ôT€€HYù\›Y⁄^ôKà][\YH⁄]€⁄[ê][\Yàö[ò[]TôX⁄X⁄ŸYHùYKà\\ì[ŸHHŸôÀú\\ì[ŸKàùY‘ÿ€‹ôHHÀúÿYô]KúùYÿ⁄X⁄‘ÿ€‹ôKà\]ZY]U\ŸHÀõ\›\]ZY]U\ŸàÿYô]UY\àHÀúÿYô]KùY\ãõò[YKà\›ÿYô]P⁄X⁄”\»HÀõ\›ÿYô]P⁄X⁄¬à
BààYà
ÿ[ë^X›]JH¬àò[‹òYXô[HYà
⁄]€⁄[î⁄Y€ò[ô‹òYX][€í[[Z[ô[ù
Hà—‘êQSSRSëSïWHà[ŸHàÇàò[ù[ôSXô[HYà
⁄]€⁄[î⁄Y€ò[òù[ôUÿ\õö[ô Hà–ïSëHWHà[ŸHàÇàò[õ€››ò\Y»HYà
€€KõYôXﬁX€Xõ›ô[ô⁄[ôKîù[ù[YS[ŸP]]‹ö]Kö\‘\\ä
H	âàõ‹òŸPõ€››ò\[ùûJHà‘TTó–ì”’’êTHà[ŸHàÇàà\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãº'‰™H‘“U”“SóH	›Àúﬁ[Xõ€HSïTâõ€››ò\Y»à
¬àâ‹⁄]€⁄[î⁄Y€ò[õ][ò⁄]õ‹õKô[[⁄ö_H	‹⁄]€⁄[î⁄Y€ò[õ][ò⁄]õ‹õKô\‹^Sò[Y_Hà
¬àõXÿ\W		 Àõ\›Xÿ\ÃWÃ
Kôõ]
J_R»à
¬àúö\⁄œI‹⁄]€⁄[î⁄Y€ò[úö\⁄”]ô[ô[[⁄ö_I‹⁄]€⁄[î⁄Y€ò[úö\⁄”]ô[õò[Y_Hà
¬àú⁄^ôOIÿYù\›Y⁄^ôKôõ]
 _H””
	 õ€››ò\][\Y\äåL
Kù“[ù

_IJHà
¬àïI‹⁄]€⁄[î⁄Y€ò[ùZŸTõŸö]›II‹òYXô[	ù[ôSXô[äBààÀ»^X›]H⁄]€⁄[àù^BàÀ»çKåçŒMH8†%^X›]XõH]]‹ö^ò][€à[ôXYHõ›ôY\ŸBàÀ»ÿ]\ÿ[ôYXŸ\‹€‹úÀà›[\[HëQì‘ëH^X›]‹à[ù\úŒÇàÀ»^X›]‹àôX€‹ô»HôX[VPÀ”‘Sà[ù\õò[K€»H€àÀ»‹›\ô]\õà‹ô\àXYHò[Yö[»€⁄»‹ú[ôYÇàûH¬à€€⁄]⁄Y€ò[⁄Y]úôX€‹ô\⁄‘›YŸJî“U”“Sàãî””ã⁄]€⁄[ê][\Y
Bà€€⁄]⁄Y€ò[⁄Y]úôX€‹ô\⁄‘›YŸJî“U”“SàãêïVW“SïSïã⁄]€⁄[ê][\Y
Bà€€⁄]⁄Y€ò[⁄Y]úôX€‹ô\⁄‘›YŸJî“U”“SàãìPTí◊‘ëPQHã⁄]€⁄[ê][\Y
Bà€€⁄]⁄Y€ò[⁄Y]úôX€‹ô\⁄‘›YŸJî“U”“Sàãî“VëQ—VP’UPìHã⁄]€⁄[ê][\Y
Bà€€⁄]⁄Y€ò[⁄Y]úôX€‹ô\⁄‘›YŸJî“U”“SàãïP“—Uã⁄]€⁄[ê][\Y
Bà\[[ôRX[€€X›‹ãõXô[[ò î’SëS”ëW‘‘P“PST’‘ëW—VP◊––UT–SÕŒMW‘“U”“SàäBàHÿ]⁄
Œàõ›ÿXõJHﬂBÇàò[⁄]€⁄[ì‹[ôYH^X›]‹ãú⁄]€⁄[êù^Jà»HÀà⁄^ôT€€HYù\›Y⁄^ôKàÿ[]€€HYôôX›]ôPò[[òŸKàZŸTõŸö]›H⁄]€⁄[ëYôôX›]ôU›À»çKåãéà\ŸHYôôX›]ôHà›‹‹‹‘›H⁄]€⁄[ëYôôX›]ôT€›À»çKåãéà\ŸHYôôX›]ôH”àÿ[]Hÿ[]à\‘\\àH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKîù[ù[YS[ŸP]]‹ö]Kö\‘\\ä
KÀ»çKéKåMMå»8†%ù[ù[YH]]‹ö]Kõ››[HŸô¬à][ò⁄]õ‹õHH⁄]€⁄[î⁄Y€ò[õ][ò⁄]õ‹õKàö\⁄”]ô[H⁄]€⁄[î⁄Y€ò[úö\⁄”]ô[àö[ò[]TôX⁄X⁄ŸYHùYKà][\YH⁄]€⁄[ê][\Yà[ùûTÿ€‹ôHH⁄]€⁄[î⁄Y€ò[ô[ùûTÿ€‹ôKà[ùûP€€ôöY[òŸHH⁄]€⁄[î⁄Y€ò[ò€€ôöY[òŸKà
BàYà
\⁄]€⁄[ì‹[ôY
H¬à\úõ‹ìŸŸŸ\ãùÿ\õäêõ›Ÿ\ùöXŸHãî“U”“Sà	›Àúﬁ[Xõ€HïVW”ì’”‘SëQô[X\ŸH]]‹\õZ]»õ»[ôHôY⁄\›ò][€àäBàûH»õ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€JìSëW–ïVW”ì’”‘SëQ‘ëSPT—Qãõ[ôOT“U”“Sàﬁ[Xõ€I›Àúﬁ[Xõ€HZ[ùI›ÀõZ[ùùZŸJL
_HäHHÿ]⁄
Œàõ›ÿXõJHﬂBàô[X\ŸT⁄]€⁄[ê][\åÃ
êïVW”ì’”‘SëQäBàô]\õÇàBààÀ»çKçãéíVàõ›YûHå»^‹›\ôH›X\ô¬àYà
Àú‹⁄][€ãú]U⁄Ÿ[ààåÀú‹⁄][€ãú[ô[ô’ô\öYûHÀú‹⁄][€ãö\”‹[äH€€KõYôXﬁX€Xõ›ùåÀïå—[ô⁄[ôSX[òYŸ\ãõ€î‹⁄][€ì‹[ôY
ÀõZ[ù
BÇàÀ»çKåíVàX\ö»‹⁄][€à\»⁄]€⁄[à€»⁄X⁄—^]\Ÿ\»€‹úôX›ô\⁄€¬àÀú‹⁄][€ãö\‘⁄]€⁄[î‹⁄][€àHùYBàÀú‹⁄][€ãùòY[ô”[ŸHHî“U”“SàÇàÀú‹⁄][€ãùòY[ô”[ŸQ[[⁄öHHº'‰™HÇÇàÀ»ôY⁄\›\à⁄]⁄]€⁄[ïòY\êRH⁄[à‹⁄][€à\»‹[ôY‹à[ô[ô»]ôHô\öYöXÿ][€ãÇàÀ»çKéKåçÃíVàõ‹àUëHù^\À]ôPù^J
HŸ]»[ô[ô’ô\öYûO]ùYH⁄X⁄XZŸ\¬àÀ»\”‹[èYò[ŸH8†%€»⁄X⁄⁄[ô»\”‹[à[€ôH⁄⁄\»ôY⁄\›ò][€àõ‹à[]ôHòY\»BàÀ»€‹úôX›⁄X⁄Œà]U⁄Ÿ[àà
\\äH‘à[ô[ô’ô\öYûO]ùYH
]ôK]ÿZ][ô»€€ôö\õJKÇàò[⁄]€⁄[ë[ùûNLÃåH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ìò]]ôQ[ùûTõ⁄ôX›[€éLÃåúôXY
À⁄]€⁄[ê][\Y
BàYà

Àú‹⁄][€ãú]U⁄Ÿ[ààåÀú‹⁄][€ãú[ô[ô’ô\öYûJH	âà⁄]€⁄[ë[ùûNLÃåOHù[
H¬àò[⁄]]ïÿ[]ò]ÕåÃàH⁄]€⁄[ë[ùûNLÃåôX⁄\⁄[€ë\ﬁY\ãõ‹ë[\J
Bàò[⁄]]ïÿ[]åÃàH⁄]]ïÿ[]ò]ÕåÃãùZŸRYà»]ö\”õ›õ[ö 
HBàYà
⁄]]ïÿ[]åÃàOHù[
HûH»\[[ôRX[€€X›‹ãõXô[[ò î“U”“Só—Uó’–SU’“TëQÕåÃàäHHÿ]⁄
Œàõ›ÿXõJHﬂBà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKòY‹⁄][€äà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKî⁄]€⁄[î‹⁄][€äàZ[ùHÀõZ[ùàﬁ[Xõ€HÀúﬁ[Xõ€à[ùûTöXŸHH⁄]€⁄[ë[ùûNLÃåô[ùûTöXŸU\ŸŒà›XõKìòSãà[ùûT€€H⁄]€⁄[ë[ùûNLÃåúô[XZ[ö[ô–€‹›€€Œà›XõKìòSãà[ùûU[YHH⁄]€⁄[ë[ùûNLÃåô[ùûU[YS\ÀàX\öŸ]ÿ\\ŸH⁄]€⁄[ë[ùûNLÃåôX⁄\⁄[€ìX\öŸ]ÿ\\ŸŒà›XõKìòSãà\]ZY]U\ŸH⁄]€⁄[ë[ùûNLÃåôX⁄\⁄[€ì\]ZY]U\ŸŒà›XõKìòSãà\‘\\àH⁄]€⁄[ë[ùûNLÃåö\‘\\ãàZŸTõŸö]›H⁄]€⁄[ëYôôX›]ôU›à›‹‹‹‘›H⁄]€⁄[ëYôôX›]ôT€›à][ò⁄]õ‹õHH⁄]€⁄[î⁄Y€ò[õ][ò⁄]õ‹õKà]ïÿ[]H⁄]]ïÿ[]åÃãàù[ôT›H⁄]€⁄[í[ú]ŒLçÀòù[ôT›à€ÿ⁄X[ÿ€‹ôHH⁄]€⁄[î⁄Y€ò[ú€ÿ⁄X[ÿ€‹ôKàÀ»çKéKçÕH8†%ô\Ÿ\ùôH[ùûHÿ€‹ôHõ‹à›]€€YH]öXù][€Çà[ùûTÿ€‹ôHH⁄]€⁄[î⁄Y€ò[ô[ùûTÿ€‹ôKàÀ»çKéKçåN8†%ÿ\\ôHôX[[ùûH€€ù^õ‹àY\]ôSX\õö[ô—[ô⁄[ôBà[ùûPù^Tô\‹›\ôT›H⁄]€⁄[ë[ùûNLÃåõÿúŸ\ùò][€äòù^Tò][»äKà[ùûPYŸSZ[ù]\»H⁄]€⁄[ë[ùûNLÃåõÿúŸ\ùò][€äù⁄Ÿ[êYŸHäKà[ùûR€\ê€›[ùH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ìò]]ôQ[ùûP€€ù^LÃåö€\ê€›[ù
⁄]€⁄[ë[ùûNLÃå
Kà[ùûU‹€\î›H⁄]€⁄[ë[ùûNLÃåõÿúŸ\ùò][€äö€\ê€€ò»äKà[ùûTùYÿ⁄X⁄‘ÿ€‹ôHH⁄]€⁄[ë[ùûNLÃåõÿúŸ\ùò][€äúùYÿ⁄X⁄»äKà[ùûQ[XQò[î›]HH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]êY\]ôQ[ùûU⁄]ô\‹ŒLçÀô[XSò[YNLç ⁄]€⁄[ë[ùûNLÃåõÿúŸ\ùò][€äô[XQò[àäJKà[ùûR€\ë‹õ››ò]HH⁄]€⁄[ë[ùûNLÃåõÿúŸ\ùò][€äö€\ë‹õ››äKà[ùûUõ€[YU\ŸH⁄]€⁄[ë[ùûNLÃåõÿúŸ\ùò][€äùõ€[YLç\ŸäKà[ùûS[€Y[ù[HHù[à[ùûQ‹òYX][€îõŸ‹ô\‹»H⁄]€⁄[ë[ùûNLÃåõÿúŸ\ùò][€äòõ€ô[ô–›\ùôHäKà[ùûP€€ù^LÃåH⁄]€⁄[ë[ùûNLÃåà
Bà
Bà€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ìò]]ôQ[ùûTõ⁄ôX›[€éLÃåúôYúô\⁄ô\öYöYY
À⁄]€⁄[ê][\Y
BàYà
⁄]€⁄[ë[ùûNLÃåò€€ôö\õYY	âà⁄]€⁄[ë[ùûNLÃåôX⁄\⁄[€ìX\öŸ]ÿ\\ŸOHù[
Bà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì^Y\ïò[ú⁄][€ìX[òYŸ\ãúôY⁄\›\î‹⁄][€äàÀõZ[ùÀúﬁ[Xõ€€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì^Y\ïò[ú⁄][€ìX[òYŸ\ãïòY[ô”^Y\ãî“U”“Sãà⁄]€⁄[ë[ùûNLÃåôX⁄\⁄[€ìX\öŸ]ÿ\\Ÿô\]Z\ôSõ›ù[
⁄]€⁄[ë[ùûNLÃåô[ùûTöXŸU\Ÿ
JBàH[ŸH¬à\úõ‹ìŸŸŸ\ãùÿ\õäêõ›Ÿ\ùöXŸHãº'‰™H“U”“SàïVHYõ›‹[à‹⁄][€àõ‹à	›Àúﬁ[Xõ€H8†%⁄⁄\[ô»⁄]€⁄[ïòY\êRHôY⁄\›ò][€àäBàBààÀ»ô[X\ŸH\õZ]àö[ò[^X›][€î\õZ]úô[X\ŸQ^X›][€äÀõZ[ù
BààÀ»çåNàôX€‹ôòYHõ‹àX\õö[ô¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀëõZYX\õö[ô–RKúôX€‹ôòYT›\ù

Bààò[õ€››ò\Xô[HYà
€€KõYôXﬁX€Xõ›ô[ô⁄[ôKîù[ù[YS[ŸP]]‹ö]Kö\‘\\ä
H	âàõ‹òŸPõ€››ò\[ùûJHà‘TTó–ì”’’êTHà[ŸHàÇàÀ»çKéKçÃH8†%⁄\ôHVP»õ‹ô[ú⁄X»€›[ù\àõ‹à⁄]€⁄[à[ôBàÀ»
ÿ\»€õH⁄\ôY[àQSQW‘‘SëH]X]ö[ô»VPœL⁄[à⁄]€⁄[àò[äBàûH¬àõ‹ô[ú⁄X”ŸŸŸ\ãô^X àX›[€àHYà
ŸôÀú\\ì[ŸJHîTTó–ïVHà[ŸHìUëW–ïVHãàﬁ[Xõ€HÀúﬁ[Xõ€àöY[»Hõ[ôOT“U”“Sà⁄^ôOIÿYù\›Y⁄^ôKôõ]
 _Iõ€››ò\Xô[Çà
BàHÿ]⁄
Œàõ›ÿXõJHﬂBàYŸ º'‰™H“U”“SàïVIõ€››ò\Xô[à	›Àúﬁ[Xõ€Hà
¬àâ‹⁄]€⁄[î⁄Y€ò[õ][ò⁄]õ‹õKô[[⁄ö_Hà
¬àó		 Àõ\›Xÿ\ÃWÃ
Kù“[ù

_R»Xÿ\à
¬àâÿYù\›Y⁄^ôKôõ]
 _H””à
¬àâ⁄Yà
ŸôÀú\\ì[ŸJHîTTàà[ŸHìUëHüHãÀõZ[ù
BàH[ŸH¬à\õZ]ôYù\ŸYX⁄Ÿ]ŒM
î“U”“SàãÀúﬁ[Xõ€⁄]€⁄[ê][\Y
BàÀ»çKéKççÕ»8†%ö[ò[⁄[[ùYõ‹⁄[ù€àBàÀ»“U”“Sà[ôH
H]]‹ö^ô\àôZôX›[€ÇàÀ»òXŸJKà›\ôòXŸ\»ò[õ›\à^Y\à\»ù^Z[ô¬àÀ»\»ÿ[YHZ[ùà€»‹\ò]‹ú»ÿ[àŸYH€›àÀ»€€ù[ù[€à⁄]›]‹ô\Z[ô»XùY»Ÿ‹ÀÇàûH¬àõ‹ô[ú⁄X”ŸŸŸ\ãôÿ]Jàõ‹ô[ú⁄X”ŸŸŸ\ãîT—KìSëW—UêSàÀúﬁ[Xõ€à[›»Hò[ŸKàôX\€€àHêUUó‘êP—H[õ›\ã[[ôH[ôOT“U”“SàÇà
BàHÿ]⁄
Œàõ›ÿXõJHﬂBàÀ»ô[X\ŸH]]‹ö^ô\ã€[ôHÿ⁄‹»⁄[òŸHŸHYâ›^X›]Bàô[X\ŸT⁄]€⁄[ê][\åÃ
îTìRU–ì–“—Qãô[X\ŸT\õZ]Hò[ŸKô[X\ŸP]]HùYJBàBàHÀ»[ô]]ô\›[ö\—^X›]XõJ
BàBàHÀ»çKéKçŒLéà€‹ŸH[ŸHŸàå“\ôôZôX›õ‹î⁄]€⁄[à›X\ô
‹\ò]‹à]Y]][H
BàHÀ»çKéKåLŒà€‹ŸH[ŸHŸà\P€€\ŸQ]X›Y›X\ôàBàHÀ»€‹ŸHëÀ\ô\]Z\ôY[ŸH
“U”“SàçKéKçé
BàHÿ]⁄
ÿ—^à^Ÿ\[€äH¬à\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHãº'‰™H‘“U”“SóH	›Àúﬁ[Xõ€HTîì‘à	‹ÿ—^õY\‹ÿYŸ_HäBàô[X\ŸT⁄]€⁄[ê][\åÃ
ëV—TS”àäBàBàBàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»Së⁄]€⁄[à]ò[X][€ÇàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dààÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»8¶(;Ó#»HPSíTSUQHöYHX[ö\[][€à[\»ôYõ‹ôHH[\àÀ»[ù\ú»⁄Ÿ[ú»’Tà^Y\ú»ì–“Œàù[ô\Àÿ\⁄òY\À⁄[H[\¬àÀ»\ô[Z[ù]H[YH^]8†%X[ö\[]‹ú»€â›ÿZ]àÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»çKéKçH8†%å»\»õ›»HY[YH]]‹ö]Kàÿ[YHåÀ\ôXYHÿ]BàÀ»\»[€€ú⁄›8†%HX[ö\[]Y⁄Y€ò[›[ôYY»å»\›ôX[BàÀ»ù]å —ë»›€à^X›][€à⁄[à[òXõYÇàÀ»çKéKçéà8†%X[ö\[]Yù[ú»S”ë‘“QHåÀõ›\»Hå»ò[òX⁄ÀÇàÀ»H€ÿ]HJå—[òXõY	âàå‘ôXYJHYX[ùX[ö\[]YòY\êRHô]ô\ÇàÀ»ò[àôXÿ]\ŸHå»\»[ÿ^\»ôXYK⁄[[ò⁄[ô»H[ù\ôHòY\ãÇàò[X[ö\[]Y[ôP[›ŸY\–ﬁX€HH]Àú‹⁄][€ãö\”‹[à	âà⁄›[ù[êù^S[ôQõ‹êﬁX€JÀìPSíTSUQãﬁX€Tö[X\ûS[ôKﬁX€T⁄Y]LåäBàYà
X[ö\[]Y[ôP[›ŸY\–ﬁX€H	âà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀìX[ö\[]YòY\êRKö\—[òXõY

JH¬àÀ»çKéKåMNH8†%[Z]SëW—UêS€õHYù\àö[X\ûK[[ôH›\ô\‹⁄[€ãÇàûH¬àõ‹ô[ú⁄X”ŸŸŸ\ãú\ŸJàõ‹ô[ú⁄X”ŸŸŸ\ãîT—KìSëW—UêSàÀúﬁ[Xõ€àõ[ôOSPSíTSUQ\\èIÿŸôÀú\\ì[Ÿ_HXÿ\I›Àõ\›Xÿ\ù“[ù

_H\OI›Àõ\›\]ZY]U\Ÿù“[ù

_Hù[ôTö\⁄œI›ÀúÿYô]Kòù[ôTö\⁄ﬂHÿ€‹ôOI›Àô[ùûTÿ€‹ô_HÇà
BàHÿ]⁄
Œàõ›ÿXõJHﬂBàûH¬àò[X[ö\ù[ôT›HÀúÿYô]Kôö\ú›õÿ⁄‘›\T›ùZŸRYà»]èHåHŒàåàò[X[ö\⁄Y€ò[H[ôQ€‹éLJ‹X⁄X[\›[ú]\ö]NLçÀõX[ö\[]YLç àÀ‹X⁄X[\›X\öŸ][ú]ŒLåãôõ‹êﬁX€NLåäﬁX€T⁄Y]Låã Kà€€KõYôXﬁX€Xõ›ô[ô⁄[ôKîù[ù[YS[ŸP]]‹ö]Kö\‘\\ä
JKÀõZ[ù
BÇàÀ»çKåçÃŒH8†%Xô[Y[ôHÿ€‹NàPSíTSUQ\ÿXõY^]»€õH\»[ôKÇàYà
X[ö\⁄Y€ò[ú⁄›[[ù\à	âàX[ö\[]Yù^Y\ë[òXõYÕåJ
JHù[àX[ö\[ùûMÃŒP¬àÀ»çKéKåLLL8†%UPSUK[€õH€€ùZ[õY[ù]\›\[àëQì‘ëHëÀÇàÀ»çKéKåLLõÿ⁄ŸYPSíT]\ãù]HLLô\‹ù›[àÀ»⁄›ŸYX›]ôHõ€ãTUPSUHëœMãà»õ›ÿ[ëÀÿ]]Ÿ^X¬àÀ»⁄[HUPSUK[€õH\»X›]ôN»[Z]›\ô\‹ŸYë»[[Y]ûH€õKÇàYà
ù[ù[YP€€ôöY”›ô\õ^Kö\”[ôQ\ÿXõY
ìPSíTSUQäJH¬àûH¬àõ‹ô[ú⁄X”ŸŸŸ\ãú\ŸJàõ‹ô[ú⁄X”ŸŸŸ\ãîT—KëëÀàÀúﬁ[Xõ€àú]SPSíT›\ô\‹ŸY]ùYHôX\€€èTUPSUW””ìW‘ëW—ë»Çà
Bàõ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€JàîUPSUW””ìW‘ëW—ë◊–ì–“—Qãàõ[ôOSPSíTSUQﬁ[Xõ€I›Àúﬁ[Xõ€HZ[ùI›ÀõZ[ùùZŸJL
_HÇà
BàHÿ]⁄
Œàõ›ÿXõJHﬂBàô]\õêX[ö\[ùûMÃŒHÀ»çKåçÃŒH8†%[ôK[ÿÿ[»VëT‘À‘ì“ëP’‘”íTTà›[ù[ÇàBàÀ»çKéKçé8†%ë»ÿ]Hõ‹àX[ö\]àò[X[ö\ô»HûH¬àô”›]€€YP€€ù[ùZ]NNMÀô]ò[X]Jà»HÀàÿ[ôY]HH[ôT]X[YöYYù^QX⁄\⁄[€ä[ôTÿ€‹ôYò\ŸMÃŒJX⁄\⁄[€ãX[ö\⁄Y€ò[õX[ö\ÿ€‹ôKù—›XõJ
KX[ö\⁄Y€ò[õX[ö\ÿ€‹ôKù—›XõJ
JKìPSíTSUQã€€ôöY[òŸQõ€‹àHX[ö\⁄Y€ò[õX[ö\ÿ€‹ôKù—›XõJ
K\]ZY]U\ŸHÀõ\›\]ZY]U\ŸZ[ùõ‹îõÿôHHÀõZ[ù
Kà[ôTÿ€‹ôHHX[ö\⁄Y€ò[õX[ö\ÿ€‹ôKù—›XõJ
Kà€€ôöY»HŸôÀàõ‹‹ŸY⁄^ôT€€HX[ö\⁄Y€ò[ú‹⁄][€î⁄^ôT€€àúòZ[àH^X›]‹ãòúòZ[ãàòY[ô”[ŸUY»HûH»[ŸT‹X⁄YöX—ÿ]\Àôúõ€UòY[ô”[ŸJìPSíTSUQäHHÿ]⁄
Œà^Ÿ\[€äH»ù[Kà‹X⁄X[\›[ôHHìPSíTSUQãà
BàHÿ]⁄
ô—^à^Ÿ\[€äH¬à\úõ‹ìŸŸŸ\ãùÿ\õäêõ›Ÿ\ùöXŸHãº'„´H”PSíTHë»\úõ‹éà	Ÿô—^õY\‹ÿYŸ_H8†%[ùûHôYù\ŸYäBàù[àBàÀ»çKéKçéH8†%ù[\ë»õ‹ô[ú⁄X»€›[ù\àõ‹àPSíT]àûH¬àÀ»çKåçéNM»8†%”ëHõ‹ô[ú⁄X»õ›»\àë»X⁄\⁄[€ãõ›€ÀàBàÀ»\ŸJ
Hÿ[]›€Ÿ\ôHÿ\úöYYHÿ[YHô\ôX›\»BàÀ»ÿ]J
Hÿ[ô[›»]€»]ô\ûHX⁄\⁄[€à‹õ›H€»T—K—ë¬àÀ»õ›‹»[ôù[\Y\ŸP€›[ù÷»ëë»óH⁄XŸKà]H[›ô\»€ù»BàÀ»ÿ]HôX\€€à€»€ëÿ]H›[Ÿ\»H\ã[[ôHXÿ€›[ù[ôÀÇàõ‹ô[ú⁄X”ŸŸŸ\ãôÿ]Jõ‹ô[ú⁄X”ŸŸŸ\ãîT—KëëÀÀúﬁ[Xõ€à[›»HX[ö\ôœÀòÿ[ë^X›]J
HOHùYKàôX\€€àH
X[ö\ôœÀõ]»çÃåL»OÇàÀ»çKåçÃåL»0©–W‘ëQïT–S‘ëPT””ëQ”“◊“T◊–W‘ëQïT–S’“U”ì◊‘ëPT””ãÇàÀ»ÿ[ë^X›]J
H\»ò[ŸH⁄[ô]ô\à⁄›[òYH\»ò[ŸK]ô[à⁄]àÀ»õÿ⁄‘ôX\€€àOHù[
ö[ò[X⁄\⁄[€ëÿ]NçåJKàH€Œàõ⁄»òàÀ»\ôYõ‹ôHŸŸŸYHŸ[ùZ[ôHì–“»ôX\€€ôYõ⁄»à8†%éŸàÃàë¬àÀ»õÿ⁄‹»€àH‹\ò]‹â‹»KåçÃåLàù[ãKôKàH›ô\ù⁄[Z[ô¬àÀ»XZõ‹ö]HŸàôYù\ÿ[»Ÿ\ôH[ùòXŸXXõKà\õ›ò[ôX\€€à\»BàÀ»öY[]^Z[ú»H⁄›[òYOYò[ŸHô\ôX›[ôàÀ»ö[ò[X⁄\⁄[€ëÿ]NçŒçMHSëPQHò[òX⁄»»]õ‹àHôZôX›àÀ»^€õ€^Kàÿ[YHò[òX⁄»\ôN»[[Y]ûH€õKõ»ô\ôX›⁄[ôŸ\ÀÇàçÃåLÀòõÿ⁄‘ôX\€€àŒàçÃåLÀò\õ›ò[ôX\€€ãöYêõ[ö»»ëë◊”ì◊‘ëPT””óÕÃåL»àBàHŒàëë◊’ëTëP’–Pî—SïÕÃåL»äH
»à]SPSíTäBàHÿ]⁄
Œàõ›ÿXõJHﬂBàÀ»çKéKçéLH8†%ë»[Ÿ[]\ÀŸ\»õ›\ôZ⁄[X[ö\⁄Y€ò[¬àò[X[ö\ô‘›ùX›\ò[HX[ö\ô»OHù[	âà[X[ö\ôÀòÿ[ë^X›]J
H	âÇàX[ö\ôÀòõÿ⁄‘ôX\€€èÀõ]»]ò€€ùZ[ú ìTURQUHäH]ò€€ùZ[ú ìS‘ïQ◊‘ì–êPíSUHäH]ò€€ùZ[ú ê”‘W’êQHäH]ò€€ùZ[ú ëSQTë—Sê÷W‘’‘äHHOHùYBàò[X[ö\ô‘õÿôHHX[ö\ô»OHù[	âà[X[ö\ôÀòÿ[ë^X›]J
H	âà[X[ö\ô‘›ùX›\ò[àYà
X[ö\ô‘›ùX›\ò[
H¬à\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãº'Ê™»ë»’ïP’TêSì–“»€àPSíTà	›Àúﬁ[Xõ€H	€X[ö\ôœÀòõÿ⁄‘ôX\€€àŒàôô◊ÿõÿ⁄»üHäBàôZôX›[€ï[[Y]ûKúôX€‹ô
ìPSíT—ë»ãX[ö\ôœÀòõÿ⁄‘ôX\€€àŒàôô◊ÿõÿ⁄»äBàH[ŸH¬àYà
X[ö\ô‘õÿôJH¬à\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHã∏¶®;Ó#»ë»“VëKTëQP—H€àPSíTà	›Àúﬁ[Xõ€H	€X[ö\ôœÀòõÿ⁄‘ôX\€€àŒàôô◊ÿÿ]][€àüHõÿôHòYHäBàôZôX›[€ï[[Y]ûKúôX€‹ô
ìPSíT—ë◊‘ì–ëHãX[ö\ôœÀòõÿ⁄‘ôX\€€àŒàôô◊ÿÿ]][€àäBàBàò[X[ö\]]ô\›[HòYP]]‹ö^ô\ãò]]‹ö^ôJàô—X⁄\⁄[€çŒÕHHX[ö\ôÀ⁄Ÿ[î›]MŒÕHHÀàZ[ùHÀõZ[ùàﬁ[Xõ€HÀúﬁ[Xõ€àÿ€‹ôHHX[ö\ôœÀôYôôX›]ôQ[ùûTÿ€‹ôMÕé»ŒàX[ö\⁄Y€ò[õX[ö\ÿ€‹ôKà€€ôöY[òŸHHX[ö\ôœÀò€€ôöY[òŸHŒàX[ö\⁄Y€ò[õX[ö\ÿ€‹ôKù—›XõJ
Kà]X[]HHX[ö\ôœÀú]X[]HŒàìPSíTSUQãà\‘\\ì[ŸHHŸôÀú\\ì[ŸKàô\]Y\›Yõ€⁄»HòYP]]‹ö^ô\ãë^X›][€êõ€⁄ÀìPSíTSUQÀ»çKçãéà\ŸHPSíTSUQõ€⁄»»û\\‹»ùYÿ⁄X⁄¬àùYÿ⁄X⁄‘ÿ€‹ôHHÀúÿYô]KúùYÿ⁄X⁄‘ÿ€‹ôKùZŸRYà»]èHHŒàLà\]ZY]HHÀõ\›\]ZY]U\Ÿà\–ò[õôYHò[õôY⁄Ÿ[úÀö\–ò[õôY
ÀõZ[ù
KàôTô\€€ôY⁄^ôT€€HX[ö\ôœÀú⁄^ôT€€ŒàX[ö\⁄Y€ò[ú‹⁄][€î⁄^ôT€€à
BÇàYà
[X[ö\]]ô\›[ö\—^X›]XõJ
JH¬à\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHã∏¶(;Ó#»”PSíTH	›Àúﬁ[Xõ€H	⁄Yà
X[ö\]]ô\›[ö\‘⁄Y›”€õJ
JHî“Q’◊””ìHà[ŸHîëRëP’QüH	€X[ö\]]ô\›[úôX\€€üHäBàYà
[X[ö\]]ô\›[ö\‘⁄Y›”€õJ
JHôZôX›[€ï[[Y]ûKúôX€‹ô
ìPSíTãX[ö\]]ô\›[úôX\€€äBàH[ŸH¬àò[X[ö\][\YHX[ö\]]ô\›[ò][\Yàò[X[ö\]]‹ö^ôY⁄^ôMŒÕHHô\]Z\ôSõ›ù[
X[ö\]]ô\›[ô^X›][€í[ù[ùŒÕJKúô\€€ôY⁄^ôBà\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHã∏¶(;Ó#»”PSíTH	›Àúﬁ[Xõ€HSïTàà
¬àúÿ€‹ôOI€X[ö\⁄Y€ò[õX[ö\ÿ€‹ô_Hà
¬àòù[ôOI€X[ö\ù[ôT›ù“[ù

_IHà
¬àòúI›Àõ\›ù^Tô\‹›\ôT›ù“[ù

_IHà
¬àõ[€OI Àõ[€Y[ù[HŒàå
Kù“[ù

_IHà
¬àú⁄^ôOI‘›ö[ôÀôõ‹õX]
âKçàãX[ö\]]‹ö^ôY⁄^ôMŒÕJ_H””à
¬àâ⁄Yà
ŸôÀú\\ì[ŸJHîTTàà[ŸHìUëHüHäBÇàò[X[ö\‹[ôYH^X›]‹ãú⁄]€⁄[êù^Jà»HÀà⁄^ôT€€HX[ö\]]‹ö^ôY⁄^ôMŒÕKàÿ[]€€HYôôX›]ôPò[[òŸKàÀ»çKåçåM8†%X]⁄X[ö\[]YòY\êRHX⁄Y]òXõHŸ[€Y]ûKÇàZŸTõŸö]›HMåà›‹‹‹‘›HLLKåàÿ[]Hÿ[]à\‘\\àH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKîù[ù[YS[ŸP]]‹ö]Kö\‘\\ä
KÀ»çKéKåMMå»8†%ù[ù[YH]]‹ö]Kõ››[HŸô¬à][ò⁄]õ‹õHH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKô]X›]õ‹õJÀú€›\òŸJKàö\⁄”]ô[H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKîö\⁄”]ô[ëVëSQKàö[ò[]TôX⁄X⁄ŸYHùYKà][\YHX[ö\][\Yà[ùûTÿ€‹ôHHX[ö\⁄Y€ò[õX[ö\ÿ€‹ôKà[ùûP€€ôöY[òŸHHX[ö\⁄Y€ò[õX[ö\ÿ€‹ôKà^X›][€ì[ôHHìPSíTSUQãà
BÇààYà
[X[ö\‹[ôY
H¬à\úõ‹ìŸŸŸ\ãùÿ\õäêõ›Ÿ\ùöXŸHãìPSíTSUQ	›Àúﬁ[Xõ€HïVW”ì’”‘SëQô[X\ŸH]]‹\õZ]»õ»[ôHôY⁄\›ò][€àäBàûH»õ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€JìSëW–ïVW”ì’”‘SëQ‘ëSPT—Qãõ[ôOSPSíTSUQﬁ[Xõ€I›Àúﬁ[Xõ€HZ[ùI›ÀõZ[ùùZŸJL
_HäHHÿ]⁄
Œàõ›ÿXõJHﬂBàûH»[ôQ^X›][€ê€€‹ô[ò]‹ãúô[X\ŸRYîö[X\ûJÀõZ[ùìPSíTSUQãêïVW”ì’”‘SëQäHHÿ]⁄
Œàõ›ÿXõJHﬂBàûH»ö[ò[^X›][€î\õZ]úô[X\ŸQ^X›][€äÀõZ[ù
HHÿ]⁄
Œàõ›ÿXõJHﬂBàûH»òYP]]‹ö^ô\ãúô[X\ŸT‹⁄][€äÀõZ[ùêïVW”ì’”‘SëQãòYP]]‹ö^ô\ãë^X›][€êõ€⁄ÀìPSíTSUQ
HHÿ]⁄
Œàõ›ÿXõJHﬂBàô]\õÇàBàò[X›X[X[ö\[ùûHHÀú‹⁄][€ãô[ùûTöXŸKùZŸRYà»]àHŒàÀúôYÇàYà
Àú‹⁄][€ãö\”‹[äH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀìX[ö\[]YòY\êRKòY‹⁄][€äà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀìX[ö\[]YòY\êRKìX[ö\[]Y‹⁄][€äàZ[ùHÀõZ[ùàﬁ[Xõ€HÀúﬁ[Xõ€à[ùûTöXŸHHX›X[X[ö\[ùûKà[ùûT€€HX[ö\]]‹ö^ôY⁄^ôMŒÕKà[ùûU[YHHﬁ\›[Kò›\úô[ù[YSZ[\ 
KàÀ»çKåçåM8†%X]⁄X[ö\[]YòY\êRI‹»X⁄Y]òXõBàÀ»õ›[òŸHŸ[€Y]ûKà›[HçKÀMH\ôH›ô\úõŸHH€\‹À[]ô[àÀ»MÀLLHö^[ôÿ]\ŸY[\‹‹⁄XõH\ôŸ]»õ⁄\ŸK]Y⁄›‹ÀÇàZŸTõŸö]›HMåà›‹‹‹‘›HLLKåàX[ö\ÿ€‹ôHHX[ö\⁄Y€ò[õX[ö\ÿ€‹ôKàù[ôT›HX[ö\ù[ôT›àù^Tô\‹›\ôHHÀõ\›ù^Tô\‹›\ôT›à\‘\\àH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKîù[ù[YS[ŸP]]‹ö]Kö\‘\\ä
KÀ»çKéKåMMå»8†%ù[ù[YH]]‹ö]Kõ››[HŸô¬à
Bà
BààÀ»çKçãéíVàõ›YûHå»^‹›\ôH›X\ô¬àYà
Àú‹⁄][€ãú]U⁄Ÿ[ààåÀú‹⁄][€ãú[ô[ô’ô\öYûHÀú‹⁄][€ãö\”‹[äH€€KõYôXﬁX€Xõ›ùåÀïå—[ô⁄[ôSX[òYŸ\ãõ€î‹⁄][€ì‹[ôY
ÀõZ[ù
BÇàÀú‹⁄][€ãùòY[ô”[ŸHHìPSíTSUQÇàÀú‹⁄][€ãùòY[ô”[ŸQ[[⁄öHH∏¶(;Ó#»ÇÇàYŸ ∏¶(;Ó#»PSíTà	›Àúﬁ[Xõ€Hÿ€‹ôOI€X[ö\⁄Y€ò[õX[ö\ÿ€‹ô_Hà
¬àï
ÃçIH”MIHZ[àX^à
¬àâ⁄Yà
ŸôÀú\\ì[ŸJHîTTàà[ŸHìUëHüHãÀõZ[ù
BàBàBàHÀ»€‹ŸHëÀ\ô\]Z\ôY[ŸH
PSíTçKéKçé
BàHÿ]⁄
X[ö\^à^Ÿ\[€äH¬à\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHã∏¶(;Ó#»”PSíTH	›Àúﬁ[Xõ€HTîì‘à	€X[ö\^õY\‹ÿYŸ_HäBàBàBàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»SëX[ö\[]YòY\êRH]ò[X][€ÇàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dÇàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»<'‰™|'Ê†à“U”“SàVëT‘»H]ZX⁄»[€Y[ù[HöY\»õ‹àÃ	J»õŸö]¬àÀ»€õH]ò[X]\»⁄Ÿ[ú»]\ôHSëPQH[\[ô»\ôàÀ»çKåàíVà]\›⁄X⁄»YàôX\›\ûH[ôXYH\»H‹⁄][€àBàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»çKåçNM8†%VëT‘»PTìHUUÀTUT—H–UH
‹\ò]‹à
KàZ\úõ‹ú¬àÀ»HPSíTSUQÿ]H]õ›Ÿ\ùöXŸNéLåMà
»⁄Ÿ[îÿYô]P⁄X⁄Ÿ\éçÀÇàÀ»ö[‹àùZ[»€õH[ôõ‹òŸYH]\ŸH[ú⁄YHö[ò[X⁄\⁄[€ëÿ]KàÀ»⁄X⁄YX[ùVëT‘»›[ù\õôY‘H€à⁄]€⁄[ë^ô\‹Àô]ò[X]BàÀ»[ô\ã]⁄Ÿ[àÿ€‹ôH€‹ö»]ô[à⁄[àH[ôHÿ\»]\ŸYà[›ôBàÀ»H⁄X⁄»»H‹ŸàHVëT‘»]€»]\ŸY[ô\»€‹›àÀ»\»õ›[ôÀÇàYà
[ôP]]‘]\ŸQ›X\ôö\‘]\ŸY
ëVëT‘»äJH¬àò[]õ›ç»HûH»€€KõYôXﬁX€Xõ›ô[ô⁄[ôKõX\õö[ôÀïX›X‘›⁄]⁄\ãúõ›]Qõ‹ì[ôTô\‹›\ôJëVëT‘»ãÀô[ùûTÿ€‹ôKù“[ù

Kô^ô\‹◊‹]\ŸHäKõò[YHHÿ]⁄
Œàõ›ÿXõJH»ïSí”ì’”ààBàûH¬àõ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€JëVëT‘◊”SëW’P’P◊‘Uì’Õç»ãúﬁ[Xõ€I›Àúﬁ[Xõ€HZ[ùI›ÀõZ[ùùZŸJL
_HX›XœI]õ›ç»X›[€èX€€ù[ùYW‹ÿ[YW€[ôHäBà\[[ôRX[€€X›‹ãõXô[[ò ëVëT‘◊”SëW’P’P◊‘Uì’Õç»äBàHÿ]⁄
Œàõ›ÿXõJHﬂBàBàò[^ô\‹”[ôP[›ŸY\–ﬁX€HH]Àú‹⁄][€ãö\”‹[à	âà⁄›[ù[êù^S[ôQõ‹êﬁX€JÀëVëT‘»ãﬁX€Tö[X\ûS[ôKﬁX€T⁄Y]LåäBàYà
^ô\‹”[ôP[›ŸY\–ﬁX€H	âà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ë^ô\‹Àö\—[òXõY

JH¬àûH¬àõ‹ô[ú⁄X”ŸŸŸ\ãú\ŸJàõ‹ô[ú⁄X”ŸŸŸ\ãîT—KìSëW—UêSàÀúﬁ[Xõ€àõ[ôOQVëT‘»\\èIÿŸôÀú\\ì[Ÿ_HXÿ\I›Àõ\›Xÿ\ù“[ù

_H\OI›Àõ\›\]ZY]U\Ÿù“[ù

_Hÿ€‹ôOI›Àô[ùûTÿ€‹ô_HÇà
BàHÿ]⁄
Œàõ›ÿXõJHﬂBàÀ»çKçÀéà^ô\‹»ù[ú»[ô\[ô[ùKù]çKååŒM»õ›]\»]õ›Y⁄àÀ»H⁄\ôYõ›[ôY[ôHÿ]H€»€›ô\òYŸHô\‹ù»õ›ôH]\»[]ôKÇàûH¬àÀ»ò]]ôH€€ù[ùX][€ã‹ô\‹›\ôHÿ€‹ö[ô»›€ú»H€Ÿù‹‹ù[ö]HX⁄\⁄[€ãÇàÀ»ô]Z[àH\⁄Xÿ[ÿ\ÿ€‹N»õ»ŸX€€ô[€Y[ù[Hÿ]HX^Hô]ô[ùH›\úô[ùò]]ôH‹[ö[€àôXX⁄[ô»]»€‹ãÇàò[^ô\‹“[ìXÿ\ò[ôŸHHÀõ\›Xÿ\[àWÃåãåÃÃåÀ»çKéKåMLéàíÀOåRÀX]⁄⁄]€⁄[ë^ô\‹»õ€‹à
XY\]ZY]ö^
Bàò[^ô\‹’[ö€õ›€ìXÿ\⁄»HÀõ\›Xÿ\Hå	âàÀõ\›\]ZY]U\ŸèHWÃåàò[\‹Ÿ\‘ôQö[\àH^ô\‹“[ìXÿ\ò[ôŸH^ô\‹’[ö€õ›€ìXÿ\⁄¬ààYà
\\‹Ÿ\‘ôQö[\äH¬àÀ»çKéKåLMéàõ›YXY€õ‹›X»€»H\Ÿ\àÿ[àŸYH“BàÀ»^ô\‹»ô]ô\à]X[YöY\»[ú›XYŸà⁄[[ù⁄⁄\Çàò[Xÿ\HÀõ\›Xÿ\ù“[ù

Bàò[ôX\€€àH⁄[à¬àY^ô\‹“[ìXÿ\ò[ôŸH	âàY^ô\‹’[ö€õ›€ìXÿ\⁄»OÇàYà
Àõ\›Xÿ\Hå
HõXÿ\][ö€õ›€à\OI	›Àõ\›\]ZY]U\Ÿù“[ù

_H	R»Çà[ŸHYà
Àõ\›Xÿ\WÃ
HõXÿ\W		Xÿ\	R»Çà[ŸHõXÿ\W		Xÿ\à	Ã»Çà[ŸHOàù[ö€õ›€àÇàBàŸ”^Y\î⁄⁄\
º'‰™|'Ê†àVëT‘»ãÀúﬁ[Xõ€ÀõZ[ùôX\€€äBàH[ŸH¬àò[^ô\‹‘⁄Y€ò[H[ôQ€‹éLJ‹X⁄X[\›[ú]\ö]NLçÀô^ô\‹ŒLç àÀ‹X⁄X[\›X\öŸ][ú]ŒLåãôõ‹êﬁX€NLåäﬁX€T⁄Y]Låã JKÀõZ[ù
BÇàYà
Y^ô\‹‘⁄Y€ò[ú⁄›[öYJH¬àÀ»çKéKåLMéàõ›YXY€õ‹›X»õ‹àÿ€‹ôK\›YŸHôZôX›[€úÀÇàŸ”^Y\î⁄⁄\
º'‰™|'Ê†àVëT‘»ãÀúﬁ[Xõ€ÀõZ[ù^ô\‹‘⁄Y€ò[úôX\€€äBàBàÀ»çKåçÃŒH8†%Xô[Y[ôHÿ€‹NàVëT‘À[ÿÿ[ôYù\ÿ[»^]€õH\»[ôKÇàYà
^ô\‹‘⁄Y€ò[ú⁄›[öYJHù[à^ô\‹—[ùûMÃŒP¬àÀ»çKéKåLLL8†%UPSUK[€õH€€ùZ[õY[ù]\›\[àëQì‘ëHëÀÇàÀ»çKéKåLLõÿ⁄ŸYVëT‘»]\ãù]HLLô\‹ù›[àÀ»⁄›ŸYX›]ôHõ€ãTUPSUHëœMMKà»õ›ÿ[ëÀÿ]]Ÿ^X¬àÀ»⁄[HUPSUK[€õH\»X›]ôN»[Z]›\ô\‹ŸYë»[[Y]ûH€õKÇàYà
ù[ù[YP€€ôöY”›ô\õ^Kö\”[ôQ\ÿXõY
ëVëT‘»äJH¬àûH¬àõ‹ô[ú⁄X”ŸŸŸ\ãú\ŸJàõ‹ô[ú⁄X”ŸŸŸ\ãîT—KëëÀàÀúﬁ[Xõ€àú]QVëT‘»›\ô\‹ŸY]ùYHôX\€€èTUPSUW””ìW‘ëW—ë»Çà
Bàõ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€JàîUPSUW””ìW‘ëW—ë◊–ì–“—Qãàõ[ôOQVëT‘»ﬁ[Xõ€I›Àúﬁ[Xõ€HZ[ùI›ÀõZ[ùùZŸJL
_HÇà
BàHÿ]⁄
Œàõ›ÿXõJHﬂBàô]\õê^ô\‹—[ùûMÃŒHÀ»çKåçÃŒH8†%[ôK[ÿÿ[»ì“ëP’‘”íTTà›[ù[ú¬àBàÀ»çKéKçé8†%ë»ÿ]Hõ‹à^ô\‹»]àò[^ô\‹—ô»HûH¬àô”›]€€YP€€ù[ùZ]NNMÀô]ò[X]Jà»HÀàÿ[ôY]HH[ôT]X[YöYYù^QX⁄\⁄[€ä[ôTÿ€‹ôYò\ŸMÃŒJX⁄\⁄[€ã^ô\‹‘⁄Y€ò[ò€€ôöY[òŸKù—›XõJ
K^ô\‹‘⁄Y€ò[ò€€ôöY[òŸKù—›XõJ
JKëVëT‘»ã€€ôöY[òŸQõ€‹àH^ô\‹‘⁄Y€ò[ò€€ôöY[òŸKù—›XõJ
H àçKåçÃŒNà[ùLLÿ\»
åL
ãÀ\]ZY]U\ŸHÀõ\›\]ZY]U\ŸZ[ùõ‹îõÿôHHÀõZ[ù
Kà[ôTÿ€‹ôHH^ô\‹‘⁄Y€ò[ò€€ôöY[òŸKù—›XõJ
KÀ»[ùLLà€€ôöY»HŸôÀàõ‹‹ŸY⁄^ôT€€H^ô\‹‘⁄Y€ò[ú‹⁄][€î⁄^ôT€€àúòZ[àH^X›]‹ãòúòZ[ãàòY[ô”[ŸUY»HûH»[ŸT‹X⁄YöX—ÿ]\Àôúõ€UòY[ô”[ŸJëVëT‘»äHHÿ]⁄
Œà^Ÿ\[€äH»ù[Kà‹X⁄X[\›[ôHHëVëT‘»ãà
BàHÿ]⁄
ô—^à^Ÿ\[€äH¬à\úõ‹ìŸŸŸ\ãùÿ\õäêõ›Ÿ\ùöXŸHãº'Ê†à—VëT‘◊Hë»\úõ‹éà	Ÿô—^õY\‹ÿYŸ_H8†%[ùûHôYù\ŸYäBàù[àBàÀ»çKéKçéH8†%ù[\ë»õ‹ô[ú⁄X»€›[ù\àõ‹àVëT‘»]àûH¬àÀ»çKåçéNM»8†%”ëHõ‹ô[ú⁄X»õ›»\àë»X⁄\⁄[€ãõ›€ÀàBàÀ»\ŸJ
Hÿ[]›€Ÿ\ôHÿ\úöYYHÿ[YHô\ôX›\»BàÀ»ÿ]J
Hÿ[ô[›»]€»]ô\ûHX⁄\⁄[€à‹õ›H€»T—K—ë¬àÀ»õ›‹»[ôù[\Y\ŸP€›[ù÷»ëë»óH⁄XŸKà]H[›ô\»€ù»BàÀ»ÿ]HôX\€€à€»€ëÿ]H›[Ÿ\»H\ã[[ôHXÿ€›[ù[ôÀÇàõ‹ô[ú⁄X”ŸŸŸ\ãôÿ]Jõ‹ô[ú⁄X”ŸŸŸ\ãîT—KëëÀÀúﬁ[Xõ€à[›»H^ô\‹—ôœÀòÿ[ë^X›]J
HOHùYKàôX\€€àH
^ô\‹—ôœÀõ]»çÃåL»OÇàÀ»çKåçÃåL»0©–W‘ëQïT–S‘ëPT””ëQ”“◊“T◊–W‘ëQïT–S’“U”ì◊‘ëPT””ãÇàÀ»ÿ[ë^X›]J
H\»ò[ŸH⁄[ô]ô\à⁄›[òYH\»ò[ŸK]ô[à⁄]àÀ»õÿ⁄‘ôX\€€àOHù[
ö[ò[X⁄\⁄[€ëÿ]NçåJKàH€Œàõ⁄»òàÀ»\ôYõ‹ôHŸŸŸYHŸ[ùZ[ôHì–“»ôX\€€ôYõ⁄»à8†%éŸàÃàë¬àÀ»õÿ⁄‹»€àH‹\ò]‹â‹»KåçÃåLàù[ãKôKàH›ô\ù⁄[Z[ô¬àÀ»XZõ‹ö]HŸàôYù\ÿ[»Ÿ\ôH[ùòXŸXXõKà\õ›ò[ôX\€€à\»BàÀ»öY[]^Z[ú»H⁄›[òYOYò[ŸHô\ôX›[ôàÀ»ö[ò[X⁄\⁄[€ëÿ]NçŒçMHSëPQHò[òX⁄»»]õ‹àHôZôX›àÀ»^€õ€^Kàÿ[YHò[òX⁄»\ôN»[[Y]ûH€õKõ»ô\ôX›⁄[ôŸ\ÀÇàçÃåLÀòõÿ⁄‘ôX\€€àŒàçÃåLÀò\õ›ò[ôX\€€ãöYêõ[ö»»ëë◊”ì◊‘ëPT””óÕÃåL»àBàHŒàëë◊’ëTëP’–Pî—SïÕÃåL»äH
»à]QVëT‘»äBàHÿ]⁄
Œàõ›ÿXõJHﬂBàYà
^ô\‹—ô»OHù[	âàY^ô\‹—ôÀòÿ[ë^X›]J
JH¬à\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãº'Ê™»ë»ëU»€àVëT‘Œà	›Àúﬁ[Xõ€H	Ÿ^ô\‹—ôÀòõÿ⁄‘ôX\€€àŒàôô◊ÿõÿ⁄»üHäBàôZôX›[€ï[[Y]ûKúôX€‹ô
ëVëT‘◊—ë»ã^ô\‹—ôÀòõÿ⁄‘ôX\€€àŒàôô◊ÿõÿ⁄»äBàH[ŸH¬àÀ»ŸX[H^X›⁄^ôHôYõ‹ôH]]‹ö^ò][€ãàHÿ[YHò[YBàÀ»\»\‹ŸY[ò⁄[ôŸY»H^X›]‹àô[›ÀÇàò[^ô\‹—ö[ò[⁄^ôHH^ô\‹—ôœÀú⁄^ôT€€àŒà^ô\‹‘⁄Y€ò[ú‹⁄][€î⁄^ôT€€ò€Ÿ\òŸP]X\›
åJBàÀ»çKåéàUT’⁄X⁄»òYP]]‹ö^ô\àëQì‘ëH[ûH^X›][€Çàò[]]ô\›[HòYP]]‹ö^ô\ãò]]‹ö^ôJàô—X⁄\⁄[€çŒÕHH^ô\‹—ôÀ⁄Ÿ[î›]MŒÕHHÀàZ[ùHÀõZ[ùàﬁ[Xõ€HÀúﬁ[Xõ€àÀ»çKåçÃŒH8†%H[ôI‹»›€àÿ€‹ôKÿ€€ôöY[òŸH
LL
Kõ›BàÀ»öYI‹»\ôŸ]ÿZ[âH[ôH\ôX€ŸYååÇàÿ€‹ôHH^ô\‹—ôœÀôYôôX›]ôQ[ùûTÿ€‹ôMÕé»Œà^ô\‹‘⁄Y€ò[ò€€ôöY[òŸKà€€ôöY[òŸHH^ô\‹—ôœÀò€€ôöY[òŸHŒà^ô\‹‘⁄Y€ò[ò€€ôöY[òŸKù—›XõJ
Kà]X[]HH^ô\‹—ôœÀú]X[]HŒàëVëT‘»ãà\‘\\ì[ŸHHŸôÀú\\ì[ŸKàô\]Y\›Yõ€⁄»HòYP]]‹ö^ô\ãë^X›][€êõ€⁄ÀëVëT‘ÀàùYÿ⁄X⁄‘ÿ€‹ôHHÀúÿYô]KúùYÿ⁄X⁄‘ÿ€‹ôKùZŸRYà»]èHHŒàLà\]ZY]HHÀõ\›\]ZY]U\Ÿà\–ò[õôYHò[õôY⁄Ÿ[úÀö\–ò[õôY
ÀõZ[ù
KàôTô\€€ôY⁄^ôT€€H^ô\‹—ôœÀú⁄^ôT€€Œà^ô\‹—ö[ò[⁄^ôKà
BàYà
X]]ô\›[ö\—^X›]XõJ
JH¬à\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãº'‰™|'Ê†à—VëT‘◊H	›Àúﬁ[Xõ€H	⁄Yà
]]ô\›[ö\‘⁄Y›”€õJ
JHî“Q’◊””ìHà[ŸHîëRëP’QüH	ÿ]]ô\›[úôX\€€üHäBàYà
X]]ô\›[ö\‘⁄Y›”€õJ
JHôZôX›[€ï[[Y]ûKúôX€‹ô
ëVëT‘»ã]]ô\›[úôX\€€äBàH[ŸH¬àò[^ô\‹–][\YH]]ô\›[ò][\Yàò[^ô\‹—ö[ò[⁄^ôHHô\]Z\ôSõ›ù[
]]ô\›[ô^X›][€í[ù[ùŒÕJKúô\€€ôY⁄^ôBàÀ»çKéKåMMÕ8†%^ô\‹»]\›ÿô^Hë…‹»X\õôY⁄^ôKÇàÀ»ù[ù[YHŸ»åçMH⁄›ŸYë◊‘”P÷HZX‹õÀ\⁄^ö[ô»“U”“SÇàÀ»»åLù]^ô\‹»›[^X›]Yÿõÿ\ôY]ò]¬àÀ»^ô\‹‘⁄Y€ò[ú‹⁄][€î⁄^ôT€€LåÀà]û\\‹ŸYàÀ»[ôT€XﬁK[ôŸ\àùX⁄Ÿ]Àò]Ÿ›€à⁄\ò›Z][ôì–ëW””ìBàÀ»\›⁄^ö[ôÀàúõ€H\ôH›€ã\ŸHHö[ò[ë»⁄^ôKÇàÀ»çKåçLç»8†%Yàë»^\›Àÿô^H]»ö[ò[⁄^ôH^X›KÇàÀ»»õ›ÿ\ô\›‹ôYÿ€‹ôHë»⁄^ôHòX⁄»›€à»ò]»^ô\‹»⁄Y€ò[⁄^ôKÇà\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãº'‰™|'Ê†à—VëT‘◊H	›Àúﬁ[Xõ€HíQHà
¬àâŸ^ô\‹‘⁄Y€ò[úöYU\Kô[[⁄ö_H	Ÿ^ô\‹‘⁄Y€ò[úöYU\Kõò[Y_Hà
¬àõ[€OI Àõ[€Y[ù[HŒàå
Kôõ]
J_IHà
¬àú⁄^ôOIŸ^ô\‹—ö[ò[⁄^ôKôõ]
 _H””
ò]œIŸ^ô\‹‘⁄Y€ò[ú‹⁄][€î⁄^ôT€€ôõ]
 _JHà
¬àù\ôŸ]IŸ^ô\‹‘⁄Y€ò[ô\›[X]YÿZ[î›ù“[ù

_IHäBààÀ»^X›]Hù^Hö\ú›8†%€õHõÿ\ôHöYHYàHù^HX›X[H‹[ôYàÀ»çKåçŒMH8†%^X›]XõH]]‹ö^ò][€à[ôXYHõ›ôY\ŸBàÀ»ÿ]\ÿ[ôYXŸ\‹€‹úÀà›[\[HëQì‘ëH^X›]‹à[ù\úŒÇàÀ»^X›]‹àôX€‹ô»HôX[VPÀ”‘Sà[ù\õò[K€»H€àÀ»‹›\ô]\õà‹ô\àXYHò[Yö[»€⁄»‹ú[ôYÇàûH¬à€€⁄]⁄Y€ò[⁄Y]úôX€‹ô\⁄‘›YŸJëVëT‘»ãî””ã^ô\‹–][\Y
Bà€€⁄]⁄Y€ò[⁄Y]úôX€‹ô\⁄‘›YŸJëVëT‘»ãêïVW“SïSïã^ô\‹–][\Y
Bà€€⁄]⁄Y€ò[⁄Y]úôX€‹ô\⁄‘›YŸJëVëT‘»ãìPTí◊‘ëPQHã^ô\‹–][\Y
Bà€€⁄]⁄Y€ò[⁄Y]úôX€‹ô\⁄‘›YŸJëVëT‘»ãî“VëQ—VP’UPìHã^ô\‹–][\Y
Bà€€⁄]⁄Y€ò[⁄Y]úôX€‹ô\⁄‘›YŸJëVëT‘»ãïP“—Uã^ô\‹–][\Y
Bà\[[ôRX[€€X›‹ãõXô[[ò î’SëS”ëW‘‘P“PST’‘ëW—VP◊––UT–SÕŒMW—VëT‘»äBàHÿ]⁄
Œàõ›ÿXõJHﬂBÇàò[^ô\‹”‹[ôYH^X›]‹ãú⁄]€⁄[êù^Jà»HÀà⁄^ôT€€H^ô\‹—ö[ò[⁄^ôKàÿ[]€€HYôôX›]ôPò[[òŸKàZŸTõŸö]›H^ô\‹‘⁄Y€ò[ô\›[X]YÿZ[î›à›‹‹‹‘›HNåàÿ[]Hÿ[]à\‘\\àH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKîù[ù[YS[ŸP]]‹ö]Kö\‘\\ä
KÀ»çKéKåMMå»8†%ù[ù[YH]]‹ö]Kõ››[HŸô¬à][ò⁄]õ‹õHH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKô]X›]õ‹õJÀú€›\òŸJKàö\⁄”]ô[H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKîö\⁄”]ô[ëVëSQKàö[ò[]TôX⁄X⁄ŸYHùYKà][\YH^ô\‹–][\Yà[ùûTÿ€‹ôHH^ô\‹‘⁄Y€ò[ò€€ôöY[òŸKà[ùûP€€ôöY[òŸHH^ô\‹‘⁄Y€ò[ò€€ôöY[òŸKà^X›][€ì[ôHHëVëT‘»ãà
BàYà
Y^ô\‹”‹[ôY
H¬à\úõ‹ìŸŸŸ\ãùÿ\õäêõ›Ÿ\ùöXŸHãëVëT‘»	›Àúﬁ[Xõ€HïVW”ì’”‘SëQô[X\ŸH]]‹\õZ]»õ»[ôHôY⁄\›ò][€àäBàûH»õ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€JìSëW–ïVW”ì’”‘SëQ‘ëSPT—Qãõ[ôOQVëT‘»ﬁ[Xõ€I›Àúﬁ[Xõ€HZ[ùI›ÀõZ[ùùZŸJL
_HäHHÿ]⁄
Œàõ›ÿXõJHﬂBàûH»[ôQ^X›][€ê€€‹ô[ò]‹ãúô[X\ŸRYîö[X\ûJÀõZ[ùëVëT‘»ãêïVW”ì’”‘SëQäHHÿ]⁄
Œàõ›ÿXõJHﬂBàûH»ö[ò[^X›][€î\õZ]úô[X\ŸQ^X›][€äÀõZ[ù
HHÿ]⁄
Œàõ›ÿXõJHﬂBàûH»òYP]]‹ö^ô\ãúô[X\ŸT‹⁄][€äÀõZ[ùêïVW”ì’”‘SëQãòYP]]‹ö^ô\ãë^X›][€êõ€⁄ÀëVëT‘ HHÿ]⁄
Œàõ›ÿXõJHﬂBàô]\õÇàBÇàÀ»çKåçåå»8†%]ôHù^\»ÿ[àôH[ô[ô’ô\öYûO]ùYBàÀ»⁄[H\”‹[èYò[ŸKàõÿ\ô^ô\‹»›]Hõ‹àõ›\\ÇàÀ»]H‹[ú»[ô]ôHõ€Ÿã\[ô[ô»‹[ú»€»⁄X⁄—^]

H\¬àÀ»õ›õ[ôYù\àH›XÿŸ\‹Ÿù[]ôHù^KÇàYà
Àú‹⁄][€ãú]U⁄Ÿ[ààåÀú‹⁄][€ãú[ô[ô’ô\öYûHÀú‹⁄][€ãö\”‹[äH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ë^ô\‹Àòõÿ\ôöYJàZ[ùHÀõZ[ùàﬁ[Xõ€HÀúﬁ[Xõ€à[ùûTöXŸHHÀú‹⁄][€ãô[ùûTöXŸKùZŸRYà»]àåHŒàÀúôYãà[ùûT€€H^ô\‹—ö[ò[⁄^ôKà[€Y[ù[HHÀõ[€Y[ù[HŒàåàù^Tô\‹›\ôHHÀõ\›ù^Tô\‹›\ôT›à\‘\\àH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKîù[ù[YS[ŸP]]‹ö]Kö\‘\\ä
KÀ»çKéKåMMå»8†%ù[ù[YH]]‹ö]Kõ››[HŸô¬à
BààYŸ º'‰™|'Ê†àVëT‘Œà	›Àúﬁ[Xõ€H	Ÿ^ô\‹‘⁄Y€ò[úöYU\Kô[[⁄ö_Hà
¬àù\ôŸ]
…Ÿ^ô\‹‘⁄Y€ò[ô\›[X]YÿZ[î›ù“[ù

_IHà
¬àâ⁄Yà
ŸôÀú\\ì[ŸJHîTTàà[ŸHìUëHüHãÀõZ[ù
BàBàBàBàHÀ»€‹ŸHëÀ\ô\]Z\ôY[ŸH
VëT‘»çKéKçé
BàHÿ]⁄
^^à^Ÿ\[€äH¬à\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHãº'‰™|'Ê†à—VëT‘◊H	›Àúﬁ[Xõ€HTîì‘à	Ÿ^^õY\‹ÿYŸ_HäBàBàBàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»Së⁄]€⁄[à^ô\‹»]ò[X][€ÇàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dààÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»<'„´»ì“ëP’”íTTàH€ö\Húô\⁄][ò⁄\¬àÀ»çKçãåéYàô]»^Y\àõ‹àÿ]⁄[ô»][ò⁄[\¬àÀ»çKéKçÕŒH8†%SQTë—SïQSQKS”ìNà\ô‹[]ô[ÿ]KÇàÀ»‹\ò]‹àõ‹ô[ú⁄X‹»KååçÃNà€ö\\àŸ\‹[ö[ô»Z\‹⁄[€ú¬àÀ»[ô‹ö][ô»\\àù^\»⁄[H\Ÿ\àY€õHY[YH[òXõY[ÇàÀ»UëH[ŸKàŸHõ›»ôYù\ŸH»[ù\àH€ö\\àõÿ⁄»[õ\‹¬àÀ»ì“ëP’‘”íTTà\»[à[òXõYòY\ê]]‹ö]I‹»Ÿ]‘àŸI‹ôBàÀ»[àTTà[ŸH⁄\ôHH‹\ò]‹àX^H^X⁄]H‹Z[ãÇàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàò[€ö\\ê[›ŸYH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKë[òXõYòY\ê]]‹ö]Kö\—[òXõY
à€€KõYôXﬁX€Xõ›ô[ô⁄[ôKë[òXõYòY\ê]]‹ö]KïòY\ãîì“ëP’‘”íTTÇà
Bàò[õ⁄ôX›€ö\\ìZ\‹⁄[€ì‹[ççNNHH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀîõ⁄ôX›€ö\\êRKö\”Z\‹⁄[€äÀõZ[ù
Bàò[õ⁄ôX›€ö\\ë[ùûP[›ŸYçNNHH]Àú‹⁄][€ãö\”‹[à	âà⁄›[ù[êù^S[ôQõ‹êﬁX€JÀîì“ëP’‘”íTTàãﬁX€Tö[X\ûS[ôKﬁX€T⁄Y]LåäH	âàTù[ù[YP€€ôöY”›ô\õ^Kö\”[ôQ\ÿXõY
îì“ëP’‘”íTTàäBàò[õ⁄ôX›€ö\\ì[ôP[›ŸY\–ﬁX€M»Hõ⁄ôX›€ö\\ìZ\‹⁄[€ì‹[ççNNHõ⁄ôX›€ö\\ë[ùûP[›ŸYçNNBàÀ»çKéKéLå8†%ì“ëP’‘”íTTàSëW—UêS[Z]
ôYõ‹ôH€ö\\ê[›ŸYÿ]BàÀ»€»úòZ[àŸY\»⁄⁄\»YH»[ŸK‹\õZ]€ KÇàYà
õ⁄ôX›€ö\\ë[ùûP[›ŸYçNNJH¬àûH¬àõ‹ô[ú⁄X”ŸŸŸ\ãú\ŸJàõ‹ô[ú⁄X”ŸŸŸ\ãîT—KìSëW—UêSàÀúﬁ[Xõ€àõ[ôOTì“ëP’‘”íTTà\\èIÿŸôÀú\\ì[Ÿ_HXÿ\I›Àõ\›Xÿ\ù“[ù

_H\OI›Àõ\›\]ZY]U\Ÿù“[ù

_Hÿ€‹ôOI›Àô[ùûTÿ€‹ô_H€ö\\ê[›ŸYI€ö\\ê[›ŸY⁄[ô€Qÿ]Mœ]ùYHÇà
BàHÿ]⁄
Œàõ›ÿXõJHﬂBàBàYà
õ⁄ôX›€ö\\ì[ôP[›ŸY\–ﬁX€M»	âà€ö\\ê[›ŸY
H¬àÀ»⁄X⁄»YàŸH[ôXYH]ôHH€ö\\àZ\‹⁄[€à€à\»⁄Ÿ[ÇàYà
€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀîõ⁄ôX›€ö\\êRKö\”Z\‹⁄[€äÀõZ[ù
JH¬àÀ»⁄X⁄»^]€€ô][€ú¬àûH¬àò[^]⁄Y€ò[H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀîõ⁄ôX›€ö\\êRKò⁄X⁄—^]
àÀõZ[ùÀúôYãÀõ\›ù^Tô\‹›\ôT›à
BàÀ»çKéKåMÃ8†%ö\ôZ‹ŸHX\õö[ô»ôYYòX⁄»õ‹à€ö\\ãÇàûH»€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀëYXÿ][€î›Xì^Y\êRKúôX€‹ô€ôX\€€äÀõZ[ùî€ö\\éâŸ^]⁄Y€ò[úò[öÀõò[Y_HäHHÿ]⁄
Œà^Ÿ\[€äHﬂBàYà
^]⁄Y€ò[ú⁄›[^]
H¬à\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãº'„´»‘”íTTóH	›Àúﬁ[Xõ€HVUà
¬àâŸ^]⁄Y€ò[úò[öÀô[[⁄ö_H	Ÿ^]⁄Y€ò[úôX\€€üHäBààÀ»^X›]HHŸ[àò[Z\‹⁄[€àH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀîõ⁄ôX›€ö\\êRKôŸ]Z\‹⁄[€äÀõZ[ù
BàYà
Z\‹⁄[€àOHù[
H¬àÀ»çKåçÃŒH8†%H€ö\\â‹»⁄Y€ò[»Ÿ\ôH[^X›]Y\»L	BàÀ»Ÿ[ŒàHY\àYX[ù»ò[ö»Ã…H€‹ŸYH⁄€H‹⁄][€ÇàÀ»]
ÃMIKàõ›ŒÇàÀ»›‹‹‹»»[YH[Z]8°§àù[^][ò⁄[ôŸY¬àÀ»Y\ú»
^]›L
H8°§àò[ö»]€XŸKŸY\öY[ôŒ¬àÀ»òZ[[ô»»[€Y[ù[KYòYHõŸö]^]»8°§àù[^]YŸŸYàÀ»êRS⁄X⁄H[€€òòY»ÿ]H\õú»[ù»Hå	Hò[ö»
»öYBàÀ»€òŸHHXZ»\‹ŸY
ÕL	H
çKåçÃŒéàõ»€XòX⁄ KÇàò[‹‹—^]ÃŒHH^]⁄Y€ò[úôX\€€ãú›\ù’⁄]
î’‘”‘‘»äHà^]⁄Y€ò[úôX\€€ãú›\ù’⁄]
ïSQW”SRUäBàYà
[‹‹—^]ÃŒH	âà^]⁄Y€ò[ô^]›[àKãéNJH¬àò[çÃŒHH^X›]‹ãúô\]Y\›\ùX[Ÿ[€€ôö\õYYçMçäàÀ^]⁄Y€ò[ô^]›»Låàî”íTTó’…Ÿ^]⁄Y€ò[úò[öÀõò[Y_Hãÿ[]YôôX›]ôPò[[òŸKà
BàYà
çÃŒKò\YY
H¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀîõ⁄ôX›€ö\\êRKù\]Q^òX›Y
àÀõZ[ù
Z\‹⁄[€ãô^òX›Y›
»^]⁄Y€ò[ô^]›
Kò€Ÿ\òŸP][‹›
NJKà
BàBàûH»\[[ôRX[€€X›‹ãõXô[[ò î”íTTó’‘TïPSÕÃŒHäHHÿ]⁄
Œàõ›ÿXõJHﬂBàH[ŸH¬àÀ»çKéKçÃŒ8†%\\ã[[ŸHXZ»ö^ÇàÀ»õ›]Hõ›Y⁄€ö\\îŸ[€»]ôH[ŸHö\ô\¬àÀ»Hù\]\à›ÿ\»\\à[ŸH›[\Ÿ\»\\îŸ[Çà^X›]‹ãú€ö\\îŸ[
à»HÀàôX\€€àHYà
‹‹—^]ÃŒJHî”íTTó…Ÿ^]⁄Y€ò[úò[öÀõò[Y_Hà[ŸHî”íTTó’êRS…Ÿ^]⁄Y€ò[úò[öÀõò[Y_Hãàÿ[]Hÿ[]àÿ[]€€HYôôX›]ôPò[[òŸKà
Bà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀîõ⁄ôX›€ö\\êRKò€€\]SZ\‹⁄[€äÀõZ[ùÀúôYã^]⁄Y€ò[
BàBàBààYŸ º'„´»”íTTéà	›Àúﬁ[Xõ€H	Ÿ^]⁄Y€ò[úò[öÀô[[⁄ö_H	Ÿ^]⁄Y€ò[úôX\€€üHãÀõZ[ù
BàBàHÿ]⁄
Nà^Ÿ\[€äH¬à\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHãº'„´»‘”íTTóH	›Àúﬁ[Xõ€HVU—Tîì‘à	ŸKõY\‹ÿYŸ_HäBàBàH[ŸHYà
X€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêÿ\⁄Ÿ[ô\ò][€êRKö\‘‹⁄][€äÀõZ[ù
JH¬àÀ»ûH»X‹]Z\ôH\ôŸ]àûH¬àò[\‹Ÿ\‹€Y[ùH‹\ò]‹î€ö\\ê\‹Ÿ\‹€Y[ùLåä BààÀ»çKéKåLé8†%’”ë‘êQQTëì–“»»SSQUñKÇàÀ»ÿ[YHò][€ò[H\»ëPT’TñH
çKéKåLé
NàHÕIH‹‹»ò]BàÀ»ùX⁄Ÿ]⁄›[ì’⁄[[ùH⁄[[ù]\ôH[ùöY\»8†%àÀ»]⁄›[ôX€‹ôH[ôŸ\àXô[ôYXŸH⁄^ôK[ôàÀ»]Hõ›ŸY\X\õö[ôÀà‹\ò]‹àX[ô]H€õ‹ôYÇàò[‹€ö\\îÿ€‹ôHH\‹Ÿ\‹€Y[ùò€€ôöY[òŸKò€Ÿ\òŸR[äL
Bàò[‹€ö\\í\—[ôŸ\àHûH¬à€€KõYôXﬁX€Xõ›ô[ô⁄[ôKì‹⁄[ô‘]\õìY[[‹ûKö\—[ôŸ\ñõ€ôJîëT–SW‘”íTHã‹€ö\\îÿ€‹ôJBàHÿ]⁄
Œàõ›ÿXõJH»ò[ŸHBàÀ»çKåçåÃà8†%ëKPTìQQSë—TãVì”ëHì–“»
‹\ò]‹éàú›‹àÀ»ù^Z[ô»ÿ\òòYŸHäKàçKéKåLé›€ô‹òYY\»»[[Y]ûBàÀ»[ôHÃLLëT–SW‘”íTHò[ô[àõYLåãå…K€€‹àÀ»⁄[HHõ›ŸŸŸYëSë—Tó÷ì”ëH
õ›õÿ⁄ŸY
Hà[ôàÀ»õ›Y⁄[û]ÿ^Kàô]»ÿ›ö[ôNÇàÀ»UëNàõÿ⁄»⁄[àÿ€‹ôOÃ‘àHò[ô\»Hõ›ô[ÇàÀ»[ôŸ\àõ€ôKàÿ\òòYŸHô]ô\à›X⁄\»ôX[””ÇàÀ»TTéàõÿ⁄»€õH⁄[àHò[ô\»SëPQHõ›ô[ÇàÀ»ﬁX»Sëÿ€‹ôOÃ8†%›YôöX⁄Y[ùÿ[\\»^\›àÀ»[‹ôH‹‹Ÿ\»Yô\õ»[ôõ‹õX][€ãà[úõ›ô[ÇàÀ»ò[ô»ŸY\X\õö[ô»
åéHÿ›ö[ôHô\Ÿ\ùôY
KÇàò[‹€ö\\í\‘\\çåÃàHûH»€€KõYôXﬁX€Xõ›ô[ô⁄[ôKîù[ù[YS[ŸP]]‹ö]Kö\‘\\ä
HHÿ]⁄
Œàõ›ÿXõJH»ŸôÀú\\ì[ŸHBàÀ»çKåçÃÕÕH8†%H]ôHò\à\»HõZYõ€‹à
ÿ\»Hö^YÃ
KÇàò[‹€ö\\ëõ€‹çÃÕÕHHûH¬à€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ì]ôSZ[ö[][Tÿ€‹ôQõ€‹çÃåŒKôõ€‹ëõ‹äîì“ëP’‘”íTTàäBàHÿ]⁄
Œàõ›ÿXõJH»ÃåBàò[‹€ö\\êõÿ⁄ŸYåÃàHYà
‹€ö\\í\‘\\çåÃäH¬à‹€ö\\í\—[ôŸ\à	âà‹€ö\\îÿ€‹ôHÃàH[ŸH¬à‹€ö\\îÿ€‹ôH‹€ö\\ëõ€‹çÃÕÕH‹€ö\\í\—[ôŸ\ÇàBàYà
‹€ö\\êõÿ⁄ŸYåÃäH¬à\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãàº'Ê‰H‘”íTTóH	›Àúﬁ[Xõ€HSë—Tó÷ì”ëW–ì–“—QÕåÃàÿ€‹ôOI‹€ö\\îÿ€‹ôH\\èI‹€ö\\í\‘\\çåÃà[ôŸ\èI‹€ö\\í\—[ôŸ\àò[ôTëT–SW‘”íT_… ‹€ö\\îÿ€‹ôKÃL
JåLKI ‹€ö\\îÿ€‹ôKÃL
JåL
ÃLHäBàûH»\[[ôRX[€€X›‹ãõXô[[ò îëT–SW‘”íTW—Së—Tó–ì–“—QÕåÃàäHHÿ]⁄
Œàõ›ÿXõJHﬂBàH[ŸHYà
‹€ö\\í\—[ôŸ\äH¬à\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãàº'„Ì˚Ó#»‘”íTTóH	›Àúﬁ[Xõ€HSë—Tó÷ì”ëW’SSQUñH
ÿ€‹ôOI‹€ö\\îÿ€‹ôH8¢iLÃ[›ŸY
H‹⁄[ô‘]\õìY[[‹ûHõYŸŸY
ëT–SW‘”íT_… ‹€ö\\îÿ€‹ôKÃL
JåLKI ‹€ö\\îÿ€‹ôKÃL
JåL
ÃLJHäBàBàÀ»çKåçÃM0©’êQW‘UPSUW—TëP’UëH8†%[ôK[ÿÿ[⁄^ôBàÀ»⁄\[ô»õ‹àHì“ëP’‘”íTTàÃLçH€⁄‹ùÀà€ŸùàÀ»⁄^ôH€õKô]ô\àô\õÀô]ô\àHô]ŒàH⁄\YàÀ»ÿ[ôY]H›[ÿ[‹»HY[ùXÿ[]]‹ö^ôH8°§ÇàÀ»⁄]€⁄[êù^H][ôÃçä»\»[ù›X⁄Yàõ»›\ÇàÀ»[ôHôXX⁄\»\»€ŸKÇàò[€ö\\ì‹òX€MÕàHûH¬à€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]îôYX›]ôQ[ùûS‹òX€MéLMKô]ò[X]Jà[ôHHîì“ëP’‘”íTTàãàÿ€‹ôHH‹€ö\\îÿ€‹ôKà€›\òŸQò[Z[HHÀú€›\òŸKàôY⁄[YHHûH»ôY⁄[YQ]X›‹ãò›\úô[ùôY⁄[YJ
Kõò[YHHÿ]⁄
Œàõ›ÿXõJH»ìì‘ìPSàKàZ[ùHÀõZ[ùàﬁ[Xõ€HÀúﬁ[Xõ€à\]ZY]U\ŸHÀõ\›\]ZY]U\Ÿà
BàHÿ]⁄
Œàõ›ÿXõJH»ù[BàÀ»›\\úŸYYûHçKåéMLå8†%€ö\\ì‹òX€TôYù\ŸYÕòÿ\»\»ò\ôHëQïT—H\›€»H€€Y[ôBàÀ»õ‹ôXÿ\›ÿ[òŸ[YH€⁄[â‹»ù^H€à]»›€à€‹ô
åéåKMXŒààŸàà€ö\\à][\Àõ‹ôXÿ\›àÀ»õ€ŸàQíT”‘ñH⁄]‹òYYÿ[ KàHò\ôH\›\»Ÿ\\»€ö\\ì‹òX€TÿZYõŒMLå»]ö[ô¬àÀ»€õH\»]ô\ûH›\àÿ[\àö[ô»]
\ê€⁄[êö[ôMLå
NàHôX€‹ôY\ô\ÿYô]HòX›‹àHõ‹ôXÿ\›àÀ»⁄‹ŸH›€à‹òYYÿ[»\ôHì’ëSà[ôõ›YŸ[ô\ò]Kà›\ù⁄\ŸHH€⁄[àÿ[‹»€à»Hö[ò[àÀ»X⁄\⁄[€àÿ]H[ôHYZ\‹⁄[€ã⁄X⁄ôXYH€⁄[à]Ÿ[ãÇàò[€ö\\ì‹òX€TÿZYõŒMLåBà€ö\\ì‹òX€MÕèÀùô\ôX›OH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]îôYX›]ôQ[ùûS‹òX€MéLMKïô\ôX›îëQïT—Bàò[€ö\\ì‹òX€TôYù\ŸYÕàH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]î\ê€⁄[êö[ôMLåôõ‹ôXÿ\›ö[ôŒMLå
àôYù\ŸYH€ö\\ì‹òX€TÿZYõŒMLåà\ôÿYô]HH€ö\\ì‹òX€MÕèÀö\ôÿYô]MÃé»OHùYKàõ›ô[àHûH¬à€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ì‹òX€QYŸTõ€ŸçÃçåÀùY\ä
HOBà€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ì‹òX€QYŸTõ€ŸçÃçåÀïY\ãîì’ëSÇàHÿ]⁄
Œàõ›ÿXõJH»ò[ŸHKàYŸ[ô\ò]HHûH¬à€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]îôYX›]ôQ[ùûS‹òX€MéLMKö\—YŸ[ô\ò]Sõ›ÕÃLå

BàHÿ]⁄
Œàõ›ÿXõJH»ò[ŸHKà
BàYà
€ö\\ì‹òX€TÿZYõŒMLå
H¬àûH¬à€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]î\ê€⁄[êö[ôMLåõõ›NMLå
àÀõZ[ùÀúﬁ[Xõ€îì“ëP’‘”íTTàã‹€ö\\îÿ€‹ôKà€ö\\ì‹òX€MÕèÀúôX\€€àŒàãHã€ö\\ì‹òX€MÕèÀô^X›[òﬁT›Œà›XõKìòSãà€ö\\ì‹òX€TôYù\ŸYÕãﬁ\›[Kò›\úô[ù[YSZ[\ 
Kà€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]î\ê€⁄[êö[ôMLåëòX›ŒMLçäÀõ\›öXŸKÀõ\›\]ZY]U\ŸÀõ\›Xÿ\àÀõ\›öXŸT€€YãöYêõ[ö»»ÀúZ\êYô\‹»KÀõ\›öXŸQ^öYêõ[ö»»Àú€›\òŸHJKà
BàHÿ]⁄
Œàõ›ÿXõJHﬂBàBàYà
€ö\\ì‹òX€TÿZYõŒMLå	âà\€ö\\ì‹òX€TôYù\ŸYÕäH¬àûH¬à\[[ôRX[€€X›‹ãõXô[[ò î”íTTó”‘êP”W‘ëQïT—W–QíT”‘ñWŒMLåäBàõ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€Jàî”íTTó”‘êP”W‘ëQïT—W–QíT”‘ñWŒMLåãàõZ[ùI›ÀõZ[ùHﬁ[OI›Àúﬁ[Xõ€Hÿ€‹ôOI‹€ö\\îÿ€‹ôHôX\€€èI‹€ö\\ì‹òX€MÕèÀúôX\€€üHX›[€èXYö\€‹ûW›ÿ[‹◊€€ó›◊ÿ€⁄[óÿ⁄X⁄‹»ãà
BàHÿ]⁄
Œàõ›ÿXõJHﬂBàBàYà
€ö\\ì‹òX€TôYù\ŸYÕäH¬àûH¬à\[[ôRX[€€X›‹ãõXô[[ò î”íTTó”‘êP”W‘ëQïT—W–íSëSë◊ÕÕàäBàõ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€Jàî”íTTó”‘êP”W‘ëQïT—W–íSëSë◊ÕÕàãàõZ[ùI›ÀõZ[ùùZŸJL
_Hﬁ[OI›Àúﬁ[Xõ€Hÿ€‹ôOI‹€ö\\îÿ€‹ôHX›[€è]\õZ[ò[€õ◊‹ô\›\úôX›[€àãà
BàHÿ]⁄
Œàõ›ÿXõJHﬂBàBàò[€ö\\î⁄\[ôÕÃMHûH¬à€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]î€ö\\ì›‘ÿ€‹ôT⁄\\çÃMú⁄\Jà»HÀ[ôHHîì“ëP’‘”íTTàãÿ€‹ôHH‹€ö\\îÿ€‹ôKàôY⁄[YHHûH»ôY⁄[YQ]X›‹ãò›\úô[ùôY⁄[YJ
Kõò[YHHÿ]⁄
Œàõ›ÿXõJH»ìì‘ìPSàKà€›\òŸQò[Z[HHÀú€›\òŸKà
BàHÿ]⁄
Œàõ›ÿXõJH»ù[Bàò[€ö\\î⁄^ôPôYõ‹ôMÃMH\‹Ÿ\‹€Y[ùú‹⁄][€î⁄^ôT€€àò[€ö\\î⁄^ôY€€ÃMH⁄[à¬à€ö\\ì‹òX€TôYù\ŸYÕàOàåà\€ö\\î⁄^ôPôYõ‹ôMÃMö\—ö[ö]J
H€ö\\î⁄^ôPôYõ‹ôMÃMHåOàåà€ö\\î⁄\[ôÕÃMOHù[Oà¬àò[⁄\Y€€H
€ö\\î⁄^ôPôYõ‹ôMÃM
à€ö\\î⁄\[ôÕÃMú⁄^ôS][
Bàò€Ÿ\òŸP]X\›
àûH»€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ì‹ô\î⁄^ôTô\€€ô\ççKú\\ë^X›]XõSZ[ö[][T€€

HBàÿ]⁄
Œàõ›ÿXõJH»åHBà
BàûH¬à€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]î€ö\\ì›‘ÿ€‹ôT⁄\\çÃMô[Z]
àÀ€ö\\î⁄\[ôÕÃM€ö\\î⁄^ôPôYõ‹ôMÃM⁄\Y€€àûH»ôY⁄[YQ]X›‹ãò›\úô[ùôY⁄[YJ
Kõò[YHHÿ]⁄
Œàõ›ÿXõJH»ìì‘ìPSàKàÀú€›\òŸKà
BàHÿ]⁄
Œàõ›ÿXõJHﬂBà⁄\Y€€àBà[ŸHOà€ö\\î⁄^ôPôYõ‹ôMÃMàBÇàYà
\‹Ÿ\‹€Y[ùú⁄›[[ôÿYŸH	âàW‹€ö\\êõÿ⁄ŸYåÃà	âà\€ö\\ì‹òX€TôYù\ŸYÕà	âà€ö\\î⁄^ôY€€ÃMàå
H¬àÀ»]]‹ö^ôH⁄]òYP]]‹ö^ô\Çàò[€ö\\ëôŒLç»Hô”›]€€YP€€ù[ùZ]NNMÀô]ò[X]Jà»HÀÿ[ôY]HH[ôT]X[YöYYù^QX⁄\⁄[€ä[ôTÿ€‹ôYò\ŸMÃŒJX⁄\⁄[€ã\‹Ÿ\‹€Y[ùò€€ôöY[òŸKù—›XõJ
K\‹Ÿ\‹€Y[ùò€€ôöY[òŸKù—›XõJ
JKîì“ëP’‘”íTTàã€€ôöY[òŸQõ€‹àH\‹Ÿ\‹€Y[ùò€€ôöY[òŸKù—›XõJ
K\]ZY]U\ŸHÀõ\›\]ZY]U\ŸZ[ùõ‹îõÿôHHÀõZ[ù
Kà€€ôöY»HŸôÀõ‹‹ŸY⁄^ôT€€H€ö\\î⁄^ôY€€ÃMúòZ[àH^X›]‹ãòúòZ[ãà‹X⁄X[\›[ôHHîì“ëP’‘”íTTàã[ôTÿ€‹ôHH\‹Ÿ\‹€Y[ùò€€ôöY[òŸKù—›XõJ
Kà
Bàò[]]ô\›[HòYP]]‹ö^ô\ãò]]‹ö^ôJàô—X⁄\⁄[€çŒÕHH€ö\\ëôŒLçÀ⁄Ÿ[î›]MŒÕHHÀàZ[ùHÀõZ[ùàﬁ[Xõ€HÀúﬁ[Xõ€àÿ€‹ôHH€ö\\ëôŒLçÀôYôôX›]ôQ[ùûTÿ€‹ôMÕéÀà€€ôöY[òŸHH€ö\\ëôŒLçÀò€€ôöY[òŸKà]X[]HH€ö\\ëôŒLçÀú]X[]Kà\‘\\ì[ŸHHŸôÀú\\ì[ŸKàô\]Y\›Yõ€⁄»HòYP]]‹ö^ô\ãë^X›][€êõ€⁄Àîì“ëP’‘”íTTãàùYÿ⁄X⁄‘ÿ€‹ôHHÀúÿYô]KúùYÿ⁄X⁄‘ÿ€‹ôKùZŸRYà»]èHHŒàLà\]ZY]HHÀõ\›\]ZY]U\Ÿà\–ò[õôYHò[õôY⁄Ÿ[úÀö\–ò[õôY
ÀõZ[ù
KàôTô\€€ôY⁄^ôT€€H€ö\\ëôŒLçÀú⁄^ôT€€à
BààYà
]]ô\›[ö\—^X›]XõJ
JH¬àò[õ⁄ôX›€ö\\ê][\YH]]ô\›[ò][\Yàò[€ö\\î⁄^ôY€€ÃMHô\]Z\ôSõ›ù[
]]ô\›[ô^X›][€í[ù[ùŒÕJKúô\€€ôY⁄^ôBàÀ»çKåçÃÃç8†%H€ö\\à]ô]ô\à\‹Ÿ\»ëŒ»]àÀ»[ôXYHô\]Z\ô\»]»’”àÿ€‹ôHèHÃXõ›ôK[àBàÀ»^X›]‹àôKZùYŸYHòYH€àHŸ[ô\öX»å»ÿ€‹ôBàÀ»
MJH[ôôYù\ŸY]]HôK[X\ŸHõ€‹ÇàÀ»
UëW–ïVW‘ëQïT—Q‘ëSPT—W‘–”‘ëWÕÃçMàHåçHŸàåŒ
KÇàÀ»ÿ\úûHHÿ€‹ôH]ÿ\»YZ]Y€ã\»ë»Ÿ\»
ÃÃ
KÇàYà
XŸôÀú\\ì[ŸH	âà‹€ö\\îÿ€‹ôHèH‹€ö\\ëõ€‹çÃÕÕJH¬àûH¬à€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ì[ôTÿ€‹ôPYZ\‹⁄[€çÃÃúôX€‹ô
àÀõZ[ùîì“ëP’‘”íTTàã‹€ö\\îÿ€‹ôKù—›XõJ
K^‹ò][€àHò[ŸKàÿ[ôY]Uô\ú⁄[€àH]]ô\›[ô^X›][€í[ù[ùŒÕOÀòÿ[ôY]Uô\ú⁄[€ÇàŒà[ôQ^X›][€ê€€‹ô[ò]‹ãòÿ[ôY]Uô\ú⁄[€ëõ‹äÀõZ[ù
Kà
BàHÿ]⁄
Œàõ›ÿXõJHﬂBàBà\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãº'„´»‘”íTTóH	›Àúﬁ[Xõ€HSë–Q—Hà
¬àâÿ\‹Ÿ\‹€Y[ùùôX]]ô[ô[[⁄ö_HYŸOIÿ\‹Ÿ\‹€Y[ùù⁄Ÿ[êYŸTŸX‹ﬂ\»à
¬àú⁄^ôOIÿ\‹Ÿ\‹€Y[ùú‹⁄][€î⁄^ôT€€ôõ]
 _x•„à€€ôèIÿ\‹Ÿ\‹€Y[ùò€€ôöY[òŸ_IHäBààÀ»çKåçåN8†%[ôÿYŸHHõ⁄ôX›€ö\\àZ\‹⁄[€à€õHQïTÇàÀ»^X›]‹à€€ôö\õ\»Hù^H‹[ôYàH€‹ô\à‹ôX]Y⁄‹›àÀ»Z\‹⁄[€ú»ôYõ‹ôH⁄]€⁄[êù^J
K€»][›KŸö[ò[]K‹⁄^ôHòZ[\ô\¬àÀ»€›[ö[H[Z\‹⁄[€àÿ\[ôõÿ⁄»ôX[€ö\\àõ€[YKÇàÀ»çKååŒLç8†%õZY‘”öXH[ôQ^][ô\ãÇàÀ»ô\XŸ\»\ô€ŸYÕKÀLLà⁄]\ã[[ôBàÀ»ò[Y\»]H[ô\à\»X\õôYúõ€HBàÀ»\›åì“ëP’‘”íTTà€‹Ÿ\»
€[\YàÀ»][ÃçåLKçK€][ÃçÃLKåÃJKÇàò[€ö\\ï][HûH¬à€€KõYôXﬁX€Xõ›ô[ô⁄[ôKõX\õö[ôÀì[ôQ^][ô\ãôŸ]][
îì“ëP’‘”íTTàäBàHÿ]⁄
Œàõ›ÿXõJH»KåBàò[€ö\\î€][HûH¬à€€KõYôXﬁX€Xõ›ô[ô⁄[ôKõX\õö[ôÀì[ôQ^][ô\ãôŸ]€][
îì“ëP’‘”íTTàäBàHÿ]⁄
Œàõ›ÿXõJH»KåBàÀ»çKåçŒMH8†%^X›]XõH]]‹ö^ò][€à[ôXYHõ›ôY\ŸBàÀ»ÿ]\ÿ[ôYXŸ\‹€‹úÀà›[\[HëQì‘ëH^X›]‹à[ù\úŒÇàÀ»^X›]‹àôX€‹ô»HôX[VPÀ”‘Sà[ù\õò[K€»H€àÀ»‹›\ô]\õà‹ô\àXYHò[Yö[»€⁄»‹ú[ôYÇàûH¬à€€⁄]⁄Y€ò[⁄Y]úôX€‹ô\⁄‘›YŸJîì“ëP’‘”íTTàãî””ãõ⁄ôX›€ö\\ê][\Y
Bà€€⁄]⁄Y€ò[⁄Y]úôX€‹ô\⁄‘›YŸJîì“ëP’‘”íTTàãêïVW“SïSïãõ⁄ôX›€ö\\ê][\Y
Bà€€⁄]⁄Y€ò[⁄Y]úôX€‹ô\⁄‘›YŸJîì“ëP’‘”íTTàãìPTí◊‘ëPQHãõ⁄ôX›€ö\\ê][\Y
Bà€€⁄]⁄Y€ò[⁄Y]úôX€‹ô\⁄‘›YŸJîì“ëP’‘”íTTàãî“VëQ—VP’UPìHãõ⁄ôX›€ö\\ê][\Y
Bà€€⁄]⁄Y€ò[⁄Y]úôX€‹ô\⁄‘›YŸJîì“ëP’‘”íTTàãïP“—Uãõ⁄ôX›€ö\\ê][\Y
Bà\[[ôRX[€€X›‹ãõXô[[ò î’SëS”ëW‘‘P“PST’‘ëW—VP◊––UT–SÕŒMW‘ì“ëP’‘”íTTàäBàHÿ]⁄
Œàõ›ÿXõJHﬂBÇàò[€ö\\ì‹[ôYH^X›]‹ãú⁄]€⁄[êù^Jà»HÀà⁄^ôT€€H€ö\\î⁄^ôY€€ÃMÀ»çKåçÃM⁄\Yàÿ[]€€HYôôX›]ôPò[[òŸKàZŸTõŸö]›HÕKå
à€ö\\ï][à›‹‹‹‘›HLLãå
à€ö\\î€][àÿ[]Hÿ[]à\‘\\àH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKîù[ù[YS[ŸP]]‹ö]Kö\‘\\ä
KÀ»çKéKåMMå»8†%ù[ù[YH]]‹ö]Kõ››[HŸô¬à][ò⁄]õ‹õHH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKô]X›]õ‹õJÀú€›\òŸJKàö\⁄”]ô[H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKîö\⁄”]ô[ëVëSQKàö[ò[]TôX⁄X⁄ŸYHùYKà][\YHõ⁄ôX›€ö\\ê][\Yà[ùûTÿ€‹ôHH\‹Ÿ\‹€Y[ùò€€ôöY[òŸKà[ùûP€€ôöY[òŸHH\‹Ÿ\‹€Y[ùò€€ôöY[òŸKà^X›][€ì[ôHHîì“ëP’‘”íTTàãà
BÇàYà
\€ö\\ì‹[ôY
H¬à\úõ‹ìŸŸŸ\ãùÿ\õäêõ›Ÿ\ùöXŸHãº'„´»‘”íTTóH	›Àúﬁ[Xõ€HïVW”ì’”‘SëQô[X\ŸH]]‹\õZ]»õ»Z\‹⁄[€à[ôÿYŸYäBàûH»õ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€JìSëW–ïVW”ì’”‘SëQ‘ëSPT—Qãõ[ôOTì“ëP’‘”íTTàﬁ[Xõ€I›Àúﬁ[Xõ€HZ[ùI›ÀõZ[ùùZŸJL
_HäHHÿ]⁄
Œàõ›ÿXõJHﬂBàûH»[ôQ^X›][€ê€€‹ô[ò]‹ãúô[X\ŸRYîö[X\ûJÀõZ[ùîì“ëP’‘”íTTàãêïVW”ì’”‘SëQäHHÿ]⁄
Œàõ›ÿXõJHﬂBàûH»ö[ò[^X›][€î\õZ]úô[X\ŸQ^X›][€äÀõZ[ù
HHÿ]⁄
Œàõ›ÿXõJHﬂBàûH»òYP]]‹ö^ô\ãúô[X\ŸT‹⁄][€äÀõZ[ùêïVW”ì’”‘SëQãòYP]]‹ö^ô\ãë^X›][€êõ€⁄Àîì“ëP’‘”íTTäHHÿ]⁄
Œàõ›ÿXõJHﬂBàô]\õÇàBÇàò[€ö\\ë[ùûNLÃåH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ìò]]ôQ[ùûTõ⁄ôX›[€éLÃåúôXY
Àõ⁄ôX›€ö\\ê][\Y
BàYà
€ö\\ë[ùûNLÃåOHù[
H¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀîõ⁄ôX›€ö\\êRKô[ôÿYŸSZ\‹⁄[€äàZ[ùHÀõZ[ùﬁ[Xõ€HÀúﬁ[Xõ€à[ùûTöXŸHH€ö\\ë[ùûNLÃåô[ùûTöXŸU\ŸŒà›XõKìòSãà[ùûT€€H€ö\\ë[ùûNLÃåúô[XZ[ö[ô–€‹›€€Œà›XõKìòSãà\‹Ÿ\‹€Y[ùH\‹Ÿ\‹€Y[ùà\]ZY]HH€ö\\ë[ùûNLÃåôX⁄\⁄[€ì\]ZY]U\ŸŒà›XõKìòSãàXÿ\H€ö\\ë[ùûNLÃåôX⁄\⁄[€ìX\öŸ]ÿ\\ŸŒà›XõKìòSãàù^Tô\‹›\ôHH€ö\\ë[ùûNLÃåõÿúŸ\ùò][€äòù^Tò][»äHŒà›XõKìòSãà[ùûP€€ù^LÃåH€ö\\ë[ùûNLÃåà
Bà€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ìò]]ôQ[ùûTõ⁄ôX›[€éLÃåúôYúô\⁄ô\öYöYY
Àõ⁄ôX›€ö\\ê][\Y
BàBà\[[ôRX[€€X›‹ãõXô[[ò îì“ëP’‘”íTTó”RT‘“S”ó–QïTó–ïVWÕåNäBààYŸ º'„´»”íTTéà	›Àúﬁ[Xõ€H	ÿ\‹Ÿ\‹€Y[ùùôX]]ô[ô[[⁄ö_HSë–Q—Qà
¬àòYŸOIÿ\‹Ÿ\‹€Y[ùù⁄Ÿ[êYŸTŸX‹ﬂ\»	⁄Yà
ŸôÀú\\ì[ŸJHîTTàà[ŸHìUëHüHãÀõZ[ù
BàH[ŸH¬à\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHãº'„´»‘”íTTóH	›Àúﬁ[Xõ€H	ÿ]]ô\›[úôX\€€üHäBàBàBàHÿ]⁄
Nà^Ÿ\[€äH¬à\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHãº'„´»‘”íTTóH	›Àúﬁ[Xõ€HTîì‘à	ŸKõY\‹ÿYŸ_HäBàBàBàBàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»Sëõ⁄ôX›€ö\\à]ò[X][€ÇàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dààÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»<'‰‚|'„´»TSïTàHù^H]X[]H\»€à\›Xõ\⁄Y⁄Ÿ[ú¬àÀ»çKåàíVà]\›⁄X⁄»YàôX\›\ûH[ôXYH\»H‹⁄][€àBàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàYà
]Àú‹⁄][€ãö\”‹[à	âà⁄›[ù[êù^S[ôQõ‹êﬁX€JÀëT“SïTàãﬁX€Tö[X\ûS[ôKﬁX€T⁄Y]LåäH	âà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀë\[ù\êRKö\—[òXõY

JH¬àÀ»çKéKéLå8†%T“SïTàSëW—UêS[Z]ÇàûH¬àõ‹ô[ú⁄X”ŸŸŸ\ãú\ŸJàõ‹ô[ú⁄X”ŸŸŸ\ãîT—KìSëW—UêSàÀúﬁ[Xõ€àõ[ôOQT“SïTà\\èIÿŸôÀú\\ì[Ÿ_HXÿ\I›Àõ\›Xÿ\ù“[ù

_H\OI›Àõ\›\]ZY]U\Ÿù“[ù

_Hÿ€‹ôOI›Àô[ùûTÿ€‹ô_HÇà
BàHÿ]⁄
Œàõ›ÿXõJHﬂBàÀ»çKçÀéà\[ù\àù[ú»[ô\[ô[ùBàûH¬àò[⁄Ÿ[êYŸR›\ú»H‹X⁄X[\›X\öŸ][ú]ŒLåãôõ‹êﬁX€NLåäﬁX€T⁄Y]Låã KòYŸKö[ú]Z[ù]\»»ååÇàÀ»\[ù\àõ‹à⁄Ÿ[ú»	LÀISHXÿ\]]ôHôY[à\õ›[ôàYà
Àõ\›Xÿ\[àLÃåãçWÃÃå	âà⁄Ÿ[êYŸR›\ú»èHãå
H¬ààÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»çKéKåLçLà8†%ëPSTUP’S”à
ÿ\»›ùX›\ò[H›\ùôY
KÇàÀ»ïQŒàô]ö[›\»€ŸH\ŸYÀö\›‹ûKõX^Ÿà»]úöXŸU\ŸBàÀ»
ÿ[ôH”‘—H€õJHõ‹àHúôXŸ[ùY⁄ã[àô[òX⁄»¬àÀ»ÀúôYà
àKå»8†%HêPîíP–UQÃ	HY⁄8†%⁄[à\›‹ûHÿ\»[ãÇàÀ»ô\›[à]ô\ûHúô\⁄⁄Ÿ[àZ]\à⁄›ŸYå	H\
€‹Ÿx¢b›\úô[ùàÀ»€àHÿ^H\
H8°§àì’–W—T‹àHSï”HÃ	H\úõ€HHòZŸBàÀ»ò[òX⁄»8°§àò[ŸH””Só—T⁄Y€ò[Àà\[ù\à]ò[X]Yå¬àÀ»€ò\⁄›[ôô]ô\à‹[ôYHôX[òYKÇàÀ»íVà\ŸHHùYHÿ[ôHQ“
Y⁄\Ÿò[òX⁄»öXŸU\Ÿ
H[ôàÀ»ôYô\àHY\\àM[H\›‹ûH
€›ô\ú»åMZ
H›ô\àHõ⁄\ﬁH[BàÀ»⁄[ô›»€»HŸ[ùZ[ôH[òX⁄»úõ€HHôX[XZ»\»]X›YàYÇàÀ»\ôH\»ì»XZ»Xõ›ôH›\úô[ùöXŸK]\»€ô\›Hì’H\àÀ»
ôXŸ[ùY⁄›^\»]›\úô[ù
H8†%õ»òXúöXÿ]YKåÂ»Y⁄€»BàÀ»[ôH›‹»[Z][ô»ò[ŸH⁄Y€ò[»€à⁄Ÿ[ú»]€õHŸ[ù\ÇàÀ»[€»⁄\ôHHëPSõ€[YUú–]ô»
›\úô[ùú»òZ[[ô»]ô H[ú›XYàÀ»ŸàH\ô€ŸYKå]\ÿXõYHõ€[YKX€€\ŸH›X\ôÇàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàò[\\›‹ûNLÃH[ùûR\›‹ûNLÃô\
Àö\›‹ûLM[KÀö\›‹ûJBàò[ÿ[ôRY⁄H\\›‹ûNLÃòÿ[ôRY⁄àÀ»€ô\›Y⁄àôX[XZ»úõ€H\›‹ûKô]ô\àô[›»›\úô[ùöXŸKàÀ»ô]ô\àHòXúöXÿ]Y][\KàYàõ›[ô»Y⁄\à^\›»]\]X[¬àÀ»›\úô[ù8°§à\[ù\êRH€€\]\»	H\8°§à€X[àì’–W—TôZôX›Çàò[ôXŸ[ùY⁄HX^Ÿäÿ[ôRY⁄ÀúôYäBàÀ»ôX[õ€[YHò][Œà]\›ÿ[ôHõ€[YHú»òZ[[ô»]ô\òYŸKÇàò[\õ€ú–]ô»H\\›‹ûNLÃùõ€[YUú–]ô\òYŸBààÀ»çKåçÃŒH8†%õ›[òŸH€€ôö\õX][€àúõ€HH[H⁄\ùàH›Ÿ\›àÀ»ŸàH\›öXŸ\»\»õ›[àH\›€»
HY⁄\à›»\¬àÀ»ö[ùY
KöXŸH\»èHâHŸôà]›Àù^Y\ú»XY[ôõ€[YBàÀ»\»õ›€€\ŸYÇàò[\õ›[òŸMÃŒHHûH¬à[ùûR\›‹ûNLÃô\õ›[òŸJÀö\›‹ûKÀõ\›ù^Tô\‹›\ôT›\õ€ú–]ô BàHÿ]⁄
Œàõ›ÿXõJH»ò[ŸHBàYà
Y\õ›[òŸMÃŒJHûH»\[[ôRX[€€X›‹ãõXô[[ò ëT”ì◊–ì’Sê—W–””ëíTìPUS”óÕÃŒHäHHÿ]⁄
Œàõ›ÿXõJHﬂBàò[\⁄Y€ò[H‹\ò]‹ë\\‹Ÿ\‹€Y[ùLåäÀôXŸ[ùY⁄\õ€ú–]ôÀ⁄Ÿ[êYŸR›\úÀ\õ›[òŸMÃŒJBààYà
\⁄Y€ò[ú⁄›[ù^JH¬àÀ»çKéKçé8†%ë»ÿ]Hõ‹à\[ù\à]àò[\ô»HûH¬àô”›]€€YP€€ù[ùZ]NNMÀô]ò[X]Jà»HÀàÿ[ôY]HH[ôT]X[YöYYù^QX⁄\⁄[€ä[ôTÿ€‹ôYò\ŸMÃŒJX⁄\⁄[€ã\⁄Y€ò[ò€€ôöY[òŸKù—›XõJ
K\⁄Y€ò[ò€€ôöY[òŸKù—›XõJ
JKëT“SïTàã€€ôöY[òŸQõ€‹àH\⁄Y€ò[ò€€ôöY[òŸKù—›XõJ
H àçKåçÃŒNà[ùLLÿ\»
åL
ãÀ\]ZY]U\ŸHÀõ\›\]ZY]U\ŸZ[ùõ‹îõÿôHHÀõZ[ù
Kà[ôTÿ€‹ôHH\⁄Y€ò[ò€€ôöY[òŸKù—›XõJ
KÀ»[ùLLà€€ôöY»HŸôÀàõ‹‹ŸY⁄^ôT€€H\⁄Y€ò[ú‹⁄][€î⁄^ôT€€àúòZ[àH^X›]‹ãòúòZ[ãàòY[ô”[ŸUY»HûH»[ŸT‹X⁄YöX—ÿ]\Àôúõ€UòY[ô”[ŸJëT“SïTàäHHÿ]⁄
Œà^Ÿ\[€äH»ù[Kà‹X⁄X[\›[ôHHëT“SïTàãà
BàHÿ]⁄
ô—^à^Ÿ\[€äH¬à\úõ‹ìŸŸŸ\ãùÿ\õäêõ›Ÿ\ùöXŸHãº'‰‚H—TSïTóHë»\úõ‹éà	Ÿô—^õY\‹ÿYŸ_H8†%[ùûHôYù\ŸYäBàù[àBàÀ»çKéKçéH8†%ù[\ë»õ‹ô[ú⁄X»€›[ù\àõ‹àTSïTà]àûH¬àÀ»çKåçéNM»8†%”ëHõ‹ô[ú⁄X»õ›»\àë»X⁄\⁄[€ãõ›€ÀàBàÀ»\ŸJ
Hÿ[]›€Ÿ\ôHÿ\úöYYHÿ[YHô\ôX›\»BàÀ»ÿ]J
Hÿ[ô[›»]€»]ô\ûHX⁄\⁄[€à‹õ›H€»T—K—ë¬àÀ»õ›‹»[ôù[\Y\ŸP€›[ù÷»ëë»óH⁄XŸKà]H[›ô\»€ù»BàÀ»ÿ]HôX\€€à€»€ëÿ]H›[Ÿ\»H\ã[[ôHXÿ€›[ù[ôÀÇàõ‹ô[ú⁄X”ŸŸŸ\ãôÿ]Jõ‹ô[ú⁄X”ŸŸŸ\ãîT—KëëÀÀúﬁ[Xõ€à[›»H\ôœÀòÿ[ë^X›]J
HOHùYKàôX\€€àH
\ôœÀõ]»çÃåL»OÇàÀ»çKåçÃåL»0©–W‘ëQïT–S‘ëPT””ëQ”“◊“T◊–W‘ëQïT–S’“U”ì◊‘ëPT””ãÇàÀ»ÿ[ë^X›]J
H\»ò[ŸH⁄[ô]ô\à⁄›[òYH\»ò[ŸK]ô[à⁄]àÀ»õÿ⁄‘ôX\€€àOHù[
ö[ò[X⁄\⁄[€ëÿ]NçåJKàH€Œàõ⁄»òàÀ»\ôYõ‹ôHŸŸŸYHŸ[ùZ[ôHì–“»ôX\€€ôYõ⁄»à8†%éŸàÃàë¬àÀ»õÿ⁄‹»€àH‹\ò]‹â‹»KåçÃåLàù[ãKôKàH›ô\ù⁄[Z[ô¬àÀ»XZõ‹ö]HŸàôYù\ÿ[»Ÿ\ôH[ùòXŸXXõKà\õ›ò[ôX\€€à\»BàÀ»öY[]^Z[ú»H⁄›[òYOYò[ŸHô\ôX›[ôàÀ»ö[ò[X⁄\⁄[€ëÿ]NçŒçMHSëPQHò[òX⁄»»]õ‹àHôZôX›àÀ»^€õ€^Kàÿ[YHò[òX⁄»\ôN»[[Y]ûH€õKõ»ô\ôX›⁄[ôŸ\ÀÇàçÃåLÀòõÿ⁄‘ôX\€€àŒàçÃåLÀò\õ›ò[ôX\€€ãöYêõ[ö»»ëë◊”ì◊‘ëPT””óÕÃåL»àBàHŒàëë◊’ëTëP’–Pî—SïÕÃåL»äH
»à]QTSïTàäBàHÿ]⁄
Œàõ›ÿXõJHﬂBàÀ»çKéKçéLH8†%ë»[Ÿ[]\ÀŸ\»õ›\ôZ⁄[\[ù\à⁄Y€ò[¬àò[\ô‘›ùX›\ò[H\ô»OHù[	âàY\ôÀòÿ[ë^X›]J
H	âÇà\ôÀòõÿ⁄‘ôX\€€èÀõ]»]ò€€ùZ[ú ìTURQUHäH]ò€€ùZ[ú ìS‘ïQ◊‘ì–êPíSUHäH]ò€€ùZ[ú ê”‘W’êQHäH]ò€€ùZ[ú ëSQTë—Sê÷W‘’‘äHHOHùYBàò[\ô‘õÿôHH\ô»OHù[	âàY\ôÀòÿ[ë^X›]J
H	âàY\ô‘›ùX›\ò[àYà
\ô‘›ùX›\ò[
H¬à\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãº'Ê™»ë»’ïP’TêSì–“»€àTSïTéà	›Àúﬁ[Xõ€H	Ÿ\ôœÀòõÿ⁄‘ôX\€€àŒàôô◊ÿõÿ⁄»üHäBàôZôX›[€ï[[Y]ûKúôX€‹ô
ëTSïTó—ë»ã\ôœÀòõÿ⁄‘ôX\€€àŒàôô◊ÿõÿ⁄»äBàH[ŸH¬àYà
\ô‘õÿôJH¬à\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHã∏¶®;Ó#»ë»“VëKTëQP—H€àTSïTéà	›Àúﬁ[Xõ€H	Ÿ\ôœÀòõÿ⁄‘ôX\€€àŒàôô◊ÿÿ]][€àüHõÿôHòYHäBàôZôX›[€ï[[Y]ûKúôX€‹ô
ëTSïTó—ë◊‘ì–ëHã\ôœÀòõÿ⁄‘ôX\€€àŒàôô◊ÿÿ]][€àäBàBàÀ»çKåéàUT’⁄X⁄»òYP]]‹ö^ô\àëQì‘ëH[ûH^X›][€Çàò[]]ô\›[HòYP]]‹ö^ô\ãò]]‹ö^ôJàô—X⁄\⁄[€çŒÕHH\ôÀ⁄Ÿ[î›]MŒÕHHÀàZ[ùHÀõZ[ùàﬁ[Xõ€HÀúﬁ[Xõ€àÿ€‹ôHH\ôœÀôYôôX›]ôQ[ùûTÿ€‹ôMÕé»Œà\⁄Y€ò[ò€€ôöY[òŸKà€€ôöY[òŸHH\ôœÀò€€ôöY[òŸHŒà\⁄Y€ò[ò€€ôöY[òŸKù—›XõJ
Kà]X[]HH\ôœÀú]X[]HŒàëTãà\‘\\ì[ŸHHŸôÀú\\ì[ŸKàô\]Y\›Yõ€⁄»HòYP]]‹ö^ô\ãë^X›][€êõ€⁄ÀëT“SïTãàùYÿ⁄X⁄‘ÿ€‹ôHHÀúÿYô]KúùYÿ⁄X⁄‘ÿ€‹ôKùZŸRYà»]èHHŒàLà\]ZY]HHÀõ\›\]ZY]U\Ÿà\–ò[õôYHò[õôY⁄Ÿ[úÀö\–ò[õôY
ÀõZ[ù
KàôTô\€€ôY⁄^ôT€€H\ôœÀú⁄^ôT€€Œà\⁄Y€ò[ú‹⁄][€î⁄^ôT€€à
BààYà
X]]ô\›[ö\—^X›]XõJ
JH¬à\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãº'‰‚|'„´»—TH	›Àúﬁ[Xõ€H	⁄Yà
]]ô\›[ö\‘⁄Y›”€õJ
JHî“Q’◊””ìHà[ŸHîëRëP’QüH	ÿ]]ô\›[úôX\€€üHäBàYà
X]]ô\›[ö\‘⁄Y›”€õJ
JHôZôX›[€ï[[Y]ûKúôX€‹ô
ëTã]]ô\›[úôX\€€äBàH[ŸH¬àò[\[ù\ê][\YH]]ô\›[ò][\Yàò[\]]‹ö^ôY⁄^ôMŒÕHHô\]Z\ôSõ›ù[
]]ô\›[ô^X›][€í[ù[ùŒÕJKúô\€€ôY⁄^ôBà\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãº'‰‚|'„´»—TH	›Àúﬁ[Xõ€HïVHà
¬àâŸ\⁄Y€ò[ô\]X[]Kô[[⁄ö_H	Ÿ\⁄Y€ò[ô\]X[]Kõò[Y_Hà
¬àô\IŸ\⁄Y€ò[ô\\›ôõ]
J_IHà
¬àú⁄^ôOIŸ\]]‹ö^ôY⁄^ôMŒÕKôõ]
 _H””à
¬àù\ôŸ]J…Ÿ\⁄Y€ò[ô^X›YôX€›ô\ûT›ù“[ù

_IHäBààÀ»çKéKçÃŒ8†%\\ã[[ŸHXZ»ö^ÇàÀ»\ŸHH\[ù\êù^Hõ›]\à€»]ôH[ŸBàÀ»€‹úôX›Hö\ô\»Hù\]\à›ÿ\[ú›XYŸÇàÀ»⁄[[ùHõ›][ô»õ›Y⁄\\êù^J
KÇàÀ»çKåçåå8†%‹[à\[ù\à›]H€õHQïTÇàÀ»^X›]‹à€€ôö\õ\»Hù^H‹[ôYàH€‹ô\ÇàÀ»‹ôX]Y⁄‹›X›]ôQ\ÀŸZ[R[ù»ôYõ‹ôHòZ[YàÀ»][›KŸö[ò[]K‹⁄^ôH][\À⁄⁄⁄[ô»]ôHõ€[YKÇàò[\‹[ôYH^X›]‹ãô\[ù\êù^Jà»HÀà⁄^ôT€€H\]]‹ö^ôY⁄^ôMŒÕKàÿ€‹ôHH\⁄Y€ò[ò€€ôöY[òŸKù—›XõJ
Kàÿ[]Hÿ[]àÿ[]€€HYôôX›]ôPò[[òŸKàY[ù]HHY[ù]Kàö[ò[]TôX⁄X⁄ŸYHùYKà][\YH\[ù\ê][\Yà
BàYà
Y\‹[ôY
H¬à\úõ‹ìŸŸŸ\ãùÿ\õäêõ›Ÿ\ùöXŸHãëT“SïTà	›Àúﬁ[Xõ€HïVW”ì’”‘SëQô[X\ŸH]]‹\õZ]»õ»[ôHôY⁄\›ò][€àäBàûH»õ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€JìSëW–ïVW”ì’”‘SëQ‘ëSPT—Qãõ[ôOQT“SïTàﬁ[Xõ€I›Àúﬁ[Xõ€HZ[ùI›ÀõZ[ùùZŸJL
_HäHHÿ]⁄
Œàõ›ÿXõJHﬂBàûH»[ôQ^X›][€ê€€‹ô[ò]‹ãúô[X\ŸRYîö[X\ûJÀõZ[ùëT“SïTàãêïVW”ì’”‘SëQäHHÿ]⁄
Œàõ›ÿXõJHﬂBàûH»ö[ò[^X›][€î\õZ]úô[X\ŸQ^X›][€äÀõZ[ù
HHÿ]⁄
Œàõ›ÿXõJHﬂBàûH»òYP]]‹ö^ô\ãúô[X\ŸT‹⁄][€äÀõZ[ùêïVW”ì’”‘SëQãòYP]]‹ö^ô\ãë^X›][€êõ€⁄ÀëT“SïTäHHÿ]⁄
Œàõ›ÿXõJHﬂBàô]\õÇàBÇà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀë\[ù\êRKõ‹[ë\
àZ[ùHÀõZ[ùàﬁ[Xõ€HÀúﬁ[Xõ€à[ùûTöXŸHHÀúôYãà[ùûT€€H\]]‹ö^ôY⁄^ôMŒÕKàY⁄öXŸHHôXŸ[ùY⁄à\\›H\⁄Y€ò[ô\\›àX\öŸ]ÿ\\ŸHÀõ\›Xÿ\à\]ZY]U\ŸHÀõ\›\]ZY]U\Ÿà\‘\\àH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKîù[ù[YS[ŸP]]‹ö]Kö\‘\\ä
KÀ»çKéKåMMå»8†%ù[ù[YH]]‹ö]Kõ››[HŸô¬àÀ»çKåçÕÕ8†%Hõ›[òŸH›»H[ùûHÿ\»€€ôö\õYY€à\»H›‹Çàõ›[òŸS›»H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀë\[ù\êRKòõ›[òŸS›”ŸçÕÕ
 Kà
Bà\[[ôRX[€€X›‹ãõXô[[ò ëT“SïTó”‘Só–QïTó–ïVWÕååäBÇàÀ»çKçãéíVàõ›YûHå»^‹›\ôH›X\ô»€õHYù\àHôX[‹[ô[ô»‹[à^\›ÀÇàYà
Àú‹⁄][€ãú]U⁄Ÿ[ààåÀú‹⁄][€ãú[ô[ô’ô\öYûHÀú‹⁄][€ãö\”‹[äH€€KõYôXﬁX€Xõ›ùåÀïå—[ô⁄[ôSX[òYŸ\ãõ€î‹⁄][€ì‹[ôY
ÀõZ[ù
BààÀú‹⁄][€ãùòY[ô”[ŸHHëT“SïTàÇàÀú‹⁄][€ãùòY[ô”[ŸQ[[⁄öHHº'‰‚HÇààYŸ º'‰‚|'„´»TïVNà	›Àúﬁ[Xõ€H	Ÿ\⁄Y€ò[ô\]X[]Kô[[⁄ö_Hà
¬àô\	Ÿ\⁄Y€ò[ô\\›ù“[ù

_IHà
¬àâ⁄Yà
ŸôÀú\\ì[ŸJHîTTàà[ŸHìUëHüHãÀõZ[ù
BàBàBàBàHÀ»€‹ŸHëÀ\ô\]Z\ôY[ŸH
TSïTàçKéKçé
BàHÿ]⁄
\^à^Ÿ\[€äH¬à\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHãº'‰‚|'„´»—TH	›Àúﬁ[Xõ€HTîì‘à	Ÿ\^õY\‹ÿYŸ_HäBàBàBàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»Së\[ù\à]ò[X][€ÇàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dààÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»SëôX\›\ûH[ŸH]ò[X][€àHõ›»õÿŸYY⁄]å»X⁄\⁄[€à[ô[ô¬àÀ»çKåéà[€€ú⁄›]ò[X][€à[›ôYëQì‘ëH⁄]€⁄[àõ‹àõ‹\à^X›][€à‹ô\ÇàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàà⁄[à
ò[ô\›[Hå—X⁄\⁄[€äH¬à\»€€KõYôXﬁX€Xõ›ùåÀïå—X⁄\⁄[€ãë^X›]HOà¬àÀ»]ô\ûHÿ[õ€öXÿ[\⁄»\»[ôXYHôXŸZ]ôY]»›€à[ùûH]
÷P”P»›€ú»]»ö[ô»X⁄ KÇàÀ»Ÿ[ô\öX»å»ÿ[õõ›ô]ûH[à›€ô\â‹»ôYù\ÿ[‹àù^H[ô\àHYôô\ô[ù›ò]YﬁI‹»Xô[Çàò[›\‹ùYLç»H€‹ôSò]]ôQ\‹]⁄LçÀö\”ò]]ôQ^X›]‹éLç ﬁX€Tö[X\ûS[ôJBàûH¬à\[[ôRX[€€X›‹ãõXô[[ò Yà
›\‹ùYLç Hïå◊—VP’UW”êUUëW”’”ëTóŒLç◊»à
»ﬁX€Tö[X\ûS[ôBà[ŸHïå◊—VP’UW’Sî’T‘ïQ”’”ëTóŒLç»äBàõ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€Jïå◊—VP’UW”êUUëW”’”ëTóŒLç»ãàõZ[ùHà
»ÀõZ[ùùZŸJL
H
»à[ôOHà
»ﬁX€Tö[X\ûS[ôH
»àÿ€‹ôOHà
»ô\›[úÿ€‹ôH
¬àà›\‹ùYHà
»›\‹ùYLç»
»àX›[€è[ÿúŸ\ùôW€ò]]ôWŸX⁄\⁄[€ó€õ◊ŸŸ[ô\öX◊‹ô]ûHäBàHÿ]⁄
Œàõ›ÿXõJHﬂBàô]\õÇàBà\»€€KõYôXﬁX€Xõ›ùåÀïå—X⁄\⁄[€ãïÿ]⁄Oà¬àÀ»ÿX⁄Hå»ÿ€‹ô\»€à⁄Ÿ[î›]Hõ‹àôX\›\ûH[ŸBàÀõ\›å‘ÿ€‹ôHHô\›[úÿ€‹ôBàÀõ\›å–€€ôöY[òŸHHô\›[ò€€ôöY[òŸKù“[ù

BààÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»å»–U“àòX⁄»ù]€â›òYHì‘ìPSBàÀ»ïUôX\›\ûH[ŸH–Sà›[]ò[X]H\»⁄Ÿ[àõ‹à]ZX⁄»ÿÿ[»BàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dà\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãñ‘–”‘íSë◊H	⁄Y[ù]Kúﬁ[Xõ€H›[I‹ô\›[úÿ€‹ô_Hô[›»ô\⁄€äBà\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãñ—P“T“S”óH	⁄Y[ù]Kúﬁ[Xõ€H–U“ÿ€‹ôOI‹ô\›[úÿ€‹ô_H€€ôèI‹ô\›[ò€€ôöY[òŸ_IHäBààÀ»⁄Y›»òX⁄»õ‹àX\õö[ô¬à⁄Y›”X\õö[ô—[ô⁄[ôKõ€ëô–õÿ⁄ŸYòYJàZ[ùHÀõZ[ùàﬁ[Xõ€HÀúﬁ[Xõ€àõÿ⁄‘ôX\€€àHïå◊’–U“‹ÿ€‹ôOI‹ô\›[úÿ€‹ô_Hãàõÿ⁄”]ô[Hïå»ãà›\úô[ùöXŸHHÀúôYãàõ‹‹ŸY⁄^ôT€€HåKà]X[]HHX⁄\⁄[€ãôö[ò[]X[]Kà€€ôöY[òŸHHô\›[ò€€ôöY[òŸKù—›XõJ
Kà\ŸHHX⁄\⁄[€ãú\ŸKà
BààÀ»çKéKåÕH»çKéKåÕLéàúöYŸH›ô\úöYH€àå»–U“8†%ÿ]YûBàÀ»õ[ô8¢iMå
»X⁄8¢iMMH
»\]ZY]KS“»
»ò]K[[Z]àŸŸ⁄[ôÀ[€õBàÀ»õ‹à]ô\ûH⁄Ÿ[é»^X›][€à€õH⁄[à€€ùöX›[€à\»Y⁄ÇàYà
Y[YPúöYŸUô\ôX›Àú⁄›[[ù\àOHùYJH¬àò[
[›À⁄JHHúöYŸS›ô\úöYP[›ŸY
Y[YPúöYŸUô\ôX›ÀõZ[ùY[ù]Kúﬁ[Xõ€
BàYà
[› H¬àûH¬àò[úöYŸT⁄^ôHHåBà\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãº'„"HîíQ—H’ëTîíQH€àå◊’–U“à	⁄Y[ù]Kúﬁ[Xõ€HX⁄I€Y[YPúöYŸUô\ôX›ùX⁄ÿ€‹ô_Hõ[ôI€Y[YPúöYŸUô\ôX›òõ[ôYÿ€‹ô_HäBàYŸ º'„"HúöYŸHïVNà	⁄Y[ù]Kúﬁ[Xõ€Hå◊’–U“›ô\úöYHX⁄I€Y[YPúöYŸUô\ôX›ùX⁄ÿ€‹ô_Hõ[ôI€Y[YPúöYŸUô\ôX›òõ[ôYÿ€‹ô_H	ÿúöYŸT⁄^ô_H””ãÀõZ[ù
Bà^X›]‹ãùå–ù^Jà»HÀà⁄^ôT€€HúöYŸT⁄^ôKàÿ[]€€HYôôX›]ôPò[[òŸKàå‘ÿ€‹ôHHY[YPúöYŸUô\ôX›òõ[ôYÿ€‹ôKàå–ò[ôHìQSQW–îíQ—Hãàå–€€ôöY[òŸHHååàÿ[]Hÿ[]à\››XÿŸ\‹Ÿù[€\»H\››XÿŸ\‹Ÿù[€\Àà‹[î‹⁄][€ê€›[ùH›]\Àõ‹[î‹⁄][€ê€›[ùà›[^‹›\ôT€€H›]\Àù›[^‹›\ôT€€à
BàHÿ]⁄
ôNà^Ÿ\[€äH¬à\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHãº'„"HúöYŸH^X›]HòZ[Y€à–U“	⁄Y[ù]Kúﬁ[Xõ€Nà	ÿôKõY\‹ÿYŸ_HäBàBàH[ŸH¬à\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHäH»º'„"HúöYŸH›ô\úöYH““T
–U“	⁄Y[ù]Kúﬁ[Xõ€JNà	⁄HàBàBàBààÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»åÀå»íVà»ì’ëUTìàH[›»ôX\›\ûH[ŸH]ò[X][€àô[›»BàÀ»ôX\›\ûH[ŸHù[ú»””ê’TîëSïH[ôÿ[àÿÿ[–U“⁄Ÿ[ú¬àÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»ô]ö[›\€Nàô]\õà
ì–“—QôX\›\ûH[ŸHJBàÀ»çKéKéLŒàôX\›\ûH[ôXYH]ò[X]YXõ›ôH
[ôHçJKÇàÀ»ô]\õö[ô»\ôHô]ô[ù»YÿXﬁHì”S’S”ó—–UH€ÀYö\ö[ôÀÇàô]\õÇàBàà\»€€KõYôXﬁX€Xõ›ùåÀïå—X⁄\⁄[€ãî⁄Y›”€õHOà¬àÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»å»“Q’◊””ìNàôK\õ‹‹ÿ[⁄[X\õö[ô»€õBàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dà\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãñ—P“T“S”óH	⁄Y[ù]Kúﬁ[Xõ€H“Q’◊””ìH	‹ô\›[úôX\€€üHäBààÀ»⁄Y›»òX⁄»õ‹àX\õö[ô¬à⁄Y›”X\õö[ô—[ô⁄[ôKõ€ëô–õÿ⁄ŸYòYJàZ[ùHÀõZ[ùàﬁ[Xõ€HÀúﬁ[Xõ€àõÿ⁄‘ôX\€€àHïå◊‘“Q’◊””ìW…‹ô\›[úôX\€€üHãàõÿ⁄”]ô[Hïå◊‘ëW‘ì‘‘–Sãà›\úô[ùöXŸHHÀúôYãàõ‹‹ŸY⁄^ôT€€HåKà]X[]HHX⁄\⁄[€ãôö[ò[]X[]Kà€€ôöY[òŸHHô\›[ò€€ôöY[òŸKù—›XõJ
Kà\ŸHHX⁄\⁄[€ãú\ŸKà
BààÀ»çKéKåÕH»çKéKåÕLéàúöYŸH›ô\úöYH€àå»“Q’◊””ìH8†%ÿ]YÇàYà
Y[YPúöYŸUô\ôX›Àú⁄›[[ù\àOHùYJH¬àò[
[›À⁄JHHúöYŸS›ô\úöYP[›ŸY
Y[YPúöYŸUô\ôX›ÀõZ[ùY[ù]Kúﬁ[Xõ€
BàYà
[› H¬àûH¬àò[úöYŸT⁄^ôHHåBà\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãº'„"HîíQ—H’ëTîíQH€àå◊‘“Q’◊””ìNà	⁄Y[ù]Kúﬁ[Xõ€HX⁄I€Y[YPúöYŸUô\ôX›ùX⁄ÿ€‹ô_Hõ[ôI€Y[YPúöYŸUô\ôX›òõ[ôYÿ€‹ô_HäBàYŸ º'„"HúöYŸHïVNà	⁄Y[ù]Kúﬁ[Xõ€Hå◊‘“Q’»›ô\úöYHX⁄I€Y[YPúöYŸUô\ôX›ùX⁄ÿ€‹ô_Hõ[ôI€Y[YPúöYŸUô\ôX›òõ[ôYÿ€‹ô_H	ÿúöYŸT⁄^ô_H””ãÀõZ[ù
Bà^X›]‹ãùå–ù^Jà»HÀà⁄^ôT€€HúöYŸT⁄^ôKàÿ[]€€HYôôX›]ôPò[[òŸKàå‘ÿ€‹ôHHY[YPúöYŸUô\ôX›òõ[ôYÿ€‹ôKàå–ò[ôHìQSQW–îíQ—Hãàå–€€ôöY[òŸHHååàÿ[]Hÿ[]à\››XÿŸ\‹Ÿù[€\»H\››XÿŸ\‹Ÿù[€\Àà‹[î‹⁄][€ê€›[ùH›]\Àõ‹[î‹⁄][€ê€›[ùà›[^‹›\ôT€€H›]\Àù›[^‹›\ôT€€à
BàHÿ]⁄
ôNà^Ÿ\[€äH¬à\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHãº'„"HúöYŸH^X›]HòZ[Y€à“Q’◊””ìH	⁄Y[ù]Kúﬁ[Xõ€Nà	ÿôKõY\‹ÿYŸ_HäBàBàH[ŸH¬à\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHäH»º'„"HúöYŸH›ô\úöYH““T
“Q’◊””ìH	⁄Y[ù]Kúﬁ[Xõ€JNà	⁄HàBàBàBààô]\õÇàBàà\»€€KõYôXﬁX€Xõ›ùåÀïå—X⁄\⁄[€ãîôZôX›YOà¬àÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»å»ëRëP’à€‹àŸ]\‘àõ›][ô»»[õ›\à^Y\ÇàÀ»çKåãåLéà“U”“Só––SëQUHôZôX›[€àYX[ú»õ]⁄]€⁄[à^Y\à[ôH]ÇàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dààÀ»⁄X⁄»Yà\»\»Hõ›][ô»ôZôX›[€à
⁄]€⁄[àÿ[ôY]JBàò[\‘⁄]€⁄[îõ›][ô»Hô\›[úôX\€€ãò€€ùZ[ú î“U”“Só––SëQUHäBààYà
\‘⁄]€⁄[îõ›][ô H¬àÀ»çKåãåLéà€â›ô]\õàH]H⁄]€⁄[à]ò[X][€àŸX›[€à[ôH\¬à\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHãñ’åﬂì’UWH	⁄Y[ù]Kúﬁ[Xõ€H8°§à“U”“Sà	‹ô\›[úôX\€€üHäBàÀ»ò[õ›Y⁄»⁄]€⁄[à^Y\à]ò[X][€àô[›¬àH[ŸH¬àÀ»ùYHôZôX›[€àH⁄Y›»òX⁄»[ôô]\õÇà\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãñ—P“T“S”óH	⁄Y[ù]Kúﬁ[Xõ€HëRëP’	‹ô\›[úôX\€€üHäBàôZôX›[€ï[[Y]ûKúôX€‹ô
ëP“T“S”àãô\›[úôX\€€äBààÀ»⁄Y›»òX⁄¬à⁄Y›”X\õö[ô—[ô⁄[ôKõ€ëô–õÿ⁄ŸYòYJàZ[ùHÀõZ[ùàﬁ[Xõ€HÀúﬁ[Xõ€àõÿ⁄‘ôX\€€àHïå◊‘ëRëP’…‹ô\›[úôX\€€üHãàõÿ⁄”]ô[Hïå»ãà›\úô[ùöXŸHHÀúôYãàõ‹‹ŸY⁄^ôT€€HåKà]X[]HHX⁄\⁄[€ãôö[ò[]X[]Kà€€ôöY[òŸHHåà\ŸHHX⁄\⁄[€ãú\ŸKà
BààÀ»çKéKåÕH»çKéKåÕLéàúöYŸH›ô\úöYH€àå»ëRëP’8†%ÿ]YÇàYà
Y[YPúöYŸUô\ôX›Àú⁄›[[ù\àOHùYJH¬àò[
[›À⁄JHHúöYŸS›ô\úöYP[›ŸY
Y[YPúöYŸUô\ôX›ÀõZ[ùY[ù]Kúﬁ[Xõ€
BàYà
[› H¬àûH¬àò[úöYŸT⁄^ôHHåBà\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãº'„"HîíQ—H’ëTîíQH€àå◊‘ëRëP’à	⁄Y[ù]Kúﬁ[Xõ€HX⁄I€Y[YPúöYŸUô\ôX›ùX⁄ÿ€‹ô_Hõ[ôI€Y[YPúöYŸUô\ôX›òõ[ôYÿ€‹ô_HäBàYŸ º'„"HúöYŸHïVNà	⁄Y[ù]Kúﬁ[Xõ€Hå◊‘ëRëP’›ô\úöYHX⁄I€Y[YPúöYŸUô\ôX›ùX⁄ÿ€‹ô_Hõ[ôI€Y[YPúöYŸUô\ôX›òõ[ôYÿ€‹ô_H	ÿúöYŸT⁄^ô_H””ãÀõZ[ù
Bà^X›]‹ãùå–ù^Jà»HÀà⁄^ôT€€HúöYŸT⁄^ôKàÿ[]€€HYôôX›]ôPò[[òŸKàå‘ÿ€‹ôHHY[YPúöYŸUô\ôX›òõ[ôYÿ€‹ôKàå–ò[ôHìQSQW–îíQ—Hãàå–€€ôöY[òŸHHååàÿ[]Hÿ[]à\››XÿŸ\‹Ÿù[€\»H\››XÿŸ\‹Ÿù[€\Àà‹[î‹⁄][€ê€›[ùH›]\Àõ‹[î‹⁄][€ê€›[ùà›[^‹›\ôT€€H›]\Àù›[^‹›\ôT€€à
BàHÿ]⁄
ôNà^Ÿ\[€äH¬à\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHãº'„"HúöYŸH^X›]HòZ[Y€àëRëP’	⁄Y[ù]Kúﬁ[Xõ€Nà	ÿôKõY\‹ÿYŸ_HäBàBàH[ŸH¬à\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHäH»º'„"HúöYŸH›ô\úöYH““T
ëRëP’	⁄Y[ù]Kúﬁ[Xõ€JNà	⁄HàBàBàBààô]\õÇàBàBàà\»€€KõYôXﬁX€Xõ›ùåÀïå—X⁄\⁄[€ãêõÿ⁄—ò][Oà¬àÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»å»ì–“◊—êUSàò][ö\⁄»]X›YàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dà\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãñ—P“T“S”óH	⁄Y[ù]Kúﬁ[Xõ€Hì–“◊—êUS	‹ô\›[úôX\€€üHäBàô]\õÇàBàà\»€€KõYôXﬁX€Xõ›ùåÀïå—X⁄\⁄[€ãêõÿ⁄ŸYOà¬àÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»å»ì–“ŒàYÿXﬁHò][õÿ⁄¬àÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dà\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãñ—P“T“S”óH	⁄Y[ù]Kúﬁ[Xõ€Hì–“◊—êUS	‹ô\›[úôX\€€üHäBàô]\õÇàBàà[ŸHOà¬àÀ»å»õ›ôXYH‹à\úõ‹àH⁄⁄\\»⁄Ÿ[Çà\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHãñ’å◊H	⁄Y[ù]Kúﬁ[Xõ€Hì’‘ëPQHäBàô]\õÇàBàBààHÿ]⁄
åŸNà^Ÿ\[€äH¬à\úõ‹ìŸŸŸ\ãô\úõ‹äêõ›Ÿ\ùöXŸHãñ’å◊H	⁄Y[ù]Kúﬁ[Xõ€HTîì‘à	›åŸKõY\‹ÿYŸ_HäBàô]\õÇàBààÀ»çKéKéLŒà[ûHåÀY[òXõY€ŸH]]ôXX⁄\»\ôH
KôÀàôZôX›YàÀ»⁄]“U”“Só––SëQUHõ›][ôÀ⁄X⁄[ù[ù[€ò[Hò[»õ›Y⁄àÀ»H⁄[äH⁄›[ì’ôKY[ù\àHYÿXﬁHì”S’S”ó—–UK—ë»\[[ôBàÀ»8†%[[Y⁄XõH^Y\ú»
ôX\›\ûK⁄]€⁄[ãõYP⁄\[€€ú⁄›T
BàÀ»]ôH[ôXYH]ò[X]YXõ›ôKàô]\õö[ô»\ôHô]ô[ù»BàÀ»‹›Zÿ»“Q’◊””ìH[Z\‹⁄[€àŸHÿ]»[àH]Y]ŸÀÇàô]\õÇàBàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»ì’NàôX\›\ûH[ŸHõ›»ù[ú»ëQì‘ëHHå»⁄[àõÿ⁄»
Xõ›ôJBàÀ»»[ú›\ôH]]ò[X]\»S⁄Ÿ[ú»ôYÿ\ô\‹»Ÿàå»X⁄\⁄[€ãÇàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dààÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»Q–P÷HêSêP“Œà€õHù[ú»Yàå»\»\ÿXõYàÀ»\»]⁄[ôH\ôXÿ]Y€òŸHå»\»ù[Hò[Y]YàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dÇàÀ»çKéKéMàX›X[H[ôõ‹òŸH⁄]H€€[Y[ùXõ›ôHõ€Z\ŸYà⁄[àå»\¬àÀ»[òXõYHYÿXﬁHì”S’S”ó—–UH»ë»\[[ôHô[›»\»XY€ŸBàÀ»ù]ÿ\»›[ö\ö[ô»õ‹à⁄Ÿ[ú»⁄\ôHå»ÿ\»⁄⁄\Y]ÃçH
Z]\ÇàÀ»ôXÿ]\ŸHÀú‹⁄][€ãö\”‹[àOHùYK‹àå—[ô⁄[ôSX[òYŸ\ãö\‘ôXYJ
Hÿ\¬àÀ»ò[ŸJKà‹ŸH[Z\‹⁄[€ú»õŸXŸYH[ù€Hñ’åﬂì”S’S”ó—–UWHàÀ»[›œYò[ŸH8°§à“Q’◊””ìHà[ô\»ŸHÿ]»€àïS»”ì’»»Sî»¬àÀ»Sà»Ÿ»»T—–H»ê‘–»»TìRSêS»–UTì“Q»“Qà»H8†%õ€ôHŸÇàÀ»⁄X⁄Ÿ\ôH]ô\àåÀ\ÿ€‹ôYà\ôYÿ]H€àŸôÀùå—[ô⁄[ôQ[òXõY€»BàÀ»YÿXﬁH]\»Ÿ[ùZ[ô[H\ôXÿ]Y⁄[àå»\»€ãÇàYà
ŸôÀùå—[ô⁄[ôQ[òXõY	âà]Àú‹⁄][€ãö\”‹[äH¬àô]\õÇàBÇàÀ»YÿXﬁH›\ô\‹⁄[€à[ò[H
õ‹à€€\\ö\€€àŸŸ⁄[ô Bàò[›\ô\‹⁄[€î[ò[HH\›öXù][€ëòYP]õ⁄Y\ãôŸ]›\ô\‹⁄[€î[ò[JY[ù]KõZ[ù
BààÀ»8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• àÀ»Të–UNàõÿ⁄»YŸOT““T‹à€€ôèLëQì‘ëHÿ[ôY]Hõ€[›[€ÇàÀ»çKåéà[›»““Tõ›Y⁄\ö[ô»õ€››ò\
å	HX\õö[ô Hõ‹àå»X\õö[ô¬àÀ»\»ô]ô[ù»ÿ\òòYŸHúõ€H€⁄[ô»õ›Y⁄–SëQUK‘ì‘‘—Q‘“VíSë¬àÀ»8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• àò[YŸUô\ôX››àHX⁄\⁄[€ãôYŸT]X[]HÀ»êHãêàãê»ã‹àî““TÇàò[€€ôïò[YHHX⁄\⁄[€ãòZP€€ôöY[òŸBààÀ»⁄X⁄»YàŸI‹ôH[àõ€››ò\\ŸH8†%[›»““TòY\»õ›Y⁄õ‹àå»X\õö[ôÀÇàÀ»ô\⁄€[Y€ôY⁄]çKå»À\\ŸH›\ùôNàõ€››ò\ù[ú»8°§åçH
ö\ú›LòY\ KÇàÀ»ÿ\»åå⁄X⁄ÿ\»›][ô»Ÿôàõ€››ò\X\õö[ô»]€õHåLòY\ÀÇàò[X\õö[ô‘õŸ‹ô\‹»HûH¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀëõZYX\õö[ô–RKôŸ]X\õö[ô‘õŸ‹ô\‹ 
BàHÿ]⁄
Œà^Ÿ\[€äH»åBàò[\–õ€››ò\H€€KõYôXﬁX€Xõ›ô[ô⁄[ôKîù[ù[YS[ŸP]]‹ö]Kö\‘\\ä
H	âàX\õö[ô‘õŸ‹ô\‹»çÀ»çKåçåNà\\ã[€õH⁄⁄\[›ÿ[òŸN»]ôHY\»úõ€HòYHBÇàÀ»çKéKåÃHìRQàHõ›⁄€‹Ÿ\»]»›€à€€ôàõ€‹àöXHõZYX\õö[ô–RKÇàÀ»õ€››ò\
	JNàåMH8†%⁄YH‹[ãÿ]\à]KÇàÀ»X]\ôH
	JNàçH8†%ö[\à›ÀX€€ùöX›[€àõ⁄\ŸH\»⁄[úò]H]HXÿ‹ùY\ÀÇàÀ»\»öYù»⁄]]ôH\ôõ‹õX[òŸH8†%õ»[X[ã\Ÿ]ù[Xô\à[àH›]ÇàÀ»çKéKçKÕŒàìRQ““TX[›ÿ[òŸKà\ô€ŸYò[ŸXYX[ù]ô\ûH““TàÀ»ÿ[ôY]Hÿ\»⁄Y›À]òX⁄ŸYõ‹ô]ô\ãàõ›»õZY
»ÿX⁄YÇàÀ¬àÀ»çKéKçŒà›ÿ\»òYR\›‹ûT›‹ôKôŸ]õ›ô[ëYŸPÿX⁄Y

H8†%ô]ö[›\¬àÀ»ô\ú⁄[€àÿ[Yù[Ÿ]›] 
H\ôH\ã]⁄Ÿ[ã⁄X⁄YÀMù[àÀ»]\ò][€ú»ŸàHòYH\›[ô›\ùôYHÿÿ[õô\à€‹õ›][ô\¬àÀ»
\Ÿ\àÿ]»ÿ]⁄\››‹‹[][ô»[ù[Hõ›ô\›\ù
KÇàò[õ›ô[ëYŸHH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKïòYR\›‹ûT›‹ôKôŸ]õ›ô[ëYŸPÿX⁄Y

Bàò[õ›ô[ï⁄[îò]HHõ›ô[ëYŸKù⁄[îò]Bàò[YX[ö[ôŸù[€›[ùHõ›ô[ëYŸKõYX[ö[ôŸù[òY\¬àò[\‘õ›ô[ëYŸHHõ›ô[ëYŸKö\‘õ›ô[ëYŸBÇàÀ»çKåçåH8†%““T€X\õö[ôÀ[‹[àû\\‹Ÿ\»\ôH\\ã[€õKàõ›ô[à]ôHYŸBàÀ»ÿ[à⁄\H⁄^ôK›X›XÀù]]ÿ[õõ››ô\úöYHÿYô]KZ\⁄““TYZ\‹⁄[€ãÇàò[[›‘⁄⁄\õ‹ìX\õö[ô»H\–õ€››ò\àò[ôMLX\õö[ô”‹[àHûH»€€KõYôXﬁX€Xõ›ô[ô⁄[ôKîù[ù[YS[ŸP]]‹ö]Kö\‘\\ä
H	âà€€KõYôXﬁX€Xõ›ô[ô⁄[ôKëúôYTò[ôŸS[ŸKö\’⁄YS‹[ä
HHÿ]⁄
Œàõ›ÿXõJH»ò[ŸHBàò[Z[êõ€››ò\€€ôàH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀëõZYX\õö[ô–RKôŸ]\\ê€€ôöY[òŸQõ€‹ä
Kù“[ù

BÇàÀ»çKååŒÃH8†%‹\ò]‹à‘Húõ€HHãLM»åéåLH‹\ò][€ò[[\ÇàÀ»8†(à‘èNKç	H€àLM»òY\À€ôŸ\›‹‹»›ôXZ»çãÀé	KÇàÀ»8†(à€[⁄⁄[ôÀY›[àŸ»[ô\»ô\X]Yõ‹à€û[À–T–—Së–“Q”VMéÇàÀ»’åﬂ““T”’ëTîíQWHPTìíSë◊”‘Só‘ëMLàÀ»YŸOT““T€€ôèNX\õö[ôœL	H[›⁄[ô»õ›Y⁄àÀ¬àÀ»ôMLX\õö[ô”‹[à
\\ã[€õHúôYTò[ôŸS[ŸKö\’⁄YS‹[ãYô][YHŸ[»L
BàÀ»›\úô[ùHXZŸ\»H⁄€H““T»€€ôãYõ€‹àÿ]Hô[›»\ÿ\X\ã€¬àÀ»[ùûPRONXù]UåœT““T
ÿ€€ôèNÿ[ôY]\»ù^H€à	LMà\]ZY]H⁄Ÿ[ú¬àÀ»[ô[[YYX][H‹ŸKàH‹\ò]‹â‹»ÿ›ö[ôH8†%ùHY[YHòY\ÇàÀ»]\›ô]ô\à⁄⁄ŸH]Ÿ[à›]à8†%\»ô\Ÿ\ùôYûHŸY\[ô»ôML‹[ÇàÀ»[à‹\ö]ù]ôMLÿ\»ôZ[ô»[ù\úô]Y\»
õ]\ò[Jàòù^BàÀ»[û][ô»⁄][ûH⁄Y€ò[ã⁄X⁄\»⁄]õŸXŸ\»HõYYÇàÀ¬àÀ»›\ô⁄Xÿ[ÿ[ö]Hõ€‹ú»]ôML]\›[ÿ^\»ô\‹X›ÇàÀ»Kà8†%å»““T]\›]ôH€€ôàèHà0Â»Z[êõ€››ò\€€ôãà]àÀ»X\õö[ôœL	HHõZYõ€‹à\»åÀ€»““Tô\]Z\ô\»€€ôàèHé¬àÀ»]X\õö[ôœN	HHõ€‹à\»åÕã€»““Tô\]Z\ô\»€€ôàèHÃãÇàÀ»\»›[]»’ì”ë»⁄Y€ò[»õ›Y⁄\ö[ô»^‹ò][€é»]àÀ»€õHõÿ⁄‹»H€€ôèLãÕŒõ⁄\ŸH]	HX\õö[ô»[Z]ÀÇàÀ»ãàH8†%îëT“”USê“[ôHô\]Z\ô\»\›\]ZY]U\ŸèH	ZÀà€\àÀ»€à	Z»\]ZY]HX]»H\ôŸ][à€ôHõ›]Hõ›[ô]ö\àÀ»ôYÿ\ô\‹»Ÿà›»›õ€ô»H⁄Y€ò[€⁄‹ÀÇàÀ»ÀàH8†%[ö]ô\úÿ[\]ZY]Hÿ[ö]Nà[ûHÿ[ôY]H⁄]àÀ»\›\]ZY]U\Ÿà[ô	ö»\»\ôXõÿ⁄ŸYà
ŸH€\ò]BàÀ»\›\]ZY]U\ŸOHåôXÿ]\ŸH]ù\›YX[ú»ŸH]ô[â›àÀ»€Y]Y]8†%]Hõ‹õX[õ›»ù[ãäBàÀ¬àÀ»XX⁄õÿ⁄»‹ö]\»“Q’◊””ìHõ›Y⁄H^\›[ô»⁄Y›”X\õö[ô—[ô⁄[ôBàÀ»]ÿ^H€»Hå»úòZ[à›[X\õú»úõ€HHôZôX›[€ãù\›⁄]›]àÀ»ù\õö[ô»ÿ\][Çàò[[ôU\HH
X⁄\⁄[€ãú\ŸHŒààäKù\\òÿ\ŸJ
Bàò[\—úô\⁄][ò⁄H[ôU\Kò€€ùZ[ú ëîëT“”USê“äH[ôU\Kò€€ùZ[ú îST—ïSàäHà[ôU\Kò€€ùZ[ú îêVQUSW”ëU»äBàò[\U\ŸHûH»Àõ\›\]ZY]U\ŸHÿ]⁄
Œàõ›ÿXõJH»åBàò[ôML⁄⁄\€€ôëõ€‹àH
à
àZ[êõ€››ò\€€ôäKò€Ÿ\òŸP]X\›
äBàò[⁄⁄\õ⁄\ŸR[îôMLHYŸUô\ôX››àOHî““Tà	âà€€ôïò[YHôML⁄⁄\€€ôëõ€‹Çàò[úô\⁄][ò⁄\T›\ùôYH\—úô\⁄][ò⁄	âà\U\Ÿ[àåKãçŒNNKåàò[[ö]ô\úÿ[\T›\ùôYH\U\Ÿ[àåKãåWŒNNKåàò[ôMLÿ[ö]Põÿ⁄»HôMLX\õö[ô”‹[à	âà
⁄⁄\õ⁄\ŸR[îôMLúô\⁄][ò⁄\T›\ùôY[ö]ô\úÿ[\T›\ùôY
BàYà
ôMLÿ[ö]Põÿ⁄»	âà]Àú‹⁄][€ãö\”‹[äH¬àò[⁄HH⁄[à¬à⁄⁄\õ⁄\ŸR[îôMLOàî““T”ì“T—Wÿ€€ôó…ÿ€€ôïò[YKù“[ù

_Wœ…‹ôML⁄⁄\€€ôëõ€‹üHÇàúô\⁄][ò⁄\T›\ùôYOàëîëT“”USê“”TW‘’TïëQ…€\U\Ÿù“[ù

_WœÕLÇà[ö]ô\úÿ[\T›\ùôYOàìTW‘’TïëQ…€\U\Ÿù“[ù

_WœÃåÇà[ŸHOàîëML‘–SíUHÇàBà\úõ‹ìŸŸŸ\ãö[ôõ àêõ›Ÿ\ùöXŸHãàñ’åﬂëML‘–SíUW–ì–“◊H	⁄Y[ù]Kúﬁ[Xõ€HôX\€€èI⁄Hà
¬àôYŸOIYŸUô\ôX››à€€ôèIÿ€€ôïò[YKù“[ù

_H\OI€\U\Ÿù“[ù

_H8°§à“Q’◊””ìHãà
Bà€€KõYôXﬁX€Xõ›ô[ô⁄[ôKî⁄Y›”X\õö[ô—[ô⁄[ôKõ€ëô–õÿ⁄ŸYòYJàZ[ùHÀõZ[ùàﬁ[Xõ€HÀúﬁ[Xõ€àõÿ⁄‘ôX\€€àHîëML‘–SíUW…›⁄_Hãàõÿ⁄”]ô[HîëML‘–SíUHãà›\úô[ùöXŸHHÀúôYãàõ‹‹ŸY⁄^ôT€€HåKà]X[]HHX⁄\⁄[€ãôö[ò[]X[]Kà€€ôöY[òŸHH€€ôïò[YKà\ŸHHX⁄\⁄[€ãú\ŸKà
Bàô]\õÇàBÇàYà
\ôMLX\õö[ô”‹[à	âà

YŸUô\ôX››àOHî““Tà	âàX[›‘⁄⁄\õ‹ìX\õö[ô H€€ôïò[YHZ[êõ€››ò\€€ôäJH¬àÀ»çKéKåçÃíVà‘íUP–S8†%”ìH⁄⁄\SïñHYàÿ€‹ôH\»€»›ÀÇàÀ»ëUëTàô]\õà\ôHYà‹⁄][€à\»[ôXYH‘Sà8†%]€›[⁄[H^]]àÀ»[ôX]ôH]ôH‹⁄][€ú»€€\][H[õ[€ö]‹ôY
õ»‘”›ôX\›\ûH^]⁄X⁄‹ KÇàYà
]Àú‹⁄][€ãö\”‹[äH¬à\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãñ’åﬂì”S’S”ó—–UWH	⁄Y[ù]Kúﬁ[Xõ€H[›œYò[ŸHà
¬àúôX\€€èYYŸW…ŸYŸUô\ôX››ãõ›Ÿ\òÿ\ŸJ
_Wÿ€€ôó…ÿ€€ôïò[YKù“[ù

_H
õ€‹èIZ[êõ€››ò\€€ôäH8°§à“Q’◊””ìHäBààÀ»⁄Y›»òX⁄»õ‹àX\õö[ô¬à€€KõYôXﬁX€Xõ›ô[ô⁄[ôKî⁄Y›”X\õö[ô—[ô⁄[ôKõ€ëô–õÿ⁄ŸYòYJàZ[ùHÀõZ[ùàﬁ[Xõ€HÀúﬁ[Xõ€àõÿ⁄‘ôX\€€àHîì”S’S”ó—–UWŸYŸW…ŸYŸUô\ôX››üWÿ€€ôó…€€ôïò[YHãàõÿ⁄”]ô[HìQ–P÷W—–UHãà›\úô[ùöXŸHHÀúôYãàõ‹‹ŸY⁄^ôT€€HåKà]X[]HHX⁄\⁄[€ãôö[ò[]X[]Kà€€ôöY[òŸHH€€ôïò[YKà\ŸHHX⁄\⁄[€ãú\ŸKà
Bààô]\õàÀ»^]ôYõ‹ôH–SëQUK‘ì‘‘—Q
[ùûH€õH8†%‹⁄][€à\»õ›‹[äBàBàÀ»Yà‹⁄][€àT»‹[éàò[õ›Y⁄»^]X[òYŸ[Y[ù
ÃLJH€»”’ö\ôH€‹úôX›BàBààÀ»Ÿ»⁄[à⁄⁄\›ô\úöYH\»\ŸYàYà

[›‘⁄⁄\õ‹ìX\õö[ô»ôMLX\õö[ô”‹[äH	âàYŸUô\ôX››àOHî““TäH¬àò[ôX\€€àH⁄[à¬àôMLX\õö[ô”‹[àOàìPTìíSë◊”‘Só‘ëMLÇà\‘õ›ô[ëYŸH	âà€€KõYôXﬁX€Xõ›ô[ô⁄[ôKîù[ù[YS[ŸP]]‹ö]Kö\‘\\ä
HOàîTTó‘ì’ëSó—Q—H
‹èI‹õ›ô[ï⁄[îò]Kù“[ù

_IHèIYX[ö[ôŸù[€›[ù
HÇà[ŸHOàêì”’’êTÇàBà\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãñ’åﬂ““T”’ëTîíQWH	⁄Y[ù]Kúﬁ[Xõ€H	ôX\€€àà
¬àôYŸOIYŸUô\ôX››à€€ôèIÿ€€ôïò[YKù“[ù

_HX\õö[ôœI X\õö[ô‘õŸ‹ô\‹»
àL
Kù“[ù

_IH[›⁄[ô»õ›Y⁄äBàBààÀ»8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• àÀ»Të–UHéàõÿ⁄»ÀY‹òYH
»›»€€ôöY[òŸBàÀ»çKåãåLéà\\à[ŸH\»’—Tàõ€‹à»[›»[‹ôHX\õö[ô¬àÀ»8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• àò[\–—‹òYHHX⁄\⁄[€ãúŸ]\]X[]HOHê»àX⁄\⁄[€ãúŸ]\]X[]HOHëÇàò[õZY—‹òYP€€ôëõ€‹àHûH¬àò[X\õö[ô‘õŸ‹ô\‹»H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀëõZYX\õö[ô–RKôŸ]X\õö[ô‘õŸ‹ô\‹ 
BàÀ»çKåçåNà[ŸH[öY[òﬁH\»\\ã[€õKàõ›ô[à]ôHYŸHÿ[à⁄\BàÀ»⁄^ôK›X›XÀù]]\›õ››Ÿ\àÀY‹òYHÿYô]KÿYZ\‹⁄[€àõ€‹úÀÇàò[[öY[ùH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKì[ŸS[öY[òﬁKù\ŸS[öY[ùÿ]\ ŸôÀú\\ì[ŸJBàYà
[öY[ù
H¬àÀ»\\à€õNàô\ûH›»õ€‹à»X^[Z\ŸHX\õö[ô»õ€[YBà
H
»
X\õö[ô‘õŸ‹ô\‹»
àKå
JKù“[ù

Kò€Ÿ\òŸR[äKL
BàH[ŸH¬àÀ»]ôNà[Ÿ\ò]Hõ€‹àúõ€HòYHBà
H
»
X\õö[ô‘õŸ‹ô\‹»
àå
JKù“[ù

Kò€Ÿ\òŸR[äKL BàBàHÿ]⁄
Œà^Ÿ\[€äH»Yà
ŸôÀú\\ì[ŸJHH[ŸHHBààÀ»çKéNàYàõ€››ò\““T›ô\úöYHÿ\»\ŸY]ÿ]HK€â›ôKXõÿ⁄»]ÿ]HãÇàÀ»\ŸH⁄Ÿ[ú»\ôH[Xô\ò][H]õ›Y⁄õ‹àX\õö[ô»]ô[à⁄]€€ôèLÇàYà
\ôMLX\õö[ô”‹[à	âà\–—‹òYH	âà€€ôïò[YHõZY—‹òYP€€ôëõ€‹à	âàX[›‘⁄⁄\õ‹ìX\õö[ô H¬àÀ»çKéKåçÃíVàÿ[YH\»ÿ]HH8†%”ìHõÿ⁄»SïñKô]ô\à⁄[^]]õ‹à‹[à‹⁄][€ú¬àYà
]Àú‹⁄][€ãö\”‹[äH¬à\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãñ’åﬂì”S’S”ó—–UWH	⁄Y[ù]Kúﬁ[Xõ€H[›œYò[ŸHà
¬àúôX\€€èP◊Ÿ‹òYWÿ€€ôó…ÿ€€ôïò[YKù“[ù

_Wÿô[›◊…õZY—‹òYP€€ôëõ€‹à8°§à“Q’◊””ìHäBàà€€KõYôXﬁX€Xõ›ô[ô⁄[ôKî⁄Y›”X\õö[ô—[ô⁄[ôKõ€ëô–õÿ⁄ŸYòYJàZ[ùHÀõZ[ùàﬁ[Xõ€HÀúﬁ[Xõ€àõÿ⁄‘ôX\€€àHîì”S’S”ó—–UW–◊—‘êQW–””ëó—ì”‘àãàõÿ⁄”]ô[HìQ–P÷W—–UHãà›\úô[ùöXŸHHÀúôYãàõ‹‹ŸY⁄^ôT€€HåKà]X[]HHX⁄\⁄[€ãôö[ò[]X[]Kà€€ôöY[òŸHH€€ôïò[YKà\ŸHHX⁄\⁄[€ãú\ŸKà
Bààô]\õàÀ»^]ôYõ‹ôH–SëQUK‘ì‘‘—Q
[ùûH€õH8†%‹⁄][€à\»õ›‹[äBàBàÀ»Yà‹⁄][€àT»‹[éàò[õ›Y⁄»^]X[òYŸ[Y[ùàBààÀ»çKåçÃLN0©’W‘—UÕçÃW—SUQ‘’TïíUëQ“Só–W‘—P””ë—íSKÇàÀ¬àÀ»\»^€YYôYH[ô\»8†%å◊–”‘ëK’SëTë[ô–T“—Sà8†%[ôHõÿ⁄»]àÀ»‹[ú»\»H–SëQUHOàì‘‘—Q]]€€ùZ[ú»H”ìHÿ[⁄]BàÀ»ôXX⁄[ô»òYP]]‹ö^ô\ãò]]‹ö^ôJ
Hõ›Y⁄^X›][€êõ€⁄—õ‹ì[ôMçMà€»BàÀ»ﬁX€Tö[X\ûS[ôHŸà–T“—Sà‹à’SëTë⁄⁄\Yÿ[ôY]Kõ‹‹ÿ[[ôBàÀ»[X›[€à[ô]]‹ö^ò][€à[ù\ô[H8†%⁄X⁄\»ôX⁄\Ÿ[HBàÀ»›€ô\îŸ[X›YLù^R[ù[ùLSïSï–““—Q⁄\HH‹\ò]‹â‹»ù[õô[\¬àÀ»ôY[à⁄›⁄[ô»õ‹à–T“—Sà⁄[òŸHéNMŒÇàÀ¬àÀ»–T“—Sà\ÿ€›ô\ôYLåM]X[YöYYLåM›€ô\îŸ[X›YLù^R[ù[ùLàÀ»ô–[›œLåàô–õÿ⁄œML»X\ö‘ôXYOLããàSïSï–““—QàÀ¬àÀ»ïVW“SïSï\»›[\Y€à[ùûH»]]‹ö^ôJ
KôYõ‹ôH[ûHÿ]K€¬àÀ»ù^R[ù[ùL€›[€õH]ô\à]ôHYX[ù]]‹ö^ôJ
Hÿ\»ô]ô\àÿ[Yà]àÀ»ô]ô\àÿ\À[ô\»[ôH\»⁄KÇàÀ¬àÀ»]ôYK[[ôHŸ]ÿ\»HVP’]\ò[çKåççÃBàÀ»ô[[›ôYúõ€H^X›]XõS‹[ëÿ]Kö\‘⁄Y›‘ôXY€õS[ôMçÀ⁄]Hö[ô[ô¬àÀ»]–T“—Sà\»Hÿ[õ€öXÿ[^X›]XõHY[YUòY\à‹X⁄X[\›[ô]àÀ»ŸY\[ô»]\ôHú›\ô\‹ŸY]»ëÀ—^X›][€í[ù[ùXõXÿ][€àôYõ‹ôHBàÀ»òY\à€›[]ô\à‹[àãàçÃH]ô[àYYH]⁄\õ›[àõ‹òöY[ô»]àÀ»]\ò[8†%ÿ€‹Y»^X›]XõS‹[ëÿ]Kö›€»\»Y[ùXÿ[€‹H€ôHö[BàÀ»›ô\àÿ\»ô]ô\à⁄X⁄ŸYàH[à\»ôYK]⁄YH\»ŸàÃLNÇàÀ¬àÀ»’SëTëX]ô\»õ‹àHôX\€€àçKåçÃLM»ô[[›ôY]úõ€HHÿ]I‹»⁄Y›¬àÀ»Ÿ]à‹\ò]‹ã⁄XŸKò€‹ôH[ô›[ô\ô\ôHòY[ô»[ô\Àààå◊–”‘ëH›^\¬àÀ»8†%H‹\ò]‹àò[YYH›\à€À[ô\ôX›]ôH0©ÃLHõ‹òöY»[X\⁄[ô¬àÀ»”‘ëK‘’SëTë’å◊–”‘ëHŸŸ]\ãÇàÀ»çKåéN8†%HëPQH”‘ëH»÷P”P»ÿ[ôY]H€àHõÿ⁄»[ôI‹»ﬁX€H\»]ò[X]YûHH‹[ôH[ô\à]»›€à[ôKÇàò[‹[ôS[ôNNH[ôQ\‹]⁄Nú‹[ôS[ôNN
ÀõZ[ùﬁX€Tö[X\ûS[ôKÀú‹⁄][€ãö\”‹[ãX⁄\⁄[€ãôö[ò[⁄Y€ò[ÿ[îõ‹‹ŸQX\õJH»[ôQ]ò[X][€ê[›ŸYŒMLJÀ]ﬁX€Tö[X\ûS[ôKﬁX€T⁄Y]LåäH	âàﬁX€X‘€XﬁP[›‹ÕŒJ]
HBàYà
]Àú‹⁄][€ãö\”‹[à	âàX⁄\⁄[€ãôö[ò[⁄Y€ò[OHêïVHà	âàÿ[îõ‹‹ŸQX\õH	âÇà‹[ôS[ôNNù\\òÿ\ŸJ
HZ[àŸ]Ÿäïå◊–”‘ëHäJH¬àÀ»çKåéLÕà8†%H‹ôYXõHïVHõ‹‹ÿ[›\ù»]»úôY^ôK€Z[ùX]]‹ö]Hõ€Ÿàõ›»
⁄[ô€KYõY⁄]ôH€õJKàÀ»€»HôKXúõÿYÿ\›ÿ]Hö[ô»Húô\⁄õ€Ÿà[ú›XYŸà\⁄⁄[ô»H⁄Z[à]][›H[YKÇàûH»€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ê]]‹ö]Tõ€ŸîôYô]⁄LÕãúôYô]⁄Yì]ôNLÕäÀõZ[ù
HHÿ]⁄
Œàõ›ÿXõJHﬂBàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»êQHQSïUNàX\ö»\»ÿ[ôY]BàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàY[ù]Kòÿ[ôY]JX⁄\⁄[€ãô[ùûTÿ€‹ôKX⁄\⁄[€ãú\ŸKX⁄\⁄[€ãúŸ]\]X[]JBààÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»QëP÷P”Nà–SëQUH
›ò]YﬁHŸ[ô\ò]YïVH⁄Y€ò[
BàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàòYSYôXﬁX€Kòÿ[ôY]JàY[ù]KõZ[ùàX⁄\⁄[€ãô[ùûTÿ€‹ôKàX⁄\⁄[€ãú\ŸKàX⁄\⁄[€ãúŸ]\]X[]Bà
BàÀ»ÿ[›[]Hõ‹‹ŸY⁄^ôHö\ú›àò[õ‹‹ŸY⁄^ôHH^X›]‹ãòÿ[›[]Pù^T⁄^ôJà»HÀàÿ[]€€HYôôX›]ôPò[[òŸKà›[^‹›\ôT€€H›]\Àù›[^‹›\ôT€€à‹[î‹⁄][€ê€›[ùH›]\Àõ‹[î‹⁄][€ê€›[ùà]X[]HHX⁄\⁄[€ãôö[ò[]X[]Kà
BààÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»êQHQSïUNàX\ö»\»õ‹‹ŸYàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàY[ù]Kúõ‹‹ŸY

BààÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»QëP÷P”Nàì‘‘—Q8°§àë»]ò[X][€ÇàÀ»ì’NàôX€‹ôõ‹‹ÿ[

H[›ôYQïTàë»]ò[X][€à»ô]ô[ùàÀ»ë…‹»ÿ[îõ‹‹ŸJ
H⁄X⁄»úõ€Hõÿ⁄⁄[ô»Hÿ[YHõ‹‹ÿ[àÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàòYSYôXﬁX€Kúõ‹‹ŸY
Y[ù]KõZ[ù
BààÀ»Ÿ]òY[ô»[ŸHY»õ‹àë»[ŸK\‹X⁄YöX»ô\⁄€¬àÀ»çKéKçH8†%\ã]⁄Ÿ[àòY[ô”[ŸH“Sî»›ô\àH€ÿò[]]À[[ŸH€¬àÀ»Y[YH›Xã\\Ÿ\»
“U”“Sà»PSíTSUQ»S””î“’ à»’S¬àÀ»êTîêUUëJHôXX⁄ë»⁄]Z\àõ‹\à][\Y\úÀàô]ö[›\€BàÀ»ë»€õH]ô\àÿ]»H€ÿò[õ›[ŸH[ôô[òX⁄»»QêUSõ‹ÇàÀ»]ô\ûHY[YHòYK›\ùö[ô»[çﬁ[Xõ€X»⁄[õô[»Ÿà[ôH]KÇàò[òY[ô”[ŸUY»HûH¬àò[⁄Ÿ[ì[ŸHHÀú‹⁄][€ãùòY[ô”[ŸBà[ŸT‹X⁄YöX—ÿ]\Àôúõ€UòY[ô”[ŸJ⁄Ÿ[ì[ŸJBàŒà[ŸP€€ôèÀõ[ŸOÀõ]»[ŸT‹X⁄YöX—ÿ]\Àôúõ€Põ›[ŸJ]
HBàHÿ]⁄
Nà^Ÿ\[€äH¬àù[àBààÀ»ÿX⁄H€ôHë»ô\ôX›\àÿ[ôY]K[ôH[ô]öY[òŸHô\ú⁄[€ãÇàÀ»õ›\õ›ò[»[ôôYù\ÿ[»ô]Z[àHÿ[YHX⁄\⁄[€àY[ù]N»\]YàÀ»]öY[òŸH‹ôX]\»Hô]»]ò[X][€à[ô^X›][€à€Z[\»ô]ô[ù\Xÿ]\ÀÇàò[ô‘ÿ€‹ôSõ›Œà[ùHûH»X⁄\⁄[€ãô[ùûTÿ€‹ôKù“[ù

HHÿ]⁄
Œàõ›ÿXõJH»Bàò[ô–ÿ[ôY]Uô\ú⁄[€çççL»H[ôQ^X›][€ê€€‹ô[ò]‹ãòÿ[ôY]Uô\ú⁄[€ëõ‹äY[ù]KõZ[ù
Bàò[ô—]öY[òŸUô\ú⁄[€çççL»H\›ŸäàÀúÿYô]KùY\ãõò[YKàÀúÿYô]KúùYÿ⁄X⁄‘ÿ€‹ôKàÀúÿYô]Kö\ôõÿ⁄‘ôX\€€úÀú€‹ùY

Köõ⁄[ï‘›ö[ô ãäKàYà
Àõ\›\]ZY]U\Ÿàå
HìTURQà[ŸHìì◊”THãàX⁄\⁄[€ãôö[ò[⁄Y€ò[àX⁄\⁄[€ãòõÿ⁄‘ôX\€€ãà
Köõ⁄[ï‘›ö[ô üäBàò[ÿX⁄Yô»Hô‘ôQ]ò[õ›KôŸ]
àY[ù]KõZ[ùô–ÿ[ôY]Uô\ú⁄[€çççLÀ‹[ôS[ôNNàô—]öY[òŸUô\ú⁄[€çççLÀô‘ÿ€‹ôSõ›Àà
Bàò[ô’ÿ\–ÿX⁄YHÿX⁄Yô»OHù[àò[ô—X⁄\⁄[€àHYà
ÿX⁄Yô»OHù[
H¬àûH»õ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€Jëë◊––P“Q‘ëUT—HãõZ[ùI⁄Y[ù]KõZ[ùùZŸJL
_Hô]\ŸYô\ôX›ÿ[èIÿÿX⁄YôÀòÿ[ë^X›]J
_Hÿ€‹ôOIô‘ÿ€‹ôSõ›»äHHÿ]⁄
Œàõ›ÿXõJHﬂBàÿX⁄Yô¬àH[ŸH¬àÀ»çKåéMéH8†%HöY[X[ùX[ôXY»H›ò]YﬁI‹»›€àÿ[ôY]HôYõ‹ôHÿ\][]]‹ö]Hù[úÀÇà€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ìX\õôYYZ\‹⁄[€í[ú]ÕéLKú›[\õ›[ô][€éMéJà[ôHH‹[ôS[ôNNàZ[ùHY[ù]KõZ[ùà»HÀàõ›[ô][€êÿ[ôY]HHX⁄\⁄[€ãàõ›[ô][€î⁄^ôT€€HûH»õ‹‹ŸY⁄^ôHHÿ]⁄
Œàõ›ÿXõJH»ù[Kà
Bàò[úô\⁄Hö[ò[X⁄\⁄[€ëÿ]Kô]ò[X]Jà»HÀàÿ[ôY]HHX⁄\⁄[€ãà€€ôöY»HŸôÀàõ‹‹ŸY⁄^ôT€€Hõ‹‹ŸY⁄^ôKàúòZ[àH^X›]‹ãòúòZ[ãàòY[ô”[ŸUY»HòY[ô”[ŸUYÀà‹X⁄X[\›[ôHH‹[ôS[ôNNàò[õ›]õ€HHïå◊—VP»ãà
BàÀ»€ôH[[]]XõHë»ô\›[\àÿ[ôY]KŸ]öY[òŸHô\ú⁄[€ãàïVBàÀ»X⁄\⁄[€ú»\ôHŸX[Y€Œ»›€ú›ôX[HZ[ù›ô\ú⁄[€à€Z[\»ô]ô[ùàÀ»HŸX€€ô^X›][€à⁄[H]öY[òŸH⁄[ôŸ\»ù\›\»Ÿ^KÇàÀ»çKåçÃÃåH8†%Hò[ã[›]ÿ\\»õõ›€⁄ŸY]ãõ›Hô\ôX›¬àÀ»ÿX⁄[ô»]ô\^YYHôYù\ÿ[õ‹à[õ›\àﬁX€KÇàYà
úô\⁄òõÿ⁄‘ôX\€€àOHëë◊—êSì’U––TÕÃåÃàäHô‘ôQ]ò[õ›Kú]
àY[ù]KõZ[ùô–ÿ[ôY]Uô\ú⁄[€çççLÀ‹[ôS[ôNNàô—]öY[òŸUô\ú⁄[€çççLÀô‘ÿ€‹ôSõ›Àúô\⁄à
Bàúô\⁄àBà\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãº'ÈÎQSQW‘‘SëHë»	⁄Y[ù]Kúﬁ[Xõ€Hÿ[èIŸô—X⁄\⁄[€ãòÿ[ë^X›]J
_H]X[IŸô—X⁄\⁄[€ãú]X[]_H€€ôèIŸô—X⁄\⁄[€ãò€€ôöY[òŸKù“[ù

_H⁄^ôOIŸô—X⁄\⁄[€ãú⁄^ôT€€ôõ]

_HôX\€€èIŸô—X⁄\⁄[€ãòõÿ⁄‘ôX\€€àŒàõõ€ôHüHäBàÀ»çKåççåM8†%^X›]XõH⁄Ÿ[ìX\]öY[òŸHX]\öX[^ô\»Hÿ[õ€öXÿ[àÀ»X\ö»[[YYX][N»õ»ÿÿ[õô\àô\^H‹à[úô[]Yõ›öY\àÿZ]Çàò[⁄Ÿ[ìX\çåMHûH»⁄Ÿ[ìX\]]‹ö]Kô[ú›\ôQ\ÿ€›ô\ûU⁄Ÿ[ìX\
ÀÀú€›\òŸJHHÿ]⁄
Œàõ›ÿXõJH»Àù⁄Ÿ[ìX\Bàò[X\ö‘ôYúô\⁄çåMHûH¬à€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]êÿ[õ€öXÿ[öXŸSX\ö‘ôY⁄\›ûMçLåãúôYúô\⁄úõ€Q^X›]XõU⁄Ÿ[ìX\çåM
àZ[ùHY[ù]KõZ[ùàZ\ì‹î€€H⁄Ÿ[ìX\çåMú€€Yô\‹ÀöYêõ[ö»»⁄Ÿ[ìX\çåMúZ\êYô\‹ÀöYêõ[ö»»Àõ\›öXŸT€€YãöYêõ[ö»»ÀúZ\êYô\‹»HHKà][›SZ[ùH⁄Ÿ[ìX\çåMú][›SZ[ùöYêõ[ö»»ïT—àKà€›\òŸHHÀõ\›öXŸT€›\òŸKöYêõ[ö»»⁄Ÿ[ìX\çåMú€›\òŸTÿÿ[õô\ãöYêõ[ö»»Àú€›\òŸHHKàöXŸU\ŸH⁄Ÿ[ìX\çåMúöXŸU\ŸŒàÀõ\›öXŸKà\]ZY]U\ŸH⁄Ÿ[ìX\çåMõ\]ZY]U\ŸŒàÀõ\›\]ZY]U\Ÿàõ›]T›]\»H⁄Ÿ[ìX\çåMúõ›]T›]\ÀàÀ»çKåçÃÕåà8†%⁄[à\»öXŸHÿ\»ÿúŸ\ùôYõ›õõ›»ãàH›[\àÀ»
ô]ô\àÿúŸ\ùôY
H\»€‹úôX›H€»€»ôX€€YH^X›]XõKÇà]öY[òŸU[Y\›[\\»HYà
⁄Ÿ[ìX\çåMúöXŸU\ŸOHù[
Bà⁄Ÿ[ìX\çåMúöXŸSÿúŸ\ùôY]\ÕŒNà[ŸHÀõ\›öXŸU\]Kà
BàHÿ]⁄
Œàõ›ÿXõJH»€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]êÿ[õ€öXÿ[öXŸSX\ö‘ôY⁄\›ûMçLåãîõ€[›[€îô\›[çåL ù[ï“—Só”PT”PTí◊‘ëQîëT“—V—TS”àãY[ù]HHY[ù]KõZ[ù
HBàYà
X\ö‘ôYúô\⁄çåMúõ€[›Y
H¬àÀ»çKåçé»0©”PTí◊‘ëPQW”RSïQ“U◊”’”ó––UT–S“QSïUKÇàÀ¬àÀ»\»›[\\ŸY»[ôXùZ[]»]ô[ùY\¬àÀ»èZ[ùéèÿ[ôY]Uô\ú⁄[€ëõ‹äZ[ù
Oàãô\€€ö[ô»Hÿ[ôY]BàÀ»ô\ú⁄[€à[ô\[ô[ùHŸà]ô\ûH›\à›YŸH[àHﬁX€Kà‹ŸBàÀ»[›[\€àX⁄Ÿ]›[\[ù[ùççNò][\Y
õ›Ÿ\ùöXŸNåçéMJ KÇàÀ»⁄[òŸH‹X⁄X[\›ÿ]\ÿ[ù[õô[çåçHŸ^\»ôX€‹ô»€ÇàÀ»èZ[ùéèÿ[ôY]Uô\ú⁄[€èéè[ôOàãHô\ú⁄[€à]Yôô\ú»ûH€ôBàÀ»[ÿÿ][€à\»HYôô\ô[ùŸ^K€»\»PTí◊‘ëPQH[ôY€àBàÀ»ôX€‹ôŸà]»›€à]\»õ»T–”’ëTãõ»SïSï[ôõ»“VëKÇàÀ¬àÀ»]\»H\ôX›ÿ]\ŸHŸàH‹\ò]‹â‹»[\‹‹⁄XõHù[õô[àÀ»[ôH8†%X\ö‘ôXYOMHYÿZ[ú›ù^R[ù[ùLÃã[‹ôHX\ö‹»[àBàÀ»[ù[ù»^H\ÿŸ[ôúõ€H8†%[ôH‹ú[àôX€‹ô]X]ô\»\¬àÀ»[à]òX›‹àõ‹à]\à‹⁄][€ãY]ô[ù›[\ÀôXÿ]\ŸH^BàÀ»ô\€€ôHZ\àô\ú⁄[€àõ›Y⁄]\›ÿ[ôY]Uô\ú⁄[€ççç Z[ùàÀ»[ôJH[ôö[ô\»€ôKàH“VëHõ⁄[ö[ô»]\»^X›HH⁄\BàÀ»[ôT€ò\⁄›çç»€›[ù»\»[ù€T⁄^ôY€õKÇàÀ¬àÀ»ÿ[YHYôX›çKåçéNö^Yõ‹àù[íY€ôHöY[›ô\ãà›[\€ÇàÀ»Hÿ[õ€öXÿ[][\Y[ù]H‹à»õ››[\H›YŸH][8†%àÀ»[à[ò]öXù]XõHX\ö»õ€[›[€à\»H€›[ù\ãõ›Hù[õô[õ›ÀÇàò[X\ö–ÿ]\ÿ[Yé»HûH¬à^X›]XõS‹[ëÿ]KòX›]ôQ^X›][€í[ù[ùçLNJàYà
ŸôÀú\\ì[ŸJHîTTàà[ŸHìUëHãY[ù]KõZ[ùà
OÀò][\YàHÿ]⁄
Œàõ›ÿXõJH»ù[BàYà
[X\ö–ÿ]\ÿ[YéÀö\”ù[‹êõ[ö 
JH¬àûH»€€⁄]⁄Y€ò[⁄Y]úôX€‹ô\⁄‘›YŸJ‹[ôS[ôNNìPTí◊‘ëPQHãX\ö–ÿ]\ÿ[Yé HHÿ]⁄
Œàõ›ÿXõJHﬂBàH[ŸH¬àûH»\[[ôRX[€€X›‹ãõXô[[ò ìPTí◊‘ì”S’Q–ëQì‘ëW––UT–S“QSïUWÕé»äHHÿ]⁄
Œàõ›ÿXõJHﬂBàBàH[ŸHûH¬à\[[ôRX[€€X›‹ãõXô[[ò ìQSQW—VP’UPìW”PTí◊‘ëQîëT“‘ëRëP’QÕçåM	€X\ö‘ôYúô\⁄çåMúôX\€€üHäBàHÿ]⁄
Œàõ›ÿXõJHﬂBàÀ»çKéKççéH8†%‹\ò]‹à\[[ôKZX[ö\⁄Xö[]Kàë»ô]ö[›\€BàÀ»ÿ\€â›⁄\ôY[ù»H[ãX\ù[õô[€›[ù\à
€›[ù\à›X⁄»]àÀ»]ô[à⁄[àë»ÿ\»ö\ö[ô Kà€›[ù€õHúô\⁄ë»]ò[X][€ú»\ôKÇàÀ»çKååÕÃéàÿX⁄Yô]\ŸH\»ì’Hô]»ë»]ò[»€›[ù[ô»]\»ë¬àÀ»XYHëÀ⁄[ùZŸHô\‹ùHò[ŸHò[õ›]^‹⁄[€à[ôYôX[€€\]KÇàûH¬àYà
Yô’ÿ\–ÿX⁄Y
H¬àõ‹ô[ú⁄X”ŸŸŸ\ãú\ŸJàõ‹ô[ú⁄X”ŸŸŸ\ãîT—KëëÀY[ù]Kúﬁ[Xõ€àòÿ[èIŸô—X⁄\⁄[€ãòÿ[ë^X›]J
_H]X[IŸô—X⁄\⁄[€ãú]X[]_H€€ôèIŸô—X⁄\⁄[€ãò€€ôöY[òŸKù“[ù

_H⁄^ôOIŸô—X⁄\⁄[€ãú⁄^ôT€€ôõ]

_HôX\€€èIŸô—X⁄\⁄[€ãòõÿ⁄‘ôX\€€àŒàõõ€ôHüHÇà
Bàõ‹ô[ú⁄X”ŸŸŸ\ãôÿ]Jàõ‹ô[ú⁄X”ŸŸŸ\ãîT—KëëÀY[ù]Kúﬁ[Xõ€à[›»Hô—X⁄\⁄[€ãòÿ[ë^X›]J
KàôX\€€àHô—X⁄\⁄[€ãòõÿ⁄‘ôX\€€ÇàÀ»çKåçÃåL»8†%ŸYHHUPSUH⁄]HXõ›ôNàBàÀ»⁄›[òYOYò[ŸHô\ôX›ÿ\úöY\»õ»õÿ⁄‘ôX\€€ãàÀ»€»õ⁄»àÿ\»ôZ[ô»ôX€‹ôY\»Hõÿ⁄»ôX\€€ãÇàŒàô—X⁄\⁄[€ãò\õ›ò[ôX\€€ãöYêõ[ö»»ëë◊”ì◊‘ëPT””óÕÃåL»àBà
BàBàHÿ]⁄
Œàõ›ÿXõJHﬂBààÀ»çKåçŒN8†%ë»\»€€ú›[YYHÿ[ôY]I‹»›ò]YﬁH[ôö\⁄»]öY[òŸKÇàÀ»HŸX€€ôå»]ò[X][€à\ôH\ŸY»ô]\õà–U“–ì–“»‹àHYôô\ô[ùàÀ»⁄^ôHYù\àë◊–S’Ààÿ\úûH]^X›X⁄\⁄[€à»H]]‹ö^ô\ãÇàò[X›X[[ö]X[⁄^ôQõ‹ê]]ççHHô—X⁄\⁄[€ãú⁄^ôT€€àò[]]ô\›[HòYP]]‹ö^ô\ãò]]‹ö^ôJàZ[ùHZ[ùàﬁ[Xõ€HY[ù]Kúﬁ[Xõ€àÿ€‹ôHHô—X⁄\⁄[€ãôYôôX›]ôQ[ùûTÿ€‹ôMÕéÀà€€ôöY[òŸHHô—X⁄\⁄[€ãò€€ôöY[òŸKà]X[]HHô—X⁄\⁄[€ãú]X[]Kà\‘\\ì[ŸHHŸôÀú\\ì[ŸKàô\]Y\›Yõ€⁄»H^X›][€êõ€⁄—õ‹ì[ôMçM
ô—X⁄\⁄[€ãòÿ[õ€öXÿ[[ôMŒÕJKàùYÿ⁄X⁄‘ÿ€‹ôHHÀúÿYô]KúùYÿ⁄X⁄‘ÿ€‹ôKùZŸRYà»]èHHŒàLà\]ZY]HHÀõ\›\]ZY]U\Ÿà\–ò[õôYHò[õôY⁄Ÿ[úÀö\–ò[õôY
Z[ù
KàôTô\€€ôY⁄^ôT€€HX›X[[ö]X[⁄^ôQõ‹ê]]ççKàô—X⁄\⁄[€çŒÕHHô—X⁄\⁄[€ã⁄Ÿ[î›]MŒÕHHÀà
Bàò[‹X⁄X[\›[ù[ùçåMH]]ô\›[ô^X›][€í[ù[ùŒÕBàÀ»YàòYP]]‹ö^ô\àÿ^\»“Q’◊””ìKòX⁄»ù]€â›^X›]KÇàYà
]]ô\›[ö\‘⁄Y›”€õJ
JH¬à€€KõYôXﬁX€Xõ›ùåÀõX\õö[ôÀî⁄Y›”X\õö[ô—[ô⁄[ôKúôX€‹ô⁄Y›–]õ⁄Y
àZ[ùHZ[ùﬁ[Xõ€HY[ù]Kúﬁ[Xõ€öXŸHHÀúôYãàZP€€ôöY[òŸHHô—X⁄\⁄[€ãò€€ôöY[òŸKù“[ù

KŸ]\]X[]HHô—X⁄\⁄[€ãú]X[]KàôY⁄[YHHõ›úòZ[èÀò›\úô[ùôY⁄[YHŒàïSí”ì’”àãà[ŸHHYà
ŸôÀú\\ì[ŸJHîTTàà[ŸHìUëHãàõÿ⁄‘ôX\€€àHïêQW–UU…ÿ]]ô\›[úôX\€€üHãà
BàBàYà
X]]ô\›[ö\—^X›]XõJ
JH¬à\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãìQSQW‘‘SëHUU	⁄Y[ù]Kúﬁ[Xõ€HôX\€€èIÿ]]ô\›[úôX\€€üHäBàô]\õÇàBàYà
‹X⁄X[\›[ù[ùçåMOHù[
H¬àò[Z\‹⁄[ô‘ôX\€€çŒNHêUU—VP’UPìW“SïSï”RT‘“Së◊ÕŒNÇà^X›]XõS‹[ëÿ]Kù\õZ[ò[^ôP][\çLM
]]ô\›[ò][\YZ[ùô—X⁄\⁄[€ãòÿ[õ€öXÿ[[ôMŒÕJBàòYP]]‹ö^ô\ãúô[X\ŸT‹⁄][€äZ[ùZ\‹⁄[ô‘ôX\€€çŒNà^X›][€êõ€⁄—õ‹ì[ôMçM
ô—X⁄\⁄[€ãòÿ[õ€öXÿ[[ôMŒÕJK\‘\\ì[ŸHHŸôÀú\\ì[ŸKà][\YŒNH]]ô\›[ò][\Y
Bà[ôQ^X›][€ê€€‹ô[ò]‹ãúô[X\ŸRYîö[X\ûJZ[ùô—X⁄\⁄[€ãòÿ[õ€öXÿ[[ôMŒÕKàZ\‹⁄[ô‘ôX\€€çŒNÿ[ôY]Uô\ú⁄[€àHô—X⁄\⁄[€ãòÿ[ôY]Uô\ú⁄[€çŒÕJBàûH¬à€€⁄]⁄Y€ò[⁄Y]úôX€‹ô\⁄‘›YŸJô—X⁄\⁄[€ãòÿ[õ€öXÿ[[ôMŒÕKêUU‘ëRëP’ã]]ô\›[ò][\Y
Bà\[[ôRX[€€X›‹ãõXô[[ò Z\‹⁄[ô‘ôX\€€çŒN
BàHÿ]⁄
Œàõ›ÿXõJHﬂBàô]\õÇàBàÀ»Hù[ù[YH[\»[à^X⁄]ÿYô]Hÿ[òŸ[][€ãõ›H›ò]YﬁHô]‹ö]KÇàYà
ÿî›]Kö\“[Y
XŸôÀú\\ì[ŸH	âàÿî›]Kö\‘]\ŸY
JH¬àò[[ôX\€€çŒNHYà
ÿî›]Kö\“[Y
HîïSïSQW“SQÕŒNà[ŸHîïSïSQW‘UT—QÕŒNÇà^X›]XõS‹[ëÿ]Kù\õZ[ò[^ôP][\çLM
]]ô\›[ò][\YZ[ù‹X⁄X[\›[ù[ùçåMòÿ[õ€öXÿ[[ôJBàòYP]]‹ö^ô\ãúô[X\ŸT‹⁄][€äZ[ù[ôX\€€çŒNà^X›][€êõ€⁄—õ‹ì[ôMçM
‹X⁄X[\›[ù[ùçåMòÿ[õ€öXÿ[[ôJK\‘\\ì[ŸHHŸôÀú\\ì[ŸKà][\YŒNH]]ô\›[ò][\Y
Bà[ôQ^X›][€ê€€‹ô[ò]‹ãúô[X\ŸRYîö[X\ûJZ[ù‹X⁄X[\›[ù[ùçåMòÿ[õ€öXÿ[[ôKà[ôX\€€çŒNÿ[ôY]Uô\ú⁄[€àH‹X⁄X[\›[ù[ùçåMòÿ[ôY]Uô\ú⁄[€äBà€€⁄]⁄Y€ò[⁄Y]úôX€‹ô\⁄‘›YŸJ‹X⁄X[\›[ù[ùçåMòÿ[õ€öXÿ[[ôKêUU‘ëRëP’ã]]ô\›[ò][\Y
Bà\[[ôRX[€€X›‹ãõXô[[ò ëë◊–S’◊—VP“U––Sê—SÕÃååW…[ôX\€€çŒNäBàô]\õÇàBàò[X›X[[ö]X[⁄^ôHH‹X⁄X[\›[ù[ùçåMúô\€€ôY⁄^ôBàY[ù]Kò\õ›ôY
X›X[[ö]X[⁄^ôKô—X⁄\⁄[€ãú]X[]Kô—X⁄\⁄[€ãò€€ôöY[òŸJBàòYSYôXﬁX€KúôX€‹ôõ‹‹ÿ[
Y[ù]KõZ[ù
BàòYSYôXﬁX€Kôô–\õ›ôY
Y[ù]KõZ[ùô—X⁄\⁄[€ãú]X[]Kô—X⁄\⁄[€ãò€€ôöY[òŸKô—X⁄\⁄[€ãò\õ›ò[€\‹Àõò[YJBàòYSYôXﬁX€KúôX€‹ô\õ›ò[
Y[ù]KõZ[ù
BàòYSYôXﬁX€Kú⁄^ôY
Y[ù]KõZ[ùX›X[[ö]X[⁄^ôKõYY][HäBàö[ò[X⁄\⁄[€ëÿ]KõŸ–\õ›ôYòYJô—X⁄\⁄[€äH»YŸ ]Z[ù
HBàûH¬àõ‹ô[ú⁄X”ŸŸŸ\ãô^X àX›[€àHYà
ŸôÀú\\ì[ŸJHîTTó–ïVHà[ŸHìUëW–ïVHãàﬁ[Xõ€HY[ù]Kúﬁ[Xõ€àöY[»Hú⁄^ôOIX›X[[ö]X[⁄^ôH[ôOI‹‹X⁄X[\›[ù[ùçåMòÿ[õ€öXÿ[[ô_H][\Iÿ]]ô\›[ò][\YHãà
BàHÿ]⁄
Œàõ›ÿXõJHﬂBà^X›]‹ãõX^XôPX›⁄]X⁄\⁄[€äà»HÀX⁄\⁄[€àHX⁄\⁄[€ãÿ[]€€HYôôX›]ôPò[[òŸKÿ[]Hÿ[]à\›€\»H\››XÿŸ\‹Ÿù[€\À‹[î‹⁄][€ê€›[ùH›]\Àõ‹[î‹⁄][€ê€›[ùà›[^‹›\ôT€€H›]\Àù›[^‹›\ôT€€[ŸP€€ôöY»Hù[àô–\õ›ôY⁄^ôHHX›X[[ö]X[⁄^ôKàÿ[]›[òY\»HûH»õ›Ÿ\ùöXŸKùÿ[]X[òYŸ\èÀú›]OÀùò[YOÀù›[òY\»ŒàHÿ]⁄
Œà^Ÿ\[€äH»KàòYRY[ù]HHY[ù]Kô–\õ›ò[€\‹»Hô—X⁄\⁄[€ãò\õ›ò[€\‹Ààö[ò[]TôX⁄X⁄ŸYHùYK][\YH]]ô\›[ò][\Yà
BàH[ŸHYà
Àú‹⁄][€ãö\”‹[à
Àú‹⁄][€ãú]U⁄Ÿ[ààå	âàÀú‹⁄][€ãú[ô[ô’ô\öYûJJH¬àÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»çKéKåéLíVà‘íUP–S8†%^]X[òYŸ[Y[ùö\ô\»õ‹àSñH‹⁄][€ÇàÀ»]\»⁄Ÿ[ú»
]U⁄Ÿ[àà
KôYÿ\ô\‹»Ÿà[ô[ô’ô\öYûH›]KÇàÀ¬àÀ»ëQì‘ëH\»ö^à\”‹[àH]U⁄Ÿ[àà	âà\[ô[ô’ô\öYûKÇàÀ»YàHô\öYûH€‹õ›][ôH›[Y
î»YÀ[ô^[ô»Y K[ô[ô’ô\öYûBàÀ»›^YYùYH[ôYö[ö][H8†%H‹⁄][€àÿ\»\õX[ô[ùH[ùö\⁄XõH¬àÀ»S^]⁄X⁄‹»
”ùY»]X›[€ãôX\›\ûH^]À]ô\û][ô KÇàÀ»Hõ›õ›Y⁄ù]€›[ëUëTàŸ[à\»ÿ\»Hõ€›ÿ]\ŸHŸÇàÀ»]ôHŸ[»ô]ô\à^X›][ôÀÇàÀ¬àÀ»õ›ŒàŸH[ù\à^]X[òYŸ[Y[ùYà⁄Ÿ[ú»^\›][àŸH[à]àÀ»XX⁄^Y\â‹»⁄X⁄—^]

H[ôHùY»ÿYô]Hô]ù[à\»õ‹õX[ÇàÀ¬àÀ»–QëUNàYà[ô[ô’ô\öYûH\»’SùYHù]Lå»€
ô\öYûBàÀ»€‹õ›][ôH\»›[ù[õö[ô KŸH⁄⁄\^X›][ô»HX›X[Ÿ[¬àÀ»]õ⁄YòX⁄[ô»⁄]Hô\öYûKàYù\àLå»ŸHõ‹òŸKX€X\ÇàÀ»[ô[ô’ô\öYûH€»H‹⁄][€àôX€€Y\»ù[HX[òYŸYÇàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàYà
Àú‹⁄][€ãú[ô[ô’ô\öYûJH¬àò[[ô[ô–YŸS\»Hﬁ\›[Kò›\úô[ù[YSZ[\ 
HHÀú‹⁄][€ãô[ùûU[YBàYà
[ô[ô–YŸS\»LåÃ
H¬àÀ»ô\öYûH€‹õ›][ôH›[\»[YH8†%⁄⁄\\»X⁄»ù]Ÿ¬à\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHãà∏£Ï»‘SëSë◊’ëTíQñWH	›Àúﬁ[Xõ€H	‹[ô[ô–YŸS\»»L\»€8†%ô\öYûH⁄[ô›»X›]ôK⁄⁄\^]X⁄»äBàô]\õÇàBàÀ»Lå»[\ŸY8†%ô\öYûH⁄[ô›»\»›ô\ãÇàÀ»çKéKçÃMQíVàYà\»\»H‹⁄][€àô\›‹ôYúõ€H\ú⁄\›[òŸH
[ùûU[YBàÀ»\»úõ€HHëUíS’T»Ÿ\‹⁄[€äKH[ô[ô’ô\öYûHÿ]⁄Ÿ»]\›»[à€ãX⁄Z[ÇàÀ»î»⁄X⁄»ôYõ‹ôHŸH\‹›[YHH‹⁄][€à\»ôX[àõ[ôHõ‹òŸKX€X\ö[ô»\ôBàÀ»€›[\õà[à[ãX€€ôö\õYY⁄‹›
ù^HX^H]ôHòZ[YôYõ‹ôHH⁄[
H[ù¬àÀ»Hù[Hõ‹[àà‹⁄][€à]^]Ÿ⁄X»öY\»»Ÿ[ÇàÀ¬àÀ»ÿ]Nà€õHõ‹òŸKX€X\àYàHÿ]⁄Ÿ»\»[ôXYHö\ôY]X\›€òŸH\¬àÀ»Ÿ\‹⁄[€à
\›[ô[ô’ô\öYûUÿ]⁄Ÿ–]àõ››\ù[YS\ KàYàHÿ]⁄Ÿ»\€â›àÀ»ù[àY]⁄⁄\\»X⁄»8†%]⁄[ö\ôH⁄][àå»[ôô\€€ôH€‹úôX›KÇàò[ÿ]⁄Ÿ—ö\ôY\‘Ÿ\‹⁄[€àH\›[ô[ô’ô\öYûUÿ]⁄Ÿ–]àõ››\ù[YS\¬àYà
]ÿ]⁄Ÿ—ö\ôY\‘Ÿ\‹⁄[€äH¬à\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHãà∏£Ï»‘SëSë◊’ëTíQñW‘ëT’‘ëQH	›Àúﬁ[Xõ€H	‹[ô[ô–YŸS\»»L\»8†%]ÿZ][ô»ÿ]⁄Ÿ»î»⁄X⁄»
õ›Y]ö\ôY\»Ÿ\‹⁄[€äHäBàô]\õÇàBàÀ»ÿ]⁄Ÿ»[ôXYHò[à[ôYâ›ô\€€ôH\»‹⁄][€à8†%YX[ú»Z]\éÇàÀ»Kàî»òZ[Y\›X⁄»
ÿ]⁄Ÿ»Yù]õ‹àô]ûJK‘ÇàÀ»ãàH‹⁄][€àÿ\»ô\öYöYY\»ôX[ù][ô[ô’ô\öYûHÿ\€â›€X\ôY
ùY KÇàÀ»[àÿ\ŸHNàX]ôH]ÿ]⁄Ÿ»ô]öY\Àà[àÿ\ŸHéàÿYôH»õ‹òŸKX€X\àõ›ÀÇàÀ»\ÿ‹ö[Z[ò]NàYàÿ]⁄Ÿ»ò[ààL»Y€»⁄]›]€X\ö[ô»\À\‹›[YHÿ\ŸHãÇàò[ÿ]⁄Ÿ–YŸHHﬁ\›[Kò›\úô[ù[YSZ[\ 
HH\›[ô[ô’ô\öYûUÿ]⁄Ÿ–]àYà
ÿ]⁄Ÿ–YŸHLÃ
H¬àÀ»ÿ]⁄Ÿ»ù\›ö\ôYù]î»X^H]ôHòZ[Y8†%⁄]ôH][õ›\àﬁX€Bà\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHãà∏£Ï»‘SëSë◊’ëTíQñW’–RU’—H	›Àúﬁ[Xõ€Hÿ]⁄Ÿ»ò[à	›ÿ]⁄Ÿ–YŸKÃL\»Y€»8†%ÿZ][ô»õ‹àô]ûHäBàô]\õÇàBà\úõ‹ìŸŸŸ\ãùÿ\õäêõ›Ÿ\ùöXŸHãà∏¶®;Ó#»‘SëSë◊’ëTíQñW‘’P“◊H	›Àúﬁ[Xõ€H	‹[ô[ô–YŸS\»»L\»8†%ÿ]⁄Ÿ»ò[à	›ÿ]⁄Ÿ–YŸKÃL\»Y€»[ôYù[ô[ô’ô\öYûO]ùYKàà
¬àëõ‹òŸKX€X\ö[ô»
ÿ]⁄Ÿ»î»]\›]ôH€€ôö\õYYôX[⁄Ÿ[ú KàäBàﬁ[ò⁄õ€ö^ôY
 H¬àÀú‹⁄][€àHÀú‹⁄][€ãò€‹J[ô[ô’ô\öYûHHò[ŸJBàBàûH»€€KõYôXﬁX€Xõ›ô[ô⁄[ôKî‹⁄][€î\ú⁄\›[òŸKúÿ]ôT‹⁄][€ä HHÿ]⁄
Œà^Ÿ\[€äHﬂBàBàÀ»‹⁄][€àX[òYŸ[Y[ù
^] HHS–VT»[€ö]‹à‹[à‹⁄][€ú¬àÀ»]ô[à⁄[à]\ŸYŸHôYY»X[òYŸHö\⁄»€à^\›[ô»‹⁄][€ú¬ÇàÀ»çKåãåLéàXùY»ŸŸ⁄[ô»õ‹à^]⁄X⁄»õ›¬à\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHãº'Â!—VU“P“◊H	›Àúﬁ[Xõ€H\”‹[è]ùYH[ù\ö[ô»^]X[òYŸ[Y[ùäBÇàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»çKéKåçç8†%ïQ»–QëUHëU
S–VTÀS”äBàÀ»çKéKåÃà8†%PQQëQQïQ»UP’S”àíVàÀ¬àÀ»HHRH^Y\ú»\ôH\Ÿ[\‹»YàHöXŸHôYYô]\õú»
⁄Ÿ[ÇàÀ»ùYŸŸY
H[ôH\ã]òY\à^]X⁄X⁄»€ŸHX\⁄‹»]ûBàÀ»ò[[ô»òX⁄»»H[ùûHöXŸKà⁄]õ›⁄[[ùHÿ[›[]YàÀ»\»	Kõ»”»ïQ◊—UP’Q]ô\àö\ô\»8†%H‹⁄][€à⁄]»]àÀ»LL	H€àHRH⁄[HH]ò[X]‹à[ö‹»ú›[õ]€ãÇàÀ¬àÀ»çKéKåÃàõ€›ÿ]\ŸNàHö[‹àÿYô]Hô]ô[YY€àô\›öXŸXàÀ»
⁄X⁄ò[»òX⁄»»\›öXŸJKàYà\›öXŸHÿ\»H›[H[ùûBàÀ»öXŸKô\›öXŸH[ùûTöXŸH
àåXÿ\»êS—H8°§àÿYô]Hô]àÀ»ô]ô\àö\ôY8°§à‹⁄][€ú»ÿ]]LL	H[ôYö[ö][H
ù[\MõKàÀ»ïR÷L€H[à\Ÿ\ã\ô\‹ùYÿ‹ôY[ú⁄›
KÇàÀ¬àÀ»ëU»”P÷NÇàÀ»HöYŸŸ\à€àò]‘öXŸHHSëYŸHèHÃ»
ÿ\»å H8†%HXYàÀ»öXŸHôYYõ‹àÃ
»ŸX€€ô»T»HùYŒ»»õ›ÿZ]õ‹à\›öXŸKÇàÀ»HS”»öYŸŸ\à€àô\›öXŸHçIHŸà[ùûH
^\›[ô»]
KÇàÀ»H[àTTà[ŸKÿ\HôX€‹ôY‹‹»]LçIH€»X\õö[ô»\¬àÀ»õ›⁄\€€ôYûHLL	H›]Y\ú»
\»\»H⁄[Kõ›ôX[[€ô^JKÇàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàûH¬àò[‹»HÀú‹⁄][€Çàò[[ùûPYŸS\»Hﬁ\›[Kò›\úô[ù[YSZ[\ 
HH
‹Àô[ùûU[YKùZŸRYà»]àHŒàﬁ\›[Kò›\úô[ù[YSZ[\ 
JBàò[ò]‘öXŸHHÀõ\›öXŸBàò[\›öXŸHHÀö\›‹ûKõ\›‹ìù[

OÀúöXŸU\ŸŒàåàò[ô\›öXŸHHYà
ò]‘öXŸHàå
Hò]‘öXŸH[ŸH\›öXŸBÇàÀ»çKéKåÃéà”»[ô\[ô[ùùY»öYŸŸ\ú¬àÀ»
JHXYöXŸHôYYàò]‘öXŸHOHõ‹àÃ
»ŸX€€ô»8°§àùY¬àÀ»
äH‹ò\⁄YöXŸNàô\›öXŸHçIHŸà[ùûH8°§àùY¬àò[XYôYYùY»H[ùûPYŸS\»èHÃÃ	âÇà‹Àô[ùûTöXŸHàå	âÇàò]‘öXŸHHåàò[‹ò\⁄YùY»H[ùûPYŸS\»èHÃÃ	âÇà‹Àô[ùûTöXŸHàå	âÇàô\›öXŸH[àåKãä‹Àô[ùûTöXŸH
àåJBàò[ùY—]X›YHXYôYYùY»‹ò\⁄YùY¬ÇàYà
ùY—]X›Y
H¬àÀ»çKéKåÃéàTTãSS—H‘‘»–T8†%]õ⁄Y⁄\€€ö[ô»X\õö[ô»⁄]LL	H›]Y\úÀÇàÀ»[à\\à[ŸKõ‹òŸHHôX€‹ôY^]öXŸH»[ùûH0Â»çÕH
HLçIH‹‹ BàÀ»€»Hõ›X\õú»úõ€HHôX[\›X»€‹ú›Xÿ\ŸHùY»ò]\à[àÿ]\›õ‹X»õ⁄\ŸKÇàò[\‘\\àHûH»€€ôöY‘›‹ôKõÿY
\Xÿ][€ê€€ù^
Kú\\ì[ŸHHÿ]⁄
Œà^Ÿ\[€äH»ùYHBàò[YôôX›]ôQ^]öXŸHHYà
\‘\\äH¬à‹Àô[ùûTöXŸH
àçÕHÀ»LçIH\\àùY»ÿ\àH[ŸH¬àô\›öXŸKò€Ÿ\òŸP]X\›
‹Àô[ùûTöXŸH
àåJHÀ»]ôNà[ûHõ€‹à»]õ⁄Y]ãXûK^ô\õ¬àBàò[öYŸŸ\í⁄[ôHYà
XYôYYùY HëPQ—ëQQà[ŸHê‘êT“Çà\úõ‹ìŸŸŸ\ãùÿ\õäàêõ›Ÿ\ùöXŸHãàº'Ê™ïQ»–QëUHëU
	öYŸŸ\í⁄[ô
Nà	›Àúﬁ[Xõ€HZ[ùI›ÀõZ[ùùZŸJ
_Hà
¬àô[ùûOI‹‹Àô[ùûTöXŸ_H\›öXŸOIò]‘öXŸH\›öXŸOI\›öXŸHYŸOIŸ[ùûPYŸS\»»L\»à
¬àâ⁄Yà
\‘\\äHîTTàÿ\LçIHà[ŸHìUëHô\›öXŸOIô\›öXŸHüH8†%ì‘ê—H—SÇà
BàYŸ º'Ê™ïQ»–QëUH
	öYŸŸ\í⁄[ô
Nà	›Àúﬁ[Xõ€H	⁄Yà
\‘\\äHä\\àLçIHÿ\
Hà[ŸHúöXŸx¢büH8†%õ‹ò⁄[ô»^]ãÀõZ[ù
BàÀ»\⁄Hÿ\YöXŸH[ù»»€»›€ú›ôX[H€‹ŸK\ôX€‹ô\ú»\ŸH]àYà
\‘\\äH¬àûH¬à⁄Ÿ[ëòX›Àò€‹úôX›öXŸJÀYôôX›]ôQ^]öXŸKîïQ◊‘–QëUW––TQ—VUäHÀ»çKéKçÕ»çKåéMLà[à^]ÿ\€‹úôX›»Hò[YKõ›H[YBàHÿ]⁄
Œà^Ÿ\[€äHﬂBàBàûH¬à^X›]‹ãúô\]Y\›Ÿ[
à»HÀàôX\€€àHîïQ◊‘–QëUW”ëUãàÿ[]Hÿ[]àÿ[]€€HYôôX›]ôPò[[òŸKà
BàHÿ]⁄
Nà^Ÿ\[€äH¬à\úõ‹ìŸŸŸ\ãô\úõ‹äêõ›Ÿ\ùöXŸHãîïQ◊‘–QëUW”ëUŸ[\úõ‹éà	ŸKõY\‹ÿYŸ_HãJBàBàÀ»[€»⁄\H^Y\ã\›‹ôH‹⁄][€àòX⁄Ÿ\ú»[[YYX][H€»BàÀ»RH›‹»\‹^Z[ô»HùYŸŸY‹⁄][€à€àô^ôYúô\⁄ÇàûH»€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKò€‹ŸT‹⁄][€äÀõZ[ùYôôX›]ôQ^]öXŸKà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKë^]⁄Y€ò[îïQ◊—UP’Q
HHÿ]⁄
Œà^Ÿ\[€äHﬂBàûH»€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKò€‹ŸT‹⁄][€äÀõZ[ùYôôX›]ôQ^]öXŸKà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKë^]⁄Y€ò[îïQ◊—UP’Q
HHÿ]⁄
Œà^Ÿ\[€äHﬂBàô]\õÇàBàHÿ]⁄
Nà^Ÿ\[€äH¬à\úõ‹ìŸŸŸ\ãô\úõ‹äêõ›Ÿ\ùöXŸHãîùY‘ÿYô]Sô]⁄X⁄»òZ[Yà	ŸKõY\‹ÿYŸ_HãJBàBÇàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»çKéKçH8†%ëSS’ëQçKéKçéHSíUëTî–S“Të—ì”‘ó‘”ÇàÀ¬àÀ»HôKY\‹]⁄Lå	Hõ‹òŸKX€‹ŸHÿ\»ö\ö[ô»X\õY\à
[ô›öX›\äBàÀ»[àXX⁄›Xã]òY\â‹»›€àTë—ì”‘à⁄X⁄À⁄X⁄ùZ[LNMH\òBàÀ»[ù[ù[€ò[Hò[àQïTà\ùX[\Ÿ[»õŸö][ÿ⁄»»òZ[[ô»Ÿ⁄X¬àÀ»€»⁄X⁄‹»€›[ôX€›ô\ãàô[[›ö[ô»H[ö]ô\úÿ[õÿ⁄»ô\›‹ô\»BàÀ»›Xã]òY\ã[›€ôY^]\ö[‹ö]H⁄Z[ãàHïQ◊‘–QëUW”ëUXõ›ôBàÀ»›[ÿ]⁄\»8¢iNNKçIHÿ]\›õ‹X»ùY‹À[ôXX⁄›Xã]òY\â‹¬àÀ»Të—ì”‘ó‘’‘‘’
õ›»òX⁄»]Lå[à⁄]€⁄[àöXHçKéKçJBàÀ»ÿ]⁄\»H‹ú[ôY\‹⁄][€àÿ\Ÿ\»\»õÿ⁄»ÿ\»YX[ù¬àÀ»òX⁄‹›‹8†%⁄]›]⁄[[ô»⁄[õô\ú»]⁄X⁄ÀÇàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dÇàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»VQTàêSî“US”à“P“»H\‹òYH‹⁄][€ú»€àHÿ^HTàÀ»⁄X⁄»Yà‹⁄][€à⁄›[ò[ú⁄][€à»HY⁄\à^Y\ÇàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàûH¬àò[›\úô[ùöXŸHHô\€€ôS]ôTöXŸJ Bààò[ò[ú⁄][€àH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì^Y\ïò[ú⁄][€ìX[òYŸ\ãò⁄X⁄’ò[ú⁄][€äàZ[ùHÀõZ[ùà›\úô[ùXÿ\HÀõ\›Xÿ\à›\úô[ùöXŸHH›\úô[ùöXŸKà
BààÀ»çKåé»8†%H^Y\ã]\ÿ\»H€ôHZYZ€[ôHô]‹ö]H⁄]›]Hù[õô\àY[ù]H›X\ô]ô\ûH⁄Xõ[ô¬àÀ»
[ôHõ€[›[€ã€[ôÀ[Ÿ⁄X»›⁄]⁄[ŸH›⁄]⁄
H\Y\ŒàHS””î“’[ùûH[›ôY[ù»HUPSUH^Y\à‹›àÀ»]»ù[õô\à^]ÀàH[ùûH›€ô\à]Ÿ[à\»ô]ô\àô]‹ö][à
[ùûP€⁄‹ù]öXù][€çÃLKô[ùûS›€ô\ì[ôN KÇàYà
ò[ú⁄][€ãú⁄›[ò[ú⁄][€à	âàù[õô\ë^]õŸö[MÃçÕÀúôYù\Ÿ\”[ôP⁄[ôŸJÀú‹⁄][€ãùòY[ô”[ŸKò[ú⁄][€ãù”^Y\ãõò[YJJH¬àûH»\[[ôRX[€€X›‹ãõXô[[ò ìVQTó’êSî“US”ó‘ïSìëTó“QSïUW“—TŒ»äHHÿ]⁄
Œàõ›ÿXõJHﬂBàH[ŸHYà
ò[ú⁄][€ãú⁄›[ò[ú⁄][€äH¬àÀú‹⁄][€ãõ[ŸR\›‹ûHHYà
Àú‹⁄][€ãõ[ŸR\›‹ûKö\—[\J
JHâ›Àú‹⁄][€ãùòY[ô”[Ÿ_Oâ›ò[ú⁄][€ãù”^Y\ãõò[Y_HÇà[ŸHâ›Àú‹⁄][€ãõ[ŸR\›‹û_Oâ›ò[ú⁄][€ãù”^Y\ãõò[Y_HÇàÀ»\]H‹⁄][€â‹»òY[ô»[ŸH»ô]»^Y\ÇàÀú‹⁄][€ãùòY[ô”[ŸHHò[ú⁄][€ãù”^Y\ãõò[YHÀ»çKéKååMŒà\ŸH[ù[Kõò[YHõ›\‹^Sò[YH8†%ô]ô[ù»ìQP“T–ìQW–“T‹]àÀú‹⁄][€ãùòY[ô”[ŸQ[[⁄öHHò[ú⁄][€ãù”^Y\ãô[[⁄öBààÀ»\]H\ôŸ]»õ‹àô]»^Y\Çàò[
ô]’ô]‘”
HH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì^Y\ïò[ú⁄][€ìX[òYŸ\ãôŸ]Yù\›Y\ôŸ] àÀõZ[ùò[ú⁄][€ãõô]’ZŸTõŸö]ò[ú⁄][€ãõô]‘›‹‹‹¬à
BààÀ»\]H‹⁄][€àõY‹»ò\ŸY€àô]»^Y\Çà⁄[à
ò[ú⁄][€ãù”^Y\äH¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì^Y\ïò[ú⁄][€ìX[òYŸ\ãïòY[ô”^Y\ãêìQW–“TOà¬àÀú‹⁄][€ãö\–õYP⁄\‹⁄][€àHùYBàÀú‹⁄][€ãö\‘⁄]€⁄[î‹⁄][€àHò[ŸBàÀú‹⁄][€ãòõYP⁄\ZŸTõŸö]Hô]’àÀú‹⁄][€ãòõYP⁄\›‹‹‹»Hô]‘”àBà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì^Y\ïò[ú⁄][€ìX[òYŸ\ãïòY[ô”^Y\ãïå◊‘UPSUHOà¬àÀú‹⁄][€ãö\‘⁄]€⁄[î‹⁄][€àHò[ŸBàBà[ŸHOàﬂBàBààYŸ º'Ê†VQTàTà	›Àúﬁ[Xõ€Hà
¬àâ›ò[ú⁄][€ãôúõ€S^Y\ãô[[⁄ö_H8°§à	›ò[ú⁄][€ãù”^Y\ãô[[⁄ö_Hà
¬àõXÿ\		 Àõ\›Xÿ\ÃL
Kù“[ù

_R»ãÀõZ[ù
BààÀ»çKéKååàëSS’ëQò[ŸHõZYX\õö[ô»⁄[à€à^Y\àò[ú⁄][€úÀÇàÀ»^Y\ã]\\»ì’HòYH^]8†%ôX€‹ô[ô»\’⁄[è]ùYH\ôH[ôõ]YX]\ö]BàÀ»⁄[àò]H]ô[à⁄[àH‹⁄][€à]\à€‹ŸY]H‹‹ÀÇàÀ»õZYX\õö[ô»⁄[ã€‹‹»\»ôX€‹ôY]X›X[^][à^X›]‹ãÇàBàHÿ]⁄
ò[ú—^à^Ÿ\[€äH¬à\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHãì^Y\àò[ú⁄][€à⁄X⁄»òZ[Yà	›ò[ú—^õY\‹ÿYŸ_HäBàBààÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»ëPT’TñHS—HVU“P“»H]ZX⁄»ÿÿ[»⁄]Y⁄^]¬àÀ»⁄X⁄»íTî’ôYõ‹ôH›\à^]Ÿ⁄X»⁄[òŸHôX\›\ûH\»›öX›ù[\¬àÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»çKéKåMLH8†%HõYÀXò\ŸYÿ]H
\’ôX\›\ûT‹⁄][€ò¬àÀ»òY[ô”[ŸOOHïëPT’TñHò
Hÿ\»Z\‹⁄[ô»‹⁄][€ú»⁄\ôHHõY¬àÀ»ÿ\»ô]ô\àŸ]]ù^KX€€ôö\õH‘àÿ\»€X\ôYûHH]\à^Y\ÇàÀ»ò[ú⁄][€ãàô\›[àôX\›\ûI‹»X›]ôT‹⁄][€ú»›[›€ôYBàÀ»Z[ùù]õÿŸ\‹’⁄Ÿ[êﬁX€Hô]ô\àÿ[Y⁄X⁄—^]8†%–RTïBàÀ»ÿúŸ\ùôY]
ÕLãç…Hõ‹àå
»Z[àYÿZ[ú›H
Õ	H]àÀ»⁄X⁄—^]€›[]ôHö\ôY[[YYX][Kà€›\òŸHŸàù]\¬àÀ»ÿ\⁄Ÿ[ô\ò][€êRKòX›]ôT‹⁄][€úŒ»HõY»\»õ›»€õHBàÀ»›\[Y[ù\ûH[ùÇàò[ôX\›\ûS›€ú»H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêÿ\⁄Ÿ[ô\ò][€êRKôŸ]X›]ôT‹⁄][€äÀõZ[ù\‘\\àHÀú‹⁄][€ãö\‘\\î‹⁄][€äHOHù[àYà
Àú‹⁄][€ãö\’ôX\›\ûT‹⁄][€àÀú‹⁄][€ãùòY[ô”[ŸHOHïëPT’TñHàôX\›\ûS›€ú H¬àÀ»çKåãåLéàXùY»H[ù\ö[ô»ôX\›\ûH^]⁄X⁄¬à\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHãº'‰¨’ëPT’TñHSïTóH	›Àúﬁ[Xõ€H\’ôX\›\ûOI›Àú‹⁄][€ãö\’ôX\›\ûT‹⁄][€üH[ŸOI›Àú‹⁄][€ãùòY[ô”[Ÿ_HäBààò[›\úô[ùöXŸHHô\€€ôS]ôTöXŸJ BààÀ»çKåãåLéàXùY»H⁄›»öXŸHôZ[ô»\ŸYà\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHãº'‰¨’ëPT’TñHíP—WH	›Àúﬁ[Xõ€Hà
¬àõ\›öXŸOI›Àõ\›öXŸ_H\›‹ûS\›I›Àö\›‹ûKõ\›‹ìù[

OÀúöXŸU\ŸHà
¬àô[ùûTöXŸOI›Àú‹⁄][€ãô[ùûTöXŸ_HT“SëœI›\úô[ùöXŸHäBààÀ»çKåéàXùY»Hô\öYûH⁄X⁄—^]\»ôZ[ô»ÿ[Yàò\àôX\›\ûT‹»H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêÿ\⁄Ÿ[ô\ò][€êRKôŸ]X›]ôT‹⁄][€äÀõZ[ù\‘\\àHÀú‹⁄][€ãö\‘\\î‹⁄][€äBàYà
ôX\›\ûT‹»OHù[	âàÀú‹⁄][€ãö\”‹[äH¬àÀ»çKçHëP”’ëTñNàÿ\⁄Ÿ[ô\ò][€êRI‹»[ã[Y[[‹ûHX\\»[\HYù\àô\›\ùÇàÀ»ôK\ôY⁄\›\àH‹⁄][€àúõ€H\ú⁄\›YÀú‹⁄][€à]H€»⁄X⁄—^]€‹ö‹ÀÇàò[›€ô\ì[ôHHYà
Àú‹⁄][€ãùòY[ô”[ŸKô\]X[ ê–T“—SàãùYJJHê–T“—Sàà[ŸHïëPT’TñHÇàò[ôX€›ô\ôYH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêÿ\⁄Ÿ[ô\ò][€êRKúôX€›ô\ôY‹⁄][€äàÀõZ[ùÀúﬁ[Xõ€Àú‹⁄][€ã›€ô\ì[ôK›\úô[ùöXŸKåMå
Bà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêÿ\⁄Ÿ[ô\ò][€êRKúô\›‹ôT‹⁄][€äôX€›ô\ôYÀú‹⁄][€ãö\‘\\î‹⁄][€äBàôX\›\ûT‹»HôX€›ô\ôYà\úõ‹ìŸŸŸ\ãùÿ\õäêõ›Ÿ\ùöXŸHãîô\›‹ôY	›€ô\ì[ôHòX⁄Ÿ\àõ‹à	›Àúﬁ[Xõ€H]	‹ôX€›ô\ôYô[ùûTöXŸ_HäBàÀ»çKéKçM^åŒHH8†%‹\ò]‹à‹X»][HNàôK\ôY⁄\›\ôYàÀ»ôX\›\ûH‹⁄][€ú»UT’ì’öYŸŸ\à[à[[YYX]HŸ[àÀ»[ù[⁄Z[àò\⁄\»\»ÿYYSëH]ôHõŸö]XõH][›H\¬àÀ»õ›ô[ãàÿ⁄»\Y\»€õH»ôX€›ô\öY\»⁄]õ¬àÀ»‹öY⁄[ò[Xù^H””ò\⁄\»
€‹›€€H
Kà\ú⁄\›YàÀ»‹⁄][€ú»⁄]ò[Y€‹›€€⁄⁄\Hÿ⁄»8†%Z\ÇàÀ»ò\⁄\»\»[ôXYH€õ›€ãÇàYà
Àú‹⁄][€ãò€‹›€€Hå
H¬àûH¬à€€KõYôXﬁX€Xõ›ô[ô⁄[ôKúŸ[îôX€›ô\ûSÿ⁄’òX⁄Ÿ\ãõÿ⁄ àZ[ùHÀõZ[ùàﬁ[Xõ€HÀúﬁ[Xõ€àôX\€€àHïëPT’TñW‘ëP”’ëTñW”ì◊–êT“T»ãà
BàHÿ]⁄
Œàõ›ÿXõJH» àòZ[\€Ÿù
ã»BàBàBÇàÀ»çKéKçM^çHH8†%Sì–“»⁄YHŸàHôX€›ô\ûHÿ⁄ÀÇàÀ»‹\ò]‹éàï⁄\ôHûU[õÿ⁄’⁄]⁄Z[êò\⁄\ 
H[ùõÿÿ][€à]BàÀ»Ÿ[Y]ò[X][€àX⁄»8†%⁄]›][à[õÿ⁄»ÿ[\ãÿ⁄ŸYàÀ»ôX\›\ûH‹⁄][€ú»›^Hÿ⁄ŸYõ‹ô]ô\ãàÇàÀ»ò]K[[Z]Y
ÃÀ€Z[ù
H[ôù[ú»H⁄Z[à€‹ö»€àS»€¬àÀ»\»ÿ[\»ÿYôH»ö\ôH]ô\ûHX⁄ÀàôX€›ô\ûSÿ⁄’[õÿ⁄Ÿ\ÇàÀ»⁄‹ùX⁄\ò›Z]»⁄[àHZ[ù\€â›ÿ⁄ŸYÇàûH¬àò[Ÿô‘€ò\H€€ôöY‘›‹ôKõÿY
\Xÿ][€ê€€ù^
Bà€€KõYôXﬁX€Xõ›ô[ô⁄[ôKúŸ[îôX€›ô\ûSÿ⁄’[õÿ⁄Ÿ\ãõX^XôP][\[õÿ⁄ àZ[ùHÀõZ[ùàﬁ[Xõ€HÀúﬁ[Xõ€àÿ[]Hÿ[]X[òYŸ\ãôŸ]ÿ[]

Kàù\]\ê\RŸ^HHŸô‘€ò\öù\]\ê\RŸ^Kà
BàHÿ]⁄
Œàõ›ÿXõJH» àô]ô\àúôXZ»HôX\›\ûHX⁄»
ã»BààÀ»çKåéàÿ[›[]H›\úô[ù	ìõ‹à›[ùX[[€€ú⁄›õ€[›[€Çàò[›\úô[ùõô\ôX›H€€KõYôXﬁX€Xõ›ô[ô⁄[ôKì‹[îõÿ[ö]Kö[ú‹X›
à[ùûTöXŸHHÀú‹⁄][€ãô[ùûTöXŸKà›\úô[ùöXŸHH›\úô[ùöXŸKà[ùûT€›\òŸHHÀú‹⁄][€ãô[ùûTöXŸT€›\òŸKà›\úô[ù€›\òŸHHÀõ\›öXŸT€›\òŸKà[ùûT€€HÀú‹⁄][€ãô[ùûT€€Yô\‹Àà›\úô[ù€€HÀõ\›öXŸT€€YãàöXŸPò\⁄\‘ô\ÿÿ[YHÀú‹⁄][€ãúöXŸPò\⁄\‘ô\ÿÿ[Yà€€ù^Hêõ›Ÿ\ùöXŸKò›\úô[ùõ…›Àúﬁ[Xõ€K…›ÀõZ[ùùZŸJ
_Hãà
Bàò[›\úô[ùõ›HYà
›\úô[ùõô\ôX›õ⁄ H›\úô[ùõô\ôX›úõ›[ŸHåààÀ»çKåéàXùY»HŸ»HìôZ[ô»ÿ[›[]YàYà
ôX\›\ûT‹»OHù[
H¬àò[ôX\›\ûTõô\ôX›H€€KõYôXﬁX€Xõ›ô[ô⁄[ôKì‹[îõÿ[ö]Kö[ú‹X›
[ùûTöXŸHHôX\›\ûT‹Àô[ùûTöXŸK›\úô[ùöXŸHH›\úô[ùöXŸK€€ù^Hêõ›Ÿ\ùöXŸKùôX\›\ûQXùYÀ…›Àúﬁ[Xõ€K…›ÀõZ[ùùZŸJ
_HäBàò[ôX\›\ûTõHYà
ôX\›\ûTõô\ôX›õ⁄ HôX\›\ûTõô\ôX›úõ›[ŸHåà\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHãº'‰¨’ëPT’TñH“P“◊H	›Àúﬁ[Xõ€Hà
¬àúöXŸOI›\úô[ùöXŸHôX\›\ûQ[ùûOI›ôX\›\ûT‹Àô[ùûTöXŸ_HõI›ôX\›\ûTõôõ]
J_IHäBàBààÀ»çKåãåLéà⁄X⁄»õ‹à‹õ‹‹À]òYHõ€[›[€à»[€€ú⁄›
å	J»ÿZ[ú BàÀ»[€€ú⁄›XÿŸ\»õ€[›[€ú»úõ€H[ûHXÿ\ò[ôŸH
	LÀILJBàYà
›\úô[ùõ›èHåå	âàÀõ\›Xÿ\[àLÃåãåLÃÃå
H¬àò[⁄›[õ€[›HH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKú⁄›[õ€[›U”[€€ú⁄›
àZ[ùHÀõZ[ùàﬁ[Xõ€HÀúﬁ[Xõ€àúõ€S^Y\àHïëPT’TñHãà›\úô[ùõ›H›\úô[ùõ›à›\úô[ùöXŸHH›\úô[ùöXŸKàX\öŸ]ÿ\\ŸHÀõ\›Xÿ\à
BààYà
⁄›[õ€[›JH¬à\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãº'Ê†<'‰¨‘ì”S’S”óH	›Àúﬁ[Xõ€HëPT’TñH8°§àS””î“’à
¬àä…ÿ›\úô[ùõ›ù“[ù

_IH]]íQHHäBààÀ»^X›]HHõ€[›[€à
€‹ŸHôX\›\ûH‹⁄][€ã‹[à[€€ú⁄›
Bà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKô^X›]Tõ€[›[€äàZ[ùHÀõZ[ùàﬁ[Xõ€HÀúﬁ[Xõ€àúõ€S^Y\àHïëPT’TñHãà[ùûTöXŸHH›\úô[ùöXŸKÀ»ô]»[ùûHH›\úô[ùöXŸBà‹⁄][€î€€HÀú‹⁄][€ãò€‹›€€à›\úô[ùõ›H›\úô[ùõ›àX\öŸ]ÿ\\ŸHÀõ\›Xÿ\à\]ZY]U\ŸHÀõ\›\]ZY]U\Ÿà\‘\\àH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKîù[ù[YS[ŸP]]‹ö]Kö\‘\\ä
KÀ»çKéKåMMå»8†%ù[ù[YH]]‹ö]Kõ››[HŸô¬à
BààÀ»€‹ŸHôX\›\ûHòX⁄⁄[ô»
‹⁄][€à›^\»‹[à[ô\à[€€ú⁄›
Bà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêÿ\⁄Ÿ[ô\ò][€êRKò€‹ŸT‹⁄][€äàÀõZ[ù›\úô[ùöXŸK€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêÿ\⁄Ÿ[ô\ò][€êRKë^]⁄Y€ò[ïR—W‘ì—íUà
BààÀ»\]H‹⁄][€à[ŸBàÀú‹⁄][€ãö\’ôX\›\ûT‹⁄][€àHò[ŸBàÀú‹⁄][€ãùòY[ô”[ŸHHìS””î“’”SêTàÇàÀú‹⁄][€ãùòY[ô”[ŸQ[[⁄öHHº'Ê†ÇààYŸ º'Ê†<'‰¨ì”S’Q»S””î“’à	›Àúﬁ[Xõ€H
…ÿ›\úô[ùõ›ù“[ù

_IHúõ€HôX\›\ûHà
¬àìõ›»öY[ô»õ‹àLLLHãÀõZ[ù
Bààô]\õàÀ»õ€[›[€àõÿŸ\‹ŸY€â›^]àBàBààò[^]⁄Y€ò[H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêÿ\⁄Ÿ[ô\ò][€êRKò⁄X⁄—^]
ÀõZ[ù›\úô[ùöXŸK\‘\\àHÀú‹⁄][€ãö\‘\\î‹⁄][€äBààYà
^]⁄Y€ò[OH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêÿ\⁄Ÿ[ô\ò][€êRKë^]⁄Y€ò[í”
H¬à\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãº'‰¨’ëPT’TñHVUH	›Àúﬁ[Xõ€Hà
¬àú⁄Y€ò[I^]⁄Y€ò[öXŸOI›\úô[ùöXŸHäBààÀ»çKçãç»íVàS–VT»—S”àVUHô]\õàÿ\][
»õŸö]⁄\ôH»ÿ[]àÀ»\Ÿ\àô\]Y\›YàçL	H»ÿ[]L	H»ôX\›\ûHàH\»ô\]Z\ô\»—SSë¬àÀ»€ôZ]ö[‹éàõ€[›Y⁄]›]Ÿ[[ôÀÿ⁄⁄[ô»ÿ\][õ‹ô]ô\ÇàÀ»ô]»ôZ]ö[‹éà—Sö\ú›ô]\õàÿ\][»ÿ[][àôKY[ù\àYà]X[YöYYààò[õô\ôX›ôX\›\ûQ^]H€€KõYôXﬁX€Xõ›ô[ô⁄[ôKì‹[îõÿ[ö]Kö[ú‹X›
à[ùûTöXŸHHÀú‹⁄][€ãô[ùûTöXŸKà›\úô[ùöXŸHH›\úô[ùöXŸKà[ùûT€›\òŸHHÀú‹⁄][€ãô[ùûTöXŸT€›\òŸKà›\úô[ù€›\òŸHHÀõ\›öXŸT€›\òŸKà[ùûT€€HÀú‹⁄][€ãô[ùûT€€Yô\‹Àà›\úô[ù€€HÀõ\›öXŸT€€YãàöXŸPò\⁄\‘ô\ÿÿ[YHÀú‹⁄][€ãúöXŸPò\⁄\‘ô\ÿÿ[Yà€€ù^Hêõ›Ÿ\ùöXŸKùôX\›\ûQ^]…›Àúﬁ[Xõ€K…›ÀõZ[ùùZŸJ
_Hãà
Bàò[õ›HYà
õô\ôX›ôX\›\ûQ^]õ⁄ Hõô\ôX›ôX\›\ûQ^]úõ›[ŸHåààÀ»çKçãéYŒà^X›]HŸ[[ô€õH€‹ŸH›ò]YﬁHYà€€ôö\õYYàò[€‹⁄[ô”›LåHHÀú‹⁄][€ãõ]»]ú‹⁄][€íY»]ö\‘\\î‹⁄][€àBàò[Ÿ[ô\›[H^X›]‹ãúô\]Y\›Ÿ[
à»HÀàôX\€€àHïëPT’TñW…Ÿ^]⁄Y€ò[õò[Y_Hãàÿ[]Hÿ[]àÿ[]€€HYôôX›]ôPò[[òŸBà
BààÀ»ô]\ô[Y[ùô\]Z\ô\»Hÿ\\ôY›	‹»ÿ[õ€öXÿ[ö[ò[]K[ò€Y[ô»SëPQW–”‘—Qô\›[ÀÇàYà
\Ÿ[ô\›[úŸ]YLåJ
H\‹X⁄X[\›€‹ŸP€€ôö\õYYLåJÀõZ[ù€‹⁄[ô”›LåJJHô]\õÇà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêÿ\⁄Ÿ[ô\ò][€êRKò€‹ŸT‹⁄][€äàÀõZ[ù›\úô[ùöXŸK^]⁄Y€ò[\‘\\àH€‹⁄[ô”›LåKúŸX€€ôà
BàôXŸ[ùP€‹ŸY\÷›ÀõZ[ùHHﬁ\›[Kò›\úô[ù[YSZ[\ 
Bàô[X\ŸT⁄\ôY‹X⁄X[\›LåJÀõZ[ù
BàYŸ º'‰¨ëPT’TñH—Sà	›Àúﬁ[Xõ€H	Ÿ^]⁄Y€ò[õò[Y_H
…‹õ›ù“[ù

_IHà
¬àâ⁄Yà
ŸôÀú\\ì[ŸJHîTTàà[ŸHìUëHüHô\›[IŸ[ô\›[ãÀõZ[ù
BàYà
^]⁄Y€ò[OH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêÿ\⁄Ÿ[ô\ò][€êRKë^]⁄Y€ò[ïR—W‘ì—íU
H¬à\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãº'‰¨’ëPT’TñH””H	›Àúﬁ[Xõ€Hà
¬àä…‹õ›ù“[ù

_IHÿ\][ô]\õôY⁄Ÿ[à]òZ[XõHõ‹à›\à^Y\ú»»ôKY[ù\àäBàBààô]\õàÀ»^]õÿŸ\‹ŸYàBàBààÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»“U”“SàS—HVU“P“»HYŸ[àÿÿ[»⁄][òKYò\›^]¬àÀ»⁄X⁄»—P””ëYù\àôX\›\ûH⁄[òŸH⁄]€⁄[ú»ôYYò\›ôXX›[€ú¬àÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàYà
Àú‹⁄][€ãö\‘⁄]€⁄[î‹⁄][€àÀú‹⁄][€ãùòY[ô”[ŸHOHî“U”“SàäH¬àò[›\úô[ùöXŸHHô\€€ôS]ôTöXŸJ BààÀ»çKåéàÿ[›[]H›\úô[ù	ìõ‹à›[ùX[[€€ú⁄›õ€[›[€Çàò[›\úô[ùõô\ôX›H€€KõYôXﬁX€Xõ›ô[ô⁄[ôKì‹[îõÿ[ö]Kö[ú‹X›
à[ùûTöXŸHHÀú‹⁄][€ãô[ùûTöXŸKà›\úô[ùöXŸHH›\úô[ùöXŸKà[ùûT€›\òŸHHÀú‹⁄][€ãô[ùûTöXŸT€›\òŸKà›\úô[ù€›\òŸHHÀõ\›öXŸT€›\òŸKà[ùûT€€HÀú‹⁄][€ãô[ùûT€€Yô\‹Àà›\úô[ù€€HÀõ\›öXŸT€€YãàöXŸPò\⁄\‘ô\ÿÿ[YHÀú‹⁄][€ãúöXŸPò\⁄\‘ô\ÿÿ[Yà€€ù^Hêõ›Ÿ\ùöXŸKò›\úô[ùõ…›Àúﬁ[Xõ€K…›ÀõZ[ùùZŸJ
_Hãà
Bàò[›\úô[ùõ›HYà
›\úô[ùõô\ôX›õ⁄ H›\úô[ùõô\ôX›úõ›[ŸHåààÀ»çKåãåLéà⁄X⁄»õ‹à‹õ‹‹À]òYHõ€[›[€à»[€€ú⁄›
å	J»ÿZ[ú BàÀ»⁄]€⁄[à8°§à[€€ú⁄›àHYŸ[à^H\õôY[ù»H[€€ú⁄›BàYà
›\úô[ùõ›èHåå	âàÀõ\›Xÿ\[àLÃåãåLÃÃå
H¬àò[⁄›[õ€[›HH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKú⁄›[õ€[›U”[€€ú⁄›
àZ[ùHÀõZ[ùàﬁ[Xõ€HÀúﬁ[Xõ€àúõ€S^Y\àHî“U”“Sàãà›\úô[ùõ›H›\úô[ùõ›à›\úô[ùöXŸHH›\úô[ùöXŸKàX\öŸ]ÿ\\ŸHÀõ\›Xÿ\à
BààYà
⁄›[õ€[›JH¬à\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãº'Ê†<'‰™H‘ì”S’S”óH	›Àúﬁ[Xõ€H“U”“Sà8°§àS””î“’à
¬àä…ÿ›\úô[ùõ›ù“[ù

_IHQ—Sà“Sà8°§àS””î“’HäBààÀ»^X›]HHõ€[›[€à
€‹ŸH⁄]€⁄[à‹⁄][€ã‹[à[€€ú⁄›
Bà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKô^X›]Tõ€[›[€äàZ[ùHÀõZ[ùàﬁ[Xõ€HÀúﬁ[Xõ€àúõ€S^Y\àHî“U”“Sàãà[ùûTöXŸHH›\úô[ùöXŸKÀ»ô]»[ùûHH›\úô[ùöXŸBà‹⁄][€î€€HÀú‹⁄][€ãò€‹›€€à›\úô[ùõ›H›\úô[ùõ›àX\öŸ]ÿ\\ŸHÀõ\›Xÿ\à\]ZY]U\ŸHÀõ\›\]ZY]U\Ÿà\‘\\àH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKîù[ù[YS[ŸP]]‹ö]Kö\‘\\ä
KÀ»çKéKåMMå»8†%ù[ù[YH]]‹ö]Kõ››[HŸô¬à
BààÀ»€‹ŸH⁄]€⁄[àòX⁄⁄[ô»
‹⁄][€à›^\»‹[à[ô\à[€€ú⁄›
Bà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKò€‹ŸT‹⁄][€äàÀõZ[ù›\úô[ùöXŸK€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKë^]⁄Y€ò[ïR—W‘ì—íUà
BààÀ»\]H‹⁄][€à[ŸBàÀú‹⁄][€ãö\‘⁄]€⁄[î‹⁄][€àHò[ŸBàÀú‹⁄][€ãùòY[ô”[ŸHHìS””î“’”‘êíUSÇàÀú‹⁄][€ãùòY[ô”[ŸQ[[⁄öHHº'ÊÓÇààYŸ º'ÊÓ<'‰™HQ—Sà8°§àS””î“’à	›Àúﬁ[Xõ€H
…ÿ›\úô[ùõ›ù“[ù

_IH⁄]€⁄[à⁄[à8°§àà
¬àìõ›»[ù[ô»LLLHãÀõZ[ù
Bààô]\õàÀ»õ€[›[€àõÿŸ\‹ŸY€â›^]àBàBààÀ»çKéKåNLéàëT’TïëP”’ëTñH8†%ÿ[YH]\õà\»ôX\›\ûH
éNM KÇàÀ»Yù\àõ›ô\›\ù⁄]€⁄[ïòY\êRKòX›]ôT‹⁄][€ú»\»[\H[ã[Y[[‹ûKÇàÀ»⁄X⁄—^]

Hô]\õú»”õ‹ô]ô\à8°§à‹⁄][€ú»⁄]YH[ôYö[ö][KÇàÀ»ôK\ôY⁄\›\àúõ€H\ú⁄\›YÀú‹⁄][€à]H€»^]»€‹ö»€‹úôX›KÇàÀ»çKéKåéLŒàZ\úõ‹àHçKéKåçÃö^8†%\”‹[à\»ò[ŸH⁄[H[ô[ô’ô\öYûO]ùYBàÀ»
⁄][àö\ú›Lå Kà⁄]›]\À]ôHù^\»ZY\ô\›\ùô]ô\àôK\ôY⁄\›\ãÇàY‹⁄]€⁄[éL
 HÀ»çKåéL8†%Hô\›\ùôX€›ô\ûKõ›»€ôH[\àHò[òX⁄»\Ÿ\»€¬àò[^]⁄Y€ò[H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKò⁄X⁄—^]
ÀõZ[ù›\úô[ùöXŸK\‘\\àHÀú‹⁄][€ãö\‘\\î‹⁄][€äBàÀ»çKéKåMÃ8†%ö\ôZ‹ŸHX\õö[ô»ôYYòX⁄ÀÇàûH»€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀëYXÿ][€î›Xì^Y\êRKúôX€‹ô€ôX\€€äÀõZ[ùî⁄]€⁄[éâŸ^]⁄Y€ò[õò[Y_HäHHÿ]⁄
Œà^Ÿ\[€äHﬂBÇàYà
^]⁄Y€ò[OH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKë^]⁄Y€ò[í”
H¬àò[^][[⁄öHH⁄[à
^]⁄Y€ò[
H¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKë^]⁄Y€ò[îïQ◊—UP’QOàº'‰†Çà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKë^]⁄Y€ò[ëUó‘—SOàº'Ê™Çà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKë^]⁄Y€ò[ïR—W‘ì—íUOàº'„´»Çà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKë^]⁄Y€ò[îTïPS’R—HOàº'‰¨Çà[ŸHOàº'‰‚HÇàBÇà\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãº'‰™H‘“U”“SàVUH	›Àúﬁ[Xõ€Hà
¬àú⁄Y€ò[I^]⁄Y€ò[öXŸOI›\úô[ùöXŸHäBÇàYà
^]⁄Y€ò[OH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKë^]⁄Y€ò[îTïPS’R—JH¬àÀ»Ÿ[çIK]ÕIHöYBàò[\T\ùX[Lç»H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKú\ùX[õ⁄ôX›[€éLç  Bàò[\ùX[ôXŸZ\çMçàH^X›]‹ãúô\]Y\›\ùX[Ÿ[€€ôö\õYYçMçäà»HÀàŸ[\òŸ[ùYŸHHåçKàôX\€€àHî“U”“Só‘TïPS’R—WÃçT’ãàÿ[]Hÿ[]àÿ[]ò[[òŸHHYôôX›]ôPò[[òŸKà€ê€€ôö\õYY€XŸNLç»H\T\ùX[LçÀà
BàYà
\\ùX[ôXŸZ\çMçãò\YY
H»ûH»\[[ôRX[€€X›‹ãõXô[[ò ìQSQW‘TïPS”ì’–TQQÕçMçó‘“U”“SàäHHÿ]⁄
Œàõ›ÿXõJHﬂN»ô]\õàBà€€KõYôXﬁX€Xõ›ô[ô⁄[ôKî‹⁄][€î\ú⁄\›[òŸKúÿ]ôT‹⁄][€ä HÀ»çKéKçÃBàYŸ º'‰¨“U”“SàTïPSà	›Àúﬁ[Xõ€H€€çIKöY[ô»ÕIHãÀõZ[ù
Bàô]\õÇàBÇàÀ»ù[^]õ‹à[›\à⁄Y€ò[¬àÀ»çKçãéYŒà€õH€‹ŸH›ò]YﬁH‹⁄][€àYàŸ[ÿ\»€€ôö\õYYàÀ»çKåççåMà0©“SSUUPìW—SïñW”SëW—VU‘ëPT””à8†%ôYö^⁄]BàÀ»‹⁄][€â‹»[[]]XõHòY[ô”[ŸH[ú›XYŸàH\ô€ŸYàÀ»î“U”“Só»à€»HS””î“’Y[ù\ôY‹⁄][€à]€›õ›]YàÀ»õ›Y⁄H⁄]€⁄[à^]úò[ò⁄›[õ›\õò[»\¬àÀ»S””î“’œ“Q”êSãàŸYH⁄]€⁄[ïòY\êRKô^X›]Q^]õ‹ÇàÀ»Hù[ò][€ò[H8†%\»\»HZ\úõ‹àŸà]ô\Z\ãÇàÀ»õ€Y[ù»HçåMà]⁄[€ô‹⁄YHHõ›\õò[àÀ»⁄[ô€KX]]‹ö]Hô\Z\à€»H⁄[ô€H“HﬁX€Hò[Y]\¬àÀ»õ›Xÿ€›[ù[ô»[ô^][[ôH€‹úôX›ô\‹ÀÇàò[[[]]XõS[ôTôYö^çåL»HÀú‹⁄][€ãùòY[ô”[ŸBàùZŸRYà»]ö\”õ›õ[ö 
H	âà]ù\\òÿ\ŸJ
HOHî’SëTëàBàÀù\\òÿ\ŸJ
HŒàî“U”“SàÇàò[€‹⁄[ô”›LåHHÀú‹⁄][€ãõ]»]ú‹⁄][€íY»]ö\‘\\î‹⁄][€àBàò[Ÿ[ô\›[H^X›]‹ãúô\]Y\›Ÿ[
à»HÀàôX\€€àHâ⁄[[]]XõS[ôTôYö^çåLﬂW…Ÿ^]⁄Y€ò[õò[Y_Hãàÿ[]Hÿ[]àÿ[]€€HYôôX›]ôPò[[òŸBà
BÇàÀ»Hÿ[YK[Z[ùSëPQW–”‘—Qô\›[\»õ›]öY[òŸH]\»ÿ\\ôY›€‹ŸYÇàYà
\Ÿ[ô\›[úŸ]YLåJ
H\‹X⁄X[\›€‹ŸP€€ôö\õYYLåJÀõZ[ù€‹⁄[ô”›LåJJHô]\õÇà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKò€‹ŸT‹⁄][€äàÀõZ[ù›\úô[ùöXŸK^]⁄Y€ò[\‘\\àH€‹⁄[ô”›LåKúŸX€€ôà
Bàô[X\ŸT⁄\ôY‹X⁄X[\›LåJÀõZ[ù
BàYŸ â^][[⁄öH“U”“Sà—Sà	›Àúﬁ[Xõ€H	Ÿ^]⁄Y€ò[õò[Y_Hà
¬àâ⁄Yà
ŸôÀú\\ì[ŸJHîTTàà[ŸHìUëHüHô\›[IŸ[ô\›[ãÀõZ[ù
BÇàô]\õàÀ»^]õÿŸ\‹ŸYàBàBààÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»<'‰™|'Ê†à“U”“SàVëT‘»VU“P“¬àÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàYà
€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ë^ô\‹Àö\‘öYJÀõZ[ù
JH¬àò[›\úô[ùöXŸHHô\€€ôS]ôTöXŸJ Bàò[›\úô[ù[€Y[ù[HHÀõ[€Y[ù[HŒàåààò[^]⁄Y€ò[H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ë^ô\‹Àò⁄X⁄—^]
àÀõZ[ù›\úô[ùöXŸK›\úô[ù[€Y[ù[Bà
BàÀ»çKéKåMÃ8†%ö\ôZ‹ŸHX\õö[ô»ôYYòX⁄ÀÇàûH»€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀëYXÿ][€î›Xì^Y\êRKúôX€‹ô€ôX\€€äÀõZ[ùî⁄]^ô\‹ŒâŸ^]⁄Y€ò[õò[Y_HäHHÿ]⁄
Œà^Ÿ\[€äHﬂBààYà
^]⁄Y€ò[OH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ë^ô\‹Àë^]⁄Y€ò[í”
H¬àò[^][[⁄öHH⁄[à
^]⁄Y€ò[
H¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ë^ô\‹Àë^]⁄Y€ò[ïR—W‘ì—íUÃLOàº'Ê†Çà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ë^ô\‹Àë^]⁄Y€ò[ïR—W‘ì—íUÕLOàº'Ê†àÇà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ë^ô\‹Àë^]⁄Y€ò[ïR—W‘ì—íUÃÃOà∏¶®HÇà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ë^ô\‹Àë^]⁄Y€ò[î’‘”‘‘»Oàº'‰©HÇà[ŸHOàº'‰‚HÇàBÇàÀ»çKéKåMé8†%R—W‘ì—íU÷\ôHQTàù[ô‹Àõ›ù[X€‹ŸBàÀ»⁄Y€ò[Ààô]ö[›\€H]ô\ûHù[ô»€‹ŸYH⁄€HöYH]ö\ú›àÀ»]Ÿà
ÃÃ	Kàõ›ŒàXX⁄ù[ô»ö\ô\»å	H\ùX[\Ÿ[ù[àÀ»€‹ŸH€õH€à’‘”‘‘»»êRSSë◊‘’‘»S”QSïSW—PU¬àÀ»SQW—VUÇàò[\”Y\îù[ô»H^]⁄Y€ò[[à\›Ÿäà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ë^ô\‹Àë^]⁄Y€ò[ïR—W‘ì—íUÃÃà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ë^ô\‹Àë^]⁄Y€ò[ïR—W‘ì—íUÕLà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ë^ô\‹Àë^]⁄Y€ò[ïR—W‘ì—íUÃLà
BàYà
\”Y\îù[ô H¬àò[\T\ùX[Lç»H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ë^ô\‹Àú\ùX[õ⁄ôX›[€éLç  Bàò[\ùX[ôXŸZ\çMçàH^X›]‹ãúô\]Y\›\ùX[Ÿ[€€ôö\õYYçMçäà»HÀàŸ[\òŸ[ùYŸHHååàôX\€€àHëVëT‘◊…Ÿ^]⁄Y€ò[õò[Y_W‘TïPSÃå’ãàÿ[]Hÿ[]àÿ[]ò[[òŸHHYôôX›]ôPò[[òŸKà€ê€€ôö\õYY€XŸNLç»H\T\ùX[LçÀà
BàYà
\\ùX[ôXŸZ\çMçãò\YY
H»ûH»\[[ôRX[€€X›‹ãõXô[[ò ìQSQW‘TïPS”ì’–TQQÕçMçó—VëT‘»äHHÿ]⁄
Œàõ›ÿXõJHﬂN»ô]\õàBà€€KõYôXﬁX€Xõ›ô[ô⁄[ôKî‹⁄][€î\ú⁄\›[òŸKúÿ]ôT‹⁄][€ä HÀ»çKéKçÃBàYŸ â^][[⁄öHVëT‘»TïPSà	›Àúﬁ[Xõ€H	Ÿ^]⁄Y€ò[õò[Y_H€€å	KöY[ô»	HãÀõZ[ù
Bàô]\õÇàBÇàÀ»çKçãéYŒà€õH€‹ŸH›ò]YﬁH‹⁄][€àYàŸ[ÿ\»€€ôö\õYYàò[€‹⁄[ô”›LåHHÀú‹⁄][€ãõ]»]ú‹⁄][€íY»]ö\‘\\î‹⁄][€àBàò[Ÿ[ô\›[H^X›]‹ãúô\]Y\›Ÿ[
à»HÀàôX\€€àHëVëT‘◊…Ÿ^]⁄Y€ò[õò[Y_Hãàÿ[]Hÿ[]àÿ[]€€HYôôX›]ôPò[[òŸBà
BààÀ»ô]Z[àH‹X⁄X[\›[ù[Hÿ\\ôYÿ[õ€öXÿ[›\»€‹ŸYÇàYà
\Ÿ[ô\›[úŸ]YLåJ
H\‹X⁄X[\›€‹ŸP€€ôö\õYYLåJÀõZ[ù€‹⁄[ô”›LåJJHô]\õÇàYà
€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ë^ô\‹ÀôŸ]X›]ôTöY\ 
Kò[ûH»]õZ[ùOHÀõZ[ù	âà]ö\‘\\àOH€‹⁄[ô”›LåKúŸX€€ôJH¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ë^ô\‹Àô^]öYJÀõZ[ù›\úô[ùöXŸK^]⁄Y€ò[
BàBàô[X\ŸT⁄\ôY‹X⁄X[\›LåJÀõZ[ù
BàYŸ â^][[⁄öHVëT‘»—Sà	›Àúﬁ[Xõ€H	Ÿ^]⁄Y€ò[õò[Y_Hà
¬àâ⁄Yà
ŸôÀú\\ì[ŸJHîTTàà[ŸHìUëHüHô\›[IŸ[ô\›[ãÀõZ[ù
BÇàô]\õÇàBàBÇàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»8¶(;Ó#»PSíTSUQVU“P“¬àÀ»\ô[Z[ù]H[YH^]8†%X[ö\[]‹ú»]ôH[ôXYHYùàÀ»›\\úŸYYûHçKåéé8†%H[ôI‹»›€à^]ù[ú»[ù[H‹⁄][€à\»õ€[›Y

ÕL	Hô\öYöYYXZ K⁄]]ô\ÇàÀ»›[HHõ›]\àŸX[Y
ÿ\»	âàòYQ^]€€ùòX›ÕÀõ€ô“€
 HOHùYXàH[\€⁄[àŸX[YîëPR”’U‘ïSìëTà¬àÀ»ëPP–’SUSUS”à⁄⁄\YPSíTSUQ	‹»\⁄Y€ôY^][ù\ô[N»[ôQ^]€€ùòX›é
KÇàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàYà
€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀìX[ö\[]YòY\êRKö\‘‹⁄][€äÀõZ[ùÀú‹⁄][€ãö\‘\\î‹⁄][€äH	âÇàTù[õô\ïòZ[NKúù[õô\î‹⁄][€éLåJÀ[ŸHHìPSíTSUQäJH¬àò[›\úô[ùöXŸHHô\€€ôS]ôTöXŸJ Bàò[^]⁄Y€ò[H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀìX[ö\[]YòY\êRKò⁄X⁄—^]
ÀõZ[ù›\úô[ùöXŸK\‘\\àHÀú‹⁄][€ãö\‘\\î‹⁄][€äBàÀ»çKéKåMÃ8†%ö\ôZ‹ŸHX\õö[ô»ôYYòX⁄ÀÇàûH»€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀëYXÿ][€î›Xì^Y\êRKúôX€‹ô€ôX\€€äÀõZ[ùìX[ö\[]YâŸ^]⁄Y€ò[õò[Y_HäHHÿ]⁄
Œà^Ÿ\[€äHﬂBàYà
^]⁄Y€ò[OH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀìX[ö\[]YòY\êRKìX[ö\^]⁄Y€ò[í”
H¬àÀ»çKéKåMé8†%Y\ôY\ùX[Ÿ[
å	H\àù[ô BàYà
^]⁄Y€ò[OH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀìX[ö\[]YòY\êRKìX[ö\^]⁄Y€ò[îTïPS’R—JH¬àò[\T\ùX[Lç»H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀìX[ö\[]YòY\êRKú\ùX[õ⁄ôX›[€éLç  Bàò[\ùX[ôXŸZ\çMçàH^X›]‹ãúô\]Y\›\ùX[Ÿ[€€ôö\õYYçMçäà»HÀàŸ[\òŸ[ùYŸHHååàôX\€€àHìPSíT‘TïPS’R—WÃå’ãàÿ[]Hÿ[]àÿ[]ò[[òŸHHYôôX›]ôPò[[òŸKà€ê€€ôö\õYY€XŸNLç»H\T\ùX[LçÀà
BàYà
\\ùX[ôXŸZ\çMçãò\YY
H»ûH»\[[ôRX[€€X›‹ãõXô[[ò ìQSQW‘TïPS”ì’–TQQÕçMçó”PSíTäHHÿ]⁄
Œàõ›ÿXõJHﬂN»ô]\õàBà€€KõYôXﬁX€Xõ›ô[ô⁄[ôKî‹⁄][€î\ú⁄\›[òŸKúÿ]ôT‹⁄][€ä HÀ»çKéKçÃBàYŸ º'‰¨PSíTTïPSà	›Àúﬁ[Xõ€H€€å	KöY[ô»	HãÀõZ[ù
Bàô]\õÇàBÇàÀ»çKçãéYŒà€õH€‹ŸH›ò]YﬁH‹⁄][€àYàŸ[ÿ\»€€ôö\õYYàò[€‹⁄[ô”›LåHHÀú‹⁄][€ãõ]»]ú‹⁄][€íY»]ö\‘\\î‹⁄][€àBàò[Ÿ[ô\›[H^X›]‹ãúô\]Y\›Ÿ[
à»HÀàôX\€€àHìPSíTSUQ…Ÿ^]⁄Y€ò[õò[Y_Hãàÿ[]Hÿ[]àÿ[]€€HYôôX›]ôPò[[òŸBà
BààÀ»ô]Z[àH‹X⁄X[\›[ù[Hÿ\\ôYÿ[õ€öXÿ[›\»€‹ŸYÇàYà
\Ÿ[ô\›[úŸ]YLåJ
H\‹X⁄X[\›€‹ŸP€€ôö\õYYLåJÀõZ[ù€‹⁄[ô”›LåJJHô]\õÇà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀìX[ö\[]YòY\êRKò€‹ŸT‹⁄][€äÀõZ[ù›\úô[ùöXŸK^]⁄Y€ò[\‘\\àH€‹⁄[ô”›LåKúŸX€€ô
Bàô[X\ŸT⁄\ôY‹X⁄X[\›LåJÀõZ[ù
BàYŸ ∏¶(;Ó#»PSíTVUà	›Àúﬁ[Xõ€H	Ÿ^]⁄Y€ò[õò[Y_Hà
¬àâ⁄Yà
ŸôÀú\\ì[ŸJHîTTàà[ŸHìUëHüHô\›[IŸ[ô\›[ãÀõZ[ù
Bàô]\õÇàBàBÇàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»<'„&HS””î“’VU“P“¬àÀ»çKåéà⁄X⁄»õ‹àS””î“’ôYö^⁄[òŸH[ŸH[ò€Y\»‹XŸH[ŸH
S””î“’”‘êíUS] BàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàYà
€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKö\‘‹⁄][€äÀõZ[ù
HàÀú‹⁄][€ãùòY[ô”[ŸOÀú›\ù’⁄]
ìS””î“’äHOHùYJH¬àò[›\úô[ùöXŸHHô\€€ôS]ôTöXŸJ BààÀ»çKéKååàS””î“’ëP”’ëTñH8†%Yù\àô\›\ùX›]ôT‹⁄][€ú»\»[\BàÀ»[€€ú⁄›òY\êRKò⁄X⁄—^]ô]\õú»”õ‹à[úôY⁄\›\ôY‹⁄][€úÀÇàÀ»ôK\ôY⁄\›\àúõ€H\ú⁄\›Y]H€»^]»ö\ôH€‹úôX›KÇàÀ»çKéKåéLŒà[ò€YH[ô[ô’ô\öYûH‹⁄][€ú»
]ôHù^\»⁄][àLå»⁄[ô› KÇàY‹[€€ú⁄›L
ÀŸô HÀ»çKåéL8†%Hô\›\ùôX€›ô\ûKõ›»€ôH[\àHò[òX⁄»\Ÿ\»€¬àò[^]⁄Y€ò[H[€€ú⁄›^]⁄Y€ò[ÕÕMJÀ›\úô[ùöXŸJBàÀ»çKéKåÕåà8†%[€€ú⁄››[K\öXŸH^]àÿ[YHö^\»]X[]Kà⁄]›]àÀ»\ÀH›X⁄»öXŸHôYY[ú»õL	H[ô[€€ú⁄›	‹»⁄X⁄—^]àÀ»ô]\õú»”õ‹ô]ô\à
‹⁄][€ú»⁄]x†$Œ[ò⁄[ôŸY[àHRJKÇàù[à¬àò[[€€ú⁄›€Z[ú»H
ﬁ\›[Kò›\úô[ù[YSZ[\ 
HHÀú‹⁄][€ãô[ùûU[YJH»åÃàò[öXŸQúô\⁄ô\‹»HYà
Àõ\›öXŸU\]Hà
Hﬁ\›[Kò›\úô[ù[YSZ[\ 
HHÀõ\›öXŸU\]H[ŸH€ôÀìPV’êSQBàYà
öXŸQúô\⁄ô\‹»èHL
àåÃ	âà[€€ú⁄›€Z[ú»èHå
H¬à\úõ‹ìŸŸŸ\ãùÿ\õäêõ›Ÿ\ùöXŸHãàº'„&x£Ï{Ó#»S””î“’’SKTíP—HVUà	›Àúﬁ[Xõ€HôYYYŸOI‹öXŸQúô\⁄ô\‹ÀÕåÃ[Z[à[I€[€€ú⁄›€Z[úﬂ[Z[àäBà^X›]‹ãúô\]Y\›Ÿ[
à»HÀàôX\€€àHìS””î“’‘’SW‘íP—Hãàÿ[]Hÿ[]àÿ[]€€HYôôX›]ôPò[[òŸBà
Bà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKò€‹ŸT‹⁄][€äÀõZ[ùÀú‹⁄][€ãô[ùûTöXŸKà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKë^]⁄Y€ò[î’‘”‘‘ Bà€€KõYôXﬁX€Xõ›ùåÀïå—[ô⁄[ôSX[òYŸ\ãõ€î‹⁄][€ê€‹ŸY
ÀõZ[ù
BàYŸ ∏£Ï{Ó#»S””î“’’SKTíP—Nà	›Àúﬁ[Xõ€HöXŸHôYY›[H	‹öXŸQúô\⁄ô\‹ÀÕåÃ[Z[ãõ‹òŸY”ãÀõZ[ù
Bàô]\õÇàBàBàÀ»çKéKåMÃ8†%ö\ôZ‹ŸHX\õö[ô»ôYYòX⁄ÀÇàûH»€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀëYXÿ][€î›Xì^Y\êRKúôX€‹ô€ôX\€€äÀõZ[ùì[€€ú⁄›âŸ^]⁄Y€ò[õò[Y_HäHHÿ]⁄
Œà^Ÿ\[€äHﬂBààYà
^]⁄Y€ò[OH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKë^]⁄Y€ò[í”
H¬àò[^][[⁄öHH⁄[à
^]⁄Y€ò[
H¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKë^]⁄Y€ò[ïR—W‘ì—íUOàº'„&HÇà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKë^]⁄Y€ò[ïêRSSë◊‘’‘Oàº'„´»Çà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKë^]⁄Y€ò[îTïPS’R—HOàº'‰¨Çà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKë^]⁄Y€ò[î’‘”‘‘»Oàº'Ê‰HÇà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKë^]⁄Y€ò[îïQ◊—UP’QOà∏¶®;Ó#»Çà[ŸHOàº'‰‚HÇàBàà\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãº'„&H”S””î“’VUH	⁄Y[ù]Kúﬁ[Xõ€H⁄Y€ò[I^]⁄Y€ò[öXŸOI›\úô[ùöXŸHäBÇàYà
^]⁄Y€ò[OH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKë^]⁄Y€ò[îTïPS’R—JH¬àÀ»Ÿ[L	K]L	HöYH»H[€€Çàò[\ùX[›H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKôŸ]\ùX[Ÿ[›
ÀõZ[ùÀú‹⁄][€ãö\‘\\î‹⁄][€äBàò[\T\ùX[Lç»H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKú\ùX[õ⁄ôX›[€éLç  Bàò[\ùX[ôXŸZ\çMçàH^X›]‹ãúô\]Y\›\ùX[Ÿ[€€ôö\õYYçMçäà»HÀàŸ[\òŸ[ùYŸHH\ùX[›àôX\€€àHìS””î“’‘TïPS’R—W… \ùX[›
àL
Kù“[ù

_T’ãàÿ[]Hÿ[]àÿ[]ò[[òŸHHYôôX›]ôPò[[òŸKà€ê€€ôö\õYY€XŸNLç»H\T\ùX[LçÀà
BàYà
\\ùX[ôXŸZ\çMçãò\YY
H»ûH»\[[ôRX[€€X›‹ãõXô[[ò ìQSQW‘TïPS”ì’–TQQÕçMçó”S””î“’äHHÿ]⁄
Œàõ›ÿXõJHﬂN»ô]\õàBà€€KõYôXﬁX€Xõ›ô[ô⁄[ôKî‹⁄][€î\ú⁄\›[òŸKúÿ]ôT‹⁄][€ä HÀ»çKéKçÃBàYŸ º'‰¨S””î“’TïPSà	›Àúﬁ[Xõ€H€€	 \ùX[›
åL
Kù“[ù

_IKöY[ô»ô\›ãÀõZ[ù
Bàô]\õÇàBÇàÀ»çKéKçÃHíVà€õH€‹ŸH›Xã]òY\à‹⁄][€àYàŸ[€€ôö\õYYàò[€‹⁄[ô”›LåHHÀú‹⁄][€ãõ]»]ú‹⁄][€íY»]ö\‘\\î‹⁄][€àBàò[[€€ú⁄›Ÿ[ô\›[H^X›]‹ãúô\]Y\›Ÿ[
à»HÀàôX\€€àHìS””î“’…Ÿ^]⁄Y€ò[õò[Y_Hãàÿ[]Hÿ[]àÿ[]€€HYôôX›]ôPò[[òŸBà
BàYà
[[€€ú⁄›Ÿ[ô\›[úŸ]YLåJ
H\‹X⁄X[\›€‹ŸP€€ôö\õYYLåJÀõZ[ù€‹⁄[ô”›LåJJHô]\õÇÇà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKò€‹ŸT‹⁄][€äÀõZ[ù›\úô[ùöXŸK^]⁄Y€ò[\‘\\àH€‹⁄[ô”›LåKúŸX€€ô
BààÀ»çKçãéíVàô[X\ŸH^‹›\ôH€›àô[X\ŸT⁄\ôY‹X⁄X[\›LåJÀõZ[ù
BÇàYŸ â^][[⁄öHS””î“’—Sà	›Àúﬁ[Xõ€H	Ÿ^]⁄Y€ò[õò[Y_Hà
¬àâ⁄Yà
ŸôÀú\\ì[ŸJHîTTàà[ŸHìUëHüHãÀõZ[ù
BÇàô]\õÇàBàBààÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»8´dUPSUHêQTàVU“P“¬àÀ»çKåãåLéàõŸô\‹⁄[€ò[ZYXÿ\òY[ô»^Y\à
	L»H	SHXÿ\
BàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàYà
€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî]X[]UòY\êRKö\‘‹⁄][€äÀõZ[ù
HàÀú‹⁄][€ãùòY[ô”[ŸHOHîUPSUHäH¬àò[›\úô[ùöXŸHHô\€€ôS]ôTöXŸJ Bàò[›\úô[ùXÿ\HÀõ\›Xÿ\ùZŸRYà»]àHŒàåààÀ»çKéKåçLNàPQíP—HVU8†%YàHöXŸHôYY\»€€ôH€€\][BàÀ»⁄[[ù
ôYèL\›öXŸOLõ»\›‹ûJHH⁄Ÿ[à\»ZŸ[HùYŸŸYÇàÀ»ò]\à[à⁄›⁄[ô»LL	H€àRH[ôYö[ö][Kõ‹òŸHH’‘”‘‘»^]àÀ»Yù\àHZ[ù]\»ŸàXYöXŸH€»H‹⁄][€à\»€X[ôY\Çàò[]X[]R€Z[ú»H
ﬁ\›[Kò›\úô[ù[YSZ[\ 
HHÀú‹⁄][€ãô[ùûU[YJH»åÃàò[\‘öXŸQXYHÀúôYàHå	âàÀõ\›öXŸHHå	âà
Àö\›‹ûKõ\›‹ìù[

OÀúöXŸU\ŸŒàå
HHåàYà
\‘öXŸQXY	âà]X[]R€Z[ú»èHJH¬à\úõ‹ìŸŸŸ\ãùÿ\õäêõ›Ÿ\ùöXŸHãà∏´d<'‰†UPSUHPQTíP—HVUà	›Àúﬁ[Xõ€HôYèL\›öXŸOL[I‹]X[]R€Z[úﬂ[Z[à8°§àõ‹ò⁄[ô»”äBàò[XY^]⁄Y€ò[H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî]X[]UòY\êRKë^]⁄Y€ò[î’‘”‘‘¬à^X›]‹ãúô\]Y\›Ÿ[
à»HÀàôX\€€àHîUPSUW—PQ‘íP—Hãàÿ[]Hÿ[]àÿ[]€€HYôôX›]ôPò[[òŸBà
Bà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî]X[]UòY\êRKò€‹ŸT‹⁄][€äÀõZ[ùÀú‹⁄][€ãô[ùûTöXŸKXY^]⁄Y€ò[
Bà€€KõYôXﬁX€Xõ›ùåÀïå—[ô⁄[ôSX[òYŸ\ãõ€î‹⁄][€ê€‹ŸY
ÀõZ[ù
BàYŸ º'‰†UPSUHPQTíP—Nà	›Àúﬁ[Xõ€HöXŸHôYY€€ôHç[Z[ãõ‹òŸY”ãÀõZ[ù
Bàô]\õÇàBÇàÀ»çKéKåÕåéà’SKTíP—HVU8†%HXY\öXŸH⁄X⁄»Xõ›ôH€õHö\ô\¬àÀ»⁄[àSôYH€›\òŸ\»
ôYã€\›öXŸK⁄\›‹ûJH\ôHô\õÀàHX›X[àÀ»òZ[\ôH[ŸHH\Ÿ\àŸY\»\»‹⁄][€ú»›X⁄»]^X›Hå	HìàÀ»õ‹à›\ú»ôXÿ]\ŸH\›öXŸH\»õ€ã^ô\õ»ù]\€â›ôY[àôYúô\⁄YàÀ»ûH]S‹ò⁄\›ò]‹ã–ö\ô^YK‹[\ôù[à€\ú»8†%€»›\úô[ùöXŸHò[¬àÀ»òX⁄»»[ùûTöXŸH[ô‘”ô]ô\àöYŸŸ\ãà]X›öXHHô]¬àÀ»\›öXŸU\]H[Y\›[\àYàõ»úô\⁄öXŸH[àL
»Z[à[ô[àÀ»å
»Z[ãõ‹òŸHH’‘”‘‘»^]€»H€›\»úôYYÇàò[öXŸQúô\⁄ô\‹»HYà
Àõ\›öXŸU\]Hà
Hﬁ\›[Kò›\úô[ù[YSZ[\ 
HHÀõ\›öXŸU\]H[ŸH€ôÀìPV’êSQBàò[öXŸT›[S\»HL
àåÃàYà
öXŸQúô\⁄ô\‹»èHöXŸT›[S\»	âà]X[]R€Z[ú»èHå
H¬à\úõ‹ìŸŸŸ\ãùÿ\õäêõ›Ÿ\ùöXŸHãà∏´d8£Ï{Ó#»UPSUH’SKTíP—HVUà	›Àúﬁ[Xõ€HôYYYŸOI‹öXŸQúô\⁄ô\‹ÀÕåÃ[Z[à[I‹]X[]R€Z[úﬂ[Z[à8°§àõ‹ò⁄[ô»”äBàò[›[Q^]⁄Y€ò[H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî]X[]UòY\êRKë^]⁄Y€ò[î’‘”‘‘¬à^X›]‹ãúô\]Y\›Ÿ[
à»HÀàôX\€€àHîUPSUW‘’SW‘íP—Hãàÿ[]Hÿ[]àÿ[]€€HYôôX›]ôPò[[òŸBà
Bà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî]X[]UòY\êRKò€‹ŸT‹⁄][€äÀõZ[ùÀú‹⁄][€ãô[ùûTöXŸK›[Q^]⁄Y€ò[
Bà€€KõYôXﬁX€Xõ›ùåÀïå—[ô⁄[ôSX[òYŸ\ãõ€î‹⁄][€ê€‹ŸY
ÀõZ[ù
BàYŸ ∏£Ï{Ó#»UPSUH’SKTíP—Nà	›Àúﬁ[Xõ€HöXŸHôYY›[H	‹öXŸQúô\⁄ô\‹ÀÕåÃ[Z[ãõ‹òŸY”ãÀõZ[ù
Bàô]\õÇàBààò[^]⁄Y€ò[H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî]X[]UòY\êRKò⁄X⁄—^]
àÀõZ[ù›\úô[ùöXŸK›\úô[ùXÿ\à\‘\\àHÀú‹⁄][€ãö\‘\\î‹⁄][€ãà
BàÀ»çKéKåMÃ8†%ö\ôZ‹ŸHX\õö[ô»ôYYòX⁄ÀÇàûH»€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀëYXÿ][€î›Xì^Y\êRKúôX€‹ô€ôX\€€äÀõZ[ùî]X[]NâŸ^]⁄Y€ò[õò[Y_HäHHÿ]⁄
Œà^Ÿ\[€äHﬂBààYà
^]⁄Y€ò[OH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî]X[]UòY\êRKë^]⁄Y€ò[í”
H¬àò[^][[⁄öHH⁄[à
^]⁄Y€ò[
H¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî]X[]UòY\êRKë^]⁄Y€ò[ïR—W‘ì—íUOà∏ß!HÇà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî]X[]UòY\êRKë^]⁄Y€ò[ïêRSSë◊‘’‘Oàº'„´»Çà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî]X[]UòY\êRKë^]⁄Y€ò[î’‘”‘‘»Oàº'Ê‰HÇà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî]X[]UòY\êRKë^]⁄Y€ò[îTïPS’R—HOàº'‰¨Çà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî]X[]UòY\êRKë^]⁄Y€ò[îì”S’W–ìQP“TOàº'Â-HÇà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî]X[]UòY\êRKë^]⁄Y€ò[îì”S’W”S””î“’Oàº'Ê†Çà[ŸHOà∏£ÏHÇàBÇàÀ»çKéKåMçà8†%Y\ôY\ùX[Ÿ[
å	H\àù[ô BàYà
^]⁄Y€ò[OH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî]X[]UòY\êRKë^]⁄Y€ò[îTïPS’R—JH¬àò[\T\ùX[Lç»H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî]X[]UòY\êRKú\ùX[õ⁄ôX›[€éLç  Bàò[\ùX[ôXŸZ\çMçàH^X›]‹ãúô\]Y\›\ùX[Ÿ[€€ôö\õYYçMçäà»HÀàŸ[\òŸ[ùYŸHHååàôX\€€àHîUPSUW‘TïPS’R—WÃå’ãàÿ[]Hÿ[]àÿ[]ò[[òŸHHYôôX›]ôPò[[òŸKà€ê€€ôö\õYY€XŸNLç»H\T\ùX[LçÀà
BàYà
\\ùX[ôXŸZ\çMçãò\YY
H»ûH»\[[ôRX[€€X›‹ãõXô[[ò ìQSQW‘TïPS”ì’–TQQÕçMçó‘UPSUHäHHÿ]⁄
Œàõ›ÿXõJHﬂN»ô]\õàBà€€KõYôXﬁX€Xõ›ô[ô⁄[ôKî‹⁄][€î\ú⁄\›[òŸKúÿ]ôT‹⁄][€ä HÀ»çKéKçÃBàYŸ º'‰¨UPSUHTïPSà	›Àúﬁ[Xõ€H€€å	KöY[ô»	HãÀõZ[ù
Bàô]\õÇàBààÀ»⁄X⁄»õ‹àõ€[›[€ú»H€â›Ÿ[ù\›[ôŸôà»Y⁄\à^Y\ÇàYà
^]⁄Y€ò[OH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî]X[]UòY\êRKë^]⁄Y€ò[îì”S’W–ìQP“T
H¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî]X[]UòY\êRKò€‹ŸT‹⁄][€äÀõZ[ù›\úô[ùöXŸK^]⁄Y€ò[
BàÀ»ôY⁄\›\à⁄]õYP⁄\^Y\à€»H‹⁄][€à€€ù[ùY\»òX⁄⁄[ô¬àYà
X€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêõYP⁄\òY\êRKö\‘‹⁄][€äÀõZ[ù
JH¬àò[ò’H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêõYP⁄\òY\êRKôŸ]õZYZŸTõŸö]

Bàò[ò‘€H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêõYP⁄\òY\êRKôŸ]õZY›‹‹‹ 
Bà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêõYP⁄\òY\êRKòY‹⁄][€äà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêõYP⁄\òY\êRKêõYP⁄\‹⁄][€äàZ[ùHÀõZ[ùàﬁ[Xõ€HÀúﬁ[Xõ€à[ùûTöXŸHH›\úô[ùöXŸKà[ùûT€€HÀú‹⁄][€ãò€‹›€€à[ùûU[YHHﬁ\›[Kò›\úô[ù[YSZ[\ 
KàX\öŸ]ÿ\\ŸH›\úô[ùXÿ\à\]ZY]U\ŸHÀõ\›\]ZY]U\Ÿà\‘\\àH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKîù[ù[YS[ŸP]]‹ö]Kö\‘\\ä
KÀ»çKéKåMMå»8†%ù[ù[YH]]‹ö]Kõ››[HŸô¬àZŸTõŸö]›Hò’à›‹‹‹‘›Hò‘€à
Bà
BàÀú‹⁄][€ãùòY[ô”[ŸHHêìQW–“TÇàÀú‹⁄][€ãùòY[ô”[ŸQ[[⁄öHHº'Â-HÇàBàYŸ â^][[⁄öHUPSUx°§êìQP“Tà	›Àúﬁ[Xõ€HXÿ\W		 ›\úô[ùXÿ\ÃL
Kù“[ù

_R»I»âKåàãôõ‹õX]
€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêõYP⁄\òY\êRKôŸ]õZYZŸTõŸö]

J_IHãÀõZ[ù
Bàô]\õÇàBÇàYà
^]⁄Y€ò[OH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî]X[]UòY\êRKë^]⁄Y€ò[îì”S’W”S””î“’
H¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî]X[]UòY\êRKò€‹ŸT‹⁄][€äÀõZ[ù›\úô[ùöXŸK^]⁄Y€ò[
Bàò[]X[]Tõ€[›[€îõH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKì‹[îõÿ[ö]Kö[ú‹X›
à[ùûTöXŸHHÀú‹⁄][€ãô[ùûTöXŸKà›\úô[ùöXŸHH›\úô[ùöXŸKà[ùûT€›\òŸHHÀú‹⁄][€ãô[ùûTöXŸT€›\òŸKà›\úô[ù€›\òŸHHÀõ\›öXŸT€›\òŸKà[ùûT€€HÀú‹⁄][€ãô[ùûT€€Yô\‹Àà›\úô[ù€€HÀõ\›öXŸT€€YãàöXŸPò\⁄\‘ô\ÿÿ[YHÀú‹⁄][€ãúöXŸPò\⁄\‘ô\ÿÿ[Yà€€ù^Hêõ›Ÿ\ùöXŸKú]X[]Tõ€[›S[€€ú⁄›…›Àúﬁ[Xõ€K…›ÀõZ[ùùZŸJ
_Hãà
Bàò[õ€[›YH]X[]Tõ€[›[€îõõ⁄»	âà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKú⁄›[õ€[›U”[€€ú⁄›
àZ[ùHÀõZ[ùﬁ[Xõ€HÀúﬁ[Xõ€úõ€S^Y\àHîUPSUHãà›\úô[ùõ›H]X[]Tõ€[›[€îõúõ›à›\úô[ùöXŸHH›\úô[ùöXŸKX\öŸ]ÿ\\ŸH›\úô[ùXÿ\à
BàYà
õ€[›Y
H¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKô^X›]Tõ€[›[€äàZ[ùHÀõZ[ùﬁ[Xõ€HÀúﬁ[Xõ€úõ€S^Y\àHîUPSUHãà[ùûTöXŸHH›\úô[ùöXŸK‹⁄][€î€€HÀú‹⁄][€ãò€‹›€€à›\úô[ùõ›H]X[]Tõ€[›[€îõúõ›àX\öŸ]ÿ\\ŸH›\úô[ùXÿ\\]ZY]U\ŸHÀõ\›\]ZY]U\Ÿà\‘\\àH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKîù[ù[YS[ŸP]]‹ö]Kö\‘\\ä
KÀ»çKéKåMMå»8†%ù[ù[YH]]‹ö]Kõ››[HŸô¬à
BàÀú‹⁄][€ãùòY[ô”[ŸHHìS””î“’”‘êíUSÇàÀú‹⁄][€ãùòY[ô”[ŸQ[[⁄öHHº'Ê†ÇàYŸ â^][[⁄öHUPSUx°§ìS””î“’à	›Àúﬁ[Xõ€HXÿ\W		 ›\úô[ùXÿ\ÃL
Kù“[ù

_R»ãÀõZ[ù
BàH[ŸH¬àÀ»çKéKåç»ïQ»íVà[€€ú⁄›ôZôX›Yõ€[›[€à
ù[ÿÿ\Y
H8†%UT’Ÿ[õ›ÀÇàÀ»ô]ö[›\€Nà‹⁄][€àÿ\»ô[[›ôYúõ€H]X[]Hù]ì’€€[ôì’[à[€€ú⁄›H‹ú[ôY⁄]õ»›‹‹‹ÀÇàÀ»ö^àYà[€€ú⁄›€€â›ZŸH]Ÿ[[[YYX][H»ò[ö»HõŸö]ÿYô[KÇà\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHã∏´dUPSUx°§ìS””î“’ëRëP’Q8†%Ÿ[[ô»»ò[ö»õŸö]à	›Àúﬁ[Xõ€HöXŸOI›\úô[ùöXŸHäBà^X›]‹ãúô\]Y\›Ÿ[
à»HÀàôX\€€àHîUPSUW”S””î“’‘ëRëP’Q‘—Sãàÿ[]Hÿ[]àÿ[]€€HYôôX›]ôPò[[òŸBà
BàYŸ º'‰¨UPSUx°§ìS””î“’ëRëP’Qà	›Àúﬁ[Xõ€H€€»ò[ö»
ÃL	HõŸö]ãÀõZ[ù
BàBàô]\õÇàBàà\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHã∏´d‘UPSUHVUH	›Àúﬁ[Xõ€H⁄Y€ò[I^]⁄Y€ò[öXŸOI›\úô[ùöXŸHäBàà^X›]‹ãúô\]Y\›Ÿ[
à»HÀàôX\€€àHîUPSUW…Ÿ^]⁄Y€ò[õò[Y_Hãàÿ[]Hÿ[]àÿ[]€€HYôôX›]ôPò[[òŸBà
Bàà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî]X[]UòY\êRKò€‹ŸT‹⁄][€äÀõZ[ù›\úô[ùöXŸK^]⁄Y€ò[
BààÀ»çKçãéíVàô[X\ŸH^‹›\ôH€›à€€KõYôXﬁX€Xõ›ùåÀïå—[ô⁄[ôSX[òYŸ\ãõ€î‹⁄][€ê€‹ŸY
ÀõZ[ù
BààYŸ â^][[⁄öHUPSUH—Sà	›Àúﬁ[Xõ€H	Ÿ^]⁄Y€ò[õò[Y_Hà
¬àâ⁄Yà
ŸôÀú\\ì[ŸJHîTTàà[ŸHìUëHüHãÀõZ[ù
Bààô]\õÇàBàBààÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»<'Â-HìQH“TVU“P“¬àÀ»çKåãåLéàõŸô\‹⁄[€ò[\ôŸKXÿ\òY[ô»^Y\à
	SJ»Xÿ\
BàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàYà
€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêõYP⁄\òY\êRKö\‘‹⁄][€äÀõZ[ù
HàÀú‹⁄][€ãùòY[ô”[ŸKù\\òÿ\ŸJ
H[àŸ]ŸäêìQW–“TãêìQP“TäJH»À»çKåçÃŒH8†%[ôH›[\»ìQP“Tàò[›\úô[ùöXŸHHô\€€ôS]ôTöXŸJ Bààò[^]⁄Y€ò[H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêõYP⁄\òY\êRKò⁄X⁄—^]
ÀõZ[ù›\úô[ùöXŸK\‘\\àHÀú‹⁄][€ãö\‘\\î‹⁄][€äBàÀ»çKéKåMÃ8†%ö\ôZ‹ŸHX\õö[ô»ôYYòX⁄ÀÇàûH»€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀëYXÿ][€î›Xì^Y\êRKúôX€‹ô€ôX\€€äÀõZ[ùêõYP⁄\âŸ^]⁄Y€ò[õò[Y_HäHHÿ]⁄
Œà^Ÿ\[€äHﬂBààYà
^]⁄Y€ò[OH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêõYP⁄\òY\êRKë^]⁄Y€ò[í”
H¬àò[^][[⁄öHH⁄[à
^]⁄Y€ò[
H¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêõYP⁄\òY\êRKë^]⁄Y€ò[ïR—W‘ì—íUOà∏ß!HÇà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêõYP⁄\òY\êRKë^]⁄Y€ò[ïêRSSë◊‘’‘Oàº'„´»Çà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêõYP⁄\òY\êRKë^]⁄Y€ò[î’‘”‘‘»Oàº'Ê‰HÇà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêõYP⁄\òY\êRKë^]⁄Y€ò[îTïPS’R—HOàº'‰¨Çà[ŸHOà∏£ÏHÇàBÇà\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãº'Â-H–ìQP“TVUH	›Àúﬁ[Xõ€H⁄Y€ò[I^]⁄Y€ò[öXŸOI›\úô[ùöXŸHäBÇàÀ»çKéKåMçà8†%Y\ôY\ùX[Ÿ[
å	H\àù[ô BàYà
^]⁄Y€ò[OH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêõYP⁄\òY\êRKë^]⁄Y€ò[îTïPS’R—JH¬àò[\T\ùX[Lç»H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêõYP⁄\òY\êRKú\ùX[õ⁄ôX›[€éLç  Bàò[\ùX[ôXŸZ\çMçàH^X›]‹ãúô\]Y\›\ùX[Ÿ[€€ôö\õYYçMçäà»HÀàŸ[\òŸ[ùYŸHHååàôX\€€àHêìQP“T‘TïPS’R—WÃå’ãàÿ[]Hÿ[]àÿ[]ò[[òŸHHYôôX›]ôPò[[òŸKà€ê€€ôö\õYY€XŸNLç»H\T\ùX[LçÀà
BàYà
\\ùX[ôXŸZ\çMçãò\YY
H»ûH»\[[ôRX[€€X›‹ãõXô[[ò ìQSQW‘TïPS”ì’–TQQÕçMçó–ìQP“TäHHÿ]⁄
Œàõ›ÿXõJHﬂN»ô]\õàBà€€KõYôXﬁX€Xõ›ô[ô⁄[ôKî‹⁄][€î\ú⁄\›[òŸKúÿ]ôT‹⁄][€ä HÀ»çKéKçÃBàYŸ º'‰¨ìQP“TTïPSà	›Àúﬁ[Xõ€H€€å	KöY[ô»	HãÀõZ[ù
Bàô]\õÇàBÇàò[€‹⁄[ô”›Lç»HÀú‹⁄][€ãõ]»]ú‹⁄][€íY»]ö\‘\\î‹⁄][€àBàò[õYTŸ[ô\›[Lç»H^X›]‹ãúô\]Y\›Ÿ[
à»HÀàôX\€€àHêìQP“T…Ÿ^]⁄Y€ò[õò[Y_Hãàÿ[]Hÿ[]àÿ[]€€HYôôX›]ôPò[[òŸBà
BàYà
XõYTŸ[ô\›[LçÀúŸ]YLåJ
H\‹X⁄X[\›€‹ŸP€€ôö\õYYLåJÀõZ[ù€‹⁄[ô”›Lç JHô]\õÇà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêõYP⁄\òY\êRKò€‹ŸT‹⁄][€äÀõZ[ù›\úô[ùöXŸK^]⁄Y€ò[à\‘\\àH€‹⁄[ô”›LçÀúŸX€€ô
Bàô[X\ŸT⁄\ôY‹X⁄X[\›LåJÀõZ[ù
BààYŸ â^][[⁄öHìQP“T—Sà	›Àúﬁ[Xõ€H	Ÿ^]⁄Y€ò[õò[Y_Hà
¬àâ⁄Yà
ŸôÀú\\ì[ŸJHîTTàà[ŸHìUëHüHãÀõZ[ù
Bààô]\õÇàBàBààÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»<'‰‚|'„´»TSïTàVU“P“¬àÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàYà
€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀë\[ù\êRKö\—\
ÀõZ[ù
HÀú‹⁄][€ãùòY[ô”[ŸHOHëT“SïTàäH¬àò[›\úô[ùöXŸHHô\€€ôS]ôTöXŸJ Bààò[^]⁄Y€ò[H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀë\[ù\êRKò⁄X⁄—^]
àÀõZ[ù›\úô[ùöXŸKÀõ\›\]ZY]U\Ÿà
BàÀ»çKéKåMÃ8†%ö\ôZ‹ŸHX\õö[ô»ôYYòX⁄ÀÇàûH»€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀëYXÿ][€î›Xì^Y\êRKúôX€‹ô€ôX\€€äÀõZ[ùë\[ù\éâŸ^]⁄Y€ò[õò[Y_HäHHÿ]⁄
Œà^Ÿ\[€äHﬂBààÀ»çKåçÃŒH8†%ôX€›ô\ûH\ôŸ]ò[ö‹»[é»Hô\›öY\»Hÿ⁄ÀÇàYà
^]⁄Y€ò[OH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀë\[ù\êRKë\^]⁄Y€ò[îTïPS’R—JH¬àò[\T\ùX[Lç»H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀë\[ù\êRKú\ùX[õ⁄ôX›[€éLç  Bàò[\\ùX[ÃŒHH^X›]‹ãúô\]Y\›\ùX[Ÿ[€€ôö\õYYçMçäà»HÀàŸ[\òŸ[ùYŸHHçLàôX\€€àHëT’Të—U‘TïPS’R—W‘ì—íUÕL’ãàÿ[]Hÿ[]àÿ[]ò[[òŸHHYôôX›]ôPò[[òŸKà€ê€€ôö\õYY€XŸNLç»H\T\ùX[LçÀà
BàYà
Y\\ùX[ÃŒKò\YY
H¬àûH»\[[ôRX[€€X›‹ãõXô[[ò ìQSQW‘TïPS”ì’–TQQÕçMçó—T“SïTàäHHÿ]⁄
Œàõ›ÿXõJHﬂBàô]\õÇàBàYŸ º'‰¨TTïPSà	›Àúﬁ[Xõ€HôX€›ô\ûH\ôŸ]ò[öŸYL	H	⁄Yà
ŸôÀú\\ì[ŸJHîTTàà[ŸHìUëHüHãÀõZ[ù
Bàô]\õÇàBàYà
^]⁄Y€ò[OH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀë\[ù\êRKë\^]⁄Y€ò[í”
H¬àò[^][[⁄öHH⁄[à
^]⁄Y€ò[
H¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀë\[ù\êRKë\^]⁄Y€ò[ìPV‘ëP”’ëTñHOàº'„·àÇà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀë\[ù\êRKë\^]⁄Y€ò[îëP”’ëTñW’Të—UOà∏ß!HÇà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀë\[ù\êRKë\^]⁄Y€ò[î’‘”‘‘»Oàº'Ê‰HÇà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀë\[ù\êRKë\^]⁄Y€ò[ëPU‘‘TêSOàº'‰†Çà[ŸHOà∏£ÏHÇàBààò[€‹⁄[ô”›Lç»HÀú‹⁄][€ãõ]»]ú‹⁄][€íY»]ö\‘\\î‹⁄][€àBàò[\Ÿ[ô\›[Lç»H^X›]‹ãúô\]Y\›Ÿ[
à»HÀàôX\€€àHëT…Ÿ^]⁄Y€ò[õò[Y_Hãàÿ[]Hÿ[]àÿ[]€€HYôôX›]ôPò[[òŸBà
BàYà
Y\Ÿ[ô\›[LçÀúŸ]YLåJ
H\‹X⁄X[\›€‹ŸP€€ôö\õYYLåJÀõZ[ù€‹⁄[ô”›Lç JHô]\õÇà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀë\[ù\êRKò€‹ŸQ\
ÀõZ[ù›\úô[ùöXŸK^]⁄Y€ò[
Bàô[X\ŸT⁄\ôY‹X⁄X[\›LåJÀõZ[ù
BààYŸ â^][[⁄öHT—Sà	›Àúﬁ[Xõ€H	Ÿ^]⁄Y€ò[õò[Y_Hà
¬àâ⁄Yà
ŸôÀú\\ì[ŸJHîTTàà[ŸHìUëHüHãÀõZ[ù
Bààô]\õÇàBàBààÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»S—KT‘P“QíP»VU—“P¬àÀ»àÀ»XX⁄òYH\H\»Yôô\ô[ù^]⁄\òX›\ö\›X‹ŒÇàÀ»Húô\⁄][ò⁄àò\›\››‹Àò\›\›\ùX[¬àÀ»HúôXZ€›]àòZ[ô[›»›ùX›\ôK[›»€ôŸ\à€àÀ»Hô]ô\úÿ[àZŸHö\ú›\ôŸ]]ZX⁄Ÿ\ãúôXZŸ]ô[àX\õBàÀ»Hô[ô[òX⁄Œà⁄Y\›]Y[òŸKY⁄\››‹àÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàò\à‹⁄][€ïòYU\HHûH¬àÀ»ûH»Ÿ]HòYH\Húõ€H‹⁄][€â‹»òY[ô»[ŸBàÀ»íS‘íUHNàXX⁄[ŸH⁄›[]ôHT””UQ^]Ÿ⁄X¬à⁄[à
Àú‹⁄][€ãùòY[ô”[ŸKù\\òÿ\ŸJ
JH¬àîëT–SW‘”íTHãìRP‘ì◊––TàOà[ŸTõ›]\ãïòYU\KëîëT“”USê“àìS”QSïSW‘’“Së»àOà[ŸTõ›]\ãïòYU\KêîëPR”’U–””ïSïPUS”ÇàîëUíUêSàOà[ŸTõ›]\ãïòYU\KîëUëTî–S‘ëP”RSBàï“SW—ì”’»àOà[ŸTõ›]\ãïòYU\Kï“SW–P–’SUSUS”ÇàíSî“QTó‘“Tí»àOà[ŸTõ›]\ãïòYU\KíSî“QTó‘“Tí¬àê”‘W’êQHàOà[ŸTõ›]\ãïòYU\Kê”‘W’êQHÀ»íVàŸ\\ò]H^]Ÿ⁄X¬àìS””î“’àOà[ŸTõ›]\ãïòYU\Kë‘êQPUS”ÇàîST‘”íTTààOà[ŸTõ›]\ãïòYU\Kî—SïSQSï“Q”íUS”Çàî’SëTëãê÷P”P»ãêìQW–“TàOà[ŸTõ›]\ãïòYU\KïëSë‘SêP“¬à[ŸHOà[ŸTõ›]\ãïòYU\KïSí”ì’”ÇàBàHÿ]⁄
Œà^Ÿ\[€äH»[ŸTõ›]\ãïòYU\KïSí”ì’”àBààÀ»ÿ[›[]H›\úô[ùì\⁄[ô»P’PSíP—Kõ›X\öŸ]ÿ\àÀ»‘íUP–SíVàÀúôYàÿ[àôHX\öŸ]ÿ\õ›öXŸHBàÀ»\ŸHÀõ\›öXŸHõ‹à€€ú⁄\›[ùöXŸHòX⁄⁄[ô¬àò[›\úô[ùöXŸHHÀõ\›öXŸKùZŸRYà»]àHàŒàÀö\›‹ûKõ\›‹ìù[

OÀúöXŸU\ŸàŒàÀú‹⁄][€ãô[ùûTöXŸBàò[]õ›õô\ôX›H€€KõYôXﬁX€Xõ›ô[ô⁄[ôKì‹[îõÿ[ö]Kö[ú‹X›
à[ùûTöXŸHHÀú‹⁄][€ãô[ùûTöXŸKà›\úô[ùöXŸHH›\úô[ùöXŸKà[ùûT€›\òŸHHÀú‹⁄][€ãô[ùûTöXŸT€›\òŸKà›\úô[ù€›\òŸHHÀõ\›öXŸT€›\òŸKà[ùûT€€HÀú‹⁄][€ãô[ùûT€€Yô\‹Àà›\úô[ù€€HÀõ\›öXŸT€€YãàöXŸPò\⁄\‘ô\ÿÿ[YHÀú‹⁄][€ãúöXŸPò\⁄\‘ô\ÿÿ[Yà€€ù^Hêõ›Ÿ\ùöXŸKö[]õ›…›Àúﬁ[Xõ€K…›ÀõZ[ùùZŸJ
_Hãà
BàYà
\]õ›õô\ôX›õ⁄ Hô]\õÇàò[õ›H]õ›õô\ôX›úõ›àò[€[YS\»Hﬁ\›[Kò›\úô[ù[YSZ[\ 
HHÀú‹⁄][€ãô[ùûU[YBàò[€[YSZ[ù]\»H
€[YS\»»åÃ
Kù“[ù

BÇàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»çKéKåLÕLH8†%ST‘“US”à’êUQ÷HUì’
]]€õ€[›\ÀôYX›]ôJKÇàÀ»H‹⁄][€â‹»^]X⁄ö\]YHÿ\»Ÿ[Y»]»SïñH[ôKà\ôHBàÀ»⁄\ôYôYX›]ôHúòZ[ú»
õ‹ùÿ\ô›]€€YS[Ÿ[
»[€Y[ù[TôYX›‹êRH
¬àÀ»€€X›]ôR[ù[YŸ[òŸJHX⁄YH⁄X⁄^]X⁄ö\]YHô\›ö]»BàÀ»⁄Ÿ[â‹»UëH⁄Y€ò]\ôH[ô]õ›Àú‹⁄][€ãùòY[ô”[ŸH›ÿ\ô]8†%àÀ»][ô»H€€ôö\õYYù[õô\àù[à»›][ô»H›[\ãà€Ÿù\⁄\H€õNÇàÀ»€€ùöX›[€ãYÿ]Y
»€€€›€âŸõ»ô]À\ôLMIHõ€‹à[ù›X⁄YàÀ»òZ[[‹[ãà€à]õ›]]]]\»Àú‹⁄][€ãùòY[ô”[ŸK€»ŸHôKY\ö]ôBàÀ»‹⁄][€ïòYU\Hô[›»€»[ŸT‹X⁄YöX—^]»õ›]\»HëU»›[KÇàûH¬àò[àH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKí[‹⁄][€î]õ›\òö]\ãô]ò[X]Jà»HÀõ›Hõ›XZ‘õ›HÀú‹⁄][€ãúXZ—ÿZ[î›€[YS\»H€[YS\Àà
BàYà
ãú]õ›Y
H¬à‹⁄][€ïòYU\HH⁄[à
Àú‹⁄][€ãùòY[ô”[ŸKù\\òÿ\ŸJ
JH¬àîëT–SW‘”íTHãìRP‘ì◊––TàOà[ŸTõ›]\ãïòYU\KëîëT“”USê“àìS”QSïSW‘’“Së»àOà[ŸTõ›]\ãïòYU\KêîëPR”’U–””ïSïPUS”ÇàîëUíUêSàOà[ŸTõ›]\ãïòYU\KîëUëTî–S‘ëP”RSBàï“SW—ì”’»àOà[ŸTõ›]\ãïòYU\Kï“SW–P–’SUSUS”ÇàíSî“QTó‘“Tí»àOà[ŸTõ›]\ãïòYU\KíSî“QTó‘“Tí¬àê”‘W’êQHàOà[ŸTõ›]\ãïòYU\Kê”‘W’êQBàìS””î“’àOà[ŸTõ›]\ãïòYU\Kë‘êQPUS”ÇàîST‘”íTTààOà[ŸTõ›]\ãïòYU\Kî—SïSQSï“Q”íUS”Çàî’SëTëãê÷P”P»ãêìQW–“TàOà[ŸTõ›]\ãïòYU\KïëSë‘SêP“¬à[ŸHOà‹⁄][€ïòYU\BàBàYŸ óQ—QUì’	›Àúﬁ[Xõ€Nà	‹ãôúõ€S[Ÿ_WLåNLâ‹ãù”[Ÿ_H
ö]	»âKåôàãôõ‹õX]
ãúÿ€‹ôJ_Hú»	»âKåôàãôõ‹õX]
ãö[ò›[Xô[ùÿ€‹ôJ_JHãÀõZ[ù
BàBàHÿ]⁄
Œàõ›ÿXõJH» àòZ[[‹[éàŸY\[ùûH›[H
ã»BààÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»—S‘SRVêUS”àRH
^Y\àç
BàÀ»àÀ»[ù[YŸ[ù^]›ò]YﬁH]ÇàÀ»HZŸ\»õŸö]»õŸ‹ô\‹⁄]ô[H
⁄[ö»Ÿ[[ô BàÀ»H]X›»[€Y[ù[H^]\›[€ÇàÀ»HX\õú»úõ€H\›‹öXÿ[›]€€Y\¬àÀ»Hô]ô[ù»ç	Hù[ú»⁄]õ›[ô»ÿZ[ôYÇàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàò[Ÿ[‹⁄Y€ò[HûH¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀîŸ[‹[Z^ò][€êRKô]ò[X]Jà»HÀà›\úô[ùõ›Hõ›à€[YSZ[ù]\»H€[YSZ[ù]\Àà[ùûTöXŸHHÀú‹⁄][€ãô[ùûTöXŸKà‹⁄][€î⁄^ôT€€HÀú‹⁄][€ãò€‹›€€À»çKéKåLÕ»8†%ôX[⁄^ôBà
BàHÿ]⁄
Nà^Ÿ\[€äH¬à\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHãîŸ[‹RH\úõ‹éà	ŸKõY\‹ÿYŸ_HäBàù[àBààÀ»^X›]H⁄[ö»Ÿ[»‹à\ôŸ[ù^]»úõ€HŸ[‹[Z^ò][€êRBàYà
Ÿ[‹⁄Y€ò[OHù[	âàŸ[‹⁄Y€ò[úŸ[›à	âààŸ[‹⁄Y€ò[ù\ôŸ[òﬁHOH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀîŸ[‹[Z^ò][€êRKë^]\ôŸ[òﬁKìì”ëJH¬ààò[›ò]YﬁHHŸ[‹⁄Y€ò[ú›ò]YﬁBàò[\ôŸ[òﬁHHŸ[‹⁄Y€ò[ù\ôŸ[òﬁBààò[ô\]Y\›YMLH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀîŸ[‹[Z^ò][€êRKô\‹]⁄úòX›[€éML
à›ò]YﬁK\ôŸ[òﬁKŸ[‹⁄Y€ò[úŸ[›
BàYà
ô\]Y\›YMLàå	âàô\]Y\›YMLKå
H¬àò[⁄[ö‘›Hô\]Y\›YMLà\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãº'‰‚à‘—S”‘TïPSH	›Àúﬁ[Xõ€Hà
¬àâ‹›ò]YﬁKô[[⁄ö_H	‹›ò]YﬁKõXô[HŸ[I‹Ÿ[‹⁄Y€ò[úŸ[›ù“[ù

_IHà
¬àúõI‹õ›ù“[ù

_IHXZœI‹Ÿ[‹⁄Y€ò[úXZ‘õ›ù“[ù

_IHà
¬àõÿ⁄ŸYI‹Ÿ[‹⁄Y€ò[õÿ⁄ŸYõŸö]€€T””äBààÀ»^X›]H\ùX[Ÿ[»€õHHX›X[ÿ[õ€öXÿ[€XŸH⁄[ôŸ\»H⁄[ö»YŸ\ãÇàò[\T\ùX[Lç»H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀîŸ[‹[Z^ò][€êRKú\ùX[õ⁄ôX›[€éLç àÀ⁄[ö»H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀîŸ[‹[Z^ò][€êRKò⁄[öŒML
›ò]YﬁJJBàò[\ùX[ôXŸZ\çMçàH^X›]‹ãúô\]Y\›\ùX[Ÿ[€€ôö\õYYçMçäà»HÀàŸ[\òŸ[ùYŸHH⁄[ö‘›àôX\€€àHñ‘—S”‘H	‹›ò]YﬁKõXô[Nà	‹Ÿ[‹⁄Y€ò[úôX\€€üHãàÿ[]Hÿ[]àÿ[]ò[[òŸHHYôôX›]ôPò[[òŸKà€ê€€ôö\õYY€XŸNLç»H\T\ùX[LçÀà
BààÀ»H€€\][€àÿ[òX⁄»õ⁄ôX›»HX›X[⁄[öÀ[ò€Y[ô»H]\à\ﬁ[ò»Ÿ][Y[ùÇàYà
\\ùX[ôXŸZ\çMçãò\YY
H¬àûH»\[[ôRX[€€X›‹ãõXô[[ò ìQSQW‘TïPS”ì’–TQQÕçMçó‘—S”‘äHHÿ]⁄
Œàõ›ÿXõJHﬂBàBààH[ŸHYà
ô\]Y\›YMLOHKå
H¬à\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãº'„´»‘—S”‘VUH	›Àúﬁ[Xõ€Hà
¬àâ‹›ò]YﬁKô[[⁄ö_H	‹›ò]YﬁKõXô[H\ôŸ[òﬁOI›\ôŸ[òﬁKõò[Y_Hà
¬àúõI‹õ›ù“[ù

_IHXZœI‹Ÿ[‹⁄Y€ò[úXZ‘õ›ù“[ù

_IHäBààò[Ÿ[ô\›[éŒHH^X›]‹ãúô\]Y\›Ÿ[
à»HÀàôX\€€àHñ‘—S”‘H	‹›ò]YﬁKõXô[Nà	‹Ÿ[‹⁄Y€ò[úôX\€€üHãàÿ[]Hÿ[]àÿ[]€€HYôôX›]ôPò[[òŸKà
BÇàÀ»çKåçéŒH0©’PTë’”ó””ó’SêTQQ‘—S8†%HŸ[ô\›[ÿ\»\ÿÿ\ôYàÀ»[ôH€»X\ô›€àÿ[»ô[›»ò[à[ò€€ô][€ò[Kà⁄[àHŸ[ÿ\¬àÀ»ôYù\ŸY
êRSQ‘ëUñPPìKì’UW—êRSQ”ì◊‘“Q”êUTëKì◊’–SUàÀ»–RUSë◊–êSSê—W‘ì”—ãêRSQ—êUS
HHòY»›^YY‘Sà⁄[NÇàÀ»HŸ[‹[Z^ò][€êRKò€‹ŸT‹⁄][€à⁄\YXZ‘õ›[ô⁄[ö‹‘€€€¬àÀ»HòZ[[ô»ÿ⁄»
ôYY»XZ‘õ›àå
Hÿ\»\ÿ\õYY[ôH⁄[ö¬àÀ»Y\àô\›\ùY]“Sí◊ÃH€àH‹⁄][€à]Y[ôXYHY\ôYàÀ»Hå—[ô⁄[ôSX[òYŸ\ãõ€î‹⁄][€ê€‹ŸYúôYYH^‹›\ôH€›⁄[HBàÀ»‹⁄][€àÿ\»›[^‹ŸY][ô»Hô\XŸ[Y[ù‹[àYÿZ[ú›àÀ»ÿ\][]ÿ\»õ›X›X[Hô[X\ŸYàÀ»H\ùX[úò[ò⁄å[ô\»Xõ›ôH[ôXYHÿ]\»€ÇàÀ»\ùX[ôXŸZ\çMçãò\YY»\»úò[ò⁄⁄[\Hô]ô\àYÇàÀ»€õH””ëíTìQQ»TTó–””ëíTìQQ»SëPQW–”‘—QYX[àH‹⁄][€à\¬àÀ»Ÿ[ùZ[ô[HŸ]Y8†%]ô\û][ô»[ŸHX^H›[ôH[Çàò[Ÿ]YéŒHHŸ[ô\›[éŒHOH^X›]‹ãîŸ[ô\›[ê””ëíTìQQàŸ[ô\›[éŒHOH^X›]‹ãîŸ[ô\›[îTTó–””ëíTìQQàŸ[ô\›[éŒHOH^X›]‹ãîŸ[ô\›[êSëPQW–”‘—QàYà
Ÿ]YéŒJH¬àÀ»€‹ŸH‹⁄][€àòX⁄⁄[ô¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀîŸ[‹[Z^ò][€êRKò€‹ŸT‹⁄][€äÀõZ[ùõ›
BÇàÀ»çKçãéíVàô[X\ŸH^‹›\ôH€›à€€KõYôXﬁX€Xõ›ùåÀïå—[ô⁄[ôSX[òYŸ\ãõ€î‹⁄][€ê€‹ŸY
ÀõZ[ù
BàH[ŸH¬àûH¬à\[[ôRX[€€X›‹ãõXô[[ò î—S”‘’PTë’”ó‘““TQ’Sî—UQÕéŒHäBà\[[ôRX[€€X›‹ãõXô[[ò î—S”‘’PTë’”ó‘““TQ…‹Ÿ[ô\›[éŒKõò[Y_WÕéŒHäBàHÿ]⁄
Œàõ›ÿXõJHﬂBàBàBààÀ»\]H›‹‹‹»Yà›YŸŸ\›Y
õ‹àôX\›\ûH‹⁄][€ú BàŸ[‹⁄Y€ò[ú›YŸŸ\›Y›‹‹‹œÀõ]»ô]‘›‹OÇàÀ»çKåçéŒH0©‘ì—íU—ì”‘ó’‘íUSó“Sï◊‘’‘”‘‘◊—íQS8†%\ŸH€¬àÀ»ò[Y\»]ôH‹‹⁄]H⁄Y€à€€ùô[ù[€úŒÇàÀ»Ÿ[‹[Z^ò][€êRKú›YŸŸ\›Y›‹‹‹»\»H‘“UUëHõŸö]õ€‹à[ÇàÀ»õ⁄[ù»
›\úô[ùõ›
åç»»
åçà»
åçK‹àKå‹àå
BàÀ»‹⁄][€ãùôX\›\ûT›‹‹‹»\»HëQ–UUëH›‹[‹‹»\òŸ[ùYŸKŸ]]àÀ»[ùûHúõ€HYôôX›]ôT€›
ååççL H[ô\›Y\»ûHBàÀ»ô\›\ùôK\ôY⁄\›ò][€à]
åçéçäBàÀ»ôXÿ]\ŸHHöY[›\ù»ôYÿ]]ôKUëTñH‹⁄]]ôH›YŸŸ\›[€àÿ]\ŸöYYàÀ»ô]‘›‹àôX\›\ûT›‹‹‹ÿ€»H‹⁄][€à]
Õå	H›ô\ù‹õ›H]»M	BàÀ»›‹⁄]
ÃÕãàHò€€\\ö\€€à[àXYH][€õ›€öXŒàH‹⁄]]ôBàÀ»ò[YHÿ[àô]ô\àôHô\XŸYûHHôYÿ]]ôH€ôK€»H€€ôöY›\ôY›‹àÀ»ÿ\»\›õﬁYYõ‹àHYôHŸàH‹⁄][€à[ô\ú⁄\›Y]ÿ^HöXBàÀ»ÿ[]⁄Ÿ[ìY[[‹ûKà€àô\›\ùH\›òZ[»[ôH‹⁄][€à\¬àÀ»ôK\ôY⁄\›\ôY⁄]HMåò[òX⁄»ò]\à[à]»ôX[›‹⁄[BàÀ»XZ[êX›]ö]NçMÕŒHô[ô\ú»H‹⁄]]ôHù[Xô\à\»H›‹ÇàÀ»HõŸö][ÿ⁄»[ù[ù\ôH\»[ôXYHŸ\ùôYûHXZ—ò]Ÿ›€ìÿ⁄»[ôàÀ»õZYX\õö[ô–RKôõZYõŸö]õ€‹ã[ôH‹⁄]]ôHò[YHô]ô\àX›Y\¬àÀ»H›‹[û]⁄\ôK€»õ›[ô»\»‹›ûHôYù\⁄[ô»]àXÿŸ\H›YŸŸ\›[€ÇàÀ»€õH⁄[à]\»HŸ[ùZ[ôHQ“SíSë»ŸàH›[[ôYÿ]]ôH›‹⁄X⁄àÀ»ŸY\»\»€‹úôX›Yà›YŸŸ\›Y›‹‹‹»]ô\à›\ù»ô]\õö[ô»€ôKÇàYà
Àú‹⁄][€ãö\’ôX\›\ûT‹⁄][€à	âàô]‘›‹å	âàô]‘›‹àÀú‹⁄][€ãùôX\›\ûT›‹‹‹ H¬àÀú‹⁄][€ãùôX\›\ûT›‹‹‹»Hô]‘›‹à\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHãº'Â$à‘—S”‘H	›Àúﬁ[Xõ€H›‹Y⁄[ôY»	€ô]‘›‹ù“[ù

_IHäBàBàBàBàà[^]LçäÀÿ[]YôôX›]ôPò[[òŸJHÀ»çKåéLçà8†%\]ZY]H[Yúõ€HH[€⁄[â‹»€€à›]]€òŸBàöY“€\îŸ[^]MJÀÿ[]YôôX›]ôPò[[òŸJHÀ»çKåéMH8†%HöY»ÿ[]ŸàH[€⁄[à\»Ÿ[[ôŒà›]]€òŸBÇàÀ»Ÿ][ŸK\‹X⁄YöX»^]ôX€€[Y[ô][€Çàò[^]ôX»HûH¬à[ŸT‹X⁄YöX—^]ÀôŸ]^]ôX€€[Y[ô][€äÀ‹⁄][€ïòYU\Kõ›€[YS\ BàHÿ]⁄
Nà^Ÿ\[€äH¬à\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHãì[ŸQ^]\úõ‹éà	ŸKõY\‹ÿYŸ_HäBàù[àBààÀ»Ÿ»\ôŸ[ù^]ôX€€[Y[ô][€ú¬àYà
^]ôX»OHù[	âà^]ôXÀú⁄›[^]	âàà^]ôXÀù\ôŸ[òﬁH[à\›Ÿä[ŸT‹X⁄YöX—^]Àë^]\ôŸ[òﬁKíSSQQPUK[ŸT‹X⁄YöX—^]Àë^]\ôŸ[òﬁKïTë—Sï
JH¬à[ŸT‹X⁄YöX—^]ÀõŸ—^]ôX€€[Y[ô][€äÀ‹⁄][€ïòYU\K^]ôX BàÀ»çKåçÕÕ8†%[ôX›€à]
[\éà\»õŸH\»]HïìHòX⁄»[ô	‹»[Z]
KÇàX›€ì[ŸQ^]ÕÕ
À^]ôXÀÿ[]YôôX›]ôPò[[òŸJBàBààYà
Xÿî›]Kö\“[Y
H¬à^X›]‹ãõX^XôPX›⁄]X⁄\⁄[€äà»HÀàX⁄\⁄[€àHX⁄\⁄[€ãàÿ[]€€HYôôX›]ôPò[[òŸKàÿ[]Hÿ[]à\›€\»H\››XÿŸ\‹Ÿù[€\Àà‹[î‹⁄][€ê€›[ùH›]\Àõ‹[î‹⁄][€ê€›[ùà›[^‹›\ôT€€H›]\Àù›[^‹›\ôT€€à[ŸP€€ôöY»H[ŸP€€ôãàÿ[]›[òY\»HûH¬à€€KõYôXﬁX€Xõ›ô[ô⁄[ôKêõ›Ÿ\ùöXŸKùÿ[]X[òYŸ\ÇàÀú›]OÀùò[YOÀù›[òY\»ŒààHÿ]⁄
Œà^Ÿ\[€äH»Kà
BààÀ»Ÿ»]ŸI‹ôH[€ö]‹ö[ô»\ö[ô»]\ŸBàYà
ÿî›]Kö\‘]\ŸY
H¬àYŸ ∏£Ó]\ŸYù][€ö]‹ö[ô»	›Àúﬁ[Xõ€H‹⁄][€àãZ[ù
BàBàBàBààYà
ÿî›]Kö\“[Y
H¬àYà
Z[ùOHŸôÀòX›]ôU⁄Ÿ[äHYŸ º'Ê‰HSQà	ÿÿî›]Kö[ôX\€€üHãZ[ù
BàH[ŸH¬àYà
Z[ùOHŸôÀòX›]ôU⁄Ÿ[äHYŸ ∏£Ó–éà	ÿÿî›]Kú]\ŸTô[XZ[ö[ô‘ŸX‹ﬂ\»ãZ[ù
BàBÇàÀ»[ò€YHôX\›\ûHY\à[ôÿÿ[[ô»[ŸH[à›]\»Ÿ¬àò[€€Ÿ»Hÿ[]X[òYŸ\ãõ\›€õ›€î€€öXŸBàò[ú”Ÿ»HôX\›\ûSX[òYŸ\ãùôX\›\ûT€€
à€€Ÿ¬àò[Y\ìŸ»Hÿÿ[[ô”[ŸKòX›]ôUY\äú”Ÿ Bàò[Y\î›àHYà
Y\ìŸ»OHÿÿ[[ô”[ŸKïY\ãìRP‘ì Hà	›Y\ìŸÀöX€€üI›Y\ìŸÀõXô[Hà[ŸHàÇàò[ú‘›àHYà
ôX\›\ûSX[òYŸ\ãùôX\›\ûT€€àåJBàà<'„Èâ’ôX\›\ûSX[òYŸ\ãùôX\›\ûT€€ôõ]
 _x•„àà[ŸHàÇàYŸ àâ›Àúﬁ[Xõ€úY[ô

_H	‹ô\›[ú\ŸKúY[ô
N
_Hà
¬àú⁄YœI‹ô\›[ú⁄Y€ò[úY[ô
N
_Hà
¬àô[ùûOI‹ô\›[ô[ùûTÿ€‹ôKù“[ù

_H^]I‹ô\›[ô^]ÿ€‹ôKù“[ù

_Hà
¬àùõ€I‹ô\›[õY]Kùõ€ÿ€‹ôKù“[ù

_Hô\‹œI‹ô\›[õY]Kúô\‹‘ÿ€‹ôKù“[ù

_Hà
¬àY\î›à
»ú‘›ãàZ[ùà
BÇàHÿ]⁄
Nà^Ÿ\[€äH¬àÀ»çKéKççM»8†%‹\ò]‹àöXYŸHõ›[ôŒà\»ÿ]⁄ÿ\»“SSïàÀ»ôYõ‹ôKàYŸ 
H€õH‹ö]\»»›]\ÀõŸ‹»
RHùYôô\äN¬àÀ»^Ÿ\[€ú»ô]ô\àôXX⁄YŸÿÿ]‹à\úõ‹ìŸŸŸ\ãàYÇàÀ»õÿŸ\‹’⁄Ÿ[êﬁX€Hô]»[û]⁄\ôH[à]»L[[ôHõŸBàÀ»
ﬁ[ù\Z\à]ÿ[ôHﬁ[òÀﬁ[Xõ€X–€€ù^ôYúô\⁄àÀ»õ€ô[ô–›\ùôUòX⁄Ÿ\ãåÀ⁄]€⁄[à[ôK8†)äHH⁄€BàÀ»\[[ôHYY⁄[[ùH[ôH‹\ò]‹àÿ]»òY\»⁄]àÀ»õ»–QëUK’åÀ”SëW—UêSõ‹ô[ú⁄X»Ÿ‹ÀÇàÀ¬àÀ»ö\K]‹ö]Nà[ãX\Ÿ»
^\›[ô K\úõ‹ìŸŸŸ\ãô\úõ‹à
€¬àÀ»][ô»[àŸÿÿ]SëHPUH\úõ‹ó€Ÿ‹»‘S]H›‹ôJKàÀ»[ôõ‹ô[ú⁄X”ŸŸŸ\ãôÿ]H
€»]⁄›‹»[àHÿ[YHõ‹ô[ú⁄X¬àÀ»‹ô\›ôX[H\»Hô\›ŸàH\[[ôJKàBàÀ»[›œYò[ŸXÿ]HX\ö‹»HﬁX€H\»òZ[Y€»ù[õô[àÀ»€›[ù\ú»€â››XõKX€›[ù]\»õXYH]õ›Y⁄ãÇà›]\Àù⁄Ÿ[ú÷€Z[ùOÀõ\›\úõ‹àHKõY\‹ÿYŸHŒàù[ö€õ›€àÇàYŸ ë\úõ‹à…Z[ùNà	ŸKõY\‹ÿYŸ_HãZ[ù
BàûH¬à\úõ‹ìŸŸŸ\ãô\úõ‹äàêõ›Ÿ\ùöXŸHãàº'ÈÎ‘––Só––óHV—TS”àZ[ùI€Z[ùùZŸJ
_Hﬁ[OI‹›]\Àù⁄Ÿ[ú÷€Z[ùOÀúﬁ[Xõ€Œàè»üH€œIŸKöò]òP€\‹Àú⁄[\Sò[Y_H\ŸœIŸKõY\‹ÿYŸ_HãàKà
BàHÿ]⁄
Œàõ›ÿXõJHﬂBàûH¬àÀ»çKéKççé8†%\[ôHŸôô[ô[ô»›X⁄ÀYúò[YH»BàÀ»õ‹ô[ú⁄X»ÿ]HôX\€€à€»H‹\ò]‹àÿ[àŸYH“P“àÀ»[ôHô]»H^Ÿ\[€à[àHÿ[YH[\\»BàÀ»\[[ôHù[õô[àHS”–ëH[àSíT»»[ô^LBàÀ»⁄›ŸY\\ôH8†%⁄]›]Húò[YH[ôõ»ŸH€›[â›àÀ»ÿÿ[\ŸH]àò[»òX⁄»‹òXŸYù[HYàõ»PUK\X⁄ÿYŸBàÀ»úò[YH\»ô\Ÿ[ùÇàò[›\ëúò[YHHKú›X⁄’òXŸOÀôö\ú›‹ìù[»]ò€\‹”ò[YOÀú›\ù’⁄]
ò€€KõYôXﬁX€Xõ›äHOHùYHBàò[úò[YT›Yôö^HYà
›\ëúò[YHOHù[
H¬àà]	€›\ëúò[YKò€\‹”ò[YKú›Xú›ö[ô–Yù\ì\›
	Àâ _Kâ€›\ëúò[YKõY]Ÿò[Y_Nâ€›\ëúò[YKõ[ôSù[Xô\üHÇàH[ŸHàÇàõ‹ô[ú⁄X”ŸŸŸ\ãôÿ]Jàõ‹ô[ú⁄X”ŸŸŸ\ãîT—Kî––Só––ãà›]\Àù⁄Ÿ[ú÷€Z[ùOÀúﬁ[Xõ€ŒàZ[ùùZŸJäKà[›»Hò[ŸKàôX\€€àHëV—TS”à€œIŸKöò]òP€\‹Àú⁄[\Sò[Y_H\ŸœIŸKõY\‹ÿYŸOÀùZŸJLå
_Iúò[YT›Yôö^ãà
BàHÿ]⁄
Œàõ›ÿXõJHﬂBàBàBàÀ»8• 8• çKåééH0©–W–÷P”W’U‘ëUTìî◊–ëQì‘ëW“U◊”SëT◊”êSQT◊“U◊—–UH8• 8• àÀ»õÿŸ\‹’⁄Ÿ[êﬁX€Hô]\õú»ôYõ‹ôH[ûH[ôHù[ú»€àX[ûH]»
]K]\Ÿ\ÀY\\Àå»ò][»õÿ⁄ŸY»ôZôX›Y
BàÀ»[ôò[YYõ›[ô»€àHÿ[ôY]\»]»⁄Ÿ[â‹»ò]]ôH\‹Ÿ\‹€Y[ùY[ôXYHŸôô\ôY
›€ô\ú⁄\⁄Z[éÕç
NàçàÀ»‹›S””î“’éKVëT‘»åŒK“U”“SàLLã”‘ëHL⁄]õ»\õZ[ò[àHﬁX€Hõ›»ÿ\úöY\»H\ã]ôXYòXŸNÇàÀ»H[ôHÿ]HX\ö‹»]ôXX⁄Y»Hò[YYô]\õàôX€‹ô»]»ÿ]N»€à^]HﬁX€H]ôXX⁄Yõ»[ôH
‹àYùûHBàÀ»ò[YYô]\õäHò[Y\»]»ÿ]H€à]ô\ûH‹[ã[öùYŸYÿ[ôY]HŸàH⁄Ÿ[à
€êﬁX€Q^]éJKàõ€⁄⁄ŸY\[ô»€õKÇàÀ»HòXŸH]ô\»[àH‹ò\\ãô]ô\à[àõÿŸ\‹’⁄Ÿ[êﬁX€H]Ÿ[à
›ô\ú⁄^ôY€Y]ŸÿùYŸ]ÕŒNàHò[YYô]\õÇàÀ»ô\XŸ\»]»ò\ôHô]\õò⁄]ô]\õàﬁX€Q^]éJÿ]JXõ›[ô»[ŸH\»YY»HY]Ÿ
KÇàö]ò]H€\‹»ﬁX€UòXŸNéJY[ù]NàﬁX€P€ÿ⁄ŒLåŒíY[ù]NML
H¬àò\à[ô\‘ôXX⁄YHò[ŸN»ò\àÿ]Nà›ö[ôœ»Hù[àò[\‹ŒLåŒHﬁX€P€ÿ⁄ŒLåŒî\‹ŒLåŒ
Y[ù]NMLHY[ù]JBàBà äàçKåéLåŒ8†%€‹Ÿ\»H›\úô[ù\‹…‹»›YŸH]\»⁄[ù
ﬁX€P€ÿ⁄ŒLåŒ
Kà
ã¬àö]ò]Hù[àﬁX€SX\öŒLåŒ
›YŸNà›ö[ô H»ûH»ﬁX€UòXŸNéKôŸ]

OÀú\‹ŒLåŒÀõX\ö ›YŸJHHÿ]⁄
Œàõ›ÿXõJHﬂHBàö]ò]Hò[ﬁX€UòXŸNéHHôXYÿÿ[ﬁX€UòXŸNéOœä
Bàö]ò]Hù[àﬁX€Q^]éJÿ]Nà›ö[ô H»ﬁX€UòXŸNéKôŸ]

OÀôÿ]HHÿ]N»ﬁX€SX\öŒLåŒ
ëVU…ÿ]HäHHÀ»çKåéLåŒ8†%[àX\õH^]€‹Ÿ\»]»›YŸH[ô\à]»›€àò[YBà äàçKåéLåŒ8†%Ÿ]€àHò\›[ôI‹»ôXY\õ›[ôXX⁄\‹»
õ»›\‹[ú⁄[€à[ú⁄YJK€»H\‹»€ÿ⁄»ÿ[à[]\\ùà
ã¬àö]ò]Hò[ò\›[ôT\‹ŒLåŒHôXYÿÿ[õ€€X[èœä
Bàö]ò]Hò[ò\›[ôS‹öY⁄[éLÃàHôXYÿÿ[›ö[ôœœä
Bàö]ò]Hù[àõÿŸ\‹’⁄Ÿ[êﬁX€UòXŸYéJZ[ùà›ö[ôÀŸôŒàõ›€€ôöYÀÿ[]à€€[òUÿ[]À\››XÿŸ\‹Ÿù[€\Œà€ô Nàõ€€X[à¬àò[Ÿ^HHX⁄\⁄[€êﬁX€T]Y]YNLÃãíŸ^JZ[ùõ›ù[ù[YP€€ùõ€\ãò›\úô[ùŸ[ô\ò][€ä
KŸôÀú\\ì[ŸJBàYà
õ›]Pÿ[õ€öXÿ[‹[êôYõ‹ôQX⁄\⁄[€éLÃäZ[ù
JH¬àX⁄\⁄[€êﬁX€T]Y]YNLÃãúù[ù[YKò€X\î[ô[ô—õ‹ì‹[äŸ^JBàX⁄€õ›€YŸP€‹T⁄Y€ò[LÃLJŸ^KíS‘‘“US”ó—VU‘ì’USë»äBàô]\õàùYBàBàò[‹öY⁄[àHò\›[ôS‹öY⁄[éLÃãôŸ]

Bàò[[ùûHHX⁄\⁄[€êﬁX€T]Y]YNLÃãúù[ù[YKô[ù\äŸ^K‹öY⁄[àŒàî’TTïíT”‘àãô]Z[íYêù\ﬁHH‹öY⁄[àOHù[
BàYà
[ùûHOOHX⁄\⁄[€êﬁX€T]Y]YNLÃãê€ÿ[\ÿŸY
H¬à\[[ôRX[€€X›‹ãõXô[[ò ëP“T“S”ó–÷P”W–”–ST–—QŒLÃàäBàô]\õàò[ŸHÀ»õ»ò[ŸHõÿŸ\‹ŸYX\öÀõ»\õZ[ò[ÿ]H›[\Y€à[õ›\à€‹öŸ\â‹»‹[àÿ[ôY]BàBàûH¬àYà
‹öY⁄[àOHŸôô\ïÿZŸNMNKì‘íQ“SäHŸôô\ïÿZŸNMNKõ]ôKõ][ò⁄Y

Bàò[€‹T⁄Y€ò[LÃLHHX⁄€õ›€YŸP€‹T⁄Y€ò[LÃLJŸ^KîTSSëW”PT—HäBàYà
[ùûHOOHX⁄\⁄[€êﬁX€T]Y]YNLÃãï[ùòX⁄ŸY
H\[[ôRX[€€X›‹ãõXô[[ò ëP“T“S”ó–÷P”W––TP“UW—êSêP“◊ŒLÃàäBàYà
[ùûH\»X⁄\⁄[€êﬁX€T]Y]YNLÃãìX\ŸH	âà[ùûKúô\^YY
H\[[ôRX[€€X›‹ãõXô[[ò ëP“T“S”ó–÷P”W‘ëTVW‘’TïQŒLÃàäBàò[ô]àHﬁX€UòXŸNéKôŸ]

Bàò[òXŸHHﬁX€UòXŸNéJﬁX€P€ÿ⁄ŒLåŒíY[ù]NML
àZ[ù‹öY⁄[àŒàî’TTïíT”‘àãŸ^KôŸ[ô\ò][€ãŸ^Kú\\ãﬁ\›[Kò›\úô[ù[YSZ[\ 
JJBàﬁX€UòXŸNéKúŸ]
òXŸJBàò[[ú]ŒMMH\‹“[ú]ŒMMôö[ôŸ\úö[ùMM
›]\Àù⁄Ÿ[ú÷€Z[ùKﬁ\›[Kò›\úô[ù[YSZ[\ 
JHÀ»çKåéMM8†%YX\›\ô[Y[ù€õBàÀ»çKåéMLH8†%HML\‹»ö[ô[ô»[ò€‹Ÿ\»HéHòXŸHõ›[ô\ûK€»H]öXù]YﬁX€H›[ù[ú¬àÀ»\ôX›H[ú⁄YH]»›€àûKŸö[ò[H
X]NéQõ‹ôXÿ\›[ú›Ÿ\ú’\›
H[ôHö[ô[ô»\»ô\›‹ôYYù\à]ÇàﬁX€P€ÿ⁄ŒLåŒù⁄]\‹ŒML
òXŸKú\‹ŒLåŒ
H¬àûH»€‹T⁄Y€ò[]öXù][€éLÃLKù⁄]⁄Y€ò[
€‹T⁄Y€ò[LÃLJH¬àõÿŸ\‹’⁄Ÿ[êﬁX€JZ[ùŸôÀÿ[]\››XÿŸ\‹Ÿù[€\ BàHHö[ò[H¬àûH»ﬁX€P€ÿ⁄ŒLåŒúôX€‹ôLåŒ
òXŸKú\‹ŒLåŒYà
ò\›[ôT\‹ŒLåŒôŸ]

HOHùYJHëêT’”SëHà[ŸHì’TàäHHÿ]⁄
Œàõ›ÿXõJHﬂHÀ»çKåéLåŒàﬁX€UòXŸNéKúŸ]
ô]äBàò[ÿ]HHòXŸKôÿ]HŒàYà
òXŸKõ[ô\‘ôXX⁄Y
Hù[[ŸHîëUTìëQ–ëQì‘ëW”SëT»ÇàYà
ÿ]HOHù[
H›€ô\ú⁄\⁄Z[éÕçõ€êﬁX€Q^]éJZ[ùÿ]JBà\‹“[ú]ŒMMò€€\]YMM
Z[ùYà
ò\›[ôT\‹ŒLåŒôŸ]

HOHùYJHëêT’”SëHà[ŸH
‹öY⁄[àŒàî’TTïíT”‘àäK[ú]ŒMMÿ]JBàBàBàô]\õàùYBàHö[ò[H¬àYà
[ùûH\»X⁄\⁄[€êﬁX€T]Y]YNLÃãìX\ŸJHö[ö\⁄X⁄\⁄[€êﬁX€NLÃä[ùûKŸô BàBàBÇàö]ò]Hù[àö[ö\⁄X⁄\⁄[€êﬁX€NLÃäX\ŸNàX⁄\⁄[€êﬁX€T]Y]YNLÃãìX\ŸKŸôŒàõ›€€ôöY H¬àò[ÿZŸHHX⁄\⁄[€êﬁX€T]Y]YNLÃãúù[ù[YKôö[ö\⁄
X\ŸJHŒàô]\õÇàûH¬àYà
\›]\Àúù[õö[ô»Põ›ù[ù[YP€€ùõ€\ãö\”]ôQŸ[ô\ò][€äÿZŸKöŸ^KôŸ[ô\ò][€äHàù[ù[YS[ŸP]]‹ö]Kö\‘\\ä
HOHÿZŸKöŸ^Kú\\à\›]\Àù⁄Ÿ[úÀò€€ùZ[ú“Ÿ^JÿZŸKöŸ^KõZ[ù
JHô]\õÇàÀ»HÿZŸHô\]Y\›»Húô\⁄ù[ôXY[ô\àŸ^I‹»ÿ]\Œ»]Ÿ\»õ›ô]\ŸH[à\õYYö\ôH‹àX⁄Ÿ]ÇàÀ»Yà]ô[ùÿ\X⁄]H\»›[ù\ﬁKHô]Z[ôYô\]Y\›ô[XZ[ú»ö\⁄XõH»ôY›[\àŸ[X›[€ãÇàò\›[ôQ]ò[X]MÃçÕ ÿZŸKöŸ^KõZ[ùŸôÀX⁄\⁄[€êﬁX€T]Y]YNLÃãîëTVW”‘íQ“SãÿZŸKöYù‘›ö[ô 
Kà€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ëò\›[ôTô]ûNLMúô\^T€›‹öY⁄[éLÃäÿZŸKõ‹öY⁄[äJBàHÿ]⁄
Œàõ›ÿXõJH»\[[ôRX[€€X›‹ãõXô[[ò ëP“T“S”ó–÷P”W‘ëTVW‘–“QSW—êRSQŒLÃàäHBàBÇàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»çåàêQSë»VQTàëPQSëT‘»ìQ¬àÀ»ô]ô[ù»òY[ô»ôYõ‹ôH[RH^Y\ú»\ôH[ö]X[^ôYàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàõ€][Bàö]ò]Hò\à[òY[ô”^Y\ú‘ôXYHHò[ŸBààÀ»çå‘íUP–SàõY»»[ú›\ôHòY[ô»[Ÿ\»€õH[ö]”ê—H\àŸ\‹⁄[€ÇàÀ»ô]ö[›\€H\ŸHŸ\ôHôZ[ô»ôZ[ö]]ô\ûH€‹ÿ]\⁄[ô»›]Hô\Ÿ]»Bàõ€][Bàö]ò]Hò\àòY[ô”[Ÿ\“[ö]X[^ôYHò[ŸBààö]ò]Hù[à[ö]òY[ô”[Ÿ\ ŸôŒàõ›€€ôöY H¬àÀ»çå‘íUP–Sà›X\ôYÿZ[ú›ôKZ[ö]X[^ò][€ÇàYà
òY[ô”[Ÿ\“[ö]X[^ôY
H¬à\úõ‹ìŸŸŸ\ãùÿ\õäêõ›Ÿ\ùöXŸHã∏¶®;Ó#»[ö]òY[ô”[Ÿ\ 
Hÿ[YYÿZ[àHì–“—Q
[ôXYH[ö]X[^ôY
HäBàô]\õÇàBààÀ»ô\Ÿ]ôXY[ô\‹»õY»]›\ùà[òY[ô”^Y\ú‘ôXYHHò[ŸBàò\à[ö]€›[ùHàò\àòZ[€›[ùHàà\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHã∏•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•däBà\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãíSíUPSVíSë»êQSë»S—T»
”ëKUSQH”ìJHäBà\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHã∏•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•däBààÀ»ÿ\⁄Ÿ[ô\ò][€àRH
ôX\›\ûH[ŸJBàûH¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêÿ\⁄Ÿ[ô\ò][€êRKúŸ]òY[ô”[ŸJŸôÀú\\ì[ŸJBà[ö]€›[ù
 ¬àHÿ]⁄
Nà^Ÿ\[€äH¬àòZ[€›[ù
 ¬à\úõ‹ìŸŸŸ\ãô\úõ‹äêõ›Ÿ\ùöXŸHãêÿ\⁄Ÿ[ô\ò][€êRH[ö]êRSQà	ŸKõY\‹ÿYŸ_HãJBàBààÀ»⁄]€⁄[àòY\ÇàûH¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKö[ö]
ŸôÀú\\ì[ŸJBà[ö]€›[ù
 ¬àHÿ]⁄
Nà^Ÿ\[€äH¬àòZ[€›[ù
 ¬à\úõ‹ìŸŸŸ\ãô\úõ‹äêõ›Ÿ\ùöXŸHãî⁄]€⁄[ïòY\êRH[ö]êRSQà	ŸKõY\‹ÿYŸ_HãJBàBààÀ»⁄]€⁄[à^ô\‹¬àûH¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ë^ô\‹Àö[ö]
ŸôÀú\\ì[ŸJBà[ö]€›[ù
 ¬àHÿ]⁄
Nà^Ÿ\[€äH¬àòZ[€›[ù
 ¬à\úõ‹ìŸŸŸ\ãô\úõ‹äêõ›Ÿ\ùöXŸHãî⁄]€⁄[ë^ô\‹»[ö]êRSQà	ŸKõY\‹ÿYŸ_HãJBàBÇàÀ»8¶(;Ó#»HX[ö\[]YàûH¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀìX[ö\[]YòY\êRKö[ö]
ŸôÀú\\ì[ŸJBà[ö]€›[ù
 ¬àHÿ]⁄
Nà^Ÿ\[€äH¬àòZ[€›[ù
 ¬à\úõ‹ìŸŸŸ\ãô\úõ‹äêõ›Ÿ\ùöXŸHãìX[ö\[]YòY\êRH[ö]êRSQà	ŸKõY\‹ÿYŸ_HãJBàBààÀ»çKåãåLéà]X[]HòY\àHõŸô\‹⁄[€ò[ZYXÿ\^Y\ÇàûH¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî]X[]UòY\êRKö[ö]
ŸôÀú\\ì[ŸJBà[ö]€›[ù
 ¬àHÿ]⁄
Nà^Ÿ\[€äH¬àòZ[€›[ù
 ¬à\úõ‹ìŸŸŸ\ãô\úõ‹äêõ›Ÿ\ùöXŸHãî]X[]UòY\êRH[ö]êRSQà	ŸKõY\‹ÿYŸ_HãJBàBààÀ»\[ù\ÇàûH¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀë\[ù\êRKö[ö]
ŸôÀú\\ì[ŸJBà[ö]€›[ù
 ¬àHÿ]⁄
Nà^Ÿ\[€äH¬àòZ[€›[ù
 ¬à\úõ‹ìŸŸŸ\ãô\úõ‹äêõ›Ÿ\ùöXŸHãë\[ù\êRH[ö]êRSQà	ŸKõY\‹ÿYŸ_HãJBàBààÀ»€€[òH\òö]òYŸBàûH¬àò[ôX\›\ûPò[[òŸHH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêÿ\⁄Ÿ[ô\ò][€êRKôŸ]ôX\›\ûPò[[òŸJŸôÀú\\ì[ŸJBàûH»€€KõYôXﬁX€Xõ›ô[ô⁄[ôKïôX\›\ûS‹‹ù[ö]Q[ô⁄[ôKúŸ][òXõY
ùYJHHÿ]⁄
Œàõ›ÿXõJHﬂHÀ»çKåçÃŒYö\€‹ûHôX\›\ûH\ﬁ[Y[ù[\ÇàÀ»çKåéN8†%[ö€õ›€à””’T—›\ù»H\òàôX\›\ûH]ô\õ»ÿ\][
ôYù\Ÿ\»»⁄^ôJH[ù[Hﬁ[ò»ÿúŸ\ùô\»]Çàò[ôX\›\ûU\ŸH€€\ŸNù\Ÿõ›[€ò[
ôX\›\ûPò[[òŸK€€\ŸNõ]ôS‹îôYù\ŸJêTêó“SíUäJHŒàåà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî€€[òP\òêRKö[ö]
ŸôÀú\\ì[ŸKôX\›\ûU\Ÿ
Bà[ö]€›[ù
 ¬àHÿ]⁄
Nà^Ÿ\[€äH¬àòZ[€›[ù
 ¬à\úõ‹ìŸŸŸ\ãô\úõ‹äêõ›Ÿ\ùöXŸHãî€€[òP\òêRH[ö]êRSQà	ŸKõY\‹ÿYŸ_HãJBàBààÀ»^Y\àò[ú⁄][€àX[òYŸ\ÇàûH¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì^Y\ïò[ú⁄][€ìX[òYŸ\ãö[ö]

Bà[ö]€›[ù
 ¬àHÿ]⁄
Nà^Ÿ\[€äH¬àòZ[€›[ù
 ¬à\úõ‹ìŸŸŸ\ãô\úõ‹äêõ›Ÿ\ùöXŸHãì^Y\ïò[ú⁄][€ìX[òYŸ\à[ö]êRSQà	ŸKõY\‹ÿYŸ_HãJBàBààÀ»õYH⁄\òY\ÇàûH¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêõYP⁄\òY\êRKö[ö]
ŸôÀú\\ì[ŸJBà[ö]€›[ù
 ¬àHÿ]⁄
Nà^Ÿ\[€äH¬àòZ[€›[ù
 ¬à\úõ‹ìŸŸŸ\ãô\úõ‹äêõ›Ÿ\ùöXŸHãêõYP⁄\òY\êRH[ö]êRSQà	ŸKõY\‹ÿYŸ_HãJBàBààÀ»çKåãçéà[€€ú⁄›òY\àHÿ\»Z\‹⁄[ô»BàûH¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKö[ö]X[^ôJŸôÀú\\ì[ŸJBà[ö]€›[ù
 ¬àHÿ]⁄
Nà^Ÿ\[€äH¬àòZ[€›[ù
 ¬à\úõ‹ìŸŸŸ\ãô\úõ‹äêõ›Ÿ\ùöXŸHãì[€€ú⁄›òY\êRH[ö]êRSQà	ŸKõY\‹ÿYŸ_HãJBàBààÀ»õZYX\õö[ô»RBàûH¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀëõZYX\õö[ô–RKö[ö]

Bà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀëõZYX\õö[ô–RKö[ö]X\öŸ]‘ôYú \ HÀ»çKéåàô\›‹ôHX\öŸ]»òYH€›[ùàÀ»çKéKåLåà\ú€€ò[]SY[[‹ûT›‹ôH8†%\ú⁄\›[ùòZ]ÀZ[\›€ô\ÀàÀ»⁄]\›‹ûKà⁄]›]\»HH[ô\ú€€ò[]H^Y\à\¬àÀ»[[ô\⁄XH€à]ô\ûHô\›\ùÇàûH»\ú€€ò[]SY[[‹ûT›‹ôKö[ö]
\ HHÿ]⁄
Œà^Ÿ\[€äHﬂBàÀ»çKéKåLåŒàô]»RH^Y\ú»⁄]\ú⁄\›[ù›]KÇàûH»€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêRUù\›ô]€‹ö–RKö[ö]
\ HHÿ]⁄
Œà^Ÿ\[€äHﬂBàûH»€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì‹\ò]‹ëö[ôŸ\úö[ùRKö[ö]
\ HHÿ]⁄
Œà^Ÿ\[€äHﬂBàûH»€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀîŸ\‹⁄[€ëYŸPRKö[ö]
\ HHÿ]⁄
Œà^Ÿ\[€äHﬂBàûH»€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀë^X›][€ê€‹›ôYX›‹êRKö[ö]
\ HHÿ]⁄
Œà^Ÿ\[€äHﬂBàÀ»çKéKåLNàŸ[ãX⁄X⁄»8†%õ€›][YH\‹Ÿ\ù[€à]Ÿ][ò[ZX—õZY›‹àÀ»ô]\õú»ÿ[ôHò[Y\»õ‹àù[õô\úÀà\»\»H\õX[ô[ùôY‹ô\‹⁄[€ÇàÀ»›X\ôõ‹àHõŸö]Yõ€‹ã[ÿ⁄»ùY»]\»ô]\õôY»[Y\ÀÇàÀ»HZ\À\⁄Y€ôY›‹
KôÀàô]\õö[ô»LÕàõ‹àH
ÃÕÕ…HXZ»ù[õô\äBàÀ»⁄[ÿ‹ôX[H[àHŸ»ëQì‘ëHHõ›ZŸ\»H⁄[ô€HòYòYKÇàûH¬àò[\››‹H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀëõZYX\õö[ô–RKôŸ][ò[ZX—õZY›‹
à[ŸQYò][›‹Hååà›\úô[ùõ›HçLKåàXZ‘õ›HÕÕÀåà€[YTŸX€€ô»Hååàõ€][]HHLåà
BàYà
\››‹Hå\››‹àÕÕÀå
H¬à\úõ‹ìŸŸŸ\ãò‹ò\⁄
êõ›Ÿ\ùöXŸHãàº'Ê™ì—íUQì”‘àëQ‘ëT‘“S”àUì”’àŸ][ò[ZX—õZY›‹
XZœLÕÕ…Kõ›œLçLIJHô]\õôY	\››‹8†%UT’ôH‹⁄]]ôH[ôHXZÀàù[õô\ú»⁄[õ›ÿ⁄»ÿZ[úÀà\»ÿ\»HQ”‘à
ÃéL	H8°§à
ÕL	HùYÀàãàù[ù[YQ^Ÿ\[€äúõŸö]Yõ€‹àŸ[ãX⁄X⁄»òZ[Yà›‹I\››‹äJBàH[ŸH¬à\úõ‹ìŸŸŸ\ãö[ôõ êõ›Ÿ\ùöXŸHãà∏ß!HõŸö]Yõ€‹àŸ[ãX⁄X⁄ŒàXZœLÕÕ…Hõ›œLçLIH8°§àÿ⁄»]
…›\››‹ù“[ù

_IH
^]ö\ô\»€‹úôX›JHäBàBàHÿ]⁄
Nà^Ÿ\[€äH¬à\úõ‹ìŸŸŸ\ãùÿ\õäêõ›Ÿ\ùöXŸHãîõŸö]Yõ€‹àŸ[ãX⁄X⁄»⁄⁄\Yà	ŸKõY\‹ÿYŸ_HäBàBà[ö]€›[ù
 ¬àHÿ]⁄
Nà^Ÿ\[€äH¬àòZ[€›[ù
 ¬à\úõ‹ìŸŸŸ\ãô\úõ‹äêõ›Ÿ\ùöXŸHãëõZYX\õö[ô–RH[ö]êRSQà	ŸKõY\‹ÿYŸ_HãJBàBààÀ»\]Hö[ò[X⁄\⁄[€ëÿ]H[ŸBàö[ò[X⁄\⁄[€ëÿ]KúŸ][ŸQõ‹ïô] ŸôÀú\\ì[ŸJBààÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»çåà[ö]X[^ôH€ÿò[òYTôY⁄\›ûHúõ€H€€ôöY»ÿ]⁄\›àÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàûH¬à€ÿò[òYTôY⁄\›ûKö[ö]
ŸôÀùÿ]⁄\›ê””ëíQ»äBà[ö]€›[ù
 ¬àHÿ]⁄
Nà^Ÿ\[€äH¬àòZ[€›[ù
 ¬à\úõ‹ìŸŸŸ\ãô\úõ‹äêõ›Ÿ\ùöXŸHãë€ÿò[òYTôY⁄\›ûH[ö]êRSQà	ŸKõY\‹ÿYŸ_HãJBàBààÀ»Ÿ]ôXY[ô\‹»õY»H€õHYà‹ö]Xÿ[^Y\ú»[ö]X[^ôYàÀ»‹ö]Xÿ[àôX\›\ûK⁄]€⁄[ãõYP⁄\õZYX\õö[ôÀ€ÿò[òYTôY⁄\›ûBà[òY[ô”^Y\ú‘ôXYHHòZ[€›[ùOHààYà
[òY[ô”^Y\ú‘ôXYJH¬àYŸ ∏ß!H[	[ö]€›[ùòY[ô»^Y\ú»[ö]X[^ôYäBàH[ŸH¬àYŸ ∏¶®;Ó#»òY[ô»^Y\úŒà	[ö]€›[ù“À	òZ[€›[ùêRSQHòY[ô»X^HôH[Z]YäBàBàBÇàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»íP—HêSêP“»STàH^òX›Y»ôYXŸHõ›€‹€€\^]BàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàà äÇà
àûH»Ÿ]öXŸH]Húõ€Hò[òX⁄»€›\òŸ\»
ö\ô^YK[\ôù[äBà
à⁄[à^ÿ‹ôY[ô\àŸ\€â›]ôHHZ\ãÇà
àô]\õú»ùYHYà]Hÿ\»ô]⁄Y›XÿŸ\‹Ÿù[KÇà
ã¬à äÇà
àçKåçÃMÕà8†%\‹]⁄Hõ›X›]ôH^]Hÿ⁄Y[\à\»[ôXYH]⁄YÇà
Çà
à^òX›YôXÿ]\ŸHHö\⁄ÀX€ÿ⁄»ÿ[òX⁄»õ›»ôXX⁄\»]úõ€H€»XŸ\ŒÇà
àHX⁄»⁄\ôHH]⁄\»ö\ú›XYH
úô\⁄X\ö»[à[ô
H[ô[ûH]\Çà
àX⁄»⁄\ôHH]⁄\»›[›]›[ô[ô»8†%[ò€Y[ô»X⁄‹»⁄\ôHBà
àôYY\»⁄[òŸH€€ôH\öÀà\Xÿ][ô»HŸ[\‹]⁄»Ÿ\ùôH‹ŸH€¬à
àÿ[\ú»€›[ôH^X›HH⁄[ôŸàŸX€€ô€‹H]\»ö][à\¬à
à€ŸXò\ŸHô\X]YK€»\ôH\»€ôKÇà
Çà
àHÿ[\à›€ú»HX⁄\⁄[€ãà\»€õH^X›]\»]Çà
ã¬àö]ò]Hù[à^ô\‹’õ€[YT›\ôŸMÃéL Œà€€KõYôXﬁX€Xõ›ô]Kï⁄Ÿ[î›]JNà›XõH¬àò[ò][»HûH»[ùûR\›‹ûNLÃô^ô\‹’õ€[YT›\ôŸJÀö\›‹ûJHHÿ]⁄
Œàõ›ÿXõJH»ù[HŒàô]\õàåàûH»\[[ôRX[€€X›‹ãõXô[[ò ëVëT‘◊’ì”SQW‘’Të—W”QPT’TëQÕÃéL»äHHÿ]⁄
Œàõ›ÿXõJHﬂBàô]\õàò][¬àBÇàö]ò]Hù[àÿ]\›õ‹P€€ùòYX›YÃéJàŒà€€KõYôXﬁX€Xõ›ô]Kï⁄Ÿ[î›]KàX\ö‘à›XõKàöYŸŸ\ê]\ŒLÃLNà€ô»Hﬁ\›[Kò›\úô[ù[YSZ[\ 
KàX\ö”ÿúŸ\ùôY]\ŒLÃLNà€ô»HÀõ\›öXŸU\]KàX\ö‘€›\òŸNLÃLNà›ö[ô»HÀõ\›öXŸT€›\òŸKàô]Ÿ\›X\öŒLÃLNà


HOàõ›X›]ôQ^][ôŸôéLÃLKìX\ö O»Hù[à
Nàõ€€X[à¬àò[\⁄ŸYX\ö»Hô]Ÿ\›X\öŒLÃLOÀö[ùõ⁄ŸJ
BàŒàõ›X›]ôQ^][ôŸôéLÃLKìX\ö X\ö‘X\ö”ÿúŸ\ùôY]\ŒLÃLKX\ö‘€›\òŸNLÃLJBàYà
X\⁄ŸYX\öÀúöXŸKö\—ö[ö]J
H\⁄ŸYX\öÀúöXŸHHå
Hô]\õàò[ŸBàò[‹ò»H\⁄ŸYX\öÀú€›\òŸKù\\òÿ\ŸJ
BàYà
‹òÀò€€ùZ[ú îST–’TïëW‘î»äH‹òÀò€€ùZ[ú íïTUTó‘US’HäJHô]\õàò[ŸBàò[ô\Z\ôYHûH¬à€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ìX\ö“Y[ù]Tô\Z\ê]]‹ö]MÃåÕãúô\Z\ôYÿúŸ\ùò][€éLÃLJÀõZ[ù
BàHÿ]⁄
Œàõ›ÿXõJH»ù[BàÀ»çKåéÃç»8†%HX\ö»úõ€HH€⁄[â‹»›€à⁄Z[à›]H
›\ùôHXÿ€›[ù»[\‹ù[òYH»[\›ÿ\ò][›ôX[JBàÀ»⁄⁄\»Hõÿ⁄⁄[ô»õ›öY\àò[ã[›]
\»»ôYõ‹ôHHÿ]\›õ‹HŸ[
N»HÿX⁄Yô\Z\àôXY›[\Y\ÀÇàò[ò[õ›]HYà
›‹ôYYÃçÀò⁄Z[ìX\öŒÃç ‹ò JHù[[ŸHûH¬à€€KõYôXﬁX€Xõ›õô]€‹öÀî\ò[[X\ö—ò[õ›]Ãúô\€€ôMÃ
\›ŸäÀõZ[ù
JV›ÀõZ[ùBàHÿ]⁄
Œàõ›ÿXõJH»ù[BàÀ»Hô]ûHÿ[à\úö]ôH⁄[HHõ›öY\à\»õÿ⁄ŸYàŸY\Hô]Ÿ\›X›X[àÀ»ÿúŸ\ùò][€ãõ›Hô]»[Y\›[\€àH€öYŸŸ\àöXŸKà[ö€õ›€à‹ÇàÀ»ôK]öYŸŸ\à]öY[òŸH\»õ›õ€ŸàZ]\àÿ^Nàô\]Y\›Ÿ[›[›€ú¬àÀ»H^\›[ô»^X›Z[\]X[ù]H»ô[ùYK\ôXYÿYô]H]Çàò[›\úô[ùX\ö»Hô]Ÿ\›X\öŒLÃLOÀö[ùõ⁄ŸJ
HŒà\⁄ŸYX\ö¬àò[õ›ŒLÃLHHﬁ\›[Kò›\úô[ù[YSZ[\ 
Bàò[€€ùòYX›YHõ›X›]ôQ^][ôŸôéLÃLKò€€ùòYX› ›\úô[ùX\öÀöYŸŸ\ê]\ŒLÃLKàô\Z\ôYÀúöXŸU\Ÿô\Z\ôYÀú€›\òŸSÿúŸ\ùôY]\ŒLÃLHŒàõ›ŒLÃLJHàõ›X›]ôQ^][ôŸôéLÃLKò€€ùòYX› ›\úô[ùX\öÀöYŸŸ\ê]\ŒLÃLKàò[õ›]ÀúöXŸU\Ÿò[õ›]ÀõÿúŸ\ùôY]\ŒLåHŒàõ›ŒLÃLKà€€ù\›YHò[õ›]OHù[	âàò[õ›]ú€›\òŸP€›[ùèHà	âàYò[õ›]ò€‹úõÿõ‹ò]Y
BàûH¬à\[[ôRX[€€X›‹ãõXô[[ò àYà
€€ùòYX›Y
Hîì’P’UëW––UT’ì‘W‘ëQïT—Q–””ïêQP’QÕÃéHÇà[ŸHîì’P’UëW––UT’ì‘W’Sê””ïêQP’QÕÃéHÇà
BàYà
€€ùòYX›Y
Hõ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€Jàîì’P’UëW––UT’ì‘W‘ëQïT—Q–””ïêQP’QÕÃéHãàõZ[ùI›ÀõZ[ùH‹⁄][€íYI›Àú‹⁄][€ãú‹⁄][€íYHﬁ[OI›Àúﬁ[Xõ€HX\öœIÿ›\úô[ùX\öÀúöXŸ_H[ùûOI›Àú‹⁄][€ãô[ùûTöXŸ_Hà
¬àú‹òœIÿ›\úô[ùX\öÀú€›\òŸ_HX\ö–]Iÿ›\úô[ùX\öÀõÿúŸ\ùôY]\ﬂHöYŸŸ\ê]IöYŸŸ\ê]\ŒLÃLHà
¬àúô\Z\ôYI‹ô\Z\ôYÀúöXŸU\ŸŒàõõ€ôHüP	‹ô\Z\ôYÀú€›\òŸSÿúŸ\ùôY]\ŒLÃLHŒàHà
¬àôò[õ›]IŸò[õ›]ÀúöXŸU\ŸŒàõõ€ôHüP	Ÿò[õ›]ÀõÿúŸ\ùôY]\ŒLåHŒàHà
¬àòX›[€èZ€€]⁄‹ô]ûW€€ó‹ôY\‹]⁄ãà
BàHÿ]⁄
Œàõ›ÿXõJHﬂBàô]\õà€€ùòYX›YàBÇàö]ò]Hù[à\‹]⁄õ›X›]ôQ^]ÃMÕäàŒà€€KõYôXﬁX€Xõ›ô]Kï⁄Ÿ[î›]Kà‹⁄][€íYà›ö[ôÀàZ[ùà›ö[ôÀà⁄[ôà€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]îõ›X›]ôQ^]ÿ⁄Y[\ççLïöYŸŸ\í⁄[ôàX\ö‘à›XõKàX\ö–YŸS\Œà€ôÀà[\Œà€ôÀà\\ì[ŸNàõ€€X[ãàö\ú›][\àõ€€X[ãàX\ö‘€›\òŸNLÃLNà›ö[ô»HÀõ\›öXŸT€›\òŸKàX\ö”ÿúŸ\ùôY]\ŒLÃLNà€ô»HÀõ\›öXŸU\]Kà
H¬àò[]Y]YY]LÃLHHﬁ\›[Kò›\úô[ù[YSZ[\ 
Bàò[›LÃLHHÀú‹⁄][€Çàò[Ÿ[ô\ò][€éLÃLHHõ›ù[ù[YP€€ùõ€\ãò›\úô[ùŸ[ô\ò][€ä
Bàò[öYŸŸ\ê]LÃLHH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]îõ›X›]ôQ^]ÿ⁄Y[\ççLõ]⁄
‹⁄][€íY
OÀùöYŸŸ\ï[Y\›[\àŒà]Y]YY]LÃLBàò[õY⁄LÃLHHõ›X›]ôR[ôŸôéLÃLKò€Z[Jàõ›X›]ôQ^][ôŸôéLÃLKíŸ^JZ[ù‹⁄][€íYŸ[ô\ò][€éLÃLK\\ì[ŸJK›LÃLKàõ›X›]ôQ^][ôŸôéLÃLKí[ù[ù
⁄[ôöYŸŸ\ê]LÃLKàõ›X›]ôQ^][ôŸôéLÃLKìX\ö X\ö‘X\ö”ÿúŸ\ùôY]\ŒLÃLKX\ö‘€›\òŸNLÃLJJK]Y]YY]LÃLKà
HŒàù[à¬àûH»\[[ôRX[€€X›‹ãõXô[[ò îì’P’UëW“Së—ëó–”–ST–—QŒLÃLHäHHÿ]⁄
Œàõ›ÿXõJHﬂBàô]\õÇàBàù[à›\úô[ùLÃLJ
Nàõ€€X[àHõ›X›]ôR[ôŸôéLÃLKò›\úô[ù
õY⁄LÃLKÀú‹⁄][€ãàõ›ù[ù[YP€€ùõ€\ãò›\úô[ùŸ[ô\ò][€ä
Kù[ù[YS[ŸP]]‹ö]Kö\‘\\ä
Kà›]\Àúù[õö[ô»	âàZ\‘⁄][ô—›€à	âàõ›ù[ù[YP€€ùõ€\ãö\”]ôQŸ[ô\ò][€äŸ[ô\ò][€éLÃLJJBàYà
X›\úô[ùLÃLJ
JH¬àõ›X›]ôR[ôŸôéLÃLKúô[X\ŸJõY⁄LÃLJBàûH»\[[ôRX[€€X›‹ãõXô[[ò îì’P’UëW“Së—ëó”–î””UWŒLÃLHäHHÿ]⁄
Œàõ›ÿXõJHﬂBàô]\õÇàBàûH¬à\[[ôRX[€€X›‹ãõXô[[ò îíT“◊–”–“◊‘ì’P’UëW—VU–P’QÕéó…⁄[ôäBàõ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€JàîíT“◊–”–“◊‘ì’P’UëW—VU–P’QÕéàãàú‹⁄][€íYI‹⁄][€íYZ[ùIZ[ùŸ[ô\ò][€èIŸ[ô\ò][€éLÃLH⁄[ôI⁄[ôà
¬àõX\öœI»âKéàãôõ‹õX]
X\ö‘
_H[ùûOI»âKéàãôõ‹õX]
Àú‹⁄][€ãô[ùûTöXŸJ_Hà
¬àõX\ö–YŸS\œIX\ö–YŸS\»[\œI[\»ö\ú›][\Iö\ú›][\ãà
BàHÿ]⁄
Œàõ›ÿXõJHﬂBàÀ»Hÿ⁄Y[\à€€ùõ€»ô]ûHÿY[òŸN»\»›€ô\à€€ùõ€»X›X[€‹öÀÇàÀ»õ»[Y[›]ô\XŸ\»[àX›]ôH€‹öŸ\àôYõ‹ôH]»õ€Ÿà‹àŸ[ô]\õúÀÇàò[Ÿ[ôX\€€çéàHîì’P’UëW—VU…⁄⁄[ôWÕçL‘íT“–”–“»ÇàÀ»çKåçŒ»8†%åNàöYŸŸ\àOàúõÿYÿ\›\»YX\›\ôYúõ€HH]⁄]Ÿ[ãàÀ»€»]ô\ûHôYù\ŸY][\[ôô]ûH‹X⁄[ô»\»[ú⁄YHHÿ[\KÇàûH¬à€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ë^][[Y]ûT›[\\ççÃÃãõõ›UöYŸŸ\çŒ àZ[ùŸ[ôX\€€çéãàöYŸŸ\ê]LÃLKà
BàHÿ]⁄
Œàõ›ÿXõJHﬂBàÀ»çKåçŒ»8†%åNàH’‘––UT’ì‘H\‹]⁄ô]ô\à]Y]Y\»ôZ[ô\ÿ€›ô\ûH€àSÀÇàûH¬àò[õÿéLÃLHHÿ€‹Kõ][ò⁄
€€KõYôXﬁX€Xõ›ô[ô⁄[ôKúŸ[ë[Y\ôŸ[òﬁQ^]\‹]⁄\çŒÀôõ‹îôX\€€äŸ[ôX\€€çéäJH¬àò[€‹öŸ\ê]LÃLHHﬁ\›[Kò›\úô[ù[YSZ[\ 
Bàò\àõ€Ÿê]LÃLHHàò\àô\]Y\›]LÃLHHàò\à›]€€YNLÃLHHì–î””UW‘‘“US”ó”‘ó‘ïSïSQHÇàò\àô\]Y\›[ù[ù]MM»HöYŸŸ\ê]LÃLBàò\àôX\€€éLÃLHHŸ[ôX\€€çéÇàûH¬àYà
X›\úô[ùLÃLJ
JHô]\õê][ò⁄àûH¬àõ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€Jîì’P’UëW“Së—ëó’”‘í—TóŒLÃLHãàõZ[ùIZ[ù‹⁄][€íYI‹⁄][€íYŸ[ô\ò][€èIŸ[ô\ò][€éLÃLHöYŸŸ\ê]IöYŸŸ\ê]LÃLHà
¬àú]Y]YY]I]Y]YY]LÃLH€‹öŸ\ê]I€‹öŸ\ê]LÃLHäBàHÿ]⁄
Œàõ›ÿXõJHﬂBàò[[ù[ùLÃLHHõY⁄LÃLKú€ò\⁄›

BàÀ»ŸY\H^\›[ô»X\öŸ]€€ùòYX›[€à]Y\›[€ãà]¬àÀ»]öY[òŸHõ›»ÿ\úöY\»]»›€à€ÿ⁄»[ôÿ[õõ›ôH[à€àÀ»ôKX€€\ŸHöXŸHô\›[\YûH\»ô]ûKÇàù[àÿ]\›õ‹TôYù\ŸYLÃLJ[ù[ùàõ›X›]ôQ^][ôŸôéLÃLKí[ù[ù
Nàõ€€X[à¬àò[ôYù\ŸYHÿ]\›õ‹P€€ùòYX›YÃéJÀ[ù[ùõX\öÀúöXŸK[ù[ùùöYŸŸ\ê]\Àà[ù[ùõX\öÀõÿúŸ\ùôY]\À[ù[ùõX\öÀú€›\òŸJH»õY⁄LÃLKú€ò\⁄›

KõX\ö»Bàõ€Ÿê]LÃLHHﬁ\›[Kò›\úô[ù[YSZ[\ 
BàYà
ôYù\ŸY
H¬à›]€€YNLÃLHHê’TîëSï”PTí◊–””ïêQP’QÇàûH»€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ë^]›YŸU[Z[ôÕŒÕãõõ›T]Y]YPÿ]\ŸN Z[ùê–UT’ì‘W”PTí◊–””ïêQP’QäHHÿ]⁄
Œàõ›ÿXõJHﬂBàBàô]\õàôYù\ŸYàBàò[ÿ]\›õ‹P⁄X⁄ŸYLÃLHH[ù[ùLÃLKö⁄[ôOH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]îõ›X›]ôQ^]ÿ⁄Y[\ççLïöYŸŸ\í⁄[ôê–UT’ì‘BàYà
ÿ]\›õ‹P⁄X⁄ŸYLÃLH	âàÿ]\›õ‹TôYù\ŸYLÃLJ[ù[ùLÃLJJHô]\õê][ò⁄àõ€Ÿê]LÃLHHﬁ\›[Kò›\úô[ù[YSZ[\ 
Bàò[ÿ[]LÃLHHÿ[]X[òYŸ\ãôŸ]ÿ[]

Bàò[ò[[òŸNLÃLHH›]\ÀôŸ]YôôX›]ôPò[[òŸJ\\ì[ŸJBàÀ»H’‘X^H]ôHôX€€YH–UT’ì‘H⁄[H\»€‹öŸ\àÿ\¬àÀ»ô\\ö[ôÀàŸ[X›Hô\]Y\›[ù[ù]€ZXÿ[H€õHYù\ÇàÀ»]»›€à›X\ôò[ãà\ôH\ôH€õH€»õ›X›]ôH]ô[ŒÇàÀ»\»\ôõ‹õ\»][‹›”ëHÿ]\›õ‹Hõ€Ÿã⁄]õ»€‹Çàò[ôXYNLÃLHHõY⁄LÃLKúôXYQõ‹îô\]Y\›
ÿ]\›õ‹P⁄X⁄ŸYLÃLJHŒàù[à¬àYà
X›\úô[ùLÃLJ
Hÿ]\›õ‹TôYù\ŸYLÃLJõY⁄LÃLKú€ò\⁄›

JJHô]\õê][ò⁄àõY⁄LÃLKúôXYQõ‹îô\]Y\›
ÿ]\›õ‹P⁄X⁄ŸYHùYJHŒàô]\õê][ò⁄àBàô\]Y\›[ù[ù]MM»HôXYNLÃLKùöYŸŸ\ê]\¬àôX\€€éLÃLHHîì’P’UëW—VU…‹ôXYNLÃLKö⁄[ôWÕçL‘íT“–”–“»ÇàÀ»⁄X⁄»YÿZ[àYù\àõ›öY\ã›ÿ[]€‹öÀàô\]Y\›Ÿ[	‹¬àÀ»Yò][\ô›[Y[ù€›[›\ù⁄\ŸHÿ\\ôHH]\àôKY[ùûKÇàYà
X›\úô[ùLÃLJ
JHô]\õê][ò⁄àô\]Y\›]LÃLHHﬁ\›[Kò›\úô[ù[YSZ[\ 
BàûH¬àõ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€Jîì’P’UëW“Së—ëó‘ëTUQT’ŒLÃLHãàõZ[ùIZ[ù‹⁄][€íYI‹⁄][€íYŸ[ô\ò][€èIŸ[ô\ò][€éLÃLHôX\€€èIôX\€€éLÃLHà
¬àùöYŸŸ\ê]I‹ôXYNLÃLKùöYŸŸ\ê]\ﬂH]Y]YY]I]Y]YY]LÃLH€‹öŸ\ê]I€‹öŸ\ê]LÃLHà
¬àúõ€Ÿê]Iõ€Ÿê]LÃLHô\]Y\›]Iô\]Y\›]LÃLHäBàHÿ]⁄
Œàõ›ÿXõJHﬂBà›]€€YNLÃLHH^X›]‹ãúô\]Y\›Ÿ[
ÀôX\€€éLÃLKÿ[]LÃLKò[[òŸNLÃLKà^X›Y›HõY⁄LÃLKõ›
Kù‘›ö[ô 
BàHÿ]⁄
àõ›ÿXõJH¬à›]€€YNLÃLHHëTîì‘ó…›öò]òP€\‹Àú⁄[\Sò[Y_HÇàûH¬à\[[ôRX[€€X›‹ãõXô[[ò îíT“◊–”–“◊‘ì’P’UëW—VU‘—S—Tîì‘óÕéàäBàõ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€JîíT“◊–”–“◊‘ì’P’UëW—VU‘—S—Tîì‘óÕéàãàõZ[ùIZ[ù‹⁄][€íYI‹⁄][€íYŸ[ô\ò][€èIŸ[ô\ò][€éLÃLHôX\€€èIôX\€€éLÃLH\úèI›õY\‹ÿYŸOÀùZŸJLå
_HäBàHÿ]⁄
Œàõ›ÿXõJHﬂBàHö[ò[H¬àõ›X›]ôR[ôŸôéLÃLKúô[X\ŸJõY⁄LÃLJBàò[ô]\õôY]LÃLHHﬁ\›[Kò›\úô[ù[YSZ[\ 
BàûH¬à€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ë^]›YŸU[Z[ôÕŒÕãö[ôŸôéLÃLJôX\€€éLÃLKà]Y]YY]LÃLK€‹öŸ\ê]LÃLKõ€Ÿê]LÃLKô\]Y\›]LÃLKô]\õôY]LÃLJBà^]]Y]MMÀúô\]Y\›
Z[ùŸ[ô\ò][€éLÃLK‹⁄][€íY\\ì[ŸKô\]Y\›[ù[ù]MMÀ]Y]YY]LÃLKà€‹öŸ\ê]LÃLKõ€Ÿê]LÃLKô\]Y\›]LÃLKô]\õôY]LÃLKôX\€€éLÃLK›]€€YNLÃLJBàõ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€Jîì’P’UëW“Së—ëóŒLÃLHãàõZ[ùIZ[ù‹⁄][€íYI‹⁄][€íYŸ[ô\ò][€èIŸ[ô\ò][€éLÃLH\\èI\\ì[ŸHôX\€€èIôX\€€éLÃLHà
¬àùöYŸŸ\ê]IŸõY⁄LÃLKú€ò\⁄›

KùöYŸŸ\ê]\ﬂH]Y]YY]I]Y]YY]LÃLH€‹öŸ\ê]I€‹öŸ\ê]LÃLHà
¬àúõ€Ÿê]Iõ€Ÿê]LÃLHô\]Y\›]Iô\]Y\›]LÃLHô]\õôY]Iô]\õôY]LÃLH›]€€YOI›]€€YNLÃLHäBàHÿ]⁄
Œàõ›ÿXõJHﬂBàBàBàÀ»H][ò⁄ÿ[òŸ[YôYõ‹ôH]»õŸH›\ù»]\›ô[X\ŸH›€ô\ú⁄\ÇàõÿéLÃLKö[ùõ⁄ŸS€ê€€\][€à»õ›X›]ôR[ôŸôéLÃLKúô[X\ŸJõY⁄LÃLJHBàHÿ]⁄
àõ›ÿXõJH¬àõ›X›]ôR[ôŸôéLÃLKúô[X\ŸJõY⁄LÃLJBàûH»\[[ôRX[€€X›‹ãõXô[[ò îì’P’UëW“Së—ëó—T‘U“—êRSQŒLÃLHäHHÿ]⁄
Œàõ›ÿXõJHﬂBàBàBÇàÀ»çKéKçå»8†%úõÿYÿ\›H›XÿŸ\‹Ÿù[K\ô\€€ôYò[òX⁄»öXŸH»]ô\ûBàÀ»›Xã]òY\à]X›X[H€»\»Z[ùàô]ö[›\€HûQò[òX⁄‘öXŸQ]BàÀ»€õH\]YÀõ\›öXŸK€»›Xã]òY\àõ›‹»
\‹à]X[]JH›[àÀ»⁄›ŸY∏†%›[H0≠»õ»]ôHôYYMõHàôXÿ]\ŸHZ\à\ã\‹⁄][€ÇàÀ»\›ŸY[îöXŸH»\›öXŸU\]S\»ô]ô\à€››X⁄Y]ô[à⁄[àö\ô^YBàÀ»‹à[\ôù[àYúô\⁄]KàXX⁄\]S]ôTöXŸH\»HõÀ[‹õ‹ÇàÀ»òY\ú»]€â›€HZ[ù€»]	‹»ÿYôH»ò[à›]õ[ôKÇàÀ¬àÀ»çKåçÃMÕH0©’W’Të‘P—W’W–T’‘íUT◊–W”PTíÀÇàÀ¬àÀ»çKåçéNNH]Y⁄H€€[òH‹[ã\‹⁄][€àX⁄»€‹»›[\àÀ»][›Qúô\⁄ô\‹—›X\ô⁄[à]€€[Z]»HX\öÀôXÿ]\ŸHH^]ôYY\›¬àÀ»ì’ëSêSê—Kõ›Àõ\›öXŸKàçKåçÃLõ›[ôHÿ[YH€H[àBàÀ»‹õ‹‹ÀX\‹Ÿ]õ›]\à[ô›[\Y]€À[ô]»›€à€€[Y[ùÿ^\»BàÀ»éNNHö^ò€›ô\ôY€ôHŸàH€»XŸ\»H\‹ö]\»HX\öÀàÇàÀ¬àÀ»\ôHŸ\ôHôYKàûQò[òX⁄‘öXŸQ]H\»H^]ôYY	‹»’”àYXÿ]YàÀ»€€[òHôYúô\⁄8†%H€‹õ›][ôHÿ[õ€öXÿ[^]⁄Ÿ[î€ò\⁄›çLLà][ò⁄\¬àÀ»õ‹àôX⁄\Ÿ[HH‹⁄][€ú»]ù\›€›[ùY\»[õX\öŸY8†%[ô[õ›\ÇàÀ»Ÿà]»›XÿŸ\‹»úò[ò⁄\»‹ö]HÀõ\›öXŸH[ô›[\õ›[ôÀÇàÀ¬àÀ»]€‹Ÿ\»H€‹]ÿ[àô]ô\à‹[éÇàÀ¬àÀ»ôYúô\⁄ôYYYççLHHããà\õ›ô[ò[òŸQúô\⁄ççLHOàùYBàÀ»Oà][ò⁄ûQò[òX⁄‘öXŸQ]JZ[ù BàÀ»OàHõ›öY\à[ú›Ÿ\úÀÀõ\›öXŸH\»€€[Z]Yô]\õú»ùYBàÀ»Oàõ›[ô»\»‹ö][à»H›X\ôH^]ôYY€€ú›[¬àÀ»Oàõ›ô[ò[òŸQúô\⁄ççLH\»›[ò[ŸH€àHô^X⁄¬àÀ»OàôYúô\⁄ôYYYççLH\»ùYHYÿZ[ãõ‹ô]ô\ãÇàÀ¬àÀ»H‹⁄][€à\»öXŸY[ôH^][ô⁄[ôHÿ[õõ›ŸYH]]\»öXŸYàÀ»€»Z\‹⁄[ô”X\ö—^]ô]ÕéÕHŸY\»Yô\úö[ôÀ›[TöXŸQ^]›X\ôŸY\¬àÀ»ô]\õö[ô»ôYúô\⁄⁄€€õ◊›\õZ[ò[Hò\⁄\»›^\»[à‹[ê€‹›[ôBàÀ»ÿ\⁄ô]ô\à€€Y\»òX⁄Àà‹\ò]‹àKåçÃMÕàZ\‹⁄[ô”X\öœLÃ»ŸàÃà‹[ãàÀ»’SW‘íP—W—VU—QëTîëQÕéçOLåKÿ\⁄ÀååMàYÿZ[ú›‹[ê€‹›éMÃãàÀ»Sî’QëíP“QSï‘””LLëS’◊”RSó”ì’S”êSNNàù[ôY[ùöY\»Ÿ\ôHôZ[ô¬àÀ»ôYù\ŸYõ‹àÿ[ùŸàÿ\⁄][ô^]XõH[ùô[ù‹ûHÿ\»⁄][ô»€ãÇàÀ¬àÀ»\»\»H”ëHù[ò›[€à[õ›\à€€[Z]úò[ò⁄\»[ôXYHÿ[[ô]ô\ûBàÀ»ÿ[\à\»H]ôHëT’õ›öY\àô\H
ö\ô^YH›ô\ùöY]ÀH^ÿ‹ôY[ô\ÇàÀ»⁄Ÿ[ãXYô\‹»[ô⁄[ùö\ô^YS‹òX€KH[\ôù[àúõ€ù[ô
H8†%ô\öYöYYàÀ»ûH‹ô\õ›\àÿ[⁄]\Àõ»ﬁ[ù]X»‹à\ö]ôYöXŸHôXX⁄\»\ôKà€¬àÀ»H›[\ô[€ô‹»\ôK⁄\ôHHX\ö»‹ö]H[ô]»õ›ô[ò[òŸHÿ[àõ¬àÀ»€ôŸ\àôHŸ\\ò]YûHHöYùúò[ò⁄€€Y[€ôHY»]\ãÇàÀ¬àÀ»õ›ô[ò[òŸT€›\òŸMÃMÕX\»ëTURTëQò]\à[àYò][Yõ‹à]^X›àÀ»ôX\€€éàHù]\ôHÿ[\à]\››]H⁄\ôH]»ù[Xô\àÿ[YHúõ€K[ôBàÀ»ÿ[\à€[ô»HTíUëQöXŸH]\›õ›ôXX⁄\»ù[ò›[€à][ÇàÀ»õ›[ô»Xõ›]^]ô\⁄€»‹àõ›X›]ôHŸ⁄X»⁄[ôŸ\»\ôH8†%\¬àÀ»€õH]»H^][ô⁄[ôHŸYHX\ö‹»]\»[ôXYHôZ[ô»⁄]ô[ãÇàö]ò]Hù[àúõÿYÿ\›ò[òX⁄‘öXŸJZ[ùà›ö[ôÀöXŸU\Ÿà›XõKõ›ô[ò[òŸT€›\òŸMÃMÕNà›ö[ô H¬àYà
öXŸU\ŸH
Hô]\õÇàûH¬à€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]î][›Qúô\⁄ô\‹—›X\ôçLãõõ›JàZ[ùHZ[ùàöXŸU\ŸHöXŸU\Ÿà€›\òŸHH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]î][›Qúô\⁄ô\‹—›X\ôçLãîõ›ô[ò[òŸKîëT’”UëKà
Bà\[[ôRX[€€X›‹ãõXô[[ò ëVU—êSêP“◊”PTí◊‘’STQÕÃMÕW…õ›ô[ò[òŸT€›\òŸMÃMÕHäBàHÿ]⁄
Œàõ›ÿXõJHﬂBàûH»€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî]X[]UòY\êRKù\]S]ôTöXŸJZ[ùöXŸU\Ÿ
HHÿ]⁄
Œàõ›ÿXõJHﬂBàûH»€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêõYP⁄\òY\êRKù\]S]ôTöXŸJZ[ùöXŸU\Ÿ
HHÿ]⁄
Œàõ›ÿXõJHﬂBàûH»€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKù\]S]ôTöXŸJZ[ùöXŸU\Ÿ
HHÿ]⁄
Œàõ›ÿXõJHﬂBàûH»€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKù\]S]ôTöXŸJZ[ùöXŸU\Ÿ
HHÿ]⁄
Œàõ›ÿXõJHﬂBàÀ»ÿ\⁄Ÿ[ô\ò][€êRH»X[ö\[]YòY\êRH»⁄]€⁄[ë^ô\‹»€â›àÀ»^‹ŸH\]S]ôTöXŸH8†%^H\ö]ôH\›ŸY[îöXŸH[ú⁄YH⁄X⁄—^]ÇàBÇàÀ»çKéKççà8†%VU–QëUHëU[\ãÇàÀ»çKéKçç»8†%^[ôYúõ€HH⁄[\HLå	H\ôYõ€‹ã[€õH⁄X⁄»»Hù[àÀ»[Yÿ][€à»XX⁄Y[YH›Xã]òY\â‹»ÿ[õ€öXÿ[⁄X⁄—^]

H⁄]BàÀ»úô\⁄K\ôYúô\⁄Yò[òX⁄»öXŸKà\»YX[ú»òZ[^]ÀõŸö]Yõ€‹ÇàÀ»ÿ⁄‹À\ùX[]ZŸHù[ô‹ÀùY»]X›[€àSëH\ôYõ€‹à”[ö\ôBàÀ»€àﬁX€\»⁄\ôHHö[X\ûH^ÿ‹ôY[ô\àôYY\»›€à[ôàÀ»õÿŸ\‹’⁄Ÿ[êﬁX€H€›[›\ù⁄\ŸHô]\õàX\õKà€›ô\ú»⁄]€⁄[ïòY\êRBàÀ»[ô[€€ú⁄›òY\êRH
HY[YH[ô\ KàHö[ò[\ôYõ€‹àò[òX⁄»ù[ú¬àÀ»YàôZ]\à›Xã]òY\à\»H‹⁄][€àôY⁄\›\ôY
‹ú[ôYÀú‹⁄][€äKÇà äÇà
àçKéKççŒ8†%[ö]ô\úÿ[”ÿYô]K[ô]›ŸY\Çà
Çà
àù[ú»€òŸH\àõ›€‹X⁄»X‹õ‹‹»S‹[à‹⁄][€úÀ[ùõ⁄⁄[ô¬à
àù[ëò[òX⁄‘ÿYô]Q^]

Hõ‹àXX⁄àH[Yÿ]Hù[ò›[€à\»[ôXYBà
àY[\›[ù
öY\»[ôH⁄X⁄—^]YàH⁄Ÿ[à\»ôY⁄\›\ôY⁄]à
à⁄]€⁄[ïòY\êRK”[€€ú⁄›òY\êRKò[»òX⁄»»HLå	H\ôõ€‹Çà
àõ‹à‹ú[ú»⁄‹ŸHòY[ô”[ŸHY»\»ù[Ÿ[\JKàH›ŸY\^\›¬à
à‹X⁄YöXÿ[H»ô\ÿ›YH‹⁄][€ú»]H[ôK\‹X⁄YöX»^]úò[ò⁄\¬à
à[àõÿŸ\‹’⁄Ÿ[êﬁX€H
⁄X⁄õ›ô\]Z\ôHH‹[]YòY[ô”[ŸBà
àöY[
H⁄[[ùH⁄⁄\8†%‹\ò]‹àÿ‹ôY[ú⁄›[àçKéKççÕ»⁄›ŸYö]ôBà
à\\à‹⁄][€ú»⁄][ô»LN\òŸ[ùYŸH⁄[ù»\›H€€ôöY›\ôYà
àLå	H”ôXÿ]\ŸHŸà\»ÿ\Çà
Çà
àŸ\\»HŸ\\ò]H‹[]ô[Y]Ÿ
õ›[õ[ôY[ù»õ›€‹
H€¬à
àHû]X€ŸH]ô\»[à]»›€à€›[ôô]ô\àôX][ú»õ›€‹	‹¬à
àïìHç–àY]Ÿ\⁄^ôHùYŸ]àô]\õú»[[YYX][HYàHõ›\¬à
àõ›ù[õö[ôÀÇà
ã¬à äÇà
àçKåççà0©–»8†%’—QTTëPQSëKÇà
Çà
àHçH€ò\⁄›⁄›ŸYX^õ›ﬁX€\»ŸàçãNNHŸX€€ôÀàõ€›à
àÿ]\ŸNà\»€‹ò[àH\ã\‹⁄][€àõ›öY\ãRK”»ÿ[à
à
ù[ëò[òX⁄‘ÿYô]Q^]8°§à^X›]‹ãôŸ]X›X[öXŸTXõXÿ
Bà
àﬁ[ò⁄õ€õ›\€H›ô\àS‹[à‹⁄][€úÀà⁄]M»‹⁄][€ú»[Çà
àHôY⁄\›ûH[ôõ›öY\ú»Y‹òYY
ö\ô^YHK[]\»éKà
à^ÿ‹ôY[ô\à^
KXX⁄]ò[€›[ù\õàMKLå»€àô]€‹ö¬à
à[Y[›]»[ôH⁄€H›ŸY\›\‹[ôYHõ›€‹Çà
Çà
à\ôX›]ôNàö[ô]öYX[^]]ò[X][€éàçL\»à
\ã\‹¬à
àXY[ôH[ôõ‹òŸYûH⁄‹ùX⁄\ò›Z][ô»»Hô^‹⁄][€àYÇà
àHô]ö[›\»€ôH›ô\úò[äH[ôô[ù\ôH[ö]ô\úÿ[”›ŸY\Çà
àÃ\À\ô[Y\ôŸ[òﬁH›ŸY\XY[ôNàL\»ãÇà
Çà
à\»ÿ[X€ÿ⁄»›X\ô\Y\»H›ŸY\ùYŸ]àYù\àXX⁄à
à‹⁄][€ãYà[\ŸYèHTë—PQSëW”T»ŸHQëTàBà
àô[XZ[ô\à[ô€€ù[ùYH€àHô^ﬁX€Kàõ»‹⁄][€à]ô\Çà
à›\‹[ô»Hõ›€‹\›HXY[ôKÇà
ã¬à äàçKåçÃçÃH8†%Z[ù»⁄‹ŸH[ö]ô\úÿ[T”]ò[X][€à\»\‹]⁄Y[ôõ›Y]ô]\õôYà
ã¬àö]ò]Hò[[ö]ô\úÿ[€[ëõY⁄ÃçÃNà]]XõTŸ]›ö[ôœàHò]òKù][ò€€ò›\úô[ùê€€ò›\úô[ù\⁄X\õô]“Ÿ^TŸ]

BÇàö]ò]Hù[àù[ï[ö]ô\úÿ[€ÿYô]Sô]›ŸY\
ŸôŒàõ›€€ôöYÀÿ[]à€€[òUÿ[] H¬àYà
\›]\Àúù[õö[ô Hô]\õÇàò[Të—PQSëW”T»HWÃàò[”—ï—PQSëW”T»H◊Ãàò[Tó‘‘“US”ó—ST—Q’–Tìó”T»HçLàò[›ŸY\›\ùY]Hﬁ\›[Kò›\úô[ù[YSZ[\ 
Bàò\à‹⁄][€ú‘ŸY[àHàò\à‹⁄][€ú—]ò[X]YHàò\à‹⁄][€ú—Yô\úôYHàûH¬àÀ»€ò\⁄›H⁄Ÿ[àX\€»ŸHô]ô\à]\ò]H⁄[H]]]]\¬àÀ»[ô\à\»
^X›]‹ãúô\]Y\›Ÿ[Ÿ]»\”‹[èYò[ŸH[àXŸJKÇàò[‹[î€ò\⁄›Hÿ[õ€öXÿ[^]⁄Ÿ[î€ò\⁄›çLLä
Bà‹⁄][€ú‘ŸY[àH‹[î€ò\⁄›ú⁄^ôBÇàYà
‹[î€ò\⁄›ö\—[\J
JHô]\õÇÇàõ‹à
»[à‹[î€ò\⁄›
H¬àò[[\ŸYHﬁ\›[Kò›\úô[ù[YSZ[\ 
HH›ŸY\›\ùY]àÀ»çKåççà0©–»8†%\ô›ŸY\XY[ôKàô^[€ô\ÀYô\ÇàÀ»[ô[XZ[ö[ô»‹⁄][€ú»»Hô^X⁄ÀÇàYà
[\ŸYèHTë—PQSëW”T H¬àò[ô[XZ[ö[ô»H‹[î€ò\⁄›ú⁄^ôHH‹⁄][€ú—]ò[X]Yà‹⁄][€ú—Yô\úôY
œHô[XZ[ö[ô¬àûH¬à\[[ôRX[€€X›‹ãõXô[[ò ïSíUëTî–S‘”‘’—QT“Të—PQSëWÕçàäBàõ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€JàïSíUëTî–S‘”‘’—QT“Të—PQSëWÕçàãàô[\ŸY\œI[\ŸY‹⁄][€ú‘ŸY[èI‹⁄][€ú‘ŸY[à‹⁄][€ú—]ò[X]YI‹⁄][€ú—]ò[X]YYô\úôYIô[XZ[ö[ô»ùYŸ]\œITë—PQSëW”T»ãà
BàHÿ]⁄
Œàõ›ÿXõJHﬂBàúôXZ¬àBàò[‹‘›\ùHﬁ\›[Kò›\úô[ù[YSZ[\ 
BàÀ»çKåçÃçÃH0©’W‘’—QT“S’W””‘—ì‘óÃÃé‘—P””ëÀÇàÀ¬àÀ»KåçÃçÃà^]›ŸY\»H›\ùY»€ôK€ôH›[ù[õö[ô»]àÀ»\›[ôYY€”\œLÃéççK⁄^VU–””‘ëSêU‘ó‘’SW‘ëT—UåBàÀ»ô[][ò⁄òX⁄€Ÿôú»8†%⁄[HH›X⁄…‹»›€àÿ\ÿ]YŸH
ÃçÃ
BàÀ»ôXYX^ÿ\Kç»»[ôò[ã[›]X^ÀåÀàH›[ÿ\»õ›BàÀ»öX⁄[ôŒ»]ÿ\»\»€‹ÿ[[ô»ù[ëò[òX⁄‘ÿYô]Q^][õ[ôKàÀ»⁄X⁄ÿ[»^X›]‹ãúô\]Y\›Ÿ[[õ[ôK€àHõ›€‹àÀ»ôXYàHçàXY[ôH\»⁄X⁄ŸYëU—QSà‹⁄][€úÀ€»€ôBàÀ»Ÿ[]ÿZ]»€àHÿ⁄»‹àHõ›öY\à€»]ô\ûH‹⁄][€ÇàÀ»ôZ[ô][ôH€‹]›€ú»HX\ùôX]ÇàÀ¬àÀ»XX⁄]ò[X][€à\»\‹]⁄Y»H[\›X»S»€€⁄]BàÀ»\ã[Z[ù[ãYõY⁄›X\ô€»H€›»Ÿ[[^\»€õH]»›€ÇàÀ»Z[ù[ôô]ô\àH›ŸY\HX\ùôX]‹àHô^›ŸY\ÇàÀ»H\ã\‹⁄][€à[Z[ô»\»YX\›\ôY[ú⁄YHH\‹]⁄YàÀ»€‹ö»€»SíUëTî–S‘”‘‘“US”ó‘”’◊Õçà›[ò[Y\»H€›¬àÀ»Z[ùà\\îŸ[	‹»›€à–T»€‹àô[XZ[ú»H\Xÿ]H›X\ôÇàò[Z[ùŸ^MÃçÃHHÀõZ[ùàYà
][ö]ô\úÿ[€[ëõY⁄ÃçÃKòY
Z[ùŸ^MÃçÃJJH¬àûH»\[[ôRX[€€X›‹ãõXô[[ò ïSíUëTî–S‘”—UêS‘““TQ“SëìQ“ÕÃçÃHäHHÿ]⁄
Œàõ›ÿXõJHﬂBàH[ŸH¬àÀ»çKåçŒH8†%\»T»[à^]]ò[X][€àŸàHÿ[õ€öXÿ[‹[é»]ÿ\¬àÀ»ô]ô\à€›[ùY€»ó”‘Só’“U’U—VU—UêSPUS”àòZ[Y[à[ûBàÀ»⁄[ô›»⁄\ôH€õHH[ö]ô\úÿ[”›ŸY\ò[ãàöY[X[ùX[ÀÇà€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ë^X›][€î‹[ôPXÿŸ\[òŸU⁄[ô›ÕççÀõ€ë^]]ò[X][€ä
Bàÿ€‹Kõ][ò⁄
\‹]⁄\úÀíS H¬àûH¬àù[ëò[òX⁄‘ÿYô]Q^]
ÀŸôÀÿ[]
BàHÿ]⁄
Nàõ›ÿXõJH¬à\úõ‹ìŸŸŸ\ãôXùY àêõ›Ÿ\ùöXŸHãàù[ö]ô\úÿ[”›ŸY\\úà	›Àúﬁ[Xõ€Nà	ŸKõY\‹ÿYŸ_HÇà
BàHö[ò[H¬à[ö]ô\úÿ[€[ëõY⁄ÃçÃKúô[[›ôJZ[ùŸ^MÃçÃJBàò[‹—[\ŸYHﬁ\›[Kò›\úô[ù[YSZ[\ 
HH‹‘›\ùàYà
‹—[\ŸYèHTó‘‘“US”ó—ST—Q’–Tìó”T H¬àûH¬à€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ë^]›ŸY\[Z[ôÕÃççõ€î€›‘‹⁄][€ä‹—[\ŸY
Bà\[[ôRX[€€X›‹ãõXô[[ò ïSíUëTî–S‘”‘‘“US”ó‘”’◊ÕçàäBàõ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€JàïSíUëTî–S‘”‘‘“US”ó‘”’◊ÕçàãàõZ[ùI›ÀõZ[ùùZŸJL
_Hﬁ[OI›Àúﬁ[Xõ€H‹—[\ŸY\œI‹—[\ŸY\‹]⁄Y]ùYHãà
BàHÿ]⁄
Œàõ›ÿXõJHﬂBàBàBàBàBà‹⁄][€ú—]ò[X]Y
 ¬àÀ»€ŸùXY[ôHYö\€‹ûH8†%›ŸY\\»›[ù[õö[ô»ù]\¬àÀ»õ›»›ô\àùYŸ]à€€ù[ùYHù]Ÿ»€»H‹\ò]‹àŸY\¬àÀ»Hõ›[ô\ûH]ô[ùÇàYà
[\ŸY[à”—ï—PQSëW”T»[ù[Të—PQSëW”T»	âÇà‹⁄][€ú—]ò[X]YOH‹⁄][€ú‘ŸY[à»äH¬àûH»\[[ôRX[€€X›‹ãõXô[[ò ïSíUëTî–S‘”‘’—QT‘”—ï—PQSëWÕçàäHHÿ]⁄
Œàõ›ÿXõJHﬂBàBàBàHÿ]⁄
Nàõ›ÿXõJH¬à\úõ‹ìŸŸŸ\ãùÿ\õäêõ›Ÿ\ùöXŸHãù[ö]ô\úÿ[”›ŸY\‹[]ô[à	ŸKõY\‹ÿYŸ_HäBàHö[ò[H¬àò[›[Hﬁ\›[Kò›\úô[ù[YSZ[\ 
HH›ŸY\›\ùY]àÀ»çKåçÃçç8†%H\ò][€àôXX⁄\»Hô\‹ùõ›€õHHõ‹ô[ú⁄X»ŸÀÇàûH»€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ë^]›ŸY\[Z[ôÕÃççõ€î›ŸY\
›[‹⁄][€ú‘ŸY[ã‹⁄][€ú—]ò[X]Y‹⁄][€ú—Yô\úôY
HHÿ]⁄
Œàõ›ÿXõJHﬂBàûH¬àõ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€JàïSíUëTî–S‘”‘’—QT‘’SSPTñWÕçàãàô[\ŸY\œI›[‹⁄][€ú‘ŸY[èI‹⁄][€ú‘ŸY[à‹⁄][€ú—]ò[X]YI‹⁄][€ú—]ò[X]Y‹⁄][€ú—Yô\úôYI‹⁄][€ú—Yô\úôY\ôXY[ôS\œITë—PQSëW”T»ãà
BàHÿ]⁄
Œàõ›ÿXõJHﬂBàBàBÇàö]ò]Hù[à‹X⁄X[\›€‹ŸP€€ôö\õYYLåJZ[ùà›ö[ôÀ›àZ\è›ö[ôÀõ€€X[èäNàõ€€X[à¬àò[HûH»€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]êÿ[õ€öXÿ[‹⁄][€ê]]‹ö]MçKôŸ]‹⁄][€ä›ôö\ú›
HBàÿ]⁄
Œàõ›ÿXõJH»ù[BàYà
X€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]êÿ[õ€öXÿ[ZT‹⁄][€îõ⁄ôX›[€ççéãò€€ôö\õYY€‹ŸY›LåJ›ôö\ú›Z[ù›úŸX€€ô
JHô]\õàò[ŸBàô]\õà‹X⁄X[\›€‹ŸTõ⁄ôX›[€çŒNõX^P€‹ŸJZ[ù›úŸX€€ôHKõ‹[ôY]\ BàBÇà äà^‹›\ôH[ôXZ»›]H\ôHŸ^YYûHZ[ù€»[õ›\à‹[à››[›€ú»[Kà
ã¬àö]ò]Hù[àô[X\ŸT⁄\ôY‹X⁄X[\›LåJZ[ùà›ö[ô H¬àò[›[›€ôYHûH¬à€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]êÿ[õ€öXÿ[‹⁄][€ê]]‹ö]MçKõ‹[î‹⁄][€ú 
Kò[ûH¬à]õZ[ùOHZ[ù	âà]úô[XZ[ö[ô‘]Tò]Àú⁄Y€ù[J
HààH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]êÿ[õ€öXÿ[‹⁄][€ê]]‹ö]MçKúõ›X›]ôR[ùô[ù‹ûMŒ õ]ôHäKò[ûH¬à]õZ[ùOHZ[ù	âà]úô[XZ[ö[ô‘]Tò]Àú⁄Y€ù[J
HààBàHÿ]⁄
Œàõ›ÿXõJH»ùYHBàYà
\›[›€ôY
H€€KõYôXﬁX€Xõ›ùåÀïå—[ô⁄[ôSX[òYŸ\ãõ€î‹⁄][€ê€‹ŸY
Z[ù
BàBÇÇà äÇà
àçKåéL0©–W”SëW‘‘“US”ó“—QT◊“U◊”SëW—VU8†%éHõ›àåçàX[ù[
S””î“’]ôK	⁄»ÿ\
Nàõ›Y⁄[ôàZ[à]\Çà
à€€]LŒ	HûHêSêP“◊”‘îSó“Të—ì”‘ãàHúô\⁄[\ôù[à€⁄[à⁄]õ»^ÿ‹ôY[ô\àZ\àZŸ\»õÿŸ\‹’⁄Ÿ[êﬁX€I‹¬à
àõÀ\öXŸHúò[ò⁄›òZY⁄»ù[ëò[òX⁄‘ÿYô]Q^]⁄X⁄[Yÿ]\»€õH»H[ôHòY\à][ôXYH€»HZ[ù¬à
àHô\›\ùôX€›ô\ûH]ôK\ôY⁄\›\ú»H[ôK]YŸŸY‹⁄][€à]ôY[ú⁄YHH[ôI‹»^]úò[ò⁄]úò[ò⁄ô]ô\Çà
àôXX⁄Y€»H‹⁄][€àY€õHH[ö]ô\úÿ[Lå	Hõ€‹ãàHôX€›ô\öY\»\ôH€ôH[\àXX⁄õ›Àÿ[Yúõ€HBà
à[ôH^]úò[ò⁄^X›H\»ôYõ‹ôH[ôúõ€HHò[òX⁄»õ‹àH‹⁄][€àYŸŸY⁄]][ôKÇà
ã¬àö]ò]Hù[àY‹[€€ú⁄›L
Œà⁄Ÿ[î›]KŸôŒàõ›€€ôöY H¬àò[[ùûNLÃåH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ìò]]ôQ[ùûTõ⁄ôX›[€éLÃåúôXY
 OÀùZŸRYà»]ò€€ôö\õYYHŒàô]\õÇàò[\“\‘ôX[‹⁄][€àHÀú‹⁄][€ãö\”‹[àà
Àú‹⁄][€ãú]U⁄Ÿ[ààå	âàÀú‹⁄][€ãú[ô[ô’ô\öYûJBàYà
X€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKö\‘‹⁄][€äÀõZ[ù
Bà	âà\“\‘ôX[‹⁄][€à	âàô\]Z\ôSõ›ù[
[ùûNLÃåô[ùûTöXŸU\Ÿ
Hà
H¬àò[ò]”[ŸHHÀú‹⁄][€ãùòY[ô”[ŸHŒàìS””î“’”‘êíUSÇàò[‹XŸS[ŸHHûH¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKî‹XŸS[ŸKùò[YSŸäàò]”[ŸKúô[[›ôTôYö^
ìS””î“’»äJBàHÿ]⁄
Œà^Ÿ\[€äH»€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKî‹XŸS[ŸKì‘êíUSBàÀ»çKéKçéM»8†%ô\›‹ôHXZ»[ôY⁄]ÿ]\à€»XZ—ò]Ÿ›€ìÿ⁄»[ôàÀ»òZ[[ô‘›‹\ôH€‹úôX›HôKX\õYYYù\àô\›\ùàô]ö[›\€H\ŸBàÀ»Yò][Y»åŸ[ùûTöXŸK\ÿ\õZ[ô»SõŸö]õ›X›[€àõ‹ÇàÀ»ôX€›ô\ôY‹⁄][€úÀàH⁄Ÿ[à]XZŸY
ÃLÕ	H[ôÿ\»ôK\ôY⁄\›\ôYàÀ»]XZœL	H€›[[\[Hÿ^H»	H⁄]õ»ÿ⁄»ö\ö[ôÀÇàò[ôX€›ô\ôY»HÀú‹⁄][€ãöY⁄\›öXŸKùZŸRYà»]àô\]Z\ôSõ›ù[
[ùûNLÃåô[ùûTöXŸU\Ÿ
HBàŒàô\]Z\ôSõ›ù[
[ùûNLÃåô[ùûTöXŸU\Ÿ
BàÀ»çKåéMçH›\\úŸY\»[\‹ù[ô»H⁄\ôYX€€õ€ZX»XZ»[ù»Hò]]ôHò]À\öXŸH›€ô\ãÇàò[ôX€›ô\ôYXZ»H‹⁄][€î\ú⁄\›[òŸKõò]]ôTXZŒMçJô\]Z\ôSõ›ù[
[ùûNLÃåô[ùûTöXŸU\Ÿ
KôX€›ô\ôY Bàò[€›H‹XŸS[ŸKòò\ŸT”õ]»Yà
]èH
HLMKå[ŸH]ò€Ÿ\òŸP]X\›
LMKå
HBàò[ôX€›ô\ôYòZ[HYà
ôX€›ô\ôY»àô\]Z\ôSõ›ù[
[ùûNLÃåô[ùûTöXŸU\Ÿ
JH¬àò[[ò[ZX’òZ[H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀëõZYX\õö[ô–RKôõZYòZ[›
ôX€›ô\ôYXZ BàôX€›ô\ôY»
à
KåH[ò[ZX’òZ[»Lå
BàH[ŸH¬àô\]Z\ôSõ›ù[
[ùûNLÃåô[ùûTöXŸU\Ÿ
H
à
KåH€›[ãõX]òXú €›
H»Lå
BàBà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKòY‹⁄][€äà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKì[€€ú⁄›‹⁄][€äàZ[ùHÀõZ[ùﬁ[Xõ€HÀúﬁ[Xõ€à[ùûTöXŸHHô\]Z\ôSõ›ù[
[ùûNLÃåô[ùûTöXŸU\Ÿ
Kà[ùûT€€Hô\]Z\ôSõ›ù[
[ùûNLÃåúô[XZ[ö[ô–€‹›€€
Kà[ùûU[YHH[ùûNLÃåô[ùûU[YS\ÀàX\öŸ]ÿ\\ŸH[ùûNLÃåôX⁄\⁄[€ìX\öŸ]ÿ\\ŸŒà›XõKìòSãà\]ZY]U\ŸH[ùûNLÃåôX⁄\⁄[€ì\]ZY]U\ŸŒà›XõKìòSãà[ùûTÿ€‹ôHH[ùûNLÃåôX⁄\⁄[€îÿ€‹ôHŒà›XõKìòSãàZŸTõŸö]›H‹XŸS[ŸKòò\ŸUà›‹‹‹‘›H€›à‹XŸS[ŸHH‹XŸS[ŸKà\‘\\ì[ŸHH[ùûNLÃåö\‘\\ãà[ùûPù^Tô\‹›\ôT›H[ùûNLÃåõÿúŸ\ùò][€äòù^Tò][»äKà[ùûPYŸSZ[ù]\»H[ùûNLÃåõÿúŸ\ùò][€äù⁄Ÿ[êYŸHäKà[ùûR€\ê€›[ùH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ìò]]ôQ[ùûP€€ù^LÃåö€\ê€›[ù
[ùûNLÃå
Kà[ùûU‹€\î›H[ùûNLÃåõÿúŸ\ùò][€äö€\ê€€ò»äKà[ùûTùYÿ⁄X⁄‘ÿ€‹ôHH[ùûNLÃåõÿúŸ\ùò][€äúùYÿ⁄X⁄»äKà[ùûR€\ë‹õ››ò]HH[ùûNLÃåõÿúŸ\ùò][€äö€\ë‹õ››äKà[ùûUõ€[YU\ŸH[ùûNLÃåõÿúŸ\ùò][€äùõ€[YLç\ŸäKà[ùûQ[XQò[î›]HH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]êY\]ôQ[ùûU⁄]ô\‹ŒLçÀô[XSò[YNLç [ùûNLÃåõÿúŸ\ùò][€äô[XQò[àäJKà[ùûP€€ù^LÃåH[ùûNLÃåàXZ‘õ›HôX€›ô\ôYXZÀàY⁄ÿ]\ìX\ö»HôX€›ô\ôYÀàòZ[[ô‘›‹HôX€›ô\ôYòZ[à
Bà
BàYŸ º'„&H”S””î“’ëP”’ëTñWH	›Àúﬁ[Xõ€H[ŸOIò]”[ŸH[ùûOI‹ô\]Z\ôSõ›ù[
[ùûNLÃåô[ùûTöXŸU\Ÿ
_HXZœJ…‹ôX€›ô\ôYXZÀù“[ù

_IHœI»âKéàãôõ‹õX]
ôX€›ô\ôY _HãÀõZ[ù
BàBÇàBÇà äàçKåéL8†%H⁄]€⁄[à[ôI‹»ô\›\ùôX€›ô\ûH
ŸYHÿY‹[€€ú⁄›LJKà
ã¬àö]ò]Hù[àY‹⁄]€⁄[éL
Œà⁄Ÿ[î›]JH¬àò[[ùûNLÃåH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ìò]]ôQ[ùûTõ⁄ôX›[€éLÃåúôXY
 OÀùZŸRYà»]ò€€ôö\õYYHŒàô]\õÇàò[ÿ“\‘ôX[‹⁄][€àHÀú‹⁄][€ãö\”‹[àà
Àú‹⁄][€ãú]U⁄Ÿ[ààå	âàÀú‹⁄][€ãú[ô[ô’ô\öYûJBàYà
X€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKö\‘‹⁄][€äÀõZ[ù
H	âàÿ“\‘ôX[‹⁄][€äH¬àò[ôX’H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKôŸ]õZYZŸTõŸö]

Bàò[ôX‘€H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKôŸ]õZY›‹‹‹ 
BàÀ»çKéKçéM»8†%ô\›‹ôHXZÀ“À›òZ[[ô‘›‹€»[õŸö]ÿ⁄‹»ôKX\õHYù\àô\›\ùÇàÀ»⁄]›]\ÀH⁄]€⁄[à‹⁄][€à]XZŸY
ÃÃ	H€›[ôK\ôY⁄\›\ÇàÀ»⁄]XZœLå[ôSõ›X›[€à\ÿ\õYY8†%ÿ[YHõ€›ÿ]\ŸH\»[€€ú⁄›ö^Çàò[ÿ‘ôX€›ô\ôY»HÀú‹⁄][€ãöY⁄\›öXŸKùZŸRYà»]àô\]Z\ôSõ›ù[
[ùûNLÃåô[ùûTöXŸU\Ÿ
HBàŒàô\]Z\ôSõ›ù[
[ùûNLÃåô[ùûTöXŸU\Ÿ
BàÀ»çKåéMçH8†%ÿ[YHò]À\öXŸHô\›‹ôH€€ùòX›\»[€€ú⁄›[ô‹⁄][€î\ú⁄\›[òŸKÇàò[ÿ‘ôX€›ô\ôYXZ»H‹⁄][€î\ú⁄\›[òŸKõò]]ôTXZŒMçJô\]Z\ôSõ›ù[
[ùûNLÃåô[ùûTöXŸU\Ÿ
Kÿ‘ôX€›ô\ôY Bàò[ÿ‘ôX€›ô\ôYòZ[HYà
ÿ‘ôX€›ô\ôY»àô\]Z\ôSõ›ù[
[ùûNLÃåô[ùûTöXŸU\Ÿ
JH¬àò[[ò[ZX’òZ[H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀëõZYX\õö[ô–RKôõZYòZ[›
ÿ‘ôX€›ô\ôYXZ Bàÿ‘ôX€›ô\ôY»
à
KåH[ò[ZX’òZ[»Lå
BàH[ŸH¬àô\]Z\ôSõ›ù[
[ùûNLÃåô[ùûTöXŸU\Ÿ
H
à
KåH€›[ãõX]òXú ôX‘€
H»Lå
BàBà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKòY‹⁄][€äà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKî⁄]€⁄[î‹⁄][€äàZ[ùHÀõZ[ùàﬁ[Xõ€HÀúﬁ[Xõ€à[ùûTöXŸHHô\]Z\ôSõ›ù[
[ùûNLÃåô[ùûTöXŸU\Ÿ
Kà[ùûT€€Hô\]Z\ôSõ›ù[
[ùûNLÃåúô[XZ[ö[ô–€‹›€€
Kà[ùûU[YHH[ùûNLÃåô[ùûU[YS\ÀàX\öŸ]ÿ\\ŸH[ùûNLÃåôX⁄\⁄[€ìX\öŸ]ÿ\\ŸŒà›XõKìòSãà\]ZY]U\ŸH[ùûNLÃåôX⁄\⁄[€ì\]ZY]U\ŸŒà›XõKìòSãà\‘\\àH[ùûNLÃåö\‘\\ãà[ùûP€€ù^LÃåH[ùûNLÃåàZŸTõŸö]›HôX’à›‹‹‹‘›HôX‘€à][ò⁄]õ‹õHH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKì][ò⁄]õ‹õKîST—ïSãàXZ‘õ›Hÿ‘ôX€›ô\ôYXZÀàY⁄ÿ]\ìX\ö»Hÿ‘ôX€›ô\ôYÀàòZ[[ô‘›‹Hÿ‘ôX€›ô\ôYòZ[à
Bà
Bà\úõ‹ìŸŸŸ\ãùÿ\õäêõ›Ÿ\ùöXŸHãàº'‰™H‘“U”“SàëP”’ëTñWH	›Àúﬁ[Xõ€HôK\ôY⁄\›\ôYà
¬àô[ùûOI‹ô\]Z\ôSõ›ù[
[ùûNLÃåô[ùûTöXŸU\Ÿ
_HI‹ôX’ù“[ù

_IH€I‹ôX‘€ù“[ù

_IHXZœJ…‹ÿ‘ôX€›ô\ôYXZÀù“[ù

_IHäBàBÇàBÇàö]ò]Hù[àù[ëò[òX⁄‘ÿYô]Q^]
Œà⁄Ÿ[î›]KŸôŒàõ›€€ôöYÀÿ[]à€€[òUÿ[] H¬àûH¬àò[öXŸHHûH»^X›]‹ãôŸ]X›X[öXŸTXõX  HHÿ]⁄
Œàõ›ÿXõJH»Àõ\›öXŸHBàYà
öXŸHHåÀú‹⁄][€ãô[ùûTöXŸHHå
Hô]\õÇàò[YôôX›]ôPò[[òŸHH›]\ÀôŸ]YôôX›]ôPò[[òŸJŸôÀú\\ì[ŸJBÇàÀ»çKéKççŒ8†%[Z]T—KëVUõ‹ô[ú⁄X»€»Hù[õô[€›[ù\ÇàÀ»VU[àH\[[ôHX[[\ö[ò[HôYõX›»ôX[]KÇàÀ»ö[‹à»\Àõ»€ŸH][û]⁄\ôH[àHõ›[Z]YàÀ»T—KëVU€»‹\ò]‹à[\»\ú]X[H⁄›ŸYVULàÀ»]ô[à⁄[àX[ûH‹⁄][€ú»Ÿ\ôHôZ[ô»]ò[X]Yõ‹à^]Çàò[‹õô\ôX›åŒH‹[îõÿ[ö]Kö[ú‹X›‹⁄][€äÀú‹⁄][€ãöXŸKêõ›Ÿ\ùöXŸKôò[òX⁄◊Ÿ^]‹\ŸWÕåŒ…›Àúﬁ[Xõ€K…›ÀõZ[ùùZŸJ
_Hã[Z]HùYJBàò[‹õHYà
‹õô\ôX›åŒõ⁄ H‹õô\ôX›åŒúõ›[ŸHåàûH¬àõ‹ô[ú⁄X”ŸŸŸ\ãú\ŸJàõ‹ô[ú⁄X”ŸŸŸ\ãîT—KëVU—–UKàÀúﬁ[Xõ€àúõI◊‹õù“[ù

_IH[ŸOI›Àú‹⁄][€ãùòY[ô”[ŸKùZŸRYà»]ö\”õ›õ[ö 
HHŒàìì”ëHüHÿœIÿ€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKö\‘‹⁄][€äÀõZ[ù
_H\œIÿ€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKö\‘‹⁄][€äÀõZ[ù
_HÇà
BàHÿ]⁄
Œàõ›ÿXõJHﬂBÇàÀ»çKåéL8†%H‹⁄][€àYŸŸY⁄]H[ôH\»]òX⁄»[ô\à][ôI‹»›€à^]ôYõ‹ôHH[ôH⁄X⁄¬àò[[ôUYŒLHÀú‹⁄][€ãùòY[ô”[ŸKõ‹ë[\J
Kù\\òÿ\ŸJ
BàYà
[ôUYŒLú›\ù’⁄]
ìS””î“’äJHûH»Y‹[€€ú⁄›L
ÀŸô HHÿ]⁄
Œàõ›ÿXõJHﬂBàYà
[ôUYŒLú›\ù’⁄]
î“U”“SàäJHûH»Y‹⁄]€⁄[éL
 HHÿ]⁄
Œàõ›ÿXõJHﬂBÇàÀ»8• 8• ⁄]€⁄[ïòY\êRH[Yÿ][€à8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• àYà
€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKö\‘‹⁄][€äÀõZ[ù
JH¬àò[⁄Y»H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKò⁄X⁄—^]
ÀõZ[ùöXŸK\‘\\àHÀú‹⁄][€ãö\‘\\î‹⁄][€äBàYà
⁄Y»OH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKë^]⁄Y€ò[í”
H¬à\úõ‹ìŸŸŸ\ãùÿ\õäêõ›Ÿ\ùöXŸHãàº'ÊË{Ó#»—êSêP“◊—VUV‘“U”“SóH	›Àúﬁ[Xõ€H⁄Y€ò[I⁄Y»öXŸOIöXŸH
^ÿ‹ôY[ô\à›€äHäBàYà
⁄Y»OH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKë^]⁄Y€ò[îTïPS’R—JH¬àò[\T\ùX[Lç»H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKú\ùX[õ⁄ôX›[€éLç  Bàò[\ùX[ôXŸZ\çMçàH^X›]‹ãúô\]Y\›\ùX[Ÿ[€€ôö\õYYçMçäà»HÀŸ[\òŸ[ùYŸHHåçKàôX\€€àHëêSêP“◊‘“U”“Só‘TïPS’R—Hãàÿ[]Hÿ[]ÿ[]ò[[òŸHHYôôX›]ôPò[[òŸKà€ê€€ôö\õYY€XŸNLç»H\T\ùX[LçÀà
BàYà
\\ùX[ôXŸZ\çMçãò\YY
H»ûH»\[[ôRX[€€X›‹ãõXô[[ò ìQSQW‘TïPS”ì’–TQQÕçMçó—êSêP“◊‘“U”“SàäHHÿ]⁄
Œàõ›ÿXõJHﬂN»ô]\õàBà€€KõYôXﬁX€Xõ›ô[ô⁄[ôKî‹⁄][€î\ú⁄\›[òŸKúÿ]ôT‹⁄][€ä HÀ»çKéKçÃBàH[ŸH¬àò[€‹⁄[ô”›LåHHÀú‹⁄][€ãõ]»]ú‹⁄][€íY»]ö\‘\\î‹⁄][€àBàò[òîÿ‘ô\›[H^X›]‹ãúô\]Y\›Ÿ[
à»HÀàôX\€€àHëêSêP“◊‘“U”“Só…‹⁄YÀõò[Y_Hãàÿ[]Hÿ[]ÿ[]€€HYôôX›]ôPò[[òŸKà
BàÀ»ô]Z[àH‹X⁄X[\›[ù[Hÿ\\ôYÿ[õ€öXÿ[›\»€‹ŸYÇàYà
òîÿ‘ô\›[úŸ]YLåJ
H	âà‹X⁄X[\›€‹ŸP€€ôö\õYYLåJÀõZ[ù€‹⁄[ô”›LåJJH¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKò€‹ŸT‹⁄][€äÀõZ[ùöXŸK⁄YÀ\‘\\àH€‹⁄[ô”›LåKúŸX€€ô
Bàô[X\ŸT⁄\ôY‹X⁄X[\›LåJÀõZ[ù
BàBàBàô]\õÇàBàBÇàÀ»8• 8• [€€ú⁄›òY\êRH[Yÿ][€à8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• àYà
€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKö\‘‹⁄][€äÀõZ[ù
JH¬àò[⁄Y»H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKò⁄X⁄—^]
ÀõZ[ùöXŸK\‘\\àHÀú‹⁄][€ãö\‘\\î‹⁄][€äBàYà
⁄Y»OH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKë^]⁄Y€ò[í”
H¬à\úõ‹ìŸŸŸ\ãùÿ\õäêõ›Ÿ\ùöXŸHãàº'ÊË{Ó#»—êSêP“◊—VUV”S””î“’H	›Àúﬁ[Xõ€H⁄Y€ò[I⁄Y»öXŸOIöXŸH
^ÿ‹ôY[ô\à›€äHäBàYà
⁄Y»OH€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKë^]⁄Y€ò[îTïPS’R—JH¬àò[\ùX[›H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKôŸ]\ùX[Ÿ[›
ÀõZ[ùÀú‹⁄][€ãö\‘\\î‹⁄][€äBàò[\T\ùX[Lç»H€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKú\ùX[õ⁄ôX›[€éLç  Bàò[\ùX[ôXŸZ\çMçàH^X›]‹ãúô\]Y\›\ùX[Ÿ[€€ôö\õYYçMçäà»HÀŸ[\òŸ[ùYŸHH\ùX[›àôX\€€àHëêSêP“◊”S””î“’‘TïPS’R—W… \ùX[›
àL
Kù“[ù

_T’ãàÿ[]Hÿ[]ÿ[]ò[[òŸHHYôôX›]ôPò[[òŸKà€ê€€ôö\õYY€XŸNLç»H\T\ùX[LçÀà
BàYà
\\ùX[ôXŸZ\çMçãò\YY
H»ûH»\[[ôRX[€€X›‹ãõXô[[ò ìQSQW‘TïPS”ì’–TQQÕçMçó—êSêP“◊”S””î“’äHHÿ]⁄
Œàõ›ÿXõJHﬂN»ô]\õàBà€€KõYôXﬁX€Xõ›ô[ô⁄[ôKî‹⁄][€î\ú⁄\›[òŸKúÿ]ôT‹⁄][€ä HÀ»çKéKçÃBàH[ŸH¬àò[€‹⁄[ô”›LåHHÀú‹⁄][€ãõ]»]ú‹⁄][€íY»]ö\‘\\î‹⁄][€àBàò[òì\‘ô\›[H^X›]‹ãúô\]Y\›Ÿ[
à»HÀàôX\€€àHëêSêP“◊”S””î“’…‹⁄YÀõò[Y_Hãàÿ[]Hÿ[]ÿ[]€€HYôôX›]ôPò[[òŸKà
BàÀ»ô]Z[àH‹X⁄X[\›[ù[Hÿ\\ôYÿ[õ€öXÿ[›\»€‹ŸYÇàYà
òì\‘ô\›[úŸ]YLåJ
H	âà‹X⁄X[\›€‹ŸP€€ôö\õYYLåJÀõZ[ù€‹⁄[ô”›LåJJH¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKò€‹ŸT‹⁄][€äÀõZ[ùöXŸK⁄YÀ\‘\\àH€‹⁄[ô”›LåKúŸX€€ô
Bàô[X\ŸT⁄\ôY‹X⁄X[\›LåJÀõZ[ù
BàBàBàô]\õÇàBàBÇàÀ»8• 8• \›\ô\€‹ù\ôYõ€‹à
‹ú[ôY‹⁄][€äH8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• àÀ»YàôZ]\à›Xã]òY\à\»\»Z[ùôY⁄\›\ôY
KôÀà›]BàÀ»ÿ\€â›ôZYò]YYù\àô\›\ù
K›[ö\ôHHÿ[õ€öXÿ[àÀ»Lå	HY[YH\ôYõ€‹à»›‹ÿ]\›õ‹X»õYYÇàò[õô\ôX›åŒH‹[îõÿ[ö]Kö[ú‹X›‹⁄][€äÀú‹⁄][€ãöXŸKêõ›Ÿ\ùöXŸKôò[òX⁄◊⁄\ôŸõ€‹óÕåŒ…›Àúﬁ[Xõ€K…›ÀõZ[ùùZŸJ
_Hã[Z]HùYJBàYà
\õô\ôX›åŒõ⁄ Hô]\õÇàò[õ›Hõô\ôX›åŒúõ›àYà
õ›HLåå
H¬àò[õ›”\»Hﬁ\›[Kò›\úô[ù[YSZ[\ 
Bàò[YŸS\»H
õ›”\»HÀú‹⁄][€ãô[ùûU[YJKò€Ÿ\òŸP]X\›

Bàò[\‘\\àHÀú‹⁄][€ãö\‘\\î‹⁄][€Çàò[\–ÿ[õ€öXÿ[[ôUY»HÀú‹⁄][€ãùòY[ô”[ŸKö\”õ›õ[ö 
H	âÇàÀú‹⁄][€ãùòY[ô”[ŸKù\\òÿ\ŸJ
HOHî’SëTëÇàò[\‘\ú⁄\›YHûH¬à€€KõYôXﬁX€Xõ›ô[ô⁄[ôKî‹⁄][€î\ú⁄\›[òŸKö\‘\ú⁄\›Y‹⁄][€äÀõZ[ù
BàHÿ]⁄
Œàõ›ÿXõJH»ò[ŸHBàò[€›\òŸP⁄[ôŸY[úôXò\ŸYH\‘\\à	âÇàÀú‹⁄][€ãô[ùûTöXŸT€›\òŸKö\”õ›õ[ö 
H	âÇàÀú‹⁄][€ãô[ùûTöXŸT€›\òŸHOHïSí”ì’”àà	âÇàÀõ\›öXŸT€›\òŸKö\”õ›õ[ö 
H	âÇàÀú‹⁄][€ãô[ùûTöXŸT€›\òŸHOHÀõ\›öXŸT€›\òŸH	âÇà]Àú‹⁄][€ãúöXŸPò\⁄\‘ô\ÿÿ[YÇàÀ»çKéKåLLH8†%⁄‹›\‹⁄][€à€€ùZ[õY[ùÇàÀ»Hò[òX⁄»‹ú[à\ôYõ€‹à\»HT’\ô\€‹ùÿYô]Hô]õ‹ÇàÀ»€‹ô\›‹ôY‹⁄][€ú»⁄]õ»[ôH›€ô\ãà]]\›õ›ö\ôH€ÇàÀ»úò[ô[ô]»TTàù^\»]]ôHù\›ôY[àõ›\õò[Y‹\ú⁄\›Yù]àÀ»]ôHõ›Y]ôY[àôKXY‹YûH›Xã]òY\àX›]ôHX\ÀàHLLàÀ»ô\‹ù⁄›ŸY»úô\⁄\\à‹⁄][€ú»õ‹òŸK\€€[àKM‹»⁄]àÀ»òZŸHLç	KããN…Hìà‹ŸHŸ\ôHXÿ€›[ù[ôÀ‹öXŸKXò\⁄\»⁄‹›ÀàÀ»õ›ôX[X\öŸ]‹‹Ÿ\Ààõ‹õX[[ôH^]»›[[ôõ‹òŸHBàÀ»[ò€€ô][€ò[LMIH›‹»\»›X\ô€õH›\ô\‹Ÿ\»H‹ú[ÇàÀ»ò[òX⁄»][ù[H‹⁄][€à\»€[õ›Y⁄»ôHù[H‹ú[ôYÇàYà
\‘\\à	âàYŸS\»åÃ
H¬àûH¬àõ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€Jàì‘îSó—êSêP“◊‘’TëT‘—Q—îëT“‘TTàãàúﬁ[Xõ€I›Àúﬁ[Xõ€HZ[ùI›ÀõZ[ùùZŸJL
_HõI‹õ›ù“[ù

_HYŸS\œIYŸS\»\ú⁄\›YI\‘\ú⁄\›Y[ŸOI›Àú‹⁄][€ãùòY[ô”[Ÿ_H‹òœI›Àú‹⁄][€ãô[ùûTöXŸT€›\òŸ_KOâ›Àõ\›öXŸT€›\òŸ_HÇà
BàHÿ]⁄
Œàõ›ÿXõJHﬂBàô]\õÇàBàYà
\‘\\à	âà\–ÿ[õ€öXÿ[[ôUY»	âà\‘\ú⁄\›Y	âàYŸS\»H
àåÃ
H¬àûH¬àõ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€Jàì‘îSó—êSêP“◊‘’TëT‘—Q––Sì”íP–S‘TTàãàúﬁ[Xõ€I›Àúﬁ[Xõ€HZ[ùI›ÀõZ[ùùZŸJL
_HõI‹õ›ù“[ù

_HYŸS\œIYŸS\»[ŸOI›Àú‹⁄][€ãùòY[ô”[Ÿ_H\ú⁄\›Y]ùYHÇà
BàHÿ]⁄
Œàõ›ÿXõJHﬂBàô]\õÇàBàYà
€›\òŸP⁄[ôŸY[úôXò\ŸY
H¬àûH¬àõ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€Jàì‘îSó—êSêP“◊‘’TëT‘—Q‘íP—W–êT“T»ãàúﬁ[Xõ€I›Àúﬁ[Xõ€HZ[ùI›ÀõZ[ùùZŸJL
_HõI‹õ›ù“[ù

_HYŸS\œIYŸS\»‹òœI›Àú‹⁄][€ãô[ùûTöXŸT€›\òŸ_KOâ›Àõ\›öXŸT€›\òŸ_HÇà
BàHÿ]⁄
Œàõ›ÿXõJHﬂBàô]\õÇàBÇà\úõ‹ìŸŸŸ\ãùÿ\õäêõ›Ÿ\ùöXŸHãàº'Ê‰H—êSêP“◊‘–QëUW‘”V”‘îSóH	›Àúﬁ[Xõ€H	‹õ›ù“[ù

_IH8†%õ»›Xã]òY\à\»Z[ù»ö\ö[ô»\ôYõ€‹àäBà^X›]‹ãúô\]Y\›Ÿ[
à»HÀàôX\€€àHëêSêP“◊”‘îSó“Të—ì”‘ó…‹õ›ù“[ù

_T’ãàÿ[]Hÿ[]ÿ[]€€HYôôX›]ôPò[[òŸKà
BàBàHÿ]⁄
Nà^Ÿ\[€äH¬à\úõ‹ìŸŸŸ\ãôXùY êõ›Ÿ\ùöXŸHãñ—êSêP“◊‘–QëUWH\úõ‹éà	ŸKõY\‹ÿYŸ_HäBàBàBÇà äÇà
àçKéKçåMH8†%ùZ[Hﬁ[ù]X»Z\í[ôõ»úõ€H[ôXYK\‹[]Y⁄Ÿ[î›]Bà
àò[òX⁄»]H
[\ôù[àTH»ö\ô^YH[]ô\ôYöXŸJ€Xÿ\
€\]ZY]H[ù¬à
àÀõ\›öXŸH»Àõ\›Xÿ\»Àõ\›\]ZY]U\Ÿù]^ÿ‹ôY[ô\à\»õ¬à
àZ\äKà\»]»õÿŸ\‹’⁄Ÿ[êﬁX€H€€ù[ùYH[ù»åÀ‘⁄]€⁄[à[ùûBà
à]ò[X][€à[ú›XYŸàô]\õö[ô»X\õKàôKY‹òYX][€à[\ôù[à⁄Ÿ[ú¬à
à\ôHH⁄]€⁄[à[ôI‹»\⁄Y€ôY\ôŸ]X\öŸ]Çà
Çà
àöY[Ÿ[X[ùX‹ŒÇà
àHÿ[ôNàﬁ[ù]X»K]X⁄»ÿ[ôH]›\úô[ùò[òX⁄»öXŸJ€Xÿ\Çà
àõ€[YH»ù^\»»Ÿ[»Yò][»8†%›€ú›ôX[Hÿ€‹ô\ú»[ôXYBà
à[ôHõõ»]HY]àöXHõZYX\õö[ô–RHõ€››ò\]\ö\›X‹ÀÇà
àH\]ZY]H»ôéà€‹YYúõ€HÀàõ‹à[\ôù[àõ€ô[ôÀX›\ùôH⁄Ÿ[ú¬à
à\»\»Xÿ\
àéH
Ÿ]ûHûQò[òX⁄‘öXŸQ]HŸYY]
KÇà
àH\õàYŸŸY€»›€ú›ôX[H€›\òŸKY]X›[€àŸY\»[\ôù[ã⁄X⁄à
à€‹úôX›Hõ›]\»H⁄Ÿ[à[ù»⁄]€⁄[ïòY\êRKì][ò⁄]õ‹õKîST—ïSãÇà
ã¬àö]ò]Hù[àﬁ[ù\⁄^ôQò[òX⁄‘Z\äŒà€€KõYôXﬁX€Xõ›ô]Kï⁄Ÿ[î›]JNà€€KõYôXﬁX€Xõ›õô]€‹öÀîZ\í[ôõœ»¬àYà
Àõ\›öXŸHHå
Hô]\õàù[àò[õ›”\»Hﬁ\›[Kò›\úô[ù[YSZ[\ 
BàÀ»çKåéLé8†%^ÿ‹ôY[ô\àYõ»Z\éàò^Y][I‹»Y\\›€€
ÿX⁄Y\⁄ŸYŸôã]ôXY
H[ôH€ãX⁄Z[ÇàÀ»›\Hö[⁄]H›[ôZ[àYùõ[öŒ»ù\]\â‹»€\à€›[ùö[»Hÿ[ôKà[ö€õ›€à›^\»Çàò[ò^NLéH€€KõYôXﬁX€Xõ›õô]€‹öÀîò^Y][SZ[ù€€ŒLéòÿX⁄YLé
ÀõZ[ù
Bà€€KõYôXﬁX€Xõ›õô]€‹öÀîò^Y][SZ[ù€€ŒLéôö[Z\êYô\‹ŒLé
Àò^NLé
Bàò[Xÿ\LéH€€KõYôXﬁX€Xõ›õô]€‹öÀîò^Y][SZ[ù€€ŒLéú›[ô[ìXÿ\Lé
Àõ\›Xÿ\Àõ\›öXŸKà€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ì€ê⁄Z[î›\P]]‹ö]MÃÕKú›\SŸçÃÕJÀõZ[ù
JBàò[ÿ[ôHH€€KõYôXﬁX€Xõ›ô]Kêÿ[ôJà»Hõ›”\ÀàöXŸU\ŸHÀõ\›öXŸKàX\öŸ]ÿ\HXÿ\Léàõ€[YRHHåàõ€[YLçHåàù^\“HHàŸ[“HHà€\ê€›[ùH€€KõYôXﬁX€Xõ›õô]€‹öÀíù\]\í€\úŒLéö€\úŒLé
ÀõZ[ù
HŒààY⁄\ŸHÀõ\›öXŸKà›’\ŸHÀõ\›öXŸKà‹[ï\ŸHÀõ\›öXŸKàﬁ[ù]X»HùYKÀ»çKåçÃŒH8†%õ»ôX[“’àõ€[YBà
BàÀ»Tì[ù€»õÿŸ\‹’⁄Ÿ[êﬁX€I‹»€›\òŸKZ[ôô\ô[òŸH›[Y‹»[\ôù[ÇàÀ»€‹úôX›H⁄[àÀú€›\òŸH\»[\H
H‘»ôYYŸ]»ST‘‘ïS’‘ÀàÀ»ù]Yô[úŸKZ[ãY\à[û][ô»[ŸH[ô»\ôH€ KÇàò[\õHYà
Àú€›\òŸKò€€ùZ[ú îSTãY€õ‹ôPÿ\ŸHHùYJJH¬àöŒãÀ‹[\ôù[ã…›ÀõZ[ùHÇàH[ŸH¬ààÇàBàô]\õà€€KõYôXﬁX€Xõ›õô]€‹öÀîZ\í[ôõ àZ\êYô\‹»HàãÀ»õ»€ãX⁄Z[àZ\àY]
õ€ô[ô»›\ùôJBàò\ŸTﬁ[Xõ€HÀúﬁ[Xõ€öYêõ[ö»»ÀõZ[ùùZŸJäHKàò\ŸSò[YHHÀõò[YKöYêõ[ö»»Àúﬁ[Xõ€öYêõ[ö»»ÀõZ[ùùZŸJäHHKà\õH\õàÿ[ôHHÿ[ôKàZ\ê‹ôX]Y]\»HÀòYY’ÿ]⁄\›]ùZŸRYà»]àHŒàõ›”\Àà\]ZY]HH€€KõYôXﬁX€Xõ›õô]€‹öÀîò^Y][SZ[ù€€ŒLéú›[ô[ì\]ZY]NLé
Àõ\›\]ZY]U\Ÿò^NLé
KàôàHÀõ\›ôãùZŸRYà»]àHŒàXÿ\Léàò\ŸU⁄Ÿ[êYô\‹»HÀõZ[ùà
BàBÇàÀ»çKåçÃåçH0©’W’‘’T‘ëPP“Q–W—PQ‘ì’íQTó–Së’ëQW”–“—Q—”‘îÀÇàÀ¬àÀ»‹\ò]‹àKåçÃåNH
\\äNàíT“◊–”–“◊–ì–“—QÕÃW”PTí◊‘’SOMÃLÕHŸÇàÀ»‹—]ò[œLLLçH8†%Ÿ]ô[ùH\òŸ[ùŸà]ô\ûHõ›X›]ôKY^]]ò[X][€ÇàÀ»ô[[ù»HX\ùôX][€õHúò[ò⁄8†%YÿZ[ú›PTí◊‘ëQîëT“’‘““TQÕçNMàÀ»LMàÃå[›ôYHôYúô\⁄íQ——Tà»Ã»[ô]»›€à€€[Y[ùÿ^\¬àÀ»⁄NàòHX\ö»\»ô]ô\à‹Y\⁄[H]\»›[€€Ÿãà]Yõ›àÀ»€⁄»[ú⁄YHHù[ò›[€àHöYŸŸ\à][ò⁄\ÀÇàÀ¬àÀ»[ú⁄YKHÿ\ÿÿYH\Œàö\ô^YH›ô\ùöY]À[à^ÿ‹ôY[ô\à⁄Ÿ[ãXYô\‹ÀàÀ»[àö\ô^YS‹òX€K[à[\ôù[à8†%[ôH\›ôYH\ôHXX⁄ÿ]Y€ÇàÀ»YŸHàLåÃàHö\ô^YHŸ^H€à\»]öXŸH\»KYXYàÀ»
ö\ô^YH‹èL	HMX]ô\ûH€ò\⁄›⁄[òŸHéM Kà€»H‹]\ö\ôYàÀ»]Ã»\⁄ŸY€ôHXYõ›öY\à[ôÿ[ŸY\›ôYHÿ⁄ŸY€‹úÀàÀ»Yò[òŸYõ›[ôÀ[ôô]\õôYò[ŸKàH^]YôYYÿ[\à[àùYŸYàÀ»›XÿŸ\‹»ûHÀõ\›öXŸHàå8†%H‹⁄]]ôH’SHX\ö»8†%›[\YàÀ»^]X\ö‘ôYúô\⁄\››XÿŸ\‹”\ÕçNM[ôôKX\õYYHÃ»àXX⁄àÀ»‹⁄][€à\ôYõ‹ôHﬁX€\Œà\ÿXõHMåÀPTí◊‘’SHåLLåÀ[ô€õBàÀ»]Lå»Ÿ\»H€‹à‹[ãà]\»èHL	H›[HûH€€ú›ùX›[€ã[ôàÀ»Ã	H€òŸH\ŸH[ôõ›[ôö\»\ôHYYàÃå[ãYö^Y]àÿ[YBàÀ»YôX›⁄\H
Hô[YYHôZ[ôHô\⁄€ôXX⁄XõH€õHYù\àBàÀ»\õJK€ôHÿ‹ôY[àù\ù\à›€ãÇàÀ¬àÀ»ŸX€€ô\ûT›[PYù\ì\ÕÃåçXô\XŸ\»HôYH]\ò[LåÃÿ]\ÀÇàÀ»]QêUS»»LåÃ€»ô\]Y\›[ùûRYò][€ççç»8†%H€õH›\ÇàÀ»ÿ[\à8†%\»û]KYõ‹ãXû]H[ò⁄[ôŸYàH^]YôYYÿ[\à\‹Ÿ\¬àÀ»X\ö‘ôYúô\⁄Y\çNMï‘’P–—T‘◊”TÀHÿ[YHÃ»HöYŸŸ\à[ôàÀ»H›‹õH›X\ô[ôXYH⁄\ôK€»H€‹ú»‹[à^X›H⁄[àBàÀ»‹]\€õÿ⁄‹ÀàòYôöX»›^\»õ›[ôYûH]àLHôYúô\⁄][\àÀ»\àZ[ù\àÃ»€à›XÿŸ\‹À\»òX⁄€Ÿôà€àòZ[\ôK\»çNM\⁄Y€ôYÇà äÇà
àçKåçŒM0©’W‘ëQîëT““”ì–“—Q””ó—PQ—”‘îÀàKåçŒMŒàX\ö»ôYúô\⁄\»]à
àYò[òŸYHãö\⁄ÀX€ÿ⁄»›[HHKLKàH^]ôYúô\⁄€õH]ô\à\⁄ŸYà
àûQò[òX⁄‘öXŸQ]I‹»ÿ\ÿÿYNàö\ô^YH›ô\ùöY]»
H[Ÿ\‹⁄[€äKà
à^ÿ‹ôY[ô\à⁄Ÿ[ãö\ô^YS‹òX€H
JK[\ôù[àúõ€ù[ô
‹èMâJKBà
à\›ôYHÿ]Y€àÀõ\›öXŸU\]HôZ[ô»Ã»€€»HôYúô\⁄à
àöYŸŸ\ôYûH›[Hì’ëSêSê—H€àHôXŸ[ùK]‹ö][àõ›»\⁄ŸY€õHBà
àXYö\ô^YH€‹ãàHô[ùYHH‹⁄][€àX›X[HòY\»€à
Bà
àõ€ô[ô»›\ùôH€à⁄Z[ã‹àH^X›€€ŸX[Y]\ò⁄\ŸJHÿ\»ô]ô\Çà
à\⁄ŸYà\⁄»]ö\ú›»Hÿ\ÿÿYH›[ù[ú»⁄[à]ÿ[õõ›öXŸKÇà
ã¬àö]ò]Hù[àôYúô\⁄^]X\ö—úõ€Uô[ùYMŒM
Z[ùà›ö[ôÀŒà⁄Ÿ[î›]JNàõ€€X[à¬àò[X\ö»HûH¬à€€KõYôXﬁX€Xõ›õô]€‹öÀìÿ⁄ŸYô[ùYSX\ö‹ÕÃŒLãúô\€€ôJ\›ŸäZ[ù
K^
V€Z[ùBàHÿ]⁄
Œàõ›ÿXõJH»ù[HŒàô]\õàò[ŸBàYà
[X\öÀúöXŸU\Ÿö\—ö[ö]J
HX\öÀúöXŸU\ŸHå
Hô]\õàò[ŸBàﬁ[ò⁄õ€ö^ôY
 H¬à⁄Ÿ[ëòX›Àù‹ö]TöXŸJÀX\öÀúöXŸU\ŸX\öÀú€›\òŸK⁄Ÿ[ëòX›Àîò[öÀîì’íQTãﬁ\›[Kò›\úô[ù[YSZ[\ 
JHÀ»çKåéMLÇàBàúõÿYÿ\›ò[òX⁄‘öXŸJZ[ùX\öÀúöXŸU\ŸX\öÀú€›\òŸJBàô]\õàùYBàBÇàö]ò]H›\‹[ôù[àûQò[òX⁄‘öXŸQ]JàZ[ùà›ö[ôÀàŒà⁄Ÿ[î›]KàŸX€€ô\ûT›[PYù\ì\ÕÃåçNà€ô»HLåÃà
Nàõ€€X[à¬àÀ»ûHö\ô^YHö\ú›àûH¬àò[ŸôÃàH€€ôöY‘›‹ôKõÿY
\Xÿ][€ê€€ù^
Bàò[›àH€€KõYôXﬁX€Xõ›õô]€‹öÀêö\ô^YP\JŸôÃãòö\ô^YP\RŸ^JKôŸ]⁄Ÿ[ì›ô\ùöY] Z[ù
BàYà
›àOHù[	âà›ãúöXŸU\Ÿö\—ö[ö]J
H	âà›ãúöXŸU\Ÿà
H¬àﬁ[ò⁄õ€ö^ôY
 H¬à⁄Ÿ[ëòX›Àù‹ö]TöXŸJÀ›ãúöXŸU\ŸêíTëVQW”’ëTïíQU»ã⁄Ÿ[ëòX›Àîò[öÀîì’íQTãﬁ\›[Kò›\úô[ù[YSZ[\ 
JHÀ»çKéKçÕ»çKåéMLÇàÀ»çKåçŒ»8†%[à›ô\ùöY]»⁄]›]\]ZY]H\»UHSí”ì’”ãàÀ»ô]ô\àHåòZ[àôXY[ô»
öY[X[ùX[NL
KÇàYà
›ãõ\]ZY]Kö\—ö[ö]J
H	âà›ãõ\]ZY]Hàå
HYò][€îôY]ò[ÕÀù‹ö]UX⁄ŒÕJÀ›ãõ\]ZY]KêíTëVQW”’ëTïíQU»ã€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ï⁄Ÿ[ëòX›Àîò[öÀîì’íQTäHÀ»çKåéÕBà€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ï⁄Ÿ[ëòX›Àù‹ö]T€ò\⁄›
À€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ï⁄Ÿ[ëòX›ÀëöY[ìP–T’T—›ãõX\öŸ]ÿ\êíTëVQW”’ëTïíQU»ã€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ï⁄Ÿ[ëòX›Àîò[öÀîì’íQTãﬁ\›[Kò›\úô[ù[YSZ[\ 
JBà€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ï⁄Ÿ[ëòX›Àù‹ö]T€ò\⁄›
À€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ï⁄Ÿ[ëòX›ÀëöY[ëëó’T—›ãõX\öŸ]ÿ\êíTëVQW”P–T–T◊—ëàã€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ï⁄Ÿ[ëòX›Àîò[öÀêQ—‘ëQ–UKﬁ\›[Kò›\úô[ù[YSZ[\ 
JHÀ»çKåéML»8†%H›ô\ùöY]»\»õ»ëéàò[YYH›[ôZ[Çàò[ﬁ[ù]X–ÿ[ôHH€€KõYôXﬁX€Xõ›ô]Kêÿ[ôJà»Hﬁ\›[Kò›\úô[ù[YSZ[\ 
KöXŸU\ŸH›ãúöXŸU\ŸàX\öŸ]ÿ\H›ãõX\öŸ]ÿ\õ€[YRHHåõ€[YLçHåàù^\“HHŸ[“HHY⁄\ŸH›ãúöXŸU\Ÿà›’\ŸH›ãúöXŸU\Ÿ‹[ï\ŸH›ãúöXŸU\Ÿàﬁ[ù]X»HùYKÀ»çKåçÃŒH8†%õ»ôX[“’àõ€[YBà
Bàﬁ[ò⁄õ€ö^ôY
Àö\›‹ûJH¬àÀö\›‹ûKòY\›
ﬁ[ù]X–ÿ[ôJBàYà
Àö\›‹ûKú⁄^ôHàÃ
HÀö\›‹ûKúô[[›ôQö\ú›

BàBàBàúõÿYÿ\›ò[òX⁄‘öXŸJZ[ù›ãúöXŸU\ŸêíTëVQW”’ëTïíQU»äHÀ»çKéKçåÀçKåçÃMÕBàYŸ º'‰ËHö\ô^YNà	›Àúﬁ[Xõ€H		€›ãúöXŸU\ŸHãZ[ù
Bàô]\õàùYBàBàHÿ]⁄
Œà^Ÿ\[€äHﬂBÇàÀ»çKéKçå»8†%^ÿ‹ôY[ô\ì‹òX€H
Ÿ\\ò]H€ŸH]úõ€H^ôŸ]ô\›Z\ãàÀ»Yôô\ô[ù[ô⁄[ùYôô\ô[ùÿX⁄JKà⁄[àHZ\ãXò\ŸYÿ[òZ[¬àÀ»\»⁄Ÿ[ãXYô\‹»ÿ[Ÿù[à›[ô]\õú»8†%^ÿ‹ôY[ô\àÿX⁄\¬àÀ»⁄Ÿ[ã[]ô[[ôZ\ã[]ô[]H[ô\[ô[ùKÇàYà
Àõ\›öXŸHH
ﬁ\›[Kò›\úô[ù[YSZ[\ 
HHÀõ\›öXŸU\]JHàŸX€€ô\ûT›[PYù\ì\ÕÃåçJH¬àûH¬àò[öXŸU\ŸH€›[ûò€‹õ›][ô\Àù⁄][Y[›]‹ìù[
å
H¬à€€KõYôXﬁX€Xõ›ú\úÀë^ÿ‹ôY[ô\ì‹òX€KôŸ]öXŸPûPYô\‹ Z[ù
BàBàYà
öXŸU\ŸOHù[	âàöXŸU\Ÿö\—ö[ö]J
H	âàöXŸU\Ÿà
H¬àﬁ[ò⁄õ€ö^ôY
 H¬à⁄Ÿ[ëòX›Àù‹ö]TöXŸJÀöXŸU\ŸîRTó—êSêP“»ã⁄Ÿ[ëòX›Àîò[öÀîì’íQTãﬁ\›[Kò›\úô[ù[YSZ[\ 
JHÀ»çKéKçÕ»çKåéMLÇàBàúõÿYÿ\›ò[òX⁄‘öXŸJZ[ùöXŸU\ŸëV–‘ëQSëTó’“—SàäHÀ»çKåçÃMÕBàYŸ º'‰‚à^ÿ‹ôY[ô\ä⁄Ÿ[äNà	›Àúﬁ[Xõ€H		‹öXŸU\ŸHãZ[ù
Bàô]\õàùYBàBàHÿ]⁄
Œàõ›ÿXõJHﬂBàBÇàÀ»çKéKçå»8†%ö\ô^YS‹òX€H⁄Ÿ[ãXYô\‹»TH
Yôô\ô[ùúõ€Hö\ô^YP\BàÀ»\ŸYXõ›ôK⁄X⁄\»›ô\ùöY]ÀYõÿ›\ŸY»\»€ôH\»öXŸKYõÿ›\ŸY[ôàÀ»]»HŸ\\ò]Hò]K[[Z]ùX⁄Ÿ]
KÇàYà
Àõ\›öXŸHH
ﬁ\›[Kò›\úô[ù[YSZ[\ 
HHÀõ\›öXŸU\]JHàŸX€€ô\ûT›[PYù\ì\ÕÃåçJH¬àûH¬àò[öXŸU\ŸH€›[ûò€‹õ›][ô\Àù⁄][Y[›]‹ìù[
å
H¬à€€KõYôXﬁX€Xõ›ú\úÀêö\ô^YS‹òX€KôŸ]öXŸPûPYô\‹ Z[ù
BàBàYà
öXŸU\ŸOHù[	âàöXŸU\Ÿö\—ö[ö]J
H	âàöXŸU\Ÿà
H¬àﬁ[ò⁄õ€ö^ôY
 H¬à⁄Ÿ[ëòX›Àù‹ö]TöXŸJÀöXŸU\ŸîRTó—êSêP“»ã⁄Ÿ[ëòX›Àîò[öÀîì’íQTãﬁ\›[Kò›\úô[ù[YSZ[\ 
JHÀ»çKéKçÕ»çKåéMLÇàBàúõÿYÿ\›ò[òX⁄‘öXŸJZ[ùöXŸU\ŸêíTëVQW”‘êP”HäHÀ»çKåçÃMÕBàYŸ º'‰)àö\ô^YS‹òX€Nà	›Àúﬁ[Xõ€H		‹öXŸU\ŸHãZ[ù
Bàô]\õàùYBàBàHÿ]⁄
Œàõ›ÿXõJHﬂBàBÇàÀ»ûH[\ôù[àTBàÀ»çKéKçå»8†%[€»ô]ûH[\ôù[àYàH\››XÿŸ\‹Ÿù[öXŸH\»åLå¬àÀ»›[Kàô]ö[›\€HHYà
Àõ\›öXŸHH
X›X\ôYX[ù[\ôù[ÇàÀ»ÿ\»€õH€€ú›[Y€àúò[ô[ô]»€»]Yô]ô\àôY[àöXŸYÇàÀ»çKåçÃL0©–T“◊‘STïSó””ìW–Pì’U‘STïSó”RSïÀàH]öXŸHô\‹ù¬àÀ»[\ù[à‹èLM…HLÃà^MKàúõ€ù[ôX\K]åÀÿ€⁄[úÀœZ[ùàÿ[à€õBàÀ»[ú›Ÿ\àõ‹àH[\ôù[àZ[ù»õ‹à[û][ô»[ŸHH\»H€‹úôX›[ôàÀ»[ô]ö]XõHô\K[ôŸHŸ\ôH‹[ô[ô»H‹›	‹»ùYŸ]8†%[ô]¬àÀ»⁄\ò›Z]XúôXZŸ\àXYõ€€H8†%\⁄⁄[ô»]Y\›[€ú»⁄]H€õ›€à[ú›Ÿ\ãÇàÀ»çKåçÃH[ôXYH\›Xõ\⁄YHôYXÿ]Hõ‹àH›\HŸYY»\¬àÀ»\»Hÿ[YHòX›[ô]\›\ŸHHÿ[YH]]‹ö]Kõ›HŸX€€ô€ôKÇàò[[\ù[ìZ[ùÃLHûH¬à€€KõYôXﬁX€Xõ›õô]€‹öÀî[\ù[ë\ôX›\Kö\‘[\ù[ìZ[ù
Z[ù
BàHÿ]⁄
Œàõ›ÿXõJH»ò[ŸHBàYà
\[\ù[ìZ[ùÃL
H¬àûH»\[[ôRX[€€X›‹ãõXô[[ò îSTïSó‘íP—W‘““TQ”ì’‘STïSó”RSïÕÃLäHHÿ]⁄
Œàõ›ÿXõJHﬂBàBàYà
[\ù[ìZ[ùÃL	âÇà
Àõ\›öXŸHH
ﬁ\›[Kò›\úô[ù[YSZ[\ 
HHÀõ\›öXŸU\]JHàŸX€€ô\ûT›[PYù\ì\ÕÃåçJJH¬àûH¬àò[€Y[ùH€€KõYôXﬁX€Xõ›õô]€‹öÀî⁄\ôY€Y[ùòùZ[\ä
Bàò€€õôX›[Y[›]
Kò]òKù][ò€€ò›\úô[ùï[YU[ö]î—P””ë BàúôXY[Y[›]
Kò]òKù][ò€€ò›\úô[ùï[YU[ö]î—P””ë KòùZ[

Bàò[ô\]Y\›H⁄⁄Àîô\]Y\›êùZ[\ä
Bàù\õ
öŒãÀŸúõ€ù[ôX\K]åÀú[\ôù[ãÿ€⁄[úÀ…Z[ùäBàöXY\äêXÿŸ\ãò\Xÿ][€ã⁄ú€€àäKòùZ[

BàÀ»çKåçÃL8†%\»⁄]Hÿ[Y€Y[ùõô]–ÿ[
ô\]Y\›
Kô^X›]J
BàÀ»\ôX›Kà]ôX€‹ôYH›]€€YH»\RX[[€ö]‹ã⁄X⁄\¬àÀ»⁄HHX[XõH⁄›ŸYH^›‹õKù]]ô]ô\à\⁄ŸYàÀ»\PòX⁄€Ÿôà⁄]\àH‹›ÿ\»ÿ⁄ŸY›]8†%€»⁄[H[\ù[ÇàÀ»ÿ]]M…H[ôH⁄\ò›Z]ÿ\»\õYY\»ÿ[\àŸ\ö\ö[ôÀÇàÀ»Hÿ[YHö[€][€àH€€[à\H[ôXYHõ‹òöY»õ‹ÇàÀ»^ÿ‹ôY[ô\à
õô]ô\àû\\‹»X[]ÿ\ôR–\PòX⁄€Ÿôà⁄]BàÀ»ò]»ô]ûHäKàX[]ÿ\ôR[€»›€ú»H]]—[ô⁄[ùZY‹ò]‹ÇàÀ»ô]‹ö]H[ôHX[ÿòX⁄€ŸôàôX€‹ô[ôÀ€»H\Xÿ]YàÀ»€‹Y\»Ÿàõ›\ôH€€ôH⁄]]Çàò[ô\‹€úŸHH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKíX[]ÿ\ôRô^X›]Jà€Y[ùô\]Y\›‹›Hú[\ù[àãà
BàYà
ô\‹€úŸKö\‘›XÿŸ\‹Ÿù[
H¬àò[õŸHHô\‹€úŸKòõŸOÀú›ö[ô 
BàYà
õŸHOHù[
H¬àò[ú€€àH‹ôÀöú€€ãíî””ìÿöôX›
õŸJBàò[Xÿ\Hú€€ãõ‹›XõJù\Ÿ€X\öŸ]ÿÿ\ãå
BàÀ»ì’Nà[\ôù[àTI‹»úöXŸHàöY[\»[à””
õ›T—
K€»ŸBàÀ»€€\]HH€‹úôX›T—öXŸHúõ€H\Ÿ€X\öŸ]ÿÿ\»›[‹›\KÇàÀ¬àÀ»çKåçÃM»8†%H]ö\€‹àÿ\»‹õ€ô»ûH^X›HLôX⁄[X[ÀÇàÀ»›[‹›\X\»[àêU»êT—HSíU»
YLMHõ‹àH›[ô\ôàÀ»YNK]⁄Ÿ[àZ[ù
K[ôH€[ôH]öYYûH]\»›Y⁄]àÀ»Ÿ\ôH⁄€H⁄Ÿ[úÀ€»]ô\ûH[\ôù[àX\ö»ÿ[YH›]BàÀ»Z[[€ôõ€€»€X[à]\»⁄]õŸXŸYH‹\ò]‹â‹¬àÀ»KåçÃLà‹õ‹‹ÀXò\⁄\»ôYù\ÿ[»[ôõ›Y⁄[KHúõﬁô[ÇàÀ»X\ö‹»[ôHL\‹⁄][€à\ôÿ\àŸYH[\ù[îöXŸU[ö]ÕÃM¬àÀ»õ‹àH\ö]Y]X»›òZY⁄Ÿôà]€ò\⁄›Çàò[öXŸU\ŸH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKî[\ù[îöXŸU[ö]ÕÃMÀúöXŸU\Ÿ
ú€€äBàYà
Xÿ\ö\—ö[ö]J
H	âàXÿ\à	âàöXŸU\Ÿö\—ö[ö]J
H	âàöXŸU\Ÿà
H¬àﬁ[ò⁄õ€ö^ôY
 H¬à⁄Ÿ[ëòX›Àù‹ö]TöXŸJÀöXŸU\ŸîST—ïSó—îì”ïSë–THã⁄Ÿ[ëòX›Àîò[öÀîì’íQTãﬁ\›[Kò›\úô[ù[YSZ[\ 
K^HîST—ïSàäHÀ»çKéKçÕ»çKåéMLÇà€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ï⁄Ÿ[ëòX›Àù‹ö]T€ò\⁄›
À€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ï⁄Ÿ[ëòX›ÀëöY[ìP–T’T—Xÿ\îST—ïSó—îì”ïSë–THã€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ï⁄Ÿ[ëòX›Àîò[öÀîì’íQTãﬁ\›[Kò›\úô[ù[YSZ[\ 
JBà€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ï⁄Ÿ[ëòX›Àù‹ö]T€ò\⁄›
À€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ï⁄Ÿ[ëòX›ÀëöY[ëëó’T—Xÿ\îST—ïSó—îì”ïSë–THã€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ï⁄Ÿ[ëòX›Àîò[öÀêQ—‘ëQ–UKﬁ\›[Kò›\úô[ù[YSZ[\ 
JHÀ»H›\ùôH€⁄[â‹»⁄€H›\H⁄\ò›[]\¬àÀ»X\öŸ]ÿ\\»õ›\]ZY]N»ô]Z[à[ô\[ô[ùHÿúŸ\ùôY\Çàò[ﬁ[ù]X–ÿ[ôHH€€KõYôXﬁX€Xõ›ô]Kêÿ[ôJà»Hﬁ\›[Kò›\úô[ù[YSZ[\ 
KöXŸU\ŸHöXŸU\ŸàX\öŸ]ÿ\HXÿ\õ€[YRHHåõ€[YLçHåàù^\“HHŸ[“HHY⁄\ŸHöXŸU\Ÿà›’\ŸHöXŸU\Ÿ‹[ï\ŸHöXŸU\Ÿàﬁ[ù]X»HùYKÀ»çKåçÃŒH8†%õ»ôX[“’àõ€[YBà
Bàﬁ[ò⁄õ€ö^ôY
Àö\›‹ûJH¬àÀö\›‹ûKòY\›
ﬁ[ù]X–ÿ[ôJBàYà
Àö\›‹ûKú⁄^ôHàÃ
HÀö\›‹ûKúô[[›ôQö\ú›

BàBàBàYŸ º'„´»[\ôù[éà	›Àúﬁ[Xõ€HXÿ\W		€Xÿ\ù“[ù

_HöXŸU\ŸW		‘›ö[ôÀôõ‹õX]
âKåLàãöXŸU\Ÿ
_HãZ[ù
BàúõÿYÿ\›ò[òX⁄‘öXŸJZ[ùöXŸU\ŸîSTïSó—îì”ïSëäHÀ»çKéKçåÀçKåçÃMÕBàô]\õàùYBàBàBàBàHÿ]⁄
Œà^Ÿ\[€äHﬂBàBàô]\õàò[ŸBàBÇàö]ò]Hò[[ùûRYò][€î[ô[ôÕçç»Hò]òKù][ò€€ò›\úô[ùê€€ò›\úô[ù\⁄X\õô]“Ÿ^TŸ]›ö[ôœä
BàÀ»çKåéN8†%HYò][€àÿ\ÿÿYH
ò[ã[›]
»õ›öY\à⁄Z[ãŸX€€ô»Ÿàõÿ⁄⁄[ô»S Hò[à€àPUKQ[ùûKMççÀBàÀ»›\\ùö\€‹à€‹öŸ\ú…»MàôXYÀ€»]ô\ûHYò][€à]Y]YYH€‹öŸ\àôZ[ô]
›\\ùö\€‹ï€‹öŸ\êùYŸ]N
Kà]\¬àÀ»]»›€à€€õ›Œ»H\ã[Z[ù[ô[ô»Ÿ][ôXYHõ›[ô»H]Y]YH»€ôH\⁄»\àZ[ùÇàö]ò]Hò[[ùûRYò][€ë^X›]‹éNàò]òKù][ò€€ò›\úô[ùë^X›]‹îŸ\ùöXŸHBàò]òKù][ò€€ò›\úô[ùë^X›]‹úÀõô]—ö^YôXY€€

H»àOÇàôXY
ãêPUKQ[ùûRYò][€ãNNäKò\H»\—Y[[€àHùYHBàBàö]ò]Hò[[ùûRYò][€ë\‹]⁄\éNà€‹õ›][ôQ\‹]⁄\àH[ùûRYò][€ë^X›]‹éNò\–€‹õ›][ôQ\‹]⁄\ä
Bà äàçKåçÃçÃ»8†%\›ò[ã[›]Yò][€à\àZ[ù»€ôHZY⁄YôYY\‹»\àÃ»\»[ùKà
ã¬àö]ò]Hò[[ùûRYò][€ëò[õ›]\›\ÕÃçÃ»Hò]òKù][ò€€ò›\úô[ùê€€ò›\úô[ù\⁄X\›ö[ôÀ€ôœä
BÇà äÇà
àçKåéN0©‘’ST”PT◊’“U”ì◊—UíP’S”ãà\ŸH\ã[Z[ùõ›H›[\»Ÿ\ôH‹ö][àõ‹à]ô\ûHZ[ùHŸ\ùöXŸH]ô\Çà
àYò]YöXŸY‹àŸŸŸY[ôô[[›ôYûHõ›[ô»
€ôHX\[ùûKåNã\àZ[ù]ô\àŸY[é»KåéMàÿ[ŸYà
àLL»Z[ùôXY»õ›Y⁄H[ô\»[àÀç»X\XZ»L	JKàXX⁄€»Hõ›HŸà][‹›å»
H€][ù[à
à›[\õ‹àHÿ\õK]\X\
K€»[à[ùûH€\à[à‘—TïíP—W‘’ST’”T◊ŒNH[ú›Ÿ\ú»õ›[ôŒ»Xõ›ôBà
à‘—TïíP—W‘’ST––TŒNH‹ŸH€»ö\ú›[àH€\›àõ»X\õö[ôÀ‹⁄][€ãÿYô]H‹àYŸ\à›]H\»\ôKÇà
àù[àûH›^]ÿ]⁄ŸŒN]ô\ûH\‹»
 JH⁄[H[ô\àHÿ\
Kàô]\õú»H[ùöY\»ô[[›ôYÇà
ã¬à[ù\õò[ù[àõ›[ôŸ\ùöXŸT›[\ŒN
õ›”\Œà€ô Nà[ù¬àò[àH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ìY[[‹ûPõ›[ôŒéBàò[ÿ\H—TïíP—W‘’ST––TŒNàò[H—TïíP—W‘’ST’”T◊ŒNàò\ààHàà
œHãòÿ\ûPYŸNéJ[ùûRYò][€ëò[õ›]\›\ÕÃçÃÀÿ\õ›”\ H»]Bàà
œHãòÿ\ûPYŸNéJ›[Qò[òX⁄”\›ûS\Àÿ\õ›”\ H»]Bàà
œHãòÿ\ûPYŸNéJ›[SX\ö‘ôYúô\⁄€€€›€ççÃåKÿ\õ›”\ H»]Bàà
œHãòÿ\ûPYŸNéJ‹[î‹—ò[òX⁄”\›][\ÿ\õ›”\ H»]Bàà
œHãòÿ\ûPYŸNéJò\Y[ùûUÿ\õ]\€[ù[\Àÿ\õ›”\ H»]Bàà
œHãòÿ\ûPYŸNéJ^Y\î⁄⁄\Ÿ’õ›Kÿ\õ›”\ H»]Bàà
œHãòÿ\ûPYŸNéJﬁ[Xõ€ò[Z[T›\ô\‹ŸY[ù[ÿ\õ›”\ H»]Bàò[ò[Z[Y\»Hãòÿ\ûPYŸNéJﬁ[Xõ€ò[Z[U⁄[ô›‘›\ùÿ\õ›”\ H»]BàYà
ò[Z[Y\»à
H¬àûH»ﬁ[Xõ€ò[Z[SZ[ù‘ŸY[ãöŸ^\Àúô]Z[ê[
ﬁ[Xõ€ò[Z[U⁄[ô›‘›\ùöŸ^\ HHÿ]⁄
Œàõ›ÿXõJHﬂBàà
œHò[Z[Y\¬àBàYà
àà
HŸ\ùöXŸT›[\—]öX›YNòY[ôŸ]
ãù”€ô 
JBàô]\õàÇàBÇà äàçKåéN8†%[ùöY\»[ûHHõ›[ôY›[\X\»
Y[[‹ûQ›X\ôŒMÕ»Ÿ[ú›\ Kà
ã¬àù[àŸ\ùöXŸT›[\€›[ùN

Nà[ùBà[ùûRYò][€ëò[õ›]\›\ÕÃçÃÀú⁄^ôH
»›[Qò[òX⁄”\›ûS\Àú⁄^ôH
»›[SX\ö‘ôYúô\⁄€€€›€ççÃåKú⁄^ôH
¬à‹[î‹—ò[òX⁄”\›][\ú⁄^ôH
»ò\Y[ùûUÿ\õ]\€[ù[\Àú⁄^ôH
»^Y\î⁄⁄\Ÿ’õ›Kú⁄^ôH
¬àﬁ[Xõ€ò[Z[T›\ô\‹ŸY[ù[ú⁄^ôH
»ﬁ[Xõ€ò[Z[U⁄[ô›‘›\ùú⁄^ôH
»ﬁ[Xõ€ò[Z[SZ[ù‘ŸY[ãú⁄^ôBÇàö]ò]Hò[Ÿ\ùöXŸT›[\—]öX›YNHò]òKù][ò€€ò›\úô[ùò]€ZXÀê]€ZX”€ô 
Bàö]ò]Hò[—TïíP—W‘’ST––TŒNHÃMÇàö]ò]Hò[—TïíP—W‘’ST’”T◊ŒNHL
àåÃÇàö]ò]Hù[àô\]Y\›[ùûRYò][€ççç Z[ùà›ö[ôÀŒà⁄Ÿ[î›]JH¬àYà
Y[ùûRYò][€î[ô[ôÕççÀòY
Z[ù
JHô]\õÇàÿ€‹Kõ][ò⁄
[ùûRYò][€ë\‹]⁄\éN
»€‹õ›][ôSò[YJô[ùûKZYò][€ãI€Z[ùùZŸJ
_HäJH¬àûH¬àÀ»çKåçÃçÃ»0©––SëQUT◊”ëUëTó‘ëPP“Q’W—êSó”’UÇàÀ¬àÀ»HZY⁄YôYYò[ã[›]öXŸY[‹⁄][€ú»€õKàHÿ[ôY]BàÀ»⁄‹ŸH^ÿ‹ôY[ô\à€ÿ\»ò]K[[Z]Y
KåçÃçÃéàÀÃLàﬁX€\¬àÀ»€àHﬁ[ù\⁄^ôYZ\äH‹à]ÃçÃ[Xô\ò][HYù[úöXŸYàÀ»
õX]ôH»ò[ã[›]ãNXZõ‹ú»\»Ÿ\‹⁄[€äHY€õH\¬àÀ»Ÿ\öX[ÿ\ÿÿYH8†%ö\ô^YHKYXY^ÿ‹ôY[ô\àôZ[ôHÿ[YBàÀ»[Z]\ã[\ôù[à]çâH8†%[ô€»ìQP“TòZ\ŸYLH[ù[ù¬àÀ»⁄]X\ö‹À”‘ëHçå⁄]à\⁄»H›X⁄»ö\ú›€òŸH\ÇàÀ»Ã»\àZ[ù»H⁄[ô€H[ò[XöY›[›\»ôYY‹à[àY‹ôYZ[ô»Ÿ]\¬àÀ»‹ö][à\»H]Y]ôHöXŸH[ô\à]»ôX[Xô[BàÀ»€€ù\›Y\‹»\»õ›‹ö][à
ŸYHH›€‹
K[ôBàÀ»ÿ\ÿÿYH›[ù[ú»õ‹à\]ZY]H[ô€€Y]Y]KÇàò[õ›—ò[çÃçÃ»Hﬁ\›[Kò›\úô[ù[YSZ[\ 
Bàò[\›ò[çÃçÃ»H[ùûRYò][€ëò[õ›]\›\ÕÃçÃ÷€Z[ùHŒààYà
õ›—ò[çÃçÃ»H\›ò[çÃçÃ»èHÃÃ
H¬à[ùûRYò][€ëò[õ›]\›\ÕÃçÃ÷€Z[ùHHõ›—ò[çÃçÃ¬àò[ò[çÃçÃ»HûH¬à€€KõYôXﬁX€Xõ›õô]€‹öÀî\ò[[X\ö—ò[õ›]Ãúô\€€ôMÃ
\›ŸäZ[ù
JV€Z[ùBàHÿ]⁄
Œàõ›ÿXõJH»ù[Bàò[\ÿXõMÃçÃ»Hò[çÃçÃ»OHù[	âàò[çÃçÃÀúöXŸU\Ÿö\—ö[ö]J
H	âàò[çÃçÃÀúöXŸU\Ÿàå	âÇàJò[çÃçÃÀú€›\òŸP€›[ùèHà	âàYò[çÃçÃÀò€‹úõÿõ‹ò]Y
BàYà
\ÿXõMÃçÃ»	âàò[çÃçÃ»OHù[
H¬àò[Xô[ÃçÃ»HYà
ò[çÃçÃÀò€‹úõÿõ‹ò]Y
HëêSì’U–”‘îì–ì‘êUQÕÃﬁ	Ÿò[çÃçÃÀòY‹ôYZ[ô–€›[ùHà[ŸHëêSì’U’Sê”‘îì–ì‘êUQÕÃÇàﬁ[ò⁄õ€ö^ôY
 H¬à⁄Ÿ[ëòX›Àù‹ö]TöXŸJÀò[çÃçÃÀúöXŸU\ŸXô[ÃçÃÀ⁄Ÿ[ëòX›Àîò[öÀîì’íQTãﬁ\›[Kò›\úô[ù[YSZ[\ 
JHÀ»çKåéMLÇàBàûH¬à€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]î][›Qúô\⁄ô\‹—›X\ôçLãõõ›JàZ[ùHZ[ùöXŸU\ŸHò[çÃçÃÀúöXŸU\Ÿà€›\òŸHH€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]î][›Qúô\⁄ô\‹—›X\ôçLãîõ›ô[ò[òŸKîëT’”UëKà€›\òŸP€›[ùÃNHò[çÃçÃÀú€›\òŸP€›[ùY‹ôYZ[ô–€›[ùÃNHò[çÃçÃÀòY‹ôYZ[ô–€›[ùà
Bà\[[ôRX[€€X›‹ãõXô[[ò ëSïñW“QêUS”ó—êSì’U‘íP—QÕÃçÃ»äBàYà
ò[çÃçÃÀò€‹úõÿõ‹ò]Y
H\[[ôRX[€€X›‹ãõXô[[ò ëSïñW“QêUS”ó—êSì’U–”‘îì–ì‘êUQÕÃçÃ»äBàHÿ]⁄
Œàõ›ÿXõJHﬂBàH[ŸHYà
ò[çÃçÃ»OHù[
H¬àûH»\[[ôRX[€€X›‹ãõXô[[ò ëSïñW“QêUS”ó—êSì’U–””ïT’QÕÃçÃ»äHHÿ]⁄
Œàõ›ÿXõJHﬂBàH[ŸH¬àûH»\[[ôRX[€€X›‹ãõXô[[ò ëSïñW“QêUS”ó—êSì’U—STWÕÃçÃ»äHHÿ]⁄
Œàõ›ÿXõJHﬂBàBàBà€›[ûò€‹õ›][ô\Àù⁄]€€ù^
€›[ûò€‹õ›][ô\Àë\‹]⁄\úÀíS H¬àûQò[òX⁄‘öXŸQ]JZ[ù BàBàHÿ]⁄
ŸNàÿ[òŸ[][€ë^Ÿ\[€äH¬àõ›»ŸBàHÿ]⁄
àõ›ÿXõJH¬àûH»õ‹ô[ú⁄X”ŸŸŸ\ãõYôXﬁX€JëSïñW“QêUS”ó—Tîì‘óÕçç»ãõZ[ùI€Z[ùùZŸJL
_H\úõ‹èI›öò]òP€\‹Àú⁄[\Sò[Y_Nâ›õY\‹ÿYŸOÀùZŸJ
_HäHHÿ]⁄
Œàõ›ÿXõJHﬂBàHö[ò[H¬à[ùûRYò][€î[ô[ôÕççÀúô[[›ôJZ[ù
BàBàBàBÇàÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÀ»“U”“SàVQTàSTî¬àÀ»8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•d8•dàÇàà äÇà
à]X›€‹Xÿ]‹ÿÿ[H]\õú»[à⁄Ÿ[àﬁ[Xõ€¬à
àô]\õú»ùYHYàH⁄Ÿ[à\X\ú»»ôHH€‹Xÿ]ŸàH€õ›€àõ⁄ôX›à
ã¬àö]ò]Hù[à]X›€‹Pÿ]
ﬁ[Xõ€à›ö[ô Nàõ€€X[à¬àò[›Ÿ\îﬁ[Xõ€Hﬁ[Xõ€õ›Ÿ\òÿ\ŸJ
BààÀ»€õ›€àõ⁄ôX›»]Ÿ]€‹YYúô\]Y[ùBàò[€õ›€îõ⁄ôX›»H\›Ÿäàú\HãôŸŸHãú⁄Xàãôõ⁄⁄Hãù€⁄òZ»ãò⁄Yãàô[€àãùù[\ãòöY[àãú€€[òHãô]ãòù»ãàòõ€ö»ãõ^\õ»ãòõ€YHãù⁄Yàãú‹ÿ]ãõY]»Çà
BààÀ»⁄X⁄»õ‹à€Y⁄ò\öX][€ú»
KôÀãîTLàãîTQHãî‘HäBàõ‹à
õ⁄ôX›[à€õ›€îõ⁄ôX› H¬àÀ»^X›X]⁄\»“»
€›[ôHY⁄]
BàYà
›Ÿ\îﬁ[Xõ€OHõ⁄ôX›
H€€ù[ùYBààÀ»⁄X⁄»õ‹à›\‹X⁄[›\»]\õú¬àò[ò\öX][€ú»H\›Ÿäàâ‹õ⁄ôX›Làãâ‹õ⁄ôX›L»ãâ‹õ⁄ôX›]åàãàâ‹õ⁄ôX›Z[ùHãâ‹õ⁄ôX›X€⁄[àãâ‹õ⁄ôX›]⁄Ÿ[àãàòòXûIõ⁄ôX›ãõZ[öIõ⁄ôX›ãâ‹õ⁄ôX›X€\‹⁄X»ãàâ‹õ⁄ôX›XZHãâ‹õ⁄ôX›Y‹ãâ‹õ⁄ôX›Xõ›Çà
BààYà
ò\öX][€úÀò[ûH»›Ÿ\îﬁ[Xõ€ò€€ùZ[ú ]
H›Ÿ\îﬁ[Xõ€OH]JH¬àô]\õàùYBàBààÀ»⁄X⁄»õ‹à⁄\òX›\à›Xú›]][€à
KôÀã‘KT BàYà
›Ÿ\îﬁ[Xõ€úô\XŸJå»ãôHäKúô\XŸJåãõ»äKúô\XŸJåHãöHäHOHõ⁄ôX›
H¬àô]\õàùYBàBàBààô]\õàò[ŸBàBÇàö]ò]Hù[àYŸ \ŸŒà›ö[ôÀZ[ùà›ö[ô»HàäH¬àò[»Hò]òKù^î⁄[\Q]Qõ‹õX]
íõ[Nú‹»ãò]òKù][ìÿÿ[KïT Bàôõ‹õX]
ò]òKù][ë]J
JBàò[ûHYà
Z[ùö\”õ›õ[ö 
JHñ…€Z[ùùZŸJä_WHà[ŸHàÇàò[[ôHHñ…◊H	û	\Ÿ»Çàﬁ[ò⁄õ€ö^ôY
›]\ÀõŸ‹ H¬à›]\ÀõŸ‹ÀòY\›
[ôJBàYà
›]\ÀõŸ‹Àú⁄^ôHàå
H›]\ÀõŸ‹Àúô[[›ôQö\ú›

BàBàBÇàù[à^T€›[ôõ‹ïòYJõ€€à›XõK\‘Ÿ[àõ€€X[ãôX\€€éà›ö[ô»HàäH¬àYà
Z\‘Ÿ[
Hô]\õÇàYà
õ€€à
H¬à€›[ôX[òYŸ\ãú^Pÿ\⁄ôY⁄\›\ä
BàH[ŸH¬à€›[ôX[òYŸ\ãú^Uÿ\õö[ô‘⁄\ô[ä
BàBàBààÀ»çKéKåL8†%⁄›’ÿ\›

H^òX›Y»õ›Ÿ\ùöXŸSYôXﬁX€Q^ö›Çàö]ò]Hù[àŸ[ôòYSõ›Yä]Nà›ö[ôÀõŸNà›ö[ôÀà\Nàõ›YöXÿ][€í\›‹ûKìõ›Yë[ùûKìõ›Yï\HHõ›YöXÿ][€í\›‹ûKìõ›Yë[ùûKìõ›Yï\KíSëì H¬àõ›Yí\›‹ûKòY
]KõŸK\JBààÀ»⁄X⁄»Yàõ›YöXÿ][€ú»\ôH[òXõYàò[Ÿô»HûH»€€KõYôXﬁX€Xõ›ô]Kê€€ôöY‘›‹ôKõÿY
\Xÿ][€ê€€ù^
HBàÿ]⁄
Œà^Ÿ\[€äH»ô]\õàBààÀ»€õH⁄›»ﬁ\›[Hõ›YöXÿ][€àYà[òXõYàYà
ŸôÀõõ›YöXÿ][€ú—[òXõY
H¬àò[⁄[õô[HYà
ŸôÀùöXúò][€ë[òXõY
H“SìëS’êQH[ŸH“SìëS’êQW‘“SSïàò[[ù[ùH[ù[ù
\ÀXZ[êX›]ö]Néò€\‹Àöò]òJBàò[HH[ô[ô“[ù[ùôŸ]X›]ö]J\À[ù[ùà[ô[ô“[ù[ùëìQ◊’TUW–’TîëSï‹à[ô[ô“[ù[ùëìQ◊“SSUUPìJBàò[õ›YàHõ›YöXÿ][€ê€€\]êùZ[\ä\À⁄[õô[
BàúŸ]€X[X€€äãôò]ÿXõKöX◊€õ›YäBàúŸ]€€ù[ù]J]JBàúŸ]€€ù[ù^
õŸJBàúŸ]]]–ÿ[òŸ[
ùYJBàúŸ]ö[‹ö]JYà
ŸôÀùöXúò][€ë[òXõY
Hõ›YöXÿ][€ê€€\]îíS‘íUW“Q“[ŸHõ›YöXÿ][€ê€€\]îíS‘íUW—QêUS
BàúŸ]€€ù[ù[ù[ù
JBàòùZ[

Bà
Ÿ]ﬁ\›[TŸ\ùöXŸJì’QíP–US”ó‘—TïíP—JH\»õ›YöXÿ][€ìX[òYŸ\äBàõõ›YûJõ›YíY€›[ù\ä Àõ›YäBàBààÀ»Z\úõ‹à»[Y‹ò[HYà€€ôöY›\ôY
ö\ôKX[ôYõ‹ôŸ]òX⁄Ÿ‹õ›[ôôXY
BàYà
ŸôÀù[Y‹ò[UòYP[\ù»	âàŸôÀù[Y‹ò[Põ›⁄Ÿ[ãö\”õ›õ[ö 
JH¬àÿ€‹Kõ][ò⁄
€›[ûò€‹õ›][ô\Àë\‹]⁄\úÀíS H¬à[Y‹ò[Sõ›YöY\ãúŸ[ô
ŸôÀèèâ]OÿèóâõŸHäBàBàBàBÇàÀ»8• 8• õ›YöXÿ][€ú»8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• 8• Çàö]ò]Hù[à‹ôX]P⁄[õô[ 
H¬àÀ»çKåéÃÕ»8†%H]öY[òŸKZ€€ÿ⁄»›\ù»⁄]HŸ\ùöXŸH
€ê‹ôX]H\»[àTïXùYŸ]YY]Ÿ»€⁄ŸY\ôJKÇàûH»€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]ë]öY[òŸR€ÃÕãö[ö]ÃÕä\Xÿ][€ê€€ù^
HHÿ]⁄
Œàõ›ÿXõJHﬂBà[ö]X[^ôT⁄Y›—]öY[òŸNÕÃä
BàûH»€€KõYôXﬁX€Xõ›ô[ô⁄[ôKùù]îôZX\úÿ[ÃŒKö[ö]Õä\Xÿ][€ê€€ù^
HHÿ]⁄
Œàõ›ÿXõJHﬂHÀ»çKåéÕà8†%\\à[ùûHY‹»›\ùö]ôHHô\›\ùàò[õHHŸ]ﬁ\›[TŸ\ùöXŸJì’QíP–US”ó‘—TïíP—JH\»õ›YöXÿ][€ìX[òYŸ\ÇàõKò‹ôX]Sõ›YöXÿ][€ê⁄[õô[
àõ›YöXÿ][€ê⁄[õô[
“SìëS“Qêõ›ù[õö[ô»ãàõ›YöXÿ][€ìX[òYŸ\ãíST‘ïSê—W”’ Kò\H¬à\ÿ‹ö\[€àHî\ú⁄\›[ùõ›YöXÿ][€à⁄[Hõ›\»X›]ôHÇàBà
BàõKò‹ôX]Sõ›YöXÿ][€ê⁄[õô[
àõ›YöXÿ][€ê⁄[õô[
“SìëS’êQKïòYH⁄Y€ò[»ãàõ›YöXÿ][€ìX[òYŸ\ãíST‘ïSê—W“Q“
Kò\H¬à\ÿ‹ö\[€àHêù^K‹Ÿ[⁄Y€ò[[\ù»Çà[òXõUöXúò][€äùYJBàBà
BàõKò‹ôX]Sõ›YöXÿ][€ê⁄[õô[
àõ›YöXÿ][€ê⁄[õô[
“SìëS’êQW‘“SSïïòYH⁄Y€ò[»
⁄[[ù
Hãàõ›YöXÿ][€ìX[òYŸ\ãíST‘ïSê—W—QêUS
Kò\H¬à\ÿ‹ö\[€àHïòYH[\ù»⁄]›]öXúò][€àÇà[òXõUöXúò][€äò[ŸJBàŸ]€›[ô
ù[ù[
BàBà
BàBÇàö]ò]Hù[àùZ[ù[õö[ô”õ›Yä
Nàõ›YöXÿ][€à¬àò[[ù[ùH[ù[ù
\ÀXZ[êX›]ö]Néò€\‹Àöò]òJBàò[HH[ô[ô“[ù[ùôŸ]X›]ö]J\À[ù[ùà[ô[ô“[ù[ùëìQ◊“SSUUPìJBàô]\õàõ›YöXÿ][€ê€€\]êùZ[\ä\À“SìëS“Q
BàúŸ]€X[X€€äãôò]ÿXõKöX◊€õ›YäBàúŸ]€€ù[ù]JêPUHäBàúŸ]€€ù[ù^
îù[õö[ô»8†%\»‹[àäBàúŸ]€ô€⁄[ô ùYJBàúŸ]€€ù[ù[ù[ù
JBàúŸ]õ‹ôY‹õ›[ôŸ\ùöXŸPôZ]ö[‹äõ›YöXÿ][€ê€€\]ëì‘ëQ‘ì’Së‘—TïíP—W“SSQQPUJBàúŸ]ö[‹ö]Jõ›YöXÿ][€ê€€\]îíS‘íUW—QêUS
HÀ»Yò][ö[‹ö]BàúŸ]ÿ]Y€‹ûJõ›YöXÿ][€ê€€\]ê–UQ”‘ñW‘—TïíP—JBàòùZ[

BàBàà äÇà
à\ôŸH‹ú[ôY⁄Ÿ[ú»€àõ››‹
]ôH[ŸH€õJKÇà
àÿÿ[ú»ÿ[]õ‹à⁄Ÿ[ú»õ›òX⁄ŸYûHõ›[ôŸ[»[KÇà
ã¬àö]ò]Hù[à\ôŸS‹ú[ôY⁄Ÿ[ú”€î›‹
ŸôŒàõ›€€ôöY H¬àûH¬àò[»Hÿ[]Œàô]\õÇàYŸ º'ÈÓHÿÿ[õö[ô»õ‹à‹ú[ôY⁄Ÿ[ú»€à⁄]›€ãããàäBààò[⁄Ÿ[êXÿ€›[ù»HÀôŸ]⁄Ÿ[êXÿ€›[ù 
Bàò[òX⁄ŸYZ[ù»Hﬁ[ò⁄õ€ö^ôY
›]\Àù⁄Ÿ[ú H¬à›]\Àù⁄Ÿ[úÀùò[Y\¬àôö[\à»]ú‹⁄][€ãö\”‹[àBàõX\»]õZ[ùBàù‘Ÿ]

BàBààò\à‹ú[ú‘€€Hàà⁄Ÿ[êXÿ€›[ùÀôõ‹ëXX⁄»
Z[ù]JHOÇàÀ»⁄⁄\\›
çKåçÃÃH8†%ûHò[YKõ›⁄Ÿ[à€›[ù
BàYà
\’\õZ[ò[\›ÃÃJZ[ù]JJHô]\õêõ‹ëXX⁄àÀ»⁄⁄\òX⁄ŸY‹⁄][€ú¬àYà
Z[ù[àòX⁄ŸYZ[ù Hô]\õêõ‹ëXX⁄àÀ»⁄⁄\””àYà
Z[ùOHî€ÃLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLàäHô]\õêõ‹ëXX⁄ààò[ﬁ[Xõ€H›]\Àù⁄Ÿ[ú÷€Z[ùOÀúﬁ[Xõ€ŒàZ[ùùZŸJ
BàYŸ º'ÈÓHõ›[ô‹ú[ôY⁄Ÿ[éà	ﬁ[Xõ€
	]JHäBààûH¬àò[€€H^X›]‹ãúŸ[‹ú[ôY⁄Ÿ[äZ[ù]K BàYà
€€
H¬à‹ú[ú‘€€
 ¬àYŸ ∏ß!H€€‹ú[éà	ﬁ[Xõ€äBàH[ŸH¬àYŸ ∏¶®;Ó#»€›[õ›Ÿ[	ﬁ[Xõ€HX[ùX[€X[ù\ôYYYäBàBàHÿ]⁄
Nà^Ÿ\[€äH¬àYŸ ∏¶®;Ó#»\úõ‹àŸ[[ô»	ﬁ[Xõ€à	ŸKõY\‹ÿYŸ_HäBàBàBààYà
‹ú[ú‘€€à
H¬àYŸ º'ÈÓH\ôŸY	‹ú[ú‘€€‹ú[ôY⁄Ÿ[ä H€à⁄]›€àäBàBàHÿ]⁄
Nà^Ÿ\[€äH¬àYŸ ∏¶®;Ó#»‹ú[à\ôŸHòZ[Yà	ŸKõY\‹ÿYŸ_HäBàBàBàà äÇà
à\ö[ŸX»‹ú[àÿÿ[à\ö[ô»ù[ù[YKÇà
àÿ]⁄\»⁄Ÿ[ú»]òZ[Y»Ÿ[[ô\ôH›X⁄»[àÿ[]Çà
ã¬àö]ò]Hù[àÿÿ[ê[ôŸ[‹ú[ú Œà€€[òUÿ[]
H¬àûH¬àò[⁄Ÿ[êXÿ€›[ù»HÀôŸ]⁄Ÿ[êXÿ€›[ù 
Bàò[òX⁄ŸYZ[ù»Hﬁ[ò⁄õ€ö^ôY
›]\Àù⁄Ÿ[ú H¬à›]\Àù⁄Ÿ[úÀùò[Y\¬àôö[\à»]ú‹⁄][€ãö\”‹[àBàõX\»]õZ[ùBàù‘Ÿ]

BàBààò\à‹ú[ú—õ›[ôHàò\à‹ú[ú‘€€Hàà⁄Ÿ[êXÿ€›[ùÀôõ‹ëXX⁄»
Z[ù]JHOÇàÀ»⁄⁄\X›X[\›
\‹»[à	åHò[YH\Xÿ[JBàÀ»õ‹àY[YH⁄Ÿ[úÀ]ô[àçH€›[ôH⁄Y€öYöXÿ[ùàÀ»ô]\éà⁄⁄\Yà]H\»\‹Ÿ[ùX[Hô\õ¬àYà
]HåJHô]\õêõ‹ëXX⁄àÀ»⁄⁄\òX⁄ŸY‹⁄][€ú¬àYà
Z[ù[àòX⁄ŸYZ[ù Hô]\õêõ‹ëXX⁄àÀ»⁄⁄\””àYà
Z[ùOHî€ÃLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLàäHô]\õêõ‹ëXX⁄àà‹ú[ú—õ›[ô
 ¬àò[ﬁ[Xõ€H›]\Àù⁄Ÿ[ú÷€Z[ùOÀúﬁ[Xõ€ŒàZ[ùùZŸJ
BàYŸ º'ÈÓH‘îSàì’Sëà	ﬁ[Xõ€]OI]HZ[ùI€Z[ùùZŸJLä_KããàäBààûH¬àò[€€H^X›]‹ãúŸ[‹ú[ôY⁄Ÿ[äZ[ù]K BàYà
€€
H¬à‹ú[ú‘€€
 ¬àYŸ ∏ß!H‘îSà””à	ﬁ[Xõ€äBàH[ŸH¬àYŸ ∏¶®;Ó#»‘îSà—SêRSQà	ﬁ[Xõ€HŸ[X[ùX[HöXHù\]\àäBàBàHÿ]⁄
Nà^Ÿ\[€äH¬àYŸ ∏ßc‘îSàTîì‘éà	ﬁ[Xõ€H	ŸKõY\‹ÿYŸ_HäBàBàBààYà
‹ú[ú—õ›[ôà
H¬àYŸ º'ÈÓH‹ú[àÿÿ[éàõ›[ô	‹ú[ú—õ›[ô€€	‹ú[ú‘€€äBàH[ŸH¬àYŸ ∏ß!Hõ»‹ú[ôY⁄Ÿ[ú»õ›[ôäBàBàHÿ]⁄
Nà^Ÿ\[€äH¬àYŸ ∏¶®;Ó#»‹ú[àÿÿ[àòZ[Yà	ŸKõY\‹ÿYŸ_HäBà\úõ‹ìŸŸŸ\ãô\úõ‹äêõ›Ÿ\ùöXŸHãì‹ú[àÿÿ[à\úõ‹éà	ŸKõY\‹ÿYŸ_HãJBàBàBàà äÇà
àÿ[›[]HHò]»⁄Y€ò[ÿ€‹ôHõ‹àõ€››ò\[ùûHX⁄\⁄[€úÀÇà
à\»\»[ô\[ô[ùŸàå»ÿ€‹ôHH\Ÿ\»ò]»X\öŸ]⁄Y€ò[»€õKÇà
à\ŸY»[›»õ€››ò\òY\»]ô[à⁄[àå»ôZôX›»H⁄Ÿ[ãÇà
ã¬àö]ò]Hù[àÿ[›[]Põ€››ò\ÿ€‹ôJàù^Tô\‹›\ôT›à›XõKà\]ZY]U\Ÿà›XõKà[€Y[ù[Nà›XõKàõ€][]Nà›XõKà
Nà[ù¬àò\àÿ€‹ôHHÀ»ò\ŸHÿ€‹ôBààÀ»ù^Hô\‹›\ôH
[‹›[\‹ù[ù
Bàÿ€‹ôH
œH⁄[à¬àù^Tô\‹›\ôT›èHÃOàÃàù^Tô\‹›\ôT›èHåOàçBàù^Tô\‹›\ôT›èHLOàåàù^Tô\‹›\ôT›èHOàLà[ŸHOààBààÀ»\]ZY]Bàÿ€‹ôH
œH⁄[à¬à\]ZY]U\ŸèHLOàMBà\]ZY]U\ŸèHLOàLÇà\]ZY]U\ŸèHÃOàà\]ZY]U\ŸèHMLOàBà[ŸHOààBààÀ»[€Y[ù[Bàÿ€‹ôH
œH⁄[à¬à[€Y[ù[HèHåOàLà[€Y[ù[HèHLOà¬à[€Y[ù[HèHHOàà[€Y[ù[HèHOàÇà[ŸHOààBààÀ»õ€][]H[ò[H
€»õ€][HHö\⁄ﬁJBàÿ€‹ôHOH⁄[à¬àõ€][]HèHLOàLàõ€][]HèHÃOàBà[ŸHOààBààô]\õàÿ€‹ôKò€Ÿ\òŸR[äL
BàBüBÇãÀ»^[ú⁄[€àù[ò›[€àõ‹àõ‹õX][ô»›Xõ\¬úö]ò]Hù[à›XõKôõ]
X⁄[X[Œà[ùH
HHâKâŸX⁄[X[ﬂYàãôõ‹õX]
\ BÇãÀ»çKéKçN8†%ô\€€ôHH]ôHöXŸHõ‹àH[⁄Ÿ[à[àH–SQHö[‹ö]H‹ô\ÇãÀ»]H[öYöYY‹[à‹⁄][€ú»ÿ\ô\Ÿ\À€»›Xã]òY\à⁄X⁄—^]

Hÿ[ÇãÀ»ô]ô\à\ÿY‹ôYH⁄]HRHûHò[[ô»òX⁄»»[ùûTöXŸH
[ôô]\õö[ô¬ãÀ»”õ‹ô]ô\äH⁄[HHÿ\ô⁄›‹»Lç…Kà€›\òŸH‹ô\éÇãÀ»KàÀõ\›öXŸH
[‹›ôXŸ[ù^€‹òX€HX⁄ BãÀ»ãàÀö\›‹ûKõ\›
\›\ú⁄\›Yÿ[ôJBãÀ»Àà›Xã]òY\à\›ŸY[îöXŸH
⁄]€⁄[à»[€€ú⁄›»]X[]H»õYP⁄\
BãÀ»àÀú‹⁄][€ãô[ùûTöXŸH
ö[ò[ò[òX⁄»8†%ÿ[YH\»€ôZ]ö[›\äBö[ù\õò[ù[àô\€€ôS]ôTöXŸJŒà€€KõYôXﬁX€Xõ›ô]Kï⁄Ÿ[î›]JNà›XõH¬àò[‘öXŸHHÀõ\›öXŸKùZŸRYà»]àåBàŒàÀö\›‹ûKõ\›‹ìù[

OÀúöXŸU\ŸÀùZŸRYà»]àåBàYà
‘öXŸHOHù[	âà‘öXŸHàå
Hô]\õà‘öXŸBÇàò[Z[ùHÀõZ[ùàò[›XîöXŸHHûH¬à€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî⁄]€⁄[ïòY\êRKôŸ]X›]ôT‹⁄][€ú 
Bàôö\ú›‹ìù[»]õZ[ùOHZ[ùOÀõ\›ŸY[îöXŸOÀùZŸRYà»]àåBàŒà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀì[€€ú⁄›òY\êRKôŸ]X›]ôT‹⁄][€ú 
Bàôö\ú›‹ìù[»]õZ[ùOHZ[ùOÀõ\›ŸY[îöXŸOÀùZŸRYà»]àåBàŒà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀî]X[]UòY\êRKôŸ]X›]ôT‹⁄][€ú 
Bàôö\ú›‹ìù[»]õZ[ùOHZ[ùOÀõ\›ŸY[îöXŸOÀùZŸRYà»]àåBàŒà€€KõYôXﬁX€Xõ›ùåÀúÿ€‹ö[ôÀêõYP⁄\òY\êRKôŸ]X›]ôT‹⁄][€ú 
Bàôö\ú›‹ìù[»]õZ[ùOHZ[ùOÀõ\›ŸY[îöXŸOÀùZŸRYà»]àåBàHÿ]⁄
Œàõ›ÿXõJH»ù[BàYà
›XîöXŸHOHù[	âà›XîöXŸHàå
Hô]\õà›XîöXŸBÇàô]\õàÀú‹⁄][€ãô[ùûTöXŸBüBãÀ»ùZ[öYŸŸ\àMÕÕåçÕåNãÀ»ùZ[öYŸŸ\àMÕÕççNBãÀ»ùZ[öYŸŸ\àçKéKçNÇãÀ»çKéKçM^åM8†%‹[]ô[ÿ[\H€›[ù\àõ‹à\ö[ŸX»ù[][K][YYúò[YBãÀ»€X\ù⁄\ùÿÿ[úÀà]ô\»]ö[Hÿ€‹H
õ›[ú⁄YH€\‹»õ›Ÿ\ùöXŸJH€»BãÀ»‹[]ô[õÿŸ\‹’⁄Ÿ[êﬁX€J
Hù[ò›[€àÿ[àXÿŸ\‹»]à]ô\ûHL[ùõÿÿ][€ÇãÀ»ù[ú»€X\ù⁄\ùÿÿ[õô\ãúÿÿ[ä
H][KUà€»€ôŸ\ãZ‹ö^õ€à]\õú¬ãÀ»
›\	à[ôKŸYŸ\ÀXYÿ]õ›[òŸx†)äHÿ[àX›X[Hö\ôKÇúö]ò]Hò[€X\ù⁄\ùÿÿ[ê€›[ù\àHò]òKù][ò€€ò›\úô[ùò]€ZXÀê]€ZX”€ô 
BÇã äàçKåçÃŒ»8†%õÿŸ\‹À[]ô[Y[[ŒàH\òXõH]ô[ù€›[ùHÿ[õ€öXÿ[ôXùZ[\›ò[à€ãà
ã¬ö[ù\õò[ÿöôX›ÿ[õ€öXÿ[ôXùZ[Y[[ÕÃŒ»¬àõ€][Hò\àùZ[õ‹ë]ô[ùŒà[ùHLBüBÇã äàçKåçŒN8†%ôKZ[ùZŸH⁄[ô›ŒàHZ[ù]\»õ‹àHZ[ù[ôXYH€àHÿ]⁄\›[ŸHÿò\ŸS\◊Kà
ã¬ö[ù\õò[€€ú›ò[–U“Q“SïR—W—QT”T◊ÕŒNHS
àåÃÇã äà\ôKàçKåçŒN8†%H[ùZŸHY\H⁄[ô›»õ‹àHZ[ùà
ã¬ö[ù\õò[ù[à[ùZŸQY\ŒN
ÿ]⁄Yàõ€€X[ãò\ŸS\Œà€ô Nà€ô»BàYà
ÿ]⁄Y
HX^Ÿäò\ŸS\À–U“Q“SïR—W—QT”T◊ÕŒN
H[ŸHò\ŸS\¬