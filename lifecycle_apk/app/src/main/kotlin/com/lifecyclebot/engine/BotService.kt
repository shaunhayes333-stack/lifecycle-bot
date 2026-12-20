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
        // V5.0.8450 — the loop's sleep bounds (seconds); see pollMs8450.
        const val POLL_MIN_S_8450 = 3
        // V5.0.8772 — code audit (discovery F3): 5 s, the BotConfig default (was 8: the tuned value sat at the clamp, so every
        // price refresh, entry and label waited 8 s on a loop body of tens of ms).
        const val POLL_MAX_S_8450 = 5

        /** Pure (V5.0.8450): the seconds the bot loop sleeps for a configured [pollSeconds]. */
        fun pollSecondsFor8450(pollSeconds: Int): Int = pollSeconds.coerceIn(POLL_MIN_S_8450, POLL_MAX_S_8450)

        // V5.0.8872 — LIVE paper close-out cadence: look once a minute; retry an unpriced lot after 30 s, doubling to 10 min.
        private const val LIVE_PAPER_CHECK_MS_8872 = 60_000L
        private const val LIVE_PAPER_FIRST_RETRY_MS_8872 = 30_000L
        private const val LIVE_PAPER_MAX_RETRY_MS_8872 = 600_000L

        // V5.0.7884 — intake rug window bounds (Cortex Phase 0, Marks H1).
        private const val RUG_WINDOW_MAX_MS_7884 = 10L * 60_000L
        private const val RUG_NEWEST_MAX_AGE_MS_7884 = 120_000L
        // 8077: operator restored live participation. This is capability only:
        // each token must still pass its native setup, configured lane policy,
        // sealed FDG, capital, market integrity and execution authorities.
        fun manipulatedBuyerEnabled7609(): Boolean = true

        // V5.9.1355 P0.3 — WAIT-override dust-probe controls.
        // Below this liquidity a weak-WAIT candidate is hard-rejected from EXEC
        // (no probe) because there isn't enough depth to even exit a dust probe.
        // V5.9.1361 P0.6/volume — was 800.0, which blanket-blocked the large
        // fraction of fresh meme intake sitting under $800 liquidity (operator:
        // LANE_WAIT_OVERRIDE_BLOCKED=8984, projected exec/day collapsed to 107 vs
        // the 500-1000 doctrine floor). A 0.04x DUST probe is ~0.01-0.02 SOL
        // (~$2-4 notional) and exits cleanly against far less than $800 of depth,
        // so the old floor was killing learning volume, not protecting exitability.
        // Lower to $250: still enough to round-trip a dust position, but lets the
        // brain keep getting real outcomes on thin pockets (never-disable mandate:
        // weak pockets trade SMALL, never zero). This does NOT loosen normal-size
        // entry — zero-score normal buys stay hard-blocked below.
        // V5.9.1421 — QUALITY FLOOR (operator: "I want better and more quality
        // tokens. this isnt a pumpfun bot ... its the full sol network on the
        // memetrader"). Was 250.0 — which let $156-300 brand-new pump.fun rugs
        // buy a dust probe. On the FULL Solana network a token under ~$2.5K
        // liquidity is dust/rug, not a tradeable meme candidate. Raise the
        // buy-side floor so the meme lanes will not open ANY position (not even
        // a dust probe) below it. Discovery stays wide open (scanner unchanged);
        // this is purely the BUY decision self-selecting depth. -1 (unknown
        // liquidity) still passes — the zero-score gate handles those.
        private const val LANE_PROBE_MIN_LIQ_USD = 1_500.0  // V5.9.1429 2500->1500: re-admit legit $1.5-2.5K tokens (3424 sweet spot), still rejects sub-$1K rug spam

        // V5.0.6604 §SPECIALIST_CONSENSUS_GATE (troubleshoot_agent P0 fix).
        //   Min UnifiedPolicyHead.predictWinProb required for a MEME specialist
        //   to be elected as primary/rescue owner once its lane head has
        //   graduated to AUTHORITATIVE. Below this floor the head itself has
        //   voted the candidate as a loser; specialist affinity must not
        //   overrule the learned negative signal.
        private const val SPECIALIST_MIN_PWIN_6604 = 0.45

        // V5.9.1455 — TICK-TIME catastrophic loss floor for memes (Moonshot/ShitCoin).
        // Evaluated INSIDE the 1Hz openPositionTickLoop on every fresh price → no
        // 2s hotExit / 30s sweep slippage window. The lane-specific HARD_FLOOR_STOP
        // (=-15) is retained as the slow-path backstop; this is the fast-path
        // catastrophic kill-switch. Tighter (-10) at operator directive after a
        // -29.4% real-money fill on a -15% stop (V5.9.1454 dump).
        private const val TICK_HARD_FLOOR_PCT = -10.0
        /** V5.0.7739 — round-trip cost a plan's first target must clear before it banks half. */
        private const val PLAN_COST_PCT_7739 = 4.0
        private const val RUNNER_LANE_FLOOR_PCT_7330 = -15.0
        /**
         * V5.0.7696 — the 500ms rapid monitor's NEGATIVE fluid stop is
         * -(cfg.stopLossPct × volatilityMult): with the default 10 and a calm
         * tape that is -8.5, tighter than a runner lane's own first-phase -10
         * (MoonshotTraderAI EARLY_TIGHT_STOP_PCT_7696) and far tighter than its
         * -15 floor. 5.0.7693: MOONSHOT_LUNAR RAPID_FLUID_STOP=42 in ten minutes.
         * On a runner lane a negative fluid stop may not sit above -10; the
         * lane's own stops and the catastrophe/hard-floor exits own that band.
         */
        private const val RUNNER_LANE_MIN_FLUID_STOP_PCT_7696 = -10.0

        // Dust-probe size multiplier (applied via qualityPenalty) — tiny, so a
        // weak/blind context can still generate a labelled learning sample
        // without spraying full-size capital into it.
        private const val LANE_DUST_PROBE_SIZE_MULT = 0.04
        // V5.9.1466 — PROBE GRADUATION (spec item 8). A probe that shows a real
        // confirmation tick (liquidity materially rising vs first-seen baseline) is
        // no longer dead-end dust — it graduates to a larger (still capped) size so
        // confirmed flow finally gets meaningful exposure. ~5× the dust floor but
        // still a fraction of a normal buy; the additive-confidence model + lane
        // caps keep full size gated on real conviction.
        private const val LANE_CONFIRMED_PROBE_SIZE_MULT = 0.20
        private const val PROBE_GRADUATION_LIQ_RISE_FRAC = 0.40  // +40% liq vs first-seen = a confirmation tick
        @Volatile private var _instance: java.lang.ref.WeakReference<BotService>? = null
        // V5.9.384 — one-shot flag so BacktestEngine.logAssetClassBaseline
        // doesn't rerun on every service restart within the same process
        // (was allocating all 5784 trades × 6 replays each time).
        @Volatile private var sessionBacktestRan: Boolean = false
        var instance: BotService?
            get() = _instance?.get()
            set(value) { _instance = if (value != null) java.lang.ref.WeakReference(value) else null }
        const val ACTION_START  = "com.lifecyclebot.START"
        const val ACTION_STOP   = "com.lifecyclebot.STOP"
        // V5.9.675 — Doze-proof loop heartbeat. Fired by AlarmManager every
        // 60s via setAlarmClock + setExactAndAllowWhileIdle dual pattern.
        // The handler in onStartCommand checks lastBotLoopTickMs and force-
        // restarts the loop coroutine if it has gone silent for >180s.
        const val ACTION_LOOP_HEARTBEAT = "com.lifecyclebot.LOOP_HEARTBEAT"
        const val EXTRA_USER_REQUESTED = "com.lifecyclebot.USER_REQUESTED"
        const val EXTRA_STOP_SOURCE = "com.lifecyclebot.STOP_SOURCE"
        const val EXTRA_UI_STOP_CONFIRMED = "com.lifecyclebot.UI_STOP_CONFIRMED"
        // V5.9.1081 — separates the stuck-loop force-restart rescue from the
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

        // V5.9.721 — global shutdown flag so all traders can skip heavy AI
        // learning in their closePosition() fast paths during bot stop.
        // Set to true at the START of stopBot(), cleared on startBot().
        @Volatile var isShuttingDown: Boolean = false

        // V5.0.6504 §5 — one-shot latch (mint:entryTime key) so the
        // PAPER_STALE_ZOMBIE_SCRATCH_EXIT lifecycle line + requestSell fire
        // EXACTLY ONCE per eligible position. Cleared by prunePaperZombieLatch
        // when the mint closes so a legitimate re-open + re-timeout still
        // works.
        val paperStaleZombieLatch6504: java.util.concurrent.ConcurrentHashMap.KeySetView<String, Boolean> =
            java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

        // V5.9.1165 — permanent-runtime stop contract.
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

        // ═══════════════════════════════════════════════════════════════
        // PIPELINE DEBUG HELPERS - trace exactly why tokens don't buy
        // ═══════════════════════════════════════════════════════════════
        const val DEBUG_PIPELINE = true

        // ═══════════════════════════════════════════════════════════════
        // V5.9.340: MARKET TRADER MASTER KILL-SWITCH
        // User directive: disable the Market Trader completely while we
        // rewire the AATE scoring/learning stack to match the build
        // #1920-#1947 behavior. This does NOT touch any live buy/sell
        // path — it simply forces every Markets sub-trader into the
        // "disabled" state so none of them scan, score, or open new
        // positions. Existing positions still close through their
        // normal exit paths. Flip to false to re-enable.
        // ═══════════════════════════════════════════════════════════════
        const val MARKET_TRADER_KILL_SWITCH = false  // V5.9.362 — reinstated; switches in Settings now drive enable/disable per trader

        /**
         * V5.9.614 — AntiChokeManager safety hook. When the choke goes RECOVERY
         * because the watchlist is choked with unpriced pump.fun firehose mints,
         * trigger a soft scanner reset so cooldown/saturation maps clear and
         * the discovery feed can re-prioritise. Soft only — never clears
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
         * V5.9.362 — runtime re-apply of the Markets Trader switches. Called
         * from MainActivity right after the Settings sheet save, so toggling
         * Perps/Stocks/Commodities/Metals/Forex/Alts in the UI takes effect
         * without a service restart. The MARKET_TRADER_KILL_SWITCH constant
         * is honoured so dev builds can still globally suppress the stack.
         */
        fun reapplyMarketsTraderSwitches(ctx: android.content.Context) {
            val cfg = com.lifecyclebot.data.ConfigStore.load(ctx)
            val kill = MARKET_TRADER_KILL_SWITCH
            // V5.0.6526 §TRADER_RUNTIME_PLAN — one derivation. reapply()
            // and startBot() both consume this so drift between the two
            // paths is physically impossible.
            val plan = com.lifecyclebot.engine.truth.TraderRuntimePlan6526.from(
                cfg = cfg, marketsKill = kill, marketsLaneOnFn = { isMarketsLaneEnabled(it) },
            )
            val marketsOn = plan.marketsLaneOn
            // V5.0.8797 — the Solana markets traders are retired (RetiredMarkets8797): their entries stay off.
            com.lifecyclebot.perps.RetiredMarkets8797.disableEntries()
            // Stop PerpsExecutionEngine immediately when Markets master toggle is turned off
            if (!marketsOn) {
                try {
                    if (com.lifecyclebot.perps.PerpsExecutionEngine.isRunning()) {
                        com.lifecyclebot.perps.PerpsExecutionEngine.stop()
                        ErrorLogger.info("BotService", "📴 reapply: Markets OFF — PerpsExecutionEngine stopped")
                        instance?.addLog("📴 Markets Trader toggled OFF — engine stopped")
                    }
                } catch (_: Exception) {}
            }
            val cryptoUniverseOn = plan.cryptoUniverseOn
            try { com.lifecyclebot.perps.CryptoAltTrader.setEnabled(cryptoUniverseOn) } catch (_: Exception) {}
            // V5.0.7515 — the registry discovery/reaper clock is part of the
            // Crypto Universe runtime, so it shares the same canonical plan.
            try {
                if (cryptoUniverseOn) com.lifecyclebot.perps.DynamicAltTokenRegistry.startBackgroundDiscovery()
                else com.lifecyclebot.perps.DynamicAltTokenRegistry.stopBackgroundDiscovery()
            } catch (_: Exception) {}
            try {
                // V5.0.6526 — publish the WHOLE canonical enabled set from
                // the plan so reapply() and startBot() agree on the exact
                // authority payload. The old code mutated only the CRYPTO
                // bit of the previous snapshot which left stale entries
                // when the operator toggled other lanes mid-session.
                com.lifecyclebot.engine.EnabledTraderAuthority.publish(plan.enabledTraderSet())
            } catch (_: Exception) {}
            if (!cryptoUniverseOn) {
                try