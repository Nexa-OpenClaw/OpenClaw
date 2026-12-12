package app.morphe.patches.instagram.misc.sharelinks

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.settings.customizationSettingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val PATCH = "Sanitize sharing links"
private const val CLEANER = "$EXTENSION_PACKAGE/misc/LinkCleaner;"

private data class LinkExit(
    val definingClass: String,
    val name: String,
    val shape: String,
    val virtual: Boolean,
) {
    val standIn: String
        get() {
            val params = shape.substringAfter('(').substringBefore(')')
            val receiver = if (virtual) definingClass else ""
            return "$CLEANER->$name($receiver$params)${shape.substringAfter(')')}"
        }

    fun matches(instruction: Instruction): Boolean {
        val expected = if (virtual) {
            instruction.opcode == Opcode.INVOKE_VIRTUAL || instruction.opcode == Opcode.INVOKE_VIRTUAL_RANGE
        } else {
            instruction.opcode == Opcode.INVOKE_STATIC || instruction.opcode == Opcode.INVOKE_STATIC_RANGE
        }
        if (!expected) return false
        val call = (instruction as? ReferenceInstruction)?.reference as? MethodReference ?: return false
        return call.definingClass == definingClass && call.name == name &&
            call.parameterTypes.joinToString("", "(", ")") + call.returnType == shape
    }
}

private val EXITS = listOf(
    LinkExit("Landroid/content/ClipboardManager;", "setPrimaryClip", "(Landroid/content/ClipData;)V", virtual = true),
    LinkExit("Landroid/text/ClipboardManager;", "setText", "(Ljava/lang/CharSequence;)V", virtual = true),
    LinkExit("Landroid/content/ClipboardManager;", "setText", "(Ljava/lang/CharSequence;)V", virtual = true),
    LinkExit("Landroid/content/Intent;", "createChooser", "(Landroid/content/Intent;Ljava/lang/CharSequence;)Landroid/content/Intent;", virtual = false),
    LinkExit("Landroid/content/Intent;", "createChooser", "(Landroid/content/Intent;Ljava/lang/CharSequence;Landroid/content/IntentSender;)Landroid/content/Intent;", virtual = false),
)

@Suppress("unused")
val sanitizeSharingLinksPatch = bytecodePatch(
    name = PATCH,
    description = "Strips ?igsh= and other tracking parameters locally when copying or sharing links. Toggle in Settings > Customization > Privacy.",
    default = true,
) {
    category("Privacy")
    dependsOn(instagramExtensionPatch, customizationSettingsPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        val targetClasses = mutableSetOf<String>()
        classDefForEach { classDef ->
            if (classDef.type.startsWith(EXTENSION_PACKAGE)) return@classDefForEach
            for (method in classDef.methods) {
                val code = method.implementation?.instructions ?: continue
                if (code.any { inst -> EXITS.any { it.matches(inst) } }) {
                    targetClasses.add(classDef.type)
                    break
                }
            }
        }

        for (classType in targetClasses) {
            val mutableClass = mutableClassDefBy(classType)
            for (method in mutableClass.methods) {
                val code = method.implementation?.instructions?.toList() ?: continue
                for (index in code.indices.reversed()) {
                    val inst = code[index]
                    val exit = EXITS.firstOrNull { it.matches(inst) } ?: continue
                    val call = if (inst.opcode == Opcode.INVOKE_VIRTUAL_RANGE || inst.opcode == Opcode.INVOKE_STATIC_RANGE) {
                        val r = inst as RegisterRangeInstruction
                        "invoke-static/range { v${r.startRegister} .. v${r.startRegister + r.registerCount - 1} }, ${exit.standIn}"
                    } else {
                        val f = inst as FiveRegisterInstruction
                        val regs = listOf(f.registerC, f.registerD, f.registerE, f.registerF, f.registerG)
                            .take(f.registerCount)
                            .joinToString(", ") { "v$it" }
                        "invoke-static { $regs }, ${exit.standIn}"
                    }
                    method.replaceInstruction(index, call)
                }
            }
        }
    }
}
