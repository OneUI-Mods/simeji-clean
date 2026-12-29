package net.ryuya_dev.simejiclean

import android.content.SharedPreferences
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.*
import org.junit.Test

class ConfigStorageTest {
    private val migrations = ConfigStorage.Migrations()
    private val empty = preferences(emptyMap())
    private val populated = preferences(mapOf("enabled" to false))
    private val current = AtomicReference(empty)
    private val attempts = AtomicInteger()

    private fun preferences(values: Map<String, Any>) = proxy<SharedPreferences> { _, method, _ ->
        assertEquals("getAll", method.name)
        values
    }

    private fun open(move: () -> Boolean) = migrations.open(ConfigStorage.PREFS_CONFIG, current::get, { true }, move)

    @Test
    fun acceptsOnlyStatusFromCurrentBuildAndBoot() {
        val boot = 100_000L
        val report = mapOf(
            "boot" to boot, "versionCode" to BuildConfig.VERSION_CODE,
            "build" to BuildConfig.BUILD_TOKEN, "state" to "ready",
        )
        assertNull(ConfigStorage.currentStatus(empty, boot))
        assertNull(ConfigStorage.currentStatus(preferences(report + ("versionCode" to 26)), boot))
        assertNull(ConfigStorage.currentStatus(preferences(report + ("build" to "other")), boot))
        assertNull(ConfigStorage.currentStatus(preferences(report), boot + 10_000))
        assertEquals("ready", ConfigStorage.currentStatus(preferences(report), boot - 9_999))
        assertEquals("blocked", ConfigStorage.currentStatus(preferences(report + ("state" to "blocked")), boot))
    }

    @Test
    fun retriesFailedAndThrowingMovesButSkipsCompletedMigration() {
        val move = {
            when (attempts.incrementAndGet()) {
                1 -> false
                2 -> throw IllegalStateException()
                else -> {
                    current.set(populated)
                    true
                }
            }
        }
        assertSame(empty, open(move))
        assertSame(empty, open(move))
        assertSame(populated, open(move))
        current.set(empty)
        assertSame(empty, open(move))
        assertEquals(3, attempts.get())
    }

    @Test
    fun lockedStorageDefersMigrationAndPriorDeviceWritesArePreserved() {
        val move = { throw AssertionError() }
        assertSame(empty, migrations.open(ConfigStorage.PREFS_CONFIG, current::get, { false }, move))
        current.set(populated)
        assertSame(populated, open(move))
        current.set(empty)
        assertSame(empty, open(move))
    }

    @Test
    fun readersWaitForSameFileOnlyAndReopenAfterMove() {
        val entered = CountDownLatch(1)
        val waiting = CountDownLatch(1)
        val release = CountDownLatch(1)
        val workers = Executors.newFixedThreadPool(3)
        val move = {
            attempts.incrementAndGet()
            entered.countDown()
            assertTrue(release.await(5, TimeUnit.SECONDS))
            current.set(populated)
            true
        }
        try {
            val first = workers.submit<SharedPreferences> { open(move) }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val next = workers.submit<SharedPreferences> {
                waiting.countDown()
                open(move)
            }
            assertTrue(waiting.await(5, TimeUnit.SECONDS))
            val status = workers.submit<SharedPreferences> {
                migrations.open(ConfigStorage.PREFS_STATUS, { empty }, { true }, { true })
            }
            assertSame(empty, status.get(2, TimeUnit.SECONDS))
            assertThrows(TimeoutException::class.java) { next.get(100, TimeUnit.MILLISECONDS) }
            release.countDown()
            assertSame(populated, first.get(2, TimeUnit.SECONDS))
            assertSame(populated, next.get(2, TimeUnit.SECONDS))
            assertEquals(1, attempts.get())
        } finally {
            release.countDown()
            workers.shutdownNow()
        }
    }
}
