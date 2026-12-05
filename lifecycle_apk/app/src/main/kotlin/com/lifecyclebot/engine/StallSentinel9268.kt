package com.lifecyclebot.engine

import android.content.Context
import android.content.Intent

/**
 * V5.0.9268 §A_STALLED_BOT_RESTARTS_ITSELF
 *
 * Owner, 5 Dec 12:44: "until it went backwards it was identifying better trades. look at all of the logs i sent in full".
 * The 4-5 Dec logs hour by hour (launch-hour export of 5 Dec 10:15, Brisbane): lane decisions 23:00 65,235 · 00:00 54,726 ·
 * 01:00 23,440 (ANR 01:18, restart) · 02:00 10,894 · 03:00-05:43 none (9 coins heard in 04:00, none decided) until the owner
 * force-stopped it at 05:43 · 06:00 38,759 · 07:00 7,903 (OutOfMemoryError 07:50) · 08:00-10:00 ~2,000 until the owner's
 * restart. Ym25nycT (MOONSHOT, bought 02:04, two partials at +35 %) sat in the frozen process 3 h 20 min and was sold at -97 %
 * on the restart (-0.0197 SOL net). ServiceWatchdog's heartbeat rescue did not fire: the process and its loop were alive.
 *
 * A thread of its own reads the lane-decision counter (ForwardReturnLabeler7731.observedCount9268: every lane verdict, admit
 * or refuse) every 30 s. When the bot is meant to be running (not manually stopped), has been up [GRACE_MS_9268], and no lane
 * has decided anything for [SILENT_MS_9268], the process restarts itself the way a crash does (AATEApp's resurrection): an
 * alarm-clock start of BotService in 3 s, then the process ends. Held positions come back through the existing wallet
 * recovery and their exits. At most once per [GAP_MS_9268]; every restart is kept (count, time, silence) for the report.
 */
object StallSentinel9268 {
    internal const val TICK_MS_9268 = 30_000L
    internal const val GRACE_MS_9268 = 20L * 60_000L
    internal const val SILENT_MS_9268 = 10L * 60_000L
    internal const val GAP_MS_9268 = 30L * 60_000L
    private const val PREFS_9268 = "stall_sentinel_9268"

    @Volatile private var started = false
    @Volatile private var lastCount = -1L
    @Volatile private var lastChangeMs = 0L
    @Volatile private var startMs = 0L

    /**
     * Pure: restart now? [intended] the bot is meant to run; [upMs] process uptime; [silentMs] since the last lane decision;
     * [sinceLastRestartMs] since this sentinel last restarted (Long.MAX_VALUE when never).
     */
    internal fun shouldRestart9268(intended: Boolean, upMs: Long, silentMs: Long, sinceLastRestartMs: Long): Boolean =
        intended && upMs >= GRACE_MS_9268 && silentMs >= SILENT_MS_9268 && sinceLastRestartMs >= GAP_MS_9268

    /** AATEApp.onCreate (main process only). */
    fun start9268(ctx: Context) {
        if (started) return
        started = true
        val app = ctx.applicationContext
        startMs = System.currentTimeMillis()
        lastChangeMs = startMs
        Thread({
            while (true) {
                try { Thread.sleep(TICK_MS_9268) } catch (_: InterruptedException) {}
                try { tick9268(app, System.currentTimeMillis()) } catch (_: Throwable) {}
            }
        }, "stall-sentinel-9268").apply { isDaemon = true; priority = Thread.MAX_PRIORITY; start() }
    }

    private fun intended9268(app: Context): Boolean = try {
        val p = app.getSharedPreferences(BotService.RUNTIME_PREFS, Context.MODE_PRIVATE)
        p.getBoolean(BotService.KEY_WAS_RUNNING_BEFORE_SHUTDOWN, false) && !p.getBoolean(BotService.KEY_MANUAL_STOP_REQUESTED, false)
    } catch (_: Throwable) { false }

    private fun tick9268(app: Context, nowMs: Long) {
        val c = com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.observedCount9268()
        if (c != lastCount) { lastCount = c; lastChangeMs = nowMs }
        val prefs = app.getSharedPreferences(PREFS_9268, Context.MODE_PRIVATE)
        val lastRestart = prefs.getLong("lastAt", 0L)
        val since = if (lastRestart > 0L) nowMs - lastRestart else Long.MAX_VALUE
        if (!shouldRestart9268(intended9268(app), nowMs - startMs, nowMs - lastChangeMs, since)) return
        val silentMin = (nowMs - lastChangeMs) / 60_000L
        // committed before the process ends: the next report reads it
        prefs.edit().putLong("lastAt", nowMs).putInt("count", prefs.getInt("count", 0) + 1)
            .putLong("lastSilentMin", silentMin).putLong("lastUpMin", (nowMs - startMs) / 60_000L).commit()
        try { ErrorLogger.warn("StallSentinel9268", "no lane decision for $silentMin min with the bot meant to run: restarting the process") } catch (_: Throwable) {}
        try {
            val am = app.getSystemService(android.app.AlarmManager::class.java)
            val start = Intent(app, BotService::class.java).apply { action = BotService.ACTION_START }
            val pi = android.app.PendingIntent.getService(app, 9268, start,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
            val showPi = android.app.PendingIntent.getActivity(app, 9269, Intent(app, com.lifecyclebot.ui.MainActivity::class.java),
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
            am?.setAlarmClock(android.app.AlarmManager.AlarmClockInfo(nowMs + 3_000L, showPi), pi)
        } catch (_: Throwable) {}
        try { Thread.sleep(500L) } catch (_: InterruptedException) {}
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    fun statusLine9268(): String {
        val app = try { com.lifecyclebot.AATEApp.appContextOrNull() } catch (_: Throwable) { null }
        val p = try { app?.getSharedPreferences(PREFS_9268, Context.MODE_PRIVATE) } catch (_: Throwable) { null }
        val now = System.currentTimeMillis()
        val lastAt = p?.getLong("lastAt", 0L) ?: 0L
        return "stallSentinel9268[restarts=${p?.getInt("count", 0) ?: 0} last=${if (lastAt > 0L) "${(now - lastAt) / 60_000L}min ago after " +
            "${p?.getLong("lastSilentMin", 0L)}min silent (up ${p?.getLong("lastUpMin", 0L)}min)" else "never"} " +
            "lastDecisionAgoS=${if (lastChangeMs > 0L) (now - lastChangeMs) / 1000L else -1} rule=bot meant to run, up 20 min+, no lane " +
            "decision for 10 min -> the process restarts like a crash (BotService in 3 s; positions return through wallet recovery); " +
            "at most once per 30 min]"
    }
}
