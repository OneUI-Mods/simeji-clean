package net.ryuya_dev.simejiclean

import dev.ryuya.xposedkit.AutoDeoptSession
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable
import org.junit.Assert.*
import org.junit.Test

class ModernHookTest {
    private val calls = mutableListOf<String>()
    private val receiver = Any()
    private val chain = proxy<XposedInterface.Chain> { _, method, args ->
        calls.add(method.name)
        when (method.name) {
            "getThisObject" -> receiver
            "getArg" -> {
                assertEquals(0, args[0])
                "popup"
            }
            "proceed" -> {
                assertEquals(0, method.parameterCount)
                "original"
            }
            else -> throw AssertionError(method)
        }
    }

    @Test
    fun disabledAndUnmatchedPathsProceedWithoutArgumentArray() {
        assertEquals("original", ModernHook.before { ModernHook.PROCEED }.intercept(chain))
        assertEquals(listOf("proceed"), calls)
        calls.clear()
        val before = ModernHook.before { if (it.getArg(0) == "different") 3 else ModernHook.PROCEED }
        assertEquals("original", before.intercept(chain))
        assertEquals(listOf("getArg", "proceed"), calls)
    }

    @Test
    fun zeroArgumentFilterAndSearchCanReturnEarly() {
        val filter = ModernHook.before { if (it.thisObject === receiver) false else ModernHook.PROCEED }
        assertEquals(false, filter.intercept(chain))
        assertEquals(listOf("getThisObject"), calls)
        calls.clear()
        val search = ModernHook.before { if (it.getArg(0) == "popup") 3 else ModernHook.PROCEED }
        assertEquals(3, search.intercept(chain))
        assertEquals(listOf("getArg"), calls)
    }

    private class Targets {
        fun gate() {}
        fun caller() {}
        fun failed() {}
    }

    @Test
    fun requiredAndClassMembersShareResultsIncludingFailures() {
        val attempts = mutableMapOf<Executable, Int>()
        val module = proxy<XposedInterface> { _, method, args ->
            assertEquals("deoptimize", method.name)
            val member = args[0] as Executable
            attempts.merge(member, 1, Int::plus)
            member.name != "failed"
        }
        val optimizer = ModernHook.Deoptimizer(AutoDeoptSession(module, javaClass.classLoader!!))
        val type = Targets::class.java
        val gate = type.getDeclaredMethod("gate")
        val caller = type.getDeclaredMethod("caller")
        val failed = type.getDeclaredMethod("failed")
        optimizer.prepare(gate, listOf(caller, caller), type)
        optimizer.prepare(caller, listOf(gate), type)
        assertThrows(IllegalStateException::class.java) { optimizer.prepare(gate, listOf(failed)) }
        assertTrue(attempts.keys.containsAll(listOf(gate, caller, failed)))
        attempts.values.forEach { assertEquals(1, it) }
    }
}
