package net.ryuya_dev.simejiclean;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.database.ContentObserver;
import android.inputmethodservice.InputMethodService;
import android.os.*;
import android.provider.Settings;
import android.view.inputmethod.EditorInfo;
import io.github.libxposed.api.*;
import java.lang.ref.WeakReference;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.util.*;

public class HookEntry extends XposedModule {
  private Context context;
  private volatile boolean enabled, failed, protectedMode, retired;
  private boolean installed, initializing;
  private volatile ClassLoader hostLoader;
  private ContentObserver observer;
  private final Handler main = new Handler(Looper.getMainLooper());
  private SharedPreferences remote;
  private boolean usingRemote;
  private final SharedPreferences.OnSharedPreferenceChangeListener remoteChanges =
      (preferences, key) -> {
        if (key == null || ConfigSnapshot.KEY.equals(key)) main.post(this::refresh);
      };
  private long epoch;
  private WeakReference<InputMethodService> ime = new WeakReference<>(null);
  private String process, currentStatus = "", deliveredStatus = "";
  private long nextStatusRetry;
  private PopupDiscovery.Profile profile;
  private ModernHook.Handle attachHandle;

  @Override
  public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam p) {
    ModernHook.attach(this);
    process = p.getProcessName();
  }

  @Override
  public void onPackageReady(XposedModuleInterface.PackageReadyParam p) {
    if (!p.isFirstPackage()) return;
    if (!ConfigProvider.HOST.equals(p.getPackageName())) {
      // 対象外パッケージでは即座にデタッチし、ホットリロード拒否によるDEXリークを防ぐ。
      detach();
      return;
    }
    attachHandle =
        ModernHook.findAndHookMethod(
            Application.class,
            "attach",
            Context.class,
            new ModernHook.Callback() {
              @Override
              protected void afterHookedMethod(ModernHook.Param call) {
                if (context == null)
                  bootstrap((Context) call.args[0], p.getClassLoader(), p.getApplicationInfo());
              }
            });
  }

  protected final synchronized boolean bootstrap(Context c, ClassLoader loader, ApplicationInfo app) {
    if (retired) return false;
    try {
      var info =
          c.getPackageManager().getPackageInfo(ConfigProvider.HOST, PackageManager.GET_SERVICES);
      List<ServiceInfo> candidates = new ArrayList<>();
      if (info.services != null)
        for (ServiceInfo service : info.services)
          if ("android.permission.BIND_INPUT_METHOD".equals(service.permission))
            candidates.add(service);
      if (candidates.size() > 1) {
        ComponentName current =
            ComponentName.unflattenFromString(
                Objects.toString(
                    Settings.Secure.getString(
                        c.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD),
                    ""));
        if (current != null && ConfigProvider.HOST.equals(current.getPackageName()))
          candidates.removeIf(service -> !service.name.equals(current.getClassName()));
      }
      if (candidates.size() != 1)
        throw new IllegalStateException("IME service candidates=" + candidates.size());
      ServiceInfo selected = candidates.get(0);
      if (!Objects.equals(process, selected.processName)) {
        // IME本体以外の補助プロセスはフックを解除してデタッチし、ホットリロード拒否によるDEXリークを防ぐ。
        if (attachHandle != null) {
          attachHandle.unhook();
          attachHandle = null;
        }
        detach();
        return false;
      }
      context = c;
      hostLoader = loader;
      Class<?> service = Class.forName(selected.name, false, loader);
      if (!InputMethodService.class.isAssignableFrom(service))
        throw new IllegalStateException("IME service changed");
      Method start = service.getMethod("onStartInputView", EditorInfo.class, boolean.class);
      if (!ModernHook.deoptimize(start))
        throw new IllegalStateException("IME callback unavailable");
      ModernHook.hookMethod(
          start,
          new ModernHook.Callback() {
            @Override
            protected void beforeHookedMethod(ModernHook.Param p) {
              if (retired) return;
              ime = new WeakReference<>((InputMethodService) p.thisObject);
              // Retry setup on a real input-view event if a newly installed module had not been
              // opened.
              if (!installed && !failed && !protectedMode) initialize(loader, app);
              else refresh();
            }
          });
      initialize(loader, app);
      return installed;
    } catch (Throwable error) {
      failed = true;
      enabled = false;
      report("unsupported");
      log("BOOTSTRAP_STOP " + error.getClass().getSimpleName());
      return false;
    }
  }

  protected final synchronized Object[] prepareLiveUpdate() {
    if (retired || initializing || !installed || hostLoader == null || protectedMode) return null;
    return new Object[] {context, hostLoader, ime.get()};
  }

  protected final synchronized void retireLiveUpdate() {
    retired = true;
    if (remote != null) {
      remote.unregisterOnSharedPreferenceChangeListener(remoteChanges);
      remote = null;
    }
    main.removeCallbacksAndMessages(null);
    detachObserver();
  }

  private void detachObserver() {
    if (observer != null) {
      try {
        context.getContentResolver().unregisterContentObserver(observer);
      } catch (RuntimeException ignored) {
      } finally {
        observer = null;
      }
    }
  }

  protected final void restoreInputMethod(InputMethodService service) {
    ime = new WeakReference<>(service);
  }

  private synchronized void initialize(ClassLoader loader, ApplicationInfo app) {
    if (retired || initializing || installed || failed || protectedMode) return;
    initializing = true;
    try {
      if (!refresh()) return;
      if (!usingRemote && observer == null) {
        try {
          ContentObserver config = new ContentObserver(main) {
            @Override
            public void onChange(boolean self) {
              if (!retired) refresh();
            }
          };
          context.getContentResolver().registerContentObserver(ConfigProvider.URI, false, config);
          observer = config;
        } catch (RuntimeException unavailable) {
          enabled = false;
          log("CONFIG_UNAVAILABLE: open Simeji Clean, then show the keyboard again");
          return;
        }
      }
      var guard =
          context
              .createDeviceProtectedStorageContext()
              .getSharedPreferences("net.ryuya_dev.simejiclean.guard", 0);
      long now = SystemClock.elapsedRealtime(),
          wall = System.currentTimeMillis(),
          boot = wall - now;
      long hostVersion = -1L;
      try {
        hostVersion =
            context.getPackageManager().getPackageInfo(ConfigProvider.HOST, 0).getLongVersionCode();
      } catch (Throwable ignored) {
      }
      // モジュール更新または Simeji 更新時は保護モードを自動リセットする。
      boolean sameVersion =
          guard.getInt("module_version", -1) == BuildConfig.VERSION_CODE
              && guard.getLong("host_version", -1L) == hostVersion;
      boolean sameEpoch = guard.getLong("epoch", -1) == epoch && sameVersion;
      boolean
          recent =
              StartupGuard.recent(guard.getLong("boot", 0), boot, guard.getLong("start", -1), now),
          crashed = false;
      if (sameEpoch && recent && !guard.getBoolean("blocked", false)) {
        var exits =
            context
                .getSystemService(ActivityManager.class)
                .getHistoricalProcessExitReasons(null, guard.getInt("pid", -1), 1);
        if (!exits.isEmpty()) {
          var exit = exits.get(0);
          crashed =
              process.equals(exit.getProcessName())
                  && exit.getTimestamp() >= guard.getLong("wall", Long.MAX_VALUE)
                  && (exit.getReason() == ApplicationExitInfo.REASON_CRASH
                      || exit.getReason() == ApplicationExitInfo.REASON_CRASH_NATIVE);
        }
      }
      var startup =
          StartupGuard.next(
              guard.getInt("crashes", 0),
              guard.getBoolean("blocked", false),
              sameEpoch,
              recent,
              crashed);
      protectedMode = startup.blocked();
      guard
          .edit()
          .putInt("crashes", startup.crashes())
          .putBoolean("blocked", startup.blocked())
          .putInt("pid", android.os.Process.myPid())
          .putLong("start", now)
          .putLong("wall", wall)
          .putLong("boot", boot)
          .putLong("epoch", epoch)
          .putInt("module_version", BuildConfig.VERSION_CODE)
          .putLong("host_version", hostVersion)
          .apply();
      if (protectedMode) {
        report("protected");
        return;
      }
      var bindings = PopupDiscovery.load(context, loader, app);
      profile = bindings.search();
      if (profile != null && !installSearch(profile)) profile = null;
      boolean campaignInstalled = bindings.campaign() != null && installCampaign(bindings.campaign());
      if (profile == null && !campaignInstalled) throw new IllegalStateException("No popup hook installed");
      installed = true;
      report(enabled ? "ready" : "off");
      log("READY api=102 build=" + BuildConfig.BUILD_TOKEN);
    } catch (Throwable error) {
      failed = true;
      enabled = false;
      report("unsupported");
      log("DISCOVERY_STOP " + error.getClass().getSimpleName() + ": " + error.getMessage());
    } finally {
      initializing = false;
    }
  }

  private boolean installSearch(PopupDiscovery.Profile search) {
    try {
      deoptimize(search.gate(), search.callers());
      ModernHook.hookMethod(
          search.gate(),
          new ModernHook.Callback() {
            @Override
            protected void beforeHookedMethod(ModernHook.Param p) {
              if (retired || failed || protectedMode || !enabled) return;
              if (p.args[0] == null || p.args[0].getClass() != search.popup()) return;
              try {
                InputMethodService service = ime.get();
                EditorInfo editor = service == null ? null : service.getCurrentInputEditorInfo();
                if (editor != null && "com.android.vending".equals(editor.packageName)) {
                  p.setResult(search.cancel());
                  report("blocked");
                }
              } catch (Throwable error) {
                failed = true;
                enabled = false;
                report("error");
                log("HOOK_STOP " + error.getClass().getSimpleName());
              }
            }
          });
      return true;
    } catch (RuntimeException | LinkageError error) {
      log("POPUP_HOOK_UNAVAILABLE search: " + error.getClass().getSimpleName());
      return false;
    }
  }

  private boolean installCampaign(PopupDiscovery.CampaignProfile campaign) {
    try {
      deoptimize(campaign.filter(), campaign.callers());
      ModernHook.hookMethod(
          campaign.filter(),
          new ModernHook.Callback() {
            @Override
            protected void beforeHookedMethod(ModernHook.Param p) {
              if (retired || failed || protectedMode || !enabled) return;
              try {
                if (!campaign.isKeyboardCampaign(p.thisObject)) return;
                p.setResult(false);
                report("blocked");
              } catch (IllegalAccessException error) {
                log("POPUP_READ_UNAVAILABLE campaign: " + error.getClass().getSimpleName());
              }
            }
          });
      return true;
    } catch (RuntimeException | LinkageError error) {
      log("POPUP_HOOK_UNAVAILABLE campaign: " + error.getClass().getSimpleName());
      return false;
    }
  }

  private static void deoptimize(Method method, List<Executable> callers) {
    if (!ModernHook.deoptimize(method)) throw new IllegalStateException("Popup deoptimization unavailable");
    for (var caller : callers)
      if (!ModernHook.deoptimize(caller)) throw new IllegalStateException("Caller deoptimization unavailable");
  }

  private ConfigSnapshot readConfig() {
    if (remote == null) {
      try {
        var preferences = getRemotePreferences(ConfigSnapshot.GROUP);
        preferences.registerOnSharedPreferenceChangeListener(remoteChanges);
        remote = preferences;
      } catch (RuntimeException | LinkageError unavailable) {
        // Frameworks without remote preferences continue using the existing provider.
      }
    }
    if (remote != null) {
      ConfigSnapshot config = ConfigSnapshot.remote(remote);
      if (config != null) {
        if (!usingRemote) {
          usingRemote = true;
          detachObserver();
          log("CONFIG_SOURCE vector");
        }
        return config;
      }
    }
    try (var cursor =
        context.getContentResolver().query(ConfigProvider.URI, null, null, null, null)) {
      if (cursor == null || !cursor.moveToFirst())
        throw new IllegalStateException("Configuration unavailable");
      return new ConfigSnapshot(cursor.getInt(0) != 0, cursor.getLong(1));
    }
  }

  private boolean refresh() {
    if (retired || context == null) return false;
    try {
      ConfigSnapshot config = readConfig();
      boolean wasEnabled = enabled;
      enabled = !failed && config.enabled();
      epoch = config.epoch();
      InputMethodService service = ime.get();
      if (!wasEnabled && enabled && !protectedMode && profile != null && service != null) {
        var editor = service.getCurrentInputEditorInfo();
        if (editor != null && "com.android.vending".equals(editor.packageName))
          profile.closer().invoke(profile.accessor().invoke(null), profile.popup());
      }
      if (installed || protectedMode)
        report(protectedMode ? "protected" : failed ? "error" : enabled ? "ready" : "off");
      return true;
    } catch (Throwable error) {
      enabled = false;
      report("error");
      log("CONFIG_UNAVAILABLE: open Simeji Clean, then show the keyboard again");
      return false;
    }
  }

  private void report(String state) {
    if (context == null) return;
    if (!state.equals(currentStatus)) {
      currentStatus = state;
      log("STATE " + state);
    }
    long now = SystemClock.elapsedRealtime();
    if (state.equals(deliveredStatus) || now < nextStatusRetry) return;
    try {
      Bundle data = new Bundle();
      data.putString("state", state);
      data.putString("build", BuildConfig.BUILD_TOKEN);
      if (usingRemote && !companionAvailable()) {
        nextStatusRetry = now + 5000;
        return;
      }
      context.getContentResolver().call(ConfigProvider.URI, "status", null, data);
      deliveredStatus = state;
    } catch (RuntimeException ignored) {
      nextStatusRetry = now + 5000;
    }
  }

  private boolean companionAvailable() {
    try {
      var app = context.getPackageManager().getApplicationInfo(BuildConfig.APPLICATION_ID, 0);
      return app.enabled && (app.flags & ApplicationInfo.FLAG_STOPPED) == 0;
    } catch (PackageManager.NameNotFoundException unavailable) {
      return false;
    }
  }

  static void log(String message) {
    ModernHook.log(message);
    android.util.Log.i("SimejiClean", message);
  }
}
