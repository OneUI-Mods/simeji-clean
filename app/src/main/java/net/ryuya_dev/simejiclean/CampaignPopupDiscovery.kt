package net.ryuya_dev.simejiclean

import java.lang.reflect.Modifier
import net.ryuya_dev.simejiclean.DexPopupDiscovery.Signature
import org.jf.dexlib2.Opcode
import org.jf.dexlib2.iface.ClassDef
import org.jf.dexlib2.iface.Method
import org.jf.dexlib2.iface.instruction.NarrowLiteralInstruction
import org.jf.dexlib2.iface.instruction.ReferenceInstruction
import org.jf.dexlib2.iface.reference.FieldReference
import org.jf.dexlib2.iface.reference.MethodReference
import org.jf.dexlib2.iface.value.IntEncodedValue

internal object CampaignPopupDiscovery {
    private const val DIALOG = "Landroid/app/Dialog;"
    private const val CANCEL_LISTENER = "Landroid/content/DialogInterface\$OnCancelListener;"
    const val KEYBOARD_CONSTANT = "CONDITION_KBD"
    const val KEYBOARD = 1

    data class Evidence(val filter: Signature, val trigger: String, val callers: List<Signature> = emptyList()) {
        fun withCallers(found: List<Signature>) = copy(callers = DexPopupDiscovery.checkedCallers(found))
    }

    fun find(classes: Collection<ClassDef>, layout: Int): Evidence {
        val target = findTarget(classes, layout)
        return target.withCallers(DexPopupDiscovery.collectCallers(classes, null, target.filter).campaign)
    }

    fun findTarget(classes: Collection<ClassDef>, layout: Int): Evidence {
        check(layout != 0) { "Campaign popup layout unavailable" }
        val candidates = mutableListOf<Evidence>()
        for (type in classes) {
            if (CANCEL_LISTENER !in type.interfaces) continue
            val keyboard = type.staticFields.any {
                it.name == KEYBOARD_CONSTANT && it.type == "I" && Modifier.isFinal(it.accessFlags) &&
                    (it.initialValue as? IntEncodedValue)?.value == KEYBOARD
            }
            if (!keyboard) continue
            var campaignDialog = false
            val filters = mutableListOf<Evidence>()
            for (method in type.methods) {
                if (method.parameterTypes.isNotEmpty() || Modifier.isStatic(method.accessFlags)) continue
                when (method.returnType) {
                    DIALOG -> if (inflatesCampaign(method, layout)) campaignDialog = true
                    "Z" -> triggerField(method, type.type)?.let { filters.add(Evidence(Signature.of(method), it)) }
                }
            }
            if (campaignDialog) candidates.addAll(filters)
        }
        return candidates.singleOrNull() ?: error("Campaign popup candidates=${candidates.size}")
    }

    private fun inflatesCampaign(method: Method, layout: Int): Boolean {
        val inflater = Signature("Landroid/view/LayoutInflater;", "inflate", listOf("I", "Landroid/view/ViewGroup;"), "Landroid/view/View;")
        val content = Signature(DIALOG, "setContentView", listOf("Landroid/view/View;"), "V")
        var resource = false
        var inflate = false
        var attach = false
        for (instruction in method.implementation?.instructions ?: return false) {
            if (instruction is NarrowLiteralInstruction && instruction.narrowLiteral == layout) resource = true
            val ref = (instruction as? ReferenceInstruction)?.reference as? MethodReference ?: continue
            if (inflater.matches(ref)) inflate = true
            if (content.matches(ref)) attach = true
        }
        return resource && inflate && attach
    }

    private fun triggerField(method: Method, owner: String): String? {
        val fields = mutableSetOf<String>()
        var testsTrigger = false
        for (instruction in method.implementation?.instructions ?: return null) {
            when (val ref = (instruction as? ReferenceInstruction)?.reference) {
                is FieldReference -> if (instruction.opcode == Opcode.IGET && ref.definingClass == owner && ref.type == "I") {
                    fields.add(ref.name)
                }
                is MethodReference -> if (ref.definingClass == owner && ref.parameterTypes == listOf("I") && ref.returnType == "Z") {
                    testsTrigger = true
                }
            }
        }
        return fields.singleOrNull()?.takeIf { testsTrigger }
    }
}
