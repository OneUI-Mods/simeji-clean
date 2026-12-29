package net.ryuya_dev.simejiclean

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class StatusReporterTest {
    @Test
    fun resendsDeliveredStateAndSkipsEmptyOrClosedReporter() {
        val worker = Executors.newSingleThreadExecutor()
        val sent = mutableListOf<String>()
        val reporter = StatusReporter(worker) { sent.add(it) }
        try {
            reporter.resend()
            reporter.report("blocked")
            worker.submit {}.get(5, TimeUnit.SECONDS)
            reporter.report("blocked")
            worker.submit {}.get(5, TimeUnit.SECONDS)
            assertEquals(listOf("blocked"), sent)
            reporter.resend()
            reporter.close(false)
            reporter.resend()
            assertTrue(worker.awaitTermination(5, TimeUnit.SECONDS))
            assertEquals(listOf("blocked", "blocked"), sent)
        } finally {
            worker.shutdownNow()
        }
    }

    @Test
    fun resendBypassesBackoffAfterFailedDelivery() {
        val worker = Executors.newSingleThreadExecutor()
        val sent = mutableListOf<String>()
        val reporter = StatusReporter(worker) {
            sent.add(it)
            sent.size > 1
        }
        try {
            reporter.report("ready")
            worker.submit {}.get(5, TimeUnit.SECONDS)
            reporter.resend()
            reporter.close(false)
            assertTrue(worker.awaitTermination(5, TimeUnit.SECONDS))
            assertEquals(listOf("ready", "ready"), sent)
        } finally {
            worker.shutdownNow()
        }
    }

    @Test
    fun recomputedStatusBypassesBackoffEvenWhenUnchanged() {
        val worker = Executors.newSingleThreadExecutor()
        val sent = mutableListOf<String>()
        val reporter = StatusReporter(worker) {
            sent.add(it)
            false
        }
        try {
            reporter.report("ready")
            worker.submit {}.get(5, TimeUnit.SECONDS)
            reporter.report("ready", force = true)
            reporter.close(false)
            assertTrue(worker.awaitTermination(5, TimeUnit.SECONDS))
            assertEquals(listOf("ready", "ready"), sent)
        } finally {
            worker.shutdownNow()
        }
    }

    @Test
    fun requestsDuringSuccessfulOrFailedDeliveryResendLatestOnce() {
        for (success in listOf(true, false)) for (latest in listOf("ready", "blocked")) {
            val worker = Executors.newSingleThreadExecutor()
            val sent = mutableListOf<String>()
            val started = CountDownLatch(1)
            val release = CountDownLatch(1)
            val reporter = StatusReporter(worker) {
                sent.add(it)
                started.countDown()
                release.await(5, TimeUnit.SECONDS) && success
            }
            try {
                reporter.report("ready")
                assertTrue(started.await(5, TimeUnit.SECONDS))
                reporter.resend()
                reporter.resend()
                reporter.report(latest)
                release.countDown()
                worker.submit {}.get(5, TimeUnit.SECONDS)
                assertEquals(listOf("ready", latest), sent)
            } finally {
                release.countDown()
                reporter.close(true)
            }
        }
    }

    @Test
    fun keepsOnlyLatestChangeDuringDeliveryAndFlushesTerminalState() {
        val worker = Executors.newSingleThreadExecutor()
        val sent = mutableListOf<String>()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val reporter = StatusReporter(worker) { state ->
            sent.add(state)
            started.countDown()
            release.await(5, TimeUnit.SECONDS)
        }
        try {
            reporter.report("ready")
            assertTrue(started.await(5, TimeUnit.SECONDS))
            reporter.report("blocked")
            reporter.report("off")
            reporter.report("unsupported")
            reporter.report("unsupported")
            reporter.close(false)
            reporter.report("ready")
            release.countDown()
            assertTrue(worker.awaitTermination(5, TimeUnit.SECONDS))
            assertEquals(listOf("ready", "unsupported"), sent)
        } finally {
            release.countDown()
            worker.shutdownNow()
        }
    }
}
