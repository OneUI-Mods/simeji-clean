package net.ryuya_dev.simejiclean

import android.content.Context
import dev.ryuya.xposedkit.AppCrashGuard
import java.io.File

/** 初回ロック解除前も試行を記録できるよう、ホストのデバイス保護ストレージを使う。 */
internal class SimejiCrashGuard {
    companion object {
        const val FILE_NAME = "simejiclean_crash_guard.properties"
    }

    private val guard = AppCrashGuard(FILE_NAME, "SimejiClean")
    private var pendingAttempt: (() -> Unit)? = null

    fun beginAttempt(context: Context, moduleVersion: Int, resetEpoch: Long): Boolean {
        val storage = context.createDeviceProtectedStorageContext()
        pendingAttempt = null
        if (!guard.beginAttempt(storage, moduleVersion, resetEpoch)) return false
        // 探索中に設定が変更されても、開始時の世代で試行を閉じる。
        pendingAttempt = { guard.markHealthy(storage, moduleVersion, resetEpoch) }
        return true
    }

    fun beginAttempt(file: File, version: Int, host: String, epoch: Long, now: Long): Boolean {
        pendingAttempt = null
        if (!guard.beginAttempt(file, version, host, epoch, now)) return false
        pendingAttempt = { guard.markHealthy(file, version, host, epoch) }
        return true
    }

    /** 登録の確定またはロールバックの完了後にだけ呼ぶ。拒否された試行は解除しない。 */
    fun finishAttempt() {
        pendingAttempt?.invoke()
        pendingAttempt = null
    }

    fun isBlocked(file: File, version: Int, host: String, epoch: Long, now: Long) =
        guard.isBlocked(file, version, host, epoch, now)
}
