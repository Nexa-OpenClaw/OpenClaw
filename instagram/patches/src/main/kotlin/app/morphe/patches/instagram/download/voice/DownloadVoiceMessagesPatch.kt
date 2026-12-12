package app.morphe.patches.instagram.download.voice

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.download.MEDIA
import app.morphe.patches.instagram.download.direct.findSaveFlag
import app.morphe.patches.instagram.download.direct.hookDirectSaveMenu
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesHolding
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.settings.customizationSettingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.freeLocalsAt
import app.morphe.util.parameterRegister
import app.morphe.util.parameterRegisterNumber
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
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
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation

private const val PATCH = "Download voice messages"
private const val VOICE_MESSAGE = "$EXTENSION_PACKAGE/download/VoiceMessage;"
private const val SAVE_VOICE = "$VOICE_MESSAGE->save(Landroid/content/Context;Ljava/lang/Object;)Z"
private const val AUDIO_BRIDGE = "audio"
private const val VIEW_MODE_BRIDGE = "viewMode"

private const val AUDIO_SOURCE = "prepare audio source link"
private const val VIEW_MODE_KEY = "view_mode"
private const val WAVEFORM_KEY = "waveform_data"
private const val MEDIA_SAVER = "DirectThreadMediaSaver"
private const val SAVER_CHECK = "Invalid message contentType: "

private const val OBJECT = "Ljava/lang/Object;"
private const val STRING = "Ljava/lang/String;"
private const val ACTIVITY = "Landroid/app/Activity;"
private const val PLAYER_REACH = 40
private val SCHEMA_NAME = Regex("[A-Za-z0-9_.-]+")

@Suppress("unused")
val downloadVoiceMessagesPatch = bytecodePatch(
    name = PATCH,
    description = "Save voice messages from DM chats. Toggle in Settings > Customization > Download.",
    default = true,
) {
    category("Downloads")
    dependsOn(instagramExtensionPatch, customizationSettingsPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        val found = findVoiceMessages()
        hookDirectSaveMenu()
        applyVoiceMessages(found)
    }
}

private fun refuse(why: String): Nothing = throw PatchException("$PATCH: $why")

private class VoiceSaver(
    val method: MutableMethod,
    val saver: Int,
    val request: Int,
    val message: FieldReference,
    val activity: FieldReference,
    val free: List<Int>,
)

private class TreeRead(val schema: String, val type: Int, val call: MethodReference)

private class VoiceReads(
    val message: String,
    val voice: FieldReference,
    val media: FieldReference,
    val steps: List<MethodReference>,
    val source: FieldReference,
    val address: Instruction,
    val viewMode: FieldReference,
    val tree: TreeRead? = null,
)

private class VoiceMessages(val saver: VoiceSaver, val reads: VoiceReads)

private fun BytecodePatchContext.findVoiceMessages(): VoiceMessages {
    stubs()
    val (message, _) = findSaveFlag()
    val reads = findVoiceReads(message)
    val saver = findVoiceSaver(message)
    return VoiceMessages(saver, reads)
}

private fun BytecodePatchContext.findVoiceReads(message: String): VoiceReads {
    val players = classesHolding(AUDIO_SOURCE).flatMap { host -> host.methods.filter { AUDIO_SOURCE in it.strings() } }
    val player = players.singleOrNull() ?: refuse("expected one method loading \"$AUDIO_SOURCE\", found ${players.size}")
    val code = player.code()
    val from = code.indexOfFirst { (it.reference() as? StringReference)?.string == AUDIO_SOURCE }

    fun next(after: Int, what: String, test: (Instruction) -> Boolean): Int =
        (after + 1..minOf(after + 6, code.lastIndex)).firstOrNull { test(code[it]) } ?: refuse("player doesn't read $what")

    val voiceAt = next(from, "voice media") {
        it.opcode == Opcode.IGET_OBJECT && it.field()?.definingClass == message && it.field()!!.type.startsWith("L")
    }
    val voice = code[voiceAt].field()!!
    val voiceHeld = (code[voiceAt] as TwoRegisterInstruction).registerA
    val reach = voiceAt + 1..minOf(voiceAt + PLAYER_REACH, code.lastIndex)
    val mediaAt = reach.filter {
        code[it].opcode == Opcode.IGET_OBJECT && (code[it] as TwoRegisterInstruction).registerB == voiceHeld &&
            code[it].field()?.let { field -> field.definingClass == voice.type && field.type == MEDIA } == true
    }.singleOrNull() ?: refuse("player doesn't read voice media's media")

    fun step(after: Int, arg: Int, what: String): Int {
        val at = next(after, what) {
            it.opcode == Opcode.INVOKE_STATIC && it.arguments() == listOf(arg) && it.call()!!.returnType.startsWith("L") ||
                what == "audio model" && (it.readsTree(arg) || it.readsTreeThroughHelper(arg))
        }
        if (code.getOrNull(at + 1)?.opcode != Opcode.MOVE_RESULT_OBJECT) refuse("player doesn't keep $what")
        return at
    }

    val mediaHeld = (code[mediaAt] as TwoRegisterInstruction).registerA
    val treeAt = step(mediaAt, mediaHeld, "audio model")
    val tree = when {
        code[treeAt].readsTree(mediaHeld) -> treeRead(code, mediaAt, treeAt)
        code[treeAt].readsTreeThroughHelper(mediaHeld) -> helperTreeRead(code, mediaAt, treeAt)
        else -> null
    }
    val audioAt = step(treeAt + 1, (code[treeAt + 1] as OneRegisterInstruction).registerA, "media audio")
    val audio = code[audioAt].call()!!.returnType
    val audioHeld = (code[audioAt + 1] as OneRegisterInstruction).registerA
    val sourceAt = (voiceAt + 1..audioAt).filter {
        code[it].opcode == Opcode.IGET_OBJECT && code[it].field()?.definingClass == audio &&
            (code[it] as TwoRegisterInstruction).registerB == audioHeld
    }.singleOrNull() ?: refuse("player doesn't read audio source")
    val source = code[sourceAt].field()!!
    val addressAt = next(sourceAt, "recording address") {
        it.isGetter(source.type) && it.call()!!.returnType == STRING &&
            it.arguments() == listOf((code[sourceAt] as TwoRegisterInstruction).registerA)
    }

    val parsers = classesHolding(VIEW_MODE_KEY, WAVEFORM_KEY).flatMap { host ->
        host.methods.filter { method ->
            VIEW_MODE_KEY in method.strings() &&
                method.code().any { it.opcode == Opcode.NEW_INSTANCE && (it.reference() as? TypeReference)?.type == voice.type }
        }
    }
    val parser = parsers.singleOrNull() ?: refuse("expected one parser of ${voice.type}, found ${parsers.size}")
    val parsed = parser.code()
    val key = parsed.indexOfFirst { (it.reference() as? StringReference)?.string == VIEW_MODE_KEY }
    val readAt = (key + 1..minOf(key + 6, parsed.lastIndex)).firstOrNull { parsed[it].opcode == Opcode.MOVE_RESULT_OBJECT }
        ?: refuse("parser doesn't read \"$VIEW_MODE_KEY\"")
    val value = (parsed[readAt] as OneRegisterInstruction).registerA
    val kept = parsed.filter {
        it.opcode == Opcode.IPUT_OBJECT && (it as TwoRegisterInstruction).registerA == value &&
            it.field()?.let { field -> field.definingClass == voice.type && field.type == STRING } == true
    }
    val viewMode = kept.singleOrNull()?.field() ?: refuse("expected one viewMode field on ${voice.type}, found ${kept.size}")
    val steps = listOf(tree?.call ?: code[treeAt].call()!!, code[audioAt].call()!!)
    return VoiceReads(message, voice, code[mediaAt].field()!!, steps, source, code[addressAt], viewMode, tree)
}

private fun Instruction.readsTree(from: Int): Boolean {
    val call = call() ?: return false
    return opcode == Opcode.INVOKE_VIRTUAL && call.definingClass == MEDIA && call.parameters() == listOf(STRING, "I") &&
        call.returnType.startsWith("L") && arguments().firstOrNull() == from
}

private fun Instruction.readsTreeThroughHelper(from: Int): Boolean {
    val call = call() ?: return false
    return opcode == Opcode.INVOKE_STATIC && call.parameters() == listOf(MEDIA, "I", "I") &&
        call.returnType.startsWith("L") && arguments().firstOrNull() == from
}

private fun treeRead(code: List<Instruction>, after: Int, at: Int): TreeRead {
    val (_, schemaHeld, typeHeld) = code[at].arguments()
    val schema = (code.lastWrite(after, at, schemaHeld)?.reference() as? StringReference)?.string?.takeIf { it.matches(SCHEMA_NAME) }
        ?: refuse("player doesn't load schema")
    val type = (code.lastWrite(after, at, typeHeld) as? NarrowLiteralInstruction)?.narrowLiteral
        ?: refuse("player doesn't load type id")
    return TreeRead(schema, type, code[at].call()!!)
}

private fun BytecodePatchContext.helperTreeRead(code: List<Instruction>, after: Int, at: Int): TreeRead {
    val called = code[at].call()!!
    val helper = classDefByOrNull(called.definingClass)?.methods?.singleOrNull {
        it.name == called.name && it.parameters() == called.parameters() && it.returnType == called.returnType
    } ?: refuse("missing model helper ${called.definingClass}->${called.name}")
    val body = helper.code()
    val media = helper.parameterRegisterNumber(0)
    val typeHeld = helper.parameterRegisterNumber(1)
    val reads = body.indices.filter { body[it].readsTree(media) && body[it].arguments()[2] == typeHeld }
    val read = reads.singleOrNull() ?: refuse("helper reads audio model ${reads.size} times")
    val schema = (body.lastWrite(-1, read, body[read].arguments()[1])?.reference() as? StringReference)?.string?.takeIf { it.matches(SCHEMA_NAME) }
        ?: refuse("helper doesn't load schema")
    val type = (code.lastWrite(after, at, code[at].arguments()[1]) as? NarrowLiteralInstruction)?.narrowLiteral
        ?: refuse("player doesn't load type id for helper")
    return TreeRead(schema, type, body[read].call()!!)
}

private fun List<Instruction>.lastWrite(after: Int, at: Int, register: Int): Instruction? = (after + 1 until at).lastOrNull { index ->
    val written = this[index]
    written is OneRegisterInstruction && written.registerA == register && written.opcode.setsRegister()
}?.let(this::get)

private fun BytecodePatchContext.findVoiceSaver(message: String): VoiceSaver {
    val savers = classesHolding(MEDIA_SAVER, SAVER_CHECK)
    val saver = savers.singleOrNull() ?: refuse("expected one $MEDIA_SAVER, found ${savers.size}")
    val statics = saver.methods.filter { AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" }
    val checkers = statics.filter { SAVER_CHECK in it.strings() }
    val checker = checkers.singleOrNull() ?: refuse("expected one checker in ${saver.type}, found ${checkers.size}")
    val entries = statics.filter { method ->
        method !== checker && method.parameters() == checker.parameters() &&
            method.code().any {
                it.call()?.let { call ->
                    call.definingClass == saver.type && call.name == checker.name && call.parameters() == checker.parameters()
                } == true
            }
    }
    val entry = entries.singleOrNull() ?: refuse("expected one entry in ${saver.type}, found ${entries.size}")
    val parameters = entry.parameters()
    val self = parameters.indices.singleOrNull { parameters[it] == saver.type } ?: refuse("entry doesn't take one saver")
    val requests = parameters.indices.mapNotNull { index ->
        val type = classDefByOrNull(parameters[index]) ?: return@mapNotNull null
        type.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == message }.singleOrNull()?.let { index to it }
    }
    val (request, held) = requests.singleOrNull() ?: refuse("expected one request holding message")
    val activity = saver.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == ACTIVITY }.singleOrNull()
        ?: refuse("expected one activity on ${saver.type}")
    val mutable = mutableClassDefBy(saver.type).methods.single {
        it.name == entry.name && it.parameters() == parameters && it.returnType == "V"
    }
    val free = mutable.freeLocalsAt(PATCH, 0, 2)
    return VoiceSaver(mutable, self, request, held, activity, free)
}

private fun BytecodePatchContext.applyVoiceMessages(found: VoiceMessages) {
    val saver = found.saver
    val (held, activity) = saver.free
    saver.method.addInstructionsWithLabels(
        0,
        """
            iget-object v$held, ${saver.method.parameterRegister(saver.request)}, ${saver.message}
            iget-object v$activity, ${saver.method.parameterRegister(saver.saver)}, ${saver.activity}
            invoke-static { v$activity, v$held }, $SAVE_VOICE
            move-result v$held
            if-eqz v$held, :instagram
            return-void
        """,
        ExternalLabel("instagram", saver.method.getInstruction(0)),
    )

    val reads = found.reads
    val address = reads.address.call()!!
    val tree = reads.tree
    val toTree = if (tree == null) "invoke-static { v1 }, ${reads.steps[0]}" else """
        const-string v2, "${tree.schema}"
        const v3, ${tree.type}
        invoke-virtual { v1, v2, v3 }, ${reads.steps[0]}
    """.trimIndent()

    replace(
        AUDIO_BRIDGE,
        if (tree == null) 2 else 4,
        """
            const/4 v0, 0x0
            if-eqz p0, :none
            instance-of v1, p0, ${reads.message}
            if-eqz v1, :none
            check-cast p0, ${reads.message}
            iget-object v1, p0, ${reads.voice}
            if-eqz v1, :none
            iget-object v1, v1, ${reads.media}
            if-eqz v1, :none
            $toTree
            move-result-object v1
            if-eqz v1, :none
            invoke-static { v1 }, ${reads.steps[1]}
            move-result-object v1
            if-eqz v1, :none
            iget-object v1, v1, ${reads.source}
            if-eqz v1, :none
            ${invoke(reads.address)} { v1 }, $address
            move-result-object v0
            :none
            return-object v0
        """,
    )
    replace(
        VIEW_MODE_BRIDGE,
        2,
        """
            const/4 v0, 0x0
            if-eqz p0, :none
            instance-of v1, p0, ${reads.message}
            if-eqz v1, :none
            check-cast p0, ${reads.message}
            iget-object v1, p0, ${reads.voice}
            if-eqz v1, :none
            iget-object v0, v1, ${reads.viewMode}
            :none
            return-object v0
        """,
    )
}

private fun invoke(call: Instruction) = if (call.opcode == Opcode.INVOKE_INTERFACE) "invoke-interface" else "invoke-virtual"

private fun BytecodePatchContext.stubs() {
    val extension = classDefByOrNull(VOICE_MESSAGE) ?: refuse("missing $VOICE_MESSAGE")
    for (name in listOf(AUDIO_BRIDGE, VIEW_MODE_BRIDGE)) {
        extension.methods.singleOrNull {
            it.name == name && it.parameters() == listOf(OBJECT) && it.returnType == STRING && AccessFlags.STATIC.isSet(it.accessFlags)
        } ?: refuse("$VOICE_MESSAGE missing static String $name(Object)")
    }
}

private fun BytecodePatchContext.replace(name: String, registers: Int, body: String) {
    val owner = mutableClassDefBy(VOICE_MESSAGE)
    val stub = owner.methods.single { it.name == name && it.parameters() == listOf(OBJECT) && it.returnType == STRING }
    val replacement = ImmutableMethod(
        stub.definingClass, stub.name, stub.parameters, stub.returnType, stub.accessFlags, stub.annotations,
        stub.hiddenApiRestrictions, ImmutableMethodImplementation(registers + 1, emptyList(), null, null),
    ).toMutable().apply {
        addInstructionsWithLabels(0, body.trimIndent())
    }
    owner.methods.remove(stub)
    owner.methods.add(replacement)
}

private fun Instruction.isGetter(type: String): Boolean {
    val call = call() ?: return false
    return (opcode == Opcode.INVOKE_VIRTUAL || opcode == Opcode.INVOKE_INTERFACE) &&
        call.definingClass == type && call.parameterTypes.isEmpty()
}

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
