package net.ryuya_dev.simejiclean;

import static org.junit.Assert.*;

import java.io.File;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class SimejiCrashGuardTest {
  private static final int VERSION = 1;
  private static final String HOST = "fingerprint|simeji|100";
  private static final long EPOCH = 5L;

  @Rule public final TemporaryFolder folder = new TemporaryFolder();

  private final SimejiCrashGuard guard = new SimejiCrashGuard();
  private File file;

  @Before
  public void setUp() {
    file = new File(folder.getRoot(), SimejiCrashGuard.FILE_NAME);
  }

  private void beginThreeAttempts() {
    for (int i = 1; i <= 3; i++) {
      assertTrue(guard.beginAttempt(file, VERSION, HOST, EPOCH, i * 1000L));
    }
    assertTrue(guard.isBlocked(file, VERSION, HOST, EPOCH, 4000L));
  }

  @Test
  public void fourthAttemptWithoutHealthyIsBlocked() {
    beginThreeAttempts();
    assertFalse(guard.beginAttempt(file, VERSION, HOST, EPOCH, 4000L));
    guard.finishAttempt();
    assertTrue(guard.isBlocked(file, VERSION, HOST, EPOCH, 5000L));
  }

  @Test
  public void healthyThirdAttemptClearsAllStrikes() {
    beginThreeAttempts();
    guard.finishAttempt();
    assertFalse(guard.isBlocked(file, VERSION, HOST, EPOCH, 4000L));
    for (int i = 4; i <= 6; i++) {
      assertTrue(guard.beginAttempt(file, VERSION, HOST, EPOCH, i * 1000L));
    }
  }

  @Test
  public void moduleUpdateUnblocksGuard() {
    beginThreeAttempts();
    assertTrue(guard.beginAttempt(file, VERSION + 1, HOST, EPOCH, 4000L));
  }

  @Test
  public void hostUpdateUnblocksGuard() {
    beginThreeAttempts();
    assertTrue(guard.beginAttempt(file, VERSION, "fingerprint|simeji|101", EPOCH, 4000L));
  }

  @Test
  public void resetEpochIncrementUnblocksGuard() {
    beginThreeAttempts();
    assertTrue(guard.beginAttempt(file, VERSION, HOST, EPOCH + 1, 4000L));
  }

  @Test
  public void newGuardReadsBlockedStateFromPropertiesFile() {
    beginThreeAttempts();
    File saved = new File(folder.getRoot(), "simejiclean_crash_guard.properties");
    assertTrue(saved.isFile());
    assertTrue(new SimejiCrashGuard().isBlocked(saved, VERSION, HOST, EPOCH, 4000L));
  }
}
