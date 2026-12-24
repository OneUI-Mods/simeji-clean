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
import dev.ryuya.xposedkit.CancelHandle;
import dev.ryuya.xposedkit.HookTransaction;
import dev.ryuya.xposedkit.HotReloadGate;
import dev.ryuya.xposedkit.ProcessGuards;
import io.github.libxposed.api.*;
import io.github.libxposed.api.XposedInterface.HookHandle;
import java.lang.ref.WeakReference;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

public class HookEntry extends XposedModule {
  private static final String GUARD_PREFS = "net.ryuya_dev.simejiclean.guard";
  protected final HotReloadGate hotReloadGate = new HotReloadGate();
  private final SimejiCrashGuard crashGuard = new SimejiCrashGuard();
  private Context context;
  private volatile boolean enabled, failed, protectedMode, retired, installed;
  private boolean initializing, scanning;
  private int discoveryGeneration;
  private Consumer<Boolean> pendingCompletion;
  private volatile ClassLoader hostLoader;
  private volatile AutoDeoptSession deoptSession;
  private ContentObserver observer;
  private volatile Handler main;
  private final ThreadPoolExecutor discoveryExecutor = createDiscoveryExecutor();
  private SharedPreferences remote;
  private volatile boolean usingRemote;
  private final SharedPreferences.OnSharedPreferenceChangeListener remoteChanges =
      (preferences, key) -> {
        if (!retired && !hotReloadGate.isRetired() && (key == null || ConfigSnapshot.KEY.equals(key))) {
          Handler handler = main;
          if (handler != null) handler.post(this::refresh);
        }
      };
  private long epoch;
  private volatile WeakReference<InputMethodService> ime = new WeakReference<>(null);
  private String process, currentStatus = "", deliveredStatus = "";
  private long nextStatusRetry;
  private PopupDiscovery.Profile profile;
  private HookHandle attachHandle;

  @Override
  public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam p) {
    ModernHook.attach(this, hotReloadGate);
    process = p.getProcessName();
  }

  static boolean isEligibleTargetProcess(
      String packageName, String processName, boolean isFirstPackage, boolean isolated) {
    return ConfigProvider.HOST.equals(packageName)
        && ProcessGuards.isEligibleAppProcess(
            packageName, processName, isFirstPackage, false, Set.of(), isolated);
  }

  @Override
  public synchronized void onPackageReady(XposedModuleInterface.PackageReadyParam p) {
    if (!p.isFirstPackage()) return;
    if (!isEligibleTargetProcess(
        p.getPackageName(), process, true, ProcessGuards.isIsolatedProcess())) {
      // 対象外のプロセスではフックを登録せずにデタッチする。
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
                bootstrap((Context) call.args[0], p.getClassLoader(), p.getApplicationInfo(), null);
              }
            });
  }

  protected final boolean bootstrap(
      Context c, ClassLoader loader, ApplicationInfo app, Consumer<Boolean> onComplete) {
    HookTransaction transaction = new HookTransaction();
    HookHandle attach = null;
    Consumer<Boolean> completion = null;
    boolean installedSuccess = false;
    boolean rollback = true;
    boolean wrongProcess = false;
    try {
      synchronized (this) {
        attach = attachHandle;
        attachHandle = null;
        if (onComplete != null) addCompletionLocked(onComplete);
        try {
          if (retired || hotReloadGate.isRetired() || failed || protectedMode) return false;
          if (!installed && !scanning && !initializing) {
            if (context == null) {
              ServiceInfo selected = selectInputService(c);
              if (!Objects.equals(process, selected.processName)) {
                wrongProcess = true;
                return false;
              }
              hookInputService(c, loader, app, selected, transaction);
            }
            initialize(loader, app, transaction);
            // 設定が未準備なら、次の入力開始時に再試行するフックだけを残す。
            if (!failed && !protectedMode) {
              if (!installed && !scanning) transaction.commit();
              rollback = false;
            }
          }
          installedSuccess = installed;
          return installed || scanning;
        } catch (Throwable error) {
          failed = true;
          enabled = false;
          report("unsupported");
          log("BOOTSTRAP_STOP " + error.getClass().getSimpleName());
          return false;
        } finally {
          if (!scanning) completion = takeCompletionLocked();
        }
      }
    } finally {
      // 解除処理や完了通知からの再入に備えて、モニタを解放してから呼ぶ。
      try {
        if (rollback) transaction.rollback();
        if (attach != null) cancelSafely(attach::unhook);
        if (wrongProcess) detach();
      } finally {
        if (completion != null) completion.accept(installedSuccess);
      }
    }
  }

  private void addCompletionLocked(Consumer<Boolean> callback) {
    Consumer<Boolean> previous = pendingCompletion;
    if (previous == null) {
      pendingCompletion = callback;
      return;
    }
    // 同じ探索中に再度要求された場合も、先の通知の例外で次の通知を失わない。
    pendingCompletion =
        success -> {
          try {
            previous.accept(success);
          } finally {
            callback.accept(success);
          }
        };
  }

  private Consumer<Boolean> takeCompletionLocked() {
    Consumer<Boolean> completion = pendingCompletion;
    pendingCompletion = null;
    return completion;
  }

  private static void cancelSafely(CancelHandle action) {
    try {
      action.cancel();
    } catch (Throwable error) {
      log("CLEANUP_FAILED " + error.getClass().getSimpleName());
    }
  }

  private static ServiceInfo selectInputService(Context c)
      throws PackageManager.NameNotFoundException {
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
    return candidates.get(0);
  }

  private void hookInputService(
      Context c,
      ClassLoader loader,
      ApplicationInfo app,
      ServiceInfo selected,
      HookTransaction transaction)
      throws ReflectiveOperationException {
    context = c;
    hostLoader = loader;
    main = new Handler(Looper.getMainLooper());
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
    transaction.addHook(
        ModernHook.hookMethod(
            start,
            new ModernHook.Callback() {
              @Override
              protected void beforeHookedMethod(ModernHook.Param p) {
                if (retired || hotReloadGate.isRetired()) return;
                restoreInputMethod((InputMethodService) p.thisObject);
                // 設定の取得に失敗した場合だけ、入力開始時に初期化を再試行する。
                synchronized (HookEntry.this) {
                  if (installed || initializing || scanning || failed || protectedMode) {
                    refresh();
                    return;
                  }
                }
                bootstrap(c, loader, app, null);
              }
            }));
  }

  protected final boolean prepareAndRetireLiveUpdate(XposedModuleInterface.HotReloadingParam param) {
    Consumer<Boolean> completion;
    synchronized (this) {
      if (retired || initializing || scanning || !installed || hostLoader == null || protectedMode)
        return false;
      param.setSavedInstanceState(new Object[] {context, hostLoader, ime.get()});
      completion = retireLiveUpdate();
    }
    // ゲートの書き込みロックも解放された後に、旧世代のフックを解除する。
    if (completion != null) hotReloadGate.addRetireAction(() -> completion.accept(false));
    return true;
  }

  /** 保存と同じモニタ内で停止し、登録済みフックの解除は次の世代に任せる。 */
  private synchronized Consumer<Boolean> retireLiveUpdate() {
    retired = true;
    discoveryGeneration++;
    scanning = false;
    AutoDeoptSession session = deoptSession;
    deoptSession = null;
    if (session != null) cancelSafely(session::retire);
    cancelSafely(discoveryExecutor::shutdownNow);
    SharedPreferences currentRemote = remote;
    remote = null;
    if (currentRemote != null)
      cancelSafely(() -> currentRemote.unregisterOnSharedPreferenceChangeListener(remoteChanges));
    if (main != null) cancelSafely(() -> main.removeCallbacksAndMessages(null));
    detachObserver();
    return takeCompletionLocked();
  }

  private synchronized void detachObserver() {
    ContentObserver current = observer;
    observer = null;
    if (current != null)
      cancelSafely(() -> context.getContentResolver().unregisterContentObserver(current));
  }

  protected final void restoreInputMethod(InputMethodService service) {
    ime = new WeakReference<>(service);
  }

  private synchronized void initialize(
      ClassLoader loader, ApplicationInfo app, HookTransaction transaction) {
    initializing = true;
    try {
      if (!refresh()) return;
      if (!usingRemote && observer == null) {
        try {
          ContentObserver config = new ContentObserver(main) {
            @Override
            public void onChange(boolean self) {
              if (!retired && !hotReloadGate.isRetired()) refresh();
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
        report("protected");
        return;
      }
      if (!crashGuard.beginAttempt(context, BuildConfig.VERSION_CODE, epoch)) {
        protectedMode = true;
        report("protected");
        log("CRASH_GUARD_BLOCKED");
        return;
      }
      // キャッシュヒット時は即座にフックを適用し、キャッシュミス時のみ専用バックグラウンドで DEX 解析する。
      var cached = PopupDiscovery.loadCached(context, loader, app);
      if (cached != null) {
        applyBindings(cached, guard, transaction);
        return;
      }
      startBackgroundDiscovery(loader, app, transaction);
    } catch (Throwable error) {
      discoveryFailed(error);
    } finally {
      initializing = false;
    }
  }

  private void discoveryFailed(Throwable error) {
    failed = true;
    enabled = false;
    report("unsupported");
    log("DISCOVERY_STOP " + error.getClass().getSimpleName() + ": " + error.getMessage());
  }

  /** 探索が受理された場合だけ、フックの確定と完了通知を探索側へ引き継ぐ。 */
  private void startBackgroundDiscovery(
      ClassLoader loader, ApplicationInfo app, HookTransaction transaction) {
    final int expectedGeneration = discoveryGeneration;
    final Context hostContext = context;
    log("DISCOVERY_ASYNC_START");
    discoveryExecutor.execute(
        () -> {
          Runnable result;
          try {
            var bindings = PopupDiscovery.discoverAndCache(hostContext, loader, app);
            result = () -> completeBackgroundDiscovery(expectedGeneration, bindings, null, transaction);
          } catch (Throwable error) {
            result = () -> completeBackgroundDiscovery(expectedGeneration, null, error, transaction);
          }
          try {
            if (main.post(result)) return;
          } catch (Throwable error) {
            log("DISCOVERY_POST_FAILED " + error.getClass().getSimpleName());
          }
          abandonBackgroundDiscovery(transaction);
        });
    // 実行拒否時は未探索のままにする。完了側もこのモニタを取るので先に完了しない。
    scanning = true;
  }

  /** Looper 終了時にはメインスレッドの処理を待たずに旧フックを解放する。 */
  final void abandonBackgroundDiscovery(HookTransaction transaction) {
    Consumer<Boolean> completion;
    synchronized (this) {
      scanning = false;
      completion = takeCompletionLocked();
    }
    transaction.rollback();
    if (completion != null) completion.accept(false);
  }

  /** バックグラウンド解析の完了結果をメイン Looper 上で検証・適用する。 */
  final void completeBackgroundDiscovery(
      int expectedGeneration,
      PopupDiscovery.Bindings bindings,
      Throwable error,
      HookTransaction transaction) {
    Consumer<Boolean> completion = null;
    boolean installedSuccess = false;
    try {
      synchronized (this) {
        scanning = false;
        completion = takeCompletionLocked();
        if (retired
            || hotReloadGate.isRetired()
            || expectedGeneration != discoveryGeneration
            || installed
            || protectedMode) return;
        try {
          if (error != null) throw error;
          var guard =
              context.createDeviceProtectedStorageContext().getSharedPreferences(GUARD_PREFS, 0);
          applyBindings(bindings, guard, transaction);
          installedSuccess = true;
        } catch (Throwable failure) {
          discoveryFailed(failure);
        }
      }
    } finally {
      if (!installedSuccess) transaction.rollback();
      if (completion != null) completion.accept(installedSuccess);
    }
  }

  private void applyBindings(
      PopupDiscovery.Bindings bindings, SharedPreferences guard, HookTransaction transaction) {
    PopupDiscovery.Profile search = bindings.search();
    PopupDiscovery.CampaignProfile campaign = bindings.campaign();
    // 片方の登録に失敗しても、成功した機能は有効にする。
    PopupDiscovery.Profile installedSearch =
        search != null && installSearch(search, transaction) ? search : null;
    boolean campaignInstalled = campaign != null && installCampaign(campaign, transaction);
    if (installedSearch == null && !campaignInstalled)
      throw new IllegalStateException("No popup hook installed");
    String hints = collectHookHints(installedSearch, campaignInstalled ? campaign : null);
    if (!hints.isEmpty()) {
      guard.edit().putString("hook_classes", hints).commit();
    }
    crashGuard.markHealthy(context, BuildConfig.VERSION_CODE, epoch);
    report(enabled ? "ready" : "off");
    log("READY api=102 build=" + BuildConfig.BUILD_TOKEN);
    transaction.commit();
    profile = installedSearch;
    installed = true;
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

  private boolean installSearch(PopupDiscovery.Profile search, HookTransaction transaction) {
    try {
      deoptimize(search.gate(), search.callers());
      deoptSession.record(search.gate());
      deoptSession.deoptimizeClassesSync(search.gate().getDeclaringClass(), search.popup());
      deoptSession.deoptimizeSync(search.callers());
      transaction.addHook(
          ModernHook.hookMethod(
              search.gate(),
              new ModernHook.Callback() {
                @Override
                protected void beforeHookedMethod(ModernHook.Param p) {
                  if (!installed || retired || failed || protectedMode || !enabled) return;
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
              }));
      return true;
    } catch (RuntimeException | LinkageError error) {
      log("POPUP_HOOK_UNAVAILABLE search: " + error.getClass().getSimpleName());
      return false;
    }
  }

  private boolean installCampaign(
      PopupDiscovery.CampaignProfile campaign, HookTransaction transaction) {
    try {
      deoptimize(campaign.filter(), campaign.callers());
      deoptSession.record(campaign.filter());
      deoptSession.deoptimizeClassesSync(campaign.filter().getDeclaringClass());
      deoptSession.deoptimizeSync(campaign.callers());
      transaction.addHook(
          ModernHook.hookMethod(
              campaign.filter(),
              new ModernHook.Callback() {
                @Override
                protected void beforeHookedMethod(ModernHook.Param p) {
                  if (!installed || retired || failed || protectedMode || !enabled) return;
                  try {
                    if (!campaign.isKeyboardCampaign(p.thisObject)) return;
                    p.setResult(false);
                    report("blocked");
                  } catch (IllegalAccessException error) {
                    log("POPUP_READ_UNAVAILABLE campaign: " + error.getClass().getSimpleName());
                  }
                }
              }));
      return true;
    } catch (RuntimeException | LinkageError error) {
      log("POPUP_HOOK_UNAVAILABLE campaign: " + error.getClass().getSimpleName());
      return false;
    }
  }

  private static void deoptimize(Method method, List<Executable> callers) {
    if (!ModernHook.deoptimize(method))
      throw new IllegalStateException("Popup deoptimization unavailable");
    for (var caller : callers)
      if (!ModernHook.deoptimize(caller))
        throw new IllegalStateException("Caller deoptimization unavailable");
  }

  final synchronized ConfigSnapshot readRemoteConfig() {
    if (retired || hotReloadGate.isRetired()) return null;
    SharedPreferences currentRemote = remote;
    if (currentRemote == null) {
      try {
        var preferences = getRemotePreferences(ConfigSnapshot.GROUP);
        preferences.registerOnSharedPreferenceChangeListener(remoteChanges);
        remote = preferences;
        currentRemote = preferences;
      } catch (RuntimeException | LinkageError unavailable) {
        // リモート設定を使えない環境では従来のプロバイダから読み込む。
      }
    }
    return currentRemote == null ? null : ConfigSnapshot.remote(currentRemote);
  }

  private synchronized ConfigSnapshot readConfig() {
    if (retired || hotReloadGate.isRetired() || context == null) return null;
    ConfigSnapshot config = readRemoteConfig();
    if (config != null) {
      if (!usingRemote) {
        usingRemote = true;
        detachObserver();
        log("CONFIG_SOURCE vector");
      }
      return config;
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

  private synchronized boolean refresh() {
    if (retired || hotReloadGate.isRetired() || context == null) return false;
    try {
      ConfigSnapshot config = readConfig();
      if (retired || hotReloadGate.isRetired() || config == null) return false;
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
      if (retired || hotReloadGate.isRetired()) return false;
      enabled = false;
      report("error");
      log("CONFIG_UNAVAILABLE: open Simeji Clean, then show the keyboard again");
      return false;
    }
  }

  private synchronized void report(String state) {
    if (retired || hotReloadGate.isRetired() || context == null) return;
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
    // デタッチ後などにログ出力が失敗しても、残りの解除や完了通知を続行する。
    try {
      ModernHook.log(message);
    } catch (RuntimeException | LinkageError ignored) {
    }
    try {
      android.util.Log.i("SimejiClean", message);
    } catch (RuntimeException | LinkageError ignored) {
    }
  }
}
