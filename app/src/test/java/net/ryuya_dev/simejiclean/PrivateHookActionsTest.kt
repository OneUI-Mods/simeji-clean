package net.ryuya_dev.simejiclean

import io.github.libxposed.api.XposedInterface.Chain
import org.junit.Assert.*
import org.junit.Test

class PrivateHookActionsTest {
    private var active = true
    private val actions = PrivateHookActions { active }

    @Test
    fun ordinaryInputProceedsOnceWithoutReadingOrReplacingArguments() {
        active = false
        var calls = 0
        val chain = proxy<Chain> { _, method, _ ->
            assertEquals("proceed", method.name)
            assertEquals(0, method.parameterCount)
            calls++
            "original"
        }
        for (hook in listOf(actions.skip, actions.reject, actions.learningError, actions.environment, actions.select)) {
            assertEquals("original", hook.intercept(chain))
        }
        assertEquals(5, calls)
    }

    @Test
    fun learningAndHistoryNeverCallOriginal() {
        val chain = proxy<Chain> { _, method, _ -> throw AssertionError(method) }
        assertNull(actions.skip.intercept(chain))
        assertEquals(false, actions.reject.intercept(chain))
        assertEquals(-1, actions.learningError.intercept(chain))
    }

    @Test
    fun queuedLearningDoesNotInterruptOtherConverters() {
        val keyboard = Any()
        var calls = 0
        val chain = proxy<Chain> { _, method, _ ->
            when (method.name) {
                "getThisObject" -> keyboard
                "proceed" -> ++calls
                else -> throw AssertionError(method)
            }
        }
        val japanese = actions.skipQueuedLearning { it === keyboard }
        val chinese = actions.skipQueuedLearning { false }
        assertNull(japanese.intercept(chain))
        assertEquals(0, calls)
        assertEquals(1, chinese.intercept(chain))
        active = false
        assertEquals(2, japanese.intercept(chain))
    }

    @Test
    fun nativeEnvironmentAndMultilingualSelectionKeepConversionArguments() {
        var input = arrayOf<Any>("app", true, true, 512L or 1024L or 4096L or 68719476736L)
        val forwarded = mutableListOf<Array<*>>()
        val chain = proxy<Chain> { _, method, args ->
            when (method.name) {
                "getArg" -> input[args[0] as Int]
                "proceed" -> {
                    forwarded.add(args.single() as Array<*>)
                    "result"
                }
                else -> throw AssertionError(method)
            }
        }
        assertEquals("result", actions.environment.intercept(chain))
        assertEquals(listOf("app", false, false, 1024L), forwarded.single().toList())
        input = arrayOf(arrayOf("a"), arrayOf("b"), arrayOf("c"), true)
        assertEquals("result", actions.select.intercept(chain))
        assertEquals(2, forwarded.size)
        for (index in 0..2) assertSame(input[index], forwarded.last()[index])
        assertEquals(false, forwarded.last()[3])
    }
}
