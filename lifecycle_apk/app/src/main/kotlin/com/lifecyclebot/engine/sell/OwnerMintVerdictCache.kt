package com.lifecyclebot.engine.sell

import com.lifecyclebot.engine.sell.SellRouteFinality8144.BalanceVerdict8144
import java.util.concurrent.ConcurrentHashMap

/** A provider verdict describes one wallet's exact mint. Its age starts before any RPC. */
internal class OwnerMintVerdictCache(private val ttlMs: Long) {
    private data class Subject(val owner: String, val mint: String)
    private data class Observation(val verdict: BalanceVerdict8144, val startedAtMs: Long)
    private val entries = ConcurrentHashMap<Subject, Observation>()

    fun put(owner: String, mint: String, verdict: BalanceVerdict8144, startedAtMs: Long, nowMs: Long) {
        if (owner.isBlank() || mint.isBlank() || startedAtMs <= 0L || startedAtMs !in (nowMs - ttlMs)..nowMs) return
        entries.compute(Subject(owner, mint)) { _, old ->
            if (old == null || startedAtMs > old.startedAtMs) Observation(verdict, startedAtMs) else old
        }
        if (entries.size > 2_000) entries.entries.removeIf { nowMs - it.value.startedAtMs > ttlMs }
    }

    fun get(owner: String, mint: String, nowMs: Long): Pair<BalanceVerdict8144, Long>? {
        val observation = entries[Subject(owner, mint)] ?: return null
        if (nowMs - observation.startedAtMs !in 0L..ttlMs) return null
        return observation.verdict to observation.startedAtMs
    }

    fun clear() = entries.clear()
}
