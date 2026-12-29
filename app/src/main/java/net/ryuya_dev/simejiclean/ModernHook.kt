package net.ryuya_dev.simejiclean

import android.util.Log
import dev.ryuya.xposedkit.AutoDeoptSession
import dev.ryuya.xposedkit.HotReloadGate
import dev.ryuya.xposedkit.InlineDeoptimizer
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.HookHandle
import io.github.libxposed.api.XposedInterface.Hooker
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Executable
import java.lang.reflect.Method

/** 呼び出しチェーン全体を登録した世代のゲートで保護する。 */
internal object ModernHook {
    private data class Attachment(val module: XposedModule, val gate: HotReloadGate)

    @Volatile private var attachment: Attachment? = null
    val PROCEED = Any()

    fun attach(module: XposedModule, gate: HotReloadGate) {
        check(module.apiVersion >= XposedInterface.API_102) { "Xposed API 102 is required" }
        gate.track()
        attachment = Attachment(module, gate)
    }

    fun before(check: Hooker) = Hooker { chain ->
        val result = check.intercept(chain)
        if (result === PROCEED) chain.proceed() else result
    }

    fun afterMethod(owner: Class<*>, name: String, parameter: Class<*>, after: (Any?) -> Unit): HookHandle {
        val method = owner.getDeclaredMethod(name, parameter).apply { isAccessible = true }
        return aroundMethod(method) { chain ->
            val argument = chain.getArg(0)
            chain.proceed().also { after(argument) }
        }
    }

    fun aroundMethod(executable: Executable, id: String = "simeji-clean", around: Hooker): HookHandle {
        // 再接続後も登録済みのフックは元の世代のゲートを参照する。
        val current = checkNotNull(attachment)
        return current.module.hook(executable)
            .setId(id)
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept { chain -> invokeWithHotReloadGate(current.gate, chain, around) }
    }

    /** 登録時だけ使う。任意のメソッドが後で必須になっても成否を区別する。 */
    class Deoptimizer(private val session: AutoDeoptSession) {
        private val results = mutableMapOf<Executable, Boolean>()
        private val preparedOwners = mutableSetOf<Class<*>>()

        private fun deoptimize(member: Executable) =
            results.getOrPut(member) { session.deoptimizeSync(listOf(member)) == 1 }

        fun prepare(method: Method, callers: List<Executable>, vararg owners: Class<*>) {
            check(deoptimize(method)) { "Method deoptimization unavailable" }
            for (caller in callers) check(deoptimize(caller)) { "Caller deoptimization unavailable" }
            session.record(method)
            for (owner in owners) {
                if (preparedOwners.add(owner)) InlineDeoptimizer.classExecutables(owner).forEach(::deoptimize)
            }
        }
    }

    fun log(message: String) {
        attachment?.module?.log(Log.INFO, "SimejiClean", message)
    }
}
