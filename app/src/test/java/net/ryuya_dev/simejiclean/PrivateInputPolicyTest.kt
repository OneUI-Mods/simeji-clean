package net.ryuya_dev.simejiclean

import net.ryuya_dev.simejiclean.PrivateInputPolicy.shouldSuppressLearning
import net.ryuya_dev.simejiclean.PrivateInputPolicy.withoutLearning
import org.junit.Assert.*
import org.junit.Test

class PrivateInputPolicyTest {
    @Test
    fun processAndBindingAreIndependent() {
        for (uid in listOf(null, -1, 0, 10724, 99999)) {
            assertFalse(shouldSuppressLearning(true, 10724, uid, 0))
        }
        for (uid in listOf(100000, 1010495, 9510123, 15010979, 23010495)) {
            assertTrue(shouldSuppressLearning(true, 10724, uid, null))
            assertTrue(shouldSuppressLearning(true, uid, 10724, 0))
            assertTrue(shouldSuppressLearning(true, uid, null, null))
        }
    }

    @Test
    fun supplementalUserHandlesAndFlags() {
        assertTrue(shouldSuppressLearning(true, 10724, null, 0, targetUserIsSecondary = true))
        assertTrue(shouldSuppressLearning(true, 10724, 10724, 0, bindingUserIsSecondary = true))
        assertFalse(shouldSuppressLearning(true, 10724, -1, 0, bindingUserIsSecondary = true))
        assertTrue(shouldSuppressLearning(true, 10724, 10724, 0x01000000))
        assertTrue(shouldSuppressLearning(true, 10724, null, 0x41000006))
        assertFalse(shouldSuppressLearning(true, 10724, 10724, 0x40000006))
        assertFalse(shouldSuppressLearning(false, 15010979, 1010495, 0x01000000, true, true))
    }

    @Test
    fun onlyLearningBitsAreRemoved() {
        val mask = 512L or 4096L or 68719476736L
        assertEquals(mask.inv(), withoutLearning(-1L))
        assertEquals(0L, withoutLearning(mask))
        assertEquals(1024L, withoutLearning(mask or 1024L))
        for (bit in 0..63) {
            val value = 1L shl bit
            assertEquals(if (bit in listOf(9, 12, 36)) 0L else value, withoutLearning(value))
        }
    }
}
