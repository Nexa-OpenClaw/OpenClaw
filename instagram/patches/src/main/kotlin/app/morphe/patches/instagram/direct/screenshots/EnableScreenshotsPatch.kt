package app.morphe.patches.instagram.direct.screenshots

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction

private const val PATCH = "Enable screenshots"
private const val SCREENSHOT_BLOCK = "$EXTENSION_PACKAGE/direct/ScreenshotBlock;"
private const val FLAG_SECURE = 0x2000L
private const val SET_WINDOW_FLAGS = "Landroid/view/Window;->setFlags(II)V"
private const val ADD_WINDOW_FLAGS = "Landroid/view/Window;->addFlags(I)V"

private val STAND_INS = mapOf(
    SET_WINDOW_FLAGS to "$SCREENSHOT_BLOCK->setFlags(Landroid/view/Window;II)V",
    ADD_WINDOW_FLAGS to "$SCREENSHOT_BLOCK->addFlags(Landroid/view/Window;I)V",
)

private fun Method.setsSecureFlag(): Boolean {
    val code = implementation?.instructions ?: return false
    return code.any { (it as? ReferenceInstruction)?.reference?.toString() == SET_WINDOW_FLAGS } &&
        code.any { (it as? WideLiteralInstruction)?.wideLiteral == FLAG_SECURE }
}

private object SecureWindowFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf("Landroid/view/Window;", "Ljava/lang/String;"),
    custom = { method, _ -> !AccessFlags.STATIC.isSet(method.accessFlags) && method.setsSecureFlag() },
)

@Suppress("unused")
val enableScreenshotsPatch = bytecodePatch(
    name = PATCH,
    description = "Permanently allows screenshots and screen recordings everywhere in Instagram.",
    default = true,
) {
    category("Messages")
    dependsOn(instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        val secure = SecureWindowFingerprint.methodOrNull
            ?: throw PatchException("$PATCH: secure window helper not found")

        // Route Window.setFlags / Window.addFlags calls outside the extension through ScreenshotBlock.
        val targets = mutableListOf<Pair<String, String>>()
        classDefForEach { classDef ->
            if (classDef.type.startsWith(EXTENSION_PACKAGE)) return@classDefForEach
            for (method in classDef.methods) {
                val code = method.implementation?.instructions ?: continue
                if (code.any {
                        (it.opcode == Opcode.INVOKE_VIRTUAL || it.opcode == Opcode.INVOKE_VIRTUAL_RANGE) &&
                            (it as ReferenceInstruction).reference.toString() in STAND_INS
                    }
                ) {
                    targets.add(classDef.type to method.name)
                }
            }
        }
        val targetClasses = targets.map { it.first }.toSet()
        for (classType in targetClasses) {
            val mutableClass = mutableClassDefBy(classType)
            for (method in mutableClass.methods) {
                val code = method.implementation?.instructions?.toList() ?: continue
                for (index in code.indices.reversed()) {
                    val inst = code[index]
                    if (inst.opcode != Opcode.INVOKE_VIRTUAL && inst.opcode != Opcode.INVOKE_VIRTUAL_RANGE) continue
                    val ref = (inst as ReferenceInstruction).reference.toString()
                    val replacement = STAND_INS[ref] ?: continue
                    val call = if (inst.opcode == Opcode.INVOKE_VIRTUAL_RANGE) {
                        val r = inst as RegisterRangeInstruction
                        "invoke-static/range { v${r.startRegister} .. v${r.startRegister + r.registerCount - 1} }, $replacement"
                    } else {
                        val f = inst as FiveRegisterInstruction
                        val regs = listOf(f.registerC, f.registerD, f.registerE, f.registerF, f.registerG)
                            .take(f.registerCount)
                            .joinToString(", ") { "v$it" }
                        "invoke-static { $regs }, $replacement"
                    }
                    method.replaceInstruction(index, call)
                }
            }
        }

        // Return immediately from Instagram's secure window helper so its state check never fires.
        secure.addInstruction(0, "return-void")
    }
}
