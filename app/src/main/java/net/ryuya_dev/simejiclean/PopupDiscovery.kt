package net.ryuya_dev.simejiclean

import android.content.Context
import android.content.DialogInterface
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.os.Build
import android.util.SparseArray
import android.widget.PopupWindow
import java.io.File
import java.lang.reflect.Executable
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import net.ryuya_dev.simejiclean.DexPopupDiscovery.Signature
import org.jf.dexlib2.Opcodes
import org.jf.dexlib2.dexbacked.DexBackedDexFile
import org.jf.dexlib2.iface.ClassDef
import org.json.JSONArray
import org.json.JSONObject

/** APK・モジュール版・OS フィンガープリント連動の探索キャッシュ。 */
internal object PopupDiscovery {
    private const val SCHEMA_VERSION = 4
    private const val PREFS_NAME = "net.ryuya_dev.simejiclean.discovery"
    private val dexName = Regex("classes(?:[2-9]|[1-9][0-9]+)?\\.dex")

    data class Profile(
        val popup: Class<*>, val gate: Method, val closer: Method, val accessor: Method,
        val cancel: Int, val callers: List<Executable>,
    )

    data class CampaignProfile(val filter: Method, val trigger: Field, val callers: List<Executable>) {
        fun isKeyboardCampaign(popup: Any?) = popup?.javaClass == filter.declaringClass &&
            trigger.getInt(popup) == CampaignPopupDiscovery.KEYBOARD
    }

    data class SymbolProfile(val add: Method, val callers: List<Executable>)
    data class Bindings(val search: Profile?, val campaign: CampaignProfile?, val symbols: SymbolProfile? = null)
    data class DexApk(val zip: ZipFile, val entries: List<ZipEntry>)
    data class TargetInputs(
        val searchLayout: Int, val campaignLayout: Int, val apks: List<DexApk>, val key: String,
    ) : AutoCloseable {
        override fun close() {
            for (apk in apks) runCatching { apk.zip.close() }.onFailure { HookEntry.log("DISCOVERY_CLOSE_FAILED") }
        }
    }

    /** ZIP の列挙からキャッシュ復元・再探索まですべて探索スレッドで行う。 */
    fun load(context: Context, loader: ClassLoader, app: ApplicationInfo): Bindings {
        val resources = context.resources
        val inputs = inspect(
            BuildConfig.VERSION_CODE, Build.FINGERPRINT, listOf(app.sourceDir) + app.splitSourceDirs.orEmpty(),
            resources.getIdentifier("layout_sug_view_container", "layout", app.packageName),
            resources.getIdentifier("dialog_by_operate", "layout", app.packageName),
        )
        return inputs.use {
            val cache = context.createDeviceProtectedStorageContext().getSharedPreferences(PREFS_NAME, 0)
            loadCached(cache, loader, it) ?: discoverAndCache(cache, loader, it)
        }
    }

    private fun loadCached(cache: SharedPreferences, loader: ClassLoader, inputs: TargetInputs): Bindings? {
        if (inputs.key != cache.getString("key", "")) return null
        return try {
            val evidence = JSONObject(cache.getString("evidence", "").orEmpty())
            val search = evidence.optJSONObject("search")?.run {
                resolve(DexPopupDiscovery.Evidence(
                    getString("popup"), signature("gate"), getString("cancel"),
                    signature("closer"), signature("accessor"), callers(),
                ), loader)
            }
            val campaign = evidence.optJSONObject("campaign")?.run {
                resolveCampaign(CampaignPopupDiscovery.Evidence(signature("filter"), getString("trigger"), callers()), loader)
            }
            val symbols = evidence.optJSONObject("symbols")?.run {
                resolveSymbols(SymbolHistoryDiscovery.Evidence(signature("add"), callers()), loader)
            }
            check(search != null || campaign != null || symbols != null)
            HookEntry.log("DISCOVERY_CACHE_HIT")
            Bindings(search, campaign, symbols)
        } catch (_: Exception) {
            rejectCache(cache)
        } catch (_: LinkageError) {
            rejectCache(cache)
        }
    }

    private fun rejectCache(cache: SharedPreferences): Bindings? {
        cache.edit().clear().commit()
        HookEntry.log("DISCOVERY_CACHE_REJECTED")
        return null
    }

    private fun discoverAndCache(cache: SharedPreferences, loader: ClassLoader, inputs: TargetInputs): Bindings {
        val classes = mutableListOf<ClassDef>()
        for (apk in inputs.apks) {
            for (entry in apk.entries) {
                apk.zip.getInputStream(entry).buffered().use {
                    classes.addAll(DexBackedDexFile.fromInputStream(Opcodes.getDefault(), it).classes)
                }
            }
        }
        val gate = optional("search") { DexPopupDiscovery.findTarget(classes, inputs.searchLayout) }
        val filter = optional("campaign") { CampaignPopupDiscovery.findTarget(classes, inputs.campaignLayout) }
        val candidates = optional("symbols") { SymbolHistoryDiscovery.candidates(classes) }.orEmpty()
        val callers = DexPopupDiscovery.collectCallers(classes, gate?.gate, filter?.filter, candidates)
        val evidence = JSONObject()
        val search = optional("search") {
            val target = gate?.withCallers(callers.search) ?: return@optional null
            resolve(target, loader).also {
                evidence.put("search", encodeCallers(target.callers)
                    .put("popup", target.popup).put("gate", target.gate.encode()).put("cancel", target.cancelField)
                    .put("closer", target.closer.encode()).put("accessor", target.accessor.encode()))
            }
        }
        val campaign = optional("campaign") {
            val target = filter?.withCallers(callers.campaign) ?: return@optional null
            resolveCampaign(target, loader).also {
                evidence.put("campaign", encodeCallers(target.callers)
                    .put("filter", target.filter.encode()).put("trigger", target.trigger))
            }
        }
        val symbols = optional("symbols") {
            val target = SymbolHistoryDiscovery.identify(callers)
            resolveSymbols(target, loader).also {
                evidence.put("symbols", encodeCallers(target.callers).put("add", target.add.encode()))
            }
        }
        if (evidence.length() > 0) {
            cache.edit().putString("key", inputs.key).putString("evidence", evidence.toString()).commit()
        }
        HookEntry.log("DISCOVERY_FOUND search=${search != null} campaign=${campaign != null} symbols=${symbols != null}")
        return Bindings(search, campaign, symbols)
    }

    private inline fun <T> optional(name: String, action: () -> T): T? = try {
        action()
    } catch (error: Throwable) {
        if (error !is Exception && error !is LinkageError) throw error
        HookEntry.log("POPUP_UNAVAILABLE $name ${error.javaClass.simpleName}")
        null
    }

    fun inspect(
        moduleVersionCode: Int, fingerprint: String?, apks: List<String>, searchLayout: Int, campaignLayout: Int,
    ): TargetInputs {
        val metadata = StringBuilder("schema=$SCHEMA_VERSION;mod=$moduleVersionCode;fp=${fingerprint.orEmpty()}")
            .append(";search=$searchLayout;campaign=$campaignLayout")
        val sources = mutableListOf<DexApk>()
        try {
            for (path in apks) {
                val file = File(path)
                metadata.append("\n$path:${file.length()}:${file.lastModified()}")
                val zip = ZipFile(file)
                var retained = false
                try {
                    val entries = zip.entries().asSequence().filter { dexName.matches(it.name) }.sortedBy { it.name }.toList()
                    if (entries.isEmpty()) continue
                    for (entry in entries) metadata.append(":${entry.name}:${entry.crc}:${entry.size}")
                    // キャッシュミス時も同じ ZIP とエントリを使い、再列挙しない。
                    sources.add(DexApk(zip, entries))
                    retained = true
                } finally {
                    if (!retained) zip.close()
                }
            }
            val digest = MessageDigest.getInstance("SHA-256").digest(metadata.toString().toByteArray())
            return TargetInputs(searchLayout, campaignLayout, sources, Base64.getEncoder().encodeToString(digest))
        } catch (error: Throwable) {
            TargetInputs(searchLayout, campaignLayout, sources, "").close()
            throw error
        }
    }

    private fun resolve(evidence: DexPopupDiscovery.Evidence, loader: ClassLoader): Profile {
        val popup = type(evidence.popup, loader)
        val gate = executable(evidence.gate, loader) as Method
        val closer = executable(evidence.closer, loader) as Method
        val accessor = executable(evidence.accessor, loader) as Method
        val contract = gate.parameterTypes.single()
        check(gate.returnType == Integer.TYPE && contract.isInterface && contract.isAssignableFrom(popup))
        check(popup.declaredFields.any { PopupWindow::class.java.isAssignableFrom(it.type) })
        check(closer.parameterTypes.single() == Class::class.java && closer.returnType == Void.TYPE)
        check(Modifier.isStatic(accessor.modifiers) && accessor.parameterCount == 0)
        check(accessor.returnType == gate.declaringClass && closer.declaringClass == gate.declaringClass)
        checkConstant(gate.declaringClass, evidence.cancelField, 3)
        return Profile(popup, gate, closer, accessor, 3, resolveCallers(evidence.callers, loader))
    }

    private fun checkConstant(owner: Class<*>, name: String, value: Int) {
        val field = owner.getDeclaredField(name).apply { isAccessible = true }
        check(field.type == Integer.TYPE && Modifier.isStatic(field.modifiers) && Modifier.isFinal(field.modifiers))
        check(field.getInt(null) == value)
    }

    private fun resolveCampaign(evidence: CampaignPopupDiscovery.Evidence, loader: ClassLoader): CampaignProfile {
        val filter = executable(evidence.filter, loader) as Method
        val popup = filter.declaringClass
        check(filter.returnType == Boolean::class.java && filter.parameterCount == 0 && !Modifier.isStatic(filter.modifiers))
        check(DialogInterface.OnCancelListener::class.java.isAssignableFrom(popup))
        val trigger = popup.getDeclaredField(evidence.trigger).apply { isAccessible = true }
        check(trigger.type == Integer.TYPE && !Modifier.isStatic(trigger.modifiers))
        checkConstant(popup, CampaignPopupDiscovery.KEYBOARD_CONSTANT, CampaignPopupDiscovery.KEYBOARD)
        return CampaignProfile(filter, trigger, resolveCallers(evidence.callers, loader))
    }

    private fun resolveSymbols(evidence: SymbolHistoryDiscovery.Evidence, loader: ClassLoader): SymbolProfile {
        val signature = evidence.add
        check(signature.owner.startsWith(SymbolHistoryDiscovery.PREFIX))
        check(signature.parameters == SymbolHistoryDiscovery.parameters && signature.returns == "V")
        val method = executable(signature, loader) as Method
        check(!Modifier.isStatic(method.modifiers))
        val owner = method.declaringClass
        check(owner.declaredFields.any { it.type == SparseArray::class.java && !Modifier.isStatic(it.modifiers) })
        check(owner.declaredMethods.count {
            !Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE &&
                it.parameterTypes.contentEquals(method.parameterTypes)
        } == 2)
        return SymbolProfile(method, resolveCallers(evidence.callers, loader))
    }

    private fun resolveCallers(callers: List<Signature>, loader: ClassLoader) =
        DexPopupDiscovery.checkedCallers(callers).map { executable(it, loader) }

    private fun executable(sig: Signature, loader: ClassLoader): Executable {
        val owner = type(sig.owner, loader)
        val params = sig.parameters.map { type(it, loader) }.toTypedArray()
        val result = if (sig.name == "<init>") owner.getDeclaredConstructor(*params)
        else owner.getDeclaredMethod(sig.name, *params).also { check(it.returnType == type(sig.returns, loader)) }
        result.isAccessible = true
        return result
    }

    private fun type(descriptor: String, loader: ClassLoader): Class<*> = when (descriptor) {
        "V" -> Void.TYPE
        "Z" -> Boolean::class.java
        "B" -> Byte::class.java
        "C" -> Char::class.java
        "S" -> Short::class.java
        "I" -> Int::class.java
        "J" -> Long::class.java
        "F" -> Float::class.java
        "D" -> Double::class.java
        else -> Class.forName(descriptor.removeSurrounding("L", ";").replace('/', '.'), false, loader)
    }

    private fun Signature.encode() = JSONObject().put("owner", owner).put("name", name)
        .put("parameters", JSONArray(parameters)).put("returns", returns)

    private fun JSONObject.signature(name: String) = getJSONObject(name).decode()

    private fun JSONObject.decode(): Signature {
        val array = getJSONArray("parameters")
        return Signature(getString("owner"), getString("name"), List(array.length(), array::getString), getString("returns"))
    }

    private fun encodeCallers(callers: List<Signature>) = JSONObject().put("callers", JSONArray(callers.map { it.encode() }))

    private fun JSONObject.callers(): List<Signature> {
        val array = getJSONArray("callers")
        return List(array.length()) { array.getJSONObject(it).decode() }
    }
}
