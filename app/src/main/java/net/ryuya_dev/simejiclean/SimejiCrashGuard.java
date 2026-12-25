package net.ryuya_dev.simejiclean;

import android.content.Context;
import dev.ryuya.xposedkit.AppCrashGuard;
import java.io.File;

/** Direct Boot 中の IME でも起動試行を記録できるよう、ホストのデバイス保護ストレージを使う。 */
final class SimejiCrashGuard {
  static final String FILE_NAME = "simejiclean_crash_guard.properties";
  private static final String LOG_TAG = "SimejiClean";
  private final AppCrashGuard guard = new AppCrashGuard(FILE_NAME, LOG_TAG);

  private Runnable pendingAttempt;

  boolean beginAttempt(Context context, int moduleVersion, long resetEpoch) {
    Context storage = context.createDeviceProtectedStorageContext();
    pendingAttempt = null;
    if (!guard.beginAttempt(storage, moduleVersion, resetEpoch)) return false;
    // 探索中に設定が変更されても、開始時の世代で試行を閉じる。
    pendingAttempt = () -> guard.markHealthy(storage, moduleVersion, resetEpoch);
    return true;
  }

  boolean beginAttempt(
      File file, int moduleVersion, String hostSignature, long resetEpoch, long nowMs) {
    pendingAttempt = null;
    if (!guard.beginAttempt(file, moduleVersion, hostSignature, resetEpoch, nowMs)) return false;
    pendingAttempt = () -> guard.markHealthy(file, moduleVersion, hostSignature, resetEpoch);
    return true;
  }

  /** 登録の確定またはロールバックの完了後にだけ呼ぶ。開始を拒否された試行は解除しない。 */
  void finishAttempt() {
    if (pendingAttempt == null) return;
    pendingAttempt.run();
    pendingAttempt = null;
  }

  boolean isBlocked(
      File file, int moduleVersion, String hostSignature, long resetEpoch, long nowMs) {
    return guard.isBlocked(file, moduleVersion, hostSignature, resetEpoch, nowMs);
  }
}
