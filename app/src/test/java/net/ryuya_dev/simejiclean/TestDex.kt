package net.ryuya_dev.simejiclean

import java.lang.reflect.Modifier
import org.jf.dexlib2.Opcode
import org.jf.dexlib2.iface.ClassDef
import org.jf.dexlib2.iface.Field
import org.jf.dexlib2.iface.Method
import org.jf.dexlib2.iface.instruction.Instruction
import org.jf.dexlib2.immutable.ImmutableClassDef
import org.jf.dexlib2.immutable.ImmutableField
import org.jf.dexlib2.immutable.ImmutableMethod
import org.jf.dexlib2.immutable.ImmutableMethodImplementation
import org.jf.dexlib2.immutable.ImmutableMethodParameter
import org.jf.dexlib2.immutable.instruction.ImmutableInstruction10x
import org.jf.dexlib2.immutable.instruction.ImmutableInstruction11n
import org.jf.dexlib2.immutable.instruction.ImmutableInstruction11x
import org.jf.dexlib2.immutable.instruction.ImmutableInstruction21c
import org.jf.dexlib2.immutable.instruction.ImmutableInstruction35c
import org.jf.dexlib2.immutable.reference.ImmutableMethodReference
import org.jf.dexlib2.immutable.reference.ImmutableStringReference
import org.jf.dexlib2.immutable.value.ImmutableIntEncodedValue

internal fun call(owner: String, name: String, params: List<String>, ret: String): Instruction =
    ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 1, 0, 0, 0, 0, 0, ImmutableMethodReference(owner, name, params, ret))

internal fun text(value: String): Instruction = ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(value))

internal fun method(
    owner: String, name: String, params: List<String>, ret: String, access: Int = Modifier.PUBLIC,
    vararg code: Instruction,
): Method {
    val parameters = params.map { ImmutableMethodParameter(it, emptySet(), null) }
    val body = code.toMutableList()
    if (ret == "V") body.add(ImmutableInstruction10x(Opcode.RETURN_VOID))
    else {
        body.add(ImmutableInstruction11n(Opcode.CONST_4, 0, 3))
        body.add(ImmutableInstruction11x(Opcode.RETURN, 0))
    }
    return ImmutableMethod(
        owner, name, parameters, ret, access, emptySet(), emptySet(),
        ImmutableMethodImplementation(8, body, emptyList(), emptyList()),
    )
}

internal fun field(owner: String, name: String, type: String, access: Int = 0, initial: Int? = null): Field =
    ImmutableField(owner, name, type, access, initial?.let(::ImmutableIntEncodedValue), emptySet(), emptySet())

internal fun type(
    owner: String, parent: String = "Ljava/lang/Object;", interfaces: List<String> = emptyList(),
    access: Int = Modifier.PUBLIC, fields: List<Field> = emptyList(), methods: List<Method> = emptyList(),
): ClassDef = ImmutableClassDef(owner, access, parent, interfaces, null, emptySet(), fields, methods)
