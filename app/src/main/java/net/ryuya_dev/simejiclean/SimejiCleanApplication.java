package net.ryuya_dev.simejiclean;

import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import androidx.core.content.ContextCompat;
import com.google.android.material.color.DynamicColors;
import com.google.android.material.color.DynamicColorsOptions;
import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

public final class SimejiCleanApplication extends Application {
  private final Handler main = new Handler(Looper.getMainLooper());
  private ConfigSnapshot pendingLocal;
  private final Runnable retryLocal =
      () -> {
        if (pendingLocal != null) storeLocal(pendingLocal, true);
      };
  private SharedPreferences remote;
  private XposedService service;

  static boolean isMaterialYouSupported() {
    return DynamicColors.isDynamicColorAvailable();
  }

  static boolean isMaterialYouEnabled(Context context) {
    return context.getSharedPreferences("app_ui", MODE_PRIVATE).getBoolean("dynamic", true);
  }

  static void setMaterialYouEnabled(Context context, boolean enabled) {
    context
        .getSharedPreferences("app_ui", MODE_PRIVATE)
        .edit()
        .putBoolean("dynamic", enabled)
        .apply();
  }

  @Override
  public void onCreate() {
    super.onCreate();
    DynamicColors.applyToActivitiesIfAvailable(
        this,
        new DynamicColorsOptions.Builder()
            .setPrecondition((activity, theme) -> isMaterialYouEnabled(this))
            .build());
    if (!ConfigStorage.isUserUnlocked(this)) waitForUnlock();
    XposedServiceHelper.registerListener(
        new XposedServiceHelper.OnServiceListener() {
          @Override
          public void onServiceBind(XposedService bound) {
            main.post(() -> connect(bound));
          }

          @Override
          public void onServiceDied(XposedService dead) {
            main.post(
                () -> {
                  if (service == dead) {
                    service = null;
                    remote = null;
                  }
                });
          }
        });
  }

  private void waitForUnlock() {
    BroadcastReceiver receiver =
        new BroadcastReceiver() {
          @Override
          public void onReceive(Context context, Intent intent) {
            unregisterReceiver(this);
            localConfig();
            if (service != null) connect(service);
            notifyConfigChanged();
          }
        };
    ContextCompat.registerReceiver(
        this,
        receiver,
        new IntentFilter(Intent.ACTION_USER_UNLOCKED),
        ContextCompat.RECEIVER_NOT_EXPORTED);
    // 判定から登録までの間に解除された場合にも移行を進める。
    if (ConfigStorage.isUserUnlocked(this)) {
      unregisterReceiver(receiver);
      localConfig();
      notifyConfigChanged();
    }
  }

  private void connect(XposedService bound) {
    service = bound;
    remote = null;
    try {
      if ((bound.getFrameworkProperties() & XposedService.PROP_CAP_REMOTE) == 0) return;
      SharedPreferences preferences = bound.getRemotePreferences(ConfigSnapshot.GROUP);
      ConfigSnapshot saved = ConfigSnapshot.remote(preferences);
      if (saved == null) {
        SharedPreferences current = localConfig();
        if (pendingLocal == null && !ConfigStorage.canPublish(current)) return;
        // 確認中に別スレッドで移行が完了した場合にも、移行後の設定を公開する。
        saved = currentConfig();
        if (!saved.publish(preferences)) return;
      }
      remote = preferences;
      if (mirrorRemote(saved)) Log.i("SimejiClean", "CONFIG_SYNCED vector");
    } catch (RuntimeException error) {
      Log.w("SimejiClean", "Could not connect to Vector preferences", error);
    }
  }

  SharedPreferences localConfig() {
    return ConfigStorage.config(this);
  }

  SharedPreferences localStatus() {
    return ConfigStorage.status(this);
  }

  ConfigSnapshot currentConfig() {
    return pendingLocal != null ? pendingLocal : ConfigSnapshot.local(localConfig());
  }

  boolean isSyncPending(ConfigSnapshot config) {
    return config.equals(pendingLocal);
  }

  void retrySync() {
    if (pendingLocal != null) retryLocal.run();
    if (remote == null && service != null) connect(service);
  }

  boolean saveConfig(ConfigSnapshot next) {
    try {
      if (remote != null) return next.publish(remote) && mirrorRemote(next);
      if (pendingLocal != null || localConfig().getBoolean(ConfigSnapshot.SYNCED, false))
        return false;
      return storeLocal(next, false);
    } catch (RuntimeException error) {
      Log.w("SimejiClean", "Could not save configuration", error);
      return false;
    }
  }

  private boolean mirrorRemote(ConfigSnapshot config) {
    // Vector が受理した値を優先し、再接続や画面復帰時にも未保存分を再試行する。
    main.removeCallbacks(retryLocal);
    pendingLocal = config;
    if (storeLocal(config, true)) return true;
    main.postDelayed(retryLocal, 5000);
    return false;
  }

  private boolean storeLocal(ConfigSnapshot config, boolean synced) {
    try {
      if (!config.store(localConfig(), synced)) return false;
    } catch (RuntimeException error) {
      Log.w("SimejiClean", "Could not persist local configuration", error);
      return false;
    }
    pendingLocal = null;
    notifyConfigChanged();
    return true;
  }

  private void notifyConfigChanged() {
    try {
      getContentResolver().notifyChange(ConfigProvider.URI, null);
    } catch (RuntimeException error) {
      Log.w("SimejiClean", "Could not notify configuration change", error);
    }
  }
}
