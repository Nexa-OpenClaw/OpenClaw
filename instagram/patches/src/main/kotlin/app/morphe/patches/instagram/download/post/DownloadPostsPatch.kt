package app.morphe.patches.instagram.download.post

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.download.INSTAGRAM_MEDIA
import app.morphe.patches.instagram.download.MEDIA
import app.morphe.patches.instagram.download.carouselBridge
import app.morphe.patches.instagram.download.imageBridges
import app.morphe.patches.instagram.download.mediaBridges
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCallingInto
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.settings.customizationSettingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.ControlFlow
import app.morphe.util.RegisterLiveness
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.loadsString
import app.morphe.util.originalName
import app.morphe.util.pandoGetter
import app.morphe.util.readOnly
import app.morphe.util.requireLocals
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Field
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference

private const val PATCH = "Download posts"

private const val POST_DOWNLOAD = "$EXTENSION_PACKAGE/download/PostDownload;"
private const val OFFER_POST = "$POST_DOWNLOAD->offer(Ljava/lang/Object;Ljava/util/ArrayList;)V"
private const val SAVE_POST = "$POST_DOWNLOAD->save(Ljava/lang/Object;Ljava/lang/Object;Landroid/app/Activity;)Z"
private const val ALLOW_POST = "$POST_DOWNLOAD->allow(Ljava/util/List;Ljava/lang/Object;)Ljava/util/List;"
private const val OWN_POST = "$POST_DOWNLOAD->ownPost(ILjava/lang/Object;)I"
private const val OWN_POST_ROW = "$POST_DOWNLOAD->ownPostRow(ILjava/lang/Object;)I"

private const val OPTION = "Lcom/instagram/feed/media/mediaoption/MediaOption\$Option;"
private const val DOWNLOAD = "$OPTION->DOWNLOAD:$OPTION"
private const val WHY_OPTION = "$OPTION->WHY_AM_I_SEEING_THIS:$OPTION"
private const val REPORT_OPTION = "$OPTION->REPORT:$OPTION"
private const val FEED_HELPER_NAME = "MediaOptionsOverflowHelper"
private const val MEDIA_EXT = "Lcom/instagram/feed/media/MediaExtKt;"
private const val FRAGMENT_ACTIVITY = "Landroidx/fragment/app/FragmentActivity;"
private const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"
private const val ELIGIBILITY_PATH = "clips/item/check_third_party_downloads_eligibility/"
private const val ARRAY_LIST = "Ljava/util/ArrayList;"
private const val CHAR_SEQUENCE = "Ljava/lang/CharSequence;"
private const val CONTEXT = "Landroid/content/Context;"
private const val GET_STRING = "Landroid/content/res/Resources;->getString(I)Ljava/lang/String;"
private const val RESOURCES = "Landroid/content/res/Resources;"
private const val STRING = "Ljava/lang/String;"
private const val LIST = "Ljava/util/List;"

private val STATIC_CALLS = setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE)
private val GOTOS = setOf(Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32)
private val PAYLOAD_READS = setOf(Opcode.PACKED_SWITCH, Opcode.SPARSE_SWITCH, Opcode.FILL_ARRAY_DATA)
private val ZERO_LOADS = setOf(Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST)

@Suppress("unused")
val downloadPostsPatch = bytecodePatch(
    name = PATCH,
    description = "Download photos, carousels, and videos from feed posts. Toggle in Settings > Customization > Download.",
    default = true,
) {
    category("Downloads")
    dependsOn(instagramExtensionPatch, customizationSettingsPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        offerDownloadOnEveryPost()
    }
}

private class OthersRow(
    val at: Int,
    val rows: Int,
    val stateType: String,
    val adder: MethodReference,
    val kind: FieldReference,
    val context: FieldReference,
    val label: Int,
)

private class FeedMenu(
    val helper: ClassDef,
    val eligible: Method,
    val builder: Method,
    val others: OthersRow,
    val outlined: (MethodReference) -> Method?,
    val pageReads: List<PageRead>,
    val shortLists: List<Method>,
    val lambda: Int,
    val lambdaField: FieldReference,
    val state: FieldReference,
    val media: Method,
)

private class OwnPost(val result: Int, val answer: Int, val gate: Int, val flag: Int)
private class PageRead(val lookup: String, val field: FieldReference?)
private class PageIndex(val index: FieldReference, val menuState: FieldReference)

private fun BytecodePatchContext.offerDownloadOnEveryPost() {
    val menuFound = findFeedMenu()
    val helper = menuFound.helper
    val eligible = menuFound.eligible
    val builder = menuFound.builder
    val outlined = menuFound.outlined
    val others = menuFound.others
    val own = builder.ownPost(eligible, others, outlined)

    val hooked = mutable(builder)
    val keep = listOf(others.rows, own.flag, own.answer)
    listOf(others.at, own.gate + 1, own.result + 1).forEach { menuFound.helperAt(hooked, it, keep) }

    val type = helper.type
    val handlers = helper.methods.filter {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" &&
            it.parameterTypes.map(Any::toString) == listOf(OPTION)
    }
    val handler = handlers.singleOrNull()
        ?: throw PatchException("$PATCH: expected one option handler in $type, found ${handlers.size}")
    val media = menuFound.media
    val activities = helper.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == FRAGMENT_ACTIVITY }
    val activity = activities.singleOrNull()
        ?: throw PatchException("$PATCH: expected one $FRAGMENT_ACTIVITY field in $type, found ${activities.size}")

    val carousel = pandoGetter(PATCH, MEDIA, "carousel_media", LIST)
    val page = pageIndex(menuFound.pageReads, carousel, helper)
    val menu = mutable(handler)
    menu.requireLocals(PATCH, 3)

    val bridges = mutableClassDefBy(INSTAGRAM_MEDIA)
    fun bridge(name: String, returns: String) = bridges.methods.singleOrNull {
        it.name == name && AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == returns &&
            it.parameterTypes.map(Any::toString) == listOf("Ljava/lang/Object;")
    } ?: throw PatchException("$PATCH: $INSTAGRAM_MEDIA has no static $returns $name(Object)")

    val postOf = bridge("feedMenuMedia", "Ljava/lang/Object;")
    val itemStateOf = bridge("feedMenuItemState", "Ljava/lang/Object;")
    val indexOf = bridge("carouselIndex", "I")
    val rowStub = bridges.methods.singleOrNull {
        it.name == "addDownloadRow" && AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" &&
            it.parameterTypes.map(Any::toString) == listOf("Ljava/lang/Object;", ARRAY_LIST)
    } ?: throw PatchException("$PATCH: $INSTAGRAM_MEDIA has no static addDownloadRow(Object, ArrayList)")

    val shortList = menuFound.shortLists.singleOrNull() ?: throw PatchException(
        "$PATCH: expected one short feed menu list, found ${menuFound.shortLists.size}",
    )
    val kept = mutable(shortList)
    kept.requireLocals(PATCH, 2)
    val keptCode = kept.code()
    val returns = keptCode.indices.filter { keptCode[it].opcode == Opcode.RETURN_OBJECT }
    if (returns.isEmpty()) throw PatchException("$PATCH: ${kept.definingClass}->${kept.name} never returns its list")
    returns.map { (keptCode[it] as OneRegisterInstruction).registerA }.firstOrNull { it > 15 }?.let {
        throw PatchException("$PATCH: ${kept.definingClass}->${kept.name} returns in v$it, out of range")
    }

    val writeBridges = mediaBridges(PATCH)
    val writeImageBridges = imageBridges(PATCH)
    val writeCarouselBridge = carouselBridge(PATCH)

    for (index in returns.reversed()) {
        val list = (keptCode[index] as OneRegisterInstruction).registerA
        val spare = if (list == 0) 1 else 0
        kept.addInstructionsAtControlFlowLabel(
            index,
            """
                sget-object v$spare, $DOWNLOAD
                invoke-static { v$list, v$spare }, $ALLOW_POST
                move-result-object v$list
            """,
        )
    }

    val rows = others.rows
    menuFound.helperAt(hooked, others.at, keep).let { (held, load) ->
        hooked.addInstructionsAtControlFlowLabel(others.at, "$load\ninvoke-static { v$held, v$rows }, $OFFER_POST")
    }
    menuFound.helperAt(hooked, own.gate + 1, keep).let { (held, load) ->
        hooked.addInstructions(own.gate + 1, "$load\ninvoke-static { v${own.flag}, v$held }, $OWN_POST_ROW\nmove-result v${own.flag}")
    }
    menuFound.helperAt(hooked, own.result + 1, keep).let { (held, load) ->
        hooked.addInstructions(own.result + 1, "$load\ninvoke-static { v${own.answer}, v$held }, $OWN_POST\nmove-result v${own.answer}")
    }

    menu.addInstructionsWithLabels(
        0,
        """
            move-object/from16 v0, p1
            sget-object v1, $DOWNLOAD
            if-ne v0, v1, :handle
            move-object/from16 v0, p0
            invoke-static { v0 }, $type->${media.name}($type)$MEDIA
            move-result-object v1
            iget-object v2, v0, $type->${activity.name}:$FRAGMENT_ACTIVITY
            iget-object v0, v0, ${page.menuState}
            invoke-static { v1, v0, v2 }, $SAVE_POST
            move-result v0
            if-eqz v0, :handle
            return-void
        """,
        ExternalLabel("handle", menu.getInstruction(0)),
    )

    postOf.addInstructions(
        0,
        """
            check-cast p0, $type
            invoke-static { p0 }, $type->${media.name}($type)$MEDIA
            move-result-object p0
            return-object p0
        """,
    )
    itemStateOf.addInstructions(
        0,
        """
            check-cast p0, $type
            iget-object p0, p0, ${page.menuState}
            return-object p0
        """,
    )
    indexOf.addInstructions(
        0,
        """
            check-cast p0, ${page.index.definingClass}
            iget p0, p0, ${page.index}
            return p0
        """,
    )
    val adderParams = others.adder.parameterTypes.map(Any::toString)
    val n = adderParams.size
    val tempReg = n
    val argSetup = adderParams.mapIndexed { i, paramType ->
        when (paramType) {
            others.stateType -> "iget-object v$i, p0, ${menuFound.state}"
            others.kind.type -> "sget-object v$i, ${others.kind}"
            OPTION -> "sget-object v$i, $DOWNLOAD"
            CHAR_SEQUENCE -> """
                iget-object v$i, p0, ${menuFound.state}
                iget-object v$i, v$i, ${others.context}
                invoke-virtual { v$i }, Landroid/content/Context;->getResources()Landroid/content/res/Resources;
                move-result-object v$i
                const v$tempReg, ${others.label}
                invoke-virtual { v$i, v$tempReg }, Landroid/content/res/Resources;->getString(I)Ljava/lang/String;
                move-result-object v$i
            """.trimIndent()
            ARRAY_LIST -> "move-object/from16 v$i, p1"
            else -> "const/4 v$i, 0x0"
        }
    }.joinToString("\n")

    bridges.methods.remove(rowStub)
    val replacedRowStub = ImmutableMethod(
        rowStub.definingClass,
        rowStub.name,
        rowStub.parameters,
        rowStub.returnType,
        rowStub.accessFlags,
        rowStub.annotations,
        rowStub.hiddenApiRestrictions,
        ImmutableMethodImplementation(n + 3, emptyList(), null, null),
    ).toMutable().apply {
        addInstructions(
            0,
            """
                check-cast p0, $type
                $argSetup
                invoke-static/range { v0 .. v${n - 1} }, ${others.adder}
                return-void
            """.trimIndent(),
        )
    }
    bridges.methods.add(replacedRowStub)

    writeBridges()
    writeImageBridges()
    writeCarouselBridge()
}

private fun BytecodePatchContext.findFeedMenu(): FeedMenu {
    val helpers = mutableListOf<ClassDef>()
    val loaders = mutableListOf<Method>()
    val shortLists = mutableListOf<Method>()
    val pageReads = mutableListOf<PageRead>()
    val loading = classesLoadingString("DOWNLOAD").ifEmpty { emptyList() }
    val downloading = classesLoadingString(ELIGIBILITY_PATH).mapTo(HashSet()) { it.type }
    val paging = classesCallingInto(MEDIA_EXT).mapTo(HashSet()) { it.type }

    classDefForEach { classDef ->
        if (classDef.originalName() == FEED_HELPER_NAME) helpers += classDef
        val type = classDef.type
        classDef.methods.forEach { method ->
            if (method.code().any { it.opcode == Opcode.SGET_OBJECT && it.referenceText() == DOWNLOAD }) {
                loaders += method
            }
            if (method.isShortMenuList()) shortLists += method
            if (type in paging) pageReads += method.pageReads()
        }
    }
    val helper = helpers.singleOrNull() ?: throw PatchException(
        "$PATCH: expected one $FEED_HELPER_NAME, found ${helpers.size}",
    )
    val eligible = downloadCheck()
    val states = helper.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) }.mapTo(HashSet()) { it.type }
    val builders = loaders.filter { it.calls(eligible) && it.addsRowOfAStateIn(states) }
    val builder = builders.singleOrNull() ?: throw PatchException(
        "$PATCH: expected one feed menu builder adding Download, found ${builders.size}",
    )
    val outlined = { call: MethodReference -> classDefByOrNull(call.definingClass)?.methods?.firstOrNull { it.isTargetOf(call) } }
    val others = builder.othersRow(eligible, outlined)
    if (!AccessFlags.PUBLIC.isSet(helper.accessFlags)) throw PatchException("$PATCH: ${helper.type} isn't public")
    val (lambda, lambdaField) = helperField(builder, helper)
    val stateFields = helper.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == others.stateType }
    val state = stateFields.singleOrNull() ?: throw PatchException(
        "$PATCH: expected one ${others.stateType} field in ${helper.type}, found ${stateFields.size}",
    )
    if (!AccessFlags.PUBLIC.isSet(state.accessFlags)) throw PatchException("$PATCH: ${helper.type}->${state.name} isn't public")
    val media = postGetter(helper)
    if (!AccessFlags.PUBLIC.isSet(media.accessFlags)) throw PatchException("$PATCH: ${helper.type}->${media.name} isn't public")
    if (!publicField(others.context, static = false)) throw PatchException("$PATCH: ${others.context} isn't public")
    if (!publicField(others.kind, static = true)) throw PatchException("$PATCH: ${others.kind} isn't public static")

    return FeedMenu(
        helper, eligible, builder, others, outlined, pageReads, shortLists, lambda, lambdaField,
        ImmutableFieldReference(state.definingClass, state.name, state.type), media,
    )
}

private fun BytecodePatchContext.downloadCheck(): Method {
    val flowLoaders = classesLoadingString(ELIGIBILITY_PATH).flatMap { it.methods }.filter { method ->
        !(method.parameterTypes.map(Any::toString) == listOf("I") && method.returnType == STRING) &&
            loadsString(method, ELIGIBILITY_PATH)
    }
    val flow = flowLoaders.singleOrNull()
        ?: throw PatchException("$PATCH: expected 1 download flow loading \"$ELIGIBILITY_PATH\", found ${flowLoaders.size}")
    val asked = flow.code().mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
        .filter { it.definingClass == flow.definingClass }
    val checks = classDefBy(flow.definingClass).methods.filter { method ->
        val takes = method.parameterTypes.map(Any::toString)
        method.returnType == "Z" && takes.size == 2 && USER_SESSION in takes &&
            takes.all { it.startsWith("L") } && asked.any { method.isTargetOf(it) }
    }
    return checks.singleOrNull()
        ?: throw PatchException("$PATCH: expected 1 download check on ${flow.definingClass}, found ${checks.size}")
}

private fun postGetter(helper: ClassDef): Method {
    val type = helper.type
    val getters = helper.methods.filter { method ->
        AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == MEDIA &&
            method.parameterTypes.map(Any::toString) == listOf(type) &&
            method.code().any { (it as? ReferenceInstruction)?.reference.let { f -> f is FieldReference && f.definingClass == type } }
    }
    return getters.singleOrNull()
        ?: throw PatchException("$PATCH: expected one post getter in $type, found ${getters.size}")
}

private fun BytecodePatchContext.helperField(builder: Method, helper: ClassDef): Pair<Int, FieldReference> {
    val static = AccessFlags.STATIC.isSet(builder.accessFlags)
    val lambdaType = if (static) builder.parameterTypes.firstOrNull()?.toString() else builder.definingClass
    val code = builder.code()
    val fields = code.indices.mapNotNull { index ->
        val read = code.getOrNull(index - 1) ?: return@mapNotNull null
        val field = (read as? ReferenceInstruction)?.reference as? FieldReference ?: return@mapNotNull null
        field.takeIf {
            code[index].opcode == Opcode.CHECK_CAST && code[index].referenceText() == helper.type && read.opcode == Opcode.IGET_OBJECT &&
                field.definingClass == lambdaType && (read as TwoRegisterInstruction).registerA == (code[index] as OneRegisterInstruction).registerA
        }
    }.distinctBy { it.toString() }
    val field = fields.singleOrNull() ?: throw PatchException(
        "$PATCH: ${builder.definingClass}->${builder.name} reads ${helper.type} from ${fields.size} lambda fields",
    )
    val registers = builder.implementation?.registerCount ?: 0
    val words = builder.parameterTypes.sumOf { if (it.toString() == "J" || it.toString() == "D") 2 else 1 } + if (static) 0 else 1
    return registers - words to field
}

private fun FeedMenu.helperAt(builder: Method, index: Int, keep: Collection<Int> = emptyList()): Pair<Int, String> {
    val flow = ControlFlow.of(builder)
    val code = flow.instructions
    val reached = BooleanArray(code.size)
    val queue = ArrayDeque<Int>()
    code.indices.filter { code[it].writes(lambda) }.forEach { queue += flow.normal[it] + flow.exceptional[it] }
    while (queue.isNotEmpty()) {
        val next = queue.removeFirst()
        if (reached[next]) continue
        reached[next] = true
        queue += flow.normal[next] + flow.exceptional[next]
    }
    if (reached[index]) throw PatchException("$PATCH: write of lambda v$lambda reaches $index")
    val live = RegisterLiveness.of(builder).liveInto(index)
    val free = (0..15).firstOrNull { it !in live && it !in keep && it != lambda }
        ?: throw PatchException("$PATCH: no free register under v16 at $index")
    return free to "move-object/from16 v$free, v$lambda\niget-object v$free, v$free, $lambdaField"
}

private fun BytecodePatchContext.publicField(field: FieldReference, static: Boolean): Boolean {
    val owner = classDefByOrNull(field.definingClass) ?: return false
    return AccessFlags.PUBLIC.isSet(owner.accessFlags) && owner.fields.any {
        it.name == field.name && it.type == field.type && AccessFlags.PUBLIC.isSet(it.accessFlags) &&
            AccessFlags.STATIC.isSet(it.accessFlags) == static
    }
}

private fun Instruction.readsLabel(outlined: (MethodReference) -> Method?): Boolean {
    val call = methodReference() ?: return false
    if (call.toString() == GET_STRING) return true
    if (opcode !in STATIC_CALLS || call.returnType != STRING || call.parameterTypes.map(Any::toString) != listOf(RESOURCES, "I")) return false
    val body = outlined(call) ?: return false
    val registers = body.implementation?.registerCount ?: return false
    val code = body.code().filter { it.opcode != Opcode.NOP }
    val read = code.indices.singleOrNull { code[it].referenceText() == GET_STRING } ?: return false
    val result = (code.getOrNull(read + 1)?.takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT } as? OneRegisterInstruction)?.registerA ?: return false
    val last = code.last()
    return AccessFlags.STATIC.isSet(body.accessFlags) && code[read].argumentRegisters() == listOf(registers - 2, registers - 1) &&
        code.none { it is OffsetInstruction } && (read + 2 until code.size - 1).none { code[it].writes(result) } &&
        last.opcode == Opcode.RETURN_OBJECT && (last as OneRegisterInstruction).registerA == result
}

private fun Method.othersRow(eligible: Method, outlined: (MethodReference) -> Method? = { null }): OthersRow {
    val code = code()
    val where = "$definingClass->$name"
    val row = code.indices.singleOrNull { code[it].opcode == Opcode.SGET_OBJECT && code[it].referenceText() == DOWNLOAD }
        ?: throw PatchException("$PATCH: $where doesn't load Download once")
    val check = code.indices.singleOrNull { code[it].calls(eligible) }
        ?: throw PatchException("$PATCH: $where doesn't call download check once")
    val add = (row + 1 until code.size).firstOrNull { index ->
        val call = code[index].methodReference() ?: return@firstOrNull false
        val types = call.parameterTypes.map(Any::toString)
        code[index].opcode in STATIC_CALLS && call.returnType == "V" &&
            OPTION in types && CHAR_SEQUENCE in types && ARRAY_LIST in types && call.definingClass in types
    } ?: throw PatchException("$PATCH: $where never adds Download row")
    val adder = code[add].methodReference()!!
    val stateType = adder.definingClass
    val parameters = adder.parameterTypes.map(Any::toString)
    val address = IntArray(code.size + 1)
    code.forEachIndexed { index, instruction -> address[index + 1] = address[index] + instruction.codeUnits }
    fun target(index: Int) = address.indexOf(address[index] + (code[index] as OffsetInstruction).codeOffset)
    val at = if (code.getOrNull(add + 1)?.opcode in GOTOS) add + 2 else {
        val owner = (check - 1 downTo 0).firstOrNull { code[it].jumps() && target(it) > add }
            ?: throw PatchException("$PATCH: in $where nothing before check jumps past Download row")
        target(owner)
    }
    val block = row..add
    val kinds = block.mapNotNull { index ->
        (code[index].takeIf { it.opcode == Opcode.SGET_OBJECT } as? ReferenceInstruction)?.reference as? FieldReference
    }.filter { it.type in parameters && it.type != OPTION }
    val kind = kinds.singleOrNull() ?: throw PatchException("$PATCH: expected one row kind, found ${kinds.size}")
    val contexts = block.mapNotNull { index ->
        (code[index].takeIf { it.opcode == Opcode.IGET_OBJECT } as? ReferenceInstruction)?.reference as? FieldReference
    }.filter { it.definingClass == stateType && it.type == CONTEXT }
    val context = contexts.singleOrNull() ?: throw PatchException("$PATCH: expected one Context field")
    val read = block.singleOrNull { code[it].readsLabel(outlined) }
        ?: throw PatchException("$PATCH: Download row's label isn't read once")
    val id = code[read].argumentRegisters()[1]
    val label = (read - 1 downTo row).firstOrNull { code[it].writes(id) }?.let { code[it] as? NarrowLiteralInstruction }?.narrowLiteral
        ?: throw PatchException("$PATCH: Download row's label isn't a resource")

    val use = (at until code.size).firstOrNull { index ->
        val types = code[index].methodReference()?.parameterTypes?.map(Any::toString) ?: return@firstOrNull false
        code[index].opcode in STATIC_CALLS && stateType in types && ARRAY_LIST in types
    } ?: throw PatchException("$PATCH: no row after Download takes state and list")
    val types = code[use].methodReference()!!.parameterTypes.map(Any::toString)
    val rows = code[use].argumentRegisters()[types.indexOf(ARRAY_LIST)]
    if (rows > 15 || (at until use).any { code[it].writes(rows) }) {
        throw PatchException("$PATCH: list v$rows isn't usable at $at")
    }
    return OthersRow(at, rows, stateType, adder, kind, context, label)
}

private fun Method.ownPost(eligible: Method, found: OthersRow, outlined: (MethodReference) -> Method? = { null }): OwnPost {
    val code = code()
    val where = "$definingClass->$name"
    val check = code.indices.singleOrNull { code[it].calls(eligible) }
        ?: throw PatchException("$PATCH: $where doesn't call download check once")
    val result = check + 1
    if (code.getOrNull(result)?.opcode != Opcode.MOVE_RESULT) throw PatchException("$PATCH: $where drops check answer")
    val answer = (code[result] as OneRegisterInstruction).registerA
    if (code.getOrNull(result + 1)?.opcode != Opcode.IF_EQZ || (code[result + 1] as OneRegisterInstruction).registerA != answer) {
        throw PatchException("$PATCH: $where doesn't branch on check answer")
    }
    val gate = (result + 2 until code.size).firstOrNull { code[it] is OffsetInstruction || code[it].readsFlagOf(found.stateType) }
        ?.takeIf { code[it].opcode == Opcode.IGET_BOOLEAN }
        ?: throw PatchException("$PATCH: no state flag read after check")
    val flag = (code[gate] as TwoRegisterInstruction).registerA
    val branch = (gate + 1 until code.size).firstOrNull { code[it] is OffsetInstruction || code[it].writes(flag) }
    val row = when {
        branch == null -> -1
        code[branch].opcode == Opcode.IF_EQZ && (code[branch] as OneRegisterInstruction).registerA == flag ->
            code.target(branch).takeIf { it > branch }?.let { rowPastAClearedSkip(code, gate, branch, it) } ?: -1
        else -> rowPastTheSheetCheck(code, gate, flag, outlined)
    }
    if (row < 0 || row >= found.at || code[row].opcode != Opcode.SGET_OBJECT || code[row].referenceText() != DOWNLOAD) {
        throw PatchException("$PATCH: state flag doesn't lead to Download row")
    }
    return OwnPost(result, answer, gate, flag)
}

private fun rowPastAClearedSkip(code: List<Instruction>, gate: Int, branch: Int, landed: Int): Int {
    val skip = code[landed]
    if (skip.opcode != Opcode.IF_NEZ) return landed
    val cleared = (skip as OneRegisterInstruction).registerA
    val set = (branch - 1 downTo gate + 1).firstOrNull { code[it].writes(cleared) } ?: return landed
    val zero = code[set].opcode in ZERO_LOADS && (code[set] as NarrowLiteralInstruction).narrowLiteral == 0
    return if (zero && code.target(landed) > landed + 1) landed + 1 else landed
}

private fun rowPastTheSheetCheck(code: List<Instruction>, gate: Int, flag: Int, outlined: (MethodReference) -> Method?): Int {
    val asked = code.getOrNull(gate + 1)?.methodReference() ?: return -1
    if (asked.returnType != "Z" || asked.parameterTypes.lastOrNull()?.toString() != "Z" || code[gate + 1].argumentRegisters().lastOrNull() != flag) return -1
    val answer = (code.getOrNull(gate + 2)?.takeIf { it.opcode == Opcode.MOVE_RESULT } as? OneRegisterInstruction)?.registerA ?: return -1
    val skip = code.getOrNull(gate + 3)
    if (skip?.opcode != Opcode.IF_NEZ || (skip as OneRegisterInstruction).registerA != answer || code.target(gate + 3) <= gate + 4) return -1
    return if (outlined(asked)?.answersNoOnANo() == true) gate + 4 else -1
}

private fun Method.answersNoOnANo(): Boolean {
    if (!AccessFlags.STATIC.isSet(accessFlags) && !AccessFlags.PRIVATE.isSet(accessFlags) && !AccessFlags.FINAL.isSet(accessFlags)) return false
    val registers = implementation?.registerCount ?: return false
    val code = code()
    val first = code.indexOfFirst { it is OffsetInstruction }
    if (first < 0 || code[first].opcode != Opcode.IF_EQZ || (code[first] as OneRegisterInstruction).registerA != registers - 1) return false
    val landed = code[code.target(first)]
    if (landed.opcode != Opcode.RETURN) return false
    val answer = (landed as OneRegisterInstruction).registerA
    val set = (first - 1 downTo 0).firstOrNull { code[it].writes(answer) } ?: return false
    return code[set].opcode in ZERO_LOADS && (code[set] as NarrowLiteralInstruction).narrowLiteral == 0
}

private fun Method.pageReads(): List<PageRead> {
    val code = code()
    return code.indices.mapNotNull { at ->
        val call = code[at].methodReference() ?: return@mapNotNull null
        if (code[at].opcode !in STATIC_CALLS || call.definingClass != MEDIA_EXT || call.returnType != MEDIA ||
            call.parameterTypes.map(Any::toString) != listOf(MEDIA, "I")
        ) return@mapNotNull null
        val index = code[at].argumentRegisters()[1]
        val read = (at - 1 downTo maxOf(0, at - 4)).firstOrNull { code[it].writes(index) }
            ?.let { code[it].takeIf { ins -> ins.opcode == Opcode.IGET } as? ReferenceInstruction }
        PageRead(call.name, read?.reference as? FieldReference)
    }
}

private fun BytecodePatchContext.pageIndex(reads: List<PageRead>, carousel: Method, helper: ClassDef): PageIndex {
    val lookups = classDefBy(MEDIA_EXT).methods.filter {
        AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == MEDIA &&
            it.parameterTypes.map(Any::toString) == listOf(MEDIA, "I") && it.calls(carousel)
    }
    val lookup = lookups.singleOrNull() ?: throw PatchException("$PATCH: expected one carousel page lookup, found ${lookups.size}")
    fun menuState(type: String) = helper.fields.singleOrNull { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == type }
    val fields = reads.filter { it.lookup == lookup.name }.mapNotNull { it.field }.filter { it.type == "I" && menuState(it.definingClass) != null }
    val ranked = fields.groupBy { it.toString() }.values.sortedByDescending { it.size }
    val top = ranked.firstOrNull() ?: throw PatchException("$PATCH: no carousel page field found")
    val index = top.first()
    val state = menuState(index.definingClass)!!
    if (!AccessFlags.PUBLIC.isSet(state.accessFlags)) throw PatchException("$PATCH: ${helper.type}->${state.name} isn't public")
    return PageIndex(index, ImmutableFieldReference(state.definingClass, state.name, state.type))
}

private fun Method.isShortMenuList(): Boolean =
    AccessFlags.STATIC.isSet(accessFlags) && returnType == LIST && parameterTypes.map(Any::toString) == listOf("Z") &&
        code().mapNotNull { it.referenceText() }.let { WHY_OPTION in it && REPORT_OPTION in it }

private fun Method.addsRowOfAStateIn(states: Set<String>): Boolean = code().any { instruction ->
    val call = instruction.methodReference() ?: return@any false
    val types = call.parameterTypes.map(Any::toString)
    instruction.opcode in STATIC_CALLS && call.returnType == "V" && call.definingClass in states && call.definingClass in types &&
        OPTION in types && CHAR_SEQUENCE in types && ARRAY_LIST in types
}

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()
private fun Instruction.jumps(): Boolean = this is OffsetInstruction && opcode !in PAYLOAD_READS
private fun Instruction.readsFlagOf(stateType: String): Boolean =
    opcode == Opcode.IGET_BOOLEAN && ((this as ReferenceInstruction).reference as FieldReference).definingClass == stateType
private fun Instruction.argumentRegisters(): List<Int> = when (this) {
    is RegisterRangeInstruction -> List(registerCount) { startRegister + it }
    is Instruction35c -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    else -> emptyList()
}
private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()
private fun Instruction.methodReference(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference
private fun Instruction.calls(method: Method): Boolean {
    val ref = methodReference() ?: return false
    return ref.definingClass == method.definingClass && ref.name == method.name &&
        ref.returnType == method.returnType && ref.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString)
}
private fun Method.calls(method: Method): Boolean = code().any { it.calls(method) }
private fun Method.isTargetOf(call: MethodReference): Boolean =
    definingClass == call.definingClass && name == call.name && returnType == call.returnType &&
        parameterTypes.map(Any::toString) == call.parameterTypes.map(Any::toString)
private fun Instruction.writes(register: Int): Boolean {
    if (!opcode.setsRegister()) return false
    val first = (this as? OneRegisterInstruction)?.registerA ?: return false
    return first == register || (opcode.setsWideRegister() && first + 1 == register)
}
private fun List<Instruction>.target(index: Int): Int {
    val addr = IntArray(size + 1)
    forEachIndexed { i, ins -> addr[i + 1] = addr[i] + ins.codeUnits }
    return addr.indexOf(addr[index] + (this[index] as OffsetInstruction).codeOffset)
}
private fun BytecodePatchContext.mutable(method: Method): MutableMethod =
    mutableClassDefBy(method.definingClass).methods.single {
        it.name == method.name && it.returnType == method.returnType &&
            it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString)
    }
