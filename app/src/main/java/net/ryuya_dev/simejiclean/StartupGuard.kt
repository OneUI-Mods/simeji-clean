package net.ryuya_dev.simejiclean

import android.app.ApplicationExitInfo
import kotlin.math.abs

/** 起動時の連続クラッシュと保護モードを判定する。 */
internal object StartupGuard {
    private const val MAX_FOREGROUND_IMPORTANCE = 230

    data class State(val crashes: Int, val blocked: Boolean)

    fun recent(oldBoot: Long, newBoot: Long, oldStart: Long, now: Long) =
        oldBoot > 0 && newBoot > 0 && abs(oldBoot - newBoot) < 10_000 &&
            oldStart >= 0 && now >= oldStart && now - oldStart < 120_000

    fun sameGeneration(
        savedModuleVersion: Int, currentModuleVersion: Int,
        savedHostVersion: Long, currentHostVersion: Long,
        savedFingerprint: String?, currentFingerprint: String?,
        savedEpoch: Long, currentEpoch: Long,
    ) = savedModuleVersion == currentModuleVersion && savedHostVersion == currentHostVersion &&
        savedFingerprint.orEmpty() == currentFingerprint.orEmpty() && savedEpoch == currentEpoch

    /** 過去の ANR は参照せず、フック初期化中または稼働中のプロセスだけを対象にする。 */
    fun shouldCountCrash(
        reason: Int, importance: Int, exitPid: Int, exitTime: Long,
        previousPid: Int, previousStart: Long, now: Long, hooksActive: Boolean,
    ) = hooksActive && previousPid > 0 && exitPid == previousPid &&
        previousStart > 0 && exitTime in previousStart..now &&
        (reason == ApplicationExitInfo.REASON_CRASH || reason == ApplicationExitInfo.REASON_CRASH_NATIVE) &&
        importance <= MAX_FOREGROUND_IMPORTANCE

    fun next(previous: Int, blocked: Boolean, sameEpoch: Boolean, recent: Boolean, crash: Boolean): State {
        if (!sameEpoch) return State(0, false)
        if (blocked) return State(3, true)
        val count = if (recent && crash) previous.coerceIn(0, 2) + 1 else 0
        return State(count, count >= 3)
    }
}
