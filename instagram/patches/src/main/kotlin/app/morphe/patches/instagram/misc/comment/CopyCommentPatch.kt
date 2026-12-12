package app.morphe.patches.instagram.misc.comment

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.settings.customizationSettingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities

internal fun BytecodePatchContext.validateCommentStubs() {
    validateCommentHook()
    stub(COMMENT_NATIVE, "originalText", listOf(OBJECT), STRING)
    validateActionRow(COPY_ROW, COMMENT_NATIVE)
}

@Suppress("unused")
val copyCommentPatch = bytecodePatch(
    name = "Copy comment",
    description = "Adds Copy to the comment long-press menu to copy comment text in one tap. Toggle in Settings > Customization > Comments.",
    default = true,
) {
    category("Comments")
    dependsOn(instagramExtensionPatch, customizationSettingsPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        validateCommentHook()
        stub(COMMENT_NATIVE, "originalText", listOf(OBJECT), STRING)
        validateActionRow(COPY_ROW, COMMENT_NATIVE)

        val menu = findCommentMenu()
        val text = stub(COMMENT_NATIVE, "originalText", listOf(OBJECT), STRING)
        applyCommentHook(menu.surface)
        replace(text, 2, """
            instance-of v0, p0, ${menu.text.definingClass}
            if-eqz v0, :unsupported
            check-cast p0, ${menu.text.definingClass}
            iget-object p0, p0, ${menu.text}
            return-object p0
            :unsupported
            const/4 v0, 0x0
            return-object v0
        """)
        applyActionRow(menu.surface, COPY_ROW, COMMENT_NATIVE, menu.icon, menu.label)
    }
}
