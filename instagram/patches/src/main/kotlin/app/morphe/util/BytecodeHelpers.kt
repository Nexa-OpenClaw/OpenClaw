package app.morphe.util

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.value.StringEncodedValue
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.SwitchPayload
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import java.util.concurrent.ConcurrentHashMap

private val POOL_CACHE = ConcurrentHashMap<String, Map<Int, String>>()

internal fun Method.requireLocals(patch: String, needed: Int) {
    val impl = implementation ?: throw PatchException("$patch: $definingClass->$name has no implementation")
    val locals = impl.registerCount - parameterTypes.size - 1
    if (locals < needed) {
        throw PatchException("$patch: $definingClass->$name needs $needed locals, has $locals")
    }
}

internal fun Method.loadsConstStringContaining(needle: String): Boolean {
    val code = implementation?.instructions ?: return false
    return code.any { inst ->
        (inst.opcode == Opcode.CONST_STRING || inst.opcode == Opcode.CONST_STRING_JUMBO) &&
            ((inst as ReferenceInstruction).reference as StringReference).string.contains(needle)
    }
}

internal fun Method.parameterRegisterNumber(parameterIndex: Int): Int {
    val impl = implementation ?: throw PatchException("$definingClass->$name has no implementation")
    val firstParam = impl.registerCount - parameterTypes.size - (if (AccessFlags.STATIC.isSet(accessFlags)) 0 else 1)
    var offset = 0
    for (i in 0 until parameterIndex) {
        val t = parameterTypes[i].toString()
        offset += if (t == "J" || t == "D") 2 else 1
    }
    return firstParam + offset + (if (AccessFlags.STATIC.isSet(accessFlags)) 0 else 1)
}

internal fun BytecodePatchContext.pandoGetter(patch: String, type: String, field: String, returns: String): Method {
    val key = field.hashCode()
    val getters = classDefBy(type).methods.filter { method ->
        method.parameterTypes.isEmpty() && method.returnType == returns &&
            !AccessFlags.STATIC.isSet(method.accessFlags) &&
            method.implementation?.instructions?.any {
                (it.opcode == Opcode.CONST || it.opcode == Opcode.CONST_16 ||
                    it.opcode == Opcode.CONST_HIGH16 || it.opcode == Opcode.CONST_4) &&
                    (it as NarrowLiteralInstruction).narrowLiteral == key
            } == true
    }
    return getters.singleOrNull() ?: throw PatchException(
        "$patch: expected 1 getter on $type returning $returns for $field, found ${getters.size}",
    )
}

private fun BytecodePatchContext.poolMap(pool: MethodReference): Map<Int, String> {
    val key = "${pool.definingClass}->${pool.name}"
    POOL_CACHE[key]?.let { return it }

    val method = classDefByOrNull(pool.definingClass)?.methods?.singleOrNull {
        it.name == pool.name && it.parameterTypes.map(Any::toString) == listOf("I") && it.returnType == pool.returnType
    } ?: return emptyMap<Int, String>().also { POOL_CACHE[key] = it }

    val code = method.implementation?.instructions?.toList()
        ?: return emptyMap<Int, String>().also { POOL_CACHE[key] = it }

    val address = IntArray(code.size + 1)
    code.forEachIndexed { index, instruction -> address[index + 1] = address[index] + instruction.codeUnits }

    val map = HashMap<Int, String>()
    for (sw in code.indices) {
        val op = code[sw].opcode
        if (op != Opcode.PACKED_SWITCH && op != Opcode.SPARSE_SWITCH) continue
        val payloadIdx = address.indexOf(address[sw] + (code[sw] as OffsetInstruction).codeOffset)
        val payload = code.getOrNull(payloadIdx) as? SwitchPayload ?: continue
        for (case in payload.switchElements) {
            val loadIdx = address.indexOf(address[sw] + case.offset)
            val load = code.getOrNull(loadIdx) ?: continue
            if (load.opcode == Opcode.CONST_STRING || load.opcode == Opcode.CONST_STRING_JUMBO) {
                map[case.key] = ((load as ReferenceInstruction).reference as StringReference).string
            }
        }
    }
    POOL_CACHE[key] = map
    return map
}

internal fun BytecodePatchContext.pooledString(pool: MethodReference, number: Int): String? =
    poolMap(pool)[number]

internal fun BytecodePatchContext.loadsString(method: Method, value: String): Boolean {
    val instructions = method.implementation?.instructions ?: return false
    var hasStaticStringCall = false
    for (inst in instructions) {
        val op = inst.opcode
        if (op == Opcode.CONST_STRING || op == Opcode.CONST_STRING_JUMBO) {
            if (((inst as ReferenceInstruction).reference as StringReference).string == value) {
                return true
            }
        } else if (op == Opcode.INVOKE_STATIC) {
            val ref = (inst as? ReferenceInstruction)?.reference as? MethodReference
            if (ref != null && ref.returnType == "Ljava/lang/String;" &&
                ref.parameterTypes.size == 1 && ref.parameterTypes[0].toString() == "I"
            ) {
                hasStaticStringCall = true
            }
        }
    }
    if (!hasStaticStringCall) return false
    val code = instructions.toList()
    return poolAsks(code).any { (at, number) ->
        pooledString((code[at] as ReferenceInstruction).reference as MethodReference, number) == value
    }
}

internal fun poolAsks(code: List<Instruction>): List<Pair<Int, Int>> {
    val calls = code.indices.filter { at ->
        val pool = (code[at] as? ReferenceInstruction)?.reference as? MethodReference
        code[at].opcode == Opcode.INVOKE_STATIC && pool != null && pool.returnType == "Ljava/lang/String;" &&
            pool.parameterTypes.size == 1 && pool.parameterTypes[0].toString() == "I"
    }
    if (calls.isEmpty()) return emptyList()
    fun number(load: Int, call: Int): Int? {
        val literal = code.getOrNull(load) as? NarrowLiteralInstruction ?: return null
        return literal.narrowLiteral.takeIf { (literal as OneRegisterInstruction).registerA == (code[call] as Instruction35c).registerC }
    }
    val asks = calls.mapNotNullTo(mutableListOf()) { at -> number(at - 1, at)?.let { at to it } }
    val gotos = code.indices.filter { code[it].opcode == Opcode.GOTO || code[it].opcode == Opcode.GOTO_16 || code[it].opcode == Opcode.GOTO_32 }
    if (gotos.isEmpty()) return asks
    val address = IntArray(code.size + 1)
    code.forEachIndexed { index, instruction -> address[index + 1] = address[index] + instruction.codeUnits }
    val callAt = calls.associateBy { address[it] }
    for (jump in gotos) {
        val call = callAt[address[jump] + (code[jump] as OffsetInstruction).codeOffset] ?: continue
        number(jump - 1, call)?.let { asks += call to it }
    }
    return asks
}

internal fun BytecodePatchContext.stringLoadedAt(code: List<Instruction>, at: Int): String? {
    val load = code[at]
    if (load.opcode == Opcode.CONST_STRING || load.opcode == Opcode.CONST_STRING_JUMBO) {
        return ((load as ReferenceInstruction).reference as StringReference).string
    }
    val pool = (load as? ReferenceInstruction)?.reference as? MethodReference ?: return null
    val number = code.getOrNull(at - 1) as? NarrowLiteralInstruction ?: return null
    if (load.opcode != Opcode.INVOKE_STATIC || pool.parameterTypes.size != 1 || pool.parameterTypes[0].toString() != "I" ||
        pool.returnType != "Ljava/lang/String;" || (number as OneRegisterInstruction).registerA != (load as Instruction35c).registerC
    ) {
        return null
    }
    return pooledString(pool, number.narrowLiteral)
}

internal fun Method.localRegisterCount(): Int {
    val impl = implementation ?: return 0
    val paramWords = parameterTypes.sumOf { if (it.toString() == "J" || it.toString() == "D") 2 else 1 } +
        if (AccessFlags.STATIC.isSet(accessFlags)) 0 else 1
    return impl.registerCount - paramWords
}

internal fun Method.parameterRegister(parameterIndex: Int): String =
    "p${parameterRegisterNumber(parameterIndex) - localRegisterCount()}"

internal fun Method.jumpTargets(): Set<Int> {
    val code = readOnly().implementation?.instructions?.toList().orEmpty()
    if (code.isEmpty()) return emptySet()
    val address = IntArray(code.size + 1)
    code.forEachIndexed { index, ins -> address[index + 1] = address[index] + ins.codeUnits }
    val targets = HashSet<Int>()
    code.forEachIndexed { index, ins ->
        if (ins is OffsetInstruction && (ins.opcode.name.startsWith("if-") || ins.opcode.name.startsWith("goto"))) {
            val target = address.indexOf(address[index] + ins.codeOffset)
            if (target >= 0) targets += target
        }
    }
    return targets
}

internal fun Method.freeLocalsAt(
    patch: String,
    index: Int,
    count: Int,
    except: Collection<Int> = emptyList(),
): List<Int> {
    val live = RegisterLiveness.of(this).liveInto(index)
    val found = (0..15).filter { it !in live && it !in except }.take(count)
    if (found.size < count) {
        throw PatchException("$patch: $definingClass->$name needs $count free 4-bit locals at $index")
    }
    return found
}

internal fun BytecodePatchContext.uniqueMethod(
    patch: String,
    what: String,
    fingerprint: Fingerprint,
): MutableMethod {
    val matches = mutableListOf<MutableMethod>()
    classDefForEach { classDef ->
        for (method in classDef.methods) {
            if (fingerprint.matchOrNull(method, classDef) != null) {
                matches += mutableClassDefBy(classDef.type).methods.single {
                    it.name == method.name && it.returnType == method.returnType &&
                        it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString)
                }
            }
        }
    }
    return matches.singleOrNull()
        ?: throw PatchException("$patch: expected one $what, found ${matches.size}")
}

internal fun ClassDef.originalName(): String? =
    fields.firstOrNull { it.name == "__redex_internal_original_name" && AccessFlags.STATIC.isSet(it.accessFlags) }
        ?.let { (it.initialValue as? StringEncodedValue)?.value }
