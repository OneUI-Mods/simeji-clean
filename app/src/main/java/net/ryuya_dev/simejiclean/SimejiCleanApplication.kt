package net.ryuya_dev.simejiclean

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.edit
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
    private val statusRefresh = StatusRefresh()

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
            if (localStatus() == null) requestStatusRefresh()
        } catch (error: RuntimeException) {
            Log.w("SimejiClean", "Could not connect to Vector preferences", error)
        }
    }

    private fun localConfig() = ConfigStorage.config(this)
    internal fun localStatus() = ConfigStorage.currentStatus(
        ConfigStorage.status(this), System.currentTimeMillis() - SystemClock.elapsedRealtime(),
    )
    internal fun currentConfig() = pendingLocal ?: ConfigSnapshot.local(localConfig())
    internal fun isSyncPending(config: ConfigSnapshot) = config == pendingLocal

    internal fun requestStatusRefresh() {
        try {
            statusRefresh.request(SystemClock.elapsedRealtime(), remote, ::notifyStatusRequest)
        } catch (error: RuntimeException) {
            Log.w("SimejiClean", "Could not request status from Vector", error)
        }
    }

    private fun notifyStatusRequest() {
        // 通常インストールでも Simeji から当アプリを参照できるようにする。
        try {
            grantUriPermission(ConfigProvider.HOST, ConfigProvider.STATUS_URI, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (error: RuntimeException) {
            Log.w("SimejiClean", "Could not grant status URI to Simeji", error)
        }
        notifyConfigChanged()
        // 可視性がなく監視を登録できなかった場合だけ、起動済みのプロセスが受信する。
        try {
            sendBroadcast(Intent(ConfigProvider.REQUEST_STATUS).setPackage(ConfigProvider.HOST)
                .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY))
        } catch (error: RuntimeException) {
            Log.w("SimejiClean", "Could not notify waiting hook", error)
        }
    }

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

/** 画面表示と接続通知はメインスレッドで受け、同じ要求を各経路へ一度だけ送る。 */
internal class StatusRefresh {
    private var nextRequestAt = 0L
    private var pendingRemote = false

    fun request(now: Long, remote: SharedPreferences?, notifyProvider: () -> Unit) {
        if (now >= nextRequestAt) {
            nextRequestAt = now + COOLDOWN_MS
            pendingRemote = true
            notifyProvider()
        }
        // 画面が先に開いた場合、待機時間内でも初回接続時に未送信分を届ける。
        if (pendingRemote && remote != null) {
            pendingRemote = false
            nextRequestAt = now + COOLDOWN_MS
            remote.edit { putLong(ConfigSnapshot.PING_KEY, now) }
        }
    }

    private companion object {
        const val COOLDOWN_MS = 2_000L
    }
}
