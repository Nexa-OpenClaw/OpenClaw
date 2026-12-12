package app.morphe.patches.instagram.misc.settings

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val WHAT = "Customization settings"
private const val CREATE_VIEW_PARAMETERS = "Landroid/view/LayoutInflater;Landroid/view/ViewGroup;Landroid/os/Bundle;"
private const val SCREEN_ID = "screen_id"
private const val NEW_SETTINGS_SESSION = "new_settings_session"
private const val CUSTOMIZATION_ROW = "$EXTENSION_PACKAGE/settings/CustomizationRow;"

private fun Method.isCreateView() = name == "onCreateView" &&
    returnType == "Landroid/view/View;" &&
    implementation != null &&
    parameterTypes.joinToString("") == CREATE_VIEW_PARAMETERS

private fun Method.loadsStringLiteral(value: String): Boolean {
    val impl = implementation ?: return false
    return impl.instructions.any { inst ->
        val ref = (inst as? ReferenceInstruction)?.reference as? StringReference
        ref?.string == value
    }
}

private fun BytecodePatchContext.settingsScreenType(): String {
    val makers = mutableListOf<Method>()
    classDefForEach { classDef ->
        for (method in classDef.methods) {
            if (method.implementation?.instructions?.any { it.opcode == Opcode.NEW_INSTANCE } == true &&
                method.loadsStringLiteral(NEW_SETTINGS_SESSION) &&
                method.loadsStringLiteral(SCREEN_ID)
            ) {
                makers.add(method)
            }
        }
    }
    if (makers.isEmpty()) {
        throw PatchException("$WHAT: expected a settings screen factory in this Instagram build, found none")
    }
    val screens = makers.flatMap { method ->
        method.implementation!!.instructions
            .filter { it.opcode == Opcode.NEW_INSTANCE }
            .mapNotNull { ((it as? ReferenceInstruction)?.reference as? TypeReference)?.type }
    }.distinct().filter { type -> classDefByOrNull(type)?.methods?.any { it.isCreateView() } == true }

    val ownFactory = screens.filter { type ->
        makers.any { it.definingClass == type && it.returnType == type && AccessFlags.STATIC.isSet(it.accessFlags) }
    }
    return screens.singleOrNull() ?: ownFactory.singleOrNull() ?: throw PatchException(
        "$WHAT: expected exactly one settings screen with onCreateView, found " +
            if (screens.isEmpty()) "none" else screens.joinToString(),
    )
}

@Suppress("unused")
val customizationSettingsPatch = bytecodePatch(
    name = "Customization settings",
    description = "Adds a native-styled Customization row to Instagram's Settings and activity screen.",
    default = true,
) {
    category("Settings")
    dependsOn(instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        val screen = mutableClassDefBy(settingsScreenType())
        val createView = screen.methods.singleOrNull { it.isCreateView() }
            ?: throw PatchException("$WHAT: ${screen.type} declares no onCreateView($CREATE_VIEW_PARAMETERS)")

        val impl = createView.implementation!!
        val returns = impl.instructions.withIndex()
            .filter { it.value.opcode == Opcode.RETURN_OBJECT }
            .map { it.index }
        if (returns.isEmpty()) throw PatchException("$WHAT: ${screen.type}->onCreateView never returns a view")

        val argReg = impl.registerCount - createView.parameterTypes.size - 1
        if (argReg < 0 || argReg > 15) {
            throw PatchException("$WHAT: p0 register out of 4-bit range in ${screen.type}->onCreateView")
        }

        returns.asReversed().forEach { index ->
            val viewReg = createView.getInstruction<OneRegisterInstruction>(index).registerA
            if (viewReg > 15) {
                throw PatchException("$WHAT: ${screen.type}->onCreateView returns its view from v$viewReg, past v15")
            }
            val bundleReg = if (viewReg == 0) 1 else 0
            createView.replaceInstruction(
                index,
                "invoke-virtual/range { p0 .. p0 }, Landroidx/fragment/app/Fragment;->getArguments()Landroid/os/Bundle;",
            )
            createView.addInstructions(
                index + 1,
                """
                    move-result-object v$bundleReg
                    invoke-static { v$bundleReg, v$viewReg }, $CUSTOMIZATION_ROW->withCustomizationRow(Landroid/os/Bundle;Landroid/view/View;)Landroid/view/View;
                    move-result-object v$viewReg
                    return-object v$viewReg
                """,
            )
        }
    }
}
