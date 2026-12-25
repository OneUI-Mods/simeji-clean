package net.ryuya_dev.simejiclean;

import android.content.SharedPreferences;

record ConfigSnapshot(boolean enabled, long epoch) {
  static final String SYNCED = "vector_synced";
  static final String GROUP = "simeji_clean";
  static final String KEY = "configuration";

  // 保存失敗からの復元中に Provider が未確定の設定を読み出さないようにする。
  static synchronized ConfigSnapshot local(SharedPreferences preferences) {
    return new ConfigSnapshot(
        preferences.getBoolean("enabled", true), preferences.getLong("epoch", 0));
  }

  static ConfigSnapshot remote(SharedPreferences preferences) {
    return decode(preferences.getString(KEY, null));
  }

  static ConfigSnapshot decode(String value) {
    if (value == null || value.length() < 3 || value.charAt(1) != ':') return null;
    if (value.charAt(0) != '0' && value.charAt(0) != '1') return null;
    try {
      long epoch = Long.parseLong(value.substring(2));
      return epoch >= 0 ? new ConfigSnapshot(value.charAt(0) == '1', epoch) : null;
    } catch (NumberFormatException invalid) {
      return null;
    }
  }

  boolean store(SharedPreferences preferences, boolean synced) {
    synchronized (ConfigSnapshot.class) {
      return storeLocked(preferences, synced);
    }
  }

  private boolean storeLocked(SharedPreferences preferences, boolean synced) {
    var previous = preferences.getAll();
    boolean saved = false;
    try {
      saved =
          preferences
              .edit()
              .putBoolean("enabled", enabled)
              .putLong("epoch", epoch)
              .putBoolean(SYNCED, synced)
              .commit();
      return saved;
    } finally {
      if (!saved) {
        // commit が失敗してもメモリ上の値は変わる。移行待ちの空ファイルに既定値を残さない。
        var restore = preferences.edit();
        if (previous.get("enabled") instanceof Boolean value) restore.putBoolean("enabled", value);
        else restore.remove("enabled");
        if (previous.get("epoch") instanceof Long value) restore.putLong("epoch", value);
        else restore.remove("epoch");
        if (previous.get(SYNCED) instanceof Boolean value) restore.putBoolean(SYNCED, value);
        else restore.remove(SYNCED);
        restore.apply();
      }
    }
  }

  boolean publish(SharedPreferences preferences) {
    // ホスト側のキャッシュでも両方の値をまとめて切り替える。
    return preferences.edit().putString(KEY, (enabled ? "1:" : "0:") + epoch).commit();
  }
}
