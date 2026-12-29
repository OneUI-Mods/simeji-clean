package net.ryuya_dev.simejiclean

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.DynamicColorsOptions
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper

class SimejiCleanApplication : Application() {
    private val main = Handler(Looper.getMainLooper())
    private var pendingLocal: ConfigSnapshot? = null
    private val retryLocal = Runnable { pendingLocal?.let { storeLocal(it, true) } }
    private var remote: SharedPreferences? = null
    private var service: XposedService? = null

    companion object {
        fun isMaterialYouSupported() = DynamicColors.isDynamicColorAvailable()

        fun isMaterialYouEnabled(context: Context) =
            context.getSharedPreferences("app_ui", MODE_PRIVATE).getBoolean("dynamic", true)

        fun setMaterialYouEnabled(context: Context, enabled: Boolean) {
            context.getSharedPreferences("app_ui", MODE_PRIVATE).edit().putBoolean("dynamic", enabled).apply()
        }
    }

    override fun onCreate() {
        super.onCreate()
        DynamicColors.applyToActivitiesIfAvailable(
            this,
            DynamicColorsOptions.Builder().setPrecondition { _, _ -> isMaterialYouEnabled(this) }.build(),
        )
        if (!ConfigStorage.isUserUnlocked(this)) waitForUnlock()
        XposedServiceHelper.registerListener(object : XposedServiceHelper.OnServiceListener {
            override fun onServiceBind(bound: XposedService) {
                main.post { connect(bound) }
            }

            override fun onServiceDied(dead: XposedService) {
                main.post {
                    if (service === dead) {
                        service = null
                        remote = null
                    }
                }
            }
        })
    }

    private fun waitForUnlock() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                unregisterReceiver(this)
                localConfig()
                service?.let(::connect)
                notifyConfigChanged()
            }
        }
        ContextCompat.registerReceiver(
            this, receiver, IntentFilter(Intent.ACTION_USER_UNLOCKED), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        // 判定から登録までの間に解除された場合にも移行を進める。
        if (ConfigStorage.isUserUnlocked(this)) {
            unregisterReceiver(receiver)
            localConfig()
            notifyConfigChanged()
        }
    }

    private fun connect(bound: XposedService) {
        service = bound
        remote = null
        try {
            if (bound.frameworkProperties and XposedService.PROP_CAP_REMOTE == 0L) return
            val preferences = bound.getRemotePreferences(ConfigSnapshot.GROUP)
            val saved = ConfigSnapshot.remote(preferences) ?: run {
                if (pendingLocal == null && !ConfigStorage.canPublish(localConfig())) return
                // 移行後の値を改めて取得して公開する。
                currentConfig().also { if (!it.publish(preferences)) return }
            }
            remote = preferences
            if (mirrorRemote(saved)) Log.i("SimejiClean", "CONFIG_SYNCED vector")
        } catch (error: RuntimeException) {
            Log.w("SimejiClean", "Could not connect to Vector preferences", error)
        }
    }

    private fun localConfig() = ConfigStorage.config(this)
    internal fun localStatus() = ConfigStorage.status(this)
    internal fun currentConfig() = pendingLocal ?: ConfigSnapshot.local(localConfig())
    internal fun isSyncPending(config: ConfigSnapshot) = config == pendingLocal

    internal fun retrySync() {
        if (pendingLocal != null) retryLocal.run()
        if (remote == null) service?.let(::connect)
    }

    internal fun saveConfig(next: ConfigSnapshot): Boolean {
        try {
            remote?.let { return next.publish(it) && mirrorRemote(next) }
            if (pendingLocal != null || localConfig().getBoolean(ConfigSnapshot.SYNCED, false)) return false
            return storeLocal(next, false)
        } catch (error: RuntimeException) {
            Log.w("SimejiClean", "Could not save configuration", error)
            return false
        }
    }

    private fun mirrorRemote(config: ConfigSnapshot): Boolean {
        // Vector が受理した値を優先し、再接続や画面復帰時にも未保存分を再試行する。
        main.removeCallbacks(retryLocal)
        pendingLocal = config
        if (storeLocal(config, true)) return true
        main.postDelayed(retryLocal, 5000)
        return false
    }

    private fun storeLocal(config: ConfigSnapshot, synced: Boolean): Boolean {
        try {
            if (!config.store(localConfig(), synced)) return false
        } catch (error: RuntimeException) {
            Log.w("SimejiClean", "Could not persist local configuration", error)
            return false
        }
        pendingLocal = null
        notifyConfigChanged()
        return true
    }

    private fun notifyConfigChanged() {
        try {
            contentResolver.notifyChange(ConfigProvider.URI, null)
        } catch (error: RuntimeException) {
            Log.w("SimejiClean", "Could not notify configuration change", error)
        }
    }
}
