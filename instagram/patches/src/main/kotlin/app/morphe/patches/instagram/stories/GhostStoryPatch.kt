package app.morphe.patches.instagram.stories

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.settings.customizationSettingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.loadsString
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val PATCH = "Ghost Mode (Stories)"
private const val SEEN_PATH = "media/seen/?reel=%s&live_vod=0"
private const val FORCE_SEEN_KEY = "force_seen_story_ids"
private const val PENDING_PREFIX = "pending_reel_seen_states_"
private const val PENDING_READ = "PendingReelSeenStateStore.deserializeFromDisk"
private const val STORY_GHOST = "$EXTENSION_PACKAGE/stories/StoryGhost;"
private const val TO_SEND = "$STORY_GHOST->toSend(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"

@Suppress("unused")
val ghostStoryPatch = bytecodePatch(
    name = PATCH,
    description = "Watch stories anonymously without appearing in the viewer list. Toggle in Settings > Customization > Ghost Mode.",
    default = true,
) {
    category("Privacy")
    dependsOn(instagramExtensionPatch, customizationSettingsPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        val request = findMethodLoadingBoth(SEEN_PATH, FORCE_SEEN_KEY, "story seen request")
        val batchType = request.definingClass

        val storeReader = classesLoadingString(PENDING_READ).flatMap { owner ->
            owner.methods.filter { method ->
                !(method.parameterTypes.map(Any::toString) == listOf("I") && method.returnType == "Ljava/lang/String;") &&
                    loadsString(method, PENDING_READ) &&
                    owner.methods.any { helper -> loadsString(helper, PENDING_PREFIX) }
            }
        }.singleOrNull()
            ?: throw PatchException("$PATCH: expected 1 PendingReelSeenStateStore, found 0")
        val storeType = storeReader.definingClass
        val storeClass = mutableClassDefBy(storeType)

        val senders = storeClass.methods.filter { method ->
            !AccessFlags.STATIC.isSet(method.accessFlags) &&
                method.returnType == "V" &&
                method.parameterTypes.map(Any::toString) == listOf(batchType) &&
                method.implementation?.instructions?.any {
                    ((it as? ReferenceInstruction)?.reference as? MethodReference)?.let { ref ->
                        ref.definingClass == request.definingClass && ref.name == request.name
                    } == true
                } == true
        }
        val send = senders.singleOrNull()
            ?: throw PatchException("$PATCH: expected 1 send($batchType)V in $storeType, found ${senders.size}")

        val impl = send.implementation!!
        val batchParamReg = impl.registerCount - send.parameterTypes.size
        if (batchParamReg > 15) {
            throw PatchException("$PATCH: batch parameter register v$batchParamReg exceeds 4-bit range")
        }

        send.addInstructionsWithLabels(
            0,
            """
                invoke-static/range { p0 .. v$batchParamReg }, $TO_SEND
                move-result-object v$batchParamReg
                if-nez v$batchParamReg, :send
                return-void
                :send
                check-cast v$batchParamReg, $batchType
            """,
        )
    }
}

private fun BytecodePatchContext.findMethodLoadingBoth(first: String, second: String, label: String): Method {
    val secondClasses = classesLoadingString(second).mapTo(HashSet()) { it.type }
    val found = classesLoadingString(first).distinctBy { it.type }
        .filter { it.type in secondClasses }
        .flatMap { classDef ->
            classDef.methods.filter { loadsString(it, first) && loadsString(it, second) }
        }
    return found.singleOrNull()
        ?: throw PatchException("$PATCH: expected 1 $label, found ${found.size}")
}
