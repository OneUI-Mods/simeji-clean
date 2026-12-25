package net.ryuya_dev.simejiclean;

import android.app.ApplicationExitInfo;
import java.util.Objects;

/**
 * 起動時の連続クラッシュ検知と保護モード判定を担う純粋ロジック。
 *
 * <p>意図的なプロセス停止や無関係なバックグラウンドクラッシュを誤計上せず、モジュール更新・ホスト更新・OS 更新・手動リセットで保護モードを自動解除する。
 */
final class StartupGuard {
  /** IME のフォアグラウンド／可視／知覚可能相当とみなす重要度上限（IMPORTANCE_PERCEPTIBLE）。 */
  static final int MAX_FOREGROUND_IMPORTANCE = 230;

  record State(int crashes, boolean blocked) {}

  static boolean recent(long oldBoot, long newBoot, long oldStart, long now) {
    return oldBoot > 0
        && newBoot > 0
        && Math.abs(oldBoot - newBoot) < 10000
        && oldStart >= 0
        && now >= oldStart
        && now - oldStart < 120000;
  }

  /** モジュール版・ホスト版・OS フィンガープリント・手動リセット世代の一致を検証する。 */
  static boolean sameGeneration(
      int savedModuleVersion,
      int currentModuleVersion,
      long savedHostVersion,
      long currentHostVersion,
      String savedFingerprint,
      String currentFingerprint,
      long savedEpoch,
      long currentEpoch) {
    return savedModuleVersion == currentModuleVersion
        && savedHostVersion == currentHostVersion
        && Objects.equals(
            savedFingerprint == null ? "" : savedFingerprint,
            currentFingerprint == null ? "" : currentFingerprint)
        && savedEpoch == currentEpoch;
  }

  /** 過去の ANR の記録は参照せず、フックの初期化中または稼働中だったプロセスだけを判定する。 */
  static boolean shouldCountCrash(
      int reason,
      int importance,
      int exitPid,
      long exitTime,
      int previousPid,
      long previousStart,
      long now,
      boolean hooksActive) {
    return hooksActive
        && previousPid > 0
        && exitPid == previousPid
        && previousStart > 0
        && exitTime >= previousStart
        && exitTime <= now
        && (reason == ApplicationExitInfo.REASON_CRASH
            || reason == ApplicationExitInfo.REASON_CRASH_NATIVE)
        && importance <= MAX_FOREGROUND_IMPORTANCE;
  }

  static State next(
      int previous, boolean blocked, boolean sameEpoch, boolean recent, boolean crash) {
    if (!sameEpoch) return new State(0, false);
    if (blocked) return new State(3, true);
    int count = recent && crash ? Math.min(3, Math.max(0, Math.min(3, previous)) + 1) : 0;
    return new State(count, count >= 3);
  }

  private StartupGuard() {}
}
