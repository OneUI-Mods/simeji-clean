package net.ryuya_dev.simejiclean

/** 状態更新はメインスレッドに限り、別スレッドの辞書や送信処理には抑止の有無だけを公開する。 */
internal class PrivateInputSession {
    @Volatile var suppressActive = false
        private set
    var originalLearning: Boolean? = null
        private set

    interface Environment {
        var learning: Boolean
        fun clearHistory()
        fun refreshNative()
    }

    /** 旧世代が既に false にしたフィールドを通常設定として記憶しない。 */
    fun inherit(original: Boolean?) {
        originalLearning = original
        suppressActive = original != null
    }

    fun update(host: Environment, suppress: Boolean, forceNative: Boolean = false) {
        val changed = suppressActive != suppress
        if (changed && !suppress) {
            // 解放中のコールバックでも履歴・学習の書き込みを通さない。
            host.clearHistory()
            originalLearning?.let { host.learning = it }
            originalLearning = null
        }
        suppressActive = suppress
        if (suppress) enforce(host)
        if (changed || forceNative) host.refreshNative()
    }

    fun enforce(host: Environment, afterFit: Boolean = false) {
        if (!suppressActive) return
        // 入力種別に応じて Simeji が再計算した値を復元用に残す。
        if (afterFit || originalLearning == null) originalLearning = host.learning
        host.learning = false
    }

    fun finish(host: Environment, viewOnly: Boolean) {
        if (!suppressActive) return
        // ビューを閉じてもハードウェアキーボード等から入力が続くことがある。
        if (viewOnly) host.clearHistory() else update(host, false)
    }
}
