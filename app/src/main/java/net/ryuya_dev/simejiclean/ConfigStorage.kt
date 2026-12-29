package net.ryuya_dev.simejiclean

import android.content.Context
import android.content.SharedPreferences
import android.os.UserManager
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/** ロック解除後、デバイス保護ストレージが未初期化のファイルだけを移行する。 */
internal object ConfigStorage {
    const val PREFS_CONFIG = "config"
    const val PREFS_STATUS = "status"
    private val migrations = Migrations()

    fun config(context: Context) = open(context, PREFS_CONFIG)
    fun status(context: Context) = open(context, PREFS_STATUS)

    /** 状態とビルド情報を一度に読み、別の起動や旧ビルドの報告を除外する。 */
    fun currentStatus(preferences: SharedPreferences, boot: Long): String? {
        val report = preferences.all
        val reportedBoot = report["boot"] as? Long ?: return null
        if (abs(reportedBoot - boot) >= 10_000 || report["versionCode"] != BuildConfig.VERSION_CODE ||
            report["build"] != BuildConfig.BUILD_TOKEN) return null
        return report["state"] as? String
    }

    private fun open(context: Context, name: String): SharedPreferences {
        val device = context.createDeviceProtectedStorageContext()
        return migrations.open(
            name,
            { device.getSharedPreferences(name, Context.MODE_PRIVATE) },
            { isUserUnlocked(context) },
            { device.moveSharedPreferencesFrom(context, name) },
        )
    }

    // 移行待ちの空ファイルから既定値を公開しない。
    fun canPublish(preferences: SharedPreferences) =
        PREFS_CONFIG in migrations.migrated || preferences.all.isNotEmpty()

    class Migrations {
        private val locks = ConcurrentHashMap<String, Any>()
        val migrated = ConcurrentHashMap.newKeySet<String>()

        fun open(
            name: String,
            read: () -> SharedPreferences,
            unlocked: () -> Boolean,
            move: () -> Boolean,
        ): SharedPreferences {
            if (name in migrated) return read()
            return synchronized(locks.computeIfAbsent(name) { Any() }) {
                // 移行前のインスタンスを待機側へ返さないよう取得も排他区間内で行う。
                var current = read()
                if (name in migrated || !unlocked()) return current
                try {
                    if (current.all.isNotEmpty()) {
                        migrated.add(name)
                    } else if (move()) {
                        current = read()
                        migrated.add(name)
                    }
                } catch (_: RuntimeException) {
                    // 一時的な失敗なら次回アクセス時に再試行する。
                }
                current
            }
        }
    }

    fun isUserUnlocked(context: Context) = try {
        context.getSystemService(UserManager::class.java)?.isUserUnlocked == true
    } catch (_: RuntimeException) {
        false
    }
}
