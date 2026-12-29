package net.ryuya_dev.simejiclean

import android.app.ApplicationExitInfo.*
import org.junit.Assert.*

import org.junit.Test

class StartupGuardTest {
    @Test
    fun threeConfirmedCrashesLatchProtection() {
        val a = StartupGuard.next(0, false, true, true, true)
        val b = StartupGuard.next(a.crashes, a.blocked, true, true, true)
        val c = StartupGuard.next(b.crashes, b.blocked, true, true, true)
        assertFalse(a.blocked)
        assertFalse(b.blocked)
        assertTrue(c.blocked)
    }

    @Test
    fun deliberateStopResetsOnlyUnlatchedCounter() {
        assertEquals(0, StartupGuard.next(2, false, true, true, false).crashes)
        assertTrue(StartupGuard.next(3, true, true, true, false).blocked)
    }

    @Test
    fun resetEpochClearsLatchedProtection() {
        assertFalse(StartupGuard.next(3, true, false, true, true).blocked)
    }

    @Test
    fun rebootDoesNotCountOldCrash() {
        assertFalse(StartupGuard.recent(1000000, 2000000, 2000, 2500))
        assertEquals(0, StartupGuard.next(2, false, true, false, true).crashes)
    }

    @Test
    fun futureStartAndMissingMetadataCannotCount() {
        assertFalse(StartupGuard.recent(1000000, 1000000, 1000, 500))
        assertFalse(StartupGuard.recent(0, 1000000, 100, 500))
    }

    @Test
    fun twoMinuteBoundaryDoesNotCount() {
        assertFalse(StartupGuard.recent(1000000, 1000000, 1000, 121000))
        assertTrue(StartupGuard.recent(1000000, 1000000, 1000, 120999))
    }

    @Test
    fun corruptCounterCannotOverflow() {
        assertEquals(3, StartupGuard.next(Int.MAX_VALUE, false, true, true, true).crashes)
        assertEquals(1, StartupGuard.next(-2, false, true, true, true).crashes)
    }

    @Test
    fun latchedProtectionSurvivesStableSessionAndReboot() {
        assertTrue(StartupGuard.next(3, true, true, false, false).blocked)
    }

    @Test
    fun fingerprintAndVersionUpdatesResetGeneration() {
        assertTrue(StartupGuard.sameGeneration(16, 16, 100L, 100L, "fp-1", "fp-1", 5L, 5L))
        assertFalse(StartupGuard.sameGeneration(16, 17, 100L, 100L, "fp-1", "fp-1", 5L, 5L))
        assertFalse(StartupGuard.sameGeneration(16, 16, 100L, 101L, "fp-1", "fp-1", 5L, 5L))
        assertFalse(StartupGuard.sameGeneration(16, 16, 100L, 100L, "fp-1", "fp-2", 5L, 5L))
        assertFalse(StartupGuard.sameGeneration(16, 16, 100L, 100L, "fp-1", "fp-1", 5L, 6L))
    }

    @Test
    fun javaCrashUsesExitMetadataRegardlessOfPreviousAnr() {
        // 同じ PID の過去の ANR は数えず、Java クラッシュの判定にトレースを渡さない。
        assertFalse(StartupGuard.shouldCountCrash(REASON_ANR, 100, 42, 120, 42, 100, 200, true))
        assertTrue(StartupGuard.shouldCountCrash(REASON_CRASH, 230, 42, 150, 42, 100, 200, true))
        assertFalse(StartupGuard.shouldCountCrash(REASON_CRASH, 400, 42, 150, 42, 100, 200, true))
    }

    @Test
    fun onlyActiveMatchingProcessAndTimeCanCount() {
        for (reason in listOf(REASON_CRASH, REASON_CRASH_NATIVE)) {
            assertTrue(StartupGuard.shouldCountCrash(reason, 100, 42, 150, 42, 100, 200, true))
            assertFalse(StartupGuard.shouldCountCrash(reason, 231, 42, 150, 42, 100, 200, true))
            assertFalse(StartupGuard.shouldCountCrash(reason, 100, 42, 150, 42, 100, 200, false))
            assertFalse(StartupGuard.shouldCountCrash(reason, 100, 41, 150, 42, 100, 200, true))
            assertFalse(StartupGuard.shouldCountCrash(reason, 100, 42, 99, 42, 100, 200, true))
            assertFalse(StartupGuard.shouldCountCrash(reason, 100, 42, 201, 42, 100, 200, true))
        }
    }
}
