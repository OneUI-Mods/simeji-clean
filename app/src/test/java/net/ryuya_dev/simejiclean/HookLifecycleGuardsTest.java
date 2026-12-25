package net.ryuya_dev.simejiclean;

import static org.junit.Assert.*;

import android.content.SharedPreferences;
import dev.ryuya.xposedkit.HookTransaction;
import dev.ryuya.xposedkit.HotReloadGate;
import dev.ryuya.xposedkit.PendingOldHooks;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedInterface.HookHandle;
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam;
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam;
import java.io.File;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public final class HookLifecycleGuardsTest {
  private static final String HOST = ConfigProvider.HOST;

  @Test
  public void onlyFirstNonIsolatedSimejiAppProcessesAreEligible() {
    assertTrue(HookEntry.isEligibleTargetProcess(HOST, HOST, true, false));
    assertTrue(HookEntry.isEligibleTargetProcess(HOST, HOST + ":ime", true, false));
    assertFalse(HookEntry.isEligibleTargetProcess(HOST, HOST, true, true));
    assertFalse(HookEntry.isEligibleTargetProcess(HOST, HOST + ":ime", true, true));
    assertFalse(HookEntry.isEligibleTargetProcess(HOST, "system", true, false));
    assertFalse(HookEntry.isEligibleTargetProcess(HOST, "system_server", true, false));
    assertFalse(HookEntry.isEligibleTargetProcess("other.app", HOST, true, false));
    assertFalse(HookEntry.isEligibleTargetProcess(HOST, HOST, false, false));
  }

  @Test
  public void invalidSavedStateReleasesEveryOldHookEvenIfOneThrows() {
    for (Object state :
        List.of("invalid", new Object[0], new Object[] {null, getClass().getClassLoader()})) {
      LiveHookEntry entry = new LiveHookEntry();
      entry.attachFramework(proxy(XposedInterface.class, (p, method, args) -> null), () -> {});
      List<Integer> calls = new ArrayList<>();
      List<HookHandle> handles =
          List.of(
              handle(() -> calls.add(1)),
              handle(
                  () -> {
                    calls.add(2);
                    throw new IllegalStateException();
                  }),
              handle(() -> calls.add(3)));
      entry.onHotReloaded(
          proxy(
              HotReloadedParam.class,
              (p, method, args) ->
                  switch (method.getName()) {
                    case "getProcessName" -> HOST;
                    case "getOldHookHandles" -> handles;
                    case "getSavedInstanceState" -> state;
                    default -> throw new AssertionError(method);
                  }));
      assertEquals(List.of(1, 2, 3), calls);
      assertTrue(entry.hotReloadGate.tryRetire(() -> {}));
      assertEquals(List.of(1, 2, 3), calls);
    }
  }

  @Test
  public void synchronousExitsCompleteOnceOutsideMonitorAndReleaseAttach() throws Exception {
    for (String state : List.of("exception", "failed", "protectedMode", "retired", "installed")) {
      HookEntry entry = new HookEntry();
      // 未初期化ならサービス選択で例外となるため、例外時の後始末も確認できる。
      if (!state.equals("exception")) setState(entry, state, true);
      AtomicInteger attachCalls = new AtomicInteger();
      setState(entry, "attachHandle", handle(attachCalls::incrementAndGet));
      List<Boolean> results = new ArrayList<>();
      AtomicInteger oldCalls = new AtomicInteger();
      boolean installed = state.equals("installed");
      assertEquals(
          installed, entry.bootstrap(null, null, null, trackCompletion(entry, results, oldCalls)));
      assertEquals(List.of(installed), results);
      entry.bootstrap(null, null, null, null);
      assertEquals(1, attachCalls.get());
      assertEquals(1, oldCalls.get());
      assertEquals(List.of(installed), results);
    }
  }

  @Test
  public void discoveryFailuresAndDuplicateCompletionsReleaseEachHookOnce() throws Exception {
    for (String state :
        List.of("error", "postRejected", "stale", "retired", "installed", "protectedMode")) {
      HookEntry entry = new HookEntry();
      setState(entry, "scanning", true);
      List<Boolean> results = new ArrayList<>();
      AtomicInteger oldCalls = new AtomicInteger();
      assertTrue(entry.bootstrap(null, null, null, trackCompletion(entry, results, oldCalls)));
      assertTrue(results.isEmpty());
      assertEquals(0, oldCalls.get());
      HookTransaction transaction = new HookTransaction();
      AtomicInteger partialCalls = new AtomicInteger();
      transaction.addHook(handle(partialCalls::incrementAndGet));
      switch (state) {
        case "postRejected" -> entry.abandonBackgroundDiscovery(transaction);
        case "error" -> entry.completeBackgroundDiscovery(0, null, new Exception(), transaction);
        case "stale" -> entry.completeBackgroundDiscovery(1, null, null, transaction);
        default -> {
          setState(entry, state, true);
          entry.completeBackgroundDiscovery(0, null, null, transaction);
        }
      }
      assertEquals(List.of(false), results);
      assertEquals(1, oldCalls.get());
      entry.abandonBackgroundDiscovery(transaction);
      assertEquals(1, partialCalls.get());
      assertEquals(1, oldCalls.get());
      assertEquals(List.of(false), results);
    }
  }

  @Rule public final TemporaryFolder folder = new TemporaryFolder();

  @Test
  public void threeHandledFailuresAndNextRestartStayUnsupported() throws Exception {
    File file = folder.newFile(SimejiCrashGuard.FILE_NAME);
    for (int startup = 1; startup <= 4; startup++) {
      HookEntry entry = new HookEntry();
      var crashGuard = (SimejiCrashGuard) getState(entry, "crashGuard");
      long time = startup * 1000L;
      assertTrue(crashGuard.beginAttempt(file, 24, HOST, 7L, time));
      setState(entry, "scanning", true);
      List<String> events = new ArrayList<>();
      var inputHooks = (HookTransaction) getState(entry, "inputHooks");
      inputHooks.addHook(handle(() -> events.add("ime")));
      inputHooks.commit();
      var transaction = new HookTransaction();
      transaction.addHook(handle(() -> events.add("popup")));
      setState(
          entry,
          "remote",
          proxy(
              SharedPreferences.class,
              (proxy, method, arguments) -> {
                assertEquals("unregisterOnSharedPreferenceChangeListener", method.getName());
                events.add("listener");
                return null;
              }));
      // 候補なし・解析例外・登録済みフックなし・結果の配送失敗の順に再起動を模擬する。
      switch (startup) {
        case 1 ->
            entry.completeBackgroundDiscovery(
                0, null, new IllegalStateException("No supported popups"), transaction);
        case 2 ->
            entry.completeBackgroundDiscovery(
                0, null, new IllegalArgumentException("Invalid DEX"), transaction);
        case 3 ->
            entry.completeBackgroundDiscovery(
                0, new PopupDiscovery.Bindings(null, null), null, transaction);
        default -> entry.abandonBackgroundDiscovery(transaction);
      }
      entry.abandonBackgroundDiscovery(transaction);
      assertEquals(List.of("popup", "ime", "listener"), events);
      assertTrue(((ExecutorService) getState(entry, "discoveryExecutor")).isShutdown());
      assertEquals(false, getState(entry, "protectedMode"));
      var reporter = (StatusReporter) getState(entry, "statusReporter");
      assertEquals("unsupported", reporter.latest());
      assertFalse(new SimejiCrashGuard().isBlocked(file, 24, HOST, 7L, time + 1));
      assertNull(entry.readRemoteConfig());
    }
  }

  @Test
  public void failingCompletionDoesNotLoseAnotherWaitingForTheSameDiscovery() throws Exception {
    HookEntry entry = new HookEntry();
    setState(entry, "scanning", true);
    List<Boolean> results = new ArrayList<>();
    AtomicInteger oldCalls = new AtomicInteger();
    entry.bootstrap(
        null,
        null,
        null,
        success -> {
          assertFalse(Thread.holdsLock(entry));
          throw new IllegalStateException();
        });
    entry.bootstrap(null, null, null, trackCompletion(entry, results, oldCalls));
    HookTransaction transaction = new HookTransaction();
    assertThrows(IllegalStateException.class, () -> entry.abandonBackgroundDiscovery(transaction));
    entry.abandonBackgroundDiscovery(transaction);
    assertEquals(List.of(false), results);
    assertEquals(1, oldCalls.get());
  }

  @Test
  public void partialRegistrationRollsBackInReverseOrder() {
    HookTransaction transaction = new HookTransaction();
    List<Integer> calls = new ArrayList<>();
    assertThrows(
        IllegalStateException.class,
        () -> {
          try {
            transaction.addHook(handle(() -> calls.add(1)));
            transaction.addHook(handle(() -> calls.add(2)));
            transaction.addHook(handle(() -> calls.add(3)));
            throw new IllegalStateException();
          } finally {
            transaction.rollback();
          }
        });
    transaction.rollback();
    assertEquals(List.of(3, 2, 1), calls);
  }

  @Test
  public void refusedOrThrowingSaveKeepsGenerationActiveUntilSuccessfulSave() throws Exception {
    LiveHookEntry entry = new LiveHookEntry();
    AtomicInteger retired = new AtomicInteger();
    entry.hotReloadGate.addRetireAction(retired::incrementAndGet);
    assertFalse(entry.onHotReloading(saveParam(state -> fail())));
    assertFalse(entry.hotReloadGate.isRetired());
    assertEquals(0, retired.get());

    markInstalled(entry);
    List<Boolean> results = new ArrayList<>();
    AtomicInteger oldCalls = new AtomicInteger();
    setState(entry, "pendingCompletion", trackCompletion(entry, results, oldCalls));
    assertFalse(
        entry.onHotReloading(
            saveParam(
                state -> {
                  throw new IllegalStateException();
                })));
    assertFalse(entry.hotReloadGate.isRetired());
    assertEquals(0, retired.get());
    assertTrue(results.isEmpty());

    AtomicReference<Object[]> saved = new AtomicReference<>();
    assertTrue(entry.onHotReloading(saveParam(saved::set)));
    assertSame(getClass().getClassLoader(), saved.get()[1]);
    assertTrue(entry.hotReloadGate.isRetired());
    assertEquals(1, retired.get());
    assertEquals(List.of(false), results);
    assertEquals(1, oldCalls.get());
  }

  @Test
  public void activeCallRefusesRetirementAndRetiredCallBypassesHook() throws Throwable {
    HotReloadGate gate = new HotReloadGate();
    gate.track();
    var chain =
        proxy(
            XposedInterface.Chain.class,
            (p, method, args) -> {
              assertEquals("proceed", method.getName());
              assertEquals(0, method.getParameterCount());
              return "original";
            });
    XposedInterface.Hooker hook =
        current -> {
          assertFalse(gate.tryRetire(() -> fail()));
          return "hook";
        };
    assertEquals("hook", LiveHookEntryKt.invokeWithHotReloadGate(gate, chain, hook));
    assertTrue(gate.tryRetire(() -> {}));
    assertEquals("original", LiveHookEntryKt.invokeWithHotReloadGate(gate, chain, hook));
  }

  @Test
  public void retiringDuringRemoteReadUnregistersOnceAndPreventsReregistration() throws Exception {
    LiveHookEntry entry = new LiveHookEntry();
    markInstalled(entry);
    CountDownLatch reading = new CountDownLatch(1);
    CountDownLatch releaseRead = new CountDownLatch(1);
    CountDownLatch retiring = new CountDownLatch(1);
    List<String> events = new ArrayList<>();
    AtomicReference<Object> listener = new AtomicReference<>();
    SharedPreferences preferences =
        proxy(
            SharedPreferences.class,
            (p, method, args) -> {
              assertTrue(Thread.holdsLock(entry));
              switch (method.getName()) {
                case "registerOnSharedPreferenceChangeListener":
                  listener.set(args[0]);
                  events.add("register");
                  return null;
                case "getString":
                  reading.countDown();
                  assertTrue(releaseRead.await(5, TimeUnit.SECONDS));
                  events.add("read");
                  return "1:42";
                case "unregisterOnSharedPreferenceChangeListener":
                  assertSame(listener.get(), args[0]);
                  events.add("unregister");
                  return null;
                default:
                  throw new AssertionError(method);
              }
            });
    entry.attachFramework(
        proxy(
            XposedInterface.class,
            (p, method, args) -> {
              assertEquals("getRemotePreferences", method.getName());
              return preferences;
            }),
        () -> {});
    var workers = Executors.newFixedThreadPool(2);
    try {
      var read = workers.submit(entry::readRemoteConfig);
      assertTrue(reading.await(5, TimeUnit.SECONDS));
      var retire =
          workers.submit(
              () -> {
                retiring.countDown();
                return entry.onHotReloading(saveParam(state -> events.add("save")));
              });
      assertTrue(retiring.await(5, TimeUnit.SECONDS));
      assertFalse(retire.isDone());
      releaseRead.countDown();
      assertEquals(new ConfigSnapshot(true, 42), read.get(5, TimeUnit.SECONDS));
      assertTrue(retire.get(5, TimeUnit.SECONDS));
      assertNull(entry.readRemoteConfig());
      assertEquals(List.of("register", "read", "save", "unregister"), events);
    } finally {
      releaseRead.countDown();
      workers.shutdownNow();
    }
  }

  private static Consumer<Boolean> trackCompletion(
      HookEntry entry, List<Boolean> results, AtomicInteger calls) {
    PendingOldHooks pending = new PendingOldHooks();
    pending.track(List.of(handle(calls::incrementAndGet)));
    return success -> {
      assertFalse(Thread.holdsLock(entry));
      results.add(success);
      pending.unhookAll();
      pending.unhookAll();
    };
  }

  private static HookHandle handle(Runnable unhook) {
    return proxy(
        HookHandle.class,
        (p, method, args) -> {
          assertEquals("unhook", method.getName());
          unhook.run();
          return null;
        });
  }

  private static HotReloadingParam saveParam(Consumer<Object[]> save) {
    return proxy(
        HotReloadingParam.class,
        (p, method, args) -> {
          assertEquals("setSavedInstanceState", method.getName());
          save.accept((Object[]) args[0]);
          return null;
        });
  }

  private static <T> T proxy(Class<T> type, InvocationHandler handler) {
    return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler));
  }

  // Android の初期化を経ずに、検証したい終端の直前の状態を再現する。
  private static void markInstalled(HookEntry entry) throws ReflectiveOperationException {
    setState(entry, "hostLoader", HookLifecycleGuardsTest.class.getClassLoader());
    setState(entry, "installed", true);
  }

  private static Object getState(HookEntry entry, String name) throws ReflectiveOperationException {
    var field = HookEntry.class.getDeclaredField(name);
    field.setAccessible(true);
    return field.get(entry);
  }

  private static void setState(HookEntry entry, String name, Object value)
      throws ReflectiveOperationException {
    var field = HookEntry.class.getDeclaredField(name);
    field.setAccessible(true);
    field.set(entry, value);
  }
}
