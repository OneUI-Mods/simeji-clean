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
import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

public class HookEntry extends XposedModule {
  private static final String GUARD_PREFS = "net.ryuya_dev.simejiclean.guard";
  protected final HotReloadGate hotReloadGate = new HotReloadGate();
  private final SimejiCrashGuard crashGuard = new SimejiCrashGuard();
  private final HookTransaction inputHooks = new HookTransaction();
  private final ThreadPoolExecutor discoveryExecutor = createExecutor("SimejiCleanDiscovery");
  private final StatusReporter statusReporter =
      new StatusReporter(createExecutor("SimejiCleanStatus"), this::sendStatus);
  private final AtomicBoolean refreshQueued = new AtomicBoolean();
  private volatile boolean enabled, failed, protectedMode, retired, installed, scanning;
  private volatile boolean configUnavailable, usingRemote;
  private volatile long nextRemoteProbe = Long.MAX_VALUE;
  private int discoveryGeneration;
  private Consumer<Boolean> pendingCompletion;
  private Context context;
  private ClassLoader hostLoader;
  private ApplicationInfo hostApp;
  private AutoDeoptSession deoptSession;
  private ModernHook.Deoptimizer deoptimizer;
  private ContentObserver observer;
  private Handler main;
  private SharedPreferences remote;
  private SharedPreferences startupRecord;
  private final SharedPreferences.OnSharedPreferenceChangeListener remoteChanges =
      (preferences, key) -> {
        if (key == null || ConfigSnapshot.KEY.equals(key)) requestRefresh();
      };
  private long epoch;
  private volatile WeakReference<InputMethodService> ime = new WeakReference<>(null);
  private String process;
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
        ModernHook.afterMethod(
            Application.class,
            "attach",
            Context.class,
            host -> bootstrap((Context) host, p.getClassLoader(), p.getApplicationInfo(), null));
  }

  private boolean stopped() {
    return retired || hotReloadGate.isRetired() || failed || protectedMode;
  }

  protected final boolean bootstrap(
      Context host, ClassLoader loader, ApplicationInfo app, Consumer<Boolean> onComplete) {
    HookHandle attach = null;
    Consumer<Boolean> completion = null;
    boolean installedSuccess = false;
    boolean wrongProcess = false;
    boolean terminal = false;
    try {
      synchronized (this) {
        attach = attachHandle;
        attachHandle = null;
        if (onComplete != null) addCompletionLocked(onComplete);
        try {
          if (stopped()) return false;
          if (!installed && !scanning) {
            if (context == null) {
              ServiceInfo selected = selectInputService(host);
              if (!Objects.equals(process, selected.processName)) {
                wrongProcess = true;
                return false;
              }
              hookInputService(host, loader, app, selected);
            }
            startBackgroundDiscovery();
          }
          installedSuccess = installed;
          return installed || scanning;
        } catch (Throwable error) {
          discoveryFailed(error);
          terminal = true;
          return false;
        } finally {
          if (!scanning) completion = takeCompletionLocked();
        }
      }
    } finally {
      // 解除処理や完了通知からの再入に備えて、モニタを解放してから呼ぶ。
      try {
        if (attach != null) cancelSafely(attach::unhook);
        if (terminal) finishTerminal();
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
      Context host, ClassLoader loader, ApplicationInfo app, ServiceInfo selected)
      throws ReflectiveOperationException {
    context = host;
    hostLoader = loader;
    hostApp = app;
    main = new Handler(Looper.getMainLooper());
    deoptSession =
        new AutoDeoptSession(
            this, loader, null, BuildConfig.VERSION_CODE, "simeji_clean_layer1", "SimejiClean");
    deoptimizer = new ModernHook.Deoptimizer(deoptSession);
    Class<?> service = Class.forName(selected.name, false, loader);
    if (!InputMethodService.class.isAssignableFrom(service))
      throw new IllegalStateException("IME service changed");
    Method start = service.getMethod("onStartInputView", EditorInfo.class, boolean.class);
    deoptimizer.prepare(start, List.of(), service);
    // 設定が未準備の間も再試行できるよう、IME の登録は探索のトランザクションと分けて保持する。
    inputHooks.addHook(
        ModernHook.aroundMethod(
            start,
            ModernHook.before(
                chain -> {
                  if (!stopped()) {
                    restoreInputMethod((InputMethodService) chain.getThisObject());
                    statusReporter.retryIfDue();
                    if (!scanning && (!installed || configUnavailable)) requestRefresh();
                    else if (installed && System.nanoTime() >= nextRemoteProbe)
                      requestRemoteProbe();
                  }
                  return ModernHook.PROCEED;
                })));
    inputHooks.commit();
  }

  protected final boolean prepareAndRetireLiveUpdate(
      XposedModuleInterface.HotReloadingParam param) {
    Consumer<Boolean> completion;
    synchronized (this) {
      if (retired || scanning || !installed || hostLoader == null || protectedMode) return false;
      param.setSavedInstanceState(new Object[] {context, hostLoader, ime.get()});
      retired = true;
      stopResources(true);
      completion = takeCompletionLocked();
    }
    // ゲートの書き込みロックも解放された後に、旧世代のフックを解除する。
    if (completion != null) hotReloadGate.addRetireAction(() -> completion.accept(false));
    return true;
  }

  /** ホット更新時のフックハンドルの解除は、新世代が登録を終えてから行う。 */
  private synchronized void stopResources(boolean hotReload) {
    discoveryGeneration++;
    scanning = false;
    enabled = false;
    detachRemote();
    detachObserver();
    if (main != null) cancelSafely(() -> main.removeCallbacksAndMessages(null));
    discoveryExecutor.getQueue().clear();
    discoveryExecutor.shutdown();
    AutoDeoptSession session = deoptSession;
    deoptimizer = null;
    deoptSession = null;
    if (session != null) {
      if (hotReload) hotReloadGate.addRequiredRetireAction(session.asRetireHandle());
      else
        cancelSafely(
            () -> {
              if (!session.awaitRetire()) log("DEOPT_RETIRE_TIMEOUT");
            });
    }
    if (hotReload) statusReporter.close(true);
    ime.clear();
    profile = null;
    hostApp = null;
    hostLoader = null;
  }

  /** 処理済みの失敗では、先行登録も含めて元に戻した後に試行を閉じる。 */
  private void finishTerminal() {
    inputHooks.releaseAll();
    stopResources(false);
    if (startupRecord != null)
      cancelSafely(() -> startupRecord.edit().putBoolean("hooks_active", false).commit());
    cancelSafely(crashGuard::finishAttempt);
    try {
      report(protectedMode ? "protected" : "unsupported");
    } finally {
      statusReporter.close(false);
    }
  }

  private void detachRemote() {
    SharedPreferences current = remote;
    remote = null;
    if (current != null)
      cancelSafely(() -> current.unregisterOnSharedPreferenceChangeListener(remoteChanges));
  }

  private void detachObserver() {
    ContentObserver current = observer;
    observer = null;
    if (current != null)
      cancelSafely(() -> context.getContentResolver().unregisterContentObserver(current));
  }

  protected final void restoreInputMethod(InputMethodService service) {
    if (ime.get() != service) ime = new WeakReference<>(service);
  }

  private boolean beginGuard() {
    var guard = context.createDeviceProtectedStorageContext().getSharedPreferences(GUARD_PREFS, 0);
    long now = SystemClock.elapsedRealtime(), wall = System.currentTimeMillis(), boot = wall - now;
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
    boolean recent =
        StartupGuard.recent(guard.getLong("boot", 0), boot, guard.getLong("start", -1), now);
    boolean crashed = false;
    int previousPid = guard.getInt("pid", -1);
    boolean hooksActive = guard.getBoolean("hooks_active", false);
    if (sameEpoch
        && recent
        && hooksActive
        && previousPid > 0
        && !guard.getBoolean("blocked", false)) {
      var exits =
          context
              .getSystemService(ActivityManager.class)
              .getHistoricalProcessExitReasons(null, previousPid, 1);
      if (!exits.isEmpty()) {
        var exit = exits.get(0);
        crashed =
            process.equals(exit.getProcessName())
                && StartupGuard.shouldCountCrash(
                    exit.getReason(),
                    exit.getImportance(),
                    exit.getPid(),
                    exit.getTimestamp(),
                    previousPid,
                    guard.getLong("wall", -1),
                    wall,
                    hooksActive);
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
    startupRecord = guard;
    guard
        .edit()
        .putBoolean("hooks_active", !protectedMode)
        .remove("hook_classes")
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
    if (protectedMode) return false;
    if (crashGuard.beginAttempt(context, BuildConfig.VERSION_CODE, epoch)) return true;
    protectedMode = true;
    log("CRASH_GUARD_BLOCKED");
    return false;
  }

  private void discoveryFailed(Throwable error) {
    failed = true;
    installed = false;
    enabled = false;
    log("DISCOVERY_STOP " + error.getClass().getSimpleName() + ": " + error.getMessage());
  }

  /** 設定・起動記録・キャッシュの検証も含め、入力処理中には同期通信や ZIP 走査をしない。 */
  private void startBackgroundDiscovery() {
    int generation = discoveryGeneration;
    HookTransaction transaction = new HookTransaction();
    discoveryExecutor.execute(
        () -> {
          log("DISCOVERY_ASYNC_START");
          Runnable result;
          try {
            if (!refresh(false)) {
              deferDiscovery();
              return;
            }
            PopupDiscovery.Bindings bindings =
                beginGuard() ? PopupDiscovery.load(context, hostLoader, hostApp) : null;
            result = () -> completeBackgroundDiscovery(generation, bindings, null, transaction);
          } catch (Throwable error) {
            result = () -> completeBackgroundDiscovery(generation, null, error, transaction);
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

  /** 設定未取得だけは終端扱いにせず、次の入力開始または設定通知で再試行する。 */
  private void deferDiscovery() {
    Consumer<Boolean> completion;
    synchronized (this) {
      scanning = false;
      completion = takeCompletionLocked();
    }
    if (completion != null) completion.accept(false);
  }

  final void abandonBackgroundDiscovery(HookTransaction transaction) {
    completeBackgroundDiscovery(
        discoveryGeneration,
        null,
        new IllegalStateException("Discovery result rejected"),
        transaction);
  }

  final void completeBackgroundDiscovery(
      int expectedGeneration,
      PopupDiscovery.Bindings bindings,
      Throwable error,
      HookTransaction transaction) {
    Consumer<Boolean> completion = null;
    boolean installedSuccess = false;
    boolean terminal = false;
    try {
      synchronized (this) {
        if (!scanning) return;
        scanning = false;
        completion = takeCompletionLocked();
        if (retired || hotReloadGate.isRetired() || installed) return;
        terminal = true;
        if (protectedMode) return;
        try {
          if (expectedGeneration != discoveryGeneration)
            throw new IllegalStateException("Stale discovery");
          if (error != null) throw error;
          applyBindings(bindings, transaction);
          installedSuccess = true;
          terminal = false;
        } catch (Throwable failure) {
          discoveryFailed(failure);
        }
      }
    } finally {
      try {
        if (terminal) {
          transaction.releaseAll();
          finishTerminal();
        } else if (!installedSuccess) {
          transaction.rollback();
        }
      } finally {
        if (completion != null) completion.accept(installedSuccess);
      }
    }
  }

  private void applyBindings(PopupDiscovery.Bindings bindings, HookTransaction transaction) {
    PopupDiscovery.Profile search = bindings.search();
    PopupDiscovery.CampaignProfile campaign = bindings.campaign();
    // 片方の登録に失敗しても、成功した機能は有効にする。
    PopupDiscovery.Profile installedSearch =
        search != null && installSearch(search, transaction) ? search : null;
    boolean campaignInstalled = campaign != null && installCampaign(campaign, transaction);
    if (installedSearch == null && !campaignInstalled)
      throw new IllegalStateException("No popup hook installed");
    transaction.commit();
    profile = installedSearch;
    installed = true;
    deoptimizer = null;
    cancelSafely(crashGuard::finishAttempt);
    report(enabled ? "ready" : "off");
    log("READY api=102 build=" + BuildConfig.BUILD_TOKEN);
  }

  private static ThreadPoolExecutor createExecutor(String name) {
    ThreadPoolExecutor executor =
        new ThreadPoolExecutor(
            1,
            1,
            10L,
            TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(),
            task -> {
              Thread thread = new Thread(task, name);
              thread.setDaemon(true);
              return thread;
            });
    executor.allowCoreThreadTimeOut(true);
    return executor;
  }

  private boolean installSearch(PopupDiscovery.Profile search, HookTransaction transaction) {
    try {
      deoptimizer.prepare(
          search.gate(), search.callers(), search.gate().getDeclaringClass(), search.popup());
      transaction.addHook(
          ModernHook.aroundMethod(
              search.gate(),
              ModernHook.before(
                  chain -> {
                    if (!installed || !enabled || stopped()) return ModernHook.PROCEED;
                    Object popup = chain.getArg(0);
                    if (popup == null || popup.getClass() != search.popup())
                      return ModernHook.PROCEED;
                    try {
                      InputMethodService service = ime.get();
                      EditorInfo editor =
                          service == null ? null : service.getCurrentInputEditorInfo();
                      if (editor != null && "com.android.vending".equals(editor.packageName)) {
                        report("blocked");
                        return search.cancel();
                      }
                    } catch (Throwable error) {
                      failed = true;
                      enabled = false;
                      report("error");
                      log("HOOK_STOP " + error.getClass().getSimpleName());
                    }
                    return ModernHook.PROCEED;
                  })));
      return true;
    } catch (RuntimeException | LinkageError error) {
      log("POPUP_HOOK_UNAVAILABLE search: " + error.getClass().getSimpleName());
      return false;
    }
  }

  private boolean installCampaign(
      PopupDiscovery.CampaignProfile campaign, HookTransaction transaction) {
    try {
      deoptimizer.prepare(
          campaign.filter(), campaign.callers(), campaign.filter().getDeclaringClass());
      transaction.addHook(
          ModernHook.aroundMethod(
              campaign.filter(),
              ModernHook.before(
                  chain -> {
                    if (!installed || !enabled || stopped()) return ModernHook.PROCEED;
                    try {
                      if (campaign.isKeyboardCampaign(chain.getThisObject())) {
                        report("blocked");
                        return false;
                      }
                    } catch (IllegalAccessException error) {
                      log("POPUP_READ_UNAVAILABLE campaign: " + error.getClass().getSimpleName());
                    }
                    return ModernHook.PROCEED;
                  })));
      return true;
    } catch (RuntimeException | LinkageError error) {
      log("POPUP_HOOK_UNAVAILABLE campaign: " + error.getClass().getSimpleName());
      return false;
    }
  }

  private void requestRefresh() {
    if (stopped() || !refreshQueued.compareAndSet(false, true)) return;
    try {
      discoveryExecutor.execute(
          () -> {
            refreshQueued.set(false);
            if (stopped()) return;
            if (!installed && !scanning) bootstrap(context, hostLoader, hostApp, null);
            else refresh(false);
          });
    } catch (RejectedExecutionException ignored) {
      refreshQueued.set(false);
    }
  }

  /** 設定の通知を受け取れない場合だけ、入力時に間隔を空けて Vector への再接続を試す。 */
  private void requestRemoteProbe() {
    nextRemoteProbe = Long.MAX_VALUE;
    try {
      discoveryExecutor.execute(() -> refresh(true));
    } catch (RejectedExecutionException ignored) {
      // 世代交代後の再接続は不要。
    }
  }

  final synchronized ConfigSnapshot readRemoteConfig() {
    if (stopped()) return null;
    try {
      if (remote == null) {
        remote = getRemotePreferences(ConfigSnapshot.GROUP);
        remote.registerOnSharedPreferenceChangeListener(remoteChanges);
      }
      nextRemoteProbe = Long.MAX_VALUE;
      return ConfigSnapshot.remote(remote);
    } catch (RuntimeException | LinkageError unavailable) {
      detachRemote();
      nextRemoteProbe = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
      return null;
    }
  }

  private ConfigSnapshot readConfig(ConfigSnapshot config) {
    if (config != null) {
      if (!usingRemote) log("CONFIG_SOURCE vector");
      usingRemote = true;
      detachObserver();
      return config;
    }
    usingRemote = false;
    ContentResolver resolver = context.getContentResolver();
    if (observer == null) {
      ContentObserver changes =
          new ContentObserver(main) {
            @Override
            public void onChange(boolean self) {
              if (!usingRemote) requestRefresh();
            }
          };
      resolver.registerContentObserver(ConfigProvider.URI, false, changes);
      observer = changes;
      log("CONFIG_SOURCE provider");
    }
    // 初回もフォールバック時も、登録後に取得した値だけを採用する。
    try (ContentProviderClient client =
        resolver.acquireUnstableContentProviderClient(ConfigProvider.URI)) {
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

  private synchronized boolean refresh(boolean remoteProbe) {
    if (stopped() || context == null) return false;
    try {
      ConfigSnapshot vector = readRemoteConfig();
      // 再接続に失敗しても、監視中の Provider に変更がなければキャッシュを維持する。
      if (remoteProbe && vector == null && !usingRemote && !configUnavailable && observer != null)
        return true;
      ConfigSnapshot config = readConfig(vector);
      if (stopped()) return false;
      boolean wasEnabled = enabled;
      enabled = config.enabled();
      epoch = config.epoch();
      configUnavailable = false;
      if (!wasEnabled && enabled && profile != null) main.post(this::closeVisibleSearch);
      if (installed) report(enabled ? "ready" : "off");
      return true;
    } catch (Throwable error) {
      if (stopped()) return false;
      enabled = false;
      configUnavailable = true;
      report("error");
      log("CONFIG_UNAVAILABLE: open Simeji Clean, then show the keyboard again");
      return false;
    }
  }

  private synchronized void closeVisibleSearch() {
    if (stopped() || !enabled || profile == null) return;
    try {
      InputMethodService service = ime.get();
      EditorInfo editor = service == null ? null : service.getCurrentInputEditorInfo();
      if (editor != null && "com.android.vending".equals(editor.packageName))
        profile.closer().invoke(profile.accessor().invoke(null), profile.popup());
    } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
      log("POPUP_CLOSE_FAILED " + error.getClass().getSimpleName());
    }
  }

  private void report(String state) {
    if (!retired && !hotReloadGate.isRetired()) statusReporter.report(state);
  }

  private boolean sendStatus(String state) {
    if (retired || context == null) return false;
    log("STATE " + state);
    if (usingRemote && !companionAvailable()) return false;
    Bundle data = new Bundle();
    data.putString("state", state);
    data.putString("build", BuildConfig.BUILD_TOKEN);
    data.putInt("versionCode", BuildConfig.VERSION_CODE);
    try (ContentProviderClient client =
        context.getContentResolver().acquireUnstableContentProviderClient(ConfigProvider.URI)) {
      if (client == null || retired) return false;
      client.call("status", null, data);
      return true;
    } catch (RemoteException | RuntimeException ignored) {
      return false;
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
