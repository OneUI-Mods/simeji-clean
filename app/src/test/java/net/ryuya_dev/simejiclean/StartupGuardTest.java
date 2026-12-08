package net.ryuya_dev.simejiclean;

import static org.junit.Assert.*;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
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
  public void javaCrashWithModuleOrPopupTraceIsCounted() {
    String moduleTrace =
        "java.lang.RuntimeException: boom\n"
            + "\tat net.ryuya_dev.simejiclean.HookEntry.installSearch(HookEntry.java:260)\n";
    String popupHintTrace =
        "java.lang.NullPointerException\n"
            + "\tat obfuscated.PopupManager.gate(SourceFile:42)\n";

    assertTrue(
        StartupGuard.shouldCountCrash(true, false, 400, moduleTrace, List.of()));
    assertTrue(
        StartupGuard.shouldCountCrash(
            true, false, 200, popupHintTrace, List.of("obfuscated.PopupManager")));
  }

  @Test
  public void unrelatedHostJavaCrashIsNotMiscounted() {
    String hostOnlyTrace =
        "java.lang.IllegalStateException: analytics worker failed\n"
            + "\tat com.adamrocker.android.input.simeji.analytics.Uploader.run(Uploader.java:88)\n"
            + "\tat java.util.concurrent.ThreadPoolExecutor.runWorker(ThreadPoolExecutor.java:1145)\n";

    assertFalse(
        StartupGuard.shouldCountCrash(
            true, false, 400, hostOnlyTrace, List.of("obfuscated.PopupManager")));
    assertFalse(
        StartupGuard.shouldCountCrash(
            true, false, 200, hostOnlyTrace, List.of("obfuscated.PopupManager")));
  }

  @Test
  public void nativeOrTracelessCrashCountsOnlyForegroundImportance() {
    // ネイティブクラッシュはフォアグラウンド相当（<= 230）のみカウントする
    assertTrue(StartupGuard.shouldCountCrash(false, true, 100, null, List.of()));
    assertTrue(StartupGuard.shouldCountCrash(false, true, 230, null, List.of()));
    assertFalse(StartupGuard.shouldCountCrash(false, true, 300, null, List.of()));
    assertFalse(StartupGuard.shouldCountCrash(false, true, 400, null, List.of()));

    // トレース取得不可の Java クラッシュも同様にフォアグラウンドのみカウントする
    assertTrue(StartupGuard.shouldCountCrash(true, false, 200, null, List.of()));
    assertFalse(StartupGuard.shouldCountCrash(true, false, 400, "", List.of()));
  }

  @Test
  public void traceSnippetReadsUtf8AndHandlesNull() {
    assertNull(StartupGuard.readTraceSnippet(null));
    var stream =
        new ByteArrayInputStream(
            "Exception\n\tat net.ryuya_dev.simejiclean.HookEntry.x(HookEntry.java:1)"
                .getBytes(StandardCharsets.UTF_8));
    String text = StartupGuard.readTraceSnippet(stream);
    assertNotNull(text);
    assertTrue(text.contains("net.ryuya_dev.simejiclean.HookEntry"));
  }
}
