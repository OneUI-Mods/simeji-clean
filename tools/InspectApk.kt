package net.ryuya_dev.simejiclean

import java.io.File
import org.jf.dexlib2.DexFileFactory
import org.jf.dexlib2.Opcodes
import org.jf.dexlib2.iface.ClassDef

/** 広告レイアウトのリソース ID と APK のパスを指定してオフラインで解析する。 */
object InspectApk {
    @JvmStatic
    fun main(args: Array<String>) {
        require(args.size >= 2) { "Usage: InspectApk layout-resource-id apk [split-apk ...]" }
        val types = buildList<ClassDef> {
            for (path in args.drop(1)) {
                val container = DexFileFactory.loadDexContainer(File(path), Opcodes.getDefault())
                for (entry in container.dexEntryNames) addAll(checkNotNull(container.getEntry(entry)).dexFile.classes)
            }
        }
        val start = System.nanoTime()
        val search = DexPopupDiscovery.findTarget(types, Integer.decode(args[0]))
        val symbols = SymbolHistoryDiscovery.candidates(types)
        val callers = DexPopupDiscovery.collectCallers(types, search.gate, null, symbols)
        println(search.withCallers(callers.search))
        println(runCatching { SymbolHistoryDiscovery.identify(callers) })
        println("Discovery took ${(System.nanoTime() - start) / 1_000_000} ms; classes=${types.size}")
    }
}
