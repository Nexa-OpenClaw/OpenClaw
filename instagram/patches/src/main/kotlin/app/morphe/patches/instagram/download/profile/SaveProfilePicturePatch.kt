package app.morphe.patches.instagram.download.profile

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patches.instagram.download.USER
import app.morphe.patches.instagram.download.profilePictureBridges
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.settings.customizationSettingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.ControlFlow
import app.morphe.util.freeLocalsAt
import app.morphe.util.jumpTargets
import app.morphe.util.literalReads
import app.morphe.util.loadsString
import app.morphe.util.originalName
import app.morphe.util.readOnly
import app.morphe.util.stringLoadedAt
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation

private const val PATCH = "Save profile picture"
private const val PROFILE_PICTURE = "$EXTENSION_PACKAGE/download/ProfilePicture;"
private const val OFFER_PICTURE = "$PROFILE_PICTURE->offer(Ljava/lang/Object;Ljava/lang/Object;Landroid/content/Context;)V"
private const val OFFER_POPUP = "$PROFILE_PICTURE->offerPopup(Ljava/util/List;Ljava/lang/Object;Landroid/content/Context;)V"
private const val ADD_ROW_STUB = "addRow"
private const val POPUP_ITEM_FIELDS = "$PROFILE_PICTURE->popupItemFields()Ljava/lang/String;"

private const val OBJECT = "Ljava/lang/Object;"
private const val STRING = "Ljava/lang/String;"
private const val CONTEXT = "Landroid/content/Context;"
private const val CLICK = "Landroid/view/View\$OnClickListener;"
private const val LIST = "Ljava/util/List;"
private const val POPUP_WINDOW = "Landroid/widget/PopupWindow;"
private const val POPUP_ITEM_ARGUMENTS = 28

private val ADD_ROW_PARAMETERS = listOf(OBJECT, CONTEXT, CLICK, STRING)
private val ROW_ADDER_PARAMETERS = listOf(CONTEXT, CLICK, STRING, "I", "Z")
private val WIDE_ROW_ADDER_PARAMETERS = listOf(CONTEXT, CLICK, CLICK, STRING, STRING, "F", "I", "I", "Z", "Z", "Z", "Z", "Z")
private val PROFILE_MENUS = listOf("UserOptionsBottomSheetOverflowHelper", "UserOptionsOverflowHelper")
private val MOVES = setOf(
    Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16, Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16,
)
private val STORES = setOf(
    Opcode.IPUT, Opcode.IPUT_WIDE, Opcode.IPUT_OBJECT, Opcode.IPUT_BOOLEAN, Opcode.IPUT_BYTE, Opcode.IPUT_CHAR, Opcode.IPUT_SHORT,
)

@Suppress("unused")
val saveProfilePicturePatch = bytecodePatch(
    name = PATCH,
    description = "Save full-size profile pictures from any profile's menu. Toggle in Settings > Customization > Download.",
    default = true,
) {
    category("Downloads")
    dependsOn(instagramExtensionPatch, customizationSettingsPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        val menus = findProfileMenus()
        val bridges = profilePictureBridges(PATCH)
        applyProfileMenus(menus)
        bridges()
    }
}

private fun refuse(why: String): Nothing = throw PatchException("$PATCH: $why")

private class AccountSource(val field: FieldReference?, val getter: MethodReference?) {
    fun load(destination: Int, owner: Int): String = if (field != null) {
        "iget-object v$destination, v$owner, $field"
    } else {
        "invoke-static { v$owner }, $getter\n                move-result-object v$destination"
    }
}

private class ProfileMenuSite(
    val name: String,
    val index: Int,
    val sheet: Int,
    val owner: Int,
    val user: AccountSource,
    val context: FieldReference,
    val free: List<Int>,
)

private class ProfilePopupSite(
    val index: Int,
    val list: Int,
    val context: Int,
    val owner: Int,
    val user: AccountSource,
    val free: Int,
    val item: String,
    val fields: List<String>,
) {
    fun layout(): String = item.removePrefix("L").removeSuffix(";").replace('/', '.') + "|" + fields.joinToString(",")
}

private class ProfileMenus(
    val method: MutableMethod,
    val sites: List<ProfileMenuSite>,
    val popup: ProfilePopupSite,
    val sheetType: String,
    val adder: Method,
)

private fun BytecodePatchContext.findProfileMenus(): ProfileMenus {
    val hosts = classesLoadingString(PROFILE_MENUS[0]).filter { host ->
        PROFILE_MENUS.all { name -> host in classesLoadingString(name) }
    }
    val candidates = hosts.flatMap { host ->
        host.methods.filter { method ->
            !(method.returnType == STRING && method.parameters() == listOf("I")) &&
                PROFILE_MENUS.all { loadsString(method, it) }
        }.map { host.type to it }
    }
    val (hostType, found) = candidates.singleOrNull()
        ?: refuse("expected one method loading ${PROFILE_MENUS.joinToString(" and ")}, found ${candidates.size}")
    val method = mutableClassDefBy(hostType).methods.single {
        it.name == found.name && it.parameters() == found.parameters() && it.returnType == found.returnType
    }
    val code = method.code()
    val targets = method.jumpTargets()

    var sheetType: String? = null
    var showType: String? = null
    val sites = PROFILE_MENUS.map { name ->
        val loads = code.indices.filter { at ->
            if (code[at].opcode == Opcode.CONST_STRING || code[at].opcode == Opcode.CONST_STRING_JUMBO) {
                (code[at].reference() as? StringReference)?.string == name
            } else {
                stringLoadedAt(code, at) == name && code.getOrNull(at + 1)?.opcode == Opcode.MOVE_RESULT_OBJECT
            }
        }.map { if (code[it].opcode == Opcode.INVOKE_STATIC) it + 1 else it }
        val load = loads.singleOrNull() ?: refuse("expected one load of \"$name\", found ${loads.size}")
        val made = code.getOrNull(load + 1)
        val built = code.getOrNull(load + 2)
        val sheet = (made as? OneRegisterInstruction)?.registerA
        val type = (made?.reference() as? TypeReference)?.type
        val init = built?.call()
        val takes = init?.parameters().orEmpty()
        val handed = built?.arguments().orEmpty()
        if (made?.opcode != Opcode.NEW_INSTANCE || sheet == null || type == null || built?.opcode != Opcode.INVOKE_DIRECT ||
            init?.name != "<init>" || init.definingClass != type || takes.size != 2 || !takes[0].startsWith("L") || takes[1] != STRING ||
            handed.size != 3 || handed[0] != sheet || handed[2] != (code[load] as OneRegisterInstruction).registerA
        ) refuse("\"$name\" isn't handed to a new sheet")
        if (sheetType != null && sheetType != type) refuse("two menus build different sheets")
        sheetType = type

        val shows = method.literalReads(load + 1).filter { at ->
            val call = code[at].call()
            code[at].opcode == Opcode.INVOKE_DIRECT && call?.name == "<init>" && call.parameters() == listOf(type) &&
                code[at].arguments().getOrNull(1) == sheet
        }
        val shown = shows.singleOrNull() ?: refuse("expected \"$name\" sheet shown once, found ${shows.size}")
        val shower = (code[shown] as FiveRegisterInstruction).registerC
        val index = shown - 1
        val maker = code.getOrNull(index)
        val read = code.getOrNull(shown + 1)
        val show = code.getOrNull(shown + 2)
        val showClass = code[shown].call()!!.definingClass
        if (maker?.opcode != Opcode.NEW_INSTANCE || (maker as OneRegisterInstruction).registerA != shower ||
            (maker.reference() as? TypeReference)?.type != showClass
        ) refuse("\"$name\" sheet's shower mismatch")
        if (showType != null && showType != showClass) refuse("two menus shown by different classes")
        showType = showClass
        val context = read?.field()
        val showCall = show?.call()
        if (read?.opcode != Opcode.IGET_OBJECT || context == null || context.type != CONTEXT ||
            show?.opcode != Opcode.INVOKE_VIRTUAL || showCall?.definingClass != showClass || showCall.parameters() != listOf(CONTEXT) ||
            showCall.returnType != "V" || show.arguments() != listOf(shower, (read as TwoRegisterInstruction).registerA)
        ) refuse("\"$name\" sheet isn't shown with context from helper")
        val owner = read.registerB
        if (owner == shower || owner == sheet || sheet > 15 || owner > 15 || index in targets) {
            refuse("\"$name\" register or jump conflict")
        }

        val helper = classDefByOrNull(context.definingClass) ?: refuse("missing helper ${context.definingClass}")
        if (helper.originalName() != name) refuse("${helper.type} isn't \"$name\"")
        val users = helper.fields.filter { it.type == USER && !AccessFlags.STATIC.isSet(it.accessFlags) }
        val getters = helper.methods.filter {
            AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == USER &&
                it.parameterTypes.map(CharSequence::toString) == listOf(helper.type)
        }
        val user = users.singleOrNull()?.let { AccountSource(it, null) }
            ?: getters.singleOrNull()?.let { AccountSource(null, it) }
            ?: refuse("expected one User field/getter on \"$name\" helper")
        val free = method.freeLocalsAt(PATCH, index, 2)
        ProfileMenuSite(name, index, sheet, owner, user, context, free)
    }

    val sheetClass = classDefByOrNull(sheetType!!) ?: refuse("missing sheet $sheetType")
    fun adders(parameters: List<String>) = sheetClass.methods.filter {
        it.parameters() == parameters && it.returnType == "V" && AccessFlags.PUBLIC.isSet(it.accessFlags) &&
            !AccessFlags.STATIC.isSet(it.accessFlags)
    }
    val adder = adders(ROW_ADDER_PARAMETERS).ifEmpty { adders(WIDE_ROW_ADDER_PARAMETERS) }.singleOrNull()
        ?: refuse("expected one plain row adder on $sheetType")
    stub()
    fieldsStub()
    val popup = findProfilePopup(method, code, targets, sites.single { it.name == PROFILE_MENUS[1] })
    return ProfileMenus(method, sites, popup, sheetType!!, adder)
}

private fun BytecodePatchContext.findProfilePopup(
    method: MutableMethod,
    code: List<Instruction>,
    targets: Set<Int>,
    newer: ProfileMenuSite,
): ProfilePopupSite {
    val new = code.indices.filter { at ->
        val type = (code[at].reference() as? TypeReference)?.type
        code[at].opcode == Opcode.NEW_INSTANCE && type != null && classDefByOrNull(type)?.superclass == POPUP_WINDOW
    }.singleOrNull() ?: refuse("expected one PopupWindow in profile menu method")
    val popup = (code[new] as OneRegisterInstruction).registerA
    val popupType = (code[new].reference() as TypeReference).type
    val init = (new + 1..minOf(new + 4, code.lastIndex)).firstOrNull { at ->
        code[at].opcode == Opcode.INVOKE_DIRECT && code[at].call()?.let { it.name == "<init>" && it.definingClass == popupType } == true &&
            code[at].arguments().firstOrNull() == popup
    } ?: refuse("popup isn't constructed right after NEW_INSTANCE")
    val built = code[init].arguments()
    if (code[init].call()!!.parameters().firstOrNull() != CONTEXT || built.size != 5 || built[1] > 15) {
        refuse("popup context register invalid")
    }
    val context = built[1]
    val index = init + 1
    val hand = code.getOrNull(index)
    val handed = hand?.call()
    val args = hand?.arguments().orEmpty()
    if (hand?.opcode != Opcode.INVOKE_VIRTUAL || handed?.definingClass != popupType || handed.parameters() != listOf(LIST) ||
        handed.returnType != "V" || args.size != 2 || args[0] != popup || args[1] > 15 || index in targets
    ) refuse("popup list handover invalid")
    val list = args[1]

    val takes = classDefByOrNull(popupType)!!.methods.singleOrNull { it.name == handed.name && it.parameters() == listOf(LIST) }
        ?: refuse("popup has no ${handed.name}(List)")
    val items = takes.code().mapNotNull { (it.reference() as? TypeReference)?.type }.toSet().filter { type ->
        val arguments = classDefByOrNull(type)?.methods?.filter { it.name == "<init>" }.orEmpty().singleOrNull()?.parameters()
        arguments != null && arguments.size == POPUP_ITEM_ARGUMENTS &&
            classDefByOrNull(arguments[4])?.let { AccessFlags.INTERFACE.isSet(it.accessFlags) } == true
    }
    if (items.size != 1) refuse("expected one popup item class, found ${items.size}")
    val item = classDefByOrNull(items.single())!!
    val fields = popupItemFields(item)

    val flow = ControlFlow.of(method)
    val predecessors = HashMap<Int, MutableList<Int>>()
    for (from in code.indices) {
        (flow.normal[from] + flow.exceptional[from]).filter { it in code.indices }.forEach { to ->
            predecessors.getOrPut(to) { mutableListOf() } += from
        }
    }
    val reachesList = HashSet<Int>().apply {
        val pending = ArrayDeque<Int>()
        add(index); pending += index
        while (pending.isNotEmpty()) {
            predecessors[pending.removeFirst()].orEmpty().forEach { from -> if (add(from)) pending += from }
        }
    }
    val read = (init - 1 downTo 0).firstOrNull { at ->
        at in reachesList && code[at].opcode == Opcode.IGET_OBJECT && (code[at] as TwoRegisterInstruction).registerA == context &&
            code[at].field()?.toString() == newer.context.toString()
    } ?: refuse("popup context isn't read off newer helper")
    val owner = (code[read] as TwoRegisterInstruction).registerB
    if (owner > 15 || owner == list || owner == popup || owner == context) {
        refuse("newer helper register conflict")
    }
    val free = method.freeLocalsAt(PATCH, index, 1, except = listOf(context, owner, popup, list)).single()
    return ProfilePopupSite(index, list, context, owner, newer.user, free, item.type, fields)
}

private fun popupItemFields(item: ClassDef): List<String> {
    val constructor = item.methods.single { it.name == "<init>" }
    val implementation = constructor.implementation ?: refuse("popup item has no constructor")
    if (constructor.jumpTargets().isNotEmpty()) refuse("popup item constructor branches")
    val parameters = constructor.parameters()
    val wide = setOf("J", "D")
    val self = implementation.registerCount - parameters.sumOf { if (it in wide) 2 else 1 } - 1
    val holds = HashMap<Int, Int>()
    holds[self] = -1
    var next = self + 1
    parameters.forEachIndexed { at, type ->
        holds[next] = at
        next += if (type in wide) 2 else 1
    }
    val stored = arrayOfNulls<String>(parameters.size)
    for (instruction in implementation.instructions) {
        val two = instruction as? TwoRegisterInstruction
        when {
            instruction.opcode in MOVES && two != null -> {
                val held = holds[two.registerB]
                if (held != null) holds[two.registerA] = held else holds.remove(two.registerA)
            }
            instruction.opcode in STORES && two != null -> {
                val field = instruction.field() ?: continue
                val argument = holds[two.registerA] ?: continue
                if (field.definingClass != item.type || holds[two.registerB] != -1 || argument < 0) continue
                stored[argument] = field.name
            }
            instruction.opcode.setsRegister() -> (instruction as? OneRegisterInstruction)?.registerA?.let {
                holds.remove(it)
                if (instruction.opcode.setsWideRegister()) holds.remove(it + 1)
            }
        }
    }
    return stored.map { it ?: refuse("popup item constructor missing field store") }
}

private fun BytecodePatchContext.applyProfileMenus(menus: ProfileMenus) {
    val parameters = menus.adder.parameterTypes.joinToString("")
    val adder = "${menus.sheetType}->${menus.adder.name}($parameters)V"
    val wide = menus.adder.parameterTypes.size == WIDE_ROW_ADDER_PARAMETERS.size
    val call = if (wide) """
        check-cast p0, ${menus.sheetType}
        move-object v0, p0
        move-object v1, p1
        move-object/from16 v2, p2
        const/4 v3, 0x0
        move-object/from16 v4, p3
        const/4 v5, 0x0
        const/high16 v6, 0x3f800000
        const/4 v7, -0x1
        const/4 v8, 0x0
        const/4 v9, 0x0
        const/4 v10, 0x0
        const/4 v11, 0x0
        const/4 v12, 0x1
        const/4 v13, 0x0
        invoke-virtual/range { v0 .. v13 }, $adder
        const/4 v0, 0x1
        return v0
    """ else """
        check-cast p0, ${menus.sheetType}
        move-object v0, p0
        move-object v1, p1
        move-object v2, p2
        move-object v3, p3
        const/4 v4, -0x1
        const/4 v5, 0x0
        invoke-virtual/range { v0 .. v5 }, $adder
        const/4 v0, 0x1
        return v0
    """
    replace(stub(), if (wide) 18 else 10, call)
    replace(fieldsStub(), 1, """
        const-string v0, "${menus.popup.layout()}"
        return-object v0
    """)
    val popup = menus.popup
    val places = menus.sites.map { it.index to it }.plus(popup.index to null).sortedByDescending { it.first }
    for ((index, site) in places) {
        if (site == null) {
            menus.method.addInstructions(
                index,
                """
                    ${popup.user.load(popup.free, popup.owner)}
                    invoke-static { v${popup.list}, v${popup.free}, v${popup.context} }, $OFFER_POPUP
                """,
            )
            continue
        }
        val (user, context) = site.free
        menus.method.addInstructions(
            index,
            """
                ${site.user.load(user, site.owner)}
                iget-object v$context, v${site.owner}, ${site.context}
                invoke-static { v${site.sheet}, v$user, v$context }, $OFFER_PICTURE
            """,
        )
    }
}

private fun BytecodePatchContext.stub(): MutableMethod {
    val extension = mutableClassDefByOrNull(PROFILE_PICTURE) ?: refuse("missing $PROFILE_PICTURE")
    return extension.methods.singleOrNull {
        it.name == ADD_ROW_STUB && it.parameters() == ADD_ROW_PARAMETERS && it.returnType == "Z" &&
            AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: refuse("$PROFILE_PICTURE missing $ADD_ROW_STUB")
}

private fun BytecodePatchContext.fieldsStub(): MutableMethod =
    mutableClassDefBy(PROFILE_PICTURE).methods.singleOrNull {
        "${it.definingClass}->${it.name}(${it.parameters().joinToString("")})${it.returnType}" == POPUP_ITEM_FIELDS &&
            AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: refuse("missing $POPUP_ITEM_FIELDS")

private fun BytecodePatchContext.replace(method: MutableMethod, registers: Int, body: String) {
    val replacement = ImmutableMethod(
        method.definingClass, method.name, method.parameters, method.returnType, method.accessFlags,
        method.annotations, method.hiddenApiRestrictions, ImmutableMethodImplementation(registers, emptyList(), null, null),
    ).toMutable().apply {
        addInstructionsWithLabels(0, body.trimIndent())
    }
    val owner = mutableClassDefBy(method.definingClass)
    owner.methods.remove(method)
    owner.methods.add(replacement)
}

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()
private fun Method.parameters(): List<String> = parameterTypes.map { it.toString() }
private fun Instruction.reference() = (this as? ReferenceInstruction)?.reference
private fun Instruction.call() = reference() as? MethodReference
private fun Instruction.field() = reference() as? FieldReference
private fun MethodReference.parameters(): List<String> = parameterTypes.map { it.toString() }
private fun Instruction.arguments(): List<Int> = when (this) {
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    else -> emptyList()
}
