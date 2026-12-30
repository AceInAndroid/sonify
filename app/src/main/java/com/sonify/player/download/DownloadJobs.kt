package com.sonify.player.download

import kotlinx.coroutines.*
import okhttp3.Call

/** The monitor protects ownership and queue mutations only. Never wait for I/O under it. */
internal class DownloadJobs(private val scope: CoroutineScope) {
    private val owners = mutableMapOf<String, Attempt>()
    private val running = mutableSetOf<Attempt>()
    private var draining = false

    inner class Attempt(val path: String) {
        lateinit var job: Job
        var call: Call? = null
        var publishing = false

        fun owned(action: () -> Unit) = synchronized(this@DownloadJobs) {
            if (owners[path] !== this || !job.isActive) throw CancellationException()
            action()
        }

        fun execute(next: Call): okhttp3.Response {
            owned { call = next }
            return next.execute()
        }

        // The rename and Room write form a non-cancellable commit after this point.
        fun beginPublish() = owned { publishing = true }
    }

    @Synchronized fun start(path: String, queued: () -> Unit, work: suspend Attempt.() -> Unit): Boolean {
        if (draining || path in owners) return false
        val attempt = Attempt(path)
        attempt.job = scope.launch(start = CoroutineStart.LAZY) { attempt.work() }
        owners[path] = attempt
        running.add(attempt)
        attempt.job.invokeOnCompletion {
            synchronized(this) {
                running.remove(attempt)
                if (owners[path] === attempt) owners.remove(path)
            }
        }
        queued()
        attempt.job.start()
        return true
    }

    fun cancel(path: String? = null, onRemove: (String) -> Unit) {
        val stopped = synchronized(this) {
            val targets = owners.values.filter { (path == null || it.path == path) && !it.publishing }
            targets.forEach { owners.remove(it.path); onRemove(it.path) }
            if (path != null && path !in owners && targets.isEmpty()) onRemove(path)
            targets
        }
        stopped.forEach { it.job.cancel(); it.call?.cancel() }
    }

    // Caller serializes deletes. Include retired attempts whose blocking reads are unwinding.
    suspend fun drain(path: String?, remove: (String) -> Unit, delete: suspend () -> Unit) {
        synchronized(this) { draining = true }
        try {
            cancel(path, remove)
            synchronized(this) { running.filter { path == null || it.path == path }.map { it.job } }.joinAll()
            delete()
        } finally {
            synchronized(this) { draining = false }
        }
    }
}
