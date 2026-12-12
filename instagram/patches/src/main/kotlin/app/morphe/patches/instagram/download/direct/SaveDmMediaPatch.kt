package app.morphe.patches.instagram.download.direct

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patches.instagram.download.MEDIA
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.settings.customizationSettingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.stringLoadedAt
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation

private const val PATCH = "Save chat photos and videos"
private const val DM_MEDIA_SAVE = "$EXTENSION_PACKAGE/download/DmMediaSave;"
private const val PLAIN_MEDIA_KEY = "media"
private const val OBJECT = "Ljava/lang/Object;"

@Suppress("unused")
val saveDmMediaPatch = bytecodePatch(
    name = PATCH,
    description = "Save photos and videos sent in DM chats. Toggle in Settings > Customization > Download.",
    default = true,
) {
    category("Downloads")
    dependsOn(instagramExtensionPatch, customizationSettingsPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        val found = findDmMediaReads()
        hookDirectSaveMenu()
        applyDmMediaReads(found)
    }
}

private class DmMediaReads(
    val messageClass: String,
    val plainMedia: FieldReference,
    val visual: FieldReference,
    val item: FieldReference,
)

private fun refuse(why: String): Nothing = throw PatchException("$PATCH: $why")

private fun BytecodePatchContext.findDmMediaReads(): DmMediaReads {
    val extension = classDefByOrNull(DM_MEDIA_SAVE) ?: refuse("missing $DM_MEDIA_SAVE")
    for ((name, returns) in listOf("hasPlainMedia" to "Z", "visualMedia" to OBJECT)) {
        extension.methods.singleOrNull {
            it.name == name && it.parameterTypes.map(Any::toString) == listOf(OBJECT) &&
                it.returnType == returns && AccessFlags.STATIC.isSet(it.accessFlags)
        } ?: refuse("$DM_MEDIA_SAVE missing static $returns $name(Object)")
    }

    val (messageClass, _) = findSaveFlag()
    val (mediaParse, viewModeStore) = findViewModeStore()
    val viewMode = (mediaParse.implementation!!.instructions.toList()[viewModeStore] as ReferenceInstruction).reference as FieldReference
    val visualMediaClass = viewMode.definingClass

    val parse = findMessageParser()
    val code = parse.implementation!!.instructions.toList()
    fun keyAt(key: String): Int = code.indices.filter { stringLoadedAt(code, it) == key }.singleOrNull()
        ?: refuse("message parser doesn't load \"$key\" once")
    fun storeAfter(key: String): Int = (keyAt(key) + 1 until code.size).firstOrNull { code[it].opcode == Opcode.IPUT_OBJECT }
        ?: refuse("message parser has no object store after \"$key\"")
    fun field(at: Int) = (code[at] as ReferenceInstruction).reference as FieldReference

    val plainMedia = field(storeAfter(PLAIN_MEDIA_KEY))
    val visual = field(storeAfter(VISUAL_MEDIA_KEY))
    val item = field(storeAfter(MEDIA_ITEM_KEY))

    if (plainMedia.type != MEDIA) refuse("message $PLAIN_MEDIA_KEY isn't $MEDIA")
    if (visual.type != visualMediaClass) refuse("message $VISUAL_MEDIA_KEY isn't $visualMediaClass")
    if (item.type != visualMediaClass) refuse("message $MEDIA_ITEM_KEY isn't $visualMediaClass")

    return DmMediaReads(messageClass, plainMedia, visual, item)
}

private fun BytecodePatchContext.applyDmMediaReads(found: DmMediaReads) {
    replace(
        "hasPlainMedia",
        listOf(OBJECT),
        "Z",
        2,
        """
            const/4 v0, 0x0
            if-eqz p0, :none
            instance-of v1, p0, ${found.messageClass}
            if-eqz v1, :none
            check-cast p0, ${found.messageClass}
            iget-object v1, p0, ${found.plainMedia}
            if-eqz v1, :none
            const/4 v0, 0x1
            :none
            return v0
        """,
    )
    replace(
        "visualMedia",
        listOf(OBJECT),
        OBJECT,
        2,
        """
            const/4 v0, 0x0
            if-eqz p0, :none
            instance-of v1, p0, ${found.messageClass}
            if-eqz v1, :none
            check-cast p0, ${found.messageClass}
            iget-object v1, p0, ${found.visual}
            if-eqz v1, :try_item
            return-object v1
            :try_item
            iget-object v0, p0, ${found.item}
            :none
            return-object v0
        """,
    )
}

private fun BytecodePatchContext.replace(
    name: String,
    parameters: List<String>,
    returnType: String,
    registers: Int,
    body: String,
) {
    val owner = mutableClassDefBy(DM_MEDIA_SAVE)
    val stub = owner.methods.single {
        it.name == name && it.parameterTypes.map(Any::toString) == parameters && it.returnType == returnType
    }
    val replacement = ImmutableMethod(
        stub.definingClass, stub.name, stub.parameters, stub.returnType, stub.accessFlags, stub.annotations,
        stub.hiddenApiRestrictions, ImmutableMethodImplementation(registers + 1, emptyList(), null, null),
    ).toMutable().apply {
        addInstructionsWithLabels(0, body.trimIndent())
    }
    owner.methods.remove(stub)
    owner.methods.add(replacement)
}
