package net.ryuya_dev.simejiclean

import android.annotation.SuppressLint
import android.content.SharedPreferences
import android.inputmethodservice.InputMethodService
import android.os.Process
import android.os.UserHandle
import android.view.inputmethod.EditorInfo
import dev.ryuya.xposedkit.HookTransaction
import io.github.libxposed.api.XposedInterface.Hooker
import java.lang.ref.WeakReference
import java.lang.reflect.Executable
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 入力の進行や変換結果には触れず、記録と外部送信を行う処理だけを制御する。 */
internal class PrivateLearningHooks(
    private val serviceClass: Class<*>,
    private val loader: ClassLoader,
    private val enabled: () -> Boolean,
    private val remember: (InputMethodService) -> Unit,
) {
    private companion object {
        const val WNN = "jp.co.omronsoft.openwnn"
        const val ENGINE = "jp.baidu.ime.engine"
        const val DICTIONARY = "com.baidu.simeji.dictionary.engine.SimejiDictionary"
        const val CLOUD = "jp.baidu.simejicore.cloudinput.CloudInputExecutor"
        const val LOG = "jp.baidu.simeji.WordLogManager"
        const val VOICE = "jp.baidu.simeji.speech.dictionary.VoiceDictionaryLearnManager"
        const val TRANSFORMER = "jp.simeji.simejicore.transformer.TransformerReorderManager"
        val bool = Boolean::class.java
        val string = String::class.java
        val strings = Array<String>::class.java
        val targetUser = resolveTargetUser()

        // Vector のホストで参照できる場合だけ使う補助情報。非公開 API が制限されても
        // 公開 API のバインド先 UID と IME フラグによる判定を継続する。
        @SuppressLint("BlockedPrivateApi")
        private fun resolveTargetUser() = runCatching {
            EditorInfo::class.java.getDeclaredField("targetInputMethodUser").apply { isAccessible = true }
        }.getOrNull()
    }

    private fun type(name: String) = Class.forName(name, false, loader)
    private val keyboard = type("$WNN.OpenWnnJAJP")
    private val word = type("$WNN.WnnWord")
    private val japanese = type("$WNN.JAJP.OpenWnnEngineJAJP")
    private val english = type("$WNN.EN.OpenWnnEngineEN")
    private val engine = type("$ENGINE.BaiduImeEngine")
    private val candidate = type("$ENGINE.LearnCandidate")
    private val previous = type("$ENGINE.PreWordsHelper")
    private val learningField = keyboard.getDeclaredField("mEnableLearning").apply { isAccessible = true }
    private val refreshEnvironment = engine.getDeclaredMethod("setEnvironment").apply { isAccessible = true }
    private val clearWords = previous.getDeclaredMethod("clearWords").apply { isAccessible = true }
    private val session = PrivateInputSession()
    private var owner = WeakReference<InputMethodService>(null)
    private var nativeRefreshPending = false
    private val cleaners = mutableListOf<Pair<String, (InputMethodService) -> Unit>>()
    val originalLearning get() = session.originalLearning

    private inline fun attempt(label: String, action: () -> Unit) {
        try {
            action()
        } catch (error: Throwable) {
            // ログには入力内容や例外メッセージを含めない。
            HookEntry.log("PRIVATE_UNAVAILABLE $label ${error.javaClass.simpleName}")
        }
    }

    private inner class Environment(private val service: InputMethodService) : PrivateInputSession.Environment {
        override var learning: Boolean
            get() = learningField.getBoolean(service)
            set(value) = learningField.setBoolean(service, value)

        override fun clearHistory() {
            attempt("clearWords") { clearWords.invoke(null) }
            for ((label, clean) in cleaners) attempt(label) { clean(service) }
        }

        override fun refreshNative() {
            // バインド直後は入力欄が未設定で、引数なしの再設定が何もしない場合がある。
            nativeRefreshPending = true
            attempt("setEnvironment") {
                refreshEnvironment.invoke(null)
                nativeRefreshPending = service.currentInputEditorInfo == null
            }
        }
    }

    private fun shouldSuppress(service: InputMethodService, editor: EditorInfo?): Boolean {
        if (!enabled()) return false
        val bindingUid = runCatching { service.currentInputBinding?.uid }.getOrNull()
        val target = editor?.let { runCatching { targetUser?.get(it) as? UserHandle }.getOrNull() }
        val primary = runCatching { UserHandle.getUserHandleForUid(0) }.getOrNull()
        val secondaryTarget = target != null && ((primary != null && target != primary) || target.hashCode() != 0)
        val secondaryBinding = bindingUid != null && bindingUid > 0 && primary != null &&
            runCatching { UserHandle.getUserHandleForUid(bindingUid) != primary }.getOrDefault(false)
        return PrivateInputPolicy.shouldSuppressLearning(
            true, Process.myUid(), bindingUid, editor?.imeOptions, secondaryTarget, secondaryBinding,
        )
    }

    private fun update(service: InputMethodService, editor: EditorInfo?, forceNative: Boolean = false) {
        if (owner.get() !== service) {
            owner.get()?.let { session.finish(Environment(it), viewOnly = false) }
            session.inherit(null)
            owner = WeakReference(service)
        }
        remember(service)
        val retry = nativeRefreshPending && editor != null
        session.update(Environment(service), shouldSuppress(service, editor), forceNative || retry)
    }

    /** 初回探索完了、設定変更、ホット更新からの復帰はいずれもメインスレッドで行う。 */
    fun synchronize(service: InputMethodService?, inherited: Boolean? = null) {
        if (service == null || !serviceClass.isInstance(service)) return
        attempt("synchronize") {
            if (inherited != null) {
                owner = WeakReference(service)
                session.inherit(inherited)
            }
            update(service, service.currentInputEditorInfo, forceNative = true)
        }
    }

    private fun lifecycle(name: String) = Hooker { chain ->
        val service = chain.thisObject as? InputMethodService
        if (service == null || !serviceClass.isInstance(service)) return@Hooker chain.proceed()
        val start = name == "onStartInput" || name == "onStartInputView"
        val editor = if (start) chain.getArg(0) as? EditorInfo else null
        if (start) attempt(name) { update(service, editor) }
        try {
            chain.proceed()
        } finally {
            attempt(name) {
                when (name) {
                    "onBindInput" -> update(service, service.currentInputEditorInfo)
                    "onStartInput", "onStartInputView" -> update(service, editor)
                    "fitInputType" -> session.enforce(Environment(service), afterFit = true)
                    else -> if (owner.get() === service) {
                        session.finish(Environment(service), viewOnly = name == "onFinishInputView")
                    }
                }
            }
        }
    }

    private val actions = PrivateHookActions { session.suppressActive }

    /** 登録用の参照をフック本体に保持しない。 */
    private class Registration(
        val method: Method, val hook: Hooker, val owners: List<Class<*>>, val callers: List<Executable> = emptyList(),
    ) {
        fun prepare(deoptimizer: ModernHook.Deoptimizer) {
            method.isAccessible = true
            deoptimizer.prepare(method, callers, *owners.toTypedArray())
        }

        fun install(transaction: HookTransaction) {
            transaction.addHook(ModernHook.aroundMethod(method, around = hook))
        }
    }

    private fun binding(
        owner: Class<*>, name: String, hook: Hooker, vararg parameters: Class<*>,
        returns: Class<*> = Void.TYPE,
    ): Registration {
        val method = owner.getDeclaredMethod(name, *parameters)
        check(method.returnType == returns) { "Unexpected return type: $name" }
        val owners = buildList {
            addAll(listOf(owner, keyboard, japanese, english, serviceClass))
            // 直接の呼び出し元が変換器の基底クラスや別スレッドのハンドラにある場合も対象にする。
            fun include(className: String) = attempt(className) { add(type(className)) }
            when {
                name == "doLearn" -> owner.superclass?.takeUnless { it == Any::class.java }?.let(::add)
                owner == previous || name == "learnSentence" -> include("$WNN.OpenWnnJAJP\$OpenWnnJAJPHandler")
                owner.name == DICTIONARY -> {
                    include("$WNN.other.OpenWnnEngineIN")
                    include("$WNN.other.OpenWnnEngineKO")
                }
                owner.name == VOICE -> include("jp.baidu.simeji.speech.AiVoiceResultConsumeTracker")
                owner.name == TRANSFORMER -> include("jp.baidu.simeji.router.MethodRouterImpl")
            }
        }
        return Registration(method, hook, owners)
    }

    fun install(
        transaction: HookTransaction, deoptimizer: ModernHook.Deoptimizer, symbols: PopupDiscovery.SymbolProfile?,
    ) {
        check(keyboard.isAssignableFrom(serviceClass) && learningField.type == bool)
        check(Modifier.isStatic(refreshEnvironment.modifiers) && Modifier.isStatic(clearWords.modifiers))
        val core = buildList {
            fun event(name: String, vararg parameters: Class<*>) {
                val method = serviceClass.getMethod(name, *parameters)
                add(Registration(method, lifecycle(name), listOf(serviceClass, keyboard)))
            }
            event("onBindInput")
            event("onStartInput", EditorInfo::class.java, bool)
            event("onStartInputView", EditorInfo::class.java, bool)
            event("onFinishInputView", bool)
            event("onFinishInput")
            event("onUnbindInput")
            add(binding(keyboard, "fitInputType", lifecycle("fitInputType"), SharedPreferences::class.java, EditorInfo::class.java))
            add(binding(engine, "setEnvironment", actions.environment, string, bool, bool, Long::class.java, returns = bool))
            // learnWord は確定用の単語を返すため、その下の学習処理を止める。
            add(binding(engine, "learn", actions.learningError, candidate, candidate, bool, string, returns = Int::class.java))
            for (converter in listOf(japanese, english)) {
                add(binding(converter, "doLearn", actions.reject, word, bool, bool, returns = bool))
            }
            add(binding(japanese, "learnSentence", actions.skip, word))
            add(binding(previous, "add", actions.skip, string))
            add(binding(keyboard, "addPreWord", actions.skip, string))
            add(binding(keyboard, "afterComplaintWord", actions.skip, word, bool))
            add(binding(keyboard, "complaintWord", actions.skip, word))
        }
        core.forEach { it.prepare(deoptimizer) }
        core.forEach { it.install(transaction) }

        fun optional(name: String, resolve: () -> Registration) = attempt(name) {
            val registration = resolve()
            registration.prepare(deoptimizer)
            registration.install(transaction)
        }
        // 日本語・英語の学習メッセージが通常入力への復帰後に処理されるのを防ぐ。
        // 中国語などの変換器では、次の入力に必要な直前語の処理をそのまま通す。
        for (name in listOf("learnAsyn", "learnNoSetPre", "learnSentence")) {
            optional(name) {
                val converter = type("$WNN.OpenWnn").getDeclaredField("mConverter").apply { isAccessible = true }
                val enqueue = actions.skipQueuedLearning { receiver ->
                    val current = converter.get(receiver)
                    japanese.isInstance(current) || english.isInstance(current)
                }
                if (name == "learnAsyn") binding(keyboard, name, enqueue, word, bool)
                else binding(keyboard, name, enqueue, word)
            }
        }
        optional("onSelect") {
            binding(type(DICTIONARY), "onSelect", actions.select, strings, strings, strings, bool)
        }
        optional("pushHistory") { binding(type(DICTIONARY), "pushHistory", actions.skip, CharSequence::class.java) }
        optional("flushLearn") { binding(type(DICTIONARY), "flushLearn", actions.reject, returns = bool) }
        optional("addTask") { binding(type(CLOUD), "addTask", actions.skip, string, bool, bool) }
        optional("log") { binding(type(LOG), "log", actions.skip, word, string, bool) }
        optional("onCommitted") { binding(type(VOICE), "onCommitted", actions.skip, string, string, string, string) }
        optional("onConsumed") { binding(type(VOICE), "onConsumed", actions.skip, string, string, bool) }
        optional("requestTransformerReorder") { binding(type(TRANSFORMER), "requestTransformerReorder", actions.skip) }
        if (symbols != null) optional("symbolHistory") {
            Registration(symbols.add, actions.skip, listOf(symbols.add.declaringClass), symbols.callers)
        }
        prepareCleaners()
    }

    private fun prepareCleaners() {
        fun converter(fieldName: String, methodName: String) {
            val label = "$fieldName.$methodName"
            attempt(label) {
                val field = keyboard.getDeclaredField(fieldName).apply { isAccessible = true }
                val method = field.type.getMethod(methodName)
                cleaners.add(label to { service -> field.get(service)?.let { method.invoke(it) } })
            }
        }
        for (language in listOf("JAJP", "EN", "CN", "KO", "IN")) {
            converter("mConverter$language", "clearPreviousWord")
        }
        converter("mConverterJAJP", "clearPreviousContextWord")
        // 中国語の commitWord は次のピンインを返すので、終了時に一時履歴だけを消す。
        converter("mConverterCN", "clearHistory")
        converter("mConverterCN", "breakSequence")
        attempt("mPrevCommitText") {
            val field = keyboard.getDeclaredField("mPrevCommitText").apply { isAccessible = true }
            cleaners.add("mPrevCommitText" to { service -> (field.get(service) as? StringBuilder)?.setLength(0) })
        }
        for ((name, getter) in listOf(CLOUD to "getInstance", TRANSFORMER to "getsInstance")) {
            attempt(name) {
                val target = type(name)
                val instance = target.getMethod(getter)
                val release = target.getMethod("release")
                cleaners.add(name to { _ -> instance.invoke(null)?.let { release.invoke(it) } })
            }
        }
        attempt("onKeyboardSessionChanged") {
            val changed = type(VOICE).getMethod("onKeyboardSessionChanged")
            cleaners.add("onKeyboardSessionChanged" to { _ -> changed.invoke(null) })
        }
    }
}
