package net.ryuya_dev.simejiclean;

import android.content.Context;
import dev.ryuya.xposedkit.AppCrashGuard;
import java.io.File;

/** Direct Boot 中の IME でも起動試行を記録できるよう、ホストのデバイス保護ストレージを使う。 */
final class SimejiCrashGuard {
  static final String FILE_NAME = "simejiclean_crash_guard.properties";
  private static final String LOG_TAG = "SimejiClean";
  private final AppCrashGuard guard = new AppCrashGuard(FILE_NAME, LOG_TAG);

  boolean beginAttempt(Context context, int moduleVersion, long resetEpoch) {
    return guard.beginAttempt(
        context.createDeviceProtectedStorageContext(), moduleVersion, resetEpoch);
  }

  boolean beginAttempt(
      File file, int moduleVersion, String hostSignature, long resetEpoch, long nowMs) {
    return guard.beginAttempt(file, moduleVersion, hostSignature, resetEpoch, nowMs);
  }

  void markHealthy(Context context, int moduleVersion, long resetEpoch) {
    guard.markHealthy(context.createDeviceProtectedStorageContext(), moduleVersion, resetEpoch);
  }

  void markHealthy(File file, int moduleVersion, String hostSignature, long resetEpoch) {
    guard.markHealthy(file, moduleVersion, hostSignature, resetEpoch);
  }

  boolean isBlocked(
      File file, int moduleVersion, String hostSignature, long resetEpoch, long nowMs) {
    return guard.isBlocked(file, moduleVersion, hostSignature, resetEpoch, nowMs);
  }
}
