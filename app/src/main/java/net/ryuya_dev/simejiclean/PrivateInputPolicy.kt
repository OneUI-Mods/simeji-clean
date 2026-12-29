package net.ryuya_dev.simejiclean

/** Android のオブジェクトに依存せず、ユーザーと入力欄の情報だけで判定する。 */
internal object PrivateInputPolicy {
    private const val PER_USER_RANGE = 100_000
    private const val IME_FLAG_NO_PERSONALIZED_LEARNING = 0x01000000
    private const val LEARNING_MASK = 512L or 4096L or 68_719_476_736L

    private fun secondary(uid: Int) = uid > 0 && uid / PER_USER_RANGE != 0

    fun shouldSuppressLearning(
        privateNoLearnEnabled: Boolean,
        processUid: Int,
        bindingUid: Int?,
        imeOptions: Int?,
        targetUserIsSecondary: Boolean = false,
        bindingUserIsSecondary: Boolean = false,
    ): Boolean {
        if (!privateNoLearnEnabled) return false
        val secondaryClient = bindingUid != null && bindingUid > 0 && (secondary(bindingUid) || bindingUserIsSecondary)
        return secondary(processUid) || secondaryClient || targetUserIsSecondary ||
            ((imeOptions ?: 0) and IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
    }

    /** ユーザー辞書や補正の設定は保持し、学習・退格学習・再学習と連結学習だけを落とす。 */
    fun withoutLearning(switches: Long) = switches and LEARNING_MASK.inv()
}
