package com.lifecyclebot.engine

/**
 * V5.0.9726 §THE_COMPILER_THREAD_KEEPS_UP — Android compiles hot methods on one thread it starts at nice 9, under every
 * thread this app runs. While the bot keeps the CPU busy that thread starves: hot code stays interpreted, which costs more CPU
 * again, and Android 11 queues the same method once more each time its counter fills (jit.cc, EnqueueCompilationFromNterp), a
 * global reference each. At 51,200 the system aborts the app: "global reference table overflow", the crash that ended
 * 5.0.9723's, 5.0.9725's, 5.0.9750's and 5.0.9759's device test. The app now lifts its own compiler thread above its workers at start, so the queue drains.
 */
object CompilerPriority9726 {
    // THREAD_PRIORITY_URGENT_DISPLAY: above every worker, below the main thread of a visible app. V5.0.9762 — was -4, and the
    // queue still filled (5.0.9750, 5.0.9759): with about seven busy threads on four cores that left it little more than half a core.
    internal const val NICE_9726 = -8
    private const val COMPILER_THREAD = "Jit thread pool"
    @Volatile private var last = "notRun"

    /** Pure: the compiler's threads among ([tid] to thread name). */
    internal fun compilerThreads9726(threads: List<Pair<Int, String>>): List<Int> =
        threads.filter { it.second.trim().startsWith(COMPILER_THREAD) }.map { it.first }

    private fun ownThreads(): List<Pair<Int, String>> = java.io.File("/proc/self/task").listFiles().orEmpty().mapNotNull { t ->
        val tid = t.name.toIntOrNull() ?: return@mapNotNull null
        try { tid to java.io.File(t, "comm").readText() } catch (_: Throwable) { null }   // the thread ended meanwhile
    }

    /** AATEApp.onCreate, in every process of the app. */
    fun raise9726() {
        last = try {
            val tids = compilerThreads9726(ownThreads())
            if (tids.isEmpty()) "noCompilerThread" else tids.joinToString(",") { tid ->
                val was = android.os.Process.getThreadPriority(tid)
                if (was > NICE_9726) android.os.Process.setThreadPriority(tid, NICE_9726)
                "$was>${android.os.Process.getThreadPriority(tid)}"
            }
        } catch (e: Throwable) { "failed:${e.javaClass.simpleName}" }
    }

    fun line9726(): String = "compilerThread9726{nice=$last}"
}
