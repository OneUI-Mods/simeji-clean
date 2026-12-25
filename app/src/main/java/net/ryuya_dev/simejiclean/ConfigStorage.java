package net.ryuya_dev.simejiclean;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.UserManager;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** ロック解除後、デバイス保護ストレージが未初期化のファイルだけを移行する。 */
final class ConfigStorage {
  static final String PREFS_CONFIG = "config";
  static final String PREFS_STATUS = "status";
  private static final Migrations migrations = new Migrations();

  static SharedPreferences config(Context context) {
    return open(context, PREFS_CONFIG);
  }

  static SharedPreferences status(Context context) {
    return open(context, PREFS_STATUS);
  }

  private static SharedPreferences open(Context context, String name) {
    Context device = context.createDeviceProtectedStorageContext();
    return migrations.open(
        name,
        () -> device.getSharedPreferences(name, Context.MODE_PRIVATE),
        () -> isUserUnlocked(context),
        () -> device.moveSharedPreferencesFrom(context, name));
  }

  static boolean canPublish(SharedPreferences preferences) {
    // 移行待ちの空ファイルから既定値を Vector に書き込まない。
    return migrations.migrated.contains(PREFS_CONFIG) || !preferences.getAll().isEmpty();
  }

  static final class Migrations {
    private final ConcurrentHashMap<String, Object> locks = new ConcurrentHashMap<>();
    private final Set<String> migrated = ConcurrentHashMap.newKeySet();

    SharedPreferences open(
        String name,
        Supplier<SharedPreferences> read,
        BooleanSupplier unlocked,
        BooleanSupplier move) {
      if (migrated.contains(name)) return read.get();
      synchronized (locks.computeIfAbsent(name, ignored -> new Object())) {
        // 移行前に生成されたインスタンスを待機側へ返さないよう、取得も排他区間内で行う。
        SharedPreferences current = read.get();
        if (migrated.contains(name) || !unlocked.getAsBoolean()) return current;
        try {
          if (!current.getAll().isEmpty()) {
            migrated.add(name);
          } else if (move.getAsBoolean()) {
            current = read.get();
            migrated.add(name);
          }
        } catch (RuntimeException ignored) {
          // 一時的な失敗時は未完了のままにして、次回アクセスでやり直す。
        }
        return current;
      }
    }
  }

  static boolean isUserUnlocked(Context context) {
    try {
      UserManager userManager = context.getSystemService(UserManager.class);
      return userManager != null && userManager.isUserUnlocked();
    } catch (RuntimeException ignored) {
      return false;
    }
  }

  private ConfigStorage() {}
}
