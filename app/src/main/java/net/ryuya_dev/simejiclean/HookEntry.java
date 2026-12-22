package net.ryuya_dev.simejiclean;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.database.ContentObserver;
import android.inputmethodservice.InputMethodService;
import android.os.*;
import android.provider.Settings;
import android.view.inputmethod.EditorInfo;
import dev.ryuya.xposedkit.AutoDeoptSession;
import io.github.libxposed.api.*;
import java.lang.ref.WeakReference;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.*;

public class HookEntry extends XposedModule {
  private static final String GUARD_PREFS = "net.ryuya_dev.simejiclean.guard";
  private final SimejiCrashGuard crashGuard = new SimejiCrashGuard();
  private Context context;
  private volatile boolean enabled, failed, protectedMode, retired;
  private boolean installed, initializing, scanning;
  private int discoveryGeneration;
  private Runnable onInstalledCallback;
  private volatile ClassLoader hostLoader;
  private volatile AutoDeoptSession deoptSession;
  private ContentObserver observer;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final ThreadPoolExecutor discoveryExecutor = createDiscoveryExecutor();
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
    return bootstrap(c, loader, app, null);
  }

  protected final synchronized boolean bootstrap(
      Context c, ClassLoader loader, ApplicationInfo app, Runnable onInstalled) {
    if (retired) return false;
    if (onInstalled != null) onInstalledCallback = onInstalled;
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
      AutoDeoptSession previous = deoptSession;
      if (previous != null) previous.retire();
      // 呼び出し元の探索は既存の dexlib2 に任せ、第1層のリフレクションだけを使う。
      deoptSession =
          new AutoDeoptSession(
              this, loader, null, BuildConfig.VERSION_CODE, "simeji_clean_layer1", "SimejiClean");
      Class<?> service = Class.forName(selected.name, false, loader);
      if (!InputMethodService.class.isAssignableFrom(service))
        throw new IllegalStateException("IME service changed");
      Method start = service.getMethod("onStartInputView", EditorInfo.class, boolean.class);
      if (!ModernHook.deoptimize(start))
        throw new IllegalStateException("IME callback unavailable");
      deoptSession.record(start);
      deoptSession.deoptimizeClassesSync(service);
      ModernHook.hookMethod(
          start,
          new ModernHook.Callback() {
            @Override
            protected void beforeHookedMethod(ModernHook.Param p) {
              if (retired) return;
              ime = new WeakReference<>((InputMethodService) p.thisObject);
              // 初回起動時に設定未準備だった場合は、実際のキーボード表示イベントで再試行する。
              if (!installed && !scanning && !failed && !protectedMode) initialize(loader, app);
              else refresh();
            }
          });
      initialize(loader, app);
      return installed || scanning;
    } catch (Throwable error) {
      failed = true;
      enabled = false;
      onInstalledCallback = null;
      report("unsupported");
      log("BOOTSTRAP_STOP " + error.getClass().getSimpleName());
      return false;
    }
  }

  protected final synchronized Object[] prepareLiveUpdate() {
    if (retired || initializing || scanning || !installed || hostLoader == null || protectedMode)
      return null;
    return new Object[] {context, hostLoader, ime.get()};
  }

  protected final synchronized void retireLiveUpdate() {
    retired = true;
    AutoDeoptSession session = deoptSession;
    if (session != null) {
      session.retire();
      deoptSession = null;
    }
    // 進行中のバックグラウンド探索結果を旧世代として破棄できるよう世代番号を進める。
    discoveryGeneration++;
    scanning = false;
    onInstalledCallback = null;
    discoveryExecutor.shutdownNow();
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
    if (retired || initializing || scanning || installed || failed || protectedMode) return;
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
      var guard = context.createDeviceProtectedStorageContext().getSharedPreferences(GUARD_PREFS, 0);
      long now = SystemClock.elapsedRealtime(),
          wall = System.currentTimeMillis(),
          boot = wall - now;
      long hostVersion = -1L;
      try {
        hostVersion =
            context.getPackageManager().getPackageInfo(ConfigProvider.HOST, 0).getLongVersionCode();
      } catch (Throwable ignored) {
      }
      // モジュール更新・Simeji 更新・OS 更新・手動リセット時は保護モードを自動リセットする。
      boolean sameEpoch =
          StartupGuard.sameGeneration(
              guard.getInt("module_version", -1),
              BuildConfig.VERSION_CODE,
              guard.getLong("host_version", -1L),
              hostVersion,
              guard.getString("fingerprint", ""),
              Build.FINGERPRINT,
              guard.getLong("epoch", -1),
              epoch);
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
          if (process.equals(exit.getProcessName())
              && exit.getTimestamp() >= guard.getLong("wall", Long.MAX_VALUE)) {
            int reason = exit.getReason();
            boolean isJavaCrash = reason == ApplicationExitInfo.REASON_CRASH;
            boolean isNativeCrash = reason == ApplicationExitInfo.REASON_CRASH_NATIVE;
            String trace = null;
            if (isJavaCrash) {
              try {
                trace = StartupGuard.readTraceSnippet(exit.getTraceInputStream());
              } catch (Throwable ignored) {
              }
            }
            List<String> hookHints = parseHookHints(guard.getString("hook_classes", ""));
            crashed =
                StartupGuard.shouldCountCrash(
                    isJavaCrash, isNativeCrash, exit.getImportance(), trace, hookHints);
          }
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
      // 直後の探索やフック初期化でクラッシュしても記録が失われないよう同期 commit() で保存する。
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
          .putString("fingerprint", Build.FINGERPRINT)
          .commit();
      if (protectedMode) {
        onInstalledCallback = null;
        report("protected");
        return;
      }
      if (!crashGuard.beginAttempt(context, BuildConfig.VERSION_CODE, epoch)) {
        protectedMode = true;
        onInstalledCallback = null;
        report("protected");
        log("CRASH_GUARD_BLOCKED");
        return;
      }
      // キャッシュヒット時は即座にフックを適用し、キャッシュミス時のみ専用バックグラウンドで DEX 解析する。
      var cached = PopupDiscovery.loadCached(context, loader, app);
      if (cached != null) {
        applyBindings(cached, guard);
        return;
      }
      startBackgroundDiscovery(loader, app);
    } catch (Throwable error) {
      failed = true;
      enabled = false;
      onInstalledCallback = null;
      report("unsupported");
      log("DISCOVERY_STOP " + error.getClass().getSimpleName() + ": " + error.getMessage());
    } finally {
      initializing = false;
    }
  }

  /** IME メインスレッドをブロックせずにバックグラウンドで DEX 解析を実行する。 */
  private void startBackgroundDiscovery(ClassLoader loader, ApplicationInfo app) {
    if (retired || scanning || installed || failed || protectedMode) return;
    scanning = true;
    final int expectedGeneration = discoveryGeneration;
    final Context hostContext = context;
    log("DISCOVERY_ASYNC_START");
    try {
      discoveryExecutor.execute(
          () -> {
            try {
              var discovered = PopupDiscovery.discoverAndCache(hostContext, loader, app);
              main.post(() -> completeBackgroundDiscovery(expectedGeneration, discovered, null));
            } catch (Throwable error) {
              main.post(() -> completeBackgroundDiscovery(expectedGeneration, null, error));
            }
          });
    } catch (RejectedExecutionException rejected) {
      scanning = false;
    }
  }

  /** バックグラウンド解析の完了結果をメイン Looper 上で検証・適用する（旧世代は破棄）。 */
  private synchronized void completeBackgroundDiscovery(
      int expectedGeneration, PopupDiscovery.Bindings bindings, Throwable error) {
    scanning = false;
    if (retired || expectedGeneration != discoveryGeneration || installed || protectedMode) return;
    if (error != null) {
      failed = true;
      enabled = false;
      onInstalledCallback = null;
      report("unsupported");
      log("DISCOVERY_STOP " + error.getClass().getSimpleName() + ": " + error.getMessage());
      return;
    }
    try {
      var guard = context.createDeviceProtectedStorageContext().getSharedPreferences(GUARD_PREFS, 0);
      applyBindings(bindings, guard);
    } catch (Throwable applyError) {
      failed = true;
      enabled = false;
      onInstalledCallback = null;
      report("unsupported");
      log("DISCOVERY_STOP " + applyError.getClass().getSimpleName() + ": " + applyError.getMessage());
    }
  }

  private void applyBindings(PopupDiscovery.Bindings bindings, SharedPreferences guard) {
    profile = bindings.search();
    if (profile != null && !installSearch(profile)) profile = null;
    boolean campaignInstalled = bindings.campaign() != null && installCampaign(bindings.campaign());
    if (profile == null && !campaignInstalled)
      throw new IllegalStateException("No popup hook installed");
    String hints = collectHookHints(profile, campaignInstalled ? bindings.campaign() : null);
    if (!hints.isEmpty()) {
      guard.edit().putString("hook_classes", hints).commit();
    }
    crashGuard.markHealthy(context, BuildConfig.VERSION_CODE, epoch);
    installed = true;
    report(enabled ? "ready" : "off");
    log("READY api=102 build=" + BuildConfig.BUILD_TOKEN);
    Runnable callback = onInstalledCallback;
    onInstalledCallback = null;
    if (callback != null) callback.run();
  }

  private static String collectHookHints(
      PopupDiscovery.Profile search, PopupDiscovery.CampaignProfile campaign) {
    LinkedHashSet<String> names = new LinkedHashSet<>();
    if (search != null) {
      names.add(search.popup().getName());
      names.add(search.gate().getDeclaringClass().getName());
    }
    if (campaign != null) {
      names.add(campaign.filter().getDeclaringClass().getName());
    }
    return String.join("\n", names);
  }

  private static List<String> parseHookHints(String stored) {
    if (stored == null || stored.isBlank()) return List.of();
    List<String> result = new ArrayList<>();
    for (String line : stored.split("\n")) {
      String trimmed = line.trim();
      if (!trimmed.isEmpty()) result.add(trimmed);
    }
    return result;
  }

  private static ThreadPoolExecutor createDiscoveryExecutor() {
    ThreadPoolExecutor executor =
        new ThreadPoolExecutor(
            1,
            1,
            10L,
            TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(),
            task -> {
              Thread thread = new Thread(task, "SimejiCleanDiscovery");
              thread.setDaemon(true);
              return thread;
            });
    executor.allowCoreThreadTimeOut(true);
    return executor;
  }

  private boolean installSearch(PopupDiscovery.Profile search) {
    try {
      deoptimize(search.gate(), search.callers());
      deoptSession.record(search.gate());
      deoptSession.deoptimizeClassesSync(search.gate().getDeclaringClass(), search.popup());
      deoptSession.deoptimizeSync(search.callers());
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
      deoptSession.record(campaign.filter());
      deoptSession.deoptimizeClassesSync(campaign.filter().getDeclaringClass());
      deoptSession.deoptimizeSync(campaign.callers());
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
    try (ContentProviderClient client =
        context.getContentResolver().acquireUnstableContentProviderClient(ConfigProvider.URI)) {
      if (client == null) throw new IllegalStateException("Configuration unavailable");
      try (var cursor = client.query(ConfigProvider.URI, null, null, null, null)) {
        if (cursor == null || !cursor.moveToFirst())
          throw new IllegalStateException("Configuration unavailable");
        return new ConfigSnapshot(cursor.getInt(0) != 0, cursor.getLong(1));
      }
    } catch (RemoteException error) {
      throw new IllegalStateException("Configuration unavailable", error);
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
      try (ContentProviderClient client =
          context.getContentResolver().acquireUnstableContentProviderClient(ConfigProvider.URI)) {
        if (client == null) {
          nextStatusRetry = now + 5000;
          return;
        }
        client.call("status", null, data);
      }
      deliveredStatus = state;
    } catch (RemoteException | RuntimeException ignored) {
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
