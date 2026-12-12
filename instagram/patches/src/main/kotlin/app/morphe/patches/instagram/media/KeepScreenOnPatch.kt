package app.morphe.patches.instagram.media

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.settings.customizationSettingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction

private const val PATCH = "Keep screen on while playing video"
private const val NEW_WAKE_LOCK = "Landroid/os/PowerManager;->newWakeLock(ILjava/lang/String;)Landroid/os/PowerManager\$WakeLock;"
private const val HOOK = "$EXTENSION_PACKAGE/media/ScreenKeepOn;->newWakeLock(Landroid/os/PowerManager;ILjava/lang/String;)Landroid/os/PowerManager\$WakeLock;"

@Suppress("unused")
val keepScreenOnPatch = bytecodePatch(
    name = PATCH,
    description = "Prevents screen timeout while playing videos and reels. Toggle in Settings > Customization > Playback.",
    default = true,
) {
    category("Playback")
    dependsOn(instagramExtensionPatch, customizationSettingsPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        val targetClasses = mutableSetOf<String>()
        classDefForEach { classDef ->
            if (classDef.type.startsWith(EXTENSION_PACKAGE)) return@classDefForEach
            for (method in classDef.methods) {
                val code = method.implementation?.instructions ?: continue
                if (code.any {
                        (it.opcode == Opcode.INVOKE_VIRTUAL || it.opcode == Opcode.INVOKE_VIRTUAL_RANGE) &&
                            (it as ReferenceInstruction).reference.toString() == NEW_WAKE_LOCK
                    }
                ) {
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
                    if (inst.opcode != Opcode.INVOKE_VIRTUAL && inst.opcode != Opcode.INVOKE_VIRTUAL_RANGE) continue
                    if ((inst as ReferenceInstruction).reference.toString() != NEW_WAKE_LOCK) continue
                    val call = if (inst.opcode == Opcode.INVOKE_VIRTUAL_RANGE) {
                        val r = inst as RegisterRangeInstruction
                        "invoke-static/range { v${r.startRegister} .. v${r.startRegister + r.registerCount - 1} }, $HOOK"
                    } else {
                        val f = inst as FiveRegisterInstruction
                        val regs = listOf(f.registerC, f.registerD, f.registerE, f.registerF, f.registerG)
                            .take(f.registerCount)
                            .joinToString(", ") { "v$it" }
                        "invoke-static { $regs }, $HOOK"
                    }
                    method.replaceInstruction(index, call)
                }
            }
        }
    }
}
