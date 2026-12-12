package app.morphe.patches.instagram.misc.buildexpiry

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.string
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.settings.customizationSettingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.requireLocals

private const val PATCH = "Remove build expired popup"
private const val SUPPRESS = "$EXTENSION_PACKAGE/misc/BuildExpiry;->suppress()Z"

private object BuildExpiredLockoutFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf("Landroidx/fragment/app/FragmentActivity;", "L"),
    filters = listOf(string("lockout_active")),
)

@Suppress("unused")
val removeBuildExpiredPopupPatch = bytecodePatch(
    name = PATCH,
    description = "Stops Instagram's \"Update Instagram\" / expired build lockout popup. Toggle in Settings > Customization > Fixes.",
    default = true,
) {
    category("Fixes")
    dependsOn(instagramExtensionPatch, customizationSettingsPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        val lockout = BuildExpiredLockoutFingerprint.methodOrNull
            ?: throw PatchException("$PATCH: build expired lockout method not found")
        lockout.requireLocals(PATCH, 1)
        lockout.addInstructionsWithLabels(
            0,
            """
                invoke-static { }, $SUPPRESS
                move-result v0
                if-eqz v0, :lockout
                return-void
            """,
            ExternalLabel("lockout", lockout.getInstruction(0)),
        )
    }
}
