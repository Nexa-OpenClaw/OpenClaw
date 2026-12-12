package app.morphe.patches.instagram.download.direct

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCreating
import app.morphe.patches.instagram.misc.extension.classesHolding
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.util.ControlFlow
import app.morphe.util.jumpTargets
import app.morphe.util.loadsString
import app.morphe.util.localRegisterCount
import app.morphe.util.parameterRegister
import app.morphe.util.readOnly
import app.morphe.util.stringLoadedAt
import app.morphe.util.uniqueMethod
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

internal const val DIRECT_SAVE_MENU_PATCH = "Direct save menu"
internal const val DIRECT_SAVE_MENU = "$EXTENSION_PACKAGE/download/DirectSaveMenu;"
internal const val OFFER_DIRECT_SAVE = "$DIRECT_SAVE_MENU->offer(ILjava/lang/Object;)Z"

internal const val MESSAGE_MENU = "DirectThreadFragment.showMessageActionDialog"
internal const val SAVE_ACTION = "SaveMedia"
internal const val VISUAL_MEDIA_KEY = "visual_media"
internal const val MEDIA_ITEM_KEY = "message_item_dict"
private const val SENT_BY_VIEWER = "is_sent_by_viewer"
private val MESSAGE_KEYS = listOf(VISUAL_MEDIA_KEY, MEDIA_ITEM_KEY, SENT_BY_VIEWER, "raven_media")

private const val VIEW_MODE = "view_mode"
private val VISUAL_MEDIA_KEYS = listOf(VIEW_MODE, "seen_count", "url_expire_at_secs", "expiring_media_action_summary", "seen_user_ids")

private object VisualMediaParseFingerprint : Fingerprint(
    returnType = "Ljava/lang/Object;",
    strings = VISUAL_MEDIA_KEYS,
    custom = { method, _ -> method.parameterTypes.size == 1 },
)

private const val OBJECT = "Ljava/lang/Object;"
private const val STRING = "Ljava/lang/String;"
private const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"

private val COPIES = setOf(
    Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16,
    Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16,
)

internal class SaveOffer(
    val messageType: String,
    val method: MutableMethod,
    val at: Int,
    val answer: Int,
    val message: Int,
)

internal fun BytecodePatchContext.hookDirectSaveMenu() {
    requireDirectSaveMenuStub()
    val (message, flag) = findSaveFlag()
    val alreadyHooked = classesCreating(flag.definingClass).any { builder ->
        mutableClassDefBy(builder.type).methods.any { method ->
            method.implementation?.instructions?.any {
                (it as? ReferenceInstruction)?.reference?.toString() == OFFER_DIRECT_SAVE
            } == true
        }
    }
    if (alreadyHooked) return
    val offer = findSaveOffer(message, flag)
    offer.method.addInstructions(
        offer.at,
        """
            invoke-static { v${offer.answer}, v${offer.message} }, $OFFER_DIRECT_SAVE
            move-result v${offer.answer}
        """,
    )
}

private fun refuse(why: String): Nothing = throw PatchException("$DIRECT_SAVE_MENU_PATCH: $why")

private fun BytecodePatchContext.requireDirectSaveMenuStub() {
    val extension = classDefByOrNull(DIRECT_SAVE_MENU) ?: refuse("missing $DIRECT_SAVE_MENU")
    if (extension.methods.none {
            it.signature() == OFFER_DIRECT_SAVE &&
                AccessFlags.PUBLIC.isSet(it.accessFlags) &&
                AccessFlags.STATIC.isSet(it.accessFlags)
        }
    ) {
        refuse("missing public static $OFFER_DIRECT_SAVE")
    }
}

internal fun BytecodePatchContext.findSaveFlag(): Pair<String, FieldReference> {
    val menus = classesHolding(MESSAGE_MENU).flatMap { host -> host.methods.filter { MESSAGE_MENU in it.strings() } }
    val menu = menus.singleOrNull() ?: refuse("expected one method loading \"$MESSAGE_MENU\", found ${menus.size}")
    val code = menu.code()
    val loads = code.indices.filter { (code[it].reference() as? StringReference)?.string == MESSAGE_MENU }
    val load = loads.singleOrNull() ?: refuse("expected one load of \"$MESSAGE_MENU\", found ${loads.size}")
    val name = (code[load] as OneRegisterInstruction).registerA
    var at = load + 1
    while (code.getOrNull(at)?.let { it.opcode in COPIES && (it as OneRegisterInstruction).registerA != name } == true) at++
    val lookup = code.getOrNull(at)
    val message = lookup?.call()?.returnType
    if (lookup?.call() == null || name !in lookup.arguments() ||
        message == null || !message.startsWith("L") || code.getOrNull(at + 1)?.opcode != Opcode.MOVE_RESULT_OBJECT
    ) refuse("\"$MESSAGE_MENU\" isn't handed to message lookup")

    val named = classesLoadingString(SAVE_ACTION).filter { action ->
        action.fields.any { AccessFlags.STATIC.isSet(it.accessFlags) && it.type == action.type } &&
            action.methods.any { it.name == "toString" && it.returnType == STRING && loadsString(it, SAVE_ACTION) }
    }.mapTo(HashSet()) { it.type }
    val singletons = code.indices.filter { index ->
        code[index].opcode == Opcode.SGET_OBJECT && code[index].field()?.let { it.definingClass == it.type && it.type in named } == true
    }
    val actions = singletons.mapTo(HashSet()) { code[it].field()!!.type }
    val action = actions.singleOrNull() ?: refuse("expected one Save action named \"$SAVE_ACTION\", found ${actions.size}")
    val sites = singletons.filter { code[it].field()!!.type == action }

    val models = menu.parameters().toSet()
    val flags = mutableSetOf<String>()
    var flag: FieldReference? = null
    val flagRegisters = mutableSetOf<Int>()
    val guards = sites.map { site ->
        var cursor = site - 1
        val tests = mutableListOf<Instruction>()
        while (cursor >= 0 && (code[cursor].opcode == Opcode.IF_EQZ || code[cursor].opcode == Opcode.IF_NEZ)) tests += code[cursor--]
        val read = code.getOrNull(cursor)
        val field = read?.field()
        if (read?.opcode == Opcode.IGET_BOOLEAN && field != null && field.definingClass in models) {
            flags += field.toString()
            flag = field
            flagRegisters += (read as TwoRegisterInstruction).registerA
        }
        tests
    }
    if (flags.size != 1) refuse("expected one boolean guarding Save, found ${flags.size}")
    guards.forEachIndexed { index, tests ->
        if (tests.none { it.opcode == Opcode.IF_EQZ && (it as OneRegisterInstruction).registerA in flagRegisters }) {
            refuse("Save at ${sites[index]} isn't guarded by $flag")
        }
    }
    return message to flag!!
}

private fun BytecodePatchContext.findSaveOffer(message: String, flag: FieldReference): SaveOffer {
    val model = classDefByOrNull(flag.definingClass) ?: refuse("missing menu model ${flag.definingClass}")
    val stores = model.methods.filter { it.name == "<init>" }.flatMap { init ->
        val code = init.code()
        code.indices.filter { code[it].opcode == Opcode.IPUT_BOOLEAN && code[it].field()?.toString() == flag.toString() }.map { init to it }
    }
    val (init, store) = stores.singleOrNull() ?: refuse("expected one constructor storing $flag, found ${stores.size}")
    val parameter = init.storedParameter(store)
    if (init.parameters()[parameter] != "Z") refuse("$flag isn't boolean")
    val slot = init.parameterRegister(parameter).removePrefix("p").toInt()
    val initParameters = init.parameters()

    val candidates = classesCreating(model.type).flatMap { builder ->
        builder.methods.flatMap { method ->
            val code = method.code()
            code.indices.filter { at ->
                val call = code[at].call()
                (code[at].opcode == Opcode.INVOKE_DIRECT || code[at].opcode == Opcode.INVOKE_DIRECT_RANGE) &&
                    call?.definingClass == model.type && call.name == "<init>" && call.parameters() == initParameters
            }.mapNotNull { at -> offerAt(method, code, code[at].arguments()[slot], message)?.let { Triple(builder, method, it) } }
        }
    }
    val (builder, method, at) = candidates.distinct().singleOrNull()
        ?: refuse("expected one saveability check, found ${candidates.size}")
    val mutable = mutableClassDefBy(builder.type).methods.single {
        it.name == method.name && it.parameters() == method.parameters() && it.returnType == method.returnType
    }
    val test = mutable.getInstruction(at) as OneRegisterInstruction
    val ask = mutable.getInstruction(at - 2)
    val held = ask.arguments()[2]
    if (test.registerA > 15 || held > 15) refuse("register over v15")
    if (test.registerA == held) refuse("answer overwrites message")
    if (at in mutable.jumpTargets()) refuse("jump targets saveability check")
    return SaveOffer(message, mutable, at, test.registerA, held)
}

private fun offerAt(method: Method, code: List<Instruction>, flag: Int, message: String): Int? {
    val sets = code.indices.filter { code[it].setsLiteral(flag, 1) }
    val set = sets.singleOrNull() ?: return null
    val asks = (0 until set).filter { at ->
        val call = code[at].call()
        code[at].opcode == Opcode.INVOKE_INTERFACE && call?.returnType == "Z" && call.parameters() == listOf(USER_SESSION, message)
    }
    val ask = asks.lastOrNull() ?: return null
    val result = code.getOrNull(ask + 1)
    val test = code.getOrNull(ask + 2)
    if (result?.opcode != Opcode.MOVE_RESULT || test?.opcode != Opcode.IF_EQZ ||
        (test as OneRegisterInstruction).registerA != (result as OneRegisterInstruction).registerA
    ) return null
    val no = ControlFlow.of(method).normal[ask + 2].firstOrNull() ?: return null
    if (!code[no].setsLiteral(flag, 0)) return null
    return ask + 2
}

private fun Method.storedParameter(store: Int): Int {
    val code = code()
    if (jumpTargets().any { it <= store }) refuse("$definingClass constructor branches before store")
    var register = (code[store] as TwoRegisterInstruction).registerA
    for (at in store - 1 downTo 0) {
        val instruction = code[at]
        val written = (instruction as? OneRegisterInstruction)?.registerA
        if (!instruction.opcode.setsRegister() || written == null) continue
        if (instruction.opcode.setsWideRegister() && written + 1 == register) refuse("wide overwrite in constructor")
        if (written != register) continue
        if (instruction.opcode !in setOf(Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16)) {
            refuse("constructor doesn't store flag directly from parameter")
        }
        register = (instruction as TwoRegisterInstruction).registerB
    }
    val locals = localRegisterCount()
    val self = if (AccessFlags.STATIC.isSet(accessFlags)) 0 else 1
    val parameter = parameters().indices.firstOrNull { parameterRegister(it) == "p${register - locals}" }
    if (register < locals + self || parameter == null) refuse("constructor parameter not found")
    return parameter
}

internal fun BytecodePatchContext.findMessageParser(): MutableMethod {
    val parsers = classesLoadingString(MEDIA_ITEM_KEY).flatMap { classDef ->
        classDef.methods.filter { method -> method.isMessageParserShape() && MESSAGE_KEYS.all { loadsString(method, it) } }
    }
    val native = parsers.singleOrNull() ?: refuse(
        "expected one direct message parser, found ${parsers.size}",
    )
    return mutableClassDefBy(native.definingClass).methods.single {
        it.name == native.name && it.parameterTypes == native.parameterTypes && it.returnType == native.returnType
    }
}

private fun Method.isMessageParserShape(): Boolean =
    (returnType == OBJECT && parameterTypes.size == 1) ||
        (AccessFlags.STATIC.isSet(accessFlags) && returnType == "V" &&
            parameterTypes.size == 3 && parameterTypes.all { it.startsWith("L") } && parameterTypes[2].toString() == STRING)

internal fun BytecodePatchContext.findViewModeStore(): Pair<MutableMethod, Int> {
    val parse = uniqueMethod(DIRECT_SAVE_MENU_PATCH, "photo and video message parser", VisualMediaParseFingerprint)
    val code = parse.implementation!!.instructions.toList()
    val key = code.indices.filter { stringLoadedAt(code, it) == VIEW_MODE }.singleOrNull()
        ?: refuse("parser doesn't load \"$VIEW_MODE\" once")
    val store = (key + 1 until code.size).firstOrNull { code[it].opcode == Opcode.IPUT_OBJECT }
        ?: refuse("parser stores no view mode")
    val field = (code[store] as ReferenceInstruction).reference as FieldReference
    if (field.type != STRING) refuse("view mode isn't text")
    val built = code.firstOrNull { it.opcode == Opcode.NEW_INSTANCE }?.let { ((it as ReferenceInstruction).reference as TypeReference).type }
    if (field.definingClass != built) refuse("view mode goes into ${field.definingClass}, not $built")
    return parse to store
}

private fun Instruction.setsLiteral(register: Int, value: Int): Boolean =
    (opcode == Opcode.CONST_4 || opcode == Opcode.CONST_16 || opcode == Opcode.CONST) &&
        (this as OneRegisterInstruction).registerA == register && (this as NarrowLiteralInstruction).narrowLiteral == value

private fun Method.signature() = "$definingClass->$name(${parameters().joinToString("")})$returnType"
private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()
private fun Method.parameters(): List<String> = parameterTypes.map { it.toString() }
private fun Method.strings(): Set<String> = code().mapNotNull { (it.reference() as? StringReference)?.string }.toSet()
private fun Instruction.reference() = (this as? ReferenceInstruction)?.reference
private fun Instruction.call() = reference() as? MethodReference
private fun Instruction.field() = reference() as? FieldReference
private fun MethodReference.parameters(): List<String> = parameterTypes.map { it.toString() }
private fun Instruction.arguments(): List<Int> = when (this) {
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    else -> emptyList()
}
