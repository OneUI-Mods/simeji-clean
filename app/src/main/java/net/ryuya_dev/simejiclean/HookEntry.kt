package net.ryuya_dev.simejiclean

import android.app.ActivityManager
import android.app.Application
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.inputmethod.EditorInfo
import androidx.core.content.ContextCompat
import dev.ryuya.xposedkit.AutoDeoptSession
import dev.ryuya.xposedkit.HookTransaction
import dev.ryuya.xposedkit.HotReloadGate
import dev.ryuya.xposedkit.ProcessGuards
import io.github.libxposed.api.XposedInterface.HookHandle
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.lang.ref.WeakReference
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

open class HookEntry internal constructor(reporter: StatusReporter? = null) : XposedModule() {
    internal val hotReloadGate = HotReloadGate()
    internal val crashGuard = SimejiCrashGuard()
    internal val inputHooks = HookTransaction()
    internal val discoveryExecutor = createExecutor("SimejiCleanDiscovery")
    internal val statusReporter = reporter ?: StatusReporter(createExecutor("SimejiCleanStatus"), ::sendStatus)
    private val refreshQueued = AtomicBoolean()
    @Volatile private var adsEnabled = false
    @Volatile private var privateNoLearnEnabled = false
    @Volatile internal var failed = false
    @Volatile internal var protectedMode = false
    @Volatile internal var retired = false
    @Volatile internal var installed = false
    @Volatile internal var scanning = false
    @Volatile private var configUnavailable = false
    @Volatile private var usingRemote = false
    @Volatile private var nextRemoteProbe = Long.MAX_VALUE
    private var discoveryGeneration = 0
    internal var pendingCompletion: ((Boolean) -> Unit)? = null
    private var context: Context? = null
    internal var hostLoader: ClassLoader? = null
    private var hostApp: ApplicationInfo? = null
    private var serviceClass: Class<*>? = null
    private var deoptSession: AutoDeoptSession? = null
    private var deoptimizer: ModernHook.Deoptimizer? = null
    private var observer: ContentObserver? = null
    private var waitingReceiver: BroadcastReceiver? = null
    private lateinit var main: Handler
    private var remote: SharedPreferences? = null
    private var startupRecord: SharedPreferences? = null
    private val remoteChanges = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            ConfigSnapshot.PING_KEY -> onStatusRequest()
            null, ConfigSnapshot.KEY -> requestRefresh()
        }
    }
    private var epoch = 0L
    @Volatile private var ime = WeakReference<InputMethodService>(null)
    private lateinit var process: String
    private var profile: PopupDiscovery.Profile? = null
    private var privateHooks: PrivateLearningHooks? = null
    private var inheritedLearning: Boolean? = null
    internal var attachHandle: HookHandle? = null

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        ModernHook.attach(this, hotReloadGate)
        process = param.processName
    }

    @Synchronized
    override fun onPackageReady(param: PackageReadyParam) {
        if (!param.isFirstPackage) return
        if (!isEligibleTargetProcess(param.packageName, process, true, ProcessGuards.isIsolatedProcess())) {
            detach()
            return
        }
        attachHandle = ModernHook.afterMethod(Application::class.java, "attach", Context::class.java) { host ->
            bootstrap(host as Context, param.classLoader, param.applicationInfo, null)
        }
    }

    private fun stopped() = retired || hotReloadGate.isRetired || failed || protectedMode

    internal fun bootstrap(
        host: Context?, loader: ClassLoader?, app: ApplicationInfo?, onComplete: ((Boolean) -> Unit)?,
    ): Boolean {
        var attach: HookHandle? = null
        var completion: ((Boolean) -> Unit)? = null
        var installedSuccess = false
        var wrongProcess = false
        var terminal = false
        try {
            synchronized(this) {
                attach = attachHandle
                attachHandle = null
                if (onComplete != null) addCompletionLocked(onComplete)
                try {
                    if (stopped()) return false
                    if (!installed && !scanning) {
                        if (context == null) {
                            val selected = selectInputService(checkNotNull(host))
                            if (process != selected.processName) {
                                wrongProcess = true
                                return false
                            }
                            hookInputService(host, checkNotNull(loader), checkNotNull(app), selected)
                        }
                        startBackgroundDiscovery()
                    }
                    installedSuccess = installed
                    return installed || scanning
                } catch (error: Throwable) {
                    discoveryFailed(error)
                    terminal = true
                    return false
                } finally {
                    if (!scanning) completion = takeCompletionLocked()
                }
            }
        } finally {
            // 解除処理や完了通知からの再入に備えて、モニタを解放してから呼ぶ。
            try {
                attach?.let { cancelSafely(it::unhook) }
                if (terminal) finishTerminal()
                if (wrongProcess) detach()
            } finally {
                completion?.invoke(installedSuccess)
            }
        }
    }

    private fun addCompletionLocked(callback: (Boolean) -> Unit) {
        val previous = pendingCompletion
        // 先の通知が例外で終わっても、同じ探索を待つ次の通知を失わない。
        pendingCompletion = if (previous == null) callback else { success ->
            try {
                previous(success)
            } finally {
                callback(success)
            }
        }
    }

    private fun takeCompletionLocked() = pendingCompletion.also { pendingCompletion = null }

    private fun selectInputService(host: Context): ServiceInfo {
        val info = host.packageManager.getPackageInfo(ConfigProvider.HOST, PackageManager.GET_SERVICES)
        val candidates = info.services.orEmpty().filter { it.permission == "android.permission.BIND_INPUT_METHOD" }.toMutableList()
        if (candidates.size > 1) {
            val current = ComponentName.unflattenFromString(
                Settings.Secure.getString(host.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty(),
            )
            if (current?.packageName == ConfigProvider.HOST) candidates.removeAll { it.name != current.className }
        }
        return candidates.singleOrNull() ?: error("IME service candidates=${candidates.size}")
    }

    private fun hookInputService(host: Context, loader: ClassLoader, app: ApplicationInfo, selected: ServiceInfo) {
        context = host
        hostLoader = loader
        hostApp = app
        main = Handler(Looper.getMainLooper())
        val session = AutoDeoptSession(this, loader, null, BuildConfig.VERSION_CODE, "simeji_clean_layer1", "SimejiClean")
        deoptSession = session
        val optimizer = ModernHook.Deoptimizer(session)
        deoptimizer = optimizer
        val service = Class.forName(selected.name, false, loader)
        check(InputMethodService::class.java.isAssignableFrom(service)) { "IME service changed" }
        serviceClass = service
        val start = service.getMethod("onStartInputView", EditorInfo::class.java, Boolean::class.java)
        optimizer.prepare(start, emptyList(), service)
        // 設定取得前の再試行用フックは、探索後に登録する学習制御とは別に保持する。
        inputHooks.addHook(ModernHook.aroundMethod(start, "simeji-clean-bootstrap", ModernHook.before { chain ->
            if (!stopped() && service.isInstance(chain.thisObject)) {
                restoreInputMethod(chain.thisObject as InputMethodService)
                statusReporter.retryIfDue()
                if (!scanning && (!installed || configUnavailable)) requestRefresh()
                else if (installed && System.nanoTime() >= nextRemoteProbe) requestRemoteProbe()
            }
            ModernHook.PROCEED
        }))
        inputHooks.commit()
    }

    protected fun prepareAndRetireLiveUpdate(param: HotReloadingParam): Boolean {
        val completion = synchronized(this) {
            if (retired || scanning || !installed || hostLoader == null || protectedMode) return false
            param.setSavedInstanceState(arrayOf(context, hostLoader, ime.get(), privateHooks?.originalLearning))
            retired = true
            stopResources(true)
            takeCompletionLocked()
        }
        // ゲートの書き込みロックも解放された後に旧世代のフックを解除する。
        if (completion != null) hotReloadGate.addRetireAction { completion(false) }
        return true
    }

    /** ホット更新時のフックハンドルの解除は、新世代が登録を終えてから行う。 */
    @Synchronized
    private fun stopResources(hotReload: Boolean) {
        discoveryGeneration++
        scanning = false
        adsEnabled = false
        privateNoLearnEnabled = false
        // 保護中・非対応でも状態の再要求だけは受け取る。世代交代時は監視も解除する。
        if (hotReload) {
            detachRemote()
            detachObserver()
            detachWaitingReceiver()
        }
        if (::main.isInitialized) cancelSafely { main.removeCallbacksAndMessages(null) }
        discoveryExecutor.queue.clear()
        discoveryExecutor.shutdown()
        val session = deoptSession
        deoptimizer = null
        deoptSession = null
        if (session != null) {
            if (hotReload) hotReloadGate.addRequiredRetireAction(session.asRetireHandle())
            else cancelSafely { if (!session.awaitRetire()) log("DEOPT_RETIRE_TIMEOUT") }
        }
        if (hotReload) statusReporter.close(true)
        ime.clear()
        profile = null
        privateHooks = null
        serviceClass = null
        hostApp = null
        hostLoader = null
    }

    private fun finishTerminal() {
        inputHooks.releaseAll()
        stopResources(false)
        startupRecord?.let { cancelSafely { it.edit().putBoolean("hooks_active", false).commit() } }
        cancelSafely(crashGuard::finishAttempt)
        // 入力サービスの初期化中に失敗した場合は、設定の監視がまだ始まっていない。
        if (remote == null && observer == null && ::main.isInitialized) {
            context?.let { host -> cancelSafely { waitForCompanion(host) } }
        }
        try {
            report(if (protectedMode) "protected" else "unsupported")
        } finally {
            if (remote == null && observer == null && waitingReceiver == null) statusReporter.close(false)
        }
    }

    private fun detachRemote() {
        val current = remote ?: return
        remote = null
        cancelSafely { current.unregisterOnSharedPreferenceChangeListener(remoteChanges) }
    }

    private fun detachObserver() {
        val current = observer ?: return
        observer = null
        cancelSafely { context?.contentResolver?.unregisterContentObserver(current) }
    }

    /** 初回起動前は Provider 自体が見えず、監視の登録も拒否されることがある。 */
    private fun waitForCompanion(host: Context) {
        if (waitingReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != ConfigProvider.REQUEST_STATUS) return
                if (protectedMode || failed) onStatusRequest() else requestRefresh()
            }
        }
        ContextCompat.registerReceiver(
            host, receiver, IntentFilter(ConfigProvider.REQUEST_STATUS),
            ConfigProvider.REQUEST_PERMISSION, main, ContextCompat.RECEIVER_EXPORTED,
        )
        waitingReceiver = receiver
    }

    private fun detachWaitingReceiver() {
        val current = waitingReceiver ?: return
        waitingReceiver = null
        cancelSafely { context?.unregisterReceiver(current) }
    }

    protected fun restoreInputMethod(service: InputMethodService?, originalLearning: Boolean? = null) {
        if (ime.get() !== service) ime = WeakReference(service)
        if (originalLearning != null) inheritedLearning = originalLearning
    }

    private fun beginGuard(host: Context): Boolean {
        val guard = host.createDeviceProtectedStorageContext().getSharedPreferences(GUARD_PREFS, 0)
        val now = SystemClock.elapsedRealtime()
        val wall = System.currentTimeMillis()
        val boot = wall - now
        val hostVersion = runCatching {
            host.packageManager.getPackageInfo(ConfigProvider.HOST, 0).longVersionCode
        }.getOrDefault(-1L)
        val sameEpoch = StartupGuard.sameGeneration(
            guard.getInt("module_version", -1), BuildConfig.VERSION_CODE,
            guard.getLong("host_version", -1L), hostVersion,
            guard.getString("fingerprint", ""), Build.FINGERPRINT,
            guard.getLong("epoch", -1), epoch,
        )
        val recent = StartupGuard.recent(guard.getLong("boot", 0), boot, guard.getLong("start", -1), now)
        val previousPid = guard.getInt("pid", -1)
        val hooksActive = guard.getBoolean("hooks_active", false)
        val blocked = guard.getBoolean("blocked", false)
        val crashed = if (sameEpoch && recent && hooksActive && previousPid > 0 && !blocked) {
            val exit = host.getSystemService(ActivityManager::class.java)
                ?.getHistoricalProcessExitReasons(null, previousPid, 1)?.firstOrNull()
            exit != null && process == exit.processName && StartupGuard.shouldCountCrash(
                exit.reason, exit.importance, exit.pid, exit.timestamp, previousPid,
                guard.getLong("wall", -1), wall, hooksActive,
            )
        } else false
        val startup = StartupGuard.next(guard.getInt("crashes", 0), blocked, sameEpoch, recent, crashed)
        protectedMode = startup.blocked
        // 探索やフック初期化中にクラッシュしても記録が残るよう同期保存する。
        startupRecord = guard
        guard.edit()
            .putBoolean("hooks_active", !protectedMode)
            .remove("hook_classes")
            .putInt("crashes", startup.crashes)
            .putBoolean("blocked", startup.blocked)
            .putInt("pid", Process.myPid())
            .putLong("start", now)
            .putLong("wall", wall)
            .putLong("boot", boot)
            .putLong("epoch", epoch)
            .putInt("module_version", BuildConfig.VERSION_CODE)
            .putLong("host_version", hostVersion)
            .putString("fingerprint", Build.FINGERPRINT)
            .commit()
        if (protectedMode) return false
        if (crashGuard.beginAttempt(host, BuildConfig.VERSION_CODE, epoch)) return true
        protectedMode = true
        log("CRASH_GUARD_BLOCKED")
        return false
    }

    private fun discoveryFailed(error: Throwable) {
        failed = true
        installed = false
        adsEnabled = false
        privateNoLearnEnabled = false
        log("DISCOVERY_STOP ${error.javaClass.simpleName}")
    }

    /** 設定・起動記録・キャッシュの検証を入力処理から分離する。 */
    private fun startBackgroundDiscovery() {
        val generation = discoveryGeneration
        val transaction = HookTransaction()
        discoveryExecutor.execute {
            log("DISCOVERY_ASYNC_START")
            val result = try {
                if (!refresh(false)) {
                    deferDiscovery()
                    return@execute
                }
                val host = checkNotNull(context)
                val bindings = if (beginGuard(host)) {
                    PopupDiscovery.load(host, checkNotNull(hostLoader), checkNotNull(hostApp))
                } else null
                Runnable { completeBackgroundDiscovery(generation, bindings, null, transaction) }
            } catch (error: Throwable) {
                Runnable { completeBackgroundDiscovery(generation, null, error, transaction) }
            }
            try {
                if (main.post(result)) return@execute
            } catch (error: Throwable) {
                log("DISCOVERY_POST_FAILED ${error.javaClass.simpleName}")
            }
            abandonBackgroundDiscovery(transaction)
        }
        // 実行拒否時は未探索のままにする。完了側もこのモニタを取る。
        scanning = true
    }

    private fun deferDiscovery() {
        val completion = synchronized(this) {
            scanning = false
            takeCompletionLocked()
        }
        completion?.invoke(false)
    }

    internal fun abandonBackgroundDiscovery(transaction: HookTransaction) {
        completeBackgroundDiscovery(discoveryGeneration, null, IllegalStateException("Discovery result rejected"), transaction)
    }

    internal fun completeBackgroundDiscovery(
        expectedGeneration: Int,
        bindings: PopupDiscovery.Bindings?,
        error: Throwable?,
        transaction: HookTransaction,
    ) {
        var completion: ((Boolean) -> Unit)? = null
        var installedSuccess = false
        var terminal = false
        try {
            synchronized(this) {
                if (!scanning) return
                scanning = false
                completion = takeCompletionLocked()
                if (retired || hotReloadGate.isRetired || installed) return
                terminal = true
                if (protectedMode) return
                try {
                    check(expectedGeneration == discoveryGeneration) { "Stale discovery" }
                    if (error != null) throw error
                    applyBindings(checkNotNull(bindings), transaction)
                    installedSuccess = true
                    terminal = false
                } catch (failure: Throwable) {
                    discoveryFailed(failure)
                }
            }
        } finally {
            try {
                if (terminal) {
                    transaction.releaseAll()
                    finishTerminal()
                } else if (!installedSuccess) {
                    transaction.rollback()
                }
            } finally {
                completion?.invoke(installedSuccess)
            }
        }
    }

    private fun applyBindings(bindings: PopupDiscovery.Bindings, transaction: HookTransaction) {
        val search = bindings.search?.takeIf { installSearch(it, transaction) }
        val campaign = bindings.campaign?.let { installCampaign(it, transaction) } ?: false
        val learning = hostLoader?.let { loader ->
            PrivateLearningHooks(checkNotNull(serviceClass), loader, { privateNoLearnEnabled }) {
                restoreInputMethod(it)
            }.also { it.install(transaction, checkNotNull(deoptimizer), bindings.symbols) }
        }
        check(search != null || campaign || learning != null) { "No hook installed" }
        transaction.commit()
        profile = search
        privateHooks = learning
        installed = true
        deoptimizer = null
        learning?.synchronize(ime.get(), inheritedLearning)
        inheritedLearning = null
        cancelSafely(crashGuard::finishAttempt)
        reportConfiguration()
        log("READY api=102 build=${BuildConfig.BUILD_TOKEN}")
    }

    private fun installSearch(search: PopupDiscovery.Profile, transaction: HookTransaction) = installPopup("search") {
        checkNotNull(deoptimizer).prepare(search.gate, search.callers, search.gate.declaringClass, search.popup)
        transaction.addHook(ModernHook.aroundMethod(search.gate, around = ModernHook.before { chain ->
            if (!installed || !adsEnabled || stopped() || chain.getArg(0)?.javaClass != search.popup) {
                return@before ModernHook.PROCEED
            }
            try {
                if (ime.get()?.currentInputEditorInfo?.packageName == "com.android.vending") {
                    report("blocked")
                    return@before search.cancel
                }
            } catch (error: Throwable) {
                adsEnabled = false
                report("error")
                log("HOOK_STOP ${error.javaClass.simpleName}")
            }
            ModernHook.PROCEED
        }))
    }

    private fun installCampaign(campaign: PopupDiscovery.CampaignProfile, transaction: HookTransaction) =
        installPopup("campaign") {
            checkNotNull(deoptimizer).prepare(campaign.filter, campaign.callers, campaign.filter.declaringClass)
            transaction.addHook(ModernHook.aroundMethod(campaign.filter, around = ModernHook.before { chain ->
                if (!installed || !adsEnabled || stopped()) return@before ModernHook.PROCEED
                try {
                    if (campaign.isKeyboardCampaign(chain.thisObject)) {
                        report("blocked")
                        return@before false
                    }
                } catch (error: IllegalAccessException) {
                    log("POPUP_READ_UNAVAILABLE campaign ${error.javaClass.simpleName}")
                }
                ModernHook.PROCEED
            }))
        }

    private inline fun installPopup(name: String, install: () -> Unit): Boolean = try {
        install()
        true
    } catch (error: Throwable) {
        if (error !is RuntimeException && error !is LinkageError) throw error
        log("POPUP_HOOK_UNAVAILABLE $name ${error.javaClass.simpleName}")
        false
    }

    private fun onStatusRequest() {
        if (retired || hotReloadGate.isRetired) return
        if (installed || protectedMode || failed) statusReporter.resend()
        if (!stopped() && !scanning && (!installed || configUnavailable)) requestRefresh()
    }

    private fun requestRefresh() {
        if (stopped() || !refreshQueued.compareAndSet(false, true)) return
        try {
            discoveryExecutor.execute {
                refreshQueued.set(false)
                if (stopped()) return@execute
                if (!installed && !scanning) bootstrap(context, hostLoader, hostApp, null)
                else refresh(false)
            }
        } catch (_: RejectedExecutionException) {
            refreshQueued.set(false)
        }
    }

    /** 設定通知を受け取れない場合だけ、入力時に間隔を空けて再接続する。 */
    private fun requestRemoteProbe() {
        nextRemoteProbe = Long.MAX_VALUE
        try {
            discoveryExecutor.execute { refresh(true) }
        } catch (_: RejectedExecutionException) {
            // 世代交代後の再接続は不要。
        }
    }

    @Synchronized
    internal fun readRemoteConfig(): ConfigSnapshot? {
        if (stopped()) return null
        return try {
            val preferences = remote ?: getRemotePreferences(ConfigSnapshot.GROUP).also {
                remote = it
                it.registerOnSharedPreferenceChangeListener(remoteChanges)
            }
            nextRemoteProbe = Long.MAX_VALUE
            ConfigSnapshot.remote(preferences)
        } catch (error: Throwable) {
            if (error !is RuntimeException && error !is LinkageError) throw error
            detachRemote()
            nextRemoteProbe = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            null
        }
    }

    private fun readConfig(config: ConfigSnapshot?): ConfigSnapshot {
        if (config != null) {
            if (!usingRemote) log("CONFIG_SOURCE vector")
            usingRemote = true
            detachObserver()
            detachWaitingReceiver()
            return config
        }
        usingRemote = false
        val host = checkNotNull(context)
        val resolver = host.contentResolver
        if (!companionAvailable(host)) {
            waitForCompanion(host)
            // 判定から受信登録までの間にアプリが開かれた場合は、そのまま取得を進める。
            check(companionAvailable(host)) { "Companion unavailable" }
        }
        if (observer == null) {
            val changes = object : ContentObserver(main) {
                override fun onChange(selfChange: Boolean) {
                    if (usingRemote) return
                    if (protectedMode || failed) onStatusRequest() else requestRefresh()
                }
            }
            resolver.registerContentObserver(ConfigProvider.URI, false, changes)
            observer = changes
            log("CONFIG_SOURCE provider")
        }
        detachWaitingReceiver()
        // 初回もフォールバック時も、監視を登録した後に取得した値だけを採用する。
        val client = checkNotNull(resolver.acquireUnstableContentProviderClient(ConfigProvider.URI))
        client.use {
            it.query(ConfigProvider.URI, null, null, null, null).use { cursor ->
                check(cursor != null && cursor.moveToFirst()) { "Configuration unavailable" }
                return ConfigSnapshot(
                    cursor.getInt(0) != 0,
                    if (cursor.columnCount >= 3) cursor.getInt(2) != 0 else true,
                    cursor.getLong(1),
                )
            }
        }
    }

    @Synchronized
    private fun refresh(remoteProbe: Boolean): Boolean {
        if (stopped() || context == null) return false
        return try {
            val vector = readRemoteConfig()
            if (remoteProbe && vector == null && !usingRemote && !configUnavailable && observer != null) return true
            val config = readConfig(vector)
            if (stopped()) return false
            val wasEnabled = adsEnabled
            val privateChanged = privateNoLearnEnabled != config.privateNoLearn
            val changed = configUnavailable || wasEnabled != config.enabled || privateChanged || epoch != config.epoch
            adsEnabled = config.enabled
            privateNoLearnEnabled = config.privateNoLearn
            epoch = config.epoch
            configUnavailable = false
            if (!wasEnabled && adsEnabled && profile != null) main.post(::closeVisibleSearch)
            if (installed && privateChanged) {
                main.post {
                    hotReloadGate.runOrBypass<Unit>({}) {
                        if (!stopped()) privateHooks?.synchronize(ime.get())
                    }
                }
            }
            if (installed) {
                // 設定が同じなら広告の非表示などの直近の結果を「準備完了」で上書きしない。
                if (changed) reportConfiguration(force = !remoteProbe)
                else if (!remoteProbe) statusReporter.resend()
            }
            true
        } catch (error: Throwable) {
            if (stopped()) return false
            // 一時的な設定取得失敗で保護中の入力を学習可能に戻さない。
            adsEnabled = false
            configUnavailable = true
            report("error")
            log("CONFIG_UNAVAILABLE: open Simeji Clean to retry")
            false
        }
    }

    @Synchronized
    private fun closeVisibleSearch() {
        val search = profile ?: return
        if (stopped() || !adsEnabled) return
        try {
            if (ime.get()?.currentInputEditorInfo?.packageName == "com.android.vending") {
                search.closer.invoke(search.accessor.invoke(null), search.popup)
            }
        } catch (error: Throwable) {
            log("POPUP_CLOSE_FAILED ${error.javaClass.simpleName}")
        }
    }

    private fun reportConfiguration(force: Boolean = false) =
        report(if (adsEnabled || privateNoLearnEnabled) "ready" else "off", force)

    private fun report(state: String, force: Boolean = false) {
        if (!retired && !hotReloadGate.isRetired) statusReporter.report(state, force)
    }

    private fun sendStatus(state: String): Boolean {
        val host = context ?: return false
        if (retired) return false
        log("STATE $state")
        if (!companionAvailable(host)) return false
        val data = Bundle().apply {
            putString("state", state)
            putString("build", BuildConfig.BUILD_TOKEN)
            putInt("versionCode", BuildConfig.VERSION_CODE)
        }
        return try {
            host.contentResolver.acquireUnstableContentProviderClient(ConfigProvider.URI).use { client ->
                if (client == null || retired) return false
                client.call("status", null, data)
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun companionAvailable(host: Context) = try {
        val app = host.packageManager.getApplicationInfo(BuildConfig.APPLICATION_ID, 0)
        app.enabled && app.flags and ApplicationInfo.FLAG_STOPPED == 0
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    companion object {
        private const val GUARD_PREFS = "net.ryuya_dev.simejiclean.guard"

        internal fun isEligibleTargetProcess(packageName: String, processName: String, first: Boolean, isolated: Boolean) =
            packageName == ConfigProvider.HOST &&
                ProcessGuards.isEligibleAppProcess(packageName, processName, first, false, emptySet(), isolated)

        private fun createExecutor(name: String) = ThreadPoolExecutor(
            1, 1, 10L, TimeUnit.SECONDS, LinkedBlockingQueue(),
            { task -> Thread(task, name).apply { isDaemon = true } },
        ).apply { allowCoreThreadTimeOut(true) }

        private fun cancelSafely(action: () -> Unit) {
            runCatching(action).onFailure { log("CLEANUP_FAILED ${it.javaClass.simpleName}") }
        }

        internal fun log(message: String) {
            // デタッチ後のログ出力が失敗しても解除や完了通知を続行する。
            ignoreLogFailure { ModernHook.log(message) }
            ignoreLogFailure { Log.i("SimejiClean", message) }
        }

        private inline fun ignoreLogFailure(write: () -> Unit) {
            try {
                write()
            } catch (error: Throwable) {
                if (error !is RuntimeException && error !is LinkageError) throw error
            }
        }
    }
}
