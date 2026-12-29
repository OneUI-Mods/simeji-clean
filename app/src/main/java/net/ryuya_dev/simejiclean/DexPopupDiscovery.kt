package net.ryuya_dev.simejiclean

import java.lang.reflect.Modifier
import org.jf.dexlib2.iface.ClassDef
import org.jf.dexlib2.iface.Method
import org.jf.dexlib2.iface.instruction.NarrowLiteralInstruction
import org.jf.dexlib2.iface.instruction.ReferenceInstruction
import org.jf.dexlib2.iface.reference.MethodReference
import org.jf.dexlib2.iface.reference.StringReference
import org.jf.dexlib2.iface.value.IntEncodedValue

/** レイアウト、型、呼び出し関係から広告パネルと表示を拒否する判定メソッドを絞り込む。 */
internal object DexPopupDiscovery {
    data class Signature(val owner: String, val name: String, val parameters: List<String>, val returns: String) {
        companion object {
            fun of(method: MethodReference) = Signature(
                method.definingClass, method.name, method.parameterTypes.map { it.toString() }, method.returnType,
            )
        }

        fun matches(reference: MethodReference) =
            owner == reference.definingClass && name == reference.name &&
                returns == reference.returnType && parameters == reference.parameterTypes
    }

    data class Evidence(
        val popup: String, val gate: Signature, val cancelField: String,
        val closer: Signature, val accessor: Signature, val callers: List<Signature> = emptyList(),
    ) {
        fun withCallers(found: List<Signature>) = copy(callers = checkedCallers(found))
    }

    private val collections = setOf(
        "Ljava/util/Stack;", "Ljava/util/Vector;", "Ljava/util/AbstractCollection;",
        "Ljava/util/AbstractList;", "Ljava/util/List;", "Ljava/util/Collection;",
    )

    fun find(classes: Collection<ClassDef>, layout: Int): Evidence {
        val target = findTarget(classes, layout)
        return target.withCallers(collectCallers(classes, target.gate, null).search)
    }

    fun findTarget(classes: Collection<ClassDef>, layout: Int): Evidence {
        check(layout != 0) { "Advertising layout unavailable" }
        val types = HashMap<String, ClassDef>()
        val popups = mutableListOf<ClassDef>()
        val managers = mutableListOf<ClassDef>()
        for (type in classes) {
            check(types.put(type.type, type) == null) { "Duplicate DEX class" }
            var list = false
            var stack = false
            for (field in type.fields) {
                when (field.type) {
                    "Landroid/widget/ListView;" -> list = true
                    "Ljava/util/Stack;" -> stack = true
                }
            }
            if (stack) managers.add(type)
            if (list && type.methods.any { showsPopup(it, layout) }) popups.add(type)
        }
        val popup = popups.unique("advertising popup")
        val gates = mutableListOf<Pair<ClassDef, Method>>()
        for (manager in managers) {
            for (method in manager.methods) {
                if (method.returnType != "I" || method.parameterTypes.size != 1) continue
                val contract = types[method.parameterTypes.first().toString()] ?: continue
                if (!Modifier.isInterface(contract.accessFlags) || !assignable(types, popup.type, contract.type)) continue
                val strings = method.implementation?.instructions?.mapNotNull {
                    ((it as? ReferenceInstruction)?.reference as? StringReference)?.string
                } ?: continue
                if ("mPopups empty." in strings && "priority FLAG_CANCEL." in strings) gates.add(manager to method)
            }
        }
        val (manager, gate) = gates.unique("cancellation gate")
        val contract = gate.parameterTypes.first().toString()
        val cancel = manager.staticFields.filter {
            Modifier.isFinal(it.accessFlags) && it.type == "I" && (it.initialValue as? IntEncodedValue)?.value == 3
        }.unique("cancel constant")
        val accessors = mutableListOf<Signature>()
        val closers = mutableListOf<Signature>()
        for (method in manager.methods) {
            val sig = Signature.of(method)
            if (Modifier.isStatic(method.accessFlags) && sig.parameters.isEmpty() && sig.returns == manager.type) {
                accessors.add(sig)
            }
            if (sig.parameters != listOf("Ljava/lang/Class;") || sig.returns != "V") continue
            var close = false
            var remove = false
            for (instruction in method.implementation?.instructions ?: continue) {
                val ref = (instruction as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                if (ref.definingClass == contract && ref.parameterTypes.isEmpty() && ref.returnType == "V") close = true
                if (ref.definingClass in collections && ref.name == "remove") remove = true
            }
            if (close && remove) closers.add(sig)
        }
        return Evidence(
            popup.type, Signature.of(gate), cancel.name,
            closers.unique("popup closer"), accessors.unique("manager accessor"),
        )
    }

    private fun showsPopup(method: Method, layout: Int): Boolean {
        if (method.returnType != "Z" || method.parameterTypes.isNotEmpty()) return false
        var resource = false
        var inflate = false
        var show = false
        for (instruction in method.implementation?.instructions ?: return false) {
            if (instruction is NarrowLiteralInstruction && instruction.narrowLiteral == layout) resource = true
            val ref = (instruction as? ReferenceInstruction)?.reference as? MethodReference ?: continue
            if (ref.definingClass == "Landroid/view/LayoutInflater;" && ref.name == "inflate") inflate = true
            if (ref.name == "showAtLocation" && ref.returnType == "V" &&
                ref.parameterTypes == listOf("Landroid/view/View;", "I", "I", "I")
            ) show = true
        }
        return resource && inflate && show
    }

    data class Callers(
        val search: List<Signature>, val campaign: List<Signature>,
        val symbols: Map<Signature, List<Signature>>, val deletions: Set<Signature>,
    )

    /** 広告と記号履歴の呼び出し元を一度の走査で集める。上限超過は33件目で判別できる。 */
    fun collectCallers(
        classes: Collection<ClassDef>, gate: Signature?, filter: Signature?,
        symbols: List<Signature> = emptyList(),
    ): Callers {
        val targets = (listOfNotNull(gate, filter) + symbols).groupBy { it.owner }
        val callers = mutableMapOf<Signature, MutableSet<Signature>>()
        val deletions = mutableSetOf<Signature>()
        if (targets.isNotEmpty()) for (type in classes) {
            var key = false
            var action = false
            val calledSymbols = mutableSetOf<Signature>()
            val directDeletions = mutableSetOf<Signature>()
            val methodCalls = mutableSetOf<Signature>()
            for (method in type.methods) {
                var methodKey = false
                var methodAction = false
                methodCalls.clear()
                for (instruction in method.implementation?.instructions ?: continue) {
                    when (val ref = (instruction as? ReferenceInstruction)?.reference) {
                        is StringReference -> if (symbols.isNotEmpty()) {
                            when (ref.string) {
                                "key_keyboard_symbol_clear_history" -> methodKey = true
                                "clear_history" -> methodAction = true
                            }
                        }
                        is MethodReference -> {
                            val candidates = targets[ref.definingClass] ?: continue
                            val target = candidates.firstOrNull { it.matches(ref) } ?: continue
                            val found = callers.getOrPut(target) { linkedSetOf() }
                            if (found.size <= 32) found.add(Signature.of(method))
                            if (target in symbols) methodCalls.add(target)
                        }
                    }
                }
                key = key || methodKey
                action = action || methodAction
                if (methodCalls.isNotEmpty()) {
                    calledSymbols.addAll(methodCalls)
                    if (methodKey && methodAction) directDeletions.addAll(methodCalls)
                }
            }
            // 同じリスナーの別メソッドが追加も呼ぶ版では、両文字列が揃うメソッドを優先する。
            if (key && action) deletions.addAll(directDeletions.ifEmpty { calledSymbols })
        }
        fun found(target: Signature?) = callers[target].orEmpty().toList()
        return Callers(found(gate), found(filter), symbols.associateWith(::found), deletions)
    }

    fun checkedCallers(callers: List<Signature>): List<Signature> {
        check(callers.size in 1..32) { "Ambiguous callers" }
        return callers
    }

    private fun assignable(types: Map<String, ClassDef>, child: String, target: String): Boolean {
        val seen = mutableSetOf<String>()
        val pending = ArrayDeque<String>()
        pending.add(child)
        while (pending.isNotEmpty() && seen.size <= 128) {
            val current = pending.removeFirst()
            if (current == target) return true
            if (!seen.add(current)) continue
            val type = types[current] ?: continue
            type.superclass?.let(pending::add)
            pending.addAll(type.interfaces)
        }
        return false
    }

    private fun <T> List<T>.unique(label: String): T =
        singleOrNull() ?: error("$label candidates=$size")
}
