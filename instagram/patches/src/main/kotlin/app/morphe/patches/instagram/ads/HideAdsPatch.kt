package app.morphe.patches.instagram.ads

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.string
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.settings.customizationSettingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.loadsConstStringContaining
import app.morphe.util.loadsString
import app.morphe.util.requireLocals
import app.morphe.util.stringLoadedAt
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import java.util.logging.Logger

private const val PATCH = "Hide ads"
private const val ADS = "$EXTENSION_PACKAGE/ads/Ads;"
private const val HIDE_ADS = "$ADS->hide()Z"
private const val FEED_ADS_FILTER = "$ADS->feedItem(Ljava/lang/Object;)Ljava/lang/Object;"
private const val COMMENT_ADS = "$ADS->commentAds(I)I"
private const val COMMENT_CARD = "$ADS->commentCard(Ljava/lang/String;)Ljava/lang/String;"
private const val MEDIA = "Lcom/instagram/feed/media/Media;"
private const val CLIPS_NETEGO = "Lcom/instagram/api/schemas/ClipsNetego;"
private const val AD_DETAILS = "injected"
private const val ENABLE_COMMENT_ADS = "enable_comment_ads"
private const val AD_CARD_TYPE = "ad_card_type"
private const val ORGANIC_CARD_TYPE = "organic_card_type"

private val AD_INJECTOR_STRINGS = listOf("cross_surface_duplicate_ad", "Is ad pod")
private val AD_UNITS = listOf("INTENT_AWARE_AD_PIVOT", "STAND_ALONE_MULTI_AD_PIVOT")
private val PUT_BOOLEAN = setOf(
    "Landroid/os/BaseBundle;->putBoolean(Ljava/lang/String;Z)V",
    "Landroid/os/Bundle;->putBoolean(Ljava/lang/String;Z)V",
)
private val PUT_STRING = setOf(
    "Landroid/os/BaseBundle;->putString(Ljava/lang/String;Ljava/lang/String;)V",
    "Landroid/os/Bundle;->putString(Ljava/lang/String;Ljava/lang/String;)V",
)

private val logger = Logger.getLogger("HideAdsPatch")

private object FeedItemParserFingerprint : Fingerprint(
    returnType = "Ljava/lang/Object;",
    parameters = listOf("L"),
    filters = listOf(string("media_or_ad")),
    custom = { method, _ -> method.loadsConstStringContaining("clips_netego") },
)

@Suppress("unused")
val hideAdsPatch = bytecodePatch(
    name = PATCH,
    description = "Hides sponsored posts, reels, stories, and comment ads everywhere. Toggle in Settings > Customization > Block Ads.",
    default = true,
) {
    category("Ads")
    dependsOn(instagramExtensionPatch, customizationSettingsPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        val injector = findAdInjector()
        val sponsored = findSponsoredPosts()
        val commentAds = findCommentAdsOrWarn()
        val commentCards = findCommentCardsOrWarn()

        guardAdInjector(injector)
        sponsored.write(this)
        commentAds?.let { hideCommentAds(it) }
        commentCards?.let { hideCommentCards(it) }
    }
}

private data class AdInjector(val type: String, val name: String, val parameters: List<String>)

private fun BytecodePatchContext.findAdInjector(): AdInjector {
    val loading = AD_INJECTOR_STRINGS.drop(1).map { s -> classesLoadingString(s).mapTo(HashSet()) { it.type } }
    val found = classesLoadingString(AD_INJECTOR_STRINGS.first()).distinctBy { it.type }
        .filter { classDef -> loading.all { classDef.type in it } }
        .flatMap { classDef ->
            classDef.methods.filter {
                AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "Z" &&
                    it.parameterTypes.size == 3 && AD_INJECTOR_STRINGS.all { s -> loadsString(it, s) }
            }.map { AdInjector(classDef.type, it.name, it.parameterTypes.map(CharSequence::toString)) }
        }
    return found.singleOrNull()
        ?: throw PatchException("$PATCH: expected 1 ad-injector method, found ${found.size}")
}

private fun BytecodePatchContext.guardAdInjector(injector: AdInjector) {
    val method = mutableClassDefBy(injector.type).methods.single {
        it.name == injector.name && it.returnType == "Z" &&
            it.parameterTypes.map(CharSequence::toString) == injector.parameters
    }
    method.requireLocals(PATCH, 1)
    method.addInstructionsWithLabels(
        0,
        """
            invoke-static { }, $HIDE_ADS
            move-result v0
            if-eqz v0, :show
            const/4 v0, 0x0
            return v0
        """,
        ExternalLabel("show", method.getInstruction(0)),
    )
}

private class SponsoredPosts(
    private val itemType: String,
    private val post: FieldReference,
    private val details: Method,
    private val stub: MutableMethod,
    private val helper: MutableMethod,
) {
    fun write(context: BytecodePatchContext) {
        stub.addInstructionsWithLabels(
            0,
            """
                check-cast p0, $itemType
                iget-object p0, p0, ${post.definingClass}->${post.name}:${post.type}
                if-nez p0, :post
                const/4 p0, 0x0
                return p0
                :post
                invoke-virtual { p0 }, $MEDIA->${details.name}()${details.returnType}
                move-result-object p0
                if-nez p0, :sponsored
                const/4 p0, 0x0
                return p0
                :sponsored
                const/4 p0, 0x1
                return p0
            """,
        )
        val returns = helper.implementation!!.instructions.withIndex()
            .filter { it.value.opcode == Opcode.RETURN_OBJECT }
            .map { it.index to (it.value as OneRegisterInstruction).registerA }
        if (returns.isEmpty()) {
            throw PatchException("$PATCH: ${helper.definingClass}->${helper.name} returns no object")
        }
        returns.asReversed().forEach { (index, register) ->
            helper.addInstructionsAtControlFlowLabel(
                index,
                """
                    invoke-static { v$register }, $FEED_ADS_FILTER
                    move-result-object v$register
                    check-cast v$register, $itemType
                """,
            )
        }
    }
}

private fun BytecodePatchContext.findSponsoredPosts(): SponsoredPosts {
    val parser = FeedItemParserFingerprint.method
    val itemTypes = parser.implementation!!.instructions
        .filter { it.opcode == Opcode.NEW_INSTANCE }
        .map { ((it as ReferenceInstruction).reference as TypeReference).type }
        .distinct()
        .filter { type -> classDefByOrNull(type)?.fields?.any { it.type == CLIPS_NETEGO } == true }
    val itemType = itemTypes.singleOrNull()
        ?: throw PatchException("$PATCH: expected 1 feed item type, found $itemTypes")

    val itemClass = mutableClassDefBy(itemType)
    if (!AccessFlags.PUBLIC.isSet(itemClass.accessFlags)) {
        throw PatchException("$PATCH: $itemType is not public")
    }
    val helper = itemClass.methods.singleOrNull { method ->
        AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == itemType &&
            method.parameterTypes.size == 1 &&
            method.implementation?.instructions?.any {
                ((it as? ReferenceInstruction)?.reference as? MethodReference)?.name == "parseFromJsonParser"
            } == true
    } ?: throw PatchException("$PATCH: expected 1 JSON parse helper on $itemType")

    val factory = itemClass.methods.singleOrNull {
        AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == itemType &&
            it.parameterTypes.map(Any::toString) == listOf(MEDIA)
    } ?: throw PatchException("$PATCH: expected 1 Media factory on $itemType")

    val post = factory.implementation?.instructions?.toList().orEmpty()
        .filter { it.opcode == Opcode.IPUT_OBJECT }
        .map { (it as ReferenceInstruction).reference as FieldReference }
        .filter { it.definingClass == itemType && it.type == MEDIA }
        .distinctBy { it.name }
        .singleOrNull() ?: throw PatchException("$PATCH: expected 1 post field on $itemType")

    val key = AD_DETAILS.hashCode()
    val details = classDefBy(MEDIA).methods.singleOrNull { method ->
        method.parameterTypes.isEmpty() && method.returnType.startsWith("L") &&
            method.returnType != "Ljava/lang/String;" &&
            !AccessFlags.STATIC.isSet(method.accessFlags) &&
            method.implementation?.instructions?.any {
                (it.opcode == Opcode.CONST || it.opcode == Opcode.CONST_16 ||
                    it.opcode == Opcode.CONST_HIGH16 || it.opcode == Opcode.CONST_4) &&
                    (it as NarrowLiteralInstruction).narrowLiteral == key
            } == true
    } ?: throw PatchException("$PATCH: expected 1 ad-details getter on $MEDIA")

    val stub = mutableClassDefBy(ADS).methods.singleOrNull {
        it.name == "sponsored" && AccessFlags.STATIC.isSet(it.accessFlags) &&
            it.returnType == "I" && it.parameterTypes.map(Any::toString) == listOf("Ljava/lang/Object;")
    } ?: throw PatchException("$PATCH: $ADS has no static sponsored(Object)I")

    return SponsoredPosts(itemType, post, details, stub, helper)
}

private class CommentAdsFlag(val field: String, val type: String)
private class CommentCards(val fields: List<String>, val type: String)

private fun BytecodePatchContext.findCommentAdsOrWarn(): CommentAdsFlag? = try {
    val fields = fieldsPutUnder(ENABLE_COMMENT_ADS, PUT_BOOLEAN, Opcode.IGET_BOOLEAN)
    val field = fields.singleOrNull()
        ?: throw PatchException("$PATCH: expected 1 field for $ENABLE_COMMENT_ADS, found ${fields.size}")
    if (writesOf(field, Opcode.IPUT_BOOLEAN).isEmpty()) {
        throw PatchException("$PATCH: ${field.definingClass} never writes ${field.name}")
    }
    CommentAdsFlag(field.toString(), field.definingClass)
} catch (e: PatchException) {
    logger.warning("${e.message}. Continuing without comment ads hook.")
    null
}

private fun BytecodePatchContext.hideCommentAds(flag: CommentAdsFlag) {
    val classDef = mutableClassDefBy(flag.type)
    classDef.methods.forEach { method ->
        val code = method.implementation?.instructions?.toList() ?: return@forEach
        code.indices.reversed().filter { code[it].writes(flag.field, Opcode.IPUT_BOOLEAN) }.forEach { at ->
            val value = (code[at] as TwoRegisterInstruction).registerA
            method.addInstructionsAtControlFlowLabel(
                at,
                """
                    invoke-static/range { v$value .. v$value }, $COMMENT_ADS
                    move-result v$value
                """,
            )
        }
    }
}

private fun BytecodePatchContext.findCommentCardsOrWarn(): CommentCards? = try {
    val fields = listOf(AD_CARD_TYPE, ORGANIC_CARD_TYPE).map { key ->
        val found = fieldsPutUnder(key, PUT_STRING, Opcode.IGET_OBJECT)
        found.singleOrNull() ?: throw PatchException("$PATCH: expected 1 field for $key, found ${found.size}")
    }
    val type = fields.map { it.definingClass }.distinct().singleOrNull()
        ?: throw PatchException("$PATCH: comment card fields are in different classes")
    fields.forEach { field ->
        if (writesOf(field, Opcode.IPUT_OBJECT).isEmpty()) {
            throw PatchException("$PATCH: $type never writes ${field.name}")
        }
    }
    CommentCards(fields.map { it.toString() }, type)
} catch (e: PatchException) {
    logger.warning("${e.message}. Continuing without comment card hook.")
    null
}

private fun BytecodePatchContext.hideCommentCards(cards: CommentCards) {
    val classDef = mutableClassDefBy(cards.type)
    classDef.methods.forEach { method ->
        val code = method.implementation?.instructions?.toList() ?: return@forEach
        code.indices.reversed().filter { at -> cards.fields.any { code[at].writes(it, Opcode.IPUT_OBJECT) } }.forEach { at ->
            val value = (code[at] as TwoRegisterInstruction).registerA
            method.addInstructionsAtControlFlowLabel(
                at,
                """
                    invoke-static/range { v$value .. v$value }, $COMMENT_CARD
                    move-result-object v$value
                """,
            )
        }
    }
}

private fun BytecodePatchContext.fieldsPutUnder(
    key: String,
    putMethods: Set<String>,
    readOpcode: Opcode,
): Set<FieldReference> {
    val found = linkedSetOf<FieldReference>()
    classesLoadingString(key).forEach { classDef ->
        classDef.methods.forEach { method ->
            val code = method.implementation?.instructions?.toList() ?: return@forEach
            code.indices.forEach { at ->
                val call = (code[at] as? ReferenceInstruction)?.reference as? MethodReference ?: return@forEach
                if (code[at].opcode != Opcode.INVOKE_VIRTUAL || call.toString() !in putMethods) return@forEach
                val args = code[at] as? FiveRegisterInstruction ?: return@forEach
                val keyLoad = findLastWrite(code, at, args.registerD) ?: return@forEach
                if (stringLoadedAt(code, keyLoad) != key) return@forEach
                val valueRead = findLastWrite(code, at, args.registerE) ?: return@forEach
                if (code[valueRead].opcode != readOpcode) return@forEach
                val field = (code[valueRead] as ReferenceInstruction).reference as? FieldReference ?: return@forEach
                found.add(field)
            }
        }
    }
    return found
}

private fun findLastWrite(code: List<Instruction>, before: Int, register: Int): Int? {
    for (i in before - 1 downTo 0) {
        val inst = code[i]
        if (inst is OneRegisterInstruction && inst.registerA == register && inst.opcode.setsRegister()) {
            return i
        }
    }
    return null
}

private fun BytecodePatchContext.writesOf(field: FieldReference, opcode: Opcode): List<Int> {
    val classDef = classDefByOrNull(field.definingClass) ?: return emptyList()
    val target = field.toString()
    return classDef.methods.flatMap { method ->
        method.implementation?.instructions?.withIndex()
            ?.filter { it.value.writes(target, opcode) }
            ?.map { it.index }
            ?: emptyList()
    }
}

private fun Instruction.writes(field: String, opcode: Opcode): Boolean =
    this.opcode == opcode && ((this as ReferenceInstruction).reference as? FieldReference)?.toString() == field
