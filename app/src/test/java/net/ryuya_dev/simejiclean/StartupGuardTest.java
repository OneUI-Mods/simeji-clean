package net.ryuya_dev.simejiclean;

import static android.app.ApplicationExitInfo.*;
import static org.junit.Assert.*;

import org.junit.Test;

public class StartupGuardTest {
  @Test
  public void threeConfirmedCrashesLatchProtection() {
    var a = StartupGuard.next(0, false, true, true, true);
    var b = StartupGuard.next(a.crashes(), a.blocked(), true, true, true);
    var c = StartupGuard.next(b.crashes(), b.blocked(), true, true, true);
    assertFalse(a.blocked());
    assertFalse(b.blocked());
    assertTrue(c.blocked());
  }

  @Test
  public void deliberateStopResetsOnlyUnlatchedCounter() {
    assertEquals(0, StartupGuard.next(2, false, true, true, false).crashes());
    assertTrue(StartupGuard.next(3, true, true, true, false).blocked());
  }

  @Test
  public void resetEpochClearsLatchedProtection() {
    assertFalse(StartupGuard.next(3, true, false, true, true).blocked());
  }

  @Test
  public void rebootDoesNotCountOldCrash() {
    assertFalse(StartupGuard.recent(1000000, 2000000, 2000, 2500));
    assertEquals(0, StartupGuard.next(2, false, true, false, true).crashes());
  }

  @Test
  public void futureStartAndMissingMetadataCannotCount() {
    assertFalse(StartupGuard.recent(1000000, 1000000, 1000, 500));
    assertFalse(StartupGuard.recent(0, 1000000, 100, 500));
  }

  @Test
  public void twoMinuteBoundaryDoesNotCount() {
    assertFalse(StartupGuard.recent(1000000, 1000000, 1000, 121000));
    assertTrue(StartupGuard.recent(1000000, 1000000, 1000, 120999));
  }

  @Test
  public void corruptCounterCannotOverflow() {
    assertEquals(3, StartupGuard.next(Integer.MAX_VALUE, false, true, true, true).crashes());
    assertEquals(1, StartupGuard.next(-2, false, true, true, true).crashes());
  }

  @Test
  public void latchedProtectionSurvivesStableSessionAndReboot() {
    assertTrue(StartupGuard.next(3, true, true, false, false).blocked());
  }

  @Test
  public void fingerprintAndVersionUpdatesResetGeneration() {
    assertTrue(StartupGuard.sameGeneration(16, 16, 100L, 100L, "fp-1", "fp-1", 5L, 5L));
    assertFalse(StartupGuard.sameGeneration(16, 17, 100L, 100L, "fp-1", "fp-1", 5L, 5L));
    assertFalse(StartupGuard.sameGeneration(16, 16, 100L, 101L, "fp-1", "fp-1", 5L, 5L));
    assertFalse(StartupGuard.sameGeneration(16, 16, 100L, 100L, "fp-1", "fp-2", 5L, 5L));
    assertFalse(StartupGuard.sameGeneration(16, 16, 100L, 100L, "fp-1", "fp-1", 5L, 6L));
  }

  @Test
  public void javaCrashUsesExitMetadataRegardlessOfPreviousAnr() {
    // 同じ PID の過去の ANR は数えず、Java クラッシュの判定にトレースを渡さない。
    assertFalse(StartupGuard.shouldCountCrash(REASON_ANR, 100, 42, 120, 42, 100, 200, true));
    assertTrue(StartupGuard.shouldCountCrash(REASON_CRASH, 230, 42, 150, 42, 100, 200, true));
    assertFalse(StartupGuard.shouldCountCrash(REASON_CRASH, 400, 42, 150, 42, 100, 200, true));
  }

  @Test
  public void onlyActiveMatchingProcessAndTimeCanCount() {
    for (int reason : new int[] {REASON_CRASH, REASON_CRASH_NATIVE}) {
      assertTrue(StartupGuard.shouldCountCrash(reason, 100, 42, 150, 42, 100, 200, true));
      assertFalse(StartupGuard.shouldCountCrash(reason, 231, 42, 150, 42, 100, 200, true));
      assertFalse(StartupGuard.shouldCountCrash(reason, 100, 42, 150, 42, 100, 200, false));
      assertFalse(StartupGuard.shouldCountCrash(reason, 100, 41, 150, 42, 100, 200, true));
      assertFalse(StartupGuard.shouldCountCrash(reason, 100, 42, 99, 42, 100, 200, true));
      assertFalse(StartupGuard.shouldCountCrash(reason, 100, 42, 201, 42, 100, 200, true));
    }
  }
}
