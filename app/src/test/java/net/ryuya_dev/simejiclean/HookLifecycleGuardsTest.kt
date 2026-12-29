package net.ryuya_dev.simejiclean

import android.content.SharedPreferences
import dev.ryuya.xposedkit.HookTransaction
import dev.ryuya.xposedkit.HotReloadGate
import dev.ryuya.xposedkit.PendingOldHooks
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.HookHandle
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HookLifecycleGuardsTest {
    private val host = ConfigProvider.HOST
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun onlyFirstNonIsolatedSimejiAppProcessesAreEligible() {
        assertTrue(HookEntry.isEligibleTargetProcess(host, host, true, false))
        assertTrue(HookEntry.isEligibleTargetProcess(host, "$host:ime", true, false))
        assertFalse(HookEntry.isEligibleTargetProcess(host, host, true, true))
        assertFalse(HookEntry.isEligibleTargetProcess(host, "$host:ime", true, true))
        assertFalse(HookEntry.isEligibleTargetProcess(host, "system", true, false))
        assertFalse(HookEntry.isEligibleTargetProcess(host, "system_server", true, false))
        assertFalse(HookEntry.isEligibleTargetProcess("other.app", host, true, false))
        assertFalse(HookEntry.isEligibleTargetProcess(host, host, false, false))
    }

    @Test
    fun invalidSavedStateReleasesEveryOldHookEvenIfOneThrows() {
        for (state in listOf("invalid", emptyArray<Any>(), arrayOf(null, javaClass.classLoader))) {
            val entry = LiveHookEntry()
            entry.attachFramework(proxy<XposedInterface> { _, _, _ -> null }) {}
            val calls = mutableListOf<Int>()
            val handles = listOf(
                handle { calls.add(1) },
                handle {
                    calls.add(2)
                    throw IllegalStateException()
                },
                handle { calls.add(3) },
            )
            entry.onHotReloaded(proxy<HotReloadedParam> { _, method, _ ->
                when (method.name) {
                    "getProcessName" -> host
                    "getOldHookHandles" -> handles
                    "getSavedInstanceState" -> state
                    else -> throw AssertionError(method)
                }
            })
            assertEquals(listOf(1, 2, 3), calls)
            assertTrue(entry.hotReloadGate.tryRetire {})
            assertEquals(listOf(1, 2, 3), calls)
        }
    }

    @Test
    fun synchronousExitsCompleteOnceOutsideMonitorAndReleaseAttach() {
        // 未初期化の例外経路と各終端状態を、Android の起動処理なしで作る。
        for (setup in listOf<HookEntry.() -> Unit>({}, { failed = true }, { protectedMode = true },
            { retired = true }, { installed = true })) {
            val entry = HookEntry().apply(setup)
            val attachCalls = AtomicInteger()
            entry.attachHandle = handle { attachCalls.incrementAndGet() }
            val results = mutableListOf<Boolean>()
            val oldCalls = AtomicInteger()
            val installed = entry.installed
            assertEquals(installed, entry.bootstrap(null, null, null, trackCompletion(entry, results, oldCalls)))
            assertEquals(listOf(installed), results)
            entry.bootstrap(null, null, null, null)
            assertEquals(1, attachCalls.get())
            assertEquals(1, oldCalls.get())
            assertEquals(listOf(installed), results)
        }
    }

    @Test
    fun discoveryFailuresAndDuplicateCompletionsReleaseEachHookOnce() {
        for (state in listOf("error", "postRejected", "stale", "retired", "installed", "protectedMode")) {
            val entry = HookEntry().apply { scanning = true }
            val results = mutableListOf<Boolean>()
            val oldCalls = AtomicInteger()
            assertTrue(entry.bootstrap(null, null, null, trackCompletion(entry, results, oldCalls)))
            assertTrue(results.isEmpty())
            assertEquals(0, oldCalls.get())
            val transaction = HookTransaction()
            val partialCalls = AtomicInteger()
            transaction.addHook(handle { partialCalls.incrementAndGet() })
            when (state) {
                "postRejected" -> entry.abandonBackgroundDiscovery(transaction)
                "error" -> entry.completeBackgroundDiscovery(0, null, Exception(), transaction)
                "stale" -> entry.completeBackgroundDiscovery(1, null, null, transaction)
                else -> {
                    entry.retired = state == "retired"
                    entry.installed = state == "installed"
                    entry.protectedMode = state == "protectedMode"
                    entry.completeBackgroundDiscovery(0, null, null, transaction)
                }
            }
            assertEquals(listOf(false), results)
            assertEquals(1, oldCalls.get())
            entry.abandonBackgroundDiscovery(transaction)
            assertEquals(1, partialCalls.get())
            assertEquals(1, oldCalls.get())
            assertEquals(listOf(false), results)
        }
    }

    @Test
    fun threeHandledFailuresAndNextRestartStayUnsupported() {
        val file = folder.newFile(SimejiCrashGuard.FILE_NAME)
        for (startup in 1..4) {
            val entry = HookEntry()
            val time = startup * 1000L
            assertTrue(entry.crashGuard.beginAttempt(file, 24, host, 7L, time))
            entry.scanning = true
            val events = mutableListOf<String>()
            entry.inputHooks.addHook(handle { events.add("ime") })
            entry.inputHooks.commit()
            val transaction = HookTransaction()
            transaction.addHook(handle { events.add("popup") })
            // 候補なし・解析例外・登録なし・結果の配送失敗の順に再起動を模擬する。
            when (startup) {
                1 -> entry.completeBackgroundDiscovery(0, null, IllegalStateException("No supported popups"), transaction)
                2 -> entry.completeBackgroundDiscovery(0, null, IllegalArgumentException("Invalid DEX"), transaction)
                3 -> entry.completeBackgroundDiscovery(0, PopupDiscovery.Bindings(null, null), null, transaction)
                else -> entry.abandonBackgroundDiscovery(transaction)
            }
            entry.abandonBackgroundDiscovery(transaction)
            assertEquals(listOf("popup", "ime"), events)
            assertTrue(entry.discoveryExecutor.isShutdown)
            assertFalse(entry.protectedMode)
            assertEquals("unsupported", entry.statusReporter.latest)
            assertFalse(SimejiCrashGuard().isBlocked(file, 24, host, 7L, time + 1))
            assertNull(entry.readRemoteConfig())
        }
    }

    @Test
    fun statusPingResendsLatestWithoutKeyboardOrRestartingTerminalHooks() {
        for (state in listOf("ready", "blocked", "protected", "unsupported")) {
            val worker = Executors.newSingleThreadExecutor()
            val sent = mutableListOf<String>()
            val reporter = StatusReporter(worker) { sent.add(it) }
            val entry = HookEntry(reporter)
            try {
                val preferences = observeRemote(entry)
                val terminal = state == "protected" || state == "unsupported"
                if (terminal) {
                    entry.scanning = true
                    entry.protectedMode = state == "protected"
                    entry.abandonBackgroundDiscovery(HookTransaction())
                    assertTrue(entry.discoveryExecutor.isShutdown)
                } else {
                    markInstalled(entry)
                    reporter.report(state)
                }
                worker.submit {}.get(5, TimeUnit.SECONDS)
                assertEquals(listOf(state), sent)
                val refresh = StatusRefresh()
                var notifications = 0
                refresh.request(100, null) { notifications++ }
                refresh.request(101, preferences) { notifications++ }
                refresh.request(102, preferences) { notifications++ }
                worker.submit {}.get(5, TimeUnit.SECONDS)
                assertEquals(1, notifications)
                assertEquals(listOf(state, state), sent)
                assertEquals(state, reporter.latest)
                assertFalse(entry.scanning)
                assertEquals(!terminal, entry.installed)
                entry.retired = true
                refresh.request(3_000, preferences) { notifications++ }
                worker.submit {}.get(5, TimeUnit.SECONDS)
                assertEquals(listOf(state, state), sent)
            } finally {
                reporter.close(true)
                entry.discoveryExecutor.shutdownNow()
            }
        }
    }

    @Test
    fun failingCompletionDoesNotLoseAnotherWaitingForTheSameDiscovery() {
        val entry = HookEntry().apply { scanning = true }
        val results = mutableListOf<Boolean>()
        val oldCalls = AtomicInteger()
        entry.bootstrap(null, null, null) {
            assertFalse(Thread.holdsLock(entry))
            throw IllegalStateException()
        }
        entry.bootstrap(null, null, null, trackCompletion(entry, results, oldCalls))
        val transaction = HookTransaction()
        assertThrows(IllegalStateException::class.java) { entry.abandonBackgroundDiscovery(transaction) }
        entry.abandonBackgroundDiscovery(transaction)
        assertEquals(listOf(false), results)
        assertEquals(1, oldCalls.get())
    }

    @Test
    fun partialRegistrationRollsBackInReverseOrder() {
        val transaction = HookTransaction()
        val calls = mutableListOf<Int>()
        assertThrows(IllegalStateException::class.java) {
            try {
                for (i in 1..3) transaction.addHook(handle { calls.add(i) })
                throw IllegalStateException()
            } finally {
                transaction.rollback()
            }
        }
        transaction.rollback()
        assertEquals(listOf(3, 2, 1), calls)
    }

    @Test
    fun refusedOrThrowingSaveKeepsGenerationActiveUntilSuccessfulSave() {
        val entry = LiveHookEntry()
        val retired = AtomicInteger()
        entry.hotReloadGate.addRetireAction { retired.incrementAndGet() }
        assertFalse(entry.onHotReloading(saveParam { fail() }))
        assertFalse(entry.hotReloadGate.isRetired)
        assertEquals(0, retired.get())
        markInstalled(entry)
        val results = mutableListOf<Boolean>()
        val oldCalls = AtomicInteger()
        entry.pendingCompletion = trackCompletion(entry, results, oldCalls)
        assertFalse(entry.onHotReloading(saveParam { throw IllegalStateException() }))
        assertFalse(entry.hotReloadGate.isRetired)
        assertEquals(0, retired.get())
        assertTrue(results.isEmpty())
        val saved = AtomicReference<Array<*>>()
        assertTrue(entry.onHotReloading(saveParam(saved::set)))
        assertSame(javaClass.classLoader, saved.get()[1])
        assertTrue(entry.hotReloadGate.isRetired)
        assertEquals(1, retired.get())
        assertEquals(listOf(false), results)
        assertEquals(1, oldCalls.get())
    }

    @Test
    fun activeCallRefusesRetirementAndRetiredCallBypassesHook() {
        val gate = HotReloadGate()
        gate.track()
        val chain = proxy<XposedInterface.Chain> { _, method, _ ->
            assertEquals("proceed", method.name)
            assertEquals(0, method.parameterCount)
            "original"
        }
        val hook = XposedInterface.Hooker {
            assertFalse(gate.tryRetire { fail() })
            "hook"
        }
        assertEquals("hook", invokeWithHotReloadGate(gate, chain, hook))
        assertTrue(gate.tryRetire {})
        assertEquals("original", invokeWithHotReloadGate(gate, chain, hook))
    }

    @Test
    fun retiringDuringRemoteReadUnregistersOnceAndPreventsReregistration() {
        val entry = LiveHookEntry()
        markInstalled(entry)
        val reading = CountDownLatch(1)
        val releaseRead = CountDownLatch(1)
        val retiring = CountDownLatch(1)
        val events = mutableListOf<String>()
        val listener = AtomicReference<Any>()
        val preferences = proxy<SharedPreferences> { _, method, args ->
            assertTrue(Thread.holdsLock(entry))
            when (method.name) {
                "registerOnSharedPreferenceChangeListener" -> {
                    listener.set(args[0])
                    events.add("register")
                    null
                }
                "getString" -> {
                    reading.countDown()
                    assertTrue(releaseRead.await(5, TimeUnit.SECONDS))
                    events.add("read")
                    "1:42"
                }
                "unregisterOnSharedPreferenceChangeListener" -> {
                    assertSame(listener.get(), args[0])
                    events.add("unregister")
                    null
                }
                else -> throw AssertionError(method)
            }
        }
        entry.attachFramework(proxy<XposedInterface> { _, method, _ ->
            assertEquals("getRemotePreferences", method.name)
            preferences
        }) {}
        val workers = Executors.newFixedThreadPool(2)
        try {
            val read = workers.submit<ConfigSnapshot?> { entry.readRemoteConfig() }
            assertTrue(reading.await(5, TimeUnit.SECONDS))
            val retire = workers.submit<Boolean> {
                retiring.countDown()
                entry.onHotReloading(saveParam { events.add("save") })
            }
            assertTrue(retiring.await(5, TimeUnit.SECONDS))
            assertFalse(retire.isDone)
            releaseRead.countDown()
            assertEquals(ConfigSnapshot(true, 42), read.get(5, TimeUnit.SECONDS))
            assertTrue(retire.get(5, TimeUnit.SECONDS))
            assertNull(entry.readRemoteConfig())
            assertEquals(listOf("register", "read", "save", "unregister"), events)
        } finally {
            releaseRead.countDown()
            workers.shutdownNow()
        }
    }

    private fun observeRemote(entry: HookEntry): SharedPreferences {
        var listener: SharedPreferences.OnSharedPreferenceChangeListener? = null
        lateinit var preferences: SharedPreferences
        var key: String? = null
        val editor = proxy<SharedPreferences.Editor> { self, method, args ->
            when (method.name) {
                "putLong" -> self.also { key = args[0] as String }
                "apply" -> {
                    assertEquals("status_ping", key)
                    checkNotNull(listener).onSharedPreferenceChanged(preferences, key)
                }
                else -> throw AssertionError(method)
            }
        }
        preferences = proxy { _, method, args ->
            when (method.name) {
                "registerOnSharedPreferenceChangeListener" -> {
                    listener = args[0] as SharedPreferences.OnSharedPreferenceChangeListener
                }
                "unregisterOnSharedPreferenceChangeListener" -> {
                    assertSame(listener, args[0])
                    listener = null
                }
                "getString" -> "1:1:42"
                "edit" -> editor
                else -> throw AssertionError(method)
            }
        }
        entry.attachFramework(proxy<XposedInterface> { _, method, _ ->
            assertEquals("getRemotePreferences", method.name)
            preferences
        }) {}
        assertEquals(ConfigSnapshot(true, 42), entry.readRemoteConfig())
        return preferences
    }

    private fun trackCompletion(entry: HookEntry, results: MutableList<Boolean>, calls: AtomicInteger): (Boolean) -> Unit {
        val pending = PendingOldHooks()
        pending.track(listOf(handle { calls.incrementAndGet() }))
        return { success ->
            assertFalse(Thread.holdsLock(entry))
            results.add(success)
            pending.unhookAll()
            pending.unhookAll()
        }
    }

    private fun handle(unhook: () -> Unit) = proxy<HookHandle> { _, method, _ ->
        assertEquals("unhook", method.name)
        unhook()
        null
    }

    private fun saveParam(save: (Array<*>) -> Unit) = proxy<HotReloadingParam> { _, method, args ->
        assertEquals("setSavedInstanceState", method.name)
        save(args[0] as Array<*>)
        null
    }

    private fun markInstalled(entry: HookEntry) {
        entry.hostLoader = javaClass.classLoader
        entry.installed = true
    }
}
