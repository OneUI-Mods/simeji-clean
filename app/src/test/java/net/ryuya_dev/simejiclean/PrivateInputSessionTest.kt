package net.ryuya_dev.simejiclean

import org.junit.Assert.*
import org.junit.Test

class PrivateInputSessionTest {
    private var session = PrivateInputSession()
    private val events = mutableListOf<String>()
    private val host = object : PrivateInputSession.Environment {
        override var learning = true
        override fun clearHistory() {
            assertTrue(session.suppressActive)
            events.add("clear")
        }
        override fun refreshNative() {
            events.add("native:${session.suppressActive}:$learning")
        }
    }

    @Test
    fun startViewReappliesSuppressionAfterFitAndRestoresOnTransition() {
        session.update(host, true)
        assertFalse(host.learning)
        host.learning = true
        session.enforce(host, afterFit = true)
        assertFalse(host.learning)
        host.learning = true
        session.update(host, true)
        assertFalse(host.learning)
        session.finish(host, viewOnly = true)
        assertTrue(session.suppressActive)
        session.update(host, false)
        assertTrue(host.learning)
        assertFalse(session.suppressActive)
        assertEquals(listOf("native:true:false", "clear", "clear", "native:false:true"), events)
    }

    @Test
    fun disabledLearningSurvivesReloadAndFinish() {
        session.update(host, true)
        host.learning = false
        session.enforce(host, afterFit = true)
        val saved = session.originalLearning
        assertEquals(false, saved)
        session = PrivateInputSession().apply { inherit(saved) }
        session.update(host, true, forceNative = true)
        session.finish(host, viewOnly = false)
        session.finish(host, viewOnly = false)
        assertFalse(host.learning)
        assertEquals(listOf("native:true:false", "native:true:false", "clear", "native:false:false"), events)
    }

    @Test
    fun settingsChangeOnOpenKeyboardRecoversPreReloadValue() {
        session.update(host, false)
        session.finish(host, viewOnly = false)
        assertTrue(events.isEmpty())
        session.update(host, true, forceNative = true)
        val original = session.originalLearning
        session = PrivateInputSession().apply { inherit(original) }
        session.update(host, false, forceNative = true)
        assertTrue(host.learning)
        assertNull(session.originalLearning)
        assertEquals(listOf("native:true:false", "clear", "native:false:true"), events)
    }
}
