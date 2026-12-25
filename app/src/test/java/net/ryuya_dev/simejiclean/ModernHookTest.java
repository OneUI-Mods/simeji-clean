package net.ryuya_dev.simejiclean;

import static org.junit.Assert.*;

import dev.ryuya.xposedkit.AutoDeoptSession;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Executable;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;

public class ModernHookTest {
  private final List<String> calls = new ArrayList<>();
  private final Object receiver = new Object();
  private final XposedInterface.Chain chain =
      (XposedInterface.Chain)
          Proxy.newProxyInstance(
              getClass().getClassLoader(),
              new Class<?>[] {XposedInterface.Chain.class},
              (proxy, method, arguments) -> {
                calls.add(method.getName());
                return switch (method.getName()) {
                  case "getThisObject" -> receiver;
                  case "getArg" -> {
                    assertEquals(0, arguments[0]);
                    yield "popup";
                  }
                  case "proceed" -> {
                    assertEquals(0, method.getParameterCount());
                    yield "original";
                  }
                  default -> throw new AssertionError(method);
                };
              });

  @Test
  public void disabledAndUnmatchedPathsProceedWithoutArgumentArray() throws Throwable {
    assertEquals("original", ModernHook.before(current -> ModernHook.PROCEED).intercept(chain));
    assertEquals(List.of("proceed"), calls);
    calls.clear();
    var before =
        ModernHook.before(
            current -> "different".equals(current.getArg(0)) ? 3 : ModernHook.PROCEED);
    assertEquals("original", before.intercept(chain));
    assertEquals(List.of("getArg", "proceed"), calls);
  }

  @Test
  public void zeroArgumentFilterAndSearchCanReturnEarly() throws Throwable {
    var filter =
        ModernHook.before(
            current -> current.getThisObject() == receiver ? false : ModernHook.PROCEED);
    assertEquals(false, filter.intercept(chain));
    assertEquals(List.of("getThisObject"), calls);
    calls.clear();
    var search =
        ModernHook.before(current -> "popup".equals(current.getArg(0)) ? 3 : ModernHook.PROCEED);
    assertEquals(3, search.intercept(chain));
    assertEquals(List.of("getArg"), calls);
  }

  private static final class Targets {
    void gate() {}

    void caller() {}

    void failed() {}
  }

  @Test
  public void requiredAndClassMembersShareResultsIncludingFailures() throws Exception {
    Map<Executable, Integer> attempts = new HashMap<>();
    var module =
        (XposedInterface)
            Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] {XposedInterface.class},
                (proxy, method, arguments) -> {
                  assertEquals("deoptimize", method.getName());
                  Executable member = (Executable) arguments[0];
                  attempts.merge(member, 1, Integer::sum);
                  return !member.getName().equals("failed");
                });
    var deoptimizer =
        new ModernHook.Deoptimizer(new AutoDeoptSession(module, getClass().getClassLoader()));
    var gate = Targets.class.getDeclaredMethod("gate");
    var caller = Targets.class.getDeclaredMethod("caller");
    var failed = Targets.class.getDeclaredMethod("failed");
    deoptimizer.prepare(gate, List.of(caller, caller), Targets.class);
    deoptimizer.prepare(caller, List.of(gate), Targets.class);
    assertThrows(IllegalStateException.class, () -> deoptimizer.prepare(gate, List.of(failed)));
    assertTrue(attempts.keySet().containsAll(List.of(gate, caller, failed)));
    for (int count : attempts.values()) assertEquals(1, count);
  }
}
