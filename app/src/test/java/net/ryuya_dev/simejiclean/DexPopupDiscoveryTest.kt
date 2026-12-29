package net.ryuya_dev.simejiclean

import java.lang.reflect.Modifier
import net.ryuya_dev.simejiclean.DexPopupDiscovery.Signature
import org.jf.dexlib2.Opcode
import org.jf.dexlib2.iface.ClassDef
import org.jf.dexlib2.iface.instruction.Instruction
import org.jf.dexlib2.immutable.instruction.ImmutableInstruction22c
import org.jf.dexlib2.immutable.instruction.ImmutableInstruction31i
import org.jf.dexlib2.immutable.reference.ImmutableFieldReference
import org.junit.Assert.*
import org.junit.Test

class DexPopupDiscoveryTest {
    private companion object {
        const val LAYOUT = 0x7f0d1234
        const val CONTRACT = "Lobfuscated/c;"
        const val POPUP = "Lobfuscated/p;"
        const val MANAGER = "Lobfuscated/m;"
        const val CALLER = "Lobfuscated/e;"
    }

    private fun inflate(layout: Int) = mutableListOf<Instruction>(
        ImmutableInstruction31i(Opcode.CONST, 0, layout),
        call("Landroid/view/LayoutInflater;", "inflate", listOf("I", "Landroid/view/ViewGroup;"), "Landroid/view/View;"),
    )

    private fun popup(name: String, layout: Int, window: Boolean): ClassDef {
        val code = inflate(layout)
        if (window) code.add(call("Lrenamed/window;", "showAtLocation", listOf("Landroid/view/View;", "I", "I", "I"), "V"))
        return type(
            name, interfaces = listOf(CONTRACT),
            fields = listOf(field(name, "renamedList", "Landroid/widget/ListView;")),
            methods = listOf(method(name, "renamedShow", emptyList(), "Z", Modifier.PUBLIC, *code.toTypedArray())),
        )
    }

    private fun manager(marker: Boolean, extraCloser: Boolean): ClassDef {
        fun close(name: String, collection: String) = method(
            MANAGER, name, listOf("Ljava/lang/Class;"), "V", Modifier.PUBLIC,
            call(CONTRACT, "renamedCloseWindow", emptyList(), "V"),
            call(collection, "remove", listOf("Ljava/lang/Object;"), "Z"),
        )
        val methods = mutableListOf(
            method(
                MANAGER, "renamedGate", listOf(CONTRACT), "I", Modifier.PUBLIC,
                text("mPopups empty."), text(if (marker) "priority FLAG_CANCEL." else "different behavior"),
            ),
            close("renamedClose", "Ljava/util/AbstractCollection;"),
            method(MANAGER, "renamedInstance", emptyList(), MANAGER, Modifier.PUBLIC or Modifier.STATIC),
        )
        if (extraCloser) methods.add(close("secondClose", "Ljava/util/Vector;"))
        return type(
            MANAGER,
            fields = listOf(
                field(MANAGER, "renamedStack", "Ljava/util/Stack;"),
                field(MANAGER, "renamedCancel", "I", Modifier.PUBLIC or Modifier.STATIC or Modifier.FINAL, 3),
            ),
            methods = methods,
        )
    }

    private fun gateCall() = call(MANAGER, "renamedGate", listOf(CONTRACT), "I")

    private fun fixture(layout: Int) = mutableListOf(
        type(CONTRACT, access = Modifier.PUBLIC or Modifier.INTERFACE or Modifier.ABSTRACT),
        popup(POPUP, layout, true),
        manager(true, false),
        type(CALLER, methods = listOf(method(CALLER, "renamedDispatch", listOf(CONTRACT), "V", Modifier.PUBLIC, gateCall()))),
    )

    @Test
    fun renamedClassesMethodsAndFieldsAreFound() {
        val evidence = DexPopupDiscovery.find(fixture(LAYOUT), LAYOUT)
        assertEquals(POPUP, evidence.popup)
        assertEquals("renamedGate", evidence.gate.name)
        assertEquals("renamedClose", evidence.closer.name)
        assertEquals("renamedInstance", evidence.accessor.name)
        assertEquals("renamedCancel", evidence.cancelField)
        assertEquals("renamedDispatch", evidence.callers.single().name)
    }

    @Test
    fun changedResourceIdIsResolvedWithoutPinningNumericId() {
        assertEquals(POPUP, DexPopupDiscovery.find(fixture(0x7f0d5678), 0x7f0d5678).popup)
    }

    @Test
    fun normalCandidateListIsNotMatched() {
        val types = fixture(LAYOUT)
        types.add(popup("Lordinary/list;", LAYOUT, false))
        assertEquals(POPUP, DexPopupDiscovery.find(types, LAYOUT).popup)
    }

    @Test
    fun inheritedPopupContractIsFollowed() {
        val types = fixture(LAYOUT)
        val old = types[1]
        types[1] = type(POPUP, "Lobfuscated/base;", fields = old.fields.toList(), methods = old.methods.toList())
        types.add(type("Lobfuscated/base;", interfaces = listOf(CONTRACT)))
        assertEquals(POPUP, DexPopupDiscovery.find(types, LAYOUT).popup)
    }

    private fun reject(change: MutableList<ClassDef>.() -> Unit) {
        val types = fixture(LAYOUT).apply(change)
        assertThrows(IllegalStateException::class.java) { DexPopupDiscovery.find(types, LAYOUT) }
    }

    @Test
    fun ambiguousPopupStopsDiscovery() = reject { add(popup("Lsecond/popup;", LAYOUT, true)) }

    @Test
    fun removedCancellationAnchorStopsDiscovery() = reject { this[2] = manager(false, false) }

    @Test
    fun ambiguousCloserStopsDiscovery() = reject { this[2] = manager(true, true) }

    @Test
    fun missingCallerStopsDiscovery() = reject { removeAt(3) }

    @Test
    fun unknownLayoutStopsDiscovery() {
        for (layout in listOf(0, LAYOUT + 1)) {
            assertThrows(IllegalStateException::class.java) { DexPopupDiscovery.find(fixture(LAYOUT), layout) }
        }
    }

    @Test
    fun duplicateDexClassStopsDiscovery() = reject { add(first()) }

    private fun campaign(name: String, layout: Int, hasContentView: Boolean): ClassDef {
        val dialog = "Landroid/app/Dialog;"
        val content = inflate(layout)
        if (hasContentView) content.add(call(dialog, "setContentView", listOf("Landroid/view/View;"), "V"))
        return type(
            name, interfaces = listOf("Landroid/content/DialogInterface\$OnCancelListener;"),
            fields = listOf(
                field(name, "CONDITION_KBD", "I", Modifier.STATIC or Modifier.FINAL, 1),
                field(name, "renamedTrigger", "I"),
            ),
            methods = listOf(
                method(name, "renamedDialog", emptyList(), dialog, Modifier.PUBLIC, *content.toTypedArray()),
                method(
                    name, "renamedFilter", emptyList(), "Z", Modifier.PUBLIC,
                    ImmutableInstruction22c(Opcode.IGET, 0, 1, ImmutableFieldReference(name, "renamedTrigger", "I")),
                    call(name, "renamedCondition", listOf("I"), "Z"),
                ),
            ),
        )
    }

    @Test
    fun sharedCallerIsCollectedOncePerTargetInOnePass() {
        val owner = "Lrenamed/campaign;"
        val types = fixture(LAYOUT)
        types.add(campaign(owner, LAYOUT, true))
        val search = DexPopupDiscovery.findTarget(types, LAYOUT)
        val campaign = CampaignPopupDiscovery.findTarget(types, LAYOUT)
        val shared = type(CALLER, methods = listOf(
            method(CALLER, "both", emptyList(), "V", Modifier.PUBLIC,
                gateCall(), gateCall(), call(owner, "renamedFilter", emptyList(), "Z")),
            method(CALLER, "overload", emptyList(), "V", Modifier.PUBLIC, call(owner, "renamedFilter", listOf("I"), "Z")),
        ))
        val callers = DexPopupDiscovery.collectCallers(listOf(shared), search.gate, campaign.filter)
        val expected = listOf(Signature(CALLER, "both", emptyList(), "V"))
        assertEquals(expected, search.withCallers(callers.search).callers)
        assertEquals(expected, campaign.withCallers(callers.campaign).callers)
        assertThrows(IllegalStateException::class.java) { campaign.withCallers(emptyList()) }
    }

    @Test
    fun campaignUsesLayoutTriggerAndExactCallerDespiteRenames() {
        val owner = "Lrenamed/campaign;"
        val calls = type(CALLER, methods = listOf(
            method(CALLER, "choose", emptyList(), "V", Modifier.PUBLIC, call(owner, "renamedFilter", emptyList(), "Z")),
        ))
        val found = CampaignPopupDiscovery.find(
            listOf(campaign(owner, LAYOUT, true), campaign("Lrenamed/unrelated;", LAYOUT + 1, true), calls), LAYOUT,
        )
        assertEquals(owner, found.filter.owner)
        assertEquals("renamedFilter", found.filter.name)
        assertEquals("renamedTrigger", found.trigger)
        assertEquals(listOf(Signature(CALLER, "choose", emptyList(), "V")), found.callers)
    }

    @Test
    fun campaignRequiresDialogAttachmentAndKnownCallers() {
        for (attached in listOf(false, true)) {
            assertThrows(IllegalStateException::class.java) {
                CampaignPopupDiscovery.find(listOf(campaign("Lrenamed/campaign;", LAYOUT, attached)), LAYOUT)
            }
        }
    }

    @Test
    fun campaignRejectsAmbiguousLayouts() {
        assertThrows(IllegalStateException::class.java) {
            CampaignPopupDiscovery.find(
                listOf(campaign("Lrenamed/first;", LAYOUT, true), campaign("Lrenamed/second;", LAYOUT, true)), LAYOUT,
            )
        }
    }
}
