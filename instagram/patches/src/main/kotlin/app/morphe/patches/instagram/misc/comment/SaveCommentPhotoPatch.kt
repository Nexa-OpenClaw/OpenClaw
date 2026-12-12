package app.morphe.patches.instagram.misc.comment

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patches.instagram.download.INSTAGRAM_MEDIA
import app.morphe.patches.instagram.download.MEDIA
import app.morphe.patches.instagram.download.USER
import app.morphe.patches.instagram.download.imageBridges
import app.morphe.patches.instagram.download.usernameBridge
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesAccessing
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.settings.customizationSettingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val PHOTO_PATCH = "Save comment photo"
private const val PHOTO_NATIVE = "$EXTENSION_PACKAGE/comment/CommentPhotoNative;"
private const val PHOTO_ROW = "$EXTENSION_PACKAGE/comment/PhotoRow;"
private const val COMMENT_MEDIA_KEY = "media_comment_info"
private const val SAVE_ACTION = "SaveMedia"

private val fieldWrites = setOf(Opcode.IPUT_OBJECT, Opcode.SPUT_OBJECT)
private val literalLoads = setOf(Opcode.CONST, Opcode.CONST_16, Opcode.CONST_HIGH16, Opcode.CONST_4)

@Suppress("unused")
val saveCommentPhotoPatch = bytecodePatch(
    name = PHOTO_PATCH,
    description = "Save photos attached to comments from the comment menu. Toggle in Settings > Customization > Comments.",
    default = true,
) {
    category("Comments")
    dependsOn(instagramExtensionPatch, customizationSettingsPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        val photo = findCommentPhoto()
        applyCommentPhoto(photo)
    }
}

private class CommentPhotoPlan(
    val surface: CommentSurface,
    val info: MethodReference,
    val media: MethodReference,
    val icon: Int,
    val label: Int,
    val images: () -> Unit,
    val author: MethodReference?,
    val username: (() -> Unit)?,
)

private fun BytecodePatchContext.findCommentPhoto(): CommentPhotoPlan = discovering(PHOTO_PATCH) {
    val classes = classPool()
    val surface = commentSurface(classes)
    val readers = mutableMapOf<String, JsonReads>()
    fun jsonApi(input: String) = readers.getOrPut(input) { jsonReads(input, classes) }

    for (type in listOf(PHOTO_NATIVE, PHOTO_ROW, INSTAGRAM_MEDIA)) {
        if (type !in classes) refuse("missing extension boundary $type")
    }
    fun clazz(type: String) = classes[type] ?: refuse("missing native class $type")
    val selected = clazz(surface.selectedType)
    requireRawField(surface, selected)
    val raw = clazz(surface.raw)
    requirePublic(raw)
    val pando = clazz(surface.pando)

    val treeInfo = hashGetter(pando, COMMENT_MEDIA_KEY, null, classes)
    val info = raw.methods.filter { it.matches(treeInfo) && AccessFlags.ABSTRACT.isSet(it.accessFlags) }
        .one("raw comment's $COMMENT_MEDIA_KEY getter")
    val infoType = clazz(info.returnType)
    if (!AccessFlags.INTERFACE.isSet(infoType.accessFlags)) refuse("$COMMENT_MEDIA_KEY is no longer an interface")
    requirePublic(infoType)

    val parsedRaw = classes.values.filter { raw.type in it.interfaces && !treeBacked(it, classes) }
        .one("comment's parsed model")
    val parsedInfo = parsedTextField(
        parsedRaw.methods.filter { it.matches(info) }.one("parsed $COMMENT_MEDIA_KEY getter"),
        parsedRaw.type,
        info.returnType,
    )
    val commentParser = methodsBesideString(COMMENT_MEDIA_KEY, classes).filter { method ->
        method.name == "unsafeParseFromJson" &&
            method.returnType in setOf(OBJECT, parsedRaw.type) && COMMENT_MEDIA_KEY in method.strings() &&
            method.code().any { it.call()?.let { call -> call.name == "<init>" && call.definingClass == parsedRaw.type } == true }
    }.toList().one("comment parser")

    val infoModels = classes.values.filter { infoType.type in it.interfaces }
    val infoParsed = infoModels.filter { !treeBacked(it, classes) }.one("parsed $COMMENT_MEDIA_KEY model")
    val infoTree = infoModels.filter { treeBacked(it, classes) }.one("tree-backed $COMMENT_MEDIA_KEY model")
    val infoParser = methodsBesideString("media", classes).filter { method ->
        method.name == "unsafeParseFromJson" &&
            method.returnType in setOf(OBJECT, infoParsed.type) && "media" in method.strings() &&
            method.code().any { it.call()?.let { call -> call.name == "<init>" && call.definingClass == infoParsed.type } == true }
    }.toList().one("$COMMENT_MEDIA_KEY parser")
    val commentRead = parserKeyedRead(
        commentParser, COMMENT_MEDIA_KEY, classes, jsonApi(parserInput(commentParser)),
        valueParser = infoParser.definingClass,
    )
    if (constructorField(
            commentParser, commentRead + 1, parsedRaw.type, classes, allowAbsent = true,
            valueType = infoType.type, what = COMMENT_MEDIA_KEY,
        ).toString() != parsedInfo.toString()
    ) {
        refuse("parsed $COMMENT_MEDIA_KEY does not reach its getter")
    }

    val media = infoType.methods.filter { it.parameterTypes.isEmpty() && it.returnType == MEDIA }
        .one("$COMMENT_MEDIA_KEY media getter")
    val parsedMedia = parsedTextField(
        infoParsed.methods.filter { it.matches(media) }.one("parsed media getter"),
        infoParsed.type,
        MEDIA,
    )
    val mediaRead = parserKeyedRead(infoParser, "media", classes, jsonApi(parserInput(infoParser)), returns = MEDIA)
    if (constructorField(
            infoParser, mediaRead + 1, infoParsed.type, classes, allowAbsent = true, valueType = MEDIA,
            what = "comment media",
        ).toString() != parsedMedia.toString()
    ) {
        refuse("parsed comment media does not reach its getter")
    }
    val treeMedia = parsedTextField(
        infoTree.methods.filter { it.matches(media) }.one("tree media getter"),
        infoTree.type,
        MEDIA,
    )
    val writers = fieldWrites.flatMap { classesAccessing(treeMedia.definingClass, treeMedia.name, it) }.distinctBy { it.type }
    val stores = writers.asSequence().flatMap { it.methods.asSequence() }
        .filter { method -> method.code().any { it.opcode in fieldWrites && it.field()?.toString() == treeMedia.toString() } }
        .toList()
    if (stores.isEmpty() || stores.any { it.definingClass != infoTree.type || !it.loads("media".hashCode()) }) {
        refuse("tree comment media is stored from something other than its media field")
    }

    val family = clazz(surface.copyAction).superclass ?: refuse("native CopyText has no action family")
    val save = classes.values.filter { type ->
        type.superclass == family && type.methods.any {
            it.name == "toString" && it.parameterTypes.isEmpty() && it.returnType == STRING &&
                nativeActionName(it, classes) == SAVE_ACTION
        }
    }.one("native $SAVE_ACTION action")
    val (icon, label) = actionResources(save, classes)

    validateCommentHook()
    for (name in listOf("selected", "raw", "author", "info", "media")) {
        stub(PHOTO_NATIVE, name, listOf(OBJECT), if (name == "selected") "I" else OBJECT)
    }
    validateActionRow(PHOTO_ROW, PHOTO_NATIVE)
    val images = imageBridges(PHOTO_PATCH)

    val (author, username) = try {
        commentUserGetter(raw, pando) to usernameBridge(PHOTO_PATCH)
    } catch (_: PatchException) {
        null to null
    }

    CommentPhotoPlan(surface, info, media, icon, label, images, author, username)
}

private fun BytecodePatchContext.applyCommentPhoto(plan: CommentPhotoPlan) = discovering(PHOTO_PATCH) {
    val surface = plan.surface
    applyCommentHook(surface)
    keepRawComment(surface)

    replace(
        stub(PHOTO_NATIVE, "selected", listOf(OBJECT), "I"),
        2,
        """
            instance-of v0, p0, ${surface.selectedType}
            return v0
        """,
    )
    replace(
        stub(PHOTO_NATIVE, "raw", listOf(OBJECT), OBJECT),
        1,
        """
            check-cast p0, ${surface.selectedType}
            iget-object p0, p0, ${surface.rawField}
            return-object p0
        """,
    )
    fun read(name: String, getter: MethodReference) = replace(
        stub(PHOTO_NATIVE, name, listOf(OBJECT), OBJECT),
        1,
        """
            check-cast p0, ${getter.definingClass}
            invoke-interface { p0 }, $getter
            move-result-object p0
            return-object p0
        """,
    )
    read("info", plan.info)
    read("media", plan.media)
    plan.author?.let { read("author", it) }
    plan.username?.invoke()
    applyActionRow(surface, PHOTO_ROW, PHOTO_NATIVE, plan.icon, plan.label)
    plan.images()
}

private fun commentUserGetter(raw: ClassDef, pando: ClassDef): Method {
    val userKey = "user".hashCode()
    val stored = pando.methods.flatMap { method ->
        val code = method.code()
        code.indices.filter { at ->
            code[at].opcode in literalLoads && (code[at] as NarrowLiteralInstruction).narrowLiteral == userKey
        }.mapNotNull { at ->
            code.drop(at + 1).firstOrNull {
                it.opcode == Opcode.IPUT_OBJECT &&
                    it.field()?.let { field -> field.definingClass == pando.type && field.type == USER } == true
            }?.field()
        }
    }.distinctBy { it.toString() }.one("tree comment's user field")
    val user = pando.methods.filter { method ->
        method.parameterTypes.isEmpty() && method.returnType == USER &&
            !AccessFlags.STATIC.isSet(method.accessFlags) &&
            method.code().map { it.opcode } == listOf(Opcode.IGET_OBJECT, Opcode.RETURN_OBJECT) &&
            method.code()[0].field()?.toString() == stored.toString()
    }.one("tree comment's user getter")
    return raw.methods.filter { it.matches(user) && AccessFlags.ABSTRACT.isSet(it.accessFlags) }.one("raw comment's user getter")
}

private fun hashGetter(type: ClassDef, field: String, returns: String?, classes: Map<String, ClassDef>): Method =
    type.methods.filter { method ->
        method.parameterTypes.isEmpty() && !AccessFlags.STATIC.isSet(method.accessFlags) &&
            (returns == null || method.returnType == returns) &&
            (method.loads(field.hashCode()) || method.outlinedRead(classes)?.loads(field.hashCode()) == true)
    }.one("$field getter on ${type.type}")

private fun Method.outlinedRead(classes: Map<String, ClassDef>): Method? {
    val code = code()
    if (code.size != 3 || code[0].opcode != Opcode.INVOKE_STATIC) return null
    val call = code[0].call() ?: return null
    val self = implementation!!.registerCount - 1
    if (code[0].arguments() != listOf(self) || call.returnType != returnType) return null
    val answer = (code[1] as? OneRegisterInstruction)?.registerA ?: return null
    if (code[1].opcode !in setOf(Opcode.MOVE_RESULT, Opcode.MOVE_RESULT_OBJECT) ||
        code[2].opcode !in setOf(Opcode.RETURN, Opcode.RETURN_OBJECT) ||
        (code[2] as OneRegisterInstruction).registerA != answer
    ) {
        return null
    }
    return classes[call.definingClass]?.methods?.singleOrNull { candidate ->
        AccessFlags.STATIC.isSet(candidate.accessFlags) && candidate.matches(call)
    }
}

private fun Method.loads(literal: Int) = code().any {
    it.opcode in literalLoads && (it as NarrowLiteralInstruction).narrowLiteral == literal
}

private fun nativeActionName(toString: Method, classes: Map<String, ClassDef>): String? {
    toString.strings().singleOrNull()?.let { return it }
    val code = toString.code()
    if (code.size != 3 || code[0].opcode !in setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE)) return null
    val call = code[0].call() ?: return null
    if (call.returnType != STRING || call.parameters() != listOf("I")) return null
    val helper = classes[call.definingClass]?.methods?.singleOrNull { it.matches(call) } ?: return null
    return helper.strings().singleOrNull()
}
