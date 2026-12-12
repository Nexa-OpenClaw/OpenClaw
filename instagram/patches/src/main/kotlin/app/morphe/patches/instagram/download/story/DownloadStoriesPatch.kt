package app.morphe.patches.instagram.download.story

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.download.INSTAGRAM_MEDIA
import app.morphe.patches.instagram.download.MEDIA
import app.morphe.patches.instagram.download.imageBridges
import app.morphe.patches.instagram.download.mediaBridges
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.settings.customizationSettingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.originalName
import app.morphe.util.readOnly
import app.morphe.util.requireLocals
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ThreeRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val PATCH = "Download stories"
private const val STORY_DOWNLOAD = "$EXTENSION_PACKAGE/download/StoryDownload;"
private const val LABELS = "$STORY_DOWNLOAD->labels([Ljava/lang/CharSequence;)[Ljava/lang/CharSequence;"
private const val LABEL_LIST = "$STORY_DOWNLOAD->labelList(Ljava/util/List;)V"
private const val SAVE_STORY = "$STORY_DOWNLOAD->save(Ljava/lang/CharSequence;Ljava/lang/Object;)Z"
private const val BUILDING = "$STORY_DOWNLOAD->building(Ljava/lang/Object;)V"
private const val MENU_CLOSED = "$STORY_DOWNLOAD->menuClosed(Ljava/lang/Object;)V"
private const val DISMISS_LISTENER = "Landroid/content/DialogInterface\$OnDismissListener;"

private const val HELPER_NAME = "ReelOptionsOverflowHelper"
private const val REEL_ITEM = "Lcom/instagram/model/reels/ReelItem;"
private const val LABEL_ARRAY = "[Ljava/lang/CharSequence;"
private const val LABEL_LIST_TYPE = "Ljava/util/ArrayList;"
private const val LABEL = "Ljava/lang/CharSequence;"
private const val CLICK_LISTENER = "Landroid/content/DialogInterface\$OnClickListener;"
private val CLICK_PARAMETERS = listOf("Landroid/content/DialogInterface;", "I")

@Suppress("unused")
val downloadStoriesPatch = bytecodePatch(
    name = PATCH,
    description = "Download photos and videos from anyone's story via its menu. Toggle in Settings > Customization > Download.",
    default = true,
) {
    category("Downloads")
    dependsOn(instagramExtensionPatch, customizationSettingsPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        offerDownloadOnEveryStory()
    }
}

private fun BytecodePatchContext.offerDownloadOnEveryStory() {
    val helpers = mutableListOf<ClassDef>()
    val listeners = mutableListOf<Method>()
    classDefForEach { classDef ->
        if (classDef.originalName() == HELPER_NAME) helpers += classDef
        if (CLICK_LISTENER in classDef.interfaces) {
            listeners += classDef.methods.filter { method ->
                method.name == "onClick" && method.returnType == "V" &&
                    method.parameterTypes.map(Any::toString) == CLICK_PARAMETERS &&
                    method.readOnly().implementation?.instructions?.any {
                        (it.opcode == Opcode.INVOKE_STATIC || it.opcode == Opcode.INVOKE_STATIC_RANGE) &&
                            it.methodReference()?.returnType == LABEL_ARRAY
                    } == true
            }
        }
    }
    val helper = helpers.singleOrNull() ?: throw PatchException(
        "$PATCH: expected one $HELPER_NAME, found ${helpers.size}",
    )
    val type = helper.type
    val statics = helper.methods.filter { AccessFlags.STATIC.isSet(it.accessFlags) && it.implementation != null }
    val builders = statics.filter { it.returnType == LABEL_ARRAY && type in it.parameterTypes.map(Any::toString) }
    if (builders.isEmpty()) throw PatchException("$PATCH: $type builds no story menu from its labels")

    val handlers = statics.filter { method ->
        val parameters = method.parameterTypes.map(Any::toString)
        method.returnType == "V" && parameters.lastOrNull() == LABEL && type in parameters
    }
    if (handlers.isEmpty()) throw PatchException("$PATCH: $type handles no tapped label")

    val listBuilders = statics.filter { it.returnType == LABEL_LIST_TYPE && type in it.parameterTypes.map(Any::toString) }
    val returns = (builders + listBuilders).associateWith { builder ->
        builder.labelReturns().ifEmpty {
            throw PatchException("$PATCH: $type->${builder.name} never returns its labels")
        }
    }

    val story = instanceField(type, REEL_ITEM)
    val media = builders.flatMap { builder ->
        builder.implementation!!.instructions.mapNotNull { instruction ->
            if (instruction.opcode != Opcode.IGET_OBJECT) return@mapNotNull null
            val field = (instruction as ReferenceInstruction).reference as FieldReference
            if (field.definingClass == REEL_ITEM && field.type == MEDIA) "$REEL_ITEM->${field.name}:$MEDIA" else null
        }
    }.distinct().singleOrNull() ?: throw PatchException("$PATCH: story menu builders don't read one Media of a story")

    val storyMedia = mutableClassDefBy(INSTAGRAM_MEDIA).methods.singleOrNull {
        it.name == "storyMedia" && AccessFlags.STATIC.isSet(it.accessFlags) &&
            it.parameterTypes.map(Any::toString) == listOf("Ljava/lang/Object;")
    } ?: throw PatchException("$PATCH: $INSTAGRAM_MEDIA has no static storyMedia(Object)")

    val lookups = listeners.flatMap { it.labelLookups(type, builders) }
    val handled = handlers.map { mutable(it) }
    handled.forEach { it.requireLocals(PATCH, 2) }
    val writeVideoBridges = mediaBridges(PATCH)
    val writeImageBridges = imageBridges(PATCH)

    val menus = returns.keys.associateWith { builder ->
        val parameters = builder.parameterTypes.map(Any::toString)
        val words = parameters.sumOf { if (it == "J" || it == "D") 2 else 1 }
        builder.implementation!!.registerCount - words +
            parameters.take(parameters.indexOf(type)).sumOf { if (it == "J" || it == "D") 2 else 1 }
    }

    returns.forEach { (builder, found) ->
        val method = mutable(builder)
        val list = builder.returnType == LABEL_LIST_TYPE
        val hook = if (list) LABEL_LIST else LABELS
        found.sortedDescending().forEach { index ->
            val register = (method.getInstruction(index) as OneRegisterInstruction).registerA
            method.replaceInstruction(
                index,
                if (register > 15) "invoke-static/range { v$register .. v$register }, $hook" else "invoke-static { v$register }, $hook",
            )
            method.addInstructions(
                index + 1,
                if (list) "return-object v$register" else """
                    move-result-object v$register
                    return-object v$register
                """,
            )
        }
        val menu = menus.getValue(builder)
        method.addInstructions(
            0,
            if (menu > 15) "invoke-static/range { v$menu .. v$menu }, $BUILDING" else "invoke-static { v$menu }, $BUILDING",
        )
    }

    handled.forEach { method ->
        val parameters = method.parameterTypes.map(Any::toString)
        val first = method.implementation!!.registerCount - parameters.sumOf { if (it == "J" || it == "D") 2 else 1 }
        fun register(index: Int) = first + parameters.take(index).sumOf { if (it == "J" || it == "D") 2 else 1 }
        val dismiss = parameters.indexOf(DISMISS_LISTENER)
        val playOn = if (dismiss < 0) "" else """
            move-object/from16 v0, v${register(dismiss)}
            invoke-static { v0 }, $MENU_CLOSED
        """
        method.addInstructionsWithLabels(
            0,
            """
                move-object/from16 v0, v${register(parameters.lastIndex)}
                move-object/from16 v1, v${register(parameters.indexOf(type))}
                invoke-static { v0, v1 }, $SAVE_STORY
                move-result v0
                if-eqz v0, :handle
                $playOn
                return-void
            """,
            ExternalLabel("handle", method.getInstruction(0)),
        )
    }

    lookups.groupBy { it.method }.forEach { (listener, found) ->
        val method = mutable(listener)
        found.sortedByDescending { it.at }.forEach { lookup ->
            method.addInstructionsWithLabels(
                lookup.at + 1,
                """
                    invoke-static { v${lookup.label}, v${lookup.menu} }, $SAVE_STORY
                    move-result v${lookup.spare}
                    if-eqz v${lookup.spare}, :handle
                    return-void
                """,
                ExternalLabel("handle", method.getInstruction(lookup.at + 1)),
            )
        }
    }

    storyMedia.addInstructionsWithLabels(
        0,
        """
            check-cast p0, $type
            iget-object p0, p0, $story
            if-eqz p0, :none
            iget-object p0, p0, $media
            :none
            return-object p0
        """,
    )

    writeVideoBridges()
    writeImageBridges()
}

private class LabelLookup(val method: Method, val at: Int, val label: Int, val menu: Int, val spare: Int)

private fun Method.labelLookups(type: String, builders: List<Method>): List<LabelLookup> {
    val code = implementation?.instructions?.toList().orEmpty()
    val where = "$definingClass->$name"
    val calls = code.indices.filter { index ->
        val call = code[index].methodReference() ?: return@filter false
        call.definingClass == type && builders.any { builder ->
            builder.name == call.name && builder.parameterTypes.map(Any::toString) == call.parameterTypes.map(Any::toString)
        }
    }
    if (calls.isEmpty()) return emptyList()
    val address = IntArray(code.size + 1)
    code.forEachIndexed { index, instruction -> address[index + 1] = address[index] + instruction.codeUnits }
    val targets = code.indices.filter {
        code[it] is OffsetInstruction && code[it].opcode.name.let { name -> name.startsWith("if-") || name.startsWith("goto") }
    }.map { address.indexOf(address[it] + (code[it] as OffsetInstruction).codeOffset) }
    return calls.map { call ->
        val kept = code.getOrNull(call + 1)
        val lookup = code.getOrNull(call + 2)
        val next = code.getOrNull(call + 3)
        if (kept?.opcode != Opcode.MOVE_RESULT_OBJECT || lookup?.opcode != Opcode.AGET_OBJECT || next == null) {
            throw PatchException("$PATCH: $where doesn't look the tapped label up right after building labels at $call")
        }
        val array = (kept as OneRegisterInstruction).registerA
        lookup as ThreeRegisterInstruction
        val label = lookup.registerA
        val parameters = code[call].methodReference()!!.parameterTypes.map(Any::toString)
        val menu = code[call].argumentRegisters()[parameters.take(parameters.indexOf(type)).sumOf { if (it == "J" || it == "D") 2 else 1 }]
        val setsArray = next is TwoRegisterInstruction && next.opcode.setsRegister() && next.registerA == array && next.registerB != array ||
            next.opcode in setOf(Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST, Opcode.SGET_OBJECT) &&
            (next as OneRegisterInstruction).registerA == array
        if (lookup.registerB != array || label == array || menu == array || menu == label || label > 15 || menu > 15 || !setsArray) {
            throw PatchException("$PATCH: in $where lookup at ${call + 2} leaves no usable register")
        }
        if ((call + 1..call + 3).any { it in targets }) {
            throw PatchException("$PATCH: in $where a jump lands inside label lookup at $call")
        }
        LabelLookup(this, call + 2, label, menu, array)
    }
}

private fun Instruction.methodReference(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

private fun Instruction.argumentRegisters(): List<Int> = when (this) {
    is RegisterRangeInstruction -> List(registerCount) { startRegister + it }
    is Instruction35c -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    else -> emptyList()
}

private fun Method.labelReturns(): List<Int> =
    implementation?.instructions?.withIndex()?.filter { it.value.opcode == Opcode.RETURN_OBJECT }?.map { it.index }.orEmpty()

private fun BytecodePatchContext.instanceField(owner: String, type: String): String {
    val fields = classDefBy(owner).fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == type }
    val field = fields.singleOrNull()
        ?: throw PatchException("$PATCH: expected one $type field in $owner, found ${fields.size}")
    return "$owner->${field.name}:$type"
}

private fun BytecodePatchContext.mutable(method: Method): MutableMethod =
    mutableClassDefBy(method.definingClass).methods.single {
        it.name == method.name && it.returnType == method.returnType &&
            it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString)
    }
