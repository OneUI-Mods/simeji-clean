package net.ryuya_dev.simejiclean;

import android.util.Log;
import dev.ryuya.xposedkit.HookTransaction;
import dev.ryuya.xposedkit.HotReloadGate;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedInterface.HookHandle;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.util.List;

/** libxposed API 102 の呼び出しチェーンを世代ごとのゲートで保護する。 */
final class ModernHook {
  private record Attachment(XposedModule module, HotReloadGate gate) {}

  private static volatile Attachment attachment;

  private ModernHook() {}

  static void attach(XposedModule value, HotReloadGate gate) {
    if (value.getApiVersion() < XposedInterface.API_102)
      throw new IllegalStateException("Xposed API 102 is required");
    gate.track();
    attachment = new Attachment(value, gate);
  }

  static int apiVersion() {
    return requireAttachment().module().getApiVersion();
  }

  static String frameworkDescription() {
    XposedModule current = requireAttachment().module();
    return current.getFrameworkName() + " " + current.getFrameworkVersion();
  }

  static Class<?> findClass(String name, ClassLoader loader) throws ClassNotFoundException {
    return Class.forName(name, false, loader);
  }

  static HookHandle findAndHookMethod(Class<?> owner, String name, Object... signature) {
    if (signature.length == 0 || !(signature[signature.length - 1] instanceof Callback callback))
      throw new IllegalArgumentException("Last argument must be a callback");
    Class<?>[] parameters = new Class<?>[signature.length - 1];
    for (int i = 0; i < parameters.length; i++) parameters[i] = (Class<?>) signature[i];
    try {
      Method method = owner.getDeclaredMethod(name, parameters);
      method.setAccessible(true);
      return hookMethod(method, callback);
    } catch (NoSuchMethodException e) {
      throw new IllegalStateException(owner.getName() + "#" + name + " signature changed", e);
    }
  }

  static HookHandle hookMethod(Executable executable, Callback callback) {
    return aroundMethod(
        executable,
        chain -> {
          Param param = new Param(chain);
          callback.beforeHookedMethod(param);
          if (!param.returnEarly) {
            try {
              param.result = chain.proceed(param.args);
            } catch (Throwable t) {
              param.throwable = t;
            }
          }
          callback.afterHookedMethod(param);
          if (param.throwable != null) throw param.throwable;
          return param.result;
        });
  }

  static HookHandle aroundMethod(Executable executable, XposedInterface.Hooker around) {
    // 再接続後も登録済みのフックは元の世代のゲートを参照する。
    Attachment current = requireAttachment();
    HotReloadGate gate = current.gate();
    return current.module()
        .hook(executable)
        .setId("simeji-clean")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
        .intercept(chain -> LiveHookEntryKt.invokeWithHotReloadGate(gate, chain, around));
  }

  static List<HookHandle> hookAllConstructors(Class<?> owner, Callback callback) {
    HookTransaction transaction = new HookTransaction();
    try {
      for (Constructor<?> constructor : owner.getDeclaredConstructors()) {
        constructor.setAccessible(true);
        transaction.addHook(hookMethod(constructor, callback));
      }
      return transaction.commit();
    } catch (Throwable t) {
      transaction.rollback();
      throw t;
    }
  }

  static boolean deoptimize(Executable executable) {
    return requireAttachment().module().deoptimize(executable);
  }

  static void log(String message) {
    Attachment current = attachment;
    if (current != null) current.module().log(Log.INFO, "SimejiClean", message);
  }

  abstract static class Callback {
    protected void beforeHookedMethod(Param param) throws Throwable {}

    protected void afterHookedMethod(Param param) throws Throwable {}
  }

  static final class Param {
    final Object thisObject;
    final Object[] args;
    private Object result;
    private Throwable throwable;
    private boolean returnEarly;
    private final java.util.Map<String, Object> extras = new java.util.HashMap<>();

    Param(XposedInterface.Chain chain) {
      thisObject = chain.getThisObject();
      args = chain.getArgs().toArray();
    }

    boolean hasThrowable() {
      return throwable != null;
    }

    Object getResult() {
      return result;
    }

    void setResult(Object value) {
      result = value;
      throwable = null;
      returnEarly = true;
    }

    void setObjectExtra(String key, Object value) {
      extras.put(key, value);
    }

    Object getObjectExtra(String key) {
      return extras.get(key);
    }
  }

  private static Attachment requireAttachment() {
    Attachment current = attachment;
    if (current == null) throw new IllegalStateException("Modern Xposed module is not attached");
    return current;
  }
}
