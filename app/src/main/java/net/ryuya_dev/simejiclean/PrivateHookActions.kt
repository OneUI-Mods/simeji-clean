package net.ryuya_dev.simejiclean

import io.github.libxposed.api.XposedInterface.Chain
import io.github.libxposed.api.XposedInterface.Hooker

/** 通常入力時は引数を読み出さず、そのまま元の呼び出しを続行する。 */
internal class PrivateHookActions(private val active: () -> Boolean) {
    private fun suppress(action: (Chain) -> Any?) = Hooker { chain ->
        if (active()) action(chain) else chain.proceed()
    }

    val skip = suppress { null }
    val reject = suppress { false }
    val learningError = suppress { -1 }

    fun skipQueuedLearning(isLearningOnly: (Any?) -> Boolean) = suppress { chain ->
        if (isLearningOnly(chain.thisObject)) null else chain.proceed()
    }

    val environment = suppress { chain ->
        val switches = PrivateInputPolicy.withoutLearning(chain.getArg(3) as Long)
        chain.proceed(arrayOf(chain.getArg(0), false, false, switches))
    }

    val select = suppress { chain ->
        chain.proceed(arrayOf(chain.getArg(0), chain.getArg(1), chain.getArg(2), false))
    }
}
