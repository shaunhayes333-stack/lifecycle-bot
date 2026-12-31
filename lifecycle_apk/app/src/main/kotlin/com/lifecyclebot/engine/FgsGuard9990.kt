package com.lifecyclebot.engine

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import java.io.File

/**
 * V5.0.9990 §THE_BOT_STAYS_A_FOREGROUND_SERVICE (R633) — owner, 31 Dec 2026: "definitely chokes out still.the report generation
 * kills the bot completely"; coordinator: the bot's service is a foreground service the whole time the bot runs.
 *
 * Android's own exit records in the owner's reports: the 9969 process (restarted by StallSentinel9268 at 23:36 on 31 Dec) traded,
 * then from about 00:07 it was "unimportant" for 44 minutes while using 67 % of a core, and Android killed it at 00:51
 * ("EXCESSIVE_RESOURCE_USAGE ... excessive cpu 201880 during 300064 dur=2645728 limit=2", importance CACHED). Android only makes
 * that kill at process state HOME or lower, which a process holding a foreground service never reaches. Six more such kills
 * between 28 and 31 Dec, each with importance CACHED. Whatever dropped the foreground service, the process's own state shows it.
 *
 * A thread of its own reads the process's importance from Android every [TICK_MS_9990] (ActivityManager.getMyMemoryState). While
 * the bot is meant to run (not manually stopped) and its loop is running, an importance past PERCEPTIBLE means no foreground service
 * holds the process: the guard sends BotService the heartbeat start it already answers with startForeground (ensureAlwaysOn), at
 * most once per [REASSERT_GAP_MS_9990]. Every change of importance, every loss, every reassert, and every startForeground and
 * stopForeground the service makes is written to [FILE_9990] in the app's files, which outlives a killed process: the next report
 * prints the earlier processes' lines beside Android's exit records, so the next loss names itself.
 */
object FgsGuard9990 {
    private const val FILE_9990 = "fgs_9990.log"
    internal const val TICK_MS_9990 = 10_000L
    internal const val REASSERT_GAP_MS_9990 = 30_000L
    private const val KEEP_LINES_9990 = 300
    private const val TRIM_AT_9990 = 600

    @Volatile private var started9990 = false
    @Volatile private var app9990: Context? = null
    @Volatile private var lastImportance9990 = -1
    @Volatile private var lastReassertMs9990 = 0L
    @Volatile private var lost9990 = 0
    @Volatile private var reasserts9990 = 0
    @Volatile private var lostSinceMs9990 = 0L
    @Volatile private var lines9990 = -1
    private val pid9990 = android.os.Process.myPid()

    /** Pure: does this importance mean no foreground service (or visible screen) holds the process? */
    internal fun unheld9990(importance: Int): Boolean = importance > ActivityManager.RunningAppProcessInfo.IMPORTANCE_PERCEPTIBLE

    /** Pure: should the guard put the foreground service back now? */
    internal fun shouldReassert9990(intended: Boolean, running: Boolean, importance: Int, sinceLastMs: Long): Boolean =
        intended && running && unheld9990(importance) && sinceLastMs >= REASSERT_GAP_MS_9990

    /** AATEApp.onCreate, main process only. */
    fun start9990(ctx: Context) {
        if (started9990) return
        started9990 = true
        app9990 = ctx.applicationContext
        note9990("PROCESS_START", "sdk=${android.os.Build.VERSION.SDK_INT}")
        Thread({
            while (true) {
                try { Thread.sleep(TICK_MS_9990) } catch (_: InterruptedException) {}
                try { tick9990(System.currentTimeMillis()) } catch (_: Throwable) {}
            }
        }, "fgs-guard-9990").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }

    private fun intended9990(app: Context): Boolean = try {
        val p = app.getSharedPreferences(BotService.RUNTIME_PREFS, Context.MODE_PRIVATE)
        p.getBoolean(BotService.KEY_WAS_RUNNING_BEFORE_SHUTDOWN, false) && !p.getBoolean(BotService.KEY_MANUAL_STOP_REQUESTED, false)
    } catch (_: Throwable) { false }

    private fun tick9990(nowMs: Long) {
        val app = app9990 ?: return
        val info = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        val imp = info.importance
        val running = try { BotService.status.running } catch (_: Throwable) { false }
        val svc = BotService.instance
        val flag = svc?.serviceForegroundActive6487 == true
        if (imp != lastImportance9990) {
            note9990("IMPORTANCE", "$lastImportance9990->$imp running=$running service=${svc != null} fgFlag=$flag")
            lastImportance9990 = imp
        }
        val intended = intended9990(app)
        if (intended && running && unheld9990(imp)) {
            if (lostSinceMs9990 == 0L) { lostSinceMs9990 = nowMs; lost9990++ }
        } else lostSinceMs9990 = 0L
        if (!shouldReassert9990(intended, running, imp, nowMs - lastReassertMs9990)) return
        lastReassertMs9990 = nowMs
        reasserts9990++
        note9990("FGS_LOST_REASSERT", "importance=$imp service=${svc != null} fgFlag=$flag lostForS=${(nowMs - lostSinceMs9990) / 1000}")
        try { PipelineHealthCollector.labelInc("FGS_LOST_REASSERT_9990") } catch (_: Throwable) {}
        try {
            val i = Intent(app, BotService::class.java).apply {
                action = BotService.ACTION_LOOP_HEARTBEAT
                putExtra(BotService.EXTRA_USER_REQUESTED, false)
            }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) app.startForegroundService(i) else app.startService(i)
        } catch (t: Throwable) {
            note9990("FGS_REASSERT_SEND_FAILED", "${t.javaClass.simpleName}: ${t.message?.take(160)}")
        }
    }

    /** One line in [FILE_9990]: this process's time, pid, site and detail. Never throws. */
    fun note9990(site: String, detail: String) {
        val app = app9990 ?: com.lifecyclebot.AATEApp.appContextOrNull() ?: return
        try {
            val f = File(app.filesDir, FILE_9990)
            val t = java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())
            synchronized(this) {
                if (lines9990 < 0) lines9990 = if (f.isFile) f.readLines().size else 0
                f.appendText("$t pid=$pid9990 $site $detail\n")
                lines9990++
                if (lines9990 > TRIM_AT_9990) {
                    val keep = f.readLines().takeLast(KEEP_LINES_9990)
                    f.writeText(keep.joinToString("\n", postfix = "\n"))
                    lines9990 = keep.size
                }
            }
        } catch (_: Throwable) {}
    }

    /** The report's lines: the earlier processes' last [n] records, then this process's state. */
    fun block9990(n: Int = 15): String {
        val app = app9990 ?: com.lifecyclebot.AATEApp.appContextOrNull()
        val earlier = try {
            app?.let { File(it.filesDir, FILE_9990) }?.takeIf { it.isFile }?.readLines()
                ?.filter { !it.contains(" pid=$pid9990 ") }?.takeLast(n).orEmpty()
        } catch (_: Throwable) { emptyList() }
        val sb = StringBuilder()
        sb.append("  fgsGuard9990[importance=").append(lastImportance9990).append(" lostNow=").append(lostSinceMs9990 > 0L)
            .append(" losses=").append(lost9990).append(" reasserts=").append(reasserts9990)
            .append(" rule=bot meant to run and looping, importance past PERCEPTIBLE (no foreground service) -> BotService heartbeat")
            .append(" start (startForeground), at most every 30 s; every change kept in files/fgs_9990.log]\n")
        if (earlier.isEmpty()) sb.append("  earlier processes' foreground-service record (§9990): none kept\n")
        else {
            sb.append("  earlier processes' foreground-service record (§9990), last ").append(earlier.size).append(":\n")
            earlier.forEach { sb.append("    ").append(it).append('\n') }
        }
        return sb.toString()
    }
}
