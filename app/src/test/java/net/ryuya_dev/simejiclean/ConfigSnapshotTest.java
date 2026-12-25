package net.ryuya_dev.simejiclean;

import static org.junit.Assert.*;

import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;

public final class ConfigSnapshotTest {
  @Test
  public void remoteSnapshotPreservesDisabledAndProtectionEpoch() {
    assertEquals(
        new ConfigSnapshot(false, 1795799999987L), ConfigSnapshot.decode("0:1795799999987"));
    assertEquals(new ConfigSnapshot(true, 0), ConfigSnapshot.decode("1:0"));
  }

  @Test
  public void uninitializedOrInvalidRemoteConfigurationFallsBack() {
    assertNull(ConfigSnapshot.decode(null));
    assertNull(ConfigSnapshot.decode("fake"));
    assertNull(ConfigSnapshot.decode("1:-1"));
    assertNull(ConfigSnapshot.decode("3:0"));
  }

  @Test
  public void failedCommitRestoresPreviousValuesAndCanBeRetried() {
    Map<String, Object> values = new HashMap<>();
    AtomicBoolean writable = new AtomicBoolean();
    var editor =
        (SharedPreferences.Editor)
            Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] {SharedPreferences.Editor.class},
                (proxy, method, arguments) ->
                    switch (method.getName()) {
                      case "putBoolean", "putLong" -> {
                        values.put((String) arguments[0], arguments[1]);
                        yield proxy;
                      }
                      case "remove" -> {
                        values.remove(arguments[0]);
                        yield proxy;
                      }
                      case "commit" -> writable.get();
                      case "apply" -> null;
                      default -> throw new AssertionError(method);
                    });
    var preferences =
        (SharedPreferences)
            Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] {SharedPreferences.class},
                (proxy, method, arguments) ->
                    switch (method.getName()) {
                      case "edit" -> editor;
                      case "getAll" -> Map.copyOf(values);
                      default -> throw new AssertionError(method);
                    });
    var config = new ConfigSnapshot(false, 8L);
    assertFalse(config.store(preferences, false));
    assertTrue(values.isEmpty());
    values.put("enabled", true);
    values.put("epoch", 7L);
    assertFalse(config.store(preferences, true));
    assertEquals(Map.of("enabled", true, "epoch", 7L), values);
    writable.set(true);
    assertTrue(config.store(preferences, true));
    assertEquals(Map.of("enabled", false, "epoch", 8L, ConfigSnapshot.SYNCED, true), values);
  }
}
