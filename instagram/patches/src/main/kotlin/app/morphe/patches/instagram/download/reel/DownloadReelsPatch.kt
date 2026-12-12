package app.morphe.patches.instagram.download.reel

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.download.imageBridges
import app.morphe.patches.instagram.download.mediaBridges
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesAccessing
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.settings.customizationSettingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.loadsString
import app.morphe.util.parameterRegister
import app.morphe.util.pandoGetter
import app.morphe.util.readOnly
import app.morphe.util.requireLocals
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation

private const val PATCH = "Download reels"
private const val MEDIA = "Lcom/instagram/feed/media/Media;"
private const val USER = "Lcom/instagram/user/model/User;"
private const val VIDEO_VERSION = "Lcom/instagram/api/schemas/VideoVersionIntf;"
private const val PANDO_VIDEO_VERSION = "Lcom/instagram/api/schemas/ImmutablePandoVideoVersion;"
private const val IMAGE_INFO = "Lcom/instagram/model/mediasize/ImageInfo;"
private const val PANDO_IMAGE_INFO = "Lcom/instagram/model/mediasize/ImmutablePandoImageInfo;"
private const val IMAGE_URL = "Lcom/instagram/common/typedurl/ImageUrl;"
private const val INSTAGRAM_MEDIA = "$EXTENSION_PACKAGE/download/InstagramMedia;"

private const val OPTION = "Lcom/instagram/feed/media/mediaoption/MediaOption\$Option;"
private const val DOWNLOAD = "$OPTION->DOWNLOAD:$OPTION"
private const val FRAGMENT_ACTIVITY = "Landroidx/fragment/app/FragmentActivity;"
private const val CONTEXT = "Landroid/content/Context;"
private const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"
private const val EDITING_TOOLS_QUERY = "ClipsEditingToolsQuery"
private const val ELIGIBILITY_PATH = "clips/item/check_third_party_downloads_eligibility/"
private const val REDUCED_SHEET = "ReducedOptionsOverflowBottomSheet"

private const val REEL_DOWNLOAD = "$EXTENSION_PACKAGE/download/ReelDownload;"
private const val OFFER = "$REEL_DOWNLOAD->offer(I)Z"
private const val WITHHOLD = "$REEL_DOWNLOAD->withhold(I)Z"
private const val OFFER_ROW = "$REEL_DOWNLOAD->offerRow(ILjava/lang/Object;)Z"
private const val WITHHOLD_ROW = "$REEL_DOWNLOAD->withholdRow(I)Z"
private const val SAVE = "$REEL_DOWNLOAD->save(Ljava/lang/Object;Ljava/lang/Object;Landroid/app/Activity;)Z"
private const val SAVE_FROM_SHARE = "$REEL_DOWNLOAD->saveFromShare(Ljava/lang/Object;)Z"
private const val IS_ENABLED = "$REEL_DOWNLOAD->isEnabled()Z"
private const val ADD_TO = "$REEL_DOWNLOAD->addTo(Ljava/util/List;Ljava/lang/Object;)V"

@Suppress("unused")
val downloadReelsPatch = bytecodePatch(
    name = PATCH,
    description = "Download any reel without watermark from its More menu. Toggle in Settings > Customization > Download.",
    default = true,
) {
    category("Downloads")
    dependsOn(instagramExtensionPatch, customizationSettingsPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        val writeMedia = mediaBridges(PATCH)
        val writeImages = imageBridges(PATCH)
        offerDownloadOnEveryReel()
        writeMedia()
        writeImages()
    }
}

private data class Gate(val at: Int, val register: Int, val hook: String, val media: Int? = null)

private fun BytecodePatchContext.offerDownloadOnEveryReel() {
    val loading = classesAccessing(OPTION, "DOWNLOAD", Opcode.SGET_OBJECT).mapTo(HashSet()) { it.type }
    val loaders = mutableListOf<Method>()
    classDefForEach { classDef ->
        if (classDef.type !in loading) return@classDefForEach
        classDef.methods.forEach { method ->
            if (method.code().any { it.opcode == Opcode.SGET_OBJECT && it.referenceText() == DOWNLOAD }) loaders += method
        }
    }

    val handler = onlyLoaderOf(EDITING_TOOLS_QUERY, "handler of the reel menu")
    val flow = onlyLoaderOf(ELIGIBILITY_PATH, "download flow")
    val eligible = downloadCheck(flow)
    if (AccessFlags.STATIC.isSet(handler.accessFlags) ||
        handler.parameterTypes.map(Any::toString) != listOf(OPTION) ||
        handler.returnType != "V"
    ) {
        throw PatchException("$PATCH: ${handler.definingClass}->${handler.name} doesn't take one option")
    }
    val helper = handler.definingClass
    val adder = reelRowAdder(helper)
    val builders = loaders.filter { it.calls(eligible) && it.buildsReelMenu(helper, eligible) }
    if (builders.isEmpty()) throw PatchException("$PATCH: no builder of the reel menu adds Download")

    val gates = builders.associateWith { it.downloadGates(eligible, handsToRows(it, adder)) }
    val reduced = reducedMenuList()
    val reducedReturns = reduced.optionListReturns()
    val media = mediaRead(helper)
    val activity = instanceField(helper, FRAGMENT_ACTIVITY)

    val menu = mutable(handler)
    menu.requireLocals(PATCH, 3)

    gates.forEach { (builder, found) ->
        val method = mutable(builder)
        found.sortedByDescending { it.at }.forEach { gate ->
            val register = "v${gate.register}"
            val call = when {
                gate.media != null -> "invoke-static { $register, v${gate.media} }"
                gate.register > 15 -> "invoke-static/range { $register .. $register }"
                else -> "invoke-static { $register }"
            }
            method.addInstructions(
                gate.at,
                """
                    $call, ${gate.hook}
                    move-result $register
                """,
            )
        }
    }

    val list = mutable(reduced)
    reducedReturns.sortedDescending().forEach { index ->
        val register = (list.getInstruction(index) as OneRegisterInstruction).registerA
        val scratch = if (register == 0) 1 else 0
        list.replaceInstruction(index, "sget-object v$scratch, $DOWNLOAD")
        list.addInstructions(
            index + 1,
            """
                invoke-static { v$register, v$scratch }, $ADD_TO
                return-object v$register
            """,
        )
    }

    menu.addInstructionsWithLabels(
        0,
        """
            move-object/from16 v0, p1
            sget-object v1, $DOWNLOAD
            if-ne v0, v1, :handle
            move-object/from16 v0, p0
            $media
            iget-object v2, v0, $activity
            move-object/from16 v0, p1
            invoke-static { v0, v1, v2 }, $SAVE
            move-result v0
            if-eqz v0, :handle
            return-void
        """,
        ExternalLabel("handle", menu.getInstruction(0)),
    )

    // Enable Download button in the Share sheet for all reels.
    val mutableEligible = mutable(eligible)
    mutableEligible.requireLocals(PATCH, 1)
    mutableEligible.addInstructionsWithLabels(
        0,
        """
            invoke-static {}, $IS_ENABLED
            move-result v0
            if-eqz v0, :original
            const/4 v0, 0x1
            return v0
        """,
        ExternalLabel("original", mutableEligible.getInstruction(0)),
    )

    // Intercept Share sheet Download flow so it downloads without watermark and with audio.
    val flowMediaIdx = flow.parameterTypes.indexOfFirst { it.toString() == MEDIA }
    if (flow.returnType == "V" && flowMediaIdx >= 0) {
        val mutableFlow = mutable(flow)
        mutableFlow.requireLocals(PATCH, 1)
        val mediaReg = mutableFlow.parameterRegister(flowMediaIdx)
        mutableFlow.addInstructionsWithLabels(
            0,
            """
                move-object/from16 v0, $mediaReg
                invoke-static { v0 }, $SAVE_FROM_SHARE
                move-result v0
                if-eqz v0, :original
                return-void
            """,
            ExternalLabel("original", mutableFlow.getInstruction(0)),
        )
    }
}

private fun BytecodePatchContext.writeMediaBridges() {
    val videoVersions = pandoGetter(PATCH, MEDIA, "video_versions", "Ljava/util/List;")
    val owner = pandoGetter(PATCH, MEDIA, "user", USER)
    val username = pandoGetter(PATCH, USER, "username", "Ljava/lang/String;")
    val imageVersions = pandoGetter(PATCH, MEDIA, "image_versions2", IMAGE_INFO)

    fun throughInterface(intf: String, pando: String, field: String, returns: String): String {
        val impl = pandoGetter(PATCH, pando, field, returns)
        val intfMethods = classDefBy(intf).methods
        val match = intfMethods.singleOrNull {
            it.name == impl.name && it.returnType == impl.returnType &&
                it.parameterTypes.map(Any::toString) == impl.parameterTypes.map(Any::toString)
        } ?: throw PatchException("$PATCH: $intf has no ${impl.name}()$returns")
        return "invoke-interface {p0}, $intf->${match.name}()$returns"
    }

    val candidateMethods = classDefBy(IMAGE_URL).methods
    fun imageUrlCall(name: String, returns: String): String {
        if (candidateMethods.none { it.name == name && it.parameterTypes.isEmpty() && it.returnType == returns }) {
            throw PatchException("$PATCH: $IMAGE_URL has no $name()$returns")
        }
        return "invoke-interface {p0}, $IMAGE_URL->$name()$returns"
    }

    data class Bridge(val name: String, val receiver: String, val call: String, val primitive: Boolean = false)

    val bridges = listOf(
        Bridge("videoVersions", MEDIA, "invoke-virtual {p0}, $MEDIA->${videoVersions.name}()${videoVersions.returnType}"),
        Bridge("owner", MEDIA, "invoke-virtual {p0}, $MEDIA->${owner.name}()${owner.returnType}"),
        Bridge("username", USER, "invoke-virtual {p0}, $USER->${username.name}()${username.returnType}"),
        Bridge("versionUrl", VIDEO_VERSION, throughInterface(VIDEO_VERSION, PANDO_VIDEO_VERSION, "url", "Ljava/lang/String;")),
        Bridge("versionWidth", VIDEO_VERSION, throughInterface(VIDEO_VERSION, PANDO_VIDEO_VERSION, "width", "Ljava/lang/Integer;")),
        Bridge("versionHeight", VIDEO_VERSION, throughInterface(VIDEO_VERSION, PANDO_VIDEO_VERSION, "height", "Ljava/lang/Integer;")),
        Bridge("imageVersions", MEDIA, "invoke-virtual {p0}, $MEDIA->${imageVersions.name}()${imageVersions.returnType}"),
        Bridge("imageCandidates", IMAGE_INFO, throughInterface(IMAGE_INFO, PANDO_IMAGE_INFO, "candidates", "Ljava/util/List;")),
        Bridge("candidateUrl", IMAGE_URL, imageUrlCall("getUrl", "Ljava/lang/String;")),
        Bridge("candidateWidth", IMAGE_URL, imageUrlCall("getWidth", "I"), primitive = true),
        Bridge("candidateHeight", IMAGE_URL, imageUrlCall("getHeight", "I"), primitive = true),
    )

    val target = mutableClassDefBy(INSTAGRAM_MEDIA)
    for (b in bridges) {
        val stub = target.methods.singleOrNull {
            it.name == b.name && AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.size == 1
        } ?: throw PatchException("$PATCH: $INSTAGRAM_MEDIA missing stub ${b.name}")
        target.methods.remove(stub)
        val replaced = ImmutableMethod(
            stub.definingClass, stub.name, stub.parameters, stub.returnType, stub.accessFlags,
            stub.annotations, stub.hiddenApiRestrictions, ImmutableMethodImplementation(2, emptyList(), null, null),
        ).toMutable()
        val ret = if (b.primitive) "return p0" else "return-object p0"
        val mov = if (b.primitive) "move-result p0" else "move-result-object p0"
        replaced.addInstructions(
            0,
            """
                check-cast p0, ${b.receiver}
                ${b.call}
                $mov
                $ret
            """,
        )
        target.methods.add(replaced)
    }
}

private fun BytecodePatchContext.onlyLoaderOf(value: String, what: String): Method {
    val loaders = classesLoadingString(value).flatMap { it.methods }.filter { method ->
        !(method.parameterTypes.map(Any::toString) == listOf("I") && method.returnType == "Ljava/lang/String;") &&
            loadsString(method, value)
    }
    return loaders.singleOrNull()
        ?: throw PatchException("$PATCH: expected 1 $what loading \"$value\", found ${loaders.size}")
}

private fun BytecodePatchContext.reelRowAdder(helperType: String): Method {
    val helper = classDefBy(helperType)
    val adders = helper.methods.filter { method ->
        val takes = method.parameterTypes.map(Any::toString)
        !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" && takes.size == 6 &&
            takes[0] == CONTEXT && takes[1] == OPTION && takes[2].startsWith("L") &&
            takes[3].startsWith("L") && takes[4] == "Ljava/lang/Integer;" && takes[5] == "Ljava/lang/String;"
    }
    return adders.singleOrNull()
        ?: throw PatchException("$PATCH: expected 1 row adder on $helperType, found ${adders.size}")
}

private fun BytecodePatchContext.downloadCheck(flow: Method): Method {
    val asked = calls(flow, flow.definingClass)
    val checks = classDefBy(flow.definingClass).methods.filter { method ->
        val takes = method.parameterTypes.map(Any::toString)
        method.returnType == "Z" && takes.size == 2 && USER_SESSION in takes &&
            takes.all { it.startsWith("L") } && asked.any { it.isOf(method) }
    }
    return checks.singleOrNull()
        ?: throw PatchException("$PATCH: expected 1 download check on ${flow.definingClass}, found ${checks.size}")
}

private fun BytecodePatchContext.reducedMenuList(): Method {
    val sheet = onlyLoaderOf(REDUCED_SHEET, "reduced reel menu")
    val asked = calls(sheet, sheet.definingClass)
    val lists = classDefBy(sheet.definingClass).methods.filter { method ->
        method.returnType == "Ljava/util/ArrayList;" && asked.any { it.isOf(method) }
    }
    return lists.singleOrNull()
        ?: throw PatchException("$PATCH: expected 1 option list on ${sheet.definingClass}, found ${lists.size}")
}

private fun BytecodePatchContext.instanceField(owner: String, type: String): String {
    val fields = classDefBy(owner).fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == type }
    val field = fields.singleOrNull()
        ?: throw PatchException("$PATCH: expected 1 $type field in $owner, found ${fields.size}")
    return "$owner->${field.name}:$type"
}

private fun BytecodePatchContext.mediaRead(owner: String): String {
    val helper = classDefBy(owner)
    val fields = helper.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == MEDIA }
    if (fields.size == 1) return "iget-object v1, v0, $owner->${fields.single().name}:$MEDIA"
    val getter = helper.methods.singleOrNull {
        AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == MEDIA &&
            it.parameterTypes.map(Any::toString) == listOf(owner)
    } ?: throw PatchException("$PATCH: expected 1 $MEDIA field or getter on $owner")
    return "invoke-static { v0 }, $owner->${getter.name}($owner)$MEDIA\nmove-result-object v1"
}

private fun BytecodePatchContext.mutable(method: Method): MutableMethod =
    mutableClassDefBy(method.definingClass).methods.single { it.isOf(method) }

private fun Method.downloadGates(eligible: Method, rows: Boolean): List<Gate> {
    val code = code()
    val row = code.indices.singleOrNull { code[it].opcode == Opcode.SGET_OBJECT && code[it].referenceText() == DOWNLOAD }
        ?: throw PatchException("$PATCH: ${definingClass}->${name} doesn't load Download once")
    val check = code.indices.singleOrNull { code[it].calls(eligible) }
        ?: throw PatchException("$PATCH: ${definingClass}->${name} doesn't call download check once")
    val media = if (!rows) null else mediaArgument(code, check, eligible)?.takeIf { reg ->
        val ans = (code.getOrNull(check + 1) as? OneRegisterInstruction)?.registerA
        reg <= 15 && ans != null && ans <= 15 && ans != reg
    }
    val toRows = media != null
    val address = IntArray(code.size + 1)
    code.forEachIndexed { index, instruction -> address[index + 1] = address[index] + instruction.codeUnits }
    val skips = (check + 1 until row).filter { index ->
        val jump = code[index]
        (jump.opcode in BRANCHES || jump.opcode in GOTOS) &&
            address.indexOf(address[index] + (jump as OffsetInstruction).codeOffset) > row
    }
    return skips.map { index ->
        val branch = code[index]
        val register = (branch as OneRegisterInstruction).registerA
        val set = (index - 1 downTo check + 1).firstOrNull { code[it].writes(register) }
            ?: throw PatchException("$PATCH: branch at $index tests register set before download check")
        val first = branch.opcode == Opcode.IF_EQZ && set == check + 1
        val hook = when {
            first && toRows -> OFFER_ROW
            first -> OFFER
            toRows -> WITHHOLD_ROW
            else -> WITHHOLD
        }
        Gate(set + 1, register, hook, media.takeIf { first && toRows })
    }
}

private fun Method.optionListReturns(): List<Int> {
    val code = code()
    val returns = code.indices.filter { code[it].opcode == Opcode.RETURN_OBJECT }
    if (returns.isEmpty()) throw PatchException("$PATCH: $definingClass->$name returns no list")
    return returns
}

private fun Method.buildsReelMenu(helper: String, eligible: Method): Boolean {
    val code = code()
    val row = code.indexOfFirst { it.opcode == Opcode.SGET_OBJECT && it.referenceText() == DOWNLOAD }
    val check = code.indexOfFirst { it.calls(eligible) }
    if (row < 0 || check < 0 || check > row) return false
    return code.drop(row + 1).any {
        val m = (it as? ReferenceInstruction)?.reference as? MethodReference
        m?.definingClass == helper
    }
}

private fun handsToRows(builder: Method, adder: Method): Boolean {
    val code = builder.code()
    val row = code.indexOfFirst { it.opcode == Opcode.SGET_OBJECT && it.referenceText() == DOWNLOAD }
    if (row < 0) return false
    return code.drop(row + 1).any { it.calls(adder) }
}

private fun mediaArgument(code: List<Instruction>, callIndex: Int, eligible: Method): Int? {
    val idx = eligible.parameterTypes.indexOfFirst { it.toString() == MEDIA }
    if (idx < 0) return null
    val call = code[callIndex]
    return if (call.opcode == Opcode.INVOKE_VIRTUAL_RANGE || call.opcode == Opcode.INVOKE_STATIC_RANGE) {
        val r = call as RegisterRangeInstruction
        val offset = if (AccessFlags.STATIC.isSet(eligible.accessFlags)) idx else idx + 1
        r.startRegister + offset
    } else {
        val f = call as FiveRegisterInstruction
        val regs = listOf(f.registerC, f.registerD, f.registerE, f.registerF, f.registerG)
        val offset = if (AccessFlags.STATIC.isSet(eligible.accessFlags)) idx else idx + 1
        regs.getOrNull(offset)
    }
}

private val BRANCHES = setOf(Opcode.IF_EQZ, Opcode.IF_NEZ, Opcode.IF_LTZ, Opcode.IF_GEZ, Opcode.IF_GTZ, Opcode.IF_LEZ)
private val GOTOS = setOf(Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32)

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()
private fun calls(method: Method, owner: String): List<MethodReference> =
    method.code().mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }.filter { it.definingClass == owner }
private fun MethodReference.isOf(method: Method) =
    name == method.name && returnType == method.returnType &&
        parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString)
private fun Method.isOf(other: Method) =
    name == other.name && returnType == other.returnType &&
        parameterTypes.map(Any::toString) == other.parameterTypes.map(Any::toString)
private fun Instruction.calls(method: Method): Boolean {
    val ref = (this as? ReferenceInstruction)?.reference as? MethodReference ?: return false
    return ref.definingClass == method.definingClass && ref.isOf(method)
}
private fun Method.calls(method: Method): Boolean = code().any { it.calls(method) }
private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()
private fun Instruction.writes(register: Int): Boolean =
    opcode.setsRegister() && (this as? OneRegisterInstruction)?.registerA == register
