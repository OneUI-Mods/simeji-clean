package net.ryuya_dev.simejiclean

import android.content.SharedPreferences
import org.junit.Assert.*
import org.junit.Test

class ConfigSnapshotTest {
    private val values = mutableMapOf<String, Any>()
    private var writable = false
    private val editor = proxy<SharedPreferences.Editor> { self, method, args ->
        when (method.name) {
            "putBoolean", "putLong", "putString" -> self.also { values[args[0] as String] = args[1] }
            "remove" -> self.also { values.remove(args[0]) }
            "commit" -> writable
            "apply" -> null
            else -> throw AssertionError(method)
        }
    }
    private val preferences = proxy<SharedPreferences> { _, method, args ->
        when (method.name) {
            "edit" -> editor
            "getAll" -> values.toMap()
            "getBoolean", "getLong", "getString" -> values[args[0]] ?: args[1]
            else -> throw AssertionError(method)
        }
    }

    @Test
    fun statusRefreshThrottlesBothRoutesWithoutChangingConfiguration() {
        writable = true
        val config = ConfigSnapshot(false, true, 42L)
        assertTrue(config.publish(preferences))
        val refresh = StatusRefresh()
        var notifications = 0
        refresh.request(0, preferences) { notifications++ }
        refresh.request(1_999, preferences) { notifications++ }
        assertEquals(1, notifications)
        assertEquals(0L, values[ConfigSnapshot.PING_KEY])
        refresh.request(2_000, preferences) { notifications++ }
        assertEquals(2, notifications)
        assertEquals(2_000L, values[ConfigSnapshot.PING_KEY])
        assertEquals(config, ConfigSnapshot.remote(preferences))
    }

    @Test
    fun remoteSnapshotPreservesDisabledAndProtectionEpoch() {
        assertEquals(ConfigSnapshot(false, true, 1795799999987L), ConfigSnapshot.decode("0:1795799999987"))
        assertEquals(ConfigSnapshot(true, true, 0), ConfigSnapshot.decode("1:0"))
        assertEquals(ConfigSnapshot(true, true, 0), ConfigSnapshot.local(preferences))
        values["enabled"] = false
        assertEquals(ConfigSnapshot(false, true, 0), ConfigSnapshot.local(preferences))
    }

    @Test
    fun newFormatRoundTripsEveryCombination() {
        writable = true
        for (ads in 0..1) for (privacy in 0..1) {
            val config = ConfigSnapshot(ads == 1, privacy == 1, 1795799999987L)
            assertTrue(config.publish(preferences))
            assertEquals("$ads:$privacy:1795799999987", values[ConfigSnapshot.KEY])
            assertEquals(config, ConfigSnapshot.remote(preferences))
            assertTrue(config.store(preferences, true))
            assertEquals(config, ConfigSnapshot.local(preferences))
            assertEquals(ads + privacy > 0, config.active)
        }
    }

    @Test
    fun uninitializedOrInvalidRemoteConfigurationFallsBack() {
        for (invalid in listOf(null, "fake", "1:-1", "3:0", "1:2:3", "1::0", "0:0:", "0:1:-1", "1:0:+2",
            "1:1:2:3", "1:0: 1", "1:0:9223372036854775808")) {
            assertNull(invalid, ConfigSnapshot.decode(invalid))
        }
    }

    @Test
    fun failedCommitRestoresPreviousValuesAndCanBeRetried() {
        val config = ConfigSnapshot(false, false, 8L)
        val old = mapOf("enabled" to true, "private_no_learn" to true, "epoch" to 7L, ConfigSnapshot.SYNCED to false)
        // 旧版の2キーだけの状態、空ファイル、全キーの有無を網羅する。
        for (mask in 0..15) {
            values.clear()
            old.entries.forEachIndexed { index, (key, value) ->
                if (mask and (1 shl index) != 0) values[key] = value
            }
            val before = values.toMap()
            assertFalse(config.store(preferences, true))
            assertEquals(before, values)
        }
        writable = true
        assertTrue(config.store(preferences, true))
        assertEquals(mapOf("enabled" to false, "private_no_learn" to false, "epoch" to 8L, ConfigSnapshot.SYNCED to true), values)
    }
}
