package net.ryuya_dev.simejiclean

import java.lang.reflect.Modifier
import net.ryuya_dev.simejiclean.DexPopupDiscovery.Signature
import org.jf.dexlib2.iface.ClassDef

/** 同じ引数を持つ追加と削除のうち、削除の呼び出し元が一意に示す側を除く。 */
internal object SymbolHistoryDiscovery {
    const val PREFIX = "Lcom/adamrocker/android/input/simeji/symbol/"
    val parameters = listOf("${PREFIX}SymbolWord;", "I")

    data class Evidence(val add: Signature, val callers: List<Signature>)

    fun candidates(classes: Collection<ClassDef>): List<Signature> = buildList {
        for (type in classes) {
            if (!type.type.startsWith(PREFIX)) continue
            if (type.instanceFields.none { it.type == "Landroid/util/SparseArray;" }) continue
            val methods = type.methods.filter {
                it.returnType == "V" && it.parameterTypes == parameters &&
                    !Modifier.isStatic(it.accessFlags) && it.name != "<init>"
            }
            if (methods.size == 2) addAll(methods.map(Signature::of))
        }
        check(distinct().size == size) { "Duplicate symbol classes" }
    }

    fun identify(callers: DexPopupDiscovery.Callers): Evidence {
        val add = callers.symbols.keys.groupBy { it.owner }.values.mapNotNull { pair ->
            if (pair.size == 2) pair.singleOrNull { it !in callers.deletions } else null
        }.singleOrNull() ?: error("Ambiguous symbol history")
        return Evidence(add, DexPopupDiscovery.checkedCallers(callers.symbols.getValue(add)))
    }

    fun find(classes: Collection<ClassDef>) =
        identify(DexPopupDiscovery.collectCallers(classes, null, null, candidates(classes)))
}
