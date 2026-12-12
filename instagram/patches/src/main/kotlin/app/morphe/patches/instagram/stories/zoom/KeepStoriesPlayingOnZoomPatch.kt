package app.morphe.patches.instagram.stories.zoom

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.settings.customizationSettingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.loadsString
import app.morphe.util.requireLocals
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val PATCH = "Keep stories playing while zooming"
private const val STORY_VIEWER = "Linstagram/features/stories/fragment/ReelViewerFragment;"
private const val STORY_ZOOM_PLAY = "$EXTENSION_PACKAGE/stories/StoryZoomPlay;"
private const val KEEP_PLAYING = "$STORY_ZOOM_PLAY->keepPlaying()Z"
private const val ZOOM_PAUSED = "$STORY_ZOOM_PLAY->paused(Ljava/lang/String;)V"
private const val ZOOM_RESUMED = "$STORY_ZOOM_PLAY->resumed()V"
private const val PINCH_RESUMED = "$STORY_ZOOM_PLAY->pinchResumed()V"
private const val DRAGGING = "$STORY_ZOOM_PLAY->dragging(I)I"
private const val GESTURES = "mGestureController"
private const val PINCH_REASON = "paused_for_pinch_to_zoom"
private const val PAUSE_MARK = "pause_story"
private const val RESUME_MARK = "resume_story_request_skipped"
private const val STRING = "Ljava/lang/String;"

@Suppress("unused")
val keepStoriesPlayingOnZoomPatch = bytecodePatch(
    name = PATCH,
    description = "Keeps stories playing while you pinch-to-zoom on them. Toggle in Settings > Customization > Stories.",
    default = true,
) {
    category("Stories")
    dependsOn(instagramExtensionPatch, customizationSettingsPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        val runs = classesLoadingString(PINCH_REASON).flatMap { classDef ->
            classDef.methods.filter { method ->
                method.name == "run" && method.returnType == "V" && method.parameterTypes.isEmpty() &&
                    !AccessFlags.STATIC.isSet(method.accessFlags) && loadsString(method, PINCH_REASON)
            }
        }
        val pinchMethod = runs.singleOrNull()
            ?: throw PatchException("$PATCH: expected 1 run() loading \"$PINCH_REASON\", found ${runs.size}")

        val viewerClass = classDefByOrNull(STORY_VIEWER)
            ?: throw PatchException("$PATCH: $STORY_VIEWER not found")

        fun inViewer(mark: String, params: List<String>, what: String): Method {
            val found = viewerClass.methods.filter { method ->
                val static = AccessFlags.STATIC.isSet(method.accessFlags)
                method.returnType == "V" && loadsString(method, mark) &&
                    method.parameterTypes.map(CharSequence::toString) == if (static) listOf(STORY_VIEWER) + params else params
            }
            return found.singleOrNull()
                ?: throw PatchException("$PATCH: expected 1 $what in $STORY_VIEWER loading \"$mark\", found ${found.size}")
        }

        val pause = inViewer(PAUSE_MARK, listOf(STRING), "pause")
        val resume = inViewer(RESUME_MARK, listOf(STRING, "Z"), "resume")
        val viewerField = pinchMethod.implementation?.instructions?.toList().orEmpty()
            .filter { it.opcode == Opcode.IGET_OBJECT }
            .mapNotNull { (it as? ReferenceInstruction)?.reference as? FieldReference }
            .filter { it.type == STORY_VIEWER }
            .map { "${it.definingClass}->${it.name}:${it.type}" }
            .distinct()
            .singleOrNull() ?: throw PatchException("$PATCH: expected 1 $STORY_VIEWER field in pinch pause")

        val mutableViewer = mutableClassDefBy(STORY_VIEWER)
        val mutablePause = mutableViewer.methods.single {
            it.name == pause.name && it.returnType == pause.returnType &&
                it.parameterTypes.map(CharSequence::toString) == pause.parameterTypes.map(CharSequence::toString)
        }
        val mutableResume = mutableViewer.methods.single {
            it.name == resume.name && it.returnType == resume.returnType &&
                it.parameterTypes.map(CharSequence::toString) == resume.parameterTypes.map(CharSequence::toString)
        }

        mutablePause.addInstructions(0, "invoke-static/range { p1 .. p1 }, $ZOOM_PAUSED")

        val resumeCode = mutableResume.implementation?.instructions?.toList().orEmpty()
        val read = resumeCode.indices.singleOrNull { index ->
            val field = (resumeCode[index] as? ReferenceInstruction)?.reference as? FieldReference
            resumeCode[index].opcode == Opcode.IGET_OBJECT && field?.definingClass == STORY_VIEWER && field.name == GESTURES
        } ?: throw PatchException("$PATCH: expected 1 read of $GESTURES in resume")
        val check = (read + 1..minOf(read + 4, resumeCode.size - 2)).firstOrNull { index ->
            val called = (resumeCode[index] as? ReferenceInstruction)?.reference as? MethodReference
            resumeCode[index].opcode == Opcode.INVOKE_VIRTUAL && called?.returnType == "Z" && called.parameterTypes.isEmpty()
        } ?: throw PatchException("$PATCH: no drag check after $GESTURES")
        val dragAnswer = check + 1
        val answerReg = (mutableResume.getInstruction(dragAnswer) as OneRegisterInstruction).registerA
        mutableResume.addInstructions(
            dragAnswer + 1,
            """
                invoke-static/range { v$answerReg .. v$answerReg }, $DRAGGING
                move-result v$answerReg
            """,
        )
        mutableResume.addInstructions(0, "invoke-static { }, $ZOOM_RESUMED")

        val pinchType: String = pinchMethod.definingClass
        val mutablePinchClass = mutableClassDefBy(pinchType)
        val mutablePinch = mutablePinchClass.methods.single {
            it.name == pinchMethod.name && it.returnType == "V" && it.parameterTypes.isEmpty()
        }
        mutablePinch.requireLocals(PATCH, 2)
        val resumeInvoke = if (AccessFlags.STATIC.isSet(resume.accessFlags)) "invoke-static" else "invoke-virtual"
        val resumeDescriptor = "${resume.definingClass}->${resume.name}(${resume.parameterTypes.joinToString("")})${resume.returnType}"
        mutablePinch.addInstructionsWithLabels(
            0,
            """
                invoke-static { }, $KEEP_PLAYING
                move-result v0
                if-eqz v0, :pause
                iget-object v0, p0, $viewerField
                const-string v1, "resume"
                const/4 p0, 0x1
                $resumeInvoke { v0, v1, p0 }, $resumeDescriptor
                invoke-static { }, $PINCH_RESUMED
                return-void
            """,
            ExternalLabel("pause", mutablePinch.getInstruction(0)),
        )
    }
}
