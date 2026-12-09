package net.ryuya_dev.simejiclean;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * 起動時の連続クラッシュ検知と保護モード判定を担う純粋ロジック。
 *
 * <p>意図的なプロセス停止や無関係なバックグラウンドクラッシュを誤計上せず、
 * モジュール更新・ホスト更新・OS 更新・手動リセットで保護モードを自動解除する。
 */
final class StartupGuard {
  /** IME のフォアグラウンド／可視／知覚可能相当とみなす重要度上限（IMPORTANCE_PERCEPTIBLE）。 */
  static final int MAX_FOREGROUND_IMPORTANCE = 230;
  private static final int MAX_TRACE_BYTES = 64 * 1024;
  private static final List<String> STATIC_TRACE_HINTS =
      List.of(
          "net.ryuya_dev.simejiclean",
          "libxposed",
          "LSPHooker",
          "XposedBridge",
          "onStartInputView",
          "PopupWindow");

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

  /**
   * 終了理由・重要度・スタックトレースから、保護カウント対象とすべきクラッシュか判定する。
   *
   * <p>Java クラッシュでスタックトレースが取得できた場合は、モジュールや広告ポップアップ経路の
   * 関与が確認できるときのみカウントし、Simeji 本体の無関係な例外の誤カウントを緩和する。
   * ネイティブクラッシュやトレース取得不可時は、フォアグラウンド相当の重要度のみカウントする。
   */
  static boolean shouldCountCrash(
      boolean isJavaCrash,
      boolean isNativeCrash,
      int importance,
      String trace,
      Collection<String> hookHints) {
    if (!isJavaCrash && !isNativeCrash) return false;
    if (isJavaCrash && hasStackFrames(trace)) {
      for (String hint : STATIC_TRACE_HINTS) {
        if (trace.contains(hint)) return true;
      }
      if (hookHints != null) {
        for (String hint : hookHints) {
          if (hint != null && !hint.isBlank() && trace.contains(hint)) return true;
        }
      }
      return false;
    }
    return importance <= 0 || importance <= MAX_FOREGROUND_IMPORTANCE;
  }

  private static boolean hasStackFrames(String trace) {
    if (trace == null || trace.isBlank()) return false;
    return trace.contains("\tat ")
        || trace.contains("\n\tat ")
        || trace.contains("at ")
        || trace.contains("Caused by:");
  }

  /** ApplicationExitInfo のトレースストリームから上限バイト数まで安全にテキストを読み出す。 */
  static String readTraceSnippet(InputStream stream) {
    if (stream == null) return null;
    try (InputStream input = stream) {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      byte[] buffer = new byte[4096];
      int remaining = MAX_TRACE_BYTES;
      while (remaining > 0) {
        int count = input.read(buffer, 0, Math.min(buffer.length, remaining));
        if (count < 0) break;
        out.write(buffer, 0, count);
        remaining -= count;
      }
      if (out.size() == 0) return null;
      return new String(out.toByteArray(), StandardCharsets.UTF_8);
    } catch (IOException | RuntimeException ignored) {
      return null;
    }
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
