package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.ForwardCheckpoint8401
import com.lifecyclebot.engine.truth.ForwardReturnLabeler7731
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Aate8013GradingScheduleTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private val h = 3_600_000L

    @Test fun theOwnersScheduleAndBeyond() {
        val f = src("engine/truth/ForwardReturnLabeler7731.kt")
        // V5.0.8040 — owner's schedule: 1 m / 5 m labels, then 1 h, 4 h, 24 h and beyond for coins worth watching.
        // superseded by V5.0.8357 — owner's schedule restores the 15-minute checkpoint ahead of the hour (1m, 5m, 15m, 1h, 4h, 24h, then 48h/72h/7d on tokenomics)
        // superseded by V5.0.8416 — owner: 5m, 15m, 30m, 1h, 4h, 24h; from 30m only coins worth following. Indices 0=15m 1=30m 2=1h 3=4h 4=24h
        assertTrue(f.contains("longArrayOf(15L * 60_000L, 30L * 60_000L, 60L * 60_000L, 4L * 3_600_000L, 24L * 3_600_000L)"))
        assertTrue(ForwardReturnLabeler7731.scheduleOpen8013(0, 1 * h))
        assertTrue(ForwardReturnLabeler7731.scheduleOpen8013(4, 20 * h))      // the 4 h checkpoint passed, 24 h next
        assertFalse(ForwardReturnLabeler7731.scheduleOpen8013(5, 2 * h))      // schedule finished
        assertFalse(ForwardReturnLabeler7731.scheduleOpen8013(4, 30 * h))     // past the 24 h checkpoint's grace
    }

    @Test fun followedCoinsSurviveRestartsAndLeavingTheWatchlist() {
        val f = src("engine/truth/ForwardReturnLabeler7731.kt")
        // 8521: age alone cannot remove unfinished work. Followed coins have persistence priority;
        // only a durable terminal disposition transfers ownership away from the pending snapshot.
        val selectionStart = f.indexOf("private fun selectedPending8401(")
        val encodingStart = f.indexOf("private fun encodePending7735(", selectionStart)
        assertTrue(selectionStart >= 0 && encodingStart > selectionStart)
        val selection = f.substring(selectionStart, encodingStart)
        assertTrue(selection.contains(".filterNot { terminalOutbox8395.containsKey(terminalKey8395(it)) }"))
        assertTrue(selection.contains("compareByDescending<Obs> { followed8013(it, nowMs) }.thenByDescending { it.atMs }"))
        assertFalse("pending ownership cannot expire just because a checkpoint is being saved", selection.contains("H240_MS_7731"))
        assertTrue(f.contains("val selected = selectedPending8401(now)"))
        assertTrue(f.contains("encodePending7735(now, selected)"))
        // 9314 integration: the row visitor replaced forEach. Exercise the real saved-row
        // owner at both expiry boundaries instead of pinning its local return label.
        assertFollowedRestore8013()
        // superseded by V5.0.8291 — the checkpoint still asks for an off-watch mark, its due time now carries the off-watch rank.
        assertTrue(f.contains("else if (checkpointDue8013(o, age)) dueUnpriced7737.add(o.mint to com.lifecyclebot.engine.cortex.CortexLabelFeed8291.offWatchKey8291(rank8291, o.atMs + CK_MS_7997[o.ck7997]))"))
        // superseded by V5.0.8395: a followed coin's bounded deadline is its last checkpoint (R2), and a 240 booking keeps it while followed.
        // superseded by V5.0.8397 — the 240 booking moved into completeHour8397 (recovered and on-time hours share continuation
        // rules); restored V5.0.8418 (42d5f61fd had turned the 8395 note into a plain comment).
        assertTrue(f.contains("else -> CK_MS_7997.last() + LOST_GRACE_MS_7731"))
        val recoveryStart = f.indexOf("private fun recoveredHorizon8397(")
        val hourStart = f.indexOf("private fun completeHour8397(")
        val expiryStart = f.indexOf("private fun expired8395(")
        assertTrue(recoveryStart >= 0 && hourStart > recoveryStart && expiryStart > hourStart)
        val recovery = f.substring(recoveryStart, hourStart)
        val hour = f.substring(hourStart, expiryStart)
        assertTrue(f.contains("recoveredHorizon8397(key, o, recovered, nowMs)"))
        assertTrue(recovery.contains("completeHour8397(key, o, net, gross, stop, bookable = true, observed9480 = recovered.observedAtMs)"))
        assertTrue(f.contains("completeHour8397(key, o, net, gross, stop7997, horizonOpen7809(observedAge8521, hourTargetMs8592), mark8386.observedAtMs)"))   // V5.0.8592 — hour lanes complete at their 15m target
        assertTrue(hour.contains("val follow = !stop && keepRunning7997(o, gross)"))
        assertTrue(hour.contains("bookTwoForty7944(o, net, gross, observed9480, deferExit8006 = follow)"))
        // 8851: qualifying continuation is now a block that also freezes ownership of
        // the later 1h/4h/24h grades; the old one-line else no longer exists.
        assertTrue(hour.contains("if (!follow) pending.remove(key, o) else {"))
        assertTrue(hour.contains("o.qualifiedLong8851 = true"))
        assertTrue(hour.contains("extended7997.incrementAndGet()"))
        assertTrue(f.contains("o.feats7972 = f[30].split('\\u0002').filter { it.isNotBlank() }"))
        val c = src("engine/cortex/Cortex7885.kt")
        // superseded by V5.0.9729 — the graded rows are written straight after the pending rows, before the dictionary both use (restore reads members by name).
        assertTrue(c.contains("arr.append(\"],\\\"g8013\\\":[\")") && c.indexOf("arr.append(\"],\\\"g8013\\\":[\")") < c.indexOf("gradedRows.forEach { (k, g) ->"))
        assertTrue(c.contains("restoreGraded8013(root, dict, nowMs)"))
    }

    private fun assertFollowedRestore8013() {
        val owner = ForwardReturnLabeler7731
        fun field(target: Any, name: String) = target.javaClass.getDeclaredField(name).apply { isAccessible = true }
        fun get(target: Any, name: String): Any? = field(target, name).get(target)
        fun set(target: Any, name: String, value: Any) { field(target, name).set(target, value) }
        fun call(name: String, vararg args: Any): Any? = owner.javaClass.declaredMethods
            .single { it.name == name && it.parameterCount == args.size }
            .apply { isAccessible = true }.invoke(owner, *args)
        @Suppress("UNCHECKED_CAST")
        fun map(name: String) = get(owner, name) as MutableMap<String, Any>

        val maps = listOf("pending", "lastSeenAt", "lateFirst8153", "pendingMints8475", "terminalOutbox8395")
            .associateWith { HashMap(map(it)) }
        val now = 100L * h
        val grace = 10L * 60_000L
        val constructor = Class.forName("${owner.javaClass.name}\$Obs").declaredConstructors
            .single { it.parameterCount == 13 }.apply { isAccessible = true }
        fun observation(mint: String, age: Long, completed: Boolean, checkpoint: Int): Any {
            val row = constructor.newInstance(mint, "TEST", "TEST_8013", "TEST", "MOONSHOT",
                true, 50, "TEST", "TEST", "TEST", 1.0, 3.0, now - age)
            set(row, "done15", true); set(row, "done60", true); set(row, "done240", completed)
            set(row, "ck7997", checkpoint)
            set(row, "bookedNet7997", 25.0); set(row, "bookedGross7997", 28.0)
            return row
        }
        try {
            maps.keys.forEach { map(it).clear() }
            // The expired row comes first: rejecting it must continue visiting later rows.
            val rows = listOf(
                observation("8013-expired", 24L * h + grace + 1L, true, 4),
                observation("8013-followed", 20L * h, true, 4),
                observation("8013-final-grace", 24L * h + grace, true, 4),
                observation("8013-finished", 2L * h, true, 5),
                observation("8013-recent-done", h + grace, true, 5),
                observation("8013-unfinished", 48L * h, false, 5),
                observation("8013-after-expired", 2L * h, true, 4),
            )
            val encoded = call("encodePending7735", now, rows) as String
            val visit = ForwardCheckpoint8401.validatedPendingRows9313(encoded, '\u001E')
            assertEquals(5, call("restorePendingRows9313", visit, now))
            val expected = setOf("8013-followed", "8013-final-grace", "8013-recent-done", "8013-unfinished", "8013-after-expired")
            assertEquals(expected.map { "$it|MOONSHOT" }.toSet(), map("pending").keys)
            assertEquals(map("pending").keys, map("lastSeenAt").keys)

            val followed = requireNotNull(map("pending")["8013-followed|MOONSHOT"])
            assertEquals(true, call("followed8013", followed, now))
            assertEquals(4, get(followed, "ck7997"))
            assertEquals(25.0, get(followed, "bookedNet7997") as Double, 0.0)
            assertEquals(false, call("checkpointDue8013", followed, 20L * h))
            assertEquals(true, call("checkpointDue8013", followed, 24L * h))
            assertEquals(true, call("followed8013", requireNotNull(map("pending")["8013-final-grace|MOONSHOT"]), now))
            assertEquals(false, call("followed8013", requireNotNull(map("pending")["8013-recent-done|MOONSHOT"]), now))
            assertEquals(false, get(requireNotNull(map("pending")["8013-unfinished|MOONSHOT"]), "done240"))

            val selected = call("selectedPending8401", now) as List<*>
            assertEquals(5, selected.size)
            assertEquals(listOf("8013-after-expired", "8013-followed", "8013-final-grace"),
                selected.take(3).map { get(requireNotNull(it), "mint") })
        } finally {
            maps.forEach { (name, saved) -> map(name).apply { clear(); putAll(saved) } }
        }
    }
}
