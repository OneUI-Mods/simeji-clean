package net.ryuya_dev.simejiclean

import org.junit.Assert.*

import java.io.File
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SimejiCrashGuardTest {
    private val VERSION = 1
    private val HOST = "fingerprint|simeji|100"
    private val EPOCH = 5L

    @get:Rule val folder = TemporaryFolder()

    private val guard = SimejiCrashGuard()
    private lateinit var file: File

    @Before
    fun setUp() {
        file = File(folder.root, SimejiCrashGuard.FILE_NAME)
    }

    private fun beginThreeAttempts() {
        for (i in 1..3) {
            assertTrue(guard.beginAttempt(file, VERSION, HOST, EPOCH, i * 1000L))
        }
        assertTrue(guard.isBlocked(file, VERSION, HOST, EPOCH, 4000L))
    }

    @Test
    fun fourthAttemptWithoutHealthyIsBlocked() {
        beginThreeAttempts()
        assertFalse(guard.beginAttempt(file, VERSION, HOST, EPOCH, 4000L))
        guard.finishAttempt()
        assertTrue(guard.isBlocked(file, VERSION, HOST, EPOCH, 5000L))
    }

    @Test
    fun healthyThirdAttemptClearsAllStrikes() {
        beginThreeAttempts()
        guard.finishAttempt()
        assertFalse(guard.isBlocked(file, VERSION, HOST, EPOCH, 4000L))
        for (i in 4..6) {
            assertTrue(guard.beginAttempt(file, VERSION, HOST, EPOCH, i * 1000L))
        }
    }

    @Test
    fun moduleUpdateUnblocksGuard() {
        beginThreeAttempts()
        assertTrue(guard.beginAttempt(file, VERSION + 1, HOST, EPOCH, 4000L))
    }

    @Test
    fun hostUpdateUnblocksGuard() {
        beginThreeAttempts()
        assertTrue(guard.beginAttempt(file, VERSION, "fingerprint|simeji|101", EPOCH, 4000L))
    }

    @Test
    fun resetEpochIncrementUnblocksGuard() {
        beginThreeAttempts()
        assertTrue(guard.beginAttempt(file, VERSION, HOST, EPOCH + 1, 4000L))
    }

    @Test
    fun newGuardReadsBlockedStateFromPropertiesFile() {
        beginThreeAttempts()
        val saved = File(folder.root, "simejiclean_crash_guard.properties")
        assertTrue(saved.isFile)
        assertTrue(SimejiCrashGuard().isBlocked(saved, VERSION, HOST, EPOCH, 4000L))
    }
}
