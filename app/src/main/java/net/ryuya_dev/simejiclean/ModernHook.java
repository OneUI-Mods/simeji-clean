package net.ryuya_dev.simejiclean;

import android.util.Log;
import dev.ryuya.xposedkit.AutoDeoptSession;
import dev.ryuya.xposedkit.HotReloadGate;
import dev.ryuya.xposedkit.InlineDeoptimizer;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedInterface.HookHandle;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** libxposed API 102 の呼び出しチェーンを世代ごとのゲートで保護する。 */
final class ModernHook {
  private record Attachment(XposedModule module, HotReloadGate gate) {}

  private static volatile Attachment attachment;
  static final Object PROCEED = new Object();

  private ModernHook() {}

  static void attach(XposedModule value, HotReloadGate gate) {
    if (value.getApiVersion() < XposedInterface.API_102)
      throw new IllegalStateException("Xposed API 102 is required");
    gate.track();
    attachment = new Attachment(value, gate);
  }

  /** 引数の取得は必要な判定まで遅らせ、元の呼び出しには引数配列を渡さない。 */
  static XposedInterface.Hooker before(XposedInterface.Hooker check) {
    return chain -> {
      Object result = check.intercept(chain);
      return result == PROCEED ? chain.proceed() : result;
    };
  }

  /** 元の処理が成功した場合だけ、最初の引数を受け取って初期化を進める。 */
  static HookHandle afterMethod(
      Class<?> owner, String name, Class<?> parameter, Consumer<Object> after) {
    try {
      Method method = owner.getDeclaredMethod(name, parameter);
      method.setAccessible(true);
      return aroundMethod(
          method,
          chain -> {
            Object argument = chain.getArg(0);
            Object result = chain.proceed();
            after.accept(argument);
            return result;
          });
    } catch (NoSuchMethodException error) {
      throw new IllegalStateException(owner.getName() + "#" + name + " unavailable", error);
    }
  }

  static HookHandle aroundMethod(Executable executable, XposedInterface.Hooker around) {
    // 再接続後も登録済みのフックは元の世代のゲートを参照する。
    Attachment current = attachment;
    if (current == null) throw new IllegalStateException("Modern Xposed module is not attached");
    HotReloadGate gate = current.gate();
    return current
        .module()
        .hook(executable)
        .setId("simeji-clean")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
        .intercept(chain -> LiveHookEntryKt.invokeWithHotReloadGate(gate, chain, around));
  }

  /** 登録時だけ使う。別の機能で任意だったメソッドが必須になった場合も成否を区別する。 */
  static final class Deoptimizer {
    private final AutoDeoptSession session;
    private final Map<Executable, Boolean> results = new HashMap<>();

    Deoptimizer(AutoDeoptSession session) {
      this.session = session;
    }

    private boolean deoptimize(Executable member) {
      return results.computeIfAbsent(
          member, target -> session.deoptimizeSync(List.of(target)) == 1);
    }

    void prepare(Method method, List<Executable> callers, Class<?>... owners) {
      if (!deoptimize(method)) throw new IllegalStateException("Method deoptimization unavailable");
      for (Executable caller : callers)
        if (!deoptimize(caller))
          throw new IllegalStateException("Caller deoptimization unavailable");
      session.record(method);
      for (Executable member : InlineDeoptimizer.classExecutables(owners)) deoptimize(member);
    }
  }

  static void log(String message) {
    Attachment current = attachment;
    if (current != null) current.module().log(Log.INFO, "SimejiClean", message);
  }
}
