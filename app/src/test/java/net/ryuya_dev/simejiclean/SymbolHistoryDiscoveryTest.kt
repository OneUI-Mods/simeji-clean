package net.ryuya_dev.simejiclean

import java.lang.reflect.Modifier
import org.jf.dexlib2.iface.ClassDef
import org.jf.dexlib2.iface.instruction.Instruction
import org.junit.Assert.*
import org.junit.Test

class SymbolHistoryDiscoveryTest {
    private val prefix = "Lcom/adamrocker/android/input/simeji/symbol/"
    private val params = listOf("${prefix}SymbolWord;", "I")
    private val owner = "${prefix}Renamed;"

    private fun fixture(
        manager: String = owner, count: Int = 1, extra: Boolean = false, both: Boolean = false,
        marker: Boolean = true, staticField: Boolean = false, splitMarkers: Boolean = false,
    ): List<ClassDef> {
        val listener = manager.dropLast(1) + "Click;"
        val methods = mutableListOf(method(manager, "z", params, "V"), method(manager, "a", params, "V"))
        if (extra) methods.add(method(manager, "third", params, "V"))
        val field = field(manager, "items", "Landroid/util/SparseArray;", if (staticField) Modifier.STATIC else 0)
        val remove = mutableListOf<Instruction>(
            call(manager, "a", params, "V"),
            text(if (marker) "key_keyboard_symbol_clear_history" else "wrong"),
        )
        if (!splitMarkers) remove.add(text("clear_history"))
        if (both) remove.add(call(manager, "z", params, "V"))
        val deletion = method(listener, "delete", emptyList(), "V", Modifier.PUBLIC, *remove.toTypedArray())
        val additions = List(count) { index ->
            method(listener, "select$index", emptyList(), "V", Modifier.PUBLIC,
                call(manager, "z", params, "V"), call(manager, "z", params, "V"))
        }
        val actions = if (splitMarkers) {
            listOf(deletion, method(listener, "label", emptyList(), "V", Modifier.PUBLIC, text("clear_history")))
        } else listOf(deletion) + additions
        val types = mutableListOf(type(manager, fields = listOf(field), methods = methods), type(listener, methods = actions))
        if (splitMarkers) types.add(type("Lselect;", methods = listOf(
            method("Lselect;", "click", emptyList(), "V", Modifier.PUBLIC, call(manager, "z", params, "V")),
        )))
        return types
    }

    @Test
    fun sameListenerCallsBothButOnlyDeletionReferencesBothMarkers() {
        val found = SymbolHistoryDiscovery.find(fixture(count = 2))
        assertEquals(owner, found.add.owner)
        assertEquals("z", found.add.name)
        assertEquals(params, found.add.parameters)
        assertEquals(listOf("select0", "select1"), found.callers.map { it.name })
    }

    @Test
    fun classLevelMarkersAndCallerLimit() {
        assertEquals("z", SymbolHistoryDiscovery.find(fixture(splitMarkers = true)).add.name)
        assertEquals(32, SymbolHistoryDiscovery.find(fixture(count = 32)).callers.size)
    }

    @Test
    fun ambiguousOrUnverifiedStructureIsRejected() {
        for (classes in listOf(
            fixture(count = 0), fixture(count = 33), fixture(extra = true), fixture(both = true),
            fixture(marker = false), fixture(staticField = true), fixture(manager = "Lother/Manager;"),
            fixture() + fixture(manager = "${prefix}Other;"),
        )) {
            assertThrows(IllegalStateException::class.java) { SymbolHistoryDiscovery.find(classes) }
        }
    }
}
