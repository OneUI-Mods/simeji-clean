package net.ryuya_dev.simejiclean

import android.content.SharedPreferences

internal data class ConfigSnapshot(val enabled: Boolean, val privateNoLearn: Boolean, val epoch: Long) {
    constructor(enabled: Boolean, epoch: Long) : this(enabled, true, epoch)

    val active get() = enabled || privateNoLearn

    fun publish(preferences: SharedPreferences): Boolean {
        val encoded = (if (enabled) "1:" else "0:") + (if (privateNoLearn) "1:" else "0:") + epoch
        return preferences.edit().putString(KEY, encoded).commit()
    }

    fun store(preferences: SharedPreferences, synced: Boolean): Boolean = synchronized(Companion) {
        val previous = preferences.all.toMap()
        var saved = false
        try {
            saved = preferences.edit()
                .putBoolean(ENABLED, enabled)
                .putBoolean(PRIVATE, privateNoLearn)
                .putLong(EPOCH, epoch)
                .putBoolean(SYNCED, synced)
                .commit()
            saved
        } finally {
            // 同期保存が失敗してもメモリ上の値は変わる。未設定のキーも元に戻す。
            if (!saved) {
                val restore = preferences.edit()
                for (key in listOf(ENABLED, PRIVATE, EPOCH, SYNCED)) {
                    when (val old = previous[key]) {
                        is Boolean -> restore.putBoolean(key, old)
                        is Long -> restore.putLong(key, old)
                        is Int -> restore.putInt(key, old)
                        is Float -> restore.putFloat(key, old)
                        is String -> restore.putString(key, old)
                        is Set<*> -> restore.putStringSet(key, old.filterIsInstance<String>().toSet())
                        else -> restore.remove(key)
                    }
                }
                restore.apply()
            }
        }
    }

    companion object {
        const val SYNCED = "vector_synced"
        const val GROUP = "simeji_clean"
        const val KEY = "configuration"
        const val PING_KEY = "status_ping"
        private const val ENABLED = "enabled"
        private const val PRIVATE = "private_no_learn"
        private const val EPOCH = "epoch"

        // 復元中に未確定の設定を読み出さないよう保存と同じロックを使う。
        @Synchronized
        fun local(preferences: SharedPreferences) = ConfigSnapshot(
            preferences.getBoolean(ENABLED, true),
            preferences.getBoolean(PRIVATE, true),
            preferences.getLong(EPOCH, 0L),
        )

        fun remote(preferences: SharedPreferences) = decode(preferences.getString(KEY, null))

        fun decode(value: String?): ConfigSnapshot? {
            val parts = value?.split(':', limit = 4) ?: return null
            if (parts.size !in 2..3 || parts.dropLast(1).any { it != "0" && it != "1" }) return null
            val epoch = parts.last().takeIf { it.all { c -> c in '0'..'9' } }?.toLongOrNull() ?: return null
            return ConfigSnapshot(parts[0] == "1", parts.size == 2 || parts[1] == "1", epoch)
        }
    }
}
