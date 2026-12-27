package com.lifecyclebot.ui

/**
 * A report can outlive the activity and its watchdog. Repeated copy requests
 * follow the same in-progress snapshot. Keep just the latest delivery target.
 * No formatting, UI work, file IO or waiting for the builder under this lock.
 */
internal class PipelineCopy {
    class Request internal constructor(val startsBuilder: Boolean)

    private var owner: Request? = null
    private var latest: Request? = null
    private var deliver: ((String, String) -> Unit)? = null

    @Synchronized
    fun attach(callback: (String, String) -> Unit): Request {
        val request = Request(owner == null)
        if (request.startsBuilder) owner = request
        latest = request
        deliver = callback
        return request
    }

    @Synchronized
    fun awaiting(request: Request): Boolean = owner != null && request === latest

    // Keep the watchdog available during formatting and file IO, until UI delivery.
    @Synchronized
    fun latest(request: Request): Boolean = request === latest

    @Synchronized
    fun abort(request: Request) {
        if (owner !== request) return
        owner = null
        deliver = null
    }

    fun finish(request: Request, text: String, error: String) {
        val callback = synchronized(this) {
            if (owner !== request) return
            val target = checkNotNull(deliver)
            owner = null
            deliver = null
            target
        }
        callback(text, error)
    }
}
