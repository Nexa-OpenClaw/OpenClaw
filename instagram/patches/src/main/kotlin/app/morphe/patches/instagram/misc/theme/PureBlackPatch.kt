package app.morphe.patches.instagram.misc.theme

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.ResourcePatchContext
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.settings.customizationSettingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction31i
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction51l
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.File

private const val PATCH = "Pure black dark mode"
private const val PRISM_BLACK = 0xff0c1014L
private const val PURE_BLACK = 0xff000000L
private const val PRISM_BLACK_COLOR = "@color/igds_prism_black"
private const val PURE_BLACK_COLOR = "@color/bds_black"
private const val INSTAGRAM_LAUNCH_THEME = "Base.Theme.Launcher"
private const val SPLASH_BACKGROUND_COLOR = "@color/ig_splash_screen_background"
private const val SHEET_BACKGROUND = "igds_color_elevated_background"
private const val STORY_BACKGROUND = "igds_color_stories_loading_background"
private const val MENU_BACKGROUND = "igds_context_menu_background_color"
private const val COMMENT_COLORS = "StoryCommentColorsDark"
private const val ROW_DRAWABLE = "elevated_bg_simple_row_dark"
private const val ROW_BACKGROUND = "igds_color_elevated_background_dark"
private const val ROW_ATTRIBUTE = "custom_row_background_dark"

private val BLACK_BACKGROUNDS = setOf(
    "igds_color_primary_background", "status_bar_background", "igds_color_media_background",
    "igds_color_clips_tab_bar_background", "igds_color_clips_up_next_banner_background", "igds_color_cta_banner_background",
)
private val DARK_SHEETS = listOf(
    "IgdsPrismSemanticColorsExperimentDark", "IgdsPrismGrayOverridesDark",
    "IgdsElevatedBackgroundFixDark", "IgdsSemanticColorsDark",
)
private val DARK_STORIES = listOf("IgdsPrismSemanticColorsExperimentDark", "IgdsPrismGrayOverridesDark", "IgdsSemanticColorsDark")
private val DARK_MENUS = listOf("IgdsPrismBGBlurFallbackFixDark", "IgdsSemanticColorsDark")
private val TOAST_BACKGROUNDS = listOf(
    "igds_color_toast_95_alpha_background", "igds_color_toast_background", "igds_color_tag_or_toast_background",
)
private val DARK_TOASTS = listOf("IgdsSemanticColorsDark", "IgdsPrismSemanticColorsExperimentDark")
private val COMMENT_BACKGROUNDS = listOf("igds_color_primary_background", SHEET_BACKGROUND)
private val COMPOSE_PALETTES = listOf(
    "Lcom/instagram/compose/core/theme/BasePrismColors;",
    "Lcom/instagram/compose/core/theme/BasePrismColorsV2;",
)

private val pureBlackStylesPatch = resourcePatch {
    execute {
        blackenThemes()
    }
}

@Suppress("unused")
val pureBlackPatch = bytecodePatch(
    name = PATCH,
    description = "True #000000 AMOLED black background in dark mode (screens, sheets, menus, stories, and Compose palettes).",
    default = true,
) {
    category("Interface")
    dependsOn(instagramExtensionPatch, customizationSettingsPatch, pureBlackStylesPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        val changed = blackenLiterals()
        val missing = COMPOSE_PALETTES.filter { palette -> changed.none { it.startsWith("$palette->") } }
        if (missing.isNotEmpty()) {
            throw PatchException("$PATCH: ${missing.joinToString()} no longer load #%08x".format(PRISM_BLACK))
        }
    }
}

private fun prismBlackColors(colors: String): Set<String> =
    Regex("""<color name="([^"]+)">#(?:ff)?0c1014</color>""", RegexOption.IGNORE_CASE).findAll(colors)
        .mapTo(linkedSetOf()) { "@color/${it.groupValues[1]}" }

private fun declareRowAttribute(attrs: Document): Boolean {
    val list = attrs.documentElement.getElementsByTagName("attr")
    if ((0 until list.length).any { (list.item(it) as Element).getAttribute("name") == ROW_ATTRIBUTE }) return false
    attrs.documentElement.appendChild(attrs.createElement("attr").apply {
        setAttribute("name", ROW_ATTRIBUTE)
        setAttribute("format", "color")
    })
    return true
}

private fun isNightValues(name: String) = "night" in name.split('-')

private fun blackenLaunchScreen(styles: Document): Int {
    val list = styles.getElementsByTagName("style")
    var changed = 0
    for (style in (0 until list.length).map { list.item(it) as Element }) {
        if (style.getAttribute("name") != INSTAGRAM_LAUNCH_THEME) continue
        val items = style.getElementsByTagName("item")
        (0 until items.length).map { items.item(it) as Element }
            .filter { it.textContent.trim() == SPLASH_BACKGROUND_COLOR }
            .forEach {
                it.textContent = PURE_BLACK_COLOR
                changed++
            }
    }
    return changed
}

private fun blackenStyles(styles: Document, blacks: Set<String>): List<String> {
    val list = styles.getElementsByTagName("style")
    val changed = mutableListOf<String>()
    for (style in (0 until list.length).map { list.item(it) as Element }) {
        val items = style.getElementsByTagName("item")
        val black = (0 until items.length).map { items.item(it) as Element }.filter { item ->
            item.getAttribute("name").substringAfter(':') in BLACK_BACKGROUNDS && item.textContent.trim() in blacks
        }
        black.forEach { it.textContent = PURE_BLACK_COLOR }
        if (black.isNotEmpty()) changed += style.getAttribute("name")
    }
    return changed
}

private fun blackenAttribute(styles: Document, attribute: String, names: List<String>): List<String> {
    val list = styles.getElementsByTagName("style")
    val changed = mutableListOf<String>()
    for (style in (0 until list.length).map { list.item(it) as Element }) {
        if (style.getAttribute("name") !in names) continue
        val items = style.getElementsByTagName("item")
        val gray = (0 until items.length).map { items.item(it) as Element }.filter { item ->
            item.getAttribute("name").substringAfter(':') == attribute && item.textContent.trim() != PURE_BLACK_COLOR
        }
        gray.forEach { it.textContent = PURE_BLACK_COLOR }
        if (gray.isNotEmpty()) changed += style.getAttribute("name")
    }
    return changed
}

private fun routeRow(row: Document): Int {
    val solids = row.getElementsByTagName("solid")
    val gray = (0 until solids.length).map { solids.item(it) as Element }.filter { solid ->
        solid.getAttribute("android:color").trim().removePrefix("?").removePrefix("attr/") == ROW_BACKGROUND
    }
    gray.forEach { it.setAttribute("android:color", "?attr/$ROW_ATTRIBUTE") }
    return gray.size
}

private fun blackenRowStyles(styles: Document): List<String> {
    val list = styles.getElementsByTagName("style")
    val changed = mutableListOf<String>()
    for (style in (0 until list.length).map { list.item(it) as Element }) {
        val items = style.getElementsByTagName("item")
        val names = (0 until items.length).map { (items.item(it) as Element).getAttribute("name").substringAfter(':') }
        if (ROW_BACKGROUND !in names || ROW_ATTRIBUTE in names) continue
        style.appendChild(styles.createElement("item").apply {
            setAttribute("name", ROW_ATTRIBUTE)
            textContent = PURE_BLACK_COLOR
        })
        changed += style.getAttribute("name")
    }
    return changed
}

private fun ResourcePatchContext.blackenThemes() {
    decode("res/values*/colors.xml", "res/values*/styles.xml", "res/values/attrs.xml", "res/drawable*/$ROW_DRAWABLE.xml")
    var rows = 0
    get("res").listFiles { file -> file.isDirectory && File(file, "$ROW_DRAWABLE.xml").isFile }.orEmpty().forEach { directory ->
        document("res/${directory.name}/$ROW_DRAWABLE.xml").use { rows += routeRow(it) }
    }
    if (rows == 0) throw PatchException("$PATCH: $ROW_DRAWABLE no longer fills with $ROW_BACKGROUND")
    if (!get("res/values/attrs.xml").isFile) throw PatchException("$PATCH: missing values/attrs.xml")
    document("res/values/attrs.xml").use { declareRowAttribute(it) }

    val values = get("res").listFiles { file -> file.isDirectory && file.name.startsWith("values") }.orEmpty()
    val colors = File(get("res"), "values/colors.xml")
    if (!colors.isFile || !Regex("""<color name="bds_black">#(ff)?000000</color>""", RegexOption.IGNORE_CASE)
            .containsMatchIn(colors.readText())
    ) {
        throw PatchException("$PATCH: $PURE_BLACK_COLOR is no longer #000000")
    }
    val blacks = setOf(PRISM_BLACK_COLOR) + prismBlackColors(colors.readText())
    values.forEach { directory ->
        val file = File(directory, "styles.xml")
        if (!file.isFile) return@forEach
        val text = file.readText()
        val palettes = blacks.any { it in text }
        val launch = isNightValues(directory.name) && SPLASH_BACKGROUND_COLOR in text
        val row = ROW_BACKGROUND in text
        if (!palettes && !launch && !row) return@forEach
        document("res/${directory.name}/styles.xml").use { styles ->
            if (palettes) {
                blackenStyles(styles, blacks)
                blackenAttribute(styles, SHEET_BACKGROUND, DARK_SHEETS)
                blackenAttribute(styles, STORY_BACKGROUND, DARK_STORIES)
                blackenAttribute(styles, MENU_BACKGROUND, DARK_MENUS)
                TOAST_BACKGROUNDS.forEach { blackenAttribute(styles, it, DARK_TOASTS) }
                COMMENT_BACKGROUNDS.forEach { blackenAttribute(styles, it, listOf(COMMENT_COLORS)) }
            }
            if (launch) blackenLaunchScreen(styles)
            if (row) blackenRowStyles(styles)
        }
    }
}

private fun isPrismBlack(instruction: Instruction): Boolean = when (instruction.opcode) {
    Opcode.CONST -> (instruction as WideLiteralInstruction).wideLiteral.toInt() == PRISM_BLACK.toInt()
    Opcode.CONST_WIDE -> (instruction as WideLiteralInstruction).wideLiteral == PRISM_BLACK
    else -> false
}

private fun BytecodePatchContext.blackenLiterals(): List<String> {
    val found = mutableListOf<Pair<String, Method>>()
    COMPOSE_PALETTES.mapNotNull { classDefByOrNull(it) }.forEach { classDef ->
        classDef.methods.forEach { method ->
            if (method.implementation?.instructions?.any(::isPrismBlack) == true) found += classDef.type to method
        }
    }
    val changed = mutableListOf<String>()
    found.groupBy({ it.first }, { it.second }).forEach { (type, methods) ->
        val mutable = mutableClassDefBy(type)
        for (method in methods) {
            val target = mutable.methods.single {
                it.name == method.name && it.returnType == method.returnType &&
                    it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString)
            }
            target.implementation!!.instructions.toList().forEachIndexed { index, instruction ->
                if (!isPrismBlack(instruction)) return@forEachIndexed
                val register = (instruction as OneRegisterInstruction).registerA
                target.replaceInstruction(
                    index,
                    if (instruction.opcode == Opcode.CONST) BuilderInstruction31i(Opcode.CONST, register, PURE_BLACK.toInt())
                    else BuilderInstruction51l(Opcode.CONST_WIDE, register, PURE_BLACK),
                )
            }
            changed += "$type->${method.name}"
        }
    }
    return changed
}
