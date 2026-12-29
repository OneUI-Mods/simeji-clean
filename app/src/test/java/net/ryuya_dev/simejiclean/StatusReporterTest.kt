package net.ryuya_dev.simejiclean

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class StatusReporterTest {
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
