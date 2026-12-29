package net.ryuya_dev.simejiclean

import android.content.Context
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.Process
import dev.ryuya.xposedkit.CancelHandle
import dev.ryuya.xposedkit.HotReloadGate
import dev.ryuya.xposedkit.PendingOldHooks
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam

/** 世代ごとのゲートを通してフック全体を実行する。 */
@Throws(Throwable::class)
fun invokeWithHotReloadGate(
    gate: HotReloadGate,
    chain: XposedInterface.Chain,
    action: XposedInterface.Hooker,
): Any? = gate.invoke(chain) { action.intercept(chain) }

private class SkipHotReloadException : RuntimeException()

/** 入力セッションを作り直さず、表示中のキーボードを新しい世代へ引き継ぐ。 */
class LiveHookEntry : HookEntry() {
    private val pendingOldHooks = PendingOldHooks { error ->
        HookEntry.log("OLD_HOOK_UNHOOK_FAILED ${error.javaClass.simpleName}")
    }

    override fun onHotReloading(param: HotReloadingParam): Boolean = try {
        hotReloadGate.tryRetire {
            if (!prepareAndRetireLiveUpdate(param)) throw SkipHotReloadException()
        }
    } catch (_: SkipHotReloadException) {
        false
    } catch (error: Throwable) {
        HookEntry.log("HOT_RELOAD_SAVE_FAILED ${error.javaClass.simpleName}")
        false
    }

    override fun onHotReloaded(param: HotReloadedParam) {
        pendingOldHooks.track(param.oldHookHandles)
        var handedOff = false
        try {
            onModuleLoaded(param)
            hotReloadGate.addRetireAction(CancelHandle { pendingOldHooks.unhookAll() })
            val state = param.savedInstanceState as? Array<*> ?: return
            val context = state.getOrNull(0) as? Context ?: return
            val loader = state.getOrNull(1) as? ClassLoader ?: return
            if (ConfigProvider.HOST != context.packageName) return
            val keyboard = state.getOrNull(2) as? InputMethodService
            handedOff = Handler(Looper.getMainLooper()).post {
                try {
                    restoreInputMethod(keyboard, state.getOrNull(3) as? Boolean)
                    bootstrap(context, loader, context.applicationInfo) { installedSuccess ->
                        pendingOldHooks.unhookAll()
                        if (installedSuccess) {
                            HookEntry.log(
                                "ONEUI_MODS_HOT_RELOAD package=${BuildConfig.APPLICATION_ID} " +
                                    "version=${BuildConfig.VERSION_CODE} pid=${Process.myPid()}",
                            )
                        }
                    }
                } catch (error: Throwable) {
                    pendingOldHooks.unhookAll()
                    HookEntry.log("HOT_RELOAD_BOOTSTRAP_FAILED ${error.javaClass.simpleName}")
                }
            }
        } finally {
            // 状態の検証やメインスレッドへの受け渡しに失敗しても、旧世代を残さない。
            if (!handedOff) pendingOldHooks.unhookAll()
        }
    }
}
