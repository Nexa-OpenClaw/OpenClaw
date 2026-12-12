package app.morphe.patches.instagram.misc.extension

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal const val EXTENSION_PACKAGE = "Lapp/custom/instagram/extension"
internal const val EXTENSION_ROOT = "Lapp/custom/instagram/extension"
internal const val EXTENSION_CONTEXT_CLASS = "$EXTENSION_PACKAGE/settings/ExtensionContext;"
private const val INSTAGRAM_APPLICATION = "Lcom/instagram/app/InstagramAppShell;"
private const val CONTEXT_CALL = "$EXTENSION_CONTEXT_CLASS->setContext(Landroid/content/Context;)V"

val instagramExtensionPatch = bytecodePatch {
    extendWith("extensions/instagram.mpe")

    execute {
        classDefByOrNull(EXTENSION_CONTEXT_CLASS)
            ?: throw PatchException("Extension class $EXTENSION_CONTEXT_CLASS not found in extensions/instagram.mpe")

        val appClass = mutableClassDefByOrNull(INSTAGRAM_APPLICATION)
            ?: throw PatchException("Application class $INSTAGRAM_APPLICATION not found")

        val onCreate = appClass.methods.singleOrNull {
            it.name == "onCreate" && it.returnType == "V" && it.parameterTypes.isEmpty() && it.implementation != null
        } ?: throw PatchException("$INSTAGRAM_APPLICATION->onCreate()V not found")

        val alreadyPatched = onCreate.implementation!!.instructions.any { instruction ->
            val ref = (instruction as? ReferenceInstruction)?.reference as? MethodReference
            ref != null && ref.definingClass == EXTENSION_CONTEXT_CLASS && ref.name == "setContext"
        }
        if (alreadyPatched) {
            throw PatchException("This APK is already patched. Patch the original Instagram APK instead.")
        }

        onCreate.addInstruction(0, "invoke-static/range { p0 .. p0 }, $CONTEXT_CALL")
    }
}
