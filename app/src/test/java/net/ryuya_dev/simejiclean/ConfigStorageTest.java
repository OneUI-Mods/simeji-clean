package net.ryuya_dev.simejiclean;

import static org.junit.Assert.*;

import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import org.junit.Test;

public class ConfigStorageTest {
  private final ConfigStorage.Migrations migrations = new ConfigStorage.Migrations();
  private final SharedPreferences empty = preferences(Map.of());
  private final SharedPreferences populated = preferences(Map.of("enabled", false));
  private final AtomicReference<SharedPreferences> current = new AtomicReference<>(empty);
  private final AtomicInteger attempts = new AtomicInteger();

  private static SharedPreferences preferences(Map<String, ?> values) {
    return (SharedPreferences)
        Proxy.newProxyInstance(
            SharedPreferences.class.getClassLoader(),
            new Class<?>[] {SharedPreferences.class},
            (proxy, method, arguments) -> {
              assertEquals("getAll", method.getName());
              return values;
            });
  }

  private SharedPreferences open(BooleanSupplier move) {
    return migrations.open(ConfigStorage.PREFS_CONFIG, current::get, () -> true, move);
  }

  @Test
  public void retriesFailedAndThrowingMovesButSkipsCompletedMigration() {
    BooleanSupplier move =
        () -> {
          int attempt = attempts.incrementAndGet();
          if (attempt == 1) return false;
          if (attempt == 2) throw new IllegalStateException();
          current.set(populated);
          return true;
        };
    assertSame(empty, open(move));
    assertSame(empty, open(move));
    assertSame(populated, open(move));
    current.set(empty);
    assertSame(empty, open(move));
    assertEquals(3, attempts.get());
  }

  @Test
  public void lockedStorageDefersMigrationAndPriorDeviceWritesArePreserved() {
    BooleanSupplier move =
        () -> {
          throw new AssertionError();
        };
    assertSame(empty, migrations.open(ConfigStorage.PREFS_CONFIG, current::get, () -> false, move));
    current.set(populated);
    assertSame(populated, open(move));
    current.set(empty);
    assertSame(empty, open(move));
  }

  @Test
  public void readersWaitForSameFileOnlyAndReopenAfterMove() throws Exception {
    var entered = new CountDownLatch(1);
    var waiting = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var workers = Executors.newFixedThreadPool(3);
    BooleanSupplier move =
        () -> {
          attempts.incrementAndGet();
          entered.countDown();
          try {
            assertTrue(release.await(5, TimeUnit.SECONDS));
          } catch (InterruptedException interrupted) {
            throw new AssertionError(interrupted);
          }
          current.set(populated);
          return true;
        };
    try {
      var first = workers.submit(() -> open(move));
      assertTrue(entered.await(5, TimeUnit.SECONDS));
      var next =
          workers.submit(
              () -> {
                waiting.countDown();
                return open(move);
              });
      assertTrue(waiting.await(5, TimeUnit.SECONDS));
      var status =
          workers.submit(
              () ->
                  migrations.open(ConfigStorage.PREFS_STATUS, () -> empty, () -> true, () -> true));
      assertSame(empty, status.get(2, TimeUnit.SECONDS));
      assertThrows(TimeoutException.class, () -> next.get(100, TimeUnit.MILLISECONDS));
      release.countDown();
      assertSame(populated, first.get(2, TimeUnit.SECONDS));
      assertSame(populated, next.get(2, TimeUnit.SECONDS));
      assertEquals(1, attempts.get());
    } finally {
      release.countDown();
      workers.shutdownNow();
    }
  }
}
