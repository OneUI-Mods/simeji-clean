package net.ryuya_dev.simejiclean;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.UserManager;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Direct Boot（ロック解除前）でも設定・状態を参照可能にするデバイス保護ストレージ（DE）アクセサ。
 *
 * <p>ロック解除後に DE 側が未初期化であれば、既存の CE ストレージから設定を安全に移行する。
 */
final class ConfigStorage {
  static final String PREFS_CONFIG = "config";
  static final String PREFS_STATUS = "status";
  private static final Set<String> migrated = ConcurrentHashMap.newKeySet();

  static SharedPreferences config(Context context) {
    return open(context, PREFS_CONFIG);
  }

  static SharedPreferences status(Context context) {
    return open(context, PREFS_STATUS);
  }

  private static SharedPreferences open(Context context, String name) {
    Context deContext = context.createDeviceProtectedStorageContext();
    SharedPreferences dePrefs = deContext.getSharedPreferences(name, Context.MODE_PRIVATE);
    if (isUserUnlocked(context) && migrated.add(name)) {
      try {
        // Direct Boot 中に DE 側へ先行書込された内容を上書きしないよう、DE 側が空のときのみ CE から移行する。
        if (dePrefs.getAll().isEmpty()) {
          deContext.moveSharedPreferencesFrom(context, name);
          dePrefs = deContext.getSharedPreferences(name, Context.MODE_PRIVATE);
        }
      } catch (RuntimeException ignored) {
        // CE ストレージ未準備や移行不可環境では DE ストレージをそのまま利用する。
      }
    }
    return dePrefs;
  }

  private static boolean isUserUnlocked(Context context) {
    try {
      UserManager userManager = context.getSystemService(UserManager.class);
      return userManager == null || userManager.isUserUnlocked();
    } catch (RuntimeException ignored) {
      return false;
    }
  }

  private ConfigStorage() {}
}
