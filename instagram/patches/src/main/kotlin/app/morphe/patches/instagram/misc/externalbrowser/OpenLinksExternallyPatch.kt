package app.morphe.patches.instagram.misc.externalbrowser

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.settings.customizationSettingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val PATCH = "Open links in external browser"
private const val IN_APP_BROWSER = "Lcom/instagram/inappbrowser/fragments/BrowserLiteInMainProcessIGActivity;"
private const val REDIRECT = "$EXTENSION_PACKAGE/misc/ExternalBrowser;->redirect(Landroid/app/Activity;Landroid/content/Intent;)Z"

@Suppress("unused")
val openLinksExternallyPatch = bytecodePatch(
    name = PATCH,
    description = "Opens web links in your default browser instead of Instagram's in-app browser. Toggle in Settings > Customization > Privacy.",
    default = true,
) {
    category("Privacy")
    dependsOn(instagramExtensionPatch, customizationSettingsPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        val browser = mutableClassDefByOrNull(IN_APP_BROWSER)
            ?: throw PatchException("$PATCH: $IN_APP_BROWSER not found")

        val onCreate = browser.methods.singleOrNull {
            it.name == "onCreate" && it.parameterTypes.map(CharSequence::toString) == listOf("Landroid/os/Bundle;")
        } ?: throw PatchException("$PATCH: $IN_APP_BROWSER->onCreate(Bundle) not found")

        val onNewIntent = browser.methods.singleOrNull {
            it.name == "onNewIntent" && it.parameterTypes.map(CharSequence::toString) == listOf("Landroid/content/Intent;")
        } ?: throw PatchException("$PATCH: $IN_APP_BROWSER->onNewIntent(Intent) not found")

        hookAfterSuper(onCreate, intentFromActivity = true)
        hookAfterSuper(onNewIntent, intentFromActivity = false)
    }
}

private fun hookAfterSuper(method: MutableMethod, intentFromActivity: Boolean) {
    val impl = method.implementation ?: throw PatchException("$PATCH: ${method.name} has no body")
    val code = impl.instructions.toList()
    val superCall = code.indexOfFirst { inst ->
        if (inst.opcode != Opcode.INVOKE_SUPER && inst.opcode != Opcode.INVOKE_SUPER_RANGE) return@indexOfFirst false
        val ref = (inst as ReferenceInstruction).reference as MethodReference
        ref.name == method.name
    }
    if (superCall < 0) throw PatchException("$PATCH: no super.${method.name} call found")

    val superRegs = if (code[superCall].opcode == Opcode.INVOKE_SUPER_RANGE) {
        val r = code[superCall] as RegisterRangeInstruction
        (r.startRegister until r.startRegister + r.registerCount).toList()
    } else {
        val f = code[superCall] as FiveRegisterInstruction
        listOf(f.registerC, f.registerD, f.registerE, f.registerF, f.registerG).take(f.registerCount)
    }
    val activityReg = superRegs[0]
    val intentReg = if (intentFromActivity) null else superRegs[1]
    if (activityReg > 15 || (intentReg != null && intentReg > 15)) {
        throw PatchException("$PATCH: super call register out of 4-bit range in ${method.name}")
    }

    val localCount = impl.registerCount - method.parameterTypes.size - 1
    if (localCount < 1) throw PatchException("$PATCH: ${method.name} needs at least 1 local register")
    val scratch = (0 until minOf(localCount, 16)).firstOrNull { it != activityReg && it != intentReg } ?: 0

    val injectIndex = superCall + 1
    val loadIntent = if (intentReg == null) {
        """
            invoke-virtual { v$activityReg }, Landroid/app/Activity;->getIntent()Landroid/content/Intent;
            move-result-object v$scratch
        """
    } else {
        ""
    }
    val call = """
        $loadIntent
        invoke-static { v$activityReg, v${intentReg ?: scratch} }, $REDIRECT
        move-result v$scratch
        if-eqz v$scratch, :keepInApp
        return-void
    """
    method.addInstructionsWithLabels(
        injectIndex,
        call,
        ExternalLabel("keepInApp", method.getInstruction(injectIndex)),
    )
}
