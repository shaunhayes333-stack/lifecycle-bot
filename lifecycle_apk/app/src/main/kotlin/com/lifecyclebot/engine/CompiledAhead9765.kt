package com.lifecyclebot.engine

import android.content.Context

/**
 * V5.0.9765 §THE_TRADING_CODE_IS_COMPILED_BEFORE_IT_RUNS — owner, 27 Dec 2026: "theres others things than rust we can use! ... just
 * make sure they are andriod compatible". The APK is installed by hand, so no store profile comes with it: Android interprets the
 * whole trader at first and compiles a method only after it has run many times, again in every new process. The APK now carries a
 * baseline profile (src/main/baseline-prof.txt); androidx.profileinstaller hands it to Android at start. Android would act on it
 * only when the phone is idle and charging, which a phone that trades all day seldom is, so on Android 9 to 13 the app asks the
 * package manager once a build to compile this app itself: charging, no live position open, ten minutes after start. It runs in
 * Android's own process; the machine code is used from the next start of the app. A refusal or a failure changes nothing.
 */
internal object CompiledAhead9765 {
    private const val PREFS = "compiled_ahead_9765"
    private const val FIRST_LOOK_MS = 10L * 60_000L
    private const val LOOK_MS = 5L * 60_000L
    private const val MAX_TRIES = 3
    @Volatile private var state = "not started"
    private val started = java.util.concurrent.atomic.AtomicBoolean()

    /** Pure: may the app ask for its own compile now? */
    internal fun mayAsk(sdk: Int, charging: Boolean, liveOpen: Int, tries: Int, done: Boolean): Boolean =
        sdk in 28..33 && charging && liveOpen == 0 && tries < MAX_TRIES && !done

    fun start(ctx: Context, version: String) {
        if (!started.compareAndSet(false, true)) return
        val app = ctx.applicationContext
        val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (p.getString("version", null) != version) p.edit().clear().putString("version", version).apply()
        val sdk = android.os.Build.VERSION.SDK_INT
        if (p.getBoolean("done", false)) { state = "compiled ${p.getLong("ms", 0L)}ms, in use"; return }
        if (sdk !in 28..33) { state = "left to Android (sdk $sdk)"; return }
        state = "waiting for the charger with no live position"
        Thread(null, { look(app, p, sdk) }, "compile-ahead-9765", 128L * 1024L).apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }

    private fun look(app: Context, p: android.content.SharedPreferences, sdk: Int) {
        try {
            Thread.sleep(FIRST_LOOK_MS)
            while (true) {
                val tries = p.getInt("tries", 0)
                if (tries >= MAX_TRIES) { state = "refused or failed $tries times: ${p.getString("last", "-")}"; return }
                val charging = (app.getSystemService(Context.BATTERY_SERVICE) as? android.os.BatteryManager)?.isCharging ?: false
                if (mayAsk(sdk, charging, com.lifecyclebot.engine.truth.LiveConcentrationDoctrine7697.liveOpenCount(), tries, false)) {
                    p.edit().putInt("tries", tries + 1).commit()   // counted first: a kill during the compile must not repeat it for ever
                    val at = android.os.SystemClock.elapsedRealtime()
                    state = "compiling"
                    val said = compile(app.packageName)
                    val ms = android.os.SystemClock.elapsedRealtime() - at
                    p.edit().putString("last", said).putLong("ms", ms).putBoolean("done", said == "Success").apply()
                    state = if (said == "Success") "compiled ${ms}ms, used from the next start of the app" else "said: $said"
                    if (said == "Success") return
                }
                Thread.sleep(LOOK_MS)
            }
        } catch (_: InterruptedException) {
        } catch (t: Throwable) { state = "stopped: ${t.javaClass.simpleName}" }
    }

    private fun compile(pkg: String): String {
        val proc = ProcessBuilder("/system/bin/cmd", "package", "compile", "-m", "speed-profile", "-f", pkg).redirectErrorStream(true).start()
        try {
            proc.outputStream.close()
            val said = proc.inputStream.bufferedReader().use { it.readText() }.trim().take(120)
            proc.waitFor()
            return said.ifEmpty { "no answer (${proc.exitValue()})" }
        } finally { proc.destroy() }
    }

    fun line(): String = "compiledAhead9765{$state}"
}
