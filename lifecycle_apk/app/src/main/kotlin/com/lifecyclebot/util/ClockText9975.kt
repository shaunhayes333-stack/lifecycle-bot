package com.lifecyclebot.util

/**
 * V5.0.9975 — "HH:mm:ss" of a wall time in the phone's time zone, without a SimpleDateFormat. BotService.addLog made a new
 * SimpleDateFormat (calendar, symbols, compiled pattern) for every line of the log feed: 1.0 % of the running app frames on
 * 5.0.9969. Same text, eight characters, one String.
 */
object ClockText9975 {
    fun hms(ms: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): String {
        val local = ms + zone.getOffset(ms)
        val sec = Math.floorMod(Math.floorDiv(local, 1_000L), 86_400L).toInt()
        val h = sec / 3_600; val m = sec / 60 % 60; val s = sec % 60
        val c = CharArray(8)
        c[0] = '0' + h / 10; c[1] = '0' + h % 10; c[2] = ':'; c[3] = '0' + m / 10; c[4] = '0' + m % 10; c[5] = ':'
        c[6] = '0' + s / 10; c[7] = '0' + s % 10
        return String(c)
    }
}
