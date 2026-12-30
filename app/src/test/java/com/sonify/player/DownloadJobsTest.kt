package com.sonify.player

import com.sonify.player.download.DownloadJobs
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class DownloadJobsTest {
    @Test fun cancelInterruptsCallAndRetiredWorkerCannotPublish() = runBlocking {
        val jobs = DownloadJobs(this)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val oldFinished = CompletableDeferred<Boolean>()
        val call = OkHttpClient.Builder().addInterceptor {
            entered.countDown()
            release.await(3, TimeUnit.SECONDS)
            throw IOException("blocked")
        }.build().newCall(Request.Builder().url("http://localhost/").build())
        jobs.start("a", {}) {
            try {
                withContext(Dispatchers.IO) { execute(call).close() }
            } catch (e: IOException) {
                if (!call.isCanceled()) throw e
            } finally {
                oldFinished.complete(runCatching { beginPublish() }.isSuccess)
            }
        }
        yield()
        assertTrue(entered.await(3, TimeUnit.SECONDS))
        jobs.cancel("a") {}
        assertTrue(call.isCanceled())
        assertTrue(jobs.start("a", {}) { awaitCancellation() })
        release.countDown()
        assertFalse(withTimeout(5000) { oldFinished.await() })
        yield()
        assertFalse(jobs.start("a", {}) {})
        jobs.drain(null, {}) { assertFalse(jobs.start("b", {}) {}) }
        assertTrue(jobs.start("a", {}) {})
    }

    @Test fun concurrentEnqueueAndRepeatedRetryHaveOneOwner() = runBlocking {
        val jobs = DownloadJobs(this)
        repeat(30) {
            val accepted = List(8) { async(Dispatchers.Default) { jobs.start("a", {}) { awaitCancellation() } } }
            assertEquals(1, accepted.awaitAll().count { it })
            jobs.cancel("a") {}
        }
        jobs.drain(null, {}) {}
    }

    @Test fun clearWaitsForPublication() = runBlocking {
        val jobs = DownloadJobs(this)
        var published = false
        jobs.start("a", {}) { beginPublish(); yield(); published = true }
        yield()
        jobs.drain(null, {}) { assertTrue(published) }
    }
}
